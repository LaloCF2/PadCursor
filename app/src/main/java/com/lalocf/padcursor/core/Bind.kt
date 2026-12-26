package com.lalocf.padcursor.core

import android.content.Context
import android.graphics.drawable.Drawable

/** Lo que se le asigna a un botón o a un espacio de la rueda: una acción, abrir una app o escribir un texto. */
class Bind private constructor(val action: PadAction, val app: String?, val text: String? = null, val macro: Int = 0, val keys: KeyStroke? = null, val layout: Int = 0) {
    val key get() = if (app != null) "app:$app" else if (text != null) "txt:$text" else if (macro > 0) "mac:$macro" else if (keys != null) "key:${keys.line}" else if (layout > 0) "lay:$layout" else action.name
    fun title(c: Context) = if (app != null) Apps.name(c, app) else if (text != null) "Escribir “${if (text.length > 22) text.take(20) + "…" else text}”" else if (macro > 0) "Macro: ${Macros.get(macro)?.name ?: "borrada"}" else if (keys != null) keys.title else if (layout > 0) "Acomodo: ${Layouts.get(layout)?.name ?: "borrado"}" else action.title
    fun short(c: Context) = title(c).substringBefore(" (")
    /** Los íconos de las apps traen su color; los de las acciones se pintan. */
    fun icon(c: Context): Drawable = if (app != null) Apps.icon(c, app) else c.getDrawable(action.icon)!!.mutate()
    override fun equals(other: Any?) = other is Bind && other.key == key
    override fun hashCode() = key.hashCode()

    companion object {
        fun of(a: PadAction) = Bind(a, null)
        fun app(pkg: String) = Bind(PadAction.OPEN_OTHER, pkg)
        fun text(t: String) = Bind(PadAction.TYPE, null, t.replace('\n', ' ').take(300))
        fun macro(id: Int) = Bind(PadAction.MACRO, null, null, id)
        fun keys(k: KeyStroke) = Bind(PadAction.KEYS, null, keys = k)
        fun layout(id: Int) = Bind(PadAction.LAYOUTS, null, layout = id)
        fun parse(s: String?): Bind? = when {
            s == null -> null
            s.startsWith("app:") -> app(s.substring(4))
            s.startsWith("txt:") -> text(s.substring(4))
            s.startsWith("mac:") -> s.substring(4).toIntOrNull()?.takeIf { it > 0 }?.let { macro(it) }
            s.startsWith("key:") -> KeyStroke.parse(s.substring(4))?.let { keys(it) }
            s.startsWith("lay:") -> s.substring(4).toIntOrNull()?.takeIf { it > 0 }?.let { layout(it) }
            else -> PadAction.values().firstOrNull { it.name == s }?.let { of(it) }
        }
    }
}

object Apps {
    private val names = HashMap<String, String>()
    fun name(c: Context, pkg: String) = names.getOrPut(pkg) { runCatching { c.packageManager.getApplicationInfo(pkg, 0).loadLabel(c.packageManager).toString() }.getOrDefault(pkg.substringAfterLast('.')) }
    fun icon(c: Context, pkg: String): Drawable = runCatching { c.packageManager.getApplicationIcon(pkg) }.getOrElse { c.packageManager.defaultActivityIcon }
    fun launch(c: Context, pkg: String) = c.packageManager.getLaunchIntentForPackage(pkg) ?: c.packageManager.getLeanbackLaunchIntentForPackage(pkg)
    /** Apps que se pueden abrir, por nombre. */
    fun all(c: Context): List<android.content.pm.ApplicationInfo> = c.packageManager.queryIntentActivities(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER), 0)
        .map { it.activityInfo.applicationInfo }.distinctBy { it.packageName }.sortedBy { name(c, it.packageName).lowercase() }
}
