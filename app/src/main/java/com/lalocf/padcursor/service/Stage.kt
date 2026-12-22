package com.lalocf.padcursor.service

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.FrameLayout
import com.lalocf.padcursor.core.KbPlace
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.core.ScreenKind
import com.lalocf.padcursor.core.Screens
import com.lalocf.padcursor.overlay.CursorLayer
import com.lalocf.padcursor.overlay.KeyboardView
import com.lalocf.padcursor.overlay.PillView
import com.lalocf.padcursor.overlay.SwitcherView
import com.lalocf.padcursor.overlay.WheelView

/** Todo lo que PadCursor dibuja encima de una pantalla. Si la pantalla cambia de tamaño o gira, se vuelve a medir solo. */
class Stage(service: PadService, val display: Display) {
    private val ctx: Context = service.createWindowContext(display, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null)
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val root = FrameLayout(ctx)
    val cursor = CursorLayer(ctx)
    val wheel = WheelView(ctx)
    val switcher = SwitcherView(ctx)
    private val pill = PillView(ctx)
    private var kb: KeyboardView? = null
    private var attached = false

    var w = 0; private set
    var h = 0; private set
    private val origin = IntArray(2)
    val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()
    var kind: ScreenKind = Screens.kind(ctx, display); private set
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
        listOf<View>(wheel, switcher, cursor, pill).forEach { root.addView(it, FrameLayout.LayoutParams(-1, -1)) }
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
        w = nw; h = nh; kind = Screens.kind(ctx, display)
        root.getLocationOnScreen(origin)
        applyStyle(); cursor.jumped(); moveTo(fx * w, fy * h)
        kb?.let { v -> v.post { layoutKeyboard() } }
    }

    fun applyStyle() {
        cursor.radius = 27f * unit * Prefs.size(kind)
        wheel.unit = unit; pill.unit = unit
        // En pantallas grandes todo se ve de más lejos o más cerca según el tamaño real: la rueda ocupa menos.
        wheel.radius = unit * (if (kind == ScreenKind.PHONE) 285f else 215f) * Prefs.wheelSize
        switcher.unit = unit * if (kind == ScreenKind.PHONE) 1f else 0.72f
        cursor.postInvalidateOnAnimation()
        kb?.let { it.glass = if (gameGlass) Prefs.kbGameOpacity else Prefs.kbOpacity; it.restyle(); layoutKeyboard() }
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

    // --- Rueda y cambiador de apps ---
    fun openWheel() = wheel.show(x, y, w.toFloat(), h.toFloat())

    // --- Teclado ---
    private val kbParams = LayoutParams(
        10, 10, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL or LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            LayoutParams.FLAG_LAYOUT_NO_LIMITS or LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT,
    ).apply { fitInsetsTypes = 0; title = "PadCursor teclado"; gravity = Gravity.TOP or Gravity.START; layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }
    /** Donde se escribe, en coordenadas de pantalla. */
    private var field: Rect? = null
    private var slide: ValueAnimator? = null
    /** Lugar elegido con R3 mientras el teclado está abierto; no se guarda. */
    private var forced: KbPlace? = null

    fun showKeyboard(l: KeyboardView.Listener, inGame: Boolean): KeyboardView? {
        kb?.let { return it }
        field = null; forced = null
        val v = KeyboardView(ctx).apply { listener = l; glass = if (inGame) Prefs.kbGameOpacity else Prefs.kbOpacity }
        gameGlass = inGame
        place(false)
        return try {
            wm.addView(v, kbParams); kb = v
            // El cursor debe quedar por encima del teclado.
            wm.removeViewImmediate(root); wm.addView(root, params)
            v.alpha = 0f; v.translationY = 60f * unit
            v.animate().alpha(1f).translationY(0f).setDuration(190).start()
            v
        } catch (e: Exception) { Report.note("Teclado: $e"); null }
    }
    private var gameGlass = false

    fun hideKeyboard(animate: Boolean = true) {
        val v = kb ?: return
        kb = null; slide?.cancel()
        val gone = Runnable { runCatching { wm.removeViewImmediate(v) } }
        if (animate) v.animate().alpha(0f).translationY(50f * unit).setDuration(130).withEndAction(gone).start() else gone.run()
    }

    /** Calcula tamaño y lugar. En automático nunca tapa el renglón donde se escribe. */
    private fun place(animate: Boolean) {
        val (kw, kh) = KeyboardView.measure(w, h, Prefs.kbSize(kind))
        // Deja libre la barra de navegación, la barra de tareas o la de estado.
        val bars = wm.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
        val m = 12f * unit
        val top = bars.top + m; val low = (h - bars.bottom - m - kh).coerceAtLeast(0f); val mid = (w - kw) / 2f
        var tx = mid; var ty = low
        when (forced ?: Prefs.kbPlace) {
            KbPlace.BOTTOM -> {}
            KbPlace.TOP -> ty = top
            KbPlace.FREE -> { tx = Prefs.kbX(kind) * (w - kw); ty = Prefs.kbY(kind) * (h - kh) }
            KbPlace.AUTO -> field?.let { f ->
                val l = f.left - origin[0]; val r = f.right - origin[0]; val t = f.top - origin[1]; val b = f.bottom - origin[1]; val gap = 22f * unit
                when {
                    b + gap <= low -> {}
                    t - gap - kh >= top -> ty = t - gap - kh
                    l - gap - kw >= 0 -> { tx = l - gap - kw; ty = low }
                    r + gap + kw <= w -> { tx = r + gap; ty = low }
                    // No cabe completo en ningún lado: se va a donde tape menos.
                    (t - top) > (low + kh - b) -> ty = top
                }
            }
        }
        val resized = kbParams.width != kw || kbParams.height != kh
        kbParams.width = kw; kbParams.height = kh
        slide?.cancel()
        val sx = kbParams.x; val sy = kbParams.y; val ex = Math.round(tx); val ey = Math.round(ty)
        if (!animate || kb == null || (sx == ex && sy == ey)) { kbParams.x = ex; kbParams.y = ey; update() }
        else {
            if (resized) update()
            slide = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 180; interpolator = android.view.animation.DecelerateInterpolator()
                addUpdateListener { val f = it.animatedValue as Float; kbParams.x = (sx + (ex - sx) * f).toInt(); kbParams.y = (sy + (ey - sy) * f).toInt(); update() }; start()
            }
        }
    }
    private fun update() { kb?.let { runCatching { wm.updateViewLayout(it, kbParams) } } }
    private fun layoutKeyboard() { if (kb != null) place(false) }

    /** Clic del cursor sobre nuestro propio teclado: se le pasa directo, sin tocar la pantalla. */
    fun keyboardTouch(action: Int): Boolean {
        val v = kb ?: return false
        val at = IntArray(2); v.getLocationOnScreen(at)
        val lx = screenX - at[0]; val ly = screenY - at[1]
        if (action == android.view.MotionEvent.ACTION_DOWN && (lx < 0 || ly < 0 || lx > v.width || ly > v.height)) return false
        val t = android.os.SystemClock.uptimeMillis()
        // Se arma en coordenadas de pantalla para que arrastrar el asa funcione igual que con el dedo.
        val e = android.view.MotionEvent.obtain(t, t, action, screenX, screenY, 0); e.offsetLocation(-at[0].toFloat(), -at[1].toFloat()); v.dispatchTouchEvent(e); e.recycle()
        return true
    }

    /** Mueve el teclado a mano (joystick, dedo o cursor). */
    fun nudgeKeyboard(dx: Float, dy: Float) {
        if (kb == null) return
        slide?.cancel(); fx += dx; fy += dy
        val ix = fx.toInt(); val iy = fy.toInt(); if (ix == 0 && iy == 0) return
        fx -= ix; fy -= iy
        kbParams.x = (kbParams.x + ix).coerceIn(0, (w - kbParams.width).coerceAtLeast(0)); kbParams.y = (kbParams.y + iy).coerceIn(0, (h - kbParams.height).coerceAtLeast(0)); update()
    }
    private var fx = 0f; private var fy = 0f
    /** Recuerda el lugar para esta clase de pantalla. */
    fun keepKeyboardSpot() {
        if (kb == null) return
        forced = null
        Prefs.setKbSpot(kind, if (w > kbParams.width) kbParams.x / (w - kbParams.width).toFloat() else 0.5f, if (h > kbParams.height) kbParams.y / (h - kbParams.height).toFloat() else 1f)
    }
    fun autoKeyboard() { forced = null; Prefs.kbPlace = KbPlace.AUTO; place(true) }
    fun flipKeyboard() { if (kb != null) { forced = if (kbParams.y > h / 2 - kbParams.height / 2) KbPlace.TOP else KbPlace.BOTTOM; place(true) } }

    /** Cambió el lugar donde se escribe. */
    fun avoid(r: Rect?) { if (kb == null || r == null || r == field) return; field = r; if ((forced ?: Prefs.kbPlace) == KbPlace.AUTO) place(true) }
}
