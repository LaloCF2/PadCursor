package com.lalocf.padcursor.motor

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.os.SystemClock
import android.view.InputDevice

/**
 * Apagar un control por Bluetooth y dejar todo listo para que vuelva solo.
 *
 * Cuando es el teléfono el que corta, Android quita al control de la lista de los que pueden llamar de vuelta. Un Xbox
 * (Bluetooth de bajo consumo) se queda entonces llamando sin que nadie le conteste. La cura es pedirle a Android que lo
 * conecte ya que esté apagado: lo busca un rato y, si no aparece, lo deja en esa lista hasta que lo prendan.
 */
@SuppressLint("MissingPermission")
class PadLink {
    @Suppress("DEPRECATION")
    private val adapter: BluetoothAdapter? by lazy {
        // Este proceso no nace como una app: hay que prepararle el acceso al Bluetooth.
        runCatching { val m = Class.forName("android.os.BluetoothServiceManager").getDeclaredConstructor().apply { isAccessible = true }.newInstance(); Class.forName("android.bluetooth.BluetoothFrameworkInitializer").methods.first { it.name == "setBluetoothServiceManager" }.invoke(null, m) }
        BluetoothAdapter.getDefaultAdapter()
    }
    private fun call(d: BluetoothDevice, what: String): Any? = d.javaClass.getMethod(what).invoke(d)
    private fun ok(r: Any?) = r == 0 || r == true
    private fun linked(d: BluetoothDevice) = runCatching { call(d, "isConnected") == true }.getOrDefault(false)

    /** Regresa "ok|dirección", o el motivo. */
    fun off(id: Int, back: Boolean): String {
        val bt = adapter ?: return "este equipo no tiene Bluetooth"
        if (!bt.isEnabled) return "el Bluetooth está apagado"
        val i = InputDevice.getDevice(id) ?: return "ya no está conectado"
        val at = (i.javaClass.getMethod("getBluetoothAddress").invoke(i) as String?)?.uppercase() ?: return "está conectado por cable o con receptor"
        val d = bt.getRemoteDevice(at); stop(); val r = call(d, "disconnect"); if (!ok(r)) return "Android contestó $r"
        if (back) arm(d); return "ok|$at"
    }

    // ---- Esperar a que de verdad esté apagado y dejarle la puerta abierta
    @Volatile private var job: Thread? = null
    /** 0 = nada pendiente, 1 = esperando a que se apague, 2 = ya se puede prender. */
    @Volatile var stage = 0; private set
    private fun stop() { job?.interrupt(); job = null; stage = 0 }
    private fun arm(d: BluetoothDevice) {
        stage = 1
        job = Thread({
            var scan: ScanCallback? = null; val le = adapter?.bluetoothLeScanner
            try {
                val t0 = SystemClock.uptimeMillis(); var seen = 0L; var works = false; val slow = d.type != BluetoothDevice.DEVICE_TYPE_CLASSIC
                // Un Xbox sigue llamando unos segundos antes de apagarse: si se le contesta en ese rato, revive.
                if (slow) runCatching {
                    val cb = object : ScanCallback() {
                        override fun onScanResult(type: Int, r: ScanResult) { works = true; if (r.device.address == d.address) seen = SystemClock.uptimeMillis() }
                        override fun onScanFailed(e: Int) { android.util.Log.i("PadCursor", "Escuchar al control: error $e") }
                    }
                    le?.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb); scan = cb
                }.onFailure { android.util.Log.i("PadCursor", "Escuchar al control: ${it.cause ?: it}") }
                while (true) {
                    Thread.sleep(250); val now = SystemClock.uptimeMillis(); val t = now - t0
                    if (linked(d)) { if (t > 6000) break; continue }
                    if (!slow) { if (t > 4500) break }
                    else if (seen != 0L) { if (now - seen > 3500 || t > 60_000) break }
                    else if (t > (if (works) 7000 else 20_000)) break
                }
                runCatching { scan?.let { le?.stopScan(it) } }; scan = null
                android.util.Log.i("PadCursor", "Control apagado tras ${SystemClock.uptimeMillis() - t0} ms, oído $works. Se deja listo para volver")
                stage = 2; if (!linked(d)) join(d.address)
            } catch (e: InterruptedException) {} catch (e: Throwable) { android.util.Log.w("PadCursor", "Dejar listo el control: $e") }
            finally { runCatching { scan?.let { le?.stopScan(it) } } }
        }, "regreso").apply { isDaemon = true; start() }
    }
    /** Pide conectarlo. Si está apagado, Android lo busca y luego lo espera. */
    fun join(at: String): String {
        val bt = adapter ?: return "este equipo no tiene Bluetooth"; if (!bt.isEnabled) return "el Bluetooth está apagado"
        if (!BluetoothAdapter.checkBluetoothAddress(at)) return "dirección rara"
        val d = bt.getRemoteDevice(at); if (d.bondState != BluetoothDevice.BOND_BONDED) return "ya no está vinculado"
        if (linked(d)) return "ya"
        val r = call(d, "connect"); return if (ok(r)) "ok" else "Android contestó $r"
    }
    // ---- Motores de los gatillos
    private var host: Any? = null; private var asked = 0L
    /** El servicio de Android que habla con los controles por Bluetooth. */
    private fun host(): Any? {
        host?.let { return it }; val now = SystemClock.uptimeMillis(); if (now - asked < 3000) return null; asked = now; val done = java.util.concurrent.CountDownLatch(1)
        adapter?.getProfileProxy(shellContext(), object : android.bluetooth.BluetoothProfile.ServiceListener { override fun onServiceConnected(p: Int, x: android.bluetooth.BluetoothProfile) { host = x; done.countDown() }; override fun onServiceDisconnected(p: Int) { host = null } }, 4)
        done.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS); return host
    }
    /**
     * Vibra los gatillos de un control de Xbox, de 0 a 100 cada uno. Es el mismo mensaje de vibración que el control anuncia y que
     * Android ya le manda, solo que con los otros dos motores: aquí no se escribe nada más.
     */
    fun triggers(id: Int, left: Int, right: Int, ms: Int): String = try {
        val i = InputDevice.getDevice(id); val at = i?.let { (it.javaClass.getMethod("getBluetoothAddress").invoke(it) as String?)?.uppercase() }; val h = if (at == null || i.vendorId != 0x045e) null else host()
        if (i == null) "ya no está conectado" else if (i.vendorId != 0x045e) "este control no trae motores en los gatillos" else if (at == null) "está conectado por cable o con receptor" else if (h == null) "Android no abrió el servicio del control"
        else { val m = "030C%02X%02X0000%02X0000".format(left.coerceIn(0, 100), right.coerceIn(0, 100), (ms / 10).coerceIn(1, 100)); if (h.javaClass.getMethod("sendData", BluetoothDevice::class.java, String::class.java).invoke(h, adapter!!.getRemoteDevice(at), m) == true) "ok" else "Android no lo mandó" }
    } catch (e: Throwable) { "${e.cause ?: e}" }

    /** Controles vinculados: "dirección|conectado|nombre" por renglón. */
    fun list(): String {
        val bt = adapter ?: return ""; if (!bt.isEnabled) return ""
        return bt.bondedDevices.orEmpty().filter(::isPad).joinToString("\n") { "${it.address}|${if (linked(it)) 1 else 0}|${(it.name ?: "Control").replace('|', ' ').replace('\n', ' ')}" }
    }
    private fun isPad(d: BluetoothDevice): Boolean {
        val c = d.bluetoothClass?.deviceClass ?: 0
        // Periférico que se anuncia como control o palanca; si no dice nada, por su nombre.
        if (c and 0x1F00 == BluetoothClass.Device.Major.PERIPHERAL && c and 0x3C in intArrayOf(0x04, 0x08)) return true
        return NAMES.containsMatchIn(d.name.orEmpty())
    }
    fun close() = stop()
    private companion object { val NAMES = Regex("xbox|wireless controller|dualsense|dualshock|pro controller|joy-?con|gamepad|8bitdo|gamesir|joystick|game ?pad|stadia|ipega|razer kishi|flydigi", RegexOption.IGNORE_CASE) }
}
