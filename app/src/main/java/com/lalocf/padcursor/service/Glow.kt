package com.lalocf.padcursor.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.lalocf.padcursor.core.GlowBeat
import com.lalocf.padcursor.core.GlowHue
import com.lalocf.padcursor.core.GlowScreen
import com.lalocf.padcursor.core.GlowTap
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.core.Show
import com.lalocf.padcursor.motor.Motor
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.pow

/** Luz viva: reacciona a los botones, a la música y a los colores de la pantalla. */
class Glow(private val sv: PadService, private val redraw: () -> Unit) {
    private val h = Handler(Looper.getMainLooper())
    /** Lo que toca hacer en la app abierta. */
    var show = Show(); private set
    private var on = false

    // ---- Botones
    private var hitAt = 0L; private var hitColor = 0; private var hitMs = 260; private var turn = 0; private var shot: String? = null
    fun key(n: String, down: Boolean) {
        if (!on || training || show.tap == GlowTap.OFF || !show.takes(n)) return
        if (!down) { if (shot == n) { shot = null; h.removeCallbacks(again) }; return }
        strike(n)
        // Al dejar apretado el gatillo, como en una ráfaga.
        if (show.burst && (n == "RT" || n == "LT")) { shot = n; h.removeCallbacks(again); h.postDelayed(again, 260) }
    }
    private val again = object : Runnable { override fun run() { val n = shot ?: return; if (!on) { shot = null; return }; strike(n); h.postDelayed(this, max(110L, show.ms * 7L / 10)) } }
    private fun strike(n: String) { hitAt = SystemClock.uptimeMillis(); hitMs = show.ms; hitColor = when (show.hue) { GlowHue.OWN -> 0; GlowHue.KEY -> Show.colorOf(n); GlowHue.NEXT -> { turn = (turn + 47) % 360; Color.HSVToColor(floatArrayOf(turn.toFloat(), 1f, 1f)) } }; redraw() }
    /** Gatillos que llegan como eje y no como botón. */
    private var lt = false; private var rt = false
    fun triggers(l: Float, r: Float) {
        val a = if (lt) l > 0.25f else l > 0.4f; if (a != lt) { lt = a; key("LT", a) }
        val b = if (rt) r > 0.25f else r > 0.4f; if (b != rt) { rt = b; key("RT", b) }
    }
    private var hx = 0; private var hy = 0
    fun hat(x: Int, y: Int) { if (x != hx) { if (hx != 0) key(if (hx < 0) "LEFT" else "RIGHT", false); hx = x; if (x != 0) key(if (x < 0) "LEFT" else "RIGHT", true) }; if (y != hy) { if (hy != 0) key(if (hy < 0) "UP" else "DOWN", false); hy = y; if (y != 0) key(if (y < 0) "UP" else "DOWN", true) } }
    /** Hace falta ver los gatillos o la cruceta aunque los tenga el juego. */
    val needsEyes get() = on && show.tap != GlowTap.OFF

    // ---- Entrenamientos: ellos dicen qué pasa
    var training = false; private set
    private var calmTo = 0.12f; private var trainColor = 0
    /** Empieza o termina una partida; [rest] es cuánto alumbra mientras no pasa nada. */
    fun train(go: Boolean, rest: Float = 0.12f, color: Int = 0) { if (go && (!Prefs.glowTrain || !Pad.hasLight || Pad.saving)) { if (training) train(false); return }; if (training == go && calmTo == rest && trainColor == color) return; training = go; calmTo = rest; trainColor = color; hitAt = 0L; beatAt = 0L; redraw() }
    fun hit(color: Int, ms: Int) { if (!training) return; hitAt = SystemClock.uptimeMillis(); hitMs = ms; hitColor = color; redraw() }
    fun pulse(strong: Boolean) { if (!training) return; beatAt = SystemClock.uptimeMillis(); beatPower = if (strong) 0.5f else 0.28f; redraw() }

    // ---- Música
    private var beatAt = 0L; private var beatPower = 1f; private var step = 0; private var heardAt = 0L
    private var low = 0f; private var mid = 0f; private var high = 0f; private var listening = false; private var deaf: String? = null
    /** Por qué no se pudo oír, para decirlo en la app. */
    val problem get() = deaf
    /** Golpes por minuto que se van midiendo de lo que suena. */
    var tempo = 0; private set
    private val gaps = ArrayDeque<Long>(); private var deafAt = -99_999L; private val ops = Executors.newSingleThreadExecutor()
    private fun ear(want: Boolean) {
        if (want == listening) return; listening = want
        // Android tarda un momento en abrir y cerrar esto: se hace aparte para no trabar el cursor.
        if (!want) { gaps.clear(); tempo = 0; low = 0f; mid = 0f; high = 0f; ops.execute { Motor.hear(null) }; return }
        ops.execute { val r = Motor.hear { a, b, c, hit -> h.post { heard(a / 255f, b / 255f, c / 255f, hit) } }; h.post { if (deaf != r || r == null) Report.note("Oír la música para la luz: ${r ?: "listo"}"); deaf = r; if (r != null) { listening = false; deafAt = SystemClock.uptimeMillis() }; sv.stateChanged() } }
    }
    private fun heard(a: Float, b: Float, c: Float, hit: Boolean) {
        if (!listening) return; heardAt = SystemClock.uptimeMillis(); low = max(a, low * 0.8f); mid = max(b, mid * 0.8f); high = max(c, high * 0.75f)
        if (hit) { val was = beatAt; bang(); val g = beatAt - was; if (g in 220..1500) { gaps.addLast(g); while (gaps.size > 12) gaps.removeFirst(); if (gaps.size >= 6) { var m = gaps.sorted()[gaps.size / 2]; while (m > 1000) m /= 2; while (m < 333) m *= 2; tempo = (60_000 / m).toInt() } } }
        if (hit || !h.hasCallbacks(paint)) h.post(paint)
    }
    private val paint = Runnable { redraw() }
    private fun bang() { beatAt = SystemClock.uptimeMillis(); beatPower = 1f; step++ }
    /** Con un ritmo fijo, sin oír nada. */
    private val clock = object : Runnable { override fun run() { val b = show.bpm; if (!on || show.beat == GlowBeat.OFF || b == 0) return; low = 1f; mid = 0.6f; high = if (step % 2 == 0) 0.4f else 1f; heardAt = SystemClock.uptimeMillis(); bang(); redraw(); val every = 60_000.0 / b; val n = Math.floor((heardAt - zero) / every) + 1; h.postAtTime(this, (zero + n * every).toLong()) } }

    // ---- Pantalla
    private var watching = false; private var shooting = false; private var tint = 0; private var bright = 0f; private val now3 = FloatArray(3); private var nowB = 0f; private var tintAt = 0L; private var bad = 0
    private val worker by lazy { Executors.newSingleThreadExecutor() }
    private fun eyes(want: Boolean) { if (want == watching) return; watching = want; h.removeCallbacks(look); bad = 0; if (want) { Report.note("La luz toma el color de la pantalla"); look.run() } else { tint = 0; nowB = 0f } }
    private val look = object : Runnable { override fun run() { if (!watching) return; h.postDelayed(this, if (sv.cool) 900 else 380); shoot() } }
    private fun shoot() {
        val s = sv.stage ?: return; if (shooting) return; shooting = true
        try {
            sv.takeScreenshot(s.display.displayId, worker, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(r: AccessibilityService.ScreenshotResult) {
                    val b = r.hardwareBuffer; val got = runCatching { val hw = Bitmap.wrapHardwareBuffer(b, r.colorSpace)!!; val m = hw.copy(Bitmap.Config.ARGB_8888, false); hw.recycle(); average(m).also { m.recycle() } }.getOrNull(); b.close()
                    h.post { shooting = false; bad = 0; if (got != null && watching) { tint = got.first; bright = got.second; if (tintAt == 0L || nowB == 0f && now3.all { it == 0f }) take(1f); redraw() } }
                }
                override fun onFailure(code: Int) { h.post { shooting = false; if (code != AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT && ++bad == 4) Report.note("Color de la pantalla: error $code") } }
            })
        } catch (e: Exception) { shooting = false; if (bad++ == 0) Report.note("Color de la pantalla: $e") }
    }
    /** Color que más pesa en la imagen y qué tan clara está, sin contar las franjas negras. */
    private fun average(m: Bitmap): Pair<Int, Float> {
        var r = 0f; var g = 0f; var b = 0f; var w = 0f; var lum = 0f; var n = 0; val v = FloatArray(3); val nx = 30; val ny = 20
        for (j in 0 until ny) for (i in 0 until nx) {
            val c = m.getPixel((m.width * (i + 0.5f) / nx).toInt(), (m.height * (j + 0.5f) / ny).toInt()); Color.colorToHSV(c, v); if (v[2] < 0.045f) continue
            val k = (0.12f + v[1]) * v[2]; r += Color.red(c) * k; g += Color.green(c) * k; b += Color.blue(c) * k; w += k; lum += v[2]; n++
        }
        if (n < nx * ny / 40) return Color.BLACK to 0f
        Color.colorToHSV(Color.rgb((r / w).toInt().coerceIn(0, 255), (g / w).toInt().coerceIn(0, 255), (b / w).toInt().coerceIn(0, 255)), v)
        // En un foco los tonos apagados se ven blancos: se avivan un poco.
        v[1] = if (v[1] < 0.1f) v[1] else (v[1] * 1.6f + 0.1f).coerceAtMost(1f); v[2] = 1f; return Color.HSVToColor(v) to (lum / n) * (0.35f + 0.65f * n / (nx * ny))
    }
    private fun take(k: Float) { now3[0] += (Color.red(tint) - now3[0]) * k; now3[1] += (Color.green(tint) - now3[1]) * k; now3[2] += (Color.blue(tint) - now3[2]) * k; nowB += (bright - nowB) * k }

    // ---- Lo que sale
    val color get() = outColor; val gain get() = outGain
    private var outColor = 0; private var outGain = 0f
    /** Hay algo moviéndose: hay que seguir pintando. */
    fun busy(now: Long) = (now - hitAt < hitMs + 90) || (training && now - beatAt < 420) || on && !training && (show.beat != GlowBeat.OFF && now - heardAt < 900 || watching && tint != 0)
    /** Toma el color y el brillo de siempre y les suma lo que esté pasando. */
    fun mix(now: Long, base: Int, now0: Float, power: Float) {
        var c = base; var k = now0; outColor = c; outGain = k; if (!on && !training) return
        val since = now - beatAt; val f = if (since < 0) 0f else (1f - since / 380f).coerceIn(0f, 1f).pow(1.4f)
        if (training) { if (trainColor != 0) c = trainColor; k = power * (calmTo + beatPower * f * (1f - calmTo)) }
        else {
            if (watching && nowB >= 0f && tintAt >= 0L) { take(if (now - tintAt > 200) 0.5f else 0.2f); tintAt = now; if (tint != 0) { c = Color.rgb(now3[0].toInt().coerceIn(0, 255), now3[1].toInt().coerceIn(0, 255), now3[2].toInt().coerceIn(0, 255)); k = power * (nowB.pow(0.8f) * 1.15f).coerceIn(0f, 1f) } }
            if (show.beat != GlowBeat.OFF && now - heardAt < 2500) { if (k <= 0f && !(watching && tint != 0)) k = power }
            if (show.beat != GlowBeat.OFF && now - heardAt < 2500) when (show.beat) {
                GlowBeat.PULSE -> k *= 0.16f + 0.84f * f
                GlowBeat.COLORS -> { c = PARTY[step % PARTY.size]; k *= 0.4f + 0.6f * f }
                GlowBeat.LEVEL -> k *= 0.06f + 0.94f * max(low, mid * 0.6f).pow(1.3f)
                GlowBeat.SPLIT -> { val top = maxOf(low, mid, high, 0.2f); c = Color.rgb((255 * low / top).toInt(), (190 * mid / top).toInt(), (255 * high / top).toInt()); k *= 0.12f + 0.88f * max(low, high * 0.8f) }
                else -> {}
            }
        }
        val e = now - hitAt; val x = if (e < 0) 0f else (1f - e / hitMs.toFloat()).coerceIn(0f, 1f); val tap = if (training) (if (calmTo == 0f) GlowTap.DARK else GlowTap.FLASH) else show.tap
        when (tap) {
            GlowTap.FLASH -> { if (!training) k *= 0.42f; if (x > 0f) { if (hitColor != 0) c = hitColor; k += (power - k) * x.pow(0.7f) } }
            GlowTap.BLINK -> if (x > 0f) { val t = 1f - x; k *= if (t < 0.38f) 0f else ((t - 0.38f) / 0.62f).pow(1.5f) }
            GlowTap.DARK -> { if (x > 0f && hitColor != 0) c = hitColor; k = max(if (training) k else 0f, power * x.pow(0.8f)) }
            GlowTap.OFF -> {}
        }
        outColor = c; outGain = k
    }

    /** Se revisa al cambiar de app, de control o de ajustes. */
    fun sync() {
        val app = Prefs.glowApp(sv.foreground); val s = app ?: Prefs.show; val ok = Pad.connected && Pad.hasLight && !Pad.saving && !Prefs.paused && (app != null || !Prefs.glowGames || sv.inGame || sv.touching)
        val was = show; show = if (ok) s else Show(); on = !show.idle
        if (!on) { h.removeCallbacks(again); shot = null }
        val beat = on && show.beat != GlowBeat.OFF
        ear(beat && show.bpm == 0 && Motor.ready && awake && (listening || SystemClock.uptimeMillis() - deafAt > 30_000))
        if (beat && show.bpm > 0) { if (was.bpm != show.bpm || !h.hasCallbacks(clock)) { h.removeCallbacks(clock); h.post(clock) } } else h.removeCallbacks(clock)
        eyes(on && awake && (show.screen == GlowScreen.ON || show.screen == GlowScreen.FILM && sv.film.on))
        if (was != show) redraw()
    }
    /** Con la pantalla apagada no hay nada que oír ni que ver. */
    var awake = true; set(v) { if (field != v) { field = v; sync() } }
    /** Se perdió el modo avanzado. */
    fun lost() { listening = false; deafAt = -99_999L }
    fun close() { if (listening) ear(false); ops.shutdown(); watching = false; h.removeCallbacksAndMessages(null) }

    companion object {
        /** Momento de un golpe marcado a mano: de ahí se cuentan los demás. */
        var zero = 0L
        val PARTY = intArrayOf(0xFFFF2A3D.toInt(), 0xFF20E060.toInt(), 0xFFB040FF.toInt(), 0xFFFFC020.toInt(), 0xFF20A0FF.toInt(), 0xFFFF50A0.toInt())
    }
}
