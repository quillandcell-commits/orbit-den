package com.quillandcell.orbitden.input

import android.view.KeyEvent
import com.quillandcell.orbitden.core.PadButtons as B
import org.junit.Assert.assertEquals
import org.junit.Test

/** Positional mapping: A B X Y sit where an Xbox pad has them; R1 = C, L1 = Z, triggers = L and R */
class GamepadMappingTest {
    @Test fun faceButtonsArePositional() {
        assertEquals(B.A, GamepadInput.keyToButton(KeyEvent.KEYCODE_BUTTON_A))
        assertEquals(B.B, GamepadInput.keyToButton(KeyEvent.KEYCODE_BUTTON_B))
        assertEquals(B.X, GamepadInput.keyToButton(KeyEvent.KEYCODE_BUTTON_X))
        assertEquals(B.Y, GamepadInput.keyToButton(KeyEvent.KEYCODE_BUTTON_Y))
    }

    @Test fun shouldersSticksAndSystemButtons() {
        assertEquals(B.Z, GamepadInput.keyToButton(KeyEvent.KEYCODE_BUTTON_L1))
        assertEquals(B.R, GamepadInput.keyToButton(KeyEvent.KEYCODE_BUTTON_R2))
        assertEquals(B.C, GamepadInput.keyToButton(KeyEvent.KEYCODE_BUTTON_R1))
        assertEquals(B.L, GamepadInput.keyToButton(KeyEvent.KEYCODE_BUTTON_L2))
        assertEquals(B.START, GamepadInput.keyToButton(KeyEvent.KEYCODE_BUTTON_START))
        assertEquals(B.SELECT, GamepadInput.keyToButton(KeyEvent.KEYCODE_BUTTON_SELECT))
    }

    @Test fun dpadIncludingDiagonalKeys() {
        assertEquals(B.UP, GamepadInput.keyToButton(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(B.DOWN or B.RIGHT, GamepadInput.keyToButton(KeyEvent.KEYCODE_DPAD_DOWN_RIGHT))
    }

    @Test fun unrelatedKeysAreIgnored() {
        assertEquals(0, GamepadInput.keyToButton(KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(0, GamepadInput.keyToButton(KeyEvent.KEYCODE_A))
    }

    @Test fun nintendoLayoutSwapsFaceButtonsOnly() {
        val c = Controls(nintendoLayout = true)
        assertEquals(B.B, GamepadInput.mapKey(KeyEvent.KEYCODE_BUTTON_A, c))
        assertEquals(B.A, GamepadInput.mapKey(KeyEvent.KEYCODE_BUTTON_B, c))
        assertEquals(B.Y, GamepadInput.mapKey(KeyEvent.KEYCODE_BUTTON_X, c))
        assertEquals(B.X, GamepadInput.mapKey(KeyEvent.KEYCODE_BUTTON_Y, c))
        assertEquals(B.Z, GamepadInput.mapKey(KeyEvent.KEYCODE_BUTTON_L1, c))
    }

    @Test fun customRemapWinsOverLayout() {
        val c = Controls(nintendoLayout = true, keyMap = mapOf(KeyEvent.KEYCODE_BUTTON_A to B.START, KeyEvent.KEYCODE_BUTTON_L1 to 0))
        assertEquals(B.START, GamepadInput.mapKey(KeyEvent.KEYCODE_BUTTON_A, c))
        assertEquals(0, GamepadInput.mapKey(KeyEvent.KEYCODE_BUTTON_L1, c))
        assertEquals(B.A, GamepadInput.mapKey(KeyEvent.KEYCODE_BUTTON_B, c))
    }
}
