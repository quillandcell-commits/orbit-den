package com.quillandcell.orbitden.input

import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent

/**
 * MainActivity forwards every key / generic-motion event here first. While a game is
 * on screen the player installs [handler]; otherwise events flow to the normal UI
 * (so a controller's D-pad still navigates menus).
 */
object GamepadRouter {
    @Volatile var handler: ((InputEvent) -> Boolean)? = null

    fun dispatch(e: InputEvent): Boolean {
        if (!isFromController(e)) return false
        return handler?.invoke(e) ?: false
    }

    fun isFromController(e: InputEvent): Boolean {
        val src = e.source
        val gamepadish = src and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            src and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
        if (gamepadish) return true
        // Many pads send D-pad keys with SOURCE_DPAD only; accept them if the device is a gamepad.
        if (e is KeyEvent && src and InputDevice.SOURCE_DPAD == InputDevice.SOURCE_DPAD) {
            return e.device?.let { isGamepad(it) } ?: false
        }
        return false
    }

    fun isGamepad(d: InputDevice): Boolean {
        if (d.isVirtual) return false
        val s = d.sources
        return s and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            s and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
    }
}
