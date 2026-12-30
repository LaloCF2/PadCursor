package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.service.PadService

/** Texto que se vuelve a leer solo cada vez que cambia algo del control: batería, luz, conexión. */
@SuppressLint("ViewConstructor", "AppCompatCustomView")
class LiveText(ctx: Context, private val read: () -> String) : TextView(ctx) {
    private val again = Runnable { val t = read(); if (t != text.toString()) { text = t; visibility = if (t.isEmpty()) GONE else VISIBLE } }
    // El control avisa cientos de veces por segundo al mover un joystick: con mirar unas cuantas basta.
    private val l: () -> Unit = { if (!hasCallbacks) { hasCallbacks = true; postDelayed({ hasCallbacks = false; again.run() }, 150) } }; private var hasCallbacks = false
    init { val t = read(); text = t; visibility = if (t.isEmpty()) GONE else VISIBLE }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Pad.listen(l); PadService.listen(l); again.run() }
    override fun onDetachedFromWindow() { Pad.unlisten(l); PadService.unlisten(l); hasCallbacks = false; super.onDetachedFromWindow() }
}
fun Kit.live(size: Number, color: Int = pal.ink, face: android.graphics.Typeface = Fonts.text, read: () -> String) = LiveText(ctx, read).apply { textSize = size.toFloat(); setTextColor(color); typeface = face; includeFontPadding = false; setLineSpacing(0f, 1.18f) }

/** Lo que el usuario dejó abierto o cerrado, mientras la app siga viva. */
private val folds = HashMap<String, Boolean>()

/** Grupo de ajustes que se abre y se cierra tocando su título. */
fun Kit.group(title: String, icon: Int, sub: String, open: Boolean, vararg rows: View): View {
    val key = title; val now = folds[key] ?: open
    val arrow = icon(R.drawable.ic_down, pal.soft, 26).apply { rotation = if (now) 180f else 0f }
    val inner = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; visibility = if (now) View.VISIBLE else View.GONE }
    rows.forEach { v -> inner.addView(View(ctx).apply { setBackgroundColor(pal.line) }, LinearLayout.LayoutParams(-1, dp(1)).apply { leftMargin = dp(18); rightMargin = dp(18) }); inner.addView(v, lp()) }
    val note = ellipsized(note(sub), 2); note.visibility = if (now || sub.isEmpty()) View.GONE else View.VISIBLE
    val chip = FrameLayout(ctx).apply { background = shape(withAlpha(pal.accent, if (pal.dark) 0.2f else 0.16f), 13); addView(icon(icon, pal.accentText, 21), FrameLayout.LayoutParams(dp(21), dp(21), Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)) }
    val head = row(chip, col(text(title, 17.5, face = Fonts.head)).apply { addView(note, lp(top = 3)); layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(13) } }, arrow).apply {
        setPadding(dp(16), dp(14), dp(14), dp(14)); background = pressable(null, 24); isClickable = true; isFocusable = true; contentDescription = "$title, ${if (now) "abierto" else "cerrado"}"
        setOnClickListener {
            val on = inner.visibility != View.VISIBLE; folds[key] = on; contentDescription = "$title, ${if (on) "abierto" else "cerrado"}"; arrow.animate().rotation(if (on) 180f else 0f).setDuration(180).start(); note.visibility = if (on || sub.isEmpty()) View.GONE else View.VISIBLE
            if (on) { inner.visibility = View.VISIBLE; inner.alpha = 0f; inner.animate().alpha(1f).setDuration(180).start() } else inner.visibility = View.GONE
        }
    }
    return LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; background = shape(pal.panel, 24); clipToOutline = true; addView(head, lp()); addView(inner, lp()) }
}

/** Página con una parte que siempre queda a la vista y otra que se desliza. En pantallas anchas van lado a lado. */
fun MainActivity.pinnedPage(head: View, body: View, second: View? = null): View {
    val k = kit; val side = k.dp(if (widthDp >= 900) 36 else if (wide) 24 else 18); val top = topInset + k.dp(if (wide) 20 else 12); val low = k.dp(32)
    fun sc(v: View, l: Int, r: Int, t: Int, main: Boolean) = ScrollView(this).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; setPadding(0, 0, 0, 0); addView(FrameLayout(this@pinnedPage).apply { setPadding(l, t, r, low); addView(v, FrameLayout.LayoutParams(-1, -2)) }); if (main) pageScroll = this }
    if (sideBySide) {
        val left = if (second == null) sc(head, side, k.dp(14), top, false) else LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(FrameLayout(this@pinnedPage).apply { setPadding(side, top, k.dp(14), 0); addView(head, FrameLayout.LayoutParams(-1, -2)) }); addView(sc(body, side, k.dp(14), k.dp(14), true), LinearLayout.LayoutParams(-1, 0, 1f)) }
        return LinearLayout(this).apply { addView(left, LinearLayout.LayoutParams(0, -1, 1f)); addView(sc(second ?: body, k.dp(14), side, top, second == null), LinearLayout.LayoutParams(0, -1, if (second == null) 1.15f else 1f)) }
    }
    val rule = View(this).apply { setBackgroundColor(pal.line); alpha = 0f }
    val all = if (second == null) body else k.col(body).apply { addView(second, k.lp(top = 14)) }
    val sv = sc(all, side, side, k.dp(12), true).apply { setOnScrollChangeListener { _, _, y, _, _ -> rule.alpha = (y / k.dp(16).toFloat()).coerceIn(0f, 1f) } }
    return LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(FrameLayout(this@pinnedPage).apply { setPadding(side, top, side, k.dp(8)); addView(head, FrameLayout.LayoutParams(-1, -2)) }, LinearLayout.LayoutParams(-1, -2)); addView(rule, LinearLayout.LayoutParams(-1, k.dp(1))); addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))
    }
}
