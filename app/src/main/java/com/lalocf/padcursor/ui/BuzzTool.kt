package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Buzz
import com.lalocf.padcursor.core.MotorCal
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.service.PadService
import com.lalocf.padcursor.service.Rumble

private val LANES = listOf("Pesado", "Ligero", "Gatillos")
private fun tint(pal: Pal, i: Int) = when (i) { 0 -> pal.accentText; 1 -> if (pal.dark) 0xFF6FD3FF.toInt() else 0xFF0B78B8.toInt(); else -> if (pal.dark) 0xFFB79BFF.toInt() else 0xFF6B45D0.toInt() }

/** La forma de una vibración, como una onda reflejada; al probarla, una línea la recorre. */
@SuppressLint("ViewConstructor")
class BuzzArt(ctx: Context, private val pal: Pal, var buzz: Buzz?) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val path = Path(); private var t0 = 0L; private val d = resources.displayMetrics.density
    fun run() { t0 = SystemClock.uptimeMillis(); invalidate() }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val mid = height / 2f; val b = buzz; p.style = Paint.Style.FILL; val m = 4 * d
        if (b == null) { p.color = withAlpha(pal.soft, 0.5f); for (i in 0..8) { val h = (0.15f + 0.3f * ((i * 37) % 10) / 10f) * mid; val x = m + (w - m * 2) * (i + 0.5f) / 9; c.drawRoundRect(x - 2 * d, mid - h, x + 2 * d, mid + h, 2 * d, 2 * d, p) }; return }
        for (i in 2 downTo 0) { val f = b.lane(i); if (f.all { it < 0.02f }) continue; path.rewind(); path.moveTo(m, mid); for (k in f.indices) path.lineTo(m + (w - m * 2) * k / (f.size - 1), mid - f[k] * (mid - 2 * d)); for (k in f.indices.reversed()) path.lineTo(m + (w - m * 2) * k / (f.size - 1), mid + f[k] * (mid - 2 * d)); path.close(); p.color = withAlpha(tint(pal, i), if (i == 0) 0.9f else 0.62f); c.drawPath(path, p) }
        if (t0 > 0) { val t = (SystemClock.uptimeMillis() - t0) / b.ms.toFloat(); if (t < 1f) { p.color = pal.ink; val x = m + (w - m * 2) * t; c.drawRect(x - d, 0f, x + d, height.toFloat(), p); postInvalidateOnAnimation() } else t0 = 0L }
    }
}

/** Prueba una vibración en el control que esté en la mano. */
fun MainActivity.feelIt(b: Buzz, power: Float = 1f) { val t = PadService.instance?.extras?.thrill; if (t != null) t.play(b, power) else Rumble.wave(b, power) }

/** Fila para escoger una vibración: tocarla la pone y la hace sentir. */
fun MainActivity.buzzRow(current: String, none: String?, onPick: (String) -> Unit): View {
    val k = kit; val line = k.row(); val sc = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(line) }; val items = (if (none != null) listOf<Buzz?>(null) else emptyList()) + Buzz.all; val cards = ArrayList<Pair<String, View>>()
    fun paint(id: String) = cards.forEach { (i, v) -> v.background = k.pressable(k.shape(pal.raised, 18, if (i == id) pal.accent else 0, 2.5), 18); v.isSelected = i == id }
    for (b in items) { val art = BuzzArt(this, pal, b); val id = b?.id.orEmpty(); val name = b?.name ?: none!!
        val v = k.col().apply { setPadding(k.dp(10), k.dp(10), k.dp(10), k.dp(10)); isClickable = true; isFocusable = true; contentDescription = name; addView(art, k.lp(h = k.dp(38))); addView(k.ellipsized(k.text(name, 13.5, face = Fonts.medium)).apply { gravity = Gravity.CENTER }, k.lp(top = 7)); setOnClickListener { paint(id); onPick(id); if (b != null) { feelIt(b); art.run() } } }
        cards.add(id to v); line.addView(v, LinearLayout.LayoutParams(k.dp(104), -2).apply { if (line.childCount > 0) leftMargin = k.dp(8) }) }
    paint(current); sc.post { cards.firstOrNull { it.first == current }?.let { sc.scrollTo((it.second.left - k.dp(40)).coerceAtLeast(0), 0) } }; return sc
}

// ---------------------------------------------------------------- Lista
fun MainActivity.buzzTool(body: LinearLayout, again: () -> Unit) {
    val k = kit; fun add(v: View, top: Int = 14) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
    fun head(s: String) = add(k.text(s, 17, face = Fonts.bold), 22)
    add(k.note("Dibuja cómo quieres que vibre tu control, o grábalo apretando los gatillos. Después úsalo en los disparos, los golpes, los avisos y los sonidos que le enseñes."))
    fun grid(l: List<Buzz>) = Grid(this, k.dp(140), k.dp(8), 4).apply { l.forEach { b -> val art = BuzzArt(this@buzzTool, pal, b)
        addView(k.col().apply { background = k.pressable(k.shape(pal.panel, 20), 20); setPadding(k.dp(14), k.dp(13), k.dp(8), k.dp(8)); isClickable = true; isFocusable = true; contentDescription = b.name; setOnClickListener { feelIt(b); art.run() }
            addView(art, k.lp(h = k.dp(46))); addView(k.row(k.ellipsized(k.text(b.name, 15, face = Fonts.medium)).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }, FrameLayout(this@buzzTool).apply { contentDescription = if (b.mine) "Editar ${b.name}" else "Usar ${b.name} para hacer la tuya"; background = k.pressable(null, 20); isClickable = true; isFocusable = true; setOnClickListener { buzzEdit(if (b.mine) b else b.copy(Buzz.newId(), b.name + " mía"), again) }; addView(k.icon(R.drawable.ic_edit, pal.soft, 20), FrameLayout.LayoutParams(k.dp(20), k.dp(20), Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(k.dp(40), k.dp(40)) }), k.lp(top = 4)) }) } }
    add(FrameLayout(this).apply { addView(k.button("Crear una", R.drawable.ic_add, Kit.Btn.MAIN) { val z = FloatArray(Buzz.POINTS); buzzEdit(Buzz(Buzz.newId(), "Mi vibración", 400, z, z.clone(), z.clone()), again) }, FrameLayout.LayoutParams(-2, -2)) })
    if (Prefs.buzzes.isNotEmpty()) { head("Tuyas"); add(grid(Prefs.buzzes), 10) }
    head("Hechas"); add(grid(Buzz.ready), 10); if (!Pad.connected) add(k.panel(k.missing("Conecta tu control para sentirlas.")), 12)
    head("Calibrar"); add(k.panel(k.link("Calibrar los motores de este control", if (MotorCal.parse(Prefs.motorCal) == null) "Mide desde dónde los sientes, para que lo suave no se pierda." else "Ya lo mediste. Puedes repetirlo.", R.drawable.ic_tuned) { motorWizard(again) }), 10)
}

// ---------------------------------------------------------------- Dibujarla
@SuppressLint("ViewConstructor")
private class BuzzPaper(ctx: Context, private val pal: Pal, val b: Buzz, val changed: () -> Unit) : View(ctx) {
    var lane = 0; set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val path = Path(); private val d = resources.displayMetrics.density; private var t0 = 0L; private var li = -1; private var lv = 0f; var live = -1f; set(v) { field = v; invalidate() }
    fun run() { t0 = SystemClock.uptimeMillis(); invalidate() }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val m = 12 * d; fun x(k: Int) = m + (w - m * 2) * k / (Buzz.POINTS - 1)
        fun y(v: Float) = h - m - v * (h - m * 2)
        p.style = Paint.Style.FILL; p.color = withAlpha(-1, 0.09f); for (i in 0..4) c.drawRect(m, y(i / 4f) - d / 2, w - m, y(i / 4f) + d / 2, p)
        for (i in listOf(0, 1, 2).sortedBy { it == lane }) { val f = b.lane(i); val t = tint(pal, i); if (i != lane && f.all { it < 0.02f }) continue
            path.rewind(); path.moveTo(x(0), y(0f)); for (k in f.indices) path.lineTo(x(k), y(f[k])); path.lineTo(x(f.size - 1), y(0f)); path.close(); p.style = Paint.Style.FILL; p.color = withAlpha(t, if (i == lane) 0.42f else 0.12f); c.drawPath(path, p)
            path.rewind(); for (k in f.indices) if (k == 0) path.moveTo(x(k), y(f[k])) else path.lineTo(x(k), y(f[k])); p.style = Paint.Style.STROKE; p.strokeJoin = Paint.Join.ROUND; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = (if (i == lane) 3.5f else 1.6f) * d; p.color = withAlpha(t, if (i == lane) 1f else 0.5f); c.drawPath(path, p) }
        val run = if (live >= 0) live else if (t0 > 0) (SystemClock.uptimeMillis() - t0) / b.ms.toFloat() else -1f; p.style = Paint.Style.FILL; if (run in 0f..1f) { p.color = -1; val q = m + (w - m * 2) * run; c.drawRect(q - d, 0f, q + d, h, p); if (live < 0) postInvalidateOnAnimation() } else if (run > 1f) t0 = 0L
        if (b.quiet && run < 0) { p.color = withAlpha(-1, 0.75f); p.textSize = 16 * d; p.typeface = Fonts.medium; p.textAlign = Paint.Align.CENTER; c.drawText("Dibuja aquí con el dedo", w / 2, h / 2, p) }
    }
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val m = 12 * d; val f = b.lane(lane); val i = (((e.x - m) / (width - m * 2)) * (Buzz.POINTS - 1)).let { Math.round(it) }.coerceIn(0, Buzz.POINTS - 1); val v = ((height - m - e.y) / (height - m * 2)).coerceIn(0f, 1f).let { if (it < 0.04f) 0f else it }
        when (e.actionMasked) { MotionEvent.ACTION_DOWN -> { parent.requestDisallowInterceptTouchEvent(true); li = i; lv = v; f[i] = v }
            MotionEvent.ACTION_MOVE -> { val a = minOf(li, i); val z = maxOf(li, i); for (k in a..z) { val t = if (i == li) 1f else (k - li).toFloat() / (i - li); f[k] = lv + (v - lv) * t }; li = i; lv = v }
            MotionEvent.ACTION_UP -> { changed(); performClick() } }
        invalidate(); return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
}

fun MainActivity.buzzEdit(src: Buzz, done: () -> Unit) {
    val k = kit; var b = src.copy(); var name = src.name; val dark = Pal(true, pal.accent, Prefs.backdrop); val old = Prefs.buzzes.any { it.id == src.id }; var undo: Buzz? = null
    val frame = FrameLayout(this).apply { background = k.shape(pal.deep, 24) }; lateinit var paper: BuzzPaper; lateinit var fill: () -> Unit; val body = k.col().apply { setPadding(0, 0, 0, k.dp(12)) }; var lane = 0; var rec = false
    fun hear() { if (!b.quiet) { feelIt(b); paper.run() } }
    fun sheet() { paper = BuzzPaper(this, dark, b) { hear() }.apply { this.lane = lane; contentDescription = "Dibujo de la vibración" }; paper.lane = lane; frame.removeAllViews(); frame.addView(paper, FrameLayout.LayoutParams(-1, k.dp(190))) }; sheet()
    fun change(f: (Buzz) -> Unit) { undo = b.copy(); f(b); paper.invalidate(); hear() }
    val say = k.note("")
    /** El gatillo izquierdo mueve el motor pesado y el derecho el ligero, y queda grabado lo que se hizo. */
    fun record() {
        if (rec) return; if (!Pad.connected) { say.text = "Conecta tu control primero."; return }; rec = true; val a = ArrayList<FloatArray>(); val wait = SystemClock.uptimeMillis(); var t0 = 0L; var quiet = 0L; say.text = "Aprieta los gatillos: ${Pad.kind.label(PadButton.LT)} es el motor pesado y ${Pad.kind.label(PadButton.RT)} el ligero. Empieza cuando los toques."
        undo = b.copy(); val h = frame; h.postOnAnimation(object : Runnable { var fed = 0L; override fun run() {
            val now = SystemClock.uptimeMillis(); val l = Pad.lt; val r = Pad.rt; if (!h.isAttachedToWindow) return
            if (t0 == 0L) { if (now - wait > 12_000) { rec = false; say.text = "No sentí los gatillos."; return }; if (l > 0.06f || r > 0.06f) t0 = now else { h.postOnAnimation(this); return } }
            a.add(floatArrayOf((now - t0).toFloat(), l, r)); if (l > 0.06f || r > 0.06f) quiet = now; if (now - fed > 70) { fed = now; Rumble.feel(l, r, 120) }
            if (now - quiet < 450 && now - t0 < Buzz.LONG) { paper.live = (now - t0) / Buzz.LONG.toFloat(); h.postOnAnimation(this); return }
            rec = false; paper.live = -1f; val ms = (quiet - t0 + 40).toInt().coerceIn(Buzz.SHORT, Buzz.LONG); b = b.copy(ms = ms)
            for (i in 0 until Buzz.POINTS) { val t = ms * i / (Buzz.POINTS - 1f); val x = a.lastOrNull { it[0] <= t } ?: a[0]; b.heavy[i] = x[1]; b.light[i] = x[2] }; Buzz.smooth(b.heavy); Buzz.smooth(b.light); sheet(); fill(); say.text = "Grabada. Así se siente."; paper.postDelayed({ hear() }, 300) } })
    }
    fill = {
        body.removeAllViews(); fun add(v: View, top: Int = 14) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
        add(k.choices(listOf(0, 1, 2), lane, { LANES[it] }) { lane = it; paper.lane = it })
        add(Flow(this, k.dp(8)).apply {
            addView(k.button("Sentirla", R.drawable.ic_play, Kit.Btn.MAIN) { hear() }); addView(k.button("Grabar con los gatillos", R.drawable.ic_record) { record() })
            addView(k.button("Suavizar", R.drawable.ic_curve) { change { Buzz.smooth(it.lane(lane)) } }); addView(k.button("Al revés", R.drawable.ic_swap) { change { it.lane(lane).reverse() } }); addView(k.button("Borrar", R.drawable.ic_trash) { change { it.lane(lane).fill(0f) } }); addView(k.button("Deshacer", R.drawable.ic_undo) { undo?.let { u -> undo = null; b = u; sheet(); fill(); hear() } })
        })
        add(say, 10)
        val s = k.slider("Cuánto dura", Buzz.SHORT.toFloat(), Buzz.LONG.toFloat(), b.ms.toFloat(), { if (it < 1000) "${(it / 10).toInt() * 10} ms" else "%.1f s".format(it / 1000) }) { b = Buzz(b.id, b.name, it.toInt(), b.heavy, b.light, b.trig) }
        add(k.panel(field("Nombre", name) { name = it }, s))
        if (lane == 2 || b.trig.any { it > 0.02f }) add(k.note("Los motores de los gatillos solo los traen los controles de Xbox, y hace falta el modo avanzado. En los demás esa parte no se siente."), 10)
        add(Flow(this, k.dp(8)).apply { addView(k.button("Guardar", R.drawable.ic_check, Kit.Btn.MAIN) { if (b.quiet) say.text = "Está vacía. Dibuja algo primero." else { Buzz.save(b.copy(name = name.replace('\n', ' ').trim().take(30).ifEmpty { "Mi vibración" })); PadService.instance?.extras?.feelings(); closeSheet(false); done() } }); if (old) addView(k.button("Borrarla", R.drawable.ic_trash) { Buzz.drop(src.id); closeSheet(false); done() }) })
    }
    fill(); openSheet(if (old) "Editar vibración" else "Nueva vibración", body, frame)
}

// ---------------------------------------------------------------- Medir los motores
/** Sube despacito cada motor hasta que el usuario avisa que lo sintió, y luego lo deja comparar. */
fun MainActivity.motorWizard(done: () -> Unit) {
    val k = kit; val t = PadService.instance?.extras?.thrill; val body = k.col().apply { setPadding(0, 0, 0, k.dp(12)) }
    if (t == null || !Pad.connected || !Pad.hasRumble) { body.addView(k.panel(k.missing(if (t == null) "Activa PadCursor primero." else if (!Pad.connected) "Conecta tu control primero." else "Android no puede hacer vibrar este control."))); openSheet("Calibrar motores", body); return }
    val cal = MotorCal.now.let { MotorCal(it.low.clone(), it.top.clone()) }; val motors = if (t.canTriggers) listOf(0, 1, 2, 3) else listOf(0, 1); val names = listOf("Motor pesado", "Motor ligero", "Gatillo izquierdo", "Gatillo derecho"); var step = 0; var level = 0f; var alive = true
    lateinit var draw: () -> Unit
    val pulse = object : Runnable { override fun run() { if (!alive || step >= motors.size || !body.isAttachedToWindow) return; level += if (level < 0.2f) 0.015f else 0.03f; if (level > 0.7f) level = 0.02f; t.probe(motors[step], level, 260); body.postDelayed(this, 620) } }
    fun felt() { if (step >= motors.size) return; body.removeCallbacks(pulse)
        // Un poquito menos de donde avisó: entre sentirlo y presionar pasa un momento.
        cal.low[motors[step]] = (level - 0.025f).coerceIn(0.02f, 0.5f); step++; level = 0f; draw(); if (step < motors.size) body.postDelayed(pulse, 900) else { Prefs.motorCal = cal.line } }
    Pad.onRawKey = { e -> if (step < motors.size && e.action == android.view.KeyEvent.ACTION_DOWN && e.repeatCount == 0 && Pad.buttonOf(e) == PadButton.A) felt() else if (e.action == android.view.KeyEvent.ACTION_DOWN && Pad.buttonOf(e) == PadButton.B) closeSheet() }
    draw = {
        body.removeAllViews(); fun add(v: View, top: Int = 14) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
        if (step < motors.size) {
            add(k.row(k.icon(R.drawable.ic_vibrate, pal.accentText, 40), k.col(k.text(names[motors[step]], 21, face = Fonts.head)).apply { addView(k.note("${step + 1} de ${motors.size}"), k.lp(top = 2)); layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(16) } }))
            add(k.text("Agárralo como cuando juegas. Va a vibrar cada vez un poquito más. En cuanto lo sientas, presiona ${Pad.kind.name(PadButton.A)}.", 16.5))
            add(k.button("Ya lo sentí", R.drawable.ic_check, Kit.Btn.MAIN) { felt() }.let { FrameLayout(this).apply { addView(it, FrameLayout.LayoutParams(-2, -2)) } })
        } else {
            add(k.text("Listo. Ahora compara: los dos deben sentirse parecidos. Si uno te gana, bájale su tope.", 16.5)); val rows = ArrayList<View>()
            for (m in motors) rows.add(k.slider(names[m], 0.3f, 1f, cal.top[m], ::pct) { cal.top[m] = it; Prefs.motorCal = cal.line }); add(k.panel(*rows.toTypedArray()))
            fun go(v: Float) { motors.forEachIndexed { i, m -> body.postDelayed({ t.probe(m, cal.real(m, v), 380) }, i * 650L) } }
            add(Flow(this, k.dp(8)).apply { addView(k.button("Suave", R.drawable.ic_vibrate) { go(0.15f) }); addView(k.button("Medio", R.drawable.ic_vibrate) { go(0.5f) }); addView(k.button("Fuerte", R.drawable.ic_vibrate) { go(1f) }) })
            add(k.note("Cada botón hace vibrar un motor tras otro. Se guarda para este control."), 10)
            add(Flow(this, k.dp(8)).apply { addView(k.button("Listo", R.drawable.ic_check, Kit.Btn.MAIN) { closeSheet(false); done() }); addView(k.button("Medir otra vez") { step = 0; level = 0f; draw(); body.postDelayed(pulse, 900) }); addView(k.button("Como venía") { Prefs.motorCal = ""; closeSheet(false); done() }) })
        }
    }
    draw(); openSheet("Calibrar motores", body); onSheetClosed = { alive = false; Pad.onRawKey = null; t.quiet() }; body.postDelayed(pulse, 1100)
}
