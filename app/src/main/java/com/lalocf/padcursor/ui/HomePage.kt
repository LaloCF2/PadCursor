package com.lalocf.padcursor.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Backdrop
import com.lalocf.padcursor.core.Gear
import com.lalocf.padcursor.core.GearType
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.core.ScreenKind
import com.lalocf.padcursor.core.Screens
import com.lalocf.padcursor.core.ThemeMode
import com.lalocf.padcursor.service.PadService
import java.io.File

class HomePage(private val a: MainActivity) {
    private val k = a.kit; private val pal = a.pal
    private val side = k.dp(18)

    fun build(): View {
        val s = PadService.instance
        val out = k.col(); out.addView(hero(s), k.lp())
        val body = k.col().apply { if (!a.wide) setPadding(side, 0, side, 0) }
        if (s == null) body.addView(setup(), k.lp(top = 24)) else {
            body.addView(tiles(), k.lp(top = if (a.wide) 18 else 16))
            body.addView(k.section("Herramientas"), k.lp(top = 28)); body.addView(a.toolTiles(), k.lp(top = 12))
            body.addView(k.section("Equipos conectados"), k.lp(top = 28)); body.addView(a.gearPanel { a.show(Tab.HOME) }, k.lp(top = 12))
        }
        body.addView(k.section("Ajustes de la app"), k.lp(top = 28)); body.addView(general(s), k.lp(top = 12))
        out.addView(body, k.lp())
        return out
    }

    /** El control sobre un campo del color elegido: lo primero que se ve y lo que más pesa en la página. */
    private fun hero(s: PadService?): View {
        val ink = pal.onAccent; val dim = withAlpha(ink, 0.82f)
        val c = Pad.kind.pauseCombo
        // Se muestra lo que haya: solo el ratón si solo hay ratón. Con varios, se elige arriba.
        val gears = if (s == null) emptyList() else Gear.all.filter { it.type != GearType.PAD || it.device.id == Pad.device?.id }
        val g = gears.firstOrNull { it.key == a.heroGear } ?: gears.firstOrNull()
        val other = g != null && g.type != GearType.PAD
        val (title, sub) = when {
            other && g!!.type == GearType.KEYBOARD -> "Teclado conectado" to "Escribe como siempre. El de pantalla se esconde mientras esté."
            other -> "Ratón conectado" to "Muévelo y haz clic: aquí ves lo que responde."
            s == null -> "Tu control, ahora también mouse y teclado" to "Actívalo una sola vez y funciona encima de cualquier app."
            !Pad.connected -> "Conecta tu control" to "Por Bluetooth o por cable. Sirve casi cualquiera."
            s.typingInGame -> "Escribiendo en el juego" to "Al cerrar el teclado, el control vuelve al juego."
            s.editing -> "Acomodando botones" to "Termina en el juego para seguir."
            s.touching -> "Botones sobre el juego" to "$c cambia al cursor."
            s.autoPausedBy != null -> "El control es del juego" to "$c trae el cursor. ${Pad.kind.label(PadButton.SELECT)} + ${Pad.kind.name(PadButton.Y)} abre el teclado."
            !s.active -> "En pausa" to "Presiona $c para seguir."
            else -> "Listo para usarse" to "Puedes salir: sigue funcionando en todas tus apps."
        }
        val r = k.dp(34).toFloat()
        val box = Waves(a, pal.accent, ink, if (a.wide) FloatArray(8) { r } else floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r), if (a.wide) 0.73f else 0.5f, if (a.wide) 0.5f else 0.4f)
        val dark = Pal(true, pal.accent, Prefs.backdrop); a.mouseArt = null
        val pad: View = when { !other -> PadPicture(a, dark).apply { solid?.apply { turns = true; soft = true; sway = true; onTap = { a.studio() } } ?: setOnClickListener { a.studio() } }; g!!.type == GearType.KEYBOARD -> KeyboardArt(a, dark); else -> MouseArt(a, dark).also { a.mouseArt = it } }.apply { contentDescription = "Dibujo en vivo" }

        val chip = if (gears.size > 1) Flow(a, k.dp(8), !a.wide).apply {
            gears.forEach { x ->
                val on = x === g; val fg = if (on) pal.accent else ink
                addView(k.row(k.icon(x.type.icon, fg, 20), k.text(x.batteryText ?: x.type.title, 14.5, fg, Fonts.bold).apply { setPadding(k.dp(8), 0, 0, 0) }).apply {
                    background = k.pressable(k.shape(if (on) ink else withAlpha(ink, 0.13f), 20), 20); setPadding(k.dp(13), k.dp(9), k.dp(15), k.dp(9)); isClickable = true; isFocusable = true; contentDescription = x.name; setOnClickListener { a.heroGear = x.key; a.show(Tab.HOME) }
                })
            }
        } else if (other) k.text(g!!.name + (g.batteryText?.let { ", $it" } ?: ""), 15, ink, Fonts.bold).apply { background = k.shape(withAlpha(ink, 0.13f), 20); setPadding(k.dp(15), k.dp(9), k.dp(15), k.dp(9)) }
        else if (Pad.connected) k.row(k.text(com.lalocf.padcursor.core.PerPad.nameOf(Pad.device) ?: Pad.kind.title, 15, ink, Fonts.bold)).apply {
            background = k.shape(withAlpha(ink, 0.13f), 20); setPadding(k.dp(15), k.dp(9), k.dp(15), k.dp(9))
            Pad.batteryText?.let { b ->
                addView(BatteryView(a, ink, pal.accent), LinearLayout.LayoutParams(k.dp(30), k.dp(15)).apply { leftMargin = k.dp(14) })
                addView(k.live(15, ink, Fonts.bold) { Pad.batteryText ?: b }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = k.dp(7) })
                if (Pad.charging) addView(k.icon(R.drawable.ic_power, ink, 16), LinearLayout.LayoutParams(k.dp(16), k.dp(16)).apply { leftMargin = k.dp(5) })
            }
        } else null
        fun act(t: String, icon: Int, f: () -> Unit) = LinearLayout(a).apply {
            gravity = Gravity.CENTER; background = k.pressable(k.shape(ink, 27), 27); minimumHeight = k.dp(54); setPadding(k.dp(24), 0, k.dp(26), 0); isClickable = true; isFocusable = true
            addView(k.icon(icon, pal.accent, 22).apply { (layoutParams as LinearLayout.LayoutParams).rightMargin = k.dp(10) }); addView(k.text(t, 17, pal.accent, Fonts.bold)); setOnClickListener { f() }
        }
        val btn = when {
            s == null -> act("Activar PadCursor", R.drawable.ic_power) { a.openAccessibility() }
            other -> act(if (g!!.type == GearType.MOUSE) "Ajustes del ratón" else "Ajustes del teclado", R.drawable.ic_tune) { a.gearSheet(g) { a.show(Tab.HOME) } }
            !Pad.connected -> act("Abrir Bluetooth", R.drawable.ic_bluetooth) { a.go(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
            s.active -> act("Pausar", R.drawable.ic_pause) { s.togglePause() }
            else -> act("Seguir", R.drawable.ic_play) { s.togglePause() }
        }
        val info = k.col().apply {
            gravity = if (a.wide) Gravity.START else Gravity.CENTER_HORIZONTAL
            fun add(v: View, top: Int) = addView(v, LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(top) })
            if (a.wide) chip?.let { add(it, 0) }
            add(k.text(title, if (a.wide) 34 else 26, ink, Fonts.head).apply { setLineSpacing(0f, 1.04f); if (!a.wide) gravity = Gravity.CENTER; isAccessibilityHeading = true }, if (a.wide) 18 else 0)
            add(k.text(sub, 16, dim, Fonts.medium).apply { if (!a.wide) gravity = Gravity.CENTER; maxWidth = k.dp(420) }, 7)
            add(btn, 18)
        }
        if (a.wide) box.addView(LinearLayout(a).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(k.dp(34), k.dp(26), k.dp(26), k.dp(26))
            addView(info, LinearLayout.LayoutParams(0, -2, 1f)); addView(pad, LinearLayout.LayoutParams(0, k.dp(if (a.widthDp >= 900) 310 else 250), 1.1f).apply { leftMargin = k.dp(20) })
        }, FrameLayout.LayoutParams(-1, -2))
        else box.addView(k.col().apply {
            gravity = Gravity.CENTER_HORIZONTAL; setPadding(k.dp(22), a.topInset + k.dp(14), k.dp(22), k.dp(28))
            chip?.let { addView(it, LinearLayout.LayoutParams(-2, -2)) }
            addView(pad, LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(14); val m = k.dp(16); leftMargin = m; rightMargin = m }); addView(info, k.lp(top = 16))
        }, FrameLayout.LayoutParams(-1, -2))
        return box
    }

    private fun tiles(): View = Grid(a, k.dp(152), k.dp(12), 6).apply {
        fun tile(t: Tile, title: String, sub: String, f: () -> Unit) = addView(k.col().apply {
            background = k.pressable(k.shape(pal.panel, 26), 26); isClickable = true; isFocusable = true; setPadding(k.dp(16), k.dp(14), k.dp(16), k.dp(16)); setOnClickListener { f() }
            addView(TileArt(a, pal, t), k.lp(h = k.dp(96)))
            addView(k.text(title, 17, face = Fonts.bold), k.lp(top = 10)); addView(k.ellipsized(k.note(sub), 2), k.lp(top = 3))
        })
        tile(Tile.BUTTONS, "Botones", "Qué hace cada uno") { a.padSection = PadSection.BUTTONS; a.show(Tab.PAD) }
        tile(Tile.CURSOR, "Cursor", "${Prefs.style.title}, tamaño y velocidad") { a.show(Tab.CURSOR) }
        tile(Tile.KEYBOARD, "Teclado", "Tema ${Prefs.kbTheme.title.lowercase()}") { a.show(Tab.KEYBOARD) }
        tile(Tile.WHEEL, "Rueda", "Tus herramientas") { a.show(Tab.WHEEL) }
        tile(Tile.LIGHT, "Luz y vibración", if (Pad.hasLight) "Color y efectos" else "Fuerza y estilo") { a.padSection = if (Pad.hasLight) PadSection.LIGHT else PadSection.VIBRATION; a.show(Tab.PAD) }
        tile(Tile.APPS, "Apps y juegos", "Cómo actúa en cada una") { a.show(Tab.APPS) }
    }

    /** Los pasos reales para una app instalada fuera de Play Store, en orden. */
    private fun setup(): View {
        fun step(n: Int, title: String, sub: String, btn: View?) = k.row().apply {
            gravity = Gravity.TOP; setPadding(k.dp(18), k.dp(16), k.dp(18), k.dp(16))
            addView(k.text("$n", 17, pal.onAccent, Fonts.head).apply { gravity = Gravity.CENTER; background = k.shape(pal.accent, 16) }, LinearLayout.LayoutParams(k.dp(30), k.dp(30)))
            addView(k.col(k.text(title, 17, face = Fonts.bold)).apply { addView(k.note(sub), k.lp(top = 4)); btn?.let { addView(it, LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(12) }) } }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(14) })
        }
        return k.col(k.section("Cómo activarlo")).apply {
            addView(k.panel(
                step(1, "Intenta activarlo", "En Accesibilidad entra a Apps instaladas, elige PadCursor y enciéndelo. Si Android dice que el ajuste está restringido, sigue con el paso 2.", k.button("Abrir Accesibilidad", R.drawable.ic_tune) { a.openAccessibility() }),
                step(2, "Si sale restringido, permítelo", "En la información de la app toca los tres puntos de arriba y elige Permitir ajustes restringidos. Android lo pide para las apps que no vienen de Play Store.", k.button("Información de la app", R.drawable.ic_info) { a.go(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.packageName, null))) }),
                step(3, "Regresa y enciéndelo", "Al volver a Accesibilidad ya te dejará. PadCursor usa este permiso para leer el control, tocar la pantalla y escribir. No se conecta a internet.", null),
            ), k.lp(top = 12))
        }
    }

    private fun screens(s: PadService): View {
        val now = s.stage?.display?.displayId
        val rows = Screens.all(a).map { d ->
            val here = d.displayId == now; val kind = Screens.kind(a, d)
            k.row().apply {
                setPadding(k.dp(18), k.dp(14), k.dp(18), k.dp(14))
                addView(k.icon(when (kind) { ScreenKind.BIG -> R.drawable.ic_monitor; ScreenKind.TABLET -> R.drawable.ic_tablet; else -> R.drawable.ic_phone }, if (here) pal.accentText else pal.soft, 28))
                addView(k.col(k.text(kind.title, 16.5, face = Fonts.bold)).apply { addView(k.note("${Screens.size(a, d).let { "${it.width()} x ${it.height()}" }}, ${Math.round(d.refreshRate)} Hz"), k.lp(top = 3)) }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(14) })
                addView(if (here) k.text("Cursor aquí", 15, pal.accentText, Fonts.bold) else k.button("Traer cursor") { s.useDisplay(d.displayId) })
            }
        }
        val pref = k.toggle("Preferir la pantalla externa", "Al conectar un monitor, una TV o DeX, el cursor se pasa solo.", Prefs.preferExternal) { Prefs.preferExternal = it }
        return k.group("Pantallas", R.drawable.ic_screens, if (rows.size == 1) "Solo esta" else "${rows.size} conectadas", rows.size > 1, *(rows + pref + k.link("Al conectar un monitor", if (Prefs.autoOn) "Se hace solo lo que elegiste." else "Que abra tu acomodo, cambie de perfil y ponga el volumen.", R.drawable.ic_auto) { a.tool(Tool.AUTO) }).toTypedArray())
    }

    private fun general(s: PadService?): View {
        val v = a.packageManager.getPackageInfo(a.packageName, 0).versionName
        val crash = File(a.filesDir, "crash.txt").exists()
        val look = k.group("Aspecto de la app", R.drawable.ic_palette, "${Prefs.theme.title}, ${Prefs.backdrop.title.lowercase()}", false,
            k.pick("Tema", ThemeMode.values().toList(), Prefs.theme, { it.title }) { Prefs.theme = it; a.build() },
            k.pick("Tono de la app", Backdrop.values().toList(), Prefs.backdrop, { it.title }, "El color fuerte es el de tu cursor.") { Prefs.backdrop = it; a.build() },
        )
        val store = k.group("Perfiles y respaldo", R.drawable.ic_profile, com.lalocf.padcursor.core.Profiles.current.ifEmpty { "Guarda y lleva tus ajustes" }, false,
            k.link("Mis controles", "Cada uno con su configuración, y si tiene actualización.", R.drawable.ic_devices) { a.padSection = PadSection.MINE; a.show(Tab.PAD) },
            k.link("Perfiles y respaldo", com.lalocf.padcursor.core.Profiles.current.ifEmpty { null }?.let { "En uso: $it" } ?: "Guarda varios juegos de ajustes, o llévalos a otro equipo.", R.drawable.ic_profile) { a.profileSheet() },
        )
        val more = k.group("Ayuda e información", R.drawable.ic_info, if (crash) "Hubo un cierre inesperado" else "Informe, versión y ajustes originales", crash,
            k.link("Copiar informe", if (crash) "Hubo un cierre inesperado. Cópialo y mándalo para arreglarlo." else "Datos de tu control y pantallas, por si algo falla.", R.drawable.ic_copy) {
                a.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("PadCursor", Report.build(a)))
                android.widget.Toast.makeText(a, "Informe copiado", android.widget.Toast.LENGTH_SHORT).show()
            },
            k.link("Volver a los ajustes originales", "Borra todo lo que cambiaste, también las palabras aprendidas.", R.drawable.ic_undo) {
                a.openSheet("¿Volver a los ajustes originales?", k.col(k.text("Se pierden colores, botones, rueda y ajustes por app.", 16, pal.soft)).apply {
                    addView(Flow(a, k.dp(10)).apply { addView(k.button("Borrar mis ajustes", R.drawable.ic_undo, Kit.Btn.MAIN) { Prefs.resetAll(); com.lalocf.padcursor.core.PerPad.clear(); com.lalocf.padcursor.service.Follow.forget(a); a.build() }); addView(k.button("Cancelar") { a.closeSheet() }) }, k.lp(top = 18)); setPadding(0, 0, 0, k.dp(10))
                })
            },
            k.link("PadCursor $v", "Por LaloCF. Ver el proyecto en GitHub.", R.drawable.ic_info) { a.go(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/LaloCF2/PadCursor"))) },
        )
        val motor = k.panel(a.motorRow()); val l = listOfNotNull(motor, s?.let { screens(it) }, store, look, more)
        if (a.widthDp < 900) return k.col().apply { l.forEachIndexed { i, v -> addView(v, k.lp(top = if (i == 0) 0 else 12)) } }
        val left = k.col(); val right = k.col(); l.forEachIndexed { i, v -> (if (i % 2 == 0) left else right).let { it.addView(v, k.lp(top = if (it.childCount == 0) 0 else 12)) } }
        return LinearLayout(a).apply { addView(left, LinearLayout.LayoutParams(0, -2, 1f)); addView(right, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(24) }) }
    }
}
