package com.quillandcell.orbitden.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySortTest {
    private val a = LibrarySort.Facts("apple", false, 50, 10, 3)
    private val b = LibrarySort.Facts("Bear", true, null, 0, 1)
    private val c = LibrarySort.Facts("Cat", false, 90, 5, 2)
    private fun order(s: LibrarySort) = listOf(c, b, a).sortedWith(s.comparator()).map { it.title }

    @Test fun orders() {
        assertEquals(listOf("Bear", "apple", "Cat"), order(LibrarySort.TITLE))       // favourite first
        assertEquals(listOf("Cat", "apple", "Bear"), order(LibrarySort.RECENTLY_PLAYED))
        assertEquals(listOf("apple", "Cat", "Bear"), order(LibrarySort.MOST_PLAYED))
        assertEquals(listOf("apple", "Cat", "Bear"), order(LibrarySort.RECENTLY_ADDED))
        assertEquals(LibrarySort.TITLE, LibrarySort.of("nonsense"))
    }

    @Test fun search() {
        assertTrue(LibrarySort.matches("Crystal Keep (USA)", "keep CRY"))
        assertTrue(LibrarySort.matches("Café Dash", "cafe"))
        assertTrue(LibrarySort.matches("Anything", "  "))
        assertFalse(LibrarySort.matches("Crystal Keep", "crystal kept"))
    }
}
