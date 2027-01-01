package com.lalocf.padcursor.wall

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.PowerManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.Choreographer
import android.view.MotionEvent
import android.view.SurfaceHolder
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadSkin
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.gl.PadFrame
import com.lalocf.padcursor.gl.PadGl
import com.lalocf.padcursor.gl.Scene
import com.lalocf.padcursor.ui.PadPose
import kotlin.math.abs
import kotlin.math.sin

/** Cómo se ve el fondo de pantalla vivo. */
data class WallLook(val style: Int = 0, val a: Int = 0xFF1B2456.toInt(), val b: Int = 0xFF5B8CFF.toInt(), val size: Float = 0.9f, val x: Float = 0f, val y: Float = 0.05f, val turn: Float = 0f, val sway: Boolean = true, val live: Boolean = true, val touch: Boolean = true, val lamp: Boolean = false) {
    val line get() = "$style,${Integer.toHexString(a)},${Integer.toHexString(b)},$size,$x,$y,$turn,${if (sway) 1 else 0},${if (live) 1 else 0},${if (touch) 1 else 0},${if (lamp) 1 else 0}"
    /** Acomoda el control en la pantalla: la posición va de orilla a orilla. */
    fun place(f: PadFrame, w: Int, h: Int) { val a = w.toFloat() / h.coerceAtLeast(1); f.zoom = size; val t = kotlin.math.tan(0.17f) / (size * minOf(1f, a / 1.36f)) * 1.06f * PadGl.FAR; f.dx = x * (t * a - 0.15f).coerceAtLeast(0f); f.dy = y * (t - 0.15f).coerceAtLeast(0f) }
    companion object {
        val STYLES = listOf("Ondas", "Luces", "Galaxia", "Olas", "Liso"); val LOOKS = listOf("Azul" to (0xFF1B2456 to 0xFF5B8CFF), "Noche" to (0xFF0B0D1E to 0xFF3A4BC8), "Uva" to (0xFF2A1452 to 0xFFB05BFF), "Atardecer" to (0xFF5A1A4A to 0xFFFF8A3D), "Mar" to (0xFF0A3A52 to 0xFF2FE0D0), "Bosque" to (0xFF12382A to 0xFF7ED321), "Fuego" to (0xFF3A0E12 to 0xFFFF5A1F), "Rosa" to (0xFF6A2450 to 0xFFFF9ECB), "Humo" to (0xFF23262F to 0xFF9AA4BC)).map { it.first to (it.second.first.toInt() to it.second.second.toInt()) }
        val now: WallLook get() = runCatching { val p = Prefs.words("fondoVivo").split(','); WallLook(p[0].toInt().coerceIn(0, 4), p[1].toLong(16).toInt(), p[2].toLong(16).toInt(), p[3].toFloat().coerceIn(0.3f, 2f), p[4].toFloat().coerceIn(-1f, 1f), p[5].toFloat().coerceIn(-1f, 1f), p[6].toFloat(), p[7] == "1", p[8] == "1", p[9] == "1", p[10] == "1") }.getOrDefault(WallLook())
    }
}

/** El control en 3D como fondo de pantalla. Solo trabaja mientras se ve. */
class PadWallpaper : WallpaperService() {
    override fun onCreateEngine(): Engine = E()
    private inner class E : Engine(), Choreographer.FrameCallback {
        private var screen: PadGl.Screen? = null; private var w = 0; private var h = 0; private var seen = false; private var due = false; private var last = 0L; private val f = PadFrame(); private val pose = PadPose(); private var look = WallLook.now
        private var yaw = 0f; private var vy = 0f; private var pitch = 0f; private var vp = 0f; private var page = 0f; private var pageNow = 0f; private var px = 0f; private var py = 0f; private var held = false; private var beat = 0f; private var drawn = false; private var saving = false
        private val changed: () -> Unit = { look = WallLook.now; drawn = false; notifyColorsChanged(); wake() }; private val pad: () -> Unit = { wake() }
        private val power = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = check() }
        private fun check() { saving = getSystemService(PowerManager::class.java).isPowerSaveMode; drawn = false; wake() }
        override fun onCreate(s: SurfaceHolder) { super.onCreate(s); live.add(this.changed); if (!isPreview) up++; setTouchEventsEnabled(true); setOffsetNotificationsEnabled(true); Pad.listen(pad); registerReceiver(power, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), RECEIVER_NOT_EXPORTED); check() }
        override fun onDestroy() { super.onDestroy(); live.remove(changed); if (!isPreview) up--; Pad.unlisten(pad); runCatching { unregisterReceiver(power) }; Choreographer.getInstance().removeFrameCallback(this); screen?.close {}; screen = null }
        override fun onSurfaceCreated(s: SurfaceHolder) { screen = PadGl.Screen(s.surface) {}; drawn = false }
        override fun onSurfaceChanged(s: SurfaceHolder, format: Int, width: Int, height: Int) { w = width; h = height; drawn = false; wake() }
        /** La superficie deja de servir al salir de aquí, así que se espera a que el motor la suelte. */
        override fun onSurfaceDestroyed(s: SurfaceHolder) { val c = screen; screen = null; if (c != null) { val done = java.util.concurrent.CountDownLatch(1); c.close { done.countDown() }; runCatching { done.await(600, java.util.concurrent.TimeUnit.MILLISECONDS) } } }
        override fun onVisibilityChanged(v: Boolean) { seen = v; last = 0L; if (v) { look = WallLook.now; drawn = false; wake() } else { Choreographer.getInstance().removeFrameCallback(this); due = false } }
        override fun onOffsetsChanged(x: Float, y: Float, xs: Float, ys: Float, xp: Int, yp: Int) { page = if (xs <= 0f || xs >= 1f) 0f else (x - 0.5f) * 46f; wake() }
        override fun onTouchEvent(e: MotionEvent) { if (!look.touch) return; val d = resources.displayMetrics.density
            when (e.actionMasked) { MotionEvent.ACTION_DOWN -> { px = e.x; py = e.y; held = true }; MotionEvent.ACTION_MOVE -> { vy += (e.x - px) / d * 5f; vp += (e.y - py) / d * 2f; px = e.x; py = e.y }; else -> held = false }; wake() }
        override fun onComputeColors() = WallpaperColors(Color.valueOf(look.a), Color.valueOf(look.b), null)
        private fun wake() { if (!due && seen && screen != null && w > 0) { due = true; Choreographer.getInstance().postFrameCallback(this) } }
        override fun doFrame(t: Long) {
            due = false; val s = screen ?: return; if (!seen || w == 0) return; val ms = SystemClock.uptimeMillis(); val dt = if (last == 0L) 0.03f else ((ms - last) / 1000f).coerceIn(0.001f, 0.06f); last = ms
            val glow = if (look.lamp && Pad.lightNow != 0) Pad.lightNow else look.b; var fast = pose.step(f, dt, ms, Pad.kind, PadSkin.now, look.b, look.live)
            if (Pad.pressed.isNotEmpty() && look.live) beat = 1f else beat *= Math.exp(-2.4 * dt).toFloat()
            yaw += vy * dt; pitch = (pitch + vp * dt).coerceIn(-50f, 50f); val r = Math.exp(-1.9 * dt).toFloat(); vy = (vy * r).coerceIn(-900f, 900f); vp *= r
            if (!held) { val near = Math.round(yaw / 360f) * 360f; val pull = if (abs(vy) < 90f) 1f - Math.exp(-2.2 * dt).toFloat() else 0f; yaw += (near - yaw) * pull; pitch -= pitch * (1f - Math.exp(-2.2 * dt).toFloat()) }; pageNow += (page - pageNow) * (1f - Math.exp(-7.0 * dt).toFloat())
            if (abs(vy) > 4f || abs(page - pageNow) > 0.2f || held) fast = true; f.yaw = look.turn + yaw + pageNow + f.rx * 9f + f.lx * 6f; f.pitch = 9f + pitch + f.ry * 7f + f.ly * 4f; if (look.sway && !saving) { f.yaw += sin(ms / 1900f) * 8f; f.pitch += sin(ms / 2600f) * 4f }
            look.place(f, w, h); f.scene = Scene(look.style, look.a, glow, beat * 0.5f, look.x, look.y)
            val want = fast || beat > 0.02f || look.sway && !saving || !drawn; if (want) { if (!s.busy) { s.draw(f.copy(), w, h); drawn = true } }
            // Quieto no gasta nada; meciéndose va a la mitad de los cuadros.
            if (want) { due = true; if (fast) Choreographer.getInstance().postFrameCallback(this) else Choreographer.getInstance().postFrameCallbackDelayed(this, if (saving) 90 else 28) }
        }
    }
    companion object {
        private val live = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>(); private var up = 0
        /** Está puesto como fondo en este momento. */
        val on get() = up > 0
        fun save(l: WallLook) { Prefs.setWords("fondoVivo", l.line); live.forEach { it() } }
        fun pick(c: Context) = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, android.content.ComponentName(c, PadWallpaper::class.java))
    }
}
