package com.lalocf.padcursor.service

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import com.lalocf.padcursor.core.Gear
import com.lalocf.padcursor.core.Report
import java.util.UUID

/**
 * Batería leída directo del equipo. Los controles de Xbox por Bluetooth la publican con el servicio estándar,
 * aunque Android no siempre se la pase a las apps. Necesita el permiso de dispositivos cercanos.
 */
@SuppressLint("MissingPermission")
class BluetoothBattery(private val ctx: Context, private val changed: () -> Unit) {
    private val h = Handler(Looper.getMainLooper())
    private val open = HashMap<String, BluetoothGatt>()
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val v = i.getIntExtra("android.bluetooth.device.extra.BATTERY_LEVEL", -1)
            i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)?.let { store(it, v) }
        }
    }
    private fun store(d: BluetoothDevice, v: Int) { val n = runCatching { d.name }.getOrNull() ?: return; if (v in 1..100 && Gear.bluetooth[n] != v / 100f) { Gear.bluetooth[n] = v / 100f; h.post(changed) } }

    private fun version(d: BluetoothDevice, pnp: String, text: String) { val n = runCatching { d.name }.getOrNull() ?: return; if (n !in Gear.versions) { Gear.versions[n] = "$pnp|$text"; h.post(changed) } }

    /** Lee los que Android no informa por su cuenta. */
    fun read(force: Boolean = false) {
        if (!allowed(ctx)) return
        runCatching {
            if (!registered) { ctx.registerReceiver(receiver, IntentFilter("android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"), Context.RECEIVER_EXPORTED); registered = true }
            val m = ctx.getSystemService(BluetoothManager::class.java) ?: return
            val want = Gear.all.filter { force || it.battery < 0 || it.device.name in Gear.bluetooth || (it.type == com.lalocf.padcursor.core.GearType.PAD && it.device.name !in Gear.versions) }.map { it.device.name }.toSet()
            m.getConnectedDevices(BluetoothProfile.GATT).filter { runCatching { it.name }.getOrNull() in want }.forEach { ask(it) }
        }.onFailure { Report.note("Batería por Bluetooth: $it") }
    }

    private fun ask(d: BluetoothDevice) {
        if (d.address in open) return
        val g = d.connectGatt(ctx, false, object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, state: Int) { if (state == BluetoothProfile.STATE_CONNECTED) g.discoverServices() else end(g) }
            private val todo = ArrayDeque<BluetoothGattCharacteristic>(); private var pnp = ""; private var text = ""
            private fun next(g: BluetoothGatt) { while (true) { val c = todo.removeFirstOrNull() ?: break; if (g.readCharacteristic(c)) return }; version(g.device, pnp, text); end(g) }
            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                g.getService(uuid("180F"))?.getCharacteristic(uuid("2A19"))?.let { todo.add(it) }
                // La versión solo se pregunta una vez por conexión.
                if (runCatching { g.device.name }.getOrNull() !in Gear.versions) g.getService(uuid("180A"))?.let { s -> for (x in listOf("2A50", "2A26")) s.getCharacteristic(uuid(x))?.let { todo.add(it) } }
                next(g)
            }
            override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS && value.isNotEmpty()) when (c.uuid) {
                    uuid("2A19") -> store(g.device, value[0].toInt() and 0xFF)
                    uuid("2A50") -> if (value.size >= 7) pnp = "%02x%02x".format(value[6].toInt() and 0xFF, value[5].toInt() and 0xFF)
                    uuid("2A26") -> text = String(value).filter { it.isLetterOrDigit() || it == '.' }.take(24)
                }
                next(g)
            }
        }, BluetoothDevice.TRANSPORT_LE) ?: return
        open[d.address] = g; h.postDelayed({ if (open[d.address] === g) end(g) }, 12_000)
    }
    // Cerrar esta consulta no desconecta el control: Android mantiene la conexión que ya tenía.
    private fun end(g: BluetoothGatt) { h.post { open.remove(g.device.address); runCatching { g.close() } } }
    private fun uuid(s: String) = UUID.fromString("0000$s-0000-1000-8000-00805F9B34FB")

    fun close() { h.removeCallbacksAndMessages(null); open.values.forEach { runCatching { it.close() } }; open.clear(); if (registered) runCatching { ctx.unregisterReceiver(receiver) }; registered = false }

    companion object { fun allowed(c: Context) = c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED }
}
