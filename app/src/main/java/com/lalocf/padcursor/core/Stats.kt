package com.lalocf.padcursor.core

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import org.json.JSONObject
import java.time.LocalDate

/** Tus números: cuánto ha caminado el cursor, qué botón usas más y cuántas horas. Se quedan en este equipo. */
object Stats {
    private lateinit var sp: SharedPreferences
    var meters = 0.0; private set
    var minutes = 0.0; private set
    private val counts = HashMap<String, Int>(); private val days = HashMap<String, Float>()
    var since = 0L; private set
    /** Minutos y última vez de cada app, para el modo consola. */
    private val apps = HashMap<String, FloatArray>(); private val lastAt = HashMap<String, Long>(); private var front = ""; private var frontAt = 0L
    /** Minutos por día de cada app, y los últimos ratos de juego, para su ficha. */
    private val daily = HashMap<String, HashMap<String, Float>>(); private val turns = ArrayDeque<Triple<String, Long, Long>>()
    private var lastUse = 0L; private var savedAt = 0L; private var dirty = false; private var today = ""; private var dayAt = 0L

    fun init(c: Context) {
        sp = c.getSharedPreferences("numeros", Context.MODE_PRIVATE)
        val j = runCatching { JSONObject(sp.getString("todo", "{}")!!) }.getOrDefault(JSONObject())
        meters = j.optDouble("metros", 0.0); minutes = j.optDouble("minutos", 0.0); since = j.optLong("desde", 0L)
        j.optJSONObject("apps")?.let { o -> o.keys().forEach { k -> o.optJSONArray(k)?.let { a -> apps[k] = floatArrayOf(a.optDouble(0).toFloat()); lastAt[k] = a.optLong(1); a.optJSONObject(2)?.let { d -> daily[k] = HashMap<String, Float>().also { m -> d.keys().forEach { q -> m[q] = d.optDouble(q).toFloat() } } } } }; j.optJSONArray("ratos")?.let { l -> for (i in 0 until l.length()) l.optJSONArray(i)?.let { turns.add(Triple(it.optString(0), it.optLong(1), it.optLong(2))) } } }
        j.optJSONObject("botones")?.let { o -> o.keys().forEach { counts[it] = o.optInt(it) } }; j.optJSONObject("dias")?.let { o -> o.keys().forEach { days[it] = o.optDouble(it).toFloat() } }
    }
    /** Cambió la app que está al frente; vacío si es el inicio o se apagó la pantalla. */
    fun front(pkg: String) { if (pkg == front) return; val now = SystemClock.uptimeMillis(); count(now); front = pkg; frontAt = now; if (pkg.isNotEmpty()) { lastAt[pkg] = System.currentTimeMillis(); dirty = true } }
    private fun count(now: Long) { if (front.isNotEmpty() && frontAt != 0L) { val m = (now - frontAt) / 60_000f; if (m > 0.05f) { apps.getOrPut(front) { FloatArray(1) }[0] += m.coerceAtMost(600f); val end = System.currentTimeMillis(); val d = LocalDate.now().toString(); daily.getOrPut(front) { HashMap() }.let { it[d] = (it[d] ?: 0f) + m.coerceAtMost(600f) }; val from = end - (now - frontAt); val t = turns.lastOrNull(); if (t != null && t.first == front && from - t.third < 30_000) turns[turns.size - 1] = Triple(front, t.second, end) else { turns.add(Triple(front, from, end)); while (turns.size > 240) turns.removeFirst() }
            lastAt[front] = end; dirty = true } }; frontAt = now }
    /** Minutos de esa app en los últimos siete días, de hace seis a hoy. */
    fun weekIn(pkg: String): List<Pair<LocalDate, Float>> { count(SystemClock.uptimeMillis()); val t = LocalDate.now(); return (6 downTo 0).map { val d = t.minusDays(it.toLong()); d to (daily[pkg]?.get(d.toString()) ?: 0f) } }
    /** Qué app estaba al frente en ese momento, si se alcanza a saber. */
    fun playing(at: Long): String? = turns.lastOrNull { at in it.second - 1500..it.third + 1500 }?.first
    fun minutesIn(pkg: String) = apps[pkg]?.get(0) ?: 0f
    fun lastIn(pkg: String) = lastAt[pkg] ?: 0L
    private fun touch() { dirty = true; if (since == 0L) since = System.currentTimeMillis() }
    /** Hay actividad en el control: entre un aviso y otro, hasta 30 segundos cuentan como tiempo de uso. */
    fun used(now: Long) {
        val d = now - lastUse; if (d < 1000 && lastUse != 0L) return; lastUse = now
        if (d in 1..30_000) { val m = d / 60_000.0; minutes += m; if (now - dayAt > 60_000 || today.isEmpty()) { dayAt = now; today = LocalDate.now().toString() }; days[today] = (days[today] ?: 0f) + m.toFloat(); touch() }
        if (dirty && now - savedAt > 45_000) save()
    }
    /** px recorridos en una pantalla de esa densidad. */
    fun moved(px: Float, dpi: Int) { if (px <= 0f) return; meters += px / dpi.coerceAtLeast(80) * 0.0254; touch() }
    fun pressed(b: String) { counts[b] = (counts[b] ?: 0) + 1; touch() }
    val presses get() = counts.values.sum()
    fun top(n: Int): List<Pair<String, Int>> = counts.entries.sortedByDescending { it.value }.take(n).map { it.key to it.value }
    /** Minutos de los últimos siete días, de hace seis a hoy. */
    fun week(): List<Pair<LocalDate, Float>> { val t = LocalDate.now(); return (6 downTo 0).map { val d = t.minusDays(it.toLong()); d to (days[d.toString()] ?: 0f) } }
    fun save() {
        if (::sp.isInitialized) count(SystemClock.uptimeMillis()); if (!dirty || !::sp.isInitialized) return; dirty = false; savedAt = SystemClock.uptimeMillis(); val stale = LocalDate.now().minusDays(13).toString(); daily.values.forEach { m -> m.keys.removeAll { it < stale } }; val old = LocalDate.now().minusDays(40).toString(); days.keys.removeAll { it < old }
        sp.edit().putString("todo", JSONObject().put("metros", meters).put("minutos", minutes).put("desde", since).put("apps", JSONObject().also { o -> for (k in lastAt.keys) o.put(k, org.json.JSONArray().put((apps[k]?.get(0) ?: 0f).toDouble()).put(lastAt[k]).put(JSONObject().also { q -> daily[k]?.forEach { (d, v) -> q.put(d, v.toDouble()) } })) }).put("ratos", org.json.JSONArray().also { l -> turns.forEach { l.put(org.json.JSONArray().put(it.first).put(it.second).put(it.third)) } }).put("botones", JSONObject(counts as Map<*, *>)).put("dias", JSONObject().also { o -> days.forEach { (k, v) -> o.put(k, v.toDouble()) } }).toString()).apply()
    }
    fun reset() { meters = 0.0; minutes = 0.0; since = 0L; counts.clear(); days.clear(); apps.clear(); lastAt.clear(); daily.clear(); turns.clear(); dirty = false; sp.edit().clear().apply() }
}
