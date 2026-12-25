package com.lalocf.padcursor.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Una forma que se dibuja con el joystick y lo que hace. */
class Stroke(val id: String, val title: String, val points: List<FloatArray>, val own: Boolean = false) {
    val shape = Strokes.normal(points)
}

/** Reconoce formas de un solo trazo comparando su recorrido, sin importar el tamaño ni la velocidad. */
object Strokes {
    private const val N = 40
    private fun p(vararg v: Float) = v.toList().chunked(2).map { floatArrayOf(it[0], it[1]) }
    private fun arc(from: Float, to: Float) = (0..24).map { val a = (from + (to - from) * it / 24f) * PI.toFloat() / 180f; floatArrayOf(0.5f + 0.5f * cos(a), 0.5f + 0.5f * sin(a)) }

    val fixed = listOf(
        Stroke("RIGHT", "Derecha", p(0f, .5f, 1f, .5f)), Stroke("LEFT", "Izquierda", p(1f, .5f, 0f, .5f)), Stroke("UP", "Arriba", p(.5f, 1f, .5f, 0f)), Stroke("DOWN", "Abajo", p(.5f, 0f, .5f, 1f)),
        Stroke("CIRCLE", "Círculo", arc(-90f, 270f)), Stroke("L", "L", p(0f, 0f, 0f, 1f, .7f, 1f)), Stroke("V", "V", p(0f, 0f, .5f, 1f, 1f, 0f)), Stroke("ROOF", "Techo", p(0f, 1f, .5f, 0f, 1f, 1f)),
        Stroke("Z", "Z", p(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)), Stroke("C", "C", arc(-45f, -315f)), Stroke("SEVEN", "7", p(0f, 0f, 1f, 0f, .4f, 1f)), Stroke("N", "N", p(0f, 1f, 0f, 0f, 1f, 1f, 1f, 0f)),
    )
    val all: List<Stroke> get() = fixed + Prefs.ownStrokes.mapNotNull(::parse)
    private val defaults = mapOf("RIGHT" to PadAction.LAST_APP, "LEFT" to PadAction.BACK, "UP" to PadAction.HOME, "DOWN" to PadAction.NOTIFICATIONS, "CIRCLE" to PadAction.SCREENSHOT, "V" to PadAction.PASTE, "ROOF" to PadAction.ALL_APPS, "Z" to PadAction.MUTE, "C" to PadAction.COPY, "SEVEN" to PadAction.QUICK_SETTINGS, "N" to PadAction.WHEEL)
    fun bind(id: String): Bind = Prefs.strokeBind(id) ?: if (id == "L") Bind.app("com.google.android.youtube") else Bind.of(defaults[id] ?: PadAction.NONE)

    fun line(s: Stroke) = "${s.id}|${Profiles.clean(s.title)}|" + resample(s.points).joinToString(";") { "%.3f,%.3f".format(java.util.Locale.US, it[0], it[1]) }
    private fun parse(l: String): Stroke? {
        val a = l.split('|'); if (a.size != 3) return null
        val pts = a[2].split(';').mapNotNull { q -> q.split(',').mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 2 }?.toFloatArray() }
        return if (pts.size < 2) null else Stroke(a[0], a[1], pts, true)
    }
    fun add(title: String, pts: List<FloatArray>): Stroke {
        val n = (Prefs.ownStrokes.mapNotNull { it.substringBefore('|').removePrefix("own").toIntOrNull() }.maxOrNull() ?: 0) + 1
        val b = box(pts); val k = maxOf(b[2] - b[0], b[3] - b[1], 1e-4f)
        return Stroke("own$n", title.ifBlank { "Forma $n" }, pts.map { floatArrayOf((it[0] - b[0]) / k, (it[1] - b[1]) / k) }, true).also { Prefs.ownStrokes = Prefs.ownStrokes + line(it) }
    }
    fun delete(id: String) { Prefs.ownStrokes = Prefs.ownStrokes.filter { it.substringBefore('|') != id }; Prefs.setStrokeBind(id, null) }

    /** La forma más parecida, o null si ninguna se parece lo suficiente. */
    fun match(pts: List<FloatArray>, among: List<Stroke> = all): Stroke? {
        if (pts.size < 2) return null
        val me = normal(pts); var best: Stroke? = null; var score = Float.MAX_VALUE
        for (s in among) {
            var d = diff(me, s.shape)
            // El círculo se puede empezar donde sea y hacia cualquier lado.
            if (s.id == "CIRCLE" && closed(pts)) { val loop = round(me); for (k in 0 until N step 2) { d = minOf(d, diff(me, turned(s.shape, k, false)), diff(me, turned(s.shape, k, true))) }; d *= loop }
            if (d < score) { score = d; best = s }
        }
        return best.takeIf { score < 0.62f }
    }
    private fun closed(p: List<FloatArray>): Boolean { val b = box(p); return hypot(p.first()[0] - p.last()[0], p.first()[1] - p.last()[1]) < 0.45f * maxOf(b[2] - b[0], b[3] - b[1]) }
    /** 1 si la distancia al centro es pareja; más si no parece un círculo. */
    private fun round(s: Array<FloatArray>): Float { val r = s.map { hypot(it[0], it[1]) }; val m = r.average().toFloat().coerceAtLeast(1e-4f); return 1f + r.map { abs(it - m) }.average().toFloat() / m * 1.5f }
    private fun turned(s: Array<FloatArray>, k: Int, back: Boolean): Array<FloatArray> { val o = Array(N) { i -> val p = s[(i + k) % N]; floatArrayOf(if (back) -p[0] else p[0], p[1], 0f, 0f) }; return aimed(o) }

    /** Compara dónde pasa y hacia dónde va en cada punto. */
    private fun diff(a: Array<FloatArray>, b: Array<FloatArray>): Float {
        var d = 0f
        for (i in 0 until N) { d += hypot(a[i][0] - b[i][0], a[i][1] - b[i][1]); if (i < N - 1) d += 0.35f * (1f - (a[i][2] * b[i][2] + a[i][3] * b[i][3])) }
        return d / N
    }
    private fun box(p: List<FloatArray>): FloatArray = floatArrayOf(p.minOf { it[0] }, p.minOf { it[1] }, p.maxOf { it[0] }, p.maxOf { it[1] })
    private fun resample(src: List<FloatArray>): List<FloatArray> {
        var total = 0f; for (i in 1 until src.size) total += hypot(src[i][0] - src[i - 1][0], src[i][1] - src[i - 1][1])
        if (total <= 0f) return List(N) { src[0].copyOf(2) }
        val step = total / (N - 1); val out = arrayListOf(floatArrayOf(src[0][0], src[0][1])); var left = step; var px = src[0][0]; var py = src[0][1]; var i = 1
        while (i < src.size && out.size < N) {
            val q = src[i]; val d = hypot(q[0] - px, q[1] - py)
            if (d >= left && d > 0f) { val f = left / d; px += (q[0] - px) * f; py += (q[1] - py) * f; out.add(floatArrayOf(px, py)); left = step } else { left -= d; px = q[0]; py = q[1]; i++ }
        }
        while (out.size < N) out.add(floatArrayOf(src.last()[0], src.last()[1]))
        return out
    }
    /** Mismo número de puntos, centrada y con su lado mayor igual a 2; guarda también la dirección. */
    fun normal(p: List<FloatArray>): Array<FloatArray> {
        val r = resample(p); val b = box(r); val k = 2f / maxOf(b[2] - b[0], b[3] - b[1], 1e-4f); val cx = (b[0] + b[2]) / 2; val cy = (b[1] + b[3]) / 2
        return aimed(Array(N) { floatArrayOf((r[it][0] - cx) * k, (r[it][1] - cy) * k, 0f, 0f) })
    }
    private fun aimed(s: Array<FloatArray>): Array<FloatArray> { for (i in 0 until N - 1) { val a = atan2(s[i + 1][1] - s[i][1], s[i + 1][0] - s[i][0]); s[i][2] = cos(a); s[i][3] = sin(a) }; return s }
}
