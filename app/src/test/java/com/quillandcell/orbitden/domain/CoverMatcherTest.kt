package com.quillandcell.orbitden.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoverMatcherTest {
    private fun img(p: String) = CoverMatcher.Image(p, "uri:$p")

    @Test fun sameNameNextToTheGameWins() {
        val idx = CoverMatcher.Index(listOf(img("RPG/Legend (USA).png"), img("covers/Legend (USA).jpg")))
        assertEquals("uri:RPG/Legend (USA).png", idx.find(listOf("RPG/Legend (USA).chd"), "RPG", false))
    }

    @Test fun discTagsAreIgnored() {
        val idx = CoverMatcher.Index(listOf(img("Saga/Star Saga (Disc 1).jpg")))
        assertEquals("uri:Saga/Star Saga (Disc 1).jpg",
            idx.find(listOf("Saga/Star Saga (Disc 1).chd", "Saga/Star Saga (Disc 2).chd"), "Saga", true))
        val idx2 = CoverMatcher.Index(listOf(img("Saga/Star Saga.png")))
        assertEquals("uri:Saga/Star Saga.png", idx2.find(listOf("Saga/Star Saga (Disc 2).chd"), "Saga", true))
    }

    @Test fun genericNamesOnlyInAGamesOwnFolder() {
        val idx = CoverMatcher.Index(listOf(img("Legend/cover.jpg"), img("Mixed/folder.png")))
        assertEquals("uri:Legend/cover.jpg", idx.find(listOf("Legend/Legend.cue"), "Legend", true))
        assertNull(idx.find(listOf("Mixed/Other.chd"), "Mixed", false))   // folder holds several games
    }

    @Test fun coverFoldersAndTheExtraFolder() {
        val idx = CoverMatcher.Index(listOf(img("media/covers/Racer.png"), img("Random/Racer.png")),
            extra = listOf(img("psx/covers/Puzzle Quest (Europe).png")))
        assertEquals("uri:media/covers/Racer.png", idx.find(listOf("Racer.chd"), "", false))
        assertEquals("uri:psx/covers/Puzzle Quest (Europe).png", idx.find(listOf("PQ/Puzzle Quest (Europe).cue"), "PQ", false))
        assertNull(CoverMatcher.Index(listOf(img("Random/Racer.png"))).find(listOf("Racer.chd"), "", false))
    }

    @Test fun keyNormalises() {
        assertEquals("legend of x (usa)", CoverMatcher.key("RPG/Legend_of_X  (USA) (Disc 1).chd"))
    }
}
