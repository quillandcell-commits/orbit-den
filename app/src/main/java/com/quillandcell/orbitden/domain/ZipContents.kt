package com.quillandcell.orbitden.domain

/**
 * What to take out of a zipped game, and what to boot afterwards (pure, unit-tested).
 * Only disc-image files are extracted; readme files, covers, executables and anything with
 * a path that tries to leave the extraction folder are ignored.
 */
object ZipContents {
    /** Disc image parts worth extracting (.sub/.ccd/.mds are companions some dumps include). */
    val EXTRACT_EXT = setOf("cue", "bin", "img", "iso", "chd", "m3u", "ccd", "sub", "mdf", "mds", "wav")

    /**
     * A safe relative path for an entry, or null to skip it. Keeps sub-folders (cue sheets refer
     * to their tracks relatively) but never "..", absolute paths or drive letters.
     */
    fun safeName(entryName: String): String? {
        val n = entryName.replace('\\', '/').trimStart('/')
        if (n.isEmpty() || n.endsWith("/")) return null
        val parts = n.split('/')
        if (parts.any { it == ".." || it == "." || it.isEmpty() || ':' in it }) return null
        if (parts.any { it.startsWith("__MACOSX", ignoreCase = true) || it.startsWith("._") }) return null
        val ext = n.substringAfterLast('.', "").lowercase()
        return if (ext in EXTRACT_EXT) n else null
    }

    /**
     * Which extracted files to boot, in disc order: the zip's own .m3u if it has one, else every
     * .cue (multi-disc zips), else .chd / .ccd / .mds / .iso images, else a lone .bin / .img / .mdf.
     * [paths] are the extracted relative paths. Empty = no game disc in this zip.
     */
    fun pickPlayable(paths: List<String>): List<String> {
        fun ext(p: String) = p.substringAfterLast('.', "").lowercase()
        fun ordered(list: List<String>) = list.sortedWith(compareBy(
            { DiscGrouping.parseDiscNumber(it.substringAfterLast('/').substringBeforeLast('.')).second ?: 0 },
            { it.lowercase() }))
        paths.filter { ext(it) == "m3u" }.let { if (it.isNotEmpty()) return listOf(it.minBy { p -> p.length }) }
        for (group in listOf(setOf("cue"), setOf("chd"), setOf("ccd"), setOf("mds"), setOf("iso"))) {
            val hits = paths.filter { ext(it) in group }
            if (hits.isNotEmpty()) return ordered(hits)
        }
        // no description file: every disc of a set, or else the first (data) track
        val raw = ordered(paths.filter { ext(it) in setOf("bin", "img", "mdf") })
        val discs = raw.filter { DiscGrouping.parseDiscNumber(it.substringAfterLast('/').substringBeforeLast('.')).second != null }
            .distinctBy { DiscGrouping.parseDiscNumber(it.substringAfterLast('/').substringBeforeLast('.')).second }
        return if (discs.size > 1) discs else raw.take(1)
    }
}
