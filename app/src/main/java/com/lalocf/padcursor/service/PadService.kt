package com.lalocf.padcursor.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.app.ActivityOptions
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
import android.view.Choreographer
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.EditorInfo
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Apps
import com.lalocf.padcursor.core.Bind
import com.lalocf.padcursor.core.Dir
import com.lalocf.padcursor.core.DpadMode
import com.lalocf.padcursor.core.Feel
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadAction
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.PadUse
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.core.Screens
import com.lalocf.padcursor.ui.MainActivity
import java.util.EnumMap
import java.util.EnumSet
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow

/**
 * Corazón de PadCursor. Es un servicio de accesibilidad: Android le entrega los joysticks y botones
 * aunque la app esté cerrada, y le permite tocar la pantalla y escribir.
 *
 * Tiene tres estados: activo (el control es el mouse), en juego (el control es del juego, pero quedan los
 * atajos y el teclado) y en pausa.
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
    lateinit var extras: PadExtras; private set
    private lateinit var text: TextBridge
    private lateinit var kb: KeyboardController
    private lateinit var finger: VirtualFinger
    private lateinit var scroller: Scroller

    /** Juego o app en primer plano que tiene el control para sí. */
    var autoPausedBy: String? = null; private set
    /** Se está escribiendo dentro de un juego: PadCursor toma el control solo mientras el teclado esté abierto. */
    var typingInGame = false; private set
    private var resumedIn: String? = null
    var foreground = ""; private set
    val active get() = !Prefs.paused && (autoPausedBy == null || typingInGame)
    val inGame get() = !Prefs.paused && autoPausedBy != null

    private var appSpeed = 1f
    private var dpadMode = DpadMode.JUMP
    private var atHome = false
    private fun appRules() {
        appSpeed = Prefs.appSpeed(foreground)
        val m = Prefs.appDpad(foreground) ?: Prefs.dpad
        dpadMode = if (m == DpadMode.APPS && atHome) DpadMode.JUMP else m
    }

    private val prefsListener: () -> Unit = { appRules(); sync(); stage?.applyStyle(); extras.refresh(false) }

    // ---------------------------------------------------------------- Vida del servicio
    override fun onServiceConnected() {
        instance = this
        finder = ElementFinder(this); text = TextBridge(this); extras = PadExtras(this); kb = KeyboardController(this, text)
        finger = VirtualFinger(this).apply { onCancelled = { touchCut() }; onLifted = { if (!waiting) touch = null } }
        scroller = Scroller(finger, finder) { fragile }
        getSystemService(InputManager::class.java).registerInputDeviceListener(deviceListener, h)
        getSystemService(DisplayManager::class.java).registerDisplayListener(displayListener, h)
        Prefs.listen(prefsListener)
        Pad.refreshDevices(); appRules()
        pickDisplay()
        sync(); extras.refresh(true)
        Report.note("Servicio activo. Control: ${Pad.device?.name ?: "ninguno"}, ${Pad.detectedKind}")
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
        kb.close(); extras.close(); stage?.detach(); stage = null
        runCatching { softKeyboardController.showMode = SHOW_MODE_AUTO }
        finder.close(); text.close()
        changed()
    }
    override fun onInterrupt() {}

    /** Ajusta lo que se le pide a Android según el estado: en juego o en pausa, el control queda libre. */
    private fun sync() {
        val listen = active && Pad.connected
        // El pad táctil de PlayStation llega como mouse. Solo se toma si no hay un mouse de verdad conectado.
        val pad = listen && Prefs.padUse == PadUse.CURSOR && Pad.hasTouchpad && !otherMouse && !Pad.realMouse()
        val want = (if (listen) InputDevice.SOURCE_JOYSTICK else 0) or (if (pad) InputDevice.SOURCE_MOUSE else 0)
        val i = serviceInfo
        if (i != null && i.motionEventSources != want) { i.motionEventSources = want; serviceInfo = i }
        runCatching {
            val mode = if (listen && Prefs.hideSystemKeyboard) SHOW_MODE_HIDDEN else SHOW_MODE_AUTO
            if (softKeyboardController.showMode != mode) softKeyboardController.showMode = mode
        }
        extras.gyro()
        if (!listen) {
            Pad.reset(); held.clear(); releaseAll(); kb.close()
            stage?.let { if (it.wheel.open) it.wheel.hide(); if (it.switcher.open) it.switcher.hide() }
            hideNow()
        }
    }

    private fun releaseAll() {
        if (finger.busy) finger.up()
        holds.values.forEach { h.removeCallbacks(it) }; holds.clear(); started.clear(); extras.gyroHeld = false
        clicking = false; touch = null; onKeys = false; stage?.cursor?.pressed_ = false; slow = false; fast = false; scroller.stop(); vx = 0f; vy = 0f; padDown = 0
    }

    private val deviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(id: Int) = devices()
        override fun onInputDeviceRemoved(id: Int) = devices()
        override fun onInputDeviceChanged(id: Int) = devices()
    }
    private fun devices() {
        val had = Pad.connected
        otherMouse = false
        if (Pad.refreshDevices()) {
            Report.note("Control: ${Pad.device?.name ?: "desconectado"}, ${Pad.detectedKind}. ${Pad.abilities()}")
            sync(); extras.refresh(true); changed()
            if (Pad.connected && !had && active) {
                wake()
                // La batería tarda un momento en llegar.
                h.postDelayed({ if (Pad.connected) { Pad.readBattery(); toast("${Pad.kind.title} conectado" + (Pad.batteryText?.let { ", $it" } ?: ""), R.drawable.ic_gamepad); buzz(Feel.ALERT) } }, 700)
            } else if (!Pad.connected && had) toast("Control desconectado", R.drawable.ic_gamepad_off)
        } else { sync(); extras.refresh(false) }
    }
    /** Cambió algo del control que se muestra en la app (batería, luz). */
    fun stateChanged() = changed()
    /** El asistente cambió el mapa de botones. */
    fun remapped() { Pad.remapped(); Pad.reset(); held.clear() }

    // ---------------------------------------------------------------- Pantallas
    private var chosen: Int? = null
    private val repick = Runnable { pickDisplay() }
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) { h.removeCallbacks(repick); h.postDelayed(repick, 700) }
        override fun onDisplayRemoved(id: Int) { if (chosen == id) chosen = null; if (stage?.display?.displayId == id) { closeKeyboard(); stage?.detach(); stage = null }; h.removeCallbacks(repick); h.postDelayed(repick, 200) }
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
        closeKeyboard(); if (finger.busy) finger.up(); scroller.stop()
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

    // ---------------------------------------------------------------- Pausa y juegos
    fun togglePause() {
        if (active && !typingInGame) { Prefs.paused = true; toast("En pausa. ${Pad.kind.pauseCombo} para seguir", R.drawable.ic_pause) }
        else {
            if (typingInGame) { closeKeyboard(); return }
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
                val home = pkg in homes()
                if (pkg != packageName && !home && Apps.launch(this, pkg) == null) return
                foreground = pkg; atHome = home; appRules()
                if (!home) { recent.remove(pkg); recent.add(0, pkg); while (recent.size > 14) recent.removeAt(recent.size - 1); Prefs.recent = recent }
                if (resumedIn != pkg) resumedIn = null
                val game = belongsToGame(pkg) && resumedIn != pkg
                if (game && autoPausedBy != pkg) {
                    if (typingInGame) closeKeyboard()
                    autoPausedBy = pkg
                    if (!Prefs.paused && Pad.connected) toast(if (Prefs.gameShortcuts) "A jugar. ${Pad.kind.label(PadButton.SELECT)} + ${Pad.kind.name(PadButton.Y)}: teclado" else "A jugar: ${Apps.name(this, pkg)}", R.drawable.ic_gamepad)
                    sync(); changed()
                } else if (!game && autoPausedBy != null) { if (typingInGame) closeKeyboard(); autoPausedBy = null; sync(); if (active && Pad.connected) wake(); changed() }
            }
            AccessibilityEvent.TYPE_WINDOWS_CHANGED, AccessibilityEvent.TYPE_VIEW_SCROLLED -> finder.invalidate()
        }
    }
    /** Pantallas de inicio (la del teléfono y la de DeX): no cuentan como apps normales, pero sí terminan un juego. */
    private fun homes() = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0).map { it.activityInfo.packageName }
    private fun belongsToGame(pkg: String): Boolean {
        if (pkg in Prefs.pausedApps) return true
        if (!Prefs.pauseInGames || pkg in Prefs.allowedGames) return false
        return runCatching { packageManager.getApplicationInfo(pkg, 0).category == ApplicationInfo.CATEGORY_GAME }.getOrDefault(false)
    }

    // ---------------------------------------------------------------- Cambiar de app
    private val recent = ArrayList<String>()
    private var launchable: List<String> = emptyList()
    private var switchBy: PadButton? = null; private var switchMoved = false
    private val autoSwitch = Runnable { commitSwitch() }

    private fun switchList(): List<String> {
        if (recent.isEmpty()) recent.addAll(Prefs.recent)
        if (launchable.isEmpty()) launchable = Apps.all(this).map { it.packageName }.filter { it != packageName }
        val base = (recent.filter { Apps.launch(this, it) != null } + Prefs.pinned).distinct()
        return if (base.size >= 6) base.take(12) else (base + launchable).distinct().take(8)
    }
    /** dir: 0 = abrir y esperar; 1 o -1 = abrir ya movido (cruceta en modo apps) y entrar solo. */
    private fun openSwitcher(dir: Int) {
        val s = stage ?: return
        if (s.switcher.open) { moveSwitch(if (dir == 0) 1 else dir); return }
        scroller.stop(); nav.clear()
        val l = switchList(); val here = if (l.firstOrNull() == foreground && !atHome) 1 else 0
        s.switcher.show(l, if (dir < 0) l.size - 1 else here.coerceAtMost(l.size))
        switchBy = if (dir == 0) pressing else null; switchMoved = false
        if (dir != 0) { h.removeCallbacks(autoSwitch); h.postDelayed(autoSwitch, 900) }
        buzz(Feel.MOVE); wake()
    }
    private fun moveSwitch(d: Int) {
        stage?.switcher?.step(d); switchMoved = true; buzz(Feel.MOVE)
        h.removeCallbacks(autoSwitch); if (switchBy == null && dpadMode == DpadMode.APPS) h.postDelayed(autoSwitch, 900)
    }
    private fun commitSwitch() {
        h.removeCallbacks(autoSwitch)
        val v = stage?.switcher?.takeIf { it.open } ?: return
        val app = v.current; v.hide(); buzz()
        if (app == null) performGlobalAction(GLOBAL_ACTION_RECENTS) else launchApp(app)
    }
    private fun cancelSwitch() { h.removeCallbacks(autoSwitch); stage?.switcher?.hide() }
    fun launchApp(pkg: String) {
        Report.note("Abrir $pkg")
        val i = Apps.launch(this, pkg) ?: run { toast("No se pudo abrir esa app", R.drawable.ic_info); return }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val o = ActivityOptions.makeBasic().setLaunchDisplayId(stage?.display?.displayId ?: 0).toBundle()
        runCatching { startActivity(i, o) }.onFailure { runCatching { startActivity(i) }.onFailure { e -> Report.note("Abrir $pkg: $e") } }
    }
    private fun lastApp() {
        val l = switchList(); val here = l.firstOrNull() == foreground && !atHome
        l.getOrNull(if (here) 1 else 0)?.let { launchApp(it) }
    }

    // ---------------------------------------------------------------- Texto
    override fun onCreateInputMethod(): InputMethod = object : InputMethod(this) {
        override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
            super.onStartInput(attribute, restarting)
            h.post { fieldStarted(attribute, restarting) }
        }
        override fun onFinishInput() {
            super.onFinishInput()
            // El juego cerró su cuadro de texto: se le regresa el control.
            h.postDelayed({ if (typingInGame && !text.ready) closeKeyboard() }, 450)
        }
    }
    private fun fieldStarted(a: EditorInfo, restarting: Boolean) {
        if (instance !== this) return
        if (kb.open) { if (a.inputType != 0) kb.onField(); return }
        if (a.inputType == 0 || a.packageName == "com.android.systemui" || !Pad.connected) return
        val now = SystemClock.uptimeMillis()
        // En apps solo se abre si el campo se activó con un clic del control; en juegos, si se venía usando el control.
        if (active) { if (Prefs.autoKeyboard && now - lastClick < 3500) openKeyboard() }
        else if (inGame && Prefs.gameKeyboard && !restarting && now - lastKey < 4000) openKeyboard()
    }
    fun openKeyboard() {
        stage?.let { if (it.wheel.open) it.wheel.hide(); if (it.switcher.open) cancelSwitch() }
        if (inGame && !typingInGame) { typingInGame = true; Report.note("Teclado dentro del juego"); sync(); changed() }
        if (kb.open()) { scroller.stop(); wake(); nav.clear() } else if (typingInGame) { typingInGame = false; sync() }
    }
    fun closeKeyboard() {
        kb.close(); lastClick = 0
        if (typingInGame) { typingInGame = false; Report.note("El control vuelve al juego"); sync(); changed() }
    }

    // ---------------------------------------------------------------- Botones
    private val held: EnumSet<PadButton> = EnumSet.noneOf(PadButton::class.java)
    private val swallowed: EnumSet<PadButton> = EnumSet.noneOf(PadButton::class.java)
    /** Acción que empezó cada botón, para terminar esa misma aunque mientras tanto cambie el modo. */
    private val started = EnumMap<PadButton, Bind>(PadButton::class.java)
    private val holds = EnumMap<PadButton, Runnable>(PadButton::class.java)
    private var pressing: PadButton? = null
    private var lastKey = 0L

    override fun onKeyEvent(e: KeyEvent): Boolean {
        if (!Pad.isPad(e.device)) return false
        val down = e.action == KeyEvent.ACTION_DOWN
        Pad.onRawKey?.let { it(e); return true }
        lastKey = SystemClock.uptimeMillis()
        if (e.deviceId != Pad.device?.id) { Pad.use(e.device); sync(); extras.refresh(true); changed() }
        val b = Pad.buttonOf(e)
        if (b == null) { if (!Pad.dpadKey(e.keyCode, down)) return false; if (!active) return false; extras.used(); wake(); Pad.notifyChange(); return true }
        if ((b == PadButton.LT || b == PadButton.RT) && Pad.hasTriggerAxes(e.device)) return active
        if (down && e.repeatCount > 0) return active || b in swallowed
        // Atajos dentro de un juego: el resto de los botones le llega al juego sin tocarlo.
        if (!down && swallowed.remove(b)) { held.remove(b); Pad.pressed.remove(b); return true }
        if (down && inGame && !typingInGame && Prefs.gameShortcuts && PadButton.SELECT in held && (b == PadButton.Y || b == PadButton.X)) {
            swallowed.add(b); if (b == PadButton.Y) openKeyboard() else togglePause()
            return true
        }
        val was = active
        button(b, down)
        return was
    }

    override fun onMotionEvent(e: MotionEvent) {
        if (e.isFromSource(InputDevice.SOURCE_MOUSE)) { pointer(e); return }
        if (!e.isFromSource(InputDevice.SOURCE_JOYSTICK)) return
        Pad.onRawMotion?.let { it(e); return }
        if (!active) return
        if (e.deviceId != Pad.device?.id) {
            // Otro control solo toma el mando si de verdad se está moviendo.
            if (hypot(e.getAxisValue(MotionEvent.AXIS_X), e.getAxisValue(MotionEvent.AXIS_Y)) < 0.5f) return
            Pad.use(e.device); sync(); extras.refresh(true); changed()
        }
        lastMotion = SystemClock.uptimeMillis()
        extras.used()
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
        if (down && PadButton.START in held && PadButton.SELECT in held) {
            holds.values.forEach { h.removeCallbacks(it) }; holds.clear()
            togglePause(); held.clear(); Pad.pressed.clear(); Pad.notifyChange(); return
        }
        if (!active || !known) return
        extras.used(); wake(); pressing = b
        val dual = b == PadButton.START || b == PadButton.SELECT
        val s = stage ?: return
        val free = !s.wheel.open && !s.switcher.open && !kb.open
        if (down) {
            val second = if (free) Prefs.hold(b) else null
            if (second != null && !Prefs.action(b).action.held) {
                val r = Runnable { holds.remove(b); pressing = b; begin(b, second) }
                holds[b] = r; h.postDelayed(r, 380)
            } else if (!dual) press(b)   // Los dos pequeños actúan al soltar, para poder usarlos juntos.
        } else {
            val waiting = holds.remove(b)
            if (waiting != null) { h.removeCallbacks(waiting); press(b); release(b) }
            else if (dual && b !in started) { press(b); release(b) }
            else release(b)
        }
    }

    private fun begin(b: PadButton, a: Bind) { started[b] = a; run(a, true) }
    private fun press(b: PadButton) {
        val s = stage ?: return; val wheel = s.wheel
        when {
            wheel.open -> when (b) {
                PadButton.A -> { val a = wheel.current(); if (a != null) { wheel.hide(); buzz(); run(a, true); run(a, false) } }
                PadButton.LB -> { wheel.turn(-1); buzz(Feel.MOVE) }
                PadButton.RB -> { wheel.turn(1); buzz(Feel.MOVE) }
                PadButton.B, PadButton.START -> wheel.hide()
                else -> {}
            }
            s.switcher.open -> when (b) {
                PadButton.A -> commitSwitch()
                PadButton.LB, PadButton.LT -> moveSwitch(if (switchBy == b) 1 else -1)
                PadButton.RB, PadButton.RT -> moveSwitch(1)
                PadButton.B, PadButton.START, PadButton.SELECT -> cancelSwitch()
                else -> if (b == switchBy) moveSwitch(1)
            }
            kb.open -> kb.press(b)
            else -> begin(b, Prefs.action(b))
        }
        wake()
    }
    private fun release(b: PadButton) {
        started.remove(b)?.let { if (it.action.held) run(it, false) }
        if (kb.open) kb.release(b)
        // Como Alt + Tab: si se movió la cruceta sin soltar el botón, al soltarlo se entra a la app.
        if (b == switchBy && stage?.switcher?.open == true && switchMoved && Pad.hatX == 0) commitSwitch()
    }

    // ---------------------------------------------------------------- Pad táctil de PlayStation
    private var otherMouse = false; private var padSeen = false
    private var padDown = 0; private var padX = 0f; private var padY = 0f; private var padScrollX = 0f; private var padScrollY = 0f; private var padScrollAt = 0L; private var padT = 0L

    /** Android entrega el pad como un mouse: posición de la flecha, clics y gestos de dos dedos. */
    private fun pointer(e: MotionEvent) {
        if (!Pad.isPadTouch(e.device)) { otherMouse = true; Report.note("Se usa también otro mouse: ${e.device?.name}"); h.post { sync() }; return }
        val s = stage ?: return
        if (!active) return
        val now = SystemClock.uptimeMillis(); lastMotion = now; Pad.touchAt = now; extras.used(); wake()
        val ox = s.screenX - s.x; val oy = s.screenY - s.y
        fun follow() { glide = null; s.moveTo(e.x - ox, e.y - oy); if (clicking) dragged() }
        when (e.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> follow()
            MotionEvent.ACTION_DOWN -> {
                padX = e.x; padY = e.y; padT = now
                if (!padSeen) { padSeen = true; Report.note("Clic con el pad táctil") }
                padDown = when {
                    e.classification == MotionEvent.CLASSIFICATION_TWO_FINGER_SWIPE -> 3
                    e.isButtonPressed(MotionEvent.BUTTON_SECONDARY) -> { run(PadAction.LONG_PRESS, true); 4 }
                    e.isButtonPressed(MotionEvent.BUTTON_PRIMARY) -> { follow(); pressing = PadButton.PAD; Pad.pressed.add(PadButton.PAD); press(PadButton.PAD); 1 }
                    else -> 2   // Todavía no se sabe: toque ligero o dos dedos.
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (padDown == 2 && hypot(e.x - padX, e.y - padY) > s.slop) padDown = 3
                if (padDown == 1) follow()
                else if (padDown == 3) {
                    val dt = (now - padT).coerceAtLeast(6) / 1000f; val full = minOf(s.w, s.h) * 1.4f
                    padScrollX = (-(e.x - padX) / dt / full).coerceIn(-1f, 1f); padScrollY = (-(e.y - padY) / dt / full).coerceIn(-1f, 1f); padScrollAt = now
                    padX = e.x; padY = e.y; padT = now
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val was = padDown; padDown = 0; padScrollX = 0f; padScrollY = 0f
                if (was == 1) { Pad.pressed.remove(PadButton.PAD); release(PadButton.PAD) }
                else if (was == 2 && e.actionMasked == MotionEvent.ACTION_UP) { follow(); pressing = PadButton.PAD; press(PadButton.PAD); release(PadButton.PAD) }
            }
            MotionEvent.ACTION_SCROLL -> { val v = e.getAxisValue(MotionEvent.AXIS_VSCROLL); if (abs(v) > 0.05f) { padScrollY = (-v).coerceIn(-1f, 1f); padScrollX = 0f; padScrollAt = now } }
        }
        Pad.notifyChange()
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
        clicking = true; s.cursor.pressed_ = true; buzz(); extras.clicked()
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

    fun run(b: Bind, down: Boolean) { if (b.app != null) { if (down) { launchApp(b.app); buzz() } } else run(b.action, down) }

    fun run(a: PadAction, down: Boolean) {
        val s = stage ?: return
        when (a) {
            PadAction.CLICK -> { if (down) clickDown() else clickUp(); return }
            PadAction.SLOW -> { slow = down; return }
            PadAction.FAST -> { fast = down; return }
            PadAction.GYRO -> { if (down && !Pad.hasGyro) toast("Tu control no informa su inclinación", R.drawable.ic_gyro) else extras.gyroHeld = down; return }
            else -> if (!down) return
        }
        val id = s.display.displayId
        when (a) {
            PadAction.LONG_PRESS -> { flashPress(); finger.play(id, VirtualFinger.tap(s.screenX, s.screenY, 0, ViewConfiguration.getLongPressTimeout() + 200L)) { tapPlanB(id, PointF(s.screenX, s.screenY), true) } }
            PadAction.DOUBLE_CLICK -> { flashPress(); val x = s.screenX; val y = s.screenY; fun twice(n: Int) { finger.play(id, VirtualFinger.tap(x, y, 0, 40), VirtualFinger.tap(x, y, 130, 40)) { if (n > 0) whenQuiet { twice(n - 1) } } }; twice(3) }
            PadAction.CENTER -> glideTo(s.w / 2f, s.h / 2f)
            PadAction.ZOOM_IN -> pinch(0.05f, 0.20f)
            PadAction.ZOOM_OUT -> pinch(0.20f, 0.05f)
            PadAction.PAGE_UP -> page(-1)
            PadAction.PAGE_DOWN -> page(1)
            PadAction.KEYBOARD -> openKeyboard()
            PadAction.COPY -> { text.menu(android.R.id.copy); toast("Copiado", R.drawable.ic_copy) }
            PadAction.PASTE -> text.menu(android.R.id.paste)
            PadAction.BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
            PadAction.HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
            PadAction.SWITCHER -> { openSwitcher(0); return }
            PadAction.LAST_APP -> lastApp()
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
            PadAction.WHEEL -> { scroller.stop(); nav.clear(); s.openWheel() }
            PadAction.BATTERY -> toast(Pad.batteryText?.let { "Batería: $it" + if (Pad.charging) ", cargando" else "" } ?: "Tu control no informa la batería", R.drawable.ic_battery)
            PadAction.LIGHT -> if (Pad.hasLight) { extras.nextColor(); toast("Color de luz cambiado", R.drawable.ic_light) } else toast("Android no puede cambiar la luz de este control", R.drawable.ic_light)
            PadAction.NEXT_DISPLAY -> nextDisplay()
            PadAction.PAUSE -> togglePause()
            PadAction.OPEN_APP -> startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), ActivityOptions.makeBasic().setLaunchDisplayId(id).toBundle())
            else -> return
        }
        finder.invalidate(); buzz()
    }
    /** Avanza o regresa una página donde está el cursor. */
    private fun page(d: Int) {
        val s = stage ?: return
        finder.scrollAt(s.display.displayId, s.screenX.toInt(), s.screenY.toInt(), 0, d) { ok ->
            if (!ok && !finger.busy) { val len = s.h * 0.4f * -d; val y0 = s.h * (if (d > 0) 0.7f else 0.3f); finger.play(s.display.displayId, VirtualFinger.line(s.screenX, y0 + s.screenY - s.y, s.screenX, y0 + len + s.screenY - s.y, 220)) }
        }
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
    fun buzz(f: Feel = Feel.CLICK) = Rumble.play(this, f)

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
        s.cursor.shown = !s.wheel.open && !s.switcher.open   // El cursor taparía el centro de la rueda
        s.keepOn(true)
        h.removeCallbacks(letSleep); h.postDelayed(letSleep, 45_000)
        h.removeCallbacks(hideCursor); if (Prefs.hideSeconds > 0) h.postDelayed(hideCursor, Prefs.hideSeconds * 1000L)
        if (!framing) { framing = true; lastFrame = 0; Choreographer.getInstance().postFrameCallback(this) }
    }
    /** El giroscopio se movió. */
    fun tilted() { if (active) wake() }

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
        // Dirección de menú con cualquier joystick o la cruceta.
        fun steps(both: Boolean, f: (Int, Int) -> Unit) {
            val mx = if (both && hypot(px, py) > hypot(ox, oy)) px else ox; val my = if (both && hypot(px, py) > hypot(ox, oy)) py else oy
            var x = 0; var y = 0
            if (hypot(mx, my) > 0.5f) { if (abs(mx) > abs(my)) x = if (mx > 0) 1 else -1 else y = if (my > 0) 1 else -1 }
            if (Pad.hatX != 0 || Pad.hatY != 0) { x = Pad.hatX; y = if (x != 0) 0 else Pad.hatY }
            nav.update(x, y, now, f); if (nav.active) moving = true
        }

        if (s.switcher.open) {
            steps(true) { x, y -> if (x != 0) moveSwitch(x) else if (y > 0) cancelSwitch() else if (y < 0) commitSwitch() }
        } else if (s.wheel.open) {
            val usePointer = hypot(px, py) > hypot(ox, oy)
            if (s.wheel.linear) steps(true) { x, y -> s.wheel.step(if (x != 0) x else y); buzz(Feel.MOVE) }
            else {
                if (s.wheel.aim(if (usePointer) px else ox, if (usePointer) py else oy)) buzz(Feel.MOVE)
                dpad.update(Pad.hatX, Pad.hatY, now) { x, y -> s.wheel.step(if (x != 0) x else y); buzz(Feel.MOVE) }
            }
            moving = moving || hypot(px, py) > 0.3f || hypot(ox, oy) > 0.3f || dpad.active
        } else if (kb.open && kb.moving) {
            val k = minOf(s.w, s.h) * 0.9f * dt
            for ((x, y) in listOf(px to py, ox to oy)) if (shape(x, y)) { kb.drag(v2[0] * k, v2[1] * k); moving = true }
            if (Pad.hatX != 0 || Pad.hatY != 0) { kb.drag(Pad.hatX * k * 0.35f, Pad.hatY * k * 0.35f); moving = true }
        } else {
            // Cursor
            val on = shape(px, py)
            val max = minOf(s.w, s.h) * 1.55f * Prefs.speed(s.kind) * appSpeed * (if (slow) 0.3f else 1f) * (if (fast) 2.1f else 1f)
            val tx = v2[0] * max; val ty = v2[1] * max
            val k = if (Prefs.smooth) 1f - Math.exp((-dt * (if (on) 22f else 38f)).toDouble()).toFloat() else 1f
            vx += (tx - vx) * k; vy += (ty - vy) * k
            if (on) glide = null
            if (abs(vx) + abs(vy) > 2f) { s.moveTo(s.x + vx * dt, s.y + vy * dt); moving = true } else { vx = 0f; vy = 0f }
            if (extras.turnX != 0f || extras.turnY != 0f) {
                val g = minOf(s.w, s.h) * 1.5f * Prefs.gyroSpeed * (if (slow) 0.4f else 1f)
                glide = null; s.moveTo(s.x + extras.turnX * g, s.y + extras.turnY * g); extras.turnX = 0f; extras.turnY = 0f; moving = true
            }
            glide?.let { g ->
                val f = 1f - Math.exp((-dt * 24f).toDouble()).toFloat()
                s.moveTo(s.x + (g[0] - s.x) * f, s.y + (g[1] - s.y) * f)
                if (hypot(g[0] - s.x, g[1] - s.y) < 1f) { s.moveTo(g[0], g[1]); glide = null }
                moving = true
            }
            if (clicking && moving) dragged()

            // Con el teclado abierto, el otro joystick y la cruceta recorren las teclas.
            if (kb.open) steps(false) { a, b -> kb.step(a, b) }
            else {
                var scx = 0f; var scy = 0f
                if (shape(ox, oy)) { scx = v2[0]; scy = v2[1] }
                if (now - padScrollAt < 90) { scx = padScrollX; scy = padScrollY; moving = true }
                val hx = Pad.hatX; val hy = if (hx != 0) 0 else Pad.hatY
                when (dpadMode) {
                    DpadMode.SCROLL -> if (Pad.hatX != 0 || Pad.hatY != 0) { scx = Pad.hatX * 0.55f; scy = Pad.hatY * 0.55f }
                    DpadMode.JUMP -> dpad.update(hx, hy, now) { x, y -> jump(x, y) }
                    DpadMode.APPS -> dpad.update(hx, hy, now) { x, y -> if (dpad.fresh) { if (x != 0) openSwitcher(x) else if (y < 0) performGlobalAction(GLOBAL_ACTION_RECENTS) else performGlobalAction(GLOBAL_ACTION_HOME) } }
                    DpadMode.CUSTOM -> dpad.update(hx, hy, now) { x, y ->
                        val b = Prefs.dir(if (x < 0) Dir.LEFT else if (x > 0) Dir.RIGHT else if (y < 0) Dir.UP else Dir.DOWN)
                        if (dpad.fresh || b.action in REPEAT) { pressing = null; run(b, true); if (b.action.held) run(b, false) }
                    }
                    DpadMode.NUDGE -> dpad.update(Pad.hatX, Pad.hatY, now) { x, y -> glide = null; s.moveTo(s.x + x * 6f * s.unit, s.y + y * 6f * s.unit); if (clicking) dragged() }
                }
                if (dpad.active) moving = true
                if (scroller.frame(s, scx, scy, dt, clicking)) moving = true
            }
        }
        if (moving) wake()
        if (moving || scroller.active) Choreographer.getInstance().postFrameCallback(this) else framing = false
    }
    private val REPEAT = setOf(PadAction.VOL_UP, PadAction.VOL_DOWN)

    private fun glideTo(x: Float, y: Float) { glide = floatArrayOf(x, y); wake() }
    private fun jump(dx: Int, dy: Int) {
        val s = stage ?: return
        val g = glide
        val ox = s.screenX - s.x; val oy = s.screenY - s.y
        val fx = ((g?.get(0) ?: s.x) + ox).toInt(); val fy = ((g?.get(1) ?: s.y) + oy).toInt()
        finder.jump(s.display.displayId, fx, fy, dx, dy) { p ->
            if (stage !== s) return@jump
            if (p != null) { glideTo(p.x - ox, p.y - oy); buzz(Feel.MOVE) }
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
