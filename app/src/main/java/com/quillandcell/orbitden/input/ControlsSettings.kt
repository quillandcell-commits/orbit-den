package com.quillandcell.orbitden.input

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Groups of on-screen controls the user can move in the layout editor. */
enum class ControlGroup { DPAD, FACE, LSTICK, LSHOULDER, RSHOULDER, START, EXTRA }

/** "Continue where you left off?" behaviour when a game with an auto-save starts. */
enum class AutoResume { ASK, ALWAYS, OFF }

/**
 * The optional extra on-screen button: presses several buttons at once (combo), or
 * auto-repeats one face button while held (turbo). 
 */
enum class ExtraButton(val label: String, val mask: Int, val turbo: Boolean) {
    OFF("Off", 0, false),
    L_R("L+R", com.quillandcell.orbitden.core.PadButtons.L or com.quillandcell.orbitden.core.PadButtons.R, false),
    A_B("A+B", com.quillandcell.orbitden.core.PadButtons.A or com.quillandcell.orbitden.core.PadButtons.B, false),
    B_C("B+C", com.quillandcell.orbitden.core.PadButtons.B or com.quillandcell.orbitden.core.PadButtons.C, false),
    A_B_C("A+B+C", com.quillandcell.orbitden.core.PadButtons.A or com.quillandcell.orbitden.core.PadButtons.B or com.quillandcell.orbitden.core.PadButtons.C, false),
    X_Y_Z("X+Y+Z", com.quillandcell.orbitden.core.PadButtons.X or com.quillandcell.orbitden.core.PadButtons.Y or com.quillandcell.orbitden.core.PadButtons.Z, false),
    TURBO_A("Turbo A", com.quillandcell.orbitden.core.PadButtons.A, true),
    TURBO_B("Turbo B", com.quillandcell.orbitden.core.PadButtons.B, true),
    TURBO_C("Turbo C", com.quillandcell.orbitden.core.PadButtons.C, true);

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: OFF
    }
}

data class Controls(
    val opacity: Float = 0.6f,          // 0.2 .. 1
    val scale: Float = 1f,              // 0.7 .. 1.4
    val haptics: Boolean = true,        // tick on touch-button press
    val rumbleOnPhone: Boolean = true,  // kept for the shared settings format; the console had no rumble
    val hideWithController: Boolean = true,
    val rewind: Boolean = false,        // capture rewind history while playing (costs a little CPU/RAM)
    val smooth: Boolean = true,         // bilinear filtering of the game picture
    val resolution: String = "ORIGINAL", // Resolution name; games can override it
    val frameSkip: Boolean = true,      // skip drawing (never emulating) frames when the phone can't keep up
    val stickAsDpad: Boolean = true,    // a controller's left stick also works as the D-pad on the standard pad
    val aspect: String = "ORIGINAL",    // AspectMode name
    val ffSpeed: Int = 3,               // fast-forward multiplier, 2..4
    val volume: Float = 1f,             // game volume 0..1, on top of the phone's own
    val muted: Boolean = false,
    val showFps: Boolean = false,       // small fps counter over the game
    val quickButtons: Boolean = false,  // on-screen Save / Load buttons (slot 1)
    val autoResume: AutoResume = AutoResume.ASK,
    val nintendoLayout: Boolean = false, // swap A/B and X/Y for Nintendo-style controllers
    /** Custom controller mapping: Android key code -> console button bit (0 = does nothing). Wins over the defaults. */
    val keyMap: Map<Int, Int> = emptyMap(),
    val extraButton: ExtraButton = ExtraButton.OFF,
    /** v1.1: saved mapping per physical controller, keyed by InputDevice.descriptor. */
    val profiles: Map<String, PadProfile> = emptyMap(),
    /** dp offsets from the default position, keyed "<p|l>:<GROUP>" (portrait / landscape layouts). */
    val offsets: Map<String, Pair<Float, Float>> = emptyMap(),
) {
    val effectiveVolume get() = if (muted) 0f else volume

    fun offset(landscape: Boolean, g: ControlGroup) = offsets[key(landscape, g)] ?: (0f to 0f)

    /**
     * The mapping to use for one controller: its own profile if it has one, else the defaults
     * (the global Nintendo toggle and remap). Everything else is unchanged.
     */
    fun forDevice(descriptor: String?): Controls {
        val p = descriptor?.let { profiles[it] } ?: return this
        return copy(nintendoLayout = p.nintendoLayout, keyMap = p.keyMap)
    }

    /** Writes a mapping change to [descriptor]'s profile (created from the defaults), or the defaults if null. */
    fun withMapping(descriptor: String?, name: String?, nintendo: Boolean, map: Map<Int, Int>): Controls =
        if (descriptor == null) copy(nintendoLayout = nintendo, keyMap = map)
        else copy(profiles = profiles + (descriptor to PadProfile(name ?: profiles[descriptor]?.name ?: "Controller", nintendo, map)))
    companion object {
        fun key(landscape: Boolean, g: ControlGroup) = (if (landscape) "l:" else "p:") + g.name
    }
}

/** A controller's own button mapping (v1.1). */
data class PadProfile(val name: String, val nintendoLayout: Boolean, val keyMap: Map<Int, Int>) {
    fun encode(descriptor: String): String =
        listOf(descriptor, name.replace(SEP, ' '), if (nintendoLayout) "1" else "0",
            keyMap.entries.joinToString(",") { "${it.key}=${it.value}" }).joinToString(SEP.toString())

    companion object {
        private const val SEP = '\u001F'
        fun decode(s: String): Pair<String, PadProfile>? {
            val f = s.split(SEP)
            if (f.size != 4 || f[0].isEmpty()) return null
            val map = f[3].split(',').mapNotNull { e ->
                val k = e.substringBefore('=').toIntOrNull(); val v = e.substringAfter('=').toIntOrNull()
                if (k != null && v != null) k to v else null
            }.toMap()
            return f[0] to PadProfile(f[1], f[2] == "1", map)
        }
    }
}

/** Global on-screen controller settings (SharedPreferences; tiny and synchronous-safe). */
class ControlsSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("controls", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<Controls> = _state.asStateFlow()

    /** In-memory only (slider drags); follow with [persist]. */
    fun preview(transform: (Controls) -> Controls) { _state.value = transform(_state.value) }

    fun update(transform: (Controls) -> Controls) {
        val next = transform(_state.value)
        _state.value = next
        save(next)
    }

    /** Live drag: updates the in-memory state only (called per pointer move). Call [persist] when the drag ends. */
    fun moveGroup(landscape: Boolean, g: ControlGroup, dxDp: Float, dyDp: Float) {
        val c = _state.value
        val (x, y) = c.offset(landscape, g)
        _state.value = c.copy(offsets = c.offsets + (Controls.key(landscape, g) to ((x + dxDp) to (y + dyDp))))
    }

    /** Writes the current in-memory state to disk (end of a drag / leaving the layout editor). */
    fun persist() = save(_state.value)

    fun resetLayout(landscape: Boolean) = update { c ->
        c.copy(offsets = c.offsets.filterKeys { !it.startsWith(if (landscape) "l:" else "p:") })
    }

    /** Everything here, for a backup. */
    fun export(): Map<String, Any> = prefs.all.filterValues { it != null }.mapValues { it.value!! }

    /** Settings from a backup. Unknown names and wrong types are ignored; the rest applies at once. */
    fun import(values: Map<String, Any>): Int {
        save(_state.value)   // so every known setting is present to compare types with
        val known = export()
        val e = prefs.edit()
        var n = 0
        for ((k, v) in values) {
            val now = known[k] ?: continue
            when {
                v is Boolean && now is Boolean -> e.putBoolean(k, v)
                v is Float && now is Float && v.isFinite() -> e.putFloat(k, v)
                v is Int && now is Int -> e.putInt(k, v)
                v is String && now is String -> e.putString(k, v)
                v is Set<*> && now is Set<*> -> e.putStringSet(k, v.filterIsInstance<String>().toSet())
                else -> continue
            }
            n++
        }
        e.commit()
        _state.value = load()
        return n
    }

    private fun load() = Controls(
        opacity = prefs.getFloat("opacity", 0.6f).coerceIn(0.2f, 1f),
        scale = prefs.getFloat("scale", 1f).coerceIn(0.7f, 1.4f),
        haptics = prefs.getBoolean("haptics", true),
        rumbleOnPhone = prefs.getBoolean("rumble_phone", true),
        hideWithController = prefs.getBoolean("hide_with_controller", true),
        rewind = prefs.getBoolean("rewind", false),
        smooth = prefs.getBoolean("smooth", true),
        resolution = prefs.getString("resolution", "ORIGINAL") ?: "ORIGINAL",
        frameSkip = prefs.getBoolean("frame_skip", true),
        stickAsDpad = prefs.getBoolean("stick_as_dpad", true),
        aspect = prefs.getString("aspect", "ORIGINAL") ?: "ORIGINAL",
        ffSpeed = prefs.getInt("ff_speed", 3).coerceIn(2, 4),
        volume = prefs.getFloat("volume", 1f).coerceIn(0f, 1f),
        muted = prefs.getBoolean("muted", false),
        showFps = prefs.getBoolean("show_fps", false),
        quickButtons = prefs.getBoolean("quick_buttons", false),
        autoResume = AutoResume.entries.firstOrNull { it.name == prefs.getString("auto_resume", null) } ?: AutoResume.ASK,
        nintendoLayout = prefs.getBoolean("nintendo_layout", false),
        keyMap = prefs.getStringSet("key_map", emptySet()).orEmpty().mapNotNull { e ->
            val k = e.substringBefore('=').toIntOrNull()
            val v = e.substringAfter('=').toIntOrNull()
            if (k != null && v != null) k to v else null
        }.toMap(),
        extraButton = ExtraButton.of(prefs.getString("extra_button", null)),
        profiles = prefs.getStringSet("pad_profiles", emptySet()).orEmpty().mapNotNull(PadProfile::decode).toMap(),
        offsets = prefs.getStringSet("offsets", emptySet()).orEmpty().mapNotNull { e ->
            // "p:DPAD=12.0,-30.5"
            val k = e.substringBefore('=')
            val v = e.substringAfter('=').split(',').mapNotNull { it.toFloatOrNull() }
            if (v.size == 2) k to (v[0] to v[1]) else null
        }.toMap(),
    )

    private fun save(c: Controls) = prefs.edit()
        .putFloat("opacity", c.opacity)
        .putFloat("scale", c.scale)
        .putBoolean("haptics", c.haptics)
        .putBoolean("rumble_phone", c.rumbleOnPhone)
        .putBoolean("hide_with_controller", c.hideWithController)
        .putBoolean("rewind", c.rewind)
        .putBoolean("smooth", c.smooth)
        .putString("resolution", c.resolution)
        .putBoolean("frame_skip", c.frameSkip)
        .putBoolean("stick_as_dpad", c.stickAsDpad)
        .putString("aspect", c.aspect)
        .putInt("ff_speed", c.ffSpeed)
        .putFloat("volume", c.volume)
        .putBoolean("muted", c.muted)
        .putBoolean("show_fps", c.showFps)
        .putBoolean("quick_buttons", c.quickButtons)
        .putString("auto_resume", c.autoResume.name)
        .putBoolean("nintendo_layout", c.nintendoLayout)
        .putStringSet("key_map", c.keyMap.map { (k, v) -> "$k=$v" }.toSet())
        .putString("extra_button", c.extraButton.name)
        .putStringSet("pad_profiles", c.profiles.map { (d, p) -> p.encode(d) }.toSet())
        .putStringSet("offsets", c.offsets.map { (k, v) -> "$k=${v.first},${v.second}" }.toSet())
        .apply()
}
