package com.lalocf.padcursor.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** El color con que un juego pinta la vida. Con él se cuenta cuánta queda, sin importar si son corazones, una barra o un círculo. */
class Tint(val color: Int) {
    private val h: Float; private val s: Float; private val v: Float
    init { val x = hsv(color); h = x[0]; s = x[1]; v = x[2] }
    private val gray get() = s < 0.25f
    fun like(px: Int): Boolean {
        val r = px shr 16 and 255; val g = px shr 8 and 255; val b = px and 255; val mx = max(r, max(g, b)); val mn = min(r, min(g, b)); val vv = mx / 255f; val ss = if (mx == 0) 0f else (mx - mn) / mx.toFloat()
        if (gray) return ss < 0.28f && abs(vv - v) < 0.17f
        if (ss < s * 0.5f || vv < v * 0.5f) return false; val d = abs(hue(r, g, b, mx, mn) - h); return min(d, 360f - d) < 20f
    }
    companion object {
        private fun hue(r: Int, g: Int, b: Int, mx: Int, mn: Int): Float { val c = (mx - mn).toFloat(); if (c == 0f) return 0f; val q = when (mx) { r -> (g - b) / c; g -> (b - r) / c + 2f; else -> (r - g) / c + 4f } * 60f; return if (q < 0) q + 360f else q }
        fun hsv(px: Int): FloatArray { val r = px shr 16 and 255; val g = px shr 8 and 255; val b = px and 255; val mx = max(r, max(g, b)); val mn = min(r, min(g, b)); return floatArrayOf(hue(r, g, b, mx, mn), if (mx == 0) 0f else (mx - mn) / mx.toFloat(), mx / 255f) }
        /** Los colores que podrían ser la vida en ese pedazo, del más al menos probable. */
        fun guess(px: IntArray): List<Int> {
            val n = IntArray(24); val sum = Array(24) { FloatArray(3) }; var gn = 0; val gs = FloatArray(3)
            for (c in px) { val x = hsv(c); val t = floatArrayOf((c shr 16 and 255).toFloat(), (c shr 8 and 255).toFloat(), (c and 255).toFloat()); if (x[1] > 0.38f && x[2] > 0.28f) { val i = (x[0] / 15f).toInt().coerceIn(0, 23); n[i]++; for (k in 0..2) sum[i][k] += t[k] } else if (x[1] < 0.2f && x[2] > 0.72f) { gn++; for (k in 0..2) gs[k] += t[k] } }
            fun c(s: FloatArray, m: Int) = (0xFF shl 24) or ((s[0] / m).toInt() shl 16) or ((s[1] / m).toInt() shl 8) or (s[2] / m).toInt()
            val l = ArrayList<Pair<Int, Float>>()
            // Los tonos vecinos son el mismo color con sombra: cuentan juntos. El rojo y el verde son lo más común para la vida.
            val done = BooleanArray(24); while (true) { val i = n.indices.filter { !done[it] && n[it] > px.size * 0.02f }.maxByOrNull { n[it] } ?: break; val a = (i + 23) % 24; val b = (i + 1) % 24; val m = n[i] + (if (done[a]) 0 else n[a]) + (if (done[b]) 0 else n[b]); l.add(c(sum[i], n[i]) to m * (if (i <= 1 || i == 23 || i in 6..9) 1.5f else 1f)); done[i] = true; done[a] = true; done[b] = true }
            if (gn > px.size * 0.05f) l.add(c(gs, gn) to gn * 0.5f); return l.sortedByDescending { it.second }.map { it.first }.take(4)
        }
        fun share(px: IntArray, t: Tint): Float = if (px.isEmpty()) 0f else px.count { t.like(it) } / px.size.toFloat()
    }
}

/** Dónde está la vida en un juego, de qué color es y cuánto se ve cuando está llena. Las posiciones van en fracciones de la pantalla. */
class LifeBar(val l: Float, val t: Float, val r: Float, val b: Float, val color: Int, val full: Float, val wide: Boolean) {
    val line get() = "%.4f,%.4f,%.4f,%.4f,$color,%.4f,${if (wide) 1 else 0}".format(java.util.Locale.US, l, t, r, b, full)
    companion object { fun parse(s: String): LifeBar? { val p = s.split(','); if (p.size != 7) return null; val f = p.subList(0, 4).map { it.toFloatOrNull()?.takeIf { v -> v in 0f..1f } ?: return null }; if (f[2] - f[0] < 0.004f || f[3] - f[1] < 0.002f) return null; return LifeBar(f[0], f[1], f[2], f[3], p[4].toIntOrNull() ?: return null, p[5].toFloatOrNull()?.takeIf { it > 0.005f } ?: return null, p[6] == "1") } }
}

/** Lo que se siente con la imagen de un juego. */
class Sight(val bars: List<LifeBar> = emptyList(), val hit: Boolean = true, val beat: Boolean = true, val low: Float = 0.25f, val heal: Boolean = true, val red: Boolean = false, val flash: Boolean = false, val power: Float = 0.85f, val lamp: Boolean = false) {
    val idle get() = bars.isEmpty() && !red && !flash
    fun with(bars: List<LifeBar> = this.bars, hit: Boolean = this.hit, beat: Boolean = this.beat, low: Float = this.low, heal: Boolean = this.heal, red: Boolean = this.red, flash: Boolean = this.flash, power: Float = this.power, lamp: Boolean = this.lamp) = Sight(bars, hit, beat, low, heal, red, flash, power, lamp)
    val line get() = "${b(hit)}|${b(beat)}|%.2f|${b(heal)}|${b(red)}|${b(flash)}|%.2f|${b(lamp)}|".format(java.util.Locale.US, low, power) + bars.joinToString(";") { it.line }
    private fun b(v: Boolean) = if (v) 1 else 0
    companion object { fun parse(s: String?): Sight? { val p = s?.split('|') ?: return null; if (p.size != 9) return null; return Sight(p[8].split(';').mapNotNull { LifeBar.parse(it) }.take(2), p[0] == "1", p[1] == "1", p[2].toFloatOrNull()?.coerceIn(0.05f, 0.6f) ?: 0.25f, p[3] == "1", p[4] == "1", p[5] == "1", p[6].toFloatOrNull()?.coerceIn(0f, 1f) ?: 0.85f, p[7] == "1") } }
}

/** Sigue una barra cuadro por cuadro y avisa solo cuando de verdad cambió. */
class LifeWatch(private val bar: LifeBar) {
    enum class What { HIT, HEAL, DEAD }
    class News(val what: What, val size: Float)
    private val last = FloatArray(3) { -1f }; private var i = 0
    /** Cuánta vida queda, de 0 a 1; -1 si no se ve (un menú, una escena). */
    var now = -1f; private set
    private var steady = -1f; private var lostAt = 0L; private var moving = 0L
    /** [share] es qué parte del pedazo tiene el color de la vida. */
    fun feed(share: Float, t: Long): News? {
        last[i] = share; i = (i + 1) % 3; if (last.any { it < 0f }) return null; val m = last.sortedArray()[1]; val v = (m / bar.full).coerceIn(0f, 1.25f)
        if (v > 1.2f) { lostAt = t; now = -1f; return null }; val x = v.coerceAtMost(1f)
        // De mucho a nada de golpe casi siempre es que se tapó; si regresa luego, no pasó nada.
        if (x < 0.02f && steady > 0.55f) { if (lostAt == 0L) lostAt = t; if (t - lostAt < 700 || now < 0f) { if (t - lostAt >= 700) now = -1f; return null } }
        if (now < 0f || steady < 0f) { if (x >= 0.02f || lostAt == 0L) { now = x; steady = x; lostAt = 0L }; return null }; if (x >= 0.02f) lostAt = 0L
        val d = x - steady; now = x; if (abs(d) < 0.022f) { if (t - moving > 400) steady += d * 0.2f; return null }
        // Muchas barras bajan con animación: lo que siga bajando en el siguiente momento es el mismo golpe.
        val same = t - moving < 260; moving = t; steady = x; if (x < 0.02f) return News(What.DEAD, -d); if (same && abs(d) < 0.12f) return null; return News(if (d < 0) What.HIT else What.HEAL, abs(d))
    }
}
