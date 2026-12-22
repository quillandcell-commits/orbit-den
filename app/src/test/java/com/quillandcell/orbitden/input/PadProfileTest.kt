package com.quillandcell.orbitden.input

import android.view.KeyEvent
import com.quillandcell.orbitden.core.PadButtons as B
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PadProfileTest {
    private val pro = "a1b2c3"

    @Test fun deviceWithoutProfileUsesDefaults() {
        val c = Controls(nintendoLayout = true, keyMap = mapOf(KeyEvent.KEYCODE_BUTTON_A to B.START))
        assertEquals(c, c.forDevice(pro))
        assertEquals(c, c.forDevice(null))
    }

    @Test fun profileOverridesOnlyThatController() {
        val c = Controls(nintendoLayout = false).withMapping(pro, "8BitDo Pro 2", true, emptyMap())
        assertTrue(c.forDevice(pro).nintendoLayout)
        assertFalse(c.forDevice("other").nintendoLayout)
        assertFalse(c.nintendoLayout)
        assertEquals(B.B, GamepadInput.mapKey(KeyEvent.KEYCODE_BUTTON_A, c.forDevice(pro)))
        assertEquals(B.A, GamepadInput.mapKey(KeyEvent.KEYCODE_BUTTON_A, c.forDevice("other")))
    }

    @Test fun encodeDecodeRoundTrip() {
        val p = PadProfile("Xbox Wireless Controller", true, mapOf(96 to B.B, 97 to 0))
        val (d, back) = PadProfile.decode(p.encode(pro))!!
        assertEquals(pro, d)
        assertEquals(p, back)
        assertEquals(null, PadProfile.decode("garbage"))
    }
}
