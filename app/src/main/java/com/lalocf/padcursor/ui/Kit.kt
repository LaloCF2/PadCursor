package com.lalocf.padcursor.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.overlay.WheelView
import kotlin.math.roundToInt

/** Piezas de la interfaz. Todas se pueden usar con dedo, cursor o control remoto (foco). */
class Kit(val ctx: Context, val pal: Pal) {
    private val d = ctx.resources.displayMetrics.density
    fun dp(v: Number) = (v.toFloat() * d).roundToInt()

    fun shape(color: Int, radius: Number, stroke: Int = 0, strokeW: Number = 1) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat(); if (stroke != 0) setStroke(dp(strokeW), stroke)
    }
    /** Fondo que responde al toque y marca el foco cuando se navega con cruceta o teclado. */
    fun pressable(base: Drawable?, radius: Number): Drawable {
        val focus = StateListDrawable().apply { addState(intArrayOf(android.R.attr.state_focused), shape(0, radius, pal.accent, 2.5)); addState(intArrayOf(), shape(0, radius)) }
        return RippleDrawable(ColorStateList.valueOf(withAlpha(pal.accent, 0.22f)), if (base != null) LayerDrawable(arrayOf(base, focus)) else focus, shape(-1, radius))
    }

    fun col(vararg v: View, pad: Int = 0) = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad); v.forEach { addView(it, lp()) } }
    fun row(vararg v: View) = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; v.forEach { addView(it) } }
    fun lp(w: Int = -1, h: Int = -2, top: Number = 0, left: Number = 0, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight).apply { topMargin = dp(top); leftMargin = dp(left) }

    fun text(s: CharSequence, size: Number = 16, color: Int = pal.ink, face: android.graphics.Typeface = Fonts.text) = TextView(ctx).apply {
        text = s; textSize = size.toFloat(); setTextColor(color); typeface = face; includeFontPadding = false; setLineSpacing(0f, 1.18f)
    }
    fun title(s: CharSequence) = text(s, 32, face = Fonts.head).apply { setLineSpacing(0f, 1.02f); accessibilityHeading() }
    fun section(s: CharSequence) = text(s, 20, face = Fonts.head).apply { accessibilityHeading() }
    fun note(s: CharSequence) = text(s, 14.5, pal.soft)
    private fun View.accessibilityHeading() { isAccessibilityHeading = true }

    fun icon(res: Int, color: Int = pal.ink, size: Int = 24) = ImageView(ctx).apply {
        setImageResource(res); imageTintList = ColorStateList.valueOf(color); layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    enum class Btn { MAIN, SOFT, PLAIN }
    fun button(s: String, icon: Int = 0, kind: Btn = Btn.SOFT, onClick: () -> Unit): View {
        val fg = when (kind) { Btn.MAIN -> pal.onAccent; Btn.SOFT -> pal.ink; Btn.PLAIN -> pal.accentText }
        val bg = when (kind) { Btn.MAIN -> shape(pal.accent, 14); Btn.SOFT -> shape(pal.raised, 14); Btn.PLAIN -> null }
        return LinearLayout(ctx).apply {
            gravity = Gravity.CENTER; background = pressable(bg, 14); minimumHeight = dp(48); setPadding(dp(18), dp(10), dp(20), dp(10))
            if (icon != 0) addView(icon(icon, fg, 21).apply { (layoutParams as LinearLayout.LayoutParams).rightMargin = dp(9) })
            addView(text(s, 16.5, fg, Fonts.bold)); isClickable = true; isFocusable = true; setOnClickListener { onClick() }
        }
    }

    /** Panel con filas separadas por una línea fina. */
    fun panel(vararg rows: View) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL; background = shape(pal.panel, 20); clipToOutline = true
        rows.forEachIndexed { i, v ->
            if (i > 0) addView(View(ctx).apply { setBackgroundColor(pal.line) }, LinearLayout.LayoutParams(-1, dp(1)).apply { leftMargin = dp(18); rightMargin = dp(18) })
            addView(v, lp())
        }
    }

    fun toggle(title: String, sub: String?, value: Boolean, onChange: (Boolean) -> Unit): View {
        val sw = Switch(ctx, pal, value)
        val texts = col(text(title, 16.5, face = Fonts.medium)); if (sub != null) texts.addView(note(sub), lp(top = 3))
        return row().apply {
            setPadding(dp(18), dp(14), dp(18), dp(14)); background = pressable(null, 14); isClickable = true; isFocusable = true
            addView(texts, lp(0, -2, weight = 1f)); addView(sw, LinearLayout.LayoutParams(dp(52), dp(32)).apply { leftMargin = dp(16) })
            setOnClickListener { sw.on = !sw.on; onChange(sw.on); it.contentDescription = null }
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) { super.onInitializeAccessibilityNodeInfo(host, info); info.className = "android.widget.Switch"; info.isCheckable = true; info.isChecked = sw.on }
            }
        }
    }

    fun slider(title: String, min: Float, max: Float, value: Float, format: (Float) -> String, onChange: (Float) -> Unit): View {
        val out = text(format(value), 16, pal.accentText, Fonts.bold)
        val s = Slider(ctx, pal, min, max, value) { out.text = format(it); onChange(it) }.apply { contentDescription = title }
        return col(row(text(title, 16.5, face = Fonts.medium).apply { layoutParams = lp(0, -2, weight = 1f) }, out)).apply {
            setPadding(dp(18), dp(14), dp(18), dp(8)); addView(s, lp(h = dp(42), top = 2))
        }
    }

    /** Opciones donde solo se elige una. */
    fun <T> choices(items: List<T>, current: T, label: (T) -> String, onPick: (T) -> Unit): View {
        val group = Flow(ctx, dp(8))
        val views = ArrayList<TextView>()
        fun paint(sel: Int) = views.forEachIndexed { i, v ->
            val on = i == sel; v.background = pressable(shape(if (on) pal.accent else pal.raised, 12), 12); v.setTextColor(if (on) pal.onAccent else pal.ink); v.isSelected = on
        }
        items.forEachIndexed { i, t ->
            val v = text(label(t), 15.5, face = Fonts.bold).apply { gravity = Gravity.CENTER; setPadding(dp(16), dp(12), dp(16), dp(12)); isClickable = true; isFocusable = true; setOnClickListener { paint(i); onPick(t) } }
            views.add(v); group.addView(v)
        }
        paint(items.indexOf(current))
        return group
    }

    fun padded(v: View, h: Number = 18, t: Number = 14, b: Number = 14) = col(v).apply { setPadding(dp(h), dp(t), dp(h), dp(b)) }
    fun glyph(b: PadButton, size: Int = 34) = Glyph(ctx, pal, b).apply { layoutParams = LinearLayout.LayoutParams(dp(if (b.color != 0) size else size + 18), dp(size)) }
    fun ellipsized(t: TextView, lines: Int = 1) = t.apply { maxLines = lines; ellipsize = TextUtils.TruncateAt.END }
}

class Glyph(ctx: Context, private val pal: Pal, private val b: PadButton) : View(ctx) {
    override fun onDraw(c: Canvas) { val r = height * (if (b.color != 0) 0.46f else if (b.glyph.length > 2) 0.34f else 0.4f); WheelView.drawGlyph(c, width / 2f, height / 2f, r, b, pal) }
}

class Switch(ctx: Context, private val pal: Pal, value: Boolean) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private var t = if (value) 1f else 0f
    var on = value; set(v) { if (field != v) { field = v; ValueAnimator.ofFloat(t, if (v) 1f else 0f).apply { duration = 160; addUpdateListener { t = it.animatedValue as Float; invalidate() }; start() } } }
    override fun onDraw(c: Canvas) {
        val h = height.toFloat(); val w = width.toFloat(); val r = h / 2
        p.color = mix(pal.shellEdge, pal.accent, t); c.drawRoundRect(0f, 0f, w, h, r, r, p)
        p.color = mix(pal.panel, pal.onAccent, t); val k = h * (0.33f + 0.05f * t); c.drawCircle(r + (w - h) * t, r, k, p)
    }
}

@SuppressLint("ViewConstructor")
class Slider(ctx: Context, private val pal: Pal, private val min: Float, private val max: Float, value: Float, private val onChange: (Float) -> Unit) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private var v = value; private var grab = 0f
    private val d = resources.displayMetrics.density
    init { isFocusable = true; isClickable = true }
    private fun pad() = 13f * d
    private fun set(n: Float) { val c = n.coerceIn(min, max); if (c != v) { v = c; invalidate(); onChange(c) } }
    override fun onDraw(c: Canvas) {
        val y = height / 2f; val x0 = pad(); val x1 = width - pad(); val x = x0 + (x1 - x0) * ((v - min) / (max - min)).coerceIn(0f, 1f)
        p.style = Paint.Style.FILL
        val tk = 3.5f * d
        p.color = pal.line; c.drawRoundRect(x0, y - tk, x1, y + tk, tk, tk, p)
        p.color = pal.accent; c.drawRoundRect(x0, y - tk, x, y + tk, tk, tk, p)
        if (isFocused) { p.color = withAlpha(pal.accent, 0.3f); c.drawCircle(x, y, 17f * d, p) }
        p.color = pal.accent; c.drawCircle(x, y, (10.5f + grab * 2.5f) * d, p); p.color = pal.onAccent; c.drawCircle(x, y, 3.5f * d, p)
    }
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { parent.requestDisallowInterceptTouchEvent(true); hold(1f); at(e.x) }
            MotionEvent.ACTION_MOVE -> at(e.x)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> hold(0f)
        }
        return true
    }
    private fun at(x: Float) = set(min + (max - min) * ((x - pad()) / (width - pad() * 2)))
    private fun hold(to: Float) = ValueAnimator.ofFloat(grab, to).apply { duration = 120; addUpdateListener { grab = it.animatedValue as Float; invalidate() }; start() }
    override fun onKeyDown(k: Int, e: KeyEvent): Boolean {
        val s = (max - min) / 20f
        return when (k) { KeyEvent.KEYCODE_DPAD_LEFT -> { set(v - s); true } KeyEvent.KEYCODE_DPAD_RIGHT -> { set(v + s); true } else -> super.onKeyDown(k, e) }
    }
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info); info.className = "android.widget.SeekBar"
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_FLOAT, min, max, v)
    }
}

/** Acomoda elementos en renglones según el ancho disponible. */
class Flow(ctx: Context, private val gap: Int) : ViewGroup(ctx) {
    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws); var x = 0; var y = 0; var line = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i); if (v.visibility == GONE) continue
            measureChild(v, MeasureSpec.makeMeasureSpec(w, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            if (x > 0 && x + v.measuredWidth > w) { x = 0; y += line + gap; line = 0 }
            x += v.measuredWidth + gap; line = maxOf(line, v.measuredHeight)
        }
        setMeasuredDimension(w, y + line)
    }
    override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l; var x = 0; var y = 0; var line = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i); if (v.visibility == GONE) continue
            if (x > 0 && x + v.measuredWidth > w) { x = 0; y += line + gap; line = 0 }
            v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight); x += v.measuredWidth + gap; line = maxOf(line, v.measuredHeight)
        }
    }
}

/** Rejilla que decide sola cuántas columnas caben. */
class Grid(ctx: Context, private val minCol: Int, private val gap: Int, private val maxCols: Int = 6) : ViewGroup(ctx) {
    private fun cols(w: Int) = ((w + gap) / (minCol + gap)).coerceIn(1, maxCols)
    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws); val n = cols(w); val cw = (w - gap * (n - 1)) / n; var y = 0; var i = 0
        while (i < childCount) {
            var line = 0
            for (j in i until minOf(i + n, childCount)) { getChildAt(j).measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)); line = maxOf(line, getChildAt(j).measuredHeight) }
            for (j in i until minOf(i + n, childCount)) getChildAt(j).measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(line, MeasureSpec.EXACTLY))
            y += line + gap; i += n
        }
        setMeasuredDimension(w, (y - gap).coerceAtLeast(0))
    }
    override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l; val n = cols(w); val cw = (w - gap * (n - 1)) / n; var y = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i); val x = (i % n) * (cw + gap); v.layout(x, y, x + cw, y + v.measuredHeight)
            if (i % n == n - 1) y += v.measuredHeight + gap
        }
    }
}
