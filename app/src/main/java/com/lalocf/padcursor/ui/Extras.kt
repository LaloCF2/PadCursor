package com.lalocf.padcursor.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Bind
import com.lalocf.padcursor.core.ClickAs
import com.lalocf.padcursor.core.Gear
import com.lalocf.padcursor.core.GearType
import com.lalocf.padcursor.core.KbStyle
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadAction
import com.lalocf.padcursor.core.PointerMode
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.motor.Motor
import com.lalocf.padcursor.service.BluetoothBattery

val GearType.icon get() = when (this) { GearType.PAD -> R.drawable.ic_gamepad; GearType.KEYBOARD -> R.drawable.ic_keyboard; GearType.MOUSE -> R.drawable.ic_mouse }

// ---------------------------------------------------------------- Modo avanzado
private fun motorText() = when (Motor.state) {
    Motor.State.MISSING -> "Falta instalar Shizuku"
    Motor.State.STOPPED -> "Shizuku está apagado"
    Motor.State.ASK -> "Falta tu permiso"
    Motor.State.STARTING -> "Conectando"
    Motor.State.READY -> if (Prefs.motor) "Activo" else "Listo, pero apagado"
}
/** Fila que muestra en qué va el modo avanzado y abre sus pasos. */
fun MainActivity.motorRow(): View = kit.link("Modo avanzado", motorText() + ". Cursor del sistema, barras de DeX y giro en los juegos.", if (Motor.ready) R.drawable.ic_rocket else R.drawable.ic_chip) { motorSheet() }

fun MainActivity.motorSheet() {
    val k = kit; val st = Motor.state
    fun step(n: Int, done: Boolean, title: String, sub: String, btn: View?) = k.row().apply {
        gravity = Gravity.TOP; setPadding(k.dp(18), k.dp(15), k.dp(18), k.dp(15))
        addView(FrameLayout(this@motorSheet).apply { background = k.shape(if (done) pal.accent else pal.raised, 16); addView(if (done) k.icon(R.drawable.ic_check, pal.onAccent, 18) else k.text("$n", 16, face = Fonts.bold), FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)) }, LinearLayout.LayoutParams(k.dp(30), k.dp(30)))
        addView(k.col(k.text(title, 16.5, face = Fonts.bold)).apply { addView(k.note(sub), k.lp(top = 4)); if (!done) btn?.let { addView(it, LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(12) }) } }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(14) })
    }
    val body = k.col(k.note("Android no deja que una app común mueva el mouse de verdad. Shizuku es una app gratuita que presta ese permiso sin root. Todo lo demás de PadCursor funciona sin ella.")).apply {
        addView(k.panel(
            step(1, st != Motor.State.MISSING, "Instala Shizuku", "Está en Play Store.", k.button("Abrir Play Store", R.drawable.ic_add) { go(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${Motor.SHIZUKU}"))) }),
            step(2, st != Motor.State.MISSING && st != Motor.State.STOPPED, "Enciéndela", "En Shizuku elige Iniciar mediante depuración inalámbrica y sigue sus pasos. Necesitas estar en Wi-Fi. Si reinicias el teléfono, hay que encenderla otra vez.",
                k.button("Abrir Shizuku", R.drawable.ic_rocket) { packageManager.getLaunchIntentForPackage(Motor.SHIZUKU)?.let { go(it) } ?: android.widget.Toast.makeText(this@motorSheet, "Primero instálala", android.widget.Toast.LENGTH_SHORT).show() }),
            step(3, st == Motor.State.READY || st == Motor.State.STARTING, "Dale permiso a PadCursor", "Toca el botón y elige Permitir siempre.", k.button("Dar permiso", R.drawable.ic_check, Kit.Btn.MAIN) { Motor.ask() }),
        ), k.lp(top = 14))
        if (st == Motor.State.READY) addView(k.panel(k.toggle("Usar el modo avanzado", "Apágalo si alguna app se comporta raro.", Prefs.motor) { Prefs.motor = it }), k.lp(top = 12))
        setPadding(0, 0, 0, k.dp(12))
    }
    openSheet("Modo avanzado", body)
}

/** Opciones de qué cursor mover y cómo hace clic. */
fun MainActivity.pointerPanel(redo: () -> Unit): View = kit.run {
    val rows = arrayListOf(motorRow())
    if (Motor.ready) {
        rows.add(pick("Cursor", PointerMode.values().toList(), Prefs.pointer, { it.title }, if (Prefs.pointer == PointerMode.SYSTEM) "Mueves la flecha de Android: cambia de forma sola y sirve en todo DeX. La cruceta manda las teclas de dirección." else "El tuyo, con tu forma y color, pero Android lo siente como un mouse: salen la barra de tareas y los botones de la ventana.") { Prefs.pointer = it; redo() })
        if (Prefs.pointer == PointerMode.APP) rows.add(pick("El clic actúa como", ClickAs.values().toList(), Prefs.clickAs, { it.title }, "Automático: mouse en monitor y TV, dedo en teléfono y tablet.") { Prefs.clickAs = it })
    } else rows.add(toggle("Sacar las barras al empujar la orilla", "En un monitor, empuja el cursor contra el borde de arriba o de abajo. Con el modo avanzado sale con solo acercarte.", Prefs.edges) { Prefs.edges = it })
    panel(*rows.toTypedArray())
}

// ---------------------------------------------------------------- Equipos
fun MainActivity.gearPanel(redo: () -> Unit): View {
    val k = kit
    val rows = Gear.all.map { g ->
        k.row(k.icon(g.type.icon, if (g.on) pal.accentText else pal.soft, 26), k.col(k.ellipsized(k.text(g.name, 16.5, face = Fonts.medium))).apply {
            addView(k.note(g.type.title + (g.batteryText?.let { ", batería $it" } ?: "") + if (g.type == GearType.PAD && !g.on) ", sin usar" else ""), k.lp(top = 3)); layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(15) }
        }, k.icon(R.drawable.ic_right, pal.soft, 24)).apply { setPadding(k.dp(18), k.dp(14), k.dp(14), k.dp(14)); background = k.pressable(null, 14); isClickable = true; isFocusable = true; setOnClickListener { gearSheet(g, redo) } }
    }
    val all = if (rows.isEmpty()) listOf(k.missing("Nada conectado. Sirven controles, teclados y ratones por cable, con receptor o por Bluetooth.")) else rows
    val ask = if (Gear.all.any { it.battery < 0 } && !BluetoothBattery.allowed(this)) listOf(k.link("Ver la batería por Bluetooth", "Android pide el permiso de dispositivos cercanos. Con él se lee la de los controles de Xbox.", R.drawable.ic_battery) { requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 5) }) else emptyList()
    return k.panel(*(all + ask).toTypedArray())
}

fun MainActivity.gearSheet(g: Gear, redo: () -> Unit) {
    val k = kit; val dark = Pal(true, pal.accent, Prefs.backdrop); val rad = k.dp(26).toFloat()
    val body = k.col().apply { setPadding(0, 0, 0, k.dp(12)) }
    val art: View = when (g.type) { GearType.PAD -> ControllerView(this, dark); GearType.KEYBOARD -> KeyboardArt(this, dark); GearType.MOUSE -> MouseArt(this, dark).also { mouseArt = it } }
    val pin = (Waves(this, pal.deep, pal.accent, FloatArray(8) { rad }).apply { val m = k.dp(18); addView(art, FrameLayout.LayoutParams(-1, k.dp(160)).apply { setMargins(m, m, m, m) }) })
    val rows = ArrayList<View>()
    g.batteryText?.let { b0 -> rows.add(k.padded(k.row(BatteryView(this, pal.ink, pal.panel).apply { layoutParams = LinearLayout.LayoutParams(k.dp(40), k.dp(20)) }, k.live(16.5, face = Fonts.medium) { "Batería ${g.batteryText ?: b0}" }.apply { setPadding(k.dp(14), 0, 0, 0) }))) }
    when (g.type) {
        GearType.PAD -> {
            rows.add(k.toggle("Usar con PadCursor", "Puedes tener varios a la vez: manda el que toques. Apaga los que no quieras.", g.on) { Prefs.gearOff = if (it) Prefs.gearOff - g.key else Prefs.gearOff + g.key; Pad.refreshDevices(); redo() })
            rows.add(k.link("Ajustes del control", "Botones, luz, vibración y más.", R.drawable.ic_tune) { closeSheet(); show(Tab.PAD) })
        }
        GearType.KEYBOARD -> {
            rows.add(k.toggle("Usar también el teclado en pantalla", "Normalmente se esconde mientras hay uno de verdad.", Prefs.kbWithPhysical) { Prefs.kbWithPhysical = it })
            rows.add(k.link("Idioma y distribución", "Se eligen en los ajustes de Android.", R.drawable.ic_keyboard) { go(Intent(Settings.ACTION_HARD_KEYBOARD_SETTINGS)) })
            if (Pad.idOf(g.device) in Prefs.gearKeys) rows.add(k.link("Esto no es un teclado", "Quitarlo de la lista hasta que presiones otra letra en él.", R.drawable.ic_close) { Prefs.gearKeys = Prefs.gearKeys - Pad.idOf(g.device); Gear.refresh(); closeSheet(); redo() })
        }
        GearType.MOUSE -> {
            fun side(back: Boolean, t: String) = (Prefs.mouseSide(back)).let { b -> k.link(t, b?.title(this) ?: "Como lo trae Android", if (back) R.drawable.ic_left else R.drawable.ic_right) { pickBind(t, b ?: Bind.of(PadAction.NONE), hold = true) { Prefs.setMouseSide(back, it) } } }
            rows.add(side(true, "Botón lateral de atrás")); rows.add(side(false, "Botón lateral de adelante"))
            rows.add(k.padded(k.note("Mueve el ratón y haz clic en esta pantalla para ver cómo responde. Mientras esté conectado, el pad táctil del control lo maneja Android.")))
        }
    }
    body.addView(k.panel(*rows.toTypedArray()), k.lp(top = 12))
    openSheet(g.name, body, pin); onSheetClosed = { mouseArt = null }
}

// ---------------------------------------------------------------- Estilos de teclado
fun MainActivity.kbStyles(redo: () -> Unit): View {
    val k = kit; val line = k.row()
    fun on(s: KbStyle) = s.theme == Prefs.kbTheme && s.shape == Prefs.kbShape && s.keys == Prefs.kbKeys && s.layout == Prefs.kbLayout
    val sc = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(line) }
    KbStyle.values().forEachIndexed { i, s ->
        val sel = on(s)
        val v = k.col().apply {
            addView(KbThumb(this@kbStyles, s), LinearLayout.LayoutParams(k.dp(142), k.dp(78))); addView(k.text(s.title, 14.5, if (sel) pal.accentText else pal.ink, Fonts.bold).apply { setPadding(k.dp(3), k.dp(9), 0, 0) })
            setPadding(k.dp(9), k.dp(9), k.dp(9), k.dp(11)); background = k.pressable(k.shape(pal.panel, 20, if (sel) pal.accent else pal.panel, 2), 20); isClickable = true; isFocusable = true; contentDescription = "Estilo ${s.title}"; isSelected = sel
            setOnClickListener { Prefs.kbTheme = s.theme; Prefs.kbShape = s.shape; Prefs.kbKeys = s.keys; Prefs.kbLayout = s.layout; redo() }
        }
        line.addView(v, LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) leftMargin = k.dp(10) })
        if (sel) sc.post { sc.scrollTo((v.left - k.dp(40)).coerceAtLeast(0), 0) }
    }
    return sc
}
