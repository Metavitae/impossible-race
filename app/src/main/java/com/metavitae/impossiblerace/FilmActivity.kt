package com.metavitae.impossiblerace

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix as GMatrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.media.MediaPlayer
import android.opengl.GLES20
import android.opengl.GLSurfaceView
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
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin

/**
 * A Sun's film (founder, Nov 12: "I was expecting Villeneuve!"). Sample: Auren. Four movements, cut to the narrator:
 *  1. the Sun in 3D (wide, low angle with a planet in the foreground, a ship crossing its face, the surface close);
 *  2. the briefing table: the founder's system sketch with each planet's real track as a see-through hologram;
 *  3. the planet visits: the sketch in layers (out of focus behind, the focus pulls in, the track floats in front);
 *  4. the system in 3D from its best angle (our Sun and its five planets on their orbits), then the title.
 * Letterboxed 2.39:1. Music: real recorded brass, cello and timpani (assets/film/auren_score.ogg, narration/film/score_auren.py).
 */
class FilmActivity : Activity(), Choreographer.FrameCallback {
    companion object {
        const val PRE = 3.0f
        val SUBTITLES = arrayOf("THE GOLDEN SUN", "THE COPPER SUN", "THE GIANT OF FIRE", "THE BLADE OF LIGHT", "THE BLUE CROWN", "THE DARK SUN")
        val FILES = arrayOf("auren", "cobre", "brasa", "cian", "albor", "umbra")
        /** Where each planet sits on its 900 x 514 system sheet: planet x, y, its danger vignette x, y (same as CinemaActivity). */
        val AT = arrayOf(
            arrayOf(intArrayOf(285, 132, 95, 167), intArrayOf(275, 282, 95, 372), intArrayOf(440, 357, 360, 452), intArrayOf(610, 277, 790, 352), intArrayOf(595, 137, 790, 157)),
            arrayOf(intArrayOf(270, 135, 90, 165), intArrayOf(635, 145, 805, 165), intArrayOf(275, 295, 90, 325), intArrayOf(630, 305, 805, 320), intArrayOf(455, 355, 420, 445)),
            arrayOf(intArrayOf(245, 126, 245, 126), intArrayOf(275, 311, 65, 326), intArrayOf(470, 371, 65, 411), intArrayOf(655, 331, 800, 336), intArrayOf(695, 146, 800, 96)),
            arrayOf(intArrayOf(285, 127, 80, 192), intArrayOf(540, 97, 80, 337), intArrayOf(600, 262, 790, 82), intArrayOf(485, 377, 790, 227), intArrayOf(285, 332, 790, 377)),
            arrayOf(intArrayOf(255, 180, 180, 165), intArrayOf(650, 175, 775, 165), intArrayOf(660, 300, 810, 320), intArrayOf(225, 355, 90, 405), intArrayOf(560, 385, 415, 420)),
            arrayOf(intArrayOf(215, 146, 85, 181), intArrayOf(635, 166, 85, 286), intArrayOf(240, 306, 85, 396), intArrayOf(405, 346, 805, 101), intArrayOf(605, 306, 805, 281)))
    }
    private val sunIx by lazy { intent.getIntExtra("sun", 0).coerceIn(0, 5) }
    /** The film's plan, from the narrator's sentences (same rule as narration/film/score.py): when the table, each visit and the system start. */
    class Plan(val table: Float, val visits: FloatArray, val system: Float, val end: Float)
    var plan = Plan(15.2f, floatArrayOf(19f, 23.5f, 28.2f, 32.3f, 36.6f), 42.1f, 52f)
    private fun plain(x: String) = java.text.Normalizer.normalize(x, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").lowercase()
    private fun makePlan(length: Float): Plan? {
        if (cues.isEmpty()) return null
        val names = Cosmos.SUNS[sunIx].planets.map { plain(it.name) }
        val pc = names.map { n -> cues.indexOfFirst { c -> plain(c.third).removePrefix("and ").startsWith(n) } }
        if (pc.any { it < 1 }) return null
        val after = cues.size - 1 - pc[4]
        val system = if (after >= 2) cues[cues.size - 2].first else cues[pc[4]].second + 0.3f
        return Plan(cues[pc[0] - 1].first, FloatArray(5) { cues[pc[it]].first }, system, maxOf(PRE + length + 7f, system + 8.5f))
    }
    private lateinit var gl: GLSurfaceView
    private lateinit var flat: FlatLayer
    private lateinit var sub: TextView
    private val subsOn by lazy { Settings.subtitles(this) }
    private lateinit var title: TextView
    private var voice: MediaPlayer? = null; private var music: MediaPlayer? = null
    private val cues = ArrayList<Triple<Float, Float, String>>()
    private var t0 = 0L; private var done = false; private var voiceStarted = false
    @Volatile var now = 0f

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_FULLSCREEN)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        gl = GLSurfaceView(this).apply { setEGLContextClientVersion(2); setRenderer(Film3D(this@FilmActivity)); renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY }
        root.addView(gl, FrameLayout.LayoutParams(-1, -1))
        flat = FlatLayer(this); root.addView(flat, FrameLayout.LayoutParams(-1, -1))
        val dp = resources.displayMetrics.density
        title = Look.text(this, 30f, Color.WHITE, true).apply { gravity = Gravity.CENTER; letterSpacing = 0.5f; alpha = 0f; setShadowLayer(24f, 0f, 0f, Color.argb(0xCC, 255, 190, 80)) }
        root.addView(title, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        sub = Look.text(this, Settings.subSize(this, 15f), Color.argb(0xEE, 255, 255, 255)).apply { gravity = Gravity.CENTER; maxWidth = (680 * dp).toInt(); alpha = 0f }
        root.addView(sub, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = (10 * dp).toInt() })
        val skip = Look.text(this, 12f, Color.argb(0xAA, 255, 255, 255), true).apply { text = "SKIP  ›"; setPadding((14 * dp).toInt(), (6 * dp).toInt(), (14 * dp).toInt(), (6 * dp).toInt()); setOnClickListener { end() } }
        root.addView(skip, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { rightMargin = (14 * dp).toInt(); topMargin = (6 * dp).toInt() })
        setContentView(root)
        try {
            val tj = JSONObject(assets.open("narration/timing.json").bufferedReader().readText()).getJSONObject("sun$sunIx")
            val cj = tj.getJSONArray("cues")
            for (i in 0 until cj.length()) { val c = cj.getJSONArray(i); cues.add(Triple(c.getDouble(0).toFloat() + PRE, c.getDouble(1).toFloat() + PRE, c.getString(2))) }
            makePlan(tj.getDouble("length").toFloat())?.let { plan = it }
        } catch (e: Exception) { }
        music = play("film/${FILES[sunIx]}_score.ogg", Settings.voices(this) * 0.8f)
        voice = load("narration/sun$sunIx.ogg", Settings.voices(this))
        t0 = SystemClock.uptimeMillis()
        Choreographer.getInstance().postFrameCallback(this)
    }
    private fun load(path: String, vol: Float): MediaPlayer? = try { MediaPlayer().apply {
        val fd = assets.openFd(path); setDataSource(fd.fileDescriptor, fd.startOffset, fd.length); fd.close(); setVolume(vol, vol); prepare() } } catch (e: Exception) { null }
    private fun play(path: String, vol: Float) = load(path, vol)?.apply { start() }

    override fun doFrame(frameTimeNanos: Long) {
        if (done) return
        val t = (SystemClock.uptimeMillis() - t0) / 1000f; now = t
        if (!voiceStarted && t >= PRE) { voiceStarted = true; voice?.start() }
        val c = cues.firstOrNull { t >= it.first && t < it.second + 0.35f }
        if (c != null && subsOn) { if (sub.text != c.third) sub.text = c.third; sub.alpha = 1f } else sub.alpha = (sub.alpha - 0.08f).coerceAtLeast(0f)
        val ts = plan.system + 3.7f
        title.alpha = if (t > ts) ((t - ts) / 1.6f).coerceIn(0f, 1f) * (1f - ((t - (plan.end - 1.4f)) / 1.2f).coerceIn(0f, 1f)) else 0f
        if (t > ts && title.text.isEmpty()) title.text = Cosmos.SUNS[sunIx].name.uppercase() + "\n" + SUBTITLES[sunIx] + " · ${sunIx + 1} OF 6"
        flat.t = t; flat.invalidate()
        if (t >= plan.end) { end(); return }
        Choreographer.getInstance().postFrameCallback(this)
    }
    private fun end() {
        if (done) return; done = true
        try { voice?.release(); music?.release() } catch (e: Exception) { }
        voice = null; music = null
        setResult(RESULT_OK); finish()
        @Suppress("DEPRECATION") overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }
    override fun onPause() { super.onPause(); gl.onPause(); if (isFinishing) end() else { voice?.pause(); music?.pause() } }
    override fun onResume() { super.onResume(); gl.onResume() }

    /** Which movement is on: 0 = 3D shots, 1 = table, 2 = visits, 3 = 3D system. */
    fun movement(t: Float) = when { t < plan.table -> 0; t < plan.visits[0] -> 1; t < plan.system -> 2; else -> 3 }

    // ======================= the 3D shots =======================
    private class Film3D(val act: FilmActivity) : GLSurfaceView.Renderer {
        private val sky = Sky(1f, 1f)
        private val sun = Cosmos.SUNS[act.sunIx]
        private val view = FloatArray(16); private val proj = FloatArray(16); private val vp = FloatArray(16); private val m = FloatArray(16); private val mvp = FloatArray(16); private val mv = FloatArray(16)
        private var aspect = 1.7f
        private var starProg = 0; private var shipProg = 0; private var lineProg = 0
        private lateinit var stars: FloatBuffer; private var starN = 0
        private val hull = Models.shipModel(-1).hull
        private lateinit var circle: FloatBuffer
        override fun onSurfaceCreated(g: GL10?, c: EGLConfig?) {
            sky.sun = sun; sky.planet = sun.planets[0]; sky.around = false
            val bmp = try { act.assets.open(sun.texture()).use { BitmapFactory.decodeStream(it) } } catch (e: Exception) { null }
            sky.init(bmp)   // (init uploads the picture and frees it)
            starProg = Gl.program("uniform mat4 M; attribute vec4 p; varying float b; void main(){ b=p.w; gl_Position=M*vec4(p.xyz,1.0); gl_PointSize=1.0+2.2*p.w; }",
                "precision mediump float; varying float b; void main(){ vec2 d=gl_PointCoord-0.5; float a=smoothstep(0.5,0.0,length(d)); gl_FragColor=vec4(vec3(0.75+0.25*b),a*(0.35+0.65*b)); }")
            shipProg = Gl.program("uniform mat4 M; uniform mat4 MV; attribute vec3 p; attribute vec3 n; varying vec3 vn; void main(){ vn=(MV*vec4(n,0.0)).xyz; gl_Position=M*vec4(p,1.0); }",
                "precision mediump float; uniform vec3 rim; varying vec3 vn; void main(){ vec3 N=normalize(vn); float r=pow(1.0-abs(N.z),4.0); gl_FragColor=vec4(vec3(0.015)+rim*r*1.4,1.0); }")
            lineProg = Gl.program("uniform mat4 M; attribute vec3 p; void main(){ gl_Position=M*vec4(p,1.0); }",
                "precision mediump float; uniform vec4 c; void main(){ gl_FragColor=c; }")
            val rnd = java.util.Random(7); val st = ArrayList<Float>()
            for (i in 0 until 1600) { val z = rnd.nextFloat() * 2 - 1; val a = rnd.nextFloat() * 6.2832f; val r = kotlin.math.sqrt(1 - z * z)
                st.add(r * cos(a) * 300f); st.add(z * 300f); st.add(r * sin(a) * 300f); st.add(rnd.nextFloat().let { it * it * it }) }
            stars = fb(st.toFloatArray()); starN = st.size / 4
            val cc = ArrayList<Float>(); for (i in 0..128) { val a = i / 128f * 6.2832f; cc.add(cos(a)); cc.add(0f); cc.add(sin(a)) }
            circle = fb(cc.toFloatArray())
            GLES20.glClearColor(0f, 0f, 0f, 1f)
        }
        private fun fb(a: FloatArray) = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); position(0) }
        override fun onSurfaceChanged(g: GL10?, w: Int, h: Int) { GLES20.glViewport(0, 0, w, h); aspect = w / h.toFloat().coerceAtLeast(1f) }
        private fun cam(ex: Float, ey: Float, ez: Float, lx: Float, ly: Float, lz: Float, fov: Float) {
            Matrix.perspectiveM(proj, 0, fov, aspect, 0.05f, 800f)
            Matrix.setLookAtM(view, 0, ex, ey, ez, lx, ly, lz, 0f, 1f, 0f)
            Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
        }
        private fun ease(x: Float) = (x * x * (3 - 2 * x)).coerceIn(0f, 1f)
        override fun onDrawFrame(g: GL10?) {
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            val t = act.now
            val mv0 = act.movement(t)
            if (mv0 == 1 || mv0 == 2) return   // the flat layer covers the screen
            val p = sun.planets
            // the four 3D shots share the time before the table: wide 33%, low angle 22%, the ship 20%, the surface the rest
            val span = act.plan.table - 0.2f; val e1 = span * 0.33f; val e2 = span * 0.55f; val e3 = span * 0.75f
            sky.eclipse = 0f
            when {
                t < e1 -> { val u = ease(t / e1); cam(0f, 0.4f, 64f - 20f * u, 0f, 0f, 0f, 32f); starsDraw(); sky.drawSunWorld(view, vp, 0f, 0f, 0f, 1f, t); sky.drawPlanetWorld(p[0], view, vp, 7f, -0.6f, 12f, 0.35f, t) }
                t < e2 -> { val u = ease((t - e1) / (e2 - e1)); cam(1.3f - 0.4f * u, -1.7f, 9.0f - 0.9f * u, 0f, 0.7f, 0f, 42f); starsDraw(); sky.drawSunWorld(view, vp, 0f, 0f, 0f, 1f, t); sky.drawPlanetWorld(p[0], view, vp, 0.9f, -3.3f, 5.2f, 2.0f, t) }
                // the ship: small against the Sun (founder: "maybe smaller"), a sliver crossing the light
                t < e3 -> { val u = (t - e2) / (e3 - e2); cam(0f, 0.05f, 7f, 0f, 0f, 0f, 30f); starsDraw(); sky.drawSunWorld(view, vp, 0f, 0f, 0f, 1.6f, t); ship(-2.2f + 4.4f * u, -0.05f + 0.06f * u, 2.2f, 4.2f) }
                t < span -> { val u = ease((t - e3) / (span - e3)); if (act.sunIx == 5) sky.eclipse = 0.25f + 0.5f * u   // Umbra: the eclipse comes on
                    cam(-0.7f + 1.4f * u, 0.12f, 2.7f - 0.25f * u, 0f, 0f, 0f, 46f); starsDraw(); sky.drawSunWorld(view, vp, 0f, 0f, 0f, 1.3f, t) }
                t < act.plan.table -> { }
                else -> { // the system from its best angle: the Sun in the middle, its five planets on their orbits (closer, bigger)
                    val u = ease(((t - act.plan.system) / (act.plan.end - act.plan.system)).coerceIn(0f, 1f)); val th = 0.55f + 0.55f * u
                    cam(cos(th) * (15.5f - 2.5f * u), 6.2f - 1.8f * u, sin(th) * (15.5f - 2.5f * u), 0f, -0.3f, 0f, 40f)
                    starsDraw(); sky.drawSunWorld(view, vp, 0f, 0f, 0f, 1.15f, t)
                    for (i in 0 until 5) {
                        val r = 2.8f + 1.7f * i; orbit(r)
                        val a = i * 1.37f + 0.9f + t * 0.025f / (1 + i * 0.4f)
                        sky.drawPlanetWorld(p[i], view, vp, cos(a) * r, 0f, sin(a) * r, 0.42f + 0.07f * i, t)
                    }
                }
            }
        }
        private fun starsDraw() {
            GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
            GLES20.glUseProgram(starProg); GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(starProg, "M"), 1, false, vp, 0)
            val a = GLES20.glGetAttribLocation(starProg, "p"); stars.position(0); GLES20.glVertexAttribPointer(a, 4, GLES20.GL_FLOAT, false, 0, stars)
            GLES20.glEnableVertexAttribArray(a); GLES20.glDrawArrays(GLES20.GL_POINTS, 0, starN); GLES20.glDisableVertexAttribArray(a)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        }
        private fun orbit(r: Float) {
            GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
            Matrix.setIdentityM(m, 0); Matrix.scaleM(m, 0, r, r, r); Matrix.multiplyMM(mvp, 0, vp, 0, m, 0)
            GLES20.glUseProgram(lineProg); GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(lineProg, "M"), 1, false, mvp, 0)
            GLES20.glUniform4f(GLES20.glGetUniformLocation(lineProg, "c"), 1f, 0.8f, 0.45f, 0.16f)
            val a = GLES20.glGetAttribLocation(lineProg, "p"); circle.position(0); GLES20.glVertexAttribPointer(a, 3, GLES20.GL_FLOAT, false, 0, circle)
            GLES20.glEnableVertexAttribArray(a); GLES20.glDrawArrays(GLES20.GL_LINE_STRIP, 0, 129); GLES20.glDisableVertexAttribArray(a)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        }
        /** A ship in silhouette against the Sun, a thin rim of gold light round it. */
        private fun ship(x: Float, y: Float, z: Float, sc: Float) {
            GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDisable(GLES20.GL_BLEND)
            Matrix.setIdentityM(m, 0); Matrix.translateM(m, 0, x, y, z); Matrix.rotateM(m, 0, -8f, 0f, 1f, 0f); Matrix.rotateM(m, 0, 4f, 1f, 0f, 0f); Matrix.scaleM(m, 0, sc, sc, sc)
            Matrix.multiplyMM(mvp, 0, vp, 0, m, 0); Matrix.multiplyMM(mv, 0, view, 0, m, 0)
            GLES20.glUseProgram(shipProg)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(shipProg, "M"), 1, false, mvp, 0)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(shipProg, "MV"), 1, false, mv, 0)
            GLES20.glUniform3f(GLES20.glGetUniformLocation(shipProg, "rim"), 1f, 0.75f, 0.3f)
            val ap = GLES20.glGetAttribLocation(shipProg, "p"); val an = GLES20.glGetAttribLocation(shipProg, "n")
            hull.buf.position(0); GLES20.glVertexAttribPointer(ap, 3, GLES20.GL_FLOAT, false, 24, hull.buf)
            hull.buf.position(3); GLES20.glVertexAttribPointer(an, 3, GLES20.GL_FLOAT, false, 24, hull.buf)
            GLES20.glEnableVertexAttribArray(ap); GLES20.glEnableVertexAttribArray(an)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, hull.count)
            GLES20.glDisableVertexAttribArray(ap); GLES20.glDisableVertexAttribArray(an); hull.buf.position(0)
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        }
    }

    // ======================= the table, the visits, the letterbox =======================
    private class FlatLayer(val act: FilmActivity) : View(act) {
        private val sunIx = act.sunIx
        @Volatile var t = 0f
        private val sharp: Bitmap? = try { act.assets.open("systems/${FILES[sunIx]}.jpg").use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 2 }) } } catch (e: Exception) { null }
        private val soft: Bitmap? = sharp?.let { Bitmap.createScaledBitmap(it, (it.width / 14).coerceAtLeast(8), (it.height / 14).coerceAtLeast(8), true) }
        /** Where each planet sits on the 900 x 514 sheet: planet x, y, its danger vignette x, y. */
        private val at = AT[sunIx]
        private val tracks: List<FloatArray> = (0 until 5).map { i -> trackShape(Cosmos.SUNS[sunIx].planets[i].seed) }
        private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        private val gm = GMatrix()
        private val bokeh: Bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).also { b ->
            Canvas(b).drawCircle(48f, 48f, 47f, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(48f, 48f, 47f, intArrayOf(Color.argb(0x90, 255, 225, 170), Color.argb(0x50, 255, 210, 150), Color.TRANSPARENT), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP) }) }

        /** A planet's real track, seen from above and a little in front (floors lift it), as points 0..1. */
        private fun trackShape(seed: Long): FloatArray {
            val tr = try { TrackChoice.track(seed, 1.5f) } catch (e: Exception) { return FloatArray(0) }
            val n = 360; val pts = FloatArray(n * 2); var x0 = 1e9f; var x1 = -1e9f; var y0 = 1e9f; var y1 = -1e9f
            for (i in 0 until n) { val q = tr.pose(tr.length() * i / n, 0f); val x = q[0]; val y = q[2] * 0.62f - q[1] * 2.2f
                pts[i * 2] = x; pts[i * 2 + 1] = y; x0 = minOf(x0, x); x1 = maxOf(x1, x); y0 = minOf(y0, y); y1 = maxOf(y1, y) }
            val s = maxOf(x1 - x0, y1 - y0).coerceAtLeast(0.001f)
            for (i in 0 until n) { pts[i * 2] = (pts[i * 2] - (x0 + x1) / 2) / s; pts[i * 2 + 1] = (pts[i * 2 + 1] - (y0 + y1) / 2) / s }
            return pts
        }
        /** The hologram: a see-through glowing line, a light running along it. */
        private fun hologram(cv: Canvas, pts: FloatArray, cx: Float, cy: Float, size: Float, alpha: Float, glow: Int) {
            if (pts.isEmpty() || alpha <= 0.01f) return
            val path = Path(); val n = pts.size / 2
            for (i in 0 until n) { val x = cx + pts[i * 2] * size; val y = cy + pts[i * 2 + 1] * size; if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
            path.close()
            line.color = glow; line.alpha = (60 * alpha).toInt(); line.strokeWidth = size * 0.05f; cv.drawPath(path, line)
            line.alpha = (120 * alpha).toInt(); line.strokeWidth = size * 0.018f; cv.drawPath(path, line)
            line.color = Color.WHITE; line.alpha = (200 * alpha).toInt(); line.strokeWidth = size * 0.006f; cv.drawPath(path, line)
            val k = ((t * 0.35f) % 1f * n).toInt().coerceIn(0, n - 1)   // a light running along the lap
            p.alpha = (255 * alpha).toInt(); p.shader = null
            cv.drawBitmap(bokeh, null, android.graphics.RectF(cx + pts[k * 2] * size - size * 0.05f, cy + pts[k * 2 + 1] * size - size * 0.05f, cx + pts[k * 2] * size + size * 0.05f, cy + pts[k * 2 + 1] * size + size * 0.05f), p)
            p.alpha = 255
        }
        /** The sheet at zoom z, centred on sheet point (sx, sy) (0..1). */
        private fun sheet(cv: Canvas, b: Bitmap, sx: Float, sy: Float, z: Float, alpha: Float, dim: Float) {
            val w = width.toFloat(); val h = height.toFloat()
            val base = maxOf(w / b.width, h / b.height) * z
            gm.reset(); gm.postScale(base, base); gm.postTranslate(w / 2 - sx * b.width * base, h / 2 - sy * b.height * base)
            p.alpha = (255 * alpha).toInt(); p.colorFilter = android.graphics.LightingColorFilter(Color.rgb((255 * dim).toInt(), (240 * dim).toInt(), (215 * dim).toInt()), 0)
            cv.drawBitmap(b, gm, p); p.colorFilter = null; p.alpha = 255
        }
        private fun sheetXY(sx: Float, sy: Float, cx: Float, cy: Float, z: Float, b: Bitmap): FloatArray {
            val w = width.toFloat(); val h = height.toFloat(); val base = maxOf(w / b.width, h / b.height) * z
            return floatArrayOf(w / 2 + (sx - cx) * b.width * base, h / 2 + (sy - cy) * b.height * base)
        }
        private fun ease(x: Float) = (x * x * (3 - 2 * x)).coerceIn(0f, 1f)

        override fun onDraw(cv: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            val sh = sharp; val so = soft
            val gold = Color.rgb(255, 205, 120)
            val pl = act.plan
            if (t >= pl.table && t < pl.system && sh != null && so != null) {
                cv.drawColor(Color.BLACK)
                if (t < pl.visits[0]) {
                    // 2. THE BRIEFING TABLE: the sketch on a dim table, the five tracks floating over it as holograms
                    val tt = pl.table; val u = ease((t - tt) / (pl.visits[0] - tt)); val z = 1.02f + 0.10f * u
                    sheet(cv, so, 0.5f, 0.5f, z * 1.05f, 1f, 0.35f)
                    sheet(cv, sh, 0.5f, 0.5f, z, ((t - tt) / 0.8f).coerceIn(0f, 1f), 0.62f)
                    for (i in 0 until 5) {
                        val q = sheetXY(at[i][0] / 900f, at[i][1] / 514f, 0.5f, 0.5f, z, sh)
                        hologram(cv, tracks[i], q[0], q[1] - h * 0.07f, h * 0.17f, ((t - tt - 0.4f - i * 0.35f) / 0.6f).coerceIn(0f, 1f), gold)
                    }
                    pool(cv, w, h)
                } else {
                    // 3. THE VISITS: out of focus behind, the focus pulls in, the planet's track floats in front
                    val starts = floatArrayOf(pl.visits[0], pl.visits[1], pl.visits[2], pl.visits[3], pl.visits[4], pl.system)
                    var i = 0; while (i < 4 && t >= starts[i + 1]) i++
                    val u = ease((t - starts[i]) / (starts[i + 1] - starts[i]))
                    val a = at[i]; val sx = (a[0] + (a[2] - a[0]) * u * 0.6f) / 900f; val sy = (a[1] + (a[3] - a[1]) * u * 0.6f) / 514f
                    val z = 2.5f + 0.7f * u
                    sheet(cv, so, sx - 0.02f * u, sy, z * 0.9f, 1f, 0.55f)                                   // far layer: soft, slower
                    val focus = ((t - starts[i] - 0.25f) / 1.0f).coerceIn(0f, 1f)
                    sheet(cv, sh, sx, sy, z, ease(focus), 0.9f)                                              // the focus pulls in
                    hologram(cv, tracks[i], w * (0.70f - 0.04f * u), h * 0.50f, h * 0.46f, ((t - starts[i] - 0.6f) / 0.8f).coerceIn(0f, 0.95f), gold)   // near layer
                    dust(cv, w, h, i, u)                                                                        // nearest: out-of-focus dust
                    label(cv, Cosmos.SUNS[sunIx].name.uppercase() + " · ${i + 1} OF 5 · " + Cosmos.SUNS[sunIx].planets[i].name.uppercase(), w, h)
                }
            }
            // the haze and the letterbox (2.39:1), on every shot
            val bar = ((h - w / 2.39f) / 2f).coerceAtLeast(h * 0.08f)
            p.shader = null; p.color = Color.BLACK; cv.drawRect(0f, 0f, w, bar, p); cv.drawRect(0f, h - bar, w, h, p)
            // dips to black at the movement changes
            val dip = maxOf(fade(t, 0f, 1.6f, true), fade(t, pl.table - 0.2f, 0.4f, false), fade(t, pl.system - 0.1f, 0.35f, false), fade(t, pl.end - 1.2f, 1.2f, false, true))
            if (dip > 0f) { p.color = Color.argb((255 * dip).toInt(), 0, 0, 0); cv.drawRect(0f, 0f, w, h, p) }
        }
        private fun fade(t: Float, at: Float, d: Float, fromBlack: Boolean, stay: Boolean = false): Float = when {
            fromBlack -> (1f - (t - at) / d).coerceIn(0f, 1f)
            stay -> ((t - at) / d).coerceIn(0f, 1f)
            else -> (1f - kotlin.math.abs(t - at) / d).coerceIn(0f, 1f)
        }
        private fun pool(cv: Canvas, w: Float, h: Float) {   // a warm pool of light over the table, dark round it
            p.shader = RadialGradient(w * 0.5f, h * 0.48f, w * 0.62f, intArrayOf(Color.TRANSPARENT, Color.argb(0xB0, 0, 0, 0)), floatArrayOf(0.35f, 1f), Shader.TileMode.CLAMP)
            cv.drawRect(0f, 0f, w, h, p); p.shader = null
        }
        private fun dust(cv: Canvas, w: Float, h: Float, i: Int, u: Float) {
            for (k in 0 until 6) {
                val bx = ((k * 0.193f + i * 0.31f + u * (0.18f + k * 0.03f)) % 1.2f - 0.1f) * w; val by = h * (0.2f + ((k * 0.37f + i * 0.11f) % 0.6f))
                val r = h * (0.05f + 0.03f * (k % 3)); p.alpha = 70 + 20 * (k % 2)
                cv.drawBitmap(bokeh, null, android.graphics.RectF(bx - r, by - r, bx + r, by + r), p)
            }
            p.alpha = 255
        }
        private val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(0xCC, 255, 255, 255); letterSpacing = 0.25f; isFakeBoldText = true }
        private fun label(cv: Canvas, s: String, w: Float, h: Float) {
            lp.textSize = h * 0.032f; val bar = ((h - w / 2.39f) / 2f).coerceAtLeast(h * 0.08f)
            cv.drawText(s, w * 0.04f, bar + h * 0.06f, lp)
        }
    }
}
