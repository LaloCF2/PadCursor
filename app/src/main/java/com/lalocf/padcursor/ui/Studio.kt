package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Finish
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadKind
import com.lalocf.padcursor.core.PadSkin
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Zone
import com.lalocf.padcursor.gl.PadGl
import kotlin.math.cos
import kotlin.math.sin

/** Muestra de unos colores: el frente, lo de atrás asomándose y los botones. */
@SuppressLint("ViewConstructor")
class SkinDot(ctx: Context, private val pal: Pal, private val s: PadSkin, private val on: Boolean) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val d = resources.displayMetrics.density; private val path = Path()
    private fun body(c: Canvas, x: Float, y: Float, w: Float) { path.rewind(); path.moveTo(x - w * 0.3f, y - w * 0.3f); path.cubicTo(x - w * 0.12f, y - w * 0.35f, x + w * 0.12f, y - w * 0.35f, x + w * 0.3f, y - w * 0.3f); path.cubicTo(x + w * 0.46f, y - w * 0.22f, x + w * 0.56f, y + w * 0.3f, x + w * 0.42f, y + w * 0.34f); path.cubicTo(x + w * 0.3f, y + w * 0.34f, x + w * 0.28f, y + w * 0.14f, x + w * 0.17f, y + w * 0.13f); path.lineTo(x - w * 0.17f, y + w * 0.13f); path.cubicTo(x - w * 0.28f, y + w * 0.14f, x - w * 0.3f, y + w * 0.34f, x - w * 0.42f, y + w * 0.34f); path.cubicTo(x - w * 0.56f, y + w * 0.3f, x - w * 0.46f, y - w * 0.22f, x - w * 0.3f, y - w * 0.3f); path.close(); c.drawPath(path, p) }
    override fun onDraw(c: Canvas) {
        val w = width * 0.74f; val x = width / 2f; val y = height / 2f
        fun see(z: Zone) = if (s.finish(z) == Finish.CLEAR) 0.5f else 1f
        p.style = Paint.Style.FILL; p.color = s.color(Zone.TRIGGERS); for (k in -1..1 step 2) c.drawRoundRect(x + k * w * 0.27f - w * 0.11f, y - w * 0.39f, x + k * w * 0.27f + w * 0.11f, y - w * 0.2f, w * 0.06f, w * 0.06f, p)
        p.color = withAlpha(s.color(Zone.BACK), see(Zone.BACK)); body(c, x, y + 2.5f * d, w * 1.05f)
        if (s.finish(Zone.FRONT) == Finish.CLEAR) { p.color = 0xFF1E7F5A.toInt(); c.drawRoundRect(x - w * 0.25f, y - w * 0.17f, x + w * 0.25f, y + w * 0.05f, w * 0.05f, w * 0.05f, p); p.color = 0xFFD9B25A.toInt(); for (i in 0..3) c.drawCircle(x - w * 0.15f + i * w * 0.1f, y - w * 0.11f, w * 0.016f, p) }
        p.color = withAlpha(s.color(Zone.FRONT), see(Zone.FRONT)); body(c, x, y, w)
        // Brillo según el acabado.
        val shine = when (s.finish(Zone.FRONT)) { Finish.MATTE -> 0.05f; Finish.GLOSS, Finish.CLEAR -> 0.35f; Finish.PEARL -> 0.3f; Finish.METAL -> 0.45f }
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = w * 0.035f; p.color = withAlpha(-1, shine); path.rewind(); path.moveTo(x - w * 0.33f, y - w * 0.2f); path.cubicTo(x - w * 0.2f, y - w * 0.26f, x + w * 0.02f, y - w * 0.27f, x + w * 0.1f, y - w * 0.265f); c.drawPath(path, p); p.style = Paint.Style.FILL
        p.color = s.color(Zone.BUTTONS); for (i in 0..3) { val a = i * 1.5708f; c.drawCircle(x + w * 0.24f + cos(a) * w * 0.065f, y - w * 0.07f + sin(a) * w * 0.065f, w * 0.032f, p) }
        p.color = s.color(Zone.STICKS); c.drawCircle(x - w * 0.24f, y - w * 0.07f, w * 0.075f, p); c.drawCircle(x + w * 0.1f, y + w * 0.05f, w * 0.06f, p)
        if (on) { p.style = Paint.Style.STROKE; p.strokeWidth = 2.5f * d; p.color = pal.accent; c.drawRoundRect(2 * d, 2 * d, width - 2 * d, height - 2 * d, 20 * d, 20 * d, p) }
    }
}

/** Guarda una imagen en la carpeta de fotos del equipo. */
fun MainActivity.savePicture(b: Bitmap, name: String) {
    val ok = runCatching {
        val v = ContentValues().apply { put(MediaStore.Images.Media.DISPLAY_NAME, "$name.png"); put(MediaStore.Images.Media.MIME_TYPE, "image/png"); put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/PadCursor") }
        val u = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)!!; contentResolver.openOutputStream(u)!!.use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }.isSuccess
    Toast.makeText(this, if (ok) "Guardada en tus fotos, en la carpeta PadCursor" else "No se pudo guardar la foto", Toast.LENGTH_SHORT).show()
}

private val STUDIO_COLORS = listOf(0xF4F6FC, 0xC9CFDE, 0x7B8296, 0x23262F, 0x0D0E13, 0x2B3A86, 0x2F6BFF, 0x35C2FF, 0x19B8A6, 0x35C759, 0xB6E21E, 0xFFD02E, 0xFF8A1F, 0xFF453A, 0xFF5CA8, 0xC05BFF, 0x7A3CF0, 0x8A5A3C).map { it or 0xFF000000.toInt() }

/** Tu control en 3D: se gira con el dedo, se pinta por partes y se puede ver por dentro. */
fun MainActivity.studio(start: Int = 0, model: PadKind? = null) {
    val k = kit; if (!Prefs.pad3d || PadGl.failed) { Prefs.pad3d = true }
    val rad = k.dp(26).toFloat(); val stage = Waves(this, pal.deep, pal.accent, FloatArray(8) { rad }, 0.5f, 0.55f)
    val pad = Pad3D(this, pal.accent) { stage.post { stage.removeAllViews(); stage.addView(k.text("Este equipo no puede mostrar el dibujo en 3D. Se queda el plano.", 16, -1).apply { gravity = Gravity.CENTER; setPadding(k.dp(24), k.dp(60), k.dp(24), k.dp(60)) }, FrameLayout.LayoutParams(-1, -1)) } }.apply { turns = true; idle = true; zoom = 1.15f; kind = model; pitch = 12f; contentDescription = "Control en 3D, arrástralo para girarlo" }
    val high = k.dp(if (resources.configuration.screenHeightDp < 560) 170 else 270)
    stage.addView(pad, FrameLayout.LayoutParams(-1, high))
    val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, 0, 0, k.dp(12)) }
    var open = false; var behind = false
    fun knob(icon: Int, label: String, f: () -> Unit) = bar.addView(FrameLayout(this).apply { background = k.pressable(k.shape(withAlpha(-1, 0.14f), 22), 22); isClickable = true; isFocusable = true; contentDescription = label; tooltipText = label; addView(k.icon(icon, -1, 22), FrameLayout.LayoutParams(k.dp(22), k.dp(22), Gravity.CENTER)); setOnClickListener { f() } }, LinearLayout.LayoutParams(k.dp(44), k.dp(44)).apply { leftMargin = k.dp(5); rightMargin = k.dp(5) })
    knob(R.drawable.ic_swap, "Ver el otro lado") { pad.idle = false; behind = !behind; pad.aim(if (behind) 180f else 0f, if (behind) 8f else 10f) }
    knob(R.drawable.ic_up3, "Ver los gatillos") { pad.idle = false; behind = false; pad.aim(0f, 62f) }
    knob(R.drawable.ic_spin, "Que dé vueltas solo") { pad.idle = !pad.idle; if (!pad.idle) { behind = false; pad.aim(0f, 10f); pad.zoom = 1.15f } }
    knob(R.drawable.ic_parts, "Desarmarlo") { open = !open; pad.explode = if (open) 1f else 0f; if (open) { pad.idle = false; behind = false; pad.aim(-38f, 20f) } }
    knob(R.drawable.ic_camera, "Guardar una foto") { val f = pad.snap(); f.fade = 1f; PadGl.photo(f, 2000, 1450) { b -> if (b == null) Toast.makeText(this, "No se pudo tomar la foto", Toast.LENGTH_SHORT).show() else savePicture(b, "Mi control ${java.text.SimpleDateFormat("yyyy-MM-dd HH-mm-ss", java.util.Locale.US).format(java.util.Date())}") } }
    stage.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)); (pad.layoutParams as FrameLayout.LayoutParams).bottomMargin = k.dp(44)

    val body = k.col().apply { setPadding(0, 0, 0, k.dp(12)) }; var tab = start; var zone = Zone.FRONT
    fun fill() {
        body.removeAllViews(); val skin = PadSkin.now
        fun add(v: View, top: Int = 16) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
        add(k.tabs(listOf(0, 1, 2), tab, { listOf("Listos", "Por partes", "Otros controles")[it] }, { listOf(R.drawable.ic_palette, R.drawable.ic_edit, R.drawable.ic_devices)[it] }) { tab = it; if (it != 2) pad.kind = null; fill() })
        when (tab) {
            0 -> add(Grid(this, k.dp(88), k.dp(8), 8).apply { PadSkin.ready.forEach { (n, s) ->
                addView(k.col().apply { gravity = Gravity.CENTER_HORIZONTAL; background = k.pressable(k.shape(pal.panel, 20), 20); setPadding(0, 0, 0, k.dp(10)); isClickable = true; isFocusable = true; contentDescription = n; setOnClickListener { Prefs.skin = s.line; pad.wake(); fill() }
                    addView(SkinDot(this@studio, pal, s, s == skin), LinearLayout.LayoutParams(-1, k.dp(76))); addView(k.text(n, 13, face = Fonts.medium).apply { gravity = Gravity.CENTER; setPadding(k.dp(3), 0, k.dp(3), 0) }, k.lp()) })
            } })
            1 -> {
                add(k.choices(Zone.values().toList(), zone, { it.title }) { zone = it; if (it == Zone.BACK || it == Zone.GRIP) { pad.idle = false; behind = true; pad.aim(180f, 8f) } else if (it == Zone.TRIGGERS) { pad.idle = false; pad.aim(0f, 62f); behind = false } else if (behind) { behind = false; pad.aim(0f, 10f) }; fill() })
                fun put(c: Int = PadSkin.now.color(zone), f: Finish = PadSkin.now.finish(zone)) { Prefs.skin = PadSkin.now.with(zone, c, f).line; pad.wake() }
                val fits = Finish.values().filter { it != Finish.CLEAR || zone.ordinal < 4 }
                add(k.panel(k.pick("Acabado de ${zone.title.lowercase()}", fits, skin.finish(zone), { it.title }, if (zone.ordinal < 4) "Transparente deja ver lo de adentro. Puedes mezclar partes transparentes con sólidas." else null) { put(f = it) },
                    k.padded(k.col(k.text("Color", 16.5, face = Fonts.medium)).apply { addView(k.swatches(STUDIO_COLORS, skin.color(zone)) { put(c = it); fill() }, k.lp(top = 12)); addView(HueBar(this@studio, pal, skin.color(zone), true) { c, _ -> put(c = c) }, k.lp(top = 12)) })))
                add(k.panel(k.toggle("Letras de colores", "Los botones llevan el color de su familia. Apagado, todas van del mismo tono.", skin.inked) { Prefs.skin = PadSkin.now.copy(inked = it).line; pad.wake() },
                    k.link("Mismo color en todo", "Pone el color y el acabado de ${zone.title.lowercase()} en toda la carcasa.", R.drawable.ic_palette) { val s = PadSkin.now; var n = s; for (z in listOf(Zone.FRONT, Zone.BACK, Zone.GRIP, Zone.TRIGGERS)) n = n.with(z, s.color(zone), s.finish(zone)); Prefs.skin = n.line; pad.wake(); fill() }))
            }
            else -> {
                add(k.note("Para verlos de cerca con tus colores. En la app siempre sale el que tengas conectado."))
                add(k.choices(listOf(PadKind.XBOX, PadKind.PS3, PadKind.PS4, PadKind.PS5, PadKind.SWITCH, PadKind.STADIA), pad.kind ?: Pad.kind, { it.title }) { pad.kind = it })
            }
        }
        if (tab != 2) {
            add(k.text("Al conectarlo", 17, face = Fonts.bold), 22)
            add(k.panel(k.toggle("Entrada animada", "Llega tu control con su luz, su nombre y su batería.", Prefs.entrance) { Prefs.entrance = it }, k.toggle("También dentro de un juego", "Apagado, ahí solo sale un aviso chico.", Prefs.entranceGame) { Prefs.entranceGame = it }, k.link("Verla ahora", null, R.drawable.ic_play) { com.lalocf.padcursor.service.PadService.instance?.let { s -> s.stage?.arrive(com.lalocf.padcursor.core.PerPad.nameOf(Pad.device) ?: Pad.kind.title) } ?: Toast.makeText(this, "Activa PadCursor primero", Toast.LENGTH_SHORT).show() }), 10)
            add(k.panel(k.toggle("Dibujo en 3D en toda la app", "Apagado se usa el dibujo plano de antes, que gasta menos.", Prefs.pad3d) { Prefs.pad3d = it }))
        }
        add(k.note("Gíralo con un dedo, acércalo con dos. Lo que presionas en tu control se mueve aquí."), 12)
    }
    fill(); openSheet("Tu control en 3D", body, stage); onSheetClosed = { if (isDestroyed.not()) root().post { show(tabNow()) } }
}
