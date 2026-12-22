package com.quillandcell.orbitden.data

import com.quillandcell.orbitden.data.db.AppDatabase
import com.quillandcell.orbitden.data.db.GameSettingsEntity
import com.quillandcell.orbitden.domain.SettingsFormat
import com.quillandcell.orbitden.input.ControlsSettings
import java.io.File

/**
 * Controls, picture and per-game choices for backups. Choices for games that aren't in the library
 * yet (a new phone, before its folder is added) wait in [pending] until the game shows up.
 */
class SettingsBackup(private val db: AppDatabase, private val controls: ControlsSettings, private val pending: File) {

    suspend fun export(games: List<Pair<Long, String>>): String {
        val keys = games.toMap()
        val rows = db.settings().all().mapNotNull { s -> keys[s.gameId]?.let { it to fields(s) } }.toMap()
        return SettingsFormat.encode(controls.export(), waiting() + rows)
    }

    suspend fun import(text: String, games: List<Pair<Long, String>>): Int {
        val p = SettingsFormat.parse(text)
        val n = controls.import(p.prefs)
        savePending(waiting() + p.games)
        applyPending(games)
        return n + p.games.size
    }

    /** Called after a restore and whenever the library changes. */
    suspend fun applyPending(games: List<Pair<Long, String>>) {
        val left = waiting().toMutableMap()
        if (left.isEmpty()) return
        for ((id, key) in games) left.remove(key)?.let { db.settings().upsert(entity(id, it)) }
        savePending(left)
    }

    private fun waiting(): Map<String, Map<String, String>> =
        if (pending.isFile) runCatching { SettingsFormat.parse(pending.readText()).games }.getOrDefault(emptyMap()) else emptyMap()

    private fun savePending(m: Map<String, Map<String, String>>) {
        if (m.isEmpty()) pending.delete() else pending.writeText(SettingsFormat.encode(emptyMap(), m))
    }

    private fun fields(s: GameSettingsEntity): Map<String, String> = buildMap {
        fun put(k: String, v: Any?) { if (v != null) this[k] = v.toString() }
        put("pad", s.controllerType); put("resolution", s.resolution); put("shader", s.shader); put("frame_skip", s.frameSkip)
        put("multitap", s.multitap); put("cartridge", s.cartridge); put("region", s.region); put("rotation", s.rotation)
        put("rbg_compute", s.rbgCompute)
    }

    private fun entity(id: Long, f: Map<String, String>) = GameSettingsEntity(id, f["pad"], f["resolution"], f["shader"],
        f["frame_skip"]?.toBooleanStrictOrNull(), f["multitap"]?.toBooleanStrictOrNull(), f["cartridge"], f["region"],
        f["rotation"]?.toIntOrNull()?.and(3), f["rbg_compute"]?.toBooleanStrictOrNull())
}
