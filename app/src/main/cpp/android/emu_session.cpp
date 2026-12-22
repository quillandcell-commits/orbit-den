#include "emu_session.h"

#include <android/log.h>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <vector>
#include <zlib.h>


#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "orbit-session", __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, "orbit-session", __VA_ARGS__)

namespace orbit {
using Clock = std::chrono::steady_clock;

namespace {
Clock::duration frameDuration(double fps) {
    if (!(fps > 1.0 && fps < 1000.0)) fps = 60.0;
    return std::chrono::duration_cast<Clock::duration>(std::chrono::duration<double>(1.0 / fps));
}
}  // namespace

EmuSession::EmuSession() = default;

EmuSession::~EmuSession() {
    stop();
    {
        std::lock_guard<std::mutex> lock(windowMutex_);
        if (pendingWindow_) ANativeWindow_release(pendingWindow_);
        pendingWindow_ = nullptr;
    }
    core_.close();
}

bool EmuSession::openCore(const std::string& coreLib, const std::string& systemDir,
                          const std::string& saveDir, std::string* error) {
    core_.setSystemDirectory(systemDir);
    core_.setSaveDirectory(saveDir);
    core_.setHwProvider(&GlRenderer::framebuffer, &GlRenderer::procAddress);
    core_.setVideoSink([this](const void* d, unsigned w, unsigned h, size_t, PixelFormat) {
        if (d) renderer_.frame(w, h);   // the core has drawn into our framebuffer (emu thread)
    });
    core_.setAudioSink([this](const int16_t* s, size_t n) {
        if (!fastForward_ && !rewinding_) ring_.write(s, n);   // fast-forward / rewind run silent
    });
    core_.setRumbleSink([this](unsigned port, bool strong, uint16_t strength) {
        if (port >= LibretroCore::kPorts) return;
        uint32_t cur = rumble_[port].load();
        uint32_t next = strong ? ((uint32_t(strength) << 16) | (cur & 0xFFFF))
                               : ((cur & 0xFFFF0000u) | strength);
        rumble_[port].store(next);
    });
    return core_.open(coreLib, error);
}

bool EmuSession::loadGame(const std::string& path, std::string* error) {
    if (!core_.loadGame(path, error)) return false;
    return true;
}

void EmuSession::start() {
    std::lock_guard<std::mutex> lock(cmdMutex_);
    if (running_ || thread_.joinable()) return;
    failed_ = false;
    audio_.open(core_.avInfo().sampleRate);
    audio_.start();
    running_ = true;
    thread_ = std::thread(&EmuSession::loop, this);
}

void EmuSession::stop() {
    std::lock_guard<std::mutex> stopLock(stopMutex_);
    {
        std::lock_guard<std::mutex> lock(cmdMutex_);
        running_ = false;   // under cmdMutex_: no command can be enqueued after this point
    }
    cmdCv_.notify_all();
    if (thread_.joinable()) thread_.join();   // loop drains every queued command before exiting
    audio_.close();
}

void EmuSession::setPaused(bool p) {
    paused_ = p;
    if (p) {
        audio_.pause();
        for (auto& r : rumble_) r = 0;
        // write the in-game saves whenever the app leaves the foreground (async: never block the UI thread)
        post([this] { core_.flushBackup(); });
    } else {
        ring_.clear();
        audio_.start();
    }
    cmdCv_.notify_all();
}

void EmuSession::setWindow(ANativeWindow* window) {
    uint64_t ticket;
    {
        std::lock_guard<std::mutex> lock(windowMutex_);
        if (pendingWindow_) ANativeWindow_release(pendingWindow_);
        pendingWindow_ = window;
        if (pendingWindow_) ANativeWindow_acquire(pendingWindow_);
        ticket = ++windowRequested_;
    }
    cmdCv_.notify_all();
    if (window) return;   // attaching can be asynchronous

    // Detaching must be synchronous: after surfaceDestroyed() returns, the window is gone.
    std::unique_lock<std::mutex> lock(windowMutex_);
    if (!running_) {               // no emu thread: nothing can be drawing
        windowApplied_ = ticket;
        return;
    }
    if (!windowCv_.wait_for(lock, std::chrono::seconds(3), [&] { return windowApplied_ >= ticket || !running_; }))
        LOGW("emu thread did not release the surface within 3 s");
}

// Emu thread only.
void EmuSession::applyWindowChange() {
    ANativeWindow* win = nullptr;
    uint64_t ticket;
    {
        std::lock_guard<std::mutex> lock(windowMutex_);
        if (windowApplied_ == windowRequested_) return;
        win = pendingWindow_;
        pendingWindow_ = nullptr;
        ticket = windowRequested_;
    }
    if (win) {
        renderer_.attach(win);
        ANativeWindow_release(win);
    } else {
        renderer_.detachSurface();
    }
    {
        std::lock_guard<std::mutex> lock(windowMutex_);
        windowApplied_ = ticket;
    }
    windowCv_.notify_all();
}

template <typename R>
R EmuSession::runOnEmuThread(std::function<R()> fn) {
    std::future<R> fut;
    {
        std::unique_lock<std::mutex> lock(cmdMutex_);
        if (running_) {
            auto task = std::make_shared<std::packaged_task<R()>>(std::move(fn));
            fut = task->get_future();
            commands_.emplace_back([task] { (*task)(); });
        }
    }
    if (fut.valid()) {
        cmdCv_.notify_all();
        return fut.get();   // the loop always drains the queue before exiting, so this returns
    }
    // No emu thread (not started, or stopped): run here, never concurrently with stop().
    std::lock_guard<std::mutex> stopLock(stopMutex_);
    return fn();
}

void EmuSession::post(std::function<void()> fn) {
    {
        std::lock_guard<std::mutex> lock(cmdMutex_);
        if (!running_) return;   // stop() writes the in-game saves itself
        commands_.emplace_back(std::move(fn));
    }
    cmdCv_.notify_all();
}

void EmuSession::setControllerType(unsigned port, unsigned device) {
    if (running_) post([this, port, device] { core_.setControllerType(port, device); });
    else {
        std::lock_guard<std::mutex> stopLock(stopMutex_);
        core_.setControllerType(port, device);
    }
}

void EmuSession::drainCommands() {
    std::deque<std::function<void()>> todo;
    {
        std::lock_guard<std::mutex> lock(cmdMutex_);
        todo.swap(commands_);
    }
    for (auto& c : todo) c();
}

bool EmuSession::saveState(const std::string& path) {
    return runOnEmuThread<bool>([&] {
        std::vector<uint8_t> data;
        if (!core_.serialize(data)) return false;
        // A state is 9 MB, mostly empty memory: the fastest gzip level makes it a fraction of that.
        gzFile f = gzopen((path + ".tmp").c_str(), "wb1");
        if (!f) return false;
        bool ok = gzwrite(f, data.data(), unsigned(data.size())) == int(data.size());
        ok = (gzclose(f) == Z_OK) && ok;
        return ok && rename((path + ".tmp").c_str(), path.c_str()) == 0;  // atomic replace
    });
}

bool EmuSession::loadState(const std::string& path) {
    return runOnEmuThread<bool>([&] {
        gzFile f = gzopen(path.c_str(), "rb");
        if (!f) return false;
        std::vector<uint8_t> data;
        std::vector<uint8_t> buf(256 * 1024);
        int n;
        while ((n = gzread(f, buf.data(), unsigned(buf.size()))) > 0 && data.size() < (64u << 20))
            data.insert(data.end(), buf.begin(), buf.begin() + n);
        gzclose(f);
        if (n < 0) return false;   // damaged file
        bool ok = core_.unserialize(data);
        ring_.clear();
        rewind_.clear();   // history before a loaded state is meaningless
        return ok;
    });
}

unsigned EmuSession::discCount() { return runOnEmuThread<unsigned>([&] { return core_.discCount(); }); }
unsigned EmuSession::currentDisc() { return runOnEmuThread<unsigned>([&] { return core_.currentDisc(); }); }
bool EmuSession::swapDisc(unsigned i) {
    return runOnEmuThread<bool>([&] { rewind_.clear(); return core_.swapDisc(i); });
}

void EmuSession::setRewindEnabled(bool on, size_t maxBytes, int interval) {
    rewindMax_ = maxBytes;
    rewindInterval_ = interval < 1 ? 1 : interval;
    rewindEnabled_ = on;
    if (!on) rewinding_ = false;
    post([this, on] { rewind_.setMaxBytes(rewindMax_); if (!on) rewind_.clear(); });
}

std::vector<uint32_t> EmuSession::screenshot(unsigned* w, unsigned* h) {
    return runOnEmuThread<std::vector<uint32_t>>([&] {
        std::vector<uint32_t> out;
        *w = *h = 0;
        if (running_ && !renderer_.contextLost()) renderer_.presenter().capture(out, *w, *h);
        return out;
    });
}
void EmuSession::reset() { post([this] { core_.reset(); ring_.clear(); rewind_.clear(); }); }

bool EmuSession::setCheats(const std::vector<std::string>& codes) {
    return runOnEmuThread<bool>([&] { return core_.setCheats(codes); });
}
bool EmuSession::flushSaves() {
    return runOnEmuThread<bool>([&] { core_.flushBackup(); return true; });
}

void EmuSession::loop() {
    double fps = core_.avInfo().fps, rate = core_.avInfo().sampleRate;
    LOGI("emu thread start (%.3f fps, %.0f Hz)", fps, rate);
    auto frameTime = frameDuration(fps);
    auto next = Clock::now();
    auto fpsWindow = Clock::now();
    int fpsFrames = 0;

    // The core does its real start-up (GPU objects, BIOS, disc) here, with the context current.
    if (!renderer_.initContext()) failed_ = true;
    else {
        core_.contextReset();
        // The core finishes its start-up in its first frame and refuses save states until then. "Continue
        // where you left off" pauses the game straight away, so that frame has to come before any command.
        if (!core_.shutdownRequested()) core_.runFrame();
        ring_.clear();
        if (core_.shutdownRequested()) failed_ = true;
    }

    while (running_ && !failed_) {
        applyWindowChange();        // 1) surface changes from the UI thread
        drainCommands();            // 2) save/load state, disc swap, reset
        if (audio_.needsRestart()) audio_.restart();

        // 3) paused or no surface: sleep until something happens
        if (paused_ || !renderer_.hasSurface()) {
            std::unique_lock<std::mutex> lock(cmdMutex_);
            cmdCv_.wait_for(lock, std::chrono::milliseconds(50));
            next = Clock::now();
            continue;
        }

        // 4) emulate (or rewind) + present
        if (rewinding_ && rewindEnabled_) {
            // At the oldest saved moment stepBack() returns false: hold that frame instead of
            // running forward (which would silently replay the game while ⏪ is held).
            if (rewind_.stepBack(stateScratch_)) {
                core_.unserialize(stateScratch_);
                // Sprites are drawn one frame and shown the next: it takes 3 frames until the
                // restored moment is complete (audio is muted while rewinding).
                for (int i = 0; i < 3; ++i) core_.runFrame();
            }
            next += frameTime * 5;     // one step (a third of a second) about every tenth of a second
            framesSinceCapture_ = 0;
        } else {
            int runs = fastForward_ ? ffSpeed_.load() : 1;   // N frames per real frame = exactly N× speed
            for (int i = 0; i < runs; ++i) {
                core_.runFrame();
                if (rewindEnabled_ && ++framesSinceCapture_ >= rewindInterval_) {
                    framesSinceCapture_ = 0;
                    if (core_.serialize(stateScratch_)) rewind_.push(stateScratch_);
                }
            }
        }
        if (core_.shutdownRequested()) { failed_ = true; break; }
        PresentOptions po;
        po.aspect = core_.avInfo().aspectRatio;
        po.smooth = smooth_;
        po.shader = shader_;
        po.aspectMode = aspectMode_;
        po.rotation = rotation_;
        renderer_.draw(po);
        if (renderer_.contextLost()) { failed_ = true; break; }

        // 5) follow PAL(50)/NTSC(60) switches announced via SET_SYSTEM_AV_INFO
        const AvInfo& av = core_.avInfo();
        if (av.fps != fps) {
            fps = av.fps;
            frameTime = frameDuration(fps);
            LOGI("timing changed: %.3f fps", fps);
        }
        if (av.sampleRate != rate) {
            rate = av.sampleRate;
            audio_.setSourceRate(rate);
        }

        // 6) pacing: wall clock, nudged by audio buffer fill to avoid drift/underruns
        // Fast-forward is paced too (it runs N frames per tick), so 2×/3×/4× mean what they say.
        {
            next += frameTime;
            if (!rewinding_ && !fastForward_) {   // audio is muted while rewinding / fast-forwarding: pace on the clock alone
                size_t fill = ring_.available();
                if (fill > 4096) next += frameTime / 8;          // too much queued: slow down
                else if (fill < 1024) next -= frameTime / 8;     // starving: catch up
            }
            auto now = Clock::now();
            if (next > now) std::this_thread::sleep_until(next);
            else if (now - next > frameTime * 4) next = now; // fell far behind (or a slow phone at 4×): resync
        }

        auto now = Clock::now();
        ++fpsFrames;
        if (now - fpsWindow >= std::chrono::seconds(1)) {
            measuredFps_ = fpsFrames / std::chrono::duration<float>(now - fpsWindow).count();
            fpsFrames = 0;
            fpsWindow = now;
        }
    }
    if (failed_) {
        LOGW("game stopped: the disc could not be started or the GPU was reset");
        // stay alive (sleeping) until the app closes the session, so commands still get answers
        while (running_) {
            applyWindowChange();
            drainCommands();
            std::unique_lock<std::mutex> lock(cmdMutex_);
            cmdCv_.wait_for(lock, std::chrono::milliseconds(100));
        }
    }
    drainCommands();                // anything enqueued before running_ went false
    core_.flushBackup();
    core_.unloadGame();             // frees the core's GPU objects: needs the context
    renderer_.destroy();
    {
        std::lock_guard<std::mutex> lock(windowMutex_);
        windowApplied_ = windowRequested_;   // release any thread waiting in setWindow(nullptr)
    }
    windowCv_.notify_all();
    LOGI("emu thread exit");
}

}  // namespace orbit
