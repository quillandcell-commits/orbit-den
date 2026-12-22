// Owns the EGL display/context (OpenGL ES 3.1) on the emulation thread and shows HwPresenter's
// picture in the SurfaceView's window. The context outlives the window: the core keeps its GPU
// objects while the app is in the background.
#pragma once
#include <EGL/egl.h>
#include <android/native_window.h>
#include "../core/hw_presenter.h"
#include "../core/libretro_core.h"

namespace orbit {

class GlRenderer {
public:
    ~GlRenderer() { destroy(); }

    bool initContext();                   // context + off-screen buffer, no window needed
    bool attach(ANativeWindow* window);
    void detachSurface();                 // window gone; context stays current on a tiny pbuffer
    void destroy();
    bool hasSurface() const { return surface_ != EGL_NO_SURFACE; }
    bool contextLost() const { return lost_; }   // the GPU was reset: the game has to be restarted

    void frame(unsigned w, unsigned h) { presenter_.frame(w, h); }
    void draw(const PresentOptions& o);
    HwPresenter& presenter() { return presenter_; }
    static uintptr_t framebuffer();
    static retro_proc_address_t procAddress(const char* name);

private:
    EGLDisplay display_ = EGL_NO_DISPLAY;
    EGLContext context_ = EGL_NO_CONTEXT;
    EGLSurface surface_ = EGL_NO_SURFACE, pbuffer_ = EGL_NO_SURFACE;
    EGLConfig config_ = nullptr;
    ANativeWindow* window_ = nullptr;
    HwPresenter presenter_;
    bool lost_ = false;
};

}  // namespace orbit
