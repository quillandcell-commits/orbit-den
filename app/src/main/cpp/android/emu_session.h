// EmuSession: one running game. Owns the emulation thread, which is the ONLY
// thread that touches the libretro core and the GL context. Other threads talk
// to it through runOnEmuThread() (command queue) or the thread-safe input setters.
#pragma once
#include <android/native_window.h>
#include <atomic>
#include <condition_variable>
#include <cstdint>
#include <deque>
#include <functional>
#include <future>
#include <mutex>
#include <string>
#include <thread>

#include "../core/audio_ring.h"
#include "../core/libretro_core.h"
#include "../core/rewind.h"
#include "aaudio_output.h"
#include "gl_renderer.h"

namespace orbit {

class EmuSession {
public:
    EmuSession();
    ~EmuSession();

    bool openCore(const std::string& coreLib, const std::string& systemDir,
                  const std::string& saveDir, std::string* error);
    void setOption(const std::string& k, const std::string& v) { core_.setOption(k, v); }
    bool loadGame(const std::string& path, std::string* error);

    void start();
    void setPaused(bool paused);
    void stop();   // joins the thread and writes the in-game saves

    // nullptr = surface destroyed: BLOCKS until the emu thread has released it
    // (SurfaceHolder.Callback.surfaceDestroyed contract).
    void setWindow(ANativeWindow* window);
    void setButtons(unsigned port, uint16_t mask) { core_.setButtons(port, mask); }
    void setAnalog(unsigned port, unsigned stick, int16_t x, int16_t y) { core_.setAnalog(port, stick, x, y); }
    void setFastForward(bool on) { fastForward_ = on; }
    /** Fast-forward multiplier (2..4): that many frames are emulated per real frame. */
    void setFastForwardSpeed(int speed) { ffSpeed_ = speed < 2 ? 2 : (speed > 4 ? 4 : speed); }
    void setSmoothing(bool on) { smooth_ = on; }
    void setVolume(float v) { audio_.setVolume(v); }
    void setShader(int mode) { shader_ = mode; }
    // The game could not start (unreadable disc) or the GPU was reset; close the session.
    bool failed() const { return failed_; }
    void setRotation(int quarterTurns) { rotation_ = quarterTurns & 3; }
    // 0 = original, 1 = stretch to fill, 2 = integer scale (sharpest), 3 = 16:9
    void setAspectMode(int mode) { aspectMode_ = mode; }

    // Rewind: when enabled, a state is captured every `interval` frames into a delta
    // buffer capped at maxBytes. While setRewinding(true), each displayed frame steps back.
    void setRewindEnabled(bool on, size_t maxBytes, int interval);
    void setRewinding(bool on) { rewinding_ = on; }

    // Latest frame as 0xAARRGGBB, for save-state thumbnails. Empty if nothing drawn yet.
    std::vector<uint32_t> screenshot(unsigned* w, unsigned* h);

    // DualShock / digital per port (RETRO_DEVICE_JOYPAD or the core's DualShock subclass). Non-blocking.
    void setControllerType(unsigned port, unsigned device);
    // Latest rumble request from the core for a port: (strong << 16) | weak, 0..0xFFFF each.
    uint32_t rumble(unsigned port) const { return port < LibretroCore::kPorts ? rumble_[port].load() : 0; }

    // Replaces the active cheat codes (blocking; runs on the emu thread). False = core has no cheat API.
    bool setCheats(const std::vector<std::string>& codes);

    bool saveState(const std::string& path);   // blocking, runs on emu thread
    bool loadState(const std::string& path);
    unsigned discCount();
    unsigned currentDisc();
    bool swapDisc(unsigned index);
    void reset();               // non-blocking
    bool flushSaves();     // blocking

    float measuredFps() const { return measuredFps_.load(); }
    std::string coreVersion() const { return core_.coreName() + " " + core_.coreVersion(); }

private:
    void loop();
    template <typename R> R runOnEmuThread(std::function<R()> fn);
    // Fire-and-forget: queued for the emu thread; dropped if the session isn't running.
    void post(std::function<void()> fn);
    void drainCommands();
    void applyWindowChange();

    LibretroCore core_;
    AudioRing ring_{8192};
    AAudioOutput audio_{ring_};
    GlRenderer renderer_;

    std::thread thread_;
    std::atomic<bool> running_{false}, paused_{false}, fastForward_{false}, smooth_{true};
    std::atomic<int> ffSpeed_{3};
    std::atomic<float> measuredFps_{0};
    std::atomic<uint32_t> rumble_[LibretroCore::kPorts] = {};
    std::atomic<int> shader_{0}, aspectMode_{0};

    // rewind (emu thread only, except the atomics)
    std::atomic<bool> rewindEnabled_{false}, rewinding_{false};
    std::atomic<int> rewindInterval_{20};
    std::atomic<size_t> rewindMax_{96u << 20};
    RewindBuffer rewind_;
    std::vector<uint8_t> stateScratch_;
    int framesSinceCapture_ = 0;

    std::atomic<bool> failed_{false};
    std::atomic<int> rotation_{0};
    std::mutex stopMutex_;          // serialises stop() with inline (thread-less) commands

    std::mutex cmdMutex_;           // guards commands_ AND transitions of running_
    std::condition_variable cmdCv_;
    std::deque<std::function<void()>> commands_;

    std::mutex windowMutex_;
    std::condition_variable windowCv_;
    ANativeWindow* pendingWindow_ = nullptr;
    uint64_t windowRequested_ = 0, windowApplied_ = 0;
};

}  // namespace orbit
