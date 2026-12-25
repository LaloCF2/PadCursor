package com.lalocf.padcursor.ui

import android.content.Intent
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Bind
import com.lalocf.padcursor.core.Combo
import com.lalocf.padcursor.core.Dir
import com.lalocf.padcursor.core.LedKey
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadAction
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Profiles
import com.lalocf.padcursor.core.XboxGlow
import com.lalocf.padcursor.service.PadService
import com.lalocf.padcursor.service.XboxLight
import kotlin.math.pow

// ---------------------------------------------------------------- Combinaciones
fun MainActivity.comboList(redo: () -> Unit): View {
    val k = kit
    val rows = Prefs.combos.map { c ->
        k.row(KeysView(this, pal, c.keys), k.col(k.ellipsized(k.text(c.bind.title(this), 16, face = Fonts.medium), 2)).apply {
            if (c.game) addView(k.note("También en juegos"), k.lp(top = 2)); layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(16) }
        }, k.icon(R.drawable.ic_right, pal.soft, 24)).apply { setPadding(k.dp(14), k.dp(12), k.dp(12), k.dp(12)); background = k.pressable(null, 14); isClickable = true; isFocusable = true; setOnClickListener { comboSheet(c, redo) } }
    }
    return k.col(k.note("Mantén el primero y presiona el segundo. Funcionan encima de cualquier app.")).apply {
        addView(Flow(this@comboList, k.dp(10)).apply { addView(k.button("Nueva combinación", R.drawable.ic_add, Kit.Btn.MAIN) { newCombo(redo = redo) }); addView(k.button("Verlas en pantalla", R.drawable.ic_help) { PadService.instance?.stage?.openHelp() ?: android.widget.Toast.makeText(this@comboList, "Activa PadCursor primero", android.widget.Toast.LENGTH_SHORT).show() }) }, k.lp(top = 14))
        addView(if (rows.isEmpty()) k.panel(k.missing("No tienes ninguna combinación.")) else k.panel(*rows.toTypedArray()), k.lp(top = 16))
        addView(k.note("${Pad.kind.pauseCombo} siempre pausa o sigue, y no se puede cambiar."), k.lp(top = 12))
        addView(k.button("Volver a las originales", R.drawable.ic_undo) { Prefs.resetCombos(); redo() }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(14) })
    }
}
private fun MainActivity.comboSheet(c: Combo, redo: () -> Unit) {
    val k = kit; fun swap(n: Combo?) { Prefs.combos = Prefs.combos.mapNotNull { if (it.same(c.keys)) n else it }; redo() }
    val rows = arrayListOf<View>(k.link(c.bind.title(this), "Cambiar lo que hace", c.bind.action.icon) { pickBind("¿Qué hace?", c.bind) { swap(Combo(c.keys, it, c.game)) } })
    if (c.canGame) rows.add(k.toggle("También dentro de los juegos", "El último botón ya no le llega al juego mientras mantienes el primero.", c.game) { swap(Combo(c.keys, c.bind, it)) })
    rows.add(k.link("Quitar", "Los botones vuelven a hacer solo lo suyo.", R.drawable.ic_trash) { closeSheet(); swap(null) })
    openSheet("Combinación", k.col().apply { addView(KeysView(this@comboSheet, pal, c.keys, 22f), LinearLayout.LayoutParams(-2, -2)); addView(k.panel(*rows.toTypedArray()), k.lp(top = 16)); setPadding(0, 0, 0, k.dp(12)) })
}

/** Se arma presionando los botones en el control, o tocándolos en la lista. */
fun MainActivity.newCombo(preset: Bind? = null, redo: () -> Unit) {
    val k = kit; val keys = ArrayList<String>(); val down = HashSet<String>(); var fresh = true
    val all = PadButton.values().filter { Pad.kind.has(it) && it != PadButton.PAD }.map { it.name } + Dir.values().map { it.name }
    val shown = KeysView(this, pal, keys, 26f); val note = k.note(""); val cells = HashMap<String, View>()
    val done = k.button(if (preset != null) "Usar estos" else "Elegir qué hace", if (preset != null) R.drawable.ic_check else R.drawable.ic_right, Kit.Btn.MAIN) {
        val l = keys.toList(); if (l.size < 2) return@button
        if (preset != null) { Prefs.combos = Prefs.combos.filter { !it.same(l) && it.bind != preset } + Combo(l, preset); closeSheet(); redo(); return@button }
        pickBind("¿Qué hace esta combinación?", Bind.of(PadAction.NONE)) { b -> if (b.action != PadAction.NONE) Prefs.combos = Prefs.combos.filter { !it.same(l) } + Combo(l, b); redo() }
    }
    fun paint() {
        val pause = keys.size == 2 && "START" in keys && "SELECT" in keys; val old = Prefs.combos.firstOrNull { it.same(keys) }; val first = Combo.button(keys.firstOrNull().orEmpty())
        shown.requestLayout(); shown.invalidate(); cells.forEach { (n, v) -> v.background = k.pressable(if (n in keys) k.shape(mix(pal.panel, pal.accent, 0.22f), 18, pal.accent, 2.5f) else k.shape(pal.panel, 18), 18) }
        val ready = keys.size >= 2 && !pause; done.isEnabled = ready; done.alpha = if (ready) 1f else 0.4f
        note.text = when {
            pause -> "Esa ya la usa PadCursor para pausar y seguir."; old != null -> "Ahora hace: ${old.bind.title(this)}. Se va a cambiar."
            ready && first != null && Prefs.action(first).action.held -> "Ojo: ${Pad.kind.name(first)} también hace ${Prefs.action(first).short(this).lowercase()} mientras lo mantienes."
            ready -> "Mantén el primero y presiona ${if (keys.size == 2) "el segundo" else "los otros"}."; else -> "Presiona los botones juntos en tu control, o tócalos aquí. Dos o tres."
        }
    }
    fun press(n: String) { if (fresh) { keys.clear(); fresh = false }; down.add(n); if (n !in keys && keys.size < 3) keys.add(n); paint() }
    fun lift(n: String) { down.remove(n); if (down.isEmpty()) fresh = true }
    Pad.onRawKey = { e ->
        val b = Pad.buttonOf(e)?.name ?: when (e.keyCode) { KeyEvent.KEYCODE_DPAD_UP -> "UP"; KeyEvent.KEYCODE_DPAD_DOWN -> "DOWN"; KeyEvent.KEYCODE_DPAD_LEFT -> "LEFT"; KeyEvent.KEYCODE_DPAD_RIGHT -> "RIGHT"; else -> null }
        if (b != null && b in all) { if (e.action == KeyEvent.ACTION_DOWN) { if (e.repeatCount == 0) press(b) } else lift(b) }
    }
    Pad.onRawMotion = { e ->
        val hx = e.getAxisValue(MotionEvent.AXIS_HAT_X); val hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y)
        val lt = maxOf(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE)); val rt = maxOf(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS))
        for ((n, on) in listOf("LEFT" to (hx < -0.5f), "RIGHT" to (hx > 0.5f), "UP" to (hy < -0.5f), "DOWN" to (hy > 0.5f), "LT" to (lt > 0.6f), "RT" to (rt > 0.6f))) if (on && n !in down) press(n) else if (!on && n in down) lift(n)
    }
    val grid = Grid(this, k.dp(74), k.dp(8), 6)
    all.forEach { n -> grid.addView(FrameLayout(this).apply { addView(KeysView(this@newCombo, pal, listOf(n), 15f), FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)); minimumHeight = k.dp(54); isClickable = true; isFocusable = true; contentDescription = Combo.button(n)?.let { Pad.kind.name(it) } ?: "Cruceta ${Combo.dir(n)!!.title.lowercase()}"
        setOnClickListener { fresh = false; if (!keys.remove(n) && keys.size < 3) keys.add(n); paint() }; cells[n] = this }) }
    openSheet("Nueva combinación", k.col(FrameLayout(this).apply { minimumHeight = k.dp(74); background = k.shape(pal.panel, 22); addView(shown, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)) }).apply { addView(note, k.lp(top = 12)); addView(grid, k.lp(top = 14)); addView(done, LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(16) }); setPadding(0, 0, 0, k.dp(12)) })
    onSheetClosed = { Pad.onRawKey = null; Pad.onRawMotion = null }; paint()
}

/** Pide el texto para la acción de escribir. */
fun MainActivity.pickText(title: String, value: String, onPick: (Bind) -> Unit) {
    val k = kit; var t = value
    openSheet(title, k.col(k.note("Se escribe donde esté el cursor de texto: tu correo, un saludo, un enlace.")).apply {
        addView(k.panel(field("Tu texto", value) { t = it }), k.lp(top = 12)); addView(k.button("Guardar", R.drawable.ic_check, Kit.Btn.MAIN) { if (t.isNotBlank()) { closeSheet(); onPick(Bind.text(t)) } }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(16) }); setPadding(0, 0, 0, k.dp(12))
    })
}

// ---------------------------------------------------------------- Perfiles
fun MainActivity.profileSheet() {
    val k = kit; val names = Profiles.names; val pad = Pad.device?.let { Pad.idOf(it) }; fun redo() { build(); profileSheet() }
    val body = k.col(k.note("Un perfil guarda todos tus ajustes con un nombre. Cambia de uno a otro con ${Pad.kind.label(PadButton.SELECT)} + ${Pad.kind.label(PadButton.L3)}."))
    if (names.isNotEmpty()) body.addView(k.panel(*names.map { n ->
        val on = n == Profiles.current
        k.row(k.icon(if (on) R.drawable.ic_check else R.drawable.ic_profile, if (on) pal.accentText else pal.soft, 24), k.col(k.text(n, 16.5, face = if (on) Fonts.bold else Fonts.medium)).apply { if (pad != null && Profiles.auto(pad) == n) addView(k.note("Se pone solo con este control"), k.lp(top = 2)); layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(15) } },
            FrameLayout(this).apply { addView(k.icon(R.drawable.ic_more, pal.soft, 24), FrameLayout.LayoutParams(k.dp(24), k.dp(24), Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(k.dp(48), k.dp(44)); background = k.pressable(null, 22); isClickable = true; isFocusable = true; contentDescription = "Opciones de $n"; setOnClickListener { profileMenu(n) } }).apply {
            setPadding(k.dp(18), k.dp(8), k.dp(8), k.dp(8)); background = k.pressable(null, 14); isClickable = true; isFocusable = true; setOnClickListener { Profiles.use(n); redo() }
        }
    }.toTypedArray()), k.lp(top = 14))
    var name = ""
    body.addView(k.panel(field("Nombre, por ejemplo Películas", "") { name = it }, k.link("Guardar los ajustes de ahora", null, R.drawable.ic_save) { if (Profiles.clean(name).isEmpty()) android.widget.Toast.makeText(this, "Ponle un nombre", android.widget.Toast.LENGTH_SHORT).show() else { Profiles.save(name); redo() } }), k.lp(top = 12))
    body.addView(k.text("Respaldo", 17, face = Fonts.bold), k.lp(top = 22))
    body.addView(k.panel(
        k.link("Guardar en un archivo", "Tus ajustes y todos tus perfiles, para otro teléfono o tablet.", R.drawable.ic_file_out) { runCatching { startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE, "PadCursor.json"), 11) } },
        k.link("Abrir un archivo", "Reemplaza tus ajustes por los del archivo.", R.drawable.ic_file_in) { runCatching { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 12) } },
    ), k.lp(top = 10))
    body.setPadding(0, 0, 0, k.dp(12)); openSheet("Perfiles", body)
}
private fun MainActivity.profileMenu(n: String) {
    val k = kit; val pad = Pad.device?.let { Pad.idOf(it) }
    val rows = arrayListOf<View>(k.link("Guardar aquí los ajustes de ahora", "Reemplaza lo que tenía $n.", R.drawable.ic_save) { Profiles.save(n); build(); profileSheet() })
    if (pad != null) rows.add(k.toggle("Ponerlo solo con este control", "Cada vez que conectes ${Pad.nameOf(Pad.device!!)}.", Profiles.auto(pad) == n) { Profiles.setAuto(pad, if (it) n else null) })
    rows.add(k.link("Borrar", null, R.drawable.ic_trash) { Profiles.delete(n); profileSheet() })
    openSheet(n, k.col(k.panel(*rows.toTypedArray())).apply { setPadding(0, 0, 0, k.dp(12)) })
}

// ---------------------------------------------------------------- Igualar colores
/** Pone cada color en la luz del control y deja mover sus tres LED hasta que se vea igual que en la pantalla. */
fun MainActivity.matchColors(at: Int = 0) {
    val k = kit; val id = Pad.idOf(Pad.device); val keys = LedKey.values(); val key = keys[at]
    // Se guarda en la luz real, pero la barra avanza como lo ve el ojo.
    val v = (Prefs.ledMix(id, key) ?: key.mix).map { it.pow(1 / 2.2f) }.toFloatArray(); var touched = false
    fun real() = FloatArray(3) { v[it].pow(2.2f) }
    fun live() { PadService.instance?.extras?.preview = real() }
    fun keep() { if (touched) { Prefs.ledR = 1f; Prefs.ledG = 1f; Prefs.ledB = 1f; Prefs.setLedMix(id, key, real()) } }
    val sw = FrameLayout(this).apply { background = k.shape(key.color, 26); addView(k.text(key.title, 24, Pal.onColor(key.color), Fonts.head), FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)) }
    val body = k.col().apply {
        addView(sw, k.lp(h = k.dp(112)))
        addView(k.note("Mira la luz del control. Si no se ve de este color, mueve las barras hasta que se parezca. Si una barra cambia un color que no es el suyo, no importa: guíate por la luz."), k.lp(top = 12))
        addView(k.panel(*listOf("Rojo", "Verde", "Azul").mapIndexed { i, t -> k.slider(t, 0f, 1f, v[i], ::pct) { v[i] = it; touched = true; live() } }.toTypedArray()), k.lp(top = 12))
        addView(Flow(this@matchColors, k.dp(10)).apply {
            addView(k.button(if (at == keys.size - 1) "Terminar" else "Siguiente color", if (at == keys.size - 1) R.drawable.ic_check else R.drawable.ic_right, Kit.Btn.MAIN) { keep(); if (at == keys.size - 1) { closeSheet(); show(Tab.PAD) } else matchColors(at + 1) })
            if (at > 0) addView(k.button("Anterior", R.drawable.ic_left) { keep(); matchColors(at - 1) })
            addView(k.button("Mezcla original", R.drawable.ic_undo) { Prefs.setLedMix(id, key, null); touched = false; matchColors(at) })
        }, k.lp(top = 16)); setPadding(0, 0, 0, k.dp(12))
    }
    openSheet("Igualar colores, ${at + 1} de ${keys.size}", body); live()
    onSheetClosed = { keep(); PadService.instance?.extras?.preview = null }
}

// ---------------------------------------------------------------- Luz del logo de Xbox
fun MainActivity.xboxPanel(redo: () -> Unit): View {
    val k = kit; val st = XboxLight.state
    val rows = ArrayList<View>()
    when (st) {
        XboxLight.State.NONE -> rows.add(k.missing("Conecta el control con cable USB para cambiar la luz del logo. Por Bluetooth el propio control no acepta esa orden; en la Xbox se puede porque usa otra conexión."))
        XboxLight.State.ASK -> rows.add(k.link("Permitir el control por cable", "Android pide permiso para mandarle la orden de la luz.", R.drawable.ic_usb) { XboxLight.ask() })
        XboxLight.State.READY -> {
            rows.add(k.slider("Brillo del logo", 0f, 1f, Prefs.xboxLevel, { if (it < 0.01f) "Apagado" else pct(it) }) { Prefs.xboxLevel = it; Prefs.xboxOn = true; XboxLight.apply() })
            rows.add(k.pick("Efecto", XboxGlow.values().toList(), Prefs.xboxGlow, { it.title }) { Prefs.xboxGlow = it; Prefs.xboxOn = true; XboxLight.apply() })
            XboxLight.error?.let { rows.add(k.missing("La última vez no se pudo: $it.")) }
        }
    }
    rows.add(k.toggle("Ponerla al conectar el cable", "El control la olvida al desconectarlo, así que PadCursor la vuelve a poner.", Prefs.xboxOn) { Prefs.xboxOn = it; if (it) XboxLight.refresh(); redo() })
    return k.panel(*rows.toTypedArray())
}
