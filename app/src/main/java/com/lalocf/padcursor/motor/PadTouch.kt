package com.lalocf.padcursor.motor

import android.os.IBinder
import android.os.Parcel
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Lee directo el pad táctil de un mando de PlayStation. Mientras lo tiene tomado, Android deja de recibirlo y ya no
 * saca su propia flecha: solo se mueve el cursor de PadCursor. Los botones y joysticks van por otro lado y no se tocan.
 */
class PadTouch(private val vendor: Int, private val product: Int, private val back: IBinder) {
    private var fd: FileDescriptor? = null; @Volatile private var open = false; private var thread: Thread? = null
    private var w = 1920; private var h = 942
    private val on = BooleanArray(5); private val x = IntArray(5); private val y = IntArray(5); private var slot = 0; private var press = false

    fun start(): String {
        var path = ""; var node = ""; var name = ""; var ok = false; var ven = -1; var pro = -1
        fun flush() { if (ok && ven == vendor && pro == product && name.endsWith("Touchpad")) node = path }
        for (l in MotorServer.shell("getevent", "-i").lines()) {
            if (l.startsWith("add device")) { flush(); path = l.substringAfter(": ").trim(); name = ""; ok = false; ven = -1; pro = -1; continue }
            val t = l.trim()
            when {
                t.startsWith("vendor") -> ven = t.substringAfter("vendor").trim().toIntOrNull(16) ?: -1
                t.startsWith("product") -> pro = t.substringAfter("product").trim().toIntOrNull(16) ?: -1
                t.startsWith("name:") -> name = t.substringAfter('"').substringBefore('"')
            }
            Regex("(0035|0036)\\s*: value -?\\d+, min -?\\d+, max (\\d+)").find(t)?.let { m -> ok = true; if (name.endsWith("Touchpad") && ven == vendor && pro == product) { if (m.groupValues[1] == "0035") w = m.groupValues[2].toInt().coerceAtLeast(1) else h = m.groupValues[2].toInt().coerceAtLeast(1) } }
        }
        flush(); if (node.isEmpty()) return "no se encontró el pad"
        val f = Os.open(node, OsConstants.O_RDONLY, 0)
        try { Os::class.java.getMethod("ioctlInt", FileDescriptor::class.java, Int::class.javaPrimitiveType).invoke(null, f, 0x40044590) } catch (e: Exception) { runCatching { Os.close(f) }; return "no se pudo tomar el pad: ${e.cause ?: e}" }
        fd = f; open = true; thread = Thread({ loop(f) }, "pad").apply { isDaemon = true; priority = Thread.MAX_PRIORITY; start() }
        return ""
    }
    private fun loop(f: FileDescriptor) {
        val raw = ByteArray(24 * 64); val b = ByteBuffer.wrap(raw).order(ByteOrder.nativeOrder()); val poll = StructPollfd().apply { fd = f; events = OsConstants.POLLIN.toShort() }
        while (open) try {
            if (Os.poll(arrayOf(poll), 250) <= 0) continue
            val n = Os.read(f, raw, 0, raw.size); if (n <= 0) break
            for (i in 0 until n / 24) {
                val type = b.getShort(i * 24 + 16).toInt(); val code = b.getShort(i * 24 + 18).toInt() and 0xFFFF; val v = b.getInt(i * 24 + 20)
                if (type == 3) when (code) { 0x2f -> slot = v.coerceIn(0, 4); 0x39 -> on[slot] = v >= 0; 0x35 -> x[slot] = v; 0x36 -> y[slot] = v }
                else if (type == 1 && code == 0x110) press = v != 0
                else if (type == 0 && code == 0) tell()
            }
        } catch (e: Exception) { break }
        if (open) { on.fill(false); press = false; tell(); open = false }   // El control se desconectó.
    }
    /** Dedos puestos y, de cada uno, en qué lugar del pad está: 0 a 1 de ancho, con la misma escala hacia abajo. */
    private fun tell() {
        val p = Parcel.obtain()
        try {
            val l = (0..4).filter { on[it] }.take(2); p.writeInt(l.size); for (i in l) { p.writeInt(i); p.writeFloat(x[i] / w.toFloat()); p.writeFloat(y[i] / w.toFloat()) }; p.writeInt(if (press) 1 else 0)
            back.transact(3, p, null, IBinder.FLAG_ONEWAY)
        } catch (_: Exception) { open = false } finally { p.recycle() }
    }
    fun close() { open = false; if (Thread.currentThread() !== thread) thread?.join(500); fd?.let { runCatching { Os.close(it) } }; fd = null }
}
