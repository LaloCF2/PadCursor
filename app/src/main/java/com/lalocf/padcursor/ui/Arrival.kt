package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadViewStyle
import com.lalocf.padcursor.core.Prefs

/**
 * La llegada del control: entra girando, prende su luz, suelta unas ondas y enseña su nombre y su batería. Se dibuja encima de
 * lo que sea y se va sola.
 */
@SuppressLint("ViewConstructor")
class Arrival(ctx: Context, private val u: Float, private val name: String, private val stays: Boolean = false, private val done: () -> Unit = {}) : FrameLayout(ctx) {
    private val pal = Pal(true, Prefs.color, Prefs.backdrop); private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val t0 = SystemClock.uptimeMillis(); private val pad = PadPicture(ctx, pal, PadViewStyle.FULL); private var out = 0L; private var closed = false
    private val lamp get() = if (Pad.lightNow != 0) Pad.lightNow else pal.accent
    init {
        setWillNotDraw(false); Fonts.load(ctx); addView(pad, LayoutParams((400 * u).toInt(), (272 * u).toInt()).apply { leftMargin = (60 * u).toInt(); topMargin = (114 * u).toInt() })
        pad.solid?.apply { yaw = -200f; pitch = 34f; zoom = 1.25f; post { aim(0f, 8f) } }; pad.scaleX = 0.25f; pad.scaleY = 0.25f; pad.alpha = 0f
        pad.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(620).setInterpolator(OvershootInterpolator(1.3f)).start()
        contentDescription = "$name conectado"; if (!stays) postDelayed({ leave() }, 3400)
    }
    fun leave() { if (out != 0L) return; out = SystemClock.uptimeMillis(); pad.animate().scaleX(0.7f).scaleY(0.7f).alpha(0f).translationY(-40f * u).setDuration(260).start(); invalidate(); postDelayed({ if (!closed) { closed = true; done() } }, 320) }
    override fun onMeasure(w: Int, h: Int) { super.onMeasure(MeasureSpec.makeMeasureSpec((WIDE * u).toInt(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec((HIGH * u).toInt(), MeasureSpec.EXACTLY)) }
    private fun ease(t: Float) = 1f - (1f - t.coerceIn(0f, 1f)).let { it * it * it }
    override fun onDraw(c: Canvas) {
        val t = (SystemClock.uptimeMillis() - t0) / 1000f; val w = width.toFloat(); val cx = w / 2; val cy = 250f * u; val gone = if (out == 0L) 1f else 1f - ((SystemClock.uptimeMillis() - out) / 260f).coerceIn(0f, 1f); val l = lamp
        // Resplandor de la luz del control y ondas que salen al llegar.
        val g = ease((t - 0.25f) / 0.6f) * gone * (0.85f + 0.15f * Math.sin(t * 3.0).toFloat()); p.style = Paint.Style.FILL
        if (g > 0.01f) { p.shader = RadialGradient(cx, cy, 250f * u, intArrayOf(withAlpha(l, 0.55f * g), withAlpha(l, 0.16f * g), 0), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP); c.drawCircle(cx, cy, 250f * u, p); p.shader = null }
        p.style = Paint.Style.STROKE; for (i in 0..2) { val k = (t - 0.28f - i * 0.17f) / 0.95f; if (k in 0f..1f) { p.strokeWidth = (16f * (1 - k) + 2f) * u; p.color = withAlpha(l, 0.7f * (1 - k) * gone); c.drawCircle(cx, cy, (60f + 200f * ease(k)) * u, p) } }
        // Cápsula con el nombre y la batería: se abre desde el centro.
        val k = ease((t - 0.45f) / 0.42f) * (if (out == 0L) 1f else gone); if (k > 0.01f) {
            p.style = Paint.Style.FILL; p.typeface = Fonts.bold; p.textSize = 30f * u; val b = Pad.batteryText; val bt = b?.takeIf { Pad.battery >= 0 }; val nw = p.measureText(name); val bw = if (bt != null) 96f * u + p.measureText(bt) else 0f; val full = (nw + bw + 76f * u).coerceAtMost(w); val hw = (full * k).coerceAtLeast(64f * u) / 2; val y = 396f * u
            p.color = pal.bg; c.drawRoundRect(cx - hw, y, cx + hw, y + 68f * u, 34f * u, 34f * u, p); val s = ((k - 0.5f) * 2f).coerceIn(0f, 1f)
            if (s > 0f) { var x = cx - full / 2 + 38f * u; val base = y + 45f * u; p.color = withAlpha(pal.ink, s); c.drawText(name, x, base, p); x += nw
                if (bt != null) { x += 30f * u; val n = ease((t - 0.9f) / 0.8f) * Pad.battery; val low = Pad.battery <= 0.15f && !Pad.charging; val col = if (low) 0xFFFF5D6C.toInt() else if (Pad.charging) pal.good else pal.accent; p.color = withAlpha(pal.raised, s); c.drawRoundRect(x, y + 22f * u, x + 50f * u, y + 46f * u, 9f * u, 9f * u, p); c.drawRoundRect(x + 52f * u, y + 29f * u, x + 56f * u, y + 39f * u, 2f * u, 2f * u, p); p.color = withAlpha(col, s); if (n > 0.02f) c.drawRoundRect(x + 3f * u, y + 25f * u, x + 3f * u + 44f * u * n.coerceAtLeast(0.1f), y + 43f * u, 6f * u, 6f * u, p); p.color = withAlpha(pal.ink, s); c.drawText(bt, x + 66f * u, base, p) } }
        }
        if (isShown && !closed) postInvalidateOnAnimation()
    }
    companion object { const val WIDE = 520f; const val HIGH = 500f }
}
