#include "rewind.h"

#include <cstring>

namespace orbit {
namespace {
// Token stream over 64-bit words: [u32 zeroWords][u32 literalWords][literal words...] ...
// followed by the n % 8 tail bytes XORed raw. Header: u64 byte length.
inline void put32(std::vector<uint8_t>& o, uint32_t v) {
    uint8_t b[4];
    memcpy(b, &v, 4);
    o.insert(o.end(), b, b + 4);
}
inline uint32_t get32(const uint8_t* p) { uint32_t v; memcpy(&v, p, 4); return v; }
}  // namespace

void RewindBuffer::encodeXor(const uint8_t* a, const uint8_t* b, size_t n, std::vector<uint8_t>& out) {
    out.clear();
    uint64_t len = n;
    out.insert(out.end(), reinterpret_cast<uint8_t*>(&len), reinterpret_cast<uint8_t*>(&len) + 8);
    const size_t words = n / 8;
    size_t i = 0;
    while (i < words) {
        size_t z = 0;
        while (i + z < words) {
            uint64_t x, y;
            memcpy(&x, a + (i + z) * 8, 8);
            memcpy(&y, b + (i + z) * 8, 8);
            if (x != y) break;
            ++z;
        }
        size_t lit = 0;
        // literal run continues until we see >= 2 identical words in a row (cheap to re-split)
        while (i + z + lit < words) {
            uint64_t x, y;
            memcpy(&x, a + (i + z + lit) * 8, 8);
            memcpy(&y, b + (i + z + lit) * 8, 8);
            if (x == y) {
                size_t k = i + z + lit + 1;
                uint64_t x2 = 0, y2 = 1;
                if (k < words) { memcpy(&x2, a + k * 8, 8); memcpy(&y2, b + k * 8, 8); }
                if (k >= words || x2 == y2) break;
            }
            ++lit;
        }
        put32(out, uint32_t(z));
        put32(out, uint32_t(lit));
        size_t at = out.size();
        out.resize(at + lit * 8);
        for (size_t k = 0; k < lit; ++k) {
            uint64_t x, y;
            memcpy(&x, a + (i + z + k) * 8, 8);
            memcpy(&y, b + (i + z + k) * 8, 8);
            uint64_t d = x ^ y;
            memcpy(out.data() + at + k * 8, &d, 8);
        }
        i += z + lit;
    }
    for (size_t t = words * 8; t < n; ++t) out.push_back(uint8_t(a[t] ^ b[t]));
}

bool RewindBuffer::applyXor(const std::vector<uint8_t>& delta, std::vector<uint8_t>& state) {
    if (delta.size() < 8) return false;
    uint64_t len;
    memcpy(&len, delta.data(), 8);
    if (len != state.size()) return false;
    const size_t words = state.size() / 8;
    size_t p = 8, i = 0;
    while (i < words) {
        if (p + 8 > delta.size()) return false;
        uint32_t z = get32(&delta[p]), lit = get32(&delta[p + 4]);
        p += 8;
        i += z;
        if (i + lit > words || p + size_t(lit) * 8 > delta.size()) return false;
        for (uint32_t k = 0; k < lit; ++k) {
            uint64_t s, d;
            memcpy(&s, state.data() + (i + k) * 8, 8);
            memcpy(&d, delta.data() + p + size_t(k) * 8, 8);
            s ^= d;
            memcpy(state.data() + (i + k) * 8, &s, 8);
        }
        p += size_t(lit) * 8;
        i += lit;
    }
    for (size_t t = words * 8; t < state.size(); ++t) {
        if (p >= delta.size()) return false;
        state[t] ^= delta[p++];
    }
    return true;
}

void RewindBuffer::push(const std::vector<uint8_t>& state) {
    if (state.empty()) return;
    if (current_.size() != state.size()) {   // first state, or the core changed its state size
        clear();
        current_ = state;
        return;
    }
    // delta turns the NEW state back into the previous one
    encodeXor(state.data(), current_.data(), state.size(), scratch_);
    deltaBytes_ += scratch_.size();
    deltas_.emplace_back(scratch_.begin(), scratch_.end());
    current_ = state;
    trim();
}

bool RewindBuffer::stepBack(std::vector<uint8_t>& out) {
    if (current_.empty()) return false;
    if (deltas_.empty()) { out = current_; return false; }
    if (!applyXor(deltas_.back(), current_)) { clear(); return false; }
    deltaBytes_ -= deltas_.back().size();
    deltas_.pop_back();
    out = current_;
    return true;
}

void RewindBuffer::clear() {
    current_.clear();
    deltas_.clear();
    deltaBytes_ = 0;
}

void RewindBuffer::trim() {
    while (!deltas_.empty() && bytesUsed() > maxBytes_) {
        deltaBytes_ -= deltas_.front().size();
        deltas_.pop_front();   // forget the oldest step
    }
}

}  // namespace orbit
