package com.lalocf.padcursor.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Combo
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Spot
import com.lalocf.padcursor.core.SpotKind
import com.lalocf.padcursor.core.TouchMaps
import com.lalocf.padcursor.ui.Flow
import com.lalocf.padcursor.ui.Fonts
import com.lalocf.padcursor.ui.Kit
import com.lalocf.padcursor.ui.Pal
import com.lalocf.padcursor.ui.withAlpha
import kotlin.math.hypot

/**
 * Pantalla para acomodar los botones encima del propio juego. Se presiona un botón del control y aparece su círculo;
 * se arrastra con el dedo, con un mouse o con el joystick derecho hasta que quede sobre el botón del juego.
 */
@SuppressLint("ViewConstructor")
class TouchEditor(ctx: Context, start: List<Spot>, private val onDone: (List<Spot>) -> Unit) : FrameLayout(ctx) {
    private val pal = Pal(true, Prefs.color); private val k: Kit; private val spots = ArrayList(start); private var pick: Spot? = null
    private val board: Board; private val bar = LinearLayout(ctx); private val low = FrameLayout(ctx); private var stamp = 0L
    /** De qué control son los lugares nuevos cuando solo hay uno conectado. */
    private var who = 1; private val mark get() = if (who == 2 && Prefs.twoPads) Spot.TWO else ""
    init {
        Fonts.load(ctx); k = Kit(ctx, pal); board = Board(ctx); addView(board, LayoutParams(-1, -1))
        bar.apply { gravity = Gravity.CENTER_VERTICAL; setPadding(k.dp(8), k.dp(7), k.dp(8), k.dp(7)) }
        addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; background = k.shape(withAlpha(pal.bg, 0.94f), 32); clipToOutline = true; addView(bar) }, LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { setMargins(k.dp(10), k.dp(34), k.dp(10), 0) })
        addView(low, LayoutParams(-1, -2, Gravity.BOTTOM)); toolbar(false); panel()
    }
    private fun add(v: View) = bar.addView(v, LinearLayout.LayoutParams(-2, -2).apply { if (bar.childCount > 0) leftMargin = k.dp(7) })
    private fun toolbar(presets: Boolean) {
        bar.removeAllViews()
        if (presets) { TouchMaps.Preset.values().filter { it != TouchMaps.Preset.DUO || Prefs.twoPads }.forEach { p -> add(k.button(p.title) { spots.clear(); spots.addAll(TouchMaps.preset(p)); choose(null); toolbar(false) }) }; add(k.button("Volver", R.drawable.ic_left) { toolbar(false) }); return }
        add(k.button("Listo", R.drawable.ic_check, Kit.Btn.MAIN) { finish() }); if (Prefs.twoPads) add(k.button("Para el control $who", R.drawable.ic_two_pads) { who = 3 - who; toolbar(false) }); add(k.button("Plantillas", R.drawable.ic_apps) { toolbar(true) })
        add(k.button("Palanca", R.drawable.ic_stick) { stick(mark + Spot.LS, SpotKind.JOY) }); add(k.button("Cámara", R.drawable.ic_center) { stick(mark + Spot.RS, SpotKind.LOOK) })
        if (spots.isNotEmpty()) add(k.button("Quitar todos", R.drawable.ic_trash) { spots.clear(); choose(null); toolbar(false) })
    }
    private fun stick(key: String, kind: SpotKind) { val s = spots.firstOrNull { it.key == key } ?: Spot(key, if (key.endsWith(Spot.LS)) 0.2f else 0.65f, 0.6f, 0.13f, kind).also { spots.add(it) }; choose(s); toolbar(false) }
    private fun choose(s: Spot?) { pick = s; board.invalidate(); panel() }
    fun finish() { stopMoving(); onDone(spots) }

    private fun panel() {
        low.removeAllViews(); val s = pick
        val body = k.col().apply { background = k.shape(withAlpha(pal.bg, 0.94f), 28); setPadding(k.dp(18), k.dp(14), k.dp(18), k.dp(14)); isClickable = true }
        if (s == null) {
            if (moving) return
            body.addView(k.text(if (spots.isEmpty()) "Presiona un botón de tu control" else "Toca un círculo para cambiarlo", 18, face = Fonts.bold))
            body.addView(k.note("Aparece un círculo: llévalo sobre el botón del juego con el dedo, un mouse o el joystick derecho. Mantén ${Pad.kind.label(PadButton.START)} para terminar."), k.lp(top = 5))
        } else {
            val head = k.row(object : View(context) { override fun onDraw(c: Canvas) = KeysPainter.draw(c, 0f, height / 2f, height * 0.36f, keysOf(s), pal) }.apply { layoutParams = LinearLayout.LayoutParams(k.dp(if (s.stick || Combo.button(s.base)?.face != true) 58 else 36), k.dp(36)) },
                k.text((if (Prefs.twoPads) "Control ${if (s.second) 2 else 1}. " else "") + s.kind.note, 15, pal.soft).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(10); rightMargin = k.dp(10) } })
            head.addView(k.button("Quitar", R.drawable.ic_trash) { spots.remove(s); choose(null); toolbar(false) }); body.addView(head)
            body.addView(k.choices(SpotKind.values().filter { it.stick == s.stick }, s.kind, { it.title }) { s.kind = it; choose(s) }, k.lp(top = 10))
            if (!s.stick) body.addView(k.choices(listOf("") + (if (s.base == "LT" || s.base == "RT") listOf("!") else emptyList()) + LAYERS.filter { it != s.base }.map { "^$it" }, s.mod, { if (it.isEmpty()) "Siempre" else if (it == "!") "Solo a fondo" else "Con " + Pad.kind.label(PadButton.valueOf(it.drop(1))) }) { m ->
                val to = (if (s.second) Spot.TWO else "") + s.base + m; if (spots.none { it !== s && it.key == to }) s.key = to; choose(s) }, k.lp(top = 8))
            body.addView(k.slider(if (s.stick || s.kind.name in listOf("UP", "DOWN", "LEFT", "RIGHT")) "Qué tanto se mueve el dedo" else "Tamaño del círculo", 0.04f, 0.28f, s.r, { "${Math.round(it / 0.075f * 100)}%" }) { s.r = it; board.invalidate() }.apply { setPadding(0, k.dp(10), 0, 0) })
        }
        val wide = resources.displayMetrics.widthPixels > k.dp(700)
        // Se pone del lado contrario para no tapar el círculo que se está moviendo.
        low.addView(body, LayoutParams(if (wide) k.dp(560) else -1, -2, if (wide && s != null && s.x > 0.5f) Gravity.START else if (wide && s != null) Gravity.END else Gravity.CENTER_HORIZONTAL).apply { val m = k.dp(12); setMargins(m, m, m, m) })
        (low.layoutParams as LayoutParams).gravity = if (s != null && s.y > 0.5f && !wide) Gravity.TOP else Gravity.BOTTOM
        low.setPadding(0, if (s != null && s.y > 0.5f && !wide) k.dp(92) else 0, 0, 0); low.requestLayout()
    }
    private fun keysOf(s: Spot) = listOf(if (s.base == Spot.LS) "L3" else if (s.base == Spot.RS) "R3" else s.base)

    // ---- Con el control
    private var pending: String? = null
    private val longPress = Runnable { val p = pending ?: return@Runnable; pending = null; if (p == "START") finish() else pick?.let { spots.remove(it); choose(null); toolbar(false) } }
    fun key(name: String, down: Boolean) {
        if (name == "START" || name == "SELECT") {   // Cortos se colocan; sostenidos terminan o quitan.
            if (down) { pending = name; postDelayed(longPress, 650) } else { removeCallbacks(longPress); if (pending == name) { pending = null; put(name) } }
        } else if (down) put(name)
    }
    private fun put(raw: String) {
        if (!Spot.known(raw)) return
        val name = if (raw.startsWith(Spot.TWO)) raw else mark + raw; val s = spots.firstOrNull { it.key == name } ?: Spot(name, 0.5f, 0.5f).also { n -> while (spots.any { hypot(it.x - n.x, it.y - n.y) < 0.03f }) { n.x += 0.05f; if (n.x > 0.9f) { n.x = 0.12f; n.y += 0.1f } }; spots.add(n) }
        choose(s); toolbar(false)
    }
    private companion object { val LAYERS = listOf("LB", "RB", "LT", "RT", "L3", "R3") }
    private var moving = false
    private val mover = object : Runnable { override fun run() {
        val s = pick; val x = Pad.rx; val y = Pad.ry; val m = hypot(x, y)
        if (s == null || m <= Prefs.deadzone || !moving) { stopMoving(); if (s != null) panel(); return }
        val now = SystemClock.uptimeMillis(); val dt = ((now - stamp) / 1000f).coerceIn(0.001f, 0.05f); stamp = now; val v = m * m * minOf(width, height) * 0.9f * dt / m
        s.x = (s.x + x * v / width).coerceIn(0f, 1f); s.y = (s.y + y * v / height).coerceIn(0f, 1f); board.invalidate(); postOnAnimation(this)
    } }
    fun motion() {
        if (Prefs.twoPads && hypot(Pad.two.lx, Pad.two.ly) > 0.9f && spots.none { it.key == Spot.TWO + Spot.LS }) stick(Spot.TWO + Spot.LS, SpotKind.JOY)
        if (hypot(Pad.lx, Pad.ly) > 0.9f && spots.none { it.key == mark + Spot.LS }) stick(mark + Spot.LS, SpotKind.JOY)
        if (!moving && pick != null && hypot(Pad.rx, Pad.ry) > Prefs.deadzone) { moving = true; low.removeAllViews(); stamp = SystemClock.uptimeMillis(); postOnAnimation(mover) }
    }
    private fun stopMoving() { moving = false; removeCallbacks(mover) }

    private inner class Board(ctx: Context) : View(ctx) {
        private var ox = 0f; private var oy = 0f; private var drag: Spot? = null; private var moved = false
        override fun onDraw(c: Canvas) {
            c.drawColor(withAlpha(0xFF0B1030.toInt(), 0.34f)); val m = minOf(width, height)
            spots.forEach { SpotPainter.draw(c, it, it.x * width, it.y * height, it.r * m, pal, true, it === pick) }
        }
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            val m = minOf(width, height)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { moved = false; drag = spots.filter { hypot(it.x * width - e.x, it.y * height - e.y) < maxOf(it.r * m, k.dp(28).toFloat()) }.minByOrNull { hypot(it.x * width - e.x, it.y * height - e.y) }; drag?.let { ox = it.x * width - e.x; oy = it.y * height - e.y; if (it !== pick) { pick = it; invalidate() } } }
                MotionEvent.ACTION_MOVE -> drag?.let { val nx = ((e.x + ox) / width).coerceIn(0f, 1f); val ny = ((e.y + oy) / height).coerceIn(0f, 1f); if (!moved && hypot((nx - it.x) * width, (ny - it.y) * height) > k.dp(5)) { moved = true; low.removeAllViews() }; if (moved) { it.x = nx; it.y = ny; invalidate() } }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { if (drag == null) choose(null) else panel(); drag = null }
            }
            return true
        }
    }
}
