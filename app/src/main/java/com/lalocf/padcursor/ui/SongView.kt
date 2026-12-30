package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.view.MotionEvent
import com.lalocf.padcursor.core.Chart
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Song
import com.lalocf.padcursor.core.Songs
import kotlin.math.roundToInt

/** Lleva los golpes de una canción aunque cambie de velocidad, para que la luz los siga. */
internal class Pulse(private val bpms: List<Pair<Float, Float>>) {
    private var last = Int.MIN_VALUE
    /** Número de golpe que va; regresa null si es el mismo de antes. */
    fun next(t: Float): Int? { if (t < 0f) return null; var n = 0f; for ((i, b) in bpms.withIndex()) { val end = bpms.getOrNull(i + 1)?.first ?: Float.MAX_VALUE; n += (minOf(t, end) - b.first).coerceAtLeast(0f) * b.second / 60_000f; if (t < end) break }; val k = n.toInt(); if (k == last) return null; last = k; return k }
}

/** Una canción de FNF traída por el usuario: su música y sus notas, sin personajes ni efectos, para practicar los dedos. */
@SuppressLint("ViewConstructor")
class SongView(ctx: Context, pal: Pal, roof: Int, low: Int, start: String?, onExit: () -> Unit) : TrainView(ctx, pal, roof, low, "Tus canciones", null, onExit) {
    private var song: Song = Songs.get(start ?: Prefs.words("song")) ?: Songs.all.first(); private var level = 0; private var rival = saved("s_rival", 0) == 1; private var down = saved("r_down", 0) == 1; private var speed = saved("s_speed", 100); private var pace = saved("s_pace", 100); private var watch = false; private var off = saved("s_off", 0); private var lives = saved("s_life", 0) == 1; private var sing = saved("s_sing", 1) == 1
    init { pick(song) }
    private fun pick(s: Song) { song = s; Prefs.setWords("song", s.id); level = saved("s_l_${s.id}", (s.levels.size - 1).coerceAtLeast(0)).coerceIn(0, (s.levels.size - 1).coerceAtLeast(0)) }
    override val opts get() = listOfNotNull(
        Opt("Canción", { song.title.let { if (it.length > 20) it.take(19).trimEnd() + "…" else it } }) { pick(around(Songs.all, Songs.get(song.id) ?: Songs.all.first(), it)) },
        Opt("Dificultad", { Songs.levelText(song.levels.getOrElse(level) { "" }) }) { if (song.levels.isNotEmpty()) { level = (level + it + song.levels.size) % song.levels.size; Prefs.setOption("s_l_${song.id}", level) } },
        Opt("Tú eres", { if (rival) "El rival" else "Boyfriend" }) { rival = !rival; Prefs.setOption("s_rival", if (rival) 1 else 0) },
        Opt("Las flechas", { if (down) "Bajan" else "Suben" }) { down = !down; Prefs.setOption("r_down", if (down) 1 else 0) },
        Opt("Velocidad de las flechas", { "$speed%" }) { speed = (speed + it * 10).coerceIn(50, 250); Prefs.setOption("s_speed", speed) },
        Opt("Velocidad de la canción", { "$pace%" }) { pace = (pace + it * 10).coerceIn(50, 150); Prefs.setOption("s_pace", pace) },
        Opt("Voces", { if (sing) "Sí" else "No" }) { sing = !sing; Prefs.setOption("s_sing", if (sing) 1 else 0) },
        Opt("Se puede perder", { if (lives) "Sí" else "No" }) { lives = !lives; Prefs.setOption("s_life", if (lives) 1 else 0) },
        Opt("Ajuste del sonido", { if (off == 0) "Sin ajuste" else "${if (off > 0) "+" else ""}$off ms" }) { off = (off + it * 10).coerceIn(-300, 300); Prefs.setOption("s_off", off) },
        Opt("Solo mirar", { if (watch) "Sí" else "No" }) { watch = !watch },
    )
    private val mine = Board(pal, d).also { wire(it) }; private val other = Board(pal, d).apply { auto = true }; private var chart: Chart? = null; private var player: SongPlayer? = null; private var pulse = Pulse(emptyList()); private var stopAt = 0f; private val holding = HashMap<Int, HashSet<String>>(); private var problem = ""
    override fun ready(): Boolean { val c = song.chart(level); val l = c?.notes?.filter { it.mine != rival }; problem = if (c == null) "No se pudieron leer sus notas" else if (l!!.isEmpty()) "En esta dificultad, ${if (rival) "el rival" else "Boyfriend"} no tiene notas" else ""; if (problem.isNotEmpty()) return false; chart = c; return true }
    override fun begin(now: Long) {
        val c = chart ?: return; val r = pace / 100f; holding.clear(); mine.set(c.notes.filter { it.mine != rival }); other.set(c.notes.filter { it.mine == rival }); mine.auto = watch; mine.rate = r; other.rate = r; pulse = Pulse(c.bpms); stopAt = maxOf(mine.end, other.end) + 1800f * r
        player?.close(); player = SongPlayer(song.audio(sing), r, 2100)
    }
    override fun shift(ms: Long) { player?.resume(SystemClock.uptimeMillis()); mine.shift(ms) }
    override fun halt() { player?.pause(SystemClock.uptimeMillis()) }
    override fun close() { player?.close(); player = null; super.close() }
    /** Milisegundo de la canción que se estaba oyendo en ese momento. */
    private fun at(ms: Long): Float { val now = SystemClock.uptimeMillis(); return ((player?.time(now) ?: 0.0) - (now - ms + off) * pace / 100.0).toFloat() }
    override fun input(n: String, on: Boolean, at: Long) { val l = Board.lane(n); if (l < 0) return; val now = SystemClock.uptimeMillis(); val s = holding.getOrPut(l) { HashSet() }; if (on) { s.add(n); mine.press(l, at(at), now) } else { s.remove(n); if (s.isEmpty()) mine.release(l, at(at), now) } }
    override fun touch(e: MotionEvent) {
        val w = width.toFloat(); val l = ((e.getX(e.actionIndex) - mx) / (mw / 4)).toInt().coerceIn(0, 3); if (w == 0f || mw == 0f) return; val now = SystemClock.uptimeMillis()
        when (e.actionMasked) { MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> mine.press(l, at(e.eventTime), now); MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> mine.release(l, at(e.eventTime), now) }
    }
    private var mx = 0f; private var mw = 0f
    override fun frame(c: Canvas, now: Long, dt: Float) {
        val pl = player ?: return; val w = width.toFloat(); val h = (height - low).toFloat(); val wide = w > h * 1.1f; val y0 = roof + 46 * d; val y1 = h - 8 * d; val t = (pl.time(now) - off * pace / 100.0).toFloat(); val ch = chart ?: return
        mw = if (wide) minOf(w * 0.4f, 440 * d) else minOf(w * 0.92f, 440 * d); mx = if (wide) w * 0.73f - mw / 2 else (w - mw) / 2; val v = 0.45f * ch.speed.coerceIn(0.5f, 6f) * speed / 100f * mw / 4 / 112f
        mine.step(t, now); mine.draw(c, mx, mw, y0, y1, down, v, t, now)
        if (wide) { val ow = mw * 0.72f; val ox = w * 0.25f - ow / 2; other.step(t, now); other.draw(c, ox, ow, y0, y1, down, v * 0.72f, t, now, false, 0.8f) }
        pulse.next(t)?.let { glow?.pulse(it % 4 == 0) }
        val ty = roof + 26 * d; val len = (if (pl.length > 0) minOf(pl.length.toFloat(), stopAt) else stopAt).coerceAtLeast(1f); text(c, if (watch) "Solo mirando" else "Racha ${mine.streak}", 20 * d, ty, 15 * d, pal.soft, Fonts.bold, Paint_LEFT); text(c, clock(((len - maxOf(t, 0f)) / (pace / 100f)).toLong()), w - 20 * d, ty, 15 * d, pal.soft, Fonts.bold, Paint_RIGHT)
        val bw = minOf(w * 0.34f, 240 * d); if (lives && !watch) life(c, w / 2, ty, bw, mine.life) else { fill(pal.raised); c.drawRoundRect(w / 2 - bw / 2, ty - 9 * d, w / 2 + bw / 2, ty - 4 * d, 3 * d, 3 * d, p); fill(pal.accent); c.drawRoundRect(w / 2 - bw / 2, ty - 9 * d, w / 2 - bw / 2 + bw * (t / len).coerceIn(0.01f, 1f), ty - 4 * d, 3 * d, 3 * d, p) }
        if (t < 0f) { val left = (-t / (pace / 100f)).toLong(); if (left < 1950) count(c, left, mx + mw / 2, (y0 + y1) / 2, pal.ink) }
        pl.error?.let { problem = "No se pudo abrir la música"; player?.close(); player = null; stage = Stage.MENU; return }
        if (lives && !watch && mine.life <= 0f) over(true) else if (t > stopAt || pl.finished && t > mine.end) over(false)
    }
    private fun over(lost: Boolean) {
        player?.close(); player = null; if (watch) { stage = Stage.MENU; return }; val lv = Songs.levelText(song.levels.getOrElse(level) { "" }); val b = mine; val v = if (lost) 0f else b.score()
        val rec = log("SONG_${song.id}_${level}_${if (rival) 1 else 0}" + if (pace == 100) "" else "_$pace", "${song.title}, ${lv.lowercase()}" + if (pace == 100) "" else " al $pace%", v, true)
        done(Result("${(b.score() * 100).roundToInt()}%", if (lost) "Se acabó la vida. ¡Otra!" else "de puntería", rec, listOf(song.title to lv) + b.rows() + listOfNotNull(lag?.let { "Del control a la app" to it })))
    }
    override fun art(c: Canvas, y: Float, h: Float) {
        if (problem.isNotEmpty()) { text(c, problem, width / 2f, y + h / 2, minOf(15 * d, width / 28f), pal.ink, Fonts.bold); return }
        val b = Prefs.best("SONG_${song.id}_${level}_${if (rival) 1 else 0}" + if (pace == 100) "" else "_$pace"); keysArt(c, mine, y, h - 22 * d); text(c, if (b > 0f) "Tu récord: ${(b * 100).roundToInt()}%" else "Todavía sin récord", width / 2f, y + h - 8 * d, minOf(14 * d, width / 27f), pal.accentText, Fonts.bold)
    }
}
