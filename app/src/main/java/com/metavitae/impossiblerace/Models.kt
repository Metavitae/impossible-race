package com.metavitae.impossiblerace

import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Solid 3D objects, every one an original shape built here in code (no downloaded models, nothing to license).
 * Units are board units (the board's side = 1). Each model is low-poly so both phones keep their frame rate.
 */
class Solid(data: FloatArray) {
    val count = data.size / 6          // x, y, z, nx, ny, nz
    val buf: FloatBuffer = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(data); position(0) }
    val triangles get() = count / 3
    val mode = GLES20.GL_TRIANGLES
}

class Builder {
    private val d = ArrayList<Float>()

    fun tri(a: FloatArray, b: FloatArray, c: FloatArray) {
        val ux = b[0] - a[0]; val uy = b[1] - a[1]; val uz = b[2] - a[2]
        val vx = c[0] - a[0]; val vy = c[1] - a[1]; val vz = c[2] - a[2]
        var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx
        val l = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-9f); nx /= l; ny /= l; nz /= l
        for (p in arrayOf(a, b, c)) { d.add(p[0]); d.add(p[1]); d.add(p[2]); d.add(nx); d.add(ny); d.add(nz) }
    }
    fun quad(a: FloatArray, b: FloatArray, c: FloatArray, e: FloatArray) { tri(a, b, c); tri(a, c, e) }
    fun build() = Solid(d.toFloatArray())

    /** Mirror helper for the ship: z -> -z. */
    private fun m(p: FloatArray) = floatArrayOf(p[0], p[1], -p[2])
    fun sym(a: FloatArray, b: FloatArray, c: FloatArray) { tri(a, b, c); tri(m(a), m(c), m(b)) }

    fun box(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float) {
        val x0 = cx - sx / 2; val x1 = cx + sx / 2; val y0 = cy - sy / 2; val y1 = cy + sy / 2; val z0 = cz - sz / 2; val z1 = cz + sz / 2
        fun p(x: Float, y: Float, z: Float) = floatArrayOf(x, y, z)
        quad(p(x0, y1, z0), p(x0, y1, z1), p(x1, y1, z1), p(x1, y1, z0))
        quad(p(x0, y0, z0), p(x1, y0, z0), p(x1, y0, z1), p(x0, y0, z1))
        quad(p(x0, y0, z1), p(x1, y0, z1), p(x1, y1, z1), p(x0, y1, z1))
        quad(p(x0, y0, z0), p(x0, y1, z0), p(x1, y1, z0), p(x1, y0, z0))
        quad(p(x1, y0, z0), p(x1, y1, z0), p(x1, y1, z1), p(x1, y0, z1))
        quad(p(x0, y0, z0), p(x0, y0, z1), p(x0, y1, z1), p(x0, y1, z0))
    }

    /** A cone or cylinder along y: radius r0 at y0, r1 at y1. */
    fun tube(r0: Float, r1: Float, y0: Float, y1: Float, n: Int, caps: Boolean = true) {
        for (i in 0 until n) {
            val a = 2 * PI.toFloat() * i / n; val b = 2 * PI.toFloat() * (i + 1) / n
            val p0 = floatArrayOf(r0 * cos(a), y0, r0 * sin(a)); val p1 = floatArrayOf(r0 * cos(b), y0, r0 * sin(b))
            val q0 = floatArrayOf(r1 * cos(a), y1, r1 * sin(a)); val q1 = floatArrayOf(r1 * cos(b), y1, r1 * sin(b))
            tri(p0, q0, q1); if (r0 > 0) tri(p0, q1, p1)
            if (caps) { if (r1 > 0) tri(floatArrayOf(0f, y1, 0f), q1, q0); if (r0 > 0) tri(floatArrayOf(0f, y0, 0f), p0, p1) }
        }
    }

    fun octa(r: Float, hy: Float, y: Float = 0f) {
        val top = floatArrayOf(0f, y + hy, 0f); val bot = floatArrayOf(0f, y - hy, 0f)
        val ring = (0 until 4).map { i -> val a = PI.toFloat() / 2 * i; floatArrayOf(r * cos(a), y, r * sin(a)) }
        for (i in 0 until 4) { val a = ring[i]; val b = ring[(i + 1) % 4]; tri(top, b, a); tri(bot, a, b) }
    }

    /** A low-poly ball (80 triangles); flatten < 1 squashes it, dome = only the top half. */
    fun ball(r: Float, flatten: Float = 1f, dome: Boolean = false, cy: Float = 0f) {
        val t = (1f + sqrt(5f)) / 2f
        val v = arrayListOf(
            floatArrayOf(-1f, t, 0f), floatArrayOf(1f, t, 0f), floatArrayOf(-1f, -t, 0f), floatArrayOf(1f, -t, 0f),
            floatArrayOf(0f, -1f, t), floatArrayOf(0f, 1f, t), floatArrayOf(0f, -1f, -t), floatArrayOf(0f, 1f, -t),
            floatArrayOf(t, 0f, -1f), floatArrayOf(t, 0f, 1f), floatArrayOf(-t, 0f, -1f), floatArrayOf(-t, 0f, 1f))
        val f = intArrayOf(0, 11, 5, 0, 5, 1, 0, 1, 7, 0, 7, 10, 0, 10, 11, 1, 5, 9, 5, 11, 4, 11, 10, 2, 10, 7, 6, 7, 1, 8,
            3, 9, 4, 3, 4, 2, 3, 2, 6, 3, 6, 8, 3, 8, 9, 4, 9, 5, 2, 4, 11, 6, 2, 10, 8, 6, 7, 9, 8, 1)
        fun n(p: FloatArray): FloatArray { val l = sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2]); return floatArrayOf(p[0] / l, p[1] / l, p[2] / l) }
        fun mid(a: FloatArray, b: FloatArray) = n(floatArrayOf((a[0] + b[0]) / 2, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2))
        fun out(p: FloatArray): FloatArray { val y = if (dome) maxOf(p[1], 0f) else p[1]; return floatArrayOf(p[0] * r, cy + y * r * flatten, p[2] * r) }
        var i = 0
        while (i < f.size) {
            val a = n(v[f[i]]); val b = n(v[f[i + 1]]); val c = n(v[f[i + 2]])
            val ab = mid(a, b); val bc = mid(b, c); val ca = mid(c, a)
            for (t3 in arrayOf(arrayOf(a, ab, ca), arrayOf(b, bc, ab), arrayOf(c, ca, bc), arrayOf(ab, bc, ca))) tri(out(t3[0]), out(t3[1]), out(t3[2]))
            i += 3
        }
    }

    /** A ring around the y axis. */
    fun torus(big: Float, small: Float, n: Int, m: Int) {
        fun p(i: Int, j: Int): FloatArray {
            val a = 2 * PI.toFloat() * i / n; val b = 2 * PI.toFloat() * j / m
            val rr = big + small * cos(b)
            return floatArrayOf(rr * cos(a), small * sin(b), rr * sin(a))
        }
        for (i in 0 until n) for (j in 0 until m) quad(p(i, j), p(i, j + 1), p(i + 1, j + 1), p(i + 1, j))
    }
}

object Models {
    fun ship(): Solid = Builder().apply {
        // an original delta-wing runner: pointed hull, raised canopy, swept wings, tail fin, two engine pods
        val nose = floatArrayOf(0.034f, 0.004f, 0f)
        val canopy = floatArrayOf(0.004f, 0.013f, 0f)
        val tailTop = floatArrayOf(-0.020f, 0.008f, 0f)
        val side = floatArrayOf(0.002f, 0.004f, 0.008f)
        val tailSide = floatArrayOf(-0.022f, 0.003f, 0.009f)
        val belly = floatArrayOf(0.002f, -0.002f, 0f)
        val tailBelly = floatArrayOf(-0.022f, -0.001f, 0f)
        sym(nose, canopy, side); sym(canopy, tailTop, tailSide); sym(canopy, tailSide, side)
        sym(nose, side, belly); sym(side, tailSide, tailBelly); sym(side, tailBelly, belly)
        sym(tailTop, tailBelly, tailSide)
        // wings (with a little thickness)
        val wf = floatArrayOf(0.006f, 0.003f, 0.008f); val wt = floatArrayOf(-0.016f, 0.0005f, 0.028f); val wb = floatArrayOf(-0.019f, 0.003f, 0.009f)
        val wfl = floatArrayOf(0.006f, 0.001f, 0.008f); val wbl = floatArrayOf(-0.019f, 0.001f, 0.009f)
        sym(wf, wt, wb); sym(wfl, wbl, wt); sym(wf, wfl, wt); sym(wb, wt, wbl)
        // tail fin
        val f0 = floatArrayOf(-0.012f, 0.008f, 0f); val f1 = floatArrayOf(-0.027f, 0.018f, 0f); val f2 = floatArrayOf(-0.024f, 0.007f, 0f)
        tri(floatArrayOf(f0[0], f0[1], 0.0012f), floatArrayOf(f1[0], f1[1], 0.0012f), floatArrayOf(f2[0], f2[1], 0.0012f))
        tri(floatArrayOf(f0[0], f0[1], -0.0012f), floatArrayOf(f2[0], f2[1], -0.0012f), floatArrayOf(f1[0], f1[1], -0.0012f))
        // engine pods
        box(-0.019f, 0.003f, 0.012f, 0.012f, 0.005f, 0.005f); box(-0.019f, 0.003f, -0.012f, 0.012f, 0.005f, 0.005f)
    }.build()

    /** Engine flame: a cone pointing backwards (-x), length 1. */
    fun flame(): Solid = Builder().apply { tube(0.005f, 0f, 0f, 1f, 8) }.build()

    fun crystal(): Solid = Builder().apply { octa(0.009f, 0.017f) }.build()
    fun ball(): Solid = Builder().apply { ball(0.011f) }.build()
    fun ring(): Solid = Builder().apply { torus(0.010f, 0.0035f, 14, 6) }.build()
    fun hourglass(): Solid = Builder().apply { tube(0.010f, 0f, 0.012f, 0f, 10); tube(0f, 0.010f, 0f, -0.012f, 10) }.build()
    fun cube(): Solid = Builder().apply { box(0f, 0f, 0f, 0.015f, 0.015f, 0.015f) }.build()

    fun rocket(): Solid = Builder().apply {
        // along +x: body, nose cone, three fins
        val b = Builder(); b.tube(0.003f, 0.003f, -0.010f, 0.006f, 8); b.tube(0.003f, 0f, 0.006f, 0.012f, 8)
        val src = b.build(); val fb = FloatArray(src.count * 6); src.buf.position(0); src.buf.get(fb); src.buf.position(0)
        // turn y-axis tube to point along x: (x, y, z) -> (y, -x, z)
        var i = 0
        while (i < fb.size) { val p = floatArrayOf(fb[i + 1], -fb[i], fb[i + 2]); val q = floatArrayOf(fb[i + 7], -fb[i + 6], fb[i + 8]); val r = floatArrayOf(fb[i + 13], -fb[i + 12], fb[i + 14]); tri(p, q, r); i += 18 }
        for (k in 0 until 3) {
            val a = 2 * PI.toFloat() * k / 3
            val o = floatArrayOf(-0.010f, 0.003f * cos(a), 0.003f * sin(a)); val t = floatArrayOf(-0.012f, 0.008f * cos(a), 0.008f * sin(a)); val f = floatArrayOf(-0.003f, 0.003f * cos(a), 0.003f * sin(a))
            tri(o, t, f); tri(o, f, t)
        }
    }.build()

    // hazards lying on the lanes
    fun puddle(): Solid = Builder().apply { tube(0.020f, 0.017f, 0f, 0.0025f, 14) }.build()
    fun iceSpikes(): Solid = Builder().apply {
        for ((x, z, h) in listOf(Triple(0f, 0f, 0.020f), Triple(0.008f, 0.005f, 0.013f), Triple(-0.006f, 0.007f, 0.011f), Triple(0.002f, -0.008f, 0.012f))) {
            val b = Builder(); b.tube(0.005f, 0f, 0f, h, 4, false); val s = b.build(); val fb = FloatArray(s.count * 6); s.buf.get(fb)
            var i = 0
            while (i < fb.size) { tri(floatArrayOf(fb[i] + x, fb[i + 1], fb[i + 2] + z), floatArrayOf(fb[i + 6] + x, fb[i + 7], fb[i + 8] + z), floatArrayOf(fb[i + 12] + x, fb[i + 13], fb[i + 14] + z)); i += 18 }
        }
    }.build()
    fun glueDome(): Solid = Builder().apply { ball(0.014f, 0.6f, true) }.build()
    fun vortex(): Solid = Builder().apply { tube(0.003f, 0.013f, 0f, 0.022f, 10, false); torus(0.012f, 0.002f, 12, 4) }.build()

    /** A jump-pad wedge, built straight at its place on the track (board units). */
    fun wedge(p: FloatArray, len: Float, halfW: Float, h: Float): Solid = Builder().apply {
        val th = p[3]; val fx = cos(th); val fz = sin(th); val nx = -sin(th); val nz = cos(th)
        fun at(f: Float, s: Float, y: Float) = floatArrayOf(p[0] + fx * f + nx * s, p[1] + y, p[2] + fz * f + nz * s)
        val a = at(-len, -halfW, 0f); val b = at(-len, halfW, 0f); val c = at(0f, halfW, h); val d = at(0f, -halfW, h)
        val e = at(0f, halfW, 0f); val g = at(0f, -halfW, 0f)
        quad(a, b, c, d); quad(g, e, c, d); tri(a, d, g); tri(b, e, c); quad(a, g, e, b)
    }.build()

    /** A portal ring standing across the track at pose p. */
    fun portal(p: FloatArray, r: Float): Solid = Builder().apply {
        val b = Builder(); b.torus(r, 0.005f, 28, 6); val s = b.build(); val fb = FloatArray(s.count * 6); s.buf.get(fb)
        val th = p[3]; val nx = -sin(th); val nz = cos(th)
        // ring in the plane of (side, up): local (x, z) of the torus -> (side, up)
        fun tf(x: Float, y: Float, z: Float) = floatArrayOf(p[0] + nx * x + cos(th) * y, p[1] + r * 0.95f + z, p[2] + nz * x + sin(th) * y)
        var i = 0
        while (i < fb.size) { tri(tf(fb[i], fb[i + 1], fb[i + 2]), tf(fb[i + 6], fb[i + 7], fb[i + 8]), tf(fb[i + 12], fb[i + 13], fb[i + 14])); i += 18 }
    }.build()
}
