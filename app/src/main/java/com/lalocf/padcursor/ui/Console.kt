package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Apps
import com.lalocf.padcursor.core.Buzz
import com.lalocf.padcursor.core.Feel
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.PerPad
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.core.Stats
import com.lalocf.padcursor.service.PadService
import com.lalocf.padcursor.service.Rumble
import kotlin.math.abs
import kotlin.math.hypot

/** El equipo convertido en consola: tus juegos a pantalla completa, todo con el control. */
class Console : Activity() {
    companion object {
        /** Está a la vista. */
        var shown = false; private set
        fun open(s: PadService, arriving: Boolean = false) { val o = ActivityOptions.makeBasic().setLaunchDisplayId(s.stage?.display?.displayId ?: 0).toBundle(); runCatching { s.startActivity(Intent(s, Console::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION).putExtra("llegada", arriving), o) }.onFailure { Report.note("Modo consola: $it") } }
    }
    enum class Shelf(val title: String) { GAMES("Juegos"), STARS("Favoritos"), ALL("Todas") }
    class Game(val pkg: String, val name: String, val game: Boolean)
    /** Una opción del menú: con [step] se cambia de lado a lado, como el volumen. */
    class Item(val icon: Int, val title: String, val value: () -> String = { "" }, val step: ((Int) -> Unit)? = null, val keep: Boolean = false, val go: () -> Unit = {})

    private lateinit var root: FrameLayout; private lateinit var scene: ConsoleView; lateinit var fx: Fx; private set; lateinit var covers: Covers; private set
    private var all: List<Game> = emptyList(); var list: List<Game> = emptyList(); private set; var shelf = Shelf.GAMES; private set; var query = ""; private set; private var field: EditText? = null; private var picking: String? = null; var loaded = false; private set; private val spots = HashMap<Shelf, String>()
    private var turning: Pad3D? = null; private var restAt = 0L; private var resting = false; private var awayAt = 0L

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); Fonts.load(this); setTheme(android.R.style.Theme_DeviceDefault_NoActionBar); window.setDecorFitsSystemWindows(false); window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF070A1C.toInt())); if (Build34.phone(this)) requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        fx = Fx(this).apply { on = Prefs.consoleSound }; covers = Covers(this) { scene.invalidate() }; scene = ConsoleView(this); root = FrameLayout(this).apply { addView(scene, FrameLayout.LayoutParams(-1, -1)) }; setContentView(root)
        root.setOnApplyWindowInsetsListener { _, i -> val s = i.getInsets(WindowInsets.Type.displayCutout()); scene.safe(s.left, s.top, s.right, s.bottom); i }
        Thread { val l = Apps.all(this).map { Game(it.packageName, Apps.name(this, it.packageName), it.category == ApplicationInfo.CATEGORY_GAME || (@Suppress("DEPRECATION") (it.flags and ApplicationInfo.FLAG_IS_GAME)) != 0) }.distinctBy { it.pkg }.filter { it.pkg != packageName }; runOnUiThread { if (!isDestroyed) { all = l; loaded = true; if (games().isEmpty()) shelf = Shelf.ALL; sort(); scene.arrive() } } }.start()
        // La llegada: el control al centro, y luego los juegos.
        if (b == null) welcome(); restAt = SystemClock.uptimeMillis()
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); if (i.getBooleanExtra("llegada", false)) welcome() }
    private var hello: View? = null
    private fun welcome() {
        hello?.let { root.removeView(it) }; scene.curtain = 1f; fx.play(Fx.S.ARRIVE, 0.8f); root.postDelayed({ if (shown) fx.play(Fx.S.ARRIVE, if (hello == null) 0f else 0.01f) }, 10)
        root.post { if (isDestroyed) return@post; val u = minOf(root.width, root.height) / 1080f * 1.75f; val a = Arrival(this, u, if (Pad.connected) PerPad.nameOf(Pad.device) ?: Pad.kind.title else "PadCursor", true); hello = a; root.addView(a, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)); a.postDelayed({ dawn() }, if (loaded) 1750 else 2200) }
        if (Prefs.consoleFeel && Pad.connected) root.postDelayed({ buzz("_latido", 0.6f) }, 420)
    }
    /** Se abre el telón. Cualquier botón lo adelanta. */
    private fun dawn() { val a = hello as? Arrival ?: return; hello = null; a.leave(); a.postDelayed({ root.removeView(a) }, 360); scene.open() }

    // ---- Lo que hay
    private fun isGame(g: Game) = (g.game || g.pkg in Prefs.consoleGames || g.pkg in Prefs.pausedApps) && g.pkg !in Prefs.consoleHide
    private fun games() = all.filter(::isGame)
    fun shelves() = Shelf.values().filter { it == Shelf.ALL || (if (it == Shelf.STARS) Prefs.consoleStar.isNotEmpty() else games().isNotEmpty()) }
    fun sort(keep: String? = list.getOrNull(scene.at)?.pkg) {
        val base = if (query.isNotEmpty()) all.filter { plain(query) in plain(it.name) } else when (shelf) { Shelf.GAMES -> games(); Shelf.STARS -> all.filter { it.pkg in Prefs.consoleStar }; Shelf.ALL -> all.filter { it.pkg !in Prefs.consoleHide } }
        // Lo último que se jugó va primero.
        list = if (shelf == Shelf.ALL && query.isEmpty()) base.sortedBy { plain(it.name) } else base.sortedWith(compareByDescending<Game> { Stats.lastIn(it.pkg) }.thenBy { plain(it.name) }); scene.goTo((list.indexOfFirst { it.pkg == keep }).coerceAtLeast(0), true); scene.changed()
    }
    private fun plain(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
    fun turn(d: Int) { val s = shelves(); if (s.size < 2 || query.isNotEmpty()) return; list.getOrNull(scene.at)?.let { spots[shelf] = it.pkg }; shelf = s[(s.indexOf(shelf).coerceAtLeast(0) + d + s.size) % s.size]; sort(spots[shelf]); scene.slideIn(d); feel(Fx.S.OPEN, 0.35f, 1.5f); tap() }

    // ---- Lo que se oye y se siente
    fun feel(s: Fx.S, v: Float = 0.6f, pitch: Float = 1f) { fx.play(s, v, pitch) }
    fun tap(v: Float = 0.35f) { if (Prefs.consoleFeel && Pad.connected) Rumble.feel(0f, v * com.lalocf.padcursor.core.Night.feel, 24) }
    private fun buzz(id: String, v: Float) { if (!Prefs.consoleFeel) return; val b = Buzz.of(id) ?: return; PadService.instance?.extras?.thrill?.play(b, v * com.lalocf.padcursor.core.Night.feel) ?: Rumble.wave(b, v) }

    // ---- Abrir
    private var leaving = false
    fun launch(g: Game) {
        if (leaving) return; val i = Apps.launch(this, g.pkg) ?: run { Toast.makeText(this, "No se pudo abrir", Toast.LENGTH_SHORT).show(); return }; leaving = true; feel(Fx.S.OPEN, 0.9f); buzz("_golpe", 0.8f)
        scene.burst { runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), ActivityOptions.makeCustomAnimation(this, android.R.anim.fade_in, android.R.anim.fade_out).setLaunchDisplayId(display?.displayId ?: 0).toBundle()) }.onFailure { leaving = false; scene.restore() } }
    }
    private fun sheet(name: String, pkg: String) { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra("sheet", name).putExtra("app", pkg)) }
    private fun sound() = getSystemService(AudioManager::class.java)
    fun volume(): Int = sound().run { Math.round(getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / getStreamMaxVolume(AudioManager.STREAM_MUSIC)) }
    fun deviceBattery() = (getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1).takeIf { it in 0..100 } ?: -1
    fun gameMenu(g: Game): List<Item> {
        val star = g.pkg in Prefs.consoleStar; val known = isGame(g); val l = ArrayList<Item>()
        l.add(Item(R.drawable.ic_play, "Jugar") { scene.closeMenu(); launch(g) })
        l.add(Item(if (star) R.drawable.ic_star else R.drawable.ic_star_off, if (star) "Quitar de favoritos" else "Poner en favoritos") { Prefs.consoleStar = if (star) Prefs.consoleStar - g.pkg else Prefs.consoleStar + g.pkg; scene.closeMenu(); sort(g.pkg) })
        l.add(Item(R.drawable.ic_image, "Cambiar portada") { scene.closeMenu(); picking = g.pkg; @Suppress("DEPRECATION") runCatching { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), 5) } })
        if (Covers.file(this, g.pkg).isFile) l.add(Item(R.drawable.ic_undo, "Volver a la portada de siempre") { Covers.file(this, g.pkg).delete(); covers.drop(g.pkg); scene.closeMenu() })
        l.add(Item(R.drawable.ic_vibrate, "Cómo vibra", { if (Prefs.punchApp(g.pkg) != null) "A su manera" else "" }) { sheet("sentir", g.pkg) }); l.add(Item(R.drawable.ic_app_keys, "Sus botones") { sheet("botones", g.pkg) })
        if (!known) l.add(Item(R.drawable.ic_gamepad, "Sí es un juego") { Prefs.consoleHide = Prefs.consoleHide - g.pkg; Prefs.consoleGames = Prefs.consoleGames + g.pkg; scene.closeMenu(); sort(g.pkg) })
        l.add(Item(R.drawable.ic_hide, if (known) "Esconderlo de aquí" else if (g.pkg in Prefs.consoleHide) "Volver a mostrarla" else "Esconderla de aquí") { if (g.pkg in Prefs.consoleHide) Prefs.consoleHide = Prefs.consoleHide - g.pkg else { Prefs.consoleHide = Prefs.consoleHide + g.pkg; Prefs.consoleStar = Prefs.consoleStar - g.pkg }; scene.closeMenu(); if (games().isEmpty() && shelf == Shelf.GAMES) shelf = Shelf.ALL; sort() }); return l
    }
    fun mainMenu(): List<Item> = listOf(
        Item(R.drawable.ic_search, "Buscar") { scene.closeMenu(); search() },
        Item(R.drawable.ic_sound, "Volumen", { "${volume()}%" }, { d -> sound().adjustStreamVolume(AudioManager.STREAM_MUSIC, if (d > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0) }, true),
        Item(R.drawable.ic_music, "Sonidos", { yes(Prefs.consoleSound) }, { Prefs.consoleSound = !Prefs.consoleSound; fx.on = Prefs.consoleSound }, true) { Prefs.consoleSound = !Prefs.consoleSound; fx.on = Prefs.consoleSound },
        Item(R.drawable.ic_vibrate, "Vibración", { yes(Prefs.consoleFeel) }, { Prefs.consoleFeel = !Prefs.consoleFeel }, true) { Prefs.consoleFeel = !Prefs.consoleFeel },
        Item(R.drawable.ic_bluetooth, "Abrir al prender el control", { yes(Prefs.consoleAuto) }, { Prefs.consoleAuto = !Prefs.consoleAuto }, true) { Prefs.consoleAuto = !Prefs.consoleAuto },
        Item(R.drawable.ic_cube, "Tu control en 3D") { scene.closeMenu(); rest(true) }, Item(R.drawable.ic_remote, "Manejar otro equipo") { startActivity(Intent(this, FarPad::class.java)) }, Item(R.drawable.ic_tune, "Ajustes de PadCursor") { startActivity(Intent(this, MainActivity::class.java)) },
        Item(R.drawable.ic_close, "Salir del modo consola") { finishAndRemoveTask() })
    private fun yes(b: Boolean) = if (b) "Sí" else "No"
    @Deprecated("Deprecated in Java") override fun onActivityResult(c: Int, r: Int, d: Intent?) { @Suppress("DEPRECATION") super.onActivityResult(c, r, d); val p = picking ?: return; picking = null; val u = d?.data ?: return; if (r != RESULT_OK) return; Thread { val ok = Covers.save(this, p, u); runOnUiThread { if (ok) covers.drop(p) else Toast.makeText(this, "No se pudo usar esa imagen", Toast.LENGTH_SHORT).show(); scene.invalidate() } }.start() }

    // ---- Buscar
    private var sawKeyboard = false
    fun search() {
        if (field != null) return; val pal = Pal(true, Prefs.color, Prefs.backdrop); val u = minOf(root.width, root.height) / 1080f
        val e = EditText(this).apply { hint = "Nombre del juego"; setHintTextColor(pal.soft); setTextColor(-1); typeface = Fonts.bold; setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 44f * u); isSingleLine = true; background = android.graphics.drawable.GradientDrawable().apply { setColor(withAlpha(pal.raised, 0.92f)); cornerRadius = 48f * u }; val p = (38 * u).toInt(); setPadding(p, p / 2, p, p / 2); imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            addTextChangedListener(object : android.text.TextWatcher { override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {} override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {} override fun afterTextChanged(s: android.text.Editable?) { query = s.toString().trim(); sort() } }); setOnEditorActionListener { _, _, _ -> endSearch(); true } }
        field = e; sawKeyboard = false; hook(); root.addView(e, FrameLayout.LayoutParams((760 * u).toInt(), (96 * u).toInt(), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = (40 * u).toInt() }); e.requestFocus(); root.postDelayed({ val s = PadService.instance; if (s != null && Pad.connected) s.openKeyboard() else getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(e, 0) }, 220); root.postDelayed(watch, 900)
    }
    private val watch = object : Runnable { override fun run() { if (field == null) return; val t = PadService.instance?.typing == true; if (t) sawKeyboard = true else if (sawKeyboard) { endSearch(); return }; root.postDelayed(this, 200) } }
    private fun endSearch() { val e = field ?: return; field = null; root.removeView(e); getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(root.windowToken, 0); PadService.instance?.clearTop(); hook(); scene.changed() }
    fun clearSearch(): Boolean { if (query.isEmpty()) return false; query = ""; sort(); return true }

    // ---- Descanso: el control girando y la hora
    fun rest(on: Boolean) {
        if (on == resting) return; resting = on; scene.calm(on)
        if (on) { val p = Pad3D(this, Prefs.color).apply { turns = true; idle = true; zoom = 1.25f; pitch = 12f; alpha = 0f; isClickable = false }; turning = p; root.addView(p, FrameLayout.LayoutParams(-1, -1).apply { topMargin = root.height / 12; bottomMargin = root.height / 9 }); p.animate().alpha(1f).setDuration(700).start() }
        else turning?.let { p -> turning = null; p.animate().alpha(0f).setDuration(220).withEndAction { root.removeView(p) }.start() }
    }
    private val beat = object : Runnable { override fun run() { root.postDelayed(this, 5000); scene.invalidate(); if (Prefs.consoleRest && !resting && field == null && hello == null && !scene.menuOpen && SystemClock.uptimeMillis() - restAt > 75_000) rest(true) } }

    // ---- Control
    private val hooks: Pair<(KeyEvent) -> Unit, (MotionEvent) -> Unit> = ::key to ::motion
    private fun hook() { if (shown && field == null) { Pad.onRawKey = hooks.first; Pad.onRawMotion = hooks.second } else { if (Pad.onRawKey === hooks.first) { Pad.onRawKey = null; Pad.onRawMotion = null }; Pad.pressed.clear() } }
    override fun onResume() { super.onResume(); shown = true; leaving = false; window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); window.insetsController?.apply { systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; hide(WindowInsets.Type.systemBars()) }; if (loaded) { sort(); scene.restore() }; Pad.refreshDevices(); hook(); restAt = SystemClock.uptimeMillis(); root.postDelayed(beat, 5000); scene.changed(); PadService.instance?.watched(true) }
    override fun onPause() { shown = false; hook(); held = 0; root.removeCallbacks(beat); root.removeCallbacks(again); rest(false); awayAt = SystemClock.uptimeMillis(); PadService.instance?.watched(false); Stats.save(); super.onPause() }
    override fun onDestroy() { fx.close(); covers.close(); super.onDestroy() }
    /** Regresa falso si ese toque solo sirvió para despertar. */
    fun awake(): Boolean { restAt = SystemClock.uptimeMillis(); if (hello != null) { dawn(); return false }; if (resting) { rest(false); return false }; return true }
    private fun key(e: KeyEvent) {
        val on = e.action == KeyEvent.ACTION_DOWN; val b = Pad.buttonOf(e); if (b == null) { if (Pad.dpadKey(e.keyCode, on)) way(Pad.hatX, Pad.hatY); return }; if (on) Pad.pressed.add(b) else Pad.pressed.remove(b); Pad.notifyChange(); if (!on || e.repeatCount > 0) return
        if (!awake()) return; if ((b == PadButton.LT || b == PadButton.RT) && Pad.hasTriggerAxes(e.device)) return; scene.press(b)
    }
    private var lt = false; private var rt = false
    private fun motion(e: MotionEvent) {
        Pad.readMotion(e); Pad.notifyChange(); val x = Pad.lx; val y = Pad.ly; if (hypot(Pad.rx, Pad.ry) > 0.25f || Pad.lt > 0.3f || Pad.rt > 0.3f) if (hello != null || resting && turning != null && false) awake() else restAt = SystemClock.uptimeMillis()
        turning?.let { t -> val m = hypot(Pad.rx, Pad.ry); t.pushX = if (m > 0.18f) Pad.rx * 220f else 0f; t.pushY = if (m > 0.18f) Pad.ry * 130f else 0f; if (m > 0.18f) t.wake(); scene.tilt(0f, 0f) } ?: scene.tilt(if (hypot(Pad.rx, Pad.ry) > 0.12f) Pad.rx else 0f, if (hypot(Pad.rx, Pad.ry) > 0.12f) Pad.ry else 0f)
        if (!resting) { if (lt != Pad.lt > 0.5f) { lt = !lt; if (lt) scene.press(PadButton.LT) }; if (rt != Pad.rt > 0.5f) { rt = !rt; if (rt) scene.press(PadButton.RT) } }
        val hx = if (Pad.hatX != 0) Pad.hatX else if (abs(x) > 0.55f && abs(x) > abs(y)) (if (x > 0) 1 else -1) else 0; val hy = if (hx != 0) 0 else if (Pad.hatY != 0) Pad.hatY else if (abs(y) > 0.6f) (if (y > 0) 1 else -1) else 0; way(hx, hy)
    }
    private var wx = 0; private var wy = 0; private var held = 0
    private fun way(x: Int, y: Int) { if (x == wx && y == wy) return; wx = x; wy = y; held = 0; root.removeCallbacks(again); if (x == 0 && y == 0) return; if (!awake()) return; scene.step(x, y); root.postDelayed(again, 340) }
    /** Al dejarlo, va cada vez más rápido. */
    private val again = object : Runnable { override fun run() { if (wx == 0 && wy == 0) return; held++; scene.step(wx, wy); root.postDelayed(this, (150L - held * 9).coerceAtLeast(62L)) } }
    // Un teclado, el control de la tele, o el mando sin el servicio prendido.
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (field != null) return super.dispatchKeyEvent(e); if (Pad.isPad(e.device) && Pad.onRawKey != null) { key(e); return true }
        val d = e.action == KeyEvent.ACTION_DOWN; val m = when (e.keyCode) { KeyEvent.KEYCODE_DPAD_LEFT -> -1 to 0; KeyEvent.KEYCODE_DPAD_RIGHT -> 1 to 0; KeyEvent.KEYCODE_DPAD_UP -> 0 to -1; KeyEvent.KEYCODE_DPAD_DOWN -> 0 to 1; else -> null }; if (m != null) { if (d && awake()) scene.step(m.first, m.second); return true }
        val b = when (e.keyCode) { KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_SPACE -> PadButton.A; KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> PadButton.B; KeyEvent.KEYCODE_MENU -> PadButton.START; KeyEvent.KEYCODE_TAB -> PadButton.RB; else -> null } ?: return super.dispatchKeyEvent(e); if (d && e.repeatCount == 0 && awake()) scene.press(b); return true
    }
    override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean { if (e.isFromSource(android.view.InputDevice.SOURCE_JOYSTICK)) { if (field == null) motion(e); return true }; if (e.actionMasked == MotionEvent.ACTION_SCROLL && field == null) { if (awake()) { val v = e.getAxisValue(MotionEvent.AXIS_VSCROLL) - e.getAxisValue(MotionEvent.AXIS_HSCROLL); if (v != 0f) scene.step(if (v > 0) -1 else 1, 0) }; return true }; return super.dispatchGenericMotionEvent(e) }
    fun quit() { if (query.isNotEmpty()) { clearSearch(); return }; scene.openMenu("Modo consola", mainMenu(), mainMenu().size - 1) }
}
internal object Build34 { fun phone(c: Context) = c.resources.configuration.smallestScreenWidthDp < 600 }
