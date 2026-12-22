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
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.core.Screens
import com.lalocf.padcursor.core.ThemeMode
import com.lalocf.padcursor.service.PadService
import java.io.File

class HomePage(private val a: MainActivity) {
    private val k = a.kit; private val pal = a.pal

    fun build(): View {
        val s = PadService.instance
        val out = k.col()
        out.addView(hero(s))
        if (s == null) out.addView(setup(), k.lp(top = 26))
        else {
            out.addView(k.section("Tus botones"), k.lp(top = 30)); out.addView(buttons(), k.lp(top = 12))
            out.addView(screens(s), k.lp(top = 30))
        }
        out.addView(k.section("Ajustes de la app"), k.lp(top = 30)); out.addView(general(), k.lp(top = 12))
        return out
    }

    private fun hero(s: PadService?): View {
        val (title, sub) = when {
            s == null -> "Usa tu control como mouse y teclado" to "Activa PadCursor una sola vez y funcionará encima de cualquier app."
            !Pad.connected -> "Conecta tu control" to "Por Bluetooth o por cable. El cursor aparece solo en cuanto se conecte."
            s.autoPausedBy != null -> "En pausa por un juego" to "El control quedó libre para jugar. Presiona Menú y Ver a la vez para usar el cursor aquí."
            !s.active -> "En pausa" to "Presiona Menú y Ver a la vez en el control para seguir."
            else -> "Tu control ya mueve el cursor" to "Joystick derecho para mover, A para hacer clic. Puedes salir de la app: sigue funcionando."
        }
        val info = k.col(k.title(title)); info.addView(k.text(sub, 17, pal.soft), k.lp(top = 8))
        Pad.device?.let { d ->
            val bat = runCatching { d.batteryState.takeIf { it.isPresent && it.capacity in 0f..1f }?.capacity }.getOrNull()
            info.addView(k.row(k.icon(R.drawable.ic_gamepad, pal.good, 22), k.text(d.name + (bat?.let { ", batería ${(it * 100).toInt()}%" } ?: ""), 15.5, pal.ink, Fonts.medium).apply { setPadding(k.dp(9), 0, 0, 0) }), k.lp(top = 16))
        }
        val act = Flow(a, k.dp(10))
        when {
            s == null -> act.addView(k.button("Activar PadCursor", R.drawable.ic_power, Kit.Btn.MAIN) { a.openAccessibility() })
            !Pad.connected -> act.addView(k.button("Abrir Bluetooth", R.drawable.ic_bluetooth, Kit.Btn.MAIN) { a.go(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) })
            s.active -> act.addView(k.button("Pausar", R.drawable.ic_pause) { s.togglePause() })
            else -> act.addView(k.button("Seguir", R.drawable.ic_play, Kit.Btn.MAIN) { s.togglePause() })
        }
        info.addView(act, k.lp(top = 20))
        val pad = ControllerView(a, pal).apply { contentDescription = "Dibujo de tu control en vivo" }
        return if (a.widthDp >= 760) LinearLayout(a).apply {
            gravity = Gravity.CENTER_VERTICAL; addView(info, LinearLayout.LayoutParams(0, -2, 1f)); addView(pad, LinearLayout.LayoutParams(0, -2, 1.05f).apply { leftMargin = k.dp(32) })
        } else k.col().apply { addView(pad, k.lp()); addView(info, k.lp(top = 14)) }
    }

    /** Los pasos reales para una app instalada fuera de Play Store, en orden. */
    private fun setup(): View {
        fun step(n: Int, title: String, sub: String, btn: View?) = k.row().apply {
            gravity = Gravity.TOP; setPadding(k.dp(18), k.dp(16), k.dp(18), k.dp(16))
            addView(k.text("$n", 17, pal.onAccent, Fonts.head).apply { gravity = Gravity.CENTER; background = k.shape(pal.accent, 16) }, LinearLayout.LayoutParams(k.dp(30), k.dp(30)))
            addView(k.col(k.text(title, 17.5, face = Fonts.bold)).apply { addView(k.note(sub), k.lp(top = 4)); btn?.let { addView(it, LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(12) }) } }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(14) })
        }
        return k.col(k.section("Cómo activarla")).apply {
            addView(k.panel(
                step(1, "Intenta activarla", "En Accesibilidad entra a Apps instaladas, elige PadCursor y enciéndelo. Si Android dice que el ajuste está restringido, sigue con el paso 2.", k.button("Abrir Accesibilidad", R.drawable.ic_tune) { a.openAccessibility() }),
                step(2, "Si sale restringido, permítelo", "En la información de la app toca los tres puntos de arriba y elige Permitir ajustes restringidos. Android lo pide para las apps que no vienen de Play Store.", k.button("Información de la app", R.drawable.ic_info) { a.go(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.packageName, null))) }),
                step(3, "Regresa y enciéndela", "Al volver a Accesibilidad ya te dejará. PadCursor usa este permiso para leer el control, tocar la pantalla y escribir. No se conecta a internet.", null),
            ), k.lp(top = 12))
        }
    }

    private fun buttons(): View = Grid(a, k.dp(250), k.dp(10), 4).apply {
        fun cell(g: View, t: String) = addView(k.row(FrameLayout(a).apply { val s = g.layoutParams; addView(g, FrameLayout.LayoutParams(s.width, s.height, Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(k.dp(50), k.dp(34)) }, k.ellipsized(k.text(t, 16, face = Fonts.medium), 2).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(10) } }).apply { background = k.shape(pal.panel, 16); setPadding(k.dp(10), k.dp(11), k.dp(12), k.dp(11)); minimumHeight = k.dp(56) })
        fun ic(r: Int) = k.icon(r, pal.accentText, 30)
        cell(ic(R.drawable.ic_stick), if (Prefs.swapSticks) "Joystick izquierdo: cursor" else "Joystick derecho: cursor")
        cell(ic(R.drawable.ic_scroll), if (Prefs.swapSticks) "Joystick derecho: desplazar" else "Joystick izquierdo: desplazar")
        cell(ic(R.drawable.ic_dpad), "Cruceta: " + Prefs.dpad.title.lowercase())
        PadButton.values().forEach { cell(k.glyph(it, 32), Prefs.action(it).title) }
    }

    private fun screens(s: PadService): View {
        val now = s.stage?.display?.displayId
        val rows = Screens.all(a).map { d ->
            val here = d.displayId == now; val kind = Screens.kind(a, d)
            k.row().apply {
                setPadding(k.dp(18), k.dp(14), k.dp(18), k.dp(14))
                addView(k.icon(when (kind) { com.lalocf.padcursor.core.ScreenKind.BIG -> R.drawable.ic_monitor; com.lalocf.padcursor.core.ScreenKind.TABLET -> R.drawable.ic_tablet; else -> R.drawable.ic_phone }, if (here) pal.accentText else pal.soft, 28))
                addView(k.col(k.text(kind.title, 16.5, face = Fonts.bold)).apply { addView(k.note("${Screens.size(a, d).let { "${it.width()} x ${it.height()}" }}, ${Math.round(d.refreshRate)} Hz"), k.lp(top = 3)) }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(14) })
                addView(if (here) k.text("Cursor aquí", 15, pal.accentText, Fonts.bold) else k.button("Traer cursor") { s.useDisplay(d.displayId) })
            }
        }
        val pref = k.toggle("Preferir la pantalla externa", "Al conectar un monitor, una TV o DeX, el cursor se pasa solo.", Prefs.preferExternal) { Prefs.preferExternal = it }
        return k.col(k.section("Pantallas")).apply { addView(k.panel(*(rows + pref).toTypedArray()), k.lp(top = 12)) }
    }

    private fun general(): View {
        val theme = k.padded(k.col(k.text("Tema", 16.5, face = Fonts.medium)).apply { addView(k.choices(ThemeMode.values().toList(), Prefs.theme, { it.title }) { Prefs.theme = it; a.build() }, k.lp(top = 10)) })
        fun link(t: String, sub: String, icon: Int, f: () -> Unit) = k.row(k.icon(icon, pal.soft, 24), k.col(k.text(t, 16.5, face = Fonts.medium)).apply { addView(k.note(sub), k.lp(top = 3)); layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(14) } }).apply {
            setPadding(k.dp(18), k.dp(14), k.dp(18), k.dp(14)); background = k.pressable(null, 14); isClickable = true; isFocusable = true; setOnClickListener { f() }
        }
        val v = a.packageManager.getPackageInfo(a.packageName, 0).versionName
        val crash = File(a.filesDir, "crash.txt").exists()
        return k.panel(
            theme,
            link("Copiar informe", if (crash) "Hubo un cierre inesperado. Cópialo y mándalo para arreglarlo." else "Datos de tu control y pantallas, por si algo falla.", R.drawable.ic_copy) {
                a.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("PadCursor", Report.build(a)))
                android.widget.Toast.makeText(a, "Informe copiado", android.widget.Toast.LENGTH_SHORT).show()
            },
            link("PadCursor $v", "Por LaloCF. Ver el proyecto en GitHub.", R.drawable.ic_info) { a.go(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/LaloCF2/PadCursor"))) },
        )
    }
}
