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
/** Joysticks a la medida de un juego: el izquierdo y el derecho van aparte. */
class Tune(val left: Feelings = Feelings(), val right: Feelings = Feelings()) {
    val empty get() = left.plain && right.plain
    fun packed() = floatArrayOf(left.dead, left.curve, left.outer, left.start, right.dead, right.curve, right.outer, right.start)
    val line get() = if (empty) "" else packed().joinToString(",") { "%.3f".format(java.util.Locale.US, it) }
    companion object {
        fun parse(s: String?): Tune? {
            val p = s?.split(',')?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 8 && it.all { v -> v.isFinite() } } ?: return null
            fun f(o: Int) = Feelings(p[o].coerceIn(0f, 0.5f), p[o + 1].coerceIn(0.3f, 4f), p[o + 2].coerceIn(0.5f, 1f), p[o + 3].coerceIn(0f, 0.5f))
            return Tune(f(0), f(4)).takeIf { !it.empty }
        }
        fun of(pkg: String) = if (Prefs.tunes) parse(Prefs.tuneLine(pkg)) else null
    }
}
