package com.lalocf.padcursor.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityWindowInfo
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report

/**
 * Lupa redonda bajo el cursor, en cualquier pantalla. Se toma una imagen de la ventana unas tres veces por segundo
 * (lo más que permite Android) y al mover el cursor solo se recorre esa imagen, así que se ve fluida y gasta poco.
 */
class Lens(private val sv: PadService) {
    private val h = Handler(Looper.getMainLooper()); private var on = false; private var busy = false; private var bad = 0
    private val loop = object : Runnable { override fun run() { if (!on) return; shoot(); h.postDelayed(this, if (SystemClock.uptimeMillis() - movedAt < 1500) 345 else 1100) } }
    private var movedAt = 0L

    fun sync(want: Boolean) { if (want == on) return; on = want; bad = 0; h.removeCallbacks(loop); if (want) { follow() } else sv.stage?.lens?.hide() }
    fun follow() { if (!on) return; val s = sv.stage ?: return; movedAt = SystemClock.uptimeMillis(); val fresh = !s.lens.shown; s.lensAt(s.x, s.y); if (fresh) { h.removeCallbacks(loop); loop.run() } }
    /** El cursor se escondió: la lupa también, y no se toman más imágenes hasta que vuelva. */
    fun rest() { if (on) sv.stage?.lens?.hide() }
    fun off() = sync(false)

    private fun shoot() {
        val s = sv.stage ?: return; if (busy || !s.lens.shown) return
        val b = Rect(); val x = s.screenX.toInt(); val y = s.screenY.toInt()
        val w = sv.windowsOnAllDisplays.get(s.display.displayId)?.firstOrNull { it.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY && Rect().also { r -> it.getBoundsInScreen(r) }.contains(x, y) } ?: return
        w.getBoundsInScreen(b); busy = true
        try {
            sv.takeScreenshotOfWindow(w.id, sv.mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(r: AccessibilityService.ScreenshotResult) {
                    busy = false; bad = 0; val buf = r.hardwareBuffer; val m = Bitmap.wrapHardwareBuffer(buf, r.colorSpace); buf.close()
                    if (on && m != null && sv.stage === s) s.lens.image(m, b.left - s.offX, b.top - s.offY, b.width().toFloat() / m.width) else m?.recycle()
                }
                override fun onFailure(code: Int) {
                    busy = false; if (code == AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) return
                    if (++bad == 3) { Report.note("Lupa: error $code"); s.lens.image(null, 0f, 0f, 1f); sv.toast(if (code == AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW) "Esta app no deja agrandar su pantalla" else "La lupa no pudo ver esta ventana", R.drawable.ic_lens) }
                }
            })
        } catch (e: Exception) { busy = false; if (bad++ == 0) Report.note("Lupa: $e") }
    }
}
