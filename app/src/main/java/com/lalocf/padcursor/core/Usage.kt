package com.lalocf.padcursor.core

/** Historial de batería de cada control, para calcular cuánto le queda. Solo guarda horas y porcentajes. */
object Usage {
    class Point(val minutes: Int, val level: Int)
    private const val GAP = 25   // Si pasó más tiempo sin leerla, el control estuvo apagado: ese rato no cuenta.

    fun note(pad: String, level: Float, charging: Boolean) {
        if (level < 0f) return
        val now = (System.currentTimeMillis() / 60_000).toInt(); val v = Math.round(level * 100)
        var l = history(pad)
        // Al cargarla o cambiarle las pilas empieza una cuenta nueva.
        if (charging || (l.isNotEmpty() && v > l.last().level + 3)) l = emptyList()
        if (l.isNotEmpty() && now - l.last().minutes < 4 && l.last().level == v) return
        Prefs.setUsage(pad, (l + Point(now, v)).takeLast(160).joinToString(",") { "${it.minutes}:${it.level}" })
    }
    fun history(pad: String): List<Point> = Prefs.usage(pad).split(',').mapNotNull { e -> e.split(':').takeIf { it.size == 2 }?.let { Point(it[0].toIntOrNull() ?: return@mapNotNull null, it[1].toIntOrNull() ?: return@mapNotNull null) } }
    /** Historial con el tiempo que de verdad estuvo encendido, en minutos desde el inicio. */
    fun used(pad: String): List<Pair<Int, Int>> { var t = 0; var last: Point? = null; return history(pad).map { p -> last?.let { t += (p.minutes - it.minutes).coerceIn(0, GAP) }; last = p; t to p.level } }
    /** Minutos que faltan para quedarse sin batería, o null si todavía no hay datos suficientes. */
    fun left(pad: String): Int? {
        val l = used(pad); if (l.size < 3) return null
        val dt = l.last().first - l.first().first; val dv = l.first().second - l.last().second
        if (dt < 20 || dv < 4) return null
        return (l.last().second * dt / dv.toFloat()).toInt().coerceAtMost(100 * 60)
    }
    fun leftText(pad: String): String? = left(pad)?.let { m -> if (m >= 90) "Quedan unas ${Math.round(m / 60f)} horas" else "Quedan unos ${(m / 10).coerceAtLeast(1) * 10} minutos" }
}
