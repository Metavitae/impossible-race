package com.metavitae.impossiblerace

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix as GMatrix
import android.graphics.Paint
import android.media.MediaPlayer
import android.opengl.GLES20
import android.opengl.GLSurfaceView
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
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin

/**
 * The next race's planet, presented in 3D before the race (founder's Grand Prix flow, step 6: new shots "showing off the
 * beauty of space"). It used to be a pan over the concept sheet. Four shots, fitted to the narrator's line (about 9 s):
 *  1. its Sun rises over the planet's edge;  2. the camera swings round the lit side, a ship crosses;
 *  3. the danger it holds (the founder's drawing, the focus pulls in);  4. the planet whole, its Sun far off, and its name.
 * Odd planets are filmed from the other side. Tap or SKIP leaves. Extra "planet" = 0..29.
 */
class PlanetFilmActivity : Activity(), Choreographer.FrameCallback {
    companion object { const val PRE = 1.4f; const val POST = 2.8f }
    val planet by lazy { Cosmos.planet(intent.getIntExtra("planet", 0).coerceIn(0, Gp.RACES - 1)) }
    private lateinit var gl: GLSurfaceView
    private lateinit var flat: FlatLayer
    private lateinit var sub: TextView; private lateinit var title: TextView
    private val subsOn by lazy { Settings.subtitles(this) }
    private var voice: MediaPlayer? = null; private var voiceStarted = false
    private val cues = ArrayList<Triple<Float, Float, String>>()
    private var t0 = 0L; private var done = false; private var pausedAt = 0L
    @Volatile var now = 0f
    var end = PRE + 6f + POST; private set
    /** When shots 2, 3 and 4 begin. */
    val cut2 get() = end * 0.34f; val cut3 get() = end * 0.56f; val cut4 get() = end * 0.74f

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_FULLSCREEN)
        val n = intent.getIntExtra("planet", 0).coerceIn(0, Gp.RACES - 1)
        try {
            val tj = JSONObject(assets.open("${L.narration}/timing.json").bufferedReader().readText()).getJSONObject("p$n")
            end = PRE + tj.getDouble("length").toFloat() + POST
            val cj = tj.getJSONArray("cues")
            for (i in 0 until cj.length()) { val c = cj.getJSONArray(i); cues.add(Triple(c.getDouble(0).toFloat() + PRE, c.getDouble(1).toFloat() + PRE, c.getString(2))) }
        } catch (e: Exception) { }
        val dp = resources.displayMetrics.density
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        gl = GLSurfaceView(this).apply { setEGLContextClientVersion(2); setEGLConfigChooser(8, 8, 8, 8, 16, 0); setRenderer(Shots(this@PlanetFilmActivity)); renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY }
        root.addView(gl, FrameLayout.LayoutParams(-1, -1))
        flat = FlatLayer(this); root.addView(flat, FrameLayout.LayoutParams(-1, -1))
        title = Look.text(this, 32f, Color.WHITE, true).apply { gravity = Gravity.CENTER; letterSpacing = 0.3f; alpha = 0f; setShadowLayer(24f, 0f, 0f, Palette.argb(planet.color, 1f))
            val s = planet.name.uppercase() + "\n" + planet.sun.name.uppercase() + tr(" · PLANET {0} OF 5", planet.index + 1)
            text = android.text.SpannableString(s).apply { setSpan(android.text.style.RelativeSizeSpan(0.42f), planet.name.length, s.length, 0) } }
        root.addView(title, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        // the name stands beside the planet, under its Sun
        title.translationX = resources.displayMetrics.widthPixels * (if (planet.index % 2 == 0) -0.18f else 0.18f); title.translationY = 34 * dp
        sub = Look.text(this, Settings.subSize(this, 15f), Color.argb(0xEE, 255, 255, 255)).apply { gravity = Gravity.CENTER; maxWidth = (680 * dp).toInt(); alpha = 0f; setShadowLayer(8f, 0f, 0f, Color.BLACK) }
        root.addView(sub, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = (10 * dp).toInt() })
        val skip = Look.text(this, 12f, Color.argb(0xAA, 255, 255, 255), true).apply { text = tr("SKIP  ›"); setPadding((14 * dp).toInt(), (6 * dp).toInt(), (14 * dp).toInt(), (6 * dp).toInt()); setOnClickListener { leave() } }
        root.addView(skip, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { rightMargin = (14 * dp).toInt(); topMargin = (6 * dp).toInt() })
        root.setOnClickListener { leave() }
        setContentView(root)
        voice = try { MediaPlayer().apply {
            val fd = assets.openFd("${L.narration}/p$n.ogg"); setDataSource(fd.fileDescriptor, fd.startOffset, fd.length); fd.close()
            val v = if (intent.getBooleanExtra("quiet", false)) 0f else Settings.narrator(this@PlanetFilmActivity); setVolume(v, v); prepare() } } catch (e: Exception) { null }
        t0 = SystemClock.uptimeMillis()
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (done || pausedAt != 0L) return
        val t = (SystemClock.uptimeMillis() - t0) / 1000f; now = t
        if (!voiceStarted && t >= PRE) { voiceStarted = true; voice?.start() }
        val c = cues.firstOrNull { t >= it.first && t < it.second + 0.35f }
        if (c != null && subsOn) { val now = tr(c.third); if (sub.text != now) sub.text = now; sub.alpha = 1f } else sub.alpha = (sub.alpha - 0.08f).coerceAtLeast(0f)
        title.alpha = ((t - cut4 - 0.3f) / 0.7f).coerceIn(0f, 1f) * (1f - ((t - (end - 0.8f)) / 0.7f).coerceIn(0f, 1f))
        flat.t = t; flat.invalidate()
        if (t >= end) { leave(); return }
        Choreographer.getInstance().postFrameCallback(this)
    }
    private fun leave() {
        if (done) return; done = true
        voice?.release(); voice = null
        setResult(RESULT_OK); finish()
        @Suppress("DEPRECATION") overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }
    // the film stops while the app is away, and goes on from the same frame
    override fun onPause() { super.onPause(); gl.onPause(); if (isFinishing) { leave(); return }; pausedAt = SystemClock.uptimeMillis(); if (voice?.isPlaying == true) voice?.pause() }
    override fun onResume() {
        super.onResume(); gl.onResume()
        if (pausedAt == 0L || done) return
        t0 += SystemClock.uptimeMillis() - pausedAt; pausedAt = 0L
        if (voiceStarted && now < end - POST) voice?.start()
        Choreographer.getInstance().postFrameCallback(this)
    }

    // ======================= the 3D shots (1, 2 and 4) =======================
    private class Shots(val act: PlanetFilmActivity) : SpaceKit(2.4f), GLSurfaceView.Renderer {
        private val sky = Sky(1f, 1f)
        private val pl = act.planet; private val sun = pl.sun
        private val side = if (pl.index % 2 == 0) 1f else -1f
        private val far = if (pl.rings) 1.55f else 1f          // ringed planets need more room
        private val rim = FloatArray(3) { 0.35f + 0.65f * sun.color[it] }
        override fun onSurfaceCreated(g: GL10?, c: EGLConfig?) {
            sky.sun = sun; sky.planet = pl; sky.around = false
            sky.init(try { act.assets.open(sun.texture()).use { BitmapFactory.decodeStream(it) } } catch (e: Exception) { null })
            initSpace(); fleet = Fleet(act).also { it.init(listOf(Crew.ship - 1)) }; GLES20.glClearColor(0f, 0f, 0f, 1f)
        }
        override fun onSurfaceChanged(g: GL10?, w: Int, h: Int) { GLES20.glViewport(0, 0, w, h); aspect = w / h.toFloat().coerceAtLeast(1f) }
        override fun onDrawFrame(g: GL10?) {
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            val t = act.now
            when {
                // 1. the Sun comes up over the dark planet's edge as the camera climbs
                t < act.cut2 -> { val u = ease(t / act.cut2)
                    // it starts with the Sun already breaking the edge (Dec 22: from full dark it took 3 s to see anything), and stays in frame
                    cam(side * (0.5f - 0.3f * u), (0.95f + 0.55f * u) * far, 2.5f * far, side * 0.25f, (0.85f + 0.40f * u) * far, 0f, 42f)
                    starsDraw(); sky.drawSunWorld(view, vp, -side * 7f, 3.2f, -42f, 4.6f, t)
                    sky.lightFrom(-side * 24f, 15f, -9f)   // a wide lit crescent, not only a thin rim
                    sky.drawPlanetWorld(pl, view, vp, 0f, 0f, 0f, 1f, t) }
                // 2. round the lit side; a ship crosses in front
                t < act.cut3 -> { val u = (t - act.cut2) / (act.cut3 - act.cut2); val a = side * (0.65f - 0.55f * ease(u)); val d = (3.5f - 0.35f * u) * far
                    cam(sin(a) * d, 0.35f, cos(a) * d, side * 0.35f, 0.05f, 0f, 38f)
                    starsDraw(); sky.lightFrom(side * 26f, 9f, 24f)
                    sky.drawPlanetWorld(pl, view, vp, 0f, 0f, 0f, 1f, t)
                    ship(sin(a) * d * 0.62f + side * (-1.0f + 2.0f * u), 0.12f + 0.1f * u, cos(a) * d * 0.62f, 1.9f, if (side < 0) 180f else 0f, rim) }
                t < act.cut4 -> { }                             // 3. the drawing covers the screen
                // 4. the planet whole, its Sun far behind
                else -> { val u = ease((t - act.cut4) / (act.end - act.cut4))
                    cam(0f, 0.5f, (5.4f + 0.8f * u) * far, 0f, 0.1f, 0f, 40f)
                    starsDraw(); sky.drawSunWorld(view, vp, -side * 15f, 6.5f, -30f, 2.4f, t)
                    sky.lightFrom(-side * 20f, 9f, 7f)   // lit from its Sun's side, but from the front: the planet shows its colours
                    sky.drawPlanetWorld(pl, view, vp, side * (1.75f + 0.2f * u) * far, -0.1f, 0f, 1f, t) }
            }
        }
    }

    // ======================= the drawing, the letterbox, the dips to black =======================
    private class FlatLayer(val act: PlanetFilmActivity) : View(act) {
        @Volatile var t = 0f
        private val pl = act.planet
        private val sharp: Bitmap? = try { act.assets.open("systems/${FilmActivity.FILES[pl.sun.index]}.jpg").use { BitmapFactory.decodeStream(it) } } catch (e: Exception) { null }
        private val soft: Bitmap? = sharp?.let { Bitmap.createScaledBitmap(it, (it.width / 28).coerceAtLeast(8), (it.height / 28).coerceAtLeast(8), true) }
        private val at = FilmActivity.AT[pl.sun.index][pl.index]
        private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val gm = GMatrix()
        private fun ease(x: Float): Float { val k = x.coerceIn(0f, 1f); return k * k * (3 - 2 * k) }
        private fun sheet(cv: Canvas, b: Bitmap, sx: Float, sy: Float, z: Float, alpha: Float) {
            val w = width.toFloat(); val h = height.toFloat(); val k = maxOf(w / b.width, h / b.height) * z
            gm.reset(); gm.postScale(k, k)
            gm.postTranslate(w / 2 - sx * b.width * k, h / 2 - sy * b.height * k)
            p.alpha = (255 * alpha).toInt(); cv.drawBitmap(b, gm, p); p.alpha = 255
        }
        override fun onDraw(cv: Canvas) {
            val w = width.toFloat(); val h = height.toFloat(); val sh = sharp; val so = soft
            if (t >= act.cut3 && t < act.cut4) {
                cv.drawColor(Color.BLACK)
                if (sh != null && so != null) { val u = (t - act.cut3) / (act.cut4 - act.cut3); val z = 3.7f + 0.35f * u   // close on the danger itself: the sheet's paper and notes round it fall into the dark
                    sheet(cv, so, at[2] / 900f, at[3] / 514f, z, 1f); sheet(cv, sh, at[2] / 900f, at[3] / 514f, z, ease(u / 0.35f))
                    p.shader = android.graphics.RadialGradient(0f, 0f, 1f, intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.BLACK), floatArrayOf(0f, 0.55f, 1f), android.graphics.Shader.TileMode.CLAMP).apply {
                        setLocalMatrix(GMatrix().apply { setScale(w * 0.48f, h * 0.60f); postTranslate(w / 2, h / 2) }) }
                    cv.drawRect(0f, 0f, w, h, p); p.shader = null }
            }
            val bar = ((h - w / 2.39f) / 2f).coerceAtLeast(h * 0.08f)
            p.color = Color.BLACK; cv.drawRect(0f, 0f, w, bar, p); cv.drawRect(0f, h - bar, w, h, p)
            fun near(at: Float) = (1f - kotlin.math.abs(t - at) / 0.22f).coerceIn(0f, 1f)
            val dip = maxOf((1f - t / 0.9f).coerceIn(0f, 1f), near(act.cut2), near(act.cut3), maxOf(near(act.cut4), ((t - (act.end - 0.7f)) / 0.7f).coerceIn(0f, 1f)))
            if (dip > 0f) { p.color = Color.argb((255 * dip).toInt(), 0, 0, 0); cv.drawRect(0f, 0f, w, h, p) }
            p.color = Color.BLACK
        }
    }
}
