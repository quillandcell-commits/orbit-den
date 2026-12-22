package com.quillandcell.orbitden.core

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Games started by another app: ES-DE, Daijisho, Beacon and similar frontends on handhelds.
 * They call MainActivity directly with ACTION_VIEW and the game file as the intent data
 * (a content:// URI they grant us, or a plain file path).
 */
object ExternalLaunch {
    const val EXTERNAL_STORAGE_DOCS = "com.android.externalstorage.documents"

    /** Set by MainActivity, consumed by AppRoot. */
    val pending = MutableStateFlow<Uri?>(null)

    fun fromIntent(i: Intent?): Uri? {
        if (i == null) return null
        i.data?.let { if (it.scheme == "content" || it.scheme == "file") return it }
        // Some frontends pass a path in an extra instead of the data field.
        for (k in listOf("ROM", "rom", "bootPath", "path", "file")) {
            val s = i.getStringExtra(k)?.trim().orEmpty()
            if (s.isNotEmpty()) return if (s.startsWith("/")) Uri.fromFile(java.io.File(s)) else Uri.parse(s)
        }
        return null
    }

    /**
     * (authority, document id) identifying a file however it was handed to us, so it can be
     * compared with the document URIs saved in the library. File paths on shared storage map to
     * the system storage provider's ids ("primary:Games/x.chd", "ABCD-1234:x.chd").
     */
    fun docKey(uri: Uri): Pair<String, String>? = when (uri.scheme) {
        "content" -> runCatching { (uri.authority ?: "") to DocumentsContract.getDocumentId(uri) }.getOrNull()
        "file" -> uri.path?.let(::pathToDocId)?.let { EXTERNAL_STORAGE_DOCS to it }
        else -> null
    }

    fun pathToDocId(path: String): String? {
        val p = path.replace(Regex("/+"), "/")
        Regex("""^/(?:storage/emulated/\d+|sdcard|storage/self/primary)/(.*)$""").matchEntire(p)?.let { return "primary:${it.groupValues[1]}" }
        Regex("""^/storage/([0-9A-Fa-f]{4}-[0-9A-Fa-f]{4})/(.*)$""").matchEntire(p)?.let { return "${it.groupValues[1]}:${it.groupValues[2]}" }
        return null
    }

    /** Where to open the folder picker so the player can add the game's folder in one tap. */
    fun parentFolderUri(uri: Uri): Uri? {
        val (authority, id) = docKey(uri) ?: return null
        if (authority != EXTERNAL_STORAGE_DOCS) return null
        val parent = if ('/' in id) id.substringBeforeLast('/') else id.substringBefore(':') + ":"
        return DocumentsContract.buildDocumentUri(authority, parent)
    }
}
