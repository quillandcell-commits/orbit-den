package com.quillandcell.orbitden.input

import com.quillandcell.orbitden.core.PadButtons as B
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PadGeometryTest {
    @Test fun dpadEightWayAndDeadZone() {
        assertEquals(0, PadGeometry.dpadMask(2f, 2f, 100f))
        assertEquals(B.UP, PadGeometry.dpadMask(0f, -60f, 100f))
        assertEquals(B.RIGHT, PadGeometry.dpadMask(60f, 5f, 100f))
        assertEquals(B.DOWN or B.LEFT, PadGeometry.dpadMask(-50f, 50f, 100f))
        assertEquals(B.UP or B.RIGHT, PadGeometry.dpadMask(45f, -45f, 100f))
    }

    @Test fun faceButtonsAndRollingThumb() {
        val s = 60f; val hit = 28f
        for ((bit, x, y) in PadGeometry.FACE_LAYOUT) assertEquals(bit, PadGeometry.faceMask(x * s, y * s, s, hit) and bit)
        // two neighbours in the bottom row at once (thumb roll)
        val between = PadGeometry.faceMask(-30f, 0.61f * s, s, 34f)
        assertEquals(B.A or B.B, between and (B.A or B.B))
        assertEquals(0, PadGeometry.faceMask(3 * s, 3 * s, s, hit))
    }

    @Test fun touchStickClampsToBase() {
        assertEquals(32767 to 0, PadGeometry.stickValue(500f, 0f, 50f))
        assertEquals(0 to -16383, PadGeometry.stickValue(0f, -25f, 50f))   // half deflection
        val (x, y) = PadGeometry.stickValue(100f, 100f, 50f)
        assertTrue(x in 23160..23180 && y in 23160..23180)   // 45 degrees on the rim
    }

    @Test fun physicalStickDeadZoneIsRadialAndRescaled() {
        assertEquals(0 to 0, PadGeometry.physicalStick(0.1f, 0.1f))
        assertEquals(32767 to 0, PadGeometry.physicalStick(1f, 0f))
        val (x, _) = PadGeometry.physicalStick(0.2f, 0f)
        assertTrue(x in 1..3000)   // just past the dead zone = small, not a jump
    }

    @Test fun oppositeDirectionsCancel() {
        assertEquals(B.UP, PadGeometry.cleanDpad(B.LEFT or B.RIGHT or B.UP))
        assertEquals(B.A, PadGeometry.cleanDpad(B.UP or B.DOWN or B.A))
    }

    @Test fun mixerMergesAndOnlySendsChanges() {
        val sent = mutableListOf<Pair<Int, PadState>>()
        val mixer = InputMixer { port, s -> sent += port to s }
        mixer.stickAsDpad = false
        mixer.releaseAll(); sent.clear()
        mixer.setTouch(PadState(buttons = B.A))
        mixer.setPhysical(0, PadState(buttons = B.START, lx = 20000))
        mixer.setPhysical(0, PadState(buttons = B.START, lx = 20000))   // duplicate: not re-sent
        assertEquals(2, sent.size)
        assertEquals(B.A or B.START, sent.last().second.buttons)
        assertEquals(20000, sent.last().second.lx)
        mixer.setPhysical(1, PadState(buttons = B.C))
        assertEquals(1, sent.last().first)
    }

    @Test fun stickDrivesTheDpadOnAStandardPadOnly() {
        var last = PadState()
        val mixer = InputMixer { p, s -> if (p == 0) last = s }
        mixer.setPhysical(0, PadState(lx = -32767))
        assertEquals(B.LEFT, last.buttons)
        mixer.stickAsDpad = false
        assertEquals(0, last.buttons)
        assertEquals(-32767, last.lx)
    }

    @Test fun digitalTriggersPushTheAnalogOnesAllTheWay() {
        var last = PadState()
        val mixer = InputMixer { p, s -> if (p == 0) last = s }
        mixer.setTouch(PadState(buttons = B.R))
        assertEquals(32767, last.rt)
        assertEquals(0, last.lt)
        mixer.setTouch(PadState())
        mixer.setPhysical(0, PadState(lt = 12000))
        assertEquals(12000, last.lt)
    }

    @Test fun theHotkeyButtonNeverReachesTheGame() {
        var last = PadState()
        val mixer = InputMixer { p, s -> if (p == 0) last = s }
        mixer.setPhysical(0, PadState(buttons = B.SELECT or B.A))
        assertEquals(B.A, last.buttons)
    }
}
