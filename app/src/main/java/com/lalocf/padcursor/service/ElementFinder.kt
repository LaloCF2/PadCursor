package com.lalocf.padcursor.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Point
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.util.concurrent.Executors
import kotlin.math.abs

/** Busca botones y campos en la pantalla para que la cruceta salte de uno a otro. */
class ElementFinder(private val service: AccessibilityService) {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var cache: List<Rect> = emptyList()
    @Volatile private var cacheAt = 0L
    @Volatile private var cacheDisplay = -1
    @Volatile private var working = false

    fun invalidate() { cacheAt = 0 }
    fun close() { worker.shutdownNow() }

    fun jump(displayId: Int, fromX: Int, fromY: Int, dx: Int, dy: Int, result: (Point?) -> Unit) {
        if (working) return
        working = true
        worker.execute {
            val target = runCatching {
                if (cacheDisplay != displayId || SystemClock.uptimeMillis() - cacheAt > 900) {
                    cache = collect(displayId); cacheAt = SystemClock.uptimeMillis(); cacheDisplay = displayId
                }
                nearest(cache, fromX, fromY, dx, dy)
            }.getOrNull()
            main.post { working = false; result(target) }
        }
    }

    /** Rectángulo del campo donde se está escribiendo, para no taparlo con el teclado. */
    fun focusedField(result: (Rect?) -> Unit) {
        worker.execute {
            val r = runCatching {
                service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }?.let { n -> Rect().also { n.getBoundsInScreen(it) } }
            }.getOrNull()
            main.post { result(r) }
        }
    }

    private fun collect(displayId: Int): List<Rect> {
        val windows = service.windowsOnAllDisplays.get(displayId) ?: return emptyList()
        val out = ArrayList<Rect>()
        val above = ArrayList<Rect>()
        val limit = SystemClock.uptimeMillis() + 350
        for (w in windows) {
            if (w.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue
            val wb = Rect(); w.getBoundsInScreen(wb)
            val root = w.root
            if (root != null) {
                val stack = ArrayDeque<AccessibilityNodeInfo>(); stack.add(root)
                while (stack.isNotEmpty() && out.size < 500 && SystemClock.uptimeMillis() < limit) {
                    val n = stack.removeLast()
                    if (!n.isVisibleToUser) continue
                    if (n.isClickable || n.isEditable || n.isCheckable || n.isLongClickable) {
                        val r = Rect(); n.getBoundsInScreen(r)
                        val cx = r.centerX(); val cy = r.centerY()
                        val whole = r.width() > wb.width() * 0.95 && r.height() > wb.height() * 0.9
                        if (r.width() > 6 && r.height() > 6 && !whole && wb.contains(cx, cy) && above.none { it.contains(cx, cy) }) out.add(r)
                    }
                    for (i in 0 until n.childCount) n.getChild(i)?.let { stack.add(it) }
                }
            }
            above.add(wb)
        }
        return out
    }

    private fun nearest(all: List<Rect>, x: Int, y: Int, dx: Int, dy: Int): Point? {
        var best: Rect? = null; var bestScore = Float.MAX_VALUE
        for (r in all) {
            val ox = r.centerX() - x; val oy = r.centerY() - y
            val along = if (dx != 0) ox * dx else oy * dy
            // Distancia de lado: 0 si el renglón o columna del elemento cruza al cursor.
            val across = if (dx != 0) gap(y, r.top, r.bottom) else gap(x, r.left, r.right)
            if (along < 8) continue
            val score = along + across * 2.4f + abs(if (dx != 0) oy else ox) * 0.15f
            if (score < bestScore) { bestScore = score; best = r }
        }
        return best?.let { Point(it.centerX(), it.centerY()) }
    }
    private fun gap(v: Int, a: Int, b: Int) = if (v < a) a - v else if (v > b) v - b else 0
}
