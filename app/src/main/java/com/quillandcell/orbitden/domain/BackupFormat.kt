package com.quillandcell.orbitden.domain

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

/**
 * The Orbit Den backup .zip (pure JVM, unit-tested):
 *
 *   backup.properties                 format=1, app id, app version, time   (required)
 *   saves/backup.bin                  in-game saves (the console's backup memory)
 *   saves/backup_cart_*.bin           save-memory cartridges
 *   states/<game>/slot<N>.state       save states (+ .png thumbnail, + .meta sidecar)
 *   settings.tsv                      controls, picture and per-game choices
 *   cheats.tsv                        Action Replay codes (v1.1; optional)
 *
 * Restoring never trusts the archive: only names matching that allowlist are extracted (so
 * "../" tricks can't escape the staging folder, checked again by canonical path), every
 * entry has a size cap counted while decompressing (headers can lie), and the total and
 * entry count are capped too, so a zip bomb fails fast instead of filling the phone.
 */
object BackupFormat {
    const val MANIFEST = "backup.properties"
    const val CHEATS = "cheats.tsv"
    const val SETTINGS = "settings.tsv"
    const val FORMAT = 1
    const val APP_ID = "com.quillandcell.orbitden"

    const val MAX_STATE = 32L * 1024 * 1024      // a state is ~9 MB before compression
    const val MAX_PNG = 2L * 1024 * 1024
    const val MAX_CARD = 8L * 1024 * 1024 + 4096 // backup memory
    const val MAX_SMALL = 16L * 1024             // manifest / .meta
    const val MAX_CHEATS = 4L * 1024 * 1024
    const val MAX_TOTAL = 1024L * 1024 * 1024    // 1 GB across the whole archive
    const val MAX_ENTRIES = 20_000

    enum class Kind(val cap: Long) { MANIFEST(MAX_SMALL), CARD(MAX_CARD), STATE(MAX_STATE), THUMB(MAX_PNG), META(MAX_SMALL), CHEATS(MAX_CHEATS), SETTINGS(MAX_CHEATS) }

    private val CARD = Regex("""saves/(backup|backup_cart_4m|backup_cart_32m)\.bin""")
    private val STATE = Regex("""states/([a-z0-9_]{1,80})/slot(\d{1,3})\.(state|png|meta)""")

    /** What an archive entry is, or null if it isn't ours (skipped, never extracted). */
    fun classify(name: String): Kind? = when {
        name == MANIFEST -> Kind.MANIFEST
        name == CHEATS -> Kind.CHEATS
        name == SETTINGS -> Kind.SETTINGS
        CARD.matches(name) -> Kind.CARD
        else -> STATE.matchEntire(name)?.let {
            when (it.groupValues[3]) { "state" -> Kind.STATE; "png" -> Kind.THUMB; else -> Kind.META }
        }
    }

    fun manifestText(appVersion: String, createdAt: Long, cards: Int, states: Int) = buildString {
        append("format=$FORMAT\n")
        append("app=$APP_ID\n")
        append("version=${appVersion.replace('\n', ' ')}\n")
        append("created=$createdAt\n")
        append("cards=$cards\n")
        append("states=$states\n")
    }

    data class Manifest(val format: Int, val app: String, val createdAt: Long)

    fun parseManifest(text: String): Manifest? {
        val m = text.lineSequence().mapNotNull { l -> l.split('=', limit = 2).takeIf { it.size == 2 } }
            .associate { (k, v) -> k.trim() to v.trim() }
        return Manifest(m["format"]?.toIntOrNull() ?: return null, m["app"] ?: return null, m["created"]?.toLongOrNull() ?: 0L)
    }

    class Invalid(message: String) : IOException(message)

    data class Extracted(val manifest: Manifest, val files: Map<String, File>, val skipped: Int, val bytes: Long)

    /**
     * Streams [input] into [staging] (which should be empty), enforcing the allowlist and caps.
     * @throws Invalid if this isn't an Orbit Den backup or breaks a limit.
     */
    fun extract(input: InputStream, staging: File): Extracted {
        val root = staging.canonicalFile.apply { mkdirs() }
        val files = LinkedHashMap<String, File>()
        var skipped = 0
        var total = 0L
        var count = 0
        val buf = ByteArray(64 * 1024)
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val e: ZipEntry = zip.nextEntry ?: break
                if (++count > MAX_ENTRIES) throw Invalid("This backup has too many files.")
                val kind = if (e.isDirectory) null else classify(e.name)
                if (kind == null) { skipped++; zip.closeEntry(); continue }
                val out = File(root, e.name).canonicalFile
                if (!out.path.startsWith(root.path + File.separator)) throw Invalid("This backup contains an unsafe path.")
                out.parentFile?.mkdirs()
                var size = 0L
                out.outputStream().use { o: OutputStream ->
                    while (true) {
                        val n = zip.read(buf)
                        if (n < 0) break
                        size += n; total += n
                        if (size > kind.cap) throw Invalid("A file in this backup is larger than expected (${e.name}).")
                        if (total > MAX_TOTAL) throw Invalid("This backup is too large to restore.")
                        o.write(buf, 0, n)
                    }
                }
                files[e.name] = out
                zip.closeEntry()
            }
        }
        val manifestFile = files[MANIFEST] ?: throw Invalid("That file isn't an Orbit Den backup.")
        val manifest = parseManifest(manifestFile.readText()) ?: throw Invalid("That backup's description is damaged.")
        if (manifest.app != APP_ID) throw Invalid("That backup is from a different app.")
        if (manifest.format > FORMAT) throw Invalid("That backup was made by a newer Orbit Den. Update the app first.")
        return Extracted(manifest, files - MANIFEST, skipped, total)
    }
}
