package com.lalocf.padcursor.service

import android.app.PendingIntent
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.lalocf.padcursor.ui.MainActivity

/** Botón en los ajustes rápidos para pausar o seguir. */
class PadTile : TileService() {
    private val refresh: () -> Unit = { update() }
    override fun onStartListening() { PadService.listen(refresh); update() }
    override fun onStopListening() { PadService.unlisten(refresh) }
    override fun onClick() {
        val s = PadService.instance
        if (s != null) s.togglePause()
        else startActivityAndCollapse(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        update()
    }
    private fun update() {
        val t = qsTile ?: return; val s = PadService.instance
        t.state = if (s?.active == true) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.subtitle = when { s == null -> "Sin activar"; s.inGame -> "En juego"; s.active -> "Activo"; else -> "En pausa" }
        t.updateTile()
    }
}
