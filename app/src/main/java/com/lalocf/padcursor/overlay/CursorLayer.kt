package com.lalocf.padcursor.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.ui.withAlpha

/** Repuesto de CursorSurface, por si algún equipo no la permite: una capa del tamaño de la pantalla. No recibe toques. */
class CursorLayer(ctx: Context) : View(ctx), CursorView {
    private val painter = CursorPainter()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    var cx = 0f; private set
    var cy = 0f; private set
    override var radius = 20f
    override var pressed_ = false
        set(v) { if (field != v) { field = v; if (v && Prefs.ripple) ripples.add(floatArrayOf(cx, cy, SystemClock.uptimeMillis().toFloat() - t0)); postInvalidateOnAnimation() } }
    private var press = 0f
    private var fade = 0f
    override var shown = false
        set(v) { if (field != v) { field = v; postInvalidateOnAnimation() } }
    private val t0 = SystemClock.uptimeMillis().toFloat()
    private val ripples = ArrayList<FloatArray>()
    private val N = 14
    private val tx = FloatArray(N); private val ty = FloatArray(N); private var filled = 0
    private var lastDraw = 0L

    init { visibility = GONE }

    override fun restyle() = postInvalidateOnAnimation()
    override fun close() {}
    override fun place(x: Float, y: Float) { cx = x; cy = y; postInvalidateOnAnimation() }
    override fun jumped() { filled = 0 }

    override fun postInvalidateOnAnimation() { if (visibility != VISIBLE && shown) visibility = VISIBLE; super.postInvalidateOnAnimation() }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = ((now - lastDraw).coerceIn(1, 40)) / 1000f; lastDraw = now
        fade = approach(fade, if (shown) 1f else 0f, dt * 7f)
        press = approach(press, if (pressed_) 1f else 0f, dt * 11f)
        var more = fade != (if (shown) 1f else 0f) || press != (if (pressed_) 1f else 0f)
        val color = Prefs.color; val op = Prefs.opacity * fade

        if (Prefs.trail && fade > 0f) {
            if (filled == 0) { tx.fill(cx); ty.fill(cy); filled = N }
            // Cada punto persigue al anterior: la estela se estira al mover y se recoge sola al parar.
            var px = cx; var py = cy; var moving = false
            for (i in 0 until N) {
                val k = 1f - Math.pow(0.0000001, (dt * 2.2f).toDouble()).toFloat()
                tx[i] += (px - tx[i]) * k; ty[i] += (py - ty[i]) * k
                if (Math.abs(px - tx[i]) + Math.abs(py - ty[i]) > 0.6f) moving = true
                px = tx[i]; py = ty[i]
            }
            if (moving) {
                more = true
                p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
                for (i in N - 1 downTo 1) {
                    val f = 1f - i / N.toFloat()
                    p.color = withAlpha(color, 0.34f * f * op); p.strokeWidth = radius * (0.25f + 0.85f * f)
                    c.drawLine(tx[i - 1], ty[i - 1], tx[i], ty[i], p)
                }
            }
        }
        val it = ripples.iterator()
        while (it.hasNext()) {
            val r = it.next(); val f = (now.toFloat() - t0 - r[2]) / 420f
            if (f >= 1f) { it.remove(); continue }
            more = true
            val e = 1f - (1f - f) * (1f - f)
            p.style = Paint.Style.STROKE; p.strokeWidth = radius * 0.22f * (1f - f) + 1f; p.color = withAlpha(color, (1f - f) * 0.8f)
            c.drawCircle(r[0], r[1], radius * (1f + e * 1.9f), p)
        }
        if (fade > 0f) painter.draw(c, cx, cy, radius, Prefs.style, color, op, press)
        if (more) super.postInvalidateOnAnimation() else if (!shown) post { if (!shown) visibility = GONE }
    }

    private fun approach(v: Float, to: Float, step: Float) = if (v < to) minOf(to, v + step) else maxOf(to, v - step)
}
