package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.graphics.Outline
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.gl.Scene
import com.lalocf.padcursor.wall.PadWallpaper
import com.lalocf.padcursor.wall.WallLook

/** El control de fondo de pantalla: se acomoda en una copia chica de la pantalla. */
@SuppressLint("ClickableViewAccessibility")
fun MainActivity.wallTool(body: LinearLayout, again: () -> Unit) {
    val k = kit; fun add(v: View, top: Int = 14) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
    var look = WallLook.now
    val m = windowManager.maximumWindowMetrics.bounds; val ratio = m.width().toFloat() / m.height(); val high = k.dp(if (resources.configuration.screenHeightDp < 560) 220 else 340); val wide = (high * ratio).toInt().coerceAtMost(resources.displayMetrics.widthPixels - k.dp(64))
    val pad = Pad3D(this, look.b).apply { sway = look.sway; contentDescription = "Cómo se va a ver. Arrastra el control para acomodarlo" }; val frame = FrameLayout(this).apply { addView(pad, FrameLayout.LayoutParams(-1, -1)); outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, k.dp(26).toFloat()) }; clipToOutline = true }
    fun show() { pad.look = look; pad.scene = Scene(look.style, look.a, if (look.lamp && Pad.lightNow != 0) Pad.lightNow else look.b, 0f, look.x, look.y); pad.sway = look.sway; pad.wake() }
    fun put(l: WallLook) { look = l; PadWallpaper.save(l); show() }
    var px = 0f; var py = 0f; var span = 0f
    pad.grab = { e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pad.parent.requestDisallowInterceptTouchEvent(true); px = e.x; py = e.y }
            MotionEvent.ACTION_POINTER_DOWN -> span = kotlin.math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
            MotionEvent.ACTION_MOVE -> if (e.pointerCount > 1) { val d = kotlin.math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)); if (span > 0f) look = look.copy(size = (look.size * d / span).coerceIn(0.35f, 1.8f)); span = d; px = e.x; py = e.y; show() } else { look = look.copy(x = (look.x + (e.x - px) / pad.width * 2f).coerceIn(-1f, 1f), y = (look.y - (e.y - py) / pad.height * 2f).coerceIn(-1f, 1f)); px = e.x; py = e.y; show() }
            MotionEvent.ACTION_POINTER_UP -> { val i = if (e.actionIndex == 0) 1 else 0; px = e.getX(i); py = e.getY(i); span = 0f }
            else -> put(look)
        }; true
    }
    add(FrameLayout(this).apply { addView(frame, FrameLayout.LayoutParams(wide, high, Gravity.CENTER_HORIZONTAL)) }); show()
    add(k.note("Arrastra el control para acomodarlo, con dos dedos cambia de tamaño.").apply { gravity = Gravity.CENTER }, 10)
    add(FrameLayout(this).apply { addView(k.button("Ponerlo de fondo", R.drawable.ic_wall, Kit.Btn.MAIN) { runCatching { startActivity(PadWallpaper.pick(this@wallTool)) }.onFailure { Toast.makeText(this@wallTool, "Este equipo no permite fondos vivos", Toast.LENGTH_SHORT).show() } }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL)) })
    add(k.panel(k.pick("Fondo", WallLook.STYLES.indices.toList(), look.style, { WallLook.STYLES[it] }) { put(look.copy(style = it)) }, k.padded(k.col(k.text("Colores", 16.5, face = Fonts.medium)).apply { addView(k.choices(WallLook.LOOKS, WallLook.LOOKS.firstOrNull { it.second.first == look.a && it.second.second == look.b } ?: WallLook.LOOKS[0], { it.first }) { put(look.copy(a = it.second.first, b = it.second.second)) }, k.lp(top = 10)); addView(k.text("Fondo", 14, pal.soft), k.lp(top = 14)); addView(HueBar(this@wallTool, pal, look.a, true) { c, _ -> put(look.copy(a = c)) }, k.lp(top = 4)); addView(k.text("Brillo", 14, pal.soft), k.lp(top = 10)); addView(HueBar(this@wallTool, pal, look.b, true) { c, _ -> put(look.copy(b = c)) }, k.lp(top = 4)) }), k.toggle("Brillo del color de tu control", "Cuando tu control trae luz de colores.", look.lamp) { put(look.copy(lamp = it)) }))
    add(k.panel(k.slider("Hacia dónde mira", -60f, 60f, look.turn, { "${it.toInt()}°" }) { put(look.copy(turn = it)) }, k.toggle("Que se meza", "Apagado se queda quieto y no gasta nada.", look.sway) { put(look.copy(sway = it)) }, k.toggle("Que siga a tu control", "Se mueve con lo que presionas y el fondo late.", look.live) { put(look.copy(live = it)) }, k.toggle("Girarlo con el dedo", "Al pasar el dedo por la pantalla de inicio.", look.touch) { put(look.copy(touch = it)) }, k.link("Cambiar los colores del control", null, R.drawable.ic_palette) { closeSheet(false); studio() }))
    add(k.note("Solo trabaja mientras se ve: con una app abierta o la pantalla apagada no gasta. Con el ahorro de batería puesto, baja el movimiento."), 12)
}
