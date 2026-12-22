package com.quillandcell.orbitden.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Automatic backups without going online itself: Orbit Den writes the same .zip as
 * Settings > Back up into a place the player picked once, and Android's storage framework does
 * the rest (a Google Drive file is uploaded by the Drive app, a OneDrive/Dropbox folder by theirs).
 *
 *  - Folder target: a new dated .zip each time, keeping the newest [AutoBackupConfig.keep].
 *  - File target: one file replaced each time (Google Drive offers files but not folders here).
 *
 * Runs after a play session ends (AFTER_PLAY), or at most once a day when a session ends or
 * the app starts (DAILY). Never while another backup is running.
 */
class AutoBackup(context: Context, private val backups: BackupManager, private val scope: CoroutineScope) {
    enum class Mode { OFF, AFTER_PLAY, DAILY }

    data class Config(
        val mode: Mode = Mode.OFF,
        val folder: Uri? = null,
        val file: Uri? = null,
        val keep: Int = 5,
        val lastAt: Long = 0,
        val lastError: String? = null,
        val running: Boolean = false,
    ) {
        val hasTarget get() = folder != null || file != null
    }

    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private val prefs = app.getSharedPreferences("autobackup", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<Config> = _state.asStateFlow()
    private val lock = Mutex()

    fun setMode(m: Mode) = save(_state.value.copy(mode = m))

    /** A folder from OpenDocumentTree. Keeps read+write access across reboots. */
    fun setFolder(tree: Uri) {
        persist(tree)
        release(_state.value.file); if (_state.value.folder != tree) release(_state.value.folder)
        save(_state.value.copy(folder = tree, file = null, lastError = null))
    }

    /** A single file from CreateDocument (works with Google Drive). */
    fun setFile(doc: Uri) {
        persist(doc)
        release(_state.value.folder); if (_state.value.file != doc) release(_state.value.file)
        save(_state.value.copy(file = doc, folder = null, lastError = null))
    }

    fun clearTarget() {
        release(_state.value.folder); release(_state.value.file)
        save(_state.value.copy(folder = null, file = null, mode = Mode.OFF))
    }

    /** Called when a game is closed (after its auto-save has been written). */
    fun onSessionEnded() {
        val c = _state.value
        if (c.mode == Mode.AFTER_PLAY || (c.mode == Mode.DAILY && dailyDue(c))) scope.launch { delay(1500); run() }
    }

    fun onAppStart() {
        val c = _state.value
        if (c.mode == Mode.DAILY && dailyDue(c)) scope.launch { delay(5000); run() }
    }

    private fun dailyDue(c: Config) = System.currentTimeMillis() - c.lastAt > 20L * 60 * 60 * 1000

    /** Back up now to the chosen place. Result message for the UI. */
    suspend fun run(): Result<BackupManager.Summary> = lock.withLock {
        val c = _state.value
        if (!c.hasTarget) return@withLock Result.failure(IllegalStateException("Choose where to save automatic backups first."))
        _state.value = c.copy(running = true)
        val r = withContext(Dispatchers.IO) {
            runCatching {
                c.folder?.let { tree -> backupToFolder(tree, c.keep) } ?: backups.backup(c.file!!).getOrThrow()
            }
        }
        save(_state.value.copy(running = false, lastAt = if (r.isSuccess) System.currentTimeMillis() else _state.value.lastAt,
            lastError = r.exceptionOrNull()?.let { friendly(it) }))
        r
    }

    private suspend fun backupToFolder(tree: Uri, keep: Int): BackupManager.Summary {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HHmmss", java.util.Locale.US).format(java.util.Date())
        val doc = DocumentsContract.createDocument(resolver, parent, "application/zip", "$PREFIX$stamp.zip")
            ?: error("Couldn't create a file in the backup folder.")
        val result = backups.backup(doc)
        if (result.isFailure) runCatching { DocumentsContract.deleteDocument(resolver, doc) }
        val summary = result.getOrThrow()
        prune(tree, keep)
        return summary
    }

    /** Deletes our oldest dated backups beyond [keep]. Only touches files named by us. */
    private fun prune(tree: Uri, keep: Int) {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val ours = ArrayList<Pair<String, String>>()   // name, docId
        resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_DOCUMENT_ID),
            null, null, null)?.use { cur ->
            while (cur.moveToNext()) {
                val name = cur.getString(0) ?: continue
                if (name.startsWith(PREFIX) && name.endsWith(".zip")) ours += name to cur.getString(1)
            }
        }
        ours.sortedByDescending { it.first }.drop(keep.coerceAtLeast(1)).forEach { (_, id) ->
            runCatching { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, id)) }
        }
    }

    /** Display name of the chosen folder / file, for Settings. */
    fun targetName(c: Config = _state.value): String? {
        val uri = c.file ?: c.folder?.let { DocumentsContract.buildDocumentUriUsingTree(it, DocumentsContract.getTreeDocumentId(it)) }
            ?: return null
        return runCatching {
            resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { cur ->
                if (cur.moveToFirst()) cur.getString(0) else null
            }
        }.getOrNull()
    }

    private fun friendly(e: Throwable): String = when (e) {
        is SecurityException -> "Orbit Den lost access to the backup location. Choose it again."
        else -> e.message ?: "Backup failed"
    }

    private fun persist(uri: Uri) = runCatching {
        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }

    private fun release(uri: Uri?) {
        if (uri == null) return
        runCatching {
            resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
    }

    private fun load() = Config(
        mode = Mode.entries.firstOrNull { it.name == prefs.getString("mode", null) } ?: Mode.OFF,
        folder = prefs.getString("folder", null)?.let(Uri::parse),
        file = prefs.getString("file", null)?.let(Uri::parse),
        keep = prefs.getInt("keep", 5),
        lastAt = prefs.getLong("last_at", 0),
        lastError = prefs.getString("last_error", null),
    )

    private fun save(c: Config) {
        _state.value = c
        prefs.edit().putString("mode", c.mode.name).putString("folder", c.folder?.toString())
            .putString("file", c.file?.toString()).putInt("keep", c.keep).putLong("last_at", c.lastAt)
            .putString("last_error", c.lastError).apply()
    }

    companion object {
        const val PREFIX = "Orbit Den auto-backup "
    }
}
