package com.quillandcell.orbitden.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsFormatTest {
    @Test fun everythingComesBackUnchanged() {
        val prefs = mapOf<String, Any>("a" to true, "vol" to 0.35f, "ff" to 3, "name" to "tab\there\nand = é",
            "set" to setOf("p:DPAD=1.0,-2.5", "", "x\u001Fy"), "none" to emptySet<String>())
        val games = mapOf("game/one (USA)" to mapOf("resolution" to "X4", "region" to "EU&JP=\t"))
        val p = SettingsFormat.parse(SettingsFormat.encode(prefs, games))
        assertEquals(prefs, p.prefs)
        assertEquals(games, p.games)
    }

    @Test fun damagedLinesAreSkipped() {
        val p = SettingsFormat.parse("pref\tf\tvol\tabc\npref\nrubbish\npref\tb\tok\ttrue\ngame\n%%%\npref\ts\tbad\t%zz\n")
        assertEquals(mapOf<String, Any>("ok" to true), p.prefs)
        assertTrue(p.games.isEmpty())
    }
}
