package com.lalocf.padcursor.overlay

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.cos
import kotlin.math.sin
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
            CursorStyle.PIXEL -> grid(c, x, y, r * 2.5f * k, ARROW8, 0f, 0f, dark, withAlpha(edge, opacity), main)
            CursorStyle.PAW -> {
                fill(dark); paw(c, x, y, rr * 1.06f, r * 0.12f); fill(withAlpha(edge, opacity)); paw(c, x, y, rr * 1.06f, r * 0.06f); fill(main); paw(c, x, y, rr * 1.06f, -r * 0.02f)
            }
            CursorStyle.TARGET -> {
                for (pass in 0..1) { val c0 = if (pass == 0) dark else main; stroke(c0, r * (if (pass == 0) 0.26f else 0.15f)); c.drawCircle(x, y, rr * 0.92f, p); c.drawCircle(x, y, rr * 0.48f, p) }
                fill(withAlpha(edge, opacity)); c.drawCircle(x, y, r * 0.17f, p); fill(main); c.drawCircle(x, y, r * 0.11f, p)
            }
            CursorStyle.ORBIT -> {
                stroke(dark, r * 0.22f); c.drawCircle(x, y, rr * 0.86f, p); stroke(withAlpha(color, 0.6f * opacity), r * 0.1f); c.drawCircle(x, y, rr * 0.86f, p)
                for (i in 0..2) { val a = Math.toRadians(i * 120.0 - 90 + press * 60); val ox = x + cos(a).toFloat() * rr * 0.86f; val oy = y + sin(a).toFloat() * rr * 0.86f; fill(dark); c.drawCircle(ox, oy, r * 0.27f, p); fill(main); c.drawCircle(ox, oy, r * 0.21f, p) }
                fill(dark); c.drawCircle(x, y, r * 0.2f, p); fill(withAlpha(edge, opacity)); c.drawCircle(x, y, r * 0.15f, p)
            }
            CursorStyle.CORNERS -> for (pass in 0..1) {
                stroke(if (pass == 0) dark else main, r * (if (pass == 0) 0.32f else 0.19f)); p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND; val a = rr * 0.86f; val l = rr * 0.42f
                for (sx in intArrayOf(-1, 1)) for (sy in intArrayOf(-1, 1)) { arrow.rewind(); arrow.moveTo(x + sx * a, y + sy * (a - l)); arrow.lineTo(x + sx * a, y + sy * a); arrow.lineTo(x + sx * (a - l), y + sy * a); c.drawPath(arrow, p) }
                p.strokeCap = Paint.Cap.BUTT; fill(if (pass == 0) dark else main); c.drawCircle(x, y, r * (if (pass == 0) 0.19f else 0.13f), p)
            }
            CursorStyle.BUBBLE -> {
                fill(withAlpha(color, (0.22f + press * 0.4f) * opacity)); c.drawCircle(x, y, rr, p); stroke(dark, r * 0.16f); c.drawCircle(x, y, rr, p); stroke(main, r * 0.09f); c.drawCircle(x, y, rr, p)
                stroke(withAlpha(edge, 0.9f * opacity), r * 0.13f); p.strokeCap = Paint.Cap.ROUND; c.drawArc(x - rr * 0.68f, y - rr * 0.68f, x + rr * 0.68f, y + rr * 0.68f, 190f, 62f, false, p); p.strokeCap = Paint.Cap.BUTT
                fill(withAlpha(edge, opacity)); c.drawCircle(x, y, r * 0.11f, p)
            }
            CursorStyle.HAND, CursorStyle.SPARK, CursorStyle.STAR, CursorStyle.HEART, CursorStyle.BOLT, CursorStyle.GEM, CursorStyle.NOTE, CursorStyle.DART -> {
                figure(style, x, y, rr); p.strokeJoin = Paint.Join.ROUND
                stroke(dark, r * 0.40f); c.drawPath(arrow, p); stroke(withAlpha(edge, opacity), r * 0.22f); c.drawPath(arrow, p); fill(main); c.drawPath(arrow, p)
                if (style == CursorStyle.GEM) { stroke(withAlpha(edge, 0.75f * opacity), r * 0.08f); val t = y - rr * 0.38f; c.drawLine(x - rr * 1.0f, t, x + rr * 1.0f, t, p); c.drawLine(x - rr * 0.36f, t, x, y + rr * 0.9f, p); c.drawLine(x + rr * 0.36f, t, x, y + rr * 0.9f, p) }
                if (!style.tip) { fill(withAlpha(edge, opacity)); if (style != CursorStyle.GEM && style != CursorStyle.NOTE) c.drawCircle(x, y, r * 0.12f, p) }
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
    /** Siluetas; las que apuntan tienen su punta en (x, y) y las demás su centro. */
    private fun figure(s: CursorStyle, x: Float, y: Float, r: Float) {
        val a = arrow; a.rewind()
        fun poly(vararg v: Float, k: Float = r) { a.moveTo(x + v[0] * k, y + v[1] * k); for (i in 2 until v.size step 2) a.lineTo(x + v[i] * k, y + v[i + 1] * k); a.close() }
        fun rays(n: Int, inner: Float, outer: Float, turn: Double) { for (i in 0 until n * 2) { val t = Math.PI * i / n + turn; val q = if (i % 2 == 0) outer else inner; val px = x + cos(t).toFloat() * q * r; val py = y + sin(t).toFloat() * q * r; if (i == 0) a.moveTo(px, py) else a.lineTo(px, py) }; a.close() }
        when (s) {
            CursorStyle.STAR -> rays(5, 0.52f, 1.12f, -Math.PI / 2)
            CursorStyle.SPARK -> { a.moveTo(x, y - r * 1.2f); a.quadTo(x + r * 0.14f, y - r * 0.14f, x + r * 1.2f, y); a.quadTo(x + r * 0.14f, y + r * 0.14f, x, y + r * 1.2f); a.quadTo(x - r * 0.14f, y + r * 0.14f, x - r * 1.2f, y); a.quadTo(x - r * 0.14f, y - r * 0.14f, x, y - r * 1.2f); a.close() }
            CursorStyle.HEART -> { a.moveTo(x, y + r * 0.98f); a.cubicTo(x - r * 1.5f, y + r * 0.05f, x - r * 1.05f, y - r * 1.05f, x, y - r * 0.38f); a.cubicTo(x + r * 1.05f, y - r * 1.05f, x + r * 1.5f, y + r * 0.05f, x, y + r * 0.98f); a.close() }
            CursorStyle.BOLT -> poly(0.28f, -1.15f, -0.72f, 0.18f, -0.08f, 0.18f, -0.3f, 1.15f, 0.72f, -0.26f, 0.08f, -0.26f)
            CursorStyle.GEM -> poly(-0.55f, -0.92f, 0.55f, -0.92f, 1.05f, -0.38f, 0f, 1.0f, -1.05f, -0.38f)
            CursorStyle.DART -> poly(0f, 0f, 2.15f, 0.82f, 1.12f, 1.12f, 0.82f, 2.15f)
            CursorStyle.NOTE -> { a.addOval(x - r * 0.85f, y + r * 0.3f, x + r * 0.05f, y + r * 1.0f, Path.Direction.CW); val q = Path(); q.moveTo(x - r * 0.17f, y + r * 0.66f); q.lineTo(x - r * 0.17f, y - r * 1.1f); q.lineTo(x + r * 0.05f, y - r * 1.1f); q.cubicTo(x + r * 0.2f, y - r * 0.55f, x + r * 0.9f, y - r * 0.55f, x + r * 0.72f, y + r * 0.22f); q.cubicTo(x + r * 0.6f, y - r * 0.18f, x + r * 0.3f, y - r * 0.3f, x + r * 0.05f, y - r * 0.32f); q.lineTo(x + r * 0.05f, y + r * 0.66f); q.close(); a.op(q, Path.Op.UNION) }
            CursorStyle.HAND -> {
                // Un dedo que señala, con los otros tres doblados y el pulgar.
                val u = r * 0.40f; a.addRoundRect(x - u * 0.55f, y, x + u * 0.65f, y + u * 4.2f, u * 0.6f, u * 0.6f, Path.Direction.CW); val q = Path()
                for (i in 0..2) { q.rewind(); q.addRoundRect(x + u * (0.62f + i * 1.0f), y + u * (1.9f + i * 0.22f), x + u * (1.72f + i * 1.0f), y + u * 4.4f, u * 0.55f, u * 0.55f, Path.Direction.CW); a.op(q, Path.Op.UNION) }
                q.rewind(); q.addRoundRect(x - u * 0.55f, y + u * 3.0f, x + u * 3.72f, y + u * 6.1f, u * 1.3f, u * 1.3f, Path.Direction.CW); a.op(q, Path.Op.UNION)
                q.rewind(); q.moveTo(x - u * 0.4f, y + u * 5.0f); q.lineTo(x - u * 1.75f, y + u * 3.3f); q.quadTo(x - u * 1.5f, y + u * 2.4f, x - u * 0.6f, y + u * 2.9f); q.lineTo(x + u * 0.6f, y + u * 3.9f); q.close(); a.op(q, Path.Op.UNION)
            }
            else -> {}
        }
    }
    private fun paw(c: Canvas, x: Float, y: Float, r: Float, grow: Float) {
        for ((dx, dy, w) in PADS) { val q = w * r + grow; c.drawOval(x + dx * r - q * 0.86f, y + dy * r - q * 1.08f, x + dx * r + q * 0.86f, y + dy * r + q * 1.08f, p) }
        c.drawRoundRect(x - r * 0.56f - grow, y + r * 0.02f - grow, x + r * 0.56f + grow, y + r * 0.86f + grow, r * 0.42f + grow, r * 0.42f + grow, p)
    }
    /** Dibujo de cuadritos: 1 orilla, 2 relleno. */
    private fun grid(c: Canvas, x: Float, y: Float, size: Float, g: Array<String>, ox: Float, oy: Float, shade: Int, edge: Int, main: Int) {
        val q = size / g.size; val e = q * 0.35f
        fill(shade); g.forEachIndexed { j, l -> l.forEachIndexed { i, v -> if (v != '0') c.drawRect(x + (i + ox) * q - e, y + (j + oy) * q - e, x + (i + 1 + ox) * q + e, y + (j + 1 + oy) * q + e, p) } }
        for (pass in '1'..'2') { fill(if (pass == '1') edge else main); g.forEachIndexed { j, l -> l.forEachIndexed { i, v -> if (v == pass) c.drawRect(x + (i + ox) * q - 0.4f, y + (j + oy) * q - 0.4f, x + (i + 1 + ox) * q + 0.4f, y + (j + 1 + oy) * q + 0.4f, p) } } }
    }
    private companion object {
        val PADS = arrayOf(Triple(-0.74f, -0.16f, 0.23f), Triple(-0.28f, -0.66f, 0.25f), Triple(0.28f, -0.66f, 0.25f), Triple(0.74f, -0.16f, 0.23f))
        val ARROW8 = arrayOf("110000000000", "121000000000", "122100000000", "122210000000", "122221000000", "122222100000", "122222210000", "122222221000", "122221111100", "122122100000", "121012210000", "110012210000", "000001210000", "000000100000")
    }
    private fun fill(c: Int) { p.style = Paint.Style.FILL; p.color = c }
    private fun stroke(c: Int, w: Float) { p.style = Paint.Style.STROKE; p.strokeWidth = w; p.color = c }
}
