package com.lalocf.padcursor.core

import android.content.Context
import android.graphics.drawable.Drawable

/** Lo que se le asigna a un botón o a un espacio de la rueda: una acción o abrir una app. */
class Bind private constructor(val action: PadAction, val app: String?) {
    val key get() = if (app != null) "app:$app" else action.name
    fun title(c: Context) = if (app != null) Apps.name(c, app) else action.title
    fun short(c: Context) = title(c).substringBefore(" (")
    /** Los íconos de las apps traen su color; los de las acciones se pintan. */
    fun icon(c: Context): Drawable = if (app != null) Apps.icon(c, app) else c.getDrawable(action.icon)!!.mutate()
    override fun equals(other: Any?) = other is Bind && other.key == key
    override fun hashCode() = key.hashCode()

    companion object {
        fun of(a: PadAction) = Bind(a, null)
        fun app(pkg: String) = Bind(PadAction.OPEN_OTHER, pkg)
        fun parse(s: String?): Bind? = when {
            s == null -> null
            s.startsWith("app:") -> app(s.substring(4))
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
