package com.lalocf.padcursor.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Apps
import com.lalocf.padcursor.core.Combo
import com.lalocf.padcursor.core.Layout
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.Layouts
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.ui.Fonts
import com.lalocf.padcursor.ui.Pal
import com.lalocf.padcursor.ui.withAlpha
import kotlin.math.abs
import kotlin.math.ceil

/** Un lugar al que se llega presionando uno o dos botones. */
class Tag(val x: Float, val y: Float, val keys: List<String>, val box: Rect? = null)

object Tags {
    /** De los más cómodos a los menos. B siempre cierra. */
    private val ORDER = listOf("A", "X", "Y", "LB", "RB", "UP", "DOWN", "LEFT", "RIGHT", "LT", "RT")
    /**
     * Claves para n lugares, ya ordenados del más cercano al más lejano. Los primeros llevan un solo botón; los
     * demás dos, y ninguna clave de uno es el principio de una de dos.
     */
    fun codes(n: Int): List<List<String>> {
        val a = ORDER.filter { k -> Combo.button(k)?.let { Pad.kind.has(it) } ?: true }; val m = a.size
        if (n <= m) return a.take(n).map { listOf(it) }
        val p = ceil((n - m) / (m - 1f)).toInt().coerceAtMost(m); val first = a.takeLast(p)
        return a.dropLast(p).map { listOf(it) } + a.flatMap { second -> first.reversed().map { listOf(it, second) } }.take(n - (m - p))
    }
    val most get() = ORDER.count { k -> Combo.button(k)?.let { Pad.kind.has(it) } ?: true }.let { it * it }
}

/** Etiquetas sobre la pantalla: en cada botón de la app abierta, o en los lugares guardados. */
class TagsView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var list = emptyList<Tag>(); private val typed = ArrayList<String>(); private var legend = emptyList<Pair<PadButton, String>>(); private var empty = ""
    var unit = 1f; var open = false; private set
    /** Se está eligiendo cuál quitar. */
    var removing = false; set(v) { field = v; invalidate() }
    /** Son lugares guardados y no botones de la app. */
    var places = false; private set
    val count get() = list.size
    init { visibility = GONE; Fonts.load(ctx) }

    fun show(l: List<Tag>, places: Boolean, legend: List<Pair<PadButton, String>> = emptyList(), empty: String = "") {
        val fresh = !open; list = l; this.places = places; this.legend = legend; this.empty = empty; typed.clear(); removing = false; open = true; visibility = VISIBLE
        if (fresh) { animate().cancel(); alpha = 0f; animate().alpha(1f).setDuration(140).withEndAction(null).start() }; invalidate()
    }
    fun hide() { if (!open) return; open = false; animate().cancel(); animate().alpha(0f).setDuration(110).withEndAction { if (!open) { visibility = GONE; list = emptyList() } }.start() }
    /** Regresa el lugar elegido cuando la clave está completa; null si falta un botón o si no lleva a nada. */
    fun key(k: String): Tag? {
        typed.add(k); val left = list.filter { starts(it) }
        if (left.isEmpty()) { typed.clear(); invalidate(); return null }
        invalidate(); return left.singleOrNull { it.keys.size == typed.size }
    }
    fun indexOf(t: Tag) = list.indexOf(t)
    private fun starts(t: Tag) = t.keys.size >= typed.size && typed.indices.all { t.keys[it] == typed[it] }

    override fun onDraw(c: Canvas) {
        val pal = Pal(true, Prefs.color, Prefs.backdrop); val u = unit; val r = 23f * u; val edge = if (removing) 0xFFFF5D6C.toInt() else pal.accent
        if (places) c.drawColor(withAlpha(0xFF0B1030.toInt(), 0.38f))
        val used = ArrayList<Rect>()
        for (t in list) {
            if (!starts(t)) continue
            val keys = t.keys.drop(typed.size); val w = KeysPainter.rowWidth(r, keys) + 20f * u; val h = r * 2 + 14f * u
            // Arriba a la izquierda del botón; si otra etiqueta ya está ahí, se recorre.
            val small = t.box != null && t.box.width() < 190 * u   // En un ícono suelto va abajo, para no taparlo.
            var x = (if (small || t.box == null) t.x - w / 2 else t.box.left + 4f * u).coerceIn(4f * u, (width - w - 4f * u).coerceAtLeast(4f * u)); var y = (if (small) t.box!!.bottom - h * 0.45f else if (t.box != null) t.y - h / 2 else t.y - h - 16f * u).coerceIn(4f * u, (height - h - 4f * u).coerceAtLeast(4f * u))
            val at = Rect(); var tries = 0
            while (true) { at.set(x.toInt(), y.toInt(), (x + w).toInt(), (y + h).toInt()); val hit = used.firstOrNull { Rect.intersects(it, at) }; if (hit == null || tries++ > 5) break; if (hit.right + w + 6f * u < width) x = hit.right + 3f * u else y = (hit.bottom + 3f * u).coerceAtMost(height - h) }
            used.add(at)
            p.style = Paint.Style.FILL; p.color = withAlpha(pal.bg, 0.95f); c.drawRoundRect(x, y, x + w, y + h, h / 2, h / 2, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 3f * u; p.color = edge; c.drawRoundRect(x, y, x + w, y + h, h / 2, h / 2, p)
            KeysPainter.row(c, x + 10f * u, y + h / 2, r, keys, pal)
            if (places) { p.style = Paint.Style.FILL; p.color = edge; c.drawCircle(t.x, t.y, 9f * u, p); p.style = Paint.Style.STROKE; p.strokeWidth = 3f * u; p.color = pal.bg; c.drawCircle(t.x, t.y, 9f * u, p) }
        }
        if (legend.isEmpty() && empty.isEmpty()) return
        tp.typeface = Fonts.medium; tp.textSize = 30f * u; tp.textAlign = Paint.Align.LEFT
        val parts = legend.map { (b, s) -> b to if (removing && b == PadButton.SELECT) "Ya no quitar" else s }; val gr = 20f * u
        val wide = parts.sumOf { (b, s) -> (GlyphPainter.half(gr, b) * 2 + 12f * u + tp.measureText(s)).toDouble() }.toFloat() + 34f * u * (parts.size - 1).coerceAtLeast(0)
        val say = if (removing) "Presiona el que quieras quitar" else if (list.isEmpty()) empty else ""; val sw = if (say.isEmpty()) 0f else tp.measureText(say)
        val w = maxOf(wide, sw) + 72f * u; val h = (if (say.isEmpty()) 92f else 146f) * u; val x = (width - w) / 2; val y = height - h - 130f * u
        p.style = Paint.Style.FILL; p.color = withAlpha(pal.bg, 0.96f); c.drawRoundRect(x, y, x + w, y + h, 40f * u, 40f * u, p)
        tp.color = pal.ink; if (say.isNotEmpty()) c.drawText(say, (width - sw) / 2, y + 56f * u, tp)
        var hx = (width - wide) / 2; val hy = y + h - 46f * u; tp.color = pal.soft
        for ((b, s) in parts) { val hw = GlyphPainter.half(gr, b); GlyphPainter.draw(c, hx + hw, hy, gr, b, pal); hx += hw * 2 + 12f * u; c.drawText(s, hx, hy + 10f * u, tp); hx += tp.measureText(s) + 34f * u }
    }
}

/** Dibujo chico de un acomodo: el monitor con sus ventanas y el ícono de cada app. */
object LayoutPainter {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    fun draw(ctx: Context, c: Canvas, l: Layout, x: Float, y: Float, w: Float, h: Float, pal: Pal, u: Float) {
        p.style = Paint.Style.FILL; p.color = pal.well; c.drawRoundRect(x, y, x + w, y + h, 14f * u, 14f * u, p); val m = 6f * u; val iw = w - m * 2; val ih = h - m * 2
        for (s in l.wins.reversed()) {
            val a = x + m + s.l.coerceIn(0f, 1f) * iw; val b = y + m + s.t.coerceIn(0f, 1f) * ih; val r = x + m + s.r.coerceIn(0f, 1f) * iw; val d = y + m + s.b.coerceIn(0f, 1f) * ih; if (r - a < 4f || d - b < 4f) continue
            p.style = Paint.Style.FILL; p.color = pal.raised; c.drawRoundRect(a, b, r, d, 8f * u, 8f * u, p); p.style = Paint.Style.STROKE; p.strokeWidth = 2f * u; p.color = pal.shellEdge; c.drawRoundRect(a, b, r, d, 8f * u, 8f * u, p)
            val k = minOf(r - a, d - b, 52f * u) * 0.36f; Apps.icon(ctx, s.pkg).apply { setBounds(((a + r) / 2 - k).toInt(), ((b + d) / 2 - k).toInt(), ((a + r) / 2 + k).toInt(), ((b + d) / 2 + k).toInt()); draw(c) }
        }
    }
}

/** Lista de acomodos guardados, encima de las ventanas. El primer renglón guarda el de ahora. */
class LayoutsView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG); private var list = emptyList<Layout>(); private var pos = 0f
    var index = 0; private set; var unit = 1f; var open = false; private set
    /** null = guardar como están ahora. */
    val current: Layout? get() = list.getOrNull(index - 1)
    init { visibility = GONE; Fonts.load(ctx) }
    fun show() { list = Layouts.all; index = if (list.isEmpty()) 0 else 1; pos = index.toFloat(); open = true; visibility = VISIBLE; animate().cancel(); alpha = 0f; translationY = 30f * unit; animate().alpha(1f).translationY(0f).setDuration(170).withEndAction(null).start(); invalidate() }
    fun hide() { if (!open) return; open = false; animate().cancel(); animate().alpha(0f).translationY(20f * unit).setDuration(130).withEndAction { if (!open) visibility = GONE }.start() }
    fun step(d: Int) { val n = list.size + 1; index = (index + d + n) % n; if (abs(index - pos) > 1.5f) pos = index.toFloat(); invalidate() }
    fun reload() { list = Layouts.all; index = index.coerceIn(0, list.size); pos = index.toFloat(); invalidate() }

    override fun onDraw(c: Canvas) {
        val pal = Pal(true, Prefs.color, Prefs.backdrop); val u = unit; pos += (index - pos) * 0.3f; if (abs(index - pos) < 0.005f) pos = index.toFloat() else postInvalidateOnAnimation()
        val rowH = 150f * u; val n = list.size + 1; val seen = minOf(4, n); val w = minOf(width * 0.92f, 900f * u); val h = seen * rowH + 250f * u; val x = (width - w) / 2; val y = (height - h) / 2
        p.style = Paint.Style.FILL; p.color = withAlpha(pal.bg, 0.97f); c.drawRoundRect(x, y, x + w, y + h, 56f * u, 56f * u, p)
        tp.typeface = Fonts.head; tp.textSize = 46f * u; tp.color = pal.ink; tp.textAlign = Paint.Align.LEFT; c.drawText("Acomodos de ventanas", x + 48f * u, y + 82f * u, tp)
        val top = y + 118f * u; c.save(); c.clipRect(x, top, x + w, top + seen * rowH); val first = (pos - (seen - 1) / 2f).coerceIn(0f, (n - seen).toFloat())
        for (i in 0 until n) {
            val ry = top + (i - first) * rowH; if (ry > top + seen * rowH || ry + rowH < top) continue
            val g = (1f - abs(i - pos)).coerceIn(0f, 1f); if (g > 0.01f) { p.style = Paint.Style.FILL; p.color = withAlpha(pal.accent, g); c.drawRoundRect(x + 20f * u, ry + 5f * u, x + w - 20f * u, ry + rowH - 5f * u, 34f * u, 34f * u, p) }
            val ink = if (g > 0.5f) pal.onAccent else pal.ink; val ax = x + 44f * u; val aw = 196f * u; val ah = 110f * u; val ay = ry + (rowH - ah) / 2; val l = list.getOrNull(i - 1); val tx = ax + aw + 30f * u; val room = x + w - 48f * u - tx
            if (l == null) { p.style = Paint.Style.STROKE; p.strokeWidth = 3f * u; p.color = ink; c.drawRoundRect(ax, ay, ax + aw, ay + ah, 14f * u, 14f * u, p); context.getDrawable(R.drawable.ic_add)!!.mutate().apply { setTint(ink); val s = 26f * u; setBounds((ax + aw / 2 - s).toInt(), (ay + ah / 2 - s).toInt(), (ax + aw / 2 + s).toInt(), (ay + ah / 2 + s).toInt()); draw(c) } } else LayoutPainter.draw(context, c, l, ax, ay, aw, ah, pal, u)
            tp.typeface = Fonts.bold; tp.textSize = 36f * u; tp.color = ink; c.drawText(TextUtils.ellipsize(l?.name ?: "Guardar como están ahora", tp, room, TextUtils.TruncateAt.END).toString(), tx, ry + rowH / 2 - (if (l == null) -12f else 8f) * u, tp)
            if (l != null) { tp.typeface = Fonts.text; tp.textSize = 28f * u; tp.color = withAlpha(ink, 0.8f); c.drawText(TextUtils.ellipsize(l.wins.joinToString { Apps.name(context, it.pkg) }, tp, room, TextUtils.TruncateAt.END).toString(), tx, ry + rowH / 2 + 34f * u, tp) }
        }
        c.restore()
        var hx = x + 48f * u; val hy = y + h - 64f * u; val r = 21f * u; tp.typeface = Fonts.medium; tp.textSize = 29f * u; tp.color = pal.soft
        for ((b, s) in if (index == 0) listOf(PadButton.A to "Guardar", PadButton.B to "Cerrar") else listOf(PadButton.A to "Abrir", PadButton.Y to "Cambiarlo por el de ahora", PadButton.X to "Borrar")) { GlyphPainter.draw(c, hx + r, hy, r, b, pal); hx += r * 2 + 12f * u; c.drawText(s, hx, hy + 10f * u, tp); hx += tp.measureText(s) + 34f * u }
    }
}
