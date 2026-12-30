package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Daily
import com.lalocf.padcursor.core.Mark
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Progress
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.core.Song
import com.lalocf.padcursor.core.Songs
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

enum class Drill { RHYTHM, AIM, DUEL, SONG }

private fun MainActivity.wrapped(v: View) = FrameLayout(this).apply { addView(v, FrameLayout.LayoutParams(-2, -2)) }

// ---------------------------------------------------------------- Tu progreso
/** Resultados de una prueba, del más viejo al más nuevo, con la línea de tu récord. */
@SuppressLint("ViewConstructor")
private class ProgressChart(ctx: Context, private val pal: Pal, private val l: List<Mark>) : View(ctx) {
    private val d = resources.displayMetrics.density; private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val tp = Paint(Paint.ANTI_ALIAS_FLAG); private val path = Path()
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (176 * d).toInt())
    override fun onDraw(c: Canvas) {
        val hi = l.maxOf { it.value }; val lo = l.minOf { it.value }; val pad = ((hi - lo) * 0.25f).coerceAtLeast(hi * 0.06f); val top = if (l[0].pct) minOf(1f, hi + pad) else hi + pad; val low = (lo - pad).coerceAtLeast(0f); val x0 = 10 * d; val x1 = width - 10 * d; val y0 = height - 30 * d; val y1 = 28 * d
        fun x(i: Int) = if (l.size == 1) (x0 + x1) / 2 else x0 + (x1 - x0) * i / (l.size - 1)
        fun y(v: Float) = y0 - (y0 - y1) * ((v - low) / (top - low).coerceAtLeast(0.0001f)).coerceIn(0f, 1f)
        p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = pal.line; c.drawLine(x0, y0, x1, y0, p)
        path.rewind(); l.forEachIndexed { i, m -> if (i == 0) path.moveTo(x(i), y(m.value)) else path.lineTo(x(i), y(m.value)) }
        if (l.size > 1) { val area = Path(path); area.lineTo(x(l.size - 1), y0); area.lineTo(x(0), y0); area.close(); p.style = Paint.Style.FILL; p.color = withAlpha(pal.accent, 0.18f); c.drawPath(area, p); p.style = Paint.Style.STROKE; p.strokeWidth = 3 * d; p.strokeJoin = Paint.Join.ROUND; p.strokeCap = Paint.Cap.ROUND; p.color = pal.accent; c.drawPath(path, p) }
        val b = l.indexOfLast { it.value == hi }; p.style = Paint.Style.FILL; if (l.size <= 24) l.forEachIndexed { i, m -> p.color = pal.panel; c.drawCircle(x(i), y(m.value), 5 * d, p); p.color = pal.accent; c.drawCircle(x(i), y(m.value), 3.4f * d, p) }
        for (i in setOf(b, l.size - 1)) { p.color = pal.ink; c.drawCircle(x(i), y(l[i].value), 5.5f * d, p); val s = l[i].text() + if (i == b) " récord" else ""; tp.typeface = Fonts.bold; tp.textSize = 13.5f * d; tp.color = pal.ink; tp.textAlign = Paint.Align.CENTER; val w = tp.measureText(s) / 2; if (i == b || x(i) - x(b) > 78 * d) c.drawText(s, x(i).coerceIn(x0 + w, x1 - w), y(l[i].value) - 11 * d, tp) }
        tp.typeface = Fonts.medium; tp.textSize = 13 * d; tp.color = pal.soft; tp.textAlign = Paint.Align.LEFT; c.drawText(day(l.first().at), x0, height - 9 * d, tp); if (l.size > 1) { tp.textAlign = Paint.Align.RIGHT; c.drawText(day(l.last().at), x1, height - 9 * d, tp) }
    }
    private fun day(t: Long): String { val a = java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault()).toLocalDate(); return when (LocalDate.now().toEpochDay() - a.toEpochDay()) { 0L -> "Hoy"; 1L -> "Ayer"; else -> "${a.dayOfMonth} ${a.month.getDisplayName(TextStyle.SHORT, Locale("es", "MX")).trim('.')}" } }
}
private var seriesOpen = ""
fun MainActivity.progressTool(body: LinearLayout, again: () -> Unit) {
    val k = kit; fun add(v: View, top: Int = 14) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
    val g = Daily.today; val ok = Daily.done(); val n = Daily.streak
    val week = k.row(*(6 downTo 0).map { b -> val day = LocalDate.now().minusDays(b.toLong()); val on = Daily.done(day)
        k.col(FrameLayout(this).apply { background = k.shape(if (on) pal.accent else pal.raised, 17); if (on) addView(k.icon(R.drawable.ic_check, pal.onAccent, 20), FrameLayout.LayoutParams(k.dp(20), k.dp(20), Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(k.dp(34), k.dp(34)) }).apply { gravity = Gravity.CENTER_HORIZONTAL; (getChildAt(0).layoutParams as LinearLayout.LayoutParams).apply { width = k.dp(34); height = k.dp(34) }
            addView(k.text(if (b == 0) "Hoy" else day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale("es", "MX")).trim('.'), 13, if (b == 0) pal.accentText else pal.soft, Fonts.medium), LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(5) }); contentDescription = "${day.dayOfMonth}: ${if (on) "cumplido" else "sin cumplir"}"; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) } }.toTypedArray())
    add(k.panel(k.padded(k.col(k.row(k.icon(if (ok) R.drawable.ic_check else R.drawable.ic_calendar, pal.accentText, 24), k.text("Reto de hoy", 15, pal.accentText, Fonts.bold).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(10) } }, *(if (n > 0) arrayOf(k.icon(R.drawable.ic_flame, pal.accentText, 20), k.text(if (n == 1) "1 día" else "$n días", 15, face = Fonts.bold).apply { setPadding(k.dp(5), 0, 0, 0) }) else emptyArray()))).apply {
        addView(k.text(g.title, 24, face = Fonts.head), k.lp(top = 8)); addView(k.note(g.text), k.lp(top = 4)); addView(wrapped(k.button(if (ok) "Jugarlo otra vez" else "Empezar", R.drawable.ic_right, if (ok) Kit.Btn.SOFT else Kit.Btn.MAIN) { closeSheet(false); train(if (g.aim) Drill.AIM else Drill.RHYTHM, g) }), k.lp(top = 14)); addView(week, k.lp(top = 18)) }, t = 16, b = 16)))
    val s = Progress.series(); if (s.isEmpty()) { add(k.panel(k.missing("Cuando termines una prueba, aquí verás si vas mejorando.")), 14); return }
    val l = s.firstOrNull { it[0].key == seriesOpen } ?: s[0]; val m = l.last(); val last = l.takeLast(5); val before = l.dropLast(5).takeLast(5)
    add(k.text(m.title, 17, face = Fonts.bold), 22); add(k.panel(k.padded(ProgressChart(this, pal, l.takeLast(40)), h = 10, t = 10, b = 6)), 10)
    fun fact(a: String, b: String) = k.padded(k.row(k.text(a, 16, face = Fonts.medium).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }, k.text(b, 16, pal.accentText, Fonts.bold)), t = 11, b = 11)
    val now = last.map { it.value }.average().toFloat()
    add(k.panel(*listOfNotNull(fact("Tu récord", m.text(l.maxOf { it.value })), fact("Promedio de las últimas ${last.size}", m.text(now)).takeIf { last.size > 1 },
        if (before.size < 3) null else { val was = before.map { it.value }.average().toFloat(); val df = now - was; fact("Contra las anteriores", if (m.pct) "${if (df >= 0) "+" else ""}${(df * 100).roundToInt()} puntos" else "${if (df >= 0) "+" else ""}${(df / was * 100).roundToInt()}%") }, fact("Veces que la hiciste", "${l.size}")).toTypedArray()), 12)
    if (s.size > 1) { add(k.text("Otras pruebas", 17, face = Fonts.bold), 22); add(k.panel(*s.filter { it !== l }.take(12).map { q -> k.link(q[0].title, "Récord ${q[0].text(q.maxOf { it.value })}, ${if (q.size == 1) "1 vez" else "${q.size} veces"}", R.drawable.ic_chart) { seriesOpen = q[0].key; again() } }.toTypedArray()), 10) }
    add(k.panel(k.link("Borrar el historial", "Tus récords y tu racha se quedan.", R.drawable.ic_trash) { Progress.reset(); again() }), 14)
}

// ---------------------------------------------------------------- Tus canciones de FNF
fun MainActivity.songsTool(body: LinearLayout, again: () -> Unit) {
    val k = kit; fun add(v: View, top: Int = 14) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
    val l = Songs.all
    add(k.note("Practica las canciones de tus mods con el control: solo las flechas y la música, sin personajes ni scripts. Se copian aquí y el mod no cambia."))
    if (l.isNotEmpty()) add(k.panel(*l.map { s -> k.link(s.title, s.levels.joinToString(", ") { Songs.levelText(it) }, R.drawable.ic_music) { songSheet(s) } }.toTypedArray()))
    add(k.text(if (l.isEmpty()) "Agrega la primera" else "Agregar más", 17, face = Fonts.bold), 22)
    fun ask(i: Intent, code: Int) = try { @Suppress("DEPRECATION") startActivityForResult(i, code) } catch (e: Exception) { android.widget.Toast.makeText(this, "Este equipo no tiene con qué elegir archivos", android.widget.Toast.LENGTH_SHORT).show() }
    add(k.panel(
        k.link("La carpeta del mod", "La que trae data y songs, o una más arriba.", R.drawable.ic_folder) { ask(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), 21) },
        k.link("Un zip o un APK", "Se busca adentro, sin descomprimirlo todo.", R.drawable.ic_apps) { ask(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 22) },
        k.link("Los archivos de una canción", "Marca juntos el Inst, las Voices y sus notas en .json.", R.drawable.ic_music) { ask(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), 23) }), 10)
    add(k.note("Lee Psych Engine, Codename Engine, el Funkin' oficial, Kade y las bases que usan esos formatos, con 4 teclas. Las notas que hacen daño no se ponen."), 12)
    if (l.isNotEmpty()) add(k.note("Ocupan %.0f MB.".format(l.sumOf { it.size } / 1048576.0)), 6)
}
fun MainActivity.songSheet(s: Song) {
    val k = kit; val marks = Progress.all.filter { it.key.startsWith("SONG_${s.id}_") }
    openSheet(s.title, k.col(k.note(s.levels.joinToString(", ") { Songs.levelText(it) } + if (marks.isEmpty()) "" else ". Tu mejor: ${marks.maxBy { it.value }.text()}")).apply {
        addView(wrapped(k.button("Jugar", R.drawable.ic_right, Kit.Btn.MAIN) { closeSheet(false); train(Drill.SONG, song = s.id) }), k.lp(top = 14))
        val rows = arrayListOf<View>(k.link("Jugarla de a dos", "Cada quien con su control.", R.drawable.ic_versus) { Prefs.setWords("song", s.id); Prefs.setOption("d_game", 1); closeSheet(false); train(Drill.DUEL) }); if (marks.isNotEmpty()) rows.add(k.link("Ver tu progreso", null, R.drawable.ic_chart) { seriesOpen = marks.last().key; tool(Tool.PROGRESS) }); rows.add(k.link("Quitar", "Libera %.1f MB.".format(s.size / 1048576.0), R.drawable.ic_trash) { Songs.remove(s); tool(Tool.SONGS) })
        addView(k.panel(*rows.toTypedArray()), k.lp(top = 14)); setPadding(0, 0, 0, k.dp(12))
    })
}
/** Lo que se eligió en el explorador de archivos. */
fun MainActivity.pickedSongs(code: Int, data: Intent) {
    val u = data.data; val many = data.clipData?.let { c -> (0 until c.itemCount).map { c.getItemAt(it).uri } } ?: listOfNotNull(u); if (many.isEmpty()) return
    findSongs(if (code == 21) Songs.Folder(this, u!!) else if (code == 22 || many.size == 1 && Songs.nameOf(this, many[0]).substringAfterLast('.').lowercase() in setOf("zip", "apk", "jar")) Songs.Zip { contentResolver.openInputStream(many[0])!! } else Songs.Loose(this, many))
}
fun MainActivity.findSongs(box: Songs.Box) {
    val k = kit; var live = true; openSheet("Buscando canciones", k.col(k.note("Un mod grande puede tardar un poco.")).apply { setPadding(0, 0, 0, k.dp(12)) }); onSheetClosed = { live = false }
    fun ui(f: () -> Unit) = runOnUiThread { if (!isDestroyed && live) f() }
    fun bring(l: List<Songs.Found>) {
        val note = k.note("Leyendo las notas…"); live = true; openSheet(if (l.size == 1) "Agregando ${l[0].name}" else "Agregando ${l.size} canciones", k.col(note).apply { setPadding(0, 0, 0, k.dp(12)) }); onSheetClosed = { live = false }
        Thread { val r = runCatching { Songs.add(box, l) { ui { note.text = "Copiando la música, $it%" } } }.onFailure { Report.note("Agregar canciones: $it") }
            runOnUiThread { if (isDestroyed) return@runOnUiThread; val (ok, bad) = r.getOrElse { emptyList<Song>() to listOf("No se pudo leer: ${it.message}") }
                if (bad.isEmpty() && ok.size == 1 && live) { onSheetClosed = null; songSheet(ok[0]) } else if (live) { onSheetClosed = null; openSheet(if (ok.isEmpty()) "No se agregó ninguna" else if (ok.size == 1) "Listo, 1 canción" else "Listo, ${ok.size} canciones", k.col().apply { if (bad.isNotEmpty()) addView(k.panel(*bad.take(12).map { k.missing(it) }.toTypedArray()), k.lp()); addView(wrapped(k.button("Ver mis canciones", R.drawable.ic_music, Kit.Btn.MAIN) { tool(Tool.SONGS) }), k.lp(top = 14)); setPadding(0, 0, 0, k.dp(12)) }) } } }.start()
    }
    Thread { val l = runCatching { Songs.scan(box.names()) }.onFailure { Report.note("Buscar canciones: $it") }.getOrNull(); Report.note("Canciones encontradas: ${l?.size}")
        ui { when {
            l == null -> openSheet("No se pudo abrir", k.col(k.note("Revisa que sea una carpeta, un zip o un APK completo.")).apply { setPadding(0, 0, 0, k.dp(12)) })
            l.isEmpty() -> openSheet("No encontré canciones", k.col(k.note("Hace falta la música, que se llama Inst, y sus notas en .json. Si elegiste solo una carpeta de adentro, prueba con la del mod completo.")).apply { addView(wrapped(k.button("Volver", R.drawable.ic_undo) { tool(Tool.SONGS) }), k.lp(top = 14)); setPadding(0, 0, 0, k.dp(12)) })
            l.size == 1 -> { onSheetClosed = null; bring(l) }
            else -> { onSheetClosed = null; openSheet("Encontré ${l.size} canciones", k.col(k.note("Toca una para agregarla.")).apply { addView(k.panel(*l.take(200).map { f -> k.link(f.name, if (f.charts.size == 1) "1 archivo de notas" else "${f.charts.size} archivos de notas", R.drawable.ic_music) { bring(listOf(f)) } }.toTypedArray()), k.lp(top = 12)); addView(wrapped(k.button("Agregar todas", R.drawable.ic_add) { bring(l) }), k.lp(top = 14)); setPadding(0, 0, 0, k.dp(12)) }) }
        } } }.start()
}
