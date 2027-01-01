package com.lalocf.padcursor.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import com.lalocf.padcursor.core.Clips
import com.lalocf.padcursor.core.Combo
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Spot
import com.lalocf.padcursor.ui.Fonts
import com.lalocf.padcursor.ui.Pal
import com.lalocf.padcursor.ui.withAlpha
import kotlin.math.abs

/** Marco que rodea el botón elegido con la cruceta y se desliza al siguiente, como en una consola. */
class FocusView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val now = RectF(); private val to = RectF(); private var fade = 0f; private var last = 0L; private var press = 0f
    var unit = 1f; var on = false; private set
    init { visibility = GONE }
    fun show(r: Rect, dx: Float, dy: Float) { to.set(r.left - dx, r.top - dy, r.right - dx, r.bottom - dy); if (!on && fade < 0.05f) now.set(to); on = true; visibility = VISIBLE; last = 0; invalidate() }
    fun tap() { if (on) { press = 1f; invalidate() } }
    fun hide() { if (on) { on = false; last = 0; invalidate() } }
    override fun onDraw(c: Canvas) {
        val t = SystemClock.uptimeMillis(); val dt = if (last == 0L) 0.012f else ((t - last) / 1000f).coerceIn(0.001f, 0.05f); last = t
        val k = 1f - Math.exp((-dt * 20f).toDouble()).toFloat()
        now.left += (to.left - now.left) * k; now.top += (to.top - now.top) * k; now.right += (to.right - now.right) * k; now.bottom += (to.bottom - now.bottom) * k
        fade = (fade + (if (on) dt else -dt) * 9f).coerceIn(0f, 1f); press = (press - dt * 6f).coerceAtLeast(0f)
        val u = unit; val gap = (9f - 7f * press) * u; val r = minOf(26f * u, (minOf(now.width(), now.height()) / 2f + gap)); val m = 9f * u
        val l = (now.left - gap).coerceAtLeast(m); val tp = (now.top - gap).coerceAtLeast(m); val ri = (now.right + gap).coerceAtMost(width - m).coerceAtLeast(l + 1f); val b = (now.bottom + gap).coerceAtMost(height - m).coerceAtLeast(tp + 1f)
        p.color = withAlpha(0xFF0B1030.toInt(), 0.55f * fade); p.strokeWidth = 11f * u; c.drawRoundRect(l, tp, ri, b, r, r, p)
        p.color = withAlpha(Prefs.color, fade); p.strokeWidth = 6f * u; c.drawRoundRect(l, tp, ri, b, r, r, p)
        if (abs(now.left - to.left) + abs(now.top - to.top) + abs(now.right - to.right) + abs(now.bottom - to.bottom) > 0.8f || (on && fade < 1f) || (!on && fade > 0f) || press > 0f) invalidate()
        else if (!on) visibility = GONE
    }
}

/** El trazo de un gesto mientras se dibuja. */
class InkView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path(); val points = ArrayList<FloatArray>(); var unit = 1f; var drawing = false; private set
    init { visibility = GONE }
    fun begin(x: Float, y: Float) { points.clear(); path.rewind(); path.moveTo(x, y); points.add(floatArrayOf(x, y)); drawing = true; animate().cancel(); alpha = 1f; visibility = VISIBLE; invalidate() }
    fun add(x: Float, y: Float) { val l = points.lastOrNull() ?: return; if (abs(x - l[0]) + abs(y - l[1]) < 4f || points.size > 3000) return; path.quadTo(l[0], l[1], (l[0] + x) / 2, (l[1] + y) / 2); points.add(floatArrayOf(x, y)); invalidate() }
    fun finish() { drawing = false; animate().alpha(0f).setDuration(260).withEndAction { if (!drawing) visibility = GONE }.start() }
    override fun onDraw(c: Canvas) { p.color = withAlpha(0xFF0B1030.toInt(), 0.5f); p.strokeWidth = 24f * unit; c.drawPath(path, p); p.color = Prefs.color; p.strokeWidth = 14f * unit; c.drawPath(path, p) }
}

/** Lista de lo último que se copió. */
class ClipsView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var list = emptyList<Clips.Clip>(); private var pos = 0f
    var index = 0; private set; var unit = 1f; var open = false; private set
    val current: String? get() = list.getOrNull(index)?.text
    init { visibility = GONE; Fonts.load(ctx) }
    fun show() { list = Clips.all; index = 0; pos = 0f; open = true; visibility = VISIBLE; animate().cancel(); alpha = 0f; translationY = 30f * unit; animate().alpha(1f).translationY(0f).setDuration(170).withEndAction(null).start(); invalidate() }
    fun hide() { open = false; animate().cancel(); animate().alpha(0f).translationY(20f * unit).setDuration(130).withEndAction { if (!open) visibility = GONE }.start() }
    fun step(d: Int) { if (list.isEmpty()) return; val n = index + d; index = if (n < 0) list.size - 1 else if (n >= list.size) 0 else n; if (abs(index - pos) > 1.5f) pos = index.toFloat(); invalidate() }
    fun reload() { list = Clips.all; index = index.coerceIn(0, (list.size - 1).coerceAtLeast(0)); pos = index.toFloat(); invalidate() }

    override fun onDraw(c: Canvas) {
        val pal = Pal(true, Prefs.color); val u = unit; pos += (index - pos) * 0.3f; if (abs(index - pos) < 0.005f) pos = index.toFloat() else postInvalidateOnAnimation()
        val rowH = 124f * u; val seen = minOf(5, list.size.coerceAtLeast(1)); val w = minOf(width * 0.92f, 960f * u); val h = seen * rowH + 262f * u; val x = (width - w) / 2; val y = (height - h) / 2
        p.style = Paint.Style.FILL; p.color = withAlpha(pal.bg, 0.96f); c.drawRoundRect(x, y, x + w, y + h, 56f * u, 56f * u, p)
        tp.typeface = Fonts.head; tp.textSize = 46f * u; tp.color = pal.ink; tp.textAlign = Paint.Align.LEFT; c.drawText("Lo que copiaste", x + 48f * u, y + 82f * u, tp)
        val top = y + 118f * u; c.save(); c.clipRect(x, top, x + w, top + seen * rowH)
        val first = (pos - (seen - 1) / 2f).coerceIn(0f, (list.size - seen).coerceAtLeast(0).toFloat())
        tp.typeface = Fonts.medium; tp.textSize = 34f * u
        if (list.isEmpty()) { tp.color = pal.soft; text(c, "Todavía no copias nada con PadCursor. Usa la acción Copiar y aquí se va guardando.", x + 48f * u, top, w - 96f * u, rowH) }
        list.forEachIndexed { i, clip ->
            val ry = top + (i - first) * rowH; if (ry > top + seen * rowH || ry + rowH < top) return@forEachIndexed
            val g = (1f - abs(i - pos)).coerceIn(0f, 1f); if (g > 0.01f) { p.color = withAlpha(pal.accent, g); c.drawRoundRect(x + 20f * u, ry + 5f * u, x + w - 20f * u, ry + rowH - 5f * u, 32f * u, 32f * u, p) }
            tp.color = if (g > 0.5f) pal.onAccent else pal.ink; val pin = if (clip.pinned) 54f * u else 0f
            text(c, clip.text.trim().replace('\n', ' '), x + 48f * u, ry, w - 96f * u - pin, rowH)
            if (clip.pinned) context.getDrawable(com.lalocf.padcursor.R.drawable.ic_pin)!!.mutate().apply { setTint(tp.color); val s = 20f * u; val cx = x + w - 66f * u; val cy = ry + rowH / 2; setBounds((cx - s).toInt(), (cy - s).toInt(), (cx + s).toInt(), (cy + s).toInt()); draw(c) }
        }
        c.restore()
        // Qué hace cada botón aquí.
        var hx = x + 48f * u; val hy = y + h - 64f * u; val r = 21f * u; tp.typeface = Fonts.medium; tp.textSize = 29f * u; tp.color = pal.soft
        for ((b, s) in listOf(PadButton.A to "Pegar", PadButton.Y to "Fijar", PadButton.X to "Borrar", PadButton.B to "Cerrar")) { GlyphPainter.draw(c, hx + r, hy, r, b, pal); hx += r * 2 + 12f * u; c.drawText(s, hx, hy + 10f * u, tp); hx += tp.measureText(s) + 34f * u }
    }
    private fun text(c: Canvas, s: String, x: Float, y: Float, w: Float, h: Float) {
        val l = StaticLayout.Builder.obtain(s, 0, minOf(s.length, 400), tp, w.toInt().coerceAtLeast(1)).setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).build()
        c.save(); c.translate(x, y + (h - l.height) / 2); l.draw(c); c.restore()
    }
}

/** Dibuja un botón colocado sobre un juego. */
object SpotPainter {
    /** Color de lo que maneja el segundo control. */
    const val SECOND = 0xFF35C2FF.toInt()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    fun draw(c: Canvas, s: Spot, x: Float, y: Float, r: Float, pal: Pal, solid: Boolean, picked: Boolean = false) {
        p.style = Paint.Style.FILL; p.color = withAlpha(0xFF0B1030.toInt(), if (solid) 0.55f else 0.28f); c.drawCircle(x, y, r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = r * (if (picked) 0.1f else 0.045f); p.color = if (picked) pal.accent else if (s.second) SECOND else withAlpha(0xFFFFFFFF.toInt(), 0.75f); c.drawCircle(x, y, r, p)
        if (s.second) { val k = r * 0.26f; val bx = x + r * 0.74f; val by = y - r * 0.74f; p.style = Paint.Style.FILL; p.color = SECOND; c.drawCircle(bx, by, k, p); p.color = 0xFF0B1030.toInt(); p.typeface = Fonts.bold; p.textAlign = Paint.Align.CENTER; p.textSize = k * 1.4f; c.drawText("2", bx, by + k * 0.5f, p) }
        if (s.mod.isNotEmpty()) { val t = if (s.mod == "!") "a fondo" else "con " + com.lalocf.padcursor.core.Pad.kind.label(PadButton.valueOf(s.mod.drop(1))); p.style = Paint.Style.FILL; p.typeface = Fonts.bold; p.textAlign = Paint.Align.CENTER; p.textSize = (r * 0.3f).coerceAtLeast(18f); val tw = p.measureText(t) / 2 + r * 0.14f; val ty = y + r * 1.02f; p.color = pal.accent; c.drawRoundRect(x - tw, ty - p.textSize * 0.8f, x + tw, ty + p.textSize * 0.5f, r, r, p); p.color = pal.onAccent; c.drawText(t, x, ty + p.textSize * 0.2f, p) }
        if (s.stick) { p.style = Paint.Style.FILL; p.color = withAlpha(0xFFFFFFFF.toInt(), 0.35f); c.drawCircle(x, y, r * 0.42f, p); val b = if (s.base == Spot.LS) PadButton.L3 else PadButton.R3; GlyphPainter.draw(c, x, y, r * 0.24f, b, pal); return }
        val b = Combo.button(s.base); val k = if (b != null && !b.face) 0.34f else 0.5f; KeysPainter.draw(c, x - KeysPainter.width(r * k, listOf(s.base)) / 2, y, r * k, listOf(s.base), pal)
        val dx = when (s.kind.name) { "LEFT" -> -1; "RIGHT" -> 1; else -> 0 }; val dy = when (s.kind.name) { "UP" -> -1; "DOWN" -> 1; else -> 0 }
        if (dx != 0 || dy != 0) { p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = r * 0.12f; p.color = pal.accent; val a = r * 1.22f; val g = r * 0.2f; val tx = x + dx * (a + g); val ty = y + dy * (a + g); c.drawLine(tx, ty, x + dx * a + dy * g, y + dy * a + dx * g, p); c.drawLine(tx, ty, x + dx * a - dy * g, y + dy * a - dx * g, p) }
    }
}

/** Marcas discretas de dónde está cada botón mientras se juega. */
class TouchHints(ctx: Context, private val spots: List<Spot>) : View(ctx) {
    init { Fonts.load(ctx); alpha = Prefs.touchShow }
    override fun onDraw(c: Canvas) { val pal = Pal(true, Prefs.color); val m = minOf(width, height); spots.forEach { SpotPainter.draw(c, it, it.x * width, it.y * height, minOf(it.r * m, m * 0.1f) * if (it.stick) 1f else 0.62f, pal, false) } }
}

/** Círculo que agranda lo que hay debajo del cursor. */
class LensView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val path = Path(); private val m = android.graphics.Matrix()
    private val cursor = CursorPainter(); private var img: android.graphics.Bitmap? = null; private var ix = 0f; private var iy = 0f; private var k = 1f; private var x = 0f; private var y = 0f
    var unit = 1f; var shown = false; private set
    init { visibility = GONE }
    fun at(nx: Float, ny: Float) { x = nx; y = ny; if (!shown) { shown = true; visibility = VISIBLE; animate().cancel(); alpha = 0f; animate().alpha(1f).setDuration(140).withEndAction(null).start() }; invalidate() }
    fun hide() { if (!shown) return; shown = false; animate().cancel(); animate().alpha(0f).setDuration(130).withEndAction { if (!shown) { visibility = GONE; img = null } }.start() }
    /** Imagen de la ventana, dónde empieza y a qué escala está. */
    fun image(b: android.graphics.Bitmap?, left: Float, top: Float, scale: Float) { img = b; ix = left; iy = top; k = scale; if (shown) invalidate() }
    override fun onDraw(c: Canvas) {
        val b = img ?: return; val r = 235f * unit * Prefs.lensSize; val z = Prefs.lensScale
        path.rewind(); path.addCircle(x, y, r, Path.Direction.CW); c.save(); c.clipPath(path); c.drawColor(0xFF0B1030.toInt())
        // El punto que está bajo el cursor queda en el centro.
        m.setScale(k * z, k * z); m.postTranslate(x - (x - ix) * z, y - (y - iy) * z); p.style = Paint.Style.FILL; c.drawBitmap(b, m, p); c.restore()
        p.style = Paint.Style.STROKE; p.strokeWidth = 13f * unit; p.color = withAlpha(0xFF0B1030.toInt(), 0.5f); c.drawCircle(x, y, r, p); p.strokeWidth = 7f * unit; p.color = Prefs.color; c.drawCircle(x, y, r, p)
        cursor.draw(c, x, y, 17f * unit, Prefs.style, Prefs.color, 0.9f, 0f)
    }
}
