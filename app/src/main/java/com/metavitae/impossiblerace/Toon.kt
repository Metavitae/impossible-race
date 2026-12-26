package com.metavitae.impossiblerace

import android.opengl.GLES20
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The new look (founder, Dec 23 2026: tracks, objects and ships must match the new pilots): flat bright colours,
 * a two-step shadow and a dark ink outline round every solid thing, like the drawings.
 */
private fun fbuf(a: FloatArray): FloatBuffer = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); position(0) }

/** How far a shape reaches from its own middle point, with a little room for the ink. */
fun reach(d: FloatArray, stride: Int): Float { var m = 0f; for (i in 0 until d.size / stride) { val x = d[i * stride]; val y = d[i * stride + 1]; val z = d[i * stride + 2]; m = maxOf(m, x * x + y * y + z * z) }; return sqrt(m) * 1.05f + 0.003f }

/** The outline's own copy of a shape: x, y, z and a normal averaged over every face that meets there, so the ink has no gaps. */
private fun ink(d: FloatArray, stride: Int): FloatBuffer {
    val n = d.size / stride; val sum = HashMap<Long, FloatArray>(n)
    fun key(i: Int): Long { fun q(v: Float): Long { return Math.round(v * 40000f).toLong() and 0x1FFFFFL }; return q(d[i * stride]) or (q(d[i * stride + 1]) shl 21) or (q(d[i * stride + 2]) shl 42) }
    for (i in 0 until n) { val s = sum.getOrPut(key(i)) { FloatArray(3) }; for (k in 0..2) s[k] += d[i * stride + 3 + k] }
    val o = FloatArray(n * 6)
    for (i in 0 until n) { val s = sum[key(i)]!!; val l = sqrt(s[0] * s[0] + s[1] * s[1] + s[2] * s[2]).coerceAtLeast(1e-6f)
        for (k in 0..2) { o[i * 6 + k] = d[i * stride + k]; o[i * 6 + 3 + k] = s[k] / l } }
    return fbuf(o)
}

/** A coloured object: x, y, z, nx, ny, nz, r, g, b, glow (0 = shaded, 1 = shines on its own). */
class Toy(d: FloatArray) { val count = d.size / 10; val reach = reach(d, 10); val buf = fbuf(d); val edge = ink(d, 10); val triangles get() = count / 3 }

/** A ship's body with its painted drawing: x, y, z, nx, ny, nz and which way it broadly faces (made by art/ship_bodies.py); size = its height and width. */
class ShipBody(d: FloatArray, val high: Float, val wide: Float) {
    val count = d.size / 9; val reach = reach(d, 9); val buf = fbuf(d); val edge = ink(d, 9); val triangles get() = count / 3
    /** The bare shape, for the see-through ghost. */
    val plain = Solid(FloatArray(count * 6) { i -> d[i / 6 * 9 + i % 6] })
    companion object {
        fun read(bytes: ByteArray, high: Float, wide: Float): ShipBody { val f = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer(); return ShipBody(FloatArray(f.remaining()).also { f.get(it) }, high, wide) }
    }
}

/** Builds a toy out of coloured parts. Every part is turned to face outwards from its own middle. */
class ToyBuilder {
    private val d = ArrayList<Float>()
    fun part(c: FloatArray, glow: Float = 0f, dx: Float = 0f, dy: Float = 0f, dz: Float = 0f, outward: Boolean = true, shape: Builder.() -> Unit) {
        val s = Builder().apply(shape).build(); val f = FloatArray(s.count * 6); s.buf.position(0); s.buf.get(f); s.buf.position(0)
        val m = FloatArray(3); for (i in 0 until s.count) for (k in 0..2) m[k] += f[i * 6 + k] / s.count
        for (t in 0 until s.count / 3) {
            val b = t * 18; var dot = 0f
            for (k in 0..2) dot += ((f[b + k] + f[b + 6 + k] + f[b + 12 + k]) / 3 - m[k]) * (f[b + 3 + k] + f[b + 9 + k] + f[b + 15 + k])
            val turn = outward && dot < 0
            // the order of the corners must agree with the way the face looks (the ink is drawn by corner order)
            val e = FloatArray(3) { f[b + 6 + it] - f[b + it] }; val g = FloatArray(3) { f[b + 12 + it] - f[b + it] }
            val w = (e[1] * g[2] - e[2] * g[1]) * f[b + 3] + (e[2] * g[0] - e[0] * g[2]) * f[b + 4] + (e[0] * g[1] - e[1] * g[0]) * f[b + 5]
            val order = if ((w < 0) != turn) intArrayOf(0, 2, 1) else intArrayOf(0, 1, 2)
            for (v in order) { val q = b + v * 6; d.add(f[q] + dx); d.add(f[q + 1] + dy); d.add(f[q + 2] + dz); for (k in 3..5) d.add(if (turn) -f[q + k] else f[q + k]); d.add(c[0]); d.add(c[1]); d.add(c[2]); d.add(glow) }
        }
    }
    /** An outline in (x, y), t thick along z; must bulge outwards everywhere (cut other shapes in pieces). */
    fun slab(c: FloatArray, t: Float, glow: Float = 0f, dz: Float = 0f, vararg p: Float) = part(c, glow, dz = dz) { fin(Array(p.size / 2) { floatArrayOf(p[it * 2], p[it * 2 + 1]) }, 0f, t) }
    fun build() = Toy(d.toFloatArray())
}

/** The nine pickups and the hazards they leave, as in the founder's approved Canva sheet. About 0.015 in radius. */
object Toys {
    private fun c(r: Int, g: Int, b: Int) = floatArrayOf(r / 255f, g / 255f, b / 255f)
    private val WHITE = c(250, 250, 252); private val STEEL = c(150, 158, 172); private val DARK = c(38, 40, 52)
    private fun Builder.along(r0: Float, r1: Float, a: Float, b: Float, n: Int = 14) = loft(arrayOf(floatArrayOf(a, 0f, r0, r0), floatArrayOf(b, 0f, r1, r1)), n)

    /** Nose along +x. */
    fun rocket(): Toy = ToyBuilder().apply {
        val red = c(255, 74, 38); val blue = c(32, 120, 235)
        part(red) { loft(arrayOf(floatArrayOf(-0.009f, 0f, 0.0036f, 0.0036f), floatArrayOf(-0.004f, 0f, 0.0056f, 0.0056f), floatArrayOf(0.003f, 0f, 0.0056f, 0.0056f)), 14) }
        part(WHITE) { along(0.0058f, 0.0055f, 0.003f, 0.0055f) }
        part(red) { loft(arrayOf(floatArrayOf(0.0055f, 0f, 0.0054f, 0.0054f), floatArrayOf(0.011f, 0f, 0.0034f, 0.0034f), floatArrayOf(0.015f, 0f, 0f, 0f)), 14) }
        for (k in 0 until 3) { val a = 2 * PI.toFloat() * k / 3 + PI.toFloat() / 2
            part(blue) { plate(arrayOf(floatArrayOf(-0.002f, 0.0045f), floatArrayOf(-0.009f, 0.0115f), floatArrayOf(-0.013f, 0.0115f), floatArrayOf(-0.009f, 0.0030f)), 0.0022f) { u, v, w -> floatArrayOf(u, v * sin(a) + w * cos(a), v * cos(a) - w * sin(a)) } } }
        part(DARK) { along(0.0030f, 0.0036f, -0.0108f, -0.009f) }
        part(c(255, 196, 40), 1f) { loft(arrayOf(floatArrayOf(-0.0108f, 0f, 0.0028f, 0.0028f), floatArrayOf(-0.0135f, 0f, 0.0032f, 0.0032f), floatArrayOf(-0.019f, 0f, 0f, 0f)), 10) }
    }.build()

    private val HEATER = floatArrayOf(-0.0115f, 0.011f, 0f, 0.0145f, 0.0115f, 0.011f, 0.0108f, 0.000f, 0.0070f, -0.0085f, 0f, -0.0145f, -0.0070f, -0.0085f, -0.0108f, 0.000f)
    fun shield(): Toy = ToyBuilder().apply {
        slab(c(205, 232, 255), 0.0050f, p = HEATER)
        val k = 0.78f; val m = HEATER.map { it * k }
        slab(c(28, 110, 240), 0.0066f, p = m.toFloatArray())
        slab(c(92, 176, 255), 0.0074f, p = floatArrayOf(m[0], m[1], m[2], m[3], 0f, m[11], m[12], m[13], m[14], m[15]))
    }.build()

    private fun ToyBuilder.bolt(x: Float, y: Float, col: FloatArray) {
        slab(col, 0.0048f, 0.35f, 0f, x + 0.0005f, y + 0.0130f, x + 0.0060f, y + 0.0130f, x + 0.0022f, y + 0.0010f, x - 0.0048f, y - 0.0010f)
        slab(col, 0.0048f, 0.35f, 0f, x - 0.0022f, y + 0.0015f, x + 0.0052f, y + 0.0028f, x - 0.0052f, y - 0.0130f)
    }
    fun warp(): Toy = ToyBuilder().apply { bolt(-0.0055f, 0f, c(120, 216, 255)); bolt(0.0065f, -0.0010f, c(66, 150, 255)) }.build()

    /** Standing up in the (x, y) plane. */
    fun tyre(): Toy = ToyBuilder().apply {
        val n = 18; val prof = arrayOf(floatArrayOf(0.0070f, 0.0042f), floatArrayOf(0.0118f, 0.0050f), floatArrayOf(0.0132f, 0.0034f), floatArrayOf(0.0132f, -0.0034f), floatArrayOf(0.0118f, -0.0050f), floatArrayOf(0.0070f, -0.0042f))
        part(DARK, outward = false) { for (i in 0 until n) { val a = 2 * PI.toFloat() * i / n; val b = 2 * PI.toFloat() * (i + 1) / n; val mid = (a + b) / 2; val ref = floatArrayOf(0.0098f * cos(mid), 0.0098f * sin(mid), 0f)
            for (j in prof.indices) { val p = prof[j]; val q = prof[(j + 1) % prof.size]; fun at(r: FloatArray, t: Float) = floatArrayOf(r[0] * cos(t), r[0] * sin(t), r[1])
                triAway(at(p, a), at(p, b), at(q, b), ref); triAway(at(p, a), at(q, b), at(q, a), ref) } } }
        for (i in 0 until 12) { val a = 2 * PI.toFloat() * i / 12; part(c(64, 68, 84), dx = 0.0136f * cos(a), dy = 0.0136f * sin(a)) { box(0f, 0f, 0f, 0.0030f, 0.0030f, 0.0084f) } }
        part(c(46, 214, 92)) { plate(Array(14) { i -> val a = 2 * PI.toFloat() * i / 14; floatArrayOf(0.0072f * cos(a), 0.0072f * sin(a)) }, 0.0070f) { u, v, w -> floatArrayOf(u, v, w) } }
        part(WHITE) { plate(Array(10) { i -> val a = 2 * PI.toFloat() * i / 10; floatArrayOf(0.0028f * cos(a), 0.0028f * sin(a)) }, 0.0086f) { u, v, w -> floatArrayOf(u, v, w) } }
    }.build()

    fun hourglass(): Toy = ToyBuilder().apply {
        for (s in floatArrayOf(1f, -1f)) part(STEEL) { tube(0.0098f, 0.0098f, 0.0115f * s, 0.0145f * s, 16) }
        val glass = c(214, 240, 255); val sand = c(255, 190, 40)
        part(sand, 0.2f) { tube(0.0012f, 0.0058f, 0.001f, 0.0062f, 14) }; part(glass) { tube(0.0058f, 0.0078f, 0.0062f, 0.0115f, 14) }
        part(glass) { tube(0.0050f, 0.0012f, -0.0052f, -0.001f, 14) }; part(sand, 0.2f) { tube(0.0078f, 0.0050f, -0.0115f, -0.0052f, 14) }
        for (i in 0 until 3) { val a = 2 * PI.toFloat() * i / 3; part(STEEL, dx = 0.0088f * cos(a), dz = 0.0088f * sin(a)) { tube(0.0011f, 0.0011f, -0.0116f, 0.0116f, 6) } }
    }.build()

    fun oilCan(): Toy = ToyBuilder().apply {
        val v = c(136, 54, 226); val l = c(182, 108, 255)
        part(v, dy = -0.0025f) { box(0f, 0f, 0f, 0.0170f, 0.0170f, 0.0085f) }
        part(l, dy = -0.0030f) { box(0f, 0f, 0f, 0.0110f, 0.0100f, 0.0096f) }
        part(v, dx = -0.0040f, dy = 0.0100f) { box(0f, 0f, 0f, 0.0072f, 0.0026f, 0.0040f) }; part(v, dx = -0.0068f, dy = 0.0076f) { box(0f, 0f, 0f, 0.0022f, 0.0036f, 0.0040f) }
        part(v) { fin(arrayOf(floatArrayOf(0.0030f, 0.0055f), floatArrayOf(0.0080f, 0.0055f), floatArrayOf(0.0135f, 0.0120f), floatArrayOf(0.0112f, 0.0140f)), 0f, 0.0046f) }
        part(DARK, dx = 0.0126f, dy = 0.0133f) { roundBall(0.0024f, 0) }
    }.build()

    private fun ToyBuilder.shard(col: FloatArray, x: Float, z: Float, h: Float, r: Float, lx: Float, lz: Float, y: Float = -0.010f) = part(col, 0.15f) {
        fun ring(k: Float, yy: Float) = Array(5) { i -> val a = 2 * PI.toFloat() * i / 5; floatArrayOf(x + lx * k + r * (if (k == 0f) 0.75f else 1f) * cos(a), yy, z + lz * k + r * (if (k == 0f) 0.75f else 1f) * sin(a)) }
        val a = ring(0f, y); val b = ring(0.68f, y + h * 0.68f); val top = floatArrayOf(x + lx, y + h, z + lz); val ref = floatArrayOf(x + lx / 2, y + h / 2, z + lz / 2)
        for (i in 0 until 5) { val j = (i + 1) % 5; triAway(a[i], a[j], b[j], ref); triAway(a[i], b[j], b[i], ref); triAway(b[i], b[j], top, ref) }
        triAway(a[0], a[1], a[2], ref); triAway(a[0], a[2], a[3], ref); triAway(a[0], a[3], a[4], ref)
    }
    fun ice(): Toy = ToyBuilder().apply {
        shard(c(150, 232, 255), 0f, 0f, 0.0270f, 0.0050f, 0.0005f, 0f); shard(c(84, 200, 250), 0.0062f, 0.0030f, 0.0185f, 0.0038f, 0.0050f, 0.002f); shard(c(196, 244, 255), -0.0060f, 0.0035f, 0.0200f, 0.0038f, -0.0045f, 0.002f)
        shard(c(96, 208, 252), 0.0020f, -0.0062f, 0.0165f, 0.0036f, 0.002f, -0.0045f); shard(c(170, 238, 255), -0.0030f, 0.0078f, 0.0120f, 0.0030f, -0.001f, 0.0045f)
    }.build()

    private fun ToyBuilder.shine(x: Float, y: Float, z: Float, r: Float) = part(WHITE, 1f, x, y, z) { roundBall(r, 0) }
    fun glue(): Toy = ToyBuilder().apply {
        val g = c(150, 232, 30)
        part(g, dy = 0.001f) { rock(0.0115f, 4.2f, 0.16f, level = 1) }
        for (k in 0 until 4) { val a = k * 1.6f + 0.4f; part(g, dx = 0.0085f * cos(a), dy = -0.0085f - 0.0022f * (k % 2), dz = 0.0085f * sin(a)) { rock(0.0044f, a * 3f, 0.12f, level = 0) } }
        shine(0.0045f, 0.0085f, 0.0065f, 0.0021f); shine(-0.0060f, 0.0080f, -0.0055f, 0.0017f)
    }.build()
    fun oil(): Toy = ToyBuilder().apply {
        part(c(104, 36, 196)) { rock(0.0120f, 1.9f, 0.20f, level = 1) }
        for (k in 0 until 4) { val a = k * 1.7f; part(c(150, 74, 240), dx = 0.0165f * cos(a), dy = 0.005f * sin(a * 2.3f), dz = 0.0165f * sin(a)) { roundBall(0.0030f + 0.0006f * (k % 2), 0) } }
        shine(0.0050f, 0.0085f, 0.0065f, 0.0022f); shine(-0.0070f, 0.0072f, -0.0060f, 0.0018f)
    }.build()
    fun meteor(r: Float = 0.0115f): Toy = ToyBuilder().apply {
        part(c(168, 74, 40)) { rock(r, 3.7f, 0.22f, level = 1) }
        for ((k, q) in listOf(floatArrayOf(0.6f, 0.6f, 0.52f), floatArrayOf(-0.7f, 0.3f, 0.64f), floatArrayOf(0.2f, 0.75f, -0.62f), floatArrayOf(-0.55f, -0.4f, -0.72f), floatArrayOf(0.85f, -0.3f, -0.42f)).withIndex())
            part(c(255, 138, 34), 0.8f, q[0] * r * 0.86f, q[1] * r * 0.86f, q[2] * r * 0.86f) { roundBall(r * (0.27f - 0.03f * (k % 3)), 0) }
    }.build()
    /** Its flames, behind it (along -x). */
    fun fireTail(): Toy = ToyBuilder().apply {
        part(c(255, 92, 24), 1f) { loft(arrayOf(floatArrayOf(0.004f, 0f, 0.0110f, 0.0110f), floatArrayOf(-0.008f, 0f, 0.0110f, 0.0110f), floatArrayOf(-0.034f, 0f, 0f, 0f)), 9) }
    }.build()
    fun asteroid(k: Int): Toy = ToyBuilder().apply { part(if (k % 2 == 0) c(122, 104, 150) else c(148, 112, 104)) { rock(0.010f, 1.1f + k * 1.7f, 0.30f, level = 0) } }.build()
    fun of(s: Solid, col: FloatArray, glow: Float = 0f): Toy = ToyBuilder().apply { part(col, glow, outward = false) { add(s) } }.build()
}

/** Draws toys and ship bodies. One per Scene; init() on the drawing thread. */
class Toon {
    private var toyProg = 0; private var shipProg = 0; private var inkProg = 0; private var bubProg = 0
    /** Shapes on the chip (shared with the Scene that owns this). */
    val store = Store()
    private val loc = HashMap<Int, HashMap<String, Int>>(); private val mvp = FloatArray(16); private val mv = FloatArray(16)
    /** Where a drawing program keeps a setting: asked once, then remembered (asking for every shape is slow). */
    fun where(p: Int, n: String) = u(p, n)
    fun whereIn(p: Int, n: String) = at(p, n)
    private fun u(p: Int, n: String) = loc.getOrPut(p) { HashMap() }.getOrPut(n) { GLES20.glGetUniformLocation(p, n) }
    private fun at(p: Int, n: String) = loc.getOrPut(-p) { HashMap() }.getOrPut(n) { GLES20.glGetAttribLocation(p, n) }
    var triangles = 0
    /** The thickest the ink may get, in the race's own size; the films are far bigger, so they lift it. */
    var inkCap = 0.0021f
    /** 1 / (screen width / height): keeps the ink equally thick up and across. */
    var aspect = 1.7f

    fun init() {
        loc.clear(); store.clear()
        val top = "uniform mat4 m; uniform mat4 mv; uniform mat4 wm; attribute vec3 p; attribute vec3 n; varying vec3 vn; varying vec3 wp; "
        val main = "vn=(mv*vec4(n,0.0)).xyz; wp=(wm*vec4(p,1.0)).xyz; gl_Position=m*vec4(p,1.0); }"
        // two steps of light, the edge between them softened by a hair so it never crawls
        val head = "precision mediump float; uniform vec4 gc; varying vec3 vn; varying vec3 wp; "
        val clip = "if(gc.w>0.0 && length(wp-gc.xyz)>gc.w*0.92) discard; vec3 N=normalize(vn); float l=smoothstep(0.10,0.16,dot(N,normalize(vec3(-0.35,0.85,0.40)))); "
        toyProg = Gl.program(top + "attribute vec4 k; varying vec4 vk; void main(){ vk=k; " + main,
            head + "varying vec4 vk; uniform vec4 em; void main(){ " + clip + "vec3 c=vk.rgb*mix(mix(vec3(0.56,0.50,0.68),vec3(1.0),l),vec3(1.0),vk.a); gl_FragColor=vec4(mix(c,em.rgb,em.a),1.0); }")
        shipProg = Gl.program(top + "attribute vec3 k; varying vec3 vk; varying vec3 op; void main(){ vk=k; op=p; " + main,
            head + "varying vec3 vk; varying vec3 op; uniform vec2 sz; uniform sampler2D tx; uniform vec4 em; uniform float sc; void main(){ " + clip +
            // the four panels of the ship's picture: top, underside, side, rear; the point takes the one it faces most
            "float X=clamp(0.5+op.x/0.076,0.004,0.996); float Y=clamp(0.5-(op.y-0.006)/sz.x,0.01,0.99); float Z=clamp(0.5+op.z/sz.y,0.006,0.994); vec3 o=normalize(vk);" +
            "vec3 t0=texture2D(tx,vec2(X,Z*0.3594)).rgb; vec3 t1=texture2D(tx,vec2(X,0.3594+(1.0-Z)*0.3594)).rgb; vec3 t2=texture2D(tx,vec2(X*0.625,0.71875+Y*0.28125)).rgb; vec3 t3=texture2D(tx,vec2(0.625+Z*0.375,0.71875+Y*0.28125)).rgb;" +
            "float a0=o.y*1.3; float a1=-o.y; float a2=abs(o.z); float a3=-o.x*1.05; vec3 pc=a0>a1?t0:t1; float pm=max(a0,a1); if(a2>pm){pc=t2;pm=a2;} if(a3>pm) pc=t3; vec3 c=pc*mix(vec3(0.74,0.70,0.82),vec3(1.06),l); " +
            // burnt patches, hard-edged like the drawings; more of them the worse the damage (sc 0..0.5)
            "if(sc>0.0){ float h=sin(op.x*560.0+2.1*sin(op.z*420.0))*sin(op.z*610.0+1.7*sin(op.x*380.0+1.0))+0.35*sin(op.x*1500.0)*sin(op.z*1400.0); c=h>1.0-sc?c*0.26+0.03:(h>0.86-sc?c*0.62:c); } gl_FragColor=vec4(mix(c,em.rgb,em.a),1.0); }")
        inkProg = Gl.program("uniform mat4 m; uniform mat4 wm; uniform vec3 w; attribute vec3 p; attribute vec3 n; varying vec3 wp; void main(){ wp=(wm*vec4(p,1.0)).xyz; vec4 q=m*vec4(p,1.0); vec4 r=m*vec4(p+n*0.001,1.0); vec2 d=(r.xy/r.w-q.xy/q.w)*vec2(w.z,1.0); float s=length(d); d=s>0.000001?d/s:vec2(0.0); q.xy+=d*vec2(1.0/w.z,1.0)*min(w.x*q.w,w.y); gl_Position=q; }",
            "precision mediump float; uniform vec4 gc; uniform vec3 c; varying vec3 wp; void main(){ if(gc.w>0.0 && length(wp-gc.xyz)>gc.w*0.92) discard; gl_FragColor=vec4(c,1.0); }")
        bubProg = Gl.program(top + "void main(){ " + main,
            head + "uniform vec4 c; void main(){ if(gc.w>0.0 && length(wp-gc.xyz)>gc.w*0.92) discard; vec3 N=normalize(vn); float z=abs(N.z); float r=1.0-smoothstep(0.42,0.52,z); float h=smoothstep(0.955,0.965,dot(N,normalize(vec3(-0.45,0.55,0.70)))); float a=(0.10+0.75*r)*c.a; vec3 k=mix(c.rgb,vec3(1.0),0.25*r); a=max(a,h*0.9*c.a); k=mix(k,vec3(1.0),h); gl_FragColor=vec4(k*a,a); }")
    }
    private fun use(p: Int, model: FloatArray, view: FloatArray, vp: FloatArray, gc: FloatArray) {
        GLES20.glUseProgram(p); Matrix.multiplyMM(mvp, 0, vp, 0, model, 0); GLES20.glUniformMatrix4fv(u(p, "m"), 1, false, mvp, 0); GLES20.glUniformMatrix4fv(u(p, "wm"), 1, false, model, 0)
        if (p != inkProg) { Matrix.multiplyMM(mv, 0, view, 0, model, 0); GLES20.glUniformMatrix4fv(u(p, "mv"), 1, false, mv, 0) }
        GLES20.glUniform4f(u(p, "gc"), gc[0], gc[1], gc[2], gc[3])
    }
    private fun feed(p: Int, b: FloatBuffer, stride: Int, extra: Int, count: Int) {
        val a = at(p, "p"); val n = at(p, "n"); val k = if (extra > 0) at(p, "k") else -1
        store.on(b)
        GLES20.glVertexAttribPointer(a, 3, GLES20.GL_FLOAT, false, stride, 0); GLES20.glEnableVertexAttribArray(a)
        GLES20.glVertexAttribPointer(n, 3, GLES20.GL_FLOAT, false, stride, 12); GLES20.glEnableVertexAttribArray(n)
        if (k >= 0) { GLES20.glVertexAttribPointer(k, extra, GLES20.GL_FLOAT, false, stride, 24); GLES20.glEnableVertexAttribArray(k) }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, count); store.off(); triangles += count / 3
        GLES20.glDisableVertexAttribArray(a); GLES20.glDisableVertexAttribArray(n); if (k >= 0) GLES20.glDisableVertexAttribArray(k)
    }
    private fun begin() { GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDisable(GLES20.GL_BLEND); GLES20.glDepthMask(true) }
    private fun end() { GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glEnable(GLES20.GL_BLEND) }
    private val INK = floatArrayOf(0.035f, 0.03f, 0.085f)
    /** The back of the shape, a little bigger, all ink. `size` = how big one unit of the model is drawn (keeps the line thin when far). */
    private fun outline(edge: FloatBuffer, count: Int, model: FloatArray, view: FloatArray, vp: FloatArray, gc: FloatArray, w: Float) {
        use(inkProg, model, view, vp, gc); GLES20.glUniform3f(u(inkProg, "w"), 0.0062f * w, inkCap * w, aspect); GLES20.glUniform3f(u(inkProg, "c"), INK[0], INK[1], INK[2])
        GLES20.glEnable(GLES20.GL_CULL_FACE); GLES20.glCullFace(GLES20.GL_FRONT); feed(inkProg, edge, 24, 0, count); GLES20.glCullFace(GLES20.GL_BACK); GLES20.glDisable(GLES20.GL_CULL_FACE)
    }
    private val NONE = FloatArray(4)
    /** Nothing of it can be on the screen: behind the camera, or past an edge. `radius` = its reach in its own units. */
    private fun unseen(model: FloatArray, vp: FloatArray, radius: Float): Boolean {
        val x = model[12]; val y = model[13]; val z = model[14]; var big = 0f
        for (c in 0..2) big = maxOf(big, sqrt(model[c * 4] * model[c * 4] + model[c * 4 + 1] * model[c * 4 + 1] + model[c * 4 + 2] * model[c * 4 + 2]))
        val r = radius * big
        fun at(k: Int) = vp[k] * x + vp[k + 4] * y + vp[k + 8] * z + vp[k + 12]
        fun len(k: Int) = sqrt(vp[k] * vp[k] + vp[k + 4] * vp[k + 4] + vp[k + 8] * vp[k + 8])
        val w = at(3); val rw = r * len(3)
        return w < -rw || kotlin.math.abs(at(0)) > w + rw + r * len(0) || kotlin.math.abs(at(1)) > w + rw + r * len(1)
    }
    /** em = a colour laid over it (r, g, b, how much): danger red and the like. */
    fun toy(t: Toy?, model: FloatArray, view: FloatArray, vp: FloatArray, gc: FloatArray, em: FloatArray = NONE, line: Float = 1f) {
        if (t == null || unseen(model, vp, t.reach)) return; begin(); if (line > 0f) outline(t.edge, t.count, model, view, vp, gc, line)
        use(toyProg, model, view, vp, gc); GLES20.glUniform4f(u(toyProg, "em"), em[0], em[1], em[2], em[3]); feed(toyProg, t.buf, 40, 4, t.count); end()
    }
    fun ship(s: ShipBody, tex: Int, model: FloatArray, view: FloatArray, vp: FloatArray, gc: FloatArray, em: FloatArray = NONE, burnt: Float = 0f) {
        if (unseen(model, vp, s.reach)) return; begin(); outline(s.edge, s.count, model, view, vp, gc, 1f)
        use(shipProg, model, view, vp, gc); GLES20.glUniform4f(u(shipProg, "em"), em[0], em[1], em[2], em[3])
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex); GLES20.glUniform1i(u(shipProg, "tx"), 0)
        GLES20.glUniform1f(u(shipProg, "sc"), burnt); GLES20.glUniform2f(u(shipProg, "sz"), s.high, s.wide); feed(shipProg, s.buf, 36, 3, s.count); end()
    }
    /** A clear bubble: a bright rim, a shine, and nothing in the middle, so what it holds is easy to see. */
    fun bubble(s: Solid?, model: FloatArray, view: FloatArray, vp: FloatArray, gc: FloatArray, c: FloatArray, a: Float) {
        if (s == null || unseen(model, vp, s.reach)) return; GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glDepthMask(false)
        use(bubProg, model, view, vp, gc); GLES20.glUniform4f(u(bubProg, "c"), c[0], c[1], c[2], a)
        GLES20.glEnable(GLES20.GL_CULL_FACE); GLES20.glCullFace(GLES20.GL_BACK); feed(bubProg, s.buf, 24, 0, s.count); GLES20.glDisable(GLES20.GL_CULL_FACE); GLES20.glDepthMask(true); end()
    }
}

/** One stretch of road (a floor's or a spiral's): solid, with a thick side, an ink line, striped kerbs and bold lane marks. */
class Road {
    private val side = Strip(); private val inkS = Strip(); private val top = Strip(); private val kerbA = Strip(); private val kerbB = Strip(); private val mark = Strip(); private val glow = Strip()
    private var m = arrayOfNulls<Mesh>(7)
    /** pts: x, y, z, heading along the road. */
    fun add(pts: List<FloatArray>, halfW: Float, laneW: Float) {
        if (pts.size < 2) return
        val sd = pts.map { floatArrayOf(-sin(it[3]), 0f, cos(it[3])) }
        fun off(o: Float, dy: Float = 0f) = pts.indices.map { i -> floatArrayOf(pts[i][0] + sd[i][0] * o, pts[i][1] + dy, pts[i][2] + sd[i][2] * o) }
        val up = pts.map { floatArrayOf(0f, 1f, 0f) }; val e = halfW + KERB
        top.ribbon(off(0f), sd, halfW * 2)
        for (g in floatArrayOf(-1f, 1f)) {
            side.ribbon(off(e * g, -THICK / 2), up, THICK); inkS.ribbon(off(e * g), sd, 0.0045f); inkS.ribbon(off(e * g, -THICK), up, 0.0025f); glow.ribbon(off(e * g), sd, 0.045f)
            val k = off((halfW + KERB / 2) * g); val n = 3; var i = 0; var even = true
            while (i < pts.size - 1) { val j = minOf(i + n, pts.size - 1); (if (even) kerbA else kerbB).ribbon(k.subList(i, j + 1), sd.subList(i, j + 1), KERB); even = !even; i = j }
            inkS.ribbon(off(halfW * g), sd, 0.0022f)
            for (h in if (g > 0) floatArrayOf(0f, 1f) else floatArrayOf(1f)) { val d = off(laneW * h * g); i = 0
                while (i + 4 < pts.size) { mark.ribbon(d.subList(i, i + 5), sd.subList(i, i + 5), 0.0036f); i += 10 } }
        }
    }
    fun done() { m = arrayOf(glow.mesh(), side.mesh(), top.mesh(), kerbA.mesh(), kerbB.mesh(), inkS.mesh(), mark.mesh()) }
    /** Only the shape of the road (wall, top, kerbs), for the picture's depth: a hill hides what lies behind it. */
    fun solidShape(line: (Mesh?) -> Unit) { for (i in 1..4) line(m[i]) }
    /** full 1 = your floor (solid), 0 = the others (see-through). fade = how far the board has risen. */
    fun draw(line: (Mesh?, FloatArray, Float, Float, Boolean) -> Unit, c: FloatArray, full: Float, fade: Float, eclipse: Float) {
        val dk = 1f - 0.75f * eclipse; fun mix(a: Float, b: Float) = (a + (b - a) * full) * fade
        // deep blue to indigo under every floor; the kerbs carry the floor's own colour
        val w = c[0] - c[2]; val road = if (w > 0.3f) floatArrayOf(0.17f * dk, 0.17f * dk, 0.40f * dk) else if (c[0] > 0.4f) floatArrayOf(0.24f * dk, 0.14f * dk, 0.48f * dk) else floatArrayOf(0.07f * dk, 0.24f * dk, 0.48f * dk)
        line(m[0], c, mix(0.10f, 0.30f + 0.4f * eclipse), 2.2f, true)
        line(m[1], floatArrayOf(road[0] * 0.55f, road[1] * 0.55f, road[2] * 0.6f), mix(0.10f, 1f), FLAT, false)
        line(m[2], road, mix(0.16f, 0.94f), FLAT, false)
        line(m[3], floatArrayOf(c[0] * dk, c[1] * dk, c[2] * dk), mix(0.38f, 1f), FLAT, false)
        line(m[4], floatArrayOf(0.97f * dk, 0.97f * dk, dk), mix(0.26f, 1f), FLAT, false)
        line(m[5], floatArrayOf(0.035f, 0.03f, 0.085f), mix(0.12f, 0.95f), FLAT, false)
        line(m[6], floatArrayOf(0.90f * dk, 0.92f * dk, dk), mix(0.14f, 0.85f), FLAT, false)
    }
    companion object { const val KERB = 0.006f; const val THICK = 0.012f; private const val FLAT = 0.02f }
}

object Nozzles {
    /** Where the flames come out of the new bodies (x, y, z, nozzle radius), read off the drawings' rear views. */
    val AT = mapOf(
        "ship" to arrayOf(floatArrayOf(-0.0371f, 0.0021f, 0.0080f, 0.0029f), floatArrayOf(-0.0371f, 0.0021f, -0.0080f, 0.0029f)),
        "rival0" to arrayOf(floatArrayOf(-0.0371f, 0.0044f, 0f, 0.0040f)),
        "rival1" to arrayOf(floatArrayOf(-0.0369f, 0.0027f, 0.0104f, 0.0046f), floatArrayOf(-0.0369f, 0.0027f, -0.0104f, 0.0046f)),
        "rival2" to arrayOf(floatArrayOf(-0.0373f, -0.0001f, 0.0037f, 0.0022f), floatArrayOf(-0.0373f, -0.0001f, -0.0037f, 0.0022f)),
        "rival3" to arrayOf(floatArrayOf(-0.0371f, -0.0016f, 0.0225f, 0.0026f), floatArrayOf(-0.0371f, -0.0016f, -0.0225f, 0.0026f)),
        "rival4" to arrayOf(floatArrayOf(-0.0325f, 0.0019f, 0f, 0.0016f), floatArrayOf(-0.0325f, 0.0019f, 0.0186f, 0.0016f), floatArrayOf(-0.0325f, 0.0019f, -0.0186f, 0.0016f)))
}
