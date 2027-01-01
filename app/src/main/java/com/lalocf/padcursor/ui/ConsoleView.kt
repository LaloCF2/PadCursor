package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import com.lalocf.padcursor.core.Gear
import com.lalocf.padcursor.core.GearType
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Stats
import com.lalocf.padcursor.overlay.GlyphPainter
import java.util.Calendar
import java.util.Date
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Todo lo que se ve en el modo consola, dibujado a mano para que nada se trabe. El juego elegido tiñe la pantalla con sus propios
 * colores y de él salen las mismas ondas que en el resto de la app.
 */
@SuppressLint("ViewConstructor")
class ConsoleView(private val a: Console) : View(a) {
    private val pal = Pal(true, Prefs.color, Prefs.backdrop); private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG); private val path = Path(); private val r = RectF(); private val cam = Camera(); private val mx = Matrix()
    private var sl = 0; private var st = 0; private var sr = 0; private var sb = 0
    fun safe(l: Int, t: Int, r: Int, b: Int) { sl = l; st = t; sr = r; sb = b; invalidate() }
    private val u get() = minOf(width, height).coerceAtLeast(1) / 1080f; private val tall get() = height > width * 1.05f

    /** Juego elegido, y dónde va la fila en este instante. */
    var at = 0; private set; private var pos = 0f; private var bounce = 0f
    /** Telón: 1 todo oscuro, 0 abierto. */
    var curtain = 1f; set(v) { field = v; wantOpen = false; invalidate() }
    private var wantOpen = false; private var openedAt = 0L; private var slide = 0f; private var burstAt = 0L; private var burstDone: (() -> Unit)? = null; private var quiet = 0f; private var wantQuiet = false; private var nameAt = 0L
    private var tx = 0f; private var ty = 0f; private var wantX = 0f; private var wantY = 0f
    private val ca = FloatArray(3) { 0.1f }; private val cb = FloatArray(3) { 0.1f }; private var last = 0L
    fun open() { wantOpen = true; openedAt = SystemClock.uptimeMillis(); invalidate() }
    fun arrive() { invalidate() }
    fun changed() { nameAt = SystemClock.uptimeMillis(); last = 0L; invalidate() }
    fun calm(on: Boolean) { wantQuiet = on; invalidate() }
    fun tilt(x: Float, y: Float) { if (wantX != x || wantY != y) { wantX = x; wantY = y; invalidate() } }
    fun goTo(i: Int, now: Boolean = false) { val n = i.coerceIn(0, (a.list.size - 1).coerceAtLeast(0)); if (n != at || now) nameAt = SystemClock.uptimeMillis(); at = n; if (now) pos = n.toFloat(); invalidate() }
    fun slideIn(d: Int) { slide = d.toFloat(); invalidate() }
    fun burst(then: () -> Unit) { burstAt = SystemClock.uptimeMillis(); burstDone = then; invalidate() }
    fun restore() { burstAt = 0L; burstDone = null; if (curtain > 0f && openedAt != 0L) wantOpen = true; invalidate() }

    // ---- Menú
    private var menu: List<Console.Item> = emptyList(); private var menuTitle = ""; private var mi = 0; private var menuK = 0f; private var mscroll = 0f; var menuOpen = false; private set; private val rows = ArrayList<RectF>()
    fun openMenu(t: String, l: List<Console.Item>, from: Int = 0) { menuTitle = t; menu = l; mi = from.coerceIn(0, l.size - 1); mscroll = mi.toFloat(); menuOpen = true; a.feel(Fx.S.OPEN, 0.35f, 1.35f); a.tap(); invalidate() }
    fun closeMenu() { if (!menuOpen) return; menuOpen = false; a.feel(Fx.S.BACK, 0.5f); invalidate() }

    fun step(x: Int, y: Int) {
        if (curtain > 0.6f) return
        if (menuOpen) { if (y != 0) { mi = (mi + y + menu.size) % menu.size; a.feel(Fx.S.SLIDE, 0.5f); a.tap(0.25f) } else menu[mi].step?.let { it(x); a.feel(Fx.S.TICK, 0.35f); a.tap() }; invalidate(); return }
        if (y < 0) { a.turn(-1); return }; if (y > 0) { a.turn(1); return }; move(x)
    }
    private fun move(d: Int) { val n = (at + d).coerceIn(0, (a.list.size - 1).coerceAtLeast(0)); if (n == at) { bounce = d * 0.18f; a.feel(Fx.S.BACK, 0.25f, 0.8f); a.tap(0.6f); invalidate(); return }; a.feel(Fx.S.SLIDE, 0.55f, 0.94f + 0.12f * ((n % 5) / 4f)); a.tap(); goTo(n) }
    fun press(b: PadButton) {
        if (curtain > 0.6f) return; val g = a.list.getOrNull(at)
        if (menuOpen) { when (b) { PadButton.A -> { val m = menu[mi]; a.tap(0.6f); a.feel(Fx.S.TICK, 0.4f, 1.2f); m.go(); if (m.keep) invalidate() }; PadButton.B, PadButton.START, PadButton.SELECT, PadButton.X -> closeMenu(); else -> {} }; return }
        when (b) {
            PadButton.A -> if (g != null) a.launch(g); PadButton.B -> a.quit(); PadButton.X -> if (g != null) openMenu(g.name, a.gameMenu(g)); PadButton.Y -> a.search(); PadButton.SELECT -> if (g != null) a.page(g); PadButton.START, PadButton.MODE -> openMenu("Modo consola", a.mainMenu())
            PadButton.LB -> a.turn(-1); PadButton.RB -> a.turn(1); PadButton.LT -> if (at > 0) { a.feel(Fx.S.SLIDE, 0.6f, 0.8f); a.tap(); goTo(at - 5) }; PadButton.RT -> if (at < a.list.size - 1) { a.feel(Fx.S.SLIDE, 0.6f, 1.2f); a.tap(); goTo(at + 5) }; PadButton.R3 -> a.rest(true); else -> {}
        }
    }

    // ---- Dedo y ratón
    private var px = 0f; private var py = 0f; private var drag = false; private var dragFrom = 0f
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { if (!a.awake()) { px = -1f; return true }; px = e.x; py = e.y; drag = false; dragFrom = pos }
            MotionEvent.ACTION_MOVE -> if (px >= 0 && !menuOpen) { if (!drag && abs(e.x - px) > 24 * u) drag = true; if (drag) { pos = (dragFrom - (e.x - px) / gap()).coerceIn(-0.4f, a.list.size - 0.6f); val n = Math.round(pos).coerceIn(0, (a.list.size - 1).coerceAtLeast(0)); if (n != at) { at = n; nameAt = SystemClock.uptimeMillis(); a.feel(Fx.S.SLIDE, 0.4f) }; invalidate() } }
            MotionEvent.ACTION_UP -> if (px >= 0) { if (drag) { drag = false; invalidate() } else if (hypot(e.x - px, e.y - py) < 40 * u) click(e.x, e.y); performClick() }
            MotionEvent.ACTION_CANCEL -> drag = false
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
    private val hits = ArrayList<Pair<RectF, () -> Unit>>()
    private fun click(x: Float, y: Float) {
        if (menuOpen) { val i = rows.indexOfFirst { it.contains(x, y) }; if (i >= 0) { mi = i; val m = menu[i]; a.tap(); if (m.title != "Volumen") m.go() else m.step?.invoke(if (x > rows[i].centerX()) 1 else -1); a.feel(Fx.S.TICK, 0.4f); invalidate() } else closeMenu(); return }
        hits.toList().firstOrNull { it.first.contains(x, y) }?.let { it.second(); return }
        val d = Math.round((x - midX()) / gap()); if (abs(y - midY()) < cardH() * 0.6f) { if (d == 0) a.list.getOrNull(at)?.let { a.launch(it) } else goTo(at + d).also { a.feel(Fx.S.SLIDE, 0.5f) } }
    }

    // ---- Medidas
    private fun cardH() = if (tall) width * 0.78f else height * 0.53f; private fun cardW() = cardH() * 0.75f; private fun gap() = cardW() * if (tall) 0.72f else 0.86f; private fun midX() = sl + (width - sl - sr) / 2f; private fun midY() = if (tall) height * 0.43f else height * 0.43f
    private fun ease(t: Float): Float { val x = 1f - t.coerceIn(0f, 1f); return 1f - x * x * x }
    private fun near(v: Float, to: Float, k: Float, dt: Float): Float { val n = v + (to - v) * (1f - exp(-k * dt)); return if (abs(n - to) < 0.0008f) to else n }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis(); val dt = if (last == 0L) 0.016f else ((now - last) / 1000f).coerceIn(0.001f, 0.05f); last = now; val w = width.toFloat(); val h = height.toFloat(); val t = now / 1000f
        if (!drag) pos = near(pos, at.toFloat(), 15f, dt); bounce = near(bounce, 0f, 12f, dt); slide = near(slide, 0f, 10f, dt); quiet = near(quiet, if (wantQuiet) 1f else 0f, 5f, dt); menuK = near(menuK, if (menuOpen) 1f else 0f, 16f, dt); tx = near(tx, wantX, 9f, dt); ty = near(ty, wantY, 9f, dt); if (menuOpen) mscroll = near(mscroll, mi.toFloat(), 16f, dt)
        if (wantOpen) { val n = near(curtain, 0f, 4.5f, dt); wantOpen = n > 0f; val k = wantOpen; curtain = n; wantOpen = k }
        val g = a.list.getOrNull(at); val cov = g?.let { a.covers.of(it.pkg) }; tone(ca, cov?.a ?: pal.accent, dt); tone(cb, cov?.b ?: 0xFF2B3A86.toInt(), dt); hits.clear()
        back(c, w, h, t); val come = if (openedAt == 0L) 0f else ((now - openedAt) / 900f)
        if (curtain < 0.98f && quiet < 0.98f) {
            val fade = (1f - quiet) * (1f - 0.55f * menuK); if (a.list.isEmpty()) { if (a.loaded) empty(c, fade) } else row(c, now, come, fade); head(c, w, come, 1f - quiet); if (g != null) foot(c, g, now, fade, w, h)
        }
        if (quiet > 0.01f) clock(c, w, h)
        if (menuK > 0.01f) panel(c, w, h)
        if (curtain > 0f) { p.shader = null; p.style = Paint.Style.FILL; p.color = withAlpha(0xFF070A1C.toInt(), (curtain * 1.05f).coerceAtMost(1f) * if (wantOpen || openedAt != 0L) curtain else 1f); c.drawRect(0f, 0f, w, h, p) }
        if (burstAt != 0L) blast(c, now, w, h, g)
        // Quieto se dibuja a 30 por segundo, para no calentar; al moverse, a lo que dé la pantalla.
        val moving = drag || pos != at.toFloat() || bounce != 0f || slide != 0f || curtain > 0f || burstAt != 0L || menuK != (if (menuOpen) 1f else 0f) || menuOpen && mscroll != mi.toFloat() || tx != wantX || ty != wantY || quiet != (if (wantQuiet) 1f else 0f) || now - nameAt < 400 || come < 2f
        if (moving) postInvalidateOnAnimation() else postInvalidateDelayed(30)
    }
    private fun tone(o: FloatArray, c: Int, dt: Float) { val k = 1f - exp(-3.2f * dt); o[0] += (Color.red(c) / 255f - o[0]) * k; o[1] += (Color.green(c) / 255f - o[1]) * k; o[2] += (Color.blue(c) / 255f - o[2]) * k }
    private fun rgb(o: FloatArray, al: Float) = Color.argb((al * 255).toInt().coerceIn(0, 255), (o[0] * 255).toInt().coerceIn(0, 255), (o[1] * 255).toInt().coerceIn(0, 255), (o[2] * 255).toInt().coerceIn(0, 255))

    /** Dos luces del color del juego que se pasean despacio, y ondas que salen de la portada. */
    private fun back(c: Canvas, w: Float, h: Float, t: Float) {
        c.drawColor(0xFF070A1C.toInt()); p.style = Paint.Style.FILL; val big = maxOf(w, h)
        fun lamp(x: Float, y: Float, rad: Float, o: FloatArray, al: Float) { p.shader = RadialGradient(x, y, rad, intArrayOf(rgb(o, al), rgb(o, al * 0.42f), rgb(o, 0f)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w, h, p) }
        lamp(w * (0.5f + 0.2f * sin(t * 0.19f)) - tx * w * 0.03f, h * (0.34f + 0.1f * cos(t * 0.23f)), big * 0.62f, ca, 0.62f); lamp(w * (0.16f + 0.1f * cos(t * 0.15f)), h * (0.95f + 0.08f * sin(t * 0.21f)), big * 0.6f, cb, 0.6f); lamp(w * (0.92f + 0.06f * sin(t * 0.13f)), h * (0.1f + 0.1f * sin(t * 0.17f)), big * 0.42f, cb, 0.34f); p.shader = null
        p.style = Paint.Style.STROKE; val cx = midX(); val cy = midY(); for (i in 0 until 5) { val f = (i / 5f + t * 0.035f) % 1f; p.strokeWidth = big * 0.032f * (0.4f + f); p.color = withAlpha(-1, 0.055f * (1f - f) * (f * 5f).coerceAtMost(1f)); c.drawCircle(cx, cy, big * (0.14f + 0.55f * f), p) }
        p.style = Paint.Style.FILL; p.shader = LinearGradient(0f, h * 0.55f, 0f, h, 0, 0xB0050714.toInt(), Shader.TileMode.CLAMP); c.drawRect(0f, h * 0.55f, w, h, p); p.shader = null
    }

    private fun row(c: Canvas, now: Long, come: Float, fade: Float) {
        val n = a.list.size; val reach = if (tall) 2 else 4; val order = (Math.round(pos) - reach..Math.round(pos) + reach).filter { it in 0 until n }.sortedByDescending { abs(it - pos) }
        for (i in order) { val k = ease((come * 1.6f - abs(i - pos) * 0.16f)); if (k > 0.01f) card(c, i, i - pos + bounce * -1f, k, fade, now) }
    }
    private fun card(c: Canvas, i: Int, o: Float, come: Float, fade: Float, now: Long) {
        val g = a.list[i]; val cov = a.covers.of(g.pkg); val d = abs(o); val sel = (1f - d).coerceIn(0f, 1f); val cw = cardW(); val ch = cardH(); val s = (0.70f + 0.30f * ease(sel)) * (1f - 0.035f * (d - 1f).coerceAtLeast(0f)); val out = Math.signum(o) * (d.coerceAtMost(1f) * gap() * 1.06f + (d - 1f).coerceAtLeast(0f) * gap() * 0.74f)
        val cx = midX() + out + slide * width * 0.24f; val cy = midY() + (1f - come) * ch * 0.5f + sin(now / 1300f) * 5f * u * sel; val al = come * fade * (1f - 0.17f * (d - 1f).coerceAtLeast(0f)).coerceIn(0f, 1f) * (1f - abs(slide) * 0.7f); if (al < 0.02f) return
        cam.save(); cam.setLocation(0f, 0f, -14f); cam.rotateY((-o).coerceIn(-1f, 1f) * -24f + tx * 16f * sel); cam.rotateX(-ty * -13f * sel); cam.getMatrix(mx); cam.restore()
        c.save(); c.translate(cx, cy); c.scale(s, s); c.concat(mx); val rad = 34f * u
        // Sombra y borde de luz del elegido.
        if (sel > 0.02f) { p.style = Paint.Style.FILL; p.shader = RadialGradient(0f, ch * 0.1f, ch * 0.78f, intArrayOf(rgb(ca, 0.55f * sel * al), 0), null, Shader.TileMode.CLAMP); c.drawRect(-ch, -ch, ch, ch, p); p.shader = null }
        r.set(-cw / 2, -ch / 2, cw / 2, ch / 2); path.rewind(); path.addRoundRect(r, rad, rad, Path.Direction.CW); c.save(); c.clipPath(path); p.style = Paint.Style.FILL; p.alpha = 255; val ai = (al * 255).toInt()
        val sx = tx * sel * cw * 0.05f - o.coerceIn(-1.5f, 1.5f) * cw * 0.05f; val sy = ty * sel * ch * 0.04f
        if (cov == null) { p.color = withAlpha(pal.raised, al); c.drawRect(r, p) }
        else if (cov.photo != null) { p.alpha = ai; val k = 1.1f; c.drawBitmap(cov.photo, null, RectF(-cw / 2 * k - sx, -ch / 2 * k - sy, cw / 2 * k - sx, ch / 2 * k - sy), p); p.alpha = 255 }
        else {
            p.shader = LinearGradient(0f, -ch / 2, 0f, ch / 2, withAlpha(mix(cov.a, -1, 0.1f), al), withAlpha(mix(cov.b, 0xFF000000.toInt(), 0.25f), al), Shader.TileMode.CLAMP); c.drawRect(r, p); p.shader = null
            p.alpha = ai; cov.back?.let { val z = ch * 0.78f; c.drawBitmap(it, null, RectF(-z - sx * 0.6f, -z - sy * 0.6f, z - sx * 0.6f, z - sy * 0.6f), p) }
            cov.front?.let { val z = if (cov.back != null) cw * 0.72f else cw * 0.33f; c.drawBitmap(it, null, RectF(-z + sx * 1.3f, -z + sy * 1.3f, z + sx * 1.3f, z + sy * 1.3f), p) }; p.alpha = 255
            p.shader = LinearGradient(0f, 0f, 0f, ch / 2, 0, withAlpha(0xFF000000.toInt(), 0.34f * al), Shader.TileMode.CLAMP); c.drawRect(r, p); p.shader = null
        }
        // Brillo que corre al inclinarla, como una tarjeta de colección.
        if (sel > 0.05f) { val q = (now % 5200L) / 5200f; val sh = (if (wantX != 0f || wantY != 0f || abs(tx) > 0.02f) tx * 0.9f - ty * 0.4f else q * 5f - 1.6f) * cw; if (sh in -cw * 1.6f..cw * 1.6f) { p.shader = LinearGradient(sh - cw * 0.34f, -ch * 0.3f, sh + cw * 0.34f, ch * 0.16f, intArrayOf(0xFFFFFF, withAlpha(-1, 0.28f * sel * al), 0xFFFFFF), null, Shader.TileMode.CLAMP); c.drawRect(r, p); p.shader = null } }
        if (d > 0.02f) { p.color = withAlpha(0xFF050714.toInt(), 0.5f * d.coerceAtMost(1.6f) / 1.6f * al); c.drawRect(r, p) }
        c.restore(); if (g.pkg in Prefs.consoleStar) { tp.typeface = Fonts.bold; val q = 24f * u; val x = cw / 2 - 42f * u; val y = -ch / 2 + 42f * u; p.color = withAlpha(0xFF070A1C.toInt(), 0.62f * al); c.drawCircle(x, y, q, p); star(c, x, y, q * 0.62f, withAlpha(0xFFFFD35A.toInt(), al)) }
        p.style = Paint.Style.STROKE; p.strokeWidth = (2f + 4f * sel) * u; p.color = if (sel > 0.5f) withAlpha(-1, (0.35f + 0.6f * sel) * al) else withAlpha(-1, 0.16f * al); c.drawRoundRect(r, rad, rad, p); p.style = Paint.Style.FILL; c.restore()
    }
    private fun star(c: Canvas, x: Float, y: Float, s: Float, col: Int) { path.rewind(); for (i in 0..9) { val q = -1.5708f + i * 0.62832f; val m = if (i % 2 == 0) s else s * 0.46f; if (i == 0) path.moveTo(x + cos(q) * m, y + sin(q) * m) else path.lineTo(x + cos(q) * m, y + sin(q) * m) }; path.close(); p.color = col; c.drawPath(path, p) }

    private fun icon(c: Canvas, res: Int, x: Float, y: Float, s: Float, col: Int) { icons.getOrPut(res) { context.getDrawable(res)!!.mutate() }.apply { setTint(col); setBounds((x - s / 2).toInt(), (y - s / 2).toInt(), (x + s / 2).toInt(), (y + s / 2).toInt()); draw(c) } }
    private val icons = HashMap<Int, android.graphics.drawable.Drawable>()
    private fun battery(c: Canvas, x: Float, y: Float, v: Int, al: Float, plug: Boolean) { val bw = 46f * u; val bh = 22f * u; p.style = Paint.Style.FILL; p.color = withAlpha(-1, 0.28f * al); c.drawRoundRect(x, y - bh / 2, x + bw, y + bh / 2, 7 * u, 7 * u, p); c.drawRoundRect(x + bw + 2 * u, y - 5 * u, x + bw + 6 * u, y + 5 * u, 2 * u, 2 * u, p); p.color = withAlpha(if (plug) pal.good else if (v <= 15) 0xFFFF5D6C.toInt() else -1, al); c.drawRoundRect(x + 3 * u, y - bh / 2 + 3 * u, x + 3 * u + (bw - 6 * u) * (v / 100f).coerceIn(0.1f, 1f), y + bh / 2 - 3 * u, 5 * u, 5 * u, p) }

    /** Arriba: repisas a la izquierda; controles, batería y hora a la derecha. */
    private fun head(c: Canvas, w: Float, come: Float, al0: Float) {
        val al = al0 * ease(come * 1.4f - 0.3f); if (al < 0.02f) return; val y = st + 74f * u - (1f - ease(come * 1.4f - 0.3f)) * 50f * u; var x = sl + 64f * u; val q = a.query
        if (q.isNotEmpty()) { tp.typeface = Fonts.head; tp.textSize = 40f * u; tp.color = withAlpha(-1, al); c.drawText("“$q”", x, y + 14f * u, tp) }
        else { val gr = 21f * u; val l = a.shelves(); if (l.size > 1) { val hw = GlyphPainter.half(gr, PadButton.LB); GlyphPainter.draw(c, x + hw, y, gr, PadButton.LB, pal); x += hw * 2 + 26f * u }
            // Con muchas colecciones, los nombres se recorren para que siempre se vea en cuál vas.
            fun wide(s: Console.Shelf): Float { val on = s == a.shelf; tp.typeface = if (on) Fonts.head else Fonts.medium; tp.textSize = (if (on) 42f else 34f) * u; return tp.measureText(s.title) + 38f * u }
            val x9 = x; val room = (if (tall) w - 330f * u else w * 0.60f) - x; val sizes = l.map(::wide); val total = sizes.sum(); val i0 = l.indexOf(a.shelf).coerceAtLeast(0); val want = if (total <= room) 0f else (sizes.take(i0).sum() + sizes[i0] / 2 - room / 2).coerceIn(0f, total - room); shelfX += (want - shelfX) * 0.2f; if (abs(want - shelfX) < 0.5f) shelfX = want else invalidate(); x -= shelfX; c.save(); c.clipRect(x9 - 6 * u, 0f, x9 + minOf(room, total), y + 70f * u)
            for (s in l) { val on = s == a.shelf; tp.typeface = if (on) Fonts.head else Fonts.medium; tp.textSize = (if (on) 42f else 34f) * u; tp.color = withAlpha(-1, (if (on) 1f else 0.6f) * al); val tw = tp.measureText(s.title); c.drawText(s.title, x, y + 14f * u, tp); if (on) { p.color = withAlpha(pal.accent, al); p.style = Paint.Style.FILL; c.drawRoundRect(x, y + 30f * u, x + 40f * u, y + 37f * u, 4 * u, 4 * u, p) }; val x0 = x; hits.add(RectF(x0 - 16 * u, y - 44 * u, x0 + tw + 16 * u, y + 52 * u) to { if (s != a.shelf) a.turn(a.shelves().indexOf(s) - a.shelves().indexOf(a.shelf)) }); x += tw + 38f * u }
            c.restore(); if (total > room) x = x9 + room
            if (l.size > 1) GlyphPainter.draw(c, x - 8 * u + GlyphPainter.half(gr, PadButton.RB), y, gr, PadButton.RB, pal) }
        var e = w - sr - 64f * u; tp.textAlign = Paint.Align.RIGHT; tp.typeface = Fonts.head; tp.textSize = 46f * u; tp.color = withAlpha(-1, al); val hour = android.text.format.DateFormat.getTimeFormat(context).format(Date()); c.drawText(hour, e, y + 16f * u, tp); e -= tp.measureText(hour) + 34f * u; tp.typeface = Fonts.bold; tp.textSize = 29f * u
        fun cell(v: Int, res: Int, plug: Boolean) { val s = "$v%"; tp.color = withAlpha(-1, 0.9f * al); c.drawText(s, e, y + 11f * u, tp); e -= tp.measureText(s) + 62f * u; battery(c, e, y, v, al, plug); e -= 30f * u; icon(c, res, e, y, 36f * u, withAlpha(-1, 0.9f * al)); e -= 46f * u }
        val dv = batt(); if (dv >= 0 && !tall) cell(dv, if (Build34.phone(context)) com.lalocf.padcursor.R.drawable.ic_phone else com.lalocf.padcursor.R.drawable.ic_tablet, false)
        val pads = Gear.all.filter { it.type == GearType.PAD && it.battery >= 0 }.take(2); if (!tall) { if (pads.isEmpty() && Pad.battery >= 0) cell((Pad.battery * 100).toInt(), com.lalocf.padcursor.R.drawable.ic_gamepad, Pad.charging) else for (g in pads) cell((g.battery * 100).toInt(), com.lalocf.padcursor.R.drawable.ic_gamepad, false) }; tp.textAlign = Paint.Align.LEFT
    }
    private var shelfX = 0f
    private var bv = -1; private var bAt = 0L
    private fun batt(): Int { val n = SystemClock.uptimeMillis(); if (bAt == 0L || n - bAt > 20_000) { bAt = n; bv = a.deviceBattery() }; return bv }

    private fun played(g: Console.Game): String {
        val m = Stats.minutesIn(g.pkg); val at = Stats.lastIn(g.pkg); if (at == 0L) return if (g.pkg in Prefs.consoleHide) "Escondido" else ""
        val day = Calendar.getInstance().apply { timeInMillis = at }; val to = Calendar.getInstance(); val days = ((to.timeInMillis + to.timeZone.getOffset(to.timeInMillis)) / 86_400_000L - (at + day.timeZone.getOffset(at)) / 86_400_000L).toInt(); val w = if (days <= 0) "hoy" else if (days == 1) "ayer" else if (days < 30) "hace $days días" else "hace más de un mes"
        return if (m < 2) "Abierto $w" else "Jugaste ${if (m < 60) "${m.toInt()} min" else "${(m / 60).toInt()} h" + (if (m % 60 >= 1) " ${(m % 60).toInt()} min" else "")}, la última vez $w"
    }
    /** Abajo: nombre, cuánto lo has jugado y qué hace cada botón. */
    private fun foot(c: Canvas, g: Console.Game, now: Long, fade: Float, w: Float, h: Float) {
        val k = ease((now - nameAt) / 260f) * (1f - curtain); val al = fade * k; val cx = midX(); val y = midY() + cardH() / 2 + (if (tall) 110f else 92f) * u + (1f - k) * 16f * u; tp.textAlign = Paint.Align.CENTER; tp.typeface = Fonts.head; tp.textSize = (if (tall) 62f else 60f) * u; tp.color = withAlpha(-1, al)
        val s = TextUtils.ellipsize(g.name, tp, (w - sl - sr) * 0.86f, TextUtils.TruncateAt.END); c.drawText(s, 0, s.length, cx, y, tp); val sub = played(g); if (sub.isNotEmpty()) { tp.typeface = Fonts.medium; tp.textSize = 31f * u; tp.color = withAlpha(-1, 0.72f * al); c.drawText(sub, cx, y + 48f * u, tp) }; tp.textAlign = Paint.Align.LEFT
        val hints = if (menuOpen) listOf(PadButton.A to "Elegir", PadButton.B to "Cerrar") else listOf(PadButton.A to (if (a.isGame(g)) "Jugar" else "Abrir"), PadButton.X to "Opciones", PadButton.Y to "Buscar", PadButton.SELECT to "Ficha", PadButton.START to "Menú"); val gr = 22f * u; tp.typeface = Fonts.medium; tp.textSize = 31f * u
        val total = hints.sumOf { (b, t) -> (GlyphPainter.half(gr, b) * 2 + 12f * u + tp.measureText(t) + 44f * u).toDouble() }.toFloat() - 44f * u; var x = cx - total / 2; val hy = h - sb - (if (tall) 120f else 56f) * u; val ha = (1f - quiet) * (1f - curtain)
        for ((b, t) in hints) { val hw = GlyphPainter.half(gr, b); val x0 = x; GlyphPainter.draw(c, x + hw, hy, gr, b, pal); x += hw * 2 + 12f * u; tp.color = withAlpha(-1, 0.86f * ha); c.drawText(t, x, hy + 11f * u, tp); x += tp.measureText(t); hits.add(RectF(x0 - 14 * u, hy - 44 * u, x + 14 * u, hy + 44 * u) to { press(b) }); x += 44f * u }
        // En qué parte de la fila vas.
        val n = a.list.size; if (n > 1) { val bw = (w * 0.16f).coerceAtMost(n * 26f * u); val by = hy - 58f * u; p.style = Paint.Style.FILL; p.color = withAlpha(-1, 0.18f * ha * fade); c.drawRoundRect(cx - bw / 2, by, cx + bw / 2, by + 6 * u, 3 * u, 3 * u, p); val kw = (bw / n).coerceAtLeast(26f * u); val kx = cx - bw / 2 + (bw - kw) * (pos / (n - 1)).coerceIn(0f, 1f); p.color = withAlpha(pal.accent, ha * fade); c.drawRoundRect(kx, by, kx + kw, by + 6 * u, 3 * u, 3 * u, p) }
    }
    private fun empty(c: Canvas, fade: Float) { tp.textAlign = Paint.Align.CENTER; tp.typeface = Fonts.head; tp.textSize = 52f * u; tp.color = withAlpha(-1, fade * (1f - curtain)); c.drawText(if (a.query.isNotEmpty()) "No hay ninguno con ese nombre" else "Aquí no hay nada todavía", midX(), midY(), tp); tp.typeface = Fonts.medium; tp.textSize = 32f * u; tp.color = withAlpha(-1, 0.7f * fade * (1f - curtain)); c.drawText(if (a.query.isNotEmpty()) "Presiona ${Pad.kind.name(PadButton.B)} para verlos todos" else "Cambia de repisa con ${Pad.kind.label(PadButton.RB)}", midX(), midY() + 56f * u, tp); tp.textAlign = Paint.Align.LEFT }
    private fun clock(c: Canvas, w: Float, h: Float) { val t = SystemClock.uptimeMillis() / 9000f; val x = w / 2 + sin(t) * 24f * u; tp.textAlign = Paint.Align.CENTER; tp.typeface = Fonts.head; tp.textSize = 132f * u; tp.color = withAlpha(-1, quiet * 0.95f); c.drawText(android.text.format.DateFormat.getTimeFormat(context).format(Date()), x, h * (if (tall) 0.2f else 0.17f) + cos(t * 1.3f) * 8f * u, tp); tp.typeface = Fonts.medium; tp.textSize = 34f * u; tp.color = withAlpha(-1, quiet * 0.7f); c.drawText(java.text.SimpleDateFormat("EEEE d 'de' MMMM", java.util.Locale("es", "MX")).format(Date()).replaceFirstChar { it.uppercase() }, x, h * 0.92f, tp); tp.textAlign = Paint.Align.LEFT }

    /** Menú que entra por la derecha. */
    private fun panel(c: Canvas, w: Float, h: Float) {
        val pw = (if (tall) w * 0.86f else 760f * u); val x0 = w - pw * ease(menuK); p.shader = null; p.style = Paint.Style.FILL; p.color = withAlpha(0xFF050714.toInt(), 0.35f * menuK); c.drawRect(0f, 0f, w, h, p); p.color = withAlpha(pal.bg, 0.97f); path.rewind(); path.addRoundRect(x0, 0f, w + 60 * u, h, floatArrayOf(56 * u, 56 * u, 0f, 0f, 0f, 0f, 56 * u, 56 * u), Path.Direction.CW); c.drawPath(path, p)
        val m = 52f * u; tp.typeface = Fonts.head; tp.textSize = 46f * u; tp.color = -1; val t = TextUtils.ellipsize(menuTitle, tp, pw - m * 2 - sr, TextUtils.TruncateAt.END); c.drawText(t, 0, t.length, x0 + m, st + 116f * u, tp)
        rows.clear(); val rh = 92f * u; val top = st + 168f * u; val room = h - top - sb - 30f * u; val off = ((mscroll + 0.5f) * rh - room / 2).coerceIn(0f, (menu.size * rh - room).coerceAtLeast(0f)); c.save(); c.clipRect(x0, top - 6 * u, w, h)
        p.color = pal.accent; val sy = top + mscroll * rh - off; c.drawRoundRect(x0 + m - 22 * u, sy + 4 * u, w - sr - 30 * u, sy + rh - 4 * u, 30 * u, 30 * u, p)
        menu.forEachIndexed { i, it2 -> val y = top + i * rh - off; rows.add(RectF(x0, y, w, y + rh)); val near = (1f - abs(i - mscroll)).coerceIn(0f, 1f); val fg = mix(-1, pal.onAccent, near); icon(c, it2.icon, x0 + m + 24 * u, y + rh / 2, 42f * u, mix(pal.accentText, pal.onAccent, near)); tp.typeface = Fonts.medium; tp.textSize = 35f * u; val v = it2.value(); val vw = if (v.isEmpty()) 0f else tp.measureText(v) + 24 * u; tp.color = fg; val s = TextUtils.ellipsize(it2.title, tp, w - sr - 60 * u - (x0 + m + 72 * u) - vw, TextUtils.TruncateAt.END); c.drawText(s, 0, s.length, x0 + m + 72 * u, y + rh / 2 + 12 * u, tp); if (v.isNotEmpty()) { tp.typeface = Fonts.bold; tp.textAlign = Paint.Align.RIGHT; c.drawText(v, w - sr - 58 * u, y + rh / 2 + 12 * u, tp); tp.textAlign = Paint.Align.LEFT } }
        c.restore()
    }
    /** La portada crece hasta tapar todo mientras suelta su onda. */
    private fun blast(c: Canvas, now: Long, w: Float, h: Float, g: Console.Game?) {
        val t = (now - burstAt) / 520f; val k = ease(t); val cx = midX(); val cy = midY(); val far = hypot(w, h); p.style = Paint.Style.FILL; p.shader = null; p.color = rgb(ca, 1f); c.drawCircle(cx, cy, far * k * 0.95f, p); p.color = withAlpha(0xFF070A1C.toInt(), ((t - 0.35f) / 0.65f).coerceIn(0f, 0.82f)); c.drawCircle(cx, cy, far * k * 0.95f, p)
        p.style = Paint.Style.STROKE; for (i in 0..2) { val q = (t - i * 0.14f).coerceIn(0f, 1f); p.strokeWidth = 30f * u * (1 - q) + 1f; p.color = withAlpha(-1, 0.6f * (1 - q)); c.drawCircle(cx, cy, far * 0.7f * ease(q), p) }; p.style = Paint.Style.FILL
        val cov = g?.let { a.covers.of(it.pkg) }; val b = cov?.photo ?: cov?.front; if (b != null) { val z = cardW() * (0.5f + 0.24f * k) * (if (cov?.back != null) 1.35f else 1f); p.alpha = 255; if (cov?.photo != null) { val q = cardH() * (0.5f + 0.1f * k); c.drawBitmap(b, null, RectF(cx - q * 0.75f, h / 2 - q, cx + q * 0.75f, h / 2 + q), p) } else c.drawBitmap(b, null, RectF(cx - z, h / 2 - z, cx + z, h / 2 + z), p) }
        if (t >= 1f) burstDone?.let { burstDone = null; it() }; if (t > 6f) restore()
    }
}
