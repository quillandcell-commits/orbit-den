package com.quillandcell.orbitden.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DiscGroupingTest {
    private fun f(name: String) = DiscFile(name, relativePath = name)

    @Test fun parsesCommonDiscTags() {
        assertEquals("Final Fantasy VII (USA)" to 1, DiscGrouping.parseDiscNumber("Final Fantasy VII (USA) (Disc 1)"))
        assertEquals("Metal Gear Solid (USA)" to 2, DiscGrouping.parseDiscNumber("Metal Gear Solid (USA) (Disc 2 of 2)"))
        assertEquals("Parasite Eve" to 2, DiscGrouping.parseDiscNumber("Parasite Eve CD2"))
        assertEquals("Xenogears" to 1, DiscGrouping.parseDiscNumber("Xenogears [Disk 1]"))
        assertEquals("Chrono Cross" to 2, DiscGrouping.parseDiscNumber("Chrono Cross - Disc2"))
        assertNull(DiscGrouping.parseDiscNumber("Crash Bandicoot (USA)").second)
    }

    @Test fun titlesEndingInCdNumberAreNotDiscTags() {
        assertNull(DiscGrouping.parseDiscNumber("Mega Man ABCD2").second)
        assertNull(DiscGrouping.parseDiscNumber("Music CD2X Mix").second)
        assertNull(DiscGrouping.parseDiscNumber("Discworld").second)
        assertEquals("Mega Man ABCD2" to 2, DiscGrouping.parseDiscNumber("Mega Man ABCD2 (Disc 2)"))
        val games = DiscGrouping.group(listOf(f("ABCD1.chd"), f("ABCD2.chd")))
        assertEquals(2, games.size)   // two different games, not one 2-disc set
    }

    @Test fun groupsMultiDiscChdIntoOneTile() {
        val games = DiscGrouping.group(listOf(
            f("Final Fantasy VII (USA) (Disc 3).chd"),
            f("Final Fantasy VII (USA) (Disc 1).chd"),
            f("Final Fantasy VII (USA) (Disc 2).chd"),
            f("Crash Bandicoot (USA).chd"),
        ))
        assertEquals(2, games.size)
        val ff7 = games.first { it.title.startsWith("Final") }
        assertEquals("Final Fantasy VII (USA)", ff7.title)
        assertEquals(listOf(1, 2, 3).map { "Final Fantasy VII (USA) (Disc $it).chd" }, ff7.discs.map { it.fileName })
    }

    @Test fun cueHidesItsBinTracks() {
        val files = listOf(f("Spyro (USA).cue"), f("Spyro (USA) (Track 1).bin"), f("Spyro (USA) (Track 2).bin"))
        val cue = "FILE \"Spyro (USA) (Track 1).bin\" BINARY\n  TRACK 01 MODE2/2352\nFILE \"Spyro (USA) (Track 2).bin\" BINARY\n"
        val games = DiscGrouping.group(files) { if (it.fileName.endsWith(".cue")) cue else null }
        assertEquals(1, games.size)
        assertEquals("Spyro (USA).cue", games.single().discs.single().fileName)
    }

    @Test fun existingM3uWins() {
        val files = listOf(f("MGS.m3u"), f("MGS (Disc 1).chd"), f("MGS (Disc 2).chd"))
        val games = DiscGrouping.group(files) { if (it.fileName.endsWith(".m3u")) "MGS (Disc 1).chd\nMGS (Disc 2).chd\n" else null }
        assertEquals(1, games.size)
        assertEquals(2, games.single().discCount)
        assertEquals("MGS.m3u", games.single().playlist?.fileName)
    }

    @Test fun sameDiscInTwoFormatsPrefersChd() {
        val games = DiscGrouping.group(listOf(f("Tekken 3 (USA).cue"), f("Tekken 3 (USA).chd"), f("Tekken 3 (USA).bin")))
        assertEquals("Tekken 3 (USA).chd", games.single().discs.single().fileName)
    }

    @Test fun describedImagesShowOnce() {
        val g = DiscGrouping.group(listOf(f("A.ccd"), f("A.img"), f("A.sub"), f("B.MDS"), f("b.mdf"), f("C.img"), f("D.mdf"), f("E.iso")))
        assertEquals(listOf("A.ccd", "B.MDS", "C.img", "D.mdf", "E.iso"), g.map { it.discs.single().fileName })
    }

    @Test fun everyDiscFormatIsRecognised() {
        for (e in listOf("cue", "bin", "chd", "iso", "ccd", "img", "mds", "mdf", "m3u", "zip", "7z"))
            org.junit.Assert.assertNotNull(e, GameFormat.of("Game.$e"))
    }

    @Test fun ignoresNonGameFiles() {
        assertEquals(0, DiscGrouping.group(listOf(f("readme.txt"), f("cover.jpg"), f("save.mcd"))).size)
    }
}
