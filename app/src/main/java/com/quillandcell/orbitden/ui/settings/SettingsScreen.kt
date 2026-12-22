package com.quillandcell.orbitden.ui.settings

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.produceState
import androidx.compose.foundation.text.selection.SelectionContainer
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import com.quillandcell.orbitden.data.AutoBackup
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.FlowRow
import com.quillandcell.orbitden.ui.common.rememberConnectedPads
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import com.quillandcell.orbitden.ui.common.InitialFocus
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import com.quillandcell.orbitden.ui.common.focusOutline
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import com.quillandcell.orbitden.ui.common.launchSafely
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quillandcell.orbitden.orbitDen
import com.quillandcell.orbitden.input.AutoResume
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenLicenses: () -> Unit) {
    val context = LocalContext.current
    val app = context.orbitDen
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""
    }
    val vm: SettingsViewModel = viewModel { SettingsViewModel(app.library, app.bios, app.backups) }
    val controls by app.controls.state.collectAsStateWithLifecycle()
    var remapOpen by remember { mutableStateOf(false) }
    var padTarget by remember { mutableStateOf<String?>(null) }   // null = defaults for all controllers
    val backupAll = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        it?.let(vm::backupAll)
    }
    var restoreUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val coversFolder by app.library.coversFolder.collectAsStateWithLifecycle()
    val zipLimit by app.zips.limitGb.collectAsStateWithLifecycle()
    var coverRefresh by remember { mutableStateOf(0) }
    var zipRefresh by remember { mutableStateOf(0) }
    val zipUsed by produceState(-1L, zipRefresh) { value = withContext(Dispatchers.IO) { app.zips.usedBytes() } }
    val coversFolderName = remember(coversFolder) { app.library.coversFolderName() }
    val coversPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        it?.let { u -> app.library.setCoversFolder(u); vm.rescan() }
    }
    val auto by app.autoBackup.state.collectAsStateWithLifecycle()
    val autoTargetName = remember(auto.folder, auto.file) { app.autoBackup.targetName(auto) }
    val scope = rememberCoroutineScope()
    val autoFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        it?.let { u -> app.autoBackup.setFolder(u); if (auto.mode == AutoBackup.Mode.OFF) app.autoBackup.setMode(AutoBackup.Mode.DAILY) }
    }
    val autoFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        it?.let { u -> app.autoBackup.setFile(u); if (auto.mode == AutoBackup.Mode.OFF) app.autoBackup.setMode(AutoBackup.Mode.DAILY) }
    }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { restoreUri = it }
    val state by vm.state.collectAsStateWithLifecycle()
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(vm::addFolder) }
    val biosPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importBios) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) { state.message?.let { snackbar.showSnackbar(it); vm.messageShown() } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = { IconButton(modifier = Modifier.focusOutline(), onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { inner ->
        restoreUri?.let { uri ->
            val cancelFocus = remember { FocusRequester() }
            InitialFocus(cancelFocus)   // the safe choice first
            AlertDialog(
                onDismissRequest = { restoreUri = null },
                title = { Text("Restore this backup?") },
                text = { Text("In-game saves and save states in the backup replace the ones on this phone for the same " +
                    "games. Everything else stays as it is.") },
                confirmButton = { TextButton(modifier = Modifier.focusOutline(), onClick = { vm.restoreAll(uri); restoreUri = null }) { Text("Restore") } },
                dismissButton = { TextButton(modifier = Modifier.focusOutline().focusRequester(cancelFocus), onClick = { restoreUri = null }) { Text("Cancel") } },
            )
        }
        if (remapOpen) RemapDialog(
            controls = controls.forDevice(padTarget),
            onChange = { m ->
                val name = controls.profiles[padTarget]?.name ?: connectedPadName(padTarget)
                app.controls.update { it.withMapping(padTarget, name, it.forDevice(padTarget).nintendoLayout, m) }
            },
            onDismiss = { remapOpen = false },
        )
        Column(Modifier.fillMaxSize().padding(inner)) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.widthIn(max = 720.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Section("Game folders") {
                        if (state.folders.isEmpty()) Text("No folders yet.", style = MaterialTheme.typography.bodyMedium)
                        state.folders.forEach { f ->
                            ListItem(
                                headlineContent = { Text(f.displayName) },
                                supportingContent = { Text(f.lastScanAt?.let { "Scanned " + android.text.format.DateUtils.getRelativeTimeSpanString(it) } ?: "Not scanned yet") },
                                trailingContent = {
                                    IconButton(modifier = Modifier.focusOutline(), onClick = { vm.removeFolder(f) }) { Icon(Icons.Filled.Delete, contentDescription = "Remove ${f.displayName}") }
                                },
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(modifier = Modifier.focusOutline(), onClick = { folderPicker.launchSafely(context, null) }) { Text("Add folder") }
                            if (state.folders.isNotEmpty()) OutlinedButton(modifier = Modifier.focusOutline(), onClick = vm::rescan, enabled = !state.busy) { Text("Rescan all") }
                        }
                    }

                    Section("Playing") {
                        Text("When a game has a session saved from last time", style = MaterialTheme.typography.labelLarge)
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            AutoResume.entries.forEachIndexed { i, m ->
                                SegmentedButton(modifier = Modifier.focusOutline(8), selected = controls.autoResume == m,
                                    onClick = { app.controls.update { it.copy(autoResume = m) } },
                                    shape = SegmentedButtonDefaults.itemShape(i, AutoResume.entries.size),
                                ) { Text(when (m) { AutoResume.ASK -> "Ask"; AutoResume.ALWAYS -> "Continue"; AutoResume.OFF -> "Start fresh" }) }
                            }
                        }
                        Text(
                            when (controls.autoResume) {
                                AutoResume.ASK -> "Ask whether to continue or start over."
                                AutoResume.ALWAYS -> "Jump straight back in where you left off, no question."
                                AutoResume.OFF -> "Always boot to the title screen. Your in-game saves and save states are kept."
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }

                    Section("Controllers") {
                        // Which controller these settings are for: the defaults, or one pad's own profile.
                        val pads = rememberConnectedPads()
                        val saved = controls.profiles.filterKeys { k -> pads.none { it.first == k } }
                        val targets = listOf<Pair<String?, String>>(null to "All controllers") +
                            pads.map { it.first to it.second } + saved.map { (k, p) -> k to "${p.name} (not connected)" }
                        if (padTarget != null && targets.none { it.first == padTarget }) padTarget = null
                        val targetName = targets.firstOrNull { it.first == padTarget }?.second?.removeSuffix(" (not connected)")
                        val effective = controls.forDevice(padTarget)
                        if (targets.size > 1) {
                            Text("Settings for", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                targets.forEach { (d, label) ->
                                    FilterChip(selected = padTarget == d, onClick = { padTarget = d }, label = { Text(label) },
                                        modifier = Modifier.focusOutline())
                                }
                            }
                            Text(
                                when {
                                    padTarget == null -> "Used by every controller that doesn't have its own settings."
                                    padTarget in controls.profiles -> "This controller has its own settings."
                                    else -> "Using the defaults. Change something below to give it its own settings."
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth().focusOutline(12)
                                .toggleable(value = effective.nintendoLayout, role = Role.Switch, onValueChange = { v ->
                                    app.controls.update { it.withMapping(padTarget, targetName, v, it.forDevice(padTarget).keyMap) }
                                })
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Nintendo layout", style = MaterialTheme.typography.bodyLarge)
                                Text("Swap A/B and X/Y for Switch Pro or 8BitDo (Switch mode) controllers.",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(checked = effective.nintendoLayout, onCheckedChange = null)
                        }
                        OutlinedButton(onClick = { remapOpen = true }, modifier = Modifier.focusOutline().fillMaxWidth()) {
                            Text(if (effective.keyMap.isEmpty()) "Remap buttons…" else "Remap buttons… (customized)")
                        }
                        if (padTarget != null && padTarget in controls.profiles) {
                            TextButton(onClick = { val d = padTarget; app.controls.update { it.copy(profiles = it.profiles - d!!) } },
                                modifier = Modifier.focusOutline()) { Text("Forget this controller's settings") }
                        }
                    }

                    Section("Backup & restore") {
                        Text("Save all in-game saves, save states, cheats and settings to one .zip — keep it in Drive, " +
                            "on a PC, anywhere — and restore it on this or a new phone.", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(modifier = Modifier.focusOutline(), onClick = { backupAll.launchSafely(context, vm.backupName()) }, enabled = !state.busy) {
                                Text("Back up…")
                            }
                            OutlinedButton(modifier = Modifier.focusOutline(), onClick = { restorePicker.launchSafely(context, arrayOf("application/zip", "application/octet-stream")) },
                                enabled = !state.busy) { Text("Restore…") }
                        }
                        HorizontalDivider()
                        Text("Automatic backup", style = MaterialTheme.typography.labelLarge)
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            AutoBackup.Mode.entries.forEachIndexed { i, m ->
                                SegmentedButton(
                                    selected = auto.mode == m, onClick = { app.autoBackup.setMode(m) },
                                    shape = SegmentedButtonDefaults.itemShape(i, AutoBackup.Mode.entries.size),
                                    modifier = Modifier.focusOutline(8),
                                ) { Text(when (m) { AutoBackup.Mode.OFF -> "Off"; AutoBackup.Mode.AFTER_PLAY -> "After playing"; AutoBackup.Mode.DAILY -> "Daily" }) }
                            }
                        }
                        Text(
                            when {
                                !auto.hasTarget -> "Pick where backups go. A folder keeps the last ${auto.keep} backups; " +
                                    "Google Drive works as a single file that's replaced each time (the Drive app " +
                                    "uploads it, not Orbit Den)."
                                auto.folder != null -> "Saving to folder \"${autoTargetName ?: "chosen folder"}\" — keeps the last ${auto.keep}."
                                else -> "Saving to \"${autoTargetName ?: "chosen file"}\" — replaced each time."
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (auto.mode != AutoBackup.Mode.OFF && !auto.hasTarget)
                            Text("Automatic backup is on but has nowhere to save yet.", color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { autoFolderPicker.launchSafely(context, null) }, modifier = Modifier.focusOutline()) {
                                Text("Choose folder…")
                            }
                            OutlinedButton(onClick = { autoFilePicker.launchSafely(context, "Orbit Den backup.zip") }, modifier = Modifier.focusOutline()) {
                                Text("Use one file (Drive)…")
                            }
                            if (auto.hasTarget) FilledTonalButton(
                                onClick = {
                                    scope.launch {
                                        val r = app.autoBackup.run()
                                        snackbar.showSnackbar(r.fold({ "Backed up to ${autoTargetName ?: "your backup location"}." },
                                            { it.message ?: "Backup failed" }))
                                    }
                                },
                                enabled = !auto.running, modifier = Modifier.focusOutline(),
                            ) { Text(if (auto.running) "Backing up…" else "Back up now") }
                        }
                        when {
                            auto.lastError != null -> Text("Last automatic backup failed: ${auto.lastError}",
                                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            auto.lastAt > 0 -> Text("Last backup " + android.text.format.DateUtils.getRelativeTimeSpanString(auto.lastAt) + ".",
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    Section("Zipped games (.zip / .7z)") {
                        Text("Games in .zip and .7z files are unzipped the first time you play them, then kept so they start " +
                            "instantly. When the space below fills up, the games you played longest ago are removed " +
                            "(your original files are never touched).", style = MaterialTheme.typography.bodySmall)
                        Text("Space for unzipped games", style = MaterialTheme.typography.labelLarge)
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            listOf(2, 4, 8, 16).forEachIndexed { i, gb ->
                                SegmentedButton(
                                    selected = zipLimit == gb, onClick = { app.zips.setLimitGb(gb) },
                                    shape = SegmentedButtonDefaults.itemShape(i, 4), modifier = Modifier.focusOutline(8),
                                ) { Text("$gb GB") }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                if (zipUsed < 0) "Checking…" else "Using " + android.text.format.Formatter.formatShortFileSize(context, zipUsed),
                                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                            )
                            OutlinedButton(
                                onClick = { scope.launch { app.zips.clear(); zipRefresh++ } },
                                enabled = zipUsed > 0, modifier = Modifier.focusOutline(),
                            ) { Text("Clear") }
                        }
                        Text("Tip: converting games to .chd (with the free chdman tool on a PC) makes them smaller and " +
                            "start instantly, with no unzipping.", style = MaterialTheme.typography.bodySmall)
                    }

                    Section("Cover art") {
                        val cv by app.covers.state.collectAsStateWithLifecycle()
                        LaunchedEffect(cv.message) { cv.message?.let { snackbar.showSnackbar(it); app.covers.messageShown() } }
                        val used by produceState(-1L, cv.running, coverRefresh) { value = withContext(Dispatchers.IO) { app.covers.cacheBytes() } }
                        SwitchRow("Download cover art", "Box art from the public libretro-thumbnails collection on GitHub. Only the game's name is sent, " +
                            "as part of the image address. No accounts or tracking.", cv.enabled) { app.covers.setEnabled(it) }
                        if (cv.enabled) SwitchRow("Wi-Fi only", "Wait for Wi-Fi instead of using mobile data.", cv.wifiOnly) { app.covers.setWifiOnly(it) }
                        when {
                            cv.running && cv.total > 0 -> Text("Looking for covers: ${cv.done + 1} of ${cv.total}…", style = MaterialTheme.typography.bodySmall)
                            cv.waitingForWifi -> Text(if (cv.wifiOnly) "Waiting for Wi-Fi." else "Waiting for a connection.", style = MaterialTheme.typography.bodySmall)
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { app.covers.refresh() }, enabled = !cv.running && !state.busy && state.folders.isNotEmpty(),
                                modifier = Modifier.focusOutline()) { Text("Refresh covers") }
                            OutlinedButton(onClick = { scope.launch { app.covers.clearCache(); coverRefresh++; snackbar.showSnackbar("Downloaded covers deleted. Your own pictures were kept.") } },
                                enabled = used > 0, modifier = Modifier.focusOutline()) {
                                Text("Clear cover cache" + if (used > 0) " (${android.text.format.Formatter.formatShortFileSize(context, used)})" else "")
                            }
                        }
                        HorizontalDivider()
                        Text("Your own pictures always come first: an image next to a game with the same name (Game.chd + Game.png), " +
                            "a cover.jpg in a game's own folder, or a \"covers\" folder inside your game folder. To pick one yourself, " +
                            "press and hold a game.", style = MaterialTheme.typography.bodySmall)
                        Text(
                            if (coversFolder == null) "You can also add a separate folder of covers — for example the one " +
                                "ES-DE downloads into (ES-DE/downloaded_media/saturn/covers)."
                            else "Also using covers from \"${coversFolderName ?: "your covers folder"}\".",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { coversPicker.launchSafely(context, null) }, modifier = Modifier.focusOutline()) {
                                Text(if (coversFolder == null) "Add covers folder…" else "Change…")
                            }
                            if (coversFolder != null) TextButton(onClick = { app.library.clearCoversFolder() }, modifier = Modifier.focusOutline()) {
                                Text("Remove")
                            }
                        }
                    }

                    Section("Picture and speed") {
                        val c by app.controls.state.collectAsStateWithLifecycle()
                        Text("3D resolution for new games", style = MaterialTheme.typography.labelLarge)
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            val all = com.quillandcell.orbitden.core.Resolution.entries
                            all.forEachIndexed { i, r ->
                                SegmentedButton(
                                    selected = c.resolution == r.name, onClick = { app.controls.update { it.copy(resolution = r.name) } },
                                    shape = SegmentedButtonDefaults.itemShape(i, all.size), modifier = Modifier.focusOutline(8),
                                ) { Text(r.label) }
                            }
                        }
                        Text("1× is the fastest. 2× and 4× sharpen 3D games and need a stronger phone. Each game can have its " +
                            "own setting in its menu.", style = MaterialTheme.typography.bodySmall)
                        Text("This console had two main processors and is one of the hardest to emulate. For full speed in 3D " +
                            "games we recommend a fast phone (Snapdragon 855 class or better). On slower phones, keep 1× and leave frame skip on.",
                            style = MaterialTheme.typography.bodySmall)
                    }

                    Section("Console BIOS (optional)") {
                        val active = state.bios.firstOrNull()
                        Text(
                            if (active == null) "Using the built-in replacement. Many games start with it, but not all."
                            else "Using your BIOS: ${active.model}.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text("If a game doesn't start or misbehaves, import a BIOS dumped from your own console (a 512 KB file). " +
                            "It is the most effective fix there is. Orbit Den doesn't include one and can't tell you where to get one.",
                            style = MaterialTheme.typography.bodySmall)
                        state.bios.forEach { b ->
                            ListItem(
                                headlineContent = { Text(b.model ?: b.fileName) },
                                supportingContent = { Text(if (b.recognized) "Matches a known good dump" else "Not on our list of known dumps; it may still work") },
                                trailingContent = { IconButton(modifier = Modifier.focusOutline(), onClick = { vm.deleteBios(b) }) { Icon(Icons.Filled.Delete, contentDescription = "Remove BIOS") } },
                            )
                        }
                        FilledTonalButton(modifier = Modifier.focusOutline(), onClick = { biosPicker.launchSafely(context, arrayOf("*/*")) }, enabled = !state.busy) { Text("Import your BIOS…") }
                    }

                    Section("ROM cartridge (optional)") {
                        var has by remember { mutableStateOf(app.paths.romCart.exists()) }
                        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                            if (uri != null) scope.launch { vm.importRomCart(uri, app.paths.romCart, context.contentResolver); has = app.paths.romCart.exists() }
                        }
                        Text("Two games came with a 2 MB ROM cartridge and need its dump as well as the disc. Import yours here, then set " +
                            "Cartridge to \"ROM cartridge\" in that game's menu. RAM cartridges need no file: Orbit Den adds them by itself.",
                            style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { picker.launchSafely(context, arrayOf("*/*")) }, modifier = Modifier.focusOutline()) {
                                Text(if (has) "Replace…" else "Import cartridge…")
                            }
                            if (has) TextButton(onClick = { app.paths.romCart.delete(); has = false }, modifier = Modifier.focusOutline()) { Text("Remove") }
                        }
                    }

                    Section("Launch from ES-DE, Daijisho, Beacon") {
                        Text("Frontends can start games straight into Orbit Den. Add Orbit Den as a custom emulator in your " +
                            "frontend with these details, and add the same game folder here in Orbit Den once.",
                            style = MaterialTheme.typography.bodySmall)
                        SelectionContainer {
                            Text("Package: ${context.packageName}\nActivity: com.quillandcell.orbitden.MainActivity\n" +
                                "Action: android.intent.action.VIEW\nData: the game file (ES-DE: %ROMSAF%)",
                                style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                        }
                        Text("When you exit a game started this way, you go straight back to your frontend.",
                            style = MaterialTheme.typography.bodySmall)
                    }

                    if (com.quillandcell.orbitden.ui.common.hasDenApps()) Section("More from the Den") {
                        com.quillandcell.orbitden.ui.common.DenSettingsRows(Modifier.fillMaxWidth())
                    }

                    Section("About") {
                        OutlinedButton(onClick = onOpenLicenses, modifier = Modifier.focusOutline().fillMaxWidth()) { Text("Open-source licenses") }
                        OutlinedButton(onClick = {
                            val i = android.content.Intent(android.content.Intent.ACTION_SENDTO,
                                android.net.Uri.parse("mailto:support@quillandcell.com?subject=" + android.net.Uri.encode("Orbit Den $version")))
                            runCatching { context.startActivity(i) }
                        }, modifier = Modifier.focusOutline().fillMaxWidth()) { Text("Contact support") }
                        OutlinedButton(onClick = {
                            runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse("https://quillandcell.com/orbitden/privacy/"))) }
                        }, modifier = Modifier.focusOutline().fillMaxWidth()) { Text("Privacy policy") }
                        Text("Orbit Den $version · Quill and Cell LLC", style = MaterialTheme.typography.bodySmall)
                        Text("No ads, no tracking, no accounts. The internet is used only for cover art, and only if you turn it on. " +
                            "No games, BIOS or box art are included — use your own legally obtained files.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            HorizontalDivider()
            content()
        }
    }
}

@Composable
private fun SwitchRow(title: String, text: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().focusOutline(12).toggleable(value = on, role = Role.Switch, onValueChange = onChange).padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(text, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = on, onCheckedChange = null)
    }
}

private fun connectedPadName(descriptor: String?): String? = descriptor?.let { d ->
    android.view.InputDevice.getDeviceIds().toList().mapNotNull { android.view.InputDevice.getDevice(it) }
        .firstOrNull { it.descriptor == d }?.name
}
