package com.lalocf.padcursor.service

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.lalocf.padcursor.core.Report

/** Hace que este equipo se presente por Bluetooth como un ratón con teclado, para manejar otro desde aquí. No hace falta instalarle nada al otro. */
@SuppressLint("MissingPermission")
class HidLink(private val ctx: Context, private val changed: () -> Unit) {
    enum class State { OFF, READY, CALLING, ON, FAILED }
    var state = State.OFF; private set
    var why = ""; private set
    var device: BluetoothDevice? = null; private set
    private val h = Handler(Looper.getMainLooper()); private val bt: BluetoothAdapter? = ctx.getSystemService(BluetoothManager::class.java)?.adapter; private var hid: BluetoothHidDevice? = null; private var open = false
    private fun put(s: State, w: String = "") { h.post { if (open) { if (state != s || w != why) { state = s; why = w; Report.note("Otro equipo: $s $w"); changed() } } } }
    fun start() {
        if (open) return; open = true; val a = bt; if (a == null) { put(State.FAILED, "Este equipo no tiene Bluetooth."); return }; if (!a.isEnabled) { put(State.FAILED, "Prende el Bluetooth de este equipo."); return }
        val ok = runCatching { a.getProfileProxy(ctx, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(p: Int, x: BluetoothProfile) { if (!open) { a.closeProfileProxy(p, x); return }; hid = x as BluetoothHidDevice; register() }
            override fun onServiceDisconnected(p: Int) { hid = null; put(State.OFF) }
        }, BluetoothProfile.HID_DEVICE) }.getOrDefault(false)
        if (!ok) put(State.FAILED, "Este equipo no permite hacerse pasar por ratón y teclado.") else h.postDelayed({ if (open && state == State.OFF) put(State.FAILED, "Android no contestó. Apaga y prende el Bluetooth y vuelve a intentar.") }, 7000)
    }
    private fun register() {
        val sdp = BluetoothHidDeviceAppSdpSettings("PadCursor", "Control como ratón y teclado", "LaloCF", BluetoothHidDevice.SUBCLASS1_COMBO, MAP)
        runCatching { hid?.registerApp(sdp, null, null, { it.run() }, back) }.onSuccess { if (it != true) put(State.FAILED, "Otra app está usando esa función del Bluetooth.") }.onFailure { put(State.FAILED, "Android no lo permitió.") }
    }
    private val back = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(d: BluetoothDevice?, on: Boolean) { h.post { if (!open) return@post; if (!on) { device = null; put(State.OFF) } else { val now = hid?.connectedDevices?.firstOrNull(); if (now != null) { device = now; put(State.ON) } else put(State.READY) } } }
        override fun onConnectionStateChanged(d: BluetoothDevice, s: Int) { h.post { when (s) { BluetoothProfile.STATE_CONNECTED -> { device = d; put(State.ON) }; BluetoothProfile.STATE_CONNECTING -> { device = d; put(State.CALLING) }; BluetoothProfile.STATE_DISCONNECTED -> if (device == null || device == d) { val was = state; device = null; put(State.READY, if (was == State.CALLING) "No contestó. Revisa que esté prendido, cerca y vinculado." else "") } } } }
        override fun onGetReport(d: BluetoothDevice, type: Byte, id: Byte, size: Int) { runCatching { hid?.replyReport(d, type, id, ByteArray(if (id.toInt() == 1) 7 else if (id.toInt() == 2) 8 else 2)) } }
        override fun onSetReport(d: BluetoothDevice, type: Byte, id: Byte, data: ByteArray) { runCatching { hid?.reportError(d, BluetoothHidDevice.ERROR_RSP_SUCCESS) } }
    }
    fun call(d: BluetoothDevice) { device = d; put(State.CALLING); if (runCatching { hid?.connect(d) }.getOrNull() != true) { device = null; put(State.READY, "No se pudo llamar a ese equipo.") } else h.postDelayed({ if (state == State.CALLING && device == d) { runCatching { hid?.disconnect(d) }; device = null; put(State.READY, "No contestó. Revisa que esté prendido, cerca y vinculado.") } }, 14_000) }
    fun hang() { device?.let { d -> release(); runCatching { hid?.disconnect(d) } } }
    /** Equipos ya vinculados que podrían recibir un ratón: computadoras, teléfonos, tablets y teles. */
    fun known(): List<BluetoothDevice> = runCatching { bt?.bondedDevices.orEmpty().filter { d -> val m = d.bluetoothClass?.majorDeviceClass ?: 0; m == 0x100 || m == 0x200 || m == 0x1F00 || m == 0x000 || m == 0x300 || (m == 0x400 && d.bluetoothClass?.deviceClass in listOf(0x43C, 0x440, 0x430)) }.sortedBy { it.name.orEmpty() } }.getOrDefault(emptyList())
    val myName get() = runCatching { bt?.name }.getOrNull().orEmpty()

    // ---- Lo que se manda
    private var buttons = 0; private var fx = 0f; private var fy = 0f; private var fw = 0f; private var fh = 0f
    private fun send(id: Int, b: ByteArray) { val d = device ?: return; if (state == State.ON) runCatching { hid?.sendReport(d, id, b) } }
    fun mouse(dx: Float, dy: Float, wheel: Float = 0f, side: Float = 0f) { fx += dx; fy += dy; fw += wheel; fh += side; val x = fx.toInt().coerceIn(-2000, 2000); val y = fy.toInt().coerceIn(-2000, 2000); val w = fw.toInt().coerceIn(-20, 20); val s = fh.toInt().coerceIn(-20, 20); if (x == 0 && y == 0 && w == 0 && s == 0) return; fx -= x; fy -= y; fw -= w; fh -= s; report(x, y, w, s) }
    private fun report(x: Int, y: Int, w: Int, s: Int) = send(1, byteArrayOf(buttons.toByte(), x.toByte(), (x shr 8).toByte(), y.toByte(), (y shr 8).toByte(), w.toByte(), s.toByte()))
    /** 1 izquierdo, 2 derecho, 4 el de en medio. */
    fun button(b: Int, down: Boolean) { buttons = if (down) buttons or b else buttons and b.inv(); report(0, 0, 0, 0) }
    fun click(b: Int) { button(b, true); h.postDelayed({ button(b, false) }, 30) }
    fun key(code: Int, mods: Int, down: Boolean) = send(2, if (down) byteArrayOf(mods.toByte(), 0, code.toByte(), 0, 0, 0, 0, 0) else ByteArray(8))
    fun tap(code: Int, mods: Int = 0) { key(code, mods, true); h.postDelayed({ key(0, 0, false) }, 24) }
    fun media(use: Int) { send(3, byteArrayOf(use.toByte(), (use shr 8).toByte())); h.postDelayed({ send(3, ByteArray(2)) }, 40) }
    private fun release() { buttons = 0; report(0, 0, 0, 0); key(0, 0, false); send(3, ByteArray(2)) }
    private val line = ArrayDeque<IntArray>(); private var typing = false
    val writing get() = typing
    /** Escribe un texto letra por letra, como si alguien lo tecleara. Regresa lo que ese teclado no puede escribir. */
    fun type(t: String, spanish: Boolean): String { val miss = StringBuilder(); for (ch in t) { val k = Keys.of(ch, spanish); if (k == null) miss.append(ch) else line.addAll(k) }; if (!typing) { typing = true; next() }; return miss.toString() }
    private fun next() { val k = line.removeFirstOrNull(); if (k == null || state != State.ON) { line.clear(); typing = false; return }; key(k[0], k[1], true); h.postDelayed({ key(0, 0, false); h.postDelayed({ next() }, 9) }, 12) }
    fun close() { if (!open) return; release(); open = false; h.removeCallbacksAndMessages(null); val x = hid; hid = null; if (x != null) { runCatching { device?.let { x.disconnect(it) } }; runCatching { x.unregisterApp() }; runCatching { bt?.closeProfileProxy(BluetoothProfile.HID_DEVICE, x) } }; device = null; state = State.OFF }

    private companion object {
        /** La ficha con que se presenta: ratón (1), teclado (2) y botones de medios (3). */
        val MAP = intArrayOf(
            0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x85, 0x01, 0x09, 0x01, 0xA1, 0x00, 0x05, 0x09, 0x19, 0x01, 0x29, 0x05, 0x15, 0x00, 0x25, 0x01, 0x95, 0x05, 0x75, 0x01, 0x81, 0x02, 0x95, 0x01, 0x75, 0x03, 0x81, 0x01,
            0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x16, 0x01, 0xF8, 0x26, 0xFF, 0x07, 0x75, 0x10, 0x95, 0x02, 0x81, 0x06, 0x09, 0x38, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x01, 0x81, 0x06, 0x05, 0x0C, 0x0A, 0x38, 0x02, 0x95, 0x01, 0x81, 0x06, 0xC0, 0xC0,
            0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, 0x02, 0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x08, 0x81, 0x02, 0x95, 0x01, 0x75, 0x08, 0x81, 0x01, 0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x26, 0xFF, 0x00, 0x05, 0x07, 0x19, 0x00, 0x2A, 0xFF, 0x00, 0x81, 0x00, 0xC0,
            0x05, 0x0C, 0x09, 0x01, 0xA1, 0x01, 0x85, 0x03, 0x15, 0x00, 0x26, 0xFF, 0x03, 0x19, 0x00, 0x2A, 0xFF, 0x03, 0x75, 0x10, 0x95, 0x01, 0x81, 0x00, 0xC0,
        ).map { it.toByte() }.toByteArray()
    }
}

/** De una letra a las teclas que hay que presionar, según cómo tenga puesto su teclado el otro equipo. */
object Keys {
    private const val S = 2; private const val ALT = 0x40; private const val DEAD = 0x2F
    private val us = HashMap<Char, IntArray>(); private val es = HashMap<Char, IntArray>()
    init {
        for (c in 'a'..'z') { us[c] = intArrayOf(4 + (c - 'a'), 0); us[c.uppercaseChar()] = intArrayOf(4 + (c - 'a'), S) }; for (c in '1'..'9') us[c] = intArrayOf(0x1E + (c - '1'), 0); us['0'] = intArrayOf(0x27, 0); us[' '] = intArrayOf(0x2C, 0); us['\n'] = intArrayOf(0x28, 0); us['\t'] = intArrayOf(0x2B, 0); es.putAll(us)
        fun put(m: HashMap<Char, IntArray>, mod: Int, vararg p: Pair<Char, Int>) { for ((c, k) in p) m[c] = intArrayOf(k, mod) }
        put(us, 0, '-' to 0x2D, '=' to 0x2E, '[' to 0x2F, ']' to 0x30, '\\' to 0x31, ';' to 0x33, '\'' to 0x34, '`' to 0x35, ',' to 0x36, '.' to 0x37, '/' to 0x38)
        put(us, S, '!' to 0x1E, '@' to 0x1F, '#' to 0x20, '$' to 0x21, '%' to 0x22, '^' to 0x23, '&' to 0x24, '*' to 0x25, '(' to 0x26, ')' to 0x27, '_' to 0x2D, '+' to 0x2E, '{' to 0x2F, '}' to 0x30, '|' to 0x31, ':' to 0x33, '"' to 0x34, '~' to 0x35, '<' to 0x36, '>' to 0x37, '?' to 0x38)
        // Español de Latinoamérica.
        put(es, 0, '|' to 0x35, '\'' to 0x2D, '¿' to 0x2E, '+' to 0x30, '}' to 0x31, 'ñ' to 0x33, '{' to 0x34, ',' to 0x36, '.' to 0x37, '-' to 0x38, '<' to 0x64)
        put(es, S, '°' to 0x35, '!' to 0x1E, '"' to 0x1F, '#' to 0x20, '$' to 0x21, '%' to 0x22, '&' to 0x23, '/' to 0x24, '(' to 0x25, ')' to 0x26, '=' to 0x27, '?' to 0x2D, '¡' to 0x2E, '*' to 0x30, ']' to 0x31, 'Ñ' to 0x33, '[' to 0x34, ';' to 0x36, ':' to 0x37, '_' to 0x38, '>' to 0x64)
        put(es, ALT, '@' to 0x14, '\\' to 0x2D, '~' to 0x30, '^' to 0x34, '`' to 0x31)
    }
    fun of(c: Char, spanish: Boolean): List<IntArray>? {
        if (spanish) { es[c]?.let { return listOf(it) }; val i = "áéíóúÁÉÍÓÚ".indexOf(c); if (i >= 0) return listOf(intArrayOf(DEAD, 0), es["aeiouAEIOU"[i]]!!); if (c == 'ü' || c == 'Ü') return listOf(intArrayOf(DEAD, S), es[if (c == 'ü') 'u' else 'U']!!); return null }
        us[c]?.let { return listOf(it) }; val i = "áéíóúüñÁÉÍÓÚÜÑ".indexOf(c); return if (i >= 0) listOf(us["aeiouunAEIOUUN"[i]]!!) else null
    }
}
