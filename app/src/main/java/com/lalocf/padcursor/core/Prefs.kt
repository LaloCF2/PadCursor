package com.lalocf.padcursor.core

import android.content.Context
import android.content.SharedPreferences
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** Cada tipo de pantalla recuerda su propio tamaño y velocidad. */
enum class ScreenKind(val title: String) { PHONE("Teléfono"), TABLET("Tablet"), BIG("Monitor o TV") }

enum class CursorStyle(val title: String) { CIRCLE("Círculo"), RING("Aro"), DOT("Punto"), CROSS("Mira"), ARROW("Flecha") }

enum class DpadMode(val title: String) { JUMP("Saltar entre botones"), NUDGE("Mover poco a poco"), SCROLL("Desplazar") }

enum class ThemeMode(val title: String) { AUTO("Automático"), LIGHT("Claro"), DARK("Oscuro") }

object Prefs {
    private lateinit var sp: SharedPreferences
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    fun init(ctx: Context) { sp = ctx.getSharedPreferences("padcursor", Context.MODE_PRIVATE) }
    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }
    private fun changed() { listeners.forEach { it() } }

    private class B(val def: Boolean) : ReadWriteProperty<Any?, Boolean> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = sp.getBoolean(property.name, def)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) { sp.edit().putBoolean(property.name, value).apply(); changed() }
    }
    private class F(val def: Float) : ReadWriteProperty<Any?, Float> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = sp.getFloat(property.name, def)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Float) { sp.edit().putFloat(property.name, value).apply(); changed() }
    }
    private class I(val def: Int) : ReadWriteProperty<Any?, Int> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = sp.getInt(property.name, def)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) { sp.edit().putInt(property.name, value).apply(); changed() }
    }
    private class E<T : Enum<T>>(val values: Array<T>, val def: T) : ReadWriteProperty<Any?, T> {
        override fun getValue(thisRef: Any?, property: KProperty<*>): T {
            val n = sp.getString(property.name, null)
            return values.firstOrNull { it.name == n } ?: def
        }
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) { sp.edit().putString(property.name, value.name).apply(); changed() }
    }

    // Cursor
    var style by E(CursorStyle.values(), CursorStyle.CIRCLE)
    var color by I(0xFFFF8A1F.toInt())
    var opacity by F(0.95f)
    var trail by B(true)
    var ripple by B(true)
    var hideSeconds by I(6)          // 0 = nunca
    fun size(k: ScreenKind) = sp.getFloat("size_$k", when (k) { ScreenKind.PHONE -> 1f; ScreenKind.TABLET -> 0.8f; ScreenKind.BIG -> 0.85f })
    fun setSize(k: ScreenKind, v: Float) { sp.edit().putFloat("size_$k", v).apply(); changed() }
    fun speed(k: ScreenKind) = sp.getFloat("speed_$k", 1f)
    fun setSpeed(k: ScreenKind, v: Float) { sp.edit().putFloat("speed_$k", v).apply(); changed() }
    fun kbSize(k: ScreenKind) = sp.getFloat("kb_$k", 1f)
    fun setKbSize(k: ScreenKind, v: Float) { sp.edit().putFloat("kb_$k", v).apply(); changed() }

    // Joysticks
    var deadzone by F(0.14f)
    var curve by F(2f)
    var smooth by B(true)
    var swapSticks by B(false)
    var scrollSpeed by F(1f)
    var invertScroll by B(false)
    var dpad by E(DpadMode.values(), DpadMode.JUMP)
    var vibrate by B(true)
    var preferExternal by B(true)

    // Teclado
    var autoKeyboard by B(true)
    var hideSystemKeyboard by B(true)
    var suggestions by B(true)
    var learnWords by B(true)

    // Pausa
    var paused by B(false)
    var pauseInGames by B(true)
    var pausedApps: Set<String>
        get() = sp.getStringSet("pausedApps", emptySet())!!.toSet()
        set(v) { sp.edit().putStringSet("pausedApps", v).apply(); changed() }
    /** Juegos detectados en los que el usuario sí quiere usar PadCursor. */
    var allowedGames: Set<String>
        get() = sp.getStringSet("allowedGames", emptySet())!!.toSet()
        set(v) { sp.edit().putStringSet("allowedGames", v).apply(); changed() }

    var theme by E(ThemeMode.values(), ThemeMode.AUTO)

    fun action(b: PadButton): PadAction {
        val n = sp.getString("btn_${b.name}", null)
        return PadAction.values().firstOrNull { it.name == n } ?: PadAction.defaults.getValue(b)
    }
    fun setAction(b: PadButton, a: PadAction) { sp.edit().putString("btn_${b.name}", a.name).apply(); changed() }
    fun resetActions() {
        val e = sp.edit(); PadButton.values().forEach { e.remove("btn_${it.name}") }; e.apply(); changed()
    }
    /** Botón que hace una acción, para enseñar pistas correctas aunque se haya reconfigurado. */
    fun buttonFor(a: PadAction) = PadButton.values().firstOrNull { action(it) == a }

    // Palabras aprendidas
    var learned: Set<String>
        get() = sp.getStringSet("learned", emptySet())!!.toSet()
        set(v) { sp.edit().putStringSet("learned", v).apply() }
}
