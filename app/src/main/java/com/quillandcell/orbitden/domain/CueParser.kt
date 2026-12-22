package com.quillandcell.orbitden.domain

/** Extracts the track files a .cue sheet points at (so they're hidden from the library grid). */
object CueParser {
    private val fileLine = Regex("""^\s*FILE\s+(?:"([^"]+)"|(\S+))\s+\S+\s*$""", RegexOption.IGNORE_CASE)

    fun referencedFiles(cueText: String): List<String> =
        cueText.removePrefix("\uFEFF").lineSequence()
            .mapNotNull { line -> fileLine.matchEntire(line)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } } }
            .map { it.replace('\\', '/').substringAfterLast('/') }
            .distinct()
            .toList()
}
