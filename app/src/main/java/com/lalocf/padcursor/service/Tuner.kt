package com.lalocf.padcursor.service

import android.os.Handler
import android.os.Looper
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.motor.Boost
import com.lalocf.padcursor.motor.Motor
import java.util.concurrent.Executors

/** Cómo se acelera un juego. [scale] es la resolución en centésimas y [fps] el tope, 0 si no hay. */
class Tuned(val scale: Int = 100, val fps: Int = 0, val clean: Boolean = true, val rate: Boolean = true, val quiet: Boolean = true) {
    val line get() = "$scale|$fps|${b(clean)}|${b(rate)}|${b(quiet)}"
    private fun b(v: Boolean) = if (v) 1 else 0
    fun with(scale: Int = this.scale, fps: Int = this.fps, clean: Boolean = this.clean, rate: Boolean = this.rate, quiet: Boolean = this.quiet) = Tuned(scale, fps, clean, rate, quiet)
    val text get() = listOfNotNull(if (scale < 100) "resolución al $scale%" else null, if (fps > 0) "tope de $fps cuadros" else null, if (clean) "memoria libre" else null, if (rate) "pantalla rápida" else null, if (quiet) "sin avisos encima" else null).joinToString().replaceFirstChar { it.uppercase() }.ifEmpty { "Solo modo rendimiento" }
    companion object { fun parse(s: String?): Tuned? { val p = s?.split('|') ?: return null; return if (p.size != 5) null else Tuned(p[0].toIntOrNull()?.coerceIn(40, 100) ?: 100, p[1].toIntOrNull()?.coerceIn(0, 240) ?: 0, p[2] == "1", p[3] == "1", p[4] == "1") } }
}

/** Prepara el equipo al entrar a un juego y lo deja como estaba al salir. */
class Tuner(private val sv: PadService) {
    private val ops = Executors.newSingleThreadExecutor(); private val h = Handler(Looper.getMainLooper()); private var at = ""; private var closed = false
    fun sync() {
        if (closed || !Motor.ready) return; val fg = sv.foreground; val t = if (Prefs.paused || !sv.extras.lit) null else Prefs.boostApp(fg); val to = if (t == null) "" else fg
        // Salir un momento a contestar un mensaje no deshace nada; quedarse fuera sí.
        if (to == at) { h.removeCallbacks(leave); return }; if (to.isEmpty()) { if (!h.hasCallbacks(leave)) h.postDelayed(leave, 6000); return }; h.removeCallbacks(leave); at = to; val hz = sv.stage?.display?.supportedModes?.maxOfOrNull { it.refreshRate } ?: 0f
        ops.execute { restore(); if (t!!.rate || t.quiet) { val old = Motor.boost(Boost.ON, if (hz > 0f) "%.1f".format(java.util.Locale.US, hz) else "", (if (t.rate) 1 else 0) or (if (t.quiet) 2 else 0)); if (old.count { it == '|' } == 2) Prefs.boostUndo = old; Report.note("Optimizar $to: antes $old") }; if (t.clean) { val r = Motor.boost(Boost.CLEAN); Report.note("Memoria libre: $r") } }
    }
    private val leave = Runnable { at = ""; ops.execute { restore() } }
    private fun restore() { val u = Prefs.boostUndo; if (u.isNotEmpty() && Motor.ready) { Motor.boost(Boost.UNDO, u); Prefs.boostUndo = ""; Report.note("Equipo como estaba") } }
    /** La app se cerró a medias la vez pasada: se deja todo en su lugar. */
    fun fresh() { if (!closed && Prefs.boostUndo.isNotEmpty() && at.isEmpty()) ops.execute { restore() } }
    /** Aplica lo que Android guarda por juego: modo rendimiento, resolución y tope. */
    fun apply(pkg: String, t: Tuned?, done: (String) -> Unit) { if (closed) return; ops.execute { val r = if (t == null) Motor.boost(Boost.GAME_OFF, pkg) else Motor.boost(Boost.GAME, pkg, (if (t.scale < 100) t.scale else 0) * 1000 + t.fps); Report.note("Rendimiento de $pkg: $r"); h.post { done(r) } } }
    fun run(what: Int, pkg: String = "", done: (String) -> Unit) { if (closed) return; ops.execute { val r = Motor.boost(what, pkg); h.post { done(r) } } }
    fun close() { if (closed) return; closed = true; h.removeCallbacksAndMessages(null); if (Prefs.boostUndo.isNotEmpty()) ops.execute { restore() }; ops.shutdown() }
}
