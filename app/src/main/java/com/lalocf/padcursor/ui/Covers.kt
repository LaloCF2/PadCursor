package com.lalocf.padcursor.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.util.LruCache
import com.lalocf.padcursor.core.Apps
import com.lalocf.padcursor.core.Report
import java.io.File
import java.util.concurrent.Executors

/** La portada de un juego: o una foto escogida por el usuario, o su propio ícono separado en dos capas para darle profundidad. */
class Cover(val photo: Bitmap?, val back: Bitmap?, val front: Bitmap?, val a: Int, val b: Int)

class Covers(private val ctx: Context, private val ready: () -> Unit) {
    private val got = object : LruCache<String, Cover>(28) {}; private val asked = HashSet<String>(); private val ops = Executors.newFixedThreadPool(2); private val main = android.os.Handler(android.os.Looper.getMainLooper())
    fun of(pkg: String): Cover? { got.get(pkg)?.let { return it }; if (asked.add(pkg)) ops.execute { val c = runCatching { make(pkg) }.onFailure { Report.note("Portada de $pkg: $it") }.getOrNull(); main.post { asked.remove(pkg); if (c != null) { got.put(pkg, c); ready() } } }; return null }
    fun drop(pkg: String) { got.remove(pkg) }
    fun close() { ops.shutdownNow(); got.evictAll() }
    private fun make(pkg: String): Cover {
        val icon = Apps.icon(ctx, pkg); val (a, b) = tones(icon); val f = file(ctx, pkg); if (f.isFile) BitmapFactory.decodeFile(f.path)?.let { val t = tones(android.graphics.drawable.BitmapDrawable(ctx.resources, it)); return Cover(it, null, null, t.first, t.second) }
        if (icon is AdaptiveIconDrawable) { val g = icon.background; val h = icon.foreground; if (g != null && h != null) return Cover(null, draw(g, 384), draw(h, 648), a, b) }
        return Cover(null, null, draw(icon, 400), a, b)
    }
    private fun draw(d: Drawable, s: Int): Bitmap { val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888); d.setBounds(0, 0, s, s); d.draw(Canvas(b)); return b }
    /** Los dos colores que más se notan. */
    private fun tones(d: Drawable): Pair<Int, Int> {
        val b = draw(d, 32); val px = IntArray(1024); b.getPixels(px, 0, 32, 0, 0, 32, 32); b.recycle(); val sum = FloatArray(24); val sat = FloatArray(24); val lum = FloatArray(24); val v = FloatArray(3); var gray = 0f; var n = 0
        for (p in px) { if (Color.alpha(p) < 120) continue; Color.colorToHSV(p, v); n++; gray += v[2]; val w = v[1] * (0.3f + 0.7f * v[2]); if (w < 0.1f) continue; val i = (v[0] / 15f).toInt().coerceIn(0, 23); sum[i] += w; sat[i] += v[1] * w; lum[i] += v[2] * w }
        val i = sum.indices.maxBy { sum[it] }; if (sum[i] < 12f) { val g = if (n == 0) 0.5f else gray / n; return Color.HSVToColor(floatArrayOf(225f, 0.35f, 0.35f + 0.4f * g)) to Color.HSVToColor(floatArrayOf(250f, 0.4f, 0.3f)) }
        fun c(k: Int) = Color.HSVToColor(floatArrayOf(k * 15f + 7f, (sat[k] / sum[k]).coerceIn(0.45f, 0.95f), (lum[k] / sum[k]).coerceIn(0.45f, 0.95f)))
        val j = sum.indices.filter { minOf(Math.abs(it - i), 24 - Math.abs(it - i)) > 2 }.maxBy { sum[it] }
        return c(i) to if (sum[j] > sum[i] * 0.12f) c(j) else Color.HSVToColor(floatArrayOf((i * 15f + 40f) % 360f, 0.7f, 0.5f))
    }
    companion object {
        fun file(c: Context, pkg: String) = File(File(c.filesDir, "portadas").apply { mkdirs() }, "$pkg.jpg")
        /** Recorta la foto al tamaño de una portada y la guarda. */
        fun save(c: Context, pkg: String, u: Uri): Boolean = runCatching {
            val src = ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, u)) { d, i, _ -> val k = maxOf(1, minOf(i.size.width / 600, i.size.height / 800)); d.setTargetSampleSize(k); d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }
            val o = Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888); val s = maxOf(600f / src.width, 800f / src.height); val cv = Canvas(o); cv.translate(300f - src.width * s / 2, 400f - src.height * s / 2); cv.scale(s, s); cv.drawBitmap(src, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
            file(c, pkg).outputStream().use { o.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        }.onFailure { Report.note("Portada: $it") }.isSuccess
    }
}
