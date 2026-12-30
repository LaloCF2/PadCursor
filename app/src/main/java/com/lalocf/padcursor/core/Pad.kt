package com.lalocf.padcursor.core

import android.hardware.BatteryState
import android.hardware.lights.Light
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
    /** Dedo en el pad táctil: cuándo se movió por última vez. */
    var touchAt = 0L
    val pressed: EnumSet<PadButton> = EnumSet.noneOf(PadButton::class.java)
    var device: InputDevice? = null
        private set
    var all: List<InputDevice> = emptyList(); private set
    val connected get() = device != null
    /** Linux separa el mando en varias partes y a veces Android usa el nombre de una de ellas. */
    fun nameOf(d: InputDevice) = d.name.removeSuffix(" Touchpad").removeSuffix(" Motion Sensors")
    private var detected = PadKind.XBOX
    /** Familia del mando, detectada o elegida a mano. */
    val kind: PadKind get() = Prefs.look ?: detected
    val detectedKind get() = detected
    /** Color que tiene la luz del mando en este momento, para dibujarlo igual. 0 = apagada. */
    var lightNow = 0

    // --- Qué trae el mando conectado
    var hasLight = false; private set
    var hasPlayers = false; private set
    /** Solo se le puede cambiar el brillo, no el color. */
    var hasDimmer = false; private set
    var hasTouchpad = false; private set
    var hasGyro = false; private set
    var hasRumble = false; private set
    /** De 0 a 1; -1 si no informa. */
    var battery = -1f; private set
    var charging = false; private set

    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }
    fun notifyChange() { listeners.forEach { it() } }

    /** El asistente de botones lee aquí lo que llega, sin que haga nada más. */
    var onRawKey: ((KeyEvent) -> Unit)? = null
    var onRawMotion: ((MotionEvent) -> Unit)? = null
        set(v) { field = v; lx = 0f; ly = 0f; rx = 0f; ry = 0f; hatX = 0; hatY = 0 }   // Que nada se siga moviendo mientras otro escucha.
    /** Solo mide los joysticks, sin mover el cursor ni desplazar. */
    fun measure(e: MotionEvent) {
        val a = axesFor(e.device); rawL[0] = e.getAxisValue(MotionEvent.AXIS_X); rawL[1] = e.getAxisValue(MotionEvent.AXIS_Y)
        rawR[0] = e.getAxisValue(a.rx); rawR[1] = e.getAxisValue(a.ry); notifyChange()
    }

    private class Axes(val rx: Int, val ry: Int, val lt: IntArray, val rt: IntArray)
    private val axes = HashMap<Int, Axes>()
    private val maps = HashMap<Int, Map<Int, PadButton>>()

    fun idOf(d: InputDevice?) = "%04x_%04x".format(d?.vendorId ?: 0, d?.productId ?: 0)

    /** Los que crea el motor avanzado (mouse y control virtuales): no son equipos del usuario. */
    fun isOurs(d: InputDevice?) = d != null && d.name.startsWith("PadCursor")
    fun isPad(d: InputDevice?): Boolean {
        if (d == null || d.isVirtual || isOurs(d)) return false
        if (d.supportsSource(InputDevice.SOURCE_JOYSTICK) && d.getMotionRange(MotionEvent.AXIS_X, InputDevice.SOURCE_JOYSTICK) != null) return true
        return d.supportsSource(InputDevice.SOURCE_GAMEPAD) && d.hasKeys(KeyEvent.KEYCODE_BUTTON_A)[0]
    }
    fun pointer(d: InputDevice) = d.sources and (InputDevice.SOURCE_MOUSE or InputDevice.SOURCE_TOUCHPAD) and InputDevice.SOURCE_CLASS_MASK.inv() != 0
    /** El pad táctil de un mando de PlayStation; según el sistema llega junto con el mando o como aparato aparte. */
    fun isPadTouch(d: InputDevice?) = d != null && !d.isVirtual && pointer(d) && (isPad(d) || d.vendorId == 0x054c)
    /** Hay un mouse de verdad conectado: entonces no se toca nada del mouse. */
    fun realMouse() = InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }.any { !it.isVirtual && !isOurs(it) && it.isExternal && pointer(it) && !isPadTouch(it) }

    /** Vuelve a buscar el control. Regresa true si cambió. */
    fun refreshDevices(): Boolean {
        axes.clear(); maps.clear(); tuned.clear()
        val every = InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }
        all = every.filter { isPad(it) && usable(it) }
        return choose(all.firstOrNull { it.id == device?.id } ?: all.firstOrNull())
    }
    /** Pasa a otro control (por ejemplo, el que se acaba de tocar). */
    fun usable(d: InputDevice) = "${GearType.PAD.name}_${idOf(d)}_${d.name}" !in Prefs.gearOff
    fun use(d: InputDevice?) { if (d != null && d.id != device?.id && isPad(d)) choose(d) }

    private fun choose(next: InputDevice?): Boolean {
        val changed = next?.id != device?.id
        device = next
        if (changed && next != null) PerPad.enter(next)
        if (next == null) reset()
        detected = PadKind.detect(next)
        val lights = runCatching { next?.lightsManager?.lights }.getOrNull().orEmpty()
        hasLight = lights.any { it.hasRgbControl() }; hasDimmer = !hasLight && lights.any { it.type == Light.LIGHT_TYPE_INPUT && it.hasBrightnessControl() }; hasPlayers = lights.any { it.type == Light.LIGHT_TYPE_PLAYER_ID }
        hasGyro = runCatching { next?.sensorManager?.getDefaultSensor(android.hardware.Sensor.TYPE_GYROSCOPE) != null }.getOrDefault(false)
        hasRumble = runCatching { next?.vibratorManager?.vibratorIds?.isNotEmpty() == true }.getOrDefault(false)
        hasTouchpad = InputDevice.getDeviceIds().toList().any { isPadTouch(InputDevice.getDevice(it)) }
        readBattery()
        if (changed) { lightNow = 0; notifyChange() }
        return changed
    }

    fun abilities() = listOf("vibración" to hasRumble, "luz" to hasLight, "luces de jugador" to hasPlayers, "pad" to hasTouchpad, "giroscopio" to hasGyro, "batería ${batteryText ?: ""}".trim() to (battery >= 0)).filter { it.second }.joinToString { it.first }

    fun readBattery() {
        val s = runCatching { device?.batteryState }.getOrNull()
        battery = device?.let { Gear.level(it) } ?: -1f
        charging = s != null && (s.status == BatteryState.STATUS_CHARGING || s.status == BatteryState.STATUS_FULL)
    }
    val batteryText get() = if (battery < 0) null else "${Math.round(battery * 100)}%"
    /** Modo ahorro en efecto: siempre, o solo con poca batería. */
    val saving get() = when (Prefs.saver) { Saver.ON -> true; Saver.OFF -> false; Saver.AUTO -> battery in 0f..0.2f && !charging }

    fun reset() {
        lx = 0f; ly = 0f; rx = 0f; ry = 0f; lt = 0f; rt = 0f; hatX = 0; hatY = 0; pressed.clear(); two.reset()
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
        val own = Prefs.rightStick(idOf(d))
        if (own != null) Axes(own.first, own.second, intArrayOf(MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_BRAKE), intArrayOf(MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS))
        else if (rawLayout || (rPair && !zPair)) Axes(
            MotionEvent.AXIS_RX, MotionEvent.AXIS_RY,
            if (rawLayout) intArrayOf(MotionEvent.AXIS_Z) else intArrayOf(MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_BRAKE),
            if (rawLayout) intArrayOf(MotionEvent.AXIS_RZ) else intArrayOf(MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS),
        ) else Axes(
            MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ,
            intArrayOf(MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_BRAKE),
            intArrayOf(MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS),
        )
    }
    /** Tras cambiar el mapa a mano. */
    fun remapped() { axes.clear(); maps.clear(); tuned.clear() }

    // --- Joysticks medidos: centro real y hasta dónde llegan
    private val NONE = FloatArray(0); private val tuned = HashMap<Int, FloatArray>()
    /** Como los manda el control, sin corregir. */
    val rawL = FloatArray(2); val rawR = FloatArray(2)
    /** Avisos por segundo que está mandando el control. */
    var rate = 0f; private set
    private var rateAt = 0L; private var rateN = 0
    private fun fit(v: Float, center: Float, reach: Float) = ((v - center) / reach.coerceIn(0.4f, 1.2f)).coerceIn(-1f, 1f)

    fun readMotion(e: MotionEvent) {
        val a = axesFor(e.device)
        lx = e.getAxisValue(MotionEvent.AXIS_X); ly = e.getAxisValue(MotionEvent.AXIS_Y)
        rx = e.getAxisValue(a.rx); ry = e.getAxisValue(a.ry); rawL[0] = lx; rawL[1] = ly; rawR[0] = rx; rawR[1] = ry
        val c = tuned.getOrPut(e.deviceId) { Prefs.sticks(idOf(e.device)) ?: NONE }
        if (c !== NONE) { lx = fit(lx, c[0], c[2]); ly = fit(ly, c[1], c[2]); rx = fit(rx, c[3], c[5]); ry = fit(ry, c[4], c[5]) }
        val now = android.os.SystemClock.uptimeMillis(); if (now - rateAt > 1000) { rate = if (now - rateAt < 3000) rateN * 1000f / (now - rateAt) else 0f; rateN = 0; rateAt = now }; rateN += 1 + e.historySize
        lt = a.lt.maxOf { e.getAxisValue(it) }.coerceIn(0f, 1f)
        rt = a.rt.maxOf { e.getAxisValue(it) }.coerceIn(0f, 1f)
        hatX = Math.round(e.getAxisValue(MotionEvent.AXIS_HAT_X)); hatY = Math.round(e.getAxisValue(MotionEvent.AXIS_HAT_Y))
    }

    // --- Segundo control, para jugar de a dos sobre una pantalla táctil
    class Side { var lx = 0f; var ly = 0f; var rx = 0f; var ry = 0f; var lt = 0f; var rt = 0f; var hatX = 0; var hatY = 0; fun reset() { lx = 0f; ly = 0f; rx = 0f; ry = 0f; lt = 0f; rt = 0f; hatX = 0; hatY = 0 } }
    val two = Side()
    /** El 1 es el que se conectó primero. Sin la opción encendida, o con un solo control, todos son el 1. */
    fun player(d: InputDevice?): Int { if (!Prefs.twoPads || d == null || all.size < 2) return 1; val i = all.sortedBy { it.id }.indexOfFirst { it.id == d.id }; return if (i == (if (Prefs.twoFlip) 0 else 1)) 2 else 1 }
    fun readTwo(e: MotionEvent) {
        val a = axesFor(e.device); val c = tuned.getOrPut(e.deviceId) { Prefs.sticks(idOf(e.device)) ?: NONE }; val t = two
        t.lx = e.getAxisValue(MotionEvent.AXIS_X); t.ly = e.getAxisValue(MotionEvent.AXIS_Y); t.rx = e.getAxisValue(a.rx); t.ry = e.getAxisValue(a.ry)
        if (c !== NONE) { t.lx = fit(t.lx, c[0], c[2]); t.ly = fit(t.ly, c[1], c[2]); t.rx = fit(t.rx, c[3], c[5]); t.ry = fit(t.ry, c[4], c[5]) }
        t.lt = a.lt.maxOf { e.getAxisValue(it) }.coerceIn(0f, 1f); t.rt = a.rt.maxOf { e.getAxisValue(it) }.coerceIn(0f, 1f)
        t.hatX = Math.round(e.getAxisValue(MotionEvent.AXIS_HAT_X)); t.hatY = Math.round(e.getAxisValue(MotionEvent.AXIS_HAT_Y))
    }

    /** true si los gatillos llegan como eje; entonces se ignoran sus teclas para no contar doble. */
    fun hasTriggerAxes(d: InputDevice?): Boolean {
        val a = axesFor(d)
        return a.lt.any { d?.getMotionRange(it, InputDevice.SOURCE_JOYSTICK) != null }
    }

    fun buttonOf(e: KeyEvent): PadButton? {
        val own = maps.getOrPut(e.deviceId) { Prefs.keymap(idOf(e.device)) }
        return own[e.keyCode] ?: standard(e.keyCode, e.device)
    }
    private fun standard(keyCode: Int, d: InputDevice?): PadButton? = when (keyCode) {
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
        KeyEvent.KEYCODE_BUTTON_MODE -> PadButton.MODE
        KeyEvent.KEYCODE_MEDIA_RECORD, KeyEvent.KEYCODE_SYSRQ, KeyEvent.KEYCODE_BUTTON_Z -> PadButton.SHARE
        KeyEvent.KEYCODE_BUTTON_1 -> if (d?.vendorId == 0x054c) PadButton.PAD else null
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
