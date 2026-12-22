#include "hw_presenter.h"

#include <algorithm>

namespace orbit {
namespace {
const char* kVs = R"(#version 300 es
layout(location = 0) in vec2 aPos;
uniform int uRot;        // quarter turns clockwise
out vec2 vUv;            // 0..1 across the game frame, v up (the core draws bottom-left first)
void main() {
    vec2 uv = aPos * 0.5 + 0.5;
    if (uRot == 1) uv = vec2(1.0 - uv.y, uv.x);
    else if (uRot == 2) uv = 1.0 - uv;
    else if (uRot == 3) uv = vec2(uv.y, 1.0 - uv.x);
    vUv = uv;
    gl_Position = vec4(aPos, 0.0, 1.0);
}
)";
const char* kFs = R"(#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uTex;
uniform vec2 uScale;     // fraction of the texture holding the frame
uniform int uMode;       // 0 none, 1 scanlines, 2 CRT
uniform vec2 uSrc;       // frame size in console pixels
uniform vec2 uOut;       // viewport size in screen pixels
out vec4 color;

vec3 fetch(vec2 uv) { vec4 c = texture(uTex, uv * uScale); return c.rgb; }

void main() {
    vec2 uv = vUv;
    if (uMode == 2) {                              // gentle barrel curvature
        vec2 cc = uv - 0.5;
        uv = 0.5 + cc * (1.0 + 0.10 * dot(cc, cc));
        if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) { color = vec4(0.0, 0.0, 0.0, 1.0); return; }
    }
    vec3 c = fetch(uv);
    if (uMode >= 1 && uOut.y >= uSrc.y * 1.5) {    // only when there's room to draw the lines
        float lines = uSrc.y;                      // the console's own line count, whatever the upscaling
        float f = fract(uv.y * lines);
        float scan = 1.0 - (uMode == 2 ? 0.45 : 0.32) * pow(abs(f - 0.5) * 2.0, 2.0);
        c *= scan * (uMode == 2 ? 1.18 : 1.10);    // compensate the lost brightness
    }
    if (uMode == 2) {
        int col = int(mod(gl_FragCoord.x, 3.0));   // aperture-grille style RGB mask
        vec3 mask = col == 0 ? vec3(1.0, 0.82, 0.82) : col == 1 ? vec3(0.82, 1.0, 0.82) : vec3(0.82, 0.82, 1.0);
        c *= mask;
        vec2 v = vUv * (1.0 - vUv.yx);
        c *= clamp(pow(v.x * v.y * 18.0, 0.18), 0.0, 1.0);   // vignette
    }
    color = vec4(clamp(c, 0.0, 1.0), 1.0);
}
)";

GLuint compile(GLenum type, const char* src) {
    GLuint s = glCreateShader(type);
    glShaderSource(s, 1, &src, nullptr);
    glCompileShader(s);
    GLint ok = 0;
    glGetShaderiv(s, GL_COMPILE_STATUS, &ok);
    if (!ok) { glDeleteShader(s); return 0; }
    return s;
}
}  // namespace

bool HwPresenter::init(unsigned maxW, unsigned maxH) {
    GLuint vs = compile(GL_VERTEX_SHADER, kVs), fs = compile(GL_FRAGMENT_SHADER, kFs);
    if (!vs || !fs) return false;
    program_ = glCreateProgram();
    glAttachShader(program_, vs);
    glAttachShader(program_, fs);
    glLinkProgram(program_);
    glDeleteShader(vs);
    glDeleteShader(fs);
    GLint ok = 0;
    glGetProgramiv(program_, GL_LINK_STATUS, &ok);
    if (!ok) return false;
    uScale_ = glGetUniformLocation(program_, "uScale");
    uMode_ = glGetUniformLocation(program_, "uMode");
    uSrc_ = glGetUniformLocation(program_, "uSrc");
    uOut_ = glGetUniformLocation(program_, "uOut");
    uRot_ = glGetUniformLocation(program_, "uRot");
    uTex_ = glGetUniformLocation(program_, "uTex");

    const float quad[] = {-1, -1, 1, -1, -1, 1, 1, 1};
    glGenVertexArrays(1, &vao_);
    glGenBuffers(1, &vbo_);
    glBindVertexArray(vao_);
    glBindBuffer(GL_ARRAY_BUFFER, vbo_);
    glBufferData(GL_ARRAY_BUFFER, sizeof quad, quad, GL_STATIC_DRAW);
    glEnableVertexAttribArray(0);
    glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 0, nullptr);
    glBindVertexArray(0);
    glBindBuffer(GL_ARRAY_BUFFER, 0);

    GLint limit = 2048;
    glGetIntegerv(GL_MAX_TEXTURE_SIZE, &limit);
    texW_ = std::min(maxW, unsigned(limit));
    texH_ = std::min(maxH, unsigned(limit));
    glGenTextures(1, &color_);
    glBindTexture(GL_TEXTURE_2D, color_);
    glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGBA8, GLsizei(texW_), GLsizei(texH_));
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    glGenRenderbuffers(1, &depth_);
    glBindRenderbuffer(GL_RENDERBUFFER, depth_);
    glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH24_STENCIL8, GLsizei(texW_), GLsizei(texH_));
    glGenFramebuffers(1, &fbo_);
    glBindFramebuffer(GL_FRAMEBUFFER, fbo_);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, color_, 0);
    glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_STENCIL_ATTACHMENT, GL_RENDERBUFFER, depth_);
    bool complete = glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE;
    glClearColor(0, 0, 0, 1);
    glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT | GL_STENCIL_BUFFER_BIT);
    glBindTexture(GL_TEXTURE_2D, 0);
    glBindRenderbuffer(GL_RENDERBUFFER, 0);
    return complete;
}

void HwPresenter::destroy() {
    if (fbo_) glDeleteFramebuffers(1, &fbo_);
    if (color_) glDeleteTextures(1, &color_);
    if (depth_) glDeleteRenderbuffers(1, &depth_);
    if (vbo_) glDeleteBuffers(1, &vbo_);
    if (vao_) glDeleteVertexArrays(1, &vao_);
    if (program_) glDeleteProgram(program_);
    forget();
}

void HwPresenter::forget() { *this = HwPresenter(); }

void HwPresenter::frame(unsigned w, unsigned h) {
    frameW_ = std::min(w, texW_);
    frameH_ = std::min(h, texH_);
}

void HwPresenter::present(GLuint targetFbo, int sw, int sh, const PresentOptions& o) {
    glBindFramebuffer(GL_FRAMEBUFFER, targetFbo);
    // whatever state the core left behind
    glDisable(GL_DEPTH_TEST);
    glDisable(GL_STENCIL_TEST);
    glDisable(GL_BLEND);
    glDisable(GL_SCISSOR_TEST);
    glDisable(GL_CULL_FACE);
    glColorMask(GL_TRUE, GL_TRUE, GL_TRUE, GL_TRUE);
    glViewport(0, 0, sw, sh);
    glClearColor(0, 0, 0, 1);
    glClear(GL_COLOR_BUFFER_BIT);
    if (!hasFrame() || sw <= 0 || sh <= 0) return;

    const bool turned = o.rotation & 1;
    float aspect = o.aspectMode == 3 ? 16.0f / 9.0f : o.aspect;
    if (turned) aspect = 1.0f / aspect;
    // Lines the console drew (224..256; interlaced and upscaled pictures count the same)
    int lines = int(frameH_);
    while (lines > 300) lines /= 2;
    int vw = sw, vh = sh;
    if (o.aspectMode != 1) {
        vh = int(float(sw) / aspect);
        if (vh > sh) { vh = sh; vw = int(float(sh) * aspect); }
        if (o.aspectMode == 2 && !turned) {
            int k = lines > 0 ? sh / lines : 0;
            int iw = int(float(k * lines) * aspect);
            if (k >= 1 && iw <= sw) { vh = k * lines; vw = iw; }
        }
    }
    glViewport((sw - vw) / 2, (sh - vh) / 2, vw, vh);
    glUseProgram(program_);
    glActiveTexture(GL_TEXTURE0);
    glBindSampler(0, 0);
    glBindTexture(GL_TEXTURE_2D, color_);
    GLint filter = o.smooth ? GL_LINEAR : GL_NEAREST;
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filter);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter);
    glUniform1i(uTex_, 0);
    glUniform2f(uScale_, float(frameW_) / float(texW_), float(frameH_) / float(texH_));
    glUniform1i(uMode_, o.shader);
    glUniform2f(uSrc_, float(frameW_), float(lines));
    glUniform2f(uOut_, float(vw), float(turned ? vw : vh));
    glUniform1i(uRot_, o.rotation & 3);
    glBindVertexArray(vao_);
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    glBindVertexArray(0);
    glBindTexture(GL_TEXTURE_2D, 0);
    glUseProgram(0);
}

bool HwPresenter::capture(std::vector<uint32_t>& argb, unsigned& w, unsigned& h, unsigned maxW) {
    if (!hasFrame()) return false;
    std::vector<uint8_t> px(size_t(frameW_) * frameH_ * 4);
    glBindFramebuffer(GL_READ_FRAMEBUFFER, fbo_);
    glReadBuffer(GL_COLOR_ATTACHMENT0);
    glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
    glPixelStorei(GL_PACK_ROW_LENGTH, 0);
    glPixelStorei(GL_PACK_SKIP_ROWS, 0);
    glPixelStorei(GL_PACK_SKIP_PIXELS, 0);
    glPixelStorei(GL_PACK_ALIGNMENT, 4);
    glReadPixels(0, 0, GLsizei(frameW_), GLsizei(frameH_), GL_RGBA, GL_UNSIGNED_BYTE, px.data());
    unsigned step = 1;
    while (frameW_ / step > maxW) ++step;
    w = frameW_ / step;
    h = frameH_ / step;
    argb.resize(size_t(w) * h);
    for (unsigned y = 0; y < h; ++y) {
        const uint8_t* row = &px[size_t(frameH_ - 1 - y * step) * frameW_ * 4];
        for (unsigned x = 0; x < w; ++x) {
            const uint8_t* p = row + size_t(x) * step * 4;
            argb[size_t(y) * w + x] = 0xFF000000u | (uint32_t(p[0]) << 16) | (uint32_t(p[1]) << 8) | p[2];
        }
    }
    return true;
}

}  // namespace orbit
