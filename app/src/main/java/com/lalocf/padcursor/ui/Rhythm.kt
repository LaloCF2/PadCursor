package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.view.MotionEvent
import com.lalocf.padcursor.core.Daily
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.overlay.KeysPainter
import kotlin.math.abs
import kotlin.math.roundToInt

/** Dificultades: notas por segundo y cuánto tarda una en llegar. */
enum class Pace(val title: String, val rate: Float, val fall: Float) {
    SLOW("Fácil", 2f, 1.5f), NORMAL("Normal", 4f, 1.1f), FAST("Difícil", 7f, 0.85f), CRAZY("Locura", 11f, 0.62f), FREE("Toques libres", 0f, 1f)
}
/** Cómo vienen acomodadas las flechas. */
enum class Weave(val title: String) { MIX("Mezclado"), FLOW("Corridas"), JUMPS("Dobles"), JACKS("Repetidas"), TRILL("De dos en dos") }

/** Prueba de ritmo: cuatro carriles de flechas. Mide la puntería, si se toca antes o después, y cuántos toques por segundo se alcanzan. */
@SuppressLint("ViewConstructor")
class RhythmView(ctx: Context, pal: Pal, roof: Int, low: Int, goal: Daily.Goal?, onExit: () -> Unit) : TrainView(ctx, pal, roof, low, "Entrenar ritmo", goal, onExit) {
    private var pace = Pace.values()[saved("r_pace", 1).coerceIn(0, 4)]; private var weave = Weave.values()[saved("r_weave", 0).coerceIn(0, 4)]; private var secs = saved("r_secs", 30).let { s -> if (s in LENGTHS) s else 30 }
    private var down = saved("r_down", 0) == 1; private var speed = saved("r_speed", 100); private var climbs = saved("r_climb", 0) == 1; private var lives = saved("r_life", 0) == 1
    private val free get() = pace == Pace.FREE
    override val opts get() = listOfNotNull(
        Opt("Dificultad", { pace.title }) { pace = around(Pace.values().toList(), pace, it); Prefs.setOption("r_pace", pace.ordinal) },
        Opt("Duración", { lengthText(secs) }) { secs = around(LENGTHS, secs, it); Prefs.setOption("r_secs", secs) },
        if (free) null else Opt("Las flechas", { if (down) "Bajan" else "Suben" }) { down = !down; Prefs.setOption("r_down", if (down) 1 else 0) },
        if (free) null else Opt("Velocidad", { "$speed%" }) { speed = (speed + it * 10).coerceIn(50, 250); Prefs.setOption("r_speed", speed) },
        if (free) null else Opt("Patrón", { weave.title }) { weave = around(Weave.values().toList(), weave, it); Prefs.setOption("r_weave", weave.ordinal) },
        if (free) null else Opt("Se va acelerando", { if (climbs) "Sí" else "No" }) { climbs = !climbs; Prefs.setOption("r_climb", if (climbs) 1 else 0) },
        if (free) null else Opt("Se puede perder", { if (lives) "Sí" else "No" }) { lives = !lives; Prefs.setOption("r_life", if (lives) 1 else 0) },
    )
    private val board = Board(pal, d).also { wire(it) }; private var t0 = 0L; private var end = 0L; private val taps = ArrayDeque<Long>(); private var total = 0; private var peak = 0; private val holding = HashMap<Int, HashSet<String>>()

    override fun input(n: String, on: Boolean, at: Long) { val l = Board.lane(n); if (l < 0) return; val s = holding.getOrPut(l) { HashSet() }; if (on) { s.add(n); press(l, at) } else { s.remove(n); if (s.isEmpty()) board.release(l, (at - t0).toFloat(), android.os.SystemClock.uptimeMillis()) } }
    override fun begin(now: Long) { t0 = now + 1900; end = t0 + secs * 1000L; taps.clear(); total = 0; peak = 0; holding.clear(); board.set(if (free) emptyList() else Board.make(now, secs, pace, weave, climbs)) }
    override fun shift(ms: Long) { t0 += ms; end += ms; board.shift(ms) }
    private fun press(l: Int, at: Long) {
        val now = android.os.SystemClock.uptimeMillis(); if (free) { board.pressed[l] = true; board.flash(l, now); glow?.hit(LIGHT[l], 160); fx.play(Fx.S.HIT, 0.6f); if (at < t0) return }
        taps.addLast(at); while (taps.isNotEmpty() && taps.first() <= at - 1000) taps.removeFirst(); total++; peak = maxOf(peak, taps.size); if (!free) board.press(l, (at - t0).toFloat(), now)
    }
    private fun over(lost: Boolean) {
        val b = board; val v = if (free) peak.toFloat() else if (lost) 0f else b.score(); val rec = log(pace.name + if (secs == 30) "" else "_$secs", "Ritmo ${pace.title.lowercase()}, ${lengthText(secs)}", v, !free)
        val rows = arrayListOf("Prueba" to "${pace.title}, ${lengthText(secs)}"); if (free) rows.add("En total" to "$total toques") else { rows.addAll(b.rows()); rows.add("Más toques en un segundo" to "$peak") }
        lag?.let { rows.add("Del control a la app" to it) }
        done(Result(if (free) "$peak" else "${(b.score() * 100).roundToInt()}%", if (free) "toques en tu mejor segundo" else if (lost) "Se acabó la vida. ¡Otra!" else "de puntería", rec, rows))
    }
    override fun frame(c: Canvas, now: Long, dt: Float) {
        val w = width.toFloat(); val h = (height - low).toFloat(); val lw = minOf(w * (if (w > h) 0.5f else 0.92f), 440 * d); val cell = lw / 4; val x0 = (w - lw) / 2; val y0 = roof + 46 * d; val y1 = h - 8 * d; val run = y1 - y0 - cell * 0.55f; val t = (now - t0).toFloat(); val b = board
        if (!free) b.step(t, now); b.draw(c, x0, lw, y0, y1, down, run / (pace.fall * 1000f) * speed / 100f, t, now); val mid = (y0 + y1) / 2
        val ty = roof + 26 * d; text(c, if (free) "Toca lo más rápido que puedas" else "Racha ${b.streak}", 20 * d, ty, 15 * d, pal.soft, Fonts.bold, Paint_LEFT); text(c, clock(end - maxOf(now, t0)), w - 20 * d, ty, 15 * d, pal.soft, Fonts.bold, Paint_RIGHT)
        if (lives && !free) life(c, w / 2, ty, minOf(w * 0.3f, 180 * d), b.life)
        if (now < t0) count(c, t0 - now, w / 2, mid, pal.ink)
        else if (free) { while (taps.isNotEmpty() && taps.first() <= now - 1000) taps.removeFirst(); text(c, "${taps.size}", w / 2, mid, 84 * d, pal.ink, Fonts.head); text(c, "toques por segundo", w / 2, mid + 34 * d, 17 * d, pal.soft) }
        if (lives && !free && b.life <= 0f) over(true) else if (now > end + (if (free) 0 else 600)) over(false)
    }
    override fun art(c: Canvas, y: Float, h: Float) = keysArt(c, board, y, h)
    override fun touch(e: MotionEvent) {
        val w = width.toFloat(); val lw = minOf(w * (if (w > height) 0.5f else 0.92f), 440 * d); val l = ((e.getX(e.actionIndex) - (w - lw) / 2) / (lw / 4)).toInt().coerceIn(0, 3)
        when (e.actionMasked) { MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> press(l, e.eventTime); MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> board.release(l, (e.eventTime - t0).toFloat(), android.os.SystemClock.uptimeMillis()) }
    }
}
/** Colores de luz de cada carril, los mismos que tienen las flechas en el juego. */
val LIGHT = intArrayOf(0xFFB14BFF.toInt(), 0xFF19D3FF.toInt(), 0xFF3BE35A.toInt(), 0xFFFF3B4E.toInt())
internal val Paint_LEFT = android.graphics.Paint.Align.LEFT; internal val Paint_RIGHT = android.graphics.Paint.Align.RIGHT
internal fun Board.rows() = listOfNotNull("Perfectas, bien, casi" to "${counts[3]}, ${counts[2]}, ${counts[1]}", "Se fueron" to "${counts[4]}", if (counts[5] > 0) "Soltadas antes de tiempo" to "${counts[5]}" else null, "Mejor racha" to "$best",
    "Sueles tocar" to if (hits == 0) "sin datos" else if (abs(average) < 4) "justo a tiempo" else "${abs(average)} ms ${if (average < 0) "antes" else "después"}", "Qué tanto varías" to "$spread ms")
