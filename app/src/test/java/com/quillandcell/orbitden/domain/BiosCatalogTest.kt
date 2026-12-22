package com.quillandcell.orbitden.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BiosCatalogTest {
    @Test fun md5OfKnownInput() {
        assertEquals("900150983cd24fb0d6963f7d28e17f72", BiosCatalog.md5("abc".byteInputStream()))
    }

    @Test fun recognisesAKnownDumpByHash() {
        val r = BiosCatalog.identify(BiosCatalog.BIOS_SIZE, "3240872C70984B6CBFDA1586CAB68DBE")
        assertTrue(r is BiosCatalog.Result.Recognized)
        assertEquals("mpr-17933.bin", (r as BiosCatalog.Result.Recognized).bios.fileName)
    }

    @Test fun rightSizeUnknownHashIsFlaggedUnknown() {
        assertTrue(BiosCatalog.identify(BiosCatalog.BIOS_SIZE, "0".repeat(32)) is BiosCatalog.Result.UnknownDump)
    }

    @Test fun wrongSizeIsRejected() {
        assertTrue(BiosCatalog.identify(1234, "3240872c70984b6cbfda1586cab68dbe") is BiosCatalog.Result.WrongSize)
    }

    @Test fun catalogHashesAreWellFormedAndUnique() {
        val hashes = BiosCatalog.known.map { it.md5 }
        assertTrue(hashes.all { it.matches(Regex("[0-9a-f]{32}")) })
        assertEquals(hashes.size, hashes.toSet().size)
    }
}
