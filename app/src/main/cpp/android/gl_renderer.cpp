#include "gl_renderer.h"

#include <android/log.h>
#include <dlfcn.h>

#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "orbit-gl", __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "orbit-gl", __VA_ARGS__)

namespace orbit {
namespace {
GlRenderer* g_live = nullptr;   // the core asks for its framebuffer through a plain C callback
// Largest picture the core makes: 704x512 (interlaced hi-res) at 4x.
constexpr unsigned kMaxW = 704 * 4, kMaxH = 512 * 4;
}  // namespace

uintptr_t GlRenderer::framebuffer() { return g_live ? g_live->presenter_.framebuffer() : 0; }

retro_proc_address_t GlRenderer::procAddress(const char* name) {
    // Older Android versions don't return core functions from eglGetProcAddress.
    static void* gles = dlopen("libGLESv3.so", RTLD_NOW | RTLD_LOCAL);
    if (gles)
        if (void* p = dlsym(gles, name)) return reinterpret_cast<retro_proc_address_t>(p);
    return reinterpret_cast<retro_proc_address_t>(eglGetProcAddress(name));
}

bool GlRenderer::initContext() {
    display_ = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (display_ == EGL_NO_DISPLAY || !eglInitialize(display_, nullptr, nullptr)) { LOGE("eglInitialize failed"); return false; }
    const EGLint attrs[] = {EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT, EGL_SURFACE_TYPE, EGL_WINDOW_BIT | EGL_PBUFFER_BIT,
                            EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8, EGL_NONE};
    EGLint n = 0;
    if (!eglChooseConfig(display_, attrs, &config_, 1, &n) || n < 1) { LOGE("no EGL config"); return false; }
    const EGLint es31[] = {EGL_CONTEXT_MAJOR_VERSION, 3, EGL_CONTEXT_MINOR_VERSION, 1, EGL_NONE};
    const EGLint es3[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
    context_ = eglCreateContext(display_, config_, EGL_NO_CONTEXT, es31);
    if (context_ == EGL_NO_CONTEXT) context_ = eglCreateContext(display_, config_, EGL_NO_CONTEXT, es3);
    if (context_ == EGL_NO_CONTEXT) { LOGE("eglCreateContext failed: 0x%x", eglGetError()); return false; }
    const EGLint pb[] = {EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE};
    pbuffer_ = eglCreatePbufferSurface(display_, config_, pb);
    if (pbuffer_ == EGL_NO_SURFACE || !eglMakeCurrent(display_, pbuffer_, pbuffer_, context_)) { LOGE("pbuffer failed: 0x%x", eglGetError()); return false; }
    LOGI("%s | %s", glGetString(GL_RENDERER), glGetString(GL_VERSION));
    g_live = this;
    lost_ = false;
    return presenter_.init(kMaxW, kMaxH);
}

bool GlRenderer::attach(ANativeWindow* window) {
    if (context_ == EGL_NO_CONTEXT) return false;
    detachSurface();
    window_ = window;
    ANativeWindow_acquire(window_);
    surface_ = eglCreateWindowSurface(display_, config_, window_, nullptr);
    if (surface_ == EGL_NO_SURFACE || !eglMakeCurrent(display_, surface_, surface_, context_)) {
        LOGE("window surface failed: 0x%x", eglGetError());
        detachSurface();
        return false;
    }
    eglSwapInterval(display_, 0);   // the emulator paces itself
    return true;
}

void GlRenderer::detachSurface() {
    if (display_ != EGL_NO_DISPLAY && context_ != EGL_NO_CONTEXT) eglMakeCurrent(display_, pbuffer_, pbuffer_, context_);
    if (surface_ != EGL_NO_SURFACE) eglDestroySurface(display_, surface_);
    surface_ = EGL_NO_SURFACE;
    if (window_) ANativeWindow_release(window_);
    window_ = nullptr;
}

void GlRenderer::destroy() {
    if (display_ == EGL_NO_DISPLAY) return;
    detachSurface();
    if (lost_) presenter_.forget(); else presenter_.destroy();
    eglMakeCurrent(display_, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    if (pbuffer_ != EGL_NO_SURFACE) eglDestroySurface(display_, pbuffer_);
    if (context_ != EGL_NO_CONTEXT) eglDestroyContext(display_, context_);
    // not eglTerminate(): Compose's own renderer shares this process and display
    display_ = EGL_NO_DISPLAY;
    context_ = EGL_NO_CONTEXT;
    pbuffer_ = EGL_NO_SURFACE;
    if (g_live == this) g_live = nullptr;
}

void GlRenderer::draw(const PresentOptions& o) {
    if (!hasSurface()) return;
    EGLint sw = 0, sh = 0;
    eglQuerySurface(display_, surface_, EGL_WIDTH, &sw);
    eglQuerySurface(display_, surface_, EGL_HEIGHT, &sh);
    presenter_.present(0, sw, sh, o);
    if (eglSwapBuffers(display_, surface_)) return;
    const EGLint err = eglGetError();
    if (err == EGL_CONTEXT_LOST) {
        LOGE("GPU context lost");
        lost_ = true;          // the core's GPU objects are gone too: the session reports it
        detachSurface();
    } else if (err == EGL_BAD_SURFACE || err == EGL_BAD_NATIVE_WINDOW) {
        ANativeWindow* w = window_;
        if (w) ANativeWindow_acquire(w);
        detachSurface();
        if (w) { attach(w); ANativeWindow_release(w); }
    }
}

}  // namespace orbit
