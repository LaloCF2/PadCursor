package com.lalocf.padcursor.overlay

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.lalocf.padcursor.core.Glyphs
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.PadKind
import com.lalocf.padcursor.ui.Fonts
import com.lalocf.padcursor.ui.Pal

/** Botones dibujados como los del mando conectado: letras de color, símbolos de PlayStation o letras de Nintendo. */
object GlyphPainter {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    /** Mitad del ancho que ocupará, para acomodarlo en una fila. */
    fun half(r: Float, b: PadButton, kind: PadKind = Pad.kind): Float {
        if (b.face) return r
        p.typeface = Fonts.bold; p.textSize = r * 1.02f
        return maxOf(p.measureText(kind.tag(b)) / 2 + r * 0.46f, r)
    }

    fun draw(c: Canvas, x: Float, y: Float, r: Float, b: PadButton, pal: Pal, kind: PadKind = Pad.kind) {
        p.style = Paint.Style.FILL; p.textAlign = Paint.Align.CENTER; p.typeface = Fonts.bold
        if (b.face) {
            val col = kind.color(b)
            if (kind.glyphs == Glyphs.PLAY) { p.color = 0xFF20284F.toInt(); c.drawCircle(x, y, r, p); symbol(c, x, y, r * 0.52f, b, col, r * 0.17f) }
            else { p.color = col; c.drawCircle(x, y, r, p); p.color = Pal.onColor(col); p.textSize = r * 1.26f; c.drawText(kind.label(b), x, y + r * 0.45f, p) }
        } else {
            val w = half(r, b, kind)
            p.color = pal.soft; c.drawRoundRect(x - w, y - r * 0.86f, x + w, y + r * 0.86f, r * 0.5f, r * 0.5f, p)
            p.color = pal.bg; p.textSize = r * 1.02f; c.drawText(kind.tag(b), x, y + r * 0.37f, p)
        }
    }

    /** Cruz, círculo, cuadrado y triángulo. */
    fun symbol(c: Canvas, x: Float, y: Float, s: Float, b: PadButton, color: Int, w: Float) {
        p.style = Paint.Style.STROKE; p.strokeWidth = w; p.color = color; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
        when (b) {
            PadButton.A -> { val k = s * 0.82f; c.drawLine(x - k, y - k, x + k, y + k, p); c.drawLine(x - k, y + k, x + k, y - k, p) }
            PadButton.B -> c.drawCircle(x, y, s, p)
            PadButton.X -> { val k = s * 0.84f; c.drawRect(x - k, y - k, x + k, y + k, p) }
            else -> { path.rewind(); path.moveTo(x, y - s * 1.06f); path.lineTo(x + s * 1.02f, y + s * 0.72f); path.lineTo(x - s * 1.02f, y + s * 0.72f); path.close(); c.drawPath(path, p) }
        }
        p.style = Paint.Style.FILL
    }
}
