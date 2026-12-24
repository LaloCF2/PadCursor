package com.lalocf.padcursor.service

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.motor.Motor
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

/**
 * Luz del logo de los controles de Xbox. El control solo acepta esta orden por cable: por Bluetooth su programa interno no la
 * tiene. Para mandarla hay que quitarle el control a Android un instante; al devolverlo sigue funcionando igual, con la luz
 * como se dejó, hasta que se desconecta el cable.
 */
object XboxLight {
    enum class State { NONE, ASK, READY }
    private const val ACTION = "com.lalocf.padcursor.USB"
    private const val MAX = 47   // Tope que marca la especificación de Microsoft.
    private lateinit var ctx: Context
    private val usb get() = ctx.getSystemService(UsbManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }
    /** Mientras se le habla al control, Android lo ve irse y volver: no es una desconexión de verdad. */
    @Volatile var busyUntil = 0L; private set
    val busy get() = SystemClock.uptimeMillis() < busyUntil
    private var done: String? = null; private var asked: String? = null; private var seq = 0
    var error: String? = null; private set

    fun init(c: Context) {
        ctx = c.applicationContext
        ctx.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.action == UsbManager.ACTION_USB_DEVICE_DETACHED && device() == null) { done = null; asked = null }
                if (i.action == ACTION || i.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) refresh()
                listeners.forEach { it() }
            }
        }, IntentFilter(ACTION).apply { addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED); addAction(UsbManager.ACTION_USB_DEVICE_DETACHED) }, Context.RECEIVER_NOT_EXPORTED)
    }

    private fun face(d: UsbDevice) = (0 until d.interfaceCount).map { d.getInterface(it) }.firstOrNull { it.interfaceClass == 0xFF && it.interfaceSubclass == 0x47 && it.interfaceProtocol == 0xD0 }
    fun device(): UsbDevice? = runCatching { usb.deviceList.values.firstOrNull { it.vendorId == 0x045e && face(it) != null } }.getOrNull()
    val state: State get() { val d = device() ?: return State.NONE; return if (usb.hasPermission(d)) State.READY else State.ASK }

    fun ask() {
        val d = device() ?: return
        val i = PendingIntent.getBroadcast(ctx, 0, Intent(ACTION).setPackage(ctx.packageName), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        runCatching { usb.requestPermission(d, i) }.onFailure { Report.note("Permiso USB: $it") }
    }
    /** Al conectar el cable vuelve a poner la luz elegida. */
    fun refresh() {
        if (!Prefs.xboxOn) return
        val d = device() ?: return
        if (usb.hasPermission(d)) { if (done != d.deviceName) apply() }
        else if (asked != d.deviceName) { asked = d.deviceName; if (Motor.ready && Motor.usbGrant(d.deviceName) == "ok") apply() else ask() }
    }

    private val send = Runnable { push() }
    /** Junta los cambios seguidos de la barra en uno solo. */
    fun apply() { main.removeCallbacks(send); main.postDelayed(send, 350) }

    /** Orden 0x0A del protocolo de Xbox: tipo de luz y brillo. */
    fun packet(n: Int, level: Float, mode: Int): ByteArray {
        val v = Math.round(level.coerceIn(0f, 1f) * MAX)
        return byteArrayOf(0x0A, 0x20, n.toByte(), 3, 0, (if (v == 0) 0 else mode).toByte(), v.toByte())
    }
    private fun push() {
        val d = device() ?: return; if (!usb.hasPermission(d)) return
        val data = packet(seq % 255 + 1, Prefs.xboxLevel, Prefs.xboxGlow.code); seq++
        busyUntil = SystemClock.uptimeMillis() + 3500; done = d.deviceName
        worker.execute {
            val bad = runCatching {
                val f = face(d)!!; val out = (0 until f.endpointCount).map { f.getEndpoint(it) }.first { it.direction == UsbConstants.USB_DIR_OUT }
                val c = usb.openDevice(d) ?: return@runCatching "Android no dejó abrirlo"
                try {
                    if (!c.claimInterface(f, true)) return@runCatching "Android no lo soltó"
                    val n = c.bulkTransfer(out, data, data.size, 800); c.releaseInterface(f)
                    if (n == data.size) null else "el control no contestó"
                } finally { c.close() }
            }.getOrElse { it.toString() }
            main.post { error = bad; Report.note("Luz de Xbox: " + (bad ?: "brillo ${data[6]} de $MAX, tipo ${data[5]}")); listeners.forEach { it() } }
        }
    }
}
