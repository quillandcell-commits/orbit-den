package com.quillandcell.orbitden.domain

/**
 * Virtual paths understood by the native VFS: "/saf/<folderId>/<relative/path>".
 * The core resolves a .cue's "Track 1.bin" or an .m3u's "Disc 2.chd" relative to the
 * containing file, so they stay inside the same library folder automatically.
 */
object VirtualPaths {
    const val PREFIX = "/saf/"

    data class Parsed(val folderId: Long, val segments: List<String>)

    fun build(folderId: Long, relativePath: String): String =
        PREFIX + folderId + "/" + normalize(relativePath).joinToString("/")

    /** Returns null for paths outside the SAF namespace or that escape the folder with "..". */
    fun parse(path: String): Parsed? {
        if (!path.startsWith(PREFIX)) return null
        val rest = path.substring(PREFIX.length)
        val id = rest.substringBefore('/').toLongOrNull() ?: return null
        val raw = rest.substringAfter('/', "")
        val segs = normalizeOrNull(raw) ?: return null
        return Parsed(id, segs)
    }

    fun normalize(relativePath: String): List<String> =
        normalizeOrNull(relativePath) ?: throw IllegalArgumentException("path escapes its folder: $relativePath")

    private fun normalizeOrNull(relativePath: String): List<String>? {
        val out = ArrayDeque<String>()
        for (seg in relativePath.replace('\\', '/').split('/')) {
            when (seg) {
                "", "." -> Unit
                ".." -> if (out.isEmpty()) return null else out.removeLast()
                else -> out.addLast(seg)
            }
        }
        return out.toList()
    }
}
