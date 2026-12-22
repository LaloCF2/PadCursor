package com.lalocf.padcursor.overlay

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.lalocf.padcursor.core.CursorStyle
import com.lalocf.padcursor.ui.Pal
import com.lalocf.padcursor.ui.withAlpha

/** Dibuja el cursor. Todos los estilos llevan borde claro y oscuro para verse sobre cualquier fondo. */
class CursorPainter {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arrow = Path()

    /** r = radio en px; press va de 0 (suelto) a 1 (presionado). */
    fun draw(c: Canvas, x: Float, y: Float, r: Float, style: CursorStyle, color: Int, opacity: Float, press: Float) {
        val k = 1f - press * 0.22f
        val rr = r * k
        val edge = if (Pal.onColor(color) == -1) -1 else 0xFFFFFFFF.toInt()
        val dark = withAlpha(0xFF0A171D.toInt(), 0.55f * opacity)
        val main = withAlpha(color, opacity)
        when (style) {
            CursorStyle.CIRCLE -> {
                fill(withAlpha(color, (0.30f + press * 0.4f) * opacity)); c.drawCircle(x, y, rr, p)
                stroke(dark, r * 0.30f); c.drawCircle(x, y, rr, p)
                stroke(main, r * 0.18f); c.drawCircle(x, y, rr, p)
                fill(withAlpha(edge, opacity)); c.drawCircle(x, y, r * 0.15f, p)
            }
            CursorStyle.RING -> {
                stroke(dark, r * 0.34f); c.drawCircle(x, y, rr, p)
                stroke(main, r * 0.22f); c.drawCircle(x, y, rr, p)
            }
            CursorStyle.DOT -> {
                fill(dark); c.drawCircle(x, y, rr * 0.62f, p)
                fill(withAlpha(edge, opacity)); c.drawCircle(x, y, rr * 0.56f, p)
                fill(main); c.drawCircle(x, y, rr * 0.44f, p)
            }
            CursorStyle.CROSS -> {
                val a = r * 0.42f * k; val b = r * 1.05f * k
                for (pass in 0..1) {
                    stroke(if (pass == 0) dark else main, r * (if (pass == 0) 0.30f else 0.17f)); p.strokeCap = Paint.Cap.ROUND
                    c.drawLine(x - b, y, x - a, y, p); c.drawLine(x + a, y, x + b, y, p)
                    c.drawLine(x, y - b, x, y - a, p); c.drawLine(x, y + a, x, y + b, p)
                }
                p.strokeCap = Paint.Cap.BUTT
                fill(main); c.drawCircle(x, y, r * 0.13f, p)
            }
            CursorStyle.HALO -> {
                for (i in 3 downTo 1) { fill(withAlpha(color, 0.16f * opacity)); c.drawCircle(x, y, rr * (0.55f + i * 0.3f), p) }
                fill(withAlpha(0xFF0A171D.toInt(), 0.35f * opacity)); c.drawCircle(x, y, rr * 0.40f, p)
                fill(main); c.drawCircle(x, y, rr * 0.34f, p); fill(withAlpha(edge, opacity)); c.drawCircle(x, y, rr * 0.13f, p)
            }
            CursorStyle.ARROW -> {
                val s = r * 2.1f * k
                arrow.rewind()
                arrow.moveTo(x, y); arrow.lineTo(x, y + s); arrow.lineTo(x + s * 0.27f, y + s * 0.76f)
                arrow.lineTo(x + s * 0.44f, y + s * 1.12f); arrow.lineTo(x + s * 0.61f, y + s * 1.04f)
                arrow.lineTo(x + s * 0.44f, y + s * 0.69f); arrow.lineTo(x + s * 0.76f, y + s * 0.69f); arrow.close()
                p.strokeJoin = Paint.Join.ROUND
                stroke(dark, r * 0.40f); c.drawPath(arrow, p)
                stroke(withAlpha(edge, opacity), r * 0.22f); c.drawPath(arrow, p)
                fill(main); c.drawPath(arrow, p)
            }
        }
    }
    private fun fill(c: Int) { p.style = Paint.Style.FILL; p.color = c }
    private fun stroke(c: Int, w: Float) { p.style = Paint.Style.STROKE; p.strokeWidth = w; p.color = c }
}
