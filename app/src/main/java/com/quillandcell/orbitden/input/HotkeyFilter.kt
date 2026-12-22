package com.quillandcell.orbitden.input

import com.quillandcell.orbitden.core.PadButtons

enum class Hotkey { FAST_FORWARD_TOGGLE, REWIND_START, REWIND_STOP, QUICK_SAVE, QUICK_LOAD, MENU }

/**
 * Controller hotkeys while playing (hold SELECT, then press):
 *   Select+R2 = fast-forward on/off   Select+L2 = rewind while held
 *   Select+R1 = quick save            Select+L1 = quick load
 *   Select+Start = pause menu (handhelds whose Home key the system keeps for itself)
 *
 * Buttons used in a chord are hidden from the game until released, so the game never sees
 * a stray button. R1/L1 are the console's C and Z by default. Pure logic (unit-tested).
 */
class HotkeyFilter(private val onHotkey: (Hotkey) -> Unit) {
    private var prev = 0
    private var suppressed = 0
    private var rewinding = false

    /** @return the button mask the game should see. */
    fun filter(raw: Int): Int {
        val newly = raw and prev.inv()
        if (raw and PadButtons.SELECT != 0) {
            for ((bit, hk) in CHORDS) {
                if (newly and bit != 0) {
                    suppressed = suppressed or PadButtons.SELECT or bit
                    if (hk == Hotkey.REWIND_START) rewinding = true
                    onHotkey(hk)
                }
            }
        }
        if (rewinding && (raw and PadButtons.L == 0 || raw and PadButtons.SELECT == 0)) {
            rewinding = false
            onHotkey(Hotkey.REWIND_STOP)
        }
        suppressed = suppressed and raw            // stop hiding buttons once they're let go
        prev = raw
        return raw and suppressed.inv()
    }

    fun reset() {
        if (rewinding) onHotkey(Hotkey.REWIND_STOP)
        rewinding = false
        prev = 0
        suppressed = 0
    }

    companion object {
        val CHORDS = listOf(
            PadButtons.R to Hotkey.FAST_FORWARD_TOGGLE,
            PadButtons.L to Hotkey.REWIND_START,
            PadButtons.C to Hotkey.QUICK_SAVE,
            PadButtons.Z to Hotkey.QUICK_LOAD,
            PadButtons.START to Hotkey.MENU,
        )
    }
}
