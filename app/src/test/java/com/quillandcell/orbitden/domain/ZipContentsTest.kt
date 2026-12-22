package com.quillandcell.orbitden.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ZipContentsTest {
    @Test fun onlySafeDiscFilesAreExtracted() {
        assertEquals("Game (USA).cue", ZipContents.safeName("Game (USA).cue"))
        assertEquals("Game/Track 01.bin", ZipContents.safeName("Game\\Track 01.bin"))
        assertNull(ZipContents.safeName("../evil.bin"))
        assertNull(ZipContents.safeName("a/../../evil.cue"))
        assertNull(ZipContents.safeName("C:/x.iso"))
        assertNull(ZipContents.safeName("readme.txt"))
        assertNull(ZipContents.safeName("__MACOSX/._Game.cue"))
        assertNull(ZipContents.safeName("folder/"))
    }

    @Test fun picksWhatToBoot() {
        assertEquals(listOf("Game.cue"), ZipContents.pickPlayable(listOf("Game.bin", "Game.cue")))
        assertEquals(listOf("G (Disc 1).cue", "G (Disc 2).cue"),
            ZipContents.pickPlayable(listOf("G (Disc 2).cue", "G (Disc 2).bin", "G (Disc 1).bin", "G (Disc 1).cue")))
        assertEquals(listOf("G.m3u"), ZipContents.pickPlayable(listOf("G (Disc 1).cue", "G.m3u")))
        assertEquals(listOf("G.chd"), ZipContents.pickPlayable(listOf("G.chd")))
        assertEquals(listOf("G.iso"), ZipContents.pickPlayable(listOf("G.iso")))
        assertEquals(listOf("G.bin"), ZipContents.pickPlayable(listOf("G.bin")))
        assertEquals(listOf("G.ccd"), ZipContents.pickPlayable(listOf("G.sub", "G.img", "G.ccd")))
        assertEquals(listOf("G.mds"), ZipContents.pickPlayable(listOf("G.mdf", "G.mds")))
        assertEquals(listOf("G.img"), ZipContents.pickPlayable(listOf("G.img", "G.sub")))
        assertEquals(listOf("G.mdf"), ZipContents.pickPlayable(listOf("G.mdf")))
        assertEquals(listOf("G (Disc 1).img", "G (Disc 2).img"), ZipContents.pickPlayable(listOf("G (Disc 2).img", "G (Disc 1).img")))
        assertTrue(ZipContents.pickPlayable(emptyList()).isEmpty())
    }

    @Test fun zipStyleNamesGetReadableTitles() {
        assertEquals("007 - Tomorrow Never Dies", DiscGrouping.prettyTitle("007_-_tomorrow_never_dies"))
        assertEquals("Final Fantasy VII (USA)", DiscGrouping.prettyTitle("Final Fantasy VII (USA)"))
        val g = DiscGrouping.group(listOf(DiscFile("metal_gear_solid_(v1.1)_(disc_1).zip", "metal_gear_solid_(v1.1)_(disc_1).zip"),
            DiscFile("metal_gear_solid_(v1.1)_(disc_2).zip", "metal_gear_solid_(v1.1)_(disc_2).zip")))
        assertEquals(1, g.size)
        assertEquals(2, g[0].discCount)
        assertEquals("Metal Gear Solid (v1.1)", g[0].title)
    }
}
