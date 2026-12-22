package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.ActionGroup
import com.lalocf.padcursor.core.CursorStyle
import com.lalocf.padcursor.core.DpadMode
import com.lalocf.padcursor.core.PadAction
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.ScreenKind
import com.lalocf.padcursor.core.Screens
import com.lalocf.padcursor.overlay.CursorPainter
import com.lalocf.padcursor.overlay.KeyboardView
import com.lalocf.padcursor.service.PadService
import kotlin.concurrent.thread

private fun MainActivity.currentKind(): ScreenKind = PadService.instance?.stage?.kind ?: Screens.kind(this, display!!)
private fun pct(v: Float) = "${Math.round(v * 100)}%"

/** Muestra el cursor tal como se verá, sobre fondo claro y oscuro a la vez. */
@SuppressLint("ViewConstructor")
class CursorPreview(ctx: Context, private val pal: Pal) : View(ctx) {
    private val painter = CursorPainter(); private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val clip = Path()
    private var x = 0.5f; private var y = 0.5f; private var press = 0f
    var kind = ScreenKind.PHONE; set(v) { field = v; invalidate() }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val r = 20f * resources.displayMetrics.density
        clip.rewind(); clip.addRoundRect(0f, 0f, w, h, r, r, Path.Direction.CW); c.save(); c.clipPath(clip)
        p.color = 0xFFF7FAFA.toInt(); c.drawRect(0f, 0f, w, h, p); p.color = 0xFF0D1B21.toInt(); c.drawRect(w / 2, 0f, w, h, p)
        // Renglones de mentira para comparar el tamaño con texto real
        val lh = 9f * resources.displayMetrics.density
        for (s in 0..1) for (i in 0..3) { p.color = if (s == 0) 0xFFD5DFE2.toInt() else 0xFF22363F.toInt(); val l = s * w / 2 + w * 0.05f; c.drawRoundRect(l, h * 0.2f + i * lh * 2.3f, l + w * (0.38f - (i * 7 % 4) * 0.05f), h * 0.2f + i * lh * 2.3f + lh, lh / 2, lh / 2, p) }
        c.restore()
        val m = resources.displayMetrics
        val rad = 27f * minOf(m.widthPixels, m.heightPixels) / 1080f * Prefs.size(kind)
        painter.draw(c, x * w, y * h, rad, Prefs.style, Prefs.color, Prefs.opacity, press)
    }
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        x = (e.x / width).coerceIn(0f, 1f); y = (e.y / height).coerceIn(0f, 1f); press = if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) 0f else 1f
        if (e.actionMasked == MotionEvent.ACTION_DOWN) parent.requestDisallowInterceptTouchEvent(true)
        invalidate(); return true
    }
}

class CursorPage(private val a: MainActivity) {
    private val k = a.kit; private val pal = a.pal
    private val colors = listOf(0xFFFF8A1F, 0xFFFFC928, 0xFF45C36A, 0xFF1FC7C1, 0xFF2F9BFF, 0xFF7C74FF, 0xFFFF5CA8, 0xFFF0483E, 0xFFFFFFFF, 0xFF1B2B33).map { it.toInt() }

    fun build(): View {
        val prev = CursorPreview(a, pal).apply { kind = a.currentKind(); contentDescription = "Vista previa del cursor" }
        val look = k.col(prev.also { it.layoutParams = k.lp(h = k.dp(150)) })
        look.updateFirst(k.dp(150))
        look.addView(k.panel(
            k.padded(k.col(k.text("Forma", 16.5, face = Fonts.medium)).apply { addView(k.choices(CursorStyle.values().toList(), Prefs.style, { it.title }) { Prefs.style = it; prev.invalidate() }, k.lp(top = 10)) }),
            k.padded(k.col(k.text("Color", 16.5, face = Fonts.medium)).apply { addView(k.note("La app también toma este color."), k.lp(top = 3)); addView(swatches(), k.lp(top = 12)) }),
            k.slider("Opacidad", 0.35f, 1f, Prefs.opacity, ::pct) { Prefs.opacity = it; prev.invalidate() },
            k.toggle("Estela al moverse", null, Prefs.trail) { Prefs.trail = it },
            k.toggle("Onda al hacer clic", null, Prefs.ripple) { Prefs.ripple = it },
            k.slider("Ocultar sin usarlo", 0f, 30f, Prefs.hideSeconds.toFloat(), { if (it < 1f) "Nunca" else "${it.toInt()} s" }) { Prefs.hideSeconds = it.toInt() },
        ), k.lp(top = 12))

        val per = FrameLayout(a)
        fun sizes(kd: ScreenKind) {
            prev.kind = kd; per.removeAllViews()
            per.addView(k.col(
                k.slider("Tamaño", 0.4f, 2.5f, Prefs.size(kd), ::pct) { Prefs.setSize(kd, it); prev.invalidate() },
                k.slider("Velocidad", 0.3f, 2.5f, Prefs.speed(kd), ::pct) { Prefs.setSpeed(kd, it) }))
        }
        sizes(a.currentKind())
        val feel = k.col(k.section("Tamaño y velocidad por pantalla"))
        feel.addView(k.note("Cada pantalla guarda lo suyo y se aplica solo al cambiar."), k.lp(top = 4))
        feel.addView(k.panel(k.padded(k.choices(ScreenKind.values().toList(), a.currentKind(), { it.title }) { sizes(it) }), per), k.lp(top = 12))
        feel.addView(k.section("Joysticks"), k.lp(top = 28))
        feel.addView(k.panel(
            k.toggle("Intercambiar joysticks", "El izquierdo mueve el cursor y el derecho desplaza.", Prefs.swapSticks) { Prefs.swapSticks = it },
            k.toggle("Movimiento suave", "Acelera y frena poco a poco.", Prefs.smooth) { Prefs.smooth = it },
            k.slider("Precisión al mover poquito", 1f, 3.2f, Prefs.curve, { when { it < 1.4f -> "Baja"; it < 2.3f -> "Media"; else -> "Alta" } }) { Prefs.curve = it },
            k.slider("Zona muerta", 0.04f, 0.4f, Prefs.deadzone, ::pct) { Prefs.deadzone = it },
            k.padded(k.note("Súbela si el cursor se mueve solo."), t = 8),
        ), k.lp(top = 12))
        feel.addView(k.section("Desplazar y cruceta"), k.lp(top = 28))
        feel.addView(k.panel(
            k.slider("Velocidad al desplazar", 0.3f, 2.5f, Prefs.scrollSpeed, ::pct) { Prefs.scrollSpeed = it },
            k.toggle("Invertir dirección", "La página sigue al joystick.", Prefs.invertScroll) { Prefs.invertScroll = it },
            k.padded(k.col(k.text("La cruceta sirve para", 16.5, face = Fonts.medium)).apply { addView(k.choices(DpadMode.values().toList(), Prefs.dpad, { it.title }) { Prefs.dpad = it }, k.lp(top = 10)) }),
        ), k.lp(top = 12))
        return a.twoColumns("Cursor", look, feel)
    }
    private fun LinearLayout.updateFirst(h: Int) { getChildAt(0).layoutParams = k.lp(h = h) }

    private fun swatches(): View = Flow(a, k.dp(10)).apply {
        colors.forEach { c ->
            val on = Prefs.color == c
            addView(FrameLayout(a).apply {
                background = k.pressable(k.shape(c, 14, if (on) pal.ink else pal.line, if (on) 3 else 1), 14); isClickable = true; isFocusable = true
                contentDescription = "Color " + String.format("#%06X", c and 0xFFFFFF)
                if (on) addView(k.icon(R.drawable.ic_check, Pal.onColor(c), 22), FrameLayout.LayoutParams(k.dp(22), k.dp(22), Gravity.CENTER))
                layoutParams = ViewGroup.LayoutParams(k.dp(44), k.dp(44)); minimumWidth = k.dp(44); minimumHeight = k.dp(44)
                setOnClickListener { a.setColor(c) }
            })
        }
    }
}

/** En pantallas anchas, dos columnas; en el teléfono, una debajo de la otra. */
fun MainActivity.twoColumns(title: String, left: View, right: View): View {
    val out = kit.col(kit.title(title))
    if (widthDp >= 900) out.addView(LinearLayout(this).apply {
        addView(left, LinearLayout.LayoutParams(0, -2, 1f)); addView(right, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = kit.dp(28) })
    }, kit.lp(top = 18))
    else { out.addView(left, kit.lp(top = 16)); out.addView(right, kit.lp(top = 28)) }
    return out
}

class ButtonsPage(private val a: MainActivity) {
    private val k = a.kit; private val pal = a.pal
    private lateinit var pad: ControllerView
    private val labels = HashMap<PadButton, Pair<ImageView, TextView>>()

    fun build(): View {
        pad = ControllerView(a, pal).apply { onPick = { pick(it) }; contentDescription = "Toca un botón del control para cambiarlo" }
        val left = k.col(pad)
        left.addView(k.note("Toca un botón del dibujo o de la lista para cambiar lo que hace. Con el teclado abierto, los botones escriben y cada tecla muestra el suyo."), k.lp(top = 10))
        left.addView(k.panel(k.toggle("Vibrar al hacer clic", "Un toque corto en el control.", Prefs.vibrate) { Prefs.vibrate = it }), k.lp(top = 16))
        left.addView(k.button("Volver a los botones originales", R.drawable.ic_undo) { Prefs.resetActions(); labels.keys.forEach { paint(it) } }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(12) })
        val rows = PadButton.values().map { b ->
            val ic = k.icon(R.drawable.ic_none, pal.accentText, 24); val tx = k.ellipsized(k.text("", 16.5, face = Fonts.medium), 2)
            labels[b] = ic to tx
            k.row(FrameLayout(a).apply { addView(k.glyph(b, 32), FrameLayout.LayoutParams(k.dp(if (b.color != 0) 32 else 50), k.dp(32), Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(k.dp(54), k.dp(34)) }, ic.apply { (layoutParams as LinearLayout.LayoutParams).leftMargin = k.dp(12) }, tx.apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(12) } }).apply {
                setPadding(k.dp(14), k.dp(12), k.dp(16), k.dp(12)); background = k.pressable(null, 14); isClickable = true; isFocusable = true; setOnClickListener { pick(b) }
            }
        }
        labels.keys.forEach { paint(it) }
        return a.twoColumns("Botones", left, k.panel(*rows.toTypedArray()))
    }
    private fun paint(b: PadButton) { val x = Prefs.action(b); labels[b]?.let { (i, t) -> i.setImageResource(x.icon); t.text = x.title } }

    private fun pick(b: PadButton) {
        pad.selected = b
        val body = k.col(); val cur = Prefs.action(b)
        ActionGroup.values().forEachIndexed { i, g ->
            body.addView(k.text(g.title, 15.5, pal.soft, Fonts.bold), k.lp(top = if (i == 0) 0 else 18))
            body.addView(Grid(a, k.dp(220), k.dp(8), 2).apply {
                PadAction.values().filter { it.group == g }.forEach { act ->
                    val on = act == cur; val fg = if (on) pal.onAccent else pal.ink
                    addView(k.row(k.icon(act.icon, fg, 22), k.text(act.title, 15.5, fg, Fonts.medium).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(12) } }).apply {
                        background = k.pressable(k.shape(if (on) pal.accent else pal.panel, 13), 13); setPadding(k.dp(14), k.dp(12), k.dp(12), k.dp(12)); isClickable = true; isFocusable = true
                        setOnClickListener { Prefs.setAction(b, act); paint(b); pad.selected = null; a.closeSheet() }
                    })
                }
            }, k.lp(top = 8))
        }
        a.openSheet(b.title, body)
    }
}

class KeyboardPage(private val a: MainActivity) {
    private val k = a.kit; private val pal = a.pal
    fun build(): View {
        val kbv = KeyboardView(a).apply { lightPal = pal; suggestions = listOf("juego", "juegos", "jugar"); preview = "Vamos a ju" to ""; reset(false) }
        kbv.listener = object : KeyboardView.Listener {
            override fun onKey(key: com.lalocf.padcursor.overlay.Key, text: String) { when (key.fn) {
                com.lalocf.padcursor.overlay.KeyFn.TEXT -> { kbv.preview = kbv.preview.first + text to ""; kbv.shift = kbv.caps }
                com.lalocf.padcursor.overlay.KeyFn.SPACE -> kbv.preview = kbv.preview.first + " " to ""
                com.lalocf.padcursor.overlay.KeyFn.DELETE -> kbv.preview = kbv.preview.first.dropLast(1) to ""
                com.lalocf.padcursor.overlay.KeyFn.SHIFT -> kbv.shift = !kbv.shift
                com.lalocf.padcursor.overlay.KeyFn.PAGE -> kbv.cyclePage()
                com.lalocf.padcursor.overlay.KeyFn.EDIT -> kbv.setPage(if (kbv.page == KeyboardView.Page.EDIT) KeyboardView.Page.LETTERS else KeyboardView.Page.EDIT)
                else -> {} } }
            override fun onSuggestion(index: Int) { kbv.preview = kbv.preview.first.substringBeforeLast(' ', "") + " " + kbv.suggestions[index] + " " to "" }
        }
        val holder = object : FrameLayout(a) {
            override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, MeasureSpec.makeMeasureSpec((MeasureSpec.getSize(w) / 10.5f * 5.18f).toInt(), MeasureSpec.EXACTLY))
        }.apply { addView(kbv, FrameLayout.LayoutParams(-1, -1)) }
        val left = k.col(holder)
        left.addView(k.note("Así se ve. Puedes tocar las teclas para probarlo aquí."), k.lp(top = 10))
        val tips = Grid(a, k.dp(210), k.dp(8), 2)
        listOf(PadButton.A to "Escribir la tecla. Mantén en una vocal para el acento.", PadButton.X to "Borrar", PadButton.Y to "Espacio", PadButton.B to "Cerrar", PadButton.L3 to "Mayúsculas", PadButton.LT to "Símbolos",
            PadButton.LB to "Mover en el texto, junto con RB", PadButton.SELECT to "Copiar, pegar y más", PadButton.START to "Intro, buscar o enviar", PadButton.RT to "Clic con el cursor", PadButton.R3 to "Pasar el teclado arriba o abajo").forEach { (b, t) ->
            tips.addView(k.row(FrameLayout(a).apply { layoutParams = LinearLayout.LayoutParams(k.dp(52), k.dp(32)); addView(k.glyph(b, 30), FrameLayout.LayoutParams(k.dp(if (b.color != 0) 30 else 48), k.dp(30), Gravity.CENTER)) }, k.text(t, 15).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(10) } }).apply { setPadding(k.dp(8), k.dp(8), k.dp(8), k.dp(8)) })
        }
        left.addView(k.section("Botones al escribir"), k.lp(top = 24)); left.addView(tips, k.lp(top = 8))

        val per = FrameLayout(a)
        fun size(kd: ScreenKind) { per.removeAllViews(); per.addView(k.slider("Tamaño del teclado", 0.6f, 1.6f, Prefs.kbSize(kd), ::pct) { Prefs.setKbSize(kd, it) }) }
        size(a.currentKind())
        val right = k.col(k.panel(
            k.toggle("Abrir al tocar un campo de texto", "Solo cuando el clic viene del control.", Prefs.autoKeyboard) { Prefs.autoKeyboard = it },
            k.toggle("Esconder el teclado normal", "Mientras usas el control. Al pausar o desconectarlo, vuelve.", Prefs.hideSystemKeyboard) { Prefs.hideSystemKeyboard = it },
            k.toggle("Sugerencias de palabras", null, Prefs.suggestions) { Prefs.suggestions = it },
            k.toggle("Aprender mis palabras", "Se guardan solo en este dispositivo. Nunca en contraseñas.", Prefs.learnWords) { Prefs.learnWords = it },
        ))
        right.addView(k.section("Tamaño por pantalla"), k.lp(top = 28))
        right.addView(k.panel(k.padded(k.choices(ScreenKind.values().toList(), a.currentKind(), { it.title }) { size(it) }), per), k.lp(top = 12))
        return a.twoColumns("Teclado", left, right)
    }
}

/** Lista de apps donde PadCursor se quita solo para dejar libre el control. */
class GamesPage(private val a: MainActivity) {
    private val k = a.kit; private val pal = a.pal
    private class AppRow(val pkg: String, val name: String, val icon: Drawable, val game: Boolean)
    private var all: List<AppRow> = emptyList(); private var shown: List<AppRow> = emptyList(); private var query = ""

    private fun paused(r: AppRow) = r.pkg in Prefs.pausedApps || (r.game && Prefs.pauseInGames && r.pkg !in Prefs.allowedGames)
    private fun set(r: AppRow, on: Boolean) {
        if (on) { Prefs.allowedGames -= r.pkg; if (!(r.game && Prefs.pauseInGames)) Prefs.pausedApps += r.pkg }
        else { Prefs.pausedApps -= r.pkg; if (r.game) Prefs.allowedGames += r.pkg }
    }

    fun build(): View {
        val head = k.col(k.title("Pausa en juegos"))
        head.addView(k.text("En estas apps el control queda libre para jugar. Al salir, el cursor regresa solo.", 16.5, pal.soft), k.lp(top = 8))
        val adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(i: Int) = shown[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, old: View?, parent: ViewGroup?): View {
                val r = shown[i]
                val sw = Switch(a, pal, paused(r))
                return k.row(ImageView(a).apply { setImageDrawable(r.icon); layoutParams = LinearLayout.LayoutParams(k.dp(40), k.dp(40)) },
                    k.col(k.ellipsized(k.text(r.name, 16.5, face = Fonts.medium))).apply { if (r.game) addView(k.note("Juego"), k.lp(top = 2)); layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(14) } }, sw.apply { layoutParams = LinearLayout.LayoutParams(k.dp(52), k.dp(32)) }).apply {
                    setPadding(k.dp(10), k.dp(11), k.dp(10), k.dp(11)); background = k.pressable(null, 14); isFocusable = true; isClickable = true
                    setOnClickListener { sw.on = !sw.on; set(r, sw.on) }
                }
            }
        }
        fun filter() { shown = all.filter { query.isEmpty() || it.name.contains(query, true) }.sortedWith(compareByDescending<AppRow> { paused(it) }.thenBy { it.name.lowercase() }); adapter.notifyDataSetChanged() }
        head.addView(k.panel(
            k.toggle("Pausar en todos los juegos", "Detecta los juegos instalados. Abajo puedes cambiar cada uno.", Prefs.pauseInGames) { Prefs.pauseInGames = it; filter() },
            k.row(k.icon(R.drawable.ic_info, pal.soft, 24), k.note("En cualquier momento, Menú y Ver a la vez pausa o reanuda.").apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(14) } }).apply { setPadding(k.dp(18), k.dp(14), k.dp(18), k.dp(14)) },
        ), k.lp(top = 18))
        head.addView(EditText(a).apply {
            hint = "Buscar app"; setHintTextColor(pal.soft); setTextColor(pal.ink); typeface = Fonts.medium; textSize = 16.5f; background = k.shape(pal.panel, 14); isSingleLine = true; imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setPadding(k.dp(18), k.dp(14), k.dp(18), k.dp(14))
            addTextChangedListener(object : TextWatcher { override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {} override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {} override fun afterTextChanged(s: Editable?) { query = s.toString().trim(); filter() } })
        }, k.lp(top = 18))
        head.setPadding(0, 0, 0, k.dp(8))
        thread {
            val pm = a.packageManager
            val list = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map { it.activityInfo.applicationInfo }.distinctBy { it.packageName }.filter { it.packageName != a.packageName }
                .map { AppRow(it.packageName, it.loadLabel(pm).toString(), it.loadIcon(pm), it.category == ApplicationInfo.CATEGORY_GAME) }
            a.runOnUiThread { all = list; filter() }
        }
        val side = k.dp(if (a.widthDp >= 900) 36 else if (a.wide) 24 else 18)
        return ListView(a).apply {
            divider = null; selector = android.graphics.drawable.ColorDrawable(0); isVerticalScrollBarEnabled = false; clipToPadding = false; itemsCanFocus = true; descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            setPadding(side, k.dp(if (a.wide) 26 else 18), side + (if (a.widthDp > 1660) k.dp(a.widthDp - 1630) else 0), k.dp(32))
            addHeaderView(head, null, false); this.adapter = adapter
        }
    }
}
