package com.metavitae.impossiblerace

import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Solid 3D objects, every one an original shape built here in code (no downloaded models, nothing to license).
 * Units are board units (the board's side = 1). Each model is low-poly so both phones keep their frame rate.
 */
class Solid(data: FloatArray) {
    val count = data.size / 6          // x, y, z, nx, ny, nz
    val reach = reach(data, 6)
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

    /** Triangles (9 numbers each) that share light at their corners: every corner takes the average direction of the
     *  faces around it, so the surface looks round instead of cut (as Camufauna's animals; founder, Dec 21). */
    private fun smooth(t: FloatArray) {
        fun key(i: Int) = Triple((t[i] * 1e5f).roundToInt(), (t[i + 1] * 1e5f).roundToInt(), (t[i + 2] * 1e5f).roundToInt())
        var big = 0f; for (x in t) big = maxOf(big, kotlin.math.abs(x))
        val k = if (big > 0f) 1f / big else 1f; for (i in t.indices) t[i] *= k   // keys at one scale, whatever the size
        val sum = HashMap<Triple<Int, Int, Int>, FloatArray>()
        for (i in t.indices step 9) {
            val ux = t[i + 3] - t[i]; val uy = t[i + 4] - t[i + 1]; val uz = t[i + 5] - t[i + 2]
            val vx = t[i + 6] - t[i]; val vy = t[i + 7] - t[i + 1]; val vz = t[i + 8] - t[i + 2]
            val nx = uy * vz - uz * vy; val ny = uz * vx - ux * vz; val nz = ux * vy - uy * vx
            for (j in 0 until 3) { val s = sum.getOrPut(key(i + j * 3)) { FloatArray(3) }; s[0] += nx; s[1] += ny; s[2] += nz }
        }
        for (i in t.indices step 3) {
            val s = sum[key(i)]!!; val l = sqrt(s[0] * s[0] + s[1] * s[1] + s[2] * s[2]).coerceAtLeast(1e-9f)
            d.add(t[i] / k); d.add(t[i + 1] / k); d.add(t[i + 2] / k); d.add(s[0] / l); d.add(s[1] / l); d.add(s[2] / l)
        }
    }
    /** The low-poly ball's 80 triangles, each split in 4 `level` times, all on the round surface (radius 1). */
    private fun finePoints(level: Int): FloatArray {
        val b = Builder(); b.ball(1f); val s = b.build(); val fb = FloatArray(s.count * 6); s.buf.get(fb)
        var t = FloatArray(s.count * 3) { fb[it / 3 * 6 + it % 3] }
        repeat(level) {
            val o = FloatArray(t.size * 4); var w = 0
            fun put(p: FloatArray) { o[w++] = p[0]; o[w++] = p[1]; o[w++] = p[2] }
            fun mid(a: FloatArray, c: FloatArray): FloatArray { val x = a[0] + c[0]; val y = a[1] + c[1]; val z = a[2] + c[2]; val l = sqrt(x * x + y * y + z * z); return floatArrayOf(x / l, y / l, z / l) }
            for (i in t.indices step 9) {
                val a = t.copyOfRange(i, i + 3); val c = t.copyOfRange(i + 3, i + 6); val e = t.copyOfRange(i + 6, i + 9)
                val ac = mid(a, c); val ce = mid(c, e); val ea = mid(e, a)
                for (p in arrayOf(a, ac, ea, c, ce, ac, e, ea, ce, ac, ce, ea)) put(p)
            }
            t = o
        }
        return t
    }
    /** A truly round ball: 80 x 4^level triangles with blended light (level 1 = 320, 2 = 1,280, 3 = 5,120). */
    fun roundBall(r: Float, level: Int) { val t = finePoints(level); for (i in t.indices) t[i] *= r; smooth(t) }

    /** A ring around the y axis. */
    fun torus(big: Float, small: Float, n: Int, m: Int) {
        fun p(i: Int, j: Int): FloatArray {
            val a = 2 * PI.toFloat() * i / n; val b = 2 * PI.toFloat() * j / m
            val rr = big + small * cos(b)
            return floatArrayOf(rr * cos(a), small * sin(b), rr * sin(a))
        }
        for (i in 0 until n) for (j in 0 until m) quad(p(i, j), p(i, j + 1), p(i + 1, j + 1), p(i + 1, j))
    }

    /** A flat slab with an outline given as a polar radius function (irregular puddles, sheets). */
    fun slab(n: Int, h: Float, y0: Float = 0f, r: (Float) -> Float) {
        val top = floatArrayOf(0f, y0 + h, 0f); val bot = floatArrayOf(0f, y0, 0f)
        for (i in 0 until n) {
            val a = 2 * PI.toFloat() * i / n; val b = 2 * PI.toFloat() * (i + 1) / n
            val ra = r(a); val rb = r(b)
            val pa = floatArrayOf(ra * cos(a), y0 + h, ra * sin(a)); val pb = floatArrayOf(rb * cos(b), y0 + h, rb * sin(b))
            val qa = floatArrayOf(ra * cos(a), y0, ra * sin(a)); val qb = floatArrayOf(rb * cos(b), y0, rb * sin(b))
            tri(top, pb, pa); tri(bot, qa, qb); quad(qa, pa, pb, qb)
        }
    }

    /** A lumpy rock: a ball whose radius changes with direction (same seed = same rock). */
    fun rock(r: Float, seed: Float, lumpy: Float = 0.28f, cx: Float = 0f, cy: Float = 0f, cz: Float = 0f, level: Int = 1) {
        val t = finePoints(level)
        fun f(x: Float, y: Float, z: Float): Float {
            val l = sqrt(x * x + y * y + z * z)
            val nx = x / l; val ny = y / l; val nz = z / l
            val k = 1f + lumpy * (0.5f * sin(3.1f * nx + seed) * cos(2.7f * ny - seed) + 0.35f * sin(5.3f * nz + 1.7f * seed) + 0.25f * cos(4.1f * (nx + ny) + seed * 0.5f))
            return r * k
        }
        for (i in t.indices step 3) { val x = t[i]; val y = t[i + 1]; val z = t[i + 2]; val k = f(x, y, z); t[i] = cx + x * k; t[i + 1] = cy + y * k; t[i + 2] = cz + z * k }
        smooth(t)
    }

    /** A thin bar from a to b (for frames and strands). */
    fun bar(a: FloatArray, b: FloatArray, t: Float) {
        val dx = b[0] - a[0]; val dy = b[1] - a[1]; val dz = b[2] - a[2]
        // two crossed flat strips are enough at this size
        val l = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-6f)
        val ux: Float; val uy: Float; val uz: Float
        if (kotlin.math.abs(dy / l) < 0.9f) { ux = 0f; uy = t; uz = 0f } else { ux = t; uy = 0f; uz = 0f }
        val vx = (dy * uz - dz * uy) / l; val vy = (dz * ux - dx * uz) / l; val vz = (dx * uy - dy * ux) / l
        quad(floatArrayOf(a[0] - ux, a[1] - uy, a[2] - uz), floatArrayOf(b[0] - ux, b[1] - uy, b[2] - uz), floatArrayOf(b[0] + ux, b[1] + uy, b[2] + uz), floatArrayOf(a[0] + ux, a[1] + uy, a[2] + uz))
        quad(floatArrayOf(a[0] - vx, a[1] - vy, a[2] - vz), floatArrayOf(b[0] - vx, b[1] - vy, b[2] - vz), floatArrayOf(b[0] + vx, b[1] + vy, b[2] + vz), floatArrayOf(a[0] + vx, a[1] + vy, a[2] + vz))
    }

    /** Copy another model in, moved and turned (around y, degrees). */
    fun add(src: Solid, dx: Float = 0f, dy: Float = 0f, dz: Float = 0f, yawDeg: Float = 0f, scale: Float = 1f) {
        val fb = FloatArray(src.count * 6); src.buf.position(0); src.buf.get(fb); src.buf.position(0)
        val c = cos(Math.toRadians(yawDeg.toDouble())).toFloat(); val sn = sin(Math.toRadians(yawDeg.toDouble())).toFloat()
        fun tf(i: Int) = floatArrayOf(dx + (fb[i] * c + fb[i + 2] * sn) * scale, dy + fb[i + 1] * scale, dz + (-fb[i] * sn + fb[i + 2] * c) * scale)
        var i = 0
        while (i < fb.size) { tri(tf(i), tf(i + 6), tf(i + 12)); i += 18 }
    }
    // ---------- ship pieces (convex parts; every face turned away from the part's middle, so the light falls right) ----------
    /** A triangle whose face points away from `ref`. */
    fun triAway(a: FloatArray, b: FloatArray, c: FloatArray, ref: FloatArray) {
        val ux = b[0] - a[0]; val uy = b[1] - a[1]; val uz = b[2] - a[2]; val vx = c[0] - a[0]; val vy = c[1] - a[1]; val vz = c[2] - a[2]
        val nx = uy * vz - uz * vy; val ny = uz * vx - ux * vz; val nz = ux * vy - uy * vx
        val mx = (a[0] + b[0] + c[0]) / 3 - ref[0]; val my = (a[1] + b[1] + c[1]) / 3 - ref[1]; val mz = (a[2] + b[2] + c[2]) / 3 - ref[2]
        if (nx * mx + ny * my + nz * mz >= 0) tri(a, b, c) else tri(a, c, b)
    }
    /**
     * A smooth body along x: sections (x, centre y, half height, half width), each an oval of n points, ends closed.
     * z0 moves it sideways; mirror = a second copy at -z0.
     */
    fun loft(sec: Array<FloatArray>, n: Int = 10, z0: Float = 0f, mirror: Boolean = false) {
        for (zz in if (mirror) floatArrayOf(z0, -z0) else floatArrayOf(z0)) {
            fun p(q: FloatArray, i: Int): FloatArray { val a = 2 * PI.toFloat() * i / n; return floatArrayOf(q[0], q[1] + q[2] * sin(a), zz + q[3] * cos(a)) }
            for (k in 0 until sec.size - 1) {
                val A = sec[k]; val B = sec[k + 1]; val ref = floatArrayOf((A[0] + B[0]) / 2, (A[1] + B[1]) / 2, zz)
                for (i in 0 until n) { val a0 = p(A, i); val a1 = p(A, i + 1); val b0 = p(B, i); val b1 = p(B, i + 1)
                    if (A[2] > 0 || A[3] > 0) triAway(a0, b0, a1, ref); if (B[2] > 0 || B[3] > 0) triAway(a1, b0, b1, ref) }
            }
            for (e in listOf(sec.first() to sec[1], sec.last() to sec[sec.size - 2])) {
                val q = e.first; if (q[2] <= 0 && q[3] <= 0) continue
                val c = floatArrayOf(q[0], q[1], zz); val ref = floatArrayOf(e.second[0], e.second[1], zz)
                for (i in 0 until n) triAway(c, p(q, i), p(q, i + 1), ref)
            }
        }
    }
    /** A glowing disc facing backwards (-x): an engine nozzle. */
    fun nozzle(x: Float, y: Float, z: Float, r: Float, n: Int = 12, mirror: Boolean = false) {
        for (zz in if (mirror) floatArrayOf(z, -z) else floatArrayOf(z)) {
            val c = floatArrayOf(x, y, zz); val ref = floatArrayOf(x + 1f, y, zz)
            for (i in 0 until n) { val a = 2 * PI.toFloat() * i / n; val b = 2 * PI.toFloat() * (i + 1) / n
                triAway(c, floatArrayOf(x, y + r * sin(a), zz + r * cos(a)), floatArrayOf(x, y + r * sin(b), zz + r * cos(b)), ref) }
        }
    }
    /**
     * A flat plate with a little thickness: a convex outline in 2D, turned into 3D by `at(u, v, w)` (w = across the plate).
     * mirror = a second copy with z turned over.
     */
    fun plate(pts: Array<FloatArray>, h: Float, mirror: Boolean = false, at: (Float, Float, Float) -> FloatArray) {
        for (sg in if (mirror) floatArrayOf(1f, -1f) else floatArrayOf(1f)) {
            fun q(u: Float, v: Float, w: Float) = at(u, v, w).also { it[2] *= sg }
            val cu = pts.map { it[0] }.average().toFloat(); val cv = pts.map { it[1] }.average().toFloat(); val mid = q(cu, cv, 0f)
            for (i in 1 until pts.size - 1) for (w in floatArrayOf(h / 2, -h / 2))
                triAway(q(pts[0][0], pts[0][1], w), q(pts[i][0], pts[i][1], w), q(pts[i + 1][0], pts[i + 1][1], w), mid)
            for (i in pts.indices) { val a = pts[i]; val b = pts[(i + 1) % pts.size]
                triAway(q(a[0], a[1], h / 2), q(b[0], b[1], h / 2), q(b[0], b[1], -h / 2), mid); triAway(q(a[0], a[1], h / 2), q(b[0], b[1], -h / 2), q(a[0], a[1], -h / 2), mid) }
        }
    }
    /** A wing lying flat at height y: outline in (x, z). */
    fun wing(pts: Array<FloatArray>, y: Float, h: Float, mirror: Boolean = true) = plate(pts, h, mirror) { u, v, w -> floatArrayOf(u, y + w, v) }
    /** A fin standing up at side z: outline in (x, y). */
    fun fin(pts: Array<FloatArray>, z: Float, h: Float, mirror: Boolean = false) = plate(pts, h, mirror) { u, v, w -> floatArrayOf(u, v, z + w) }
}


object Models {
    /**
     * The six ships, each built from the founder's concept sheet (Art/Source/Ship sketches 2026-11-11), nose along +x.
     * Two parts each: the hull (drawn silver, a touch of the team colour) and the glow (nozzles and stripes in the team colour).
     * engines = where the flames come out: x, y, z, nozzle radius.
     */
    class ShipModel(val hull: Solid, val glow: Solid, val engines: Array<FloatArray>)
    private fun f(vararg v: Float) = v
    /** k = -1: Comet (the player); 0 Needle (Kessa), 1 Brick (Bram), 2 Arrow (Ilse), 3 Fork (Tavo), 4 Manta (Mira). */
    fun shipModel(k: Int): ShipModel {
        val h = Builder(); val g = Builder()
        val eng: Array<FloatArray>
        when (k) {
            0 -> { // NEEDLE: a very long slim needle, one big round engine, small swept wings at the back
                h.loft(arrayOf(f(-0.016f, 0.005f, 0.005f, 0.005f), f(-0.006f, 0.005f, 0.004f, 0.004f), f(0.010f, 0.005f, 0.0028f, 0.0028f), f(0.030f, 0.005f, 0.0012f, 0.0012f), f(0.046f, 0.005f, 0f, 0f)))
                h.loft(arrayOf(f(-0.030f, 0.005f, 0.0066f, 0.0066f), f(-0.016f, 0.005f, 0.0066f, 0.0066f), f(-0.010f, 0.005f, 0.0045f, 0.0045f)), 14)
                h.loft(arrayOf(f(0.000f, 0.0072f, 0f, 0f), f(0.006f, 0.0072f, 0.0018f, 0.0018f), f(0.016f, 0.0072f, 0f, 0f)), 8)
                h.wing(arrayOf(f(0.000f, 0.003f), f(-0.020f, 0.024f), f(-0.024f, 0.024f), f(-0.016f, 0.004f)), 0.004f, 0.0012f)
                g.wing(arrayOf(f(-0.0195f, 0.0235f), f(-0.0245f, 0.0245f), f(-0.0165f, 0.004f), f(-0.0150f, 0.004f)), 0.004f, 0.0016f)
                g.nozzle(-0.0302f, 0.005f, 0f, 0.0054f, 16)
                eng = arrayOf(f(-0.030f, 0.005f, 0f, 0.0054f))
            }
            1 -> { // BRICK: wide flat heavy hull, armoured nose, two huge engine pods, stubby wings
                h.loft(arrayOf(f(-0.020f, 0.005f, 0.005f, 0.011f), f(-0.004f, 0.005f, 0.0056f, 0.012f), f(0.016f, 0.005f, 0.005f, 0.010f), f(0.028f, 0.0045f, 0.003f, 0.006f), f(0.034f, 0.004f, 0.0012f, 0.0025f)), 8)
                h.loft(arrayOf(f(-0.030f, 0.005f, 0.0068f, 0.0068f), f(-0.010f, 0.005f, 0.0068f, 0.0068f), f(-0.004f, 0.005f, 0.0045f, 0.0045f)), 14, 0.014f, true)
                h.loft(arrayOf(f(0.006f, 0.0095f, 0f, 0f), f(0.012f, 0.0095f, 0.0022f, 0.004f), f(0.022f, 0.0095f, 0f, 0f)), 8)
                h.wing(arrayOf(f(0.004f, 0.010f), f(-0.010f, 0.024f), f(-0.016f, 0.024f), f(-0.014f, 0.010f)), 0.004f, 0.0025f)
                g.wing(arrayOf(f(0.024f, 0.0055f), f(0.024f, 0.0072f), f(-0.018f, 0.0072f), f(-0.018f, 0.0055f)), 0.0106f, 0.0006f)
                g.loft(arrayOf(f(-0.0125f, 0.005f, 0.0071f, 0.0071f), f(-0.0110f, 0.005f, 0.0071f, 0.0071f)), 14, 0.014f, true)
                g.nozzle(-0.0302f, 0.005f, 0.014f, 0.0058f, 16, true)
                eng = arrayOf(f(-0.030f, 0.005f, 0.014f, 0.0058f), f(-0.030f, 0.005f, -0.014f, 0.0058f))
            }
            2 -> { // ARROW: arrowhead hull, forward-swept wings with fins at the tips, twin engines close together
                h.loft(arrayOf(f(-0.022f, 0.004f, 0.0045f, 0.007f), f(-0.008f, 0.004f, 0.005f, 0.007f), f(0.010f, 0.004f, 0.004f, 0.0045f), f(0.026f, 0.004f, 0.002f, 0.002f), f(0.040f, 0.004f, 0f, 0f)))
                h.loft(arrayOf(f(-0.028f, 0.004f, 0.0035f, 0.0035f), f(-0.014f, 0.004f, 0.0035f, 0.0035f), f(-0.010f, 0.004f, 0.002f, 0.002f)), 12, 0.0045f, true)
                h.loft(arrayOf(f(0.000f, 0.0080f, 0f, 0f), f(0.006f, 0.0080f, 0.0022f, 0.0025f), f(0.018f, 0.0080f, 0f, 0f)), 8)
                h.wing(arrayOf(f(-0.006f, 0.006f), f(0.002f, 0.028f), f(-0.004f, 0.028f), f(-0.020f, 0.006f)), 0.004f, 0.0014f)
                h.fin(arrayOf(f(0.002f, 0.003f), f(-0.006f, 0.013f), f(-0.009f, 0.013f), f(-0.005f, 0.003f)), 0.028f, 0.0012f, true)
                g.wing(arrayOf(f(-0.0055f, 0.0065f), f(0.0025f, 0.0280f), f(0.0010f, 0.0280f), f(-0.0075f, 0.0065f)), 0.004f, 0.0018f)
                g.nozzle(-0.0282f, 0.004f, 0.0045f, 0.0030f, 12, true)
                eng = arrayOf(f(-0.028f, 0.004f, 0.0045f, 0.003f), f(-0.028f, 0.004f, -0.0045f, 0.003f))
            }
            4 -> { // MANTA: a wide flat delta like a manta ray, bubble cockpit, two small tail fins, glow along the trailing edge
                h.loft(arrayOf(f(-0.016f, 0.004f, 0.0025f, 0.006f), f(0.000f, 0.004f, 0.0032f, 0.007f), f(0.020f, 0.004f, 0.002f, 0.004f), f(0.034f, 0.004f, 0f, 0f)), 8)
                h.wing(arrayOf(f(0.032f, 0f), f(0.000f, 0.014f), f(-0.010f, 0.010f), f(-0.016f, 0f)), 0.003f, 0.0016f)
                h.wing(arrayOf(f(0.000f, 0.014f), f(-0.018f, 0.031f), f(-0.022f, 0.030f), f(-0.010f, 0.010f)), 0.003f, 0.0016f)
                h.loft(arrayOf(f(-0.004f, 0.0068f, 0f, 0f), f(0.004f, 0.0068f, 0.003f, 0.003f), f(0.014f, 0.0068f, 0f, 0f)), 10)
                h.fin(arrayOf(f(-0.006f, 0.005f), f(-0.016f, 0.013f), f(-0.018f, 0.013f), f(-0.014f, 0.005f)), 0.006f, 0.0010f, true)
                g.wing(arrayOf(f(-0.0222f, 0.0300f), f(-0.0100f, 0.0100f), f(-0.0090f, 0.0112f), f(-0.0205f, 0.0312f)), 0.003f, 0.0022f)
                g.wing(arrayOf(f(-0.0100f, 0.0100f), f(-0.0162f, 0.0002f), f(-0.0150f, 0.0002f), f(-0.0090f, 0.0110f)), 0.003f, 0.0022f)
                g.nozzle(-0.0162f, 0.004f, 0f, 0.0026f, 12)
                eng = arrayOf(f(-0.016f, 0.004f, 0f, 0.0026f))
            }
            3 -> { // FORK: twin hulls joined by a wing, cockpit pod in the middle, one tall fin, gun barrels, three engines
                h.loft(arrayOf(f(-0.028f, 0.005f, 0.0045f, 0.0045f), f(-0.010f, 0.005f, 0.005f, 0.005f), f(0.010f, 0.005f, 0.0045f, 0.0045f), f(0.022f, 0.005f, 0.0025f, 0.0025f), f(0.030f, 0.005f, 0f, 0f)), 10, 0.013f, true)
                h.loft(arrayOf(f(-0.020f, 0.006f, 0.0035f, 0.0035f), f(0.000f, 0.006f, 0.0045f, 0.0045f), f(0.014f, 0.006f, 0.003f, 0.003f), f(0.024f, 0.006f, 0f, 0f)))
                h.loft(arrayOf(f(-0.004f, 0.0095f, 0f, 0f), f(0.003f, 0.0095f, 0.002f, 0.0022f), f(0.012f, 0.0095f, 0f, 0f)), 8)
                h.loft(arrayOf(f(0.016f, 0.0015f, 0.0011f, 0.0011f), f(0.036f, 0.0015f, 0.0011f, 0.0011f)), 6, 0.013f, true)
                h.wing(arrayOf(f(0.004f, -0.013f), f(0.004f, 0.013f), f(-0.012f, 0.013f), f(-0.012f, -0.013f)), 0.005f, 0.0016f, false)
                h.wing(arrayOf(f(-0.004f, 0.016f), f(-0.016f, 0.026f), f(-0.020f, 0.026f), f(-0.014f, 0.016f)), 0.005f, 0.0014f)
                h.fin(arrayOf(f(-0.006f, 0.008f), f(-0.020f, 0.024f), f(-0.024f, 0.024f), f(-0.018f, 0.008f)), 0f, 0.0014f)
                g.fin(arrayOf(f(-0.0195f, 0.0225f), f(-0.0235f, 0.0225f), f(-0.0215f, 0.0130f), f(-0.0170f, 0.0130f)), 0f, 0.0018f)
                g.nozzle(-0.0282f, 0.005f, 0.013f, 0.0038f, 12, true)
                g.nozzle(-0.0202f, 0.006f, 0f, 0.0030f, 12)
                eng = arrayOf(f(-0.028f, 0.005f, 0.013f, 0.0038f), f(-0.028f, 0.005f, -0.013f, 0.0038f), f(-0.020f, 0.006f, 0f, 0.003f))
            }
            else -> { // COMET (the player): slim pointed hull, long canopy, two engine pods, swept wings, twin fins
                h.loft(arrayOf(f(-0.022f, 0.004f, 0.004f, 0.005f), f(-0.012f, 0.004f, 0.006f, 0.008f), f(0.004f, 0.004f, 0.006f, 0.007f), f(0.020f, 0.004f, 0.004f, 0.004f), f(0.037f, 0.004f, 0f, 0f)))
                h.loft(arrayOf(f(-0.008f, 0.0090f, 0f, 0f), f(0.002f, 0.0090f, 0.0030f, 0.0032f), f(0.020f, 0.0090f, 0f, 0f)), 10)
                h.loft(arrayOf(f(-0.026f, 0.004f, 0.0045f, 0.0045f), f(-0.008f, 0.004f, 0.0045f, 0.0045f), f(0.002f, 0.004f, 0.002f, 0.002f)), 12, 0.012f, true)
                h.wing(arrayOf(f(0.008f, 0.006f), f(-0.016f, 0.030f), f(-0.022f, 0.030f), f(-0.014f, 0.008f)), 0.003f, 0.0015f)
                h.fin(arrayOf(f(-0.012f, 0.007f), f(-0.026f, 0.016f), f(-0.026f, 0.007f)), 0.012f, 0.0012f, true)
                g.wing(arrayOf(f(0.0075f, 0.0068f), f(-0.0160f, 0.0292f), f(-0.0175f, 0.0292f), f(0.0055f, 0.0068f)), 0.0032f, 0.0019f)
                g.nozzle(-0.0262f, 0.004f, 0.012f, 0.0038f, 12, true)
                eng = arrayOf(f(-0.026f, 0.004f, 0.012f, 0.0038f), f(-0.026f, 0.004f, -0.012f, 0.0038f))
            }
        }
        return ShipModel(h.build(), g.build(), eng)
    }
    fun ship(): Solid = shipModel(-1).hull
    fun rivalShip(k: Int): Solid = shipModel(k).hull

    /** Engine flame: a cone pointing backwards (-x), length 1. */
    fun flame(): Solid = Builder().apply { tube(0.005f, 0f, 0f, 1f, 8) }.build()

    /** The ice crystal: cut like a gem (8 sides, a tilted crown, a girdle and a pavilion: 48 facets that flash as it turns; it was 8 flat sides). */
    fun crystal(): Solid = Builder().apply {
        val hy = 0.017f; val n = 8
        fun ring(r: Float, y: Float, half: Float) = Array(n) { i -> val a = 2 * PI.toFloat() * (i + half) / n; floatArrayOf(r * cos(a), y, r * sin(a)) }
        val top = floatArrayOf(0f, hy, 0f); val bot = floatArrayOf(0f, -hy, 0f)
        val crown = ring(0.0052f, 0.0105f, 0f); val girdle = ring(0.0092f, 0.0025f, 0.5f); val low = ring(0.0062f, -0.0070f, 0f)
        for (i in 0 until n) { val j = (i + 1) % n
            tri(top, crown[j], crown[i])
            tri(crown[i], crown[j], girdle[i]); tri(crown[j], girdle[j], girdle[i])
            tri(girdle[i], low[j], low[i]); tri(girdle[i], girdle[j], low[j])
            tri(bot, low[i], low[j]) }
    }.build()
    fun ball(): Solid = Builder().apply { roundBall(0.011f, 1) }.build()   // the bubbles: round, not cut
    fun ring(): Solid = Builder().apply { torus(0.010f, 0.0035f, 14, 6) }.build()
    fun cube(): Solid = Builder().apply { box(0f, 0f, 0f, 0.015f, 0.015f, 0.015f) }.build()

    // ---------- power-ups ----------
    /** Warp: two arrowheads one behind the other, pointing along +x. */
    fun warp(): Solid = Builder().apply {
        for (k in 0 until 2) {
            val x = k * 0.011f - 0.006f
            fun arm(z: Float) { val sgn = kotlin.math.sign(z)
                val p = arrayOf(floatArrayOf(x + 0.008f, 0f, 0f), floatArrayOf(x, 0f, 0.012f * sgn), floatArrayOf(x - 0.005f, 0f, 0.012f * sgn), floatArrayOf(x + 0.003f, 0f, 0f))
                for (q in p) q[1] = -0.003f
                val up = p.map { floatArrayOf(it[0], 0.003f, it[2]) }
                quad(up[0], up[1], up[2], up[3]); quad(p[0], p[3], p[2], p[1])
                for (i in 0 until 4) { val j = (i + 1) % 4; quad(p[i], p[j], up[j], up[i]) } }
            arm(1f); arm(-1f)
        }
    }.build()
    /** Shield: a round bubble around a small core. */
    fun shield(): Solid = Builder().apply { roundBall(0.012f, 1); octa(0.005f, 0.005f) }.build()
    /** Grip tires: a tyre with tread blocks around it (standing up, rolling along x). */
    fun tyre(): Solid = Builder().apply {
        torus(0.009f, 0.0045f, 16, 6)
        for (i in 0 until 12) { val a = 2 * PI.toFloat() * i / 12; box(0.0135f * cos(a), 0f, 0.0135f * sin(a), 0.003f, 0.007f, 0.003f) }
    }.build()
    /** Slow the ghost: an hourglass in a frame. */
    fun hourglass(): Solid = Builder().apply {
        tube(0.008f, 0.0012f, 0.011f, 0f, 10); tube(0.0012f, 0.008f, 0f, -0.011f, 10)
        tube(0.011f, 0.011f, 0.011f, 0.013f, 10); tube(0.011f, 0.011f, -0.013f, -0.011f, 10)
        for (i in 0 until 3) { val a = 2 * PI.toFloat() * i / 3; bar(floatArrayOf(0.010f * cos(a), -0.012f, 0.010f * sin(a)), floatArrayOf(0.010f * cos(a), 0.012f, 0.010f * sin(a)), 0.0008f) }
    }.build()
    /** The glowing crate frame an ammo pickup floats in. */
    fun crate(): Solid = Builder().apply {
        val h = 0.012f; val t = 0.0009f
        val c = listOf(-h, h)
        for (x in c) for (y in c) bar(floatArrayOf(x, y, -h), floatArrayOf(x, y, h), t)
        for (x in c) for (z in c) bar(floatArrayOf(x, -h, z), floatArrayOf(x, h, z), t)
        for (y in c) for (z in c) bar(floatArrayOf(-h, y, z), floatArrayOf(h, y, z), t)
    }.build()

    // ---------- shots in flight ----------
    /** An oil drop: a ball with a pointed tail (tail toward -x). */
    fun drop(): Solid = Builder().apply { ball(0.006f); val b = Builder(); b.tube(0.0055f, 0f, 0f, 0.012f, 8, false); add(b.build().let { rotZ(it) }) }.build()
    private fun rotZ(src: Solid): Solid = Builder().apply {
        // y axis -> -x axis
        val fb = FloatArray(src.count * 6); src.buf.get(fb)
        var i = 0
        while (i < fb.size) { tri(floatArrayOf(-fb[i + 1], fb[i], fb[i + 2]), floatArrayOf(-fb[i + 7], fb[i + 6], fb[i + 8]), floatArrayOf(-fb[i + 13], fb[i + 12], fb[i + 14])); i += 18 }
    }.build()
    fun goo(): Solid = Builder().apply { rock(0.008f, 2.1f, 0.35f) }.build()
    /** A Moon (radius 1): round, 5,120 triangles (it was 80 flat ones); its craters come from NASA's map, in Scene's light. */
    fun moon(): Solid = Builder().apply { rock(1f, 5.3f, 0.018f, level = 3) }.build()
    /** The Moon's halo of gravity: the pickups' bubble, rounder because it is seen big. */
    fun halo(): Solid = Builder().apply { roundBall(0.011f, 2) }.build()
    fun meteor(seed: Float = 1.3f, r: Float = 0.010f): Solid = Builder().apply { rock(r, seed, 0.32f) }.build()

    // ---------- perils floating in the lanes (space: no puddles, they hang in the way as blobs) ----------
    /** Oil: a dark, glossy, shapeless blob with a few droplets drifting off it. Centred on 0 (drawn floating). */
    fun slick(): Solid = Builder().apply {
        rock(0.012f, 1.9f, 0.48f)
        for ((x, y, z, r) in listOf(floatArrayOf(0.018f, 0.004f, 0.005f, 0.0035f), floatArrayOf(-0.014f, -0.006f, 0.013f, 0.003f), floatArrayOf(-0.006f, 0.010f, -0.016f, 0.0025f)))
            rock(r, x * 300f, 0.3f, x, y, z)
    }.build()
    /** Ice: a frozen lump with sharp shards sticking out in every direction. */
    fun icePatch(): Solid = Builder().apply {
        rock(0.010f, 5.3f, 0.25f)
        val dirs = listOf(floatArrayOf(1f, 0.3f, 0.2f), floatArrayOf(-0.6f, 0.8f, 0.3f), floatArrayOf(0.1f, -0.9f, 0.5f), floatArrayOf(-0.5f, -0.2f, -0.9f), floatArrayOf(0.4f, 0.6f, -0.8f), floatArrayOf(-0.9f, -0.4f, 0.4f))
        for ((i, d) in dirs.withIndex()) {
            val l = sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]); val len = 0.017f + 0.004f * (i % 3)
            bar(floatArrayOf(d[0] / l * 0.006f, d[1] / l * 0.006f, d[2] / l * 0.006f), floatArrayOf(d[0] / l * len, d[1] / l * len, d[2] / l * len), 0.0016f)
        }
    }.build()
    /** Glue: a sagging green blob with sticky strands hanging to drops below it. */
    fun glue(): Solid = Builder().apply {
        rock(0.012f, 4.2f, 0.42f)
        for (k in 0 until 3) { val a = k * 2.1f + 0.4f
            val tip = floatArrayOf(0.010f * cos(a), -0.018f - 0.003f * k, 0.010f * sin(a))
            bar(floatArrayOf(0.006f * cos(a), -0.006f, 0.006f * sin(a)), tip, 0.0010f)
            rock(0.0028f, a * 3f, 0.25f, tip[0], tip[1], tip[2]) }
    }.build()
    /** A meteorite rock that has stopped and now drifts in the lane (the meteor ammo after it stops). */
    fun meteorRock(): Solid = Builder().apply { rock(0.011f, 3.7f, 0.3f) }.build()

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
