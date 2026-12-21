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
import kotlin.math.pow
import kotlin.math.sin

/** Where the eyes are on each portrait (u, v of the left eye, then the right eye), for the blink (Nov 23). */
object Faces {
    val EYES = mapOf(
        "kessa" to floatArrayOf(0.29f, 0.41f, 0.51f, 0.39f), "bram" to floatArrayOf(0.56f, 0.35f, 0.82f, 0.33f),
        "ilse" to floatArrayOf(0.34f, 0.39f, 0.56f, 0.40f), "tavo" to floatArrayOf(0.24f, 0.41f, 0.46f, 0.40f),
        "mira" to floatArrayOf(0.21f, 0.50f, 0.41f, 0.48f), "player_m" to floatArrayOf(0.27f, 0.50f, 0.45f, 0.48f),
        "player_w" to floatArrayOf(0.23f, 0.60f, 0.50f, 0.60f))
    fun eyes(face: String) = EYES[face] ?: floatArrayOf(-1f, -1f, -1f, -1f)
    /** The face file for a pilot's name (the five rivals), or "" (a friend: no portrait). */
    fun forName(name: String): String = when (name.removePrefix("★").trim()) {
        "Kessa Vane" -> "kessa"; "Bram Okoro" -> "bram"; "Ilse Maru" -> "ilse"; "Tavo Rennick" -> "tavo"; "Mira Doshan" -> "mira"; else -> "" }
    /** The phantom face shader: the portrait's light only, tinted, soft round edges, added like light; it blinks and breathes. */
    const val PHANTOM_VS = "uniform mat4 MVP; attribute vec2 q; varying vec2 uv; void main(){ uv=vec2(q.x*0.5+0.5,0.5-q.y*0.5); gl_Position=MVP*vec4(q,0.0,1.0); }"
    const val PHANTOM_FS = """precision mediump float; uniform sampler2D s; uniform float a; uniform vec3 tint; uniform vec4 eyes; uniform float blink; varying vec2 uv;
        float lum(vec2 p){ return dot(texture2D(s,p).rgb,vec3(0.3,0.59,0.11)); }
        void main(){ float l=lum(uv); vec2 d=uv-0.5;
          if(blink>0.0 && eyes.x>=0.0){
            vec2 d1=(uv-eyes.xy)/vec2(0.075,0.04); vec2 d2=(uv-eyes.zw)/vec2(0.075,0.04);
            bool first=length(d1)<length(d2); vec2 dd=first?d1:d2; vec2 c=first?eyes.xy:eyes.zw;
            float m=smoothstep(1.0,0.55,length(dd))*blink;
            float skin=lum(c+vec2(0.0,0.10)); float lash=smoothstep(0.22,0.0,abs(dd.y-0.15))*0.55;
            l=mix(l, skin*(1.0-lash), m); }
          float m=smoothstep(0.5,0.16,length(d*vec2(1.0,0.92)));
          vec3 c=mix(vec3(l),tint*l*1.7,0.62); gl_FragColor=vec4(c*a*m,0.0); }"""
    /** A blink every few seconds: 0 open .. 1 shut, 0.16 s long. */
    fun blink(t: Float, seed: Float = 0f): Float = 0f   // no blinking anywhere (founder, Nov 25: "No blinking eyes.")
}

/**
 * THE PODIUM (founder, Nov 23: "a great celebration for the winners on each race", route 3): after every race, a short film
 * before the results: a drum roll, the 3rd and 2nd ships land on their glowing steps, then the winner's, the winner's face
 * a huge phantom behind (it blinks and breathes), the name on the brass, fireworks in the winner's colour. The Final of a
 * Grand Prix is bigger (longer, a second rise, THE FINAL in gold). Real-instrument fanfare. One tap skips.
 * Extras: names, faces (file or ""), ships (Models.shipModel), cols (3 x rgb), final, where (a line under the name).
 */
class PodiumActivity : Activity() {
    private lateinit var gl: GLSurfaceView
    private var player: MediaPlayer? = null
    private var done = false

    companion object {
        fun intent(c: Context, names: Array<String>, faces: Array<String>, ships: IntArray, cols: FloatArray, final: Boolean, where: String) =
            Intent(c, PodiumActivity::class.java).putExtra("names", names).putExtra("faces", faces).putExtra("ships", ships).putExtra("cols", cols)
                .putExtra("final", final).putExtra("where", where)
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_FULLSCREEN)
        val final = intent.getBooleanExtra("final", false)
        gl = GLSurfaceView(this); gl.setEGLContextClientVersion(2); gl.setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        gl.setRenderer(PodiumRenderer(this, intent.getStringArrayExtra("names") ?: arrayOf("", "", ""), intent.getStringArrayExtra("faces") ?: arrayOf("", "", ""),
            intent.getIntArrayExtra("ships") ?: intArrayOf(-1, 0, 1), intent.getFloatArrayExtra("cols") ?: FloatArray(9) { 1f }, final, intent.getStringExtra("where") ?: "") { runOnUiThread { end() } })
        gl.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) end(); true }
        setContentView(gl)
        player = try { MediaPlayer.create(this, if (final) R.raw.fanfare_final else R.raw.fanfare_podium)?.apply { val v = Settings.fx(this@PodiumActivity); setVolume(v, v); start() } } catch (e: Exception) { null }
    }
    private fun end() { if (done) return; done = true; ForNightlife.podiumDone(); try { player?.stop(); player?.release() } catch (e: Exception) { }; player = null; finish(); overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out) }
    override fun onPause() { super.onPause(); gl.onPause(); if (!done) player?.pause() }
    override fun onResume() { super.onResume(); gl.onResume(); if (!done) player?.start() }
    override fun onDestroy() { super.onDestroy(); player?.release(); player = null }
}

private class PodiumRenderer(private val c: Context, private val names: Array<String>, private val faces: Array<String>, private val ships: IntArray,
                             private val cols: FloatArray, private val final: Boolean, private val where: String, private val onEnd: () -> Unit) : GLSurfaceView.Renderer {
    private val LENGTH = if (final) 10f else 7f
    private val LAND = floatArrayOf(2.4f, 1.8f, 1.2f)          // 1st, 2nd, 3rd land on the fanfare's stabs
    private val STEP_X = floatArrayOf(0f, -2.7f, 2.7f); private val STEP_Y = floatArrayOf(-0.55f, -1.0f, -1.3f)
    private val STEP_C = arrayOf(floatArrayOf(1f, 0.82f, 0.38f), floatArrayOf(0.78f, 0.84f, 0.95f), floatArrayOf(0.85f, 0.55f, 0.32f))
    private val P = FloatArray(16); private val V = FloatArray(16); private val PV = FloatArray(16); private val M = FloatArray(16); private val MVP = FloatArray(16); private val MV = FloatArray(16)
    private var t0 = 0L; private var ended = false
    private var meshProg = 0; private var quadProg = 0; private var glowProg = 0; private var flatProg = 0; private var phantomProg = 0
    private lateinit var quad: FloatBuffer; private lateinit var starBuf: FloatBuffer
    private var faceTex = 0; private val nameTex = IntArray(3); private var whereTex = 0; private var finalTex = 0
    private val models = arrayOfNulls<Models.ShipModel>(3)
    // founder Dec 21: the podium ships were "not totally painted" (plain silver) -> the same ship drawings the race paints on them
    private var skinProg = 0; private val skinTex = IntArray(3); private val skinBox = arrayOfNulls<FloatArray>(3)
    private val texAspect = HashMap<Int, Float>()
    private class Firework(val x: Float, val y: Float, val t: Float, val c: FloatArray)
    private val fireworks = ArrayList<Firework>(); private var nextFw = 2.4f; private val rnd = java.util.Random(11)

    private fun col(i: Int) = floatArrayOf(cols[i * 3], cols[i * 3 + 1], cols[i * 3 + 2])

    override fun onSurfaceCreated(g: GL10?, cfg: EGLConfig?) {
        GLES20.glClearColor(0.008f, 0.010f, 0.025f, 1f)
        meshProg = prog("uniform mat4 MVP; uniform mat4 MV; attribute vec3 p; attribute vec3 n; varying vec3 vn; void main(){ vn=normalize((MV*vec4(n,0.0)).xyz); gl_Position=MVP*vec4(p,1.0); }",
            """precision mediump float; uniform vec3 col; uniform float rimA; uniform vec3 rimC; uniform float a; varying vec3 vn;
            void main(){ vec3 n=normalize(vn); vec3 L=normalize(vec3(-0.35,0.55,0.75)); float d=max(dot(n,L),0.0); float sp=pow(max(dot(reflect(-L,n),vec3(0.0,0.0,1.0)),0.0),24.0);
              vec3 c=col*(0.30+0.85*d)+vec3(0.55)*sp+rimC*pow(1.0-abs(n.z),2.2)*rimA; gl_FragColor=vec4(c*a,a); }""")
        quadProg = prog("uniform mat4 MVP; attribute vec2 q; varying vec2 uv; void main(){ uv=vec2(q.x*0.5+0.5,0.5-q.y*0.5); gl_Position=MVP*vec4(q,0.0,1.0); }",
            "precision mediump float; uniform sampler2D s; uniform float a; varying vec2 uv; void main(){ gl_FragColor=texture2D(s,uv)*a; }")
        glowProg = prog("uniform mat4 MVP; attribute vec2 q; varying vec2 d; void main(){ d=q; gl_Position=MVP*vec4(q,0.0,1.0); }",
            "precision mediump float; uniform vec3 col; uniform float a; varying vec2 d; void main(){ float g=pow(max(0.0,1.0-length(d)),2.4); gl_FragColor=vec4(col*g*a,0.0); }")
        flatProg = prog("uniform mat4 MVP; attribute vec3 p; void main(){ gl_Position=MVP*vec4(p,1.0); gl_PointSize=2.0; }", "precision mediump float; uniform vec4 col; void main(){ gl_FragColor=col; }")
        phantomProg = prog(Faces.PHANTOM_VS, Faces.PHANTOM_FS)
        quad = fb(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        val st = FloatArray(200 * 3); val r = java.util.Random(3)
        for (i in 0 until 200) { st[i * 3] = (r.nextFloat() - 0.5f) * 30f; st[i * 3 + 1] = (r.nextFloat() - 0.5f) * 16f; st[i * 3 + 2] = -6f - r.nextFloat() * 6f }
        starBuf = fb(st)
        if (faces[0].isNotEmpty()) faceTex = try { tex(c.assets.open("pilots/${faces[0]}.jpg").use { BitmapFactory.decodeStream(it) }) } catch (e: Exception) { 0 }
        for (i in 0 until 3) { nameTex[i] = tex(text(if (i == 0) names[i].uppercase() else "${i + 1} · ${names[i].uppercase()}", if (i == 0) 110f else 50f, Color.WHITE, if (i == 0) 0.10f else 0.22f))
            models[i] = if (names[i].isEmpty()) null else Models.shipModel(ships[i])
            models[i]?.let { m ->
                val key = if (ships[i] < 0) "ship" else "rival${ships[i]}"
                skinTex[i] = try { c.assets.open("ships/$key.webp").use { BitmapFactory.decodeStream(it) }?.let { b -> skin(b) } ?: 0 } catch (e: Exception) { 0 }
                val sd = m.hull; val lo = floatArrayOf(9f, 9f, 9f); val hi = floatArrayOf(-9f, -9f, -9f)
                for (v in 0 until sd.count) for (a in 0..2) { val x = sd.buf.get(v * 6 + a); if (x < lo[a]) lo[a] = x; if (x > hi[a]) hi[a] = x }
                sd.buf.position(0); skinBox[i] = floatArrayOf(lo[0], lo[1], lo[2], hi[0] - lo[0], hi[1] - lo[1], hi[2] - lo[2])
            } }
        // the race's own skin (Scene.shipSkins): top view on faces looking up, underside down, side view sideways; lit like the podium
        skinProg = prog("uniform mat4 MVP; uniform mat4 MV; attribute vec3 p; attribute vec3 n; varying vec3 vn; varying vec3 on; varying vec3 op; void main(){ vn=normalize((MV*vec4(n,0.0)).xyz); on=n; op=p; gl_Position=MVP*vec4(p,1.0); }",
            """precision mediump float; uniform sampler2D tx; uniform vec3 lo; uniform vec3 sz; uniform vec3 col; uniform float rimA; uniform float a; varying vec3 vn; varying vec3 on; varying vec3 op;
            void main(){ vec3 q=clamp((op-lo)/sz,0.0,1.0); vec3 o=normalize(on);
              vec4 top=texture2D(tx,vec2(q.x, q.z*0.389)); vec4 bot=texture2D(tx,vec2(q.x, 0.393+(1.0-q.z)*0.389)); vec4 sid=texture2D(tx,vec2(q.x, 0.787+(1.0-q.y)*0.209));
              float wt=max(o.y,0.0); wt*=wt; float wb=max(-o.y,0.0); wb*=wb; float ws=o.z*o.z+0.6*o.x*o.x;
              vec4 s=(top*wt+bot*wb+sid*ws)/(wt+wb+ws+0.0001); vec3 base=mix(col, s.rgb*1.08, s.a);
              vec3 n=normalize(vn); vec3 L=normalize(vec3(-0.35,0.55,0.75)); float d=max(dot(n,L),0.0); float sp=pow(max(dot(reflect(-L,n),vec3(0.0,0.0,1.0)),0.0),24.0);
              vec3 c=base*(0.34+0.85*d)+vec3(0.45)*sp+col*pow(1.0-abs(n.z),2.2)*rimA; gl_FragColor=vec4(c*a,a); }""")
        whereTex = tex(text(where.uppercase(), 44f, Color.rgb(214, 190, 128), 0.32f))
        finalTex = tex(text("THE FINAL", 90f, Color.rgb(255, 214, 120), 0.28f))
        t0 = System.nanoTime()
    }
    private var sw = 0; private var sh = 0
    override fun onSurfaceChanged(g: GL10?, w: Int, h: Int) {
        sw = w; sh = h
        GLES20.glViewport(0, 0, w, h)
        Matrix.perspectiveM(P, 0, 40f, w / h.toFloat(), 0.1f, 60f); Matrix.setLookAtM(V, 0, 0f, 0.3f, 7f, 0f, 0f, 0f, 0f, 1f, 0f); Matrix.multiplyMM(PV, 0, P, 0, V, 0)
    }
    private fun span(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)
    private fun e(x: Float) = 1f - (1f - x.coerceIn(0f, 1f)).pow(3)

    override fun onDrawFrame(g: GL10?) {
        val t = (System.nanoTime() - t0) / 1e9f
        if (t > LENGTH && !ended) { ended = true; onEnd() }
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val fade = span(t, 0f, 0.6f) * (1f - span(t, LENGTH - 0.5f, LENGTH))
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
        // stars
        GLES20.glUseProgram(flatProg); Matrix.setIdentityM(M, 0); Matrix.multiplyMM(MVP, 0, PV, 0, M, 0); u(flatProg, "MVP", MVP)
        GLES20.glUniform4f(loc(flatProg, "col"), 0.5f * fade, 0.55f * fade, 0.65f * fade, 1f); attrib(flatProg, "p", starBuf, 3, 0, 0); GLES20.glDrawArrays(GLES20.GL_POINTS, 0, 200)
        // the winner's face: a huge phantom behind, breathing and blinking
        val win = col(0); val fa = 0.55f * e(span(t, LAND[0], LAND[0] + 0.6f)) * fade
        if (faceTex != 0 && fa > 0f) {
            GLES20.glUseProgram(phantomProg)
            val h = 2.6f * (1f + 0.012f * sin(t * 2.4f))
            Matrix.setIdentityM(M, 0); Matrix.translateM(M, 0, 0f, 0.55f, -2.5f); Matrix.scaleM(M, 0, h, h, 1f); Matrix.multiplyMM(MVP, 0, PV, 0, M, 0)
            u(phantomProg, "MVP", MVP); GLES20.glUniform1f(loc(phantomProg, "a"), fa); GLES20.glUniform3fv(loc(phantomProg, "tint"), 1, win, 0)
            GLES20.glUniform4fv(loc(phantomProg, "eyes"), 1, Faces.eyes(faces[0]), 0); GLES20.glUniform1f(loc(phantomProg, "blink"), Faces.blink(t, 1.3f))
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, faceTex); GLES20.glUniform1i(loc(phantomProg, "s"), 0)
            attrib(phantomProg, "q", quad, 2, 0, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }
        // fireworks in the winner's colour (gold and white between), from the winner's landing on
        while (t >= nextFw && t < LENGTH - 1f) {
            fireworks.add(Firework(-4.5f + rnd.nextFloat() * 9f, 0.4f + rnd.nextFloat() * 1.8f, nextFw, when (fireworks.size % 3) { 1 -> floatArrayOf(1f, 0.84f, 0.42f); 2 -> floatArrayOf(1f, 1f, 1f); else -> win }))
            nextFw += if (final && t > 5.6f) 0.18f else 0.32f
        }
        for (fw in fireworks) {
            val k = (t - fw.t) / 1.3f; if (k < 0f || k > 1f) continue
            val rad = 1.1f * e(k); val a = (1f - k) * fade
            glow(fw.x, fw.y, -1f, 0.5f * (1f - k), fw.c, 0.6f * a * (1f - k))
            for (j in 0 until 14) { val an = j * 2f * PI.toFloat() / 14f; glow(fw.x + cos(an) * rad, fw.y + sin(an) * rad - 0.35f * k * k, -1f, 0.13f, fw.c, a) }
        }
        // the three steps and the ships landing on them (3rd, 2nd, then the winner)
        for (i in 2 downTo 0) {
            if (names[i].isEmpty()) continue
            val x = STEP_X[i]; val y = STEP_Y[i]
            val land = e(span(t, LAND[i] - 0.5f, LAND[i]))
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
            // the glowing step: a flat bright ellipse, its light rising above it
            glow(x, y, 0f, 1.1f, STEP_C[i], 0.9f * fade * span(t, 0.3f, 0.9f), 1f, 0.16f)
            glow(x, y + 0.5f, -0.1f, 0.9f, STEP_C[i], 0.22f * fade * land)
            val m = models[i] ?: continue
            if (land <= 0f) continue
            GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            Matrix.setIdentityM(M, 0); Matrix.translateM(M, 0, x, y + 0.32f + 3.5f * (1f - land), 0.3f)
            Matrix.rotateM(M, 0, 18f, 1f, 0f, 0f); Matrix.rotateM(M, 0, -30f + (t - LAND[i]).coerceAtLeast(0f) * 22f, 0f, 1f, 0f)
            val sc = if (i == 0) 34f else 26f; Matrix.scaleM(M, 0, sc, sc, sc)
            Matrix.multiplyMM(MV, 0, V, 0, M, 0); Matrix.multiplyMM(MVP, 0, PV, 0, M, 0)
            val cc = col(i)
            val hullC = floatArrayOf(0.62f + 0.25f * cc[0], 0.62f + 0.25f * cc[1], 0.62f + 0.25f * cc[2])   // the race's hull colour
            if (skinTex[i] != 0 && skinBox[i] != null) skinned(m.hull, skinTex[i], skinBox[i]!!, hullC, 0.5f, fade) else solid(m.hull, hullC, 0.5f, fade)
            solid(m.glow, cc, 1.2f, fade)
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        }
        // the names: the winner's big on the brass, 2nd and 3rd under their steps
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        val na = span(t, LAND[0], LAND[0] + 0.08f) * fade
        if (na > 0f) { val pop = 1f + 0.4f * (1f - e(span(t, LAND[0], LAND[0] + 0.25f))); textQuad(nameTex[0], 0f, 2.05f, 0.5f, 0.32f * pop, na)
            textQuad(whereTex, 0f, 1.6f, 0.5f, 0.12f, span(t, LAND[0] + 0.3f, LAND[0] + 0.6f) * fade) }
        for (i in 1..2) if (names[i].isNotEmpty()) textQuad(nameTex[i], STEP_X[i], STEP_Y[i] - 0.42f, 0.5f, 0.12f, span(t, LAND[i], LAND[i] + 0.2f) * fade)
        if (final) { val fa2 = span(t, 5.6f, 5.7f) * fade; if (fa2 > 0f) textQuad(finalTex, 0f, -2.15f, 0.6f, 0.26f * (1f + 0.35f * (1f - e(span(t, 5.6f, 5.85f)))), fa2) }
        ForNightlife.afterFrame(sw, sh)   // our own celebration goes to the bar's TVs too (Nightlife, 12-02)
    }

    // ---------- helpers ----------
    private fun glow(x: Float, y: Float, z: Float, r: Float, col: FloatArray, a: Float, sx: Float = 1f, sy: Float = 1f) {
        if (a <= 0f) return
        GLES20.glUseProgram(glowProg)
        Matrix.setIdentityM(M, 0); Matrix.translateM(M, 0, x, y, z); Matrix.scaleM(M, 0, r * sx, r * sy, 1f); Matrix.multiplyMM(MVP, 0, PV, 0, M, 0)
        u(glowProg, "MVP", MVP); GLES20.glUniform3fv(loc(glowProg, "col"), 1, col, 0); GLES20.glUniform1f(loc(glowProg, "a"), a)
        attrib(glowProg, "q", quad, 2, 0, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
    private fun skinned(sd: Solid, tx: Int, bx: FloatArray, col: FloatArray, rimA: Float, a: Float) {
        GLES20.glUseProgram(skinProg); u(skinProg, "MVP", MVP); u(skinProg, "MV", MV)
        GLES20.glUniform3f(loc(skinProg, "lo"), bx[0], bx[1], bx[2]); GLES20.glUniform3f(loc(skinProg, "sz"), bx[3], bx[4], bx[5])
        GLES20.glUniform3fv(loc(skinProg, "col"), 1, col, 0); GLES20.glUniform1f(loc(skinProg, "rimA"), rimA); GLES20.glUniform1f(loc(skinProg, "a"), a)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tx); GLES20.glUniform1i(loc(skinProg, "tx"), 0)
        attrib(skinProg, "p", sd.buf, 3, 24, 0); attrib(skinProg, "n", sd.buf, 3, 24, 12); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, sd.count)
    }
    /** a ship picture on the chip, with mipmaps (sharp up close, calm far away) */
    private fun skin(b: android.graphics.Bitmap): Int {
        val id = IntArray(1); GLES20.glGenTextures(1, id, 0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0); GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D); b.recycle(); return id[0]
    }
    private fun solid(sd: Solid, col: FloatArray, rimA: Float, a: Float) {
        GLES20.glUseProgram(meshProg); u(meshProg, "MVP", MVP); u(meshProg, "MV", MV)
        GLES20.glUniform1f(loc(meshProg, "rimA"), rimA); GLES20.glUniform3fv(loc(meshProg, "rimC"), 1, col, 0); GLES20.glUniform1f(loc(meshProg, "a"), a)
        GLES20.glUniform3fv(loc(meshProg, "col"), 1, col, 0)
        attrib(meshProg, "p", sd.buf, 3, 24, 0); attrib(meshProg, "n", sd.buf, 3, 24, 12); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, sd.count)
    }
    private fun textQuad(tex: Int, x: Float, y: Float, z: Float, h: Float, a: Float) {
        if (a <= 0f) return
        GLES20.glUseProgram(quadProg); val w = h * (texAspect[tex] ?: 1f)
        Matrix.setIdentityM(M, 0); Matrix.translateM(M, 0, x, y, z); Matrix.scaleM(M, 0, w, h, 1f); Matrix.multiplyMM(MVP, 0, PV, 0, M, 0)
        u(quadProg, "MVP", MVP); GLES20.glUniform1f(loc(quadProg, "a"), a)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex); GLES20.glUniform1i(loc(quadProg, "s"), 0)
        attrib(quadProg, "q", quad, 2, 0, 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
    private fun text(s: String, size: Float, color: Int, spacing: Float): Bitmap {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); letterSpacing = spacing; setShadowLayer(size * 0.15f, 0f, 0f, Color.BLACK) }
        val w = (p.measureText(s.ifEmpty { " " }) + size).toInt(); val h = (size * 1.5f).toInt()
        val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); Canvas(bm).drawText(s, size / 2f, size * 1.08f, p); return bm
    }
    private fun tex(bm: Bitmap): Int {
        val id = IntArray(1); GLES20.glGenTextures(1, id, 0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bm, 0); texAspect[id[0]] = bm.width / bm.height.toFloat(); bm.recycle(); return id[0]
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
        val l = locs.getOrPut("$p/a/$n") { GLES20.glGetAttribLocation(p, n) }; if (l < 0) return
        b.position(offset / 4); GLES20.glVertexAttribPointer(l, size, GLES20.GL_FLOAT, false, stride, b); GLES20.glEnableVertexAttribArray(l)
    }
}
