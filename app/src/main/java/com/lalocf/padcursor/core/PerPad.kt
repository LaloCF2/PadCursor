package com.lalocf.padcursor.core

import android.content.Context
import android.content.SharedPreferences
import android.view.InputDevice
import org.json.JSONObject

/**
 * Cada control con su propia configuración. Lo que se cambia siempre es del control que está en la mano; al pasar a
 * otro, lo del primero se guarda aparte y entra lo del segundo. Lo que no depende del control sigue igual en todos.
 */
object PerPad {
    private lateinit var sp: SharedPreferences
    fun init(c: Context) { sp = c.getSharedPreferences("controles", Context.MODE_PRIVATE) }
    class Known(val id: String, val name: String, val model: String)

    /** Dos controles del mismo modelo se distinguen por la huella que les da Android. */
    fun idOf(d: InputDevice) = Pad.idOf(d) + "_" + d.descriptor.orEmpty().take(10)
    var now: String get() = sp.getString("ahora", "").orEmpty(); private set(v) { sp.edit().putString("ahora", v).apply() }
    val all: List<Known> get() = sp.getString("orden", "").orEmpty().split('\n').filter { it.isNotEmpty() }.map { Known(it, sp.getString("nombre_$it", null) ?: it, it.substringBeforeLast('_')) }
    fun nameOf(d: InputDevice?): String? = d?.let { sp.getString("nombre_${idOf(it)}", null) }
    fun rename(id: String, n: String) { val s = Profiles.clean(n); if (s.isNotEmpty()) sp.edit().putString("nombre_$id", s).apply() }
    fun saved(id: String) = id == now || sp.contains("c_$id")

    private val EXACT = setOf("deadzone", "curve", "smooth", "smoothing", "accel", "magnet", "ratioY", "outer", "slowPower", "fastPower", "trigger", "holdMs", "twiceMs", "menuSpeed", "swapSticks", "dpad", "scrollSpeed", "scrollSide", "invertScroll", "glideScroll",
        "dragOther", "dragMs", "dragSpeed", "look", "vibrate", "vibPower", "vibLength", "vibStyle", "vibMotor", "player", "offMinutes", "offWithScreen", "saver", "batteryAlert", "padUse", "padSpeed", "list_comboLines", "combosV", "wheelRange", "wheelFlip", "aimSpeed", "gameGyro", "skin", "motorCal")
    private val START = listOf("btn_", "hold_", "twice_", "dir_", "feel_", "light", "led", "xbox", "gyro", "glow")
    fun mine(k: String) = k in EXACT || (START.any { k.startsWith(it) } && !k.startsWith("led_"))

    /** Se está usando este control: entra lo suyo. Regresa true si cambió algo. */
    fun enter(d: InputDevice): Boolean {
        val id = idOf(d); val old = now
        if (!sp.contains("nombre_$id")) { val base = PadKind.detect(d).title; val same = all.count { it.name.startsWith(base) }; sp.edit().putString("nombre_$id", if (same == 0) base else "$base ${same + 1}").putString("orden", (all.map { it.id } + id).joinToString("\n")).apply() }
        if (id == old) return false
        if (!Prefs.perPad) { now = id; return false }
        if (old.isNotEmpty()) sp.edit().putString("c_$old", Prefs.dump(::mine).toString()).apply()
        now = id
        // Uno nuevo empieza como otro de su mismo modelo o, si no hay, con lo que se venía usando.
        val j = sp.getString("c_$id", null) ?: all.firstOrNull { it.id != id && it.id != old && it.model == id.substringBeforeLast('_') }?.let { sp.getString("c_${it.id}", null) } ?: return false
        Report.note("Entra la configuración de ${sp.getString("nombre_$id", "")}")
        return runCatching { Prefs.load(JSONObject(j), ::mine) }.isSuccess
    }
    /** Copia al control de ahora lo que tiene otro. */
    fun copyFrom(id: String): Boolean { val j = sp.getString("c_$id", null) ?: return false; return runCatching { Prefs.load(JSONObject(j), ::mine) }.isSuccess }
    fun forget(id: String) { val e = sp.edit().remove("c_$id"); if (id != now) e.remove("nombre_$id").remove("fw_$id").remove("mac_$id").putString("orden", all.map { it.id }.filter { it != id }.joinToString("\n")); e.apply() }

    /** Dirección Bluetooth, para volver a llamarlo. Nunca sale del equipo. */
    fun address(id: String) = sp.getString("mac_$id", null)
    fun setAddress(id: String, v: String) = sp.edit().putString("mac_$id", v).apply()
    fun clear() = sp.edit().clear().apply()
    fun export() = JSONObject().also { j -> sp.all.forEach { (k, v) -> if (v is String && k != "ahora" && !k.startsWith("mac_")) j.put(k, v) } }
    fun import(j: JSONObject) { val e = sp.edit(); for (k in j.keys()) if (k == "orden" || k.startsWith("c_") || k.startsWith("nombre_") || k.startsWith("fw_")) e.putString(k, j.optString(k).take(400_000)); e.apply() }

    // ---- Versión interna, para no preguntarla cada vez
    fun firmware(id: String) = sp.getString("fw_$id", null)
    fun setFirmware(id: String, v: String) = sp.edit().putString("fw_$id", v).apply()
}
