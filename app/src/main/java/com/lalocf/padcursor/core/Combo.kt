package com.lalocf.padcursor.core

/**
 * Botones que se presionan juntos para hacer algo. El último es el que lo dispara; los demás se mantienen.
 * Con [time] (milisegundos) hay que sostenerlos todo ese rato, y entonces también sirve un solo botón.
 */
class Combo(val keys: List<String>, val bind: Bind, val game: Boolean = false, val time: Int = 0) {
    val line get() = keys.joinToString("+") + "|" + (if (game) "g" else "") + (if (time > 0) "t$time" else "") + "|" + bind.key
    val buttons get() = keys.mapNotNull { button(it) }
    /** Dentro de un juego solo llegan los botones: la cruceta y los gatillos son del juego. */
    val canGame get() = keys.all { k -> button(k).let { it != null && it != PadButton.LT && it != PadButton.RT } } && !bind.action.held
    fun same(o: List<String>) = keys.toSet() == o.toSet()
    /** El mismo botón puede hacer una cosa al instante y otra al sostenerlo. */
    fun same(o: Combo) = same(o.keys) && (time > 0) == (o.time > 0)
    val timeText get() = if (time <= 0) "" else if (time % 1000 == 0) "${time / 1000} s" else "%.1f s".format(time / 1000f)
    companion object {
        fun button(k: String) = PadButton.values().firstOrNull { it.name == k }
        fun dir(k: String) = Dir.values().firstOrNull { it.name == k }
        private val TIME = Regex("t(\\d{2,5})")
        fun parse(s: String): Combo? {
            val p = s.split('|', limit = 3); if (p.size < 3) return null
            val keys = p[0].split('+').filter { button(it) != null || dir(it) != null }; val t = TIME.find(p[1])?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(300, 15_000) ?: 0
            return Bind.parse(p[2])?.takeIf { keys.size in (if (t > 0) 1 else 2)..3 }?.let { Combo(keys, it, p[1].startsWith("g"), t) }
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
        /** Llegaron en la 0.7.0. */
        val added7 = listOf("MODE|gt5000|PAD_OFF", "LT+UP||VOL_UP", "LT+DOWN||VOL_DOWN", "START+L3|g|GAME_PANEL")

        /** Atajos listos para ponerse con un toque. */
        val ready = listOf(
            "Volumen y música" to listOf("LT+UP||VOL_UP", "LT+DOWN||VOL_DOWN", "LT+Y||VOL_UP", "LT+X||VOL_DOWN", "LT+B||MUTE", "RT+A||PLAY_PAUSE", "RT+LEFT||PREVIOUS", "RT+RIGHT||NEXT", "RT+LB||REWIND", "RT+RB||FORWARD", "LB+RB||PLAY_PAUSE"),
            "Tu control" to listOf("MODE|gt5000|PAD_OFF", "MODE|gt3000|PAD_OFF", "LB+RB+START|t1500|PAD_OFF", "RT+UP||LIGHT_UP", "RT+DOWN||LIGHT_DOWN", "RT+L3||LIGHT", "RT+SELECT||BATTERY", "LT+RT|t1000|PAUSE", "L3+R3|g|PAUSE", "L3|t1200|GYRO_ON"),
            "Escribir" to listOf("L3|t700|COPY_ANY", "LT+A||COPY_ANY", "RT+A||PASTE", "RB|t700|CLIPS", "Y|t700|SELECT_ALL"),
            "Apps y ventanas" to listOf("LT+LEFT||LAST_APP", "LT+RIGHT||SWITCHER", "B|t1000|HOME", "B|t2500|CLOSE_APP", "LT+LB||RECENTS", "LT+RB||QUICK_SETTINGS", "RT+START||LAYOUTS", "RB|t1200|ALL_APPS", "Y|t1000|ASSIST"),
            "Pantalla" to listOf("LT+START||SCREENSHOT", "SHARE|t1000|SCREENSHOT", "LB+UP||BRIGHT_UP", "LB+DOWN||BRIGHT_DOWN", "RT+Y||ZOOM_IN", "RT+X||ZOOM_OUT", "LT+L3||LENS", "SELECT|t2000|LOCK", "LT+SELECT||NEXT_DISPLAY", "R3|t1000|FLASHLIGHT"),
        )
    }
}
