package com.lalocf.padcursor.core

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import java.util.EnumSet
import java.util.concurrent.CopyOnWriteArraySet

/** Estado en vivo del control. Lo llena el servicio (o la app cuando el servicio está apagado). */
object Pad {
    var lx = 0f; var ly = 0f; var rx = 0f; var ry = 0f
    var lt = 0f; var rt = 0f
    var hatX = 0; var hatY = 0
    val pressed: EnumSet<PadButton> = EnumSet.noneOf(PadButton::class.java)
    var device: InputDevice? = null
        private set
    val connected get() = device != null

    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }
    fun notifyChange() { listeners.forEach { it() } }

    private class Axes(val rx: Int, val ry: Int, val lt: IntArray, val rt: IntArray)
    private val axes = HashMap<Int, Axes>()

    fun isPad(d: InputDevice?): Boolean {
        if (d == null || d.isVirtual) return false
        if (d.supportsSource(InputDevice.SOURCE_JOYSTICK) && d.getMotionRange(MotionEvent.AXIS_X, InputDevice.SOURCE_JOYSTICK) != null) return true
        return d.supportsSource(InputDevice.SOURCE_GAMEPAD) && d.hasKeys(KeyEvent.KEYCODE_BUTTON_A)[0]
    }

    /** Vuelve a buscar el control. Regresa true si cambió. */
    fun refreshDevices(): Boolean {
        axes.clear()
        val found = InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }.filter { isPad(it) }
        val next = found.firstOrNull { it.id == device?.id } ?: found.firstOrNull()
        val changed = next?.id != device?.id
        device = next
        if (next == null) reset()
        if (changed) notifyChange()
        return changed
    }

    fun reset() {
        lx = 0f; ly = 0f; rx = 0f; ry = 0f; lt = 0f; rt = 0f; hatX = 0; hatY = 0; pressed.clear()
    }

    /**
     * Cada control nombra distinto sus ejes. El Xbox por Bluetooth usa Z/RZ para el joystick derecho y
     * BRAKE/GAS para los gatillos; por cable, algunos usan RX/RY y dejan Z/RZ para los gatillos.
     */
    private fun axesFor(d: InputDevice?): Axes = axes.getOrPut(d?.id ?: -1) {
        fun has(a: Int) = d?.getMotionRange(a, InputDevice.SOURCE_JOYSTICK) != null
        val zPair = has(MotionEvent.AXIS_Z) && has(MotionEvent.AXIS_RZ)
        val rPair = has(MotionEvent.AXIS_RX) && has(MotionEvent.AXIS_RY)
        val realTriggers = has(MotionEvent.AXIS_LTRIGGER) || has(MotionEvent.AXIS_BRAKE)
        val rawLayout = rPair && zPair && !realTriggers
        if (rawLayout || (rPair && !zPair)) Axes(
            MotionEvent.AXIS_RX, MotionEvent.AXIS_RY,
            if (rawLayout) intArrayOf(MotionEvent.AXIS_Z) else intArrayOf(MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_BRAKE),
            if (rawLayout) intArrayOf(MotionEvent.AXIS_RZ) else intArrayOf(MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS),
        ) else Axes(
            MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ,
            intArrayOf(MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_BRAKE),
            intArrayOf(MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS),
        )
    }

    fun readMotion(e: MotionEvent) {
        val a = axesFor(e.device)
        lx = e.getAxisValue(MotionEvent.AXIS_X); ly = e.getAxisValue(MotionEvent.AXIS_Y)
        rx = e.getAxisValue(a.rx); ry = e.getAxisValue(a.ry)
        lt = a.lt.maxOf { e.getAxisValue(it) }.coerceIn(0f, 1f)
        rt = a.rt.maxOf { e.getAxisValue(it) }.coerceIn(0f, 1f)
        hatX = Math.round(e.getAxisValue(MotionEvent.AXIS_HAT_X)); hatY = Math.round(e.getAxisValue(MotionEvent.AXIS_HAT_Y))
    }

    /** true si los gatillos llegan como eje; entonces se ignoran sus teclas para no contar doble. */
    fun hasTriggerAxes(d: InputDevice?): Boolean {
        val a = axesFor(d)
        return a.lt.any { d?.getMotionRange(it, InputDevice.SOURCE_JOYSTICK) != null }
    }

    fun buttonOf(keyCode: Int): PadButton? = when (keyCode) {
        KeyEvent.KEYCODE_BUTTON_A -> PadButton.A
        KeyEvent.KEYCODE_BUTTON_B -> PadButton.B
        KeyEvent.KEYCODE_BUTTON_X -> PadButton.X
        KeyEvent.KEYCODE_BUTTON_Y -> PadButton.Y
        KeyEvent.KEYCODE_BUTTON_L1 -> PadButton.LB
        KeyEvent.KEYCODE_BUTTON_R1 -> PadButton.RB
        KeyEvent.KEYCODE_BUTTON_L2 -> PadButton.LT
        KeyEvent.KEYCODE_BUTTON_R2 -> PadButton.RT
        KeyEvent.KEYCODE_BUTTON_THUMBL -> PadButton.L3
        KeyEvent.KEYCODE_BUTTON_THUMBR -> PadButton.R3
        KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BACK -> PadButton.SELECT
        KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_MENU -> PadButton.START
        else -> null
    }

    /** Actualiza la cruceta cuando llega como teclas. Regresa true si la tecla era de la cruceta. */
    fun dpadKey(keyCode: Int, down: Boolean): Boolean {
        val v = if (down) 1 else 0
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> hatX = -v
            KeyEvent.KEYCODE_DPAD_RIGHT -> hatX = v
            KeyEvent.KEYCODE_DPAD_UP -> hatY = -v
            KeyEvent.KEYCODE_DPAD_DOWN -> hatY = v
            else -> return false
        }
        return true
    }
}
