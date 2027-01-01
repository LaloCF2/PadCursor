package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Canvas
import android.graphics.Paint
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
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.ActionGroup
import com.lalocf.padcursor.core.Apps
import com.lalocf.padcursor.core.Bind
import com.lalocf.padcursor.core.CursorStyle
import com.lalocf.padcursor.core.DpadMode
import com.lalocf.padcursor.core.KbKeys
import com.lalocf.padcursor.core.KbLetters
import com.lalocf.padcursor.core.KbPlace
import com.lalocf.padcursor.core.KbShape
import com.lalocf.padcursor.core.KbLayout
import com.lalocf.padcursor.core.KbTheme
import com.lalocf.padcursor.core.GameGyro
import com.lalocf.padcursor.core.Perf
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadAction
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.ScreenKind
import com.lalocf.padcursor.core.Screens
import com.lalocf.padcursor.core.WheelPlace
import com.lalocf.padcursor.core.WheelStyle
import com.lalocf.padcursor.overlay.CursorPainter
import com.lalocf.padcursor.overlay.Key
import com.lalocf.padcursor.overlay.KeyFn
import com.lalocf.padcursor.overlay.KeyboardView
import com.lalocf.padcursor.overlay.WheelView
import com.lalocf.padcursor.service.PadExtras
import com.lalocf.padcursor.service.PadService
import kotlin.concurrent.thread

fun MainActivity.currentKind(): ScreenKind = PadService.instance?.stage?.kind ?: Screens.kind(this, display!!)
fun pct(v: Float) = "${Math.round(v * 100)}%"
fun ms(v: Float) = "%.2f s".format(v / 1000f)

/** Muestra el cursor tal como se verá, sobre fondo claro y oscuro a la vez. Pasea solo hasta que lo tocas. */
@SuppressLint("ViewConstructor")
class CursorPreview(ctx: Context, pal: Pal) : Paper(ctx, pal) {
    private val painter = CursorPainter()
    private var x = 0.5f; private var y = 0.5f; private var press = 0f; private var manual = false
    private val trail = ArrayDeque<FloatArray>(); private val animated = android.animation.ValueAnimator.areAnimatorsEnabled()
    var kind = ScreenKind.PHONE; set(v) { field = v; invalidate() }
    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val w = width.toFloat(); val h = height.toFloat()
        if (!manual && animated) { val t = android.os.SystemClock.uptimeMillis() / 1000f; x = 0.5f + 0.34f * kotlin.math.cos(t * 0.7f); y = 0.5f + 0.26f * kotlin.math.sin(t * 1.4f); press = if (t % 4.2f < 0.3f) 1f else 0f }
        val m = resources.displayMetrics
        val rad = 27f * minOf(m.widthPixels, m.heightPixels) / 1080f * Prefs.size(kind)
        trail.addLast(floatArrayOf(x * w, y * h)); while (trail.size > 14) trail.removeFirst()
        if (Prefs.trail) { p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; for (i in 1 until trail.size) { val f = i / 14f; p.color = withAlpha(Prefs.color, 0.34f * f * Prefs.opacity); p.strokeWidth = rad * (0.25f + 0.85f * f); c.drawLine(trail[i - 1][0], trail[i - 1][1], trail[i][0], trail[i][1], p) } }
        painter.draw(c, x * w, y * h, rad, Prefs.style, Prefs.color, Prefs.opacity, press)
        if (animated && isShown) postInvalidateOnAnimation()
    }
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        manual = true; x = (e.x / width).coerceIn(0f, 1f); y = (e.y / height).coerceIn(0f, 1f); press = if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) 0f else 1f
        if (e.actionMasked == MotionEvent.ACTION_DOWN) parent.requestDisallowInterceptTouchEvent(true)
        invalidate(); return true
    }
}

class CursorPage(private val a: MainActivity) {
    private val k = a.kit

    fun build(): View {
        val prev = CursorPreview(a, a.pal).apply { kind = a.currentKind(); contentDescription = "Vista previa del cursor" }
        val head = k.col().apply { addView(prev, k.lp(h = k.dp(if (a.widthDp >= 900) 240 else if (a.sideBySide) 150 else 136))) }; val left = k.col()
        val per = FrameLayout(a)
        fun sizes(kd: ScreenKind) {
            prev.kind = kd; per.removeAllViews()
            per.addView(k.col(
                k.slider("Tamaño", 0.4f, 2.5f, Prefs.size(kd), ::pct) { Prefs.setSize(kd, it); prev.invalidate() },
                k.slider("Velocidad", 0.3f, 2.5f, Prefs.speed(kd), ::pct) { Prefs.setSpeed(kd, it) }))
        }
        sizes(a.currentKind())
        left.addView(k.group("Forma", R.drawable.ic_cursor, Prefs.style.title, true, k.padded(CursorGrid(a, a.pal) { Prefs.style = it; prev.invalidate() })), k.lp())
        left.addView(k.group("Tamaño y velocidad", R.drawable.ic_resize, "Cada pantalla guarda lo suyo", true, k.padded(k.choices(ScreenKind.values().toList(), a.currentKind(), { it.title }) { sizes(it) }), per), k.lp(top = 12))
        val right = k.col()
        right.addView(k.group("Color y efectos", R.drawable.ic_palette, "Color, estela y opacidad", true,
            k.padded(k.col(k.text("Color", 16.5, face = Fonts.medium)).apply { addView(k.note("La app y la luz del control también lo toman."), k.lp(top = 3)); addView(k.swatches(PadExtras.COLORS + 0xFF1B2B33.toInt(), Prefs.color) { a.setColor(it) }, k.lp(top = 12)) }),
            k.slider("Opacidad", 0.35f, 1f, Prefs.opacity, ::pct) { Prefs.opacity = it; prev.invalidate() },
            k.toggle("Estela al moverse", null, Prefs.trail) { Prefs.trail = it },
            k.toggle("Onda al hacer clic", null, Prefs.ripple) { Prefs.ripple = it },
            k.slider("Ocultar sin usarlo", 0f, 30f, Prefs.hideSeconds.toFloat(), { if (it < 1f) "Nunca" else "${it.toInt()} s" }) { Prefs.hideSeconds = it.toInt() },
        ), k.lp())
        right.addView(k.group("Avanzado", R.drawable.ic_rocket, if (com.lalocf.padcursor.motor.Motor.ready) "Modo avanzado activo" else "Cursor del sistema y más", false, a.pointerPanel { a.show(Tab.CURSOR) }), k.lp(top = 12))
        right.addView(k.group("Rendimiento", R.drawable.ic_speed, Prefs.perf.title, false, k.pick("El equipo trabaja", Perf.values().toList(), Prefs.perf, { it.title }, "Automático baja el ritmo si Android avisa que se está calentando. Fresco usa la mitad de los cuadros y quita la estela.") { Prefs.perf = it }), k.lp(top = 12))
        return a.pinnedPage(head, left, right)
    }
}

/** Todas las formas del cursor, dibujadas como son. */
@SuppressLint("ViewConstructor")
class CursorGrid(ctx: Context, private val pal: Pal, private val onPick: (CursorStyle) -> Unit) : android.view.ViewGroup(ctx) {
    private val d = resources.displayMetrics.density; private val cells = ArrayList<Cell>()
    private inner class Cell(val s: CursorStyle) : View(context) {
        private val painter = CursorPainter(); private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.medium; textAlign = Paint.Align.CENTER }; private val kit = Kit(context, pal)
        init { isClickable = true; isFocusable = true; contentDescription = "Cursor ${s.title}"; paint(); setOnClickListener { onPick(s); cells.forEach { it.paint() } } }
        fun paint() { val on = Prefs.style == s; isSelected = on; background = kit.pressable(kit.shape(if (on) withAlpha(pal.accent, 0.2f) else pal.raised, 18, if (on) pal.accent else 0, 2), 18); invalidate() }
        override fun onDraw(c: Canvas) { val r = 15f * d; val o = if (s.tip) r * 0.95f else 0f; painter.draw(c, width / 2f - o, 33 * d - o, r, s, Prefs.color, 1f, 0f); p.textSize = 12.5f * d; p.color = if (Prefs.style == s) pal.accentText else pal.soft; c.drawText(s.title, width / 2f, height - 10 * d, p) }
    }
    init { CursorStyle.values().forEach { val v = Cell(it); cells.add(v); addView(v) } }
    private fun n(w: Int) = (w / (74 * d)).toInt().coerceIn(3, 10); private val gap get() = (8 * d).toInt(); private val high get() = (84 * d).toInt()
    override fun onMeasure(w: Int, h: Int) { val s = MeasureSpec.getSize(w); val n = n(s); val cw = (s - gap * (n - 1)) / n; cells.forEach { it.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(high, MeasureSpec.EXACTLY)) }; val rows = (cells.size + n - 1) / n; setMeasuredDimension(s, rows * (high + gap) - gap) }
    override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) { val n = n(r - l); val cw = (r - l - gap * (n - 1)) / n; cells.forEachIndexed { i, v -> val x = i % n * (cw + gap); val y = i / n * (high + gap); v.layout(x, y, x + cw, y + high) } }
}

/** Hoja para elegir qué hace un botón, una dirección o un espacio de la rueda. */
fun MainActivity.pickBind(title: String, cur: Bind, hold: Boolean = false, onPick: (Bind) -> Unit) {
    val k = kit; val body = k.col().apply { setPadding(0, 0, 0, k.dp(12)) }
    fun done(b: Bind) { closeSheet(); onPick(b) }
    fun cell(b: Bind, on: Boolean, f: () -> Unit) = (if (on) pal.onAccent else pal.ink).let { fg ->
        k.row(k.iconOf(b, 23, fg), k.col(k.text(b.title(this), 15.5, fg, Fonts.medium)).apply { if (b.action.advanced && !com.lalocf.padcursor.motor.Motor.ready) addView(k.text("Con el modo avanzado", 13f, withAlpha(fg, 0.75f)), k.lp(top = 2)); layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(12) } }).apply {
            background = k.pressable(k.shape(if (on) pal.accent else pal.panel, 18), 18); setPadding(k.dp(15), k.dp(13), k.dp(12), k.dp(13)); isClickable = true; isFocusable = true; setOnClickListener { f() }
        }
    }
    ActionGroup.values().forEachIndexed { i, g ->
        body.addView(k.text(g.title, 15.5, pal.soft, Fonts.bold), k.lp(top = if (i == 0) 0 else 18))
        body.addView(Grid(this, k.dp(210), k.dp(8), 2).apply {
            PadAction.values().filter { it.group == g && !(hold && it == PadAction.CLICK) }.forEach { act ->
                if (act == PadAction.TYPE) addView(cell(if (cur.text != null) cur else Bind.of(act), cur.text != null) { pickText(title, cur.text.orEmpty(), onPick) })
                else if (act == PadAction.MACRO) addView(cell(if (cur.macro > 0) cur else Bind.of(act), cur.macro > 0) { pickMacro(title, onPick) })
                else if (act == PadAction.KEYS) addView(cell(if (cur.keys != null) cur else Bind.of(act), cur.keys != null) { pickKeys(title, cur.keys, onPick) })
                else if (act == PadAction.OPEN_OTHER) addView(cell(if (cur.app != null) cur else Bind.of(act), cur.app != null) { pickApp(title) { onPick(Bind.app(it)) } })
                else { val b = Bind.of(act); addView(cell(b, b == cur) { done(b) }) }
            }
        }, k.lp(top = 8))
    }
    openSheet(title, body)
}
fun MainActivity.pickApp(title: String, onPick: (String) -> Unit) {
    val k = kit; val grid = Grid(this, k.dp(88), k.dp(8), 5); openSheet(title, k.col(grid).apply { minimumHeight = k.dp(260); setPadding(0, 0, 0, k.dp(12)) })
    thread {
        val l = Apps.all(this).filter { it.packageName != packageName }.map { Triple(it.packageName, Apps.name(this, it.packageName), Apps.icon(this, it.packageName)) }
        runOnUiThread { l.forEach { (p, n, i) -> grid.addView(k.col(ImageView(this).apply { setImageDrawable(i) }).apply {
            (getChildAt(0).layoutParams as LinearLayout.LayoutParams).height = k.dp(46); addView(k.ellipsized(k.text(n, 13.5, face = Fonts.medium), 2).apply { gravity = Gravity.CENTER }, k.lp(top = 8))
            setPadding(k.dp(6), k.dp(12), k.dp(6), k.dp(10)); background = k.pressable(k.shape(pal.panel, 18), 18); isClickable = true; isFocusable = true; setOnClickListener { closeSheet(); onPick(p) }
        }) } }
    }
}

class WheelPage(private val a: MainActivity) {
    private val k = a.kit; private val pal = a.pal
    @SuppressLint("ClickableViewAccessibility")
    fun build(): View {
        val v = WheelView(a).apply { demo = true; contentDescription = "Tu rueda. Toca una opción para cambiarla" }
        val high = k.dp(if (a.widthDp >= 900) 360 else if (a.sideBySide) 190 else 236)
        lateinit var paper: Paper
        fun fit() { val w = paper.width.toFloat(); val h = paper.height.toFloat(); if (w > 0) v.radius = (if (v.linear) minOf(w * 0.285f, h * 0.6f) else minOf(h, w) * 0.44f) * (0.72f + 0.28f * Prefs.wheelSize.coerceAtMost(1f)) }
        paper = object : Paper(a, pal) { override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); post { fit() } } }.apply { addView(v, FrameLayout.LayoutParams(-1, -1)) }
        var page = 0
        v.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN) v.mark(v.at(e.x, e.y))
            if (e.actionMasked == MotionEvent.ACTION_UP) { val i = v.at(e.x, e.y); if (i >= 0) { val pg = page; a.pickBind("Rueda ${pg + 1}, espacio ${i + 1}", Prefs.wheel(pg, i)) { Prefs.setWheel(pg, i, it); v.load() }; a.onSheetClosed = { v.mark(-1) } } else v.mark(-1) }
            true
        }
        val head = k.col().apply { addView(paper, k.lp(h = high)); addView(k.choices((0 until Prefs.WHEEL_PAGES).toList(), 0, { "Rueda ${it + 1}" }) { page = it; v.toPage(it) }, k.lp(top = 10)) }
        val left = k.col(k.note("Toca una opción de la rueda para cambiarla por otra acción o por una app."))
        left.addView(k.button("Volver al contenido original", R.drawable.ic_undo) { Prefs.resetWheel(); v.load() }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(14) })
        val right = k.col(k.panel(
            k.pick("Estilo", WheelStyle.values().toList(), Prefs.wheelStyle, { it.title }) { Prefs.wheelStyle = it; v.load(); fit() },
            k.pick("Dónde aparece", WheelPlace.values().toList(), Prefs.wheelPlace, { it.title }) { Prefs.wheelPlace = it },
            k.slider("Tamaño", 0.6f, 1.6f, Prefs.wheelSize, ::pct) { Prefs.wheelSize = it; fit() },
            k.slider("Opacidad", 0.25f, 1f, Prefs.wheelOpacity, ::pct) { Prefs.wheelOpacity = it; v.invalidate() },
        ))
        return a.pinnedPage(head, right.apply { addView(left, k.lp(top = 14)) })
    }
}

class KeyboardPage(private val a: MainActivity) {
    private val k = a.kit; private val pal = a.pal
    fun build(): View {
        val kbv = KeyboardView(a).apply { suggestions = listOf("juego", "juegos", "jugar"); preview = "Vamos a ju" to ""; reset(false) }
        kbv.listener = object : KeyboardView.Listener {
            override fun onKey(key: Key, text: String) { when (key.fn) {
                KeyFn.TEXT -> { kbv.preview = kbv.preview.first + text to ""; kbv.shift = kbv.caps }
                KeyFn.SPACE -> kbv.preview = kbv.preview.first + " " to ""
                KeyFn.DELETE -> kbv.preview = kbv.preview.first.dropLast(1) to ""
                KeyFn.SHIFT -> kbv.shift = !kbv.shift
                KeyFn.PAGE -> kbv.cyclePage()
                KeyFn.EMOJI -> kbv.toggle(KeyboardView.Page.EMOJI)
                KeyFn.EDIT -> kbv.toggle(KeyboardView.Page.EDIT)
                else -> {} }; kbv.invalidate() }
            override fun onSuggestion(index: Int) { kbv.preview = kbv.preview.first.substringBeforeLast(' ', "") + " " + kbv.suggestions[index] + " " to "" }
        }
        fun re() { kbv.glass = Prefs.kbOpacity; kbv.restyle() }
        val paper = Paper(a, pal).apply { val m = k.dp(12); setPadding(m, m, m, m); addView(KeyboardHolder(a, kbv), FrameLayout.LayoutParams(-1, -2)) }
        val left = k.col()
        left.addView(k.group("Cómo se escribe", R.drawable.ic_keyboard, Prefs.kbMode.title, true,
            k.pick("Forma de escribir", com.lalocf.padcursor.core.KbMode.values().toList(), Prefs.kbMode, { it.title }, if (Prefs.kbMode == com.lalocf.padcursor.core.KbMode.FLOWER) "Elige un pétalo con el joystick izquierdo y la letra con ${listOf(PadButton.X, PadButton.Y, PadButton.B, PadButton.A).joinToString { shortName(it) }}. Mantén el botón para el acento." else "Flor junta las letras en pétalos. Con práctica es más rápido que ir tecla por tecla.") { Prefs.kbMode = it; a.show(Tab.KEYBOARD) },
            k.toggle("Dictar con la voz", "Con el botón del micrófono, o dejando ${Pad.kind.name(PadButton.Y)}. Solo escucha cuando se lo pides, y Android pregunta la primera vez.", Prefs.kbMic) { Prefs.kbMic = it; re() },
            k.pick("Ondas al escribir", com.lalocf.padcursor.core.Waves.values().toList(), Prefs.waves, { it.title }) { Prefs.waves = it; re() },
        ), k.lp())
        left.addView(k.section("Estilos listos"), k.lp(top = 22)); left.addView(a.kbStyles { a.show(Tab.KEYBOARD) }, k.lp(top = 12))
        left.addView(k.group("Aspecto a tu gusto", R.drawable.ic_palette, "Tema ${Prefs.kbTheme.title.lowercase()}, teclas y letras", false,
            k.pick("Tema", KbTheme.values().toList(), Prefs.kbTheme, { it.title }) { Prefs.kbTheme = it; re() },
            k.slider("Opacidad", 0.15f, 1f, Prefs.kbOpacity, ::pct) { Prefs.kbOpacity = it; re() },
            k.pick("Teclas", KbKeys.values().toList(), Prefs.kbKeys, { it.title }) { Prefs.kbKeys = it; re() },
            k.pick("Esquinas", KbShape.values().toList(), Prefs.kbShape, { it.title }) { Prefs.kbShape = it; re() },
            k.slider("Tamaño de las letras", 0.8f, 1.4f, Prefs.kbFont, ::pct) { Prefs.kbFont = it; re() },
            k.pick("Teclas de función", KbLayout.values().toList(), Prefs.kbLayout, { it.title }) { Prefs.kbLayout = it; re() },
            k.pick("Orden de las letras", KbLetters.values().toList(), Prefs.kbLetters, { it.title }) { Prefs.kbLetters = it; re() },
            k.toggle("Fila de números", "Sin ella el teclado tapa menos.", Prefs.kbNumbers) { Prefs.kbNumbers = it; re() },
            k.toggle("Mostrar lo que escribes arriba", null, Prefs.kbPreview) { Prefs.kbPreview = it; re() },
            k.toggle("Pistas de los botones", null, Prefs.kbHints) { Prefs.kbHints = it; re() },
        ), k.lp(top = 14))

        val per = FrameLayout(a)
        fun size(kd: ScreenKind) { per.removeAllViews(); per.addView(k.slider("Tamaño", 0.5f, 1.7f, Prefs.kbSize(kd), ::pct) { Prefs.setKbSize(kd, it) }) }
        size(a.currentKind())
        val right = k.col()
        right.addView(k.group("Lugar y tamaño", R.drawable.ic_move, Prefs.kbPlace.title, false,
            k.pick("Dónde se pone", KbPlace.values().toList(), Prefs.kbPlace, { it.title }, "Automático busca el hueco donde se vea lo que escribes.") { Prefs.kbPlace = it },
            k.col().apply { addView(k.padded(k.choices(ScreenKind.values().toList(), a.currentKind(), { it.title }) { size(it) }, b = 0), k.lp()); addView(per, k.lp()) },
            k.row(k.icon(R.drawable.ic_move, pal.accentText, 24), k.note("Con el teclado abierto, mantén ${Pad.kind.name(PadButton.R3)} para moverlo, cambiar su tamaño y su transparencia con el control. También puedes arrastrarlo del asa.").apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(14) } }).apply { setPadding(k.dp(18), k.dp(15), k.dp(18), k.dp(15)) },
        ), k.lp())
        right.addView(k.group("Al escribir", R.drawable.ic_text, "Sugerencias y cuándo se abre", true,
            k.toggle("Abrir al tocar un campo de texto", "Solo cuando el clic viene del control.", Prefs.autoKeyboard) { Prefs.autoKeyboard = it },
            k.toggle("Esconder el teclado normal", "Mientras usas el control. Al pausar o desconectarlo, vuelve.", Prefs.hideSystemKeyboard) { Prefs.hideSystemKeyboard = it },
            k.toggle("Mover la rayita con ${Pad.kind.label(PadButton.LT)}", "Mantenlo y usa la cruceta: letra, renglón, palabra o seleccionar. Un toque rápido sigue cambiando a símbolos.", Prefs.kbCaret) { Prefs.kbCaret = it },
            k.toggle("Sugerencias de palabras", null, Prefs.suggestions) { Prefs.suggestions = it; re() },
            k.toggle("Siguiente palabra", "Al terminar una, propone la que sigue según cómo escribes tú.", Prefs.nextWord) { Prefs.nextWord = it },
            k.toggle("Aprender mis palabras", "Se guardan solo en este dispositivo. Nunca en contraseñas.", Prefs.learnWords) { Prefs.learnWords = it },
            k.link("Olvidar lo aprendido", "Borra las palabras y frases que fue guardando.", R.drawable.ic_trash) { Prefs.learned = emptySet(); com.lalocf.padcursor.service.Follow.forget(a); android.widget.Toast.makeText(a, "Listo, empieza de cero", android.widget.Toast.LENGTH_SHORT).show() },
        ), k.lp(top = 12))
        val now = Prefs.phrases.toMutableList(); while (now.size < 4) now.add("")
        right.addView(k.group("Frases rápidas", R.drawable.ic_paste, "Salen en la página Editar del teclado", false, *(0..3).map { i -> a.field("Frase ${i + 1}", now[i]) { now[i] = it.take(80); Prefs.phrases = now } }.toTypedArray()), k.lp(top = 12))
        val tips = Grid(a, k.dp(210), k.dp(4), 2)
        listOf(PadButton.A to "Escribir. Mantén en una vocal para el acento", PadButton.X to "Borrar", PadButton.Y to "Espacio", PadButton.B to "Cerrar", PadButton.L3 to "Mayúsculas", PadButton.LT to if (Prefs.kbCaret) "Símbolos. Mantén para mover la rayita" else "Símbolos",
            PadButton.LB to "Mover en el texto, con ${Pad.kind.label(PadButton.RB)}", PadButton.SELECT to "Copiar, pegar y más", PadButton.START to "Intro, buscar o enviar", PadButton.RT to "Clic con el cursor", PadButton.R3 to "Arriba o abajo. Mantén para acomodarlo").forEach { (b, t) ->
            tips.addView(k.row(FrameLayout(a).apply { layoutParams = LinearLayout.LayoutParams(k.dp(54), k.dp(32)); addView(k.glyph(b, 30), FrameLayout.LayoutParams(k.dp(if (b.face) 30 else 50), k.dp(30), Gravity.CENTER)) }, k.text(t, 15).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(10) } }).apply { setPadding(k.dp(4), k.dp(8), k.dp(8), k.dp(8)) })
        }
        right.addView(k.group("Botones al escribir", R.drawable.ic_buttons, "Qué hace cada uno con el teclado abierto", false, k.padded(tips, h = 12, t = 4, b = 8)), k.lp(top = 12))
        return a.pinnedPage(paper, left, right)
    }
}
/** Campo de texto dentro de un panel. */
fun MainActivity.field(hintText: String, value: String, onChange: (String) -> Unit) = EditText(this).apply {
    hint = hintText; setText(value); setHintTextColor(pal.soft); setTextColor(pal.ink); typeface = Fonts.medium; textSize = 16.5f; background = null; isSingleLine = true
    imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE; setPadding(kit.dp(18), kit.dp(15), kit.dp(18), kit.dp(15))
    addTextChangedListener(object : TextWatcher { override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {} override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {} override fun afterTextChanged(s: Editable?) { onChange(s.toString()) } })
}

/** Cómo actúa PadCursor en cada app: cursor, o modo juego con el control libre. */
class AppsPage(private val a: MainActivity) {
    private val k = a.kit; private val pal = a.pal
    private class AppRow(val pkg: String, val name: String, val icon: Drawable, val game: Boolean)
    private var all: List<AppRow> = emptyList(); private var shown: List<AppRow> = emptyList(); private var query = ""
    private enum class Mode(val title: String) { AUTO("Automático"), CURSOR("Cursor"), GAME("Juego") }

    private fun mode(r: AppRow) = when { r.pkg in Prefs.pausedApps -> Mode.GAME; r.pkg in Prefs.allowedGames -> Mode.CURSOR; else -> Mode.AUTO }
    private fun plays(r: AppRow) = when (mode(r)) { Mode.GAME -> true; Mode.CURSOR -> false; Mode.AUTO -> r.game && Prefs.pauseInGames }
    private fun set(r: AppRow, m: Mode) { Prefs.pausedApps = if (m == Mode.GAME) Prefs.pausedApps + r.pkg else Prefs.pausedApps - r.pkg; Prefs.allowedGames = if (m == Mode.CURSOR) Prefs.allowedGames + r.pkg else Prefs.allowedGames - r.pkg }
    private fun detail(r: AppRow): String {
        val l = arrayListOf(if (plays(r)) "Modo juego" else "Cursor"); if (Prefs.appSpeed(r.pkg) != 1f) l.add("velocidad ${pct(Prefs.appSpeed(r.pkg))}"); Prefs.appDpad(r.pkg)?.let { l.add("cruceta: ${it.title.lowercase()}") }
        if (r.pkg in Prefs.pinned) l.add("fijada"); return l.joinToString()
    }

    private fun open(r: AppRow, done: () -> Unit) {
        val body = k.col(k.panel(
            k.pick("En esta app", Mode.values().toList(), mode(r), { it.title }, if (r.game) "Android la marca como juego." else "En modo juego el control le llega directo a la app.") { set(r, it); done() },
            k.slider("Velocidad del cursor aquí", 0.3f, 2.5f, Prefs.appSpeed(r.pkg), ::pct) { Prefs.setAppSpeed(r.pkg, Math.round(it * 20) / 20f); done() },
            k.link("Botones en esta app", Prefs.appKeys(r.pkg).size.let { if (it == 0) "Iguales que siempre." else if (it == 1) "1 cambiado." else "$it cambiados." }, R.drawable.ic_app_keys) { a.appKeys(r.pkg) },
            k.pick("Cruceta aquí", listOf<DpadMode?>(null) + DpadMode.values(), Prefs.appDpad(r.pkg), { it?.title ?: "Igual que siempre" }) { Prefs.setAppDpad(r.pkg, it); done() },
            k.pick("Modo película aquí", listOf<Boolean?>(null, true, false), Prefs.appFilm(r.pkg), { when (it) { null -> "Automático"; true -> "Sí"; else -> "Nunca" } }, "Con un video a toda la pantalla, los botones pausan, adelantan y cambian el volumen.") { Prefs.setAppFilm(r.pkg, it); done() },
            k.link("Avisos en el control", if (Prefs.alertLine(r.pkg) == null) "Que vibre o destelle cuando te llegue algo." else "Encendidos.", R.drawable.ic_ring) { a.alertSheet(r.pkg) },
            k.pick("Giro del control aquí", listOf<GameGyro?>(null) + GameGyro.values(), Prefs.appGyro(r.pkg), { it?.title ?: "Igual que siempre" }, "Solo en modo juego, con un control que tenga giroscopio y el modo avanzado.") { Prefs.setAppGyro(r.pkg, it); done() },
            k.toggle("Siempre en el cambiador de apps", null, r.pkg in Prefs.pinned) { Prefs.pinned = if (it) Prefs.pinned + r.pkg else Prefs.pinned - r.pkg; done() },
            if (r.pkg in Prefs.touchApps()) k.link("Botones sobre la pantalla", "Cambiarlos o quitarlos.", R.drawable.ic_touch) { a.touchApp(r.pkg) } else k.link("Poner botones sobre la pantalla", "Si solo se puede tocar, para manejarla con el control.", R.drawable.ic_touch) { a.editTouch(r.pkg) },
        )).apply { setPadding(0, 0, 0, k.dp(12)) }
        a.openSheet(r.name, body)
    }

    fun build(): View {
        val head = k.col(k.title("Apps y juegos")); val kind = Pad.kind
        head.addView(k.text("En los juegos el control queda libre para jugar y PadCursor solo espera a que lo llames.", 16, pal.soft), k.lp(top = 8))
        val adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(i: Int) = shown[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, old: View?, parent: ViewGroup?): View {
                val r = shown[i]
                return k.row(ImageView(a).apply { setImageDrawable(r.icon); layoutParams = LinearLayout.LayoutParams(k.dp(44), k.dp(44)) },
                    k.col(k.ellipsized(k.text(r.name, 16.5, face = Fonts.medium))).apply { addView(k.ellipsized(k.text(detail(r), 14.5, if (plays(r)) pal.accentText else pal.soft)), k.lp(top = 3)); layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(14) } },
                    k.icon(R.drawable.ic_right, pal.soft, 24)).apply {
                    setPadding(k.dp(10), k.dp(11), k.dp(6), k.dp(11)); background = k.pressable(null, 18); isFocusable = true; isClickable = true
                    setOnClickListener { open(r) { notifyDataSetChanged() } }
                }
            }
        }
        fun filter() { shown = all.filter { query.isEmpty() || it.name.contains(query, true) }.sortedWith(compareByDescending<AppRow> { plays(it) }.thenBy { it.name.lowercase() }); adapter.notifyDataSetChanged() }
        fun combo(x: List<String>, t: String) = k.row(KeysView(a, pal, x), k.text(t, 16, face = Fonts.medium).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(14) } }).apply { setPadding(k.dp(18), k.dp(12), k.dp(18), k.dp(12)) }
        head.addView(k.panel(
            k.toggle("Modo juego automático", "Detecta los juegos instalados. Abajo puedes cambiar cada uno.", Prefs.pauseInGames) { Prefs.pauseInGames = it; filter() },
            k.toggle("Teclado cuando el juego pida texto", "Se abre solo, escribes con el control y al cerrarlo sigues jugando.", Prefs.gameKeyboard) { Prefs.gameKeyboard = it },
            k.slider("Opacidad del teclado al jugar", 0.15f, 1f, Prefs.kbGameOpacity, ::pct) { Prefs.kbGameOpacity = it },
            k.toggle("Atajos sin salir del juego", null, Prefs.gameShortcuts) { Prefs.gameShortcuts = it },
            *Prefs.combos.filter { it.game && it.canGame }.map { combo(it.keys, it.bind.title(a) + if (it.time > 0) ", manteniendo ${it.timeText}" else "") }.toTypedArray(), combo(listOf("SELECT", "START"), "Pausar o seguir, en cualquier app"),
            k.link("Cambiar los atajos", null, R.drawable.ic_combo) { a.padSection = PadSection.COMBOS; a.show(Tab.PAD) },
        ), k.lp(top = 18))
        head.addView(k.panel(a.field("Buscar app", "") { query = it.trim(); filter() }), k.lp(top = 18))
        head.setPadding(0, 0, 0, k.dp(8))
        thread {
            val pm = a.packageManager
            val list = Apps.all(a).filter { it.packageName != a.packageName }.map { AppRow(it.packageName, Apps.name(a, it.packageName), it.loadIcon(pm), it.category == ApplicationInfo.CATEGORY_GAME) }
            a.runOnUiThread { all = list; filter() }
        }
        val side = k.dp(if (a.widthDp >= 900) 36 else if (a.wide) 24 else 18)
        return ListView(a).apply {
            divider = null; selector = android.graphics.drawable.ColorDrawable(0); isVerticalScrollBarEnabled = false; clipToPadding = false; itemsCanFocus = true; descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            setPadding(side, a.topInset + k.dp(if (a.wide) 26 else 16), side + (if (a.widthDp > 1660) k.dp(a.widthDp - 1630) else 0), k.dp(32))
            addHeaderView(head, null, false); this.adapter = adapter
        }
    }
}
