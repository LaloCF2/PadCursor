package com.lalocf.padcursor.service

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.lalocf.padcursor.core.Heard
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.motor.Ear
import com.lalocf.padcursor.motor.Motor
import java.util.concurrent.Executors

/** Lo que suena en el equipo, medido una sola vez para todos los que lo usan: la luz y la vibración. Nunca el micrófono. */
class Hearing(private val changed: () -> Unit) {
    /** Graves, medios y agudos de 0 a 1 contra lo fuerte que ha sonado hace poco, si cayó un golpe, y el volumen de verdad. */
    fun interface To { fun heard(low: Float, mid: Float, high: Float, hit: Boolean, loud: Float) }
    /** Cada 10 ms y con detalle. [pcm] solo llega mientras se enseña un sonido. */
    fun interface Fine { fun heard(h: Heard, pcm: ByteArray?) }
    private val h = Handler(Looper.getMainLooper()); private val ops = Executors.newSingleThreadExecutor(); private val who = LinkedHashMap<String, To>(); private val near = LinkedHashMap<String, Pair<Fine, Int>>(); private var listening = -1; private var deafAt = -99_999L
    /** Por qué no se pudo oír, para decirlo en la app. */
    var problem: String? = null; private set
    fun want(name: String, to: To?) { if (to == null) who.remove(name) else who[name] = to; run() }
    fun wantFine(name: String, to: Fine?, stereo: Boolean = false, pcm: Boolean = false) { if (to == null) near.remove(name) else near[name] = to to (Ear.FINE or (if (stereo) Ear.STEREO else 0) or if (pcm) Ear.PCM else 0); run() }
    /** Por si el modo avanzado regresó o ya toca volver a intentar. */
    fun again() = run()
    private var closed = false
    private fun run() {
        if (closed) return
        val how = near.values.fold(0) { a, b -> a or b.second }; val any = who.isNotEmpty() || near.isNotEmpty()
        val go = if (any && Motor.ready && (listening >= 0 || SystemClock.uptimeMillis() - deafAt > 30_000)) how else -1; if (go == listening) return; listening = go
        // Android tarda un momento en abrir y cerrar esto: se hace aparte para no trabar el cursor.
        if (go < 0) { ops.execute { Motor.hear(f = null) }; return }
        ops.execute {
            if (listening != go) return@execute
            val r = Motor.hear(go, { x, pcm -> h.post { if (listening >= 0) for (t in near.values.toList()) t.first.heard(x, pcm) } }) { a, b, c, hit, l -> h.post { if (listening >= 0) for (t in who.values.toList()) t.heard(a / 255f, b / 255f, c / 255f, hit, l / 1000f) } }
            h.post { if (problem != r || r == null) Report.note("Oír lo que suena: ${r ?: "listo"}"); problem = r; if (r != null && listening == go) { listening = -1; deafAt = SystemClock.uptimeMillis() }; changed() }
        }
    }
    /** Se perdió el modo avanzado. */
    fun lost() { listening = -1; deafAt = -99_999L }
    fun close() { if (closed) return; closed = true; who.clear(); near.clear(); if (listening >= 0) { listening = -1; ops.execute { Motor.hear(f = null) } }; ops.shutdown(); h.removeCallbacksAndMessages(null) }
}
