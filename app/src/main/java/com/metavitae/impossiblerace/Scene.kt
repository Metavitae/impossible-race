package com.metavitae.impossiblerace

import android.opengl.GLES20
import android.opengl.Matrix
import com.metavitae.impossiblerace.engine.Item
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
    fun item(k: Item): FloatArray = when (k) {
        Item.WARP -> floatArrayOf(0.55f, 0.75f, 1f)
        Item.SHIELD -> floatArrayOf(0.35f, 0.55f, 1f)
        Item.GRIP -> floatArrayOf(0.25f, 1f, 0.5f)
        Item.SLOW_GHOST -> floatArrayOf(0.8f, 0.85f, 1f)
        Item.SLICK -> floatArrayOf(0.7f, 0.3f, 0.95f)
        Item.ICE -> floatArrayOf(0.6f, 0.95f, 1f)
        Item.GLUE -> floatArrayOf(0.75f, 1f, 0.2f)
        Item.GUST -> floatArrayOf(0.95f, 0.95f, 0.95f)
        Item.ROCKET -> floatArrayOf(1f, 0.32f, 0.1f)
    }
    fun argb(c: FloatArray, a: Float = 1f): Int =
        ((a * 255).toInt() shl 24) or ((c[0] * 255).toInt() shl 16) or ((c[1] * 255).toInt() shl 8) or (c[2] * 255).toInt()
}

/** A vertex list: x, y, z, v (across a ribbon, -1..1), a (alpha). */
class Mesh(val mode: Int, data: FloatArray) {
    val count = data.size / 5
    val buf: FloatBuffer = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(data); position(0) }
}

/** Builds ribbons (glowing lines with a soft edge) as triangle strips. */
class Strip {
    private val d = ArrayList<Float>()
    /** pts: x,y,z; side: the width direction at each point. Breaks are made with separate strips. */
    fun ribbon(pts: List<FloatArray>, side: List<FloatArray>, w: Float, alpha: (Int) -> Float = { 1f }) {
        if (pts.size < 2) return
        if (d.isNotEmpty()) degenerate(pts[0], side[0], w)
        for (i in pts.indices) {
            val p = pts[i]; val s = side[i]; val a = alpha(i)
            add(p[0] + s[0] * w / 2, p[1] + s[1] * w / 2, p[2] + s[2] * w / 2, -1f, a)
            add(p[0] - s[0] * w / 2, p[1] - s[1] * w / 2, p[2] - s[2] * w / 2, 1f, a)
        }
        last = floatArrayOf(d[d.size - 5], d[d.size - 4], d[d.size - 3], d[d.size - 2], d[d.size - 1])
    }
    private var last: FloatArray? = null
    private fun degenerate(p: FloatArray, s: FloatArray, w: Float) {
        val l = last ?: return
        add(l[0], l[1], l[2], l[3], 0f)
        add(p[0] + s[0] * w / 2, p[1] + s[1] * w / 2, p[2] + s[2] * w / 2, -1f, 0f)
    }
    private fun add(x: Float, y: Float, z: Float, v: Float, a: Float) { d.add(x); d.add(y); d.add(z); d.add(v); d.add(a) }
    fun mesh() = Mesh(GLES20.GL_TRIANGLE_STRIP, d.toFloatArray())
    val empty get() = d.isEmpty()
}

/** Everything drawn in board units; `model` turns board units into the world (or the space view). */
class Scene(val track: Track) {
    private var lineProg = 0; private var starProg = 0
    private val floorFill = arrayOfNulls<Mesh>(3)
    private val floorEdgeGlow = arrayOfNulls<Mesh>(3); private val floorEdgeCore = arrayOfNulls<Mesh>(3)
    private val railGlow = arrayOfNulls<Mesh>(3); private val railCore = arrayOfNulls<Mesh>(3)
    private val surface = arrayOfNulls<Mesh>(3); private val dividers = arrayOfNulls<Mesh>(3)
    private var portalGlow: Mesh? = null; private var portalCore: Mesh? = null
    private var startLine: Mesh? = null; private var jumpMarks: Mesh? = null
    private var stars: Mesh? = null
    private val trail = ArrayList<FloatArray>(); private val ghostTrail = ArrayList<FloatArray>()
    private val mvp = FloatArray(16)

    fun init() {
        lineProg = Gl.program(
            "uniform mat4 m; attribute vec3 p; attribute vec2 va; varying vec2 w; void main(){ w=va; gl_Position=m*vec4(p,1.0); }",
            "precision mediump float; uniform vec4 c; uniform float sharp; varying vec2 w; void main(){ float a=pow(max(0.0,1.0-abs(w.x)),sharp)*w.y*c.a; gl_FragColor=vec4(c.rgb*a,a); }")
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
        val glow = Array(3) { Strip() }; val core = Array(3) { Strip() }; val surf = Array(3) { Strip() }; val div = Array(3) { Strip() }
        for (g in track.segments) {
            if (g.kind == Track.Kind.JUMP) continue
            val f = track.drawFloorAt((g.s0 + g.s1) / 2)
            val pts = track.points(g.s0, g.s1, 2)
            for (sgn in floatArrayOf(-1f, 1f)) {
                val rail = pts.map { p -> val s = side(p[3]); floatArrayOf(p[0] + s[0] * Track.HALF_W * sgn, p[1], p[2] + s[2] * Track.HALF_W * sgn) }
                val sides = pts.map { side(it[3]) }
                glow[f].ribbon(rail, sides, 0.035f); core[f].ribbon(rail, sides, 0.005f)
            }
            surf[f].ribbon(pts.map { floatArrayOf(it[0], it[1], it[2]) }, pts.map { side(it[3]) }, Track.HALF_W * 2)
            // dashed lane dividers
            for (sgn in floatArrayOf(-0.5f, 0.5f)) {
                var i = 0
                while (i + 3 < pts.size) {
                    val dash = pts.subList(i, i + 4)
                    div[f].ribbon(dash.map { p -> val s = side(p[3]); floatArrayOf(p[0] + s[0] * Track.LANE_W * sgn, p[1], p[2] + s[2] * Track.LANE_W * sgn) }, dash.map { side(it[3]) }, 0.003f)
                    i += 8
                }
            }
        }
        for (f in 0 until 3) { railGlow[f] = glow[f].mesh(); railCore[f] = core[f].mesh(); surface[f] = surf[f].mesh(); dividers[f] = div[f].mesh() }

        // portal rings: one at the top floor's end, one at the start (standing up, across the track)
        val pg = Strip(); val pc = Strip()
        for (s in floatArrayOf(track.length() - 0.01f, 0.005f)) {
            val p = track.pose(s, 0f); val th = p[3]; val n = side(th); val r = Track.HALF_W + 0.012f
            val ring = (0..40).map { i -> val a = (i / 40f) * 2 * PI.toFloat(); floatArrayOf(p[0] + n[0] * r * cos(a), p[1] + r * 0.9f + r * sin(a), p[2] + n[2] * r * cos(a)) }
            val fwd = (0..40).map { floatArrayOf(cos(th), 0f, sin(th)) }
            pg.ribbon(ring, fwd, 0.05f); pc.ribbon(ring, fwd, 0.008f)
        }
        portalGlow = pg.mesh(); portalCore = pc.mesh()

        // start and finish line, just after the portal
        val sl = Strip()
        run {
            val p = track.pose(0.04f, 0f); val n = side(p[3]); val fw = floatArrayOf(cos(p[3]), 0f, sin(p[3]))
            sl.ribbon(listOf(floatArrayOf(p[0] - n[0] * Track.HALF_W, p[1], p[2] - n[2] * Track.HALF_W), floatArrayOf(p[0] + n[0] * Track.HALF_W, p[1], p[2] + n[2] * Track.HALF_W)), listOf(fw, fw), 0.012f)
        }
        startLine = sl.mesh()

        // jump pad: three chevrons before the gap, and a dotted flight line
        val jm = Strip(); val jg = track.segments.first { it.kind == Track.Kind.JUMP }
        for (k in 0 until 3) {
            val p = track.pose(jg.s0 - 0.07f + k * 0.025f, 0f); val n = side(p[3]); val fw = floatArrayOf(cos(p[3]), 0f, sin(p[3]))
            val w = Track.HALF_W * 0.8f
            val l = floatArrayOf(p[0] + n[0] * w - fw[0] * 0.02f, p[1] + 0.002f, p[2] + n[2] * w - fw[2] * 0.02f)
            val tip = floatArrayOf(p[0], p[1] + 0.002f, p[2])
            val r = floatArrayOf(p[0] - n[0] * w - fw[0] * 0.02f, p[1] + 0.002f, p[2] - n[2] * w - fw[2] * 0.02f)
            jm.ribbon(listOf(l, tip, r), listOf(fw, fw, fw), 0.008f)
        }
        val fl = track.points(jg.s0, jg.s1, 1)
        var i = 0
        while (i + 2 < fl.size) { val d = fl.subList(i, i + 3); jm.ribbon(d.map { floatArrayOf(it[0], it[1], it[2]) }, d.map { side(it[3]) }, 0.004f); i += 6 }
        jumpMarks = jm.mesh()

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
    private fun lines(m: Mesh?, model: FloatArray, vp: FloatArray, c: FloatArray, a: Float, sharp: Float, additive: Boolean = true) {
        if (m == null || m.count == 0) return
        GLES20.glUseProgram(lineProg)
        if (additive) GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE) else GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        Matrix.multiplyMM(mvp, 0, vp, 0, model, 0)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(lineProg, "m"), 1, false, mvp, 0)
        GLES20.glUniform4f(GLES20.glGetUniformLocation(lineProg, "c"), c[0], c[1], c[2], a)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(lineProg, "sharp"), sharp)
        val pa = GLES20.glGetAttribLocation(lineProg, "p"); val va = GLES20.glGetAttribLocation(lineProg, "va")
        m.buf.position(0); GLES20.glVertexAttribPointer(pa, 3, GLES20.GL_FLOAT, false, 20, m.buf)
        m.buf.position(3); GLES20.glVertexAttribPointer(va, 2, GLES20.GL_FLOAT, false, 20, m.buf)
        GLES20.glEnableVertexAttribArray(pa); GLES20.glEnableVertexAttribArray(va)
        GLES20.glDrawArrays(m.mode, 0, m.count)
        GLES20.glDisableVertexAttribArray(pa); GLES20.glDisableVertexAttribArray(va)
    }

    fun drawStars(vp: FloatArray) {
        val m = stars ?: return
        GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
        GLES20.glUseProgram(starProg)
        val id = FloatArray(16); Matrix.setIdentityM(id, 0); Matrix.multiplyMM(mvp, 0, vp, 0, id, 0)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(starProg, "m"), 1, false, mvp, 0)
        val pa = GLES20.glGetAttribLocation(starProg, "p"); val va = GLES20.glGetAttribLocation(starProg, "va")
        m.buf.position(0); GLES20.glVertexAttribPointer(pa, 3, GLES20.GL_FLOAT, false, 20, m.buf)
        m.buf.position(3); GLES20.glVertexAttribPointer(va, 2, GLES20.GL_FLOAT, false, 20, m.buf)
        GLES20.glEnableVertexAttribArray(pa); GLES20.glEnableVertexAttribArray(va)
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, m.count)
        GLES20.glDisableVertexAttribArray(pa); GLES20.glDisableVertexAttribArray(va)
    }

    // ---------- solid 3D objects ----------
    private val solids = HashMap<String, Solid>()
    private var jumpWedge: Solid? = null; private val portals = ArrayList<Solid>()
    private val mv = FloatArray(16); private val objModel = FloatArray(16)
    private var viewM = FloatArray(16)
    var trianglesDrawn = 0; private set

    private fun initSolids() {
        solidProg = Gl.program(
            "uniform mat4 m; uniform mat4 mv; attribute vec3 p; attribute vec3 n; varying vec3 vn; void main(){ vn=(mv*vec4(n,0.0)).xyz; gl_Position=m*vec4(p,1.0); }",
            "precision mediump float; uniform vec3 c; uniform vec3 em; uniform float a; varying vec3 vn; void main(){ vec3 N=normalize(vn); float l=abs(dot(N,normalize(vec3(0.3,0.8,0.5)))); float rim=pow(1.0-abs(N.z),2.0); vec3 col=c*(0.30+0.70*l)+em*(0.35+1.3*rim); gl_FragColor=vec4(col*a,a); }")
        solids["ship"] = Models.ship(); solids["flame"] = Models.flame(); solids["crystal"] = Models.crystal(); solids["ball"] = Models.ball()
        solids["ring"] = Models.ring(); solids["hourglass"] = Models.hourglass(); solids["cube"] = Models.cube(); solids["rocket"] = Models.rocket()
        solids["puddle"] = Models.puddle(); solids["spikes"] = Models.iceSpikes(); solids["dome"] = Models.glueDome(); solids["vortex"] = Models.vortex()
        val jg = track.segments.first { it.kind == Track.Kind.JUMP }
        jumpWedge = Models.wedge(track.pose(jg.s0 - 0.002f, 0f), 0.05f, Track.HALF_W, 0.010f)
        val r = Track.HALF_W + 0.012f
        portals.add(Models.portal(track.pose(track.length() - 0.01f, 0f), r)); portals.add(Models.portal(track.pose(0.005f, 0f), r))
    }
    private var solidProg = 0

    /** Total triangles of the solid models (for the frame-rate report). */
    fun modelTriangles(): Int = solids.values.sumOf { it.triangles } + (jumpWedge?.triangles ?: 0) + portals.sumOf { it.triangles }

    /** Draw one solid. `ghost` = see-through glow (no depth writing). */
    private fun solid(sd: Solid?, model: FloatArray, vp: FloatArray, c: FloatArray, em: FloatArray, a: Float = 1f, ghost: Boolean = false) {
        if (sd == null) return
        GLES20.glUseProgram(solidProg)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        if (ghost) { GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE); GLES20.glDepthMask(false) }
        else { GLES20.glDisable(GLES20.GL_BLEND); GLES20.glDepthMask(true) }
        Matrix.multiplyMM(mvp, 0, vp, 0, model, 0); Matrix.multiplyMM(mv, 0, viewM, 0, model, 0)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(solidProg, "m"), 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(solidProg, "mv"), 1, false, mv, 0)
        GLES20.glUniform3f(GLES20.glGetUniformLocation(solidProg, "c"), c[0], c[1], c[2])
        GLES20.glUniform3f(GLES20.glGetUniformLocation(solidProg, "em"), em[0], em[1], em[2])
        GLES20.glUniform1f(GLES20.glGetUniformLocation(solidProg, "a"), a)
        val pa = GLES20.glGetAttribLocation(solidProg, "p"); val na = GLES20.glGetAttribLocation(solidProg, "n")
        sd.buf.position(0); GLES20.glVertexAttribPointer(pa, 3, GLES20.GL_FLOAT, false, 24, sd.buf)
        sd.buf.position(3); GLES20.glVertexAttribPointer(na, 3, GLES20.GL_FLOAT, false, 24, sd.buf)
        GLES20.glEnableVertexAttribArray(pa); GLES20.glEnableVertexAttribArray(na)
        GLES20.glDrawArrays(sd.mode, 0, sd.count)
        GLES20.glDisableVertexAttribArray(pa); GLES20.glDisableVertexAttribArray(na)
        GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glEnable(GLES20.GL_BLEND)
        trianglesDrawn += sd.triangles
    }

    /** Place an object: board model, then position, turn around the up axis (degrees), tilt, size. */
    private fun place(base: FloatArray, x: Float, y: Float, z: Float, yawDeg: Float = 0f, pitchDeg: Float = 0f, sx: Float = 1f, sy: Float = sx, sz: Float = sx): FloatArray {
        System.arraycopy(base, 0, objModel, 0, 16)
        Matrix.translateM(objModel, 0, x, y, z)
        if (yawDeg != 0f) Matrix.rotateM(objModel, 0, yawDeg, 0f, 1f, 0f)
        if (pitchDeg != 0f) Matrix.rotateM(objModel, 0, pitchDeg, 0f, 0f, 1f)
        if (sx != 1f || sy != 1f || sz != 1f) Matrix.scaleM(objModel, 0, sx, sy, sz)
        return objModel
    }

    private fun dim(c: FloatArray, k: Float) = floatArrayOf(c[0] * k, c[1] * k, c[2] * k)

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
    fun draw(model: FloatArray, view: FloatArray, vp: FloatArray, race: Race?, t: Float, rise: Float, hidePlayer: Boolean = false) {
        viewM = view; trianglesDrawn = 0
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glDisable(GLES20.GL_CULL_FACE); GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT)
        val m = FloatArray(16); System.arraycopy(model, 0, m, 0, 16)
        if (rise < 1f) { Matrix.scaleM(m, 0, 1f, rise.coerceAtLeast(0.01f), 1f) }
        val fa = rise.coerceIn(0f, 1f)
        // 1. the glowing, see-through floors and rails
        for (f in 0 until track.floors()) {
            val c = Palette.floors[f]; val b = Palette.floorBright[f] * fa
            lines(floorFill[f], m, vp, floatArrayOf(c[0] * 0.10f, c[1] * 0.10f, c[2] * 0.14f), 0.30f * fa, 1f, false)
            lines(floorEdgeGlow[f], m, vp, c, 0.35f * b, 2.5f)
            lines(floorEdgeCore[f], m, vp, c, 0.9f * b, 1f)
            lines(surface[f], m, vp, c, 0.10f * b, 0.6f)
            lines(railGlow[f], m, vp, c, 0.55f * b, 2.2f)
            lines(railCore[f], m, vp, floatArrayOf(0.5f + c[0] / 2, 0.5f + c[1] / 2, 0.5f + c[2] / 2), 1.0f * b, 1f)
            lines(dividers[f], m, vp, c, 0.45f * b, 1f)
            if (f == 0) lines(startLine, m, vp, floatArrayOf(1f, 1f, 1f), 0.9f * fa, 1f)
            if (f == 1) lines(jumpMarks, m, vp, Palette.floors[2], 0.9f * fa, 1f)
        }
        lines(portalGlow, m, vp, floatArrayOf(0.9f, 0.5f, 1f), 0.5f * fa, 2f)
        if (fa < 0.98f) return
        // 2. solid things: links, pickups, shots, hazards, rockets, ships
        solid(jumpWedge, m, vp, dim(Palette.floors[2], 0.5f), dim(Palette.floors[2], 0.8f))
        val pulse = 0.7f + 0.3f * sin(t * 3f)
        for (p in portals) solid(p, m, vp, floatArrayOf(0.5f, 0.3f, 0.7f), floatArrayOf(0.9f * pulse, 0.5f * pulse, 1f * pulse))
        if (race == null) return
        drawThings(m, vp, race, t)
        race.ghost()?.let { g -> drawShip(m, vp, g[0], g[1], Palette.ghost, true, g[2] > 0, t, ghostTrail, null) }
        if (!hidePlayer) drawShip(m, vp, race.s, race.off, Palette.player, false, race.spinT > 0, t, trail, race) else trail.clear()
    }

    private fun pickupShape(k: Item) = when (k) {
        Item.WARP -> "crystal"; Item.SHIELD -> "ball"; Item.GRIP -> "ring"; Item.SLOW_GHOST -> "hourglass"; Item.ROCKET -> "rocket"; else -> "cube"
    }

    private fun drawThings(m: FloatArray, vp: FloatArray, race: Race, t: Float) {
        for (p in race.pickups) {
            if (p.taken) continue
            val q = track.pose(p.s, Track.laneOffset(p.lane)); val c = Palette.item(p.kind)
            val bob = 0.016f + 0.004f * sin(t * 3f + p.s * 10)
            val shape = pickupShape(p.kind)
            val tilt = if (shape == "ring") 70f else if (shape == "rocket") 35f else 0f
            solid(solids[shape], place(m, q[0], q[1] + bob, q[2], t * 90f + p.s * 100, tilt, if (shape == "rocket") 1.4f else 1f), vp, dim(c, 0.55f), dim(c, 0.9f))
        }
        for (th in race.things.toTypedArray()) {
            val q = track.pose(th.s, th.off); val c = Palette.item(th.kind); val yaw = Math.toDegrees(-q[3].toDouble()).toFloat()
            val slope = Math.toDegrees(kotlin.math.atan(q[4].toDouble())).toFloat()
            when {
                th.isRocket() -> solid(solids["rocket"], place(m, q[0], q[1] + 0.008f, q[2], yaw, slope), vp, dim(c, 0.6f), c)
                th.stopped -> when (th.kind) {
                    Item.SLICK -> solid(solids["puddle"], place(m, q[0], q[1] + 0.001f, q[2], yaw), vp, floatArrayOf(0.15f, 0.05f, 0.25f), dim(c, 0.9f))
                    Item.ICE -> solid(solids["spikes"], place(m, q[0], q[1], q[2], yaw), vp, dim(c, 0.6f), dim(c, 0.7f))
                    Item.GLUE -> solid(solids["dome"], place(m, q[0], q[1], q[2], yaw), vp, dim(c, 0.5f), dim(c, 0.7f))
                    else -> solid(solids["vortex"], place(m, q[0], q[1], q[2], t * 360f), vp, dim(c, 0.4f), dim(c, 0.8f))
                }
                else -> {
                    val shape = when (th.kind) { Item.ICE -> "crystal"; Item.GUST -> "ring"; else -> "ball" }
                    val sc = if (shape == "ball") 0.75f else 0.8f
                    solid(solids[shape], place(m, q[0], q[1] + 0.008f, q[2], t * 400f, if (shape == "ring") 90f else 0f, sc, if (th.kind == Item.SLICK) sc * 0.6f else sc, sc), vp, dim(c, 0.6f), c)
                }
            }
        }
    }

    private fun drawShip(m: FloatArray, vp: FloatArray, s: Float, off: Float, c: FloatArray, ghost: Boolean, spinning: Boolean, t: Float,
                         tr: ArrayList<FloatArray>, race: Race?) {
        val q = track.pose(s, off)
        val lift = 0.010f
        // trail: the last few places, fading out (a glowing line on the track, not an object)
        tr.add(floatArrayOf(q[0], q[1] + lift * 0.4f, q[2], q[3]))
        if (tr.size > 18) tr.removeAt(0)
        var broken = false
        for (k in 1 until tr.size) { val dx = tr[k][0] - tr[k - 1][0]; val dz = tr[k][2] - tr[k - 1][2]; if (dx * dx + dz * dz > 0.01f) broken = true }
        if (broken) tr.clear() else if (tr.size >= 2) {
            val st = Strip(); st.ribbon(tr.map { floatArrayOf(it[0], it[1], it[2]) }, tr.map { side(it[3]) }, if (race?.warpT ?: 0f > 0) 0.03f else 0.018f) { k -> k / tr.size.toFloat() }
            lines(st.mesh(), m, vp, c, if (ghost) 0.3f else 0.6f, 1.5f)
        }
        val yaw = Math.toDegrees(-q[3].toDouble()).toFloat() + if (spinning) (t * 900f) % 360f else 0f
        val pitch = Math.toDegrees(kotlin.math.atan(q[4].toDouble())).toFloat()
        val bank = if (race != null) ((race.off - Track.laneOffset(race.lane)) * 900f).coerceIn(-25f, 25f) else 0f
        val body = place(m, q[0], q[1] + lift, q[2], yaw, pitch); if (bank != 0f) Matrix.rotateM(body, 0, bank, 1f, 0f, 0f)
        val bodyCopy = body.clone()
        if (ghost) {
            val f = 0.55f + 0.15f * sin(t * 9f)
            solid(solids["ship"], bodyCopy, vp, dim(c, 0.25f * f), dim(c, 0.5f * f), 1f, true)
        } else {
            val danger = race != null && race.overSpeed > 0
            val em = if (danger) floatArrayOf(1f, 0.15f + 0.15f * sin(t * 20f), 0.1f) else dim(c, 0.55f)
            solid(solids["ship"], bodyCopy, vp, dim(c, 0.75f), em)
        }
        // engine flame: a cone out of the back, longer with speed, long and white-blue in warp
        val warp = race != null && race.warpT > 0
        val len = 0.006f + (race?.v ?: 0.3f) * 0.03f + if (warp) 0.03f else 0f
        val fl = bodyCopy.clone(); Matrix.translateM(fl, 0, -0.024f, 0.003f, 0f); Matrix.rotateM(fl, 0, 90f, 0f, 0f, 1f); Matrix.scaleM(fl, 0, 1f, len, 1f)
        val flc = if (warp) floatArrayOf(0.6f, 0.8f, 1f) else floatArrayOf(1f, 0.55f, 0.2f)
        solid(solids["flame"], fl, vp, dim(flc, 0.5f), flc, if (ghost) 0.4f else 1f, true)
        if (race != null && race.shieldT > 0) {
            val sh = place(m, q[0], q[1] + lift, q[2], t * 60f, 0f, 2.6f, 1.6f, 2.6f)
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
