package com.metavitae.impossiblerace

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.media.AudioManager
import android.media.MediaPlayer
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Bundle
import android.view.MotionEvent
import android.view.WindowManager
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * "Kithe presents Six Suns GP" (about 15 s, one tap skips, plays on every app start).
 * Kithe's 3D logo glides in as a black silhouette and stops in front of the Sun: a total eclipse in the shape of a K,
 * the Sun's light blazing round its edges and through its gaps. Then it catches the light in its own colours
 * ("KITHE PRESENTS"), steps back, and the six real Suns (NOAA SUVI pictures) come out one by one in a ring
 * around an eclipse: the game's logo. Then the name. Music: original, played by real orchestral recordings (CC0).
 */
class IntroActivity : Activity() {
    private lateinit var gl: GLSurfaceView
    private var player: MediaPlayer? = null
    private var done = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_FULLSCREEN)
        gl = GLSurfaceView(this)
        gl.setEGLContextClientVersion(2)
        gl.setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        val r = IntroRenderer(this) { runOnUiThread { next() } }
        gl.setRenderer(r)
        gl.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) next(); true }
        setContentView(gl)
        // the music follows the phone: media volume, and nothing when the phone is on silent or vibrate
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (am.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
            player = if (!Settings.music(this)) null else try { MediaPlayer.create(this, R.raw.sixsuns_intro)?.apply { setVolume(0.8f, 0.8f); start() } } catch (e: Exception) { null }
        }
    }

    private fun next() {
        if (done) return
        done = true
        player?.let { p -> try { p.stop(); p.release() } catch (_: Exception) {} }; player = null
        startActivity(Intent(this, HomeActivity::class.java))
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }

    override fun onPause() { super.onPause(); gl.onPause(); if (!done) player?.pause() }
    override fun onResume() { super.onResume(); gl.onResume(); if (!done) player?.start() }
    override fun onDestroy() { super.onDestroy(); player?.release(); player = null }
}

private class IntroRenderer(private val c: Context, private val onEnd: () -> Unit) : GLSurfaceView.Renderer {
    companion object { const val LENGTH = 15.4f }
    private val P = FloatArray(16); private val V = FloatArray(16); private val PV = FloatArray(16)
    private val M = FloatArray(16); private val MVP = FloatArray(16); private val MV = FloatArray(16)
    private var t0 = 0L; private var ended = false; private var aspect = 2f
    // the Kithe logo: 4 parts (stem upper, stem lower, petal upper, petal lower)
    private class Part(val buf: FloatBuffer, val n: Int, val col: FloatArray)
    private val parts = ArrayList<Part>()
    private var meshProg = 0; private var quadProg = 0; private var glowProg = 0; private var flatProg = 0
    private lateinit var quad: FloatBuffer; private lateinit var ring: FloatBuffer; private var ringN = 0
    private val sunTex = IntArray(6); private var texKithe = 0; private var texName = 0; private var texYear = 0
    private val stars = FloatArray(220 * 3)
    private lateinit var starBuf: FloatBuffer

    // sRGB colours of the logo's four parts (from its own material file), a touch brighter for the dark sky
    private val partCol = mapOf("stem-upper" to floatArrayOf(0.20f, 0.56f, 0.64f), "stem-lower" to floatArrayOf(0.12f, 0.38f, 0.52f),
        "petal-upper" to floatArrayOf(0.22f, 0.74f, 0.52f), "petal-lower" to floatArrayOf(0.18f, 0.56f, 0.46f))
    private val sunFiles = listOf("171", "195", "304", "131", "284", "094")
    private val painter = SunPainter()

    override fun onSurfaceCreated(g: GL10?, cfg: EGLConfig?) {
        GLES20.glClearColor(0.008f, 0.010f, 0.025f, 1f)
        meshProg = prog(
            "uniform mat4 MVP; uniform mat4 MV; attribute vec3 p; attribute vec3 n; varying vec3 vn; void main(){ vn=normalize((MV*vec4(n,0.0)).xyz); gl_Position=MVP*vec4(p,1.0); }",
            """precision mediump float; uniform vec3 col; uniform float sil; uniform float rimA; uniform vec3 rimC; uniform float a; varying vec3 vn;
            void main(){ vec3 n=normalize(vn); vec3 L=normalize(vec3(-0.35,0.55,0.75));
              float d=max(dot(n,L),0.0); float sp=pow(max(dot(reflect(-L,n),vec3(0.0,0.0,1.0)),0.0),24.0);
              vec3 lit=col*(0.30+0.85*d)+vec3(0.55)*sp;
              float rim=pow(1.0-abs(n.z),2.2);
              vec3 c=mix(lit,vec3(0.006,0.006,0.012),sil)+rimC*rim*rimA;
              gl_FragColor=vec4(c*a,a); }""")
        quadProg = prog(
            "uniform mat4 MVP; attribute vec2 q; varying vec2 uv; void main(){ uv=vec2(q.x*0.5+0.5,0.5-q.y*0.5); gl_Position=MVP*vec4(q,0.0,1.0); }",
            """precision mediump float; uniform sampler2D s; uniform float a; uniform float rot; uniform float circ; varying vec2 uv;
            void main(){ vec2 d=uv-0.5; float cs=cos(rot), sn=sin(rot); vec2 u=vec2(cs*d.x-sn*d.y, sn*d.x+cs*d.y)+0.5;
              vec4 t=texture2D(s,u); float m=circ>0.5? smoothstep(0.5,0.47,length(d)) : 1.0; gl_FragColor=t*a*m; }""")
        glowProg = prog(
            "uniform mat4 MVP; attribute vec2 q; varying vec2 d; void main(){ d=q; gl_Position=MVP*vec4(q,0.0,1.0); }",
            "precision mediump float; uniform vec3 col; uniform float a; uniform float core; varying vec2 d; void main(){ float r=length(d); float g=pow(max(0.0,1.0-r),2.4); float k=core>0.0? smoothstep(core,core-0.03,r) : 0.0; gl_FragColor=vec4(col*g*a*(1.0-k), 0.0); }")
        flatProg = prog(
            "uniform mat4 MVP; attribute vec3 p; void main(){ gl_Position=MVP*vec4(p,1.0); gl_PointSize=2.0; }",
            "precision mediump float; uniform vec4 col; void main(){ gl_FragColor=col; }")
        quad = fb(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        // a ring-shaped track (annulus), drawn as a triangle strip
        val rv = ArrayList<Float>(); val segs = 120
        for (i in 0..segs) { val a = 2 * PI * i / segs; for (r in floatArrayOf(0.94f, 1.06f)) { rv.add((r * cos(a)).toFloat()); rv.add((r * sin(a)).toFloat()); rv.add(0f) } }
        ring = fb(rv.toFloatArray()); ringN = rv.size / 3
        val rnd = java.util.Random(7)
        for (i in 0 until 220) { stars[i * 3] = (rnd.nextFloat() - 0.5f) * 30f; stars[i * 3 + 1] = (rnd.nextFloat() - 0.5f) * 16f; stars[i * 3 + 2] = -6f - rnd.nextFloat() * 6f }
        starBuf = fb(stars)
        loadKithe()
        painter.init()
        for ((i, f) in sunFiles.withIndex()) sunTex[i] = tex(c.assets.open("suns/sun_$f.jpg").use { BitmapFactory.decodeStream(it) })
        texKithe = tex(textBitmap("KITHE PRESENTS", 54f, Color.argb(255, 236, 240, 235), 0.42f))
        texName = tex(textBitmap("SIX SUNS GP", 120f, Color.argb(255, 246, 241, 232), 0.16f))
        texYear = tex(textBitmap("501 AGP", 56f, Color.argb(255, 214, 190, 128), 0.42f))
        t0 = System.nanoTime()
    }

    override fun onSurfaceChanged(g: GL10?, w: Int, h: Int) {
        GLES20.glViewport(0, 0, w, h); aspect = w / h.toFloat()
        Matrix.perspectiveM(P, 0, 40f, aspect, 0.1f, 60f)
        Matrix.setLookAtM(V, 0, 0f, 0f, 7f, 0f, 0f, 0f, 0f, 1f, 0f)
        Matrix.multiplyMM(PV, 0, P, 0, V, 0)
    }

    private fun e(x: Float) = x.coerceIn(0f, 1f).let { 1f - (1f - it).pow(3) }           // ease out
    private fun io(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }          // ease in-out
    private fun span(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)

    override fun onDrawFrame(g: GL10?) {
        val t = (System.nanoTime() - t0) / 1e9f
        if (t > LENGTH && !ended) { ended = true; onEnd() }
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val fadeAll = 1f - span(t, LENGTH - 0.6f, LENGTH)
        val fadeIn = span(t, 0f, 1.2f)
        // stars
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
        GLES20.glUseProgram(flatProg)
        Matrix.setIdentityM(M, 0); Matrix.multiplyMM(MVP, 0, PV, 0, M, 0)
        u(flatProg, "MVP", MVP); GLES20.glUniform4f(loc(flatProg, "col"), 0.55f * fadeIn * fadeAll, 0.6f * fadeIn * fadeAll, 0.7f * fadeIn * fadeAll, 1f)
        attrib(flatProg, "p", starBuf, 3, 0, 0); GLES20.glDrawArrays(GLES20.GL_POINTS, 0, 220)

        // --- 1. the Sun (gold, 171), and from 8.3 s the eclipse at the centre of the ring ---
        val toRing = io(span(t, 8.3f, 10.0f))                       // 0 = big Sun behind the K, 1 = small eclipse at the ring's centre
        val ringX = -2.35f; val ringR = 1.75f
        val sunX = ringX * toRing; val sunZ = -2f + 2f * toRing
        val sunH = 1.45f + (0.62f - 1.45f) * toRing
        val cover = e(span(t, 1.0f, 5.0f))                          // how far the K has come across
        val eclipseNow = if (t < 8.3f) e(span(t, 3.4f, 5.0f)) * (1f - span(t, 6.0f, 6.9f)) else 0f
        // corona glow (bigger while eclipsed: the light blazes round the K)
        glow(sunX, 0f, sunZ - 0.01f, sunH * (1.9f + 0.6f * eclipseNow), floatArrayOf(1f, 0.72f, 0.28f), (0.55f + 0.9f * eclipseNow) * fadeIn * fadeAll, 0f)
        // Auren, the gold Sun (its real picture); the camera sits at z = 7, so eye space = world - 7 in z
        painter.draw(P, sunX, 0f, sunZ - 7f, sunH * 0.67f, 0, com.metavitae.impossiblerace.engine.Cosmos.SUNS[0].color, t, 0f, fadeIn * fadeAll, sunTex[0])
        // from the ring stage on, the centre Sun is eclipsed (a dark disc, the corona stays)
        val darkDisc = io(span(t, 9.0f, 10.0f))
        if (darkDisc > 0f) {
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            disc(sunX, 0f, sunZ + 0.01f, sunH * 0.62f, darkDisc * fadeAll)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
            glow(sunX, 0f, sunZ + 0.02f, sunH * 0.95f, floatArrayOf(1f, 0.86f, 0.55f), 0.9f * darkDisc * fadeAll, 0.66f)
        }

        // --- 2. the Kithe logo: silhouette across the Sun, then lit, then it steps back ---
        if (t < 10.2f) {
            val kx = -4.6f * (1f - cover)
            // it steps aside (right and away) while the Sun goes left to the ring's centre; fully solid until it is small
            val back = io(span(t, 8.3f, 9.7f))
            val kz = 0f - 7f * back
            val ka = (1f - span(t, 9.3f, 9.8f)) * span(t, 0.9f, 1.6f)
            val sil = 1f - io(span(t, 6.0f, 6.9f))
            val turn = -38f * (1f - cover) + 14f * sin((t - 6.0f).coerceAtLeast(0f) * 1.3f) * span(t, 6.0f, 7.0f)
            // a thin edge of sunlight shows the dark K coming; it blazes in the eclipse
            val rimA = 0.55f * sil * span(t, 0.9f, 2.0f) + 1.6f * eclipseNow + 0.35f * (1f - sil)
            GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            Matrix.setIdentityM(M, 0); Matrix.translateM(M, 0, kx + 4.2f * back, 0.05f + 0.6f * back, kz); Matrix.rotateM(M, 0, turn, 0f, 1f, 0f)
            Matrix.scaleM(M, 0, 1.06f, 1.06f, 1.06f)
            Matrix.multiplyMM(MV, 0, V, 0, M, 0); Matrix.multiplyMM(MVP, 0, PV, 0, M, 0)
            GLES20.glUseProgram(meshProg); u(meshProg, "MVP", MVP); u(meshProg, "MV", MV)
            GLES20.glUniform1f(loc(meshProg, "sil"), sil); GLES20.glUniform1f(loc(meshProg, "rimA"), rimA)
            GLES20.glUniform3f(loc(meshProg, "rimC"), 1f, 0.78f, 0.38f); GLES20.glUniform1f(loc(meshProg, "a"), ka * fadeAll)
            for (p in parts) {
                GLES20.glUniform3fv(loc(meshProg, "col"), 1, p.col, 0)
                attrib(meshProg, "p", p.buf, 3, 24, 0); attrib(meshProg, "n", p.buf, 3, 24, 12)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, p.n)
            }
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            // KITHE PRESENTS
            val ta = io(span(t, 6.3f, 7.0f)) * (1f - io(span(t, 8.2f, 8.9f)))
            if (ta > 0f) textQuad(texKithe, 0f, -1.62f, 0f, 0.20f, ta * fadeAll)
        }

        // --- 3. the six Suns come out one by one on a ring-shaped track (the game's logo) ---
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
        val track = io(span(t, 9.6f, 10.6f))
        if (track > 0f) {
            val spin = (t - 10f) * 3f
            Matrix.setIdentityM(M, 0); Matrix.translateM(M, 0, ringX, 0f, 0f); Matrix.rotateM(M, 0, spin, 0f, 0f, 1f); Matrix.scaleM(M, 0, ringR, ringR, 1f)
            Matrix.multiplyMM(MVP, 0, PV, 0, M, 0)
            GLES20.glUseProgram(flatProg); u(flatProg, "MVP", MVP)
            GLES20.glUniform4f(loc(flatProg, "col"), 0.16f * track * fadeAll, 0.17f * track * fadeAll, 0.22f * track * fadeAll, 1f)
            attrib(flatProg, "p", ring, 3, 0, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, ringN)
            for (i in 0 until 6) {
                val appear = e(span(t, 10.0f + i * 0.4f, 10.0f + i * 0.4f + 0.5f))
                if (appear <= 0f) continue
                val a = Math.toRadians((90.0 - i * 60.0) + spin.toDouble())   // top first, then clockwise: kindest to harshest
                val x = ringX + ringR * cos(a).toFloat(); val y = ringR * sin(a).toFloat()
                // each Sun its own body: size, shape and skin (SunPainter)
                val h = 0.27f * (0.4f + 0.6f * appear)
                glow(x, y, -0.01f, h * 1.6f * SunPainter.SIZE[i].coerceAtLeast(0.6f), sunTint(i), 0.35f * appear * fadeAll, 0f)
                painter.draw(P, x, y, -7f, h, i, com.metavitae.impossiblerace.engine.Cosmos.SUNS[i].color, t, 0f, appear * fadeAll, sunTex[0])
            }
        }

        // --- 4. the name: SIX SUNS GP, 501 AGP ---
        val na = e(span(t, 12.45f, 13.1f))
        if (na > 0f) {
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            val nx = 2.15f; val lift = 0.25f * (1f - na)
            textQuad(texName, nx, 0.38f - lift, 0f, 0.42f, na * fadeAll)
            textQuad(texYear, nx, -0.42f - lift, 0f, 0.17f, e(span(t, 12.8f, 13.5f)) * fadeAll)
        }
    }

    private fun sunTint(i: Int) = when (i) { 0 -> floatArrayOf(1f, 0.72f, 0.2f); 1 -> floatArrayOf(0.9f, 0.55f, 0.25f); 2 -> floatArrayOf(1f, 0.38f, 0.18f)
        3 -> floatArrayOf(0.2f, 0.8f, 0.72f); 4 -> floatArrayOf(0.66f, 0.82f, 1f); else -> floatArrayOf(0.3f, 0.72f, 0.45f) }

    // ---------- drawing helpers ----------
    private fun quadTex(tex: Int, x: Float, y: Float, z: Float, h: Float, a: Float, rot: Float, circle: Boolean) {
        GLES20.glUseProgram(quadProg)
        Matrix.setIdentityM(M, 0); Matrix.translateM(M, 0, x, y, z); Matrix.scaleM(M, 0, h, h, 1f); Matrix.multiplyMM(MVP, 0, PV, 0, M, 0)
        u(quadProg, "MVP", MVP); GLES20.glUniform1f(loc(quadProg, "a"), a); GLES20.glUniform1f(loc(quadProg, "rot"), rot); GLES20.glUniform1f(loc(quadProg, "circ"), if (circle) 1f else 0f)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex); GLES20.glUniform1i(loc(quadProg, "s"), 0)
        attrib(quadProg, "q", quad, 2, 0, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
    private val texAspect = HashMap<Int, Float>()
    private fun textQuad(tex: Int, x: Float, y: Float, z: Float, h: Float, a: Float) {
        GLES20.glUseProgram(quadProg)
        val w = h * (texAspect[tex] ?: 1f)
        Matrix.setIdentityM(M, 0); Matrix.translateM(M, 0, x, y, z); Matrix.scaleM(M, 0, w, h, 1f); Matrix.multiplyMM(MVP, 0, PV, 0, M, 0)
        u(quadProg, "MVP", MVP); GLES20.glUniform1f(loc(quadProg, "a"), a); GLES20.glUniform1f(loc(quadProg, "rot"), 0f); GLES20.glUniform1f(loc(quadProg, "circ"), 0f)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex); GLES20.glUniform1i(loc(quadProg, "s"), 0)
        attrib(quadProg, "q", quad, 2, 0, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
    private fun glow(x: Float, y: Float, z: Float, r: Float, col: FloatArray, a: Float, core: Float) {
        GLES20.glUseProgram(glowProg)
        Matrix.setIdentityM(M, 0); Matrix.translateM(M, 0, x, y, z); Matrix.scaleM(M, 0, r, r, 1f); Matrix.multiplyMM(MVP, 0, PV, 0, M, 0)
        u(glowProg, "MVP", MVP); GLES20.glUniform3fv(loc(glowProg, "col"), 1, col, 0); GLES20.glUniform1f(loc(glowProg, "a"), a); GLES20.glUniform1f(loc(glowProg, "core"), core)
        attrib(glowProg, "q", quad, 2, 0, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
    /** A dark disc (the Moon in front of the Sun): drawn with the glow shader's core, black. */
    private fun disc(x: Float, y: Float, z: Float, r: Float, a: Float) {
        GLES20.glUseProgram(flatProg)
        Matrix.setIdentityM(M, 0); Matrix.translateM(M, 0, x, y, z); Matrix.scaleM(M, 0, r, r, 1f); Matrix.multiplyMM(MVP, 0, PV, 0, M, 0)
        u(flatProg, "MVP", MVP); GLES20.glUniform4f(loc(flatProg, "col"), 0f, 0f, 0.004f * a, a)
        attrib(flatProg, "p", discBuf, 3, 0, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_FAN, 0, 50)
    }

    private val discBuf: FloatBuffer by lazy { val n = 48; val v = FloatArray((n + 2) * 3); for (i in 0..n) { val an = 2 * PI * i / n; v[(i + 1) * 3] = cos(an).toFloat(); v[(i + 1) * 3 + 1] = sin(an).toFloat() }; fb(v) }

    private fun textBitmap(s: String, size: Float, color: Int, spacing: Float): Bitmap {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); letterSpacing = spacing }
        val w = (p.measureText(s) + size).toInt(); val h = (size * 1.5f).toInt()
        val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(bm).drawText(s, size / 2f, size * 1.08f, p)
        bmAspect = w / h.toFloat()
        return bm
    }
    private var bmAspect = 1f

    private fun loadKithe() {
        val bytes = c.assets.open("kithe_logo.bin").use { it.readBytes() }
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val nParts = bb.int
        repeat(nParts) {
            val nameLen = bb.int; val nb = ByteArray(nameLen); bb.get(nb); val name = String(nb)
            val nv = bb.int; val f = FloatArray(nv * 6); for (i in f.indices) f[i] = bb.float
            parts.add(Part(fb(f), nv, partCol[name] ?: floatArrayOf(0.3f, 0.6f, 0.5f)))
        }
    }
    private fun tex(bm: Bitmap): Int {
        val id = IntArray(1); GLES20.glGenTextures(1, id, 0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bm, 0)
        texAspect[id[0]] = bm.width / bm.height.toFloat()
        bm.recycle(); return id[0]
    }
    private fun fb(a: FloatArray): FloatBuffer = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); position(0) }
    private fun prog(vs: String, fs: String): Int {
        fun sh(type: Int, src: String) = GLES20.glCreateShader(type).also { GLES20.glShaderSource(it, src); GLES20.glCompileShader(it) }
        return GLES20.glCreateProgram().also { GLES20.glAttachShader(it, sh(GLES20.GL_VERTEX_SHADER, vs)); GLES20.glAttachShader(it, sh(GLES20.GL_FRAGMENT_SHADER, fs)); GLES20.glLinkProgram(it) }
    }
    private val locs = HashMap<String, Int>()
    private fun loc(p: Int, n: String) = locs.getOrPut("$p/$n") { GLES20.glGetUniformLocation(p, n) }
    private fun u(p: Int, n: String, m: FloatArray) = GLES20.glUniformMatrix4fv(loc(p, n), 1, false, m, 0)
    private fun attrib(p: Int, n: String, b: FloatBuffer, size: Int, stride: Int, offset: Int) {
        val l = locs.getOrPut("$p/a/$n") { GLES20.glGetAttribLocation(p, n) }
        if (l < 0) return
        b.position(offset / 4); GLES20.glVertexAttribPointer(l, size, GLES20.GL_FLOAT, false, stride, b); GLES20.glEnableVertexAttribArray(l)
    }
}
