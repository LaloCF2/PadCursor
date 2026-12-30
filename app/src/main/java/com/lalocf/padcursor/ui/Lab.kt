package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Usage
import com.lalocf.padcursor.overlay.KeysPainter
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow

/** Vista que se redibuja cuando se mueve el control. */
@SuppressLint("ViewConstructor")
abstract class PadLive(ctx: Context, protected val pal: Pal, private val high: Float) : View(ctx) {
    protected val d = resources.displayMetrics.density
    protected val p = Paint(Paint.ANTI_ALIAS_FLAG); protected val tp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val l: () -> Unit = { postInvalidateOnAnimation() }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Pad.listen(l) }
    override fun onDetachedFromWindow() { Pad.unlisten(l); super.onDetachedFromWindow() }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (high * d).toInt())
    protected fun fill(c: Int) { p.style = Paint.Style.FILL; p.color = c }
    protected fun line(c: Int, w: Float) { p.style = Paint.Style.STROKE; p.strokeWidth = w * d; p.color = c; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND }
}

/** Curva de respuesta: de lado, cuánto se inclina el joystick; hacia arriba, qué tan rápido va el cursor. */
class CurveView(ctx: Context, pal: Pal, high: Float = 168f) : PadLive(ctx, pal, high) {
    private val path = Path()
    private fun speed(m: Float) = if (m <= Prefs.deadzone) 0f else ((m - Prefs.deadzone) / (Prefs.outer - Prefs.deadzone).coerceAtLeast(0.1f)).coerceIn(0f, 1f).pow(Prefs.curve)
    override fun onDraw(c: Canvas) {
        val x0 = 18 * d; val x1 = width - 18 * d; val y0 = height - 34 * d; val y1 = 18 * d; val top = 1f + Prefs.accel * 1.4f
        fun px(m: Float) = x0 + (x1 - x0) * m
        fun py(v: Float) = y0 - (y0 - y1) * v / top
        fill(withAlpha(pal.soft, 0.16f)); c.drawRoundRect(x0, y1, px(Prefs.deadzone), y0, 6 * d, 6 * d, p)
        line(pal.line, 1.5f); c.drawLine(x0, y0, x1, y0, p)
        path.rewind(); for (i in 0..60) { val m = i / 60f; if (i == 0) path.moveTo(px(m), py(speed(m))) else path.lineTo(px(m), py(speed(m))) }
        if (Prefs.accel > 0.01f) { line(withAlpha(pal.accent, 0.4f), 3f); c.drawLine(px(1f), py(1f), px(1f), py(top), p) }
        line(pal.accent, 4f); c.drawPath(path, p)
        val m = hypot(if (Prefs.swapSticks) Pad.lx else Pad.rx, if (Prefs.swapSticks) Pad.ly else Pad.ry).coerceAtMost(1f)
        fill(pal.ink); c.drawCircle(px(m), py(speed(m)), 7 * d, p); fill(pal.panel); c.drawCircle(px(m), py(speed(m)), 3.5f * d, p)
        tp.typeface = Fonts.medium; tp.textSize = 13 * d; tp.color = pal.soft; tp.textAlign = Paint.Align.LEFT; c.drawText(if (width < 230 * d) "Quieto" else "Zona muerta", x0, height - 12 * d, tp); tp.textAlign = Paint.Align.RIGHT; c.drawText("A fondo", x1, height - 12 * d, tp)
    }
}

/** Los dos joysticks con su rastro, la zona muerta y los gatillos, con números. */
class SticksView(ctx: Context, pal: Pal, private val raw: Boolean = false) : PadLive(ctx, pal, 0f) {
    private fun rad(w: Int) = minOf(w / 4f - 22 * d, 96 * d)
    override fun onMeasure(w: Int, h: Int) { val s = MeasureSpec.getSize(w); setMeasuredDimension(s, (rad(s) * 2 + (if (raw) 52 else 88) * d).toInt()) }
    private val trails = Array(2) { FloatArray(96) }; private val heads = IntArray(2)
    private val r = RectF()
    override fun onDraw(c: Canvas) {
        val rad = rad(width); val cy = rad + 18 * d
        for (i in 0..1) {
            val cx = width * (0.25f + 0.5f * i)
            val x = if (raw) (if (i == 0) Pad.rawL[0] else Pad.rawR[0]) else if (i == 0) Pad.lx else Pad.rx; val y = if (raw) (if (i == 0) Pad.rawL[1] else Pad.rawR[1]) else if (i == 0) Pad.ly else Pad.ry
            fill(if (pal.dark) withAlpha(pal.soft, 0.13f) else pal.well); c.drawCircle(cx, cy, rad, p); fill(withAlpha(pal.soft, 0.22f)); c.drawCircle(cx, cy, rad * Prefs.deadzone, p)
            line(pal.line, 1.2f); c.drawLine(cx - rad, cy, cx + rad, cy, p); c.drawLine(cx, cy - rad, cx, cy + rad, p)
            val t = trails[i]; val n = t.size / 2; heads[i] = (heads[i] + 1) % n; t[heads[i] * 2] = x; t[heads[i] * 2 + 1] = y
            for (k in 1 until n) { val a = (heads[i] - k + n) % n; fill(withAlpha(pal.accent, 0.5f * (1f - k / n.toFloat()))); c.drawCircle(cx + t[a * 2] * rad, cy + t[a * 2 + 1] * rad, 3 * d, p) }
            fill(pal.accent); c.drawCircle(cx + x * rad, cy + y * rad, 9 * d, p); line(pal.panel, 2.5f); c.drawCircle(cx + x * rad, cy + y * rad, 9 * d, p)
            tp.typeface = Fonts.medium; tp.textSize = 14.5f * d; tp.color = pal.soft; tp.textAlign = Paint.Align.CENTER
            c.drawText("%+.2f   %+.2f".format(x, y), cx, cy + rad + 24 * d, tp)
        }
        if (raw) return
        val y = cy + rad + 44 * d
        for (i in 0..1) {
            val v = if (i == 0) Pad.lt else Pad.rt; val x0 = width * 0.5f * i + 22 * d; val x1 = width * 0.5f * (i + 1) - 22 * d
            r.set(x0, y, x1, y + 16 * d); fill(if (pal.dark) withAlpha(pal.soft, 0.13f) else pal.well); c.drawRoundRect(r, 8 * d, 8 * d, p)
            if (v > 0.02f) { r.right = x0 + (x1 - x0) * v; fill(if (v > Prefs.trigger) pal.accent else mix(pal.well, pal.accent, 0.5f)); c.drawRoundRect(r, 8 * d, 8 * d, p) }
            fill(pal.ink); val tx = x0 + (x1 - x0) * Prefs.trigger; c.drawRoundRect(tx - 1.2f * d, y - 3 * d, tx + 1.2f * d, y + 19 * d, d, d, p)
        }
    }
}

/** Cómo ha bajado la batería, contando solo el tiempo encendido. */
@SuppressLint("ViewConstructor")
class BatteryChart(ctx: Context, private val pal: Pal, private val pts: List<Pair<Int, Int>>) : View(ctx) {
    private val d = resources.displayMetrics.density; private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val tp = Paint(Paint.ANTI_ALIAS_FLAG); private val path = Path()
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (120 * d).toInt())
    override fun onDraw(c: Canvas) {
        val x0 = 2 * d; val x1 = width - 2 * d; val y0 = height - 26 * d; val y1 = 8 * d; val end = pts.last().first.coerceAtLeast(1)
        fun x(t: Int) = x0 + (x1 - x0) * t / end
        fun y(v: Int) = y0 - (y0 - y1) * v / 100f
        p.style = Paint.Style.STROKE; p.strokeWidth = 1 * d; p.color = pal.line; for (v in listOf(0, 50, 100)) c.drawLine(x0, y(v), x1, y(v), p)
        path.rewind(); pts.forEachIndexed { i, (t, v) -> if (i == 0) path.moveTo(x(t), y(v)) else path.lineTo(x(t), y(v)) }
        val area = Path(path); area.lineTo(x(end), y0); area.lineTo(x0, y0); area.close(); p.style = Paint.Style.FILL; p.color = withAlpha(pal.accent, 0.2f); c.drawPath(area, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 3 * d; p.strokeJoin = Paint.Join.ROUND; p.color = pal.accent; c.drawPath(path, p)
        tp.typeface = Fonts.medium; tp.textSize = 13 * d; tp.color = pal.soft; tp.textAlign = Paint.Align.LEFT; c.drawText(if (end >= 60) "Hace ${end / 60} h de uso" else "Hace $end min de uso", x0, height - 6 * d, tp); tp.textAlign = Paint.Align.RIGHT; c.drawText("Ahora", x1, height - 6 * d, tp)
    }
}

/** Fila de botones dibujados, como "Ver + A". */
@SuppressLint("ViewConstructor")
class KeysView(ctx: Context, private val pal: Pal, var keys: List<String>, private val size: Float = 15f) : View(ctx) {
    private val d = resources.displayMetrics.density
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((KeysPainter.width(size * d, keys) + 4 * d).toInt(), (size * d * 2.2f).toInt())
    override fun onDraw(c: Canvas) = KeysPainter.draw(c, 2 * d, height / 2f, size * d, keys, pal)
}

/** Mide el centro y el alcance de cada joystick, para que uno gastado o chueco se sienta como nuevo. */
class StickCheck(private val a: MainActivity) {
    private val k = a.kit; private val id = Pad.idOf(Pad.device)
    private val title = k.text("", 22, face = Fonts.head).apply { gravity = Gravity.CENTER }; private val note = k.note("").apply { gravity = Gravity.CENTER }
    private val view = SticksView(a, a.pal, true); private var step = 0; private var until = 0L
    private var n = 0; private val sum = FloatArray(4); private val lo = FloatArray(4) { 9f }; private val hi = FloatArray(4) { -9f }; private val center = FloatArray(4); private var noise = 0f
    private val reach = FloatArray(4)
    private val btn = k.button("Empezar", R.drawable.ic_right, Kit.Btn.MAIN) { next() }
    private val tick = object : Runnable { override fun run() { sample(); if (step in 1..2) view.postDelayed(this, 16) } }

    fun start() {
        a.openSheet("Calibrar joysticks", k.col(view).apply { addView(title, k.lp(top = 4)); addView(note, k.lp(top = 6)); addView(btn, android.widget.LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(16); gravity = Gravity.CENTER_HORIZONTAL }); setPadding(0, 0, 0, k.dp(12)) })
        a.onSheetClosed = { step = 9; Pad.onRawMotion = null; view.removeCallbacks(tick) }
        say("Suelta los dos joysticks", "Deja el control quieto en la mesa y toca Empezar.")
    }
    private fun say(t: String, s: String) { title.text = t; note.text = s }
    private fun next() { if (step == 0) { step = 1; Pad.onRawMotion = { Pad.measure(it) }; until = SystemClock.uptimeMillis() + 2000; btn.visibility = View.GONE; say("No los toques", "Midiendo el centro."); view.post(tick) } else a.closeSheet() }
    private fun now(i: Int) = when (i) { 0 -> Pad.rawL[0]; 1 -> Pad.rawL[1]; 2 -> Pad.rawR[0]; else -> Pad.rawR[1] }
    private fun sample() {
        val t = SystemClock.uptimeMillis()
        if (step == 1) {
            n++; for (i in 0..3) { val v = now(i); sum[i] += v; lo[i] = minOf(lo[i], v); hi[i] = maxOf(hi[i], v) }
            if (t < until) return
            for (i in 0..3) center[i] = sum[i] / n
            if (center.any { abs(it) > 0.45f }) { step = 3; Pad.onRawMotion = null; say("Un joystick no regresa al centro", "Alguien lo está moviendo o está muy gastado. Cierra e inténtalo otra vez."); btn.visibility = View.VISIBLE; return }
            noise = (0..3).maxOf { hi[it] - lo[it] }; step = 2; until = t + 7000; say("Da vueltas con los dos", "Hasta la orilla, despacio, varias veces.")
        } else if (step == 2) {
            for (i in 0..3) reach[i] = maxOf(reach[i], abs(now(i) - center[i]))
            if (t < until) return
            fun out(x: Int): Float { val m = minOf(reach[x], reach[x + 1]); return if (m < 0.5f) 1f else m * 0.985f }   // Si no se movió, se deja como estaba.
            val dz = (noise * 1.3f + 0.045f).coerceIn(0.05f, 0.25f)
            Prefs.setSticks(id, floatArrayOf(center[0], center[1], out(0), center[2], center[3], out(2))); Prefs.deadzone = dz; Pad.remapped(); Pad.onRawMotion = null
            step = 3; btn.visibility = View.VISIBLE; ((btn as android.view.ViewGroup).let { g -> (g.getChildAt(g.childCount - 1) as android.widget.TextView).text = "Listo" })
            say("Joysticks calibrados", "Zona muerta: ${pct(dz)}. Alcance: ${pct(out(0))} el izquierdo y ${pct(out(2))} el derecho.")
        }
    }
}
