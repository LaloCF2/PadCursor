package com.lalocf.padcursor.core

/** Botones que se presionan juntos para hacer algo. El último es el que lo dispara; los demás se mantienen. */
class Combo(val keys: List<String>, val bind: Bind, val game: Boolean = false) {
    val line get() = keys.joinToString("+") + "|" + (if (game) "g" else "") + "|" + bind.key
    val buttons get() = keys.mapNotNull { button(it) }
    /** Dentro de un juego solo llegan los botones: la cruceta y los gatillos son del juego. */
    val canGame get() = keys.all { k -> button(k).let { it != null && it != PadButton.LT && it != PadButton.RT } } && !bind.action.held
    fun same(o: List<String>) = keys.toSet() == o.toSet()
    companion object {
        fun button(k: String) = PadButton.values().firstOrNull { it.name == k }
        fun dir(k: String) = Dir.values().firstOrNull { it.name == k }
        fun parse(s: String): Combo? {
            val p = s.split('|', limit = 3); if (p.size < 3) return null
            val keys = p[0].split('+').filter { button(it) != null || dir(it) != null }
            return Bind.parse(p[2])?.takeIf { keys.size in 2..3 }?.let { Combo(keys, it, p[1] == "g") }
        }
        val defaults = listOf(
            "SELECT+Y|g|KEYBOARD", "SELECT+X|g|PAUSE", "SELECT+A||SCREENSHOT", "SELECT+B||LAST_APP",
            "SELECT+UP||VOL_UP", "SELECT+DOWN||VOL_DOWN", "SELECT+LEFT||PREVIOUS", "SELECT+RIGHT||NEXT",
            "SELECT+LB||LIGHT", "SELECT+RB||BATTERY", "SELECT+R3||HELP", "SELECT+L3||PROFILE",
            "START+UP||TO_TOP", "START+DOWN||TO_BOTTOM", "START+A||RIGHT_CLICK", "START+X||COPY", "START+Y||PASTE", "START+B||PAD_OFF",
        )
        /** Llegaron en la 0.5.0: a quien ya tenía sus combinaciones se le agregan solo las que no chocan. */
        val added = listOf("SELECT+LT||LENS", "SELECT+RT||CLIPS", "START+LT||WINDOW", "START+RT||GESTURE", "START+R3||PAD_VIEW")
        /** Llegaron en la 0.6.0. */
        val added6 = listOf("START+RB||TAGS", "START+LB||PLACES", "START+RIGHT||PLACE_NEXT", "START+LEFT||LAYOUTS")
    }
}
