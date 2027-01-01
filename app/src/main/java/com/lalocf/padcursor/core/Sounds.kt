package com.lalocf.padcursor.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** La huella de un sonido: cómo se reparte en 16 tonos cada 10 ms desde que empieza. Con esto se reconoce, no con la grabación. */
class Print(val frames: Int, val v: FloatArray) {
    companion object {
        const val B = Spectrum.BANDS; const val MAX = 32; const val LESS = 8
        /** [hist] son cuadros seguidos; [at] es donde empieza el sonido. Lo que ya sonaba antes se le resta. */
        fun of(hist: List<ByteArray>, at: Int, frames: Int): Print {
            val floor = FloatArray(B); val from = max(0, at - 9); val to = max(0, at - 2); if (to > from) { for (i in from until to) for (b in 0 until B) floor[b] += pow(hist[i][b]); for (b in 0 until B) floor[b] /= (to - from).toFloat() }
            val o = FloatArray(frames * B); for (f in 0 until frames) { val h = hist.getOrNull(at + f) ?: break; for (b in 0 until B) { val p = pow(h[b]) - floor[b] * 1.3f; o[f * B + b] = if (p <= 1e-7f) 0f else ((10f * kotlin.math.log10(p) + 62f) / 62f).coerceAtLeast(0f) } }
            return Print(frames, o)
        }
        private val table = FloatArray(256) { Math.pow(10.0, (it / 255.0 * 90 - 90) / 10).toFloat() }
        private fun pow(b: Byte) = table[b.toInt() and 255]
        /** De 0 a 1: qué tanto se parecen en sus primeros [n] cuadros, sin importar cuál suena más fuerte. */
        fun like(a: Print, x: Print, shift: Int, n: Int): Float {
            val m = min(n, a.frames); var ma = 0f; var mx = 0f; var c = 0
            for (f in 0 until m) { val g = f + shift; if (g < 0 || g >= x.frames) continue; for (b in 0 until B) { ma += a.v[f * B + b]; mx += x.v[g * B + b]; c++ } }; if (c < 4 * B) return 0f; ma /= c; mx /= c
            var d = 0f; var ea = 1e-6f; var ex = 1e-6f
            for (f in 0 until m) { val g = f + shift; if (g < 0 || g >= x.frames) continue; for (b in 0 until B) { val p = a.v[f * B + b] - ma; val q = x.v[g * B + b] - mx; d += p * q; ea += p * p; ex += q * q } }
            return (d / sqrt(ea * ex)).coerceIn(0f, 1f)
        }
    }
}
/** Un sonido que el usuario le enseñó a un juego y lo que se siente con él. */
class Taught(val id: String, var name: String, val pkg: String, var buzz: String, var power: Float = 1f, var strict: Float = 0.5f, var color: Int = 0, var on: Boolean = true, val prints: MutableList<Print> = ArrayList())

object Sounds {
    private lateinit var dir: File; val all = ArrayList<Taught>()
    /** Cambia cada vez que se guarda, para que el servicio vuelva a leerlos. */
    @Volatile var turn = 0; private set
    fun init(c: Context) { dir = File(c.filesDir, "sonidos").apply { mkdirs() }; runCatching { load(JSONArray(File(dir, "lista.json").readText())) } }
    private fun load(a: JSONArray) { all.clear(); for (i in 0 until a.length()) { val j = a.getJSONObject(i); val t = Taught(j.getString("id").filter { it.isLetterOrDigit() }, j.getString("name").take(40), j.getString("pkg"), j.getString("buzz"), j.optDouble("power", 1.0).toFloat(), j.optDouble("strict", 0.5).toFloat(), j.optInt("color"), j.optBoolean("on", true)); val p = j.getJSONArray("prints"); for (k in 0 until p.length()) { val s = p.getString(k); val n = s.length / 2 / Print.B; t.prints.add(Print(n, FloatArray(n * Print.B) { s.substring(it * 2, it * 2 + 2).toInt(16) / 255f })) }; all.add(t) } }
    fun json() = JSONArray().also { a -> for (t in all) a.put(JSONObject().put("id", t.id).put("name", t.name).put("pkg", t.pkg).put("buzz", t.buzz).put("power", t.power.toDouble()).put("strict", t.strict.toDouble()).put("color", t.color).put("on", t.on).put("prints", JSONArray().also { p -> t.prints.forEach { x -> p.put(x.v.joinToString("") { "%02x".format((it * 255).toInt().coerceIn(0, 255)) }) } })) }
    fun import(a: JSONArray) { runCatching { load(a) }; save() }
    fun save() { turn++; runCatching { File(dir, "lista.json").writeText(json().toString()) }.onFailure { Report.note("Sonidos: $it") } }
    fun of(pkg: String) = all.filter { it.pkg == pkg }
    fun put(t: Taught) { if (t !in all) all.add(t); save() }
    fun drop(t: Taught) { all.remove(t); File(dir, t.id + ".pcm").delete(); save() }
    fun newId() = "s" + java.lang.Long.toString(System.currentTimeMillis(), 36)
    /** La grabación corta del ejemplo, solo para poder volver a oírla. */
    fun keep(t: Taught, pcm: ShortArray) { runCatching { val b = java.nio.ByteBuffer.allocate(pcm.size * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN); pcm.forEach { b.putShort(it) }; File(dir, t.id + ".pcm").writeBytes(b.array()) } }
    fun clip(t: Taught): ShortArray? = runCatching { val b = java.nio.ByteBuffer.wrap(File(dir, t.id + ".pcm").readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN); ShortArray(b.remaining() / 2) { b.short } }.getOrNull()
}

/** Va comparando lo que suena con lo enseñado. Contesta en cuanto está seguro: a los 80 ms si es idéntico, o al terminar el sonido. */
class Matcher(private val list: List<Taught>, private val hit: (Taught, Float) -> Unit) {
    private class Try(val at: Long) { val best = HashMap<Taught, Float>() }
    private val hist = ArrayDeque<ByteArray>(); private var n = 0L; private val open = ArrayList<Try>(); private val last = HashMap<Taught, Long>(); private val keep = Print.MAX + 24
    /** Lo más parecido que se ha oído hace poco, para enseñarlo en la app. */
    var nearest = 0f; private set
    fun feed(h: Heard) {
        hist.addLast(h.bands); if (hist.size > keep) hist.removeFirst(); n++; nearest *= 0.995f
        if (h.jump > 1f && h.loud > 0.003f && (open.isEmpty() || n - open.last().at > 3)) { if (open.size > 7) open.removeAt(0); open.add(Try(n)) }
        val it = open.iterator(); while (it.hasNext()) { val t = it.next(); val age = (n - t.at + 1).toInt(); if (age > Print.MAX + 2) { it.remove(); continue }; if (age == 8 || age == 14 || age == 22 || age == Print.MAX) if (judge(t, age)) { it.remove() } }
    }
    private fun judge(t: Try, age: Int): Boolean {
        val snap = hist.toList(); val at = snap.size - age; if (at < 0) return true; val x = Print.of(snap, at, age); var top: Taught? = null; var score = 0f; var sure = false
        for (s in list) { if (!s.on || n - (last[s] ?: -999L) < 25) continue
            for (p in s.prints) { val len = min(p.frames, age); var v = 0f; for (d in -2..2) v = max(v, Print.like(p, x, d, len)); val need = need(s.strict); val done = age >= p.frames; if (!done) { if (v < need + (1f - need) * 0.55f) continue } else if (v < need) { nearest = max(nearest, v); continue }; nearest = max(nearest, v); if (v > score) { score = v; top = s; sure = true } }
        }
        val w = top ?: return false; if (sure) { last[w] = n; hit(w, score); return true }; return false
    }
    companion object { fun need(strict: Float) = 0.70f + 0.24f * strict }
}
