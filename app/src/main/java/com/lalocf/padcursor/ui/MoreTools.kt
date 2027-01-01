package com.lalocf.padcursor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Apps
import com.lalocf.padcursor.core.Bind
import com.lalocf.padcursor.core.Dir
import com.lalocf.padcursor.core.DpadMode
import com.lalocf.padcursor.core.KeyStroke
import com.lalocf.padcursor.core.Layout
import com.lalocf.padcursor.core.Layouts
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadAction
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Places
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Rules
import com.lalocf.padcursor.core.Swap
import com.lalocf.padcursor.motor.Motor
import com.lalocf.padcursor.overlay.KeysPainter
import com.lalocf.padcursor.overlay.LayoutPainter

/** Las herramientas de la 0.6.0. add agrega una pieza a la hoja; again la vuelve a armar. */
fun MainActivity.moreTool(t: Tool, body: LinearLayout, again: () -> Unit) {
    val k = kit
    fun add(v: View, top: Int = 14) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
    fun head(s: String) = add(k.text(s, 17, face = Fonts.bold), 22)
    fun wrap(v: View) = FrameLayout(this).apply { addView(v, FrameLayout.LayoutParams(-2, -2)) }
    when (t) {
        Tool.APP_KEYS -> {
            add(k.note("Un botón puede hacer una cosa en YouTube y otra en el navegador. Lo que no cambies sigue igual que siempre."))
            add(wrap(k.button("Elegir una app", R.drawable.ic_add, Kit.Btn.MAIN) { pickApp("¿En qué app?") { appKeys(it) } }))
            val l = Prefs.keyApps(); if (l.isNotEmpty()) { head("Con botones propios"); add(k.panel(*l.map { p -> k.link(Apps.name(this, p), keysText(p), R.drawable.ic_app_keys) { appKeys(p) } }.toTypedArray()), 10) }
        }
        Tool.TAGS -> {
            add(k.note("Cada botón de la pantalla muestra una clave corta. La presionas en tu control y entras directo, sin mover el cursor."))
            add(shortcut(PadAction.TAGS, "Mostrar las etiquetas", again))
            add(k.note("Las más cercanas al cursor llevan un solo botón y las demás dos, uno después del otro. ${Pad.kind.name(PadButton.B)} o un joystick las quita. En los juegos casi nunca hay, porque dibujan sus botones por su cuenta."), 12)
        }
        Tool.PLACES -> {
            add(k.note("Guarda puntos de la pantalla y el cursor brinca a ellos. Cada app tiene los suyos, y vertical y horizontal van aparte."))
            add(shortcut(PadAction.PLACES, "Verlos, guardar y quitar", again)); add(shortcut(PadAction.PLACE_NEXT, "Brincar al siguiente", again), 10); add(shortcut(PadAction.PLACE_SAVE, "Guardar sin abrir nada", again), 10)
            val l = Prefs.placeApps(); if (l.isNotEmpty()) { head("Guardados"); add(k.panel(*l.map { p -> val n = Places.get(p, true).size + Places.get(p, false).size; k.link(if (p == "inicio") "Pantalla de inicio" else Apps.name(this, p), "${if (n == 1) "1 lugar" else "$n lugares"}. Toca para quitarlos.", R.drawable.ic_trash) { Places.clear(p); again() } }.toTypedArray()), 10) }
        }
        Tool.LAYOUTS -> {
            add(k.note("En DeX o en el escritorio de Android: acomoda tus ventanas, guárdalas y vuelve a abrirlas igual."))
            add(shortcut(PadAction.LAYOUTS, "Guardar y abrir, encima de las ventanas", again))
            val l = Layouts.all; if (l.isNotEmpty()) { head("Guardados"); add(k.panel(*l.map { x -> layoutRow(x) }.toTypedArray()), 10) }
            add(if (Motor.ready) k.note("Algunas apps no dejan cambiar su tamaño y pueden quedar distintas.") else k.panel(k.missing("Sin el modo avanzado se abren, pero las que ya estaban abiertas pueden no quedar en su lugar."), motorRow()), 12)
        }
        Tool.SWAP -> {
            add(k.note("Para juegos que ya aceptan control pero no dejan elegir los botones. PadCursor los cambia antes de que lleguen al juego."))
            add(k.panel(k.toggle("Cambiar botones en juegos", "Solo en los que elijas abajo.", Prefs.swaps) { Prefs.swaps = it; again() }))
            if (!Motor.ready) add(k.panel(k.missing("Esto solo funciona con el modo avanzado."), motorRow()), 12)
            add(wrap(k.button("Elegir un juego", R.drawable.ic_add, Kit.Btn.MAIN) { pickApp("¿En qué juego?") { Prefs.swaps = true; swapSheet(it) } }))
            val l = Prefs.swapApps(); if (l.isNotEmpty()) { head("Juegos con cambios"); add(k.panel(*l.map { p -> k.link(Apps.name(this, p), swapText(p), R.drawable.ic_swap) { swapSheet(p) } }.toTypedArray()), 10) }
            add(k.note("El juego ve un control de Xbox con tus cambios ya puestos. En un juego en línea con sistema contra trampas, la repetición automática podría contar como ayuda externa. Revisa sus reglas."), 12)
        }
        Tool.RHYTHM -> { closeSheet(false); train(Drill.RHYTHM) }
        Tool.AIM -> { closeSheet(false); train(Drill.AIM) }
        Tool.DUEL -> { closeSheet(false); train(Drill.DUEL) }
        else -> {}
    }
}

// ---------------------------------------------------------------- Botones por app
private fun MainActivity.keysText(p: String): String { val m = Prefs.appKeys(p); return m.entries.take(3).joinToString { "${slotName(it.key)}: ${it.value.short(this).lowercase()}" } + if (m.size > 3) " y ${m.size - 3} más" else "" }
private fun slotName(s: String): String {
    val b = s.substringAfter('_', s); if (s.startsWith("dir_")) return "cruceta ${Dir.valueOf(b).title.lowercase()}"
    val n = PadButton.values().firstOrNull { it.name == b }?.let { Pad.kind.name(it) } ?: b; return if (s.startsWith("hold_")) "$n al mantener" else if (s.startsWith("twice_")) "$n dos veces" else n
}
fun MainActivity.appKeys(pkg: String) {
    val k = kit; val m = Prefs.appKeys(pkg); val body = k.col().apply { setPadding(0, 0, 0, k.dp(12)) }; fun redo() = appKeys(pkg)
    fun put(slot: String, b: Bind?) { Prefs.setAppKeys(pkg, if (b == null) Prefs.appKeys(pkg) - slot else Prefs.appKeys(pkg) + (slot to b)); redo() }
    body.addView(k.note("Toca un botón para que haga otra cosa solo en esta app. Lo que ya cambiaste tiene su color."), k.lp())
    body.addView(k.text("Para empezar rápido", 17, face = Fonts.bold), k.lp(top = 18))
    body.addView(Grid(this, k.dp(150), k.dp(8), 4).apply { Rules.Kit.values().forEach { q -> addView(k.col(k.text(q.title, 15.5, face = Fonts.bold)).apply { addView(k.note(q.note), k.lp(top = 3)); background = k.pressable(k.shape(pal.panel, 18), 18); setPadding(k.dp(14), k.dp(12), k.dp(12), k.dp(12)); isClickable = true; isFocusable = true; setOnClickListener { Prefs.setAppKeys(pkg, Prefs.appKeys(pkg) + Rules.kit(q)); redo() } }) } }, k.lp(top = 10))
    fun row(slot: String, art: View, name: String, normal: Bind): View {
        val own = m[slot]; val b = own ?: normal
        return k.row(art, k.iconOf(b, 24, if (own != null) pal.accentText else pal.soft).apply { (layoutParams as LinearLayout.LayoutParams).leftMargin = k.dp(12) }, k.col(k.ellipsized(k.text(b.title(this), 16, if (own != null) pal.accentText else pal.ink, if (own != null) Fonts.bold else Fonts.medium), 2)).apply {
            for ((s, t) in listOf("twice_$slot" to "Dos veces", "hold_$slot" to "Al mantener")) m[s]?.let { addView(k.text("$t: ${it.short(this@appKeys).lowercase()}", 14, pal.accentText), k.lp(top = 3)) }; layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(12) } }).apply {
            setPadding(k.dp(14), k.dp(11), k.dp(16), k.dp(11)); background = k.pressable(null, 14); isClickable = true; isFocusable = true; contentDescription = "$name: ${b.title(this@appKeys)}"
            setOnClickListener { if (slot.startsWith("dir_")) pickBind(name, b) { put(slot, it) } else slotSheet(pkg, slot, name, ::put) }
        }
    }
    val rows = PadButton.values().filter { Pad.kind.has(it) }.map { b -> row(b.name, FrameLayout(this).apply { addView(k.glyph(b, 32), FrameLayout.LayoutParams(k.dp(if (b.face) 32 else 52), k.dp(32), Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(k.dp(54), k.dp(34)) }, Pad.kind.name(b), Prefs.action(b)) }
    body.addView(k.panel(*rows.toTypedArray()), k.lp(top = 18))
    if ((Prefs.appDpad(pkg) ?: Prefs.dpad) == DpadMode.CUSTOM) body.addView(k.panel(*Dir.values().map { d -> row("dir_${d.name}", FrameLayout(this).apply { addView(KeysView(this@appKeys, pal, listOf(d.name), 15f), FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(k.dp(54), k.dp(34)) }, "Cruceta ${d.title.lowercase()}", Prefs.dir(d)) }.toTypedArray()), k.lp(top = 14))
    else body.addView(k.panel(k.link("Cambiar también la cruceta aquí", "La pone en “A mi gusto” solo en esta app.", R.drawable.ic_dpad) { Prefs.setAppDpad(pkg, DpadMode.CUSTOM); redo() }), k.lp(top = 14))
    if (m.isNotEmpty()) body.addView(k.panel(k.link("Volver a los botones de siempre", "Quita todos los cambios de esta app.", R.drawable.ic_undo) { Prefs.setAppKeys(pkg, emptyMap()); redo() }), k.lp(top = 14))
    openSheet(Apps.name(this, pkg), body)
}
private fun MainActivity.slotSheet(pkg: String, slot: String, name: String, put: (String, Bind?) -> Unit) {
    val k = kit; val m = Prefs.appKeys(pkg); val b = PadButton.valueOf(slot); val none = Bind.of(PadAction.NONE); val main = m[slot] ?: Prefs.action(b)
    fun one(s: String, t: String, now: Bind, hold: Boolean): View = k.link(if (s in m) now.title(this) else "Igual que siempre", t + if (s in m) "" else ": ${now.short(this).lowercase()}", now.action.icon) { pickBind("$name, ${t.lowercase()}", now, hold) { put(s, it) } }
    val rows = arrayListOf(one(slot, "Al presionar", main, false)); if (!main.action.held) { rows.add(one("twice_$slot", "Dos veces seguidas", m["twice_$slot"] ?: Prefs.twice(b) ?: none, true)); rows.add(one("hold_$slot", "Al mantener", m["hold_$slot"] ?: Prefs.hold(b) ?: none, true)) }
    if (listOf(slot, "twice_$slot", "hold_$slot").any { it in m }) rows.add(k.link("Dejarlo como siempre", null, R.drawable.ic_undo) { Prefs.setAppKeys(pkg, Prefs.appKeys(pkg) - setOf(slot, "twice_$slot", "hold_$slot")); appKeys(pkg) })
    openSheet("$name en ${Apps.name(this, pkg)}", k.col(k.panel(*rows.toTypedArray())).apply { setPadding(0, 0, 0, k.dp(12)) })
}

/** Arma una combinación como las de un teclado de computadora. */
fun MainActivity.pickKeys(title: String, cur: KeyStroke?, onPick: (Bind) -> Unit) {
    val k = kit; var mods = cur?.mods ?: KeyStroke.CTRL; var code = cur?.code ?: 61
    val out = k.text("", 24, pal.accentText, Fonts.head).apply { gravity = Gravity.CENTER }; fun paint() { out.text = KeyStroke(mods, code).title }
    fun mod(s: String, bit: Int) = k.toggle(s, null, mods and bit != 0) { mods = if (it) mods or bit else mods and bit.inv(); paint() }
    val keys = k.choices(KeyStroke.ALL.keys.toList(), code, { KeyStroke.ALL.getValue(it) }) { code = it; paint() }; paint()
    val body = k.col(FrameLayout(this).apply { background = k.shape(pal.panel, 22); setPadding(k.dp(16), k.dp(20), k.dp(16), k.dp(20)); addView(out, FrameLayout.LayoutParams(-1, -2)) })
    body.addView(k.button("Usar estas", R.drawable.ic_check, Kit.Btn.MAIN) { closeSheet(); onPick(Bind.keys(KeyStroke(mods, code))) }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = k.dp(14) })
    if (!Motor.ready) body.addView(k.panel(k.missing("Para mandarlas hace falta el modo avanzado."), motorRow()), k.lp(top = 14))
    body.addView(k.text("De uso común", 17, face = Fonts.bold), k.lp(top = 20))
    body.addView(k.panel(*COMMON.map { (s, q) -> k.link(q.title, s, R.drawable.ic_keys) { closeSheet(); onPick(Bind.keys(q)) } }.toTypedArray()), k.lp(top = 10))
    body.addView(k.text("Arma la tuya", 17, face = Fonts.bold), k.lp(top = 20))
    body.addView(k.panel(mod("Ctrl", KeyStroke.CTRL), mod("Mayús", KeyStroke.SHIFT), mod("Alt", KeyStroke.ALT), mod("Windows", KeyStroke.META)), k.lp(top = 10)); body.addView(keys, k.lp(top = 14)); body.setPadding(0, 0, 0, k.dp(12))
    openSheet(title, body)
}
private val COMMON = listOf("Pestaña siguiente" to KeyStroke(KeyStroke.CTRL, 61), "Pestaña anterior" to KeyStroke(KeyStroke.CTRL or KeyStroke.SHIFT, 61), "Pestaña nueva" to KeyStroke(KeyStroke.CTRL, 48), "Cerrar pestaña" to KeyStroke(KeyStroke.CTRL, 51), "Recargar" to KeyStroke(KeyStroke.CTRL, 46), "Buscar en la página" to KeyStroke(KeyStroke.CTRL, 34), "Cambiar de ventana en DeX" to KeyStroke(KeyStroke.ALT, 61), "Guardar" to KeyStroke(KeyStroke.CTRL, 47), "Deshacer" to KeyStroke(KeyStroke.CTRL, 54))

// ---------------------------------------------------------------- Cambiar botones en juegos
/** "A" en vez de "Botón A"; en PlayStation, "cruz". */
fun shortName(b: PadButton) = if (!b.face) Pad.kind.name(b) else if (Pad.kind.glyphs == com.lalocf.padcursor.core.Glyphs.PLAY) Pad.kind.name(b).lowercase() else Pad.kind.label(b)
private fun swapName(n: String) = PadButton.values().firstOrNull { it.name == n }?.let { shortName(it) } ?: Dir.values().firstOrNull { it.name == n }?.let { "Cruceta ${it.title.lowercase()}" } ?: "Nada"
private fun swapText(p: String): String { val s = Swap.parse(Prefs.swapLine(p)) ?: return "Sin cambios"; return (s.to.map { "${swapName(it.key)} hace de ${swapName(it.value)}" } + s.turbo.map { "${swapName(it)} se repite" } + (if (s.layer.isNotEmpty() && s.up.isNotEmpty()) listOf("segunda capa con ${swapName(s.layer)}") else emptyList()) + s.deep.map { "${swapName(it.key)} a fondo hace de ${swapName(it.value)}" } + (if (s.sticks) listOf("joysticks al revés") else emptyList()) + (if (s.flipY) listOf("cámara invertida") else emptyList())).let { l -> l.take(2).joinToString() + if (l.size > 2) " y ${l.size - 2} más" else "" } }
fun MainActivity.swapSheet(pkg: String) {
    val k = kit; val s = Swap.parse(Prefs.swapLine(pkg)) ?: Swap(); fun keep(n: Swap, redo: Boolean = true) { Prefs.setSwapLine(pkg, n.line); if (redo) swapSheet(pkg) }
    fun flip(a: String, b: String) = keep(s.with(to = if (s.to[a] == b && s.to[b] == a) s.to - a - b else s.to + (a to b) + (b to a)))
    val names = Swap.KEYS.filter { n -> PadButton.values().firstOrNull { it.name == n }?.let { Pad.kind.has(it) } ?: true }
    val body = k.col(k.note("Solo cambia en este juego."))
    body.addView(Flow(this, k.dp(8)).apply { for ((a, b) in listOf("A" to "B", "X" to "Y", "LB" to "LT", "RB" to "RT")) { val on = s.to[a] == b && s.to[b] == a; addView(k.button("Invertir ${swapName(a)} y ${swapName(b)}", if (on) R.drawable.ic_check else R.drawable.ic_swap, if (on) Kit.Btn.MAIN else Kit.Btn.SOFT) { flip(a, b) }) } }, k.lp(top = 12))
    fun head(t: String, n: String) { body.addView(k.text(t, 17, face = Fonts.bold), k.lp(top = 22)); body.addView(k.note(n), k.lp(top = 4)) }
    fun way(key: String, to: String?, icon: Int, none: String, pick: () -> Unit) = k.row(FrameLayout(this).apply { addView(KeysView(this@swapSheet, pal, listOf(key), 15f), FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(k.dp(56), k.dp(34)) }, k.text(if (to == null) none else if (to == Swap.NOTHING) "Nada" else "Hace de ${swapName(to)}", 16, if (to != null) pal.accentText else pal.ink, if (to != null) Fonts.bold else Fonts.medium).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(14) } }, k.icon(icon, pal.soft, 24)).apply { setPadding(k.dp(14), k.dp(11), k.dp(14), k.dp(11)); background = k.pressable(null, 14); isClickable = true; isFocusable = true; contentDescription = swapName(key); setOnClickListener { pick() } }
    head("Gatillo de dos pasos", "Poquito hace lo de siempre, y al llegar al fondo hace otra cosa. Por ejemplo, apuntar y luego disparar.")
    body.addView(k.panel(*(listOf("LT", "RT").map { n -> way(n, s.deep[n], R.drawable.ic_right, "A fondo, igual") { openSheet("${swapName(n)} a fondo", k.choices(listOf("") + names, s.deep[n] ?: "", { if (it.isEmpty()) "Igual que siempre" else swapName(it) }) { v -> keep(s.with(deep = if (v.isEmpty()) s.deep - n else s.deep + (n to v))) }.apply { setPadding(0, 0, 0, k.dp(12)) }) } } +
        (if (s.deep.isEmpty()) emptyList() else listOf(k.slider("Dónde empieza el fondo", 0.45f, 0.97f, s.deepAt, ::pct) { keep((Swap.parse(Prefs.swapLine(pkg)) ?: s).with(deepAt = it), false) }, k.toggle("Al llegar al fondo, soltar lo primero", "Apagado, las dos cosas se hacen a la vez.", s.deepOnly) { keep(s.with(deepOnly = it)) }))).toTypedArray()), k.lp(top = 10))
    head("Segunda capa", "Mientras dejas un botón, los demás hacen otra cosa. Si solo lo tocas, sigue siendo el de siempre.")
    body.addView(k.choices(listOf("") + listOf("LB", "RB", "LT", "RT", "L3", "R3", "SELECT"), s.layer, { if (it.isEmpty()) "Sin capa" else "Con ${swapName(it)}" }) { keep(s.with(layer = it)) }, k.lp(top = 10))
    if (s.layer.isNotEmpty()) body.addView(k.panel(*names.filter { it != s.layer }.map { n -> way(n, s.up[n], R.drawable.ic_right, "Igual") { openSheet("${swapName(s.layer)} y ${swapName(n)}", k.choices(listOf("") + names.filter { it != s.layer } + Swap.NOTHING, s.up[n] ?: "", { if (it.isEmpty()) "Igual que siempre" else if (it == Swap.NOTHING) "Nada" else swapName(it) }) { v -> keep(s.with(up = if (v.isEmpty()) s.up - n else s.up + (n to v))) }.apply { setPadding(0, 0, 0, k.dp(12)) }) } }.toTypedArray()), k.lp(top = 10))
    head("Cada botón", "Lo que hace siempre en este juego.")
    body.addView(k.panel(*names.map { n ->
        val to = s.to[n]; val turbo = n in s.turbo; val on = to != null || turbo
        k.row(FrameLayout(this).apply { addView(KeysView(this@swapSheet, pal, listOf(n), 15f), FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(k.dp(56), k.dp(34)) }, k.text(if (to == null && !turbo) "Igual" else (if (to != null) "Hace de ${swapName(to)}" else "Igual") + if (turbo) ", se repite" else "", 16, if (on) pal.accentText else pal.ink, if (on) Fonts.bold else Fonts.medium).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(14) } }, k.icon(R.drawable.ic_right, pal.soft, 24)).apply {
            setPadding(k.dp(14), k.dp(11), k.dp(14), k.dp(11)); background = k.pressable(null, 14); isClickable = true; isFocusable = true; contentDescription = swapName(n)
            setOnClickListener { openSheet("${swapName(n)} en ${Apps.name(this@swapSheet, pkg)}", k.col(k.panel(k.toggle("Repetirlo mientras lo mantengo", "${s.rate} veces por segundo.", turbo) { v -> keep(s.with(turbo = if (v) s.turbo + n else s.turbo - n)) }), k.text("Hace de", 17, face = Fonts.bold).apply { setPadding(0, k.dp(20), 0, k.dp(10)) },
                k.choices(names + Swap.NOTHING, to ?: n, { if (it == n) "${swapName(it)}, igual" else if (it == Swap.NOTHING) "Nada" else swapName(it) }) { v -> keep(s.with(to = if (v == n) s.to - n else s.to + (n to v))) }).apply { setPadding(0, 0, 0, k.dp(12)) }) }
        }
    }.toTypedArray()), k.lp(top = 16))
    head("Lo demás", "Para todo el control en este juego.")
    body.addView(k.panel(k.toggle("Intercambiar los joysticks", null, s.sticks) { keep(s.with(sticks = it)) }, k.toggle("Invertir la cámara", "Arriba y abajo del joystick derecho.", s.flipY) { keep(s.with(flipY = it)) }, k.slider("Repeticiones por segundo", 5f, 25f, s.rate.toFloat(), { "${Math.round(it)}" }) { keep((Swap.parse(Prefs.swapLine(pkg)) ?: s).with(rate = Math.round(it)), false) }), k.lp(top = 14))
    if (!s.empty) body.addView(k.panel(k.link("Quitar los cambios de este juego", null, R.drawable.ic_trash) { Prefs.setSwapLine(pkg, null); tool(Tool.SWAP) }), k.lp(top = 14))
    body.setPadding(0, 0, 0, k.dp(12)); openSheet(Apps.name(this, pkg), body)
}

// ---------------------------------------------------------------- Acomodos
@SuppressLint("ViewConstructor")
class LayoutArt(ctx: Context, private val pal: Pal, private val l: Layout) : View(ctx) { override fun onDraw(c: Canvas) = LayoutPainter.draw(context, c, l, 0f, 0f, width.toFloat(), height.toFloat(), pal, resources.displayMetrics.density * 0.5f) }
private fun MainActivity.layoutRow(l: Layout): View {
    val k = kit
    return k.row(LayoutArt(this, pal, l).apply { layoutParams = LinearLayout.LayoutParams(k.dp(96), k.dp(54)) }, k.col(k.text(l.name, 16.5, face = Fonts.medium)).apply { addView(k.ellipsized(k.note(l.wins.joinToString { Apps.name(this@layoutRow, it.pkg) }), 2), k.lp(top = 3)); layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(14) } }, k.icon(R.drawable.ic_right, pal.soft, 24)).apply {
        setPadding(k.dp(14), k.dp(12), k.dp(12), k.dp(12)); background = k.pressable(null, 14); isClickable = true; isFocusable = true; setOnClickListener { layoutSheet(l.id) }
    }
}
private fun MainActivity.layoutSheet(id: Int) {
    val l = Layouts.get(id) ?: return tool(Tool.LAYOUTS); val k = kit
    openSheet(l.name, k.col(LayoutArt(this, pal, l).apply { minimumHeight = k.dp(150) }).apply {
        (getChildAt(0).layoutParams as LinearLayout.LayoutParams).height = k.dp(150); addView(k.panel(field("Nombre", l.name) { if (it.isNotBlank()) Layouts.rename(id, it) }), k.lp(top = 14))
        addView(shortcut(Bind.layout(id), "Abrirlo con unos botones") { layoutSheet(id) }, k.lp(top = 14))
        addView(k.panel(k.link("Borrar", null, R.drawable.ic_trash) { Layouts.delete(id); Prefs.combos = Prefs.combos.filter { it.bind != Bind.layout(id) }; tool(Tool.LAYOUTS) }), k.lp(top = 14)); setPadding(0, 0, 0, k.dp(12))
    })
}
