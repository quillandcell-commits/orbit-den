package com.quillandcell.orbitden.data

import android.graphics.Bitmap
import com.quillandcell.orbitden.core.CorePaths
import com.quillandcell.orbitden.core.EmulatorSession
import com.quillandcell.orbitden.data.db.AppDatabase
import com.quillandcell.orbitden.data.db.SaveStateEntity
import com.quillandcell.orbitden.domain.LaunchPlan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Save states: `files/states/<game>/slot<N>.state` + `slot<N>.png` thumbnail + `slot<N>.meta`
 * (disc / core version / time, so the files describe themselves) + a Room row.
 * Slot 0 is the automatic "where you left off" state written on exit; slots >= 1 are manual.
 *
 * The files are the source of truth: [syncFromDisk] rebuilds missing Room rows (after a backup
 * restore, or when a removed folder's game comes back — its rows were cascaded away).
 */
class SaveStateRepository(private val db: AppDatabase, private val paths: CorePaths) {
    private val dao = db.saveStates()
    private val writing = kotlinx.coroutines.sync.Mutex()   // background auto-save and exit auto-save never overlap

    fun observe(gameId: Long): Flow<List<SaveStateEntity>> = dao.observe(gameId)

    suspend fun get(gameId: Long, slot: Int): SaveStateEntity? = dao.get(gameId, slot)

    suspend fun save(gameId: Long, groupKey: String, slot: Int, disc: Int, session: EmulatorSession): Boolean =
        withContext(Dispatchers.IO) { writing.withLock {
            val dir = dirFor(groupKey).apply { mkdirs() }
            val state = File(dir, "slot$slot.state")
            if (!session.saveState(state.absolutePath)) return@withLock false   // atomic write natively
            val thumb = File(dir, "slot$slot.png")
            val wroteThumb = session.screenshot()?.let { bmp ->
                val scaled = if (bmp.width > THUMB_W) Bitmap.createScaledBitmap(bmp, THUMB_W, bmp.height * THUMB_W / bmp.width, true) else bmp
                val tmp = File(dir, "slot$slot.png.tmp")
                tmp.outputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
                tmp.renameTo(thumb)
            } ?: false
            val meta = StateMeta(disc, session.coreVersion, System.currentTimeMillis())
            runCatching { meta.write(File(dir, "slot$slot.meta")) }
            dao.upsert(SaveStateEntity(
                id = dao.get(gameId, slot)?.id ?: 0,
                gameId = gameId, slot = slot, statePath = state.absolutePath,
                thumbnailPath = if (wroteThumb) thumb.absolutePath else null,
                discNumber = disc, coreVersion = meta.coreVersion,
                createdAt = meta.createdAt,
            ))
            true
        } }

    sealed interface LoadResult {
        data object Ok : LoadResult
        data object Missing : LoadResult
        data object Failed : LoadResult
    }

    suspend fun load(s: SaveStateEntity, session: EmulatorSession): LoadResult = withContext(Dispatchers.IO) {
        if (!File(s.statePath).exists()) return@withContext LoadResult.Missing
        if (session.loadState(s.statePath)) LoadResult.Ok else LoadResult.Failed
    }

    suspend fun delete(s: SaveStateEntity) = withContext(Dispatchers.IO) {
        File(s.statePath).delete()
        s.thumbnailPath?.let { File(it).delete() }
        File(s.statePath.removeSuffix(".state") + ".meta").delete()
        dao.delete(s.id)
    }

    suspend fun nextFreeSlot(gameId: Long): Int = (dao.maxSlot(gameId) ?: 0) + 1

    fun dirFor(groupKey: String) = File(paths.states, stateDirName(groupKey))

    /** Every Room row (backup uses it to describe states saved before .meta files existed). */
    suspend fun all(): List<SaveStateEntity> = dao.all()

    /**
     * Makes Room match the state files on disk for these games: adds rows for files that have
     * none, and (for [refresh] directories, e.g. just restored) rewrites rows from the files.
     * @return number of rows added or refreshed.
     */
    suspend fun syncFromDisk(games: List<Pair<Long, String>>, refresh: Set<String> = emptySet()): Int =
        withContext(Dispatchers.IO) {
            var changed = 0
            for ((gameId, groupKey) in games) {
                val dir = dirFor(groupKey)
                val files = dir.listFiles { f -> f.isFile && SLOT_FILE.matches(f.name) }.orEmpty()
                for (f in files) {
                    val slot = SLOT_FILE.matchEntire(f.name)!!.groupValues[1].toInt()
                    val existing = dao.get(gameId, slot)
                    if (existing != null && dir.name !in refresh) continue
                    val meta = StateMeta.read(File(dir, "slot$slot.meta"))
                    val thumb = File(dir, "slot$slot.png").takeIf { it.isFile }
                    dao.upsert(SaveStateEntity(
                        id = existing?.id ?: 0, gameId = gameId, slot = slot, statePath = f.absolutePath,
                        thumbnailPath = thumb?.absolutePath,
                        discNumber = meta?.disc ?: 1, coreVersion = meta?.coreVersion ?: "",
                        createdAt = meta?.createdAt ?: f.lastModified(),
                    ))
                    changed++
                }
            }
            changed
        }

    companion object {
        const val AUTO_SLOT = 0
        const val THUMB_W = 320
        private val SLOT_FILE = Regex("""slot(\d{1,3})\.state""")

        fun stateDirName(groupKey: String) = LaunchPlan.gameKey(groupKey)
    }
}

/** Tiny `key=value` sidecar next to each state. Unknown core version = "" (never warned about). */
data class StateMeta(val disc: Int, val coreVersion: String, val createdAt: Long) {
    fun toText() = "disc=$disc\ncore=${coreVersion.replace('\n', ' ')}\ncreated=$createdAt\n"

    fun write(f: File) {
        val tmp = File(f.path + ".tmp")
        tmp.writeText(toText())
        if (!tmp.renameTo(f)) { tmp.copyTo(f, overwrite = true); tmp.delete() }
    }

    companion object {
        fun parse(text: String): StateMeta? {
            val m = text.lineSequence().mapNotNull { l -> l.split('=', limit = 2).takeIf { it.size == 2 } }
                .associate { (k, v) -> k.trim() to v.trim() }
            val created = m["created"]?.toLongOrNull() ?: return null
            return StateMeta(m["disc"]?.toIntOrNull()?.coerceIn(1, 9) ?: 1, m["core"].orEmpty().take(64), created)
        }

        fun read(f: File): StateMeta? = if (f.isFile && f.length() < 4096) runCatching { parse(f.readText()) }.getOrNull() else null
    }
}
