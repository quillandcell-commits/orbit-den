package com.quillandcell.orbitden.domain

import java.io.ByteArrayOutputStream

/**
 * The console's backup memory (in-game saves), pure JVM and unit-tested.
 *
 * Two file layouts exist and both are read:
 *  - "interleaved": every data byte follows a 0xFF, as the console's bus sees it. Used by the
 *    core for its 8 MB memory, by Yaba Sanshiro and by RetroArch's yabasanshiro core.
 *  - "packed": data bytes only (Mednafen .bkr / Beetle, 32 KB).
 *
 * The memory is a list of 64-byte blocks; the first two hold "BackUpRam Format". A save starts
 * with 80 00 00 00, name (11), language (1), comment (10), date (4), size (4), then the list of
 * its further blocks (2 bytes each, ended by 00 00), then its data. Further blocks start with
 * 4 zero bytes; the block list and the data simply run on across them.
 */
class BackupMemory private constructor(private val d: ByteArray, private val interleaved: Boolean) {

    data class Save(val block: Int, val name: String, val comment: String, val language: Int, val date: Long,
                    val size: Int, val blocks: List<Int>)

    /** One save on its own, so it can be copied to another memory. */
    class Item(val name: ByteArray, val language: Byte, val comment: ByteArray, val date: ByteArray, val data: ByteArray)

    private val blockCount get() = d.size / BLOCK
    private fun u16(o: Int) = ((d[o].toInt() and 0xFF) shl 8) or (d[o + 1].toInt() and 0xFF)
    private fun u32(o: Int) = (u16(o).toLong() shl 16) or u16(o + 2).toLong()

    fun saves(): List<Save> {
        val out = ArrayList<Save>()
        for (b in FIRST until blockCount) {
            val o = b * BLOCK
            if (d[o] != 0x80.toByte() || d[o + 1].toInt() != 0 || d[o + 2].toInt() != 0 || d[o + 3].toInt() != 0) continue
            val size = u32(o + 0x1E)
            if (size <= 0 || size > d.size) continue
            val blocks = chain(b) ?: continue
            out += Save(b, text(o + 4, 11), text(o + 0x10, 10), d[o + 0xF].toInt(), u32(o + 0x1A), size.toInt(), blocks)
        }
        return out
    }

    /** All blocks of the save starting at [first] in order, or null if the list is damaged. */
    private fun chain(first: Int): List<Int>? {
        val blocks = arrayListOf(first)
        var at = 0
        var pos = 0x22
        while (true) {
            if (pos >= BLOCK) { at++; pos = 4; if (at >= blocks.size) return null }
            val n = u16(blocks[at] * BLOCK + pos)
            pos += 2
            if (n == 0) return blocks
            if (n < FIRST || n >= blockCount || blocks.size > blockCount) return null
            blocks += n
        }
    }

    fun item(s: Save): Item {
        val o = s.block * BLOCK
        val data = ByteArrayOutputStream()
        var at = 0
        var pos = 0x22 + s.blocks.size * 2          // further blocks (size - 1) + the 00 00 that ends the list
        while (pos >= BLOCK) { at++; pos = pos - BLOCK + 4 }
        while (data.size() < s.size && at < s.blocks.size) {
            val n = minOf(BLOCK - pos, s.size - data.size())
            data.write(d, s.blocks[at] * BLOCK + pos, n)
            at++; pos = 4
        }
        return Item(d.copyOfRange(o + 4, o + 15), d[o + 15], d.copyOfRange(o + 0x10, o + 0x1A),
            d.copyOfRange(o + 0x1A, o + 0x1E), data.toByteArray())
    }

    fun delete(s: Save) { s.blocks.forEach { d.fill(0, it * BLOCK, it * BLOCK + BLOCK) } }

    /** Adds [i] (replacing a save of the same name). False if there isn't enough room. */
    fun put(i: Item): Boolean {
        val old = saves().firstOrNull { it.name == latin(i.name) }
        // blocks needed: header, list (2 bytes per further block + end mark) and data share 64/60-byte blocks
        var n = 1
        while (0x1E + (n - 1) * 60 < n * 2 + i.data.size) n++
        val used = BooleanArray(blockCount).also { u -> saves().forEach { s -> if (s.block != old?.block) s.blocks.forEach { u[it] = true } } }
        val free = (FIRST until blockCount).asSequence().filter { !used[it] }.take(n).toList()
        if (free.size < n) return false      // nothing touched: the old save of that name is still there
        old?.let(::delete)
        val stream = ByteArrayOutputStream()
        for (b in free.drop(1)) { stream.write(b shr 8); stream.write(b) }
        stream.write(0); stream.write(0)
        stream.write(i.data)
        val bytes = stream.toByteArray()
        var p = 0
        free.forEachIndexed { k, b ->
            val o = b * BLOCK
            d.fill(0, o, o + BLOCK)
            var pos = 4
            if (k == 0) {
                d[o] = 0x80.toByte()
                i.name.copyInto(d, o + 4); d[o + 15] = i.language
                i.comment.copyInto(d, o + 0x10); i.date.copyInto(d, o + 0x1A)
                for (s in 0..3) d[o + 0x1E + s] = (i.data.size ushr (24 - 8 * s)).toByte()
                pos = 0x22
            }
            val c = minOf(BLOCK - pos, bytes.size - p)
            if (c > 0) { bytes.copyInto(d, o + pos, p, p + c); p += c }
        }
        return true
    }

    fun toBytes(asInterleaved: Boolean = interleaved): ByteArray {
        if (!asInterleaved) return d.copyOf()
        return ByteArray(d.size * 2).also { o -> for (i in d.indices) { o[i * 2] = 0xFF.toByte(); o[i * 2 + 1] = d[i] } }
    }

    private fun text(o: Int, n: Int) = latin(d.copyOfRange(o, o + n))

    companion object {
        const val BLOCK = 64
        private const val FIRST = 2
        const val CORE_FILE_SIZE = 8 * 1024 * 1024          // interleaved
        private val MARK = "BackUpRam Format".toByteArray(Charsets.US_ASCII)

        private fun latin(b: ByteArray): String =
            String(b, runCatching { charset("Shift_JIS") }.getOrDefault(Charsets.ISO_8859_1)).trimEnd('\u0000', ' ')

        /** An empty memory with the size the core uses. */
        fun blank(packedSize: Int = CORE_FILE_SIZE / 2): BackupMemory {
            val d = ByteArray(packedSize)
            for (i in 0 until BLOCK) d[i] = MARK[i % MARK.size]
            return BackupMemory(d, true)
        }

        /** Null if [file] isn't a backup memory. */
        fun parse(file: ByteArray): BackupMemory? {
            if (file.size < 32 * 1024 || file.size > CORE_FILE_SIZE * 2) return null
            if ((0 until 16).all { file[it] == MARK[it] }) return BackupMemory(file.copyOf(file.size / BLOCK * BLOCK), false)
            if ((0 until 16).all { file[it * 2 + 1] == MARK[it] }) {
                val n = file.size / 2 / BLOCK * BLOCK
                return BackupMemory(ByteArray(n) { file[it * 2 + 1] }, true)
            }
            return null
        }
    }
}
