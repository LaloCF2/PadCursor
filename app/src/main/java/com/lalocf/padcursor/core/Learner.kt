package com.lalocf.padcursor.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Un sonido que PadCursor se aprendió solo en un juego y la vibración que le toca. La forma sale de cómo sonó de verdad: lo
 * hondo para el motor pesado, lo crujiente para el ligero, y se va afinando cada vez que vuelve a oírse.
 */
class Known(val id: String, val print: Print, var n: Int, var loud: Float, var ms: Int, val heavy: FloatArray, val light: FloatArray, var mine: Float, var power: Float = 1f, var on: Boolean = true, var name: String = "", var buzz: String = "", var music: Boolean = false, var real: Boolean = false, var last: Long = 0L, var hurt: Int = 0) {
    val learned get() = n >= Learner.SURE
    /** Casi siempre que suena, baja la vida: es que te pegaron. */
    val pain get() = hurt >= 2 && hurt * 2 >= n
    private var made: Buzz? = null; private var madeAt = -1
    /** Su vibración, lista para tocarse. */
    fun wave(): Buzz { Buzz.of(buzz)?.let { return it }; val m = made; if (m != null && madeAt == n) return m; return Buzz("k$id", name, ms.coerceIn(Buzz.SHORT, Buzz.LONG), FloatArray(Buzz.POINTS) { Buzz.at(heavy, it / (Buzz.POINTS - 1f)) }, FloatArray(Buzz.POINTS) { Buzz.at(light, it / (Buzz.POINTS - 1f)) }, FloatArray(Buzz.POINTS) { if (mine > 0.6f) Buzz.at(light, it / (Buzz.POINTS - 1f)) * 0.7f else 0f }).also { made = it; madeAt = n } }
    /** Qué tan fuerte le toca esta vez: su fuerza de siempre, movida por qué tan fuerte sonó ahora. */
    fun force(e: Float, soft: Float, hard: Float): Float { val loud = if (pain) loud.coerceAtLeast(0.72f) else loud; val t = ((loud - 0.25f) / 0.5f).coerceIn(0f, 1f); val k = t * t * (3 - 2 * t); return ((soft + (hard - soft) * k) * (0.6f + 0.4f * loud) * (e / loud.coerceAtLeast(0.02f)).pow(0.6f).coerceIn(0.55f, 1.4f) * power).coerceIn(0f, 1f) }
    val title get() = name.ifEmpty { if (pain) "Te pegan" else if (music) "Parece música" else if (mine > 0.6f) "Al apretar el gatillo" else if (loud > 0.6f) (if (ms > 450) "Fuerte y largo" else "Golpe fuerte") else if (loud > 0.3f) (if (ms > 450) "Mediano y largo" else "Golpe mediano") else "Suave" }
    companion object { const val ENV = 24 }
}

/** Va agrupando los sonidos de un juego. No sabe qué son: solo que son el mismo de antes. */
class Learner(val list: MutableList<Known>, private val changed: () -> Unit = {}) {
    private class Event(val at: Long, var e: Float, val held: Boolean) { var known: Known? = null; var peak = 0f; var quiet = 0; var rumble: FloatArray? = null; var hurt = false }
    private val hist = ArrayDeque<Heard>(); private val es = ArrayDeque<Float>(); private var n = 0L; private val open = ArrayList<Event>()
    private val gaps = HashMap<Known, ArrayDeque<Long>>(); private val seen = HashMap<Known, Long>(); private var made = 0
    /** Cada 10 ms. */
    fun feed(h: Heard, e: Float) {
        hist.addLast(h); es.addLast(e); if (hist.size > KEEP) { hist.removeFirst(); es.removeFirst() }; n++; val it = open.iterator()
        while (it.hasNext()) { val v = it.next(); v.e = if (n - v.at < 6) max(v.e, e) else v.e; v.peak = max(v.peak, e); val age = (n - v.at).toInt(); if (e < v.peak * 0.13f) v.quiet++ else v.quiet = 0; if (age >= LONG || age >= Print.LESS + 2 && v.quiet >= 5 || age > 14 && newer(v, age)) { it.remove(); learn(v, age - v.quiet) } }
    }
    /** Ya empezó otro golpe encima: lo de este termina ahí. */
    private fun newer(v: Event, age: Int) = open.any { it !== v && it.at > v.at && it.e > v.e * 0.6f }
    private fun frames() = hist.map { it.bands }
    private fun print(at: Long, len: Int): Print? { val i = hist.size - (n - at).toInt() - 1; return if (i < 0) null else Print.of(frames(), i, len) }
    /** Empezó un golpe hace [ago] cuadros. */
    fun start(e: Float, held: Boolean, ago: Int = 1) { val at = n - ago; if (open.any { at - it.at < 6 }) return; if (open.size > 5) open.removeAt(0); open.add(Event(at, e, held)) }
    /** Segunda mirada, a los 50 y a los 90 ms, cuando ya se oye mejor. */
    fun second(): Pair<Known, Float>? { val v = open.lastOrNull() ?: return null; if (v.known != null) return null; return when (n - v.at) { 4L -> guess(v, 0.93f, 0.03f); 9L -> guess(v, 0.84f, 0.02f); else -> null }?.let { it to v.e } }
    /** Cuánto lleva sonando el último golpe, en milisegundos. */
    val age get() = open.lastOrNull()?.let { ((n - it.at + 1) * 10).toInt() } ?: 0
    private fun guess(v: Event, need: Float, gap: Float): Known? {
        val len = (n - v.at + 1).toInt(); val x = print(v.at, len) ?: return null; var a = 0f; var b = 0f; var k: Known? = null
        for (q in list) { if (!q.learned) continue; var s = 0f; for (d in -1..1) s = max(s, Print.like(q.print, x, d, len)); if (s > a) { b = a; a = s; k = q } else if (s > b) b = s }
        if (a < need || a - b < gap && b > 0f) return null; v.known = k; return k
    }
    /** El juego mandó su propia vibración: es la mejor maestra. */
    fun rumble(strong: Float, weak: Float) { val v = open.lastOrNull() ?: return; val r = v.rumble ?: FloatArray(3).also { v.rumble = it }; r[0] = max(r[0], strong); r[1] = max(r[1], weak); r[2]++ }
    /** Acaba de bajar la vida: lo que está sonando, o lo que sonó hace nada, es de un golpe. */
    fun hurt() { val v = open.filter { n - it.at < 70 }.maxByOrNull { it.e }; if (v != null) { v.hurt = true; return }; seen.filter { n - it.value < 60 }.maxByOrNull { it.key.loud }?.key?.let { it.hurt++ } }
    private fun learn(v: Event, len0: Int) {
        val len = len0.coerceIn(Print.LESS, LONG); val x = print(v.at, min(len, Print.MAX)) ?: return; var best = 0f; var k: Known? = null
        for (q in list) { var s = 0f; for (d in -2..2) s = max(s, Print.like(q.print, x, d, min(q.print.frames, x.frames))); val r = min(q.print.frames, x.frames) / max(q.print.frames, x.frames).toFloat(); s -= (1f - r) * 0.12f; if (s > best) { best = s; k = q } }
        // La forma de la vibración es la del propio sonido.
        val i0 = hist.size - (n - v.at).toInt() - 1; val hv = FloatArray(Known.ENV); val lt = FloatArray(Known.ENV); val top = v.peak.coerceAtLeast(0.01f)
        for (p in 0 until Known.ENV) { val f = i0 + (len - 1) * p / (Known.ENV - 1); val a = hist.getOrNull(f) ?: continue; val g = (max(es[f], es.getOrElse(f + 1) { 0f }) / top).pow(0.75f); hv[p] = (g * (0.3f + 1.15f * a.low - 0.45f * a.high)).coerceIn(0f, 1f); lt[p] = (g * (0.22f + 1.1f * a.high + 0.15f * (1f - a.low))).coerceIn(0f, 1f) }
        v.rumble?.let { r -> for (p in 0 until Known.ENV) { val g = max(hv[p], lt[p]).coerceAtLeast(if (p < 3) 1f else 0f); hv[p] = g * r[0]; lt[p] = g * r[1] } }
        val q = k
        if (q == null || best < SAME) {
            if (list.size >= MOST) { val w = list.filter { it.name.isEmpty() && it.buzz.isEmpty() && it.power == 1f && it.on }.minByOrNull { it.n * 1000L + (seen[it] ?: 0L) / 100 } ?: return; list.remove(w); gaps.remove(w); seen.remove(w) }
            val m = Known(java.lang.Long.toString(System.currentTimeMillis(), 36) + (made++ % 36).toString(36), x, 1, v.e, len * 10, hv, lt, if (v.held) 1f else 0f, real = v.rumble != null, last = System.currentTimeMillis(), hurt = if (v.hurt) 1 else 0); list.add(m); seen[m] = v.at; changed(); return
        }
        q.n++; if (v.hurt) q.hurt++; val a = max(1f / q.n, 0.1f); q.loud += (v.e - q.loud) * a; q.ms += ((len * 10 - q.ms) * a).toInt(); q.mine += ((if (v.held) 1f else 0f) - q.mine) * a; q.last = System.currentTimeMillis()
        if (v.rumble != null || !q.real) { if (v.rumble != null) q.real = true; for (p in 0 until Known.ENV) { q.heavy[p] += (hv[p] - q.heavy[p]) * a; q.light[p] += (lt[p] - q.light[p]) * a } }
        if (x.frames >= q.print.frames) for (z in q.print.v.indices) q.print.v[z] += (x.v[z] - q.print.v[z]) * a
        // Si vuelve siempre al mismo tiempo y sin apretar nada, es la música del juego.
        val g = gaps.getOrPut(q) { ArrayDeque() }; g.addLast(v.at - (seen[q] ?: v.at)); if (g.size > 10) g.removeFirst(); seen[q] = v.at
        if (g.size >= 8 && q.mine < 0.25f) { val m = g.sorted()[g.size / 2]; q.music = m in 15..260 && g.count { z -> abs(z - m) <= 4 || abs(z - 2 * m) <= 5 || m > 30 && abs(z * 2 - m) <= 5 } >= g.size - 2 } else if (q.mine >= 0.25f || q.pain) q.music = false
        changed()
    }
    companion object { const val SURE = 3; const val MOST = 64; private const val LONG = 110; private const val KEEP = 150; private const val SAME = 0.77f }
}
