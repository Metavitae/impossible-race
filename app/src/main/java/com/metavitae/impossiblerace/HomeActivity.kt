package com.metavitae.impossiblerace

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** The single place the working name lives, so renaming later is cheap. */
object Names { const val APP = "SIX SUNS GP"; const val NOTE = "501 AGP" }

object Prefs {
    private fun p(c: Context) = c.getSharedPreferences("app", Context.MODE_PRIVATE)
    fun seenHowTo(c: Context) = p(c).getBoolean("howto", false)
    fun setSeenHowTo(c: Context) = p(c).edit().putBoolean("howto", true).apply()
    fun tutorialDone(c: Context) = p(c).getBoolean("tutorial", false)
    fun setTutorialDone(c: Context) = p(c).edit().putBoolean("tutorial", true).apply()
    /** Race against the 4 computer rivals (3 laps), or a ghost run against your own best lap. */
    fun rivals(c: Context) = p(c).getBoolean("rivals", true)
    /** The first Moon pass ever is explained in slow motion, once. */
    fun seenMoon(c: Context) = p(c).getBoolean("moonSeen", false)
    fun setSeenMoon(c: Context) = p(c).edit().putBoolean("moonSeen", true).apply()
    fun setRivals(c: Context, on: Boolean) = p(c).edit().putBoolean("rivals", on).apply()
}

/** Shared look for the menus: dark glass, rounded, bright edges. */
object Look {
    fun glass(c: Context, radius: Float, fill: Int = Color.argb(0x66, 10, 12, 30), stroke: Int = Color.argb(0x50, 255, 255, 255)) =
        GradientDrawable().apply { setColor(fill); cornerRadius = radius * c.resources.displayMetrics.density; setStroke((1 * c.resources.displayMetrics.density).toInt(), stroke) }
    fun space() = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.rgb(8, 6, 26), Color.rgb(2, 2, 10), Color.rgb(14, 4, 24)))
    fun text(c: Context, size: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(c).apply {
        textSize = size; setTextColor(color); includeFontPadding = false
        typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        // never selectable: LightComm's TEST button once selected text on a long hold
        setTextIsSelectable(false); isLongClickable = false
    }

    /** A confirm card inside the app (not a system dialog), with Cancel. */
    fun confirm(a: Activity, title: String, body: String, yes: String, onYes: () -> Unit) {
        val d = a.resources.displayMetrics.density
        val content = a.findViewById<FrameLayout>(android.R.id.content)
        val shade = FrameLayout(a).apply { setBackgroundColor(Color.argb(0x99, 0, 0, 0)); isClickable = true }
        val card = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; background = glass(a, 20f, Color.argb(0xEE, 14, 14, 34)); setPadding((24 * d).toInt(), (20 * d).toInt(), (24 * d).toInt(), (20 * d).toInt()) }
        card.addView(text(a, 19f, bold = true).apply { this.text = title }, LinearLayout.LayoutParams(-2, -2))
        card.addView(View(a), LinearLayout.LayoutParams(1, (10 * d).toInt()))
        card.addView(text(a, 14f, Color.argb(0xDD, 255, 255, 255)).apply { this.text = body; maxWidth = (420 * d).toInt() }, LinearLayout.LayoutParams(-2, -2))
        card.addView(View(a), LinearLayout.LayoutParams(1, (18 * d).toInt()))
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        fun close() { content.removeView(shade) }
        val cancel = text(a, 15f, bold = true).apply { this.text = "Cancel"; gravity = Gravity.CENTER; background = glass(a, 22f); setPadding((22 * d).toInt(), (12 * d).toInt(), (22 * d).toInt(), (12 * d).toInt()); tag = "cancel" }
        val ok = text(a, 15f, bold = true).apply { this.text = yes; gravity = Gravity.CENTER; background = glass(a, 22f, Palette.argb(Palette.player, 0.85f)); setPadding((22 * d).toInt(), (12 * d).toInt(), (22 * d).toInt(), (12 * d).toInt()); tag = "yes" }
        cancel.setOnClickListener { close() }
        ok.setOnClickListener { close(); onYes() }
        row.addView(cancel); row.addView(View(a), LinearLayout.LayoutParams((12 * d).toInt(), 1)); row.addView(ok)
        card.addView(row, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.END })
        shade.addView(card, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        content.addView(shade, FrameLayout.LayoutParams(-1, -1))
        card.alpha = 0f; card.translationY = 12 * d
        card.animate().alpha(1f).translationY(0f).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
    }
}

class HomeActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var testBtn: TextView
    private val dp get() = resources.displayMetrics.density

    private lateinit var preview: TrackPreview
    private lateinit var trackInfo: TextView; private lateinit var sizeValue: TextView; private lateinit var sizeWhere: TextView
    private var making = 0

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = FrameLayout(this).apply { background = Look.space() }
        val cols = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

        // left: the name and the ways in
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        // the logo: six Suns on a ring-shaped track around an eclipse, then the name
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(android.widget.ImageView(this).apply { setImageResource(R.drawable.logo_mark) }, LinearLayout.LayoutParams((84 * dp).toInt(), (84 * dp).toInt()))
        val names = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding((10 * dp).toInt(), 0, 0, 0) }
        names.addView(Look.text(this, 24f, bold = true).apply { text = Names.APP + if (BuildConfig.LAB) " · LAB" else ""; letterSpacing = 0.06f; maxLines = 1; isSingleLine = true; setShadowLayer(16f, 0f, 0f, Color.argb(0xAA, 255, 185, 56)) })
        names.addView(Look.text(this, 13f, Color.rgb(214, 190, 128), true).apply { text = Names.NOTE; letterSpacing = 0.3f })
        head.addView(names)
        col.addView(head)
        col.addView(View(this), LinearLayout.LayoutParams(1, (24 * dp).toInt()))
        val race = big("RACE", Palette.player) { startRace(false) }
        col.addView(race, LinearLayout.LayoutParams((280 * dp).toInt(), (56 * dp).toInt()))
        col.addView(View(this), LinearLayout.LayoutParams(1, (12 * dp).toInt()))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        testBtn = small("TEST") {}
        if (BuildConfig.LAB) {
            row.addView(small("Race in space") { startRace(true) }, LinearLayout.LayoutParams((134 * dp).toInt(), (48 * dp).toInt()))
            row.addView(View(this), LinearLayout.LayoutParams((12 * dp).toInt(), 1))
            holdButton(testBtn, { startActivity(Intent(this, TestActivity::class.java)) }, { askStartOver(this) })
            row.addView(testBtn, LinearLayout.LayoutParams((134 * dp).toInt(), (48 * dp).toInt()))
        } else row.addView(small("Race in space") { startRace(true) }, LinearLayout.LayoutParams((280 * dp).toInt(), (48 * dp).toInt()))   // the clean edition: no tests
        col.addView(row)
        col.addView(View(this), LinearLayout.LayoutParams(1, (12 * dp).toInt()))
        col.addView(small("GUIDED LAP · learn every piece") { startTutorial() }, LinearLayout.LayoutParams((280 * dp).toInt(), (44 * dp).toInt()))
        col.addView(View(this), LinearLayout.LayoutParams(1, (10 * dp).toInt()))
        // who you race: the rivals (3 laps) or your own ghost (endless laps)
        fun modeText() = if (Prefs.rivals(this)) "VS 4 RIVALS · 3 laps  ⇄" else "GHOST RUN · beat your best lap  ⇄"
        var modeBtn: TextView? = null
        modeBtn = small(modeText()) { Prefs.setRivals(this, !Prefs.rivals(this)); modeBtn?.text = modeText(); bump(modeBtn!!) }
        col.addView(modeBtn, LinearLayout.LayoutParams((280 * dp).toInt(), (44 * dp).toInt()))
        col.addView(View(this), LinearLayout.LayoutParams(1, (10 * dp).toInt()))
        // just watch: the four rivals race on their own (founder: "if you have the app you could just watch the races")
        col.addView(small("WATCH A RACE") { startActivity(Intent(this, RaceActivity::class.java).putExtra("space", true).putExtra("watch", true)) }, LinearLayout.LayoutParams((280 * dp).toInt(), (44 * dp).toInt()))
        col.addView(View(this), LinearLayout.LayoutParams(1, (10 * dp).toInt()))
        if (BuildConfig.LAB) col.addView(Look.text(this, 12f, Color.argb(0x88, 255, 255, 255)).apply { text = "Hold TEST 2 s to start the tests over"; gravity = Gravity.CENTER })
        cols.addView(col)
        cols.addView(View(this), LinearLayout.LayoutParams((20 * dp).toInt(), 1))

        // middle: the track card (picture, size slider, new track)
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = Look.glass(this@HomeActivity, 20f); setPadding((16 * dp).toInt(), (12 * dp).toInt(), (16 * dp).toInt(), (14 * dp).toInt()) }
        card.addView(Look.text(this, 11f, Color.argb(0xAA, 255, 255, 255), true).apply { text = "TRACK"; letterSpacing = 0.15f })
        card.addView(View(this), LinearLayout.LayoutParams(1, (6 * dp).toInt()))
        preview = TrackPreview(this)
        card.addView(preview, LinearLayout.LayoutParams((260 * dp).toInt(), (112 * dp).toInt()))
        card.addView(View(this), LinearLayout.LayoutParams(1, (4 * dp).toInt()))
        trackInfo = Look.text(this, 12f, Color.argb(0xCC, 255, 255, 255)).apply { maxWidth = (260 * dp).toInt() }
        card.addView(trackInfo)
        card.addView(View(this), LinearLayout.LayoutParams(1, (14 * dp).toInt()))
        val sizeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        sizeRow.addView(Look.text(this, 11f, Color.argb(0xAA, 255, 255, 255), true).apply { text = "SIZE  "; letterSpacing = 0.15f })
        sizeValue = Look.text(this, 18f, bold = true); sizeRow.addView(sizeValue)
        sizeWhere = Look.text(this, 12f, Color.argb(0xAA, 255, 255, 255)).apply { setPadding((10 * dp).toInt(), 0, 0, (1 * dp).toInt()) }
        sizeRow.addView(sizeWhere)
        card.addView(sizeRow)
        val bar = android.widget.SeekBar(this).apply {
            max = 1000; progress = (TrackChoice.position(TrackChoice.sizeM(this@HomeActivity)) * 1000).toInt()
            progressTintList = android.content.res.ColorStateList.valueOf(Palette.argb(Palette.player))
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: android.widget.SeekBar, v: Int, user: Boolean) { if (user) showSize(TrackChoice.round(TrackChoice.metres(v / 1000f)), false) }
                override fun onStartTrackingTouch(sb: android.widget.SeekBar) {}
                override fun onStopTrackingTouch(sb: android.widget.SeekBar) { showSize(TrackChoice.round(TrackChoice.metres(sb.progress / 1000f)), true) }
            })
        }
        card.addView(bar, LinearLayout.LayoutParams((260 * dp).toInt(), (40 * dp).toInt()))
        card.addView(View(this), LinearLayout.LayoutParams(1, (6 * dp).toInt()))
        val newTrack = small("NEW TRACK") { TrackChoice.newSeed(this); TrackChoice.setPlanet(this, -1); showCosmos(); makeTrack() }
        card.addView(newTrack, LinearLayout.LayoutParams((260 * dp).toInt(), (44 * dp).toInt()))
        cols.addView(card)
        cols.addView(View(this), LinearLayout.LayoutParams((20 * dp).toInt(), 1))
        cols.addView(buildCosmosCard())

        root.addView(cols, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        setContentView(root)
        // three cards side by side: on a narrower screen, shrink the whole row to fit (never cut a card off)
        root.post {
            // the frame squeezes a too-wide row to the screen (cutting the last card), so measure its natural size
            val free = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            cols.measure(free, free)
            val needW = cols.measuredWidth.toFloat(); val needH = cols.measuredHeight.toFloat()
            val availW = root.width - 24 * dp; val availH = root.height - 16 * dp
            if (needW > 0 && needH > 0 && (needW > availW || needH > availH)) {
                val k = minOf(availW / needW, availH / needH)
                cols.layoutParams = FrameLayout.LayoutParams(needW.toInt(), needH.toInt(), Gravity.CENTER)
                cols.scaleX = k; cols.scaleY = k
            }
        }
        showSize(TrackChoice.sizeM(this), true)
    }

    /** Show a size; when `save`, keep it and make the track for it. */
    private fun showSize(m: Float, save: Boolean) {
        sizeValue.text = TrackChoice.label(m); sizeWhere.text = TrackChoice.where(m)
        if (save) { TrackChoice.setSizeM(this, m); makeTrack() }
    }

    /** Make the track away from the screen thread (it can take a second on a slow phone). */
    private fun makeTrack() {
        val seed = TrackChoice.raceSeed(this); val m = TrackChoice.sizeM(this); val job = ++making
        trackInfo.text = "Making the track..."; preview.animate().alpha(0.35f).setDuration(120).start()
        Thread {
            val t = TrackChoice.track(seed, m)
            ui.post {
                if (job != making || isFinishing) return@post
                preview.track = t; preview.animate().alpha(1f).setDuration(220).start()
                trackInfo.text = (TrackChoice.planet(this)?.let { "Planet ${it.name}, track ${t.seed}: " } ?: "Free track ${t.seed}: ") + TrackChoice.describe(t, m)
            }
        }.start()
    }

    // ---------- right: the Sun and its planets ----------
    private lateinit var sunPic: SunCardView; private lateinit var sunName: TextView; private lateinit var sunLine: TextView
    private lateinit var planetRow: LinearLayout; private lateinit var planetName: TextView; private lateinit var planetHow: TextView
    private val sunPics = arrayOfNulls<android.graphics.Bitmap>(6)

    private fun buildCosmosCard(): View {
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = Look.glass(this@HomeActivity, 20f); setPadding((14 * dp).toInt(), (12 * dp).toInt(), (14 * dp).toInt(), (14 * dp).toInt()) }
        val w = (228 * dp).toInt()   // FREE + 5 planet chips = 222 dp
        card.addView(Look.text(this, 11f, Color.argb(0xAA, 255, 255, 255), true).apply { text = "SUN"; letterSpacing = 0.15f })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun arrowBtn(label: String, d: Int) = Look.text(this, 18f, bold = true).apply { text = label; gravity = Gravity.CENTER; background = Look.glass(this@HomeActivity, 20f)
            setOnClickListener { TrackChoice.setSun(this@HomeActivity, TrackChoice.sunNo(this@HomeActivity) + d); bump(sunPic); showCosmos(); makeTrack() } }
        row.addView(arrowBtn("◀", -1), LinearLayout.LayoutParams((40 * dp).toInt(), (40 * dp).toInt()))
        sunPic = SunCardView(this)   // the chosen Sun, alive
        row.addView(sunPic, LinearLayout.LayoutParams(0, (96 * dp).toInt(), 1f))
        row.addView(arrowBtn("▶", 1), LinearLayout.LayoutParams((40 * dp).toInt(), (40 * dp).toInt()))
        card.addView(row, LinearLayout.LayoutParams(w, -2))
        sunName = Look.text(this, 17f, bold = true).apply { gravity = Gravity.CENTER }
        card.addView(sunName, LinearLayout.LayoutParams(w, -2))
        sunLine = Look.text(this, 11f, Color.argb(0xAA, 255, 255, 255)).apply { gravity = Gravity.CENTER }
        card.addView(sunLine, LinearLayout.LayoutParams(w, -2))
        card.addView(View(this), LinearLayout.LayoutParams(1, (10 * dp).toInt()))
        card.addView(Look.text(this, 11f, Color.argb(0xAA, 255, 255, 255), true).apply { text = "PLANET"; letterSpacing = 0.15f })
        card.addView(View(this), LinearLayout.LayoutParams(1, (6 * dp).toInt()))
        planetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        card.addView(planetRow, LinearLayout.LayoutParams(w, -2))
        card.addView(View(this), LinearLayout.LayoutParams(1, (6 * dp).toInt()))
        planetName = Look.text(this, 14f, bold = true); card.addView(planetName, LinearLayout.LayoutParams(w, -2))
        planetHow = Look.text(this, 11f, Color.argb(0xCC, 255, 255, 255)); card.addView(planetHow, LinearLayout.LayoutParams(w, -2))
        card.addView(Look.text(this, 9f, Color.argb(0x77, 255, 255, 255)).apply { text = "Sun images: NOAA GOES-19 SUVI (public domain). Not endorsed by NOAA."; setPadding(0, (8 * dp).toInt(), 0, 0) }, LinearLayout.LayoutParams(w, -2))
        showCosmos()
        return card
    }

    private fun bump(v: View) { v.scaleX = 0.86f; v.scaleY = 0.86f; v.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(android.view.animation.OvershootInterpolator()).start() }

    private fun sunBitmap(i: Int): android.graphics.Bitmap? = sunPics[i] ?: try {
        assets.open(com.metavitae.impossiblerace.engine.Cosmos.SUNS[i].texture()).use { st -> android.graphics.BitmapFactory.decodeStream(st, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 }) }
    } catch (e: Exception) { null }.also { sunPics[i] = it }

    /** Show the chosen Sun and its five planets (or the free track). */
    private fun showCosmos() {
        val sn = TrackChoice.sun(this); val pi = TrackChoice.planetIdx(this)
        sunPic.kind = sn.index
        sunName.text = sn.name; sunName.setShadowLayer(16f, 0f, 0f, Palette.argb(sn.color, 0.9f))
        sunLine.text = "Sun ${sn.index + 1} of 6 · ${arrayOf("", "kind", "fierce", "harsh")[sn.harshness]} · its force: ${sn.signature.label}"
        planetRow.removeAllViews()
        for (i in -1 until 5) {
            val on = i == pi
            val chip = Look.text(this, 12f, bold = true).apply {
                gravity = Gravity.CENTER
                if (i < 0) { text = "FREE"; background = Look.glass(this@HomeActivity, 14f, if (on) Palette.argb(sn.color, 0.45f) else Color.argb(0x44, 10, 12, 30), if (on) Color.WHITE else Color.argb(0x50, 255, 255, 255)) }
                else { val pl = sn.planets[i]; text = "${i + 1}"
                    background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL
                        setColor(Palette.argb(pl.color, if (on) 1f else 0.55f)); setStroke((if (on) 2.5f * dp else 1f * dp).toInt(), if (on) Color.WHITE else Color.argb(0x60, 255, 255, 255)) }
                    setTextColor(if (on) Color.BLACK else Color.WHITE) }
                setOnClickListener { TrackChoice.setPlanet(this@HomeActivity, i); bump(this); showCosmos(); makeTrack() }
            }
            val size = if (i < 0) LinearLayout.LayoutParams((48 * dp).toInt(), (30 * dp).toInt()) else LinearLayout.LayoutParams((30 * dp).toInt(), (30 * dp).toInt())
            size.rightMargin = (4 * dp).toInt()
            planetRow.addView(chip, size)
        }
        val pl = TrackChoice.planet(this)
        if (pl == null) { planetName.text = "Free track under ${sn.name}"; planetHow.text = "A new track from NEW TRACK. Only the Sun's force: ${sn.signature.how}" }
        else { planetName.text = "${pl.index + 1} ${pl.name} · ${pl.twist.label}"; planetHow.text = pl.twist.how + if (pl.sun.signature != pl.twist) " Plus the Sun's ${pl.sun.signature.label.lowercase()}." else "" }
    }

    override fun onPause() { super.onPause(); sunPic.onPause() }
    override fun onResume() { super.onResume(); sunPic.onResume(); val n = TestPlan.next(this); testBtn.text = if (n == null) "TEST · DONE" else "TEST · ${n.id}" }

    private fun big(label: String, c: FloatArray, onTap: () -> Unit) = Look.text(this, 18f, bold = true).apply {
        text = label; gravity = Gravity.CENTER; background = Look.glass(this@HomeActivity, 28f, Palette.argb(c, 0.85f), Palette.argb(c))
        setOnClickListener { onTap() }
    }
    private fun small(label: String, onTap: () -> Unit) = Look.text(this, 14f, bold = true).apply {
        text = label; gravity = Gravity.CENTER; background = Look.glass(this@HomeActivity, 24f); setOnClickListener { onTap() }
    }

    /** Tap = open the plan; hold 2 s = ask to start over (a fill shows the hold). */
    private fun holdButton(v: TextView, tap: () -> Unit, hold: () -> Unit) {
        var held = false
        val fire = Runnable { held = true; v.background = Look.glass(this, 24f); hold() }
        v.setOnClickListener(null)
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { held = false; ui.postDelayed(fire, 2000); v.background = Look.glass(this, 24f, Palette.argb(Palette.floors[1], 0.35f)) }
                MotionEvent.ACTION_UP -> { ui.removeCallbacks(fire); v.background = Look.glass(this, 24f); if (!held) tap() }
                MotionEvent.ACTION_CANCEL -> { ui.removeCallbacks(fire); v.background = Look.glass(this, 24f) }
            }
            true
        }
    }

    /** The guided lap: one training lap in space view (no camera needed), each piece in turn. */
    private fun startTutorial() { startActivity(Intent(this, RaceActivity::class.java).putExtra("tutorial", true).putExtra("space", true)) }

    private fun startRace(space: Boolean) {
        // the very first race is the guided lap (once; it can be replayed from its own button)
        if (!Prefs.tutorialDone(this)) { Prefs.setTutorialDone(this); startTutorial(); return }
        if (!space && RaceView.arAvailable(this) && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), 1); return
        }
        startActivity(Intent(this, RaceActivity::class.java).putExtra("space", space))
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        startActivity(Intent(this, RaceActivity::class.java).putExtra("space", res.firstOrNull() != PackageManager.PERMISSION_GRANTED))
    }

    companion object {
        fun askStartOver(a: Activity, after: () -> Unit = {}) {
            val first = TestPlan.steps.first()
            Look.confirm(a, "Start over from ${first.id}?", "Every step is marked not run again. Earlier results stay on the phone in their own dated folder.", "Start over") {
                TestPlan.startOver(a); after()
                (a as? HomeActivity)?.onResume()
            }
        }
    }
}
