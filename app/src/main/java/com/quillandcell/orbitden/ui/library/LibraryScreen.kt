package com.quillandcell.orbitden.ui.library

import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import com.quillandcell.orbitden.domain.LibrarySort
import androidx.compose.material3.Surface
import androidx.compose.foundation.lazy.itemsIndexed as rowItemsIndexed
import androidx.compose.foundation.lazy.grid.itemsIndexed
import com.quillandcell.orbitden.ui.common.rememberControllerConnected
import com.quillandcell.orbitden.ui.common.InitialFocus
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import com.quillandcell.orbitden.ui.common.focusOutline
import androidx.compose.runtime.produceState
import com.quillandcell.orbitden.ui.common.launchSafely
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items as rowItems
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import android.text.format.DateUtils
import com.quillandcell.orbitden.data.db.GameWithDiscs
import com.quillandcell.orbitden.domain.Playtime
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quillandcell.orbitden.orbitDen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(onPlay: (Long) -> Unit, onOpenSettings: () -> Unit, onBack: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val app = ctx.orbitDen
    val vm: LibraryViewModel = viewModel { LibraryViewModel(app.library, app.covers) }
    val state by vm.state.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(vm::onFolderPicked)
    }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); vm.messageShown() }
    }
    val covers by app.covers.state.collectAsStateWithLifecycle()
    LaunchedEffect(covers.message) {
        covers.message?.let { snackbar.showSnackbar(it); app.covers.messageShown() }
    }
    var menu by remember { mutableStateOf(false) }
    val scroll = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val controller = rememberControllerConnected()
    val firstTile = remember { FocusRequester() }

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(if (onBack != null) "My library" else "Orbit Den") },
                navigationIcon = {
                    if (onBack != null) IconButton(modifier = Modifier.focusOutline(), onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                scrollBehavior = scroll,
                actions = {
                    if (state.games.isNotEmpty()) IconButton(modifier = Modifier.focusOutline(), onClick = vm::toggleView) {
                        if (state.grid) Icon(Icons.AutoMirrored.Filled.List, contentDescription = "Show as list")
                        else Icon(GridIcon, contentDescription = "Show as grid")
                    }
                    IconButton(modifier = Modifier.focusOutline(), onClick = onOpenSettings) { Icon(Icons.Filled.Settings, contentDescription = "Settings") }
                    if (state.hasFolders) Box {
                        IconButton(modifier = Modifier.focusOutline(), onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Rescan folders") }, enabled = !state.scanning, onClick = { menu = false; vm.rescan() })
                            DropdownMenuItem(text = { Text("Refresh covers") }, enabled = !state.scanning && !covers.running, onClick = { menu = false; app.covers.refresh() })
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (state.hasFolders) ExtendedFloatingActionButton(modifier = Modifier.focusOutline(), onClick = { picker.launchSafely(ctx, null) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Add folder") },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { if (controller && state.games.isNotEmpty()) ControllerHints() },
    ) { inner ->
        state.selected?.let { g -> GameDetailsSheet(g, vm, onPlay = { onPlay(g.game.id) }) }
        Column(Modifier.fillMaxSize().padding(inner)) {
            if (state.scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if (covers.running && covers.total > 0) LinearProgressIndicator(progress = { covers.done.toFloat() / covers.total.coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth())
            when {
                !state.loaded -> Unit
                !state.hasFolders -> EmptyLibrary(onAddFolder = { picker.launchSafely(ctx, null) })
                state.games.isEmpty() && !state.scanning -> NoGamesFound(onRescan = vm::rescan, onAddFolder = { picker.launchSafely(ctx, null) })
                else -> {
                    SearchAndSort(state, vm::setQuery, vm::setSort)
                    val onPlayGame = { g: GameWithDiscs -> onPlay(g.game.id) }
                    val recents = state.query.isBlank() && state.sort == LibrarySort.TITLE && state.recent.isNotEmpty()
                    val focusOn = { i: Int -> if (i == 0 && !recents) Modifier.focusRequester(firstTile) else Modifier }
                    val gridState = rememberLazyGridState()
                    val listState = rememberLazyListState()
                    var lastOrder by rememberSaveable { mutableStateOf(state.sort.name + state.query) }
                    LaunchedEffect(state.sort, state.query) {   // a new order or search starts at the top
                        val now = state.sort.name + state.query
                        if (now != lastOrder) { lastOrder = now; gridState.scrollToItem(0); listState.scrollToItem(0) }
                    }
                    if (state.visibleGames.isEmpty()) {
                        if (state.query.isNotBlank()) Text("No games match \"${state.query.trim()}\".", style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(32.dp))
                    } else if (state.grid) LazyVerticalGrid(
                        // Adaptive columns: 2-3 on phones, 4-6 on tablets / unfolded foldables
                        columns = GridCells.Adaptive(minSize = 148.dp), state = gridState,
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        if (recents) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "recent") {
                                RecentStrip(state.recent, onPlay = onPlayGame, onLongPress = vm::select, firstFocus = firstTile)
                            }
                            item(span = { GridItemSpan(maxLineSpan) }, key = "all") { AllGames() }
                        }
                        itemsIndexed(state.visibleGames, key = { _, g -> g.game.id }) { i, g ->
                            GameTile(g, onPlay = { onPlayGame(g) }, onLongPress = { vm.select(g) }, modifier = focusOn(i))
                        }
                    } else LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        if (recents) {
                            item(key = "recent") { RecentStrip(state.recent, onPlay = onPlayGame, onLongPress = vm::select, firstFocus = firstTile) }
                            item(key = "all") { AllGames() }
                        }
                        rowItemsIndexed(state.visibleGames, key = { _, g -> g.game.id }) { i, g ->
                            GameRow(g, onPlay = { onPlayGame(g) }, onLongPress = { vm.select(g) }, modifier = focusOn(i))
                        }
                    }
                    if (state.selected == null) InitialFocus(firstTile)
                }
            }
        }
    }
}

@Composable
private fun AllGames() = Text("All games", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))

@Composable
private fun SearchAndSort(state: LibraryUiState, onQuery: (String) -> Unit, onSort: (LibrarySort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = state.query, onValueChange = onQuery, singleLine = true, shape = RoundedCornerShape(28.dp),
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = if (state.query.isEmpty()) null else {
                { IconButton(onClick = { onQuery("") }) { Icon(Icons.Filled.Clear, contentDescription = "Clear search") } }
            },
            placeholder = { Text("Search", maxLines = 1) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            modifier = Modifier.weight(1f),
        )
        Box {
            OutlinedButton(onClick = { open = true }, contentPadding = PaddingValues(start = 14.dp, end = 8.dp),
                modifier = Modifier.focusOutline(28).semantics { contentDescription = "Sort by: ${state.sort.label}" }) {
                Text(state.sort.label, maxLines = 1)
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                LibrarySort.entries.forEach { s ->
                    DropdownMenuItem(text = { Text(s.label) }, onClick = { open = false; onSort(s) },
                        trailingIcon = { if (s == state.sort) Icon(Icons.Filled.Check, contentDescription = "Selected") })
                }
            }
        }
    }
}

/** Four rounded squares: "show as grid" (not in the small icon set the app uses). */
private val GridIcon: ImageVector by lazy {
    ImageVector.Builder("Grid", 24.dp, 24.dp, 24f, 24f).path(fill = SolidColor(Color.Black)) {
        for (y in listOf(4f, 13f)) for (x in listOf(4f, 13f)) { moveTo(x, y); horizontalLineToRelative(7f); verticalLineToRelative(7f); horizontalLineToRelative(-7f); close() }
    }.build()
}

@Composable
private fun RecentStrip(
    recent: List<GameWithDiscs>, onPlay: (GameWithDiscs) -> Unit, onLongPress: (GameWithDiscs) -> Unit,
    firstFocus: FocusRequester,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Recently played", style = MaterialTheme.typography.titleSmall)
        // Keyed items keep the old first item in view when a game moves to the front,
        // which would hide the game just played off-screen. Snap back to the start instead.
        val rowState = rememberLazyListState()
        val firstId = recent.firstOrNull()?.game?.id
        LaunchedEffect(firstId) { rowState.scrollToItem(0) }
        LazyRow(state = rowState, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            rowItemsIndexed(recent, key = { _, g -> g.game.id }) { i, g ->
                GameTile(g, onPlay = { onPlay(g) }, onLongPress = { onLongPress(g) },
                    modifier = Modifier.width(120.dp).then(if (i == 0) Modifier.focusRequester(firstFocus) else Modifier))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GameDetailsSheet(g: GameWithDiscs, vm: LibraryViewModel, onPlay: () -> Unit) {
    val ctx = LocalContext.current
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> vm.setCover(g, u) } }
    val playFocus = remember { FocusRequester() }
    InitialFocus(playFocus)
    ModalBottomSheet(onDismissRequest = { vm.select(null) }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(g.game.title, style = MaterialTheme.typography.titleLarge)
            val played = Playtime.format(g.game.playTimeSec).ifEmpty { "Not played yet" }
            val last = g.game.lastPlayedAt?.let { " · last played " + DateUtils.getRelativeTimeSpanString(it) } ?: ""
            Text("$played$last", style = MaterialTheme.typography.bodyMedium)
            Text(g.orderedDiscs.joinToString { it.fileName }, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = { vm.select(null); onPlay() }, modifier = Modifier.focusOutline().focusRequester(playFocus).fillMaxWidth()) { Text("Play") }
            OutlinedButton(onClick = { vm.toggleFavorite(g) }, modifier = Modifier.focusOutline().fillMaxWidth()) {
                Text(if (g.game.favorite) "Remove from favourites" else "Add to favourites")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { coverPicker.launchSafely(ctx, arrayOf("image/*")) }, modifier = Modifier.focusOutline().weight(1f)) { Text("Set cover…") }
                if (g.game.coverPath != null) OutlinedButton(onClick = { vm.resetCover(g) }, modifier = Modifier.focusOutline().weight(1f)) { Text("Reset cover") }
            }
        }
    }
}

@Composable
private fun EmptyLibrary(onAddFolder: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 480.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("💿", style = MaterialTheme.typography.displayLarge)
            Text("Point Orbit Den at your games", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(
                "Choose the folder where you keep your own game backups. Orbit Den reads " +
                    ".chd, .cue/.bin, .iso, .ccd/.img, .mds/.mdf, .m3u, .zip and .7z files and groups multi-disc games automatically. " +
                    "Nothing is copied and no storage permission is needed.",
                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
            )
            Button(modifier = Modifier.focusOutline(), onClick = onAddFolder) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("  Add game folder")
            }
        }
    }
}

@Composable
private fun NoGamesFound(onRescan: () -> Unit, onAddFolder: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 480.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("No games found", style = MaterialTheme.typography.headlineSmall)
            Text("Make sure the folder contains .chd, .cue/.bin, .iso, .ccd/.img, .mds/.mdf, .m3u, .zip or .7z files (sub-folders are fine).",
                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            Button(modifier = Modifier.focusOutline(), onClick = onRescan) { Text("Scan again") }
            Button(modifier = Modifier.focusOutline(), onClick = onAddFolder) { Text("Add another folder") }
        }
    }
}

/** Shown while a controller is connected: what the face buttons do here. */
@Composable
private fun ControllerHints() {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
        ) {
            listOf("A" to "Play", "Y" to "Options", "B" to "Back").forEach { (k, v) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(shape = androidx.compose.foundation.shape.CircleShape, color = MaterialTheme.colorScheme.primary) {
                        Text(k, color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp))
                    }
                    Text(v, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
