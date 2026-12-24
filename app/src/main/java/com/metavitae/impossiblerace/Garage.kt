package com.metavitae.impossiblerace

import android.opengl.GLES20
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * THE PIT GARAGE (founder, Dec 23 2026: "We're missing a losers screen... like we do for the winners", route 1): 4th to last
 * see their own ship as the race left it, on jacks, smoking. A little robot hammers its wing back on, and it falls off again.
 * Its two pilots shrug it off. Funny, never mean. Through the window, the winner's fireworks.
 */
class Garage(private val toon: Toon, private val wrecks: Wrecks) {
    private fun c(r: Int, g: Int, b: Int) = floatArrayOf(r / 255f, g / 255f, b / 255f)
    private val DARK = c(38, 40, 52); private val STEEL = c(150, 158, 172); private val WHITE = c(244, 246, 250); private val YELLOW = c(255, 200, 40)
    private var room: Toy? = null; private var clutter: Toy? = null; private var robot: Toy? = null; private var robotHead: Toy? = null; private var robotArm: Toy? = null; private var robotHold: Toy? = null
    private var tyre: Toy? = null; private var smokeA: Toy? = null; private var smokeB: Toy? = null; private var spark: Toy? = null; private var star: Toy? = null; private var ball: Toy? = null; private var lamp: Toy? = null
    private val body = arrayOfNulls<Toy>(2); private val arms = arrayOfNulls<Toy>(2); private val rest = arrayOfNulls<Toy>(2)
    private var headProg = 0; private val none = FloatArray(4)
    private val quad = ByteBuffer.allocateDirect(48 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

    /** A rounded stick from a to b. */
    private fun ToyBuilder.limb(col: FloatArray, a: FloatArray, b: FloatArray, ra: Float, rb: Float = ra, n: Int = 10, glow: Float = 0f) = part(col, glow) {
        val d = FloatArray(3) { b[it] - a[it] }; val l = sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]); for (i in 0..2) d[i] /= l
        val h = if (abs(d[1]) < 0.9f) floatArrayOf(0f, 1f, 0f) else floatArrayOf(1f, 0f, 0f)
        val u = floatArrayOf(d[1] * h[2] - d[2] * h[1], d[2] * h[0] - d[0] * h[2], d[0] * h[1] - d[1] * h[0]); val ul = sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2]); for (i in 0..2) u[i] /= ul
        val v = floatArrayOf(d[1] * u[2] - d[2] * u[1], d[2] * u[0] - d[0] * u[2], d[0] * u[1] - d[1] * u[0]); val mid = FloatArray(3) { (a[it] + b[it]) / 2 }
        fun at(p: FloatArray, r: Float, k: Int): FloatArray { val q = 2 * PI.toFloat() * k / n; return FloatArray(3) { p[it] + r * (cos(q) * u[it] + sin(q) * v[it]) } }
        for (k in 0 until n) { val p = at(a, ra, k); val q = at(a, ra, k + 1); val r = at(b, rb, k + 1); val s = at(b, rb, k); triAway(p, q, r, mid); triAway(p, r, s, mid); triAway(a, p, q, mid); triAway(b, s, r, mid) }
    }
    private fun p(x: Float, y: Float, z: Float) = floatArrayOf(x, y, z)

    /** suit, trim = the team's two colours. Drawing thread, after toon.init(). */
    fun init(suit: FloatArray, trim: FloatArray, winner: FloatArray, womanFirst: Boolean = true) {
        room = ToyBuilder().apply {
            val wall = c(58, 66, 104); val wall2 = c(74, 84, 126)
            part(c(92, 98, 128)) { box(0f, -0.004f, 0f, 0.62f, 0.008f, 0.34f) }
            // the wall round the window (four pieces), a lighter skirting, a hazard strip along the floor
            part(wall) { box(-0.215f, 0.07f, -0.105f, 0.19f, 0.15f, 0.01f) }; part(wall) { box(0.215f, 0.07f, -0.105f, 0.19f, 0.15f, 0.01f) }
            part(wall) { box(0f, 0.0225f, -0.105f, 0.24f, 0.055f, 0.01f) }; part(wall) { box(0f, 0.132f, -0.105f, 0.24f, 0.026f, 0.01f) }
            part(wall2) { box(0f, 0.008f, -0.099f, 0.62f, 0.016f, 0.004f) }
            part(STEEL) { box(0f, 0.052f, -0.098f, 0.25f, 0.005f, 0.008f) }; part(STEEL) { box(0f, 0.117f, -0.098f, 0.25f, 0.005f, 0.008f) }
            for (x in floatArrayOf(-0.123f, 0f, 0.123f)) part(STEEL) { box(x, 0.085f, -0.098f, 0.005f, 0.065f, 0.007f) }
            for (i in 0 until 24) part(if (i % 2 == 0) YELLOW else DARK) { box(-0.253f + i * 0.022f, 0.0003f, 0.075f, 0.022f, 0.0012f, 0.007f) }
        }.build()
        clutter = ToyBuilder().apply {
            // the jacks under the ship
            for (x in floatArrayOf(-0.026f, 0.036f)) { part(YELLOW, dx = x) { tube(0.0110f, 0.0040f, 0f, 0.010f, 12) }; part(STEEL, dx = x) { tube(0.0026f, 0.0026f, 0.010f, 0.030f, 8) }; part(DARK, dx = x, dy = 0.0305f) { box(0f, 0f, 0f, 0.012f, 0.0025f, 0.012f) } }
            // a red tool chest with its drawers, one pulled out
            val red = c(226, 48, 56); part(red, dx = 0.118f, dy = 0.0195f, dz = -0.070f) { box(0f, 0f, 0f, 0.040f, 0.035f, 0.024f) }
            for (i in 0..2) { val out = if (i == 1) 0.008f else 0.001f; part(c(250, 92, 88), dx = 0.118f, dy = 0.010f + i * 0.0105f, dz = -0.058f + out / 2) { box(0f, 0f, 0f, 0.035f, 0.0080f, out + 0.002f) }; part(WHITE, dx = 0.118f, dy = 0.0115f + i * 0.0105f, dz = -0.0565f + out) { box(0f, 0f, 0f, 0.013f, 0.0018f, 0.002f) } }
            // a traffic cone, a puddle of oil
            val or = c(255, 118, 30); part(or, dx = 0.112f, dz = 0.006f) { tube(0.0098f, 0.0012f, 0.0015f, 0.026f, 14) }; part(WHITE, dx = 0.112f, dz = 0.006f) { tube(0.0074f, 0.0050f, 0.010f, 0.0160f, 14) }; part(or, dx = 0.112f, dy = 0.0010f, dz = 0.006f) { box(0f, 0f, 0f, 0.024f, 0.002f, 0.024f) }
            part(c(70, 30, 130), 0.2f, dx = -0.012f, dz = 0.040f) { tube(0.0130f, 0.0125f, 0.0002f, 0.0012f, 16) }; part(c(70, 30, 130), 0.2f, dx = 0.001f, dz = 0.047f) { tube(0.0060f, 0.0056f, 0.0002f, 0.0011f, 12) }
        }.build()
        // the robot: a round little mechanic on one wheel. It stands at its own origin and looks along -x (at the ship)
        val teal = c(40, 196, 190)
        robot = ToyBuilder().apply {
            part(DARK, dy = 0.0055f) { roundBall(0.0058f, 1) }; part(STEEL) { tube(0.0030f, 0.0045f, 0.009f, 0.0135f, 10) }
            part(teal, dy = 0.0210f) { roundBall(0.0105f, 2) }; part(WHITE, dx = -0.0068f, dy = 0.0205f) { roundBall(0.0052f, 1) }; part(YELLOW, dx = -0.0118f, dy = 0.0212f) { roundBall(0.0014f, 1) }
        }.build()
        robotHead = ToyBuilder().apply {
            part(teal) { box(0f, 0.0065f, 0f, 0.0135f, 0.0115f, 0.0165f) }; part(DARK) { box(-0.0064f, 0.0066f, 0f, 0.0024f, 0.0085f, 0.0140f) }
            for (z in floatArrayOf(-0.0033f, 0.0033f)) part(c(140, 255, 236), 1f, -0.0078f, 0.0068f, z) { roundBall(0.0018f, 1) }
            part(STEEL) { tube(0.0006f, 0.0006f, 0.012f, 0.0175f, 6) }; part(c(255, 70, 60), 0.6f, dy = 0.0185f) { roundBall(0.0019f, 1) }
        }.build()
        // the hammer arm, turning about its shoulder: the arm points along -x
        robotArm = ToyBuilder().apply { limb(STEEL, p(0f, 0f, 0f), p(-0.0125f, 0f, 0f), 0.0019f); part(teal) { roundBall(0.0028f, 1) }; part(DARK, dx = -0.0130f) { roundBall(0.0027f, 1) }
            limb(c(196, 132, 70), p(-0.0130f, -0.004f, 0f), p(-0.0130f, 0.0150f, 0f), 0.0012f); limb(c(196, 204, 220), p(-0.0195f, 0.0160f, 0f), p(-0.0070f, 0.0160f, 0f), 0.0036f, n = 12) }.build()
        robotHold = ToyBuilder().apply { limb(STEEL, p(0f, 0f, 0f), p(-0.0120f, 0.002f, 0f), 0.0019f); part(teal) { roundBall(0.0028f, 1) }; part(DARK, dx = -0.0125f, dy = 0.002f) { roundBall(0.0027f, 1) } }.build()
        // the two pilots, tall and easy like old adventure comics (founder, Dec 23): he in a long sea coat with its collar up,
        // she in a flight suit with a short jacket, high boots and a scarf. The arms are on their own so they can shrug
        for (i in 0..1) { val she = (i == 0) == womanFirst; body[i] = if (she) woman(suit, trim) else man(suit, trim)
            val sleeve = if (she) trim else suit; val w = if (she) 0.0088f else 0.0112f; val r = if (she) 0.0027f else 0.0036f; val glove = if (she) suit else DARK
            arms[i] = ToyBuilder().apply { for (q in floatArrayOf(-1f, 1f)) { val el = p((w + 0.0070f) * q, -0.0150f, 0.001f); val ha = p((w + 0.0185f) * q, -0.0050f, 0.0085f)
                arm(sleeve, glove, p(w * q, 0f, 0f), el, ha, r)
                for (f in -1..1) limb(glove, p(ha[0] + 0.0014f * q, ha[1] + 0.001f, ha[2] + 0.0014f * f), p(ha[0] + 0.0064f * q, ha[1] + 0.0030f, ha[2] + 0.0022f * f), 0.0009f, 0.0006f, 6)
                limb(glove, p(ha[0], ha[1] + 0.001f, ha[2]), p(ha[0] + 0.0008f * q, ha[1] + 0.0052f, ha[2] + 0.001f), 0.0010f, 0.0007f, 6) } }.build()
            rest[i] = ToyBuilder().apply {
                if (she) { arm(sleeve, glove, p(w, 0f, 0f), p(w + 0.0100f, -0.0140f, -0.003f), p(w + 0.0005f, -0.0235f, 0.0035f), r); arm(sleeve, glove, p(-w, 0f, 0f), p(-w - 0.0035f, -0.0160f, -0.001f), p(-w - 0.0030f, -0.0310f, 0.004f), r) }
                else for (q in floatArrayOf(-1f, 1f)) arm(sleeve, sleeve, p(w * q, 0f, 0f), p((w + 0.0058f) * q, -0.0165f, -0.003f), p((w - 0.0005f) * q, -0.0290f, 0.0058f), r)   // hands in his pockets
            }.build() }
        tyre = Toys.tyre(); smokeA = Wreck.smokeA(); smokeB = Wreck.smokeB(); spark = Wreck.spark(); star = Wreck.star()
        ball = ToyBuilder().apply { part(winner, 1f) { roundBall(1f, 1) } }.build()
        lamp = ToyBuilder().apply { part(DARK) { tube(0.0080f, 0.0080f, 0f, 0.003f, 12) }; part(c(255, 60, 50), 1f, dy = 0.003f) { ball(0.0066f, 1f, true) } }.build()
        headProg = Gl.program("uniform mat4 m; attribute vec2 q; varying vec2 uv; void main(){ uv=vec2(q.x*0.5+0.5,0.5-q.y*0.5); gl_Position=m*vec4(q,0.0,1.0); }",
            "precision mediump float; uniform sampler2D s; uniform float a; varying vec2 uv; void main(){ vec4 c=texture2D(s,uv); if(c.a<0.02) discard; gl_FragColor=vec4(c.rgb*a,c.a); }")
    }
    /** A smooth shape through ovals: each is x, y, z of its middle, then half its width and half its depth. */
    private fun ToyBuilder.shape(col: FloatArray, vararg o: FloatArray) = part(col) { val n = 16
        fun at(e: FloatArray, k: Int): FloatArray { val q = 2 * PI.toFloat() * k / n; return p(e[0] + e[3] * cos(q), e[1], e[2] + e[4] * sin(q)) }
        for (i in 0 until o.size - 1) { val a = o[i]; val b = o[i + 1]; val mid = p((a[0] + b[0]) / 2, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2)
            for (k in 0 until n) { val u = at(a, k); val v = at(a, k + 1); val w = at(b, k + 1); val x = at(b, k); triAway(u, v, w, mid); triAway(u, w, x, mid) } }
        for (e in listOf(o.first(), o.last())) { val mid = p(e[0], (o.first()[1] + o.last()[1]) / 2, e[2]); for (k in 0 until n) triAway(p(e[0], e[1], e[2]), at(e, k), at(e, k + 1), mid) } }
    private fun o(x: Float, y: Float, z: Float, rx: Float, rz: Float = rx) = floatArrayOf(x, y, z, rx, rz)
    private fun ToyBuilder.arm(sleeve: FloatArray, glove: FloatArray, sh: FloatArray, el: FloatArray, ha: FloatArray, r: Float) {
        part(sleeve, dx = sh[0], dy = sh[1], dz = sh[2]) { roundBall(r * 1.12f, 1) }; limb(sleeve, sh, el, r, r * 0.85f, 12); part(sleeve, dx = el[0], dy = el[1], dz = el[2]) { roundBall(r * 0.87f, 1) }
        limb(sleeve, el, ha, r * 0.85f, r * 0.72f, 12); part(glove, dx = ha[0], dy = ha[1], dz = ha[2]) { roundBall(r * 0.92f, 1) } }
    private fun man(coat: FloatArray, trim: FloatArray): Toy = ToyBuilder().apply {
        val gold = c(255, 206, 84)
        // wide white trousers, his weight on one leg
        for ((q, z) in listOf(-1f to 0.0f, 1f to 0.0045f)) { shape(trim, o(0.0072f * q, 0.0035f, z, 0.0043f, 0.0046f), o(0.0062f * q, 0.026f, z * 0.8f, 0.0040f, 0.0043f), o(0.0046f * q, 0.050f, 0f, 0.0052f, 0.0056f)); part(DARK, dx = 0.0076f * q, dy = 0.0021f, dz = z + 0.0036f) { box(0f, 0f, 0f, 0.0062f, 0.0042f, 0.0130f) } }
        // the long coat, open at the front over a dark jersey, its collar up
        shape(coat, o(0f, 0.0290f, -0.0008f, 0.0132f, 0.0092f), o(0f, 0.0420f, -0.0004f, 0.0112f, 0.0080f), o(0f, 0.0540f, 0f, 0.0094f, 0.0068f), o(0f, 0.0680f, 0f, 0.0114f, 0.0072f), o(0f, 0.0760f, 0f, 0.0112f, 0.0062f), o(0f, 0.0800f, 0f, 0.0050f, 0.0046f))
        part(trim) { fin(arrayOf(floatArrayOf(-0.0014f, 0.0300f), floatArrayOf(0.0014f, 0.0300f), floatArrayOf(0.0006f, 0.0540f), floatArrayOf(-0.0006f, 0.0540f)), 0.0076f, 0.0030f) }
        part(DARK) { fin(arrayOf(floatArrayOf(0f, 0.0560f), floatArrayOf(0.0042f, 0.0790f), floatArrayOf(-0.0042f, 0.0790f)), 0.0054f, 0.0044f) }
        for (q in floatArrayOf(-1f, 1f)) { part(coat, dz = 0.0074f) { fin(arrayOf(floatArrayOf(0.0004f * q, 0.0550f), floatArrayOf(0.0074f * q, 0.0705f), floatArrayOf(0.0050f * q, 0.0780f), floatArrayOf(0.0034f * q, 0.0770f)), 0f, 0.0016f) }
            for (k in 0..2) part(gold, dx = (0.0042f + 0.0004f * k) * q, dy = 0.0440f + 0.0050f * k, dz = 0.0078f - 0.0004f * k) { roundBall(0.0010f, 0) } }
        shape(coat, o(0f, 0.0780f, -0.0012f, 0.0058f, 0.0050f), o(0f, 0.0850f, -0.0026f, 0.0074f, 0.0050f))
    }.build()
    private fun woman(jacket: FloatArray, suit: FloatArray): Toy = ToyBuilder().apply {
        val gold = c(255, 206, 84)
        for ((q, z) in listOf(-1f to 0.0040f, 1f to 0f)) { val f = if (q < 0) 0.0070f else 0.0040f
            shape(suit, o(f * q, 0.0230f, z, 0.0030f, 0.0033f), o((f + 0.0042f) / 2 * q, 0.0370f, z * 0.5f, 0.0040f, 0.0043f), o(0.0040f * q, 0.0500f, 0f, 0.0050f, 0.0054f))
            // boots to the knee, with a turned-down cuff
            shape(DARK, o(f * q, 0.0030f, z, 0.0026f, 0.0030f), o(f * q, 0.0150f, z, 0.0034f, 0.0037f), o(f * q, 0.0250f, z, 0.0034f, 0.0037f)); shape(jacket, o(f * q, 0.0240f, z, 0.0039f, 0.0042f), o(f * q, 0.0272f, z, 0.0041f, 0.0044f)); part(DARK, dx = f * q, dy = 0.0020f, dz = z + 0.0034f) { box(0f, 0f, 0f, 0.0050f, 0.0040f, 0.0115f) } }
        shape(suit, o(0f, 0.0470f, 0f, 0.0088f, 0.0064f), o(0f, 0.0525f, 0f, 0.0084f, 0.0062f), o(0f, 0.0590f, 0f, 0.0064f, 0.0050f), o(0f, 0.0640f, 0f, 0.0072f, 0.0054f))
        shape(DARK, o(0f, 0.0545f, 0f, 0.0083f, 0.0064f), o(0f, 0.0572f, 0f, 0.0074f, 0.0059f)); part(gold, dy = 0.0558f, dz = 0.0064f) { box(0f, 0f, 0f, 0.0032f, 0.0026f, 0.0012f) }
        // the short jacket, zipped up, and the scarf with its loose end
        shape(jacket, o(0f, 0.0605f, 0f, 0.0076f, 0.0060f), o(0f, 0.0690f, 0f, 0.0088f, 0.0066f), o(0f, 0.0755f, 0f, 0.0090f, 0.0056f), o(0f, 0.0792f, 0f, 0.0042f, 0.0040f)); part(gold, dy = 0.0675f, dz = 0.0064f) { box(0f, 0f, 0f, 0.0009f, 0.0130f, 0.0012f) }
        shape(gold, o(0f, 0.0772f, 0.0004f, 0.0056f, 0.0052f), o(0f, 0.0812f, 0f, 0.0050f, 0.0046f)); part(gold, dz = -0.0050f) { fin(arrayOf(floatArrayOf(-0.0030f, 0.0800f), floatArrayOf(-0.0040f, 0.0765f), floatArrayOf(-0.0205f, 0.0700f), floatArrayOf(-0.0190f, 0.0765f)), 0f, 0.0014f) }
    }.build()

    val view = FloatArray(16); val vp = FloatArray(16); private val pr = FloatArray(16); private val m = FloatArray(16); private val ship = FloatArray(16); private val mm = FloatArray(16)
    fun size(w: Int, h: Int, t: Float) { val asp = w / h.coerceAtLeast(1).toFloat(); toon.aspect = asp; val k = 1f - 0.05f * (t / LENGTH).coerceIn(0f, 1f)
        Matrix.setLookAtM(view, 0, -0.006f, 0.082f * k, 0.300f * k, -0.016f, 0.043f, 0f, 0f, 1f, 0f); Matrix.perspectiveM(pr, 0, 27f, asp, 0.01f, 5f); Matrix.multiplyMM(vp, 0, pr, 0, view, 0) }
    private fun put(q: Toy?, x: Float, y: Float, z: Float, k: Float = 1f, yaw: Float = 0f, roll: Float = 0f, line: Float = 1f, sx: Float = 1f) {
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y, z); if (yaw != 0f) Matrix.rotateM(m, 0, yaw, 0f, 1f, 0f); if (roll != 0f) Matrix.rotateM(m, 0, roll, 0f, 0f, 1f); Matrix.scaleM(m, 0, k * sx, k, k); toon.toy(q, m, view, vp, none, none, line) }
    private fun ease(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

    /** t = seconds into the scene. dm = the ship's own damage at the end of the race, lv = its bought parts. heads = its two pilots' cut-out pictures. */
    fun draw(t: Float, key: String, skin: ShipBody, tex: Int, dm: FloatArray, lv: IntArray, heads: IntArray) {
        // the winner's fireworks, through the window
        for (i in 0..4) { val u = ((t * 0.55f + i * 0.37f) % 1f); val n = (t * 0.55f + i * 0.37f).toInt(); val x = -0.10f + 0.2f * ((i * 0.618f + n * 0.377f) % 1f); val y = 0.075f + 0.030f * ((i * 0.29f + n * 0.53f) % 1f); val g = ease(u * 1.6f)
            for (k in 0 until 11) { val a = 2 * PI.toFloat() * k / 11; put(ball, x + 0.022f * g * cos(a), y + 0.022f * g * sin(a) - 0.008f * u * u, -0.16f, 0.0019f * (1f - u) + 0.00001f, line = 0f) } }
        put(room, 0f, 0f, 0f, line = 0.7f); put(clutter, 0f, 0f, 0f)
        put(tyre, 0.150f, 0.0135f, -0.052f, 1f, 65f); put(tyre, 0.128f, 0.0136f, -0.036f, 1f, -12f); put(lamp, 0.118f, 0.037f, -0.070f, if ((t * 2f).toInt() % 2 == 0) 1f else 0.94f)
        // the beat: three knocks, a proud pause, and the wing falls off again
        val u = t % LOOP; val fallT = 2.05f; val fall = ((u - fallT) / 0.42f).coerceIn(0f, 1f); val back = ease((u - 3.55f) / 0.55f); val knock = if (u < 1.5f) (u % 0.5f) / 0.5f else 0f
        val hit = u < 1.7f && (u % 0.5f) > 0.40f || u in 1.5f..1.56f; val jolt = if (u < 1.6f && u > 0.45f && (u % 0.5f) < 0.10f) 0.0006f * sin(t * 120f) else 0f
        // the ship on its jacks, with the wing always off (the robot has it), everything else as the race left it
        val d = dm.clone(); d[1] = maxOf(d[1], Wreck.GONE + 0.05f)
        Matrix.setIdentityM(ship, 0); Matrix.translateM(ship, 0, 0.006f, 0.0345f + jolt, 0f); Matrix.rotateM(ship, 0, YAW, 0f, 1f, 0f); Matrix.rotateM(ship, 0, -3f, 0f, 0f, 1f); Matrix.scaleM(ship, 0, BIG, BIG, BIG)
        wrecks.ship(key, skin, tex, ship, view, vp, none, none, d, lv, t, 9f, 0, false, smoke = false)
        val drop = if (fall < 1f) fall * fall else 1f; val hop = if (u > fallT + 0.42f && u < 2.75f) abs(sin((u - fallT - 0.42f) * 12f)) * 0.0035f * (2.75f - u) / 0.28f else 0f; val down = drop * (1f - back)
        wrecks.wing(key, tex, ship, view, vp, none, d, 0.0015f + 0.010f * down, -0.0185f * down + hop.coerceAtLeast(0f) * down, if (fall == 0f && u > 1.55f) 5f * sin(t * 14f) else 24f * down)
        // smoke rises off the engine, more the worse it is; sparks jump where the wing was
        val hurt = (Wreck.sum(dm) / Wreck.OUT).coerceIn(0f, 1f); val e = floatArrayOf(-0.030f, 0.010f, 0f, 1f); val w = FloatArray(4); Matrix.multiplyMV(w, 0, ship, 0, e, 0); val n = 6 + (hurt * 8).toInt()
        for (i in 0 until n) { val v = (t * 0.33f + i / n.toFloat()) % 1f; put(if (i % 2 == 0) smokeA else smokeB, w[0] + 0.006f * sin(i * 2.3f + t * 0.8f) * v - 0.008f * v, w[1] + 0.055f * v, w[2], (0.0022f + 0.0058f * v) * (0.7f + 0.5f * hurt) * (if (v > 0.7f) (1f - v) / 0.3f else 1f), line = 0.7f) }
        val s = wrecks.stump(key); val sp = floatArrayOf(s[0], s[1], s[2], 1f); Matrix.multiplyMV(w, 0, ship, 0, sp, 0)
        if (hit || fall in 0.01f..0.9f) for (i in 0..8) { val a = i * 0.7f + (t * 9f).toInt(); val r = 0.007f + 0.013f * ((i * 0.618f) % 1f); put(spark, w[0] + r * cos(a), w[1] + r * sin(a) * 0.9f, w[2] + 0.012f, 0.0062f, 0f, Math.toDegrees(a.toDouble()).toFloat(), 0.4f) }
        if (hit) put(star, w[0] + 0.004f, w[1] + 0.003f, w[2] + 0.014f, 0.0075f, line = 0f)
        // the robot: knocks, waits proudly, then looks down at the wing on the floor
        val rx = w[0] + 0.034f; val rz = w[2] + 0.026f; val ry = 32f; val sad = ease((u - 2.3f) / 0.3f) * (1f - ease((u - 3.5f) / 0.3f)); val proud = ease((u - 1.55f) / 0.2f) * (1f - ease((u - 2.1f) / 0.1f))
        put(robot, rx, 0f, rz, RB, ry)
        fun of(q: Toy?, x: Float, y: Float, z: Float, roll: Float) { Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, rx, 0f, rz); Matrix.rotateM(m, 0, ry, 0f, 1f, 0f); Matrix.scaleM(m, 0, RB, RB, RB); Matrix.translateM(m, 0, x, y, z); Matrix.rotateM(m, 0, roll, 0f, 0f, 1f); toon.toy(q, m, view, vp, none) }
        of(robotHead, 0f, 0.0300f + 0.0010f * proud, 0f, 24f * sad - 8f * proud)
        val swing = if (u < 1.5f) (if (knock < 0.8f) -62f * ease(knock / 0.7f) else -62f + 92f * ((knock - 0.8f) / 0.2f)) else -20f * (1f - sad) + 40f * sad
        of(robotArm, -0.004f, 0.0240f, 0.0095f, swing); of(robotHold, -0.004f, 0.0240f, -0.0095f, -10f + 45f * sad)
        // the pilots: a big shrug when it falls, and their heads tip
        val shrug = ease((u - 2.35f) / 0.25f) * (1f - ease((u - 3.6f) / 0.4f)); val idle = 0.0004f * sin(t * 2.6f)
        for (i in 0..1) { val x = if (i == 0) -0.076f else -0.117f; val z = if (i == 0) 0.022f else 0.008f; val k = 0.92f; val yaw = 14f
            put(body[i], x, 0f, z, k, yaw)
            val up = shrug > 0.35f; val lift = 0.0752f + (if (up) 0.0026f * shrug else 0f) + idle
            Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, lift * k, z); Matrix.rotateM(m, 0, yaw, 0f, 1f, 0f); Matrix.scaleM(m, 0, k, k, k)
            toon.toy(if (up) arms[i] else rest[i], m, view, vp, none)
            head(heads.getOrElse(i) { 0 }, x, 0.0955f * k + idle, z + 0.003f, 0.0170f * k, (if (i == 0) -1f else 1f) * (1f + 8f * shrug)) }
    }
    private fun head(tex: Int, x: Float, y: Float, z: Float, r: Float, roll: Float) {
        if (tex == 0) return
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y, z); Matrix.translateM(m, 0, 0f, -r, 0f); Matrix.rotateM(m, 0, roll, 0f, 0f, 1f); Matrix.translateM(m, 0, 0f, r, 0f); Matrix.scaleM(m, 0, r, r, r); Matrix.multiplyMM(mm, 0, vp, 0, m, 0)
        GLES20.glUseProgram(headProg); GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(headProg, "m"), 1, false, mm, 0); GLES20.glUniform1f(GLES20.glGetUniformLocation(headProg, "a"), 1f)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex); GLES20.glUniform1i(GLES20.glGetUniformLocation(headProg, "s"), 0)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        val l = GLES20.glGetAttribLocation(headProg, "q"); quad.position(0); GLES20.glVertexAttribPointer(l, 2, GLES20.GL_FLOAT, false, 0, quad); GLES20.glEnableVertexAttribArray(l); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4); GLES20.glDisableVertexAttribArray(l); GLES20.glDisable(GLES20.GL_DEPTH_TEST)
    }
    companion object { const val LENGTH = 8.6f; const val LOOP = 4.3f; private const val YAW = 38f; private const val BIG = 1.45f; private const val RB = 1.15f }
}
