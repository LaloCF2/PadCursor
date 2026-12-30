package com.lalocf.padcursor.service

import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Layouts
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Profiles
import com.lalocf.padcursor.core.Report

/** Lo que se hace solo al conectar un monitor, y cómo se deja todo al quitarlo. */
class AutoStart(private val sv: PadService) {
    private val h = Handler(Looper.getMainLooper()); private var at = -1; private var volume = -1; private var profile = ""
    private val am get() = sv.getSystemService(AudioManager::class.java)

    fun arrived(display: Int) {
        if (!Prefs.autoOn || at == display) return; at = display; volume = -1; profile = ""
        h.removeCallbacksAndMessages(null)
        // DeX tarda en tener listo su escritorio.
        h.postDelayed({
            if (sv.stage?.display?.displayId != display) { at = -1; return@postDelayed }
            val did = ArrayList<String>(); val p = Prefs.autoProfile; val v = Prefs.autoVolume; val l = Prefs.autoLayout
            if (v >= 0) { volume = am.getStreamVolume(AudioManager.STREAM_MUSIC); runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * v / 100f), 0) }; did.add("volumen") }
            if (p.isNotEmpty() && p != Profiles.current && p in Profiles.names) { profile = Profiles.current; Profiles.use(p); did.add("perfil $p") }
            Report.note("Al conectar la pantalla $display: ${did.joinToString().ifEmpty { "nada" }}, acomodo $l")
            if (l > 0 && Layouts.get(l) != null) h.postDelayed({ sv.windows.open(l) }, 500) else if (did.isNotEmpty()) sv.toast("Listo: ${did.joinToString()}", R.drawable.ic_auto)
        }, 2600)
    }
    fun left(display: Int) {
        if (at != display) return; at = -1; h.removeCallbacksAndMessages(null); if (!Prefs.autoBack) return
        if (volume >= 0) runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0) }
        if (profile.isNotEmpty() && profile in Profiles.names) Profiles.use(profile)
        if (volume >= 0 || profile.isNotEmpty()) Report.note("Se quitó la pantalla: todo como antes"); volume = -1; profile = ""
    }
    fun stop() = h.removeCallbacksAndMessages(null)
}
