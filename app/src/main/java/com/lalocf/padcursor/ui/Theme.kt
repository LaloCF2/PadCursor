package com.lalocf.padcursor.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Backdrop
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.ThemeMode

/** Colores de la app. El fondo parte de un azul noche que se puede girar a otros tonos; el acento es el color del cursor. */
class Pal(val dark: Boolean, val accent: Int, private val drop: Backdrop = Backdrop.BLUE) {
    val bg = c(if (dark) 0xFF0E1435 else 0xFFE4E9FA)
    val panel = c(if (dark) 0xFF19214E else 0xFFFFFFFF)
    val raised = c(if (dark) 0xFF28326E else 0xFFD9E1F9)
    val ink = c(if (dark) 0xFFF3F5FF else 0xFF131A40)
    val soft = c(if (dark) 0xFFACB6E4 else 0xFF545E8C)
    val line = c(if (dark) 0xFF28326A else 0xFFE1E7F9)
    val part = c(if (dark) 0xFF5261AE else 0xFF8D9ACD)
    val shell = c(if (dark) 0xFF2A3576 else 0xFFFFFFFF)
    val shellEdge = c(if (dark) 0xFF4654A3 else 0xFFB9C4EA)
    val well = c(if (dark) 0xFF0B1029 else 0xFFD6DEF7)
    /** Fondo oscuro de las vistas previas, igual en claro y oscuro. */
    val deep = c(if (dark) 0xFF161E4B else 0xFF0B1030)
    val good = if (dark) 0xFF63D98A.toInt() else 0xFF1D7F42.toInt()
    val warn = if (dark) 0xFFFFC857.toInt() else 0xFF8F6300.toInt()
    val onAccent = onColor(accent)
    /** Acento legible como texto sobre los paneles. */
    val accentText: Int = run {
        val h = FloatArray(3); Color.colorToHSV(accent, h)
        if (dark) { h[2] = 1f; h[1] = h[1].coerceAtMost(0.62f) } else {
            // Se oscurece solo lo necesario para leerse bien (contraste 4.6 a 1).
            if (h[1] > 0.1f) h[1] = h[1].coerceAtLeast(0.85f)
            while (h[2] > 0.1f && (Color.luminance(panel) + 0.05f) / (Color.luminance(Color.HSVToColor(h)) + 0.05f) < 4.6f) h[2] -= 0.02f
        }
        Color.HSVToColor(h)
    }
    private fun c(v: Long): Int {
        val i = v.toInt(); if (drop == Backdrop.BLUE) return i
        val h = FloatArray(3); Color.colorToHSV(i, h); h[0] = (h[0] + drop.hue + 360f) % 360f; h[1] *= drop.sat
        return Color.HSVToColor(h)
    }

    companion object {
        fun onColor(c: Int) = if (Color.luminance(c) > 0.36f) 0xFF10163A.toInt() else Color.WHITE
        fun of(ctx: Context): Pal {
            val night = ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            val dark = when (Prefs.theme) { ThemeMode.AUTO -> night; ThemeMode.LIGHT -> false; ThemeMode.DARK -> true }
            return Pal(dark, Prefs.color, Prefs.backdrop)
        }
    }
}

object Fonts {
    private var loaded = false
    lateinit var text: Typeface; lateinit var medium: Typeface; lateinit var bold: Typeface; lateinit var head: Typeface
    fun load(ctx: Context) {
        if (loaded) return
        val r = ctx.resources
        text = r.getFont(R.font.rubik_regular); medium = r.getFont(R.font.rubik_medium)
        bold = r.getFont(R.font.rubik_bold); head = r.getFont(R.font.rubik_head)
        loaded = true
    }
}

fun withAlpha(c: Int, a: Float) = Color.argb((a * 255).toInt().coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))
fun mix(a: Int, b: Int, t: Float) = Color.argb(
    (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * t).toInt(), (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
    (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(), (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt())
