package com.quillandcell.orbitden.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupFormatTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z -> for ((n, b) in entries) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
        return bos.toByteArray()
    }

    private val manifest = BackupFormat.MANIFEST to BackupFormat.manifestText("1.0.0", 1L, 1, 1).toByteArray()

    @Test fun classifiesOnlyOurFiles() {
        assertEquals(BackupFormat.Kind.CARD, BackupFormat.classify("saves/backup.bin"))
        assertEquals(BackupFormat.Kind.STATE, BackupFormat.classify("states/crystal_caverns/slot0.state"))
        assertEquals(BackupFormat.Kind.THUMB, BackupFormat.classify("states/crystal_caverns/slot12.png"))
        assertEquals(BackupFormat.Kind.META, BackupFormat.classify("states/crystal_caverns/slot3.meta"))
        assertEquals(BackupFormat.Kind.CHEATS, BackupFormat.classify("cheats.tsv"))
        assertNull(BackupFormat.classify("cheats/../cheats.tsv"))
        assertNull(BackupFormat.classify("states/../../databases/library.db"))
        assertNull(BackupFormat.classify("saves/../backup.bin"))
        assertNull(BackupFormat.classify("/data/data/x/saves/backup.bin"))
        assertNull(BackupFormat.classify("states/a/slot1.exe"))
        assertNull(BackupFormat.classify("saves/other.bin"))
    }

    @Test fun extractsAValidBackupAndSkipsStrangers() {
        val data = zip(manifest, "saves/backup.bin" to ByteArray(128 * 1024), "states/a/slot1.state" to ByteArray(1000),
            "readme.txt" to "hi".toByteArray())
        val x = BackupFormat.extract(ByteArrayInputStream(data), tmp.newFolder("s"))
        assertEquals(setOf("saves/backup.bin", "states/a/slot1.state"), x.files.keys)
        assertEquals(1, x.skipped)
        assertTrue(x.files.values.all { it.isFile })
    }

    @Test fun zipSlipNamesNeverLeaveStaging() {
        val staging = tmp.newFolder("s")
        val data = zip(manifest, "../../evil.srm" to ByteArray(10), "saves/../../evil2.srm" to ByteArray(10))
        val x = BackupFormat.extract(ByteArrayInputStream(data), staging)
        assertTrue(x.files.isEmpty())
        assertFalse(java.io.File(tmp.root, "evil.srm").exists())
        assertFalse(java.io.File(tmp.root, "evil2.srm").exists())
    }

    @Test fun oversizedEntryIsRejectedWhileDecompressing() {
        // Highly compressible: tiny in the archive, over the cap once inflated (zip bomb pattern).
        val big = ByteArray((BackupFormat.MAX_CARD + 1).toInt())
        val data = zip(manifest, "saves/backup.bin" to big)
        try {
            BackupFormat.extract(ByteArrayInputStream(data), tmp.newFolder("s")); fail("expected Invalid")
        } catch (e: BackupFormat.Invalid) { assertTrue(e.message!!.contains("larger")) }
    }

    @Test fun requiresOurManifest() {
        try {
            BackupFormat.extract(ByteArrayInputStream(zip("saves/backup.bin" to ByteArray(10))), tmp.newFolder("a")); fail()
        } catch (e: BackupFormat.Invalid) { assertTrue(e.message!!.contains("isn't an Orbit Den backup")) }
        val other = BackupFormat.MANIFEST to "format=1\napp=com.example.other\ncreated=1\n".toByteArray()
        try {
            BackupFormat.extract(ByteArrayInputStream(zip(other)), tmp.newFolder("b")); fail()
        } catch (e: BackupFormat.Invalid) { assertTrue(e.message!!.contains("different app")) }
        val newer = BackupFormat.MANIFEST to "format=99\napp=${BackupFormat.APP_ID}\ncreated=1\n".toByteArray()
        try {
            BackupFormat.extract(ByteArrayInputStream(zip(newer)), tmp.newFolder("c")); fail()
        } catch (e: BackupFormat.Invalid) { assertTrue(e.message!!.contains("newer")) }
    }

    @Test fun stateMetaRoundTripsAndToleratesJunk() {
        val m = com.quillandcell.orbitden.data.StateMeta(2, "r24l 1.2", 1234L)
        assertEquals(m, com.quillandcell.orbitden.data.StateMeta.parse(m.toText()))
        assertNull(com.quillandcell.orbitden.data.StateMeta.parse("garbage"))
        assertEquals(9, com.quillandcell.orbitden.data.StateMeta.parse("disc=77\ncreated=5")!!.disc)   // clamped
    }
}
