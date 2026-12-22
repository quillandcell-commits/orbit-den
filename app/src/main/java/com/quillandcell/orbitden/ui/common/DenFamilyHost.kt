package com.quillandcell.orbitden.ui.common

import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.quillandcell.orbitden.den.DenFamily

/*
 * Hosts the shared "More from the Den" views (den/DenFamily.kt, identical in every Den app)
 * inside Orbit Den's Compose screens. DenFamily.kt itself stays untouched; Orbit Den-only
 * extras (theme colours, controller focus) live here.
 */

@Composable
private fun denStyle(onCard: Boolean = false): DenFamily.Style {
    val c = MaterialTheme.colorScheme
    return DenFamily.Style(
        // Home: same colour as Orbit Den's tiles. Settings rows sit inside a card, so they use the page colour.
        surface = (if (onCard) c.surface else c.surfaceContainerHighest).toArgb(),
        text = c.onSurface.toArgb(),
        textDim = c.onSurfaceVariant.toArgb(),
        accent = c.primary.toArgb(),
        onAccent = c.onPrimary.toArgb(),
    )
}

/** Home screen: the sister-app row. Nothing at all when there are no apps to show (release, before launch). */
@Composable
fun DenHomeSection(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    if (remember { DenFamily.visible(ctx).isEmpty() }) return
    val style = denStyle()
    val ring = MaterialTheme.colorScheme.primary.toArgb()
    AndroidView(
        modifier = modifier,
        factory = { c -> (DenFamily.homeSection(c, style) ?: View(c)).also { controllerFriendly(it, ring, 18) } },
    )
}

/** True when Settings should show its "More from the Den" section. */
@Composable
fun hasDenApps(): Boolean {
    val ctx = LocalContext.current
    return remember { DenFamily.visible(ctx).isNotEmpty() }
}

/** Settings: one row per sister app. */
@Composable
fun DenSettingsRows(modifier: Modifier = Modifier) {
    val style = denStyle(onCard = true)
    val ring = MaterialTheme.colorScheme.primary.toArgb()
    AndroidView(
        modifier = modifier,
        factory = { c ->
            LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                DenFamily.settingsRows(c, style).forEach { addView(it) }
                controllerFriendly(this, ring, 14)
            }
        },
    )
}

/** Makes every tappable card reachable with the D-pad, with a focus ring like the rest of Orbit Den. */
private fun controllerFriendly(v: View, ringColor: Int, radiusDp: Int) {
    if (v.isClickable) {
        v.isFocusable = true
        val d = v.resources.displayMetrics.density
        v.foreground = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
                setStroke((3 * d).toInt(), ringColor); cornerRadius = radiusDp * d
            })
        }
    }
    if (v is ViewGroup) for (i in 0 until v.childCount) controllerFriendly(v.getChildAt(i), ringColor, radiusDp)
}
