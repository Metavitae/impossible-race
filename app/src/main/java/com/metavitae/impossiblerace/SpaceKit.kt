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
    private val hull = Models.shipModel(-1).hull

    protected fun initSpace() {
        starProg = Gl.program("uniform mat4 M; attribute vec4 p; varying float b; void main(){ b=p.w; gl_Position=M*vec4(p.xyz,1.0); gl_PointSize=(1.0+2.2*p.w)*${"%.1f".format(java.util.Locale.US, starSize)}; }",
            "precision mediump float; varying float b; void main(){ vec2 d=gl_PointCoord-0.5; float a=smoothstep(0.5,0.0,length(d)); gl_FragColor=vec4(vec3(0.75+0.25*b),a*(0.35+0.65*b)); }")
        shipProg = Gl.program("uniform mat4 M; uniform mat4 MV; attribute vec3 p; attribute vec3 n; varying vec3 vn; void main(){ vn=(MV*vec4(n,0.0)).xyz; gl_Position=M*vec4(p,1.0); }",
            "precision mediump float; uniform vec3 rim; varying vec3 vn; void main(){ vec3 N=normalize(vn); float r=pow(1.0-abs(N.z),4.0); gl_FragColor=vec4(vec3(0.015)+rim*r*1.4,1.0); }")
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
    /** A ship in silhouette, a thin rim of light round it (gold unless told otherwise); yaw 0 = flying to the right. */
    protected fun ship(x: Float, y: Float, z: Float, sc: Float, yaw: Float = 0f, rim: FloatArray = GOLD) {
        GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDisable(GLES20.GL_BLEND)
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y, z); Matrix.rotateM(m, 0, yaw - 8f, 0f, 1f, 0f); Matrix.rotateM(m, 0, 4f, 1f, 0f, 0f); Matrix.scaleM(m, 0, sc, sc, sc)
        Matrix.multiplyMM(mvp, 0, vp, 0, m, 0); Matrix.multiplyMM(mv, 0, view, 0, m, 0)
        GLES20.glUseProgram(shipProg)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(shipProg, "M"), 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(shipProg, "MV"), 1, false, mv, 0)
        GLES20.glUniform3f(GLES20.glGetUniformLocation(shipProg, "rim"), rim[0], rim[1], rim[2])
        val ap = GLES20.glGetAttribLocation(shipProg, "p"); val an = GLES20.glGetAttribLocation(shipProg, "n")
        hull.buf.position(0); GLES20.glVertexAttribPointer(ap, 3, GLES20.GL_FLOAT, false, 24, hull.buf)
        hull.buf.position(3); GLES20.glVertexAttribPointer(an, 3, GLES20.GL_FLOAT, false, 24, hull.buf)
        GLES20.glEnableVertexAttribArray(ap); GLES20.glEnableVertexAttribArray(an)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, hull.count)
        GLES20.glDisableVertexAttribArray(ap); GLES20.glDisableVertexAttribArray(an); hull.buf.position(0)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
    }
    private companion object { val GOLD = floatArrayOf(1f, 0.75f, 0.3f) }
}
