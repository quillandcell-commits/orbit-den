package com.quillandcell.orbitden.ui

import kotlinx.coroutines.launch
import com.quillandcell.orbitden.orbitDen
import com.quillandcell.orbitden.core.ExternalLaunch
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quillandcell.orbitden.ui.library.LibraryScreen
import com.quillandcell.orbitden.ui.licenses.LicensesScreen
import com.quillandcell.orbitden.ui.player.PlayerScreen
import com.quillandcell.orbitden.ui.settings.SettingsScreen
import java.util.UUID

/** Destinations. Encoded as strings so the back stack survives process death. */
sealed interface Route {
    data object Home : Route
    data object Library : Route
    /**
     * [external] = started by a frontend app: exiting the game returns to that app.
     * [resume] = Home's Resume button: continue from the auto-save without asking.
     */
    data class Player(val gameId: Long, val external: Boolean = false, val resume: Boolean = false) : Route
    data object Settings : Route
    data object Licenses : Route

    fun encode(): String = when (this) {
        is Player -> when { external -> "xplayer:$gameId"; resume -> "rplayer:$gameId"; else -> "player:$gameId" }
        Home -> "home"; Library -> "library"; Settings -> "settings"; Licenses -> "licenses"
    }

    companion object {
        fun decode(s: String): Route = when {
            s.startsWith("player:") -> Player(s.substringAfter(':').toLong())
            s.startsWith("xplayer:") -> Player(s.substringAfter(':').toLong(), external = true)
            s.startsWith("rplayer:") -> Player(s.substringAfter(':').toLong(), resume = true)
            s == "library" -> Library
            s == "settings" -> Settings
            s == "licenses" -> Licenses
            else -> Home
        }
    }
}

/** A back-stack entry. Each one owns a ViewModelStore, cleared when the entry is popped. */
data class Entry(val id: String, val route: Route) {
    fun encode() = "$id|${route.encode()}"
    companion object {
        fun new(route: Route) = Entry(UUID.randomUUID().toString(), route)
        fun decode(s: String) = Entry(s.substringBefore('|'), Route.decode(s.substringAfter('|')))
    }
}

/** Activity-scoped holder: survives configuration changes, clears everything when the activity finishes. */
class EntryStores : ViewModel() {
    private val stores = HashMap<String, ViewModelStore>()
    fun get(id: String): ViewModelStore = stores.getOrPut(id) { ViewModelStore() }
    fun clear(id: String) { stores.remove(id)?.clear() }   // -> ViewModel.onCleared()
    override fun onCleared() { stores.values.forEach { it.clear() }; stores.clear() }
}

/** ViewModelStoreOwner for one entry; borrows the activity's default factory (AndroidViewModel etc.). */
private class EntryOwner(
    override val viewModelStore: ViewModelStore,
    private val activity: ComponentActivity,
) : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
    override val defaultViewModelProviderFactory: ViewModelProvider.Factory get() = activity.defaultViewModelProviderFactory
    override val defaultViewModelCreationExtras: CreationExtras get() = activity.defaultViewModelCreationExtras
}

@Composable
fun AppRoot() {
    val activity = LocalActivity.current as ComponentActivity
    val stores: EntryStores = viewModel(viewModelStoreOwner = activity)
    val stack: SnapshotStateList<Entry> = rememberSaveable(
        saver = listSaver<SnapshotStateList<Entry>, String>(
            save = { list -> list.map { it.encode() } },
            restore = { saved -> mutableStateListOf<Entry>().apply { addAll(saved.map(Entry::decode)) } },
        )
    ) { mutableStateListOf(Entry.new(Route.Home)) }

    fun push(r: Route) { stack.add(Entry.new(r)) }
    fun pop() {
        if (stack.size <= 1) return
        val top = stack.removeAt(stack.lastIndex)
        stores.clear(top.id)   // e.g. PlayerViewModel.onCleared -> session closed
    }

    // ---- launches from frontends (ES-DE, Daijisho, Beacon...) ----
    val app = activity.orbitDen
    val pendingLaunch by ExternalLaunch.pending.collectAsState()
    var notInLibrary by remember { mutableStateOf<Uri?>(null) }
    var retryAfterAdd by remember { mutableStateOf<Uri?>(null) }
    val scope = rememberCoroutineScope()
    fun launchExternal(uri: Uri, onMissing: () -> Unit) = scope.launch {
        app.library.registerFoldersWithVfs()   // cold start: folders may not be registered yet
        val id = app.library.findGameForLaunch(uri)
        if (id == null) { onMissing(); return@launch }
        while (stack.size > 1) pop()            // closes a game that's already running
        push(Route.Player(id, external = true))
    }
    LaunchedEffect(pendingLaunch) {
        val uri = pendingLaunch ?: return@LaunchedEffect
        ExternalLaunch.pending.value = null
        launchExternal(uri) { notInLibrary = uri }
    }
    val addFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val uri = retryAfterAdd
        retryAfterAdd = null
        if (tree == null || uri == null) { activity.finish(); return@rememberLauncherForActivityResult }
        scope.launch {
            runCatching { app.library.addFolder(tree) }
            launchExternal(uri) {
                android.widget.Toast.makeText(activity, "That game wasn't found in the folder you added.", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
    notInLibrary?.let { uri ->
        AlertDialog(
            onDismissRequest = { notInLibrary = null; activity.finish() },
            title = { Text("Add this game's folder") },
            text = { Text("Orbit Den can only open games in folders you've added. Add the folder that holds this " +
                "game — you only need to do this once — and it'll start right away.") },
            confirmButton = {
                TextButton(onClick = {
                    notInLibrary = null
                    retryAfterAdd = uri
                    try { addFolder.launch(ExternalLaunch.parentFolderUri(uri)) } catch (e: android.content.ActivityNotFoundException) { activity.finish() }
                }) { Text("Add folder") }
            },
            dismissButton = { TextButton(onClick = { notInLibrary = null; activity.finish() }) { Text("Cancel") } },
        )
    }

    // Predictive back (android:enableOnBackInvokedCallback="true") pops one screen.
    // The player registers its own handler (opens menu / exits), which takes precedence.
    BackHandler(enabled = stack.size > 1) { pop() }

    val top = stack.last()
    val owner = remember(top.id) { EntryOwner(stores.get(top.id), activity) }
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
        when (val r = top.route) {
            Route.Home -> com.quillandcell.orbitden.ui.home.HomeScreen(
                onPlay = { id, resume -> push(Route.Player(id, resume = resume)) },
                onOpenLibrary = { push(Route.Library) },
                onOpenSettings = { push(Route.Settings) },
            )
            Route.Library -> LibraryScreen(
                onPlay = { push(Route.Player(it)) },
                onOpenSettings = { push(Route.Settings) },
                onBack = if (stack.size > 1) ::pop else null,
            )
            is Route.Player -> PlayerScreen(gameId = r.gameId, resume = r.resume, onExit = {
                pop()
                if (r.external) activity.finish()   // back to ES-DE / Daijisho, like other emulators
            })
            Route.Settings -> SettingsScreen(
                onBack = ::pop,
                onOpenLicenses = { push(Route.Licenses) },
            )
            Route.Licenses -> LicensesScreen(onBack = ::pop)
        }
    }
}
