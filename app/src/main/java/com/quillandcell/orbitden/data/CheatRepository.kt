package com.quillandcell.orbitden.data

import android.content.Context
import android.net.Uri
import com.quillandcell.orbitden.data.db.AppDatabase
import com.quillandcell.orbitden.data.db.CheatEntity
import com.quillandcell.orbitden.domain.CheatCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/** Per-game Action Replay codes (Room, keyed by group key). */
class CheatRepository(context: Context, db: AppDatabase) {
    private val dao = db.cheats()
    private val resolver = context.applicationContext.contentResolver

    fun observe(groupKey: String): Flow<List<CheatEntity>> = dao.observe(groupKey)

    /** @return null on success, or why the code was rejected. */
    suspend fun add(groupKey: String, description: String, codeText: String, enabled: Boolean = true): String? {
        return when (val p = CheatCode.parse(codeText)) {
            is CheatCode.Parsed.Bad -> p.reason
            is CheatCode.Parsed.Ok -> {
                dao.upsert(CheatEntity(groupKey = groupKey, description = description.trim().ifBlank { "Cheat" }.take(120),
                    code = p.code, enabled = enabled, sortOrder = dao.nextOrder(groupKey)))
                null
            }
        }
    }

    suspend fun update(c: CheatEntity, description: String, codeText: String): String? =
        when (val p = CheatCode.parse(codeText)) {
            is CheatCode.Parsed.Bad -> p.reason
            is CheatCode.Parsed.Ok -> { dao.upsert(c.copy(description = description.trim().ifBlank { "Cheat" }.take(120), code = p.code)); null }
        }

    suspend fun setEnabled(c: CheatEntity, on: Boolean) = dao.setEnabled(c.id, on)
    suspend fun disableAll(groupKey: String) = dao.disableAll(groupKey)
    suspend fun delete(c: CheatEntity) = dao.delete(c.id)

    data class ImportResult(val added: Int, val duplicates: Int, val invalid: Int)

    /** RetroArch .cht import. Codes already in the list are skipped; imported codes start OFF. */
    suspend fun importCht(groupKey: String, uri: Uri): Result<ImportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val text = resolver.openInputStream(uri)?.use { s ->
                val bytes = s.readNBytesCompat(2 * 1024 * 1024 + 1)
                require(bytes.size <= 2 * 1024 * 1024) { "That file is too large to be a cheat list." }
                bytes.toString(Charsets.UTF_8)
            } ?: error("Couldn't read that file.")
            val (entries, bad) = CheatCode.parseCht(text)
            require(entries.isNotEmpty() || bad > 0) { "No cheats found. Pick a RetroArch .cht file." }
            mergeInto(groupKey, entries.map { it.copy(enabled = false) }, bad)
        }
    }

    private suspend fun mergeInto(groupKey: String, entries: List<CheatCode.ChtEntry>, bad: Int): ImportResult {
        val have = dao.forGame(groupKey).map { it.code }.toHashSet()
        var order = dao.nextOrder(groupKey)
        val fresh = entries.filter { have.add(it.code) }
        dao.insertAll(fresh.map { CheatEntity(groupKey = groupKey, description = it.description, code = it.code,
            enabled = it.enabled, sortOrder = order++) })
        return ImportResult(fresh.size, entries.size - fresh.size, bad)
    }

    // ---- backup ---------------------------------------------------------------------------

    /** All cheats as tab-separated lines: groupKey, enabled(0/1), description, code. */
    suspend fun exportTsv(): String = buildString {
        for (c in dao.all()) {
            fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ')
            append(clean(c.groupKey)).append('\t').append(if (c.enabled) '1' else '0').append('\t')
                .append(clean(c.description)).append('\t').append(c.code).append('\n')
        }
    }

    /** Restores [exportTsv] output, merging (codes already present for a game are skipped). */
    suspend fun importTsv(text: String): Int {
        var added = 0
        text.lineSequence().mapNotNull { l -> l.split('\t').takeIf { it.size == 4 } }
            .groupBy({ it[0] }, { it })
            .forEach { (groupKey, rows) ->
                val entries = rows.mapNotNull { r ->
                    (CheatCode.parse(r[3]) as? CheatCode.Parsed.Ok)?.let { CheatCode.ChtEntry(r[2].take(120), it.code, r[1] == "1") }
                }
                added += mergeInto(groupKey.take(200), entries, 0).added
            }
        return added
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (out.size() < limit) {
            val n = read(buf, 0, minOf(buf.size, limit - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
