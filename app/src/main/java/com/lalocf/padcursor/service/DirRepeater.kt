package com.lalocf.padcursor.service

/** Convierte una dirección sostenida en pasos: uno inmediato y luego repetidos, cada vez más rápido. */
class DirRepeater(private val firstMs: Long, private val repeatMs: Long, private val minMs: Long = repeatMs, private val speed: () -> Float = { 1f }) {
    private var dx = 0; private var dy = 0
    private var nextAt = 0L; private var count = 0
    /** El paso actual es el primero, no una repetición. */
    val fresh get() = count == 0
    val active get() = dx != 0 || dy != 0

    private var last = 0L
    fun update(x: Int, y: Int, now: Long, step: (Int, Int) -> Unit) {
        // Si el equipo se trabó un instante, ese rato no cuenta como tiempo presionado: así un toque nunca vale por dos.
        val gap = now - last; last = now; if (active && gap > 60) nextAt += gap - 60
        if (x != dx || y != dy) {
            dx = x; dy = y; count = 0
            if (!active) return
            nextAt = now + (firstMs / speed()).toLong()
            step(x, y)
        } else if (active && now >= nextAt) {
            count++
            nextAt = now + ((repeatMs - count * 6L).coerceAtLeast(minMs) / speed()).toLong()
            step(x, y)
        }
    }
    fun clear() { dx = 0; dy = 0; count = 0 }
}
