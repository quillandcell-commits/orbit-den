package com.quillandcell.orbitden.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quillandcell.orbitden.core.PadButtons
import com.quillandcell.orbitden.input.ControlGroup
import com.quillandcell.orbitden.input.Controls
import com.quillandcell.orbitden.input.ExtraButton
import com.quillandcell.orbitden.input.PadGeometry
import com.quillandcell.orbitden.input.PadState
import kotlin.math.hypot

// ---- layout ------------------------------------------------------------------------------

private sealed interface Ctl {
    val group: ControlGroup
    val center: Offset
    data class Dpad(override val center: Offset, val radius: Float) : Ctl { override val group = ControlGroup.DPAD }
    data class Face(override val center: Offset, val spacing: Float, val btnRadius: Float, val hit: Float) : Ctl {
        override val group = ControlGroup.FACE
    }
    data class Stick(override val group: ControlGroup, override val center: Offset, val radius: Float, val knob: Float) : Ctl
    data class Button(override val group: ControlGroup, override val center: Offset, val size: Size, val bit: Int,
                      val label: String, val pad: Float) : Ctl {
        fun hit(p: Offset) = p.x in center.x - size.width / 2 - pad..center.x + size.width / 2 + pad &&
            p.y in center.y - size.height / 2 - pad..center.y + size.height / 2 + pad
    }
}

private data class Layout(val controls: List<Ctl>) {
    fun groupAt(p: Offset): ControlGroup? = controls.minByOrNull { (it.center - p).getDistance() }
        ?.takeIf { (it.center - p).getDistance() < groupRadius(it) * 1.3f }?.group
    private fun groupRadius(c: Ctl) = when (c) {
        is Ctl.Dpad -> c.radius; is Ctl.Face -> c.spacing + c.btnRadius; is Ctl.Stick -> c.radius
        is Ctl.Button -> maxOf(c.size.width, c.size.height)
    }
}

/** Anchor = fraction of the area + dp offset; then the user's own offset is added. */
private data class Anchor(val fx: Float, val fy: Float, val ox: Float, val oy: Float)

private fun anchors(landscape: Boolean): Map<ControlGroup, Anchor> = if (landscape) mapOf(
    ControlGroup.DPAD to Anchor(0f, 1f, 112f, -150f),
    ControlGroup.LSTICK to Anchor(0f, 1f, 232f, -68f),
    ControlGroup.FACE to Anchor(1f, 1f, -118f, -128f),
    ControlGroup.LSHOULDER to Anchor(0f, 0f, 78f, 78f),
    ControlGroup.RSHOULDER to Anchor(1f, 0f, -78f, 78f),
    ControlGroup.START to Anchor(0.5f, 1f, 0f, -26f),
    // Top row, just inside R: clear of the shoulders, face buttons and menu at 0.7x..1.4x.
    ControlGroup.EXTRA to Anchor(1f, 0f, -190f, 78f),
) else mapOf(
    ControlGroup.DPAD to Anchor(0f, 0.5f, 96f, 14f),
    ControlGroup.FACE to Anchor(1f, 0.5f, -96f, 20f),
    ControlGroup.LSTICK to Anchor(0f, 1f, 96f, -66f),
    ControlGroup.LSHOULDER to Anchor(0f, 0f, 64f, 36f),
    ControlGroup.RSHOULDER to Anchor(1f, 0f, -64f, 36f),
    ControlGroup.START to Anchor(0.5f, 1f, 0f, -40f),
    ControlGroup.EXTRA to Anchor(0.5f, 0f, 0f, 36f),
)

private fun buildLayout(w: Float, h: Float, d: Density, c: Controls, landscape: Boolean, analog: Boolean): Layout {
    // Portrait: never so large that the D-pad and the six buttons overlap on a narrow phone.
    val s = if (landscape) c.scale else minOf(c.scale, maxOf(0.7f, w / d.density / PORTRAIT_WIDTH_AT_1X))
    fun dp(v: Float) = v * s * d.density          // scaled control geometry
    fun rawDp(v: Float) = v * d.density           // user offsets are not scaled
    fun pos(g: ControlGroup): Offset {
        val a = anchors(landscape).getValue(g)
        val (ux, uy) = c.offset(landscape, g)
        return Offset(w * a.fx + dp(a.ox) + rawDp(ux), h * a.fy + dp(a.oy) + rawDp(uy))
    }
    val out = mutableListOf<Ctl>()
    out += Ctl.Dpad(pos(ControlGroup.DPAD), dp(66f))
    out += Ctl.Face(pos(ControlGroup.FACE), dp(54f), dp(24f), dp(30f))
    if (analog) out += Ctl.Stick(ControlGroup.LSTICK, pos(ControlGroup.LSTICK), dp(50f), dp(24f))
    val shoulder = Size(dp(84f), dp(38f))
    out += Ctl.Button(ControlGroup.LSHOULDER, pos(ControlGroup.LSHOULDER), shoulder, PadButtons.L, "L", dp(6f))
    out += Ctl.Button(ControlGroup.RSHOULDER, pos(ControlGroup.RSHOULDER), shoulder, PadButtons.R, "R", dp(6f))
    out += Ctl.Button(ControlGroup.START, pos(ControlGroup.START), Size(dp(72f), dp(28f)), PadButtons.START, "START", dp(8f))
    if (c.extraButton != ExtraButton.OFF) {
        out += Ctl.Button(ControlGroup.EXTRA, pos(ControlGroup.EXTRA), Size(dp(76f), dp(32f)), EXTRA_BIT,
            c.extraButton.label, dp(6f))
    }
    // Never (partly) off the screen, whatever was dragged there or on whichever screen it was saved.
    return Layout(out.map { it.inside(w, h) })
}

private const val PORTRAIT_WIDTH_AT_1X = 340f

private fun Ctl.halfSize(): Size = when (this) {
    is Ctl.Dpad -> Size(radius, radius)
    is Ctl.Face -> Size(spacing + btnRadius, spacing * 0.61f + btnRadius)
    is Ctl.Stick -> Size(radius, radius)
    is Ctl.Button -> Size(size.width / 2, size.height / 2)
}

private fun Ctl.inside(w: Float, h: Float): Ctl {
    val e = halfSize()
    val c = Offset(center.x.coerceIn(minOf(e.width, w / 2), maxOf(w - e.width, w / 2)),
        center.y.coerceIn(minOf(e.height, h / 2), maxOf(h - e.height, h / 2)))
    return when (this) {
        is Ctl.Dpad -> copy(center = c); is Ctl.Face -> copy(center = c)
        is Ctl.Stick -> copy(center = c); is Ctl.Button -> copy(center = c)
    }
}


private const val EXTRA_BIT = 1 shl 29    // overlay-only: the combo / turbo button, expanded below

// ---- composable --------------------------------------------------------------------------

/**
 * The on-screen six-button pad (plus the analog stick for the 3D pad). All pointers are handled together, so you can slide
 * from button to button, roll a thumb across two face buttons, hold a shoulder while
 * steering, and grab a stick anywhere on its base.
 */
@Composable
fun TouchController(
    controls: Controls,
    landscape: Boolean,
    analog: Boolean,
    editing: Boolean,
    onState: (PadState) -> Unit,
    onHaptic: () -> Unit,
    onMoveGroup: (ControlGroup, Float, Float) -> Unit,
    onMoveFinished: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val localDensity = LocalDensity.current
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val layout = remember(w, h, controls, landscape, analog, localDensity) {
            buildLayout(w, h, localDensity, controls, landscape, analog)
        }
        val currentLayout by rememberUpdatedState(layout)
        val currentEditing by rememberUpdatedState(editing)
        val currentExtra by rememberUpdatedState(controls.extraButton)
        val cb by rememberUpdatedState(Callbacks(onState, onHaptic, onMoveGroup, onMoveFinished, controls.haptics))

        // Leaving composition mid-touch (rotation, overlay auto-hidden when a controller connects)
        // cancels pointerInput without a final event: release everything explicitly.
        DisposableEffect(Unit) { onDispose { cb.onState(PadState()) } }

        var pressed by remember { mutableIntStateOf(0) }
        var knobs by remember { mutableStateOf(mapOf<ControlGroup, Offset>()) }

        Canvas(
            Modifier.fillMaxSize().pointerInput(Unit) {
                val pointers = HashMap<PointerId, Touch>()
                var lastSent = PadState()
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent()
                        val lay = currentLayout
                        for (c in ev.changes) {
                            if (c.changedToDown()) {
                                val stick = lay.controls.filterIsInstance<Ctl.Stick>()
                                    .firstOrNull { (it.center - c.position).getDistance() <= it.radius * 1.25f }?.group
                                pointers[c.id] = Touch(c.position, stick, if (currentEditing) lay.groupAt(c.position) else null)
                            } else if (c.pressed) {
                                val t = pointers[c.id]
                                if (t != null) {
                                    if (currentEditing && t.editGroup != null) {
                                        val raw = c.position - t.pos
                                        // stop at the edge, so the stored position never drifts off-screen
                                        val delta = lay.controls.firstOrNull { it.group == t.editGroup }?.let { g ->
                                            val e = g.halfSize()
                                            Offset(raw.x.coerceIn(minOf(0f, e.width - g.center.x), maxOf(0f, size.width - e.width - g.center.x)),
                                                raw.y.coerceIn(minOf(0f, e.height - g.center.y), maxOf(0f, size.height - e.height - g.center.y)))
                                        } ?: raw
                                        cb.onMoveGroup(t.editGroup, delta.x / localDensity.density, delta.y / localDensity.density)
                                    }
                                    t.pos = c.position
                                }
                            }
                            if (!c.pressed) {
                                val t = pointers.remove(c.id)
                                if (t?.editGroup != null) cb.onMoveFinished()   // drag ended: persist once
                            }
                            c.consume()
                        }
                        if (currentEditing) { if (lastSent != PadState()) { lastSent = PadState(); cb.onState(lastSent) }; pressed = 0; continue }

                        // ---- evaluate every live pointer against the layout ----
                        var mask = 0
                        val knobOut = HashMap<ControlGroup, Offset>()
                        var left = 0 to 0
                        for (t in pointers.values) {
                            if (t.stick != null) {
                                val st = lay.controls.filterIsInstance<Ctl.Stick>().firstOrNull { it.group == t.stick } ?: continue
                                val d = t.pos - st.center
                                val v = PadGeometry.stickValue(d.x, d.y, st.radius)
                                left = v
                                knobOut[t.stick] = Offset(v.first / 32767f * st.radius, v.second / 32767f * st.radius)
                                continue
                            }
                            for (ctl in lay.controls) {
                                mask = mask or when (ctl) {
                                    is Ctl.Dpad -> {
                                        val d = t.pos - ctl.center
                                        if (d.getDistance() <= ctl.radius * 1.3f) PadGeometry.dpadMask(d.x, d.y, ctl.radius) else 0
                                    }
                                    is Ctl.Face -> {
                                        val d = t.pos - ctl.center
                                        PadGeometry.faceMask(d.x, d.y, ctl.spacing, ctl.hit)
                                    }
                                    is Ctl.Button -> if (ctl.hit(t.pos)) ctl.bit else 0
                                    is Ctl.Stick -> 0
                                }
                            }
                        }
                        val newly = mask and pressed.inv()
                        if (newly != 0 && cb.haptics) cb.onHaptic()
                        pressed = mask
                        knobs = knobOut
                        var buttons = mask and EXTRA_BIT.inv()
                        var turbo = 0
                        if (mask and EXTRA_BIT != 0) {
                            val x = currentExtra
                            if (x.turbo) turbo = x.mask else buttons = buttons or x.mask
                        }
                        val state = PadState(buttons, left.first, left.second, turbo = turbo)
                        if (state != lastSent) { lastSent = state; cb.onState(state) }
                    }
                }
            }
        ) {
            val alpha = controls.opacity
            for (ctl in layout.controls) drawControl(ctl, pressed, knobs, alpha, editing, measurer)
        }
    }
}

private class Touch(var pos: Offset, val stick: ControlGroup?, val editGroup: ControlGroup?)

private data class Callbacks(
    val onState: (PadState) -> Unit,
    val onHaptic: () -> Unit,
    val onMoveGroup: (ControlGroup, Float, Float) -> Unit,
    val onMoveFinished: () -> Unit,
    val haptics: Boolean,
)

// ---- drawing ------------------------------------------------------------------------------

private fun DrawScope.drawControl(
    ctl: Ctl, pressed: Int, knobs: Map<ControlGroup, Offset>, alpha: Float, editing: Boolean,
    measurer: androidx.compose.ui.text.TextMeasurer,
) {
    val base = Color.White.copy(alpha = 0.16f * alpha / 0.6f)
    val line = Color.White.copy(alpha = (0.75f * alpha / 0.6f).coerceAtMost(1f))
    val hot = Color.White.copy(alpha = (0.55f * alpha / 0.6f).coerceAtMost(0.9f))
    val stroke = Stroke(width = 2.dp.toPx())
    if (editing) {
        drawCircle(Color(0xFF9FC6FF).copy(alpha = 0.35f), radius = 10.dp.toPx(), center = ctl.center)
    }
    when (ctl) {
        is Ctl.Dpad -> {
            val r = ctl.radius
            drawCircle(base, r, ctl.center)
            val arm = r * 0.36f
            val dirs = listOf(PadButtons.UP to Offset(0f, -1f), PadButtons.DOWN to Offset(0f, 1f),
                PadButtons.LEFT to Offset(-1f, 0f), PadButtons.RIGHT to Offset(1f, 0f))
            for ((bit, v) in dirs) {
                val c = ctl.center + v * (r * 0.52f)
                val sz = if (v.x == 0f) Size(arm * 1.25f, r * 0.62f) else Size(r * 0.62f, arm * 1.25f)
                drawRoundRect(if (pressed and bit != 0) hot else base, c - Offset(sz.width / 2, sz.height / 2), sz,
                    CornerRadius(6.dp.toPx()))
                // arrow
                val tip = ctl.center + v * (r * 0.78f)
                val back = ctl.center + v * (r * 0.58f)
                val perp = Offset(-v.y, v.x) * (r * 0.12f)
                drawPath(Path().apply { moveTo(tip.x, tip.y); lineTo(back.x + perp.x, back.y + perp.y); lineTo(back.x - perp.x, back.y - perp.y); close() }, line)
            }
            drawCircle(line, r, ctl.center, style = stroke)
        }
        is Ctl.Face -> {
            for ((bit, fx, fy) in PadGeometry.FACE_LAYOUT) {
                val c = ctl.center + Offset(fx, fy) * ctl.spacing
                val on = pressed and bit != 0
                drawCircle(if (on) hot else base, ctl.btnRadius, c)
                drawCircle(line, ctl.btnRadius, c, style = stroke)
                drawFaceLabel(bit, c, line, measurer)
            }
        }
        is Ctl.Stick -> {
            drawCircle(base, ctl.radius, ctl.center)
            drawCircle(line, ctl.radius, ctl.center, style = Stroke(1.5f.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f.dp.toPx(), 6f.dp.toPx()))))
            val k = ctl.center + (knobs[ctl.group] ?: Offset.Zero)
            drawCircle(hot, ctl.knob, k)
            drawCircle(line, ctl.knob, k, style = stroke)
        }
        is Ctl.Button -> {
            val tl = ctl.center - Offset(ctl.size.width / 2, ctl.size.height / 2)
            val on = pressed and ctl.bit != 0
            drawRoundRect(if (on) hot else base, tl, ctl.size, CornerRadius(ctl.size.height / 2))
            drawRoundRect(line, tl, ctl.size, CornerRadius(ctl.size.height / 2), style = stroke)
            val text = measurer.measure(ctl.label, TextStyle(color = line, fontSize = if (ctl.label.length > 2) 10.sp else 14.sp,
                fontWeight = FontWeight.Bold))
            drawText(text, topLeft = ctl.center - Offset(text.size.width / 2f, text.size.height / 2f))
        }
    }
}

private fun DrawScope.drawFaceLabel(bit: Int, c: Offset, color: Color, measurer: androidx.compose.ui.text.TextMeasurer) {
    val name = when (bit) {
        PadButtons.A -> "A"; PadButtons.B -> "B"; PadButtons.C -> "C"
        PadButtons.X -> "X"; PadButtons.Y -> "Y"; else -> "Z"
    }
    val text = measurer.measure(name, TextStyle(color = color, fontSize = 18.sp, fontWeight = FontWeight.Bold))
    drawText(text, topLeft = c - Offset(text.size.width / 2f, text.size.height / 2f))
}
