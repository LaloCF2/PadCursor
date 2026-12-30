package com.lalocf.padcursor.core

import java.time.LocalDate

/** Un resultado de los entrenamientos. [key] dice qué prueba fue; solo se comparan los de la misma. */
class Mark(val at: Long, val key: String, val title: String, val value: Float, val pct: Boolean) {
    val line get() = "$at\t$key\t${title.replace('\t', ' ').replace('\n', ' ')}\t$value\t${if (pct) 1 else 0}"
    fun text(v: Float = value) = if (pct) "${Math.round(v * 100)}%" else "%,d".format(java.util.Locale("es", "MX"), Math.round(v))
    companion object { fun parse(s: String): Mark? { val p = s.split('\t'); return if (p.size < 5) null else Mark(p[0].toLongOrNull() ?: return null, p[1], p[2], p[3].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null, p[4] == "1") } }
}
/** Historial de los entrenamientos: los últimos trescientos. */
object Progress {
    private var cache: List<Mark>? = null
    val all: List<Mark> get() = cache ?: Prefs.words("progress").lines().mapNotNull { Mark.parse(it) }.also { cache = it }
    fun add(key: String, title: String, value: Float, pct: Boolean) { if (value <= 0f) return; val l = (all + Mark(System.currentTimeMillis(), key, title, value, pct)).takeLast(300); cache = l; Prefs.setWords("progress", l.joinToString("\n") { it.line }) }
    /** Las pruebas que se han hecho, de la más reciente a la más vieja. */
    fun series(): List<List<Mark>> = all.groupBy { it.key }.values.sortedByDescending { it.last().at }
    fun reset() { cache = emptyList(); Prefs.setWords("progress", "") }
}

/** Reto del día: uno distinto cada fecha, el mismo todo el día. */
object Daily {
    /** [aim] es la prueba de puntería; si no, es de ritmo. [set] son las opciones con las que se juega. */
    class Goal(val aim: Boolean, val title: String, val text: String, val goal: Float, val set: Map<String, Int>)
    private val list = listOf(
        r("Calienta motores", 1, 0, 30, 0.80f), a("Tres a la vez", 0, 1, 60, 6000), r("Corriditas", 1, 1, 60, 0.82f), a("Reflejos de gato", 2, 1, 60, 4000), r("De dos en dos", 1, 2, 30, 0.75f), a("Tiro al vuelo", 1, 1, 60, 3500), r("Dedos necios", 1, 3, 60, 0.80f),
        a("No lo sueltes", 3, 0, 30, 1200), r("Trino", 1, 4, 60, 0.80f), a("Aguanta la invasión", 4, 1, 60, 3500), r("Difícil y corto", 2, 0, 15, 0.70f), a("Blancos chiquitos", 0, 2, 60, 4500), r("Ida y vuelta rápida", 2, 1, 30, 0.72f), a("Al vuelo con calma", 1, 0, 120, 8000),
        r("Un minuto limpio", 0, 0, 60, 0.92f), a("Pegado al blanco", 3, 1, 30, 900), r("Resistencia", 1, 0, 120, 0.80f), a("Rapidez pura", 0, 0, 30, 3500), r("Dobles con pausa", 0, 2, 60, 0.88f), a("Ojo avizor", 2, 2, 60, 3000), r("Repetidas veloces", 2, 3, 15, 0.65f))
    private fun r(title: String, pace: Int, weave: Int, secs: Int, goal: Float) = Goal(false, title, "Ritmo en ${listOf("fácil", "normal", "difícil", "locura")[pace]}, ${listOf("mezclado", "corridas", "dobles", "repetidas", "de dos en dos")[weave]}, ${time(secs)}. Llega a ${Math.round(goal * 100)}%.", goal, mapOf("r_pace" to pace, "r_weave" to weave, "r_secs" to secs, "r_climb" to 0, "r_life" to 0))
    private fun a(title: String, mode: Int, level: Int, secs: Int, goal: Int) = Goal(true, title, "${listOf("Blancos", "Al vuelo", "Reflejos", "Seguir", "Invasión")[mode]} en ${listOf("fácil", "normal", "difícil", "locura")[level]}, ${time(secs)}. Junta ${"%,d".format(java.util.Locale("es", "MX"), goal)} puntos.", goal.toFloat(), mapOf("a_mode" to mode, "a_level" to level, "a_secs" to secs))
    private fun time(s: Int) = if (s < 60) "$s segundos" else if (s == 60) "1 minuto" else "${s / 60} minutos"
    fun of(d: LocalDate) = list[Math.floorMod(d.toEpochDay() * 8 + 3, list.size.toLong()).toInt()]
    val today get() = of(LocalDate.now())
    private val days: Set<Long> get() = Prefs.words("daily").split(',').mapNotNull { it.toLongOrNull() }.toSet()
    fun done(d: LocalDate = LocalDate.now()) = d.toEpochDay() in days
    /** Días seguidos; el de hoy todavía no la rompe. */
    val streak: Int get() { val s = days; var d = LocalDate.now().toEpochDay(); if (d !in s) d--; var n = 0; while (d in s) { n++; d-- }; return n }
    fun finish() { Prefs.setWords("daily", (days + LocalDate.now().toEpochDay()).sorted().takeLast(400).joinToString(",")) }
    fun state(): String { val n = streak; return if (!done()) (if (n > 0) "Reto de hoy, racha de $n" else "Hay reto de hoy") else if (n == 1) "Reto cumplido" else "$n días seguidos" }
}
