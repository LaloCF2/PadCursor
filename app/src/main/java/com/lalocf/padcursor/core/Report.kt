package com.lalocf.padcursor.core

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.InputDevice
import android.view.MotionEvent
import com.lalocf.padcursor.motor.Motor
import com.lalocf.padcursor.service.PadService
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/** Informe para copiar y mandar cuando algo falle. No incluye nada de lo que se escribe. */
object Report {
    private val notes = ArrayDeque<String>()
    fun note(s: String) {
        android.util.Log.i("PadCursor", s)
        synchronized(notes) { notes.addLast(s); while (notes.size > 60) notes.removeFirst() }
    }

    fun installCrashHandler(ctx: Context) {
        val file = File(ctx.filesDir, "crash.txt")
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { val w = StringWriter(); e.printStackTrace(PrintWriter(w)); file.writeText(w.toString().take(6000)) }
            prev?.uncaughtException(t, e)
        }
    }

    fun build(ctx: Context): String = buildString {
        val v = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
        appendLine("PadCursor $v en ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Pantallas:")
        ctx.getSystemService(DisplayManager::class.java).displays.forEach { d ->
            appendLine("  ${d.displayId}: ${d.name}, ${d.mode.physicalWidth}x${d.mode.physicalHeight}, ${d.refreshRate.toInt()} Hz, estado ${d.state}, flags ${d.flags}")
        }
        appendLine("Controles:")
        InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }.filter { Pad.isPad(it) }.forEach { d ->
            appendLine("  ${d.name} (${"%04x:%04x".format(d.vendorId, d.productId)})")
            appendLine("  ejes: " + d.motionRanges.joinToString { MotionEvent.axisToString(it.axis) })
        }
        appendLine("Equipos: " + Gear.all.joinToString { "${it.type.title} ${it.name}" + (it.batteryText?.let { b -> " $b" } ?: "") + if (it.on) "" else " (apagado)" }.ifEmpty { "ninguno" })
        PadService.instance?.let { s -> appendLine("Modo avanzado: ${Motor.state}, cursor ${Prefs.pointer}, clic ${Prefs.clickAs}, puente ${if (s.bridging) "activo" else s.bridgeError ?: "apagado"}. Rendimiento ${Prefs.perf}, fresco ${s.cool}") }
        if (Pad.connected) {
            val id = Pad.idOf(Pad.device)
            appendLine("  en uso: ${Pad.detectedKind}, ${Pad.abilities()}, ${Pad.rate.toInt()} avisos por segundo")
            appendLine("  calibración: ${Prefs.sticks(id)?.joinToString { "%.2f".format(it) } ?: "no"}, zona muerta ${Prefs.deadzone}, sensación ${Prefs.touchy}")
            LedKey.values().mapNotNull { k -> Prefs.ledMix(id, k)?.let { m -> "${k.title} " + m.joinToString("/") { "%.2f".format(it) } } }.takeIf { it.isNotEmpty() }?.let { appendLine("  colores igualados: " + it.joinToString()) }
            Usage.leftText(id)?.let { appendLine("  batería: $it") }
        }
        appendLine("Luz de Xbox por cable: ${com.lalocf.padcursor.service.XboxLight.state}, error ${com.lalocf.padcursor.service.XboxLight.error ?: "ninguno"}")
        appendLine("Atajos: " + Prefs.combos.joinToString { it.keys.joinToString("+") + " " + it.bind.action.name }.ifEmpty { "ninguno" })
        appendLine("Botones sobre juegos: ${if (Prefs.touchMap) "sí" else "no"}, en ${Prefs.touchApps().joinToString().ifEmpty { "ninguno" }}, retraso ${com.lalocf.padcursor.service.PadService.instance?.touchLag?.takeIf { it >= 0 }?.let { "${Math.round(it)} ms" } ?: "sin medir"}")
        appendLine("Macros: ${if (Prefs.macros) "sí" else "no"}, ${Macros.all.size}. Lupa: ${Prefs.lens}. Control en pantalla: ${Prefs.padView}")
        appendLine("Dos controles: ${Prefs.twoPads}, ${Pad.all.size} conectados. Botones cambiados: ${if (Prefs.swaps) "sí" else "no"}, en ${Prefs.swapApps().joinToString().ifEmpty { "ninguno" }}. Botones por app: ${Prefs.keyApps().joinToString().ifEmpty { "ninguna" }}")
        appendLine("Acomodos: ${Layouts.all.size}. Teclado: ${Prefs.kbMode}, ondas ${Prefs.waves}")
        appendLine("Joysticks en juegos: ${if (Prefs.tunes) "sí" else "no"}, en ${Prefs.tuneApps().joinToString().ifEmpty { "ninguno" }}. Panel ${Prefs.gamePanel}. Película ${Prefs.film}, luz ${Prefs.filmLight}. Avisos ${if (Prefs.alerts) Prefs.alertApps().size else "no"}. Al conectar ${Prefs.autoOn}")
        appendLine("Controles guardados: ${PerPad.all.joinToString { it.name + " " + (PerPad.firmware(it.id) ?: "") }.ifEmpty { "ninguno" }}. LED vistos: ${Prefs.ledSeen(Pad.idOf(Pad.device)) ?: "sin probar"}")
        appendLine("Perfil: ${Profiles.current.ifEmpty { "ninguno" }}")
        appendLine("Notas:")
        synchronized(notes) { notes.forEach { appendLine("  $it") } }
        val crash = File(ctx.filesDir, "crash.txt")
        if (crash.exists()) { appendLine("Último cierre inesperado:"); appendLine(crash.readText()) }
    }
}
