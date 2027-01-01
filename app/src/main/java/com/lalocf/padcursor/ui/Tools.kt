package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Apps
import com.lalocf.padcursor.core.Bind
import com.lalocf.padcursor.core.Clips
import com.lalocf.padcursor.core.DpadMode
import com.lalocf.padcursor.core.Layouts
import com.lalocf.padcursor.core.Macro
import com.lalocf.padcursor.core.Macros
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadAction
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.PadSkin
import com.lalocf.padcursor.core.PadViewPlace
import com.lalocf.padcursor.core.PadViewStyle
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Stroke
import com.lalocf.padcursor.core.Strokes
import com.lalocf.padcursor.core.TouchMaps
import com.lalocf.padcursor.motor.Motor
import com.lalocf.padcursor.service.PadService
import kotlin.math.abs

enum class ToolGroup(val title: String) { DAILY("Para el día a día"), GAMES("Para jugar"), WINDOWS("Para DeX y videos") }
/** Herramientas que se abren desde Inicio, cada una en su hoja. */
enum class Tool(val title: String, val icon: Int, val group: ToolGroup, val state: () -> String) {
    TOUCH("Botones sobre juegos", R.drawable.ic_touch, ToolGroup.GAMES, { if (!Prefs.touchMap) "Apagado" else Prefs.touchApps().size.let { if (it == 0) "Encendido" else if (it == 1) "En 1 juego" else "En $it juegos" } }),
    MACROS("Macros", R.drawable.ic_macro, ToolGroup.GAMES, { if (!Prefs.macros) "Apagado" else Macros.all.size.let { if (it == 0) "Encendido" else if (it == 1) "1 grabada" else "$it grabadas" } }),
    WINDOW("Mover ventanas", R.drawable.ic_window, ToolGroup.WINDOWS, { "Para DeX" }),
    LENS("Lupa", R.drawable.ic_lens, ToolGroup.DAILY, { if (Prefs.lens) "Encendida" else "Apagada" }),
    FOCUS("Salto de consola", R.drawable.ic_focus, ToolGroup.DAILY, { if (Prefs.dpad != DpadMode.JUMP) "Cruceta en otro modo" else if (Prefs.focusFrame) "Encendido" else "Apagado" }),
    CLIPS("Historial de copiado", R.drawable.ic_clips, ToolGroup.DAILY, { if (!Prefs.clipsOn) "Apagado" else Clips.all.size.let { if (it == 1) "1 guardado" else "$it guardados" } }),
    GESTURES("Gestos dibujados", R.drawable.ic_draw, ToolGroup.DAILY, { "${Strokes.all.size} formas" }),
    PAD_VIEW("Control en pantalla", R.drawable.ic_pad_view, ToolGroup.WINDOWS, { if (Prefs.padView) "Encendido" else "Apagado" }),
    APP_KEYS("Botones por app", R.drawable.ic_app_keys, ToolGroup.DAILY, { Prefs.keyApps().size.let { if (it == 0) "Iguales en todas" else if (it == 1) "En 1 app" else "En $it apps" } }),
    TAGS("Etiquetas", R.drawable.ic_tag, ToolGroup.DAILY, { "Entra directo" }),
    PLACES("Lugares guardados", R.drawable.ic_place, ToolGroup.DAILY, { Prefs.placeApps().size.let { if (it == 0) "Ninguno todavía" else if (it == 1) "En 1 app" else "En $it apps" } }),
    LAYOUTS("Acomodos de ventanas", R.drawable.ic_layouts, ToolGroup.WINDOWS, { Layouts.all.size.let { if (it == 0) "Para DeX" else if (it == 1) "1 guardado" else "$it guardados" } }),
    SWAP("Cambiar botones", R.drawable.ic_swap, ToolGroup.GAMES, { if (!Prefs.swaps) "Apagado" else Prefs.swapApps().size.let { if (it == 0) "Encendido" else if (it == 1) "En 1 juego" else "En $it juegos" } }),
    RHYTHM("Entrenar ritmo", R.drawable.ic_rhythm, ToolGroup.GAMES, { Pace.values().filter { it != Pace.FREE }.maxOf { Prefs.best(it.name) }.let { if (it > 0f) "Mejor: ${Math.round(it * 100)}%" else "Mide tu puntería" } }),
    TUNE("Control por juego", R.drawable.ic_tuned, ToolGroup.GAMES, { if (!Prefs.tunes) "Apagado" else Prefs.tuneApps().size.let { if (it == 0) "Encendido" else if (it == 1) "En 1 juego" else "En $it juegos" } }),
    PANEL("Panel de juego", R.drawable.ic_gauge, ToolGroup.GAMES, { if (Prefs.gamePanel) "Encendido" else "Apagado" }),
    FILM("Modo película", R.drawable.ic_film, ToolGroup.WINDOWS, { if (Prefs.film) "Automático" else "Apagado" }),
    AUTO("Al conectar monitor", R.drawable.ic_auto, ToolGroup.WINDOWS, { if (Prefs.autoOn) "Encendido" else "Apagado" }),
    ALERTS("Avisos en el control", R.drawable.ic_ring, ToolGroup.DAILY, { if (!Prefs.alerts) "Apagado" else Prefs.alertApps().size.let { if (it == 0) "Elige tus apps" else if (it == 1) "1 app" else "$it apps" } }),
    FIND("Encontrar mi control", R.drawable.ic_find, ToolGroup.DAILY, { if (PadService.instance?.alerts?.finding == true) "Buscando" else "Vibra y brilla" }),
    NUMBERS("Tus números", R.drawable.ic_chart, ToolGroup.DAILY, { com.lalocf.padcursor.core.Stats.meters.let { if (it < 1) "Empieza a mover" else walked(it) + " de cursor" } }),
    AIM("Entrenar puntería", R.drawable.ic_target, ToolGroup.GAMES, { "Disparos, 5 pruebas" }),
    GLOW("Luz viva", R.drawable.ic_glow, ToolGroup.GAMES, { if (Prefs.show.idle && Prefs.glowApps().isEmpty()) "Apagada" else com.lalocf.padcursor.core.Show.ready.firstOrNull { it.third == Prefs.show }?.first ?: if (Prefs.show.idle) "Solo en algunas apps" else "A tu manera" }),
    NIGHT("Modo noche", R.drawable.ic_night, ToolGroup.DAILY, { if (!Prefs.night) "Apagado" else if (com.lalocf.padcursor.core.Night.now) "Activo ahora" else "Desde las " + com.lalocf.padcursor.core.Night.text(Prefs.nightFrom) }),
    COPY("Copiar cualquier texto", R.drawable.ic_copy_any, ToolGroup.DAILY, { "Señala y copia" }),
    PROGRESS("Tu progreso", R.drawable.ic_trophy, ToolGroup.GAMES, { com.lalocf.padcursor.core.Daily.state() }),
    SONGS("Tus canciones de FNF", R.drawable.ic_music, ToolGroup.GAMES, { com.lalocf.padcursor.core.Songs.all.size.let { if (it == 0) "Agrega la primera" else if (it == 1) "1 canción" else "$it canciones" } }),
    DUEL("Reto de dos", R.drawable.ic_versus, ToolGroup.GAMES, { "Con dos controles" }),
    THRILL("Sentir el juego", R.drawable.ic_vibrate, ToolGroup.GAMES, { Prefs.punchList().size.let { n -> if (Prefs.punchGames) "En todos los juegos" else if (n == 0) "Apagado" else if (n == 1) "En 1 juego" else "En $n juegos" } }),
    STUDIO("Tu control en 3D", R.drawable.ic_cube, ToolGroup.DAILY, { (PadSkin.ready + PadSkin.mine).firstOrNull { it.second.same(PadSkin.now) }?.first ?: "Con tus colores" }),
    BUZZ("Tus vibraciones", R.drawable.ic_curve, ToolGroup.GAMES, { Prefs.buzzes.size.let { if (it == 0) "Dibuja la primera" else if (it == 1) "1 tuya" else "$it tuyas" } }),
    TEACH("Enseñarle sonidos", R.drawable.ic_ear, ToolGroup.GAMES, { com.lalocf.padcursor.core.Sounds.all.size.let { if (it == 0) "Que vibre al oírlos" else if (it == 1) "1 sonido" else "$it sonidos" } }),
    CONSOLE("Modo consola", R.drawable.ic_console, ToolGroup.GAMES, { if (Prefs.consoleAuto) "Se abre con tu control" else "Tus juegos en grande" }),
    FAR("Manejar otro equipo", R.drawable.ic_remote, ToolGroup.WINDOWS, { "iPhone, tablet o tele" }),
    SIGHT("Sentir lo que se ve", R.drawable.ic_eye, ToolGroup.GAMES, { Prefs.sightList().size.let { if (it == 0) "Tu vida, en las manos" else if (it == 1) "En 1 juego" else "En $it juegos" } }),
    BOOST("Optimizador", R.drawable.ic_rocket, ToolGroup.GAMES, { Prefs.boostList().size.let { if (it == 0) "Juegos más rápidos" else if (it == 1) "1 juego listo" else "$it juegos listos" } }),
    WALL("Fondo de pantalla vivo", R.drawable.ic_wall, ToolGroup.DAILY, { if (com.lalocf.padcursor.wall.PadWallpaper.on) "Puesto" else "Tu control en 3D, de fondo" }),
}

fun MainActivity.toolTiles(): View {
    val k = kit; val out = k.col()
    fun tile(t: Tool) = k.row(FrameLayout(this).apply { background = k.shape(withAlpha(pal.accent, if (pal.dark) 0.2f else 0.16f), 15); addView(k.icon(t.icon, pal.accentText, 23), FrameLayout.LayoutParams(k.dp(23), k.dp(23), Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(k.dp(44), k.dp(44)) },
        k.col(k.ellipsized(k.text(t.title, 15.5, face = Fonts.bold), 2)).apply { addView(k.ellipsized(k.text(t.state(), 13.5, pal.soft)), k.lp(top = 2)); layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(11) } }).apply {
        background = k.pressable(k.shape(pal.panel, 22), 22); setPadding(k.dp(12), k.dp(12), k.dp(10), k.dp(12)); minimumHeight = k.dp(74); isClickable = true; isFocusable = true; setOnClickListener { used(t); tool(t) }
    }
    // Lo que más se abre va arriba, sin que haya que acomodarlo.
    val most = toolUse().entries.filter { it.value >= 2 }.sortedByDescending { it.value }.mapNotNull { e -> Tool.values().firstOrNull { it.name == e.key } }.take(4)
    if (most.size >= 2) { out.addView(k.text("Las que más usas", 15.5, pal.soft, Fonts.bold), k.lp()); out.addView(Grid(this, k.dp(152), k.dp(10), 4).apply { most.forEach { addView(tile(it)) } }, k.lp(top = 10)) }
    ToolGroup.values().forEachIndexed { i, g ->
        out.addView(k.text(g.title, 15.5, pal.soft, Fonts.bold), k.lp(top = if (i == 0 && most.size < 2) 0 else 18))
        out.addView(Grid(this, k.dp(152), k.dp(10), 4).apply { Tool.values().filter { it.group == g }.forEach { addView(tile(it)) } }, k.lp(top = 10))
    }
    return out
}
private fun toolUse(): Map<String, Int> = Prefs.words("usos").split(',').mapNotNull { val p = it.split('='); p.getOrNull(1)?.toIntOrNull()?.let { n -> p[0] to n } }.toMap()
/** Cuenta cuántas veces se abre cada una. Lo viejo va pesando menos. */
private fun used(t: Tool) { val m = toolUse().toMutableMap(); m[t.name] = (m[t.name] ?: 0) + 1; if (m.values.sum() > 60) for (k in m.keys.toList()) m[k] = m[k]!! * 2 / 3; Prefs.setWords("usos", m.filter { it.value > 0 }.entries.joinToString(",") { "${it.key}=${it.value}" }) }
private fun MainActivity.say(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

fun MainActivity.tool(t: Tool) {
    if (t == Tool.STUDIO) { studio(); return }; if (t == Tool.FAR) { startActivity(android.content.Intent(this, FarPad::class.java)); return }
    val k = kit; val body = k.col().apply { setPadding(0, 0, 0, k.dp(12)) }
    fun add(v: View, top: Int = 14) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
    fun head(s: String) = add(k.text(s, 17, face = Fonts.bold), 22)
    val again = { tool(t) }; var pin: View? = null
    when (t) {
        Tool.TOUCH -> {
            add(k.note("Para juegos que solo se tocan. Pones un círculo encima de cada botón del juego y lo manejas con tu control, varios a la vez."))
            add(k.panel(k.toggle("Usar los botones que puse", "Al abrir el juego se activan solos.", Prefs.touchMap) { Prefs.touchMap = it }))
            add(k.button("Elegir un juego", R.drawable.ic_add, Kit.Btn.MAIN) { pickApp("¿En qué juego?") { editTouch(it) } }.let { FrameLayout(this).apply { addView(it, FrameLayout.LayoutParams(-2, -2)) } })
            val l = Prefs.touchApps(); if (l.isNotEmpty()) { head("Juegos listos"); add(k.panel(*l.map { p -> k.link(Apps.name(this, p), "Cambiar o quitar", R.drawable.ic_touch) { touchApp(p) } }.toTypedArray()), 10) }
            head("Dos controles")
            val pads = arrayListOf(k.toggle("Jugar de a dos en la misma pantalla", "Cada control toca sus propios botones.", Prefs.twoPads) { Prefs.twoPads = it; again() }); if (Prefs.twoPads) { pads.add(k.padded(k.note(if (Pad.all.size < 2) "Ahora hay ${Pad.all.size}. Conecta los dos y el primero será el control 1." else "Los dos están conectados. Al acomodar, presiona un botón en cada control y sale con su número."))); pads.add(k.toggle("Cambiar quién es el 1 y el 2", null, Prefs.twoFlip) { Prefs.twoFlip = it }) }
            add(k.panel(*pads.toTypedArray()), 10)
            head("Mientras juegas")
            val rows = arrayListOf(k.slider("Marcas de los botones", 0f, 1f, Prefs.touchShow, { if (it < 0.03f) "Escondidas" else pct(it) }) { Prefs.touchShow = it }, k.slider("Velocidad de la cámara", 0.2f, 3f, Prefs.touchLook, ::pct) { Prefs.touchLook = it })
            PadService.instance?.touchLag?.takeIf { it >= 0 }?.let { rows.add(k.padded(k.row(k.text("Retraso al pasar el botón", 16.5, face = Fonts.medium).apply { layoutParams = k.lp(0, -2, weight = 1f) }, k.text("${Math.round(it)} ms", 16, pal.accentText, Fonts.bold)))) }
            add(k.panel(*rows.toTypedArray()), 10)
            add(if (Motor.ready) k.note("Con el modo avanzado cada toque sale en el momento.") else k.panel(k.missing("Sin el modo avanzado, un toque puede tardar un poco más y en Android 14 y 15 mover un joystick corta los demás. Para juegos de ritmo, úsalo."), motorRow()), 12)
            add(k.note("En un juego en línea con sistema contra trampas, esto podría contar como ayuda externa. Revisa sus reglas."), 12)
            add(shortcut(PadAction.TOUCH_EDIT, "Acomodarlos sin salir del juego", again))
        }
        Tool.MACROS -> {
            add(k.note("Graba lo que haces con el control, también por dónde pasa el cursor, y lo repite igual."))
            add(k.panel(k.toggle("Usar macros", null, Prefs.macros) { Prefs.macros = it; again() }))
            add(shortcut(PadAction.MACRO_REC, "Empezar y terminar de grabar", again))
            val l = Macros.all; if (l.isNotEmpty()) { head("Grabadas"); add(k.panel(*l.map { m -> k.link(m.name, "${secs(m.length)}, ${if (m.times == Macros.FOREVER) "sin parar" else if (m.times == 1) "una vez" else "${m.times} veces"}", R.drawable.ic_macro) { macroSheet(m) } }.toTypedArray()), 10) }
            add(k.note("Cualquier botón detiene una macro. En un juego que acepta mando, repetirla necesita el modo avanzado. En juegos en línea revisa sus reglas."), 12)
        }
        Tool.WINDOW -> {
            add(k.note("En DeX o en el escritorio de Android: pon el cursor sobre una ventana, mantén el atajo y muévela."))
            add(shortcut(PadAction.WINDOW, "Mantenlo mientras la mueves", again))
            fun way(keys: List<String>, s: String) = k.row(KeysView(this, pal, keys), k.text(s, 15.5).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(14) } }).apply { setPadding(k.dp(18), k.dp(11), k.dp(18), k.dp(11)) }
            head("Mientras lo mantienes")
            add(k.panel(way(listOf(if (Prefs.swapSticks) "L3" else "R3"), "Moverla"), way(listOf(if (Prefs.swapSticks) "R3" else "L3"), "Cambiar su tamaño"), way(listOf("LEFT"), "Mitad izquierda. Otra vez: un tercio, y luego dos tercios"), way(listOf("RIGHT"), "Lo mismo a la derecha"), way(listOf("UP"), "En un lado, la esquina de arriba. Si no, toda la pantalla"), way(listOf("DOWN"), "En un lado, la esquina de abajo. Si no, como estaba"), k.padded(k.note("Para el tercio de en medio: ponla en un tercio de la orilla y presiona hacia el centro."))), 10)
            if (!Motor.ready) add(k.panel(k.missing("Sin el modo avanzado solo se puede arrastrar desde la barra de arriba de la ventana."), motorRow()), 12)
        }
        Tool.LENS -> {
            add(k.note("Un círculo que sigue al cursor y agranda lo que está debajo. Útil para leer de lejos en la TV."))
            add(k.panel(k.toggle("Lupa", null, Prefs.lens) { Prefs.lens = it }, k.slider("Aumento", 1.3f, 4f, Prefs.lensScale, { "%.1f veces".format(it) }) { Prefs.lensScale = it }, k.slider("Tamaño del círculo", 0.6f, 1.8f, Prefs.lensSize, ::pct) { Prefs.lensSize = it }))
            add(shortcut(PadAction.LENS, "Encenderla y apagarla", again))
            add(k.note("La imagen se renueva unas tres veces por segundo, lo más que permite Android: es para leer, no para ver video. Las apps protegidas, como las de bancos, no se pueden agrandar."), 12)
        }
        Tool.FOCUS -> {
            add(k.note("Con la cruceta, un marco salta de botón en botón como en la pantalla de una consola. ${Pad.kind.name(PadButton.A)} entra."))
            val rows = arrayListOf<View>()
            if (Prefs.dpad != DpadMode.JUMP) rows.add(k.link("La cruceta está en “${Prefs.dpad.title}”", "Toca para ponerla en saltar entre botones.", R.drawable.ic_dpad) { Prefs.dpad = DpadMode.JUMP; again() })
            rows.add(k.toggle("Marco alrededor del botón", "Apagado, solo brinca el cursor.", Prefs.focusFrame) { Prefs.focusFrame = it }); rows.add(k.toggle("Bajar la lista al llegar al final", "Con el marco encendido.", Prefs.focusScroll) { Prefs.focusScroll = it })
            add(k.panel(*rows.toTypedArray())); add(k.note("Al mover el joystick, el marco se quita y regresa el cursor."), 12)
        }
        Tool.CLIPS -> {
            add(k.note("Lo que copias o cortas con PadCursor se queda en una lista para pegarlo después. Android no deja ver lo que copias de otras formas."))
            add(k.panel(k.toggle("Guardar lo que copio", "Solo en este equipo. Nunca contraseñas.", Prefs.clipsOn) { Prefs.clipsOn = it }))
            add(shortcut(PadAction.CLIPS, "Abrir la lista encima de cualquier app", again))
            val l = Clips.all
            if (l.isNotEmpty()) {
                head("Guardado")
                add(k.panel(*l.mapIndexed { i, c -> k.row(k.ellipsized(k.text(c.text.trim(), 15.5), 2).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }, small(if (c.pinned) R.drawable.ic_pin else R.drawable.ic_pin, "Fijar", if (c.pinned) pal.accentText else pal.soft) { Clips.pin(i); again() }, small(R.drawable.ic_trash, "Borrar", pal.soft) { Clips.remove(i); again() }).apply {
                    setPadding(k.dp(18), k.dp(8), k.dp(6), k.dp(8)); minimumHeight = k.dp(56); background = k.pressable(null, 14); isClickable = true; isFocusable = true; setOnClickListener { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("PadCursor", c.text)); say("Copiado") } } }.toTypedArray()), 10)
                add(FrameLayout(this).apply { addView(k.button("Borrar todo menos lo fijado", R.drawable.ic_trash) { Clips.clear(); again() }, FrameLayout.LayoutParams(-2, -2)) }, 12)
            }
        }
        Tool.GESTURES -> {
            add(k.note("Mantén el atajo, dibuja la forma con el joystick del cursor y suelta."))
            add(shortcut(PadAction.GESTURE, "Mantenlo mientras dibujas", again))
            add(Grid(this, k.dp(140), k.dp(8), 4).apply { Strokes.all.forEach { s -> addView(card(s) { strokeSheet(s) }) } }, 16)
            add(FrameLayout(this).apply { addView(k.button("Crear una forma", R.drawable.ic_add, Kit.Btn.MAIN) { newStroke() }, FrameLayout.LayoutParams(-2, -2)) }, 16)
        }
        Tool.PAD_VIEW -> {
            val art = FrameLayout(this).apply { background = k.shape(pal.deep, 24); setPadding(k.dp(20), k.dp(16), k.dp(20), k.dp(16)) }
            fun draw() { art.removeAllViews(); art.addView(PadPicture(this, Pal(true, Prefs.color, Prefs.backdrop), Prefs.padViewStyle).apply { alpha = Prefs.padViewAlpha }, FrameLayout.LayoutParams(k.dp(230), k.dp(157), Gravity.CENTER)) }; draw()
            pin = art; add(k.note("Enseña en una esquina lo que presionas. Sale en las grabaciones de pantalla."))
            add(k.panel(k.toggle("Mostrarlo", null, Prefs.padView) { Prefs.padView = it }, k.pick("Estilo", PadViewStyle.values().toList(), Prefs.padViewStyle, { it.title }) { Prefs.padViewStyle = it; draw() }, k.pick("Dónde", PadViewPlace.values().toList(), Prefs.padViewPlace, { it.title }) { Prefs.padViewPlace = it },
                k.slider("Tamaño", 0.2f, 0.8f, Prefs.padViewSize, ::pct) { Prefs.padViewSize = it }, k.pick("Ondas al presionar", com.lalocf.padcursor.core.Waves.values().toList(), Prefs.waves, { it.title }, "También en el teclado.") { Prefs.waves = it; draw() }, k.slider("Opacidad", 0.3f, 1f, Prefs.padViewAlpha, ::pct) { Prefs.padViewAlpha = it; draw() }))
            add(shortcut(PadAction.PAD_VIEW, "Mostrarlo y esconderlo", again))
            if (!Motor.ready) add(k.panel(k.missing("Dentro de un juego que usa el mando, sin el modo avanzado solo se ven los botones: los joysticks y los gatillos no."), motorRow()), 12)
        }
        Tool.TUNE, Tool.PANEL, Tool.FILM, Tool.AUTO, Tool.ALERTS, Tool.FIND, Tool.NUMBERS, Tool.GLOW, Tool.NIGHT, Tool.COPY, Tool.PROGRESS, Tool.SONGS, Tool.THRILL, Tool.STUDIO, Tool.BUZZ, Tool.TEACH, Tool.CONSOLE, Tool.FAR, Tool.SIGHT, Tool.BOOST, Tool.WALL -> pin = newTool(t, body, again)
        else -> { moreTool(t, body, again); if (t == Tool.RHYTHM || t == Tool.AIM || t == Tool.DUEL) return }
    }
    openSheet(t.title, body, pin)
}
private fun secs(ms: Int) = if (ms < 60_000) "%.1f s".format(ms / 1000f) else "${ms / 60_000} min ${ms / 1000 % 60} s"
private fun MainActivity.small(icon: Int, what: String, color: Int, f: () -> Unit): View = FrameLayout(this).apply { addView(kit.icon(icon, color, 22), FrameLayout.LayoutParams(kit.dp(22), kit.dp(22), Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(kit.dp(44), kit.dp(44)); background = kit.pressable(null, 22); isClickable = true; isFocusable = true; contentDescription = what; setOnClickListener { f() } }

/** Fila con la combinación que hace esa acción, para cambiarla o ponerle una. */
fun MainActivity.shortcut(a: PadAction, sub: String, redo: () -> Unit): View = shortcut(Bind.of(a), sub, redo)
fun MainActivity.shortcut(b: Bind, sub: String, redo: () -> Unit): View {
    val k = kit; val c = Prefs.combos.firstOrNull { it.bind == b }; val solo = PadButton.values().firstOrNull { Pad.kind.has(it) && Prefs.action(it) == b }; val f = { newCombo(b, redo) }
    if (c == null && solo == null) return k.panel(k.link("Ponerle un atajo", sub, R.drawable.ic_combo) { f() })
    return k.panel(k.col(k.row(KeysView(this, pal, c?.keys ?: listOf(solo!!.name), 17f), k.text(c?.timeText.orEmpty(), 15, pal.accentText, Fonts.bold).apply { setPadding(k.dp(8), 0, 0, 0) }, View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }, k.text("Cambiar", 15, pal.accentText, Fonts.bold)), k.note(sub)).apply { setPadding(k.dp(18), k.dp(11), k.dp(18), k.dp(14)); background = k.pressable(null, 14); isClickable = true; isFocusable = true; setOnClickListener { f() } })
}

// ---------------------------------------------------------------- Botones sobre juegos
fun MainActivity.editTouch(pkg: String) {
    val s = PadService.instance
    if (s == null) { say("Activa PadCursor primero"); return }; if (!Pad.connected) { say("Conecta tu control primero"); return }
    Prefs.touchMap = true; closeSheet(false); s.editTouch(pkg)
}
fun MainActivity.touchApp(pkg: String) {
    val k = kit
    openSheet(Apps.name(this, pkg), k.col(k.panel(
        k.link("Acomodar los botones", "Se abre el juego y encima la pantalla para moverlos.", R.drawable.ic_touch) { editTouch(pkg) },
        k.link("Quitar los botones de este juego", null, R.drawable.ic_trash) { TouchMaps.clear(pkg); tool(Tool.TOUCH) },
    )).apply { setPadding(0, 0, 0, k.dp(12)) })
}

// ---------------------------------------------------------------- Macros
private fun MainActivity.macroSheet(m0: Macro) {
    var m = m0; val k = kit; fun keep(n: Macro) { m = n; Macros.save(n) }
    openSheet(m.name, k.col(k.panel(
        field("Nombre", m.name) { if (it.isNotBlank()) keep(m.with(name = it)) },
        k.pick("Cuántas veces", (listOf(1, 2, 3, 5, 10, 25, Macros.FOREVER) + m.times).distinct(), m.times, { if (it == Macros.FOREVER) "Hasta detenerla" else "$it" }) { keep(m.with(times = it)) },
        k.slider("Velocidad", 0.5f, 3f, m.speed, ::pct) { keep(m.with(speed = it)) },
        k.slider("Espera entre vueltas", 0f, 5000f, m.gap.toFloat(), { "%.1f s".format(it / 1000f) }) { keep(m.with(gap = it.toInt())) },
    )).apply {
        addView(shortcut(Bind.macro(m.id), "Repetirla con unos botones") { macroSheet(Macros.get(m0.id) ?: m0) }, k.lp(top = 14))
        addView(k.panel(k.link("Borrar", null, R.drawable.ic_trash) { Macros.delete(m.id); Prefs.combos = Prefs.combos.filter { it.bind != Bind.macro(m.id) }; tool(Tool.MACROS) }), k.lp(top = 14)); setPadding(0, 0, 0, k.dp(12))
    })
}
/** Lista para asignar una macro a un botón. */
fun MainActivity.pickMacro(title: String, onPick: (Bind) -> Unit) {
    val k = kit; val l = Macros.all
    openSheet(title, k.col(k.panel(*(if (l.isEmpty()) listOf(k.missing("Todavía no grabas ninguna. Empieza en Inicio, Macros.")) else l.map { m -> k.link(m.name, secs(m.length), R.drawable.ic_macro) { closeSheet(); onPick(Bind.macro(m.id)) } }).toTypedArray())).apply { setPadding(0, 0, 0, k.dp(12)) })
}

// ---------------------------------------------------------------- Gestos
/** La forma con un punto donde empieza y una flecha donde termina. */
@SuppressLint("ViewConstructor")
class StrokeArt(ctx: Context, private val pal: Pal, private val s: Stroke) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val path = Path(); private val d = resources.displayMetrics.density
    override fun onDraw(c: Canvas) {
        val k = minOf(width, height) / 2f - 9 * d; val cx = width / 2f; val cy = height / 2f
        fun x(i: Int) = cx + s.shape[i][0] * k
        fun y(i: Int) = cy + s.shape[i][1] * k
        path.rewind(); path.moveTo(x(0), y(0)); val n = s.shape.size - 1; for (i in 1..n) path.lineTo(x(i), y(i))
        p.style = Paint.Style.STROKE; p.strokeWidth = 4.5f * d; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND; p.color = pal.accent; c.drawPath(path, p)
        val a = kotlin.math.atan2(y(n) - y(n - 3), x(n) - x(n - 3)); for (t in floatArrayOf(2.5f, -2.5f)) c.drawLine(x(n), y(n), x(n) + 9 * d * kotlin.math.cos(a + t), y(n) + 9 * d * kotlin.math.sin(a + t), p)
        p.style = Paint.Style.FILL; p.color = pal.ink; c.drawCircle(x(0), y(0), 4.5f * d, p)
    }
}
private fun MainActivity.card(s: Stroke, f: () -> Unit) = kit.col().apply {
    val k = kit; background = k.pressable(k.shape(pal.panel, 22), 22); setPadding(k.dp(12), k.dp(12), k.dp(12), k.dp(12)); isClickable = true; isFocusable = true; contentDescription = s.title; setOnClickListener { f() }
    addView(StrokeArt(this@card, pal, s), k.lp(h = k.dp(62))); addView(k.ellipsized(k.text(Strokes.bind(s.id).short(this@card), 14.5, face = Fonts.medium), 2).apply { gravity = Gravity.CENTER }, k.lp(top = 9))
}
private fun MainActivity.strokeSheet(s: Stroke) {
    val k = kit; val b = Strokes.bind(s.id); val rows = arrayListOf<View>(k.link(b.title(this), "Cambiar lo que hace", b.action.icon) { pickBind("Al dibujar: ${s.title.lowercase()}", b) { Prefs.setStrokeBind(s.id, it); tool(Tool.GESTURES) } })
    if (s.own) rows.add(k.link("Borrar esta forma", null, R.drawable.ic_trash) { Strokes.delete(s.id); tool(Tool.GESTURES) })
    openSheet(s.title, k.col().apply { addView(StrokeArt(this@strokeSheet, pal, s), k.lp(h = k.dp(130))); addView(k.panel(*rows.toTypedArray()), k.lp(top = 16)); setPadding(0, 0, 0, k.dp(12)) })
}
@SuppressLint("ViewConstructor")
private class DrawPad(ctx: Context, private val pal: Pal, private val onDone: (List<FloatArray>) -> Unit) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val path = Path(); private val pts = ArrayList<FloatArray>(); private val d = resources.displayMetrics.density
    override fun onDraw(c: Canvas) {
        p.style = Paint.Style.FILL; p.color = pal.panel; c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 24 * d, 24 * d, p)
        if (pts.isEmpty()) { p.typeface = Fonts.medium; p.textSize = 16 * d; p.textAlign = Paint.Align.CENTER; p.color = pal.soft; c.drawText("Dibuja aquí de un solo trazo", width / 2f, height / 2f, p) }
        p.style = Paint.Style.STROKE; p.strokeWidth = 7 * d; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND; p.color = pal.accent; c.drawPath(path, p)
    }
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { parent.requestDisallowInterceptTouchEvent(true); pts.clear(); path.rewind(); path.moveTo(e.x, e.y); pts.add(floatArrayOf(e.x, e.y)) }
            MotionEvent.ACTION_MOVE -> { for (i in 0 until e.historySize) at(e.getHistoricalX(i), e.getHistoricalY(i)); at(e.x, e.y) }
            MotionEvent.ACTION_UP -> if (pts.size > 6 && maxOf(pts.maxOf { it[0] } - pts.minOf { it[0] }, pts.maxOf { it[1] } - pts.minOf { it[1] }) > 50 * d) onDone(pts.toList()) else { pts.clear(); path.rewind() }
        }
        invalidate(); return true
    }
    private fun at(x: Float, y: Float) { val l = pts.last(); if (abs(x - l[0]) + abs(y - l[1]) > 3) { path.lineTo(x, y); pts.add(floatArrayOf(x, y)) } }
}
private fun MainActivity.newStroke() {
    val k = kit; var pts: List<FloatArray>? = null; var name = ""; val note = k.note("Con el dedo, un mouse, o el cursor manteniendo ${Pad.kind.name(PadButton.A)}.")
    val done = k.button("Elegir qué hace", R.drawable.ic_right, Kit.Btn.MAIN) { val l = pts ?: return@button; pickBind("Al dibujar esta forma", Bind.of(PadAction.NONE)) { b -> val s = Strokes.add(name, l); Prefs.setStrokeBind(s.id, b); tool(Tool.GESTURES) } }.apply { alpha = 0.4f }
    val pad = DrawPad(this, pal) { l -> pts = l; done.alpha = 1f; note.text = Strokes.match(l)?.let { "Se parece a “${it.title}”. Si la guardas así, podrían confundirse." } ?: "Buena: no se confunde con ninguna otra." }
    openSheet("Nueva forma", k.col().apply { addView(pad, k.lp(h = k.dp(250))); addView(note, k.lp(top = 12)); addView(k.panel(field("Nombre", "") { name = it }), k.lp(top = 12)); addView(done, LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(16) }); setPadding(0, 0, 0, k.dp(12)) })
}
