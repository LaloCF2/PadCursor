package com.lalocf.padcursor.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Lo que PadCursor se ha aprendido de cada juego. Son huellas y curvas, nunca sonido grabado. */
object Memories {
    private lateinit var dir: File; private val open = HashMap<String, MutableList<Known>>()
    fun init(c: Context) { dir = File(c.filesDir, "memoria").apply { mkdirs() } }
    private fun file(p: String) = File(dir, "$p.json")
    private fun hex(f: FloatArray) = f.joinToString("") { "%02x".format((it * 255).toInt().coerceIn(0, 255)) }
    private fun raw(s: String) = FloatArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16) / 255f }
    fun of(pkg: String): MutableList<Known> = open.getOrPut(pkg) { runCatching { read(JSONArray(file(pkg).readText())) }.getOrElse { ArrayList() } }
    private fun read(a: JSONArray) = ArrayList<Known>().also { l -> for (i in 0 until a.length().coerceAtMost(Learner.MOST)) { val j = a.getJSONObject(i); val v = raw(j.getString("huella")); val h = raw(j.getString("hondo")); val t = raw(j.getString("agudo")); if (v.size % Print.B != 0 || v.isEmpty() || h.size != Known.ENV || t.size != Known.ENV) continue
        l.add(Known(j.getString("id").filter { it.isLetterOrDigit() }, Print(v.size / Print.B, v), j.getInt("n"), j.getDouble("fuerza").toFloat(), j.getInt("ms"), h, t, j.optDouble("mio").toFloat(), j.optDouble("ajuste", 1.0).toFloat(), j.optBoolean("usar", true), j.optString("nombre").take(40), j.optString("otra"), j.optBoolean("musica"), j.optBoolean("real"), j.optLong("ultima"), j.optInt("golpe"))) } }
    private fun write(l: List<Known>) = JSONArray().also { a -> l.toList().forEach { k -> a.put(JSONObject().put("id", k.id).put("huella", hex(k.print.v)).put("n", k.n).put("fuerza", k.loud.toDouble()).put("ms", k.ms).put("hondo", hex(k.heavy)).put("agudo", hex(k.light)).put("mio", k.mine.toDouble()).put("ajuste", k.power.toDouble()).put("usar", k.on).put("nombre", k.name).put("otra", k.buzz).put("musica", k.music).put("real", k.real).put("ultima", k.last).put("golpe", k.hurt)) } }
    fun save(pkg: String) { val l = open[pkg] ?: return; runCatching { if (l.isEmpty()) file(pkg).delete() else file(pkg).writeText(write(l).toString()) }.onFailure { Report.note("Memoria de $pkg: $it") } }
    fun forget(pkg: String) { open[pkg]?.clear(); file(pkg).delete() }
    /** Juegos de los que ya se sabe algo. */
    fun games(): List<String> = (dir.listFiles().orEmpty().map { it.name.removeSuffix(".json") } + open.filter { it.value.isNotEmpty() }.keys).distinct()
    fun json() = JSONObject().also { o -> games().forEach { o.put(it, write(of(it))) } }
    fun import(o: JSONObject) { o.keys().forEach { p -> if (Regex("[A-Za-z0-9_.]+").matches(p)) runCatching { val l = read(o.getJSONArray(p)); of(p).apply { clear(); addAll(l) }; save(p) } } }
}
