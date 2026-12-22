package com.quillandcell.orbitden.input

import com.quillandcell.orbitden.core.PadButtons as B
import org.junit.Assert.assertEquals
import org.junit.Test

class HotkeyFilterTest {
    private val fired = mutableListOf<Hotkey>()
    private val f = HotkeyFilter { fired += it }

    @Test fun selectAlonePassesThroughTheFilter() {
        assertEquals(B.SELECT, f.filter(B.SELECT))
        assertEquals(0, f.filter(0))
        assertEquals(emptyList<Hotkey>(), fired)
    }

    @Test fun selectCQuickSavesAndHidesTheChord() {
        f.filter(B.SELECT)
        assertEquals(0, f.filter(B.SELECT or B.C))           // game sees nothing
        assertEquals(listOf(Hotkey.QUICK_SAVE), fired)
        assertEquals(0, f.filter(B.C))                       // still hidden until let go
        assertEquals(0, f.filter(0))
        assertEquals(B.C, f.filter(B.C))                    // a fresh C press is normal again
    }

    @Test fun selectL2HoldsRewindUntilReleased() {
        f.filter(B.SELECT)
        f.filter(B.SELECT or B.L)
        f.filter(B.SELECT or B.L)
        assertEquals(listOf(Hotkey.REWIND_START), fired)
        f.filter(B.SELECT)
        assertEquals(listOf(Hotkey.REWIND_START, Hotkey.REWIND_STOP), fired)
    }

    @Test fun otherButtonsPassThroughDuringAChord() {
        f.filter(B.SELECT)
        assertEquals(B.A, f.filter(B.SELECT or B.R or B.A))
        assertEquals(listOf(Hotkey.FAST_FORWARD_TOGGLE), fired)
    }

    @Test fun resetStopsAnActiveRewind() {
        f.filter(B.SELECT); f.filter(B.SELECT or B.L)
        f.reset()
        assertEquals(Hotkey.REWIND_STOP, fired.last())
    }

    @Test fun selectPlusStartOpensMenuAndHidesBothFromTheGame() {
        val fired = mutableListOf<Hotkey>()
        val f = HotkeyFilter { fired += it }
        assertEquals(com.quillandcell.orbitden.core.PadButtons.SELECT, f.filter(com.quillandcell.orbitden.core.PadButtons.SELECT))
        val both = com.quillandcell.orbitden.core.PadButtons.SELECT or com.quillandcell.orbitden.core.PadButtons.START
        assertEquals(0, f.filter(both))
        assertEquals(listOf(Hotkey.MENU), fired)
    }
}
