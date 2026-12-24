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

/**
 * Convierte un color de pantalla en la mezcla de los tres LED del control. No basta con copiar los números: el LED verde y el
 * azul rinden mucho más que el rojo, y una pizca de más en cualquiera cambia el color. Por eso se parte de mezclas hechas
 * para cada tono, que además se pueden igualar a ojo en cada control.
 */
object Led {
    private val ring = LedKey.values().filter { it != LedKey.WHITE }.sortedBy { it.hue }
    private fun anchor(k: LedKey, pad: String) = Prefs.ledMix(pad, k) ?: k.mix

    /** Mezcla de 0 a 1, con el LED más fuerte al máximo. */
    fun mix(color: Int, pad: String, out: FloatArray) {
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
