package com.lalocf.padcursor.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.ui.Fonts
import com.lalocf.padcursor.ui.Pal
import com.lalocf.padcursor.ui.mix
import com.lalocf.padcursor.ui.withAlpha
import kotlin.math.abs

enum class KeyFn { TEXT, SHIFT, PAGE, EDIT, LEFT, RIGHT, SPACE, DELETE, ENTER, CLOSE, SELECT_ALL, COPY, CUT, PASTE, UNDO, DELETE_WORD, LINE_START, LINE_END, SUGGESTION }

class Key(val label: String, val fn: KeyFn = KeyFn.TEXT, val span: Float = 1f, val icon: Int = 0, val hint: PadButton? = null, val out: String = label) {
    val rect = RectF()
    var hot = 0f
    val alts: String get() = ALTS[label.lowercase()].orEmpty()
    companion object {
        private val ALTS = mapOf("a" to "áàäâãå", "e" to "éèëê", "i" to "íìïî", "o" to "óòöôõ", "u" to "úüùû", "n" to "ñ", "c" to "ç", 
            "?" to "¿", "!" to "¡", "." to "…:;", "," to ";", "-" to "–—_", "$" to "€£¥¢", "1" to "¹½¼", "2" to "²", "3" to "³", "0" to "°", "'" to "\"´`", "/" to "\\|")
    }
}

/** Teclado estilo consola: se maneja con joystick o cruceta, y cada función tiene su botón. También sirve con el dedo. */
class KeyboardView(ctx: Context) : View(ctx) {
    interface Listener { fun onKey(key: Key, text: String); fun onSuggestion(index: Int) }
    enum class Page { LETTERS, SYMBOLS, EDIT }

    var listener: Listener? = null
    var page = Page.LETTERS; private set
    var shift = false; set(v) { field = v; if (!v) caps = false; invalidate() }
    var caps = false; set(v) { field = v; invalidate() }
    var preview = "" to ""; set(v) { field = v; invalidate() }
    var password = false; set(v) { field = v; invalidate() }
    var suggestions: List<String> = emptyList(); set(v) { field = v; if (row == -1 && v.isEmpty()) moveTo(0, col) ; relayoutSug(); invalidate() }
    var enterLabel = "Intro"; set(v) { field = v; build(); invalidate() }
    var lightPal: Pal? = null
    private val pal get() = lightPal ?: Pal(true, Prefs.color)

    private var rows: List<List<Key>> = emptyList()
    private var sug: List<Key> = emptyList()
    private var row = 1; private var col = 0
    private val sel = RectF(); private var selReady = false
    private var altKey: Key? = null; private var altIndex = 0
    val altsOpen get() = altKey != null
    private var tapAt = 0L; private var tapKey: Key? = null
    private var lastDraw = 0L
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    init { Fonts.load(ctx); build() }

    fun setPage(v: Page) { page = v; altKey = null; build(); val m = col; row = row.coerceIn(0, rows.size - 1); moveTo(row, m); invalidate() }
    fun cyclePage() = setPage(if (page == Page.SYMBOLS) Page.LETTERS else Page.SYMBOLS)
    fun reset(number: Boolean) { page = if (number) Page.SYMBOLS else Page.LETTERS; shift = false; altKey = null; build(); row = if (number) 0 else 2; col = 4; selReady = false; invalidate() }

    private fun chars(s: String) = s.map { Key(it.toString()) }
    private fun build() {
        val top = when (page) {
            Page.LETTERS -> listOf(chars("1234567890"), chars("qwertyuiop"), chars("asdfghjklñ"), chars("zxcvbnm,.?"))
            Page.SYMBOLS -> listOf(chars("1234567890"), chars("@#$%&/()=+"), chars("¿?¡!-_*\"':"), chars(";<>[]{}\\|~"))
            Page.EDIT -> listOf(
                listOf(Key("Seleccionar todo", KeyFn.SELECT_ALL, 2.5f, R.drawable.ic_select_all), Key("Copiar", KeyFn.COPY, 2.5f, R.drawable.ic_copy), Key("Cortar", KeyFn.CUT, 2.5f, R.drawable.ic_cut), Key("Pegar", KeyFn.PASTE, 2.5f, R.drawable.ic_paste)),
                listOf(Key("Deshacer", KeyFn.UNDO, 2.5f, R.drawable.ic_undo), Key("Borrar palabra", KeyFn.DELETE_WORD, 2.5f, R.drawable.ic_backspace), Key("Al inicio", KeyFn.LINE_START, 2.5f, R.drawable.ic_line_start), Key("Al final", KeyFn.LINE_END, 2.5f, R.drawable.ic_line_end)),
                listOf(".com", ".com.mx", "www.", "https://", "@gmail.com").map { Key(it, span = 2f) },
                listOf("jaja", "gracias", "¿cómo estás?", "ahorita voy").map { Key(it, span = 2.5f, out = "$it ") },
            )
        }
        rows = top + listOf(listOf(
            Key("Mayús", KeyFn.SHIFT, 1.2f, R.drawable.ic_shift, PadButton.L3),
            Key(if (page == Page.SYMBOLS) "abc" else "#+=", KeyFn.PAGE, 1.2f, hint = PadButton.LT),
            Key(if (page == Page.EDIT) "abc" else "Editar", KeyFn.EDIT, 1.2f, if (page == Page.EDIT) 0 else R.drawable.ic_edit),
            Key("Espacio", KeyFn.SPACE, 2.4f, hint = PadButton.Y),
            Key("Mover a la izquierda", KeyFn.LEFT, 0.85f, R.drawable.ic_left),
            Key("Mover a la derecha", KeyFn.RIGHT, 0.85f, R.drawable.ic_right),
            Key("Borrar", KeyFn.DELETE, 1.1f, R.drawable.ic_backspace, PadButton.X),
            Key(enterLabel, KeyFn.ENTER, 1.2f + 0f, hint = PadButton.START),
        ))
        if (width > 0) place()
    }

    // --- Medidas ---
    private var gap = 0f; private var keyH = 0f; private var headH = 0f
    companion object {
        /** Alto y ancho del teclado según la pantalla: nunca tapa más de lo necesario. */
        fun measure(w: Int, h: Int, scale: Float): Pair<Int, Int> {
            val wide = w > h
            val kw = (if (wide) minOf(w * 0.96f, h * 1.12f * scale) else w * (0.86f + 0.14f * scale.coerceAtMost(1f))).coerceAtMost(w.toFloat())
            val key = kw / 10.5f
            // En vertical las teclas son más altas, para que se lean y se toquen bien.
            val kh = (if (wide) key * 5.18f else key * 6.9f).coerceAtMost(h * (if (wide) 0.62f else 0.45f))
            return kw.toInt() to kh.toInt()
        }
    }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { place(); selReady = false }

    private fun place() {
        val w = width.toFloat(); val h = height.toFloat()
        gap = w * 0.0065f
        val side = w * 0.018f
        headH = h * (if (h > w * 0.55f) 0.17f else 0.205f)
        keyH = (h - headH - side * 0.7f - gap * (rows.size - 1)) / rows.size
        var y = headH
        for (r in rows) {
            val total = r.sumOf { it.span.toDouble() }.toFloat()
            val unit = (w - side * 2 - gap * (r.size - 1)) / total
            var x = side
            for (k in r) { k.rect.set(x, y, x + unit * k.span, y + keyH); x += unit * k.span + gap }
            y += keyH + gap
        }
        relayoutSug()
    }
    private fun relayoutSug() {
        val w = width.toFloat(); if (w == 0f) return
        val side = w * 0.018f; val x0 = side + w * 0.47f; val n = 3
        val cw = (w - side - x0 - w * 0.075f - gap * (n - 1)) / n
        sug = suggestions.take(n).mapIndexed { i, s -> Key(s, KeyFn.SUGGESTION).apply { rect.set(x0 + i * (cw + gap), headH * 0.16f, x0 + i * (cw + gap) + cw, headH * 0.84f) } }
    }

    // --- Navegación ---
    private fun rowOf(r: Int) = if (r == -1) sug else rows[r]
    private fun current(): Key? = rowOf(row).getOrNull(col)
    private fun moveTo(r: Int, c: Int) { row = r; col = c.coerceIn(0, (rowOf(r).size - 1).coerceAtLeast(0)) }

    fun step(dx: Int, dy: Int) {
        val a = altKey
        if (a != null) { if (dx != 0) { val n = a.alts.length; altIndex = (altIndex + dx + n) % n; invalidate() }; return }
        val from = current()?.rect?.centerX() ?: 0f
        if (dy != 0) {
            val first = if (sug.isEmpty()) 0 else -1
            var r = row + dy
            if (r > rows.size - 1) r = first
            if (r < first) r = rows.size - 1
            val target = rowOf(r)
            row = r; col = target.indices.minByOrNull { abs(target[it].rect.centerX() - from) } ?: 0
        } else if (dx != 0) { val n = rowOf(row).size; if (n > 0) col = (col + dx + n) % n }
        invalidate()
    }

    /** Suelta la tecla señalada (al soltar A). */
    fun press() { current()?.let { fire(it) } }
    fun openAlts(): Boolean {
        val k = current() ?: return false
        if (k.alts.isEmpty() || page == Page.EDIT) return false
        altKey = k; altIndex = 0; invalidate(); return true
    }
    fun commitAlt() {
        val k = altKey ?: return
        val ch = k.alts[altIndex].toString(); altKey = null
        tapKey = k; tapAt = SystemClock.uptimeMillis()
        listener?.onKey(k, if (shift && ch != "ß") ch.uppercase() else ch); invalidate()
    }
    fun cancelAlts() { altKey = null; invalidate() }
    /** Enciende la tecla cuando se usa su botón directo. */
    fun flash(fn: KeyFn) { rows.last().firstOrNull { it.fn == fn }?.let { tapKey = it; tapAt = SystemClock.uptimeMillis(); invalidate() } }

    private fun fire(k: Key) {
        tapKey = k; tapAt = SystemClock.uptimeMillis(); invalidate()
        if (k.fn == KeyFn.SUGGESTION) listener?.onSuggestion(sug.indexOf(k))
        else listener?.onKey(k, if (k.fn == KeyFn.TEXT && shift && page == Page.LETTERS) k.out.uppercase() else k.out)
    }

    // --- Dedo o clic del cursor ---
    private var touchKey: Key? = null
    private val longTouch = Runnable { if (touchKey === current() && openAlts()) touchKey = null }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (altKey != null) { cancelAlts(); return true }
                if (closeRect().contains(e.x, e.y)) { listener?.onKey(Key("Cerrar", KeyFn.CLOSE), ""); return true }
                select(e.x, e.y); touchKey = current(); postDelayed(longTouch, 380)
            }
            MotionEvent.ACTION_MOVE -> altKey?.let { k ->
                val i = ((e.x - altLeft(k)) / (k.rect.width() * 0.98f)).toInt().coerceIn(0, k.alts.length - 1)
                if (i != altIndex) { altIndex = i; invalidate() }
            } ?: run { if (touchKey?.rect?.contains(e.x, e.y) == false) { touchKey = null; removeCallbacks(longTouch) } }
            MotionEvent.ACTION_UP -> { removeCallbacks(longTouch); if (altKey != null) commitAlt() else touchKey?.let { fire(it) }; touchKey = null }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(longTouch); touchKey = null; altKey = null; invalidate() }
        }
        return true
    }
    private fun select(x: Float, y: Float) {
        for (r in -1 until rows.size) rowOf(r).forEachIndexed { i, k -> if (k.rect.contains(x, y)) { row = r; col = i; invalidate(); return } }
        row = row.coerceAtLeast(0)
    }
    private fun closeRect(): RectF { val s = headH * 0.68f; val r = width * 0.982f; box.set(r - s, headH * 0.16f, r, headH * 0.84f); return box }

    // --- Dibujo ---
    override fun onDraw(c: Canvas) {
        val pal = pal; val now = SystemClock.uptimeMillis()
        val dt = (now - lastDraw).coerceIn(1, 40) / 1000f; lastDraw = now
        var more = false
        val rad = width * 0.02f
        p.style = Paint.Style.FILL; p.color = pal.bg; c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), rad, rad, p)
        drawHead(c, pal)

        val target = if (altKey == null) current()?.rect else null
        val kr = keyH * 0.2f
        for (r in rows) for (k in r) {
            val fn = k.fn != KeyFn.TEXT
            p.color = when {
                k.fn == KeyFn.SHIFT && shift -> pal.shellEdge
                fn && page != Page.EDIT || r === rows.last() -> mix(pal.panel, pal.bg, 0.25f)
                else -> pal.raised
            }
            c.drawRoundRect(k.rect, kr, kr, p)
        }
        for (k in sug) { p.color = pal.panel; c.drawRoundRect(k.rect, kr, kr, p) }

        // Marco de selección: se desliza de tecla en tecla.
        if (target != null) {
            if (!selReady) { sel.set(target); selReady = true }
            val f = 1f - Math.exp((-dt * 26f).toDouble()).toFloat()
            sel.left += (target.left - sel.left) * f; sel.top += (target.top - sel.top) * f
            sel.right += (target.right - sel.right) * f; sel.bottom += (target.bottom - sel.bottom) * f
            if (abs(sel.left - target.left) + abs(sel.top - target.top) + abs(sel.right - target.right) < 0.8f) sel.set(target) else more = true
            p.color = pal.accent; c.drawRoundRect(sel, kr, kr, p)
        }
        val since = now - tapAt
        tapKey?.let { k -> if (since < 220) { more = true; p.color = withAlpha(if (sel.contains(k.rect.centerX(), k.rect.centerY())) pal.onAccent else pal.accent, 0.35f * (1f - since / 220f)); c.drawRoundRect(k.rect, kr, kr, p) } else tapKey = null }

        for (r in rows) for (k in r) drawLabel(c, k, pal, target != null && sel.contains(k.rect.centerX(), k.rect.centerY()))
        for (k in sug) drawLabel(c, k, pal, target != null && sel.contains(k.rect.centerX(), k.rect.centerY()))
        altKey?.let { drawAlts(c, it, pal) }
        if (more) postInvalidateOnAnimation()
    }

    private fun drawHead(c: Canvas, pal: Pal) {
        val side = width * 0.018f; val cy = headH * 0.5f
        val boxW = if (Prefs.suggestions && !password) width * 0.455f else width * 0.88f
        p.color = pal.well; c.drawRoundRect(side, headH * 0.16f, side + boxW, headH * 0.84f, keyH * 0.2f, keyH * 0.2f, p)
        tp.typeface = Fonts.medium; tp.textSize = headH * 0.34f; tp.textAlign = Paint.Align.LEFT
        fun show(s: String) = (if (password) "•".repeat(s.length) else s).replace('\n', ' ')
        val before = show(preview.first); val after = show(preview.second)
        val inner = boxW - headH * 0.4f; val x = side + headH * 0.2f; val base = cy + tp.textSize * 0.34f
        if (before.isEmpty() && after.isEmpty()) {
            tp.color = pal.soft; c.drawText(TextUtils.ellipsize("Escribe con el control", tp, inner, TextUtils.TruncateAt.END).toString(), x + headH * 0.06f, base, tp)
            p.color = pal.accent; c.drawRect(x, headH * 0.28f, x + headH * 0.035f, headH * 0.72f, p)
        } else {
            tp.color = pal.ink
            val b = TextUtils.ellipsize(before, tp, inner * 0.8f, TextUtils.TruncateAt.START).toString()
            c.drawText(b, x, base, tp)
            val cx = x + tp.measureText(b)
            p.color = pal.accent; c.drawRect(cx + 1, headH * 0.28f, cx + 1 + headH * 0.035f, headH * 0.72f, p)
            tp.color = pal.soft
            c.drawText(TextUtils.ellipsize(after, tp, (x + inner - cx - headH * 0.08f).coerceAtLeast(0f), TextUtils.TruncateAt.END).toString(), cx + headH * 0.07f, base, tp)
        }
        val r = closeRect(); p.color = pal.panel; c.drawRoundRect(r, keyH * 0.2f, keyH * 0.2f, p)
        WheelView.drawGlyph(c, r.centerX(), r.centerY(), r.height() * 0.27f, PadButton.B, pal)
    }

    private fun drawLabel(c: Canvas, k: Key, pal: Pal, on: Boolean) {
        val r = k.rect; val color = if (on) pal.onAccent else pal.ink
        val hint = k.hint
        val textual = k.fn != KeyFn.TEXT || k.label.length > 1
        tp.textAlign = Paint.Align.CENTER; tp.color = color
        tp.typeface = if (textual) Fonts.bold else Fonts.medium
        val icon = if (k.fn == KeyFn.SHIFT && caps) R.drawable.ic_caps else k.icon
        val hr = keyH * 0.17f
        // La pista del botón va arriba a la derecha de la tecla.
        if (hint != null) WheelView.drawGlyph(c, r.right - hr * (if (hint.color != 0) 1.25f else if (hint.glyph.length > 2) 1.75f else 1.45f), r.top + hr * 1.2f, hr, hint, pal)
        val dy = if (hint != null) keyH * 0.10f else 0f
        if (icon != 0 && page != Page.EDIT || icon != 0 && k.fn in listOf(KeyFn.SHIFT, KeyFn.LEFT, KeyFn.RIGHT, KeyFn.DELETE)) {
            val s = keyH * 0.24f; val x = r.centerX(); val y = r.centerY() + dy * 0.5f
            context.getDrawable(icon)!!.mutate().apply { setTint(color); setBounds((x - s).toInt(), (y - s).toInt(), (x + s).toInt(), (y + s).toInt()); draw(c) }
            return
        }
        val label = when { k.fn == KeyFn.TEXT && shift && page == Page.LETTERS -> k.label.uppercase(); else -> k.label }
        tp.textSize = minOf(keyH, r.width() * 1.25f).let { if (k.fn == KeyFn.SUGGESTION) headH * 0.3f else if (textual) minOf(keyH * 0.3f, r.height() * 0.3f) else it * 0.46f }
        val max = r.width() * 0.88f - if (icon != 0) keyH * 0.42f else 0f
        val m = tp.measureText(label); if (m > max) tp.textSize *= max / m
        var x = r.centerX()
        if (icon != 0) {
            val s = keyH * 0.17f; val tw = tp.measureText(label); val left = r.centerX() - (tw + s * 2.5f) / 2
            context.getDrawable(icon)!!.mutate().apply { setTint(color); setBounds(left.toInt(), (r.centerY() - s).toInt(), (left + s * 2).toInt(), (r.centerY() + s).toInt()); draw(c) }
            x = left + s * 2.5f + tw / 2
        }
        c.drawText(label, x, r.centerY() + tp.textSize * 0.35f + dy, tp)
        if (k.alts.isNotEmpty() && page == Page.LETTERS && k.label[0].isLetter()) {
            tp.textSize = keyH * 0.2f; tp.color = withAlpha(color, 0.55f); c.drawText(k.alts[0].toString().let { if (shift) it.uppercase() else it }, r.right - keyH * 0.18f, r.top + keyH * 0.26f, tp)
        }
    }

    private fun altLeft(k: Key): Float {
        val w = k.rect.width() * 0.98f * k.alts.length
        return (k.rect.centerX() - k.rect.width() / 2).coerceAtMost(width - w - width * 0.02f).coerceAtLeast(width * 0.02f)
    }
    private fun drawAlts(c: Canvas, k: Key, pal: Pal) {
        val cw = k.rect.width() * 0.98f; val x = altLeft(k); val h = keyH; val y = (k.rect.top - h - gap * 2).coerceAtLeast(gap)
        val m = gap; p.color = pal.shellEdge
        c.drawRoundRect(x - m, y - m, x + cw * k.alts.length + m, y + h + m, h * 0.26f, h * 0.26f, p)
        tp.typeface = Fonts.medium; tp.textAlign = Paint.Align.CENTER; tp.textSize = h * 0.46f
        k.alts.forEachIndexed { i, ch ->
            val on = i == altIndex
            if (on) { p.color = pal.accent; c.drawRoundRect(x + i * cw, y, x + (i + 1) * cw, y + h, h * 0.2f, h * 0.2f, p) }
            tp.color = if (on) pal.onAccent else pal.ink
            c.drawText(ch.toString().let { if (shift && it != "ß") it.uppercase() else it }, x + i * cw + cw / 2, y + h * 0.66f, tp)
        }
    }
}
