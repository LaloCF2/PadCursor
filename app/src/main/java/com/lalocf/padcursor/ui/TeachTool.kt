package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Apps
import com.lalocf.padcursor.core.Buzz
import com.lalocf.padcursor.core.Heard
import com.lalocf.padcursor.core.Matcher
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Sounds
import com.lalocf.padcursor.core.Taught
import com.lalocf.padcursor.motor.Motor
import com.lalocf.padcursor.service.Clip
import com.lalocf.padcursor.service.PadService
import com.lalocf.padcursor.service.Teacher

private var playing: AudioTrack? = null
private fun hear(s: ShortArray) { runCatching { playing?.release() }; playing = null; if (s.size < 200) return
    runCatching { val t = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build()).setAudioFormat(AudioFormat.Builder().setSampleRate(16000).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(s.size * 2).build(); t.write(s, 0, s.size); t.play(); playing = t } }

fun MainActivity.teachTool(body: LinearLayout, again: () -> Unit) {
    val k = kit; fun add(v: View, top: Int = 14) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
    fun head(s: String) = add(k.text(s, 17, face = Fonts.bold), 22)
    add(k.note("Enséñale cómo suena algo de tu juego, como cuando te pegan o cuando se prende un creeper, y escoge qué se siente en el control cada vez que suene."))
    if (!Motor.ready) { add(k.panel(k.missing("Para oír lo que suena en el equipo hace falta el modo avanzado."), motorRow())); return }
    add(FrameLayout(this).apply { addView(k.button("Enseñar un sonido", R.drawable.ic_add, Kit.Btn.MAIN) { pickApp("¿De qué juego?") { teachStart(it) } }, FrameLayout.LayoutParams(-2, -2)) })
    Sounds.all.groupBy { it.pkg }.forEach { (p, l) -> head(Apps.name(this, p)); add(k.panel(*(l.map { t -> k.row(BuzzArt(this, pal, Buzz.of(t.buzz)).apply { layoutParams = LinearLayout.LayoutParams(k.dp(64), k.dp(34)) }, k.col(k.ellipsized(k.text(t.name, 16.5, face = Fonts.medium))).apply { addView(k.note((Buzz.of(t.buzz)?.name ?: "Sin vibración") + if (t.on) "" else ", apagado"), k.lp(top = 3)); layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(14) } }, k.icon(R.drawable.ic_right, pal.soft, 24)).apply { setPadding(k.dp(18), k.dp(13), k.dp(14), k.dp(13)); background = k.pressable(null, 14); isClickable = true; isFocusable = true; setOnClickListener { teachEdit(t, null) } } } + k.link("Enseñar otro de este juego", null, R.drawable.ic_add) { teachStart(p) }).toTypedArray()), 10) }
    add(k.note("Oye el sonido del equipo, nunca el micrófono. Mientras enseñas guarda en memoria los últimos 14 segundos y los tira al terminar; solo se queda el pedacito que escojas. Con música fuerte encima se le puede pasar alguno: bájala en el juego."), 16)
}

/** Explica cómo se hace y abre el juego. */
fun MainActivity.teachStart(pkg: String, into: Taught? = null) {
    val k = kit; val s = PadService.instance; val body = k.col().apply { setPadding(0, 0, 0, k.dp(12)) }; fun add(v: View, top: Int = 14) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
    if (s == null || !Pad.connected || !Motor.ready) { add(k.panel(k.missing(if (s == null) "Activa PadCursor primero." else if (!Motor.ready) "Hace falta el modo avanzado." else "Conecta tu control primero."))); openSheet("Enseñar un sonido", body); return }
    fun way(n: String, t: String) = k.row(k.text(n, 22, pal.accentText, Fonts.head).apply { layoutParams = LinearLayout.LayoutParams(k.dp(34), -2) }, k.text(t, 16).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }).apply { setPadding(k.dp(18), k.dp(13), k.dp(18), k.dp(13)) }
    add(k.panel(way("1", "Se abre ${Apps.name(this, pkg)}. Juega normal hasta que suene lo que quieres."), way("2", "En cuanto suene, presiona los dos joysticks a la vez."), way("3", "Regresas aquí, oyes los sonidos y escoges cuál fue.")))
    add(FrameLayout(this).apply { addView(k.button("Abrir el juego y oír", R.drawable.ic_ear, Kit.Btn.MAIN) { adding = into; closeSheet(false); val s = PadService.instance ?: return@button; s.extras.teacher.start(pkg); packageManager.getLaunchIntentForPackage(pkg)?.let { go(it) }; s.toast("Cuando suene, presiona los dos joysticks a la vez", R.drawable.ic_ear) }, FrameLayout.LayoutParams(-2, -2)) })
    openSheet(if (into == null) "Enseñar un sonido" else "Otro ejemplo de ${into.name}", body)
}
private var adding: Taught? = null

/** Lo que sonó, con una marca en cada sonido. */
@SuppressLint("ViewConstructor")
private class ClipArt(ctx: Context, private val pal: Pal, private val c0: Clip, private val onPick: (Int) -> Unit) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val d = resources.displayMetrics.density; var at = c0.starts.firstOrNull() ?: -1; set(v) { field = v; invalidate() }; private val top = (c0.loud.maxOrNull() ?: 1f).coerceAtLeast(0.004f)
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val mid = height / 2f; val n = (w / (4 * d)).toInt().coerceAtLeast(1); val len = if (at >= 0) c0.length(at) else 0; p.style = Paint.Style.FILL
        if (at >= 0) { p.color = withAlpha(pal.accent, 0.28f); val a = w * at / c0.size; c.drawRoundRect(a - 3 * d, 4 * d, (a + w * len / c0.size).coerceAtLeast(a + 8 * d), height - 4 * d, 6 * d, 6 * d, p) }
        for (i in 0 until n) { val a = i * c0.size / n; val b = ((i + 1) * c0.size / n).coerceAtLeast(a + 1); var m = 0f; for (k in a until minOf(b, c0.size)) m = maxOf(m, c0.loud[k]); val h = (Math.sqrt((m / top).toDouble()).toFloat() * (mid - 18 * d)).coerceAtLeast(d); val on = at >= 0 && b > at && a <= at + len; p.color = if (on) pal.accent else withAlpha(-1, 0.45f); val x = (i + 0.5f) * 4 * d; c.drawRoundRect(x - 1.3f * d, mid - h, x + 1.3f * d, mid + h, d, d, p) }
        for (s in c0.starts) { p.color = if (s == at) pal.accent else withAlpha(-1, 0.85f); c.drawCircle(w * s / c0.size + 2 * d, height - 7 * d, (if (s == at) 5f else 3.2f) * d, p) }
    }
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean { if (e.actionMasked == MotionEvent.ACTION_DOWN) parent.requestDisallowInterceptTouchEvent(true); if (e.actionMasked == MotionEvent.ACTION_UP) { val f = e.x / width * c0.size; c0.starts.minByOrNull { Math.abs(it - f) }?.let { at = it; onPick(it) } }; return true }
}
fun MainActivity.teachPick() {
    val c = Teacher.clip ?: return; val k = kit; val body = k.col().apply { setPadding(0, 0, 0, k.dp(12)) }; fun add(v: View, top: Int = 14) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
    val into = adding?.takeIf { it.pkg == c.pkg }
    if (c.starts.isEmpty()) { add(k.panel(k.missing("No oí ningún sonido en ese rato. Revisa que el juego tenga volumen, y que sus sonidos no estén apagados."))); add(k.button("Intentar otra vez", R.drawable.ic_ear, Kit.Btn.MAIN) { teachStart(c.pkg, into) }); openSheet("¿Cuál fue?", body); return }
    val art = ClipArt(this, Pal(true, pal.accent, Prefs.backdrop), c) { hear(c.sound(it)) }; val frame = FrameLayout(this).apply { background = k.shape(pal.deep, 24); setPadding(k.dp(14), k.dp(8), k.dp(14), k.dp(8)); addView(art, FrameLayout.LayoutParams(-1, k.dp(130))) }
    add(k.text("Cada punto es un sonido de los últimos ${c.size / 100} segundos. El más reciente está a la derecha. Tócalos para oírlos.", 16))
    fun move(by: Int) { val i = (c.starts.indexOf(art.at) + by).coerceIn(0, c.starts.size - 1); art.at = c.starts[i]; hear(c.sound(art.at)) }
    add(Flow(this, k.dp(8)).apply { addView(k.button("Anterior", R.drawable.ic_prev) { move(1) }); addView(k.button("Oírlo", R.drawable.ic_sound) { hear(c.sound(art.at)) }); addView(k.button("Siguiente", R.drawable.ic_next) { move(-1) }) })
    add(Flow(this, k.dp(8)).apply { addView(k.button("Es este", R.drawable.ic_check, Kit.Btn.MAIN) {
        val t = into ?: Taught(Sounds.newId(), "", c.pkg, "_golpe"); t.prints.add(c.print(art.at)); if (t.prints.size > 6) t.prints.removeAt(0); if (into == null) Sounds.keep(t, c.sound(art.at)); adding = null; if (into != null) { Sounds.save(); PadService.instance?.extras?.feelings() }; teachEdit(t, c)
    }); addView(k.button("No está, otra vez") { teachStart(c.pkg, into) }) }, 18)
    openSheet("¿Cuál fue?", body, frame); frame.postDelayed({ if (frame.isAttachedToWindow) hear(c.sound(art.at)) }, 500)
}
private val TEACH_LIGHTS = listOf(0, 0xFFFF3030.toInt(), 0xFFFF8A1F.toInt(), 0xFFFFE020.toInt(), 0xFF30E050.toInt(), 0xFF30C8FF.toInt(), 0xFF5060FF.toInt(), 0xFFC040FF.toInt(), 0xFFFFFFFF.toInt())
fun MainActivity.teachEdit(t: Taught, c: Clip?) {
    val k = kit; val body = k.col().apply { setPadding(0, 0, 0, k.dp(12)) }; fun add(v: View, top: Int = 14) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
    fun head(s: String) = add(k.text(s, 17, face = Fonts.bold), 22)
    val isNew = t !in Sounds.all
    fun keep() { if (!isNew) { Sounds.save(); PadService.instance?.extras?.feelings() } }
    val name = field("Ponle nombre", t.name) { t.name = it.replace('\n', ' ').take(40); keep() }; add(k.panel(name))
    add(Flow(this, k.dp(8)).apply { listOf("Me pegan", "Creeper", "Disparo", "Explosión", "Subí de nivel", "Gané").forEach { s -> addView(k.text(s, 14.5, pal.soft, Fonts.medium).apply { background = k.pressable(k.shape(pal.panel, 18), 18); setPadding(k.dp(13), k.dp(9), k.dp(13), k.dp(9)); isClickable = true; isFocusable = true; setOnClickListener { name.setText(s) } }) } }, 10)
    head("Qué se siente"); add(buzzRow(t.buzz, "Nada") { t.buzz = it; keep() }, 10)
    add(k.panel(k.slider("Fuerza", 0.1f, 1f, t.power, ::pct) { t.power = it; keep() }, k.padded(k.col(k.text("Luz del control", 16.5, face = Fonts.medium)).apply { addView(k.note("Un destello al sonar, si tu control trae luz de colores."), k.lp(top = 3)); addView(Flow(this@teachEdit, k.dp(9)).apply { fun fill() { removeAllViews(); TEACH_LIGHTS.forEach { l -> addView(FrameLayout(context).apply { background = k.pressable(k.shape(if (l == 0) pal.raised else l, 20, if (l == t.color) pal.ink else pal.line, if (l == t.color) 3 else 1), 20); isClickable = true; isFocusable = true; contentDescription = if (l == 0) "Sin destello" else "Color " + String.format("#%06X", l and 0xFFFFFF); minimumWidth = k.dp(40); minimumHeight = k.dp(40); if (l == 0) addView(k.icon(R.drawable.ic_none, pal.soft, 20), FrameLayout.LayoutParams(k.dp(20), k.dp(20), Gravity.CENTER)); setOnClickListener { t.color = l; keep(); fill() } }) } }; fill() }, k.lp(top = 11)) })))
    head("Qué tan parecido debe ser"); val found = k.note(""); fun tryIt() { if (c == null) return; var n = 0; val m = Matcher(listOf(t)) { _, _ -> n++ }; val was = t.on; t.on = true; for (i in 0 until c.size) m.feed(Heard(c.jump[i], c.loud[i], 0f, c.frames[i])); t.on = was; found.text = if (n == 0) "Así no lo reconoce ni en lo que acabas de grabar. Bájalo un poco." else if (n == 1) "En lo que grabaste lo reconoce 1 vez." else "En lo que grabaste lo reconoce $n veces. Si sonó menos, súbelo." }
    add(k.panel(k.slider("Exactitud", 0f, 1f, t.strict, { if (it < 0.3f) "Más o menos" else if (it < 0.7f) "Parecido" else "Idéntico" }) { t.strict = it; keep(); tryIt() }), 10); if (c != null) { add(found, 8); tryIt() } else add(k.note("Si vibra con otras cosas, súbelo. Si se le pasa, bájalo o enséñale otro ejemplo."), 8)
    if (!isNew) add(k.panel(k.toggle("Usarlo", null, t.on) { t.on = it; keep() }, k.link("Oír el que enseñaste", null, R.drawable.ic_sound) { Sounds.clip(t)?.let { hear(it) } }, k.link("Enseñarle otro ejemplo", if (t.prints.size > 1) "Ya tiene ${t.prints.size}. Con varios falla menos." else "Con varios falla menos.", R.drawable.ic_add) { teachStart(t.pkg, t) }, k.link("Olvidarlo", null, R.drawable.ic_trash) { Sounds.drop(t); PadService.instance?.extras?.feelings(); closeSheet(false); tool(Tool.TEACH) }))
    else add(Flow(this, k.dp(8)).apply { addView(k.button("Guardar", R.drawable.ic_check, Kit.Btn.MAIN) { if (t.name.isBlank()) t.name = "Sonido ${Sounds.of(t.pkg).size + 1}"; Sounds.put(t); Teacher.clip = null; PadService.instance?.extras?.feelings(); closeSheet(false); tool(Tool.TEACH) }); addView(k.button("Sentirlo", R.drawable.ic_play) { Buzz.of(t.buzz)?.let { feelIt(it, t.power) } }) }, 18)
    openSheet(if (isNew) "Así suena" else t.name, body); if (!isNew) onSheetClosed = { Teacher.clip = null }
}
