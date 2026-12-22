// The off-screen picture the core draws into (GPU rendering), and the final pass that puts it on
// screen: aspect ratio, rotation, scanline / CRT filters. Plain OpenGL ES 3 with no Android types,
// so the desktop tests in native-tests/ run exactly this code.
#pragma once
#include <GLES3/gl3.h>
#include <cstdint>
#include <vector>

namespace orbit {

struct PresentOptions {
    float aspect = 4.0f / 3.0f;
    bool smooth = true;
    int shader = 0;      // 0 = none, 1 = scanlines, 2 = CRT
    int aspectMode = 0;  // 0 = original, 1 = stretch, 2 = integer scale, 3 = 16:9
    int rotation = 0;    // quarter turns clockwise (vertical shooters)
};

class HwPresenter {
public:
    // Call with the GL context current. The buffer fits the largest output the core can make, so
    // the resolution can change while playing.
    bool init(unsigned maxW, unsigned maxH);
    void destroy();     // context current
    void forget();      // context already lost: just drop the names
    GLuint framebuffer() const { return fbo_; }
    void frame(unsigned w, unsigned h);
    bool hasFrame() const { return frameW_ && frameH_; }
    void present(GLuint targetFbo, int surfaceW, int surfaceH, const PresentOptions& o);
    // Copy of the last frame, top row first, 0xAARRGGBB; scaled down so w <= maxW.
    bool capture(std::vector<uint32_t>& argb, unsigned& w, unsigned& h, unsigned maxW = 640);

private:
    GLuint program_ = 0, vao_ = 0, vbo_ = 0, fbo_ = 0, color_ = 0, depth_ = 0;
    GLint uScale_ = -1, uMode_ = -1, uSrc_ = -1, uOut_ = -1, uRot_ = -1, uTex_ = -1;
    unsigned texW_ = 0, texH_ = 0, frameW_ = 0, frameH_ = 0;
};

}  // namespace orbit
