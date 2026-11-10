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
object Names { const val APP = "Impossible Race"; const val NOTE = "working name" }

object Prefs {
    private fun p(c: Context) = c.getSharedPreferences("app", Context.MODE_PRIVATE)
    fun seenHowTo(c: Context) = p(c).getBoolean("howto", false)
    fun setSeenHowTo(c: Context) = p(c).edit().putBoolean("howto", true).apply()
    fun tutorialDone(c: Context) = p(c).getBoolean("tutorial", false)
    fun setTutorialDone(c: Context) = p(c).edit().putBoolean("tutorial", true).apply()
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
        col.addView(Look.text(this, 34f, bold = true).apply { text = Names.APP; setShadowLayer(18f, 0f, 0f, Palette.argb(Palette.floors[0], 0.9f)) })
        col.addView(Look.text(this, 13f, Color.argb(0x99, 255, 255, 255)).apply { text = "(${Names.NOTE})" })
        col.addView(View(this), LinearLayout.LayoutParams(1, (24 * dp).toInt()))
        val race = big("RACE", Palette.player) { startRace(false) }
        col.addView(race, LinearLayout.LayoutParams((280 * dp).toInt(), (56 * dp).toInt()))
        col.addView(View(this), LinearLayout.LayoutParams(1, (12 * dp).toInt()))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(small("Race in space") { startRace(true) }, LinearLayout.LayoutParams((134 * dp).toInt(), (48 * dp).toInt()))
        row.addView(View(this), LinearLayout.LayoutParams((12 * dp).toInt(), 1))
        testBtn = small("TEST") {}
        holdButton(testBtn, { startActivity(Intent(this, TestActivity::class.java)) }, { askStartOver(this) })
        row.addView(testBtn, LinearLayout.LayoutParams((134 * dp).toInt(), (48 * dp).toInt()))
        col.addView(row)
        col.addView(View(this), LinearLayout.LayoutParams(1, (12 * dp).toInt()))
        col.addView(small("GUIDED LAP · learn every piece") { startTutorial() }, LinearLayout.LayoutParams((280 * dp).toInt(), (44 * dp).toInt()))
        col.addView(View(this), LinearLayout.LayoutParams(1, (10 * dp).toInt()))
        col.addView(Look.text(this, 12f, Color.argb(0x88, 255, 255, 255)).apply { text = "Hold TEST 2 s to start the tests over"; gravity = Gravity.CENTER })
        cols.addView(col)
        cols.addView(View(this), LinearLayout.LayoutParams((32 * dp).toInt(), 1))

        // right: the track card (picture, size slider, new track)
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
        val newTrack = small("NEW TRACK") { TrackChoice.newSeed(this); makeTrack() }
        card.addView(newTrack, LinearLayout.LayoutParams((260 * dp).toInt(), (44 * dp).toInt()))
        cols.addView(card)

        root.addView(cols, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        setContentView(root)
        showSize(TrackChoice.sizeM(this), true)
    }

    /** Show a size; when `save`, keep it and make the track for it. */
    private fun showSize(m: Float, save: Boolean) {
        sizeValue.text = TrackChoice.label(m); sizeWhere.text = TrackChoice.where(m)
        if (save) { TrackChoice.setSizeM(this, m); makeTrack() }
    }

    /** Make the track away from the screen thread (it can take a second on a slow phone). */
    private fun makeTrack() {
        val seed = TrackChoice.seed(this); val m = TrackChoice.sizeM(this); val job = ++making
        trackInfo.text = "Making the track..."; preview.animate().alpha(0.35f).setDuration(120).start()
        Thread {
            val t = TrackChoice.track(seed, m)
            ui.post {
                if (job != making || isFinishing) return@post
                preview.track = t; preview.animate().alpha(1f).setDuration(220).start()
                trackInfo.text = "Track ${t.seed}: " + TrackChoice.describe(t, m)
            }
        }.start()
    }

    override fun onResume() { super.onResume(); val n = TestPlan.next(this); testBtn.text = if (n == null) "TEST · DONE" else "TEST · ${n.id}" }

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
