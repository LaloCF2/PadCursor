package com.lalocf.padcursor.gl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.net.Uri
import android.util.Base64
import android.util.LruCache
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.core.Sticker
import com.lalocf.padcursor.ui.Fonts
import org.json.JSONObject
import java.io.File
import kotlin.math.cos
import kotlin.math.sin

/** Dibuja las calcomanías: figuras, texto y fotos recortadas, con su orilla blanca como las de verdad. */
object StickerArt {
    /** Las figuras, con el nombre que se guarda. */
    val shapes: List<Triple<String, String, Int>> = listOf(
        Triple("estrella", "Estrella", R.drawable.ic_star), Triple("corazon", "Corazón", R.drawable.ic_heart), Triple("rayo", "Rayo", R.drawable.ic_flash), Triple("fuego", "Fuego", R.drawable.ic_fire), Triple("corona", "Corona", R.drawable.ic_crown), Triple("calavera", "Calavera", R.drawable.ic_skull), Triple("luna", "Luna", R.drawable.ic_moon), Triple("huella", "Huella", R.drawable.ic_paw), Triple("flor", "Flor", R.drawable.ic_flower), Triple("diamante", "Diamante", R.drawable.ic_diamond),
        Triple("fantasma", "Fantasma", R.drawable.ic_ghost), Triple("alien", "Alien", R.drawable.ic_alien), Triple("espadas", "Espadas", R.drawable.ic_swords), Triple("gato", "Gato", R.drawable.ic_cat), Triple("nieve", "Copo de nieve", R.drawable.ic_snow), Triple("trebol", "Trébol", R.drawable.ic_clover), Triple("mariposa", "Mariposa", R.drawable.ic_butterfly), Triple("murcielago", "Murciélago", R.drawable.ic_bat), Triple("telarana", "Telaraña", R.drawable.ic_web), Triple("peligro", "Peligro", R.drawable.ic_hazard),
        Triple("ninja", "Ninja", R.drawable.ic_ninja), Triple("nota", "Nota musical", R.drawable.ic_notes), Triple("balon", "Balón", R.drawable.ic_ball), Triple("diana", "Diana", R.drawable.ic_bull), Triple("escudo", "Escudo", R.drawable.ic_shield), Triple("robot", "Robot", R.drawable.ic_robot), Triple("bomba", "Bomba", R.drawable.ic_bomb), Triple("meta", "Meta", R.drawable.ic_flag), Triple("pato", "Pato", R.drawable.ic_duck), Triple("pez", "Pez", R.drawable.ic_fish), Triple("hongo", "Hongo", R.drawable.ic_mush), Triple("cohete", "Cohete", R.drawable.ic_rocket))
    private const val S = 3.2f; private val made = object : LruCache<String, Bitmap>(24 * 1024 * 1024) { override fun sizeOf(k: String, v: Bitmap) = v.byteCount }
    private lateinit var app: Context
    fun init(c: Context) { app = c.applicationContext }
    fun dir(c: Context) = File(c.filesDir, "calcomanias").apply { mkdirs() }
    fun file(c: Context, name: String) = File(dir(c), name.replace(Regex("[^a-z0-9]"), "") + ".webp")
    fun title(s: Sticker) = when (s.kind) { Sticker.TEXT -> s.value; Sticker.PHOTO -> "Foto"; else -> shapes.firstOrNull { it.first == s.value }?.second ?: "Figura" }

    /** Una calcomanía sola, sin girar, del tamaño en que se ve mejor. */
    fun one(c: Context, s: Sticker): Bitmap? {
        val key = "${s.kind}${s.value}${s.color}${s.edge}"; synchronized(made) { made.get(key)?.let { return it } }; val room = if (s.edge) 26 else 4
        val core: Bitmap = when (s.kind) {
            Sticker.PHOTO -> BitmapFactory.decodeFile(file(c, s.value).path) ?: return null
            Sticker.TEXT -> { val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.head; textSize = 200f; color = s.color; textAlign = Paint.Align.CENTER }; val l = s.value.split('\n').ifEmpty { return null }; val w = l.maxOf { p.measureText(it) }.coerceAtLeast(20f); val k = (900f / w).coerceAtMost(1f); p.textSize = 200f * k; val h = p.textSize * 1.02f; Bitmap.createBitmap((w * k + 12).toInt(), (h * l.size + 12).toInt(), Bitmap.Config.ARGB_8888).also { b -> val cv = Canvas(b); l.forEachIndexed { i, t -> cv.drawText(t, b.width / 2f, 6 + h * (i + 0.80f), p) } } }
            else -> { val d = c.getDrawable(shapes.firstOrNull { it.first == s.value }?.third ?: return null)!!.mutate(); d.setTint(s.color); Bitmap.createBitmap(420, 420, Bitmap.Config.ARGB_8888).also { d.setBounds(0, 0, 420, 420); d.draw(Canvas(it)) } }
        }
        val o = Bitmap.createBitmap(core.width + room * 2, core.height + room * 2, Bitmap.Config.ARGB_8888); val cv = Canvas(o); val p = Paint(Paint.FILTER_BITMAP_FLAG)
        if (s.edge) { p.colorFilter = PorterDuffColorFilter(if (s.kind != Sticker.PHOTO && android.graphics.Color.luminance(s.color) > 0.75f) 0xFF14162A.toInt() else -1, PorterDuff.Mode.SRC_IN); for (i in 0 until 32) { val a = i * 0.19635f; for (r in listOf(0.5f, 1f)) cv.drawBitmap(core, room + cos(a) * (room - 4) * r, room + sin(a) * (room - 4) * r, p) }; p.colorFilter = null }
        cv.drawBitmap(core, room.toFloat(), room.toFloat(), p); synchronized(made) { made.put(key, o) }; return o
    }
    /** Ancho y alto que ocupa en el dibujo del control. */
    fun measure(c: Context, s: Sticker): Pair<Float, Float> { val b = one(c, s) ?: return s.size to s.size; val k = s.size / maxOf(b.width, b.height); return b.width * k to b.height * k }
    /** Todas las de un lado en una sola imagen, del tamaño del control. */
    fun sheet(c: Context, l: List<Sticker>): Bitmap {
        val o = Bitmap.createBitmap((400 * S).toInt(), (290 * S).toInt(), Bitmap.Config.ARGB_8888); val cv = Canvas(o); cv.scale(S, S); val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        for (s in l) { val b = one(c, s) ?: continue; val k = s.size / maxOf(b.width, b.height); cv.save(); cv.translate(s.x, s.y); cv.rotate(s.turn); cv.scale(if (s.flip) -k else k, k); cv.drawBitmap(b, -b.width / 2f, -b.height / 2f, p); cv.restore() }
        return o
    }
    /** Guarda una foto para pegarla. Si el fondo es liso se puede quitar. Regresa el nombre con que quedó. */
    fun save(c: Context, u: Uri, cut: Boolean): String? = runCatching {
        val src = ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, u)) { d, i, _ -> d.setTargetSampleSize(maxOf(1, maxOf(i.size.width, i.size.height) / 900)); d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; d.isMutableRequired = true }.let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, true) }
        val k = 640f / maxOf(src.width, src.height); var b = if (k < 1f) Bitmap.createScaledBitmap(src, (src.width * k).toInt().coerceAtLeast(1), (src.height * k).toInt().coerceAtLeast(1), true).copy(Bitmap.Config.ARGB_8888, true) else src; b.setHasAlpha(true); if (cut) b = clean(b); b = trim(b)
        val name = System.currentTimeMillis().toString(36); file(c, name).outputStream().use { b.compress(Bitmap.CompressFormat.WEBP_LOSSY, 88, it) }; name
    }.onFailure { Report.note("Calcomanía: $it") }.getOrNull()
    /** Borra desde las orillas todo lo que se parezca al color de la orilla. */
    private fun clean(b: Bitmap): Bitmap {
        val w = b.width; val h = b.height; val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h); val gone = BooleanArray(w * h); val q = IntArray(w * h); var a = 0; var z = 0
        fun far(c: Int, d: Int): Int { val r = (c shr 16 and 255) - (d shr 16 and 255); val g = (c shr 8 and 255) - (d shr 8 and 255); val l = (c and 255) - (d and 255); return r * r * 2 + g * g * 4 + l * l * 2 }
        val edge = ArrayList<Int>(); for (x in 0 until w) { edge.add(x); edge.add((h - 1) * w + x) }; for (y in 0 until h) { edge.add(y * w); edge.add(y * w + w - 1) }
        // El color de fondo es el que más se repite en la orilla.
        val tally = HashMap<Int, Int>(); for (i in edge) { val k = px[i] and 0xE0E0E0; tally[k] = (tally[k] ?: 0) + 1 }; val top = tally.maxBy { it.value }.key; val ok = edge.filter { px[it] and 0xE0E0E0 == top }; val mean = ok.let { l -> (l.sumOf { px[it] shr 16 and 255 } / l.size shl 16) or (l.sumOf { px[it] shr 8 and 255 } / l.size shl 8) or (l.sumOf { px[it] and 255 } / l.size) }
        for (i in edge) if (!gone[i] && far(px[i], mean) < 9000) { gone[i] = true; q[z++] = i }
        while (a < z) { val i = q[a++]; val x = i % w; for (n in intArrayOf(if (x > 0) i - 1 else -1, if (x < w - 1) i + 1 else -1, i - w, i + w)) if (n in 0 until w * h && !gone[n] && far(px[n], mean) < 9000) { gone[n] = true; q[z++] = n } }
        for (i in px.indices) if (gone[i]) px[i] = 0 else { val x = i % w; var near = 0; if (x > 0 && gone[i - 1]) near++; if (x < w - 1 && gone[i + 1]) near++; if (i >= w && gone[i - w]) near++; if (i < w * (h - 1) && gone[i + w]) near++; if (near > 0) px[i] = (px[i] and 0xFFFFFF) or ((255 - near * 55) shl 24) }
        b.setPixels(px, 0, w, 0, 0, w, h); return b
    }
    /** Quita lo vacío de alrededor. */
    private fun trim(b: Bitmap): Bitmap {
        val w = b.width; val h = b.height; val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h); var l = w; var t = h; var r = -1; var d = -1
        for (y in 0 until h) for (x in 0 until w) if (px[y * w + x] ushr 24 > 20) { if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > d) d = y }
        return if (r < l || l == 0 && t == 0 && r == w - 1 && d == h - 1) b else Bitmap.createBitmap(b, l, t, r - l + 1, d - t + 1)
    }
    fun json(): JSONObject = JSONObject().also { j -> dir(app).listFiles()?.filter { it.length() < 400_000 }?.take(30)?.forEach { j.put(it.name.removeSuffix(".webp"), Base64.encodeToString(it.readBytes(), Base64.NO_WRAP)) } }
    fun import(j: JSONObject) { for (k in j.keys().asSequence().take(30).toList()) runCatching { val b = Base64.decode(j.getString(k), Base64.DEFAULT); if (b.size < 600_000 && BitmapFactory.decodeByteArray(b, 0, b.size) != null) file(app, k).writeBytes(b) } }
}
