package com.lalocf.padcursor.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import android.widget.FrameLayout
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.overlay.CursorPainter
import com.lalocf.padcursor.overlay.GlyphPainter
import com.lalocf.padcursor.overlay.KeyboardView
import kotlin.math.cos
import kotlin.math.sin

/** Fondo de color con ondas que salen despacio de un punto, como la señal del control. */
@SuppressLint("ViewConstructor")
class Waves(ctx: Context, private val fill: Int, private val wave: Int, private val round: FloatArray, private val fx: Float = 0.5f, private val fy: Float = 0.5f) : FrameLayout(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val path = Path(); private val animated = ValueAnimator.areAnimatorsEnabled()
    init { setWillNotDraw(false) }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { path.rewind(); path.addRoundRect(0f, 0f, w.toFloat(), h.toFloat(), round, Path.Direction.CW) }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        p.style = Paint.Style.FILL; p.color = fill; c.drawPath(path, p)
        c.save(); c.clipPath(path)
        val x = w * fx; val y = h * fy; val far = Math.hypot(maxOf(x, w - x).toDouble(), maxOf(y, h - y).toDouble()).toFloat()
        val n = 6; val t = if (animated) (SystemClock.uptimeMillis() % 9000L) / 9000f else 0.4f
        p.style = Paint.Style.STROKE
        for (i in 0 until n) { val f = (i + t * n) / n % 1f; p.strokeWidth = far * 0.075f * (0.35f + f); p.color = withAlpha(wave, 0.17f * (1f - f) * (f * 6f).coerceAtMost(1f)); c.drawCircle(x, y, far * f, p) }
        c.restore()
        if (animated && isShown) postInvalidateDelayed(33)
    }
}

/** Hoja de mentira, mitad clara y mitad oscura, para ver cómo queda algo encima. */
@SuppressLint("ViewConstructor")
open class Paper(ctx: Context, private val pal: Pal) : FrameLayout(ctx) {
    protected val p = Paint(Paint.ANTI_ALIAS_FLAG); private val clip = Path()
    init { setWillNotDraw(false); clipToOutline = true; outlineProvider = object : android.view.ViewOutlineProvider() { override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, 26f * v.resources.displayMetrics.density) } }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val d = resources.displayMetrics.density
        p.style = Paint.Style.FILL; p.color = 0xFFF8F9FF.toInt(); c.drawRect(0f, 0f, w, h, p)
        val cut = w * 0.5f; p.color = pal.deep
        clip.rewind(); clip.moveTo(cut + h * 0.18f, 0f); clip.lineTo(w, 0f); clip.lineTo(w, h); clip.lineTo(cut - h * 0.18f, h); clip.close(); c.drawPath(clip, p)
        val lh = 9f * d; val n = (h / (lh * 2.4f)).toInt()
        for (s in 0..1) for (i in 0 until n) {
            p.color = if (s == 0) 0xFFD7DDF3.toInt() else 0xFF263064.toInt()
            val y = lh * 1.6f + i * lh * 2.4f; val edge = cut + h * 0.18f * (1 - 2 * y / h)
            val l = if (s == 0) w * 0.05f else edge + w * 0.05f; val len = (if (s == 0) edge - w * 0.05f - l else w * 0.95f - l) * (1f - (i * 7 % 5) * 0.13f)
            c.drawRoundRect(l, y, l + len, y + lh, lh / 2, lh / 2, p)
        }
    }
}

enum class Tile { BUTTONS, CURSOR, KEYBOARD, WHEEL, LIGHT, APPS }

/** Dibujitos vivos de los accesos: usan los colores y formas que ya elegiste. */
@SuppressLint("ViewConstructor")
class TileArt(ctx: Context, private val pal: Pal, private val kind: Tile) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val r = RectF(); private val painter = CursorPainter()
    private val animated = ValueAnimator.areAnimatorsEnabled()
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val cx = w / 2; val cy = h / 2; val u = h / 100f
        val t = if (animated) SystemClock.uptimeMillis() / 1000f else 0f
        p.style = Paint.Style.FILL
        when (kind) {
            Tile.BUTTONS -> { val k = 25f * u; val g = 19f * u; val b = listOf(PadButton.Y, PadButton.B, PadButton.A, PadButton.X); val on = (t / 0.9f).toInt() % 4
                b.forEachIndexed { i, x -> val a = Math.toRadians(i * 90.0 - 90); GlyphPainter.draw(c, cx + cos(a).toFloat() * k * 1.12f, cy + sin(a).toFloat() * k * 1.12f, if (i == on) g * 1.08f else g, x, pal) } }
            Tile.CURSOR -> {
                val x = cx + cos(t * 0.9f) * 34f * u; val y = cy + sin(t * 1.8f) * 16f * u
                for (i in 9 downTo 1) { val q = t - i * 0.045f; p.color = withAlpha(pal.accent, 0.05f * (10 - i)); c.drawCircle(cx + cos(q * 0.9f) * 34f * u, cy + sin(q * 1.8f) * 16f * u, (18f - i) * u, p) }
                painter.draw(c, x, y, 21f * u, Prefs.style, Prefs.color, 1f, 0f)
            }
            Tile.KEYBOARD -> { val s = 17f * u; val g = 4f * u; val on = (t / 0.55f).toInt() % 12; val order = intArrayOf(5, 6, 7, 12, 11, 10, 2, 3, 8, 13, 1, 0)
                for (row in 0..2) for (k in 0..4) { val i = row * 5 + k; val x = cx + (k - 2) * (s + g) - s / 2; val y = cy + (row - 1) * (s + g) - s / 2; p.color = if (order[on] == i) pal.accent else pal.raised; r.set(x, y, x + s, y + s); c.drawRoundRect(r, s * 0.28f, s * 0.28f, p) } }
            Tile.WHEEL -> { val on = (t / 0.5f).toInt() % 8; for (i in 0..7) { val a = Math.toRadians(i * 45.0 - 90); p.color = if (i == on) pal.accent else pal.raised; c.drawCircle(cx + cos(a).toFloat() * 33f * u, cy + sin(a).toFloat() * 33f * u, (if (i == on) 11f else 9.5f) * u, p) }; p.color = pal.raised; c.drawCircle(cx, cy, 15f * u, p) }
            Tile.LIGHT -> { val lamp = if (Pad.lightNow != 0) Pad.lightNow else pal.accent; val k = 1f + 0.07f * sin(t * 2.2f)
                for (i in 3 downTo 1) { p.color = withAlpha(lamp, 0.16f); c.drawRoundRect(cx - (30f + i * 9f * k) * u, cy - (5f + i * 9f * k) * u, cx + (30f + i * 9f * k) * u, cy + (5f + i * 9f * k) * u, 40f * u, 40f * u, p) }
                p.color = lamp; c.drawRoundRect(cx - 30f * u, cy - 6f * u, cx + 30f * u, cy + 6f * u, 6f * u, 6f * u, p) }
            Tile.APPS -> { val f = t / 1.6f; val step = f.toInt(); val e = ((f - step) * 4f).coerceAtMost(1f); val q = 1f - (1f - e) * (1f - e)
                for (i in -2..2) { val x = cx + (i - q + 1) * 34f * u; val near = (1f - Math.abs(x - cx) / (34f * u)).coerceIn(0f, 1f); val s = (12f + 7f * near) * u; p.color = mix(pal.raised, pal.accent, near); c.drawRoundRect(x - s, cy - s, x + s, cy + s, s * 0.5f, s * 0.5f, p) } }
        }
        if (animated && isShown) postInvalidateDelayed(33)
    }
}

/** Pila del control con su nivel. */
@SuppressLint("ViewConstructor")
class BatteryView(ctx: Context, private val ink: Int, private val back: Int) : View(ctx) {
    private var shown = -2f; private val l: () -> Unit = { val v = Pad.battery + if (Pad.charging) 2f else 0f; if (v != shown) { shown = v; postInvalidate() } }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Pad.listen(l) }
    override fun onDetachedFromWindow() { Pad.unlisten(l); super.onDetachedFromWindow() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val h = height.toFloat(); val w = width - h * 0.14f; val r = h * 0.3f
        p.color = ink; c.drawRoundRect(0f, 0f, w, h, r, r, p); c.drawRoundRect(w, h * 0.3f, w + h * 0.14f, h * 0.7f, h * 0.06f, h * 0.06f, p)
        val m = h * 0.11f; p.color = back; c.drawRoundRect(m, m, w - m, h - m, r * 0.75f, r * 0.75f, p)
        val v = Pad.battery.coerceIn(0f, 1f); val g = m * 2; val x = g + (w - g * 2) * v
        p.color = if (v <= 0.2f) 0xFFE5383B.toInt() else ink; if (v > 0.02f) c.drawRoundRect(g, g, maxOf(x, g + h * 0.2f), h - g, r * 0.5f, r * 0.5f, p)
    }
}

/** Mantiene la proporción real del teclado según los renglones que tenga. */
@SuppressLint("ViewConstructor")
class KeyboardHolder(ctx: Context, private val kb: KeyboardView) : FrameLayout(ctx) {
    init { addView(kb, LayoutParams(-1, -1)) }
    override fun onMeasure(w: Int, h: Int) {
        val s = MeasureSpec.getSize(w); val side = minOf(s, (420 * resources.displayMetrics.density).toInt())
        if (com.lalocf.padcursor.core.Prefs.kbMode == com.lalocf.padcursor.core.KbMode.FLOWER) { (kb.layoutParams as LayoutParams).apply { width = side; gravity = android.view.Gravity.CENTER_HORIZONTAL }; super.onMeasure(w, MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY)); return }
        (kb.layoutParams as LayoutParams).width = -1
        super.onMeasure(w, MeasureSpec.makeMeasureSpec(KeyboardView.heightFor(s.toFloat(), s < 520 * resources.displayMetrics.density).toInt(), MeasureSpec.EXACTLY))
    }
}
