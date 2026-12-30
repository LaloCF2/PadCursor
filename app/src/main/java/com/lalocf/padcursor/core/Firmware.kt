package com.lalocf.padcursor.core

import com.lalocf.padcursor.motor.Motor
import kotlin.concurrent.thread

/**
 * La versión del programa interno de cada control y si se sabe que hay una más nueva. PadCursor no se conecta a internet,
 * así que compara con lo que se conocía al hacer esta versión; instalarla solo lo puede hacer la app oficial de la marca.
 */
object Firmware {
    enum class State { FRESH, OLD, UNKNOWN, NEVER }
    class Info(val state: State, val version: String?, val title: String, val note: String, val how: String?, val link: String?)
    private const val XBOX = 0x0523
    const val XBOX_FULL = "5.23.6.0"
    private const val XBOX_LINK = "https://support.xbox.com/es-MX/help/hardware-network/controller/update-xbox-wireless-controller"
    private const val PLAY_LINK = "https://controller.dl.playstation.net/controller/lang/en/2100004.html"

    private var asked = ""; private var told = ""
    /** Junta lo que se sabe del control en uso; regresa true si averiguó algo nuevo. */
    fun check(sv: com.lalocf.padcursor.service.PadService): Boolean {
        val d = Pad.device ?: return false; val id = PerPad.idOf(d); var news = false
        Gear.versions[d.name]?.split('|')?.let { v -> if (put(id, v.getOrElse(0) { "" }, v.getOrElse(1) { "" }, "")) news = true }
        if (Motor.ready && asked != id) { asked = id; val v = d.vendorId; val p = d.productId; thread { Motor.padInfo(v, p)?.split('|')?.takeIf { it.size == 3 }?.let { x -> if (put(id, x[0], "", x[1])) { Report.note("Versión del control: ${x.joinToString()}"); sv.later { sv.stateChanged() } } } } }
        if (told != id && of(id, d.vendorId, d.productId).state == State.OLD) { told = id; sv.later(5000) { if (Pad.device?.id == d.id) sv.toast("A tu control le falta una actualización", com.lalocf.padcursor.R.drawable.ic_update) } }
        return news
    }
    /** Guarda "identificador|escrita|de PlayStation", sin borrar lo que ya se sabía. */
    private fun put(id: String, pnp: String, text: String, play: String): Boolean {
        val o = PerPad.firmware(id)?.split('|')?.takeIf { it.size == 3 } ?: listOf("", "", ""); val n = listOf(pnp, text, play).mapIndexed { i, s -> s.ifEmpty { o[i] } }
        if (n == o) return false; PerPad.setFirmware(id, n.joinToString("|")); return true
    }

    fun of(id: String, vendor: Int, product: Int): Info {
        val v = PerPad.firmware(id)?.split('|')?.takeIf { it.size == 3 } ?: listOf("", "", ""); val pnp = v[0].toIntOrNull(16) ?: 0
        return when (vendor) {
            0x045e -> {
                val how = "Con un cable USB, en una Xbox o en una PC con Windows, abre la app Accesorios de Xbox y toca los tres puntos de tu control. Desde Android no se puede instalar."
                val full = Regex("\\d+\\.\\d+\\.\\d+(\\.\\d+)?").find(v[1])?.value; val short = if (pnp > 0) "%x.%02x".format(pnp shr 8, pnp and 0xFF) else null; val ver = full ?: short
                val num = full?.split('.')?.mapNotNull { it.toIntOrNull() }
                val old = when {
                    product == 0x02e0 || product == 0x02fd || product == 0x0b05 -> true   // Así se presentaban antes de la actualización que les cambió el Bluetooth.
                    num != null && num.size >= 3 && num[0] in 3..9 -> num[0] * 10000 + num[1] * 100 + num[2] < 52306
                    pnp in 0x0300..0x0999 -> pnp < XBOX; else -> null
                }
                when (old) {
                    true -> Info(State.OLD, ver, "Tiene una actualización pendiente", "La más nueva que se conocía en diciembre de 2026 es la $XBOX_FULL.", how, XBOX_LINK)
                    false -> Info(State.FRESH, ver, "Está al día", if (full == null) "Tiene la $short, igual que la más nueva que se conocía en diciembre de 2026. El último número no lo dice por Bluetooth." else "Es la más nueva que se conocía en diciembre de 2026.", how, XBOX_LINK)
                    null -> Info(State.UNKNOWN, ver, "No se sabe todavía", "El control no ha dicho su versión. Por Bluetooth, con el permiso de dispositivos cercanos, tarda unos segundos.", how, XBOX_LINK)
                }
            }
            0x054c -> when (product) {
                0x0ce6, 0x0df2 -> Info(State.UNKNOWN, v[2].ifEmpty { null }, "Compruébalo en su app", "Sony no publica una lista para comparar desde aquí.", "En una PlayStation 5, en Ajustes, Accesorios. O en una PC con Windows, con la app PlayStation Accessories y un cable USB.", PLAY_LINK)
                else -> Info(State.NEVER, v[2].ifEmpty { null }, "Sony no ofrece actualizarlo", "Su app de actualizaciones solo es para los controles de PlayStation 5.", null, null)
            }
            0x2dc8 -> Info(State.UNKNOWN, null, "Compruébalo en su página", "8BitDo publica una versión para cada modelo.", "En su página busca tu modelo. Para algunos hay app de Android.", "https://support.8bitdo.com/")
            0x057e -> Info(State.UNKNOWN, null, "Compruébalo en la consola", "Los de Nintendo se actualizan desde una Switch.", "En la Switch: Configuración, Controles y sensores, Actualizar controles.", null)
            else -> Info(State.UNKNOWN, null, "No se sabe", "Esta marca no se la dice a Android.", "Busca en la página o la app del fabricante si tiene una para tu modelo.", null)
        }
    }
}
