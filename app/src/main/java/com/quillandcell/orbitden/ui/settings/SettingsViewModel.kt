package com.quillandcell.orbitden.ui.settings

import com.quillandcell.orbitden.data.BackupManager
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quillandcell.orbitden.data.BiosManager
import com.quillandcell.orbitden.data.LibraryRepository
import com.quillandcell.orbitden.domain.LaunchPlan
import kotlinx.coroutines.flow.first
import com.quillandcell.orbitden.data.db.BiosEntity
import com.quillandcell.orbitden.data.db.LibraryFolderEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val folders: List<LibraryFolderEntity> = emptyList(),
    val bios: List<BiosEntity> = emptyList(),
    val busy: Boolean = false,
    val message: String? = null,
)

class SettingsViewModel(
    private val library: LibraryRepository,
    private val biosManager: BiosManager,
    private val backups: BackupManager,
) : ViewModel() {
    private val busy = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)

    val state: StateFlow<SettingsUiState> =
        combine(library.folders, biosManager.imported, busy, message, library.scanning) { f, b, bz, m, scanning ->
            SettingsUiState(f, b, bz || scanning, m)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    fun addFolder(uri: Uri) = viewModelScope.launch {
        val r = runCatching { library.addFolder(uri) }
        message.value = r.fold({ "Folder added: ${it.games} games found." }, { "Couldn't add folder: ${it.message}" })
    }

    fun removeFolder(f: LibraryFolderEntity) = viewModelScope.launch {
        library.removeFolder(f)
        message.value = "Removed \"${f.displayName}\" (your files and saves were not touched)."
    }

    fun rescan() = viewModelScope.launch {
        val r = library.rescanAll()
        message.value = buildString {
            append("Library updated: ${r.games} game${if (r.games == 1) "" else "s"}.")
            if (r.failedFolders.isNotEmpty()) append(" Couldn't read: ${r.failedFolders.joinToString()} — remove it and add it again to restore access.")
        }
    }

    fun importBios(uri: Uri) = viewModelScope.launch {
        busy.value = true
        message.value = when (val r = biosManager.import(uri)) {
            is BiosManager.ImportResult.Imported -> "Imported BIOS: ${r.bios.model}. New game sessions will use it."
            is BiosManager.ImportResult.Rejected -> r.reason
        }
        busy.value = false
    }

    /** The 2 MB dump of a ROM cartridge, copied to where the core looks for it. */
    suspend fun importRomCart(uri: Uri, dest: java.io.File, resolver: android.content.ContentResolver) {
        message.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val tmp = java.io.File(dest.path + ".tmp")
                val size = 2 * 1024 * 1024
                val ok = resolver.openInputStream(uri)?.use { i ->
                    val b = ByteArray(size + 1)
                    var n = 0
                    while (n < b.size) { val r = i.read(b, n, b.size - n); if (r < 0) break; n += r }
                    if (n == size) tmp.writeBytes(b.copyOf(size))
                    n == size
                } ?: false
                require(ok) { "That isn't a ROM cartridge dump (it is exactly 2 MB)." }
                if (!tmp.renameTo(dest)) { tmp.copyTo(dest, overwrite = true); tmp.delete() }
                "ROM cartridge imported."
            }.getOrElse { it.message ?: "Import failed" }
        }
    }

    fun deleteBios(b: BiosEntity) = viewModelScope.launch {
        biosManager.delete(b)
        message.value = "Removed ${b.model ?: b.fileName}."
    }

    fun backupName() = backups.backupName()

    fun backupAll(dest: Uri) = viewModelScope.launch {
        busy.value = true
        message.value = backups.backup(dest).fold(
            { s -> "Backed up your in-game saves, settings and ${plural(s.states, "save state")}." },
            { it.message ?: "Backup failed" },
        )
        busy.value = false
    }

    fun restoreAll(src: Uri) = viewModelScope.launch {
        busy.value = true
        message.value = backups.restore(src).fold(
            { s ->
                buildString {
                    append("Restored your in-game saves, settings and ${plural(s.states, "save state")}.")
                    if (s.cheats > 0) append(" Added ${plural(s.cheats, "cheat")}.")
                    if (s.waitingForGames > 0) append(" ${plural(s.waitingForGames, "game")} not in your library yet — " +
                        "their states appear when you add those games.")
                    if (s.skipped > 0) append(" Skipped ${plural(s.skipped, "unrecognised file")}.")
                }
            },
            { it.message ?: "Restore failed" },
        )
        busy.value = false
    }

    private fun plural(n: Int, word: String) = "$n $word" + if (n == 1) "" else "s"

    fun messageShown() { message.value = null }
}
