package com.metavitae.impossiblerace

import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import com.metavitae.impossiblerace.engine.Cosmos
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * The sky over the track: the Sun (a real NOAA GOES-19 SUVI picture made to look round and alive) and the planet.
 * The Sun is one textured square that always faces you. Its shader treats the disc as a ball turning slowly
 * (features slide and squeeze at the edge), adds a faint boil and a breathing corona. That is all one draw: cheap.
 * The planet is a smooth ball lit from the Sun, with soft bands, a thin atmosphere rim and, on some planets, rings.
 * Everything is in board units, far behind the track. Drawn first, so the track is always on top.
 */
class Sky(private val sizeX: Float) {
    var sun: Cosmos.Sun? = null
    var planet: Cosmos.Planet? = null
    /** 0..1: how dark the eclipse is right now (the disc goes black, the corona stays: a real eclipse look). */
    @Volatile var eclipse = 0f

    private var sunProg = 0; private var planetProg = 0; private var ringProg = 0
    private var tex = 0
    private lateinit var quad: FloatBuffer
    private lateinit var sphere: FloatBuffer; private var sphereN = 0
    private lateinit var ringBuf: FloatBuffer; private var ringN = 0
    private val big = max(sizeX, 1f)
    /** Where they hang (board units, from the board's middle). */
    private val sunAt: FloatArray
    private val planetAt: FloatArray
    private val sunR = 0.50f * big          // the disc's radius
    private val planetR = 0.32f * big

    init {
        val cx = sizeX / 2f; val cz = 0.5f
        // far beyond the board, low: the cameras look down at the track, so a Sun high up would never be seen.
        // It rises over the far edge in the track view and sits near the horizon in chase and 1st person.
        sunAt = floatArrayOf(cx - 1.38f * big, -0.35f * big, cz - 1.97f * big)
        planetAt = floatArrayOf(cx - 2.3f * big, -0.20f * big, cz - 0.55f * big)
    }

    fun init(bitmap: Bitmap?) {
        tex = 0; uP = -1   // a fresh drawing context (also after the phone took it away)
        sunProg = Gl.program(
            "uniform mat4 P; uniform vec3 C; uniform float H; attribute vec2 q; varying vec2 uv; void main(){ uv=vec2(q.x*0.5+0.5, 0.5-q.y*0.5); gl_Position=P*vec4(C+vec3(q*H,0.0),1.0); }",
            """precision mediump float; uniform sampler2D s; uniform float t; uniform float R; uniform float e; uniform vec3 sc; varying vec2 uv;
            void main(){
              vec2 p=(uv-0.5)/R; float r2=dot(p,p); vec3 col;
              if(r2<1.0){
                float z=sqrt(1.0-r2); float a=0.22*sin(t*0.035);
                vec3 n=vec3(p.x*cos(a)+z*sin(a), p.y, abs(-p.x*sin(a)+z*cos(a)));
                vec2 u=0.5+n.xy*R;
                col=texture2D(s,u).rgb;
                float boil=0.93+0.07*sin(u.x*70.0+t*0.9)*sin(u.y*64.0-t*0.7);
                col*=boil*(0.80+0.20*z)*(1.0-0.92*e);
              } else {
                float r=sqrt(r2); float ang=atan(p.y,p.x);
                float breathe=0.88+0.12*sin(ang*6.0+t*0.35+r*4.0);
                col=texture2D(s,uv).rgb*breathe*(1.0+0.6*e);
                col+=sc*0.10*exp(-(r-1.0)*3.0)*(1.0+e);
              }
              gl_FragColor=vec4(col,1.0);
            }""")
        planetProg = Gl.program(
            "uniform mat4 M; uniform mat4 MV; attribute vec3 p; varying vec3 vn; varying vec3 vo; void main(){ vo=p; vn=(MV*vec4(p,0.0)).xyz; gl_Position=M*vec4(p,1.0); }",
            """precision mediump float; uniform vec3 c; uniform vec3 b; uniform vec3 L; uniform vec3 sc; uniform float e; uniform float t; varying vec3 vn; varying vec3 vo;
            void main(){
              vec3 N=normalize(vn);
              float band=0.5+0.5*sin(vo.y*13.0+sin(vo.x*4.0+t*0.05)*1.8+vo.z*2.0);
              vec3 base=mix(c,b,band*0.7);
              float d=max(dot(N,normalize(L)),0.0)*(1.0-0.8*e);
              float rim=pow(1.0-abs(N.z),3.0);
              vec3 col=base*(0.06+0.94*d)+mix(c,sc,0.5)*rim*0.55*(0.3+0.7*d);
              gl_FragColor=vec4(col,1.0);
            }""")
        ringProg = Gl.program(
            "uniform mat4 M; attribute vec3 p; attribute float a; varying float va; void main(){ va=a; gl_Position=M*vec4(p,1.0); }",
            "precision mediump float; uniform vec3 c; varying float va; void main(){ gl_FragColor=vec4(c*va,va); }")

        quad = buf(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        // a smooth ball (unit radius): 24 around x 16 up
        val sp = ArrayList<Float>(); val nu = 24; val nv = 16
        fun v(i: Int, j: Int) { val th = 2 * PI * i / nu; val ph = PI * j / nv - PI / 2
            sp.add((cos(ph) * cos(th)).toFloat()); sp.add(sin(ph).toFloat()); sp.add((cos(ph) * sin(th)).toFloat()) }
        for (j in 0 until nv) for (i in 0 until nu) { v(i, j); v(i + 1, j); v(i + 1, j + 1); v(i, j); v(i + 1, j + 1); v(i, j + 1) }
        sphere = buf(sp.toFloatArray()); sphereN = sp.size / 3
        // rings: flat bands, brighter in the middle (x, y, z, brightness)
        val rg = ArrayList<Float>(); val n = 64
        for (i in 0 until n) for (k in 0 until 3) {
            val r0 = 1.45f + k * 0.28f; val r1 = r0 + 0.22f; val a0 = 2 * PI * i / n; val a1 = 2 * PI * (i + 1) / n
            val br = floatArrayOf(0.35f, 0.55f, 0.25f)[k]
            fun p(r: Float, a: Double, bb: Float) { rg.add(r * cos(a).toFloat()); rg.add(0f); rg.add(r * sin(a).toFloat()); rg.add(bb) }
            p(r0, a0, br * 0.4f); p(r1, a0, br); p(r1, a1, br); p(r0, a0, br * 0.4f); p(r1, a1, br); p(r0, a1, br * 0.4f)
        }
        ringBuf = buf(rg.toFloatArray()); ringN = rg.size / 4

        upload(bitmap)
    }

    /** How many Sun pictures reached the graphics chip (the test counts them). */
    @Volatile var loaded = 0
    /** Put a Sun picture on the chip (drawing thread only). */
    fun upload(bitmap: Bitmap?) {
        if (bitmap != null) {
            if (tex == 0) { val t = IntArray(1); GLES20.glGenTextures(1, t, 0); tex = t[0] }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
            bitmap.recycle()
            loaded++
        }
    }

    private val mv = FloatArray(16); private val mvp = FloatArray(16); private val invV = FloatArray(16); private val proj = FloatArray(16)
    private val bm = FloatArray(16); private val c4 = FloatArray(4); private val e4 = FloatArray(4); private val m2 = FloatArray(16); private val l4 = FloatArray(4); private val lw = FloatArray(4)
    private var uP = -1; private var uC = -1; private var uH = -1; private var uT = -1; private var uR = -1; private var uE = -1; private var uSc = -1; private var aQ = -1

    /** Draw the sky (call before the track). model: board → world, view and vp as for the track. */
    fun draw(model: FloatArray, view: FloatArray, vp: FloatArray, t: Float) {
        val s = sun ?: return
        if (sunProg == 0) return
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glDisable(GLES20.GL_CULL_FACE); GLES20.glEnable(GLES20.GL_BLEND)
        // proj = vp * view^-1 (the scene only hands over vp and view)
        if (!Matrix.invertM(invV, 0, view, 0)) return
        Matrix.multiplyMM(proj, 0, vp, 0, invV, 0)
        Matrix.multiplyMM(mv, 0, view, 0, model, 0)
        val scale = kotlin.math.sqrt(mv[0] * mv[0] + mv[1] * mv[1] + mv[2] * mv[2])
        planet?.let { drawPlanet(it, s, model, view, vp, scale, t) }
        // the Sun: a square facing you, the real picture on it (additive: black = see-through)
        c4[0] = sunAt[0]; c4[1] = sunAt[1]; c4[2] = sunAt[2]; c4[3] = 1f
        Matrix.multiplyMV(e4, 0, mv, 0, c4, 0)
        if (e4[2] > -0.01f) return   // behind you
        GLES20.glUseProgram(sunProg)
        if (uP < 0) { uP = GLES20.glGetUniformLocation(sunProg, "P"); uC = GLES20.glGetUniformLocation(sunProg, "C"); uH = GLES20.glGetUniformLocation(sunProg, "H")
            uT = GLES20.glGetUniformLocation(sunProg, "t"); uR = GLES20.glGetUniformLocation(sunProg, "R"); uE = GLES20.glGetUniformLocation(sunProg, "e")
            uSc = GLES20.glGetUniformLocation(sunProg, "sc"); aQ = GLES20.glGetAttribLocation(sunProg, "q") }
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(sunProg, "s"), 0)
        GLES20.glUniformMatrix4fv(uP, 1, false, proj, 0)
        GLES20.glUniform3f(uC, e4[0], e4[1], e4[2])
        // the picture is 1 wide; the disc's radius in it is 0.335 of that
        GLES20.glUniform1f(uH, sunR * scale / 0.67f)
        GLES20.glUniform1f(uT, t); GLES20.glUniform1f(uR, 0.335f); GLES20.glUniform1f(uE, eclipse)
        GLES20.glUniform3f(uSc, s.color[0], s.color[1], s.color[2])
        quad.position(0); GLES20.glVertexAttribPointer(aQ, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glEnableVertexAttribArray(aQ); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4); GLES20.glDisableVertexAttribArray(aQ)
    }

    private fun drawPlanet(p: Cosmos.Planet, s: Cosmos.Sun, model: FloatArray, view: FloatArray, vp: FloatArray, scale: Float, t: Float) {
        System.arraycopy(model, 0, m2, 0, 16)
        Matrix.translateM(m2, 0, planetAt[0], planetAt[1], planetAt[2])
        Matrix.rotateM(m2, 0, 18f, 0f, 0f, 1f)
        Matrix.rotateM(m2, 0, t * 2f, 0f, 1f, 0f)
        Matrix.scaleM(m2, 0, planetR, planetR, planetR)
        Matrix.multiplyMM(mvp, 0, vp, 0, m2, 0)
        Matrix.multiplyMM(mv, 0, view, 0, m2, 0)
        // light from the Sun, in eye space
        lw[0] = sunAt[0] - planetAt[0]; lw[1] = sunAt[1] - planetAt[1]; lw[2] = sunAt[2] - planetAt[2]; lw[3] = 0f
        Matrix.multiplyMM(bm, 0, view, 0, model, 0); Matrix.multiplyMV(l4, 0, bm, 0, lw, 0)
        GLES20.glUseProgram(planetProg)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(planetProg, "M"), 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(planetProg, "MV"), 1, false, mv, 0)
        GLES20.glUniform3f(GLES20.glGetUniformLocation(planetProg, "c"), p.color[0], p.color[1], p.color[2])
        GLES20.glUniform3f(GLES20.glGetUniformLocation(planetProg, "b"), p.band[0], p.band[1], p.band[2])
        GLES20.glUniform3f(GLES20.glGetUniformLocation(planetProg, "L"), l4[0], l4[1], l4[2])
        GLES20.glUniform3f(GLES20.glGetUniformLocation(planetProg, "sc"), s.color[0], s.color[1], s.color[2])
        GLES20.glUniform1f(GLES20.glGetUniformLocation(planetProg, "e"), eclipse)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(planetProg, "t"), t)
        val pa = GLES20.glGetAttribLocation(planetProg, "p")
        sphere.position(0); GLES20.glVertexAttribPointer(pa, 3, GLES20.GL_FLOAT, false, 0, sphere)
        GLES20.glEnableVertexAttribArray(pa); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, sphereN); GLES20.glDisableVertexAttribArray(pa)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glEnable(GLES20.GL_BLEND)
        if (p.rings) {
            System.arraycopy(model, 0, m2, 0, 16)
            Matrix.translateM(m2, 0, planetAt[0], planetAt[1], planetAt[2]); Matrix.rotateM(m2, 0, 18f, 0f, 0f, 1f); Matrix.rotateM(m2, 0, 12f, 1f, 0f, 0f)
            Matrix.scaleM(m2, 0, planetR, planetR, planetR)
            Matrix.multiplyMM(mvp, 0, vp, 0, m2, 0)
            GLES20.glUseProgram(ringProg); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(ringProg, "M"), 1, false, mvp, 0)
            GLES20.glUniform3f(GLES20.glGetUniformLocation(ringProg, "c"), p.band[0] * 0.9f + 0.1f, p.band[1] * 0.9f + 0.1f, p.band[2] * 0.9f + 0.1f)
            val ra = GLES20.glGetAttribLocation(ringProg, "p"); val rb = GLES20.glGetAttribLocation(ringProg, "a")
            ringBuf.position(0); GLES20.glVertexAttribPointer(ra, 3, GLES20.GL_FLOAT, false, 16, ringBuf)
            ringBuf.position(3); GLES20.glVertexAttribPointer(rb, 1, GLES20.GL_FLOAT, false, 16, ringBuf)
            GLES20.glEnableVertexAttribArray(ra); GLES20.glEnableVertexAttribArray(rb)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, ringN)
            GLES20.glDisableVertexAttribArray(ra); GLES20.glDisableVertexAttribArray(rb)
        }
    }

    private fun buf(a: FloatArray): FloatBuffer = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); position(0) }
}
