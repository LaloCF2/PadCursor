package com.lalocf.padcursor.motor

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report
import java.util.concurrent.CopyOnWriteArraySet
import rikka.shizuku.Shizuku

/** Enlace con el motor avanzado. Si Shizuku no está, todo lo demás de PadCursor sigue igual. */
object Motor {
    enum class State { MISSING, STOPPED, ASK, STARTING, READY }
    var state = State.MISSING; private set
    val ready get() = state == State.READY && Prefs.motor
    private var ctx: Context? = null
    private var server: IBinder? = null
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }
    private fun set(s: State) { if (state != s) { state = s; listeners.forEach { it() } } }

    const val SHIZUKU = "moe.shizuku.privileged.api"
    private fun installed() = runCatching { ctx!!.packageManager.getApplicationInfo(SHIZUKU, 0) }.isSuccess

    fun init(c: Context) {
        ctx = c.applicationContext
        runCatching {
            Shizuku.addBinderReceivedListenerSticky { check() }
            Shizuku.addBinderDeadListener { server = null; check() }
            Shizuku.addRequestPermissionResultListener { _, _ -> check() }
        }.onFailure { Report.note("Shizuku: $it") }
        check()
    }

    /** Vuelve a ver en qué va y se conecta si ya puede. */
    fun check() {
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        when {
            !alive -> { server = null; set(if (installed()) State.STOPPED else State.MISSING) }
            runCatching { Shizuku.checkSelfPermission() }.getOrDefault(PackageManager.PERMISSION_DENIED) != PackageManager.PERMISSION_GRANTED -> set(State.ASK)
            server?.isBinderAlive == true -> set(State.READY)
            state != State.STARTING -> bind()
        }
    }
    fun ask() { runCatching { Shizuku.requestPermission(7) }.onFailure { Report.note("Permiso de Shizuku: $it") } }

    private val link = object : ServiceConnection {
        override fun onServiceConnected(n: ComponentName?, b: IBinder?) {
            if (b == null || !b.pingBinder()) return
            server = b; Report.note("Motor avanzado listo"); set(State.READY)
        }
        override fun onServiceDisconnected(n: ComponentName?) { server = null; if (state == State.READY || state == State.STARTING) set(State.STOPPED); check() }
    }
    private fun bind() {
        set(State.STARTING)
        runCatching {
            Shizuku.bindUserService(Shizuku.UserServiceArgs(ComponentName(ctx!!, MotorServer::class.java)).daemon(false).processNameSuffix("motor").tag("motor").version(MotorServer.VERSION), link)
        }.onFailure { Report.note("Motor avanzado: $it"); set(State.STOPPED) }
    }

    /** Orden sin esperar respuesta: se usa en cada cuadro. */
    private inline fun post(code: Int, fill: Parcel.() -> Unit) {
        val s = server ?: return; val p = Parcel.obtain()
        try { p.fill(); s.transact(code, p, null, IBinder.FLAG_ONEWAY) } catch (e: Exception) { server = null; check() } finally { p.recycle() }
    }
    private inline fun <T> call(code: Int, fill: Parcel.() -> Unit, read: Parcel.() -> T): T? {
        val s = server ?: return null; val p = Parcel.obtain(); val r = Parcel.obtain()
        return try { p.fill(); s.transact(code, p, r, 0); r.read() } catch (e: Exception) { Report.note("Motor: $e"); null } finally { p.recycle(); r.recycle() }
    }

    fun pointer(kind: Int, display: Int, x: Float, y: Float, button: Int = 1, touch: Boolean = false, h: Float = 0f, v: Float = 0f) =
        post(MotorServer.POINTER) { writeInt(kind); writeInt(display); writeFloat(x); writeFloat(y); writeInt(button); writeInt(if (touch) 1 else 0); writeFloat(h); writeFloat(v) }
    fun key(code: Int, display: Int, mods: Int = 0) = post(MotorServer.KEY) { writeInt(code); writeInt(display); writeInt(mods) }
    /** Adelanta o regresa lo que suena. Regresa "ok" si la app lo permite. */
    fun seek(ms: Int) = call(MotorServer.SEEK, { writeInt(ms) }) { readString() }

    private var mouseOn = false
    fun systemMouse(on: Boolean) { if (mouseOn == on && (!on || server != null)) return; mouseOn = on; post(MotorServer.MOUSE_ON) { writeInt(if (on) 1 else 0) } }
    fun lost() { mouseOn = false }
    fun mouse(dx: Int, dy: Int, buttons: Int, wheel: Int = 0, side: Int = 0) = post(MotorServer.MOUSE) { writeInt(dx); writeInt(dy); writeInt(buttons); writeInt(wheel); writeInt(side) }

    /** Regresa null si el puente quedó andando, o el motivo si no. */
    fun gameOn(vendor: Int, product: Int, onRumble: (strong: Int, weak: Int, ms: Int) -> Unit): String? {
        val back = object : Binder() {
            override fun onTransact(code: Int, d: Parcel, r: Parcel?, f: Int): Boolean { if (code != 1) return super.onTransact(code, d, r, f); onRumble(d.readInt(), d.readInt(), d.readInt() * 10); return true }
        }
        return (call(MotorServer.GAME_ON, { writeInt(vendor); writeInt(product); writeStrongBinder(back) }) { readString() } ?: "sin respuesta").ifEmpty { null }
    }
    /** Qué botón hace de cuál en el juego; null los deja como son. */
    fun gameMap(m: IntArray?) = post(MotorServer.GAME_MAP) { writeIntArray(m) }
    /** Joysticks a la medida del juego; null los deja como son. */
    fun gameTune(t: FloatArray?) = post(MotorServer.GAME_TUNE) { writeFloatArray(t) }
    fun gameOff() { call(MotorServer.GAME_OFF, {}) { readInt() } }
    fun tilt(steer: Float, x: Float, y: Float) = post(MotorServer.TILT) { writeFloat(steer); writeFloat(x); writeFloat(y) }
    /** Desconecta el control por Bluetooth, con lo que se apaga. Regresa "ok|su dirección" o el motivo. Con [back], queda listo para volver solo. */
    fun padOff(device: Int, back: Boolean) = call(MotorServer.PAD_OFF, { writeInt(device); writeInt(if (back) 1 else 0) }) { readString() } ?: "sin respuesta"
    /** Pide conectar un control ya vinculado: "ok", "ya" si lo estaba, o el motivo. */
    fun padJoin(address: String) = call(MotorServer.PAD_JOIN, { writeString(address) }) { readString() } ?: "sin respuesta"
    class Bond(val address: String, val on: Boolean, val name: String)
    /** Controles vinculados por Bluetooth, prendidos o no. */
    fun padBonds(): List<Bond> = call(MotorServer.PAD_BONDS, {}) { readString() }.orEmpty().lines().mapNotNull { l -> val p = l.split('|'); if (p.size == 3) Bond(p[0], p[1] == "1", p[2]) else { if (l.isNotEmpty()) Report.note("Controles vinculados: $l"); null } }
    /** 1 mientras se espera a que se apague, 2 cuando ya se puede prender. */
    fun padStage() = call(MotorServer.PAD_STAGE, {}) { readInt() } ?: 0
    /** Motores de los gatillos de un Xbox, de 0 a 100. "ok" o el motivo. */
    fun padTriggers(device: Int, left: Int, right: Int, ms: Int) = call(MotorServer.PAD_TRIGGERS, { writeInt(device); writeInt(left); writeInt(right); writeInt(ms) }) { readString() } ?: "sin respuesta"
    /** Mide lo que suena en el equipo: graves, medios, agudos (0 a 255) y si cayó un golpe. Con null deja de oír. Regresa el motivo si no se pudo. */
    fun hear(how: Int = 0, fine: ((com.lalocf.padcursor.core.Heard, ByteArray?) -> Unit)? = null, f: ((Int, Int, Int, Boolean, Int) -> Unit)?): String? {
        val b = f?.let { g -> object : Binder() { override fun onTransact(code: Int, d: Parcel, r: Parcel?, fl: Int): Boolean { if (code == 5) { val j = d.readFloat(); val l = d.readFloat(); val s = d.readFloat(); val b = d.createByteArray(); val p = d.createByteArray(); if (b != null && b.size == com.lalocf.padcursor.core.Spectrum.BANDS) fine?.invoke(com.lalocf.padcursor.core.Heard(j, l, s, b), p); return true }; if (code != 4) return super.onTransact(code, d, r, fl); g(d.readInt(), d.readInt(), d.readInt(), d.readInt() == 1, d.readInt()); return true } } }
        return (call(MotorServer.HEAR, { writeStrongBinder(b); writeInt(how) }) { readString() } ?: "sin respuesta").ifEmpty { null }
    }
    /** Mira la pantalla en chico. [f] recibe cuadros por segundo, qué tan roja está, qué tan clara, y cuánto se ve de cada color pedido. Con null deja de mirar. */
    fun see(display: Int, w: Int, h: Int, zones: FloatArray, colors: IntArray, f: ((FloatArray) -> Unit)?): String? {
        val b = f?.let { g -> object : Binder() { override fun onTransact(code: Int, d: Parcel, r: Parcel?, fl: Int): Boolean { if (code != 6) return super.onTransact(code, d, r, fl); d.createFloatArray()?.let(g); return true } } }
        return (call(MotorServer.SEE, { writeStrongBinder(b); writeInt(display); writeInt(w); writeInt(h); writeFloatArray(zones); writeIntArray(colors) }) { readString() } ?: "sin respuesta").ifEmpty { null }
    }
    /** Ancho, alto y puntos de un pedazo de la pantalla, mientras se está mirando. */
    fun peek(z: FloatArray): IntArray? = call(MotorServer.PEEK, { writeFloatArray(z) }) { createIntArray() }?.takeIf { it.size > 2 && it.size == 2 + it[0] * it[1] }
    /** Ajustes de rendimiento del equipo; qué hace cada número está en Boost. */
    fun boost(what: Int, pkg: String = "", n: Int = 0): String = call(MotorServer.BOOST, { writeInt(what); writeString(pkg); writeInt(n) }) { readString() } ?: "sin respuesta"
    fun closeApp(pkg: String) = call(MotorServer.CLOSE_APP, { writeString(pkg) }) { readString() }
    /** Sube o baja el brillo de la pantalla; regresa cómo quedó, de 0 a 100. */
    fun bright(step: Int) = call(MotorServer.BRIGHT, { writeInt(step) }) { readString() }?.toIntOrNull()
    /** Un dedo de varios: kind es DOWN, MOVE, UP o CANCEL de MotorServer. */
    fun touch(kind: Int, id: Int, display: Int, x: Float, y: Float) = post(MotorServer.TOUCH) { writeInt(kind); writeInt(id); writeInt(display); writeFloat(x); writeFloat(y) }
    fun padKey(code: Int, down: Boolean, display: Int) = post(MotorServer.PAD_KEY) { writeInt(code); writeInt(if (down) 1 else 0); writeInt(display) }
    /** Número de la ventana suelta en ese punto y sus orillas, o null si no hay. */
    fun windowAt(display: Int, x: Int, y: Int): Pair<Int, android.graphics.Rect>? {
        val s = call(MotorServer.WIN_AT, { writeInt(display); writeInt(x); writeInt(y) }) { readString() } ?: return null
        val n = s.split(',').mapNotNull { it.toIntOrNull() }; if (n.size != 5) { if (s.isNotEmpty()) Report.note("Ventana: $s"); return null }
        return n[0] to android.graphics.Rect(n[1], n[2], n[3], n[4])
    }
    class Win(val task: Int, val pkg: String, val bounds: android.graphics.Rect)
    /** Ventanas sueltas de esa pantalla, la de encima primero. */
    fun windows(display: Int): List<Win> = call(MotorServer.WIN_LIST, { writeInt(display) }) { readString() }.orEmpty().lines().mapNotNull { l ->
        val p = l.split('|'); val b = p.getOrNull(2)?.split(',')?.mapNotNull { it.toIntOrNull() }; if (p.size != 3 || b?.size != 4) { if (l.startsWith("error")) Report.note("Ventanas: $l"); null } else Win(p[0].toIntOrNull() ?: return@mapNotNull null, p[1], android.graphics.Rect(b[0], b[1], b[2], b[3]))
    }
    fun openWindow(component: String, display: Int) = call(MotorServer.WIN_OPEN, { writeString(component); writeInt(display) }) { readString() }
    private fun Parcel.window(id: Int, r: android.graphics.Rect) { writeInt(id); writeInt(r.left); writeInt(r.top); writeInt(r.right); writeInt(r.bottom) }
    fun moveWindow(id: Int, r: android.graphics.Rect) = post(MotorServer.WIN_SET) { window(id, r) }
    /** Igual, pero espera y dice si Android lo permitió. */
    fun canMove(id: Int, r: android.graphics.Rect): Boolean { val a = call(MotorServer.WIN_SET, { window(id, r) }) { readString() }; if (a != "ok") Report.note("Mover ventana: $a"); return a == "ok" }
    /** Avisa cómo va el control aunque lo esté usando un juego; con null deja de mirar. */
    fun watch(vendor: Int, product: Int, f: ((FloatArray, Int, Int, Int) -> Unit)?) {
        val b = f?.let { g -> object : Binder() { override fun onTransact(code: Int, d: Parcel, r: Parcel?, fl: Int): Boolean { if (code != 2) return super.onTransact(code, d, r, fl); val a = d.createFloatArray() ?: return true; if (a.size == 6) g(a, d.readInt(), d.readInt(), d.readInt()); return true } } }
        post(MotorServer.WATCH) { writeInt(vendor); writeInt(product); writeStrongBinder(b) }
    }
    /**
     * Toma el pad táctil para que Android no saque su flecha. Avisa los dedos puestos (número, x, y de cada uno) y si está presionado.
     * Regresa null si se pudo; con f en null lo suelta.
     */
    fun padTouch(vendor: Int, product: Int, f: ((FloatArray, Boolean) -> Unit)?): String? {
        val b = f?.let { g -> object : Binder() { override fun onTransact(code: Int, d: Parcel, r: Parcel?, fl: Int): Boolean { if (code != 3) return super.onTransact(code, d, r, fl); val n = d.readInt().coerceIn(0, 2); val a = FloatArray(n * 3); for (i in 0 until n) { a[i * 3] = d.readInt().toFloat(); a[i * 3 + 1] = d.readFloat(); a[i * 3 + 2] = d.readFloat() }; g(a, d.readInt() == 1); return true } } }
        return (call(MotorServer.PAD_TOUCH, { writeInt(vendor); writeInt(product); writeStrongBinder(b) }) { readString() } ?: "sin respuesta").ifEmpty { null }
    }
    fun padInfo(vendor: Int, product: Int) = call(MotorServer.PAD_INFO, { writeInt(vendor); writeInt(product) }) { readString() }
    fun usbGrant(name: String) = call(MotorServer.USB_GRANT, { writeString(name); writeInt(android.os.Process.myUid()) }) { readString() }
    fun vibratePads(on: Boolean) = call(MotorServer.VIBRATE_PADS, { writeInt(if (on) 1 else 0) }) { readString() }
}
