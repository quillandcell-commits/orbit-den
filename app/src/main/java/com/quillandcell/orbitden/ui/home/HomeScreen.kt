package com.quillandcell.orbitden.ui.home

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quillandcell.orbitden.R
import com.quillandcell.orbitden.data.db.GameWithDiscs
import com.quillandcell.orbitden.orbitDen
import com.quillandcell.orbitden.domain.Playtime
import com.quillandcell.orbitden.ui.common.InitialFocus
import com.quillandcell.orbitden.ui.common.focusOutline
import com.quillandcell.orbitden.ui.common.launchSafely
import com.quillandcell.orbitden.ui.library.GameTile
import com.quillandcell.orbitden.ui.library.rememberCover
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar

private val Gold = Color(0xFFE9A531)       // the den's lit window (app icon)
private val Navy = Color(0xFF0E3B38)       // icon background

/**
 * The first screen: pick up where you left off, plus shortcuts. The full grid lives in
 * the library screen. Games launched from a frontend (ES-DE, Daijisho) skip this screen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    onPlay: (gameId: Long, resume: Boolean) -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val ctx = LocalContext.current
    val app = ctx.orbitDen
    val vm: HomeViewModel = viewModel { HomeViewModel(app) }
    val state by vm.state.collectAsStateWithLifecycle()
    val auto by app.autoBackup.state.collectAsStateWithLifecycle()

    val addFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(vm::onFolderPicked) }
    val backupTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { it?.let(vm::backupTo) }
    var cardsDialog by remember { mutableStateOf(false) }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) { state.message?.let { snackbar.showSnackbar(it); vm.messageShown() } }

    val firstFocus = remember { FocusRequester() }

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Header(onOpenSettings)
            if (state.scanning || state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())

            val last = state.lastPlayed
            if (state.loaded) when {
                !state.hasFolders -> WelcomeCard(onAddFolder = { addFolder.launchSafely(ctx, null) }, focus = firstFocus)
                last != null -> {
                    SectionTitle("Continue playing")
                    ContinueCard(
                        g = last,
                        thumbnail = state.resumeState?.thumbnailPath,
                        canResume = state.resumeState != null,
                        onPlay = { onPlay(last.game.id, state.resumeState != null) },
                        focus = firstFocus,
                    )
                }
                state.gameCount > 0 -> StartCard(state.gameCount, onOpenLibrary, firstFocus)
                else -> Unit
            }

            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val cols = if (maxWidth >= 640.dp) 4 else 2
                val gap = 12.dp
                val w = (maxWidth - gap * (cols - 1)) / cols
                FlowRow(horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(gap), maxItemsInEachRow = cols) {
                    val tileMod = Modifier.width(w).fillMaxRowHeight()
                    HomeTile("🎮", Color(0xFF3A3F66), "My library",
                        if (!state.loaded) "" else if (state.hasFolders) "${state.gameCount} game${if (state.gameCount == 1) "" else "s"}" else "No games yet",
                        onClick = onOpenLibrary,
                        modifier = tileMod.then(if (state.hasFolders && state.lastPlayed == null && state.gameCount == 0) Modifier.focusRequester(firstFocus) else Modifier))
                    HomeTile("📂", Color(0xFF26475A), "Add games", "Pick a folder",
                        onClick = { addFolder.launchSafely(ctx, null) }, modifier = tileMod)
                    HomeTile("💾", Color(0xFF4A3A5E), "Game saves", "View, import, export",
                        onClick = { cardsDialog = true }, modifier = tileMod)
                    HomeTile("☁️", Color(0xFF2F4A3C), "Backup", backupSubtitle(auto.running, auto.hasTarget, auto.lastAt, auto.lastError),
                        onClick = { if (auto.hasTarget) vm.backupNow() else backupTo.launchSafely(ctx, vm.backupName()) },
                        enabled = !state.busy && !auto.running, modifier = tileMod)
                }
            }

            val others = state.recent.drop(1)
            if (others.isNotEmpty()) {
                SectionTitle("Recently played")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(others, key = { _, g -> g.game.id }) { _, g ->
                        GameTile(g, onPlay = { onPlay(g.game.id, false) }, onLongPress = onOpenLibrary,
                            modifier = Modifier.width(132.dp))
                    }
                }
            }
            com.quillandcell.orbitden.ui.common.DenHomeSection(Modifier.fillMaxWidth())
            Spacer(Modifier.height(24.dp))
        }
        if (state.loaded) InitialFocus(firstFocus)
    }

    com.quillandcell.orbitden.ui.library.CoverPrompt(app.covers)

    if (cardsDialog) com.quillandcell.orbitden.ui.common.InGameSavesDialog(onDismiss = { cardsDialog = false }, onMessage = vm::say)
}

@Composable
private fun Header(onOpenSettings: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(
            Modifier.size(72.dp).clip(RoundedCornerShape(20.dp)).background(Navy),
            contentAlignment = Alignment.Center,
        ) {
            Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.fillMaxSize().scale(1.5f))
        }
        Column(Modifier.weight(1f)) {
            Text("Orbit Den", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() })
            Text(greeting(), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onOpenSettings, modifier = Modifier.focusOutline()) {
            Icon(Icons.Filled.Settings, contentDescription = "Settings")
        }
    }
}

private fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Good morning! Ready to play?"
    in 12..16 -> "Good afternoon! Ready to play?"
    in 17..21 -> "Good evening! Ready to play?"
    else -> "Late-night session? Let's play."
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.semantics { heading() })
}

@Composable
private fun ContinueCard(g: GameWithDiscs, thumbnail: String?, canResume: Boolean, onPlay: () -> Unit, focus: FocusRequester) {
    val shot = rememberScreenshot(thumbnail)
    val cover = rememberCover(g.game.coverPath)
    Card(shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth().widthIn(max = 720.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).background(Brush.verticalGradient(listOf(Color(0xFF2A2F66), Navy)))) {
            when {
                shot != null -> Image(shot, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                cover != null -> Image(cover, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                else -> Text("💿", style = MaterialTheme.typography.displayLarge, modifier = Modifier.align(Alignment.Center))
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(g.game.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(subtitle(g), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Button(
                onClick = onPlay,
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Navy),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 24.dp, vertical = 14.dp),
                modifier = Modifier.focusOutline(28).focusRequester(focus)
                    .semantics { contentDescription = (if (canResume) "Resume " else "Play ") + g.game.title },
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (canResume) "Resume" else "Play", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private fun subtitle(g: GameWithDiscs): String = buildList {
    if (g.discs.size > 1) add("${g.discs.size} discs")
    g.game.lastPlayedAt?.let {
        val now = System.currentTimeMillis()
        add(if (now - it < DateUtils.MINUTE_IN_MILLIS) "Just now"   // not "0 minutes ago"
            else DateUtils.getRelativeTimeSpanString(it, now, DateUtils.MINUTE_IN_MILLIS).toString())
    }
    Playtime.format(g.game.playTimeSec).takeIf { it.isNotEmpty() }?.let(::add)
}.joinToString(" · ")

/** A save's screenshot, or null if missing or (nearly) all black — a fade or loading screen. */
@Composable
private fun rememberScreenshot(path: String?): ImageBitmap? {
    val bmp by produceState<ImageBitmap?>(null, path) {
        value = path?.let { p ->
            withContext(Dispatchers.IO) {
                BitmapFactory.decodeFile(p)?.takeUnless(::isBlank)?.asImageBitmap()
            }
        }
    }
    return bmp
}

private fun isBlank(b: Bitmap): Boolean {
    if (b.width < 2 || b.height < 2) return true
    var lit = 0
    for (y in 0 until 12) for (x in 0 until 12) {
        val c = b.getPixel(x * (b.width - 1) / 11, y * (b.height - 1) / 11)
        val luma = (299 * ((c shr 16) and 0xFF) + 587 * ((c shr 8) and 0xFF) + 114 * (c and 0xFF)) / 1000
        if (luma > 24) lit++
    }
    return lit < 4   // fewer than 4 of 144 sample points show anything
}

@Composable
private fun WelcomeCard(onAddFolder: () -> Unit, focus: FocusRequester) {
    Card(shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Point Orbit Den at your games", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text("Choose the folder where you keep your own game backups as .chd, .cue, .iso, .ccd, .mds, .m3u, .zip or .7z. " +
                "Sub-folders are fine, and nothing is copied.", style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onAddFolder, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Navy),
                modifier = Modifier.focusOutline(28).focusRequester(focus)) { Text("Add game folder") }
        }
    }
}

@Composable
private fun StartCard(count: Int, onOpenLibrary: () -> Unit, focus: FocusRequester) {
    Card(shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("$count game${if (count == 1) "" else "s"} ready", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text("Pick one to start. The game you play shows up here so you can jump straight back in.",
                style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onOpenLibrary, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Navy),
                modifier = Modifier.focusOutline(28).focusRequester(focus)) { Text("Open my library") }
        }
    }
}

@Composable
private fun HomeTile(
    emoji: String, tint: Color, title: String, subtitle: String, onClick: () -> Unit,
    modifier: Modifier = Modifier, enabled: Boolean = true,
) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(),
        modifier = modifier.focusOutline(24).clickable(enabled = enabled, onClickLabel = title, onClick = onClick),
    ) {
        // Narrow phones: a smaller icon and titles that may wrap, so a title is never cut off.
        Row(Modifier.padding(horizontal = 12.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(color = tint, shape = RoundedCornerShape(14.dp), modifier = Modifier.size(46.dp)) {
                Box(contentAlignment = Alignment.Center) { Text(emoji, style = MaterialTheme.typography.titleLarge) }
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun backupSubtitle(running: Boolean, hasTarget: Boolean, lastAt: Long, lastError: String?): String = when {
    running -> "Backing up…"
    lastError != null -> "Last backup failed"
    lastAt > 0 -> "Last: " + DateUtils.getRelativeTimeSpanString(lastAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    hasTarget -> "Tap to back up now"
    else -> "Save all to a .zip"
}
