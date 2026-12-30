package com.lalocf.padcursor.core

import android.view.InputDevice
import android.view.KeyEvent
import java.util.concurrent.CopyOnWriteArraySet

enum class GearType(val title: String) { PAD("Control"), KEYBOARD("Teclado"), MOUSE("Ratón") }

/** Un equipo conectado por cable, receptor o Bluetooth. Un mismo receptor puede dar dos: teclado y ratón. */
class Gear(val type: GearType, val device: InputDevice) {
    val key = "${type.name}_${Pad.idOf(device)}_${device.name}"
    val name = Pad.nameOf(device)
    val on get() = key !in Prefs.gearOff
    /** De 0 a 1; -1 si no informa. */
    val battery: Float get() = if (type == GearType.PAD && device.id == Pad.device?.id) Pad.battery else level(device)
    val batteryText get() = battery.let { if (it < 0) null else "${Math.round(it * 100)}%" }
    override fun equals(other: Any?) = other is Gear && other.key == key && other.device.id == device.id
    override fun hashCode() = key.hashCode()

    companion object {
        /** Batería leída por Bluetooth, según el nombre del equipo. */
        val bluetooth = HashMap<String, Float>()
        /** Versión interna leída por Bluetooth: "la del identificador|la escrita". */
        val versions = HashMap<String, String>()
        fun level(d: InputDevice): Float {
            val b = runCatching { d.batteryState }.getOrNull()?.takeIf { it.isPresent }?.capacity ?: -1f
            // Algunos dicen que sí informan pero siempre mandan cero: entonces manda lo leído por Bluetooth.
            return if (b > 0f && b <= 1f) b else bluetooth[d.name] ?: -1f
        }

        var all: List<Gear> = emptyList(); private set
        val keyboard get() = all.firstOrNull { it.type == GearType.KEYBOARD }
        val mouse get() = all.firstOrNull { it.type == GearType.MOUSE }

        private val listeners = CopyOnWriteArraySet<() -> Unit>()
        fun listen(l: () -> Unit) { listeners.add(l) }
        fun unlisten(l: () -> Unit) { listeners.remove(l) }

        // Solo para el dibujo en vivo de la app: qué está presionado ahora. No se guarda ni sale de aquí.
        val keys = HashSet<Int>()
        var buttons = 0
        fun live() = listeners.forEach { it() }

        private fun alphabetic(d: InputDevice) = d.supportsSource(InputDevice.SOURCE_KEYBOARD) && d.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
        private val KEYS = Regex("keyboard|teclado|keys|combo|folio|book cover|\\bk\\d{2,}", RegexOption.IGNORE_CASE)
        private val MOUSE = Regex("mouse|rat[oó]n|trackball|\\bm\\d{2,}", RegexOption.IGNORE_CASE)

        fun refresh(): Boolean {
            val devs = InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }.filter { !it.isVirtual && !Pad.isOurs(it) }
            val out = ArrayList<Gear>()
            devs.filter { Pad.isPad(it) }.forEach { out.add(Gear(GearType.PAD, it)) }
            val mice = devs.filter { it.isExternal && Pad.pointer(it) && !Pad.isPadTouch(it) }
            mice.distinctBy { Pad.idOf(it) + it.name }.forEach { out.add(Gear(GearType.MOUSE, it)) }
            devs.filter { alphabetic(it) && !Pad.isPad(it) && (it.isExternal || (KEYS.containsMatchIn(it.name) && !it.name.startsWith("AT Translated"))) }.distinctBy { Pad.idOf(it) + it.name }.forEach { d ->
                // Muchos ratones y receptores dicen que también son teclado. Se cree cuando el nombre lo dice, cuando no hay
                // ratón en ese mismo aparato, o cuando de verdad se presionó una letra en él.
                val shared = mice.any { Pad.idOf(it) == Pad.idOf(d) }
                val sure = !shared && !(MOUSE.containsMatchIn(d.name) && !KEYS.containsMatchIn(d.name))
                if (sure || KEYS.containsMatchIn(d.name) || Pad.idOf(d) in Prefs.gearKeys) out.add(Gear(GearType.KEYBOARD, d))
            }
            val changed = out != all
            all = out; if (changed) live()
            return changed
        }

        /** Llega una tecla de algo que no es un control. */
        fun key(e: KeyEvent) {
            val d = e.device ?: return
            if (e.action == KeyEvent.ACTION_DOWN && KeyEvent.isGamepadButton(e.keyCode).not() && e.keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z && alphabetic(d) && Pad.idOf(d) !in Prefs.gearKeys && all.none { it.type == GearType.KEYBOARD && Pad.idOf(it.device) == Pad.idOf(d) }) {
                Prefs.gearKeys = Prefs.gearKeys + Pad.idOf(d); refresh()
            }
            if (listeners.isEmpty()) return
            if (e.action == KeyEvent.ACTION_DOWN) keys.add(e.keyCode) else keys.remove(e.keyCode)
            live()
        }
    }
}
