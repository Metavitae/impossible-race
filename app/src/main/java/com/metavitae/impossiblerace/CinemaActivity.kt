package com.metavitae.impossiblerace

import android.app.Activity
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.os.Bundle
import android.os.SystemClock
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import com.metavitae.impossiblerace.engine.Cosmos
import org.json.JSONObject
import java.text.Normalizer

/**
 * The cinematic presentations (founder, Nov 11): instead of text to read, the narrator tells the story while the camera
 * travels across the founder's concept sheet of each Sun's system: the Sun, ruler of its domain, then each planet and the
 * danger it holds. Modes: "origin" (the Grand Prix's origin, over all six systems), "sun" (a Sun and its five planets),
 * "planet" (the next race's planet: PlanetFilmActivity). Tap or SKIP to leave; it ends by itself when the narrator is done.
 */
class CinemaActivity : Activity(), Choreographer.FrameCallback {
    private lateinit var img: ImageView; private lateinit var img2: ImageView
    private lateinit var sub: android.widget.TextView
    private var player: MediaPlayer? = null; private var score: MediaPlayer? = null; private var duck = 1f   // How it began has its own orchestra (founder, Dec 22)
    private var t0 = 0L; private var length = 10f; private var done = false
    private val keys = ArrayList<FloatArray>()            // {time, cx, cy, zoom}
    private var cues = ArrayList<Triple<Float, Float, String>>()
    private var sheets = IntArray(0); private var sheetAt = -1
    private var bw = 1; private var bh = 1
    private val dp get() = resources.displayMetrics.density

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_FULLSCREEN)
        val mode = intent.getStringExtra("mode") ?: "sun"
        val sun = intent.getIntExtra("sun", 0); val planet = intent.getIntExtra("planet", 0)
        // the Suns' films (founder, Nov 12: Auren approved, "keep on with the rest of them")
        if (mode == "sun") { startActivity(android.content.Intent(this, FilmActivity::class.java).putExtra("sun", sun)); finish(); return }
        // the Grand Prix won: the Star Captain's celebration, then the credits, then the two roads (founder, Dec 22)
        if (mode == "end") { startActivity(android.content.Intent(this, StarCaptainActivity::class.java).putExtra("who", intent.getIntExtra("who", 0))); finish(); return }
        // each planet, new 3D shots (founder's Grand Prix flow, step 6)
        if (mode == "planet") { startActivity(android.content.Intent(this, PlanetFilmActivity::class.java).putExtra("planet", planet)); finish(); return }
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        img = ImageView(this).apply { scaleType = ImageView.ScaleType.MATRIX }
        img2 = ImageView(this).apply { scaleType = ImageView.ScaleType.MATRIX; alpha = 0f }
        root.addView(img, FrameLayout.LayoutParams(-1, -1)); root.addView(img2, FrameLayout.LayoutParams(-1, -1))
        // a soft dark edge, so the sheet feels like a window into space
        root.addView(View(this).apply { background = GradientDrawable().apply { gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = resources.displayMetrics.widthPixels * 0.62f; colors = intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(0xC0, 0, 0, 0)) } }, FrameLayout.LayoutParams(-1, -1))
        val title = Look.text(this, 13f, Color.argb(0xDD, 255, 255, 255), true).apply { letterSpacing = 0.2f
            text = when (mode) { "origin" -> "THE SIX SUNS GRAND PRIX"; "end" -> "UMBRA · FINAL · THE ECLIPSE PASSES"; else -> "SUN ${sun + 1} OF 6 · ${Cosmos.SUNS[sun].name.uppercase()}" }
            setShadowLayer(10f, 0f, 0f, Color.BLACK) }
        root.addView(title, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { leftMargin = (20 * dp).toInt(); topMargin = (16 * dp).toInt() })
        val skip = Look.text(this, 13f, Color.WHITE, true).apply { text = "SKIP  ›"; background = Look.glass(this@CinemaActivity, 16f); setPadding((14 * dp).toInt(), (7 * dp).toInt(), (14 * dp).toInt(), (7 * dp).toInt()); setOnClickListener { end() } }
        root.addView(skip, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { rightMargin = (20 * dp).toInt(); topMargin = (14 * dp).toInt() })
        sub = Look.text(this, Settings.subSize(this, 17f), Color.WHITE, true).apply { gravity = Gravity.CENTER; maxWidth = (620 * dp).toInt(); setShadowLayer(12f, 0f, 0f, Color.BLACK)
            background = Look.glass(this@CinemaActivity, 14f, Color.argb(0x88, 0, 0, 0), Color.TRANSPARENT); setPadding((16 * dp).toInt(), (8 * dp).toInt(), (16 * dp).toInt(), (8 * dp).toInt()); alpha = 0f }
        root.addView(sub, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = (22 * dp).toInt() })
        root.setOnClickListener { end() }
        setContentView(root)

        val key = when (mode) { "origin" -> "origin"; "end" -> "end"; else -> "sun$sun" }
        try {
            val tj = JSONObject(assets.open("narration/timing.json").bufferedReader().readText()).getJSONObject(key)
            length = tj.getDouble("length").toFloat()
            val cj = tj.getJSONArray("cues")
            for (i in 0 until cj.length()) { val c = cj.getJSONArray(i); cues.add(Triple(c.getDouble(0).toFloat(), c.getDouble(1).toFloat(), c.getString(2))) }
        } catch (e: Exception) { }
        when (mode) {
            "origin" -> { sheets = intArrayOf(0, 1, 2, 3, 4, 5); showSheet(0) }
            "end" -> { sheets = intArrayOf(5); showSheet(0); sunShots(5) }
            else -> { sheets = intArrayOf(sun); showSheet(0); sunShots(sun) }
        }
        val quiet = intent.getBooleanExtra("quiet", false)
        if (mode == "origin") score = try { MediaPlayer().apply { val fd = assets.openFd("film/origin_score.ogg"); setDataSource(fd.fileDescriptor, fd.startOffset, fd.length); fd.close(); val v = if (quiet) 0f else Settings.musicVol(this@CinemaActivity); setVolume(v, v); prepare(); start() } } catch (e: Exception) { null }
        player = try { MediaPlayer().apply {
            val fd = assets.openFd("narration/$key.ogg"); setDataSource(fd.fileDescriptor, fd.startOffset, fd.length); fd.close()
            val v = if (quiet) 0f else Settings.narrator(this@CinemaActivity); setVolume(v, v); prepare(); setOnCompletionListener { img.postDelayed({ end() }, if (score != null) 2200L else 1200L) }; start() }
        } catch (e: Exception) { null }
        t0 = SystemClock.uptimeMillis()
        Choreographer.getInstance().postFrameCallback(this)
    }

    // ---------- the founder's sheets and where things are on them (from the 900 x 514 reading of each sheet) ----------
    private val FILES = arrayOf("auren", "cobre", "brasa", "cian", "albor", "umbra")
    private val SUN_AT = arrayOf(intArrayOf(440, 187), intArrayOf(455, 180), intArrayOf(520, 236), intArrayOf(430, 217), intArrayOf(450, 175), intArrayOf(440, 191))
    /** Per Sun, per planet: the planet itself, then its danger scene. */
    private val PLANET_AT = arrayOf(
        arrayOf(intArrayOf(285, 132, 95, 167), intArrayOf(275, 282, 95, 372), intArrayOf(440, 357, 360, 452), intArrayOf(610, 277, 790, 352), intArrayOf(595, 137, 790, 157)),
        arrayOf(intArrayOf(270, 135, 90, 165), intArrayOf(635, 145, 805, 165), intArrayOf(275, 295, 90, 325), intArrayOf(630, 305, 805, 320), intArrayOf(455, 355, 420, 445)),
        arrayOf(intArrayOf(245, 126, 245, 126), intArrayOf(275, 311, 65, 326), intArrayOf(470, 371, 65, 411), intArrayOf(655, 331, 800, 336), intArrayOf(695, 146, 800, 96)),
        arrayOf(intArrayOf(285, 127, 80, 192), intArrayOf(540, 97, 80, 337), intArrayOf(600, 262, 790, 82), intArrayOf(485, 377, 790, 227), intArrayOf(285, 332, 790, 377)),
        arrayOf(intArrayOf(255, 180, 180, 165), intArrayOf(650, 175, 775, 165), intArrayOf(660, 300, 810, 320), intArrayOf(225, 355, 90, 405), intArrayOf(560, 385, 415, 420)),
        arrayOf(intArrayOf(215, 146, 85, 181), intArrayOf(635, 166, 85, 286), intArrayOf(240, 306, 85, 396), intArrayOf(405, 346, 805, 101), intArrayOf(605, 306, 805, 281)))
    private fun nx(x: Int) = x / 900f; private fun ny(y: Int) = y / 514f

    private fun showSheet(i: Int) {
        if (i == sheetAt || i !in sheets.indices) return
        val bmp = try { assets.open("systems/${FILES[sheets[i]]}.jpg").use { BitmapFactory.decodeStream(it) } } catch (e: Exception) { null } ?: return
        bw = bmp.width; bh = bmp.height
        if (sheetAt < 0) img.setImageBitmap(bmp)
        else { img2.setImageBitmap(bmp); img2.alpha = 0f; img2.animate().alpha(1f).setDuration(900).withEndAction { img.setImageBitmap(bmp); img2.alpha = 0f }.start() }
        sheetAt = i
    }
    private fun plain(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").lowercase()

    /** A Sun: wide, then the Sun, then each planet as the narrator names it (the planet, then its danger), then wide again. */
    private fun sunShots(sun: Int) {
        val s = SUN_AT[sun]; keys.add(floatArrayOf(0f, 0.5f, 0.5f, 1f)); keys.add(floatArrayOf(1.2f, nx(s[0]), ny(s[1]), 2.0f))
        val names = Cosmos.SUNS[sun].planets.map { plain(it.name) }
        var last = -1
        for ((start, end, text) in cues) {
            val t = plain(text); val i = names.indexOfFirst { n -> Regex("\\b$n\\b").containsMatchIn(t) }
            if (i >= 0 && i != last) { val p = PLANET_AT[sun][i]
                keys.add(floatArrayOf(start, nx(p[0]), ny(p[1]), 2.6f))
                keys.add(floatArrayOf(start + (end - start) * 0.45f, nx(p[2]), ny(p[3]), 2.8f)); last = i }
            else if (i < 0 && last >= 4) { keys.add(floatArrayOf(start, 0.5f, 0.5f, 1.05f)); last = 99 }
        }
    }

    // ---------- every frame: the camera eases from key to key; the subtitle follows the narrator ----------
    private var shownCue = -1
    override fun doFrame(frameTimeNanos: Long) {
        if (done) return
        val t = (SystemClock.uptimeMillis() - t0) / 1000f
        if (sheets.size > 1) showSheet(((t / kotlin.math.max(1f, length)) * sheets.size).toInt().coerceIn(0, sheets.size - 1))
        // camera: origin drifts slowly over each sheet; the others follow their keys (1.6 s eased moves)
        var cx = 0.5f; var cy = 0.5f; var z = 1f
        if (sheets.size > 1) { val seg = length / sheets.size; val f = ((t % seg) / seg).coerceIn(0f, 1f); z = 1.0f + 0.15f * f; cx = 0.48f + 0.04f * f; cy = 0.5f }
        else if (keys.isNotEmpty()) {
            var a = keys[0]; var bk = keys[0]
            for (k in keys) { if (k[0] <= t) { a = bk; bk = k } }
            val prev = a; val cur = bk
            val e = ease(((t - cur[0]) / 1.6f).coerceIn(0f, 1f))
            cx = prev[1] + (cur[1] - prev[1]) * e; cy = prev[2] + (cur[2] - prev[2]) * e; z = prev[3] + (cur[3] - prev[3]) * e
        }
        place(img, cx, cy, z); place(img2, cx, cy, z)
        val c = cues.indexOfFirst { t >= it.first && t < it.second + 0.4f }
        if (score != null && !intent.getBooleanExtra("quiet", false)) { duck += ((if (c >= 0) 0.45f else 0.95f) - duck) * 0.06f; val out = ((length + 2.1f - t) / 0.8f).coerceIn(0f, 1f); val m = duck * out * Settings.musicVol(this); score?.setVolume(m, m) }
        if (c != shownCue) { shownCue = c
            if (c >= 0 && Settings.subtitles(this)) { sub.text = cues[c].third; sub.animate().alpha(1f).setDuration(220).start() } else sub.animate().alpha(0f).setDuration(260).start() }
        if (player == null && t > length + 1f) end()
        Choreographer.getInstance().postFrameCallback(this)
    }
    private fun ease(x: Float) = if (x < 0.5f) 4 * x * x * x else 1 - Math.pow((-2.0 * x + 2), 3.0).toFloat() / 2
    /** Point the sheet so (cx, cy) of it sits in the middle of the screen at this zoom (the sheet always fills the screen). */
    private fun place(v: ImageView, cx: Float, cy: Float, zoom: Float) {
        val vw = v.width.toFloat(); val vh = v.height.toFloat(); if (vw <= 0) return
        val s = maxOf(vw / bw, vh / bh) * zoom
        var tx = vw / 2 - cx * bw * s; var ty = vh / 2 - cy * bh * s
        tx = tx.coerceIn(vw - bw * s, 0f); ty = ty.coerceIn(vh - bh * s, 0f)
        val m = Matrix(); m.setScale(s, s); m.postTranslate(tx, ty); v.imageMatrix = m
    }

    private fun end() {
        if (done) return
        done = true
        try { player?.stop(); player?.release() } catch (e: Exception) { }
        try { score?.release() } catch (e: Exception) { }
        player = null; score = null
        setResult(RESULT_OK)
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }
    override fun onPause() { super.onPause(); if (isFinishing) { try { player?.release(); score?.release() } catch (e: Exception) { }; player = null; score = null } else { player?.pause(); score?.pause() } }
    override fun onResume() { super.onResume(); if (!done) { player?.start(); score?.start() } }
}
