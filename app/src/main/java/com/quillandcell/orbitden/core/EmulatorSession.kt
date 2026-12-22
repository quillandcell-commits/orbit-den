package com.quillandcell.orbitden.core

import android.view.Surface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File

/** GPU post-processing presets (gl_renderer.cpp). */
enum class ShaderPreset(val id: Int) { NONE(0), SCANLINES(1), CRT(2) }

/** How the picture fills the screen (gl_renderer.cpp). */
enum class AspectMode(val id: Int) { ORIGINAL(0), WIDE(3), STRETCH(1), INTEGER(2) }

/** libretro device ids for the two pads the console had. */
enum class PadType(val retroDevice: Int) {
    STANDARD(1),      // six-button pad (RETRO_DEVICE_JOYPAD)
    ANALOG(5),        // 3D Control Pad: analog stick and triggers (RETRO_DEVICE_ANALOG)
}

/** What's plugged into the cartridge slot. */
enum class Cartridge(val value: String, val label: String) {
    AUTO("auto", "Automatic"),
    NONE("none", "None"),
    RAM_1M("1M_extended_ram", "1 MB RAM"),
    RAM_4M("4M_extended_ram", "4 MB RAM"),
    BACKUP("32M_backup_ram", "Save memory"),
    ROM("16M_rom", "ROM cartridge");

    companion object { fun of(name: String?) = entries.firstOrNull { it.name == name } ?: AUTO }
}

enum class ConsoleRegion(val value: String, val label: String) {
    AUTO("auto", "Automatic"), JAPAN("japan", "Japan"), USA("north_america", "Americas"), EUROPE("europe", "Europe");

    companion object { fun of(name: String?) = entries.firstOrNull { it.name == name } ?: AUTO }
}

/** Internal 3D resolution. */
enum class Resolution(val value: String, val label: String) {
    ORIGINAL("original", "1×"), X2("2x", "2×"), X4("4x", "4×");

    companion object { fun of(name: String?) = entries.firstOrNull { it.name == name } }
}

/**
 * One running game. Thin Kotlin handle over the native EmuSession (which owns
 * the emulation thread). Create with [open]; always [close] or [closeInBackground].
 *
 * libretro cores are process-wide singletons, so opens and closes are serialised
 * by [lifecycle]: a new game (or the self-test) waits until the previous session
 * has been fully torn down, even when that teardown runs in the background.
 */
class EmulatorSession private constructor(@Volatile private var handle: Long) : Closeable {

    companion object {
        internal val lifecycle = Mutex()

        /**
         * Opens the core and loads a game. Throws [EmulatorException] with a user-readable reason.
         * Not cancellable once native work has started: a caller cancelled mid-open must
         * close the returned session itself (see PlayerViewModel).
         *
         * @param gamePath real path, or a virtual "/saf/<folderId>/..." path served by [SafVfs]
         */
        suspend fun open(
            paths: CorePaths,
            gamePath: String,
            padType: PadType = PadType.STANDARD,
            options: Map<String, String> = emptyMap(),
        ): EmulatorSession = withContext(Dispatchers.IO + NonCancellable) {
            lifecycle.withLock {
                NativeBridge.load()
                val err = arrayOfNulls<String>(1)
                val h = NativeBridge.nativeCreate(NativeBridge.CORE_LIB, paths.system.absolutePath,
                    paths.saves.absolutePath, err)
                if (h == 0L) throw EmulatorException(err[0] ?: "Could not start the emulator core")
                (DEFAULT_OPTIONS + options).forEach { (k, v) -> NativeBridge.nativeSetOption(h, k, v) }
                NativeBridge.nativeLoadGame(h, gamePath)?.let { msg ->
                    NativeBridge.nativeDestroy(h)
                    throw EmulatorException(msg)
                }
                for (port in 0 until MAX_PORTS) NativeBridge.nativeSetControllerType(h, port, padType.retroDevice)
                EmulatorSession(h)
            }
        }

        /** Zero-config defaults. Without an imported BIOS the core uses its built-in replacement. */
        val DEFAULT_OPTIONS = mapOf(
            OPT_FRAMESKIP to "enabled",
            OPT_CART to "auto",
            OPT_REGION to "auto",
            OPT_RESOLUTION to "original",
            "yabasanshiro_sh2coretype" to "dynarec",
            "yabasanshiro_polygon_mode" to "perspective_correction",
            OPT_RBG_RESOLUTION to "original",
            OPT_RBG_COMPUTE to "disabled",
            "yabasanshiro_system_language" to consoleLanguage(),
        )
        const val OPT_RESOLUTION = "yabasanshiro_resolution_mode"
        const val OPT_RBG_RESOLUTION = "yabasanshiro_rbg_resolution_mode"
        const val OPT_RBG_COMPUTE = "yabasanshiro_rbg_use_compute_shader"
        const val OPT_FRAMESKIP = "yabasanshiro_frameskip"
        const val OPT_CART = "yabasanshiro_addon_cart"
        const val OPT_REGION = "yabasanshiro_region"
        /** Six-player adaptor on port 1: players 1-6 there, player 7 on port 2. */
        const val OPT_MULTITAP = "yabasanshiro_multitap_port1"
        const val MAX_PORTS = 7

        /** Some European games choose their language from the console's setting: use the phone's. */
        fun consoleLanguage(language: String = java.util.Locale.getDefault().language) = when (language) {
            "de" -> "deutsch"; "fr" -> "french"; "es" -> "spanish"; "it" -> "italian"; "ja" -> "japanese"
            else -> "english"
        }
    }

    private inline fun <T> ifOpen(block: (Long) -> T): T? = handle.takeIf { it != 0L }?.let(block)

    fun start() { ifOpen { NativeBridge.nativeStart(it) } }
    /** Non-blocking: pausing also queues a save flush on the emulation thread. */
    fun setPaused(paused: Boolean) { ifOpen { NativeBridge.nativeSetPaused(it, paused) } }
    /** null blocks (briefly) until the renderer has released the old surface. */
    fun setSurface(surface: Surface?) { ifOpen { NativeBridge.nativeSetSurface(it, surface) } }
    fun setButtons(port: Int, mask: Int) { ifOpen { NativeBridge.nativeSetButtons(it, port, mask) } }
    fun setAnalog(port: Int, stick: Int, x: Int, y: Int) { ifOpen { NativeBridge.nativeSetAnalog(it, port, stick, x, y) } }
    fun setFastForward(on: Boolean) { ifOpen { NativeBridge.nativeSetFastForward(it, on) } }
    fun setFastForwardSpeed(speed: Int) { ifOpen { NativeBridge.nativeSetFastForwardSpeed(it, speed) } }
    /** 0 (silent) .. 1, on top of the phone's own volume. */
    fun setVolume(v: Float) { ifOpen { NativeBridge.nativeSetVolume(it, v) } }
    fun setSmoothing(on: Boolean) { ifOpen { NativeBridge.nativeSetSmoothing(it, on) } }
    fun setShader(p: ShaderPreset) { ifOpen { NativeBridge.nativeSetShader(it, p.id) } }
    fun setAspectMode(m: AspectMode) { ifOpen { NativeBridge.nativeSetAspectMode(it, m.id) } }
    /** Quarter turns clockwise, for vertical shooters. */
    fun setRotation(quarterTurns: Int) { ifOpen { NativeBridge.nativeSetRotation(it, quarterTurns) } }
    /** The disc couldn't be started, or the GPU was reset: the session is only good for closing. */
    val failed: Boolean get() = ifOpen { NativeBridge.nativeFailed(it) } ?: false
    /** Applies live. Rotating background planes follow the 3D resolution. */
    fun setResolution(r: Resolution) {
        setOption(OPT_RESOLUTION, r.value)
        setOption(OPT_RBG_RESOLUTION, if (r == Resolution.ORIGINAL) "original" else "2x")
    }
    /** One step every third of a second; [maxMb] caps the history. */
    fun setRewindEnabled(on: Boolean, maxMb: Int = 160, interval: Int = 20) {
        ifOpen { NativeBridge.nativeSetRewindEnabled(it, on, maxMb, interval) }
    }
    /** While true, every displayed frame steps back in time (audio muted). */
    fun setRewinding(on: Boolean) { ifOpen { NativeBridge.nativeSetRewinding(it, on) } }
    val coreVersion: String get() = ifOpen { NativeBridge.nativeCoreVersion(it) } ?: ""

    /** Latest frame as a Bitmap (for save-state thumbnails), or null before the first frame. */
    suspend fun screenshot(): android.graphics.Bitmap? = withContext(Dispatchers.IO) {
        val px = ifOpen { NativeBridge.nativeScreenshot(it) } ?: return@withContext null
        val w = px[0]; val h = px[1]
        if (w <= 0 || h <= 0) return@withContext null
        android.graphics.Bitmap.createBitmap(px, 2, w, w, h, android.graphics.Bitmap.Config.ARGB_8888)
    }

    fun setPadType(type: PadType) { ifOpen { h -> for (p in 0 until MAX_PORTS) NativeBridge.nativeSetControllerType(h, p, type.retroDevice) } }

    /** Any core option, live (the core re-reads options on its next frame). */
    fun setOption(key: String, value: String) { ifOpen { NativeBridge.nativeSetOption(it, key, value) } }

    fun setMultitap(on: Boolean) { ifOpen { NativeBridge.nativeSetOption(it, OPT_MULTITAP, if (on) "enabled" else "disabled") } }

    /** Active Action Replay codes, already normalized. False if the core can't do cheats. */
    suspend fun setCheats(codes: List<String>): Boolean =
        withContext(Dispatchers.IO) { ifOpen { NativeBridge.nativeSetCheats(it, codes.toTypedArray()) } ?: false }
    /** Non-blocking. */
    fun reset() { ifOpen { NativeBridge.nativeReset(it) } }
    val measuredFps: Float get() = ifOpen { NativeBridge.nativeMeasuredFps(it) } ?: 0f
    /** (strong, weak) rumble 0..65535 the game currently requests for [port]. */
    fun rumble(port: Int): Pair<Int, Int> {
        val v = ifOpen { NativeBridge.nativeGetRumble(it, port) } ?: 0
        return (v ushr 16) to (v and 0xFFFF)
    }

    suspend fun saveState(path: String): Boolean = withContext(Dispatchers.IO) { ifOpen { NativeBridge.nativeSaveState(it, path) } ?: false }
    suspend fun loadState(path: String): Boolean = withContext(Dispatchers.IO) { ifOpen { NativeBridge.nativeLoadState(it, path) } ?: false }
    suspend fun discCount(): Int = withContext(Dispatchers.IO) { ifOpen { NativeBridge.nativeDiscCount(it) } ?: 1 }
    suspend fun currentDisc(): Int = withContext(Dispatchers.IO) { ifOpen { NativeBridge.nativeCurrentDisc(it) } ?: 0 }
    suspend fun swapDisc(index: Int): Boolean = withContext(Dispatchers.IO) { ifOpen { NativeBridge.nativeSwapDisc(it, index) } ?: false }
    suspend fun flushSaves(): Boolean = withContext(Dispatchers.IO) { ifOpen { NativeBridge.nativeFlushSaves(it) } ?: false }

    /** Blocking teardown (stops the thread, flushes the saves, unloads). Prefer [closeInBackground] on the UI thread. */
    override fun close() {
        val h = detach() ?: return
        kotlinx.coroutines.runBlocking { lifecycle.withLock { NativeBridge.nativeDestroy(h) } }
    }

    /**
     * Non-blocking teardown for the UI thread: the handle is invalidated immediately (all
     * calls become no-ops) and the native destroy runs on [scope]'s IO pool. The next
     * [open] waits for it via [lifecycle]. Detach the surface first if it is still alive.
     */
    fun closeInBackground(scope: CoroutineScope, beforeDestroy: (suspend (EmulatorSession) -> Unit)? = null) {
        if (closing) return
        closing = true
        scope.launch(Dispatchers.IO + NonCancellable) {
            lifecycle.withLock {
                // e.g. the exit auto-save: runs while the session is still alive, and inside the
                // lock, so relaunching the same game immediately waits for it.
                beforeDestroy?.let { runCatching { it(this@EmulatorSession) } }
                val h = detach() ?: return@withLock
                NativeBridge.nativeDestroy(h)
            }
        }
    }

    @Volatile private var closing = false

    @Synchronized
    private fun detach(): Long? {
        val h = handle
        handle = 0
        return h.takeIf { it != 0L }
    }
}

class EmulatorException(message: String) : Exception(message)
