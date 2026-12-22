package com.quillandcell.orbitden.data

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.quillandcell.orbitden.core.NativeBridge
import com.quillandcell.orbitden.core.SafVfs
import com.quillandcell.orbitden.data.db.DiscEntity
import com.quillandcell.orbitden.domain.CueParser
import com.quillandcell.orbitden.domain.DiscHeader
import com.quillandcell.orbitden.domain.GameFormat
import com.quillandcell.orbitden.domain.VirtualPaths
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.io.FileInputStream
import java.io.InputStream
import java.util.zip.CRC32
import java.util.zip.ZipInputStream

/** Reads a disc's product code and title (its first sector) from any supported file, on the phone. */
class DiscIdentity(private val context: Context) {

    fun header(folderId: Long, disc: DiscEntity): DiscHeader? = runCatching {
        val path = VirtualPaths.build(folderId, disc.relativePath.ifEmpty { disc.fileName })
        when (GameFormat.of(disc.fileName)) {
            GameFormat.CHD -> {
                NativeBridge.load()
                NativeBridge.nativeChdHeader(NativeBridge.CORE_LIB, path)?.let(DiscHeader::parse)
            }
            GameFormat.ZIP -> context.contentResolver.openInputStream(Uri.parse(disc.documentUri))?.use { raw ->
                val zip = ZipInputStream(raw.buffered())
                archive({ zip.nextEntry?.let { it.name to it.size } }, zip::read)
            }
            GameFormat.SEVEN_ZIP -> context.contentResolver.openFileDescriptor(Uri.parse(disc.documentUri), "r")?.use { fd ->
                val ch = FileInputStream(fd.fileDescriptor).channel
                SevenZFile.builder().setSeekableByteChannel(ch).setMaxMemoryLimitKb(ZipCache.MAX_7Z_MEMORY_KB).get().use { z ->
                    archive({ z.nextEntry?.let { it.name to it.size } }, z::read)
                }
            }
            else -> firstTrack(path)?.let { p -> open(p)?.use { DiscHeader.parse(it.head()) } }
        }
    }.getOrNull()

    /** Size and checksum of a raw first track, if [worthIt] says its size is on the list. Reads the whole track. */
    fun trackSum(folderId: Long, disc: DiscEntity, worthIt: (Long) -> Boolean, cancelled: () -> Boolean): Pair<Long, Long>? = runCatching {
        val fmt = GameFormat.of(disc.fileName)
        if (fmt != GameFormat.CUE && fmt != GameFormat.BIN) return@runCatching null
        val path = firstTrack(VirtualPaths.build(folderId, disc.relativePath.ifEmpty { disc.fileName })) ?: return@runCatching null
        val size = SafVfs.stat(path)?.get(0) ?: return@runCatching null
        if (!worthIt(size)) return@runCatching null
        val crc = CRC32()
        open(path)?.use { s ->
            val b = ByteArray(1 shl 18)
            while (true) { if (cancelled()) return@runCatching null; val n = s.read(b); if (n < 0) break; crc.update(b, 0, n) }
        } ?: return@runCatching null
        size to crc.value
    }.getOrNull()

    /** The image that holds the data track: the file itself, or the one its .cue / .ccd / .mds describes. */
    private fun firstTrack(path: String): String? {
        val dir = path.substringBeforeLast('/') + "/"
        val stem = path.substringBeforeLast('.')
        return when (GameFormat.of(path)) {
            GameFormat.CUE -> open(path)?.use { CueParser.referencedFiles(String(it.head(64 * 1024), Charsets.UTF_8)).firstOrNull() }
                ?.let { dir + it.replace('\\', '/').substringAfterLast('/') }
            GameFormat.CCD -> "$stem.img"
            GameFormat.MDS -> "$stem.mdf"
            else -> path
        }
    }

    private fun open(path: String): InputStream? {
        val fd = SafVfs.openFd(path, false)
        return if (fd < 0) null else ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.adoptFd(fd))
    }

    /** Looks at the first files of an archive only: unpacking hundreds of megabytes for a cover isn't worth it. */
    private fun archive(next: () -> Pair<String, Long>?, read: (ByteArray, Int, Int) -> Int): DiscHeader? {
        repeat(8) {
            val (name, size) = next() ?: return null
            if (GameFormat.of(name) in listOf(GameFormat.BIN, GameFormat.ISO, GameFormat.IMG, GameFormat.MDF)) {
                val b = ByteArray(512)
                var n = 0
                while (n < b.size) { val r = read(b, n, b.size - n); if (r < 0) break; n += r }
                return DiscHeader.parse(b)
            }
            if (size > (4L shl 20)) return null
        }
        return null
    }

    private fun InputStream.head(max: Int = 512): ByteArray {
        val b = ByteArray(max)
        var n = 0
        while (n < b.size) { val r = read(b, n, b.size - n); if (r < 0) break; n += r }
        return b.copyOf(n)
    }
}
