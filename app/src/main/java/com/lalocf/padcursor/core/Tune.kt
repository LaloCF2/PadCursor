package com.lalocf.padcursor.core

import kotlin.math.hypot
import kotlin.math.pow

/** Cómo responde un joystick dentro de un juego. */
class Feelings(val dead: Float = 0f, val curve: Float = 1f, val outer: Float = 1f, val start: Float = 0f) {
    val plain get() = dead == 0f && curve == 1f && outer == 1f && start == 0f
    fun with(dead: Float = this.dead, curve: Float = this.curve, outer: Float = this.outer, start: Float = this.start) = Feelings(dead, curve, outer, start)
    /** De la inclinación real a la que recibe el juego; la misma cuenta que hace el puente. */
    fun out(m: Float) = if (m <= dead) 0f else start + (1f - start) * ((m - dead) / (outer - dead).coerceAtLeast(0.05f)).coerceIn(0f, 1f).pow(curve)
}
/** El control a la medida de un juego: joysticks, gatillos, ejes invertidos y vibración, como en la app de accesorios de Xbox. */
class Tune(val left: Feelings = Feelings(), val right: Feelings = Feelings(), val lt: Pull = Pull(), val rt: Pull = Pull(), val flips: Int = 0, val heavy: Float = 1f, val light: Float = 1f) {
    /** Desde dónde empieza a contar un gatillo y desde dónde ya cuenta como a fondo. */
    data class Pull(val from: Float = 0f, val full: Float = 1f) { val plain get() = from == 0f && full == 1f }
    val empty get() = left.plain && right.plain && lt.plain && rt.plain && flips == 0 && heavy == 1f && light == 1f
    fun with(left: Feelings = this.left, right: Feelings = this.right, lt: Pull = this.lt, rt: Pull = this.rt, flips: Int = this.flips, heavy: Float = this.heavy, light: Float = this.light) = Tune(left, right, lt, rt, flips, heavy, light)
    fun has(f: Int) = flips and f != 0
    fun flip(f: Int, on: Boolean) = with(flips = if (on) flips or f else flips and f.inv())
    fun packed() = floatArrayOf(left.dead, left.curve, left.outer, left.start, right.dead, right.curve, right.outer, right.start, lt.from, lt.full, rt.from, rt.full, flips.toFloat())
    val line get() = if (empty) "" else (packed() + floatArrayOf(heavy, light)).joinToString(",") { "%.3f".format(java.util.Locale.US, it) }
    companion object {
        const val LEFT_Y = 1; const val RIGHT_Y = 2; const val RIGHT_X = 4; const val STICKS = 8; const val TRIGGERS = 16
        fun parse(s: String?): Tune? {
            // Los de la 0.7.0 solo traían los joysticks.
            val p = s?.split(',')?.mapNotNull { it.toFloatOrNull() }?.takeIf { (it.size == 8 || it.size == 15) && it.all { v -> v.isFinite() } } ?: return null
            fun f(o: Int) = Feelings(p[o].coerceIn(0f, 0.5f), p[o + 1].coerceIn(0.3f, 4f), p[o + 2].coerceIn(0.5f, 1f), p[o + 3].coerceIn(0f, 0.5f))
            fun g(o: Int): Pull { val a = p[o].coerceIn(0f, 0.8f); return Pull(a, p[o + 1].coerceIn(a + 0.05f, 1f)) }
            return (if (p.size == 8) Tune(f(0), f(4)) else Tune(f(0), f(4), g(8), g(10), p[12].toInt() and 31, p[13].coerceIn(0f, 2f), p[14].coerceIn(0f, 2f))).takeIf { !it.empty }
        }
        fun of(pkg: String) = if (Prefs.tunes) parse(Prefs.tuneLine(pkg)) else null
    }
}
