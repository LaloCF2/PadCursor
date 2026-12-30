package com.lalocf.padcursor.service

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibratorManager
import com.lalocf.padcursor.core.Kick
import com.lalocf.padcursor.core.Night
import com.lalocf.padcursor.core.Out
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PerPad
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Punch
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.motor.Motor
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Le agrega vibración a los juegos. Un juego no dice qué está pasando, así que se deduce: un golpe de sonido mientras se deja
 * apretado un gatillo es algo que hace el jugador y va suave; uno fuerte sin apretar nada es algo que le pasó, y va fuerte.
 */
class Thrill(private val sv: PadService, private val ears: Hearing) {
    private val h = Handler(Looper.getMainLooper()); private val ops = Executors.newSingleThreadExecutor()
    var punch = Punch(); private set
    private var on = false; private val phone by lazy { sv.getSystemService(VibratorManager::class.java)?.defaultVibrator?.takeIf { it.hasVibrator() } }
    val hasPhone get() = phone != null
    /** Hace falta ver los gatillos aunque los tenga el juego. */
    val needsEyes get() = on
    fun sync() {
        val app = Prefs.punchApp(sv.foreground); val ok = Pad.connected && !Prefs.paused && !Pad.saving && awake; val was = punch
        punch = if (!ok) Punch() else app ?: if (Prefs.punchGames && (sv.inGame || sv.touching)) Prefs.punch else Punch(); on = !punch.idle; if (was != punch) { top = 0.02f; Report.note("Sentir el juego: ${if (on) punch.line else "nada"}") }
        ears.want("sentir", if (punch.hears) Hearing.To { a, b, c, _, l -> heard(a, b, c, l) } else null); if (!on) { held.clear(); h.removeCallbacks(again) }
    }
    var awake = true; set(v) { if (field != v) { field = v; sync() } }

    // ---- Botones
    private val held = LinkedHashSet<String>()
    fun key(n: String, down: Boolean) {
        if (n != "LT" && n != "RT") return; if (!on) { held.clear(); return }; if (!down) { held.remove(n); if (held.isEmpty()) h.removeCallbacks(again); return }
        if (!held.add(n)) return; when (punch.kick) { Kick.OFF -> return; Kick.SHOT, Kick.BURST -> trigger(n, punch.hard, 55); Kick.DIG -> trigger(n, punch.soft, 45) }
        if (punch.kick != Kick.SHOT) { h.removeCallbacks(again); h.postDelayed(again, gap) }
    }
    private val gap get() = if (punch.kick == Kick.DIG) 260L else 115L
    private val again = object : Runnable { override fun run() { if (!on || held.isEmpty()) return; for (n in held) trigger(n, if (punch.kick == Kick.DIG) punch.soft else punch.hard * 0.8f, 45); h.postDelayed(this, gap) } }

    // ---- Sonido
    private var top = 0.02f; private var slow = 0f; private var last = 0L; private val near = FloatArray(4); private var ni = 0; private var bassAt = 0L; private var lastE = 0f
    private fun heard(low: Float, mid: Float, high: Float, loud: Float) {
        if (!on) return; val now = SystemClock.uptimeMillis(); top = max(loud, top * 0.9997f).coerceAtLeast(0.02f)
        // Contra lo más fuerte del último minuto: así un paso no se siente igual que una explosión.
        val e = (loud / top).coerceIn(0f, 1f); val rise = e - near.min(); near[ni] = e; ni = (ni + 1) % near.size; val was = slow; slow += (e - slow) * 0.07f; val s = punch.sense
        val fresh = now - last > 95 && rise > 0.34f - 0.28f * s && e > was * (1.75f - 0.5f * s)
        // El sonido llega en pedacitos de 20 ms: si el siguiente viene mucho más fuerte, el golpe se corrige sin esperar.
        val grew = now - last < 95 && e > lastE * 1.3f && e > 0.5f
        if (punch.ear && loud > 0.004f && (fresh || grew)) {
            last = now; lastE = e; val p = e.pow(0.7f)
            if (held.isNotEmpty() && e < 0.93f) for (n in held) trigger(n, punch.soft * (0.5f + 0.5f * p), 50)
            else if (e > 0.62f) body(punch.hard * p, punch.hard * p * 0.7f, 90 + (110 * p).toInt()) else body(0f, punch.soft * p, 45)
        } else if (punch.bass && now - bassAt > 90 && now - last > 160) { bassAt = now; val v = low * e.pow(0.5f); if (v > 0.3f) body(punch.soft * (v - 0.2f) * 1.1f, 0f, 120) }
    }

    // ---- Lo que vibra
    private fun body(strong: Float, weak: Float, ms: Int) {
        val k = Night.feel; val a = (strong * k * 100).roundToInt().coerceIn(0, 100); val b = (weak * k * 100).roundToInt().coerceIn(0, 100); if (a == 0 && b == 0) return
        if (punch.out != Out.DEVICE || !hasPhone) Rumble.raw(a, b, ms); if (punch.out != Out.PAD) shake(max(a, b), ms)
    }
    private fun shake(v: Int, ms: Int) { runCatching { phone?.vibrate(VibrationEffect.createOneShot(ms.coerceIn(10, 400).toLong(), (v * 255 / 100).coerceIn(1, 255))) } }
    private fun trigger(n: String, power: Float, ms: Int) {
        val v = (power * Night.feel * 100).roundToInt().coerceIn(0, 100); if (v == 0) return
        if (punch.out != Out.DEVICE || !hasPhone) { if (punch.trig && canTriggers) send(if (n == "LT") v else 0, if (n == "RT") v else 0, ms) else Rumble.raw(if (n == "LT") v * 7 / 10 else 0, v * 8 / 10, ms) }; if (punch.out != Out.PAD) shake(v * 7 / 10, min(ms, 40))
    }
    /** Los controles de Xbox traen un motor en cada gatillo; Android no los usa, pero se le puede pedir por Bluetooth. */
    val canTriggers get() = Motor.ready && Pad.device?.vendorId == 0x045e && problem == null
    /** Por qué no se pudo, o null si va bien. */
    var problem: String? = null; private set
    @Volatile private var busy = false; private var sentAt = 0L
    private fun send(l: Int, r: Int, ms: Int, tell: ((String?) -> Unit)? = null) {
        val d = Pad.device ?: return; val now = SystemClock.uptimeMillis(); if (tell == null && (busy || now - sentAt < 50)) return; busy = true; sentAt = now
        ops.execute { val x = Motor.padTriggers(d.id, l, r, ms); busy = false; h.post { val p = if (x == "ok") null else x; if (p != problem) { problem = p; if (p != null) { Report.note("Gatillos: $p"); h.postDelayed({ problem = null }, 60_000) } }; tell?.invoke(p) } }
    }
    /** Pruebas desde la app. */
    fun test(what: Int, p: Punch, tell: (String?) -> Unit) { val was = punch; punch = p; when (what) { 0 -> body(0f, p.soft, 60); 1 -> body(p.hard, p.hard * 0.7f, 200); else -> { problem = null; if (Pad.device?.vendorId != 0x045e) tell("este control no trae motores en los gatillos") else if (!Motor.ready) tell("hace falta el modo avanzado") else send(if (what == 2) 100 else 0, if (what == 3) 100 else 0, 350, tell) } }; punch = was }
    fun close() { h.removeCallbacksAndMessages(null); ops.shutdown() }
}
