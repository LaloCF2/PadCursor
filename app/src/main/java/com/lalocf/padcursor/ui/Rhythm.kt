package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import com.lalocf.padcursor.core.Combo
import com.lalocf.padcursor.core.Dir
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.overlay.GlyphPainter
import com.lalocf.padcursor.overlay.KeysPainter
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/** Velocidades de la prueba: notas por segundo y cuánto tarda una nota en bajar. */
enum class Pace(val title: String, val rate: Float, val fall: Float, val secs: Int) {
    SLOW("Lento", 2f, 1.5f, 30), NORMAL("Normal", 4f, 1.1f, 30), FAST("Rápido", 7f, 0.85f, 30), CRAZY("Locura", 11f, 0.62f, 30), FREE("Toques libres", 0f, 1f, 10)
}

/**
 * Prueba de ritmo: cuatro carriles con flechas que bajan. Mide la puntería, si se toca antes o después, y cuántos
 * toques por segundo se alcanzan. Usa la hora exacta en que el control mandó cada botón, no cuándo llegó.
 */
@SuppressLint("ViewConstructor")
class RhythmView(ctx: Context, private val pal: Pal, private val top: Int, private val low: Int, private val onExit: () -> Unit) : View(ctx) {
    private class Note(val at: Long, val lane: Int) { var hit = 0; var err = 0 }   // hit: 0 pendiente, 1 a 3 qué tan bien, -1 se fue
    private enum class Stage { MENU, PLAY, DONE }
    private val d = resources.displayMetrics.density; private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val tp = Paint(Paint.ANTI_ALIAS_FLAG); private val arrow = Path()
    private var stage = Stage.MENU; private var pace = Pace.NORMAL; private var notes = emptyList<Note>(); private var t0 = 0L
    private val lit = LongArray(4); private val down = BooleanArray(4); private var streak = 0; private var bestStreak = 0; private var word = ""; private var wordAt = 0L; private var wordColor = 0
    private val taps = ArrayList<Long>(); private var peak = 0; private var extra = 0; private var lagSum = 0f; private var lagN = 0
    private val color = intArrayOf(pal.accent, 0xFF35C2FF.toInt(), 0xFF63D98A.toInt(), 0xFFFF6F91.toInt())
    private var record = false

    init {
        isClickable = true; Fonts.load(ctx); contentDescription = "Prueba de ritmo"
        Pad.onRawKey = { e -> val n = Pad.buttonOf(e)?.name ?: when (e.keyCode) { KeyEvent.KEYCODE_DPAD_UP -> "UP"; KeyEvent.KEYCODE_DPAD_DOWN -> "DOWN"; KeyEvent.KEYCODE_DPAD_LEFT -> "LEFT"; KeyEvent.KEYCODE_DPAD_RIGHT -> "RIGHT"; else -> null }; if (n != null && e.repeatCount == 0) key(n, e.action == KeyEvent.ACTION_DOWN, e.eventTime) }
        Pad.onRawMotion = { e ->
            val hx = e.getAxisValue(MotionEvent.AXIS_HAT_X); val hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y); val lt = maxOf(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE)); val rt = maxOf(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS))
            for ((n, on) in arrayOf("LEFT" to (hx < -0.5f), "RIGHT" to (hx > 0.5f), "UP" to (hy < -0.5f), "DOWN" to (hy > 0.5f), "LT" to (lt > 0.4f), "RT" to (rt > 0.4f))) if (on != (n in axis)) { if (on) axis.add(n) else axis.remove(n); key(n, on, e.eventTime) }
        }
    }
    private val axis = HashSet<String>(); private val holding = HashMap<Int, HashSet<String>>()
    fun close() { Pad.onRawKey = null; Pad.onRawMotion = null }

    /** Cada carril se toca con la cruceta, con las letras o con los botones de arriba. */
    private fun lane(n: String) = when (n) { "LEFT", "X", "LT" -> 0; "DOWN", "A", "LB" -> 1; "UP", "Y", "RB" -> 2; "RIGHT", "B", "RT" -> 3; else -> -1 }
    private fun key(n: String, on: Boolean, at: Long) {
        if (stage != Stage.PLAY) { if (on) menu(n); return }
        if (n == "START" || n == "SELECT") { if (on) { stage = Stage.MENU; invalidate() }; return }
        val l = lane(n); if (l < 0) return; val set = holding.getOrPut(l) { HashSet() }
        if (on) { set.add(n); val now = SystemClock.uptimeMillis(); lagSum += (now - at).coerceIn(0, 300); lagN++; press(l, at) } else set.remove(n)
        down[l] = set.isNotEmpty()
    }
    private fun menu(n: String) {
        val all = Pace.values()
        when (n) {
            "LEFT", "UP" -> { pace = all[(pace.ordinal + all.size - 1) % all.size]; if (stage == Stage.DONE) stage = Stage.MENU }
            "RIGHT", "DOWN" -> { pace = all[(pace.ordinal + 1) % all.size]; if (stage == Stage.DONE) stage = Stage.MENU }
            "A", "START" -> play(); "B" -> onExit()
        }
        invalidate()
    }
    private fun play() {
        val r = Random(SystemClock.uptimeMillis()); val out = ArrayList<Note>(); t0 = SystemClock.uptimeMillis() + 1600; var last = -1
        if (pace != Pace.FREE) { val gap = 1000f / pace.rate; var t = 0f; while (t < pace.secs * 1000f) {
            // Sin repetir carril seguido más de lo normal, con una doble de vez en cuando y descansos cortos.
            if (r.nextFloat() < 0.88f) { var l = r.nextInt(4); if (l == last && r.nextFloat() < 0.6f) l = (l + 1 + r.nextInt(3)) % 4; last = l; out.add(Note(t0 + t.toLong(), l)); if (pace != Pace.SLOW && r.nextFloat() < 0.1f) out.add(Note(t0 + t.toLong(), (l + 1 + r.nextInt(3)) % 4)) }
            t += gap
        } }
        notes = out; streak = 0; bestStreak = 0; extra = 0; peak = 0; taps.clear(); word = ""; lagSum = 0f; lagN = 0; holding.clear(); down.fill(false); record = false; stage = Stage.PLAY; invalidate()
    }
    private fun press(l: Int, at: Long) {
        lit[l] = SystemClock.uptimeMillis(); if (at < t0 && pace == Pace.FREE) return
        taps.add(at); peak = maxOf(peak, taps.count { it > at - 1000 }); if (pace == Pace.FREE) return
        val n = notes.filter { it.lane == l && it.hit == 0 && abs(it.at - at) <= MISS }.minByOrNull { abs(it.at - at) }
        if (n == null) { extra++; return }
        n.err = (at - n.at).toInt(); val e = abs(n.err); n.hit = if (e <= 35) 3 else if (e <= 75) 2 else 1; streak++; bestStreak = maxOf(bestStreak, streak)
        word = if (n.hit == 3) "Perfecto" else if (n.hit == 2) "Bien" else if (n.err < 0) "Temprano" else "Tarde"; wordColor = if (n.hit == 3) pal.good else if (n.hit == 2) pal.ink else pal.warn; wordAt = lit[l]
    }
    private val hits get() = notes.filter { it.hit > 0 }
    /** De 0 a 1: perfecto vale todo, bien tres cuartos y lo demás poco. */
    private fun score() = if (notes.isEmpty()) 0f else notes.sumOf { when (it.hit) { 3 -> 1.0; 2 -> 0.75; 1 -> 0.35; else -> 0.0 } }.toFloat() / notes.size
    private fun finish() { stage = Stage.DONE; val v = if (pace == Pace.FREE) peak.toFloat() else score(); if (v > Prefs.best(pace.name)) { Prefs.setBest(pace.name, v); record = true } }

    override fun onDraw(c: Canvas) {
        c.drawColor(pal.bg); val w = width.toFloat(); val h = (height - low).toFloat(); val wide = w > h; val lw = minOf(w * (if (wide) 0.5f else 0.92f), 440 * d); val cell = lw / 4; val x0 = (w - lw) / 2; val now = SystemClock.uptimeMillis(); val line = top + 78 * d
        if (stage == Stage.PLAY) { lanes(c, x0, cell, line, h, now); hud(c, w, line, now); val end = if (pace == Pace.FREE) t0 + pace.secs * 1000L else (notes.lastOrNull()?.at ?: t0) + 500; if (now > end) finish(); postInvalidateOnAnimation(); return }
        if (stage == Stage.MENU) drawMenu(c, w, h, x0, cell) else drawDone(c, w, h)
    }
    private fun lanes(c: Canvas, x0: Float, cell: Float, line: Float, h: Float, now: Long) {
        val s = cell * 0.36f; val speed = (h - line) / (pace.fall * 1000f)
        for (l in 0..3) {
            val x = x0 + cell * (l + 0.5f); val f = (1f - (now - lit[l]) / 160f).coerceIn(0f, 1f)
            p.style = Paint.Style.FILL; p.color = withAlpha(pal.panel, 0.55f); c.drawRoundRect(x - cell * 0.47f, line - cell * 0.5f, x + cell * 0.47f, h - 10 * d, cell * 0.2f, cell * 0.2f, p)
            if (f > 0f) { p.color = withAlpha(color[l], 0.35f * f); c.drawCircle(x, line, s * (1.25f + 0.5f * (1f - f)), p) }
            shape(c, x, line, s * (if (down[l]) 0.88f else 1f), l, if (down[l]) mix(pal.part, color[l], 0.6f) else pal.part, true)
        }
        // Suben hacia los blancos de arriba.
        for (n in notes) { if (n.hit > 0) continue; val y = line + (n.at - now) * speed; if (n.hit == 0 && now - n.at > MISS) { n.hit = -1; streak = 0; word = "Se fue"; wordColor = pal.soft; wordAt = now }; if (y > h || y < line - cell) continue; shape(c, x0 + cell * (n.lane + 0.5f), y, s, n.lane, if (n.hit < 0) withAlpha(color[n.lane], 0.3f) else color[n.lane], false) }
        if (now - wordAt < 420 && word.isNotEmpty()) { val f = 1f - (now - wordAt) / 420f; tp.typeface = Fonts.head; tp.textAlign = Paint.Align.CENTER; tp.textSize = (30 + 4 * f) * d; tp.color = withAlpha(wordColor, f.coerceAtMost(0.6f) / 0.6f); c.drawText(word, width / 2f, line + (h - line) * 0.42f, tp) }
    }
    /** Flecha redondeada hacia su lado. */
    private fun shape(c: Canvas, x: Float, y: Float, s: Float, l: Int, col: Int, hollow: Boolean) {
        c.save(); c.translate(x, y); c.rotate(floatArrayOf(180f, 90f, -90f, 0f)[l]); arrow.rewind(); arrow.moveTo(-s * 0.55f, -s * 0.78f); arrow.lineTo(s * 0.7f, 0f); arrow.lineTo(-s * 0.55f, s * 0.78f); arrow.lineTo(-s * 0.18f, 0f); arrow.close()
        p.strokeJoin = Paint.Join.ROUND; p.strokeCap = Paint.Cap.ROUND; p.color = col; p.strokeWidth = s * 0.3f; if (hollow) { p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.2f } else p.style = Paint.Style.FILL_AND_STROKE; c.drawPath(arrow, p); p.style = Paint.Style.FILL; c.restore()
    }
    private fun hud(c: Canvas, w: Float, line: Float, now: Long) {
        tp.typeface = Fonts.bold; tp.textSize = 15 * d; tp.color = pal.soft; val y = top + 24 * d; tp.textAlign = Paint.Align.LEFT; c.drawText(if (pace == Pace.FREE) "Toca lo más rápido que puedas" else "Racha $streak", 20 * d, y, tp)
        val left = ((if (pace == Pace.FREE) t0 + pace.secs * 1000L else notes.lastOrNull()?.at ?: now) - now).coerceAtLeast(0) / 1000 + 1; tp.textAlign = Paint.Align.RIGHT; c.drawText("$left s", w - 20 * d, y, tp)
        tp.textAlign = Paint.Align.CENTER; tp.color = pal.ink
        if (now < t0) { tp.typeface = Fonts.head; tp.textSize = 54 * d; c.drawText("${(t0 - now) / 800 + 1}", w / 2, line + (height - line) * 0.42f, tp) }
        else if (pace == Pace.FREE) { tp.typeface = Fonts.head; tp.textSize = 84 * d; c.drawText("${taps.count { it > now - 1000 }}", w / 2, line + (height - line) * 0.42f, tp); tp.typeface = Fonts.medium; tp.textSize = 17 * d; tp.color = pal.soft; c.drawText("toques por segundo", w / 2, line + (height - line) * 0.42f + 34 * d, tp) }
    }

    // ---- Menú y resultado; también se tocan con el dedo
    private val zones = ArrayList<Pair<android.graphics.RectF, () -> Unit>>()
    private fun pill(c: Canvas, x: Float, y: Float, w: Float, h: Float, s: String, on: Boolean, key: PadButton? = null, f: () -> Unit) {
        val r = android.graphics.RectF(x, y, x + w, y + h); zones.add(r to f); p.style = Paint.Style.FILL; p.color = if (on) pal.accent else pal.raised; c.drawRoundRect(r, h / 2, h / 2, p)
        tp.typeface = Fonts.bold; tp.textSize = h * 0.35f; tp.color = if (on) pal.onAccent else pal.ink; tp.textAlign = Paint.Align.LEFT; val g = h * 0.24f; val tw = tp.measureText(s) + if (key != null) g * 2 + 9 * d else 0f; var at = r.centerX() - tw / 2
        if (key != null) { GlyphPainter.draw(c, at + g, r.centerY(), g, key, pal); at += g * 2 + 9 * d }; c.drawText(s, at, r.centerY() + tp.textSize * 0.36f, tp)
    }
    private fun title(c: Canvas, s: String, w: Float) { tp.typeface = Fonts.head; tp.textSize = 31 * d; tp.color = pal.ink; tp.textAlign = Paint.Align.CENTER; c.drawText(s, w / 2, top + 62 * d, tp) }
    private fun drawMenu(c: Canvas, w: Float, h: Float, x0: Float, cell: Float) {
        zones.clear(); title(c, "Prueba de ritmo", w); val bw = minOf(w - 40 * d, 400 * d); val x = (w - bw) / 2; val short = h - top < 480 * d; val bh = (if (short) 36 else 48) * d; val gap = (if (short) 6 else 9) * d; var y = top + (if (short) 80 else 104) * d
        if (!short) { for (l in 0..3) shape(c, x0 + cell * (l + 0.5f), y + cell * 0.4f, cell * 0.3f, l, color[l], false); y += cell * 0.95f
            // Con qué se toca cada carril.
            val keys = listOf(listOf("LEFT", "X", "LT"), listOf("DOWN", "A", "LB"), listOf("UP", "Y", "RB"), listOf("RIGHT", "B", "RT")); for (l in 0..3) keys[l].forEachIndexed { i, k -> val r = 11 * d; KeysPainter.draw(c, x0 + cell * (l + 0.5f) - KeysPainter.width(r, listOf(k)) / 2, y + i * 29 * d, r, listOf(k), pal) }; y += 92 * d }
        for (q in Pace.values()) { val b = Prefs.best(q.name); pill(c, x, y, bw, bh, q.title + if (b > 0f) (if (q == Pace.FREE) ", mejor ${b.roundToInt()}" else ", mejor ${(b * 100).roundToInt()}%") else "", q == pace) { if (pace == q) play() else pace = q }; y += bh + gap }
        y += gap; pill(c, x, y, bw * 0.48f, bh, "Empezar", true, PadButton.A) { play() }; pill(c, x + bw * 0.52f, y, bw * 0.48f, bh, "Salir", false, PadButton.B) { onExit() }
    }
    private fun drawDone(c: Canvas, w: Float, h: Float) {
        zones.clear(); title(c, if (record) "Nuevo récord" else pace.title, w); val bw = minOf(w - 40 * d, 420 * d); val x = (w - bw) / 2; var y = top + 150 * d; val l = hits; val avg = if (l.isEmpty()) 0 else l.map { it.err }.average().roundToInt()
        tp.typeface = Fonts.head; tp.textAlign = Paint.Align.CENTER; tp.textSize = 68 * d; tp.color = pal.accentText; c.drawText(if (pace == Pace.FREE) "$peak" else "${(score() * 100).roundToInt()}%", w / 2, y, tp); y += 26 * d
        tp.typeface = Fonts.medium; tp.textSize = 16 * d; tp.color = pal.soft; c.drawText(if (pace == Pace.FREE) "toques en tu mejor segundo" else "de puntería", w / 2, y, tp); y += 26 * d
        val spread = if (l.size < 2) 0 else Math.sqrt(l.map { (it.err - avg).toDouble() * (it.err - avg) }.average()).roundToInt()
        val rows = ArrayList<Pair<String, String>>()
        if (pace == Pace.FREE) rows.add("En ${pace.secs} segundos" to "${taps.size} toques") else {
            rows.add("Perfectas, bien, casi" to "${l.count { it.hit == 3 }}, ${l.count { it.hit == 2 }}, ${l.count { it.hit == 1 }}"); rows.add("Se fueron" to "${notes.count { it.hit < 0 }}"); rows.add("Mejor racha" to "$bestStreak")
            rows.add("Sueles tocar" to if (l.isEmpty()) "sin datos" else if (abs(avg) < 4) "justo a tiempo" else "${abs(avg)} ms ${if (avg < 0) "antes" else "después"}"); rows.add("Qué tanto varías" to "$spread ms"); rows.add("Más toques en un segundo" to "$peak")
        }
        if (lagN > 0) rows.add("Del control a la app" to "${(lagSum / lagN).roundToInt()} ms")
        val rh = minOf(42 * d, (h - y - 90 * d) / rows.size); p.style = Paint.Style.FILL; p.color = pal.panel; c.drawRoundRect(x, y, x + bw, y + rh * rows.size + 12 * d, 22 * d, 22 * d, p); y += 6 * d
        for ((a, b) in rows) { tp.textSize = minOf(16 * d, rh * 0.42f); tp.typeface = Fonts.medium; tp.textAlign = Paint.Align.LEFT; tp.color = pal.ink; c.drawText(a, x + 18 * d, y + rh * 0.64f, tp); tp.typeface = Fonts.bold; tp.textAlign = Paint.Align.RIGHT; tp.color = pal.accentText; c.drawText(b, x + bw - 18 * d, y + rh * 0.64f, tp); y += rh }
        y += 24 * d; val bh = 48 * d; y = minOf(y, h - bh - 10 * d); pill(c, x, y, bw * 0.48f, bh, "Otra vez", true, PadButton.A) { play() }; pill(c, x + bw * 0.52f, y, bw * 0.48f, bh, "Salir", false, PadButton.B) { onExit() }
    }
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val i = e.actionIndex
        if (stage != Stage.PLAY) { if (e.actionMasked == MotionEvent.ACTION_UP) { zones.firstOrNull { it.first.contains(e.x, e.y) }?.second?.invoke(); invalidate() }; return true }
        val w = width.toFloat(); val lw = minOf(w * (if (w > height) 0.5f else 0.92f), 440 * d); val l = ((e.getX(i) - (w - lw) / 2) / (lw / 4)).toInt().coerceIn(0, 3)
        when (e.actionMasked) { MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> { down[l] = true; press(l, e.eventTime) }; MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> down[l] = false }
        return true
    }
    private companion object { const val MISS = 130L }
}
