package com.lalocf.padcursor.service

import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.os.SystemClock
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Feel
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.overlay.Key
import com.lalocf.padcursor.overlay.KeyFn
import com.lalocf.padcursor.overlay.KeyboardView

/** Une el teclado dibujado, los botones del control y el campo de texto. */
class KeyboardController(private val s: PadService, private val text: TextBridge) : KeyboardView.Listener {
    private val h = Handler(Looper.getMainLooper())
    private val suggest = Suggest()
    private val word = StringBuilder()
    private var view: KeyboardView? = null
    val open get() = view != null

    fun open(): Boolean {
        if (view != null) return true
        val stage = s.stage ?: return false
        val v = stage.showKeyboard(this, s.typingInGame) ?: return false
        view = v; word.clear()
        onField()
        v.reset(text.isNumber)
        text.read { b, a -> if (view === v) { v.preview = b to a; if (b.isEmpty() && text.wantsCaps) v.shift = true } }
        lookField(); h.postDelayed({ lookField() }, 450)   // Algunas apps mueven el campo al recibir el foco
        return true
    }

    fun close() {
        if (view == null) return
        if (moving) moveMode(false)
        talk.cancel(); view = null; caret = false; h.removeCallbacks(showCaret); plucked = null; h.removeCallbacks(longPetal); h.removeCallbacks(longFlip); stopRepeat(); h.removeCallbacks(longA); aDown = false
        suggest.save(); s.stage?.hideKeyboard()
    }

    private var looking = false
    /** Ubica el renglón donde se escribe para que el teclado no lo tape. */
    private fun lookField() {
        if (looking || view == null || moving) return
        looking = true; s.finder.focusedField { r -> looking = false; if (view != null && !moving) s.stage?.avoid(r) }
    }

    // --- Acomodarlo con el control ---
    var moving = false; private set
    fun moveMode(on: Boolean) {
        val v = view ?: return
        if (moving == on) return
        moving = on; v.moving = on; stopRepeat(); h.removeCallbacks(longFlip)
        if (!on && dragged) s.stage?.keepKeyboardSpot()
        dragged = false
    }
    private var dragged = false
    fun drag(dx: Float, dy: Float) { dragged = true; s.stage?.nudgeKeyboard(dx, dy) }
    override fun onDrag(dx: Float, dy: Float, done: Boolean) { if (done) s.stage?.keepKeyboardSpot() else s.stage?.nudgeKeyboard(dx, dy) }
    private fun arrange(b: PadButton) {
        val k = s.stage?.kind ?: return
        fun glass(d: Float) { if (s.typingInGame) Prefs.kbGameOpacity = (Prefs.kbGameOpacity + d).coerceIn(0.15f, 1f) else Prefs.kbOpacity = (Prefs.kbOpacity + d).coerceIn(0.15f, 1f) }
        when (b) {
            PadButton.LB -> repeat { if (dragged) s.stage?.keepKeyboardSpot(); Prefs.setKbSize(k, (Prefs.kbSize(k) - 0.04f).coerceAtLeast(0.5f)) }
            PadButton.RB -> repeat { if (dragged) s.stage?.keepKeyboardSpot(); Prefs.setKbSize(k, (Prefs.kbSize(k) + 0.04f).coerceAtMost(1.7f)) }
            PadButton.LT -> repeat { glass(-0.05f) }
            PadButton.RT -> repeat { glass(0.05f) }
            PadButton.Y -> { moving = false; dragged = false; view?.moving = false; s.stage?.autoKeyboard(); lookField() }
            PadButton.A, PadButton.B, PadButton.R3, PadButton.START -> moveMode(false)
            else -> {}
        }
    }
    private val longFlip = Runnable { flipDown = false; moveMode(true); s.buzz() }
    private var flipDown = false

    /** Cambió el campo de texto (por ejemplo, de usuario a contraseña). */
    fun onField() {
        val v = view ?: return
        v.password = text.isPassword; v.enterLabel = text.enterLabel
        word.clear(); said.clear(); v.suggestions = emptyList(); refresh(); lookField()
    }

    // --- Botones ---
    private var aDown = false; private var aLong = false
    private val longA = Runnable { if (aDown && view?.openAlts() == true) { aLong = true; s.buzz(Feel.KEY) } }
    private var repeating: Runnable? = null

    // --- Mover la rayita: gatillo izquierdo mantenido ---
    /** Con el gatillo mantenido, la cruceta y el joystick mueven la rayita en vez de las teclas. */
    var caret = false; private set
    private var caretAt = 0L; private var caretUsed = false; private var marking = false; private var marked = false
    private val showCaret = Runnable { if (caret) { caretUsed = true; view?.caret = true; s.buzz(Feel.MOVE) } }
    private fun caretDown() { caret = true; caretUsed = false; marking = false; marked = false; caretAt = SystemClock.uptimeMillis(); h.removeCallbacks(showCaret); h.postDelayed(showCaret, 230) }
    private fun caretUp() {
        if (!caret) return; caret = false; marking = false; h.removeCallbacks(showCaret); view?.caret = false; stopRepeat()
        if (!caretUsed) view?.let { it.flash(KeyFn.PAGE); it.cyclePage() }
    }
    private fun caretKey(b: PadButton) {
        if (!caretUsed) { h.removeCallbacks(showCaret); caretUsed = true; view?.caret = true }
        when (b) {
            PadButton.LB -> repeat { go(KeyEvent.KEYCODE_DPAD_LEFT, CTRL) }
            PadButton.RB -> repeat { go(KeyEvent.KEYCODE_DPAD_RIGHT, CTRL) }
            PadButton.A -> { marking = true; marked = false }
            PadButton.X -> repeat { delete() }
            PadButton.Y -> onKey(Key("Copiar", KeyFn.COPY), "")
            PadButton.B -> onKey(Key("Pegar", KeyFn.PASTE), "")
            PadButton.SELECT -> go(KeyEvent.KEYCODE_MOVE_HOME, CTRL)
            PadButton.START -> go(KeyEvent.KEYCODE_MOVE_END, CTRL)
            PadButton.L3, PadButton.R3 -> menu(android.R.id.selectAll, "Todo seleccionado")
            else -> {}
        }
    }
    private fun caretStep(dx: Int, dy: Int) {
        if (!caretUsed) { h.removeCallbacks(showCaret); caretUsed = true; view?.caret = true }
        // En el primer renglón, subir sacaría del campo: por eso se revisa si hay algo antes o después.
        if (dx != 0) go(if (dx < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT, 0)
        else { val p = view?.preview; if (p != null && (if (dy < 0) p.first else p.second).isNotEmpty()) go(if (dy < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN, 0) }
    }
    private fun go(code: Int, meta: Int) { val m = meta or if (marking) SHIFT else 0; if (marking) marked = true; text.move(code, m); word.clear(); refresh() }

    fun press(b: PadButton) {
        val v = view ?: return
        // Mientras se dicta, el botón de cerrar lo cancela y cualquier otro termina.
        if (talk.on) { s.buzz(Feel.KEY); if (b == PadButton.B) talk.cancel() else talk.finish(); return }
        if (caret && b != PadButton.LT && b != PadButton.RT && b != PadButton.PAD) { caretKey(b); s.buzz(Feel.KEY); return }
        if (b == PadButton.LT && Prefs.kbCaret && !moving && !v.altsOpen) { caretDown(); return }
        if (moving) { arrange(b); s.buzz(Feel.KEY); return }
        if (v.flower && petalPress(v, b)) { s.buzz(Feel.KEY); return }
        when (b) {
            PadButton.A -> { aDown = true; aLong = false; h.postDelayed(longA, 330) }
            PadButton.B -> if (v.altsOpen) { v.cancelAlts(); aLong = false; aDown = false } else s.closeKeyboard()
            PadButton.X -> repeat { v.flash(KeyFn.DELETE); delete() }
            PadButton.Y -> { v.flash(KeyFn.SPACE); type(" "); if (Prefs.kbMic && !text.isPassword) h.postDelayed(longSpace, 480) }
            PadButton.LB -> repeat { move(-1) }
            PadButton.RB -> repeat { move(1) }
            PadButton.LT -> { v.flash(KeyFn.PAGE); v.cyclePage() }
            PadButton.L3 -> { v.flash(KeyFn.SHIFT); toggleShift() }
            PadButton.START -> { v.flash(KeyFn.ENTER); enter() }
            PadButton.SELECT -> v.toggle(KeyboardView.Page.EDIT)
            PadButton.RT -> s.clickDown()
            PadButton.R3 -> { flipDown = true; h.postDelayed(longFlip, 420) }
            PadButton.PAD -> s.clickDown()
            PadButton.MODE, PadButton.SHARE -> {}
        }
        s.buzz(Feel.KEY)
    }

    // --- Dictado ---
    private val longSpace = Runnable { text.backspace(); word.clear(); s.buzz(Feel.CLICK); dictate() }
    private val talk = Dictation(s, object : Dictation.Out {
        override fun hearing(level: Float, partial: String) { view?.let { it.heard = partial; it.talk = level } }
        override fun said(text: String) = write(text)
        override fun ended() { view?.let { it.talk = -1f; it.heard = "" }; updateSuggestions(); refresh() }
    })
    fun dictate() { if (text.isPassword) { s.toast("En una contraseña no se dicta", R.drawable.ic_mic); return }; word.clear(); talk.toggle() }
    /** Pone lo dictado, separado de lo que ya había. */
    fun write(t: String) = text.read { b, _ -> val gap = b.isNotEmpty() && !b.last().isWhitespace() && t.first().isLetterOrDigit(); val up = text.wantsCaps && (b.isBlank() || Regex("[.!?\\n]\\s*$").containsMatchIn(b)); val x = (if (gap) " " else "") + if (up) t.replaceFirstChar { it.uppercase() } else t; if (!text.insert(x)) s.toast("Primero toca un campo de texto", R.drawable.ic_keyboard); refresh() }

    // --- Flor ---
    val flower get() = view?.flower == true
    /** Joystick que elige el pétalo. */
    fun aim(x: Float, y: Float) { if (view?.aim(x, y) == true) s.buzz(Feel.MOVE) }
    private var plucked: PadButton? = null
    /** Al mantener el botón, la letra que se acaba de escribir cambia a su acento. */
    private val longPetal = Runnable { if (plucked != null && accent()) s.buzz(Feel.KEY) }
    private fun petalPress(v: KeyboardView, b: PadButton): Boolean {
        // La posición de este instante, no la del último cuadro dibujado: al escribir rápido puede ir un paso atrás.
        if (Prefs.swapSticks) v.aim(Pad.rx, Pad.ry) else v.aim(Pad.lx, Pad.ly); val t = v.pluck(b)
        if (t != null) { type(t); plucked = b; h.removeCallbacks(longPetal); h.postDelayed(longPetal, 360); return true }
        when (b) {
            PadButton.A -> accent()
            PadButton.LB -> repeat { delete() }
            PadButton.RB -> repeat { type(" ") }
            else -> return false
        }
        return true
    }
    /** La última letra pasa a su siguiente variante: a, á, à… Regresa false si no tiene. */
    private fun accent(): Boolean {
        val c = word.lastOrNull() ?: return false; val low = c.lowercaseChar()
        val ring = ACCENTS.firstOrNull { low in it } ?: return false; val n = ring[(ring.indexOf(low) + 1) % ring.length].let { if (c.isUpperCase()) it.uppercaseChar() else it }
        text.replaceBefore(1, n.toString()); word.setLength(word.length - 1); word.append(n); updateSuggestions(); refresh(); return true
    }
    fun flowerStep(dx: Int, dy: Int) { s.buzz(Feel.MOVE); if (dx != 0) move(dx) else onSuggestion(if (dy < 0) 0 else 1) }

    fun release(b: PadButton) {
        val v = view
        if (b == PadButton.LT && caret) { caretUp(); return }
        if (caret && b == PadButton.A && marking) { marking = false; if (!marked) { go(KeyEvent.KEYCODE_DPAD_LEFT, CTRL); go(KeyEvent.KEYCODE_DPAD_RIGHT, CTRL or SHIFT) }; return }
        if (b == plucked) { plucked = null; h.removeCallbacks(longPetal); return }
        when (b) {
            PadButton.A -> {
                h.removeCallbacks(longA)
                if (aDown && v != null) { if (aLong) v.commitAlt() else v.press() }
                aDown = false; aLong = false
            }
            PadButton.Y -> h.removeCallbacks(longSpace)
            PadButton.RT, PadButton.PAD -> { stopRepeat(); s.clickUp() }
            PadButton.X, PadButton.LB, PadButton.RB, PadButton.LT -> stopRepeat()
            PadButton.R3 -> { h.removeCallbacks(longFlip); if (flipDown) { flipDown = false; s.stage?.flipKeyboard() } }
            else -> {}
        }
    }

    fun step(dx: Int, dy: Int) { val v = view ?: return; if (caret) { s.buzz(Feel.MOVE); caretStep(dx, dy); return }; s.buzz(Feel.MOVE); if (!aLong) h.removeCallbacks(longA); v.step(dx, dy) }

    private fun repeat(f: () -> Unit) {
        stopRepeat(); f()
        var n = 0
        val r = object : Runnable { override fun run() { f(); n++; h.postDelayed(this, if (n > 12) 32 else 75) } }
        repeating = r; h.postDelayed(r, 380)
    }
    private fun stopRepeat() { repeating?.let { h.removeCallbacks(it) }; repeating = null }

    // --- Teclas ---
    override fun onKey(key: Key, text: String) {
        val v = view ?: return
        when (key.fn) {
            KeyFn.TEXT -> type(text)
            KeyFn.SPACE -> type(" ")
            KeyFn.SHIFT -> toggleShift()
            KeyFn.PAGE -> v.cyclePage()
            KeyFn.EDIT -> v.toggle(KeyboardView.Page.EDIT)
            KeyFn.EMOJI -> v.toggle(KeyboardView.Page.EMOJI)
            KeyFn.LEFT -> move(-1)
            KeyFn.RIGHT -> move(1)
            KeyFn.DELETE -> delete()
            KeyFn.ENTER -> enter()
            KeyFn.CLOSE -> s.closeKeyboard()
            KeyFn.SELECT_ALL -> menu(android.R.id.selectAll, "Todo seleccionado")
            KeyFn.COPY -> this.text.copy(false) { ok -> word.clear(); refresh(); s.toast(if (ok) "Copiado" else "Selecciona primero el texto", R.drawable.ic_copy) }
            KeyFn.CUT -> this.text.copy(true) { ok -> word.clear(); refresh(); s.toast(if (ok) "Cortado" else "Selecciona primero el texto", R.drawable.ic_cut) }
            KeyFn.PASTE -> menu(android.R.id.paste, null)
            KeyFn.UNDO -> menu(android.R.id.undo, null)
            KeyFn.DELETE_WORD -> { this.text.key(KeyEvent.KEYCODE_DEL, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON); word.clear(); refresh() }
            KeyFn.LINE_START -> { this.text.key(KeyEvent.KEYCODE_MOVE_HOME); word.clear(); refresh() }
            KeyFn.LINE_END -> { this.text.key(KeyEvent.KEYCODE_MOVE_END); word.clear(); refresh() }
            KeyFn.MIC -> dictate()
            KeyFn.SUGGESTION -> {}
        }
    }

    override fun onSuggestion(index: Int) {
        val v = view ?: return
        val w = v.suggestions.getOrNull(index) ?: return
        text.replaceBefore(word.length, "$w "); learn(w); word.clear()
        v.shift = v.caps; updateSuggestions(); refresh()
    }

    private fun type(t: String) {
        val v = view ?: return
        if (!text.insert(t)) { s.toast("Primero toca un campo de texto", R.drawable.ic_keyboard); return }
        if (t.length == 1 && t[0].isLetter()) word.append(t) else { if (word.isNotEmpty()) learn(word.toString()); word.clear() }
        if (t.any { it in ".!?\n" }) said.clear()
        if (v.shift && !v.caps && t.isNotBlank()) v.shift = false
        updateSuggestions(); refresh(capsAfter = t == " ")
    }
    /** Últimas palabras de la frase, para proponer la que sigue. */
    private val said = ArrayDeque<String>()
    private fun learn(w: String) { if (text.isPlainField || w.isEmpty() || !w.all { it.isLetter() }) { said.clear(); return }; suggest.learn(w); suggest.follow(said, w); said.addLast(w); while (said.size > 2) said.removeFirst() }
    private fun hear(b: String) { said.clear(); b.takeLast(120).split('.', '!', '?', '\n').last().split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }.takeLast(2).forEach { said.addLast(it) } }
    private fun delete() { text.backspace(); if (word.isNotEmpty()) word.setLength(word.length - 1); updateSuggestions(); refresh() }
    private fun move(d: Int) { text.key(if (d < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT); word.clear(); updateSuggestions(); refresh() }
    private fun enter() { if (word.isNotEmpty()) learn(word.toString()); word.clear(); if (text.enter()) s.closeKeyboard() else { updateSuggestions(); refresh() } }
    private fun menu(id: Int, msg: String?) { text.menu(id); word.clear(); refresh(); msg?.let { s.toast(it, R.drawable.ic_check) } }

    /** Mayús: una vez para una letra, dos para dejarla fija. */
    private fun toggleShift() { val v = view ?: return; if (!v.shift) v.shift = true else if (!v.caps) v.caps = true else v.shift = false }

    private fun updateSuggestions() {
        val v = view ?: return
        v.suggestions = if (Prefs.suggestions && !text.isPlainField) (if (word.isEmpty()) suggest.next(said) else suggest.find(word.toString())) else emptyList()
    }

    private val relook = Runnable { lookField() }
    private var reading: Runnable? = null
    private fun refresh(capsAfter: Boolean = false) {
        reading?.let { h.removeCallbacks(it) }
        val r = Runnable {
            text.read { b, a ->
                val v = view ?: return@read
                v.preview = b to a
                // Borrar o mover el cursor cambia lo que hay antes: se vuelve a leer la frase.
                if (word.isEmpty()) { if (b.isEmpty() || b.last().isWhitespace()) { hear(b); updateSuggestions() } else v.suggestions = emptyList(); v.invalidate() }
                if (capsAfter && text.wantsCaps && Regex("[.!?] $").containsMatchIn(b)) v.shift = true
            }
        }
        reading = r; h.postDelayed(r, 60)
        h.removeCallbacks(relook); h.postDelayed(relook, 350)
    }
    private companion object { const val CTRL = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON; const val SHIFT = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON; val ACCENTS = listOf("aáàä", "eéèë", "iíìï", "oóòö", "uúü", "nñ", "cç") }
}
