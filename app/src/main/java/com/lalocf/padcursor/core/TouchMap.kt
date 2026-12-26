package com.lalocf.padcursor.core

/** Qué hace un botón puesto encima de un juego táctil. */
enum class SpotKind(val title: String, val note: String, val stick: Boolean = false) {
    TAP("Tocar", "Toca mientras lo mantienes."), TURBO("Tocar seguido", "Repite toques mientras lo mantienes."),
    UP("Deslizar arriba", "Un deslizamiento corto."), DOWN("Deslizar abajo", "Un deslizamiento corto."), LEFT("Deslizar a la izquierda", "Un deslizamiento corto."), RIGHT("Deslizar a la derecha", "Un deslizamiento corto."),
    JOY("Palanca", "Sigue al joystick, como la palanca que dibujan los juegos.", true), LOOK("Mover la cámara", "Arrastra el dedo para voltear a ver.", true),
}

/** Un punto de la pantalla con el botón que lo toca. La posición y el tamaño van en fracciones, para que sirva en cualquier pantalla. */
class Spot(val key: String, var x: Float, var y: Float, var r: Float = 0.075f, var kind: SpotKind = SpotKind.TAP) {
    /** Sin la marca del segundo control. */
    val base get() = key.removePrefix(TWO)
    val second get() = key.startsWith(TWO)
    val stick get() = base == LS || base == RS
    val line get() = "$key,%.4f,%.4f,%.4f,${kind.name}".format(java.util.Locale.US, x, y, r)
    companion object {
        const val LS = "LS"; const val RS = "RS"
        /** Marca de lo que maneja el segundo control. */
        const val TWO = "2:"
        fun known(key: String) = key.removePrefix(TWO).let { k -> k == LS || k == RS || Combo.button(k) != null || Combo.dir(k) != null }
        fun parse(s: String): Spot? {
            val p = s.split(','); if (p.size != 5 || !known(p[0])) return null
            val f = p.subList(1, 4).map { it.toFloatOrNull()?.takeIf { v -> v.isFinite() } ?: return null }
            val kind = SpotKind.values().firstOrNull { it.name == p[4] } ?: return null
            if (kind.stick != (p[0].removePrefix(TWO).let { it == LS || it == RS })) return null
            return Spot(p[0], f[0].coerceIn(0f, 1f), f[1].coerceIn(0f, 1f), f[2].coerceIn(0.02f, 0.3f), kind)
        }
    }
}

/** Botones colocados sobre cada juego. Vertical y horizontal se guardan aparte. */
object TouchMaps {
    fun get(pkg: String, wide: Boolean): List<Spot> = Prefs.touchLine(pkg, wide)?.split(';')?.mapNotNull { Spot.parse(it) }?.distinctBy { it.key }.orEmpty()
    fun set(pkg: String, wide: Boolean, l: List<Spot>) = Prefs.setTouchLine(pkg, wide, l.takeIf { it.isNotEmpty() }?.joinToString(";") { it.line })
    fun has(pkg: String) = Prefs.touchLine(pkg, true) != null || Prefs.touchLine(pkg, false) != null
    fun clear(pkg: String) { Prefs.setTouchLine(pkg, true, null); Prefs.setTouchLine(pkg, false, null) }

    enum class Preset(val title: String) { LANES("4 carriles, tipo FNF"), ACTION("Palanca y 4 botones"), SWIPE("Deslizar con la cruceta"), DUO("4 carriles para dos controles") }
    fun preset(p: Preset): List<Spot> = when (p) {
        // Cada carril se toca con la cruceta o con el botón que está en ese mismo lado.
        Preset.LANES -> listOf("LEFT", "DOWN", "UP", "RIGHT").mapIndexed { i, k -> Spot(k, 0.125f + i * 0.25f, 0.5f) } + listOf("X", "A", "Y", "B").mapIndexed { i, k -> Spot(k, 0.125f + i * 0.25f, 0.74f) }
        // La mitad izquierda es del control 1 y la derecha del 2.
        Preset.DUO -> listOf("", Spot.TWO).flatMapIndexed { n, two -> listOf("LEFT", "DOWN", "UP", "RIGHT").mapIndexed { i, k -> Spot(two + k, 0.0625f + n * 0.5f + i * 0.125f, 0.5f, 0.06f) } + listOf("X", "A", "Y", "B").mapIndexed { i, k -> Spot(two + k, 0.0625f + n * 0.5f + i * 0.125f, 0.78f, 0.06f) } }
        Preset.ACTION -> listOf(Spot(Spot.LS, 0.15f, 0.72f, 0.14f, SpotKind.JOY), Spot(Spot.RS, 0.62f, 0.4f, 0.16f, SpotKind.LOOK), Spot("A", 0.87f, 0.84f), Spot("B", 0.94f, 0.64f), Spot("X", 0.79f, 0.68f), Spot("Y", 0.87f, 0.48f))
        Preset.SWIPE -> listOf(Spot("UP", 0.5f, 0.42f, 0.08f, SpotKind.UP), Spot("DOWN", 0.5f, 0.68f, 0.08f, SpotKind.DOWN), Spot("LEFT", 0.3f, 0.55f, 0.08f, SpotKind.LEFT), Spot("RIGHT", 0.7f, 0.55f, 0.08f, SpotKind.RIGHT), Spot("A", 0.5f, 0.55f))
    }
}
