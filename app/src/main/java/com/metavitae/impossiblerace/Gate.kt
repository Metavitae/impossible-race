package com.metavitae.impossiblerace

import android.opengl.GLES20
import android.opengl.Matrix
import com.metavitae.impossiblerace.engine.Track
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The glowing arch over the start and finish line (founder, Dec 26): three start lights on its top (red, yellow, green), bulbs that run
 * along it, a checkered line on the road, and two checkered flags that come out for the last lap and wave at the finish. GL thread only
 * (the lamp, the colour and the flags may be set from anywhere).
 */
class Gate(private val track: Track) {
    /** 3 red, 2 yellow, 1 and 0 green, -1 all dark. */
    @Volatile var lamp = -1
    /** The arch's own colour, and how wildly its bulbs run (0..1). */
    @Volatile var colour = floatArrayOf(0.45f, 0.75f, 1f)
    @Volatile var wild = 0f
    /** The checkered flags are out. */
    @Volatile var flags = false

    private var built = false; private var high = 0f; private var tube: FloatBuffer? = null; private var tubeN = 0; private var bulbs: FloatBuffer? = null; private val row = FloatArray((BULBS * 2 + 6) * 8)
    private var cloth: FloatBuffer? = null; private var clothN = 0; private var floor: FloatBuffer? = null
    private var tubeProg = 0; private var dotProg = 0; private var clothProg = 0
    fun fresh() { tubeProg = 0; dotProg = 0; clothProg = 0 }
    private val q = track.pose(track.wrap(AT), 0f); private val fx = cos(q[3]); private val fz = sin(q[3]); private val sx = -fz; private val sz = fx   // forward, and to the side
    private val wide = Track.HALF_W + 0.022f
    /** A spot on the arch, a = 0 one foot .. 1 the other. */
    private fun spot(a: Float): FloatArray { val g = a * PI.toFloat(); val c = cos(g); val x = wide * (if (c < 0) -1f else 1f) * kotlin.math.abs(c).pow(0.55f); val y = high * sin(g).coerceAtLeast(0f).pow(0.55f); return floatArrayOf(q[0] + sx * x, q[1] + y, q[2] + sz * x) }
    private fun pack(l: List<Float>): FloatBuffer { val b = ByteBuffer.allocateDirect(maxOf(4, l.size * 4)).order(ByteOrder.nativeOrder()).asFloatBuffer(); for (v in l) b.put(v); b.position(0); return b }
    private fun build() {
        built = true
        // as high as the road above allows; no arch at all where there is no room for ships under it
        var room = 0.23f; var s = 0f
        while (s < track.length()) { val p = track.pose(s, 0f); val dx = p[0] - q[0]; val dz = p[2] - q[2]; if (p[1] > q[1] + 0.03f && dx * dx + dz * dz < (wide + Track.HALF_W) * (wide + Track.HALF_W)) room = minOf(room, p[1] - q[1] - 0.03f); s += 0.05f }
        high = room; if (high < 0.10f) { high = 0f; return }
        val l = ArrayList<Float>(); val n = 40; val r = 0.0075f
        fun ring(i: Int, k: Int): FloatArray { val c = spot(i / n.toFloat()); val b = spot((i + 1).coerceAtMost(n) / n.toFloat()); val a = spot((i - 1).coerceAtLeast(0) / n.toFloat()); var ux = b[0] - a[0]; var uy = b[1] - a[1]; var uz = b[2] - a[2]; val d = sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(1e-6f); ux /= d; uy /= d; uz /= d
            // across the tube: the road's forward, and what stands square on both
            val vx = uy * fz; val vy = uz * fx - ux * fz; val vz = -uy * fx; val g = k * 2f * PI.toFloat() / 6f; val co = cos(g); val si = sin(g); val nx = fx * co + vx * si; val ny = vy * si; val nz = fz * co + vz * si
            return floatArrayOf(c[0] + nx * r, c[1] + ny * r, c[2] + nz * r, nx, ny, nz) }
        for (i in 0 until n) for (k in 0 until 6) { val a = ring(i, k); val b = ring(i + 1, k); val c = ring(i + 1, k + 1); val d = ring(i, k + 1); for (v in arrayOf(a, b, c, a, c, d)) for (f in v) l.add(f) }
        tube = pack(l); tubeN = l.size / 6
        // the flags: a fine sheet each, moved in the shader (u from the pole out, v from the top down, side)
        val w = ArrayList<Float>(); for (side in floatArrayOf(-1f, 1f)) for (i in 0 until 12) for (j in 0 until 6) { fun v(a: Int, b: Int) { w.add(a / 12f); w.add(b / 6f); w.add(side) }; v(i, j); v(i + 1, j); v(i + 1, j + 1); v(i, j); v(i + 1, j + 1); v(i, j + 1) }
        cloth = pack(w); clothN = w.size / 3
        // the checkered line on the road (same sheet idea, side 0)
        floor = pack(listOf(0f, 0f, 0f, 1f, 0f, 0f, 1f, 1f, 0f, 0f, 0f, 0f, 1f, 1f, 0f, 0f, 1f, 0f))
        bulbs = ByteBuffer.allocateDirect(row.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    }

    private val mvp = FloatArray(16); private val port = IntArray(4); private var out = 0f; private var lastT = -1f; private val shown = floatArrayOf(0.45f, 0.75f, 1f)
    fun draw(m: FloatArray, vp: FloatArray, t: Float, main: Boolean) {
        if (!built) build()
        if (high == 0f) return
        if (tubeProg == 0) { tubeProg = Gl.program(TUBE_V, TUBE_F); dotProg = Gl.program(DOT_V, DOT_F); clothProg = Gl.program(CLOTH_V, CLOTH_F) }
        val c = when (lamp) { 3 -> RED; 2 -> YELLOW; 1, 0 -> GREEN; else -> colour }
        if (main) { val dt = if (lastT < 0f) 0f else (t - lastT).coerceIn(0f, 0.1f); lastT = t; out += ((if (flags) 1f else 0f) - out) * (1f - exp(-dt * 3f)); for (i in 0..2) shown[i] += (c[i] - shown[i]) * (1f - exp(-dt * 10f)) }
        Matrix.multiplyMM(mvp, 0, vp, 0, m, 0)
        fun at(p: Int, n: String) = GLES20.glGetAttribLocation(p, n)
        fun u(p: Int, n: String) = GLES20.glGetUniformLocation(p, n)
        GLES20.glDisable(GLES20.GL_CULL_FACE); GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_BLEND)
        val pulse = 0.85f + 0.15f * sin(t * (4f + 10f * wild))
        GLES20.glUseProgram(tubeProg); GLES20.glUniformMatrix4fv(u(tubeProg, "m"), 1, false, mvp, 0); GLES20.glUniform3f(u(tubeProg, "c"), shown[0] * pulse, shown[1] * pulse, shown[2] * pulse)
        val tb = tube!!; val a = at(tubeProg, "p"); val n = at(tubeProg, "n"); tb.position(0); GLES20.glVertexAttribPointer(a, 3, GLES20.GL_FLOAT, false, 24, tb); tb.position(3); GLES20.glVertexAttribPointer(n, 3, GLES20.GL_FLOAT, false, 24, tb)
        GLES20.glEnableVertexAttribArray(a); GLES20.glEnableVertexAttribArray(n); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, tubeN); GLES20.glDisableVertexAttribArray(a); GLES20.glDisableVertexAttribArray(n)
        GLES20.glUseProgram(clothProg); GLES20.glUniformMatrix4fv(u(clothProg, "m"), 1, false, mvp, 0); GLES20.glUniform3f(u(clothProg, "o"), q[0], q[1], q[2]); GLES20.glUniform4f(u(clothProg, "d"), fx, fz, wide, high); GLES20.glUniform3f(u(clothProg, "k"), t % 1000f, out, Track.HALF_W)
        val cl = at(clothProg, "q"); GLES20.glEnableVertexAttribArray(cl)
        fun sheet(b: FloatBuffer, count: Int) { b.position(0); GLES20.glVertexAttribPointer(cl, 3, GLES20.GL_FLOAT, false, 12, b); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, count) }
        sheet(floor!!, 6); if (out > 0.03f) sheet(cloth!!, clothN); GLES20.glDisableVertexAttribArray(cl)
        // the bulbs and the three lamps
        GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glDepthMask(false); GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, port, 0)
        var k = 0
        fun dot(x: Float, y: Float, z: Float, size: Float, r: Float, g: Float, b: Float, solid: Float) { row[k] = x; row[k + 1] = y; row[k + 2] = z; row[k + 3] = size; row[k + 4] = r; row[k + 5] = g; row[k + 6] = b; row[k + 7] = solid; k += 8 }
        for (i in 0 until BULBS) { val p = spot((i + 0.5f) / BULBS); val run = 0.35f + 0.65f * (0.5f + 0.5f * sin(i * 0.9f - t * (3f + 14f * wild))).pow(3f); val w = 0.35f * run; dot(p[0] - fx * 0.008f, p[1], p[2] - fz * 0.008f, 0.040f, (shown[0] + w) * run, (shown[1] + w) * run, (shown[2] + w) * run, 0f) }
        for (i in 0..2) { val col = LAMPS[i]; val on = lamp >= 0 && (if (lamp == 0) 1 else lamp) == 3 - i; val x = (i - 1) * 0.062f; val y = q[1] + high + 0.036f; val px = q[0] - sx * -x - fx * 0.014f; val pz = q[2] - sz * -x - fz * 0.014f
            dot(px, y, pz, 0.058f, 0.05f, 0.05f, 0.09f, 1f); val b = if (on) 1f else 0.14f; dot(px - fx * 0.002f, y, pz - fz * 0.002f, 0.046f, col[0] * b, col[1] * b, col[2] * b, 1f); if (on) dot(px - fx * 0.004f, y, pz - fz * 0.004f, 0.17f, col[0] * 0.8f, col[1] * 0.8f, col[2] * 0.8f, 0f) }
        val bb = bulbs!!; bb.position(0); bb.put(row, 0, k); val scale = sqrt(m[0] * m[0] + m[1] * m[1] + m[2] * m[2]); val focal = sqrt(vp[1] * vp[1] + vp[5] * vp[5] + vp[9] * vp[9])
        GLES20.glUseProgram(dotProg); GLES20.glUniformMatrix4fv(u(dotProg, "m"), 1, false, mvp, 0); GLES20.glUniform2f(u(dotProg, "k"), focal * port[3] * 0.5f * scale, port[3] * 0.30f)
        val dp = at(dotProg, "p"); val dc = at(dotProg, "c"); bb.position(0); GLES20.glVertexAttribPointer(dp, 4, GLES20.GL_FLOAT, false, 32, bb); bb.position(4); GLES20.glVertexAttribPointer(dc, 4, GLES20.GL_FLOAT, false, 32, bb)
        GLES20.glEnableVertexAttribArray(dp); GLES20.glEnableVertexAttribArray(dc); GLES20.glDrawArrays(GLES20.GL_POINTS, 0, k / 8); GLES20.glDisableVertexAttribArray(dp); GLES20.glDisableVertexAttribArray(dc)
        GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_DEPTH_TEST)
    }

    private companion object {
        const val AT = 0.04f; const val BULBS = 34
        val RED = floatArrayOf(1f, 0.12f, 0.10f); val YELLOW = floatArrayOf(1f, 0.78f, 0.10f); val GREEN = floatArrayOf(0.15f, 1f, 0.35f); val LAMPS = arrayOf(RED, YELLOW, GREEN)
        const val TUBE_V = "uniform mat4 m; attribute vec3 p; attribute vec3 n; varying float l; void main(){ gl_Position=m*vec4(p,1.0); l=0.55+0.45*abs(dot(n,vec3(0.30,0.80,0.52))); }"
        const val TUBE_F = "precision mediump float; uniform vec3 c; varying float l; void main(){ gl_FragColor=vec4(c*l+vec3(0.12)*l,1.0); }"
        // side 0 = the line on the road; -1 and 1 = the flags, on poles at the arch's feet, waving outwards
        const val CLOTH_V = "uniform mat4 m; uniform vec3 o; uniform vec4 d; uniform vec3 k; attribute vec3 q; varying vec3 v; void main(){ vec3 p; float shade=1.0; if(q.z==0.0){ float x=(q.x*2.0-1.0)*k.z; float f=(q.y-0.5)*0.045; p=vec3(o.x-d.y*x+d.x*f,o.y+0.003,o.z+d.x*x+d.y*f); } else { float w=q.x*0.21*k.y; float a=k.x*7.0-q.x*7.5+q.z; float b=sin(a)*0.022*q.x*k.y; float x=q.z*(d.z+0.004+w); p=vec3(o.x-d.y*x+d.x*b,o.y+max(d.w,0.13)+0.045-q.y*0.13+sin(a*0.7)*0.008*q.x,o.z+d.x*x+d.y*b); shade=0.72+0.28*cos(a); } v=vec3(q.x,q.y,q.z==0.0?0.0:shade); gl_Position=m*vec4(p,1.0); }"
        const val CLOTH_F = "precision mediump float; varying vec3 v; void main(){ vec2 n=v.z==0.0?vec2(16.0,2.0):vec2(7.0,4.0); float c=mod(floor(v.x*n.x)+floor(v.y*n.y),2.0); float s=v.z==0.0?0.9:v.z; gl_FragColor=vec4(mix(vec3(0.03),vec3(0.96),c)*s,1.0); }"
        const val DOT_V = "uniform mat4 m; uniform vec2 k; attribute vec4 p; attribute vec4 c; varying vec4 v; void main(){ gl_Position=m*vec4(p.xyz,1.0); gl_PointSize=clamp(p.w*k.x/max(gl_Position.w,0.0001),1.5,k.y); v=c; }"
        const val DOT_F = "precision mediump float; varying vec4 v; void main(){ vec2 q=gl_PointCoord*2.0-1.0; float d=dot(q,q); if(d>1.0) discard; float g=1.0-d; float a=v.a*smoothstep(0.0,0.15,g); float s=mix(g*g*g,(0.75+0.25*g)*a,v.a); gl_FragColor=vec4(v.rgb*s,a); }"
    }
}
