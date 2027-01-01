package com.lalocf.padcursor.core

import org.json.JSONArray
import org.json.JSONObject

/** Tus colecciones de juegos, las repisas que tú armas en el modo consola. */
object Groups {
    class Group(val id: String, var name: String, val pkgs: LinkedHashSet<String>)
    private var saw: String? = null; private var list: List<Group> = emptyList()
    val all: List<Group> get() { val s = Prefs.words("colecciones"); if (s != saw) { saw = s; list = runCatching { val a = JSONArray(s.ifEmpty { "[]" }); (0 until a.length()).map { i -> val o = a.getJSONObject(i); val p = o.getJSONArray("juegos"); Group(o.getString("id"), o.getString("nombre"), (0 until p.length()).mapTo(LinkedHashSet()) { p.getString(it) }) } }.getOrDefault(emptyList()) }; return list }
    fun of(id: String) = all.firstOrNull { it.id == id }
    private fun keep(l: List<Group>) { Prefs.setWords("colecciones", JSONArray().also { a -> l.take(12).forEach { g -> a.put(JSONObject().put("id", g.id).put("nombre", g.name).put("juegos", JSONArray(g.pkgs.toList()))) } }.toString()) }
    fun make(name: String, pkg: String?): Group { val g = Group("g" + System.currentTimeMillis().toString(36), clean(name), LinkedHashSet<String>().apply { if (pkg != null) add(pkg) }); keep(all + g); return of(g.id) ?: g }
    fun rename(id: String, name: String) { val n = clean(name); if (n.isEmpty()) return; val l = all; l.firstOrNull { it.id == id }?.name = n; keep(l) }
    fun toggle(id: String, pkg: String) { val l = all; l.firstOrNull { it.id == id }?.let { if (!it.pkgs.remove(pkg)) it.pkgs.add(pkg) }; keep(l) }
    fun drop(id: String) = keep(all.filter { it.id != id })
    fun clean(s: String) = s.replace('\n', ' ').trim().take(22)
}
