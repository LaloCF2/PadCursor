package com.lalocf.padcursor.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import com.lalocf.padcursor.R
import com.lalocf.padcursor.service.Dictation
import com.lalocf.padcursor.service.PadService

/** Ventana invisible que solo sirve para que Android pregunte por el micrófono, la primera vez que se pide dictar. */
class AskMic : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); if (b != null) return
        if (intent.getBooleanExtra("ventana", false)) window() else requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
    }
    private fun window() { runCatching { @Suppress("DEPRECATION") startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, Dictation.lang), 2) }.onFailure { PadService.instance?.toast("Este equipo no trae dictado por voz", R.drawable.ic_mic); finish() } }
    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(c, p, r); val ok = r.firstOrNull() == PackageManager.PERMISSION_GRANTED
        // Sin el permiso todavía se puede: Android abre su propia ventana de voz.
        if (!ok) { window(); return }
        finish(); Handler(Looper.getMainLooper()).postDelayed({ PadService.instance?.dictate() }, 450)
    }
    @Deprecated("Deprecated in Java") override fun onActivityResult(c: Int, r: Int, d: Intent?) { @Suppress("DEPRECATION") super.onActivityResult(c, r, d); val t = d?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull(); finish(); if (r == RESULT_OK && !t.isNullOrBlank()) Handler(Looper.getMainLooper()).postDelayed({ PadService.instance?.dictated(t) }, 500) }
}
