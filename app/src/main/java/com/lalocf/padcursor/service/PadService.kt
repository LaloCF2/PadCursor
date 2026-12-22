package com.lalocf.padcursor.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.PointF
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.view.Choreographer
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.EditorInfo
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.DpadMode
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadAction
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.core.Screens
import com.lalocf.padcursor.ui.MainActivity
import java.util.EnumSet
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow

/**
 * Corazón de PadCursor. Es un servicio de accesibilidad: Android le entrega los joysticks y botones
 * aunque la app esté cerrada, y le permite tocar la pantalla y escribir.
 */
class PadService : AccessibilityService(), Choreographer.FrameCallback {
    companion object {
        var instance: PadService? = null; private set
        private val listeners = CopyOnWriteArraySet<() -> Unit>()
        fun listen(l: () -> Unit) { listeners.add(l) }
        fun unlisten(l: () -> Unit) { listeners.remove(l) }
        private fun changed() { listeners.forEach { it() } }
        val running get() = instance != null
    }

    private val h = Handler(Looper.getMainLooper())
    var stage: Stage? = null; private set
    lateinit var finder: ElementFinder; private set
    private lateinit var text: TextBridge
    private lateinit var kb: KeyboardController
    private lateinit var finger: VirtualFinger
    private lateinit var scroller: Scroller

    /** App en primer plano que tiene a PadCursor en pausa automática. */
    var autoPausedBy: String? = null; private set
    private var resumedIn: String? = null
    private var foreground = ""
    val active get() = !Prefs.paused && autoPausedBy == null

    private val prefsListener: () -> Unit = { sync(); stage?.applyStyle() }

    // ---------------------------------------------------------------- Vida del servicio
    override fun onServiceConnected() {
        instance = this
        finder = ElementFinder(this); text = TextBridge(this); kb = KeyboardController(this, text)
        finger = VirtualFinger(this).apply { onCancelled = { touchCut() }; onLifted = { if (!waiting) touch = null } }
        scroller = Scroller(finger, finder) { fragile }
        getSystemService(InputManager::class.java).registerInputDeviceListener(deviceListener, h)
        getSystemService(DisplayManager::class.java).registerDisplayListener(displayListener, h)
        Prefs.listen(prefsListener)
        Pad.refreshDevices()
        pickDisplay()
        sync()
        Report.note("Servicio activo. Control: ${Pad.device?.name ?: "ninguno"}")
        changed()
        if (Pad.connected && active) { wake(); toast("PadCursor listo", R.drawable.ic_gamepad) }
    }

    override fun onUnbind(intent: Intent?): Boolean { shutdown(); return super.onUnbind(intent) }
    override fun onDestroy() { shutdown(); super.onDestroy() }
    private fun shutdown() {
        if (instance !== this) return
        instance = null
        Prefs.unlisten(prefsListener)
        getSystemService(InputManager::class.java).unregisterInputDeviceListener(deviceListener)
        getSystemService(DisplayManager::class.java).unregisterDisplayListener(displayListener)
        h.removeCallbacksAndMessages(null)
        kb.close(); stage?.detach(); stage = null
        runCatching { softKeyboardController.showMode = SHOW_MODE_AUTO }
        finder.close(); text.close()
        changed()
    }
    override fun onInterrupt() {}

    /** Ajusta lo que se le pide a Android según el estado: en pausa, el control queda libre para los juegos. */
    private fun sync() {
        val listen = active && Pad.connected
        val want = if (listen) InputDevice.SOURCE_JOYSTICK else 0
        val i = serviceInfo
        if (i != null && i.motionEventSources != want) { i.motionEventSources = want; serviceInfo = i }
        runCatching {
            val mode = if (listen && Prefs.hideSystemKeyboard) SHOW_MODE_HIDDEN else SHOW_MODE_AUTO
            if (softKeyboardController.showMode != mode) softKeyboardController.showMode = mode
        }
        if (!listen) { Pad.reset(); held.clear(); releaseAll(); kb.close(); if (stage?.wheel?.open == true) stage?.wheel?.hide(); hideNow() }
    }

    private fun releaseAll() {
        if (finger.busy) finger.up()
        clicking = false; touch = null; onKeys = false; stage?.cursor?.pressed_ = false; slow = false; fast = false; scroller.stop(); vx = 0f; vy = 0f
    }

    private val deviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(id: Int) = devices()
        override fun onInputDeviceRemoved(id: Int) = devices()
        override fun onInputDeviceChanged(id: Int) = devices()
    }
    private fun devices() {
        val had = Pad.connected
        if (Pad.refreshDevices()) {
            Report.note("Control: ${Pad.device?.name ?: "desconectado"}")
            sync(); changed()
            if (Pad.connected && !had && active) { wake(); toast("Control conectado", R.drawable.ic_gamepad) }
            else if (!Pad.connected && had) toast("Control desconectado", R.drawable.ic_gamepad_off)
        }
    }

    // ---------------------------------------------------------------- Pantallas
    private var chosen: Int? = null
    private val repick = Runnable { pickDisplay() }
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) { h.removeCallbacks(repick); h.postDelayed(repick, 700) }
        override fun onDisplayRemoved(id: Int) { if (chosen == id) chosen = null; if (stage?.display?.displayId == id) { kb.close(); stage?.detach(); stage = null }; h.removeCallbacks(repick); h.postDelayed(repick, 200) }
        override fun onDisplayChanged(id: Int) { h.removeCallbacks(repick); h.postDelayed(repick, 700) }
    }

    private fun pickDisplay() {
        val all = Screens.all(this)
        val target = all.firstOrNull { it.displayId == chosen }
            ?: (if (Prefs.preferExternal) all.firstOrNull { it.displayId != Display.DEFAULT_DISPLAY } else null)
            ?: all.first()
        if (stage?.display?.displayId == target.displayId) { changed(); return }
        if (!switchTo(target) && target.displayId != Display.DEFAULT_DISPLAY) switchTo(all.first { it.displayId == Display.DEFAULT_DISPLAY })
    }

    private fun switchTo(d: Display): Boolean {
        val next = Stage(this, d)
        if (!next.attach()) return false
        kb.close(); if (finger.busy) finger.up(); scroller.stop()
        val first = stage == null
        stage?.detach(); stage = next; finder.invalidate()
        if (Pad.connected && active) { wake(); if (!first) toast("${next.kind.title}: ${next.w} x ${next.h}", R.drawable.ic_screens) }
        changed()
        return true
    }
    fun useDisplay(id: Int) { chosen = id; pickDisplay() }
    fun nextDisplay() {
        val all = Screens.all(this)
        if (all.size < 2) { toast("Solo hay una pantalla", R.drawable.ic_screens); return }
        val i = all.indexOfFirst { it.displayId == stage?.display?.displayId }
        useDisplay(all[(i + 1) % all.size].displayId)
    }

    // ---------------------------------------------------------------- Pausa
    fun togglePause() {
        if (active) { Prefs.paused = true; toast("En pausa. Menú + Ver para seguir", R.drawable.ic_pause) }
        else {
            if (autoPausedBy != null) { resumedIn = autoPausedBy; autoPausedBy = null }
            Prefs.paused = false; sync(); wake(); toast("PadCursor activo", R.drawable.ic_gamepad)
        }
        changed()
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        when (e.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                finder.invalidate()
                val pkg = e.packageName?.toString() ?: return
                if (pkg == foreground || pkg == "com.android.systemui" || pkg == "android" || pkg == packageName && e.className != MainActivity::class.java.name) return
                if (pkg != packageName && pkg !in homes() && packageManager.getLaunchIntentForPackage(pkg) == null) return
                foreground = pkg
                if (resumedIn != pkg) resumedIn = null
                val pause = shouldPause(pkg) && resumedIn != pkg
                if (pause && autoPausedBy == null) {
                    autoPausedBy = pkg
                    if (!Prefs.paused && Pad.connected) toast("En pausa: ${appName(pkg)}", R.drawable.ic_pause)
                    sync(); changed()
                } else if (!pause && autoPausedBy != null) { autoPausedBy = null; sync(); if (active && Pad.connected) wake(); changed() }
            }
            AccessibilityEvent.TYPE_WINDOWS_CHANGED, AccessibilityEvent.TYPE_VIEW_SCROLLED -> finder.invalidate()
        }
    }
    /** Pantallas de inicio (la del teléfono y la de DeX): no cuentan como apps normales, pero sí terminan una pausa. */
    private fun homes() = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0).map { it.activityInfo.packageName }
    private fun appName(pkg: String) = runCatching { packageManager.getApplicationInfo(pkg, 0).loadLabel(packageManager).toString() }.getOrDefault(pkg)
    private fun shouldPause(pkg: String): Boolean {
        if (pkg in Prefs.pausedApps) return true
        if (!Prefs.pauseInGames || pkg in Prefs.allowedGames) return false
        return runCatching { packageManager.getApplicationInfo(pkg, 0).category == ApplicationInfo.CATEGORY_GAME }.getOrDefault(false)
    }

    // ---------------------------------------------------------------- Texto
    override fun onCreateInputMethod(): InputMethod = object : InputMethod(this) {
        override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
            super.onStartInput(attribute, restarting)
            h.post { fieldStarted(attribute) }
        }
    }
    private fun fieldStarted(a: EditorInfo) {
        if (instance !== this) return
        if (kb.open) { if (a.inputType != 0) kb.onField(); return }
        // Solo se abre si el campo se activó con un clic del control.
        if (a.inputType != 0 && a.packageName != "com.android.systemui" && active && Prefs.autoKeyboard && SystemClock.uptimeMillis() - lastClick < 1500) openKeyboard()
    }
    fun openKeyboard() { if (stage?.wheel?.open == true) stage?.wheel?.hide(); if (kb.open()) { scroller.stop(); wake(); nav.clear() } }
    fun closeKeyboard() { kb.close(); lastClick = 0 }

    // ---------------------------------------------------------------- Botones
    private val held: EnumSet<PadButton> = EnumSet.noneOf(PadButton::class.java)

    override fun onKeyEvent(e: KeyEvent): Boolean {
        if (!Pad.isPad(e.device)) return false
        val down = e.action == KeyEvent.ACTION_DOWN
        if (Pad.dpadKey(e.keyCode, down)) { if (!active) return false; wake(); Pad.notifyChange(); return true }
        val b = Pad.buttonOf(e.keyCode) ?: return false
        if ((b == PadButton.LT || b == PadButton.RT) && Pad.hasTriggerAxes(e.device)) return active
        if (down && e.repeatCount > 0) return active
        val was = active
        button(b, down)
        return was
    }

    override fun onMotionEvent(e: MotionEvent) {
        if (!e.isFromSource(InputDevice.SOURCE_JOYSTICK) || !active) return
        lastMotion = SystemClock.uptimeMillis()
        Pad.readMotion(e)
        trigger(PadButton.LT, Pad.lt); trigger(PadButton.RT, Pad.rt)
        Pad.notifyChange()
        wake()
    }
    private fun trigger(b: PadButton, v: Float) {
        val on = b in held
        if (!on && v > 0.4f) button(b, true) else if (on && v < 0.25f) button(b, false)
    }

    private fun button(b: PadButton, down: Boolean) {
        // Al pausar o seguir, Android reinicia su filtro y puede no avisar cuando se sueltan los botones:
        // por eso solo cuenta soltar lo que aquí se vio presionar.
        val known = if (down) held.add(b) else held.remove(b)
        if (down) Pad.pressed.add(b) else Pad.pressed.remove(b)
        Pad.notifyChange()
        if (down && PadButton.START in held && PadButton.SELECT in held) { togglePause(); held.clear(); Pad.pressed.clear(); Pad.notifyChange(); return }
        if (!active || !known) return
        wake()
        val dual = b == PadButton.START || b == PadButton.SELECT
        if (dual) {
            // Actúan al soltar, para poder usarlos juntos.
            if (!down) { press(b); release(b) }
            return
        }
        if (down) press(b) else release(b)
    }

    private fun press(b: PadButton) {
        val wheel = stage?.wheel ?: return
        when {
            wheel.open -> when (b) {
                PadButton.A -> { val a = wheel.current(); if (a != null) { wheel.hide(); buzz(); run(a, true); run(a, false) } }
                PadButton.LB -> wheel.turn(-1)
                PadButton.RB -> wheel.turn(1)
                PadButton.B, PadButton.START -> wheel.hide()
                else -> {}
            }
            kb.open -> kb.press(b)
            else -> run(Prefs.action(b), true)
        }
    }
    private fun release(b: PadButton) {
        if (kb.open) { kb.release(b); if (b != PadButton.RT) return }
        val a = Prefs.action(b)
        if (a == PadAction.CLICK || a == PadAction.SLOW || a == PadAction.FAST) run(a, false)
    }

    // ---------------------------------------------------------------- Acciones
    private var slow = false; private var fast = false
    private var clicking = false; private var lastClick = 0L

    /**
     * En Android 14 y 15, cada movimiento del joystick cancela los toques de la app en la pantalla principal
     * (Android 16 lo corrigió y a las pantallas externas no les pasa). Si ocurre, se termina de otra forma:
     * el clic se le pide directo al botón, el arrastre se graba y se repite al soltar, y las listas se
     * desplazan pidiéndoselo a la app.
     */
    private var learnedFragile = false
    private val fragile get() = stage?.display?.displayId == Display.DEFAULT_DISPLAY && (learnedFragile || Build.VERSION.SDK_INT < 36)
    private var lastMotion = 0L

    private class Touch(val display: Int, x: Float, y: Float) {
        val start = SystemClock.uptimeMillis()
        val points = arrayListOf(PointF(x, y))
        var movedAt = 0L; var cutAt = 0L; var released = false
        fun add(x: Float, y: Float) { val l = points.last(); if (hypot(x - l.x, y - l.y) > 3f) { if (movedAt == 0L) movedAt = SystemClock.uptimeMillis(); points.add(PointF(x, y)) } }
        fun travel() = points.maxOf { hypot(it.x - points[0].x, it.y - points[0].y) }
    }
    private var touch: Touch? = null
    private var onKeys = false

    fun clickDown() {
        val s = stage ?: return
        scroller.stop(); glide = null
        clicking = true; s.cursor.pressed_ = true; buzz()
        onKeys = s.keyboardTouch(MotionEvent.ACTION_DOWN)
        if (onKeys) return
        touch = Touch(s.display.displayId, s.screenX, s.screenY)
        finger.down(s.display.displayId, s.screenX, s.screenY)
    }
    fun clickUp() {
        if (!clicking) return
        clicking = false; stage?.cursor?.pressed_ = false
        if (onKeys) { onKeys = false; stage?.keyboardTouch(MotionEvent.ACTION_UP); return }
        lastClick = SystemClock.uptimeMillis(); finder.invalidate()
        val t = touch
        if (t != null && t.cutAt != 0L) finishCut(t) else { t?.released = true; finger.up() }
    }
    private fun dragged() {
        val s = stage ?: return
        if (onKeys) { s.keyboardTouch(MotionEvent.ACTION_MOVE); return }
        val t = touch ?: return
        t.add(s.screenX, s.screenY)
        if (t.cutAt == 0L) finger.move(s.screenX, s.screenY)
    }

    /** Android canceló el toque. */
    private fun touchCut() {
        val now = SystemClock.uptimeMillis()
        if (now - lastMotion < 90 && stage?.display?.displayId == Display.DEFAULT_DISPLAY && !learnedFragile) {
            learnedFragile = true; Report.note("El joystick cancela los toques en esta pantalla: se usa el plan B")
        }
        scroller.cancelled()
        val t = touch ?: return
        t.cutAt = now
        if (t.released) finishCut(t)
    }

    private fun finishCut(t: Touch) {
        touch = null
        val s = stage ?: return
        val hold = ViewConfiguration.getLongPressTimeout()
        if (t.travel() < s.slop) {
            if (t.cutAt - t.start > hold) return   // El clic largo ya había entrado antes del corte
            tapPlanB(t.display, t.points[0], SystemClock.uptimeMillis() - t.start > hold)
        } else {
            val wasHeld = (if (t.movedAt == 0L) 0L else t.movedAt - t.start) > hold
            val ms = (t.points.size * 9L).coerceIn(260, 900)
            whenQuiet { finger.replay(t.display, t.points, if (wasHeld) hold + 150L else 16L, ms) { whenQuiet { finger.replay(t.display, t.points, 16, 260) {} } } }
        }
    }
    private fun tapPlanB(display: Int, p: PointF, long: Boolean, tries: Int = 4) {
        finder.clickAt(display, p.x.toInt(), p.y.toInt(), long) { ok -> if (ok) lastClick = SystemClock.uptimeMillis() else retryTap(display, p, long, tries) }
    }
    private fun retryTap(display: Int, p: PointF, long: Boolean, tries: Int) {
        if (tries > 0) whenQuiet { finger.play(display, VirtualFinger.tap(p.x, p.y, 0, if (long) ViewConfiguration.getLongPressTimeout() + 200L else 30L)) { retryTap(display, p, long, tries - 1) } }
    }
    /** Espera a que el joystick se quede quieto un instante (con límite). */
    private fun whenQuiet(limit: Long = SystemClock.uptimeMillis() + 1200, f: () -> Unit) {
        val now = SystemClock.uptimeMillis()
        if (now - lastMotion > 60 || now > limit) f() else h.postDelayed({ whenQuiet(limit, f) }, 20)
    }

    fun run(a: PadAction, down: Boolean) {
        val s = stage ?: return
        when (a) {
            PadAction.CLICK -> { if (down) clickDown() else clickUp(); return }
            PadAction.SLOW -> { slow = down; return }
            PadAction.FAST -> { fast = down; return }
            else -> if (!down) return
        }
        val id = s.display.displayId
        when (a) {
            PadAction.LONG_PRESS -> { flashPress(); finger.play(id, VirtualFinger.tap(s.screenX, s.screenY, 0, ViewConfiguration.getLongPressTimeout() + 200L)) { tapPlanB(id, PointF(s.screenX, s.screenY), true) } }
            PadAction.DOUBLE_CLICK -> { flashPress(); val x = s.screenX; val y = s.screenY; fun twice(n: Int) { finger.play(id, VirtualFinger.tap(x, y, 0, 40), VirtualFinger.tap(x, y, 130, 40)) { if (n > 0) whenQuiet { twice(n - 1) } } }; twice(3) }
            PadAction.CENTER -> glideTo(s.w / 2f, s.h / 2f)
            PadAction.ZOOM_IN -> pinch(0.05f, 0.20f)
            PadAction.ZOOM_OUT -> pinch(0.20f, 0.05f)
            PadAction.KEYBOARD -> openKeyboard()
            PadAction.COPY -> { text.menu(android.R.id.copy); toast("Copiado", R.drawable.ic_copy) }
            PadAction.PASTE -> text.menu(android.R.id.paste)
            PadAction.BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
            PadAction.HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
            PadAction.RECENTS -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            PadAction.NOTIFICATIONS -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            PadAction.QUICK_SETTINGS -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
            PadAction.ALL_APPS -> performGlobalAction(GLOBAL_ACTION_ACCESSIBILITY_ALL_APPS)
            PadAction.SPLIT -> performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
            // Se espera a que la rueda desaparezca para que no salga en la captura.
            PadAction.SCREENSHOT -> { s.cursor.shown = false; h.postDelayed({ performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT) }, 350) }
            PadAction.LOCK -> performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            PadAction.POWER -> performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
            PadAction.VOL_UP -> volume(AudioManager.ADJUST_RAISE)
            PadAction.VOL_DOWN -> volume(AudioManager.ADJUST_LOWER)
            PadAction.MUTE -> volume(AudioManager.ADJUST_TOGGLE_MUTE)
            PadAction.PLAY_PAUSE -> media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            PadAction.NEXT -> media(KeyEvent.KEYCODE_MEDIA_NEXT)
            PadAction.PREVIOUS -> media(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            PadAction.WHEEL -> { scroller.stop(); nav.clear(); s.wheel.show() }
            PadAction.NEXT_DISPLAY -> nextDisplay()
            PadAction.PAUSE -> togglePause()
            PadAction.OPEN_APP -> startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), android.app.ActivityOptions.makeBasic().setLaunchDisplayId(id).toBundle())
            else -> return
        }
        finder.invalidate(); buzz()
    }

    private fun flashPress() { stage?.cursor?.pressed_ = true; h.postDelayed({ if (!clicking) stage?.cursor?.pressed_ = false }, 260) }
    private fun volume(dir: Int) = getSystemService(AudioManager::class.java).adjustSuggestedStreamVolume(dir, AudioManager.STREAM_MUSIC, AudioManager.FLAG_SHOW_UI)
    private fun media(code: Int) {
        val am = getSystemService(AudioManager::class.java)
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code)); am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }
    private fun pinch(from: Float, to: Float) {
        val s = stage ?: return; val m = minOf(s.w, s.h)
        val cx = s.screenX.coerceIn(m * 0.25f, s.w - m * 0.25f); val y = s.screenY
        fun go(n: Int) { finger.play(s.display.displayId, VirtualFinger.line(cx - m * from, y, cx - m * to, y, 260), VirtualFinger.line(cx + m * from, y, cx + m * to, y, 260)) { if (n > 0) whenQuiet { go(n - 1) } } }
        go(3)
    }
    fun toast(msg: String, icon: Int) { stage?.pill(msg, icon) }
    fun buzz() {
        if (!Prefs.vibrate) return
        runCatching { Pad.device?.vibratorManager?.defaultVibrator?.takeIf { it.hasVibrator() }?.vibrate(VibrationEffect.createOneShot(18, 90)) }
    }

    // ---------------------------------------------------------------- Movimiento
    private var framing = false; private var lastFrame = 0L
    private var vx = 0f; private var vy = 0f
    private var glide: FloatArray? = null
    private val dpad = DirRepeater(300, 130, 60)
    private val nav = DirRepeater(260, 105, 60)

    private val hideCursor = Runnable { if (!kb.open && stage?.wheel?.open != true && !clicking) stage?.cursor?.shown = false }
    private val letSleep = Runnable { stage?.keepOn(false) }
    private fun hideNow() { h.removeCallbacks(hideCursor); stage?.cursor?.shown = false; stage?.keepOn(false) }

    /** Hubo actividad en el control: muestra el cursor, evita que se apague la pantalla y arranca la animación. */
    private fun wake() {
        val s = stage ?: return
        s.cursor.shown = true
        s.keepOn(true)
        h.removeCallbacks(letSleep); h.postDelayed(letSleep, 45_000)
        h.removeCallbacks(hideCursor); if (Prefs.hideSeconds > 0) h.postDelayed(hideCursor, Prefs.hideSeconds * 1000L)
        if (!framing) { framing = true; lastFrame = 0; Choreographer.getInstance().postFrameCallback(this) }
    }

    private val v2 = FloatArray(2)
    /** Zona muerta circular y curva: moverlo poquito es preciso, a fondo es rápido. */
    private fun shape(x: Float, y: Float): Boolean {
        val m = hypot(x, y); val dz = Prefs.deadzone
        if (m <= dz) { v2[0] = 0f; v2[1] = 0f; return false }
        val k = ((m - dz) / (1f - dz)).coerceIn(0f, 1f).pow(Prefs.curve) / m
        v2[0] = x * k; v2[1] = y * k
        return true
    }

    override fun doFrame(ns: Long) {
        val s = stage
        if (s == null || !active) { framing = false; return }
        val dt = if (lastFrame == 0L) 0.008f else ((ns - lastFrame) / 1e9f).coerceIn(0.001f, 0.05f)
        lastFrame = ns
        val now = SystemClock.uptimeMillis()
        var moving = false
        val swap = Prefs.swapSticks
        val px = if (swap) Pad.lx else Pad.rx; val py = if (swap) Pad.ly else Pad.ry
        val ox = if (swap) Pad.rx else Pad.lx; val oy = if (swap) Pad.ry else Pad.ly

        if (s.wheel.open) {
            val usePointer = hypot(px, py) > hypot(ox, oy)
            if (s.wheel.aim(if (usePointer) px else ox, if (usePointer) py else oy)) buzz()
            dpad.update(Pad.hatX, Pad.hatY, now) { x, y -> s.wheel.step(if (x != 0) x else y) }
            moving = hypot(px, py) > 0.3f || hypot(ox, oy) > 0.3f || dpad.active
        } else {
            // Cursor
            val on = shape(px, py)
            val max = minOf(s.w, s.h) * 1.55f * Prefs.speed(s.kind) * (if (slow) 0.3f else 1f) * (if (fast) 2.1f else 1f)
            val tx = v2[0] * max; val ty = v2[1] * max
            val k = if (Prefs.smooth) 1f - Math.exp((-dt * (if (on) 22f else 38f)).toDouble()).toFloat() else 1f
            vx += (tx - vx) * k; vy += (ty - vy) * k
            if (on) glide = null
            if (abs(vx) + abs(vy) > 2f) { s.moveTo(s.x + vx * dt, s.y + vy * dt); moving = true } else { vx = 0f; vy = 0f }
            glide?.let { g ->
                val f = 1f - Math.exp((-dt * 24f).toDouble()).toFloat()
                s.moveTo(s.x + (g[0] - s.x) * f, s.y + (g[1] - s.y) * f)
                if (hypot(g[0] - s.x, g[1] - s.y) < 1f) { s.moveTo(g[0], g[1]); glide = null }
                moving = true
            }
            if (clicking && moving) dragged()

            if (kb.open) {
                // El otro joystick y la cruceta recorren las teclas.
                var x = 0; var y = 0
                if (hypot(ox, oy) > 0.5f) { if (abs(ox) > abs(oy)) x = if (ox > 0) 1 else -1 else y = if (oy > 0) 1 else -1 }
                if (Pad.hatX != 0 || Pad.hatY != 0) { x = Pad.hatX; y = if (x != 0) 0 else Pad.hatY }
                nav.update(x, y, now) { a, b -> kb.step(a, b) }
                if (nav.active) moving = true
            } else {
                var scx = 0f; var scy = 0f
                if (shape(ox, oy)) { scx = v2[0]; scy = v2[1] }
                when (Prefs.dpad) {
                    DpadMode.SCROLL -> if (Pad.hatX != 0 || Pad.hatY != 0) { scx = Pad.hatX * 0.55f; scy = Pad.hatY * 0.55f }
                    DpadMode.JUMP -> { dpad.update(Pad.hatX, if (Pad.hatX != 0) 0 else Pad.hatY, now) { x, y -> jump(x, y) }; if (dpad.active) moving = true }
                    DpadMode.NUDGE -> { dpad.update(Pad.hatX, Pad.hatY, now) { x, y -> glide = null; s.moveTo(s.x + x * 6f * s.unit, s.y + y * 6f * s.unit); if (clicking) dragged() }; if (dpad.active) moving = true }
                }
                if (scroller.frame(s, scx, scy, dt, clicking)) moving = true
            }
        }
        if (moving) wake()
        if (moving || scroller.active) Choreographer.getInstance().postFrameCallback(this) else framing = false
    }

    private fun glideTo(x: Float, y: Float) { glide = floatArrayOf(x, y); wake() }
    private fun jump(dx: Int, dy: Int) {
        val s = stage ?: return
        val g = glide
        val ox = s.screenX - s.x; val oy = s.screenY - s.y
        val fx = ((g?.get(0) ?: s.x) + ox).toInt(); val fy = ((g?.get(1) ?: s.y) + oy).toInt()
        finder.jump(s.display.displayId, fx, fy, dx, dy) { p ->
            if (stage !== s) return@jump
            if (p != null) { glideTo(p.x - ox, p.y - oy); buzz() }
            else glideTo((s.x + dx * s.w * 0.12f).coerceIn(0f, s.w - 1f), (s.y + dy * s.h * 0.12f).coerceIn(0f, s.h - 1f))
        }
    }
}

/** Desplaza listas y páginas arrastrando el dedo virtual desde donde está el cursor. */
class Scroller(private val finger: VirtualFinger, private val finder: ElementFinder, private val fragile: () -> Boolean) {
    var active = false; private set
    private var px = 0f; private var py = 0f
    private var horizontal = false
    private var waitUntil = 0L
    private val safe = Rect()

    private var nextPage = 0L; private var asking = false
    /** Plan B: se le pide a la lista que avance; mientras más se incline el joystick, más seguido. */
    private fun byPages(s: Stage, x: Float, y: Float, now: Long) {
        if (asking || now < nextPage) return
        val side = abs(x) > abs(y); val v = (if (side) x else y) * if (Prefs.invertScroll) -1f else 1f
        val d = if (v > 0) 1 else -1; val force = abs(v).coerceIn(0f, 1f)
        nextPage = now + ((760f - 480f * force) / Prefs.scrollSpeed).toLong(); asking = true
        val sx = s.screenX; val sy = s.screenY
        finder.scrollAt(s.display.displayId, sx.toInt(), sy.toInt(), if (side) d else 0, if (side) 0 else d) { ok ->
            asking = false
            if (!ok && !finger.busy) {
                // Sin lista que responda (mapas, lienzos): un deslizamiento corto.
                val len = minOf(s.w, s.h) * 0.3f * -d; val m = minOf(s.w, s.h) * 0.12f
                val a = if (side) sx.coerceIn(m + maxOf(0f, -len), s.w - m - maxOf(0f, len)) else sx; val b = if (side) sy else sy.coerceIn(m + maxOf(0f, -len), s.h - m - maxOf(0f, len))
                finger.play(s.display.displayId, VirtualFinger.line(a, b, if (side) a + len else a, if (side) b else b + len, 140))
            }
        }
    }

    fun stop() { if (active) { active = false; finger.up() } }
    fun cancelled() { active = false; waitUntil = SystemClock.uptimeMillis() + 120 }

    /** Regresa true mientras el joystick esté pidiendo desplazar. */
    fun frame(s: Stage, x: Float, y: Float, dt: Float, blocked: Boolean): Boolean {
        val want = abs(x) + abs(y) > 0.01f
        if (blocked) { if (active) active = false; return want }
        if (!want) { stop(); return false }
        val now = SystemClock.uptimeMillis()
        val dir = if (Prefs.invertScroll) 1f else -1f
        if (fragile()) { if (active) stop(); byPages(s, x, y, now); return true }
        if (!active) {
            if (finger.busy || now < waitUntil) return true
            horizontal = abs(x) > abs(y)
            // Se dejan libres las orillas para no activar los gestos de Android.
            safe.set((s.w * 0.05f).toInt(), (s.h * 0.09f).toInt(), (s.w * 0.95f).toInt(), (s.h * 0.91f).toInt())
            px = s.x.coerceIn(safe.left.toFloat(), safe.right.toFloat()); py = s.y.coerceIn(safe.top.toFloat(), safe.bottom.toFloat())
            // Si ya no hay espacio hacia donde va a arrastrar, empieza más adentro.
            val d = (if (horizontal) x else y) * dir
            if (horizontal) { if (d < 0 && px < s.w * 0.35f) px = s.w * 0.6f else if (d > 0 && px > s.w * 0.65f) px = s.w * 0.4f }
            else { if (d < 0 && py < s.h * 0.35f) py = s.h * 0.55f else if (d > 0 && py > s.h * 0.65f) py = s.h * 0.45f }
            val ox = s.screenX - s.x; val oy = s.screenY - s.y
            finger.down(s.display.displayId, px + ox, py + oy); active = true
            val slop = s.slop * 1.3f * Math.signum(d)
            if (horizontal) px += slop else py += slop
            return true
        }
        val v = minOf(s.w, s.h) * 1.5f * Prefs.scrollSpeed * dir * dt
        if (horizontal) px += x * v else py += y * v
        val ox = s.screenX - s.x; val oy = s.screenY - s.y
        if (!safe.contains(px.toInt(), py.toInt())) {
            // Llegó a la orilla: levanta el dedo y vuelve a empezar.
            px = px.coerceIn(safe.left.toFloat(), safe.right - 1f); py = py.coerceIn(safe.top.toFloat(), safe.bottom - 1f)
            finger.move(px + ox, py + oy); stop()
            return true
        }
        finger.move(px + ox, py + oy)
        return true
    }
}
