package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.KeyEvent
import android.view.MotionEvent
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.service.Rumble
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Pruebas de disparo, cada una entrena algo distinto. */
enum class AimMode(val title: String, val note: String) {
    GRID("Blancos", "Siempre hay tres. Tírales lo más rápido que puedas."), FLY("Al vuelo", "Los blancos cruzan la pantalla. Adelántate."), QUICK("Reflejos", "Sale uno y se encoge. Tírale antes de que se vaya."),
    TRACK("Seguir", "No sueltes al que se mueve: mantén la mira encima."), WAVE("Invasión", "Vienen hacia ti y cada vez son más. Tienes tres vidas.")
}
enum class AimLevel(val title: String, val size: Float, val pace: Float) { EASY("Fácil", 1.35f, 0.65f), NORMAL("Normal", 1f, 1f), HARD("Difícil", 0.72f, 1.45f), PRO("Locura", 0.52f, 2f) }

/** Entrenar la puntería con el joystick, como en un juego de disparos. También con teclado, ratón o el dedo. */
@SuppressLint("ViewConstructor")
class AimView(ctx: Context, pal: Pal, roof: Int, low: Int, goal: com.lalocf.padcursor.core.Daily.Goal?, onExit: () -> Unit) : TrainView(ctx, pal, roof, low, "Entrenar puntería", goal, onExit) {
    override val rest get() = if (mode == AimMode.TRACK) 0.15f else 0f
    private class Target(var x: Float, var y: Float, val r: Float, var vx: Float = 0f, var vy: Float = 0f, var born: Long, var life: Long = 0L, val kind: Int = 0) { var hp = 1; var z = 0f }
    private class Bit(var x: Float, var y: Float, val vx: Float, val vy: Float, val at: Long, val color: Int, val size: Float)
    private class Pop(val x: Float, val y: Float, val at: Long, val text: String, val color: Int)
    private var mode = AimMode.values()[saved("a_mode", 0).coerceIn(0, 4)]; private var level = AimLevel.values()[saved("a_level", 1).coerceIn(0, 3)]; private var secs = saved("a_secs", 60).let { if (it in LENGTHS) it else 60 }
    private var sens = saved("a_sens", 100); private var left = saved("a_left", 0) == 1; private var flip = saved("a_flip", 0) == 1; private var assist = saved("a_assist", 1) == 1
    override val opts get() = listOf(
        Opt("Prueba", { mode.title }) { mode = around(AimMode.values().toList(), mode, it); Prefs.setOption("a_mode", mode.ordinal) },
        Opt("Dificultad", { level.title }) { level = around(AimLevel.values().toList(), level, it); Prefs.setOption("a_level", level.ordinal) },
        Opt("Duración", { lengthText(secs) }) { secs = around(LENGTHS, secs, it); Prefs.setOption("a_secs", secs) },
        Opt("Sensibilidad", { "$sens%" }) { sens = (sens + it * 10).coerceIn(30, 300); Prefs.setOption("a_sens", sens) },
        Opt("Ayuda para apuntar", { if (assist) "Sí" else "No" }) { assist = !assist; Prefs.setOption("a_assist", if (assist) 1 else 0) },
        Opt("Apuntar con", { if (left) "Joystick izquierdo" else "Joystick derecho" }) { left = !left; Prefs.setOption("a_left", if (left) 1 else 0) },
        Opt("Arriba y abajo", { if (flip) "Invertido" else "Normal" }) { flip = !flip; Prefs.setOption("a_flip", if (flip) 1 else 0) },
    )
    private val rnd = Random(System.nanoTime()); private val targets = ArrayList<Target>(); private val bits = ArrayList<Bit>(); private val pops = ArrayList<Pop>(); private val path = Path()
    private var x = 0f; private var y = 0f; private var t0 = 0L; private var end = 0L; private var points = 0; private var shots = 0; private var hits = 0; private var gone = 0; private var streak = 0; private var best = 0; private var hearts = 3; private var nextAt = 0L; private var reactSum = 0L; private var fastest = 9999L; private var center = 0
    private var fine = false; private var firing = false; private var kick = 0f; private var shotAt = 0L; private var hurtAt = 0L; private var held = 0f; private var streakT = 0f; private var bestT = 0f; private var phase = 0f; private var level2 = 1f; private val keys = HashSet<String>()
    private val dark = Pal(true, pal.accent, Prefs.backdrop); private val red = 0xFFFF5C5C.toInt()
    private val u get() = minOf(width, height - roof - low).toFloat(); private val y0 get() = roof + 44 * d; private val y1 get() = (height - low).toFloat() - 6 * d

    override fun begin(now: Long) {
        targets.clear(); bits.clear(); pops.clear(); x = width / 2f; y = (y0 + y1) / 2; t0 = now + 1900; end = t0 + secs * 1000L; points = 0; shots = 0; hits = 0; gone = 0; streak = 0; best = 0; hearts = 3; nextAt = t0; reactSum = 0; fastest = 9999; center = 0; fine = false; firing = false; held = 0f; streakT = 0f; bestT = 0f; phase = rnd.nextFloat() * 50; keys.clear(); level2 = 1f; hurtAt = 0L
    }
    override fun shift(ms: Long) { t0 += ms; end += ms; nextAt += ms; shotAt += ms; hurtAt += ms; for (t in targets) t.born += ms }
    override fun input(n: String, on: Boolean, at: Long) {
        when (n) {
            "RT", "A", "RB", "R3", "K:${KeyEvent.KEYCODE_SPACE}", "K:${KeyEvent.KEYCODE_ENTER}" -> { firing = on; if (on) shoot(at) }
            "LT", "LB", "K:${KeyEvent.KEYCODE_SHIFT_LEFT}" -> fine = on
            "LEFT", "K:${KeyEvent.KEYCODE_A}" -> hold("L", on); "RIGHT", "K:${KeyEvent.KEYCODE_D}" -> hold("R", on); "UP", "K:${KeyEvent.KEYCODE_W}" -> hold("U", on); "DOWN", "K:${KeyEvent.KEYCODE_S}" -> hold("D", on)
        }
    }
    private fun hold(k: String, on: Boolean) { if (on) keys.add(k) else keys.remove(k) }
    override fun touch(e: MotionEvent) { x = e.x; y = e.y.coerceIn(y0, y1); if (e.actionMasked == MotionEvent.ACTION_DOWN) shoot(e.eventTime) }
    override fun onHoverEvent(e: MotionEvent): Boolean { if (stage == Stage.PLAY && e.isFromSource(android.view.InputDevice.SOURCE_MOUSE)) { x = e.x; y = e.y.coerceIn(y0, y1) }; return super.onHoverEvent(e) }

    // ---- Blancos
    private fun size() = u * 0.062f * level.size
    private fun far(a: Float, b: Float, min: Float) = targets.all { hypot(it.x - a, it.y - b) > min } && hypot(x - a, y - b) > min * 0.7f
    private fun spot(r: Float): Pair<Float, Float> { var a = 0f; var b = 0f; for (i in 0..24) { a = r * 1.4f + rnd.nextFloat() * (width - r * 2.8f); b = y0 + r * 1.4f + rnd.nextFloat() * (y1 - y0 - r * 2.8f); if (far(a, b, r * 4f)) break }; return a to b }
    private fun spawn(now: Long) {
        val r = size()
        when (mode) {
            AimMode.GRID -> while (targets.size < 3) { val (a, b) = spot(r); targets.add(Target(a, b, r, born = now)) }
            AimMode.QUICK -> if (targets.isEmpty() && now >= nextAt) { val (a, b) = spot(r); targets.add(Target(a, b, r * 1.5f, born = now, life = (1500 / level.pace.pow(0.7f)).toLong())) }
            AimMode.FLY -> if (now >= nextAt && targets.size < 6) {
                val go = rnd.nextBoolean(); val v = u * 0.42f * level.pace * (0.8f + rnd.nextFloat() * 0.6f); val b = y0 + r + (y1 - y0 - r * 2) * (0.15f + 0.6f * rnd.nextFloat()); val arc = rnd.nextFloat() < 0.5f
                targets.add(Target(if (go) -r else width + r, b, r * 1.12f, if (go) v else -v, if (arc) -u * 0.32f else (rnd.nextFloat() - 0.5f) * u * 0.2f, now, kind = if (arc) 1 else 0)); nextAt = now + (950 / level.pace.pow(0.6f)).toLong()
            }
            AimMode.TRACK -> if (targets.isEmpty()) targets.add(Target(width / 2f, (y0 + y1) / 2, r * 1.55f, born = now))
            AimMode.WAVE -> {
                level2 = 1f + (now - t0) / 45_000f
                if (now >= nextAt && targets.size < 14) { val big = rnd.nextFloat() < 0.14f; val (a, b) = spot(r * 1.6f); targets.add(Target(a, b, r * if (big) 2.1f else 1.45f, (rnd.nextFloat() - 0.5f) * u * 0.16f * level.pace, 0f, now, (5200 / (level.pace.pow(0.5f) * level2.pow(0.35f))).toLong(), if (big) 3 else 2).also { if (big) it.hp = 3 }); nextAt = now + (1350 / (level.pace.pow(0.6f) * level2)).toLong() }
            }
        }
    }
    private fun radius(t: Target, now: Long): Float { val a = ((now - t.born) / 120f).coerceIn(0f, 1f); return when (mode) { AimMode.QUICK -> t.r * (1f - ((now - t.born) / t.life.toFloat()).coerceIn(0f, 1f) * 0.75f); AimMode.WAVE -> t.r * (0.35f + 0.85f * ((now - t.born) / t.life.toFloat()).coerceIn(0f, 1f)); else -> t.r } * (0.5f + 0.5f * a) }
    private fun shoot(at: Long) {
        val now = android.os.SystemClock.uptimeMillis(); if (now < t0 || mode == AimMode.TRACK) return
        shots++; shotAt = now; kick = 1f; glow?.hit(0xFFFFE2A8.toInt(), 170); fx.play(Fx.S.SHOT, 0.5f, 0.94f + rnd.nextFloat() * 0.12f); val t = targets.filter { hypot(it.x - x, it.y - y) <= radius(it, now) + 3 * d }.minByOrNull { hypot(it.x - x, it.y - y) }
        if (t == null) { streak = 0; pops.add(Pop(x, y, now, "", dark.soft)); return }
        hits++; streak++; best = maxOf(best, streak); val mid = hypot(t.x - x, t.y - y) < radius(t, now) * 0.36f; if (mid) center++; fx.play(if (mid) Fx.S.CENTER else Fx.S.BOOM, 0.7f, 1f + minOf(streak, 20) * 0.015f); if (--t.hp > 0) { burst(x, y, now, 5, red); pops.add(Pop(t.x, t.y - t.r, now, "${t.hp}", dark.ink)); return }
        val took = (at - t.born).coerceAtLeast(1); reactSum += took; fastest = minOf(fastest, took); val times = 1 + (streak / 10).coerceAtMost(4); val p0 = ((if (mid) 150 else 100) + if (mode == AimMode.QUICK) (100 * (1f - took / t.life.toFloat())).toInt().coerceAtLeast(0) else if (t.kind == 3) 200 else 0) * times
        points += p0; targets.remove(t); burst(t.x, t.y, now, 12, if (mid) dark.accent else 0xFF35C2FF.toInt()); pops.add(Pop(t.x, t.y - t.r * 0.6f, now, "+$p0", if (mid) dark.accent else dark.ink)); if (Prefs.vibrate) Rumble.raw(if (mid) 55 else 0, 45, 38)
        if (mode == AimMode.QUICK) nextAt = now + 250 + rnd.nextLong(900)
    }
    private fun burst(a: Float, b: Float, now: Long, n: Int, col: Int) { for (i in 0 until n) { val g = rnd.nextFloat() * 2 * PI.toFloat(); val v = u * (0.2f + rnd.nextFloat() * 0.5f); bits.add(Bit(a, b, cos(g) * v, sin(g) * v, now, if (i % 3 == 0) dark.ink else col, u * (0.006f + rnd.nextFloat() * 0.008f))) }; while (bits.size > 120) bits.removeAt(0) }
    private fun lose(t: Target, now: Long) { gone++; streak = 0; if (mode == AimMode.WAVE) { hearts--; hurtAt = now; fx.play(Fx.S.OUCH); glow?.hit(0xFFFF2030.toInt(), 420); if (Prefs.vibrate) Rumble.raw(100, 60, 260); burst(t.x, t.y, now, 14, red) } }
    private fun step(now: Long, dt: Float) {
        spawn(now); val it = targets.iterator(); val lost = ArrayList<Target>()
        while (it.hasNext()) { val t = it.next()
            when (mode) {
                AimMode.FLY -> { if (t.kind == 1) t.vy += u * 0.42f * dt; t.x += t.vx * dt; t.y += t.vy * dt; if (t.y < y0 + t.r && t.vy < 0) t.vy = -t.vy * 0.6f; if (t.x < -t.r * 1.5f || t.x > width + t.r * 1.5f || t.y > y1 + t.r) { it.remove(); lost.add(t) } }
                AimMode.QUICK -> if (now - t.born > t.life) { it.remove(); lost.add(t); nextAt = now + 300 + rnd.nextLong(700) }
                AimMode.WAVE -> { t.x += t.vx * dt; if (t.x < t.r || t.x > width - t.r) { t.vx = -t.vx; t.x = t.x.coerceIn(t.r, width - t.r) }; if (now - t.born > t.life) { it.remove(); lost.add(t) } }
                AimMode.TRACK -> {
                    // Va por una curva que nunca se repite igual.
                    phase += dt * 0.62f * level.pace; val px = width / 2f + (width / 2f - t.r * 1.5f) * (0.62f * sin(phase * 1.1f) + 0.38f * sin(phase * 2.3f + 1.3f)); val py = (y0 + y1) / 2 + ((y1 - y0) / 2 - t.r * 1.5f) * (0.6f * sin(phase * 0.83f + 0.7f) + 0.4f * sin(phase * 1.9f)); t.x += (px - t.x) * (dt * 6).coerceAtMost(1f); t.y += (py - t.y) * (dt * 6).coerceAtMost(1f)
                    if (hypot(t.x - x, t.y - y) < t.r) { if (streakT == 0f) fx.play(Fx.S.HIT, 0.4f); if (now - shotAt > 120) { shotAt = now; glow?.hit(0xFF3BE35A.toInt(), 240) }; held += dt; streakT += dt; bestT = maxOf(bestT, streakT); points = (held * 100).toInt() } else streakT = 0f
                }
                else -> {}
            }
        }
        lost.forEach { lose(it, now) }
    }
    private fun move(dt: Float, now: Long) {
        var sx = sticks[if (left) 0 else 2]; var sy = sticks[if (left) 1 else 3]; val m = hypot(sx, sy); val dz = Prefs.deadzone.coerceAtMost(0.25f)
        if (m > dz) { val k = ((m - dz) / (Prefs.outer - dz).coerceAtLeast(0.2f)).coerceIn(0f, 1f).pow(1.7f) / m; sx *= k; sy *= k } else { sx = 0f; sy = 0f }
        if (flip) sy = -sy; if ("L" in keys) sx -= 0.62f; if ("R" in keys) sx += 0.62f; if ("U" in keys) sy -= 0.62f; if ("D" in keys) sy += 0.62f
        if (sx == 0f && sy == 0f) return; var v = u * 2.1f * sens / 100f * (if (fine) 0.38f else 1f)
        // La ayuda solo frena la mira cerca de un blanco: nunca apunta sola.
        if (assist && targets.any { hypot(it.x - x, it.y - y) < radius(it, now) * 1.35f }) v *= 0.55f
        x = (x + sx * v * dt).coerceIn(0f, width.toFloat()); y = (y + sy * v * dt).coerceIn(y0, y1)
    }

    // ---- Dibujo
    override val scene get() = dark.deep
    override fun frame(c: Canvas, now: Long, dt: Float) {
        move(dt, now); if (now >= t0) step(now, dt); kick = (kick - dt * 7).coerceAtLeast(0f); val w = width.toFloat(); val shake = if (now - hurtAt < 260) sin(now / 14f) * 7 * d * (1f - (now - hurtAt) / 260f) else 0f
        c.drawColor(dark.deep); c.save(); c.translate(shake, 0f); room(c, w)
        for (t in targets.sortedBy { if (mode == AimMode.WAVE) (now - it.born) / it.life.toFloat() else 0f }) if (t.kind >= 2) drone(c, t, now) else disc(c, t.x, t.y, radius(t, now), mode == AimMode.TRACK && hypot(t.x - x, t.y - y) < t.r)
        val bi = bits.iterator(); while (bi.hasNext()) { val b = bi.next(); val a = (now - b.at) / 480f; if (a >= 1f) { bi.remove(); continue }; b.x += b.vx * dt * (1f - a); b.y += b.vy * dt * (1f - a) + 60 * d * dt * a; fill(withAlpha(b.color, 1f - a)); c.drawCircle(b.x, b.y, b.size * (1f - a * 0.6f), p) }
        val pi = pops.iterator(); while (pi.hasNext()) { val o = pi.next(); val a = (now - o.at) / 620f; if (a >= 1f) { pi.remove(); continue }; if (o.text.isEmpty()) { stroke(withAlpha(o.color, 0.6f * (1f - a)), 2 * d); c.drawCircle(o.x, o.y, (5 + 12 * a) * d, p) } else text(c, o.text, o.x, o.y - 26 * d * a, 18 * d, withAlpha(o.color, 1f - a * a), Fonts.head) }
        sight(c); c.restore(); if (now - hurtAt < 260) { fill(withAlpha(red, 0.28f * (1f - (now - hurtAt) / 260f))); c.drawRect(0f, 0f, w, height.toFloat(), p) }
        hud(c, w, now); if (now < t0) { count(c, t0 - now, w / 2, y0 + (y1 - y0) * 0.3f, dark.ink); text(c, mode.note, w / 2, y0 + (y1 - y0) * 0.3f + 36 * d, minOf(16 * d, w / 26), dark.soft) }
        if (now >= end || mode == AimMode.WAVE && hearts <= 0) over(now)
    }
    /** Un cuarto con fondo, para que se sienta la distancia. */
    private fun room(c: Canvas, w: Float) {
        val cx = w / 2; val cy = (y0 + y1) / 2; val rx = w * 0.2f; val ry = (y1 - y0) * 0.2f; stroke(withAlpha(dark.part, 0.2f), 1.4f * d); for (k in 0..4) { val f = (k / 4f).pow(1.7f); c.drawRect(cx - rx - (w / 2 - rx) * f, cy - ry - ((y1 - y0) / 2 - ry) * f, cx + rx + (w / 2 - rx) * f, cy + ry + ((y1 - y0) / 2 - ry) * f, p) }
        for (sx in intArrayOf(-1, 1)) for (sy in intArrayOf(-1, 1)) c.drawLine(cx + sx * rx, cy + sy * ry, cx + sx * w / 2, cy + sy * (y1 - y0) / 2, p)
    }
    private fun disc(c: Canvas, a: Float, b: Float, r: Float, on: Boolean) { fill(withAlpha(0xFF000000.toInt(), 0.25f)); c.drawCircle(a, b + r * 0.14f, r, p); fill(if (on) dark.good else dark.accent); c.drawCircle(a, b, r, p); fill(dark.ink); c.drawCircle(a, b, r * 0.68f, p); fill(if (on) dark.good else dark.accent); c.drawCircle(a, b, r * 0.36f, p) }
    /** Bicho volador de un ojo: se pone rojo conforme se acerca. */
    private fun drone(c: Canvas, t: Target, now: Long) {
        val r = radius(t, now); val f = ((now - t.born) / t.life.toFloat()).coerceIn(0f, 1f); val body = mix(if (t.kind == 3) 0xFF8B5CF6.toInt() else 0xFF3E8BFF.toInt(), red, f * f); val bob = sin((now - t.born) / 190f) * r * 0.1f; val a = t.x; val b = t.y + bob; val flap = sin((now - t.born) / 45f) * 0.35f
        fill(withAlpha(mix(body, -1, 0.3f), 0.75f)); for (s in intArrayOf(-1, 1)) { c.save(); c.translate(a + s * r * 0.72f, b - r * 0.3f); c.rotate(s * (-24f + flap * 60)); c.drawOval(if (s > 0) 0f else -r * 0.95f, -r * 0.24f, if (s > 0) r * 0.95f else 0f, r * 0.24f, p); c.restore() }
        fill(body); c.drawRoundRect(a - r * 0.82f, b - r * 0.78f, a + r * 0.82f, b + r * 0.78f, r * 0.62f, r * 0.62f, p); fill(mix(body, 0xFF000000.toInt(), 0.25f)); path.rewind(); for (i in 0..2) { val q = a + (i - 1) * r * 0.42f; path.moveTo(q - r * 0.15f, b + r * 0.68f); path.lineTo(q, b + r * 1.02f); path.lineTo(q + r * 0.15f, b + r * 0.68f) }; c.drawPath(path, p)
        fill(-1); c.drawCircle(a, b - r * 0.06f, r * 0.42f, p); val g = hypot(x - a, y - b).coerceAtLeast(1f); fill(0xFF10163A.toInt()); c.drawCircle(a + (x - a) / g * r * 0.17f, b - r * 0.06f + (y - b) / g * r * 0.17f, r * 0.2f, p)
        if (t.hp > 1) for (i in 0 until t.hp) { fill(dark.ink); c.drawCircle(a + (i - (t.hp - 1) / 2f) * r * 0.32f, b - r * 1.05f, r * 0.09f, p) }
    }
    private fun sight(c: Canvas) {
        val r = (if (fine) 9 else 14) * d + kick * 9 * d; val l = 9 * d; for (pass in 0..1) { stroke(if (pass == 0) withAlpha(0xFF000000.toInt(), 0.55f) else dark.ink, (if (pass == 0) 5f else 2.6f) * d); c.drawLine(x - r - l, y, x - r, y, p); c.drawLine(x + r, y, x + r + l, y, p); c.drawLine(x, y - r - l, x, y - r, p); c.drawLine(x, y + r, x, y + r + l, p) }
        fill(withAlpha(0xFF000000.toInt(), 0.55f)); c.drawCircle(x, y, 4 * d, p); fill(dark.accent); c.drawCircle(x, y, 2.7f * d, p)
    }
    private fun hud(c: Canvas, w: Float, now: Long) {
        val ty = roof + 28 * d; text(c, "$points", 18 * d, ty, 22 * d, dark.ink, Fonts.head, Paint.Align.LEFT); text(c, clock(end - maxOf(now, t0)), w - 18 * d, ty, 16 * d, dark.soft, Fonts.bold, Paint.Align.RIGHT)
        if (mode == AimMode.WAVE) for (i in 0..2) { val hx = w / 2 + (i - 1) * 27 * d; val hy = ty - 7 * d; val s = 9 * d; path.rewind(); path.moveTo(hx, hy + s); path.cubicTo(hx - s * 1.5f, hy, hx - s, hy - s, hx, hy - s * 0.35f); path.cubicTo(hx + s, hy - s, hx + s * 1.5f, hy, hx, hy + s); path.close(); fill(if (i < hearts) red else dark.raised); c.drawPath(path, p) }
        else text(c, if (mode == AimMode.TRACK) "%.1f s encima".format(streakT) else if (streak >= 10) "Racha $streak, x${1 + (streak / 10).coerceAtMost(4)}" else "Racha $streak", w / 2, ty, 15 * d, if (streak >= 10 || streakT > 2) dark.accent else dark.soft, Fonts.bold)
    }
    private fun over(now: Long) {
        val key = "AIM_${mode.name}_${level.name}_$secs"; val rec = log(key, "${mode.title} ${level.title.lowercase()}, ${lengthText(secs)}", points.toFloat(), false); val rows = arrayListOf("Prueba" to "${mode.title}, ${level.title.lowercase()}"); val lived = ((minOf(now, end) - t0) / 1000).toInt().coerceAtLeast(1)
        if (mode == AimMode.TRACK) { rows.add("Tiempo encima" to "${(held / secs * 100).roundToInt()}%"); rows.add("Lo más seguido" to "%.1f s".format(bestT)) }
        else { rows.add("Puntería" to if (shots == 0) "sin tiros" else "${hits * 100 / shots}%"); rows.add("Aciertos y tiros" to "$hits de $shots"); rows.add("Justo al centro" to "$center"); rows.add("Mejor racha" to "$best"); val k = hits.coerceAtLeast(1); if (mode != AimMode.WAVE && hits > 0) { rows.add("Tardas en promedio" to "${reactSum / k} ms"); rows.add("Tu más rápido" to "$fastest ms") }; if (mode == AimMode.WAVE) rows.add("Aguantaste" to lengthText(lived).let { if (lived < 60) it else clock(lived * 1000L) + " min" }) else if (gone > 0) rows.add("Se fueron" to "$gone") }
        lag?.let { rows.add("Del control a la app" to it) }
        done(Result("%,d".format(java.util.Locale("es", "MX"), points), if (mode == AimMode.WAVE && hearts <= 0) "puntos. Te alcanzaron" else "puntos", rec, rows))
    }
    override fun art(c: Canvas, y: Float, h: Float) {
        val w = minOf(width - 36 * d, 440 * d); val x0 = (width - w) / 2; val r = RectFs(x0, y, x0 + w, y + h - 8 * d); fill(dark.deep); c.drawRoundRect(r.a, r.b, r.c, r.d, 24 * d, 24 * d, p); val cy = y + h * 0.40f; val s = h * 0.17f; val t = Target(x0 + w * 0.76f, cy, s * 1.1f, born = 0, life = 1000, kind = 2)
        if (mode == AimMode.WAVE) { val k = android.os.SystemClock.uptimeMillis(); val sx = x; val sy = this.y; x = x0 + w * 0.3f; this.y = cy; t.born = k - 700; drone(c, t, k); val q = Target(x0 + w * 0.52f, cy - s * 0.3f, s * 0.8f, born = k - 300, life = 1000, kind = 3); drone(c, q, k); x = x0 + w * 0.26f; this.y = cy; sight(c); x = sx; this.y = sy }
        else { disc(c, x0 + w * 0.26f, cy, s, false); disc(c, x0 + w * 0.5f, cy + s * 0.5f, s * 0.7f, false); disc(c, x0 + w * 0.74f, cy - s * 0.2f, s, mode == AimMode.TRACK); val sx = x; val sy = this.y; x = x0 + w * 0.74f; this.y = cy - s * 0.2f; sight(c); x = sx; this.y = sy }
        val b = Prefs.best("AIM_${mode.name}_${level.name}_$secs"); text(c, mode.note, width / 2f, y + h - 38 * d, minOf(14 * d, w / 27), dark.soft); text(c, if (b > 0f) "Tu récord: %,d".format(java.util.Locale("es", "MX"), b.toInt()) else "Tira con ${com.lalocf.padcursor.core.Pad.kind.label(com.lalocf.padcursor.core.PadButton.RT)}. Con ${com.lalocf.padcursor.core.Pad.kind.label(com.lalocf.padcursor.core.PadButton.LT)}, más despacio", width / 2f, y + h - 19 * d, minOf(14 * d, w / 27), dark.accent, Fonts.bold)
    }
    private class RectFs(val a: Float, val b: Float, val c: Float, val d: Float)
}
