package com.quillandcell.orbitden.input

import com.quillandcell.orbitden.core.PadButtons
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Pure maths for the touch overlay and physical sticks (no Android types: unit-tested). */
object PadGeometry {

    /**
     * D-pad: [dx],[dy] = finger offset from the pad centre, [radius] = pad radius.
     * Eight-way: a direction is held when its component is > 40% of the offset length,
     * so diagonals cover the corners. Inside the 15% dead zone nothing is pressed.
     */
    fun dpadMask(dx: Float, dy: Float, radius: Float): Int {
        val len = hypot(dx, dy)
        if (len < radius * 0.15f) return 0
        var m = 0
        if (dx > 0.4f * len) m = m or PadButtons.RIGHT
        if (dx < -0.4f * len) m = m or PadButtons.LEFT
        if (dy > 0.4f * len) m = m or PadButtons.DOWN
        if (dy < -0.4f * len) m = m or PadButtons.UP
        return m
    }

    /** Face buttons around the cluster centre; returns every button whose hit circle contains the point
     *  (so a finger between two buttons presses both, like rolling a thumb on a real pad). */
    fun faceMask(dx: Float, dy: Float, spacing: Float, hitRadius: Float): Int {
        var m = 0
        for ((bit, ox, oy) in FACE_LAYOUT) {
            if (hypot(dx - ox * spacing, dy - oy * spacing) <= hitRadius) m = m or bit
        }
        return m
    }

    /** (button, x, y) in units of the button spacing, y down: two rows rising to the right, like the real pad. */
    val FACE_LAYOUT = listOf(
        Triple(PadButtons.A, -1f, 0.72f),
        Triple(PadButtons.B, 0f, 0.50f),
        Triple(PadButtons.C, 1f, 0.28f),
        Triple(PadButtons.X, -1f, -0.28f),
        Triple(PadButtons.Y, 0f, -0.50f),
        Triple(PadButtons.Z, 1f, -0.72f),
    )

    /** The D-pad directions a stick is pushed towards (for games that only know the D-pad). */
    fun stickAsDpad(x: Int, y: Int): Int = if (hypot(x.toFloat(), y.toFloat()) < 0.45f * 32767f) 0
        else dpadMask(x.toFloat(), y.toFloat(), 32767f)

    /** Touch stick: offset from where the thumb landed, clamped to the base radius -> libretro range. */
    fun stickValue(dx: Float, dy: Float, radius: Float): Pair<Int, Int> {
        if (radius <= 0f) return 0 to 0
        var nx = dx / radius
        var ny = dy / radius
        val len = hypot(nx, ny)
        if (len > 1f) { nx /= len; ny /= len }
        return toAxis(nx) to toAxis(ny)
    }

    /**
     * Physical stick axis (-1..1) with a radial dead zone, rescaled so motion starts
     * smoothly at the dead-zone edge. [flat] is the device-reported resting noise.
     */
    fun physicalStick(x: Float, y: Float, flat: Float = 0f, deadZone: Float = 0.15f): Pair<Int, Int> {
        val dz = maxOf(deadZone, flat)
        val len = hypot(x, y)
        if (len <= dz) return 0 to 0
        val scaled = ((len - dz) / (1f - dz)).coerceAtMost(1f) / len
        return toAxis(x * scaled) to toAxis(y * scaled)
    }

    fun toAxis(v: Float): Int = (v.coerceIn(-1f, 1f) * 32767f).roundToInt()

    /** Analog trigger / hat -> digital with hysteresis-free threshold. */
    fun pressed(axis: Float, threshold: Float = 0.45f) = abs(axis) >= threshold && axis > 0f

    /** D-pad from a HAT axis pair (-1/0/1). */
    fun hatMask(hatX: Float, hatY: Float): Int {
        var m = 0
        if (hatX > 0.5f) m = m or PadButtons.RIGHT
        if (hatX < -0.5f) m = m or PadButtons.LEFT
        if (hatY > 0.5f) m = m or PadButtons.DOWN
        if (hatY < -0.5f) m = m or PadButtons.UP
        return m
    }

    /** Opposite directions can't both be held on a real pad; some games glitch if they are. */
    fun cleanDpad(mask: Int): Int {
        var m = mask
        if (m and PadButtons.LEFT != 0 && m and PadButtons.RIGHT != 0) m = m and (PadButtons.LEFT or PadButtons.RIGHT).inv()
        if (m and PadButtons.UP != 0 && m and PadButtons.DOWN != 0) m = m and (PadButtons.UP or PadButtons.DOWN).inv()
        return m
    }
}
