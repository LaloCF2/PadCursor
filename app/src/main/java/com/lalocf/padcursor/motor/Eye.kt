package com.lalocf.padcursor.motor

import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Parcel
import android.os.SystemClock
import android.view.Surface
import com.lalocf.padcursor.core.Tint
import kotlin.math.max
import kotlin.math.min

/**
 * Mira la pantalla en chiquito mientras se juega y saca unos cuantos números: cuánto se ve del color de la vida, qué tan roja y
 * qué tan brillante está. La imagen se queda en este proceso y se tira en el momento; a la app solo le llegan los números.
 */
class Eye(private val cb: IBinder, private val display: Int, private val w: Int, private val h: Int, private val zones: FloatArray, private val colors: IntArray) {
    private var reader: ImageReader? = null; private var shown: VirtualDisplay? = null; private val th = HandlerThread("mirar").apply { start() }; private val hd = Handler(th.looper); private val tints = colors.map { Tint(it) }
    @Volatile private var open = true; private var last = 0L; private var frames = 0; private var since = 0L; private var fps = 0f
    /** Los últimos puntos leídos, por si la app pide ver un pedazo. */
    private var peek: FloatArray? = null; private var got: IntArray? = null; private val lock = Object()

    fun start(): String {
        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3); reader = r; r.setOnImageAvailableListener({ x -> runCatching { x.acquireLatestImage()?.use { see(it) } } }, hd)
        val m = DisplayManager::class.java.getMethod("createVirtualDisplay", String::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Surface::class.java)
        shown = try { m.invoke(null, "PadCursor", w, h, display, r.surface) as VirtualDisplay? } catch (e: Exception) { close(); return "${e.cause ?: e}" }
        return if (shown == null) { close(); "Android no dejó mirar la pantalla" } else ""
    }
    private fun see(i: Image) {
        if (!open) return; val t = SystemClock.uptimeMillis(); frames++; if (since == 0L) since = t; if (t - since >= 1000) { fps = frames * 1000f / (t - since); frames = 0; since = t }
        val p = i.planes[0]; val b = p.buffer; val rs = p.rowStride; val ps = p.pixelStride
        fun px(x: Int, y: Int): Int { val o = y * rs + x * ps; return (b.get(o).toInt() and 255 shl 16) or (b.get(o + 1).toInt() and 255 shl 8) or (b.get(o + 2).toInt() and 255) }
        fun grab(z: FloatArray, o: Int, mw: Int, mh: Int): IntArray { val x0 = (z[o] * w).toInt().coerceIn(0, w - 1); val y0 = (z[o + 1] * h).toInt().coerceIn(0, h - 1); val x1 = (z[o + 2] * w).toInt().coerceIn(x0 + 1, w); val y1 = (z[o + 3] * h).toInt().coerceIn(y0 + 1, h); val nx = min(mw, x1 - x0); val ny = min(mh, y1 - y0); val a = IntArray(2 + nx * ny); a[0] = nx; a[1] = ny; for (y in 0 until ny) for (x in 0 until nx) a[2 + y * nx + x] = px(x0 + (x1 - x0) * x / nx, y0 + (y1 - y0) * y / ny); return a }
        synchronized(lock) { peek?.let { got = grab(it, 0, 150, 90); peek = null; lock.notifyAll() } }
        if (t - last < 24) return; last = t; val out = FloatArray(3 + tints.size)
        // Rojo solo en las orillas: ahí pintan los juegos el aviso de que te pegaron.
        var red = 0f; var n = 0; var lum = 0f; var m = 0; for (y in 0 until 14) for (x in 0 until 24) { val c = px((x * 2 + 1) * w / 48, (y * 2 + 1) * h / 28); val r = c shr 16 and 255; val g = c shr 8 and 255; val bl = c and 255; lum += (r * 0.3f + g * 0.59f + bl * 0.11f) / 255f; m++; if (x < 3 || x > 20 || y < 2 || y > 11) { red += max(0, r - max(g, bl)) / 255f; n++ } }
        out[0] = fps; out[1] = red / n; out[2] = lum / m; for (k in tints.indices) { val a = grab(zones, k * 4, 120, 60); var q = 0; for (j in 2 until a.size) if (tints[k].like(a[j])) q++; out[3 + k] = q / (a.size - 2f) }
        val d = Parcel.obtain(); try { d.writeFloatArray(out); cb.transact(6, d, null, IBinder.FLAG_ONEWAY) } catch (_: Exception) { hd.post { close() } } finally { d.recycle() }
    }
    /** Un pedazo de lo que se ve ahora, para marcar la barra: ancho, alto y sus puntos. Si la pantalla está quieta espera un momento. */
    fun look(z: FloatArray): IntArray? { synchronized(lock) { got = null; peek = z; runCatching { shown?.let { it.surface = null; it.surface = reader?.surface } }; val end = SystemClock.uptimeMillis() + 500; while (got == null && SystemClock.uptimeMillis() < end) lock.wait(60); return got } }
    fun close() { if (!open) return; open = false; runCatching { shown?.release() }; runCatching { reader?.close() }; th.quitSafely() }
}
