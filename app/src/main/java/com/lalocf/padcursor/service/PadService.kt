package com.lalocf.padcursor.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.app.ActivityOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.content.pm.ApplicationInfo
import android.graphics.PointF
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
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
import com.lalocf.padcursor.core.Clips
import com.lalocf.padcursor.core.Combo
import com.lalocf.padcursor.core.Strokes
import com.lalocf.padcursor.core.TouchMaps
import com.lalocf.padcursor.core.Dir
import com.lalocf.padcursor.core.GyroUse
import com.lalocf.padcursor.core.PadKind
import com.lalocf.padcursor.core.Profiles
import com.lalocf.padcursor.core.Saver
import com.lalocf.padcursor.core.DpadMode
import com.lalocf.padcursor.core.Feel
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadAction
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.PadUse
import com.lalocf.padcursor.core.ClickAs
import com.lalocf.padcursor.core.GameGyro
import com.lalocf.padcursor.core.Gear
import com.lalocf.padcursor.core.Perf
import com.lalocf.padcursor.core.PointerMode
import com.lalocf.padcursor.core.PerPad
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Places
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.core.Rules
import com.lalocf.padcursor.core.Spot
import com.lalocf.padcursor.core.Stats
import com.lalocf.padcursor.core.Tune
import com.lalocf.padcursor.core.Swap
import com.lalocf.padcursor.core.ScreenKind
import com.lalocf.padcursor.core.Screens
import com.lalocf.padcursor.motor.Motor
import com.lalocf.padcursor.motor.MotorServer
import com.lalocf.padcursor.overlay.Tag
import com.lalocf.padcursor.overlay.Tags
import com.lalocf.padcursor.ui.MainActivity
import java.util.EnumMap
import java.util.EnumSet
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt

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
    val active get() = !Prefs.paused && !taps.on && !editing && (autoPausedBy == null || typingInGame)
    /** Los botones y joysticks tocan los lugares que el usuario puso sobre esta app. */
    val touching get() = taps.on
    val editing get() = stage?.editor != null || stage?.lifeEditor != null
    val touchLag get() = taps.lag
    private val taps = TouchPlayer(this)
    val macro = MacroPlayer(this)
    private val lens = Lens(this)
    private lateinit var mover: WindowMover
    val windows = WindowSet(this)
    val alerts = Alerts(this)
    val comeback = Comeback(this)
    val film = Film(this)
    val filmDark get() = film.dark
    private val auto = AutoStart(this)
    private val padPointer = PadPointer(this)
    /** App en la que se cambió a cursor aunque tenga botones puestos. */
    private var mapOff: String? = null; private var mapKey = ""; private var pendingEdit: String? = null
    val inGame get() = !Prefs.paused && autoPausedBy != null

    private var appSpeed = 1f
    private var dpadMode = DpadMode.JUMP
    private var atHome = false
    private fun appRules() {
        Stats.front(if (atHome || foreground == packageName) "" else foreground); appSpeed = Prefs.appSpeed(foreground); Rules.enter(if (atHome) "" else foreground); if (::extras.isInitialized) extras.feelings()
        val m = Prefs.appDpad(foreground) ?: Prefs.dpad
        dpadMode = if (m == DpadMode.APPS && atHome) DpadMode.JUMP else m
    }

    // ---- Motor avanzado
    /** Se mandan eventos de mouse de verdad en vez de toques. */
    val pro get() = Motor.ready
    /** Se mueve la flecha de Android; PadCursor no dibuja la suya. */
    val systemPointer get() = pro && Prefs.pointer == PointerMode.SYSTEM
    private val asMouse get() = Prefs.clickAs == ClickAs.MOUSE || (Prefs.clickAs == ClickAs.AUTO && stage?.kind == ScreenKind.BIG)
    private val motorListener: () -> Unit = { h.post { if (instance === this) { if (!Motor.ready) { Motor.lost(); padPointer.lost(); tuneSent = ""; extras.ears.lost(); extras.seer.lost() } else extras.tuner.fresh(); sync(); changed() } } }

    // ---- Temperatura
    private var heat = 0
    /** Cuidar el equipo: menos cuadros y sin adornos. */
    val cool get() = Prefs.perf == Perf.COOL || (Prefs.perf == Perf.AUTO && heat >= PowerManager.THERMAL_STATUS_MODERATE)
    private val heatListener = PowerManager.OnThermalStatusChangedListener { v -> h.post { if (heat != v) { heat = v; Report.note("Temperatura del equipo: nivel $v") } } }

    private val prefsListener: () -> Unit = { com.lalocf.padcursor.core.Night.again(); appRules(); sync(); stage?.applyStyle(); extras.refresh(false) }

    // ---------------------------------------------------------------- Vida del servicio
    override fun onServiceConnected() {
        instance = this
        finder = ElementFinder(this); text = TextBridge(this); extras = PadExtras(this); kb = KeyboardController(this, text)
        finger = VirtualFinger(this).apply { onCancelled = { touchCut() }; onLifted = { if (!waiting) touch = null } }
        mover = WindowMover(this)
        scroller = Scroller(this, finger, finder, { fragile }) { touchCut() }
        getSystemService(InputManager::class.java).registerInputDeviceListener(deviceListener, h)
        getSystemService(DisplayManager::class.java).registerDisplayListener(displayListener, h)
        Prefs.listen(prefsListener); Motor.listen(motorListener); Motor.check()
        getSystemService(PowerManager::class.java).addThermalStatusListener(mainExecutor, heatListener)
        Pad.refreshDevices(); Gear.refresh(); appRules()
        pickDisplay()
        sync(); extras.refresh(true)
        Report.note("Servicio activo. Control: ${Pad.device?.name ?: "ninguno"}, ${Pad.detectedKind}")
        changed()
        if (Pad.connected && active) { wake(); toast("PadCursor listo", R.drawable.ic_gamepad) }
        h.postDelayed(padWatch, 5000)
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) }); h.postDelayed({ if (instance === this) comeback.awake() }, 6000); h.postDelayed(offCheck, 30_000); XboxLight.refresh()
    }

    override fun onUnbind(intent: Intent?): Boolean { shutdown(); return super.onUnbind(intent) }
    override fun onDestroy() { shutdown(); super.onDestroy() }
    private fun shutdown() {
        if (instance !== this) return
        instance = null
        Prefs.unlisten(prefsListener); Motor.unlisten(motorListener); stopBridge(); Motor.systemMouse(false)
        getSystemService(PowerManager::class.java).removeThermalStatusListener(heatListener)
        getSystemService(InputManager::class.java).unregisterInputDeviceListener(deviceListener)
        getSystemService(DisplayManager::class.java).unregisterDisplayListener(displayListener)
        runCatching { unregisterReceiver(screenOff) }
        h.removeCallbacksAndMessages(null)
        macro.cancel(); macro.stop(); taps.stop(); lens.off(); windows.stop(); if (eyesOn) Motor.watch(0, 0, null)
        kb.close(); comeback.close(); alerts.stop(); film.stop(); auto.stop(); padPointer.close(); extras.close(); stage?.detach(); stage = null; Stats.save()
        runCatching { softKeyboardController.showMode = SHOW_MODE_AUTO }
        finder.close(); text.close()
        changed()
    }
    override fun onInterrupt() {}

    /** Ajusta lo que se le pide a Android según el estado: en juego o en pausa, el control queda libre. */
    private fun sync() { val t = SystemClock.uptimeMillis(); arrange(); (SystemClock.uptimeMillis() - t).let { if (it > 200) Report.note("Acomodar todo: $it ms") } }
    private fun arrange() {
        remap()
        val listen = (active || taps.on || editing) && Pad.connected; val mine = active && Pad.connected
        // El pad táctil de PlayStation llega como mouse. Solo se toma si no hay un mouse de verdad conectado.
        // Con el cursor del sistema no hace falta: el pad ya mueve esa misma flecha.
        val wantPad = mine && !systemPointer && Prefs.padUse == PadUse.CURSOR && Pad.hasTouchpad
        padPointer.sync(wantPad)   // Con el modo avanzado se lee directo y Android ya no saca su flecha.
        val pad = wantPad && !padPointer.direct && !padPointer.covering && !otherMouse && !Pad.realMouse(); if (!wantPad) padPointer.arrowBack()
        val want = (if (listen) InputDevice.SOURCE_JOYSTICK else 0) or (if (pad) InputDevice.SOURCE_MOUSE else 0)
        val i = serviceInfo
        if (i != null && i.motionEventSources != want) { i.motionEventSources = want; serviceInfo = i }
        runCatching {
            val mode = if (mine && Prefs.hideSystemKeyboard && (Gear.keyboard == null || Prefs.kbWithPhysical)) SHOW_MODE_HIDDEN else SHOW_MODE_AUTO
            if (softKeyboardController.showMode != mode) softKeyboardController.showMode = mode
        }
        Motor.systemMouse(mine && systemPointer)
        bridge()
        extras.gyro()
        if (!mine) {
            if (!listen) { Pad.reset(); held.clear(); macro.stop(); dirs = emptySet() }
            releaseAll(); kb.close()
            stage?.let { if (it.wheel.open) it.wheel.hide(); if (it.switcher.open) it.switcher.hide(); if (it.clips.open) it.clips.hide(); it.tags.hide(); it.layouts.hide() }
            hideNow()
        }
        lens.sync(Prefs.lens && mine && !systemPointer)
        val playing = !Prefs.paused && (autoPausedBy != null || taps.on); val g = if (playing) autoPausedBy ?: foreground else ""
        if (g.isNotEmpty() && g != playPkg) { if (g != lastPlay || SystemClock.elapsedRealtime() - playLeft > 600_000) playAt = SystemClock.elapsedRealtime() else playAt += SystemClock.elapsedRealtime() - playLeft; lastPlay = g }
        if (g.isEmpty() && playPkg.isNotEmpty()) playLeft = SystemClock.elapsedRealtime(); playPkg = g
        stage?.gamePanel(Prefs.gamePanel && playing) { SystemClock.elapsedRealtime() - playAt }
        extras.feelings(); stage?.padView(Prefs.padView && Pad.connected); eyes()
    }

    private var playPkg = ""; private var lastPlay = ""; private var playAt = 0L; private var playLeft = 0L
    fun resync() { if (instance === this) sync() }
    fun later(ms: Long = 0, f: () -> Unit) { h.postDelayed({ if (instance === this) f() }, ms) }
    /** El modo película entró, salió o dejó ver el cursor. */
    fun filmChanged() { if (film.on && !film.peeking) { hideNow(); h.postDelayed(filmBack, 60) } else wake(); extras.feelings(); extras.light(); changed() }
    private val filmBack = Runnable { stage?.keepOn(true) }

    // ---- Botones sobre un juego táctil
    private fun remap() {
        val s = stage; val wide = s != null && s.w > s.h
        val ok = s != null && Prefs.touchMap && !Prefs.paused && !typingInGame && Pad.connected && !atHome && foreground.isNotEmpty() && mapOff != foreground && !editing
        val line = if (ok) Prefs.touchLine(foreground, wide) else null
        val k = if (line == null) "" else "$foreground|$wide|$line|$pro|${s!!.display.displayId}|${Prefs.touchShow}|${Prefs.twoPads}${Prefs.twoFlip}"
        if (k == mapKey) return
        val was = taps.on; mapKey = k; val l = if (line == null) emptyList() else TouchMaps.get(foreground, wide).filter { Prefs.twoPads || !it.second }; Pad.two.reset(); twoDirs = emptySet(); twoHeld.clear()
        if (was != l.isNotEmpty()) { releaseAll(); held.clear(); Pad.pressed.clear() }
        taps.load(l); s?.hints(l)
        if (l.isNotEmpty() && !was) { Report.note("Botones sobre $foreground: ${l.size}, ${if (pro) "directo" else "por gestos"}"); toast("Botones listos. ${Pad.kind.pauseCombo}: cursor", R.drawable.ic_touch) }
    }
    /** La pantalla giró: cada posición tiene sus propios botones. */
    fun turned() { stage?.editor?.finish(); h.post { if (instance === this) sync() } }
    fun openTouchEditor() {
        val s = stage ?: return; val pkg = foreground
        if (pkg.isEmpty() || pkg == packageName || atHome) { toast("Abre primero el juego", R.drawable.ic_touch); return }
        if (!Pad.connected) { toast("Conecta tu control", R.drawable.ic_gamepad_off); return }
        if (kb.open) closeKeyboard(); val wide = s.w > s.h; if (!Prefs.touchMap) Prefs.touchMap = true
        s.openEditor(TouchMaps.get(pkg, wide)) { l -> TouchMaps.set(pkg, wide, l); mapOff = null; held.clear(); Pad.pressed.clear(); sync(); if (l.isEmpty()) toast("Sin botones en esta app", R.drawable.ic_touch); changed() }
        held.clear(); sync(); changed()
    }
    /** Abre la app y, cuando ya está, la pantalla para acomodar botones. */
    fun editTouch(pkg: String) { pendingEdit = pkg; launchApp(pkg) }
    private fun touchKey(name: String, down: Boolean, at: Long) {
        val b = Combo.button(name)
        if (b != null) { if (down) held.add(b) else held.remove(b); if (down) Pad.pressed.add(b) else Pad.pressed.remove(b); if (down) startTimed(name) else dropTimed(name) }
        if (down && PadButton.START in held && PadButton.SELECT in held) { togglePause(); held.clear(); Pad.pressed.clear(); Pad.notifyChange(); return }
        taps.key(name, down, at); Pad.notifyChange()
    }

    // ---- Ver el control mientras juega
    private var eyesOn = false
    private fun eyes() {
        if (!pro) eyesOn = false
        val want = (Prefs.padView || extras.glow.needsEyes || extras.thrill.needsEyes) && pro && Pad.connected && !active && !taps.on && !editing; if (want == eyesOn) return
        eyesOn = want; val d = Pad.device
        if (!want || d == null) { Motor.watch(0, 0, null); Pad.reset(); Pad.notifyChange(); return }
        Motor.watch(d.vendorId, d.productId) { a, hx, hy, mask -> h.post {
            if (!eyesOn || active) return@post
            Pad.lx = a[0]; Pad.ly = a[1]; Pad.rx = a[2]; Pad.ry = a[3]; Pad.lt = a[4]; Pad.rt = a[5]; Pad.hatX = hx; Pad.hatY = hy
            extras.triggers(a[4], a[5]); extras.glow.hat(hx, hy); if (!Prefs.padView) return@post
            MASK.forEachIndexed { i, b -> if (b != null) { if (mask and (1 shl i) != 0) Pad.pressed.add(b) else Pad.pressed.remove(b) } }
            Pad.notifyChange()
        } }
    }
    /** Orden en que Linux numera los botones de un control. */
    private val MASK = arrayOf(PadButton.A, PadButton.B, null, PadButton.X, PadButton.Y, null, PadButton.LB, PadButton.RB, PadButton.LT, PadButton.RT, PadButton.SELECT, PadButton.START, PadButton.MODE, PadButton.L3, PadButton.R3)

    // ---- Macros
    /** Botón que se está presionando, para que no quede dentro de la grabación. */
    val pressingName get() = pressing?.name
    fun macroMove(x: Float, y: Float) { val s = stage ?: return; glide = null; s.moveTo(x, y); if (clicking) dragged(); wake() }
    fun macroKey(name: String, down: Boolean): Boolean {
        val b = Combo.button(name); val dir = Combo.dir(name)
        if (taps.on) { taps.key(name, down, 0); return true }
        if (active) {
            if (b != null) button(b, down) else if (dir != null) { val v = if (down) 1 else 0; when (dir) { Dir.UP -> Pad.hatY = -v; Dir.DOWN -> Pad.hatY = v; Dir.LEFT -> Pad.hatX = -v; Dir.RIGHT -> Pad.hatX = v }; hat(); Pad.notifyChange(); wake() }
            return true
        }
        if (inGame && pro) { codes[name]?.let { Motor.padKey(it, down, stage?.display?.displayId ?: 0) }; return true }
        if (down) toast(if (inGame) "Dentro de este juego las macros necesitan el modo avanzado" else "PadCursor está en pausa", R.drawable.ic_macro)
        return !down
    }
    private val codes = mapOf("A" to KeyEvent.KEYCODE_BUTTON_A, "B" to KeyEvent.KEYCODE_BUTTON_B, "X" to KeyEvent.KEYCODE_BUTTON_X, "Y" to KeyEvent.KEYCODE_BUTTON_Y, "LB" to KeyEvent.KEYCODE_BUTTON_L1, "RB" to KeyEvent.KEYCODE_BUTTON_R1, "LT" to KeyEvent.KEYCODE_BUTTON_L2, "RT" to KeyEvent.KEYCODE_BUTTON_R2,
        "L3" to KeyEvent.KEYCODE_BUTTON_THUMBL, "R3" to KeyEvent.KEYCODE_BUTTON_THUMBR, "SELECT" to KeyEvent.KEYCODE_BUTTON_SELECT, "START" to KeyEvent.KEYCODE_BUTTON_START, "UP" to KeyEvent.KEYCODE_DPAD_UP, "DOWN" to KeyEvent.KEYCODE_DPAD_DOWN, "LEFT" to KeyEvent.KEYCODE_DPAD_LEFT, "RIGHT" to KeyEvent.KEYCODE_DPAD_RIGHT)

    /** Direcciones presionadas de la cruceta; en diagonal son dos a la vez. */
    private var dirs = emptySet<String>()
    private fun dirKeys(at: Long) {
        val n = HashSet<String>(2); if (Pad.hatX < 0) n.add("LEFT") else if (Pad.hatX > 0) n.add("RIGHT"); if (Pad.hatY < 0) n.add("UP") else if (Pad.hatY > 0) n.add("DOWN")
        if (n == dirs) return
        val old = dirs; dirs = n
        for (d in old) if (d !in n) dirKey(d, false, at)
        for (d in n) if (d !in old) dirKey(d, true, at)
    }
    private fun dirKey(d: String, down: Boolean, at: Long) { macro.key(d, down); val e = stage?.editor; if (e != null) e.key(d, down) else if (taps.on) touchKey(d, down, at) }
    // ---- Segundo control, solo en juegos que se tocan
    private var twoDirs = emptySet<String>(); private val twoHeld = HashSet<String>()
    private fun twoKey(name: String, down: Boolean, at: Long) { if (down) { if (!twoHeld.add(name)) return } else if (!twoHeld.remove(name)) return; lastKey = SystemClock.uptimeMillis(); val e = stage?.editor; if (e != null) e.key(Spot.TWO + name, down) else taps.key(Spot.TWO + name, down, at) }
    private fun twoHat(at: Long) {
        val t = Pad.two; val n = HashSet<String>(2); if (t.hatX < 0) n.add("LEFT") else if (t.hatX > 0) n.add("RIGHT"); if (t.hatY < 0) n.add("UP") else if (t.hatY > 0) n.add("DOWN")
        if (n == twoDirs) return; val old = twoDirs; twoDirs = n
        for (d in old) if (d !in n) twoKey(d, false, at); for (d in n) if (d !in old) twoKey(d, true, at)
    }
    private fun second(e: KeyEvent): Boolean {
        val down = e.action == KeyEvent.ACTION_DOWN; val b = Pad.buttonOf(e)
        if (b == null) { val v = if (down) 1 else 0; val t = Pad.two; when (e.keyCode) { KeyEvent.KEYCODE_DPAD_LEFT -> t.hatX = -v; KeyEvent.KEYCODE_DPAD_RIGHT -> t.hatX = v; KeyEvent.KEYCODE_DPAD_UP -> t.hatY = -v; KeyEvent.KEYCODE_DPAD_DOWN -> t.hatY = v; else -> return false }; twoHat(e.eventTime); return true }
        if ((b == PadButton.LT || b == PadButton.RT) && Pad.hasTriggerAxes(e.device)) return true
        if (e.repeatCount == 0) twoKey(b.name, down, e.eventTime)
        return editing || taps.has(Spot.TWO + b.name)
    }
    private fun secondMotion(e: MotionEvent) {
        Pad.readTwo(e); twoHat(e.eventTime); val t = Pad.two; val limit = Prefs.trigger
        for ((n, v) in arrayOf("LT" to t.lt, "RT" to t.rt)) if (v > limit) twoKey(n, true, e.eventTime) else if (v < limit * 0.62f) twoKey(n, false, e.eventTime)
        stage?.editor?.motion() ?: taps.motion()
    }

    /** Un botón cambió: se le pasa a quien esté usando el control. */
    private fun input(b: PadButton, down: Boolean, at: Long) {
        val e = stage?.editor
        if (e != null) { if (down) held.add(b) else held.remove(b); e.key(b.name, down); return }
        macro.key(b.name, down)
        if (taps.on) touchKey(b.name, down, at) else button(b, down)
    }

    private fun releaseAll() {
        waits.clear(); filmed.clear(); heldAt.clear()
        if (mover.on) mover.end()
        stage?.let { if (it.ink.drawing) it.ink.finish(); it.focus.hide() }
        if (finger.busy) finger.up()
        if (proDown != 0) proUp(true)
        holds.values.forEach { h.removeCallbacks(it) }; holds.clear(); late.values.forEach { h.removeCallbacks(it) }; late.clear(); acted.clear(); spent.clear(); hatSpent = false; stopRepeat(); stopTurbo(); reading = 0f; started.clear(); extras.gyroHeld = false
        clicking = false; touch = null; onKeys = false; stage?.cursor?.pressed_ = false; slow = false; fast = false; scroller.stop(); vx = 0f; vy = 0f; padDown = 0
    }

    private val deviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(id: Int) = devices()
        override fun onInputDeviceRemoved(id: Int) = devices()
        override fun onInputDeviceChanged(id: Int) = devices()
    }
    private fun devices() { val t = SystemClock.uptimeMillis(); look(); (SystemClock.uptimeMillis() - t).let { if (it > 200) Report.note("Revisar controles: $it ms") } }
    private fun look() {
        val had = Pad.connected
        otherMouse = false
        val gear = Gear.refresh()
        if (gear) Report.note("Equipos: " + Gear.all.joinToString { "${it.type.title} ${it.name}" })
        if (Pad.refreshDevices()) {
            Report.note("Control: ${Pad.device?.name ?: "desconectado"}, ${Pad.detectedKind}. ${Pad.abilities()}")
            sync(); extras.refresh(true); changed()
            if (Pad.connected && offAgain()) return
            if (Pad.connected && !had) comeback.arrived()
            if (Pad.connected && !had) Profiles.auto(Pad.idOf(Pad.device))?.let { if (it != Profiles.current && Profiles.use(it)) h.postDelayed({ toast("Perfil: $it", R.drawable.ic_profile) }, 3200) }
            if (XboxLight.busy) { /* Solo se le estaba cambiando la luz. */ }
            else if (Pad.connected && !had && active) {
                wake()
                // La batería tarda un momento en llegar.
                h.postDelayed({ if (Pad.connected) { Pad.readBattery(); arrived() } }, 700)
            } else if (!Pad.connected && had) { stage?.endArrival(); toast("Control desconectado", R.drawable.ic_gamepad_off) }
        } else { sync(); extras.refresh(false); if (gear) changed() }
        if (gear) h.postDelayed({ extras.readBluetooth() }, 2500)
    }
    /** El control acaba de llegar: se presenta con su dibujo o, si se prefiere, solo con un aviso. */
    private fun arrived() {
        val name = PerPad.nameOf(Pad.device) ?: Pad.kind.title; buzz(Feel.ALERT)
        if (Prefs.consoleAuto && atHome && !com.lalocf.padcursor.ui.Console.shown) { com.lalocf.padcursor.ui.Console.open(this, true); return }
        if (com.lalocf.padcursor.ui.Console.shown) return
        if (Prefs.entrance && (!inGame || Prefs.entranceGame) && !cool && stage?.arrive(name) == true) { Report.note("Llegada de $name"); return }
        toast("$name conectado" + (Pad.batteryText?.let { ", $it" } ?: ""), R.drawable.ic_gamepad)
    }
    // ---- Marcar la vida de un juego
    private var lifeFor = ""; private val lifeDown = HashSet<PadButton>()
    /** Al entrar a ese juego, los dos joysticks a la vez sacan el cuadro para marcarla. */
    fun markLife(pkg: String) { lifeFor = pkg; lifeDown.clear(); extras.seer.marking = true; h.removeCallbacks(lifeTired); h.postDelayed(lifeTired, 10 * 60_000L) }
    private val lifeTired = Runnable { lifeFor = ""; if (stage?.lifeEditor == null) extras.seer.marking = false }
    private fun lifeKey(b: PadButton, down: Boolean): Boolean { if (b != PadButton.L3 && b != PadButton.R3) return false; if (!down) { lifeDown.remove(b); return false }; lifeDown.add(b); if (lifeDown.size < 2 || foreground != lifeFor) return false; lifeDown.clear(); openLife(); return true }
    fun openLife() {
        val s = stage ?: return; val p = lifeFor.ifEmpty { foreground }; lifeFor = ""; h.removeCallbacks(lifeTired); val g = Prefs.sightApp(p) ?: com.lalocf.padcursor.core.Sight(); val wide = s.w > s.h; buzz(Feel.CLICK); extras.seer.marking = true; Pad.reset()
        s.openLife(g.bars.firstOrNull { it.wide == wide }, wide) { b -> Pad.reset(); if (b != null) { Prefs.setSightApp(p, g.with(bars = g.bars.filter { it.wide != wide } + b)); toast("Listo, ya sé dónde está tu vida", R.drawable.ic_check); Report.note("Vida marcada: ${b.line}") }; extras.seer.marking = false; sync() }; sync()
    }
    /** Se está escribiendo con el teclado de PadCursor. */
    val typing get() = kb.open
    fun readBattery() = extras.readBluetooth()
    /** La app está a la vista: todo lo del control se lee seguido. */
    fun watched(on: Boolean) { extras.eager = on }
    /** Revisa cada tanto si el control sigue ahí, por si a Android se le pasa avisar. */
    private val padWatch = object : Runnable { override fun run() { h.postDelayed(this, 5000); val d = Pad.device; if (d != null && InputDevice.getDevice(d.id) == null) devices() } }

    // ---- Apagar el control
    private var offPad: String? = null; private var offAt = 0L; private var offTries = 0; private var offWarned = false
    /** Regresa true si se pudo. Necesita el modo avanzado y que el control esté por Bluetooth. */
    fun padOff(why: String = "Control apagado"): Boolean {
        val d = Pad.device ?: return false
        if (!Motor.ready) { toast("Para apagarlo desde aquí hace falta el modo avanzado", R.drawable.ic_info); return false }
        toast(why, R.drawable.ic_gamepad_off)
        h.postDelayed({
            val r = Motor.padOff(d.id, Prefs.padBack); Report.note("Apagar el control: ${r.substringBefore('|')}")
            if (r.startsWith("ok")) { comeback.left(r.substringAfter('|', "")); PerPad.setAddress(PerPad.idOf(d), r.substringAfter('|', "")) }
            if (r.startsWith("ok")) { offPad = Pad.idOf(d); offAt = SystemClock.uptimeMillis(); offTries = 0 } else toast("No se pudo apagar: $r", R.drawable.ic_info)
        }, 500)
        return true
    }
    /** Algunos controles se vuelven a conectar solos en cuanto se les corta: se les repite, pero nunca más de dos veces. */
    private fun offAgain(): Boolean {
        val d = Pad.device ?: return false
        if (offPad != Pad.idOf(d) || SystemClock.uptimeMillis() - offAt > 7000 || offTries >= 2 || Motor.padStage() == 2) return false
        offTries++; offAt = SystemClock.uptimeMillis(); Report.note("El control se reconectó solo, intento $offTries"); h.postDelayed({ Pad.device?.let { Motor.padOff(it.id, Prefs.padBack) } }, 300)
        return true
    }
    private val offCheck = object : Runnable {
        override fun run() {
            h.postDelayed(this, 10_000)
            val m = Prefs.offMinutes; if (m <= 0 || !Pad.connected || !active || Pad.charging || !Motor.ready) { offWarned = false; return }
            val left = m * 60_000L - extras.idle
            if (left <= 0) { if (offWarned) { offWarned = false; padOff("Sin uso: se apaga el control"); extras.used() } }
            else if (left < 20_000 && !offWarned) { offWarned = true; toast("El control se va a apagar. Muévelo para seguir", R.drawable.ic_sleep) } else if (left > 25_000) offWarned = false
        }
    }
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { val lit = i.action == Intent.ACTION_SCREEN_ON; if (stage?.display?.displayId == Display.DEFAULT_DISPLAY) Stats.front(if (lit && !atHome && foreground != packageName) foreground else ""); extras.awake(lit || stage?.display?.displayId != Display.DEFAULT_DISPLAY); if (lit) { comeback.awake(); return }; if (Prefs.offWithScreen && active && Pad.connected && Motor.ready && stage?.display?.displayId == Display.DEFAULT_DISPLAY) padOff() }
    }

    // ---- Giro dentro del juego
    private var bridged: String? = null; private var bridgeTry = 0L
    /** Por qué no arrancó el puente, para decirlo en la app. */
    var bridgeError: String? = null; private set
    val bridging get() = bridged != null
    fun gameGyro() = Prefs.appGyro(autoPausedBy ?: "") ?: Prefs.gameGyro
    private val startBridge = Runnable {
        val d = Pad.device ?: return@Runnable
        if (!wantBridge() || bridged != null) return@Runnable
        if (Pad.pressed.isNotEmpty()) { bridge(); return@Runnable }   // Si se toma el control con un botón presionado, Android lo daría por atorado.
        bridgeError = Motor.gameOn(d.vendorId, d.productId) { a, b, ms -> h.post { extras.thrill.native(a, b) }; val t = tuneNow; val n = com.lalocf.padcursor.core.Night.feel; Rumble.raw((a * (t?.heavy ?: 1f) * n).toInt().coerceIn(0, 100), (b * (t?.light ?: 1f) * n).toInt().coerceIn(0, 100), ms) }
        if (bridgeError == null) { bridged = Pad.idOf(d); Report.note("Puente en el juego: giro ${gameGyro()}, botones ${swapNow?.line ?: "sin cambios"}, medida ${tuneNow?.line ?: "sin cambios"}"); extras.gameGyro(gameGyro()); if (swapNow != null) toast("Botones cambiados para este juego", R.drawable.ic_swap) } else Report.note("Puente en el juego: $bridgeError")
        changed()
    }
    private fun wantBridge() = inGame && !taps.on && !editing && !typingInGame && pro && (Pad.hasGyro && gameGyro() != GameGyro.OFF || swapNow != null || tuneNow != null)
    /** Botones cambiados en el juego abierto. */
    private var swapNow: Swap? = null; private var swapSent = ""; private var tuneNow: Tune? = null; private var tuneSent = ""
    private fun bridge() {
        h.removeCallbacks(startBridge); swapNow = autoPausedBy?.let { Swap.of(it) }
        tuneNow = autoPausedBy?.let { Tune.of(it) }; if (pro) { val l = tuneNow?.line.orEmpty(); if (l != tuneSent) { tuneSent = l; Motor.gameTune(tuneNow?.packed()) } } else tuneSent = ""
        if (pro) { val l = swapNow?.line.orEmpty(); if (l != swapSent) { swapSent = l; Motor.gameMap(swapNow?.packed()) } } else swapSent = ""
        if (wantBridge()) { if (bridged == null) h.postDelayed(startBridge, 700) else extras.gameGyro(gameGyro()) } else stopBridge()
    }
    private fun stopBridge() { if (bridged == null) return; bridged = null; extras.gameGyro(GameGyro.OFF); Motor.gameOff(); Pad.pressed.clear(); held.clear() }
    /** Cambió algo del control que se muestra en la app (batería, luz). */
    fun stateChanged() = changed()
    /** El asistente cambió el mapa de botones. */
    fun remapped() { Pad.remapped(); Pad.reset(); held.clear() }

    // ---------------------------------------------------------------- Pantallas
    private var chosen: Int? = null
    private var retries = 0; private var fresh = -1
    private val repick = Runnable { pickDisplay() }
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) { retries = 0; if (id != Display.DEFAULT_DISPLAY) fresh = id; h.removeCallbacks(repick); h.postDelayed(repick, 700) }
        override fun onDisplayRemoved(id: Int) { auto.left(id); if (chosen == id) chosen = null; if (stage?.display?.displayId == id) { closeKeyboard(); stage?.detach(); stage = null }; h.removeCallbacks(repick); h.postDelayed(repick, 200) }
        override fun onDisplayChanged(id: Int) { h.removeCallbacks(repick); h.postDelayed(repick, 700); if (stage?.display?.displayId == id) stage?.measure() }
    }

    private fun pickDisplay() {
        val all = Screens.all(this)
        val target = all.firstOrNull { it.displayId == chosen }
            ?: (if (Prefs.preferExternal) all.firstOrNull { it.displayId != Display.DEFAULT_DISPLAY } else null)
            ?: all.first()
        if (stage?.display?.displayId == target.displayId) { changed(); return }
        if (switchTo(target)) { retries = 0; return }
        // Recién conectada, Android tarda en permitir dibujar en ella: mientras, se sigue donde se estaba y se vuelve a intentar.
        if (retries++ < 6) { h.removeCallbacks(repick); h.postDelayed(repick, 1200) }
        if (stage == null && target.displayId != Display.DEFAULT_DISPLAY) switchTo(all.first { it.displayId == Display.DEFAULT_DISPLAY })
    }

    private fun switchTo(d: Display): Boolean {
        val next = Stage(this, d)
        if (!next.attach()) return false
        closeKeyboard(); if (finger.busy) finger.up(); scroller.stop()
        val first = stage == null
        stage?.detach(); stage = next; finder.invalidate(); scroller.newDisplay()
        if (d.displayId == fresh) { fresh = -1; auto.arrived(d.displayId) }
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
        macro.stop()
        if (taps.on) {
            mapOff = foreground; if (autoPausedBy != null) { resumedIn = autoPausedBy; autoPausedBy = null }
            sync(); wake(); toast("Cursor. ${Pad.kind.pauseCombo}: volver a los botones", R.drawable.ic_gamepad); changed(); return
        }
        if (active && !typingInGame && Prefs.touchMap && mapOff == foreground) { mapOff = null; sync(); if (taps.on) { changed(); return } }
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
            AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED -> alerts.on(e)
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                finder.invalidate()
                val pkg = e.packageName?.toString() ?: return
                if (pkg == foreground || pkg == "com.android.systemui" || pkg == "android" || pkg == packageName && e.className != MainActivity::class.java.name) return
                val home = pkg in homes()
                if (pkg != packageName && !home && Apps.launch(this, pkg) == null) return
                foreground = pkg; atHome = home; appRules(); film.entered(if (home) "" else pkg); reading = 0f; if (!home) extras.appIcon(pkg)
                if (!home) { recent.remove(pkg); recent.add(0, pkg); while (recent.size > 14) recent.removeAt(recent.size - 1); Prefs.recent = recent }
                if (resumedIn != pkg) resumedIn = null
                if (mapOff != pkg) mapOff = null
                macro.stop(); stage?.tags?.hide(); stage?.focus?.hide(); stage?.editor?.finish()
                if (pendingEdit == pkg) { pendingEdit = null; h.postDelayed({ if (foreground == pkg) openTouchEditor() }, 2200) }
                val game = belongsToGame(pkg) && resumedIn != pkg
                if (game && autoPausedBy != pkg) {
                    if (typingInGame) closeKeyboard()
                    autoPausedBy = pkg
                    if (!Prefs.paused && Pad.connected) toast(if (Prefs.gameShortcuts) "A jugar. ${Pad.kind.label(PadButton.SELECT)} + ${Pad.kind.name(PadButton.Y)}: teclado" else "A jugar: ${Apps.name(this, pkg)}", R.drawable.ic_gamepad)
                    sync(); changed()
                } else if (!game && autoPausedBy != null) { if (typingInGame) closeKeyboard(); autoPausedBy = null; sync(); if (active && Pad.connected) wake(); changed() }
                else if (Prefs.touchMap || taps.on) { sync(); changed() }
            }
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> { finder.invalidate(); film.changed() }
        }
    }
    /** Pantallas de inicio (la del teléfono y la de DeX): no cuentan como apps normales, pero sí terminan un juego. */
    private fun homes() = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0).filter { it.priority >= 0 }.map {   // Ajustes trae una de emergencia, con prioridad negativa: esa no cuenta.
        it.activityInfo.packageName }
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
        s.openSwitcher(l, if (dir < 0) l.size - 1 else here.coerceAtMost(l.size))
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
        if (Gear.keyboard != null && !Prefs.kbWithPhysical) return   // Hay un teclado de verdad: no hace falta el de pantalla.
        val now = SystemClock.uptimeMillis()
        // En apps solo se abre si el campo se activó con un clic del control; en juegos, si se venía usando el control.
        if (active) { if (Prefs.autoKeyboard && now - lastClick < 3500) openKeyboard() }
        else if ((inGame || taps.on) && Prefs.gameKeyboard && !restarting && now - lastKey < 4000) openKeyboard()
    }
    fun openKeyboard() {
        stage?.let { if (it.wheel.open) it.wheel.hide(); if (it.switcher.open) cancelSwitch() }
        if (editing) return
        if ((inGame || taps.on) && !typingInGame) { typingInGame = true; Report.note("Teclado dentro del juego"); sync(); changed() }
        if (kb.open()) { scroller.stop(); wake(); nav.clear() } else if (typingInGame) { typingInGame = false; sync() }
    }
    /** Cierra lo que esté encima, para dejar libre la pantalla. */
    fun clearTop() { if (kb.open) closeKeyboard(); stage?.let { if (it.wheel.open) it.wheel.hide(); if (it.switcher.open) cancelSwitch(); if (it.clips.open) it.clips.hide(); it.tags.hide(); it.layouts.hide() } }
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
    private var pressing: PadButton? = null; private var foundBy = 0
    private var lastKey = 0L

    override fun onKeyEvent(e: KeyEvent): Boolean {
        val ours = Pad.isOurs(e.device)   // El control virtual del puente: en el juego hace las veces del real.
        if (!Pad.isPad(e.device) && !ours) return otherKey(e)
        if (!ours && !Pad.usable(e.device!!)) return false
        val down = e.action == KeyEvent.ACTION_DOWN
        if (alerts.finding && !ours) { if (down) { alerts.found(); foundBy = e.keyCode }; return true }
        if (foundBy == e.keyCode) { if (!down) foundBy = 0; return true }
        Pad.onRawKey?.let { it(e); return true }
        if ((taps.on || editing) && !ours && Pad.player(e.device) == 2) return second(e)
        lastKey = SystemClock.uptimeMillis(); if (e.repeatCount == 0 && !ours) glowKey(e, down)
        if (!ours && e.deviceId != Pad.device?.id) { Pad.use(e.device); sync(); extras.refresh(true); changed() }
        val b = Pad.buttonOf(e)
        if (b == null) { if (!Pad.dpadKey(e.keyCode, down)) return false; dirKeys(e.eventTime); if (taps.on || editing) return true; if (!active) return false; hat(); extras.used(); wake(); Pad.notifyChange(); return true }
        stage?.lifeEditor?.let { if (e.repeatCount == 0) it.key(b, down); return true }
        if (lifeFor.isNotEmpty() && !ours && e.repeatCount == 0 && lifeKey(b, down)) return true
        if (extras.teacher.on && !ours && e.repeatCount == 0 && extras.teacher.key(b, down)) return true
        if ((b == PadButton.LT || b == PadButton.RT) && Pad.hasTriggerAxes(e.device)) return active || taps.on || editing
        if (down && e.repeatCount > 0) return active || editing || taps.has(b.name) || b in swallowed
        // Cualquier botón detiene la macro que se está repitiendo.
        if (down && macro.playing) { macro.stop(); swallowed.add(b); return true }
        // Atajos dentro de un juego: el resto de los botones le llega al juego sin tocarlo.
        if (!down && swallowed.remove(b)) { held.remove(b); Pad.pressed.remove(b); return true }
        if (down && (inGame || taps.on) && !typingInGame && !editing && Prefs.gameShortcuts) Prefs.combos.firstOrNull { c -> c.game && c.canGame && c.time == 0 && b == c.buttons.last() && c.buttons.all { it == b || it in held } }?.let { c ->
            swallowed.add(b); if (taps.on) c.buttons.forEach { if (it != b) taps.key(it.name, false, 0) }; android.util.Log.i("PadCursor", "Atajo ${c.line}"); run(c.bind, true)
            return true
        }
        if (editing) { input(b, down, e.eventTime); return true }
        val was = active; val mapped = taps.on
        if (!was && down && (inGame || mapped)) buzz(Feel.GAME)
        val mine = mapped && taps.has(b.name)
        input(b, down, e.eventTime)
        return was || mine
    }
    private fun glowKey(e: KeyEvent, down: Boolean) {
        val b = Pad.buttonOf(e); if ((b == PadButton.LT || b == PadButton.RT) && Pad.hasTriggerAxes(e.device)) return
        (b?.name ?: when (e.keyCode) { KeyEvent.KEYCODE_DPAD_LEFT -> "LEFT"; KeyEvent.KEYCODE_DPAD_RIGHT -> "RIGHT"; KeyEvent.KEYCODE_DPAD_UP -> "UP"; KeyEvent.KEYCODE_DPAD_DOWN -> "DOWN"; else -> null })?.let { extras.glow.key(it, down); if (it != "LT" && it != "RT" || !Pad.hasTriggerAxes(e.device)) extras.thrill.key(it, down) }
    }
    /** Teclas de un teclado o un ratón de verdad: pasan de largo, salvo los botones laterales que se hayan cambiado. */
    private fun otherKey(e: KeyEvent): Boolean {
        val d = e.device ?: return false
        if (e.keyCode == KeyEvent.KEYCODE_BACK || e.keyCode == KeyEvent.KEYCODE_FORWARD) if (Pad.pointer(d)) {
            val b = Prefs.mouseSide(e.keyCode == KeyEvent.KEYCODE_BACK) ?: return false
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) { run(b, true); if (b.action.held) run(b, false) }
            return true
        }
        Gear.key(e)
        return false
    }

    override fun onMotionEvent(e: MotionEvent) {
        if (e.isFromSource(InputDevice.SOURCE_MOUSE)) { pointer(e); return }
        if (!e.isFromSource(InputDevice.SOURCE_JOYSTICK)) return
        Pad.onRawMotion?.let { it(e); return }
        if (!active && !taps.on && !editing) return
        if (Pad.isOurs(e.device) || e.device?.let { !Pad.usable(it) } == true) return
        if (!active && Pad.player(e.device) == 2) { extras.used(); secondMotion(e); return }
        if (e.deviceId != Pad.device?.id) {
            // Otro control solo toma el mando si de verdad se está moviendo.
            if (hypot(e.getAxisValue(MotionEvent.AXIS_X), e.getAxisValue(MotionEvent.AXIS_Y)) < 0.5f) return
            Pad.use(e.device); sync(); extras.refresh(true); changed()
        }
        lastMotion = SystemClock.uptimeMillis()
        if (lastMotion - e.eventTime > 150) android.util.Log.i("PadCursor", "Movimiento del control ${lastMotion - e.eventTime} ms tarde")
        extras.used()
        Pad.readMotion(e); dirKeys(e.eventTime); extras.triggers(Pad.lt, Pad.rt); extras.glow.hat(Pad.hatX, Pad.hatY)
        if (!active) {
            trigger(PadButton.LT, Pad.lt, e.eventTime); trigger(PadButton.RT, Pad.rt, e.eventTime)
            stage?.lifeEditor?.motion() ?: stage?.editor?.motion() ?: taps.motion(); Pad.notifyChange(); return
        }
        hat()
        trigger(PadButton.LT, Pad.lt, e.eventTime); trigger(PadButton.RT, Pad.rt, e.eventTime)
        Pad.notifyChange()
        wake()
    }
    private fun trigger(b: PadButton, v: Float, at: Long) {
        val on = b in held
        val limit = Prefs.trigger
        if (!on && v > limit) { if (macro.playing) macro.stop(); input(b, true, at) } else if (on && v < limit * 0.62f) input(b, false, at)
    }

    private fun button(b: PadButton, down: Boolean) {
        // Al pausar o seguir, Android reinicia su filtro y puede no avisar cuando se sueltan los botones:
        // por eso solo cuenta soltar lo que aquí se vio presionar.
        val known = if (down) held.add(b) else held.remove(b)
        if (down) Pad.pressed.add(b) else Pad.pressed.remove(b)
        Pad.notifyChange(); if (known) { if (down) { heldAt[b.name] = SystemClock.uptimeMillis(); Stats.pressed(b.name); startTimed(b.name) } else { heldAt.remove(b.name); if (dropTimed(b.name) && active) { holds.remove(b)?.let { h.removeCallbacks(it) }; spent.add(b); acted.remove(b) } } }
        if (down && PadButton.START in held && PadButton.SELECT in held) {
            holds.values.forEach { h.removeCallbacks(it) }; holds.clear(); acted.clear(); spent.clear(); stopRepeat()
            togglePause(); held.clear(); Pad.pressed.clear(); Pad.notifyChange(); return
        }
        if (!active || !known) return
        extras.used(); wake(); pressing = b
        if (film.takes && idle() && (down || b in filmed)) {
            val a = film.key(b)
            if (a != null) { if (down) { filmed.add(b); if (!combo(b.name)) { run(a, true); if (a.repeats) { again = Bind.of(a); h.postDelayed(repeater, 420) } } } else { filmed.remove(b); spent.remove(b); stopRepeat() }; return }
        }
        if (down && reading != 0f) { reading = 0f; readAt = SystemClock.uptimeMillis() }
        val free = idle(); val act = Rules.action(b).action
        // Los dos pequeños, y los que empiezan una combinación, actúan al soltar: así se pueden usar junto con otro.
        val dual = b == PadButton.START || b == PadButton.SELECT || (free && !act.held && act != PadAction.SWITCHER && Prefs.combos.any { c -> if (c.time > 0) b.name in c.keys else c.keys.dropLast(1).contains(b.name) })
        val twice = if (free && !act.held) Rules.twice(b) else null
        if (down) {
            if (free && combo(b.name)) return
            late.remove(b)?.let { h.removeCallbacks(it); if (twice != null) { acted.add(b); android.util.Log.i("PadCursor", "Dos veces $b"); begin(b, twice); return } }
            val second = if (free && !act.held) Rules.hold(b) else null
            if (second != null) {
                val r = Runnable { holds.remove(b); pressing = b; acted.add(b); begin(b, second) }
                holds[b] = r; h.postDelayed(r, Prefs.holdMs.toLong())
            } else if (!dual && twice == null) {
                // Puede ser el segundo de un atajo cuyo primer botón llega un instante después: se espera un parpadeo.
                if (free && !act.held && Prefs.combos.any { it.time == 0 && it.keys.last() == b.name }) { val r = Runnable { holds.remove(b); pressing = b; acted.add(b); press(b) }; holds[b] = r; h.postDelayed(r, 80) }
                else { acted.add(b); press(b) }
            }
        } else {
            holds.remove(b)?.let { h.removeCallbacks(it) }
            when {
                spent.remove(b) -> { late.remove(b)?.let { h.removeCallbacks(it) }; stopRepeat(); started.remove(b)?.let { if (it.action.held) run(it, false) } }
                acted.remove(b) -> release(b)
                twice != null -> { val r = Runnable { late.remove(b); pressing = b; press(b); release(b) }; late[b] = r; h.postDelayed(r, Prefs.twiceMs.toLong()) }
                else -> { press(b); release(b) }
            }
        }
    }
    /** No hay teclado, rueda ni cambiador abiertos: los botones hacen lo suyo. */
    private fun idle() = stage?.let { !it.wheel.open && !it.switcher.open && !it.help.open && !it.clips.open && !it.tags.open && !it.layouts.open && !it.ink.drawing } == true && !mover.on && !kb.open
    /** Botones que ya hicieron su acción al presionarse. */
    private val acted: EnumSet<PadButton> = EnumSet.noneOf(PadButton::class.java)
    /** Botones gastados en una combinación: al soltarlos ya no hacen nada. */
    private val spent: EnumSet<PadButton> = EnumSet.noneOf(PadButton::class.java)
    /** Toques sueltos que esperan por si viene el segundo. */
    private val late = EnumMap<PadButton, Runnable>(PadButton::class.java)

    // ---- Combinaciones
    /** Último toque de la cruceta que todavía no ve ningún cuadro: así uno muy rápido no se pierde aunque el equipo esté ocupado. */
    private var quickX = 0; private var quickY = 0
    private var hatName: String? = null; private var hatSpent = false
    private fun hat() {
        val n = if (Pad.hatX < 0) "LEFT" else if (Pad.hatX > 0) "RIGHT" else if (Pad.hatY < 0) "UP" else if (Pad.hatY > 0) "DOWN" else null
        if (n != hatName) { hatName?.let { heldAt.remove(it); dropTimed(it) }; hatName = n; if (n != null) { heldAt[n] = SystemClock.uptimeMillis(); startTimed(n) }; if (n == null) { if (hatSpent) stopRepeat(); hatSpent = false } else if (stage?.tags?.open == true) { hatSpent = true; tagKey(n) } else if (idle() && combo(n)) hatSpent = true else if (film.takes && idle()) { hatSpent = true; val a = film.dir(Combo.dir(n)!!); run(a, true); again = Bind.of(a); h.postDelayed(repeater, 480) } }
        if (hatSpent) { Pad.hatX = 0; Pad.hatY = 0 }
        if (Pad.hatX != 0 || Pad.hatY != 0) { quickX = Pad.hatX; quickY = Pad.hatY }
    }
    /** Busca la combinación más larga que se complete con [last] y la hace. */
    private fun combo(last: String): Boolean {
        val now = SystemClock.uptimeMillis(); val dragging = started.values.any { it.action == PadAction.CLICK }
        // Presionados casi a la vez no importa cuál entró primero.
        fun ready(c: Combo) = c.time == 0 && last in c.keys && c.keys.all { k -> k == last || isDown(k) } && (last == c.keys.last() || !dragging && c.keys.all { now - (heldAt[it] ?: 0L) < 170 })
        val c = Prefs.combos.filter(::ready).maxByOrNull { it.keys.size * 2 + if (last == it.keys.last()) 1 else 0 } ?: return false
        fire(c, last); return true
    }
    private val heldAt = HashMap<String, Long>(); private val filmed: EnumSet<PadButton> = EnumSet.noneOf(PadButton::class.java)
    private fun isDown(k: String) = k == hatName || Combo.button(k)?.let { it in held } == true

    // ---- Atajos que se mantienen un rato
    private class Wait(val c: Combo, val at: Long) { var told = 0 }
    private val waits = ArrayList<Wait>()
    private fun startTimed(k: String) {
        for (c in Prefs.combos) if (c.time > 0 && k in c.keys && c.keys.all { it == k || isDown(it) } && waits.none { it.c === c } && (if (active) idle() else c.game && c.canGame && Prefs.gameShortcuts)) waits.add(Wait(c, SystemClock.uptimeMillis()))
        if (waits.isNotEmpty() && !h.hasCallbacks(timer)) h.postDelayed(timer, 60)
    }
    /** Regresa true si ya se había avisado la cuenta: entonces soltar es arrepentirse, y el botón no hace lo de siempre. */
    private fun dropTimed(k: String): Boolean { val l = waits.filter { k in it.c.keys }; waits.removeAll(l.toSet()); return l.any { it.told > 0 } }
    private val timer = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            for (w in waits.toList()) {
                val left = w.at + w.c.time - now
                if (left <= 0) { waits.remove(w); if (active || !Prefs.paused || w.c.bind.action == PadAction.PAD_OFF) fire(w.c, w.c.keys.last(), true) }
                // Los largos van diciendo cuánto falta.
                else if (w.c.time >= 1800 && now - w.at > 700) { val s = ((left + 999) / 1000).toInt(); if (s != w.told) { w.told = s; toast("${w.c.bind.short(this@PadService)} en $s. Suelta para cancelar", w.c.bind.action.icon) } }
            }
            if (waits.isNotEmpty()) h.postDelayed(this, 40)
        }
    }
    private fun fire(c: Combo, last: String, timed: Boolean = false) {
        waits.removeAll { it.c !== c && it.c.keys.any { k -> k in c.keys } && !timed }
        for (b in c.buttons) { holds.remove(b)?.let { h.removeCallbacks(it) }; late.remove(b)?.let { h.removeCallbacks(it) }; started.remove(b)?.let { if (it.action.held) run(it, false) }; acted.remove(b); if (active) spent.add(b) }
        pressing = null; android.util.Log.i("PadCursor", "Atajo ${c.line}"); run(c.bind, true)
        val by = Combo.button(last)
        if (c.bind.action.held) { if (by != null) started[by] = c.bind else run(c.bind, false) }
        else if (c.bind.action.repeats && active) { again = c.bind; h.postDelayed(repeater, 420) }
    }
    private var again: Bind? = null
    private val repeater = object : Runnable { override fun run() { val b = again ?: return; run(b, true); h.postDelayed(this, 140) } }
    private fun stopRepeat() { again = null; h.removeCallbacks(repeater) }

    private fun begin(b: PadButton, a: Bind) { started[b] = a; run(a, true) }
    private fun press(b: PadButton) {
        val s = stage ?: return; val wheel = s.wheel
        s.copyBar?.let { c -> if (b == PadButton.B) { s.closeCopy(); buzz(Feel.MOVE); return }; if (b == PadButton.A && c.sel >= 0) { c.press(); return } }
        when {
            s.help.open -> s.help.hide()
            s.tags.open -> when (b) {
                PadButton.B, PadButton.MODE -> s.tags.hide()
                PadButton.START -> if (s.tags.places) { savePlace(); showPlaces() } else s.tags.hide()
                PadButton.SELECT -> if (s.tags.places && s.tags.count > 0) { s.tags.removing = !s.tags.removing; buzz(Feel.MOVE) } else s.tags.hide()
                else -> tagKey(b.name)
            }
            s.layouts.open -> when (b) {
                PadButton.A -> { val l = s.layouts.current; s.layouts.hide(); buzz(); if (l == null) windows.save() else windows.open(l.id) }
                PadButton.Y -> s.layouts.current?.let { l -> s.layouts.hide(); windows.save(l.id) }
                PadButton.X -> s.layouts.current?.let { l -> com.lalocf.padcursor.core.Layouts.delete(l.id); s.layouts.reload(); buzz(Feel.MOVE) }
                else -> s.layouts.hide()
            }
            s.clips.open -> when (b) {
                PadButton.A -> { val t = s.clips.current; s.clips.hide(); if (t != null) { if (text.insert(t)) { buzz(); toast("Pegado", R.drawable.ic_paste) } else toast("Toca primero dónde escribir", R.drawable.ic_text) } }
                PadButton.X -> { Clips.remove(s.clips.index); s.clips.reload(); buzz(Feel.MOVE) }
                PadButton.Y -> { Clips.pin(s.clips.index); s.clips.reload(); buzz(Feel.MOVE) }
                PadButton.LB, PadButton.RB -> { s.clips.step(if (b == PadButton.LB) -4 else 4); buzz(Feel.MOVE) }
                else -> s.clips.hide()
            }
            wheel.open -> when (b) {
                PadButton.A -> { val a = wheel.current(); if (a != null) { wheel.hide(); buzz(); viaWheel = true; run(a, true); run(a, false); viaWheel = false } }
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
            else -> begin(b, Rules.action(b))
        }
        wake()
    }
    private fun release(b: PadButton) {
        started.remove(b)?.let { if (it.action.held) run(it, false) }
        if (kb.open) kb.release(b)
        // Como Alt + Tab: si se movió la cruceta sin soltar el botón, al soltarlo se entra a la app.
        if (b == switchBy && stage?.switcher?.open == true && switchMoved && Pad.hatX == 0) commitSwitch()
    }

    private var viaWheel = false

    // ---------------------------------------------------------------- Pad táctil de PlayStation
    private var otherMouse = false; private var padSeen = false
    private var padDown = 0; private var padX = 0f; private var padY = 0f; private var padScrollX = 0f; private var padScrollY = 0f; private var padScrollAt = 0L; private var padT = 0L

    // El pad leído directo, sin que pase por Android.
    fun padAlive(now: Long) { Pad.touchAt = now; extras.used(); wake(); Pad.notifyChange() }
    fun padButton(down: Boolean) { if (down) { pressing = PadButton.PAD; Pad.pressed.add(PadButton.PAD); Stats.pressed("PAD"); if (film.takes) run(PadAction.PLAY_PAUSE, true) else { press(PadButton.PAD); padHeld = true } } else { Pad.pressed.remove(PadButton.PAD); if (padHeld) { padHeld = false; release(PadButton.PAD) } }; Pad.notifyChange() }
    private var padHeld = false
    /** dx y dy, en anchos del pad ya con su aceleración. */
    fun padMove(dx: Float, dy: Float) {
        val s = stage ?: return; if (!active) return; glide = null; val k = minOf(s.w, s.h) * 1.15f * Prefs.speed(s.kind) * appSpeed * (if (slow) Prefs.slowPower else 1f) * (if (fast) Prefs.fastPower else 1f); val mx = dx * k; val my = dy * k
        if (s.focus.on) { s.focus.hide(); s.cursor.shown = true }; if (film.on) film.moved(); s.moveTo(s.x + mx, s.y + my); Stats.moved(hypot(mx, my), s.dpi); if (clicking) dragged(); lens.follow(); macro.moved(); hover(s, true); wake()
    }
    fun padScroll(vx: Float, vy: Float, now: Long) { padScrollX = vx.coerceIn(-1f, 1f); padScrollY = vy.coerceIn(-1f, 1f); padScrollAt = now; wake() }

    /** Android entrega el pad como un mouse: posición de la flecha, clics y gestos de dos dedos. */
    private fun pointer(e: MotionEvent) {
        if (!Pad.isPadTouch(e.device)) { otherMouse = true; padPointer.arrowBack(); Report.note("Se usa también otro mouse: ${e.device?.name}"); h.post { sync() }; return }
        val s = stage ?: return
        if (!active) return
        if (padDown == 0) padPointer.hideArrow()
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
    /** Con el clic mantenido, el otro joystick también arrastra: así se desliza sin soltar el botón. */
    private var clickedAt = 0L; private var sliding = false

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
        scroller.stop(); glide?.let { if (s.focus.on) s.moveTo(it[0], it[1]) }; glide = null; s.focus.tap()
        clicking = true; clickedAt = SystemClock.uptimeMillis(); sliding = false; s.cursor.pressed_ = true; buzz(); extras.clicked()
        if (systemPointer) { proDown = 1; Motor.mouse(0, 0, 1); return }
        onKeys = s.keyboardTouch(MotionEvent.ACTION_DOWN)
        if (onKeys) return
        if (pro) { proDown = 1; proTouch = !asMouse; Motor.pointer(MotorServer.DOWN, s.display.displayId, s.screenX, s.screenY, 1, proTouch); return }
        touch = Touch(s.display.displayId, s.screenX, s.screenY)
        finger.down(s.display.displayId, s.screenX, s.screenY)
    }
    fun clickUp() {
        if (!clicking) return
        clicking = false; stage?.cursor?.pressed_ = false
        // Ya se entró: el marco se va y en la pantalla siguiente se vuelve a empezar desde ahí.
        stage?.let { s -> if (s.focus.on) h.postDelayed({ if (stage === s) { s.focus.hide(); finder.invalidate() } }, 200) }
        if (onKeys) { onKeys = false; stage?.keyboardTouch(MotionEvent.ACTION_UP); return }
        if (proDown != 0) { proUp(false); lastClick = SystemClock.uptimeMillis(); finder.invalidate(); return }
        lastClick = SystemClock.uptimeMillis(); finder.invalidate()
        val t = touch
        if (t != null && t.cutAt != 0L) finishCut(t) else { t?.released = true; finger.up() }
    }
    private fun dragged() {
        val s = stage ?: return
        if (onKeys) { s.keyboardTouch(MotionEvent.ACTION_MOVE); return }
        if (proDown != 0) return   // Se manda junto con el movimiento, en cada cuadro.
        val t = touch ?: return
        t.add(s.screenX, s.screenY)
        if (t.cutAt == 0L) finger.move(s.screenX, s.screenY)
    }

    /** Arrastra algo que no está bajo el cursor (la barra de una ventana), con los mismos cuidados que un clic. */
    fun dragFrom(x: Float, y: Float) { val s = stage ?: return; touch = Touch(s.display.displayId, x, y); finger.down(s.display.displayId, x, y) }
    fun dragTo(x: Float, y: Float) { val t = touch ?: return; t.add(x, y); if (t.cutAt == 0L) finger.move(x, y) }
    fun dragEnd() { val t = touch ?: run { finger.up(); return }; if (t.cutAt != 0L) finishCut(t) else { t.released = true; finger.up() } }

    // Con el motor avanzado: botón de mouse presionado (1 izquierdo, 2 derecho) y si se está tocando como dedo.
    private var proDown = 0; private var proTouch = false; private var hoverX = -1f; private var hoverY = -1f
    private fun proUp(cancel: Boolean) {
        val s = stage; proDown = 0
        if (systemPointer || s == null) Motor.mouse(0, 0, 0) else Motor.pointer(if (cancel) MotorServer.CANCEL else MotorServer.UP, s.display.displayId, s.screenX, s.screenY, 1, proTouch)
    }
    /** Avisa a las apps por dónde anda el cursor: así salen la barra de tareas, los botones de la ventana y las ayudas. */
    private fun hover(s: Stage, pushing: Boolean) {
        // Al empujar contra la orilla se sigue avisando aunque ya no avance, como un mouse de verdad: con eso Android levanta las barras.
        if (!pro || systemPointer || (!pushing && s.screenX == hoverX && s.screenY == hoverY)) return
        hoverX = s.screenX; hoverY = s.screenY
        if (proDown != 0) Motor.pointer(MotorServer.MOVE, s.display.displayId, hoverX, hoverY, proDown, proTouch) else if (!onKeys) Motor.pointer(MotorServer.HOVER, s.display.displayId, hoverX, hoverY)
    }
    private fun rightClick() {
        val s = stage ?: return
        if (!pro) { run(PadAction.LONG_PRESS, true); return }
        flashPress()
        if (systemPointer) { Motor.mouse(0, 0, 2); h.postDelayed({ Motor.mouse(0, 0, 0) }, 40); return }
        val id = s.display.displayId; val x = s.screenX; val y = s.screenY
        Motor.pointer(MotorServer.DOWN, id, x, y, 2); h.postDelayed({ Motor.pointer(MotorServer.UP, id, x, y, 2) }, 40)
    }
    /** Toque de dedo sostenido o doble, sin que el joystick lo corte. */
    private fun proTap(times: Int, hold: Long) {
        val s = stage ?: return; val id = s.display.displayId; val x = s.screenX; val y = s.screenY; flashPress()
        for (i in 0 until times) { val t = i * 130L; h.postDelayed({ if (systemPointer) Motor.mouse(0, 0, 1) else Motor.pointer(MotorServer.DOWN, id, x, y, 1, !asMouse) }, t); h.postDelayed({ if (systemPointer) Motor.mouse(0, 0, 0) else Motor.pointer(MotorServer.UP, id, x, y, 1, !asMouse) }, t + hold) }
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

    fun run(b: Bind, down: Boolean) {
        if (b.keys != null) { if (down) { if (!pro) toast("Las teclas de computadora necesitan el modo avanzado", R.drawable.ic_keys) else { Motor.key(b.keys.code, stage?.display?.displayId ?: 0, b.keys.mods); buzz(); finder.invalidate() } } }
        else if (b.layout > 0) { if (down) { windows.open(b.layout); buzz() } }
        else if (b.app != null) { if (down) { launchApp(b.app); buzz() } }
        else if (b.text != null) { if (down) { if (!text.insert(b.text)) toast("Toca primero dónde escribir", R.drawable.ic_text) else buzz() } }
        else if (b.macro > 0) { if (down) macro.play(b.macro) }
        else run(b.action, down)
    }

    fun run(a: PadAction, down: Boolean) {
        val s = stage ?: return
        when (a) {
            PadAction.CLICK -> { if (down) clickDown() else clickUp(); return }
            PadAction.SLOW -> { slow = down; return }
            PadAction.FAST -> { fast = down; return }
            PadAction.GYRO -> { if (down && !Pad.hasGyro) toast("Tu control no informa su inclinación", R.drawable.ic_gyro) else extras.gyroHeld = down; return }
            PadAction.GESTURE -> { if (down) { if (systemPointer) { inkX = s.w / 2f; inkY = s.h / 2f } else { inkX = s.x; inkY = s.y }; glide = null; s.startInk() } else drawn(); return }
            PadAction.WINDOW -> { if (down) { if (mover.begin()) { scroller.stop(); nav.clear(); buzz() } } else if (mover.on) { mover.end(); finder.invalidate() }; return }
            PadAction.TURBO -> { if (down) { turbo = true; clicker.run() } else stopTurbo(); return }
            else -> if (!down) return
        }
        val id = s.display.displayId
        when (a) {
            PadAction.RIGHT_CLICK -> rightClick()
            PadAction.LONG_PRESS -> if (pro) { if (asMouse || systemPointer) rightClick() else proTap(1, ViewConfiguration.getLongPressTimeout() + 200L) } else { flashPress(); finger.play(id, VirtualFinger.tap(s.screenX, s.screenY, 0, ViewConfiguration.getLongPressTimeout() + 200L)) { tapPlanB(id, PointF(s.screenX, s.screenY), true) } }
            PadAction.DOUBLE_CLICK -> if (pro) proTap(2, 40) else { flashPress(); val x = s.screenX; val y = s.screenY; fun twice(n: Int) { finger.play(id, VirtualFinger.tap(x, y, 0, 40), VirtualFinger.tap(x, y, 130, 40)) { if (n > 0) whenQuiet { twice(n - 1) } } }; twice(3) }
            PadAction.CENTER -> glideTo(s.w / 2f, s.h / 2f)
            PadAction.ZOOM_IN -> pinch(0.05f, 0.20f)
            PadAction.ZOOM_OUT -> pinch(0.20f, 0.05f)
            PadAction.PAGE_UP -> page(-1)
            PadAction.PAGE_DOWN -> page(1)
            PadAction.KEYBOARD -> openKeyboard()
            // Si no hay nada marcado, se copia lo que esté bajo el cursor.
            PadAction.COPY -> text.copy(false) { ok -> if (ok) { toast("Copiado", R.drawable.ic_copy); offer(text.lastCopied) } else if (kb.open) toast("Selecciona primero el texto", R.drawable.ic_copy) else copyAny() }
            PadAction.COPY_ANY -> { copyAny(); return }
            PadAction.DICTATE -> { dictate(); return }
            PadAction.CONSOLE -> { com.lalocf.padcursor.ui.Console.open(this); return }
            PadAction.FAR -> { startActivity(Intent(this, com.lalocf.padcursor.ui.FarPad::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return }
            PadAction.PASTE -> text.menu(android.R.id.paste)
            PadAction.CUT -> text.copy(true) { ok -> toast(if (ok) "Cortado" else "Selecciona primero el texto", R.drawable.ic_cut) }
            PadAction.CLIPS -> if (!Prefs.clipsOn) toast("El historial de copiado está apagado", R.drawable.ic_clips) else { scroller.stop(); nav.clear(); s.openClips() }
            PadAction.LENS -> if (systemPointer) toast("La lupa funciona con el cursor de PadCursor", R.drawable.ic_lens) else { Prefs.lens = !Prefs.lens; toast(if (Prefs.lens) "Lupa encendida" else "Lupa apagada", R.drawable.ic_lens) }
            PadAction.TAGS -> { showTags(); return }
            PadAction.PLACES -> if (systemPointer) toast("Tus lugares funcionan con el cursor de PadCursor", R.drawable.ic_place) else showPlaces()
            PadAction.PLACE_SAVE -> savePlace()
            PadAction.PLACE_NEXT -> nextPlace()
            PadAction.LAYOUTS -> { scroller.stop(); nav.clear(); s.openLayouts(); wake() }
            PadAction.KEYS -> toast("Elige qué teclas en PadCursor, en Botones", R.drawable.ic_keys)
            PadAction.FORWARD -> seek(10_000)
            PadAction.REWIND -> seek(-10_000)
            PadAction.TOUCH_EDIT -> { openTouchEditor(); return }
            PadAction.MACRO_REC -> { if (!macro.playing) macro.toggle(viaWheel); return }
            PadAction.MACRO -> toast("Elige qué macro en PadCursor, en Herramientas", R.drawable.ic_macro)
            PadAction.PAD_VIEW -> { Prefs.padView = !Prefs.padView; toast(if (Prefs.padView) "Control en pantalla" else "Control escondido", R.drawable.ic_pad_view) }
            PadAction.SELECT_ALL -> text.menu(android.R.id.selectAll)
            PadAction.DRAG_LOCK -> { if (clicking) clickUp() else { clickDown(); toast("Arrastrando. Repite el botón para soltar", R.drawable.ic_drag) }; return }
            PadAction.AUTO_SCROLL -> { if (reading == 0f && SystemClock.uptimeMillis() - readAt > 600) { reading = 0.16f; toast("Bajando solo. Cualquier botón lo detiene", R.drawable.ic_auto_scroll) } else reading = 0f; wake(); buzz(); return }
            PadAction.TO_TOP -> far(-1)
            PadAction.TO_BOTTOM -> far(1)
            PadAction.ASSIST -> runCatching { startActivity(Intent(Intent.ACTION_VOICE_COMMAND).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { toast("Este equipo no tiene asistente", R.drawable.ic_mic) }
            PadAction.FLASHLIGHT -> torch()
            PadAction.BRIGHT_UP, PadAction.BRIGHT_DOWN -> if (!pro) toast("El brillo de la pantalla necesita el modo avanzado", R.drawable.ic_bright_up) else Motor.bright(if (a == PadAction.BRIGHT_UP) 8 else -8)?.let { toast("Brillo: $it%", R.drawable.ic_bright_up) }
            PadAction.CLOSE_APP -> if (!pro) toast("Cerrar apps necesita el modo avanzado", R.drawable.ic_close) else if (foreground.isEmpty() || foreground == packageName || atHome) toast("Aquí no hay nada que cerrar", R.drawable.ic_close) else { val p = foreground; performGlobalAction(GLOBAL_ACTION_HOME); h.postDelayed({ Motor.closeApp(p) }, 350); toast("${Apps.name(this, p)} cerrada", R.drawable.ic_close) }
            PadAction.HELP -> { scroller.stop(); nav.clear(); s.openHelp() }
            PadAction.PROFILE -> Profiles.next().let { toast(if (it == null) "Todavía no guardas ningún perfil" else "Perfil: $it", R.drawable.ic_profile) }
            PadAction.PAD_OFF -> { padOff(); return }
            PadAction.SAVER -> { Prefs.saver = if (Prefs.saver == Saver.ON) Saver.AUTO else Saver.ON; toast(if (Prefs.saver == Saver.ON) "Ahorro de batería activado" else "Ahorro solo con poca batería", R.drawable.ic_leaf) }
            PadAction.LIGHT_UP, PadAction.LIGHT_DOWN -> padLight(if (a == PadAction.LIGHT_UP) 0.12f else -0.12f)
            PadAction.GYRO_ON -> if (!Pad.hasGyro) toast("Tu control no informa su inclinación", R.drawable.ic_gyro) else { Prefs.gyro = if (Prefs.gyro == GyroUse.ALWAYS) GyroUse.HOLD else GyroUse.ALWAYS; toast(if (Prefs.gyro == GyroUse.ALWAYS) "Giroscopio encendido" else "Giroscopio apagado", R.drawable.ic_gyro) }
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
            PadAction.WHEEL -> { macro.wheel(pressing); scroller.stop(); nav.clear(); s.openWheel() }
            PadAction.BATTERY -> toast(Pad.batteryText?.let { "Batería: $it" + if (Pad.charging) ", cargando" else "" } ?: "Tu control no informa la batería a Android", R.drawable.ic_battery)
            PadAction.LIGHT -> if (Pad.hasLight) { extras.nextColor(); toast("Color de luz cambiado", R.drawable.ic_light) } else toast("Este control no deja cambiar su luz", R.drawable.ic_light)
            PadAction.POINTER -> if (!pro) toast("El cursor del sistema necesita el modo avanzado", R.drawable.ic_cursor) else { Prefs.pointer = if (Prefs.pointer == PointerMode.APP) PointerMode.SYSTEM else PointerMode.APP; toast("Cursor: ${Prefs.pointer.title.lowercase()}", R.drawable.ic_cursor) }
            PadAction.NEXT_DISPLAY -> nextDisplay()
            PadAction.FILM -> { film.toggle(); return }
            PadAction.FIND_PAD -> { alerts.find(); return }
            PadAction.GAME_PANEL -> { Prefs.gamePanel = !Prefs.gamePanel; toast(if (!Prefs.gamePanel) "Panel de juego escondido" else if (inGame || taps.on) "Panel de juego encendido" else "Panel encendido: sale al abrir un juego", R.drawable.ic_gauge) }
            PadAction.PAUSE -> togglePause()
            PadAction.OPEN_APP -> startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), ActivityOptions.makeBasic().setLaunchDisplayId(id).toBundle())
            else -> return
        }
        finder.invalidate(); buzz()
    }
    // ---- Copiar lo que se señala
    private var saidAt = 0L; private var said: List<ElementFinder.Said> = emptyList(); private var saidN = 0; private var saidX = 0f; private var saidY = 0f
    /** La primera vez copia lo señalado; repetido enseguida, el bloque, y luego toda la pantalla. */
    private fun copyAny() {
        val s = stage ?: return; val now = SystemClock.uptimeMillis(); val x = if (s.focus.on) glide?.get(0) ?: s.x else s.x; val y = if (s.focus.on) glide?.get(1) ?: s.y else s.y
        if (systemPointer) { toast("Esto funciona con el cursor de PadCursor", R.drawable.ic_copy_any); return }
        if (now - saidAt < 4500 && said.size > saidN + 1 && hypot(x - saidX, y - saidY) < 14f * s.unit) { saidN++; copied(s); return }
        finder.textAt(s.display.displayId, (x + s.offX).toInt(), (y + s.offY).toInt()) { l ->
            if (stage !== s) return@textAt
            said = l; saidN = 0; saidX = x; saidY = y; if (l.isEmpty()) { saidAt = 0L; toast("Aquí no hay texto que se pueda leer", R.drawable.ic_copy_any); return@textAt }; copied(s)
        }
    }
    /** Ya hay permiso para el micrófono: sigue lo que se había pedido. */
    fun dictate() { if (!kb.open) openKeyboard(); if (kb.open) kb.dictate() }
    fun dictated(t: String) { if (!kb.open) openKeyboard(); if (kb.open) kb.write(t) }
    /** Traducir, buscar, abrir o compartir lo que se copió. */
    private fun offer(t: String?) {
        val s = stage ?: return; if (!Prefs.copyMenu || t.isNullOrBlank() || kb.open || inGame || typingInGame) return
        s.offer(t) { u -> if (u == null) return@offer; buzz(); val o = ActivityOptions.makeBasic().setLaunchDisplayId(s.display.displayId).toBundle()
            for (i in u.go) { if (runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), o) }.isSuccess) { Report.note("Lo copiado: ${u.title}"); return@offer } }; toast("Ninguna app de este equipo puede hacer eso", R.drawable.ic_info) }
    }
    private fun copied(s: Stage) {
        val t = said[saidN]; saidAt = SystemClock.uptimeMillis(); Clips.add(t.text)
        runCatching { getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("PadCursor", t.text)) }.onFailure { Report.note("Copiar: $it") }
        offer(t.text); s.focusOn(t.at); h.postDelayed({ if (SystemClock.uptimeMillis() - saidAt >= 1300) s.focus.hide() }, 1350)
        val short = t.text.replace('\n', ' ').let { if (it.length > 34) it.take(33).trimEnd() + "…" else it }; toast(if (said.size > saidN + 1) "Copiado: $short. Repite para más" else if (saidN > 0) "Copiado todo, ${t.text.length} letras" else "Copiado: $short", R.drawable.ic_copy_any); buzz()
    }

    // ---- Etiquetas y lugares
    private fun showTags() {
        val s = stage ?: return; scroller.stop(); nav.clear(); glide = null; val t0 = SystemClock.uptimeMillis()
        finder.all(s.display.displayId) { l ->
            if (stage !== s || !active || kb.open || s.tags.open) return@all
            val x = s.screenX; val y = s.screenY; val near = l.sortedBy { hypot(it.exactCenterX() - x, it.exactCenterY() - y) }.take(Tags.most); val codes = Tags.codes(near.size)
            Report.note("Etiquetas: ${near.size} en ${SystemClock.uptimeMillis() - t0} ms")
            if (near.isEmpty()) { toast("Esta app no dice dónde están sus botones", R.drawable.ic_tag); return@all }
            s.tags.show(near.mapIndexed { i, r -> val b = Rect(r).apply { offset(-s.offX.toInt(), -s.offY.toInt()) }; Tag(b.exactCenterX(), b.exactCenterY(), codes[i], b) }, false); s.showTags(); s.cursor.shown = false; s.focus.hide(); buzz()
        }
    }
    private fun wideNow() = stage?.let { it.w > it.h } == true
    private fun placeApp() = if (atHome || foreground.isEmpty()) "inicio" else foreground
    private fun showPlaces() {
        val s = stage ?: return; scroller.stop(); nav.clear(); val l = Places.get(placeApp(), wideNow()); val was = s.tags.open && s.tags.removing
        s.tags.show(l.mapIndexed { i, p -> Tag(p[0] * s.w, p[1] * s.h, listOf(Places.KEYS[i])) }, true, listOf(PadButton.START to "Guardar aquí") + (if (l.isEmpty()) emptyList() else listOf(PadButton.SELECT to "Quitar")) + (PadButton.B to "Cerrar"), "Todavía no guardas ninguno en esta app"); s.showTags()
        if (was && l.isNotEmpty()) s.tags.removing = true
    }
    private fun savePlace() { val s = stage ?: return; val n = Places.add(placeApp(), wideNow(), s.x / s.w, s.y / s.h); toast(if (n > 0) "Lugar $n guardado" else "Ya tienes ${Places.MOST} en esta app. Quita uno primero", R.drawable.ic_place_add) }
    private var placeAt = 0
    private fun nextPlace() {
        val s = stage ?: return; val l = Places.get(placeApp(), wideNow()); if (l.isEmpty()) { toast("Todavía no guardas lugares en esta app", R.drawable.ic_place); return }
        if (systemPointer) { toast("Tus lugares funcionan con el cursor de PadCursor", R.drawable.ic_place); return }
        // Si ya se está en uno, sigue el que viene después de ese.
        val here = l.indexOfFirst { hypot(it[0] * s.w - s.x, it[1] * s.h - s.y) < 12f * s.unit }; placeAt = (if (here >= 0) here + 1 else placeAt) % l.size
        val p = l[placeAt]; placeAt++; s.focus.hide(); glideTo(p[0] * s.w, p[1] * s.h)
    }
    private fun tagKey(k: String) {
        val s = stage ?: return; val v = s.tags; val t = v.key(k); buzz(Feel.MOVE); if (t == null) return
        if (v.places) { if (v.removing) { Places.remove(placeApp(), wideNow(), v.indexOf(t)); showPlaces() } else { v.hide(); glideTo(t.x, t.y) }; return }
        v.hide(); glide = null; val x = t.x; val y = t.y
        if (systemPointer) { val id = s.display.displayId; Motor.pointer(MotorServer.DOWN, id, x + s.offX, y + s.offY, 1, true); h.postDelayed({ Motor.pointer(MotorServer.UP, id, x + s.offX, y + s.offY, 1, true) }, 45); return }
        s.moveTo(x, y); wake(); h.postDelayed({ if (stage === s && active) { clickDown(); h.postDelayed({ clickUp() }, 45) } }, 60)
    }
    /** Con el modo avanzado se mueve la posición exacta; sin él, se le pide a la app con la tecla de adelantar. */
    private fun seek(ms: Int) {
        val r = if (pro) Motor.seek(ms) else null; if (pro && r != "ok") Report.note("Adelantar: $r")
        if (r != "ok") media(if (ms > 0) KeyEvent.KEYCODE_MEDIA_FAST_FORWARD else KeyEvent.KEYCODE_MEDIA_REWIND)
        toast(if (ms > 0) "10 segundos adelante" else "10 segundos atrás", if (ms > 0) R.drawable.ic_forward else R.drawable.ic_rewind)
    }

    // ---- Gestos dibujados
    private var inkX = 0f; private var inkY = 0f
    private fun drawn() {
        val s = stage ?: return; if (!s.ink.drawing) return
        val pts = ArrayList(s.ink.points); s.ink.finish(); val u = minOf(s.w, s.h) * 0.05f
        if (pts.maxOf { it[0] } - pts.minOf { it[0] } < u && pts.maxOf { it[1] } - pts.minOf { it[1] } < u) { toast("Dibuja más grande, sin soltar el botón", R.drawable.ic_draw); return }
        val f = Strokes.match(pts) ?: run { android.util.Log.i("PadCursor", "Gesto sin reconocer"); toast("No reconocí esa forma", R.drawable.ic_draw); return }
        val b = Strokes.bind(f.id); android.util.Log.i("PadCursor", "Gesto ${f.id}: ${b.key}")
        if (b.action == PadAction.NONE && b.app == null) { toast("${f.title}: no hace nada todavía", R.drawable.ic_draw); return }
        toast("${f.title}: ${b.short(this).lowercase()}", R.drawable.ic_draw); buzz()
        h.postDelayed({ run(b, true); if (b.action.held) run(b, false) }, 120)
    }

    // ---- Clics seguidos, lectura, linterna y luz
    private var turbo = false
    private val clicker = object : Runnable { override fun run() { if (!turbo) return; clickDown(); h.postDelayed({ clickUp() }, 35); h.postDelayed(this, 105) } }
    private fun stopTurbo() { turbo = false; h.removeCallbacks(clicker) }
    /** Velocidad con la que la página baja sola; 0 = quieta. */
    private var reading = 0f; private var readAt = 0L
    /** Sube o baja hasta que la lista ya no se mueva. */
    private fun far(d: Int, n: Int = 0) {
        val s = stage ?: return
        finder.scrollAt(s.display.displayId, s.screenX.toInt(), s.screenY.toInt(), 0, d) { ok -> if (ok && n < 60) h.postDelayed({ far(d, n + 1) }, 45) else if (n == 0) page(d) }
    }
    private var torchOn = false
    private fun torch() {
        val m = getSystemService(CameraManager::class.java)
        runCatching { val id = m.cameraIdList.first { m.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }; torchOn = !torchOn; m.setTorchMode(id, torchOn) }
            .onSuccess { toast(if (torchOn) "Linterna encendida" else "Linterna apagada", R.drawable.ic_flashlight) }.onFailure { torchOn = false; toast("Este equipo no tiene linterna", R.drawable.ic_flashlight) }
    }
    private fun padLight(d: Float) {
        if (Pad.hasLight || Pad.hasDimmer) { Prefs.lightPower = (Prefs.lightPower + d).coerceIn(0.05f, 1f); toast("Luz del control: ${(Prefs.lightPower * 100).roundToInt()}%", R.drawable.ic_light) }
        else if (XboxLight.state == XboxLight.State.READY) { Prefs.xboxLevel = (Prefs.xboxLevel + d).coerceIn(0f, 1f); Prefs.xboxOn = true; XboxLight.apply(); toast("Luz del logo: ${(Prefs.xboxLevel * 100).roundToInt()}%", R.drawable.ic_light) }
        else toast(if (Pad.kind == PadKind.XBOX) "La luz de Xbox solo cambia con el cable puesto" else "Este control no deja cambiar su luz", R.drawable.ic_light)
    }

    /** Orillas de la ventana suelta que está bajo el cursor, o null si la app ocupa toda la pantalla. */
    fun windowUnder(s: Stage): Rect? {
        val b = Rect(); val x = s.screenX.toInt(); val y = s.screenY.toInt()
        for (w in runCatching { windowsOnAllDisplays.get(s.display.displayId) }.getOrNull() ?: return null) {
            if (w.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) continue
            w.getBoundsInScreen(b); if (!b.contains(x, y)) continue
            return if (b.width() < s.w * 0.97f || b.height() < s.h * 0.8f) b else null
        }
        return null
    }
    /** Avanza o regresa una página donde está el cursor. */
    private fun page(d: Int) {
        val s = stage ?: return
        finder.scrollAt(s.display.displayId, s.screenX.toInt(), s.screenY.toInt(), 0, d) { ok ->
            if (!ok && !finger.busy) { val b = windowUnder(s); val top = if (b != null) b.top - s.offY else 0f; val high = b?.height()?.toFloat() ?: s.h.toFloat(); val len = high * 0.4f * -d; val y0 = top + high * (if (d > 0) 0.7f else 0.3f); finger.play(s.display.displayId, VirtualFinger.line(s.screenX, y0 + s.screenY - s.y, s.screenX, y0 + len + s.screenY - s.y, 220)) }
        }
    }

    private fun flashPress() { stage?.cursor?.pressed_ = true; h.postDelayed({ if (!clicking) stage?.cursor?.pressed_ = false }, 260) }
    /** Sin nada sonando, Android gasta el primer aviso en solo enseñar la barra; así cambia desde el primero. */
    private fun volume(dir: Int) { val am = getSystemService(AudioManager::class.java); if (am.mode == AudioManager.MODE_NORMAL) am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI) else am.adjustSuggestedStreamVolume(dir, AudioManager.STREAM_MUSIC, AudioManager.FLAG_SHOW_UI) }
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
    private val dpad = DirRepeater(300, 130, 60) { Prefs.menuSpeed }
    private val nav = DirRepeater(260, 105, 60) { Prefs.menuSpeed }

    private val hideCursor = Runnable { if (!kb.open && stage?.wheel?.open != true && !clicking) { lens.rest(); stage?.let { it.cursor.shown = false; it.focus.hide(); if (pro && !systemPointer) { Motor.pointer(MotorServer.LEAVE, it.display.displayId, it.screenX, it.screenY); hoverX = -1f } } } }
    private val letSleep = Runnable { stage?.keepOn(false) }
    /** Una pantalla de PadCursor toma el control directo: el cursor no hace falta. */
    fun tuck() { if (!kb.open) hideNow() }
    private fun hideNow() { timersAt = 0L; h.removeCallbacks(hideCursor); stage?.cursor?.shown = false; stage?.focus?.hide(); lens.rest(); stage?.keepOn(false) }

    /** Hubo actividad en el control: muestra el cursor, evita que se apague la pantalla y arranca la animación. */
    private var timersAt = 0L
    private fun wake() {
        val s = stage ?: return
        s.cursor.shown = !systemPointer && !(film.on && !film.peeking) && !s.wheel.open && !s.switcher.open && !s.help.open && !s.clips.open && !s.layouts.open && !(s.tags.open && !s.tags.places) && !s.focus.on   // El cursor taparía el centro de la rueda
        val now = SystemClock.uptimeMillis()
        if (now - timersAt > 400) {   // Los joysticks avisan cientos de veces por segundo: basta con renovar esto de vez en cuando.
            timersAt = now; s.keepOn(true)
            h.removeCallbacks(letSleep); h.postDelayed(letSleep, 45_000)
            h.removeCallbacks(hideCursor); if (Prefs.hideSeconds > 0) h.postDelayed(hideCursor, Prefs.hideSeconds * 1000L + 400)
        }
        if (!framing) { framing = true; lastFrame = 0; Choreographer.getInstance().postFrameCallback(this) }
    }
    /** El giroscopio se movió. */
    fun tilted() { if (active) wake() }

    private val v2 = FloatArray(2)
    /** Zona muerta circular y curva: moverlo poquito es preciso, a fondo es rápido. */
    private fun shape(x: Float, y: Float): Boolean {
        val m = hypot(x, y); val dz = Prefs.deadzone
        if (m <= dz) { v2[0] = 0f; v2[1] = 0f; return false }
        val k = ((m - dz) / (Prefs.outer - dz).coerceAtLeast(0.1f)).coerceIn(0f, 1f).pow(Prefs.curve) / m
        v2[0] = x * k; v2[1] = y * k
        return true
    }

    override fun doFrame(ns: Long) {
        val s = stage
        if (s == null || !active) { framing = false; return }
        // Con el equipo tibio se trabaja un cuadro sí y uno no.
        if (cool && s.display.refreshRate > 70f && lastFrame != 0L && ns - lastFrame < 12_000_000L) { Choreographer.getInstance().postFrameCallback(this); return }
        val dt = if (lastFrame == 0L) 0.008f else ((ns - lastFrame) / 1e9f).coerceIn(0.001f, 0.05f)
        lastFrame = ns
        val now = SystemClock.uptimeMillis()
        var moving = false
        val quick = Pad.hatX == 0 && Pad.hatY == 0 && (quickX != 0 || quickY != 0); if (quick) { Pad.hatX = quickX; Pad.hatY = quickY }; quickX = 0; quickY = 0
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

        if (s.copyBar != null && Pad.hatX != 0) { dpad.update(Pad.hatX, 0, now) { x, _ -> s.copyBar?.step(x); buzz(Feel.MOVE) }; Pad.hatX = 0; moving = true }
        if (s.help.open) { dpad.update(Pad.hatX, Pad.hatY, now) { _, _ -> s.help.hide() } }
        else if (s.switcher.open) {
            steps(true) { x, y -> if (x != 0) moveSwitch(x) else if (y > 0) cancelSwitch() else if (y < 0) commitSwitch() }
        } else if (s.clips.open) { steps(true) { _, y -> if (y != 0) { s.clips.step(y); buzz(Feel.MOVE) } }
        } else if (s.layouts.open) { steps(true) { _, y -> if (y != 0) { s.layouts.step(y); buzz(Feel.MOVE) } }
        } else if (s.tags.open && !s.tags.places) { if (hypot(px, py) > 0.6f || hypot(ox, oy) > 0.6f) s.tags.hide()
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
            val slide = clicking && !turbo && Prefs.dragOther && now - clickedAt >= Prefs.dragMs && !kb.open && !mover.on && !s.tags.open && !s.ink.drawing && hypot(ox, oy) > maxOf(Prefs.deadzone, hypot(px, py))
            if (slide && !sliding) { sliding = true; buzz(Feel.MOVE) }
            val cx = if (slide) ox else px; val cy = if (slide) oy else py; val on = shape(cx, cy)
            val max = minOf(s.w, s.h) * 1.55f * Prefs.speed(s.kind) * appSpeed * (if (slow) Prefs.slowPower else 1f) * (if (fast) Prefs.fastPower else 1f) * (if (slide) Prefs.dragSpeed else 1f) * rush(hypot(cx, cy), dt) * sticky(s, now, on)
            val tx = v2[0] * max; val ty = v2[1] * max * Prefs.ratioY
            val k = if (Prefs.smooth && Prefs.smoothing > 0.05f) 1f - Math.exp((-dt * (if (on) 22f else 38f) / Prefs.smoothing).toDouble()).toFloat() else 1f
            vx += (tx - vx) * k; vy += (ty - vy) * k
            if (on) glide = null
            var mx = 0f; var my = 0f
            if (abs(vx) + abs(vy) > 2f) { mx = vx * dt; my = vy * dt; moving = true } else { vx = 0f; vy = 0f }
            if (extras.turning) {
                val g = minOf(s.w, s.h) * 1.5f * Prefs.gyroSpeed * (if (slow) 0.4f else 1f)
                extras.takeTurn(dt, turn); glide = null; mx += turn[0] * g; my += turn[1] * g; moving = true
            }
            if (systemPointer) { if (mx != 0f || my != 0f) { restX += mx; restY += my; val ix = restX.toInt(); val iy = restY.toInt(); restX -= ix; restY -= iy; if (ix != 0 || iy != 0) Motor.mouse(ix, iy, proDown) } }
            else if (mx != 0f || my != 0f) { s.moveTo(s.x + mx, s.y + my); edge(s, my, dt) }
            glide?.let { g ->
                val f = 1f - Math.exp((-dt * 24f).toDouble()).toFloat()
                s.moveTo(s.x + (g[0] - s.x) * f, s.y + (g[1] - s.y) * f)
                if (hypot(g[0] - s.x, g[1] - s.y) < 1f) { s.moveTo(g[0], g[1]); glide = null }
                moving = true
            }
            if (mx != 0f || my != 0f) { Stats.moved(hypot(mx, my), s.dpi); if (film.on && (on || extras.turning)) film.moved() }
            if (clicking && moving) dragged()
            if (s.focus.on && (on || extras.turning)) { s.focus.hide(); s.cursor.shown = !systemPointer }
            if (s.ink.drawing && (mx != 0f || my != 0f)) { inkX = (inkX + mx).coerceIn(0f, s.w - 1f); inkY = (inkY + my).coerceIn(0f, s.h - 1f); s.ink.add(inkX, inkY) }
            if (moving) { lens.follow(); macro.moved() }
            if (!mover.on) hover(s, mx != 0f || my != 0f)

            // Con el teclado abierto, el otro joystick y la cruceta recorren las teclas.
            if (kb.open && kb.flower && !kb.caret) { kb.aim(ox, oy); if (hypot(ox, oy) > 0.2f) moving = true; dpad.update(Pad.hatX, if (Pad.hatX != 0) 0 else Pad.hatY, now) { a, b -> kb.flowerStep(a, b) }; if (dpad.active) moving = true }
            else if (kb.open) steps(false) { a, b -> kb.step(a, b) }
            else if (s.tags.open) { if (mx != 0f || my != 0f) s.tags.invalidate() }
            else if (mover.on) {
                val g = minOf(s.w, s.h) * 1.1f * dt; val big = shape(ox, oy); if (big) moving = true
                mover.frame(mx, my, if (big) v2[0] * g else 0f, if (big) v2[1] * g else 0f)
                dpad.update(Pad.hatX, Pad.hatY, now) { x, y -> if (dpad.fresh) { glide = null; mover.snap(x, y); buzz() } }
            }
            else {
                var scx = 0f; var scy = 0f
                if (shape(ox, oy)) { scx = v2[0]; scy = v2[1]; if (s.focus.on) { s.focus.hide(); s.cursor.shown = !systemPointer } }
                scx *= Prefs.scrollSide
                if (reading != 0f) { if (scx != 0f || scy != 0f) reading = (reading + scy * dt * 0.5f).coerceIn(0.05f, 1f); scx = 0f; scy = reading; moving = true }
                if (now - padScrollAt < 90) { scx = padScrollX; scy = padScrollY; moving = true }
                val hx = Pad.hatX; val hy = if (hx != 0) 0 else Pad.hatY
                when (dpadMode) {
                    DpadMode.SCROLL -> if (Pad.hatX != 0 || Pad.hatY != 0) { scx = Pad.hatX * 0.55f; scy = Pad.hatY * 0.55f }
                    DpadMode.JUMP -> dpad.update(hx, hy, now) { x, y -> if (systemPointer) arrow(x, y) else jump(x, y) }
                    DpadMode.APPS -> dpad.update(hx, hy, now) { x, y -> if (dpad.fresh) { if (x != 0) openSwitcher(x) else if (y < 0) performGlobalAction(GLOBAL_ACTION_RECENTS) else performGlobalAction(GLOBAL_ACTION_HOME) } }
                    DpadMode.CUSTOM -> dpad.update(hx, hy, now) { x, y ->
                        val b = Rules.dir(if (x < 0) Dir.LEFT else if (x > 0) Dir.RIGHT else if (y < 0) Dir.UP else Dir.DOWN)
                        if (dpad.fresh || b.action.repeats) { pressing = null; run(b, true); if (b.action.held) run(b, false) }
                    }
                    DpadMode.NUDGE -> dpad.update(Pad.hatX, Pad.hatY, now) { x, y -> glide = null; if (systemPointer) Motor.mouse(x * 5, y * 5, proDown) else s.moveTo(s.x + x * 6f * s.unit, s.y + y * 6f * s.unit); if (clicking) dragged() }
                }
                if (dpad.active) moving = true
                if (scroller.frame(s, scx, scy, dt, clicking)) moving = true
            }
        }
        if (quick) { Pad.hatX = 0; Pad.hatY = 0; moving = true }
        if (moving) wake()
        if (moving || scroller.active) Choreographer.getInstance().postFrameCallback(this) else framing = false
    }

    private var pushed = 0f
    /** Aceleración: con el joystick a fondo va tomando velocidad. */
    private fun rush(m: Float, dt: Float): Float {
        pushed = if (m > 0.92f * Prefs.outer) (pushed + dt / 0.7f).coerceAtMost(1f) else (pushed - dt / 0.12f).coerceAtLeast(0f)
        return 1f + Prefs.accel * 1.4f * pushed * pushed
    }
    private var under: Rect? = null; private var underAt = 0L; private var wasOn = false
    /** Imán: más lento encima de un botón y, al soltar el joystick, se acomoda en su centro. */
    private fun sticky(s: Stage, now: Long, on: Boolean): Float {
        val f = Prefs.magnet; if (f <= 0f || clicking || systemPointer || kb.open) { under = null; wasOn = on; return 1f }
        val sx = s.screenX.toInt(); val sy = s.screenY.toInt()
        if (on && now - underAt > 110) { underAt = now; finder.under(s.display.displayId, sx, sy, (30f * s.unit).toInt()) { under = it } }
        val r = under
        if (wasOn && !on && r != null && glide == null) { val ox = s.screenX - s.x; val oy = s.screenY - s.y; if (hypot(r.centerX() - s.screenX, r.centerY() - s.screenY) < minOf(s.w, s.h) * (0.03f + 0.07f * f)) glideTo(r.centerX() - ox, r.centerY() - oy) }
        wasOn = on
        return if (r != null && r.contains(sx, sy) && !fast) 1f - 0.6f * f else 1f
    }

    private val turn = FloatArray(2); private var restX = 0f; private var restY = 0f
    /** Con el cursor del sistema no se sabe dónde está la flecha: la cruceta manda las teclas de dirección. */
    private fun arrow(x: Int, y: Int) { Motor.key(if (x < 0) KeyEvent.KEYCODE_DPAD_LEFT else if (x > 0) KeyEvent.KEYCODE_DPAD_RIGHT else if (y < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN, stage?.display?.displayId ?: 0); buzz(Feel.MOVE) }

    private var pushT = 0f; private var pushDone = false
    /** Sin el motor avanzado: empujar contra la orilla de un monitor hace el gesto que saca las barras escondidas. */
    private fun edge(s: Stage, my: Float, dt: Float) {
        if (pro || !Prefs.edges || s.display.displayId == Display.DEFAULT_DISPLAY || clicking) return
        val low = s.y >= s.h - 1.5f && my > 0; val high = s.y <= 0.5f && my < 0
        if (!low && !high) { if (s.y > 6f && s.y < s.h - 7f) pushDone = false; pushT = 0f; return }
        pushT += dt
        if (pushT < 0.3f || pushDone || finger.busy) return
        pushDone = true; val y0 = if (low) s.h - 1f else 0f; val len = s.h * 0.09f * if (low) -1 else 1
        finger.play(s.display.displayId, VirtualFinger.line(s.screenX, y0 + s.screenY - s.y, s.screenX, y0 + len + s.screenY - s.y, 260))
    }

    private fun glideTo(x: Float, y: Float) { glide = floatArrayOf(x, y); wake() }
    private fun jump(dx: Int, dy: Int, again: Boolean = false) {
        val s = stage ?: return
        val g = glide; val frame = Prefs.focusFrame
        val ox = s.screenX - s.x; val oy = s.screenY - s.y
        val fx = ((g?.get(0) ?: s.x) + ox).toInt(); val fy = ((g?.get(1) ?: s.y) + oy).toInt()
        finder.jump(s.display.displayId, fx, fy, dx, dy) { r ->
            if (stage !== s || !active) return@jump
            if (r != null) { glideTo(r.centerX() - ox, r.centerY() - oy); if (frame) {
                s.focusOn(r); s.cursor.shown = false; val a = s.area()
                // A medias en la orilla: la lista se acomoda para que se vea completo.
                if (dy > 0 && r.bottom > a.bottom - 2 || dy < 0 && r.top < a.top + 2) finder.reveal(r) { q -> if (stage === s && s.focus.on) { glideTo(q.centerX() - ox, q.centerY() - oy); s.focusOn(q) } }
            }; buzz(Feel.MOVE) }
            else if (frame && Prefs.focusScroll && !again) finder.scrollAt(s.display.displayId, fx, fy, dx, dy) { ok ->
                // Ya no había nada en esa dirección: la lista avanza y se busca otra vez.
                if (ok) h.postDelayed({ finder.invalidate(); if (stage === s && active) jump(dx, dy, true) }, 300)
            }
            else if (!frame) glideTo((s.x + dx * s.w * 0.12f).coerceIn(0f, s.w - 1f), (s.y + dy * s.h * 0.12f).coerceIn(0f, s.h - 1f))
        }
    }
}

/** Desplaza listas y páginas en el lugar del cursor. */
class Scroller(private val sv: PadService, private val finger: VirtualFinger, private val finder: ElementFinder, private val fragile: () -> Boolean, private val cut: () -> Unit) {
    private val belt = ScrollFinger(sv).apply { onCancelled = { cut() } }
    val active get() = belt.active
    private var waitUntil = 0L
    private val safe = RectF()
    private var side = false; private var since = 0L
    private var accX = 0f; private var accY = 0f; private var sx = 0f; private var sy = 0f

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

    fun stop() { belt.stop(Prefs.glideScroll); sx = 0f; sy = 0f; since = 0L }
    /** Veces seguidas que Android rechazó el dedo casi sin moverlo: entonces en esta pantalla conviene pedirle a la lista que avance. */
    private var refused = 0; private var movedAt = 0
    fun newDisplay() { refused = 0 }
    fun cancelled() { refused = if (belt.moved - movedAt < 3) refused + 1 else 0; movedAt = belt.moved; belt.reset(); waitUntil = SystemClock.uptimeMillis() + 90 }

    /** Regresa true mientras el joystick esté pidiendo desplazar. */
    fun frame(s: Stage, x: Float, y: Float, dt: Float, blocked: Boolean): Boolean {
        val want = abs(x) + abs(y) > 0.01f
        if (blocked) { if (belt.active) belt.stop(false); return want }
        if (!want && !(sv.pro && abs(sx) + abs(sy) > 0.02f)) { if (since != 0L || belt.active) stop(); return false }
        val now = SystemClock.uptimeMillis(); if (since == 0L) since = now
        val dir = if (Prefs.invertScroll) 1f else -1f
        // Si se mantiene a fondo, va tomando velocidad.
        val boost = 1f + ((now - since - 700) / 1400f).coerceIn(0f, 1f) * (hypot(x, y) - 0.75f).coerceIn(0f, 0.25f) * 4.8f
        val full = minOf(s.w, s.h) * 1.6f * Prefs.scrollSpeed * boost
        if (sv.pro) { wheel(s, x * full * dir, y * full * dir, dt); return true }
        if (fragile() || refused > 4) { if (belt.active) belt.stop(false); byPages(s, x, y, now); return true }
        val nowSide = abs(x) > abs(y)
        if (!belt.active) {
            if (finger.busy || now < waitUntil) return true
            side = nowSide
            // Se dejan libres las orillas para no activar los gestos de Android.
            safe.set(s.w * 0.06f, s.h * 0.10f, s.w * 0.94f, s.h * 0.90f)
            // En una ventana suelta el dedo no debe salirse: en la orilla le cambiaría el tamaño y afuera movería otra app.
            sv.windowUnder(s)?.let { b -> val d = s.density; val l = b.left - s.offX + 20 * d; val t = b.top - s.offY + 52 * d; val r = b.right - s.offX - 20 * d; val m = b.bottom - s.offY - 24 * d; if (r - l > 60 * d && m - t > 60 * d) safe.set(maxOf(l, 1f), maxOf(t, 1f), minOf(r, s.w - 2f), minOf(m, s.h - 2f)) }
            belt.start(s.display.displayId, s.x.coerceIn(safe.left, safe.right), s.y.coerceIn(safe.top, safe.bottom), safe, s.screenX - s.x, s.screenY - s.y, s.slop * 1.15f)
        } else if (nowSide != side && abs(abs(x) - abs(y)) > 0.25f) { belt.stop(false); return true }
        belt.speed(if (side) x * full * dir else 0f, if (side) 0f else y * full * dir)
        return true
    }

    /** Con el motor avanzado: la rueda de un mouse de verdad, en pasos tan finos que se ve continuo. */
    private fun wheel(s: Stage, vx: Float, vy: Float, dt: Float) {
        val k = 1f - Math.exp((-dt * 18f).toDouble()).toFloat(); sx += (vx - sx) * k; sy += (vy - sy) * k
        if (abs(sx) + abs(sy) < 12f) { sx = 0f; sy = 0f }
        accX += sx * dt; accY += sy * dt
        val h = if (abs(accX) >= 2f) accX else 0f; val v = if (abs(accY) >= 2f) accY else 0f
        if (h == 0f && v == 0f) return
        if (sv.systemPointer) { val a = (v / s.notch * 120).roundToInt(); val b = (-h / s.notch * 120).roundToInt(); if (a == 0 && b == 0) return; Motor.mouse(0, 0, 0, a, b) }
        else Motor.pointer(MotorServer.SCROLL, s.display.displayId, s.screenX, s.screenY, 0, false, -h / s.notch, v / s.notch)
        if (h != 0f) accX = 0f; if (v != 0f) accY = 0f
    }
}
