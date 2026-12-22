package com.quillandcell.orbitden.domain

/**
 * Parses an .m3u multi-disc playlist: one relative file name per line,
 * '#' comments, optional BOM, any line ending.
 */
object M3uParser {
    fun parse(text: String): List<String> =
        text.removePrefix("\uFEFF")
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { it.replace('\\', '/') }
            .toList()

    /** Builds playlist text for discs sitting next to it (what we write when auto-grouping). */
    fun write(discFileNames: List<String>): String = discFileNames.joinToString("\n", postfix = "\n")
}
