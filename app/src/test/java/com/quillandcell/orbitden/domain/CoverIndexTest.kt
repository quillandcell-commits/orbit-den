package com.quillandcell.orbitden.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Made-up games only. */
class CoverIndexTest {
    private val index = CoverIndex(sequenceOf(
        "Moon Racer (USA)\t81500\t\t1000:0000ABCD",
        "Moon Racer (Europe) (En,Fr)\t8150050\t\t",
        "Moon Racer (Japan)\tT1234G\tLuna Drive (Japan)\t",
        "Moon Racer (USA) (Demo)\tDEMO1\t\t",
        "Moon Racer II (USA)\t81501\t\t",
        "Crystal Saga, The (USA) (Disc 1)\t81307\t\t",
        "Crystal Saga, The (USA) (Disc 2)\t81307\t\t",
        "Pokéball _ Friends (Japan)\tT999G\t\t",
        "broken line",
    ))

    private fun header(code: String, areas: String = "U", title: String = "") = DiscHeader(CoverIndex.code(code), areas, title)

    @Test fun productCodeOnTheDiscWins() {
        assertEquals("Moon Racer (USA)", index.find(header("MK-81500", title = "MOON RACER"), listOf("track01.bin")))
        assertEquals("Moon Racer (Europe) (En,Fr)", index.find(header("MK-8150050", "E"), listOf("moon racer.chd")))
        assertEquals("Moon Racer (Japan)", index.find(header("T-1234G", "J"), listOf("Moon Racer [Translated].chd")))
        assertEquals("Crystal Saga, The (USA) (Disc 1)", index.find(header("MK-81307"), listOf("The Crystal Saga")))
    }

    @Test fun aHobbyGameWithABorrowedCodeGetsNoCover() {
        assertNull(index.find(header("MK-81500", title = "MY HOMEBREW"), listOf("My Homebrew.iso")))
    }

    @Test fun namesMatchWithoutTagsAndPunctuation() {
        assertEquals("Moon Racer (USA)", index.find(null, listOf("moon_racer.zip")))
        assertEquals("Moon Racer (USA)", index.find(null, listOf("Moon Racer (U) [!].cue")))
        assertEquals("Moon Racer (Europe) (En,Fr)", index.find(null, listOf("Moon Racer (Europe).chd")))
        assertEquals("Moon Racer (Japan)", index.find(null, listOf("Luna Drive.chd")))
        assertEquals("Moon Racer II (USA)", index.find(null, listOf("Moon Racer 2.chd")))
        assertEquals("Moon Racer (USA) (Demo)", index.find(null, listOf("Moon Racer (USA) (Demo).chd")))
        assertEquals("Crystal Saga, The (USA) (Disc 1)", index.find(null, listOf("The Crystal Saga (Disc 2).chd")))
        assertEquals("Pokéball _ Friends (Japan)", index.find(null, listOf("Pokeball & Friends.chd")))
    }

    @Test fun noGuessing() {
        for (n in listOf("Moon", "Moon Racer 3", "Moon Racers", "Cloud Garden", "(USA)", "")) assertNull(n, index.find(null, listOf(n)))
    }

    @Test fun checksums() {
        assertTrue(index.knowsTrackSize(1000))
        assertEquals("Moon Racer (USA)", index.findBySum(1000, 0xABCD))
        assertNull(index.findBySum(1000, 0xABCE))
    }

    @Test fun headersAreFoundInPlainAndRawSectors() {
        for (at in listOf(0, 16, 24)) {
            val b = ByteArray(512) { ' '.code.toByte() }
            fun put(o: Int, s: String) = s.toByteArray().copyInto(b, at + o)
            put(0, "SEGA SEGASATURN "); put(0x20, "T-1234G   V1.000"); put(0x40, "JT"); put(0x60, "LUNA DRIVE")
            assertEquals(DiscHeader("T1234G", "JT", "LUNA DRIVE"), DiscHeader.parse(b))
        }
        assertNull(DiscHeader.parse(ByteArray(512)))
        assertNull(DiscHeader.parse(ByteArray(10)))
    }

    @Test fun theListThatShipsWithTheApp() {
        val f = listOf("src/main/assets/cover_index.tsv", "app/src/main/assets/cover_index.tsv").map { java.io.File(it) }.firstOrNull { it.exists() } ?: return
        val real = f.bufferedReader(Charsets.UTF_8).useLines { CoverIndex(it) }
        assertTrue(real.size > 2000)
        val names = f.readLines(Charsets.UTF_8).map { it.substringBefore('\t') }
        // Every picture's own name leads to a picture of the same game.
        for (n in names) {
            val hit = real.find(null, listOf("$n.chd"))
            assertNotNull(n, hit)
            assertEquals(CoverIndex.nameKey(n), CoverIndex.nameKey(hit!!))
        }
        for (own in listOf("Cloud Garden", "Crystal Keep", "Ember Hall", "Neon Loop", "Ringway Racer", "Sky Orchard", "Starlight Saga", "Test Disc", "Pad Test"))
            assertNull(own, real.find(header("QC-0001", "JTUE", own.uppercase()), listOf(own)))
    }

    @Test fun tileTitles() {
        assertEquals("Moon Racer", CoverIndex.displayTitle("Moon Racer (USA) [T+Eng]"))
        assertEquals("(USA)", CoverIndex.displayTitle("(USA)"))
    }
}
