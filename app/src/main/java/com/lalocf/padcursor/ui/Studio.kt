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
import android.view.MotionEvent
import com.lalocf.padcursor.core.Coat
import com.lalocf.padcursor.core.Finish
import com.lalocf.padcursor.core.Motion
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadKind
import com.lalocf.padcursor.core.PadSkin
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Sticker
import com.lalocf.padcursor.core.Zone
import com.lalocf.padcursor.gl.PadGl
import kotlin.math.cos
import kotlin.math.sin

/** Muestra de unos colores: el frente, lo de atrás asomándose y los botones. */
@SuppressLint("ViewConstructor")
open class SkinDot(ctx: Context, private val pal: Pal, private val s: PadSkin, private val on: Boolean) : View(ctx) {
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
        val shine = when (s.finish(Zone.FRONT)) { Finish.MATTE -> 0.05f; Finish.GLOSS, Finish.CLEAR -> 0.35f; Finish.PEARL -> 0.3f; Finish.METAL, Finish.CHROME -> 0.45f; else -> 0.25f }
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = w * 0.035f; p.color = withAlpha(-1, shine); path.rewind(); path.moveTo(x - w * 0.33f, y - w * 0.2f); path.cubicTo(x - w * 0.2f, y - w * 0.26f, x + w * 0.02f, y - w * 0.27f, x + w * 0.1f, y - w * 0.265f); c.drawPath(path, p); p.style = Paint.Style.FILL
        p.color = s.color(Zone.BUTTONS); for (i in 0..3) { val a = i * 1.5708f; c.drawCircle(x + w * 0.24f + cos(a) * w * 0.065f, y - w * 0.07f + sin(a) * w * 0.065f, w * 0.032f, p) }
        p.color = s.color(Zone.STICKS); c.drawCircle(x - w * 0.24f, y - w * 0.07f, w * 0.075f, p); c.drawCircle(x + w * 0.1f, y + w * 0.05f, w * 0.06f, p)
        ring(c)
    }
    protected fun ring(c: Canvas) {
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

/** Retratos chicos del control en 3D. Se toman de uno en uno, y solo de los que siguen a la vista. */
private object Shots {
    private val kept = object : android.util.LruCache<String, Bitmap>(90) {}; private val wait = ArrayDeque<SkinShot>(); private var busy = false
    fun get(k: String): Bitmap? = kept.get(k)
    fun ask(v: SkinShot) { if (v !in wait) wait.add(v); next() }
    private fun next() {
        if (busy) return; while (wait.isNotEmpty()) { val v = wait.removeFirst(); if (!v.isAttachedToWindow || v.width == 0) continue; val k = v.key; val had = kept.get(k); if (had != null) { v.invalidate(); continue }
            busy = true; val w = (v.width * 1.1f).toInt().coerceIn(120, 420); PadGl.photo(v.frame(), w, (w * 0.70f).toInt()) { b -> busy = false; if (b != null) { kept.put(k, b); v.invalidate() }; next() }; return }
    }
}
@SuppressLint("ViewConstructor")
class SkinShot(ctx: Context, pal: Pal, private val skin: PadSkin, on: Boolean, private val kind: PadKind, private val yaw: Float = -14f, private val pitch: Float = 10f) : SkinDot(ctx, pal, skin, on) {
    val key = "${skin.line}$kind$yaw$pitch"; private val q = Paint(Paint.FILTER_BITMAP_FLAG)
    fun frame() = com.lalocf.padcursor.gl.PadFrame().also { it.kind = kind; it.skin = skin; it.yaw = yaw; it.pitch = pitch; it.zoom = 1.18f; it.lamp = 0xFF7FB4FF.toInt(); it.lampK = 0.8f; it.clock = 1.4f }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (!PadGl.failed) post { if (Shots.get(key) == null) Shots.ask(this) } }
    override fun onDraw(c: Canvas) {
        val b = Shots.get(key); if (b == null) { if (PadGl.failed) super.onDraw(c) else ring(c); return }
        val k = minOf(width.toFloat() / b.width, height.toFloat() / b.height); val w = b.width * k; val h = b.height * k; c.drawBitmap(b, null, android.graphics.RectF((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2), q); ring(c)
    }
}

/** Marco punteado alrededor de la calcomanía que se está acomodando. */
@SuppressLint("ViewConstructor")
private class StickerBox(ctx: Context, private val pad: Pad3D, private val now: () -> Sticker?) : View(ctx) {
    private val d = resources.displayMetrics.density; private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.8f * d; pathEffect = android.graphics.DashPathEffect(floatArrayOf(7 * d, 5 * d), 0f) }
    override fun onDraw(c: Canvas) {
        val s = now() ?: return; val m = pad.project(s.x, s.y, s.back); val r = pad.project(s.x + 50f, s.y, s.back); val u = kotlin.math.abs(r.x - m.x) / 50f; val (w, h) = com.lalocf.padcursor.gl.StickerArt.measure(context, s); val x = w * u / 2 + 5 * d; val y = h * u / 2 + 5 * d
        c.save(); c.translate(m.x, m.y); c.rotate(s.turn); p.color = 0x99000000.toInt(); c.drawRoundRect(-x - d, -y - d, x + d, y + d, 9 * d, 9 * d, p); p.color = -1; c.drawRoundRect(-x, -y, x, y, 9 * d, 9 * d, p); c.restore()
    }
}

/** Lo que hay que hacer cuando se escoge una foto para pegarla. */
private var photoBack: ((android.net.Uri) -> Unit)? = null

/** Tu control en 3D: se gira con el dedo, se pinta por partes, se le pegan cosas y se puede ver por dentro. */
fun MainActivity.studio(start: Int = 0, model: PadKind? = null) {
    val k = kit; if (!Prefs.pad3d || PadGl.failed) { Prefs.pad3d = true }
    val rad = k.dp(26).toFloat(); val stage = Waves(this, pal.deep, pal.accent, FloatArray(8) { rad }, 0.5f, 0.55f)
    val pad = Pad3D(this, pal.accent) { stage.post { stage.removeAllViews(); stage.addView(k.text("Este equipo no puede mostrar el dibujo en 3D. Se queda el plano.", 16, -1).apply { gravity = Gravity.CENTER; setPadding(k.dp(24), k.dp(60), k.dp(24), k.dp(60)) }, FrameLayout.LayoutParams(-1, -1)) } }.apply { turns = true; idle = true; zoom = 1.15f; kind = model; pitch = 12f; contentDescription = "Control en 3D, arrástralo para girarlo" }
    val high = k.dp(if (resources.configuration.screenHeightDp < 560) 170 else 270); var held = -1; var draft: PadSkin? = null
    stage.addView(pad, FrameLayout.LayoutParams(-1, high)); val box = StickerBox(this, pad) { (draft ?: PadSkin.now).art.getOrNull(held) }.apply { visibility = View.GONE }; stage.addView(box, FrameLayout.LayoutParams(-1, high))
    pad.onFrame = { if (held >= 0) box.invalidate() }
    val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, 0, 0, k.dp(12)) }
    var open = false; var behind = false
    fun knob(icon: Int, label: String, f: () -> Unit) = bar.addView(FrameLayout(this).apply { background = k.pressable(k.shape(withAlpha(-1, 0.14f), 22), 22); isClickable = true; isFocusable = true; contentDescription = label; tooltipText = label; addView(k.icon(icon, -1, 22), FrameLayout.LayoutParams(k.dp(22), k.dp(22), Gravity.CENTER)); setOnClickListener { f() } }, LinearLayout.LayoutParams(k.dp(44), k.dp(44)).apply { leftMargin = k.dp(5); rightMargin = k.dp(5) })
    val body = k.col().apply { setPadding(0, 0, 0, k.dp(12)) }; var tab = start; var zone = Zone.FRONT; var family = PadSkin.families.indexOfFirst { f -> f.second.any { it.second.same(PadSkin.now) } }.coerceAtLeast(0); var fill: () -> Unit = {}
    knob(R.drawable.ic_swap, "Ver el otro lado") { pad.idle = false; behind = !behind; if (tab == 2) { held = -1; fill() } else pad.aim(if (behind) 180f else 0f, if (behind) 8f else 10f) }
    knob(R.drawable.ic_up3, "Ver los gatillos") { if (tab != 2) { pad.idle = false; behind = false; pad.aim(0f, 62f) } }
    knob(R.drawable.ic_spin, "Que dé vueltas solo") { if (tab != 2) { pad.idle = !pad.idle; if (!pad.idle) { behind = false; pad.aim(0f, 10f); pad.zoom = 1.15f } } }
    knob(R.drawable.ic_parts, "Desarmarlo") { if (tab != 2) { open = !open; pad.explode = if (open) 1f else 0f; if (open) { pad.idle = false; behind = false; pad.aim(-38f, 20f) } } }
    knob(R.drawable.ic_camera, "Guardar una foto") { val f = pad.snap(); f.fade = 1f; PadGl.photo(f, 2000, 1450) { b -> if (b == null) Toast.makeText(this, "No se pudo tomar la foto", Toast.LENGTH_SHORT).show() else savePicture(b, "Mi control ${java.text.SimpleDateFormat("yyyy-MM-dd HH-mm-ss", java.util.Locale.US).format(java.util.Date())}") } }
    stage.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)); (pad.layoutParams as FrameLayout.LayoutParams).bottomMargin = k.dp(44); (box.layoutParams as FrameLayout.LayoutParams).bottomMargin = k.dp(44)
    fun wear(s: PadSkin) { Prefs.skin = s.line; pad.skin = null; draft = null; pad.wake(); box.invalidate() }
    fun model() = pad.kind ?: Pad.kind

    // ---- Calcomanías: se arrastran sobre el control, y con dos dedos se agrandan y se giran.
    var gone: List<Sticker>? = null
    fun setArt(l: List<Sticker>, pick: Int = held) { held = pick.coerceAtMost(l.size - 1); wear(PadSkin.now.copy(art = l)) }
    fun change(f: (Sticker) -> Sticker, live: Boolean = false) { val s = draft ?: PadSkin.now; val o = s.art.getOrNull(held) ?: return; val n = s.copy(art = s.art.toMutableList().also { it[held] = f(o) }); if (live) { draft = n; pad.skin = n; box.invalidate() } else wear(n) }
    fun paste(s: Sticker) { val l = PadSkin.now.art; if (l.size >= Sticker.MOST) { Toast.makeText(this, "Ya van ${Sticker.MOST} calcomanías, quita una para poner otra", Toast.LENGTH_SHORT).show(); return }; setArt(l + s.copy(back = behind, y = if (behind) 130f else s.y), l.size); fill() }
    var px = 0f; var py = 0f; var sx = 0f; var sy = 0f; var span = 0f; var ang = 0f; var still = true; var grabbed = false
    val touch: (MotionEvent) -> Boolean = { e ->
        val l = PadSkin.now.art; val a = pad.project(200f, 140f, behind); val u = kotlin.math.abs(pad.project(250f, 140f, behind).x - a.x) / 50f
        fun cx() = (0 until e.pointerCount).sumOf { e.getX(it).toDouble() }.toFloat() / e.pointerCount
        fun cy() = (0 until e.pointerCount).sumOf { e.getY(it).toDouble() }.toFloat() / e.pointerCount
        fun two() { if (e.pointerCount > 1) { val dx = e.getX(1) - e.getX(0); val dy = e.getY(1) - e.getY(0); span = kotlin.math.hypot(dx, dy); ang = Math.toDegrees(kotlin.math.atan2(dy, dx).toDouble()).toFloat() } }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pad.parent.requestDisallowInterceptTouchEvent(true); px = e.x; py = e.y; sx = px; sy = py; still = true
                // La de encima que esté bajo el dedo; si ya hay una escogida, se queda con ella aunque el dedo caiga cerca.
                val hit = l.indices.reversed().firstOrNull { i -> val s = l[i]; if (s.back != behind) false else { val m = pad.project(s.x, s.y, behind); val (w, h) = com.lalocf.padcursor.gl.StickerArt.measure(this, s); val r = Math.toRadians(-s.turn.toDouble()); val x = (e.x - m.x) * cos(r) - (e.y - m.y) * sin(r); val y = (e.x - m.x) * sin(r) + (e.y - m.y) * cos(r); kotlin.math.abs(x) < w * u / 2 + k.dp(8) && kotlin.math.abs(y) < h * u / 2 + k.dp(8) } }
                grabbed = hit != null || held in l.indices; if (hit != null && hit != held) { held = hit; box.invalidate(); fill() } }
            MotionEvent.ACTION_POINTER_DOWN -> { px = cx(); py = cy(); two() }
            MotionEvent.ACTION_MOVE -> if (grabbed) { val x = cx(); val y = cy(); if (still && kotlin.math.hypot(x - sx, y - sy) > k.dp(5) || e.pointerCount > 1) still = false
                if (!still) { val os = span; val oa = ang; two(); val big = if (e.pointerCount > 1 && os > 0f) span / os else 1f; val spin = if (e.pointerCount > 1) ((ang - oa + 540f) % 360f - 180f) else 0f; change({ it.copy(x = (it.x + (x - px) / u).coerceIn(10f, 390f), y = (it.y + (y - py) / u).coerceIn(5f, 285f), size = (it.size * big).coerceIn(14f, 380f), turn = (it.turn + spin + 540f) % 360f - 180f) }, true); px = x; py = y } }
            MotionEvent.ACTION_POINTER_UP -> { val i = if (e.actionIndex == 0) 1 else 0; px = e.getX(i); py = e.getY(i); span = 0f }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { val was = draft; if (was != null) { wear(was); fill() } else if (still && grabbed.not()) { held = -1; fill() }; span = 0f }
        }; true
    }
    fun stickers(add: (View, Int) -> Unit) {
        pad.idle = false; pad.explode = 0f; open = false; pad.turns = false; pad.grab = touch; pad.zoom = 1.3f; pad.aim(if (behind) 180f else 0f, 0f); box.visibility = View.VISIBLE;
        add(k.choices(listOf(false, true), behind, { if (it) "Atrás" else "Frente" }) { behind = it; held = -1; fill() }, 16)
        add(Flow(this, k.dp(8)).apply {
            addView(k.button("Figura", R.drawable.ic_star) { val b = behind; shapeSheet { v -> studioAdd = Sticker(Sticker.ICON, v, b, color = 0xFFFFD02E.toInt()); studio(2, model) } })
            addView(k.button("Foto", R.drawable.ic_image) { val b = behind; photoBack = { u -> cutSheet(u) { v -> studioAdd = Sticker(Sticker.PHOTO, v, b, size = 90f); studio(2, model) } }; @Suppress("DEPRECATION") runCatching { startActivityForResult(android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("image/*"), 24) }.onFailure { Toast.makeText(this@studio, "Este equipo no tiene con qué elegir fotos", Toast.LENGTH_SHORT).show() } })
            addView(k.button("Texto", R.drawable.ic_text) { paste(Sticker(Sticker.TEXT, "LALO", size = 110f, color = 0xFFF4F6FC.toInt())) }) }, 14)
        val l = PadSkin.now.art; val s = l.getOrNull(held)
        if (s == null || s.back != behind) { add(k.note(if (l.none { it.back == behind }) "Pega figuras, tus fotos o tu nombre. Se acomodan con el dedo directo sobre el control." else "Toca una sobre el control para moverla. Con dos dedos la agrandas y la giras."), 12) }
        else add(k.panel(*listOfNotNull<View>(
            if (s.kind == Sticker.TEXT) field("Texto", s.value) { v -> val t = v.trim().take(24); if (t.isNotEmpty()) change({ it.copy(value = t) }) } else null,
            k.slider("Tamaño", 14f, 380f, s.size, { "${it.toInt()}" }) { v -> change({ it.copy(size = v) }) }, k.slider("Giro", -180f, 180f, s.turn, { "${it.toInt()}°" }) { v -> change({ it.copy(turn = v) }) },
            if (s.kind != Sticker.PHOTO) k.padded(k.col(k.text("Color", 16.5, face = Fonts.medium)).apply { addView(k.swatches(STUDIO_COLORS, s.color) { c -> change({ it.copy(color = c) }); fill() }, k.lp(top = 12)); addView(HueBar(this@studio, pal, s.color, true) { c, _ -> change({ it.copy(color = c) }) }, k.lp(top = 12)) }) else null,
            k.toggle("Orilla de calcomanía", null, s.edge) { v -> change({ it.copy(edge = v) }) }, k.toggle("Voltearla como espejo", null, s.flip) { v -> change({ it.copy(flip = v) }) },
            k.link("Poner otra igual", null, R.drawable.ic_copy) { paste(s.copy(x = (s.x + 30f).coerceAtMost(380f), y = (s.y + 20f).coerceAtMost(270f))) },
            k.link("Otra igual del lado contrario", "A la misma altura, como reflejo.", R.drawable.ic_swap) { paste(s.copy(x = 400f - s.x, turn = -s.turn, flip = !s.flip && s.kind != Sticker.TEXT)) },
            if (held < l.size - 1) k.link("Traer al frente", null, R.drawable.ic_layers) { setArt(l - s + s, l.size - 1); fill() } else null,
            k.link("Quitarla", null, R.drawable.ic_trash) { gone = l; setArt(l.filterIndexed { i, _ -> i != held }, -1); fill() }).toTypedArray()), 14)
        if (l.isNotEmpty() && s == null) add(k.panel(k.link("Quitar todas", "Son ${l.size}, contando las de atrás.", R.drawable.ic_trash) { gone = l; setArt(emptyList(), -1); fill() }), 14)
        gone?.let { g -> if (s == null && l.size < g.size) add(k.panel(k.link(if (g.size - l.size == 1) "Regresar la que quité" else "Regresar las que quité", null, R.drawable.ic_undo) { gone = null; setArt(g, -1); fill() }), 14) }
    }

    fill = {
        body.removeAllViews(); val skin = PadSkin.now
        fun add(v: View, top: Int = 16) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
        if (tab != 2) { held = -1; pad.grab = null; pad.turns = true; box.visibility = View.GONE }
        add(k.tabs(listOf(0, 1, 2, 3), tab, { listOf("Listos", "Por partes", "Pegar", "Otros")[it] }, { listOf(R.drawable.ic_palette, R.drawable.ic_edit, R.drawable.ic_sticker, R.drawable.ic_devices)[it] }) { if (tab == 2 && it != 2) { pad.zoom = 1.15f; behind = false; pad.aim(0f, 10f) }; tab = it; if (it != 3) pad.kind = null; fill() })
        fun tile(n: String, s: PadSkin, on: Boolean, yaw: Float = -14f, pitch: Float = 10f, hold: (() -> Unit)? = null, go: () -> Unit) = k.col().apply { gravity = Gravity.CENTER_HORIZONTAL; background = k.pressable(k.shape(pal.panel, 20), 20); setPadding(0, 0, 0, k.dp(10)); isClickable = true; isFocusable = true; contentDescription = n; setOnClickListener { go() }; if (hold != null) setOnLongClickListener { hold(); true }
            addView(SkinShot(this@studio, pal, s, on, model(), yaw, pitch), LinearLayout.LayoutParams(-1, k.dp(82))); addView(k.ellipsized(k.text(n, 13, face = Fonts.medium)).apply { gravity = Gravity.CENTER; setPadding(k.dp(3), 0, k.dp(3), 0) }, k.lp()) }
        when (tab) {
            0 -> {
                val mine = PadSkin.mine; val names = PadSkin.families.map { it.first } + "Míos"; add(k.choices(names.indices.toList(), family, { names[it] }) { family = it; fill() })
                if (family < PadSkin.families.size) add(Grid(this, k.dp(98), k.dp(8), 7).apply { PadSkin.families[family].second.forEach { (n, s) -> addView(tile(n, s, s.same(skin)) { wear(s.copy(art = PadSkin.now.art)); fill() }) } }, 14)
                else { if (mine.isEmpty()) add(k.note("Aquí quedan los diseños que guardes, con todo y calcomanías."), 14) else add(Grid(this, k.dp(98), k.dp(8), 7).apply { mine.forEach { (n, s) -> addView(tile(n, s, s == skin, hold = { PadSkin.mine = mine.filter { it.first != n }; fill() }) { wear(s); fill() }) } }, 14)
                    var name = "Mi diseño ${mine.size + 1}"; add(k.panel(field("Nombre", name) { name = it }, k.link("Guardar el que traigo puesto", if (mine.isEmpty()) null else "Para borrar uno, déjalo presionado.", R.drawable.ic_add) { val n = name.trim().take(24).ifEmpty { "Mi diseño" }; PadSkin.mine = mine.filter { it.first != n } + (n to PadSkin.now); fill() })) }
                add(k.panel(k.pick("Los colores", Motion.values().toList(), skin.motion, { it.title }, when (skin.motion) { Motion.STILL -> null; Motion.FLOW -> "Los degradados y dibujos avanzan despacio. Gasta un poco más mientras se ve."; else -> "Todos los colores van cambiando. El blanco, el gris y el negro se quedan igual." }) { wear(PadSkin.now.copy(motion = it)); fill() }))
            }
            1 -> {
                add(k.choices(Zone.values().toList(), zone, { it.title }) { zone = it; if (it == Zone.BACK || it == Zone.GRIP) { pad.idle = false; behind = true; pad.aim(180f, 8f) } else if (it == Zone.TRIGGERS) { pad.idle = false; pad.aim(0f, 62f); behind = false } else if (behind) { behind = false; pad.aim(0f, 10f) }; fill() })
                fun put(c: Int = PadSkin.now.color(zone), f: Finish = PadSkin.now.finish(zone), b: Int = PadSkin.now.second(zone), o: Coat = PadSkin.now.coat(zone)) { wear(PadSkin.now.with(zone, c, f, b, o)) }
                val fits = Finish.values().filter { !it.see || zone.ordinal < 4 }; val low = zone.title.lowercase(); val yaw = if (zone == Zone.BACK || zone == Zone.GRIP) 170f else -14f; val tilt = if (zone == Zone.TRIGGERS) 58f else 10f; val bare = skin.copy(art = emptyList(), motion = Motion.STILL)
                add(k.text("De qué está hecho", 17, face = Fonts.bold)); add(Grid(this, k.dp(98), k.dp(8), 7).apply { fits.forEach { f -> addView(tile(f.title, bare.with(zone, f = f), f == skin.finish(zone), yaw, tilt) { put(f = f); fill() }) } }, 10)
                fun colors(t: String, c: Int, set: (Int) -> Unit) = k.padded(k.col(k.text(t, 16.5, face = Fonts.medium)).apply { addView(k.swatches(STUDIO_COLORS, c) { set(it); fill() }, k.lp(top = 12)); addView(HueBar(this@studio, pal, c, true) { v, up -> set(v); if (up) fill() }, k.lp(top = 12)) })
                add(k.panel(colors(if (skin.two(zone)) "Primer color" else "Color", skin.color(zone)) { put(c = it) }, *(if (skin.two(zone)) arrayOf<View>(colors("Segundo color", skin.second(zone)) { put(b = it) }, k.link("Cambiar uno por otro", null, R.drawable.ic_swap) { val s = PadSkin.now; put(c = s.second(zone), b = s.color(zone)); fill() }) else emptyArray())))
                if (zone.ordinal < 4) { add(k.text("Cómo va pintado", 17, face = Fonts.bold), 22); val b = if (skin.second(zone) == skin.color(zone)) mate(skin.color(zone)) else skin.second(zone); add(Grid(this, k.dp(98), k.dp(8), 7).apply { Coat.values().forEach { o -> addView(tile(o.title, bare.with(zone, b = b, k = o), o == skin.coat(zone), yaw, tilt) { put(b = b, o = o); fill() }) } }, 10) }
                add(k.panel(k.toggle("Letras de colores", "Los botones llevan el color de su familia. Apagado, todas van del mismo tono.", skin.inked) { wear(PadSkin.now.copy(inked = it)) },
                    k.link("Igual en todo el control", "Pone lo de $low en toda la carcasa.", R.drawable.ic_palette) { val s = PadSkin.now; var n = s; for (z in listOf(Zone.FRONT, Zone.BACK, Zone.GRIP, Zone.TRIGGERS)) n = n.with(z, s.color(zone), if (zone.ordinal < 4) s.finish(zone) else s.finish(z), s.second(zone), s.coat(zone)); wear(n); fill() },
                    k.link("Sorpréndeme", "Una combinación al azar; puedes picarle las veces que quieras.", R.drawable.ic_spin) { wear(luck().copy(art = PadSkin.now.art)); fill() }))
            }
            2 -> stickers { v, t -> add(v, t) }
            else -> {
                add(k.note("Para verlos de cerca con tus colores. En la app siempre sale el que tengas conectado."))
                add(k.choices(listOf(PadKind.XBOX, PadKind.PS3, PadKind.PS4, PadKind.PS5, PadKind.SWITCH, PadKind.STADIA), pad.kind ?: Pad.kind, { it.title }) { pad.kind = it })
                add(k.panel(k.link("Ponerlo de fondo de pantalla", "Vivo: se mueve con tu control.", R.drawable.ic_wall) { closeSheet(false); tool(Tool.WALL) }))
            }
        }
        if (tab < 2) {
            add(k.text("Al conectarlo", 17, face = Fonts.bold), 22)
            add(k.panel(k.toggle("Entrada animada", "Llega tu control con su luz, su nombre y su batería.", Prefs.entrance) { Prefs.entrance = it }, k.toggle("También dentro de un juego", "Apagado, ahí solo sale un aviso chico.", Prefs.entranceGame) { Prefs.entranceGame = it }, k.link("Verla ahora", null, R.drawable.ic_play) { com.lalocf.padcursor.service.PadService.instance?.let { s -> s.stage?.arrive(com.lalocf.padcursor.core.PerPad.nameOf(Pad.device) ?: Pad.kind.title) } ?: Toast.makeText(this, "Activa PadCursor primero", Toast.LENGTH_SHORT).show() }), 10)
            add(k.panel(k.toggle("Dibujo en 3D en toda la app", "Apagado se usa el dibujo plano de antes, que gasta menos.", Prefs.pad3d) { Prefs.pad3d = it }))
            add(k.note("Gíralo con un dedo, acércalo con dos. Lo que presionas en tu control se mueve aquí."), 12)
        }
    }
    val extra = studioAdd; studioAdd = null; if (extra != null) behind = extra.back; fill(); openSheet("Tu control en 3D", body, stage); onSheetClosed = { if (isDestroyed.not()) root().post { show(tabNow()) } }; if (extra != null) paste(extra)
}
/** La figura o foto que se acaba de escoger y falta pegar. */
private var studioAdd: Sticker? = null

/** Un color que se lleva bien con otro. */
private fun mate(c: Int): Int { val v = FloatArray(3); android.graphics.Color.colorToHSV(c, v); return if (v[1] < 0.15f) (if (v[2] > 0.5f) 0xFF2B3A86.toInt() else 0xFF35C2FF.toInt()) else android.graphics.Color.HSVToColor(floatArrayOf((v[0] + 150f) % 360f, v[1], maxOf(v[2], 0.6f))) }
private fun luck(): PadSkin {
    val r = java.util.Random(); val h = r.nextFloat() * 360f; fun c(a: Float, s: Float, v: Float) = android.graphics.Color.HSVToColor(floatArrayOf((a + 360f) % 360f, s, v))
    val far = listOf(30f, 60f, 150f, 180f, 210f)[r.nextInt(5)]; val dark = r.nextInt(3) == 0; val a = if (dark) c(h, 0.35f, 0.14f) else c(h, 0.55f + r.nextFloat() * 0.4f, 0.75f + r.nextFloat() * 0.25f); val b = c(h + far, 0.6f + r.nextFloat() * 0.4f, 0.8f + r.nextFloat() * 0.2f); val coat = if (r.nextInt(3) == 0) Coat.SOLID else Coat.values()[1 + r.nextInt(Coat.values().size - 1)]
    val f = listOf(Finish.MATTE, Finish.GLOSS, Finish.GLOSS, Finish.PEARL, Finish.CLEAR, Finish.METAL, Finish.SPARK, Finish.SHIFT, Finish.MIST, Finish.CHROME)[r.nextInt(10)]; val sticks = c(h + far, 0.4f, 0.28f); val keys = if (r.nextBoolean()) b else if (dark) -1 else c(h, 0.08f, 0.98f)
    return PadSkin(listOf(a, a, a, if (r.nextInt(3) == 0) b else a, keys, sticks), listOf(f, f, f, f, Finish.GLOSS, Finish.MATTE), true, listOf(b, b, b, if (coat == Coat.SOLID) b else a, b, sticks), List(3) { coat } + (if (r.nextBoolean()) coat else Coat.SOLID) + Coat.SOLID + Coat.SOLID)
}
private fun MainActivity.shapeSheet(got: (String) -> Unit) {
    val k = kit; val body = k.col().apply { setPadding(0, 0, 0, k.dp(12)) }; var done = false
    body.addView(Grid(this, k.dp(84), k.dp(8), 9).apply { com.lalocf.padcursor.gl.StickerArt.shapes.forEach { (id, n, ic) -> addView(k.col().apply { gravity = Gravity.CENTER_HORIZONTAL; background = k.pressable(k.shape(pal.panel, 20), 20); setPadding(0, k.dp(16), 0, k.dp(12)); isClickable = true; isFocusable = true; contentDescription = n; setOnClickListener { if (!done) { done = true; got(id) } }; addView(k.icon(ic, pal.accentText, 34)); addView(k.text(n, 13, face = Fonts.medium).apply { gravity = Gravity.CENTER }, k.lp(top = 8)) }) } }, k.lp()); openSheet("Escoge una figura", body); onSheetClosed = { if (!done) root().post { studio(2) } }
}
/** La foto entera o sin su fondo. */
private fun MainActivity.cutSheet(u: android.net.Uri, got: (String) -> Unit) {
    val k = kit; val body = k.col().apply { setPadding(0, 0, 0, k.dp(12)) }; val view = android.widget.ImageView(this).apply { scaleType = android.widget.ImageView.ScaleType.FIT_CENTER; contentDescription = "Cómo va a quedar" }; var name: String? = null; var done = false; val say = k.note("")
    fun make(cut: Boolean) { say.text = "Preparando…"; Thread { val n = com.lalocf.padcursor.gl.StickerArt.save(this, u, cut); runOnUiThread { name = n; if (n == null) say.text = "No se pudo abrir esa foto. Prueba con otra." else { say.text = "Quitar el fondo sirve cuando es de un solo color, como un logo o un dibujo."; view.setImageBitmap(com.lalocf.padcursor.gl.StickerArt.one(this, Sticker(Sticker.PHOTO, n))) } } }.start() }
    body.addView(FrameLayout(this).apply { background = k.shape(pal.panel, 26); addView(view, FrameLayout.LayoutParams(-1, k.dp(230)).apply { setMargins(k.dp(18), k.dp(18), k.dp(18), k.dp(18)) }) }, k.lp()); body.addView(k.panel(k.toggle("Quitar el fondo", null, false) { make(it) }), k.lp(top = 14)); body.addView(say, k.lp(top = 8))
    body.addView(FrameLayout(this).apply { addView(k.button("Pegarla en mi control", R.drawable.ic_sticker, Kit.Btn.MAIN) { val n = name; if (n != null && !done) { done = true; got(n) } }, FrameLayout.LayoutParams(-2, -2)) }, k.lp(top = 14)); make(false); openSheet("Tu foto", body); onSheetClosed = { if (!done) root().post { studio(2) } }
}
/** La foto que se acaba de escoger. */
fun MainActivity.gotPhoto(u: android.net.Uri) { val f = photoBack; photoBack = null; f?.invoke(u) }
