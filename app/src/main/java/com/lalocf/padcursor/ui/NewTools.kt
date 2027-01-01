package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Apps
import com.lalocf.padcursor.core.Combo
import com.lalocf.padcursor.core.Feelings
import com.lalocf.padcursor.core.Firmware
import com.lalocf.padcursor.core.Knock
import com.lalocf.padcursor.core.Layouts
import com.lalocf.padcursor.core.Led
import com.lalocf.padcursor.core.LedKey
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadAction
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.PadViewPlace
import com.lalocf.padcursor.core.PanelItem
import com.lalocf.padcursor.core.PerPad
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Profiles
import com.lalocf.padcursor.core.Seen
import com.lalocf.padcursor.core.Stats
import com.lalocf.padcursor.core.Tune
import com.lalocf.padcursor.motor.Motor
import com.lalocf.padcursor.overlay.GamePanel
import com.lalocf.padcursor.service.AlertStyle
import com.lalocf.padcursor.service.BluetoothBattery
import com.lalocf.padcursor.service.PadExtras
import com.lalocf.padcursor.service.PadService
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.roundToInt

private fun MainActivity.say(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
fun walked(m: Double) = if (m < 20) "%.1f m".format(m) else if (m < 1000) "${m.roundToInt()} m" else "%.1f km".format(m / 1000)

/** Todas las secciones del control de un vistazo. */
fun MainActivity.sectionMenu() {
    val k = kit; val body = k.col().apply { setPadding(0, 0, 0, k.dp(12)) }
    for ((t, l) in listOf("Lo que hace" to listOf(PadSection.BUTTONS, PadSection.COMBOS, PadSection.DPAD), "Cómo se siente" to listOf(PadSection.STICKS, PadSection.TOUCH, PadSection.VIBRATION, PadSection.LIGHT), "Tu control" to listOf(PadSection.POWER, PadSection.MINE, PadSection.TEST, PadSection.FIX))) {
        body.addView(k.text(t, 15.5, pal.soft, Fonts.bold), k.lp(top = if (body.childCount == 0) 0 else 18))
        body.addView(Grid(this, k.dp(140), k.dp(8), 3).apply { l.forEach { s -> val on = s == padSection; val fg = if (on) pal.onAccent else pal.ink
            addView(k.row(k.icon(s.icon, fg, 23), k.ellipsized(k.text(s.title, 15.5, fg, Fonts.bold), 2).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(11) } }).apply { background = k.pressable(k.shape(if (on) pal.accent else pal.panel, 18), 18); setPadding(k.dp(14), k.dp(16), k.dp(10), k.dp(16)); isClickable = true; isFocusable = true; setOnClickListener { closeSheet(); padSection = s; show(Tab.PAD) } }) } }, k.lp(top = 8))
    }
    openSheet("Ajustes del control", body)
}

// ---------------------------------------------------------------- Atajos
/** Uno por renglón: los botones, cuánto se mantienen y qué hacen. */
private fun MainActivity.comboRow(c: Combo, end: View, f: () -> Unit): View { val k = kit
    return k.row(k.col().apply { addView(KeysView(this@comboRow, pal, c.keys), LinearLayout.LayoutParams(-2, -2)); gravity = Gravity.START; layoutParams = LinearLayout.LayoutParams(-2, -2); if (c.time > 0) addView(k.row(k.icon(R.drawable.ic_timer, pal.accentText, 15), k.text(c.timeText, 13.5, pal.accentText, Fonts.bold).apply { setPadding(k.dp(4), 0, 0, 0) }), LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(3); leftMargin = k.dp(3) }) },
        k.col(k.ellipsized(k.text(c.bind.title(this), 16, face = Fonts.medium), 2)).apply { if (c.game) addView(k.note("También en juegos"), k.lp(top = 2)); layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(16) } }, end).apply { setPadding(k.dp(14), k.dp(12), k.dp(12), k.dp(12)); background = k.pressable(null, 14); isClickable = true; isFocusable = true; setOnClickListener { f() } } }

fun MainActivity.comboList(redo: () -> Unit): View {
    val k = kit; val all = Prefs.combos; fun rows(l: List<Combo>) = l.map { c -> comboRow(c, k.icon(R.drawable.ic_right, pal.soft, 24)) { comboSheet(c, redo) } }.toTypedArray()
    val quick = all.filter { it.time == 0 }; val slow = all.filter { it.time > 0 }; val first = quick.groupBy { it.keys.first() }
    return k.col(k.note("Junta los botones que quieras: dos, tres, o uno solo si lo mantienes varios segundos. Funcionan encima de cualquier app.")).apply {
        addView(Flow(this@comboList, k.dp(10)).apply { addView(k.button("Nuevo atajo", R.drawable.ic_add, Kit.Btn.MAIN) { newCombo(redo = redo) }); addView(k.button("Atajos listos", R.drawable.ic_wand) { readyCombos(redo) }); addView(k.button("Verlos en pantalla", R.drawable.ic_help) { PadService.instance?.stage?.openHelp() ?: say("Activa PadCursor primero") }) }, k.lp(top = 14))
        if (slow.isNotEmpty()) addView(k.group("Manteniendo unos segundos", R.drawable.ic_timer, if (slow.size == 1) "1 atajo" else "${slow.size} atajos", true, *rows(slow)), k.lp(top = 16))
        // Los que empiezan con el mismo botón van juntos: así se encuentran rápido.
        first.entries.sortedByDescending { it.value.size }.forEachIndexed { i, (b, l) -> val n = Combo.button(b)?.let { Pad.kind.name(it) } ?: "Cruceta ${Combo.dir(b)?.title?.lowercase()}"; addView(k.group("Con $n", R.drawable.ic_combo, l.joinToString { it.bind.short(this@comboList).lowercase() }, i < 1, *rows(l)), k.lp(top = 12)) }
        if (all.isEmpty()) addView(k.panel(k.missing("No tienes ningún atajo.")), k.lp(top = 16))
        addView(k.note("${Pad.kind.pauseCombo} siempre pausa o sigue, y no se puede cambiar."), k.lp(top = 12))
        addView(k.button("Volver a los originales", R.drawable.ic_undo) { Prefs.resetCombos(); redo() }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(14) })
    }
}
/** Lista para poner y quitar atajos con un toque. */
fun MainActivity.readyCombos(redo: () -> Unit) {
    val k = kit; val body = k.col(k.note("Toca uno para ponerlo o quitarlo. Si sus botones ya hacían otra cosa, se cambia por la nueva.")).apply { setPadding(0, 0, 0, k.dp(12)) }
    for ((t, l) in Combo.ready) {
        val cs = l.mapNotNull { Combo.parse(it) }.filter { c -> c.buttons.all { Pad.kind.has(it) } }; if (cs.isEmpty()) continue
        body.addView(k.text(t, 17, face = Fonts.bold), k.lp(top = 20))
        body.addView(k.panel(*cs.map { c -> val old = Prefs.combos.firstOrNull { it.same(c) }; val on = old?.line == c.line
            k.col(comboRow(c, k.icon(if (on) R.drawable.ic_check else R.drawable.ic_add, if (on) pal.accentText else pal.soft, 24)) { Prefs.combos = Prefs.combos.filter { !it.same(c) } + if (on) emptyList() else listOf(c); val y = sheetScroll; redo(); readyCombos(redo); sheetTo(y) }).apply { if (old != null && !on) addView(k.note("Ahora hace: ${old.bind.short(this@readyCombos).lowercase()}${if (old.time != c.time && old.time > 0) ", con ${old.timeText}" else ""}").apply { setPadding(k.dp(16), 0, k.dp(16), k.dp(12)) }) } }.toTypedArray()), k.lp(top = 10))
    }
    openSheet("Atajos listos", body)
}
private val TIMES = 500f..10_000f
private fun secs(v: Float) = if (v < 300f) "Al instante" else "%.1f s".format(v / 1000f).replace(".0 s", " s").replace(",0 s", " s")
private fun step(v: Float) = if (v < 300f) 0 else (v / 500f).roundToInt().coerceAtLeast(1) * 500
private fun MainActivity.comboSheet(c0: Combo, redo: () -> Unit) {
    var c = c0; val k = kit; fun put(n: Combo?) { Prefs.combos = Prefs.combos.filter { n == null || it === c || !it.same(n) }.mapNotNull { if (it === c) n else it }; if (n != null) c = n }
    val rows = arrayListOf<View>(k.link(c.bind.title(this), "Cambiar lo que hace", c.bind.action.icon) { pickBind("¿Qué hace?", c.bind) { put(Combo(c.keys, it, c.game, c.time)); redo() } })
    if (!c.bind.action.held || c.time > 0) rows.add(k.slider("Cuánto mantenerlo", if (c.keys.size > 1) 0f else 500f, TIMES.endInclusive, c.time.toFloat(), { secs(step(it).toFloat()) }) { put(Combo(c.keys, c.bind, c.game, step(it))) })
    if (c.canGame) rows.add(k.toggle("También dentro de los juegos", if (c.time > 0) "El juego también recibe el botón mientras tanto." else "El último botón ya no le llega al juego mientras mantienes el primero.", c.game) { put(Combo(c.keys, c.bind, it, c.time)) })
    rows.add(k.link("Quitar", "Los botones vuelven a hacer solo lo suyo.", R.drawable.ic_trash) { closeSheet(); put(null); redo() })
    openSheet("Atajo", k.col().apply { addView(KeysView(this@comboSheet, pal, c.keys, 22f), LinearLayout.LayoutParams(-2, -2)); addView(k.panel(*rows.toTypedArray()), k.lp(top = 16)); setPadding(0, 0, 0, k.dp(12)) }); onSheetClosed = { redo() }
}
/** Tarjeta donde se van juntando los botones, con el tiempo que hay que mantenerlos. */
fun MainActivity.timePanel(value: Int, onChange: (Int) -> Unit) = kit.panel(kit.slider("Cuánto mantenerlos", 0f, TIMES.endInclusive, value.toFloat(), { secs(step(it).toFloat()) }) { onChange(step(it)) })

// ---------------------------------------------------------------- Herramientas de la 0.7.0
/** Llena la hoja y regresa lo que se queda fijo arriba, si algo. */
fun MainActivity.newTool(t: Tool, body: LinearLayout, again: () -> Unit): View? {
    val k = kit; fun add(v: View, top: Int = 14) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
    fun head(s: String) = add(k.text(s, 17, face = Fonts.bold), 22)
    fun wrap(v: View) = FrameLayout(this).apply { addView(v, FrameLayout.LayoutParams(-2, -2)) }
    when (t) {
        Tool.TUNE -> {
            add(k.note("Como en la app de accesorios de Xbox, pero distinto en cada juego: joysticks, gatillos, ejes invertidos y vibración. También quita el movimiento fantasma de un joystick gastado."))
            add(k.panel(k.toggle("Ajustar el control en juegos", "Solo en los que elijas abajo.", Prefs.tunes) { Prefs.tunes = it; again() }))
            if (!Motor.ready) add(k.panel(k.missing("Esto solo funciona con el modo avanzado."), motorRow()), 12)
            add(wrap(k.button("Elegir un juego", R.drawable.ic_add, Kit.Btn.MAIN) { pickApp("¿En qué juego?") { Prefs.tunes = true; tuneSheet(it) } }))
            val l = Prefs.tuneApps(); if (l.isNotEmpty()) { head("Juegos ajustados"); add(k.panel(*l.map { p -> k.link(Apps.name(this, p), "Cambiar o quitar", R.drawable.ic_tuned) { tuneSheet(p) } }.toTypedArray()), 10) }
            add(k.note("El juego ve un control de Xbox con tus cambios ya puestos. En juegos en línea con sistema contra trampas, revisa sus reglas."), 12)
        }
        Tool.PANEL -> {
            val u = minOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels) / 1080f; val v = GamePanel(this, u, { 47 * 60_000L }, true)
            val art = FrameLayout(this).apply { background = k.shape(pal.deep, 24); minimumHeight = k.dp(96); setPadding(k.dp(10), k.dp(14), k.dp(10), k.dp(14)); addView(v, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)) }
            add(k.note("Un cuadrito en la orilla mientras juegas."))
            add(k.panel(k.toggle("Mostrarlo al jugar", "Sale y se va solo con el juego.", Prefs.gamePanel) { Prefs.gamePanel = it }, *PanelItem.values().map { i -> k.toggle(i.title, null, Prefs.panelItem(i)) { Prefs.setPanelItem(i, it); v.restyle() } }.toTypedArray()))
            add(k.panel(k.pick("Dónde", PadViewPlace.values().toList(), Prefs.panelPlace, { it.title }) { Prefs.panelPlace = it }, k.toggle("En columna", null, Prefs.panelColumn) { Prefs.panelColumn = it; v.restyle() }, k.slider("Tamaño", 0.6f, 1.8f, Prefs.panelSize, ::pct) { Prefs.panelSize = it; v.restyle() }, k.slider("Opacidad", 0.3f, 1f, Prefs.panelAlpha, ::pct) { Prefs.panelAlpha = it; v.restyle() }), 12)
            add(shortcut(PadAction.GAME_PANEL, "Encenderlo y apagarlo sin salir del juego", again))
            return art
        }
        Tool.FILM -> {
            add(k.note("Cuando un video ocupa toda la pantalla, en YouTube y otras apps de video, el cursor se esconde y los botones manejan el video."))
            add(k.panel(k.toggle("Entrar solo", "Al ver un video en pantalla completa.", Prefs.film) { Prefs.film = it }, k.toggle("Botones para el video", null, Prefs.filmKeys) { Prefs.filmKeys = it }, k.toggle("Bajar la luz del control", null, Prefs.filmLight) { Prefs.filmLight = it }))
            fun way(keys: List<String>, s: String) = k.row(KeysView(this, pal, keys), k.text(s, 15.5).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(14) } }).apply { setPadding(k.dp(18), k.dp(11), k.dp(18), k.dp(11)) }
            head("Mientras ves el video"); add(k.panel(way(listOf("A"), "Pausar y seguir"), way(listOf("LEFT"), "10 segundos atrás"), way(listOf("RIGHT"), "10 segundos adelante"), way(listOf("UP"), "Subir volumen"), way(listOf("DOWN"), "Bajar volumen"), way(listOf("X"), "Silenciar"), way(listOf("LT"), "Video anterior"), way(listOf("RT"), "Video siguiente"), way(listOf("B"), "Salir de la pantalla completa")), 10)
            add(k.note("Mueve el joystick y el cursor regresa un momento, con los botones de siempre."), 12)
            add(shortcut(PadAction.FILM, "Encenderlo a mano en cualquier app", again))
            add(k.note("En Apps puedes decir que una app siempre o nunca lo use.${if (!Motor.ready) " Sin el modo avanzado, adelantar depende de que la app lo permita." else ""}"), 12)
        }
        Tool.AUTO -> {
            add(k.note("Conecta tu monitor o DeX y PadCursor deja todo como te gusta."))
            add(k.panel(k.toggle("Hacerlo solo al conectar", null, Prefs.autoOn) { Prefs.autoOn = it; again() }))
            val ls = Layouts.all; val ps = Profiles.names
            add(k.panel(if (ls.isEmpty()) k.link("Abrir un acomodo de ventanas", "Todavía no guardas ninguno. Toca para ver cómo.", R.drawable.ic_layouts) { tool(Tool.LAYOUTS) } else k.pick("Abrir un acomodo de ventanas", listOf(0) + ls.map { it.id }, Prefs.autoLayout.takeIf { i -> ls.any { it.id == i } } ?: 0, { i -> ls.firstOrNull { it.id == i }?.name ?: "Ninguno" }) { Prefs.autoLayout = it },
                if (ps.isEmpty()) k.link("Cambiar de perfil", "Todavía no guardas ninguno. Toca para crear uno.", R.drawable.ic_profile) { profileSheet() } else k.pick("Cambiar de perfil", listOf("") + ps, Prefs.autoProfile.takeIf { it in ps } ?: "", { it.ifEmpty { "El que esté" } }) { Prefs.autoProfile = it },
                k.slider("Poner el volumen", -5f, 100f, Prefs.autoVolume.toFloat().let { if (it < 0) -5f else it }, { if (it < 0f) "No tocarlo" else "${it.toInt()}%" }) { Prefs.autoVolume = if (it < 0f) -1 else it.toInt() },
                k.toggle("Regresar todo al desconectar", "El volumen y el perfil que tenías.", Prefs.autoBack) { Prefs.autoBack = it }))
            if (!Prefs.preferExternal) add(k.panel(k.missing("Para esto, el cursor debe pasarse solo a la pantalla externa."), k.toggle("Preferir la pantalla externa", null, false) { Prefs.preferExternal = it; again() }), 12)
            if (!Motor.ready) add(k.panel(k.missing("Sin el modo avanzado, las ventanas del acomodo se abren pero pueden no quedar en su lugar."), motorRow()), 12)
        }
        Tool.ALERTS -> {
            add(k.note("Que el control vibre o destelle distinto según quién te escribe. PadCursor solo ve de qué app llegó, nunca lo que dice."))
            add(k.panel(k.toggle("Avisar en el control", "Solo de las apps que elijas.", Prefs.alerts) { Prefs.alerts = it; again() }, k.toggle("También mientras juego", null, Prefs.alertsInGame) { Prefs.alertsInGame = it }))
            add(wrap(k.button("Elegir una app", R.drawable.ic_add, Kit.Btn.MAIN) { pickApp("¿De qué app?") { Prefs.alerts = true; if (Prefs.alertLine(it) == null) Prefs.setAlertLine(it, AlertStyle(Knock.TWO, 0).line); alertSheet(it) } }))
            val l = Prefs.alertApps(); if (l.isNotEmpty()) { head("Apps que avisan"); add(k.panel(*l.map { p -> k.link(Apps.name(this, p), AlertStyle.of(p)!!.knock.title, R.drawable.ic_ring) { alertSheet(p) } }.toTypedArray()), 10) }
            if (Pad.connected && !Pad.hasLight) add(k.note("Tu control no tiene luz de color que se pueda cambiar, así que solo vibra."), 12)
        }
        Tool.FIND -> {
            add(k.note("Si se quedó entre los cojines: vibra y brilla hasta un minuto. Se detiene al presionar cualquiera de sus botones."))
            val s = PadService.instance
            if (s == null || !Pad.connected) add(k.panel(k.missing(if (s == null) "Activa PadCursor primero." else "Tiene que estar prendido y conectado. Si ya se apagó, Android no tiene forma de llamarlo.")))
            else add(wrap(k.button(if (s.alerts.finding) "Detener" else "Buscar mi control", R.drawable.ic_find, Kit.Btn.MAIN) { s.alerts.find(); again() }))
        }
        Tool.NUMBERS -> numbers(body, again)
        Tool.GLOW -> return glowTool(body)
        Tool.THRILL -> thrillTool(body, again)
        Tool.BUZZ -> buzzTool(body, again)
        Tool.CONSOLE -> {
            add(k.note("Tus juegos a pantalla completa, con sus portadas, cuánto los has jugado y todo manejado con el control."))
            add(wrap(k.button("Abrir", R.drawable.ic_console, Kit.Btn.MAIN) { closeSheet(false); PadService.instance?.let { Console.open(it) } ?: startActivity(android.content.Intent(this, Console::class.java)) }))
            add(k.panel(k.toggle("Abrirlo al prender el control", "Solo si estás en la pantalla de inicio. No interrumpe lo que estés haciendo.", Prefs.consoleAuto) { Prefs.consoleAuto = it }, k.toggle("Sonidos", null, Prefs.consoleSound) { Prefs.consoleSound = it }, k.toggle("Vibrar al moverte", null, Prefs.consoleFeel) { Prefs.consoleFeel = it }, k.toggle("Descanso", "Tras un rato sin tocarlo, sale tu control girando con la hora.", Prefs.consoleRest) { Prefs.consoleRest = it }))
            add(shortcut(PadAction.CONSOLE, "Abrirlo desde cualquier app", again))
            val hid = Prefs.consoleHide; if (hid.isNotEmpty()) { head("Escondidas"); add(k.panel(*hid.map { p -> k.link(Apps.name(this, p), "Volver a mostrar", R.drawable.ic_hide) { Prefs.consoleHide = Prefs.consoleHide - p; again() } }.toTypedArray()), 10) }
            add(k.note("Con ${Pad.kind.name(PadButton.X)} sobre un juego puedes ponerle la portada que quieras, hacerlo favorito o esconderlo. El joystick derecho inclina la portada."), 12)
        }
        Tool.TEACH -> teachTool(body, again)
        Tool.SIGHT -> sightTool(body, again)
        Tool.BOOST -> boostTool(body, again)
        Tool.WALL -> wallTool(body, again)
        Tool.NIGHT -> nightTool(body, again)
        Tool.PROGRESS -> progressTool(body, again)
        Tool.SONGS -> songsTool(body, again)
        Tool.COPY -> {
            add(k.note("Pon el cursor sobre un texto, aunque la app no deje seleccionarlo, y usa el atajo. Queda copiado, listo para pegar."))
            add(shortcut(PadAction.COPY_ANY, "Copiar lo que señalo", again)); add(k.panel(k.toggle("Qué hacer con lo copiado", "Al copiar sale una barrita para traducir, buscar, abrir enlaces o compartir. Se usa con el cursor, o con la cruceta y ${Pad.kind.name(PadButton.A)}.", Prefs.copyMenu) { Prefs.copyMenu = it }))
            Prefs.combos.firstOrNull { it.bind.action == PadAction.COPY }?.let { c -> add(k.note("También lo hace tu atajo de copiar, ${c.keys.joinToString(" + ") { n -> Combo.button(n)?.let { Pad.kind.label(it) } ?: "cruceta" }}, cuando no hay nada seleccionado."), 10) }
            head("Repítelo para copiar más"); fun way(n: String, s: String) = k.row(k.text(n, 17, pal.accentText, Fonts.head).apply { layoutParams = LinearLayout.LayoutParams(k.dp(74), -2) }, k.text(s, 15.5).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }).apply { setPadding(k.dp(18), k.dp(12), k.dp(18), k.dp(12)) }
            add(k.panel(way("1 vez", "Lo que señalas"), way("2 veces", "El bloque donde está"), way("3 veces", "Todo lo que se ve en la pantalla")), 10)
            add(k.note("Un marco enseña lo que se copió. No lee letras dentro de una foto o un video, ni contraseñas."), 12)
        }
        else -> {}
    }
    return null
}

// ---------------------------------------------------------------- Tus números
private fun like(m: Double) = when {
    m < 12 -> "Ya casi lo que mide un camión."; m < 105 -> "Como ${(m / 12).roundToInt()} camiones en fila."; m < 5636 -> "Como ${(m / 105).roundToInt().coerceAtLeast(1)} canchas de futbol."
    else -> "%.1f veces la altura del Pico de Orizaba.".format(m / 5636)
}
private fun MainActivity.numbers(body: LinearLayout, again: () -> Unit) {
    val k = kit; fun add(v: View, top: Int = 14) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
    fun big(n: String, what: String, sub: String?) = k.padded(k.col(k.text(n, 34, pal.accentText, Fonts.head)).apply { addView(k.text(what, 16, face = Fonts.medium), k.lp(top = 2)); if (sub != null) addView(k.note(sub), k.lp(top = 3)) }, t = 16, b = 16)
    val h = Stats.minutes / 60; add(k.panel(big(walked(Stats.meters), "ha caminado tu cursor", if (Stats.meters < 1) "Muévelo un rato y regresa." else like(Stats.meters)), big(if (h < 1) "${Stats.minutes.roundToInt()} min" else "%.1f h".format(h), "con el control en la mano", null), big("%,d".format(Locale("es", "MX"), Stats.presses), "botones presionados", null)))
    val top = Stats.top(4); if (top.isNotEmpty()) {
        add(k.text("Tus botones favoritos", 17, face = Fonts.bold), 22)
        add(k.panel(*top.map { (n, c) -> val b = Combo.button(n)!!
            k.row(FrameLayout(this).apply { addView(k.glyph(b, 32), FrameLayout.LayoutParams(k.dp(if (b.face) 32 else 52), k.dp(32), Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(k.dp(56), k.dp(34)) },
                FrameLayout(this).apply { layoutParams = LinearLayout.LayoutParams(0, k.dp(12), 1f).apply { leftMargin = k.dp(12); rightMargin = k.dp(12) }; background = k.shape(pal.raised, 6); addView(Bar(this@numbers, pal.accent, c / top[0].second.toFloat()), FrameLayout.LayoutParams(-1, -1)) },
                k.text("%,d".format(Locale("es", "MX"), c), 15.5, face = Fonts.bold)).apply { setPadding(k.dp(14), k.dp(11), k.dp(18), k.dp(11)); contentDescription = "${Pad.kind.name(b)}, $c veces" } }.toTypedArray()), 10)
    }
    add(k.text("Esta semana", 17, face = Fonts.bold), 22); add(k.panel(k.padded(WeekView(this, pal), h = 14, t = 16, b = 12)), 10)
    add(k.panel(k.link("Empezar de cero", if (Stats.since > 0) "Cuenta desde el ${java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG, Locale("es", "MX")).format(java.util.Date(Stats.since))}." else null, R.drawable.ic_undo) { Stats.reset(); again() }), 14)
}
@SuppressLint("ViewConstructor")
private class Bar(ctx: Context, private val color: Int, private val v: Float) : View(ctx) { private val p = Paint(Paint.ANTI_ALIAS_FLAG); override fun onDraw(c: Canvas) { p.color = color; val h = height.toFloat(); c.drawRoundRect(0f, 0f, maxOf(h, width * v), h, h / 2, h / 2, p) } }
/** Minutos de cada uno de los últimos siete días. */
@SuppressLint("ViewConstructor")
private class WeekView(ctx: Context, private val pal: Pal) : View(ctx) {
    private val d = resources.displayMetrics.density; private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }; private val r = RectF(); private val week = Stats.week()
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (138 * d).toInt())
    override fun onDraw(c: Canvas) {
        val top = week.maxOf { it.second }.coerceAtLeast(10f); val y0 = height - 24 * d; val y1 = 20 * d; val cw = width / 7f
        week.forEachIndexed { i, (day, m) ->
            val x = cw * (i + 0.5f); val h = (y0 - y1) * m / top; val w = 13 * d; p.color = pal.raised; r.set(x - w, y1, x + w, y0); c.drawRoundRect(r, 8 * d, 8 * d, p)
            if (m >= 0.5f) { p.color = if (i == 6) pal.accent else mix(pal.raised, pal.accent, 0.62f); r.set(x - w, minOf(y0 - h, y0 - 10 * d), x + w, y0); c.drawRoundRect(r, 8 * d, 8 * d, p); p.typeface = Fonts.bold; p.textSize = 12.5f * d; p.color = pal.ink; c.drawText(if (m < 60) "${m.roundToInt()} min" else "%.1f h".format(m / 60), x, minOf(y0 - h, y0 - 10 * d) - 6 * d, p) }
            p.typeface = Fonts.medium; p.textSize = 13 * d; p.color = if (i == 6) pal.accentText else pal.soft; c.drawText(if (i == 6) "Hoy" else day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale("es", "MX")).trim('.'), x, height - 5 * d, p)
        }
    }
}

// ---------------------------------------------------------------- Control por juego
/** Los dos joysticks, o los gatillos: el aro es donde está tu dedo y el punto lo que recibe el juego. */
@SuppressLint("ViewConstructor")
private class TuneView(ctx: Context, pal: Pal, private val tune: () -> Tune) : PadLive(ctx, pal, 152f) {
    var pull = false
    /** Dos barras: hasta dónde llega el dedo y cuánto recibe el juego. */
    private fun drawPull(c: Canvas, t: Tune) {
        val x0 = 20 * d; val x1 = width - 20 * d; val h = 14 * d; tp.typeface = Fonts.medium; tp.textSize = 13 * d
        for (i in 0..1) {
            val q = if (i == 0) t.lt else t.rt; val v = (if (i == 0) Pad.lt else Pad.rt).coerceIn(0f, 1f); val o = ((v - q.from) / (q.full - q.from).coerceAtLeast(0.02f)).coerceIn(0f, 1f); val y = 44 * d + i * 62 * d; fun px(m: Float) = x0 + (x1 - x0) * m
            tp.color = pal.soft; tp.textAlign = Paint.Align.LEFT; c.drawText(if (i == 0) "Gatillo izquierdo" else "Gatillo derecho", x0, y - 12 * d, tp); tp.textAlign = Paint.Align.RIGHT; c.drawText("${(o * 100).roundToInt()}%", x1, y - 12 * d, tp)
            fill(withAlpha(pal.soft, 0.14f)); c.drawRoundRect(x0, y, x1, y + h, h / 2, h / 2, p); fill(withAlpha(pal.soft, 0.3f)); c.drawRoundRect(px(q.from), y, px(q.full), y + h, h / 2, h / 2, p)
            fill(pal.accent); if (o > 0f) c.drawRoundRect(px(q.from), y, maxOf(px(q.from) + h, px(q.from + (q.full - q.from) * o)), y + h, h / 2, h / 2, p); line(pal.ink, 2f); c.drawCircle(px(v), y + h / 2, 9 * d, p)
        }
    }
    override fun onDraw(c: Canvas) {
        val rad = minOf(width / 4f - 14 * d, 58 * d); val cy = rad + 12 * d; val t = tune()
        if (pull) { drawPull(c, t); return }
        for (i in 0..1) {
            val f = if (i == 0) t.left else t.right; val cx = width * (0.25f + 0.5f * i); val x = if (i == 0) Pad.rawL[0] else Pad.rawR[0]; val y = if (i == 0) Pad.rawL[1] else Pad.rawR[1]; val m = hypot(x, y); val o = f.out(m.coerceAtMost(1f))
            fill(withAlpha(pal.soft, 0.14f)); c.drawCircle(cx, cy, rad, p); if (f.dead > 0f) { fill(withAlpha(pal.soft, 0.3f)); c.drawCircle(cx, cy, rad * f.dead, p) }; if (f.outer < 1f) { line(withAlpha(pal.soft, 0.6f), 1.5f); c.drawCircle(cx, cy, rad * f.outer, p) }
            val ux = if (m > 0f) x / m else 0f; val uy = if (m > 0f) y / m else 0f; line(pal.soft, 2f); c.drawCircle(cx + x * rad, cy + y * rad, 9 * d, p); fill(pal.accent); c.drawCircle(cx + ux * o * rad, cy + uy * o * rad, 7 * d, p)
            tp.typeface = Fonts.medium; tp.textSize = 13 * d; tp.color = pal.soft; tp.textAlign = Paint.Align.CENTER; c.drawText("${if (i == 0) "Izquierdo" else "Derecho"} ${(o * 100).roundToInt()}%", cx, height - 4 * d, tp)
        }
    }
}
fun MainActivity.tuneSheet(pkg: String) {
    val k = kit; var t = Tune.parse(Prefs.tuneLine(pkg)) ?: Tune(Feelings(0.06f), Feelings(0.06f)); val dark = Pal(true, pal.accent, Prefs.backdrop); var part = 0
    val view = TuneView(this, dark) { t }; val art = FrameLayout(this).apply { background = k.shape(pal.deep, 24); setPadding(k.dp(8), k.dp(8), k.dp(8), k.dp(10)); addView(view) }
    fun put(n: Tune) { t = n; Prefs.tunes = true; Prefs.setTuneLine(pkg, t.line); view.invalidate() }
    val box = FrameLayout(this)
    fun stick(right: Boolean): View {
        fun cur() = if (right) t.right else t.left
        fun set(n: Feelings) = put(if (right) t.with(right = n) else t.with(left = n))
        val f = cur()
        return k.col(
            k.slider("Zona muerta", 0f, 0.4f, f.dead, { if (it < 0.01f) "No" else pct(it) }) { set(cur().with(dead = if (it < 0.01f) 0f else it)) }, k.padded(k.note("Lo que se mueve solo dentro de ella no le llega al juego."), t = 0, b = 8),
            k.slider("Respuesta", 0.4f, 3f, f.curve, { when { it < 0.85f -> "Rápida"; it <= 1.15f -> "Normal"; it < 2f -> "Suave"; else -> "Muy precisa" } }) { set(cur().with(curve = if (it in 0.93f..1.07f) 1f else it)) },
            k.slider("Cuenta como a fondo", 0.6f, 1f, f.outer, ::pct) { set(cur().with(outer = it)) },
            k.slider("Con cuánto empieza", 0f, 0.4f, f.start, { if (it < 0.01f) "Desde cero" else pct(it) }) { set(cur().with(start = if (it < 0.01f) 0f else it)) }, k.padded(k.note("Súbelo si el juego ignora los movimientos chiquitos."), t = 0, b = 8),
            k.toggle("Invertir arriba y abajo", null, t.has(if (right) Tune.RIGHT_Y else Tune.LEFT_Y)) { put(t.flip(if (right) Tune.RIGHT_Y else Tune.LEFT_Y, it)) },
            *(if (right) arrayOf(k.toggle("Invertir izquierda y derecha", null, t.has(Tune.RIGHT_X)) { put(t.flip(Tune.RIGHT_X, it)) }) else emptyArray()),
            k.toggle("Intercambiar los dos joysticks", null, t.has(Tune.STICKS)) { put(t.flip(Tune.STICKS, it)) })
    }
    fun triggers(): View {
        val rows = arrayListOf<View>()
        for ((n, right) in listOf("izquierdo" to false, "derecho" to true)) {
            fun cur() = if (right) t.rt else t.lt
            fun set(q: Tune.Pull) = put(if (right) t.with(rt = q) else t.with(lt = q))
            rows.add(k.slider("El $n empieza en", 0f, 0.8f, cur().from, { if (it < 0.01f) "Al tocarlo" else pct(it) }) { val a = if (it < 0.01f) 0f else it; set(Tune.Pull(a, cur().full.coerceAtLeast(a + 0.05f).coerceAtMost(1f))) })
            rows.add(k.slider("El $n va a fondo en", 0.1f, 1f, cur().full, ::pct) { set(Tune.Pull(cur().from.coerceAtMost(it - 0.05f).coerceAtLeast(0f), it)) })
        }
        rows.add(k.padded(k.note("Para disparar más rápido, baja donde va a fondo: con apretar un poco ya cuenta entero."), t = 0, b = 8)); rows.add(k.toggle("Intercambiar los dos gatillos", null, t.has(Tune.TRIGGERS)) { put(t.flip(Tune.TRIGGERS, it)) }); return k.col(*rows.toTypedArray())
    }
    fun shake() = k.col(k.slider("Golpes fuertes", 0f, 2f, t.heavy, { if (it < 0.02f) "Nada" else pct(it) }) { put(t.with(heavy = if (it in 0.97f..1.03f) 1f else it)) }, k.slider("Golpes suaves", 0f, 2f, t.light, { if (it < 0.02f) "Nada" else pct(it) }) { put(t.with(light = if (it in 0.97f..1.03f) 1f else it)) }, k.padded(k.note("Cambia la vibración que manda el juego. En 100% queda como viene."), t = 0, b = 12))
    fun draw() { box.removeAllViews(); box.addView(when (part) { 0 -> stick(false); 1 -> stick(true); 2 -> triggers(); else -> shake() }); view.pull = part == 2; view.invalidate() }
    draw(); put(t)
    val body = k.col(k.note("Mueve el control: el aro es tu dedo y el punto es lo que recibe el juego.")).apply {
        addView(k.panel(k.padded(k.choices(listOf(0, 1, 2, 3), part, { listOf("Izquierdo", "Derecho", "Gatillos", "Vibración")[it] }) { part = it; draw() }, b = 4), box), k.lp(top = 12))
        if (!Motor.ready) addView(k.panel(k.missing("Esto solo funciona con el modo avanzado."), motorRow()), k.lp(top = 12))
        addView(k.panel(k.link("Usar el mismo ajuste en los dos joysticks", null, R.drawable.ic_copy) { val f = if (part == 1) t.right else t.left; put(t.with(left = f, right = f)); draw() }, k.link("Cambiar botones en este juego", null, R.drawable.ic_swap) { tool(Tool.SWAP) }, k.link("Quitar de este juego", null, R.drawable.ic_trash) { closeSheet(); Prefs.setTuneLine(pkg, null); tool(Tool.TUNE) }), k.lp(top = 12)); setPadding(0, 0, 0, k.dp(12))
    }
    openSheet(Apps.name(this, pkg), body, art)
}

// ---------------------------------------------------------------- Avisos
fun MainActivity.alertSheet(pkg: String) {
    val k = kit; var a = AlertStyle.of(pkg) ?: AlertStyle(Knock.TWO, 0); fun put(n: AlertStyle) { a = n; Prefs.setAlertLine(pkg, n.line); PadService.instance?.alerts?.show(n) }
    val on = Prefs.alertLine(pkg) != null; val rows = arrayListOf<View>(k.toggle("Avisar en el control", null, on) { if (it) { Prefs.alerts = true; put(a) } else Prefs.setAlertLine(pkg, null); alertSheet(pkg) })
    if (on) {
        rows.add(k.pick("Cómo vibra", Knock.values().toList(), a.knock, { it.title }) { put(AlertStyle(it, a.color)); alertSheet(pkg) })
        rows.add(k.padded(k.col(k.text("O una de tus vibraciones", 16.5, face = Fonts.medium)).apply { addView(buzzRow(a.buzz, "Ninguna") { put(AlertStyle(a.knock, a.color, it)) }, k.lp(top = 10)) }))
        rows.add(k.padded(k.col(k.text("De qué color destella", 16.5, face = Fonts.medium)).apply { addView(k.note(if (Pad.connected && !Pad.hasLight) "Solo en controles con luz de color, como el de PlayStation 4." else "La luz parpadea un momento y regresa."), k.lp(top = 3)); addView(k.swatches(PadExtras.COLORS, a.color) { put(AlertStyle(a.knock, it, a.buzz)); alertSheet(pkg) }, k.lp(top = 12)); if (a.color != 0) addView(k.button("Que solo vibre", R.drawable.ic_vibrate) { put(AlertStyle(a.knock, 0, a.buzz)); alertSheet(pkg) }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(12) }) }))
        rows.add(k.link("Probar", "Así se va a sentir.", R.drawable.ic_ring) { PadService.instance?.alerts?.show(a) ?: say("Activa PadCursor primero") })
    }
    openSheet(Apps.name(this, pkg), k.col(k.panel(*rows.toTypedArray())).apply { setPadding(0, 0, 0, k.dp(12)) })
}

// ---------------------------------------------------------------- Focos de la luz
/** Prende un LED a la vez y pregunta qué se ve. Con eso se sabe cuáles tiene el control de verdad y se rehacen las mezclas. */
fun MainActivity.ledTest(at: Int = 0, got: List<Seen> = emptyList()) {
    val k = kit; val id = Pad.idOf(Pad.device); val x = PadService.instance?.extras
    if (at < 3) {
        val body = k.col(k.text("¿Qué color ves en la luz del control?", 18, face = Fonts.bold)).apply {
            addView(k.note("Prendí un solo foco. Espera un segundo a que cambie, mira el control de frente y elige lo más parecido."), k.lp(top = 6))
            addView(Grid(this@ledTest, k.dp(130), k.dp(8), 2).apply { Seen.values().forEach { s -> addView(k.row(View(this@ledTest).apply { background = k.shape(s.color, 13, pal.line, 1); layoutParams = LinearLayout.LayoutParams(k.dp(26), k.dp(26)) }, k.text(s.title, 15.5, face = Fonts.medium).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(11) } }).apply { background = k.pressable(k.shape(pal.panel, 18), 18); setPadding(k.dp(14), k.dp(14), k.dp(10), k.dp(14)); isClickable = true; isFocusable = true; setOnClickListener { ledTest(at + 1, got + s) } }) } }, k.lp(top = 16)); setPadding(0, 0, 0, k.dp(12))
        }
        openSheet("Foco ${at + 1} de 3", body); x?.preview = FloatArray(3) { if (it == at) 1f else 0f }; onSheetClosed = { x?.preview = null }; return
    }
    for (l in LedKey.values()) Prefs.setLedMix(id, l, null); Prefs.ledR = 1f; Prefs.ledG = 1f; Prefs.ledB = 1f; Prefs.setLedSeen(id, got.joinToString(",") { it.name })
    val seen = Led.seen(id); val no = LedKey.values().filter { !Led.can(it.color, id) }
    openSheet(if (seen == null) "Tus tres focos están bien" else if (no.isEmpty()) "Listo, ya está corregido" else "Listo, con lo que tu control puede", k.col(k.text(when {
        seen == null -> "El control prende rojo, verde y azul como debe. Si algún tono no te convence, ajústalo a ojo en Igualar colores."
        no.isEmpty() -> "Los focos venían cambiados de lugar. PadCursor ya manda cada color al que le toca."
        else -> "Le falta un foco, así que no puede hacer ${no.joinToString { it.title.lowercase() }}. Eso viene de fábrica y ninguna app lo cambia. Cuando elijas uno de esos, saldrá el color más parecido que sí puede."
    }, 16)).apply {
        addView(k.note("Prueba los colores:"), k.lp(top = 16)); addView(k.swatches(PadExtras.COLORS, 0) { Prefs.lightMode = com.lalocf.padcursor.core.LightMode.FIXED; Prefs.lightColor = it }, k.lp(top = 10))
        addView(Flow(this@ledTest, k.dp(10)).apply { addView(k.button("Terminar", R.drawable.ic_check, Kit.Btn.MAIN) { closeSheet() }); addView(k.button("Repetir", R.drawable.ic_undo) { ledTest() }) }, k.lp(top = 18)); setPadding(0, 0, 0, k.dp(12))
    }); onSheetClosed = { show(Tab.PAD) }
}

// ---------------------------------------------------------------- Mis controles
fun MainActivity.minePads(redo: () -> Unit): View {
    val k = kit; val out = k.col(); val d = Pad.device; val now = d?.let { PerPad.idOf(it) }
    if (d != null && now != null) {
        val i = Firmware.of(now, d.vendorId, d.productId); val fresh = i.state == Firmware.State.FRESH || i.state == Firmware.State.NEVER
        out.addView(k.panel(k.row(FrameLayout(this).apply { background = k.shape(withAlpha(if (i.state == Firmware.State.OLD) pal.warn else pal.accent, 0.2f), 16); addView(k.icon(if (fresh) R.drawable.ic_check else R.drawable.ic_update, if (i.state == Firmware.State.OLD) pal.warn else pal.accentText, 25), FrameLayout.LayoutParams(k.dp(25), k.dp(25), Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(k.dp(48), k.dp(48)) },
            k.col(k.text(i.title, 17.5, face = Fonts.head)).apply { addView(k.note((i.version?.let { "Versión $it. " } ?: "") + i.note), k.lp(top = 4)); layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(14) } }).apply { setPadding(k.dp(16), k.dp(16), k.dp(18), k.dp(16)) },
            *listOfNotNull(if (i.how != null) k.link("Cómo actualizarlo", i.how, R.drawable.ic_help) { if (i.link != null) go(Intent(Intent.ACTION_VIEW, Uri.parse(i.link))) } else null,
                if (i.state == Firmware.State.UNKNOWN && d.vendorId == 0x045e && !BluetoothBattery.allowed(this)) k.link("Dar permiso para leer la versión", "Android lo llama dispositivos cercanos. También sirve para la batería.", R.drawable.ic_bluetooth) { requestPermissions(arrayOf(android.Manifest.permission.BLUETOOTH_CONNECT), 5) } else null).toTypedArray()), k.lp())
    } else out.addView(k.panel(k.missing("Conecta un control para ver su versión y sus ajustes.")), k.lp())
    out.addView(k.section("Conectar"), k.lp(top = 24)); out.addView(bondPanel(), k.lp(top = 12)); out.addView(k.section("Ajustes de cada uno"), k.lp(top = 24))
    out.addView(k.panel(k.toggle("Cada control con sus ajustes", "Botones, atajos, sensibilidad, vibración y luz van aparte, y entran solos al usar cada uno.", Prefs.perPad) { Prefs.perPad = it }), k.lp(top = 12))
    val all = PerPad.all; if (all.isNotEmpty()) {
        out.addView(k.section("Los que has usado"), k.lp(top = 24))
        out.addView(k.panel(*all.sortedByDescending { it.id == now }.map { p -> val live = Pad.all.firstOrNull { PerPad.idOf(it) == p.id }
            k.link(p.name, if (p.id == now && d != null) "En uso. Lo que cambies se guarda en este." else if (live != null) "Conectado. Tócalo, o presiona uno de sus botones, para usarlo." else if (PerPad.saved(p.id)) "Con sus ajustes guardados" else "Sin ajustes propios todavía", R.drawable.ic_gamepad) { padMenu(p, live, now, redo) } }.toTypedArray()), k.lp(top = 12))
    }
    return out
}
private fun MainActivity.padMenu(p: PerPad.Known, live: android.view.InputDevice?, now: String?, redo: () -> Unit) {
    val k = kit; val rows = arrayListOf<View>(field("Nombre", p.name) { PerPad.rename(p.id, it) })
    if (live != null && p.id != now) rows.add(k.link("Usar este", null, R.drawable.ic_check) { closeSheet(); Pad.use(live); PadService.instance?.resync(); redo() })
    if (p.id != now && now != null && PerPad.saved(p.id)) rows.add(k.link("Copiar sus ajustes al que tengo", "Reemplaza los del control en uso.", R.drawable.ic_copy) { closeSheet(); PerPad.copyFrom(p.id); redo() })
    if (p.id != now) rows.add(k.link("Olvidar este control", "Borra sus ajustes guardados.", R.drawable.ic_trash) { closeSheet(); PerPad.forget(p.id); redo() })
    openSheet(p.name, k.col(k.panel(*rows.toTypedArray())).apply { setPadding(0, 0, 0, k.dp(12)) }); onSheetClosed = { redo() }
}
