package com.lalocf.padcursor.core

/** Lo que hace cada botón en la app que está abierta: primero lo que se eligió para ella y, si no, lo de siempre. */
object Rules {
    private var own: Map<String, Bind> = emptyMap()
    fun enter(pkg: String) { own = if (pkg.isEmpty()) emptyMap() else Prefs.appKeys(pkg) }
    private fun or(slot: String, other: Bind?): Bind? { val b = own[slot] ?: return other; return b.takeIf { it.action != PadAction.NONE || it.app != null } }
    fun action(b: PadButton): Bind = own[b.name] ?: Prefs.action(b)
    fun hold(b: PadButton): Bind? = or("hold_${b.name}", Prefs.hold(b))
    fun twice(b: PadButton): Bind? = or("twice_${b.name}", Prefs.twice(b))
    fun dir(d: Dir): Bind = own["dir_${d.name}"] ?: Prefs.dir(d)

    /** Puntos de partida para las apps más comunes. */
    enum class Kit(val title: String, val note: String) {
        VIDEO("Video", "Adelanta y regresa 10 segundos, y pausa."), WEB("Navegador", "Cambia de pestaña y recarga. Necesita el modo avanzado."), MUSIC("Música", "Cambia de canción y pausa."), READ("Leer", "Pasa la página con los botones de arriba."),
    }
    fun kit(k: Kit): Map<String, Bind> = when (k) {
        Kit.VIDEO -> mapOf("LB" to Bind.of(PadAction.REWIND), "RB" to Bind.of(PadAction.FORWARD), "X" to Bind.of(PadAction.PLAY_PAUSE))
        Kit.WEB -> mapOf("LB" to Bind.keys(KeyStroke(KeyStroke.CTRL or KeyStroke.SHIFT, 61)), "RB" to Bind.keys(KeyStroke(KeyStroke.CTRL, 61)), "L3" to Bind.keys(KeyStroke(KeyStroke.CTRL, 46)))
        Kit.MUSIC -> mapOf("LB" to Bind.of(PadAction.PREVIOUS), "RB" to Bind.of(PadAction.NEXT), "X" to Bind.of(PadAction.PLAY_PAUSE))
        Kit.READ -> mapOf("LB" to Bind.of(PadAction.PAGE_UP), "RB" to Bind.of(PadAction.PAGE_DOWN), "X" to Bind.of(PadAction.AUTO_SCROLL))
    }
}

/** Combinación de un teclado de computadora, como Ctrl + Tab. */
class KeyStroke(val mods: Int, val code: Int) {
    val line get() = "$mods-$code"
    val title get() = (listOf(CTRL to "Ctrl", ALT to "Alt", SHIFT to "Mayús", META to "Windows").filter { mods and it.first != 0 }.map { it.second } + (ALL[code] ?: "?")).joinToString(" + ")
    companion object {
        const val CTRL = 1; const val SHIFT = 2; const val ALT = 4; const val META = 8
        /** Código de Android de cada tecla y cómo se llama. */
        val ALL: Map<Int, String> = LinkedHashMap<Int, String>().apply {
            put(61, "Tab"); put(66, "Intro"); put(111, "Esc"); put(62, "Espacio"); put(67, "Borrar"); put(112, "Suprimir")
            put(19, "Arriba"); put(20, "Abajo"); put(21, "Izquierda"); put(22, "Derecha"); put(122, "Inicio"); put(123, "Fin"); put(92, "Re Pág"); put(93, "Av Pág")
            for (i in 0..25) put(29 + i, ('A' + i).toString())
            for (i in 0..9) put(7 + i, "$i")
            put(81, "+"); put(69, "-"); for (i in 1..12) put(130 + i, "F$i")
        }
        fun parse(s: String): KeyStroke? { val p = s.split('-'); val m = p.getOrNull(0)?.toIntOrNull() ?: return null; val c = p.getOrNull(1)?.toIntOrNull() ?: return null; return if (p.size == 2 && m in 0..15 && c in ALL) KeyStroke(m, c) else null }
    }
}

/** Puntos de la pantalla que el usuario marcó en cada app. Vertical y horizontal se guardan aparte. */
object Places {
    const val MOST = 9
    /** Con qué botón se va a cada uno, en orden. */
    val KEYS = listOf("A", "X", "Y", "LB", "RB", "UP", "LEFT", "RIGHT", "DOWN")
    fun get(pkg: String, wide: Boolean): List<FloatArray> = Prefs.placeLine(pkg, wide)?.split(';')?.mapNotNull { p -> p.split(',').mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 2 && it.all { v -> v in 0f..1f } }?.toFloatArray() }?.take(MOST).orEmpty()
    fun set(pkg: String, wide: Boolean, l: List<FloatArray>) = Prefs.setPlaceLine(pkg, wide, l.joinToString(";") { "%.4f,%.4f".format(java.util.Locale.US, it[0], it[1]) })
    /** Regresa qué número le tocó, o 0 si ya no caben. */
    fun add(pkg: String, wide: Boolean, x: Float, y: Float): Int { val l = get(pkg, wide); if (l.size >= MOST) return 0; set(pkg, wide, l + floatArrayOf(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))); return l.size + 1 }
    fun remove(pkg: String, wide: Boolean, i: Int) = set(pkg, wide, get(pkg, wide).filterIndexed { n, _ -> n != i })
    fun clear(pkg: String) { Prefs.setPlaceLine(pkg, true, null); Prefs.setPlaceLine(pkg, false, null) }
}

/** Una ventana de un acomodo: su app y sus orillas, en fracciones del espacio libre. */
class WinSpot(val pkg: String, val l: Float, val t: Float, val r: Float, val b: Float)
class Layout(val id: Int, val name: String, val wins: List<WinSpot>)

/** Acomodos de ventanas. La primera ventana de la lista es la que queda encima. */
object Layouts {
    const val MOST = 12
    val all: List<Layout> get() = Prefs.layoutIds.mapNotNull { it.toIntOrNull()?.let(::get) }
    fun get(id: Int): Layout? {
        val p = Prefs.layoutLine(id)?.split('|', limit = 2)?.takeIf { it.size == 2 } ?: return null
        val w = p[1].split(';').mapNotNull { x -> val q = x.split(','); val f = q.drop(1).mapNotNull { it.toFloatOrNull() }; if (q[0].isEmpty() || f.size != 4 || f[2] <= f[0] || f[3] <= f[1]) null else WinSpot(q[0], f[0], f[1], f[2], f[3]) }
        return if (w.isEmpty()) null else Layout(id, p[0].ifEmpty { "Acomodo $id" }, w)
    }
    private fun write(l: Layout) { Prefs.setLayoutLine(l.id, Profiles.clean(l.name) + "|" + l.wins.joinToString(";") { "${it.pkg},%.4f,%.4f,%.4f,%.4f".format(java.util.Locale.US, it.l, it.t, it.r, it.b) }); val i = "${l.id}"; if (i !in Prefs.layoutIds) Prefs.layoutIds = Prefs.layoutIds + i }
    fun add(w: List<WinSpot>): Layout { val id = (Prefs.layoutIds.mapNotNull { it.toIntOrNull() }.maxOrNull() ?: 0) + 1; return Layout(id, "Acomodo $id", w).also { write(it) } }
    fun rename(id: Int, name: String) { get(id)?.let { write(Layout(id, name, it.wins)) } }
    fun replace(id: Int, w: List<WinSpot>) { get(id)?.let { write(Layout(id, it.name, w)) } }
    fun delete(id: Int) { Prefs.layoutIds = Prefs.layoutIds - "$id"; Prefs.setLayoutLine(id, null) }
}

/**
 * Botones cambiados dentro de un juego que acepta mando: cuál hace de cuál y cuáles se repiten solos. Con [layer], mientras se
 * deja ese botón los demás hacen lo de [up]. Con [deep], un gatillo hace una cosa apenas se toca y otra al llegar al fondo.
 */
class Swap(val to: Map<String, String> = emptyMap(), val turbo: Set<String> = emptySet(), val sticks: Boolean = false, val flipY: Boolean = false, val rate: Int = 14, val layer: String = "", val up: Map<String, String> = emptyMap(), val deep: Map<String, String> = emptyMap(), val deepOnly: Boolean = false, val deepAt: Float = 0.85f) {
    private val hasLayer get() = layer.isNotEmpty() && up.isNotEmpty()
    val empty get() = to.isEmpty() && turbo.isEmpty() && !sticks && !flipY && !hasLayer && deep.isEmpty()
    val line get() = if (empty && layer.isEmpty()) "" else (to.map { "${it.key}>${it.value}" } + turbo.map { "$it*" } + (if (sticks) listOf("sticks") else emptyList()) + (if (flipY) listOf("flip") else emptyList()) + (if (layer.isNotEmpty()) listOf("layer=$layer") else emptyList()) + up.map { "^${it.key}>${it.value}" } + deep.map { "!${it.key}>${it.value}" } + (if (deepOnly) listOf("solo") else emptyList()) + "at=%.2f".format(java.util.Locale.US, deepAt) + "rate=$rate").joinToString(";")
    fun with(to: Map<String, String> = this.to, turbo: Set<String> = this.turbo, sticks: Boolean = this.sticks, flipY: Boolean = this.flipY, rate: Int = this.rate, layer: String = this.layer, up: Map<String, String> = this.up, deep: Map<String, String> = this.deep, deepOnly: Boolean = this.deepOnly, deepAt: Float = this.deepAt) = Swap(to.filter { it.key != it.value }, turbo, sticks, flipY, rate, layer, up.filter { it.key != layer }, deep, deepOnly, deepAt)
    private fun at(n: String?): Int = if (n == null) -1 else ORDER.indexOf(n)
    /** Para el puente: a qué número va cada botón, -1 si a ninguno. */
    fun table() = IntArray(ORDER.size) { i -> val n = ORDER[i]; val t = to[n]; if (n.isEmpty() || t == null) i else at(t) }
    fun packed() = table() + turboMask() + ((if (sticks) 1 else 0) or (if (flipY) 2 else 0)) + (500 / rate) + (if (hasLayer) at(layer) else -1) + IntArray(ORDER.size) { i -> val t = up[ORDER[i]]; if (ORDER[i].isEmpty() || t == null) -2 else at(t) } + at(deep["LT"]) + at(deep["RT"]) + (if (deepOnly) 1 else 0) + (deepAt * 100).toInt()
    fun turboMask() = turbo.fold(0) { m, n -> val i = ORDER.indexOf(n); if (i < 0) m else m or (1 shl i) }
    companion object {
        const val NOTHING = "NADA"
        /** Orden en que Linux numera los botones de un control, y luego la cruceta. */
        val ORDER = listOf("A", "B", "", "X", "Y", "", "LB", "RB", "LT", "RT", "SELECT", "START", "MODE", "L3", "R3", "UP", "DOWN", "LEFT", "RIGHT")
        val KEYS = listOf("A", "B", "X", "Y", "LB", "RB", "LT", "RT", "L3", "R3", "SELECT", "START", "UP", "DOWN", "LEFT", "RIGHT")
        fun parse(s: String?): Swap? {
            if (s.isNullOrEmpty()) return null
            val to = LinkedHashMap<String, String>(); val up = LinkedHashMap<String, String>(); val deep = LinkedHashMap<String, String>(); val turbo = LinkedHashSet<String>(); var sticks = false; var flip = false; var rate = 14; var layer = ""; var only = false; var at = 0.85f
            for (p in s.split(';')) when {
                p == "sticks" -> sticks = true
                p == "flip" -> flip = true
                p == "solo" -> only = true
                p.startsWith("rate=") -> rate = (p.substring(5).toIntOrNull() ?: 14).coerceIn(4, 25)
                p.startsWith("at=") -> at = (p.substring(3).toFloatOrNull()?.takeIf { it.isFinite() } ?: 0.85f).coerceIn(0.4f, 0.98f)
                p.startsWith("layer=") -> p.substring(6).let { if (it in KEYS) layer = it }
                p.endsWith("*") -> p.dropLast(1).let { if (it in KEYS) turbo.add(it) }
                else -> { val m = if (p.startsWith("^")) up else if (p.startsWith("!")) deep else to; val q = p.trimStart('^', '!').split('>'); if (q.size == 2 && q[0] in KEYS && (q[1] in KEYS || q[1] == NOTHING && m !== deep) && (m !== deep || q[0] == "LT" || q[0] == "RT")) m[q[0]] = q[1] }
            }
            return Swap(to, turbo, sticks, flip, rate, layer, up, deep, only, at).takeIf { it.line.isNotEmpty() }
        }
        fun of(pkg: String): Swap? = if (Prefs.swaps) parse(Prefs.swapLine(pkg))?.takeIf { !it.empty } else null
    }
}
