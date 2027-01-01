package com.lalocf.padcursor.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.core.Spot
import com.lalocf.padcursor.core.SpotKind
import com.lalocf.padcursor.motor.Motor
import com.lalocf.padcursor.motor.MotorServer
import kotlin.math.hypot

/** Varios dedos independientes sobre la pantalla. */
interface Fingers { fun down(id: Int, x: Float, y: Float); fun move(id: Int, x: Float, y: Float); fun up(id: Int); fun clear() }

/** Con el modo avanzado cada dedo se manda en el momento, sin esperar a los demás. */
class DirectFingers(private val display: Int) : Fingers {
    override fun down(id: Int, x: Float, y: Float) = Motor.touch(MotorServer.DOWN, id, display, x, y)
    override fun move(id: Int, x: Float, y: Float) = Motor.touch(MotorServer.MOVE, id, display, x, y)
    override fun up(id: Int) = Motor.touch(MotorServer.UP, id, display, 0f, 0f)
    override fun clear() = Motor.touch(MotorServer.CANCEL, 0, display, 0f, 0f)
}

/**
 * Sin el modo avanzado se encadenan gestos cortos con todos los dedos juntos. Un dedo nuevo espera a que acabe el
 * trazo en curso, unos cuantos milisegundos.
 */
class GestureFingers(private val sv: AccessibilityService, private val display: Int, private val onCut: () -> Unit) : Fingers {
    private class F(var x: Float, var y: Float) { var cx = x.toInt(); var cy = y.toInt(); var stroke: StrokeDescription? = null; var seen = false; var up = false; var again: FloatArray? = null; var tap = false; var side = 1 }
    private val main = Handler(Looper.getMainLooper()); private val fs = LinkedHashMap<Int, F>(); private var flying = false; private var epoch = 0
    override fun down(id: Int, x: Float, y: Float) { val f = fs[id]; if (f == null) fs[id] = F(x, y) else if (f.up) { f.again = floatArrayOf(x, y); f.tap = false } else { f.x = x; f.y = y }; pump() }
    override fun move(id: Int, x: Float, y: Float) { val f = fs[id] ?: return; f.again?.let { it[0] = x; it[1] = y } ?: run { f.x = x; f.y = y } }
    override fun up(id: Int) { val f = fs[id] ?: return; if (f.up) { if (f.again != null) f.tap = true; return }; f.up = true; pump() }
    override fun clear() { fs.values.forEach { it.up = true; it.again = null }; pump() }

    private fun pump() {
        if (flying || fs.isEmpty()) return
        val g = GestureDescription.Builder().setDisplayId(display); val going = fs.values.any { it.stroke != null }; val closing = ArrayList<Int>()
        for ((id, f) in fs) {
            val old = f.stroke; val path = Path().apply { moveTo(f.cx.toFloat(), f.cy.toFloat()) }
            f.stroke = when {
                // Android no admite un dedo nuevo en el mismo instante en que continúa otro.
                old == null -> StrokeDescription(path, if (going) 1 else 0, T - 1, true)
                f.up && f.seen -> { closing.add(id); old.continueStroke(path, 0, T, false) }
                else -> { var nx = f.x.toInt().coerceAtLeast(0); val ny = f.y.toInt().coerceAtLeast(0); if (nx == f.cx && ny == f.cy) { nx = (nx + f.side).coerceAtLeast(0); f.side = -f.side }; path.lineTo(nx.toFloat(), ny.toFloat()); f.cx = nx; f.cy = ny; old.continueStroke(path, 0, T, true) }
            }
            g.addStroke(f.stroke!!)
        }
        flying = true; val e = epoch
        val ok = sv.dispatchGesture(g.build(), object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) {
                if (e != epoch) return; flying = false
                fs.values.forEach { it.seen = true }
                // Un toque muy rápido que llegó mientras se cerraba el anterior: se hace completo.
                for (id in closing) { val o = fs.remove(id) ?: continue; val a = o.again; if (a != null) fs[id] = F(a[0], a[1]).apply { up = o.tap } }
                pump()
            }
            override fun onCancelled(d: GestureDescription?) { if (e == epoch) cut() }
        }, main)
        if (!ok) main.post { if (e == epoch) cut() }
    }
    /** Android soltó todos los dedos: se vuelven a poner los que siguen presionados. */
    private fun cut() {
        epoch++; flying = false; val keep = fs.filterValues { !it.up || it.again != null }.mapValues { (_, f) -> f.again?.let { a -> F(a[0], a[1]).apply { up = f.tap } } ?: F(f.x, f.y) }
        fs.clear(); fs.putAll(keep); onCut(); main.postDelayed({ pump() }, 30)
    }
    private companion object { const val T = 12L }
}

/** Convierte los botones y joysticks en toques sobre los lugares que eligió el usuario. */
class TouchPlayer(private val sv: PadService) : Choreographer.FrameCallback {
    private var spots = emptyMap<String, Spot>(); private var fingers: Fingers? = null; private var direct = false
    private val h = Handler(Looper.getMainLooper()); private val ids = HashMap<String, Int>(); private val loops = HashMap<String, Runnable>()
    val on get() = spots.isNotEmpty()
    /** Lo que tarda PadCursor en pasar un botón a la pantalla, en milisegundos. */
    var lag = -1f; private set
    private var cuts = 0; private var warned = false

    fun load(l: List<Spot>) {
        val s = sv.stage; stop(); if (l.isEmpty() || s == null) return
        direct = sv.pro; cuts = 0; lag = -1f
        fingers = if (direct) DirectFingers(s.display.displayId) else GestureFingers(sv, s.display.displayId) { if (++cuts == 6 && !warned) { warned = true; Report.note("Android corta los toques del juego"); sv.toast("Para que no se corten los toques, usa el modo avanzado", com.lalocf.padcursor.R.drawable.ic_info) } }
        spots = l.associateBy { it.key }; down.clear(); via.clear(); deep.clear()
    }
    fun stop() { if (lag >= 0) Report.note("Retraso de los botones: ${Math.round(lag)} ms, ${if (direct) "directo" else "por gestos"}"); loops.values.forEach { h.removeCallbacks(it) }; loops.clear(); if (ids.isNotEmpty()) fingers?.clear(); ids.clear(); spots = emptyMap(); fingers = null; looking = false }
    fun has(k: String) = k in spots || spots.keys.any { it.startsWith("$k^") || it.endsWith("^$k") }

    private fun px(p: Spot) = sv.stage!!.let { (p.x * it.w).coerceIn(3f, it.w - 4f) + it.offX }
    private fun py(p: Spot) = sv.stage!!.let { (p.y * it.h).coerceIn(3f, it.h - 4f) + it.offY }
    private fun rad(p: Spot) = sv.stage!!.let { p.r * minOf(it.w, it.h) }
    private fun put(k: String, nx: Float, ny: Float) {
        val f = fingers ?: return; val s = sv.stage ?: return; val x = nx.coerceIn(s.offX + 1f, s.offX + s.w - 2f); val y = ny.coerceIn(s.offY + 1f, s.offY + s.h - 2f); val old = ids[k]; if (old != null) { f.move(old, x, y); return }
        val id = (0..9).firstOrNull { it !in ids.values } ?: return; ids[k] = id; f.down(id, x, y)
    }
    private fun lift(k: String) { ids.remove(k)?.let { fingers?.up(it) } }

    /** Regresa true si ese botón tiene un lugar en la pantalla. at = cuándo lo presionó el usuario. */
    fun key(k: String, down: Boolean, at: Long): Boolean {
        // Si hay una segunda capa y se está dejando su botón, este hace lo de la capa hasta que se suelte.
        val two = if (k.startsWith(Spot.TWO)) Spot.TWO else ""; val to = if (down) this.down.firstNotNullOfOrNull { m -> "$k^${m.removePrefix(two)}".takeIf { m.startsWith(two) && (two.isNotEmpty() || !m.startsWith(Spot.TWO)) && it in spots } } ?: k else via[k] ?: k
        if (down) { this.down.add(k); via[k] = to } else { this.down.remove(k); via.remove(k) }; return press(to, down, at) || has(k)
    }
    private val down = LinkedHashSet<String>(); private val via = HashMap<String, String>(); private val deep = HashSet<String>()
    /** El fondo de los gatillos cuenta como otro botón. */
    private fun bottom(k: String, v: Float) { if (k !in spots) return; if (v > 0.86f && deep.add(k)) press(k, true, SystemClock.uptimeMillis()) else if (v < 0.74f && deep.remove(k)) press(k, false, 0) }
    private fun press(k: String, down: Boolean, at: Long): Boolean {
        val p = spots[k] ?: return false; if (sv.stage == null) return true
        loops.remove(k)?.let { h.removeCallbacks(it) }
        when (p.kind) {
            SpotKind.TAP -> if (down) { put(k, px(p), py(p)); clock(at) } else lift(k)
            SpotKind.TURBO -> if (down) { val r = object : Runnable { var n = 0; override fun run() { if (n++ % 2 == 0) put(k, px(p), py(p)) else lift(k); h.postDelayed(this, 38) } }; loops[k] = r; r.run() } else lift(k)
            SpotKind.UP, SpotKind.DOWN, SpotKind.LEFT, SpotKind.RIGHT -> if (down) {
                val dx = if (p.kind == SpotKind.LEFT) -1 else if (p.kind == SpotKind.RIGHT) 1 else 0; val dy = if (p.kind == SpotKind.UP) -1 else if (p.kind == SpotKind.DOWN) 1 else 0
                val x = px(p); val y = py(p); val len = rad(p) * 2.6f; lift(k)
                val r = object : Runnable { var i = 0; override fun run() { if (i > SWIPE) { lift(k); loops.remove(k); return }; put(k, x + dx * len * i / SWIPE, y + dy * len * i / SWIPE); i++; h.postDelayed(this, 11) } }; loops[k] = r; r.run(); clock(at)
            } else if (ids.containsKey(k)) lift(k)
            else -> {}
        }
        return true
    }
    private fun clock(at: Long) { if (at <= 0) return; val d = (SystemClock.uptimeMillis() - at).toFloat().coerceIn(0f, 200f); lag = if (lag < 0) d else lag * 0.85f + d * 0.15f }

    private fun sx(k: String) = when (k) { Spot.LS -> Pad.lx; Spot.RS -> Pad.rx; Spot.TWO + Spot.LS -> Pad.two.lx; else -> Pad.two.rx }
    private fun sy(k: String) = when (k) { Spot.LS -> Pad.ly; Spot.RS -> Pad.ry; Spot.TWO + Spot.LS -> Pad.two.ly; else -> Pad.two.ry }
    /** Los joysticks se movieron. */
    fun motion() {
        if (sv.stage == null) return; bottom("LT!", Pad.lt); bottom("RT!", Pad.rt); bottom(Spot.TWO + "LT!", Pad.two.lt); bottom(Spot.TWO + "RT!", Pad.two.rt)
        for (k in STICKS) {
            val p = spots[k] ?: continue; val x = sx(k); val y = sy(k); val m = hypot(x, y)
            if (p.kind == SpotKind.JOY) {
                if (m > Prefs.deadzone) { val c = if (m > 1f) 1f / m else 1f; if (k !in ids) put(k, px(p), py(p)); put(k, px(p) + x * c * rad(p), py(p) + y * c * rad(p)) } else lift(k)
            } else if (m > Prefs.deadzone && !looking) { looking = true; last = 0; Choreographer.getInstance().postFrameCallback(this) }
        }
    }
    // La cámara: el dedo avanza a la velocidad del joystick y, al llegar a la orilla de su zona, vuelve a empezar.
    private var looking = false; private var last = 0L
    private class Look { var x = 0f; var y = 0f; var skip = 0 }
    private val looks = HashMap<String, Look>()
    override fun doFrame(ns: Long) {
        val s = sv.stage; if (!looking || s == null) { looking = false; return }
        val dt = if (last == 0L) 0.008f else ((ns - last) / 1e9f).coerceIn(0.001f, 0.04f); last = ns; val dz = Prefs.deadzone; var going = false
        for (k in STICKS) {
            val p = spots[k]?.takeIf { it.kind == SpotKind.LOOK } ?: continue; val x = sx(k); val y = sy(k); val m = hypot(x, y); val l = looks.getOrPut(k) { Look() }
            if (m <= dz) { lift(k); continue }
            going = true
            if (l.skip > 0) l.skip--
            else if (k !in ids) { l.x = 0f; l.y = 0f; put(k, px(p), py(p)) }
            else {
                val c = ((m - dz) / (Prefs.outer - dz).coerceAtLeast(0.1f)).coerceIn(0f, 1f).let { it * it } / m * minOf(s.w, s.h) * 1.3f * Prefs.touchLook * dt
                l.x += x * c; l.y += y * c
                if (hypot(l.x, l.y) > rad(p) * 1.6f) { lift(k); l.skip = 2 } else put(k, px(p) + l.x, py(p) + l.y)
            }
        }
        if (going) Choreographer.getInstance().postFrameCallback(this) else looking = false
    }
    private companion object { val STICKS = arrayOf(Spot.LS, Spot.RS, Spot.TWO + Spot.LS, Spot.TWO + Spot.RS); const val SWIPE = 7 }
}
