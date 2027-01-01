package com.lalocf.padcursor.overlay

import android.annotation.SuppressLint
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
import com.lalocf.padcursor.core.KbKeys
import com.lalocf.padcursor.core.KbLayout
import com.lalocf.padcursor.core.Glyphs
import com.lalocf.padcursor.core.KbLetters
import com.lalocf.padcursor.core.KbMode
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.KbTheme
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.ui.Fonts
import com.lalocf.padcursor.ui.Pal
import com.lalocf.padcursor.ui.mix
import com.lalocf.padcursor.ui.withAlpha
import kotlin.math.abs

enum class KeyFn { TEXT, SHIFT, PAGE, EMOJI, EDIT, LEFT, RIGHT, SPACE, DELETE, ENTER, CLOSE, SELECT_ALL, COPY, CUT, PASTE, UNDO, DELETE_WORD, LINE_START, LINE_END, SUGGESTION, MIC }

class Key(val label: String, val fn: KeyFn = KeyFn.TEXT, val span: Float = 1f, val icon: Int = 0, val hint: PadButton? = null, val out: String = label) {
    val rect = RectF()
    val alts: String get() = ALTS[label.lowercase()].orEmpty()
    companion object {
        private val ALTS = mapOf("a" to "áàäâãå", "e" to "éèëê", "i" to "íìïî", "o" to "óòöôõ", "u" to "úüùû", "n" to "ñ", "c" to "ç",
            "?" to "¿", "!" to "¡", "." to "…:;", "," to ";", "-" to "–—_", "$" to "€£¥¢", "1" to "¹½¼", "2" to "²", "3" to "³", "0" to "°", "'" to "\"´`", "/" to "\\|")
    }
}

/** Colores del teclado según el tema elegido. */
class Skin(val bg: Int, val key: Int, val fn: Int, val ink: Int, val soft: Int, val edge: Int, val pal: Pal) {
    companion object {
        fun of(t: KbTheme, accent: Int): Skin {
            val d = Pal(true, accent); val l = Pal(false, accent)
            return when (t) {
                KbTheme.NIGHT -> Skin(d.bg, d.raised, d.panel, d.ink, d.soft, d.shellEdge, d)
                KbTheme.LIGHT -> Skin(0xFFDDE3F6.toInt(), 0xFFFFFFFF.toInt(), 0xFFC9D2EF.toInt(), l.ink, l.soft, 0xFFAEB9E0.toInt(), l)
                KbTheme.GLASS -> Skin(0xC40A1030.toInt(), 0x3DFFFFFF, 0x26FFFFFF, -1, 0xD0FFFFFF.toInt(), 0x66FFFFFF, d)
                KbTheme.COLOR -> Skin(mix(accent, 0xFF070A1C.toInt(), 0.80f), mix(accent, 0xFF070A1C.toInt(), 0.58f), mix(accent, 0xFF070A1C.toInt(), 0.70f), -1, mix(accent, -1, 0.66f), mix(accent, 0xFF070A1C.toInt(), 0.3f), d)
                // Inspirados en las consolas; cada uno trae su propio color de selección.
                KbTheme.GREEN -> Skin(0xFF161718.toInt(), 0xFF303234.toInt(), 0xFF222426.toInt(), -1, 0xFFB9BDBF.toInt(), 0xFF5A5E61.toInt(), Pal(true, 0xFF33B24A.toInt()))
                KbTheme.DEEP -> Skin(0xFF0A1F5C.toInt(), 0xFF15327F.toInt(), 0xFF0F2870.toInt(), -1, 0xFFA9BFF2.toInt(), 0xFF4E74D9.toInt(), Pal(true, 0xFFF2F6FF.toInt()))
                KbTheme.SNOW -> Skin(0xFFE6E6E6.toInt(), 0xFFFBFBFB.toInt(), 0xFFD0D0D0.toInt(), 0xFF2B2B2B.toInt(), 0xFF6B6B6B.toInt(), 0xFFB5B5B5.toInt(), Pal(false, 0xFF12B5D4.toInt()))
                KbTheme.LCD -> Skin(0xFFA9B665.toInt(), 0xFFB9C675.toInt(), 0xFF98A657.toInt(), 0xFF22301A.toInt(), 0xFF4B5C33.toInt(), 0xFF56683A.toInt(), Pal(false, 0xFF2C3E20.toInt()))
                KbTheme.NEON -> Skin(0xFF0A0616.toInt(), 0xFF1A0F33.toInt(), 0xFF130B27.toInt(), 0xFFF7EDFF.toInt(), 0xFF9FF3FF.toInt(), 0xFF18E0FF.toInt(), Pal(true, 0xFFFF3DB8.toInt()))
                KbTheme.PAPER -> Skin(0xFFF3EDE0.toInt(), 0xFFFFFBF2.toInt(), 0xFFE7DFCC.toInt(), 0xFF39332A.toInt(), 0xFF7A705E.toInt(), 0xFFC9BEA6.toInt(), Pal(false, 0xFFC8553D.toInt()))
                KbTheme.CANDY -> Skin(0xFFFFD9E8.toInt(), 0xFFFFF4F9.toInt(), 0xFFFFC2DA.toInt(), 0xFF5B2342.toInt(), 0xFF9A5478.toInt(), 0xFFF19BC1.toInt(), Pal(false, 0xFFE83E8C.toInt()))
                KbTheme.CONTRAST -> Skin(0xFF000000.toInt(), 0xFF1C1C1C.toInt(), 0xFF000000.toInt(), -1, 0xFFE0E0E0.toInt(), -1, d)
            }
        }
    }
}

/** Teclado estilo consola: se maneja con joystick o cruceta, y cada función tiene su botón. También sirve con el dedo. */
class KeyboardView(ctx: Context) : View(ctx) {
    interface Listener { fun onKey(key: Key, text: String); fun onSuggestion(index: Int); fun onDrag(dx: Float, dy: Float, done: Boolean) {} }
    enum class Page { LETTERS, SYMBOLS, EMOJI, EDIT }

    var listener: Listener? = null
    var page = Page.LETTERS; private set
    var shift = false; set(v) { field = v; if (!v) caps = false; invalidate() }
    /** Qué tan fuerte se oye la voz mientras se dicta; -1 si no se está dictando. */
    var talk = -1f; set(v) { field = v; invalidate() }
    var heard = ""; set(v) { field = v; invalidate() }
    var caps = false; set(v) { field = v; invalidate() }
    var preview = "" to ""; set(v) { field = v; invalidate() }
    var password = false; set(v) { field = v; invalidate() }
    var suggestions: List<String> = emptyList(); set(v) { field = v; if (row == -1 && v.isEmpty()) moveTo(0, col); relayoutHead(); invalidate() }
    var enterLabel = "Intro"; set(v) { field = v; build(); invalidate() }
    /** Opacidad del fondo y las teclas; las letras siempre quedan completas. */
    var glass = Prefs.kbOpacity; set(v) { field = v; invalidate() }
    /** Se está moviendo o cambiando de tamaño con el control. */
    var moving = false; set(v) { if (field != v) { field = v; invalidate() } }
    /** Se está moviendo la rayita: arriba sigue el texto y abajo dice qué hace cada botón. */
    var caret = false; set(v) { if (field != v) { field = v; caretAt = SystemClock.uptimeMillis(); invalidate() } }
    private var caretAt = 0L
    private var skin = Skin.of(Prefs.kbTheme, Prefs.color)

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
    /** Sin ondas: equipo tibio o poca batería. */
    var calm = false
    private val ripples = Ripples()
    private val mic = RectF(); private val box = RectF(); private val grip = RectF(); private val close = RectF()

    init { Fonts.load(ctx); build() }

    /** Vuelve a leer los ajustes de diseño. */
    fun restyle() { skin = Skin.of(Prefs.kbTheme, Prefs.color); val r = row; val c = col; build(); moveTo(r.coerceAtMost(rows.size - 1), c); selReady = false; ripples.clear(); requestLayout(); invalidate() }

    fun setPage(v: Page) { page = v; altKey = null; build(); val m = col; row = row.coerceIn(0, rows.size - 1); moveTo(row, m); invalidate() }
    fun cyclePage() = setPage(if (page == Page.SYMBOLS) Page.LETTERS else Page.SYMBOLS)
    fun toggle(v: Page) = setPage(if (page == v) Page.LETTERS else v)
    fun reset(number: Boolean) { page = if (number) Page.SYMBOLS else Page.LETTERS; shift = false; altKey = null; build(); row = if (number) 0 else if (Prefs.kbNumbers) 2 else 1; col = if (Prefs.kbLayout == KbLayout.SIDES) 5 else 4; selReady = false; invalidate() }

    private fun chars(s: String) = s.map { Key(it.toString()) }
    private fun build() {
        val n = Prefs.kbNumbers
        val digits = if (n) listOf(chars("1234567890")) else emptyList()
        val top = when (page) {
            Page.LETTERS -> digits + if (Prefs.kbLetters == KbLetters.ABC) listOf(chars("abcdefghij"), chars("klmnñopqrs"), chars("tuvwxyz,.?")) else listOf(chars("qwertyuiop"), chars("asdfghjklñ"), chars("zxcvbnm,.?"))
            Page.SYMBOLS -> if (n) digits + listOf(chars("@#$%&/()=+"), chars("¿?¡!-_*\"':"), chars(";<>[]{}\\|~")) else listOf(chars("1234567890"), chars("@#$%&/()¿?"), chars("¡!-_*\"':=+"))
            Page.EMOJI -> (if (n) EMOJI else EMOJI.take(3)).map { l -> l.split(' ').map { Key(it) } }
            Page.EDIT -> {
                val ph = Prefs.phrases.filter { it.isNotBlank() }.take(4)
                val tools = listOf(
                    listOf(Key("Seleccionar todo", KeyFn.SELECT_ALL, 2.5f, R.drawable.ic_select_all), Key("Copiar", KeyFn.COPY, 2.5f, R.drawable.ic_copy), Key("Cortar", KeyFn.CUT, 2.5f, R.drawable.ic_cut), Key("Pegar", KeyFn.PASTE, 2.5f, R.drawable.ic_paste)),
                    listOf(Key("Deshacer", KeyFn.UNDO, 2.5f, R.drawable.ic_undo), Key("Borrar palabra", KeyFn.DELETE_WORD, 2.5f, R.drawable.ic_backspace), Key("Al inicio", KeyFn.LINE_START, 2.5f, R.drawable.ic_line_start), Key("Al final", KeyFn.LINE_END, 2.5f, R.drawable.ic_line_end)))
                val web = listOf(listOf(".com", ".com.mx", "www.", "https://", "@gmail.com").map { Key(it, span = 2f) })
                val mine = if (ph.isEmpty()) emptyList() else listOf(ph.map { Key(it, span = 10f / ph.size, out = "$it ") })
                if (n) tools + web + mine.ifEmpty { listOf(chars("1234567890")) } else tools + mine.ifEmpty { web }
            }
        }
        val shiftK = Key("Mayús", KeyFn.SHIFT, 1.1f, R.drawable.ic_shift, PadButton.L3)
        fun page(w: Float) = Key(if (page == Page.SYMBOLS) "abc" else "#+=", KeyFn.PAGE, w, hint = PadButton.LT)
        fun emoji(w: Float) = if (page == Page.EMOJI) Key("abc", KeyFn.EMOJI, w) else Key("Emoji", KeyFn.EMOJI, w, R.drawable.ic_emoji)
        fun edit(w: Float) = if (page == Page.EDIT) Key("abc", KeyFn.EDIT, w) else Key("Editar", KeyFn.EDIT, w, R.drawable.ic_edit)
        fun left(w: Float) = Key("Mover a la izquierda", KeyFn.LEFT, w, R.drawable.ic_left)
        fun right(w: Float) = Key("Mover a la derecha", KeyFn.RIGHT, w, R.drawable.ic_right)
        fun del(w: Float) = Key("Borrar", KeyFn.DELETE, w, R.drawable.ic_backspace, PadButton.X)
        fun enter(w: Float) = Key(enterLabel, KeyFn.ENTER, w, hint = PadButton.START)
        fun space(w: Float) = Key("Espacio", KeyFn.SPACE, w, hint = PadButton.Y)
        rows = if (Prefs.kbLayout == KbLayout.SIDES) {
            // Las funciones en dos columnas, como en los teclados de consola: quedan siempre a la misma altura que las letras.
            val w = 1.45f
            val l = listOf(Key("Mayús", KeyFn.SHIFT, w, R.drawable.ic_shift, PadButton.L3), page(w), emoji(w), edit(w)); val r = listOf(del(w), enter(w), left(w), right(w))
            if (top.size >= 4) top.take(4).mapIndexed { i, x -> listOf(l[i]) + x + r[i] } + listOf(listOf(space(12.9f)))
            else listOf(listOf(l[0]) + top[0] + r[0], listOf(l[1]) + top[1] + r[1], listOf(l[2]) + top[2] + l[3], listOf(left(w), space(10f), right(w)))
        } else top + listOf(listOf(shiftK, page(1.1f), emoji(0.9f), edit(0.9f), space(2.1f), left(0.8f), right(0.8f), del(1.1f), enter(1.2f)))
        if (width > 0) place()
    }

    // --- Medidas ---
    private var gap = 0f; private var keyH = 0f; private var headH = 0f
    companion object {
        private val LETTERS = listOf("abcd", "efgh", "ijkl", "mnño", "pqrs", "tuvw", "xyz,", ".?!'")
        private val SIGNS = listOf("1234", "5678", "90.,", "@#$%", "&/()", "=+-_", "¿?¡!", "*\"':")
        private val SIDES = listOf(PadButton.X, PadButton.Y, PadButton.B, PadButton.A); private val SIDES_N = listOf(PadButton.Y, PadButton.X, PadButton.A, PadButton.B)
        private val OFF = arrayOf(floatArrayOf(-1f, 0f), floatArrayOf(0f, -1f), floatArrayOf(1f, 0f), floatArrayOf(0f, 1f)); private const val FACE = 0xFF141A3C.toInt()
        private val EMOJI = listOf("😂 🤣 😍 😎 😭 😅 😊 🥺 😡 🤔", "👍 👎 🙏 👏 💪 👀 🤝 ✌️ 👋 🫶", "❤️ 🔥 💀 🎉 ✨ 💯 🎮 🕹️ 🎵 🎤", "😴 🤯 😱 🥳 🙄 😏 🤡 👻 🐶 🐱")
        /** Alto y ancho del teclado según la pantalla y los renglones que lleve. */
        fun measure(w: Int, h: Int, scale: Float): Pair<Int, Int> {
            val wide = w > h
            if (Prefs.kbMode == KbMode.FLOWER) { val s = (if (wide) minOf(h * 0.78f, w * 0.5f) else minOf(w * 0.86f, h * 0.5f)) * scale; val a = s.coerceAtMost(minOf(w * 0.98f, h * (if (wide) 0.9f else 0.6f))); return a.toInt() to a.toInt() }
            val kw = (if (wide) minOf(w * 0.96f, h * 0.93f * scale) else w * 0.985f * scale.coerceAtMost(1f)).coerceAtMost(w.toFloat())
            return kw.toInt() to heightFor(kw, !wide, if (wide) 1f else scale.coerceAtLeast(0.8f)).coerceAtMost(h * (if (wide) 0.66f else 0.5f)).toInt()
        }
        fun heightFor(kw: Float, tall: Boolean, scale: Float = 1f): Float {
            val key = kw / 10.5f; val n = if (Prefs.kbNumbers) 5 else 4
            // En vertical las teclas son más altas, para que se lean y se toquen bien.
            return if (tall) key * (1.05f + 1.12f * n) * scale else key * (0.98f + 0.82f * n)
        }
    }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { place(); selReady = false }

    private fun place() {
        val w = width.toFloat(); val h = height.toFloat()
        gap = w * 0.0065f
        val side = w * 0.018f
        val tall = h > w * 0.55f
        headH = if (Prefs.kbMode == KbMode.FLOWER) h * 0.125f else h * (if (tall) 1.05f / (1.05f + 1.12f * rows.size) else 0.98f / (0.98f + 0.82f * rows.size))
        keyH = (h - headH - side * 0.7f - gap * (rows.size - 1)) / rows.size
        var y = headH
        for (r in rows) {
            val total = r.sumOf { it.span.toDouble() }.toFloat()
            // Dividido: un hueco al centro separa las dos mitades.
            val hole = if (Prefs.kbLayout == KbLayout.SPLIT && page != Page.EDIT) w * 0.13f else 0f
            val unit = (w - side * 2 - gap * (r.size - 1) - hole) / total
            var x = side; var sum = 0f; var cut = hole == 0f
            for (k in r) {
                if (!cut && sum + k.span / 2 > total / 2) { x += hole; cut = true }
                k.rect.set(x, y, x + unit * k.span, y + keyH); x += unit * k.span + gap; sum += k.span
            }
            y += keyH + gap
        }
        layPetals(); relayoutHead()
    }
    /** Arriba van: lo que se escribe, las sugerencias, el asa para mover y cerrar. */
    private fun relayoutHead() {
        val w = width.toFloat(); if (w == 0f) return
        val side = w * 0.018f; val t = headH * 0.16f; val b = headH * 0.84f; val s = b - t
        close.set(w - side - s, t, w - side, b); grip.set(close.left - gap - s, t, close.left - gap, b)
        if (Prefs.kbMic && !password) mic.set(grip.left - gap - s, t, grip.left - gap, b) else mic.setEmpty()
        val end = (if (mic.isEmpty) grip.left else mic.left) - gap
        val showSug = Prefs.suggestions && !password && suggestions.isNotEmpty()
        val x0 = if (!Prefs.kbPreview) side else if (showSug) side + (end - side) * 0.46f + gap else end
        box.set(side, t, if (Prefs.kbPreview) (if (showSug) x0 - gap else end) else side, b)
        val n = if (Prefs.kbPreview) 3 else 4
        val cw = (end - x0 - gap * (n - 1)) / n
        sug = if (!showSug) emptyList() else suggestions.take(n).mapIndexed { i, v -> Key(v, KeyFn.SUGGESTION).apply { rect.set(x0 + i * (cw + gap), t, x0 + i * (cw + gap) + cw, b) } }
    }

    // --- Flor: el joystick elige un pétalo y la letra sale con el botón que está en ese mismo lado ---
    /** Las páginas de emojis y de editar siguen con teclas. */
    val flower get() = Prefs.kbMode == KbMode.FLOWER && (page == Page.LETTERS || page == Page.SYMBOLS)
    var petal = -1; private set
    private var stickX = 0f; private var stickY = 0f
    private val grow = FloatArray(8); private val petalAt = Array(8) { FloatArray(2) }; private var fx = 0f; private var fy = 0f; private var petalR = 0f; private var ringR = 0f
    private fun layPetals() { val s = minOf(width.toFloat(), height - headH); fx = width / 2f; fy = headH + (height - headH) / 2f; petalR = s * 0.127f; ringR = s * 0.338f; for (i in 0..7) { val a = Math.toRadians(i * 45.0 - 90); petalAt[i][0] = fx + ringR * Math.cos(a).toFloat(); petalAt[i][1] = fy + ringR * Math.sin(a).toFloat() } }
    private fun petals() = if (page == Page.SYMBOLS) SIGNS else LETTERS
    /** Regresa true si cambió de pétalo. */
    fun aim(x: Float, y: Float): Boolean {
        val m = kotlin.math.hypot(x, y); if (abs(x - stickX) + abs(y - stickY) > 0.01f) { stickX = x; stickY = y; invalidate() }
        // Un poco de margen para que no brinque entre dos pétalos ni se suelte antes de tiempo.
        if (m < (if (petal < 0) 0.5f else 0.36f)) { if (petal >= 0) { petal = -1; invalidate() }; return false }
        val a = ((Math.toDegrees(Math.atan2(y.toDouble(), x.toDouble())) + 90 + 360) % 360).toFloat()
        if (petal >= 0) { val d = abs((a - petal * 45f + 540f) % 360f - 180f); if (d < 29f) return false }
        val n = Math.round(a / 45f) % 8; if (n == petal) return false
        petal = n; invalidate(); return true
    }
    /** Botón que queda de cada lado: izquierda, arriba, derecha y abajo. En los de Nintendo las letras van cambiadas. */
    private val sides get() = if (Pad.kind.glyphs == Glyphs.NINTENDO) SIDES_N else SIDES
    /** La letra de ese botón en el pétalo elegido, o null si no hay ninguno. */
    fun pluck(b: PadButton): String? { val i = petal; val n = sides.indexOf(b); if (i < 0 || n < 0) return null; bloom(i, n); return petals()[i][n].toString().let { if (shift && page == Page.LETTERS) it.uppercase() else it } }
    private fun bloom(i: Int, n: Int) { hitPetal = i; hitSide = n; tapAt = SystemClock.uptimeMillis(); if (!calm) ripples.add(petalAt[i][0] + OFF[n][0] * petalR * 0.56f, petalAt[i][1] + OFF[n][1] * petalR * 0.56f, width * 0.8f); invalidate() }
    private var hitPetal = -1; private var hitSide = -1
    private fun petalTouch(x: Float, y: Float): Boolean {
        for (i in 0..7) for (n in 0..3) { val lx = petalAt[i][0] + OFF[n][0] * petalR * 0.56f; val ly = petalAt[i][1] + OFF[n][1] * petalR * 0.56f; if (kotlin.math.hypot(x - lx, y - ly) < petalR * 0.42f) { bloom(i, n); val s = petals()[i][n].toString(); listener?.onKey(Key(s), if (shift && page == Page.LETTERS) s.uppercase() else s); return true } }
        return false
    }
    private fun drawFlower(c: Canvas, dt: Float): Boolean {
        val pal = skin.pal; var more = false; val now = SystemClock.uptimeMillis(); val font = Prefs.kbFont
        for (i in 0..7) { val to = if (i == petal) 1f else 0f; grow[i] += (to - grow[i]) * (1f - Math.exp((-dt * 22f).toDouble()).toFloat()); if (abs(to - grow[i]) < 0.01f) grow[i] = to else more = true }
        // El elegido va al final para que quede encima.
        for (i in (0..7).sortedBy { grow[it] }) {
            val g = grow[i]; val x = petalAt[i][0]; val y = petalAt[i][1]; val r = petalR * (1f + 0.24f * g); val w = if (calm) 0f else ripples.at(x, y)
            p.style = Paint.Style.FILL; p.color = see(mix(mix(skin.key or 0xFF000000.toInt(), ripples.tint, w * 0.7f), pal.accent, g)); if (Prefs.kbKeys != KbKeys.FLAT || g > 0.05f) if (Prefs.kbKeys == KbKeys.SOLID || g > 0.05f) c.drawCircle(x, y, r, p)
            if (Prefs.kbKeys == KbKeys.OUTLINE || Prefs.kbTheme == KbTheme.CONTRAST) { p.style = Paint.Style.STROKE; p.strokeWidth = petalR * 0.05f; p.color = mix(skin.edge or 0xFF000000.toInt(), ripples.tint, w); c.drawCircle(x, y, r, p); p.style = Paint.Style.FILL }
            val set = petals()[i]
            for (n in 0..3) {
                val lx = x + OFF[n][0] * r * 0.56f; val ly = y + OFF[n][1] * r * 0.56f; val b = sides[n]; val hit = i == hitPetal && n == hitSide && now - tapAt < 220
                if (g > 0.02f) { p.color = withAlpha(FACE, g); c.drawCircle(lx, ly, r * 0.37f, p); p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.07f; p.color = withAlpha(Pad.kind.color(b), g); c.drawCircle(lx, ly, r * 0.35f, p); p.style = Paint.Style.FILL }
                if (hit) { more = true; p.color = withAlpha(if (g > 0.5f) Pad.kind.color(b) else pal.accent, 0.6f * (1f - (now - tapAt) / 220f)); c.drawCircle(lx, ly, r * 0.44f, p) }
                tp.typeface = Fonts.medium; tp.textAlign = Paint.Align.CENTER; tp.textSize = r * (0.47f - 0.03f * g) * font; tp.color = mix(skin.ink, -1, g); val s = set[n].toString().let { if (shift && page == Page.LETTERS) it.uppercase() else it }; c.drawText(s, lx, ly + tp.textSize * 0.35f, tp)
            }
        }
        // El centro: por dónde va el joystick y qué hace cada botón mientras está suelto.
        val cr = ringR - petalR * 1.16f; p.color = see(skin.fn); c.drawCircle(fx, fy, cr, p)
        val off = 1f - grow.max(); if (off > 0.02f) {
            val gr = cr * 0.155f; tp.typeface = Fonts.medium; tp.textAlign = Paint.Align.LEFT; tp.textSize = cr * 0.2f; tp.color = withAlpha(skin.ink, off); val rows = listOf(PadButton.Y to "Espacio", PadButton.X to "Borrar", PadButton.A to "Acento", PadButton.B to "Cerrar")
            c.saveLayerAlpha(fx - cr, fy - cr, fx + cr, fy + cr, (off * 255).toInt()); rows.forEachIndexed { i, (b, s) -> val y = fy + (i - 1.5f) * cr * 0.37f; GlyphPainter.draw(c, fx - cr * 0.42f, y, gr, b, pal); tp.color = skin.ink; c.drawText(s, fx - cr * 0.18f, y + tp.textSize * 0.35f, tp) }; c.restore()
        }
        if (off < 0.98f) { p.color = withAlpha(pal.accent, 1f - off); c.drawCircle(fx + stickX * cr * 0.6f, fy + stickY * cr * 0.6f, cr * 0.2f, p) }
        // Atajos que no dependen del pétalo.
        val hr = petalR * 0.24f; val m = petalR * 0.3f; tp.textSize = hr * 1.25f; tp.typeface = Fonts.medium; tp.color = skin.soft
        fun corner(b: PadButton, s: String, left: Boolean, top: Boolean) { val y = if (top) headH + m + hr else height - m - hr; val hw = GlyphPainter.half(hr, b); if (left) { GlyphPainter.draw(c, m + hw, y, hr, b, pal); tp.textAlign = Paint.Align.LEFT; c.drawText(s, m, y + (if (top) hr * 2.4f else -hr * 1.6f), tp) } else { GlyphPainter.draw(c, width - m - hw, y, hr, b, pal); tp.textAlign = Paint.Align.RIGHT; c.drawText(s, width - m, y + (if (top) hr * 2.4f else -hr * 1.6f), tp) } }
        if (Prefs.kbHints) { corner(PadButton.LB, "Borrar", true, true); corner(PadButton.RB, "Espacio", false, true); corner(PadButton.LT, if (page == Page.SYMBOLS) "Letras" else "Símbolos", true, false); corner(PadButton.START, enterLabel, false, false) }
        return more
    }

    // --- Navegación ---
    private fun rowOf(r: Int) = if (r == -1) sug else rows.getOrElse(r) { rows.last() }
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
        if (k.alts.isEmpty() || page == Page.EDIT || page == Page.EMOJI) return false
        altKey = k; altIndex = 0; invalidate(); return true
    }
    fun commitAlt() {
        val k = altKey ?: return
        val ch = k.alts[altIndex].toString(); altKey = null
        tapKey = k; tapAt = SystemClock.uptimeMillis(); splash(k)
        listener?.onKey(k, if (shift && ch != "ß") ch.uppercase() else ch); invalidate()
    }
    fun cancelAlts() { altKey = null; invalidate() }
    /** Enciende la tecla cuando se usa su botón directo. */
    fun flash(fn: KeyFn) { rows.flatten().firstOrNull { it.fn == fn }?.let { tapKey = it; tapAt = SystemClock.uptimeMillis(); if (!flower) splash(it); invalidate() } }
    private fun splash(k: Key) { if (!calm && k.fn != KeyFn.SUGGESTION) ripples.add(k.rect.centerX(), k.rect.centerY(), width * 0.5f) }

    private fun fire(k: Key) {
        tapKey = k; tapAt = SystemClock.uptimeMillis(); splash(k); invalidate()
        if (k.fn == KeyFn.SUGGESTION) listener?.onSuggestion(sug.indexOf(k))
        else listener?.onKey(k, if (k.fn == KeyFn.TEXT && shift && page == Page.LETTERS) k.out.uppercase() else k.out)
    }

    // --- Dedo o clic del cursor ---
    private var touchKey: Key? = null
    private var dragging = false; private var lastX = 0f; private var lastY = 0f
    private val longTouch = Runnable { if (touchKey === current() && openAlts()) touchKey = null }
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (altKey != null) { cancelAlts(); return true }
                if (close.contains(e.x, e.y)) { listener?.onKey(Key("Cerrar", KeyFn.CLOSE), ""); return true }
                if (mic.contains(e.x, e.y)) { listener?.onKey(Key("Dictar", KeyFn.MIC), ""); return true }
                if (grip.contains(e.x, e.y)) { dragging = true; lastX = e.rawX; lastY = e.rawY; invalidate(); return true }
                if (flower && e.y > headH) { petalTouch(e.x, e.y); return true }
                select(e.x, e.y); touchKey = current()?.takeIf { it.rect.contains(e.x, e.y) }; if (touchKey != null) postDelayed(longTouch, 380)
            }
            MotionEvent.ACTION_MOVE -> if (dragging) { listener?.onDrag(e.rawX - lastX, e.rawY - lastY, false); lastX = e.rawX; lastY = e.rawY } else altKey?.let { k ->
                val i = ((e.x - altLeft(k)) / (k.rect.width() * 0.98f)).toInt().coerceIn(0, k.alts.length - 1)
                if (i != altIndex) { altIndex = i; invalidate() }
            } ?: run { if (touchKey?.rect?.contains(e.x, e.y) == false) { touchKey = null; removeCallbacks(longTouch) } }
            MotionEvent.ACTION_UP -> { removeCallbacks(longTouch); if (dragging) { dragging = false; listener?.onDrag(0f, 0f, true); invalidate() } else if (altKey != null) commitAlt() else touchKey?.let { fire(it) }; touchKey = null }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(longTouch); dragging = false; touchKey = null; altKey = null; invalidate() }
        }
        return true
    }
    private fun select(x: Float, y: Float) {
        for (r in -1 until rows.size) rowOf(r).forEachIndexed { i, k -> if (k.rect.contains(x, y)) { row = r; col = i; invalidate(); return } }
        row = row.coerceAtLeast(0)
    }

    // --- Dibujo ---
    private fun see(c: Int) = withAlpha(c, (c ushr 24) / 255f * glass)
    private fun cell(c: Canvas, r: RectF, rad: Float, color: Int, plain: Boolean = false) {
        when (if (plain) KbKeys.SOLID else Prefs.kbKeys) {
            KbKeys.SOLID -> { p.style = Paint.Style.FILL; p.color = see(color); c.drawRoundRect(r, rad, rad, p); if (Prefs.kbTheme == KbTheme.CONTRAST) outline(c, r, rad) }
            KbKeys.OUTLINE -> outline(c, r, rad)
            KbKeys.FLAT -> {}
        }
        p.style = Paint.Style.FILL
    }
    private fun outline(c: Canvas, r: RectF, rad: Float) { val w = (keyH * 0.028f).coerceAtLeast(1f); p.style = Paint.Style.STROKE; p.strokeWidth = w; p.color = withAlpha(skin.edge, (skin.edge ushr 24) / 255f * (0.35f + 0.65f * glass)); c.drawRoundRect(r.left + w / 2, r.top + w / 2, r.right - w / 2, r.bottom - w / 2, rad, rad, p); p.style = Paint.Style.FILL }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = (now - lastDraw).coerceIn(1, 40) / 1000f; lastDraw = now
        var more = false
        val pal = skin.pal; val kr = keyH * Prefs.kbShape.round; val hr = headH * 0.68f * Prefs.kbShape.round
        val rad = maxOf(width * 0.018f, kr * 0.7f)
        // Con poca opacidad, una sombra detrás de las letras las mantiene legibles sobre cualquier fondo.
        if (glass < 0.75f || Prefs.kbTheme == KbTheme.GLASS || Prefs.kbKeys == KbKeys.FLAT) tp.setShadowLayer(keyH * 0.09f, 0f, 0f, if (Pal.onColor(skin.ink) == -1) 0xB0FFFFFF.toInt() else 0xD9000000.toInt()) else tp.clearShadowLayer()
        p.style = Paint.Style.FILL; p.color = see(skin.bg); c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), rad, rad, p)
        if (Prefs.kbTheme == KbTheme.NEON) { p.style = Paint.Style.STROKE; p.strokeWidth = keyH * 0.05f; p.color = withAlpha(skin.edge, 0.5f); c.drawRoundRect(p.strokeWidth / 2, p.strokeWidth / 2, width - p.strokeWidth / 2, height - p.strokeWidth / 2, rad, rad, p); p.style = Paint.Style.FILL }
        drawHead(c, hr)

        val wave = !calm && ripples.alive(); if (wave) more = true
        if (flower) { if (drawFlower(c, dt)) more = true; for (k in sug) cell(c, k.rect, hr, skin.fn); for (k in sug) drawLabel(c, k, false); sug.take(2).forEachIndexed { i, k -> val s = headH * 0.13f; KeysPainter.draw(c, k.rect.right - s * 2.4f, k.rect.top + s * 1.3f, s, listOf(if (i == 0) "UP" else "DOWN"), pal) }; if (moving) drawMove(c, rad); if (more) postInvalidateOnAnimation(); return }
        val target = if (altKey == null) current()?.rect else null
        for (r in rows) for (k in r) { var col = when { k.fn == KeyFn.SHIFT && shift -> skin.edge; k.fn != KeyFn.TEXT || k.label.length > 2 && page == Page.EDIT -> skin.fn; else -> skin.key }; if (wave) { val v = ripples.at(k.rect.centerX(), k.rect.centerY()); if (v > 0.02f) { col = mix(col, ripples.tint, v * 0.75f); if (Prefs.kbKeys != KbKeys.SOLID) { p.style = Paint.Style.FILL; p.color = withAlpha(ripples.tint, v * 0.6f); c.drawRoundRect(k.rect, kr, kr, p) } } }; cell(c, k.rect, kr, col) }
        for (k in sug) cell(c, k.rect, hr, skin.fn)

        // Marco de selección: se desliza de tecla en tecla.
        if (target != null) {
            if (!selReady) { sel.set(target); selReady = true }
            val f = 1f - Math.exp((-dt * 26f).toDouble()).toFloat()
            sel.left += (target.left - sel.left) * f; sel.top += (target.top - sel.top) * f
            sel.right += (target.right - sel.right) * f; sel.bottom += (target.bottom - sel.bottom) * f
            if (abs(sel.left - target.left) + abs(sel.top - target.top) + abs(sel.right - target.right) < 0.8f) sel.set(target) else more = true
            val g = keyH * 0.045f
            p.color = withAlpha(pal.accent, 0.35f); c.drawRoundRect(sel.left - g, sel.top - g, sel.right + g, sel.bottom + g, kr + g, kr + g, p)
            p.color = pal.accent; c.drawRoundRect(sel, kr, kr, p)
        }
        val since = now - tapAt
        tapKey?.let { k -> if (since < 220) { more = true; p.color = withAlpha(if (sel.contains(k.rect.centerX(), k.rect.centerY())) pal.onAccent else pal.accent, 0.35f * (1f - since / 220f)); c.drawRoundRect(k.rect, kr, kr, p) } else tapKey = null }

        for (r in rows) for (k in r) drawLabel(c, k, target != null && sel.contains(k.rect.centerX(), k.rect.centerY()))
        for (k in sug) drawLabel(c, k, target != null && sel.contains(k.rect.centerX(), k.rect.centerY()))
        altKey?.let { drawAlts(c, it, kr) }
        if (caret) { drawCaret(c, rad, ((now - caretAt) / 130f).coerceIn(0f, 1f)); if (now - caretAt < 130) more = true }
        if (moving) drawMove(c, rad)
        if (more) postInvalidateOnAnimation()
    }

    private fun drawHead(c: Canvas, hr: Float) {
        val cy = headH * 0.5f; val pal = skin.pal
        if (Prefs.kbPreview) {
            cell(c, box, hr, mix(skin.bg or 0xFF000000.toInt(), if (Pal.onColor(skin.ink) == -1) -1 else 0xFF000000.toInt(), 0.35f), plain = true)
            tp.typeface = Fonts.medium; tp.textSize = headH * 0.31f; tp.textAlign = Paint.Align.LEFT
            fun show(s: String) = (if (password) "•".repeat(s.length) else s).replace('\n', ' ')
            val before = if (talk >= 0) show(heard).ifEmpty { "Te escucho…" } else show(preview.first); val after = if (talk >= 0) "" else show(preview.second)
            val x = box.left + headH * 0.22f; val inner = box.width() - headH * 0.44f; val base = cy + tp.textSize * 0.35f; val cw = headH * 0.035f
            if (before.isEmpty() && after.isEmpty()) {
                tp.color = skin.soft; c.drawText(TextUtils.ellipsize("Escribe con el control", tp, inner, TextUtils.TruncateAt.END).toString(), x + headH * 0.06f, base, tp)
                p.color = pal.accent; c.drawRect(x, headH * 0.28f, x + cw, headH * 0.72f, p)
            } else {
                tp.color = skin.ink
                val b = TextUtils.ellipsize(before, tp, inner * (if (after.isEmpty()) 0.96f else 0.8f), TextUtils.TruncateAt.START).toString()
                c.drawText(b, x, base, tp)
                val cx = x + tp.measureText(b)
                p.color = pal.accent; c.drawRect(cx + 1, headH * 0.28f, cx + 1 + cw, headH * 0.72f, p)
                tp.color = skin.soft
                c.drawText(TextUtils.ellipsize(after, tp, (x + inner - cx - headH * 0.08f).coerceAtLeast(0f), TextUtils.TruncateAt.END).toString(), cx + headH * 0.07f, base, tp)
            }
        }
        if (!mic.isEmpty) { cell(c, mic, hr, skin.fn); if (talk >= 0) { p.color = pal.accent; c.drawRoundRect(mic, hr, hr, p); p.color = withAlpha(pal.accent, 0.35f); val g = mic.height() * (0.08f + 0.22f * talk); c.drawRoundRect(mic.left - g, mic.top - g, mic.right + g, mic.bottom + g, hr + g, hr + g, p) }; icon(c, R.drawable.ic_mic, mic.centerX(), mic.centerY(), mic.height() * 0.27f, if (talk >= 0) pal.onAccent else skin.ink) }
        cell(c, grip, hr, skin.fn)
        if (dragging) { p.color = pal.accent; c.drawRoundRect(grip, hr, hr, p) }
        icon(c, R.drawable.ic_move, grip.centerX(), grip.centerY(), grip.height() * 0.26f, if (dragging) pal.onAccent else skin.ink)
        cell(c, close, hr, skin.fn)
        GlyphPainter.draw(c, close.centerX(), close.centerY(), close.height() * 0.27f, PadButton.B, pal)
    }
    private fun icon(c: Canvas, res: Int, x: Float, y: Float, s: Float, color: Int) = context.getDrawable(res)!!.mutate().run { setTint(color); setBounds((x - s).toInt(), (y - s).toInt(), (x + s).toInt(), (y + s).toInt()); draw(c) }

    private fun drawLabel(c: Canvas, k: Key, on: Boolean) {
        val r = k.rect; val pal = skin.pal; val color = if (on) pal.onAccent else skin.ink
        val hint = if (Prefs.kbHints) k.hint else null
        val textual = k.fn != KeyFn.TEXT || (k.label.length > 1 && page != Page.EMOJI)
        val zoom = Prefs.kbFont
        tp.textAlign = Paint.Align.CENTER; tp.color = color
        tp.typeface = if (textual) Fonts.bold else Fonts.medium
        val ic = if (k.fn == KeyFn.SHIFT && caps) R.drawable.ic_caps else k.icon
        val hr = minOf(keyH * 0.165f, r.width() * 0.17f)
        // La pista del botón va arriba a la derecha de la tecla.
        if (hint != null) GlyphPainter.draw(c, r.right - GlyphPainter.half(hr, hint) - hr * 0.35f, r.top + hr * 1.3f, hr, hint, pal)
        val dy = if (hint != null) keyH * 0.11f else 0f
        val inline = page == Page.EDIT && k.fn != KeyFn.EDIT && k.fn != KeyFn.SHIFT && k.fn != KeyFn.LEFT && k.fn != KeyFn.RIGHT && k.fn != KeyFn.DELETE && k.fn != KeyFn.EMOJI
        if (ic != 0 && !inline) { icon(c, ic, r.centerX(), r.centerY() + dy * 0.6f, minOf(keyH * 0.23f * zoom, r.width() * 0.26f), color); return }
        val label = if (k.fn == KeyFn.TEXT && shift && page == Page.LETTERS) k.label.uppercase() else k.label
        tp.textSize = when { k.fn == KeyFn.SUGGESTION -> headH * 0.29f; textual -> keyH * 0.28f * zoom; else -> minOf(keyH, r.width() * 1.25f) * 0.43f * zoom }
        val max = r.width() * 0.88f - if (ic != 0) keyH * 0.42f else 0f
        val m = tp.measureText(label); if (m > max) tp.textSize *= max / m
        var x = r.centerX()
        if (ic != 0) {
            val s = keyH * 0.16f; val tw = tp.measureText(label); val left = r.centerX() - (tw + s * 2.5f) / 2
            icon(c, ic, left + s, r.centerY(), s, color); x = left + s * 2.5f + tw / 2
        }
        c.drawText(label, x, r.centerY() + tp.textSize * 0.35f + dy, tp)
        if (k.alts.isNotEmpty() && page == Page.LETTERS && k.label[0].isLetter()) {
            tp.textSize = keyH * 0.2f; tp.color = withAlpha(color, 0.6f); c.drawText(k.alts[0].toString().let { if (shift) it.uppercase() else it }, r.right - keyH * 0.18f, r.top + keyH * 0.27f, tp)
        }
    }

    private fun altLeft(k: Key): Float {
        val w = k.rect.width() * 0.98f * k.alts.length
        return (k.rect.centerX() - k.rect.width() / 2).coerceAtMost(width - w - width * 0.02f).coerceAtLeast(width * 0.02f)
    }
    private fun drawAlts(c: Canvas, k: Key, kr: Float) {
        val pal = skin.pal; tp.clearShadowLayer()
        val cw = k.rect.width() * 0.98f; val x = altLeft(k); val h = keyH; val y = (k.rect.top - h - gap * 2).coerceAtLeast(gap)
        val m = gap; p.color = pal.shellEdge or 0xFF000000.toInt()
        c.drawRoundRect(x - m, y - m, x + cw * k.alts.length + m, y + h + m, kr + m, kr + m, p)
        tp.typeface = Fonts.medium; tp.textAlign = Paint.Align.CENTER; tp.textSize = h * 0.44f
        k.alts.forEachIndexed { i, ch ->
            val on = i == altIndex
            if (on) { p.color = pal.accent; c.drawRoundRect(x + i * cw, y, x + (i + 1) * cw, y + h, kr, kr, p) }
            tp.color = if (on) pal.onAccent else pal.ink
            c.drawText(ch.toString().let { if (shift && it != "ß") it.uppercase() else it }, x + i * cw + cw / 2, y + h * 0.66f, tp)
        }
    }

    /** Qué hace cada botón mientras se mueve la rayita. */
    private fun drawCaret(c: Canvas, rad: Float, f: Float) {
        val pal = skin.pal; tp.clearShadowLayer(); val y0 = headH; val h = height - y0; val w = width.toFloat()
        p.style = Paint.Style.FILL; p.color = withAlpha(pal.bg, 0.95f * f); c.drawRoundRect(0f, y0, w, height.toFloat(), rad, rad, p)
        val l = listOf(listOf("LEFT", "RIGHT") to "Letra por letra", listOf("UP", "DOWN") to "Por renglón", listOf("LB", "RB") to "Por palabra", listOf("SELECT", "START") to "Al inicio o al final", listOf("A") to "Seleccionar", listOf("L3") to "Seleccionar todo", listOf("X") to "Borrar", listOf("Y") to "Copiar", listOf("B") to "Pegar")
        val cols = if (w > h * 1.5f) 2 else 1; val n = (l.size + cols - 1) / cols; val lh = h / (n + 0.6f); val r = minOf(lh * 0.29f, w * 0.022f); val cw = w / cols; val m = w * 0.045f
        tp.typeface = Fonts.bold; tp.textAlign = Paint.Align.LEFT; tp.textSize = minOf(lh * 0.42f, w * (if (cols == 2) 0.03f else 0.042f)); tp.color = withAlpha(pal.ink, f); val gl = l.maxOf { KeysPainter.rowWidth(r, it.first) } + r * 1.3f
        l.forEachIndexed { i, (k, t) -> val x = cw * (i / n) + m; val y = y0 + lh * (i % n + 0.8f); KeysPainter.row(c, x, y, r, k, pal); c.drawText(TextUtils.ellipsize(t, tp, cw - gl - m * 1.2f, TextUtils.TruncateAt.END).toString(), x + gl, y + tp.textSize * 0.35f, tp) }
    }

    /** Instrucciones mientras se acomoda con el control. */
    private fun drawMove(c: Canvas, rad: Float) {
        val pal = skin.pal; tp.clearShadowLayer()
        p.color = withAlpha(pal.bg, 0.86f); c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), rad, rad, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = height * 0.012f; p.color = pal.accent; c.drawRoundRect(p.strokeWidth, p.strokeWidth, width - p.strokeWidth, height - p.strokeWidth, rad, rad, p); p.style = Paint.Style.FILL
        val lines = listOf(emptyList<PadButton>() to "Muévelo con cualquier joystick", listOf(PadButton.LB, PadButton.RB) to "Más chico o más grande", listOf(PadButton.LT, PadButton.RT) to "Más o menos transparente", listOf(PadButton.Y) to "Que se acomode solo", listOf(PadButton.A) to "Listo")
        val lh = height / (lines.size + 0.8f); val r = lh * 0.27f
        tp.typeface = Fonts.bold; tp.textAlign = Paint.Align.LEFT; tp.textSize = minOf(lh * 0.42f, width * 0.042f); tp.color = pal.ink
        val gl = lines.maxOf { l -> l.first.sumOf { (GlyphPainter.half(r, it) * 2 + r * 0.5f).toDouble() }.toFloat() } + r
        val wide = gl + lines.maxOf { tp.measureText(it.second) }; val x0 = (width - wide) / 2f
        lines.forEachIndexed { i, (bs, t) ->
            val y = lh * (i + 0.9f); var x = x0 + gl - r
            bs.reversed().forEach { b -> val hw = GlyphPainter.half(r, b); GlyphPainter.draw(c, x - hw, y, r, b, pal); x -= hw * 2 + r * 0.5f }
            if (bs.isEmpty()) icon(c, R.drawable.ic_stick, x0 + gl - r * 2.1f, y, r * 1.1f, pal.accent)
            tp.color = pal.ink; tp.textSize = minOf(lh * 0.42f, width * 0.042f); tp.textAlign = Paint.Align.LEFT; tp.typeface = Fonts.bold
            c.drawText(t, x0 + gl, y + tp.textSize * 0.35f, tp)
        }
    }
}
