package com.quillandcell.orbitden.domain

/**
 * Decides what path to hand the core for a library entry:
 *  - the user's own .m3u if they have one,
 *  - a generated .m3u (written to app cache) for auto-grouped multi-disc games,
 *  - otherwise the single disc file.
 */
object LaunchPlan {
    data class Disc(val discNumber: Int, val relativePath: String)

    data class Target(
        val corePath: String,               // what retro_load_game receives
        val generatedPlaylist: String?,     // m3u text to write at corePath (null = path is in the user's folder)
    )

    /** @param cacheM3uPath real file path in app cache used when we must generate a playlist */
    fun plan(folderId: Long, discs: List<Disc>, userPlaylistRelPath: String?, cacheM3uPath: String): Target {
        require(discs.isNotEmpty()) { "game has no discs" }
        if (!userPlaylistRelPath.isNullOrEmpty()) {
            return Target(VirtualPaths.build(folderId, userPlaylistRelPath), null)
        }
        val ordered = discs.sortedBy { it.discNumber }
        if (ordered.size == 1) return Target(VirtualPaths.build(folderId, ordered[0].relativePath), null)
        // absolute virtual paths: the m3u itself lives in app cache, not in the user's folder
        val m3u = M3uParser.write(ordered.map { VirtualPaths.build(folderId, it.relativePath) })
        return Target(cacheM3uPath, m3u)
    }

    /** File-name-safe, stable key for a game's save states and covers (survives rescans and re-adding the folder). */
    fun gameKey(groupKey: String): String {
        val cleaned = groupKey.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(80)
        return cleaned.ifEmpty { "game" }
    }
}
