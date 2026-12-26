package com.metavitae.impossiblerace

import android.opengl.GLES20
import android.opengl.Matrix
import com.metavitae.impossiblerace.engine.Race
import com.metavitae.impossiblerace.engine.Track
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The festivities (founder, Dec 26). START: jets of coloured smoke fill the road, red, yellow, green; the ships fly through and scatter
 * the clouds. FINISH: fireworks and pyrotechnics from all over the track, most of all at the finish line. The last race of the Grand
 * Prix gets twice of everything (`power` 2). All of it is two draw calls: one for the smoke, one for the sparks. GL thread only.
 */
class Party(private val track: Track) {
    /** 1 = a race, 2 = the last race of the Grand Prix. */
    var power = 1f
    /** Something to hear: "jet" (a smoke jet), "up" (a rocket leaves), "boom" (it opens), with how loud it is, 0..1. */
    @Volatile var heard: ((String, Float) -> Unit)? = null
    private val rnd = java.util.Random()
    private fun f(a: Float, b: Float) = a + rnd.nextFloat() * (b - a)

    /** Particles in one flat list: x y z, vx vy vz, age, life, size, r g b, seed, where along the lap (-1 = nowhere). */
    private class Cloud(val max: Int) { val p = FloatArray(max * N); var n = 0
        fun add(x: Float, y: Float, z: Float, vx: Float, vy: Float, vz: Float, life: Float, size: Float, c: FloatArray, seed: Float, s: Float = -1f) {
            val i = (if (n < max) n++ else (seed * 977f).toInt().mod(max)) * N
            p[i] = x; p[i + 1] = y; p[i + 2] = z; p[i + 3] = vx; p[i + 4] = vy; p[i + 5] = vz; p[i + 6] = 0f; p[i + 7] = life; p[i + 8] = size; p[i + 9] = c[0]; p[i + 10] = c[1]; p[i + 11] = c[2]; p[i + 12] = seed; p[i + 13] = s }
        fun drop(k: Int) { n--; if (k < n) System.arraycopy(p, n * N, p, k * N, N) } }
    private val smoke = Cloud(900); private val sparks = Cloud(2600); private val paper = Cloud(700); private var paperDue = 0f
    /** Rockets on their way up: x y z, vx vy vz, time left, r g b, how big it opens. */
    private val rockets = ArrayList<FloatArray>()

    // ---------- the start ----------
    private var jet = -1; private var jetT = 0f; private var jetDue = 0f
    /** 3 red, 2 yellow, 1 nothing new (everybody waits), 0 = GO: the green, all at once and twice as much, and the ships go with it (founder, Dec 26). */
    fun smoke(count: Int) {
        if (count == 1) return
        jet = count; heard?.invoke("jet", 1f)
        if (count == 0) { jetT = 0f; jetDue = 300f * (if (power > 1f) 1.5f else 1f); puffs() } else { jetT = JET; jetDue = 0f }
    }
    private fun jets(dt: Float) {
        if (jetT <= 0f) return
        jetT -= dt; jetDue += dt * 97f * (if (power > 1f) 1.5f else 1f); puffs()
    }
    private fun puffs() {
        // three clouds along the road, each count nearer to the ships (founder, Dec 26): the green begins right at the line, yellow 1.5 "metres" further on, red at 3, each 2 long,
        // so they overlap by half a metre and the ships fly out through green, yellow and red. A "metre" is half a cloud.
        val c = when (jet) { 3 -> RED; 2 -> YELLOW; else -> GREEN }; val long = if (power > 1f) 0.52f else 0.36f; val from = long / 2f * when (jet) { 3 -> 3f; 2 -> 1.5f; else -> 0f }
        while (jetDue >= 1f) { jetDue -= 1f
            // nozzles at every height of both rails, blowing inwards. There is no up in space: a cloud stays where it was blown, until the ships are through
            val side = if (rnd.nextBoolean()) 1f else -1f; val s = track.wrap((from + f(0f, long) + f(-0.03f, 0.03f)).coerceAtLeast(0f))   /* never behind the line: it would count as a lap ahead and hang there */; val q = track.pose(s, side * Track.HALF_W * 0.98f)
            val nx = -sin(q[3]) * -side; val nz = cos(q[3]) * -side; val v = f(0.05f, 0.95f)
            smoke.add(q[0], q[1] + f(0.004f, 0.105f), q[2], nx * v + f(-0.05f, 0.05f), f(-0.03f, 0.03f), nz * v + f(-0.05f, 0.05f), HANG, f(0.075f, 0.130f) * (if (jet == 0) 1.15f else 1f), c, rnd.nextFloat(), s) }
    }
    /** The ships push the clouds aside and drag them along; once the last one is through, what is left thins out. */
    private fun scatter(race: Race, dt: Float) {
        if (smoke.n == 0) return
        val p = smoke.p; var last = Float.MAX_VALUE
        for (w in -1 until race.rivals.size) { val rv = race.rivals.getOrNull(w); if (w >= 0 && rv == null || (rv?.out ?: race.out)) continue
            last = minOf(last, rv?.progress(track) ?: race.progress())
            val v = (rv?.v ?: race.v) * race.pace; if (v < 0.05f) continue
            // your own ship opens a narrower hole: in first person you are inside the cloud, not in an empty bubble
            val reach = if (w < 0) REACH * 0.65f else REACH
            val q = track.pose(rv?.s ?: race.s, rv?.off ?: race.off); val y = q[1] + 0.012f - (rv?.low(track) ?: race.low()); val fx = cos(q[3]); val fz = sin(q[3])
            for (k in 0 until smoke.n) { val i = k * N; val dx = p[i] - q[0]; val dy = p[i + 1] - y; val dz = p[i + 2] - q[2]; val d2 = dx * dx + dy * dy + dz * dz
                if (d2 > reach * reach) continue
                val d = sqrt(d2).coerceAtLeast(0.004f); val push = (1f - d / reach) * 11f * v * dt
                p[i + 3] += (dx / d + fx * 0.55f) * push; p[i + 4] += dy / d * 0.5f * push; p[i + 5] += (dz / d + fz * 0.55f) * push } }
        for (k in 0 until smoke.n) { val i = k * N; if (p[i + 13] >= 0f && last > p[i + 13] + 0.30f && p[i + 7] >= HANG) p[i + 7] = p[i + 6] + 1.6f + 2.2f * p[i + 12] }
    }

    // ---------- the finish ----------
    private var showT = 0f; private var nextUp = 0f; private var fountT = 0f; private var fountDue = 0f; private var colour = GOLD; private var strength = 1f; private var opening = 0
    /** Somebody crossed the line: `big` 1 = the winner. A second call (your own finish, after the winner's) keeps the show going. */
    fun finish(c: FloatArray, big: Float) {
        colour = c; strength = big * power; showT = maxOf(showT, (if (power > 1f) 13f else 8f) * (0.6f + 0.4f * big)); fountT = maxOf(fountT, showT * 0.8f); nextUp = 0f
        opening = (5 * strength).toInt()   // a salvo over the line at once
    }
    /** The winner's lap (founder, Dec 26: "the winner needs to feel that the party follows its celebration lap"): the ship the party flies along with, -1 = this phone's own, and for how long. */
    private var hero = -1; private var heroT = 0f; private var salvo = 0f; private var trail = 0f; private var beat = 0
    fun lap(who: Int, c: FloatArray) { lapOn = true; hero = who; heroT = if (power > 1f) 24f else 18f; salvo = 0.5f; colour = c; showT = maxOf(showT, heroT); fountT = maxOf(fountT, heroT) }
    /** A new race: nothing of the last party goes on. */
    fun over() { keep = false; lapOn = false; heroT = 0f; showT = 0f; fountT = 0f; opening = 0 }
    /** On: the party goes on and on, until somebody taps. */
    @Volatile var keep = false; private var lapOn = false
    private fun heroS(race: Race) = if (hero < 0) race.s else race.rivals.getOrNull(hero)?.s ?: race.s
    private fun along(race: Race, dt: Float) {
        if (heroT <= 0f) return
        heroT -= dt; salvo -= dt; val s = heroS(race); val v = (if (hero < 0) race.v else race.rivals.getOrNull(hero)?.v ?: 0f) * race.pace
        // a pair of rockets, one each side, that open just ahead of the winner; every fourth time a big one over the road
        if (salvo <= 0f) { salvo = if (power > 1f) 0.42f else 0.60f; beat++; val at = track.wrap(s + 0.75f + v * 0.5f); val big = if (power > 1f) 1.15f else 0.95f
            rocket(at, 1.9f, big, 0.42f); rocket(at, -1.9f, big, 0.42f); if (beat % 4 == 0) rocket(track.wrap(at + 0.35f), 0f, 1.35f, 0.62f) }
        // smoke in the winner's colour, left hanging behind the ship
        trail += dt * 34f
        while (trail >= 1f) { trail -= 1f; val side = if (rnd.nextBoolean()) 0.020f else -0.020f; val off = if (hero < 0) race.off else race.rivals.getOrNull(hero)?.off ?: 0f; val q = track.pose(track.wrap(s - 0.05f - f(0f, 0.03f)), off + side)
            smoke.add(q[0], q[1] + 0.014f, q[2], f(-0.02f, 0.02f), f(-0.01f, 0.01f), f(-0.02f, 0.02f), f(2.2f, 3.2f), f(0.030f, 0.050f), if (side > 0f) colour else WHITE, rnd.nextFloat()) }
    }
    private fun show(race: Race, dt: Float) {
        if (keep) { showT = maxOf(showT, 1f); fountT = maxOf(fountT, 1f); if (lapOn) heroT = maxOf(heroT, 1f) }
        along(race, dt); val lap = heroT > 0f; val hs = if (lap) heroS(race) else race.s
        if (showT > 0f) { showT -= dt; nextUp -= dt
            while (opening > 0) { opening--; rocket(track.wrap(0.04f + f(-0.05f, 0.75f)), f(-1.2f, 1.2f), 1.25f, f(0.28f, 0.55f)) }
            if (nextUp <= 0f) { nextUp = f(0.10f, 0.20f) / strength
                // most of them at the finish line, many ahead of your ship (it flies on), the rest anywhere on the track
                val x = rnd.nextFloat(); val line = if (lap) 0.20f else if (race.finishTime >= 0f) 0.30f else 0.50f   // once you are past the line, more of them in front of you
                val at = if (x < line) 0.04f + f(-0.15f, 0.25f) else if (x < 0.85f) hs + f(0.8f, 1.9f) else f(0f, track.length())
                rocket(track.wrap(at), f(-1.5f, 1.5f), if (x < line) 1.25f else 1.1f, f(0.45f, 0.75f)) } }
        // confetti, sinking over the line and in front of your ship
        if (showT > 0f) { paperDue += dt * 85f * strength
            while (paperDue >= 1f) { paperDue -= 1f; val q = track.pose(track.wrap(if (rnd.nextInt(5) < (if (lap) 1 else 2)) 0.04f + f(-0.20f, 0.30f) else (if (race.finishTime >= 0f) race.s else hs) + f(0.05f, 0.80f)), f(-1.3f, 1.3f) * Track.HALF_W); val c = rnd.nextInt(8)
                paper.add(q[0], q[1] + f(0.16f, 0.36f), q[2], f(-0.05f, 0.05f), f(-0.10f, -0.05f), f(-0.05f, 0.05f), f(2.2f, 3.6f), f(0.0065f, 0.0105f), if (c < 3) colour else if (c == 3) GOLD else if (c == 4) WHITE else BRIGHT[c - 5], rnd.nextFloat()) } }
        if (fountT > 0f) { fountT -= dt; fountDue += dt * 260f * strength
            // fountains of sparks on both rails: a row at the line, others all round the track
            while (fountDue >= 1f) { fountDue -= 1f; val who = rnd.nextFloat(); val near = lap && who < 0.62f; val line = near || who < (if (lap) 0.80f else 0.55f); val k = rnd.nextInt(if (line) 5 else 14); val side = if (rnd.nextBoolean()) 1f else -1f
                // the winner's lap: the posts on the rails light up one after the other as the ship comes to them
                val post = (kotlin.math.floor((hs + 0.16f) / 0.15f) + k) * 0.15f
                val q = track.pose(track.wrap(if (near) post else if (line) 0.04f + (k - 2) * 0.07f else track.length() * (k + 0.5f) / 14f), side * Track.HALF_W); val out = f(0f, 0.07f) * side
                sparks.add(q[0], q[1] + 0.004f, q[2], -sin(q[3]) * out + f(-0.03f, 0.03f), f(0.30f, 0.52f), cos(q[3]) * out + f(-0.03f, 0.03f), f(0.55f, 0.95f), 0.013f, if (rnd.nextInt(3) == 0) WHITE else if (line) colour else GOLD, rnd.nextFloat()) } }
    }
    private fun rocket(s: Float, off: Float, big: Float, fuse: Float) {
        val q = track.pose(s, off * Track.HALF_W); val c = when (rnd.nextInt(6)) { 0 -> GOLD; 1 -> WHITE; 2, 3 -> colour; else -> BRIGHT[rnd.nextInt(BRIGHT.size)] }
        rockets.add(floatArrayOf(q[0], q[1], q[2], f(-0.08f, 0.08f), f(0.75f, 1.05f), f(-0.08f, 0.08f), fuse, c[0], c[1], c[2], big)); heard?.invoke("up", 0.4f)
    }
    private fun open(r: FloatArray) {
        val c = floatArrayOf(r[7], r[8], r[9]); val n = (95 * r[10]).toInt(); val kind = rnd.nextInt(3); val v0 = f(0.55f, 0.80f) * r[10]; val tilt = f(0f, 3f)
        sparks.add(r[0], r[1], r[2], 0f, 0f, 0f, 0.28f, 0.34f * r[10], c, 0.1f)   // the flash as it opens
        for (i in 0 until n) {
            // a ball; a ring; or a ball with a white heart
            val a = rnd.nextFloat() * 2f * PI.toFloat(); val u = if (kind == 1) f(-0.08f, 0.08f) else f(-1f, 1f); val h = sqrt(1f - u * u); val v = if (kind == 2 && i % 3 == 0) v0 * 0.45f else v0 * f(0.85f, 1.05f)
            var x = h * cos(a); var y = u; val z = h * sin(a); if (kind == 1) { val yy = y * cos(tilt) - x * sin(tilt); x = y * sin(tilt) + x * cos(tilt); y = yy }
            sparks.add(r[0], r[1], r[2], x * v, y * v, z * v, f(0.9f, 1.7f), 0.024f, if (kind == 2 && i % 3 == 0) WHITE else c, rnd.nextFloat()) }
    }

    // ---------- every frame ----------
    private var lastT = -1f
    fun step(race: Race?, t: Float) {
        var left = if (lastT < 0f) 0f else (t - lastT).coerceIn(0f, 0.4f); lastT = t
        while (left > 0.0001f) { val dt = minOf(left, 0.05f); left -= dt; move(race, dt) }   // a slow phone sees the whole show too, in the same time
    }
    private fun move(race: Race?, dt: Float) {
        jets(dt); if (race != null) { scatter(race, dt); show(race, dt) }
        val slow = exp(-dt * 3.2f); var k = 0
        while (k < smoke.n) { val i = k * N; val p = smoke.p; p[i + 6] += dt; if (p[i + 6] >= p[i + 7]) { smoke.drop(k); continue }
            p[i] += p[i + 3] * dt; p[i + 1] += p[i + 4] * dt; p[i + 2] += p[i + 5] * dt; p[i + 3] *= slow; p[i + 4] *= slow; p[i + 5] *= slow; k++ }
        val drag = exp(-dt * 2.3f); k = 0
        while (k < sparks.n) { val i = k * N; val p = sparks.p; p[i + 6] += dt; if (p[i + 6] >= p[i + 7]) { sparks.drop(k); continue }
            p[i] += p[i + 3] * dt; p[i + 1] += p[i + 4] * dt; p[i + 2] += p[i + 5] * dt; p[i + 3] *= drag; p[i + 4] = p[i + 4] * drag - 0.30f * dt; p[i + 5] *= drag; k++ }
        k = 0
        while (k < paper.n) { val i = k * N; val p = paper.p; p[i + 6] += dt; if (p[i + 6] >= p[i + 7]) { paper.drop(k); continue }
            val w = p[i + 6] * 5f + p[i + 12] * 40f; p[i] += (p[i + 3] + 0.05f * sin(w)) * dt; p[i + 1] += p[i + 4] * dt; p[i + 2] += (p[i + 5] + 0.05f * cos(w)) * dt; k++ }
        val it = rockets.iterator()
        while (it.hasNext()) { val r = it.next(); r[6] -= dt; r[0] += r[3] * dt; r[1] += r[4] * dt; r[2] += r[5] * dt; r[4] -= 0.5f * dt
            sparks.add(r[0], r[1], r[2], f(-0.02f, 0.02f), f(-0.10f, 0f), f(-0.02f, 0.02f), 0.35f, 0.016f, GOLD, rnd.nextFloat())
            if (r[6] <= 0f) { open(r); heard?.invoke("boom", if (r[10] > 1f) 1f else 0.6f); it.remove() } }
    }

    private var paperProg = 0; private var smokeProg = 0; private var sparkProg = 0
    /** A new drawing surface: the old programs are gone. */
    fun fresh() { smokeProg = 0; sparkProg = 0; paperProg = 0 }
    private val buf: FloatBuffer = ByteBuffer.allocateDirect(2600 * 8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val row = FloatArray(2600 * 8); private val mvp = FloatArray(16); private val port = IntArray(4)
    fun draw(m: FloatArray, vp: FloatArray) {
        if (smoke.n == 0 && sparks.n == 0 && paper.n == 0) return
        if (smokeProg == 0) { smokeProg = Gl.program(SMOKE_V, SMOKE); sparkProg = Gl.program(VERT, SPARK); paperProg = Gl.program(VERT, PAPER) }
        Matrix.multiplyMM(mvp, 0, vp, 0, m, 0); GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, port, 0)
        val scale = sqrt(m[0] * m[0] + m[1] * m[1] + m[2] * m[2]); val focal = sqrt(vp[1] * vp[1] + vp[5] * vp[5] + vp[9] * vp[9])
        GLES20.glEnable(GLES20.GL_BLEND); GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDepthMask(false)
        if (smoke.n > 0) { GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA); put(smoke, smokeProg, scale, focal * port[3] * 0.5f * scale, port[3] * 0.40f) { a, i, p ->
            // it swells out of the nozzle and hangs there; when its time comes it spreads a little and is gone
            val end = ((p[i + 7] - a) / 1.8f).coerceIn(0f, 1f); row2((0.35f + 0.9f * (1f - exp(-a * 2.5f))) * (1.35f - 0.35f * end), minOf(1f, a * 6f) * end * 0.70f) } }
        if (paper.n > 0) { GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA); put(paper, paperProg, scale, focal * port[3] * 0.5f * scale, port[3] * 0.035f) { a, i, p -> row2(1f, 0.25f + 0.75f * kotlin.math.abs(sin(a * 7f + p[i + 12] * 30f))) } }
        if (sparks.n > 0) { GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE); put(sparks, sparkProg, scale, focal * port[3] * 0.5f * scale, port[3] * 0.5f) { a, i, p ->
            val u = a / p[i + 7]; val blink = if (u > 0.55f) 0.55f + 0.45f * sin(a * 60f + p[i + 12] * 40f) else 1f; row2(1f - 0.4f * u, (1f - u * u) * blink) }
            // the tail: the same sparks twice more, a moment behind and dimmer
            for (b in 1..2) put(sparks, sparkProg, scale, focal * port[3] * 0.5f * scale, port[3] * 0.06f, b * 0.032f) { a, i, p -> val u = a / p[i + 7]; row2(if (p[i + 8] > 0.1f) 0f else 0.8f - 0.2f * b, (1f - u) * (0.65f - 0.2f * b)) } }
        GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_DEPTH_TEST)
    }
    private var outSize = 0f; private var outA = 0f
    private fun row2(size: Float, a: Float) { outSize = size; outA = a }
    private inline fun put(c: Cloud, prog: Int, scale: Float, px: Float, most: Float, back: Float = 0f, look: (Float, Int, FloatArray) -> Unit) {
        val p = c.p; for (k in 0 until c.n) { val i = k * N; val o = k * 8; look(p[i + 6], i, p)
            row[o] = p[i] - p[i + 3] * back; row[o + 1] = p[i + 1] - p[i + 4] * back; row[o + 2] = p[i + 2] - p[i + 5] * back; row[o + 3] = p[i + 8] * outSize; row[o + 4] = p[i + 9]; row[o + 5] = p[i + 10]; row[o + 6] = p[i + 11]; row[o + 7] = outA }
        buf.position(0); buf.put(row, 0, c.n * 8)
        GLES20.glUseProgram(prog); GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(prog, "m"), 1, false, mvp, 0)
        GLES20.glUniform3f(GLES20.glGetUniformLocation(prog, "k"), px, most, scale)
        val a = GLES20.glGetAttribLocation(prog, "p"); val b = GLES20.glGetAttribLocation(prog, "c")
        buf.position(0); GLES20.glVertexAttribPointer(a, 4, GLES20.GL_FLOAT, false, 32, buf); buf.position(4); GLES20.glVertexAttribPointer(b, 4, GLES20.GL_FLOAT, false, 32, buf)
        GLES20.glEnableVertexAttribArray(a); GLES20.glEnableVertexAttribArray(b); GLES20.glDrawArrays(GLES20.GL_POINTS, 0, c.n); GLES20.glDisableVertexAttribArray(a); GLES20.glDisableVertexAttribArray(b)
    }

    companion object {
        const val N = 14; const val REACH = 0.085f; const val HANG = 40f
        /** How long one colour blows, seconds. */
        const val JET = 1.10f
        val RED = floatArrayOf(1f, 0.13f, 0.10f); val YELLOW = floatArrayOf(1f, 0.80f, 0.10f); val GREEN = floatArrayOf(0.12f, 0.95f, 0.30f)
        val GOLD = floatArrayOf(1f, 0.78f, 0.30f); val WHITE = floatArrayOf(1f, 0.97f, 0.90f)
        val BRIGHT = arrayOf(floatArrayOf(1f, 0.25f, 0.35f), floatArrayOf(0.30f, 0.65f, 1f), floatArrayOf(0.35f, 1f, 0.45f), floatArrayOf(0.80f, 0.40f, 1f), floatArrayOf(1f, 0.55f, 0.15f))
        // k = size to pixels, the biggest a point may get, board units to metres; right at the eye a cloud fades, so it never blinds
        const val VERT = "uniform mat4 m; uniform vec3 k; attribute vec4 p; attribute vec4 c; varying vec4 v; void main(){ gl_Position=m*vec4(p.xyz,1.0); float w=max(gl_Position.w,0.0001); gl_PointSize=clamp(p.w*k.x/w,1.5,k.y); v=vec4(c.rgb,c.a*smoothstep(0.02,0.13,w/k.z)); }"
        // smoke: thin right around the eye and thicker further on, so from inside the cloud you see the ships ahead fly into it
        const val SMOKE_V = "uniform mat4 m; uniform vec3 k; attribute vec4 p; attribute vec4 c; varying vec4 v; void main(){ gl_Position=m*vec4(p.xyz,1.0); float w=max(gl_Position.w,0.0001); float d=w/k.z; gl_PointSize=clamp(p.w*k.x/w,1.5,k.y); v=vec4(c.rgb,c.a*smoothstep(0.012,0.05,d)*(0.24+0.76*smoothstep(0.12,0.60,d))); }"
        const val SMOKE = "precision mediump float; varying vec4 v; void main(){ vec2 q=gl_PointCoord*2.0-1.0; float d=dot(q,q); if(d>1.0) discard; float puff=0.80+0.20*sin(q.x*5.0+v.r*9.0)*cos(q.y*6.0+v.g*7.0); float a=v.a*(1.0-d)*puff; gl_FragColor=vec4(v.rgb*(0.80-0.30*q.y)*a,a); }"
        // a turning bit of paper: its width and its light change as it tumbles
        const val PAPER = "precision mediump float; varying vec4 v; void main(){ vec2 q=abs(gl_PointCoord*2.0-1.0); if(q.x>0.25+0.75*v.a||q.y>0.7) discard; gl_FragColor=vec4(v.rgb*(0.45+0.6*v.a),1.0); }"
        const val SPARK = "precision mediump float; varying vec4 v; void main(){ vec2 q=gl_PointCoord*2.0-1.0; float d=dot(q,q); if(d>1.0) discard; float g=(1.0-d); g*=g; gl_FragColor=vec4((v.rgb*g+vec3(0.7)*pow(g,6.0))*v.a,1.0); }"
    }
}
