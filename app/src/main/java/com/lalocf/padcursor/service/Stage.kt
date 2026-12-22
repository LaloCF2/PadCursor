package com.lalocf.padcursor.service

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.FrameLayout
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.core.ScreenKind
import com.lalocf.padcursor.core.Screens
import com.lalocf.padcursor.overlay.CursorLayer
import com.lalocf.padcursor.overlay.KeyboardView
import com.lalocf.padcursor.overlay.PillView
import com.lalocf.padcursor.overlay.WheelView

/** Todo lo que PadCursor dibuja encima de una pantalla. Si la pantalla cambia de tamaño o gira, se vuelve a medir solo. */
class Stage(service: PadService, val display: Display) {
    private val ctx: Context = service.createWindowContext(display, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null)
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val root = FrameLayout(ctx)
    val cursor = CursorLayer(ctx)
    val wheel = WheelView(ctx)
    private val pill = PillView(ctx)
    private var kb: KeyboardView? = null
    private var kbTop = false
    private var attached = false

    var w = 0; private set
    var h = 0; private set
    private val origin = IntArray(2)
    val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()
    val kind: ScreenKind = Screens.kind(ctx, display)
    /** Unidad de dibujo: 1 en una pantalla de 1080 de lado corto. */
    val unit get() = minOf(w, h).coerceAtLeast(1) / 1080f
    var x = 0f; private set
    var y = 0f; private set
    val screenX get() = x + origin[0]
    val screenY get() = y + origin[1]

    private val params = LayoutParams(
        LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            LayoutParams.FLAG_LAYOUT_NO_LIMITS or LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
        title = "PadCursor"
    }

    fun attach(): Boolean = try {
        val b = wm.maximumWindowMetrics.bounds
        w = b.width(); h = b.height(); x = w / 2f; y = h / 2f
        listOf<View>(cursor, wheel, pill).forEach { root.addView(it, FrameLayout.LayoutParams(-1, -1)) }
        root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        root.addOnLayoutChangeListener { _, l, t, r, bot, ol, ot, or, ob -> if (r - l != or - ol || bot - t != ob - ot) resized(r - l, bot - t) }
        wm.addView(root, params); attached = true
        applyStyle()
        Report.note("Pantalla ${display.displayId} lista: ${w}x$h, $kind")
        true
    } catch (e: Exception) {
        Report.note("No se pudo dibujar en la pantalla ${display.displayId}: $e"); false
    }

    fun detach() {
        hideKeyboard(false)
        if (attached) runCatching { wm.removeViewImmediate(root) }
        attached = false
    }

    private fun resized(nw: Int, nh: Int) {
        if (nw <= 0 || nh <= 0) return
        val fx = x / w.coerceAtLeast(1); val fy = y / h.coerceAtLeast(1)
        w = nw; h = nh
        root.getLocationOnScreen(origin)
        applyStyle(); cursor.jumped(); moveTo(fx * w, fy * h)
        kb?.let { v -> v.post { layoutKeyboard() } }
    }

    fun applyStyle() {
        cursor.radius = 27f * unit * Prefs.size(kind)
        wheel.unit = unit; pill.unit = unit
        cursor.postInvalidateOnAnimation()
        kb?.let { layoutKeyboard(); it.invalidate() }
    }

    fun moveTo(nx: Float, ny: Float) {
        x = nx.coerceIn(0f, w - 1f); y = ny.coerceIn(0f, h - 1f)
        cursor.place(x, y)
    }

    fun keepOn(on: Boolean) {
        val f = if (on) params.flags or LayoutParams.FLAG_KEEP_SCREEN_ON else params.flags and LayoutParams.FLAG_KEEP_SCREEN_ON.inv()
        if (f != params.flags && attached) { params.flags = f; runCatching { wm.updateViewLayout(root, params) } }
    }

    fun pill(msg: String, icon: Int) = pill.show(msg, icon)

    // --- Teclado ---
    private val kbParams = LayoutParams(
        10, 10, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL or LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            LayoutParams.FLAG_LAYOUT_NO_LIMITS or LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT,
    ).apply { fitInsetsTypes = 0; title = "PadCursor teclado"; layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }

    fun showKeyboard(l: KeyboardView.Listener): KeyboardView? {
        kb?.let { return it }
        kbTop = false
        val v = KeyboardView(ctx).apply { listener = l }
        measureKeyboard()
        return try {
            wm.addView(v, kbParams); kb = v
            // El cursor debe quedar por encima del teclado.
            wm.removeViewImmediate(root); wm.addView(root, params)
            v.alpha = 0f; v.translationY = 60f * unit
            v.animate().alpha(1f).translationY(0f).setDuration(190).start()
            v
        } catch (e: Exception) { Report.note("Teclado: $e"); null }
    }

    fun hideKeyboard(animate: Boolean = true) {
        val v = kb ?: return
        kb = null
        val gone = Runnable { runCatching { wm.removeViewImmediate(v) } }
        if (animate) v.animate().alpha(0f).translationY(50f * unit).setDuration(130).withEndAction(gone).start() else gone.run()
    }

    private fun measureKeyboard() {
        val (kw, kh) = KeyboardView.measure(w, h, Prefs.kbSize(kind))
        kbParams.width = kw; kbParams.height = kh
        kbParams.gravity = (if (kbTop) Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL
        // Deja libre la barra de navegación, la barra de tareas o la de estado.
        val bars = wm.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
        kbParams.y = (if (kbTop) bars.top else bars.bottom) + (12 * unit).toInt()
    }
    private fun layoutKeyboard() { kb?.let { measureKeyboard(); runCatching { wm.updateViewLayout(it, kbParams) } } }
    /** Clic del cursor sobre nuestro propio teclado: se le pasa directo, sin tocar la pantalla. */
    fun keyboardTouch(action: Int): Boolean {
        val v = kb ?: return false
        val at = IntArray(2); v.getLocationOnScreen(at)
        val lx = screenX - at[0]; val ly = screenY - at[1]
        if (action == android.view.MotionEvent.ACTION_DOWN && (lx < 0 || ly < 0 || lx > v.width || ly > v.height)) return false
        val t = android.os.SystemClock.uptimeMillis()
        val e = android.view.MotionEvent.obtain(t, t, action, lx, ly, 0); v.dispatchTouchEvent(e); e.recycle()
        return true
    }
    fun flipKeyboard() { if (kb != null) { kbTop = !kbTop; layoutKeyboard() } }

    /** Si el teclado taparía el campo donde se escribe, se pasa arriba. */
    fun avoid(field: Rect?) {
        if (field == null || kb == null) return
        val top = h - kbParams.y - kbParams.height
        val roomAbove = kbParams.y + kbParams.height < field.top
        val center = field.centerY() - origin[1]
        if (center > top && roomAbove) { kbTop = true; layoutKeyboard() }
    }
}
