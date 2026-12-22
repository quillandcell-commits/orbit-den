// Desktop boot test: Mesa (surfaceless EGL, GLES 3.1) + the app's own LibretroCore and HwPresenter.
//   host_test core.so disc frames outprefix [key=value ...] [@frame:action ...]
// actions: press=MASK, release, disc=N, save, load, fsave=FILE, fload=FILE, shot=NAME, res=2x, ax=X,Y, rot=N, shader=N
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl31.h>
#include <dlfcn.h>
#include <sys/stat.h>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <map>
#include "../app/src/main/cpp/core/hw_presenter.h"
#include "../app/src/main/cpp/core/libretro_core.h"
#include "../app/src/main/cpp/core/rewind.h"
using namespace orbit;
static HwPresenter P;
static GLuint out, outTex; static const int OW = 1280, OH = 720;
static void ppm(const std::string& f, const std::vector<uint32_t>& p, unsigned w, unsigned h) { FILE* o = fopen(f.c_str(), "wb"); fprintf(o, "P6\n%u %u\n255\n", w, h); for (auto v : p) { uint8_t b[3] = {uint8_t(v >> 16), uint8_t(v >> 8), uint8_t(v)}; fwrite(b, 1, 3, o); } fclose(o); }
int run(int c, char** a) {
    LibretroCore core; std::string err; unsigned hwf = 0, dup = 0; uint64_t aud = 0, loud = 0; unsigned fw = 0, fh = 0;
    mkdir("sys", 0755); mkdir("save", 0755);
    core.setSystemDirectory("sys"); core.setSaveDirectory("save");
    core.setHwProvider([]() -> uintptr_t { return P.framebuffer(); }, [](const char* n) -> retro_proc_address_t { static void* g = dlopen("libGLESv2.so.2", RTLD_NOW); void* p = dlsym(g, n); return (retro_proc_address_t)(p ? p : (void*)eglGetProcAddress(n)); });
    core.setVideoSink([&](const void* d, unsigned w, unsigned h, size_t, PixelFormat) { if (d) { P.frame(w, h); fw = w; fh = h; ++hwf; } else ++dup; });
    core.setAudioSink([&](const int16_t* s, size_t n) { aud += n; for (size_t i = 0; i < n * 2; ++i) loud += s[i] != 0; });
    core.setLogSink([](int l, const char* m) { if (l >= 1) printf("[core %d] %s\n", l, m); });
    PresentOptions po; std::multimap<int, std::string> acts;
    for (int i = 5; i < c; i++) { std::string s = a[i]; if (s[0] == '@') { size_t k = s.find(':'); acts.emplace(atoi(s.c_str() + 1), s.substr(k + 1)); } else { size_t k = s.find('='); core.setOption(s.substr(0, k), s.substr(k + 1)); } }
    if (!core.open(a[1], &err) || !core.loadGame(a[2], &err)) { printf("FAIL %s\n", err.c_str()); return 1; }
    if (!P.framebuffer() && !P.init(2816, 2048)) { puts("FAIL presenter"); return 1; }
    core.contextReset(); std::vector<uint8_t> st; int N = atoi(a[3]); std::vector<uint32_t> px; unsigned w, h; auto t0 = std::chrono::steady_clock::now();
    for (int f = 0; f < N && !core.shutdownRequested(); ++f) {
        for (auto it = acts.lower_bound(f); it != acts.upper_bound(f); ++it) { std::string s = it->second, v = s.substr(s.find('=') + 1);
            if (!s.rfind("press", 0)) core.setButtons(0, uint16_t(strtol(v.c_str(), 0, 0))); else if (s == "release") core.setButtons(0, 0);
            else if (!s.rfind("cht", 0)) { for (auto& ch : v) if (ch == '_') ch = ' '; core.setCheats({v}); } else if (!s.rfind("dev", 0)) core.setControllerType(0, atoi(v.c_str())); else if (!s.rfind("trg", 0)) { int x, y; sscanf(v.c_str(), "%d,%d", &x, &y); core.setAnalog(0, 2, x, y); } else if (!s.rfind("p7", 0)) { for (int p = 0; p < 7; p++) core.setButtons(p, uint16_t(1 << p)); }
            else if (!s.rfind("disc", 0)) printf("disc %d of %u -> %d\n", atoi(v.c_str()), core.discCount(), core.swapDisc(atoi(v.c_str())));
            else if (!s.rfind("fsave", 0)) { bool ok = core.serialize(st); FILE* o = fopen(v.c_str(), "wb"); fwrite(st.data(), 1, st.size(), o); fclose(o); printf("fsave %d\n", ok); }
            else if (!s.rfind("fload", 0)) { std::vector<uint8_t> b; FILE* i = fopen(v.c_str(), "rb"); fseek(i, 0, SEEK_END); b.resize(ftell(i)); rewind(i); if (fread(b.data(), 1, b.size(), i) != b.size()) puts("short"); fclose(i); printf("fload %d\n", core.unserialize(b)); }
            else if (s == "save") { auto q = std::chrono::steady_clock::now(); bool ok = core.serialize(st); printf("save %d %zu bytes %.1f ms\n", ok, st.size(), std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - q).count()); }
            else if (s == "load") printf("load %d\n", core.unserialize(st)); else if (!s.rfind("res", 0)) core.setOption("yabasanshiro_resolution_mode", v);
            else if (!s.rfind("rot", 0)) po.rotation = atoi(v.c_str()); else if (!s.rfind("shader", 0)) po.shader = atoi(v.c_str()); else if (!s.rfind("ax", 0)) { int x, y; sscanf(v.c_str(), "%d,%d", &x, &y); core.setAnalog(0, 0, x, y); }
            else if (!s.rfind("shot", 0)) { P.capture(px, w, h); ppm(std::string(a[4]) + "_" + v + ".ppm", px, w, h); } }
        core.runFrame(); po.aspect = core.avInfo().aspectRatio; P.present(out, OW, OH, po);
    }
    double s = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
    std::vector<uint8_t> b(OW * OH * 4); glBindFramebuffer(GL_FRAMEBUFFER, out); glReadPixels(0, 0, OW, OH, GL_RGBA, GL_UNSIGNED_BYTE, b.data()); px.resize(OW * OH); for (int y = 0; y < OH; y++) for (int x = 0; x < OW; x++) { uint8_t* p = &b[((OH - 1 - y) * OW + x) * 4]; px[y * OW + x] = p[0] << 16 | p[1] << 8 | p[2]; } ppm(std::string(a[4]) + ".ppm", px, OW, OH);
    printf("RESULT %ux%u hw=%u dupe=%u audio=%llu loud=%llu avfps=%.1f speed=%.0f stopped=%d gl=%x\n", fw, fh, hwf, dup, (unsigned long long)aud, (unsigned long long)loud, core.avInfo().fps, N / s, core.shutdownRequested(), glGetError());
    core.unloadGame(); core.close(); puts("CLOSED"); return 0;
}
int main(int c, char** a) { setvbuf(stdout, nullptr, _IOLBF, 0);
    EGLDisplay d = eglGetPlatformDisplay(EGL_PLATFORM_SURFACELESS_MESA, EGL_DEFAULT_DISPLAY, 0); eglInitialize(d, 0, 0); eglBindAPI(EGL_OPENGL_ES_API);
    EGLint at[] = {EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT, EGL_NONE}; EGLConfig cf; EGLint n; eglChooseConfig(d, at, &cf, 1, &n);
    if (getenv("KEEP")) dlopen(a[1], RTLD_NOW | RTLD_LOCAL | RTLD_NODELETE); int rep = getenv("REPEAT") ? atoi(getenv("REPEAT")) : 1, rc = 0;
    for (int i = 0; i < rep; i++) { // each game gets a new context, like the app
        EGLint ca[] = {EGL_CONTEXT_MAJOR_VERSION, 3, EGL_CONTEXT_MINOR_VERSION, 1, EGL_NONE}; EGLContext x = eglCreateContext(d, cf, 0, ca); eglMakeCurrent(d, EGL_NO_SURFACE, EGL_NO_SURFACE, x);
        glGenFramebuffers(1, &out); glGenTextures(1, &outTex); glBindTexture(GL_TEXTURE_2D, outTex); glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGBA8, OW, OH); glBindFramebuffer(GL_FRAMEBUFFER, out); glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, outTex, 0);
        rc |= run(c, a); P.destroy(); eglMakeCurrent(d, 0, 0, 0); eglDestroyContext(d, x); fflush(stdout);
    }
    return rc;
}
