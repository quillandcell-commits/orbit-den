package com.quillandcell.orbitden.domain

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupMemoryTest {
    private fun item(name: String, size: Int) = BackupMemory.Item(name.padEnd(11, '\u0000').toByteArray(), 1,
        "COMMENT   ".toByteArray(), byteArrayOf(1, 2, 3, 4), ByteArray(size) { (it * 7 + size).toByte() })

    @Test fun savesOfEverySizeComeBackUnchanged() {
        val sizes = (1..400) + listOf(1000, 4096, 16_000, 30_000)
        for (n in sizes) {
            val m = BackupMemory.blank(64 * 1024)
            assertTrue(m.put(item("SAVE", n)))
            val s = m.saves().single()
            assertEquals("SAVE", s.name)
            assertEquals(n, s.size)
            val back = m.item(s)
            assertArrayEquals("size $n", item("SAVE", n).data, back.data)
            assertEquals(1.toByte(), back.language)
        }
    }

    @Test fun bothFileLayoutsAreRead() {
        val m = BackupMemory.blank(32 * 1024)
        m.put(item("ONE", 500))
        for (interleaved in listOf(true, false)) {
            val f = m.toBytes(interleaved)
            assertEquals(if (interleaved) 64 * 1024 else 32 * 1024, f.size)
            val r = BackupMemory.parse(f)!!
            assertEquals("ONE", r.saves().single().name)
            assertArrayEquals(f, r.toBytes())
        }
    }

    @Test fun sameNameReplacesAndDeleteFreesTheRoom() {
        val m = BackupMemory.blank(32 * 1024)
        assertTrue(m.put(item("A", 20_000)))
        assertTrue(m.put(item("A", 25_000)))            // only fits because it replaces the first
        assertFalse(m.put(item("B", 20_000)))
        assertEquals(1, m.saves().size)
        m.delete(m.saves().single())
        assertTrue(m.saves().isEmpty())
        assertTrue(m.put(item("B", 20_000)))
    }

    @Test fun aSaveThatDoesNotFitLeavesTheOldOneAlone() {
        val m = BackupMemory.blank(32 * 1024)
        assertTrue(m.put(item("A", 10_000)))
        assertTrue(m.put(item("B", 10_000)))
        assertFalse(m.put(item("A", 25_000)))
        assertEquals(listOf("A", "B"), m.saves().map { it.name })
        assertArrayEquals(item("A", 10_000).data, m.item(m.saves().first()).data)
    }

    @Test fun strangersAreRejected() {
        assertNull(BackupMemory.parse(ByteArray(64 * 1024)))
        assertNull(BackupMemory.parse(ByteArray(10)))
        assertNotNull(BackupMemory.parse(BackupMemory.blank().toBytes()))
    }
}
