package com.metavitae.impossiblerace

import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A ship cut into its own painted pieces, and the parts its pilot bought (founder, Dec 23 2026: the damage must be seen
 * growing on the ships, from a scratch to blown apart, and the upgrades must show and break off too).
 * Made by art/wreck_bodies.py. Reading one is slow, so it happens away from the drawing thread.
 */
class Wreck(bytes: ByteArray, high: Float, wide: Float) {
    /** kind: 0 nose, 1 body, 2 goes when the steering breaks, 3 goes when the engine breaks, 4 the rest. */
    class Piece(val kind: Int, val mid: FloatArray, val skin: ShipBody, val torn: Toy?)
    /** wing / engine: it goes with that piece of the ship. */
    class Bit(val wing: Boolean, val engine: Boolean, val mid: FloatArray, val toy: Toy)
    class Kit(val bits: List<Bit>, val whole: Toy?)
    val pieces: List<Piece>
    /** [part][level - 1] */
    val kits: List<List<Kit>>
    val wing: Piece?; val engine: Piece?
    init {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN); val q = 1.5e-6f
        fun toy(): FloatArray { val n = b.int; val o = FloatArray(n * 30); val p = FloatArray(9)
            for (t in 0 until n) { for (i in 0 until 9) p[i] = b.short * q
                val ux = p[3] - p[0]; val uy = p[4] - p[1]; val uz = p[5] - p[2]; val vx = p[6] - p[0]; val vy = p[7] - p[1]; val vz = p[8] - p[2]
                var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx; val l = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-12f); nx /= l; ny /= l; nz /= l
                val c = FloatArray(4) { (b.get().toInt() and 0xff) / 255f }
                for (v in 0..2) { val k = t * 30 + v * 10; o[k] = p[v * 3]; o[k + 1] = p[v * 3 + 1]; o[k + 2] = p[v * 3 + 2]; o[k + 3] = nx; o[k + 4] = ny; o[k + 5] = nz; for (i in 0..3) o[k + 6 + i] = c[i] } }
            return o }
        pieces = List(b.int) {
            val kind = b.get().toInt(); b.get(); val mid = FloatArray(3) { b.float }; val n = b.int * 3; val d = FloatArray(n * 9)
            for (i in 0 until n) { for (k in 0..2) d[i * 9 + k] = b.short * q; for (k in 3..8) d[i * 9 + k] = b.get() / 127f }
            val t = toy(); Piece(kind, mid, ShipBody(d, high, wide), if (t.isEmpty()) null else Toy(t)) }
        kits = List(4) { List(3) {
            var all = FloatArray(0)
            val bits = List(b.get().toInt()) { val f = b.get().toInt(); val mid = FloatArray(3) { b.float }; val d = toy(); all += d; Bit(f and 1 != 0, f and 2 != 0, mid, Toy(d)) }
            Kit(bits, if (all.isEmpty()) null else Toy(all)) } }
        wing = pieces.firstOrNull { it.kind == 2 }; engine = pieces.firstOrNull { it.kind == 3 }
    }

    /** What has come off at this damage: the wing (or a whole engine, for the ship without wings) and an engine. */
    fun wingGone(dm: FloatArray) = wing != null && (dm[1] > GONE || sum(dm) > 0.74f * OUT)
    fun engineGone(dm: FloatArray) = engine != null && dm[0] > GONE

    companion object {
        /** From here a part hangs loose or flickers; from there it is gone. */
        const val LOOSE = 0.35f; const val GONE = 0.75f
        val OUT = com.metavitae.impossiblerace.engine.Physics.DMG_OUT
        fun sum(d: FloatArray) = d[0] + d[1] + d[2] + d[3]
        /** How burnt the paint is, 0..0.5. */
        fun burnt(d: FloatArray): Float { val h = sum(d) / OUT; return if (h < 0.015f) 0f else (0.09f + 0.40f * h).coerceAtMost(0.5f) }
        private fun c(r: Int, g: Int, b: Int) = floatArrayOf(r / 255f, g / 255f, b / 255f)
        /** A round puff of radius 1, in one colour. */
        private fun puff(col: FloatArray, glow: Float) = ToyBuilder().apply { part(col, glow) { roundBall(1f, 1) } }.build()
        fun smokeA() = puff(c(92, 84, 104), 0f); fun smokeB() = puff(c(140, 132, 150), 0f)
        fun fireA() = puff(c(255, 96, 20), 0.75f); fun fireB() = puff(c(255, 160, 30), 0.85f); fun fireC() = puff(c(255, 226, 110), 1f)
        fun ember() = puff(c(255, 52, 30), 0.9f)
        /** A flying spark: a thin streak 1 long, along x. */
        fun spark() = ToyBuilder().apply { part(c(255, 224, 96), 1f) { box(0f, 0f, 0f, 1f, 0.16f, 0.16f) } }.build()
        /** A crack of electricity from (0, 0) to (1, 0), jagged, in the x-y plane. */
        fun bolt(seed: Long) = ToyBuilder().apply { val r = java.util.Random(seed); val n = 5; val y = FloatArray(n + 1) { if (it == 0 || it == n) 0f else (r.nextFloat() - 0.5f) * 0.2f + (if (it % 2 == 0) 0.17f else -0.17f) }
            for (i in 0 until n) { val w = 0.05f; val x0 = i / n.toFloat(); val x1 = (i + 1.12f) / n; slab(c(150, 226, 255), 0.07f, 1f, 0f, x0, y[i] - w, x1, y[i + 1] - w, x1, y[i + 1] + w, x0, y[i] + w) } }.build()
        /** A flat burst of light of radius 1, facing +z. */
        fun star(n: Int = 9): Toy {
            val d = ArrayList<Float>(); val r = java.util.Random(4)
            val far = FloatArray(n) { 0.8f + 0.4f * r.nextFloat() }
            for ((j, l) in listOf(1f to c(255, 96, 20), 0.72f to c(255, 222, 90), 0.42f to c(255, 255, 245)).withIndex()) {
                val z = 0.03f * j; fun at(i: Int): FloatArray { val k = i % (2 * n); val a = PI.toFloat() * k / n; val q = l.first * (if (k % 2 == 0) far[k / 2] else 0.45f); return floatArrayOf(q * cos(a), q * sin(a), z) }
                for (i in 0 until 2 * n) for (p in listOf(floatArrayOf(0f, 0f, z), at(i), at(i + 1))) { for (v in p) d.add(v); d.add(0f); d.add(0f); d.add(1f); for (v in l.second) d.add(v); d.add(1f) } }
            return Toy(d.toFloatArray())
        }
    }
}

/** A ship that has just blown apart: where it was, what it carried, and when. at = its place on the board (without the board's own place). */
class Crash(val key: String, val at: FloatArray, val levels: IntArray, val dm: FloatArray, val t0: Float, val slot: Int)

/** Draws whole, hurt and blown-apart ships. One per Scene. */
class Wrecks(private val toon: Toon) {
    @Volatile private var wrecks = HashMap<String, Wreck>()
    private var smokeA: Toy? = null; private var smokeB: Toy? = null; private var fireA: Toy? = null; private var fireB: Toy? = null; private var fireC: Toy? = null; private var star: Toy? = null; private var ember: Toy? = null; private var spark: Toy? = null; private var bolts = arrayOfNulls<Toy>(4)
    val ready get() = wrecks.isNotEmpty()
    fun has(key: String) = wrecks.containsKey(key)
    fun engineOff(key: String, dm: FloatArray) = wrecks[key]?.engineGone(dm) == true
    fun wingOff(key: String, dm: FloatArray) = wrecks[key]?.wingGone(dm) == true
    fun init() { smokeA = Wreck.smokeA(); smokeB = Wreck.smokeB(); fireA = Wreck.fireA(); fireB = Wreck.fireB(); fireC = Wreck.fireC(); star = Wreck.star(); ember = Wreck.ember(); spark = Wreck.spark(); bolts = Array(4) { Wreck.bolt(it * 5L + 2) } }
    fun load(files: Map<String, ByteArray?>, sizes: Map<String, String?>, wait: Boolean = false) {
        val job = Runnable { val h = HashMap<String, Wreck>()
            for ((k, by) in files) { if (by == null) continue; val sz = sizes[k]?.trim()?.split(" ")?.mapNotNull { it.toFloatOrNull() }
                try { h[k] = Wreck(by, sz?.getOrNull(0) ?: 0.02f, sz?.getOrNull(1) ?: 0.05f) } catch (e: Exception) { android.util.Log.w("SixSuns", "no pieces for $k: $e") }
                wrecks = HashMap(h) } }
        if (wait) job.run() else Thread(job, "ship pieces").apply { priority = Thread.MIN_PRIORITY; start() }
    }

    private val a = FloatArray(16); private val b = FloatArray(16); private val none = FloatArray(4); private val dark = floatArrayOf(0.03f, 0.03f, 0.05f, 0.62f)
    /** body, moved by (dx, dy, dz) and turned deg round (x, y, z) about the piece's own middle. */
    private fun loose(body: FloatArray, mid: FloatArray, dx: Float, dy: Float, dz: Float, deg: Float, x: Float, y: Float, z: Float, k: Float = 1f): FloatArray {
        System.arraycopy(body, 0, a, 0, 16); Matrix.translateM(a, 0, mid[0] + dx, mid[1] + dy, mid[2] + dz); if (deg != 0f) Matrix.rotateM(a, 0, deg, x, y, z); if (k != 1f) Matrix.scaleM(a, 0, k, k, k); Matrix.translateM(a, 0, -mid[0], -mid[1], -mid[2]); return a
    }
    private fun puff(q: Toy?, body: FloatArray, x: Float, y: Float, z: Float, r: Float, view: FloatArray, vp: FloatArray, gc: FloatArray, line: Float = 0.6f) {
        if (r <= 0.0001f) return; System.arraycopy(body, 0, a, 0, 16); Matrix.translateM(a, 0, x, y, z)
        // smoke and fire shrink away close to the camera: they must never hide the track (founder's rule)
        val q2 = r * near(body, view); if (q2 <= 0.0001f) return
        Matrix.scaleM(a, 0, q2, q2, q2); toon.toy(q, a, view, vp, gc, none, line)
    }
    /** 0..1: how much of a small thing at `a` to draw, less and less close to the camera. */
    private fun near(body: FloatArray, view: FloatArray): Float { val size = sqrt(body[0] * body[0] + body[1] * body[1] + body[2] * body[2]); fun row(k: Int) = view[k] * a[12] + view[k + 4] * a[13] + view[k + 8] * a[14] + view[k + 12]
        val ex = row(0); val ey = row(1); val ez = row(2); return ((sqrt(ex * ex + ey * ey + ez * ez) / size - 0.09f) / 0.14f).coerceIn(0f, 1f) }
    /**
     * Each broken part leaves its own trail (founder, Dec 23), told apart by shape as well as colour: the engine smokes and
     * burns (in ship()), the steering streams sparks off the wing, the weapons drip red-hot metal, the shield crackles with
     * electricity. All of them grow with the damage.
     */
    private fun trails(body: FloatArray, view: FloatArray, vp: FloatArray, gc: FloatArray, dm: FloatArray, t: Float) {
        if (dm[1] > TRAIL) { val n = 2 + (dm[1] * 6).toInt()
            for (i in 0 until n) { val u = (t * 1.9f + i * 0.618f) % 1f; val k = i * 2.4f + ((t * 1.9f + i * 0.618f).toInt() % 7)
                System.arraycopy(body, 0, a, 0, 16); Matrix.translateM(a, 0, -0.016f - 0.044f * u, 0.005f + 0.006f * sin(k) * u - 0.010f * u * u, 0.015f + 0.010f * cos(k * 1.7f) * u); val q = near(body, view) * (1f - u * u); if (q < 0.02f) continue
                Matrix.rotateM(a, 0, 16f * sin(k), 0f, 1f, 0f); Matrix.scaleM(a, 0, 0.0088f * q, 0.0078f * q, 0.0078f * q); toon.toy(spark, a, view, vp, gc, none, 0f) } }
        if (dm[2] > TRAIL) { val n = 3 + (dm[2] * 5).toInt()
            for (i in 0 until n) { val u = (t * 1.2f + i / n.toFloat()) % 1f
                puff(ember, body, -0.004f - 0.062f * u, -0.003f - 0.012f * u * u, (if (i % 3 == 2) 0.013f else -0.013f) - 0.0020f * sin(i * 2.7f), (0.0017f + 0.0011f * dm[2]) * (1f - 0.6f * u), view, vp, gc, 0.5f) } }
        if (dm[3] > TRAIL) { val n = 1 + (dm[3] * 3.4f).toInt(); val beat = (t * 5f).toInt()
            for (i in 0 until n) { val rnd = java.util.Random(beat * 13L + i * 101L); rnd.nextInt(); val an = rnd.nextFloat() * 2 * PI.toFloat(); val x = 0.004f - 0.030f * rnd.nextFloat(); val l = 0.011f + 0.007f * dm[3]
                System.arraycopy(body, 0, a, 0, 16); Matrix.translateM(a, 0, x, 0.0085f + 0.004f * rnd.nextFloat(), 0.009f * cos(an)); val q = near(body, view); if (q < 0.05f) continue
                Matrix.rotateM(a, 0, Math.toDegrees(an.toDouble()).toFloat(), 0f, 1f, 0f); Matrix.rotateM(a, 0, 20f + 25f * rnd.nextFloat(), 0f, 0f, 1f); Matrix.scaleM(a, 0, l * q, l * q, l * q); toon.toy(bolts[rnd.nextInt(4)], a, view, vp, gc, none, 0f) } }
    }
    /** A burst of light at a spot of the ship, turned to face the camera. */
    private fun flash(body: FloatArray, p: FloatArray, r: Float, view: FloatArray, vp: FloatArray, gc: FloatArray) {
        if (r <= 0.0001f) return
        System.arraycopy(body, 0, a, 0, 16); Matrix.translateM(a, 0, p[0], p[1], p[2]); val s = r * sqrt(body[0] * body[0] + body[1] * body[1] + body[2] * body[2])
        // the camera's own right, up and back, read off the view (its three rows)
        for (c in 0..2) { val l = sqrt(view[c] * view[c] + view[c + 4] * view[c + 4] + view[c + 8] * view[c + 8]); b[c * 4] = view[c] / l * s; b[c * 4 + 1] = view[c + 4] / l * s; b[c * 4 + 2] = view[c + 8] / l * s; b[c * 4 + 3] = 0f }
        b[12] = a[12]; b[13] = a[13]; b[14] = a[14]; b[15] = 1f; toon.toy(star, b, view, vp, gc, none, 0f)
    }

    /** The bought parts on the ship, with what has broken. */
    private fun parts(w: Wreck, body: FloatArray, view: FloatArray, vp: FloatArray, gc: FloatArray, em: FloatArray, dm: FloatArray, lv: IntArray, t: Float, noWing: Boolean, noEngine: Boolean) {
        for (p in 0 until 4) { val l = lv.getOrElse(p) { 0 }.coerceIn(0, 3); if (l == 0) continue
            val kit = w.kits[p][l - 1]; val d = dm[p]
            if (d < Wreck.LOOSE && !noWing && !noEngine) { toon.toy(kit.whole, body, view, vp, gc, em, 0.7f); continue }
            for ((i, q) in kit.bits.withIndex()) {
                if (q.wing && noWing || q.engine && noEngine) continue
                val left = q.mid[2] > 0.0015f; val right = q.mid[2] < -0.0015f; val hurt = d >= Wreck.LOOSE; val gone = d > Wreck.GONE
                var at = body; var e = em
                when (p) {
                    0 -> { if (gone && right) continue; if (hurt && right && i > 1) at = loose(body, q.mid, 0f, 0.001f, 0f, 16f, 0.2f, 1f, 0.3f) }
                    1 -> { if (gone && left) continue; if (hurt && left) at = loose(body, q.mid, 0f, 0f, 0f, 36f, 1f, 0.3f, 0f) else if (gone) at = loose(body, q.mid, 0f, 0f, 0f, -24f, 1f, 0.3f, 0f) }
                    2 -> { if (gone && right) continue; if (hurt && (right || gone)) at = loose(body, q.mid, 0f, -0.0018f, 0f, -25f + 3f * sin(t * 9f + i), 0.2f, 0.1f, 1f) }
                    3 -> { if (gone && !left) { if (i == kit.bits.size - 1 && l == 3) continue }; if (gone || hurt && sin(t * 11f + i * 2f) > 0.1f) e = dark }
                }
                toon.toy(q.toy, at, view, vp, gc, e, 0.7f)
            }
        }
    }

    private val PLACE = arrayOf(floatArrayOf(-0.026f, 0.010f, -0.004f), floatArrayOf(-0.010f, 0.009f, 0.013f), floatArrayOf(-0.002f, 0.006f, -0.013f), floatArrayOf(-0.010f, 0.013f, 0f))
    /** The ship as it is now. sinceHit = seconds since its last hit, on part `hit`. mine = the ship the camera sits behind (its smoke stays low and short, never over the track). False = no pieces read yet. */
    fun ship(key: String, whole: ShipBody, tex: Int, body: FloatArray, view: FloatArray, vp: FloatArray, gc: FloatArray, em: FloatArray, dm: FloatArray, lv: IntArray, t: Float, sinceHit: Float, hit: Int, mine: Boolean, smoke: Boolean = true) {
        val w = wrecks[key]; val burnt = Wreck.burnt(dm)
        val noWing = w != null && w.wingGone(dm); val noEngine = w != null && w.engineGone(dm)
        if (w == null || !noWing && !noEngine) toon.ship(whole, tex, body, view, vp, gc, em, burnt)
        else for (p in w.pieces) { if (noWing && p === w.wing || noEngine && p === w.engine) continue
            toon.ship(p.skin, tex, body, view, vp, gc, em, burnt); if (p.kind == 1) toon.toy(p.torn, body, view, vp, gc, em, 0.6f) }
        if (w != null) parts(w, body, view, vp, gc, em, dm, lv, t, noWing, noEngine)
        if (!smoke) return
        val h = Wreck.sum(dm) / Wreck.OUT
        // where it burns: the torn side once something is gone, else the engine
        val wm = w?.wing?.mid; val fx = if (noWing && wm != null) floatArrayOf(-0.012f, 0.005f, wm[2] * 0.55f) else floatArrayOf(-0.028f, 0.009f, if (noEngine) -0.007f else -0.003f)
        val bad = noWing || noEngine
        if (dm[0] > TRAIL || bad) { val n = if (bad) 6 else 4; val len = if (mine) 0.030f else 0.048f; val up = if (mine) 0.004f else 0.013f; val big = 0.0016f + 0.0024f * maxOf(dm[0], if (bad) h else 0f)
            for (i in 0 until n) { val u = (t * 0.9f + i / n.toFloat()) % 1f; val r = big * (0.45f + u) * (if (u > 0.75f) (1f - u) * 4f else 1f)
                puff(if (i % 2 == 0) smokeA else smokeB, body, fx[0] - 0.004f - len * u, fx[1] + 0.002f + up * u, fx[2] + 0.0025f * sin(i * 2.1f + t), r, view, vp, gc) } }
        if (bad) for (i in 0..2) { val k = 0.82f + 0.18f * sin(t * 9f + i * 2.1f)
            puff(if (i == 0) fireA else if (i == 1) fireB else fireC, body, fx[0] - 0.0012f * i, fx[1] + 0.0016f * i, fx[2] + 0.0004f * i, (0.0034f - 0.0008f * i) * k, view, vp, gc, 0f) }
        trails(body, view, vp, gc, dm, t)
        if (sinceHit < 0.22f) { val u = sinceHit / 0.22f; flash(body, PLACE[hit.coerceIn(0, 3)], 0.0135f * (if (u < 0.3f) 0.6f + u * 1.33f else 1f - (u - 0.3f) / 0.7f), view, vp, gc) }
    }

    /** The broken-off wing by itself (the pit garage): out and down from its place, turned deg about the ship's length. */
    fun wing(key: String, tex: Int, body: FloatArray, view: FloatArray, vp: FloatArray, gc: FloatArray, dm: FloatArray, out: Float, down: Float, deg: Float) {
        val g = wrecks[key]?.wing ?: return; val at = loose(body, g.mid, 0f, down, out, deg, 1f, 0.12f, 0.2f)
        toon.ship(g.skin, tex, at, view, vp, gc, none, Wreck.burnt(dm)); toon.toy(g.torn, at, view, vp, gc, none, 0.6f)
    }
    /** Where the wing joins the ship. */
    fun stump(key: String): FloatArray { val m = wrecks[key]?.wing?.mid ?: return floatArrayOf(-0.014f, 0f, 0.010f); return floatArrayOf(m[0], m[1], m[2] * 0.6f) }

    /** Blown apart: its own pieces and parts fly off round a ball of fire that turns to smoke. True when it is over. */
    fun crash(c: Crash, whole: ShipBody?, tex: Int, board: FloatArray, view: FloatArray, vp: FloatArray, gc: FloatArray, t: Float): Boolean {
        val u = t - c.t0; if (u > LAST || u < -0.01f) return true
        val body = FloatArray(16); Matrix.multiplyMM(body, 0, board, 0, c.at, 0)
        val w = wrecks[c.key]; val go = 1f - exp(-3.2f * u); val shrink = ((LAST - u) / 0.6f).coerceIn(0f, 1f); val rnd = java.util.Random(c.slot * 31L + 7)
        if (w != null && shrink > 0f) {
            val noWing = w.wingGone(c.dm); val noEngine = w.engineGone(c.dm); val burnt = 0.5f
            fun fly(mid: FloatArray, far: Float): FloatArray {
                var x = mid[0] + (rnd.nextFloat() - 0.5f) * 0.012f; var y = mid[1] - 0.004f + rnd.nextFloat() * 0.012f; var z = mid[2] + (rnd.nextFloat() - 0.5f) * 0.012f
                val l = sqrt(x * x + y * y + z * z).coerceAtLeast(0.004f); x /= l; y /= l; z /= l; val d = far * go
                return loose(body, mid, x * d, y * d * 0.8f + 0.012f * u - 0.016f * u * u, z * d, (120f + 260f * rnd.nextFloat()) * go, rnd.nextFloat() - 0.5f, rnd.nextFloat() - 0.4f, rnd.nextFloat() - 0.5f, shrink) }
            for (p in w.pieces) { val at = fly(p.mid, 0.036f).clone(); if (noWing && p === w.wing || noEngine && p === w.engine) continue
                toon.ship(p.skin, tex, at, view, vp, gc, none, burnt); toon.toy(p.torn, at, view, vp, gc, none, 0.6f) }
            for (p in 0 until 4) { val l = c.levels.getOrElse(p) { 0 }.coerceIn(0, 3); if (l > 0) for (q in w.kits[p][l - 1].bits) { val at = fly(q.mid, 0.058f); if (q.wing && noWing || q.engine && noEngine) continue; toon.toy(q.toy, at, view, vp, gc, none, 0.7f) } }
        }
        val r2 = java.util.Random(c.slot * 17L + 3); val grow = 1f - exp(-9f * u)
        for (i in 0 until 22) {
            val an = r2.nextFloat() * 2 * PI.toFloat(); val el = r2.nextFloat() * 1.6f - 0.4f; val fire = i < 15; val d = (if (fire) 0.004f + 0.009f * r2.nextFloat() else 0.013f + 0.007f * r2.nextFloat()) * grow; val s = (if (fire) 0.0078f else 0.0056f) + 0.0036f * r2.nextFloat()
            val x = cos(an) * cos(el) * d; val y = 0.004f + sin(el) * d + (if (!fire) 0.014f * u else 0f); val z = sin(an) * cos(el) * d
            // the fire is gone in 0.7 s, the smoke stays a little longer
            val left = if (fire) (1f - u / 0.8f) else (1f - (u - 0.45f) / 1.1f) * ((u - 0.12f) / 0.25f).coerceIn(0f, 1f); val r = s * grow * left.coerceIn(0f, 1f)
            puff(if (!fire) (if (i % 2 == 0) smokeA else smokeB) else if (i < 7) fireA else if (i < 12) fireB else fireC, body, x, y, z, r, view, vp, gc, if (fire) 0f else 0.6f)
        }
        if (u < 0.20f) flash(body, floatArrayOf(0f, 0.006f, 0f), 0.030f * (1f - u / 0.25f), view, vp, gc)
        return false
    }
    companion object { const val LAST = 2.4f; /** From this much damage a part leaves its trail. */ const val TRAIL = 0.22f }
}
