package com.lalocf.padcursor.gl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import com.lalocf.padcursor.core.Finish
import com.lalocf.padcursor.core.Glyphs
import com.lalocf.padcursor.core.PadButton
import com.lalocf.padcursor.core.PadKind
import com.lalocf.padcursor.core.PadSkin
import com.lalocf.padcursor.core.Report
import com.lalocf.padcursor.core.Zone
import com.lalocf.padcursor.overlay.GlyphPainter
import com.lalocf.padcursor.ui.Fonts
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/** Todo lo que hace falta para dibujar un cuadro. Se llena en la pantalla y se lee en el hilo de dibujo: nunca se comparte a medias. */
class PadFrame {
    var kind = PadKind.XBOX; var skin = PadSkin.ready[0].second; var yaw = 0f; var pitch = 0f; var roll = 0f; var zoom = 1f; var dx = 0f; var dy = 0f
    val heat = FloatArray(Part.all.size); var lx = 0f; var ly = 0f; var rx = 0f; var ry = 0f; var lt = 0f; var rt = 0f; var hx = 0f; var hy = 0f
    var lamp = 0; var lampK = 1f; var accent = -1; var explode = 0f; var spin = 0f; var fade = 1f; var picked: Part? = null; var beat = 0f
    /** Para los colores que se mueven, en segundos. */
    var clock = 0f
    /** Fondo opaco detrás del control; sin él, el dibujo es transparente. */
    var scene: Scene? = null
    fun copy() = PadFrame().also { b -> b.kind = kind; b.skin = skin; b.yaw = yaw; b.pitch = pitch; b.roll = roll; b.zoom = zoom; b.dx = dx; b.dy = dy; heat.copyInto(b.heat); b.lx = lx; b.ly = ly; b.rx = rx; b.ry = ry; b.lt = lt; b.rt = rt; b.hx = hx; b.hy = hy; b.lamp = lamp; b.lampK = lampK; b.accent = accent; b.explode = explode; b.spin = spin; b.fade = fade; b.picked = picked; b.beat = beat; b.clock = clock; b.scene = scene }
}
/** Fondo del fondo de pantalla vivo: dos colores y un dibujo que se mueve despacio. */
class Scene(val style: Int, val a: Int, val b: Int, val pulse: Float = 0f, val x: Float = 0f, val y: Float = 0f)

/** Un solo motor gráfico para todos los dibujos en 3D de la app. Vive en su propio hilo y solo trabaja cuando se le pide. */
object PadGl {
    private val thread = HandlerThread("pad-3d", Process.THREAD_PRIORITY_DISPLAY).apply { start() }; private val h = Handler(thread.looper)
    private lateinit var app: Context; private var display = EGL14.EGL_NO_DISPLAY; private var context = EGL14.EGL_NO_CONTEXT; private var config: EGLConfig? = null; private var idle: EGLSurface = EGL14.EGL_NO_SURFACE
    /** Este equipo no pudo con el 3D: se usan los dibujos planos. */
    @Volatile var failed = false; private set
    fun init(c: Context) { app = c.applicationContext }

    // ---- EGL
    private fun start(): Boolean {
        if (failed) return false; if (context != EGL14.EGL_NO_CONTEXT) return true
        return try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY); val v = IntArray(2); check(EGL14.eglInitialize(display, v, 0, v, 1)) { "EGL no arranca" }
            fun pick(samples: Int): EGLConfig? { val l = arrayOfNulls<EGLConfig>(1); val n = IntArray(1); EGL14.eglChooseConfig(display, intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_DEPTH_SIZE, 24, EGL14.EGL_RENDERABLE_TYPE, 0x40, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT, EGL14.EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0, EGL14.EGL_SAMPLES, samples, EGL14.EGL_NONE), 0, l, 0, 1, n, 0); return if (n[0] > 0) l[0] else null }
            config = pick(4) ?: pick(2) ?: pick(0) ?: error("sin formato de imagen")
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0); check(context != EGL14.EGL_NO_CONTEXT) { "sin OpenGL ES 3" }
            idle = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 4, EGL14.EGL_HEIGHT, 4, EGL14.EGL_NONE), 0); check(EGL14.eglMakeCurrent(display, idle, idle, context)) { "no se pudo usar" }; program(); true
        } catch (e: Throwable) { failed = true; Report.note("Dibujo 3D: $e"); false }
    }
    private var prog = 0; private val u = HashMap<String, Int>(); private var decal = 0; private val du = HashMap<String, Int>(); private var quad = 0; private var back = 0; private val bu = HashMap<String, Int>()
    private fun link(vs: String, fs: String): Int {
        fun sh(t: Int, s: String): Int { val o = GLES30.glCreateShader(t); GLES30.glShaderSource(o, s); GLES30.glCompileShader(o); val r = IntArray(1); GLES30.glGetShaderiv(o, GLES30.GL_COMPILE_STATUS, r, 0); check(r[0] != 0) { GLES30.glGetShaderInfoLog(o) }; return o }
        val p = GLES30.glCreateProgram(); GLES30.glAttachShader(p, sh(GLES30.GL_VERTEX_SHADER, vs)); GLES30.glAttachShader(p, sh(GLES30.GL_FRAGMENT_SHADER, fs)); GLES30.glLinkProgram(p); val r = IntArray(1); GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, r, 0); check(r[0] != 0) { GLES30.glGetProgramInfoLog(p) }; return p
    }
    private fun text(n: String) = app.assets.open("pads/$n").use { String(it.readBytes()) }
    private fun program() {
        prog = link(text("pad.vert"), text("pad.frag")); for (n in listOf("uView", "uProj", "uModel", "uPart", "uEye", "uColor", "uGlow", "uLamp", "uLampAt", "uRough", "uMetal", "uClear", "uBump", "uPearl", "uGlowK", "uLampK", "uBack", "uFade", "uSecond", "uSpan", "uStyle", "uTime", "uHue", "uNeon", "uSpark", "uShift", "uMist", "uSoft", "uArtOn", "uArtF", "uArtB")) u[n] = GLES30.glGetUniformLocation(prog, n)
        decal = link("#version 300 es\nlayout(location=0) in vec2 aAt; uniform mat4 uAll; uniform vec4 uCell; out vec2 vUv; void main(){ vUv = uCell.xy + (aAt * vec2(0.5, -0.5) + 0.5) * uCell.zw; gl_Position = uAll * vec4(aAt, 0.0, 1.0); }",
            "#version 300 es\nprecision mediump float; in vec2 vUv; uniform sampler2D uTex; uniform float uFade; out vec4 o; void main(){ o = texture(uTex, vUv) * uFade; }"); for (n in listOf("uAll", "uCell", "uTex", "uFade")) du[n] = GLES30.glGetUniformLocation(decal, n)
        back = link("#version 300 es\nlayout(location=0) in vec2 aAt; out vec2 vAt; void main(){ vAt = aAt; gl_Position = vec4(aAt, 0.0, 1.0); }", text("fondo.frag")); for (n in listOf("uA", "uB", "uStyle", "uTime", "uAspect", "uAt", "uPulse")) bu[n] = GLES30.glGetUniformLocation(back, n)
        val b = IntArray(1); GLES30.glGenVertexArrays(1, b, 0); quad = b[0]; GLES30.glBindVertexArray(quad); val vb = IntArray(1); GLES30.glGenBuffers(1, vb, 0); GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vb[0]); val f = java.nio.ByteBuffer.allocateDirect(32).order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer(); f.put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).position(0); GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, 32, f, GLES30.GL_STATIC_DRAW); GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0); GLES30.glBindVertexArray(0)
    }

    // ---- Modelos en la tarjeta
    private class Loaded(val m: PadModel, val vao: IntArray, val buf: Int)
    private val models = HashMap<String, Loaded>()
    /** Posiciones de los botones; se piden desde la pantalla, así que se guardan aparte. */
    private val spots = java.util.concurrent.ConcurrentHashMap<String, Map<Part, PadModel.Spot>>()
    fun spotsOf(k: PadKind): Map<Part, PadModel.Spot>? = spots[PadModel.file(k)]
    private fun model(k: PadKind): Loaded = models.getOrPut(PadModel.file(k)) {
        val m = PadModel.load(app, PadModel.file(k)); val va = IntArray(m.parts.size); val vb = IntArray(1); GLES30.glGenVertexArrays(va.size, va, 0); GLES30.glGenBuffers(1, vb, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vb[0]); m.data.position(0); GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, m.data.capacity(), m.data, GLES30.GL_STATIC_DRAW)
        m.parts.forEachIndexed { i, p -> GLES30.glBindVertexArray(va[i]); GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vb[0]); GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, vb[0])
            GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_SHORT, true, 12, p.vAt); GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 1, GLES30.GL_SHORT, true, 12, p.vAt + 6); GLES30.glEnableVertexAttribArray(2); GLES30.glVertexAttribPointer(2, 3, GLES30.GL_BYTE, true, 12, p.vAt + 8) }
        GLES30.glBindVertexArray(0); spots[m.name] = m.spots; Loaded(m, va, vb[0])
    }

    // ---- Letras y símbolos de los botones
    private val CELLS = listOf(Part.A, Part.B, Part.X, Part.Y, Part.SELECT, Part.START, Part.MODE, Part.SHARE); private val labels = HashMap<String, Int>()
    private fun label(k: PadKind, s: PadSkin): Int {
        val face = s.color(Zone.BUTTONS); val key = "${k.name}$face${s.inked}"; labels[key]?.let { return it }; if (labels.size > 12) { GLES30.glDeleteTextures(labels.size, labels.values.toIntArray(), 0); labels.clear() }
        val q = 160; val b = Bitmap.createBitmap(q * 4, q * 2, Bitmap.Config.ARGB_8888); val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Fonts.bold }; val dark = Color.luminance(face) < 0.35f; val ink = if (dark) 0xFFF2F5FF.toInt() else 0xFF1A2148.toInt()
        for ((i, part) in CELLS.withIndex()) {
            val x = q * (i % 4 + 0.5f); val y = q * (i / 4 + 0.5f); val r = q * 0.46f; val btn = PadButton.values().firstOrNull { PadModel.partOf(it, k) == part } ?: continue; p.style = Paint.Style.FILL
            if (i < 4) {
                // Un color que se lea sobre el botón, sea claro u oscuro.
                val own = k.color(btn); val hsv = FloatArray(3); Color.colorToHSV(own, hsv); if (!dark) { hsv[2] = hsv[2].coerceAtMost(0.72f); hsv[1] = (hsv[1] * 1.3f).coerceAtMost(1f) } else hsv[2] = hsv[2].coerceAtLeast(0.95f); val col = if (s.inked && hsv[1] > 0.15f) Color.HSVToColor(hsv) else ink
                if (k.glyphs == Glyphs.PLAY) GlyphPainter.symbol(c, x, y, r * 0.52f, btn, col, r * 0.15f) else { p.color = col; p.textSize = r * 1.32f; c.drawText(k.label(btn), x, y + r * 0.47f, p) }
            } else {
                p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.14f; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND; p.color = if (part == Part.MODE) 0xE6FFFFFF.toInt() else ink; val a = r * 0.46f
                when (part) {
                    Part.START -> if (k.glyphs == Glyphs.NINTENDO) { c.drawLine(x - a, y, x + a, y, p); c.drawLine(x, y - a, x, y + a, p) } else for (j in -1..1) c.drawLine(x - a, y + j * a * 0.78f, x + a, y + j * a * 0.78f, p)
                    Part.SELECT -> if (k.glyphs == Glyphs.NINTENDO) c.drawLine(x - a, y, x + a, y, p) else { c.drawRect(x - a, y - a, x + a * 0.35f, y + a * 0.35f, p); c.drawRect(x - a * 0.35f, y - a * 0.35f, x + a, y + a, p) }
                    Part.SHARE -> if (k == PadKind.XBOX) {} else c.drawCircle(x, y, a * 0.8f, p)
                    // Una flecha de cursor, que es de lo que va esta app.
                    else -> { p.style = Paint.Style.FILL_AND_STROKE; p.strokeWidth = r * 0.10f; val w = android.graphics.Path().apply { moveTo(x - a * 0.62f, y - a * 0.95f); lineTo(x + a * 0.85f, y + a * 0.25f); lineTo(x + a * 0.12f, y + a * 0.36f); lineTo(x - a * 0.28f, y + a * 1.0f); close() }; c.drawPath(w, p) }
                }
            }
        }
        val t = IntArray(1); GLES30.glGenTextures(1, t, 0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t[0]); GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR); GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR); GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE); GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE); GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, b, 0); GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D); b.recycle(); labels[key] = t[0]; return t[0]
    }

    // ---- Lo que lleva pegado: una imagen para el frente y otra para atrás.
    private val arts = LinkedHashMap<String, IntArray>()
    private fun art(l: List<com.lalocf.padcursor.core.Sticker>, behind: Boolean): Int {
        val mine = l.filter { it.back == behind }; if (mine.isEmpty()) return 0; val key = mine.joinToString("|") { it.line }; arts.remove(key)?.let { arts[key] = it; return it[0] }
        while (arts.size >= 4) { val o = arts.keys.first(); GLES30.glDeleteTextures(1, arts.remove(o)!!, 0) }
        val b = StickerArt.sheet(app, mine); val t = IntArray(1); GLES30.glGenTextures(1, t, 0); GLES30.glActiveTexture(GLES30.GL_TEXTURE3); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t[0]); GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR); GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR); GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE); GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE); GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, b, 0); GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D); b.recycle(); GLES30.glActiveTexture(GLES30.GL_TEXTURE0); arts[key] = t; return t[0]
    }
    private fun scene(s: Scene, t: Float, w: Int, hh: Int) {
        GLES30.glDisable(GLES30.GL_DEPTH_TEST); GLES30.glDisable(GLES30.GL_CULL_FACE); GLES30.glUseProgram(back); lin(s.a, rgb); GLES30.glUniform3f(bu["uA"]!!, rgb[0], rgb[1], rgb[2]); lin(s.b, rgb); GLES30.glUniform3f(bu["uB"]!!, rgb[0], rgb[1], rgb[2]); GLES30.glUniform1i(bu["uStyle"]!!, s.style); GLES30.glUniform1f(bu["uTime"]!!, t); GLES30.glUniform1f(bu["uAspect"]!!, w.toFloat() / hh.coerceAtLeast(1)); GLES30.glUniform2f(bu["uAt"]!!, s.x, s.y); GLES30.glUniform1f(bu["uPulse"]!!, s.pulse); GLES30.glBindVertexArray(quad); GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4); GLES30.glEnable(GLES30.GL_DEPTH_TEST); GLES30.glEnable(GLES30.GL_CULL_FACE)
    }

    // ---- Cámara. Las mismas cuentas sirven para saber qué botón quedó bajo el dedo.
    const val FAR = 6.2f; private const val LENS = 0.34f
    fun camera(f: PadFrame, w: Int, hh: Int, proj: FloatArray, view: FloatArray, model: FloatArray) {
        // El control siempre cabe entero, sea ancho o alto el espacio.
        val a = w.toFloat() / hh.coerceAtLeast(1); val fit = minOf(1f, a / 1.36f); val t = tan(LENS / 2) / (f.zoom * fit) * 1.06f; Matrix.frustumM(proj, 0, -t * a, t * a, -t, t, 1f, 14f)
        Matrix.setIdentityM(view, 0); Matrix.translateM(view, 0, f.dx, f.dy, -FAR); Matrix.setIdentityM(model, 0); Matrix.rotateM(model, 0, f.roll, 0f, 0f, 1f); Matrix.rotateM(model, 0, f.pitch, 1f, 0f, 0f); Matrix.rotateM(model, 0, f.yaw, 0f, 1f, 0f); Matrix.translateM(model, 0, 0f, 0.035f, 0.06f)
    }

    private val proj = FloatArray(16); private val view = FloatArray(16); private val model = FloatArray(16); private val part = FloatArray(16); private val tmp = FloatArray(16); private val tmp2 = FloatArray(16); private val all = FloatArray(16)
    private fun lin(c: Int, out: FloatArray = FloatArray(3)): FloatArray { out[0] = (Color.red(c) / 255f).pow(2.2f); out[1] = (Color.green(c) / 255f).pow(2.2f); out[2] = (Color.blue(c) / 255f).pow(2.2f); return out }
    private val OUT = mapOf(Part.FRONT to floatArrayOf(0f, 0f, 0.42f), Part.BACK to floatArrayOf(0f, 0f, -0.62f), Part.GRIP to floatArrayOf(0f, -0.10f, -0.30f), Part.LB to floatArrayOf(-0.10f, 0.34f, 0.10f), Part.RB to floatArrayOf(0.10f, 0.34f, 0.10f), Part.LT to floatArrayOf(-0.16f, 0.44f, -0.22f), Part.RT to floatArrayOf(0.16f, 0.44f, -0.22f), Part.METAL to floatArrayOf(0f, 0f, -0.95f), Part.BATTERY to floatArrayOf(0f, 0f, -0.36f), Part.MOTOR_L to floatArrayOf(-0.10f, -0.04f, -0.14f), Part.MOTOR_R to floatArrayOf(0.10f, -0.04f, -0.14f), Part.PAD to floatArrayOf(0f, 0f, 0.74f), Part.LIGHT to floatArrayOf(0f, 0f, 0.58f), Part.TRIM to floatArrayOf(0f, 0f, 0.58f), Part.HOLE to floatArrayOf(0f, 0f, 0.24f))

    /** Dónde queda una pieza según lo que se esté moviendo en el control. */
    private fun place(p: Part, pv: FloatArray, f: PadFrame, o: FloatArray) {
        Matrix.setIdentityM(o, 0); val k = f.heat[p.ordinal]; if (f.explode > 0f) { val e = OUT[p] ?: if (p.inner) floatArrayOf(0f, 0f, 0f) else floatArrayOf(0f, 0f, 0.72f); Matrix.translateM(o, 0, e[0] * f.explode, e[1] * f.explode, e[2] * f.explode) }
        fun spin(x: Float, y: Float, z: Float = 0f) { Matrix.translateM(o, 0, pv[0], pv[1], pv[2] + z); Matrix.rotateM(o, 0, x, 1f, 0f, 0f); Matrix.rotateM(o, 0, y, 0f, 1f, 0f); Matrix.translateM(o, 0, -pv[0], -pv[1], -pv[2]) }
        when (p) {
            Part.L3 -> spin(f.ly * 19f, f.lx * 19f, -0.014f * k); Part.R3 -> spin(f.ry * 19f, f.rx * 19f, -0.014f * k)
            Part.LT -> spin(-15f * maxOf(f.lt, k), 0f); Part.RT -> spin(-15f * maxOf(f.rt, k), 0f)
            Part.LB, Part.RB -> Matrix.translateM(o, 0, 0f, -0.011f * k, -0.006f * k)
            Part.CROSS -> spin(f.hy * 7f, f.hx * 7f, if (f.hx != 0f || f.hy != 0f) -0.004f else 0f)
            Part.UP -> Matrix.translateM(o, 0, 0f, 0f, -0.014f * (-f.hy).coerceAtLeast(0f)); Part.DOWN -> Matrix.translateM(o, 0, 0f, 0f, -0.014f * f.hy.coerceAtLeast(0f)); Part.LEFT -> Matrix.translateM(o, 0, 0f, 0f, -0.014f * (-f.hx).coerceAtLeast(0f)); Part.RIGHT -> Matrix.translateM(o, 0, 0f, 0f, -0.014f * f.hx.coerceAtLeast(0f))
            Part.MOTOR_L, Part.MOTOR_R -> if (f.spin != 0f) { Matrix.translateM(o, 0, pv[0], pv[1], pv[2]); Matrix.rotateM(o, 0, f.spin * if (p == Part.MOTOR_L) 1f else 1.7f, 0f, -0.94f, -0.34f); Matrix.translateM(o, 0, -pv[0], -pv[1], -pv[2]) }
            Part.A, Part.B, Part.X, Part.Y, Part.SELECT, Part.START, Part.MODE, Part.SHARE, Part.PAD -> if (k > 0f) Matrix.translateM(o, 0, 0f, 0f, -0.018f * k)
            else -> {}
        }
    }
    private fun hot(p: Part, f: PadFrame): Float = when (p) { Part.UP -> (-f.hy).coerceAtLeast(0f); Part.DOWN -> f.hy.coerceAtLeast(0f); Part.LEFT -> (-f.hx).coerceAtLeast(0f); Part.RIGHT -> f.hx.coerceAtLeast(0f); Part.LT -> maxOf(f.lt, f.heat[p.ordinal]); Part.RT -> maxOf(f.rt, f.heat[p.ordinal]); Part.CROSS -> maxOf(kotlin.math.abs(f.hx), kotlin.math.abs(f.hy)) * 0.6f; else -> f.heat[p.ordinal] }

    private val rgb = FloatArray(3)
    private fun draw(f: PadFrame, w: Int, hh: Int) {
        val l = model(f.kind); GLES30.glViewport(0, 0, w, hh); GLES30.glClearColor(0f, 0f, 0f, 0f); GLES30.glDepthMask(true); GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT); GLES30.glEnable(GLES30.GL_DEPTH_TEST); GLES30.glEnable(GLES30.GL_CULL_FACE); GLES30.glDisable(GLES30.GL_BLEND)
        f.scene?.let { scene(it, f.clock, w, hh) }
        val front = art(f.skin.art, false); val rear = art(f.skin.art, true); camera(f, w, hh, proj, view, model); GLES30.glUseProgram(prog)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, front); GLES30.glActiveTexture(GLES30.GL_TEXTURE2); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, rear); GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glUniform1i(u["uArtF"]!!, 1); GLES30.glUniform1i(u["uArtB"]!!, 2)
        val move = f.skin.motion; GLES30.glUniform1f(u["uTime"]!!, if (move == com.lalocf.padcursor.core.Motion.FLOW) f.clock + 0.01f else 0f); val hue = if (move == com.lalocf.padcursor.core.Motion.RAINBOW) (f.clock * 0.55f) % 6.2831f + 0.001f else 0f; GLES30.glUniformMatrix4fv(u["uProj"]!!, 1, false, proj, 0); GLES30.glUniformMatrix4fv(u["uView"]!!, 1, false, view, 0); GLES30.glUniformMatrix4fv(u["uModel"]!!, 1, false, model, 0); GLES30.glUniform3f(u["uEye"]!!, -f.dx, -f.dy, FAR); GLES30.glUniform1f(u["uFade"]!!, f.fade)
        val s = f.skin; val lampOn = f.lamp != 0 && f.lampK > 0.01f; lin(if (lampOn) f.lamp else 0xFF20264A.toInt(), rgb); GLES30.glUniform3f(u["uLamp"]!!, rgb[0], rgb[1], rgb[2]); val at = l.m.spots[if (f.kind.pad) Part.PAD else Part.MODE]; val p4 = FloatArray(4); if (at != null) Matrix.multiplyMV(p4, 0, model, 0, floatArrayOf(at.x, at.y, at.z + 0.05f, 1f), 0); GLES30.glUniform3f(u["uLampAt"]!!, p4[0], p4[1], p4[2]); GLES30.glUniform1f(u["uLampK"]!!, if (lampOn) 0.75f * f.lampK else 0f)
        val show = s.clear || f.explode > 0.01f
        fun zone(m: Int): Zone? = when (m) { 0 -> Zone.FRONT; 1 -> Zone.BACK; 2 -> Zone.GRIP; 3 -> Zone.BUTTONS; 4 -> Zone.STICKS; 5 -> Zone.TRIGGERS; else -> null }
        fun clear(m: Int) = m != 3 && m != 4 && zone(m)?.let { s.finish(it).see } == true
        fun one(i: Int, back: Boolean) {
            val p = l.m.parts[i]; val z = zone(p.mat); var col: Int; var rough: Float; var metal = 0f; var pearl = 0f; var bump = 0f; var see = 0f; var neon = 0f; var spark = 0f; var shift = 0f; var mist = 0f; var soft = 0f; var glow = 0f; var glowC = f.accent
            if (z != null) { col = s.color(z); when (s.finish(z)) { Finish.MATTE -> rough = 0.62f; Finish.GLOSS -> rough = 0.27f; Finish.CLEAR -> { rough = 0.10f; if (clear(p.mat)) see = 1f }; Finish.MIST -> { rough = 0.42f; if (clear(p.mat)) { see = 1f; mist = 1f } }; Finish.CHROME -> { rough = 0.05f; metal = 1f }; Finish.SPARK -> { rough = 0.30f; spark = 1f }; Finish.SHIFT -> { rough = 0.24f; shift = 1f }; Finish.NEON -> { rough = 0.5f; neon = 1f }; Finish.SOFT -> { rough = 0.9f; soft = 1f }; Finish.PEARL -> { rough = 0.22f; pearl = 1f }; Finish.METAL -> { rough = 0.27f; metal = 0.92f } }; if (z == Zone.GRIP && shift == 0f && soft == 0f && neon == 0f && s.finish(z) != Finish.CHROME && f.kind != PadKind.PS5) { bump = if (see > 0f) 0.35f else 1f; if (see == 0f && metal == 0f) rough = maxOf(rough, 0.5f) } }
            else when (p.mat) { 6 -> { col = 0xFF0C0F1C.toInt(); rough = 0.5f }; 7 -> { col = 0xFFC9CED8.toInt(); rough = 0.28f; metal = 1f }; 8 -> { col = 0xFF12805A.toInt(); rough = 0.38f }; 10 -> { col = mix(s.color(Zone.STICKS), s.color(Zone.FRONT), if (s.finish(Zone.FRONT).see) 0.1f else 0.35f); rough = 0.42f }; 11 -> { col = s.color(Zone.STICKS); rough = 0.3f; metal = 0.6f }
                else -> { rough = 0.35f; if (lampOn) { col = f.lamp; glow = 0.95f * f.lampK; glowC = f.lamp } else col = 0xFF2A3058.toInt() } }
            val k = hot(p.part, f); if (k > 0.01f && p.mat != 9) { glow = 0.55f * k; col = mix(col, f.accent, 0.65f * k); if (see > 0f) see = 0.6f }
            if (f.picked == p.part || f.picked == Part.CROSS && p.part in ARROWS) { glow = maxOf(glow, 0.25f + 0.35f * f.beat); glowC = f.accent }
            lin(col, rgb); GLES30.glUniform3f(u["uColor"]!!, rgb[0], rgb[1], rgb[2]); lin(glowC, rgb); GLES30.glUniform3f(u["uGlow"]!!, rgb[0], rgb[1], rgb[2]); GLES30.glUniform1f(u["uGlowK"]!!, glow); GLES30.glUniform1f(u["uRough"]!!, rough); GLES30.glUniform1f(u["uMetal"]!!, metal); GLES30.glUniform1f(u["uPearl"]!!, pearl); GLES30.glUniform1f(u["uBump"]!!, bump); GLES30.glUniform1f(u["uClear"]!!, see); GLES30.glUniform1f(u["uBack"]!!, if (back) 1f else 0f)
            val skin = z != null && z.ordinal < 4; lin(if (skin) s.second(z!!) else col, rgb); GLES30.glUniform3f(u["uSecond"]!!, rgb[0], rgb[1], rgb[2]); GLES30.glUniform1i(u["uStyle"]!!, if (skin && k < 0.3f) s.coat(z!!).ordinal else 0); if (z == Zone.TRIGGERS) GLES30.glUniform4f(u["uSpan"]!!, 0f, 0.42f, 0.60f, 0.16f) else GLES30.glUniform4f(u["uSpan"]!!, 0f, -0.02f, 0.85f, 0.60f)
            GLES30.glUniform1f(u["uHue"]!!, if (z != null && z.ordinal < 5 && k < 0.3f) hue else 0f); GLES30.glUniform1f(u["uNeon"]!!, neon); GLES30.glUniform1f(u["uSpark"]!!, spark); GLES30.glUniform1f(u["uShift"]!!, shift); GLES30.glUniform1f(u["uMist"]!!, mist); GLES30.glUniform1f(u["uSoft"]!!, soft); GLES30.glUniform2f(u["uArtOn"]!!, if (skin && front != 0) 1f else 0f, if (skin && rear != 0) 1f else 0f)
            place(p.part, p.pivot, f, part); GLES30.glUniformMatrix4fv(u["uPart"]!!, 1, false, part, 0); GLES30.glBindVertexArray(l.vao[i]); GLES30.glDrawElements(GLES30.GL_TRIANGLES, p.indices, GLES30.GL_UNSIGNED_SHORT, p.iAt)
        }
        GLES30.glCullFace(GLES30.GL_BACK); for ((i, p) in l.m.parts.withIndex()) if (!clear(p.mat) && (show || !p.part.inner)) one(i, false)
        letters(l.m, f)
        if (s.clear) {
            GLES30.glUseProgram(prog); GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA); GLES30.glDepthMask(false); GLES30.glCullFace(GLES30.GL_FRONT); for ((i, p) in l.m.parts.withIndex()) if (clear(p.mat)) one(i, true)
            GLES30.glCullFace(GLES30.GL_BACK); GLES30.glDepthMask(true); for ((i, p) in l.m.parts.withIndex()) if (clear(p.mat)) one(i, false)
        }
        GLES30.glBindVertexArray(0)
    }
    private val ARROWS = setOf(Part.UP, Part.DOWN, Part.LEFT, Part.RIGHT)
    private fun letters(m: PadModel, f: PadFrame) {
        GLES30.glUseProgram(decal); GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, label(f.kind, f.skin)); GLES30.glUniform1i(du["uTex"]!!, 0); GLES30.glUniform1f(du["uFade"]!!, f.fade); GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA); GLES30.glDepthMask(false); GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL); GLES30.glPolygonOffset(-3f, -6f); GLES30.glBindVertexArray(quad)
        for ((i, p) in CELLS.withIndex()) {
            val s = m.spots[p] ?: continue; if (s.r < 0.01f) continue; val pv = m.parts.firstOrNull { it.part == p }?.pivot ?: continue; place(p, pv, f, part)
            // Un cuadrito pegado encima del botón, inclinado igual que él.
            Matrix.setIdentityM(tmp, 0); tmp[0] = s.r; tmp[2] = -s.r * s.nx / s.nz; tmp[5] = s.r; tmp[6] = -s.r * s.ny / s.nz; tmp[12] = s.x; tmp[13] = s.y; tmp[14] = s.z + 0.002f
            Matrix.multiplyMM(tmp2, 0, part, 0, tmp, 0); Matrix.multiplyMM(tmp, 0, model, 0, tmp2, 0); Matrix.multiplyMM(tmp2, 0, view, 0, tmp, 0); Matrix.multiplyMM(all, 0, proj, 0, tmp2, 0); GLES30.glUniformMatrix4fv(du["uAll"]!!, 1, false, all, 0); GLES30.glUniform4f(du["uCell"]!!, (i % 4) / 4f, (i / 4) / 2f, 0.25f, 0.5f); GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        }
        GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL); GLES30.glDepthMask(true); GLES30.glDisable(GLES30.GL_BLEND)
    }
    private fun mix(a: Int, b: Int, t: Float) = com.lalocf.padcursor.ui.mix(a, b, t)

    // ---- Pantallas donde se dibuja
    class Screen(st: Any, private val onFail: () -> Unit) {
        private var egl: EGLSurface = EGL14.EGL_NO_SURFACE; @Volatile private var open = true; @Volatile private var pending: Triple<PadFrame, Int, Int>? = null; private var told = false
        init { h.post { if (!PadGl.start()) { tell(); return@post }; egl = runCatching { EGL14.eglCreateWindowSurface(display, config, st, intArrayOf(EGL14.EGL_NONE), 0) }.getOrDefault(EGL14.EGL_NO_SURFACE); if (egl == EGL14.EGL_NO_SURFACE) { Report.note("Dibujo 3D: sin superficie"); tell() } } }
        private fun tell() { if (!told) { told = true; onFail() } }
        val busy get() = pending != null
        fun draw(f: PadFrame, w: Int, hh: Int) {
            val first = pending == null; pending = Triple(f, w, hh); if (!first) return
            h.post {
                val (g, a, b) = pending ?: return@post; if (!open || egl == EGL14.EGL_NO_SURFACE || failed) { pending = null; return@post }
                try { if (EGL14.eglMakeCurrent(display, egl, egl, context)) { PadGl.draw(g, a, b); EGL14.eglSwapBuffers(display, egl) } } catch (e: Throwable) { failed = true; Report.note("Dibujo 3D: $e"); tell() }; pending = null
            }
        }
        fun close(then: () -> Unit) { open = false; h.post { if (egl != EGL14.EGL_NO_SURFACE) { EGL14.eglMakeCurrent(display, idle, idle, context); EGL14.eglDestroySurface(display, egl); egl = EGL14.EGL_NO_SURFACE }; then() } }
    }
    /** Una foto del control, con fondo transparente. Llega en el hilo principal; null si no se pudo. */
    fun photo(f: PadFrame, w: Int, hh: Int, got: (Bitmap?) -> Unit) { val main = Handler(android.os.Looper.getMainLooper()); h.post {
        val b = runCatching {
            check(start()) { "sin 3D" }; EGL14.eglMakeCurrent(display, idle, idle, context)
            // Se dibuja con suavizado en memoria y se pasa a una imagen normal para poder leerla.
            val fb = IntArray(2); val rb = IntArray(3); GLES30.glGenFramebuffers(2, fb, 0); GLES30.glGenRenderbuffers(3, rb, 0)
            try {
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fb[0]); GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, rb[0]); GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, 4, GLES30.GL_RGBA8, w, hh); GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_RENDERBUFFER, rb[0]); GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, rb[1]); GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, 4, GLES30.GL_DEPTH_COMPONENT24, w, hh); GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, rb[1])
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fb[1]); GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, rb[2]); GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_RGBA8, w, hh); GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_RENDERBUFFER, rb[2])
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fb[0]); check(GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE) { "memoria de imagen" }; draw(f, w, hh)
                GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, fb[0]); GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, fb[1]); GLES30.glBlitFramebuffer(0, 0, w, hh, 0, 0, w, hh, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_NEAREST); GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fb[1]); val px = java.nio.ByteBuffer.allocateDirect(w * hh * 4).order(java.nio.ByteOrder.nativeOrder()); GLES30.glReadPixels(0, 0, w, hh, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, px); px.position(0)
                val up = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888); up.copyPixelsFromBuffer(px); val m = android.graphics.Matrix().apply { setScale(1f, -1f) }; Bitmap.createBitmap(up, 0, 0, w, hh, m, false)
            } finally { GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0); GLES30.glDeleteFramebuffers(2, fb, 0); GLES30.glDeleteRenderbuffers(3, rb, 0) }
        }.onFailure { Report.note("Foto 3D: $it") }.getOrNull(); main.post { got(b) } } }
    /** Suelta la memoria de los modelos que no se usan. */
    fun trim() { h.post { if (context != EGL14.EGL_NO_CONTEXT && models.size > 2) { EGL14.eglMakeCurrent(display, idle, idle, context); models.values.forEach { GLES30.glDeleteVertexArrays(it.vao.size, it.vao, 0); GLES30.glDeleteBuffers(1, intArrayOf(it.buf), 0) }; models.clear() } } }
}
