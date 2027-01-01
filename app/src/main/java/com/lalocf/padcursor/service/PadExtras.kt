package com.lalocf.padcursor.service

import android.content.Context
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.lights.Light
import android.hardware.lights.LightState
import android.hardware.lights.LightsManager
import android.hardware.lights.LightsRequest
import android.os.CombinedVibration
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Feel
import com.lalocf.padcursor.core.Firmware
import com.lalocf.padcursor.core.GameGyro
import com.lalocf.padcursor.core.Gear
import com.lalocf.padcursor.core.GyroUse
import com.lalocf.padcursor.core.LightEffect
import com.lalocf.padcursor.core.LightMode
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.core.VibMotor
import com.lalocf.padcursor.core.VibStyle
import com.lalocf.padcursor.core.Apps
import com.lalocf.padcursor.core.Led
import com.lalocf.padcursor.core.Night
import com.lalocf.padcursor.core.Usage
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import kotlin.concurrent.thread
import com.lalocf.padcursor.motor.Motor
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/** Vibración del mando, con la fuerza, el estilo y el motor que se elijan. */
object Rumble {
    /** Hasta cuándo sigue vibrando lo último que se mandó; lo usa el dibujo para girar sus motores. */
    @Volatile var until = 0L
    private fun mark(ms: Long) { until = SystemClock.uptimeMillis() + ms.coerceAtMost(4000) }
    private var lastError = 0L
    fun play(ctx: Context, f: Feel, force: Boolean = false) {
        if (!force && (!Prefs.vibrate || !Prefs.feel(f) || Pad.saving)) return
        val base = (f.ms * Prefs.vibLength).toLong().coerceAtLeast(8)
        val amp = (Prefs.vibPower * f.force * Night.feel * 255).toInt().coerceIn(1, 255)
        val effect = when (Prefs.vibStyle) {
            VibStyle.CRISP -> VibrationEffect.createOneShot(base, amp)
            VibStyle.SOFT -> VibrationEffect.createWaveform(longArrayOf(base / 2 + 4, base, base / 2 + 4), intArrayOf((amp * 0.35f).toInt().coerceAtLeast(1), (amp * 0.6f).toInt().coerceAtLeast(1), (amp * 0.3f).toInt().coerceAtLeast(1)), -1)
            VibStyle.DOUBLE -> VibrationEffect.createWaveform(longArrayOf(0, base, 55, base), intArrayOf(0, amp, 0, amp), -1)
            VibStyle.PULSE -> VibrationEffect.createWaveform(longArrayOf(base, base, base), intArrayOf((amp * 0.4f).toInt().coerceAtLeast(1), (amp * 0.7f).toInt().coerceAtLeast(1), amp), -1)
        }
        runCatching {
            val m = Pad.device?.vibratorManager; val ids = m?.vibratorIds ?: IntArray(0)
            if (m != null && ids.isNotEmpty()) {
                mark(base + 60)
                // El primer motor es el pesado (grave) y el segundo el ligero (agudo).
                if (ids.size > 1 && Prefs.vibMotor != VibMotor.BOTH) m.vibrate(CombinedVibration.startParallel().addVibrator(if (Prefs.vibMotor == VibMotor.HEAVY) ids[0] else ids[1], effect).combine())
                else m.vibrate(CombinedVibration.createParallel(effect))
            } else if (Prefs.vibPhone) phone(ctx)?.vibrate(VibrationEffect.createOneShot(base.coerceAtMost(40), amp))
        }.onFailure { if (SystemClock.uptimeMillis() - lastError > 60_000) { lastError = SystemClock.uptimeMillis(); Report.note("Vibración: $it") } }
    }
    /** Un ritmo de vibrar y parar, siempre fuerte: para avisos que no se deben perder. */
    fun beat(ctx: Context, beat: LongArray) {
        val t = LongArray(beat.size + 1); val a = IntArray(beat.size + 1); for (i in beat.indices) { t[i + 1] = beat[i]; a[i + 1] = if (i % 2 == 0) 230 else 0 }
        runCatching { val e = VibrationEffect.createWaveform(t, a, -1); val m = Pad.device?.vibratorManager; if (m != null && m.vibratorIds.isNotEmpty()) m.vibrate(CombinedVibration.createParallel(e)) else if (Prefs.vibPhone) phone(ctx)?.vibrate(e) }.onFailure { Report.note("Vibración: $it") }
    }
    /** Vibración que pidió un juego, tal cual: motor grave y agudo de 0 a 100. */
    fun raw(strong: Int, weak: Int, ms: Int) {
        val m = Pad.device?.vibratorManager ?: return; val ids = m.vibratorIds; if (ids.isEmpty()) return
        runCatching {
            if (strong == 0 && weak == 0) { m.cancel(); return }
            fun e(v: Int) = VibrationEffect.createOneShot(ms.coerceIn(20, 2500).toLong(), (v * 255 / 100).coerceIn(1, 255))
            val c = CombinedVibration.startParallel(); if (ids.size > 1) { if (strong > 0) c.addVibrator(ids[0], e(strong)); if (weak > 0) c.addVibrator(ids[1], e(weak)) } else c.addVibrator(ids[0], e(maxOf(strong, weak)))
            m.vibrate(c.combine()); mark(ms.toLong())
        }
    }
    /** Igual que [raw], pero de 0 a 1 y ajustado a lo que de verdad se siente en este control. */
    fun feel(strong: Float, weak: Float, ms: Int) { val c = com.lalocf.padcursor.core.MotorCal.now; raw((c.real(0, strong) * 100).toInt(), (c.real(1, weak) * 100).toInt(), ms) }
    /** Una vibración dibujada, en los dos motores a la vez. */
    fun wave(w: com.lalocf.padcursor.core.Buzz, power: Float) {
        val m = Pad.device?.vibratorManager ?: return; val ids = m.vibratorIds; if (ids.isEmpty()) return; val c = com.lalocf.padcursor.core.MotorCal.now
        runCatching {
            // Menos de 20 ms por escalón no los alcanza a mover ningún motor.
            val n = (w.ms / 22).coerceIn(2, 60); val t = LongArray(n) { (w.ms.toLong() * (it + 1) / n) - (w.ms.toLong() * it / n) }
            fun steps(k: Int) = IntArray(n) { i -> (c.real(k, com.lalocf.padcursor.core.Buzz.at(w.lane(k), (i + 0.5f) / n) * power) * 255).toInt().coerceIn(0, 255) }
            val a0 = steps(0); val b0 = steps(1); val tl = ArrayList<Long>(); val al = ArrayList<Int>(); val bl = ArrayList<Int>()
            // Entre un escalón y otro el motor se corta un instante: los que casi no cambian se juntan en uno.
            for (i in 0 until n) { if (i > 0 && kotlin.math.abs(a0[i] - al.last()) < 15 && kotlin.math.abs(b0[i] - bl.last()) < 15 && (a0[i] == 0) == (al.last() == 0) && (b0[i] == 0) == (bl.last() == 0)) tl[tl.size - 1] += t[i] else { tl.add(t[i]); al.add(a0[i]); bl.add(b0[i]) } }
            val t2 = tl.toLongArray(); val a = al.toIntArray(); val b = bl.toIntArray()
            fun e(v: IntArray) = VibrationEffect.createWaveform(t2, v, -1)
            val p = CombinedVibration.startParallel()
            if (ids.size > 1) { if (a.any { it > 0 }) p.addVibrator(ids[0], e(a)); if (b.any { it > 0 }) p.addVibrator(ids[1], e(b)); if (a.all { it == 0 } && b.all { it == 0 }) return } else { val x = IntArray(a.size) { maxOf(a[it], b[it]) }; if (x.all { it == 0 }) return; p.addVibrator(ids[0], e(x)) }
            m.vibrate(p.combine()); mark(w.ms.toLong())
        }.onFailure { Report.note("Vibración dibujada: $it") }
    }
    private fun phone(ctx: Context): Vibrator? = ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator?.takeIf { it.hasVibrator() }
}

/** Luz, batería e inclinación del mando. */
class PadExtras(private val s: PadService) {
    private val h = Handler(Looper.getMainLooper())

    // ---- Luz
    // Android manda rojo, verde y azul en tres avisos seguidos y por Bluetooth el control suele quedarse solo con el primero.
    // Por eso el color cambia en pasos separados y, al llegar, se repite unas veces hasta que los tres quedan bien puestos.
    private var session: LightsManager.LightsSession? = null
    private var sessionFor = -1
    /** Mezcla que se está probando en la pantalla de igualar colores. */
    var preview: FloatArray? = null; set(v) { field = v; settle = 0; light() }
    private val blend = FloatArray(3); private var seen = 0
    private var appColor = 0
    /** Reacciona a los botones, la música y la pantalla. */
    val ears = Hearing { s.stateChanged() }
    val glow = Glow(s, ears) { light() }
    /** Vibración que se le agrega a los juegos. */
    val thrill = Thrill(s, ears)
    /** Le enseña sonidos nuevos. */
    val teacher = Teacher(s, ears)
    /** Se revisa al cambiar de app o de juego. */
    /** Siente lo que se ve. */
    val seer = Seer(s)
    /** Prepara el equipo para cada juego. */
    val tuner = Tuner(s)
    var lit = true; private set
    fun feelings() { glow.sync(); thrill.sync(); seer.sync(); tuner.sync() }
    fun awake(v: Boolean) { lit = v; glow.awake = v; thrill.awake = v; seer.sync(); tuner.sync() }
    private var lt = false; private var rt = false
    fun triggers(l: Float, r: Float) { glow.triggers(l, r); val a = if (lt) l > 0.2f else l > 0.35f; if (a != lt) { lt = a; thrill.key("LT", a) }; val b = if (rt) r > 0.2f else r > 0.35f; if (b != rt) { rt = b; thrill.key("RT", b) } }
    /** Color que más se nota en el ícono de la app abierta. */
    fun appIcon(pkg: String) {
        if (Prefs.lightMode != LightMode.APP || !Pad.hasLight) return
        thread { val c = runCatching { dominant(Apps.icon(s, pkg)) }.getOrDefault(0); h.post { if (c != 0 && c != appColor) { appColor = c; light() } } }
    }
    private fun dominant(d: Drawable): Int {
        val b = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888); d.setBounds(0, 0, 24, 24); d.draw(Canvas(b)); val px = IntArray(576); b.getPixels(px, 0, 24, 0, 0, 24, 24); b.recycle()
        val sum = FloatArray(12); val hue = FloatArray(12); val v = FloatArray(3)
        for (p in px) { if (Color.alpha(p) < 128) continue; Color.colorToHSV(p, v); val w = v[1] * v[1] * v[2]; if (w < 0.08f) continue; val i = (v[0] / 30f).toInt().coerceIn(0, 11); sum[i] += w; hue[i] += v[0] * w }
        val i = sum.indices.maxBy { sum[it] }; return if (sum[i] < 4f) Color.WHITE else Color.HSVToColor(floatArrayOf(hue[i] / sum[i], 1f, 1f))
    }
    private val now3 = FloatArray(3); private val goal = FloatArray(3)
    private var settle = 0; private var nudge = 0; private var sentPlayer = -1
    private var flashAt = 0L; private var lastUse = SystemClock.uptimeMillis(); private var energy = 0f
    private var flame = 0.8f; private var boltAt = 0L
    private fun beat(t: Float, at: Float) = (1f - abs(t - at) / 0.14f).coerceIn(0f, 1f)
    private val tick = Runnable { light() }

    fun used() {
        val now = SystemClock.uptimeMillis(); com.lalocf.padcursor.core.Stats.used(now); val asleep = now - lastUse > IDLE; lastUse = now
        if (asleep) light() else if (Prefs.lightEffect == LightEffect.MOVE && Pad.hasLight) { energy = maxOf(energy, Math.hypot(Pad.rx.toDouble(), Pad.ry.toDouble()).toFloat(), Math.hypot(Pad.lx.toDouble(), Pad.ly.toDouble()).toFloat()); if (!h.hasCallbacks(tick)) h.postDelayed(tick, STEP) }
    }
    fun clicked() { if (Prefs.lightEffect == LightEffect.CLICK && Pad.hasLight) { flashAt = SystemClock.uptimeMillis(); light() } }

    /** Intensidad de cada LED (0 a 1) que corresponde a lo elegido. */
    private fun aim(now: Long) {
        var c = when (Prefs.lightMode) {
            LightMode.CURSOR -> Prefs.color
            LightMode.FIXED -> Prefs.lightColor
            LightMode.APP -> if (appColor != 0) appColor else Prefs.color
            LightMode.BATTERY -> if (Pad.battery < 0) Prefs.color else Color.HSVToColor(floatArrayOf(4f + 126f * Pad.battery.coerceIn(0f, 1f), 1f, 1f))
            LightMode.OFF, LightMode.SYSTEM -> Color.BLACK
        }
        var k = Prefs.lightPower; val sp = Prefs.lightSpeed
        if (Pad.saving) k = minOf(k, if (now - lastUse > IDLE) 0f else 0.35f)
        else when (Prefs.lightEffect) {
            LightEffect.BREATH -> k *= 0.6f + 0.4f * sin(now / 1100.0 * sp).toFloat()
            LightEffect.RAINBOW -> if (Prefs.lightMode != LightMode.OFF) c = Color.HSVToColor(floatArrayOf((now / 32f * sp) % 360f, 1f, 1f))
            LightEffect.MOVE -> { k *= 0.45f + 0.55f * energy; energy = (energy - 0.10f * sp).coerceAtLeast(0f) }
            LightEffect.CLICK -> { val f = (1f - (now - flashAt) / (340f / sp)).coerceIn(0f, 1f); k = k * 0.6f + (1f - k * 0.6f) * f }
            // Dos latidos seguidos y una pausa.
            LightEffect.HEART -> { val t = (now * sp / 1000f) % 1.3f; k *= 0.25f + 0.75f * maxOf(beat(t, 0.16f), beat(t, 0.46f) * 0.8f) }
            LightEffect.CANDLE -> { flame += ((0.55f + Math.random().toFloat() * 0.45f) - flame) * 0.45f; k *= flame }
            LightEffect.PATROL -> if (Prefs.lightMode != LightMode.OFF) c = if ((now * sp / 420f).toLong() % 2 == 0L) Color.RED else Color.BLUE
            LightEffect.DUO -> if (Prefs.lightMode != LightMode.OFF) c = com.lalocf.padcursor.ui.mix(c, Prefs.lightColor2, 0.5f + 0.5f * sin(now / 1300.0 * sp).toFloat())
            LightEffect.AURORA -> if (Prefs.lightMode != LightMode.OFF) { val t = now / 1000.0 * sp; c = Color.HSVToColor(floatArrayOf((190f + 62f * sin(t * 0.37).toFloat() + 46f * sin(t * 0.91 + 1.3).toFloat() + 360f) % 360f, 1f, 1f)); k *= 0.62f + 0.38f * sin(t * 0.7).toFloat() }
            LightEffect.FIRE -> if (Prefs.lightMode != LightMode.OFF) { flame += (Math.random().toFloat() - flame) * 0.5f; c = Color.HSVToColor(floatArrayOf(4f + 30f * flame, 1f, 1f)); k *= 0.45f + 0.55f * flame }
            LightEffect.SEA -> if (Prefs.lightMode != LightMode.OFF) { val t = now / 1000.0 * sp; val w = 0.5f + 0.5f * sin(t * 0.9 + 0.8 * sin(t * 0.31)).toFloat(); c = Color.HSVToColor(floatArrayOf(226f - 46f * w, 1f - 0.18f * w, 1f)); k *= 0.35f + 0.65f * w }
            LightEffect.STORM -> if (Prefs.lightMode != LightMode.OFF) { if (now > boltAt + 420) boltAt = now + (900 + Math.random() * 5200 / sp).toLong(); val e = now - boltAt; val on = e in 0..70 || e in 140..230 || e in 260..420; if (on) { c = 0xFFDDE8FF.toInt(); k = Prefs.lightPower * (if (e > 260) 1f - (e - 260) / 160f else 1f) } else { c = 0xFF2030C0.toInt(); k *= 0.28f + 0.08f * sin(now / 900.0).toFloat() } }
            LightEffect.NEON -> { val t = (now * sp).toLong(); val s = t / 90; val bad = t % 4200 < 620 && (s * 7919 % 13) < 6; k *= if (bad) 0.12f else 0.94f + 0.06f * sin(now / 40.0).toFloat() }
            LightEffect.STILL -> {}
        }
        if (now < alarmTo && preview == null) {
            val lit = ((alarmTo - now) / 210) % 2 == 0L; seen = if (lit) alarmColor else Color.BLACK
            if (lit) { Led.mix(alarmColor, Pad.idOf(Pad.device), blend); blend.copyInto(goal) } else goal.fill(0f); return
        }
        if (s.filmDark && !glow.busy(now)) k *= 0.16f
        preview?.let { it.copyInto(goal); seen = Color.WHITE; return }
        // Los LED son lineales y el ojo no: por eso el brillo lleva esta curva y el color se mezcla aparte (ver Led).
val off = c == Color.BLACK; glow.mix(now, if (off) Prefs.lightColor else c, if (off) 0f else k, Prefs.lightPower); if (glow.training || !glow.show.idle) { k = glow.gain; c = glow.color }; k *= Night.light
        val gain = k.coerceIn(0f, 1f).pow(2.2f); Led.mix(c, Pad.idOf(Pad.device), blend); seen = c
        goal[0] = (blend[0] * Prefs.ledR * gain).coerceIn(0f, 1f); goal[1] = (blend[1] * Prefs.ledG * gain).coerceIn(0f, 1f); goal[2] = (blend[2] * Prefs.ledB * gain).coerceIn(0f, 1f)
    }

    fun light() {
        h.removeCallbacks(tick)
        val d = Pad.device
        if (d == null || (Prefs.lightMode == LightMode.SYSTEM && SystemClock.uptimeMillis() > alarmTo) || (!Pad.hasLight && !Pad.hasPlayers && !Pad.hasDimmer)) { endLight(); return }
        val now = SystemClock.uptimeMillis()
        val alarmed = now < alarmTo && preview == null && Pad.hasLight
        val lively = !alarmed && preview == null && Pad.hasLight && glow.busy(now)
        val effect = alarmed || lively || !Pad.saving && Pad.hasLight && Prefs.lightMode != LightMode.OFF && when (Prefs.lightEffect) {
            LightEffect.BREATH, LightEffect.RAINBOW, LightEffect.HEART, LightEffect.CANDLE, LightEffect.PATROL, LightEffect.DUO, LightEffect.AURORA, LightEffect.FIRE, LightEffect.SEA, LightEffect.STORM, LightEffect.NEON -> true; LightEffect.MOVE -> energy > 0f || now - lastUse < 300; LightEffect.CLICK -> now - flashAt < 420; else -> false }
        runCatching {
            if (sessionFor != d.id || session == null) { endLight(); session = d.lightsManager.openSession(); sessionFor = d.id }
            val before = goal.copyOf(); aim(now)
            val far = (0..2).maxOf { abs(goal[it] - now3[it]) }
            if (!before.contentEquals(goal)) settle = 0
            // Se acerca al color nuevo en pocos pasos: se ve como un desvanecido.
            val k = if (effect || far < 0.02f) 1f else 0.5f
            if (alarmed || lively || (Prefs.lightEffect == LightEffect.PATROL || Prefs.lightEffect == LightEffect.STORM || Prefs.lightEffect == LightEffect.NEON) && effect) goal.copyInto(now3)
            for (i in 0..2) now3[i] += (goal[i] - now3[i]) * k
            if (far >= 0.004f || settle < SETTLE.size || Prefs.player != sentPlayer) send(d)
            when {
                effect -> { settle = 0; h.postDelayed(tick, if (lively) 42L else STEP) }
                far * (1 - k) > 0.004f -> h.postDelayed(tick, STEP)
                settle < SETTLE.size -> { h.postDelayed(tick, SETTLE[settle]); settle++ }
                Pad.saving && now - lastUse <= IDLE -> h.postDelayed(tick, IDLE + 200)
                // De vez en cuando se vuelve a mandar, por si el control perdió el aviso.
                Pad.hasLight && now - lastUse < 600_000 -> { settle = SETTLE.size - 1; h.postDelayed(tick, 40_000) }
            }
        }.onFailure { Report.note("Luz: $it"); endLight() }
    }
    private fun send(d: android.view.InputDevice) {
        // El controlador ignora un valor repetido: se alterna una unidad, que no se nota, para que sí lo vuelva a mandar.
        nudge = nudge xor 1
        fun byte(v: Float): Int { val b = (v * 255f + 0.5f).toInt(); return if (b >= 255) 255 - nudge else if (b == 0) 0 + (if (settle > 0) nudge else 0) else b + nudge }
        val c = Color.rgb(byte(now3[0]), byte(now3[1]), byte(now3[2]))
        val r = LightsRequest.Builder(); var any = false
        for (l in d.lightsManager.lights) when {
            l.hasRgbControl() -> { r.addLight(l, LightState.Builder().setColor(c).build()); any = true }
            l.type == Light.LIGHT_TYPE_PLAYER_ID -> if (Prefs.player != sentPlayer) { r.addLight(l, LightState.Builder().setPlayerId(Prefs.player).build()); any = true }
            l.type == Light.LIGHT_TYPE_INPUT && l.hasBrightnessControl() -> { val b = (if (Prefs.lightMode == LightMode.OFF) 0f else Prefs.lightPower.pow(2.2f)) * 255; r.addLight(l, LightState.Builder().setColor(Color.argb(b.toInt().coerceIn(0, 255), 255, 255, 255)).build()); any = true }
        }
        if (any) session!!.requestLights(r.build())
        sentPlayer = Prefs.player
        if (Pad.hasLight) { val v = shown(); if (v != Pad.lightNow) { Pad.lightNow = v; Pad.notifyChange() } }
    }
    /** Para el dibujo: el color elegido, más oscuro si la luz va baja. */
    private fun shown(): Int {
        val m = now3.max(); if (m < 0.002f) return Color.BLACK
        val g = 0.62f + 0.38f * m.pow(1 / 2.2f); return Color.rgb((Color.red(seen) * g).toInt(), (Color.green(seen) * g).toInt(), (Color.blue(seen) * g).toInt())
    }
    private fun endLight() { runCatching { session?.close() }; session = null; sessionFor = -1; now3.fill(0f); settle = 0; sentPlayer = -1; Pad.lightNow = 0 }

    fun nextColor(): Int {
        val i = COLORS.indexOf(Prefs.lightColor)
        val c = COLORS[(i + 1) % COLORS.size]
        Prefs.lightMode = LightMode.FIXED; Prefs.lightColor = c
        return c
    }

    // ---- Batería
    private var warned = false
    private val reader = BluetoothBattery(s) { battery() }
    /** Con la app abierta se pregunta seguido, para que se vea en vivo; si no, cada minuto y medio. */
    var eager = false; set(v) { if (field != v) { field = v; h.removeCallbacks(watch); h.postDelayed(watch, if (v) 200 else 90_000) } }
    private var askedAt = 0L
    private val watch: Runnable = object : Runnable { override fun run() { battery(); val now = SystemClock.uptimeMillis(); if (now - askedAt > (if (eager) 18_000 else 85_000)) { askedAt = now; reader.read() }; h.postDelayed(this, if (eager) 2_500 else 90_000) } }
    fun readBluetooth() = reader.read(force = true)
    // ---- Avisos con la luz
    private var alarmColor = 0; private var alarmTo = 0L
    /** Destella de un color un momento y luego regresa al de siempre. */
    fun alarm(color: Int, ms: Long) { alarmColor = color; alarmTo = SystemClock.uptimeMillis() + ms; light() }
    val idle get() = SystemClock.uptimeMillis() - lastUse
    private var wasNight = false
    private fun battery() { if (Night.now != wasNight) { wasNight = Night.now; light(); if (wasNight) Report.note("Modo noche del control") }; val t = SystemClock.uptimeMillis(); level(); (SystemClock.uptimeMillis() - t).let { if (it > 200) Report.note("Leer la batería: $it ms") } }
    private fun level() {
        val was = Pad.battery; val wasSaving = Pad.saving; val wasCharging = Pad.charging
        Pad.readBattery(); if (Pad.connected) Usage.note(Pad.idOf(Pad.device), Pad.battery, Pad.charging)
        if (Firmware.check(s)) s.stateChanged()
        if (was != Pad.battery || wasCharging != Pad.charging) { Pad.notifyChange(); light(); s.stateChanged() }
        Gear.live()
        if (wasSaving != Pad.saving) gyro()
        if (Pad.charging || Pad.battery > 0.2f) warned = false
        else if (Pad.battery in 0f..0.15f && !warned && Prefs.batteryAlert) {
            warned = true; s.toast("Batería del control: ${Pad.batteryText}", R.drawable.ic_battery_low); Rumble.play(s, Feel.ALERT)
        }
    }

    // ---- Inclinación
    private var sensors: SensorManager? = null
    /** Giro que falta por aplicar al cursor, en radianes. Cada cuadro toma una parte: así no se nota el salto entre lecturas. */
    private var turnX = 0f; private var turnY = 0f
    val turning get() = abs(turnX) + abs(turnY) > 0.00004f
    fun takeTurn(dt: Float, out: FloatArray) {
        val k = 1f - Math.exp((-dt / (0.004f + 0.05f * Prefs.gyroSmooth)).toDouble()).toFloat()
        out[0] = turnX * k; out[1] = turnY * k; turnX -= out[0]; turnY -= out[1]
        if (!turning) { turnX = 0f; turnY = 0f }
    }
    private val bias = FloatArray(3); private val soft = FloatArray(3); private var calm = 0
    private var angle = 0f; private var gz = 0f; private var up = false
    private var game = GameGyro.OFF
    private var tiltAt = 0L

    private val listener = object : SensorEventListener {
        private var last = 0L
        override fun onAccuracyChanged(x: Sensor?, a: Int) {}
        override fun onSensorChanged(e: SensorEvent) {
            if (e.sensor.type == Sensor.TYPE_ACCELEROMETER) { wheel(e.values); return }
            val dt = if (last == 0L) 0f else ((e.timestamp - last) / 1e9f).coerceIn(0f, 0.05f); last = e.timestamp
            // En reposo el sensor marca un giro muy pequeño que no existe: se mide cuando está quieto y se resta.
            val raw = abs(e.values[0] - bias[0]) + abs(e.values[1] - bias[1]) + abs(e.values[2] - bias[2])
            if (raw < 0.06f) { if (++calm > 60) for (i in 0..2) bias[i] += (e.values[i] - bias[i]) * 0.02f } else calm = 0
            // Filtro ligero, más firme al moverse despacio y casi nulo al moverse rápido.
            val a = (0.35f + raw * 0.8f).coerceAtMost(1f)
            for (i in 0..2) soft[i] += (e.values[i] - bias[i] - soft[i]) * a
            val yaw = -soft[1]; val pitch = -soft[0]; gz = soft[2]
            if (game == GameGyro.WHEEL) {
                angle += -gz * dt
                // Hay controles que no entregan el acelerómetro: el volante sale solo del giro y se va centrando muy despacio.
                if (SystemClock.uptimeMillis() - downAt > 300) { angle *= 1f - 0.08f * dt; steer() }
                return
            }
            val m = hypot(yaw, pitch)
            // Entrada gradual en vez de un umbral, y un poco de aceleración para giros amplios.
            val g = ((m - Prefs.gyroStill) / 0.05f).coerceIn(0f, 1f) * (1f + (m * Prefs.gyroAccel).coerceAtMost(1.6f))
            val x = yaw * g * (if (Prefs.gyroFlipX) -1 else 1); val y = pitch * g * Prefs.gyroRatio * (if (Prefs.gyroFlipY) -1 else 1)
            if (game == GameGyro.AIM) { look(x, y); return }
            turnX += x * dt; turnY += y * dt
            if (turning) s.tilted()
        }
    }
    /** Volante: el ángulo sale de hacia dónde queda "abajo", que no se desvía con el tiempo; el giroscopio solo lo suaviza. */
    private var downAt = 0L
    private fun wheel(v: FloatArray) {
        if (game != GameGyro.WHEEL) return
        if (downAt == 0L) Report.note("Volante con acelerómetro")
        downAt = SystemClock.uptimeMillis()
        val real = atan2(-v[0], hypot(v[1], v[2]))
        angle = if (up) angle * 0.92f + real * 0.08f else real; up = true
        steer()
    }
    private fun steer() {
        val full = Math.toRadians(Prefs.wheelRange.toDouble()).toFloat()
        var t = (angle / full).coerceIn(-1f, 1f) * (if (Prefs.wheelFlip) -1 else 1)
        t = if (abs(t) < 0.04f) 0f else (abs(t) - 0.04f) / 0.96f * Math.signum(t)
        // Muchos juegos ignoran el primer tramo del joystick: se compensa para que responda desde el centro.
        if (t != 0f) t = Math.signum(t) * (0.12f + 0.88f * abs(t))
        push(t, 0f, 0f)
    }
    private fun lean(v: Float): Float {
        if (abs(v) < 0.02f) return 0f
        return (Math.signum(v) * 0.14f + v * 0.42f * Prefs.aimSpeed).coerceIn(-1f, 1f)
    }
    private fun look(x: Float, y: Float) = push(0f, lean(x), lean(y))
    private fun push(s: Float, x: Float, y: Float) { val now = SystemClock.uptimeMillis(); if (now - tiltAt < 7) return; tiltAt = now; Motor.tilt(s, x, y) }

    /** Giro para el juego abierto; OFF lo regresa al cursor. */
    fun gameGyro(g: GameGyro) { if (game == g) return; game = g; angle = 0f; up = false; downAt = 0L; stopSensors(); gyro() }

    var gyroHeld = false; set(v) { if (field != v) { field = v; gyro() } }
    fun gyro() {
        val cursor = s.active && !Pad.saving && (Prefs.gyro == GyroUse.ALWAYS || (gyroHeld && Prefs.gyro != GyroUse.OFF))
        if (!Pad.hasGyro || (!cursor && game == GameGyro.OFF)) { stopSensors(); return }
        if (sensors != null) return
        runCatching {
            val m = Pad.device!!.sensorManager
            // A máxima velocidad: a 50 lecturas por segundo el cursor se veía a saltos.
            m.registerListener(listener, m.getDefaultSensor(Sensor.TYPE_GYROSCOPE), SensorManager.SENSOR_DELAY_FASTEST, h)
            if (game == GameGyro.WHEEL) m.registerListener(listener, m.getDefaultSensor(Sensor.TYPE_ACCELEROMETER), SensorManager.SENSOR_DELAY_FASTEST, h)
            sensors = m
        }.onFailure { Report.note("Giroscopio: $it") }
    }
    private fun stopSensors() { sensors?.unregisterListener(listener); sensors = null; turnX = 0f; turnY = 0f }

    /** Llamar al cambiar de control o de ajustes. */
    fun refresh(newPad: Boolean) {
        if (newPad) { warned = false; bias.fill(0f); stopSensors(); endLight(); h.removeCallbacks(watch); h.postDelayed(watch, 1500) }
        glow.sync(); thrill.sync(); light(); gyro()
    }
    fun close() { glow.close(); thrill.close(); teacher.close(); seer.close(); tuner.close(); ears.close(); h.removeCallbacksAndMessages(null); stopSensors(); endLight(); reader.close() }

    companion object {
        private const val IDLE = 20_000L
        private const val STEP = 75L
        private val SETTLE = longArrayOf(110, 160, 300, 700, 1600)
        val COLORS = listOf(0xFFFF8A1F, 0xFFFFC928, 0xFF45C36A, 0xFF1FC7C1, 0xFF2F9BFF, 0xFF3D4BFF, 0xFF9A4DFF, 0xFFFF5CA8, 0xFFF0483E, 0xFFFFFFFF, 0xFFB6FF2E, 0xFF2EFF9A, 0xFF8FD3FF, 0xFFC9A0FF, 0xFFFF3DDC, 0xFFFF9E80).map { it.toInt() }
    }
}
