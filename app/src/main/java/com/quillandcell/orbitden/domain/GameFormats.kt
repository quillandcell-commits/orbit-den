package com.quillandcell.orbitden.domain

/** Disc formats the library scanner recognises. */
enum class GameFormat(val extensions: Set<String>, val isPlaylist: Boolean = false, val isCompanion: Boolean = false) {
    CHD(setOf("chd")),
    CCD(setOf("ccd")),                   // CloneCD: with an .img of the same name
    MDS(setOf("mds")),                   // Alcohol 120%: with an .mdf of the same name
    CUE(setOf("cue")),                   // describes one or more .bin tracks
    M3U(setOf("m3u"), isPlaylist = true),
    ISO(setOf("iso")),
    // Raw images. Normally described by the .cue / .ccd / .mds next to them; playable alone if that's missing.
    BIN(setOf("bin"), isCompanion = true),
    IMG(setOf("img"), isCompanion = true),
    MDF(setOf("mdf"), isCompanion = true),
    ZIP(setOf("zip")),                   // zipped disc image(s): unzipped to app cache on first launch
    SEVEN_ZIP(setOf("7z"));              // same, for .7z archives

    val isArchive get() = this == ZIP || this == SEVEN_ZIP

    companion object {
        private val byExt = entries.flatMap { f -> f.extensions.map { it to f } }.toMap()
        fun of(fileName: String): GameFormat? = byExt[fileName.substringAfterLast('.', "").lowercase()]
    }
}
