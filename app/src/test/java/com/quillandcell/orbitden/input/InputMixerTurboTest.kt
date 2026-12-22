package com.quillandcell.orbitden.input

import com.quillandcell.orbitden.core.PadButtons as B
import org.junit.Assert.assertEquals
import org.junit.Test

class InputMixerTurboTest {
    @Test fun turboPressesImmediatelyThenAlternatesEachTick() {
        val sent = mutableListOf<Int>()
        val m = InputMixer { port, s -> if (port == 0) sent += s.buttons }
        m.setTouch(PadState(turbo = B.A))
        assertEquals(B.A, sent.last())
        m.tick(); assertEquals(0, sent.last())
        m.tick(); assertEquals(B.A, sent.last())
        m.setTouch(PadState())
        assertEquals(0, sent.last())
    }

    @Test fun comboAndHeldButtonsAreNotPulsed() {
        val sent = mutableListOf<Int>()
        val m = InputMixer { port, s -> if (port == 0) sent += s.buttons }
        m.setTouch(PadState(buttons = B.L or B.R, turbo = B.X))
        m.tick()
        assertEquals(B.L or B.R, sent.last())
    }
}
