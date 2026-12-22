package com.lalocf.padcursor.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import com.lalocf.padcursor.core.PadAction
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.ui.Fonts
import com.lalocf.padcursor.ui.Pal
import com.lalocf.padcursor.ui.withAlpha
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Rueda de herramientas: se apunta con cualquier joystick y se elige con A. LB y RB cambian de página. */
class WheelView(ctx: Context) : View(ctx) {
    class Page(val title: String, val items: List<PadAction>)
    private val pages = listOf(
        Page("Navegar", listOf(PadAction.KEYBOARD, PadAction.RECENTS, PadAction.HOME, PadAction.ALL_APPS, PadAction.NOTIFICATIONS, PadAction.QUICK_SETTINGS, PadAction.SCREENSHOT, PadAction.PAUSE)),
        Page("Sonido y vista", listOf(PadAction.VOL_UP, PadAction.NEXT, PadAction.ZOOM_IN, PadAction.MUTE, PadAction.VOL_DOWN, PadAction.PLAY_PAUSE, PadAction.ZOOM_OUT, PadAction.PREVIOUS)),
        Page("Más", listOf(PadAction.NEXT_DISPLAY, PadAction.CENTER, PadAction.OPEN_APP, PadAction.COPY, PadAction.PASTE, PadAction.SPLIT, PadAction.LOCK, PadAction.POWER)),
    )
    private var page = 0
    var selected = -1; private set
    var unit = 1f
    private val pal get() = Pal(true, Prefs.color)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val glow = FloatArray(8)
    private val path = Path(); private val oval = RectF()
    private var icons = emptyList<android.graphics.drawable.Drawable>()
    var open = false; private set

    init { visibility = GONE; Fonts.load(ctx); loadIcons() }

    private fun loadIcons() { icons = pages[page].items.map { context.getDrawable(it.icon)!!.mutate() } }

    fun show() {
        open = true; page = 0; selected = -1; glow.fill(0f); loadIcons()
        visibility = VISIBLE; alpha = 0f; scaleX = 0.86f; scaleY = 0.86f
        animate().cancel(); animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(170).withEndAction(null).start()
        invalidate()
    }
    fun hide() {
        open = false
        animate().cancel(); animate().alpha(0f).scaleX(0.92f).scaleY(0.92f).setDuration(120).withEndAction { if (!open) visibility = GONE }.start()
    }
    fun turn(d: Int) { page = (page + d + pages.size) % pages.size; selected = -1; loadIcons(); invalidate() }
    fun current(): PadAction? = pages[page].items.getOrNull(selected)

    /** Regresa true si cambió la opción señalada. */
    fun aim(x: Float, y: Float): Boolean {
        if (hypot(x, y) < 0.5f) return false
        val a = Math.toDegrees(atan2(y, x).toDouble()) + 90.0
        val i = (Math.round(a / 45.0).toInt() + 8) % 8
        if (i == selected) return false
        selected = i; invalidate(); return true
    }
    fun step(d: Int) { selected = if (selected < 0) 0 else (selected + d + 8) % 8; invalidate() }

    override fun onDraw(c: Canvas) {
        val pal = pal
        val cx = width / 2f; val cy = height / 2f
        val r2 = minOf(width, height) * (if (height > width) 0.43f else 0.37f); val r1 = r2 * 0.46f
        p.style = Paint.Style.FILL; p.color = withAlpha(0xFF081419.toInt(), 0.5f); c.drawCircle(cx, cy, r2 * 1.16f, p)
        var more = false
        for (i in 0 until 8) {
            val t = if (i == selected) 1f else 0f
            if (glow[i] != t) { glow[i] += (t - glow[i]) * 0.3f; if (Math.abs(glow[i] - t) < 0.02f) glow[i] = t; more = true }
            val g = glow[i]; val mid = i * 45f - 90f; val out = r2 + r2 * 0.05f * g; val gap = 1.6f
            path.rewind()
            oval.set(cx - out, cy - out, cx + out, cy + out); path.arcTo(oval, mid - 22.5f + gap, 45f - gap * 2, true)
            oval.set(cx - r1, cy - r1, cx + r1, cy + r1); path.arcTo(oval, mid + 22.5f - gap * 2, -(45f - gap * 4), false); path.close()
            p.color = com.lalocf.padcursor.ui.mix(withAlpha(pal.panel, 0.96f), pal.accent, g); c.drawPath(path, p)
            val rad = Math.toRadians(mid.toDouble()); val rm = (r1 + out) / 2f
            val ix = cx + cos(rad).toFloat() * rm; val iy = cy + sin(rad).toFloat() * rm; val s = r2 * (0.105f + 0.02f * g)
            icons[i].apply {
                setTint(com.lalocf.padcursor.ui.mix(pal.ink, pal.onAccent, g))
                setBounds((ix - s).toInt(), (iy - s).toInt(), (ix + s).toInt(), (iy + s).toInt()); draw(c)
            }
        }
        p.color = withAlpha(pal.bg, 0.97f); c.drawCircle(cx, cy, r1 * 0.93f, p)
        val sel = current()
        tp.color = pal.ink; tp.typeface = Fonts.head
        val lines = wrap(sel?.title?.substringBefore(" (") ?: pages[page].title, r1 * 1.6f, r1 * 0.24f)
        var y = cy - (lines.size - 1) * r1 * 0.13f + if (sel == null) -r1 * 0.12f else -r1 * 0.02f
        lines.forEach { c.drawText(it, cx, y, tp); y += r1 * 0.26f }
        tp.typeface = Fonts.medium; tp.textSize = r1 * 0.15f; tp.color = pal.soft
        if (sel == null) c.drawText("Apunta y elige", cx, y + r1 * 0.02f, tp) 
        else { drawGlyph(c, cx - r1 * 0.24f, y + r1 * 0.02f, r1 * 0.12f, PadButton.A, pal); tp.textSize = r1 * 0.17f; tp.color = pal.soft; tp.typeface = Fonts.medium; c.drawText("Elegir", cx + r1 * 0.1f, y + r1 * 0.07f, tp) }
        // Páginas
        val dy = cy + r1 * 0.68f
        for (i in pages.indices) { p.color = if (i == page) pal.accent else pal.line; c.drawCircle(cx + (i - 1) * r1 * 0.17f, dy, r1 * 0.045f, p) }
        tp.textSize = r1 * 0.13f; tp.color = pal.soft; tp.typeface = Fonts.bold
        c.drawText("LB", cx - r1 * 0.42f, dy + r1 * 0.045f, tp); c.drawText("RB", cx + r1 * 0.42f, dy + r1 * 0.045f, tp)
        if (more) postInvalidateOnAnimation()
    }

    private fun wrap(s: String, max: Float, size: Float): List<String> {
        tp.textSize = size
        if (tp.measureText(s) <= max) return listOf(s)
        val out = ArrayList<String>(); var cur = ""
        s.split(' ').forEach { w -> val n = if (cur.isEmpty()) w else "$cur $w"; if (tp.measureText(n) > max && cur.isNotEmpty()) { out.add(cur); cur = w } else cur = n }
        out.add(cur); return out
    }

    companion object {
        private val gp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        /** Botón dibujado como en el control: círculo de color para ABXY y píldora para los demás. */
        fun drawGlyph(c: Canvas, x: Float, y: Float, r: Float, b: PadButton, pal: Pal) {
            gp.typeface = Fonts.bold
            if (b.color != 0) {
                gp.color = b.color; c.drawCircle(x, y, r, gp)
                gp.color = Pal.onColor(b.color); gp.textSize = r * 1.35f; c.drawText(b.glyph, x, y + r * 0.48f, gp)
            } else {
                gp.textSize = r * 1.08f
                val w = maxOf(gp.measureText(b.glyph) / 2 + r * 0.42f, r)
                gp.color = pal.soft; c.drawRoundRect(x - w, y - r * 0.86f, x + w, y + r * 0.86f, r * 0.5f, r * 0.5f, gp)
                gp.color = pal.bg; c.drawText(b.glyph, x, y + r * 0.39f, gp)
            }
        }
    }
}
