package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import com.lalocf.padcursor.core.Gear
import com.lalocf.padcursor.core.KbKeys
import com.lalocf.padcursor.core.KbLayout
import com.lalocf.padcursor.core.KbStyle
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.overlay.Skin

/** Base de los dibujos en vivo de teclado y ratón: se redibujan solo cuando algo se presiona. */
@SuppressLint("ViewConstructor")
abstract class LiveArt(ctx: Context, protected val pal: Pal, private val w0: Float, private val h0: Float) : View(ctx) {
    protected val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val listener: () -> Unit = { postInvalidateOnAnimation() }
    protected var more = false
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Gear.listen(listener) }
    override fun onDetachedFromWindow() { Gear.unlisten(listener); super.onDetachedFromWindow() }
    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws); val wanted = (w * h0 / w0).toInt()
        setMeasuredDimension(w, when (MeasureSpec.getMode(hs)) { MeasureSpec.UNSPECIFIED -> wanted; MeasureSpec.EXACTLY -> MeasureSpec.getSize(hs); else -> minOf(wanted, MeasureSpec.getSize(hs)) })
    }
    override fun onDraw(c: Canvas) {
        val s = minOf(width / w0, height / h0); more = false
        c.save(); c.translate((width - w0 * s) / 2, (height - h0 * s) / 2); c.scale(s, s); paint(c); c.restore()
        if (more) postInvalidateOnAnimation()
    }
    abstract fun paint(c: Canvas)
    protected fun ease(v: Float, t: Float): Float { if (Math.abs(t - v) < 0.01f) return t; more = true; return v + (t - v) * 0.4f }
    protected fun fill(c: Int) { p.style = Paint.Style.FILL; p.color = c }
}

/** Teclado de verdad, visto desde arriba: se encienden las teclas que presionas. */
class KeyboardArt(ctx: Context, pal: Pal) : LiveArt(ctx, pal, 400f, 190f) {
    private class K(val r: RectF, val codes: IntArray) { var heat = 0f }
    private val keys = ArrayList<K>()
    init {
        fun row(y: Float, h: Float, vararg k: Pair<Float, Any>) { var x = 16f; val g = 3.6f; val unit = (368f - g * (k.size - 1)) / k.sumOf { it.first.toDouble() }.toFloat()
            k.forEach { (w, c) -> keys.add(K(RectF(x, y, x + unit * w, y + h), if (c is IntArray) c else intArrayOf(c as Int))); x += unit * w + g } }
        fun run(r: IntRange, base: Int): Array<Pair<Float, Any>> = Array(r.count()) { i -> Pair(1f, base + r.first + i) }
        row(18f, 15f, 1.2f to KeyEvent.KEYCODE_ESCAPE, *run(0..11, KeyEvent.KEYCODE_F1), 1.2f to KeyEvent.KEYCODE_FORWARD_DEL)
        row(38f, 24f, 1f to KeyEvent.KEYCODE_GRAVE, *run(1..9, KeyEvent.KEYCODE_0), 1f to KeyEvent.KEYCODE_0, 1f to KeyEvent.KEYCODE_MINUS, 1f to KeyEvent.KEYCODE_EQUALS, 1.9f to KeyEvent.KEYCODE_DEL)
        fun l(s: String): Array<Pair<Float, Any>> = Array(s.length) { i -> Pair(1f, KeyEvent.KEYCODE_A + (s[i] - 'a')) }
        row(66f, 24f, 1.5f to KeyEvent.KEYCODE_TAB, *l("qwertyuiop"), 1f to KeyEvent.KEYCODE_LEFT_BRACKET, 1f to KeyEvent.KEYCODE_RIGHT_BRACKET, 1.4f to KeyEvent.KEYCODE_BACKSLASH)
        row(94f, 24f, 1.8f to KeyEvent.KEYCODE_CAPS_LOCK, *l("asdfghjkl"), 1f to KeyEvent.KEYCODE_SEMICOLON, 1f to KeyEvent.KEYCODE_APOSTROPHE, 2.2f to KeyEvent.KEYCODE_ENTER)
        row(122f, 24f, 2.3f to KeyEvent.KEYCODE_SHIFT_LEFT, *l("zxcvbnm"), 1f to KeyEvent.KEYCODE_COMMA, 1f to KeyEvent.KEYCODE_PERIOD, 1f to KeyEvent.KEYCODE_SLASH, 1.5f to KeyEvent.KEYCODE_SHIFT_RIGHT, 1f to KeyEvent.KEYCODE_DPAD_UP)
        row(150f, 24f, 1.3f to KeyEvent.KEYCODE_CTRL_LEFT, 1.2f to intArrayOf(KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_FUNCTION), 1.2f to KeyEvent.KEYCODE_ALT_LEFT, 5.6f to KeyEvent.KEYCODE_SPACE, 1.2f to KeyEvent.KEYCODE_ALT_RIGHT, 1.2f to KeyEvent.KEYCODE_CTRL_RIGHT, 1f to KeyEvent.KEYCODE_DPAD_LEFT, 1f to KeyEvent.KEYCODE_DPAD_DOWN, 1f to KeyEvent.KEYCODE_DPAD_RIGHT)
    }
    private val body = LinearGradient(0f, 0f, 0f, 190f, mix(pal.shell, -1, 0.10f), mix(pal.shell, Color.BLACK, 0.28f), Shader.TileMode.CLAMP)
    override fun paint(c: Canvas) {
        p.style = Paint.Style.FILL; p.shader = body; p.color = -1; c.drawRoundRect(4f, 6f, 396f, 184f, 16f, 16f, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = pal.shellEdge; c.drawRoundRect(4f, 6f, 396f, 184f, 16f, 16f, p)
        for (k in keys) {
            k.heat = ease(k.heat, if (k.codes.any { it in Gear.keys }) 1f else 0f)
            if (k.heat > 0.01f) { fill(withAlpha(pal.accent, 0.35f * k.heat)); c.drawRoundRect(k.r.left - 3 * k.heat, k.r.top - 3 * k.heat, k.r.right + 3 * k.heat, k.r.bottom + 3 * k.heat, 7f, 7f, p) }
            fill(mix(pal.well, pal.accent, k.heat)); c.drawRoundRect(k.r, 5f, 5f, p)
            fill(mix(pal.part, pal.accent, k.heat)); c.drawRoundRect(k.r.left + 1.2f, k.r.top + k.heat, k.r.right - 1.2f, k.r.bottom - 3f + k.heat, 4.5f, 4.5f, p)
        }
    }
}

/** Ratón visto desde arriba: se encienden sus botones y se mueve un poco contigo. */
class MouseArt(ctx: Context, pal: Pal) : LiveArt(ctx, pal, 400f, 272f) {
    private var l = 0f; private var r = 0f; private var m = 0f; private var s1 = 0f; private var s2 = 0f; private var roll = 0f; private var ox = 0f; private var oy = 0f
    private var tx = 0f; private var ty = 0f
    private val shape = Path().apply { moveTo(200f, 14f); cubicTo(254f, 14f, 268f, 52f, 270f, 108f); cubicTo(273f, 190f, 262f, 258f, 200f, 258f); cubicTo(138f, 258f, 127f, 190f, 130f, 108f); cubicTo(132f, 52f, 146f, 14f, 200f, 14f); close() }
    private val body = LinearGradient(130f, 0f, 270f, 260f, mix(pal.shell, -1, 0.14f), mix(pal.shell, Color.BLACK, 0.30f), Shader.TileMode.CLAMP)
    /** Lo llama la pantalla con cada evento del ratón. */
    fun feel(e: MotionEvent) {
        if (e.isFromSource(InputDevice.SOURCE_MOUSE)) {
            tx = (e.x / rootView.width.coerceAtLeast(1) - 0.5f) * 26f; ty = (e.y / rootView.height.coerceAtLeast(1) - 0.5f) * 14f
            if (e.actionMasked == MotionEvent.ACTION_SCROLL) roll += e.getAxisValue(MotionEvent.AXIS_VSCROLL) * 5f
            postInvalidateOnAnimation()
        }
    }
    override fun paint(c: Canvas) {
        val b = Gear.buttons; fun on(x: Int) = if (b and x != 0) 1f else 0f
        l = ease(l, on(MotionEvent.BUTTON_PRIMARY)); r = ease(r, on(MotionEvent.BUTTON_SECONDARY)); m = ease(m, on(MotionEvent.BUTTON_TERTIARY)); s1 = ease(s1, on(MotionEvent.BUTTON_BACK)); s2 = ease(s2, on(MotionEvent.BUTTON_FORWARD))
        ox = ease(ox, tx); oy = ease(oy, ty)
        c.translate(ox, oy)
        for ((y, h) in listOf(118f to s1, 90f to s2)) { fill(mix(pal.part, pal.accent, h)); c.drawRoundRect(124f, y, 142f, y + 24f, 6f, 6f, p) }
        p.style = Paint.Style.FILL; p.shader = body; p.color = -1; c.drawPath(shape, p); p.shader = null
        c.save(); c.clipPath(shape)
        val hot = mix(pal.accent, -1, 0.62f)
        if (l > 0.01f) { fill(withAlpha(hot, l)); c.drawRect(120f, 0f, 199f, 106f, p) }
        if (r > 0.01f) { fill(withAlpha(hot, r)); c.drawRect(201f, 0f, 280f, 106f, p) }
        p.style = Paint.Style.STROKE; p.strokeWidth = 2.4f; p.color = pal.well; c.drawLine(200f, 10f, 200f, 106f, p); c.drawPath(Path().apply { moveTo(124f, 108f); quadTo(200f, 128f, 276f, 108f) }, p)
        c.restore()
        p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = pal.shellEdge; c.drawPath(shape, p)
        fill(pal.well); c.drawRoundRect(187f, 38f, 213f, 90f, 13f, 13f, p); fill(mix(pal.part, pal.accent, maxOf(m, 0.55f))); c.drawRoundRect(191f, 43f, 209f, 85f, 9f, 9f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.8f; p.color = withAlpha(pal.well, 0.7f)
        for (i in 0..4) { val y = 47f + ((i * 8f + roll) % 40f + 40f) % 40f; c.drawLine(194f, y, 206f, y, p) }
        c.translate(-ox, -oy)
    }
}

/** Miniatura de un estilo de teclado. */
@SuppressLint("ViewConstructor")
class KbThumb(ctx: Context, private val style: KbStyle) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val k = Skin.of(style.theme, Prefs.color); val w = width.toFloat(); val h = height.toFloat(); val g = w * 0.018f; val sides = style.layout == KbLayout.SIDES; val split = style.layout == KbLayout.SPLIT
        p.style = Paint.Style.FILL; p.color = k.bg or 0xFF000000.toInt(); c.drawRoundRect(0f, 0f, w, h, w * 0.06f, w * 0.06f, p)
        val cols = if (sides) 8 else 7; val rows = 4; val hole = if (split) w * 0.14f else 0f
        val kw = (w - g * (cols + 3) - hole) / cols; val kh = (h - g * (rows + 3)) / rows; val rad = minOf(kw, kh) * style.shape.round
        for (r in 0 until rows) for (i in 0 until cols) {
            if (r == rows - 1 && i in 2 until cols - 2 && i != 2) continue
            val wide = r == rows - 1 && i == 2; val n = if (wide) cols - 4 else 1
            val x = g * 2 + i * (kw + g) + if (split && i >= 4) hole else 0f; val y = g * 2 + r * (kh + g); val x2 = x + kw * n + g * (n - 1) + if (split && wide) hole else 0f
            val fn = r == rows - 1 && !wide || (sides && (i == 0 || i == cols - 1)); val on = r == 1 && i == 3
            if (on) { p.style = Paint.Style.FILL; p.color = k.pal.accent }
            else if (style.keys == KbKeys.OUTLINE) { p.style = Paint.Style.STROKE; p.strokeWidth = g * 0.5f; p.color = k.edge }
            else { p.style = Paint.Style.FILL; p.color = if (style.keys == KbKeys.FLAT) withAlpha(k.ink, 0.22f) else if (fn) k.fn else k.key }
            if (style.keys == KbKeys.FLAT && !on) c.drawCircle((x + x2) / 2, y + kh / 2, kh * 0.16f, p) else c.drawRoundRect(x, y, x2, y + kh, rad, rad, p)
        }
    }
}

/** Barra con todos los tonos para elegir un color exacto. */
@SuppressLint("ViewConstructor")
class HueBar(ctx: Context, private val pal: Pal, private var color: Int, private val tone: Boolean = false, private val onPick: (Int, Boolean) -> Unit) : View(ctx) {
    private val d = resources.displayMetrics.density; private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val hsv = FloatArray(3).also { Color.colorToHSV(color, it) }
    init { isFocusable = true; contentDescription = "Tono" }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), ((if (tone) 166 else 112) * d).toInt())
    private fun shade(y: Float, h: Float) = LinearGradient(13 * d, 0f, width - 13 * d, 0f, if (y == 0f) IntArray(13) { Color.HSVToColor(floatArrayOf(it * 30f % 360f, 1f, 1f)) } else if (y == 2f) intArrayOf(0xFF000000.toInt(), Color.HSVToColor(floatArrayOf(hsv[0], hsv[1], 1f))) else intArrayOf(-1, Color.HSVToColor(floatArrayOf(hsv[0], 1f, 1f))), null, Shader.TileMode.CLAMP)
    override fun onDraw(c: Canvas) {
        val r = 15 * d; val x0 = 13 * d; val x1 = width - 13 * d
        for ((i, y) in (if (tone) listOf(28 * d, 82 * d, 136 * d) else listOf(28 * d, 82 * d)).withIndex()) {
            p.style = Paint.Style.FILL; p.shader = shade(i.toFloat(), y); c.drawRoundRect(x0 - r / 2, y - r, x1 + r / 2, y + r, r, r, p); p.shader = null
            val x = x0 + (x1 - x0) * (if (i == 0) hsv[0] / 360f else if (i == 1) hsv[1] else hsv[2])
            p.color = 0xFF10163A.toInt(); c.drawCircle(x, y, 13 * d, p); p.color = -1; c.drawCircle(x, y, 10.5f * d, p); p.color = Color.HSVToColor(floatArrayOf(hsv[0], if (i == 0) 1f else hsv[1], if (i == 2) hsv[2] else 1f)); c.drawCircle(x, y, 8 * d, p)
        }
    }
    private var line = 0; private val side = Sideways(this)
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { line = (e.y / (55 * d)).toInt().coerceIn(0, if (tone) 2 else 1); side.take(e); return true }
        if (!side.take(e)) return true
        val f = ((e.x - 13 * d) / (width - 26 * d)).coerceIn(0f, 1f)
        if (line == 0) { hsv[0] = f * 359.9f; if (hsv[1] < 0.05f) hsv[1] = 1f } else if (line == 1) hsv[1] = f else hsv[2] = f
        if (!tone) hsv[2] = 1f else if (line < 2 && hsv[2] < 0.15f) hsv[2] = 0.8f; color = Color.HSVToColor(hsv); invalidate(); onPick(color, e.actionMasked == MotionEvent.ACTION_UP); return true
    }
}
