package com.quillandcell.orbitden.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ParsersTest {
    @Test fun m3uSkipsCommentsBomAndBlankLines() {
        val text = "﻿#EXTM3U\r\nDisc 1.chd\r\n\r\n  sub\\Disc 2.chd  \r\n"
        assertEquals(listOf("Disc 1.chd", "sub/Disc 2.chd"), M3uParser.parse(text))
    }

    @Test fun m3uRoundTrip() {
        val discs = listOf("A (Disc 1).chd", "A (Disc 2).chd")
        assertEquals(discs, M3uParser.parse(M3uParser.write(discs)))
    }

    @Test fun cueQuotedAndUnquoted() {
        val cue = """
            FILE "Game (Track 1).bin" BINARY
              TRACK 01 MODE2/2352
                INDEX 01 00:00:00
            FILE track2.bin BINARY
              TRACK 02 AUDIO
        """.trimIndent()
        assertEquals(listOf("Game (Track 1).bin", "track2.bin"), CueParser.referencedFiles(cue))
    }

    @Test fun formatDetection() {
        assertEquals(GameFormat.CHD, GameFormat.of("x.CHD"))
        assertEquals(GameFormat.CCD, GameFormat.of("Game.CCD"))
        assertEquals(GameFormat.MDS, GameFormat.of("Game.mds"))
        assertNull(GameFormat.of("EBOOT.PBP"))
        assertEquals(GameFormat.M3U, GameFormat.of("a.m3u"))
        assertNull(GameFormat.of("notes.txt"))
    }
}
