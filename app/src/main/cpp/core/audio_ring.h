// Lock-free single-producer / single-consumer ring of interleaved stereo int16.
// Producer = emulation thread (core audio callback); consumer = AAudio callback.
#pragma once
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <vector>

namespace orbit {

class AudioRing {
public:
    explicit AudioRing(size_t capacityFrames) : buf_((capacityFrames + 1) * 2), cap_(capacityFrames + 1) {}

    size_t capacity() const { return cap_ - 1; }
    size_t available() const {
        size_t w = write_.load(std::memory_order_acquire), r = read_.load(std::memory_order_acquire);
        return (w + cap_ - r) % cap_;
    }

    // Returns frames written (drops the excess if full — better than blocking the emulator).
    size_t write(const int16_t* src, size_t frames) {
        size_t w = write_.load(std::memory_order_relaxed);
        size_t r = read_.load(std::memory_order_acquire);
        size_t space = (r + cap_ - w - 1) % cap_;
        if (frames > space) frames = space;
        for (size_t i = 0; i < frames; ++i) {
            buf_[w * 2] = src[i * 2];
            buf_[w * 2 + 1] = src[i * 2 + 1];
            w = (w + 1) % cap_;
        }
        write_.store(w, std::memory_order_release);
        return frames;
    }

    // Reads up to `frames`; returns frames actually read. Consumer thread only.
    size_t read(int16_t* dst, size_t frames) {
        size_t w = write_.load(std::memory_order_acquire);
        if (clearRequested_.exchange(false, std::memory_order_acq_rel)) {
            read_.store(w, std::memory_order_release);   // consumer owns read_: drop everything queued
        }
        size_t r = read_.load(std::memory_order_relaxed);
        size_t avail = (w + cap_ - r) % cap_;
        if (frames > avail) frames = avail;
        for (size_t i = 0; i < frames; ++i) {
            dst[i * 2] = buf_[r * 2];
            dst[i * 2 + 1] = buf_[r * 2 + 1];
            r = (r + 1) % cap_;
        }
        read_.store(r, std::memory_order_release);
        return frames;
    }

    // Any thread: asks the consumer to discard what's queued on its next read().
    // (read_ is only ever written by the consumer, so this can't race with it.)
    void clear() { clearRequested_.store(true, std::memory_order_release); }

private:
    std::vector<int16_t> buf_;
    size_t cap_;
    std::atomic<size_t> write_{0}, read_{0};
    std::atomic<bool> clearRequested_{false};
};

}  // namespace orbit
