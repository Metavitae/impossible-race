package com.metavitae.impossiblerace

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.media.MediaPlayer
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/** The pit garage as a short film, after the podium, for the player who came 4th or lower or whose ship broke. One tap skips. */
class GarageActivity : Activity() {
    private lateinit var gl: GLSurfaceView
    private var player: MediaPlayer? = null
    private var done = false

    companion object {
        /** place 1..6; out = the ship broke; dmg and parts as the race left them; winner = the winning ship's colour. */
        fun intent(c: Context, place: Int, out: Boolean, final: Boolean, dmg: FloatArray, parts: IntArray, winner: FloatArray, ship: Int = Crew.ship): Intent =
            Intent(c, GarageActivity::class.java).putExtra("ship", ship).putExtra("place", place).putExtra("out", out).putExtra("final", final).putExtra("dmg", dmg.copyOf(4)).putExtra("parts", parts.copyOf(5)).putExtra("winner", winner.copyOf(3))
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_FULLSCREEN)
        gl = GLSurfaceView(this); gl.setEGLContextClientVersion(2); gl.setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        gl.setRenderer(Film(this, intent.getIntExtra("ship", 0).coerceIn(0, 5), intent.getFloatArrayExtra("dmg") ?: FloatArray(4), intent.getIntArrayExtra("parts") ?: IntArray(5), intent.getFloatArrayExtra("winner") ?: floatArrayOf(1f, 0.8f, 0.3f), { runOnUiThread { play() } }, { runOnUiThread { end() } }))
        // the first moments don't count: a player still tapping to race must not skip the film by accident (Dec 23)
        val born = android.os.SystemClock.uptimeMillis()
        gl.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN && android.os.SystemClock.uptimeMillis() - born > 2000) end(); true }
        val root = FrameLayout(this); root.addView(gl, ViewGroup.LayoutParams(-1, -1))
        val w = resources.displayMetrics.let { maxOf(it.widthPixels, it.heightPixels) }; val h = resources.displayMetrics.let { minOf(it.widthPixels, it.heightPixels) }
        fun words(s: String, size: Float, col: Int, top: Float) = root.addView(TextView(this).apply { text = s; setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, h * size); setTextColor(col); typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); letterSpacing = 0.06f; gravity = Gravity.CENTER; setShadowLayer(h * 0.012f, 0f, 0f, Color.BLACK) },
            FrameLayout.LayoutParams((w * 0.5f).toInt(), -2, Gravity.TOP or Gravity.START).apply { leftMargin = (w * 0.43f).toInt(); topMargin = (h * top).toInt() })
        val p = intent.getIntExtra("place", 6)
        words(if (intent.getBooleanExtra("out", false)) tr("SHIP DOWN!") else when (p) { 1 -> tr("1ST"); 2 -> tr("2ND"); 3 -> tr("3RD"); else -> tr("{0}TH", p) } + tr(" PLACE"), 0.092f, Color.WHITE, 0.075f)
        words(if (intent.getBooleanExtra("final", false)) tr("What a season!") else tr("Next race is ours!"), 0.045f, Color.rgb(255, 214, 120), 0.195f)
        setContentView(root)
    }
    private fun play() { if (done || player != null) return; player = try { MediaPlayer.create(this, R.raw.pit_garage)?.apply { val v = Settings.musicVol(this@GarageActivity); setVolume(v, v); start() } } catch (e: Exception) { null } }
    private fun end() { if (done) return; done = true; finish(); overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out) }
    /** The film fills the whole screen: no phone buttons over it. */
    private fun fullScreen() {
        if (android.os.Build.VERSION.SDK_INT >= 30) window.insetsController?.let { it.hide(android.view.WindowInsets.Type.systemBars()); it.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
        else @Suppress("DEPRECATION") { window.decorView.systemUiVisibility = (android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE or android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN) }
    }
    override fun onWindowFocusChanged(has: Boolean) { super.onWindowFocusChanged(has); if (has) fullScreen() }
    override fun onPause() { super.onPause(); gl.onPause(); if (done) { player?.release(); player = null } else player?.pause() }
    override fun onResume() { super.onResume(); gl.onResume(); if (!done) player?.start() }
    override fun onDestroy() { super.onDestroy(); player?.release(); player = null }

    private class Film(private val c: Context, private val who: Int, private val dmg: FloatArray, private val parts: IntArray, private val winner: FloatArray, private val onStart: () -> Unit, private val onEnd: () -> Unit) : GLSurfaceView.Renderer {
        private val toon = Toon(); private val wrecks = Wrecks(toon); private val garage = Garage(toon, wrecks); private var skin: ShipBody? = null; private var tex = 0; private val heads = IntArray(2)
        private val key = shipKey(who)
        private var made = 0L; private var t0 = 0L; private var ended = false; private var w = 1; private var h = 1
        private fun bytes(f: String) = c.assets.open(f).use { it.readBytes() }
        private fun texture(b: Bitmap, soft: Boolean): Int { val id = IntArray(1); GLES20.glGenTextures(1, id, 0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, if (soft) GLES20.GL_LINEAR_MIPMAP_LINEAR else GLES20.GL_LINEAR); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0); if (soft) GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D); b.recycle(); return id[0] }
        override fun onSurfaceCreated(g: GL10?, cfg: EGLConfig?) {
            GLES20.glClearColor(0.03f, 0.035f, 0.10f, 1f); toon.init(); toon.inkCap = 0.0036f; wrecks.init()
            garage.init(if (who == 0) floatArrayOf(0.95f, 0.16f, 0.45f) else FloatArray(3) { com.metavitae.impossiblerace.engine.Rival.colorOf(who)[it] * 0.86f }, floatArrayOf(0.95f, 0.95f, 0.98f), winner)
            try {
                val size = bytes("ships/$key.txt").decodeToString(); val sz = size.trim().split(" ").map { it.toFloat() }
                skin = ShipBody.read(bytes("ships/$key.mesh"), sz[0], sz[1]); tex = texture(c.assets.open("ships/$key.webp").use { BitmapFactory.decodeStream(it) }, true)
                for ((i, n) in listOf(Faces.one(who), Faces.two(who)).withIndex()) heads[i] = texture(c.assets.open("pilots/head_$n.webp").use { BitmapFactory.decodeStream(it) }, false)
                if (!wrecks.ready) wrecks.load(mapOf(key to bytes("ships/$key.wreck")), mapOf(key to size))
            } catch (e: Exception) { android.util.Log.w("SixSuns", "garage: $e"); ended = true; onEnd() }
            if (made == 0L) made = System.nanoTime()
        }
        override fun onSurfaceChanged(g: GL10?, w: Int, h: Int) { this.w = w; this.h = h; GLES20.glViewport(0, 0, w, h) }
        override fun onDrawFrame(g: GL10?) {
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT); val now = System.nanoTime(); val s = skin ?: return
            if (t0 == 0L) { if (!wrecks.ready && now - made < 3_000_000_000L) return; t0 = now; onStart() }   // the wing must be read before it can fall off
            val t = (now - t0) / 1e9f; if (t > Garage.LENGTH && !ended) { ended = true; onEnd() }
            garage.size(w, h, t); garage.draw(t, key, s, tex, dmg, parts, heads)
        }
    }
}
