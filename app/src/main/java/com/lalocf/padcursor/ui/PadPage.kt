package com.lalocf.padcursor.ui

import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Bind
import com.lalocf.padcursor.core.Combo
import com.lalocf.padcursor.core.PerPad
import com.lalocf.padcursor.core.Dir
import com.lalocf.padcursor.core.DpadMode
import com.lalocf.padcursor.core.Feel
import com.lalocf.padcursor.core.GameGyro
import com.lalocf.padcursor.core.GyroUse
import com.lalocf.padcursor.core.LightEffect
import com.lalocf.padcursor.core.LightMode
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadAction
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.PadKind
import com.lalocf.padcursor.core.PadUse
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Saver
import com.lalocf.padcursor.core.Touchy
import com.lalocf.padcursor.core.Usage
import com.lalocf.padcursor.core.VibMotor
import com.lalocf.padcursor.core.VibStyle
import com.lalocf.padcursor.motor.Motor
import com.lalocf.padcursor.service.BluetoothBattery
import com.lalocf.padcursor.service.PadExtras
import com.lalocf.padcursor.service.PadService
import com.lalocf.padcursor.service.Rumble
import com.lalocf.padcursor.service.XboxLight
import kotlin.math.abs

enum class PadSection(val title: String, val icon: Int) {
    BUTTONS("Botones", R.drawable.ic_buttons), COMBOS("Atajos", R.drawable.ic_combo), STICKS("Sensibilidad", R.drawable.ic_stick), DPAD("Cruceta y página", R.drawable.ic_dpad), TOUCH("Pad y giro", R.drawable.ic_touchpad),
    VIBRATION("Vibración", R.drawable.ic_vibrate), LIGHT("Luz", R.drawable.ic_light), POWER("Batería", R.drawable.ic_battery), MINE("Mis controles", R.drawable.ic_devices), TEST("Probar", R.drawable.ic_lab), FIX("Compatibilidad", R.drawable.ic_wrench)
}

/** Todo lo del mando en la mano. */
class PadPage(private val a: MainActivity) {
    private val k = a.kit; private val pal = a.pal
    private lateinit var pad: PadPicture

    fun build(): View {
        pad = PadPicture(a, Pal(true, pal.accent, Prefs.backdrop)).apply {
            onPick = { b -> if (a.padSection == PadSection.BUTTONS) edit(b) else { a.padSection = PadSection.BUTTONS; a.show(Tab.PAD) } }
            onDpad = { a.padSection = PadSection.STICKS; a.show(Tab.PAD) }; contentDescription = "Toca un botón del control para cambiarlo"
        }
        val dark = Pal(true, pal.accent, Prefs.backdrop); val big = a.widthDp >= 900; val r = k.dp(28).toFloat(); val m = k.dp(14)
        val card = Waves(a, pal.deep, pal.accent, FloatArray(8) { r }, if (big || a.padSection == PadSection.TEST) 0.5f else 0.7f)
        curve = null
        val info = k.col(k.live(16, dark.ink, Fonts.bold) { PerPad.nameOf(Pad.device) ?: "Sin control" }).apply {
            addView(k.live(if (big) 24 else 30, dark.ink, Fonts.head) { Pad.batteryText.orEmpty() }, k.lp(top = 6))
            addView(k.live(13.5, dark.soft, Fonts.medium) { if (!Pad.connected) "Conéctalo por Bluetooth o por cable" else if (Pad.charging) "Cargando" else if (Pad.battery < 0) "No informa su batería" else com.lalocf.padcursor.core.Usage.leftText(Pad.idOf(Pad.device)) ?: if (Pad.saving) "Ahorrando" else "Batería en vivo" }, k.lp(top = 4))
        }
        if (a.padSection == PadSection.TEST) card.addView(SticksView(a, dark), FrameLayout.LayoutParams(-1, -2).apply { setMargins(m, m, m, m) })
        else if (big) card.addView(pad, FrameLayout.LayoutParams(-1, k.dp(300)).apply { setMargins(m, m, m, m) })
        else card.addView(LinearLayout(a).apply {
            gravity = Gravity.CENTER_VERTICAL
            if (a.padSection == PadSection.STICKS) addView(CurveView(a, dark, 132f).also { curve = it }, LinearLayout.LayoutParams(0, -2, 1f)) else addView(info, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(6) })
            addView(pad, LinearLayout.LayoutParams(0, k.dp(132), if (a.padSection == PadSection.STICKS) 1.05f else 1.5f).apply { leftMargin = k.dp(8) })
        }, FrameLayout.LayoutParams(-1, -2).apply { setMargins(m, m, m, m) })
        val head = k.col(card)
        if (big) {
            if (a.padSection == PadSection.STICKS) head.addView(Waves(a, pal.deep, pal.accent, FloatArray(8) { r }).apply { addView(CurveView(a, dark, 190f).also { curve = it }, FrameLayout.LayoutParams(-1, -2).apply { setMargins(m, m, m, m) }) }, k.lp(top = 12))
            head.addView(k.row(k.live(17, face = Fonts.bold) { PerPad.nameOf(Pad.device) ?: "Sin control" }.apply { layoutParams = k.lp(0, -2, weight = 1f) }, BatteryView(a, pal.ink, pal.bg).apply { layoutParams = LinearLayout.LayoutParams(k.dp(34), k.dp(17)); visibility = if (Pad.battery >= 0) View.VISIBLE else View.GONE }, k.live(16.5, face = Fonts.bold) { Pad.batteryText.orEmpty() + if (Pad.charging) ", cargando" else "" }.apply { layoutParams = LinearLayout.LayoutParams(-2, -2).apply { leftMargin = k.dp(9) } }), k.lp(top = 14))
        }
        val options = when (a.padSection) {
            PadSection.BUTTONS -> buttons(); PadSection.COMBOS -> a.comboList { a.show(Tab.PAD) }; PadSection.TEST -> test(); PadSection.STICKS -> sticks(); PadSection.DPAD -> dpad(); PadSection.VIBRATION -> vibration(); PadSection.LIGHT -> light()
            PadSection.TOUCH -> touch(); PadSection.POWER -> power(); PadSection.MINE -> a.minePads { a.show(Tab.PAD) }; PadSection.FIX -> fix()
        }
        val tabs = LinearLayout(a).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(FrameLayout(a).apply { background = k.pressable(k.shape(pal.panel, 23), 23); isClickable = true; isFocusable = true; contentDescription = "Todas las secciones"; setOnClickListener { a.sectionMenu() }; addView(k.icon(R.drawable.ic_apps, pal.ink, 21), FrameLayout.LayoutParams(k.dp(21), k.dp(21), Gravity.CENTER)) }, LinearLayout.LayoutParams(k.dp(46), k.dp(46)))
            addView(k.tabs(PadSection.values().toList(), a.padSection, { it.title }, { it.icon }) { a.padSection = it; a.show(Tab.PAD) }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(8) })
        }
        return if (a.sideBySide) a.pinnedPage(head, k.col(tabs).apply { addView(options, k.lp(top = 16)) }) else a.pinnedPage(head.apply { addView(tabs, k.lp(top = 10)) }, options)
    }
    private var curve: CurveView? = null

    // --- Botones
    private fun buttons(): View {
        val rows = PadButton.values().filter { Pad.kind.has(it) }.map { b ->
            val act = Prefs.action(b); val hold = Prefs.hold(b); val twice = Prefs.twice(b)
            val tx = k.col(k.ellipsized(k.text(act.title(a), 16.5, face = Fonts.medium), 2)).apply {
                if (twice != null) addView(k.note("Dos veces: ${twice.short(a).lowercase()}"), k.lp(top = 3))
                if (hold != null) addView(k.note("Al mantener: ${hold.short(a).lowercase()}"), k.lp(top = 3)); layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(13) }
            }
            k.row(FrameLayout(a).apply { addView(k.glyph(b, 34), FrameLayout.LayoutParams(k.dp(if (b.face) 34 else 54), k.dp(34), Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(k.dp(56), k.dp(36)) },
                k.iconOf(act, 25).apply { (layoutParams as LinearLayout.LayoutParams).leftMargin = k.dp(12) }, tx).apply {
                setPadding(k.dp(14), k.dp(12), k.dp(16), k.dp(12)); background = k.pressable(null, 14); isClickable = true; isFocusable = true; contentDescription = "${Pad.kind.name(b)}: ${act.title(a)}"; setOnClickListener { edit(b) }
            }
        }
        val list = k.panel(*rows.toTypedArray())
        return k.col(k.note("Toca un botón del dibujo o de la lista. Cada uno puede hacer algo al presionarlo, otra cosa al presionarlo dos veces y otra al mantenerlo.")).apply {
            addView(list, k.lp(top = 12))
            addView(k.button("Volver a los botones originales", R.drawable.ic_undo) { Prefs.resetActions(); a.show(Tab.PAD) }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(14) })
        }
    }
    private fun edit(b: PadButton) {
        pad.selected = b
        val act = Prefs.action(b); val hold = Prefs.hold(b)
        val rows = k.panel(
            row("Al presionar", act) { a.pickBind("${Pad.kind.name(b)}, al presionar", act) { Prefs.setAction(b, it); a.show(Tab.PAD) } },
            if (act.action.held) k.missing("\"${act.short(a)}\" dura mientras lo mantienes, así que este botón no puede tener otra.")
            else k.col(row("Dos veces seguidas", Prefs.twice(b) ?: Bind.of(PadAction.NONE)) { a.pickBind("${Pad.kind.name(b)}, dos veces", Prefs.twice(b) ?: Bind.of(PadAction.NONE), hold = true) { Prefs.setTwice(b, it); a.show(Tab.PAD) } }).apply { addView(View(a).apply { setBackgroundColor(pal.line) }, LinearLayout.LayoutParams(-1, k.dp(1)).apply { leftMargin = k.dp(18); rightMargin = k.dp(18) }); addView(row("Al mantener", hold ?: Bind.of(PadAction.NONE)) { a.pickBind("${Pad.kind.name(b)}, al mantener", hold ?: Bind.of(PadAction.NONE), hold = true) { Prefs.setHold(b, it); a.show(Tab.PAD) } }) },
        )
        a.openSheet(Pad.kind.name(b), k.col(k.note(b.title)).apply { addView(rows, k.lp(top = 12)); setPadding(0, 0, 0, k.dp(12)) }); a.onSheetClosed = { pad.selected = null }
    }
    private fun row(t: String, b: Bind, f: () -> Unit) = k.row(k.iconOf(b, 27), k.col(k.note(t)).apply { addView(k.text(b.title(a), 16.5, face = Fonts.medium), k.lp(top = 3)); layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(15) } }, k.icon(R.drawable.ic_right, pal.soft, 24)).apply {
        setPadding(k.dp(18), k.dp(14), k.dp(14), k.dp(14)); background = k.pressable(null, 14); isClickable = true; isFocusable = true; setOnClickListener { f() }
    }

    // --- Joysticks y cruceta
    private fun sticks(): View {
        val now = Prefs.touchy; fun re() { curve?.invalidate() }
        val out = k.col(k.group("Cómo se siente el cursor", R.drawable.ic_cursor, now.title, true,
            k.pick("Sensación", Touchy.values().toList().filter { it != Touchy.CUSTOM || now == Touchy.CUSTOM }, now, { it.title }, now.note.ifEmpty { "Movida a tu gusto con las barras de abajo." }) { Prefs.setTouchy(it); a.show(Tab.PAD) },
            k.slider("Precisión al mover poquito", 1f, 3.2f, Prefs.curve, { when { it < 1.4f -> "Baja"; it < 2.3f -> "Media"; else -> "Alta" } }) { Prefs.curve = it; re() },
            k.slider("Aceleración a fondo", 0f, 1f, Prefs.accel, { if (it < 0.03f) "No" else pct(it) }) { Prefs.accel = if (it < 0.03f) 0f else it; re() },
            k.slider("Suavizado", 0f, 3f, Prefs.smoothing, { if (it < 0.06f) "No" else pct(it) }) { Prefs.smooth = true; Prefs.smoothing = it },
            k.slider("Imán en los botones", 0f, 1f, Prefs.magnet, { if (it < 0.03f) "No" else pct(it) }) { Prefs.magnet = if (it < 0.03f) 0f else it },
            k.padded(k.note("El imán frena el cursor encima de los botones y lo acomoda en su centro al soltar."), t = 8)))
        fun add(v: View) = out.addView(v, k.lp(top = 12))
        val click = PadButton.values().firstOrNull { Pad.kind.has(it) && Prefs.action(it).action == PadAction.CLICK } ?: PadButton.A; val other = Pad.kind.name(click)
        add(k.group("Mantener y deslizar", R.drawable.ic_slide, if (Prefs.dragOther) "$other y el joystick ${if (Prefs.swapSticks) "derecho" else "izquierdo"}, desde ${ms(Prefs.dragMs)}" else "Apagado", true,
            k.toggle("Deslizar con el otro joystick", "Mantén $other y mueve el joystick ${if (Prefs.swapSticks) "derecho" else "izquierdo"}: desliza como un dedo sobre la pantalla. Al soltar, todo vuelve a lo normal.", Prefs.dragOther) { Prefs.dragOther = it },
            k.slider("Cuánto mantenerlo antes", 0f, 1000f, Prefs.dragMs, { if (it < 20f) "Al instante" else ms(it) }) { Prefs.dragMs = if (it < 20f) 0f else it },
            k.slider("Velocidad al deslizar", 0.4f, 2.5f, Prefs.dragSpeed, ::pct) { Prefs.dragSpeed = it }))
        add(k.group("Zona muerta y calibración", R.drawable.ic_target, if (Prefs.sticks(Pad.idOf(Pad.device)) != null) "Joysticks medidos" else "Si el cursor se mueve solo, empieza aquí", false,
            k.link("Calibrar joysticks", if (Prefs.sticks(Pad.idOf(Pad.device)) != null) "Ya están medidos. Hazlo otra vez si el cursor se mueve solo." else "Si el cursor se mueve solo o no llega a su velocidad máxima.", R.drawable.ic_target) { if (Pad.connected) StickCheck(a).start() else android.widget.Toast.makeText(a, "Conecta un control primero", android.widget.Toast.LENGTH_SHORT).show() },
            k.slider("Zona muerta", 0.02f, 0.4f, Prefs.deadzone, ::pct) { Prefs.deadzone = it; re() },
            k.slider("Cuenta como a fondo", 0.6f, 1f, Prefs.outer, ::pct) { Prefs.outer = it; re() },
            k.slider("Arriba y abajo, contra los lados", 0.4f, 1.8f, Prefs.ratioY, ::pct) { Prefs.ratioY = it },
            k.toggle("Intercambiar joysticks", "El izquierdo mueve el cursor y el derecho desplaza.", Prefs.swapSticks) { Prefs.swapSticks = it; a.show(Tab.PAD) }))
        add(k.group("Botones y gatillos", R.drawable.ic_buttons, "Tiempos y qué tanto hundirlos", false,
            k.slider("Qué tanto hundir los gatillos", 0.1f, 0.95f, Prefs.trigger, ::pct) { Prefs.trigger = it },
            k.slider("Cursor lento", 0.1f, 0.8f, Prefs.slowPower, ::pct) { Prefs.slowPower = it },
            k.slider("Cursor rápido", 1.2f, 4f, Prefs.fastPower, ::pct) { Prefs.fastPower = it },
            k.slider("Tiempo para mantener", 200f, 900f, Prefs.holdMs, ::ms) { Prefs.holdMs = it },
            k.slider("Tiempo para dos toques", 160f, 500f, Prefs.twiceMs, ::ms) { Prefs.twiceMs = it },
            k.slider("Rapidez al recorrer teclas y menús", 0.5f, 2.5f, Prefs.menuSpeed, ::pct) { Prefs.menuSpeed = it }))
        return out
    }

    // --- Cruceta y desplazamiento
    private fun dpad(): View {
        val modes = DpadMode.values().map { m ->
            val on = Prefs.dpad == m
            k.row(k.col(k.text(m.title, 16.5, if (on) pal.accentText else pal.ink, if (on) Fonts.bold else Fonts.medium)).apply { addView(k.note(m.note), k.lp(top = 3)); layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }).apply {
                if (on) addView(k.icon(R.drawable.ic_check, pal.accentText, 22)); setPadding(k.dp(18), k.dp(14), k.dp(18), k.dp(14)); background = k.pressable(null, 14); isClickable = true; isFocusable = true; isSelected = on
                setOnClickListener { Prefs.dpad = m; a.show(Tab.PAD) }
            }
        }
        val out = k.col(k.group("Qué hace la cruceta", R.drawable.ic_dpad, Prefs.dpad.title, true, *modes.toTypedArray()))
        if (Prefs.dpad == DpadMode.CUSTOM) out.addView(k.panel(*Dir.values().map { d -> row(d.title, Prefs.dir(d)) { a.pickBind("Cruceta: ${d.title.lowercase()}", Prefs.dir(d)) { Prefs.setDir(d, it); a.show(Tab.PAD) } } }.toTypedArray()), k.lp(top = 12))
        PadButton.values().firstOrNull { Prefs.action(it).action == PadAction.SWITCHER }?.let { b ->
            out.addView(k.note("En cualquier modo: mantén ${Pad.kind.name(b)}, elige con la cruceta y suelta para cambiar de app."), k.lp(top = 10))
        }
        out.addView(k.group("Desplazar la página", R.drawable.ic_scroll, "Velocidad ${pct(Prefs.scrollSpeed)}", true,
            k.slider("Velocidad al desplazar", 0.3f, 3f, Prefs.scrollSpeed, ::pct) { Prefs.scrollSpeed = it },
            k.slider("Hacia los lados", 0.3f, 3f, Prefs.scrollSide, ::pct) { Prefs.scrollSide = it },
            k.toggle("Invertir dirección", "La página sigue al joystick.", Prefs.invertScroll) { Prefs.invertScroll = it },
            k.toggle("Inercia al soltar", "La página sigue un poco, como al aventarla con el dedo.", Prefs.glideScroll) { Prefs.glideScroll = it }), k.lp(top = 12))
        return out
    }

    // --- Vibración
    private fun vibration(): View {
        val test = { Rumble.play(a, Feel.CLICK, true) }
        val out = k.col()
        if (Pad.connected && !Pad.hasRumble) out.addView(k.panel(k.missing("Android no puede hacer vibrar este control. Puedes usar la vibración del teléfono.")), k.lp())
        out.addView(k.panel(
            k.toggle("Vibrar", null, Prefs.vibrate) { Prefs.vibrate = it },
            k.slider("Fuerza", 0.1f, 1f, Prefs.vibPower, ::pct) { Prefs.vibPower = it },
            k.slider("Duración", 0.5f, 3f, Prefs.vibLength, ::pct) { Prefs.vibLength = it },
            k.pick("Estilo", VibStyle.values().toList(), Prefs.vibStyle, { it.title }) { Prefs.vibStyle = it; test() },
            k.pick("Motor", VibMotor.values().toList(), Prefs.vibMotor, { it.title }, "El grave es el pesado; el agudo, el fino.") { Prefs.vibMotor = it; test() },
        ), k.lp(top = if (out.childCount > 0) 12 else 0))
        out.addView(k.panel(k.link("Sentir el juego", "Vibra con lo que suena y con tus gatillos, distinto en cada juego.", R.drawable.ic_vibrate) { a.tool(Tool.THRILL) }, k.link("Tus vibraciones", "Dibújalas o grábalas con los gatillos.", R.drawable.ic_curve) { a.tool(Tool.BUZZ) }, k.link("Calibrar los motores", "Para que lo suave también se sienta.", R.drawable.ic_tuned) { a.motorWizard { a.show(Tab.PAD) } }), k.lp(top = 12))
        out.addView(k.button("Probar", R.drawable.ic_vibrate, Kit.Btn.MAIN) { test() }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(14) })
        out.addView(k.group("Cuándo vibra", R.drawable.ic_vibrate, Feel.values().filter { Prefs.feel(it) }.joinToString { it.title.removePrefix("Al ").lowercase() }.ifEmpty { "Nunca" }, false, *(Feel.values().map { f -> k.toggle(f.title, null, Prefs.feel(f)) { Prefs.setFeel(f, it) } } +
            k.toggle("Usar el teléfono si el control no vibra", null, Prefs.vibPhone) { Prefs.vibPhone = it }).toTypedArray()), k.lp(top = 16))
        val shared = runCatching { android.provider.Settings.System.getInt(a.contentResolver, "vibrate_input_devices", 0) == 1 }.getOrDefault(false)
        out.addView(k.group("En los juegos", R.drawable.ic_gamepad, if (shared) "Se pasa al control" else "Como la mande cada juego", false,
            k.padded(k.note("Los juegos compatibles con controles ya lo hacen vibrar solos. Para los que solo hacen vibrar el teléfono, Android puede mandar esa vibración al control.")),
            if (Motor.ready) k.toggle("Pasar al control la vibración del teléfono", null, shared) { v -> Motor.vibratePads(v)?.takeIf { it.isNotEmpty() }?.let { com.lalocf.padcursor.core.Report.note("Vibración en juegos: $it") } }
            else k.link("Pasar al control la vibración del teléfono", (if (shared) "Ya está activado. " else "") + "Se enciende en los ajustes de teclado físico, en Vibrar o Redirigir vibración.", R.drawable.ic_vibrate) { a.go(android.content.Intent(android.provider.Settings.ACTION_HARD_KEYBOARD_SETTINGS)) },
        ), k.lp(top = 12))
        return out
    }

    // --- Luz
    private fun light(): View {
        val out = k.col()
        val xbox = !Pad.hasLight && !Pad.hasDimmer && (Pad.kind == PadKind.XBOX || XboxLight.device() != null)
        if (xbox) { out.addView(k.section("Luz del logo de Xbox")); out.addView(a.xboxPanel { a.show(Tab.PAD) }, k.lp(top = 12)); out.addView(k.note("Por Bluetooth, lo que sí ahorra batería es quitar la vibración y apagar el control cuando no lo usas. Las dos cosas están en Batería."), k.lp(top = 10)); return out }
        if (!Pad.hasLight) {
            out.addView(k.panel(k.missing(when {
                !Pad.connected -> "Conecta un control con luz de color, como el de PlayStation 4 o 5, para elegir su color."
                Pad.hasDimmer -> "A este control solo se le puede cambiar el brillo."
                else -> "Este control no le deja a Android cambiar su luz."
            })), k.lp())
        }
        val fixed = k.padded(k.col(k.text("Color", 16.5, face = Fonts.medium)).apply { addView(k.swatches(PadExtras.COLORS, Prefs.lightColor) { Prefs.lightColor = it; Prefs.lightMode = LightMode.FIXED; a.show(Tab.PAD) }, k.lp(top = 12)) })
        val rows = arrayListOf(k.pick("La luz muestra", LightMode.values().toList(), Prefs.lightMode, { it.title }) { Prefs.lightMode = it; a.show(Tab.PAD) })
        if (Prefs.lightMode == LightMode.FIXED) { rows.add(fixed); rows.add(k.padded(k.col(k.text("Color exacto", 16.5, face = Fonts.medium)).apply { addView(HueBar(a, pal, Prefs.lightColor) { c, _ -> Prefs.lightColor = c }, k.lp(top = 6)) })) }
        if (Prefs.lightMode != LightMode.OFF && Prefs.lightMode != LightMode.SYSTEM) {
            rows.add(k.pick("Efecto", LightEffect.values().toList(), Prefs.lightEffect, { it.title }, when (Prefs.lightEffect) { LightEffect.AURORA, LightEffect.FIRE, LightEffect.SEA, LightEffect.STORM, LightEffect.RAINBOW, LightEffect.PATROL -> "Trae sus propios colores."; else -> null }) { Prefs.lightEffect = it; a.show(Tab.PAD) })
            if (Prefs.lightEffect == LightEffect.DUO) rows.add(k.padded(k.col(k.text("El segundo color", 16.5, face = Fonts.medium)).apply { addView(k.swatches(PadExtras.COLORS, Prefs.lightColor2) { Prefs.lightColor2 = it; a.show(Tab.PAD) }, k.lp(top = 12)); addView(HueBar(a, pal, Prefs.lightColor2) { c, _ -> Prefs.lightColor2 = c }, k.lp(top = 8)) }))
            rows.add(k.slider("Brillo", 0.05f, 1f, Prefs.lightPower, ::pct) { Prefs.lightPower = it })
            rows.add(k.slider("Velocidad de los efectos", 0.3f, 2.5f, Prefs.lightSpeed, ::pct) { Prefs.lightSpeed = it })
            if (Pad.hasLight) { val seen = com.lalocf.padcursor.core.Led.seen(Pad.idOf(Pad.device)); rows.add(k.link("¿Los colores salen mal?", if (seen != null) "Ya se acomodaron a los focos de tu control. Toca para probar otra vez." else "Prueba foco por foco y PadCursor arregla las mezclas.", R.drawable.ic_wand) { if (PadService.running) a.ledTest() else android.widget.Toast.makeText(a, "Activa PadCursor primero", android.widget.Toast.LENGTH_SHORT).show() })
                val no = if (seen == null) emptyList() else com.lalocf.padcursor.core.LedKey.values().filter { !com.lalocf.padcursor.core.Led.can(it.color, Pad.idOf(Pad.device)) }; if (no.isNotEmpty()) rows.add(k.missing("Tu control no puede hacer ${no.joinToString { it.title.lowercase() }}. En su lugar sale el color más parecido que sí puede.")) }
            if (Pad.hasLight && com.lalocf.padcursor.core.Led.seen(Pad.idOf(Pad.device)) == null) rows.add(k.link("Igualar colores", "Si alguno no se ve como en la pantalla, acomódalo a ojo una sola vez.", R.drawable.ic_dropper) { if (PadService.running) a.matchColors() else android.widget.Toast.makeText(a, "Activa PadCursor primero", android.widget.Toast.LENGTH_SHORT).show() })
        }
        if (Pad.hasPlayers || Pad.kind == PadKind.PS3 || Pad.kind == PadKind.PS5) rows.add(k.pick("Luces de jugador", listOf(1, 2, 3, 4), Prefs.player, { "$it" }) { Prefs.player = it; a.show(Tab.PAD) })
        out.addView(k.panel(*rows.toTypedArray()), k.lp(top = if (out.childCount > 0) 12 else 0))
        if (Pad.hasLight || !Pad.connected) out.addView(k.panel(k.link("Luz viva", "Que siga la música, tus notas, tus tiros o el video.", R.drawable.ic_glow) { a.tool(Tool.GLOW) }, k.link("Modo noche", if (Prefs.night) "Encendido" else "Baja la luz a cierta hora.", R.drawable.ic_night) { a.tool(Tool.NIGHT) }), k.lp(top = 12))
        out.addView(k.note("Los efectos que se mueven mandan datos sin parar y gastan un poco más de batería del control."), k.lp(top = 10))
        return out
    }

    // --- Pad táctil y giroscopio
    private fun touch(): View {
        val out = k.col()
        if (Pad.connected && !Pad.hasTouchpad) out.addView(k.panel(k.missing("Este control no tiene pad táctil. El de PlayStation 4 y el de PlayStation 5 sí.")), k.lp(top = 12))
        out.addView(k.group("Pad táctil", R.drawable.ic_touchpad, Prefs.padUse.title, true,
            k.pick("El pad sirve para", PadUse.values().toList(), Prefs.padUse, { it.title }, "Desliza para mover, toca o presiona para hacer clic, y usa dos dedos para desplazar.") { Prefs.padUse = it },
            *(if (Motor.ready) arrayOf<View>(k.slider("Velocidad del pad", 0.4f, 2.5f, Prefs.padSpeed, ::pct) { Prefs.padSpeed = it }, k.padded(k.note("El pad se lee directo: solo se mueve tu cursor. Dos dedos y un toque es clic derecho; tocar y luego deslizar, arrastra."))) else arrayOf<View>(k.padded(k.note("PadCursor esconde la flecha de Android para que solo veas tu cursor. Si en tu equipo todavía sale, el modo avanzado la quita por completo.")), a.motorRow())),
        ), k.lp(top = 12))
        if (Pad.connected && !Pad.hasGyro) out.addView(k.panel(k.missing("Android no recibe la inclinación de este control. Los de PlayStation 4 y 5 sí la mandan.")), k.lp(top = 12))
        out.addView(k.group("Apuntar inclinando", R.drawable.ic_gyro, Prefs.gyro.title, false,
            k.pick("Giroscopio", GyroUse.values().toList(), Prefs.gyro, { it.title }, "Con un botón: ponle la acción \"Apuntar inclinando\" al que quieras y mantenlo.") { Prefs.gyro = it },
            k.slider("Sensibilidad", 0.2f, 3f, Prefs.gyroSpeed, ::pct) { Prefs.gyroSpeed = it },
            k.slider("Suavizado", 0f, 1f, Prefs.gyroSmooth, ::pct) { Prefs.gyroSmooth = it },
            k.slider("Aceleración en giros rápidos", 0f, 1f, Prefs.gyroAccel, ::pct) { Prefs.gyroAccel = it },
            k.slider("Ignorar el temblor de la mano", 0f, 0.06f, Prefs.gyroStill, { pct(it / 0.06f) }) { Prefs.gyroStill = it },
            k.slider("Arriba y abajo, contra los lados", 0.4f, 1.8f, Prefs.gyroRatio, ::pct) { Prefs.gyroRatio = it },
            k.toggle("Invertir a los lados", null, Prefs.gyroFlipX) { Prefs.gyroFlipX = it },
            k.toggle("Invertir arriba y abajo", null, Prefs.gyroFlipY) { Prefs.gyroFlipY = it },
        ), k.lp(top = 12))
        val rows = arrayListOf<View>()
        if (!Motor.ready) rows.add(a.motorRow())
        rows.add(k.pick("Al girar el control", GameGyro.values().toList(), Prefs.gameGyro, { it.title }, "Volante: gíralo como un volante y el juego lo recibe en el joystick izquierdo. Apuntar: mueve el joystick derecho. Se puede elegir distinto para cada juego en Apps.") { Prefs.gameGyro = it; a.show(Tab.PAD) })
        if (Prefs.gameGyro == GameGyro.WHEEL) { rows.add(k.slider("Giro para doblar a fondo", 15f, 90f, Prefs.wheelRange, { "${it.toInt()} grados" }) { Prefs.wheelRange = it }); rows.add(k.toggle("Invertir el volante", null, Prefs.wheelFlip) { Prefs.wheelFlip = it }) }
        if (Prefs.gameGyro == GameGyro.AIM) rows.add(k.slider("Sensibilidad al apuntar", 0.2f, 3f, Prefs.aimSpeed, ::pct) { Prefs.aimSpeed = it })
        PadService.instance?.bridgeError?.let { rows.add(k.missing("La última vez no se pudo: $it.")) }
        out.addView(k.group("Giro en los juegos", R.drawable.ic_steering, Prefs.gameGyro.title, false, *rows.toTypedArray()), k.lp(top = 12))
        return out
    }

    // --- Batería
    private fun power(): View {
        val out = k.col()
        out.addView(k.panel(if (Pad.battery >= 0) k.padded(k.row(BatteryView(a, pal.ink, pal.panel).apply { layoutParams = LinearLayout.LayoutParams(k.dp(92), k.dp(44)) },
            k.col(k.live(30, face = Fonts.head) { Pad.batteryText ?: "Sin dato" }).apply { addView(k.live(14.5, pal.soft) { (if (Pad.charging) "Cargando" else Usage.leftText(Pad.idOf(Pad.device)) ?: if (Pad.saving) "Ahorrando batería" else "Batería del control") + ". Se actualiza sola." }, k.lp(top = 2)); layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(18) } }), t = 18, b = 18)
        else if (Pad.connected && !BluetoothBattery.allowed(a)) k.link("Ver la batería por Bluetooth", "Android no la informa por su cuenta. Con el permiso de dispositivos cercanos, PadCursor se la pregunta al control.", R.drawable.ic_battery) { a.requestPermissions(arrayOf(android.Manifest.permission.BLUETOOTH_CONNECT), 5) }
        else k.missing(if (Pad.connected) "Este control no informa su batería. Con cable o receptor es normal; por Bluetooth puede tardar un momento." else "Conecta un control para ver su batería.")), k.lp())
        val pts = Usage.used(Pad.idOf(Pad.device)); if (Pad.battery >= 0 && pts.size >= 3 && pts.last().first >= 10) out.addView(k.panel(k.padded(BatteryChart(a, pal, pts))), k.lp(top = 12))
        PadService.instance?.let { s -> if (Pad.connected) out.addView(k.panel(k.link(if (s.alerts.finding) "Detener la búsqueda" else "Encontrar mi control", "Vibra y brilla hasta que presiones uno de sus botones. Tiene que estar prendido.", R.drawable.ic_find) { s.alerts.find(); a.show(Tab.PAD) }), k.lp(top = 12)) }
        out.addView(k.group("Ahorro", R.drawable.ic_leaf, Prefs.saver.title, false,
            k.pick("Ahorro de energía", Saver.values().toList(), Prefs.saver, { it.title }, "Quita la vibración, baja la luz y apaga el giroscopio. Tras 20 segundos sin usarlo, apaga la luz. Con poca batería: al llegar a 20%.") { Prefs.saver = it; a.show(Tab.PAD) },
            k.toggle("Avisar con poca batería", "Al llegar a 15%.", Prefs.batteryAlert) { Prefs.batteryAlert = it },
        ), k.lp(top = 12))
        val off = arrayListOf<View>()
        if (!Motor.ready) off.add(a.motorRow())
        off.add(k.pick("Apagarlo si no lo uso", listOf(0, 3, 5, 10, 20), Prefs.offMinutes, { if (it == 0) "Nunca" else "$it min" }, "Avisa antes, y no lo hace mientras juegas. Es lo que más batería ahorra: también se apaga el logo.") { Prefs.offMinutes = it })
        off.add(k.toggle("Apagarlo al apagar la pantalla", "Solo en la pantalla del teléfono o tablet.", Prefs.offWithScreen) { Prefs.offWithScreen = it })
        if (Motor.ready && Pad.connected) off.add(k.link("Apagarlo ahora", Prefs.combos.filter { it.bind.action == PadAction.PAD_OFF }.joinToString(" o ") { c -> c.keys.joinToString(" + ") { n -> Combo.button(n)?.let { Pad.kind.label(it) } ?: n } + if (c.time > 0) " durante ${c.timeText}" else "" }.let { if (it.isEmpty()) "Puedes ponerle un atajo en Atajos." else "También con $it." }, R.drawable.ic_sleep) { PadService.instance?.padOff() })
        out.addView(k.group("Apagar el control", R.drawable.ic_sleep, if (Prefs.offMinutes > 0) "Tras ${Prefs.offMinutes} min sin usarlo" else "Solo cuando tú lo pidas", true, *off.toTypedArray()), k.lp(top = 12))
        out.addView(k.note("Funciona por Bluetooth y con el modo avanzado. Para volver a usarlo, presiona su botón central${if (Prefs.padBack) " y se conecta solo" else ""}. Sin el modo avanzado, mantén ese mismo botón unos segundos para apagarlo."), k.lp(top = 10))
        return out
    }

    // --- Probar
    private fun test(): View {
        val out = k.col()
        val hz = k.text("", 16, pal.accentText, Fonts.bold); val name = k.text(if (Pad.connected) "Avisos por segundo" else "Sin control", 16.5, face = Fonts.medium).apply { layoutParams = k.lp(0, -2, weight = 1f) }
        val tick = object : Runnable { override fun run() { hz.text = if (Pad.rate < 1f) "En reposo" else "${Math.round(Pad.rate)}"; hz.postDelayed(this, 500) } }
        hz.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener { override fun onViewAttachedToWindow(v: View) { hz.post(tick) }; override fun onViewDetachedFromWindow(v: View) { hz.removeCallbacks(tick) } })
        out.addView(k.panel(k.padded(k.row(name, hz))), k.lp())
        out.addView(k.note("El círculo gris es la zona muerta. Si el punto descansa fuera de ella, el cursor se mueve solo: calibra los joysticks. La raya de cada gatillo marca desde dónde cuenta."), k.lp(top = 10))
        out.addView(Flow(a, k.dp(10)).apply {
            addView(k.button("Calibrar joysticks", R.drawable.ic_target, Kit.Btn.MAIN) { if (Pad.connected) StickCheck(a).start() })
            addView(k.button("Motor grave", R.drawable.ic_vibrate) { Rumble.raw(100, 0, 500) }); addView(k.button("Motor agudo", R.drawable.ic_vibrate) { Rumble.raw(0, 100, 500) })
        }, k.lp(top = 16))
        if (Prefs.sticks(Pad.idOf(Pad.device)) != null) out.addView(k.panel(k.link("Quitar la calibración", "Usar los joysticks tal como los manda el control.", R.drawable.ic_undo) { Prefs.setSticks(Pad.idOf(Pad.device), null); Pad.remapped(); a.show(Tab.PAD) }), k.lp(top = 14))
        return out
    }

    // --- Compatibilidad
    private fun fix(): View {
        val out = k.col(); val d = Pad.device
        out.addView(k.panel(
            k.padded(k.col(k.text(d?.let { Pad.nameOf(it) } ?: "Ningún control conectado", 16.5, face = Fonts.bold)).apply {
                if (d != null) {
                    addView(k.note("Detectado como ${Pad.detectedKind.title}"), k.lp(top = 3))
                    val has = listOf("vibración" to Pad.hasRumble, "luz de color" to Pad.hasLight, "pad táctil" to Pad.hasTouchpad, "giroscopio" to Pad.hasGyro, "batería" to (Pad.battery >= 0))
                    addView(k.note("Android le lee: " + has.filter { it.second }.joinToString { it.first }.ifEmpty { "botones y joysticks" } + "."), k.lp(top = 3))
                }
            }),
            k.pick("Dibujo y nombres de los botones", listOf<PadKind?>(null) + PadKind.values(), Prefs.look, { it?.title ?: "Detectar" }) { Prefs.look = it; a.show(Tab.PAD) },
        ), k.lp())
        val id = Pad.idOf(d)
        val mine = d != null && (Prefs.keymap(id).isNotEmpty() || Prefs.rightStick(id) != null)
        val rows = arrayListOf<View>(k.link("Enseñarle los botones", "Si alguno hace algo que no debe, presiónalos en orden y PadCursor los aprende.", R.drawable.ic_wand) { if (d == null) android.widget.Toast.makeText(a, "Conecta un control primero", android.widget.Toast.LENGTH_SHORT).show() else Wizard(a).start() })
        if (mine) rows.add(k.link("Olvidar lo aprendido", "Volver a como lo entrega Android.", R.drawable.ic_undo) { Prefs.setKeymap(id, null); Prefs.setRightStick(id, null, null); Pad.remapped(); PadService.instance?.remapped(); a.show(Tab.PAD) })
        out.addView(k.panel(*rows.toTypedArray()), k.lp(top = 12))
        fun info(t: String, s: String) = k.padded(k.col(k.text(t, 16.5, face = Fonts.bold)).apply { addView(k.note(s), k.lp(top = 4)) })
        out.addView(k.group("Qué esperar de cada control", R.drawable.ic_info, "Xbox, PlayStation, Nintendo y otros", false,
            info("Xbox", "Botones y vibración. La batería se lee por Bluetooth, con el permiso de dispositivos cercanos. La luz del logo solo se puede cambiar con el cable puesto."),
            info("PlayStation 4 y 5", "Para conectarlo por Bluetooth mantén PS y Share (o Create) hasta que parpadee. Además tienen luz de color, pad táctil y giroscopio."),
            info("PlayStation 3", "Conéctalo con cable USB. Por Bluetooth usa un método propio de Sony que Android no trae."),
            info("Nintendo Switch y otros", "Los botones suelen llegar bien. Si alguno sale cambiado, usa Enseñarle los botones."),
        ), k.lp(top = 12))
        return out
    }
}

/** Aprende los botones de un control que Android lee mal: los pide uno por uno. */
private class Wizard(private val a: MainActivity) {
    private val k = a.kit; private val pal = a.pal
    private val asks = listOf(PadButton.A, PadButton.B, PadButton.X, PadButton.Y, PadButton.LB, PadButton.RB, PadButton.LT, PadButton.RT, PadButton.L3, PadButton.R3, PadButton.SELECT, PadButton.START)
    private val map = LinkedHashMap<Int, PadButton>()
    private var i = 0; private var axisX: Int? = null; private var axisY: Int? = null
    private val id = Pad.idOf(Pad.device); private val device = Pad.device?.id
    private val title = k.text("", 22, face = Fonts.head).apply { gravity = Gravity.CENTER }
    private val art = FrameLayout(a); private val note = k.note("").apply { gravity = Gravity.CENTER }
    private var ready = 0L

    fun start() {
        Pad.onRawKey = { e -> if (e.deviceId == device && e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) key(e.keyCode) }
        Pad.onRawMotion = { e -> if (e.deviceId == device) motion(e) }
        val body = k.col(art.also { it.minimumHeight = k.dp(96) }).apply {
            addView(title, k.lp(top = 6)); addView(note, k.lp(top = 6))
            addView(Flow(a, k.dp(10)).apply { addView(k.button("No lo tiene, saltar", R.drawable.ic_right) { next() }); addView(k.button("Cancelar", R.drawable.ic_close) { a.closeSheet() }) }, k.lp(top = 18)); setPadding(0, 0, 0, k.dp(12))
        }
        a.openSheet("Enseñarle los botones", body)
        a.onSheetClosed = { Pad.onRawKey = null; Pad.onRawMotion = null }
        paint()
    }
    private fun paint() {
        ready = android.os.SystemClock.uptimeMillis() + 350; art.removeAllViews()
        if (i < asks.size) { val b = asks[i]; title.text = "Presiona ${Pad.kind.name(b)}"; note.text = "${b.title}. ${i + 1} de ${asks.size + 2}"; art.addView(k.glyph(b, 76), FrameLayout.LayoutParams(k.dp(if (b.face) 76 else 130), k.dp(76), Gravity.CENTER)) }
        else { title.text = if (i == asks.size) "Empuja el joystick derecho hacia la derecha" else "Ahora empújalo hacia abajo"; note.text = "${i + 1} de ${asks.size + 2}. Mantenlo un momento."; art.addView(k.icon(R.drawable.ic_stick, pal.accentText, 76), FrameLayout.LayoutParams(k.dp(76), k.dp(76), Gravity.CENTER)) }
    }
    private fun waiting() = android.os.SystemClock.uptimeMillis() < ready
    private fun key(code: Int) { if (waiting() || i >= asks.size || code in map) return; map[code] = asks[i]; next() }
    private fun motion(e: MotionEvent) {
        if (waiting()) return
        // Los gatillos que llegan como eje ya se leen solos.
        if (i < asks.size) { val b = asks[i]; if ((b == PadButton.LT || b == PadButton.RT) && listOf(MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_BRAKE, MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS).any { e.getAxisValue(it) > 0.7f }) { ready = Long.MAX_VALUE; art.postDelayed({ next() }, 500) }; return }
        val skip = setOf(MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y, axisX)
        val hit = e.device?.motionRanges.orEmpty().map { it.axis }.distinct().filter { it !in skip }.maxByOrNull { abs(e.getAxisValue(it)) } ?: return
        if (abs(e.getAxisValue(hit)) < 0.75f) return
        if (i == asks.size) axisX = hit else axisY = hit
        ready = Long.MAX_VALUE; art.postDelayed({ next() }, 700)   // Se espera a que regrese al centro.
    }
    private fun next() {
        i++
        if (i < asks.size + 2) { paint(); return }
        if (map.isNotEmpty()) Prefs.setKeymap(id, map)
        if (axisX != null && axisY != null) Prefs.setRightStick(id, axisX, axisY)
        Pad.remapped(); PadService.instance?.remapped()
        a.closeSheet(); android.widget.Toast.makeText(a, "Listo, botones aprendidos", android.widget.Toast.LENGTH_SHORT).show(); a.show(Tab.PAD)
    }
}
