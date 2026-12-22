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
import com.lalocf.padcursor.core.LightEffect
import com.lalocf.padcursor.core.LightMode
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.core.VibMotor
import com.lalocf.padcursor.core.VibStyle
import kotlin.math.abs
import kotlin.math.sin

/** Vibración del mando, con la fuerza, el estilo y el motor que se elijan. */
object Rumble {
    private var lastError = 0L
    fun play(ctx: Context, f: Feel, force: Boolean = false) {
        if (!force && (!Prefs.vibrate || !Prefs.feel(f) || Pad.saving)) return
        val base = (f.ms * Prefs.vibLength).toLong().coerceAtLeast(8)
        val amp = (Prefs.vibPower * f.force * 255).toInt().coerceIn(1, 255)
        val effect = when (Prefs.vibStyle) {
            VibStyle.CRISP -> VibrationEffect.createOneShot(base, amp)
            VibStyle.SOFT -> VibrationEffect.createWaveform(longArrayOf(base / 2 + 4, base, base / 2 + 4), intArrayOf((amp * 0.35f).toInt().coerceAtLeast(1), (amp * 0.6f).toInt().coerceAtLeast(1), (amp * 0.3f).toInt().coerceAtLeast(1)), -1)
            VibStyle.DOUBLE -> VibrationEffect.createWaveform(longArrayOf(0, base, 55, base), intArrayOf(0, amp, 0, amp), -1)
            VibStyle.PULSE -> VibrationEffect.createWaveform(longArrayOf(base, base, base), intArrayOf((amp * 0.4f).toInt().coerceAtLeast(1), (amp * 0.7f).toInt().coerceAtLeast(1), amp), -1)
        }
        runCatching {
            val m = Pad.device?.vibratorManager; val ids = m?.vibratorIds ?: IntArray(0)
            if (m != null && ids.isNotEmpty()) {
                // El primer motor es el pesado (grave) y el segundo el ligero (agudo).
                if (ids.size > 1 && Prefs.vibMotor != VibMotor.BOTH) m.vibrate(CombinedVibration.startParallel().addVibrator(if (Prefs.vibMotor == VibMotor.HEAVY) ids[0] else ids[1], effect).combine())
                else m.vibrate(CombinedVibration.createParallel(effect))
            } else if (Prefs.vibPhone) phone(ctx)?.vibrate(VibrationEffect.createOneShot(base.coerceAtMost(40), amp))
        }.onFailure { if (SystemClock.uptimeMillis() - lastError > 60_000) { lastError = SystemClock.uptimeMillis(); Report.note("Vibración: $it") } }
    }
    private fun phone(ctx: Context): Vibrator? = ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator?.takeIf { it.hasVibrator() }
}

/** Luz, batería y giroscopio del mando. */
class PadExtras(private val s: PadService) {
    private val h = Handler(Looper.getMainLooper())

    // ---- Luz
    private var session: LightsManager.LightsSession? = null
    private var sessionFor = -1
    private var sent = 1; private var sentPlayer = -1
    private var flashAt = 0L
    private var lastUse = SystemClock.uptimeMillis()
    private val tick = Runnable { light() }

    fun used() { val now = SystemClock.uptimeMillis(); val asleep = now - lastUse > IDLE; lastUse = now; if (asleep) light() }
    fun clicked() { if (Prefs.lightEffect == LightEffect.CLICK) { flashAt = SystemClock.uptimeMillis(); light() } }

    /** Color que debería tener la luz ahora mismo. */
    private fun wanted(now: Long): Int {
        val base = when (Prefs.lightMode) {
            LightMode.CURSOR -> Prefs.color
            LightMode.FIXED -> Prefs.lightColor
            LightMode.BATTERY -> if (Pad.battery < 0) Prefs.color else Color.HSVToColor(floatArrayOf(4f + 126f * Pad.battery.coerceIn(0f, 1f), 0.95f, 1f))
            LightMode.OFF, LightMode.SYSTEM -> return Color.BLACK
        }
        var c = base; var k = Prefs.lightPower
        if (Pad.saving) k = minOf(k, if (now - lastUse > IDLE) 0f else 0.12f)
        else when (Prefs.lightEffect) {
            LightEffect.BREATH -> k *= 0.55f + 0.45f * sin(now / 900.0).toFloat()
            LightEffect.RAINBOW -> c = Color.HSVToColor(floatArrayOf((now / 28f) % 360f, 1f, 1f))
            LightEffect.CLICK -> { val f = (1f - (now - flashAt) / 260f).coerceIn(0f, 1f); k = k * 0.35f + (1f - k * 0.35f) * f }
            LightEffect.STILL -> {}
        }
        // Los LED se ven lavados con colores claros: se satura un poco.
        val hsv = FloatArray(3); Color.colorToHSV(c, hsv); if (hsv[1] > 0.15f) hsv[1] = (hsv[1] * 1.25f).coerceAtMost(1f); hsv[2] = 1f
        c = Color.HSVToColor(hsv); k = k.coerceIn(0f, 1f)
        return Color.rgb((Color.red(c) * k).toInt(), (Color.green(c) * k).toInt(), (Color.blue(c) * k).toInt())
    }

    fun light() {
        h.removeCallbacks(tick)
        val d = Pad.device
        if (d == null || Prefs.lightMode == LightMode.SYSTEM || (!Pad.hasLight && !Pad.hasPlayers)) { endLight(); return }
        val now = SystemClock.uptimeMillis()
        runCatching {
            if (sessionFor != d.id || session == null) { endLight(); session = d.lightsManager.openSession(); sessionFor = d.id }
            val c = wanted(now)
            if (c != sent || Prefs.player != sentPlayer) {
                val r = LightsRequest.Builder(); var any = false
                for (l in d.lightsManager.lights) when {
                    l.hasRgbControl() -> { r.addLight(l, LightState.Builder().setColor(c or 0xFF000000.toInt()).build()); any = true }
                    l.type == Light.LIGHT_TYPE_PLAYER_ID && Prefs.player != sentPlayer -> { r.addLight(l, LightState.Builder().setPlayerId(Prefs.player).build()); any = true }
                }
                if (any) session!!.requestLights(r.build())
                sent = c; sentPlayer = Prefs.player
                if (Pad.hasLight) { Pad.lightNow = shown(c); Pad.notifyChange() }
            }
        }.onFailure { Report.note("Luz: $it"); endLight(); return }
        val moving = !Pad.saving && Pad.hasLight && Prefs.lightMode != LightMode.OFF && (Prefs.lightEffect == LightEffect.BREATH || Prefs.lightEffect == LightEffect.RAINBOW || (Prefs.lightEffect == LightEffect.CLICK && now - flashAt < 300))
        if (moving) h.postDelayed(tick, 90) else if (Pad.saving && now - lastUse <= IDLE) h.postDelayed(tick, IDLE + 200)
    }
    /** Para el dibujo: el tono de la luz, sin que se vea café cuando está baja. */
    private fun shown(c: Int): Int { val h = FloatArray(3); Color.colorToHSV(c, h); if (h[2] < 0.03f) return Color.BLACK; h[2] = 0.72f + 0.28f * h[2]; return Color.HSVToColor(h) }
    private fun endLight() { runCatching { session?.close() }; session = null; sessionFor = -1; sent = 1; sentPlayer = -1; Pad.lightNow = 0 }

    fun nextColor(): Int {
        val i = COLORS.indexOf(Prefs.lightColor)
        val c = COLORS[(i + 1) % COLORS.size]
        Prefs.lightMode = LightMode.FIXED; Prefs.lightColor = c
        return c
    }

    // ---- Batería
    private var warned = false
    private val watch = object : Runnable { override fun run() { battery(); h.postDelayed(this, 60_000) } }
    private fun battery() {
        val was = Pad.battery; val wasSaving = Pad.saving; val wasCharging = Pad.charging
        Pad.readBattery()
        if (was != Pad.battery || wasCharging != Pad.charging) { Pad.notifyChange(); light(); s.stateChanged() }
        if (wasSaving != Pad.saving) gyro()
        if (Pad.charging || Pad.battery > 0.2f) warned = false
        else if (Pad.battery in 0f..0.15f && !warned && Prefs.batteryAlert) {
            warned = true; s.toast("Batería del control: ${Pad.batteryText}", R.drawable.ic_battery_low); Rumble.play(s, Feel.ALERT)
        }
    }

    // ---- Giroscopio
    private var sensors: SensorManager? = null
    /** Movimiento acumulado desde el último cuadro, en radianes. */
    var turnX = 0f; var turnY = 0f
    private val gyroListener = object : SensorEventListener {
        private var last = 0L
        override fun onAccuracyChanged(x: Sensor?, a: Int) {}
        override fun onSensorChanged(e: SensorEvent) {
            val dt = if (last == 0L) 0f else ((e.timestamp - last) / 1e9f).coerceIn(0f, 0.05f); last = e.timestamp
            // Eje Y: girar a los lados. Eje X: inclinar arriba y abajo. El temblor de la mano se ignora.
            val yaw = -e.values[1]; val pitch = -e.values[0]
            if (abs(yaw) + abs(pitch) < 0.045f) return
            turnX += yaw * dt * (if (Prefs.gyroFlipX) -1 else 1); turnY += pitch * dt * (if (Prefs.gyroFlipY) -1 else 1)
            s.tilted()
        }
    }
    var gyroHeld = false; set(v) { if (field != v) { field = v; gyro() } }
    fun gyro() {
        val want = s.active && Pad.hasGyro && !Pad.saving && (Prefs.gyro == com.lalocf.padcursor.core.GyroUse.ALWAYS || (gyroHeld && Prefs.gyro != com.lalocf.padcursor.core.GyroUse.OFF))
        if (!want) { sensors?.unregisterListener(gyroListener); sensors = null; turnX = 0f; turnY = 0f; return }
        if (sensors != null) return
        runCatching {
            val m = Pad.device!!.sensorManager
            m.registerListener(gyroListener, m.getDefaultSensor(Sensor.TYPE_GYROSCOPE), SensorManager.SENSOR_DELAY_GAME, h); sensors = m
        }.onFailure { Report.note("Giroscopio: $it") }
    }

    /** Llamar al cambiar de control o de ajustes. */
    fun refresh(newPad: Boolean) {
        if (newPad) { warned = false; sensors?.unregisterListener(gyroListener); sensors = null; endLight(); h.removeCallbacks(watch); if (Pad.connected) h.postDelayed(watch, 1500) }
        light(); gyro()
    }
    fun close() { h.removeCallbacksAndMessages(null); sensors?.unregisterListener(gyroListener); sensors = null; endLight() }

    companion object {
        private const val IDLE = 20_000L
        val COLORS = listOf(0xFFFF8A1F, 0xFFFFC928, 0xFF45C36A, 0xFF1FC7C1, 0xFF2F9BFF, 0xFF7C74FF, 0xFFFF5CA8, 0xFFF0483E, 0xFFFFFFFF).map { it.toInt() }
    }
}
