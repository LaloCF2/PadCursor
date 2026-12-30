package com.lalocf.padcursor.service

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.motor.Motor
import java.util.concurrent.Executors

/** Lo que suena en el equipo, medido una sola vez para todos los que lo usan: la luz y la vibración. Nunca el micrófono. */
class Hearing(private val changed: () -> Unit) {
    /** Graves, medios y agudos de 0 a 1 contra lo fuerte que ha sonado hace poco, si cayó un golpe, y el volumen de verdad. */
    fun interface To { fun heard(low: Float, mid: Float, high: Float, hit: Boolean, loud: Float) }
    private val h = Handler(Looper.getMainLooper()); private val ops = Executors.newSingleThreadExecutor(); private val who = LinkedHashMap<String, To>(); private var listening = false; private var deafAt = -99_999L
    /** Por qué no se pudo oír, para decirlo en la app. */
    var problem: String? = null; private set
    fun want(name: String, to: To?) { if (to == null) who.remove(name) else who[name] = to; run() }
    /** Por si el modo avanzado regresó o ya toca volver a intentar. */
    fun again() = run()
    private fun run() {
        val go = who.isNotEmpty() && Motor.ready && (listening || SystemClock.uptimeMillis() - deafAt > 30_000); if (go == listening) return; listening = go
        // Android tarda un momento en abrir y cerrar esto: se hace aparte para no trabar el cursor.
        if (!go) { ops.execute { Motor.hear(null) }; return }
        ops.execute {
            val r = Motor.hear { a, b, c, hit, l -> h.post { if (listening) for (t in who.values.toList()) t.heard(a / 255f, b / 255f, c / 255f, hit, l / 1000f) } }
            h.post { if (problem != r || r == null) Report.note("Oír lo que suena: ${r ?: "listo"}"); problem = r; if (r != null) { listening = false; deafAt = SystemClock.uptimeMillis() }; changed() }
        }
    }
    /** Se perdió el modo avanzado. */
    fun lost() { listening = false; deafAt = -99_999L }
    fun close() { who.clear(); if (listening) { listening = false; ops.execute { Motor.hear(null) } }; ops.shutdown(); h.removeCallbacksAndMessages(null) }
}
