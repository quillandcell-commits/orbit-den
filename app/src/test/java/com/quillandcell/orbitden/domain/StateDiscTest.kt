package com.quillandcell.orbitden.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StateDiscTest {
    @Test fun `a state from disc 2 needs disc 2`() = assertEquals(1, StateDisc.toInsert(saved = 2, current = 0, count = 2))
    @Test fun `back to disc 1`() = assertEquals(0, StateDisc.toInsert(saved = 1, current = 2, count = 3))
    @Test fun `right disc already in`() = assertNull(StateDisc.toInsert(saved = 2, current = 1, count = 2))
    @Test fun `single disc games never swap`() = assertNull(StateDisc.toInsert(saved = 1, current = 0, count = 1))
    @Test fun `a disc that is gone or a damaged number changes nothing`() {
        assertNull(StateDisc.toInsert(saved = 3, current = 0, count = 2))
        assertNull(StateDisc.toInsert(saved = 0, current = 0, count = 2))
    }
}
