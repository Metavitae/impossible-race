package com.metavitae.impossiblerace

import android.app.Activity
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaPlayer
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Bundle
import android.os.SystemClock
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import com.metavitae.impossiblerace.engine.Cosmos
import com.metavitae.impossiblerace.engine.Rival
import org.json.JSONObject
import java.nio.FloatBuffer
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The stage the ending's two films share (founder, Dec 22: the Star Captain needs a real celebration, and every line of the
 * two roads needs its picture): one clock, one score, the narrator with subtitles, the letterbox, SKIP.
 * Extras for looking at one moment: "from" = the second to start at, "quiet" = no sound.
 */
abstract class EndFilm : Activity(), Choreographer.FrameCallback {
    protected lateinit var gl: GLSurfaceView; protected lateinit var root: FrameLayout
    protected lateinit var sub: TextView; private lateinit var frame: Letterbox
    private var music: MediaPlayer? = null; private var voice: MediaPlayer? = null
    private var musicOn = false; private var voiceOn = false
    protected val cues = ArrayList<Triple<Float, Float, String>>()
    private var t0 = 0L; private var pausedAt = 0L; private var done = false
    @Volatile var now = 0f
    @Volatile var drawn = false                          // the clock waits until the first 3D picture is finished: a slow phone misses nothing
    private var pictures = 0
    /** Called as each picture begins: when the fourth begins, the first ones (the slow ones) have left the queue. */
    fun pictured() { if (++pictures >= 4) drawn = true }
    private var waiting = 0L; protected open val duckTo = 0.5f; protected open val duckUntil = 1e9f
    protected val dp get() = resources.displayMetrics.density
    private val quiet by lazy { intent.getBooleanExtra("quiet", false) }
    /** Which pilot is the Star Captain: 0 = the player's, 1..5 = the others (a friend won with one of them). */
    val who by lazy { intent.getIntExtra("who", 0).coerceIn(0, 5) }
    protected open val voiceTo = 1e9f                    // the narrator stops here

    /** The narration's key, when it starts, the score's file, when it starts, and the film's length (after the cues are read). */
    protected abstract val narration: String; protected abstract val voiceAt: Float
    protected abstract val score: String; protected abstract val scoreAt: Float
    abstract val length: Float
    protected abstract fun stage(): GLSurfaceView.Renderer
    protected abstract fun dress()                       // the titles over the picture
    protected abstract fun tick(t: Float)
    protected open fun black(t: Float) = 0f              // how dark the whole picture is now
    protected abstract fun next()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_FULLSCREEN)
        try {
            val cj = JSONObject(assets.open("narration/timing.json").bufferedReader().readText()).getJSONObject(narration).getJSONArray("cues")
            for (i in 0 until cj.length()) { val c = cj.getJSONArray(i); cues.add(Triple(c.getDouble(0).toFloat() + voiceAt, c.getDouble(1).toFloat() + voiceAt, c.getString(2))) }
        } catch (e: Exception) { }
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        gl = GLSurfaceView(this).apply { setEGLContextClientVersion(2); setEGLConfigChooser(8, 8, 8, 8, 16, 0); setRenderer(stage()) }
        root.addView(gl, FrameLayout.LayoutParams(-1, -1))
        frame = Letterbox(this); root.addView(frame, FrameLayout.LayoutParams(-1, -1))
        dress()
        sub = Look.text(this, Settings.subSize(this, 15f), Color.argb(0xEE, 255, 255, 255)).apply { gravity = Gravity.CENTER; maxWidth = (680 * dp).toInt(); alpha = 0f; setShadowLayer(8f, 0f, 0f, Color.BLACK) }
        root.addView(sub, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = (10 * dp).toInt() })
        val skip = Look.text(this, 12f, Color.argb(0xAA, 255, 255, 255), true).apply { text = "SKIP  ›"; setPadding((14 * dp).toInt(), (6 * dp).toInt(), (14 * dp).toInt(), (6 * dp).toInt()); setOnClickListener { leave() } }
        root.addView(skip, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { rightMargin = (14 * dp).toInt(); topMargin = (6 * dp).toInt() })
        setContentView(root)
        music = load(score, Settings.musicVol(this)); voice = load("narration/$narration.ogg", Settings.narrator(this))
        val from = intent.getFloatExtra("from", 0f); t0 = SystemClock.uptimeMillis() - (from * 1000).toLong()
        if (from > voiceAt) voice?.let { if (from - voiceAt < it.duration / 1000f) it.seekTo(((from - voiceAt) * 1000).toInt()) else voiceOn = true }
        if (from > scoreAt) music?.seekTo(((from - scoreAt) * 1000).toInt())
        Choreographer.getInstance().postFrameCallback(this)
    }
    private fun load(path: String, vol: Float): MediaPlayer? = try { MediaPlayer().apply {
        val fd = assets.openFd(path); setDataSource(fd.fileDescriptor, fd.startOffset, fd.length); fd.close(); val v = if (quiet) 0f else vol; setVolume(v, v); prepare() } } catch (e: Exception) { null }

    override fun doFrame(frameTimeNanos: Long) {
        if (done || pausedAt != 0L) return
        if (!drawn) {
            val ms = SystemClock.uptimeMillis(); if (waiting == 0L) waiting = ms
            if (ms - waiting < 15000) { t0 = ms - (intent.getFloatExtra("from", 0f) * 1000).toLong(); now = intent.getFloatExtra("from", 0f); frame.dark = 1f; frame.invalidate(); Choreographer.getInstance().postFrameCallback(this); return }
            drawn = true
        }
        val t = (SystemClock.uptimeMillis() - t0) / 1000f; now = t
        if (!musicOn && t >= scoreAt) { musicOn = true; music?.start() }
        if (!voiceOn && t >= voiceAt) { voiceOn = true; voice?.start() }
        if (t >= voiceTo && voice != null) { voice?.release(); voice = null }
        val c = cues.firstOrNull { t >= it.first && t < it.second + 0.35f && it.first < voiceTo }
        // the narrator stays above the orchestra: the score steps back while he speaks
        duck += ((if (c != null && t < duckUntil) duckTo else 1f) - duck) * 0.06f; if (!quiet) { val m = duck * Settings.musicVol(this); music?.setVolume(m, m) }
        if (c != null && Settings.subtitles(this)) { if (sub.text != c.third) sub.text = c.third; sub.alpha = 1f } else sub.alpha = (sub.alpha - 0.08f).coerceAtLeast(0f)
        frame.dark = black(t).coerceIn(0f, 1f); frame.invalidate(); tick(t)
        if (t >= length) { leave(); return }
        Choreographer.getInstance().postFrameCallback(this)
    }
    private var duck = 1f
    protected fun leave() {
        if (done) return; done = true
        music?.release(); voice?.release(); music = null; voice = null
        if (!intent.getBooleanExtra("alone", false)) next()
        finish(); @Suppress("DEPRECATION") overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }
    override fun onPause() {
        super.onPause(); gl.onPause()
        if (isFinishing) { if (!done) { done = true; music?.release(); voice?.release(); music = null; voice = null }; return }
        pausedAt = SystemClock.uptimeMillis(); if (music?.isPlaying == true) music?.pause(); if (voice?.isPlaying == true) voice?.pause()
    }
    override fun onResume() {
        super.onResume(); gl.onResume(); if (pausedAt == 0L || done) return
        t0 += SystemClock.uptimeMillis() - pausedAt; pausedAt = 0L
        if (musicOn && music != null && music!!.currentPosition < music!!.duration - 100) music?.start()
        if (voiceOn && voice != null && now < (cues.lastOrNull()?.second ?: 0f)) voice?.start()
        Choreographer.getInstance().postFrameCallback(this)
    }
    protected fun words(size: Float, glow: Int, spacing: Float) = Look.text(this, size, Color.WHITE, true).apply { gravity = Gravity.CENTER; letterSpacing = spacing; alpha = 0f; setShadowLayer(24f, 0f, 0f, glow); setPadding(0, (22 * dp).toInt(), 0, (22 * dp).toInt()) }

    private class Letterbox(c: Context) : View(c) {
        var dark = 0f; private val p = Paint()
        override fun onDraw(cv: Canvas) {
            val w = width.toFloat(); val h = height.toFloat(); val bar = ((h - w / 2.39f) / 2f).coerceAtLeast(h * 0.08f)
            p.color = Color.BLACK; cv.drawRect(0f, 0f, w, bar, p); cv.drawRect(0f, h - bar, w, h, p)
            if (dark > 0f) { p.color = Color.argb((255 * dark).toInt(), 0, 0, 0); cv.drawRect(0f, 0f, w, h, p) }
        }
    }
}

/** What the ending's films draw with, on top of the films' own kit: all six Suns, the painted ships, the faces, fireworks, crowds, dark hulls. */
open class EndSpace(protected val ctx: Context) : SpaceKit(2.4f) {
    protected val sky = Sky(1f, 1f)
    private var glowProg = 0; private var faceProg = 0; private var skinProg = 0; private var burstProg = 0; private var crowdProg = 0; private var streakProg = 0; private var rectProg = 0; private var darkProg = 0; private var lineProg = 0
    private lateinit var quad: FloatBuffer; private lateinit var rays: FloatBuffer; private lateinit var crowd: FloatBuffer; private var crowdN = 0
    private lateinit var streaks: FloatBuffer; private lateinit var circle: FloatBuffer; private val two = java.nio.ByteBuffer.allocateDirect(24).order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer()
    protected val faceTex = HashMap<String, Int>()
    private val model = arrayOfNulls<Models.ShipModel>(6); private val skin = IntArray(6); private val box = arrayOfNulls<FloatArray>(6)
    protected lateinit var cruiser: Solid; protected lateinit var giant: Solid
    /** The cast of this ending: role 0 = the Star Captain, roles 1..5 = the other five pilots. Any of the six can win. */
    private val role: IntArray by lazy { val w = (ctx as? EndFilm)?.who ?: 0; intArrayOf(w) + (0..5).filter { it != w } }
    protected fun pilot(r: Int) = role[r]
    protected fun faceOf(r: Int): String = role[r].let { if (it == 0) (if (Settings.avatarMan(ctx)) "player_m" else "player_w") else Faces.of(it - 1) }
    protected val mine: String get() = faceOf(0)
    private val locs = HashMap<String, Int>()
    private fun u(p: Int, n: String) = locs.getOrPut("$p/$n") { GLES20.glGetUniformLocation(p, n) }
    private fun at(p: Int, n: String, b: FloatBuffer, size: Int, stride: Int = 0, off: Int = 0) { val l = locs.getOrPut("$p/a/$n") { GLES20.glGetAttribLocation(p, n) }; if (l < 0) return
        b.position(off); GLES20.glVertexAttribPointer(l, size, GLES20.GL_FLOAT, false, stride * 4, b); GLES20.glEnableVertexAttribArray(l) }
    private fun off(p: Int, vararg n: String) { for (x in n) locs["$p/a/$x"]?.let { if (it >= 0) GLES20.glDisableVertexAttribArray(it) } }
    private fun add() { GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE) }

    protected fun initStage() {
        locs.clear(); faceTex.clear()
        sky.sun = Cosmos.SUNS[0]; sky.planet = Cosmos.SUNS[0].planets[0]; sky.around = false
        sky.init(try { ctx.assets.open(Cosmos.SUNS[0].texture()).use { BitmapFactory.decodeStream(it) } } catch (e: Exception) { null })
        initSpace(); GLES20.glClearColor(0f, 0f, 0f, 1f)
        val billboard = "uniform mat4 P; uniform mat4 V; uniform vec3 at; uniform vec2 s; attribute vec2 q; varying vec2 d; varying vec2 uv; void main(){ d=q; uv=vec2(q.x*0.5+0.5,0.5-q.y*0.5); gl_Position=P*(V*vec4(at,1.0)+vec4(q*s,0.0,0.0)); }"
        glowProg = Gl.program(billboard, "precision mediump float; uniform vec3 col; varying vec2 d; varying vec2 uv; void main(){ float g=pow(max(0.0,1.0-length(d)),2.4); gl_FragColor=vec4(col*g,0.0); }")
        faceProg = Gl.program(billboard, """precision mediump float; uniform sampler2D tx; uniform vec3 col; uniform float a; varying vec2 d; varying vec2 uv;
            void main(){ vec3 c=texture2D(tx,uv).rgb; float l=dot(c,vec3(0.3,0.59,0.11)); float m=smoothstep(1.0,0.45,length(d*vec2(1.0,0.94)));
              gl_FragColor=vec4(mix(c,col*l*1.6,0.35)*a*m,0.0); }""")
        skinProg = Gl.program("uniform mat4 M; uniform mat4 MV; attribute vec3 p; attribute vec3 n; varying vec3 vn; varying vec3 on; varying vec3 op; void main(){ vn=(MV*vec4(n,0.0)).xyz; on=n; op=p; gl_Position=M*vec4(p,1.0); }",
            """precision mediump float; uniform sampler2D tx; uniform vec3 lo; uniform vec3 sz; uniform vec3 col; uniform float lit; varying vec3 vn; varying vec3 on; varying vec3 op;
            void main(){ vec3 q=clamp((op-lo)/sz,0.0,1.0); vec3 o=normalize(on);
              vec4 top=texture2D(tx,vec2(q.x, q.z*0.389)); vec4 bot=texture2D(tx,vec2(q.x, 0.393+(1.0-q.z)*0.389)); vec4 sid=texture2D(tx,vec2(q.x, 0.787+(1.0-q.y)*0.209));
              float wt=max(o.y,0.0); wt*=wt; float wb=max(-o.y,0.0); wb*=wb; float ws=o.z*o.z+0.6*o.x*o.x;
              vec4 s=(top*wt+bot*wb+sid*ws)/(wt+wb+ws+0.0001); vec3 base=mix(vec3(0.62)+col*0.25, s.rgb*1.08, s.a);
              vec3 N=normalize(vn); vec3 L=normalize(vec3(-0.35,0.55,0.75)); float d=max(dot(N,L),0.0); float sp=pow(max(dot(reflect(-L,N),vec3(0.0,0.0,1.0)),0.0),24.0);
              gl_FragColor=vec4((base*(0.34+0.85*d)+vec3(0.45)*sp+col*pow(1.0-abs(N.z),2.2)*0.6)*lit,1.0); }""")
        // a firework: every spark flies from the middle, slows, falls and twinkles
        burstProg = Gl.program("uniform mat4 M; uniform vec3 at; uniform float r; uniform float k; uniform float px; attribute vec4 p; varying float b; void main(){ float o=1.0-pow(1.0-k,3.0); vec3 w=at+p.xyz*r*o*(0.75+0.25*p.w)-vec3(0.0,0.55*r*k*k,0.0); b=(1.0-k)*(0.6+0.4*sin(k*60.0+p.w*40.0)); gl_Position=M*vec4(w,1.0); gl_PointSize=px*(1.0-0.5*k); }",
            "precision mediump float; uniform vec3 col; varying float b; void main(){ float d=length(gl_PointCoord-0.5)*2.0; float c=smoothstep(1.0,0.0,d); gl_FragColor=vec4((col*c+vec3(smoothstep(0.45,0.0,d))*0.8)*b,0.0); }")
        // the crowd: thousands of small lights in the stands, each in the colour of its people, waving
        crowdProg = Gl.program("uniform mat4 M; uniform float t; uniform float wave; uniform float px; uniform float a; attribute vec4 p; attribute vec3 c; varying vec3 col; void main(){ vec3 w=p.xyz; w.y+=wave*abs(sin(t*4.7+p.w*6.0)); col=c*a*(0.55+0.45*sin(t*7.0+p.w*50.0)); gl_Position=M*vec4(w,1.0); gl_PointSize=clamp(px/gl_Position.w,1.5,26.0); }",
            "precision mediump float; varying vec3 col; void main(){ float g=smoothstep(1.0,0.0,length(gl_PointCoord-0.5)*2.0); gl_FragColor=vec4(col*g,0.0); }")
        // speed: dust rushing past, from nose to tail (x)
        streakProg = Gl.program("uniform mat4 M; uniform float s; uniform float len; attribute vec4 p; varying float b; void main(){ float x=mod(p.x-s,60.0)-30.0; b=(1.0-abs(x)/30.0)*p.w; gl_Position=M*vec4(x+len*p.w,p.y,p.z,1.0); }",
            "precision mediump float; uniform vec3 col; varying float b; void main(){ gl_FragColor=vec4(col*b,0.0); }")
        rectProg = Gl.program("uniform mat4 M; attribute vec2 q; varying vec2 d; void main(){ d=q; gl_Position=M*vec4(q,0.0,1.0); }",
            "precision mediump float; uniform vec3 col; uniform vec2 soft; varying vec2 d; void main(){ vec2 e=smoothstep(vec2(1.0),vec2(1.0)-soft,abs(d)); gl_FragColor=vec4(col*e.x*e.y,0.0); }")
        // a hull in the dark: black, only its edge catches light
        darkProg = Gl.program("uniform mat4 M; uniform mat4 MV; attribute vec3 p; attribute vec3 n; varying vec3 vn; void main(){ vn=(MV*vec4(n,0.0)).xyz; gl_Position=M*vec4(p,1.0); }",
            "precision mediump float; uniform vec3 rim; uniform vec3 L; varying vec3 vn; void main(){ vec3 N=normalize(vn); float d=max(dot(N,L),0.0); gl_FragColor=vec4(vec3(0.004)+rim*(pow(1.0-abs(N.z),3.0)*0.7+d*d*0.35),1.0); }")
        lineProg = Gl.program("uniform mat4 M; attribute vec3 p; void main(){ gl_Position=M*vec4(p,1.0); }", "precision mediump float; uniform vec4 c; void main(){ gl_FragColor=c; }")
        quad = fb(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        val r = java.util.Random(5)
        fun dir(): FloatArray { val z = r.nextFloat() * 2 - 1; val a = r.nextFloat() * 6.2832f; val k = sqrt(1 - z * z); return floatArrayOf(k * cos(a), z, k * sin(a)) }
        rays = fb(FloatArray(RAYS * 4).also { for (i in 0 until RAYS) { dir().copyInto(it, i * 4); it[i * 4 + 3] = r.nextFloat() } })
        val cr = ArrayList<Float>()
        for (tier in 0 until 16) for (i in 0 until 190) { val a = (i + r.nextFloat() * 1.8f) / 190f * 3.5f - 1.75f; val rad = 9f + tier * 0.75f; val c = Cosmos.SUNS[(a / 0.32f + 60).toInt() % 6].color
            cr.add(sin(a) * rad); cr.add(-2.2f + tier * 0.52f + r.nextFloat() * 0.42f); cr.add(-cos(a) * rad); cr.add(r.nextFloat()); for (k in 0..2) cr.add(0.35f + 0.65f * c[k]) }
        crowd = fb(cr.toFloatArray()); crowdN = cr.size / 7
        streaks = fb(FloatArray(STREAKS * 8).also { for (i in 0 until STREAKS) { val x = r.nextFloat() * 60f; val y = (r.nextFloat() - 0.5f) * 14f; val z = (r.nextFloat() - 0.5f) * 22f - 3f
            for (e in 0..1) { it[i * 8 + e * 4] = x; it[i * 8 + e * 4 + 1] = y; it[i * 8 + e * 4 + 2] = z; it[i * 8 + e * 4 + 3] = e.toFloat() } } })
        circle = fb(FloatArray(129 * 3).also { for (i in 0..128) { val a = i / 128f * 6.2832f; it[i * 3] = cos(a); it[i * 3 + 2] = sin(a) } })
        for (i in 0..5) { val k = i - 1; val md = Models.shipModel(k); model[i] = md
            skin[i] = try { ctx.assets.open("ships/${if (k < 0) "ship" else "rival$k"}.webp").use { BitmapFactory.decodeStream(it) }?.let { tex(it) } ?: 0 } catch (e: Exception) { 0 }
            val lo = floatArrayOf(9f, 9f, 9f); val hi = floatArrayOf(-9f, -9f, -9f)
            for (v in 0 until md.hull.count) for (a in 0..2) { val x = md.hull.buf.get(v * 6 + a); if (x < lo[a]) lo[a] = x; if (x > hi[a]) hi[a] = x }
            box[i] = floatArrayOf(lo[0], lo[1], lo[2], hi[0] - lo[0], hi[1] - lo[1], hi[2] - lo[2]) }
        for (f in (0..5).map { faceOf(it) }) faceTex[f] = try { tex(ctx.assets.open("pilots/$f.jpg").use { BitmapFactory.decodeStream(it) }) } catch (e: Exception) { 0 }
        cruiser = cruiser(); giant = giant()
    }
    private fun tex(b: android.graphics.Bitmap): Int {
        val id = IntArray(1); GLES20.glGenTextures(1, id, 0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0); b.recycle(); return id[0]
    }

    // ---------- the actors ----------
    /** Sun i (0 Auren .. 5 Umbra); dark 0..1 = how much of its face is still eclipsed. */
    protected fun sunAt(i: Int, x: Float, y: Float, z: Float, r: Float, t: Float, dark: Float = 0f) { sky.sun = Cosmos.SUNS[i]; sky.eclipse = dark; sky.drawSunWorld(view, vp, x, y, z, r, t); sky.eclipse = 0f }
    protected fun planetAt(i: Int, k: Int, x: Float, y: Float, z: Float, r: Float, t: Float) { sky.sun = Cosmos.SUNS[i]; sky.drawPlanetWorld(Cosmos.SUNS[i].planets[k], view, vp, x, y, z, r, t) }
    protected fun glow(x: Float, y: Float, z: Float, r: Float, col: FloatArray, a: Float, sx: Float = 1f, sy: Float = 1f) {
        if (a <= 0f) return; add(); GLES20.glUseProgram(glowProg); board(glowProg, x, y, z, r * sx, r * sy)
        GLES20.glUniform3f(u(glowProg, "col"), col[0] * a, col[1] * a, col[2] * a); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4); off(glowProg, "q") }
    private fun board(p: Int, x: Float, y: Float, z: Float, sx: Float, sy: Float) { GLES20.glUniformMatrix4fv(u(p, "P"), 1, false, proj, 0); GLES20.glUniformMatrix4fv(u(p, "V"), 1, false, view, 0)
        GLES20.glUniform3f(u(p, "at"), x, y, z); GLES20.glUniform2f(u(p, "s"), sx, sy); at(p, "q", quad, 2) }
    protected fun face(who: String, x: Float, y: Float, z: Float, h: Float, col: FloatArray, a: Float) {
        val tx = faceTex[who] ?: 0; if (tx == 0 || a <= 0f) return
        add(); GLES20.glUseProgram(faceProg); board(faceProg, x, y, z, h, h); GLES20.glUniform3f(u(faceProg, "col"), col[0], col[1], col[2]); GLES20.glUniform1f(u(faceProg, "a"), a)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tx); GLES20.glUniform1i(u(faceProg, "tx"), 0); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4); off(faceProg, "q") }
    /** A painted race ship, by role: 0 = the Star Captain's, 1..5 = the others'. Nose along +x at yaw 0. The first ship of a picture clears the depth. */
    protected fun racer(r: Int, x: Float, y: Float, z: Float, sc: Float, yaw: Float = 0f, pitch: Float = 0f, roll: Float = 0f, lit: Float = 1f, fire: Float = 1f) {
        val i = role[r]; val md = model[i] ?: return; val bx = box[i]!!; val col = colour(r)
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y, z); Matrix.rotateM(m, 0, yaw, 0f, 1f, 0f); Matrix.rotateM(m, 0, pitch, 0f, 0f, 1f); Matrix.rotateM(m, 0, roll, 1f, 0f, 0f); Matrix.scaleM(m, 0, sc, sc, sc)
        Matrix.multiplyMM(mvp, 0, vp, 0, m, 0); Matrix.multiplyMM(mv, 0, view, 0, m, 0)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_BLEND); GLES20.glUseProgram(skinProg)
        GLES20.glUniformMatrix4fv(u(skinProg, "M"), 1, false, mvp, 0); GLES20.glUniformMatrix4fv(u(skinProg, "MV"), 1, false, mv, 0)
        GLES20.glUniform3f(u(skinProg, "lo"), bx[0], bx[1], bx[2]); GLES20.glUniform3f(u(skinProg, "sz"), bx[3], bx[4], bx[5]); GLES20.glUniform3f(u(skinProg, "col"), col[0], col[1], col[2]); GLES20.glUniform1f(u(skinProg, "lit"), lit)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, skin[i]); GLES20.glUniform1i(u(skinProg, "tx"), 0)
        at(skinProg, "p", md.hull.buf, 3, 6, 0); at(skinProg, "n", md.hull.buf, 3, 6, 3); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, md.hull.count); off(skinProg, "p", "n"); md.hull.buf.position(0)
        if (fire > 0f) { val w = floatArrayOf(bx[0] - 0.004f, bx[1] + bx[4] * 0.5f, 0f, 1f); val o = FloatArray(4); Matrix.multiplyMV(o, 0, m, 0, w, 0)
            glow(o[0], o[1], o[2], sc * 0.026f * fire, FloatArray(3) { 0.4f + 0.6f * col[it] }, 1.1f); glow(o[0], o[1], o[2], sc * 0.010f * fire, WHITE, 1f) }
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
    }
    protected fun colour(r: Int): FloatArray = Gp.pilotColor(role[r])
    protected fun hull(s: Solid, x: Float, y: Float, z: Float, sc: Float, yaw: Float, rim: FloatArray, pitch: Float = 0f, lx: Float = 0.3f, ly: Float = 0.8f, lz: Float = -0.5f) {
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y, z); Matrix.rotateM(m, 0, yaw, 0f, 1f, 0f); Matrix.rotateM(m, 0, pitch, 1f, 0f, 0f); Matrix.scaleM(m, 0, sc, sc, sc)
        Matrix.multiplyMM(mvp, 0, vp, 0, m, 0); Matrix.multiplyMM(mv, 0, view, 0, m, 0)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_BLEND); GLES20.glUseProgram(darkProg)
        GLES20.glUniformMatrix4fv(u(darkProg, "M"), 1, false, mvp, 0); GLES20.glUniformMatrix4fv(u(darkProg, "MV"), 1, false, mv, 0); GLES20.glUniform3f(u(darkProg, "rim"), rim[0], rim[1], rim[2]); GLES20.glUniform3f(u(darkProg, "L"), lx, ly, lz)
        at(darkProg, "p", s.buf, 3, 6, 0); at(darkProg, "n", s.buf, 3, 6, 3); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, s.count); off(darkProg, "p", "n"); s.buf.position(0); GLES20.glDisable(GLES20.GL_DEPTH_TEST)
    }
    /** One firework of size r, k = 0 (bang) .. 1 (gone). */
    protected fun firework(x: Float, y: Float, z: Float, r: Float, k: Float, col: FloatArray, px: Float = 17f) {
        if (k <= 0f || k >= 1f) return
        glow(x, y, z, r * 0.9f, col, 0.8f * (1f - k) * (1f - k) * (1f - k)); add(); GLES20.glUseProgram(burstProg)
        GLES20.glUniformMatrix4fv(u(burstProg, "M"), 1, false, vp, 0); GLES20.glUniform3f(u(burstProg, "at"), x, y, z); GLES20.glUniform1f(u(burstProg, "r"), r); GLES20.glUniform1f(u(burstProg, "k"), k); GLES20.glUniform1f(u(burstProg, "px"), px)
        GLES20.glUniform3f(u(burstProg, "col"), col[0], col[1], col[2]); at(burstProg, "p", rays, 4); GLES20.glDrawArrays(GLES20.GL_POINTS, 0, RAYS); off(burstProg, "p")
    }
    protected fun crowd(t: Float, wave: Float, a: Float, px: Float = 90f) {
        add(); GLES20.glUseProgram(crowdProg); GLES20.glUniformMatrix4fv(u(crowdProg, "M"), 1, false, vp, 0); GLES20.glUniform1f(u(crowdProg, "t"), t); GLES20.glUniform1f(u(crowdProg, "wave"), wave); GLES20.glUniform1f(u(crowdProg, "a"), a); GLES20.glUniform1f(u(crowdProg, "px"), px)
        at(crowdProg, "p", crowd, 4, 7, 0); at(crowdProg, "c", crowd, 3, 7, 4); GLES20.glDrawArrays(GLES20.GL_POINTS, 0, crowdN); off(crowdProg, "p", "c") }
    protected fun rush(gone: Float, len: Float, col: FloatArray, a: Float) {
        add(); GLES20.glLineWidth(3f); GLES20.glUseProgram(streakProg); GLES20.glUniformMatrix4fv(u(streakProg, "M"), 1, false, vp, 0); GLES20.glUniform1f(u(streakProg, "s"), gone % 60f); GLES20.glUniform1f(u(streakProg, "len"), len)
        GLES20.glUniform3f(u(streakProg, "col"), col[0] * a, col[1] * a, col[2] * a); at(streakProg, "p", streaks, 4); GLES20.glDrawArrays(GLES20.GL_LINES, 0, STREAKS * 2); off(streakProg, "p") }
    /** A flat sheet of light, half sizes w and h; tilt 90 lays it on the floor. */
    protected fun sheet(x: Float, y: Float, z: Float, w: Float, h: Float, col: FloatArray, a: Float, softX: Float = 0.1f, softY: Float = 0.1f, tilt: Float = 0f, yaw: Float = 0f) {
        if (a <= 0f || w <= 0f) return
        Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y, z); Matrix.rotateM(m, 0, yaw, 0f, 1f, 0f); Matrix.rotateM(m, 0, -tilt, 1f, 0f, 0f); Matrix.scaleM(m, 0, w, h, 1f); Matrix.multiplyMM(mvp, 0, vp, 0, m, 0)
        add(); GLES20.glUseProgram(rectProg); GLES20.glUniformMatrix4fv(u(rectProg, "M"), 1, false, mvp, 0); GLES20.glUniform3f(u(rectProg, "col"), col[0] * a, col[1] * a, col[2] * a); GLES20.glUniform2f(u(rectProg, "soft"), softX, softY)
        at(rectProg, "q", quad, 2); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4); off(rectProg, "q") }
    protected fun ring(r: Float, y: Float, col: FloatArray, a: Float) { Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, 0f, y, 0f); Matrix.scaleM(m, 0, r, r, r); Matrix.multiplyMM(mvp, 0, vp, 0, m, 0); lines(circle, 129, GLES20.GL_LINE_STRIP, mvp, col, a) }
    protected fun line(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, col: FloatArray, a: Float) { two.position(0); two.put(floatArrayOf(x0, y0, z0, x1, y1, z1)); lines(two, 2, GLES20.GL_LINES, vp, col, a) }
    private fun lines(b: FloatBuffer, n: Int, mode: Int, mat: FloatArray, col: FloatArray, a: Float) { add(); GLES20.glLineWidth(2.5f); GLES20.glUseProgram(lineProg); GLES20.glUniformMatrix4fv(u(lineProg, "M"), 1, false, mat, 0)
        GLES20.glUniform4f(u(lineProg, "c"), col[0] * a, col[1] * a, col[2] * a, 0f); at(lineProg, "p", b, 3); GLES20.glDrawArrays(mode, 0, n); off(lineProg, "p") }

    // ---------- two hulls made for the dark ----------
    /** A Federation warship: a long wedge with a tower and side blocks (nose along +x, about 2 long). */
    private fun cruiser(): Solid { val b = Builder()
        fun p(x: Float, y: Float, z: Float) = floatArrayOf(x, y, z)
        val t = p(-0.9f, 0.16f, 0f); val n = p(1.1f, 0f, 0f); val l = p(-0.9f, 0f, 0.34f); val k = p(-0.9f, -0.14f, 0f)
        b.sym(t, l, n); b.sym(k, n, l); b.sym(t, k, l)
        b.box(-0.55f, 0.20f, 0f, 0.34f, 0.12f, 0.16f); b.box(-0.62f, 0.31f, 0f, 0.12f, 0.14f, 0.24f); b.box(-0.25f, 0.12f, 0f, 0.4f, 0.06f, 0.10f)
        b.box(-0.7f, 0.0f, 0.36f, 0.5f, 0.08f, 0.08f); b.box(-0.7f, 0.0f, -0.36f, 0.5f, 0.08f, 0.08f); return b.build() }
    /** What waits past the edge: a huge spine of black blades, no two alike (about 2 long). Nothing the six peoples would build. */
    private fun giant(): Solid { val b = Builder(); val r = java.util.Random(41); val n = 34; val sides = 9
        fun rad(i: Int): Float { val u = i / (n - 1f); return 0.03f + 0.27f * sin(3.1416f * u.coerceIn(0f, 1f)) * (0.75f + 0.25f * sin(u * 17f)) }
        fun pt(i: Int, j: Int, k: Float): FloatArray { val a = j * 6.2832f / sides; val x = 1f - 2f * i / (n - 1f); return floatArrayOf(x, sin(a) * k + 0.07f * sin(x * 2.4f), cos(a) * k) }
        for (i in 0 until n - 1) for (j in 0 until sides) b.quad(pt(i, j, rad(i)), pt(i, j + 1, rad(i)), pt(i + 1, j + 1, rad(i + 1)), pt(i + 1, j, rad(i + 1)))
        for (i in 1 until n - 1) for (j in 0 until sides) { if (r.nextFloat() < 0.45f) continue
            val k = rad(i); val a = pt(i, j, k * 0.9f); val c = pt(i + 1, j, k * 0.9f); val tip = pt(i, j, k * (1.25f + 1.0f * r.nextFloat() * r.nextFloat())); tip[0] -= 0.10f + 0.28f * r.nextFloat(); val w = pt(i, j + 1, k * 0.75f)
            b.tri(a, tip, c); b.tri(a, w, tip); b.tri(w, c, tip) }
        return b.build() }

    protected companion object { const val RAYS = 90; const val STREAKS = 260; val WHITE = floatArrayOf(1f, 1f, 1f); val GOLD = floatArrayOf(1f, 0.80f, 0.36f); val COLD = floatArrayOf(0.45f, 0.75f, 1f); val BLOOD = floatArrayOf(1f, 0.16f, 0.10f) }
}
