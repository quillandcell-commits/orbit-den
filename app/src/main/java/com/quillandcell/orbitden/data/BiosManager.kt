package com.quillandcell.orbitden.data

import android.content.Context
import android.net.Uri
import com.quillandcell.orbitden.core.CorePaths
import com.quillandcell.orbitden.data.db.AppDatabase
import com.quillandcell.orbitden.data.db.BiosEntity
import com.quillandcell.orbitden.domain.BiosCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * Optional user BIOS import. The app never ships a BIOS; without one, the core's
 * built-in replacement is used. Imports are MD5-verified and copied (under the file name
 * the core searches for) into the app-private system directory.
 */
class BiosManager(context: Context, private val db: AppDatabase, private val paths: CorePaths) {
    private val resolver = context.applicationContext.contentResolver

    val imported: Flow<List<BiosEntity>> = db.bios().observeAll()

    sealed interface ImportResult {
        data class Imported(val bios: BiosCatalog.KnownBios) : ImportResult
        data class Rejected(val reason: String) : ImportResult
    }

    suspend fun import(uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        val tmp = File(paths.cache, "bios_import.tmp")
        try {
            // copy and hash in one pass; stop early if it's clearly not a BIOS
            val md = MessageDigest.getInstance("MD5")
            var size = 0L
            val opened = resolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        size += n
                        if (size > BiosCatalog.BIOS_SIZE) break
                        md.update(buf, 0, n)
                        out.write(buf, 0, n)
                    }
                }
                true
            }
            if (opened != true) return@withContext ImportResult.Rejected("Couldn't read that file.")
            val md5 = md.digest().joinToString("") { "%02x".format(it) }
            when (val r = BiosCatalog.identify(size, md5)) {
                is BiosCatalog.Result.WrongSize -> ImportResult.Rejected(
                    "That isn't a console BIOS (it is exactly 512 KB).")
                // Less common revisions are fine too; the player just gets told it isn't on our list.
                is BiosCatalog.Result.UnknownDump -> {
                    install(tmp, md5, "Unlisted version", false)
                    ImportResult.Imported(BiosCatalog.KnownBios(BiosCatalog.CORE_FILE, "Unlisted version", BiosCatalog.Region.ANY, md5))
                }
                is BiosCatalog.Result.Recognized -> {
                    install(tmp, md5, r.bios.model, true)
                    ImportResult.Imported(r.bios)
                }
            }
        } finally {
            tmp.delete()
        }
    }

    private suspend fun install(tmp: File, md5: String, model: String, recognized: Boolean) {
        val dest = File(paths.system, BiosCatalog.CORE_FILE)
        if (!tmp.renameTo(dest)) tmp.copyTo(dest, overwrite = true)
        db.bios().replaceForFile(BiosEntity(md5 = md5, fileName = BiosCatalog.CORE_FILE, model = model,
            region = null, recognized = recognized, importedAt = System.currentTimeMillis()))
    }

    suspend fun delete(bios: BiosEntity) = withContext(Dispatchers.IO) {
        File(paths.system, bios.fileName).delete()
        db.bios().delete(bios.md5)
    }
}
