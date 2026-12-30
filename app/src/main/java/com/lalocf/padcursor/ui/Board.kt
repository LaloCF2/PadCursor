package com.lalocf.padcursor.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.lalocf.padcursor.core.Beat
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Cuatro carriles con sus notas: las dibuja, califica cada toque y lleva la cuenta. El tiempo va en milisegundos de la canción. */
class Board(private val pal: Pal, private val d: Float, val colors: IntArray = intArrayOf(pal.accent, 0xFF35C2FF.toInt(), 0xFF63D98A.toInt(), 0xFFFF6F91.toInt())) {
    class Note(val at: Float, val lane: Int, val len: Float) { var hit = 0; var drop = false }   // 0 pendiente, 1 a 3 qué tan bien, -1 se fue
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }; private val arrow = Path()
    var notes: List<Note> = emptyList(); private set; private var first = 0; private val lit = LongArray(4); val pressed = BooleanArray(4); private val holds = arrayOfNulls<Note>(4); private var glowAt = LongArray(4)
    /** De más, casi, bien, perfectas, se fueron y soltadas antes de tiempo. */
    val counts = IntArray(6); var streak = 0; private set; var best = 0; private set; var life = 0.5f; var errSum = 0.0; private set; private var errSq = 0.0
    private var word = ""; private var wordAt = 0L; private var wordColor = 0
    /** Se toca sola. */
    var auto = false
    /** Qué tan rápido corre la canción: los márgenes se cuentan en tiempo de verdad. */
    var rate = 1f
    var onHit: (Int, Int) -> Unit = { _, _ -> }; var onMiss: (Int) -> Unit = {}; var onHold: (Int) -> Unit = {}

    fun set(l: List<Beat>) { notes = l.map { Note(it.at, it.lane, it.hold) }; first = 0; counts.fill(0); streak = 0; best = 0; life = 0.5f; errSum = 0.0; errSq = 0.0; word = ""; pressed.fill(false); holds.fill(null); lit.fill(0) }
    val hits get() = counts[1] + counts[2] + counts[3]
    fun score(): Float { val n = hits + counts[4]; return if (n == 0) 0f else ((counts[3] + counts[2] * 0.75f + counts[1] * 0.35f - counts[5] * 0.4f) / n).coerceAtLeast(0f) }
    val average get() = if (hits == 0) 0 else (errSum / hits).roundToInt()
    val spread get() = if (hits < 2) 0 else sqrt((errSq / hits - (errSum / hits) * (errSum / hits)).coerceAtLeast(0.0)).roundToInt()
    val end get() = notes.maxOfOrNull { it.at + it.len } ?: 0f

    fun flash(l: Int, now: Long) { lit[l] = now }
    fun press(l: Int, t: Float, now: Long) {
        pressed[l] = true; lit[l] = now; if (auto) return; val miss = MISS * rate; var n: Note? = null; var i = first
        while (i < notes.size && notes[i].at - t <= miss) { val x = notes[i]; if (x.lane == l && x.hit == 0 && abs(x.at - t) <= miss && (n == null || abs(x.at - t) < abs(n.at - t))) n = x; i++ }
        if (n == null) { counts[0]++; life -= 0.02f; return }
        val e = ((t - n.at) / rate).roundToInt(); val q = abs(e); n.hit = if (q <= 35) 3 else if (q <= 75) 2 else 1; counts[n.hit]++; errSum += e; errSq += e.toDouble() * e; streak++; best = maxOf(best, streak); life = (life + 0.012f * n.hit).coerceAtMost(1f); if (n.len > 0f) holds[l] = n
        say(if (n.hit == 3) "Perfecto" else if (n.hit == 2) "Bien" else if (e < 0) "Temprano" else "Tarde", if (n.hit == 3) pal.good else if (n.hit == 2) pal.ink else pal.warn, now); onHit(l, n.hit)
    }
    fun release(l: Int, t: Float, now: Long) {
        pressed[l] = false; val n = holds[l] ?: return; if (auto) return; holds[l] = null
        if (t < n.at + n.len - 130f * rate) { n.drop = true; counts[5]++; streak = 0; life -= 0.03f; say("La soltaste", pal.warn, now); onMiss(l) }
    }
    private fun say(s: String, col: Int, now: Long) { word = s; wordColor = col; wordAt = now }
    /** Las que ya se pasaron, las que se tocan solas y las que se siguen sosteniendo. */
    fun step(t: Float, now: Long) {
        while (first < notes.size && t - notes[first].at - notes[first].len > 1500 * rate) first++
        var i = first
        while (i < notes.size) {
            val n = notes[i++]; if (n.at > t) break; if (n.hit != 0) continue
            if (auto) { n.hit = 3; lit[n.lane] = now; if (n.len > 0f) holds[n.lane] = n; onHit(n.lane, 3) } else if (t - n.at > MISS * rate) { n.hit = -1; counts[4]++; streak = 0; life -= 0.055f; say("Se fue", pal.soft, now); onMiss(n.lane) }
        }
        for (l in 0..3) { val n = holds[l] ?: continue; if (t >= n.at + n.len) holds[l] = null else { lit[l] = now; if (now - glowAt[l] > 110) { glowAt[l] = now; onHold(l) } } }
    }
    fun shift(ms: Long) { wordAt += ms }

    /** [v] es cuánto avanzan por milisegundo; negativo si bajan. */
    fun draw(c: Canvas, x0: Float, lw: Float, y0: Float, y1: Float, down: Boolean, v0: Float, t: Float, now: Long, words: Boolean = true, faint: Float = 1f) {
        val cell = lw / 4; val s = cell * 0.36f; val line = if (down) y1 - cell * 0.55f else y0 + cell * 0.55f; val v = if (down) -v0 else v0; val part = pal.part
        for (l in 0..3) {
            val x = x0 + cell * (l + 0.5f); val f = (1f - (now - lit[l]) / 160f).coerceIn(0f, 1f); p.style = Paint.Style.FILL; p.color = withAlpha(pal.panel, 0.55f); c.drawRoundRect(x - cell * 0.47f, y0, x + cell * 0.47f, y1, cell * 0.2f, cell * 0.2f, p)
            if (f > 0f) { p.color = withAlpha(colors[l], 0.35f * f); c.drawCircle(x, line, s * (1.25f + 0.5f * (1f - f)), p) }
            val on = pressed[l] || auto && f > 0.4f; shape(c, x, line, s * (if (on) 0.88f else 1f), l, if (on) mix(part, colors[l], 0.6f) else part, true)
        }
        // Primero las colas, para que ninguna flecha quede tapada.
        for (pass in 0..1) { var i = first; while (i < notes.size) {
            val n = notes[i++]; val y = line + (n.at - t) * v; if (if (down) y < y0 - cell else y > y1 + cell) break; val gone = n.hit < 0 || n.drop; val x = x0 + cell * (n.lane + 0.5f)
            if (pass == 0) {
                if (n.len <= 0f) continue; val held = n.hit > 0 && !n.drop; var a = if (held) line else y; var b = line + (n.at + n.len - t) * v; if (if (down) b >= a else b <= a) continue; if (a > b) { val q = a; a = b; b = q }; a = a.coerceAtLeast(y0 + 4 * d); b = b.coerceAtMost(y1 - 4 * d); if (b - a < 2f) continue
                p.style = Paint.Style.FILL; p.color = withAlpha(colors[n.lane], (if (gone) 0.18f else if (held) 0.8f else 0.5f) * faint); val w = s * 0.36f; c.drawRoundRect(x - w, a, x + w, b, w, w, p)
            } else { if (n.hit > 0 || y < y0 + s * 0.5f || y > y1 - s * 0.5f) continue; shape(c, x, y, s, n.lane, withAlpha(colors[n.lane], (if (gone) 0.3f else 1f) * faint), false) }
        } }
        if (words && now - wordAt < 420 && word.isNotEmpty()) { val f = 1f - (now - wordAt) / 420f; tp.typeface = Fonts.head; tp.textSize = minOf((30 + 4 * f) * d, lw * 0.13f); tp.color = withAlpha(wordColor, f.coerceAtMost(0.6f) / 0.6f); c.drawText(word, x0 + lw / 2, (y0 + y1) / 2, tp) }
    }
    /** Flecha redondeada hacia su lado. */
    fun shape(c: Canvas, x: Float, y: Float, s: Float, l: Int, col: Int, hollow: Boolean) {
        c.save(); c.translate(x, y); c.rotate(TURN[l]); arrow.rewind(); arrow.moveTo(-s * 0.55f, -s * 0.78f); arrow.lineTo(s * 0.7f, 0f); arrow.lineTo(-s * 0.55f, s * 0.78f); arrow.lineTo(-s * 0.18f, 0f); arrow.close()
        p.style = if (hollow) Paint.Style.STROKE else Paint.Style.FILL_AND_STROKE; p.strokeJoin = Paint.Join.ROUND; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = s * if (hollow) 0.2f else 0.3f; p.color = col; c.drawPath(arrow, p); c.restore()
    }
    companion object {
        const val MISS = 130f; private val TURN = floatArrayOf(180f, 90f, -90f, 0f)
        /** Cruceta, letras, botones de arriba, o en el teclado las flechas y D F J K. */
        fun lane(n: String) = when (n) { "LEFT", "X", "LT", "K:${android.view.KeyEvent.KEYCODE_D}" -> 0; "DOWN", "A", "LB", "K:${android.view.KeyEvent.KEYCODE_F}" -> 1; "UP", "Y", "RB", "K:${android.view.KeyEvent.KEYCODE_J}" -> 2; "RIGHT", "B", "RT", "K:${android.view.KeyEvent.KEYCODE_K}" -> 3; else -> -1 }
        /** Notas al azar con un patrón, desde el milisegundo cero. */
        fun make(seed: Long, secs: Int, pace: Pace, weave: Weave, climbs: Boolean): List<Beat> {
            val r = kotlin.random.Random(seed); val out = ArrayList<Beat>(); var last = r.nextInt(4); var way = 1; var pair = 0 to 3; var t = 0f; var i = 0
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
                if (r.nextFloat() < 0.93f) { out.add(Beat(t, last, 0f, true)); if (twin >= 0) out.add(Beat(t, twin, 0f, true)) }
                t += 1000f / rate; i++
            }
            return out
        }
    }
}
