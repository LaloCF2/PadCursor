package com.lalocf.padcursor.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.os.SystemClock
import android.view.Choreographer
import android.view.SurfaceControl
import android.view.View
import android.view.WindowManager
import com.lalocf.padcursor.core.CursorStyle
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.ui.withAlpha

/** Lo que el resto de la app necesita de un cursor, sin importar cómo se dibuje. */
interface CursorView {
    var radius: Float
    var pressed_: Boolean
    var shown: Boolean
    fun place(x: Float, y: Float)
    fun jumped()
    fun restyle()
    fun raise() {}
    fun close()
}

/**
 * El cursor como una imagen pequeña que la pantalla mueve de lugar. Se dibuja una sola vez; después cada
 * movimiento solo cambia su posición, así que el procesador gráfico casi no trabaja y el equipo no se calienta.
 *
 * Las capas cuelgan de una ventana transparente que solo existe mientras el cursor se ve. Si la app se cerrara de
 * golpe, Android quita la ventana y con ella el cursor; así nunca queda uno pegado en la pantalla.
 */
class CursorSurface(ctx: Context, private val wm: WindowManager, private val params: WindowManager.LayoutParams, private val calm: () -> Boolean) : CursorView, Choreographer.FrameCallback {
    private val host = object : View(ctx) {
        override fun onAttachedToWindow() { super.onAttachedToWindow(); viewTreeObserver.addOnPreDrawListener { hang(); true } }
    }
    private val painter = CursorPainter()
    private val tx = SurfaceControl.Transaction()
    private val base = SurfaceControl.Builder().setName("PadCursor").build()
    private val main = layer("cursor"); private val ring = layer("onda"); private val tail = List(TAIL) { layer("estela") }
    private var half = 40; private var ringHalf = 40; private var dotHalf = 20
    private var cx = 0f; private var cy = 0f
    private var fade = 0f; private var press = 0f; private var rippleAt = 0L; private var rx = 0f; private var ry = 0f
    private val hx = FloatArray(TAIL * GAP); private val hy = FloatArray(TAIL * GAP); private var fresh = true
    private var running = false; private var last = 0L
    private var look = ""

    override var radius = 20f; set(v) { if (field != v) { field = v; restyle() } }
    override var pressed_ = false; set(v) { if (field != v) { field = v; if (v && Prefs.ripple && !calm()) { rippleAt = SystemClock.uptimeMillis(); rx = cx; ry = cy }; animate() } }
    override var shown = false; set(v) { if (field != v) { field = v; if (v) host.visibility = View.VISIBLE; animate() } }

    init {
        host.visibility = View.GONE; wm.addView(host, params)
        // Android crea estas capas escondidas: hay que mostrarlas una por una.
        (tail + ring + main + base).forEach { tx.setVisibility(it, true) }
        tx.setLayer(base, 1)
        tail.forEachIndexed { i, s -> tx.setLayer(s, TAIL - i).setAlpha(s, 0f) }
        tx.setLayer(ring, TAIL + 1).setAlpha(ring, 0f).setLayer(main, TAIL + 2).setAlpha(main, 0f)
        restyle(); tx.apply()
    }
    /** Cuelga las capas de la ventana en cuanto tiene superficie; repetirlo no hace daño. */
    private fun hang() { host.rootSurfaceControl?.buildReparentTransaction(base)?.apply() }
    /** Vuelve a quedar encima de todo, por ejemplo al abrir el teclado. */
    override fun raise() { runCatching { wm.removeViewImmediate(host); wm.addView(host, params) } }
    private fun layer(n: String) = SurfaceControl.Builder().setName("PadCursor $n").setParent(base).build()

    private fun image(half: Int, draw: (Canvas, Float) -> Unit): Bitmap { val b = Bitmap.createBitmap(half * 2, half * 2, Bitmap.Config.ARGB_8888); draw(Canvas(b), half.toFloat()); return b }
    private fun put(s: SurfaceControl, b: Bitmap) { val buf = runCatching { overlay(b) }.getOrNull() ?: b.copy(Bitmap.Config.HARDWARE, false)?.hardwareBuffer ?: return; tx.setBuffer(s, buf); buf.close(); b.recycle() }
    /** Copia la imagen a una memoria que el procesador de pantalla puede usar directo, sin pasar por el gráfico. */
    private fun overlay(b: Bitmap): HardwareBuffer? {
        val r = ImageReader.newInstance(b.width, b.height, PixelFormat.RGBA_8888, 1, HardwareBuffer.USAGE_COMPOSER_OVERLAY or HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE)
        try {
            val c = r.surface.lockCanvas(null); c.drawColor(0, PorterDuff.Mode.CLEAR); c.drawBitmap(b, 0f, 0f, null); r.surface.unlockCanvasAndPost(c)
            return r.acquireNextImage()?.use { it.hardwareBuffer }
        } finally { r.close() }
    }

    override fun restyle() {
        val key = "${Prefs.style}${Prefs.color}$radius"
        if (key == look) { place(cx, cy); return }
        look = key
        half = Math.ceil((radius * if (Prefs.style == CursorStyle.ARROW) 2.7 else 1.65)).toInt() + 2
        put(main, image(half) { c, m -> painter.draw(c, m, m, radius, Prefs.style, Prefs.color, 1f, 0f) })
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        ringHalf = Math.ceil(radius * 1.2).toInt() + 2
        put(ring, image(ringHalf) { c, m -> p.style = Paint.Style.STROKE; p.strokeWidth = radius * 0.13f; p.color = Prefs.color; c.drawCircle(m, m, radius, p) })
        dotHalf = Math.ceil(radius * 0.62).toInt() + 1
        tail.forEach { s -> put(s, image(dotHalf) { c, m -> p.style = Paint.Style.FILL; p.color = withAlpha(Prefs.color, 0.9f); c.drawCircle(m, m, radius * 0.6f, p) }) }
        place(cx, cy)
    }

    override fun place(x: Float, y: Float) { cx = x; cy = y; if (Prefs.trail && shown && !calm()) animate(); locate(); tx.apply() }
    private fun locate() { val k = 1f - press * 0.2f; tx.setScale(main, k, k).setPosition(main, cx - half * k, cy - half * k) }
    override fun jumped() { fresh = true }

    private fun animate() { if (!running) { running = true; last = 0L; Choreographer.getInstance().postFrameCallback(this) } }
    override fun doFrame(ns: Long) {
        if (!running) return
        val dt = if (last == 0L) 0.008f else ((ns - last) / 1e9f).coerceIn(0.001f, 0.04f); last = ns
        fade = approach(fade, if (shown) 1f else 0f, dt * 8f); press = approach(press, if (pressed_) 1f else 0f, dt * 12f)
        var more = fade != (if (shown) 1f else 0f) || press != (if (pressed_) 1f else 0f)
        locate(); tx.setAlpha(main, fade * Prefs.opacity)

        val f = (SystemClock.uptimeMillis() - rippleAt) / 380f
        if (rippleAt != 0L) { if (f < 1f) { more = true; val k = 0.8f + (1f - (1f - f) * (1f - f)) * 1.7f; tx.setScale(ring, k, k).setPosition(ring, rx - ringHalf * k, ry - ringHalf * k).setAlpha(ring, (1f - f) * 0.8f) } else { rippleAt = 0L; tx.setAlpha(ring, 0f) } }

        // La estela son copias pequeñas que siguen al cursor con retraso y se juntan al parar.
        if (fresh) { hx.fill(cx); hy.fill(cy); fresh = false }
        val trail = Prefs.trail && !calm() && fade > 0f
        var px = cx; var py = cy; var spread = false
        val pull = 1f - Math.exp((-dt * 75f).toDouble()).toFloat()
        for (i in hx.indices) { hx[i] += (px - hx[i]) * pull; hy[i] += (py - hy[i]) * pull; if (Math.abs(px - hx[i]) + Math.abs(py - hy[i]) > 0.5f) spread = true; px = hx[i]; py = hy[i] }
        tail.forEachIndexed { i, s ->
            val n = i * GAP + GAP - 1; val k = 1f - i * 0.13f
            tx.setScale(s, k, k).setPosition(s, hx[n] - dotHalf * k, hy[n] - dotHalf * k).setAlpha(s, if (trail && spread) 0.26f * (1f - i / (TAIL + 1f)) * fade * Prefs.opacity else 0f)
        }
        if (trail && spread) more = true
        tx.apply()
        if (more) Choreographer.getInstance().postFrameCallback(this) else { running = false; if (fade == 0f && !shown) host.visibility = View.GONE }
    }
    private fun approach(v: Float, to: Float, step: Float) = if (v < to) minOf(to, v + step) else maxOf(to, v - step)

    override fun close() {
        running = false; Choreographer.getInstance().removeFrameCallback(this)
        runCatching { wm.removeViewImmediate(host) }
        runCatching { tx.reparent(base, null).apply(); (tail + main + ring + base).forEach { it.release() } }
    }
    private companion object { const val TAIL = 6; const val GAP = 2 }
}
