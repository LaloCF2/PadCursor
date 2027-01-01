package com.lalocf.padcursor.motor

import java.io.File

/** Ajustes de rendimiento que solo puede hacer el modo avanzado. Todo se puede regresar a como estaba. */
class Boost {
    private val name = Regex("[A-Za-z0-9_.]+")
    private fun free() = File("/proc/meminfo").readLines().firstOrNull { it.startsWith("MemAvailable") }?.filter { it.isDigit() }?.toLongOrNull()?.div(1024) ?: 0L
    private fun get(space: String, k: String) = MotorServer.shell("settings", "get", space, k)
    private fun put(space: String, k: String, v: String) { if (v == "null" || v.isEmpty()) MotorServer.shell("settings", "delete", space, k) else MotorServer.shell("settings", "put", space, k, v) }
    fun run(what: Int, pkg: String, n: Int): String {
        if (pkg.isNotEmpty() && !name.matches(pkg) && what != UNDO) return "nombre raro"
        return when (what) {
            // Android cierra lo que está guardado en memoria sin usarse. No toca la música ni lo que tenga un aviso fijo.
            CLEAN -> { val a = free(); MotorServer.shell("am", "kill-all"); Thread.sleep(900); val b = free(); "${(b - a).coerceAtLeast(0)}|$b" }
            // n = resolución en centésimas * 1000 + tope de cuadros.
            GAME -> {
                val scale = n / 1000; val fps = n % 1000; MotorServer.shell("cmd", "game", "reset", pkg); if (scale !in 30..99 && fps !in 20..240) return MotorServer.shell("cmd", "game", "mode", "performance", pkg)
                // Con una resolución o un tope, el modo tiene que ser el que Android llama a la medida.
                val c = arrayListOf("cmd", "game", "set"); if (scale in 30..99) { c.add("--downscale"); c.add("0.%02d".format(scale).trimEnd('0')) }; if (fps in 20..240) { c.add("--fps"); c.add("$fps") }; c.add(pkg); val a = MotorServer.shell(*c.toTypedArray()); val b = MotorServer.shell("cmd", "game", "mode", "custom", pkg); "$a|$b"
            }
            GAME_OFF -> MotorServer.shell("cmd", "game", "mode", "standard", pkg) + "|" + MotorServer.shell("cmd", "game", "reset", pkg)
            // Traduce el juego completo de antemano: abre más rápido y se traba menos al principio.
            COMPILE -> MotorServer.shell("cmd", "package", "compile", "-m", "speed", "-f", pkg).lines().last()
            // La pantalla a todo lo que da y sin avisos encima. Regresa cómo estaba, para poder deshacerlo.
            ON -> { val old = KEYS.joinToString("|") { (s, k) -> get(s, k) }; if (n and 1 != 0) { val hz = pkg.toFloatOrNull() ?: 0f; if (hz > 61f) { put("system", "min_refresh_rate", "$hz"); put("system", "peak_refresh_rate", "$hz") } }; if (n and 2 != 0) put("global", "heads_up_notifications_enabled", "0"); old }
            UNDO -> { val v = pkg.split('|'); if (v.size == KEYS.size) KEYS.forEachIndexed { i, (s, k) -> if (Regex("[0-9.]*|null|Infinity").matches(v[i])) put(s, k, v[i]) }; "ok" }
            else -> ""
        }
    }
    companion object {
        const val CLEAN = 1; const val GAME = 2; const val GAME_OFF = 3; const val COMPILE = 4; const val ON = 5; const val UNDO = 6
        private val KEYS = listOf("system" to "min_refresh_rate", "system" to "peak_refresh_rate", "global" to "heads_up_notifications_enabled")
    }
}
