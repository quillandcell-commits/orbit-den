package com.quillandcell.orbitden.ui.library

import android.graphics.BitmapFactory
import android.text.format.DateUtils
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quillandcell.orbitden.data.db.GameWithDiscs
import com.quillandcell.orbitden.domain.CoverIndex
import com.quillandcell.orbitden.domain.Playtime
import com.quillandcell.orbitden.ui.common.Pad
import com.quillandcell.orbitden.ui.common.focusOutline
import com.quillandcell.orbitden.ui.common.onControllerButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One game in the grid (and in the "recently played" rows): its cover, title and play time. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GameTile(g: GameWithDiscs, onPlay: () -> Unit, onLongPress: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        modifier.focusOutline(12)
            .onControllerButton(Pad.Y, onLongPress)   // Y = Game options, the controller's long-press
            .combinedClickable(onClick = onPlay, onClickLabel = "Play", onLongClick = onLongPress, onLongClickLabel = "Game options"),
    ) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))) {
                GameCover(g)
                if (g.game.discCount > 1) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.55f), shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                    ) {
                        Text("${g.game.discCount} discs", color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
                if (g.game.favorite) Star(Modifier.align(Alignment.TopEnd).padding(6.dp))
            }
            // Always room for a two-line title, so the tiles of a row line up.
            val textHeight = with(LocalDensity.current) { 58.sp.toDp() } + 20.dp
            Column(Modifier.heightIn(min = textHeight).padding(10.dp)) {
                Text(g.game.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                val played = Playtime.format(g.game.playTimeSec)
                Text(listOf(formatName(g), played).filter { it.isNotEmpty() }.joinToString(" · "), maxLines = 1,
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** One game in the list: small cover, title, file type and when it was last played. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GameRow(g: GameWithDiscs, onPlay: () -> Unit, onLongPress: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        modifier.fillMaxWidth().focusOutline(12)
            .onControllerButton(Pad.Y, onLongPress)
            .combinedClickable(onClick = onPlay, onClickLabel = "Play", onLongClick = onLongPress, onLongClickLabel = "Game options"),
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.width(54.dp).aspectRatio(3f / 4f).clip(RoundedCornerShape(8.dp))) { GameCover(g, small = true) }
            Column(Modifier.weight(1f)) {
                Text(g.game.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Text(listOf(formatName(g), if (g.game.discCount > 1) "${g.game.discCount} discs" else "", Playtime.format(g.game.playTimeSec))
                    .filter { it.isNotEmpty() }.joinToString(" · "), maxLines = 1, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(lastPlayed(g.game.lastPlayedAt), maxLines = 1, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (g.game.favorite) Star(Modifier.padding(end = 6.dp))
        }
    }
}

@Composable
private fun Star(modifier: Modifier) =
    Icon(Icons.Filled.Star, contentDescription = "Favourite", tint = Color(0xFFFFC94D), modifier = modifier)

private fun formatName(g: GameWithDiscs): String =
    g.orderedDiscs.firstOrNull()?.format?.let { if (it == "SEVEN_ZIP") "7Z" else it }.orEmpty()

private fun lastPlayed(at: Long?): String {
    if (at == null) return "Not played yet"
    val now = System.currentTimeMillis()
    return "Played " + if (now - at < DateUtils.MINUTE_IN_MILLIS) "just now"
        else DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString().replaceFirstChar { it.lowercase() }
}

/** The game's picture, or a drawn tile with its title when there is none (or its file is gone). */
@Composable
fun GameCover(g: GameWithDiscs, small: Boolean = false) {
    val cover = coverState(g.game.coverPath)
    val p = palette(g.game.title)
    when (cover) {
        is Cover.Shown -> Box(Modifier.fillMaxSize().background(Color.Black)) {
            // Boxes are shown whole, in front of a dimmed copy of themselves; wide pictures (gameplay) fill the tile.
            val wide = cover.image.width > cover.image.height * 1.15f
            if (!wide) Image(cover.image, contentDescription = null, contentScale = ContentScale.Crop, alpha = 0.45f,
                modifier = Modifier.fillMaxSize().scale(1.25f).blur(14.dp))   // blur: Android 12 and up
            Image(cover.image, contentDescription = null, contentScale = if (wide) ContentScale.Crop else ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
        Cover.Loading -> Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(p.first, p.second))))
        Cover.None -> DrawnCover(g.game.title, small)
    }
}

// The app icon's teal, amber and coral, in pairs that keep white text readable.
private val PALETTES = listOf(
    Color(0xFF1C6B62) to Color(0xFF0B2B2A), Color(0xFF8A5316) to Color(0xFF2E1A0C), Color(0xFF9A4636) to Color(0xFF33141A),
    Color(0xFF2B5C7E) to Color(0xFF0E2233), Color(0xFF4C5A2C) to Color(0xFF192110), Color(0xFF5B4A7D) to Color(0xFF1D1833),
)
private fun palette(title: String) = PALETTES[(title.lowercase().hashCode() and 0x7fffffff) % PALETTES.size]

@Composable
private fun DrawnCover(title: String, small: Boolean) {
    val seed = title.lowercase().hashCode() and 0x7fffffff
    val (top, bottom) = palette(title)
    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(top, bottom)))) {
        val w = maxWidth
        Canvas(Modifier.fillMaxSize()) {
            // A little planet with orbits, placed differently for every title.
            val c = Offset(size.width * (0.62f + (seed % 5) * 0.06f), size.height * (0.17f + (seed / 5 % 4) * 0.03f))
            val r = size.width * 0.13f
            val line = Stroke(width = size.width * 0.008f)
            rotate(-24f + seed / 20 % 4 * 14f, c) {
                for (k in 2..5) drawOval(Color.White.copy(alpha = 0.16f - k * 0.02f), Offset(c.x - r * k * 1.05f, c.y - r * k * 0.42f), Size(r * k * 2.1f, r * k * 0.84f), style = line)
            }
            drawCircle(Color(0xFFE9A531), r, c)
            drawCircle(Color.White.copy(alpha = 0.22f), r * 0.55f, Offset(c.x - r * 0.3f, c.y - r * 0.3f))
        }
        val shown = CoverIndex.displayTitle(title)
        if (small) {
            Text(initials(shown), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp))
        } else {
            val longest = shown.split(' ').maxOf { it.length }.coerceAtLeast(1)
            // Big for short titles, and small enough that the longest word fits on one line.
            val sp = (w.value * when { shown.length <= 14 -> 0.150f; shown.length <= 28 -> 0.122f; else -> 0.098f })
                .coerceAtMost(w.value * 0.88f / (longest * 0.64f)).coerceAtLeast(9f)
            Text(shown, color = Color.White, fontSize = sp.sp, lineHeight = (sp * 1.12f).sp, fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center, maxLines = 5, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.Center).padding(start = 8.dp, end = 8.dp, top = w * 0.32f))
        }
    }
}

private sealed interface Cover {
    data object None : Cover
    data object Loading : Cover
    data class Shown(val image: ImageBitmap) : Cover
}

/** Decoded covers, so scrolling back doesn't decode (and flash) again. */
private object CoverCache : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 6).coerceAtMost(96L shl 20).toInt()) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
}

@Composable
private fun coverState(path: String?): Cover {
    val start = path?.let { p -> CoverCache.get(p)?.let { Cover.Shown(it) } ?: Cover.Loading } ?: Cover.None
    val state by produceState(start, path) {
        value = start
        if (start == Cover.Loading) value = withContext(Dispatchers.IO) {
            BitmapFactory.decodeFile(path)?.asImageBitmap()?.let { CoverCache.put(path!!, it); Cover.Shown(it) } ?: Cover.None
        }
    }
    return state
}

/** Decodes a cover image off the main thread (small, already downscaled when it was stored). */
@Composable
fun rememberCover(path: String?): ImageBitmap? = (coverState(path) as? Cover.Shown)?.image

private fun initials(title: String): String =
    title.split(Regex("""[\s:\-_]+""")).filter { it.isNotBlank() && it[0].isLetterOrDigit() }
        .take(2).joinToString("") { it.take(1).uppercase() }.ifEmpty { "?" }
