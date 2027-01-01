package com.lalocf.padcursor.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/** Música de fondo del modo consola: una tuya, o un ambiente hecho por la propia app. Entra y sale poco a poco. */
class Ambience(private val ctx: Context) {
    private val h = Handler(Looper.getMainLooper()); private var mp: MediaPlayer? = null; private var v = 0f; private var want = 0f; private var ready = false; private var source = ""; private var then = false
    companion object {
        /** Vacío: sin música. "ambiente": la de la app. Si no, la dirección de tu canción. */
        var choice: String get() = Prefs.words("musicaConsola"); set(x) { Prefs.setWords("musicaConsola", x) }
        var level: Int get() = Prefs.words("musicaNivel").toIntOrNull() ?: 50; set(x) { Prefs.setWords("musicaNivel", x.coerceIn(10, 100).toString()) }
        fun title(c: Context): String { val s = choice; return if (s.isEmpty()) "No" else if (s == "ambiente") "Ambiente" else runCatching { c.contentResolver.query(Uri.parse(s), arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0).substringBeforeLast('.') else null } }.getOrNull() ?: "La tuya" }
    }
    fun start() { if (choice != source) stop(); source = choice; if (source.isEmpty()) return; want = level / 100f * 0.8f; if (mp == null) open() else if (ready) runCatching { mp?.start() }; fade() }
    fun pause() { want = 0f; then = false; fade() }
    fun stop() { h.removeCallbacks(tick); mp?.let { runCatching { it.release() } }; mp = null; ready = false; v = 0f; source = "" }
    private fun open() {
        val s = source; val m = MediaPlayer(); mp = m; m.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()); m.setOnPreparedListener { ready = true; it.isLooping = true; it.setVolume(0f, 0f); if (want > 0f) it.start(); fade() }; m.setOnErrorListener { _, a, b -> Report.note("Música de consola: $a $b"); stop(); true }
        Thread { runCatching { if (s == "ambiente") m.setDataSource(own().path) else m.setDataSource(ctx, Uri.parse(s)); h.post { if (mp === m) m.prepareAsync() } }.onFailure { e -> Report.note("Música de consola: $e"); h.post { if (mp === m) stop() } } }.start()
    }
    private val tick = object : Runnable { override fun run() { val m = mp ?: return; if (!ready) return; v += (want - v).coerceIn(-0.05f, 0.025f); runCatching { m.setVolume(v, v) }; if (v == want) { if (want == 0f) runCatching { m.pause() } } else h.postDelayed(this, 40) } }
    private fun fade() { h.removeCallbacks(tick); h.post(tick) }
    /** Cuatro acordes largos que se funden uno con otro, sin principio ni final que se note. */
    private fun own(): File {
        val f = File(ctx.cacheDir, "ambiente1.wav"); if (f.exists() && f.length() > 100_000) return f; val rate = 22050; val each = 7; val chords = listOf(doubleArrayOf(110.0, 220.0, 261.63, 329.63, 493.88), doubleArrayOf(87.31, 174.61, 261.63, 329.63, 440.0), doubleArrayOf(130.81, 196.0, 261.63, 329.63, 392.0), doubleArrayOf(98.0, 196.0, 246.94, 293.66, 440.0)); val n = rate * each * chords.size; val o = FloatArray(n); val r = java.util.Random(4)
        chords.forEachIndexed { ci, ch -> ch.forEachIndexed { vi, f0 -> val ph = r.nextDouble() * 6.28; val amp = if (vi == 0) 0.17 else 0.085; val len = rate * (each + 5)
            for (i in 0 until len) { val t = i / rate.toDouble(); val x = i / len.toDouble(); val env = sin(PI * x).let { it * it }; val q = 2 * PI * f0 * t + ph; val wob = 0.75 + 0.25 * sin(2 * PI * (0.11 + 0.03 * vi) * t + vi); o[((ci * each * rate) + i) % n] += ((sin(q) + 0.35 * sin(q * 1.003) + 0.16 * sin(2 * q) * wob) * amp * env * wob).toFloat() } } }
        // Campanitas lejanas.
        val bells = doubleArrayOf(659.26, 783.99, 880.0, 987.77, 1174.66); for (k in 0 until 11) { val s = (k * n / 11 + r.nextInt(rate)) % n; val f0 = bells[r.nextInt(5)]; for (i in 0 until rate * 4) { val t = i / rate.toDouble(); o[(s + i) % n] += (sin(2 * PI * f0 * t) * Math.exp(-1.5 * t) * minOf(1.0, t / 0.02) * 0.038).toFloat() } }
        val b = ByteBuffer.allocate(44 + n * 2).order(ByteOrder.LITTLE_ENDIAN); b.put("RIFF".toByteArray()).putInt(36 + n * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(n * 2); for (x in o) b.putShort((x.coerceIn(-1f, 1f) * 32000).toInt().toShort()); val tmp = File(ctx.cacheDir, "ambiente.tmp"); tmp.writeBytes(b.array()); tmp.renameTo(f); return f
    }
}
