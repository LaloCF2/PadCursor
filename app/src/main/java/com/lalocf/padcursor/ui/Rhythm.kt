package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.KeyEvent
import android.view.MotionEvent
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.overlay.KeysPainter
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/** Dificultades: notas por segundo y cuánto tarda una en llegar. */
enum class Pace(val title: String, val rate: Float, val fall: Float) {
    SLOW("Fácil", 2f, 1.5f), NORMAL("Normal", 4f, 1.1f), FAST("Difícil", 7f, 0.85f), CRAZY("Locura", 11f, 0.62f), FREE("Toques libres", 0f, 1f)
}
/** Cómo vienen acomodadas las flechas. */
enum class Weave(val title: String) { MIX("Mezclado"), FLOW("Corridas"), JUMPS("Dobles"), JACKS("Repetidas"), TRILL("De dos en dos") }

/** Prueba de ritmo: cuatro carriles de flechas. Mide la puntería, si se toca antes o después, y cuántos toques por segundo se alcanzan. */
@SuppressLint("ViewConstructor")
class RhythmView(ctx: Context, pal: Pal, roof: Int, low: Int, onExit: () -> Unit) : TrainView(ctx, pal, roof, low, "Entrenar ritmo", onExit) {
    private class Note(var at: Long, val lane: Int) { var hit = 0 }   // 0 pendiente, 1 a 3 qué tan bien, -1 se fue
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
    private var notes = ArrayList<Note>(); private var first = 0; private var t0 = 0L; private var end = 0L
    private val lit = LongArray(4); private val pressed = BooleanArray(4); private var streak = 0; private var best = 0; private var word = ""; private var wordAt = 0L; private var wordColor = 0
    private val taps = ArrayDeque<Long>(); private var total = 0; private var peak = 0; private val counts = IntArray(5); private var errSum = 0.0; private var errSq = 0.0; private var life = 0.5f
    private val color = intArrayOf(pal.accent, 0xFF35C2FF.toInt(), 0xFF63D98A.toInt(), 0xFFFF6F91.toInt()); private val arrow = Path(); private val holding = HashMap<Int, HashSet<String>>()

    /** Cruceta, letras, botones de arriba, o en el teclado las flechas y D F J K. */
    private fun lane(n: String) = when (n) { "LEFT", "X", "LT", "K:${KeyEvent.KEYCODE_D}" -> 0; "DOWN", "A", "LB", "K:${KeyEvent.KEYCODE_F}" -> 1; "UP", "Y", "RB", "K:${KeyEvent.KEYCODE_J}" -> 2; "RIGHT", "B", "RT", "K:${KeyEvent.KEYCODE_K}" -> 3; else -> -1 }
    override fun input(n: String, on: Boolean, at: Long) { val l = lane(n); if (l < 0) return; val s = holding.getOrPut(l) { HashSet() }; if (on) { s.add(n); press(l, at) } else s.remove(n); pressed[l] = s.isNotEmpty() }
    override fun begin(now: Long) {
        t0 = now + 1900; end = t0 + secs * 1000L; notes = ArrayList(); first = 0; streak = 0; best = 0; taps.clear(); total = 0; peak = 0; counts.fill(0); errSum = 0.0; errSq = 0.0; life = 0.5f; word = ""; holding.clear(); pressed.fill(false); if (free) return
        val r = Random(now); var last = r.nextInt(4); var way = 1; var pair = 0 to 3; var t = 0f; var i = 0
        while (t < secs * 1000f) {
            val far = t / (secs * 1000f); val rate = pace.rate * if (climbs) 0.65f + 0.85f * far else 1f; var twin = -1
            when (weave) {
                Weave.MIX -> { var l = r.nextInt(4); if (l == last && r.nextFloat() < 0.6f) l = (l + 1 + r.nextInt(3)) % 4; last = l; if (pace != Pace.SLOW && r.nextFloat() < 0.1f) twin = (l + 1 + r.nextInt(3)) % 4 }
                Weave.FLOW -> { if (last + way !in 0..3 || r.nextFloat() < 0.12f) way = -way; if (last + way !in 0..3) way = -way; last += way }
                Weave.JUMPS -> { last = (last + 1 + r.nextInt(3)) % 4; if (i % 2 == 0) twin = (last + 1 + r.nextInt(3)) % 4 }
                Weave.JACKS -> if (i % 3 == 0) last = (last + 1 + r.nextInt(3)) % 4
                Weave.TRILL -> { if (i % 8 == 0) { val a = r.nextInt(4); pair = a to (a + 1 + r.nextInt(3)) % 4 }; last = if (i % 2 == 0) pair.first else pair.second }
            }
            // Un respiro de vez en cuando.
            if (r.nextFloat() < 0.93f) { notes.add(Note(t0 + t.toLong(), last)); if (twin >= 0) notes.add(Note(t0 + t.toLong(), twin)) }
            t += 1000f / rate; i++
        }
    }
    override fun shift(ms: Long) { t0 += ms; end += ms; for (n in notes) n.at += ms; wordAt += ms }
    private fun press(l: Int, at: Long) {
        val now = android.os.SystemClock.uptimeMillis(); lit[l] = now; if (free && at < t0) return
        taps.addLast(at); while (taps.isNotEmpty() && taps.first() <= at - 1000) taps.removeFirst(); total++; peak = maxOf(peak, taps.size); if (free) return
        var n: Note? = null; var i = first; while (i < notes.size && notes[i].at - at <= MISS) { val x = notes[i]; if (x.lane == l && x.hit == 0 && abs(x.at - at) <= MISS && (n == null || abs(x.at - at) < abs(n.at - at))) n = x; i++ }
        if (n == null) { counts[0]++; hurt(0.02f); return }
        val e = (at - n.at).toInt(); val q = abs(e); n.hit = if (q <= 35) 3 else if (q <= 75) 2 else 1; counts[n.hit]++; errSum += e; errSq += e.toDouble() * e; streak++; best = maxOf(best, streak); life = (life + 0.012f * n.hit).coerceAtMost(1f)
        word = if (n.hit == 3) "Perfecto" else if (n.hit == 2) "Bien" else if (e < 0) "Temprano" else "Tarde"; wordColor = if (n.hit == 3) pal.good else if (n.hit == 2) pal.ink else pal.warn; wordAt = now
    }
    private fun hurt(v: Float) { life -= v }
    private fun score(): Float { val n = counts[1] + counts[2] + counts[3] + counts[4]; return if (n == 0) 0f else (counts[3] + counts[2] * 0.75f + counts[1] * 0.35f) / n }
    private fun over(lost: Boolean) {
        val v = if (free) peak.toFloat() else if (lost) 0f else score(); val key = pace.name + if (secs == 30) "" else "_$secs"; val rec = v > Prefs.best(key) && v > 0f; if (rec) Prefs.setBest(key, v)
        val hits = counts[1] + counts[2] + counts[3]; val avg = if (hits == 0) 0 else (errSum / hits).roundToInt(); val spread = if (hits < 2) 0 else sqrt((errSq / hits - (errSum / hits) * (errSum / hits)).coerceAtLeast(0.0)).roundToInt()
        val rows = arrayListOf("Prueba" to "${pace.title}, ${lengthText(secs)}")
        if (free) rows.add("En total" to "$total toques") else rows.addAll(listOf("Perfectas, bien, casi" to "${counts[3]}, ${counts[2]}, ${counts[1]}", "Se fueron" to "${counts[4]}", "Mejor racha" to "$best", "Sueles tocar" to if (hits == 0) "sin datos" else if (abs(avg) < 4) "justo a tiempo" else "${abs(avg)} ms ${if (avg < 0) "antes" else "después"}", "Qué tanto varías" to "$spread ms", "Más toques en un segundo" to "$peak"))
        lag?.let { rows.add("Del control a la app" to it) }
        done(Result(if (free) "$peak" else "${(score() * 100).roundToInt()}%", if (free) "toques en tu mejor segundo" else if (lost) "Se acabó la vida. ¡Otra!" else "de puntería", rec, rows))
    }

    override fun frame(c: Canvas, now: Long, dt: Float) {
        val w = width.toFloat(); val h = (height - low).toFloat(); val lw = minOf(w * (if (w > h) 0.5f else 0.92f), 440 * d); val cell = lw / 4; val x0 = (w - lw) / 2; val y0 = roof + 46 * d; val y1 = h - 8 * d; val s = cell * 0.36f; val line = if (down) y1 - cell * 0.55f else y0 + cell * 0.55f; val run = (y1 - y0 - cell * 0.55f)
        val v = run / (pace.fall * 1000f) * speed / 100f * if (down) -1 else 1
        for (l in 0..3) {
            val x = x0 + cell * (l + 0.5f); val f = (1f - (now - lit[l]) / 160f).coerceIn(0f, 1f); fill(withAlpha(pal.panel, 0.55f)); c.drawRoundRect(x - cell * 0.47f, y0, x + cell * 0.47f, y1, cell * 0.2f, cell * 0.2f, p)
            if (f > 0f) { fill(withAlpha(color[l], 0.35f * f)); c.drawCircle(x, line, s * (1.25f + 0.5f * (1f - f)), p) }
            shape(c, x, line, s * (if (pressed[l]) 0.88f else 1f), l, if (pressed[l]) mix(pal.part, color[l], 0.6f) else pal.part, true)
        }
        while (first < notes.size && now - notes[first].at > 1500) first++
        var i = first; while (i < notes.size) {
            val n = notes[i++]; val y = line + (n.at - now) * v; if (if (down) y < y0 - cell else y > y1 + cell) break; if (n.hit > 0) continue
            if (n.hit == 0 && now - n.at > MISS) { n.hit = -1; counts[4]++; streak = 0; hurt(0.055f); word = "Se fue"; wordColor = pal.soft; wordAt = now }
            if (y < y0 + s * 0.5f || y > y1 - s * 0.5f) continue; shape(c, x0 + cell * (n.lane + 0.5f), y, s, n.lane, if (n.hit < 0) withAlpha(color[n.lane], 0.3f) else color[n.lane], false)
        }
        val mid = (y0 + y1) / 2
        if (now - wordAt < 420 && word.isNotEmpty() && now > t0 - 500) { val f = 1f - (now - wordAt) / 420f; text(c, word, w / 2, mid, (30 + 4 * f) * d, withAlpha(wordColor, f.coerceAtMost(0.6f) / 0.6f), Fonts.head) }
        val ty = roof + 26 * d; text(c, if (free) "Toca lo más rápido que puedas" else "Racha $streak", 20 * d, ty, 15 * d, pal.soft, Fonts.bold, Paint.Align.LEFT); text(c, clock(end - maxOf(now, t0)), w - 20 * d, ty, 15 * d, pal.soft, Fonts.bold, Paint.Align.RIGHT)
        if (lives && !free) { val bw = minOf(w * 0.3f, 180 * d); val x = w / 2 - bw / 2; fill(pal.raised); c.drawRoundRect(x, ty - 13 * d, x + bw, ty - 1 * d, 6 * d, 6 * d, p); fill(if (life < 0.25f) 0xFFE5484D.toInt() else pal.good); c.drawRoundRect(x, ty - 13 * d, x + maxOf(12 * d, bw * life.coerceIn(0f, 1f)), ty - 1 * d, 6 * d, 6 * d, p) }
        if (now < t0) text(c, "${(t0 - now) / 650 + 1}", w / 2, mid, 58 * d, pal.ink, Fonts.head)
        else if (free) { while (taps.isNotEmpty() && taps.first() <= now - 1000) taps.removeFirst(); text(c, "${taps.size}", w / 2, mid, 84 * d, pal.ink, Fonts.head); text(c, "toques por segundo", w / 2, mid + 34 * d, 17 * d, pal.soft) }
        if (lives && !free && life <= 0f) over(true) else if (now > end + (if (free) 0 else 600)) over(false)
    }
    /** Flecha redondeada hacia su lado. */
    private fun shape(c: Canvas, x: Float, y: Float, s: Float, l: Int, col: Int, hollow: Boolean) {
        c.save(); c.translate(x, y); c.rotate(TURN[l]); arrow.rewind(); arrow.moveTo(-s * 0.55f, -s * 0.78f); arrow.lineTo(s * 0.7f, 0f); arrow.lineTo(-s * 0.55f, s * 0.78f); arrow.lineTo(-s * 0.18f, 0f); arrow.close()
        stroke(col, s * if (hollow) 0.2f else 0.3f); if (!hollow) p.style = Paint.Style.FILL_AND_STROKE; c.drawPath(arrow, p); c.restore()
    }
    override fun art(c: Canvas, y: Float, h: Float) {
        val cell = minOf(width - 36 * d, 440 * d) / 4; val x0 = (width - cell * 4) / 2; val s = minOf(cell * 0.3f, h * 0.17f); val roof = y + s * 1.4f
        val keys = listOf(listOf("LEFT", "X", "LT"), listOf("DOWN", "A", "LB"), listOf("UP", "Y", "RB"), listOf("RIGHT", "B", "RT")); val room = h - s * 2.8f - 16 * d; val r = minOf(11 * d, room / 6.4f)
        for (l in 0..3) { val x = x0 + cell * (l + 0.5f); shape(c, x, roof, s, l, color[l], false); if (r > 5 * d) keys[l].forEachIndexed { i, k -> KeysPainter.draw(c, x - KeysPainter.width(r, listOf(k)) / 2, roof + s * 1.5f + r * 1.2f + i * r * 2.35f, r, listOf(k), pal) } }
    }
    override fun touch(e: MotionEvent) {
        val w = width.toFloat(); val lw = minOf(w * (if (w > height) 0.5f else 0.92f), 440 * d); val l = ((e.getX(e.actionIndex) - (w - lw) / 2) / (lw / 4)).toInt().coerceIn(0, 3)
        when (e.actionMasked) { MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> { pressed[l] = true; press(l, e.eventTime) }; MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> pressed[l] = false }
    }
    private companion object { const val MISS = 130L; val TURN = floatArrayOf(180f, 90f, -90f, 0f) }
}
