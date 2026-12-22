package com.lalocf.padcursor.core

import android.view.InputDevice

enum class Glyphs { XBOX, PLAY, NINTENDO }

/** Cada familia de mandos: cómo se llaman sus botones, cómo se dibuja y qué trae. */
enum class PadKind(val title: String, val glyphs: Glyphs, val evenSticks: Boolean, val pad: Boolean = false) {
    XBOX("Xbox", Glyphs.XBOX, false),
    PS3("PlayStation 3", Glyphs.PLAY, true),
    PS4("PlayStation 4", Glyphs.PLAY, true, true),
    PS5("PlayStation 5", Glyphs.PLAY, true, true),
    SWITCH("Nintendo Switch", Glyphs.NINTENDO, false),
    STADIA("Stadia", Glyphs.XBOX, true),
    GENERIC("Genérico", Glyphs.XBOX, false);

    /** Texto del botón. Los símbolos de PlayStation se dibujan aparte. */
    fun label(b: PadButton): String = when (glyphs) {
        Glyphs.XBOX -> when (b) {
            PadButton.SELECT -> if (this == XBOX) "Ver" else "Select"; PadButton.START -> if (this == XBOX) "Menú" else "Start"
            PadButton.MODE -> if (this == XBOX) "Guía" else "Home"; PadButton.SHARE -> "Captura"; PadButton.PAD -> "Pad"; else -> b.name
        }
        Glyphs.PLAY -> when (b) {
            PadButton.A -> "Cruz"; PadButton.B -> "Círculo"; PadButton.X -> "Cuadrado"; PadButton.Y -> "Triángulo"
            PadButton.LB -> "L1"; PadButton.RB -> "R1"; PadButton.LT -> "L2"; PadButton.RT -> "R2"; PadButton.L3 -> "L3"; PadButton.R3 -> "R3"
            PadButton.SELECT -> when (this) { PS3 -> "Select"; PS5 -> "Create"; else -> "Share" }
            PadButton.START -> if (this == PS3) "Start" else "Options"
            PadButton.MODE -> "PS"; PadButton.SHARE -> "Micro"; PadButton.PAD -> "Pad"
        }
        // Android manda cada letra de Nintendo según su letra, no según su lugar.
        Glyphs.NINTENDO -> when (b) {
            PadButton.LB -> "L"; PadButton.RB -> "R"; PadButton.LT -> "ZL"; PadButton.RT -> "ZR"; PadButton.SELECT -> "−"; PadButton.START -> "+"
            PadButton.MODE -> "Home"; PadButton.SHARE -> "Captura"; PadButton.PAD -> "Pad"; else -> b.name
        }
    }

    /** Texto corto para las pistas pequeñas. */
    fun tag(b: PadButton): String = when (val l = label(b)) { "Options" -> "OPT"; "Share" -> "SHR"; "Create" -> "CRE"; "Select" -> "SEL"; "Start" -> "STA"; "Captura" -> "CAP"; "Micro" -> "MIC"; "Home" -> "HOM"; else -> l }
    /** Nombre completo para listas y avisos: "Botón A", "Cruz", "L1"... */
    fun name(b: PadButton): String = if (b.face && glyphs != Glyphs.PLAY) "Botón ${label(b)}" else label(b)
    /** Los dos botones que pausan y siguen. */
    val pauseCombo get() = "${label(PadButton.START)} + ${label(PadButton.SELECT)}"

    fun color(b: PadButton): Int = when {
        !b.face -> 0
        glyphs == Glyphs.XBOX -> when (b) { PadButton.A -> 0xFF3FA65A; PadButton.B -> 0xFFE0474C; PadButton.X -> 0xFF2F7DE1; else -> 0xFFE8AE1C }.toInt()
        glyphs == Glyphs.PLAY -> when (b) { PadButton.A -> 0xFF7FA6F2; PadButton.B -> 0xFFF0676B; PadButton.X -> 0xFFE38FC9; else -> 0xFF4FC6A6 }.toInt()
        else -> 0xFFE9ECF5.toInt()
    }

    fun has(b: PadButton) = when (b) { PadButton.PAD -> pad; PadButton.SHARE -> this == XBOX || this == SWITCH || this == STADIA; else -> true }

    companion object {
        fun detect(d: InputDevice?): PadKind {
            d ?: return XBOX
            val n = d.name.lowercase()
            return when (d.vendorId) {
                0x054c -> when (d.productId) { 0x0268 -> PS3; 0x05c4, 0x09cc, 0x0ba0 -> PS4; 0x0ce6, 0x0df2 -> PS5; else -> if ("3" in n) PS3 else PS4 }
                0x045e -> XBOX
                0x057e -> SWITCH
                0x18d1 -> STADIA
                else -> when {
                    "dualsense" in n || "ps5" in n -> PS5
                    "dualshock 4" in n || "ps4" in n || n == "wireless controller" -> PS4
                    "playstation(r)3" in n || "ps3" in n || "sixaxis" in n || "dualshock" in n -> PS3
                    "xbox" in n || "x-box" in n || "xinput" in n -> XBOX
                    "switch" in n || "joy-con" in n || "pro controller" in n -> SWITCH
                    else -> GENERIC
                }
            }
        }
    }
}
