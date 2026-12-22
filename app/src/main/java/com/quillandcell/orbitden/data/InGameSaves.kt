package com.quillandcell.orbitden.data

import android.content.Context
import android.net.Uri
import com.quillandcell.orbitden.core.CorePaths
import com.quillandcell.orbitden.core.EmulatorSession
import com.quillandcell.orbitden.domain.BackupMemory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * What games save by themselves (the console's backup memory). All games share one 8 MB memory,
 * over 100 times the original's, so it practically never fills up. Every change is made on a copy and
 * swapped in atomically, waits until no game is running, and keeps the previous file as .bak.
 */
class InGameSaves(context: Context, private val paths: CorePaths) {
    private val resolver = context.applicationContext.contentResolver
    private val file get() = paths.backupMemory

    data class Row(val name: String, val comment: String, val size: Int, val block: Int)

    suspend fun list(): List<Row> = locked { (read()?.saves() ?: emptyList()).map { Row(it.name, it.comment, it.size, it.block) } }

    suspend fun delete(r: Row): Boolean = locked {
        val m = read() ?: return@locked false
        val s = m.saves().firstOrNull { it.block == r.block && it.name == r.name } ?: return@locked false
        m.delete(s)
        write(m)
        true
    }

    /** The whole memory, in the layout Yaba Sanshiro and RetroArch's yabasanshiro core read. */
    suspend fun export(dest: Uri): Result<Int> = locked {
        runCatching {
            val m = read() ?: error("No in-game saves yet. Play a game and save in it first.")
            val n = m.saves().size
            require(n > 0) { "No in-game saves yet. Play a game and save in it first." }
            resolver.openOutputStream(dest, "wt")?.use { it.write(m.toBytes(true)) } ?: error("Couldn't write there.")
            n
        }
    }

    /** Copies every save from another emulator's file into ours; same-named saves are replaced. */
    suspend fun import(src: Uri): Result<Int> = locked {
        runCatching {
            val bytes = resolver.openInputStream(src)?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    require(out.size() <= BackupMemory.CORE_FILE_SIZE * 2) { "That file is too large to be a backup memory." }
                }
                out.toByteArray()
            } ?: error("Couldn't read that file.")
            merge(bytes)
        }
    }

    /** Used by [import] and by restoring an Orbit Den backup. Call inside [locked] or before games run. */
    private fun merge(bytes: ByteArray): Int {
        val theirs = BackupMemory.parse(bytes)
            ?: error("That isn't a backup memory file (expected .bin, .bkr or .srm from another emulator).")
        val saves = theirs.saves()
        require(saves.isNotEmpty()) { "There are no saves in that file." }
        val ours = read() ?: BackupMemory.blank()
        var n = 0
        for (s in saves) if (ours.put(theirs.item(s))) n++
        require(n > 0) { "There isn't enough room for these saves. Delete a few first." }
        write(ours)
        return n
    }

    suspend fun restore(from: File): Int = locked { merge(from.readBytes()) }

    private fun read(): BackupMemory? = file.takeIf { it.isFile }?.let { BackupMemory.parse(it.readBytes()) }

    private fun write(m: BackupMemory) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeBytes(m.toBytes(true))
        if (file.exists()) file.copyTo(File(file.path + ".bak"), overwrite = true)
        if (!tmp.renameTo(file)) { tmp.copyTo(file, overwrite = true); tmp.delete() }
    }

    private suspend fun <T> locked(block: () -> T): T =
        withContext(Dispatchers.IO) { EmulatorSession.lifecycle.withLock { block() } }
}
