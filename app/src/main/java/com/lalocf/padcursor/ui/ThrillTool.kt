package com.lalocf.padcursor.ui

import android.view.View
import android.widget.LinearLayout
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Apps
import com.lalocf.padcursor.core.Kick
import com.lalocf.padcursor.core.Out
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadKind
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Punch
import com.lalocf.padcursor.motor.Motor
import com.lalocf.padcursor.service.PadService

private fun name(p: Punch) = Punch.ready.firstOrNull { it.third == p.copy(out = Out.PAD, trig = true, side = false, calm = true, shotWith = "", softWith = "", hardWith = "", learn = true) }?.first ?: if (p.idle) "Sin vibración extra" else "A tu gusto"

fun MainActivity.thrillTool(body: LinearLayout, again: () -> Unit) {
    val k = kit; fun add(v: View, top: Int = 14) = body.addView(v, k.lp(top = if (body.childCount == 0) 0 else top))
    add(k.note("Agrega vibración a los juegos que no la traen. Como un juego no le dice a nadie qué está pasando, PadCursor lo siente por lo que suena y por los gatillos que aprietas."))
    val l = Prefs.punchList(); val rows = l.map { p -> k.link(Apps.name(this, p), name(Prefs.punchApp(p)!!), R.drawable.ic_vibrate) { thrillSheet(p) } } + k.link("Elegir un juego", if (l.isEmpty()) "Cada uno con su forma de vibrar." else null, R.drawable.ic_add) { pickApp("¿En qué juego?") { p -> if (Prefs.punchApp(p) == null) Prefs.setPunchApp(p, if ("minecraft" in p || "mojang" in p) Punch.ready[0].third else Prefs.punch); thrillSheet(p) } }
    add(k.panel(*rows.toTypedArray()))
    val all = arrayListOf<View>(k.toggle("En todos los juegos", "Los que no estén en tu lista usan lo mismo.", Prefs.punchGames) { Prefs.punchGames = it; again() }); if (Prefs.punchGames) all.add(k.link("Cómo vibran", name(Prefs.punch), R.drawable.ic_tuned) { thrillSheet(null) }); add(k.panel(*all.toTypedArray()), 12)
    if (!Motor.ready) add(k.panel(k.missing("Para oír lo que suena y para usar los motores de los gatillos hace falta el modo avanzado."), motorRow()), 12)
    add(k.note("Se guía por el sonido del equipo, sin micrófono y sin grabar nada. De cada juego solo guarda las huellas de lo que aprende. Si el juego trae música, bájala en sus ajustes para que no vibre con ella."), 12)
}
fun MainActivity.thrillSheet(pkg: String?) {
    val k = kit; var s = (if (pkg == null) Prefs.punch else Prefs.punchApp(pkg)) ?: Punch.ready[3].third; val box = k.col(); lateinit var draw: () -> Unit
    fun put(n: Punch, again: Boolean = true) { val was = s; s = n; if (pkg == null) Prefs.punch = n else Prefs.setPunchApp(pkg, n); if (again && was != n) box.post { draw() } }
    draw = {
        box.removeAllViews()
        fun add(v: View, top: Int = 12) = box.addView(v, k.lp(top = if (box.childCount == 0) 0 else top))
        fun head(t: String) = add(k.text(t, 17, face = Fonts.bold), 22)
        add(Grid(this, k.dp(150), k.dp(8), 3).apply { Punch.ready.forEach { (t, n, v) -> val on = v == s.copy(out = Out.PAD, trig = true, side = false, calm = true, shotWith = "", softWith = "", hardWith = "", learn = true); val fg = if (on) pal.onAccent else pal.ink
            addView(k.col(k.text(t, 16, fg, Fonts.bold)).apply { addView(k.text(n, 13.5, if (on) pal.onAccent else pal.soft), k.lp(top = 3)); background = k.pressable(k.shape(if (on) pal.accent else pal.panel, 20), 20); setPadding(k.dp(14), k.dp(12), k.dp(12), k.dp(13)); isClickable = true; isFocusable = true; setOnClickListener { put(v.copy(out = s.out, trig = s.trig, side = s.side, calm = s.calm, shotWith = s.shotWith, softWith = s.softWith, hardWith = s.hardWith, learn = s.learn)) } }) } })
        head("Con lo que suena"); val a = arrayListOf<View>(k.toggle("Sentir los golpes", "Suave si aprietas un gatillo, fuerte si te llega de sorpresa.", s.ear) { put(s.copy(ear = it)) }); if (s.ear) a.add(k.slider("Qué tan fácil vibra", 0f, 1f, s.sense, ::pct) { put(s.copy(sense = it), false) }); if (s.ear) { a.add(k.toggle("Aprender solo este juego", "Reconoce los sonidos que se repiten y siempre los hace sentir igual, con su fuerza y su duración de verdad.", s.learn) { put(s.copy(learn = it), false) }); a.add(k.toggle("No vibrar con la música", "Deja pasar los golpes que van parejos y suenan igual.", s.calm) { put(s.copy(calm = it), false) }); a.add(k.toggle("Sentir de qué lado viene", "Con los motores de los gatillos del Xbox. Unos cuantos juegos no se dejan oír así: si deja de vibrar, apágalo.", s.side) { put(s.copy(side = it), false) }) }; a.add(k.toggle("Seguir los graves", "Vibra parejo con motores, truenos y ruidos hondos.", s.bass) { put(s.copy(bass = it)) }); if (s.hears && !Motor.ready) a.add(k.missing("Necesita el modo avanzado.")); PadService.instance?.extras?.ears?.problem?.let { if (s.hears) a.add(k.missing("No se pudo oír: $it.")) }
        add(k.panel(*a.toTypedArray()), 10)
        head("Con los gatillos"); val b = arrayListOf<View>(k.pick("Al apretar uno", Kick.values().toList(), s.kick, { it.title }) { put(s.copy(kick = it)) }, k.toggle("Usar sus propios motores", "Los controles de Xbox traen uno en cada gatillo.", s.trig) { put(s.copy(trig = it), false) }); if (Pad.connected && Pad.kind != PadKind.XBOX) b.add(k.padded(k.note(if (Pad.kind == PadKind.PS5) "El de PlayStation 5 endurece sus gatillos de otra forma, que Android no deja usar. Aquí vibra el cuerpo del control." else "Este control no trae motores en los gatillos, así que vibra el cuerpo."))); add(k.panel(*b.toTypedArray()), 10)
        val w = ArrayList<View>(); fun way(t: String, now: String, f: (String) -> Unit) = w.add(k.padded(k.col(k.text(t, 16.5, face = Fonts.medium)).apply { addView(buzzRow(now, "Automática") { f(it) }, k.lp(top = 10)) }))
        if (s.kick != Kick.OFF) way("Al apretar un gatillo", s.shotWith) { put(s.copy(shotWith = it), false) }; if (s.ear) { way("Con lo suave", s.softWith) { put(s.copy(softWith = it), false) }; way("Con lo fuerte", s.hardWith) { put(s.copy(hardWith = it), false) } }; if (w.isNotEmpty()) { head("Qué vibración usa"); add(k.panel(*w.toTypedArray()), 10); add(k.note("La automática se acomoda a cada golpe: lo hondo en un motor, lo crujiente en el otro, y dura lo que dura el sonido."), 8) }
        head("Más preciso"); add(k.panel(*(if (pkg != null && s.ear) arrayOf<View>(k.link("Lo que ha aprendido", com.lalocf.padcursor.core.Memories.of(pkg).count { it.learned }.let { if (it == 0) "Todavía nada: juega un rato." else "$it sonidos de este juego." }, R.drawable.ic_memory) { memorySheet(pkg) }, k.link("Sentir lo que se ve", "Tu barra de vida, la pantalla roja y los destellos.", R.drawable.ic_eye) { sightSheet(pkg) }) else emptyArray()), k.link("Calibrar los motores de este control", if (com.lalocf.padcursor.core.MotorCal.parse(Prefs.motorCal) == null) "Toma un minuto y se nota en lo suave." else "Ya está medido.", R.drawable.ic_tuned) { motorWizard { thrillSheet(pkg) } }, k.link("Enseñarle un sonido", "Para que algo de este juego siempre se sienta igual.", R.drawable.ic_ear) { if (pkg != null) teachStart(pkg) else tool(Tool.TEACH) }), 10)
        head("Fuerza"); val t = PadService.instance?.extras?.thrill; val f = arrayListOf<View>(k.slider("Lo suave", 0f, 1f, s.soft, ::pct) { put(s.copy(soft = it), false) }, k.slider("Lo fuerte", 0f, 1f, s.hard, ::pct) { put(s.copy(hard = it), false) }, k.pick("Qué vibra", Out.values().toList(), s.out, { it.title }) { put(s.copy(out = it)) }); if (s.out != Out.PAD && t?.hasPhone == false) f.add(k.missing("Este equipo no trae motor de vibración, así que solo vibra el control.")); add(k.panel(*f.toTypedArray()), 10)
        head("Probar"); val say = k.note("Tenlo en las manos y toca cada uno."); fun go(w: Int) { if (t == null || !Pad.connected) say.text = if (t == null) "Activa PadCursor primero." else "Conecta tu control primero." else { if (w == 2 || w == 3) say.text = "Mandando…"; t.test(w, s) { p -> say.text = if (p == null) "Enviado. Si el gatillo no vibró, tu control no le hizo caso: apaga “Usar sus propios motores”." else "No se pudo: $p." } } }
        add(Flow(this, k.dp(10)).apply { if (s.kick != Kick.OFF) addView(k.button("Disparo", R.drawable.ic_target) { go(4) }); addView(k.button("Suave", R.drawable.ic_vibrate) { go(0) }); addView(k.button("Fuerte", R.drawable.ic_vibrate) { go(1) }); addView(k.button("Gatillo ${Pad.kind.label(com.lalocf.padcursor.core.PadButton.LT)}") { go(2) }); addView(k.button("Gatillo ${Pad.kind.label(com.lalocf.padcursor.core.PadButton.RT)}") { go(3) }) }, 10); add(say, 10)
    }
    draw()
    openSheet(if (pkg == null) "En todos los juegos" else Apps.name(this, pkg), k.col(box).apply { if (pkg != null) addView(k.panel(k.link("Quitar de este juego", null, R.drawable.ic_trash) { closeSheet(); Prefs.setPunchApp(pkg, null); tool(Tool.THRILL) }), k.lp(top = 14)); setPadding(0, 0, 0, k.dp(12)) })
}
