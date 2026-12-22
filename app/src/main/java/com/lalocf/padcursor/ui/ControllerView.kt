package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs

/** El control en vivo: lo que mueves en la mano se mueve aquí. En "Botones" también se puede tocar para configurar. */
class ControllerView(ctx: Context, private val pal: Pal) : View(ctx) {
    var onPick: ((PadButton) -> Unit)? = null
    var selected: PadButton? = null; set(v) { field = v; invalidate() }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Fonts.bold }
    private val heat = FloatArray(PadButton.values().size)
    private var lx = 0f; private var ly = 0f; private var rx = 0f; private var ry = 0f; private var on = 0f; private var lt = 0f; private var rt = 0f
    private val m = Matrix(); private val inv = Matrix(); private val pt = FloatArray(2)
    private val listener: () -> Unit = { postInvalidateOnAnimation() }

    // Dibujado en un lienzo de 400 x 272
    private val body = Path().apply {
        moveTo(118f, 52f)
        cubicTo(150f, 44f, 168f, 58f, 200f, 58f); cubicTo(232f, 58f, 250f, 44f, 282f, 52f)
        cubicTo(322f, 58f, 344f, 92f, 360f, 148f); cubicTo(374f, 198f, 380f, 246f, 350f, 256f)
        cubicTo(320f, 264f, 304f, 226f, 280f, 200f); cubicTo(266f, 186f, 250f, 184f, 200f, 184f)
        cubicTo(150f, 184f, 134f, 186f, 120f, 200f); cubicTo(96f, 226f, 80f, 264f, 50f, 256f)
        cubicTo(20f, 246f, 26f, 198f, 40f, 148f); cubicTo(56f, 92f, 78f, 58f, 118f, 52f); close()
    }
    private val spots = mapOf(
        PadButton.A to RectF(281f, 122f, 307f, 148f), PadButton.B to RectF(304f, 99f, 330f, 125f),
        PadButton.X to RectF(258f, 99f, 284f, 125f), PadButton.Y to RectF(281f, 76f, 307f, 102f),
        PadButton.LB to RectF(76f, 34f, 158f, 52f), PadButton.RB to RectF(242f, 34f, 324f, 52f),
        PadButton.LT to RectF(92f, 4f, 144f, 31f), PadButton.RT to RectF(256f, 4f, 308f, 31f),
        PadButton.L3 to RectF(82f, 88f, 130f, 136f), PadButton.R3 to RectF(224f, 134f, 272f, 182f),
        PadButton.SELECT to RectF(163f, 98f, 183f, 118f), PadButton.START to RectF(217f, 98f, 237f, 118f),
    )
    private val dpadC = floatArrayOf(152f, 158f)

    override fun onAttachedToWindow() { super.onAttachedToWindow(); Pad.listen(listener) }
    override fun onDetachedFromWindow() { Pad.unlisten(listener); super.onDetachedFromWindow() }

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws)
        val wanted = (w * 272f / 400f).toInt()
        val h = if (MeasureSpec.getMode(hs) == MeasureSpec.UNSPECIFIED) wanted else minOf(wanted, MeasureSpec.getSize(hs))
        setMeasuredDimension(w, h)
    }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val s = minOf(w / 400f, h / 272f)
        m.setScale(s, s); m.postTranslate((w - 400f * s) / 2f, (h - 272f * s) / 2f); m.invert(inv)
    }

    override fun onDraw(c: Canvas) {
        var more = false
        fun ease(v: Float, t: Float, k: Float = 0.38f): Float { if (Math.abs(t - v) < 0.004f) return t; more = true; return v + (t - v) * k }
        lx = ease(lx, Pad.lx); ly = ease(ly, Pad.ly); rx = ease(rx, Pad.rx); ry = ease(ry, Pad.ry)
        lt = ease(lt, Pad.lt); rt = ease(rt, Pad.rt); on = ease(on, if (Pad.connected) 1f else 0f, 0.12f)
        PadButton.values().forEach { heat[it.ordinal] = ease(heat[it.ordinal], if (it in Pad.pressed) 1f else 0f, 0.45f) }

        c.save(); c.concat(m)
        // Gatillos, por detrás de la carcasa
        for ((b, v) in listOf(PadButton.LT to lt, PadButton.RT to rt)) {
            val r = spots.getValue(b); val push = maxOf(v, heat[b.ordinal])
            fill(mix(mix(pal.part, pal.shell, if (pal.dark) 0.35f else 0.42f), pal.accent, push)); c.drawRoundRect(r.left, r.top + push * 6f, r.right, r.bottom + 14f, 13f, 13f, p)
            ring(b, r, 13f, c)
            label(c, b.glyph, r.centerX(), r.centerY() + 5f + push * 6f, 12f, mix(pal.ink, pal.onAccent, push))
        }
        for (b in listOf(PadButton.LB, PadButton.RB)) {
            val r = spots.getValue(b); val push = heat[b.ordinal]
            fill(mix(mix(pal.part, pal.shell, if (pal.dark) 0.6f else 0.66f), pal.accent, push)); c.drawRoundRect(r.left, r.top + push * 2f, r.right, r.bottom + 14f, 11f, 11f, p)
            ring(b, r, 9f, c)
            label(c, b.glyph, r.centerX(), r.centerY() + 4f + push * 2f, 11f, mix(pal.ink, pal.onAccent, push))
        }
        fill(pal.shell); c.drawPath(body, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = pal.shellEdge; c.drawPath(body, p)

        // Luz de estado: se enciende con el color de tu cursor al conectar el control
        fill(mix(pal.well, pal.accent, on)); c.drawRoundRect(186f, 74f, 214f, 80f, 3f, 3f, p)

        stick(c, spots.getValue(PadButton.L3), lx, ly, PadButton.L3); stick(c, spots.getValue(PadButton.R3), rx, ry, PadButton.R3)

        // Cruceta
        val x = dpadC[0]; val y = dpadC[1]
        fill(pal.well); c.drawCircle(x, y, 26f, p)
        fill(pal.part); c.drawRoundRect(x - 7f, y - 21f, x + 7f, y + 21f, 3.5f, 3.5f, p); c.drawRoundRect(x - 21f, y - 7f, x + 21f, y + 7f, 3.5f, 3.5f, p)
        fill(pal.accent)
        if (Pad.hatX < 0) c.drawRoundRect(x - 21f, y - 7f, x - 7f, y + 7f, 3.5f, 3.5f, p)
        if (Pad.hatX > 0) c.drawRoundRect(x + 7f, y - 7f, x + 21f, y + 7f, 3.5f, 3.5f, p)
        if (Pad.hatY < 0) c.drawRoundRect(x - 7f, y - 21f, x + 7f, y - 7f, 3.5f, 3.5f, p)
        if (Pad.hatY > 0) c.drawRoundRect(x - 7f, y + 7f, x + 7f, y + 21f, 3.5f, 3.5f, p)

        for (b in listOf(PadButton.A, PadButton.B, PadButton.X, PadButton.Y)) {
            val r = spots.getValue(b); val h = heat[b.ordinal]
            if (h > 0.01f) { fill(withAlpha(b.color, 0.35f * h)); c.drawCircle(r.centerX(), r.centerY(), 13f + 7f * h, p) }
            fill(b.color); c.drawCircle(r.centerX(), r.centerY(), 13f - 1.2f * h, p)
            ring(b, r, 13f, c)
            label(c, b.glyph, r.centerX(), r.centerY() + 5.4f, 15.5f, Pal.onColor(b.color))
        }
        for (b in listOf(PadButton.SELECT, PadButton.START)) {
            val r = spots.getValue(b); val h = heat[b.ordinal]; val cx = r.centerX(); val cy = r.centerY()
            fill(mix(mix(pal.shell, pal.ink, 0.14f), pal.accent, h)); c.drawCircle(cx, cy, 9.5f, p); ring(b, r, 10f, c)
            p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f; p.color = mix(pal.ink, pal.onAccent, h)
            if (b == PadButton.START) for (i in -1..1) c.drawLine(cx - 4f, cy + i * 3f, cx + 4f, cy + i * 3f, p)
            else { c.drawRect(cx - 4f, cy - 4f, cx + 1.5f, cy + 1.5f, p); c.drawRect(cx - 1.5f, cy - 1.5f, cx + 4f, cy + 4f, p) }
        }
        c.restore()
        if (more) postInvalidateOnAnimation()
    }

    private fun stick(c: Canvas, r: RectF, x: Float, y: Float, b: PadButton) {
        val cx = r.centerX(); val cy = r.centerY(); val h = heat[b.ordinal]
        fill(pal.well); c.drawCircle(cx, cy, 25f, p)
        val far = Math.hypot(x.toDouble(), y.toDouble()).toFloat().coerceAtMost(1f)
        val pointer = (b == PadButton.R3) != Prefs.swapSticks
        val ox = cx + x * 8f; val oy = cy + y * 8f
        fill(pal.part); c.drawCircle(ox, oy, 18f - h * 1.5f, p)
        // El joystick que mueve el cursor lleva su color
        p.style = Paint.Style.STROKE; p.strokeWidth = 2.6f
        p.color = if (pointer) mix(withAlpha(pal.accent, 0.75f), pal.accent, far) else mix(pal.shellEdge, pal.accent, far)
        c.drawCircle(ox, oy, 14f - h * 1.5f, p)
        if (h > 0.01f) { fill(withAlpha(pal.accent, h)); c.drawCircle(ox, oy, 10f, p) }
        ring(b, r, 25f, c)
    }
    private fun ring(b: PadButton, r: RectF, rad: Float, c: Canvas) {
        if (selected != b) return
        p.style = Paint.Style.STROKE; p.strokeWidth = 2.6f; p.color = pal.accent
        c.drawRoundRect(r.left - 4f, r.top - 4f, r.right + 4f, r.bottom + 4f, rad + 4f, rad + 4f, p)
    }
    private fun fill(c: Int) { p.style = Paint.Style.FILL; p.color = c }
    private fun label(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int) { tp.textSize = size; tp.color = color; c.drawText(s, x, y, tp) }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val pick = onPick ?: return false
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            pt[0] = e.x; pt[1] = e.y; inv.mapPoints(pt)
            spots.entries.minByOrNull { Math.hypot((it.value.centerX() - pt[0]).toDouble(), (it.value.centerY() - pt[1]).toDouble()) }
                ?.takeIf { val r = RectF(it.value); r.inset(-9f, -7f); r.contains(pt[0], pt[1]) }?.let { pick(it.key) }
        }
        return true
    }
}
