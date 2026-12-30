package com.lalocf.padcursor.service

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PointerIcon
import android.view.View
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadAction
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.motor.Motor
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot

/**
 * El pad táctil de PlayStation moviendo un solo cursor. Android lo trata como un mouse y le dibuja su propia flecha.
 * Con el modo avanzado se le quita el pad y se lee directo; sin él, se le pide que su flecha sea invisible.
 */
class PadPointer(private val sv: PadService) {
    private val h = Handler(Looper.getMainLooper()); private val work = Executors.newSingleThreadExecutor()
    /** El pad ya no le llega a Android: se lee directo. */
    var direct = false; private set
    private var held = ""; private var asked = ""; private var failed = ""

    /** Se llama cada vez que cambia algo; toma o suelta el pad según haga falta. */
    fun sync(want: Boolean) {
        val d = Pad.device; val key = if (want && sv.pro && d != null) "${d.vendorId}:${d.productId}:${d.id}" else ""
        if (!sv.pro) failed = ""
        if (key == asked || key.isNotEmpty() && key == failed) return
        asked = key; lift()
        work.execute {
            if (key.isEmpty()) { Motor.padTouch(0, 0, null); h.post { if (asked.isEmpty()) { direct = false; held = "" } }; return@execute }
            val e = Motor.padTouch(d!!.vendorId, d.productId) { a, p -> h.post { if (direct && held == key) touch(a, p) } }
            h.post {
                if (asked != key) return@post
                if (e == null) { direct = true; held = key; Report.note("Pad táctil leído directo") } else { direct = false; held = ""; asked = ""; failed = key; Report.note("Pad táctil: $e") }
                sv.resync()
            }
        }
    }
    fun lost() { direct = false; held = ""; asked = ""; failed = "" }
    fun close() { h.removeCallbacksAndMessages(null); uncover(); if (direct) Motor.padTouch(0, 0, null); direct = false; work.shutdown() }

    // ---- Dedos
    private var n = 0; private var id = -1; private var x = 0f; private var y = 0f; private var at = 0L
    private var downAt = 0L; private var most = 0; private var way = 0f; private var tapAt = 0L; private var drag = false; private var press = false; private var right = false; private var still = 0f
    private fun lift() { if (press || drag) sv.padButton(false); press = false; drag = false; n = 0; id = -1 }
    private fun touch(a: FloatArray, p: Boolean) {
        val now = SystemClock.uptimeMillis(); val c = a.size / 3; sv.padAlive(now)
        if (p != press) {
            press = p
            if (p) { still = 0.012f; if (c > 1) { right = true; sv.run(PadAction.RIGHT_CLICK, true) } else if (!drag) sv.padButton(true) } else if (right) right = false else if (!drag) sv.padButton(false)
        }
        if (c == 0) {
            if (n == 0) return
            if (drag) { drag = false; if (!press) sv.padButton(false) }
            else if (!press && way < 0.022f && now - downAt < 230) { if (most > 1) sv.run(PadAction.RIGHT_CLICK, true) else { sv.padButton(true); sv.padButton(false); tapAt = now } }
            n = 0; id = -1; return
        }
        if (n == 0) { downAt = now; most = 0; way = 0f }
        most = maxOf(most, c); val i = a[0].toInt(); var nx = a[1]; var ny = a[2]; if (c > 1) { nx = (nx + a[4]) / 2; ny = (ny + a[5]) / 2 }
        if (n != c || id != i) { n = c; id = i; x = nx; y = ny; at = now; return }   // Entró o salió un dedo: se vuelve a medir desde aquí.
        val dx = nx - x; val dy = ny - y; val dt = (now - at).coerceIn(3, 60) / 1000f; x = nx; y = ny; at = now; way += hypot(dx, dy)
        if (dx == 0f && dy == 0f) return
        if (still > 0f) { still -= hypot(dx, dy); return }   // Al hundir el pad el dedo se recorre un poco: eso no cuenta.
        if (c > 1) { if (way > 0.012f) sv.padScroll(-dx / dt * 0.95f, -dy / dt * 0.95f, now); return }
        if (!drag && !press && tapAt != 0L && downAt - tapAt < 260 && way > 0.012f) { drag = true; tapAt = 0L; sv.padButton(true) }   // Toque y luego deslizar: arrastra.
        if (way < 0.006f) return
        // Despacio es preciso; rápido cruza la pantalla.
        val v = hypot(dx, dy) / dt; val k = (0.62f + (v * 0.75f).coerceAtMost(2.1f)) * Prefs.padSpeed
        sv.padMove(dx * k, dy * k)
    }

    // ---- Sin el modo avanzado: flecha invisible
    private var cover: View? = null; private var hidden = ""; private var lastAt = 0L
    /** Mientras esto sea cierto, el pad le llega a la ventana que esconde la flecha y no a PadCursor. */
    val covering get() = cover != null && !seen; private var seen = false
    private fun place() = "${Pad.device?.id}|${sv.stage?.display?.displayId}"
    /** Android le pone a la flecha la forma que diga la ventana de abajo: se le muestra una, un instante, que la pide invisible. */
    @SuppressLint("ClickableViewAccessibility")
    fun hideArrow() {
        val now = SystemClock.uptimeMillis(); val idle = now - lastAt; lastAt = now
        if (cover != null || hidden == place() && idle < 90_000) return
        val s = sv.stage ?: return; hidden = place(); seen = false; var n = 0
        val v = View(sv).apply { pointerIcon = PointerIcon.getSystemIcon(sv, PointerIcon.TYPE_NULL); setOnHoverListener { _, _ -> if (++n == 3) h.postDelayed({ if (cover != null) { seen = true; sv.resync(); h.removeCallbacks(giveUp); h.postDelayed({ uncover() }, 260) } }, 40); false }; setOnTouchListener { _, _ -> uncover(); true } }
        if (!s.cover(v)) return
        cover = v; sv.resync(); h.postDelayed(giveUp, 700)
    }
    private val giveUp = Runnable { if (cover != null) { Report.note("La flecha de Android no se pudo esconder"); uncover() } }
    private fun uncover() { val v = cover ?: return; cover = null; h.removeCallbacks(giveUp); sv.stage?.uncover(v); sv.resync() }
    /** Otra ventana tuvo el mouse: su flecha pudo volver. */
    fun arrowBack() { if (cover == null) hidden = "" }
}
