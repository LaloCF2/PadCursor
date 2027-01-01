package com.lalocf.padcursor.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.text.TextPaint
import android.text.TextUtils
import android.util.Patterns
import android.view.MotionEvent
import android.view.View
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.ui.Fonts
import com.lalocf.padcursor.ui.Pal

/** Qué hacer con lo copiado. PadCursor no usa internet: cada opción se lo pasa a la app que ya sabe hacerlo. */
class Use(val title: String, val icon: Int, val go: List<Intent>) {
    companion object {
        private const val TRANSLATE = "com.google.android.apps.translate"
        fun of(t: String): List<Use> {
            val s = t.trim(); val l = ArrayList<Use>(); val one = s.length < 400
            val link = Patterns.WEB_URL.matcher(s).let { m -> var r: String? = null; while (r == null && m.find()) if ('@' !in s.substring((m.start() - 1).coerceAtLeast(0), m.end()) && (m.group().contains("://") || Regex("\\.[a-z]{2,}(/|$)", RegexOption.IGNORE_CASE).containsMatchIn(m.group()))) r = m.group(); r }
            val mail = Patterns.EMAIL_ADDRESS.matcher(s).let { if (it.find()) it.group() else null }; val phone = Regex("(?<![\\d.,$])\\+?\\d[\\d ()-]{7,16}\\d(?![\\d.,])").find(s)?.value?.takeIf { v -> v.count { it.isDigit() } in 8..13 }
            val place = one && Regex("\\b(calle|av\\.?|avenida|blvd\\.?|boulevard|col\\.?|colonia|carretera|street|avenue|road|c\\.p\\.)\\b", RegexOption.IGNORE_CASE).containsMatchIn(s) && s.any { it.isDigit() }
            if (link != null) l.add(Use("Abrir", R.drawable.ic_open, listOf(Intent(Intent.ACTION_VIEW, Uri.parse(if ("://" in link) link else "https://$link")))))
            if (phone != null) l.add(Use("Llamar", R.drawable.ic_call, listOf(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(phone.filter { it.isDigit() || it == '+' }))))))
            if (mail != null) l.add(Use("Escribirle", R.drawable.ic_mail, listOf(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$mail")))))
            if (place) l.add(Use("Ver en el mapa", R.drawable.ic_map, listOf(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(s))))))
            val to = java.util.Locale.getDefault().language.ifEmpty { "es" }; val q = Uri.encode(s.take(1500))
            if (s != link && s != mail) l.add(Use("Traducir", R.drawable.ic_translate, listOf(Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain").setPackage(TRANSLATE).putExtra(Intent.EXTRA_PROCESS_TEXT, s).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true), Intent(Intent.ACTION_VIEW, Uri.parse("https://translate.google.com/?sl=auto&tl=$to&op=translate&text=$q")))))
            if (one) l.add(Use("Buscar", R.drawable.ic_search, listOf(Intent(Intent.ACTION_WEB_SEARCH).putExtra(android.app.SearchManager.QUERY, s), Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$q")))))
            l.add(Use("Compartir", R.drawable.ic_share, listOf(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t), null)))); return l
        }
    }
}

/** Barrita que sale al copiar. Se usa con el cursor, o con la cruceta y el botón de clic; si no se toca, se va sola. */
@SuppressLint("ViewConstructor")
class CopyBar(ctx: Context, private val text: String, private val u: Float, private val most: Float, private val done: (Use?) -> Unit) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG); private val pal = Pal(true, Prefs.color, Prefs.backdrop); val uses = Use.of(text); private val at = Array(uses.size) { RectF() }; private val icons = uses.map { ctx.getDrawable(it.icon)!!.mutate() }
    /** La opción elegida con la cruceta; -1 mientras no se ha usado. */
    var sel = -1; private set
    private var size = 31f; private val cellH get() = 88f * u; private val head get() = 62f * u; private val pad get() = 18f * u; var wide = 0; private set; val high get() = (head + cellH + pad).toInt(); private var words = true
    private fun cell(i: Int) = if (words) tp.measureText(uses[i].title) + 96f * u else 96f * u
    private val leave = Runnable { done(null) }
    init { Fonts.load(ctx); tp.typeface = Fonts.medium; fun full(): Float { tp.textSize = size * u; return uses.indices.sumOf { cell(it).toDouble() }.toFloat() + pad * 2 + 8f * u * (uses.size - 1) }; while (full() > most && size > 22f) size -= 1f; if (full() > most) { words = false; size = 28f }; wide = full().coerceAtLeast(360f * u).toInt(); stay(); alpha = 0f; translationY = -24f * u; animate().alpha(1f).translationY(0f).setDuration(170).start(); contentDescription = "Qué hacer con lo copiado: " + uses.joinToString { it.title } }
    private fun stay(ms: Long = 5500) { removeCallbacks(leave); postDelayed(leave, ms) }
    fun step(d: Int) { sel = if (sel < 0) (if (d > 0) 0 else uses.size - 1) else (sel + d + uses.size) % uses.size; stay(8000); invalidate() }
    fun press() { removeCallbacks(leave); done(uses.getOrNull(sel)) }
    override fun onDetachedFromWindow() { removeCallbacks(leave); super.onDetachedFromWindow() }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); p.style = Paint.Style.FILL; p.color = pal.bg; c.drawRoundRect(0f, 0f, w, h, 40f * u, 40f * u, p)
        tp.textSize = 27f * u; tp.typeface = Fonts.text; tp.color = pal.soft; val say = TextUtils.ellipsize(text.replace('\n', ' ').trim(), tp, w - 64f * u, TextUtils.TruncateAt.END); c.drawText(say, 0, say.length, 32f * u, 42f * u, tp)
        tp.textSize = size * u; tp.typeface = Fonts.medium; var x = pad; val extra = ((w - pad * 2 - 8f * u * (uses.size - 1) - uses.indices.sumOf { cell(it).toDouble() }.toFloat()) / uses.size).coerceAtLeast(0f)
        for (i in uses.indices) { val cw = cell(i) + extra; at[i].set(x, head, x + cw, head + cellH); val on = i == sel; p.color = if (on) pal.accent else pal.raised; c.drawRoundRect(at[i], 30f * u, 30f * u, p); val fg = if (on) pal.onAccent else pal.ink; val ic = 40f * u; val tw = if (words) tp.measureText(uses[i].title) + 12f * u else 0f; val ix = x + (cw - ic - tw) / 2
            icons[i].apply { setTint(if (on) fg else pal.accentText); setBounds(ix.toInt(), (head + (cellH - ic) / 2).toInt(), (ix + ic).toInt(), (head + (cellH + ic) / 2).toInt()); draw(c) }; if (words) { tp.color = fg; c.drawText(uses[i].title, ix + ic + 12f * u, head + cellH / 2 + tp.textSize * 0.35f, tp) }; x += cw + 8f * u }
    }
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean { val i = at.indexOfFirst { it.contains(e.x, e.y) }; when (e.actionMasked) { MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> { if (i >= 0 && i != sel) { sel = i; invalidate() }; stay() }; MotionEvent.ACTION_UP -> if (i >= 0) { sel = i; press() } }; return true }
}
