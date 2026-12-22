package com.quillandcell.orbitden.ui.library

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quillandcell.orbitden.data.CoverDownloads
import com.quillandcell.orbitden.ui.common.InitialFocus
import com.quillandcell.orbitden.ui.common.focusOutline

/** Asked once, on the first start. Nothing is downloaded before the answer. */
@Composable
fun CoverPrompt(covers: CoverDownloads) {
    val state by covers.state.collectAsStateWithLifecycle()
    if (state.asked) return
    val yes = remember { FocusRequester() }
    InitialFocus(yes)
    AlertDialog(
        onDismissRequest = { },   // a choice is needed; Settings can change it at any time
        title = { Text("Download cover art for your games?") },
        text = { Text("Only game names are sent, to fetch images. No accounts or tracking.\n\nYou can change this in Settings.") },
        confirmButton = { Button(onClick = { covers.answerPrompt(true) }, modifier = Modifier.focusOutline(28).focusRequester(yes)) { Text("Yes") } },
        dismissButton = { TextButton(onClick = { covers.answerPrompt(false) }, modifier = Modifier.focusOutline(28)) { Text("No thanks") } },
    )
}
