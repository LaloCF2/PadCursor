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
import com.lalocf.padcursor.core.PadViewStyle
import com.lalocf.padcursor.core.Spot
import com.lalocf.padcursor.overlay.ClipsView
import com.lalocf.padcursor.overlay.FocusView
import com.lalocf.padcursor.overlay.InkView
import com.lalocf.padcursor.overlay.LayoutsView
import com.lalocf.padcursor.overlay.LensView
import com.lalocf.padcursor.overlay.TagsView
import com.lalocf.padcursor.overlay.TouchEditor
import com.lalocf.padcursor.overlay.TouchHints
import com.lalocf.padcursor.ui.PadPicture
import com.lalocf.padcursor.ui.Fonts
import com.lalocf.padcursor.ui.Pal
import com.lalocf.padcursor.overlay.CursorLayer
import com.lalocf.padcursor.overlay.CursorSurface
import com.lalocf.padcursor.overlay.CursorView
import com.lalocf.padcursor.overlay.HelpView
import com.lalocf.padcursor.overlay.KeyboardView
import com.lalocf.padcursor.overlay.PillView
import com.lalocf.padcursor.overlay.SwitcherView
import com.lalocf.padcursor.overlay.WheelView

/** Todo lo que PadCursor dibuja encima de una pantalla. Si la pantalla cambia de tamaño o gira, se vuelve a medir solo. */
class Stage(private val service: PadService, val display: Display) {
    private val ctx: Context = service.createWindowContext(display, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null)
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val root = FrameLayout(ctx)
    lateinit var cursor: CursorView; private set
    private var layer: CursorLayer? = null
    /** Ventana de un punto que solo sirve para que la pantalla no se apague mientras se usa el control. */
    private val awake = View(ctx)
    val wheel = WheelView(ctx)
    val switcher = SwitcherView(ctx)
    val help = HelpView(ctx)
    val focus = FocusView(ctx)
    val ink = InkView(ctx)
    val clips = ClipsView(ctx)
    val lens = LensView(ctx)
    val tags = TagsView(ctx)
    val layouts = LayoutsView(ctx)
    private val pill = PillView(ctx)
    private var kb: KeyboardView? = null
    private var attached = false

    var w = 0; private set
    var h = 0; private set
    private val origin = IntArray(2)
    val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()
    /** Lo que avanza una muesca de la rueda del mouse en esta pantalla. */
    val notch = android.view.ViewConfiguration.get(ctx).scaledVerticalScrollFactor.coerceAtLeast(1f)
    var kind: ScreenKind = Screens.kind(ctx, display); private set
    /** Unidad de dibujo: 1 en una pantalla de 1080 de lado corto. */
    val unit get() = minOf(w, h).coerceAtLeast(1) / 1080f
    var x = 0f; private set
    var y = 0f; private set
    val screenX get() = x + origin[0]
    val screenY get() = y + origin[1]
    val offX get() = origin[0].toFloat()
    val offY get() = origin[1].toFloat()
    val dpi = ctx.resources.displayMetrics.densityDpi
    val density = ctx.resources.displayMetrics.density
    /** La pantalla sin sus barras: hasta dónde puede crecer una ventana. */
    fun area(): Rect { val m = wm.maximumWindowMetrics; val i = m.windowInsets.getInsets(android.view.WindowInsets.Type.systemBars()); return Rect(origin[0] + i.left, origin[1] + i.top, origin[0] + w - i.right, origin[1] + h - i.bottom) }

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

    private val awakeParams = LayoutParams(1, 1, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; fitInsetsTypes = 0; title = "PadCursor despierto" }

    fun attach(): Boolean = try {
        val b = wm.maximumWindowMetrics.bounds
        w = b.width(); h = b.height(); x = w / 2f; y = h / 2f
        cursor = runCatching { CursorSurface(ctx, wm, LayoutParams().apply { copyFrom(params); title = "PadCursor cursor" }) { service.cool } }.getOrElse { Report.note("Cursor en capa completa: $it"); CursorLayer(ctx).also { layer = it } }
        listOfNotNull<View>(lens, focus, ink, wheel, switcher, help, clips, tags, layouts, layer, pill).forEach { root.addView(it, FrameLayout.LayoutParams(-1, -1)) }
        root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        // Mientras no hay rueda ni avisos, esta ventana se esconde por completo para no gastar nada.
        root.viewTreeObserver.addOnGlobalLayoutListener { if (layer == null && root.visibility == View.VISIBLE && !wheel.isShown && !switcher.isShown && !help.isShown && !pill.isShown && !focus.isShown && !ink.isShown && !clips.isShown && !tags.isShown && !layouts.isShown && !lens.isShown) root.visibility = View.GONE }
        ctx.registerComponentCallbacks(configs)
        wm.addView(root, params); wm.addView(awake, awakeParams); attached = true
        if (layer == null) root.visibility = View.GONE
        applyStyle(); cursor.place(x, y)
        Report.note("Pantalla ${display.displayId} lista: ${w}x$h, $kind")
        true
    } catch (e: Exception) {
        Report.note("No se pudo dibujar en la pantalla ${display.displayId}: $e"); false
    }

    fun detach() {
        hideKeyboard(false); closeEditor(); closeCopy(); endArrival(); closeLife(); hints(null); padView(false); gamePanel(false) { 0L }
        if (::cursor.isInitialized) cursor.close()
        ctx.unregisterComponentCallbacks(configs)
        if (attached) { runCatching { wm.removeViewImmediate(root) }; runCatching { wm.removeViewImmediate(awake) } }
        attached = false
    }

    private val configs = object : android.content.ComponentCallbacks { override fun onConfigurationChanged(c: android.content.res.Configuration) = measure(); override fun onLowMemory() {} }
    /** La pantalla pudo girar o cambiar de resolución. */
    fun measure() { if (!attached) return; val b = wm.maximumWindowMetrics.bounds; if (b.width() != w || b.height() != h) resized(b.width(), b.height()) }
    private fun raise() { if (root.visibility != View.VISIBLE) root.visibility = View.VISIBLE }

    private fun resized(nw: Int, nh: Int) {
        if (nw <= 0 || nh <= 0) return
        val fx = x / w.coerceAtLeast(1); val fy = y / h.coerceAtLeast(1)
        w = nw; h = nh; kind = Screens.kind(ctx, display)
        applyStyle(); cursor.jumped(); moveTo(fx * w, fy * h); focus.hide(); tags.hide()
        if (viewer != null) { padView(false); padView(true) }
        service.turned()
        kb?.let { v -> v.post { layoutKeyboard() } }
    }

    fun applyStyle() {
        cursor.radius = 27f * unit * Prefs.size(kind)
        help.unit = unit * (if (kind == ScreenKind.PHONE) 1f else 0.72f); wheel.unit = unit; pill.unit = unit
        // En pantallas grandes todo se ve de más lejos o más cerca según el tamaño real: la rueda ocupa menos.
        wheel.radius = unit * (if (kind == ScreenKind.PHONE) 285f else 215f) * Prefs.wheelSize
        switcher.unit = unit * if (kind == ScreenKind.PHONE) 1f else 0.72f
        focus.unit = unit; lens.unit = unit; ink.unit = unit; tags.unit = unit * if (kind == ScreenKind.PHONE) 1f else 0.72f; layouts.unit = unit * if (kind == ScreenKind.PHONE) 1f else 0.72f; clips.unit = unit * if (kind == ScreenKind.PHONE) 1f else 0.72f
        cursor.restyle()
        kb?.let { it.glass = if (gameGlass) Prefs.kbGameOpacity else Prefs.kbOpacity; it.restyle(); layoutKeyboard() }
    }

    fun moveTo(nx: Float, ny: Float) {
        x = nx.coerceIn(0f, w - 1f); y = ny.coerceIn(0f, h - 1f)
        cursor.place(x, y)
    }

    fun keepOn(on: Boolean) {
        if (awake.keepScreenOn != on && attached) awake.keepScreenOn = on
    }

    fun pill(msg: String, icon: Int) { raise(); pill.show(msg, icon) }

    // --- Rueda y cambiador de apps ---
    fun openSwitcher(l: List<String>, start: Int) { raise(); switcher.show(l, start) }
    fun showTags() = raise()
    fun openLayouts() { raise(); layouts.show() }
    fun openClips() { raise(); clips.show() }
    fun lensAt(x: Float, y: Float) { raise(); lens.at(x, y) }
    fun startInk() { raise(); ink.begin(x, y) }
    fun focusOn(r: Rect) { raise(); focus.show(r, offX, offY) }

    // --- Capas aparte: se quitan por completo cuando no se usan ---
    private fun layerParams(name: String, touch: Boolean) = LayoutParams().apply { copyFrom(params); title = name; if (touch) flags = flags and LayoutParams.FLAG_NOT_TOUCHABLE.inv() }
    private fun drop(v: View?) { v?.let { runCatching { wm.removeViewImmediate(it) } } }

    private var arrival: com.lalocf.padcursor.ui.Arrival? = null
    /** El control llegando, arriba y al centro. */
    fun arrive(name: String): Boolean {
        endArrival(); val u = unit * if (kind == ScreenKind.PHONE) 1.5f else 1f; val a = area(); val v = com.lalocf.padcursor.ui.Arrival(ctx, u, name) { endArrival() }; val ww = (com.lalocf.padcursor.ui.Arrival.WIDE * u).toInt()
        val lp = layerParams("PadCursor llegada", false).apply { width = ww; height = (com.lalocf.padcursor.ui.Arrival.HIGH * u).toInt(); x = a.left - origin[0] + (a.width() - ww) / 2; y = a.top - origin[1] + (if (h > w) a.height() * 0.06f - 90f * u else -70f * u).toInt() }
        arrival = v; return runCatching { wm.addView(v, lp) }.onFailure { arrival = null; Report.note("Llegada: $it") }.isSuccess
    }
    fun endArrival() { drop(arrival); arrival = null }
    var copyBar: com.lalocf.padcursor.overlay.CopyBar? = null; private set
    /** Opciones para lo que se acaba de copiar, debajo del aviso: abajo Android pone el suyo. */
    fun offer(text: String, pick: (com.lalocf.padcursor.overlay.Use?) -> Unit) {
        closeCopy(); val u = unit * if (kind == ScreenKind.PHONE) 1f else 0.72f; val a = area(); val v = com.lalocf.padcursor.overlay.CopyBar(ctx, text, u, a.width() - 48f * unit) { closeCopy(); pick(it) }
        val lp = layerParams("PadCursor copiado", true).apply { width = v.wide; height = v.high; x = a.left - origin[0] + (a.width() - v.wide) / 2; y = (h * 0.07f + 108f * unit).toInt() }; copyBar = v; runCatching { wm.addView(v, lp) }.onFailure { copyBar = null; Report.note("Opciones de copiado: $it") }
    }
    fun closeCopy() { drop(copyBar); copyBar = null }

    private var hints: View? = null
    /** Dónde está cada botón puesto sobre el juego; null los quita. */
    fun hints(l: List<Spot>?) { drop(hints); hints = null; if (l.isNullOrEmpty() || Prefs.touchShow < 0.03f) return; val v = TouchHints(ctx, l); hints = v; runCatching { wm.addView(v, layerParams("PadCursor botones", false)) } }

    var editor: TouchEditor? = null; private set
    fun openEditor(l: List<Spot>, done: (List<Spot>) -> Unit) { closeEditor(); val v = TouchEditor(ctx, l) { closeEditor(); done(it) }; editor = v; runCatching { wm.addView(v, layerParams("PadCursor editor", true)) }.onFailure { editor = null; Report.note("Editor: $it") } }
    fun closeEditor() { drop(editor); editor = null }

    var lifeEditor: com.lalocf.padcursor.overlay.LifeEditor? = null; private set
    fun openLife(old: com.lalocf.padcursor.core.LifeBar?, wide: Boolean, done: (com.lalocf.padcursor.core.LifeBar?) -> Unit) { closeLife(); val v = com.lalocf.padcursor.overlay.LifeEditor(ctx, old, wide) { closeLife(); done(it) }; lifeEditor = v; runCatching { wm.addView(v, layerParams("PadCursor vida", true)) }.onFailure { lifeEditor = null; Report.note("Marcar la vida: $it") } }
    fun closeLife() { drop(lifeEditor); lifeEditor = null }

    private var panel: com.lalocf.padcursor.overlay.GamePanel? = null; private var panelLook = ""
    /** Hora, baterías y tiempo de juego en una orilla. */
    fun gamePanel(on: Boolean, played: () -> Long) {
        val look = "${Prefs.panelPlace}${Prefs.panelSize}${Prefs.panelAlpha}${Prefs.panelColumn}${Prefs.color}${com.lalocf.padcursor.core.PanelItem.values().map { Prefs.panelItem(it) }}$w"
        if (on && panel != null && look == panelLook) return
        drop(panel); panel = null; if (!on) return; panelLook = look; val at = Prefs.panelPlace
        val v = com.lalocf.padcursor.overlay.GamePanel(ctx, unit, played); panel = v; val m = (18 * unit).toInt()
        val lp = layerParams("PadCursor panel", false).apply { width = LayoutParams.WRAP_CONTENT; height = LayoutParams.WRAP_CONTENT; gravity = (if (at.x == 0f) Gravity.LEFT else if (at.x == 1f) Gravity.RIGHT else Gravity.CENTER_HORIZONTAL) or (if (at.y == 0f) Gravity.TOP else Gravity.BOTTOM); x = if (at.x == 0.5f) 0 else m; y = m }
        runCatching { wm.addView(v, lp) }.onFailure { panel = null; Report.note("Panel de juego: $it") }
    }
    /** Ventana de un instante para esconder la flecha de Android. */
    fun cover(v: View) = attached && runCatching { wm.addView(v, layerParams("PadCursor flecha", true)) }.onFailure { Report.note("Flecha: $it") }.isSuccess
    fun uncover(v: View) = drop(v)
    /** La app de enfrente escondió la barra de estado: está a toda la pantalla. */
    fun immersed() = runCatching { !wm.currentWindowMetrics.windowInsets.isVisible(android.view.WindowInsets.Type.statusBars()) }.getOrDefault(false)

    private var viewer: PadPicture? = null; private var viewerLook = ""
    /** El control dibujado en una esquina, para que se vea en los videos. */
    fun padView(on: Boolean) {
        val look = "${Prefs.padViewSize}${Prefs.padViewAlpha}${Prefs.padViewPlace}${Prefs.padViewStyle}${Prefs.color}${Prefs.backdrop}$w"
        if (on && viewer != null && look == viewerLook) return
        drop(viewer); viewer = null; if (!on) return
        Fonts.load(ctx); viewerLook = look; val s = (minOf(w, h) * Prefs.padViewSize).toInt().coerceAtLeast(120); val hh = s * 272 / 400; val m = (24f * unit).toInt(); val a = area(); val at = Prefs.padViewPlace
        val v = PadPicture(ctx, Pal(true, Prefs.color, Prefs.backdrop), Prefs.padViewStyle).apply { alpha = Prefs.padViewAlpha }
        val lp = layerParams("PadCursor control", false).apply { width = s; height = hh; x = a.left - origin[0] + m + ((a.width() - s - m * 2) * at.x).toInt(); y = a.top - origin[1] + m + ((a.height() - hh - m * 2) * at.y).toInt() }
        viewer = v; runCatching { wm.addView(v, lp) }.onFailure { viewer = null }
    }
    fun openHelp() { raise(); help.show() }
    fun openWheel() { raise(); wheel.show(x, y, w.toFloat(), h.toFloat()) }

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
        val v = KeyboardView(ctx).apply { listener = l; glass = if (inGame) Prefs.kbGameOpacity else Prefs.kbOpacity; calm = service.cool }
        gameGlass = inGame
        place(false)
        return try {
            wm.addView(v, kbParams); kb = v
            // El cursor debe quedar por encima del teclado.
            if (layer != null) { wm.removeViewImmediate(root); wm.addView(root, params) } else cursor.raise()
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
