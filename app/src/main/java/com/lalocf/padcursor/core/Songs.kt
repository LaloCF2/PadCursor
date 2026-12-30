package com.lalocf.padcursor.core

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/** Una canción ya guardada en la app: su música y sus notas. */
class Song(val dir: File, val title: String, val levels: List<String>, val inst: String, val voices: List<String>) {
    val id: String get() = dir.name
    fun chart(i: Int): Chart? = runCatching { Chart.load(File(dir, "$i.notas").readText()) }.getOrNull()
    fun audio(sing: Boolean) = (listOf(inst) + if (sing) voices else emptyList()).map { File(dir, it) }.filter { it.exists() }
    val size get() = dir.listFiles()?.sumOf { it.length() } ?: 0L
}

/** Canciones de FNF que el usuario trae de sus mods. Se copian a la app: el mod original no se toca. */
object Songs {
    private lateinit var root: File; private var cache: List<Song>? = null
    fun init(c: Context) { root = File(c.filesDir, "canciones") }
    val all: List<Song> get() = cache ?: root.listFiles().orEmpty().mapNotNull { d -> runCatching { val o = JSONObject(File(d, "info.json").readText()); Song(d, o.getString("title"), list(o.getJSONArray("levels")), o.getString("inst"), list(o.getJSONArray("voices"))) }.getOrNull() }.sortedBy { it.title.lowercase() }.also { cache = it }
    fun get(id: String) = all.firstOrNull { it.id == id }
    fun remove(s: Song) { s.dir.deleteRecursively(); cache = null }
    private fun list(a: JSONArray) = (0 until a.length()).map { a.getString(it) }

    // ---- De dónde vienen
    /** Una carpeta, un zip o archivos sueltos. */
    abstract class Box {
        /** Rutas de lo que trae. */
        abstract fun names(): List<String>
        /** Pasa por los que se piden; cada uno se lee en el momento. */
        abstract fun read(want: Set<String>, each: (String, InputStream) -> Unit)
    }
    private val AUDIO = Regex("""\.(ogg|mp3|wav|m4a|opus|flac)$""", RegexOption.IGNORE_CASE)
    private fun useful(n: String) = AUDIO.containsMatchIn(n) || n.endsWith(".json", true)
    /** También sirve un APK: por dentro es un zip. */
    class Zip(private val open: () -> InputStream) : Box() {
        override fun names(): List<String> { val l = ArrayList<String>(); ZipInputStream(open().buffered(1 shl 16)).use { z -> while (true) { val e = z.nextEntry ?: break; if (!e.isDirectory && useful(e.name)) l.add(e.name); if (l.size > 30_000) break } }; return l }
        override fun read(want: Set<String>, each: (String, InputStream) -> Unit) { var left = want.size; ZipInputStream(open().buffered(1 shl 16)).use { z -> while (left > 0) { val e = z.nextEntry ?: break; if (e.name in want) { each(e.name, Shut(z)); left-- } } } }
        /** Que cerrar un archivo no cierre todo el zip. */
        private class Shut(private val s: InputStream) : InputStream() { override fun read() = s.read(); override fun read(b: ByteArray, o: Int, n: Int) = s.read(b, o, n) }
    }
    class Folder(private val c: Context, private val tree: Uri) : Box() {
        private val at = LinkedHashMap<String, Uri>()
        override fun names(): List<String> { at.clear(); walk(DocumentsContract.getTreeDocumentId(tree), "", 0); return at.keys.toList() }
        private fun walk(id: String, path: String, deep: Int) {
            if (deep > 10 || at.size > 30_000) return; val next = ArrayList<Pair<String, String>>()
            c.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)?.use { q ->
                while (q.moveToNext()) { val n = q.getString(1) ?: continue; val kid = q.getString(0); if (q.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) { if (n.lowercase() !in SKIP) next.add(kid to "$path$n/") } else if (useful(n)) at[path + n] = DocumentsContract.buildDocumentUriUsingTree(tree, kid) }
            }
            next.forEach { walk(it.first, it.second, deep + 1) }
        }
        override fun read(want: Set<String>, each: (String, InputStream) -> Unit) { for (n in want) at[n]?.let { u -> c.contentResolver.openInputStream(u)?.use { each(n, it) } } }
        private companion object { val SKIP = setOf("images", "shaders", "videos", "fonts", "sounds", "music") }
    }
    class Loose(private val c: Context, private val l: List<Uri>) : Box() {
        private val at = LinkedHashMap<String, Uri>()
        override fun names(): List<String> { at.clear(); for (u in l) { val n = nameOf(c, u); if (useful(n)) at[n] = u }; return at.keys.toList() }
        override fun read(want: Set<String>, each: (String, InputStream) -> Unit) { for (n in want) at[n]?.let { u -> c.contentResolver.openInputStream(u)?.use { each(n, it) } } }
    }
    fun nameOf(c: Context, u: Uri): String = runCatching { c.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: u.lastPathSegment?.substringAfterLast('/') ?: "archivo"

    // ---- Qué trae
    /** Canción encontrada: [charts] son sus archivos de notas con la dificultad que dice el nombre. */
    class Found(val name: String, val inst: String?, val voices: List<String>, val charts: List<Pair<String, String>>, val meta: String?)
    private fun slug(s: String) = s.lowercase().replace(Regex("[\\s_]+"), "-").replace(Regex("[^\\p{L}\\p{N}-]"), "").trim('-')
    private class Bag { var inst: String? = null; val voices = ArrayList<String>(); val charts = ArrayList<Pair<String, String>>(); var meta: String? = null; var name = "" }
    fun scan(names: List<String>): List<Found> {
        val bags = LinkedHashMap<String, Bag>(); fun bag(k: String, n: String) = bags.getOrPut(k) { Bag().apply { name = n } }
        fun base(p: String) = p.substringAfterLast('/').substringBeforeLast('.').lowercase()
        // Primero las instrumentales: así se sabe qué versiones hay al repartir las voces.
        for (path in names.filter { AUDIO.containsMatchIn(it) }.sortedBy { !base(it).startsWith("inst") }) {
            val seg = path.split('/'); val f = base(path); val inst = f == "inst" || f.startsWith("inst-"); if (!inst && !f.startsWith("voices")) continue
            var i = seg.size - 2; if (i >= 0 && seg[i].lowercase() == "song") i--; val parent = if (i >= 0) seg[i] else ""
            // Otra versión de la misma canción, como "Inst-erect", va aparte.
            val tail = f.substringAfter('-', ""); val end = tail.substringAfterLast('-'); val alt = if (inst) tail else if (end.isNotEmpty() && (tail.contains('-') || end in VARIANTS) && bags["${slug(parent)}|$end"]?.inst != null) end else ""; val b = bag(slug(parent) + if (alt.isEmpty()) "" else "|$alt", parent + if (alt.isEmpty()) "" else " $alt")
            if (inst) { if (b.inst == null) b.inst = path } else if (b.voices.none { it.substringAfterLast('/').equals(seg.last(), true) }) b.voices.add(path)
        }
        val loose = bags.size == 1 && bags.containsKey("")
        for (path in names) if (path.endsWith(".json", true)) {
            val seg = path.split('/'); val f = seg.last().substringBeforeLast('.'); val low = slug(f); var i = seg.size - 2; val inCharts = i >= 0 && seg[i].lowercase() == "charts"; if (inCharts) i--; val parent = if (i >= 0) seg[i] else ""; val key = slug(parent)
            if (loose) { val b = bags[""]!!; if (low.contains("metadata") || low == "meta") b.meta = path else if (low != "events") { b.charts.add(path to diff(low)); if (b.name.isEmpty()) b.name = f }; continue }
            if (inCharts) { bags[key]?.charts?.add(path to f); continue }
            if (low == "meta") { bags[key]?.meta = path; continue }
            if (key.isEmpty() || !low.startsWith(key)) continue; val rest = low.removePrefix(key).trim('-')
            when {
                rest == "metadata" -> bags[key]?.meta = path
                rest.startsWith("metadata-") -> bags["$key|${rest.removePrefix("metadata-")}"]?.meta = path
                rest == "chart" -> bags[key]?.charts?.add(path to "")
                rest.startsWith("chart-") -> bags["$key|${rest.removePrefix("chart-")}"]?.charts?.add(path to "")
                else -> { val alt = bags["$key|$rest"]; (if (alt != null && rest !in setOf("easy", "normal", "hard")) alt else bags[key])?.charts?.add(path to rest.ifEmpty { "normal" }) }
            }
        }
        return bags.values.map { Found(it.name.ifEmpty { "Sin nombre" }.replace('-', ' ').replaceFirstChar { c -> c.uppercase() }, it.inst, it.voices, it.charts.distinctBy { c -> c.second.lowercase() + c.first.substringAfterLast('/').lowercase() }, it.meta) }.filter { it.inst != null && it.charts.isNotEmpty() }
    }
    private val VARIANTS = setOf("erect", "nightmare", "remix", "old", "mix")
    private fun diff(low: String) = listOf("easy", "hard", "erect", "nightmare").firstOrNull { low.endsWith("-$it") } ?: "normal"
    private val ORDER = listOf("easy", "facil", "normal", "hard", "dificil", "erect", "nightmare")
    fun levelText(s: String) = when (s.lowercase()) { "easy" -> "Fácil"; "normal", "" -> "Normal"; "hard" -> "Difícil"; "nightmare" -> "Pesadilla"; else -> s.replace('-', ' ').replaceFirstChar { it.uppercase() } }

    /** Trae las canciones a la app. Regresa las que se pudieron y, de las demás, el motivo. */
    fun add(box: Box, want: List<Found>, step: (Int) -> Unit): Pair<List<Song>, List<String>> {
        val text = HashMap<String, String>(); val docs = want.flatMap { f -> f.charts.map { it.first } + listOfNotNull(f.meta) }.toSet(); val why = ArrayList<String>(); val good = ArrayList<Pair<Found, List<Chart>>>()
        box.read(docs) { n, s -> text[n] = String(s.readNBytes(48 shl 20)) }
        for (f in want) {
            var fail = ""; val charts = f.charts.flatMap { (p, d) -> runCatching { Chart.read(text[p] ?: throw Chart.Companion.Bad("no se pudo leer"), d, f.meta?.let { text[it] }) }.getOrElse { fail = if (it is Chart.Companion.Bad) it.message!! else "no es un archivo de notas"; Report.note("Canción ${f.name}: $it"); emptyList() } }
            if (charts.isEmpty()) why.add("${f.name}: $fail") else good.add(f to charts.sortedBy { c -> ORDER.indexOf(c.level.lowercase()).let { if (it < 0) 9 else it } })
        }
        val dest = HashMap<String, File>(); val made = ArrayList<Song>(); val infos = ArrayList<Pair<File, JSONObject>>()
        for ((f, charts) in good) {
            val title = charts.firstOrNull { it.title.isNotBlank() }?.title?.trim()?.replace('-', ' ')?.take(60) ?: f.name; val dir = File(root, slug(title).ifEmpty { "c" }.take(40) + "_" + Integer.toHexString((f.inst + f.name).hashCode())); dir.deleteRecursively(); dir.mkdirs(); fun ext(p: String) = p.substringAfterLast('.').lowercase()
            val inst = "inst.${ext(f.inst!!)}"; dest[f.inst] = File(dir, inst); val vs = f.voices.mapIndexed { i, v -> "voz$i.${ext(v)}".also { dest[v] = File(dir, it) } }; charts.forEachIndexed { i, c -> File(dir, "$i.notas").writeText(c.save()) }
            infos.add(dir to JSONObject().put("title", if (f.name.contains("erect", true) && !title.contains("erect", true)) "$title Erect" else title).put("levels", JSONArray(charts.map { it.level })).put("inst", inst).put("voices", JSONArray(vs)))
        }
        var n = 0; box.read(dest.keys) { p, s -> dest[p]!!.outputStream().use { o -> s.copyTo(o, 1 shl 16) }; step(++n * 100 / dest.size) }
        for ((dir, o) in infos) if (File(dir, o.getString("inst")).length() > 0) { File(dir, "info.json").writeText(o.toString()); made.add(Song(dir, o.getString("title"), list(o.getJSONArray("levels")), o.getString("inst"), list(o.getJSONArray("voices")))) } else { dir.deleteRecursively(); why.add("${o.getString("title")}: no se pudo copiar su música") }
        cache = null; return made to why
    }
}
