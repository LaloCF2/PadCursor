package com.lalocf.padcursor.core

import org.json.JSONArray
import org.json.JSONObject

/** Una nota: cuándo, en qué carril, cuánto se sostiene y si es del jugador. */
class Beat(val at: Float, val lane: Int, val hold: Float, val mine: Boolean)
/** Notas de una dificultad, sin importar de qué base vienen. */
class Chart(val title: String, val level: String, val speed: Float, val notes: List<Beat>, val bpms: List<Pair<Float, Float>>) {
    fun save() = buildString {
        append("PC1\n").append(title.replace('\n', ' ')).append('\n').append(level.replace('\n', ' ')).append('\n').append(speed).append('\n'); append(bpms.joinToString(";") { "${it.first},${it.second}" }).append('\n')
        for (n in notes) append(n.at).append(',').append(n.lane).append(',').append(n.hold).append(',').append(if (n.mine) 1 else 0).append('\n')
    }
    companion object {
        fun load(s: String): Chart? {
            val l = s.lineSequence().iterator(); if (!l.hasNext() || l.next() != "PC1") return null; val title = l.next(); val level = l.next(); val speed = l.next().toFloatOrNull() ?: 1f
            val bpms = l.next().split(';').mapNotNull { q -> val p = q.split(','); if (p.size == 2) (p[0].toFloatOrNull() ?: 0f) to (p[1].toFloatOrNull() ?: 100f) else null }; val n = ArrayList<Beat>()
            while (l.hasNext()) { val p = l.next().split(','); if (p.size == 4) n.add(Beat(p[0].toFloat(), p[1].toInt(), p[2].toFloat(), p[3] == "1")) }
            return Chart(title, level, speed, n, bpms)
        }
        class Bad(message: String) : Exception(message)

        /**
         * Lee un archivo de notas de Psych Engine, Kade, V-Slice, Codename o cualquiera que venga del formato de siempre.
         * [meta] es el otro archivo que algunas bases usan para el nombre y los BPM. Las dificultades van en el orden en que vienen.
         */
        fun read(text: String, level: String, meta: String?): List<Chart> {
            val o = JSONObject(text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')); val m = meta?.let { runCatching { JSONObject(it.trimStart('\uFEFF')) }.getOrNull() }
            return when {
                o.opt("strumLines") is JSONArray -> listOf(codename(o, m, level))
                o.opt("notes") is JSONObject -> slice(o, m)
                else -> listOf(classic(o, level))
            }
        }
        /** El de siempre: secciones de cuatro tiempos con la bandera de a quién le tocan. */
        private fun classic(root: JSONObject, level: String): Chart {
            val s = root.optJSONObject("song") ?: root; val secs = s.optJSONArray("notes") ?: throw Bad("no trae notas")
            // Desde Psych 1.0 los carriles 0 a 3 siempre son del jugador.
            val fixed = (s.optString("format") + root.optString("format")).contains("psych_v1"); var bpm = num(s, "bpm", 100f).coerceIn(10f, 2000f); val bpms = arrayListOf(0f to bpm); val out = ArrayList<Beat>(); var pos = 0f; var wide = 0; var total = 0
            for (i in 0 until secs.length()) {
                val q = secs.optJSONObject(i) ?: continue; val must = q.optBoolean("mustHitSection"); if (q.optBoolean("changeBPM")) { val b = num(q, "bpm", bpm); if (b in 10f..2000f && b != bpm) { bpm = b; bpms.add(pos to b) } }
                q.optJSONArray("sectionNotes")?.let { l -> for (j in 0 until l.length()) {
                    val n = l.optJSONArray(j) ?: continue; val t = n.optDouble(0, Double.NaN).toFloat(); val raw = n.optDouble(1, -1.0).toInt(); if (t.isNaN() || raw < 0) continue; if (bad(n.opt(3))) continue
                    total++; if (raw > 7) wide++; val r = raw % 8; val mine = if (fixed) r < 4 else must != (r > 3); out.add(Beat(t, r % 4, hold(n.optDouble(2, 0.0)), mine))
                } }
                val beats = if (q.has("sectionBeats")) num(q, "sectionBeats", 4f) else num(q, "lengthInSteps", 16f) / 4f; pos += beats.coerceIn(0.25f, 64f) * 60_000f / bpm
            }
            if (total == 0) throw Bad("no trae notas"); if (wide > total / 12) throw Bad("usa más de 4 teclas")
            return Chart(s.optString("song").ifEmpty { "" }, level, num(s, "speed", 1f), tidy(out), bpms)
        }
        /** Funkin' desde la 0.3: todas las dificultades en un archivo y los BPM en otro. */
        private fun slice(o: JSONObject, m: JSONObject?): List<Chart> {
            val all = o.getJSONObject("notes"); val sp = o.opt("scrollSpeed"); val bpms = ArrayList<Pair<Float, Float>>(); m?.optJSONArray("timeChanges")?.let { l -> for (i in 0 until l.length()) l.optJSONObject(i)?.let { bpms.add(num(it, "t", 0f) to num(it, "bpm", 100f)) } }; if (bpms.isEmpty()) bpms.add(0f to 100f)
            return all.keys().asSequence().toList().mapNotNull { k ->
                val l = all.optJSONArray(k) ?: return@mapNotNull null; val out = ArrayList<Beat>(); for (i in 0 until l.length()) { val n = l.optJSONObject(i) ?: continue; val d = n.optInt("d", -1); if (d !in 0..7 || bad(n.opt("k"))) continue; out.add(Beat(num(n, "t", 0f), d % 4, hold(n.optDouble("l", 0.0)), d < 4)) }
                if (out.isEmpty()) null else Chart(m?.optString("songName").orEmpty(), k, if (sp is JSONObject) num(sp, k, num(sp, "default", 1f)) else num(o, "scrollSpeed", 1f), tidy(out), bpms)
            }.ifEmpty { throw Bad("no trae notas") }
        }
        private fun codename(o: JSONObject, m: JSONObject?, level: String): Chart {
            val kinds = o.optJSONArray("noteTypes"); val out = ArrayList<Beat>(); val lines = o.getJSONArray("strumLines"); var wide = false
            for (i in 0 until lines.length()) {
                val s = lines.optJSONObject(i) ?: continue; val type = s.optInt("type", i); if (type > 1) continue; if (s.optInt("keyCount", 4) != 4) { wide = true; continue }
                val l = s.optJSONArray("notes") ?: continue; for (j in 0 until l.length()) { val n = l.optJSONObject(j) ?: continue; val id = n.optInt("id", -1); if (id !in 0..3) continue; val k = n.optInt("type", 0); if (k > 0 && bad(kinds?.opt(k - 1))) continue; out.add(Beat(num(n, "time", 0f), id, hold(n.optDouble("sLen", 0.0)), type == 1)) }
            }
            if (out.isEmpty()) throw Bad(if (wide) "usa más de 4 teclas" else "no trae notas"); val bpms = arrayListOf(0f to num(m ?: o.optJSONObject("meta") ?: JSONObject(), "bpm", 100f).coerceIn(10f, 2000f))
            o.optJSONArray("events")?.let { l -> for (i in 0 until l.length()) l.optJSONObject(i)?.let { e -> if (e.optString("name") == "BPM Change") e.optJSONArray("params")?.optDouble(0)?.toFloat()?.takeIf { it in 10f..2000f }?.let { bpms.add(num(e, "time", 0f) to it) } } }
            return Chart((m ?: o.optJSONObject("meta"))?.let { it.optString("displayName").ifEmpty { it.optString("name") } }.orEmpty(), level, num(o, "scrollSpeed", 1f), tidy(out), bpms.sortedBy { it.first })
        }
        private fun num(o: JSONObject, k: String, d: Float): Float { val v = o.optDouble(k, d.toDouble()).toFloat(); return if (v.isFinite()) v else d }
        private fun hold(v: Double) = if (v.isNaN() || v < 30) 0f else v.toFloat().coerceAtMost(60_000f)
        /** Las que hacen daño al tocarlas no se ponen. */
        private fun bad(t: Any?): Boolean { val s = (t as? String)?.lowercase() ?: return false; return listOf("hurt", "mine", "death", "danger", "kill", "poison").any { it in s } }
        /** En orden y sin las que quedaron encimadas. */
        private fun tidy(l: List<Beat>): List<Beat> { val last = FloatArray(8) { -9999f }; val out = ArrayList<Beat>(l.size); for (n in l.sortedBy { it.at }) { val i = n.lane + if (n.mine) 4 else 0; if (n.at < -5000f || n.at - last[i] < 6f) continue; last[i] = n.at; out.add(n) }; return out }
    }
}
