package com.lalocf.padcursor.motor

import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.Process
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Oye lo que está sonando en el equipo (nunca el micrófono) para que la luz siga la música. Solo mide qué tan fuerte van los
 * graves, los medios y los agudos, y tira el sonido en el momento: no se guarda ni se manda nada.
 */
class Ear(private val cb: IBinder) {
    @Volatile private var open = true
    private var policy: Any? = null; private var rec: AudioRecord? = null

    /** Vacío si quedó oyendo, o el motivo. */
    fun start(): String {
        val r = runCatching { sink(true) }.recoverCatching { sink(false) }.getOrElse { close(); return "Android no dejó oír lo que suena: ${it.cause ?: it}" }
        rec = r; r.startRecording(); if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) { close(); return "Android no dejó oír lo que suena" }
        Thread({ listen(r) }, "oido").apply { isDaemon = true; start() }; return ""
    }
    /** Una copia de la salida de audio, que sigue sonando igual. Con [every] entran también las apps que piden no ser grabadas. */
    private fun sink(every: Boolean): AudioRecord {
        val rule = Class.forName("android.media.audiopolicy.AudioMixingRule"); val rb = Class.forName("android.media.audiopolicy.AudioMixingRule\$Builder")
        val b = rb.getConstructor().newInstance(); rb.getMethod("setTargetMixRole", Int::class.javaPrimitiveType).invoke(b, rule.getField("MIX_ROLE_PLAYERS").getInt(null))
        val add = rb.getMethod("addRule", AudioAttributes::class.java, Int::class.javaPrimitiveType); val usage = rule.getField("RULE_MATCH_ATTRIBUTE_USAGE").getInt(null)
        for (u in intArrayOf(AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_GAME, AudioAttributes.USAGE_UNKNOWN)) add.invoke(b, AudioAttributes.Builder().setUsage(u).build(), usage)
        if (every) rb.getMethod("allowPrivilegedPlaybackCapture", Boolean::class.javaPrimitiveType).invoke(b, true)
        val f = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
        val mix = Class.forName("android.media.audiopolicy.AudioMix"); val mb = Class.forName("android.media.audiopolicy.AudioMix\$Builder")
        val m = mb.getConstructor(rule).newInstance(rb.getMethod("build").invoke(b)); mb.getMethod("setFormat", AudioFormat::class.java).invoke(m, f); mb.getMethod("setRouteFlags", Int::class.javaPrimitiveType).invoke(m, mix.getField("ROUTE_FLAG_LOOP_BACK_RENDER").getInt(null)); val made = mb.getMethod("build").invoke(m)
        val pol = Class.forName("android.media.audiopolicy.AudioPolicy"); val pb = Class.forName("android.media.audiopolicy.AudioPolicy\$Builder")
        val p = pb.getConstructor(Context::class.java).newInstance(shellContext()); pb.getMethod("setLooper", Looper::class.java).invoke(p, Looper.getMainLooper()); pb.getMethod("addMix", mix).invoke(p, made); val done = pb.getMethod("build").invoke(p)!!
        val n = AudioManager::class.java.getDeclaredMethod("registerAudioPolicyStatic", pol).apply { isAccessible = true }.invoke(null, done) as Int; if (n != 0) error("respuesta $n")
        policy = done; return pol.getMethod("createAudioRecordSink", mix).invoke(done, made) as? AudioRecord ?: run { drop(); error("sin salida") }
    }
    private fun drop() { val p = policy ?: return; policy = null; runCatching { AudioManager::class.java.getDeclaredMethod("unregisterAudioPolicyAsyncStatic", Class.forName("android.media.audiopolicy.AudioPolicy")).apply { isAccessible = true }.invoke(null, p) } }
    private fun listen(r: AudioRecord) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO); val buf = ShortArray(320); var lp = 0f; var mid = 0f   // 20 ms
        var slowLow = 0f; var topLow = 0.01f; var topMid = 0.01f; var topHigh = 0.01f; var last = 0f; var since = 100; var quiet = 0; val near = FloatArray(6); var ni = 0
        while (open) {
            val n = r.read(buf, 0, buf.size); if (n <= 0) { if (n < 0) break; Thread.sleep(20); continue }
            var a = 0.0; var b = 0.0; var c = 0.0
            for (i in 0 until n) { val x = buf[i] / 32768f; lp += (x - lp) * 0.055f; mid += (x - mid) * 0.5f; val m = mid - lp; val h = x - mid; a += lp * lp; b += m * m; c += h * h }
            val low = Math.sqrt(a / n).toFloat(); val md = Math.sqrt(b / n).toFloat(); val hi = Math.sqrt(c / n).toFloat()
            // Cada banda se mide contra lo más fuerte que ha sonado hace poco: así sirve igual con volumen alto que bajo.
            topLow = max(low, topLow * 0.997f).coerceAtLeast(0.008f); topMid = max(md, topMid * 0.997f).coerceAtLeast(0.008f); topHigh = max(hi, topHigh * 0.997f).coerceAtLeast(0.005f)
            slowLow += (low - slowLow) * 0.045f; val rise = low - near.min(); near[ni] = low; ni = (ni + 1) % near.size; since++
            val hit = since >= 11 && low > slowLow * 1.28f && rise > topLow * 0.22f && low > topLow * 0.42f && low >= last * 0.98f; last = low; if (hit) since = 0
            quiet = if (low + md + hi < 0.002f) quiet + 1 else 0; if (quiet > 25 && quiet % 50 != 0) continue
            val p = Parcel.obtain()
            try { p.writeInt(level(low, topLow)); p.writeInt(level(md, topMid)); p.writeInt(level(hi, topHigh)); p.writeInt(if (hit) 1 else 0); p.writeInt((min(1f, low * 0.8f + md + hi) * 1000).toInt()); cb.transact(4, p, null, IBinder.FLAG_ONEWAY) } catch (e: Exception) { break } finally { p.recycle() }
        }
        close()
    }
    private fun level(v: Float, top: Float) = (min(1f, abs(v) / top) * 255).toInt()
    fun close() { if (!open && rec == null) return; open = false; val r = rec; rec = null; runCatching { r?.stop() }; runCatching { r?.release() }; drop() }
    private companion object { const val RATE = 16000 }
}

/** Este proceso trabaja con el permiso de la computadora, así que se presenta con ese nombre. */
internal fun shellContext(): Context {
    val t = Class.forName("android.app.ActivityThread"); val at = t.getMethod("currentActivityThread").invoke(null) ?: t.getMethod("systemMain").invoke(null)
    return object : ContextWrapper(t.getMethod("getSystemContext").invoke(at) as Context) {
        override fun getPackageName() = "com.android.shell"; override fun getOpPackageName() = "com.android.shell"; override fun getApplicationContext(): Context = this
        override fun getAttributionSource(): AttributionSource = AttributionSource.Builder(Process.myUid()).setPackageName("com.android.shell").build()
    }
}
