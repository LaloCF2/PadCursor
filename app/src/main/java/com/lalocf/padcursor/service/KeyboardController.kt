package com.lalocf.padcursor.service

import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import com.lalocf.padcursor.R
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
        val v = stage.showKeyboard(this) ?: return false
        view = v; word.clear()
        onField()
        v.reset(text.isNumber)
        text.read { b, a -> if (view === v) { v.preview = b to a; if (b.isEmpty() && text.wantsCaps) v.shift = true } }
        s.finder.focusedField { r -> if (view === v) s.stage?.avoid(r) }
        return true
    }

    fun close() {
        if (view == null) return
        view = null; stopRepeat(); h.removeCallbacks(longA); aDown = false
        suggest.save(); s.stage?.hideKeyboard()
    }

    /** Cambió el campo de texto (por ejemplo, de usuario a contraseña). */
    fun onField() {
        val v = view ?: return
        v.password = text.isPassword; v.enterLabel = text.enterLabel
        word.clear(); v.suggestions = emptyList(); refresh()
    }

    // --- Botones ---
    private var aDown = false; private var aLong = false
    private val longA = Runnable { if (aDown && view?.openAlts() == true) { aLong = true; s.buzz() } }
    private var repeating: Runnable? = null

    fun press(b: PadButton) {
        val v = view ?: return
        when (b) {
            PadButton.A -> { aDown = true; aLong = false; h.postDelayed(longA, 330) }
            PadButton.B -> if (v.altsOpen) { v.cancelAlts(); aLong = false; aDown = false } else s.closeKeyboard()
            PadButton.X -> repeat { v.flash(KeyFn.DELETE); delete() }
            PadButton.Y -> { v.flash(KeyFn.SPACE); type(" ") }
            PadButton.LB -> repeat { move(-1) }
            PadButton.RB -> repeat { move(1) }
            PadButton.LT -> { v.flash(KeyFn.PAGE); v.cyclePage() }
            PadButton.L3 -> { v.flash(KeyFn.SHIFT); toggleShift() }
            PadButton.START -> { v.flash(KeyFn.ENTER); enter() }
            PadButton.SELECT -> v.setPage(if (v.page == KeyboardView.Page.EDIT) KeyboardView.Page.LETTERS else KeyboardView.Page.EDIT)
            PadButton.RT -> s.clickDown()
            PadButton.R3 -> s.stage?.flipKeyboard()
        }
        s.buzz()
    }

    fun release(b: PadButton) {
        val v = view
        when (b) {
            PadButton.A -> {
                h.removeCallbacks(longA)
                if (aDown && v != null) { if (aLong) v.commitAlt() else v.press() }
                aDown = false; aLong = false
            }
            PadButton.RT -> s.clickUp()
            PadButton.X, PadButton.LB, PadButton.RB -> stopRepeat()
            else -> {}
        }
    }

    fun step(dx: Int, dy: Int) { val v = view ?: return; if (!aLong) h.removeCallbacks(longA); v.step(dx, dy) }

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
            KeyFn.EDIT -> v.setPage(if (v.page == KeyboardView.Page.EDIT) KeyboardView.Page.LETTERS else KeyboardView.Page.EDIT)
            KeyFn.LEFT -> move(-1)
            KeyFn.RIGHT -> move(1)
            KeyFn.DELETE -> delete()
            KeyFn.ENTER -> enter()
            KeyFn.CLOSE -> s.closeKeyboard()
            KeyFn.SELECT_ALL -> menu(android.R.id.selectAll, "Todo seleccionado")
            KeyFn.COPY -> menu(android.R.id.copy, "Copiado")
            KeyFn.CUT -> menu(android.R.id.cut, "Cortado")
            KeyFn.PASTE -> menu(android.R.id.paste, null)
            KeyFn.UNDO -> menu(android.R.id.undo, null)
            KeyFn.DELETE_WORD -> { this.text.key(KeyEvent.KEYCODE_DEL, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON); word.clear(); refresh() }
            KeyFn.LINE_START -> { this.text.key(KeyEvent.KEYCODE_MOVE_HOME); word.clear(); refresh() }
            KeyFn.LINE_END -> { this.text.key(KeyEvent.KEYCODE_MOVE_END); word.clear(); refresh() }
            KeyFn.SUGGESTION -> {}
        }
    }

    override fun onSuggestion(index: Int) {
        val v = view ?: return
        val w = v.suggestions.getOrNull(index) ?: return
        text.replaceBefore(word.length, "$w "); learn(w); word.clear()
        v.shift = v.caps; v.suggestions = emptyList(); refresh()
    }

    private fun type(t: String) {
        val v = view ?: return
        if (!text.insert(t)) { s.toast("Primero toca un campo de texto", R.drawable.ic_keyboard); return }
        if (t.length == 1 && t[0].isLetter()) word.append(t) else { if (word.isNotEmpty()) learn(word.toString()); word.clear() }
        if (v.shift && !v.caps && t.isNotBlank()) v.shift = false
        updateSuggestions(); refresh(capsAfter = t == " ")
    }
    private fun learn(w: String) { if (!text.isPlainField) suggest.learn(w) }
    private fun delete() { text.backspace(); if (word.isNotEmpty()) word.setLength(word.length - 1); updateSuggestions(); refresh() }
    private fun move(d: Int) { text.key(if (d < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT); word.clear(); updateSuggestions(); refresh() }
    private fun enter() { if (word.isNotEmpty()) learn(word.toString()); word.clear(); if (text.enter()) s.closeKeyboard() else { updateSuggestions(); refresh() } }
    private fun menu(id: Int, msg: String?) { text.menu(id); word.clear(); refresh(); msg?.let { s.toast(it, R.drawable.ic_check) } }

    /** Mayús: una vez para una letra, dos para dejarla fija. */
    private fun toggleShift() { val v = view ?: return; if (!v.shift) v.shift = true else if (!v.caps) v.caps = true else v.shift = false }

    private fun updateSuggestions() {
        val v = view ?: return
        v.suggestions = if (Prefs.suggestions && !text.isPlainField) suggest.find(word.toString()) else emptyList()
    }

    private var reading: Runnable? = null
    private fun refresh(capsAfter: Boolean = false) {
        reading?.let { h.removeCallbacks(it) }
        val r = Runnable {
            text.read { b, a ->
                val v = view ?: return@read
                v.preview = b to a
                if (capsAfter && text.wantsCaps && Regex("[.!?] $").containsMatchIn(b)) v.shift = true
            }
        }
        reading = r; h.postDelayed(r, 60)
    }
}
