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
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.service.PadService

enum class Tab(val title: String, val icon: Int) {
    HOME("Inicio", R.drawable.ic_gamepad), CURSOR("Cursor", R.drawable.ic_click), BUTTONS("Botones", R.drawable.ic_buttons),
    KEYBOARD("Teclado", R.drawable.ic_keyboard), GAMES("Pausa", R.drawable.ic_pause)
}

class MainActivity : Activity() {
    lateinit var kit: Kit; private set
    val pal get() = kit.pal
    private lateinit var root: FrameLayout
    private lateinit var content: FrameLayout
    private var tab = Tab.HOME
    private val scrolls = HashMap<Tab, Int>()
    private val navItems = HashMap<Tab, Pair<ImageView, TextView>>()
    private var sheet: View? = null
    /** Ancho útil en dp: decide entre barra abajo (teléfono) y barra lateral (tablet, monitor, TV). */
    var widthDp = 400; private set
    val wide get() = widthDp >= 640

    private val refresh: () -> Unit = { root.post { if (!isDestroyed && tab == Tab.HOME && sheet == null) show(Tab.HOME) } }
    private var lastPad: Int? = null
    private val padListener: () -> Unit = { val id = Pad.device?.id; if (id != lastPad) { lastPad = id; refresh() } }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Fonts.load(this)
        tab = Tab.values()[b?.getInt("tab") ?: intent.getIntExtra("tab", 0).coerceIn(0, Tab.values().size - 1)]
        window.setDecorFitsSystemWindows(false)
        build()
    }
    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); o.putInt("tab", tab.ordinal) }

    fun build() {
        kit = Kit(this, Pal.of(this)); sheet = null; navItems.clear()
        widthDp = resources.configuration.screenWidthDp
        window.setBackgroundDrawable(ColorDrawable(pal.bg)); window.statusBarColor = 0; window.navigationBarColor = 0
        root = FrameLayout(this).apply { setBackgroundColor(pal.bg) }
        content = FrameLayout(this)
        val box = LinearLayout(this).apply { orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL }
        if (wide) { box.addView(rail(), LinearLayout.LayoutParams(kit.dp(if (widthDp >= 900) 208 else 92), -1)); box.addView(content, LinearLayout.LayoutParams(0, -1, 1f)) }
        else { box.addView(content, LinearLayout.LayoutParams(-1, 0, 1f)); box.addView(bar(), LinearLayout.LayoutParams(-1, -2)) }
        root.addView(box, FrameLayout.LayoutParams(-1, -1))
        root.setOnApplyWindowInsetsListener { v, i ->
            val s = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            v.setPadding(s.left, s.top, s.right, s.bottom); WindowInsets.CONSUMED
        }
        setContentView(root)
        val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (pal.dark) 0 else light, light)
        show(tab)
    }

    private fun navItem(t: Tab, labels: Boolean, vertical: Boolean): View {
        val ic = kit.icon(t.icon, pal.soft, 25); val tx = kit.text(t.title, if (vertical) 13 else 16.5, pal.soft, Fonts.bold)
        navItems[t] = ic to tx
        return LinearLayout(this).apply {
            orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL; gravity = if (vertical) Gravity.CENTER else Gravity.CENTER_VERTICAL
            addView(ic); if (labels) addView(tx, LinearLayout.LayoutParams(-2, -2).apply { if (vertical) topMargin = kit.dp(4) else leftMargin = kit.dp(13) })
            contentDescription = t.title; isClickable = true; isFocusable = true; minimumHeight = kit.dp(if (vertical) 58 else 50)
            if (!vertical) setPadding(kit.dp(16), 0, kit.dp(12), 0)
            setOnClickListener { if (tab != t) { show(t) } }
        }
    }
    private fun bar() = LinearLayout(this).apply {
        setBackgroundColor(pal.panel); setPadding(kit.dp(6), kit.dp(5), kit.dp(6), kit.dp(5))
        Tab.values().forEach { addView(navItem(it, true, true), LinearLayout.LayoutParams(0, -2, 1f)) }
    }
    private fun rail() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; val big = widthDp >= 900
        setPadding(kit.dp(12), kit.dp(22), kit.dp(12), kit.dp(12))
        if (big) addView(kit.text("PadCursor", 25, face = Fonts.head).apply { setPadding(kit.dp(16), 0, 0, kit.dp(20)) })
        Tab.values().forEach { addView(navItem(it, true, !big), kit.lp(top = 4)) }
    }

    fun show(t: Tab) {
        val same = t == tab && content.childCount > 0
        (content.getChildAt(0) as? ScrollView)?.let { scrolls[tab] = it.scrollY }
        tab = t
        navItems.forEach { (k, v) ->
            val on = k == t; val item = v.first.parent as View
            item.background = kit.pressable(if (on) kit.shape(if (wide) pal.panel else pal.raised, 16) else null, 16)
            v.first.imageTintList = ColorStateList.valueOf(if (on) pal.accentText else pal.soft); v.second.setTextColor(if (on) pal.ink else pal.soft)
        }
        // Al navegar sin tocar la pantalla, el foco acompaña a la sección abierta.
        if (!same) root.post { if (!root.isInTouchMode && tab == t) (navItems[t]?.first?.parent as? View)?.requestFocus() }
        val page: View = when (t) {
            Tab.HOME -> scroll(HomePage(this).build()); Tab.CURSOR -> scroll(CursorPage(this).build()); Tab.BUTTONS -> scroll(ButtonsPage(this).build())
            Tab.KEYBOARD -> scroll(KeyboardPage(this).build()); Tab.GAMES -> GamesPage(this).build()
        }
        content.removeAllViews(); content.addView(page, FrameLayout.LayoutParams(-1, -1))
        if (same) (page as? ScrollView)?.let { s -> s.post { s.scrollTo(0, scrolls[t] ?: 0) } }
        else { page.alpha = 0f; page.animate().alpha(1f).setDuration(140).start() }
    }

    /** Márgenes y ancho máximo iguales en todas las páginas. */
    fun pageBox(v: View): View {
        val side = kit.dp(if (widthDp >= 900) 36 else if (wide) 24 else 18)
        val avail = resources.displayMetrics.widthPixels
        val max = kit.dp(1420)
        return FrameLayout(this).apply { setPadding(side, kit.dp(if (wide) 26 else 18), side, kit.dp(32)); addView(v, FrameLayout.LayoutParams(if (avail > max + side * 2 + kit.dp(210)) max else -1, -2)) }
    }
    private fun scroll(v: View) = ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; clipToPadding = false; addView(pageBox(v)) }

    // --- Hoja con opciones ---
    fun openSheet(title: String, body: View) {
        closeSheet(false)
        val panel = kit.col().apply { background = kit.shape(pal.bg, 24); isClickable = true; setPadding(kit.dp(20), kit.dp(20), kit.dp(20), kit.dp(12)) }
        panel.addView(kit.text(title, 24, face = Fonts.head))
        panel.addView(object : ScrollView(this) {
            override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, MeasureSpec.makeMeasureSpec((this@MainActivity.root.height * 0.68f).toInt(), MeasureSpec.AT_MOST))
        }.apply { isVerticalScrollBarEnabled = false; addView(body) }, kit.lp(top = 14))
        val s = FrameLayout(this).apply {
            setBackgroundColor(0x99081318.toInt()); isClickable = true; setOnClickListener { closeSheet() }
            addView(panel, FrameLayout.LayoutParams(if (wide) kit.dp(560) else -1, -2, if (wide) Gravity.CENTER else Gravity.BOTTOM).apply { val m = kit.dp(10); setMargins(m, m, m, m) })
        }
        sheet = s; root.addView(s, FrameLayout.LayoutParams(-1, -1))
        s.alpha = 0f; panel.translationY = kit.dp(36).toFloat(); s.animate().alpha(1f).setDuration(150).start(); panel.animate().translationY(0f).setDuration(200).start()
    }
    fun closeSheet(animate: Boolean = true) {
        val s = sheet ?: return; sheet = null
        if (animate) s.animate().alpha(0f).setDuration(120).withEndAction { (s.parent as? ViewGroup)?.removeView(s) }.start() else (s.parent as? ViewGroup)?.removeView(s)
    }
    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() { if (sheet != null) closeSheet() else if (tab != Tab.HOME) show(Tab.HOME) else super.onBackPressed() }

    // --- Vida ---
    override fun onResume() {
        super.onResume(); Pad.refreshDevices(); lastPad = Pad.device?.id
        PadService.listen(refresh); Pad.listen(padListener); if (tab == Tab.HOME) show(Tab.HOME)
    }
    override fun onPause() { PadService.unlisten(refresh); Pad.unlisten(padListener); if (!PadService.running) Pad.reset(); super.onPause() }

    fun openAccessibility() {
        val me = "$packageName/com.lalocf.padcursor.service.PadService"
        val i = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).putExtra(":settings:fragment_args_key", me).putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", me) })
        go(i)
    }
    fun go(i: Intent) { runCatching { startActivity(i) }.onFailure { android.widget.Toast.makeText(this, "No se pudo abrir", android.widget.Toast.LENGTH_SHORT).show() } }

    // Con el servicio apagado o en pausa, la app lee el control directo para que se pueda probar.
    private val direct get() = PadService.instance?.active != true
    override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean {
        if (direct && e.isFromSource(InputDevice.SOURCE_JOYSTICK)) { Pad.readMotion(e); Pad.notifyChange() }
        return super.dispatchGenericMotionEvent(e)
    }
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (Pad.isPad(e.device)) Pad.buttonOf(e.keyCode)?.let { b: PadButton -> if (e.action == KeyEvent.ACTION_DOWN && direct) Pad.pressed.add(b) else Pad.pressed.remove(b); Pad.notifyChange() }
        return super.dispatchKeyEvent(e)
    }

    fun setColor(c: Int) { Prefs.color = c; build() }
}
