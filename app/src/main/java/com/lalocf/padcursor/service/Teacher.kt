package com.lalocf.padcursor.service

import android.content.Intent
import android.os.Handler
import android.os.Looper
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Heard
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Print
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.core.Spectrum
import com.lalocf.padcursor.motor.Motor

/** Los últimos segundos de un juego, solo mientras se le enseña un sonido. Vive en memoria y se tira al terminar. */
class Clip(val pkg: String, val frames: List<ByteArray>, val jump: FloatArray, val loud: FloatArray, val pcm: ShortArray) {
    val size get() = frames.size
    /** Dónde empieza cada sonido, del más reciente al más viejo. */
    val starts: List<Int> by lazy { val top = (loud.maxOrNull() ?: 0f).coerceAtLeast(0.004f); val l = ArrayList<Int>(); for (i in 2 until size - 8) { if (jump[i] < 1.25f) continue; var p = 0f; for (k in i until minOf(size, i + 8)) p = maxOf(p, loud[k]); if (p < top * 0.06f) continue; val was = l.lastOrNull(); if (was != null && i - was < 12) { if (jump[i] > jump[was] * 1.6f) l[l.size - 1] = i } else l.add(i) }; l.reversed().take(24) }
    /** Cuántos cuadros dura el que empieza en [at]. */
    fun length(at: Int): Int { var p = 0f; for (k in at until minOf(size, at + 12)) p = maxOf(p, loud[k]); var end = at + Print.LESS; var low = 0; for (k in at until minOf(size, at + 90)) { if (loud[k] > p * 0.14f) { end = k; low = 0 } else if (++low > 6) break }; return (end - at + 1).coerceIn(Print.LESS, 90) }
    fun print(at: Int) = Print.of(frames, at, length(at).coerceAtMost(Print.MAX))
    fun sound(at: Int): ShortArray { val a = ((at - 3) * Spectrum.HOP).coerceAtLeast(0); return pcm.copyOfRange(a, ((at + length(at) + 12) * Spectrum.HOP).coerceIn(a, pcm.size)) }
}

class Teacher(private val sv: PadService, private val ears: Hearing) {
    companion object { var clip: Clip? = null; private const val KEEP = 1400 }
    private val h = Handler(Looper.getMainLooper()); private val frames = ArrayDeque<ByteArray>(); private val jump = ArrayDeque<Float>(); private val loud = ArrayDeque<Float>(); private val pcm = ArrayDeque<ByteArray>(); private var pkg = ""; private val down = HashSet<PadButton>(); private var marked = false
    var on = false; private set
    fun start(app: String) { stop(); pkg = app; on = true; marked = false; Report.note("Enseñar un sonido: $app"); ears.wantFine("enseñar", { x, p -> take(x, p) }, pcm = true); h.postDelayed(tired, 10 * 60_000L); sv.stateChanged() }
    private val tired = Runnable { if (on) { stop(); sv.toast("Dejé de oír para enseñar el sonido", R.drawable.ic_ear) } }
    private fun take(x: Heard, p: ByteArray?) { if (!on || p == null) return; frames.addLast(x.bands); jump.addLast(x.jump); loud.addLast(x.loud); pcm.addLast(p); if (frames.size > KEEP) { frames.removeFirst(); jump.removeFirst(); loud.removeFirst(); pcm.removeFirst() } }
    /** Los dos joysticks a la vez: ese fue. Regresa true si el botón ya no debe llegarle a nadie. */
    fun key(b: PadButton, press: Boolean): Boolean { if (b != PadButton.L3 && b != PadButton.R3) return false; if (!press) { down.remove(b); return marked }; down.add(b); if (down.size < 2) return false; mark(); return true }
    fun mark() {
        if (!on || marked) return; marked = true; sv.buzz(com.lalocf.padcursor.core.Feel.CLICK)
        // Un poco más, por si el sonido todavía no termina.
        h.postDelayed({ val n = frames.size; if (n < 30) { marked = false; down.clear(); sv.toast(if (Motor.ready) "Todavía no oigo nada. Revisa que el juego tenga sonido" else "Falta el modo avanzado", R.drawable.ic_ear); return@postDelayed }
            val all = ShortArray(n * Spectrum.HOP); pcm.forEachIndexed { i, b -> for (k in 0 until Spectrum.HOP) all[i * Spectrum.HOP + k] = ((b[k * 2].toInt() and 255) or (b[k * 2 + 1].toInt() shl 8)).toShort() }
            clip = Clip(pkg, frames.toList(), jump.toFloatArray(), loud.toFloatArray(), all); Report.note("Sonido marcado: $n cuadros, ${clip!!.starts.size} sonidos"); stop()
            runCatching { sv.startActivity(Intent(sv, com.lalocf.padcursor.ui.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra("sheet", "sonido")) } }, 500)
    }
    fun stop() { on = false; h.removeCallbacks(tired); ears.wantFine("enseñar", null); frames.clear(); jump.clear(); loud.clear(); pcm.clear(); down.clear(); marked = false; sv.stateChanged() }
    fun close() { on = false; h.removeCallbacksAndMessages(null) }
}
