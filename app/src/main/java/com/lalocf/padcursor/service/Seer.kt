package com.lalocf.padcursor.service

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.lalocf.padcursor.core.Buzz
import com.lalocf.padcursor.core.LifeWatch
import com.lalocf.padcursor.core.Night
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PanelItem
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.core.Sight
import com.lalocf.padcursor.motor.Motor
import java.util.concurrent.Executors

/** Siente lo que se ve: la vida que baja, la pantalla que se pone roja, un destello. Solo mira mientras ese juego está abierto. */
class Seer(private val sv: PadService) {
    private val h = Handler(Looper.getMainLooper()); private val ops = Executors.newSingleThreadExecutor(); private var key = ""; private var failedAt = -99_999L; private var closed = false
    private var now: Sight? = null; private var watches: List<LifeWatch> = emptyList(); private var frameAt = 0L
    /** Cuadros por segundo que de verdad salen en la pantalla; -1 si no se está midiendo. */
    var fps = -1f; private set
    var problem: String? = null; private set
    /** Mientras se marca la barra hay que poder mirar aunque el juego todavía no tenga nada. */
    var marking = false; set(v) { field = v; sync() }
    /** La vida que se ve, de 0 a 1, o -1. */
    val life get() = watches.firstOrNull { it.now >= 0f }?.now ?: -1f
    fun sync() {
        if (closed) return; val s = sv.stage; val fg = sv.foreground; val wide = s != null && s.w > s.h; val g = Prefs.sightApp(fg)?.takeIf { !it.idle && Pad.connected }; val game = sv.inGame || sv.touching; val meter = game && Prefs.gamePanel && Prefs.panelItem(PanelItem.FPS)
        val go = s != null && sv.extras.lit && Motor.ready && !Prefs.paused && (g != null || marking || meter) && SystemClock.uptimeMillis() - failedAt > 20_000; val bars = if (go && g != null) g.bars.filter { it.wide == wide } else emptyList(); now = if (go) g else null
        val k = if (!go) "" else "${s!!.display.displayId}|${s.w}x${s.h}|$marking|${bars.joinToString(";") { it.line }}"; if (k == key) return; key = k; watches = bars.map { LifeWatch(it) }; fps = -1f; red = -1f; lum = -1f
        if (k.isEmpty()) { ops.execute { Motor.see(0, 0, 0, FloatArray(0), IntArray(0), null) }; h.removeCallbacks(heart); return }
        val long = if (bars.isNotEmpty() || marking) 1000f else 400f; val q = long / maxOf(s!!.w, s.h); val cw = (s.w * q).toInt() / 2 * 2; val ch = (s.h * q).toInt() / 2 * 2; val zones = FloatArray(bars.size * 4) { val b = bars[it / 4]; when (it % 4) { 0 -> b.l; 1 -> b.t; 2 -> b.r; else -> b.b } }; val d = s.display.displayId
        ops.execute { val r = Motor.see(d, cw, ch, zones, IntArray(bars.size) { bars[it].color }) { f -> h.post { if (key == k) frame(f) } }; h.post { problem = r; if (r != null) { Report.note("Mirar la pantalla: $r"); failedAt = SystemClock.uptimeMillis(); key = "" } else Report.note("Mirando la pantalla en ${cw}x$ch, ${bars.size} barras") } }
    }
    private var red = -1f; private var redWas = 0f; private var lum = -1f; private var lumWas = 0f; private var struckAt = 0L; private var tell = 0L
    private fun strike(size: Float, t: Long, why: String) { if (t - struckAt < 220) return; struckAt = t; val g = now ?: return; sv.extras.thrill.struck(size, g.power); if (!g.lamp) sv.extras.alarm(0xFFFF1E1E.toInt(), 260); if (t - tell > 1500) { tell = t; Report.note("Se vio: $why ${(size * 100).toInt()}%") } }
    /** Android solo manda imagen cuando algo cambia: si todo se queda quieto, la última se vuelve a contar para no dejar un golpe a medias. */
    private var held: FloatArray? = null; private var times = 0; private val echo = Runnable { held?.let { look(it) } }
    private fun frame(f: FloatArray) { held = f; times = 0; look(f) }
    private fun look(f: FloatArray) {
        h.removeCallbacks(echo); if (watches.isNotEmpty() && times++ < 4) h.postDelayed(echo, 70)
        val t = SystemClock.uptimeMillis(); frameAt = t; fps = f[0]; val g = now ?: return
        watches.forEachIndexed { i, w -> val n = w.feed(f.getOrElse(3 + i) { 0f }, t) ?: return@forEachIndexed
            when (n.what) { LifeWatch.What.HIT -> if (g.hit) strike((n.size * 2.2f).coerceIn(0.12f, 1f), t, "bajó la vida a ${(w.now * 100).toInt()}%,"); LifeWatch.What.DEAD -> if (g.hit) { struckAt = t; sv.extras.thrill.play(Buzz.of("_trueno")!!, g.power * Night.feel); Report.note("Se vio: se acabó la vida") }; LifeWatch.What.HEAL -> if (g.heal && n.size > 0.04f && t - struckAt > 400) sv.extras.thrill.play(Buzz.of("_alivio")!!, (0.35f + n.size).coerceAtMost(0.8f) * g.power * Night.feel) }; lampTo = 0L }
        if (watches.isNotEmpty()) { val l = life; if (g.lamp && l >= 0f && t > lampTo) { lampTo = t + 1500; sv.extras.alarm(lifeColor(l), 2600) }; if (g.beat && l in 0.015f..g.low) { if (!beating) { beating = true; h.post(heart) } } else beating = false }
        // Lo normal del juego se va aprendiendo despacio; cuenta el brinco, no que el juego sea rojo.
        if (red < 0f) { red = f[1]; lum = f[2] }; if (g.red && f[1] - red > 0.075f && f[1] >= redWas + 0.02f) strike(((f[1] - red) * 2.6f).coerceIn(0.25f, 1f), t, "pantalla roja"); if (g.flash && f[2] - lumWas > 0.2f && f[2] - lum > 0.2f) strike((f[2] - lum).coerceIn(0.4f, 1f), t, "destello")
        red += (f[1] - red) * 0.03f; lum += (f[2] - lum) * 0.05f; redWas = f[1]; lumWas = f[2]
    }
    private var lampTo = 0L; private var beating = false
    /** Con poca vida, el corazón: entre menos queda, más rápido. */
    private val heart = object : Runnable { override fun run() { h.removeCallbacks(this); val g = now; val l = life; val t = SystemClock.uptimeMillis(); if (!beating || g == null || l !in 0.015f..g.low || t - frameAt > 4000) { beating = false; return }; val k = l / g.low; if (t - struckAt > 300) sv.extras.thrill.play(Buzz.of("_latido")!!.copy(ms = (560 + 260 * k).toInt()), (0.75f - 0.3f * k) * g.power * Night.feel); h.postDelayed(this, (720 + 560 * k).toLong()) } }
    fun lost() { key = ""; failedAt = -99_999L; now = null; watches = emptyList(); fps = -1f }
    fun close() { if (closed) return; closed = true; h.removeCallbacksAndMessages(null); if (key.isNotEmpty()) ops.execute { Motor.see(0, 0, 0, FloatArray(0), IntArray(0), null) }; ops.shutdown() }
    companion object { fun lifeColor(l: Float) = if (l > 0.55f) mixed(0xFFFFC400.toInt(), 0xFF18E04A.toInt(), (l - 0.55f) / 0.45f) else mixed(0xFFFF1010.toInt(), 0xFFFFC400.toInt(), (l / 0.55f)); private fun mixed(a: Int, b: Int, t: Float): Int { fun c(s: Int) = ((a shr s and 255) + ((b shr s and 255) - (a shr s and 255)) * t.coerceIn(0f, 1f)).toInt()
    return (0xFF shl 24) or (c(16) shl 16) or (c(8) shl 8) or c(0) } }
}
