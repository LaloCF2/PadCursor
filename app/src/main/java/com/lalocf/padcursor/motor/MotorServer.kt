package com.lalocf.padcursor.motor

import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.system.exitProcess

/**
 * La parte que corre con el permiso de Shizuku (el mismo que tiene una computadora por USB), en su propio proceso.
 * Solo hace lo que una app normal no puede: mandar eventos de mouse de verdad, crear un mouse y un control
 * virtuales, y cambiar el ajuste que pasa la vibración al control. Se cierra junto con PadCursor.
 */
class MotorServer : Binder() {
    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        try {
            when (code) {
                POINTER -> pointer(data.readInt(), data.readInt(), data.readFloat(), data.readFloat(), data.readInt(), data.readInt(), data.readFloat(), data.readFloat())
                KEY -> key(data.readInt(), data.readInt(), data.readInt())
                MOUSE_ON -> { if (data.readInt() == 1) mouse = mouse ?: Uhid("PadCursor Mouse", 0x1209, 0x5061, Uhid.BUS_VIRTUAL, MOUSE_MAP) {} else { mouse?.close(); mouse = null }; reply?.writeInt(1) }
                MOUSE -> moveMouse(data.readInt(), data.readInt(), data.readInt(), data.readInt(), data.readInt())
                GAME_ON -> { val v = data.readInt(); val p = data.readInt(); val cb = data.readStrongBinder(); game?.close(); eyes?.close(); eyes = null; val g = GameBridge(v, p, cb).also { it.watcher = watcher; it.remap(gameMap); it.tune(gameTune) }; game = g; reply?.writeString(g.start()) }
                PAD_TOUCH -> { val v = data.readInt(); val p = data.readInt(); val cb = data.readStrongBinder(); touchpad?.close(); touchpad = null; if (cb == null) reply?.writeString("") else { val t = PadTouch(v, p, cb); val r = t.start(); if (r.isEmpty()) { touchpad = t; cb.linkToDeath({ t.close() }, 0) }; reply?.writeString(r) } }
                PAD_INFO -> { val v = data.readInt(); val p = data.readInt(); reply?.writeString(padInfo(v, p)) }
                GAME_TUNE -> { gameTune = data.createFloatArray()?.takeIf { it.size == GameBridge.TUNE_SIZE }; game?.tune(gameTune) }
                GAME_MAP -> { gameMap = data.createIntArray()?.takeIf { it.size == GameBridge.MAP_SIZE }; game?.remap(gameMap) }
                WIN_LIST -> { val d = data.readInt(); reply?.writeString(windows(d)) }
                WIN_OPEN -> { val c = data.readString().orEmpty(); val d = data.readInt(); reply?.writeString(if (Regex("[A-Za-z0-9_.$/]+").matches(c)) shell("am", "start", "--display", "$d", "--windowingMode", "5", "-n", c) else "nombre raro") }
                SEEK -> { val ms = data.readInt(); reply?.writeString(seek(ms)) }
                GAME_OFF -> { game?.close(); game = null; look(); reply?.writeInt(1) }
                WATCH -> { watchV = data.readInt(); watchP = data.readInt(); watcher = data.readStrongBinder(); game?.watcher = watcher; look() }
                TOUCH -> touch(data.readInt(), data.readInt(), data.readInt(), data.readFloat(), data.readFloat())
                PAD_KEY -> padKey(data.readInt(), data.readInt() == 1, data.readInt())
                WIN_AT -> { val d = data.readInt(); val x = data.readInt(); val y = data.readInt(); reply?.writeString(windowAt(d, x, y)) }
                WIN_SET -> { val id = data.readInt(); val r = android.graphics.Rect(data.readInt(), data.readInt(), data.readInt(), data.readInt()); if (flags and IBinder.FLAG_ONEWAY != 0) later(id, r) else { resize(id, r); reply?.writeString("ok") } }
                TILT -> game?.tilt(data.readFloat(), data.readFloat(), data.readFloat())
                VIBRATE_PADS -> { val on = data.readInt(); reply?.writeString(shell("settings", "put", "system", "vibrate_input_devices", "$on")) }
                PAD_OFF -> { val id = data.readInt(); val back = data.readInt() == 1; reply?.writeString(link.off(id, back)) }
                PAD_JOIN -> { val a = data.readString().orEmpty(); reply?.writeString(link.join(a)) }
                PAD_BONDS -> reply?.writeString(link.list())
                PAD_TRIGGERS -> { val d = data.readInt(); val l = data.readInt(); val r = data.readInt(); val ms = data.readInt(); val me = Binder.clearCallingIdentity(); val s = try { link.triggers(d, l, r, ms) } finally { Binder.restoreCallingIdentity(me) }; reply?.writeString(s) }
                PAD_STAGE -> reply?.writeInt(link.stage)
                HEAR -> { val cb = data.readStrongBinder(); val how = data.readInt(); ear?.close(); ear = null; if (cb == null) reply?.writeString("") else { val e = Ear(cb, how); val me = Binder.clearCallingIdentity(); val r = try { e.start() } finally { Binder.restoreCallingIdentity(me) }; if (r.isEmpty()) { ear = e; cb.linkToDeath({ e.close() }, 0) }; reply?.writeString(r) } }
                SEE -> { val cb = data.readStrongBinder(); eye?.close(); eye = null; if (cb == null) reply?.writeString("") else { val e = Eye(cb, data.readInt(), data.readInt().coerceIn(16, 1920), data.readInt().coerceIn(16, 1920), data.createFloatArray()!!, data.createIntArray()!!); val me = Binder.clearCallingIdentity(); val r = try { e.start() } finally { Binder.restoreCallingIdentity(me) }; if (r.isEmpty()) { eye = e; cb.linkToDeath({ e.close() }, 0) }; reply?.writeString(r) } }
                PEEK -> { val z = data.createFloatArray()!!; reply?.writeIntArray(eye?.look(z)) }
                BOOST -> { val k = data.readInt(); val p = data.readString().orEmpty(); val n = data.readInt(); val me = Binder.clearCallingIdentity(); val r = try { boost.run(k, p, n) } finally { Binder.restoreCallingIdentity(me) }; reply?.writeString(r) }
                CLOSE_APP -> { val p = data.readString().orEmpty(); reply?.writeString(if (Regex("[A-Za-z0-9_.]+").matches(p)) shell("am", "force-stop", p) else "nombre raro") }
                BRIGHT -> { val d = data.readInt(); reply?.writeString(bright(d)) }
                USB_GRANT -> { val n = data.readString().orEmpty(); val uid = data.readInt(); reply?.writeString(usbGrant(n, uid)) }
                VERSION_ASK -> reply?.writeInt(VERSION)
                DESTROY -> { ear?.close(); eye?.close(); mouse?.close(); touchpad?.close(); game?.close(); eyes?.close(); exitProcess(0) }
                else -> return super.onTransact(code, data, reply, flags)
            }
        } catch (e: Throwable) {
            android.util.Log.w("PadCursor", "Motor, orden $code: $e")
            if (flags and IBinder.FLAG_ONEWAY == 0) reply?.writeString("error: $e")
        }
        return true
    }

    private var eye: Eye? = null; private val boost = Boost()
    private var touchpad: PadTouch? = null; private var gameTune: FloatArray? = null
    /** Versión que trae el control por dentro: "la que da al conectarse|firmware|modelo", en hexadecimal; vacío lo que no se sepa. */
    private fun padInfo(vendor: Int, product: Int): String {
        var ven = -1; var pro = -1; var name = ""; var ver = ""; var found = ""
        fun flush() { if (ven == vendor && pro == product && !name.startsWith("PadCursor") && ver.isNotEmpty() && found.isEmpty()) found = ver }
        for (l in shell("getevent", "-i").lines()) {
            if (l.startsWith("add device")) { flush(); ven = -1; pro = -1; name = ""; ver = ""; continue }
            val t = l.trim()
            when { t.startsWith("vendor") -> ven = t.substringAfter("vendor").trim().toIntOrNull(16) ?: -1; t.startsWith("product") -> pro = t.substringAfter("product").trim().toIntOrNull(16) ?: -1; t.startsWith("version") -> ver = t.substringAfter("version").trim(); t.startsWith("name:") -> name = t.substringAfter('"').substringBefore('"') }
        }
        flush(); var fw = ""; var hw = ""; val id = "%04X:%04X".format(vendor, product)
        runCatching { java.io.File("/sys/bus/hid/devices").listFiles()?.firstOrNull { id in it.name.uppercase() }?.let { d -> fw = runCatching { java.io.File(d, "firmware_version").readText().trim() }.getOrDefault(""); hw = runCatching { java.io.File(d, "hardware_version").readText().trim() }.getOrDefault("") } }
        return "$found|$fw|$hw"
    }

    // ---- Eventos en una posición exacta
    private val inputManager by lazy { Class.forName("android.hardware.input.InputManagerGlobal").getMethod("getInstance").invoke(null)!! }
    private val inject by lazy { inputManager.javaClass.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType) }
    private val setDisplay by lazy { InputEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType) }
    private val setButton by lazy { MotionEvent::class.java.getMethod("setActionButton", Int::class.javaPrimitiveType) }
    private var downAt = 0L; private var buttons = 0; private var hovering = false
    private val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0 })
    private val coords = arrayOf(MotionEvent.PointerCoords())

    private fun send(action: Int, x: Float, y: Float, display: Int, touch: Boolean, h: Float = 0f, v: Float = 0f, button: Int = 0) {
        val now = SystemClock.uptimeMillis()
        props[0].toolType = if (touch) MotionEvent.TOOL_TYPE_FINGER else MotionEvent.TOOL_TYPE_MOUSE
        coords[0].apply { clear(); this.x = x; this.y = y; pressure = if (buttons != 0 || (touch && action != MotionEvent.ACTION_UP)) 1f else 0f; size = if (touch) 1f else 0f; setAxisValue(MotionEvent.AXIS_HSCROLL, h); setAxisValue(MotionEvent.AXIS_VSCROLL, v) }
        val e = MotionEvent.obtain(if (downAt == 0L) now else downAt, now, action, 1, props, coords, 0, if (touch) 0 else buttons, 1f, 1f, 0, 0, if (touch) InputDevice.SOURCE_TOUCHSCREEN else InputDevice.SOURCE_MOUSE, 0)
        setDisplay.invoke(e, display); if (button != 0) setButton.invoke(e, button)
        inject.invoke(inputManager, e, 0); e.recycle()
    }
    private fun pointer(kind: Int, display: Int, x: Float, y: Float, button: Int, tool: Int, h: Float, v: Float) {
        val touch = tool == 1
        when (kind) {
            HOVER -> { send(if (hovering) MotionEvent.ACTION_HOVER_MOVE else MotionEvent.ACTION_HOVER_ENTER, x, y, display, false); hovering = true }
            LEAVE -> if (hovering) { send(MotionEvent.ACTION_HOVER_EXIT, x, y, display, false); hovering = false }
            DOWN -> {
                if (hovering) { send(MotionEvent.ACTION_HOVER_EXIT, x, y, display, false); hovering = false }
                downAt = SystemClock.uptimeMillis(); buttons = if (touch) 0 else button
                send(MotionEvent.ACTION_DOWN, x, y, display, touch); if (!touch) send(MotionEvent.ACTION_BUTTON_PRESS, x, y, display, false, button = button)
            }
            MOVE -> if (downAt != 0L) send(MotionEvent.ACTION_MOVE, x, y, display, touch)
            UP -> if (downAt != 0L) { val b = buttons; buttons = 0; if (!touch) send(MotionEvent.ACTION_BUTTON_RELEASE, x, y, display, false, button = b); send(MotionEvent.ACTION_UP, x, y, display, touch); downAt = 0L }
            CANCEL -> if (downAt != 0L) { buttons = 0; send(MotionEvent.ACTION_CANCEL, x, y, display, touch); downAt = 0L }
            SCROLL -> send(MotionEvent.ACTION_SCROLL, x, y, display, false, h, v)
        }
    }
    /** mods: 1 Ctrl, 2 Mayús, 4 Alt, 8 Windows. Se presionan antes y se sueltan después, como con los dedos. */
    private fun key(code: Int, display: Int, mods: Int) {
        val t = SystemClock.uptimeMillis(); var meta = 0
        fun send(a: Int, c: Int) { val e = KeyEvent(t, SystemClock.uptimeMillis(), a, c, 0, meta, -1, 0, 0, InputDevice.SOURCE_KEYBOARD); setDisplay.invoke(e, display); inject.invoke(inputManager, e, 0) }
        val on = MODS.filter { mods and it[0] != 0 }
        for (m in on) { meta = meta or m[2]; send(KeyEvent.ACTION_DOWN, m[1]) }
        send(KeyEvent.ACTION_DOWN, code); send(KeyEvent.ACTION_UP, code)
        for (m in on.reversed()) { meta = meta and m[2].inv(); send(KeyEvent.ACTION_UP, m[1]) }
    }

    // ---- Varios dedos a la vez, para los botones puestos sobre un juego
    private val fingers = LinkedHashMap<Int, FloatArray>(); private var fingersAt = 0L
    private val many = Array(10) { MotionEvent.PointerProperties() }; private val spots = Array(10) { MotionEvent.PointerCoords() }
    private fun touch(kind: Int, id: Int, display: Int, x: Float, y: Float) {
        if (kind == CANCEL) { if (fingers.isNotEmpty()) sendTouch(MotionEvent.ACTION_CANCEL, display); fingers.clear(); return }
        val f = fingers[id]
        when (kind) {
            DOWN, MOVE -> {
                if (f != null) { f[0] = x; f[1] = y; sendTouch(MotionEvent.ACTION_MOVE, display); return }
                if (kind == MOVE || fingers.size >= 10) return
                fingers[id] = floatArrayOf(x, y); if (fingers.size == 1) fingersAt = SystemClock.uptimeMillis()
                sendTouch(if (fingers.size == 1) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_POINTER_DOWN or ((fingers.size - 1) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), display)
            }
            UP -> { if (f == null) return; val i = fingers.keys.indexOf(id); sendTouch(if (fingers.size == 1) MotionEvent.ACTION_UP else MotionEvent.ACTION_POINTER_UP or (i shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), display); fingers.remove(id) }
        }
    }
    private fun sendTouch(action: Int, display: Int) {
        var i = 0; for ((id, p) in fingers) { many[i].apply { clear(); this.id = id; toolType = MotionEvent.TOOL_TYPE_FINGER }; spots[i].apply { clear(); x = p[0]; y = p[1]; pressure = 1f; size = 1f }; i++ }
        val e = MotionEvent.obtain(fingersAt, SystemClock.uptimeMillis(), action, i, many, spots, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        setDisplay.invoke(e, display); inject.invoke(inputManager, e, 0); e.recycle()
    }
    /** Botón de control, para repetir una macro dentro de un juego que sí acepta mando. */
    private var padAt = 0L
    private fun padKey(code: Int, down: Boolean, display: Int) {
        val now = SystemClock.uptimeMillis(); if (down) padAt = now
        val e = KeyEvent(if (padAt == 0L) now else padAt, now, if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, code, 0, 0, -1, 0, 0, if (code in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT) InputDevice.SOURCE_DPAD else InputDevice.SOURCE_GAMEPAD)
        setDisplay.invoke(e, display); inject.invoke(inputManager, e, 0)
    }

    // ---- Ventanas sueltas (DeX y escritorio de Android)
    private val tasks by lazy { Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null)!! }
    /** La ventana suelta que está en ese punto: "tarea,izquierda,arriba,derecha,abajo", o vacío. */
    private fun windowAt(display: Int, x: Int, y: Int): String {
        val m = tasks.javaClass.methods.first { it.name == "getTasks" && it.parameterTypes.size >= 3 }
        val l = m.invoke(tasks, *(arrayOf<Any>(40, false, false, display).copyOf(m.parameterTypes.size))) as List<*>
        for (t in l) {
            t as android.app.ActivityManager.RunningTaskInfo; val k = t.javaClass
            if (k.getField("displayId").getInt(t) != display || !k.getField("isVisible").getBoolean(t)) continue
            val w = k.getMethod("getConfiguration").invoke(t).let { it.javaClass.getField("windowConfiguration").get(it)!! }
            val b = w.javaClass.getMethod("getBounds").invoke(w) as android.graphics.Rect; if (!b.contains(x, y)) continue
            // 5 = ventana suelta. Si la de arriba ocupa toda la pantalla, no hay nada que mover.
            return if (w.javaClass.getMethod("getWindowingMode").invoke(w) == 5) "${t.taskId},${b.left},${b.top},${b.right},${b.bottom}" else ""
        }
        return ""
    }
    /** Todas las ventanas sueltas a la vista, la de encima primero: "tarea|app|izquierda,arriba,derecha,abajo" por renglón. */
    private fun windows(display: Int): String {
        val m = tasks.javaClass.methods.first { it.name == "getTasks" && it.parameterTypes.size >= 3 }; val out = StringBuilder()
        for (t in m.invoke(tasks, *(arrayOf<Any>(60, false, false, display).copyOf(m.parameterTypes.size))) as List<*>) {
            t as android.app.ActivityManager.RunningTaskInfo; val k = t.javaClass; if (k.getField("displayId").getInt(t) != display || !k.getField("isVisible").getBoolean(t)) continue
            val w = k.getMethod("getConfiguration").invoke(t).let { it.javaClass.getField("windowConfiguration").get(it)!! }; if (w.javaClass.getMethod("getWindowingMode").invoke(w) != 5) continue
            val b = w.javaClass.getMethod("getBounds").invoke(w) as android.graphics.Rect; val p = (t.baseActivity ?: t.topActivity)?.packageName ?: continue
            out.append("${t.taskId}|$p|${b.left},${b.top},${b.right},${b.bottom}\n")
        }
        return out.toString()
    }
    private val resizer by lazy { tasks.javaClass.methods.first { it.name == "resizeTask" && it.parameterTypes.size == 3 } }
    private fun resize(id: Int, r: android.graphics.Rect) { try { resizer.invoke(tasks, id, r, 1) } catch (e: java.lang.reflect.InvocationTargetException) { throw e.cause ?: e } }

    // Cambiar una ventana le toma su tiempo a Android: si llegan varios cambios mientras tanto, solo importa el último.
    private val winLock = Object(); private var winId = 0; private var winTo: android.graphics.Rect? = null; private var winThread: Thread? = null
    private fun later(id: Int, r: android.graphics.Rect) {
        synchronized(winLock) {
            winId = id; winTo = r
            if (winThread == null) winThread = Thread({ while (true) { val i: Int; val t: android.graphics.Rect; synchronized(winLock) { while (winTo == null) winLock.wait(); i = winId; t = winTo!!; winTo = null }; try { resize(i, t) } catch (e: Throwable) { android.util.Log.w("PadCursor", "Ventana: $e") } } }, "ventanas").apply { isDaemon = true; start() }
            winLock.notify()
        }
    }

    // ---- Ver el control mientras lo usa un juego, sin quitárselo
    private var watcher: IBinder? = null; private var watchV = 0; private var watchP = 0; private var eyes: GameBridge? = null
    private fun look() { eyes?.close(); eyes = null; val w = watcher ?: return; if (game == null) { val g = GameBridge(watchV, watchP, null, false).also { it.watcher = w }; val r = g.start(); if (r.isEmpty()) eyes = g else android.util.Log.w("PadCursor", "Ver el control: $r") } }

    // ---- Apagar el control y volverlo a conectar
    private val link by lazy { PadLink() }; private var ear: Ear? = null
    private fun bright(step: Int): String {
        val now = shell("settings", "get", "system", "screen_brightness").toIntOrNull() ?: return ""
        // El ojo nota más los cambios en lo oscuro: se avanza por raíz cuadrada.
        val v = (Math.sqrt(now / 255.0) + step / 100.0).coerceIn(0.06, 1.0)
        shell("settings", "put", "system", "screen_brightness", "${Math.round(v * v * 255).coerceAtLeast(1)}"); return "${Math.round(v * 100)}"
    }
    /** Evita que Android pregunte por el control de Xbox cada vez que se conecta el cable. */
    private fun usbGrant(name: String, uid: Int): String {
        val b = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "usb") as IBinder
        val usb = Class.forName("android.hardware.usb.IUsbManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, b)!!
        val l = android.os.Bundle(); usb.javaClass.methods.first { it.name == "getDeviceList" }.invoke(usb, l)
        val d = l.keySet().mapNotNull { @Suppress("DEPRECATION") l.get(it) as? android.hardware.usb.UsbDevice }.firstOrNull { it.deviceName == name && it.vendorId == 0x045e } ?: return "no está"
        usb.javaClass.methods.first { it.name == "grantDevicePermission" }.invoke(usb, d, uid); return "ok"
    }

    // ---- Adelantar y regresar lo que está sonando
    private fun seek(ms: Int): String {
        val b = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "media_session") as IBinder
        val s = Class.forName("android.media.session.ISessionManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, b)!!
        val l = s.javaClass.methods.first { it.name == "getSessions" }.invoke(s, null, 0) as List<*>
        class One(val c: Any, val st: android.media.session.PlaybackState)
        val all = l.mapNotNull { t -> val c = t!!.javaClass.getMethod("getBinder").invoke(t) ?: return@mapNotNull null; (c.javaClass.getMethod("getPlaybackState").invoke(c) as android.media.session.PlaybackState?)?.let { One(c, it) } }
        val can = all.filter { it.st.actions and android.media.session.PlaybackState.ACTION_SEEK_TO != 0L }
        val o = can.firstOrNull { it.st.state == android.media.session.PlaybackState.STATE_PLAYING } ?: can.firstOrNull() ?: return "no"
        val now = o.st.position + if (o.st.state == android.media.session.PlaybackState.STATE_PLAYING) ((SystemClock.elapsedRealtime() - o.st.lastPositionUpdateTime) * o.st.playbackSpeed).toLong() else 0L
        o.c.javaClass.methods.first { it.name == "seekTo" }.invoke(o.c, "com.android.shell", (now + ms).coerceAtLeast(0L)); return "ok"
    }

    // ---- Mouse del sistema
    private var mouse: Uhid? = null
    private fun moveMouse(dx: Int, dy: Int, b: Int, wheel: Int, side: Int) {
        mouse?.report(ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN).put(1).put(b.toByte()).putShort(dx.toShort()).putShort(dy.toShort()).putShort(wheel.toShort()).putShort(side.toShort()).array())
    }

    private var game: GameBridge? = null; private var gameMap: IntArray? = null

    companion object {
        const val VERSION = 10
        private val MODS = arrayOf(intArrayOf(1, KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON), intArrayOf(4, KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON), intArrayOf(2, KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON), intArrayOf(8, KeyEvent.KEYCODE_META_LEFT, KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON))
        const val POINTER = 1; const val KEY = 2; const val MOUSE_ON = 3; const val MOUSE = 4; const val GAME_ON = 5; const val GAME_OFF = 6; const val TILT = 7; const val VIBRATE_PADS = 8; const val VERSION_ASK = 9
        const val PAD_OFF = 10; const val CLOSE_APP = 11; const val BRIGHT = 12; const val USB_GRANT = 13
        const val PAD_TRIGGERS = 30; const val SEE = 31; const val PEEK = 32; const val BOOST = 33; const val TOUCH = 14; const val PAD_KEY = 15; const val WIN_AT = 16; const val WIN_SET = 17; const val WATCH = 18; const val GAME_MAP = 19; const val WIN_LIST = 20; const val WIN_OPEN = 21; const val SEEK = 22; const val PAD_TOUCH = 23; const val PAD_INFO = 24; const val GAME_TUNE = 25; const val PAD_JOIN = 26; const val PAD_BONDS = 27; const val PAD_STAGE = 28; const val HEAR = 29
        /** Código con el que Shizuku pide cerrar el proceso. */
        const val DESTROY = 16777115
        const val HOVER = 0; const val DOWN = 1; const val MOVE = 2; const val UP = 3; const val SCROLL = 4; const val LEAVE = 5; const val CANCEL = 6

        fun shell(vararg c: String): String = ProcessBuilder(*c).redirectErrorStream(true).start().let { p -> val s = p.inputStream.bufferedReader().readText(); p.waitFor(); s.trim() }
        fun hex(s: String): ByteArray = s.filter { !it.isWhitespace() }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

        /** Mouse de 5 botones, movimiento de 16 bits y rueda vertical y horizontal de alta resolución (120 = una muesca). */
        private val MOUSE_MAP = hex("""
            05 01 09 02 A1 01 85 01 09 01 A1 00
            05 09 19 01 29 05 15 00 25 01 75 01 95 05 81 02 75 03 95 01 81 03
            05 01 09 30 09 31 16 01 80 26 FF 7F 75 10 95 02 81 06
            A1 02 85 02 09 48 15 00 25 01 35 01 45 78 75 02 95 01 A4 B1 02
            85 01 09 38 16 01 80 26 FF 7F 35 00 45 00 75 10 81 06 C0
            A1 02 85 02 09 48 B4 B1 02 35 00 45 00 75 04 B1 03
            85 01 05 0C 0A 38 02 16 01 80 26 FF 7F 75 10 95 01 81 06 C0
            C0 C0""")
    }
}

/** Un aparato virtual creado con uhid, la misma puerta que usa Android para los controles Bluetooth. */
class Uhid(name: String, vendor: Int, product: Int, bus: Int, map: ByteArray, private val onOutput: (ByteArray) -> Unit) {
    private val fd: FileDescriptor = Os.open("/dev/uhid", OsConstants.O_RDWR, 0)
    @Volatile private var open = true
    private val reader: Thread

    init {
        val b = ByteBuffer.allocate(280 + map.size).order(ByteOrder.nativeOrder())
        b.putInt(CREATE2); b.put(name.toByteArray().copyOf(127)); b.position(4 + 256)
        b.putShort(map.size.toShort()).putShort(bus.toShort()).putInt(vendor).putInt(product).putInt(1).putInt(0).put(map)
        Os.write(fd, b.array(), 0, b.capacity())
        reader = Thread({ listen() }, "uhid").apply { isDaemon = true; start() }
    }

    fun report(d: ByteArray) {
        if (!open) return
        val b = ByteBuffer.allocate(6 + d.size).order(ByteOrder.nativeOrder()); b.putInt(INPUT2).putShort(d.size.toShort()).put(d)
        synchronized(this) { if (open) Os.write(fd, b.array(), 0, b.capacity()) }
    }

    /** El kernel hace preguntas al crear el aparato; si nadie contesta se queda esperando. */
    private fun listen() {
        val buf = ByteBuffer.allocate(4380).order(ByteOrder.nativeOrder()); val poll = StructPollfd().apply { fd = this@Uhid.fd; events = OsConstants.POLLIN.toShort() }
        while (open) try {
            if (Os.poll(arrayOf(poll), 300) <= 0 || !open) continue
            buf.clear(); val n = Os.read(fd, buf); if (n <= 0) continue
            when (buf.getInt(0)) {
                OUTPUT -> { val size = buf.getShort(4 + 4096).toInt() and 0xFFFF; onOutput(buf.array().copyOfRange(4, 4 + size.coerceAtMost(4096))) }
                GET_REPORT -> write(ByteBuffer.allocate(12 + 4).order(ByteOrder.nativeOrder()).putInt(GET_REPLY).putInt(buf.getInt(4)).putShort(0).putShort(2).put(buf.get(8)).put(1))
                SET_REPORT -> write(ByteBuffer.allocate(10).order(ByteOrder.nativeOrder()).putInt(SET_REPLY).putInt(buf.getInt(4)).putShort(0))
            }
        } catch (e: Exception) { if (open) Thread.sleep(50) }
    }
    private fun write(b: ByteBuffer) = synchronized(this) { if (open) Os.write(fd, b.array(), 0, b.capacity()) }
    fun close() { synchronized(this) { if (!open) return; open = false }; if (Thread.currentThread() !== reader) reader.join(500); runCatching { Os.close(fd) } }

    companion object {
        const val BUS_VIRTUAL = 6; const val BUS_BLUETOOTH = 5
        private const val OUTPUT = 6; private const val GET_REPORT = 9; private const val GET_REPLY = 10; private const val CREATE2 = 11; private const val INPUT2 = 12; private const val SET_REPORT = 13; private const val SET_REPLY = 14
    }
}
