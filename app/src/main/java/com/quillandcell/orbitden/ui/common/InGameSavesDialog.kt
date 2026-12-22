package com.quillandcell.orbitden.ui.common

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.quillandcell.orbitden.data.InGameSaves
import com.quillandcell.orbitden.orbitDen
import kotlinx.coroutines.launch

/** Lists what games saved by themselves, with import from other emulators, export and delete. */
@Composable
fun InGameSavesDialog(onDismiss: () -> Unit, onMessage: (String) -> Unit) {
    val ctx = LocalContext.current
    val saves = ctx.orbitDen.inGameSaves
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var rows by remember { mutableStateOf<List<InGameSaves.Row>?>(null) }
    var deleting by remember { mutableStateOf<InGameSaves.Row?>(null) }
    LaunchedEffect(refresh) { rows = saves.list() }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            onMessage(saves.import(uri).fold({ n -> "Imported ${count(n)}." }, { it.message ?: "Import failed" }))
            refresh++
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) scope.launch {
            onMessage(saves.export(uri).fold({ n -> "Exported ${count(n)}." }, { it.message ?: "Export failed" }))
        }
    }

    val gone = deleting
    if (gone != null) AlertDialog(
        onDismissRequest = { deleting = null },
        title = { Text("Delete this save?") },
        text = { Text("${gone.name} (${gone.comment}) will be erased from the console's memory. Save states are not affected.") },
        confirmButton = {
            TextButton(modifier = Modifier.focusOutline(), onClick = {
                deleting = null
                scope.launch { if (!saves.delete(gone)) onMessage("Couldn't delete that save"); refresh++ }
            }) { Text("Delete") }
        },
        dismissButton = { TextButton(modifier = Modifier.focusOutline(), onClick = { deleting = null }) { Text("Keep") } },
    ) else AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("In-game saves") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("What games saved by themselves. They all share one large memory, so there is nothing to manage and " +
                    "it practically never fills up.", style = MaterialTheme.typography.bodySmall)
                val list = rows
                when {
                    list == null -> Text("Reading…", style = MaterialTheme.typography.bodyMedium)
                    list.isEmpty() -> Text("No saves yet.", style = MaterialTheme.typography.bodyMedium)
                    else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 260.dp)) {
                        items(list, key = { "${it.block}:${it.name}" }) { r ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(r.name, style = MaterialTheme.typography.bodyLarge)
                                    Text("${r.comment} · ${size(ctx, r.size)}", style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { deleting = r }, modifier = Modifier.focusOutline()) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Delete ${r.name}")
                                }
                            }
                        }
                    }
                }
                Text("Import reads .bin, .bkr and .srm memories from Yaba Sanshiro, RetroArch and Mednafen.",
                    style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { importer.launchSafely(ctx, arrayOf("*/*")) }, modifier = Modifier.weight(1f).focusOutline()) { Text("Import…") }
                    OutlinedButton(onClick = { exporter.launchSafely(ctx, "Orbit Den in-game saves.bin") }, enabled = !rows.isNullOrEmpty(),
                        modifier = Modifier.weight(1f).focusOutline()) { Text("Export…") }
                }
            }
        },
        confirmButton = { TextButton(modifier = Modifier.focusOutline(), onClick = onDismiss) { Text("Close") } },
    )
}

private fun count(n: Int) = "$n save" + if (n == 1) "" else "s"
private fun size(ctx: Context, bytes: Int) = android.text.format.Formatter.formatShortFileSize(ctx, bytes.toLong())
