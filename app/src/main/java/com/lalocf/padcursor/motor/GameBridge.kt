package com.lalocf.padcursor.motor

import android.os.IBinder
import android.os.Parcel
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Puente para jugar: toma el control real para sí y le entrega al juego uno virtual igual, al que se le suma
 * el giro. Así el juego ve un solo joystick que ya viene inclinado, sin enterarse de nada más.
 * La vibración que pide el juego regresa al control real.
 * Con grab en false solo mira: el juego conserva su control y aquí se avisa qué se está presionando.
 */
class GameBridge(private val vendor: Int, private val product: Int, private val back: IBinder?, private val grab: Boolean = true) {
    /** A quién avisarle cómo va el control. */
    @Volatile var watcher: IBinder? = null
    private var fd: FileDescriptor? = null
    private var out: Uhid? = null
    @Volatile private var open = false
    private var thread: Thread? = null

    private class Axis(val min: Int, val max: Int, val now: Int)
    private val axes = HashMap<Int, Axis>()
    private val value = HashMap<Int, Int>()
    private var buttons = 0
    // Botones cambiados: a cuál va cada uno, cuáles se repiten solos, y ajustes de los joysticks.
    @Volatile private var map: IntArray? = null; private val since = LongArray(19); private var before = 0; @Volatile private var ticking = false; private var phase = 0
    /** De cada joystick: zona muerta, forma de la curva, desde dónde cuenta como a fondo, y con cuánto empieza. */
    @Volatile private var tune: FloatArray? = null
    fun tune(t: FloatArray?) { tune = t; if (open && grab) send() }
    private fun stick(cx: Int, cy: Int, o: Int, out: FloatArray, at: Int) {
        val x = axis(cx); val y = axis(cy); val t = tune; if (t == null) { out[at] = x; out[at + 1] = y; return }
        val m = Math.hypot(x.toDouble(), y.toDouble()).toFloat(); val dz = t[o]; if (m <= dz || m == 0f) { out[at] = 0f; out[at + 1] = 0f; return }
        val v = Math.pow(((m - dz) / (t[o + 2] - dz).coerceAtLeast(0.05f)).coerceIn(0f, 1f).toDouble(), t[o + 1].toDouble()).toFloat(); val k = (t[o + 3] + (1f - t[o + 3]) * v) / m
        out[at] = x * k; out[at + 1] = y * k
    }
    private val st = FloatArray(4)
    private fun sticks(r: Boolean): FloatArray {
        stick(0, 1, 0, st, 0); stick(if (r) 3 else 2, if (r) 4 else 5, 4, st, 2); val f = flips; if (f == 0) return st
        if (f and 8 != 0) { val a = st[0]; val b = st[1]; st[0] = st[2]; st[1] = st[3]; st[2] = a; st[3] = b }
        if (f and 1 != 0) st[1] = -st[1]; if (f and 2 != 0) st[3] = -st[3]; if (f and 4 != 0) st[2] = -st[2]; return st
    }
    private val flips get() = tune?.get(12)?.toInt() ?: 0
    /** Los dos gatillos con el recorrido que se haya elegido, y cambiados de lado si así se pidió. */
    private val tg = FloatArray(2)
    private fun triggers(r: Boolean): FloatArray {
        val a = pull(if (r) 2 else 10, 8); val b = pull(if (r) 5 else 9, 9); val t = tune; if (t == null) { tg[0] = a; tg[1] = b; return tg }
        fun k(v: Float, o: Int) = ((v - t[o]) / (t[o + 1] - t[o]).coerceAtLeast(0.02f)).coerceIn(0f, 1f)
        val x = k(a, 8); val y = k(b, 10)
        if (flips and 16 != 0) { tg[0] = y; tg[1] = x } else { tg[0] = x; tg[1] = y }; return tg
    }
    /** El aviso de "presionado" que traen algunos gatillos además de su recorrido. */
    private fun keysNow(): Int { val b = buttons; return if (flips and 16 == 0) b else (b and 0x300.inv()) or (if (b and 0x100 != 0) 0x200 else 0) or (if (b and 0x200 != 0) 0x100 else 0) }
    fun remap(m: IntArray?) { map = m; if (open && grab) send() }
    @Volatile private var steer = 0f; @Volatile private var aimX = 0f; @Volatile private var aimY = 0f

    /** Regresa "" si empezó, o el motivo por el que no pudo. */
    fun start(): String {
        val node = find() ?: return "no se encontró el control"
        val f = Os.open(node, OsConstants.O_RDONLY, 0); fd = f   // Shizuku solo puede abrirlo para leer; con eso basta para tomarlo.
        if (!grab) { open = true; thread = Thread({ loop(f) }, "mirar").apply { isDaemon = true; start() }; return "" }
        // EVIOCGRAB: desde aquí Android deja de recibir el control real; al cerrar el archivo lo recupera.
        val take = Os::class.java.getMethod("ioctlInt", FileDescriptor::class.java, Int::class.javaPrimitiveType)
        try { take.invoke(null, f, 0x40044590) } catch (e: Exception) { runCatching { Os.close(f) }; fd = null; return "no se pudo tomar el control: ${e.cause ?: e}" }
        out = Uhid("PadCursor Gamepad", 0x045e, 0x0b13, Uhid.BUS_BLUETOOTH, MAP) { d -> rumble(d) }
        open = true
        thread = Thread({ loop(f) }, "puente").apply { isDaemon = true; priority = Thread.MAX_PRIORITY; start() }
        return ""
    }

    private fun find(): String? {
        var path = ""; var ven = -1; var pro = -1; var name = ""; var hasA = false; var section = 0
        val found = ArrayList<Pair<String, HashMap<Int, Axis>>>(); var abs = HashMap<Int, Axis>()
        fun flush() { if (path.isNotEmpty() && ven == vendor && pro == product && hasA && 0 in abs && !name.startsWith("PadCursor")) found.add(path to abs) }
        for (l in MotorServer.shell("getevent", "-i").lines()) {
            if (l.startsWith("add device")) { flush(); path = l.substringAfter(": ").trim(); ven = -1; pro = -1; name = ""; hasA = false; section = 0; abs = HashMap(); continue }
            val t = l.trim()
            when {
                t.startsWith("vendor") -> ven = t.substringAfter("vendor").trim().toIntOrNull(16) ?: -1
                t.startsWith("product") -> pro = t.substringAfter("product").trim().toIntOrNull(16) ?: -1
                t.startsWith("name:") -> name = t.substringAfter('"').substringBefore('"')
                t.startsWith("KEY (") -> section = 1
                t.startsWith("ABS (") -> section = 2
                t.contains(" (") && t.contains("):") -> section = 0
            }
            val body = if (t.contains("):")) t.substringAfter("):").trim() else t
            if (section == 1 && body.split(Regex("\\s+")).any { it.trimEnd('*') == "0130" }) hasA = true
            if (section == 2) Regex("^([0-9a-f]{4})\\s*: value (-?\\d+), min (-?\\d+), max (-?\\d+)").find(body)?.let { m ->
                val (c, v, a, b) = m.destructured; abs[c.toInt(16)] = Axis(a.toInt(), b.toInt(), v.toInt())
            }
        }
        flush()
        val f = found.firstOrNull() ?: return null
        // Un mando son varios aparatos (botones, pad, sensores): solo cuentan las posiciones del de los botones.
        axes.putAll(f.second); f.second.forEach { (c, a) -> value[c] = a.now }; return f.first
    }

    private fun loop(f: FileDescriptor) {
        val raw = ByteArray(24 * 64); val b = ByteBuffer.wrap(raw).order(ByteOrder.nativeOrder())
        val poll = StructPollfd().apply { fd = f; events = OsConstants.POLLIN.toShort() }
        send(); var told = 0L; var dirty = true
        while (open) try {
            val got = Os.poll(arrayOf(poll), if (ticking) 6 else if (dirty && watcher != null) 12 else 200) > 0
            if (ticking && !got) send(true)
            // Para dibujarlo basta con avisar unas 60 veces por segundo.
            if (dirty && watcher != null) { val t = android.os.SystemClock.uptimeMillis(); if (t - told >= 14) { told = t; dirty = false; tell() } }
            if (!got) continue
            val n = Os.read(f, raw, 0, raw.size); if (n <= 0) break
            for (i in 0 until n / 24) {
                val type = b.getShort(i * 24 + 16).toInt(); val code = b.getShort(i * 24 + 18).toInt() and 0xFFFF; val v = b.getInt(i * 24 + 20)
                when (type) {
                    0 -> if (code == 0) { dirty = true; send() }
                    1 -> { val k = swap(code) - 0x130; if (k in 0..14) buttons = if (v != 0) buttons or (1 shl k) else buttons and (1 shl k).inv() }
                    3 -> value[code] = v
                }
            }
        } catch (e: Exception) { if (open) { android.util.Log.w("PadCursor", "Puente: $e"); break } }
    }
    /** En los mandos de Sony, Linux pone el triángulo donde Android espera la X. */
    private fun swap(c: Int) = if (vendor == 0x054c) when (c) { 0x133 -> 0x134; 0x134 -> 0x133; else -> c } else c

    private fun axis(c: Int): Float { val a = axes[c] ?: return 0f; val v = value[c] ?: return 0f; val mid = (a.max + a.min) / 2f; return ((v - mid) / ((a.max - a.min) / 2f)).coerceIn(-1f, 1f) }
    private fun trigger(c: Int): Float { val a = axes[c] ?: return 0f; return (((value[c] ?: a.min) - a.min).toFloat() / (a.max - a.min).coerceAtLeast(1)).coerceIn(0f, 1f) }

    private fun tell() {
        val w = watcher ?: return; val r = 3 in axes && 4 in axes; val p = Parcel.obtain()
        try {
            p.writeFloatArray(floatArrayOf(axis(0), axis(1), axis(if (r) 3 else 2), axis(if (r) 4 else 5), pull(if (r) 2 else 10, 8), pull(if (r) 5 else 9, 9)))
            p.writeInt(value[0x10]?.coerceIn(-1, 1) ?: 0); p.writeInt(value[0x11]?.coerceIn(-1, 1) ?: 0); p.writeInt(buttons); w.transact(2, p, null, IBinder.FLAG_ONEWAY)
        } catch (_: Exception) { watcher = null } finally { p.recycle() }
    }
    private fun pull(axisCode: Int, digital: Int) = maxOf(trigger(axisCode), if (axisCode !in axes && buttons and (1 shl digital) != 0) 1f else 0f)

    fun tilt(s: Float, x: Float, y: Float) { steer = s; aimX = x; aimY = y; if (open) send() }

    /** Lo que está presionado, contando gatillos y cruceta, en el orden de Swap.ORDER. */
    private fun pressed(l: Float, r: Float, hx: Int, hy: Int): Int {
        var b = buttons and 0x300.inv(); if (l > 0.35f) b = b or 0x100; if (r > 0.35f) b = b or 0x200
        if (hy < 0) b = b or (1 shl 15) else if (hy > 0) b = b or (1 shl 16); if (hx < 0) b = b or (1 shl 17) else if (hx > 0) b = b or (1 shl 18)
        return b
    }
    // A dónde fue cada botón al presionarse: si la capa se suelta antes que él, no brinca a otra cosa a medio camino.
    private val goes = IntArray(19); private var layerAt = 0L; private var layerUsed = false; private var tapUntil = 0L
    /** El reporte con los botones cambiados. tick = solo por si le toca a uno de los que se repiten. */
    private fun sendMapped(m: IntArray, tick: Boolean) {
        val r = 3 in axes && 4 in axes; val two = triggers(r); val l2 = two[0]; val r2 = two[1]; val now = android.os.SystemClock.uptimeMillis(); val deepL = m[42]; val deepR = m[43]; val edge = m[45] / 100f
        var src = pressed(l2, r2, value[0x10]?.coerceIn(-1, 1) ?: 0, value[0x11]?.coerceIn(-1, 1) ?: 0); if (deepL >= 0 && l2 > 0.12f) src = src or 0x100; if (deepR >= 0 && r2 > 0.12f) src = src or 0x200
        val fresh = src and before.inv(); val gone = before and src.inv(); before = src; val lay = m[22]; val up = lay >= 0 && src and (1 shl lay) != 0
        if (lay >= 0) {
            if (fresh and (1 shl lay) != 0) { layerAt = now; layerUsed = false }; if (up && fresh and (1 shl lay).inv() != 0) layerUsed = true
            // Un toque corto sin nada más sigue siendo el botón de siempre.
            if (gone and (1 shl lay) != 0 && !layerUsed && now - layerAt < 300) tapUntil = now + 70
        }
        val turbo = m[19]; val half = m[21].coerceAtLeast(15); var out = 0; var beat = 0
        for (i in 0..18) {
            val bit = 1 shl i; if (src and bit == 0) continue; if (fresh and bit != 0) { since[i] = now; goes[i] = if (up && m[23 + i] != -2) m[23 + i] else m[i] }; if (i == lay) continue
            if (turbo and bit != 0) { if (((now - since[i]) / half) % 2 != 0L) continue; beat = beat or bit }; if (goes[i] in 0..18) out = out or (1 shl goes[i])
        }
        fun bottom(i: Int, v: Float, deep: Int) { if (deep >= 0 && v >= edge) { if (m[44] == 1 && goes[i] in 0..18) out = out and (1 shl goes[i]).inv(); out = out or (1 shl deep) } }
        bottom(8, l2, deepL); bottom(9, r2, deepR); val tap = now < tapUntil; if (tap && m[lay] in 0..18) out = out or (1 shl m[lay])
        ticking = src and turbo != 0 || tap; if (tap) beat = beat or (1 shl 30)
        if (tick && beat == phase) return; phase = beat
        fun trig(i: Int, v: Float, deep: Int): Float { val own = src and (1 shl i) != 0 && goes[i] == i && i != lay && turbo and (1 shl i) == 0; val on = out and (1 shl i) != 0; return if (own && deep < 0) maxOf(v, if (on && src and (1 shl i) == 0) 1f else 0f) else if (on) 1f else if (src and (1 shl i) == 0 && m[i] == i && deep < 0 && i != lay) v else 0f }
        val lt = trig(8, l2, deepL); val rt = trig(9, r2, deepR)
        // Los que no tienen botón digital en el gatillo tampoco lo mandan aquí.
        if (goes[8] == 8 && src and 0x100 != 0 && keysNow() and 0x100 == 0) out = out and 0x100.inv(); if (goes[9] == 9 && src and 0x200 != 0 && keysNow() and 0x200 == 0) out = out and 0x200.inv()
        val s = m[20]; val q = sticks(r); val a = if (s and 1 != 0) floatArrayOf(q[2], q[3], q[0], q[1]) else floatArrayOf(q[0], q[1], q[2], q[3]); if (s and 2 != 0) a[3] = -a[3]
        report(a[0] + steer, a[1], a[2] + aimX, a[3] + aimY, lt, rt, (if (out and (1 shl 18) != 0) 1 else 0) - (if (out and (1 shl 17) != 0) 1 else 0), (if (out and (1 shl 16) != 0) 1 else 0) - (if (out and (1 shl 15) != 0) 1 else 0), out and 0x7FFF)
    }
    @Synchronized private fun send(tick: Boolean = false) {
        if (!grab) return
        map?.let { sendMapped(it, tick); return }; ticking = false
        val r = 3 in axes && 4 in axes   // RX y RY: entonces Z y RZ son los gatillos
        val q = sticks(r); val two = triggers(r); report(q[0] + steer, q[1], q[2] + aimX, q[3] + aimY, two[0], two[1], value[0x10]?.coerceIn(-1, 1) ?: 0, value[0x11]?.coerceIn(-1, 1) ?: 0, keysNow())
    }
    private fun report(lx: Float, ly: Float, rx: Float, ry: Float, lt: Float, rt: Float, hx: Int, hy: Int, keys: Int) {
        val d = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
        fun put(v: Float) { d.putShort(((v.coerceIn(-1f, 1f) + 1f) * 32767.5f).toInt().coerceIn(0, 65535).toShort()) }
        d.put(1)
        put(lx); put(ly); put(rx); put(ry); d.putShort((lt * 1023).toInt().toShort()); d.putShort((rt * 1023).toInt().toShort())
        d.put(HAT[(hy + 1) * 3 + hx + 1].toByte()); d.putShort(keys.toShort())
        synchronized(this) { out?.report(d.array()) }
    }

    private fun rumble(d: ByteArray) {
        if (d.size < 6 || d[0].toInt() != 3) return
        val p = Parcel.obtain()
        try { p.writeInt(d[4].toInt() and 0xFF); p.writeInt(d[5].toInt() and 0xFF); p.writeInt(if (d.size > 6) d[6].toInt() and 0xFF else 0); back?.transact(1, p, null, IBinder.FLAG_ONEWAY) } catch (_: Exception) {} finally { p.recycle() }
    }

    fun close() {
        open = false
        if (Thread.currentThread() !== thread) thread?.join(500)
        fd?.let { runCatching { Os.close(it) } }; fd = null
        out?.close(); out = null
    }

    companion object {
        /** 19 destinos, los que se repiten, ajustes de joysticks (1 intercambiar, 2 invertir cámara), milisegundos de cada repetición, botón de la capa, 19 destinos con la capa, lo del fondo de cada gatillo, si eso quita lo primero y en qué punto empieza. */
        const val MAP_SIZE = 46; const val TUNE_SIZE = 13
        private val HAT = intArrayOf(8, 1, 2, 7, 0, 3, 6, 5, 4)
        /** Dos joysticks de 16 bits, dos gatillos, cruceta, 15 botones y salida de vibración. */
        private val MAP = MotorServer.hex("""
            05 01 09 05 A1 01 85 01
            09 01 A1 00 09 30 09 31 15 00 27 FF FF 00 00 95 02 75 10 81 02 C0
            09 01 A1 00 09 32 09 35 15 00 27 FF FF 00 00 95 02 75 10 81 02 C0
            05 02 09 C5 15 00 26 FF 03 95 01 75 10 81 02
            05 02 09 C4 15 00 26 FF 03 95 01 75 10 81 02
            05 01 09 39 15 01 25 08 35 00 46 3B 01 66 14 00 75 04 95 01 81 42
            75 04 95 01 15 00 25 00 35 00 45 00 65 00 81 03
            05 09 19 01 29 0F 15 00 25 01 75 01 95 0F 81 02 15 00 25 00 75 01 95 01 81 03
            05 0F 09 21 85 03 A1 02
            09 97 15 00 25 01 75 04 95 01 91 02 15 00 25 00 75 04 95 01 91 03
            09 70 15 00 25 64 75 08 95 04 91 02
            09 50 66 01 10 55 0E 15 00 26 FF 00 75 08 95 01 91 02
            09 A7 15 00 26 FF 00 75 08 95 01 91 02
            65 00 55 00 09 7C 15 00 26 FF 00 75 08 95 01 91 02 C0
            C0""")
    }
}
