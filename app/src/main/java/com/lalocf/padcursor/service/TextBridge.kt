package com.lalocf.padcursor.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import java.util.concurrent.Executors

/** Escribe en el campo de texto que esté activo, en cualquier app. */
class TextBridge(private val service: AccessibilityService) {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private val ic: InputMethod.AccessibilityInputConnection? get() = service.inputMethod?.currentInputConnection
    private val info: EditorInfo? get() = service.inputMethod?.currentInputEditorInfo
    private val inputType get() = info?.inputType ?: InputType.TYPE_NULL

    val ready get() = service.inputMethod?.currentInputStarted == true && ic != null && inputType != InputType.TYPE_NULL
    fun close() { worker.shutdownNow() }

    val isPassword: Boolean get() {
        val c = inputType and InputType.TYPE_MASK_CLASS; val v = inputType and InputType.TYPE_MASK_VARIATION
        return (c == InputType.TYPE_CLASS_TEXT && (v == InputType.TYPE_TEXT_VARIATION_PASSWORD || v == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD || v == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)) ||
            (c == InputType.TYPE_CLASS_NUMBER && v == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
    }
    /** Correos, enlaces y contraseñas: sin mayúscula automática ni sugerencias. */
    val isPlainField: Boolean get() {
        val v = inputType and InputType.TYPE_MASK_VARIATION
        return isPassword || v == InputType.TYPE_TEXT_VARIATION_URI || v == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS || v == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
    }
    val isNumber: Boolean get() = (inputType and InputType.TYPE_MASK_CLASS).let { it == InputType.TYPE_CLASS_NUMBER || it == InputType.TYPE_CLASS_PHONE }
    val wantsCaps: Boolean get() = (inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT && !isPlainField &&
        inputType and (InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_CAP_WORDS) != 0

    val enterLabel: String get() = when (editorAction()) {
        EditorInfo.IME_ACTION_SEARCH -> "Buscar"
        EditorInfo.IME_ACTION_SEND -> "Enviar"
        EditorInfo.IME_ACTION_GO -> "Ir"
        EditorInfo.IME_ACTION_NEXT -> "Siguiente"
        EditorInfo.IME_ACTION_DONE -> "Listo"
        else -> "Intro"
    }

    private fun editorAction(): Int {
        val o = info?.imeOptions ?: return EditorInfo.IME_ACTION_NONE
        if (o and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return EditorInfo.IME_ACTION_NONE
        return o and EditorInfo.IME_MASK_ACTION
    }

    fun insert(text: String): Boolean {
        val c = ic
        if (c != null && inputType != InputType.TYPE_NULL) { c.commitText(text, 1, null); return true }
        return editNode { t, a, b -> t.replaceRange(a, b, text) to a + text.length }
    }

    fun replaceBefore(count: Int, text: String): Boolean {
        val c = ic
        if (c != null && inputType != InputType.TYPE_NULL) { if (count > 0) c.deleteSurroundingText(count, 0); c.commitText(text, 1, null); return true }
        return editNode { t, a, b -> val s = (a - count).coerceAtLeast(0); t.replaceRange(s, b, text) to s + text.length }
    }

    fun backspace() {
        if (ic != null) key(KeyEvent.KEYCODE_DEL)
        else editNode { t, a, b -> val s = if (a == b) (a - 1).coerceAtLeast(0) else a; t.removeRange(s, b) to s }
    }

    /** Regresa true si la acción cierra el campo (buscar, enviar, listo). */
    fun enter(): Boolean {
        val c = ic ?: return false
        val a = editorAction()
        return if (a != EditorInfo.IME_ACTION_NONE && a != EditorInfo.IME_ACTION_UNSPECIFIED) {
            c.performEditorAction(a); a != EditorInfo.IME_ACTION_NEXT
        } else { key(KeyEvent.KEYCODE_ENTER); false }
    }

    fun key(code: Int, meta: Int = 0) {
        val c = ic ?: return
        val t = SystemClock.uptimeMillis()
        c.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, meta))
        c.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0, meta))
    }

    /** Mueve la rayita con una tecla; si la app no recibe teclas, se cambia su posición a mano. */
    fun move(code: Int, meta: Int) {
        if (ic != null && inputType != InputType.TYPE_NULL) { key(code, meta); return }
        val n = service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable } ?: return; val t = if (n.isShowingHintText) "" else n.text?.toString().orEmpty(); val a = n.textSelectionStart.coerceIn(0, t.length); var b = n.textSelectionEnd.coerceIn(0, t.length); val far = meta and KeyEvent.META_CTRL_ON != 0
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { if (b > 0) b--; if (far) while (b > 0 && !(t[b].isLetterOrDigit() && !t[b - 1].isLetterOrDigit())) b-- }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { if (b < t.length) b++; if (far) while (b < t.length && !(!t[b].isLetterOrDigit() && t[b - 1].isLetterOrDigit())) b++ }
            KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_DPAD_UP -> b = 0; KeyEvent.KEYCODE_MOVE_END, KeyEvent.KEYCODE_DPAD_DOWN -> b = t.length
        }
        n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply { putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, if (meta and KeyEvent.META_SHIFT_ON != 0) a else b); putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, b) })
    }

    /** Lo último que se copió, o null si era una contraseña. */
    var lastCopied: String? = null; private set
    fun menu(id: Int) { ic?.performContextMenuAction(id) }
    /** Copia o corta lo seleccionado y lo guarda en el historial, menos si es una contraseña. */
    fun copy(cut: Boolean, result: (Boolean) -> Unit) {
        val c = ic.takeIf { inputType != InputType.TYPE_NULL }; val secret = isPassword
        worker.execute {
            var t: String? = null
            if (c != null) runCatching { c.getSurroundingText(4000, 4000, 0)?.let { s -> val a = minOf(s.selectionStart, s.selectionEnd); val b = maxOf(s.selectionStart, s.selectionEnd); if (a >= 0 && b > a) t = s.text.substring(a, b.coerceAtMost(s.text.length)) } }
            if (t != null) main.post { menu(if (cut) android.R.id.cut else android.R.id.copy) }
            else if (!cut) runCatching { t = pageSelection() }
            val s = t; main.post { lastCopied = s?.takeIf { !secret }; if (s != null && !secret) com.lalocf.padcursor.core.Clips.add(s); result(s != null) }
        }
    }
    /** Texto marcado en una página o mensaje, donde no se puede escribir. */
    private fun pageSelection(): String? {
        val q = ArrayDeque<AccessibilityNodeInfo>(); q.add(service.rootInActiveWindow ?: return null); var n = 0
        while (q.isNotEmpty() && n++ < 600) {
            val x = q.removeFirst(); val a = x.textSelectionStart; val b = x.textSelectionEnd; val t = x.text
            if (t != null && a >= 0 && b > a && b <= t.length && !x.isPassword) return if (x.performAction(AccessibilityNodeInfo.ACTION_COPY)) t.substring(a, b) else null
            for (i in 0 until x.childCount) x.getChild(i)?.let { q.add(it) }
        }
        return null
    }

    /** Lee el texto alrededor del cursor para mostrarlo arriba del teclado. */
    fun read(result: (before: String, after: String) -> Unit) {
        val c = ic ?: return
        worker.execute {
            val s = runCatching { c.getSurroundingText(80, 40, 0) }.getOrNull() ?: return@execute
            val t = s.text.toString(); val i = s.selectionStart.coerceIn(0, t.length); val j = s.selectionEnd.coerceIn(i, t.length)
            main.post { result(t.substring(0, i), t.substring(j)) }
        }
    }

    /** Plan B para apps sin conexión de texto: se cambia el contenido del campo completo. */
    private fun editNode(edit: (String, Int, Int) -> Pair<String, Int>): Boolean {
        val n = service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable } ?: return false
        val t = if (n.isShowingHintText) "" else n.text?.toString().orEmpty()
        val a = n.textSelectionStart.let { if (it in 0..t.length) it else t.length }
        val b = n.textSelectionEnd.let { if (it in a..t.length) it else a }
        val (out, pos) = edit(t, a, b)
        val ok = n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, out) })
        if (ok) n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, pos); putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, pos)
        })
        return ok
    }
}
