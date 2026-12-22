package com.quillandcell.orbitden.ui.player

import androidx.compose.runtime.remember
import com.quillandcell.orbitden.ui.common.InitialFocus
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import com.quillandcell.orbitden.ui.common.focusOutline
import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.quillandcell.orbitden.data.db.SaveStateEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Grid of save slots with screenshot thumbnails. Slot 0 = automatic "where you left off". */
@Composable
fun SaveStatesSheet(state: PlayerUiState, vm: PlayerViewModel) {
    val newFocus = remember { FocusRequester() }
    InitialFocus(newFocus)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Save states", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            FilledTonalButton(modifier = Modifier.focusOutline().focusRequester(newFocus), onClick = { vm.saveToSlot(null) }, enabled = !state.busy) { Text("+ New save") }
        }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (!state.isPro) Text("Free: 1 save slot plus the automatic save. Pro unlocks unlimited slots.",
            style = MaterialTheme.typography.bodySmall)
        if (state.states.isEmpty()) {
            Text("No saves yet. Tap \"New save\" to snapshot this exact moment.", style = MaterialTheme.typography.bodyMedium)
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(160.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.heightIn(max = 520.dp),
        ) {
            items(state.states, key = { it.id }) { st ->
                SlotCard(st, busy = state.busy,
                    onLoad = { vm.loadState(st) },
                    onOverwrite = { vm.saveToSlot(st.slot) },
                    onDelete = { vm.deleteState(st) })
            }
        }
        TextButton(onClick = vm::closeStates, modifier = Modifier.focusOutline().align(Alignment.End)) { Text("Back to game") }
    }
}

@Composable
private fun SlotCard(st: SaveStateEntity, busy: Boolean, onLoad: () -> Unit, onOverwrite: () -> Unit, onDelete: () -> Unit) {
    val thumb by produceState<ImageBitmap?>(null, st.thumbnailPath, st.createdAt) {
        value = withContext(Dispatchers.IO) { st.thumbnailPath?.let { BitmapFactory.decodeFile(it)?.asImageBitmap() } }
    }
    Card {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).background(Color.Black)) {
                thumb?.let { Image(it, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
            }
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (st.slot == 0) "Auto-save" else "Slot ${st.slot}", style = MaterialTheme.typography.titleSmall)
                Text((if (System.currentTimeMillis() - st.createdAt < DateUtils.MINUTE_IN_MILLIS) "Just now"
                    else DateUtils.getRelativeTimeSpanString(st.createdAt).toString()) + " · disc ${st.discNumber}",
                    style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(modifier = Modifier.focusOutline(), onClick = onLoad, enabled = !busy) { Text("Load") }
                    if (st.slot != 0) OutlinedButton(modifier = Modifier.focusOutline(), onClick = onOverwrite, enabled = !busy) { Text("Save") }
                }
                TextButton(modifier = Modifier.focusOutline(), onClick = onDelete, enabled = !busy) { Text("Delete") }
            }
        }
    }
}
