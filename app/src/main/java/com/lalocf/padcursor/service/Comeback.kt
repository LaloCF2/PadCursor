package com.lalocf.padcursor.service

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PerPad
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.motor.Motor

/**
 * Hace que el control vuelva a conectarse con solo prenderlo. Al apagarlo desde aquí, Android deja de contestarle; por eso se
 * recuerda su dirección y se pide de nuevo la conexión, sobre todo cuando se prende la pantalla, que es cuando se va a usar.
 */
class Comeback(private val sv: PadService) {
    private val h = Handler(Looper.getMainLooper()); private var tries = 0; private var last = 0L
    /** Dirección del que se está esperando, o vacío. */
    var waiting = ""; private set
    val ready get() = waiting.isNotEmpty() && Motor.padStage() != 1

    /** Se acaba de apagar desde PadCursor. El motor ya lo deja listo; aquí se insiste un rato por si acaso. */
    fun left(address: String) { if (address.isEmpty()) return; Prefs.padLast = address; if (!Prefs.padBack) return; waiting = address; tries = 0; last = SystemClock.uptimeMillis(); h.removeCallbacks(tick); h.postDelayed(tick, 70_000) }
    private val tick = object : Runnable { override fun run() { if (waiting.isEmpty()) return; if (Pad.connected) { arrived(); return }; ask(); if (++tries < 8) h.postDelayed(this, 75_000) } }
    private fun ask(): String? {
        if (!Motor.ready || waiting.isEmpty() || Motor.padStage() == 1) return null
        last = SystemClock.uptimeMillis(); val r = Motor.padJoin(waiting); Report.note("Esperar al control: $r"); if (r == "ya no está vinculado") waiting = ""; return r
    }
    /** Al prender la pantalla se busca el último control que se usó. */
    fun awake() {
        if (!Prefs.padBack || Pad.connected) return; if (waiting.isEmpty()) waiting = Prefs.padLast
        if (waiting.isNotEmpty() && SystemClock.uptimeMillis() - last > 25_000) h.postDelayed({ if (!Pad.connected) ask() }, 400)
    }
    fun arrived() {
        h.removeCallbacks(tick); if (waiting.isNotEmpty()) Report.note("El control volvió"); waiting = ""
        // Se apunta su dirección, para poder llamarlo otro día.
        h.postDelayed({ val d = Pad.device; if (d != null && Motor.ready) { val n = Pad.nameOf(d); val l = Motor.padBonds().filter { it.on }; (l.firstOrNull { it.name == n } ?: l.singleOrNull())?.let { Prefs.padLast = it.address; PerPad.setAddress(PerPad.idOf(d), it.address) } } }, 2500)
    }
    /** Pedido a mano desde la app. */
    fun call(address: String): String { waiting = address; tries = 0; h.removeCallbacks(tick); h.postDelayed(tick, 40_000); return ask() ?: if (Motor.ready) "espera" else "sin modo avanzado" }
    fun close() = h.removeCallbacksAndMessages(null)
}
