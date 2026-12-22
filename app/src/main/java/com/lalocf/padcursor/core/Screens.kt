package com.lalocf.padcursor.core

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.WindowManager

object Screens {
    /** Pantallas que se pueden usar: encendidas y que no sean privadas de otra app. */
    fun all(ctx: Context): List<Display> = ctx.getSystemService(DisplayManager::class.java).displays
        .filter { it.displayId == Display.DEFAULT_DISPLAY || (it.state != Display.STATE_OFF && it.flags and Display.FLAG_PRIVATE == 0) }

    /** Tamaño actual, ya con la resolución y el giro que tenga puestos. */
    fun size(ctx: Context, d: Display): Rect =
        ctx.applicationContext.createDisplayContext(d).getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds

    fun kind(ctx: Context, d: Display): ScreenKind {
        val tv = ctx.getSystemService(UiModeManager::class.java).currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        if (tv || d.displayId != Display.DEFAULT_DISPLAY) return ScreenKind.BIG
        // Se usa el tamaño real de la pantalla y no el de la ventana, para que DeX en la tablet siga siendo tablet.
        val density = ctx.applicationContext.createDisplayContext(d).resources.configuration.densityDpi / 160f
        val sw = size(ctx, d).let { minOf(it.width(), it.height()) } / density
        return if (sw >= 600) ScreenKind.TABLET else ScreenKind.PHONE
    }
}
