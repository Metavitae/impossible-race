package com.metavitae.impossiblerace

import android.opengl.GLES20
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.cos
import kotlin.math.sin

/** What every 3D film shares (the Suns' films and the planets' presentations): the camera, the stars, the ship in silhouette. */
open class SpaceKit(private val starSize: Float = 1f) {
    protected val view = FloatArray(16); protected val proj = FloatArray(16); protected val vp = FloatArray(16)
    protected val m = FloatArray(16); protected val mvp = FloatArray(16); protected val mv = FloatArray(16)
    protected var aspect = 1.7f
    private var starProg = 0; private var shipProg = 0
    private lateinit var stars: FloatBuffer; private var starN = 0
    /** The painted ships (new look, Dec 23 2026); each film makes its own in its start-up. */
    protected var fleet: Fleet? = null

    protected fun initSpace() {
        starProg = Gl.program("uniform mat4 M; attribute vec4 p; varying float b; void main(){ b=p.w; gl_Position=M*vec4(p.xyz,1.0); gl_PointSize=(1.0+2.2*p.w)*${"%.1f".format(java.util.Locale.US, starSize)}; }",
            "precision mediump float; varying float b; void main(){ vec2 d=gl_PointCoord-0.5; float a=smoothstep(0.5,0.0,length(d)); gl_FragColor=vec4(vec3(0.75+0.25*b),a*(0.35+0.65*b)); }")
        shipProg = Gl.program("uniform mat4 P; uniform mat4 V; uniform vec4 at; attribute vec2 q; varying vec2 d; void main(){ d=q; vec4 e=V*vec4(at.xyz,1.0); e.xy+=q*at.w; gl_Position=P*e; }",
            "precision mediump float; uniform vec3 c; varying vec2 d; void main(){ float g=pow(max(0.0,1.0-length(d)),1.8); gl_FragColor=vec4(c*g,0.0); }")
        val rnd = java.util.Random(7); val st = ArrayList<Float>()
        for (i in 0 until 1600) { val z = rnd.nextFloat() * 2 - 1; val a = rnd.nextFloat() * 6.2832f; val r = kotlin.math.sqrt(1 - z * z)
            st.add(r * cos(a) * 300f); st.add(z * 300f); st.add(r * sin(a) * 300f); st.add(rnd.nextFloat().let { it * it * it }) }
        stars = fb(st.toFloatArray()); starN = st.size / 4
    }
    protected fun fb(a: FloatArray): FloatBuffer = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); position(0) }
    protected fun cam(ex: Float, ey: Float, ez: Float, lx: Float, ly: Float, lz: Float, fov: Float) {
        Matrix.perspectiveM(proj, 0, fov, aspect, 0.05f, 800f)
        Matrix.setLookAtM(view, 0, ex, ey, ez, lx, ly, lz, 0f, 1f, 0f)
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
    }
    protected fun ease(x: Float): Float { val k = x.coerceIn(0f, 1f); return k * k * (3 - 2 * k) }
    protected fun starsDraw() {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        GLES20.glUseProgram(starProg); GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(starProg, "M"), 1, false, vp, 0)
        val a = GLES20.glGetAttribLocation(starProg, "p"); stars.position(0); GLES20.glVertexAttribPointer(a, 4, GLES20.GL_FLOAT, false, 0, stars)
        GLES20.glEnableVertexAttribArray(a); GLES20.glDrawArrays(GLES20.GL_POINTS, 0, starN); GLES20.glDisableVertexAttribArray(a)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
    }
    /** The player's ship crossing a film, in its paint, with its two flames; yaw 0 = flying to the right. */
    protected fun ship(x: Float, y: Float, z: Float, sc: Float, yaw: Float = 0f, rim: FloatArray = GOLD) {
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y, z); Matrix.rotateM(m, 0, yaw - 8f, 0f, 1f, 0f); Matrix.rotateM(m, 0, 4f, 1f, 0f, 0f); Matrix.scaleM(m, 0, sc, sc, sc)
        val f = fleet ?: return; f.draw(Crew.ship - 1, m, view, vp, aspect)
        f.flames(Crew.ship - 1, m, sc) { a, b, c, r -> flame(a, b, c, r * 2.6f, rim); flame(a, b, c, r * 1.2f, WHITE) }
    }
    private val flameQ by lazy { fb(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)) }
    private fun flame(x: Float, y: Float, z: Float, r: Float, c: FloatArray) {
        GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE); GLES20.glUseProgram(shipProg)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(shipProg, "P"), 1, false, proj, 0); GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(shipProg, "V"), 1, false, view, 0)
        GLES20.glUniform4f(GLES20.glGetUniformLocation(shipProg, "at"), x, y, z, r); GLES20.glUniform3f(GLES20.glGetUniformLocation(shipProg, "c"), c[0], c[1], c[2])
        val q = GLES20.glGetAttribLocation(shipProg, "q"); flameQ.position(0); GLES20.glVertexAttribPointer(q, 2, GLES20.GL_FLOAT, false, 0, flameQ)
        GLES20.glEnableVertexAttribArray(q); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4); GLES20.glDisableVertexAttribArray(q)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
    }
    private companion object { val WHITE = floatArrayOf(1f, 1f, 1f); val GOLD = floatArrayOf(1f, 0.75f, 0.3f) }
}
