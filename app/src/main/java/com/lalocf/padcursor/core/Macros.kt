package com.lalocf.padcursor.core

/** Un paso de una macro: presionar o soltar un botón, o llevar el cursor a un lugar. */
class Step(val at: Int, val key: String, val down: Boolean, val x: Float = -1f, val y: Float = -1f) {
    val line get() = if (key == MOVE) "%d,M,%.4f,%.4f".format(java.util.Locale.US, at, x, y) else "$at,$key,${if (down) 1 else 0}"
    companion object {
        const val MOVE = "M"
        fun parse(s: String): Step? {
            val p = s.split(','); val t = p.getOrNull(0)?.toIntOrNull()?.takeIf { it in 0..Macros.LONGEST } ?: return null
            if (p.size == 4 && p[1] == MOVE) { val x = p[2].toFloatOrNull() ?: return null; val y = p[3].toFloatOrNull() ?: return null; return if (x in 0f..1f && y in 0f..1f) Step(t, MOVE, false, x, y) else null }
            return if (p.size == 3 && (Combo.button(p[1]) != null || Combo.dir(p[1]) != null)) Step(t, p[1], p[2] == "1") else null
        }
    }
}

class Macro(val id: Int, val name: String, val steps: List<Step>, val times: Int = 1, val speed: Float = 1f, val gap: Int = 300) {
    val length get() = steps.lastOrNull()?.at ?: 0
    fun with(name: String = this.name, times: Int = this.times, speed: Float = this.speed, gap: Int = this.gap) = Macro(id, name, steps, times, speed, gap)
}

/** Secuencias grabadas con el control. */
object Macros {
    const val LONGEST = 120_000; const val FOREVER = 0
    private const val MOST = 4000
    val all: List<Macro> get() = Prefs.macroIds.mapNotNull { it.toIntOrNull()?.let(::get) }
    fun get(id: Int): Macro? {
        val p = Prefs.macroLine(id)?.split('|', limit = 5)?.takeIf { it.size == 5 } ?: return null
        val steps = p[4].split(';').mapNotNull { Step.parse(it) }.take(MOST).takeIf { it.isNotEmpty() } ?: return null
        return Macro(id, p[0].ifEmpty { "Macro $id" }, steps, (p[1].toIntOrNull() ?: 1).coerceIn(0, 999), (p[2].toFloatOrNull() ?: 1f).coerceIn(0.25f, 4f), (p[3].toIntOrNull() ?: 300).coerceIn(0, 60_000))
    }
    fun save(m: Macro) { Prefs.setMacroLine(m.id, "${Profiles.clean(m.name)}|${m.times}|${m.speed}|${m.gap}|" + m.steps.take(MOST).joinToString(";") { it.line }); val i = "${m.id}"; if (i !in Prefs.macroIds) Prefs.macroIds = Prefs.macroIds + i }
    fun add(steps: List<Step>): Macro { val id = (Prefs.macroIds.mapNotNull { it.toIntOrNull() }.maxOrNull() ?: 0) + 1; return Macro(id, "Macro $id", steps).also { save(it) } }
    fun delete(id: Int) { Prefs.macroIds = Prefs.macroIds - "$id"; Prefs.setMacroLine(id, null) }
}
