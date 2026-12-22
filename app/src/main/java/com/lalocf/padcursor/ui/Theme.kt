package com.lalocf.padcursor.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.ThemeMode

/** Colores de la app: plástico de control en claro u oscuro. El acento es el color del cursor que elijas. */
class Pal(val dark: Boolean, val accent: Int) {
    val bg = c(if (dark) 0xFF12232B else 0xFFDDE6E9)
    val panel = c(if (dark) 0xFF1A303A else 0xFFF2F6F7)
    val raised = c(if (dark) 0xFF25424F else 0xFFFFFFFF)
    val ink = c(if (dark) 0xFFEDF4F6 else 0xFF10242D)
    val soft = c(if (dark) 0xFFA3B9C1 else 0xFF4B646E)
    val line = c(if (dark) 0xFF2C4956 else 0xFFCBD8DC)
    val part = c(if (dark) 0xFF4A6876 else 0xFF8FA6AE)
    val shell = c(if (dark) 0xFF2B4A57 else 0xFFFBFDFD)
    val shellEdge = c(if (dark) 0xFF3D6373 else 0xFFB4C6CC)
    val well = c(if (dark) 0xFF16282F else 0xFFD3DFE3)
    val good = c(if (dark) 0xFF63C97E else 0xFF23803F)
    val warn = c(if (dark) 0xFFF2C14E else 0xFF8F6300)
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
    private fun c(v: Long) = v.toInt()

    companion object {
        fun onColor(c: Int) = if (Color.luminance(c) > 0.36f) 0xFF10242D.toInt() else Color.WHITE
        fun of(ctx: Context): Pal {
            val night = ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            val dark = when (Prefs.theme) { ThemeMode.AUTO -> night; ThemeMode.LIGHT -> false; ThemeMode.DARK -> true }
            return Pal(dark, Prefs.color)
        }
    }
}

object Fonts {
    private var loaded = false
    lateinit var text: Typeface; lateinit var medium: Typeface; lateinit var bold: Typeface; lateinit var head: Typeface
    fun load(ctx: Context) {
        if (loaded) return
        val r = ctx.resources
        text = r.getFont(R.font.barlow_regular); medium = r.getFont(R.font.barlow_medium)
        bold = r.getFont(R.font.barlow_semibold); head = r.getFont(R.font.barlow_semicondensed_bold)
        loaded = true
    }
}

fun withAlpha(c: Int, a: Float) = Color.argb((a * 255).toInt().coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))
fun mix(a: Int, b: Int, t: Float) = Color.argb(
    (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * t).toInt(), (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
    (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(), (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt())
