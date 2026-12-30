package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import com.lalocf.padcursor.core.Daily
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.overlay.GlyphPainter
import com.lalocf.padcursor.overlay.KeysPainter
import com.lalocf.padcursor.service.PadService

/** Cuánto puede durar un entrenamiento, en segundos. */
val LENGTHS = listOf(15, 30, 60, 120, 180, 300, 420, 600)
fun lengthText(s: Int) = if (s < 60) "$s segundos" else if (s == 60) "1 minuto" else "${s / 60} minutos"

/**
 * Base de los entrenamientos: menú, conteo, pausa y resultado, todo con el control. También sirve un teclado (flechas,
 * Intro y Escape), un ratón o el dedo. Usa la hora exacta en que se mandó cada botón, no cuándo llegó.
 */
@SuppressLint("ViewConstructor")
abstract class TrainView(ctx: Context, protected val pal: Pal, protected val roof: Int, protected val low: Int, private val name: String, private val goal: Daily.Goal?, private val onExit: () -> Unit) : View(ctx) {
    protected enum class Stage { MENU, PLAY, PAUSE, DONE }
    /** Un renglón del menú: izquierda y derecha lo cambian. */
    protected class Opt(val title: String, val value: () -> String, val turn: (Int) -> Unit)
    protected class Result(val big: String, val sub: String, val record: Boolean, val rows: List<Pair<String, String>>, val title: String? = null)

    protected val d = resources.displayMetrics.density; protected val p = Paint(Paint.ANTI_ALIAS_FLAG); protected val tp = Paint(Paint.ANTI_ALIAS_FLAG)
    protected var stage = Stage.MENU; set(v) { field = v; if (v == Stage.PLAY) glow?.train(true, rest) else glow?.train(false) }
    /** La luz del control sigue lo que pasa en la prueba. */
    protected val glow get() = PadService.instance?.extras?.glow
    protected open val rest get() = 0.12f
    protected val fx = Fx(ctx).apply { on = Prefs.option("t_sound", 1) == 1 }
    /** Quién mandó lo último: 0 el primer control que se usó, 1 el otro. */
    protected var from = 0; protected val pads = ArrayList<Int>(); protected open val players get() = 1
    private fun who(id: Int) { if (players == 1) { from = 0; return }; var i = pads.indexOf(id); if (i < 0) { pads.removeAll { p -> p != -9 && Pad.all.none { it.id == p } }; if (pads.size < 2) pads.add(id); i = pads.indexOf(id) }; from = i.coerceIn(0, 1) }
    private var row = 0; private var result: Result? = null; private val axis = HashSet<String>(); private var pausedAt = 0L
    /** Izquierdo x, y y derecho x, y, ya calibrados. */
    protected val sticks = FloatArray(4); protected val sticks2 = FloatArray(4); private var lastFrame = 0L
    private var lagSum = 0f; private var lagN = 0
    protected val lag get() = if (lagN == 0) null else "${Math.round(lagSum / lagN)} ms"

    protected abstract val opts: List<Opt>
    protected abstract fun begin(now: Long)
    /** Un botón, con el nombre que tiene en el Xbox; del teclado llegan como "K:" y su código. */
    protected abstract fun input(n: String, on: Boolean, at: Long)
    protected abstract fun frame(c: Canvas, now: Long, dt: Float)
    protected abstract fun shift(ms: Long)
    protected open fun art(c: Canvas, y: Float, h: Float) {}
    protected open val help: List<Pair<List<String>, String>> get() = emptyList()
    private var met = false
    protected fun done(r: Result) { result = r; stage = Stage.DONE; if (r.record || met) fx.play(Fx.S.WIN) }
    /** Guarda el resultado en el historial. Regresa true si es un récord. */
    protected fun log(key: String, title: String, v: Float, pct: Boolean): Boolean {
        val rec = v > Prefs.best(key) && v > 0f; if (rec) Prefs.setBest(key, v); com.lalocf.padcursor.core.Progress.add(key, title, v, pct); met = goal != null && v >= goal.goal; if (met && !Daily.done()) Daily.finish(); return rec
    }
    private val all: List<Opt> get() = (if (goal != null) listOf(Opt("Reto de hoy", { goal.title }) {}) else opts) + Opt("Sonidos", { if (fx.on) "Sí" else "No" }) { fx.on = !fx.on; Prefs.setOption("t_sound", if (fx.on) 1 else 0); fx.play(Fx.S.FINE) }
    protected fun wire(b: Board) { b.onHit = { l, q -> glow?.hit(LIGHT[l], 230); fx.play(if (q == 3) Fx.S.FINE else Fx.S.HIT, 0.7f, 1f + l * 0.04f) }; b.onMiss = { fx.play(Fx.S.MISS, 0.55f) }; b.onHold = { l -> glow?.hit(LIGHT[l], 230) } }

    init {
        isClickable = true; isFocusable = true; isFocusableInTouchMode = true; defaultFocusHighlightEnabled = false; Fonts.load(ctx); contentDescription = name
        Pad.onRawKey = { e -> val n = Pad.buttonOf(e)?.name ?: arrow(e.keyCode); who(e.deviceId); if (n != null && e.repeatCount == 0 && !((n == "LT" || n == "RT") && Pad.hasTriggerAxes(e.device))) key(n, e.action == KeyEvent.ACTION_DOWN, e.eventTime) }
        Pad.onRawMotion = { e ->
            who(e.deviceId); val pre = if (from == 1) "2" else ""; val st = if (from == 1) sticks2 else sticks; Pad.readMotion(e); st[0] = Pad.lx; st[1] = Pad.ly; st[2] = Pad.rx; st[3] = Pad.ry; val hx = Pad.hatX; val hy = Pad.hatY; val lt = Pad.lt; val rt = Pad.rt
            Pad.lx = 0f; Pad.ly = 0f; Pad.rx = 0f; Pad.ry = 0f; Pad.hatX = 0; Pad.hatY = 0; Pad.lt = 0f; Pad.rt = 0f   // Que el cursor de atrás no se mueva.
            val far = stage != Stage.PLAY; val mx = if (far) st[0] else 0f; val my = if (far) st[1] else 0f
            for ((n, on) in arrayOf("LEFT" to (hx < 0 || mx < -0.6f), "RIGHT" to (hx > 0 || mx > 0.6f), "UP" to (hy < 0 || my < -0.6f), "DOWN" to (hy > 0 || my > 0.6f), "LT" to (lt > 0.35f), "RT" to (rt > 0.35f))) if (on != (pre + n in axis)) { if (on) axis.add(pre + n) else axis.remove(pre + n); key(n, on, e.eventTime) }
        }
    }
    /** Color del fondo mientras se juega, para pintar también las orillas de la pantalla. */
    protected open val scene: Int get() = pal.bg
    var onScene: ((Int?) -> Unit)? = null; private var shown: Int? = null
    open fun close() { Pad.onRawKey = null; Pad.onRawMotion = null; glow?.train(false); fx.close() }
    private fun arrow(k: Int) = when (k) { KeyEvent.KEYCODE_DPAD_UP -> "UP"; KeyEvent.KEYCODE_DPAD_DOWN -> "DOWN"; KeyEvent.KEYCODE_DPAD_LEFT -> "LEFT"; KeyEvent.KEYCODE_DPAD_RIGHT -> "RIGHT"; else -> null }
    /** Tecla de un teclado de verdad. Regresa true si aquí se usa. */
    fun keyboard(e: KeyEvent): Boolean {
        val k = e.keyCode; if (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_BACK || e.repeatCount > 0) return e.repeatCount > 0 && k != KeyEvent.KEYCODE_BACK
        val n = arrow(k) ?: if (k == KeyEvent.KEYCODE_ESCAPE) "START" else if (stage != Stage.PLAY && (k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_SPACE)) "A" else "K:$k"
        if (k == KeyEvent.KEYCODE_ESCAPE && stage != Stage.PLAY) { if (e.action == KeyEvent.ACTION_DOWN) back(); return true }
        who(-9); key(n, e.action == KeyEvent.ACTION_DOWN, e.eventTime); return true
    }
    private fun key(n: String, on: Boolean, at: Long) {
        if (stage == Stage.PLAY) {
            if (n == "START" || n == "SELECT") { if (on) { stage = Stage.PAUSE; pausedAt = SystemClock.uptimeMillis(); halt(); invalidate() }; return }
            if (on) { lagSum += (SystemClock.uptimeMillis() - at).coerceIn(0, 300); lagN++ }
            input(n, on, at); return
        }
        if (!on) return
        when (stage) {
            Stage.PAUSE -> when (n) { "A", "START" -> resume(); "X" -> { stage = Stage.MENU }; "B" -> onExit() }
            Stage.DONE -> when (n) { "A", "START" -> go(); "X", "Y" -> stage = Stage.MENU; "B" -> onExit() }
            else -> when (n) { "UP" -> row = (row + all.size - 1) % all.size; "DOWN" -> row = (row + 1) % all.size; "LEFT" -> all[row.coerceAtMost(all.size - 1)].turn(-1); "RIGHT" -> all[row.coerceAtMost(all.size - 1)].turn(1); "A", "START" -> go(); "B" -> onExit() }
        }
        row = row.coerceIn(0, all.size - 1); invalidate()
    }
    /** Atrás de Android: primero pausa, luego sale. */
    fun back() { if (stage == Stage.PLAY) key("START", true, SystemClock.uptimeMillis()) else onExit() }
    private fun go() { lagSum = 0f; lagN = 0; lastFrame = 0L; lastCount = 0; met = false; if (!ready()) { fx.play(Fx.S.MISS); invalidate(); return }; stage = Stage.PLAY; begin(SystemClock.uptimeMillis()); invalidate() }
    /** Falta algo para poder empezar. */
    protected open fun ready() = true
    protected open fun halt() {}
    private fun resume() { shift(SystemClock.uptimeMillis() - pausedAt); lastFrame = 0L; stage = Stage.PLAY; invalidate() }

    // ---- Dibujo
    override fun onDraw(c: Canvas) {
        c.drawColor(pal.bg); val now = SystemClock.uptimeMillis()
        val sc = if (stage == Stage.PLAY && scene != pal.bg) scene else null; if (sc != shown) { shown = sc; post { onScene?.invoke(sc) } }; if (keepScreenOn != (stage == Stage.PLAY)) post { keepScreenOn = stage == Stage.PLAY }
        when (stage) {
            Stage.PLAY -> { val dt = if (lastFrame == 0L) 0.008f else ((now - lastFrame) / 1000f).coerceIn(0.001f, 0.05f); lastFrame = now; frame(c, now, dt); postInvalidateOnAnimation() }
            Stage.MENU -> menu(c); Stage.PAUSE -> pause(c); Stage.DONE -> finish(c)
        }
    }
    private val zones = ArrayList<Pair<RectF, () -> Unit>>()
    protected fun fill(col: Int) { p.style = Paint.Style.FILL; p.color = col }
    protected fun stroke(col: Int, w: Float) { p.style = Paint.Style.STROKE; p.strokeWidth = w; p.color = col; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND }
    protected fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, col: Int, face: android.graphics.Typeface = Fonts.medium, a: Paint.Align = Paint.Align.CENTER) { tp.typeface = face; tp.textSize = size; tp.color = col; tp.textAlign = a; c.drawText(s, x, y, tp) }
    private fun pill(c: Canvas, x: Float, y: Float, w: Float, h: Float, s: String, on: Boolean, key: PadButton, f: () -> Unit) {
        val r = RectF(x, y, x + w, y + h); zones.add(r to f); fill(if (on) pal.accent else pal.raised); c.drawRoundRect(r, h / 2, h / 2, p)
        tp.typeface = Fonts.bold; tp.textSize = minOf(h * 0.35f, 16 * d); tp.color = if (on) pal.onAccent else pal.ink; tp.textAlign = Paint.Align.LEFT; val room = w - h * 0.48f - 29 * d; tp.measureText(s).let { if (it > room) tp.textSize *= room / it }; val g = h * 0.24f; val tw = tp.measureText(s) + g * 2 + 9 * d; var at = r.centerX() - tw / 2
        GlyphPainter.draw(c, at + g, r.centerY(), g, key, pal); at += g * 2 + 9 * d; c.drawText(s, at, r.centerY() + tp.textSize * 0.36f, tp)
    }
    private var lastCount = 0
    /** Cuenta regresiva con su sonido. */
    protected fun count(c: Canvas, left: Long, x: Float, y: Float, col: Int) { val n = (left / 650 + 1).toInt(); if (n != lastCount) { lastCount = n; fx.play(if (n == 1) Fx.S.GO else Fx.S.TICK, 0.7f) }; text(c, "$n", x, y, 58 * d, col, Fonts.head) }
    protected fun life(c: Canvas, x: Float, ty: Float, bw: Float, v: Float) { val a = x - bw / 2; fill(pal.raised); c.drawRoundRect(a, ty - 13 * d, a + bw, ty - 1 * d, 6 * d, 6 * d, p); fill(if (v < 0.25f) 0xFFE5484D.toInt() else pal.good); c.drawRoundRect(a, ty - 13 * d, a + maxOf(12 * d, bw * v.coerceIn(0f, 1f)), ty - 1 * d, 6 * d, 6 * d, p) }
    /** Qué botones tocan cada carril. */
    protected fun keysArt(c: Canvas, b: Board, y: Float, h: Float) {
        val cell = minOf(width - 36 * d, 440 * d) / 4; val x0 = (width - cell * 4) / 2; val s = minOf(cell * 0.3f, h * 0.17f); val top = y + s * 1.4f
        val keys = listOf(listOf("LEFT", "X", "LT"), listOf("DOWN", "A", "LB"), listOf("UP", "Y", "RB"), listOf("RIGHT", "B", "RT")); val room = h - s * 2.8f - 16 * d; val r = minOf(11 * d, room / 6.4f)
        for (l in 0..3) { val x = x0 + cell * (l + 0.5f); b.shape(c, x, top, s, l, b.colors[l], false); if (r > 5 * d) keys[l].forEachIndexed { i, k -> KeysPainter.draw(c, x - KeysPainter.width(r, listOf(k)) / 2, top + s * 1.5f + r * 1.2f + i * r * 2.35f, r, listOf(k), pal) } }
    }
    private fun menu(c: Canvas) {
        val opts = all
        zones.clear(); val w = width.toFloat(); val h = (height - low).toFloat(); val free = h - roof; val bw = minOf(w - 36 * d, 440 * d); val x = (w - bw) / 2; val rh = minOf(54 * d, free * 0.62f / opts.size)
        val need = rh * opts.size + 150 * d; val artH = (free - need - 20 * d).coerceIn(0f, 190 * d); var y = roof + 44 * d
        text(c, name, w / 2, y, 30 * d, pal.ink, Fonts.head); y += 18 * d; if (artH > 70 * d) { art(c, y, artH); y += artH }; y += 8 * d
        fill(pal.panel); c.drawRoundRect(x, y, x + bw, y + rh * opts.size, 22 * d, 22 * d, p)
        if (goal != null) text(c, goal.text, w / 2, y - 2 * d, minOf(14 * d, w / (goal.text.length * 0.52f)), pal.soft); opts.forEachIndexed { i, o ->
            val on = i == row; if (on) { fill(withAlpha(pal.accent, if (pal.dark) 0.24f else 0.2f)); c.drawRoundRect(x + 5 * d, y + 4 * d, x + bw - 5 * d, y + rh - 4 * d, 17 * d, 17 * d, p) }
            val cy = y + rh / 2; val ts = minOf(16 * d, rh * 0.34f); text(c, o.title, x + 20 * d, cy + ts * 0.36f, ts, pal.ink, Fonts.medium, Paint.Align.LEFT); text(c, o.value(), x + bw - 40 * d, cy + ts * 0.36f, ts, pal.accentText, Fonts.bold, Paint.Align.RIGHT)
            val tw = tp.measureText(o.value()); stroke(if (on) pal.accentText else pal.soft, 2.4f * d); for ((ax, s) in listOf(x + bw - 22 * d to 1f, x + bw - 58 * d - tw to -1f)) { c.drawLine(ax - 3 * d * s, cy - 5 * d, ax + 2 * d * s, cy, p); c.drawLine(ax + 2 * d * s, cy, ax - 3 * d * s, cy + 5 * d, p) }
            val y0 = y; zones.add(RectF(x, y0, x + bw * 0.5f, y0 + rh) to { row = i; o.turn(-1) }); zones.add(RectF(x + bw * 0.5f, y0, x + bw, y0 + rh) to { row = i; o.turn(1) }); y += rh
        }
        y += 14 * d; val bh = 50 * d; pill(c, x, y, bw * 0.6f, bh, "Empezar", true, PadButton.A) { go() }; pill(c, x + bw * 0.63f, y, bw * 0.37f, bh, "Salir", false, PadButton.B) { onExit() }
    }
    private fun pause(c: Canvas) {
        zones.clear(); val w = width.toFloat(); val h = (height - low).toFloat(); val bw = minOf(w - 40 * d, 360 * d); val x = (w - bw) / 2; var y = roof + (h - roof) * 0.32f; text(c, "En pausa", w / 2, y, 34 * d, pal.ink, Fonts.head); y += 30 * d; val bh = 52 * d
        pill(c, x, y, bw, bh, "Seguir", true, PadButton.A) { resume() }; pill(c, x, y + bh + 10 * d, bw, bh, "Cambiar opciones", false, PadButton.X) { stage = Stage.MENU }; pill(c, x, y + (bh + 10 * d) * 2, bw, bh, "Salir", false, PadButton.B) { onExit() }
    }
    private fun finish(c: Canvas) {
        val r = result ?: return; zones.clear(); val w = width.toFloat(); val h = (height - low).toFloat(); val short = h - roof < 480 * d; val bw = minOf(w - 40 * d, 430 * d); val x = (w - bw) / 2; var y = roof + (if (short) 36 else 60) * d
        text(c, r.title ?: if (goal != null) (if (met) "Reto cumplido" else "Casi. Inténtalo otra vez") else if (r.record) "Nuevo récord" else "Terminaste", w / 2, y, 26 * d, pal.ink, Fonts.head); y += (if (short) 54 else 84) * d; text(c, r.big, w / 2, y, (if (short) 48 else 66) * d, pal.accentText, Fonts.head); y += (if (r.big.any { it in "gjpq" }) 36 else 25) * d; text(c, r.sub, w / 2, y, 16 * d, pal.soft); y += 18 * d
        val bh = 50 * d; val rh = minOf(42 * d, (h - y - bh - 34 * d) / r.rows.size.coerceAtLeast(1)); fill(pal.panel); c.drawRoundRect(x, y, x + bw, y + rh * r.rows.size + 12 * d, 22 * d, 22 * d, p); y += 6 * d
        for ((a, b) in r.rows) { val s = minOf(16 * d, rh * 0.42f); text(c, a, x + 18 * d, y + rh * 0.64f, s, pal.ink, Fonts.medium, Paint.Align.LEFT); for ((i, v) in b.split('\t').reversed().withIndex()) text(c, v, x + bw - 18 * d - i * 96 * d, y + rh * 0.64f, s, pal.accentText, Fonts.bold, Paint.Align.RIGHT); y += rh }
        y = minOf(y + 22 * d, h - bh - 8 * d); val g = 8 * d; val u = (bw - g * 2) / 3
        pill(c, x, y, u, bh, "Otra", true, PadButton.A) { go() }; pill(c, x + u + g, y, u, bh, "Opciones", false, PadButton.X) { stage = Stage.MENU }; pill(c, x + (u + g) * 2, y, u, bh, "Salir", false, PadButton.B) { onExit() }
    }
    protected open fun touch(e: MotionEvent) {}
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (stage == Stage.PLAY) { touch(e); return true }
        if (e.actionMasked == MotionEvent.ACTION_UP) { zones.firstOrNull { it.first.contains(e.x, e.y) }?.second?.invoke(); invalidate() }
        return true
    }
    protected fun clock(ms: Long): String { val s = (ms.coerceAtLeast(0) + 999) / 1000; return if (s < 60) "$s s" else "${s / 60}:%02d".format(s % 60) }
    protected fun <T> around(l: List<T>, now: T, by: Int): T = l[(l.indexOf(now) + by + l.size) % l.size]
    protected fun saved(k: String, def: Int) = goal?.set?.get(k) ?: Prefs.option(k, def)
}
