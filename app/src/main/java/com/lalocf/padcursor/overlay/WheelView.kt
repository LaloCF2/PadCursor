package com.lalocf.padcursor.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import android.view.animation.OvershootInterpolator
import com.lalocf.padcursor.core.Bind
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.WheelPlace
import com.lalocf.padcursor.core.WheelStyle
import com.lalocf.padcursor.ui.Fonts
import com.lalocf.padcursor.ui.Pal
import com.lalocf.padcursor.ui.mix
import com.lalocf.padcursor.ui.withAlpha
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Rueda de herramientas: se apunta con cualquier joystick y se elige con A. Solo tapa lo que mide. */
class WheelView(ctx: Context) : View(ctx) {
    private var page = 0
    var selected = -1; private set
    var unit = 1f
    /** Radio de la rueda en píxeles. */
    var radius = 280f; set(v) { field = v; invalidate() }
    private val pal get() = Pal(true, Prefs.color)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val glow = FloatArray(8)
    private val path = Path(); private val oval = RectF()
    private var binds = emptyList<Bind>(); private var icons = emptyList<Drawable>()
    private var px = 0f; private var py = 0f
    var open = false; private set
    val linear get() = Prefs.wheelStyle == WheelStyle.BAR
    /** En los ajustes se dibuja quieta y en medio, y se toca para editar. */
    var demo = false; set(v) { field = v; if (v) { visibility = VISIBLE; open = true; load() } }
    val pageNow get() = page

    init { visibility = GONE; Fonts.load(ctx) }

    fun load() { binds = (0..7).map { Prefs.wheel(page, it) }; icons = binds.map { it.icon(context) }; invalidate() }
    fun toPage(i: Int) { page = i; selected = -1; glow.fill(0f); load() }

    private val halfW get() = if (linear) radius * 1.62f else radius * 1.06f
    private val halfH get() = if (linear) radius * 0.42f else radius * 1.06f

    /** w y hh: tamaño de la pantalla; esta vista mide cero mientras está escondida. */
    fun show(x: Float, y: Float, w: Float, hh: Float) {
        open = true; page = 0; selected = if (linear) 0 else -1; glow.fill(0f); load()
        val m = radius * 0.08f
        val (wx, wy) = when (Prefs.wheelPlace) {
            WheelPlace.CURSOR -> if (linear) x to (if (y > hh * 0.6f) y - radius * 0.75f else y + radius * 0.75f) else x to y
            WheelPlace.CENTER -> w / 2 to hh / 2
            WheelPlace.LEFT -> 0f to hh / 2
            WheelPlace.RIGHT -> w to hh / 2
            WheelPlace.BOTTOM -> w / 2 to hh * 0.94f
        }
        fun fit(v: Float, half: Float, size: Float) = if (half * 2 + m * 2 >= size) size / 2 else v.coerceIn(half + m, size - half - m)
        px = fit(wx, halfW, w); py = fit(wy, halfH, hh)
        pivotX = px; pivotY = py
        visibility = VISIBLE; animate().cancel(); alpha = 0f; scaleX = 0.7f; scaleY = 0.7f
        animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(230).setInterpolator(OvershootInterpolator(1.3f)).withEndAction(null).start()
        invalidate()
    }
    fun hide() {
        open = false
        animate().cancel(); animate().alpha(0f).scaleX(0.85f).scaleY(0.85f).setDuration(120).setInterpolator(null).withEndAction { if (!open) visibility = GONE }.start()
    }
    fun turn(d: Int) { toPage((page + d + Prefs.WHEEL_PAGES) % Prefs.WHEEL_PAGES); if (linear) selected = 0 }
    fun current(): Bind? = binds.getOrNull(selected)

    /** Regresa true si cambió la opción señalada. */
    fun aim(x: Float, y: Float): Boolean {
        if (linear || hypot(x, y) < 0.5f) return false
        val a = Math.toDegrees(atan2(y, x).toDouble()) + 90.0
        val i = (Math.round(a / 45.0).toInt() + 8) % 8
        if (i == selected) return false
        selected = i; invalidate(); return true
    }
    fun step(d: Int) { selected = if (selected < 0) 0 else (selected + d + 8) % 8; invalidate() }

    /** Opción bajo un punto, para tocarla en los ajustes. */
    fun at(x: Float, y: Float): Int {
        val cx = width / 2f; val cy = height / 2f
        if (linear) { val cw = halfW * 2 * 0.95f / 8; val i = ((x - (cx - cw * 4)) / cw).toInt(); return if (i in 0..7 && abs(y - cy) < halfH * 1.4f) i else -1 }
        if (hypot(x - cx, y - cy) !in radius * 0.38f..radius * 1.15f) return -1
        return (Math.round((Math.toDegrees(atan2(y - cy, x - cx).toDouble()) + 90) / 45).toInt() + 8) % 8
    }
    fun mark(i: Int) { selected = i; invalidate() }

    override fun onDraw(c: Canvas) {
        if (demo) { px = width / 2f; py = height / 2f }
        var more = false
        for (i in 0 until 8) {
            val t = if (i == selected) 1f else 0f
            if (glow[i] != t) { glow[i] += (t - glow[i]) * 0.3f; if (abs(glow[i] - t) < 0.02f) glow[i] = t; more = true }
        }
        val pal = pal; val op = Prefs.wheelOpacity
        when (Prefs.wheelStyle) { WheelStyle.ORBIT -> orbit(c, pal, op); WheelStyle.RING -> ring(c, pal, op); WheelStyle.BAR -> bar(c, pal, op) }
        if (more) postInvalidateOnAnimation()
    }

    private fun drawIcon(c: Canvas, i: Int, x: Float, y: Float, s: Float, g: Float, pal: Pal) {
        val d = icons.getOrNull(i) ?: return
        val k = if (binds[i].app != null) s * 1.35f else s
        if (binds[i].app == null) d.setTint(mix(pal.ink, pal.onAccent, g))
        d.setBounds((x - k).toInt(), (y - k).toInt(), (x + k).toInt(), (y + k).toInt()); d.draw(c)
    }

    /** Ocho botones sueltos alrededor de un centro pequeño: entre ellos se sigue viendo la app. */
    private fun orbit(c: Canvas, pal: Pal, op: Float) {
        val r = radius; val orbit = r * 0.76f
        p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.012f; p.color = withAlpha(pal.accent, 0.35f * op); c.drawCircle(px, py, orbit, p); p.style = Paint.Style.FILL
        for (i in 0 until 8) {
            val g = glow[i]; val a = Math.toRadians(i * 45.0 - 90); val d = orbit + r * 0.05f * g
            val x = px + cos(a).toFloat() * d; val y = py + sin(a).toFloat() * d; val s = r * (0.205f + 0.045f * g)
            if (g > 0.01f) { p.color = withAlpha(pal.accent, 0.3f * g); c.drawCircle(x, y, s * 1.16f, p) }
            p.color = mix(withAlpha(pal.panel, op), pal.accent, g); c.drawCircle(x, y, s, p)
            drawIcon(c, i, x, y, s * 0.5f, g, pal)
        }
        hub(c, pal, op, r * 0.42f)
    }

    private fun ring(c: Canvas, pal: Pal, op: Float) {
        val r2 = radius * 0.96f; val r1 = r2 * 0.53f
        for (i in 0 until 8) {
            val g = glow[i]; val mid = i * 45f - 90f; val out = r2 + r2 * 0.06f * g; val gap = 1.8f
            path.rewind()
            oval.set(px - out, py - out, px + out, py + out); path.arcTo(oval, mid - 22.5f + gap, 45f - gap * 2, true)
            oval.set(px - r1, py - r1, px + r1, py + r1); path.arcTo(oval, mid + 22.5f - gap * 2, -(45f - gap * 4), false); path.close()
            p.color = mix(withAlpha(pal.panel, op), pal.accent, g); c.drawPath(path, p)
            val a = Math.toRadians(mid.toDouble()); val rm = (r1 + out) / 2f
            drawIcon(c, i, px + cos(a).toFloat() * rm, py + sin(a).toFloat() * rm, r2 * (0.105f + 0.02f * g), g, pal)
        }
        hub(c, pal, op, r1 * 0.88f)
    }

    /** Centro: qué hace la opción señalada, o la página y la batería del mando. */
    private fun hub(c: Canvas, pal: Pal, op: Float, r: Float) {
        p.color = withAlpha(pal.bg, maxOf(op, 0.8f)); c.drawCircle(px, py, r, p)
        val sel = current()
        if (sel != null) {
            tp.color = pal.ink; tp.typeface = Fonts.bold
            val lines = wrap(sel.short(context), r * 1.72f, r * 0.27f).take(3)
            val big = lines.maxOf { tp.measureText(it) }; if (big > r * 1.78f) tp.textSize *= r * 1.78f / big
            var y = py - (lines.size - 1) * r * 0.155f - r * 0.06f
            lines.forEach { c.drawText(it, px, y + tp.textSize * 0.35f, tp); y += r * 0.31f }
        } else {
            tp.typeface = Fonts.head; tp.color = pal.ink; tp.textSize = r * 0.36f
            c.drawText(if (Pad.batteryText != null) Pad.batteryText!! else "${page + 1}", px, py + r * 0.02f, tp)
            tp.typeface = Fonts.medium; tp.color = pal.soft; tp.textSize = r * 0.2f
            c.drawText(if (Pad.batteryText != null) "del control" else "Apunta", px, py + r * 0.26f, tp)
        }
        dots(c, pal, px, py + r * 0.68f, r * 0.055f)
    }
    private fun dots(c: Canvas, pal: Pal, x: Float, y: Float, r: Float) {
        val n = Prefs.WHEEL_PAGES
        for (i in 0 until n) { p.color = if (i == page) pal.accent else pal.shellEdge; c.drawCircle(x + (i - (n - 1) / 2f) * r * 3.4f, y, if (i == page) r * 1.25f else r, p) }
        if (demo) return
        val g = r * 2.5f
        GlyphPainter.draw(c, x - r * 5.6f - GlyphPainter.half(g, PadButton.LB), y, g, PadButton.LB, pal); GlyphPainter.draw(c, x + r * 5.6f + GlyphPainter.half(g, PadButton.RB), y, g, PadButton.RB, pal)
    }

    private fun bar(c: Canvas, pal: Pal, op: Float) {
        val hw = halfW; val h = radius * 0.21f; val cw = hw * 2 * 0.95f / 8
        p.color = withAlpha(pal.bg, op); c.drawRoundRect(px - hw, py - h, px + hw, py + h, h, h, p)
        for (i in 0 until 8) {
            val x = px + (i - 3.5f) * cw; val g = glow[i]; val s = minOf(cw * 0.45f, h * 0.84f)
            if (g > 0.01f) { p.color = withAlpha(pal.accent, g); c.drawCircle(x, py, s * (0.9f + 0.18f * g), p) }
            drawIcon(c, i, x, py, s * 0.52f, g, pal)
        }
        current()?.let {
            tp.typeface = Fonts.bold; tp.textSize = radius * 0.115f; val t = it.short(context); val w = tp.measureText(t) / 2 + radius * 0.1f
            val x = (px + (selected - 3.5f) * cw).coerceIn(px - hw + w, px + hw - w); val y = py - h - radius * 0.125f
            p.color = withAlpha(pal.panel, maxOf(op, 0.85f)); c.drawRoundRect(x - w, y - radius * 0.09f, x + w, y + radius * 0.09f, radius * 0.09f, radius * 0.09f, p)
            tp.color = pal.ink; c.drawText(t, x, y + tp.textSize * 0.35f, tp)
        }
        dots(c, pal, px, py + h + radius * 0.1f, radius * 0.024f)
    }

    private fun wrap(s: String, max: Float, size: Float): List<String> {
        tp.textSize = size
        if (tp.measureText(s) <= max * 0.9f) return listOf(s)
        val out = ArrayList<String>(); var cur = ""
        s.split(' ').forEach { w -> val n = if (cur.isEmpty()) w else "$cur $w"; if (tp.measureText(n) > max * 0.9f && cur.isNotEmpty()) { out.add(cur); cur = w } else cur = n }
        out.add(cur); return out
    }
}
