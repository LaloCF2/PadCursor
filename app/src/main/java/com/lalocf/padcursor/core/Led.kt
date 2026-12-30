package com.lalocf.padcursor.core

import android.graphics.Color
import kotlin.math.pow

/** Colores de referencia para la luz del control. [mix] es lo que se le manda a cada LED: rojo, verde y azul de 0 a 1. */
enum class LedKey(val title: String, val color: Int, val mix: FloatArray) {
    RED("Rojo", 0xFFFF0000.toInt(), floatArrayOf(1f, 0f, 0f)),
    ORANGE("Naranja", 0xFFFF7A00.toInt(), floatArrayOf(1f, 0.20f, 0f)),
    YELLOW("Amarillo", 0xFFFFD500.toInt(), floatArrayOf(1f, 0.58f, 0f)),
    GREEN("Verde", 0xFF00E03C.toInt(), floatArrayOf(0f, 1f, 0.02f)),
    CYAN("Turquesa", 0xFF00E5E5.toInt(), floatArrayOf(0f, 0.85f, 0.62f)),
    SKY("Celeste", 0xFF1E90FF.toInt(), floatArrayOf(0f, 0.34f, 1f)),
    BLUE("Azul", 0xFF1818FF.toInt(), floatArrayOf(0f, 0f, 1f)),
    PURPLE("Morado", 0xFF8A2BFF.toInt(), floatArrayOf(0.34f, 0f, 1f)),
    PINK("Rosa", 0xFFFF3FA0.toInt(), floatArrayOf(1f, 0.05f, 0.34f)),
    WHITE("Blanco", 0xFFFFFFFF.toInt(), floatArrayOf(1f, 0.80f, 0.70f));
    val hue: Float = FloatArray(3).also { Color.colorToHSV(color, it) }[0]
}

/** Lo que de verdad se ve al prender un solo LED. Hay controles que no traen los tres, o que los traen cambiados. */
enum class Seen(val title: String, val color: Int, val light: FloatArray) {
    RED("Rojo", 0xFFF0483E.toInt(), floatArrayOf(1f, 0f, 0f)), GREEN("Verde", 0xFF2FC25B.toInt(), floatArrayOf(0f, 1f, 0f)), BLUE("Azul", 0xFF2F6BFF.toInt(), floatArrayOf(0f, 0f, 1f)),
    YELLOW("Amarillo o naranja", 0xFFFFB020.toInt(), floatArrayOf(0.6f, 0.45f, 0f)), CYAN("Celeste", 0xFF33C9E8.toInt(), floatArrayOf(0f, 0.5f, 0.5f)), PINK("Rosa o morado", 0xFFD25BE8.toInt(), floatArrayOf(0.5f, 0f, 0.5f)),
    WHITE("Blanco", 0xFFFFFFFF.toInt(), floatArrayOf(0.4f, 0.35f, 0.3f)), NONE("No prende", 0xFF5A6078.toInt(), floatArrayOf(0f, 0f, 0f))
}

/**
 * Convierte un color de pantalla en la mezcla de los tres LED del control. No basta con copiar los números: el LED verde y el
 * azul rinden mucho más que el rojo, y una pizca de más en cualquiera cambia el color. Por eso se parte de mezclas hechas
 * para cada tono, que además se pueden igualar a ojo en cada control.
 */
object Led {
    private val ring = LedKey.values().filter { it != LedKey.WHITE }.sortedBy { it.hue }
    private fun anchor(k: LedKey, pad: String) = Prefs.ledMix(pad, k) ?: k.mix

    /** Qué enciende cada LED de este control; null si son los normales o no se ha probado. */
    fun seen(pad: String): List<Seen>? = Prefs.ledSeen(pad)?.split(',')?.mapNotNull { n -> Seen.values().firstOrNull { it.name == n } }?.takeIf { it.size == 3 && it != listOf(Seen.RED, Seen.GREEN, Seen.BLUE) }
    private val solved = HashMap<String, FloatArray>(); private const val STEPS = 16
    /** Con los LED que sí tiene, la mezcla que más se acerca al color pedido. El cuarto número es qué tan lejos quedó. */
    private fun solve(t: FloatArray, l: List<Seen>): FloatArray {
        val top = t.max().coerceAtLeast(0.001f); val best = floatArrayOf(0f, 0f, 0f, 9f); val o = FloatArray(3); val n = IntArray(3) { if (l[it] == Seen.NONE) 0 else STEPS }
        for (a in 0..n[0]) for (b in 0..n[1]) for (c in 0..n[2]) {
            if (a + b + c == 0) continue
            for (i in 0..2) o[i] = (a * l[0].light[i] + b * l[1].light[i] + c * l[2].light[i]) / STEPS
            val m = o.max(); if (m < 0.1f) continue
            var e = (a + b + c) * 0.0002f + (if (l[0] != Seen.RED) a * 0.002f else 0f) + (if (l[1] != Seen.GREEN) b * 0.002f else 0f) + (if (l[2] != Seen.BLUE) c * 0.002f else 0f)
            // Que un azul imposible no acabe en rojo: de los dos que quedan, se le parece más el verde.
            for (i in 0..2) { val d = o[i] / m - t[i] / top; e += d * d * if (i == 0 && t[0] / top < 0.2f) 1.3f else 1f }
            if (e < best[3] - 0.0001f) { val k = maxOf(a, b, c).toFloat(); best[0] = a / k; best[1] = b / k; best[2] = c / k; best[3] = e }
        }
        return best
    }
    fun mix(color: Int, pad: String, out: FloatArray) {
        val l = seen(pad); if (l == null) { blend(color, pad, out); return }
        val r = solved.getOrPut("$color $l") { val t = FloatArray(3); blend(color, "", t); solve(t, l) }; for (i in 0..2) out[i] = r[i]
    }
    /** false si a este control le falta el LED para ese color y solo puede acercarse. */
    fun can(color: Int, pad: String): Boolean { val l = seen(pad) ?: return true; val t = FloatArray(3); mix(color, pad, t); return solved["$color $l"]!![3] < 0.2f }

    /** Mezcla de 0 a 1, con el LED más fuerte al máximo. */
    private fun blend(color: Int, pad: String, out: FloatArray) {
        val hi = maxOf(Color.red(color), Color.green(color), Color.blue(color)); val lo = minOf(Color.red(color), Color.green(color), Color.blue(color))
        if (hi == 0) { out.fill(0f); return }
        val hsv = FloatArray(3); Color.colorToHSV(color, hsv); val hue = hsv[0]
        val i = ring.indexOfLast { it.hue <= hue }.let { if (it < 0) ring.size - 1 else it }; val a = ring[i]; val b = ring[(i + 1) % ring.size]
        val span = ((b.hue - a.hue + 360f) % 360f).coerceAtLeast(0.01f); val t = (((hue - a.hue + 360f) % 360f) / span).coerceIn(0f, 1f)
        val ma = anchor(a, pad); val mb = anchor(b, pad); val white = anchor(LedKey.WHITE, pad)
        val w = (lo / hi.toFloat()).pow(2.2f)   // Cuánto blanco lleva el color, visto en luz y no en pantalla.
        for (c in 0..2) out[c] = (ma[c] + (mb[c] - ma[c]) * t) * (1f - w) + white[c] * w
        val top = out.max(); if (top > 0f && Prefs.ledMix(pad, LedKey.WHITE) == null) for (c in 0..2) out[c] /= top
    }
}
