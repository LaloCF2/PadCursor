package com.lalocf.padcursor.overlay

import android.graphics.Color
import android.os.SystemClock
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Waves
import kotlin.math.abs
import kotlin.math.hypot

/** Ondas de color que salen de cada botón presionado. Entre más rápido se toca, más lejos llegan. */
class Ripples {
    private class Drop(val x: Float, val y: Float, val at: Long, val color: Int, val far: Float)
    private val drops = ArrayDeque<Drop>(); private var hue = 0f; private var last = 0L; private var heat = 0f
    /** reach = hasta dónde llega, en las mismas unidades que x, y. */
    fun add(x: Float, y: Float, reach: Float) {
        if (Prefs.waves == Waves.OFF) return
        val t = SystemClock.uptimeMillis(); heat = if (t - last < 420) (heat + 0.22f).coerceAtMost(1f) else 0f; last = t
        hue = (hue + 37f) % 360f; if (drops.size > 6) drops.removeFirst()
        drops.addLast(Drop(x, y, t, if (Prefs.waves == Waves.RAINBOW) Color.HSVToColor(floatArrayOf(hue, 0.72f, 1f)) else Prefs.color, reach * (0.55f + 0.45f * heat)))
    }
    fun clear() = drops.clear()
    /** Quita las que ya terminaron; regresa true si queda alguna. */
    fun alive(): Boolean { val t = SystemClock.uptimeMillis(); while (drops.isNotEmpty() && t - drops.first().at > LIFE) drops.removeFirst(); return drops.isNotEmpty() }
    var tint = 0; private set
    /** Cuánto color le toca a un punto en este momento, de 0 a 1; el color queda en tint. */
    fun at(x: Float, y: Float): Float {
        val t = SystemClock.uptimeMillis(); var best = 0f
        for (d in drops) { val f = (t - d.at) / LIFE.toFloat(); if (f >= 1f) continue; val front = d.far * (1f - (1f - f) * (1f - f)); val wide = d.far * 0.2f; val v = (1f - abs(hypot(x - d.x, y - d.y) - front) / wide).coerceIn(0f, 1f) * (1f - f); if (v > best) { best = v; tint = d.color } }
        return best
    }
    /** Para dibujarlas como aros: centro, radio, fuerza y color. */
    inline fun each(f: (Float, Float, Float, Float, Int) -> Unit) { for (i in 0 until size) { val a = age(i); if (a < 1f) f(px(i), py(i), rad(i, a), 1f - a, color(i)) } }
    val size get() = drops.size
    fun age(i: Int) = (SystemClock.uptimeMillis() - drops[i].at) / LIFE.toFloat()
    fun px(i: Int) = drops[i].x
    fun py(i: Int) = drops[i].y
    fun rad(i: Int, a: Float) = drops[i].far * (1f - (1f - a) * (1f - a))
    fun color(i: Int) = drops[i].color
    companion object { const val LIFE = 620L }
}
