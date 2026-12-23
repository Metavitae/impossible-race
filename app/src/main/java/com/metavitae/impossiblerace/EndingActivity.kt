package com.metavitae.impossiblerace

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.media.MediaPlayer
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import com.metavitae.impossiblerace.engine.Cosmos

/**
 * The credits: after the Star Captain's celebration, before the two roads (founder, Dec 22). The band goes on playing, and
 * each part of the list has its picture beside it. A tap goes on. (The plain room with the table that used to follow is gone:
 * see RoadsActivity.) The list is given its full height: left to the screen it was squeezed to one screenful and cut off.
 */
class EndingActivity : Activity(), android.view.Choreographer.FrameCallback {
    private val dp get() = resources.displayMetrics.density
    private var player: MediaPlayer? = null; private var gone = false; private var away = false
    private lateinit var root: FrameLayout; private lateinit var col: LinearLayout; private var last = 0L; private var at = 0f; private var top = 0f; private var stop = 0f; private var dur = 1f
    private val heads = ArrayList<Pair<View, List<String>>>(); private var shown = -1; private var front = 0
    private val pics by lazy { arrayOf(ImageView(this), ImageView(this)) }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_FULLSCREEN)
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK); clipChildren = false }
        setContentView(root)
        val w = resources.displayMetrics.widthPixels; val h = resources.displayMetrics.heightPixels
        for (v in pics) { v.scaleType = ImageView.ScaleType.FIT_CENTER; v.alpha = 0f; root.addView(v, FrameLayout.LayoutParams((w * 0.40f).toInt(), (h * 0.82f).toInt(), Gravity.CENTER_VERTICAL or Gravity.START).apply { leftMargin = (w * 0.05f).toInt() }) }
        val cw = (w * 0.50f).toInt(); col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        fun line(s: String, size: Float = 16f) = col.addView(Look.text(this, size, Color.argb(0xEE, 255, 255, 255)).apply { text = s; gravity = Gravity.CENTER })
        fun head(s: String, vararg pic: String) { val v = Look.text(this, 12f, Color.rgb(214, 190, 128), true).apply { text = s; letterSpacing = 0.3f; gravity = Gravity.CENTER; setPadding(0, (34 * dp).toInt(), 0, (6 * dp).toInt()) }; col.addView(v); heads.add(v to pic.toList()) }
        val me = if (Settings.avatarMan(this)) "player_m" else "player_w"
        head("KITHE PRESENTS", "suns/${Cosmos.SUNS[0].texture().substringAfterLast('/')}")
        col.addView(Look.text(this, 34f, bold = true).apply { text = "SIX SUNS GP"; letterSpacing = 0.08f; gravity = Gravity.CENTER; setShadowLayer(18f, 0f, 0f, Color.argb(0xAA, 255, 185, 56)) })
        line("501 AGP", 13f)
        // like a film's cast (founder, Dec 22): the character on the left, the person who plays it on the right
        fun cast(who: String, by: String) { val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, (3 * dp).toInt(), 0, (3 * dp).toInt()) }
            r.addView(Look.text(this, 14f, Color.argb(0xB0, 255, 255, 255)).apply { text = who; gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = (12 * dp).toInt() })
            r.addView(Look.text(this, 16f, Color.WHITE, true).apply { text = by; gravity = Gravity.START }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = (12 * dp).toInt() })
            col.addView(r, LinearLayout.LayoutParams(-1, -2)) }
        // any of the six can be the Star Captain; the other five are the cast
        val who = intent.getIntExtra("who", 0).coerceIn(0, 5); val star = Gp.starName(this, who)
        fun character(i: Int) = if (i == 0) PilotNames.MINE else PilotNames.character(i - 1)
        fun pic(i: Int) = "pilots/${if (i == 0) me else Faces.of(i - 1)}.jpg"
        head("STARRING", pic(who)); line(star, 24f); line(if (who == 0 || star == character(who)) "as the Star Captain" else "as ${character(who)}, the Star Captain", 14f)
        val rest = (0..5).filter { it != who }
        head("THE CAST", *rest.map { pic(it) }.toTypedArray())
        for (k in rest) cast(character(k), if (k == 0) Settings.name(this).ifBlank { if (Settings.avatarMan(this)) "Himself" else "Herself" } else PilotNames.actor(this, k - 1))
        head("THE SIX SUNS", "systems/auren.jpg", "systems/cobre.jpg", "systems/brasa.jpg", "systems/cian.jpg", "systems/albor.jpg", "systems/umbra.jpg")
        for (s in Cosmos.SUNS) line(s.name)
        head("IN THE COMMENTARY BOOTH", "systems/cian.jpg"); line("Lyra and Dex")
        head("THE SUNS IN THE SKY", "suns/sun_304.jpg", "suns/sun_131.jpg"); line("NOAA GOES-19 SUVI images (public domain).\nNot endorsed by NOAA.", 13f)
        head("THE MOONS AND METEORITES", "moon.jpg"); line("NASA LRO Moon map, CGI Moon Kit (public domain).\nNot endorsed by NASA.", 13f)
        head("THE MUSES", "systems/umbra.jpg"); line("Ennio Morricone · Vangelis · Nino Rota\nJohn Williams · Yoko Kanno")
        line("Their music inspired ours. They had no part in this game\nand do not endorse it.", 13f)
        head("THE MUSIC", "suns/sun_094.jpg"); line("Made with ACE-Step 1.5 (MIT)", 13f)
        head("THE NARRATOR'S VOICE", "systems/auren.jpg"); line("Chatterbox, Resemble AI (MIT)\nKokoro-82M (Apache 2.0)", 13f)
        head("THANK YOU", "pilots/$me.jpg"); line("To every tester and every player\nwho raced the Six Suns.")
        col.measure(View.MeasureSpec.makeMeasureSpec(cw, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val tall = col.measuredHeight
        root.addView(col, FrameLayout.LayoutParams(cw, tall, Gravity.TOP or Gravity.END).apply { rightMargin = (w * 0.03f).toInt() })
        // soft edges, so the list comes out of the dark and goes back into it
        root.addView(object : View(this) { private val p = Paint(); override fun onDraw(cv: Canvas) { val e = height * 0.16f
            p.shader = LinearGradient(0f, 0f, 0f, e, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP); cv.drawRect(0f, 0f, width.toFloat(), e, p)
            p.shader = LinearGradient(0f, height - e, 0f, height.toFloat(), Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP); cv.drawRect(0f, height - e, width.toFloat(), height.toFloat(), p) } }, FrameLayout.LayoutParams(-1, -1))
        player = try { MediaPlayer().apply { val fd = assets.openFd("film/credits_score.ogg"); setDataSource(fd.fileDescriptor, fd.startOffset, fd.length); fd.close()
            val v = if (intent.getBooleanExtra("quiet", false)) 0f else Settings.musicVol(this@EndingActivity); setVolume(v, v); prepare(); start() } } catch (e: Exception) { null }
        // The last lines stop in the middle of the screen, stay, and fade: nothing runs out before it was read. Its own clock, not
        // Android's animator: on a phone with animations switched off, that one jumped straight to the end.
        top = h.toFloat(); stop = -(tall - h * 0.62f); dur = 45f;   // the last lines arrive as the band ends (its last hit is at 47.1 s)
        at = intent.getFloatExtra("from", 0f); col.translationY = top
        android.view.Choreographer.getInstance().postFrameCallback(this)
        root.setOnClickListener { on() }
        android.util.Log.i("ImpossibleRace", "credits: $tall px tall, screen $h, ${dur.toInt()} s")
    }
    override fun doFrame(ns: Long) {
        if (gone || away) { last = 0L; return }
        if (last != 0L) at += ((ns - last) / 1e9f).coerceAtMost(0.1f); last = ns
        val y = top + (stop - top) * (at / dur).coerceIn(0f, 1f); col.translationY = y; picture(y, resources.displayMetrics.heightPixels)
        val out = ((at - dur - 3.4f) / 1.8f).coerceIn(0f, 1f); root.alpha = 1f - out
        if (out > 0f && !intent.getBooleanExtra("quiet", false)) { val m = (1f - out) * Settings.musicVol(this); player?.setVolume(m, m) }
        if (out >= 1f) { on(); return }
        android.view.Choreographer.getInstance().postFrameCallback(this)
    }

    /** The picture of the part that is now in the middle of the screen; parts with several share their time. */
    private fun picture(y: Float, h: Int) {
        val mid = h * 0.62f; val i = heads.indexOfLast { y + it.first.top < mid }; if (i < 0) return
        val top = heads[i].first.top; val end = if (i + 1 < heads.size) heads[i + 1].first.top else top + (200 * dp).toInt()
        val l = heads[i].second; val k = ((mid - y - top) / (end - top) * l.size).toInt().coerceIn(0, l.size - 1); val id = i * 10 + k
        if (id == shown) return; shown = id
        val bmp = load(l[k]) ?: return
        front = 1 - front; pics[front].apply { setImageBitmap(bmp); animate().cancel(); scaleX = 1f; scaleY = 1f; animate().alpha(1f).scaleX(1.05f).scaleY(1.05f).setDuration(500).start() }
        pics[1 - front].animate().cancel(); pics[1 - front].animate().alpha(0f).setDuration(500).start()
    }
    /** The picture with its edges melted into the black. */
    private fun load(path: String): Bitmap? = try {
        val src = assets.open(path).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { if (path.startsWith("systems") || path.startsWith("moon")) inSampleSize = 2 }) }!!
        val b = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawBitmap(src, 0f, 0f, null); val w = b.width.toFloat(); val h = b.height.toFloat()
        val p = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN); shader = RadialGradient(0f, 0f, 1f, intArrayOf(Color.BLACK, Color.BLACK, Color.TRANSPARENT), floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP).apply { setLocalMatrix(android.graphics.Matrix().apply { setScale(w / 2, h / 2); postTranslate(w / 2, h / 2) }) } }
        c.drawRect(0f, 0f, w, h, p); src.recycle(); b
    } catch (e: Exception) { null }

    private fun on() {
        if (gone) return; gone = true; player?.release(); player = null
        if (!intent.getBooleanExtra("alone", false)) startActivity(android.content.Intent(this, RoadsActivity::class.java).putExtra("who", intent.getIntExtra("who", 0)))
        finish(); @Suppress("DEPRECATION") overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }
    override fun onPause() { super.onPause(); if (isFinishing) { gone = true; player?.release(); player = null } else { away = true; player?.pause() } }
    override fun onResume() { super.onResume(); if (away && !gone) { away = false; last = 0L; player?.start(); android.view.Choreographer.getInstance().postFrameCallback(this) } }
}
