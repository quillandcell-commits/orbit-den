package com.quillandcell.orbitden.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CheatCodeTest {
    private fun ok(s: String) = (CheatCode.parse(s) as CheatCode.Parsed.Ok).code

    @Test fun acceptsTheWaysPeoplePasteCodes() {
        assertEquals("1609D260 FFFF", ok("1609D260 FFFF"))
        assertEquals("1609D260 FFFF", ok("  1609d260-ffff "))
        assertEquals("1609D260 FFFF", ok("1609D260FFFF"))
        assertEquals("D0094F24 0004+80094F28 0063", ok("D0094F24 0004\n80094F28 0063"))
        assertEquals("D0094F24 0004+80094F28 0063", ok("D0094F24 0004+80094F28 0063"))
    }

    @Test fun rejectsBrokenCodesWithAReason() {
        assertTrue(CheatCode.parse("") is CheatCode.Parsed.Bad)
        assertTrue(CheatCode.parse("1609D260") is CheatCode.Parsed.Bad)          // no value
        assertTrue(CheatCode.parse("1609D26 FFFF") is CheatCode.Parsed.Bad)      // 7 digits
        assertTrue(CheatCode.parse("FFFF 1609D260") is CheatCode.Parsed.Bad)     // swapped
        assertTrue(CheatCode.parse("hello world") is CheatCode.Parsed.Bad)
    }

    @Test fun readsRetroArchChtFiles() {
        val cht = """
            cheats = 3

            cheat0_desc = "Infinite HP"
            cheat0_code = "800F1234 03E7+800F1236 03E7"
            cheat0_enable = true

            cheat1_desc = "Broken"
            cheat1_code = "ZZZZ"
            cheat1_enable = false

            cheat2_desc = ""
            cheat2_code = "1609D260 FFFF"
            cheat2_enable = false
        """.trimIndent()
        val (list, bad) = CheatCode.parseCht(cht)
        assertEquals(1, bad)
        assertEquals(2, list.size)
        assertEquals(CheatCode.ChtEntry("Infinite HP", "800F1234 03E7+800F1236 03E7", true), list[0])
        assertEquals("Cheat 3", list[1].description)
    }

    @Test fun chtRoundTrips() {
        val entries = listOf(CheatCode.ChtEntry("Max \"gil\"", "1609D260 FFFF", false))
        val (back, bad) = CheatCode.parseCht(CheatCode.toCht(entries))
        assertEquals(0, bad)
        assertEquals("1609D260 FFFF", back.single().code)
        assertEquals("Max 'gil'", back.single().description)
    }
}
