package com.quillandcell.orbitden.core

import android.view.Surface

/**
 * JNI declarations for liborbitbridge.so. Only [EmulatorSession]
 * should call these directly.
 */
internal object NativeBridge {
    /** Bare soname: the Android linker finds it inside our APK; loaded first by [load]. */
    const val CORE_LIB = "libyabasanshiro_libretro.so"

    @Volatile private var loaded = false

    fun load() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            System.loadLibrary("yabasanshiro_libretro")  // GPL core (from :core-yabasanshiro)
            System.loadLibrary("orbitbridge")              // our frontend; dlopen()s the core by name
            nativeInitLogging()
            nativeInstallSafVfs()                         // "/saf/..." paths -> SafVfs (SAF file descriptors)
            loaded = true
        }
    }

    external fun nativeChdHeader(coreLib: String, path: String): ByteArray?
    external fun nativeInitLogging()
    external fun nativeInstallSafVfs()
    external fun nativeFlushSaves(handle: Long): Boolean
    external fun nativeCreate(coreLib: String, systemDir: String, saveDir: String, errorOut: Array<String?>): Long
    external fun nativeSetOption(handle: Long, key: String, value: String)
    external fun nativeLoadGame(handle: Long, path: String): String?
    external fun nativeStart(handle: Long)
    external fun nativeSetPaused(handle: Long, paused: Boolean)
    external fun nativeDestroy(handle: Long)
    external fun nativeSetSurface(handle: Long, surface: Surface?)
    external fun nativeSetButtons(handle: Long, port: Int, mask: Int)
    external fun nativeSetAnalog(handle: Long, port: Int, stick: Int, x: Int, y: Int)
    external fun nativeSetFastForward(handle: Long, on: Boolean)
    external fun nativeSetFastForwardSpeed(handle: Long, speed: Int)
    external fun nativeSetCheats(handle: Long, codes: Array<String>): Boolean
    external fun nativeSetVolume(handle: Long, volume: Float)
    external fun nativeSetSmoothing(handle: Long, on: Boolean)
    external fun nativeSaveState(handle: Long, path: String): Boolean
    external fun nativeLoadState(handle: Long, path: String): Boolean
    external fun nativeDiscCount(handle: Long): Int
    external fun nativeCurrentDisc(handle: Long): Int
    external fun nativeSwapDisc(handle: Long, index: Int): Boolean
    external fun nativeReset(handle: Long)
    external fun nativeMeasuredFps(handle: Long): Float
    external fun nativeSetControllerType(handle: Long, port: Int, device: Int)
    external fun nativeGetRumble(handle: Long, port: Int): Int
    external fun nativeSetShader(handle: Long, mode: Int)
    external fun nativeSetRewindEnabled(handle: Long, on: Boolean, maxMb: Int, interval: Int)
    external fun nativeSetRewinding(handle: Long, on: Boolean)
    external fun nativeScreenshot(handle: Long): IntArray?
    external fun nativeCoreVersion(handle: Long): String
    external fun nativeSetRotation(handle: Long, quarterTurns: Int)
    external fun nativeFailed(handle: Long): Boolean
    external fun nativeSetAspectMode(handle: Long, mode: Int)
}
