package com.lalocf.padcursor.service

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Macro
import com.lalocf.padcursor.core.Macros
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.core.Step

/** Graba lo que se hace con el control y lo repite igual. */
class MacroPlayer(private val sv: PadService) {
    private val h = Handler(Looper.getMainLooper())
    // ---- Grabar
    private val steps = ArrayList<Step>(); private var t0 = 0L; private var mark = -1; private var movedAt = 0L; private var lx = -1f; private var ly = -1f
    var recording = false; private set
    private val tooLong = Runnable { if (recording) finish(false) }
    private fun now() = (SystemClock.uptimeMillis() - t0).toInt()

    fun toggle(viaWheel: Boolean) {
        if (recording) { finish(viaWheel); return }
        if (!Prefs.macros) { sv.toast("Enciende las macros en PadCursor, en Herramientas", R.drawable.ic_macro); return }
        stop(); steps.clear(); mark = -1; lx = -1f; ly = -1f; recording = true; t0 = SystemClock.uptimeMillis(); h.postDelayed(tooLong, Macros.LONGEST - 500L)
        sv.toast("Grabando. Repite el botón para terminar", R.drawable.ic_record)
    }
    fun key(name: String, down: Boolean) {
        if (!recording) return
        if (down) place(true)
        // Lo que ya venía presionado al empezar no es parte de la macro.
        else if (steps.none { it.key == name && it.down } || steps.last { it.key == name }.let { !it.down }) return
        steps.add(Step(now(), name, down))
    }
    /** Por dónde va el cursor, para que los clics caigan en el mismo lugar. */
    fun moved() { if (recording && SystemClock.uptimeMillis() - movedAt >= 45) place(false) }
    private fun place(force: Boolean) {
        val s = sv.stage ?: return; if (!sv.active || sv.systemPointer) return
        val x = s.x / s.w; val y = s.y / s.h; if (!force && x == lx && y == ly) return
        movedAt = SystemClock.uptimeMillis(); lx = x; ly = y; steps.add(Step(now(), Step.MOVE, false, x.coerceIn(0f, 1f), y.coerceIn(0f, 1f)))
    }
    /** Se abrió la rueda: si desde ahí se termina la grabación, ese tramo se quita. */
    fun wheel(by: PadButton?) { if (recording) mark = steps.indexOfLast { it.key == by?.name && it.down }.let { if (it < 0) steps.size else it } }
    fun cancel() { recording = false; h.removeCallbacks(tooLong); steps.clear() }
    private fun finish(viaWheel: Boolean) {
        recording = false; h.removeCallbacks(tooLong)
        // Fuera los botones con los que se pidió terminar.
        var end = steps.size; if (viaWheel && mark >= 0) end = mark
        val open = HashSet<String>(); steps.take(end).forEach { if (it.key != Step.MOVE) { if (it.down) open.add(it.key) else open.remove(it.key) } }
        open.forEach { k -> val i = steps.indexOfLast { it.key == k && it.down }; if (i in 0 until end) end = i }
        sv.pressingName?.let { k -> val i = steps.indexOfLast { it.key == k && it.down }; if (!viaWheel && i in 0 until end && now() - steps[i].at < 1500) end = i }
        val l = ArrayList(steps.take(end)); steps.clear()
        while (l.isNotEmpty() && l.last().key == Step.MOVE) l.removeAt(l.size - 1)
        val down = HashSet<String>(); l.forEach { if (it.key != Step.MOVE) { if (it.down) down.add(it.key) else down.remove(it.key) } }
        val last = l.lastOrNull()?.at ?: 0; down.forEach { l.add(Step(last, it, false)) }
        if (l.none { it.down }) { sv.toast("No se grabó nada", R.drawable.ic_macro); return }
        val first = l.first().at; val m = Macros.add(l.map { if (it.key == Step.MOVE) Step(it.at - first, it.key, false, it.x, it.y) else Step(it.at - first, it.key, it.down) })
        Report.note("Macro grabada: ${l.size} pasos, ${m.length} ms"); sv.toast("${m.name} guardada", R.drawable.ic_check)
    }

    // ---- Repetir
    private var now: Macro? = null; private val held = LinkedHashSet<String>(); private var round = 0; private var stoppedAt = 0L; private var stoppedId = 0
    val playing get() = now != null
    fun play(id: Int) {
        if (!Prefs.macros) { sv.toast("Las macros están apagadas. Enciéndelas en Herramientas", R.drawable.ic_macro); return }
        if (recording) { sv.toast("Termina primero la grabación", R.drawable.ic_record); return }
        if (now?.id == id) { stop(); return }
        if (id == stoppedId && SystemClock.uptimeMillis() - stoppedAt < 500) return
        stop(); val m = Macros.get(id) ?: run { sv.toast("Esa macro ya no existe", R.drawable.ic_macro); return }
        now = m; round = 0; Report.note("Macro: ${m.name}"); lap(m)
        if (m.times != 1) sv.toast("${m.name}. Cualquier botón la detiene", R.drawable.ic_macro)
    }
    private fun lap(m: Macro) {
        // Se espera un poco para que se suelte el botón que la pidió.
        val base = SystemClock.uptimeMillis() + if (round == 0) 180 else 0; walk(m, 0, base)
    }
    private fun walk(m: Macro, from: Int, base: Long) {
        var i = from
        while (i < m.steps.size) {
            val at = base + (m.steps[i].at / m.speed).toLong(); val wait = at - SystemClock.uptimeMillis()
            if (wait > 0) { val n = i; h.postDelayed({ if (now === m) walk(m, n, base) }, wait); return }
            if (!act(m.steps[i])) { stop(); return }; if (now !== m) return
            i++
        }
        round++
        if (m.times == Macros.FOREVER || round < m.times) h.postDelayed({ if (now === m) lap(m) }, maxOf(m.gap, 30).toLong()) else { now = null; free() }
    }
    private fun act(s: Step): Boolean {
        if (s.key == Step.MOVE) { sv.stage?.let { if (sv.active) sv.macroMove(s.x * it.w, s.y * it.h) }; return true }
        if (s.down) held.add(s.key) else held.remove(s.key)
        return sv.macroKey(s.key, s.down)
    }
    private fun free() { val l = held.toList(); held.clear(); l.forEach { sv.macroKey(it, false) } }
    fun stop() { val m = now ?: return; now = null; stoppedAt = SystemClock.uptimeMillis(); stoppedId = m.id; h.removeCallbacksAndMessages(null); free() }
}
