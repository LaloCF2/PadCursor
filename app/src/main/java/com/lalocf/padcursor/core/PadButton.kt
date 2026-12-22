package com.lalocf.padcursor.core

/** Botones del control que se pueden configurar. El nombre interno es el del Xbox; en pantalla se usa el de cada mando. */
enum class PadButton(val title: String, val face: Boolean = false) {
    A("Botón de abajo", true),
    B("Botón de la derecha", true),
    X("Botón de la izquierda", true),
    Y("Botón de arriba", true),
    LB("Superior izquierdo"),
    RB("Superior derecho"),
    LT("Gatillo izquierdo"),
    RT("Gatillo derecho"),
    L3("Presionar joystick izquierdo"),
    R3("Presionar joystick derecho"),
    SELECT("Botón pequeño izquierdo"),
    START("Botón pequeño derecho"),
    MODE("Botón central"),
    SHARE("Botón de captura"),
    PAD("Presionar el pad táctil"),
}
