package com.quillandcell.orbitden.input

import android.content.Context
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import com.quillandcell.orbitden.core.PadButtons
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ConnectedPad(val deviceId: Int, val name: String, val port: Int, val descriptor: String? = null)

/**
 * Plug-and-play Bluetooth / USB controllers (Xbox, DualSense/DualShock 4, 8BitDo, Backbone,
 * Razer Kishi...). Android normalises these to the standard gamepad key codes and axes,
 * so one mapping fits all: A B X Y are the console's A B X Y, R1 is C, L1 is Z and the
 * triggers are L and R. Six-button pads that report C and Z work as printed.
 *
 * First controller -> port 1, second -> port 2 (player 2); with a six-player adaptor, up to 7 players
 * ([setMaxPorts]). Main thread only.
 */
class GamepadInput(
    context: Context,
    private val onState: (port: Int, PadState) -> Unit,
    private val onMenu: () -> Unit,
    onHotkey: (Hotkey) -> Unit = {},
    /** Current controller mapping settings (Nintendo layout, custom remaps); read per key event. */
    private val mapping: () -> Controls = { Controls() },
) : InputManager.InputDeviceListener {

    // Hotkeys only for player 1 (player 2's Select stays a normal button).
    private val hotkeys = HotkeyFilter(onHotkey)

    private val im = context.applicationContext.getSystemService(InputManager::class.java)
    private val ports = LinkedHashMap<Int, Int>()          // deviceId -> port
    private val keys = IntArray(MAX)
    private val axisButtons = IntArray(MAX)                // hat + analog triggers
    private val sticks = Array(MAX) { IntArray(4) }        // lx, ly, left trigger, right trigger
    private var maxPorts = 2

    /** 2 normally, 7 with a six-player adaptor. Extra controllers get ports as soon as there's room. */
    fun setMaxPorts(n: Int) {
        val next = n.coerceIn(1, MAX)
        if (next == maxPorts) return
        maxPorts = next
        ports.entries.filter { it.value >= next }.map { it.key }.forEach { id ->
            val p = ports.remove(id)!!
            keys[p] = 0; axisButtons[p] = 0; sticks[p].fill(0); emit(p)
        }
        refresh()
    }

    private val descriptors = HashMap<Int, String?>()   // deviceId -> InputDevice.descriptor (stable across reconnects)
    private fun descriptorOf(deviceId: Int): String? =
        descriptors.getOrPut(deviceId) { InputDevice.getDevice(deviceId)?.descriptor }

    private val _pads = MutableStateFlow<List<ConnectedPad>>(emptyList())
    val pads: StateFlow<List<ConnectedPad>> = _pads.asStateFlow()

    fun start() {
        im.registerInputDeviceListener(this, Handler(Looper.getMainLooper()))
        refresh()
    }

    fun stop() {
        im.unregisterInputDeviceListener(this)
        releaseAll()
    }

    /** Forget every held button/axis (app backgrounded, menu opened): nothing re-triggers on return. */
    fun releaseAll() {
        hotkeys.reset()
        for (p in 0 until MAX) { keys[p] = 0; axisButtons[p] = 0; sticks[p].fill(0); emit(p) }
    }

    fun deviceForPort(port: Int): InputDevice? =
        ports.entries.firstOrNull { it.value == port }?.key?.let { InputDevice.getDevice(it) }

    // ---- events (from GamepadRouter) ----------------------------------------------------

    fun onEvent(e: InputEvent): Boolean = when (e) {
        is KeyEvent -> onKey(e)
        is MotionEvent -> onMotion(e)
        else -> false
    }

    private fun onKey(e: KeyEvent): Boolean {
        val code = e.keyCode
        if (code == KeyEvent.KEYCODE_BUTTON_MODE || code == KeyEvent.KEYCODE_BACK) {
            if (e.action == KeyEvent.ACTION_UP) onMenu()
            return true
        }
        val bit = mapKey(code, mapping().forDevice(descriptorOf(e.deviceId)))
        if (bit == 0) return isRemappable(code)   // a key remapped to "nothing" is still swallowed
        val port = portFor(e.deviceId) ?: return false
        when (e.action) {
            KeyEvent.ACTION_DOWN -> if (e.repeatCount == 0) keys[port] = keys[port] or bit
            KeyEvent.ACTION_UP -> keys[port] = keys[port] and bit.inv()
        }
        emit(port)
        return true
    }

    private fun onMotion(e: MotionEvent): Boolean {
        if (e.action != MotionEvent.ACTION_MOVE) return false
        val device = e.device ?: return false
        val port = portFor(e.deviceId) ?: return false
        fun axis(a: Int) = e.getAxisValue(a)
        fun flat(a: Int) = device.getMotionRange(a, e.source)?.flat ?: 0f

        val (lx, ly) = PadGeometry.physicalStick(axis(MotionEvent.AXIS_X), axis(MotionEvent.AXIS_Y), flat(MotionEvent.AXIS_X))
        val lt = maxOf(axis(MotionEvent.AXIS_LTRIGGER), axis(MotionEvent.AXIS_BRAKE)).coerceIn(0f, 1f)
        val rt = maxOf(axis(MotionEvent.AXIS_RTRIGGER), axis(MotionEvent.AXIS_GAS)).coerceIn(0f, 1f)
        sticks[port][0] = lx; sticks[port][1] = ly; sticks[port][2] = (lt * 32767).toInt(); sticks[port][3] = (rt * 32767).toInt()

        var m = PadGeometry.hatMask(axis(MotionEvent.AXIS_HAT_X), axis(MotionEvent.AXIS_HAT_Y))
        if (PadGeometry.pressed(maxOf(axis(MotionEvent.AXIS_LTRIGGER), axis(MotionEvent.AXIS_BRAKE)))) m = m or PadButtons.L
        if (PadGeometry.pressed(maxOf(axis(MotionEvent.AXIS_RTRIGGER), axis(MotionEvent.AXIS_GAS)))) m = m or PadButtons.R
        axisButtons[port] = m
        emit(port)
        return true
    }

    private fun emit(port: Int) {
        val s = sticks[port]
        val raw = keys[port] or axisButtons[port]
        val buttons = if (port == 0) hotkeys.filter(raw) else raw
        onState(port, PadState(buttons, s[0], s[1], s[2], s[3]))
    }

    // ---- hot-plug ----------------------------------------------------------------------

    override fun onInputDeviceAdded(deviceId: Int) = refresh()
    override fun onInputDeviceRemoved(deviceId: Int) { descriptors.remove(deviceId); refresh() }
    override fun onInputDeviceChanged(deviceId: Int) { descriptors.remove(deviceId); refresh() }

    private fun refresh() {
        val present = InputDevice.getDeviceIds().toList()
            .mapNotNull { InputDevice.getDevice(it) }
            .filter { GamepadRouter.isGamepad(it) }
        val presentIds = present.map { it.id }.toSet()
        // release buttons of controllers that went away (no stuck inputs)
        ports.entries.filter { it.key !in presentIds }.forEach { (_, port) ->
            keys[port] = 0; axisButtons[port] = 0; sticks[port].fill(0); emit(port)
        }
        ports.keys.retainAll(presentIds)
        present.forEach { portFor(it.id) }
        _pads.value = ports.mapNotNull { (id, port) ->
            InputDevice.getDevice(id)?.let { ConnectedPad(id, it.name, port, it.descriptor) }
        }.sortedBy { it.port }
    }

    private fun portFor(deviceId: Int): Int? {
        ports[deviceId]?.let { return it }
        val d = InputDevice.getDevice(deviceId) ?: return null
        if (!GamepadRouter.isGamepad(d)) return null
        val free = (0 until maxPorts).firstOrNull { it !in ports.values } ?: return null
        ports[deviceId] = free
        _pads.value = (_pads.value + ConnectedPad(deviceId, d.name, free, d.descriptor)).sortedBy { it.port }
        return free
    }

    companion object {
        const val MAX = 7   // six-player adaptor + port 2
        /** Controller keys the remap screen offers, in display order. */
        val REMAPPABLE = intArrayOf(
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
            KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR,
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_SELECT,
            KeyEvent.KEYCODE_BUTTON_C, KeyEvent.KEYCODE_BUTTON_Z,
        )

        fun isRemappable(code: Int) = code in REMAPPABLE

        /**
         * Key code -> console button with the player's settings applied: a custom remap wins,
         * then the Nintendo layout swap (A<->B, X<->Y), then the standard positional mapping.
         */
        fun mapKey(code: Int, c: Controls): Int {
            c.keyMap[code]?.let { return it }
            val base = if (c.nintendoLayout) when (code) {
                KeyEvent.KEYCODE_BUTTON_A -> KeyEvent.KEYCODE_BUTTON_B
                KeyEvent.KEYCODE_BUTTON_B -> KeyEvent.KEYCODE_BUTTON_A
                KeyEvent.KEYCODE_BUTTON_X -> KeyEvent.KEYCODE_BUTTON_Y
                KeyEvent.KEYCODE_BUTTON_Y -> KeyEvent.KEYCODE_BUTTON_X
                else -> code
            } else code
            return keyToButton(base)
        }

        /** Short name of a controller key for the remap screen ("A", "L1", "Left stick"...). */
        fun keyName(code: Int): String = when (code) {
            KeyEvent.KEYCODE_BUTTON_THUMBL -> "Left stick press"
            KeyEvent.KEYCODE_BUTTON_THUMBR -> "Right stick press"
            else -> KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_").removePrefix("BUTTON_")
                .replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
                .let { if (it.length <= 2) it.uppercase() else it }
        }

        /** Standard Android gamepad key codes -> console buttons (positional). */
        fun keyToButton(code: Int): Int = when (code) {
            KeyEvent.KEYCODE_BUTTON_A -> PadButtons.A
            KeyEvent.KEYCODE_BUTTON_B -> PadButtons.B
            KeyEvent.KEYCODE_BUTTON_X -> PadButtons.X
            KeyEvent.KEYCODE_BUTTON_Y -> PadButtons.Y
            KeyEvent.KEYCODE_BUTTON_L1 -> PadButtons.Z
            KeyEvent.KEYCODE_BUTTON_R1 -> PadButtons.C
            KeyEvent.KEYCODE_BUTTON_L2 -> PadButtons.L
            KeyEvent.KEYCODE_BUTTON_R2 -> PadButtons.R
            KeyEvent.KEYCODE_BUTTON_C -> PadButtons.C          // real six-button pads
            KeyEvent.KEYCODE_BUTTON_Z -> PadButtons.Z
            KeyEvent.KEYCODE_BUTTON_START -> PadButtons.START
            KeyEvent.KEYCODE_BUTTON_SELECT -> PadButtons.SELECT
            KeyEvent.KEYCODE_DPAD_UP -> PadButtons.UP
            KeyEvent.KEYCODE_DPAD_DOWN -> PadButtons.DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> PadButtons.LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> PadButtons.RIGHT
            KeyEvent.KEYCODE_DPAD_UP_LEFT -> PadButtons.UP or PadButtons.LEFT
            KeyEvent.KEYCODE_DPAD_UP_RIGHT -> PadButtons.UP or PadButtons.RIGHT
            KeyEvent.KEYCODE_DPAD_DOWN_LEFT -> PadButtons.DOWN or PadButtons.LEFT
            KeyEvent.KEYCODE_DPAD_DOWN_RIGHT -> PadButtons.DOWN or PadButtons.RIGHT
            else -> 0
        }
    }
}
