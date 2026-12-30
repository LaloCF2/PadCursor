package com.lalocf.padcursor.core

import java.util.Calendar

/** Qué hace la luz al presionar un botón. */
enum class GlowTap(val title: String) { OFF("Nada"), FLASH("Brilla más"), BLINK("Se apaga y regresa"), DARK("Está apagada y alumbra") }
/** Con cuáles botones. */
enum class GlowKeys(val title: String) { ALL("Todos"), NOTES("Cruceta y letras"), TRIGGERS("Gatillos"), SHOTS("Gatillo derecho") }
enum class GlowHue(val title: String) { OWN("El de la luz"), KEY("Uno por botón"), NEXT("Va cambiando") }
/** Cómo sigue la música. */
enum class GlowBeat(val title: String) { OFF("No"), PULSE("Brilla en cada golpe"), COLORS("Cambia de color"), LEVEL("Sube y baja"), SPLIT("Graves y agudos") }
/** De dónde toma el color. */
enum class GlowScreen(val title: String) { OFF("No"), FILM("En videos"), ON("Siempre") }

/** Una forma completa de comportarse la luz: se usa en general o en una sola app. */
data class Show(val tap: GlowTap = GlowTap.OFF, val keys: GlowKeys = GlowKeys.ALL, val hue: GlowHue = GlowHue.OWN, val ms: Int = 260, val burst: Boolean = true,
    val beat: GlowBeat = GlowBeat.OFF, val bpm: Int = 0, val screen: GlowScreen = GlowScreen.OFF) {
    val line get() = "${tap.name}|${keys.name}|${hue.name}|$ms|${if (burst) 1 else 0}|${beat.name}|$bpm|${screen.name}"
    val idle get() = tap == GlowTap.OFF && beat == GlowBeat.OFF && screen == GlowScreen.OFF
    fun takes(n: String) = when (keys) { GlowKeys.ALL -> n != "MODE" && n != "SELECT" && n != "START"; GlowKeys.NOTES -> n in NOTES; GlowKeys.TRIGGERS -> n == "LT" || n == "RT"; GlowKeys.SHOTS -> n == "RT" }
    companion object {
        private val NOTES = setOf("LEFT", "DOWN", "UP", "RIGHT", "A", "B", "X", "Y")
        private inline fun <reified T : Enum<T>> of(s: String?, d: T) = enumValues<T>().firstOrNull { it.name == s } ?: d
        fun parse(s: String?): Show? {
            val p = s?.split('|') ?: return null; if (p.size < 8) return null
            return Show(of(p[0], GlowTap.OFF), of(p[1], GlowKeys.ALL), of(p[2], GlowHue.OWN), p[3].toIntOrNull()?.coerceIn(80, 900) ?: 260, p[4] == "1", of(p[5], GlowBeat.OFF), p[6].toIntOrNull()?.takeIf { it in 40..300 } ?: 0, of(p[7], GlowScreen.OFF))
        }
        /** Ya armadas, para ponerlas con un toque. */
        val ready = listOf(
            Triple("Ritmo", "Cada nota que tocas prende su color.", Show(GlowTap.FLASH, GlowKeys.NOTES, GlowHue.KEY, 240)),
            Triple("Disparos", "Apagada, y alumbra con cada tiro.", Show(GlowTap.DARK, GlowKeys.SHOTS, GlowHue.OWN, 170)),
            Triple("Retroceso", "Con cada tiro se apaga y regresa.", Show(GlowTap.BLINK, GlowKeys.SHOTS, GlowHue.OWN, 200)),
            Triple("Fiesta", "Cambia de color con cada golpe de la música.", Show(beat = GlowBeat.COLORS)),
            Triple("Cine", "Toma el color del video.", Show(screen = GlowScreen.FILM)),
            Triple("Concierto", "Sigue la música y brilla con tus notas.", Show(GlowTap.FLASH, GlowKeys.NOTES, GlowHue.KEY, 240, beat = GlowBeat.PULSE)),
        )
        /** Color de cada botón: las flechas llevan los mismos que en Entrenar ritmo. */
        fun colorOf(n: String): Int = when (n) {
            "LEFT", "X", "LB" -> 0xFFB14BFF; "DOWN", "A", "LT" -> 0xFF19D3FF; "UP", "Y", "RB" -> 0xFF3BE35A; "RIGHT", "B", "RT" -> 0xFFFF3B4E; else -> 0xFFFFFFFF
        }.toInt()
    }
}

/** Modo noche del control: a cierta hora baja la luz, suaviza la vibración y calla los avisos. */
object Night {
    fun on(now: Calendar = Calendar.getInstance()): Boolean {
        if (!Prefs.night) return false
        val t = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE); val a = Prefs.nightFrom; val b = Prefs.nightTo
        return if (a == b) true else if (a < b) t in a until b else t >= a || t < b
    }
    /** Lo mismo, revisado cuando mucho cada dos segundos: se consulta en cada cambio de luz. */
    private var at = 0L; private var was = false
    val now: Boolean get() { val t = android.os.SystemClock.uptimeMillis(); if (t - at > 2000 || t < at) { at = t; was = on() }; return was }
    fun again() { at = 0L }
    val light get() = if (now) Prefs.nightLight else 1f
    val feel get() = if (now) Prefs.nightFeel else 1f
    val quiet get() = now && Prefs.nightQuiet
    fun text(m: Int) = "%d:%02d %s".format((m / 60 + 11) % 12 + 1, m % 60, if (m < 720) "a.m." else "p.m.")
}
