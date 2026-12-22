package com.lalocf.padcursor.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.ui.Fonts
import com.lalocf.padcursor.ui.Pal

/** Aviso corto arriba de la pantalla: "En pausa", "Monitor o TV"... */
class PillView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var text = ""; private var icon: android.graphics.drawable.Drawable? = null
    var unit = 1f
    private val hide = Runnable { animate().alpha(0f).translationY(-20f * unit).setDuration(180).withEndAction { visibility = GONE }.start() }
    init { visibility = GONE; Fonts.load(ctx) }

    fun show(msg: String, iconRes: Int, ms: Long = 1900) {
        text = msg; icon = context.getDrawable(iconRes)!!.mutate()
        removeCallbacks(hide); animate().cancel()
        if (visibility != VISIBLE) { alpha = 0f; translationY = -20f * unit }
        visibility = VISIBLE; invalidate()
        animate().alpha(1f).translationY(0f).setDuration(180).withEndAction(null).start()
        postDelayed(hide, ms)
    }

    override fun onDraw(c: Canvas) {
        val pal = Pal(true, Prefs.color)
        val h = 84f * unit; val pad = 34f * unit; val ic = 42f * unit
        p.typeface = Fonts.bold; p.textSize = 36f * unit
        val maxText = width * 0.92f - pad * 2 - ic - 18f * unit
        if (p.measureText(text) > maxText) p.textSize *= maxText / p.measureText(text)
        val w = p.measureText(text) + pad * 2 + ic + 18f * unit
        val x = (width - w) / 2f; val y = height * 0.07f
        p.color = pal.bg; c.drawRoundRect(x, y, x + w, y + h, h / 2, h / 2, p)
        icon?.apply { setTint(pal.accent); setBounds((x + pad).toInt(), (y + (h - ic) / 2).toInt(), (x + pad + ic).toInt(), (y + (h + ic) / 2).toInt()); draw(c) }
        p.color = pal.ink; c.drawText(text, x + pad + ic + 18f * unit, y + h / 2 + p.textSize * 0.35f, p)
    }
}
