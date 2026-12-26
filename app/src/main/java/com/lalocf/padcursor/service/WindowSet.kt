package com.lalocf.padcursor.service

import android.app.ActivityOptions
import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityWindowInfo
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Apps
import com.lalocf.padcursor.core.Layout
import com.lalocf.padcursor.core.Layouts
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.core.WinSpot
import com.lalocf.padcursor.motor.Motor
import kotlin.concurrent.thread
import kotlin.math.abs

/** Guarda cómo están las ventanas de un monitor y las vuelve a abrir igual. */
class WindowSet(private val sv: PadService) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var turn = 0
    val busy get() = working; @Volatile private var working = false

    /** Las ventanas sueltas que se ven, de la de encima a la de abajo. */
    private fun now(): List<WinSpot> {
        val s = sv.stage ?: return emptyList(); val a = s.area(); val out = LinkedHashMap<String, Rect>(); val id = s.display.displayId
        val l = if (sv.pro) Motor.windows(id).map { it.pkg to it.bounds } else sv.windowsOnAllDisplays.get(id).orEmpty().filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.mapNotNull { w -> val b = Rect(); w.getBoundsInScreen(b); val p = w.root?.packageName?.toString(); if (p == null || (b.width() >= s.w * 0.97f && b.height() >= s.h * 0.8f)) null else p to b }
        for ((p, b) in l) if (p != sv.packageName && Apps.launch(sv, p) != null && p !in out && b.width() > 20 && b.height() > 20) out[p] = b
        val w = a.width().coerceAtLeast(1).toFloat(); val h = a.height().coerceAtLeast(1).toFloat()
        return out.map { (p, b) -> WinSpot(p, (b.left - a.left) / w, (b.top - a.top) / h, (b.right - a.left) / w, (b.bottom - a.top) / h) }.take(8)
    }
    /** Con id, cambia uno que ya existía. */
    fun save(id: Int = 0) {
        val l = now(); if (l.isEmpty()) { sv.toast("Aquí no hay ventanas sueltas, como las de DeX", R.drawable.ic_layouts); return }
        if (id > 0) { Layouts.replace(id, l); sv.toast("${Layouts.get(id)?.name} cambiado", R.drawable.ic_check); return }
        if (Layouts.all.size >= Layouts.MOST) { sv.toast("Ya tienes ${Layouts.MOST} acomodos. Borra uno primero", R.drawable.ic_layouts); return }
        val n = Layouts.add(l); Report.note("Acomodo guardado: ${l.joinToString { it.pkg }}"); sv.toast("${n.name} guardado, con ${l.size} ${if (l.size == 1) "ventana" else "ventanas"}", R.drawable.ic_check)
    }

    fun open(id: Int) {
        val l = Layouts.get(id) ?: run { sv.toast("Ese acomodo ya no existe", R.drawable.ic_layouts); return }; val s = sv.stage ?: return
        val a = s.area(); val d = s.display.displayId; val t = ++turn; val pro = sv.pro; working = true; sv.toast("Abriendo ${l.name}", R.drawable.ic_layouts)
        thread(name = "acomodo") {
            // De abajo hacia arriba, para que al final quede encima la misma.
            var good = 0; val t0 = SystemClock.uptimeMillis()
            for (w in l.wins.reversed()) { if (t != turn || PadService.instance !== sv) return@thread; if (runCatching { put(w, d, a, pro) }.getOrElse { e -> Report.note("Acomodo, ${w.pkg}: $e"); false }) good++ }
            Report.note("Acomodo ${l.name}: $good de ${l.wins.size}, ${SystemClock.uptimeMillis() - t0} ms")
            main.post { if (t == turn) { working = false; if (PadService.instance === sv) sv.toast(if (good == l.wins.size) "${l.name} listo" else if (good == 0) "Este equipo no dejó acomodarlas" else "Quedaron $good de ${l.wins.size}", if (good == l.wins.size) R.drawable.ic_check else R.drawable.ic_info) } }
        }
    }
    private fun put(w: WinSpot, d: Int, a: Rect, pro: Boolean): Boolean {
        val i = Apps.launch(sv, w.pkg) ?: return false
        val r = Rect((a.left + w.l * a.width()).toInt(), (a.top + w.t * a.height()).toInt(), (a.left + w.r * a.width()).toInt(), (a.top + w.b * a.height()).toInt())
        fun direct() = main.post { runCatching { sv.startActivity(Intent(i).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), ActivityOptions.makeBasic().setLaunchDisplayId(d).setLaunchBounds(r).toBundle()) }.onFailure { Report.note("Abrir ${w.pkg}: $it") } }
        if (!pro) { direct(); Thread.sleep(900); return true }
        val c = i.component?.flattenToShortString(); if (c == null) { direct(); Thread.sleep(900); return true }
        fun find() = Motor.windows(d).firstOrNull { it.pkg == w.pkg }
        fun wait(ms: Long): Motor.Win? { val end = SystemClock.uptimeMillis() + ms; while (SystemClock.uptimeMillis() < end) { find()?.let { return it }; Thread.sleep(110) }; return null }
        val said = Motor.openWindow(c, d); var win = wait(3000)
        // Hay equipos que no aceptan pedirla suelta desde afuera: se pide de la otra forma.
        if (win == null) { Report.note("Ventana ${w.pkg}: ${said?.takeLast(160)}"); direct(); win = wait(2500) }
        win ?: return false
        repeat(3) { Motor.canMove(win.task, r); Thread.sleep(170); val b = find()?.bounds; if (b != null && abs(b.left - r.left) + abs(b.top - r.top) < 24) return true }
        return true
    }
    fun stop() { turn++; working = false }
}
