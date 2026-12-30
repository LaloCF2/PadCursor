package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Apps
import com.lalocf.padcursor.core.GlowBeat
import com.lalocf.padcursor.core.GlowHue
import com.lalocf.padcursor.core.GlowKeys
import com.lalocf.padcursor.core.GlowScreen
import com.lalocf.padcursor.core.GlowTap
import com.lalocf.padcursor.core.LightMode
import com.lalocf.padcursor.core.Night
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PerPad
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Show
import com.lalocf.padcursor.motor.Motor
import com.lalocf.padcursor.service.Glow
import com.lalocf.padcursor.service.PadService
import kotlin.math.pow
import kotlin.math.roundToInt

/** Muestra cómo se verá la luz: si el control la está usando, copia la de verdad; si no, la imagina con toques y golpes de mentira. */
@SuppressLint("ViewConstructor")
class GlowArt(ctx: Context, private val pal: Pal, private val show: () -> Show) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }; private val d = resources.displayMetrics.density; private val t0 = SystemClock.uptimeMillis()
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (112 * d).toInt())
    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis() - t0; val s = show(); val g = PadService.instance?.extras?.glow; val live = g != null && !g.show.idle && g.show == s; var col: Int; var k: Float
        if (live) { col = g!!.color; k = g.gain } else { val r = pretend(s, now); col = r.first; k = r.second }
        if (col == Color.BLACK) k = 0f; k = k.coerceIn(0f, 1f); val cx = width / 2f; val cy = height * 0.43f; val w = minOf(width * 0.42f, 190 * d); val h = 11 * d
        if (k > 0.01f) { val r = w * 0.95f; p.shader = RadialGradient(cx, cy, r, intArrayOf(withAlpha(col, 0.55f * k), withAlpha(col, 0.16f * k), withAlpha(col, 0f)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP); c.save(); c.scale(1f, 0.42f, cx, cy); c.drawCircle(cx, cy, r, p); c.restore(); p.shader = null }
        p.color = pal.raised; c.drawRoundRect(cx - w / 2 - 5 * d, cy - h / 2 - 5 * d, cx + w / 2 + 5 * d, cy + h / 2 + 5 * d, h, h, p); p.color = mix(pal.part, col, k.pow(0.5f)); c.drawRoundRect(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2, h / 2, h / 2, p)
        tp.typeface = Fonts.medium; tp.textSize = 13.5f * d; tp.color = pal.soft; c.drawText(if (s.idle) "Elige algo para que cobre vida" else if (live) "Así está ahora la luz de tu control" else "Así se vería", cx, height - 11 * d, tp)
        if (isShown && (!s.idle || live)) postInvalidateOnAnimation()
    }
    private fun pretend(s: Show, t: Long): Pair<Int, Float> {
        var c = Prefs.lightColor.let { if (Prefs.lightMode == LightMode.FIXED && it != Color.BLACK) it else pal.accent }; var k = 0.75f; val beat = t / 480; val f = (1f - (t % 480) / 380f).coerceIn(0f, 1f).pow(1.4f)
        if (s.screen != GlowScreen.OFF) c = Color.HSVToColor(floatArrayOf(t / 28f % 360, 0.75f, 1f))
        when (s.beat) { GlowBeat.PULSE -> k *= 0.16f + 0.84f * f; GlowBeat.COLORS -> { c = Glow.PARTY[(beat % Glow.PARTY.size).toInt()]; k *= 0.4f + 0.6f * f }; GlowBeat.LEVEL -> k *= 0.06f + 0.94f * f; GlowBeat.SPLIT -> { c = if (beat % 2 == 0L) 0xFFFF3040.toInt() else 0xFF4060FF.toInt(); k *= 0.12f + 0.88f * f }; else -> {} }
        val x = (1f - (t % 720) / s.ms.toFloat()).coerceIn(0f, 1f); val i = (t / 720).toInt(); val own = when (s.hue) { GlowHue.OWN -> c; GlowHue.KEY -> Show.colorOf((if (s.keys == GlowKeys.TRIGGERS) listOf("LT", "RT") else if (s.keys == GlowKeys.SHOTS) listOf("RT") else listOf("LEFT", "UP", "DOWN", "RIGHT")).let { it[i % it.size] }); GlowHue.NEXT -> Color.HSVToColor(floatArrayOf(i * 47f % 360, 1f, 1f)) }
        when (s.tap) { GlowTap.FLASH -> { k *= 0.42f; if (x > 0f) { c = own; k += (1f - k) * x.pow(0.7f) } }; GlowTap.BLINK -> if (x > 0f) { val u = 1f - x; k *= if (u < 0.38f) 0f else ((u - 0.38f) / 0.62f).pow(1.5f) }; GlowTap.DARK -> { c = own; k = x.pow(0.8f) }; else -> {} }
        return c to k
    }
}

/** Opciones de la luz viva, en general o solo para una app. Regresa el dibujo que se queda fijo arriba. */
fun MainActivity.glowTool(body: LinearLayout, pkg: String? = null): View {
    val k = kit; var s = if (pkg == null) Prefs.show else Prefs.glowApp(pkg) ?: Prefs.show; val dark = Pal(true, pal.accent, Prefs.backdrop); val view = GlowArt(this, dark) { s }
    val art = FrameLayout(this).apply { background = k.shape(pal.deep, 24); addView(view) }; val box = k.col(); lateinit var draw: () -> Unit
    fun put(n: Show, again: Boolean = true) { val was = s; s = n; if (pkg == null) Prefs.show = n else Prefs.setGlowApp(pkg, n); view.invalidate(); if (again && was != n) box.post { draw() } }
    draw = {
        box.removeAllViews(); fun add(v: View, top: Int = 12) = box.addView(v, k.lp(top = if (box.childCount == 0) 0 else top))
        fun head(t: String) = add(k.text(t, 17, face = Fonts.bold), 22)
        if (Pad.connected && !Pad.hasLight) add(k.panel(k.missing(if (Pad.kind == com.lalocf.padcursor.core.PadKind.XBOX) "El control de Xbox no tiene luz de color: solo su logo, y por Bluetooth no se deja cambiar. Esto funciona con el de PlayStation." else "Este control no le deja a Android cambiar su luz.")))
        else if (Pad.connected && Pad.saving) add(k.panel(k.missing("El ahorro de energía está activo y no deja mover la luz.")))
        add(Grid(this, k.dp(150), k.dp(8), 3).apply { Show.ready.forEach { (t, n, v) -> val on = v == s; val fg = if (on) pal.onAccent else pal.ink
            addView(k.col(k.text(t, 16, fg, Fonts.bold)).apply { addView(k.text(n, 13.5, if (on) pal.onAccent else pal.soft), k.lp(top = 3)); background = k.pressable(k.shape(if (on) pal.accent else pal.panel, 20), 20); setPadding(k.dp(14), k.dp(12), k.dp(12), k.dp(13)); isClickable = true; isFocusable = true; setOnClickListener { put(if (on) Show() else v) } }) } })
        head("Al tocar botones")
        val tap = arrayListOf<View>(k.pick("La luz", GlowTap.values().toList(), s.tap, { it.title }) { put(s.copy(tap = it)) })
        if (s.tap != GlowTap.OFF) {
            tap.add(k.pick("Con cuáles", GlowKeys.values().toList(), s.keys, { it.title }) { put(s.copy(keys = it)) })
            if (s.tap != GlowTap.BLINK) tap.add(k.pick("De qué color", GlowHue.values().toList(), s.hue, { it.title }) { put(s.copy(hue = it)) })
            tap.add(k.slider("Cuánto dura", 80f, 900f, s.ms.toFloat(), { "%.2f s".format(it / 1000f) }) { put(s.copy(ms = it.roundToInt()), false) })
            if (s.keys != GlowKeys.NOTES) tap.add(k.toggle("Seguir en ráfaga", "Mientras dejas apretado un gatillo.", s.burst) { put(s.copy(burst = it), false) })
        }
        add(k.panel(*tap.toTypedArray()), 10)
        head("Con la música")
        val music = arrayListOf<View>(k.pick("La luz", GlowBeat.values().toList(), s.beat, { it.title }) { put(s.copy(beat = it)) })
        if (s.beat != GlowBeat.OFF) {
            music.add(k.pick("El ritmo", listOf(false, true), s.bpm > 0, { if (it) "Uno fijo" else "Oír la música" }) { put(s.copy(bpm = if (it) 120 else 0)) })
            if (s.bpm > 0) {
                music.add(k.slider("Golpes por minuto", 50f, 240f, s.bpm.toFloat(), { "${it.roundToInt()}" }) { put(s.copy(bpm = it.roundToInt()), false) })
                val taps = ArrayList<Long>(); val say = k.note("Tócalo al ritmo de la canción, unas cuatro veces.")
                music.add(k.padded(k.col(FrameLayout(this).apply { addView(k.button("Marcar el ritmo", R.drawable.ic_touch, Kit.Btn.MAIN) {
                    val t = SystemClock.uptimeMillis(); if (taps.isNotEmpty() && t - taps.last() > 2000) taps.clear(); taps.add(t); if (taps.size > 8) taps.removeAt(0); Glow.zero = t
                    if (taps.size >= 3) { val b = (60_000.0 * (taps.size - 1) / (taps.last() - taps.first())).roundToInt().coerceIn(50, 240); say.text = "$b golpes por minuto"; put(s.copy(bpm = b), false) }
                }, FrameLayout.LayoutParams(-2, -2)) }).apply { addView(say, k.lp(top = 8)) }))
            } else if (!Motor.ready) { music.add(k.missing("Para oír lo que suena hace falta el modo avanzado. Sin él, usa un ritmo fijo.")); music.add(motorRow()) }
            else { val g = PadService.instance?.extras?.glow; music.add(k.padded(k.note(g?.problem?.let { "No se pudo oír: $it." } ?: if ((g?.tempo ?: 0) > 0) "Oyendo, van unos ${g!!.tempo} golpes por minuto." else "Mide lo que suena en este equipo, sin micrófono, y no guarda nada."))) }
        }
        add(k.panel(*music.toTypedArray()), 10)
        head("Con la pantalla")
        val scr = arrayListOf<View>(k.pick("Tomar el color de lo que se ve", GlowScreen.values().toList(), s.screen, { it.title }) { put(s.copy(screen = it)) }); if (s.screen != GlowScreen.OFF) scr.add(k.padded(k.note("Cambia unas tres veces por segundo. Netflix y otras apps protegidas no dejan ver su imagen, así que ahí la luz se queda como siempre.")))
        add(k.panel(*scr.toTypedArray()), 10)
    }
    draw(); body.addView(box, k.lp())
    fun add(v: View, top: Int) = body.addView(v, k.lp(top = top))
    if (pkg == null) {
        add(k.text("Dónde", 17, face = Fonts.bold), 22)
        add(k.panel(k.toggle("Solo dentro de juegos", "Fuera de ellos, la luz de siempre.", Prefs.glowGames) { Prefs.glowGames = it }, k.toggle("En los entrenamientos", "Brilla con tus notas y tus tiros, sin tocar lo de arriba.", Prefs.glowTrain) { Prefs.glowTrain = it }), 10)
        val l = Prefs.glowApps(); val rows = l.map { p -> k.link(Apps.name(this, p), if (Prefs.glowApp(p)?.idle == true) "Sin luz viva" else Show.ready.firstOrNull { it.third == Prefs.glowApp(p) }?.first ?: "A su manera", R.drawable.ic_glow) { glowApp(p) } } + k.link("Distinta en una app", "Por ejemplo, Ritmo en tu juego de FNF y Cine en YouTube.", R.drawable.ic_add) { pickApp("¿En qué app?") { p -> if (Prefs.glowApp(p) == null) Prefs.setGlowApp(p, Prefs.show); glowApp(p) } }
        add(k.panel(*rows.toTypedArray()), 12)
        add(k.note("Mover la luz gasta un poco más de batería del control. El ahorro de energía la detiene."), 12)
    } else add(k.panel(k.link("Quitar de esta app", "Usa lo mismo que en las demás.", R.drawable.ic_trash) { closeSheet(); Prefs.setGlowApp(pkg, null); tool(Tool.GLOW) }), 14)
    return art
}
private fun MainActivity.glowApp(pkg: String) { val b = kit.col().apply { setPadding(0, 0, 0, kit.dp(12)) }; val a = glowTool(b, pkg); openSheet(Apps.name(this, pkg), b, a) }

/** Modo noche del control. */
fun MainActivity.nightTool(body: LinearLayout, again: () -> Unit) {
    val k = kit; fun add(v: View, top: Int = 14) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
    fun q(v: Float) = v.roundToInt() * 15
    add(k.note("A la hora que digas, el control baja su luz, vibra más suave y se queda callado. En la mañana regresa solo."))
    val now = k.note(""); fun tell() { Night.again(); now.text = if (!Prefs.night) "Apagado" else if (Prefs.nightFrom == Prefs.nightTo) "Activo todo el día" else if (Night.now) "Activo ahora, hasta las ${Night.text(Prefs.nightTo)}" else "Empieza a las ${Night.text(Prefs.nightFrom)}" }; tell()
    add(k.panel(k.toggle("Modo noche", null, Prefs.night) { Prefs.night = it; again() }, k.padded(now, t = 12, b = 12)))
    if (!Prefs.night) return
    add(k.panel(k.slider("Empieza", 0f, 95f, Prefs.nightFrom / 15f, { Night.text(q(it)) }) { Prefs.nightFrom = q(it); tell() }, k.slider("Termina", 0f, 95f, Prefs.nightTo / 15f, { Night.text(q(it)) }) { Prefs.nightTo = q(it); tell() }), 12)
    add(k.panel(k.slider("Luz", 0f, 1f, Prefs.nightLight, { if (it < 0.01f) "Apagada" else pct(it) }) { Prefs.nightLight = it }, k.slider("Vibración", 0f, 1f, Prefs.nightFeel, { if (it < 0.01f) "Ninguna" else pct(it) }) { Prefs.nightFeel = it }, k.toggle("Sin avisos de apps", null, Prefs.nightQuiet) { Prefs.nightQuiet = it }), 12)
    add(k.note("Los porcentajes se cuentan sobre lo que usas de día."), 12)
}

/** Controles vinculados por Bluetooth, para conectarlos sin salir a los ajustes. */
fun MainActivity.bondPanel(): View {
    val k = kit; val out = k.col(); val rows = arrayListOf<View>(k.toggle("Reconectar solo", "Después de apagarlo, presiona su botón central y vuelve sin abrir Bluetooth.", Prefs.padBack) { Prefs.padBack = it })
    if (!Motor.ready) { rows.add(k.missing("Esto necesita el modo avanzado.")); rows.add(motorRow()); out.addView(k.panel(*rows.toTypedArray()), k.lp()); return out }
    val list = k.col(); rows.add(list); out.addView(k.panel(*rows.toTypedArray()), k.lp()); val s = PadService.instance
    fun fill(l: List<Motor.Bond>) {
        list.removeAllViews(); if (l.isEmpty()) { list.addView(k.padded(k.note("No hay ningún control vinculado por Bluetooth."))); return }
        l.forEach { b -> val known = PerPad.all.firstOrNull { PerPad.address(it.id) == b.address }; list.addView(k.link(known?.name ?: b.name, if (b.on) "Conectado" else if (s?.comeback?.waiting == b.address) "Apagado. Enciéndelo y se conecta solo." else "Apagado. Enciéndelo y toca aquí para conectarlo.", if (b.on) R.drawable.ic_gamepad else R.drawable.ic_link) {
            if (b.on || s == null) { android.widget.Toast.makeText(this, if (b.on) "Ya está conectado" else "Activa PadCursor primero", android.widget.Toast.LENGTH_SHORT).show(); return@link }
            val r = s.comeback.call(b.address); android.widget.Toast.makeText(this, if (r == "ok" || r == "espera") "Buscándolo. Presiona su botón central" else if (r == "ya") "Ya está conectado" else "No se pudo: $r", android.widget.Toast.LENGTH_LONG).show(); fill(l)
        }) }
    }
    list.addView(k.padded(k.note("Buscando tus controles…"))); Thread { val l = Motor.padBonds(); list.post { fill(l) } }.start()
    return out
}
