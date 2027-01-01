package com.lalocf.padcursor.core

import android.graphics.Color

/** De qué está hecha una parte del control. */
enum class Finish(val title: String) { MATTE("Mate"), GLOSS("Brillante"), CLEAR("Transparente"), PEARL("Perla"), METAL("Metálico") }
/** Las partes que se pueden pintar por separado. */
enum class Zone(val title: String) { FRONT("Frente"), BACK("Atrás"), GRIP("Agarres"), TRIGGERS("Gatillos"), BUTTONS("Botones"), STICKS("Joysticks y cruceta") }

/** Cómo se ve el control dibujado: un color y un acabado por parte. Es solo el dibujo, no cambia nada del mando. */
data class PadSkin(val colors: List<Int>, val finish: List<Finish>, val inked: Boolean = true) {
    fun color(z: Zone) = colors[z.ordinal]
    fun finish(z: Zone) = finish[z.ordinal]
    fun with(z: Zone, c: Int = color(z), f: Finish = finish(z)) = copy(colors = colors.toMutableList().also { it[z.ordinal] = c }, finish = finish.toMutableList().also { it[z.ordinal] = f })
    val clear get() = Zone.values().any { it.ordinal < 4 && finish(it) == Finish.CLEAR }
    val line get() = Zone.values().joinToString(";") { "%06x,%s".format(color(it) and 0xFFFFFF, finish(it).name) } + ";" + if (inked) 1 else 0

    companion object {
        fun parse(s: String?): PadSkin? {
            val p = s?.split(';')?.takeIf { it.size >= 7 } ?: return null
            return runCatching { PadSkin((0..5).map { p[it].substringBefore(',').toInt(16) or 0xFF000000.toInt() }, (0..5).map { i -> Finish.values().first { f -> f.name == p[i].substringAfter(',') } }, p[6] != "0") }.getOrNull()
        }
        private fun of(s: String, f: Finish, grip: Finish = if (f == Finish.CLEAR) f else Finish.MATTE, back: Finish = f, trig: Finish = f) = PadSkin(s.split(' ').map { Color.parseColor("#$it") }, listOf(f, back, grip, trig, if (f == Finish.METAL) Finish.METAL else Finish.GLOSS, Finish.MATTE))
        /** Hechos de antemano: frente, atrás, agarres, gatillos, botones y joysticks. */
        val ready: List<Pair<String, PadSkin>> = listOf(
            "Noche" to of("2b3a86 1e2960 161d48 3f50a8 e3e8ff 5b6bba", Finish.GLOSS), "Nieve" to of("f4f6fc e2e7f4 ccd4e8 e9edf8 2a3160 3a4170", Finish.GLOSS), "Carbón" to of("23262f 1a1c23 121318 2e323d e8eaf0 3a3f4c", Finish.MATTE),
            "Cristal" to of("dfe9f5 dfe9f5 dfe9f5 dfe9f5 f4f6ff 2a3160", Finish.CLEAR), "Uva" to of("7a3cf0 7a3cf0 7a3cf0 6a30d8 f4f0ff 2c1a52", Finish.CLEAR), "Mar" to of("19b8d8 19b8d8 19b8d8 1298b8 f0fcff 0d3a4c", Finish.CLEAR), "Lima" to of("7ed321 7ed321 7ed321 62b010 f6ffe8 26401a", Finish.CLEAR), "Humo" to of("3c414f 3c414f 3c414f 2e323e eef0f6 15171d", Finish.CLEAR), "Fresa" to of("ff4d6d ff4d6d ff4d6d e03555 fff0f3 4c1220", Finish.CLEAR),
            "Mitad y mitad" to of("35c2ff 17204a 17204a 35c2ff ffffff 26306a", Finish.CLEAR, Finish.MATTE, Finish.MATTE), "Ventana" to of("ff8a1f 23262f 15171d ff8a1f ffffff 2b2f3a", Finish.CLEAR, Finish.MATTE, Finish.MATTE), "Espalda de cristal" to of("f4f6fc 8fb4ff 8fb4ff f4f6fc 2a3160 3a4170", Finish.GLOSS, Finish.CLEAR, Finish.CLEAR),
            "Perla" to of("ead9ff cfe6ff b9c4ea ead9ff 343c80 444e8c", Finish.PEARL), "Aurora" to of("1f6f78 2a3f8f 17204a 2a8f8a eafffb 24306e", Finish.PEARL), "Cobre" to of("e07a3a 23262f 15171d e07a3a f6f2ee 2b2f3a", Finish.METAL, back = Finish.MATTE), "Acero" to of("aeb8c8 7c8698 23262f aeb8c8 eef2f8 3a4150", Finish.METAL), "Oro negro" to of("1b1b20 1b1b20 101014 e0a930 e0a930 2a2a30", Finish.GLOSS, trig = Finish.METAL),
            "Retro" to of("cfcbc4 bdb8b0 8d8894 a9a4b4 8a3b8f 4a4652", Finish.MATTE), "Chicle" to of("ff9ecb 8fd3ff ff9ecb 8fd3ff fff8c4 7a5cc8", Finish.GLOSS), "Lava" to of("15151a 15151a 0d0d10 ff5a1f ff5a1f ff8a1f", Finish.MATTE, trig = Finish.CLEAR),
        )
        val now: PadSkin get() = parse(Prefs.skin) ?: ready[0].second
    }
}
