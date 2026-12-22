package com.quillandcell.orbitden.ui.player

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.quillandcell.orbitden.data.db.CheatEntity
import com.quillandcell.orbitden.domain.CheatCode
import com.quillandcell.orbitden.ui.common.InitialFocus
import com.quillandcell.orbitden.ui.common.focusOutline
import com.quillandcell.orbitden.ui.common.launchSafely

/** This game's Action Replay codes: switch on/off live, add, edit, import .cht. */
@Composable
fun CheatsSheet(state: PlayerUiState, vm: PlayerViewModel) {
    val ctx = LocalContext.current
    var editing by remember { mutableStateOf<CheatEntity?>(null) }
    var adding by remember { mutableStateOf(false) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importCheats) }
    val addFocus = remember { FocusRequester() }
    InitialFocus(addFocus)
    val on = state.cheats.count { it.enabled }

    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Cheats", style = MaterialTheme.typography.titleLarge)
        Text(
            if (!state.cheatsSupported) "Cheats aren't available in this build of the emulator core."
            else "Action Replay codes. They apply as soon as you switch them on. Codes change game " +
                "memory, so if one causes trouble, switch it off and load a save state from before you used it.",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { adding = true }, modifier = Modifier.focusOutline().focusRequester(addFocus)) { Text("Add code") }
            OutlinedButton(onClick = { importer.launchSafely(ctx, arrayOf("*/*")) }, modifier = Modifier.focusOutline()) { Text("Import .cht…") }
            if (on > 0) TextButton(onClick = vm::disableAllCheats, modifier = Modifier.focusOutline()) { Text("All off") }
        }
        if (state.cheats.isEmpty()) {
            Text("No cheats yet. Add a code, or import a RetroArch .cht file for this game.",
                style = MaterialTheme.typography.bodyMedium)
        }
        LazyColumn(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(state.cheats, key = { it.id }) { c ->
                Row(
                    Modifier.fillMaxWidth().focusOutline(12)
                        .toggleable(value = c.enabled, role = Role.Switch, onValueChange = { vm.toggleCheat(c, it) })
                        .padding(start = 8.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(c.description, style = MaterialTheme.typography.bodyLarge)
                        Text(c.code.replace("+", "  "), style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    }
                    Switch(checked = c.enabled, onCheckedChange = null)
                    IconButton(onClick = { editing = c }, modifier = Modifier.focusOutline()) {
                        Icon(Icons.Filled.Edit, contentDescription = "Edit ${c.description}")
                    }
                    IconButton(onClick = { vm.deleteCheat(c) }, modifier = Modifier.focusOutline()) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete ${c.description}")
                    }
                }
            }
        }
        TextButton(onClick = vm::closeCheats, modifier = Modifier.align(Alignment.End).focusOutline()) { Text("Back to game") }
    }

    if (adding) CheatDialog(null, onDismiss = { adding = false }) { d, code, done -> vm.addCheat(d, code, done) }
    editing?.let { c -> CheatDialog(c, onDismiss = { editing = null }) { d, code, done -> vm.updateCheat(c, d, code, done) } }
}

@Composable
private fun CheatDialog(
    existing: CheatEntity?,
    onDismiss: () -> Unit,
    onSave: (description: String, code: String, done: (String?) -> Unit) -> Unit,
) {
    var description by remember { mutableStateOf(existing?.description ?: "") }
    var code by remember { mutableStateOf(existing?.code?.let(CheatCode::pretty) ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add cheat" else "Edit cheat") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = description, onValueChange = { description = it }, singleLine = true,
                    label = { Text("Name (e.g. Infinite HP)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = code, onValueChange = { code = it; error = null }, minLines = 3,
                    label = { Text("Code") }, placeholder = { Text("8009D260 FFFF") },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                    isError = error != null, supportingText = { error?.let { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("One line per code part: 8 digits, a space, 4 digits.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(description, code) { e -> if (e == null) onDismiss() else error = e } },
                modifier = Modifier.focusOutline()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.focusOutline()) { Text("Cancel") } },
    )
}
