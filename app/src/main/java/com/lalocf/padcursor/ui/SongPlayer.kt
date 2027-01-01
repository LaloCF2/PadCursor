package com.lalocf.padcursor.ui

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import com.lalocf.padcursor.core.Report
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sin

/** Va sacando el sonido de un archivo de música en estéreo de 16 bits, al ritmo que se le pide. */
private class Voice(f: File) {
    private val x = MediaExtractor().apply { setDataSource(f.path) }; private val codec: MediaCodec; var rate = 44100; private set; var channels = 2; private set; val length: Long
    private var floats = false; private var fed = false; var over = false; private set; private val info = MediaCodec.BufferInfo(); private var left = ShortArray(0); private var at = 0; private var end = 0
    init {
        val i = (0 until x.trackCount).firstOrNull { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: error("sin sonido"); x.selectTrack(i); val m = x.getTrackFormat(i); rate = m.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = m.getInteger(MediaFormat.KEY_CHANNEL_COUNT); length = if (m.containsKey(MediaFormat.KEY_DURATION)) m.getLong(MediaFormat.KEY_DURATION) / 1000 else 0L
        codec = MediaCodec.createDecoderByType(m.getString(MediaFormat.KEY_MIME)!!); codec.configure(m, null, null, 0); codec.start()
    }
    /** Llena más datos; regresa false cuando se acabó. */
    private fun more(): Boolean {
        while (!over) {
            if (!fed) { val i = codec.dequeueInputBuffer(4000); if (i >= 0) { val n = x.readSampleData(codec.getInputBuffer(i)!!, 0); if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { codec.queueInputBuffer(i, 0, n, x.sampleTime, 0); x.advance() } } }
            val o = codec.dequeueOutputBuffer(info, 4000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { val m = codec.outputFormat; rate = m.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = m.getInteger(MediaFormat.KEY_CHANNEL_COUNT); floats = m.containsKey(MediaFormat.KEY_PCM_ENCODING) && m.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT }
            else if (o >= 0) {
                val b = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN); b.position(info.offset); b.limit(info.offset + info.size); val n = info.size / if (floats) 4 else 2; if (left.size < n) left = ShortArray(n)
                if (floats) { val q = b.asFloatBuffer(); for (k in 0 until n) left[k] = (q.get(k) * 32767f).toInt().coerceIn(-32768, 32767).toShort() } else b.asShortBuffer().get(left, 0, n)
                codec.releaseOutputBuffer(o, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) over = true; at = 0; end = n; if (n > 0) return true
            }
        }
        return false
    }
    private var pos = 0.0; private var a0 = 0; private var a1 = 0; private var b0 = 0; private var b1 = 0; private var primed = false; private var done = false
    private fun next(): Boolean { if (at >= end && !more()) return false; a0 = b0; a1 = b1; b0 = left[at].toInt(); b1 = if (channels > 1 && at + 1 < end) left[at + 1].toInt() else b0; at += channels.coerceAtLeast(1); return true }
    /** Suma [n] cuadros a [mix], pasados a la frecuencia [to]. Regresa false si ya no queda nada. */
    fun add(mix: IntArray, n: Int, to: Int): Boolean {
        if (done) return false; if (!primed) { primed = true; if (!next() || !next()) { done = true; return false } }; val k = rate.toDouble() / to
        for (i in 0 until n) { while (pos >= 1.0) { pos -= 1.0; if (!next()) { done = true; return i > 0 } }; val f = pos; mix[i * 2] += (a0 + (b0 - a0) * f).toInt(); mix[i * 2 + 1] += (a1 + (b1 - a1) * f).toInt(); pos += k }
        return true
    }
    fun close() { runCatching { codec.stop() }; runCatching { codec.release() }; x.release() }
}

/**
 * Toca una canción con sus voces ya mezcladas, así nunca se separan, y dice en qué milisegundo va lo que de verdad está saliendo
 * por la bocina o los audífonos. Antes de empezar pone silencio, para que las primeras notas alcancen a verse.
 */
class SongPlayer(private val files: List<File>, private val speed: Float, private val lead: Int) {
    @Volatile private var open = true; @Volatile private var track: AudioTrack? = null; @Volatile var error: String? = null; private set; @Volatile var length = 0L; private set
    @Volatile var finished = false; private set; @Volatile private var paused = false; private val lock = Object(); private var rate = 48000
    private val thread = Thread({ run() }, "cancion").apply { priority = Thread.MAX_PRIORITY; start() }
    private fun run() {
        var voices = emptyList<Voice>()
        try {
            voices = files.mapNotNull { f -> runCatching { Voice(f) }.onFailure { Report.note("Canción, ${f.name}: $it") }.getOrNull() }; if (voices.isEmpty()) error("no se pudo abrir la música"); length = voices.maxOf { it.length }; rate = voices[0].rate
            val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(rate / 5 * 4)
            val t = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()).setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()).setBufferSizeInBytes(min * 2).setTransferMode(AudioTrack.MODE_STREAM).build()
            if (speed != 1f) runCatching { t.playbackParams = t.playbackParams.setSpeed(speed).setPitch(1f) }.onFailure { t.playbackRate = (rate * speed).toInt() }
            track = t; if (!paused) t.play(); val n = 1024; val mix = IntArray(n * 2); val out = ShortArray(n * 2); var quiet = (lead * speed * rate / 1000).toInt(); leadFrames = quiet
            while (open) {
                java.util.Arrays.fill(mix, 0); if (quiet >= n) quiet -= n else { val from = quiet; quiet = 0; var any = from > 0; if (from == 0) for (v in voices) any = v.add(mix, n, rate) or any else leadFrames += n - from; if (!any) break }
                for (i in out.indices) out[i] = mix[i].coerceIn(-32768, 32767).toShort(); var o = 0; while (open && o < out.size) { synchronized(lock) { while (paused && open) lock.wait(200) }; val w = t.write(out, o, out.size - o, AudioTrack.WRITE_BLOCKING); if (w < 0) error("salida $w"); if (w == 0) Thread.sleep(4); o += w }
            }
            // Deja salir lo que ya estaba mandado.
            if (open) { t.stop(); Thread.sleep(400) }
        } catch (e: Exception) { if (open) { error = e.message ?: "$e"; Report.note("Canción: $e") } } finally { finished = true; voices.forEach { it.close() }; val t = track; track = null; runCatching { t?.pause(); t?.flush() }; t?.release() }
    }
    @Volatile private var leadFrames = 0
    private val ts = AudioTimestamp()
    /** Milisegundos de la canción que se están oyendo, o null si el equipo todavía no lo sabe. */
    private fun heard(): Double? { val t = track ?: return null; return try { if (paused || !t.getTimestamp(ts) || ts.framePosition <= 0) null else { val f = ts.framePosition + (System.nanoTime() - ts.nanoTime) * 1e-9 * rate * speed; (f - leadFrames) * 1000.0 / rate } } catch (e: Exception) { null } }

    // El reloj de la pantalla avanza parejo y se va corrigiendo con el del sonido.
    private var base = Double.NaN; private var from = 0L; private var synced = false
    fun time(now: Long): Double {
        if (base.isNaN()) { base = -lead * speed.toDouble(); from = now }
        var t = base + (now - from) * speed; if (paused) return base
        heard()?.let { h -> val e = h - t; if (!synced || abs(e) > 90) { if (synced) Report.note("Canción: salto de ${e.toInt()} ms"); t = h; synced = true } else t += e * 0.06; base = t; from = now } ?: run { if (track == null && !finished) { base = minOf(t, -lead * speed * 0.9); from = now; t = base } }
        return t
    }
    fun pause(now: Long) { if (paused) return; val t = time(now); base = t; from = now; paused = true; runCatching { track?.pause() } }
    fun resume(now: Long) { if (!paused) return; from = now; synced = false; paused = false; synchronized(lock) { lock.notifyAll() }; runCatching { track?.play() } }
    fun close() { open = false; synchronized(lock) { lock.notifyAll() }; runCatching { track?.pause(); track?.flush() } }
}

/** Sonidos cortos hechos aquí mismo: no traen archivos ni piden permisos. */
class Fx(ctx: android.content.Context) {
    enum class S { HIT, FINE, MISS, SHOT, BOOM, CENTER, OUCH, TICK, GO, WIN, SLIDE, OPEN, BACK, ARRIVE }
    private val pool = android.media.SoundPool.Builder().setMaxStreams(10).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build(); private val ids = HashMap<S, Int>()
    var on = true
    init { val dir = File(ctx.cacheDir, "fx3"); val app = pool; Thread { runCatching { dir.mkdirs(); for (s in S.values()) { val f = File(dir, "${s.name}.wav"); if (!f.exists()) f.writeBytes(wav(make(s))); synchronized(ids) { ids[s] = app.load(f.path, 1) } } }.onFailure { Report.note("Sonidos: $it") } }.start() }
    fun play(s: S, vol: Float = 1f, pitch: Float = 1f) { if (!on) return; val i = synchronized(ids) { ids[s] } ?: return; pool.play(i, vol, vol, 1, 0, pitch.coerceIn(0.5f, 2f)) }
    fun close() = pool.release()
    private fun make(s: S): FloatArray {
        val r = java.util.Random(7L + s.ordinal); fun env(ms: Int, f: (Double, Double) -> Double): FloatArray { val n = RATE * ms / 1000; return FloatArray(n) { i -> val t = i / RATE.toDouble(); val x = i / n.toDouble(); val a = minOf(1.0, i / 40.0) * minOf(1.0, (n - i) / 90.0); (f(t, x) * a).toFloat().coerceIn(-1f, 1f) } }
        fun w(f: Double, t: Double) = sin(2 * Math.PI * f * t)
        var lp = 0.0; fun noise(k: Double): Double { lp += (r.nextDouble() * 2 - 1 - lp) * k; return lp }
        return when (s) {
            S.HIT -> env(55) { t, x -> (w(1500 - 700 * x, t) * 0.5 + noise(0.7) * 0.35) * Math.pow(1 - x, 3.0) }
            S.FINE -> env(85) { t, x -> (w(1760.0, t) * 0.4 + w(2640.0, t) * 0.25 + noise(0.8) * 0.2 * (1 - x)) * Math.pow(1 - x, 2.6) }
            S.MISS -> env(150) { t, x -> (w(170 - 60 * x, t) * 0.7 + noise(0.12) * 0.6) * Math.pow(1 - x, 1.8) }
            S.SHOT -> env(230) { t, x -> (noise(0.9 * Math.pow(1 - x, 2.0) + 0.05) * 1.6 + w(120 - 70 * x, t) * 0.7) * Math.pow(1 - x, 3.4) }
            S.BOOM -> env(200) { t, x -> (w(520 - 380 * x, t) * 0.5 + noise(0.45) * 0.6) * Math.pow(1 - x, 2.2) }
            S.CENTER -> env(260) { t, x -> (w(1318.5, t) * 0.4 * (if (t > 0.05) 0.4 else 1.0) + (if (t > 0.05) w(1975.5, t) * 0.45 else 0.0)) * Math.pow(1 - x, 1.8) }
            S.OUCH -> env(360) { t, x -> (w(240 - 150 * x, t) * 0.7 + w(247 - 150 * x, t) * 0.3 + noise(0.2) * 0.4) * Math.pow(1 - x, 1.5) }
            S.TICK -> env(80) { t, x -> w(880.0, t) * 0.55 * Math.pow(1 - x, 2.0) }
            S.SLIDE -> env(46) { t, x -> (w(620 + 260 * x, t) * 0.34 + w(1240.0, t) * 0.08) * Math.pow(1 - x, 2.4) }
            S.BACK -> env(150) { t, x -> w(520 - 210 * x, t) * 0.34 * Math.pow(1 - x, 1.7) }
            S.OPEN -> env(900) { t, x -> (w(293.7, t) * 0.2 + w(440.0, t) * 0.17 * minOf(1.0, t / 0.06) + w(587.3, t) * 0.16 * minOf(1.0, t / 0.13) + w(880.0, t) * 0.1 * minOf(1.0, t / 0.2) + noise(0.02 + 0.3 * x) * 0.3 * x * (1 - x)) * Math.pow(1 - x, 1.5) * 1.3 }
            S.ARRIVE -> env(1700) { t, x -> val up = minOf(1.0, t / 0.5); (w(146.8, t) * 0.22 * up + w(220.3, t) * 0.18 * up + w(293.7 + 1.2 * w(4.6, t) * 0.001, t) * 0.16 * up + (if (t > 0.35) w(587.3, t) * 0.13 * Math.exp(-3 * (t - 0.35)) else 0.0) + (if (t > 0.5) w(880.0, t) * 0.12 * Math.exp(-3 * (t - 0.5)) else 0.0) + (if (t > 0.65) w(1174.7, t) * 0.11 * Math.exp(-2.6 * (t - 0.65)) else 0.0)) * (if (x < 0.6) 1.0 else Math.pow((1 - x) / 0.4, 1.3)) * 1.25 }
            S.GO -> env(240) { t, x -> (w(1318.5, t) * 0.45 + w(1760.0, t) * 0.2) * Math.pow(1 - x, 1.6) }
            S.WIN -> env(700) { t, x -> val f = if (t < 0.11) 1046.5 else if (t < 0.22) 1318.5 else if (t < 0.33) 1568.0 else 2093.0; (w(f, t) * 0.4 + w(f * 2, t) * 0.12) * (if (t < 0.33) 1.0 else Math.pow(1 - (t - 0.33) / 0.37, 1.6)) }
        }
    }
    private fun wav(a: FloatArray): ByteArray { val b = ByteBuffer.allocate(44 + a.size * 2).order(ByteOrder.LITTLE_ENDIAN); b.put("RIFF".toByteArray()).putInt(36 + a.size * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(a.size * 2); a.forEach { b.putShort((it * 30000).toInt().toShort()) }; return b.array() }
    private companion object { const val RATE = 44100 }
}
