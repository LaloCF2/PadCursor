package com.lalocf.padcursor.service

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/** TEMPORAL: dice qué está haciendo la app cuando se traba. */
object Vigia {
    private var t: Thread? = null
    fun start() {
        if (t != null) return
        val h = Handler(Looper.getMainLooper())
        t = Thread {
            while (true) {
                val at = SystemClock.uptimeMillis(); var ok = false; h.post { ok = true }; var said = 0
                while (!ok) { Thread.sleep(20); val w = SystemClock.uptimeMillis() - at; if (w > 160 + said * 400 && said < 8) { said++; android.util.Log.i("Vigia", "$w ms: " + Looper.getMainLooper().thread.stackTrace.take(26).joinToString(" < ") { it.className.substringAfterLast('.') + "." + it.methodName + ":" + it.lineNumber }) } }
                if (said > 0) android.util.Log.i("Vigia", "trabado ${SystemClock.uptimeMillis() - at} ms")
                Thread.sleep(60)
            }
        }.apply { isDaemon = true; start() }
    }
}
