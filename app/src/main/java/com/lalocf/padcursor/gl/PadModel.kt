package com.lalocf.padcursor.gl

import android.content.Context
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.PadKind
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Cada pieza del modelo, en el orden en que las guarda herramientas/modelos/esculpir.py. */
enum class Part { FRONT, BACK, GRIP, LB, RB, LT, RT, L3, R3, A, B, X, Y, CROSS, UP, DOWN, LEFT, RIGHT, SELECT, START, MODE, SHARE, PAD, LIGHT, HOLE, BOARD, MOTOR_L, MOTOR_R, BATTERY, METAL, TRIM, CHIPS;
    val inner get() = this == BOARD || this == MOTOR_L || this == MOTOR_R || this == BATTERY || this == CHIPS
    companion object { val all = values() }
}
/** Un control esculpido: sus piezas y dónde queda cada botón. Las medidas van de -1 a 1 a lo ancho. */
class PadModel(val name: String, val parts: List<Piece>, val spots: Map<Part, Spot>) {
    class Piece(val part: Part, val mat: Int, val pivot: FloatArray, val verts: Int, val indices: Int, val vAt: Int, val iAt: Int)
    class Spot(val x: Float, val y: Float, val z: Float, val r: Float, val nx: Float, val ny: Float, val nz: Float)
    lateinit var data: ByteBuffer

    companion object {
        fun file(k: PadKind) = when (k) { PadKind.PS3 -> "ps3"; PadKind.PS4 -> "ps4"; PadKind.PS5 -> "ps5"; PadKind.SWITCH -> "switch"; PadKind.STADIA -> "stadia"; else -> "xbox" }
        /** En Nintendo las letras van en otro lugar: A a la derecha y B abajo. En el modelo, A siempre es el de abajo. */
        fun partOf(b: PadButton, k: PadKind): Part { val nin = k == PadKind.SWITCH; return when (b) { PadButton.A -> if (nin) Part.B else Part.A; PadButton.B -> if (nin) Part.A else Part.B; PadButton.X -> if (nin) Part.Y else Part.X; PadButton.Y -> if (nin) Part.X else Part.Y
            PadButton.LB -> Part.LB; PadButton.RB -> Part.RB; PadButton.LT -> Part.LT; PadButton.RT -> Part.RT; PadButton.L3 -> Part.L3; PadButton.R3 -> Part.R3; PadButton.SELECT -> Part.SELECT; PadButton.START -> Part.START; PadButton.MODE -> Part.MODE; PadButton.SHARE -> Part.SHARE; PadButton.PAD -> Part.PAD } }
        fun load(c: Context, name: String): PadModel {
            val raw = c.assets.open("pads/$name.pad").use { it.readBytes() }; val b = ByteBuffer.allocateDirect(raw.size).order(ByteOrder.nativeOrder()); b.put(raw); val r = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            require(r.getInt(0) == 0x31444150) { "modelo desconocido" }; val np = r.getShort(4).toInt(); val ns = r.getShort(6).toInt(); var o = 8; val parts = ArrayList<Piece>()
            repeat(np) { val id = r.get(o).toInt(); val mat = r.get(o + 1).toInt(); val nv = r.getShort(o + 2).toInt() and 0xFFFF; val pv = FloatArray(3) { r.getFloat(o + 4 + it * 4) }; val ni = r.getInt(o + 16); o += 20; parts.add(Piece(Part.all[id], mat, pv, nv, ni, o, o + nv * 12)); o = (o + nv * 12 + ni * 2 + 3) and 3.inv() }
            val spots = HashMap<Part, Spot>(); repeat(ns) { val f = FloatArray(7) { i -> r.getFloat(o + 4 + i * 4) }; spots[Part.all[r.get(o).toInt()]] = Spot(f[0], f[1], f[2], f[3], f[4], f[5], f[6]); o += 32 }
            return PadModel(name, parts, spots).apply { data = b }
        }
    }
}
