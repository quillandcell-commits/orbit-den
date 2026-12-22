#include "libretro_core.h"
#include "vfs.h"

#include <dlfcn.h>
#include <cstdarg>
#include <cstdio>
#include <cstring>
#include <atomic>

namespace orbit {

namespace {
std::atomic<LibretroCore*> g_live{nullptr};
LibretroCore::LogSink g_logSink;

void logf(int level, const char* fmt, ...) {
    char buf[1024];
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(buf, sizeof buf, fmt, ap);
    va_end(ap);
    if (g_logSink) g_logSink(level, buf);
    else fprintf(stderr, "[orbit] %s\n", buf);
}
}  // namespace

LibretroCore::LibretroCore() = default;

LibretroCore::~LibretroCore() { close(); }

void LibretroCore::setLogSink(LogSink s) { g_logSink = std::move(s); }

template <typename T>
bool LibretroCore::sym(T& fn, const char* name, std::string* error) {
    fn = reinterpret_cast<T>(dlsym(handle_, name));
    if (!fn && error) *error = std::string("core is missing symbol ") + name;
    return fn != nullptr;
}

bool LibretroCore::open(const std::string& libPath, std::string* error) {
    LibretroCore* expected = nullptr;
    if (!g_live.compare_exchange_strong(expected, this)) {
        if (error) *error = "another core instance is already live";
        return false;
    }
    handle_ = dlopen(libPath.c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!handle_) {
        if (error) *error = std::string("dlopen failed: ") + dlerror();
        g_live = nullptr;
        return false;
    }
    bool ok = sym(retro_init_, "retro_init", error) && sym(retro_deinit_, "retro_deinit", error) &&
              sym(retro_api_version_, "retro_api_version", error) &&
              sym(retro_get_system_info_, "retro_get_system_info", error) &&
              sym(retro_get_system_av_info_, "retro_get_system_av_info", error) &&
              sym(retro_set_environment_, "retro_set_environment", error) &&
              sym(retro_set_video_refresh_, "retro_set_video_refresh", error) &&
              sym(retro_set_audio_sample_, "retro_set_audio_sample", error) &&
              sym(retro_set_audio_sample_batch_, "retro_set_audio_sample_batch", error) &&
              sym(retro_set_input_poll_, "retro_set_input_poll", error) &&
              sym(retro_set_input_state_, "retro_set_input_state", error) &&
              sym(retro_set_controller_port_device_, "retro_set_controller_port_device", error) &&
              sym(retro_reset_, "retro_reset", error) && sym(retro_run_, "retro_run", error) &&
              sym(retro_serialize_size_, "retro_serialize_size", error) &&
              sym(retro_serialize_, "retro_serialize", error) &&
              sym(retro_unserialize_, "retro_unserialize", error) &&
              sym(retro_load_game_, "retro_load_game", error) &&
              sym(retro_unload_game_, "retro_unload_game", error) &&
              sym(retro_get_memory_data_, "retro_get_memory_data", error) &&
              sym(retro_get_memory_size_, "retro_get_memory_size", error);
    if (!ok) { close(); return false; }
    // Optional: cheats (absent from a core = feature just reports unavailable).
    retro_cheat_reset_ = reinterpret_cast<void (*)()>(dlsym(handle_, "retro_cheat_reset"));
    retro_cheat_set_ = reinterpret_cast<void (*)(unsigned, bool, const char*)>(dlsym(handle_, "retro_cheat_set"));

    retro_den_flush_ = reinterpret_cast<void (*)()>(dlsym(handle_, "retro_den_flush"));

    if (retro_api_version_() != RETRO_API_VERSION) {
        if (error) *error = "core libretro API version mismatch";
        close();
        return false;
    }
    retro_system_info info{};
    retro_get_system_info_(&info);
    coreName_ = info.library_name ? info.library_name : "";
    coreVersion_ = info.library_version ? info.library_version : "";

    retro_set_environment_(&LibretroCore::envCb);
    retro_set_video_refresh_(&LibretroCore::videoCb);
    retro_set_audio_sample_(&LibretroCore::audioSampleCb);
    retro_set_audio_sample_batch_(&LibretroCore::audioBatchCb);
    retro_set_input_poll_(&LibretroCore::inputPollCb);
    retro_set_input_state_(&LibretroCore::inputStateCb);
    retro_init_();
    inited_ = true;
    logf(RETRO_LOG_INFO, "core loaded: %s %s", coreName_.c_str(), coreVersion_.c_str());
    return true;
}

void LibretroCore::close() {
    if (gameLoaded_) unloadGame();
    if (inited_ && retro_deinit_) retro_deinit_();
    inited_ = false;
    // The core .so is intentionally NOT dlclose()d: its worker threads and static
    // state make unloading unsafe, and re-dlopen() returns the same handle anyway.
    handle_ = nullptr;
    hasDiskCb_ = false;
    LibretroCore* self = this;
    g_live.compare_exchange_strong(self, nullptr);
}

void LibretroCore::setOption(const std::string& key, const std::string& value) {
    std::lock_guard<std::mutex> lock(optionsMutex_);
    auto& slot = options_[key];
    if (slot && *slot == value) return;
    if (slot) retiredOptions_.push_back(slot);   // tiny, and options change rarely
    slot = std::make_shared<const std::string>(value);
    optionsDirty_ = true;
}

bool LibretroCore::loadGame(const std::string& path, std::string* error) {
    if (!inited_) { if (error) *error = "core not open"; return false; }
    if (gameLoaded_) unloadGame();
    hwRequested_ = shutdown_ = false;
    retro_game_info game{};
    game.path = path.c_str();  // the core sets need_fullpath = true
    if (!retro_load_game_(&game)) {
        if (error) *error = "core rejected the game (unsupported or unreadable file)";
        return false;
    }
    gameLoaded_ = true;
    refreshAvInfo();
    for (unsigned p = 0; p < kPorts; ++p) retro_set_controller_port_device_(p, RETRO_DEVICE_JOYPAD);
    logf(RETRO_LOG_INFO, "game loaded: %ux%u @ %.3f fps, %.0f Hz audio", av_.baseWidth,
         av_.baseHeight, av_.fps, av_.sampleRate);
    return true;
}

void LibretroCore::unloadGame() {
    if (gameLoaded_ && retro_unload_game_) retro_unload_game_();
    gameLoaded_ = false;
}

void LibretroCore::refreshAvInfo() {
    retro_system_av_info info{};
    retro_get_system_av_info_(&info);
    av_.baseWidth = info.geometry.base_width;
    av_.baseHeight = info.geometry.base_height;
    av_.maxWidth = info.geometry.max_width;
    av_.maxHeight = info.geometry.max_height;
    av_.aspectRatio = info.geometry.aspect_ratio > 0
                          ? info.geometry.aspect_ratio
                          : float(info.geometry.base_width) / float(info.geometry.base_height);
    av_.fps = info.timing.fps;
    av_.sampleRate = info.timing.sample_rate;
}

void LibretroCore::contextReset() {
    if (gameLoaded_ && hwRequested_ && hw_.context_reset) hw_.context_reset();
}

void LibretroCore::flushBackup() {
    if (gameLoaded_ && retro_den_flush_) retro_den_flush_();
}

void LibretroCore::runFrame() {
    if (gameLoaded_) retro_run_();
}

void LibretroCore::reset() {
    if (gameLoaded_) retro_reset_();
}

// ---- input -------------------------------------------------------------------
void LibretroCore::setButtons(unsigned port, uint16_t mask) {
    if (port >= kPorts) return;
    std::lock_guard<std::mutex> lock(inputMutex_);
    buttons_[port] = mask;
}

void LibretroCore::setAnalog(unsigned port, unsigned stick, int16_t x, int16_t y) {
    if (port >= kPorts || stick > 2) return;
    std::lock_guard<std::mutex> lock(inputMutex_);
    analog_[port][stick][0] = x;
    analog_[port][stick][1] = y;
}

void LibretroCore::setControllerType(unsigned port, unsigned device) {
    if (gameLoaded_ && port < kPorts) retro_set_controller_port_device_(port, device);
}

bool LibretroCore::setCheats(const std::vector<std::string>& codes) {
    if (!gameLoaded_ || !retro_cheat_reset_ || !retro_cheat_set_) return false;
    retro_cheat_reset_();
    for (unsigned i = 0; i < codes.size(); ++i) retro_cheat_set_(i, true, codes[i].c_str());
    return true;
}

// ---- save states -------------------------------------------------------------
size_t LibretroCore::serializeSize() { return gameLoaded_ ? retro_serialize_size_() : 0; }

bool LibretroCore::serialize(std::vector<uint8_t>& out) {
    size_t n = serializeSize();
    if (!n) return false;
    out.resize(n);
    return retro_serialize_(out.data(), n);
}

bool LibretroCore::unserialize(const std::vector<uint8_t>& in) {
    return gameLoaded_ && !in.empty() && retro_unserialize_(in.data(), in.size());
}

// ---- discs -------------------------------------------------------------------
unsigned LibretroCore::discCount() const {
    return hasDiskCb_ && diskCb_.get_num_images ? diskCb_.get_num_images() : 1;
}

unsigned LibretroCore::currentDisc() const {
    return hasDiskCb_ && diskCb_.get_image_index ? diskCb_.get_image_index() : 0;
}

bool LibretroCore::swapDisc(unsigned index) {
    if (!hasDiskCb_ || index >= discCount()) return false;
    const unsigned before = currentDisc();
    if (!diskCb_.set_eject_state(true)) return false;
    if (diskCb_.set_image_index(index) && diskCb_.set_eject_state(false)) return true;
    diskCb_.set_image_index(before);   // unreadable disc: put the old one back, don't leave the tray open
    diskCb_.set_eject_state(false);
    return false;
}

// ---- static callbacks ----------------------------------------------------------
bool LibretroCore::envCb(unsigned cmd, void* data) {
    LibretroCore* self = g_live.load();
    return self ? self->handleEnv(cmd, data) : false;
}

bool LibretroCore::handleEnv(unsigned cmd, void* data) {
    switch (cmd) {
        case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
            *static_cast<const char**>(data) = systemDir_.empty() ? nullptr : systemDir_.c_str();
            return !systemDir_.empty();
        case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:
            *static_cast<const char**>(data) = saveDir_.empty() ? nullptr : saveDir_.c_str();
            return !saveDir_.empty();
        case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT: {
            auto fmt = *static_cast<const retro_pixel_format*>(data);
            if (fmt == RETRO_PIXEL_FORMAT_RGB565) pixelFormat_ = PixelFormat::RGB565;
            else if (fmt == RETRO_PIXEL_FORMAT_XRGB8888) pixelFormat_ = PixelFormat::XRGB8888;
            else pixelFormat_ = PixelFormat::RGB1555;
            return true;
        }
        case RETRO_ENVIRONMENT_SET_HW_RENDER: {
            auto* cb = static_cast<retro_hw_render_callback*>(data);
            const bool gles = cb->context_type == RETRO_HW_CONTEXT_OPENGLES3 || cb->context_type == RETRO_HW_CONTEXT_OPENGLES_VERSION;
            if (!gles || !hwFramebuffer_ || !hwProc_) return false;
            cb->get_current_framebuffer = hwFramebuffer_;
            cb->get_proc_address = hwProc_;
            hw_ = *cb;
            hwRequested_ = true;
            return true;
        }
        case RETRO_ENVIRONMENT_SHUTDOWN:
            shutdown_ = true;
            return true;
        case RETRO_ENVIRONMENT_GET_LOG_INTERFACE:
            static_cast<retro_log_callback*>(data)->log = &LibretroCore::logCb;
            return true;
        case RETRO_ENVIRONMENT_GET_CAN_DUPE:
            *static_cast<bool*>(data) = true;
            return true;
        case RETRO_ENVIRONMENT_GET_INPUT_BITMASKS:
            return true;
        case RETRO_ENVIRONMENT_GET_CORE_OPTIONS_VERSION:
            // 0 => core falls back to the simple SET_VARIABLES API, which is all we need.
            *static_cast<unsigned*>(data) = 0;
            return true;
        case RETRO_ENVIRONMENT_SET_VARIABLES:
        case RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS:
        case RETRO_ENVIRONMENT_SET_CONTROLLER_INFO:
        case RETRO_ENVIRONMENT_SET_SUPPORT_NO_GAME:
            return true;
        case RETRO_ENVIRONMENT_GET_VARIABLE: {
            auto* var = static_cast<retro_variable*>(data);
            std::lock_guard<std::mutex> lock(optionsMutex_);
            auto it = options_.find(var->key ? var->key : "");
            if (it == options_.end()) { var->value = nullptr; return false; }
            var->value = it->second->c_str();   // stays valid for the session (see retiredOptions_)
            return true;
        }
        case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE: {
            std::lock_guard<std::mutex> lock(optionsMutex_);
            *static_cast<bool*>(data) = optionsDirty_;
            optionsDirty_ = false;
            return true;
        }
        case RETRO_ENVIRONMENT_GET_DISK_CONTROL_INTERFACE_VERSION:
            *static_cast<unsigned*>(data) = 1;
            return true;
        case RETRO_ENVIRONMENT_SET_DISK_CONTROL_INTERFACE:
            diskCb_ = *static_cast<const retro_disk_control_callback*>(data);
            hasDiskCb_ = true;
            return true;
        case RETRO_ENVIRONMENT_SET_DISK_CONTROL_EXT_INTERFACE: {
            diskExtCb_ = *static_cast<const retro_disk_control_ext_callback*>(data);
            diskCb_.set_eject_state = diskExtCb_.set_eject_state;
            diskCb_.get_eject_state = diskExtCb_.get_eject_state;
            diskCb_.get_image_index = diskExtCb_.get_image_index;
            diskCb_.set_image_index = diskExtCb_.set_image_index;
            diskCb_.get_num_images = diskExtCb_.get_num_images;
            diskCb_.replace_image_index = diskExtCb_.replace_image_index;
            diskCb_.add_image_index = diskExtCb_.add_image_index;
            hasDiskCb_ = true;
            return true;
        }
        case RETRO_ENVIRONMENT_GET_VFS_INTERFACE: {
            auto* info = static_cast<retro_vfs_interface_info*>(data);
            if (info->required_interface_version > kVfsVersion) return false;
            info->required_interface_version = kVfsVersion;
            info->iface = const_cast<retro_vfs_interface*>(vfsInterface());
            return true;
        }
        case RETRO_ENVIRONMENT_GET_RUMBLE_INTERFACE:
            static_cast<retro_rumble_interface*>(data)->set_rumble_state = &LibretroCore::rumbleCb;
            return true;
        case RETRO_ENVIRONMENT_SET_GEOMETRY:
            if (data) {
                auto* g = static_cast<const retro_game_geometry*>(data);
                av_.baseWidth = g->base_width;
                av_.baseHeight = g->base_height;
                if (g->aspect_ratio > 0) av_.aspectRatio = g->aspect_ratio;
            }
            return true;
        case RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO:
            if (data) {
                auto* i = static_cast<const retro_system_av_info*>(data);
                av_.fps = i->timing.fps;
                av_.sampleRate = i->timing.sample_rate;
                av_.baseWidth = i->geometry.base_width;
                av_.baseHeight = i->geometry.base_height;
            }
            return true;
        default:
            return false;  // unknown/unsupported: libretro cores must cope with "false"
    }
}

void LibretroCore::videoCb(const void* data, unsigned w, unsigned h, size_t pitch) {
    LibretroCore* self = g_live.load();
    // data == NULL means "frame unchanged, show the previous one again" (we allow dupes).
    if (!self || !self->videoSink_) return;
    self->videoSink_(data, w, h, pitch, self->pixelFormat_);
}

void LibretroCore::audioSampleCb(int16_t l, int16_t r) {
    int16_t s[2] = {l, r};
    audioBatchCb(s, 1);
}

size_t LibretroCore::audioBatchCb(const int16_t* data, size_t frames) {
    LibretroCore* self = g_live.load();
    if (self && self->audioSink_ && frames) self->audioSink_(data, frames);
    return frames;
}

void LibretroCore::inputPollCb() {
    LibretroCore* self = g_live.load();
    if (!self) return;
    std::lock_guard<std::mutex> lock(self->inputMutex_);
    memcpy(self->polledButtons_, self->buttons_, sizeof self->buttons_);
    memcpy(self->polledAnalog_, self->analog_, sizeof self->analog_);
}

int16_t LibretroCore::inputStateCb(unsigned port, unsigned device, unsigned index, unsigned id) {
    LibretroCore* self = g_live.load();
    if (!self || port >= kPorts) return 0;
    switch (device & RETRO_DEVICE_MASK) {
        case RETRO_DEVICE_JOYPAD:
            if (id == RETRO_DEVICE_ID_JOYPAD_MASK) return int16_t(self->polledButtons_[port]);
            return (self->polledButtons_[port] >> id) & 1;
        case RETRO_DEVICE_ANALOG:
            if (index == RETRO_DEVICE_INDEX_ANALOG_BUTTON) {   // analog triggers (3D Control Pad)
                if (id == RETRO_DEVICE_ID_JOYPAD_L2) return self->polledAnalog_[port][2][0];
                if (id == RETRO_DEVICE_ID_JOYPAD_R2) return self->polledAnalog_[port][2][1];
                return 0;
            }
            if (index > 1 || id > 1) return 0;
            return self->polledAnalog_[port][index][id];
        default:
            return 0;
    }
}

void LibretroCore::logCb(enum retro_log_level level, const char* fmt, ...) {
    char buf[1024];
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(buf, sizeof buf, fmt, ap);
    va_end(ap);
    size_t n = strlen(buf);
    while (n && (buf[n - 1] == '\n' || buf[n - 1] == '\r')) buf[--n] = 0;
    if (g_logSink) g_logSink(level, buf);
    else fprintf(stderr, "[core] %s\n", buf);
}

bool LibretroCore::rumbleCb(unsigned port, enum retro_rumble_effect effect, uint16_t strength) {
    LibretroCore* self = g_live.load();
    if (self && self->rumbleSink_) self->rumbleSink_(port, effect == RETRO_RUMBLE_STRONG, strength);
    return true;
}

}  // namespace orbit
