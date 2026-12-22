// Bridges the native VFS (core/vfs.h) to Kotlin's SafVfs, which resolves
// "/saf/<folderId>/<relative path>" inside a Storage Access Framework tree and
// returns a detached file descriptor. Called from whichever core thread opens a
// file (load thread, async CD thread...), so threads are attached on demand.
#include <android/log.h>
#include <jni.h>
#include <pthread.h>

#include "../core/vfs.h"

#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "orbit-vfs", __VA_ARGS__)

namespace {
JavaVM* g_vm = nullptr;
jclass g_safVfs = nullptr;             // global ref, resolved on a Java thread in JNI_OnLoad
jmethodID g_openFd = nullptr, g_stat = nullptr;
pthread_key_t g_detachKey;

// Returns a JNIEnv for this thread, attaching it (and detaching on thread exit) if needed.
JNIEnv* env() {
    JNIEnv* e = nullptr;
    if (g_vm->GetEnv(reinterpret_cast<void**>(&e), JNI_VERSION_1_6) == JNI_OK) return e;
#ifdef __ANDROID__
    if (g_vm->AttachCurrentThread(&e, nullptr) != JNI_OK) return nullptr;   // NDK: JNIEnv**
#else
    if (g_vm->AttachCurrentThread(reinterpret_cast<void**>(&e), nullptr) != JNI_OK) return nullptr;
#endif
    pthread_setspecific(g_detachKey, e);   // non-null value => destructor runs at thread exit
    return e;
}

class SafVfsProvider : public orbit::VfsProvider {
public:
    int openFd(const std::string& path, bool write) override {
        JNIEnv* e = env();
        if (!e) return -1;
        jstring jp = e->NewStringUTF(path.c_str());
        jint fd = e->CallStaticIntMethod(g_safVfs, g_openFd, jp, jboolean(write));
        e->DeleteLocalRef(jp);
        if (e->ExceptionCheck()) { e->ExceptionDescribe(); e->ExceptionClear(); return -1; }
        return fd;
    }
    bool stat(const std::string& path, int64_t* size, bool* isDir) override {
        JNIEnv* e = env();
        if (!e) return false;
        jstring jp = e->NewStringUTF(path.c_str());
        auto arr = static_cast<jlongArray>(e->CallStaticObjectMethod(g_safVfs, g_stat, jp));
        e->DeleteLocalRef(jp);
        if (e->ExceptionCheck()) { e->ExceptionDescribe(); e->ExceptionClear(); return false; }
        if (!arr) return false;
        jlong v[2] = {0, 0};
        e->GetLongArrayRegion(arr, 0, 2, v);
        e->DeleteLocalRef(arr);
        *size = v[0];
        *isDir = v[1] != 0;
        return true;
    }
};
}  // namespace

extern "C" JNIEXPORT jint JNI_OnLoad(JavaVM* vm, void*) {
    g_vm = vm;
    pthread_key_create(&g_detachKey, [](void*) { g_vm->DetachCurrentThread(); });
    JNIEnv* e = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&e), JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
    jclass c = e->FindClass("com/quillandcell/orbitden/core/SafVfs");
    if (!c) { e->ExceptionClear(); LOGE("SafVfs class not found"); return JNI_VERSION_1_6; }
    g_safVfs = static_cast<jclass>(e->NewGlobalRef(c));
    g_openFd = e->GetStaticMethodID(g_safVfs, "openFd", "(Ljava/lang/String;Z)I");
    g_stat = e->GetStaticMethodID(g_safVfs, "stat", "(Ljava/lang/String;)[J");
    if (!g_openFd || !g_stat) { e->ExceptionClear(); LOGE("SafVfs methods missing"); g_safVfs = nullptr; }
    return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT void JNICALL
Java_com_quillandcell_orbitden_core_NativeBridge_nativeInstallSafVfs(JNIEnv*, jobject) {
    if (g_safVfs) orbit::setVfsProvider(std::make_shared<SafVfsProvider>(), "/saf/");
}
