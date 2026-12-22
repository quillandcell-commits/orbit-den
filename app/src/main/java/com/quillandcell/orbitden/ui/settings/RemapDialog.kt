package com.quillandcell.orbitden.ui.settings

import com.quillandcell.orbitden.ui.common.InitialFocus
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import com.quillandcell.orbitden.ui.common.focusOutline
import android.view.KeyEvent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.quillandcell.orbitden.core.PadButtons
import com.quillandcell.orbitden.input.Controls
import com.quillandcell.orbitden.input.GamepadInput

/** The console's buttons the player can move. */
private val PAD_BUTTONS = listOf(
    PadButtons.A to "A", PadButtons.B to "B", PadButtons.C to "C",
    PadButtons.X to "X", PadButtons.Y to "Y", PadButtons.Z to "Z",
    PadButtons.L to "L", PadButtons.R to "R", PadButtons.START to "Start", PadButtons.SELECT to "Hotkey (hold)",
)

/** Controller keys that currently produce [bit] with these settings. */
private fun keysFor(bit: Int, c: Controls): List<Int> =
    (GamepadInput.REMAPPABLE.toList() + c.keyMap.keys).distinct().filter { GamepadInput.mapKey(it, c) == bit }

/**
 * Tap a game button, then press the controller button you want for it. The two swap, so
 * nothing is left unmapped by accident. Analog triggers always work as L and R.
 */
@Composable
fun RemapDialog(controls: Controls, onChange: (Map<Int, Int>) -> Unit, onDismiss: () -> Unit) {
    var listeningFor by remember { mutableStateOf<Int?>(null) }
    val current by androidx.compose.runtime.rememberUpdatedState(controls)

    // The dialog is its own window, so the controller's keys come to it (not to MainActivity's
    // GamepadRouter). While listening, the list holds focus and catches the next button press.
    val listFocus = remember { FocusRequester() }
    val firstRow = remember { FocusRequester() }
    InitialFocus(firstRow)
    LaunchedEffect(listeningFor) { if (listeningFor != null) runCatching { listFocus.requestFocus() } }
    val capture: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = capture@{ ke ->
        val target = listeningFor ?: return@capture false
        val e = ke.nativeKeyEvent
        if (e.keyCode == KeyEvent.KEYCODE_BACK || e.keyCode == KeyEvent.KEYCODE_BUTTON_MODE ||
            e.keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (e.action == KeyEvent.ACTION_UP) listeningFor = null
            return@capture true
        }
        if (!GamepadInput.isRemappable(e.keyCode)) return@capture true   // swallow D-pad etc. while listening
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
            val c = current
            val pressed = e.keyCode
            val oldKey = keysFor(target, c).firstOrNull()
            val pressedWas = GamepadInput.mapKey(pressed, c)
            val next = c.keyMap.toMutableMap()
            next[pressed] = target
            if (oldKey != null && oldKey != pressed) next[oldKey] = pressedWas   // swap
            onChange(next)
            listeningFor = null
        }
        true
    }

    AlertDialog(
        onDismissRequest = { if (listeningFor == null) onDismiss() else listeningFor = null },
        title = { Text("Remap controller buttons") },
        text = {
            Column(
                Modifier.focusRequester(listFocus).focusable().onPreviewKeyEvent(capture)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    if (listeningFor != null) "Press a button on your controller… (Back to cancel)"
                    else "Tap a game button, then press the controller button you want for it. The two swap places.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (listeningFor != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PAD_BUTTONS.forEachIndexed { i, (bit, name) ->
                    val keys = keysFor(bit, controls)
                    val label = if (keys.isEmpty()) "Not set" else keys.joinToString(" / ") { GamepadInput.keyName(it) }
                    val waiting = listeningFor == bit
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .then(if (i == 0) Modifier.focusRequester(firstRow) else Modifier)
                            .focusOutline(8)
                            .clickable(role = Role.Button, onClickLabel = "Change") { listeningFor = bit }
                            .semantics { stateDescription = if (waiting) "Waiting for a button" else "Mapped to $label" }
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Text(if (waiting) "Press…" else label, style = MaterialTheme.typography.bodyMedium,
                            color = if (waiting) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = { TextButton(modifier = Modifier.focusOutline(), onClick = onDismiss) { Text("Done") } },
        dismissButton = { TextButton(modifier = Modifier.focusOutline(), onClick = { listeningFor = null; onChange(emptyMap()) }) { Text("Reset") } },
    )
}
