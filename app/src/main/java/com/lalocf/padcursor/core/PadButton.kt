package com.lalocf.padcursor.core

/** Botones del control que se pueden configurar. */
enum class PadButton(val glyph: String, val title: String, val color: Int) {
    A("A", "Botón A", 0xFF3FA65A.toInt()),
    B("B", "Botón B", 0xFFE0474C.toInt()),
    X("X", "Botón X", 0xFF2F7DE1.toInt()),
    Y("Y", "Botón Y", 0xFFE8AE1C.toInt()),
    LB("LB", "Botón LB", 0),
    RB("RB", "Botón RB", 0),
    LT("LT", "Gatillo LT", 0),
    RT("RT", "Gatillo RT", 0),
    L3("L3", "Presionar joystick izquierdo", 0),
    R3("R3", "Presionar joystick derecho", 0),
    SELECT("Ver", "Botón Ver (izquierda)", 0),
    START("Menú", "Botón Menú (derecha)", 0),
}
