package com.quillandcell.orbitden.domain

import java.text.Normalizer

/** What a disc says about itself in its first sector. */
data class DiscHeader(val code: String, val areas: String, val title: String) {
    companion object {
        private val MAGIC = "SEGA SEGASATURN".toByteArray(Charsets.US_ASCII)

        /** Finds the header in the first bytes of an image: plain (.iso) or raw sectors (.bin, .img, .mdf). */
        fun parse(b: ByteArray): DiscHeader? {
            for (at in intArrayOf(0, 16, 24)) {
                if (b.size < at + 0xD0 || MAGIC.indices.any { b[at + it] != MAGIC[it] }) continue
                fun text(from: Int, n: Int) = String(b, at + from, n, Charsets.ISO_8859_1).trim(' ', '\u0000')
                return DiscHeader(CoverIndex.code(text(0x20, 10)), text(0x40, 10), text(0x60, 112))
            }
            return null
        }
    }
}

/**
 * Finds a game's picture in the libretro-thumbnails collection (pure, unit-tested). The list comes with
 * the app (assets/cover_index.tsv: names, product codes and checksums, no images), so finding a match
 * needs no network at all. Order: product code on the disc, checksum of the first track, file name.
 * No match is better than a wrong one, so names must agree completely apart from tags and punctuation.
 */
class CoverIndex(lines: Sequence<String>) {
    private class Pic(val file: String, val tags: List<String>)

    private val pics = ArrayList<Pic>()
    private val byCode = HashMap<String, MutableList<Pic>>()
    private val byName = HashMap<String, MutableList<Pic>>()
    private val bySum = HashMap<String, Pic>()
    private val sizes = HashSet<Long>()

    init {
        for (line in lines) {
            val f = line.split('\t')
            if (f.size < 4 || f[0].isEmpty()) continue
            val p = Pic(f[0], tags(f[0])); pics += p
            f[1].split(',').filter { it.isNotEmpty() }.forEach { byCode.getOrPut(it) { ArrayList(2) } += p }
            (f[2].split('|') + f[0]).filter { it.isNotEmpty() }.map(::nameKey).distinct()
                .forEach { byName.getOrPut(it) { ArrayList(2) } += p }
            f[3].split(',').filter { ':' in it }.forEach { bySum[it] = p; it.substringBefore(':').toLongOrNull()?.let(sizes::add) }
        }
    }

    val size get() = pics.size

    /** True if a first track of this size is on the list, i.e. working out its checksum could identify it. */
    fun knowsTrackSize(bytes: Long) = bytes in sizes

    /** @param names the game's title and file names. @return the picture's name in the collection, or null. */
    fun find(header: DiscHeader?, names: List<String>): String? {
        val wanted = names.flatMap(::tags).toSet()
        header?.let { h ->
            // Hobby games sometimes carry another game's product code: some word of the name must agree too.
            val words = (names + h.title).flatMap(::words).toSet()
            byCode[h.code]?.filter { p -> words(p.file).any { it in words } }?.let { best(it, wanted, h.areas) }?.let { return it }
        }
        for (k in names.map(::nameKey).filter { it.isNotEmpty() }.distinct())
            byName[k]?.let { best(it, wanted, header?.areas.orEmpty()) }?.let { return it }
        return null
    }

    fun findBySum(trackBytes: Long, crc: Long): String? = bySum["$trackBytes:%08X".format(crc)]?.file

    private fun best(all: List<Pic>, wanted: Set<String>, areas: String): String? {
        val regions = wanted.filter { it in REGIONS }.toSet().ifEmpty {
            buildSet { if ('U' in areas) add("usa"); if ('E' in areas) add("europe"); if ('J' in areas) add("japan") }
        }
        return all.minWithOrNull(compareBy(
            { p -> if (p.tags.any { it in regions } || "world" in p.tags) 0 else 1 },
            { p -> p.tags.count { it in ODD && it !in wanted } + wanted.count { it in ODD && it !in p.tags } },
            { p -> p.tags.indexOfFirst { it.startsWith("disc ") && !it.startsWith("disc 1") }.let { if (it >= 0) 1 else 0 } },
            { p -> ORDER.indexOfFirst { it in p.tags }.let { if (it < 0) 9 else it } },
            { p -> p.tags.count { it !in wanted } },
            { p -> p.file },
        ))?.file
    }

    companion object {
        private val ORDER = listOf("usa", "world", "europe", "japan")
        private val REGIONS = setOf("usa", "europe", "japan", "world", "korea", "brazil", "france", "germany", "spain", "italy")
        private val ODD = setOf("demo", "proto", "beta", "sample", "taikenban", "omake cd")
        private val SHORT = mapOf("u" to "usa", "us" to "usa", "ntsc-u" to "usa", "e" to "europe", "eu" to "europe", "pal" to "europe",
            "j" to "japan", "jp" to "japan", "jpn" to "japan", "ntsc-j" to "japan", "w" to "world")
        private val TAG = Regex("""\(([^)]*)\)|\[([^\]]*)]""")
        private val EXT = Regex("""\.(chd|cue|iso|bin|img|mdf|ccd|mds|m3u|zip|7z)$""", RegexOption.IGNORE_CASE)
        private val ROMAN = mapOf("ii" to "2", "iii" to "3", "iv" to "4", "vi" to "6", "vii" to "7", "viii" to "8", "ix" to "9")

        /** Product codes with only letters and digits, and without the "MK" some of the lists leave out. */
        fun code(raw: String) = raw.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }.removePrefix("MK")

        private fun tags(name: String): List<String> = TAG.findAll(name.substringAfterLast('/')).flatMap { m ->
            (m.groupValues[1] + m.groupValues[2]).lowercase().split(',').map { it.trim() }.map { SHORT[it] ?: it }
        }.toList()

        private fun plain(name: String): String {
            val base = TAG.replace(name.substringAfterLast('/').replace(EXT, "").let { DiscGrouping.parseDiscNumber(it).first }, " ").trim()
            // "Game, The - Subtitle" and "The Game - Subtitle" are the same name
            return Normalizer.normalize(base.lowercase(), Normalizer.Form.NFD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
                .replace("'", "").replace("’", "").replace("&", " and ")
        }

        private val SPLIT = Regex("[^a-z0-9]+")
        private fun parts(name: String) = plain(name).split(SPLIT).filter { it.isNotEmpty() && it != "the" && it != "and" }

        fun nameKey(name: String) = parts(name).joinToString("") { ROMAN[it] ?: it }
        private fun words(name: String) = parts(name).filter { it.length >= 3 || it.all(Char::isDigit) || parts(name).size == 1 }

        /** Tile text: the title without "(USA)", "[!]" and the like. */
        fun displayTitle(title: String) = TAG.replace(title, " ").replace(Regex("""\s{2,}"""), " ").trim().ifEmpty { title }
    }
}
