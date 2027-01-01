package com.lalocf.padcursor.core

/** Qué se siente al jalar un gatillo. */
enum class Kick(val title: String) { OFF("Nada"), SHOT("Un golpe"), BURST("Ráfaga mientras lo dejas"), DIG("Golpecitos mientras lo dejas") }
/** Dónde vibra. */
enum class Out(val title: String) { PAD("El control"), DEVICE("Este equipo"), BOTH("Los dos") }

/** Vibración que PadCursor le agrega a un juego: por lo que suena y por lo que se presiona. */
data class Punch(val ear: Boolean = false, val soft: Float = 0.4f, val hard: Float = 0.9f, val sense: Float = 0.5f, val bass: Boolean = false, val kick: Kick = Kick.OFF, val trig: Boolean = true, val out: Out = Out.PAD, val side: Boolean = false, val calm: Boolean = true, val shotWith: String = "", val softWith: String = "", val hardWith: String = "", val learn: Boolean = true) {
    val idle get() = !ear && !bass && kick == Kick.OFF
    val hears get() = ear || bass
    val line get() = "${b(ear)}|$soft|$hard|$sense|${b(bass)}|${kick.name}|${b(trig)}|${out.name}|${b(side)}|${b(calm)}|$shotWith|$softWith|$hardWith|${b(learn)}"
    private fun b(v: Boolean) = if (v) 1 else 0
    companion object {
        fun parse(s: String?): Punch? {
            val p = s?.split('|')?.takeIf { it.size >= 8 } ?: return null; fun f(i: Int, d: Float) = p[i].toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: d
            return Punch(p[0] == "1", f(1, 0.4f), f(2, 0.9f), f(3, 0.5f), p[4] == "1", Kick.values().firstOrNull { it.name == p[5] } ?: Kick.OFF, p[6] == "1", Out.values().firstOrNull { it.name == p[7] } ?: Out.PAD, p.getOrNull(8) == "1", p.getOrNull(9) != "0", p.getOrNull(10).orEmpty(), p.getOrNull(11).orEmpty(), p.getOrNull(12).orEmpty(), p.getOrNull(13) != "0")
        }
        val ready = listOf(
            Triple("Minecraft", "Suave al picar, fuerte si algo golpea.", Punch(ear = true, soft = 0.35f, hard = 0.95f, sense = 0.55f, kick = Kick.DIG)),
            Triple("Disparos", "Cada tiro patea en el gatillo.", Punch(kick = Kick.BURST)),
            Triple("Carreras", "Sigue el motor y los choques.", Punch(ear = true, soft = 0.3f, hard = 0.9f, sense = 0.35f, bass = true)),
            Triple("Todo lo que suena", "Golpes, pasos y explosiones.", Punch(ear = true, sense = 0.7f)),
        )
    }
}
