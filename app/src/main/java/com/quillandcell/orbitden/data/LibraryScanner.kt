package com.quillandcell.orbitden.data

import com.quillandcell.orbitden.domain.CoverMatcher
import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.quillandcell.orbitden.domain.DiscFile
import com.quillandcell.orbitden.domain.DiscGrouping
import com.quillandcell.orbitden.domain.GameFormat
import com.quillandcell.orbitden.domain.LibraryGame

/**
 * Walks a SAF document tree (no storage permissions needed) and groups what it finds.
 * Uses DocumentsContract queries directly: much faster than DocumentFile on big folders.
 */
class LibraryScanner(private val resolver: ContentResolver) {

    companion object {
        const val MAX_DEPTH = 6
        private const val MAX_TEXT_BYTES = 256 * 1024   // .cue / .m3u are tiny
        private const val MAX_IMAGES = 20_000
    }

    /** Games plus any image files (possible covers) found in the same walk. */
    data class Result(val games: List<LibraryGame>, val images: List<CoverMatcher.Image>)

    fun scan(treeUri: Uri): Result {
        val files = mutableListOf<DiscFile>()
        val images = mutableListOf<CoverMatcher.Image>()
        walk(treeUri, DocumentsContract.getTreeDocumentId(treeUri), "", 0, files, images)
        return Result(DiscGrouping.group(files) { readText(it) }, images)
    }

    /** Images only (the separate covers folder, e.g. ES-DE's downloaded_media/saturn/covers). */
    fun scanImages(treeUri: Uri): List<CoverMatcher.Image> {
        val images = mutableListOf<CoverMatcher.Image>()
        walk(treeUri, DocumentsContract.getTreeDocumentId(treeUri), "", 0, mutableListOf(), images, maxDepth = 3)
        return images
    }

    private fun walk(
        tree: Uri, dirId: String, prefix: String, depth: Int, out: MutableList<DiscFile>,
        images: MutableList<CoverMatcher.Image>, maxDepth: Int = MAX_DEPTH,
    ) {
        if (depth > maxDepth) return
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirId)
        val cols = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
        val subdirs = mutableListOf<Pair<String, String>>()
        resolver.query(children, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                if (Regex("""Orbit Den (auto-)?backup.*\.zip""", RegexOption.IGNORE_CASE).matches(name)) continue   // our own backups aren't games
                if (name.startsWith(".")) continue                       // hidden files / .trashed
                if (c.getString(2) == Document.MIME_TYPE_DIR) {
                    subdirs += id to name
                } else if (GameFormat.of(name) != null) {
                    out += DiscFile(
                        fileName = name,
                        relativePath = prefix + name,
                        sizeBytes = if (c.isNull(3)) 0 else c.getLong(3),
                        lastModified = if (c.isNull(4)) 0 else c.getLong(4),
                        documentUri = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString(),
                    )
                } else if (CoverMatcher.isImage(name) && images.size < MAX_IMAGES) {
                    images += CoverMatcher.Image(prefix + name, DocumentsContract.buildDocumentUriUsingTree(tree, id).toString())
                }
            }
        }
        subdirs.forEach { (id, name) -> walk(tree, id, "$prefix$name/", depth + 1, out, images, maxDepth) }
    }

    private fun readText(f: DiscFile): String? = runCatching {
        resolver.openInputStream(Uri.parse(f.documentUri))?.use { input ->
            val buf = ByteArray(MAX_TEXT_BYTES)
            var n = 0
            while (n < buf.size) { val r = input.read(buf, n, buf.size - n); if (r < 0) break; n += r }
            String(buf, 0, n, Charsets.UTF_8)
        }
    }.getOrNull()
}
