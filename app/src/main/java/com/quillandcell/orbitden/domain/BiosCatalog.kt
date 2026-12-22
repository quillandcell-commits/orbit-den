package com.quillandcell.orbitden.domain

import java.io.InputStream
import java.security.MessageDigest

/**
 * Known-good console BIOS dumps, identified by MD5. The app NEVER ships BIOS files:
 * the user imports their own; we only verify the hash and copy it into the
 * core's system directory. Without one, the core's built-in HLE BIOS is used.
 */
object BiosCatalog {
    enum class Region { NTSC_U, PAL, NTSC_J, ANY }

    data class KnownBios(val fileName: String, val model: String, val region: Region, val md5: String)

    // Names and hashes from libretro-database's System.dat.
    val known: List<KnownBios> = listOf(
        KnownBios("mpr-17933.bin", "Americas / Europe", Region.ANY, "3240872c70984b6cbfda1586cab68dbe"),
        KnownBios("sega_100a.bin", "Americas, v1.00", Region.ANY, "f273555d7d91e8a5a6bfd9bcf066331c"),
        KnownBios("sega_101.bin", "Japan, v1.01", Region.ANY, "85ec9ca47d8f6807718151cbcca8b964"),
        KnownBios("sega_100.bin", "Japan, v1.00", Region.ANY, "af5828fdff51384f99b3c4926be27762"),
        KnownBios("mpr-18100.bin", "Japan, later model", Region.ANY, "cb2cebc1b6e573b7c44523d037edcd45"),
        KnownBios("vsaturn.bin", "Japan, V model", Region.ANY, "ac4e4b6522e200c0d23d371a8cecbfd3"),
        KnownBios("hisaturn.bin", "Japan, Hi model", Region.ANY, "3ea3202e2634cb47cb90f3a05c015010"),
    )
    /** The one name the core looks for: a new import replaces the previous BIOS. */
    const val CORE_FILE = "saturn_bios.bin"

    const val BIOS_SIZE = 512 * 1024L

    sealed interface Result {
        data class Recognized(val bios: KnownBios) : Result
        data class UnknownDump(val md5: String) : Result      // right size, unknown hash: allowed, with a note
        data class WrongSize(val size: Long) : Result         // not a console BIOS
    }

    fun md5(input: InputStream): String {
        val digest = MessageDigest.getInstance("MD5")
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            digest.update(buf, 0, n)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun identify(size: Long, md5: String): Result {
        if (size != BIOS_SIZE) return Result.WrongSize(size)
        val hit = known.firstOrNull { it.md5.equals(md5, ignoreCase = true) }
        return if (hit != null) Result.Recognized(hit) else Result.UnknownDump(md5.lowercase())
    }
}
