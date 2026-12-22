package com.lalocf.padcursor.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Desplaza sin interrupciones, como una banda sin fin: antes de que un dedo llegue a la orilla ya bajó otro
 * que sigue al mismo paso, y entonces el primero se levanta. Los trazos se mandan por adelantado (siempre hay uno
 * esperando mientras otro se ejecuta), así que entre uno y otro no queda ningún hueco.
 */
class ScrollFinger(private val service: AccessibilityService) {
    private val main = Handler(Looper.getMainLooper())
    private class Finger(var x: Int, var y: Int) { var stroke: StrokeDescription? = null; var fx = 0f; var fy = 0f }
    private var a: Finger? = null; private var b: Finger? = null
    private var flying = 0; private var epoch = 0
    private var vx = 0f; private var vy = 0f; private var tx = 0f; private var ty = 0f
    private var ending = false; private var glideOut = false
    private var display = 0; private val area = RectF(); private var ox = 0f; private var oy = 0f; private var slop = 0f
    var onCancelled: (() -> Unit)? = null
    /** Trazos que Android sí ejecutó. */
    var moved = 0; private set
    val active get() = a != null || flying > 0

    /** Empieza en (x, y), en coordenadas de la zona; ox y oy la llevan a coordenadas de pantalla. */
    fun start(displayId: Int, x: Float, y: Float, zone: RectF, ox: Float, oy: Float, slop: Float) {
        if (active) return
        display = displayId; area.set(zone); this.ox = ox; this.oy = oy; this.slop = slop
        a = Finger(x.toInt().coerceIn(zone.left.toInt(), zone.right.toInt()), y.toInt().coerceIn(zone.top.toInt(), zone.bottom.toInt())); b = null
        vx = 0f; vy = 0f; tx = 0f; ty = 0f; ending = false; first = true; resting = false; main.removeCallbacks(rested)
        pump()
    }
    private var first = true

    /** Velocidad pedida, en píxeles por segundo. */
    fun speed(x: Float, y: Float) { tx = x; ty = y; if (!ending) pump() }
    /** Suelta. Con inercia, la lista sigue sola como al aventarla. */
    fun stop(inertia: Boolean) { if (a == null || ending) return; ending = true; glideOut = inertia && hypot(vx, vy) > 500f; tx = 0f; ty = 0f; pump() }
    fun reset() { epoch++; a = null; b = null; flying = 0; ending = false; resting = false; main.removeCallbacks(rested) }

    private var resting = false
    private val rested = Runnable { resting = false; pump() }
    private fun pump() { while (flying < 2 && a != null && !resting) step() }

    private fun step() {
        val f = a ?: return
        val g = GestureDescription.Builder().setDisplayId(display)
        if (f.stroke == null) { // Bajar y vencer la tolerancia, para que el movimiento empiece de inmediato
            val s = StrokeDescription(Path().apply { moveTo(f.x + ox, f.y + oy) }, 0, 8, true); f.stroke = s; g.addStroke(s); send(g); return
        }
        val k = if (ending) 0.55f else 0.4f
        if (!(ending && glideOut)) { vx += (tx - vx) * k; vy += (ty - vy) * k }
        val dt = T / 1000f
        var dx = vx * dt; var dy = vy * dt
        if (first && (tx != 0f || ty != 0f)) { first = false; if (abs(tx) > abs(ty)) dx += Math.signum(tx) * slop else dy += Math.signum(ty) * slop }
        val done = ending && (glideOut || hypot(vx, vy) < 40f)
        val second = b
        // Android rechaza un trazo que no mueve nada: si todavía no se junta un pixel, el dedo solo espera.
        if (!done && second == null && (f.fx + dx).toInt() == 0 && (f.fy + dy).toInt() == 0) { f.fx += dx; f.fy += dy; resting = true; main.postDelayed(rested, T); return }
        if (second != null) {   // Ya van dos: el primero se despide sin moverse aparte
            advance(g, f, dx, dy, false); advance(g, second, dx, dy, !done); a = if (done) null else second; b = null
        } else {
            advance(g, f, dx, dy, !done)
            if (done) a = null
            else if (f.x + dx * 3 < area.left || f.x + dx * 3 > area.right || f.y + dy * 3 < area.top || f.y + dy * 3 > area.bottom) {
                // El relevo entra por el lado contrario, corrido un poco para que no se confundan. Baja un milisegundo
                // después: Android no admite un dedo nuevo en el mismo instante en que continúa otro.
                val side = abs(dx) > abs(dy)
                val nx = if (side) (if (dx < 0) area.right - 1 else area.left + 1) else (f.x + 90f).let { if (it > area.right) f.x - 90f else it }
                val ny = if (side) (f.y + 90f).let { if (it > area.bottom) f.y - 90f else it } else (if (dy < 0) area.bottom - 1 else area.top + 1)
                val n = Finger(nx.toInt(), ny.toInt()); val s = StrokeDescription(line(n, n.x + dx.toInt(), n.y + dy.toInt()), 1, T - 1, true); n.x += dx.toInt(); n.y += dy.toInt(); n.stroke = s; g.addStroke(s); b = n
            }
        }
        send(g)
    }
    private fun line(f: Finger, x: Int, y: Int) = Path().apply { moveTo(f.x + ox, f.y + oy); if (x != f.x || y != f.y) lineTo(x + ox, y + oy) }
    private fun advance(g: GestureDescription.Builder, f: Finger, dx: Float, dy: Float, more: Boolean) {
        f.fx += dx; f.fy += dy; val ix = f.fx.toInt(); val iy = f.fy.toInt(); f.fx -= ix; f.fy -= iy
        // Android exige que cada trazo empiece justo donde terminó el anterior: por eso todo va en enteros.
        val x = (f.x + ix).coerceAtLeast(-ox.toInt()); val y = (f.y + iy).coerceAtLeast(-oy.toInt())
        val s = f.stroke!!.continueStroke(line(f, x, y), 0, T, more); f.x = x; f.y = y; f.stroke = s; g.addStroke(s)
    }
    private fun send(g: GestureDescription.Builder) {
        val e = epoch; flying++; val n = ++sent; val t0 = android.os.SystemClock.uptimeMillis()
        val ok = service.dispatchGesture(g.build(), object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { if (e == epoch) { flying--; moved++; pump() } }
            override fun onCancelled(d: GestureDescription?) { if (e == epoch) { cuts("trazo $n a los ${android.os.SystemClock.uptimeMillis() - t0} ms, pantalla $display"); reset(); onCancelled?.invoke() } }
        }, main)
        if (!ok) main.post { if (e == epoch) { reset(); onCancelled?.invoke() } }
    }
    private var sent = 0; private var noted = 0
    private fun cuts(s: String) { if (noted++ < 12) com.lalocf.padcursor.core.Report.note("Banda cortada: $s") }
    private companion object { const val T = 16L }
}
