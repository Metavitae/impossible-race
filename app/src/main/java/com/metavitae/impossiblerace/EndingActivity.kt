package com.metavitae.impossiblerace

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.media.MediaPlayer
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.sin

/**
 * After the last race, when the player is the Star Captain (story, clean version, Nov 12): the credits, then a quiet,
 * dim plain room: a table, a sheet of paper with two lines, a screen on the wall where far ships are only small spheres
 * of light. NO choice and NO buttons (founder, Nov 23): the narrator reveals why the Grand Prix exists, tells both roads
 * (stay in the light, or through the door), and the game ends on ADMIRALTY OF THE STARS, the next game. Calm: no flashes,
 * no music, nothing loud. (The narrator's line before the credits plays in CinemaActivity, mode "end".)
 */
class EndingActivity : Activity() {
    private val dp get() = resources.displayMetrics.density
    private lateinit var root: FrameLayout
    private lateinit var sub: TextView
    private var player: MediaPlayer? = null
    private val cues = ArrayList<Triple<Float, Float, String>>()
    private var t0 = 0L

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_FULLSCREEN)
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(root)
        if (intent.getBooleanExtra("room", false)) showRoom() else showCredits()
    }

    // ---------- the credits ----------
    private fun showCredits() {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        fun head(s: String) = col.addView(Look.text(this, 12f, Color.rgb(214, 190, 128), true).apply { text = s; letterSpacing = 0.3f; gravity = Gravity.CENTER; setPadding(0, (26 * dp).toInt(), 0, (6 * dp).toInt()) })
        fun line(s: String, size: Float = 16f) = col.addView(Look.text(this, size, Color.argb(0xEE, 255, 255, 255)).apply { text = s; gravity = Gravity.CENTER })
        line("KITHE PRESENTS", 13f)
        col.addView(Look.text(this, 34f, bold = true).apply { text = "SIX SUNS GP"; letterSpacing = 0.08f; gravity = Gravity.CENTER; setShadowLayer(18f, 0f, 0f, Color.argb(0xAA, 255, 185, 56)) })
        line("501 AGP", 13f)
        head("YOUR STAR CAPTAIN"); line("You")
        head("THE SIX SUNS"); line("Auren · Cobre · Brasa · Cian · Albor · Umbra")
        head("THE PILOTS"); line("Kessa Vane · Bram Okoro · Ilse Maru"); line("Tavo Rennick · Mira Doshan")
        head("IN THE COMMENTARY BOOTH"); line("Lyra and Dex")
        head("THE SUNS IN THE SKY"); line("NOAA GOES-19 SUVI images (public domain). Not endorsed by NOAA.", 13f)
        head("THE MOONS AND METEORITES"); line("NASA LRO Moon map, CGI Moon Kit (public domain). Not endorsed by NASA.", 13f)
        head("THE MUSES"); line("Ennio Morricone · Vangelis · Nino Rota · John Williams")
        line("Their music inspired ours. They had no part in this game and do not endorse it.", 13f)
        head("THE MUSIC"); line("Real orchestra samples: VSCO-2-CE, Versilian Studios (CC0)", 13f)
        head("THE NARRATOR'S VOICE"); line("Chatterbox, Resemble AI (MIT) · Kokoro-82M (Apache 2.0)", 13f)
        head("THANK YOU"); line("To every tester and every player who raced the Six Suns.")
        // The list is taller than the screen: give it its full height. Left to the screen it was squeezed to one
        // screenful, so everything after the pilots was cut off and the room came too early (founder, Dec 22).
        val w = resources.displayMetrics.widthPixels
        col.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.clipChildren = false
        root.addView(col, FrameLayout.LayoutParams(-1, col.measuredHeight, Gravity.TOP))
        val h = resources.displayMetrics.heightPixels.toFloat()
        col.translationY = h
        col.post {
            col.animate().translationY(-col.height.toFloat()).setDuration(((h + col.height) / (38 * dp) * 1000).toLong())
                .setInterpolator(android.view.animation.LinearInterpolator()).withEndAction { showRoom() }.start()
        }
        root.setOnClickListener { col.animate().cancel(); showRoom() }   // tap: on to the room
    }

    // ---------- the plain room ----------
    private var roomShown = false
    private fun showRoom() {
        if (roomShown) return; roomShown = true
        root.removeAllViews(); root.setOnClickListener(null)
        root.alpha = 0f; root.animate().alpha(1f).setDuration(1800).start()
        root.addView(RoomView(this), FrameLayout.LayoutParams(-1, -1))
        sub = Look.text(this, Settings.subSize(this, 18f), Color.argb(0xEE, 255, 255, 255), true).apply { gravity = Gravity.CENTER; maxWidth = (640 * dp).toInt(); alpha = 0f
            background = Look.glass(this@EndingActivity, 14f, Color.argb(0x99, 0, 0, 0), Color.TRANSPARENT); setPadding((16 * dp).toInt(), (8 * dp).toInt(), (16 * dp).toInt(), (8 * dp).toInt()) }
        root.addView(sub, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = (18 * dp).toInt() })
        root.postDelayed({ if (!isFinishing) speak("after") }, 3500)   // the narrator tells both roads (no choice)
    }

    /** The narrator's telling, with its subtitles; then the next game's name and a quiet BACK. */
    private fun speak(key: String) {
        try {
            val tj = JSONObject(assets.open("narration/timing.json").bufferedReader().readText()).getJSONObject(key)
            val cj = tj.getJSONArray("cues")
            for (i in 0 until cj.length()) { val c = cj.getJSONArray(i); cues.add(Triple(c.getDouble(0).toFloat(), c.getDouble(1).toFloat(), c.getString(2))) }
        } catch (e: Exception) { }
        player = try { MediaPlayer().apply {
            val fd = assets.openFd("narration/$key.ogg"); setDataSource(fd.fileDescriptor, fd.startOffset, fd.length); fd.close()
            val v = Settings.voices(this@EndingActivity); setVolume(v, v); prepare(); setOnCompletionListener { done() }; start() }
        } catch (e: Exception) { null }
        if (player == null) done()
        t0 = SystemClock.uptimeMillis(); root.post(subTick)
    }
    private val subTick = object : Runnable {
        override fun run() {
            if (isFinishing) return
            val t = (SystemClock.uptimeMillis() - t0) / 1000f
            val c = cues.firstOrNull { t >= it.first && t < it.second + 0.4f }
            if (c != null && Settings.subtitles(this@EndingActivity)) { if (sub.text != c.third) sub.text = c.third; sub.alpha = 1f } else sub.alpha = 0f
            root.postDelayed(this, 100)
        }
    }
    private fun done() {
        sub.animate().alpha(0f).setDuration(800).start()
        val title = Look.text(this, 30f, Color.rgb(214, 190, 128), true).apply { text = "ADMIRALTY OF THE STARS"; letterSpacing = 0.18f; gravity = Gravity.CENTER; alpha = 0f
            setShadowLayer(16f, 0f, 0f, Color.argb(0x88, 150, 220, 255)) }
        root.addView(title, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        root.getChildAt(0)?.animate()?.alpha(0.25f)?.setDuration(3000)?.start()
        title.animate().alpha(1f).setStartDelay(1200).setDuration(3000).start()
        val back = Look.text(this, 14f, Color.WHITE, true).apply { text = "BACK  ›"; gravity = Gravity.CENTER; background = Look.glass(this@EndingActivity, 18f)
            setPadding((18 * dp).toInt(), (9 * dp).toInt(), (18 * dp).toInt(), (9 * dp).toInt()); alpha = 0f; setOnClickListener { finish() } }
        root.addView(back, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { rightMargin = (22 * dp).toInt(); bottomMargin = (22 * dp).toInt() })
        back.animate().alpha(1f).setStartDelay(1500).setDuration(1200).start()
    }

    override fun onPause() { super.onPause(); if (isFinishing) { try { player?.release() } catch (e: Exception) { }; player = null } else player?.pause() }
    override fun onResume() { super.onResume(); player?.let { if (!it.isPlaying) try { it.start() } catch (e: Exception) { } } }

    /** The room itself: dim wall, a screen with far ships as small spheres of light, a table and the sheet of paper. */
    private class RoomView(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(60, 52, 44); textAlign = Paint.Align.CENTER; typeface = android.graphics.Typeface.SERIF }
        private val t0 = SystemClock.uptimeMillis()
        private val ships = Array(9) { i -> floatArrayOf((i * 0.137f + 0.07f) % 1f, (i * 0.311f + 0.2f) % 1f, 0.6f + (i % 3) * 0.25f, i * 1.7f) }
        override fun onDraw(cv: Canvas) {
            val w = width.toFloat(); val h = height.toFloat(); val t = (SystemClock.uptimeMillis() - t0) / 1000f
            // the wall: dim, warm, a soft pool of light from above the table
            p.shader = LinearGradient(0f, 0f, 0f, h, Color.rgb(22, 20, 19), Color.rgb(10, 9, 9), Shader.TileMode.CLAMP); cv.drawRect(0f, 0f, w, h, p)
            p.shader = RadialGradient(w * 0.5f, h * 0.62f, w * 0.42f, Color.argb(0x40, 255, 220, 170), Color.TRANSPARENT, Shader.TileMode.CLAMP); cv.drawRect(0f, 0f, w, h, p)
            p.shader = null
            // the screen on the wall: far ships, only spheres of light (the radar spheres' look)
            val sx = w * 0.31f; val sy = h * 0.12f; val sw = w * 0.38f; val sh = h * 0.30f
            p.color = Color.rgb(30, 30, 32); cv.drawRoundRect(sx - 6, sy - 6, sx + sw + 6, sy + sh + 6, 10f, 10f, p)
            p.color = Color.rgb(4, 7, 12); cv.drawRoundRect(sx, sy, sx + sw, sy + sh, 6f, 6f, p)
            for (s in ships) {
                val x = sx + ((s[0] + t * 0.004f * s[2]) % 1f) * sw; val y = sy + (s[1] + 0.03f * sin(t * 0.2f + s[3])) * sh
                val r = (3.2f + 1.2f * sin(t * 0.8f + s[3])) * resources.displayMetrics.density
                p.shader = RadialGradient(x, y, r * 3.5f, Color.argb(0x90, 150, 220, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP); cv.drawCircle(x, y, r * 3.5f, p)
                p.shader = null; p.color = Color.argb(0xDD, 210, 240, 255); cv.drawCircle(x, y, r * 0.7f, p)
            }
            // the table
            val ty = h * 0.60f
            val top = android.graphics.Path().apply { moveTo(w * 0.24f, ty); lineTo(w * 0.76f, ty); lineTo(w * 0.86f, h * 0.80f); lineTo(w * 0.14f, h * 0.80f); close() }
            p.color = Color.rgb(48, 36, 28); cv.drawPath(top, p)
            p.color = Color.rgb(34, 26, 20); cv.drawRect(w * 0.14f, h * 0.80f, w * 0.86f, h * 0.83f, p)
            // the sheet of paper with two lines
            cv.save(); cv.rotate(-2.5f, w * 0.5f, h * 0.69f)
            val pw = w * 0.20f; val ph = h * 0.13f
            p.color = Color.rgb(214, 204, 186); cv.drawRect(w * 0.5f - pw / 2, h * 0.625f, w * 0.5f + pw / 2, h * 0.625f + ph, p)
            txt.textSize = ph * 0.20f
            cv.drawText("The Grand Prix is yours.", w * 0.5f, h * 0.625f + ph * 0.40f, txt)
            cv.drawText("Where will you go now?", w * 0.5f, h * 0.625f + ph * 0.72f, txt)
            cv.restore()
            postInvalidateOnAnimation()
        }
    }
}
