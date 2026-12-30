package com.lalocf.padcursor.service

import android.content.Context
import com.lalocf.padcursor.core.Prefs
import org.json.JSONObject

/** Qué palabra suele seguir a otra. Aprende de cómo escribes, se queda en este equipo y nunca se usa en contraseñas. */
object Follow {
    const val START = "^"
    private const val MOST = 1600; private const val EACH = 6
    private val map = LinkedHashMap<String, LinkedHashMap<String, Int>>(64, 0.75f, true); private var ready = false; private var dirty = 0
    private fun sp() = PadService.instance?.getSharedPreferences("siguiente", Context.MODE_PRIVATE)
    private fun load() {
        if (ready) return; val s = sp() ?: return; ready = true
        runCatching { val j = JSONObject(s.getString("pares", "{}")!!); for (k in j.keys()) { val o = j.getJSONObject(k); map[k] = LinkedHashMap<String, Int>().also { m -> o.keys().forEach { w -> m[w] = o.optInt(w, 1) } } } }
    }
    fun after(k: String): List<String> { load(); return map[k]?.entries?.sortedByDescending { it.value }?.take(3)?.map { it.key }.orEmpty() }
    fun learn(before: List<String>, w: String) {
        load(); if (w.length > 20) return
        fun add(k: String) { val m = map.getOrPut(k) { LinkedHashMap() }; m[w] = (m[w] ?: 0) + 1; if (m.size > EACH) m.entries.minByOrNull { it.value + if (it.key == w) 1000 else 0 }?.let { m.remove(it.key) } }
        add(before.lastOrNull() ?: START); if (before.size > 1) add(before.takeLast(2).joinToString(" "))
        while (map.size > MOST) map.remove(map.keys.first()); dirty++
    }
    fun save() { if (dirty == 0) return; dirty = 0; val j = JSONObject(); map.forEach { (k, m) -> j.put(k, JSONObject(m as Map<*, *>)) }; sp()?.edit()?.putString("pares", j.toString())?.apply() }
    fun forget(c: Context) { map.clear(); dirty = 0; c.getSharedPreferences("siguiente", Context.MODE_PRIVATE).edit().clear().apply() }

    /** Punto de partida mientras aprende. */
    val base: Map<String, List<String>> = """
^:hola,ya,que|hola:cómo,qué,buenas|cómo:estás,te,se|buenas:tardes,noches|buenos:días|qué:tal,haces,es|que:no,te,me|de:la,los,un|la:verdad,app,que|el:juego,video,mod|en:el,la,mi|no:sé,me,se|me:gusta,dices,puedes|te:quiero,mando,digo|ya:está,no,te|por:favor,eso,qué|para:que,el,mi|muchas:gracias|gracias:por,a|está:bien,muy|muy:bien,bueno,buen|es:que,el,muy|un:poco,saludo,video|una:pregunta,cosa,app|mi:canal,amigo,celular|si:quieres,puedes,no|puedes:hacer,ayudarme,mandarme|quiero:que,ver,saber|a:ver,la,mi|los:mods,juegos,que|las:que,opciones|con:el,mi,un|se:puede,ve,me|lo:que,mejor,siento|eso:es,sí|esta:es,noche,bien|este:es,juego,mod|más:tarde,o,rápido|todo:bien,el,lo|bien:y,gracias|nuevo:video,mod,juego|descargar:el,la,mods|suscríbete:al,a|al:canal,final,rato|hasta:mañana,luego|nos:vemos,vamos|friday:night|night:funkin|psych:engine|tengo:que,un,una|voy:a,al|vamos:a,al|cuando:puedas,quieras|también:me,se|pero:no,ya,sí|porque:no,me,ya|link:en,de|versión:para,nueva|control:de|modo:de""".trim().split('|').associate { val (k, v) = it.trim().split(':'); k to v.split(',') }
}
