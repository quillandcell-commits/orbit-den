package com.quillandcell.orbitden.ui.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quillandcell.orbitden.data.CoverDownloads
import com.quillandcell.orbitden.data.LibraryRepository
import com.quillandcell.orbitden.data.db.GameWithDiscs
import com.quillandcell.orbitden.domain.LibrarySort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LibraryUiState(
    val loaded: Boolean = false,
    val games: List<GameWithDiscs> = emptyList(),
    val visibleGames: List<GameWithDiscs> = emptyList(),   // searched and sorted
    val recent: List<GameWithDiscs> = emptyList(),
    val selected: GameWithDiscs? = null,   // long-press details sheet
    val hasFolders: Boolean = false,
    val scanning: Boolean = false,
    val query: String = "",
    val grid: Boolean = true,
    val sort: LibrarySort = LibrarySort.TITLE,
    val message: String? = null,
)

class LibraryViewModel(private val repo: LibraryRepository, private val covers: CoverDownloads) : ViewModel() {
    private val query = MutableStateFlow("")
    private val message = MutableStateFlow<String?>(null)
    private val selectedId = MutableStateFlow<Long?>(null)

    private val lists = combine(repo.games, query, repo.sort) { games, q, sort ->
        val order = sort.comparator()
        val shown = (if (q.isBlank()) games else games.filter { LibrarySort.matches(it.game.title, q) })
            .map { it to LibrarySort.Facts(it.game.title, it.game.favorite, it.game.lastPlayedAt, it.game.playTimeSec, it.game.addedAt) }
            .sortedWith { a, b -> order.compare(a.second, b.second) }.map { it.first }
        LibraryUiState(loaded = true, games = games, visibleGames = shown, sort = sort)
    }.flowOn(Dispatchers.Default)

    val state: StateFlow<LibraryUiState> = combine(
        lists, combine(repo.recent, selectedId, repo.folders) { r, s, f -> Triple(r, s, f) },
        combine(repo.scanning, repo.gridView) { sc, g -> sc to g }, query, message,
    ) { s, (recent, sel, folders), (scanning, grid), q, m ->
        s.copy(recent = recent, selected = s.games.firstOrNull { it.game.id == sel }, hasFolders = folders.isNotEmpty(),
            scanning = scanning, grid = grid, query = q, message = m)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    fun select(g: GameWithDiscs?) { selectedId.value = g?.game?.id }

    fun setCover(g: GameWithDiscs, uri: Uri) = viewModelScope.launch {
        if (!repo.setCover(g.game.id, uri)) message.value = "Couldn't use that image"
    }

    fun resetCover(g: GameWithDiscs) = viewModelScope.launch {
        covers.forgetMiss(g.game.groupKey)
        repo.resetCover(g.game.id)
        covers.start()
    }

    fun onFolderPicked(uri: Uri) = viewModelScope.launch {
        val r = runCatching { repo.addFolder(uri) }
        message.value = r.fold({ "Found ${it.games} game${if (it.games == 1) "" else "s"}." }, { "Couldn't add that folder: ${it.message}" })
    }

    fun rescan() = viewModelScope.launch {
        val r = repo.rescanAll()
        message.value = buildString {
            append("Library updated: ${r.games} game${if (r.games == 1) "" else "s"}.")
            if (r.failedFolders.isNotEmpty()) append(" Couldn't read: ${r.failedFolders.joinToString()} — re-add it in Settings.")
        }
    }

    fun toggleFavorite(g: GameWithDiscs) = viewModelScope.launch { repo.setFavorite(g.game.id, !g.game.favorite) }
    fun setQuery(q: String) { query.value = q }
    fun toggleView() = repo.setGridView(!repo.gridView.value)
    fun setSort(s: LibrarySort) = repo.setSort(s)
    fun messageShown() { message.value = null }
}
