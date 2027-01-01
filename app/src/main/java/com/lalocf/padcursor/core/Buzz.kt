package com.lalocf.padcursor.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/** Una vibración dibujada: cuánto hace cada motor a lo largo del tiempo, de 0 a 1. */
class Buzz(val id: String, val name: String, val ms: Int, val heavy: FloatArray, val light: FloatArray, val trig: FloatArray) {
    val mine get() = !id.startsWith("_")
    val quiet get() = heavy.all { it < 0.02f } && light.all { it < 0.02f } && trig.all { it < 0.02f }
    fun lane(i: Int) = when (i) { 0 -> heavy; 1 -> light; else -> trig }
    /** Lo que queda de ella a partir de cierto momento. */
    fun from(t: Int): Buzz { if (t <= 0) return this; val k = t / ms.toFloat()
        fun cut(f: FloatArray) = FloatArray(POINTS) { at(f, k + (1f - k) * it / (POINTS - 1f)) }
        return Buzz(id, name, (ms - t).coerceAtLeast(30), cut(heavy), cut(light), cut(trig)) }
    fun copy(id: String = this.id, name: String = this.name, ms: Int = this.ms) = Buzz(id, name, ms, heavy.clone(), light.clone(), trig.clone())
    val line get() = "$id|${name.replace('|', ' ')}|$ms|${pack(heavy)}|${pack(light)}|${pack(trig)}"
    private fun pack(f: FloatArray) = f.joinToString("") { ((it * 35).toInt().coerceIn(0, 35)).toString(36) }

    companion object {
        /** Puntos en que se divide cada vibración, dure lo que dure. */
        const val POINTS = 48; const val SHORT = 60; const val LONG = 2500
        fun parse(s: String): Buzz? { val p = s.split('|'); if (p.size != 6) return null; fun un(t: String): FloatArray? = if (t.length != POINTS) null else FloatArray(POINTS) { (Character.digit(t[it], 36).coerceAtLeast(0)) / 35f }
            return Buzz(p[0], p[1], p[2].toIntOrNull()?.coerceIn(SHORT, LONG) ?: return null, un(p[3]) ?: return null, un(p[4]) ?: return null, un(p[5]) ?: return null) }
        /** El valor de una curva en un momento de 0 a 1. */
        fun at(f: FloatArray, t: Float): Float { val x = t.coerceIn(0f, 1f) * (f.size - 1); val i = x.toInt().coerceAtMost(f.size - 2); return f[i] + (f[i + 1] - f[i]) * (x - i) }

        private fun of(id: String, name: String, ms: Int, h: (Float) -> Float, l: (Float) -> Float, t: (Float) -> Float = { 0f }): Buzz {
            fun g(f: (Float) -> Float) = FloatArray(POINTS) { f(it / (POINTS - 1f)).coerceIn(0f, 1f) }
            return Buzz("_$id", name, ms, g(h), g(l), g(t)) }
        private fun fall(t: Float, k: Float) = exp(-k * t)
        private fun bump(t: Float, c: Float, w: Float) = exp(-((t - c) / w).pow(2))
        private fun noise(t: Float, n: Int): Float { val v = sin((t * n).toInt() * 12.9898f) * 43758.55f; return v - kotlin.math.floor(v) }
        val ready = listOf(
            of("toque", "Toquecito", 70, { 0f }, { fall(it, 2f) * 0.7f }), of("golpe", "Golpe", 180, { fall(it, 3.2f) }, { fall(it, 9f) * 0.8f }, { fall(it, 6f) * 0.5f }),
            of("disparo", "Disparo", 130, { fall(it, 4f) * 0.8f }, { fall(it, 10f) }, { fall(it, 5f) }), of("escopeta", "Escopeta", 620, { fall(it, 7f) + bump(it, 0.62f, 0.03f) * 0.45f + bump(it, 0.82f, 0.03f) * 0.6f }, { fall(it, 14f) + bump(it, 0.62f, 0.02f) * 0.6f + bump(it, 0.82f, 0.02f) * 0.8f }, { fall(it, 9f) }),
            of("explosion", "Explosión", 1100, { fall(it, 2.6f) * (0.75f + 0.25f * noise(it, 30)) }, { fall(it, 6f) * (0.5f + 0.5f * noise(it, 40)) }, { fall(it, 4f) * 0.8f }), of("trueno", "Trueno", 1800, { (bump(it, 0.06f, 0.05f) + 0.7f * bump(it, 0.34f, 0.12f) + 0.45f * bump(it, 0.65f, 0.18f)) * (0.7f + 0.3f * noise(it, 50)) }, { bump(it, 0.05f, 0.04f) }),
            of("latido", "Latido", 900, { bump(it, 0.1f, 0.055f) + 0.75f * bump(it, 0.36f, 0.07f) }, { 0.3f * bump(it, 0.1f, 0.03f) }), of("motor", "Motor", 1200, { 0.42f + 0.12f * sin(it * 2 * PI.toFloat() * 9) }, { 0.2f + 0.18f * abs(sin(it * PI.toFloat() * 18)) }, { 0.15f }),
            of("paso", "Paso", 110, { bump(it, 0.3f, 0.3f) * 0.55f }, { 0.15f * fall(it, 5f) }), of("campana", "Campana", 950, { 0f }, { fall(it, 3f) * (0.65f + 0.35f * abs(sin(it * PI.toFloat() * 14))) }, { 0f }),
            of("mecha", "Mecha", 1500, { it.pow(3) * 0.9f }, { 0.15f + 0.7f * it * (0.5f + 0.5f * noise(it, 46)) }, { it * it * 0.6f }), of("cristal", "Cristal roto", 420, { fall(it, 12f) * 0.4f }, { noise(it, 24) * fall(it, 2.4f) }, { noise(it + 0.3f, 24) * fall(it, 3f) * 0.6f }),
            of("alivio", "Alivio", 420, { 0f }, { bump(it, 0.15f, 0.07f) * 0.35f + bump(it, 0.45f, 0.07f) * 0.5f + bump(it, 0.78f, 0.08f) * 0.7f }), of("galope", "Galope", 800, { bump(it, 0.08f, 0.04f) + 0.8f * bump(it, 0.28f, 0.04f) + 0.65f * bump(it, 0.45f, 0.04f) }, { 0f }), of("alarma", "Alarma", 1000, { 0f }, { if ((it * 6).toInt() % 2 == 0) 0.9f else 0f }, { if ((it * 6).toInt() % 2 == 1) 0.6f else 0f }),
        )
        val all: List<Buzz> get() = Prefs.buzzes + ready
        fun of(id: String?): Buzz? = if (id.isNullOrEmpty()) null else all.firstOrNull { it.id == id }
        fun save(b: Buzz) { Prefs.buzzes = Prefs.buzzes.toMutableList().also { l -> val i = l.indexOfFirst { it.id == b.id }; if (i >= 0) l[i] = b else l.add(0, b) }.take(60) }
        fun drop(id: String) { Prefs.buzzes = Prefs.buzzes.filter { it.id != id } }
        fun newId() = "b" + java.lang.Long.toString(System.currentTimeMillis(), 36)
        /** Le quita los picos sin perder la forma. */
        fun smooth(f: FloatArray) { val o = f.clone(); for (i in f.indices) f[i] = (o[max(0, i - 1)] + o[i] * 2 + o[(i + 1).coerceAtMost(f.size - 1)]) / 4 }
    }
}

/** Desde dónde se empieza a sentir cada motor y hasta dónde debe llegar. Así "la mitad" se siente igual en todos los controles. */
class MotorCal(val low: FloatArray, val top: FloatArray) {
    /** 0 pesado, 1 ligero, 2 gatillo izquierdo, 3 gatillo derecho. */
    fun real(motor: Int, v: Float): Float = if (v <= 0.01f) 0f else low[motor] + (top[motor] - low[motor]).coerceAtLeast(0f) * v.coerceAtMost(1f).pow(1.2f)
    val line get() = (low + top).joinToString(",") { "%.3f".format(java.util.Locale.US, it) }
    companion object {
        val usual get() = MotorCal(floatArrayOf(0.12f, 0.10f, 0.08f, 0.08f), floatArrayOf(1f, 1f, 1f, 1f))
        fun parse(s: String): MotorCal? { val f = s.split(',').mapNotNull { it.toFloatOrNull()?.takeIf { v -> v.isFinite() }?.coerceIn(0f, 1f) }; return if (f.size != 8) null else MotorCal(FloatArray(4) { f[it] }, FloatArray(4) { f[it + 4] }) }
        private var of = "?"; private var made = usual
        val now: MotorCal get() { val s = Prefs.motorCal; if (s != of) { of = s; made = parse(s) ?: usual }; return made }
    }
}
