package com.lalocf.padcursor.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.view.View
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Apps
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.ui.Fonts
import com.lalocf.padcursor.ui.Pal
import com.lalocf.padcursor.ui.withAlpha
import kotlin.math.abs

/** Tira con tus apps recientes para pasar de una a otra con la cruceta, como Alt + Tab. */
class SwitcherView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val tp = Paint(Paint.ANTI_ALIAS_FLAG)
    private var apps = emptyList<String>(); private var icons = emptyList<Drawable>()
    private var pos = 0f
    var index = 0; private set
    var unit = 1f
    var open = false; private set
    /** null = la última casilla, que abre las recientes de Android. */
    val current: String? get() = apps.getOrNull(index)
    init { visibility = GONE; Fonts.load(ctx) }

    fun show(list: List<String>, start: Int) {
        apps = list; icons = list.map { Apps.icon(context, it) } + context.getDrawable(R.drawable.ic_recents)!!.mutate()
        index = start.coerceIn(0, icons.size - 1); pos = index.toFloat(); open = true
        visibility = VISIBLE; animate().cancel(); alpha = 0f; translationY = 40f * unit
        animate().alpha(1f).translationY(0f).setDuration(170).withEndAction(null).start(); invalidate()
    }
    fun hide() { open = false; animate().cancel(); animate().alpha(0f).translationY(26f * unit).setDuration(130).withEndAction { if (!open) visibility = GONE }.start() }
    fun step(d: Int) { val n = icons.size; index = (index + d + n) % n; if (abs(index - pos) > 1.5f && n > 3) pos = index.toFloat() - d; invalidate() }

    override fun onDraw(c: Canvas) {
        val pal = Pal(true, Prefs.color); val u = unit
        pos += (index - pos) * 0.28f; if (abs(index - pos) < 0.005f) pos = index.toFloat() else postInvalidateOnAnimation()
        val cell = 168f * u; val n = icons.size
        val seen = minOf(n.toFloat(), (width * 0.9f) / cell).coerceAtMost(7f); val w = seen * cell + 28f * u; val h = 292f * u
        val x0 = (width - w) / 2f; val y0 = height * 0.5f - h / 2
        p.color = withAlpha(pal.bg, 0.95f); c.drawRoundRect(x0, y0, x0 + w, y0 + h, 56f * u, 56f * u, p)
        c.save(); c.clipRect(x0 + 10f * u, y0, x0 + w - 10f * u, y0 + h)
        val half = (seen - 1) / 2f; val mid = pos.coerceIn(half.coerceAtMost((n - 1) / 2f), (n - 1 - half).coerceAtLeast((n - 1) / 2f))
        val cy = y0 + 116f * u
        for (i in 0 until n) {
            val x = width / 2f + (i - mid) * cell; if (x < x0 - cell || x > x0 + w + cell) continue
            val g = (1f - abs(i - pos)).coerceIn(0f, 1f); val s = (46f + 14f * g) * u
            if (g > 0.01f) { p.color = withAlpha(pal.accent, g); c.drawRoundRect(x - 80f * u, cy - 80f * u, x + 80f * u, cy + 80f * u, 44f * u, 44f * u, p) }
            icons[i].apply { if (i == n - 1) setTint(if (g > 0.5f) pal.onAccent else pal.soft); val k = if (i == n - 1) s * 0.72f else s; setBounds((x - k).toInt(), (cy - k).toInt(), (x + k).toInt(), (cy + k).toInt()); draw(c) }
        }
        c.restore()
        val label = current?.let { Apps.name(context, it) } ?: "Ver todas"
        tp.typeface = Fonts.bold; tp.textSize = 36f * u; tp.color = pal.ink; tp.textAlign = Paint.Align.CENTER
        val max = w - 200f * u; if (tp.measureText(label) > max) tp.textSize *= max / tp.measureText(label)
        val ly = y0 + h - 44f * u; val r = 22f * u; val tw = tp.measureText(label) / 2
        c.drawText(label, width / 2f + r, ly + tp.textSize * 0.33f, tp)
        GlyphPainter.draw(c, width / 2f + r - tw - r * 1.7f, ly, r, PadButton.A, pal)
    }
}
