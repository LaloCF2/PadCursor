package com.lalocf.padcursor.service

import android.app.Notification
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Knock
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report

/** Cómo avisa una app en el control: qué vibra y de qué color destella (0 = del color de la app no se toca la luz). */
class AlertStyle(val knock: Knock, val color: Int, val buzz: String = "") {
    val line get() = "${knock.name}|$color|$buzz"
    companion object { fun of(pkg: String): AlertStyle? { val p = Prefs.alertLine(pkg)?.split('|') ?: return null; return AlertStyle(Knock.values().firstOrNull { it.name == p[0] } ?: Knock.TWO, p.getOrNull(1)?.toIntOrNull() ?: 0, p.getOrNull(2).orEmpty()) } }
}

/** Avisos de las apps en el control, y la búsqueda del control perdido. Nunca se lee ni se guarda lo que dice un aviso. */
class Alerts(private val sv: PadService) {
    private val h = Handler(Looper.getMainLooper()); private val last = HashMap<String, Long>()

    fun on(e: AccessibilityEvent) {
        if (!Prefs.alerts || !Pad.connected || com.lalocf.padcursor.core.Night.quiet || (!Prefs.alertsInGame && (sv.inGame || sv.touching))) return
        val pkg = e.packageName?.toString() ?: return; val a = AlertStyle.of(pkg) ?: return
        val n = e.parcelableData as? Notification ?: return   // Los avisos cortos de abajo también llegan por aquí: esos no cuentan.
        if (n.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE) != 0) return
        val now = SystemClock.uptimeMillis(); if (now - (last[pkg] ?: -9999L) < 2500) return; last[pkg] = now
        Report.note("Aviso en el control: $pkg, ${a.knock}"); show(a)
    }
    fun show(a: AlertStyle) { val w = com.lalocf.padcursor.core.Buzz.of(a.buzz); if (w != null) sv.extras.thrill.play(w, 1f) else Rumble.beat(sv, a.knock.beat); if (a.color != 0) sv.extras.alarm(a.color, 1700) }

    // ---- Encontrar mi control
    private var until = 0L
    val finding get() = until != 0L
    fun find() {
        if (!Pad.connected) { sv.toast("Solo se puede si está prendido y conectado", R.drawable.ic_find); return }
        if (finding) { found(); return }
        if (!Pad.hasRumble && !Pad.hasLight) { sv.toast("Android no puede hacer vibrar ni brillar este control", R.drawable.ic_find); return }
        until = SystemClock.uptimeMillis() + 60_000; Report.note("Buscando el control"); sv.toast("Buscando tu control. Presiona un botón al hallarlo", R.drawable.ic_find); ring.run(); sv.stateChanged()
    }
    private val ring = object : Runnable { override fun run() { if (SystemClock.uptimeMillis() > until || !Pad.connected) { found(false); return }; Rumble.raw(100, 100, 650); sv.extras.alarm(Color.WHITE, 1300); h.postDelayed(this, 1150) } }
    fun found(say: Boolean = true) { if (!finding) return; until = 0L; h.removeCallbacks(ring); Rumble.raw(0, 0, 0); sv.extras.alarm(0, 0); if (say) sv.toast("¡Aquí estaba!", R.drawable.ic_check); sv.stateChanged() }
    fun stop() { h.removeCallbacksAndMessages(null); until = 0L }
}
