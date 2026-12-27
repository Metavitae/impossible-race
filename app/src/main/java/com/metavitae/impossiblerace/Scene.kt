package com.metavitae.impossiblerace

import android.opengl.GLES20
import android.opengl.Matrix
import com.metavitae.impossiblerace.engine.Climate
import com.metavitae.impossiblerace.engine.Cosmos
import com.metavitae.impossiblerace.engine.Item
import com.metavitae.impossiblerace.engine.Terrain
import com.metavitae.impossiblerace.engine.Race
import com.metavitae.impossiblerace.engine.Track
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Colours for floors, ships and items (r, g, b). Lower floors are dimmer so depth reads at a glance. */
object Palette {
    val floors = arrayOf(floatArrayOf(0.62f, 0.38f, 1.0f), floatArrayOf(0.20f, 0.86f, 1.0f), floatArrayOf(1.0f, 0.72f, 0.28f))
    val floorBright = floatArrayOf(0.55f, 0.80f, 1.0f)
    val player = floatArrayOf(1.0f, 0.32f, 0.62f)
    val ghost = floatArrayOf(0.72f, 0.90f, 1.0f)
    private val itemCache = Item.values().map { itemColor(it) }.toTypedArray()
    /** The item's colour (cached: called many times a frame). */
    fun item(k: Item): FloatArray = itemCache[k.ordinal]
    private fun itemColor(k: Item): FloatArray = when (k) {
        Item.WARP -> floatArrayOf(0.55f, 0.75f, 1f)
        Item.SHIELD -> floatArrayOf(0.35f, 0.55f, 1f)
        Item.GRIP -> floatArrayOf(0.25f, 1f, 0.5f)
        Item.SLOW_GHOST -> floatArrayOf(0.8f, 0.85f, 1f)
        Item.SLICK -> floatArrayOf(0.7f, 0.3f, 0.95f)
        Item.ICE -> floatArrayOf(0.6f, 0.95f, 1f)
        Item.GLUE -> floatArrayOf(0.75f, 1f, 0.2f)
        Item.METEOR -> floatArrayOf(1f, 0.55f, 0.2f)
        Item.ROCKET -> floatArrayOf(1f, 0.32f, 0.1f)
    }
    fun argb(c: FloatArray, a: Float = 1f): Int =
        ((a * 255).toInt() shl 24) or ((c[0] * 255).toInt() shl 16) or ((c[1] * 255).toInt() shl 8) or (c[2] * 255).toInt()
}

/** A vertex list: x, y, z, v (across a ribbon, -1..1), a (alpha). */
class Mesh(val mode: Int, data: FloatArray, n: Int = data.size) {
    var count = n / 5; private set
    /** Refilled while racing: sent fresh each time. All others stay on the chip. */
    var changes = false; private set
    var buf: FloatBuffer = alloc(maxOf(n, 5)).apply { put(data, 0, n); position(0) }; private set
    private fun alloc(n: Int) = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    /** Refill (used for the meshes made every frame: trails, sparks, speed lines; no new memory once big enough). */
    fun set(data: FloatArray, n: Int): Mesh {
        changes = true
        if (buf.capacity() < n) buf = alloc(n * 3 / 2 + 64)
        buf.clear(); buf.put(data, 0, n); buf.position(0); count = n / 5; return this
    }
}

/** Builds ribbons (glowing lines with a soft edge) as triangle strips. Plain float storage: nothing boxed. */
class Strip {
    private var d = FloatArray(512); private var n = 0
    private var started = false
    private var lx = 0f; private var ly = 0f; private var lz = 0f; private var lv = 0f
    private var pending = false
    fun reset(): Strip { n = 0; started = false; pending = false; return this }
    /** Start a new separate line (joined to the last one by invisible triangles). */
    fun begin() { pending = started }
    /** One point of the current line: centre, width direction, width, brightness. */
    fun pt(x: Float, y: Float, z: Float, sx: Float, sy: Float, sz: Float, w: Float, a: Float) {
        val h = w / 2
        if (pending) { add(lx, ly, lz, lv, 0f); add(x + sx * h, y + sy * h, z + sz * h, -1f, 0f); pending = false }
        add(x + sx * h, y + sy * h, z + sz * h, -1f, a)
        add(x - sx * h, y - sy * h, z - sz * h, 1f, a)
        lx = x - sx * h; ly = y - sy * h; lz = z - sz * h; lv = 1f
        started = true
    }
    /** A two-point line. */
    fun seg(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, sx: Float, sy: Float, sz: Float, w: Float, a0: Float = 1f, a1: Float = 1f) {
        begin(); pt(x0, y0, z0, sx, sy, sz, w, a0); pt(x1, y1, z1, sx, sy, sz, w, a1)
    }
    /** pts: x,y,z; side: the width direction at each point. */
    fun ribbon(pts: List<FloatArray>, side: List<FloatArray>, w: Float, alpha: (Int) -> Float = { 1f }) {
        if (pts.size < 2) return
        begin()
        for (i in pts.indices) { val p = pts[i]; val q = side[i]; pt(p[0], p[1], p[2], q[0], q[1], q[2], w, alpha(i)) }
    }
    private fun add(x: Float, y: Float, z: Float, v: Float, a: Float) {
        if (n + 5 > d.size) d = d.copyOf(d.size * 2)
        d[n] = x; d[n + 1] = y; d[n + 2] = z; d[n + 3] = v; d[n + 4] = a; n += 5
    }
    fun mesh() = Mesh(GLES20.GL_TRIANGLE_STRIP, d, n)
    /** Into a mesh that is reused every frame. */
    fun into(m: Mesh) = m.set(d, n)
    val empty get() = n == 0
}

/** Everything drawn in board units; `model` turns board units into the world (or the space view). */
class Scene(val track: Track, ctx: android.content.Context) {
    /** One strip and one mesh reused for everything made every frame (no garbage, no new buffers). */
    private val METEOR_C = floatArrayOf(1f, 0.45f, 0.1f); private val METEOR_TRAIL_C = floatArrayOf(1f, 0.5f, 0.15f)
    private val fs = Strip(); private val fm = Mesh(GLES20.GL_TRIANGLE_STRIP, FloatArray(5))
    private var lineProg = 0; private var starProg = 0
    private val toon = Toon(); private val toys = HashMap<String, Toy>()
    private val roads = arrayOfNulls<Road>(3)
    private val floorFill = arrayOfNulls<Mesh>(3)
    private val floorEdgeGlow = arrayOfNulls<Mesh>(3); private val floorEdgeCore = arrayOfNulls<Mesh>(3)
    private val railGlow = arrayOfNulls<Mesh>(3); private val railCore = arrayOfNulls<Mesh>(3)
    private val surface = arrayOfNulls<Mesh>(3); private val dividers = arrayOfNulls<Mesh>(3)
    private var portalGlow: Mesh? = null; private var portalCore: Mesh? = null
    private var startLine: Mesh? = null; private var jumpMarks: Mesh? = null
    private var stars: Mesh? = null
    /** A spiral between two floors, drawn on its own so it can glow like the floor you are on. */
    private class Link(val from: Int, val to: Int) {
        val road = Road()
        val glowS = Strip(); val coreS = Strip(); val surfS = Strip()
        var glow: Mesh? = null; var core: Mesh? = null; var surf: Mesh? = null
        fun done() { glow = glowS.mesh(); core = coreS.mesh(); surf = surfS.mesh() }
    }
    private val links = ArrayList<Link>()
    private var ground: Mesh? = null; private var outline: Mesh? = null
    /** Ships are drawn this much bigger than their model, so they read on a big track and from across the room. */
    private val shipScale = 1.05f   // (1.35 on the three wide lanes)
    /** How brightly each floor glows: the floor your ship is on at full glow, the others dimmed, fading over ~0.3 s. */
    private val floorGlow = FloatArray(3) { 1f }; private var glowT = -1f
    private val DIM = 0.28f
    /** 0..1: the bright-light look (outdoors): a dark see-through glass under each floor and dark halos behind the rails,
     *  so the glow keeps its contrast against a sunny camera picture. Set by RaceView from the camera's brightness. */
    @Volatile var sun = 0f
    /** 0..1: the eclipse right now (floors go dark, only the rails keep their glow). */
    @Volatile var eclipse = 0f
    /** The Sun's colour for its signature twists (pull arrows, ring glow). */
    var sunColor = floatArrayOf(1f, 0.78f, 0.25f)
    /** Chase view: the ghost fades when it sits between the camera and your ship. */
    private var chaseFade = false
    private var lastRace: Race? = null

    // ---------- feel: sparks and speed lines ----------
    private class Burst(val c: FloatArray, val p: FloatArray, var life: Float) // p: x, y, z, vx, vy, vz per spark
    private val bursts = ArrayList<Burst>(); private var partT = -1f
    /** Smoke at the start, fireworks at the finish. */
    val party = Party(track)
    /** The public: a drive-in cinema of parked ships, and its giant screen. */
    val driveIn = DriveIn(track, ctx.applicationContext)
    /** The arch over the line, its lights and the checkered flags. */
    val gate = Gate(track)
    /** Sparks flying out from a spot (board units), with a little gravity. */
    @Synchronized fun burst(x: Float, y: Float, z: Float, n: Int, speed: Float, c: FloatArray) {
        if (bursts.size > 24) bursts.removeAt(0)
        val r = java.util.Random(); val p = FloatArray(n * 6)
        for (i in 0 until n) {
            val a = r.nextFloat() * 2 * PI.toFloat(); val up = 0.3f + r.nextFloat(); val sp = speed * (0.4f + r.nextFloat())
            p[i * 6] = x; p[i * 6 + 1] = y; p[i * 6 + 2] = z
            p[i * 6 + 3] = cos(a) * sp; p[i * 6 + 4] = up * sp * 0.8f; p[i * 6 + 5] = sin(a) * sp
        }
        bursts.add(Burst(c, p, 0.55f))
    }
    @Synchronized private fun drawBursts(m: FloatArray, vp: FloatArray, t: Float) {
        val dt = if (partT < 0) 0f else (t - partT).coerceIn(0f, 0.05f); if (!frozenTrails) partT = t
        val it = bursts.iterator()
        while (it.hasNext()) {
            val b = it.next()
            if (!frozenTrails) { b.life -= dt; for (i in 0 until b.p.size / 6) { b.p[i * 6] += b.p[i * 6 + 3] * dt; b.p[i * 6 + 1] += b.p[i * 6 + 4] * dt; b.p[i * 6 + 2] += b.p[i * 6 + 5] * dt; b.p[i * 6 + 4] -= 0.9f * dt } }
            if (b.life <= 0f) { it.remove(); continue }
            val st = fs.reset()
            for (i in 0 until b.p.size / 6) {
                val x = b.p[i * 6]; val y = b.p[i * 6 + 1]; val z = b.p[i * 6 + 2]
                val vx = b.p[i * 6 + 3] * 0.05f; val vy = b.p[i * 6 + 4] * 0.05f; val vz = b.p[i * 6 + 5] * 0.05f
                st.seg(x - vx, y - vy, z - vz, x, y, z, 0f, 1f, 0f, 0.003f)
            }
            lines(st.into(fm), m, vp, b.c, (b.life / 0.55f).coerceIn(0f, 1f), 1.2f)
        }
    }

    private val lineAngles = FloatArray(56) { java.util.Random(11L + it).nextFloat() * 2 * PI.toFloat() }
    private val linePhase = FloatArray(56) { java.util.Random(91L + it).nextFloat() }
    private val ident = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    /** Streaks rushing out from the middle of the screen (screen space), `k` 0..1 how strong. */
    fun drawSpeedLines(k: Float, t: Float, aspect: Float) {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glEnable(GLES20.GL_BLEND)
        val st = fs.reset(); val n = (16 + 40 * k).toInt().coerceAtMost(56)
        for (i in 0 until n) {
            val a = lineAngles[i]; val ph = (t * (0.9f + 1.6f * k) + linePhase[i]) % 1f
            val r0 = 0.35f + ph * 1.2f; val len = 0.06f + 0.30f * k * ph
            val dx = cos(a); val dy = sin(a) * aspect
            val l = sqrt(dx * dx + dy * dy); val ux = dx / l; val uy = dy / l
            st.seg(ux * r0, uy * r0, 0f, ux * (r0 + len), uy * (r0 + len), 0f, -uy, ux, 0f, 0.008f, 0f, ph)
        }
        lines(st.into(fm), ident, ident, floatArrayOf(0.85f, 0.92f, 1f), (0.35f + 0.6f * k).coerceAtMost(0.95f), 1.3f)
    }

    private fun updateGlow(race: Race?, t: Float) {
        val dt = if (glowT < 0) 1f else (t - glowT).coerceIn(0f, 0.1f); glowT = t
        var here = -1
        if (race != null) {
            // the floor nearest the ship's height (on a spiral, the one it is closest to)
            val y = track.pose(race.s, race.off)[1] - race.low(); var best = 9f
            if (track.hillAt(race.s) != null) here = track.floorAt(race.s) else   // on a hill: still its own floor
            for (f in 0 until track.floors()) { val d = kotlin.math.abs(track.floorY[f] - y); if (d < best) { best = d; here = f } }
        }
        val k = (dt * 7f).coerceAtMost(1f)
        for (f in 0 until track.floors()) { val want = if (here < 0 || f == here) 1f else DIM; floorGlow[f] += (want - floorGlow[f]) * k }
    }
    private val trail = ArrayList<FloatArray>(); private val ghostTrail = ArrayList<FloatArray>()
    private val rivalTrails = Array(5) { ArrayList<FloatArray>() }
    private val mvp = FloatArray(16)

    fun init() {
        lM = -1; sM = -1; links.clear(); rings.clear(); jumpWedges.clear(); portals.clear()
        lineProg = Gl.program(
            "uniform mat4 m; uniform mat4 wm; attribute vec3 p; attribute vec2 va; varying vec2 w; varying vec3 wp; void main(){ w=va; wp=(wm*vec4(p,1.0)).xyz; gl_Position=m*vec4(p,1.0); }",
            "precision mediump float; uniform vec4 c; uniform float sharp; uniform vec4 gc; varying vec2 w; varying vec3 wp; void main(){ float f=1.0; if(gc.w>0.0){ f=smoothstep(gc.w, gc.w*0.45, length(wp-gc.xyz)); if(f<=0.0) discard; } float a=pow(max(0.0,1.0-abs(w.x)),sharp)*w.y*c.a*f; gl_FragColor=vec4(c.rgb*a,a); }")
        starProg = Gl.program(
            "uniform mat4 m; attribute vec3 p; attribute vec2 va; varying float b; void main(){ b=va.y; gl_Position=m*vec4(p,1.0); gl_PointSize=1.0+va.x*2.5; }",
            "precision mediump float; varying float b; void main(){ gl_FragColor=vec4(vec3(0.75,0.82,1.0)*b,b); }")
        build()
        initSolids()
    }

    private fun side(th: Float) = floatArrayOf(-sin(th), 0f, cos(th))

    private fun build() {
        for (f in 0 until track.floors()) {
            val b = track.floorBounds(f); val y = track.floorY[f] - 0.004f
            floorFill[f] = roundRectFill(b, y, 0.05f)
            val ring = roundRect(b, y, 0.05f)
            val up = ring.indices.map { i -> val a = ring[i]; val c = ring[(i + 1) % ring.size]; val dx = c[0] - a[0]; val dz = c[2] - a[2]; val l = sqrt(dx * dx + dz * dz).coerceAtLeast(1e-5f); floatArrayOf(-dz / l, 0f, dx / l) }
            floorEdgeGlow[f] = Strip().apply { ribbon(ring + ring[0], up + up[0], 0.045f) }.mesh()
            floorEdgeCore[f] = Strip().apply { ribbon(ring + ring[0], up + up[0], 0.006f) }.mesh()
        }
        for (f in 0 until 3) roads[f] = Road()
        val glow = Array(3) { Strip() }; val core = Array(3) { Strip() }; val surf = Array(3) { Strip() }; val div = Array(3) { Strip() }
        for (g in track.segments) {
            if (g.air()) continue
            val f = track.drawFloorAt((g.s0 + g.s1) / 2)
            val pts = track.points(g.s0, g.s1, 2)
            // a spiral between floors gets its own meshes: it glows as bright as the floors it joins
            val link = g.kind == Track.Kind.SPIRAL
            val i = track.segments.indexOf(g)
            val lk = if (link) Link(track.segments.getOrNull(i - 1)?.floor?.coerceAtLeast(0) ?: 0, track.segments.getOrNull(i + 1)?.floor?.coerceAtLeast(0) ?: 0) else null
            val gS = lk?.glowS ?: glow[f]; val cS = lk?.coreS ?: core[f]; val sS = lk?.surfS ?: surf[f]
            for (sgn in floatArrayOf(-1f, 1f)) {
                val rail = pts.map { p -> val s = side(p[3]); floatArrayOf(p[0] + s[0] * Track.HALF_W * sgn, p[1], p[2] + s[2] * Track.HALF_W * sgn) }
                val sides = pts.map { side(it[3]) }
                gS.ribbon(rail, sides, 0.035f); cS.ribbon(rail, sides, 0.005f)
            }
            sS.ribbon(pts.map { floatArrayOf(it[0], it[1], it[2]) }, pts.map { side(it[3]) }, Track.HALF_W * 2)
            (lk?.road ?: roads[f]!!).add(pts, Track.HALF_W, Track.LANE_W)
            if (lk != null) { lk.done(); lk.road.done(); links.add(lk); continue }
            // dashed lane dividers
            for (sgn in floatArrayOf(-1f, 0f, 1f)) {
                var i = 0
                while (i + 3 < pts.size) {
                    val dash = pts.subList(i, i + 4)
                    div[f].ribbon(dash.map { p -> val s = side(p[3]); floatArrayOf(p[0] + s[0] * Track.LANE_W * sgn, p[1], p[2] + s[2] * Track.LANE_W * sgn) }, dash.map { side(it[3]) }, 0.003f)
                    i += 8
                }
            }
        }
        for (r in roads) r?.done()
        for (f in 0 until 3) { railGlow[f] = glow[f].mesh(); railCore[f] = core[f].mesh(); surface[f] = surf[f].mesh(); dividers[f] = div[f].mesh() }

        // portal rings: where the lap goes in and where it comes out (standing up, across the track; along the lap since Dec 26)
        val pg = Strip(); val pc = Strip()
        // (a loop track runs straight back into its start: no portal)
        for (s in if (track.closed) floatArrayOf() else floatArrayOf(track.portalIn(), track.portalOut())) {
            val p = track.pose(s, 0f); val th = p[3]; val n = side(th); val r = Track.HALF_W + 0.012f
            val ring = (0..40).map { i -> val a = (i / 40f) * 2 * PI.toFloat(); floatArrayOf(p[0] + n[0] * r * cos(a), p[1] + r * 0.9f + r * sin(a), p[2] + n[2] * r * cos(a)) }
            val fwd = (0..40).map { floatArrayOf(cos(th), 0f, sin(th)) }
            pg.ribbon(ring, fwd, 0.05f); pc.ribbon(ring, fwd, 0.008f)
        }
        portalGlow = pg.mesh(); portalCore = pc.mesh()

        // start and finish line
        val sl = Strip()
        run {
            val p = track.pose(0.04f, 0f); val n = side(p[3]); val fw = floatArrayOf(cos(p[3]), 0f, sin(p[3]))
            sl.ribbon(listOf(floatArrayOf(p[0] - n[0] * Track.HALF_W, p[1], p[2] - n[2] * Track.HALF_W), floatArrayOf(p[0] + n[0] * Track.HALF_W, p[1], p[2] + n[2] * Track.HALF_W)), listOf(fw, fw), 0.012f)
        }
        startLine = sl.mesh()

        // ramps: as many chevrons as the step the ramp needs (1, 2 or 3), and a dotted flight line
        val jm = Strip()
        for (jg in track.segments.filter { it.air() }) {
            val n = if (jg.kind == Track.Kind.ORBIT) jg.need.coerceIn(1, 3) else 0   // a ramp asks for no step (founder, Dec 23)
            for (k in 0 until n) {
                val p = track.pose(jg.s0 - 0.10f + k * 0.03f, 0f); val nn = side(p[3]); val fw = floatArrayOf(cos(p[3]), 0f, sin(p[3]))
                val w = Track.HALF_W * 0.8f
                val l = floatArrayOf(p[0] + nn[0] * w - fw[0] * 0.02f, p[1] + 0.002f, p[2] + nn[2] * w - fw[2] * 0.02f)
                val tip = floatArrayOf(p[0], p[1] + 0.002f, p[2])
                val r = floatArrayOf(p[0] - nn[0] * w - fw[0] * 0.02f, p[1] + 0.002f, p[2] - nn[2] * w - fw[2] * 0.02f)
                jm.ribbon(listOf(l, tip, r), listOf(fw, fw, fw), 0.010f)
            }
            val fl = track.points(jg.s0, jg.s1, 1)
            var i = 0
            while (i + 2 < fl.size) { val d = fl.subList(i, i + 3); jm.ribbon(d.map { floatArrayOf(it[0], it[1], it[2]) }, d.map { side(it[3]) }, 0.004f); i += 6 }
        }
        jumpMarks = jm.mesh()

        // the ground for the space view: a faint grid that fades out, so you can feel how high the floors float
        val gr = Strip(); val cx = track.sizeX / 2f; val R = kotlin.math.max(track.sizeX, 1f) * 2.2f
        var gx = -R
        while (gx <= R) {
            val pts = (0..24).map { k -> val gz = -R + 2 * R * k / 24f; floatArrayOf(cx + gx, 0f, track.width / 2 + gz) }
            gr.ribbon(pts, pts.map { floatArrayOf(1f, 0f, 0f) }, 0.004f) { k -> val gz = -R + 2 * R * k / 24f; (1f - sqrt(gx * gx + gz * gz) / R).coerceIn(0f, 1f) }
            val pz = (0..24).map { k -> val gz = -R + 2 * R * k / 24f; floatArrayOf(cx + gz, 0f, track.width / 2 + gx) }
            gr.ribbon(pz, pz.map { floatArrayOf(0f, 0f, 1f) }, 0.004f) { k -> val gz = -R + 2 * R * k / 24f; (1f - sqrt(gx * gx + gz * gz) / R).coerceIn(0f, 1f) }
            gx += 0.25f * Track.GROW
        }
        ground = gr.mesh()

        // the board outline shown while aiming (AR): where the track will go
        val ol = Strip(); val X = track.sizeX
        val corners = listOf(floatArrayOf(0f, 0.002f, 0f), floatArrayOf(X, 0.002f, 0f), floatArrayOf(X, 0.002f, track.width), floatArrayOf(0f, 0.002f, track.width))
        for (k in 0 until 4) {
            val a0 = corners[k]; val b0 = corners[(k + 1) % 4]
            val dx = b0[0] - a0[0]; val dz = b0[2] - a0[2]; val l = sqrt(dx * dx + dz * dz)
            val sd = floatArrayOf(-dz / l, 0f, dx / l)
            ol.ribbon(listOf(a0, b0), listOf(sd, sd), 0.012f)
        }
        // an arrow in the middle: the way the race starts
        run { val W2 = track.width / 2; val m0 = floatArrayOf(X / 2 - 0.12f, 0.002f, W2); val m1 = floatArrayOf(X / 2 + 0.12f, 0.002f, W2); val sd = floatArrayOf(0f, 0f, 1f); ol.ribbon(listOf(m0, m1), listOf(sd, sd), 0.012f)
            ol.ribbon(listOf(floatArrayOf(X / 2 + 0.05f, 0.002f, W2 - 0.06f), m1, floatArrayOf(X / 2 + 0.05f, 0.002f, W2 + 0.06f)), listOf(floatArrayOf(1f, 0f, 0f), floatArrayOf(1f, 0f, 0f), floatArrayOf(1f, 0f, 0f)), 0.012f) }
        outline = ol.mesh()

        // stars for the space view
        val rnd = java.util.Random(7); val st = FloatArray(600 * 5)
        for (k in 0 until 600) {
            val u = rnd.nextFloat() * 2 - 1; val a = rnd.nextFloat() * 2 * PI.toFloat(); val r = sqrt(1 - u * u) * 6f
            st[k * 5] = 0.5f + r * cos(a); st[k * 5 + 1] = u * 6f; st[k * 5 + 2] = 0.5f + r * sin(a)
            st[k * 5 + 3] = rnd.nextFloat(); st[k * 5 + 4] = 0.3f + rnd.nextFloat() * 0.7f
        }
        stars = Mesh(GLES20.GL_POINTS, st)
    }

    private fun roundRect(b: FloatArray, y: Float, r: Float): List<FloatArray> {
        val out = ArrayList<FloatArray>()
        val cs = arrayOf(floatArrayOf(b[2] - r, b[3] - r, 0f), floatArrayOf(b[0] + r, b[3] - r, 90f), floatArrayOf(b[0] + r, b[1] + r, 180f), floatArrayOf(b[2] - r, b[1] + r, 270f))
        for (c in cs) for (k in 0..6) { val a = Math.toRadians((c[2] + k * 15).toDouble()); out.add(floatArrayOf(c[0] + r * cos(a).toFloat(), y, c[1] + r * sin(a).toFloat())) }
        return out
    }

    private fun roundRectFill(b: FloatArray, y: Float, r: Float): Mesh {
        val ring = roundRect(b, y, r); val d = ArrayList<Float>()
        val cx = (b[0] + b[2]) / 2; val cz = (b[1] + b[3]) / 2
        fun v(x: Float, z: Float) { d.add(x); d.add(y); d.add(z); d.add(0f); d.add(1f) }
        v(cx, cz); for (p in ring) v(p[0], p[2]); v(ring[0][0], ring[0][2])
        return Mesh(GLES20.GL_TRIANGLE_FAN, d.toFloatArray())
    }

    // ---------- drawing ----------
    private var lM = -1; private var lC = -1; private var lSharp = -1; private var lP = -1; private var lVa = -1
    private var sM = -1; private var sMv = -1; private var sC = -1; private var sEm = -1; private var sA = -1; private var sP = -1; private var sN = -1
    /** On a track with hills, from close by: the road you are on hides what lies behind it (its own far side too). Not for the gunsight rings. */
    private var hillDepth = false; private var overAll = false
    private fun lines(m: Mesh?, model: FloatArray, vp: FloatArray, c: FloatArray, a: Float, sharp: Float, additive: Boolean = true) {
        if (m == null || m.count == 0) return
        if (!hillDepth || overAll) { drawLines(m, model, vp, c, a, sharp, additive); return }
        GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDepthMask(false)
        drawLines(m, model, vp, c, a, sharp, additive)
        GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_DEPTH_TEST)
    }
    /** The shape of the road you are on goes into the picture's depth first, a touch further away so that its own paint lies on top. */
    private val sunkM = FloatArray(16)
    private fun roadDepth(m: FloatArray, vp: FloatArray) {
        GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDepthMask(true); GLES20.glColorMask(false, false, false, false)
        GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL); GLES20.glPolygonOffset(2f, 8f)
        val on = 0.5f * (1f + DIM); Matrix.translateM(sunkM, 0, m, 0, 0f, -0.0025f, 0f)   // under the paint: on a bending hill the two do not match exactly, and the lane lines came out chopped
        for (f in 0 until track.floors()) if (floorGlow[f] > on) roads[f]?.solidShape { drawLines(it, sunkM, vp, SHELL, 1f, 0.02f, false) }
        for (lk in links) if (maxOf(floorGlow[lk.from], floorGlow[lk.to]) > on) lk.road.solidShape { drawLines(it, sunkM, vp, SHELL, 1f, 0.02f, false) }
        GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL); GLES20.glColorMask(true, true, true, true); GLES20.glDisable(GLES20.GL_DEPTH_TEST)
    }
    private fun drawLines(m: Mesh?, model: FloatArray, vp: FloatArray, c: FloatArray, a: Float, sharp: Float, additive: Boolean) {
        if (m == null || m.count == 0) return
        GLES20.glUseProgram(lineProg)
        if (lM < 0) { lM = toon.where(lineProg, "m"); lC = toon.where(lineProg, "c"); lSharp = toon.where(lineProg, "sharp")
            lP = toon.whereIn(lineProg, "p"); lVa = toon.whereIn(lineProg, "va") }
        if (additive) GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE) else GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        Matrix.multiplyMM(mvp, 0, vp, 0, model, 0)
        GLES20.glUniformMatrix4fv(lM, 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(toon.where(lineProg, "wm"), 1, false, model, 0)
        GLES20.glUniform4f(toon.where(lineProg, "gc"), globe[0], globe[1], globe[2], globe[3])
        val fa0 = if (mode == 2) a * 0.14f else a
        GLES20.glUniform4f(lC, c[0], c[1], c[2], fa0)
        GLES20.glUniform1f(lSharp, sharp)
        val pa = lP; val va = lVa
        if (m.changes) {
            m.buf.position(0); GLES20.glVertexAttribPointer(pa, 3, GLES20.GL_FLOAT, false, 20, m.buf)
            m.buf.position(3); GLES20.glVertexAttribPointer(va, 2, GLES20.GL_FLOAT, false, 20, m.buf)
        } else { toon.store.on(m.buf); GLES20.glVertexAttribPointer(pa, 3, GLES20.GL_FLOAT, false, 20, 0); GLES20.glVertexAttribPointer(va, 2, GLES20.GL_FLOAT, false, 20, 12); toon.store.off() }
        GLES20.glEnableVertexAttribArray(pa); GLES20.glEnableVertexAttribArray(va)
        GLES20.glDrawArrays(m.mode, 0, m.count)
        GLES20.glDisableVertexAttribArray(pa); GLES20.glDisableVertexAttribArray(va)
    }

    fun drawStars(vp: FloatArray) {
        val m = stars ?: return
        GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
        GLES20.glUseProgram(starProg)
        val id = FloatArray(16); Matrix.setIdentityM(id, 0); Matrix.multiplyMM(mvp, 0, vp, 0, id, 0)
        GLES20.glUniformMatrix4fv(toon.where(starProg, "m"), 1, false, mvp, 0)
        val pa = toon.whereIn(starProg, "p"); val va = toon.whereIn(starProg, "va")
        if (m.changes) {
            m.buf.position(0); GLES20.glVertexAttribPointer(pa, 3, GLES20.GL_FLOAT, false, 20, m.buf)
            m.buf.position(3); GLES20.glVertexAttribPointer(va, 2, GLES20.GL_FLOAT, false, 20, m.buf)
        } else { toon.store.on(m.buf); GLES20.glVertexAttribPointer(pa, 3, GLES20.GL_FLOAT, false, 20, 0); GLES20.glVertexAttribPointer(va, 2, GLES20.GL_FLOAT, false, 20, 12); toon.store.off() }
        GLES20.glEnableVertexAttribArray(pa); GLES20.glEnableVertexAttribArray(va)
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, m.count)
        GLES20.glDisableVertexAttribArray(pa); GLES20.glDisableVertexAttribArray(va)
    }

    // ---------- solid 3D objects ----------
    private val solids = HashMap<String, Solid>()
    private val jumpWedges = ArrayList<Solid>(); private val portals = ArrayList<Solid>()
    /** Asteroid field rocks: s, side offset, height above the track, size, start angle, spin speed, model 0..3, drift phase. */
    private val asteroids = ArrayList<FloatArray>()
    private val mv = FloatArray(16); private val objModel = FloatArray(16)
    private var viewM = FloatArray(16)
    var trianglesDrawn = 0; private set
    /** True while drawing the small window: trails are drawn but not moved on (they belong to the main view). */
    private var frozenTrails = false

    private fun initSolids() {
        party.fresh(); driveIn.fresh(); gate.fresh()
        solidProg = Gl.program(
            "uniform mat4 m; uniform mat4 mv; uniform mat4 wm; attribute vec3 p; attribute vec3 n; varying vec3 vn; varying vec3 wp; void main(){ vn=(mv*vec4(n,0.0)).xyz; wp=(wm*vec4(p,1.0)).xyz; gl_Position=m*vec4(p,1.0); }",
            "precision mediump float; uniform vec4 gc; varying vec3 wp; uniform vec3 c; uniform vec3 em; uniform float a; varying vec3 vn; void main(){ if(gc.w>0.0 && length(wp-gc.xyz)>gc.w*0.92) discard; vec3 N=normalize(vn); float l=abs(dot(N,normalize(vec3(0.3,0.8,0.5)))); float rim=pow(1.0-abs(N.z),2.0); vec3 col=c*(0.30+0.70*l)+em*(0.35+1.3*rim); gl_FragColor=vec4(col*a,a); }")
        for (k in -1 until 5) { val sm = Models.shipModel(k); val key = if (k < 0) "ship" else "rival$k"; solids[key] = sm.hull; solids[key + "_glow"] = sm.glow; engines[key] = sm.engines }
        solids["moon"] = Models.moon(); solids["halo"] = Models.halo()
        solids["flame"] = Models.flame(); solids["crystal"] = Models.crystal(); solids["ball"] = Models.ball()
        solids["ring"] = Models.ring(); solids["hourglass"] = Models.hourglass(); solids["cube"] = Models.cube(); solids["rocket"] = Models.rocket()
        solids["warp"] = Models.warp(); solids["shield"] = Models.shield(); solids["tyre"] = Models.tyre(); solids["crate"] = Models.crate()
        solids["drop"] = Models.drop(); solids["goo"] = Models.goo(); solids["meteor"] = Models.meteor(); solids["meteorBig"] = Models.meteor(2.6f, 0.013f)
        solids["slick"] = Models.slick(); solids["icePatch"] = Models.icePatch(); solids["glue"] = Models.glue(); solids["meteorRock"] = Models.meteorRock()
        for (jg in track.segments.filter { it.air() }) jumpWedges.add(Models.wedge(track.pose(jg.s0 - 0.002f, 0f), 0.05f, Track.HALF_W, 0.010f))
        toon.init(); wrecks.init(); toys.clear()
        toys["rocket"] = Toys.rocket(); toys["shield"] = Toys.shield(); toys["warp"] = Toys.warp(); toys["tyre"] = Toys.tyre(); toys["hourglass"] = Toys.hourglass()
        toys["drop"] = Toys.oilCan(); toys["crystal"] = Toys.ice(); toys["goo"] = Toys.glue(); toys["meteor"] = Toys.meteor(); toys["oil"] = Toys.oil(); toys["tail"] = Toys.fireTail()
        for (k in 0 until 4) toys["ast$k"] = Toys.asteroid(k)
        val r = Track.HALF_W + 0.012f
        if (!track.closed) { portals.add(Models.portal(track.pose(track.portalIn(), 0f), r)); portals.add(Models.portal(track.pose(track.portalOut(), 0f), r)) }
        jumpToys = jumpWedges.map { Toys.of(it, floatArrayOf(1f, 0.70f, 0.12f)) }; portalToys = portals.map { Toys.of(it, floatArrayOf(0.72f, 0.36f, 1f), 0.5f) }
        // the asteroid field (scenery: rocks drift beside and above the track, never in the lanes)
        for (k in 0 until 4) solids["ast$k"] = Models.meteor(1.1f + k * 1.7f, 0.010f)
        asteroids.clear()
        if (track.fieldS0 >= 0) {
            val rnd = java.util.Random(track.seed * 31L + 7L)
            val n = ((track.fieldS1 - track.fieldS0) * 55f).toInt().coerceIn(14, 70)
            repeat(n) {
                val s = track.fieldS0 + rnd.nextFloat() * (track.fieldS1 - track.fieldS0)
                val above = rnd.nextFloat() < 0.35f
                val off = if (above) (rnd.nextFloat() - 0.5f) * 2f * Track.HALF_W else (if (rnd.nextBoolean()) 1f else -1f) * (Track.HALF_W + 0.025f + rnd.nextFloat() * 0.16f)
                val up = if (above) 0.045f + rnd.nextFloat() * 0.035f else -0.02f + rnd.nextFloat() * 0.07f
                asteroids.add(floatArrayOf(s, off, up, 0.4f + rnd.nextFloat() * 1.1f, rnd.nextFloat() * 360f, 20f + rnd.nextFloat() * 70f, rnd.nextInt(4).toFloat(), rnd.nextFloat() * 6.28f))
            }
        }
    }
    private var solidProg = 0
    private var jumpToys: List<Toy> = emptyList(); private var portalToys: List<Toy> = emptyList()
    // ---------- real surfaces (founder, Nov 23: Moons and meteorites as real as the planets and Suns) ----------
    // NASA's Moon map (LRO, public domain, svs.gsfc.nasa.gov CGI Moon Kit) wrapped on the Moons; its grey version, tinted, on the rocks
    private var texProg = 0; private var moonTex = 0; private var rockTex = 0
    /** Give the two surface pictures (drawing thread; after init). They are freed here. */
    fun surfaces(moon: android.graphics.Bitmap?, rock: android.graphics.Bitmap?) {
        fun up(b: android.graphics.Bitmap?): Int { if (b == null) return 0
            val id = IntArray(1); GLES20.glGenTextures(1, id, 0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            android.opengl.GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0); b.recycle(); return id[0] }
        moonTex = up(moon); rockTex = up(rock)
        texProg = Gl.program(
            "uniform mat4 m; uniform mat4 mv; uniform mat4 wm; attribute vec3 p; attribute vec3 n; varying vec3 vn; varying vec3 op; varying vec3 wp; varying vec3 vt; varying vec3 vb; void main(){ vec3 d=normalize(p); vn=(mv*vec4(n,0.0)).xyz; vt=(mv*vec4(normalize(vec3(-d.z,0.0,d.x+0.0001)),0.0)).xyz; vb=(mv*vec4(normalize(d*d.y-vec3(0.0,1.0001,0.0)),0.0)).xyz; op=p; wp=(wm*vec4(p,1.0)).xyz; gl_Position=m*vec4(p,1.0); }",
            // relief: the picture's light and dark tilt the light a little, so craters look carved, not printed (px = one step on the picture)
            """
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            uniform sampler2D tx; uniform vec3 tint; uniform vec3 em; uniform vec4 gc; uniform vec3 px; varying vec3 vn; varying vec3 op; varying vec3 wp; varying vec3 vt; varying vec3 vb;
            void main(){ if(gc.w>0.0 && length(wp-gc.xyz)>gc.w*0.92) discard;
              vec3 d=normalize(op); vec2 uv=vec2(atan(d.z,d.x)*0.15915+0.5, 0.5-asin(clamp(d.y,-1.0,1.0))*0.31831);
              vec3 tc=texture2D(tx,uv).rgb*tint;
              float hu=texture2D(tx,uv+vec2(px.x,0.0)).g-texture2D(tx,uv-vec2(px.x,0.0)).g; float hv=texture2D(tx,uv+vec2(0.0,px.y)).g-texture2D(tx,uv-vec2(0.0,px.y)).g;
              float pole=1.0-smoothstep(0.90,0.99,abs(d.y));
              vec3 N=normalize(normalize(vn)-px.z*pole*(hu*normalize(vt)+hv*normalize(vb)));
              float l=max(dot(N,normalize(vec3(0.45,0.75,0.5))),0.0); float rim=pow(1.0-abs(N.z),2.0);
              gl_FragColor=vec4(tc*(0.14+1.05*l)+em*(0.15+1.2*rim),1.0); }""")
    }
    /** A solid with a real surface picture; falls back to the plain look when the picture is missing. */
    private fun textured(sd: Solid?, model: FloatArray, vp: FloatArray, tex: Int, tint: FloatArray, em: FloatArray, plainC: FloatArray, plainEm: FloatArray) {
        if (sd == null) return
        if (tex == 0 || texProg == 0) { solid(sd, model, vp, plainC, plainEm); return }
        GLES20.glUseProgram(texProg)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDisable(GLES20.GL_BLEND); GLES20.glDepthMask(true)
        Matrix.multiplyMM(mvp, 0, vp, 0, model, 0); Matrix.multiplyMM(mv, 0, viewM, 0, model, 0)
        GLES20.glUniformMatrix4fv(toon.where(texProg, "m"), 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(toon.where(texProg, "mv"), 1, false, mv, 0)
        GLES20.glUniformMatrix4fv(toon.where(texProg, "wm"), 1, false, model, 0)
        GLES20.glUniform4f(toon.where(texProg, "gc"), globe[0], globe[1], globe[2], globe[3])
        GLES20.glUniform3f(toon.where(texProg, "tint"), tint[0], tint[1], tint[2])
        GLES20.glUniform3f(toon.where(texProg, "em"), em[0], em[1], em[2])
        if (tex == moonTex) GLES20.glUniform3f(toon.where(texProg, "px"), 1.5f / 1024f, 1.5f / 512f, 2.2f) else GLES20.glUniform3f(toon.where(texProg, "px"), 1.5f / 512f, 1.5f / 256f, 1.8f)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex); GLES20.glUniform1i(toon.where(texProg, "tx"), 0)
        val pa = toon.whereIn(texProg, "p"); val na = toon.whereIn(texProg, "n")
        toon.store.on(sd.buf); GLES20.glVertexAttribPointer(pa, 3, GLES20.GL_FLOAT, false, 24, 0); GLES20.glVertexAttribPointer(na, 3, GLES20.GL_FLOAT, false, 24, 12); toon.store.off()
        GLES20.glEnableVertexAttribArray(pa); GLES20.glEnableVertexAttribArray(na)
        GLES20.glDrawArrays(sd.mode, 0, sd.count)
        GLES20.glDisableVertexAttribArray(pa); GLES20.glDisableVertexAttribArray(na)
        GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glEnable(GLES20.GL_BLEND)
        trianglesDrawn += sd.triangles
    }
    // ---------- the ship designs on the hulls (founder ruling: our sketches as textures) ----------
    // Dec 23 2026, the new look: each ship is a solid body carved from its new drawing (art/ship_bodies.py), painted with it.
    private val skinTex = HashMap<String, Int>(); private val bodies = HashMap<String, ShipBody>()
    /** Give each ship its body and picture (drawing thread; after init), key = "ship" / "rival0".."rival4". Pictures are freed here. */
    fun shipBodies(meshes: Map<String, ByteArray?>, sizes: Map<String, String?>, pics: Map<String, android.graphics.Bitmap?>) {
        bodies.clear(); skinTex.clear()
        for ((key, b) in pics) { val by = meshes[key]; if (b == null || by == null) continue
            val id = IntArray(1); GLES20.glGenTextures(1, id, 0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            android.opengl.GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0); GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D); b.recycle()
            skinTex[key] = id[0]; val sz = sizes[key]?.trim()?.split(" ")?.mapNotNull { it.toFloatOrNull() }; bodies[key] = ShipBody.read(by, sz?.getOrNull(0) ?: 0.02f, sz?.getOrNull(1) ?: 0.05f); engines[key] = Nozzles.AT[key] ?: DEFAULT_ENGINE }
    }
    private val MOON_T = floatArrayOf(1.05f, 1.05f, 1.08f); private val ROCK_T = floatArrayOf(0.62f, 0.52f, 0.44f); private val NO_EM = floatArrayOf(0.03f, 0.03f, 0.04f)

    /** Total triangles of the solid models (for the frame-rate report). */
    fun modelTriangles(): Int = solids.values.sumOf { it.triangles } + jumpWedges.sumOf { it.triangles } + portals.sumOf { it.triangles }

    /** 1st person only: where the pilot's eye is (board units), so a pickup right in front never covers the track. */
    var eye: FloatArray? = null

    /** Draw one solid. `ghost` = see-through glow (no depth writing). */
    private fun solid(sd: Solid?, model: FloatArray, vp: FloatArray, c: FloatArray, em: FloatArray, a: Float = 1f, ghost: Boolean = false) {
        if (sd == null) return
        GLES20.glUseProgram(solidProg)
        if (sM < 0) { sM = toon.where(solidProg, "m"); sMv = toon.where(solidProg, "mv"); sC = toon.where(solidProg, "c")
            sEm = toon.where(solidProg, "em"); sA = toon.where(solidProg, "a"); sP = toon.whereIn(solidProg, "p"); sN = toon.whereIn(solidProg, "n") }
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        if (ghost) { GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE); GLES20.glDepthMask(false) }
        else { GLES20.glDisable(GLES20.GL_BLEND); GLES20.glDepthMask(true) }
        Matrix.multiplyMM(mvp, 0, vp, 0, model, 0); Matrix.multiplyMM(mv, 0, viewM, 0, model, 0)
        GLES20.glUniformMatrix4fv(sM, 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(sMv, 1, false, mv, 0)
        GLES20.glUniformMatrix4fv(toon.where(solidProg, "wm"), 1, false, model, 0)
        GLES20.glUniform4f(toon.where(solidProg, "gc"), globe[0], globe[1], globe[2], globe[3])
        GLES20.glUniform3f(sC, c[0], c[1], c[2])
        GLES20.glUniform3f(sEm, em[0], em[1], em[2])
        GLES20.glUniform1f(sA, a)
        val pa = sP; val na = sN
        toon.store.on(sd.buf); GLES20.glVertexAttribPointer(pa, 3, GLES20.GL_FLOAT, false, 24, 0); GLES20.glVertexAttribPointer(na, 3, GLES20.GL_FLOAT, false, 24, 12); toon.store.off()
        GLES20.glEnableVertexAttribArray(pa); GLES20.glEnableVertexAttribArray(na)
        GLES20.glDrawArrays(sd.mode, 0, sd.count)
        GLES20.glDisableVertexAttribArray(pa); GLES20.glDisableVertexAttribArray(na)
        GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glEnable(GLES20.GL_BLEND)
        trianglesDrawn += sd.triangles
    }

    /** Place an object: board model, then position, turn around the up axis (degrees), tilt, size. */
    private fun drawMoons(m: FloatArray, vp: FloatArray, t: Float) {
            // the Moons of the Moon passes: a cratered grey ball, slowly turning, with a faint ring of its gravity
        for (mg in track.segments) if (mg.kind == Track.Kind.ORBIT) {
            textured(solids["moon"], place(m, mg.mx, mg.my, mg.mz, t * 6f, 8f, mg.mr), vp, moonTex, MOON_T, NO_EM, MOON, MOON_EM)
            val pulse = 0.75f + 0.25f * sin(t * 1.8f)
            solid(solids["halo"], place(m, mg.mx, mg.my, mg.mz, 0f, 0f, mg.mr * 1.9f / 0.011f), vp, dim(MOON_HALO, 0.02f), dim(MOON_HALO, 0.16f * pulse), 1f, true)
        }
    }
    /** The asteroid field: tumbling, slowly drifting rocks to fly through (nothing to hit). */
    private fun drawAsteroids(m: FloatArray, vp: FloatArray, t: Float) {
        for (a in asteroids) {
            val q = track.pose(a[0], a[1])
            val y = q[1] + a[2] + 0.004f * sin(t * 0.7f + a[7])
            val x = q[0] + 0.003f * cos(t * 0.5f + a[7]); val z = q[2] + 0.003f * sin(t * 0.6f + a[7] * 1.3f)
            // 1st person: a rock right in front of the pilot's eye shrinks away (Dec 22: one filled half the screen)
            val near = eye?.let { e -> val dx = x - e[0]; val dy = y - e[1]; val dz = z - e[2]; ((kotlin.math.sqrt(dx * dx + dy * dy + dz * dz) - 0.05f) / 0.10f).coerceIn(0f, 1f) } ?: 1f
            if (near < 0.02f) continue
            toon.toy(toys["ast${a[6].toInt()}"], place(m, x, y, z, a[4] + t * a[5], a[4] * 0.5f + t * a[5] * 0.6f, a[3] * near), viewM, vp, globe)
        }
    }
    private val MOON = floatArrayOf(0.46f, 0.47f, 0.52f); private val MOON_EM = floatArrayOf(0.10f, 0.10f, 0.13f); private val MOON_HALO = floatArrayOf(0.55f, 0.7f, 1f)
    private val ROCK = floatArrayOf(0.30f, 0.24f, 0.20f); private val ROCK_EM = floatArrayOf(0.20f, 0.13f, 0.08f)

    private fun place(base: FloatArray, x: Float, y: Float, z: Float, yawDeg: Float = 0f, pitchDeg: Float = 0f, sx: Float = 1f, sy: Float = sx, sz: Float = sx): FloatArray {
        System.arraycopy(base, 0, objModel, 0, 16)
        Matrix.translateM(objModel, 0, x, y, z)
        if (yawDeg != 0f) Matrix.rotateM(objModel, 0, yawDeg, 0f, 1f, 0f)
        if (pitchDeg != 0f) Matrix.rotateM(objModel, 0, pitchDeg, 0f, 0f, 1f)
        if (sx != 1f || sy != 1f || sz != 1f) Matrix.scaleM(objModel, 0, sx, sy, sz)
        return objModel
    }

    private fun dim(c: FloatArray, k: Float) = floatArrayOf(c[0] * k, c[1] * k, c[2] * k)
    // ---------- damage you can see (founder, Nov 12; grown Dec 23: burns, bought parts, loose and lost pieces, blown apart) ----------
    private val wrecks = Wrecks(toon); private val crashes = ArrayList<Crash>()
    /** What each ship looked like a moment ago (0..4 the others, 5 the player's), to notice a hit or the end. */
    private class Seen { val dm = FloatArray(4); var hitAt = -9f; var hit = 0; var out = true; var at: FloatArray? = null; var key = "ship"; var lv = IntArray(4) }
    private val seen = Array(6) { Seen() }; private var seenRace: Race? = null
    private val CHIP = floatArrayOf(1f, 0.72f, 0.35f)
    fun shipWrecks(files: Map<String, ByteArray?>, sizes: Map<String, String?>, wait: Boolean = false) = wrecks.load(files, sizes, wait)
    /** Before the ships are drawn: who was just hit, who just blew apart. */
    private fun watchDamage(race: Race, t: Float) {
        if (seenRace !== race) { seenRace = race; crashes.clear(); for (s in seen) { s.dm.fill(0f); s.hitAt = -9f; s.out = true; s.at = null } }
        for (i in 0..5) { val rv = if (i < 5) race.rivals.getOrNull(i) ?: continue else null
            val s = seen[i]; val d = rv?.dmg ?: race.dmg; val out = rv?.out ?: race.out; var most = 0.02f; var sum = 0f
            if (!out) for (k in 0..3) { val up = d[k] - s.dm[k]; sum += up; if (up > most) { most = up; s.hit = k; s.hitAt = t } }
            if (!out && s.hitAt == t && sum > 0.02f) { val q = track.pose(rv?.s ?: race.s, rv?.off ?: race.off); burst(q[0], q[1] + 0.012f, q[2], 12, 0.20f, CHIP) }
            val at = s.at
            if (out && !s.out && at != null && wrecks.has(s.key)) { if (crashes.size > 5) crashes.removeAt(0); crashes.add(Crash(s.key, at, s.lv.clone(), s.dm.clone(), t, i)) }
            if (!out || s.out) System.arraycopy(d, 0, s.dm, 0, 4)
            s.out = out }
    }
    private fun drawCrashes(m: FloatArray, vp: FloatArray, t: Float, hidePlayer: Boolean) {
        val it = crashes.iterator()
        while (it.hasNext()) { val c = it.next(); if (hidePlayer && c.slot == 5) continue   // from the pilot's seat it would fill the screen
            if (wrecks.crash(c, bodies[c.key], skinTex[c.key] ?: 0, m, viewM, vp, globe, t) && !frozenTrails) it.remove() }
    }
    /** The ground's pull this race (set by the race view each frame): how high leaps float. */
    @Volatile var gravity = 1f
    /** The photo stop (founder, Nov 12): one ship parked by the viewer, big. k = -1 the player's ship, else the rival's ship shape. */
    fun drawParked(m: FloatArray, vp: FloatArray, k: Int, c: FloatArray, x: Float, y: Float, z: Float, yaw: Float, sc: Float, t: Float) {
        val key = if (k < 0) "ship" else "rival$k"
        val body = place(m, x, y, z, yaw, 0f, sc)
        val hull = floatArrayOf(0.62f + 0.25f * c[0], 0.62f + 0.25f * c[1], 0.62f + 0.25f * c[2])
        val b = bodies[key]; val tex = skinTex[key]; val rc = lastRace
        if (b != null && tex != null) {   // as it is in the race right now: its parts, its burns, what it has lost
            val own = rc != null && k + 1 == rc.me; val rv = if (own) null else rc?.rivals?.firstOrNull { it.ship == k }
            wrecks.ship(key, b, tex, body, viewM, vp, globe, FloatArray(4), rv?.dmg ?: (if (own) rc?.dmg else null) ?: NO_DM, rv?.look() ?: (if (own) rc?.parts else null) ?: NO_LV, t, 9f, 0, false, false); return }
        solid(solids[key], body.clone(), vp, hull, dim(c, 0.14f))
        solid(solids[key + "_glow"], body.clone(), vp, dim(c, 0.4f), dim(c, 0.75f + 0.25f * sin(t * 3f)))
    }

    /** Corner marker before the board is set: a spinning crystal over the first tap. */
    fun drawMarker(model: FloatArray, view: FloatArray, vp: FloatArray, t: Float, c: FloatArray) {
        viewM = view; GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT)
        solid(solids["crystal"], place(model, 0f, 0.03f + 0.005f * sin(t * 4f), 0f, t * 120f, 0f, 1.6f), vp, dim(c, 0.6f), c)
    }

    /** The aiming ring where the + lands: lies flat on the surface (metres: the ring model is about 2.7 cm wide, drawn 3x). */
    fun drawReticle(model: FloatArray, view: FloatArray, vp: FloatArray, t: Float, c: FloatArray) {
        viewM = view; GLES20.glEnable(GLES20.GL_BLEND)
        val pulse = 3f + 0.3f * sin(t * 5f)
        solid(solids["ring"], place(model, 0f, 0.002f, 0f, t * 40f, 0f, pulse, 0.3f, pulse), vp, dim(c, 0.5f), c, 1f, true)
    }

    /**
     * Draw the whole race. `rise` 0..1 grows the floors up from the table when the board is first set.
     */
    /** The ground grid (space view only), drawn before the race. */
    fun drawGround(model: FloatArray, view: FloatArray, vp: FloatArray) {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glEnable(GLES20.GL_BLEND)
        lines(ground, model, vp, floatArrayOf(0.30f, 0.45f, 0.9f), 0.35f, 1.5f)
    }

    /** Where the track will go, while aiming (AR). */
    fun drawOutline(model: FloatArray, vp: FloatArray, c: FloatArray) {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glEnable(GLES20.GL_BLEND)
        lines(outline, model, vp, c, 0.9f, 1.2f)
    }

    /** The radar globe this pass is clipped to: centre (world) and radius; radius 0 = no clip. */
    val globe = FloatArray(4)
    /** 0 = everything; 1 = only what belongs in space (Moons, asteroids); 2 = a faint outline of the whole track (spectators). */
    var mode = 0
    /** Only the Moons and the asteroids (always visible: they belong in space). */
    fun drawSpace(model: FloatArray, view: FloatArray, vp: FloatArray, t: Float) {
        viewM = view
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glEnable(GLES20.GL_BLEND); GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT)
        val m = FloatArray(16); System.arraycopy(model, 0, m, 0, 16)
        drawMoons(m, vp, t); drawAsteroids(m, vp, t)
    }
    /** The faint whole-track outline for spectators (no clip). */
    fun drawOutline(model: FloatArray, vp: FloatArray) {
        val m = FloatArray(16); System.arraycopy(model, 0, m, 0, 16)
        mode = 2; globe[3] = 0f
        for (f in 0 until track.floors()) { val c = Palette.floors[f]; lines(railCore[f], m, vp, c, 0.8f, 1f); lines(railGlow[f], m, vp, c, 0.5f, 2.2f) }
        for (lk in links) { val c = Palette.floors[maxOf(lk.from, lk.to)]; lines(lk.core, m, vp, c, 0.8f, 1f) }
        lines(jumpMarks, m, vp, floatArrayOf(1f, 0.85f, 0.35f), 0.6f, 1f)
        mode = 0
    }
    /** The glass shell of a radar globe (drawn after its pass): centre and radius in the model's units. */
    fun drawShell(model: FloatArray, vp: FloatArray, x: Float, y: Float, z: Float, r: Float, t: Float) {
        val m = FloatArray(16); System.arraycopy(model, 0, m, 0, 16)
        val g3 = globe[3]; globe[3] = 0f
        val sh = 0.75f + 0.25f * sin(t * 2.2f + x * 7f)
        solid(solids["ball"], place(m, x, y, z, t * 20f, 0f, r / 0.011f), vp, dim(SHELL, 0.01f), dim(SHELL, 0.10f * sh), 1f, true)
        globe[3] = g3
    }
    private val SHELL = floatArrayOf(0.45f, 0.75f, 1f)

    /** Screen width / height, read back from the camera (vp = proj * view). */
    private fun aspectOf(vp: FloatArray, view: FloatArray): Float {
        val sx = sqrt(vp[0] * vp[0] + vp[4] * vp[4] + vp[8] * vp[8]); val sy = sqrt(vp[1] * vp[1] + vp[5] * vp[5] + vp[9] * vp[9])
        return if (sx > 1e-6f) (sy / sx).coerceIn(0.3f, 3.5f) else 1.7f
    }

    fun draw(model: FloatArray, view: FloatArray, vp: FloatArray, race: Race?, t: Float, rise: Float, hidePlayer: Boolean = false, pip: Boolean = false, beacon: Boolean = false, drift: Boolean = true, chase: Boolean = false) {
        chaseFade = chase
        frozenTrails = pip
        viewM = view; if (!frozenTrails) { trianglesDrawn = toon.triangles; toon.triangles = 0 }; toon.aspect = kotlin.math.abs(aspectOf(vp, view))
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glDisable(GLES20.GL_CULL_FACE); GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT)
        val m = FloatArray(16); System.arraycopy(model, 0, m, 0, 16)
        if (rise < 1f) { Matrix.scaleM(m, 0, 1f, rise.coerceAtLeast(0.01f), 1f) }
        val fa = rise.coerceIn(0f, 1f)
        if (!frozenTrails) updateGlow(race, t)
        hillDepth = race != null && fa >= 0.98f && (chase || hidePlayer) && track.hills.isNotEmpty()
        if (hillDepth) roadDepth(m, vp)
        try { drawAll(m, vp, race, t, fa, hidePlayer, beacon, chase) } finally { hillDepth = false }
    }
    private fun drawAll(m: FloatArray, vp: FloatArray, race: Race?, t: Float, fa: Float, hidePlayer: Boolean, beacon: Boolean, chase: Boolean) {
        // 1. the glowing, see-through floors and rails
        for (f in 0 until track.floors()) {
            val c = Palette.floors[f]; val g = floorGlow[f]
            // your floor at full glow (whatever its height), the others dimmed to a faint outline
            val u = ((g - DIM) / (1f - DIM)).coerceIn(0f, 1f); val b0 = fa * (Palette.floorBright[f] * DIM * (1f - u) + 1.0f * u)
            val b = b0 * (1f - 0.8f * eclipse)
            val sn = sun
            lines(floorFill[f], m, vp, floatArrayOf(c[0] * 0.10f * (1f - 0.7f * sn), c[1] * 0.10f * (1f - 0.7f * sn), c[2] * 0.14f * (1f - 0.7f * sn)), (0.30f + 0.32f * sn) * fa * (0.4f + 0.6f * g), 1f, false)
            if (sn > 0.02f) {
                // dark halos behind the glowing lines: in sunlight a glow added to a bright picture disappears, a dark rim does not
                lines(railGlow[f], m, vp, floatArrayOf(0f, 0f, 0f), 0.7f * sn * fa, 1.3f, false)
                lines(floorEdgeGlow[f], m, vp, floatArrayOf(0f, 0f, 0f), 0.55f * sn * fa, 1.3f, false)
            }
            lines(floorEdgeGlow[f], m, vp, c, 0.35f * b, 2.5f)
            lines(floorEdgeCore[f], m, vp, c, 0.9f * b, 1f)
            roads[f]?.draw({ me, col, al, sh, add -> lines(me, m, vp, col, al, sh, add) }, c, u, fa, eclipse)
            if (f == 0) lines(startLine, m, vp, floatArrayOf(1f, 1f, 1f), 0.9f * fa, 0.02f, false)
            // the spirals going up from this floor: solid when you are on either of the floors they join (or on the spiral itself)
            for (lk in links) if (minOf(lk.from, lk.to) == f) {
                val lg = maxOf(floorGlow[lk.from], floorGlow[lk.to]); val lu = ((lg - DIM) / (1f - DIM)).coerceIn(0f, 1f)
                lk.road.draw({ me, col, al, sh, add -> lines(me, m, vp, col, al, sh, add) }, Palette.floors[maxOf(lk.from, lk.to)], lu, fa, eclipse)
            }
        }
        if (race != null && fa >= 0.98f) drawTerrain(m, vp, race, t)
        lines(jumpMarks, m, vp, floatArrayOf(1f, 0.80f, 0.16f), 0.95f * fa, 0.02f, false)
        lines(portalGlow, m, vp, floatArrayOf(0.9f, 0.5f, 1f), 0.5f * fa, 2f)
        if (fa < 0.98f) return
        // 2. solid things: links, pickups, shots, hazards, rockets, ships
        for (wg in jumpToys) toon.toy(wg, m, viewM, vp, globe)
        drawMoons(m, vp, t)
        val pulse = 0.7f + 0.3f * sin(t * 3f)
        for (p in portalToys) toon.toy(p, m, viewM, vp, globe, floatArrayOf(1f, 0.85f, 1f, 0.35f * pulse))
        drawAsteroids(m, vp, t)
        if (race == null) return
        if (race.rivals.isNotEmpty()) { driveIn.draw(m, vp, t, !frozenTrails); gate.draw(m, vp, t, !frozenTrails) }
        drawThings(m, vp, race, t)
        if (aimOn) drawAim(m, vp, race, t)
        drawLandings(m, vp, race, t)
        lastRace = race
        if (!frozenTrails) watchDamage(race, t)
        race.ghost()?.let { g -> drawShip(m, vp, g[0], g[1], Palette.ghost, true, g[2] > 0, t, ghostTrail, null, g[4]) }
        for ((i, rv) in race.rivals.withIndex()) if (!rv.out) drawShip(m, vp, rv.s, rv.off, rv.color, false, rv.spinT > 0, t, rivalTrails[i % 5], null, rv.low(track), shipKey(rv.who()), rv.v, rv.dmg, rv.shieldT > 0, rv.look(), i)
        val mine = com.metavitae.impossiblerace.engine.Rival.colorOf(race.me)   // the colour of the ship this player chose
        if (!hidePlayer && !race.out) drawShip(m, vp, race.s, race.off, mine, false, race.spinT > 0, t, trail, race, race.low(), model = shipKey(race.me), dm = race.dmg, lv = race.parts, slot = 5, mine = chase) else if (!frozenTrails) trail.clear()
        drawCrashes(m, vp, t, hidePlayer)
        drawBursts(m, vp, t)
        if (!frozenTrails) party.step(race, t)
        party.draw(m, vp)
        // a bobbing marker over your ship, so it is easy to find on a big track
        // your ship stands out (founder: each player must find their own ship at a glance): a pulsing ring of light on the
        // track under it, a soft glow round it, and a bigger marker bobbing over it; on your own phone only you get these
        if (beacon && !hidePlayer && !race.out) {
            val q = track.pose(race.s, race.off); q[1] -= race.low()
            val pulse = 0.7f + 0.3f * sin(t * 5f)
            floorRing(m, vp, q, 0.024f + 0.004f * pulse, 0.005f, mine, 0.95f * pulse)
            floorRing(m, vp, q, 0.036f + 0.010f * pulse, 0.003f, mine, 0.45f * (1.2f - pulse))
            solid(solids["ball"], place(m, q[0], q[1] + 0.008f, q[2], 0f, 0f, 3.0f), vp, dim(mine, 0.03f), dim(mine, 0.30f * pulse), 1f, true)
            // a pillar of light straight up from your ship: found across the whole board at a glance
            solid(solids["ball"], place(m, q[0], q[1] + 0.07f, q[2], 0f, 0f, 0.35f, 6.5f, 0.35f), vp, dim(mine, 0.02f), dim(mine, 0.55f * pulse), 1f, true)
            val bob = 0.060f + 0.008f * sin(t * 4f)
            solid(solids["crystal"], place(m, q[0], q[1] + bob, q[2], t * 90f, 180f, 2.0f), vp, dim(mine, 0.5f), mine, 0.95f, true)
        }
    }

    /** Power-ups have their own shape; ammo shows the ammo itself inside a glowing crate frame. */
    private fun pickupShape(k: Item) = when (k) {
        Item.WARP -> "warp"; Item.SHIELD -> "shield"; Item.GRIP -> "tyre"; Item.SLOW_GHOST -> "hourglass"
        Item.ROCKET -> "rocket"; Item.SLICK -> "drop"; Item.ICE -> "crystal"; Item.GLUE -> "goo"; Item.METEOR -> "meteor"
    }

    private val DANGER = floatArrayOf(1f, 0.25f, 0.15f); private val ROCKET_FLAME = floatArrayOf(1f, 0.7f, 0.3f); private val BLAST_HOT = floatArrayOf(1f, 0.95f, 0.75f)
    private val circle = Array(20) { i -> val a = 2 * PI.toFloat() * i / 19; floatArrayOf(cos(a), sin(a)) }
    /** A glowing ring lying on the floor around a spot (pickup pads, danger rings). */
    /** Flat rings, made once per thickness and then only moved and stretched: building each of them every frame was a fifth of the drawing (POCO, Dec 25). */
    private val rings = HashMap<Int, Mesh>(); private val ringM = FloatArray(16)
    private fun floorRing(m: FloatArray, vp: FloatArray, q: FloatArray, r: Float, w: Float, c: FloatArray, a: Float) {
        if (r <= 0f) return
        val k = (w / r * 50f + 0.5f).toInt().coerceIn(1, 100)
        val ring = rings.getOrPut(k) { val st = Strip(); st.begin(); for (p in circle) st.pt(p[0], 0f, p[1], p[0], 0f, p[1], k / 50f, 1f); st.mesh()!! }
        Matrix.translateM(ringM, 0, m, 0, q[0], q[1] + 0.0015f, q[2]); Matrix.scaleM(ringM, 0, r, r, r)
        lines(ring, ringM, vp, c, a, 1.4f)
    }
    private val faceM = FloatArray(16)
    /** A ring that stands up and faces whoever looks, like a gunsight: at least `r` round the spot, never smaller on the screen than `min`
     *  (a part of its distance), drawn over everything. The flat rings all but vanished seen from behind the ship (0.83, on both phones). */
    private fun faceRing(m: FloatArray, vp: FloatArray, q: FloatArray, r: Float, min: Float, c: FloatArray, a: Float) {
        Matrix.multiplyMM(faceM, 0, viewM, 0, m, 0); val v = faceM
        val size = sqrt(v[0] * v[0] + v[4] * v[4] + v[8] * v[8]).coerceAtLeast(1e-6f); val x = q[0]; val y = q[1] + 0.014f; val z = q[2]
        val far = -(v[2] * x + v[6] * y + v[10] * z + v[14]) / size; if (far <= 0.01f) return   // behind the eye
        val big = maxOf(r, min * far); val w = (0.005f * far).coerceIn(0.0025f, 0.012f); val st = fs.reset(); st.begin()
        for (p in circle) { val sx = (v[0] * p[0] + v[1] * p[1]) / size; val sy = (v[4] * p[0] + v[5] * p[1]) / size; val sz = (v[8] * p[0] + v[9] * p[1]) / size
            st.pt(x + sx * big, y + sy * big, z + sz * big, sx, sy, sz, w, 1f) }
        val sm = st.into(fm); GLES20.glDisable(GLES20.GL_DEPTH_TEST); overAll = true; lines(sm, m, vp, c, a, 0.02f, false); lines(sm, m, vp, c, a * 0.6f, 1.2f); overAll = false; GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }
    private val tq = FloatArray(5)
    /** A flat line on the floor between two track spots (s, off), width w. */
    private fun floorSeg(st: Strip, s0: Float, o0: Float, s1: Float, o1: Float, w: Float, a0: Float = 1f, a1: Float = 1f, lift: Float = 0.0015f) {
        val p = track.pose(s0, o0); val q = track.pose(s1, o1)
        val dx = q[0] - p[0]; val dz = q[2] - p[2]; val l = sqrt(dx * dx + dz * dz).coerceAtLeast(1e-6f)
        st.seg(p[0], p[1] + lift, p[2], q[0], q[1] + lift, q[2], -dz / l, 0f, dx / l, w, a0, a1)
    }
    /** A band along the track from s0 to s1 at offset o, width w (glue pools, heat lanes, ice). */
    private fun band(st: Strip, s0: Float, s1: Float, o: Float, w: Float, a: Float, lift: Float = 0.0012f) {
        st.begin(); var s = s0; val step = 0.02f
        while (true) { val q = track.pose(s, o); st.pt(q[0], q[1] + lift, q[2], -sin(q[3]), 0f, cos(q[3]), w, a); if (s >= s1) break; s = minOf(s1, s + step) }
    }
    private val PULL_C = floatArrayOf(0.75f, 0.5f, 1f); private val RING_C = floatArrayOf(1f, 0.82f, 0.45f); private val ICE_C = floatArrayOf(0.6f, 0.92f, 1f); private val GLUE_C = floatArrayOf(0.4f, 1f, 0.3f)
    private val GUST_C = floatArrayOf(0.85f, 0.93f, 1f); private val HEAT_C = floatArrayOf(1f, 0.45f, 0.1f); private val FLARE_C = floatArrayOf(1f, 0.9f, 0.6f)
    /** What the Sun does to the whole track, drawn round your ship: the wind's streaks, the next push, the ships' lights in the dark. */
    private fun drawClimate(m: FloatArray, vp: FloatArray, race: Race, t: Float) {
        val c = race.climate; if (c < 0 || race.falling > 0) return
        if (c == Climate.WIND) {
            val k = Climate.tail(race.track, race.s, race.time); val d = Climate.side(race.track, race.s, race.time)
            val st = fs.reset(); val n = 12
            for (i in 0 until n) {
                val ph = (t * 0.9f + i * 0.377f) % 1f; val a = kotlin.math.sin(Math.PI * ph).toFloat()
                val s = race.s + 0.03f + (i * 0.618f % 1f) * 0.40f + (ph - 0.5f) * 0.16f * k
                val o = ((i * 0.37f % 1f) - 0.5f) * Track.HALF_W * 2f * (1f - 0.7f * kotlin.math.abs(d)) + (ph - 0.5f) * Track.HALF_W * 2.4f * d
                floorSeg(st, s - 0.022f * k, o - 0.022f * d, s + 0.022f * k, o + 0.022f * d, 0.0022f, 0f, a, 0.008f)
            }
            lines(st.into(fm), m, vp, GUST_C, 0.40f, 1.2f)
        }
        // the next push: arrows across the floor just ahead, only when it is about to come
        val dir = Climate.nextDir(c, race.track, race.s, race.time)
        if (dir != 0 && Climate.untilPush(c, race.time) < Climate.WARN) {
            val st = fs.reset(); var s = race.s + 0.06f
            while (s < race.s + 0.34f) {
                for (ln in 0 until Track.LANES) { val o = Track.laneOffset(ln); val a = 0.3f + 0.7f * (((t * 2.2f * dir + ln * 0.33f) % 1f + 1f) % 1f)
                    floorSeg(st, s - 0.012f, o - dir * 0.013f, s, o + dir * 0.013f, 0.0045f, a, a); floorSeg(st, s + 0.012f, o - dir * 0.013f, s, o + dir * 0.013f, 0.0045f, a, a) }
                s += 0.07f
            }
            lines(st.into(fm), m, vp, if (c == Climate.WIND) GUST_C else sunColor, 0.85f, 1.2f)
        }
        // the dark: every ship lights the road ahead of it, yours the furthest
        if (eclipse > 0.05f) {
            val st = fs.reset()
            fun lamp(s: Float, off: Float, len: Float, w: Float) { val n = 5; for (i in 0 until n) { val a = 1f - i / n.toFloat(); val b = 1f - (i + 1) / n.toFloat()
                for (side in intArrayOf(-1, 0, 1)) floorSeg(st, s + 0.02f + len * i / n, off + side * w * i / n, s + 0.02f + len * (i + 1) / n, off + side * w * (i + 1) / n, 0.007f + 0.004f * i, a * 0.5f, b * 0.5f) } }
            lamp(race.s, race.off, 0.32f, 0.045f)
            for (rv in race.rivals) if (!rv.out && rv.falling == 0) lamp(rv.s, rv.off, 0.10f, 0.014f)
            lines(st.into(fm), m, vp, LAMP_C, 0.8f * eclipse, 1.6f)
        }
    }
    private val LAMP_C = floatArrayOf(1f, 0.95f, 0.75f)
    /** The planet's twists on the track: every one has a sign you can read before it acts. */
    private fun drawTerrain(m: FloatArray, vp: FloatArray, race: Race, t: Float) {
        val ter = race.terrain
        drawClimate(m, vp, race, t)
        for (z in ter.zones) {
            when (z.kind) {
                Cosmos.Twist.PULL -> {
                    // chevrons across the floor, pointing the way it pulls, running that way
                    val c = if (z.signature) sunColor else PULL_C
                    val pd = race.pullDir(z); val st = fs.reset(); var s = z.s0 + 0.02f
                    while (s < z.s1 - 0.01f) {
                        for (ln in 0 until Track.LANES) {
                            val o = Track.laneOffset(ln); val k = ((ln * 0.33f + (t * 1.6f) * pd * 0.5f) % 1f + 1f) % 1f
                            val a = 0.35f + 0.65f * k
                            floorSeg(st, s - 0.010f, o - pd * 0.011f, s, o + pd * 0.011f, 0.004f, a, a)
                            floorSeg(st, s + 0.010f, o - pd * 0.011f, s, o + pd * 0.011f, 0.004f, a, a)
                        }
                        s += 0.055f
                    }
                    lines(st.into(fm), m, vp, c, 0.9f, 1.2f)
                }
                Cosmos.Twist.ICE -> {
                    val st = fs.reset(); band(st, z.s0, z.s1, 0f, 2 * Track.HALF_W, 1f)
                    lines(st.into(fm), m, vp, ICE_C, 0.22f, 0.4f, false)
                    val cr = fs.reset(); var s = z.s0 + 0.01f; var i = 0
                    while (s < z.s1) { val o = ((i * 37) % 7 - 3) * 0.018f; floorSeg(cr, s, o - 0.01f, s + 0.018f, o + 0.012f, 0.0025f, 0.2f, 1f); s += 0.025f; i++ }
                    lines(cr.into(fm), m, vp, ICE_C, 0.6f + 0.2f * sin(t * 3f), 1.2f)
                }
                Cosmos.Twist.GLUE -> {
                    val o = Track.laneOffset(z.lane); val pl = 0.8f + 0.2f * sin(t * 2.5f + z.s0 * 5f)
                    val st = fs.reset(); band(st, z.s0, z.s1, o, Track.LANE_W * 0.95f, 1f)
                    lines(st.into(fm), m, vp, GLUE_C, 0.30f * pl, 0.5f)
                    val ed = fs.reset(); band(ed, z.s0, z.s1, o + Track.LANE_W * 0.45f, 0.004f, 1f); band(ed, z.s0, z.s1, o - Track.LANE_W * 0.45f, 0.004f, 1f)
                    lines(ed.into(fm), m, vp, GLUE_C, 0.8f * pl, 1.2f)
                    // slow bubbles
                    var s = z.s0 + 0.02f; var i = 0
                    while (s < z.s1 - 0.01f) { val q = track.pose(s, o + ((i % 3) - 1) * 0.012f); val bb = ((t * 0.7f + i * 0.37f) % 1f)
                        solid(solids["ball"], place(m, q[0], q[1] + 0.002f + bb * 0.006f, q[2], 0f, 0f, 0.35f + 0.25f * bb), vp, dim(GLUE_C, 0.05f), dim(GLUE_C, 0.5f * (1f - bb)), 1f, true); s += 0.04f; i++ }
                }
                Cosmos.Twist.GUST -> {
                    val g = Terrain.gustState(z, race.time)
                    val st = fs.reset(); floorSeg(st, z.s0, -Track.HALF_W, z.s0, Track.HALF_W, 0.006f)
                    lines(st.into(fm), m, vp, GUST_C, 0.25f + 0.5f * minOf(g, 1f), 1.4f)
                    if (g > 0f) {
                        // streaks blowing across, the way it pushes; faster and brighter when it blows
                        val sk = fs.reset(); val blow = g >= 2f; val n = if (blow) 7 else 4
                        for (i in 0 until n) {
                            val ph = ((t * (if (blow) 2.6f else 1.1f) + i / n.toFloat()) % 1f)
                            val o = z.dir * (-Track.HALF_W * 1.6f + ph * Track.HALF_W * 3.2f); val len = if (blow) 0.04f else 0.018f
                            val ds = (i - n / 2) * 0.012f
                            floorSeg(sk, z.s0 + ds, o - z.dir * len, z.s0 + ds, o, 0.003f, 0f, 1f, 0.01f)
                        }
                        lines(sk.into(fm), m, vp, GUST_C, if (blow) 1f else 0.5f * g + 0.2f, 1.2f)
                    }
                }
                Cosmos.Twist.HEAT -> {
                    val h = Terrain.heatState(z, race.time); val o = Track.laneOffset(z.lane)
                    val st = fs.reset(); band(st, z.s0, z.s1, o, Track.LANE_W * (if (h >= 2f) 1.1f else 0.9f), 1f)
                    val flick = 0.85f + 0.15f * sin(t * 30f)
                    if (h >= 2f) lines(st.into(fm), m, vp, FLARE_C, 0.9f * flick, 0.6f)
                    else lines(st.into(fm), m, vp, HEAT_C, (0.10f + 0.55f * h) * flick, 0.6f)
                    if (h >= 2f && !frozenTrails && (t * 20).toInt() % 3 == 0) { val q = track.pose(z.s0 + (z.s1 - z.s0) * ((t * 3f) % 1f), o); burst(q[0], q[1] + 0.004f, q[2], 3, 0.05f, FLARE_C) }
                }
                Cosmos.Twist.RINGS -> if (z.lane < 0) {
                    // the ring road: chevrons across the whole width, pointing and running the way the ring carries you
                    val c = RING_C; val st = fs.reset(); val ph = (t * 2.2f) % 1f
                    var s = z.s0 + 0.045f * ph
                    while (s < z.s1 - 0.005f) {
                        val k = 1f - ((s - z.s0) / (z.s1 - z.s0) - 0.5f).let { it * it } * 2f
                        for (ln in 0 until Track.LANES) { val o = Track.laneOffset(ln)
                            floorSeg(st, s - 0.012f, o - 0.012f, s, o, 0.0035f, k, k); floorSeg(st, s - 0.012f, o + 0.012f, s, o, 0.0035f, k, k) }
                        s += 0.045f
                    }
                    lines(st.into(fm), m, vp, c, 0.85f, 1.2f)
                    val ed = fs.reset(); band(ed, z.s0, z.s1, Track.HALF_W * 0.98f, 0.004f, 1f); band(ed, z.s0, z.s1, -Track.HALF_W * 0.98f, 0.004f, 1f)
                    lines(ed.into(fm), m, vp, c, 0.6f + 0.2f * sin(t * 4f), 1.2f)
                } else {
                    val q = track.pose(z.s0, Track.laneOffset(z.lane)); val yawR = Math.toDegrees(-q[3].toDouble()).toFloat()
                    val pl = 0.75f + 0.25f * sin(t * 5f)
                    val used = race.lapsDone == z.lastPass
                    val c = if (used) dim(sunColor, 0.35f) else sunColor
                    solid(solids["ring"], place(m, q[0], q[1] + 0.024f, q[2], yawR, 90f, 2.4f), vp, dim(c, 0.4f), dim(c, pl), 1f, true)
                    solid(solids["ring"], place(m, q[0], q[1] + 0.024f, q[2], yawR, 90f, 2.9f), vp, dim(c, 0.05f), dim(c, 0.25f * pl), 1f, true)
                    floorRing(m, vp, q, 0.016f, 0.003f, c, 0.5f * pl)
                }
                else -> Unit
            }
        }
    }

    /** The player's own race: show where the rocket or rock they carry would fly. */
    @Volatile var aimOn = false
    private var aim: List<FloatArray>? = null
    private val LOCKED = floatArrayOf(0.25f, 1f, 0.35f); private val SEEK = floatArrayOf(1f, 0.95f, 0.8f)   // green = fire now (red is for danger); pale while it finds nobody
    private val CLEARS = floatArrayOf(0.35f, 0.75f, 1f)
    private val AIM_DASH = 0.030f; private val AIM_GAP = 0.022f
    /** A thin line along the real flight, bends and bounces included; a ring where it ends; two rings on the ship it would hit now. */
    private fun drawAim(m: FloatArray, vp: FloatArray, race: Race, t: Float) {
        if (!frozenTrails) aim = race.aimLine()
        val l = aim ?: return; if (l.size < 2) return
        val hit = race.rivals.getOrNull(race.aimHit); val c = if (hit != null) LOCKED else SEEK
        // cut into thin dashes, all the same length on the road (founder, Dec 25)
        val st = fs.reset(); val w = l.map { track.pose(it[0], it[1]) }; val all = AIM_DASH + AIM_GAP; var gone = 0f; var open = false
        for (i in 1 until w.size) { val a = w[i - 1]; val b = w[i]; val dx = b[0] - a[0]; val dy = b[1] - a[1]; val dz = b[2] - a[2]; val n = sqrt(dx * dx + dy * dy + dz * dz); if (n < 1e-5f) continue
            val flat = sqrt(dx * dx + dz * dz).coerceAtLeast(1e-6f); val sx = -dz / flat; val sz = dx / flat; val glow = 1f - 0.35f * i / w.size
            fun put(d: Float) = st.pt(a[0] + dx * d / n, a[1] + dy * d / n + 0.003f, a[2] + dz * d / n, sx, 0f, sz, 0.005f, glow)
            var k = (gone / all).toInt()
            while (k * all < gone + n) { val from = k * all - gone; val to = from + AIM_DASH
                if (to > 0f) { if (from >= 0f || !open) { st.begin(); put(maxOf(from, 0f)); open = true }; put(minOf(to, n)) }
                if (to <= n) open = false
                k++ }
            gone += n }
        val sm = st.into(fm); lines(sm, m, vp, c, if (hit != null) 0.95f else 0.75f, 0.02f, false); lines(sm, m, vp, c, 0.6f, 1.2f)   // a solid core, and its glow (glow alone was too faint, 0.81)
        // blue rings: the perils this shot would clear; a thin white ring: the ship ahead it has seen, not yet the moment (founder, Dec 25)
        for (p in race.aimPerils) faceRing(m, vp, track.pose(p.s, p.off), 0.028f + 0.003f * sin(t * 9f), 0.032f, CLEARS, 0.95f)
        if (hit == null) race.rivals.getOrNull(race.aimNear)?.let { faceRing(m, vp, track.pose(it.s, it.off), 0.044f, 0.045f, SEEK, 0.8f) }
        if (hit != null) { val q = track.pose(hit.s, hit.off); val k = 0.5f + 0.5f * sin(t * 14f)
            faceRing(m, vp, q, 0.040f + 0.004f * k, 0.042f + 0.004f * k, LOCKED, 1f); faceRing(m, vp, q, 0.054f - 0.005f * k, 0.056f - 0.005f * k, LOCKED, 0.8f) }
        else if (race.aimPerils.isEmpty()) { val e = l.last(); floorRing(m, vp, track.pose(e[0], e[1]), 0.016f, 0.004f, c, 0.7f) }
    }
    private val ON_ME = floatArrayOf(1f, 0.16f, 0.12f)
    /** Ships in the air off a hill: a ring on the road where each comes down, closing in as it falls. Green rings on the ship I am about to
     *  come down on, red ones on my own when somebody is about to come down on me (founder's pick, Dec 26). */
    private fun drawLandings(m: FloatArray, vp: FloatArray, race: Race, t: Float) {
        for (w in -1 until race.rivals.size) {
            val rv = race.rivals.getOrNull(w); if (w >= 0 && rv == null || (rv?.out ?: race.out)) continue
            val f = rv?.flight ?: race.flight; if (!f.flying || f.used) continue
            val on = race.landsOn(w); val s = rv?.s ?: race.s; val left = race.dist(s, f.land).coerceIn(0f, 0.6f) / 0.6f
            val c = if (on == -1) ON_ME else if (w < 0) (if (on >= 0) LOCKED else SEEK) else rv!!.color
            floorRing(m, vp, track.pose(f.land, rv?.off ?: race.off), 0.020f + 0.040f * left, 0.005f, c, if (on == -1 || w < 0) 0.95f else 0.6f)
            if (on == -1 && !race.out || w < 0 && on >= 0 && aimOn) {
                val o = race.rivals.getOrNull(on); val q = track.pose(o?.s ?: race.s, o?.off ?: race.off); q[1] -= o?.low(track) ?: race.low(); val k = 0.5f + 0.5f * sin(t * 16f)
                faceRing(m, vp, q, 0.036f + 0.030f * left, 0.038f + 0.030f * left, c, 1f); faceRing(m, vp, q, 0.050f + 0.004f * k, 0.052f + 0.004f * k, c, 0.7f) }
        }
    }
    /** A meteor breaking apart: a puff, and eight chunks that fly out, tumble, fall and shrink away. k = 0 the crack .. 1 gone. */
    private fun pieces(m: FloatArray, vp: FloatArray, q: FloatArray, k: Float, seed: Float) {
        if (k >= 1f) return
        val y0 = q[1] + 0.012f; val puff = (1f - k * 2.5f).coerceAtLeast(0f)
        if (puff > 0f) solid(solids["ball"], place(m, q[0], y0, q[2], 0f, 0f, 1.5f + 9f * k), vp, dim(METEOR_C, 0.02f), dim(METEOR_C, 0.6f * puff), 1f, true)
        for (i in 0 until 8) {
            val a = seed + i * 2.4f; val far = (0.05f + 0.02f * (i % 3)) * kotlin.math.sqrt(k); val up = (0.030f + 0.010f * (i % 4)) * 4f * k * (1f - k)
            toon.toy(toys["meteor"], place(m, q[0] + cos(a) * far, y0 + up - 0.010f * k, q[2] + sin(a) * far, a * 57f + k * 500f, k * 400f, (0.55f - 0.05f * (i % 4)) * (1f - k * k)), viewM, vp, globe)
        }
    }
    private fun drawThings(m: FloatArray, vp: FloatArray, race: Race, t: Float) {
        for (p in race.pickups) {
            if (p.taken) continue
            val q = track.pose(p.s, Track.laneOffset(p.lane)); val c = Palette.item(p.kind)
            // pickups stay small so they never hide the track (founder): about 60% of their old size
            // 1st person: smaller and lower still, and it thins out as you reach it (founder's rule: never hide the track)
            val near = eye?.let { e -> val dx = q[0] - e[0]; val dy = q[1] - e[1]; val dz = q[2] - e[2]; ((kotlin.math.sqrt(dx * dx + dy * dy + dz * dz) - 0.06f) / 0.30f).coerceIn(0f, 1f) } ?: 1f
            val PK = if (eye == null) 0.5f else 0.24f + 0.18f * near
            val bob = (0.013f + 0.003f * sin(t * 3f + p.s * 10)) * (if (eye == null) 1f else 0.6f)
            val spin = t * 90f + p.s * 100
            val shape = pickupShape(p.kind)
            // a soft glow around it and a glowing pad on the floor under it, so pickups read from far away
            val pulse = 0.75f + 0.25f * sin(t * 4f + p.s * 7f)
            floorRing(m, vp, q, 0.013f, 0.003f, c, 0.5f * pulse)
            val tilt = when (shape) { "rocket" -> 35f; "warp" -> -8f; else -> 0f }
            // the thing itself, in its own colours, in a clear bubble; it fades out by shrinking, never by going see-through
            toon.toy(toys[shape], place(m, q[0], q[1] + bob, q[2], spin, tilt, 1.25f * PK), viewM, vp, globe)
            toon.bubble(solids["ball"], place(m, q[0], q[1] + bob, q[2], 0f, 0f, 2.35f * PK), viewM, vp, globe, c, (0.55f + 0.15f * pulse) * near)
        }
        for (b in race.pops.toTypedArray()) { val k = b[2] / Race.POP_T; val c = Palette.item(Item.values()[b[3].toInt()]); val q = track.pose(b[0], b[1])   // a peril shot off the road: a ring and a puff of its own colour
            floorRing(m, vp, q, 0.016f + 0.05f * kotlin.math.sqrt(k), 0.006f, c, 0.95f * (1f - k)); solid(solids["ball"], place(m, q[0], q[1] + 0.012f + 0.03f * k, q[2], 0f, 0f, 1.2f + 5f * k), vp, dim(c, 0.02f), dim(c, 0.7f * (1f - k)), 1f, true) }
        for (b in race.breaks.toTypedArray()) pieces(m, vp, track.pose(b[0], b[1]), b[2] / Race.BREAK_T, b[0] * 50f)
        // rocket blasts: a hot core and an orange shell that swell and fade in 0.6 s
        for (b in race.blasts.toTypedArray()) {
            val q = track.pose(b[0], b[1]); val k = (b[2] / Race.BLAST_T).coerceIn(0f, 1f); val fade = (1f - k) * (1f - k)
            solid(solids["ball"], place(m, q[0], q[1] + 0.01f, q[2], 0f, 0f, 1.5f + 5f * k), vp, dim(BLAST_HOT, 0.02f), dim(BLAST_HOT, 0.9f * fade), 1f, true)
            solid(solids["ball"], place(m, q[0], q[1] + 0.01f, q[2], k * 90f, 0f, 2.5f + 9f * k), vp, dim(ROCKET_FLAME, 0.02f), dim(ROCKET_FLAME, 0.5f * fade), 1f, true)
        }
        // ...and a ring on the road that opens as far as the blast reaches (the lanes beside it)
        for (b in race.blasts.toTypedArray()) { val k = (b[2] / Race.BLAST_T).coerceIn(0f, 1f)
            floorRing(m, vp, track.pose(b[0], b[1]), com.metavitae.impossiblerace.engine.Physics.SPLASH * (0.25f + 0.75f * kotlin.math.sqrt(k)), 0.006f, ROCKET_FLAME, 0.9f * (1f - k)) }
        for (th in race.things.toTypedArray()) {
            val q = track.pose(th.s, th.off); val c = Palette.item(th.kind); val yaw = Math.toDegrees(-(q[3] + (if (th.stopped) 0f else th.dir)).toDouble()).toFloat()
            val slope = Math.toDegrees(kotlin.math.atan(q[4].toDouble())).toFloat()
            if (th.isRocket()) q[1] += track.shotLift(th.s, th.travelled)   // over the top of a hill it flies straight on
            when {
                th.isRocket() -> {
                    toon.toy(toys["rocket"], place(m, q[0], q[1] + 0.008f, q[2], yaw, slope), viewM, vp, globe)
                    val fl = place(m, q[0], q[1] + 0.008f, q[2], yaw, slope); Matrix.translateM(fl, 0, -0.016f, 0f, 0f); Matrix.rotateM(fl, 0, 90f, 0f, 0f, 1f)
                    Matrix.scaleM(fl, 0, 0.9f, 0.05f + 0.015f * sin(t * 40f), 0.9f)
                    solid(solids["flame"], fl, vp, dim(ROCKET_FLAME, 0.5f), ROCKET_FLAME, 1f, true)
                    solid(solids["ball"], place(m, q[0], q[1] + 0.008f, q[2], 0f, 0f, 1.6f), vp, dim(c, 0.05f), dim(c, 0.35f), 1f, true)
                }
                th.stopped -> {
                    // space: a peril hangs in the lane at ship height as a shapeless blob — bobbing, slowly turning, wobbling
                    val ph = th.s * 37f + th.off * 90f
                    val y = q[1] + 0.012f + 0.0025f * sin(t * 1.6f + ph)
                    val w = 0.09f
                    // an active peril takes up room by its nature: glue a big sticky mass, slick a spreading oily blob, ice a frozen lump
                    val big = when (th.kind) { Item.GLUE -> 1.0f; Item.SLICK -> 0.95f; Item.ICE -> 0.88f; else -> 0.8f }
                    val sx = big * (1f + w * sin(t * 2.3f + ph)); val sy = big * (1f + w * sin(t * 1.7f + ph + 1.1f)); val sz = big * (1f + w * sin(t * 2.9f + ph + 2.3f))
                    val spin = yaw + th.s * 300f + t * 25f
                    val toy = when (th.kind) { Item.SLICK -> "oil"; Item.ICE -> "crystal"; Item.GLUE -> "goo"; else -> "meteor" }
                    toon.toy(toys[toy], place(m, q[0], y, q[2], spin, 12f * sin(t * 0.9f + ph), sx, sy, sz), viewM, vp, globe)
                    // a breathing ring on the road under it, so it reads from far off (danger red round a meteor)
                    val gc = if (th.kind == Item.METEOR) DANGER else c
                    floorRing(m, vp, q, 0.019f * big * (1f + 0.08f * sin(t * 5f + ph)), 0.004f, gc, 0.9f)
                }
                else -> {
                    val shape = pickupShape(th.kind)
                    toon.toy(toys[if (th.kind == Item.SLICK) "oil" else shape], place(m, q[0], q[1] + 0.008f, q[2], t * 400f, 0f, 0.7f), viewM, vp, globe)
                }
            }
        }
        // meteorites crossing: a warning line across the track that brightens as one comes, the rock and its trail
        for (cr in race.crossings) {
            val mt = race.meteor(cr)
            val p0 = track.pose(cr.s, 0f); val th = p0[3]; val nx = -sin(th); val nz = cos(th)
            val warn = if (mt == null) 0.15f else (0.3f + 0.7f * (1f - kotlin.math.abs(mt[0]) / com.metavitae.impossiblerace.engine.Physics.METEOR_START)).coerceIn(0.15f, 1f)
            val line = fs.reset()
            line.seg(p0[0] - nx * Track.HALF_W, p0[1] + 0.001f, p0[2] - nz * Track.HALF_W, p0[0] + nx * Track.HALF_W, p0[1] + 0.001f, p0[2] + nz * Track.HALF_W, cos(th), 0f, sin(th), 0.010f)
            lines(line.into(fm), m, vp, METEOR_C, 0.5f * warn, 1.5f)
            if (mt == null) { race.meteorEnd(cr)?.let { e -> pieces(m, vp, track.pose(cr.s, e[0]), e[1] / (com.metavitae.impossiblerace.engine.Physics.METEOR_PERIOD - com.metavitae.impossiblerace.engine.Physics.METEOR_CROSS_T), cr.s * 50f) }; continue }
            val off = mt[0]; val u = mt[1]
            val y = p0[1] + 0.012f + 0.03f * sin(PI.toFloat() * u) * 0.4f
            val x = p0[0] + nx * off; val z = p0[2] + nz * off
            // trail behind it
            val st = fs.reset(); st.begin()
            for (k in 0..8) { val o = off - cr.dir * k * 0.012f; st.pt(p0[0] + nx * o, y, p0[2] + nz * o, 0f, 1f, 0f, 0.012f, 1f - k / 9f) }
            lines(st.into(fm), m, vp, METEOR_TRAIL_C, 0.8f, 1.2f)
val yawM = Math.toDegrees(kotlin.math.atan2(-(nz * cr.dir).toDouble(), (nx * cr.dir).toDouble())).toFloat()
            toon.toy(toys["tail"], place(m, x, y, z, yawM, 0f, 1f, 0.85f + 0.12f * sin(t * 31f), 0.85f + 0.12f * sin(t * 27f)), viewM, vp, globe)
            toon.toy(toys["meteor"], place(m, x, y, z, t * 300f, t * 210f, 1.1f), viewM, vp, globe)
        }
    }

    private val inv = FloatArray(16); private val mvTmp = FloatArray(16)
    /** Chase view only: 1 = full ghost, down to 0.12 when the ghost sits on the line between the camera and your ship. */
    private fun ghostFade(m: FloatArray, g: FloatArray): Float {
        val r = lastRace ?: return 1f
        if (!chaseFade) return 1f
        Matrix.multiplyMM(mvTmp, 0, viewM, 0, m, 0)
        if (!Matrix.invertM(inv, 0, mvTmp, 0)) return 1f
        val ex = inv[12]; val ey = inv[13]; val ez = inv[14]          // the camera, in board units
        val p = track.pose(r.s, r.off); p[1] -= r.low()
        val dx = p[0] - ex; val dy = p[1] - ey; val dz = p[2] - ez
        val gx = g[0] - ex; val gy = g[1] - ey; val gz = g[2] - ez
        val ll = dx * dx + dy * dy + dz * dz; if (ll < 1e-6f) return 1f
        val k = (gx * dx + gy * dy + gz * dz) / ll                   // 0 = at the camera, 1 = at your ship
        if (k < -0.1f || k > 1.05f) return 1f
        val px = gx - k * dx; val py = gy - k * dy; val pz = gz - k * dz
        val off = sqrt(px * px + py * py + pz * pz) / sqrt(ll)       // how far off the line, as a share of the distance
        val near = (1f - off / 0.35f).coerceIn(0f, 1f)
        return 1f - 0.88f * near
    }

    /** Where each ship's flames come out (from Models.shipModel). */
    private val engines = HashMap<String, Array<FloatArray>>()
    private val NO_DM = FloatArray(4); private val NO_LV = IntArray(4)
    private val DEFAULT_ENGINE = arrayOf(floatArrayOf(-0.024f, 0.003f, 0f, 0.005f))
    private fun drawShip(m: FloatArray, vp: FloatArray, s: Float, off: Float, c: FloatArray, ghost: Boolean, spinning: Boolean, t: Float,
                         tr: ArrayList<FloatArray>, race: Race?, drop: Float = 0f, model: String = "ship", speed: Float = -1f, dm: FloatArray? = null, shield: Boolean = false, lv: IntArray = NO_LV, slot: Int = -1, mine: Boolean = false) {
        val q = track.pose(s, off); q[1] -= drop; q[1] += track.hop(s, gravity)   // leaps float on light worlds
        val lift = 0.010f
        // trail: the last few places, fading out (a glowing line on the track, not an object)
        val fade = if (ghost) ghostFade(m, q) else 1f
        if (!frozenTrails) { val e = if (tr.size >= 18) tr.removeAt(0) else FloatArray(4); e[0] = q[0]; e[1] = q[1] + lift * 0.4f; e[2] = q[2]; e[3] = q[3]; tr.add(e) }
        var broken = false
        for (k in 1 until tr.size) { val dx = tr[k][0] - tr[k - 1][0]; val dz = tr[k][2] - tr[k - 1][2]; if (dx * dx + dz * dz > 0.01f) broken = true }
        if (broken) tr.clear() else if (tr.size >= 2) {
            val st = fs.reset(); st.begin(); val tw = if (race?.warpT ?: 0f > 0) 0.03f else 0.018f
            for (k in tr.indices) { val p = tr[k]; st.pt(p[0], p[1], p[2], -sin(p[3]), 0f, cos(p[3]), tw, k / tr.size.toFloat()) }
            lines(st.into(fm), m, vp, c, if (ghost) 0.3f * fade else 0.6f, 1.5f)
        }
        var driftDeg = 0f
        if (race != null && !spinning && race.falling == 0) {
            val k = track.kappa(s); val sgn = if (k > 0) 1f else if (k < 0) -1f else 0f
            driftDeg = -sgn * (race.skid * 26f + kotlin.math.min(race.overSpeed, 0.5f) * 24f)
            if (sgn != 0f) { val out = -sgn * race.skid * 0.008f; q[0] += -sin(q[3]) * out; q[2] += cos(q[3]) * out }
        }
        // a Moon pass straight up: nose up and over, then half a roll, so it lands the right way up on the higher floor
        val at = track.attitude(s); val over = track.segmentAt(s).vertical
        val yaw = Math.toDegrees(-(if (over) at[0] else q[3]).toDouble()).toFloat() + driftDeg + if (spinning) (t * 900f) % 360f else 0f
        val pitch = Math.toDegrees(if (over) at[1].toDouble() else kotlin.math.atan(q[4].toDouble())).toFloat()
        val bank = if (over) Math.toDegrees(at[2].toDouble()).toFloat() else if (race != null) (race.offLane() * 900f).coerceIn(-25f, 25f) else 0f
        val tumble = if (drop > 0.005f) (drop * 900f).coerceAtMost(160f) else 0f
        val up = track.up(s)   // over a Moon the ship floats on its own up side
        val body = place(m, q[0] + up[0] * lift, q[1] + up[1] * lift, q[2] + up[2] * lift, yaw, pitch + tumble, shipScale); if (bank != 0f) Matrix.rotateM(body, 0, bank, 1f, 0f, 0f)
        val bodyCopy = body.clone()
        if (ghost) {
            val f = (0.55f + 0.15f * sin(t * 9f)) * fade
            val bare = bodies[model]?.plain
            solid(bare ?: solids[model], bodyCopy, vp, dim(c, 0.25f * f), dim(c, 0.5f * f), 1f, true)
            if (bare == null) solid(solids[model + "_glow"], bodyCopy, vp, dim(c, 0.3f * f), dim(c, 0.8f * f), 1f, true)
        } else {
            // the sketches: a silver hull with a touch of the team colour, nozzles and stripes glowing in it
            val danger = race != null && race.overSpeed > 0
            val hull = floatArrayOf(0.62f + 0.25f * c[0], 0.62f + 0.25f * c[1], 0.62f + 0.25f * c[2])
            val em = if (danger) floatArrayOf(1f, 0.15f + 0.15f * sin(t * 20f), 0.1f) else dim(c, 0.14f)
            val over = if (danger) floatArrayOf(1f, 0.15f, 0.1f, 0.30f + 0.20f * sin(t * 20f)) else FloatArray(4); val skin = bodies[model]; val tex = skinTex[model]
            if (skin != null && tex != null) {
                val sn = seen.getOrNull(slot)
                if (sn != null && !frozenTrails && Matrix.invertM(inv, 0, m, 0)) { val at = sn.at ?: FloatArray(16).also { sn.at = it }; Matrix.multiplyMM(at, 0, inv, 0, bodyCopy, 0); sn.key = model; sn.lv = lv }
                wrecks.ship(model, skin, tex, bodyCopy, viewM, vp, globe, over, dm ?: NO_DM, lv, t, if (sn == null) 9f else (t - sn.hitAt).coerceAtLeast(0f), sn?.hit ?: 0, mine)
            } else {
                solid(solids[model], bodyCopy, vp, hull, em)
                solid(solids[model + "_glow"], bodyCopy, vp, dim(c, 0.4f), dim(c, 1f))
            }
        }
        // engine flame: a cone out of the back, longer with speed, long and white-blue in warp
        val warp = race != null && race.warpT > 0
        var len = 0.006f + (race?.v ?: if (speed >= 0f) speed else 0.3f) * 0.03f + if (warp) 0.03f else 0f
        if (dm != null && dm[0] > 0.25f && sin(t * 31f) + sin(t * 17f) > 0.6f) len *= 0.25f   // a hurt engine: the flame stutters
        // one flame per engine, as wide as its nozzle, in the ship's own colour (warp: white-blue)
        val flc = if (warp) floatArrayOf(0.6f, 0.8f, 1f) else floatArrayOf(0.55f + 0.45f * c[0], 0.45f + 0.45f * c[1], 0.35f + 0.45f * c[2])
        val eg = if (!ghost && lv[0] in 1..3) 0.0040f + 0.0014f * lv[0] else 0f; val eOff = !ghost && dm != null && wrecks.engineOff(model, dm); val wOff = !ghost && dm != null && wrecks.wingOff(model, dm)
        for (e in engines[model] ?: DEFAULT_ENGINE) {
            if (eOff && e[2] < -0.002f || wOff && model == "rival3" && e[2] > 0.002f) continue   // that engine is gone, and its flame with it
            val k = e[3] / 0.005f
            val fl = bodyCopy.clone(); Matrix.translateM(fl, 0, e[0] - eg, e[1], e[2]); Matrix.rotateM(fl, 0, 90f, 0f, 0f, 1f); Matrix.scaleM(fl, 0, k, len * (0.6f + 0.4f * k), k)
            solid(solids["flame"], fl, vp, dim(flc, 0.5f), flc, if (ghost) 0.4f else 1f, true)
        }
        if (shield || (race != null && race.shieldT > 0)) {
            val sh = place(m, q[0], q[1] + lift, q[2], t * 60f, 0f, 2.6f * shipScale, 1.6f * shipScale, 2.6f * shipScale)
            solid(solids["ball"], sh, vp, dim(Palette.item(Item.SHIELD), 0.1f), dim(Palette.item(Item.SHIELD), 0.35f + 0.1f * sin(t * 8f)), 1f, true)
        }
    }
}

object Gl {
    fun program(vs: String, fs: String): Int {
        fun sh(type: Int, src: String) = GLES20.glCreateShader(type).also {
            GLES20.glShaderSource(it, src); GLES20.glCompileShader(it)
            val ok = IntArray(1); GLES20.glGetShaderiv(it, GLES20.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) android.util.Log.e("ImpossibleRace", "shader: " + GLES20.glGetShaderInfoLog(it))
        }
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, sh(GLES20.GL_VERTEX_SHADER, vs)); GLES20.glAttachShader(p, sh(GLES20.GL_FRAGMENT_SHADER, fs))
        GLES20.glLinkProgram(p); return p
    }
}
