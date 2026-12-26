package com.lalocf.padcursor.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import com.lalocf.padcursor.core.Bind
import com.lalocf.padcursor.core.Combo
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadAction
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Rules
import com.lalocf.padcursor.ui.Fonts
import com.lalocf.padcursor.ui.Pal
import com.lalocf.padcursor.ui.withAlpha

/** Dibuja las teclas de una combinación en una fila: botones del mando y flechas de la cruceta. */
object KeysPainter {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val path = Path()
    private fun half(r: Float, k: String) = Combo.button(k)?.let { GlyphPainter.half(r, it) } ?: r
    fun width(r: Float, keys: List<String>): Float { var w = 0f; keys.forEachIndexed { i, k -> if (i > 0) w += r * 1.5f; w += half(r, k) * 2 }; return w }
    /** Uno tras otro, sin el signo de más: se presionan en orden. */
    fun rowWidth(r: Float, keys: List<String>) = keys.sumOf { (half(r, it) * 2).toDouble() }.toFloat() + r * 0.35f * (keys.size - 1).coerceAtLeast(0)
    fun row(c: Canvas, x: Float, y: Float, r: Float, keys: List<String>, pal: Pal) { var at = x; keys.forEach { k -> val h = half(r, k); val b = Combo.button(k); if (b != null) GlyphPainter.draw(c, at + h, y, r, b, pal) else arrow(c, at + h, y, r, k, pal); at += h * 2 + r * 0.35f } }
    fun draw(c: Canvas, x: Float, y: Float, r: Float, keys: List<String>, pal: Pal) {
        var at = x
        keys.forEachIndexed { i, k ->
            if (i > 0) { p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.17f; p.strokeCap = Paint.Cap.ROUND; p.color = pal.soft; val m = at + r * 0.75f; val s = r * 0.3f; c.drawLine(m - s, y, m + s, y, p); c.drawLine(m, y - s, m, y + s, p); at += r * 1.5f }
            val h = half(r, k); val b = Combo.button(k)
            if (b != null) GlyphPainter.draw(c, at + h, y, r, b, pal) else arrow(c, at + h, y, r, k, pal)
            at += h * 2
        }
    }
    /** Cruceta con la dirección encendida. */
    private fun arrow(c: Canvas, x: Float, y: Float, r: Float, k: String, pal: Pal) {
        val a = r * 0.34f; p.style = Paint.Style.FILL; p.color = pal.soft
        c.drawRoundRect(x - r, y - a, x + r, y + a, a * 0.5f, a * 0.5f, p); c.drawRoundRect(x - a, y - r, x + a, y + r, a * 0.5f, a * 0.5f, p)
        val dx = if (k == "LEFT") -1 else if (k == "RIGHT") 1 else 0; val dy = if (k == "UP") -1 else if (k == "DOWN") 1 else 0
        p.color = pal.accent; val m = r * 0.68f; val g = r * 0.46f; path.rewind()
        path.moveTo(x + dx * (m + g), y + dy * (m + g)); path.lineTo(x + dx * m * 0.7f + dy * g, y + dy * m * 0.7f + dx * g); path.lineTo(x + dx * m * 0.7f - dy * g, y + dy * m * 0.7f - dx * g); path.close(); c.drawPath(path, p)
    }
}

/** Hoja que muestra encima de cualquier app qué hace cada botón y cada combinación. */
class HelpView(ctx: Context) : View(ctx) {
    private class Row(val keys: List<String>, val text: String)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val tp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var rows = emptyList<Row>(); private var split = 0
    var unit = 1f
    var open = false; private set
    init { visibility = GONE; Fonts.load(ctx) }

    fun show() {
        val one = PadButton.values().filter { Pad.kind.has(it) && Rules.action(it).action != PadAction.NONE }.map { b ->
            fun low(x: Bind) = x.short(context).replaceFirstChar { it.lowercase() }
            Row(listOf(b.name), Rules.action(b).short(context) + (Rules.twice(b)?.let { ", dos veces: ${low(it)}" } ?: "") + (Rules.hold(b)?.let { ", mantener: ${low(it)}" } ?: ""))
        }
        split = one.size; rows = one + Prefs.combos.map { Row(it.keys, it.bind.short(context)) } + Row(listOf("SELECT", "START"), "Pausar o seguir")
        open = true; visibility = VISIBLE; animate().cancel(); alpha = 0f; scaleX = 0.96f; scaleY = 0.96f; animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(170).withEndAction(null).start(); invalidate()
    }
    fun hide() { if (!open) return; open = false; animate().cancel(); animate().alpha(0f).setDuration(130).withEndAction { if (!open) visibility = GONE }.start() }

    override fun onDraw(c: Canvas) {
        val pal = Pal(true, Prefs.color, Prefs.backdrop); val w = width.toFloat(); val h = height.toFloat()
        p.color = withAlpha(pal.bg, 0.95f); c.drawRect(0f, 0f, w, h, p)
        // Los botones van en una columna y las combinaciones en otra, o en dos si la pantalla es ancha.
        val more = rows.drop(split); val cols = listOf(rows.take(split)) + if (w > h * 1.2f) more.chunked((more.size + 1) / 2) else listOf(more)
        val top = h * 0.06f; val head = 84f * unit; val room = h * 0.93f - top - head
        val step = minOf(100f * unit, room / cols.maxOf { it.size }); val r = minOf(step * 0.3f, 25f * unit); val margin = w * 0.05f; val size = minOf(step * 0.42f, 33f * unit)
        tp.typeface = Fonts.head; tp.textSize = 46f * unit; tp.color = pal.ink; tp.textAlign = Paint.Align.LEFT; c.drawText("Tus atajos", margin, top + 34f * unit, tp)
        tp.typeface = Fonts.medium; tp.textSize = 26f * unit; tp.color = pal.soft; tp.textAlign = Paint.Align.RIGHT; c.drawText("Cualquier botón cierra", w - margin, top + 32f * unit, tp)
        val reach = cols.map { l -> (l.maxOfOrNull { KeysPainter.width(r, it.keys) } ?: 0f) + r * 1.3f }
        val free = (w - margin * 2 - reach.sum()) / cols.size; val gap = 26f * unit; var x = margin
        cols.forEachIndexed { n, l ->
            text.typeface = if (n == 0) Fonts.text else Fonts.medium; text.color = pal.ink; text.textSize = size
            l.forEachIndexed { i, row ->
                val y = top + head + (i + 0.5f) * step; KeysPainter.draw(c, x, y, r, row.keys, pal)
                val t = StaticLayout.Builder.obtain(row.text, 0, row.text.length, text, (free - gap).toInt().coerceAtLeast(1)).setMaxLines(if (step > size * 2.4f) 2 else 1).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).build()
                c.save(); c.translate(x + reach[n], y - t.height / 2f); t.draw(c); c.restore()
            }
            x += reach[n] + free
        }
    }
}
