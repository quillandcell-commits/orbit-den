package com.quillandcell.orbitden.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchPlanTest {
    @Test fun virtualPathsRoundTripAndNormalise() {
        assertEquals("/saf/7/RPG/FF7 (Disc 1).chd", VirtualPaths.build(7, "RPG\\FF7 (Disc 1).chd"))
        assertEquals("/saf/7/a/c.bin", VirtualPaths.build(7, "a/./b/../c.bin"))
        val p = VirtualPaths.parse("/saf/12/Games/Spyro/Spyro.cue")!!
        assertEquals(12L, p.folderId)
        assertEquals(listOf("Games", "Spyro", "Spyro.cue"), p.segments)
    }

    @Test fun parseRejectsEscapesAndForeignPaths() {
        assertNull(VirtualPaths.parse("/saf/7/../../data/x"))
        assertNull(VirtualPaths.parse("/data/user/0/x.srm"))
        assertNull(VirtualPaths.parse("/saf/notanumber/x"))
    }

    @Test fun singleDiscLaunchesDirectly() {
        val t = LaunchPlan.plan(3, listOf(LaunchPlan.Disc(1, "Crash.chd")), null, "/cache/x.m3u")
        assertEquals("/saf/3/Crash.chd", t.corePath)
        assertNull(t.generatedPlaylist)
    }

    @Test fun userPlaylistWins() {
        val t = LaunchPlan.plan(3, listOf(LaunchPlan.Disc(1, "a.chd"), LaunchPlan.Disc(2, "b.chd")), "MGS/MGS.m3u", "/cache/x.m3u")
        assertEquals("/saf/3/MGS/MGS.m3u", t.corePath)
        assertNull(t.generatedPlaylist)
    }

    @Test fun multiDiscGetsGeneratedPlaylistInDiscOrder() {
        val t = LaunchPlan.plan(3, listOf(LaunchPlan.Disc(2, "FF7/D2.chd"), LaunchPlan.Disc(1, "FF7/D1.chd")), null, "/cache/ff7.m3u")
        assertEquals("/cache/ff7.m3u", t.corePath)
        assertEquals(listOf("/saf/3/FF7/D1.chd", "/saf/3/FF7/D2.chd"), M3uParser.parse(t.generatedPlaylist!!))
    }

    @Test fun gameKeysAreStableAndSafe() {
        assertEquals("final_fantasy_vii_usa", LaunchPlan.gameKey("final fantasy vii (usa)"))
        assertTrue(LaunchPlan.gameKey("../../evil").matches(Regex("[a-z0-9_]+")))
        assertEquals("game", LaunchPlan.gameKey("???"))
    }
}
