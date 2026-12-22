#include "aaudio_output.h"
#include <android/log.h>

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "orbit-audio", __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, "orbit-audio", __VA_ARGS__)

namespace orbit {

bool AAudioOutput::open(double sourceRate) {
    std::lock_guard<std::mutex> lock(mutex_);
    sourceRate_ = sourceRate;
    AAudioStreamBuilder* b = nullptr;
    if (AAudio_createStreamBuilder(&b) != AAUDIO_OK) return false;
    AAudioStreamBuilder_setFormat(b, AAUDIO_FORMAT_PCM_I16);
    AAudioStreamBuilder_setChannelCount(b, 2);
    AAudioStreamBuilder_setSampleRate(b, int32_t(sourceRate));  // a hint; device may differ
    AAudioStreamBuilder_setPerformanceMode(b, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
    AAudioStreamBuilder_setSharingMode(b, AAUDIO_SHARING_MODE_SHARED);
    AAudioStreamBuilder_setDataCallback(b, &AAudioOutput::dataCb, this);
    AAudioStreamBuilder_setErrorCallback(b, &AAudioOutput::errorCb, this);
    aaudio_result_t res = AAudioStreamBuilder_openStream(b, &stream_);
    AAudioStreamBuilder_delete(b);
    if (res != AAUDIO_OK) {
        LOGW("openStream failed: %s", AAudio_convertResultToText(res));
        stream_ = nullptr;
        return false;
    }
    deviceRate_ = AAudioStream_getSampleRate(stream_);
    step_ = sourceRate_.load() / double(deviceRate_.load());
    phase_ = 0;
    // Two bursts of buffering: low latency without crackle on most phones.
    AAudioStream_setBufferSizeInFrames(stream_, AAudioStream_getFramesPerBurst(stream_) * 2);
    needsRestart_ = false;
    LOGI("AAudio open: device %d Hz, core %.0f Hz, burst %d", deviceRate_.load(), sourceRate_.load(),
         AAudioStream_getFramesPerBurst(stream_));
    return true;
}

void AAudioOutput::close() {
    std::lock_guard<std::mutex> lock(mutex_);
    if (stream_) {
        AAudioStream_requestStop(stream_);
        AAudioStream_close(stream_);
        stream_ = nullptr;
    }
    started_ = false;
}

void AAudioOutput::start() {
    std::lock_guard<std::mutex> lock(mutex_);
    if (stream_ && AAudioStream_requestStart(stream_) == AAUDIO_OK) started_ = true;
}

void AAudioOutput::pause() {
    std::lock_guard<std::mutex> lock(mutex_);
    if (stream_) AAudioStream_requestPause(stream_);
    started_ = false;
}

bool AAudioOutput::restart() {
    bool wasStarted = started_;
    close();
    if (!open(sourceRate_.load())) return false;
    if (wasStarted) start();
    return true;
}

aaudio_data_callback_result_t AAudioOutput::dataCb(AAudioStream*, void* user, void* audio, int32_t frames) {
    static_cast<AAudioOutput*>(user)->fill(static_cast<int16_t*>(audio), frames);
    return AAUDIO_CALLBACK_RESULT_CONTINUE;
}

void AAudioOutput::errorCb(AAudioStream*, void* user, aaudio_result_t error) {
    // Headphones unplugged / BT connected etc. Must not reopen on this thread.
    LOGW("AAudio error %s -> restart requested", AAudio_convertResultToText(error));
    static_cast<AAudioOutput*>(user)->needsRestart_ = true;
}

void AAudioOutput::fill(int16_t* out, int32_t frames) {
    // Linear-interpolating resampler; on underrun we hold the last sample (no click).
    const double step = step_.load(std::memory_order_relaxed);
    const float target = muted_ ? 0.f : volume_.load(std::memory_order_relaxed);
    for (int32_t i = 0; i < frames; ++i) {
        while (phase_ >= 1.0) {
            prev_[0] = next_[0];
            prev_[1] = next_[1];
            int16_t s[2];
            if (ring_.read(s, 1) == 1) { next_[0] = s[0]; next_[1] = s[1]; }
            phase_ -= 1.0;
        }
        float t = float(phase_);
        int16_t l = int16_t(prev_[0] + (next_[0] - prev_[0]) * t);
        int16_t r = int16_t(prev_[1] + (next_[1] - prev_[1]) * t);
        gain_ += (target - gain_) * 0.005f;   // glide: no click when the volume changes
        out[i * 2] = int16_t(l * gain_);
        out[i * 2 + 1] = int16_t(r * gain_);
        phase_ += step;
    }
}

}  // namespace orbit
