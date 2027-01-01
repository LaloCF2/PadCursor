package com.lalocf.padcursor.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Cien veces por segundo: qué tanto brincó el sonido, qué tan fuerte va, de qué lado y cómo se reparte en 16 tonos. */
class Heard(val jump: Float, val loud: Float, val side: Float, val bands: ByteArray) {
    /** Parte del sonido que es grave y parte que es aguda, de 0 a 1. */
    val low: Float; val high: Float
    init { var l = 0f; var h = 0f; var t = 1e-9f; for (i in bands.indices) { val p = 10f.pow(((bands[i].toInt() and 255) / 255f * 90f - 90f) / 10f); t += p; if (i < 4) l += p else if (i >= 10) h += p }; low = l / t; high = h / t }
}

/** Convierte 10 ms de sonido en [Heard]. No guarda nada más que lo último que oyó. */
class Spectrum(private val rate: Int = 16000) {
    companion object { const val HOP = 160; const val BANDS = 16; private const val N = 512; private const val WIN = 320 }
    private val ring = FloatArray(WIN); private val win = FloatArray(WIN) { (0.5 - 0.5 * cos(2 * PI * (it + 0.5) / WIN)).toFloat() }
    private val re = FloatArray(N); private val im = FloatArray(N); private val co = FloatArray(N / 2) { cos(2 * PI * it / N).toFloat() }; private val si = FloatArray(N / 2) { -sin(2 * PI * it / N).toFloat() }
    private val edge = IntArray(BANDS + 1) { (70.0 * (7600.0 / 70.0).pow(it / BANDS.toDouble()) * N / rate).toInt() }.also { for (i in 1..BANDS) it[i] = max(it[i], it[i - 1] + 1) }
    private val past = Array(4) { FloatArray(BANDS) { -62f } }; private var at = 0; private val flux = FloatArray(45); private var fi = 0; private val sorted = FloatArray(45)

    /** [pcm] trae 160 muestras por canal; si hay dos canales van intercaladas. */
    fun feed(pcm: ShortArray, stereo: Boolean): Heard {
        System.arraycopy(ring, HOP, ring, 0, WIN - HOP); var l = 1e-9; var r = 1e-9
        for (i in 0 until HOP) { val v = if (stereo) { val a = pcm[i * 2] / 32768f; val b = pcm[i * 2 + 1] / 32768f; l += a * a; r += b * b; (a + b) * 0.5f } else (pcm[i] / 32768f).also { l += it * it }; ring[WIN - HOP + i] = v }
        val loud = sqrt((if (stereo) (l + r) / 2 else l) / HOP).toFloat(); val side = if (stereo) ((sqrt(r) - sqrt(l)) / (sqrt(r) + sqrt(l))).toFloat() else 0f
        java.util.Arrays.fill(re, 0f); java.util.Arrays.fill(im, 0f); for (i in 0 until WIN) re[i] = ring[i] * win[i]; fft()
        val now = past[at]; val a = past[(at + 2) % 4]; val b = past[(at + 3) % 4]; val out = ByteArray(BANDS); var sum = 0f
        val db = FloatArray(BANDS)
        for (k in 0 until BANDS) { var e = 0f; for (j in edge[k] until edge[k + 1]) e += re[j] * re[j] + im[j] * im[j]; val d = 10f * log10(e / (WIN * WIN * 0.14f) + 1e-9f); db[k] = max(d, -62f); out[k] = ((d + 90f) / 90f * 255f).coerceIn(0f, 255f).toInt().toByte() }
        // Cuánto subió cada tono contra lo que había hace 10 y 20 ms, perdonando que una nota se mueva al tono de al lado.
        for (k in 0 until BANDS) { var was = -99f; for (q in max(0, k - 1)..min(BANDS - 1, k + 1)) was = max(was, max(a[q], b[q])); sum += max(0f, db[k] - was) }
        System.arraycopy(db, 0, now, 0, BANDS); at = (at + 1) % 4; val f = sum / BANDS
        System.arraycopy(flux, 0, sorted, 0, flux.size); sorted.sort(); val usual = sorted[sorted.size * 7 / 10]; flux[fi] = f; fi = (fi + 1) % flux.size
        return Heard(f / (1.1f + 2.2f * usual), loud, side, out)
    }
    private fun fft() {
        var j = 0; for (i in 1 until N) { var bit = N shr 1; while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }; j = j xor bit; if (i < j) { val t = re[i]; re[i] = re[j]; re[j] = t } }
        var len = 2; while (len <= N) { val step = N / len; val half = len / 2; var i = 0; while (i < N) { for (k in 0 until half) { val c = co[k * step]; val s = si[k * step]; val x = i + k + half; val y = i + k; val tr = re[x] * c - im[x] * s; val ti = re[x] * s + im[x] * c; re[x] = re[y] - tr; im[x] = im[y] - ti; re[y] += tr; im[y] += ti }; i += len }; len = len shl 1 }
    }
}
