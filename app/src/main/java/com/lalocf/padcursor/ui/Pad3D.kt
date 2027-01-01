package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.Matrix
import android.os.SystemClock
import android.view.Choreographer
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.PadKind
import com.lalocf.padcursor.core.PadSkin
import com.lalocf.padcursor.core.PadViewStyle
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.gl.PadFrame
import com.lalocf.padcursor.gl.PadGl
import com.lalocf.padcursor.gl.PadModel
import com.lalocf.padcursor.gl.Part
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

/** Dibujo del control, plano o en 3D: los dos se usan igual. */
interface PadArt { var onPick: ((PadButton) -> Unit)?; var onDpad: (() -> Unit)?; var selected: PadButton? }

/** El control en vivo. En 3D si el equipo puede y así se quiere; si no, el dibujo plano de siempre. */
@SuppressLint("ViewConstructor")
class PadPicture(ctx: Context, pal: Pal, look: PadViewStyle = PadViewStyle.FULL) : FrameLayout(ctx), PadArt {
    private var art: View = if (Prefs.pad3d && look == PadViewStyle.FULL && !PadGl.failed) Pad3D(ctx, pal.accent) { swap(pal, look) }.apply { zoom = 1.3f } else ControllerView(ctx, pal, look); val solid get() = art as? Pad3D
    init { addView(art) }
    private fun swap(pal: Pal, look: PadViewStyle) = post { if (art !is ControllerView) { val old = art as PadArt; removeAllViews(); val n = ControllerView(context, pal, look); n.onPick = old.onPick; n.onDpad = old.onDpad; n.selected = old.selected; art = n; addView(n) } }
    private val a get() = art as PadArt
    override var onPick get() = a.onPick; set(v) { a.onPick = v }
    override var onDpad get() = a.onDpad; set(v) { a.onDpad = v }
    override var selected get() = a.selected; set(v) { a.selected = v }
}

/** Lleva a un dibujo lo que pasa en el control de verdad, con movimientos suaves. Lo usan la app y el fondo de pantalla. */
class PadPose {
    private val heat = FloatArray(Part.all.size)
    /** Regresa si algo sigue en movimiento. */
    fun step(f: PadFrame, dt: Float, ms: Long, k: PadKind, skin: PadSkin, accent: Int, mine: Boolean): Boolean {
        var more = false
        fun ease(v: Float, to: Float, s: Float = 22f): Float { if (abs(to - v) < 0.003f) return to; more = true; return v + (to - v) * (s * dt).coerceAtMost(1f) }
        f.kind = k; f.skin = skin; f.accent = accent; f.clock = (ms % 3_600_000L) / 1000f
        f.lx = ease(f.lx, if (mine) Pad.lx else 0f); f.ly = ease(f.ly, if (mine) Pad.ly else 0f); f.rx = ease(f.rx, if (mine) Pad.rx else 0f); f.ry = ease(f.ry, if (mine) Pad.ry else 0f); f.lt = ease(f.lt, if (mine) Pad.lt else 0f); f.rt = ease(f.rt, if (mine) Pad.rt else 0f); f.hx = ease(f.hx, if (mine) Pad.hatX.toFloat() else 0f, 30f); f.hy = ease(f.hy, if (mine) Pad.hatY.toFloat() else 0f, 30f)
        val down = if (mine) Pad.pressed else emptySet<PadButton>(); java.util.Arrays.fill(heat, 0f); for (b in down) heat[PadModel.partOf(b, k).ordinal] = 1f; if (mine && ms - Pad.touchAt < 200) { heat[Part.PAD.ordinal] = maxOf(heat[Part.PAD.ordinal], 0.35f); more = true }
        for (i in heat.indices) f.heat[i] = ease(f.heat[i], heat[i], 26f)
        f.lamp = if (Pad.lightNow != 0) Pad.lightNow else accent; f.lampK = ease(f.lampK, if (Pad.connected) 1f else 0f, 5f)
        // Las pesas de adentro giran cuando el control vibra.
        if (ms < com.lalocf.padcursor.service.Rumble.until) { f.spin = (f.spin + 1400f * dt) % 360f; more = true }
        return more
    }
}

@SuppressLint("ViewConstructor")
class Pad3D(ctx: Context, private val accent: Int, private val onFail: () -> Unit = {}) : TextureView(ctx), TextureView.SurfaceTextureListener, PadArt, Choreographer.FrameCallback {
    override var onPick: ((PadButton) -> Unit)? = null
    override var onDpad: (() -> Unit)? = null
    override var selected: PadButton? = null; set(v) { field = v; wake() }
    /** Para verlo de todos lados: se arrastra con el dedo y sigue girando un poco al soltarlo. */
    var turns = false
    /** Dentro de una página que se desliza: solo gira si el dedo va de lado, y al rato regresa a su lugar. */
    var soft = false; private var mineNow = false
    var onTap: (() -> Unit)? = null
    /** Da vueltas solo mientras nadie lo toca. */
    var idle = false; set(v) { field = v; wake() }
    /** Se mece poquito, para que se sienta vivo. */
    var sway = false; set(v) { field = v; wake() }
    /** Otro modelo u otros colores que los que se están usando. */
    var kind: PadKind? = null; set(v) { field = v; wake() }
    var skin: PadSkin? = null; set(v) { field = v; wake() }
    var scene: com.lalocf.padcursor.gl.Scene? = null; set(v) { field = v; wake() }
    /** Posición y tamaño del fondo de pantalla, para verlo antes de ponerlo. */
    var look: com.lalocf.padcursor.wall.WallLook? = null; set(v) { field = v; wake() }
    var explode = 0f; set(v) { field = v; wake() }
    var zoom = 1f; set(v) { field = v; wake() }
    var yaw = 0f; var pitch = 0f; private var vy = 0f; private var vp = 0f
    private var goYaw = Float.NaN; private var goPitch = Float.NaN
    /** Lo lleva a una posición con un movimiento suave. */
    fun aim(y: Float, p: Float) { goYaw = yaw + ((y - yaw + 540f) % 360f - 180f); goPitch = p; vy = 0f; vp = 0f; wake() }
    /** Empuje desde el joystick, en grados por segundo. */
    var pushX = 0f; var pushY = 0f
    /** Sin control conectado se ve igual de bonito: no se apaga. */
    var live = true

    private var screen: PadGl.Screen? = null; private var on = false; private val now = PadFrame(); private var last = 0L; private var heldUp = false; private var touched = 0L; private val pose = PadPose(); private var explodeNow = 0f; private var first = true
    private val listener: () -> Unit = { wake() }
    init { isOpaque = false; surfaceTextureListener = this }
    override fun onMeasure(ws: Int, hs: Int) { val w = MeasureSpec.getSize(ws); val want = (w * 0.68f).toInt(); setMeasuredDimension(w, when (MeasureSpec.getMode(hs)) { MeasureSpec.UNSPECIFIED -> want; MeasureSpec.EXACTLY -> MeasureSpec.getSize(hs); else -> minOf(want, MeasureSpec.getSize(hs)) }) }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Pad.listen(listener); wake() }
    override fun onDetachedFromWindow() { Pad.unlisten(listener); Choreographer.getInstance().removeFrameCallback(this); on = false; super.onDetachedFromWindow() }
    override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) { screen = PadGl.Screen(s as Any) { post { onFail() } }; wake() }
    override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) = wake()
    override fun onSurfaceTextureUpdated(s: SurfaceTexture) {}
    override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean { val c = screen; screen = null; if (c == null) return true; c.close { s.release() }; return false }
    override fun onVisibilityChanged(v: View, n: Int) { super.onVisibilityChanged(v, n); if (n == VISIBLE) wake() }
    fun wake() { if (!on && isAttachedToWindow) { on = true; last = 0L; Choreographer.getInstance().postFrameCallback(this) } }

    override fun doFrame(t: Long) {
        on = false; val s = screen ?: return; if (!isShown || width == 0) return; val ms = SystemClock.uptimeMillis(); val dt = if (last == 0L) 0.016f else ((ms - last) / 1000f).coerceIn(0.001f, 0.05f); last = ms; var more = false
        val f = now; f.scene = scene; if (pose.step(f, dt, ms, kind ?: Pad.kind, skin ?: PadSkin.now, accent, live)) more = true; f.picked = selected?.let { PadModel.partOf(it, f.kind) }; f.beat = 0.5f + 0.5f * sin(ms / 260f); if (f.picked != null) more = true
        fun ease(v: Float, to: Float, k: Float = 22f): Float { if (abs(to - v) < 0.003f) return to; more = true; return v + (to - v) * (k * dt).coerceAtMost(1f) }
        if (!goYaw.isNaN()) { yaw = ease(yaw, goYaw, 7f); pitch = ease(pitch, goPitch, 7f); if (yaw == goYaw && pitch == goPitch) { yaw = (yaw + 540f) % 360f - 180f; goYaw = Float.NaN } }
        else if (!heldUp) {
            if (pushX != 0f || pushY != 0f) { yaw += pushX * dt; pitch = (pitch + pushY * dt).coerceIn(-85f, 85f); more = true; touched = ms }
            if (abs(vy) > 2f || abs(vp) > 2f) { yaw += vy * dt; pitch = (pitch + vp * dt).coerceIn(-85f, 85f); val r = Math.exp(-2.6 * dt).toFloat(); vy *= r; vp *= r; more = true } else { vy = 0f; vp = 0f; if (soft && (yaw != 0f || pitch != 0f)) more = true }
            if (soft && (yaw != 0f || pitch != 0f) && vy == 0f && ms - touched > 2500) aim(0f, 0f)
            if (idle && ms - touched > 1500) { yaw += 26f * dt; pitch = ease(pitch, 12f, 1.2f); more = true }
        }
        val fast = more; if (f.skin.motion != com.lalocf.padcursor.core.Motion.STILL || scene != null) more = true; f.yaw = yaw; f.pitch = pitch; if (sway) { f.yaw += sin(ms / 1700f) * 9f; f.pitch += sin(ms / 2300f) * 4f; more = true } else if (!turns && !idle) { f.yaw += f.rx * 5f + f.lx * 3f; f.pitch += f.ry * 4f + f.ly * 2f }
        explodeNow = ease(explodeNow, explode, 8f); f.explode = explodeNow; f.zoom = if (first) zoom else ease(f.zoom, zoom * (1f - 0.2f * explodeNow), 9f); first = false; look?.let { it.place(f, width, height); f.yaw += it.turn; f.pitch += 9f }
        onFrame?.invoke(); if (!s.busy) s.draw(copy(f), width, height) else more = true
        // Si solo se mece, con 30 cuadros por segundo basta y gasta la mitad.
        if (more) { on = true; if (fast || explodeNow != explode) Choreographer.getInstance().postFrameCallback(this) else Choreographer.getInstance().postFrameCallbackDelayed(this, 26) }
    }
    /** Como se ve en este momento, para guardarlo como foto. */
    fun snap() = copy(now)
    private fun copy(a: PadFrame) = a.copy()

    // ---- Dedo
    private var px = 0f; private var py = 0f; private var ax = 0f; private var ay = 0f; private var lastT = 0L; private var spread = 0f; private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        grab?.let { return it(e) }; if (!turns && onPick == null) return false; val dens = resources.displayMetrics.density
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { px = e.x; py = e.y; ax = e.x; ay = e.y; lastT = e.eventTime; vy = 0f; vp = 0f; goYaw = Float.NaN; heldUp = turns; touched = SystemClock.uptimeMillis(); mineNow = !soft; if (turns && !soft) parent.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_POINTER_DOWN -> spread = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
            MotionEvent.ACTION_MOVE -> if (turns) {
                if (e.pointerCount > 1) { val d = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)); if (spread > 0f) zoom = (zoom * d / spread).coerceIn(0.7f, 2.6f); spread = d; px = e.x; py = e.y; return true }
                if (!mineNow) { if (abs(e.x - ax) > slop && abs(e.x - ax) > abs(e.y - ay)) { mineNow = true; parent.requestDisallowInterceptTouchEvent(true); px = e.x; py = e.y; lastT = e.eventTime }; return true }
                val dx = (e.x - px) / dens; val dy = (e.y - py) / dens; px = e.x; py = e.y; val dt = ((e.eventTime - lastT) / 1000f).coerceAtLeast(0.004f); lastT = e.eventTime; yaw += dx * 0.55f; pitch = (pitch + dy * 0.45f).coerceIn(if (soft) -30f else -85f, if (soft) 60f else 85f); vy = vy * 0.5f + dx * 0.55f / dt * 0.5f; vp = vp * 0.5f + dy * 0.45f / dt * 0.5f; wake()
            }
            MotionEvent.ACTION_POINTER_UP -> { val i = if (e.actionIndex == 0) 1 else 0; px = e.getX(i); py = e.getY(i); spread = 0f; vy = 0f; vp = 0f }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { heldUp = false; touched = SystemClock.uptimeMillis(); if (e.eventTime - lastT > 60) { vy = 0f; vp = 0f }; if (e.actionMasked == MotionEvent.ACTION_UP && hypot(e.x - ax, e.y - ay) < slop) { if (onTap != null) onTap?.invoke() else pick(e.x, e.y) }; wake() }
        }
        return true
    }
    /** Avisa en cada cuadro, para dibujar algo encima que lo siga. */
    var onFrame: (() -> Unit)? = null
    /** Si alguien más quiere los toques, como el editor de calcomanías. */
    var grab: ((MotionEvent) -> Boolean)? = null
    /** Dónde cae en la pantalla un punto del dibujo de 400 por 290. */
    fun project(x: Float, y: Float, back: Boolean): android.graphics.PointF {
        val pr = FloatArray(16); val vw = FloatArray(16); val md = FloatArray(16); val a = FloatArray(16); val b = FloatArray(16); val o = FloatArray(4); PadGl.camera(now, width, height, pr, vw, md); Matrix.multiplyMM(a, 0, vw, 0, md, 0); Matrix.multiplyMM(b, 0, pr, 0, a, 0)
        Matrix.multiplyMV(o, 0, b, 0, floatArrayOf((if (back) 200f - x else x - 200f) / 180f, (140f - y) / 180f, if (back) -0.2f else 0.2f, 1f), 0); return android.graphics.PointF((o[0] / o[3] * 0.5f + 0.5f) * width, (0.5f - o[1] / o[3] * 0.5f) * height)
    }
    /** El botón que quedó más cerca del dedo, con las mismas cuentas de la cámara. */
    private fun pick(x: Float, y: Float) {
        val go = onPick ?: return; val k = now.kind; val spots = PadGl.spotsOf(k) ?: return; val pr = FloatArray(16); val vw = FloatArray(16); val md = FloatArray(16); val a = FloatArray(16); val b = FloatArray(16); PadGl.camera(now, width, height, pr, vw, md); Matrix.multiplyMM(a, 0, vw, 0, md, 0); Matrix.multiplyMM(b, 0, pr, 0, a, 0); val o = FloatArray(4)
        fun far(p: Part): Float { val s = spots[p] ?: return Float.MAX_VALUE; Matrix.multiplyMV(o, 0, b, 0, floatArrayOf(s.x, s.y, s.z, 1f), 0); val sx = (o[0] / o[3] * 0.5f + 0.5f) * width; val sy = (0.5f - o[1] / o[3] * 0.5f) * height; return hypot(sx - x, sy - y) }
        val reach = width * 0.075f; val best = PadButton.values().filter { k.has(it) }.minByOrNull { far(PadModel.partOf(it, k)) } ?: return; val d = far(PadModel.partOf(best, k)); val c = far(Part.CROSS); if (c < reach * 1.2f && c < d) onDpad?.invoke() else if (d < reach) go(best)
    }
}
