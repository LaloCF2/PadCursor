package com.lalocf.padcursor.ui

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Gear
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Profiles
import com.lalocf.padcursor.motor.Motor
import com.lalocf.padcursor.service.PadService
import com.lalocf.padcursor.service.XboxLight
import kotlin.math.roundToInt

enum class Tab(val title: String, val icon: Int) {
    HOME("Inicio", R.drawable.ic_home), PAD("Control", R.drawable.ic_gamepad), CURSOR("Cursor", R.drawable.ic_click),
    KEYBOARD("Teclado", R.drawable.ic_keyboard), WHEEL("Rueda", R.drawable.ic_wheel), APPS("Apps", R.drawable.ic_apps)
}

class MainActivity : Activity() {
    lateinit var kit: Kit; private set
    val pal get() = kit.pal
    private lateinit var root: FrameLayout
    private lateinit var content: FrameLayout
    private var tab = Tab.HOME
    private val scrolls = HashMap<String, Int>()
    private val navItems = HashMap<Tab, Pair<ImageView, TextView>>()
    private var sheet: View? = null
    /** Ancho útil en dp: decide entre barra abajo (teléfono) y barra lateral (tablet, monitor, TV). */
    var widthDp = 400; private set
    val wide get() = widthDp >= 640
    var topInset = 0; private set
    /** Hay ancho para poner la vista previa junto a sus opciones, también en un teléfono acostado. */
    val sideBySide get() = widthDp >= 900 || (widthDp >= 560 && resources.configuration.screenHeightDp < 560)
    var pageScroll: ScrollView? = null
    private var shownKey = ""
    fun root() = root
    fun tabNow() = tab

    /** Apartado abierto dentro de Control. */
    var padSection = PadSection.BUTTONS
    /** Equipo que se muestra en Inicio; null = el que haya. */
    var heroGear: String? = null
    /** Dibujo del ratón que está a la vista, para pasarle sus movimientos. */
    var mouseArt: MouseArt? = null
    private var lastGear = 0; private var lastMotor = com.lalocf.padcursor.motor.Motor.state
    private val gearListener: () -> Unit = { val n = Gear.all.hashCode(); if (n != lastGear) { lastGear = n; refresh() } }
    private val motorListener: () -> Unit = { root.post { val n = Motor.state; if (n != lastMotor) { lastMotor = n; if (sheet != null && sheetTitle == "Modo avanzado") { closeSheet(false); show(tab); motorSheet() } else if (sheet == null) show(tab) } } }
    private var sheetTitle = ""
    private val xboxListener: () -> Unit = { root.post { if (tab == Tab.PAD && padSection == PadSection.LIGHT && sheet == null) show(tab) } }
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data); if (result != RESULT_OK) return; if (code == 24) { data?.data?.let { gotPhoto(it) }; return }; if (code in 21..23) { data?.let { pickedSongs(code, it) }; return }; val u = data?.data ?: return
        val msg = runCatching {
            if (code == 11) { contentResolver.openOutputStream(u, "wt")!!.use { it.write(Profiles.export().toByteArray()) }; "Respaldo guardado" }
            else { val t = contentResolver.openInputStream(u)!!.use { String(it.readNBytes(16_000_000)) }; val n = Profiles.import(t); if (n < 0) "Ese archivo no es un respaldo de PadCursor" else { build(); if (n == 0) "Ajustes restaurados" else "Ajustes restaurados, con $n perfiles" } }
        }.getOrElse { "No se pudo: ${it.message}" }
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
    }
    private fun gear(e: MotionEvent) { if (e.isFromSource(InputDevice.SOURCE_MOUSE) && !Pad.isPadTouch(e.device)) { mouseArt?.feel(e); if (Gear.buttons != e.buttonState) { Gear.buttons = e.buttonState; Gear.live() } } }
    override fun dispatchTouchEvent(e: MotionEvent): Boolean { gear(e); touching = e.actionMasked != MotionEvent.ACTION_UP && e.actionMasked != MotionEvent.ACTION_CANCEL; return super.dispatchTouchEvent(e) }
    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) { super.onRequestPermissionsResult(code, p, r); PadService.instance?.readBattery(); show(tab) }
    private lateinit var marker: View
    private lateinit var shade: View
    private val refresh: () -> Unit = { root.removeCallbacks(redo); root.postDelayed(redo, 60) }
    private val redo = Runnable { if (!isDestroyed && sheet == null && full == null && (tab == Tab.HOME || (tab == Tab.PAD && (lastPad != shownPad || shape() != shownShape)))) { if (tab != Tab.PAD || !touching) show(tab) else root.postDelayed(redoLater, 400) } }
    private val redoLater = Runnable { refresh() }
    /** Un dedo está sobre la pantalla: no se cambia nada debajo de él. */
    private var touching = false
    /** Lo que cambia qué opciones se ofrecen: si informa batería, si se está cargando, qué trae y si se le busca. */
    private fun shape() = "${Pad.battery >= 0}${Pad.charging}${Pad.kind}${Pad.hasLight}${Pad.hasGyro}${Pad.hasTouchpad}${Pad.device?.let { com.lalocf.padcursor.core.PerPad.firmware(com.lalocf.padcursor.core.PerPad.idOf(it)) }}${PadService.instance?.alerts?.finding}"; private var shownShape = ""
    private var shownPad: Int? = null
    private var lastPad: Int? = null
    private val padListener: () -> Unit = { val id = Pad.device?.id; if (id != lastPad) { lastPad = id; refresh() } }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Fonts.load(this)
        tab = Tab.values()[b?.getInt("tab") ?: intent.getIntExtra("tab", 0).coerceIn(0, Tab.values().size - 1)]
        padSection = PadSection.values()[intent.getIntExtra("section", 0).coerceIn(0, PadSection.values().size - 1)]
        window.setDecorFitsSystemWindows(false)
        build()
        // Abrir directo una hoja, por ejemplo desde un aviso.
        if (b == null) root.post { when (intent.getStringExtra("sheet")) { "motor" -> motorSheet(); "perfiles" -> profileSheet(); "combinacion" -> newCombo { show(Tab.PAD) }; "calibrar" -> StickCheck(this).start(); "focos" -> ledTest(); "joysticks" -> tuneSheet(intent.getStringExtra("app").orEmpty()); "listos" -> readyCombos { show(Tab.PAD) }; "aviso" -> alertSheet(intent.getStringExtra("app").orEmpty()); "secciones" -> sectionMenu(); "sentir" -> thrillSheet(intent.getStringExtra("app")); "canciones" -> java.io.File(getExternalFilesDir(null), java.io.File(intent.getStringExtra("archivo").orEmpty()).name).let { f -> if (f.isFile) findSongs(com.lalocf.padcursor.core.Songs.Zip { f.inputStream() }) else tool(Tool.SONGS) }; "cancion" -> com.lalocf.padcursor.core.Songs.all.getOrNull(intent.getIntExtra("at", 0))?.let { train(Drill.SONG, song = it.id) }; "herramienta" -> tool(Tool.values()[intent.getIntExtra("at", 0).coerceIn(0, Tool.values().size - 1)]); "taller" -> studio(intent.getIntExtra("at", 0)); "sonido" -> teachPick(); "fondo" -> tool(Tool.WALL); "vista" -> sightSheet(intent.getStringExtra("app").orEmpty()); "memoria" -> memorySheet(intent.getStringExtra("app").orEmpty()); "rinde" -> boostSheet(intent.getStringExtra("app").orEmpty()); "ensenar" -> teachStart(intent.getStringExtra("app").orEmpty()); "vibracion" -> buzzEdit(com.lalocf.padcursor.core.Buzz.ready[intent.getIntExtra("at", 4)].copy("bprueba", "Mi explosión")) {}; "motores" -> motorWizard {}; "botones" -> appKeys(intent.getStringExtra("app").orEmpty()); "cambios" -> swapSheet(intent.getStringExtra("app").orEmpty()); "teclas" -> pickKeys("Teclas de computadora", null) {}; "colores" -> matchColors(intent.getIntExtra("at", 0)); "gear" -> Gear.all.lastOrNull()?.let { gearSheet(it) { show(tab) } } } }
    }
    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); o.putInt("tab", tab.ordinal) }

    fun build() {
        full?.close(); full = null; kit = Kit(this, Pal.of(this)); sheet = null; navItems.clear()
        widthDp = resources.configuration.screenWidthDp
        window.setBackgroundDrawable(ColorDrawable(pal.bg)); window.statusBarColor = 0; window.navigationBarColor = 0
        root = FrameLayout(this).apply { setBackgroundColor(pal.bg) }
        content = FrameLayout(this)
        val box = LinearLayout(this).apply { orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL }
        if (wide) { box.addView(rail(), LinearLayout.LayoutParams(kit.dp(if (widthDp >= 900) 214 else 96), -1)); box.addView(content, LinearLayout.LayoutParams(0, -1, 1f)) }
        else { box.addView(content, LinearLayout.LayoutParams(-1, 0, 1f)); box.addView(bar(), LinearLayout.LayoutParams(-1, -2)) }
        root.addView(box, FrameLayout.LayoutParams(-1, -1))
        root.setOnApplyWindowInsetsListener { v, i ->
            val s = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            // Arriba no se recorta: el color de Inicio llega hasta la orilla.
            v.setPadding(s.left, if (wide) s.top else 0, s.right, s.bottom)
            val t = if (wide) 0 else s.top; if (t != topInset) { topInset = t; shade.layoutParams = shade.layoutParams.apply { height = t }; root.post { show(tab) } }
            WindowInsets.CONSUMED
        }
        // Tapa lo que pasa por debajo de la hora y los avisos al bajar la página.
        shade = View(this).apply { setBackgroundColor(withAlpha(pal.bg, 0.94f)) }; root.addView(shade, FrameLayout.LayoutParams(-1, topInset, Gravity.TOP))
        setContentView(root)
        val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (pal.dark) 0 else light, light)
        show(tab)
    }

    private fun navItem(t: Tab, vertical: Boolean): View {
        val ic = kit.icon(t.icon, pal.soft, 24); val tx = kit.text(t.title, if (vertical) 11.5 else 16.5, pal.soft, Fonts.bold).apply { maxLines = 1 }
        navItems[t] = ic to tx
        return LinearLayout(this).apply {
            orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL; gravity = if (vertical) Gravity.CENTER_HORIZONTAL else Gravity.CENTER_VERTICAL
            if (vertical) setPadding(0, kit.dp(10), 0, kit.dp(6)) else setPadding(kit.dp(17), 0, kit.dp(12), 0)
            addView(ic); addView(tx, LinearLayout.LayoutParams(-2, -2).apply { if (vertical) topMargin = kit.dp(8) else leftMargin = kit.dp(14) })
            contentDescription = t.title; isClickable = true; isFocusable = true; minimumHeight = kit.dp(if (vertical) 62 else 52)
            background = kit.pressable(null, 20); setOnClickListener { if (tab != t) show(t) }
        }
    }
    /** Marca que se desliza hasta la sección abierta. */
    private fun navBox(items: LinearLayout, w: Int, h: Int) = FrameLayout(this).apply {
        marker = View(this@MainActivity).apply { background = kit.shape(pal.accent, 26) }
        addView(marker, FrameLayout.LayoutParams(w, h)); addView(items, FrameLayout.LayoutParams(-1, -2))
        items.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> slideMarker(false) }
    }
    private fun slideMarker(animate: Boolean) {
        val item = navItems[tab]?.first?.parent as? View ?: return; if (item.width == 0) return
        val small = !wide || widthDp < 900
        val x = if (small) item.left + (item.width - marker.layoutParams.width) / 2f else 0f
        val y = if (small) item.top + kit.dp(6).toFloat() else item.top.toFloat()
        if (animate) marker.animate().translationX(x).translationY(y).setDuration(240).setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start() else { marker.animate().cancel(); marker.translationX = x; marker.translationY = y }
    }
    private fun bar() = navBox(LinearLayout(this).apply { Tab.values().forEach { addView(navItem(it, true), LinearLayout.LayoutParams(0, -2, 1f)) } }, kit.dp(54), kit.dp(32)).apply { setBackgroundColor(pal.panel); setPadding(kit.dp(4), 0, kit.dp(4), kit.dp(2)) }
    private fun rail(): View {
        val big = widthDp >= 900
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; Tab.values().forEach { addView(navItem(it, !big), kit.lp(top = 4)) } }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(kit.dp(12), kit.dp(24), kit.dp(12), kit.dp(12))
            if (big) addView(kit.text("PadCursor", 24, face = Fonts.head).apply { setPadding(kit.dp(16), 0, 0, kit.dp(20)) })
            addView(if (big) navBox(list, -1, kit.dp(52)) else navBox(list, kit.dp(54), kit.dp(32)), kit.lp())
        }
    }

    fun show(t: Tab) {
        val before = content.childCount > 0; val same = t == tab && before; val began = android.os.SystemClock.uptimeMillis()
        pageScroll?.let { scrolls[shownKey] = it.scrollY }; pageScroll = null
        val key = "$t" + if (t == Tab.PAD) "$padSection" else ""; val sameKey = same && key == shownKey; shownKey = key; if (!sameKey) scrolls.remove(key)
        tab = t; shownPad = Pad.device?.id; shownShape = shape()
        val big = widthDp >= 900
        navItems.forEach { (k, v) ->
            val on = k == t
            v.first.imageTintList = ColorStateList.valueOf(if (on) pal.onAccent else pal.soft); v.second.setTextColor(if (!on) pal.soft else if (big) pal.onAccent else pal.ink)
        }
        slideMarker(!same)
        // Al navegar sin tocar la pantalla, el foco acompaña a la sección abierta.
        if (!same) root.post { if (!root.isInTouchMode && tab == t) (navItems[t]?.first?.parent as? View)?.requestFocus() }
        val page: View = when (t) {
            Tab.HOME -> scroll(HomePage(this).build(), true); Tab.PAD -> PadPage(this).build(); Tab.CURSOR -> CursorPage(this).build()
            Tab.KEYBOARD -> KeyboardPage(this).build(); Tab.WHEEL -> WheelPage(this).build(); Tab.APPS -> AppsPage(this).build()
        }
        if (t == Tab.HOME && !wide) { val far = kit.dp(330); shade.alpha = 0f; page.setOnScrollChangeListener { _, _, y, _, _ -> val a = if (y > far) 1f else 0f; if (shade.alpha != a) shade.alpha = a } } else shade.alpha = 1f
        content.removeAllViews(); content.addView(page, FrameLayout.LayoutParams(-1, -1))
        if (sameKey) pageScroll?.let { s -> s.post { s.scrollTo(0, scrolls[key] ?: 0) } }
        else if (!same && before) { page.alpha = 0f; page.translationY = kit.dp(10).toFloat(); page.animate().alpha(1f).translationY(0f).setDuration(200).start() }
        (android.os.SystemClock.uptimeMillis() - began).let { if (it > 250) com.lalocf.padcursor.core.Report.note("Página $key: $it ms") }
    }

    /** Márgenes y ancho máximo iguales en todas las páginas. */
    fun pageBox(v: View, flush: Boolean = false): View {
        val side = kit.dp(if (widthDp >= 900) 36 else if (wide) 24 else 18)
        val avail = resources.displayMetrics.widthPixels
        val max = kit.dp(1420)
        return FrameLayout(this).apply { setPadding(if (flush) 0 else side, if (flush) 0 else topInset + kit.dp(if (wide) 26 else 16), if (flush) 0 else side, kit.dp(32)); addView(v, FrameLayout.LayoutParams(if (!flush && avail > max + side * 2 + kit.dp(210)) max else -1, -2)) }
    }
    private fun scroll(v: View, flush: Boolean = false) = ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; clipToPadding = false; addView(pageBox(v, flush && !wide)); pageScroll = this }

    // --- Hoja con opciones ---
    /** [pin] se queda arriba aunque se bajen las opciones. */
    fun openSheet(title: String, body: View, pin: View? = null) {
        closeSheet(false); sheetTitle = title
        val panel = kit.col().apply { background = kit.shape(pal.bg, 30); isClickable = true; setPadding(kit.dp(20), kit.dp(20), kit.dp(20), kit.dp(12)) }
        panel.addView(kit.text(title, 23, face = Fonts.head))
        pin?.let { panel.addView(it, kit.lp(top = 14)) }
        panel.addView(object : ScrollView(this) {
            override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, MeasureSpec.makeMeasureSpec(((this@MainActivity.root.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels) * (if (pin != null) 0.5f else 0.68f)).toInt().let { m -> if (pin == null) m else minOf(m, ((this@MainActivity.root.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels) * 0.93f).toInt() - pin.measuredHeight - kit.dp(112) - topInset).coerceAtLeast(kit.dp(130)) }, MeasureSpec.AT_MOST))
        }.apply { isVerticalScrollBarEnabled = false; addView(body) }, kit.lp(top = 14))
        val s = FrameLayout(this).apply {
            setBackgroundColor(0x99081318.toInt()); isClickable = true; setOnClickListener { closeSheet() }
            addView(panel, FrameLayout.LayoutParams(if (wide) kit.dp(560) else -1, -2, if (wide) Gravity.CENTER else Gravity.BOTTOM).apply { val m = kit.dp(10); setMargins(m, m, m, m) })
        }
        sheet = s; root.addView(s, FrameLayout.LayoutParams(-1, -1))
        s.alpha = 0f; panel.translationY = kit.dp(36).toFloat(); s.animate().alpha(1f).setDuration(150).start(); panel.animate().translationY(0f).setDuration(200).start()
    }
    var onSheetClosed: (() -> Unit)? = null
    private val sheetScroller: ScrollView? get() = ((sheet as? ViewGroup)?.getChildAt(0) as? ViewGroup)?.let { g -> (0 until g.childCount).map { g.getChildAt(it) }.firstOrNull { it is ScrollView } as? ScrollView }
    val sheetScroll get() = sheetScroller?.scrollY ?: 0
    fun sheetTo(y: Int) { sheetScroller?.let { s -> s.post { s.scrollTo(0, y) } } }
    fun closeSheet(animate: Boolean = true) {
        val s = sheet ?: return; sheet = null; onSheetClosed?.let { onSheetClosed = null; it() }
        if (animate) s.animate().alpha(0f).setDuration(120).withEndAction { (s.parent as? ViewGroup)?.removeView(s) }.start() else (s.parent as? ViewGroup)?.removeView(s)
    }
    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() { if (full != null) full?.back() else if (sheet != null) closeSheet() else if (tab != Tab.HOME) show(Tab.HOME) else super.onBackPressed() }

    private var full: TrainView? = null
    /** Prueba de ritmo a pantalla completa. */
    fun train(what: Drill, goal: com.lalocf.padcursor.core.Daily.Goal? = null, song: String? = null) { quitRhythm(); PadService.instance?.clearTop(); val t = topInset + if (wide) kit.dp(20) else 0; val out = { quitRhythm(); show(tab); if (goal != null) tool(Tool.PROGRESS) else if (what == Drill.SONG) tool(Tool.SONGS) }; val low = kit.dp(12); val v = when (what) { Drill.AIM -> AimView(this, pal, t, low, goal, out); Drill.DUEL -> DuelView(this, pal, t, low, out); Drill.SONG -> SongView(this, pal, t, low, song, out); else -> RhythmView(this, pal, t, low, goal, out) }; full = v; v.onScene = { bars(it) }; root.addView(v, FrameLayout.LayoutParams(-1, -1)); v.alpha = 0f; v.animate().alpha(1f).setDuration(160).start(); v.keepScreenOn = true; v.requestFocus() }
    private fun quitRhythm() { full?.let { it.onScene = null; it.close(); root.removeView(it); bars(null) }; full = null }
    /** Pinta las orillas de la pantalla con el fondo del juego; con null regresan a lo de siempre. */
    private fun bars(scene: Int?) {
        val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        root.setBackgroundColor(scene ?: pal.bg); window.insetsController?.setSystemBarsAppearance(if (pal.dark || scene != null) 0 else light, light)
    }

    // --- Vida ---
    override fun onResume() {
        super.onResume(); Pad.refreshDevices(); Gear.refresh(); lastPad = Pad.device?.id; lastGear = Gear.all.hashCode(); Gear.listen(gearListener); Motor.listen(motorListener); Motor.check(); XboxLight.listen(xboxListener)
        PadService.listen(refresh); Pad.listen(padListener); PadService.instance?.watched(true); if (tab == Tab.HOME) show(Tab.HOME)
    }
    override fun onPause() { PadService.instance?.watched(false); com.lalocf.padcursor.core.Stats.save(); quitRhythm(); Gear.unlisten(gearListener); Gear.keys.clear(); Gear.buttons = 0; Motor.unlisten(motorListener); XboxLight.unlisten(xboxListener); Pad.onRawKey = null; Pad.onRawMotion = null; PadService.unlisten(refresh); Pad.unlisten(padListener); if (!PadService.running) Pad.reset(); super.onPause() }

    fun openAccessibility() {
        val me = "$packageName/com.lalocf.padcursor.service.PadService"
        val i = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).putExtra(":settings:fragment_args_key", me).putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", me) })
        go(i)
    }
    fun go(i: Intent) { runCatching { startActivity(i) }.onFailure { android.widget.Toast.makeText(this, "No se pudo abrir", android.widget.Toast.LENGTH_SHORT).show() } }

    // Con el servicio apagado o en pausa, la app lee el control directo para que se pueda probar.
    private val direct get() = PadService.instance?.active != true
    override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean {
        gear(e)
        if (e.isFromSource(InputDevice.SOURCE_JOYSTICK)) Pad.onRawMotion?.let { it(e); return true }
        if (direct && e.isFromSource(InputDevice.SOURCE_JOYSTICK)) { Pad.readMotion(e); Pad.notifyChange() }
        // Con una hoja abierta, la rueda es solo de ella: la página de atrás no se mueve.
        if (e.actionMasked == MotionEvent.ACTION_SCROLL) sheet?.let { roll(it, e); return true }
        return super.dispatchGenericMotionEvent(e) || e.actionMasked == MotionEvent.ACTION_SCROLL && roll(root, e)
    }
    /** En Android 14 la rueda no siempre le llega a una lista que va dentro de otra vista: aquí se le pasa a la que esté bajo el cursor. */
    private fun roll(v: View, e: MotionEvent): Boolean {
        val r = android.graphics.Rect(); if (!v.isShown || !v.getGlobalVisibleRect(r) || !r.contains(e.x.toInt(), e.y.toInt())) return false
        if (v is ViewGroup) for (i in v.childCount - 1 downTo 0) if (roll(v.getChildAt(i), e)) return true
        if (v !is ScrollView) return false
        val was = v.scrollY; v.scrollBy(0, (-e.getAxisValue(MotionEvent.AXIS_VSCROLL) * android.view.ViewConfiguration.get(this).scaledVerticalScrollFactor).roundToInt()); return v.scrollY != was
    }
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (Pad.isPad(e.device)) Pad.onRawKey?.let { it(e); return true } else full?.let { if (it.keyboard(e)) return true }
        if (Pad.isPad(e.device)) Pad.buttonOf(e)?.let { b: PadButton -> if (e.action == KeyEvent.ACTION_DOWN && direct) Pad.pressed.add(b) else Pad.pressed.remove(b); Pad.notifyChange() }
        else if (PadService.instance == null) Gear.key(e)
        return super.dispatchKeyEvent(e)
    }

    fun setColor(c: Int) { Prefs.color = c; build() }
}
