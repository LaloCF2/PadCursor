package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.SystemClock
import android.provider.MediaStore
import android.text.TextPaint
import android.text.TextUtils
import android.util.Size
import android.view.MotionEvent
import android.view.View
import com.lalocf.padcursor.core.Memories
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Stats
import com.lalocf.padcursor.overlay.GlyphPainter
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot

/** La ficha de un juego: cuánto lo has jugado, tu semana y tus capturas. */
@SuppressLint("ViewConstructor")
class GamePage(private val a: Console, val g: Console.Game) : View(a) {
    private val pal = Pal(true, Prefs.color, Prefs.backdrop); private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG); private val path = Path(); private val r = RectF(); private val u get() = minOf(width, height).coerceAtLeast(1) / 1080f; private val tall get() = height > width * 1.05f
    private var sl = 0; private var st = 0; private var sr = 0; private var sb = 0; fun safe(l: Int, t: Int, r: Int, b: Int) { sl = l; st = t; sr = r; sb = b; invalidate() }
    private val born = SystemClock.uptimeMillis(); private var last = 0L; private var out = false; private var k = 0f; private var at = 0; private var pos = 0f; private var big = false; private var bigK = 0f; private var full: Bitmap? = null; private var fullOf: Uri? = null
    private var shots: List<Uri>? = null; private val small = HashMap<Uri, Bitmap>(); private val ops = java.util.concurrent.Executors.newSingleThreadExecutor(); private val week = Stats.weekIn(g.pkg); private val known = Memories.of(g.pkg).count { it.learned }
    private val allowed get() = context.checkSelfPermission(android.Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED || context.checkSelfPermission("android.permission.READ_MEDIA_VISUAL_USER_SELECTED") == PackageManager.PERMISSION_GRANTED
    init { contentDescription = "Ficha de ${g.name}"; if (allowed) find() }
    /** Ya se puede, o no, ver las fotos. */
    fun asked() { if (allowed) find(); invalidate() }

    // ---- Capturas: por el nombre, como las guarda Samsung, o por la hora en que se tomaron jugando.
    private fun find() = ops.execute {
        val l = runCatching { val o = ArrayList<Pair<Long, Uri>>(); val want = tidy(g.name)
            context.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.DATE_ADDED), "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? OR ${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?", arrayOf("%creenshot%", "%creenshot%"), "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use { c ->
                while (c.moveToNext() && o.size < 60) { val name = c.getString(1).orEmpty(); val t = c.getLong(2); val tail = tidy(name.substringBeforeLast('.').substringAfterLast('_')); if (want.length > 1 && (tail == want || tidy(name).endsWith(want)) || Stats.playing(t * 1000L) == g.pkg) o.add(t to ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(0))) } }
            o.map { it.second } }.getOrDefault(emptyList()); post { shots = l; at = 0; invalidate() }
        for (i in l.take(30)) runCatching { context.contentResolver.loadThumbnail(i, Size(480, 480), null) }.getOrNull()?.let { b -> post { small[i] = b; invalidate() } }
    }
    private fun tidy(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).filter { it.isLetterOrDigit() }
    private fun load(i: Uri) { if (fullOf == i) return; fullOf = i; full = null; ops.execute { val b = runCatching { android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(context.contentResolver, i)) { d, n, _ -> d.setTargetSampleSize(maxOf(1, maxOf(n.size.width, n.size.height) / 2400)); d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE } }.getOrNull(); post { if (fullOf == i) { full = b; invalidate() } } } }

    fun step(x: Int) { val l = shots ?: return; if (x == 0 || l.isEmpty()) return; val n = (at + x).coerceIn(0, l.size - 1); if (n == at) { a.feel(Fx.S.BACK, 0.25f, 0.8f); return }; at = n; a.feel(Fx.S.SLIDE, 0.5f); a.tap(); if (big) load(l[at]); invalidate() }
    fun press(b: PadButton) { val l = shots
        when (b) {
            PadButton.B, PadButton.SELECT -> if (big) { big = false; a.feel(Fx.S.BACK, 0.5f); invalidate() } else leave()
            PadButton.A -> if (big) { big = false; invalidate() } else a.launch(g).also { leave() }
            PadButton.X -> if (!allowed) a.askPhotos() else if (!l.isNullOrEmpty()) { big = !big; if (big) load(l[at]); a.feel(Fx.S.OPEN, 0.4f, 1.3f); invalidate() }
            PadButton.LB -> step(-1); PadButton.RB -> step(1); else -> {}
        } }
    private fun leave() { if (out) return; out = true; a.feel(Fx.S.BACK, 0.5f); invalidate() }
    override fun onDetachedFromWindow() { ops.shutdownNow(); super.onDetachedFromWindow() }

    private val hits = ArrayList<Pair<RectF, () -> Unit>>(); private var px = 0f; private var py = 0f; private var from = 0f; private var drag = false
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean { when (e.actionMasked) {
        MotionEvent.ACTION_DOWN -> { px = e.x; py = e.y; from = pos; drag = false }
        MotionEvent.ACTION_MOVE -> { val n = shots?.size ?: 0; if (n > 1 && (drag || abs(e.x - px) > 24 * u)) { drag = true; pos = (from - (e.x - px) / (if (big) width * 0.7f else 330f * u)).coerceIn(-0.3f, n - 0.7f); val w = Math.round(pos).coerceIn(0, n - 1); if (w != at) { at = w; if (big) load(shots!![at]) }; invalidate() } }
        MotionEvent.ACTION_UP -> { if (!drag && hypot(e.x - px, e.y - py) < 40 * u) { if (big) { big = false } else hits.firstOrNull { it.first.contains(e.x, e.y) }?.second?.invoke() ?: if (e.y < 0) Unit else Unit; performClick() }; drag = false; invalidate() }
        MotionEvent.ACTION_CANCEL -> drag = false }; return true }
    override fun performClick(): Boolean { super.performClick(); return true }

    private fun near(v: Float, to: Float, s: Float, dt: Float): Float { val n = v + (to - v) * (1f - exp(-s * dt)); return if (abs(n - to) < 0.002f) to else n }
    private fun time(m: Float) = if (m < 1f) "0 min" else if (m < 60) "${m.toInt()} min" else "${(m / 60).toInt()} h" + (if (m % 60 >= 1) " ${(m % 60).toInt()} min" else "")
    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis(); val dt = if (last == 0L) 0.016f else ((now - last) / 1000f).coerceIn(0.001f, 0.05f); last = now; k = near(k, if (out) 0f else 1f, 13f, dt); bigK = near(bigK, if (big) 1f else 0f, 14f, dt); if (!drag) pos = near(pos, at.toFloat(), 15f, dt); if (out && k == 0f) { post { a.closePage() }; return }
        val w = width.toFloat(); val h = height.toFloat(); val al = k; hits.clear(); val cov = a.covers.of(g.pkg); val ca = cov?.a ?: pal.accent; val cb = cov?.b ?: pal.deep; val rise = (1f - k) * 60f * u
        p.style = Paint.Style.FILL; p.color = withAlpha(0xFF070A1C.toInt(), al); c.drawRect(0f, 0f, w, h, p); p.shader = RadialGradient(w * 0.1f, h * 0.1f, maxOf(w, h) * 0.8f, intArrayOf(withAlpha(ca, 0.55f * al), withAlpha(ca, 0.18f * al), 0), null, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w, h, p); p.shader = RadialGradient(w * 0.95f, h, maxOf(w, h) * 0.6f, intArrayOf(withAlpha(cb, 0.45f * al), 0), null, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w, h, p); p.shader = null
        val m = 64f * u; val x0 = sl + m; val x1 = w - sr - m; val foot = h - sb - 56f * u; val ch = if (tall) w * 0.44f else 400f * u; val cw = ch * 0.75f; val y0 = st + (if (tall) 110f else 60f) * u + rise
        // Portada
        r.set(x0, y0, x0 + cw, y0 + ch); path.rewind(); path.addRoundRect(r, 34 * u, 34 * u, Path.Direction.CW); c.save(); c.clipPath(path); p.alpha = (al * 255).toInt()
        if (cov?.photo != null) c.drawBitmap(cov.photo, null, r, p) else { p.shader = LinearGradient(0f, r.top, 0f, r.bottom, withAlpha(mix(ca, -1, 0.1f), al), withAlpha(mix(cb, 0xFF000000.toInt(), 0.25f), al), Shader.TileMode.CLAMP); c.drawRect(r, p); p.shader = null; p.alpha = (al * 255).toInt(); cov?.back?.let { val z = ch * 0.78f; c.drawBitmap(it, null, RectF(r.centerX() - z, r.centerY() - z, r.centerX() + z, r.centerY() + z), p) }; cov?.front?.let { val z = if (cov.back != null) cw * 0.72f else cw * 0.33f; c.drawBitmap(it, null, RectF(r.centerX() - z, r.centerY() - z, r.centerX() + z, r.centerY() + z), p) } }; p.alpha = 255; c.restore()
        // Nombre y números
        val tx = x0 + cw + 56f * u; val tw = x1 - tx; tp.textAlign = Paint.Align.LEFT; tp.typeface = Fonts.head; tp.textSize = 68f * u; tp.color = withAlpha(-1, al); val s = TextUtils.ellipsize(g.name, tp, tw, TextUtils.TruncateAt.END); c.drawText(s, 0, s.length, tx, y0 + 62f * u, tp)
        val facts = listOf("En total" to time(Stats.minutesIn(g.pkg)), "Esta semana" to time(week.sumOf { it.second.toDouble() }.toFloat()), "Lo que se aprendió" to if (known == 1) "1 sonido" else "$known sonidos")
        if (tall) facts.forEachIndexed { i, (t, v) -> val y = y0 + (128f + i * 92f) * u; tp.typeface = Fonts.medium; tp.textSize = 30f * u; tp.color = withAlpha(-1, 0.66f * al); c.drawText(t, tx, y, tp); tp.typeface = Fonts.bold; tp.textSize = 42f * u; tp.color = withAlpha(-1, al); c.drawText(v, tx, y + 44f * u, tp) }
        else { var x = tx; facts.forEach { (t, v) -> tp.typeface = Fonts.medium; tp.textSize = 29f * u; tp.color = withAlpha(-1, 0.66f * al); c.drawText(t, x, y0 + 122f * u, tp); val a1 = tp.measureText(t); tp.typeface = Fonts.bold; tp.textSize = 42f * u; tp.color = withAlpha(-1, al); c.drawText(v, x, y0 + 170f * u, tp); x += maxOf(a1, tp.measureText(v)) + 58f * u } }
        // Tu semana
        val bx0 = if (tall) x0 else tx; val bTop = if (tall) y0 + ch + 90f * u else y0 + 250f * u; val bBase = if (tall) bTop + 330f * u else y0 + ch - 34f * u; val n = week.size; val step = ((x1 - bx0) / n).coerceAtMost(132f * u); val bw = step * 0.46f; val top = week.maxOf { it.second }.coerceAtLeast(20f); val grow = ((now - born - 120) / 520f).coerceIn(0f, 1f).let { 1f - (1f - it) * (1f - it) * (1f - it) }
        week.forEachIndexed { i, (d, v) -> val x = bx0 + step * i + bw / 2; val hh = (bBase - bTop) * (v / top) * grow; p.color = withAlpha(-1, 0.12f * al); c.drawRoundRect(x - bw / 2, bBase - 8 * u, x + bw / 2, bBase, 4 * u, 4 * u, p); if (v >= 0.5f) { p.color = withAlpha(if (i == n - 1) -1 else mix(ca, -1, 0.35f), al); val ry = minOf(14 * u, hh / 2); c.drawRoundRect(x - bw / 2, bBase - hh.coerceAtLeast(10 * u), x + bw / 2, bBase, ry, ry, p); tp.textAlign = Paint.Align.CENTER; tp.typeface = Fonts.bold; tp.textSize = 25f * u; tp.color = withAlpha(-1, 0.9f * al * grow); c.drawText(if (v < 60) "${v.toInt().coerceAtLeast(1)} min" else "%.1f h".format(v / 60), x, bBase - hh.coerceAtLeast(10 * u) - 12 * u, tp) }
            tp.textAlign = Paint.Align.CENTER; tp.typeface = Fonts.medium; tp.textSize = 27f * u; tp.color = withAlpha(-1, (if (i == n - 1) 1f else 0.6f) * al); c.drawText(if (i == n - 1) "Hoy" else DAYS[d.dayOfWeek.value - 1], x, bBase + 36f * u, tp) }; tp.textAlign = Paint.Align.LEFT
        if (week.all { it.second < 0.5f }) { tp.typeface = Fonts.medium; tp.textSize = 31f * u; tp.color = withAlpha(-1, 0.6f * al); c.drawText("Esta semana todavía no lo juegas.", bx0, (bTop + bBase) / 2, tp) }
        // Capturas
        val l = shots; val cy = (if (tall) bBase + 130f * u else y0 + ch + 84f * u); tp.typeface = Fonts.bold; tp.textSize = 36f * u; tp.color = withAlpha(-1, al); c.drawText("Tus capturas", x0, cy, tp); val gt = cy + 28f * u; val gh = (foot - 76f * u - gt).coerceAtMost(if (tall) 420f * u else 330f * u).coerceAtLeast(60f * u)
        if (l.isNullOrEmpty()) { tp.typeface = Fonts.medium; tp.textSize = 31f * u; tp.color = withAlpha(-1, 0.7f * al); val t = if (!allowed) "Para verlas aquí, da permiso de fotos con ${Pad.kind.name(PadButton.X)}. Solo se buscan las capturas." else if (l == null) "Buscando…" else "Todavía no hay ninguna de este juego."; var y = gt + 34f * u; for (q in lines(t, x1 - x0)) { c.drawText(q, x0, y, tp); y += 42f * u } }
        else { val gw = gh * 1.6f; val gs = gw + 26f * u; c.save(); c.clipRect(0f, gt - 20 * u, w, gt + gh + 20 * u); val off = (pos * gs).coerceAtMost((l.size * gs - (x1 - x0)).coerceAtLeast(0f)); l.forEachIndexed { i, q -> val x = x0 + i * gs - off; if (x < w && x + gw > 0) { val on = i == at; r.set(x, gt, x + gw, gt + gh); path.rewind(); path.addRoundRect(r, 24 * u, 24 * u, Path.Direction.CW); c.save(); c.clipPath(path); p.color = withAlpha(pal.raised, al); c.drawRect(r, p); small[q]?.let { b -> val z = maxOf(gw / b.width, gh / b.height); p.alpha = (al * (if (on) 255 else 170)).toInt(); c.drawBitmap(b, null, RectF(r.centerX() - b.width * z / 2, r.centerY() - b.height * z / 2, r.centerX() + b.width * z / 2, r.centerY() + b.height * z / 2), p); p.alpha = 255 }; c.restore(); p.style = Paint.Style.STROKE; p.strokeWidth = (if (on) 6f else 2f) * u; p.color = withAlpha(-1, (if (on) 0.95f else 0.16f) * al); c.drawRoundRect(r, 24 * u, 24 * u, p); p.style = Paint.Style.FILL; hits.add(RectF(r) to { if (at == i) press(PadButton.X) else { at = i; a.feel(Fx.S.SLIDE, 0.5f) } }) } }; c.restore() }
        if (bigK > 0.01f) { p.color = withAlpha(0xFF050714.toInt(), 0.96f * bigK); c.drawRect(0f, 0f, w, h, p); val q = l?.getOrNull(at); val b = (if (fullOf == q) full else null) ?: small[q]; if (b != null) { val z = minOf(w / b.width, (h - 110 * u) / b.height) * (0.92f + 0.08f * bigK); val ox = (at - pos) * w * 0.7f; p.alpha = (bigK * 255).toInt(); val my = (h - 110 * u) / 2; c.drawBitmap(b, null, RectF(w / 2 + ox - b.width * z / 2, my - b.height * z / 2, w / 2 + ox + b.width * z / 2, my + b.height * z / 2), p); p.alpha = 255 } }
        // Qué hace cada botón
        val hints = if (big) listOf(PadButton.B to "Cerrar") else listOfNotNull(PadButton.A to "Jugar", if (!allowed) PadButton.X to "Ver mis capturas" else if (!l.isNullOrEmpty()) PadButton.X to "Agrandar" else null, PadButton.B to "Regresar"); var x = x0; val gr = 22f * u; tp.typeface = Fonts.medium; tp.textSize = 31f * u
        for ((b, t) in hints) { val hw = GlyphPainter.half(gr, b); val s0 = x; GlyphPainter.draw(c, x + hw, foot, gr, b, pal); x += hw * 2 + 12f * u; tp.color = withAlpha(-1, 0.86f * al); c.drawText(t, x, foot + 11f * u, tp); x += tp.measureText(t); hits.add(RectF(s0 - 14 * u, foot - 44 * u, x + 14 * u, foot + 44 * u) to { press(b) }); x += 44f * u }
        if (k != (if (out) 0f else 1f) || bigK != (if (big) 1f else 0f) || pos != at.toFloat() || grow < 1f) postInvalidateOnAnimation()
    }
    private fun lines(t: String, w: Float): List<String> { val o = ArrayList<String>(); var s = t; while (s.isNotEmpty()) { var n = tp.breakText(s, true, w, null); if (n < s.length) s.lastIndexOf(' ', n).let { if (it > 0) n = it }; o.add(s.take(n)); s = s.drop(n).trimStart() }; return o }
    private companion object { val DAYS = listOf("Lun", "Mar", "Mié", "Jue", "Vie", "Sáb", "Dom") }
}
