package com.quillandcell.orbitden.input

import com.quillandcell.orbitden.core.PadButtons

/** One pad's live state as the core sees it. The stick is -32767..32767 (y down = positive), triggers 0..32767. */
data class PadState(
    val buttons: Int = 0,
    val lx: Int = 0, val ly: Int = 0,
    val lt: Int = 0, val rt: Int = 0,
    /** Touch overlay only: buttons held on a TURBO button; the mixer pulses them on and off. */
    val turbo: Int = 0,
)

/**
 * Merges the touch overlay (always port 1 / index 0) with up to two physical
 * controllers, and pushes only changes to the emulator. Thread-confined to the
 * main thread (touch + KeyEvent/MotionEvent callbacks all arrive there).
 */
class InputMixer(private val sink: (port: Int, PadState) -> Unit) {
    private var touch = PadState()
    private val physical = Array(PORTS) { PadState() }
    private val sent = arrayOfNulls<PadState>(PORTS)
    /** Standard pad: the stick acts as the D-pad, since the console's own pad had no stick. */
    var stickAsDpad = true
        set(v) { field = v; for (p in 0 until PORTS) flush(p) }
    private var turboPhase = false

    fun setTouch(state: PadState) {
        if (state.turbo != 0 && touch.turbo == 0) turboPhase = true   // first press lands immediately
        touch = state
        flush(0)
    }
    fun setPhysical(port: Int, state: PadState) {
        if (port !in 0 until PORTS) return
        physical[port] = state
        flush(port)
    }

    /** Call periodically (every UI tick) for turbo. */
    fun tick() {
        // Turbo: press on one tick, release on the next (~12 presses/s at the 25 Hz ticker).
        if (touch.turbo != 0) { turboPhase = !turboPhase; flush(0) } else turboPhase = false
    }

    fun releaseAll() {
        touch = PadState()
        physical.fill(PadState())
        for (p in 0 until PORTS) flush(p)
    }

    private fun merged(port: Int): PadState {
        val p = physical[port]
        var buttons = p.buttons
        var x = p.lx
        var y = p.ly
        var lt = p.lt
        var rt = p.rt
        if (port == 0) {
            buttons = buttons or touch.buttons
            if (touch.turbo != 0 && turboPhase) buttons = buttons or touch.turbo
            if (x == 0 && y == 0) { x = touch.lx; y = touch.ly }   // a moved physical stick wins
        }
        if (stickAsDpad) buttons = buttons or PadGeometry.stickAsDpad(x, y)
        buttons = PadGeometry.cleanDpad(buttons)
        if (buttons and PadButtons.L != 0 && lt == 0) lt = 32767   // digital press = all the way
        if (buttons and PadButtons.R != 0 && rt == 0) rt = 32767
        // SELECT is only our hotkey button
        return PadState(buttons and PadButtons.SELECT.inv(), x, y, lt, rt)
    }

    private fun flush(port: Int) {
        val m = merged(port)
        if (m != sent[port]) { sent[port] = m; sink(port, m) }
    }

    companion object {
        const val PORTS = GamepadInput.MAX   // players 3-7 only reach the game with a six-player adaptor
    }
}
