package com.lalocf.padcursor.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.accessibility.AccessibilityWindowInfo
import java.util.concurrent.Executors
import kotlin.math.abs

/** Busca botones y campos en la pantalla para que la cruceta salte de uno a otro. */
class ElementFinder(private val service: AccessibilityService) {
    private val DIRECTIONS = listOf(AccessibilityAction.ACTION_SCROLL_DOWN, AccessibilityAction.ACTION_SCROLL_UP, AccessibilityAction.ACTION_SCROLL_LEFT, AccessibilityAction.ACTION_SCROLL_RIGHT)
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var cache: List<Rect> = emptyList()
    /** Los mismos elementos de cache, en el mismo orden. */
    private var nodes: List<AccessibilityNodeInfo> = emptyList()
    @Volatile private var cacheAt = 0L
    @Volatile private var cacheDisplay = -1
    @Volatile private var working = false

    fun invalidate() { cacheAt = 0 }
    fun close() { worker.shutdownNow() }

    fun jump(displayId: Int, fromX: Int, fromY: Int, dx: Int, dy: Int, result: (Rect?) -> Unit) {
        if (working) return
        working = true
        worker.execute {
            val target = runCatching {
                if (cache.isEmpty() || cacheDisplay != displayId || SystemClock.uptimeMillis() - cacheAt > 900) {
                    cache = collect(displayId)
                    // Si la app apenas está abriendo todavía no responde: se le da otra oportunidad.
                    if (cache.isEmpty()) { Thread.sleep(220); cache = collect(displayId) }
                    cacheAt = SystemClock.uptimeMillis(); cacheDisplay = displayId
                }
                nearest(cache, fromX, fromY, dx, dy)
            }.getOrNull()
            main.post { working = false; result(target) }
        }
    }

    /** Todos los botones y campos a la vista, sin repetidos ni los que ocupan media pantalla. */
    fun all(displayId: Int, result: (List<Rect>) -> Unit) = worker.execute {
        val l = runCatching {
            var c = collect(displayId); if (c.isEmpty()) { Thread.sleep(220); c = collect(displayId) }
            val m = service.windowsOnAllDisplays.get(displayId)?.firstOrNull()?.let { w -> Rect().also { r -> service.windowsOnAllDisplays.get(displayId).forEach { x -> val b = Rect(); x.getBoundsInScreen(b); r.union(b) } } } ?: Rect(0, 0, 9999, 9999)
            val big = m.width().toLong() * m.height() / 2; val out = ArrayList<Rect>()
            for (r in c.sortedBy { it.width().toLong() * it.height() }) if (r.width().toLong() * r.height() < big && out.none { abs(it.centerX() - r.centerX()) < 14 && abs(it.centerY() - r.centerY()) < 14 }) out.add(r)
            out
        }.getOrDefault(emptyList<Rect>())
        main.post { result(l) }
    }

    /** Pide que ese elemento se vea completo y regresa dónde quedó. */
    fun reveal(r: Rect, result: (Rect) -> Unit) {
        if (worker.isShutdown) return
        worker.execute {
            val now = runCatching { val n = nodes.getOrNull(cache.indexOf(r)) ?: return@runCatching null; if (!n.performAction(AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)) return@runCatching null; Thread.sleep(180); if (n.refresh()) Rect().also { n.getBoundsInScreen(it) } else null }.getOrNull()
            if (now != null && now != r && !now.isEmpty) main.post { invalidate(); result(now) }
        }
    }

    /** Botón que queda bajo el cursor (o muy cerca); los muy grandes no cuentan. */
    fun under(displayId: Int, x: Int, y: Int, near: Int, result: (Rect?) -> Unit) {
        if (working || worker.isShutdown) return
        working = true
        worker.execute {
            val r = runCatching {
                if (cacheDisplay != displayId || SystemClock.uptimeMillis() - cacheAt > 1200) { cache = collect(displayId); cacheAt = SystemClock.uptimeMillis(); cacheDisplay = displayId }
                val m = service.resources.displayMetrics; val big = minOf(m.widthPixels, m.heightPixels)
                cache.filter { it.width() < big * 0.6f && it.height() < big * 0.4f && x >= it.left - near && x <= it.right + near && y >= it.top - near && y <= it.bottom + near }.minByOrNull { it.width() * it.height() }
            }.getOrNull()
            main.post { working = false; result(r) }
        }
    }

    /** Dónde se está escribiendo: el campo o, si es muy grande (notas, documentos), el renglón del cursor de texto. */
    fun focusedField(result: (Rect?) -> Unit) {
        if (worker.isShutdown) return
        worker.execute {
            val r = runCatching {
                val n = service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable } ?: return@runCatching null
                val all = Rect().also { n.getBoundsInScreen(it) }
                val tall = service.resources.displayMetrics.density * 140
                if (all.height() > tall) caret(n, all) ?: Rect(all.left, all.top, all.right, all.top + (tall * 0.5f).toInt()) else all
            }.getOrNull()
            main.post { result(r) }
        }
    }
    private fun caret(n: AccessibilityNodeInfo, all: Rect): Rect? {
        val len = n.text?.length ?: 0; if (len == 0 || n.isShowingHintText) return null
        val at = (n.textSelectionEnd - 1).coerceIn(0, len - 1)
        val key = AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY
        val ok = n.refreshWithExtraData(key, android.os.Bundle().apply { putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_START_INDEX, at); putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_LENGTH, 1) })
        val c = if (ok) n.extras.getParcelableArray(key, android.graphics.RectF::class.java)?.firstOrNull() else null
        c ?: return null
        // Un renglón de más abajo, por si el texto pasa a la siguiente línea.
        return Rect(all.left, c.top.toInt(), all.right, (c.bottom + c.height()).toInt().coerceAtMost(all.bottom))
    }

    // --- Plan B: usar los botones de la app sin tocar la pantalla (ver PadService.fragile) ---

    fun clickAt(displayId: Int, x: Int, y: Int, long: Boolean, result: (Boolean) -> Unit) = act(result) {
        val n = nodesAt(displayId, x, y).lastOrNull { if (long) it.isLongClickable else it.isClickable || it.isEditable || it.isCheckable } ?: return@act false
        if (long) n.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
        else { if (n.isEditable) n.performAction(AccessibilityNodeInfo.ACTION_FOCUS); n.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
    }

    fun scrollAt(displayId: Int, x: Int, y: Int, dx: Int, dy: Int, result: (Boolean) -> Unit) = act(result) {
        val exact = when { dy > 0 -> AccessibilityAction.ACTION_SCROLL_DOWN; dy < 0 -> AccessibilityAction.ACTION_SCROLL_UP; dx > 0 -> AccessibilityAction.ACTION_SCROLL_RIGHT; else -> AccessibilityAction.ACTION_SCROLL_LEFT }
        val simple = if (dx + dy > 0) AccessibilityAction.ACTION_SCROLL_FORWARD else AccessibilityAction.ACTION_SCROLL_BACKWARD
        fun move(n: AccessibilityNodeInfo, byHand: Boolean) = if (exact in n.actionList) n.performAction(exact.id) else byHand && n.actionList.none { it in DIRECTIONS } && simple in n.actionList && n.performAction(simple.id)
        val t0 = SystemClock.uptimeMillis(); val at = Rect(x, y, displayId, dx * 2 + dy)
        // Mientras se siga desplazando lo mismo no hace falta volver a buscar la lista.
        val same = held?.takeIf { heldAt == at && t0 - heldTime < 1500 }
        if (same != null && move(same, true)) { heldTime = SystemClock.uptimeMillis(); return@act true }
        var path = nodesAt(displayId, x, y)
        if (path.isEmpty()) { Thread.sleep(160); path = nodesAt(displayId, x, y) }
        // Del más interno al más externo, hasta que alguno se mueva.
        val list = path.filter { it.isScrollable }.reversed()
        val hit = list.firstOrNull { move(it, false) } ?: list.firstOrNull { move(it, true) }
        held = hit; heldAt = at; heldTime = SystemClock.uptimeMillis()
        val took = heldTime - t0; if (hit == null || took > 350) android.util.Log.i("PadCursor", "Desplazar por pasos: ${path.size} elementos, ${list.size} listas, ${if (hit != null) "sí" else "no"}, $took ms")
        hit != null
    }
    private var held: AccessibilityNodeInfo? = null; private var heldAt = Rect(); private var heldTime = 0L

    /**
     * Texto que está bajo un punto, aunque la app no deje seleccionarlo. Regresa del más chico al más grande: lo que se señala,
     * el bloque donde está y toda la pantalla. Las contraseñas nunca se leen.
     */
    class Said(val text: String, val at: Rect)
    fun textAt(displayId: Int, x: Int, y: Int, result: (List<Said>) -> Unit) {
        if (worker.isShutdown) return
        worker.execute {
            val l = runCatching {
                var path = nodesAt(displayId, x, y); if (path.isEmpty()) { Thread.sleep(160); path = nodesAt(displayId, x, y) }
                val out = ArrayList<Said>(); val limit = SystemClock.uptimeMillis() + 700
                for (n in path.reversed()) {
                    if (n.isPassword) return@runCatching emptyList()
                    val b = StringBuilder(); gather(n, b, limit); val t = b.toString().trim(); if (t.isEmpty() || out.lastOrNull()?.text == t) continue
                    out.add(Said(t.take(20_000), Rect().also { n.getBoundsInScreen(it) }))
                }
                // Con tres tamaños basta: lo señalado, lo que lo rodea y todo.
                if (out.size > 3) listOf(out[0], out.firstOrNull { it.text.length > out[0].text.length * 1.5 && it !== out.last() } ?: out[1], out.last()) else out
            }.getOrDefault(emptyList())
            main.post { result(l) }
        }
    }
    private fun gather(n: AccessibilityNodeInfo, b: StringBuilder, limit: Long) {
        if (!n.isVisibleToUser || n.isPassword || SystemClock.uptimeMillis() > limit || b.length > 20_000) return
        val t = n.text?.toString()?.takeIf { it.isNotBlank() && !n.isShowingHintText }; val before = b.length
        if (t != null) line(b, t)
        for (i in 0 until n.childCount) n.getChild(i)?.let { gather(it, b, limit) }
        // Los íconos y las imágenes suelen traer su texto en la descripción.
        if (b.length == before) n.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { line(b, it) }
    }
    private fun line(b: StringBuilder, t: String) { val s = t.trim(); if (b.endsWith(s)) return; if (b.isNotEmpty()) b.append('\n'); b.append(s) }

    private fun act(result: (Boolean) -> Unit, f: () -> Boolean) = worker.execute {
        val ok = runCatching(f).getOrDefault(false)
        main.post { result(ok) }
    }

    /** Camino de elementos bajo un punto, de la ventana al más interno. */
    private fun nodesAt(displayId: Int, x: Int, y: Int): List<AccessibilityNodeInfo> {
        val windows = service.windowsOnAllDisplays.get(displayId) ?: return emptyList()
        val r = Rect()
        for (w in windows) {
            if (w.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue
            w.getBoundsInScreen(r); if (!r.contains(x, y)) continue
            val out = ArrayList<AccessibilityNodeInfo>()
            fun walk(n: AccessibilityNodeInfo): Boolean {
                n.getBoundsInScreen(r)
                if (!n.isVisibleToUser || !r.contains(x, y)) return false
                out.add(n)
                for (i in n.childCount - 1 downTo 0) { val c = n.getChild(i) ?: continue; if (walk(c)) return true }
                return true
            }
            val root = w.root ?: continue
            // La barra de volumen y otras ventanas del sistema cubren toda la pantalla aunque ahí no tengan nada.
            if (walk(root) && (w.type != AccessibilityWindowInfo.TYPE_SYSTEM || out.any { it.isScrollable || it.isClickable || it.isFocusable })) return out
        }
        return emptyList()
    }

    private fun collect(displayId: Int): List<Rect> {
        val windows = service.windowsOnAllDisplays.get(displayId) ?: return emptyList()
        val out = ArrayList<Rect>(); val from = ArrayList<AccessibilityNodeInfo>()
        val above = ArrayList<Rect>()
        val limit = SystemClock.uptimeMillis() + 600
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
                        if (r.width() > 6 && r.height() > 6 && !whole && wb.contains(cx, cy) && above.none { it.contains(cx, cy) }) { out.add(r); from.add(n) }
                    }
                    for (i in 0 until n.childCount) n.getChild(i)?.let { stack.add(it) }
                }
            }
            above.add(wb)
        }
        nodes = from
        return out
    }

    private fun nearest(all: List<Rect>, x: Int, y: Int, dx: Int, dy: Int): Rect? {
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
        return best
    }
    private fun gap(v: Int, a: Int, b: Int) = if (v < a) a - v else if (v > b) v - b else 0
}
