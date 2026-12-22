package com.quillandcell.orbitden.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaytimeTest {
    @Test fun formats() {
        assertEquals("", Playtime.format(0))
        assertEquals("< 1 m", Playtime.format(42))
        assertEquals("12 m", Playtime.format(12 * 60 + 5))
        assertEquals("3 h 05 m", Playtime.format(3 * 3600 + 5 * 60))
    }
}
