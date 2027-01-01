package com.lalocf.padcursor.core

import android.graphics.Color

/** De qué está hecha una parte del control. */
enum class Finish(val title: String) {
    MATTE("Mate"), GLOSS("Brillante"), CLEAR("Transparente"), PEARL("Perla"), METAL("Metálico"), CHROME("Cromado"), SPARK("Brillantina"), SHIFT("Camaleón"), NEON("Neón"), MIST("Esmerilado"), SOFT("Terciopelo");
    /** Deja ver lo de adentro. */
    val see get() = this == CLEAR || this == MIST
}
/** Cómo se reparten los dos colores. El orden es el mismo que usa el dibujo en 3D. */
enum class Coat(val title: String) { SOLID("Un solo color"), DOWN("De arriba abajo"), ACROSS("De lado a lado"), SLANT("En diagonal"), HALO("Del centro afuera"), CAMO("Camuflaje"), CARBON("Fibra de carbono"), MARBLE("Mármol"), GALAXY("Galaxia"), STRIPES("Rayas"), SPLASH("Salpicado"), TOPO("Mapa"), CRACKS("Grietas con luz"), HEX("Panal"), TIGER("Tigre") }
enum class Motion(val title: String) { STILL("Quietos"), FLOW("Se mueven"), RAINBOW("Arcoíris") }
/** Las partes que se pueden pintar por separado. */
enum class Zone(val title: String) { FRONT("Frente"), BACK("Atrás"), GRIP("Agarres"), TRIGGERS("Gatillos"), BUTTONS("Botones"), STICKS("Joysticks y cruceta") }

/** Algo pegado en el control. Las medidas van en el dibujo de 400 por 290 que ocupa el control entero. */
data class Sticker(val kind: Char, val value: String, val back: Boolean = false, val x: Float = 200f, val y: Float = 150f, val size: Float = 70f, val turn: Float = 0f, val color: Int = -1, val edge: Boolean = true, val flip: Boolean = false) {
    val line get() = listOf(kind.toString() + if (back) "b" else "f", android.util.Base64.encodeToString(value.toByteArray(), FLAGS), "%.1f".format(java.util.Locale.US, x), "%.1f".format(java.util.Locale.US, y), "%.1f".format(java.util.Locale.US, size), "%.1f".format(java.util.Locale.US, turn), "%08x".format(color), (if (edge) 1 else 0) + (if (flip) 2 else 0)).joinToString(",")
    companion object {
        private const val FLAGS = android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING
        const val ICON = 'i'; const val TEXT = 't'; const val PHOTO = 'p'; const val MOST = 24
        fun of(s: String): Sticker? = runCatching { val p = s.split(','); val k = p[7].toInt(); Sticker(p[0][0], String(android.util.Base64.decode(p[1], FLAGS)), p[0][1] == 'b', p[2].toFloat(), p[3].toFloat(), p[4].toFloat().coerceIn(8f, 400f), p[5].toFloat(), p[6].toLong(16).toInt(), k and 1 != 0, k and 2 != 0) }.getOrNull()
    }
}

/** Cómo se ve el control dibujado: colores, dibujo y acabado por parte, y lo que lleva pegado. Es solo el dibujo, no cambia nada del mando. */
data class PadSkin(val colors: List<Int>, val finish: List<Finish>, val inked: Boolean = true, val second: List<Int> = colors, val coats: List<Coat> = List(6) { Coat.SOLID }, val motion: Motion = Motion.STILL, val art: List<Sticker> = emptyList()) {
    fun color(z: Zone) = colors[z.ordinal]
    fun second(z: Zone) = second[z.ordinal]
    fun coat(z: Zone) = coats[z.ordinal]
    fun finish(z: Zone) = finish[z.ordinal]
    private fun <T> List<T>.put(z: Zone, v: T) = toMutableList().also { it[z.ordinal] = v }
    fun with(z: Zone, c: Int = color(z), f: Finish = finish(z), b: Int = second(z), k: Coat = coat(z)) = copy(colors = colors.put(z, c), finish = finish.put(z, f), second = second.put(z, b), coats = coats.put(z, k))
    /** Usa el segundo color en esa parte. */
    fun two(z: Zone) = z.ordinal < 4 && (coat(z) != Coat.SOLID || finish(z) == Finish.SHIFT)
    val clear get() = finish.subList(0, 4).any { it.see }
    /** Los mismos colores, sin contar lo pegado. */
    fun same(o: PadSkin) = copy(art = emptyList()) == o.copy(art = emptyList())
    val line get() = Zone.values().joinToString(";") { "%06x,%s,%06x,%s".format(color(it) and 0xFFFFFF, finish(it).name, second(it) and 0xFFFFFF, coat(it).name) } + ";" + (if (inked) 1 else 0) + ";" + motion.name + ";" + art.joinToString("|") { it.line }

    companion object {
        private var lastLine: String? = null; private var last: PadSkin? = null
        fun parse(s: String?): PadSkin? {
            if (s == null) return null; synchronized(this) { if (s == lastLine) return last }
            val p = s.split(';'); if (p.size < 7) return null
            val r = runCatching { val q = (0..5).map { p[it].split(',') }; fun c(v: String) = v.toInt(16) or 0xFF000000.toInt()
                PadSkin(q.map { c(it[0]) }, q.map { l -> Finish.values().first { it.name == l[1] } }, p[6] != "0", q.map { c(it.getOrNull(2) ?: it[0]) }, q.map { l -> Coat.values().firstOrNull { it.name == l.getOrNull(3) } ?: Coat.SOLID }, Motion.values().firstOrNull { it.name == p.getOrNull(7) } ?: Motion.STILL, p.getOrNull(8).orEmpty().split('|').mapNotNull { if (it.isEmpty()) null else Sticker.of(it) }.take(Sticker.MOST)) }.getOrNull()
            synchronized(this) { lastLine = s; last = r }; return r
        }
        private fun of(s: String, f: Finish, grip: Finish = if (f == Finish.CLEAR) f else Finish.MATTE, back: Finish = f, trig: Finish = f) = PadSkin(s.split(' ').map { Color.parseColor("#$it") }, listOf(f, back, grip, trig, if (f == Finish.METAL) Finish.METAL else Finish.GLOSS, Finish.MATTE))
        /** Dos colores repartidos en toda la carcasa; botones y joysticks aparte. */
        private fun two(a: String, b: String, c: Coat, f: Finish, keys: String, sticks: String, m: Motion = Motion.STILL, trig: Coat = c): PadSkin { fun h(s: String) = Color.parseColor("#$s")
            return PadSkin(List(4) { h(a) } + h(keys) + h(sticks), List(4) { f } + Finish.GLOSS + Finish.MATTE, true, List(4) { h(b) } + h(keys) + h(sticks), List(3) { c } + trig + Coat.SOLID + Coat.SOLID, m) }
        /** Hechos de antemano: frente, atrás, agarres, gatillos, botones y joysticks. */
        val families: List<Pair<String, List<Pair<String, PadSkin>>>> = listOf(
            "Lisos" to listOf("Noche" to of("2b3a86 1e2960 161d48 3f50a8 e3e8ff 5b6bba", Finish.GLOSS), "Nieve" to of("f4f6fc e2e7f4 ccd4e8 e9edf8 2a3160 3a4170", Finish.GLOSS), "Carbón" to of("23262f 1a1c23 121318 2e323d e8eaf0 3a3f4c", Finish.MATTE), "Retro" to of("cfcbc4 bdb8b0 8d8894 a9a4b4 8a3b8f 4a4652", Finish.MATTE), "Chicle" to of("ff9ecb 8fd3ff ff9ecb 8fd3ff fff8c4 7a5cc8", Finish.GLOSS), "Perla" to of("ead9ff cfe6ff b9c4ea ead9ff 343c80 444e8c", Finish.PEARL), "Aurora" to of("1f6f78 2a3f8f 17204a 2a8f8a eafffb 24306e", Finish.PEARL), "Terciopelo" to of("8a1f3a 6d1830 541224 a02848 ffe3ea 3a0d1a", Finish.SOFT, Finish.SOFT), "Musgo" to of("3f5c34 32492a 263820 4c6e40 f3ffe6 1d2a18", Finish.SOFT, Finish.SOFT)),
            "Transparentes" to listOf("Cristal" to of("dfe9f5 dfe9f5 dfe9f5 dfe9f5 f4f6ff 2a3160", Finish.CLEAR), "Uva" to of("7a3cf0 7a3cf0 7a3cf0 6a30d8 f4f0ff 2c1a52", Finish.CLEAR), "Mar" to of("19b8d8 19b8d8 19b8d8 1298b8 f0fcff 0d3a4c", Finish.CLEAR), "Lima" to of("7ed321 7ed321 7ed321 62b010 f6ffe8 26401a", Finish.CLEAR), "Humo" to of("3c414f 3c414f 3c414f 2e323e eef0f6 15171d", Finish.CLEAR), "Fresa" to of("ff4d6d ff4d6d ff4d6d e03555 fff0f3 4c1220", Finish.CLEAR), "Paleta" to two("35c2ff", "ff5ca8", Coat.DOWN, Finish.CLEAR, "fff6fb", "3a2a66"), "Mango" to two("ffd02e", "ff4d6d", Coat.SLANT, Finish.CLEAR, "fffaf0", "5a2030"), "Hielo" to of("bfe6ff a8d8f8 a8d8f8 d4f0ff ffffff 3a5a86", Finish.MIST, Finish.MIST), "Gomita" to two("35ffb0", "7a3cf0", Coat.DOWN, Finish.MIST, "f4fff9", "2c1a52"), "Mitad y mitad" to of("35c2ff 17204a 17204a 35c2ff ffffff 26306a", Finish.CLEAR, Finish.MATTE, Finish.MATTE), "Ventana" to of("ff8a1f 23262f 15171d ff8a1f ffffff 2b2f3a", Finish.CLEAR, Finish.MATTE, Finish.MATTE), "Espalda de cristal" to of("f4f6fc 8fb4ff 8fb4ff f4f6fc 2a3160 3a4170", Finish.GLOSS, Finish.CLEAR, Finish.CLEAR)),
            "Degradados" to listOf("Atardecer" to two("ff8a1f", "7a1f8a", Coat.DOWN, Finish.GLOSS, "fff2d8", "3a1550"), "Océano" to two("2fe0d0", "17308a", Coat.DOWN, Finish.GLOSS, "eafffb", "12205a"), "Algodón" to two("8fd3ff", "ff9ecb", Coat.ACROSS, Finish.PEARL, "ffffff", "6a5cc8"), "Tuna" to two("ff3d68", "35c759", Coat.SLANT, Finish.GLOSS, "fff8e8", "1d4a2a"), "Brasa" to two("ffd02e", "c01f1f", Coat.HALO, Finish.GLOSS, "fff6d8", "4a1010"), "Medianoche" to two("35c2ff", "0d1030", Coat.HALO, Finish.MATTE, "dff4ff", "20285c")),
            "Con dibujo" to listOf("Selva" to two("4a5a3a", "8a9a6a", Coat.CAMO, Finish.MATTE, "e8ecd8", "23291c"), "Desierto" to two("b89a6a", "e0cba0", Coat.CAMO, Finish.MATTE, "4a3a22", "5a4a30"), "Invierno" to two("b8c4d4", "f4f6fc", Coat.CAMO, Finish.MATTE, "2a3448", "48566e"), "Fibra de carbono" to two("15171d", "5a6070", Coat.CARBON, Finish.GLOSS, "e8eaf0", "2b2f3a"), "Mármol" to two("f4f6fc", "3a4150", Coat.MARBLE, Finish.GLOSS, "2a3040", "4a5264"), "Mármol negro" to two("14151c", "e0b050", Coat.MARBLE, Finish.GLOSS, "e0b050", "23252e"), "Galaxia" to two("150f33", "a04bff", Coat.GALAXY, Finish.GLOSS, "efe6ff", "2a1f52"), "Nebulosa" to two("0d1a33", "2fb6ff", Coat.GALAXY, Finish.GLOSS, "e6f6ff", "1f2f52"), "Caramelo" to two("f4f6fc", "ff3a4a", Coat.STRIPES, Finish.GLOSS, "ff3a4a", "c8ccd8"), "Pintura" to two("23262f", "b6e21e", Coat.SPLASH, Finish.MATTE, "b6e21e", "3a3f4c"), "Mapa" to two("17204a", "35c2ff", Coat.TOPO, Finish.MATTE, "35c2ff", "26306a"), "Magma" to two("15151a", "ff5a1f", Coat.CRACKS, Finish.MATTE, "ff8a1f", "2a2022"), "Panal" to two("1b1e28", "ffb020", Coat.HEX, Finish.GLOSS, "ffb020", "2b2f3a"), "Tigre" to two("ff8a1f", "15151a", Coat.TIGER, Finish.GLOSS, "fff4e6", "23222a"), "Tigre blanco" to two("f4f6fc", "2b2f3a", Coat.TIGER, Finish.GLOSS, "2b2f3a", "6a7284")),
            "Especiales" to listOf("Cromo" to of("c9cfde c9cfde c9cfde c9cfde 2a3040 3a4150", Finish.CHROME, Finish.CHROME), "Cromo dorado" to of("e0a930 e0a930 e0a930 e0a930 2a2010 3a2f18", Finish.CHROME, Finish.CHROME), "Cromo azul" to of("2fb6ff 2fb6ff 2fb6ff 2fb6ff f0faff 173a5a", Finish.CHROME, Finish.CHROME), "Cobre" to of("e07a3a 23262f 15171d e07a3a f6f2ee 2b2f3a", Finish.METAL, back = Finish.MATTE), "Acero" to of("aeb8c8 7c8698 23262f aeb8c8 eef2f8 3a4150", Finish.METAL), "Oro negro" to of("1b1b20 1b1b20 101014 e0a930 e0a930 2a2a30", Finish.GLOSS, trig = Finish.METAL), "Lava" to of("15151a 15151a 0d0d10 ff5a1f ff5a1f ff8a1f", Finish.MATTE, trig = Finish.CLEAR), "Camaleón" to two("7a3cf0", "19e8b8", Coat.SOLID, Finish.SHIFT, "f0e8ff", "2a1f52"), "Escarabajo" to two("1f8a4a", "ffb020", Coat.SOLID, Finish.SHIFT, "f6ffe8", "173a24"), "Brillantina rosa" to of("ff5ca8 ff5ca8 ff5ca8 ff8ac4 ffffff 7a2a52", Finish.SPARK, Finish.SPARK), "Brillantina negra" to of("1b1e28 1b1e28 1b1e28 2b2f3a e8eaf0 2b2f3a", Finish.SPARK, Finish.SPARK), "Neón verde" to of("35ff7a 15171d 15171d 35ff7a 15171d 2b2f3a", Finish.NEON, back = Finish.MATTE), "Neón rosa" to of("ff3dc0 15171d 15171d ff3dc0 15171d 2b2f3a", Finish.NEON, back = Finish.MATTE)),
            "Que se mueven" to listOf("Arcoíris" to two("ff3a4a", "ffd02e", Coat.ACROSS, Finish.GLOSS, "ffffff", "2b2f3a", Motion.RAINBOW), "Marea" to two("2fe0d0", "2b3a86", Coat.DOWN, Finish.PEARL, "eafffb", "1a2458", Motion.FLOW), "Magma vivo" to two("15151a", "ff5a1f", Coat.CRACKS, Finish.MATTE, "ff8a1f", "2a2022", Motion.FLOW), "Panal vivo" to two("10131f", "35c2ff", Coat.HEX, Finish.GLOSS, "35c2ff", "26306a", Motion.FLOW), "Espacio" to two("0d0f28", "ff4bb8", Coat.GALAXY, Finish.GLOSS, "ffe6f6", "2a1f52", Motion.FLOW), "Cristal arcoíris" to two("ff3a4a", "35c2ff", Coat.SLANT, Finish.CLEAR, "ffffff", "2b2f3a", Motion.RAINBOW), "Neón arcoíris" to two("ff2a5a", "ff2a5a", Coat.SOLID, Finish.NEON, "15171d", "2b2f3a", Motion.RAINBOW)))
        val ready: List<Pair<String, PadSkin>> = families.flatMap { it.second }
        val now: PadSkin get() = parse(Prefs.skin) ?: ready[0].second
        /** Los diseños que ha guardado el usuario: nombre y colores. */
        var mine: List<Pair<String, PadSkin>>
            get() = Prefs.words("misDisenos").split('\n').mapNotNull { l -> val i = l.indexOf('\t'); if (i < 1) null else parse(l.substring(i + 1))?.let { l.take(i) to it } }
            set(v) { Prefs.setWords("misDisenos", v.take(30).joinToString("\n") { it.first.replace('\t', ' ').replace('\n', ' ') + "\t" + it.second.line }) }
    }
}
