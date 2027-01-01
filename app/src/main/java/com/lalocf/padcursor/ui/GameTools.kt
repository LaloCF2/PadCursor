package com.lalocf.padcursor.ui

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Apps
import com.lalocf.padcursor.core.Known
import com.lalocf.padcursor.core.Learner
import com.lalocf.padcursor.core.Memories
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Punch
import com.lalocf.padcursor.core.Sight
import com.lalocf.padcursor.motor.Boost
import com.lalocf.padcursor.motor.Motor
import com.lalocf.padcursor.service.PadService
import com.lalocf.padcursor.service.Tuned

// ---------------------------------------------------------------- Lo que ha aprendido
fun MainActivity.memorySheet(pkg: String) {
    val k = kit; val l = Memories.of(pkg); val body = k.col().apply { setPadding(0, 0, 0, k.dp(12)) }; fun add(v: View, top: Int = 14) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
    val known = l.filter { it.learned }.sortedByDescending { it.n }
    add(k.note(if (known.isEmpty()) "Todavía nada. Juega un rato con la vibración prendida: cuando un sonido se repite ${Learner.SURE} veces, se lo aprende y desde ahí siempre se siente igual." else "Se aprendió ${known.size} sonidos de este juego. Cada uno vibra con su propia forma, más fuerte o más suave según cómo suene esa vez. Toca uno para sentirlo o cambiarlo."))
    val calm = (Prefs.punchApp(pkg) ?: Prefs.punch).calm
    if (known.isNotEmpty()) add(Grid(this, k.dp(150), k.dp(8), 4).apply { known.forEach { q -> val art = BuzzArt(this@memorySheet, pal, q.wave())
        addView(k.col(art).apply { (art.layoutParams as LinearLayout.LayoutParams).height = k.dp(44); background = k.pressable(k.shape(pal.panel, 20), 20); setPadding(k.dp(14), k.dp(13), k.dp(14), k.dp(13)); alpha = if (q.on && !(q.music && calm)) 1f else 0.55f; isClickable = true; isFocusable = true; contentDescription = q.title; setOnClickListener { knownSheet(pkg, q) }
            addView(k.ellipsized(k.text(q.title, 15, face = Fonts.medium)), k.lp(top = 8)); addView(k.note(if (!q.on || q.music && calm) "No vibra" else "${q.n} veces${if (q.real) ", del propio juego" else ""}").apply { textSize = 13f }, k.lp(top = 2)) }) } })
    val young = l.size - known.size; if (young > 0) add(k.note("Y $young que apenas está conociendo."), 10)
    if (l.isNotEmpty()) add(k.panel(k.link("Olvidar todo lo de este juego", "Empieza de nuevo la próxima vez que juegues.", R.drawable.ic_trash) { Memories.forget(pkg); memorySheet(pkg) }))
    add(k.note("Solo guarda la huella de cada sonido y su curva de vibración, en tu equipo. Nunca graba lo que suena."), 12)
    openSheet("Aprendido de ${Apps.name(this, pkg)}", body)
}
private fun MainActivity.knownSheet(pkg: String, q: Known) {
    val k = kit; val body = k.col().apply { setPadding(0, 0, 0, k.dp(12)) }; fun add(v: View, top: Int = 14) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
    fun keep() = Memories.save(pkg)
    val p = Prefs.punchApp(pkg) ?: Prefs.punch
    val art = BuzzArt(this, pal, q.wave()); add(k.panel(k.padded(FrameLayout(this).apply { addView(art, FrameLayout.LayoutParams(-1, k.dp(84))) }))); fun feel(e: Float) { feelIt(q.wave(), q.force(e, p.soft, p.hard)); art.run() }
    add(Flow(this, k.dp(8)).apply { addView(k.button("Como suele sentirse", R.drawable.ic_play, Kit.Btn.MAIN) { feel(q.loud) }); addView(k.button("Si suena suave") { feel(q.loud * 0.45f) }); addView(k.button("Si suena fuerte") { feel((q.loud * 1.6f).coerceAtMost(1f)) }) })
    add(k.panel(field("Nombre", q.name) { q.name = it.replace('\n', ' ').take(40); keep() }, k.slider("Fuerza", 0.2f, 1.6f, q.power, ::pct) { q.power = it; keep() }, k.toggle("Que vibre", if (q.music && p.calm) "Suena siempre parejo, como la música, por eso está callado. Si no lo es, préndelo." else null, q.on && !(q.music && p.calm)) { q.on = it; if (it) { q.music = false; q.mine = q.mine.coerceAtLeast(0.26f) }; keep() }))
    add(k.text("Cambiarle la vibración", 17, face = Fonts.bold), 22); add(buzzRow(q.buzz, "La aprendida") { q.buzz = it; keep(); art.buzz = q.wave(); art.invalidate() }, 10)
    add(k.panel(k.link("Olvidarlo", null, R.drawable.ic_trash) { Memories.of(pkg).remove(q); keep(); memorySheet(pkg) })); openSheet(q.title, body); onSheetClosed = { root().post { memorySheet(pkg) } }
}

// ---------------------------------------------------------------- Sentir lo que se ve
fun MainActivity.sightTool(body: LinearLayout, again: () -> Unit) {
    val k = kit; fun add(v: View, top: Int = 14) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
    add(k.note("PadCursor mira la pantalla mientras juegas: vibra cuando te baja la vida, aunque haya música fuerte, y late cuando te queda poca."))
    if (!Motor.ready) { add(k.panel(k.missing("Para mirar la pantalla hace falta el modo avanzado."), motorRow())); return }
    val l = Prefs.sightList(); add(k.panel(*(l.map { p -> k.link(Apps.name(this, p), sightText(Prefs.sightApp(p)!!), R.drawable.ic_eye) { sightSheet(p) } } + k.link("Elegir un juego", if (l.isEmpty()) "Solo toma marcar dónde está la vida." else null, R.drawable.ic_add) { pickApp("¿En qué juego?") { if (Prefs.sightApp(it) == null) Prefs.setSightApp(it, Sight()); sightSheet(it) } }).toTypedArray()))
    add(k.note("La imagen no se guarda ni sale de tu equipo: se cuentan los colores y se tira en el momento. Gasta un poco más de batería, por eso solo funciona en los juegos que escojas."), 12)
}
private fun sightText(s: Sight) = listOfNotNull(if (s.bars.isNotEmpty()) "Barra de vida" else null, if (s.red) "pantalla roja" else null, if (s.flash) "destellos" else null).joinToString().replaceFirstChar { it.uppercase() }.ifEmpty { "Falta marcar la vida" }
fun MainActivity.sightSheet(pkg: String) {
    val k = kit; val s = Prefs.sightApp(pkg) ?: Sight(); val body = k.col().apply { setPadding(0, 0, 0, k.dp(12)) }; fun add(v: View, top: Int = 14) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
    fun now() = Prefs.sightApp(pkg) ?: Sight()
    fun put(n: Sight, re: Boolean = false) { Prefs.setSightApp(pkg, n); PadService.instance?.extras?.feelings(); if (re) sightSheet(pkg) }
    fun way(n: String, t: String) = k.row(k.text(n, 22, pal.accentText, Fonts.head).apply { layoutParams = LinearLayout.LayoutParams(k.dp(34), -2) }, k.text(t, 16).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }).apply { setPadding(k.dp(18), k.dp(12), k.dp(18), k.dp(12)) }
    if (s.bars.isEmpty()) add(k.panel(way("1", "Abre el juego y espera a ver tu vida llena."), way("2", "Presiona los dos joysticks a la vez."), way("3", "Lleva el cuadro a tu vida y guarda. Sirve igual con corazones, barras o círculos.")))
    else add(k.panel(*s.bars.map { b -> k.row(View(this).apply { background = k.shape(b.color or (0xFF shl 24), 14); layoutParams = LinearLayout.LayoutParams(k.dp(28), k.dp(28)) }, k.text(if (b.wide) "Vida marcada en horizontal" else "Vida marcada en vertical", 16.5, face = Fonts.medium).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = k.dp(14) } }, FrameLayout(this).apply { contentDescription = "Quitar"; background = k.pressable(null, 20); isClickable = true; isFocusable = true; setOnClickListener { put(now().with(bars = now().bars.filter { it.line != b.line }), true) }; addView(k.icon(R.drawable.ic_trash, pal.soft, 21), FrameLayout.LayoutParams(k.dp(21), k.dp(21), Gravity.CENTER)); layoutParams = LinearLayout.LayoutParams(k.dp(42), k.dp(42)) }).apply { setPadding(k.dp(18), k.dp(8), k.dp(10), k.dp(8)) } }.toTypedArray()))
    add(FrameLayout(this).apply { addView(k.button(if (s.bars.isEmpty()) "Abrir el juego y marcarla" else "Marcarla otra vez", R.drawable.ic_eye, if (s.bars.isEmpty()) Kit.Btn.MAIN else Kit.Btn.SOFT) { val sv = PadService.instance; if (sv == null || !Pad.connected) android.widget.Toast.makeText(this@sightSheet, if (sv == null) "Activa PadCursor primero" else "Conecta tu control primero", android.widget.Toast.LENGTH_SHORT).show() else { closeSheet(false); sv.markLife(pkg); packageManager.getLaunchIntentForPackage(pkg)?.let { go(it) }; sv.toast("Cuando veas tu vida, presiona los dos joysticks a la vez", R.drawable.ic_eye) } }, FrameLayout.LayoutParams(-2, -2)) })
    if (s.bars.isNotEmpty()) add(k.panel(k.toggle("Vibrar cuando baja", "Entre más te quiten, más fuerte.", s.hit) { put(now().with(hit = it)) }, k.toggle("Latido con poca vida", "Late más rápido mientras menos te queda.", s.beat) { put(now().with(beat = it), true) }, *(if (s.beat) arrayOf<View>(k.slider("Desde qué tan poca", 0.08f, 0.5f, s.low, ::pct) { put(now().with(low = it)) }) else emptyArray()), k.toggle("Sentir cuando te curas", "Tres toquecitos suaves que suben.", s.heal) { put(now().with(heal = it)) }, k.toggle("La luz enseña tu vida", "De verde a amarillo y a rojo, en los controles con luz de colores.", s.lamp) { put(now().with(lamp = it)) }))
    add(k.text("Sin marcar nada", 17, face = Fonts.bold), 22); add(k.panel(k.toggle("Pantalla roja", "Muchos juegos pintan de rojo las orillas cuando te pegan.", s.red) { put(now().with(red = it)) }, k.toggle("Destellos", "Explosiones y luces de golpe. En juegos con cambios de escena puede vibrar de más.", s.flash) { put(now().with(flash = it)) }), 10)
    add(k.panel(k.slider("Fuerza", 0.2f, 1f, s.power, ::pct) { put(now().with(power = it)) })); add(k.note("Lo que aprende aquí también ayuda al sonido: si algo suena cada vez que te baja la vida, PadCursor entiende que te están pegando."), 10)
    add(k.panel(k.link("Quitar de este juego", null, R.drawable.ic_trash) { Prefs.setSightApp(pkg, null); PadService.instance?.extras?.feelings(); closeSheet(false); tool(Tool.SIGHT) })); openSheet(Apps.name(this, pkg), body)
}

// ---------------------------------------------------------------- Optimizador
fun MainActivity.boostTool(body: LinearLayout, again: () -> Unit) {
    val k = kit; fun add(v: View, top: Int = 14) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
    fun head(s: String) = add(k.text(s, 17, face = Fonts.bold), 22)
    val t = PadService.instance?.extras?.tuner
    add(k.note("Le deja el camino libre a tus juegos: memoria, pantalla a todo lo que da y menos trabajo para el procesador. Al salir del juego todo regresa a como estaba."))
    if (!Motor.ready || t == null) { add(k.panel(k.missing(if (t == null) "Activa PadCursor primero." else "Para cambiar el rendimiento del equipo hace falta el modo avanzado."), *(if (t != null) arrayOf<View>(motorRow()) else emptyArray()))); lighter(body); return }
    val say = k.note(memory()); val now = k.button("Optimizar ahora", R.drawable.ic_rocket, Kit.Btn.MAIN) { say.text = "Liberando memoria…"; PadService.instance?.extras?.tuner?.run(Boost.CLEAN) { r -> val p = r.split('|'); val f = p.getOrNull(0)?.toLongOrNull() ?: 0; say.text = (if (f > 20) "Liberé $f MB. " else "Ya estaba limpio. ") + memory() } }
    add(k.panel(k.padded(k.col(FrameLayout(this).apply { addView(now, FrameLayout.LayoutParams(-2, -2)) }).apply { addView(say, k.lp(top = 10)) })))
    head("Por juego"); val l = Prefs.boostList(); add(k.panel(*(l.map { p -> k.link(Apps.name(this, p), Prefs.boostApp(p)!!.text, R.drawable.ic_rocket) { boostSheet(p) } } + k.link("Elegir un juego", if (l.isEmpty()) "Se prepara solo cada vez que lo abres." else null, R.drawable.ic_add) { pickApp("¿Qué juego?") { p -> if (Prefs.boostApp(p) == null) { val n = Tuned(); Prefs.setBoostApp(p, n); t.apply(p, n) {} }; boostSheet(p) } }).toTypedArray()), 10)
    if (l.size > 1) { val how = k.note("Android los traduce completos: abren más rápido y se traban menos. Tarda uno o dos minutos por juego; puedes salirte mientras."); var left: ArrayDeque<String>? = null
        fun next() { val q = left ?: return; val p = q.removeFirstOrNull(); if (p == null) { left = null; how.text = "Listo, quedaron preparados ${l.size} juegos."; return }; how.text = "Preparando ${Apps.name(this, p)}, ${l.size - q.size} de ${l.size}…"; val go = PadService.instance?.extras?.tuner; if (go == null) { left = null; how.text = "Activa PadCursor primero." } else go.run(Boost.COMPILE, p) { next() } }
        add(k.panel(k.padded(k.col(FrameLayout(this).apply { addView(k.button("Preparar todos", R.drawable.ic_tuned) { if (left == null) { left = ArrayDeque(l); next() } }, FrameLayout.LayoutParams(-2, -2)) }).apply { addView(how, k.lp(top = 10)) }))) }
    add(k.panel(k.toggle("Ver los cuadros por segundo", "En el panel de juego, para comparar antes y después.", Prefs.gamePanel && Prefs.panelItem(com.lalocf.padcursor.core.PanelItem.FPS)) { on -> if (on) Prefs.gamePanel = true; Prefs.setPanelItem(com.lalocf.padcursor.core.PanelItem.FPS, on); PadService.instance?.resync() }))
    lighter(body)
}
private fun MainActivity.memory(): String { val m = android.app.ActivityManager.MemoryInfo(); getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(m); val g = 1024f * 1024 * 1024; return "%.1f GB libres de %.1f GB.".format(m.availMem / g, m.totalMem / g) }
/** Lo que gasta el propio PadCursor. */
private fun MainActivity.lighter(body: LinearLayout) {
    val k = kit; body.addView(k.text("Que PadCursor gaste menos", 17, face = Fonts.bold), k.lp(top = 22))
    body.addView(k.panel(k.pick("Dibujo del cursor y efectos", com.lalocf.padcursor.core.Perf.values().toList(), Prefs.perf, { it.title }, "En automático baja solo cuando el equipo se calienta.") { Prefs.perf = it; PadService.instance?.resync() }, k.toggle("Dibujo en 3D en toda la app", "El plano gasta menos.", Prefs.pad3d) { Prefs.pad3d = it },
        k.link("Dejarlo ligero", "Dibujo plano, sin entrada animada, sin ondas y efectos al mínimo. Lo que sientes en el control no cambia.", R.drawable.ic_leaf) { Prefs.pad3d = false; Prefs.entrance = false; Prefs.perf = com.lalocf.padcursor.core.Perf.COOL; Prefs.waves = com.lalocf.padcursor.core.Waves.OFF; PadService.instance?.resync(); tool(Tool.BOOST) }), k.lp(top = 10))
}
fun MainActivity.boostSheet(pkg: String) {
    fun tuner() = PadService.instance?.extras?.tuner
    val k = kit; val s = Prefs.boostApp(pkg) ?: Tuned(); val body = k.col().apply { setPadding(0, 0, 0, k.dp(12)) }; fun add(v: View, top: Int = 14) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
    val say = k.note("")
    fun put(n: Tuned, deep: Boolean) { Prefs.setBoostApp(pkg, n); if (deep) { say.text = "Aplicando…"; tuner()?.apply(pkg, n) { r -> say.text = if ((n.scale < 100 || n.fps > 0) && (r.contains("rror") || r.contains("nknown") || r.contains("not supported"))) "Este equipo no dejó cambiar la resolución o el tope en este juego. Lo demás sí funciona." else "Listo. Cierra el juego y ábrelo otra vez para que lo tome." } } else PadService.instance?.extras?.feelings() }; fun now() = Prefs.boostApp(pkg) ?: Tuned()
    add(k.text("Cada vez que lo abras", 17, face = Fonts.bold)); add(k.panel(k.toggle("Liberar memoria", "Cierra lo que está guardado sin usarse. Tu música sigue.", s.clean) { put(now().with(clean = it), false) }, k.toggle("Pantalla a todo lo que da", "Usa siempre los hercios más altos que tenga.", s.rate) { put(now().with(rate = it), false) }, k.toggle("Sin avisos encima", "Las notificaciones llegan, pero no tapan el juego.", s.quiet) { put(now().with(quiet = it), false) }), 10)
    add(k.text("Menos trabajo para el equipo", 17, face = Fonts.bold), 22); add(k.panel(k.pick("Resolución del juego", listOf(100, 90, 80, 70, 60, 50), s.scale, { if (it == 100) "Completa" else "$it%" }, "Más baja se ve menos nítido, pero sube los cuadros y calienta menos.") { put(now().with(scale = it), true) }, k.pick("Tope de cuadros", listOf(0, 30, 40, 60, 90, 120), s.fps, { if (it == 0) "Sin tope" else "$it" }, "Con tope va más parejo y dura más la batería.") { put(now().with(fps = it), true) }), 10); add(say, 8)
    add(k.panel(k.link("Preparar el juego", "Android lo traduce completo de una vez: abre más rápido y se traba menos. Tarda uno o dos minutos y solo se hace una vez por actualización.", R.drawable.ic_tuned) { say.text = "Preparando, no apagues la pantalla…"; tuner()?.run(Boost.COMPILE, pkg) { r -> say.text = if (r.contains("ucces")) "Listo, ya quedó preparado." else "Android no pudo: $r" } }, k.link("Quitar de este juego", "Regresa su resolución y su tope.", R.drawable.ic_trash) { Prefs.setBoostApp(pkg, null); tuner()?.apply(pkg, null) {}; PadService.instance?.extras?.feelings(); closeSheet(false); tool(Tool.BOOST) }))
    add(k.note("La resolución y el tope dependen de que tu equipo los permita. En Samsung, Game Booster a veces manda sobre esto."), 10); openSheet(Apps.name(this, pkg), body)
}
