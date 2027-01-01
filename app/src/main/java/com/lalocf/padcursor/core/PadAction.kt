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
    DRAG_LOCK("Arrastrar sin mantener", R.drawable.ic_drag, ActionGroup.MOUSE),
    TURBO("Clics seguidos (mantén)", R.drawable.ic_turbo, ActionGroup.MOUSE),
    AUTO_SCROLL("Bajar solo, para leer", R.drawable.ic_auto_scroll, ActionGroup.MOUSE),
    TO_TOP("Ir hasta arriba", R.drawable.ic_to_top, ActionGroup.MOUSE),
    TO_BOTTOM("Ir hasta abajo", R.drawable.ic_to_bottom, ActionGroup.MOUSE),
    GYRO("Apuntar inclinando (mantén)", R.drawable.ic_gyro, ActionGroup.MOUSE),

    GESTURE("Dibujar un gesto (mantén)", R.drawable.ic_draw, ActionGroup.MOUSE),
    LENS("Lupa sí o no", R.drawable.ic_lens, ActionGroup.MOUSE),
    TAGS("Etiquetas en los botones", R.drawable.ic_tag, ActionGroup.MOUSE),
    PLACES("Mis lugares", R.drawable.ic_place, ActionGroup.MOUSE),
    PLACE_SAVE("Guardar este lugar", R.drawable.ic_place_add, ActionGroup.MOUSE),
    PLACE_NEXT("Ir a mi siguiente lugar", R.drawable.ic_place_next, ActionGroup.MOUSE),

    KEYBOARD("Abrir teclado", R.drawable.ic_keyboard, ActionGroup.WRITE),
    COPY("Copiar", R.drawable.ic_copy, ActionGroup.WRITE),
    COPY_ANY("Copiar el texto que señalo", R.drawable.ic_copy_any, ActionGroup.WRITE),
    DICTATE("Dictar con la voz", R.drawable.ic_mic, ActionGroup.WRITE),
    PASTE("Pegar", R.drawable.ic_paste, ActionGroup.WRITE),
    CUT("Cortar", R.drawable.ic_cut, ActionGroup.WRITE),
    SELECT_ALL("Seleccionar todo", R.drawable.ic_select_all, ActionGroup.WRITE),
    CLIPS("Lo que copiaste", R.drawable.ic_clips, ActionGroup.WRITE),
    TYPE("Escribir un texto tuyo", R.drawable.ic_text, ActionGroup.WRITE),
    KEYS("Teclas de computadora", R.drawable.ic_keys, ActionGroup.WRITE),

    BACK("Atrás", R.drawable.ic_back, ActionGroup.SYSTEM),
    HOME("Inicio", R.drawable.ic_home, ActionGroup.SYSTEM),
    SWITCHER("Cambiar de app", R.drawable.ic_switcher, ActionGroup.SYSTEM),
    LAST_APP("Volver a la app anterior", R.drawable.ic_undo, ActionGroup.SYSTEM),
    RECENTS("Apps recientes de Android", R.drawable.ic_recents, ActionGroup.SYSTEM),
    NOTIFICATIONS("Notificaciones", R.drawable.ic_bell, ActionGroup.SYSTEM),
    QUICK_SETTINGS("Ajustes rápidos", R.drawable.ic_tune, ActionGroup.SYSTEM),
    ALL_APPS("Todas las apps", R.drawable.ic_apps, ActionGroup.SYSTEM),
    WINDOW("Mover la ventana (mantén)", R.drawable.ic_window, ActionGroup.SYSTEM),
    LAYOUTS("Acomodos de ventanas", R.drawable.ic_layouts, ActionGroup.SYSTEM),
    SPLIT("Pantalla dividida", R.drawable.ic_split, ActionGroup.SYSTEM),
    SCREENSHOT("Captura de pantalla", R.drawable.ic_screenshot, ActionGroup.SYSTEM),
    ASSIST("Asistente de voz", R.drawable.ic_mic, ActionGroup.SYSTEM),
    FLASHLIGHT("Linterna", R.drawable.ic_flashlight, ActionGroup.SYSTEM),
    BRIGHT_UP("Subir brillo de pantalla", R.drawable.ic_bright_up, ActionGroup.SYSTEM),
    BRIGHT_DOWN("Bajar brillo de pantalla", R.drawable.ic_bright_down, ActionGroup.SYSTEM),
    CLOSE_APP("Cerrar la app abierta", R.drawable.ic_close, ActionGroup.SYSTEM),
    LOCK("Bloquear pantalla", R.drawable.ic_lock, ActionGroup.SYSTEM),
    POWER("Menú de apagado", R.drawable.ic_power, ActionGroup.SYSTEM),

    VOL_UP("Subir volumen", R.drawable.ic_vol_up, ActionGroup.MEDIA),
    VOL_DOWN("Bajar volumen", R.drawable.ic_vol_down, ActionGroup.MEDIA),
    MUTE("Silenciar", R.drawable.ic_mute, ActionGroup.MEDIA),
    PLAY_PAUSE("Reproducir o pausar", R.drawable.ic_play, ActionGroup.MEDIA),
    NEXT("Siguiente", R.drawable.ic_next, ActionGroup.MEDIA),
    PREVIOUS("Anterior", R.drawable.ic_prev, ActionGroup.MEDIA),
    FORWARD("Adelantar 10 segundos", R.drawable.ic_forward, ActionGroup.MEDIA),
    REWIND("Regresar 10 segundos", R.drawable.ic_rewind, ActionGroup.MEDIA),
    FILM("Modo película sí o no", R.drawable.ic_film, ActionGroup.MEDIA),

    WHEEL("Rueda de herramientas", R.drawable.ic_wheel, ActionGroup.PAD),
    HELP("Ver mis atajos", R.drawable.ic_help, ActionGroup.PAD),
    PROFILE("Cambiar de perfil", R.drawable.ic_profile, ActionGroup.PAD),
    PAD_OFF("Apagar el control", R.drawable.ic_gamepad_off, ActionGroup.PAD),
    SAVER("Ahorro de batería sí o no", R.drawable.ic_leaf, ActionGroup.PAD),
    BATTERY("Ver batería del control", R.drawable.ic_battery, ActionGroup.PAD),
    LIGHT("Cambiar color de la luz", R.drawable.ic_light, ActionGroup.PAD),
    LIGHT_UP("Subir la luz del control", R.drawable.ic_bright_up, ActionGroup.PAD),
    LIGHT_DOWN("Bajar la luz del control", R.drawable.ic_bright_down, ActionGroup.PAD),
    GYRO_ON("Giroscopio sí o no", R.drawable.ic_gyro, ActionGroup.PAD),
    POINTER("Cambiar de cursor", R.drawable.ic_cursor, ActionGroup.PAD),
    NEXT_DISPLAY("Pasar a otra pantalla", R.drawable.ic_screens, ActionGroup.PAD),
    TOUCH_EDIT("Poner botones sobre el juego", R.drawable.ic_touch, ActionGroup.PAD),
    MACRO_REC("Grabar una macro", R.drawable.ic_record, ActionGroup.PAD),
    MACRO("Repetir una macro", R.drawable.ic_macro, ActionGroup.PAD),
    PAD_VIEW("Control en pantalla sí o no", R.drawable.ic_pad_view, ActionGroup.PAD),
    GAME_PANEL("Panel de juego sí o no", R.drawable.ic_gauge, ActionGroup.PAD),
    CONSOLE("Modo consola", R.drawable.ic_console, ActionGroup.PAD),
    FAR("Manejar otro equipo", R.drawable.ic_remote, ActionGroup.PAD),
    FIND_PAD("Encontrar mi control", R.drawable.ic_find, ActionGroup.PAD),
    PAUSE("Pausar PadCursor", R.drawable.ic_pause, ActionGroup.PAD),
    OPEN_APP("Abrir PadCursor", R.drawable.ic_gamepad, ActionGroup.PAD),
    OPEN_OTHER("Abrir una app", R.drawable.ic_app, ActionGroup.PAD),
    NONE("Nada", R.drawable.ic_none, ActionGroup.PAD);

    /** Acciones que duran mientras el botón está presionado. */
    val held get() = this == CLICK || this == SLOW || this == FAST || this == GYRO || this == TURBO || this == GESTURE || this == WINDOW
    /** Al mantener el botón se repite. */
    val repeats get() = this == VOL_UP || this == VOL_DOWN || this == BRIGHT_UP || this == BRIGHT_DOWN || this == LIGHT_UP || this == LIGHT_DOWN || this == PAGE_UP || this == PAGE_DOWN || this == FORWARD || this == REWIND
    /** Solo sirve con el modo avanzado. */
    val advanced get() = this == PAD_OFF || this == CLOSE_APP || this == KEYS || this == BRIGHT_UP || this == BRIGHT_DOWN || this == POINTER

    companion object {
        val defaults = mapOf(
            PadButton.A to CLICK, PadButton.B to BACK, PadButton.X to LONG_PRESS, PadButton.Y to KEYBOARD,
            PadButton.LB to SWITCHER, PadButton.RB to NOTIFICATIONS, PadButton.LT to SLOW, PadButton.RT to FAST,
            PadButton.L3 to DOUBLE_CLICK, PadButton.R3 to CENTER, PadButton.SELECT to HOME, PadButton.START to WHEEL,
            PadButton.MODE to HOME, PadButton.SHARE to SCREENSHOT, PadButton.PAD to CLICK,
        )
    }
}
