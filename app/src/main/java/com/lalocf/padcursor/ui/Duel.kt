package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.view.KeyEvent
import com.lalocf.padcursor.core.Chart
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Songs
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Dos controles en la misma pantalla: a ver quién toca mejor las notas o quién le tira primero a los blancos. */
@SuppressLint("ViewConstructor")
class DuelView(ctx: Context, pal: Pal, roof: Int, low: Int, onExit: () -> Unit) : TrainView(ctx, pal, roof, low, "Reto de dos", null, onExit) {
    private enum class Game(val title: String) { BEAT("Ritmo"), SONG("Una canción"), AIM("Blancos") }
    override val players get() = 2
    private val games get() = Game.values().filter { it != Game.SONG || Songs.all.isNotEmpty() }
    private var game = Game.values()[saved("d_game", 0).coerceIn(0, 2)].takeIf { it in games } ?: Game.BEAT; private var pace = Pace.values()[saved("d_pace", 1).coerceIn(0, 3)]; private var level = AimLevel.values()[saved("d_level", 1).coerceIn(0, 3)]; private var secs = saved("d_secs", 60).let { if (it in LENGTHS) it else 60 }; private var down = saved("r_down", 0) == 1
    private var song = Songs.get(Prefs.words("song")) ?: Songs.all.firstOrNull(); private var lv = 0; private var each = saved("d_each", 0) == 1
    init { fix() }
    private fun fix() { lv = (song?.levels?.size ?: 1) - 1; song?.let { lv = saved("s_l_${it.id}", lv).coerceIn(0, lv.coerceAtLeast(0)) } }
    override val opts get() = listOfNotNull(
        Opt("Juego", { game.title }) { game = around(games, game, it); Prefs.setOption("d_game", game.ordinal) },
        if (game != Game.SONG) null else Opt("Canción", { song?.title.orEmpty().let { if (it.length > 20) it.take(19).trimEnd() + "…" else it } }) { song = around(Songs.all, song?.let { s -> Songs.get(s.id) } ?: Songs.all.first(), it); fix() },
        when (game) { Game.BEAT -> Opt("Dificultad", { pace.title }) { pace = around(Pace.values().filter { it != Pace.FREE }, pace, it); Prefs.setOption("d_pace", pace.ordinal) }
            Game.SONG -> Opt("Dificultad", { Songs.levelText(song?.levels?.getOrNull(lv).orEmpty()) }) { val n = song?.levels?.size ?: 1; if (n > 0) lv = (lv + it + n) % n }
            Game.AIM -> Opt("Dificultad", { level.title }) { level = around(AimLevel.values().toList(), level, it); Prefs.setOption("d_level", level.ordinal) } },
        if (game == Game.SONG) Opt("Notas", { if (each) "Boyfriend y rival" else "Las mismas" }) { each = !each; Prefs.setOption("d_each", if (each) 1 else 0) } else Opt("Duración", { lengthText(secs) }) { secs = around(LENGTHS, secs, it); Prefs.setOption("d_secs", secs) },
        if (game == Game.AIM) null else Opt("Las flechas", { if (down) "Bajan" else "Suben" }) { down = !down; Prefs.setOption("r_down", if (down) 1 else 0) },
    )
    private val tone = intArrayOf(0xFF35C2FF.toInt(), 0xFFFF6F91.toInt()); private val boards = Array(2) { Board(pal, d).also { b -> wire(b) } }; private val holding = HashMap<String, HashSet<String>>()
    private var t0 = 0L; private var end = 0L; private var player: SongPlayer? = null; private var chart: Chart? = null; private var stopAt = 0f; private var problem = ""; private var asked = false
    override fun ready(): Boolean {
        // Con un solo control avisa una vez; si se insiste, deja empezar.
        if (pads.size < 2 && !asked) { asked = true; problem = "Falta el otro: presiona un botón en él"; return false }
        problem = ""; if (game != Game.SONG) return true; chart = song?.chart(lv); val n = chart?.notes; if (n == null) problem = "No se pudieron leer sus notas" else if (n.none { it.mine } || each && n.none { !it.mine }) problem = "Uno de los dos no tiene notas en esta dificultad"; return problem.isEmpty()
    }
    override fun begin(now: Long) {
        t0 = now + 1900; end = t0 + secs * 1000L; holding.clear(); score.fill(0); shots.fill(0); hits.fill(0); marks.clear(); pops.clear(); keys.clear(); for (i in 0..1) { cur[i][0] = width * (0.35f + 0.3f * i); cur[i][1] = (roof + height) / 2f }
        when (game) {
            Game.BEAT -> { val l = Board.make(now, secs, pace, Weave.MIX, false); boards.forEach { it.set(l) } }
            Game.SONG -> { val c = chart!!; boards[0].set(c.notes.filter { it.mine }); boards[1].set(c.notes.filter { it.mine != each }); stopAt = boards.maxOf { it.end } + 1800f; player?.close(); player = SongPlayer(song!!.audio(true), 1f, 2100) }
            Game.AIM -> {}
        }
    }
    override fun shift(ms: Long) { t0 += ms; end += ms; player?.resume(SystemClock.uptimeMillis()); boards.forEach { it.shift(ms) }; for (m in marks) m.born += ms }
    override fun halt() { player?.pause(SystemClock.uptimeMillis()) }
    override fun close() { player?.close(); player = null; super.close() }
    private fun time(ms: Long, now: Long): Float = if (game == Game.SONG) ((player?.time(now) ?: 0.0) - (now - ms) - saved("s_off", 0)).toFloat() else (ms - t0).toFloat()
    override fun input(n: String, on: Boolean, at: Long) {
        val who = from; val now = SystemClock.uptimeMillis()
        if (game == Game.AIM) { when (n) { "RT", "A", "RB", "R3", "K:${KeyEvent.KEYCODE_SPACE}", "K:${KeyEvent.KEYCODE_ENTER}" -> if (on) shoot(who, now); "LEFT", "RIGHT", "UP", "DOWN" -> if (on) keys.add("$who$n") else keys.remove("$who$n") }; return }
        val l = Board.lane(n); if (l < 0) return; val s = holding.getOrPut("$who$l") { HashSet() }; val b = boards[who]; if (on) { s.add(n); b.press(l, time(at, now), now) } else { s.remove(n); if (s.isEmpty()) b.release(l, time(at, now), now) }
    }

    // ---- Blancos: los mismos para los dos, gana el que llegue primero
    private class Mark(val x: Float, val y: Float, val r: Float, var born: Long); private class Pop(val x: Float, val y: Float, val at: Long, val text: String, val col: Int)
    private val marks = ArrayList<Mark>(); private val pops = ArrayList<Pop>(); private val cur = Array(2) { FloatArray(2) }; private val score = IntArray(2); private val shots = IntArray(2); private val hits = IntArray(2); private val kick = FloatArray(2); private val keys = HashSet<String>(); private val rnd = Random(System.nanoTime()); private val dark = Pal(true, pal.accent, Prefs.backdrop)
    private val u get() = minOf(width, height - roof - low).toFloat(); private val top get() = roof + 64 * d; private val bottom get() = height - low - 6 * d
    private fun shoot(i: Int, now: Long) {
        if (now < t0) return; shots[i]++; kick[i] = 1f; fx.play(Fx.S.SHOT, 0.45f, if (i == 0) 0.95f else 1.1f); glow?.hit(tone[i], 170); val m = marks.filter { hypot(it.x - cur[i][0], it.y - cur[i][1]) <= it.r + 3 * d }.minByOrNull { hypot(it.x - cur[i][0], it.y - cur[i][1]) } ?: return
        val mid = hypot(m.x - cur[i][0], m.y - cur[i][1]) < m.r * 0.36f; hits[i]++; val n = if (mid) 150 else 100; score[i] += n; marks.remove(m); pops.add(Pop(m.x, m.y, now, "+$n", tone[i])); fx.play(if (mid) Fx.S.CENTER else Fx.S.BOOM, 0.7f)
    }
    private fun arena(c: Canvas, now: Long, dt: Float) {
        val w = width.toFloat(); c.drawColor(dark.deep); val r = u * 0.062f * level.size
        if (now >= t0) while (marks.size < 4) { var a = 0f; var b = 0f; for (k in 0..24) { a = r * 1.4f + rnd.nextFloat() * (w - r * 2.8f); b = top + r * 1.4f + rnd.nextFloat() * (bottom - top - r * 2.8f); if (marks.all { hypot(it.x - a, it.y - b) > r * 3.4f }) break }; marks.add(Mark(a, b, r, now)) }
        for (m in marks) { val g = ((now - m.born) / 120f).coerceIn(0.4f, 1f) * m.r; fill(dark.accent); c.drawCircle(m.x, m.y, g, p); fill(dark.ink); c.drawCircle(m.x, m.y, g * 0.68f, p); fill(dark.accent); c.drawCircle(m.x, m.y, g * 0.36f, p) }
        for (i in 0..1) {
            val st = if (i == 0) sticks else sticks2; var sx = st[2]; var sy = st[3]; if (hypot(st[0], st[1]) > hypot(sx, sy)) { sx = st[0]; sy = st[1] }; val m = hypot(sx, sy); if (m > 0.15f) { val k = ((m - 0.15f) / 0.8f).coerceIn(0f, 1f).pow(1.7f) / m; sx *= k; sy *= k } else { sx = 0f; sy = 0f }
            if ("${i}LEFT" in keys) sx -= 0.62f; if ("${i}RIGHT" in keys) sx += 0.62f; if ("${i}UP" in keys) sy -= 0.62f; if ("${i}DOWN" in keys) sy += 0.62f
            var v = u * 2.1f; if (marks.any { hypot(it.x - cur[i][0], it.y - cur[i][1]) < it.r * 1.35f }) v *= 0.55f; cur[i][0] = (cur[i][0] + sx * v * dt).coerceIn(0f, w); cur[i][1] = (cur[i][1] + sy * v * dt).coerceIn(top, bottom); kick[i] = (kick[i] - dt * 7).coerceAtLeast(0f)
            val x = cur[i][0]; val y = cur[i][1]; val q = (14 + kick[i] * 9) * d; val l = 9 * d; for (pass in 0..1) { stroke(if (pass == 0) withAlpha(0xFF000000.toInt(), 0.55f) else tone[i], (if (pass == 0) 6f else 3.2f) * d); for (a in 0..3) { val g = a * Math.PI.toFloat() / 2; c.drawLine(x + cos(g) * q, y + sin(g) * q, x + cos(g) * (q + l), y + sin(g) * (q + l), p) } }
            fill(tone[i]); c.drawCircle(x, y, 3 * d, p); text(c, "${i + 1}", x + q + 6 * d, y - q, 14 * d, tone[i], Fonts.bold)
        }
        val it = pops.iterator(); while (it.hasNext()) { val o = it.next(); val a = (now - o.at) / 620f; if (a >= 1f) { it.remove(); continue }; text(c, o.text, o.x, o.y - 26 * d * a, 19 * d, withAlpha(o.col, 1f - a * a), Fonts.head) }
        heads(c, w, now, dark) { score[it].toString() }; if (now < t0) count(c, t0 - now, w / 2, top + (bottom - top) * 0.35f, dark.ink)
        if (now >= end) over()
    }
    override val scene get() = if (game == Game.AIM) dark.deep else super.scene
    /** Los dos marcadores y el tiempo. */
    private fun heads(c: Canvas, w: Float, now: Long, q: Pal, v: (Int) -> String) {
        val y = roof + 34 * d; for (i in 0..1) { val x = if (i == 0) 18 * d else w - 18 * d; val a = if (i == 0) Paint_LEFT else Paint_RIGHT; text(c, "Jugador ${i + 1}", x, y - 14 * d, 13 * d, if (q.dark) tone[i] else mix(tone[i], q.ink, 0.45f), Fonts.bold, a); text(c, v(i), x, y + 10 * d, 23 * d, q.ink, Fonts.head, a) }
        text(c, clock(if (game == Game.SONG) (minOf(player?.length?.toFloat()?.takeIf { it > 0 } ?: stopAt, stopAt) - maxOf(songAt, 0f)).toLong() else end - maxOf(now, t0)), w / 2, y, 16 * d, q.soft, Fonts.bold)
    }
    private var songAt = 0f

    override fun frame(c: Canvas, now: Long, dt: Float) {
        if (game == Game.AIM) { arena(c, now, dt); return }
        val w = width.toFloat(); val y0 = top; val y1 = bottom; val t = if (game == Game.SONG) time(now, now) else (now - t0).toFloat(); songAt = t; val side = w > (y1 - y0) * 0.95f; val v = if (game == Game.SONG) 0.45f * chart!!.speed.coerceIn(0.5f, 6f) else 0f
        for (i in 0..1) {
            val b = boards[i]; b.step(t, now); val a0 = if (side) y0 else y0 + (y1 - y0 + 10 * d) / 2 * i; val a1 = if (side) y1 else a0 + (y1 - y0 - 10 * d) / 2; val lw = if (side) minOf(w * 0.44f, 420 * d) else minOf(w * 0.8f, (a1 - a0) * 1.05f); val x = if (side) w * (0.25f + 0.5f * i) - lw / 2 else (w - lw) / 2; val cell = lw / 4
            fill(withAlpha(tone[i], 0.13f)); c.drawRoundRect(x - 5 * d, a0, x + lw + 5 * d, a1, 20 * d, 20 * d, p); b.draw(c, x, lw, a0 + 4 * d, a1 - 4 * d, down, if (game == Game.SONG) v * cell / 112f else (a1 - a0 - cell * 0.55f) / (pace.fall * 1000f), t, now)
        }
        heads(c, w, now, pal) { "${(boards[it].score() * 100).roundToInt()}%" }
        val left = if (t < 0f) (-t).toLong() else 0L; if (left in 1..1949) count(c, left, w / 2, (y0 + y1) / 2, pal.ink)
        if (game == Game.SONG) { val pl = player; if (pl?.error != null) { problem = "No se pudo abrir la música"; pl.close(); player = null; stage = Stage.MENU } else if (t > stopAt || pl?.finished == true && t > boards.maxOf { it.end }) over() } else if (now > end + 600) over()
    }
    private fun over() {
        player?.close(); player = null; asked = false; val aim = game == Game.AIM; val a = if (aim) score[0].toFloat() else (boards[0].score() * 1000).roundToInt() / 10f; val b = if (aim) score[1].toFloat() else (boards[1].score() * 1000).roundToInt() / 10f; val tie = a == b; fun pair(f: (Int) -> Any) = "${f(0)}\t${f(1)}"
        val rows = if (aim) listOf("Puntos" to pair { score[it] }, "Aciertos" to pair { hits[it] }, "Puntería" to pair { if (shots[it] == 0) "0%" else "${hits[it] * 100 / shots[it]}%" })
            else listOf("Puntería" to pair { "%.1f%%".format(boards[it].score() * 100) }, "Perfectas" to pair { boards[it].counts[3] }, "Se fueron" to pair { boards[it].counts[4] }, "Mejor racha" to pair { boards[it].best }, "Varían" to pair { "${boards[it].spread} ms" })
        done(Result(if (tie) "Empate" else "Jugador ${if (a > b) 1 else 2}", if (tie) "Van otra vez" else if (aim) "gana por ${abs(a - b).toInt()} puntos" else "gana por %.1f puntos".format(abs(a - b)), true, listOf("" to "Jugador 1\tJugador 2") + rows, if (tie) "Quedaron iguales" else "Ganador"))
    }
    override fun art(c: Canvas, y: Float, h: Float) {
        val cy = y + h * 0.42f; val g = minOf(width * 0.42f, 210 * d); val r = minOf(h * 0.3f, 40 * d)
        for (i in 0..1) { val on = pads.size > i; val x = width / 2f + (i - 0.5f) * g; fill(if (on) tone[i] else pal.raised); c.drawCircle(x, cy, r, p); text(c, "${i + 1}", x, cy + r * 0.36f, r, if (on) 0xFF10202B.toInt() else pal.soft, Fonts.head) }
        if (pads.size > 1 && problem.startsWith("Falta")) problem = ""
        val s = if (problem.isNotEmpty()) problem else if (pads.size > 1) "Los dos están listos" else if (Pad.all.size < 2) "Conecta dos controles. Un teclado también sirve de segundo" else "Presiona un botón en cada control"
        text(c, s, width / 2f, y + h - 12 * d, minOf(14.5f * d, width / 31f), if (problem.isNotEmpty()) pal.ink else pal.soft, Fonts.medium)
    }
}
