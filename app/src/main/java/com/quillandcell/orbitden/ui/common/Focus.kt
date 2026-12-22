package com.quillandcell.orbitden.ui.common

import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.dp
import com.quillandcell.orbitden.input.GamepadRouter

/*
 * Controller-only navigation (Retroid, Odin, Backbone, any Bluetooth pad):
 *  - D-pad / left stick move focus (Compose's own focus traversal).
 *  - A clicks and B goes back: Android turns an unhandled BUTTON_A into DPAD_CENTER and
 *    BUTTON_B into BACK (the system "fallback" keys), so every clickable already works.
 *  - Y opens a game's options (Modifier.onControllerButton on the tile).
 *  - What has focus gets a thick outline ([focusOutline]); M3's own focus tint is too faint
 *    on a dark theme to follow from the couch.
 */

/**
 * Thick primary-coloured outline while this element (or something inside it) has focus.
 * Pass it as the component's `modifier`; touch users never see it (taps don't move focus).
 * [cornerDp] = null draws a pill, matching M3 buttons and icon buttons.
 */
fun Modifier.focusOutline(cornerDp: Int? = null): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val color = MaterialTheme.colorScheme.primary
    val shape = if (cornerDp == null) RoundedCornerShape(percent = 50) else RoundedCornerShape(cornerDp.dp)
    this
        .onFocusChanged { focused = it.isFocused || it.hasFocus }
        .then(if (focused) Modifier.border(3.dp, color, shape) else Modifier)
}

/** Runs [action] when the given controller button is released while this element has focus. */
fun Modifier.onControllerButton(keyCode: Int, action: () -> Unit): Modifier = onPreviewKeyEvent { e ->
    if (e.nativeKeyEvent.keyCode != keyCode) return@onPreviewKeyEvent false
    if (e.type == KeyEventType.KeyUp) action()
    true
}

/** Connected game controllers as (InputDevice.descriptor, name), updating on hot-plug. */
@Composable
fun rememberConnectedPads(): List<Pair<String, String>> {
    val context = LocalContext.current
    val im = remember { context.getSystemService(InputManager::class.java) }
    fun list() = InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }
        .filter(GamepadRouter::isGamepad).map { it.descriptor to it.name }.distinctBy { it.first }
    var pads by remember { mutableStateOf(list()) }
    DisposableEffect(im) {
        val l = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(id: Int) { pads = list() }
            override fun onInputDeviceRemoved(id: Int) { pads = list() }
            override fun onInputDeviceChanged(id: Int) { pads = list() }
        }
        im.registerInputDeviceListener(l, Handler(Looper.getMainLooper()))
        onDispose { im.unregisterInputDeviceListener(l) }
    }
    return pads
}

/** True while any physical game controller is connected (updates on hot-plug). */
@Composable
fun rememberControllerConnected(): Boolean {
    val context = LocalContext.current
    val im = remember { context.getSystemService(InputManager::class.java) }
    fun check() = InputDevice.getDeviceIds().any { id -> InputDevice.getDevice(id)?.let(GamepadRouter::isGamepad) == true }
    var connected by remember { mutableStateOf(check()) }
    DisposableEffect(im) {
        val l = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(id: Int) { connected = check() }
            override fun onInputDeviceRemoved(id: Int) { connected = check() }
            override fun onInputDeviceChanged(id: Int) { connected = check() }
        }
        im.registerInputDeviceListener(l, Handler(Looper.getMainLooper()))
        onDispose { im.unregisterInputDeviceListener(l) }
    }
    return connected
}

/**
 * Gives [requester] focus when a controller is in use (connected, or the D-pad was just used),
 * so a sheet or dialog opened from the couch starts on its main action. Touch users: no-op.
 */
@Composable
fun InitialFocus(requester: FocusRequester) {
    val controller = rememberControllerConnected()
    val keyboardMode = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    LaunchedEffect(controller, keyboardMode) {
        if (controller || keyboardMode) runCatching { requester.requestFocus() }
    }
}

/** Key code shortcuts for readability at call sites. */
object Pad {
    const val Y = KeyEvent.KEYCODE_BUTTON_Y
    const val X = KeyEvent.KEYCODE_BUTTON_X
}
