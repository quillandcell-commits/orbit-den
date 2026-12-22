package com.quillandcell.orbitden.domain

/**
 * Turns a flat list of files from the user's folder into library entries:
 * multi-disc sets ("Disc 1", "CD2", "(Disc 3 of 4)"...) collapse into ONE tile.
 */
data class DiscFile(
    val fileName: String,
    val relativePath: String,       // path inside the library folder, '/'-separated, e.g. "RPG/FF7 (Disc 1).chd"
    val sizeBytes: Long = 0,
    val lastModified: Long = 0,
    val documentUri: String = "",   // SAF document URI (informational; launching uses relativePath)
)

data class LibraryGame(
    val title: String,          // cleaned display title, e.g. "Final Fantasy VII (USA)"
    val groupKey: String,       // stable id for the group (lower-cased base name)
    val discs: List<DiscFile>,  // ordered disc 1..n (or the single playable file)
    val playlist: DiscFile?,    // the .m3u if the user already has one
) {
    val discCount get() = discs.size
}

object DiscGrouping {
    // "(Disc 1)", "(Disc 1 of 3)", "[Disk 2]", "- CD3", "_cd 1", "Disc1".
    // The keyword must start a word (not "ABCD2") and the number must end one (not "CD2X").
    private val discTag = Regex(
        """[\s_\-]*[\(\[]?\s*(?<![A-Za-z0-9])(?:disc|disk|cd)\s*[_\- ]?(\d{1,2})(?![A-Za-z0-9])(?:\s*of\s*\d{1,2})?\s*[\)\]]?""",
        RegexOption.IGNORE_CASE
    )

    /** Returns (baseTitle, discNumber or null). */
    fun parseDiscNumber(nameWithoutExt: String): Pair<String, Int?> {
        val m = discTag.findAll(nameWithoutExt).lastOrNull() ?: return nameWithoutExt.trim() to null
        val base = (nameWithoutExt.removeRange(m.range)).replace(Regex("""\s{2,}"""), " ").trim()
        return base to m.groupValues[1].toInt()
    }

    fun group(files: List<DiscFile>, readText: (DiscFile) -> String? = { null }): List<LibraryGame> {
        val byName = files.associateBy { it.fileName.lowercase() }
        val hidden = mutableSetOf<String>()   // lower-case file names consumed by cue / m3u
        val result = mutableListOf<LibraryGame>()

        // 1) .bin tracks referenced by a .cue are not games by themselves
        files.filter { GameFormat.of(it.fileName) == GameFormat.CUE }.forEach { cue ->
            readText(cue)?.let { text -> CueParser.referencedFiles(text).forEach { hidden += it.lowercase() } }
        }
        // 2) existing .m3u playlists win: their discs become one tile
        files.filter { GameFormat.of(it.fileName) == GameFormat.M3U }.forEach { m3u ->
            val entries = readText(m3u)?.let { M3uParser.parse(it) }.orEmpty()
            val discs = entries.mapNotNull { byName[it.substringAfterLast('/').lowercase()] }
            if (discs.isNotEmpty()) {
                discs.forEach { hidden += it.fileName.lowercase() }
                val name = m3u.fileName.substringBeforeLast('.')
                result += LibraryGame(prettyTitle(name), name.lowercase(), discs, playlist = m3u)
            }
        }
        // 3) everything else playable: group by base title
        val playable = files.filter { f ->
            val fmt = GameFormat.of(f.fileName) ?: return@filter false
            f.fileName.lowercase() !in hidden && !fmt.isPlaylist &&
                (!fmt.isCompanion || !hasDescriptor(f, byName))
        }
        playable.groupBy { parseDiscNumber(it.fileName.substringBeforeLast('.')).first.lowercase() }
            .forEach { (key, group) ->
                val sorted = group.sortedWith(compareBy(
                    { parseDiscNumber(it.fileName.substringBeforeLast('.')).second ?: 0 },
                    { formatRank(it.fileName) }))
                // If the same disc exists in two formats (e.g. .chd and .cue), keep the best one.
                val discs = sorted.distinctBy { parseDiscNumber(it.fileName.substringBeforeLast('.')).second ?: 0 }
                val title = prettyTitle(parseDiscNumber(discs.first().fileName.substringBeforeLast('.')).first)
                result += LibraryGame(title, key, discs, playlist = null)
            }
        return result.sortedBy { it.title.lowercase() }
    }

    /**
     * "007_-_tomorrow_never_dies" -> "007 - Tomorrow Never Dies". Only touches underscore-for-space
     * names (common in zip archives); normal names are shown exactly as the player named them.
     */
    fun prettyTitle(name: String): String {
        if (' ' in name || '_' !in name) return name
        val spaced = name.replace('_', ' ').replace(Regex("""\s{2,}"""), " ").trim()
        if (spaced != spaced.lowercase()) return spaced
        return spaced.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercaseChar() } }
    }

    private fun hasDescriptor(bin: DiscFile, byName: Map<String, DiscFile>): Boolean {
        val stem = bin.fileName.substringBeforeLast('.')
        // "Game (Track 1).bin" belongs to "Game.cue"
        val baseStem = stem.replace(Regex("""\s*\(Track \d+\)$""", RegexOption.IGNORE_CASE), "")
        return listOf("cue", "ccd", "mds").any { "$stem.$it".lowercase() in byName || "$baseStem.$it".lowercase() in byName }
    }

    /** Lower is better when the same disc is present in several formats. */
    private fun formatRank(fileName: String) = when (GameFormat.of(fileName)) {
        GameFormat.CHD -> 0; GameFormat.CUE -> 1; GameFormat.CCD -> 2; GameFormat.MDS -> 3
        GameFormat.ISO -> 4; GameFormat.BIN, GameFormat.IMG, GameFormat.MDF -> 5; GameFormat.ZIP -> 8; GameFormat.SEVEN_ZIP -> 8; else -> 9
    }
}
