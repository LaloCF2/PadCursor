package com.lalocf.padcursor.core

import com.lalocf.padcursor.R

enum class ActionGroup(val title: String) {
    MOUSE("Mouse"), WRITE("Escribir"), SYSTEM("Navegar"), MEDIA("Sonido"), PAD("PadCursor")
}

/** Todo lo que puede hacer un botón. */
enum class PadAction(val title: String, val icon: Int, val group: ActionGroup) {
    CLICK("Clic (mantén para arrastrar)", R.drawable.ic_click, ActionGroup.MOUSE),
    LONG_PRESS("Clic largo", R.drawable.ic_long_press, ActionGroup.MOUSE),
    RIGHT_CLICK("Clic derecho", R.drawable.ic_mouse_right, ActionGroup.MOUSE),
    DOUBLE_CLICK("Doble clic", R.drawable.ic_double_click, ActionGroup.MOUSE),
    SLOW("Cursor lento (mantén)", R.drawable.ic_slow, ActionGroup.MOUSE),
    FAST("Cursor rápido (mantén)", R.drawable.ic_fast, ActionGroup.MOUSE),
    CENTER("Cursor al centro", R.drawable.ic_center, ActionGroup.MOUSE),
    ZOOM_IN("Acercar", R.drawable.ic_zoom_in, ActionGroup.MOUSE),
    ZOOM_OUT("Alejar", R.drawable.ic_zoom_out, ActionGroup.MOUSE),
    PAGE_UP("Subir la página", R.drawable.ic_page_up, ActionGroup.MOUSE),
    PAGE_DOWN("Bajar la página", R.drawable.ic_page_down, ActionGroup.MOUSE),
    GYRO("Apuntar inclinando (mantén)", R.drawable.ic_gyro, ActionGroup.MOUSE),

    KEYBOARD("Abrir teclado", R.drawable.ic_keyboard, ActionGroup.WRITE),
    COPY("Copiar", R.drawable.ic_copy, ActionGroup.WRITE),
    PASTE("Pegar", R.drawable.ic_paste, ActionGroup.WRITE),

    BACK("Atrás", R.drawable.ic_back, ActionGroup.SYSTEM),
    HOME("Inicio", R.drawable.ic_home, ActionGroup.SYSTEM),
    SWITCHER("Cambiar de app", R.drawable.ic_switcher, ActionGroup.SYSTEM),
    LAST_APP("Volver a la app anterior", R.drawable.ic_undo, ActionGroup.SYSTEM),
    RECENTS("Apps recientes de Android", R.drawable.ic_recents, ActionGroup.SYSTEM),
    NOTIFICATIONS("Notificaciones", R.drawable.ic_bell, ActionGroup.SYSTEM),
    QUICK_SETTINGS("Ajustes rápidos", R.drawable.ic_tune, ActionGroup.SYSTEM),
    ALL_APPS("Todas las apps", R.drawable.ic_apps, ActionGroup.SYSTEM),
    SPLIT("Pantalla dividida", R.drawable.ic_split, ActionGroup.SYSTEM),
    SCREENSHOT("Captura de pantalla", R.drawable.ic_screenshot, ActionGroup.SYSTEM),
    LOCK("Bloquear pantalla", R.drawable.ic_lock, ActionGroup.SYSTEM),
    POWER("Menú de apagado", R.drawable.ic_power, ActionGroup.SYSTEM),

    VOL_UP("Subir volumen", R.drawable.ic_vol_up, ActionGroup.MEDIA),
    VOL_DOWN("Bajar volumen", R.drawable.ic_vol_down, ActionGroup.MEDIA),
    MUTE("Silenciar", R.drawable.ic_mute, ActionGroup.MEDIA),
    PLAY_PAUSE("Reproducir o pausar", R.drawable.ic_play, ActionGroup.MEDIA),
    NEXT("Siguiente", R.drawable.ic_next, ActionGroup.MEDIA),
    PREVIOUS("Anterior", R.drawable.ic_prev, ActionGroup.MEDIA),

    WHEEL("Rueda de herramientas", R.drawable.ic_wheel, ActionGroup.PAD),
    BATTERY("Ver batería del control", R.drawable.ic_battery, ActionGroup.PAD),
    LIGHT("Cambiar color de la luz", R.drawable.ic_light, ActionGroup.PAD),
    POINTER("Cambiar de cursor", R.drawable.ic_cursor, ActionGroup.PAD),
    NEXT_DISPLAY("Pasar a otra pantalla", R.drawable.ic_screens, ActionGroup.PAD),
    PAUSE("Pausar PadCursor", R.drawable.ic_pause, ActionGroup.PAD),
    OPEN_APP("Abrir PadCursor", R.drawable.ic_gamepad, ActionGroup.PAD),
    OPEN_OTHER("Abrir una app", R.drawable.ic_app, ActionGroup.PAD),
    NONE("Nada", R.drawable.ic_none, ActionGroup.PAD);

    /** Acciones que duran mientras el botón está presionado. */
    val held get() = this == CLICK || this == SLOW || this == FAST || this == GYRO

    companion object {
        val defaults = mapOf(
            PadButton.A to CLICK, PadButton.B to BACK, PadButton.X to LONG_PRESS, PadButton.Y to KEYBOARD,
            PadButton.LB to SWITCHER, PadButton.RB to NOTIFICATIONS, PadButton.LT to SLOW, PadButton.RT to FAST,
            PadButton.L3 to DOUBLE_CLICK, PadButton.R3 to CENTER, PadButton.SELECT to HOME, PadButton.START to WHEEL,
            PadButton.MODE to HOME, PadButton.SHARE to SCREENSHOT, PadButton.PAD to CLICK,
        )
    }
}
