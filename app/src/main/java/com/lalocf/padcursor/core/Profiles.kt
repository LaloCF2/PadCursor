package com.lalocf.padcursor.core

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Juegos completos de ajustes con nombre, para cambiar de uno a otro o guardarlos en un archivo. */
object Profiles {
    private lateinit var sp: SharedPreferences
    fun init(c: Context) { sp = c.getSharedPreferences("perfiles", Context.MODE_PRIVATE) }

    val names: List<String> get() = sp.getString("orden", "").orEmpty().split('\n').filter { it.isNotEmpty() && sp.contains("p_$it") }
    var current: String
        get() = sp.getString("actual", "").orEmpty()
        private set(v) { sp.edit().putString("actual", v).apply() }
    fun save(name: String) {
        val n = clean(name); if (n.isEmpty()) return
        sp.edit().putString("p_$n", Prefs.dump().toString()).putString("orden", (names + n).distinct().joinToString("\n")).putString("actual", n).apply()
    }
    fun delete(name: String) { val e = sp.edit().remove("p_$name").putString("orden", (names - name).joinToString("\n")); sp.all.filter { it.key.startsWith("auto_") && it.value == name }.keys.forEach { e.remove(it) }; if (current == name) e.remove("actual"); e.apply() }
    fun use(name: String): Boolean {
        val j = sp.getString("p_$name", null) ?: return false
        current = name; return runCatching { Prefs.load(JSONObject(j)) }.isSuccess
    }
    fun next(): String? { val l = names; if (l.isEmpty()) return null; val n = l[(l.indexOf(current) + 1) % l.size]; return if (use(n)) n else null }
    /** Perfil que se pone solo al conectar cierto control. */
    fun auto(pad: String): String? = sp.getString("auto_$pad", null)?.takeIf { it in names }
    fun setAuto(pad: String, name: String?) = sp.edit().apply { if (name == null) remove("auto_$pad") else putString("auto_$pad", name) }.apply()
    fun clean(s: String) = s.replace(Regex("[\\n\\r|]"), " ").trim().take(24)

    // ---- Archivo de respaldo
    fun export(): String = JSONObject().put("padcursor", 1).put("ajustes", Prefs.dump()).put("controles", PerPad.export()).put("sonidos", Sounds.json()).put("memoria", Memories.json()).put("calcomanias", com.lalocf.padcursor.gl.StickerArt.json()).put("perfiles", JSONArray().also { a -> names.forEach { n -> a.put(JSONObject().put("nombre", n).put("ajustes", JSONObject(sp.getString("p_$n", "{}")!!))) } }).toString(1)
    /** Regresa cuántos perfiles traía, o -1 si no es un respaldo de PadCursor. */
    fun import(text: String): Int {
        val j = runCatching { JSONObject(text) }.getOrNull()?.takeIf { it.optInt("padcursor") == 1 } ?: return -1
        val l = j.optJSONArray("perfiles") ?: JSONArray(); var n = 0
        for (i in 0 until minOf(l.length(), 40)) { val o = l.optJSONObject(i) ?: continue; val name = clean(o.optString("nombre")); val v = o.optJSONObject("ajustes") ?: continue; if (name.isEmpty()) continue; sp.edit().putString("p_$name", v.toString()).putString("orden", (names + name).distinct().joinToString("\n")).commit(); n++ }
        j.optJSONObject("controles")?.let { PerPad.import(it) }
        j.optJSONArray("sonidos")?.let { Sounds.import(it) }
        j.optJSONObject("memoria")?.let { Memories.import(it) }
        j.optJSONObject("calcomanias")?.let { com.lalocf.padcursor.gl.StickerArt.import(it) }
        j.optJSONObject("ajustes")?.let { Prefs.load(it) }
        return n
    }
}
