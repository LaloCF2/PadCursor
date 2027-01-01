package com.lalocf.padcursor.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.view.Choreographer
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.service.HidLink
import com.lalocf.padcursor.service.PadService
import kotlin.math.hypot
import kotlin.math.pow

/** Qué equipo se maneja: cambia los botones de atrás, inicio y cambiar de app. */
enum class FarKind(val title: String) { APPLE("iPhone o iPad"), DROID("Android o tele"), PC("Computadora") }

/** El control maneja otro equipo por Bluetooth. Android solo deja hacerlo con esta pantalla a la vista. */
@SuppressLint("MissingPermission")
class FarPad : Activity(), Choreographer.FrameCallback {
    private lateinit var k: Kit; private lateinit var root: FrameLayout; private var link: HidLink? = null; private var shown = false; private var art: PadPicture? = null; private var frames = false; private var asked = false; private var typing = false; private var visible = false
    private var kind: FarKind get() = Prefs.farKind; set(v) { Prefs.farKind = v }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); Fonts.load(this); PadService.instance?.clearTop(); k = Kit(this, Pal(true, Prefs.color, Prefs.backdrop)); window.setDecorFitsSystemWindows(false); window.statusBarColor = 0; window.navigationBarColor = 0; window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root = FrameLayout(this).apply { setBackgroundColor(k.pal.deep) }; root.setOnApplyWindowInsetsListener { v, i -> val s = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime()); v.setPadding(s.left, s.top, s.right, s.bottom); WindowInsets.CONSUMED }; setContentView(root); window.insetsController?.setSystemBarsAppearance(0, 24); draw()
    }
    override fun onStart() { super.onStart(); visible = true; val need = arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE).filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }; if (need.isEmpty()) go() else if (!asked) { asked = true; requestPermissions(need.toTypedArray(), 1) } else draw() }
    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) { super.onRequestPermissionsResult(c, p, r); if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) go() else draw() }
    private fun go() { if (link == null) link = HidLink(this) { draw() }.also { it.start() }; draw(); tick() }
    override fun onStop() { visible = false; hook(); if (!isChangingConfigurations) { link?.close(); link = null }; super.onStop() }
    override fun onDestroy() { link?.close(); super.onDestroy() }

    // ---- Pantalla
    private fun draw() {
        if (isDestroyed) return; hook(); root.removeAllViews(); art = null; val l = link; val pal = k.pal
        val col = k.col().apply { setPadding(k.dp(24), k.dp(20), k.dp(24), k.dp(28)); gravity = Gravity.CENTER_HORIZONTAL }; fun add(v: View, top: Int = 14) = col.addView(v, k.lp(top = if (col.childCount == 0) 0 else top))
        add(k.row(FrameLayout(this).apply { background = k.pressable(k.shape(withAlpha(-1, 0.12f), 22), 22); isClickable = true; isFocusable = true; contentDescription = "Salir"; setOnClickListener { finish() }; addView(k.icon(R.drawable.ic_back, pal.ink, 22), FrameLayout.LayoutParams(k.dp(22), k.dp(22), Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(k.dp(44), k.dp(44)) }, k.text("Manejar otro equipo", 20, face = Fonts.head).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(14) } }))
        fun wide(v: View) = FrameLayout(this).apply { addView(v, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)) }
        when {
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED -> { add(k.text("Para que este equipo se presente como ratón y teclado, Android pide el permiso de dispositivos cercanos.", 17), 30); add(wide(k.button("Dar permiso", R.drawable.ic_bluetooth, Kit.Btn.MAIN) { requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE), 1) }), 18) }
            l == null || l.state == HidLink.State.OFF -> add(k.text("Preparando el Bluetooth…", 18, pal.soft).apply { gravity = Gravity.CENTER }, 60)
            l.state == HidLink.State.FAILED -> { add(k.icon(R.drawable.ic_bluetooth, pal.warn, 44).let { wide(it) }, 40); add(k.text(l.why, 18).apply { gravity = Gravity.CENTER }, 16); add(wide(k.button("Abrir Bluetooth", R.drawable.ic_bluetooth) { startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)) }), 18) }
            l.state == HidLink.State.CALLING -> { add(k.text("Llamando a ${l.device?.name ?: "ese equipo"}…", 22, face = Fonts.head).apply { gravity = Gravity.CENTER }, 60); add(wide(k.button("Cancelar") { l.hang(); draw() }), 20) }
            l.state == HidLink.State.ON -> { playing(l, col); root.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFillViewport = true; addView(col) }, FrameLayout.LayoutParams(-1, -1)); return }
            else -> {
                add(k.text("Tu control mueve el cursor de tu iPhone, tablet, tele o computadora. Al otro equipo no se le instala nada.", 16.5, pal.soft), 18); if (l.why.isNotEmpty()) add(k.panel(k.missing(l.why)))
                val known = l.known(); if (known.isNotEmpty()) { add(k.text("Equipos vinculados", 17, face = Fonts.bold), 24); add(k.panel(*known.map { d -> k.link(d.name ?: "Equipo", null, when (d.bluetoothClass?.majorDeviceClass) { 0x100 -> R.drawable.ic_laptop; 0x200 -> R.drawable.ic_phone; else -> R.drawable.ic_monitor }) { guess(d.name.orEmpty(), d.bluetoothClass?.majorDeviceClass ?: 0); l.call(d); draw() } }.toTypedArray()), 10) }
                add(k.text(if (known.isEmpty()) "Vincula el primero" else "Vincular otro", 17, face = Fonts.bold), 24)
                add(k.text("Presiona el botón y, en el otro equipo, entra a Bluetooth y escoge “${l.myName}”. Si ya estaban vinculados y no conecta, olvídalo allá y vuelve a vincularlo desde aquí, para que lo reconozca como ratón.", 16), 8)
                add(wide(k.button("Que me encuentren", R.drawable.ic_find, Kit.Btn.MAIN) { runCatching { startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 180)) }.onFailure { Report.note("Hacerse visible: $it") } }), 14)
                add(k.panel(k.row(k.icon(R.drawable.ic_info, pal.accentText, 24), k.text("En iPhone y iPad el cursor aparece con AssistiveTouch: Ajustes, Accesibilidad, Tocar, AssistiveTouch.", 15.5).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(14) } }).apply { setPadding(k.dp(18), k.dp(15), k.dp(18), k.dp(15)) }), 20)
            }
        }
        root.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(col) }, FrameLayout.LayoutParams(-1, -1))
    }
    private fun guess(n: String, major: Int) { val s = n.lowercase(); kind = if ("iphone" in s || "ipad" in s) FarKind.APPLE else if (major == 0x100 || "mac" in s || "pc" in s || "laptop" in s) FarKind.PC else if (major == 0x200 || "tv" in s || "tab" in s || "galaxy" in s) FarKind.DROID else kind }
    private fun playing(l: HidLink, col: LinearLayout) {
        val pal = k.pal; fun add(v: View, top: Int = 14) = col.addView(v, k.lp(top = top))
        val pad = PadPicture(this, pal); art = pad
        add(FrameLayout(this).apply { addView(pad, FrameLayout.LayoutParams(-1, k.dp(if (resources.configuration.screenHeightDp < 560) 150 else 230), Gravity.CENTER)) }, 8)
        add(k.text("Manejando ${l.device?.name ?: "el otro equipo"}", 23, face = Fonts.head).apply { gravity = Gravity.CENTER }, 10)
        add(FrameLayout(this).apply { addView(k.choices(FarKind.values().toList(), kind, { it.title }) { kind = it; draw() }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)) }, 14)
        fun way(keys: List<String>, s: String) = k.row(KeysView(this, pal, keys), k.text(s, 15.5).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(14) } }).apply { setPadding(k.dp(18), k.dp(9), k.dp(18), k.dp(9)) }
        val swap = Prefs.swapSticks; add(Grid(this, k.dp(300), k.dp(10), 2).apply {
            addView(k.panel(way(listOf(if (swap) "L3" else "R3"), "Mover el cursor"), way(listOf(if (swap) "R3" else "L3"), "Deslizar"), way(listOf("A"), "Clic, déjalo para arrastrar"), way(listOf("X"), "Clic derecho"), way(listOf("B"), "Atrás"), way(listOf("Y"), if (kind == FarKind.PC) "Menú de inicio" else "Inicio")))
            addView(k.panel(way(listOf("LB"), "Bajar volumen"), way(listOf("RB"), "Subir volumen"), way(listOf("LT"), "Cursor lento"), way(listOf("RT"), "Cursor rápido"), way(listOf("SELECT"), "Cambiar de app"), way(listOf("START"), "Escribir desde aquí"))) }, 16)
        add(k.panel(k.slider("Velocidad del cursor", 0.3f, 3f, Prefs.farSpeed, ::pct) { Prefs.farSpeed = it }, k.slider("Velocidad al deslizar", 0.3f, 3f, Prefs.farScroll, ::pct) { Prefs.farScroll = it }), 14)
        add(Flow(this, k.dp(10), true).apply { addView(k.button("Escribir", R.drawable.ic_keyboard, Kit.Btn.MAIN) { write() }); addView(k.button("Pausa o sigue", R.drawable.ic_play) { l.media(0xCD) }); addView(k.button("Soltarlo", R.drawable.ic_close) { l.hang() }) }, 18)
        add(k.note("No cierres esta pantalla: Android corta la conexión al salir de ella.").apply { gravity = Gravity.CENTER }, 14)
    }
    /** Lo que se escribe aquí, letra por letra en el otro equipo. */
    private fun write() {
        if (typing) return; val l = link ?: return; typing = true; hook(); val pal = k.pal; lateinit var over: FrameLayout; val say = k.note("")
        val box = android.widget.EditText(this).apply { hint = "Escribe o pega el texto"; setHintTextColor(pal.soft); setTextColor(pal.ink); typeface = Fonts.medium; textSize = 18f; background = k.shape(pal.raised, 18); setPadding(k.dp(18), k.dp(16), k.dp(18), k.dp(16)); minLines = 2; maxLines = 6; gravity = Gravity.TOP }
        fun close() { typing = false; root.removeView(over); hook(); getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(root.windowToken, 0); PadService.instance?.clearTop() }
        fun send(enter: Boolean) { val t = box.text.toString() + if (enter) "\n" else ""; if (t.isEmpty()) return; val miss = l.type(t, Prefs.farSpanish); box.setText(""); say.text = if (miss.isEmpty()) "Mandado" else "Ese teclado no puede escribir: ${miss.toSet().joinToString(" ")}" }
        val panel = k.col(k.text("Escribir en el otro equipo", 20, face = Fonts.head)).apply { background = k.shape(pal.bg, 28); setPadding(k.dp(20), k.dp(20), k.dp(20), k.dp(18)); isClickable = true; addView(box, k.lp(top = 14)); addView(k.choices(listOf(true, false), Prefs.farSpanish, { if (it) "Su teclado está en español" else "Está en inglés" }) { Prefs.farSpanish = it }, k.lp(top = 12)); addView(say, k.lp(top = 10)); addView(Flow(this@FarPad, k.dp(8)).apply { addView(k.button("Mandar", R.drawable.ic_check, Kit.Btn.MAIN) { send(false) }); addView(k.button("Mandar y Enter") { send(true) }); addView(k.button("Borrar") { l.tap(0x2A) }); addView(k.button("Cerrar") { close() }) }, k.lp(top = 12)) }
        over = FrameLayout(this).apply { setBackgroundColor(0xB0060A20.toInt()); isClickable = true; setOnClickListener { close() }; addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { val m = k.dp(12); setMargins(m, m, m, m) }) }; root.addView(over, FrameLayout.LayoutParams(-1, -1)); box.requestFocus()
    }
    @Deprecated("Deprecated in Java") override fun onBackPressed() { if (typing) { typing = false; draw() } else @Suppress("DEPRECATION") super.onBackPressed() }

    // ---- Control
    private val down = HashSet<PadButton>()
    /** Regresa verdadero si el botón era para el otro equipo. Sin conexión, el control sigue moviendo esta pantalla. */
    private val far get() = link?.state == HidLink.State.ON && !typing
    private fun hook() { val on = far && visible; if (on == (Pad.onRawKey != null)) return; if (on) { Pad.onRawKey = ::key; Pad.onRawMotion = ::motion; PadService.instance?.tuck(); tick() } else { Pad.onRawKey = null; Pad.onRawMotion = null; down.clear(); Pad.pressed.clear() } }
    private fun key(e: KeyEvent) {
        val b = Pad.buttonOf(e) ?: run { if (Pad.dpadKey(e.keyCode, e.action == KeyEvent.ACTION_DOWN)) hat(); return }; val on = e.action == KeyEvent.ACTION_DOWN; if (e.repeatCount > 0) return; if (on) { down.add(b); Pad.pressed.add(b) } else { down.remove(b); Pad.pressed.remove(b) }; Pad.notifyChange(); val l = link ?: return
        if (!far) return
        when (b) {
            PadButton.A -> l.button(1, on); PadButton.X -> l.button(2, on); PadButton.R3 -> l.button(4, on)
            PadButton.B -> if (on) when (kind) { FarKind.APPLE -> l.tap(0x2F, 8); FarKind.DROID -> l.media(0x224); FarKind.PC -> l.tap(0x50, 4) }
            PadButton.Y -> if (on) when (kind) { FarKind.APPLE -> l.tap(0x0B, 8); FarKind.DROID -> l.media(0x223); FarKind.PC -> l.tap(0, 8) }
            PadButton.LB -> if (on) l.media(0xEA); PadButton.RB -> if (on) l.media(0xE9); PadButton.L3 -> if (on) l.media(0xCD)
            PadButton.SELECT -> if (on) l.tap(0x2B, if (kind == FarKind.APPLE) 8 else 4); PadButton.START -> if (on) write(); else -> {}
        }; if (on) PadService.instance?.buzz(com.lalocf.padcursor.core.Feel.CLICK)
    }
    private var hx = 0; private var hy = 0; private var hatAt = 0L
    private fun hat() { if (Pad.hatX == hx && Pad.hatY == hy) return; hx = Pad.hatX; hy = Pad.hatY; hatAt = SystemClock.uptimeMillis() + 380; arrow() }
    private fun arrow() { if (!far) return; val c = if (hx < 0) 0x50 else if (hx > 0) 0x4F else if (hy < 0) 0x52 else if (hy > 0) 0x51 else return; link?.tap(c) }
    private fun motion(e: MotionEvent) { Pad.readMotion(e); Pad.notifyChange(); hat(); tick() }
    private fun tick() { if (!frames && visible) { frames = true; last = 0L; Choreographer.getInstance().postFrameCallback(this) } }
    private var last = 0L; private var sx = 0f; private var sy = 0f
    override fun doFrame(ns: Long) {
        frames = false; if (!visible) return; val dt = if (last == 0L) 0.016f else ((ns - last) / 1e9f).coerceIn(0.001f, 0.05f); last = ns; val l = link
        val swap = Prefs.swapSticks; val px = if (swap) Pad.lx else Pad.rx; val py = if (swap) Pad.ly else Pad.ry; val ox = if (swap) Pad.rx else Pad.lx; val oy = if (swap) Pad.ry else Pad.ly; var on = false
        fun curve(x: Float, y: Float): Float { val m = hypot(x, y); val dz = Prefs.deadzone.coerceAtLeast(0.08f); return if (m <= dz) 0f else ((m - dz) / (1f - dz)).coerceIn(0f, 1f).pow(1.7f) / m }
        if (far && l != null) {
            val a = curve(px, py); val v = 1150f * Prefs.farSpeed * (if (PadButton.LT in down || Pad.lt > 0.4f) 0.3f else if (PadButton.RT in down || Pad.rt > 0.4f) 2f else 1f); sx += (px * a * v - sx) * (dt * 24f).coerceAtMost(1f); sy += (py * a * v - sy) * (dt * 24f).coerceAtMost(1f); val b = curve(ox, oy) * 22f * Prefs.farScroll
            if (hypot(sx, sy) > 1f || b != 0f) { l.mouse(sx * dt, sy * dt, -oy * b * dt * if (Prefs.invertScroll) -1f else 1f, ox * b * dt); on = true }
            val now = SystemClock.uptimeMillis(); if (hx != 0 || hy != 0) { on = true; if (now > hatAt) { hatAt = now + 70; arrow() } }
        }
        if (on) { frames = true; Choreographer.getInstance().postFrameCallback(this) } else last = 0L
    }
    // Sin el servicio, el control le llega directo a la pantalla.
    override fun dispatchKeyEvent(e: KeyEvent): Boolean { if (Pad.isPad(e.device)) Pad.onRawKey?.let { it(e); return true }; return super.dispatchKeyEvent(e) }
    override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean { if (e.isFromSource(android.view.InputDevice.SOURCE_JOYSTICK)) { motion(e); return true }; return super.dispatchGenericMotionEvent(e) }
}
