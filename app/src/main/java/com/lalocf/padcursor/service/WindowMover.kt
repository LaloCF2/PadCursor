package com.lalocf.padcursor.service

import android.graphics.Rect
import android.view.accessibility.AccessibilityWindowInfo
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.motor.Motor
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Mueve la ventana que está bajo el cursor, en DeX o en el escritorio de Android. Con el modo avanzado cambia su
 * lugar y su tamaño directo; sin él, la arrastra de su barra de arriba.
 */
class WindowMover(private val sv: PadService) {
    var on = false; private set
    private var task = 0; private val r = Rect(); private var fx = 0f; private var fy = 0f; private var fw = 0f; private var fh = 0f; private var sent = Rect()
    private var hx = 0f; private var hy = 0f; private var before: Rect? = null

    fun begin(): Boolean {
        val s = sv.stage ?: return false; val id = s.display.displayId; val x = s.screenX.toInt(); val y = s.screenY.toInt()
        if (sv.systemPointer) { sv.toast("Esto funciona con el cursor de PadCursor", R.drawable.ic_window); return false }
        start.setEmpty(); pushedAt = 0L
        if (sv.pro && !dragOnly) Motor.windowAt(id, x, y)?.let { (t, b) -> if (Motor.canMove(t, b)) { task = t; start.set(b); if (lastTask != t) { before = null; snapped = Rect() }; lastTask = t; take(b); on = true; Report.note("Ventana $t: $b"); return true } }
        val b = floating(id, x, y) ?: run { sv.toast("Esto mueve ventanas sueltas, como las de DeX", R.drawable.ic_window); return false }
        task = 0; take(b); hx = b.exactCenterX(); hy = b.top + s.density * 13f; sv.dragFrom(hx, hy); on = true
        return true
    }
    private var lastTask = 0
    // Hay equipos que dicen que sí pero no mueven nada: se comprueba una vez y, si pasa, se arrastra de la barra.
    private val start = Rect(); private var pushedAt = 0L; private var proven = false; private var dragOnly = false
    private fun prove() {
        val s = sv.stage ?: return; val now = android.os.SystemClock.uptimeMillis()
        if (proven || start.isEmpty) return
        if (pushedAt == 0L) { pushedAt = now; return }
        if (now - pushedAt < 500 || abs(r.left - start.left) + abs(r.top - start.top) + abs(r.width() - start.width()) < 24) return
        val still = Motor.windowAt(s.display.displayId, start.centerX(), start.centerY())?.let { it.first == task && it.second == start } == true
        if (!still) { proven = true; return }
        dragOnly = true; Report.note("Ventana: el equipo no la movió, se arrastra de su barra"); val b = Rect(start)
        task = 0; hx = b.exactCenterX(); hy = b.top + s.density * 13f; sv.dragFrom(hx, hy)
    }
    private fun take(b: Rect) { r.set(b); sent = Rect(b); fx = b.left.toFloat(); fy = b.top.toFloat(); fw = b.width().toFloat(); fh = b.height().toFloat() }
    private fun floating(display: Int, x: Int, y: Int): Rect? {
        val s = sv.stage ?: return null; val b = Rect()
        for (w in sv.windowsOnAllDisplays.get(display) ?: return null) { if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue; w.getBoundsInScreen(b); if (!b.contains(x, y)) continue; return if (b.width() < s.w * 0.97f || b.height() < s.h * 0.8f) b else null }
        return null
    }
    /** El joystick del cursor la lleva y el otro cambia su tamaño. */
    fun frame(dx: Float, dy: Float, gx: Float, gy: Float) {
        val s = sv.stage ?: return
        if (task == 0) { if (dx != 0f || dy != 0f) { hx = (hx + dx).coerceIn(s.offX + 1f, s.offX + s.w - 2f); hy = (hy + dy).coerceIn(s.offY + 1f, s.offY + s.h - 2f); sv.dragTo(hx, hy) }; return }
        if (gx != 0f || gy != 0f) { fw = (fw + gx).coerceIn(minOf(s.w, s.h) * 0.28f, s.w.toFloat()); fh = (fh + gy).coerceIn(minOf(s.w, s.h) * 0.24f, s.h.toFloat()) }
        val area = s.area(); fx = (fx + dx).coerceIn(area.left - fw * 0.75f, area.right - fw * 0.25f); fy = (fy + dy).coerceIn(area.top.toFloat(), area.bottom - fh * 0.15f)
        push(); prove()
    }
    private fun push() { r.set(fx.roundToInt(), fy.roundToInt(), (fx + fw).roundToInt(), (fy + fh).roundToInt()); if (r != sent) { sent.set(r); Motor.moveWindow(task, r) } }
    // Dónde quedó: de qué columna a qué columna (en sextos del ancho) y qué parte de lo alto (0 toda, -1 arriba, 1 abajo).
    private var c0 = -1; private var c1 = -1; private var part = 0; private var snapped = Rect()
    /**
     * Cruceta. A los lados va cambiando de mitad a un tercio y a dos tercios; ya en un lado, arriba y abajo la dejan en
     * esa esquina. En el centro, arriba la hace grande y abajo la regresa a como estaba.
     */
    fun snap(x: Int, y: Int) {
        val s = sv.stage ?: return
        if (task == 0) { sv.toast("Acomodarla así necesita el modo avanzado", R.drawable.ic_window); return }
        val a = s.area(); if (abs(r.left - snapped.left) + abs(r.top - snapped.top) + abs(r.right - snapped.right) + abs(r.bottom - snapped.bottom) > 24) { before = Rect(r); c0 = -1; c1 = -1; part = 0 }
        val side = c0 >= 0 && !(c0 == 0 && c1 == 6); var name = ""
        when {
            x != 0 -> {
                val l = x < 0
                when {
                    !side -> { c0 = if (l) 0 else 3; c1 = c0 + 3; part = 0 }
                    l && c0 == 0 -> c1 = when (c1) { 3 -> 2; 2 -> 4; else -> 3 }
                    !l && c1 == 6 -> c0 = when (c0) { 3 -> 4; 4 -> 2; else -> 3 }
                    // De un tercio al de junto; de un lado al otro, con el mismo ancho.
                    c1 - c0 == 2 -> { c0 += if (l) -2 else 2; c1 = c0 + 2 }
                    else -> { val w = c1 - c0; c0 = if (l) 0 else 6 - w; c1 = c0 + w }
                }
            }
            side && y != 0 && part != y -> part = if (part == -y) 0 else y
            y < 0 -> { c0 = 0; c1 = 6; part = 0 }
            else -> { c0 = -1; c1 = -1; part = 0; val b = before; if (b != null && b.width() < a.width() - 3) take(b) else { fw = a.width() * 0.6f; fh = a.height() * 0.7f; fx = a.left + (a.width() - fw) / 2; fy = a.top + (a.height() - fh) / 2 }; name = "Como estaba" }
        }
        if (c0 >= 0) {
            fx = a.left + a.width() * c0 / 6f; fw = a.width() * (c1 - c0) / 6f; fy = if (part > 0) a.top + a.height() / 2f else a.top.toFloat(); fh = if (part == 0) a.height().toFloat() else a.height() / 2f
            val w = c1 - c0; val where = if (w == 6) "" else if (c0 == 0) "izquierda" else if (c1 == 6) "derecha" else "al centro"
            name = if (w == 6) "Toda la pantalla" else if (part != 0) "Esquina, $where ${if (part < 0) "arriba" else "abajo"}" else (when (w) { 3 -> "Mitad"; 2 -> "Un tercio"; else -> "Dos tercios" }) + ", $where"
        }
        sv.toast(name, R.drawable.ic_thirds)
        sent = Rect(); push(); snapped = Rect(r); s.moveTo(r.centerX() - s.offX, r.centerY() - s.offY); settle(Rect(r), task)
    }
    private val h = android.os.Handler(android.os.Looper.getMainLooper())
    /** Si el equipo iba ocupado y se le pasó el último cambio, se le vuelve a pedir. */
    private fun settle(to: Rect, id: Int) { h.removeCallbacksAndMessages(null); for (ms in longArrayOf(550, 1400)) h.postDelayed({ if (id != 0 && r == to && sv.pro) { val d = sv.stage?.display?.displayId ?: return@postDelayed; val b = Motor.windows(d).firstOrNull { it.task == id }?.bounds; if (b != null && abs(b.width() - to.width()) + abs(b.left - to.left) + abs(b.height() - to.height()) > 12) Motor.moveWindow(id, to) } }, ms) }
    fun end() { if (!on) return; on = false; if (task == 0) sv.dragEnd() else settle(Rect(r), task) }
}
