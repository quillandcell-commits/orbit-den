package com.quillandcell.orbitden.ui.home

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quillandcell.orbitden.OrbitDenApp
import com.quillandcell.orbitden.data.SaveStateRepository
import com.quillandcell.orbitden.data.db.GameWithDiscs
import com.quillandcell.orbitden.data.db.SaveStateEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val loaded: Boolean = false,
    val gameCount: Int = 0,
    val hasFolders: Boolean = false,
    val recent: List<GameWithDiscs> = emptyList(),
    /** The "where you left off" save of the most recently played game, if there is one. */
    val resumeState: SaveStateEntity? = null,
    val scanning: Boolean = false,
    val busy: Boolean = false,
    val message: String? = null,
) {
    val lastPlayed get() = recent.firstOrNull()
}

class HomeViewModel(private val app: OrbitDenApp) : ViewModel() {
    private val busy = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val resume = app.library.recent
        .map { it.firstOrNull()?.game?.id }
        .distinctUntilChanged()
        .flatMapLatest { id ->
            if (id == null) flowOf(null)
            else app.saveStates.observe(id).map { list -> list.firstOrNull { it.slot == SaveStateRepository.AUTO_SLOT } }
        }

    private val library = combine(app.library.games, app.library.folders, app.library.recent, app.library.scanning) { g, f, r, sc ->
        HomeUiState(loaded = true, gameCount = g.size, hasFolders = f.isNotEmpty(), recent = r, scanning = sc)
    }

    val state: StateFlow<HomeUiState> = combine(library, resume, busy, message) { s, auto, b, m ->
        s.copy(resumeState = auto, busy = b, message = m)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    fun onFolderPicked(uri: Uri) = work {
        runCatching { app.library.addFolder(uri) }.fold(
            { "Found ${it.games} game${if (it.games == 1) "" else "s"}." },
            { "Couldn't add that folder: ${it.message}" },
        )
    }

    fun backupName() = app.backups.backupName()

    /** One-off backup to a file the player picks (when automatic backup isn't set up). */
    fun backupTo(dest: Uri) = work {
        app.backups.backup(dest).fold(
            { s -> "Backed up your in-game saves, settings and ${s.states} save state${if (s.states == 1) "" else "s"}." },
            { it.message ?: "Backup failed" },
        )
    }

    /** Backup to the automatic-backup location (folder or Drive file). */
    fun backupNow() = work {
        app.autoBackup.run().fold(
            { "Backed up to ${app.autoBackup.targetName() ?: "your backup location"}." },
            { it.message ?: "Backup failed" },
        )
    }

    fun say(m: String) { message.value = m }
    fun messageShown() { message.value = null }

    private fun work(block: suspend () -> String) = viewModelScope.launch {
        busy.value = true
        try { message.value = block() } finally { busy.value = false }
    }
}
