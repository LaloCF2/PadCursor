package com.lalocf.padcursor.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.LifeBar
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Tint
import com.lalocf.padcursor.motor.Motor
import com.lalocf.padcursor.ui.Fonts
import com.lalocf.padcursor.ui.Kit
import com.lalocf.padcursor.ui.Pal
import com.lalocf.padcursor.ui.withAlpha
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot

/** Marcar la vida encima del juego: un cuadro que se mueve y se estira con el dedo o con el control, y se ve en grande lo que se está contando. */
@SuppressLint("ViewConstructor")
class LifeEditor(ctx: Context, old: LifeBar?, private val wide: Boolean, private val onDone: (LifeBar?) -> Unit) : FrameLayout(ctx) {
    private val pal = Pal(true, Prefs.color); private val k: Kit; private val box = RectF(old?.l ?: 0.1f, old?.t ?: 0.08f, old?.r ?: 0.4f, old?.b ?: 0.12f); private val board = Board(ctx); private val low = FrameLayout(ctx); private val say: android.widget.TextView; private val zoom = Zoom(ctx); private val ops = Executors.newSingleThreadExecutor(); private val h = Handler(Looper.getMainLooper())
    private var shot: IntArray? = null; private var colors: List<Int> = emptyList(); private var ci = 0; private var open = true; private var touched = old != null
    init {
        Fonts.load(ctx); k = Kit(ctx, pal); addView(board, LayoutParams(-1, -1)); say = k.text("Lleva el cuadro a tu vida, con la vida llena.", 16)
        val body = k.col().apply { background = k.shape(withAlpha(pal.bg, 0.95f), 28); setPadding(k.dp(16), k.dp(14), k.dp(16), k.dp(14)); isClickable = true; addView(zoom, LinearLayout.LayoutParams(-1, k.dp(64))); addView(say, k.lp(top = 10)); addView(k.note("${Pad.kind.name(PadButton.L3)} lo mueve y ${Pad.kind.name(PadButton.R3)} lo estira. Que quede justo, sin nada más del mismo color."), k.lp(top = 4))
            addView(LinearLayout(ctx).apply { addView(k.button("Guardar", R.drawable.ic_check, Kit.Btn.MAIN) { save() }); addView(k.button("Otro color", R.drawable.ic_palette) { if (colors.size > 1) { ci = (ci + 1) % colors.size; show() } }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = k.dp(8) }); addView(k.button("Cancelar") { end(null) }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = k.dp(8) }) }, k.lp(top = 12)) }
        low.addView(body, LayoutParams(if (wide) k.dp(480) else -1, -2, Gravity.CENTER_HORIZONTAL).apply { val m = k.dp(12); setMargins(m, m, m, m) }); addView(low, LayoutParams(-1, -2, Gravity.BOTTOM)); side(); loop()
    }
    private fun side() { (low.layoutParams as LayoutParams).gravity = if (box.centerY() > 0.52f) Gravity.TOP else Gravity.BOTTOM; low.requestLayout() }
    private fun loop() { if (!open) return; val z = floatArrayOf(box.left, box.top, box.right, box.bottom); ops.execute { val r = Motor.peek(z); h.post { if (!open) return@post; if (r != null) { shot = r; val c = Tint.guess(r.copyOfRange(2, r.size)); if (c != colors) { colors = c; if (ci >= c.size) ci = 0 }; show() }; h.postDelayed({ loop() }, 260) } } }
    private fun show() { val s = shot; val c = colors.getOrNull(ci); zoom.set(s, c); say.text = if (s == null) "Lleva el cuadro a tu vida, con la vida llena." else if (c == null) "Aquí no veo un color que pueda ser la vida." else "Lo que brilla es lo que cuento como vida: ${(Tint.share(s.copyOfRange(2, s.size), Tint(c)) * 100).toInt()}% del cuadro." }
    private fun save() { val s = shot; val c = colors.getOrNull(ci); val f = if (s != null && c != null) Tint.share(s.copyOfRange(2, s.size), Tint(c)) else 0f; if (!touched || f < 0.02f) { say.text = "Primero pon el cuadro sobre tu vida, con la vida llena."; return }; end(LifeBar(box.left, box.top, box.right, box.bottom, c!!, f, wide)) }
    private fun end(b: LifeBar?) { if (!open) return; open = false; h.removeCallbacksAndMessages(null); ops.shutdown(); onDone(b) }
    fun key(b: PadButton, down: Boolean) { if (!down) return; when (b) { PadButton.A -> save(); PadButton.B -> end(null); PadButton.X, PadButton.Y -> if (colors.size > 1) { ci = (ci + 1) % colors.size; show() }; else -> {} } }
    private var moving = false; private var at = 0L
    private val mover = object : Runnable { override fun run() {
        val lx = Pad.lx; val ly = Pad.ly; val rx = Pad.rx; val ry = Pad.ry; val dz = Prefs.deadzone; if (!open || hypot(lx, ly) <= dz && hypot(rx, ry) <= dz) { moving = false; side(); return }
        val t = SystemClock.uptimeMillis(); val dt = ((t - at) / 1000f).coerceIn(0.001f, 0.05f); at = t; fun c(v: Float) = if (abs(v) < dz) 0f else v * abs(v)
        val a = width / height.toFloat(); shift(c(lx) * 0.5f * dt / a.coerceAtLeast(1f), c(ly) * 0.5f * dt * a.coerceAtMost(1f)); grow(c(rx) * 0.35f * dt, c(ry) * 0.2f * dt); board.invalidate(); postOnAnimation(this) } }
    fun motion() { if (!moving) { moving = true; at = SystemClock.uptimeMillis(); postOnAnimation(mover) } }
    private fun shift(x: Float, y: Float) { touched = true; box.offset(x.coerceIn(-box.left, 1f - box.right), y.coerceIn(-box.top, 1f - box.bottom)) }
    private fun grow(x: Float, y: Float) { touched = true; box.right = (box.right + x).coerceIn(box.left + 0.01f, 1f); box.bottom = (box.bottom + y).coerceIn(box.top + 0.006f, 1f) }

    /** El pedazo en grande, con lo que no cuenta apagado. */
    private class Zoom(c: Context) : View(c) {
        private var b: android.graphics.Bitmap? = null; private val p = Paint(); private val r = RectF()
        fun set(s: IntArray?, c: Int?) { b = s?.let { val t = c?.let { Tint(it) }; val px = IntArray(it.size - 2) { i -> val q = it[i + 2]; if (t == null || t.like(q)) q or (0xFF shl 24) else (0xFF shl 24) or (((q shr 16 and 255) / 5) shl 16) or (((q shr 8 and 255) / 5) shl 8) or ((q and 255) / 5) }; android.graphics.Bitmap.createBitmap(px, it[0], it[1], android.graphics.Bitmap.Config.ARGB_8888) }; invalidate() }
        override fun onDraw(c: Canvas) { val m = b ?: return; val s = minOf(width / m.width.toFloat(), height / m.height.toFloat()); val w = m.width * s; val h = m.height * s; r.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2); c.drawBitmap(m, null, r, p) }
    }
    private inner class Board(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG); private var how = 0; private var px = 0f; private var py = 0f; private val d = resources.displayMetrics.density
        override fun onDraw(c: Canvas) {
            val l = box.left * width; val t = box.top * height; val r = box.right * width; val b = box.bottom * height; p.style = Paint.Style.FILL; p.color = withAlpha(0xFF070A1C.toInt(), 0.42f); c.drawRect(0f, 0f, width.toFloat(), t, p); c.drawRect(0f, b, width.toFloat(), height.toFloat(), p); c.drawRect(0f, t, l, b, p); c.drawRect(r, t, width.toFloat(), b, p)
            val o = 3 * d; p.style = Paint.Style.STROKE; p.strokeWidth = 2.5f * d; p.color = pal.accent; c.drawRect(l - o, t - o, r + o, b + o, p); p.style = Paint.Style.FILL; for (x in listOf(l - o, r + o)) for (y in listOf(t - o, b + o)) { p.color = pal.accent; c.drawCircle(x, y, 9 * d, p); p.color = -1; c.drawCircle(x, y, 4 * d, p) }
        }
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            val x = e.x / width; val y = e.y / height
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { val far = 30 * d; fun near(a: Float, b: Float) = hypot(a * width - e.x, b * height - e.y)
                val q = listOf(near(box.left, box.top), near(box.right, box.top), near(box.left, box.bottom), near(box.right, box.bottom)); val i = q.indices.minBy { q[it] }; how = if (q[i] < far) 1 + i else if (x in box.left..box.right && y in box.top..box.bottom || e.y > box.top * height - far && e.y < box.bottom * height + far && x in box.left..box.right) 9 else 10; px = x; py = y; if (how == 10) { val w = box.width() / 2; val hh = box.height() / 2; shift((x - w).coerceIn(0f, 1f - w * 2) - box.left, (y - hh).coerceIn(0f, 1f - hh * 2) - box.top); how = 9 } }
                MotionEvent.ACTION_MOVE -> { val dx = x - px; val dy = y - py; px = x; py = y; touched = true; if (how == 9) shift(dx, dy) else { if (how == 1 || how == 3) box.left = (box.left + dx).coerceIn(0f, box.right - 0.01f) else box.right = (box.right + dx).coerceIn(box.left + 0.01f, 1f); if (how < 3) box.top = (box.top + dy).coerceIn(0f, box.bottom - 0.006f) else box.bottom = (box.bottom + dy).coerceIn(box.top + 0.006f, 1f) } }
                MotionEvent.ACTION_UP -> { side(); performClick() }
            }; invalidate(); return true
        }
        override fun performClick(): Boolean { super.performClick(); return true }
    }
}
