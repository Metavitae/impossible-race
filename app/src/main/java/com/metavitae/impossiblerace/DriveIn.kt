package com.metavitae.impossiblerace

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import com.metavitae.impossiblerace.engine.Track
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The public (founder, Dec 26: "a drive-through cinema, parked ships all over"): rows of ships parked in space beside the finish straight,
 * small groups round the rest of the track, and a giant floating screen after the line. They bob, and flash their lights when it gets
 * exciting. Three draw calls: all ships in one, all lights in one, the screen. GL thread only (but `say` and `cheer` from anywhere).
 */
class DriveIn(private val track: Track) {
    /** 1 = a race, 2 = the last race of the Grand Prix: twice the public. Set before the first picture. */
    @Volatile var power = 1f
    @Volatile private var cheerUp = 0f; @Volatile private var cheerFor = 0f
    /** The public goes wild, 0..1, for so many seconds. */
    fun cheer(k: Float, secs: Float) { cheerUp = k; cheerFor = secs }
    private class Words(val big: String, val small: String, val c: Int)
    @Volatile private var words: Words? = null; private var shown: Words? = null
    /** What the giant screen says. */
    fun say(big: String, small: String, c: FloatArray) { words = Words(big, small, Color.rgb((c[0] * 255).toInt().coerceIn(0, 255), (c[1] * 255).toInt().coerceIn(0, 255), (c[2] * 255).toInt().coerceIn(0, 255))) }

    private var built = false; private var builtFor = 1f; private var ships: FloatBuffer? = null; private var shipN = 0; private var lights: FloatBuffer? = null; private var lightN = 0
    private var shipVbo = 0; private var lightVbo = 0; private var shipProg = 0; private var lightProg = 0; private var screenProg = 0; private var tex = 0
    private var screen: FloatBuffer? = null
    fun fresh() { shipVbo = 0; lightVbo = 0; shipProg = 0; lightProg = 0; screenProg = 0; tex = 0; shown = null }

    // ---------- where they park ----------
    private val road: List<FloatArray> by lazy { val l = ArrayList<FloatArray>(); var s = 0f; while (s < track.length()) { l.add(track.pose(s, 0f)); s += 0.06f }; l }
    /** Nothing in the way here: no road beside, over or under too near, no Moon. */
    private fun free(x: Float, y: Float, z: Float, side: Float, high: Float): Boolean {
        for (q in road) { val dx = q[0] - x; val dz = q[2] - z; if (dx * dx + dz * dz < side * side && abs(q[1] - y) < high) return false }
        for (g in track.segments) if (g.kind == Track.Kind.ORBIT) { val dx = g.mx - x; val dy = g.my - y; val dz = g.mz - z; val r = g.mr + Track.HALF_W + 0.10f; if (dx * dx + dy * dy + dz * dz < r * r) return false }
        return true
    }
    private fun build() {
        built = true; val r = java.util.Random(track.seed * 31 + 7); val sv = ArrayList<Float>(); val lv = ArrayList<Float>(); val taken = ArrayList<FloatArray>(); val sc = placeScreen()
        fun park(s: Float, side: Float, row: Int, toScreen: Boolean) {
            val q = track.pose(track.wrap(s), 0f); val out = Track.HALF_W + 0.085f + row * 0.085f; val nx = -sin(q[3]) * side; val nz = cos(q[3]) * side
            val x = q[0] + nx * out; val z = q[2] + nz * out; val y = q[1] - 0.012f + row * 0.024f
            if (!free(x, y, z, Track.HALF_W + 0.055f, 0.13f)) return
            for (o in taken) { val dx = o[0] - x; val dz = o[2] - z; if (dx * dx + dz * dz < 0.0036f && abs(o[1] - y) < 0.05f) return }
            taken.add(floatArrayOf(x, y, z))
            // near the line they look at the screen; elsewhere at the road
            var fx = -nx; var fz = -nz; if (toScreen && sc != null) { fx = sc[0] - x; fz = sc[2] - z; val l = sqrt(fx * fx + fz * fz).coerceAtLeast(0.01f); fx = fx / l - nx * 0.5f; fz = fz / l - nz * 0.5f }
            val a = kotlin.math.atan2(fz, fx) + (r.nextFloat() - 0.5f) * 0.3f
            car(sv, lv, x, y, z, a, 0.85f + r.nextFloat() * 0.35f, PAINT[r.nextInt(PAINT.size)], r.nextFloat(), r.nextInt(3))
        }
        val rows = if (power > 1f) 4 else 3
        for (side in floatArrayOf(-1f, 1f)) for (row in 0 until rows) { var s = -0.75f + row * 0.03f; while (s < 0.95f) { if (r.nextFloat() < 0.88f) park(s, side, row, true); s += 0.078f } }
        val groups = if (power > 1f) 26 else 14
        for (g in 0 until groups) { val s0 = 1.3f + (track.length() - 2.4f) * (g + 0.5f) / groups; val side = if (r.nextBoolean()) 1f else -1f; val n = 3 + r.nextInt(3)
            for (k in 0 until n * 2) park(s0 + (k % n) * 0.085f, side, k / n, false) }
        ships = pack(sv); shipN = sv.size / 10; lights = pack(lv); lightN = lv.size / 8
    }
    private fun pack(l: List<Float>): FloatBuffer { val b = ByteBuffer.allocateDirect(maxOf(4, l.size * 4)).order(ByteOrder.nativeOrder()).asFloatBuffer(); for (v in l) b.put(v); b.position(0); return b }

    /** A little parked ship: a wedge of a hull, a glass dome, fins. x forward, y up, z to the side; its lights go in the other list. */
    private fun car(o: ArrayList<Float>, li: ArrayList<Float>, x: Float, y: Float, z: Float, a: Float, big: Float, c: FloatArray, ph: Float, kind: Int) {
        val k = 0.026f * big; val ca = cos(a); val sa = sin(a)
        fun p(q: FloatArray) = floatArrayOf(x + (q[0] * ca - q[2] * sa) * k, y + q[1] * k, z + (q[0] * sa + q[2] * ca) * k)
        fun tri(q1: FloatArray, q2: FloatArray, q3: FloatArray, col: FloatArray) {
            val u = p(q1); val v = p(q2); val w = p(q3); val ax = v[0] - u[0]; val ay = v[1] - u[1]; val az = v[2] - u[2]; val bx = w[0] - u[0]; val by = w[1] - u[1]; val bz = w[2] - u[2]
            val nx = ay * bz - az * by; val ny = az * bx - ax * bz; val nz = ax * by - ay * bx; val l = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-9f)
            for (t in arrayOf(u, v, w)) { o.add(t[0]); o.add(t[1]); o.add(t[2]); o.add(nx / l); o.add(ny / l); o.add(nz / l); o.add(col[0]); o.add(col[1]); o.add(col[2]); o.add(ph) } }
        fun quad(q1: FloatArray, q2: FloatArray, q3: FloatArray, q4: FloatArray, col: FloatArray) { tri(q1, q2, q3, col); tri(q1, q3, q4, col) }
        val wide = if (kind == 1) 0.62f else 0.48f; val nose = if (kind == 2) 0.62f else 1f; val dark = floatArrayOf(c[0] * 0.45f, c[1] * 0.45f, c[2] * 0.45f)
        for (s in floatArrayOf(-1f, 1f)) {
            // hull: a side, half the top, half the bottom, half the back
            quad(floatArrayOf(-0.9f, 0f, s * wide), floatArrayOf(nose, 0.05f, s * wide * 0.55f), floatArrayOf(nose * 0.95f, 0.18f, s * wide * 0.45f), floatArrayOf(-0.9f, 0.34f, s * wide * 0.8f), c)
            quad(floatArrayOf(-0.9f, 0.34f, 0f), floatArrayOf(-0.9f, 0.34f, s * wide * 0.8f), floatArrayOf(nose * 0.95f, 0.18f, s * wide * 0.45f), floatArrayOf(nose * 0.95f, 0.18f, 0f), c)
            quad(floatArrayOf(-0.9f, 0f, 0f), floatArrayOf(-0.9f, 0f, s * wide), floatArrayOf(-0.9f, 0.34f, s * wide * 0.8f), floatArrayOf(-0.9f, 0.34f, 0f), dark)
            quad(floatArrayOf(-0.9f, 0f, 0f), floatArrayOf(-0.9f, 0f, s * wide), floatArrayOf(nose, 0.05f, s * wide * 0.55f), floatArrayOf(nose, 0.05f, 0f), dark)
            // the dome, and a fin
            quad(floatArrayOf(-0.45f, 0.30f, s * 0.26f), floatArrayOf(0.35f, 0.24f, s * 0.22f), floatArrayOf(0.10f, 0.56f, s * 0.12f), floatArrayOf(-0.30f, 0.56f, s * 0.12f), GLASS)
            quad(floatArrayOf(0.35f, 0.24f, 0f), floatArrayOf(0.35f, 0.24f, s * 0.22f), floatArrayOf(0.10f, 0.56f, s * 0.12f), floatArrayOf(0.10f, 0.56f, 0f), GLASS)
            quad(floatArrayOf(-0.30f, 0.56f, 0f), floatArrayOf(-0.30f, 0.56f, s * 0.12f), floatArrayOf(0.10f, 0.56f, s * 0.12f), floatArrayOf(0.10f, 0.56f, 0f), GLASS)
            tri(floatArrayOf(-0.35f, 0.30f, s * wide * 0.75f), floatArrayOf(-0.9f, 0.30f, s * wide * 0.78f), floatArrayOf(-1.08f, 0.72f, s * wide * 0.95f), dark)
            fun light(q: FloatArray, col: FloatArray, size: Float, flash: Float) { val w = p(q); for (v in floatArrayOf(w[0], w[1], w[2], size * big, col[0], col[1], col[2], ph + flash)) li.add(v) }
            light(floatArrayOf(nose, 0.13f, s * wide * 0.42f), HEAD, 0.026f, 1f); light(floatArrayOf(-0.95f, 0.2f, s * wide * 0.6f), TAIL, 0.013f, 0f)
        }
    }
    /** The screen: after the line, over the road, facing the ships that come; wherever it stands clear. Gives its middle. */
    private fun placeScreen(): FloatArray? {
        val q = track.pose(track.wrap(0.04f), 0f); val rx = cos(q[3]); val rz = sin(q[3]); var at: FloatArray? = null
        // over the road if it can; else beside it, else higher up
        search@ for (up in floatArrayOf(0.22f, 0.32f, 0.44f, 0.60f)) for (aside in floatArrayOf(0f, 0.55f, -0.55f, 0.80f, -0.80f)) for (d in floatArrayOf(0.70f, 0.85f, 0.55f, 1.05f)) {
            val x = q[0] + rx * d - rz * aside; val y = q[1] + up; val z = q[2] + rz * d + rx * aside
            if (road.none { val dx = it[0] - x; val dz = it[2] - z; dx * dx + dz * dz < 0.15f && abs(it[1] - y) < 0.155f }) { at = floatArrayOf(x, y, z); break@search } }
        val c = at ?: return null
        // it faces the line
        var fx = c[0] - q[0]; var fz = c[2] - q[2]; val l = sqrt(fx * fx + fz * fz); fx /= l; fz /= l
        val hw = 0.34f; val hh = hw * 0.4f; val sx = -fz * hw; val sz = fx * hw
        // seen by the ships that come: their left is the left of the words; the top leans over a little
        val v = floatArrayOf(c[0] - sx - fx * 0.03f, c[1] + hh, c[2] - sz - fz * 0.03f, 0f, 0f, c[0] - sx, c[1] - hh, c[2] - sz, 0f, 1f, c[0] + sx - fx * 0.03f, c[1] + hh, c[2] + sz - fz * 0.03f, 1f, 0f, c[0] + sx, c[1] - hh, c[2] + sz, 1f, 1f)
        screen = pack(v.toList()); return c
    }
    private fun paint(w: Words): Bitmap {
        val b = Bitmap.createBitmap(640, 256, Bitmap.Config.ARGB_8888); val k = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.argb(150, 8, 10, 30); k.drawRoundRect(6f, 6f, 634f, 250f, 26f, 26f, p); p.style = Paint.Style.STROKE; p.strokeWidth = 7f; p.color = w.c; k.drawRoundRect(8f, 8f, 632f, 248f, 26f, 26f, p); p.style = Paint.Style.FILL
        fun line(s: String, y: Float, most: Float, c: Int) { p.typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.ITALIC); p.textAlign = Paint.Align.CENTER; p.textSize = most; val l = p.measureText(s); if (l > 580f) p.textSize = most * 580f / l; p.color = c; k.drawText(s, 320f, y + p.textSize * 0.36f, p) }
        if (w.small.isEmpty()) line(w.big, 128f, 170f, w.c) else { line(w.big, 104f, 120f, w.c); line(w.small, 202f, 46f, Color.WHITE) }
        return b
    }

    // ---------- drawing ----------
    private var calm = 0.12f; private var lastT = -1f; private val mvp = FloatArray(16); private val port = IntArray(4)
    fun draw(m: FloatArray, vp: FloatArray, t: Float, main: Boolean) {
        if (!built || builtFor != power) { builtFor = power; build(); shipProg = 0 }
        if (main) { val dt = if (lastT < 0f) 0f else (t - lastT).coerceIn(0f, 0.1f); lastT = t; if (cheerFor > 0f) cheerFor -= dt
            calm += ((if (cheerFor > 0f) cheerUp else 0.12f) - calm) * (1f - exp(-dt * 5f)) }
        if (shipProg == 0) { shipProg = Gl.program(SHIP_V, SHIP_F); lightProg = Gl.program(LIGHT_V, LIGHT_F); screenProg = Gl.program(SCREEN_V, SCREEN_F)
            val id = IntArray(2); GLES20.glGenBuffers(2, id, 0); shipVbo = id[0]; lightVbo = id[1]
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, shipVbo); GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, shipN * 40, ships, GLES20.GL_STATIC_DRAW)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, lightVbo); GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, lightN * 32, lights, GLES20.GL_STATIC_DRAW); GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0) }
        Matrix.multiplyMM(mvp, 0, vp, 0, m, 0)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_BLEND); GLES20.glDisable(GLES20.GL_CULL_FACE)
        fun at(p: Int, n: String) = GLES20.glGetAttribLocation(p, n)
        fun u(p: Int, n: String) = GLES20.glGetUniformLocation(p, n)
        if (shipN > 0) { GLES20.glUseProgram(shipProg); GLES20.glUniformMatrix4fv(u(shipProg, "m"), 1, false, mvp, 0); GLES20.glUniform2f(u(shipProg, "k"), t % 1000f, calm)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, shipVbo); val a = at(shipProg, "p"); val n = at(shipProg, "n"); val c = at(shipProg, "c")
            GLES20.glVertexAttribPointer(a, 3, GLES20.GL_FLOAT, false, 40, 0); GLES20.glVertexAttribPointer(n, 3, GLES20.GL_FLOAT, false, 40, 12); GLES20.glVertexAttribPointer(c, 4, GLES20.GL_FLOAT, false, 40, 24)
            for (x in intArrayOf(a, n, c)) GLES20.glEnableVertexAttribArray(x); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, shipN); for (x in intArrayOf(a, n, c)) GLES20.glDisableVertexAttribArray(x) }
        GLES20.glEnable(GLES20.GL_BLEND); GLES20.glDepthMask(false); GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, port, 0)
        val scale = sqrt(m[0] * m[0] + m[1] * m[1] + m[2] * m[2]); val focal = sqrt(vp[1] * vp[1] + vp[5] * vp[5] + vp[9] * vp[9])
        if (lightN > 0) { GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE); GLES20.glUseProgram(lightProg); GLES20.glUniformMatrix4fv(u(lightProg, "m"), 1, false, mvp, 0); GLES20.glUniform4f(u(lightProg, "k"), t % 1000f, calm, focal * port[3] * 0.5f * scale, port[3] * 0.10f)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, lightVbo); val a = at(lightProg, "p"); val c = at(lightProg, "c")
            GLES20.glVertexAttribPointer(a, 4, GLES20.GL_FLOAT, false, 32, 0); GLES20.glVertexAttribPointer(c, 4, GLES20.GL_FLOAT, false, 32, 16)
            GLES20.glEnableVertexAttribArray(a); GLES20.glEnableVertexAttribArray(c); GLES20.glDrawArrays(GLES20.GL_POINTS, 0, lightN); GLES20.glDisableVertexAttribArray(a); GLES20.glDisableVertexAttribArray(c) }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        val sc = screen; val w = words
        if (sc != null && w != null) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            if (w !== shown) { if (tex == 0) { val id = IntArray(1); GLES20.glGenTextures(1, id, 0); tex = id[0] }; GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
                val b = paint(w); GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0); b.recycle(); shown = w } else GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glUseProgram(screenProg); GLES20.glUniformMatrix4fv(u(screenProg, "m"), 1, false, mvp, 0); GLES20.glUniform1i(u(screenProg, "s"), 0); GLES20.glUniform1f(u(screenProg, "t"), t % 100f)
            val a = at(screenProg, "p"); val c = at(screenProg, "q"); sc.position(0); GLES20.glVertexAttribPointer(a, 3, GLES20.GL_FLOAT, false, 20, sc); sc.position(3); GLES20.glVertexAttribPointer(c, 2, GLES20.GL_FLOAT, false, 20, sc)
            GLES20.glEnableVertexAttribArray(a); GLES20.glEnableVertexAttribArray(c); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4); GLES20.glDisableVertexAttribArray(a); GLES20.glDisableVertexAttribArray(c)
        }
        GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_DEPTH_TEST)
    }

    private companion object {
        val PAINT = arrayOf(floatArrayOf(0.85f, 0.25f, 0.30f), floatArrayOf(0.20f, 0.65f, 0.85f), floatArrayOf(0.95f, 0.70f, 0.20f), floatArrayOf(0.55f, 0.35f, 0.85f), floatArrayOf(0.30f, 0.75f, 0.45f), floatArrayOf(0.85f, 0.85f, 0.90f), floatArrayOf(0.90f, 0.45f, 0.65f), floatArrayOf(0.95f, 0.45f, 0.15f))
        val GLASS = floatArrayOf(0.35f, 0.55f, 0.70f); val HEAD = floatArrayOf(1f, 0.78f, 0.40f); val TAIL = floatArrayOf(1f, 0.15f, 0.12f)
        // bobbing on the spot, more when it gets exciting. c.w = each ship's own beat
        const val BOB = "float bob(float h){ return sin(k.x*(1.3+h)+h*40.0)*(0.0015+0.0030*k.y)+abs(sin(k.x*7.0+h*30.0))*0.010*max(0.0,k.y-0.4); }"
        const val SHIP_V = "uniform mat4 m; uniform vec2 k; attribute vec3 p; attribute vec3 n; attribute vec4 c; varying vec3 v; $BOB void main(){ gl_Position=m*vec4(p.x,p.y+bob(c.w),p.z,1.0); float l=abs(dot(n,vec3(0.30,0.85,0.43))); v=c.rgb*(0.22+0.62*l); }"
        const val SHIP_F = "precision mediump float; varying vec3 v; void main(){ gl_FragColor=vec4(v,1.0); }"
        // headlights (c.w over 1) flash in their own time when it gets exciting
        const val LIGHT_V = "uniform mat4 m; uniform vec4 k; attribute vec4 p; attribute vec4 c; varying vec3 v; $BOB void main(){ float head=step(1.0,c.w); float h=c.w-head; gl_Position=m*vec4(p.x,p.y+bob(h),p.z,1.0); float on=step(0.45,fract(k.x*(2.2+2.0*h)+h*17.0)); float a=mix(0.55,mix(0.40,0.12+0.78*on,smoothstep(0.25,0.7,k.y)),head); gl_PointSize=clamp(p.w*(1.0+0.35*head*on*smoothstep(0.25,0.7,k.y))*k.z/max(gl_Position.w,0.0001),1.5,k.w); v=c.rgb*a; }"
        const val LIGHT_F = "precision mediump float; varying vec3 v; void main(){ vec2 q=gl_PointCoord*2.0-1.0; float d=dot(q,q); if(d>1.0) discard; float g=1.0-d; gl_FragColor=vec4(v*g*g*g+vec3(0.22)*v.r*pow(g,12.0),1.0); }"
        const val SCREEN_V = "uniform mat4 m; attribute vec3 p; attribute vec2 q; varying vec2 v; void main(){ v=q; gl_Position=m*vec4(p,1.0); }"
        const val SCREEN_F = "precision mediump float; uniform sampler2D s; uniform float t; varying vec2 v; void main(){ vec2 q=v; if(!gl_FrontFacing) q.x=1.0-q.x; vec4 c=texture2D(s,q); float l=0.92+0.08*sin(q.y*180.0-t*6.0); gl_FragColor=vec4(c.rgb*l*1.1,c.a); }"
    }
}
