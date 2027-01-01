package com.lalocf.padcursor.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.BatteryManager
import android.view.View
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PanelItem
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.ui.Fonts
import com.lalocf.padcursor.ui.Pal
import com.lalocf.padcursor.ui.withAlpha
import java.util.Calendar
import kotlin.math.roundToInt

/** Cuadrito con la hora, las baterías, la temperatura y el tiempo que llevas jugando. Se redibuja cada pocos segundos. */
@SuppressLint("ViewConstructor")
class GamePanel(ctx: Context, private val unit: Float, private val played: () -> Long, private val demo: Boolean = false) : View(ctx) {
    private class Cell(val icon: Int, val text: String, val hot: Boolean = false)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.bold }; private val r = RectF(); private var cells = emptyList<Cell>(); private val icons = HashMap<Int, android.graphics.drawable.Drawable>()
    private val beat = object : Runnable { override fun run() { read(); postDelayed(this, if (demo) 1000L else 5000L) } }
    private val live: () -> Unit = { if (cells.isNotEmpty()) { val t = Pad.batteryText; if (t != shownPad) read() } }; private var shownPad: String? = null
    private val u get() = unit * Prefs.panelSize
    init { Fonts.load(ctx) }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Pad.listen(live); beat.run() }
    override fun onDetachedFromWindow() { Pad.unlisten(live); removeCallbacks(beat); super.onDetachedFromWindow() }
    private fun read() {
        val b = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)); val level = b?.let { it.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / it.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1) } ?: 0
        val heat = (b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f; val c = Calendar.getInstance(); val out = ArrayList<Cell>(); shownPad = Pad.batteryText
        fun want(i: PanelItem) = Prefs.panelItem(i)
        if (want(PanelItem.CLOCK)) { val h = c.get(Calendar.HOUR_OF_DAY); val full = android.text.format.DateFormat.is24HourFormat(context); out.add(Cell(0, "%d:%02d".format(if (full) h else (h + 11) % 12 + 1, c.get(Calendar.MINUTE)))) }
        if (want(PanelItem.PHONE)) out.add(Cell(R.drawable.ic_phone, "$level%", level <= 15))
        if (want(PanelItem.PAD)) (Pad.batteryText ?: if (demo) "80%" else null)?.let { out.add(Cell(R.drawable.ic_gamepad, it, Pad.battery in 0f..0.15f)) }
        if (want(PanelItem.HEAT)) out.add(Cell(R.drawable.ic_heat, "${heat.roundToInt()}°", heat >= 43f))
        if (want(PanelItem.FPS)) { val f = com.lalocf.padcursor.service.PadService.instance?.extras?.seer?.fps ?: -1f; if (f >= 0f || demo) out.add(Cell(R.drawable.ic_pulse, "${if (demo && f < 0f) 60 else f.roundToInt()}", f in 0f..28f)) }
        if (want(PanelItem.PLAY)) { val m = (played() / 60_000).toInt(); out.add(Cell(R.drawable.ic_timer, if (m < 60) "$m min" else "${m / 60} h ${m % 60}")) }
        if (out.map { it.text } != cells.map { it.text }) { cells = out; requestLayout() }; invalidate()
    }
    fun restyle() { cells = emptyList(); read(); requestLayout(); invalidate() }
    private fun wide(c: Cell): Float { p.textSize = 30f * u; return (if (c.icon != 0) 40f * u else 0f) + p.measureText(c.text) }
    override fun onMeasure(w: Int, h: Int) {
        val pad = 22f * u; val gap = 26f * u; val row = 50f * u
        if (cells.isEmpty()) { setMeasuredDimension(1, 1); return }
        if (Prefs.panelColumn) setMeasuredDimension((cells.maxOf { wide(it) } + pad * 2).roundToInt(), (cells.size * row + pad).roundToInt())
        else setMeasuredDimension((cells.sumOf { wide(it).toDouble() }.toFloat() + gap * (cells.size - 1) + pad * 2).roundToInt(), (row + pad * 0.5f).roundToInt())
    }
    override fun onDraw(c: Canvas) {
        if (cells.isEmpty()) return
        val pal = Pal(true, Prefs.color, Prefs.backdrop); val pad = 22f * u; val gap = 26f * u; val row = 50f * u; val a = Prefs.panelAlpha
        p.style = Paint.Style.FILL; p.color = withAlpha(pal.bg, a * 0.9f); r.set(0f, 0f, width.toFloat(), height.toFloat()); val k = if (Prefs.panelColumn) 24f * u else height / 2f; c.drawRoundRect(r, k, k, p)
        var x = pad; var y = if (Prefs.panelColumn) pad / 2 + row / 2 else height / 2f
        for (e in cells) {
            val col = withAlpha(if (e.hot) 0xFFFF6B5E.toInt() else pal.ink, (a + 0.15f).coerceAtMost(1f)); var tx = x
            if (e.icon != 0) { val s = 30f * u; icons.getOrPut(e.icon) { context.getDrawable(e.icon)!!.mutate() }.apply { setTint(if (e.hot) col else withAlpha(pal.accent, (a + 0.15f).coerceAtMost(1f))); setBounds(x.toInt(), (y - s / 2).toInt(), (x + s).toInt(), (y + s / 2).toInt()); draw(c) }; tx += 40f * u }
            p.textSize = 30f * u; p.color = col; c.drawText(e.text, tx, y + p.textSize * 0.35f, p)
            if (Prefs.panelColumn) y += row else x += wide(e) + gap
        }
    }
}
