package com.lalocf.padcursor.core

/** Lo último que se copió con PadCursor. Se guarda solo en este equipo. */
object Clips {
    class Clip(val text: String, val pinned: Boolean)
    private const val MOST = 25; private const val LONG = 4000
    private const val BREAK = '\u0001'
    var all: List<Clip>
        get() = Prefs.clipLines.mapNotNull { l -> if (l.length < 2) null else Clip(l.substring(1).replace(BREAK, '\n'), l[0] == '*') }
        private set(v) { Prefs.clipLines = v.map { (if (it.pinned) "*" else "-") + it.text.replace("\r", "").replace('\n', BREAK) } }
    fun add(t: String) {
        if (!Prefs.clipsOn || t.isBlank()) return
        val s = t.take(LONG); val now = all; val keep = now.any { it.text == s && it.pinned }; val rest = now.filter { it.text != s }
        all = (if (keep) listOf(Clip(s, true)) else emptyList()) + rest.filter { it.pinned } + (if (keep) emptyList() else listOf(Clip(s, false))) + rest.filter { !it.pinned }.take(MOST)
    }
    fun remove(i: Int) { all = all.filterIndexed { n, _ -> n != i } }
    fun pin(i: Int) { val l = all; val c = l.getOrNull(i) ?: return; val r = l.filterIndexed { n, _ -> n != i }; all = if (c.pinned) r.filter { it.pinned } + Clip(c.text, false) + r.filter { !it.pinned } else listOf(Clip(c.text, true)) + r }
    fun clear() { all = all.filter { it.pinned } }
}
