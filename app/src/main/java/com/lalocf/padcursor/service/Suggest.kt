package com.lalocf.padcursor.service

import com.lalocf.padcursor.core.Prefs
import java.text.Normalizer

/** Sugerencias: palabras comunes en español más las que el usuario va usando. Todo se queda en el teléfono. */
class Suggest {
    private val mine = LinkedHashMap<String, Int>()
    private val base = WORDS.trim().split(Regex("\\s+"))
    private val plainBase = base.map { plain(it) }
    private var dirty = 0

    init { Prefs.learned.forEach { e -> val i = e.lastIndexOf('|'); if (i > 0) mine[e.substring(0, i)] = e.substring(i + 1).toIntOrNull() ?: 1 } }

    fun find(prefix: String): List<String> {
        if (prefix.isEmpty()) return emptyList()
        val q = plain(prefix)
        val out = LinkedHashSet<String>()
        mine.entries.filter { it.value > 1 && it.key != prefix && plain(it.key).startsWith(q) }.sortedByDescending { it.value }.take(2).forEach { out.add(it.key) }
        // Primero la misma palabra con acento ("mas" -> "más"), luego las que empiezan igual.
        plainBase.indices.firstOrNull { plainBase[it] == q && base[it] != prefix.lowercase() }?.let { out.add(base[it]) }
        for (i in base.indices) { if (out.size >= 3) break; if (plainBase[i].startsWith(q) && base[i] != prefix.lowercase()) out.add(base[i]) }
        val cap = prefix[0].isUpperCase(); val all = prefix.length > 1 && prefix.all { it.isUpperCase() }
        return out.take(3).map { if (all) it.uppercase() else if (cap) it.replaceFirstChar { c -> c.uppercase() } else it }
    }

    // ---- La palabra que sigue
    private val pairs = Follow
    /** Qué suele venir después; [before] son las últimas palabras de la frase, la más reciente al final. */
    fun next(before: List<String>): List<String> {
        if (!Prefs.nextWord) return emptyList()
        val l = before.map { it.lowercase() }; val out = LinkedHashSet<String>()
        if (l.size > 1) pairs.after(l.takeLast(2).joinToString(" ")).forEach { out.add(it) }
        pairs.after(l.lastOrNull() ?: Follow.START).forEach { out.add(it) }
        l.lastOrNull()?.let { w -> Follow.base[w]?.forEach { out.add(it) } } ?: Follow.base[Follow.START]!!.forEach { out.add(it) }
        return out.take(3).map { if (l.isEmpty()) it.replaceFirstChar { c -> c.uppercase() } else it }
    }
    fun follow(before: List<String>, word: String) { if (Prefs.learnWords && Prefs.nextWord) pairs.learn(before.map { it.lowercase() }, word.lowercase()) }

    fun learn(word: String) {
        val w = word.lowercase()
        if (!Prefs.learnWords || w.length !in 3..20 || !w.all { it.isLetter() }) return
        mine[w] = (mine[w] ?: 0) + 1
        if (++dirty >= 5) save()
    }
    fun save() {
        pairs.save()
        if (dirty == 0) return
        dirty = 0
        Prefs.learned = mine.entries.sortedByDescending { it.value }.take(400).map { "${it.key}|${it.value}" }.toSet()
    }

    private fun plain(s: String) = Normalizer.normalize(s.lowercase().replace('ñ', '\u0001'), Normalizer.Form.NFD).filter { it !in '\u0300'..'\u036f' }

    companion object {
        private const val WORDS = """
que de no la el es y en lo un por qué me una te los se con para mi está si bien pero yo eso las sí su tu aquí del al como le más esto ya todo esta vamos muy hay ahora algo estoy tengo nos tú nada cuando ha este sé estás así puedo cómo quiero solo soy tiene gracias o él bueno fue ser hacer son todos era eres vez tienes creo ella he ese voy puede sabes hola sus porque dios quién nunca dónde quieres casa favor esa dos tan señor tiempo verdad estaba mejor están va hombre usted mucho hace entonces siento tenemos puedes ahí ti vida ver alguien sr hasta sin mí solo años sobre decir uno siempre oh ir cosas también antes has ellos estamos cosa quiere trabajo acuerdo ahorita parece dijo tener hecho mañana mira seguro hombre alguna tal hoy noche día días dinero amigo amigos amiga hijo padre madre mamá papá hermano hermana familia nombre momento manera lugar mundo gente cuenta idea hablar gusta gustaría encanta espera esperar sabe saber saben mismo misma menos cada otra otro otros otras nuevo nueva nuevos poco poca muchos muchas primera primero último última grande pequeño pequeña buena buen buenos buenas malo mala fácil difícil rápido lento feliz triste listo lista perfecto perfecta gratis importante posible imposible
después luego pronto tarde temprano semana mes meses año hora horas minuto minutos segundo segundos hacerlo quieren queremos podemos pueden podría podrías necesito necesitas necesita ayuda ayudar ayúdame busca buscar encontrar abrir cerrar comprar vender pagar jugar juego juegos jugando descargar descarga instalar instalación actualizar actualización versión aplicación aplicaciones app celular teléfono tablet pantalla control teclado computadora internet página web video videos música canción canciones película películas serie series foto fotos imagen imágenes archivo archivos carpeta mensaje mensajes correo contraseña usuario cuenta canal suscríbete suscribirse compartir enlace link comentario comentarios youtube google whatsapp telegram tiktok facebook instagram discord github minecraft friday night funkin mod mods engine psych script scripts port ports optimizado servidor android samsung
cómo cuál cuándo cuánto cuánta cuántos quiénes donde mientras aunque además desde hacia entre contra según durante todavía tampoco quizá quizás tal vez claro exacto exactamente realmente finalmente normalmente obviamente
comer comida agua café cena desayuno restaurante cerca lejos calle ciudad país méxico escuela tarea clase examen universidad trabajo oficina reunión proyecto diseño programa programar código error errores función funciona funcionan probar prueba terminar terminado empezar comenzar seguir siguiente anterior
dale vale órale chido padre genial increíble excelente saludos abrazo besos cuídate disculpa perdón nada adiós bienvenido felicidades cumpleaños navidad
lunes martes miércoles jueves viernes sábado domingo enero febrero marzo abril mayo junio julio agosto septiembre octubre noviembre diciembre
precio barato caro envío mercado libre amazon noticias clima traductor recetas tutorial
"""
    }
}
