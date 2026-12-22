package com.lalocf.padcursor.core

import android.content.Context
import android.content.SharedPreferences
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** Cada tipo de pantalla recuerda su propio tamaño y velocidad. */
enum class ScreenKind(val title: String) { PHONE("Teléfono"), TABLET("Tablet"), BIG("Monitor o TV") }

enum class CursorStyle(val title: String) { CIRCLE("Círculo"), RING("Aro"), DOT("Punto"), CROSS("Mira"), ARROW("Flecha"), HALO("Halo") }

enum class DpadMode(val title: String, val note: String) {
    JUMP("Saltar entre botones", "El cursor brinca al botón, ícono o campo más cercano."),
    APPS("Cambiar de app", "Izquierda y derecha pasan entre tus apps. En la pantalla de inicio salta entre íconos."),
    CUSTOM("A mi gusto", "Tú eliges qué hace cada dirección."),
    NUDGE("Mover poco a poco", "Avanza unos puntos, para apuntar con precisión."),
    SCROLL("Desplazar", "Sube y baja la página."),
}
enum class Dir(val title: String, val def: PadAction) {
    UP("Arriba", PadAction.PAGE_UP), DOWN("Abajo", PadAction.PAGE_DOWN), LEFT("Izquierda", PadAction.LAST_APP), RIGHT("Derecha", PadAction.SWITCHER)
}

enum class ThemeMode(val title: String) { AUTO("Automático"), LIGHT("Claro"), DARK("Oscuro") }
/** Color de fondo de la app: giro de tono y cuánta saturación conserva. */
enum class Backdrop(val title: String, val hue: Float, val sat: Float) {
    BLUE("Azul noche", 0f, 1f), GRAPE("Uva", 36f, 0.95f), TEAL("Mar", -38f, 0.95f), FOREST("Bosque", -78f, 0.8f), WINE("Vino", 112f, 0.85f), GRAPHITE("Grafito", 0f, 0.14f)
}

enum class VibStyle(val title: String) { CRISP("Seca"), SOFT("Suave"), DOUBLE("Doble"), PULSE("Pulso") }
enum class VibMotor(val title: String) { BOTH("Los dos"), HEAVY("Grave"), FINE("Agudo") }
/** Momentos en que el control vibra. */
enum class Feel(val title: String, val ms: Long, val force: Float) {
    CLICK("Al hacer clic", 30, 1f), GAME("Al presionar botones en juegos", 45, 1f), KEY("Al escribir", 20, 0.7f), MOVE("Al saltar o elegir", 14, 0.5f), ALERT("Avisos: batería y conexión", 120, 1f)
}

enum class LightMode(val title: String) { CURSOR("Color del cursor"), FIXED("Color fijo"), BATTERY("Según la batería"), OFF("Apagada"), SYSTEM("No tocarla") }
enum class LightEffect(val title: String) { STILL("Fija"), BREATH("Respirar"), RAINBOW("Arcoíris"), MOVE("Sigue al joystick"), CLICK("Destello al hacer clic") }
enum class Saver(val title: String) { OFF("Nunca"), AUTO("Con poca batería"), ON("Siempre") }
enum class PadUse(val title: String) { CURSOR("Mover el cursor"), SYSTEM("Dejarlo a Android") }
enum class GyroUse(val title: String) { OFF("Apagado"), HOLD("Con un botón"), ALWAYS("Siempre") }

/** Qué cursor se mueve: el que dibuja PadCursor o la flecha de Android. */
enum class PointerMode(val title: String) { APP("El de PadCursor"), SYSTEM("El del sistema") }
enum class ClickAs(val title: String) { AUTO("Automático"), MOUSE("Mouse"), TOUCH("Dedo") }
enum class Perf(val title: String) { AUTO("Automático"), SMOOTH("Máxima fluidez"), COOL("Fresco") }
/** Qué hace el giro del control dentro de un juego. */
enum class GameGyro(val title: String) { OFF("Nada"), WHEEL("Volante"), AIM("Apuntar") }

enum class KbTheme(val title: String) {
    NIGHT("Noche"), LIGHT("Claro"), GLASS("Cristal"), COLOR("Tu color"), CONTRAST("Contraste"),
    GREEN("Verde consola"), DEEP("Azul consola"), SNOW("Blanco consola"), LCD("Pantalla retro"), NEON("Neón"), PAPER("Papel"), CANDY("Dulce")
}
/** Cómo se reparten las teclas de función. */
enum class KbLayout(val title: String) { ROWS("Abajo"), SIDES("A los lados"), SPLIT("Dividido") }
/** Combinaciones listas, inspiradas en los teclados de cada consola. */
enum class KbStyle(val title: String, val theme: KbTheme, val shape: KbShape, val keys: KbKeys, val layout: KbLayout) {
    PAD("PadCursor", KbTheme.NIGHT, KbShape.SOFT, KbKeys.SOLID, KbLayout.ROWS),
    XBOX("Tipo Xbox", KbTheme.GREEN, KbShape.SQUARE, KbKeys.SOLID, KbLayout.SIDES),
    PLAY("Tipo PlayStation", KbTheme.DEEP, KbShape.SOFT, KbKeys.OUTLINE, KbLayout.ROWS),
    SWITCH("Tipo Switch", KbTheme.SNOW, KbShape.SQUARE, KbKeys.SOLID, KbLayout.SIDES),
    RETRO("Portátil retro", KbTheme.LCD, KbShape.SQUARE, KbKeys.OUTLINE, KbLayout.ROWS),
    NEON("Neón", KbTheme.NEON, KbShape.ROUND, KbKeys.OUTLINE, KbLayout.SPLIT),
    GLASS("Cristal", KbTheme.GLASS, KbShape.SOFT, KbKeys.SOLID, KbLayout.ROWS),
    CANDY("Dulce", KbTheme.CANDY, KbShape.ROUND, KbKeys.SOLID, KbLayout.ROWS),
    PAPER("Papel", KbTheme.PAPER, KbShape.SOFT, KbKeys.FLAT, KbLayout.ROWS),
}
enum class KbShape(val title: String, val round: Float) { SOFT("Suave", 0.2f), ROUND("Redonda", 0.5f), SQUARE("Recta", 0.06f) }
enum class KbKeys(val title: String) { SOLID("Rellenas"), OUTLINE("Solo borde"), FLAT("Sin fondo") }
enum class KbLetters(val title: String) { QWERTY("QWERTY"), ABC("ABC") }
enum class KbPlace(val title: String) { AUTO("Automático"), BOTTOM("Abajo"), TOP("Arriba"), FREE("Donde lo dejé") }

enum class WheelStyle(val title: String) { ORBIT("Órbita"), RING("Anillo"), BAR("Barra") }
enum class WheelPlace(val title: String) { CURSOR("Junto al cursor"), CENTER("Centro"), LEFT("Izquierda"), RIGHT("Derecha"), BOTTOM("Abajo") }

object Prefs {
    private lateinit var sp: SharedPreferences
    private val forget = ArrayList<() -> Unit>()
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    fun init(ctx: Context) { sp = ctx.getSharedPreferences("padcursor", Context.MODE_PRIVATE) }
    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }
    private fun changed() { listeners.forEach { it() } }
    private inline fun put(f: SharedPreferences.Editor.() -> Unit) { val e = sp.edit(); e.f(); e.apply(); changed() }

    // Cada valor se guarda también en memoria: varios se consultan en cada cuadro de la animación.
    private class B(val def: Boolean) : ReadWriteProperty<Any?, Boolean> {
        private var v: Boolean? = null; init { forget.add { v = null } }
        override fun getValue(thisRef: Any?, property: KProperty<*>) = v ?: sp.getBoolean(property.name, def).also { v = it }
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) { v = value; put { putBoolean(property.name, value) } }
    }
    private class F(val def: Float) : ReadWriteProperty<Any?, Float> {
        private var v: Float? = null; init { forget.add { v = null } }
        override fun getValue(thisRef: Any?, property: KProperty<*>) = v ?: sp.getFloat(property.name, def).also { v = it }
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Float) { v = value; put { putFloat(property.name, value) } }
    }
    private class I(val def: Int) : ReadWriteProperty<Any?, Int> {
        private var v: Int? = null; init { forget.add { v = null } }
        override fun getValue(thisRef: Any?, property: KProperty<*>) = v ?: sp.getInt(property.name, def).also { v = it }
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) { v = value; put { putInt(property.name, value) } }
    }
    private class E<T : Enum<T>>(val values: Array<T>, val def: T) : ReadWriteProperty<Any?, T> {
        private var v: T? = null; init { forget.add { v = null } }
        override fun getValue(thisRef: Any?, property: KProperty<*>): T = v ?: (values.firstOrNull { it.name == sp.getString(property.name, null) } ?: def).also { v = it }
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) { v = value; put { putString(property.name, value.name) } }
    }
    private class S : ReadWriteProperty<Any?, Set<String>> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = sp.getStringSet(property.name, emptySet())!!.toSet()
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Set<String>) = put { putStringSet(property.name, value) }
    }
    /** Lista de textos en orden. */
    private class L(val def: List<String>, val quiet: Boolean = false) : ReadWriteProperty<Any?, List<String>> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = sp.getString("list_${property.name}", null)?.let { if (it.isEmpty()) emptyList() else it.split('\n') } ?: def
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: List<String>) { val v = value.joinToString("\n") { it.replace('\n', ' ') }; if (quiet) sp.edit().putString("list_${property.name}", v).apply() else put { putString("list_${property.name}", v) } }
    }

    // ---- Cursor
    var style by E(CursorStyle.values(), CursorStyle.CIRCLE)
    var color by I(0xFFFF8A1F.toInt())
    var opacity by F(0.95f)
    var trail by B(true)
    var ripple by B(true)
    var hideSeconds by I(6)          // 0 = nunca
    fun size(k: ScreenKind) = sp.getFloat("size_$k", when (k) { ScreenKind.PHONE -> 1f; ScreenKind.TABLET -> 0.8f; ScreenKind.BIG -> 0.85f })
    fun setSize(k: ScreenKind, v: Float) = put { putFloat("size_$k", v) }
    fun speed(k: ScreenKind) = sp.getFloat("speed_$k", 1f)
    fun setSpeed(k: ScreenKind, v: Float) = put { putFloat("speed_$k", v) }

    // ---- Motor avanzado (Shizuku)
    /** Usar el permiso avanzado cuando esté disponible. */
    var motor by B(true)
    var pointer by E(PointerMode.values(), PointerMode.APP)
    var clickAs by E(ClickAs.values(), ClickAs.AUTO)
    /** Sin el motor avanzado: empujar contra la orilla de un monitor saca la barra escondida. */
    var edges by B(true)
    var perf by E(Perf.values(), Perf.AUTO)

    // ---- Joysticks y cruceta
    var glideScroll by B(false)
    var deadzone by F(0.14f)
    var curve by F(2f)
    var smooth by B(true)
    var swapSticks by B(false)
    var scrollSpeed by F(1f)
    var invertScroll by B(false)
    var dpad by E(DpadMode.values(), DpadMode.JUMP)
    var preferExternal by B(true)
    fun dir(d: Dir) = Bind.parse(sp.getString("dir_${d.name}", null)) ?: Bind.of(d.def)
    fun setDir(d: Dir, b: Bind) = put { putString("dir_${d.name}", b.key) }

    // ---- Control
    /** Diseño elegido a mano; null = detectar. */
    var look: PadKind?
        get() = sp.getString("look", null)?.let { n -> PadKind.values().firstOrNull { it.name == n } }
        set(v) = put { if (v == null) remove("look") else putString("look", v.name) }
    var vibrate by B(true)
    var vibPower by F(0.45f)
    var vibLength by F(1f)
    var vibStyle by E(VibStyle.values(), VibStyle.CRISP)
    var vibMotor by E(VibMotor.values(), VibMotor.BOTH)
    var vibPhone by B(false)
    fun feel(f: Feel) = sp.getBoolean("feel_${f.name}", f != Feel.GAME)
    fun setFeel(f: Feel, v: Boolean) = put { putBoolean("feel_${f.name}", v) }

    var lightMode by E(LightMode.values(), LightMode.CURSOR)
    var lightEffect by E(LightEffect.values(), LightEffect.STILL)
    var lightColor by I(0xFF2F9BFF.toInt())
    var lightPower by F(0.8f)
    var player by I(1)
    var lightSpeed by F(1f)
    /** Ajuste fino de cada LED, porque no todos los controles brillan igual. */
    var ledR by F(1f)
    var ledG by F(1f)
    var ledB by F(1f)
    var saver by E(Saver.values(), Saver.AUTO)
    var batteryAlert by B(true)
    var padUse by E(PadUse.values(), PadUse.CURSOR)
    var gyro by E(GyroUse.values(), GyroUse.HOLD)
    var gyroSpeed by F(1f)
    var gyroSmooth by F(0.35f)
    var gyroFlipX by B(false)
    var gyroFlipY by B(false)

    // ---- Teclado
    var autoKeyboard by B(true)
    var hideSystemKeyboard by B(true)
    var suggestions by B(true)
    var learnWords by B(true)
    var kbTheme by E(KbTheme.values(), KbTheme.NIGHT)
    var kbShape by E(KbShape.values(), KbShape.SOFT)
    var kbKeys by E(KbKeys.values(), KbKeys.SOLID)
    var kbLayout by E(KbLayout.values(), KbLayout.ROWS)
    var kbLetters by E(KbLetters.values(), KbLetters.QWERTY)
    var kbPlace by E(KbPlace.values(), KbPlace.AUTO)
    var kbOpacity by F(0.94f)
    var kbGameOpacity by F(0.65f)
    var kbFont by F(1f)
    var kbNumbers by B(true)
    var kbHints by B(true)
    var kbPreview by B(true)
    var phrases by L(listOf("jaja", "gracias", "¿cómo estás?", "ahorita voy"))
    fun kbSize(k: ScreenKind) = sp.getFloat("kb_$k", 1f)
    fun setKbSize(k: ScreenKind, v: Float) = put { putFloat("kb_$k", v) }
    fun kbX(k: ScreenKind) = sp.getFloat("kbx_$k", 0.5f)
    fun kbY(k: ScreenKind) = sp.getFloat("kby_$k", 1f)
    /** Guarda dónde quedó el teclado, como fracción del espacio libre. */
    fun setKbSpot(k: ScreenKind, x: Float, y: Float) = put { putFloat("kbx_$k", x); putFloat("kby_$k", y) }.also { if (kbPlace != KbPlace.FREE) kbPlace = KbPlace.FREE }

    // ---- Rueda
    var wheelStyle by E(WheelStyle.values(), WheelStyle.ORBIT)
    var wheelPlace by E(WheelPlace.values(), WheelPlace.CURSOR)
    var wheelSize by F(1f)
    var wheelOpacity by F(0.94f)
    private val wheelDefault = listOf(
        listOf(PadAction.KEYBOARD, PadAction.SWITCHER, PadAction.HOME, PadAction.ALL_APPS, PadAction.NOTIFICATIONS, PadAction.QUICK_SETTINGS, PadAction.SCREENSHOT, PadAction.PAUSE),
        listOf(PadAction.VOL_UP, PadAction.NEXT, PadAction.ZOOM_IN, PadAction.MUTE, PadAction.VOL_DOWN, PadAction.PLAY_PAUSE, PadAction.ZOOM_OUT, PadAction.PREVIOUS),
        listOf(PadAction.NEXT_DISPLAY, PadAction.LIGHT, PadAction.OPEN_APP, PadAction.COPY, PadAction.PASTE, PadAction.SPLIT, PadAction.LOCK, PadAction.POWER),
    )
    const val WHEEL_PAGES = 3
    fun wheel(page: Int, slot: Int): Bind = Bind.parse(sp.getString("wheel_${page}_$slot", null)) ?: Bind.of(wheelDefault[page][slot])
    fun setWheel(page: Int, slot: Int, b: Bind) = put { putString("wheel_${page}_$slot", b.key) }
    fun resetWheel() = put { for (p in 0 until WHEEL_PAGES) for (s in 0..7) remove("wheel_${p}_$s") }

    // ---- Juegos y apps
    var paused by B(false)
    var pauseInGames by B(true)
    var pausedApps by S()
    /** Juegos detectados en los que el usuario sí quiere usar el cursor. */
    var allowedGames by S()
    /** Al pedir texto un juego, se abre el teclado y el control vuelve al juego al cerrarlo. */
    var gameKeyboard by B(true)
    var gameShortcuts by B(true)
    fun appSpeed(p: String) = sp.getFloat("appspeed_$p", 1f)
    fun setAppSpeed(p: String, v: Float) = put { if (v == 1f) remove("appspeed_$p") else putFloat("appspeed_$p", v) }
    fun appDpad(p: String) = sp.getString("appdpad_$p", null)?.let { n -> DpadMode.values().firstOrNull { it.name == n } }
    fun setAppDpad(p: String, v: DpadMode?) = put { if (v == null) remove("appdpad_$p") else putString("appdpad_$p", v.name) }
    /** Últimas apps usadas, para cambiar entre ellas. */
    var recent by L(emptyList(), quiet = true)
    var pinned by L(emptyList())

    // ---- Giro dentro de los juegos
    var gameGyro by E(GameGyro.values(), GameGyro.OFF)
    var wheelRange by F(45f)
    var wheelFlip by B(false)
    var aimSpeed by F(1f)
    fun appGyro(p: String) = sp.getString("appgyro_$p", null)?.let { n -> GameGyro.values().firstOrNull { it.name == n } }
    fun setAppGyro(p: String, v: GameGyro?) = put { if (v == null) remove("appgyro_$p") else putString("appgyro_$p", v.name) }

    // ---- Equipos conectados
    /** Los que el usuario apagó para PadCursor. */
    var gearOff by S()
    /** Receptores que sí tienen un teclado detrás (se sabe al presionar una letra). */
    var gearKeys by S()
    var kbWithPhysical by B(false)
    fun mouseSide(back: Boolean) = Bind.parse(sp.getString("mouse_$back", null))
    fun setMouseSide(back: Boolean, b: Bind?) = put { if (b == null || b.action == PadAction.NONE) remove("mouse_$back") else putString("mouse_$back", b.key) }

    // ---- App
    var theme by E(ThemeMode.values(), ThemeMode.AUTO)
    var backdrop by E(Backdrop.values(), Backdrop.BLUE)

    fun action(b: PadButton): Bind = Bind.parse(sp.getString("btn_${b.name}", null)) ?: Bind.of(PadAction.defaults.getValue(b))
    fun setAction(b: PadButton, a: Bind) = put { putString("btn_${b.name}", a.key) }
    /** Segunda función, al mantener presionado. */
    fun hold(b: PadButton): Bind? = Bind.parse(sp.getString("hold_${b.name}", null))
    fun setHold(b: PadButton, a: Bind?) = put { if (a == null || a.action == PadAction.NONE) remove("hold_${b.name}") else putString("hold_${b.name}", a.key) }
    fun resetActions() = put { PadButton.values().forEach { remove("btn_${it.name}"); remove("hold_${it.name}") }; Dir.values().forEach { remove("dir_${it.name}") } }

    // ---- Mandos que Android lee mal: tecla recibida -> botón, y ejes
    fun keymap(id: String): Map<Int, PadButton> = sp.getString("map_$id", null).orEmpty().split(',').mapNotNull { e ->
        val (k, b) = e.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
        val key = k.toIntOrNull() ?: return@mapNotNull null
        PadButton.values().firstOrNull { it.name == b }?.let { key to it }
    }.toMap()
    fun setKeymap(id: String, m: Map<Int, PadButton>?) = put { if (m == null) remove("map_$id") else putString("map_$id", m.entries.joinToString(",") { "${it.key}=${it.value.name}" }) }
    fun rightStick(id: String): Pair<Int, Int>? = sp.getString("axes_$id", null)?.split(',')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 2 }?.let { it[0] to it[1] }
    fun setRightStick(id: String, x: Int?, y: Int?) = put { if (x == null || y == null) remove("axes_$id") else putString("axes_$id", "$x,$y") }

    // ---- Palabras aprendidas
    var learned: Set<String>
        get() = sp.getStringSet("learned", emptySet())!!.toSet()
        set(v) { sp.edit().putStringSet("learned", v).apply() }

    fun resetAll() { forget.forEach { it() }; put { clear() } }
}
