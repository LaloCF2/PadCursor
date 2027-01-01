package com.lalocf.padcursor.core

import android.content.Context
import android.content.SharedPreferences
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** Cada tipo de pantalla recuerda su propio tamaño y velocidad. */
enum class ScreenKind(val title: String) { PHONE("Teléfono"), TABLET("Tablet"), BIG("Monitor o TV") }

enum class CursorStyle(val title: String) { CIRCLE("Círculo"), RING("Aro"), DOT("Punto"), CROSS("Mira"), ARROW("Flecha"), HALO("Halo"),
    HAND("Mano"), PIXEL("Píxel"), SPARK("Destello"), STAR("Estrella"), HEART("Corazón"), BOLT("Rayo"), PAW("Huella"), GEM("Diamante"), TARGET("Blanco"), ORBIT("Órbita"), NOTE("Nota"), DART("Avión"), BUBBLE("Burbuja"), CORNERS("Esquinas");
    /** Los que señalan con la punta de arriba a la izquierda, y no con el centro. */
    val tip get() = this == ARROW || this == PIXEL || this == DART || this == HAND
}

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

enum class LightMode(val title: String) { CURSOR("Color del cursor"), FIXED("Color fijo"), APP("Color de la app abierta"), BATTERY("Según la batería"), OFF("Apagada"), SYSTEM("No tocarla") }
enum class LightEffect(val title: String) { STILL("Fija"), BREATH("Respirar"), RAINBOW("Arcoíris"), MOVE("Sigue al joystick"), CLICK("Destello al hacer clic"), HEART("Latido"), CANDLE("Vela"), PATROL("Patrulla"), DUO("Entre dos colores"), AURORA("Aurora"), FIRE("Fuego"), SEA("Mar"), STORM("Tormenta"), NEON("Letrero de neón") }
/** Forma en que responde el joystick; CUSTOM = movida a mano. */
enum class Touchy(val title: String, val note: String, val curve: Float, val smooth: Float, val accel: Float, val snap: Float) {
    PRECISE("Preciso", "Lento al centro, para botones chiquitos.", 2.7f, 1.15f, 0f, 0.35f), EVEN("Equilibrado", "El de siempre.", 2f, 1f, 0f, 0f),
    QUICK("Ágil", "Responde de inmediato y acelera a fondo.", 1.5f, 0.45f, 0.6f, 0f), LAZY("Relajado", "Suave, para ver videos o leer.", 2.2f, 2f, 0f, 0.2f), CUSTOM("A mi gusto", "", 0f, 0f, 0f, 0f)
}
enum class PadViewPlace(val title: String, val x: Float, val y: Float) { TOP_LEFT("Arriba izquierda", 0f, 0f), TOP("Arriba", 0.5f, 0f), TOP_RIGHT("Arriba derecha", 1f, 0f), BOTTOM_LEFT("Abajo izquierda", 0f, 1f), BOTTOM("Abajo", 0.5f, 1f), BOTTOM_RIGHT("Abajo derecha", 1f, 1f) }
enum class PadViewStyle(val title: String) { FULL("Completo"), LINE("Solo contorno"), KEYS("Solo botones") }
enum class XboxGlow(val title: String, val code: Int) { STILL("Fija", 1), BLINK("Parpadeo lento", 4), FADE("Respirar", 8), FAST("Respirar rápido", 9) }
enum class Saver(val title: String) { OFF("Nunca"), AUTO("Con poca batería"), ON("Siempre") }
enum class PadUse(val title: String) { CURSOR("Mover el cursor"), SYSTEM("Dejarlo a Android") }
enum class GyroUse(val title: String) { OFF("Apagado"), HOLD("Con un botón"), ALWAYS("Siempre") }

/** Qué cursor se mueve: el que dibuja PadCursor o la flecha de Android. */
enum class PointerMode(val title: String) { APP("El de PadCursor"), SYSTEM("El del sistema") }
enum class ClickAs(val title: String) { AUTO("Automático"), MOUSE("Mouse"), TOUCH("Dedo") }
enum class Perf(val title: String) { AUTO("Automático"), SMOOTH("Máxima fluidez"), COOL("Fresco") }
/** Lo que puede enseñar el panel de juego. */
enum class PanelItem(val title: String) { CLOCK("Hora"), PHONE("Batería del equipo"), PAD("Batería del control"), HEAT("Temperatura"), PLAY("Tiempo jugando"), FPS("Cuadros por segundo") }
/** Cómo se siente en la mano un aviso: milisegundos de vibrar y de parar. */
enum class Knock(val title: String, val beat: LongArray) { ONE("Un toque", longArrayOf(160)), TWO("Dos toques", longArrayOf(110, 120, 110)), THREE("Tres toques", longArrayOf(90, 100, 90, 100, 90)), LONG("Largo", longArrayOf(650)), HEART("Latido", longArrayOf(70, 90, 190)), CLIMB("Corto y largo", longArrayOf(80, 110, 420)) }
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
enum class KbMode(val title: String) { KEYS("Teclas"), FLOWER("Flor") }
enum class Waves(val title: String) { OFF("No"), ACCENT("Tu color"), RAINBOW("Arcoíris") }
enum class KbLetters(val title: String) { QWERTY("QWERTY"), ABC("ABC") }
enum class KbPlace(val title: String) { AUTO("Automático"), BOTTOM("Abajo"), TOP("Arriba"), FREE("Donde lo dejé") }

enum class WheelStyle(val title: String) { ORBIT("Órbita"), RING("Anillo"), BAR("Barra") }
enum class WheelPlace(val title: String) { CURSOR("Junto al cursor"), CENTER("Centro"), LEFT("Izquierda"), RIGHT("Derecha"), BOTTOM("Abajo") }

object Prefs {
    private lateinit var sp: SharedPreferences
    private val forget = ArrayList<() -> Unit>()
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    /** Si un respaldo trae un dato de otro tipo, se usa el valor original en vez de fallar. */
    private class Safe(val s: SharedPreferences) : SharedPreferences by s {
        override fun getBoolean(k: String?, d: Boolean) = runCatching { s.getBoolean(k, d) }.getOrDefault(d)
        override fun getInt(k: String?, d: Int) = runCatching { s.getInt(k, d) }.getOrDefault(d)
        override fun getFloat(k: String?, d: Float) = runCatching { s.getFloat(k, d) }.getOrDefault(d).let { if (it.isFinite()) it else d }
        override fun getString(k: String?, d: String?) = runCatching { s.getString(k, d) }.getOrDefault(d)
        override fun getStringSet(k: String?, d: MutableSet<String>?) = runCatching { s.getStringSet(k, d) }.getOrDefault(d)
    }
    fun init(ctx: Context) { sp = Safe(ctx.getSharedPreferences("padcursor", Context.MODE_PRIVATE)); upgrade() }
    /** Agrega las combinaciones nuevas a una lista guardada con una versión anterior, sin tocar las del usuario. */
    private fun upgrade() {
        val v = sp.getInt("combosV", 1); if (v >= 4) return
        val old = sp.getString("list_comboLines", null); val e = sp.edit().putInt("combosV", 4); val fresh = (if (v < 2) Combo.added else emptyList()) + (if (v < 3) Combo.added6 else emptyList()) + Combo.added7
        if (old != null) { val now = old.split('\n').mapNotNull { Combo.parse(it) }; e.putString("list_comboLines", (now + fresh.mapNotNull { Combo.parse(it) }.filter { n -> now.none { it.same(n) } }).joinToString("\n") { it.line }) }
        e.apply(); comboCache = null
    }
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
    private class T(val def: String) : ReadWriteProperty<Any?, String> {
        private var v: String? = null; init { forget.add { v = null } }
        override fun getValue(thisRef: Any?, property: KProperty<*>) = v ?: sp.getString(property.name, def).orEmpty().also { v = it }
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: String) { v = value; put { putString(property.name, value) } }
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

    // ---- Dibujo del control
    var pad3d by B(true)
    /** Colores y acabados, uno por control. */
    var skin by T("")
    /** Aparece con su dibujo al conectarse. */
    var entrance by B(true)
    var entranceGame by B(false)

    // ---- Modo consola
    var consoleAuto by B(false)
    var consoleSound by B(true)
    var consoleFeel by B(true)
    var consoleRest by B(true)
    /** Apps que no se enseñan, favoritas y las que el usuario dice que sí son juegos. */
    var consoleHide by S()
    var consoleStar by S()
    var consoleGames by S()

    // ---- Lo copiado, el dictado y otro equipo
    var copyMenu by B(true)
    var talkLang by T("")
    /** Botón de micrófono en el teclado. Solo escucha cuando se presiona. */
    var kbMic by B(true)
    var farKind by E(com.lalocf.padcursor.ui.FarKind.values(), com.lalocf.padcursor.ui.FarKind.APPLE)
    /** Idioma del teclado que tiene puesto el otro equipo. */
    var farSpanish by B(true)
    var farSpeed by F(1f)
    var farScroll by F(1f)

    // ---- Vibraciones dibujadas por el usuario
    private var buzzLines by L(emptyList()); private var buzzCache: List<Buzz>? = null; init { forget.add { buzzCache = null } }
    var buzzes: List<Buzz> get() = buzzCache ?: buzzLines.mapNotNull { Buzz.parse(it) }.also { buzzCache = it }; set(v) { buzzCache = v; buzzLines = v.map { it.line } }

    // ---- Fuerza real de cada motor, medida con el usuario
    var motorCal by T("")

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

    // ---- Sensibilidad
    /** Cuánto se suaviza el arranque y el freno del cursor. */
    var smoothing by F(1f)
    /** Velocidad extra al mantener el joystick a fondo. */
    var accel by F(0f)
    /** Imán: el cursor frena sobre los botones y se acomoda en ellos al soltar. */
    var magnet by F(0f)
    var ratioY by F(1f)
    /** Desde dónde se cuenta como "a fondo", para joysticks gastados que ya no llegan al tope. */
    var outer by F(1f)
    var slowPower by F(0.3f)
    var fastPower by F(2.1f)
    var trigger by F(0.4f)
    var holdMs by F(380f)
    var twiceMs by F(260f)
    var menuSpeed by F(1f)
    var scrollSide by F(1f)
    var gyroRatio by F(1f)
    var gyroAccel by F(0.22f)
    var gyroStill by F(0.008f)
    val touchy: Touchy get() = Touchy.values().firstOrNull { it.curve == curve && it.smooth == smoothing && it.accel == accel && it.snap == magnet } ?: Touchy.CUSTOM
    fun setTouchy(t: Touchy) { if (t == Touchy.CUSTOM) return; smooth = true; curve = t.curve; smoothing = t.smooth; accel = t.accel; magnet = t.snap }
    /** Centro y alcance medidos de cada joystick: centro X, centro Y y alcance del izquierdo y luego del derecho. */
    fun sticks(pad: String): FloatArray? = sp.getString("cal_$pad", null)?.split(',')?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 6 }?.toFloatArray()
    fun setSticks(pad: String, v: FloatArray?) = put { if (v == null) remove("cal_$pad") else putString("cal_$pad", v.joinToString(",")) }

    // ---- Combinaciones
    private var comboLines by L(Combo.defaults + Combo.added + Combo.added6 + Combo.added7)
    private var comboCache: List<Combo>? = null; init { forget.add { comboCache = null } }
    var combos: List<Combo>
        get() = comboCache ?: comboLines.mapNotNull { Combo.parse(it) }.also { comboCache = it }
        set(v) { comboCache = v; comboLines = v.map { it.line } }
    fun resetCombos() { comboCache = null; put { remove("list_comboLines") } }

    // ---- Mantener el clic y deslizar con el otro joystick
    var dragOther by B(true)
    /** Cuánto hay que sostener el clic para que el otro joystick empiece a deslizar. */
    var dragMs by F(200f)
    var dragSpeed by F(1f)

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
    /** El otro color del efecto entre dos. */
    var lightColor2 by I(0xFFC040FF.toInt())
    var lightPower by F(0.8f)
    var player by I(1)
    var lightSpeed by F(1f)
    /** Ajuste fino de cada LED, porque no todos los controles brillan igual. */
    var ledR by F(1f)
    var ledG by F(1f)
    var ledB by F(1f)
    /** Mezcla igualada a ojo para un control. */
    fun ledMix(pad: String, k: LedKey): FloatArray? = sp.getString("led_${pad}_${k.name}", null)?.split(',')?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 3 }?.toFloatArray()
    fun setLedMix(pad: String, k: LedKey, v: FloatArray?) = put { if (v == null) remove("led_${pad}_${k.name}") else putString("led_${pad}_${k.name}", v.joinToString(",")) }

    /** Lo que se vio al prender cada LED por separado: tres nombres de Seen. */
    fun ledSeen(pad: String): String? = sp.getString("led_seen_$pad", null)
    fun setLedSeen(pad: String, v: String?) = put { if (v == null) remove("led_seen_$pad") else putString("led_seen_$pad", v) }

    // ---- Luz viva
    private var showCache: Show? = null; init { forget.add { showCache = null; showApps.clear() } }
    var show: Show
        get() = showCache ?: (Show.parse(sp.getString("glowShow", null)) ?: Show()).also { showCache = it }
        set(v) { showCache = v; put { putString("glowShow", v.line) } }
    /** Solo dentro de juegos. */
    var glowGames by B(false)
    var glowTrain by B(true)
    private val showApps = HashMap<String, Show?>()
    fun glowApp(p: String): Show? = showApps.getOrPut(p) { Show.parse(sp.getString("glow_$p", null)) }
    fun setGlowApp(p: String, v: Show?) { showApps[p] = v; put { if (v == null) remove("glow_$p") else putString("glow_$p", v.line) } }
    fun glowApps() = sp.all.keys.filter { it.startsWith("glow_") }.map { it.removePrefix("glow_") }.sorted()

    // ---- Sentir el juego
    private var punchCache: Punch? = null; private val punchApps = HashMap<String, Punch?>(); init { forget.add { punchCache = null; punchApps.clear() } }
    var punch: Punch
        get() = punchCache ?: (Punch.parse(sp.getString("punchAll", null)) ?: Punch.ready[3].third).also { punchCache = it }
        set(v) { punchCache = v; put { putString("punchAll", v.line) } }
    /** En todos los juegos; si no, solo en los que tengan lo suyo. */
    var punchGames by B(false)
    fun punchApp(p: String): Punch? = punchApps.getOrPut(p) { Punch.parse(sp.getString("punch_$p", null)) }
    fun setPunchApp(p: String, v: Punch?) { punchApps[p] = v; put { if (v == null) remove("punch_$p") else putString("punch_$p", v.line) } }
    private val sightApps = HashMap<String, Sight?>(); init { forget.add { sightApps.clear() } }
    /** Lo que se siente con la imagen de cada juego. */
    fun sightApp(p: String): Sight? = sightApps.getOrPut(p) { Sight.parse(sp.getString("vista_$p", null)) }
    fun setSightApp(p: String, v: Sight?) { sightApps[p] = v; put { if (v == null) remove("vista_$p") else putString("vista_$p", v.line) } }
    fun sightList() = sp.all.keys.filter { it.startsWith("vista_") }.map { it.removePrefix("vista_") }.sorted()
    private val boostApps = HashMap<String, com.lalocf.padcursor.service.Tuned?>(); init { forget.add { boostApps.clear() } }
    fun boostApp(p: String) = boostApps.getOrPut(p) { com.lalocf.padcursor.service.Tuned.parse(sp.getString("rinde_$p", null)) }
    fun setBoostApp(p: String, v: com.lalocf.padcursor.service.Tuned?) { boostApps[p] = v; put { if (v == null) remove("rinde_$p") else putString("rinde_$p", v.line) } }
    fun boostList() = sp.all.keys.filter { it.startsWith("rinde_") }.map { it.removePrefix("rinde_") }.sorted()
    /** Cómo estaba el equipo antes de acelerar, por si la app se cierra a medias. */
    var boostUndo by T("")
    fun punchList() = sp.all.keys.filter { it.startsWith("punch_") }.map { it.removePrefix("punch_") }.sorted()

    // ---- Modo noche del control
    var night by B(false)
    /** Minutos desde la medianoche. */
    var nightFrom by I(22 * 60)
    var nightTo by I(7 * 60)
    var nightLight by F(0.2f)
    var nightFeel by F(0.4f)
    var nightQuiet by B(true)

    // ---- Volver a conectarse solo
    var padBack by B(true)
    var padLast: String
        get() = sp.getString("padLast", "").orEmpty()
        set(v) = sp.edit().putString("padLast", v).apply()

    // ---- Luz del logo de Xbox (solo por cable)
    var xboxOn by B(false)
    var xboxLevel by F(0.4f)
    var xboxGlow by E(XboxGlow.values(), XboxGlow.STILL)

    /** Minutos sin usarlo para apagar el control; 0 = nunca. */
    var offMinutes by I(0)
    var offWithScreen by B(false)
    fun usage(pad: String): String = sp.getString("use_$pad", "").orEmpty()
    fun setUsage(pad: String, v: String) = sp.edit().putString("use_$pad", v).apply()
    var saver by E(Saver.values(), Saver.AUTO)
    var batteryAlert by B(true)
    /** Cada control guarda sus propios ajustes. */
    var perPad by B(true)
    var padSpeed by F(1f)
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
    /** Al terminar una palabra, propone la que sigue. */
    var nextWord by B(true)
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
    /** Mantener el gatillo izquierdo mueve la rayita del texto. */
    var kbCaret by B(true)
    var kbPreview by B(true)
    var kbMode by E(KbMode.values(), KbMode.KEYS)
    /** Ondas de color al presionar, en el teclado y en el control en pantalla. */
    var waves by E(Waves.values(), Waves.ACCENT)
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
    /** Botones propios de una app: un renglón por cada uno, "A=ACCION", "hold_A=…", "twice_A=…" o "dir_UP=…". */
    fun appKeys(p: String): Map<String, Bind> = sp.getString("appkeys_$p", null)?.split('\n')?.mapNotNull { l -> val i = l.indexOf('='); if (i < 1) null else Bind.parse(l.substring(i + 1))?.let { l.substring(0, i) to it } }?.toMap().orEmpty()
    fun setAppKeys(p: String, m: Map<String, Bind>) = put { if (m.isEmpty()) remove("appkeys_$p") else putString("appkeys_$p", m.entries.joinToString("\n") { "${it.key}=${it.value.key}" }) }
    fun keyApps() = sp.all.keys.filter { it.startsWith("appkeys_") }.map { it.removePrefix("appkeys_") }.sorted()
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

    // ---- Botones sobre juegos táctiles (apagado de inicio)
    var touchMap by B(false)
    var touchShow by F(0.4f)
    var touchLook by F(1f)
    fun touchLine(p: String, wide: Boolean) = sp.getString("touch_${p}_${if (wide) "h" else "v"}", null)
    fun setTouchLine(p: String, wide: Boolean, v: String?) = put { val k = "touch_${p}_${if (wide) "h" else "v"}"; if (v == null) remove(k) else putString(k, v) }

    fun touchApps() = sp.all.keys.filter { it.startsWith("touch_") }.map { it.removePrefix("touch_").dropLast(2) }.distinct().sorted()

    /** Con dos controles, cada uno toca sus propios lugares. */
    var twoPads by B(false)
    var twoFlip by B(false)

    // ---- Cambiar botones dentro de un juego que sí acepta mando (apagado de inicio)
    var swaps by B(false)
    fun swapLine(p: String) = sp.getString("swap_$p", null)
    fun setSwapLine(p: String, v: String?) = put { if (v.isNullOrEmpty()) remove("swap_$p") else putString("swap_$p", v) }
    fun swapApps() = sp.all.keys.filter { it.startsWith("swap_") }.map { it.removePrefix("swap_") }.sorted()

    // ---- Joysticks a la medida de cada juego (apagado de inicio)
    var tunes by B(false)
    fun tuneLine(p: String) = sp.getString("tune_$p", null)
    fun setTuneLine(p: String, v: String?) = put { if (v.isNullOrEmpty()) remove("tune_$p") else putString("tune_$p", v) }
    fun tuneApps() = sp.all.keys.filter { it.startsWith("tune_") }.map { it.removePrefix("tune_") }.sorted()

    // ---- Panel de juego (apagado de inicio)
    var gamePanel by B(false)
    var panelPlace by E(PadViewPlace.values(), PadViewPlace.TOP_LEFT)
    var panelSize by F(1f)
    var panelAlpha by F(0.8f)
    var panelColumn by B(false)
    fun panelItem(i: PanelItem) = sp.getBoolean("panel_${i.name}", i != PanelItem.FPS)
    fun setPanelItem(i: PanelItem, v: Boolean) = put { putBoolean("panel_${i.name}", v) }

    // ---- Modo película
    var film by B(true)
    var filmLight by B(true)
    var filmKeys by B(true)
    /** Elegido a mano en una app; null = que lo decida PadCursor. */
    fun appFilm(p: String): Boolean? = if (sp.contains("film_$p")) sp.getBoolean("film_$p", true) else null
    fun setAppFilm(p: String, v: Boolean?) = put { if (v == null) remove("film_$p") else putBoolean("film_$p", v) }

    // ---- Avisos en el control
    var alerts by B(false)
    var alertsInGame by B(true)
    fun alertLine(p: String) = sp.getString("alert_$p", null)
    fun setAlertLine(p: String, v: String?) = put { if (v == null) remove("alert_$p") else putString("alert_$p", v) }
    fun alertApps() = sp.all.keys.filter { it.startsWith("alert_") }.map { it.removePrefix("alert_") }.sorted()

    // ---- Al conectar un monitor
    var autoOn by B(false)
    /** Acomodo que se abre; 0 = ninguno. */
    var autoLayout by I(0)
    /** Volumen de 0 a 100; -1 = no tocarlo. */
    var autoVolume by I(-1)
    var autoBack by B(true)
    var autoProfile: String
        get() = sp.getString("autoProfile", "").orEmpty()
        set(v) = put { putString("autoProfile", v) }

    // ---- Lugares guardados y acomodos de ventanas
    fun placeLine(p: String, wide: Boolean) = sp.getString("place_${p}_${if (wide) "h" else "v"}", null)
    fun setPlaceLine(p: String, wide: Boolean, v: String?) = put { val k = "place_${p}_${if (wide) "h" else "v"}"; if (v.isNullOrEmpty()) remove(k) else putString(k, v) }
    fun placeApps() = sp.all.keys.filter { it.startsWith("place_") }.map { it.removePrefix("place_").dropLast(2) }.distinct().sorted()
    var layoutIds by L(emptyList())
    fun layoutLine(id: Int) = sp.getString("layout_$id", null)
    fun setLayoutLine(id: Int, v: String?) = put { if (v == null) remove("layout_$id") else putString("layout_$id", v) }

    // ---- Prueba de ritmo
    /** Mejor resultado de cada velocidad; no cambia nada más, así que no avisa. */
    /** Opciones de los entrenamientos: tampoco cambian nada del control, así que no avisan. */
    fun option(k: String, def: Int) = sp.getInt("opt_$k", def)
    fun setOption(k: String, v: Int) = sp.edit().putInt("opt_$k", v).apply()
    /** Textos sueltos que solo usa una parte: historial de entrenamientos y retos. */
    fun words(k: String) = sp.getString("txt_$k", "").orEmpty()
    fun setWords(k: String, v: String) = sp.edit().putString("txt_$k", v).apply()
    fun best(k: String) = sp.getFloat("best_$k", 0f)
    fun setBest(k: String, v: Float) = sp.edit().putFloat("best_$k", v).apply()

    // ---- Macros (apagadas de inicio)
    var macros by B(false)
    var macroIds by L(emptyList())
    fun macroLine(id: Int) = sp.getString("macro_$id", null)
    fun setMacroLine(id: Int, v: String?) = put { if (v == null) remove("macro_$id") else putString("macro_$id", v) }

    // ---- Lupa, salto de consola, gestos y copiado
    var lens by B(false)
    var lensScale by F(2f)
    var lensSize by F(1f)
    /** Marco alrededor del botón al que saltó la cruceta, como en una consola. */
    var focusFrame by B(true)
    var focusScroll by B(true)
    var ownStrokes by L(emptyList())
    fun strokeBind(id: String) = Bind.parse(sp.getString("stroke_$id", null))
    fun setStrokeBind(id: String, b: Bind?) = put { if (b == null) remove("stroke_$id") else putString("stroke_$id", b.key) }
    var clipsOn by B(true)
    /** Lo copiado se queda en el equipo: no va en los perfiles ni en el respaldo. */
    var clipLines by L(emptyList(), quiet = true)

    // ---- Control en pantalla
    var padView by B(false)
    var padViewSize by F(0.42f)
    var padViewAlpha by F(0.9f)
    var padViewPlace by E(PadViewPlace.values(), PadViewPlace.TOP_RIGHT)
    var padViewStyle by E(PadViewStyle.values(), PadViewStyle.FULL)

    // ---- App
    var theme by E(ThemeMode.values(), ThemeMode.AUTO)
    var backdrop by E(Backdrop.values(), Backdrop.BLUE)

    fun action(b: PadButton): Bind = Bind.parse(sp.getString("btn_${b.name}", null)) ?: Bind.of(PadAction.defaults.getValue(b))
    fun setAction(b: PadButton, a: Bind) = put { putString("btn_${b.name}", a.key) }
    /** Segunda función, al mantener presionado. */
    fun hold(b: PadButton): Bind? = Bind.parse(sp.getString("hold_${b.name}", null))
    fun setHold(b: PadButton, a: Bind?) = put { if (a == null || a.action == PadAction.NONE) remove("hold_${b.name}") else putString("hold_${b.name}", a.key) }
    /** Tercera función, al presionar dos veces seguidas. */
    fun twice(b: PadButton): Bind? = Bind.parse(sp.getString("twice_${b.name}", null))
    fun setTwice(b: PadButton, a: Bind?) = put { if (a == null || a.action == PadAction.NONE) remove("twice_${b.name}") else putString("twice_${b.name}", a.key) }
    fun resetActions() = put { PadButton.values().forEach { remove("btn_${it.name}"); remove("hold_${it.name}"); remove("twice_${it.name}") }; Dir.values().forEach { remove("dir_${it.name}") } }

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

    // ---- Perfiles y respaldo
    /** Lo que es de cada equipo y no de un perfil. */
    private val fixed = listOf("cal_", "led_", "use_", "map_", "axes_", "gear", "learned", "list_recent", "list_clip", "best_", "opt_s_", "txt_", "paused", "auto", "perPad", "padLast", "padBack")
    private fun own(k: String) = k == "pausedApps" || fixed.none { k.startsWith(it) }
    fun dump(take: (String) -> Boolean = ::own) = org.json.JSONObject().also { j ->
        sp.all.filterKeys(take).forEach { (k, v) ->
            val t = when (v) { is Boolean -> "b"; is Int -> "i"; is Float -> "f"; is String -> "s"; is Set<*> -> "l"; else -> null } ?: return@forEach
            j.put(k, org.json.JSONArray().put(t).put(when (v) { is Set<*> -> org.json.JSONArray(v.map { it.toString() }); is Float -> v.toDouble(); else -> v }))
        }
    }
    fun load(j: org.json.JSONObject, take: (String) -> Boolean = ::own) {
        forget.forEach { it() }
        put {
            sp.all.keys.filter(take).forEach { remove(it) }
            for (k in j.keys()) {
                if (!take(k) || k.length > 200) continue; val a = j.optJSONArray(k) ?: continue
                when (a.optString(0)) {
                    "b" -> putBoolean(k, a.optBoolean(1)); "i" -> putInt(k, a.optInt(1)); "f" -> putFloat(k, a.optDouble(1).toFloat()); "s" -> putString(k, a.optString(1).take(200_000))
                    "l" -> a.optJSONArray(1)?.let { l -> putStringSet(k, (0 until l.length()).map { l.optString(it) }.toSet()) }
                }
            }
        }
        upgrade()
    }

    fun resetAll() { forget.forEach { it() }; put { clear() }; forget.forEach { it() } }
}
