package com.lalocf.padcursor.service

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.lalocf.padcursor.R
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report

/**
 * Escribir hablando. El micrófono se abre solo cuando se le pide aquí y se cierra al terminar de hablar. Quien entiende la voz
 * es el servicio de dictado que ya trae Android; PadCursor recibe las puras palabras.
 */
class Dictation(private val sv: PadService, private val out: Out) {
    interface Out { fun hearing(level: Float, partial: String); fun said(text: String); fun ended() }
    private var mic: SpeechRecognizer? = null; private val h = Handler(Looper.getMainLooper()); private var tries = 0; private var any = false
    val on get() = mic != null
    fun toggle() { if (on) finish() else start() }
    fun start() {
        if (on) return
        if (!SpeechRecognizer.isRecognitionAvailable(sv)) { ask(true); return }
        if (sv.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { ask(false); return }
        tries = 0; any = false; Report.note("Dictado: empieza"); listen()
    }
    /** Con [window] se usa la ventana de voz de Android, que no necesita el permiso. */
    private fun ask(window: Boolean) { runCatching { sv.startActivity(Intent(sv, com.lalocf.padcursor.ui.AskMic::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION).putExtra("ventana", window)) }.onFailure { Report.note("Dictado: $it") } }
    private fun listen() {
        val r = runCatching { SpeechRecognizer.createSpeechRecognizer(sv) }.getOrNull() ?: run { ask(true); return }; mic = r; out.hearing(0f, "")
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(b: Bundle?) { if (mic === r) out.hearing(0.1f, "") }
            override fun onRmsChanged(v: Float) { if (mic === r) out.hearing(((v + 2f) / 12f).coerceIn(0f, 1f), last) }
            override fun onPartialResults(b: Bundle?) { if (mic === r) { text(b)?.let { last = it }; out.hearing(0.5f, last) } }
            override fun onResults(b: Bundle?) { if (mic !== r) return; val t = text(b) ?: last; last = ""; drop(); if (t.isNotBlank()) { any = true; out.said(tidy(t)) }; if (stopping || t.isBlank()) end() else h.post { if (!stopping) listen() } }
            override fun onError(e: Int) { if (mic !== r) return; val t = last; last = ""; drop(); Report.note("Dictado: aviso $e"); if (t.isNotBlank()) { any = true; out.said(tidy(t)) }
                when (e) { SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> { end(); ask(true); return }; SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> sv.toast("El dictado de Android necesita internet, o bajar tu idioma", R.drawable.ic_mic); SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT -> if (tries++ < 2 && !stopping) { h.postDelayed({ listen() }, 300); return }; SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> if (!any) sv.toast("No te escuché", R.drawable.ic_mic); else -> sv.toast("El dictado no pudo seguir", R.drawable.ic_mic) }; end() }
            override fun onBeginningOfSpeech() {}; override fun onBufferReceived(b: ByteArray?) {}; override fun onEndOfSpeech() {}; override fun onEvent(t: Int, b: Bundle?) {}
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang).putExtra("android.speech.extra.ENABLE_FORMATTING", "quality")
        runCatching { r.startListening(i) }.onFailure { drop(); ask(true) }
    }
    private var last = ""; private var stopping = false
    private fun text(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }
    private fun drop() { val r = mic; mic = null; runCatching { r?.destroy() } }
    /** Ya no escuches, pero escribe lo que alcanzaste a oír. */
    fun finish() { val r = mic ?: return; stopping = true; runCatching { r.stopListening() }; h.postDelayed({ if (mic === r) { val t = last; drop(); if (t.isNotBlank()) out.said(tidy(t)); end() } }, 1500) }
    fun cancel() { if (!on) return; last = ""; drop(); end() }
    private fun end() { stopping = false; last = ""; out.ended() }
    companion object {
        val lang get() = Prefs.talkLang.ifEmpty { java.util.Locale.getDefault().toLanguageTag() }
        /** Lo que se dice para acomodar el texto. */
        fun tidy(t: String): String { var s = t.trim(); for ((a, b) in listOf("\\s*\\bpunto y aparte\\b\\.?\\s*" to ".\n", "\\s*\\b(nueva línea|nuevo renglón)\\b\\.?\\s*" to "\n", "\\s*\\bpunto y seguido\\b\\.?\\s*" to ". ", "\\s*\\bsigno de interrogación\\b\\.?" to "?")) s = s.replace(Regex(a, RegexOption.IGNORE_CASE), b); return s }
    }
}
