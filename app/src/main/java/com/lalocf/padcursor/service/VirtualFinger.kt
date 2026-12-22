package com.lalocf.padcursor.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.PointF
import android.os.Handler
import android.os.Looper

/**
 * Un dedo virtual: baja, se mueve y sube como un toque real.
 * Android solo acepta gestos completos, así que se van encadenando trazos cortos con continueStroke;
 * cada trazo sale cuando termina el anterior. Las coordenadas van en enteros porque el sistema exige
 * que un trazo empiece exactamente donde acabó el otro.
 */
class VirtualFinger(private val service: AccessibilityService) {
    private val main = Handler(Looper.getMainLooper())
    private var stroke: GestureDescription.StrokeDescription? = null
    private var inFlight = false
    private var wantDown = false
    private var wantUp = false
    private var queued: (() -> Unit)? = null
    private var curX = 0; private var curY = 0
    private var toX = 0; private var toY = 0
    private var display = 0
    private var token = 0; private var noted = 0

    /** Se llama si Android corta el toque (por ejemplo, porque alguien tocó la pantalla). */
    var onCancelled: (() -> Unit)? = null
    /** El toque que empezó con down() terminó bien. */
    var onLifted: (() -> Unit)? = null
    private var failed: (() -> Unit)? = null

    val busy get() = inFlight || stroke != null || wantDown
    /** Hay otro toque esperando a que termine este. */
    val waiting get() = queued != null

    fun down(displayId: Int, x: Float, y: Float) {
        if (busy) { up(); queued = { down(displayId, x, y) }; return }
        display = displayId
        curX = px(x); curY = px(y); toX = curX; toY = curY
        wantDown = true; wantUp = false
        pump()
    }

    fun move(x: Float, y: Float) { toX = px(x); toY = px(y); pump() }

    fun up() {
        val q = queued
        if (q != null && !wantUp) queued = null
        wantUp = true
        // Si soltaron antes de que el toque en cola empezara, se hace bajar y subir.
        if (q != null) queued = { q(); wantUp = true; pump() }
        pump()
    }

    /** Gesto de una sola pieza (doble clic, clic largo, zoom). */
    fun play(displayId: Int, vararg strokes: GestureDescription.StrokeDescription, onFail: () -> Unit = {}) {
        if (busy) { up(); queued = { play(displayId, *strokes, onFail = onFail) }; return }
        failed = onFail
        val b = GestureDescription.Builder().setDisplayId(displayId)
        strokes.forEach { b.addStroke(it) }
        inFlight = true
        send(b.build()) { failed = null; finish() }
    }

    /** Repite un arrastre completo: baja, espera si hacía falta clic largo, recorre los puntos y suelta. */
    fun replay(displayId: Int, points: List<PointF>, holdMs: Long, moveMs: Long, onFail: () -> Unit) {
        if (busy) { up(); queued = { replay(displayId, points, holdMs, moveMs, onFail) }; return }
        failed = onFail; inFlight = true
        val x = px(points[0].x).toFloat(); val y = px(points[0].y).toFloat()
        val first = GestureDescription.StrokeDescription(Path().apply { moveTo(x, y) }, 0, holdMs.coerceAtLeast(16), true)
        send(GestureDescription.Builder().setDisplayId(displayId).addStroke(first).build()) {
            val path = Path().apply { moveTo(x, y); points.drop(1).forEach { lineTo(px(it.x).toFloat(), px(it.y).toFloat()) } }
            val second = first.continueStroke(path, 0, moveMs, true)
            send(GestureDescription.Builder().setDisplayId(displayId).addStroke(second).build()) {
                val end = points.last()
                val last = second.continueStroke(Path().apply { moveTo(px(end.x).toFloat(), px(end.y).toFloat()) }, 0, 90, false)
                send(GestureDescription.Builder().setDisplayId(displayId).addStroke(last).build()) { failed = null; finish() }
            }
        }
    }

    fun reset() { token++; stroke = null; inFlight = false; wantDown = false; wantUp = false; queued = null }

    private fun px(v: Float) = Math.round(v).coerceAtLeast(0)

    private fun pump() {
        if (inFlight) return
        val path = Path().apply { moveTo(curX.toFloat(), curY.toFloat()) }
        val s = stroke
        val next = if (s == null) {
            if (!wantDown) return
            wantDown = false
            GestureDescription.StrokeDescription(path, 0, 12, true)
        } else {
            val moved = toX != curX || toY != curY
            if (!moved && !wantUp) return
            if (moved) path.lineTo(toX.toFloat(), toY.toFloat())
            // Mover y soltar van en trazos distintos: así no sale disparado como un "aventón".
            val last = wantUp && !moved
            curX = toX; curY = toY
            s.continueStroke(path, 0, if (last) 20 else 12, !last)
        }
        val closing = s != null && !next.willContinue()
        stroke = next
        inFlight = true
        send(GestureDescription.Builder().setDisplayId(display).addStroke(next).build()) {
            if (closing) { stroke = null; wantUp = false; onLifted?.invoke(); finish() } else { inFlight = false; pump() }
        }
    }

    private fun finish() {
        inFlight = false
        val q = queued; queued = null
        q?.invoke()
    }

    private fun send(g: GestureDescription, done: () -> Unit) {
        val mine = ++token; val t0 = android.os.SystemClock.uptimeMillis()
        val ok = service.dispatchGesture(g, object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { if (mine == token) done() }
            override fun onCancelled(d: GestureDescription?) { if (mine == token) { if (noted++ < 12) com.lalocf.padcursor.core.Report.note("Toque cortado: a los ${android.os.SystemClock.uptimeMillis() - t0} ms, sigue ${g.getStroke(0).willContinue()}, pantalla $display"); abort() } }
        }, main)
        if (!ok) main.post { if (mine == token) abort() }
    }

    private fun abort() { val f = failed; failed = null; reset(); if (f != null) f() else onCancelled?.invoke() }

    companion object {
        fun tap(x: Float, y: Float, start: Long, duration: Long) =
            GestureDescription.StrokeDescription(Path().apply { moveTo(x.coerceAtLeast(0f), y.coerceAtLeast(0f)) }, start, duration)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float, duration: Long) =
            GestureDescription.StrokeDescription(Path().apply {
                moveTo(x1.coerceAtLeast(0f), y1.coerceAtLeast(0f)); lineTo(x2.coerceAtLeast(0f), y2.coerceAtLeast(0f))
            }, 0, duration)
    }
}
