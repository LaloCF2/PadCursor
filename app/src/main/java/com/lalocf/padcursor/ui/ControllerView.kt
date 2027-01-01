package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.lalocf.padcursor.core.Glyphs
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.PadKind
import com.lalocf.padcursor.core.PadViewStyle
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Waves
import com.lalocf.padcursor.overlay.GlyphPainter
import com.lalocf.padcursor.overlay.Ripples

/** El control en vivo, con la forma y los símbolos del que esté conectado: lo que mueves en la mano se mueve aquí. */
@SuppressLint("ViewConstructor")
class ControllerView(ctx: Context, private val pal: Pal, private val look: PadViewStyle = PadViewStyle.FULL) : View(ctx), PadArt {
    override var onPick: ((PadButton) -> Unit)? = null
    override var onDpad: (() -> Unit)? = null
    override var selected: PadButton? = null; set(v) { field = v; invalidate() }
    // Los mismos colores que tiene el de 3D, si se eligieron.
    private val own = com.lalocf.padcursor.core.PadSkin.parse(Prefs.skin); private fun zone(z: com.lalocf.padcursor.core.Zone, def: Int) = own?.let { withAlpha(it.color(z), if (it.finish(z) == com.lalocf.padcursor.core.Finish.CLEAR) 0.55f else 1f) } ?: def
    private val cShell = zone(com.lalocf.padcursor.core.Zone.FRONT, pal.shell); private val cPart = zone(com.lalocf.padcursor.core.Zone.STICKS, pal.part); private val cTrig = own?.let { zone(com.lalocf.padcursor.core.Zone.TRIGGERS, 0) }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Fonts.bold }
    private val heat = FloatArray(PadButton.values().size)
    private val ripples = Ripples(); private var was = 0; private var wasX = 0; private var wasY = 0
    private var lx = 0f; private var ly = 0f; private var rx = 0f; private var ry = 0f; private var on = 0f; private var lt = 0f; private var rt = 0f; private var touch = 0f
    private val m = Matrix(); private val inv = Matrix(); private val pt = FloatArray(2)
    private val listener: () -> Unit = { if (kind != Pad.kind) shape(); postInvalidateOnAnimation() }

    // Dibujado en un lienzo de 400 x 272
    private var kind = PadKind.XBOX
    private var body = Path()
    private var spots = emptyMap<PadButton, RectF>()
    private var dx = 0f; private var dy = 0f
    private var skin: Shader? = null

    init { shape() }

    private fun box(x: Float, y: Float, w: Float, h: Float = w) = RectF(x - w / 2, y - h / 2, x + w / 2, y + h / 2)
    private fun shape() {
        kind = Pad.kind
        val even = kind.evenSticks
        body = Path().apply {
            if (even) {
                moveTo(104f, 54f)
                cubicTo(128f, 49f, 138f, 55f, 152f, 55f); lineTo(248f, 55f); cubicTo(262f, 55f, 272f, 49f, 296f, 54f)
                cubicTo(334f, 60f, 352f, 98f, 364f, 150f); cubicTo(378f, 208f, 378f, 252f, 353f, 258f)
                cubicTo(326f, 264f, 314f, 236f, 294f, 214f); cubicTo(284f, 204f, 272f, 203f, 250f, 203f)
                lineTo(150f, 203f); cubicTo(128f, 203f, 116f, 204f, 106f, 214f); cubicTo(86f, 236f, 74f, 264f, 47f, 258f)
                cubicTo(22f, 252f, 22f, 208f, 36f, 150f); cubicTo(48f, 98f, 66f, 60f, 104f, 54f); close()
            } else {
                moveTo(116f, 52f)
                cubicTo(148f, 44f, 166f, 58f, 200f, 58f); cubicTo(234f, 58f, 252f, 44f, 284f, 52f)
                cubicTo(326f, 58f, 347f, 94f, 362f, 150f); cubicTo(375f, 200f, 380f, 248f, 350f, 258f)
                cubicTo(320f, 266f, 304f, 228f, 280f, 204f); cubicTo(266f, 191f, 250f, 189f, 200f, 189f)
                cubicTo(150f, 189f, 134f, 191f, 120f, 204f); cubicTo(96f, 228f, 80f, 266f, 50f, 258f)
                cubicTo(20f, 248f, 25f, 200f, 38f, 150f); cubicTo(53f, 94f, 74f, 58f, 116f, 52f); close()
            }
        }
        val fx = if (even) 303f else 294f; val fy = if (even) 112f else 112f; val k = if (even) 25f else 24f
        // En Nintendo las letras van en otro lugar: A a la derecha, B abajo.
        val nin = kind.glyphs == Glyphs.NINTENDO
        val low = box(fx, fy + k, 27f); val right = box(fx + k, fy, 27f); val left = box(fx - k, fy, 27f); val high = box(fx, fy - k, 27f)
        dx = if (even) 97f else 152f; dy = if (even) 112f else 160f
        spots = buildMap {
            put(PadButton.A, if (nin) right else low); put(PadButton.B, if (nin) low else right); put(PadButton.X, if (nin) high else left); put(PadButton.Y, if (nin) left else high)
            put(PadButton.LB, RectF(70f, 33f, 156f, 52f)); put(PadButton.RB, RectF(244f, 33f, 330f, 52f))
            put(PadButton.LT, RectF(84f, 2f, 142f, 30f)); put(PadButton.RT, RectF(258f, 2f, 316f, 30f))
            put(PadButton.L3, if (even) box(150f, 168f, 50f) else box(106f, 112f, 50f)); put(PadButton.R3, if (even) box(250f, 168f, 50f) else box(248f, 160f, 50f))
            if (even) { put(PadButton.SELECT, box(136f, 78f, 13f, 24f)); put(PadButton.START, box(264f, 78f, 13f, 24f)); put(PadButton.MODE, box(200f, if (kind.pad) 172f else 126f, 21f)) }
            else { put(PadButton.SELECT, box(173f, 112f, 20f)); put(PadButton.START, box(227f, 112f, 20f)); put(PadButton.MODE, box(200f, 82f, 24f)); if (kind.has(PadButton.SHARE)) put(PadButton.SHARE, box(200f, 134f, 18f, 11f)) }
            if (kind.pad) put(PadButton.PAD, RectF(150f, 60f, 250f, 124f))
        }
        skin = LinearGradient(0f, 46f, 0f, 260f, intArrayOf(mix(cShell, -1, 0.10f), cShell, mix(cShell, 0xFF000000.toInt(), if (pal.dark) 0.30f else 0.08f)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); Pad.listen(listener) }
    override fun onDetachedFromWindow() { Pad.unlisten(listener); super.onDetachedFromWindow() }

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws)
        val wanted = (w * 272f / 400f).toInt()
        val h = when (MeasureSpec.getMode(hs)) { MeasureSpec.UNSPECIFIED -> wanted; MeasureSpec.EXACTLY -> MeasureSpec.getSize(hs); else -> minOf(wanted, MeasureSpec.getSize(hs)) }
        setMeasuredDimension(w, h)
    }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val s = minOf(w / 400f, h / 272f)
        m.setScale(s, s); m.postTranslate((w - 400f * s) / 2f, (h - 272f * s) / 2f); m.invert(inv)
    }

    override fun onDraw(c: Canvas) {
        var more = false
        fun ease(v: Float, t: Float, k: Float = 0.38f): Float { if (Math.abs(t - v) < 0.004f) return t; more = true; return v + (t - v) * k }
        lx = ease(lx, Pad.lx); ly = ease(ly, Pad.ly); rx = ease(rx, Pad.rx); ry = ease(ry, Pad.ry)
        lt = ease(lt, Pad.lt); rt = ease(rt, Pad.rt); on = ease(on, if (Pad.connected) 1f else 0f, 0.12f)
        val touching = SystemClock.uptimeMillis() - Pad.touchAt < 200; touch = ease(touch, if (touching) 1f else 0f, 0.2f); if (touching) more = true
        PadButton.values().forEach { heat[it.ordinal] = ease(heat[it.ordinal], if (it in Pad.pressed) 1f else 0f, 0.45f) }
        val lamp = if (Pad.lightNow != 0) Pad.lightNow else pal.accent
        val lit = maxOf(Color.red(lamp), Color.green(lamp), Color.blue(lamp)) / 255f

        c.save(); c.concat(m)
        // Gatillos y botones superiores, por detrás de la carcasa
        for ((b, v) in listOf(PadButton.LT to lt, PadButton.RT to rt)) {
            val r = spots.getValue(b); val push = maxOf(v, heat[b.ordinal])
            fill(mix(cTrig ?: mix(pal.part, pal.shell, 0.45f), pal.accent, push)); c.drawRoundRect(r.left, r.top + push * 7f, r.right, r.bottom + 16f, 15f, 15f, p)
            ring(b, r, 14f, c)
            label(c, kind.label(b), r.centerX(), r.centerY() + 4f + push * 7f, 11.5f, mix(pal.ink, pal.onAccent, push))
        }
        for (b in listOf(PadButton.LB, PadButton.RB)) {
            val r = spots.getValue(b); val push = heat[b.ordinal]
            fill(mix(cTrig?.let { mix(it, -1, 0.12f) } ?: mix(pal.part, pal.shell, 0.72f), pal.accent, push)); c.drawRoundRect(r.left, r.top + push * 2f, r.right, r.bottom + 14f, 11f, 11f, p)
            ring(b, r, 9f, c)
            label(c, kind.label(b), r.centerX(), r.centerY() + 4f + push * 2f, 10.5f, mix(pal.ink, pal.onAccent, push))
        }
        if (look == PadViewStyle.FULL) {
        p.style = Paint.Style.FILL; p.shader = skin; p.color = -1; c.drawPath(body, p); p.shader = null
        // Empuñaduras más oscuras
        c.save(); c.clipPath(body); fill(withAlpha(if (pal.dark) 0xFF000000.toInt() else pal.shellEdge, if (pal.dark) 0.10f else 0.25f))
        c.drawOval(-26f, 128f, 74f, 292f, p); c.drawOval(326f, 128f, 426f, 292f, p); c.restore()
        }
        if (look != PadViewStyle.KEYS) { val full = look == PadViewStyle.FULL; p.style = Paint.Style.STROKE; p.strokeWidth = if (full) 2f else 5f; p.color = if (full) pal.shellEdge else withAlpha(0xFF0B1030.toInt(), 0.6f); c.drawPath(body, p); if (!full) { p.strokeWidth = 2.6f; p.color = -1; c.drawPath(body, p) } }

        // Ondas que salen de lo que se acaba de presionar
        if (Prefs.waves != Waves.OFF) {
            var now = 0; for (b in Pad.pressed) now = now or (1 shl b.ordinal)
            val new = now and was.inv(); was = now
            if (new != 0) for (b in PadButton.values()) if (new and (1 shl b.ordinal) != 0) spots[b]?.let { ripples.add(it.centerX(), it.centerY(), 150f) }
            if (Pad.hatX != wasX && Pad.hatX != 0) ripples.add(dx + Pad.hatX * 15f, dy, 150f); if (Pad.hatY != wasY && Pad.hatY != 0) ripples.add(dx, dy + Pad.hatY * 15f, 150f); wasX = Pad.hatX; wasY = Pad.hatY
            if (ripples.alive()) {
                more = true
                ripples.each { x, y, r, f, col -> p.style = Paint.Style.STROKE; p.strokeWidth = 5f + 16f * f; p.color = withAlpha(col, 0.55f * f); c.drawCircle(x, y, r, p) }
            }
        }

        // Luz: con el color que tenga la del mando de verdad
        if (kind.pad) {
            val r = spots.getValue(PadButton.PAD); val h = heat[PadButton.PAD.ordinal]
            if (on > 0.01f && lit > 0.02f) { fill(withAlpha(lamp, 0.30f * on)); c.drawRoundRect(r.left - 5f, r.top - 5f, r.right + 5f, r.bottom + 5f, 14f, 14f, p) }
            fill(mix(pal.well, lamp, on * 0.95f)); c.drawRoundRect(r.left - 1.5f, r.top - 1.5f, r.right + 1.5f, r.bottom + 1.5f, 10.5f, 10.5f, p)
            fill(mix(mix(cShell, pal.well, 0.55f), pal.accent, maxOf(h, touch * 0.35f))); c.drawRoundRect(r, 9f, 9f, p); ring(PadButton.PAD, r, 9f, c)
        } else { fill(mix(pal.well, lamp, on * lit)); if (kind == PadKind.PS3) for (i in 0..3) { p.color = if (i + 1 == Prefs.player && Pad.hasPlayers) lamp else pal.well; c.drawRoundRect(178f + i * 12f, 66f, 186f + i * 12f, 69f, 1.5f, 1.5f, p) } }

        stick(c, spots.getValue(PadButton.L3), lx, ly, PadButton.L3); stick(c, spots.getValue(PadButton.R3), rx, ry, PadButton.R3)

        // Cruceta
        fill(pal.well); c.drawCircle(dx, dy, 28f, p)
        fill(cPart); c.drawRoundRect(dx - 7.5f, dy - 22f, dx + 7.5f, dy + 22f, 4f, 4f, p); c.drawRoundRect(dx - 22f, dy - 7.5f, dx + 22f, dy + 7.5f, 4f, 4f, p)
        fill(pal.accent)
        if (Pad.hatX < 0) c.drawRoundRect(dx - 22f, dy - 7.5f, dx - 7f, dy + 7.5f, 4f, 4f, p)
        if (Pad.hatX > 0) c.drawRoundRect(dx + 7f, dy - 7.5f, dx + 22f, dy + 7.5f, 4f, 4f, p)
        if (Pad.hatY < 0) c.drawRoundRect(dx - 7.5f, dy - 22f, dx + 7.5f, dy - 7f, 4f, 4f, p)
        if (Pad.hatY > 0) c.drawRoundRect(dx - 7.5f, dy + 7f, dx + 7.5f, dy + 22f, 4f, 4f, p)

        for (b in PadButton.values()) if (b.face) {
            val r = spots.getValue(b); val h = heat[b.ordinal]
            if (h > 0.01f) { fill(withAlpha(kind.color(b), 0.4f * h)); c.drawCircle(r.centerX(), r.centerY(), 13.5f + 8f * h, p) }
            GlyphPainter.draw(c, r.centerX(), r.centerY(), 13.5f - 1.2f * h, b, pal, kind); ring(b, r, 13.5f, c)
        }
        for (b in listOf(PadButton.SELECT, PadButton.START, PadButton.MODE, PadButton.SHARE)) {
            val r = spots[b] ?: continue; val h = heat[b.ordinal]; val cx = r.centerX(); val cy = r.centerY(); val rr = minOf(r.width(), r.height()) / 2
            val mode = b == PadButton.MODE
            fill(mix(if (mode && !kind.pad) mix(pal.well, lamp, on * lit) else mix(cShell, pal.ink, 0.16f), pal.accent, h)); c.drawRoundRect(r, rr, rr, p); ring(b, r, rr, c)
            p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f; p.color = mix(if (mode && !kind.pad && on > 0.5f) Pal.onColor(lamp) else pal.ink, pal.onAccent, h)
            if (kind.evenSticks) { if (mode) c.drawCircle(cx, cy, 4f, p); continue }
            when {
                mode -> c.drawCircle(cx, cy, 5f, p)
                b == PadButton.SHARE -> { p.strokeWidth = 1.4f; c.drawLine(cx - 4f, cy, cx + 4f, cy, p) }
                kind.glyphs == Glyphs.NINTENDO -> { c.drawLine(cx - 4f, cy, cx + 4f, cy, p); if (b == PadButton.START) c.drawLine(cx, cy - 4f, cx, cy + 4f, p) }
                b == PadButton.START -> for (i in -1..1) c.drawLine(cx - 4f, cy + i * 3f, cx + 4f, cy + i * 3f, p)
                else -> { c.drawRect(cx - 4f, cy - 4f, cx + 1.5f, cy + 1.5f, p); c.drawRect(cx - 1.5f, cy - 1.5f, cx + 4f, cy + 4f, p) }
            }
        }
        c.restore()
        if (more) postInvalidateOnAnimation()
    }

    private fun stick(c: Canvas, r: RectF, x: Float, y: Float, b: PadButton) {
        val cx = r.centerX(); val cy = r.centerY(); val h = heat[b.ordinal]
        fill(pal.well); c.drawCircle(cx, cy, 26f, p)
        val far = Math.hypot(x.toDouble(), y.toDouble()).toFloat().coerceAtMost(1f)
        val pointer = (b == PadButton.R3) != Prefs.swapSticks
        val ox = cx + x * 8f; val oy = cy + y * 8f
        fill(withAlpha(0xFF000000.toInt(), 0.25f)); c.drawCircle(cx + x * 5f, cy + y * 5f + 2.5f, 19f, p)
        fill(cPart); c.drawCircle(ox, oy, 19f - h * 1.5f, p)
        fill(mix(cPart, 0xFF000000.toInt(), 0.18f)); c.drawCircle(ox, oy, 13f - h * 1.5f, p)
        // El joystick que mueve el cursor lleva su color
        p.style = Paint.Style.STROKE; p.strokeWidth = 3f
        p.color = if (pointer) mix(withAlpha(pal.accent, 0.8f), pal.accent, far) else mix(pal.shellEdge, pal.accent, far)
        c.drawCircle(ox, oy, 15f - h * 1.5f, p)
        if (h > 0.01f) { fill(withAlpha(pal.accent, h)); c.drawCircle(ox, oy, 11f, p) }
        ring(b, r, 25f, c)
    }
    private fun ring(b: PadButton, r: RectF, rad: Float, c: Canvas) {
        if (selected != b) return
        p.style = Paint.Style.STROKE; p.strokeWidth = 2.8f; p.color = pal.accent
        c.drawRoundRect(r.left - 4f, r.top - 4f, r.right + 4f, r.bottom + 4f, rad + 4f, rad + 4f, p)
    }
    private fun fill(c: Int) { p.style = Paint.Style.FILL; p.color = c }
    private fun label(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int) { tp.textSize = size; tp.color = color; c.drawText(s, x, y, tp) }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val pick = onPick ?: return false
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            pt[0] = e.x; pt[1] = e.y; inv.mapPoints(pt)
            if (Math.hypot((pt[0] - dx).toDouble(), (pt[1] - dy).toDouble()) < 26) { onDpad?.invoke(); return true }
            spots.entries.minByOrNull { Math.hypot((it.value.centerX() - pt[0]).toDouble(), (it.value.centerY() - pt[1]).toDouble()) }
                ?.takeIf { val r = RectF(it.value); r.inset(-9f, -7f); r.contains(pt[0], pt[1]) }?.let { pick(it.key) }
        }
        return true
    }
}
