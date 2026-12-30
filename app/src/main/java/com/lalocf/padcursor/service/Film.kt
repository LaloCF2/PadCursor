package com.lalocf.padcursor.service

import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.content.pm.ApplicationInfo
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Dir
import com.lalocf.padcursor.core.Pad
import com.lalocf.padcursor.core.PadAction
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report

/** Modo película: con un video a toda la pantalla, el cursor se quita, la luz baja y los botones manejan el video. */
class Film(private val sv: PadService) {
    private val h = Handler(Looper.getMainLooper())
    var on = false; private set
    private var peek = 0L; private var may = false; private var forced = false; private var skip = false; private var told = ""
    /** Se movió el joystick: el cursor regresa un momento y los botones vuelven a lo suyo. */
    val peeking get() = SystemClock.uptimeMillis() < peek
    /** Los botones son del video. */
    val takes get() = on && !peeking && Prefs.filmKeys
    val dark get() = on && Prefs.filmLight

    fun entered(pkg: String) { may = candidate(sv, pkg); forced = false; skip = false; h.removeCallbacks(look); if (on) set(false); if (may) h.postDelayed(look, 900) }
    fun changed() { if (may) { h.removeCallbacks(look); h.postDelayed(look, 250) } }
    private val look = object : Runnable {
        override fun run() {
            val s = sv.stage ?: return
            if (!may) return; h.postDelayed(this, if (on) 1200 else 2500)
            if (forced) return
            val full = Prefs.film && sv.active && Pad.connected && s.immersed(); if (!full) skip = false
            if (!full) { if (on) set(false) } else if (!on && !skip && sv.getSystemService(AudioManager::class.java).let { it.isMusicActive || it.isMusicActiveRemotely() }) set(true)
        }
    }
    private fun AudioManager.isMusicActiveRemotely() = activePlaybackConfigurations.any { it.audioAttributes.contentType == android.media.AudioAttributes.CONTENT_TYPE_MOVIE }
    private fun set(v: Boolean) {
        if (on == v) return; on = v; Report.note("Modo película: ${if (v) "entra" else "sale"}"); sv.filmChanged()
        if (v && told != sv.foreground) { told = sv.foreground; sv.toast("Modo película. ${Pad.kind.name(PadButton.A)}: pausa", R.drawable.ic_film) }
    }
    fun toggle() { if (on) { set(false); forced = false; skip = true; sv.toast("Modo película apagado", R.drawable.ic_film) } else { may = true; forced = true; told = ""; h.removeCallbacks(look); set(true) } }
    fun moved() { if (on) { val was = peeking; peek = SystemClock.uptimeMillis() + 2600; if (!was) sv.filmChanged(); h.removeCallbacks(rest); h.postDelayed(rest, 2650) } }
    private val rest = Runnable { if (on && !peeking) sv.filmChanged() }
    fun stop() { h.removeCallbacksAndMessages(null); on = false }

    /** Qué hace cada botón con el video; null lo deja como siempre. */
    fun key(b: PadButton): PadAction? = when (b) {
        PadButton.A, PadButton.PAD -> PadAction.PLAY_PAUSE; PadButton.X -> PadAction.MUTE; PadButton.LB -> PadAction.REWIND; PadButton.RB -> PadAction.FORWARD
        PadButton.LT -> PadAction.PREVIOUS; PadButton.RT -> PadAction.NEXT; else -> null
    }
    fun dir(d: Dir) = when (d) { Dir.LEFT -> PadAction.REWIND; Dir.RIGHT -> PadAction.FORWARD; Dir.UP -> PadAction.VOL_UP; Dir.DOWN -> PadAction.VOL_DOWN }

    companion object {
        private val KNOWN = Regex("youtube|netflix|twitch|\\bvlc\\b|mxtech|mxplayer|primevideo|avod|disney|hbo|\\bmax\\b|crunchyroll|\\bvix\\b|pluto|tubi|plex|kodi|jellyfin|stremio|video|movie|cinema|anime|kick\\.|vimeo|dailymotion|clarovideo|paramount|appletv|atve|tv\\.apple|iptv|smarttube|newpipe|revanced|chrome|sbrowser|firefox|opera|brave|emmx|vivaldi|gallery3d|google\\.android\\.apps\\.photos", RegexOption.IGNORE_CASE)
        fun candidate(sv: android.content.Context, pkg: String): Boolean {
            Prefs.appFilm(pkg)?.let { return it }
            return KNOWN.containsMatchIn(pkg) || runCatching { sv.packageManager.getApplicationInfo(pkg, 0).category == ApplicationInfo.CATEGORY_VIDEO }.getOrDefault(false)
        }
    }
}
