package com.lalocf.padcursor.service

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibratorManager
import com.lalocf.padcursor.core.Buzz
import com.lalocf.padcursor.core.Heard
import com.lalocf.padcursor.core.Kick
import com.lalocf.padcursor.core.Known
import com.lalocf.padcursor.core.Learner
import com.lalocf.padcursor.core.Matcher
import com.lalocf.padcursor.core.Memories
import com.lalocf.padcursor.core.MotorCal
import com.lalocf.padcursor.core.Night
import com.lalocf.padcursor.core.Out
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Punch
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.core.Sounds
import com.lalocf.padcursor.core.Taught
import com.lalocf.padcursor.motor.Motor
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Le agrega vibración a los juegos. Un juego no dice qué está pasando, así que se deduce: un golpe de sonido mientras se deja
 * apretado un gatillo es algo que hace el jugador y va suave; uno fuerte sin apretar nada es algo que le pasó, y va fuerte.
 * Lo hondo va al motor pesado y lo crujiente al ligero, y la vibración dura lo que dura el golpe.
 */
class Thrill(private val sv: PadService, private val ears: Hearing) {
    /** Juegos que va aprendiendo ahora mismo. */
    val learning get() = learnFor
    private val h = Handler(Looper.getMainLooper()); private val ops = Executors.newSingleThreadExecutor()
    var punch = Punch(); private set
    private var on = false; private val phone by lazy { sv.getSystemService(VibratorManager::class.java)?.defaultVibrator?.takeIf { it.hasVibrator() } }
    val hasPhone get() = phone != null
    /** Hace falta ver los gatillos aunque los tenga el juego. */
    val needsEyes get() = on
    private var known: List<Taught> = emptyList(); private var turn = -1; private var knownFor = ""; private var match: Matcher? = null
    fun sync() {
        val fg = sv.foreground; val app = Prefs.punchApp(fg); val ok = Pad.connected && !Prefs.paused && !Pad.saving && awake; val was = punch
        punch = if (!ok) Punch() else app ?: if (Prefs.punchGames && (sv.inGame || sv.touching)) Prefs.punch else Punch(); on = !punch.idle
        if (turn != Sounds.turn || knownFor != fg) { turn = Sounds.turn; knownFor = fg; known = Sounds.of(fg).filter { it.on && it.prints.isNotEmpty() }; match = if (known.isEmpty()) null else Matcher(known) { t, v -> Report.note("Reconocido: ${t.name} (${(v * 100).toInt()}%)"); heardAt = SystemClock.uptimeMillis(); give(t) } }
        val want = if (on && punch.ear && punch.learn) fg else ""; if (want != learnFor) { if (learnFor.isNotEmpty()) Memories.save(learnFor); learnFor = want; learner = if (want.isEmpty()) null else Learner(Memories.of(want)) { fresh++; if (fresh % 40 == 0) Memories.save(want) } }
        if (was != punch) { top = 0.02f; Report.note("Sentir el juego: ${if (on) punch.line else "nada"}") }
        ears.wantFine("sentir", if (punch.hears || ok && match != null) Hearing.Fine { x, _ -> if (ok) match?.feed(x); heard(x) } else null, punch.side); if (!on) { held.clear(); h.removeCallbacks(again) }
    }
    var awake = true; set(v) { if (field != v) { field = v; sync() } }
    private var learner: Learner? = null; private var learnFor = ""; private var fresh = 0; private var takenTo = 0L; private var nativeAt = -9999L
    /** Bajó la vida o la pantalla se puso roja: [size] de 0 a 1. Manda sobre lo que se esté sintiendo por el sonido. */
    fun struck(size: Float, power: Float) {
        val now = SystemClock.uptimeMillis(); if (now - nativeAt < 350) return; learner?.hurt(); val s = size.coerceIn(0f, 1f); val w = Buzz.of(if (s > 0.45f) "_explosion" else "_golpe")!!
        takenTo = now + 160 + (s * 300).toLong(); peak = 0f; soft = true; play(w.copy(ms = (140 + s * 560).toInt()), (0.42f + 0.58f * kotlin.math.sqrt(s * 1.8f).coerceAtMost(1f)) * power * Night.feel, punch.out)
    }
    /** El juego mandó su propia vibración: se aprende de ella y no se le encima nada. */
    fun native(strong: Int, weak: Int) { if (strong > 2 || weak > 2) { nativeAt = SystemClock.uptimeMillis(); learner?.rumble(strong / 100f, weak / 100f) } }
    /** Ya se sabe cuál es: sigue con la vibración que se aprendió, desde donde va el sonido. */
    private fun recall(k: Known, e: Float) {
        val now = SystemClock.uptimeMillis(); if (now - heardAt < 160 || now - nativeAt < 350) return
        if (!k.on || k.music && punch.calm && held.isEmpty()) { peak = 0f; soft = true; takenTo = now + k.ms; Rumble.raw(0, 0, 0); return }
        val w = k.wave(); val at = learner?.age ?: 50; peak = 0f; soft = true; takenTo = now + (w.ms - at).coerceAtLeast(0); if (w.ms - at < 45) return
        // Lo que hace el jugador va suave; lo que le pasa, con toda su fuerza.
        play(w.from(at), (if (held.isNotEmpty() && k.mine > 0.5f) punch.soft * (0.55f + 0.45f * k.loud) * k.power else k.force(e, punch.soft, punch.hard)) * Night.feel, punch.out)
    }
    /** Lo que se siente con un sonido enseñado. */
    private var heardAt = -9999L
    private fun give(t: Taught) { Buzz.of(t.buzz)?.let { play(it, t.power * Night.feel, punch.out) }; if (t.color != 0) sv.extras.alarm(t.color, 900) }

    // ---- Botones
    private val held = LinkedHashSet<String>()
    fun key(n: String, down: Boolean) {
        if (n != "LT" && n != "RT") return; if (!on) { held.clear(); return }; if (!down) { held.remove(n); if (held.isEmpty()) h.removeCallbacks(again); return }
        if (!held.add(n)) return; when (punch.kick) { Kick.OFF -> return; Kick.SHOT, Kick.BURST -> shot(n, punch.hard, 55); Kick.DIG -> shot(n, punch.soft, 45) }
        if (punch.kick != Kick.SHOT) { h.removeCallbacks(again); h.postDelayed(again, gap) }
    }
    private val gap get() = (if (punch.kick == Kick.DIG) 260L else 115L).coerceAtLeast(Buzz.of(punch.shotWith)?.ms?.toLong() ?: 0L)
    private val again = object : Runnable { override fun run() { if (!on || held.isEmpty()) return; for (n in held) shot(n, if (punch.kick == Kick.DIG) punch.soft else punch.hard * 0.8f, 45); h.postDelayed(this, gap) } }
    private fun shot(n: String, v: Float, ms: Int) { val w = Buzz.of(punch.shotWith); if (w != null) play(w, v * Night.feel, punch.out, if (n == "LT") -1 else 1) else trigger(n, v, ms) }

    // ---- Sonido
    private var top = 0.02f; private var slow = 0f; private var last = -999L; private val near = FloatArray(6); private var ni = 0; private var bassAt = 0L; private var lastE = 0f; private var peak = 0f; private var tailAt = 0L; private var soft = false; private var beat = 0; private var lastGap = 0L; private var lastLoud = 0f; private var wait: Heard? = null
    /** Al primer indicio de un golpe se esperan 10 ms más: así se sabe de una vez si es suave o fuerte y no se corrige después. */
    private fun heard(x: Heard) { if (on) { top = max(x.loud, top * 0.99985f).coerceAtLeast(0.02f); learner?.let { l -> val e = (x.loud / top).coerceIn(0f, 1f); l.feed(x, e); if (punch.ear) l.second()?.let { (k, v) -> recall(k, v) } } }; val w = wait; if (w != null) { wait = null; judge(Heard(maxOf(w.jump, x.jump), maxOf(w.loud, x.loud), if (x.loud > w.loud) x.side else w.side, if (x.loud > w.loud) x.bands else w.bands)) } else if (on && punch.ear && x.jump > 2.7f - 1.75f * punch.sense && SystemClock.uptimeMillis() - last > 85) wait = x else judge(x) }
    private fun judge(x: Heard) {
        if (!on) return; val now = SystemClock.uptimeMillis(); val loud = x.loud
        // Contra lo más fuerte del último minuto: así un paso no se siente igual que una explosión.
        val e = (loud / top).coerceIn(0f, 1f); val low = near.min(); near[ni] = e; ni = (ni + 1) % near.size; val was = slow; slow += (e - slow) * 0.035f; val s = punch.sense; val since = now - last
        val fresh = since > 85 && x.jump > 2.7f - 1.75f * s && e > was * (1.5f - 0.45f * s) && e - low > 0.16f - 0.13f * s && e > 0.10f - 0.08f * s
        // El sonido llega en pedacitos: si el siguiente viene mucho más fuerte, el golpe se corrige sin esperar.
        val grew = since < 70 && e > lastE * 1.3f && e > 0.45f
        if (punch.ear && loud > 0.004f && now - heardAt > 160 && (fresh || grew)) {
            if (fresh) {
                // La música pega parejo y siempre igual de fuerte; un golpe del juego no.
                val g = since; beat = if (punch.calm && held.isEmpty() && g in 180..1100 && kotlin.math.abs(g - lastGap) < 28 && kotlin.math.abs(e - lastLoud) < 0.13f) beat + 1 else 0; lastGap = g; lastLoud = e
                learner?.start(e, held.isNotEmpty()); last = now; takenTo = 0L; if (beat >= 3 && e < 0.9f) { soft = true; peak = 0f; return }
            }
            lastE = e; peak = max(e, if (grew) peak else 0f); tailAt = now; val p = e.pow(0.7f); val mine = held.isNotEmpty() && e < 0.93f; soft = mine || e < 0.3f
            // De suave a fuerte sin escalones, y cada motor con lo suyo.
            val t = ((e - 0.28f) / 0.5f).coerceIn(0f, 1f); val k = t * t * (3 - 2 * t); val v = (punch.soft + (punch.hard - punch.soft) * k) * (0.55f + 0.45f * p); val deep = (0.35f + x.low * 1.1f - x.high * 0.5f).coerceIn(0f, 1f)
            val w = Buzz.of(if (k > 0.5f) punch.hardWith else punch.softWith)
            if (mine) { for (n in held) if (punch.softWith.isNotEmpty() && w != null) play(w, punch.soft * (0.5f + 0.5f * p) * Night.feel, punch.out, if (n == "LT") -1 else 1) else trigger(n, punch.soft * (0.5f + 0.5f * p), 50) }
            else if (w != null) { if (fresh) play(w, v * Night.feel, punch.out) }
            else { if (k < 0.15f) body(0f, v, 45) else body(v * (0.45f + 0.55f * deep) * (0.4f + 0.6f * k), v * (1f - 0.45f * deep), 60 + (60 * k).toInt()); if (punch.side && k > 0.15f) lean(x.side, v) }
        } else if (now < takenTo) return else if (peak > 0.42f && !soft && Buzz.of(punch.hardWith) == null && now - tailAt >= 90 && now - last < 1400) {
            // Sigue al sonido mientras no se apaga: una explosión dura, un golpe seco no.
            val r = e / peak; if (r < 0.3f) peak = 0f else { tailAt = now; val v = punch.hard * peak.pow(0.7f) * r * 0.85f; body(v * (0.5f + 0.5f * x.low), v * 0.5f * (1f - x.low), 125) }
        } else if (punch.bass && now - bassAt > 90 && now - last > 160) { bassAt = now; val v = x.low * e.pow(0.5f); if (v > 0.25f) body(punch.soft * (v - 0.15f) * 1.1f, 0f, 120) }
    }
    /** El gatillo del lado por donde sonó. */
    private fun lean(side: Float, v: Float) { if (!canTriggers || kotlin.math.abs(side) < 0.12f) return; val k = (v * (0.5f + kotlin.math.abs(side)).coerceAtMost(1f) * Night.feel); send(if (side < 0) pct(2, k) else 0, if (side > 0) pct(3, k) else 0, 110) }

    // ---- Lo que vibra
    private fun pct(m: Int, v: Float) = (MotorCal.now.real(m, v) * 100).roundToInt().coerceIn(0, 100)
    private fun body(strong: Float, weak: Float, ms: Int) {
        if (SystemClock.uptimeMillis() - nativeAt < 350) return; val k = Night.feel; val a = (strong * k).coerceIn(0f, 1f); val b = (weak * k).coerceIn(0f, 1f); if (a < 0.02f && b < 0.02f) return
        if (punch.out != Out.DEVICE || !hasPhone) Rumble.feel(a, b, ms); if (punch.out != Out.PAD) shake(max(a, b), ms)
    }
    private fun shake(v: Float, ms: Int) { runCatching { phone?.vibrate(VibrationEffect.createOneShot(ms.coerceIn(10, 400).toLong(), (v * 255).toInt().coerceIn(1, 255))) } }
    private fun trigger(n: String, power: Float, ms: Int) {
        val v = (power * Night.feel).coerceIn(0f, 1f); if (v < 0.02f) return; val left = n == "LT"
        if (punch.out != Out.DEVICE || !hasPhone) { if (punch.trig && canTriggers) send(if (left) pct(2, v) else 0, if (left) 0 else pct(3, v), ms) else Rumble.feel(if (left) v * 0.7f else 0f, v * 0.8f, ms) }; if (punch.out != Out.PAD) shake(v * 0.7f, min(ms, 40))
    }
    private var run = 0
    /** Toca una vibración dibujada. [side]: -1 solo el gatillo izquierdo, 1 solo el derecho, 0 los dos. */
    fun play(w: Buzz, power: Float, out: Out = Out.PAD, side: Int = 0) {
        val me = ++run; val p = power.coerceIn(0f, 1f)
        if (out != Out.DEVICE || !hasPhone) {
            Rumble.wave(w, p)
            if (canTriggers && w.trig.any { it > 0.02f }) { val t0 = SystemClock.uptimeMillis(); h.post(object : Runnable { override fun run() { val t = (SystemClock.uptimeMillis() - t0).toFloat() / w.ms; if (me != run || t >= 1f) return; val v = Buzz.at(w.trig, t) * p; if (v > 0.02f) send(if (side <= 0) pct(2, v) else 0, if (side >= 0) pct(3, v) else 0, 80); h.postDelayed(this, 55) } }) }
        }
        if (out != Out.PAD && hasPhone) runCatching { val n = (w.ms / 22).coerceIn(2, 60); phone?.vibrate(VibrationEffect.createWaveform(LongArray(n) { (w.ms / n).toLong() }, IntArray(n) { i -> val t = (i + 0.5f) / n; (max(Buzz.at(w.heavy, t), Buzz.at(w.light, t)) * p * 255).toInt().coerceIn(0, 255) }, -1)) }
    }
    fun quiet() { run++; Rumble.raw(0, 0, 0) }
    /** Los controles de Xbox traen un motor en cada gatillo; Android no los usa, pero se le puede pedir por Bluetooth. */
    val canTriggers get() = Motor.ready && Pad.device?.vendorId == 0x045e && problem == null
    /** Por qué no se pudo, o null si va bien. */
    var problem: String? = null; private set
    @Volatile private var busy = false; private var sentAt = 0L
    private fun send(l: Int, r: Int, ms: Int, tell: ((String?) -> Unit)? = null) {
        val d = Pad.device ?: return; if (l == 0 && r == 0 && tell == null) return; val now = SystemClock.uptimeMillis(); if (tell == null && (busy || now - sentAt < 50)) return; busy = true; sentAt = now; if (ops.isShutdown) return
        ops.execute { val x = Motor.padTriggers(d.id, l, r, ms); busy = false; h.post { val p = if (x == "ok") null else x; if (p != problem) { problem = p; if (p != null) { Report.note("Gatillos: $p"); h.postDelayed({ problem = null }, 60_000) } }; tell?.invoke(p) } }
    }
    /** Mueve un solo motor a una fuerza exacta, sin ajustes: para medir desde dónde se siente. */
    fun probe(motor: Int, v: Float, ms: Int, tell: ((String?) -> Unit)? = null) { val p = (v * 100).roundToInt().coerceIn(1, 100); when (motor) { 0 -> Rumble.raw(p, 0, ms); 1 -> Rumble.raw(0, p, ms); else -> send(if (motor == 2) p else 0, if (motor == 3) p else 0, ms, tell) } }
    /** Pruebas desde la app. */
    fun test(what: Int, p: Punch, tell: (String?) -> Unit) { val was = punch; punch = p
        when (what) { 0 -> Buzz.of(p.softWith)?.let { play(it, p.soft, p.out) } ?: body(0f, p.soft, 60); 1 -> Buzz.of(p.hardWith)?.let { play(it, p.hard, p.out) } ?: body(p.hard, p.hard * 0.7f, 200); 4 -> shot("RT", if (p.kick == Kick.DIG) p.soft else p.hard, 55); else -> { problem = null; if (Pad.device?.vendorId != 0x045e) tell("este control no trae motores en los gatillos") else if (!Motor.ready) tell("hace falta el modo avanzado") else send(if (what == 2) 100 else 0, if (what == 3) 100 else 0, 350, tell) } }; punch = was }
    fun close() { if (learnFor.isNotEmpty()) Memories.save(learnFor); run++; h.removeCallbacksAndMessages(null); ops.shutdown() }
}
