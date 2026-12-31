package com.metavitae.impossiblerace

import android.Manifest
import android.app.Activity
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
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.metavitae.impossiblerace.engine.Item
import com.metavitae.impossiblerace.engine.Physics
import com.metavitae.impossiblerace.engine.Cosmos
import com.metavitae.impossiblerace.engine.Race
import com.metavitae.impossiblerace.engine.Rival
import com.metavitae.impossiblerace.engine.Terrain
import com.metavitae.impossiblerace.engine.Track
import com.metavitae.impossiblerace.engine.Climate
import com.metavitae.impossiblerace.engine.Tutorial
import java.util.Locale

/**
 * The race. Landscape, both thumbs: STEERING is the whole left and right half of the screen (the main control);
 * small one-tap buttons: GAS and BRAKE (three speed steps) at the right edge, FIRE at the bottom left.
 * Extras (for tests over adb): "space" = no camera, "auto" = the ship drives itself, "test" = run one plan step.
 */
class RaceActivity : Activity() {
    private lateinit var view: RaceView
    private lateinit var sounds: Sounds
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var track: Track
    private lateinit var race: Race
    private var sizeM = 1f
    private lateinit var rampChip: TextView
    /** Someone aims at me: who, and when to get out of the way. */
    private lateinit var lockChip: TextView; private var lockShown = false; private var lockHot = false; private var lockBeep = 0L
    private var lastSteerSide = 0
    // the guided lap
    private var tutorial: Tutorial? = null
    private var lessonCard: LinearLayout? = null; private var lessonText: TextView? = null; private var lessonNo: TextView? = null
    private var lessonShown: String? = null; private var flashSeen = 0; private var finishedShown = false
    private lateinit var upBtn: TextView; private lateinit var downBtn: TextView
    private lateinit var diary: Diary
    private var ar = false
    private var testStep: TestPlan.Step? = null
    private var auto = false
    private val dp get() = resources.displayMetrics.density

    // floating screen parts
    private lateinit var lapTime: TextView; private lateinit var bestTime: TextView; private lateinit var gap: TextView
    private lateinit var rivalLine: TextView; private var closingShown = false
        private lateinit var banner: TextView; private lateinit var countdown: TextView
    private lateinit var steerL: TextView; private lateinit var steerR: TextView
    private lateinit var stepBars: Array<View>; private lateinit var stepLabel: TextView
    private lateinit var fireBtn: TextView; private lateinit var fireLabel: TextView
    private lateinit var edge: View
    private var testCard: TextView? = null
    private lateinit var viewBtn: TextView
    private var boardBtn: TextView? = null
    // board setting (camera mode): the + to aim with, the SET CORNER button, a status line
    private lateinit var setup: View; private lateinit var setBtn: TextView; private lateinit var setInfo: TextView; private lateinit var cross: TextView
    private val raceOnly = ArrayList<View>()
    private lateinit var timesPanel: View
    private val tagViews = ArrayList<TextView>(); private lateinit var snapBtn: TextView
    private lateinit var standings: LinearLayout; private val standingRows = ArrayList<TextView>()
    /** Every pilot's place: "1 ● KESSA", "2 ● YOU +0.8"... (you highlighted, the out ones last). */
    private val rowKey = HashMap<Int, String>()
    // The labels are looked at ten times a second but only touched when they change: rewriting them all each time made them late (POCO, Dec 25).
    private val painted = java.util.WeakHashMap<View, Int>()
    private inline fun repaint(v: View, key: Int, make: () -> android.graphics.drawable.Drawable) { if (painted[v] != key) { painted[v] = key; v.background = make() } }
    private fun TextView.put(t: CharSequence) { if (text.toString() != t.toString()) text = t }
    private fun showStandings(r: Race) {
        if (r.rivals.isEmpty()) { standings.visibility = View.GONE; return }
        standings.visibility = View.VISIBLE
        val ord = r.order(); val ahead = r.neighbour(1); val behind = r.neighbour(-1)
        val closing = behind != null && r.gapSeconds(behind) < 0.6f
        for ((i, row) in standingRows.withIndex()) {
            val rv = ord.getOrNull(i)
            if (i >= ord.size || (rv == null && watching)) { row.visibility = View.GONE; continue }
            row.visibility = View.VISIBLE
            val me = rv == null
            val out = if (me) r.out else rv!!.out
            val code = if (me) (if (remote && !joined && !intent.hasExtra("replay")) "★" + (intent.getStringExtra("host") ?: "PIL").take(3).uppercase() else tr("YOU"))   // a joined friend is YOU (was the host's name)
            else if (rv!!.human || rv.name.startsWith("★")) "★" + rv.name.removePrefix("★").take(3).uppercase() else rv.name.take(3).uppercase()
            val c = Palette.argb(if (me) mineC else rv!!.color)
            val extra = when {
                out -> " ✕"
                !me && rv === ahead && !r.raceDone() -> String.format(Locale.US, " +%.1f", r.gapSeconds(ahead!!) / Race.PACE)
                !me && rv === behind && closing && !r.raceDone() -> " ▼"
                else -> ""
            }
            val sb = android.text.SpannableStringBuilder("${i + 1} ")
            val dot = sb.length; sb.append("●"); sb.setSpan(android.text.style.ForegroundColorSpan(c), dot, dot + 1, 0)
            sb.append(code); sb.append(extra)
            val key = "$sb/$c/$out/$me/${rv === behind && closing}"; if (rowKey[i] == key) continue
            rowKey[i] = key; row.text = sb
            row.setTextColor(when { out -> Color.argb(0x66, 255, 255, 255); !me && rv === behind && closing -> Color.rgb(255, 120, 110); else -> Color.WHITE })
            row.background = if (me) glass(8f, 0x66) else null
        }
    }
    /** 30 times a second: the gap labels follow their spheres; SNAP shows while watching. */
    private val tagTick = object : Runnable {
        override fun run() {
            if (isFinishing) return
            val tg = view.tags
            for ((i, tv) in tagViews.withIndex()) {
                val g = tg.getOrNull(i)
                if (g == null) { tv.visibility = View.GONE; continue }
                tv.put(String.format(Locale.US, "+%.1f s", g[2]))
                val c = if (g[3] < 0) mineC else race.rivals.getOrNull(g[3].toInt())?.color ?: Palette.ghost
                tv.setTextColor(Palette.argb(c))
                tv.visibility = View.VISIBLE
                tv.translationX = g[0] - tv.width / 2f; tv.translationY = g[1] - tv.height - 4 * dp
            }
            if (::snapBtn.isInitialized) snapBtn.visibility = if (::race.isInitialized && race.out && started) View.VISIBLE else View.GONE
            ui.postDelayed(this, 33)
        }
    }
    /** A spectator's snap goes to the phone's pictures: Pictures/Six Suns GP. */
    private fun saveSnap(bmp: android.graphics.Bitmap) {
        try {
            val name = "SixSunsGP_" + java.text.SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(java.util.Date()) + ".png"
            val v = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name); put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "image/png")
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Six Suns GP")
            }
            val uri = contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)
            if (uri != null) contentResolver.openOutputStream(uri)?.use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
            ui.post { sounds.play("beep", 0.5f, 1.4f); say(tr("Snap saved in your photos"), 1400) }
            if (::diary.isInitialized) diary.line("SNAP $name")
        } catch (e: Exception) { ui.post { say(tr("The snap could not be saved"), 1600) } }
    }
    private lateinit var pipFrame: FrameLayout; private lateinit var pipLabel: TextView
    private var pipH = 0
    private var cardAtTop: Boolean? = null
    private var howTo: View? = null; private var waitsForCard = false

    private var testPlanet: Cosmos.Planet? = null
    /** A Grand Prix race: the planet (0..29) comes from the GP, not from the practice choices. */
    private val gpPlanet: Cosmos.Planet? by lazy { intent.getIntExtra("gp", -1).takeIf { it >= 0 }?.let { Cosmos.planet(it) } }
    /** Each race gets its own ground (the zones keep their timing). Tests and the guided lap: plain, except T16. */
    private fun freshTerrain(): Terrain = when {
        testPlanet != null -> Terrain.make(track, testPlanet!!)
        testStep != null || tutorial != null || intent.getBooleanExtra("tutorial", false) -> Terrain.NONE
        gpPlanet != null -> Terrain.make(track, gpPlanet!!)
        else -> TrackChoice.terrain(this, track)
    }
    private var started = false
    private val measure = Measure()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_FULLSCREEN)
        auto = intent.getBooleanExtra("auto", false)
        testStep = intent.getStringExtra("test")?.let { id -> TestPlan.steps.firstOrNull { it.id == id } }
        val wantSpace = intent.getBooleanExtra("space", false)
        // tests always race the same track (camera steps at the slider's size, the rest at 2 m)
        // T16 races a planet (Auren 2, Miel: glue pools + the Sun's pull); other tests a plain track
        testPlanet = if (testStep?.id == "T16") Cosmos.SUNS[0].planets[1] else null
        val seed = testPlanet?.seed ?: if (testStep?.id == "T19") TrackChoice.MOON_TEST_SEED else if (testStep != null) TrackChoice.TEST_SEED else gpPlanet?.seed ?: TrackChoice.raceSeed(this)
        sizeM = if (testStep != null && testStep?.ar != true) TrackChoice.TEST_SIZE_M else TrackChoice.sizeM(this)
        val guided = intent.getBooleanExtra("tutorial", false) || testStep?.id == "T15"
        if (remote) {
            sizeM = intent.getFloatExtra("sizeM", 1f)
            track = TrackChoice.track(intent.getLongExtra("seed", 1L), sizeM, intent.getIntExtra("rules", Track.RULES))
            val pn = intent.getIntExtra("planet", -1)
            race = Race(track, if (pn >= 0) Terrain.make(track, Cosmos.planet(pn)) else Terrain.make(track, Cosmos.SUNS[intent.getIntExtra("sun", 0).coerceIn(0, 5)]))
            val n = intent.getIntExtra("rivals", 0); if (n > 0) race.addRivals(n, intent.getIntExtra("laps", 3), 0)
            race.climate = intent.getIntExtra("sun", 0).coerceIn(0, 5)   // only drawn here: the wind and the twins come from the race clock
        } else if (guided) { track = Track.tutorial(); sizeM = TrackChoice.TEST_SIZE_M; race = Race(track); tutorial = Tutorial(race) }
        else { track = TrackChoice.track(seed, sizeM); race = makeRace() }
        ar = (!remote || (!joined && intent.getBooleanExtra("room", false))) && !wantSpace && !guided && testStep?.ar != false && RaceView.arAvailable(this) && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (testStep?.ar == true && !ar && !auto && !wantSpace && RaceView.arAvailable(this) && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            // a camera step asks for the camera itself (the test plan used to skip it as "not allowed")
            requestPermissions(arrayOf(Manifest.permission.CAMERA), 2); return
        }
        if (testStep?.ar == true && !ar) { finishTest(TestPlan.Status.SKIPPED, if (RaceView.arAvailable(this)) "camera not allowed" else "this phone has no Google AR"); return }
        if (testStep?.ar == true && auto) { finishTest(TestPlan.Status.SKIPPED, "needs a person holding the phone"); return }
        sounds = Sounds(this).also { it.fxVol = Settings.fx(this); it.loopVol = Settings.engines(this) }
        diary = Diary(this, if (testStep != null) "tests/" + TestPlan.run(this) else "races", testStep?.let { it.id + "_raw" } ?: "race")
        diary.line("Impossible Race (working name) ${BuildConfig.VERSION_NAME}, ${if (ar) "AR" else "space view"}, ${android.os.Build.MODEL}, track ${track.seed}, " + TrackChoice.describe(track, sizeM))
        view = RaceView(this, ar, track).also { it.shakeOn = Settings.shake(this); it.speedLinesOn = Settings.speedLines(this) }
        // the sky: the chosen Sun (tests: Auren), the planet when racing one
        view.sky.sun = if (remote) Cosmos.SUNS[intent.getIntExtra("sun", 0).coerceIn(0, 5)] else testPlanet?.sun ?: if (testStep != null || guided) Cosmos.SUNS[0] else gpPlanet?.sun ?: TrackChoice.sun(this)
        view.sky.ringRoad(track, race.terrain.road())
        view.sky.planet = if (remote) intent.getIntExtra("planet", -1).takeIf { it >= 0 }?.let { Cosmos.planet(it) } else testPlanet ?: if (testStep != null || guided) null else gpPlanet ?: TrackChoice.planet(this)
        view.sizeM = sizeM
        view.tutorial = tutorial
        view.race = race
        view.autopilot = (auto && testStep?.id in setOf("T9", "T10", "T11", "T12", "T13", "T14", "T15", "T16", "T17", "T18", "T19", "T20", null)) || selfFly
        view.aimOn = !watching && (!remote || joined)
        view.onEvents = { evs -> ui.post { onRaceEvents(evs) } }
        view.forFun = { forFun }
        // the festivities: smoke at the start, fireworks at the finish; twice as much for the last race of the Grand Prix
        view.party.power = if (finalRace) 2f else 1f; view.driveIn.power = view.party.power
        view.party.heard = { what, k -> ui.post { val now = android.os.SystemClock.uptimeMillis()
            if (!isFinishing) when (what) { "jet" -> sounds.play("gust", 0.8f, 1.5f)
                "boom" -> if (now - boomAt > 140) { boomAt = now; sounds.play("boom", 0.55f * k, 0.8f + 0.5f * Math.random().toFloat()) }
                "up" -> if (now - upAt > 260) { upAt = now; sounds.play("swish", 0.35f * k, 1.6f) } } } }
        view.onWinner = { who -> ui.post { onWinner(who) } }
        // Nightlife (bar nights): this phone's own screen can go to the bar's TVs; nothing is sent without Nightlife on the wifi
        if (!BuildConfig.PLAY && testStep == null && tutorial == null && !selfFly && !intent.hasExtra("replay") && Age.friends(this)) {
            door = ForNightlife.door(this)
            view.afterFrame = { w, h -> ForNightlife.afterFrame(w, h) }
        }
        view.onAudio = { list -> for (a in list) sounds.loop(a.key, a.name, a.vol, a.pan, a.rate); sounds.keepOnly(list.map { it.key }.toSet()) }
        setContentView(buildScreen())
        if (tutorial != null) { buildLessonCard(); view.cam = RaceView.Cam.CHASE; viewBtn.text = camName(RaceView.Cam.POV); pipLabel.text = camName(RaceView.Cam.POV) }
        // the very first race on the screen waits for "Got it": it used to start behind the How to race card (Dec 30)
        waitsForCard = !remote && !ar && !together && !auto && testStep == null && tutorial == null && !Prefs.seenHowTo(this)
        if (remote) startWatching() else if (!ar && !waitsForCard) startCountdown()
        ui.post(tick)
        if (testStep == null && tutorial == null && !Prefs.seenHowTo(this)) showHowTo()
        if (tutorial != null) Prefs.setSeenHowTo(this)
        testStep?.let { showTestCard(it) }
        if (ar && !auto) showSafety()   // last, so it lies on top of everything
    }

    /** Google Play's rule for AR and children: a warning the moment the camera view opens, every time. Nothing works until it is read. */
    private fun showSafety() {
        val shade = FrameLayout(this).apply { setBackgroundColor(Color.argb(0xD9, 4, 4, 14)); isClickable = true; isFocusable = true }
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = glass(20f, 0xF2); setPadding((24 * dp).toInt(), (18 * dp).toInt(), (24 * dp).toInt(), (18 * dp).toInt()) }
        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        words.addView(text(21f, Color.rgb(255, 205, 110), bold = true).apply { text = tr("Look around before you play") })
        for (l in listOf(tr("Kids: play with a grown-up watching."),
            tr("Clear the floor. Stay away from stairs, roads, water and anything you could trip over or bump into."),
            tr("Look up from the phone often. Stand still when you can, and stop if you feel dizzy."))) { words.addView(space(10)); words.addView(text(16f).apply { text = l }) }
        card.addView(android.widget.ScrollView(this).apply { addView(words) }, LinearLayout.LayoutParams(-1, 0, 1f))   // long text scrolls; the button always shows
        card.addView(space(14))
        card.addView(text(16f, bold = true).apply { text = tr("MY SPACE IS SAFE"); gravity = Gravity.CENTER; background = GradientDrawable().apply { setColor(Palette.argb(Palette.player, 0.9f)); cornerRadius = 24 * dp }; setPadding(0, (14 * dp).toInt(), 0, (14 * dp).toInt())
            setOnClickListener { diary.line("SAFETY read"); (shade.parent as? ViewGroup)?.removeView(shade) } }, LinearLayout.LayoutParams(-1, -2))
        shade.addView(card, lp(520, 280, Gravity.CENTER))
        findViewById<FrameLayout>(android.R.id.content).addView(shade, FrameLayout.LayoutParams(-1, -1))
    }

    // ---------- the floating screen ----------
    private fun glass(radius: Float = 16f, alpha: Int = 0x55) = GradientDrawable().apply {
        setColor(Color.argb(alpha, 6, 8, 20)); cornerRadius = radius * dp; setStroke((1 * dp).toInt(), Color.argb(0x40, 255, 255, 255))
    }

    private fun text(size: Float, color: Int = Color.WHITE, bold: Boolean = false, mono: Boolean = false) = TextView(this).apply {
        textSize = size; setTextColor(color); includeFontPadding = false
        typeface = Typeface.create(if (mono) Typeface.MONOSPACE else Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        setShadowLayer(6f, 0f, 0f, Color.argb(0xAA, 0, 0, 0))
    }

    private fun lp(w: Int, h: Int, g: Int, l: Int = 0, t: Int = 0, r: Int = 0, bt: Int = 0) =
        FrameLayout.LayoutParams(if (w > 0) (w * dp).toInt() else w, if (h > 0) (h * dp).toInt() else h, g).apply { setMargins((l * dp).toInt(), (t * dp).toInt(), (r * dp).toInt(), (bt * dp).toInt()) }

    private fun roundButton(label: String, sizeDp: Int, textSp: Float, onTap: () -> Unit) = text(textSp, bold = true).apply {
        text = label; gravity = Gravity.CENTER; background = glass(sizeDp / 2f, 0x66)
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(70).start(); onTap() }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(140).setInterpolator(DecelerateInterpolator()).start()
            }
            true
        }
    }

    private fun buildScreen(): View {
        val root = FrameLayout(this); raceRoot = root
        root.addView(view, FrameLayout.LayoutParams(-1, -1))

        // steering zones: the whole left and right half (behind the buttons)
        val zones = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (side in intArrayOf(-1, 1)) {
            zones.addView(View(this).apply {
                setOnTouchListener { _, e -> onZoneTouch(side, e); true }
            }, LinearLayout.LayoutParams(0, -1, 1f))
        }
        root.addView(zones, FrameLayout.LayoutParams(-1, -1))

        // founder: the steering goes low, under the thumbs (the whole half of the screen still steers; these show where)
        // founder: real steering BUTTONS, low under the thumbs (the rest of each half of the screen still steers too)
        fun steerButton(label: String, side: Int) = text(54f, Color.argb(0xDD, 255, 255, 255), true).apply {
            text = label; gravity = Gravity.CENTER; setPadding(0, 0, 0, (8 * dp).toInt())
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(0x5A, 20, 22, 48)); setStroke((2 * dp).toInt(), Palette.argb(Palette.player, 0.75f)) }
            setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> { v.animate().scaleX(0.88f).scaleY(0.88f).setDuration(70).start()
                        if (ar && view.phase != RaceView.Phase.PLACED) Unit else steer(side) }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(140).setInterpolator(DecelerateInterpolator()).start()
                }
                true
            }
        }
        steerL = steerButton("‹", -1); steerR = steerButton("›", 1)
        root.addView(steerL, lp(104, 104, Gravity.START or Gravity.BOTTOM, l = 14, bt = 14)); hud.add(steerL)
        root.addView(steerR, lp(104, 104, Gravity.END or Gravity.BOTTOM, r = 14, bt = 14)); hud.add(steerR)

        // top centre: a slim strip with the lap time, best lap, ghost gap and effects (the small window has the top left)
        val times = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        lapTime = text(20f, bold = true, mono = true).apply { text = "0.00" }
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding((12 * dp).toInt(), 0, 0, 0) }
        bestTime = text(11f, Color.argb(0xCC, 255, 255, 255)).apply { text = tr("LAP 1"); maxWidth = (150 * dp).toInt(); maxLines = 1 }
        gap = text(12f, Color.WHITE, true).apply { maxWidth = (150 * dp).toInt(); maxLines = 1 }
        // the ship just ahead (gap in seconds), or a warning when one is closing in from behind
        rivalLine = text(12f, Color.WHITE, true).apply { maxWidth = (170 * dp).toInt(); maxLines = 1; visibility = View.GONE }
        // founder: no timer on screen (times are statistics, kept in the race record); the strip shows the places
        lapTime.visibility = View.GONE
        info.orientation = LinearLayout.HORIZONTAL; info.gravity = Gravity.CENTER_VERTICAL; info.setPadding(0, 0, 0, 0)
        info.addView(bestTime, LinearLayout.LayoutParams(-2, -2)); info.addView(gap, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = (8 * dp).toInt() })
        times.addView(info, LinearLayout.LayoutParams(-2, -2))
        // the running order (founder: the panel must make every pilot's place clear): P, colour, name, gap to the one ahead
        val lapPanel = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = glass(14f); setPadding((12 * dp).toInt(), (5 * dp).toInt(), (10 * dp).toInt(), (5 * dp).toInt()) }
        lapPanel.addView(times, LinearLayout.LayoutParams(-2, -2))
        // the places as a strip, like a race broadcast: three-letter codes in order
        standings = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE; setPadding((8 * dp).toInt(), 0, 0, 0) }
        for (i in 0 until 6) { val row = text(11f, Color.WHITE, true).apply { maxLines = 1; setPadding((5 * dp).toInt(), (2 * dp).toInt(), (5 * dp).toInt(), (2 * dp).toInt()) }
            standings.addView(row, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = (2 * dp).toInt() }); standingRows.add(row) }
        lapPanel.addView(standings, LinearLayout.LayoutParams(-2, -2))
        // bottom centre, between the steering buttons (at the top it ran under the menu buttons)
        root.addView(lapPanel, lp(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, bt = 18)); hud.add(lapPanel)
        timesPanel = lapPanel
        // the radar spheres' gap labels ("+12.4 s"), and the spectators' SNAP button
        for (i in 0 until 6) { val tv = text(11f, Color.WHITE, true).apply { visibility = View.GONE; background = glass(10f); setPadding((7 * dp).toInt(), (2 * dp).toInt(), (7 * dp).toInt(), (2 * dp).toInt()) }
            root.addView(tv, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START)); tagViews.add(tv) }
        snapBtn = text(13f, Color.WHITE, true).apply { text = tr("SNAP"); gravity = Gravity.CENTER; background = glass(22f); visibility = View.GONE
            setOnClickListener { view.snapWanted = true; scaleX = 0.85f; scaleY = 0.85f; animate().scaleX(1f).scaleY(1f).setDuration(160).start() } }
        root.addView(snapBtn, lp(84, 44, Gravity.TOP or Gravity.CENTER_HORIZONTAL, t = 76))   // the small window has the bottom centre
        view.onSnap = { bmp -> saveSnap(bmp) }
        ui.post(tagTick)

        // top right: help, new race, home
        val menu = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        viewBtn = roundButton(tr("CHASE"), 44, 12f) { switchView() }.apply { setPadding((16 * dp).toInt(), 0, (16 * dp).toInt(), 0) }
        // founder, Nov 15: "clean up and simplify". The top bar keeps REC, PAUSE, ⋯ and ⌂; the rest folds into ⋯ (a short list under it)
        val extras = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END; visibility = View.GONE }
        fun closeExtras() { extras.visibility = View.GONE }
        fun extra(b: TextView) { extras.addView(b, LinearLayout.LayoutParams(-2, (44 * dp).toInt()).apply { topMargin = (8 * dp).toInt() }) }
        fun pad(b: TextView) = b.apply { setPadding((16 * dp).toInt(), 0, (16 * dp).toInt(), 0) }
        // REC: the game's own screen recorder (the 8T's own one failed him); into the gallery, Movies › Six Suns GP
        // not in the Google Play edition (founder, Dec 30): there it would need the microphone and one more review
        if (!BuildConfig.PLAY) {
            recBtn = pad(roundButton(tr("● REC"), 44, 12f) { toggleRec() })
            menu.addView(recBtn, LinearLayout.LayoutParams(-2, (44 * dp).toInt()).apply { marginEnd = (12 * dp).toInt() })
        }
        // PAUSE: solo races only (a race shared with friends can't stop for one phone)
        pauseBtn = pad(roundButton(tr("PAUSE"), 44, 12f) { togglePause() }).apply { visibility = if (remote || together || testStep != null) View.GONE else View.VISIBLE }
        menu.addView(pauseBtn, LinearLayout.LayoutParams(-2, (44 * dp).toInt()).apply { marginEnd = (12 * dp).toInt() })
        menu.addView(roundButton("⋯", 44, 18f) { extras.visibility = if (extras.visibility == View.VISIBLE) View.GONE else View.VISIBLE }, LinearLayout.LayoutParams((44 * dp).toInt(), (44 * dp).toInt()).apply { marginEnd = (12 * dp).toInt() })
        menu.addView(roundButton("⌂", 44, 18f) { finish() }, LinearLayout.LayoutParams((44 * dp).toInt(), (44 * dp).toInt()))
        // in ⋯: BOARD (set the track again), LINK (watch-by-link QR), PHOTO STOP (park a ship by you), LOOK (turn the phone to look), HOW TO PLAY, NEW RACE
        if (ar) { boardBtn = pad(roundButton(tr("SET TRACK AGAIN"), 44, 12f) { closeExtras(); setBoardAgain() }); extra(boardBtn!!) }
        linkBtn = pad(roundButton(tr("WATCH LINK"), 44, 12f) { closeExtras(); showLink() }).apply { visibility = View.GONE }; extra(linkBtn)
        photoBtn = pad(roundButton(tr("PHOTO STOP"), 44, 12f) { closeExtras(); photoStop() }).apply { visibility = View.GONE }; extra(photoBtn)
        lookBtn = pad(roundButton(tr("LOOK"), 44, 12f) { closeExtras(); toggleLook() }).apply { visibility = View.GONE }; extra(lookBtn)
        extra(pad(roundButton(tr("HOW TO PLAY"), 44, 12f) { closeExtras(); showHowTo() }))
        extra(pad(roundButton(tr("NEW RACE"), 44, 12f) { closeExtras(); newRace() }))
        root.addView(extras, lp(-2, -2, Gravity.TOP or Gravity.END, t = 64, r = 16)); hud.add(extras)
        root.addView(menu, lp(-2, -2, Gravity.TOP or Gravity.END, t = 16, r = 16)); hud.add(menu)
        // (no separate view button: the small window is the switch; viewBtn stays as a hidden holder for older code)

        // centre: message banner and countdown
        banner = text(15f, Color.WHITE, true).apply { gravity = Gravity.CENTER; background = glass(14f, 0x77); setPadding((16 * dp).toInt(), (10 * dp).toInt(), (16 * dp).toInt(), (10 * dp).toInt()); alpha = 0f; maxWidth = (300 * dp).toInt() }
        root.addView(banner, lp(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL, t = 72))   // under the top bar (at t=16 it covered STOP, Nov 15)   // top centre, between the small window and the menu (the places strip has the bottom)
        countdown = text(96f, Color.WHITE, true).apply { gravity = Gravity.CENTER; alpha = 0f }
        root.addView(countdown, lp(-2, -2, Gravity.CENTER))

        // right edge: GAS above BRAKE, with the speed-step meter beside them
        val speed = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val meter = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; background = glass(12f); setPadding((8 * dp).toInt(), (8 * dp).toInt(), (8 * dp).toInt(), (8 * dp).toInt()) }
        stepBars = Array(4) { View(this) }
        for (i in 3 downTo 0) meter.addView(stepBars[i], LinearLayout.LayoutParams((26 * dp).toInt(), (7 * dp).toInt()).apply { bottomMargin = (4 * dp).toInt() })
        stepLabel = text(11f, Color.WHITE, true).apply { gravity = Gravity.CENTER }
        meter.addView(stepLabel, LinearLayout.LayoutParams(-2, -2))
        // damage by part (rival races): four small bars, green when fine, red when broken
        dmgRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM; setPadding(0, (6 * dp).toInt(), 0, 0) }
        for (i in 0 until 4) {
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            val bar = View(this); dmgBars[i] = bar
            col.addView(bar, LinearLayout.LayoutParams((9 * dp).toInt(), (16 * dp).toInt()))
            col.addView(text(7f, Color.argb(0xBB, 255, 255, 255), true).apply { text = tr(arrayOf("E", "S", "W", "Sh")[i]); gravity = Gravity.CENTER })
            dmgRow.addView(col, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = (1 * dp).toInt(); rightMargin = (1 * dp).toInt() })
        }
        dmgRow.visibility = View.GONE
        meter.addView(dmgRow, LinearLayout.LayoutParams(-2, -2))
        meter.minimumWidth = (64 * dp).toInt()
        val pedals = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        upBtn = roundButton("▲", 56, 20f) { hostTapped(); view.tapUp = true }
        pedals.addView(upBtn, LinearLayout.LayoutParams((56 * dp).toInt(), (56 * dp).toInt()))
        pedals.addView(space(12))
        downBtn = roundButton("▼", 56, 20f) { hostTapped(); view.tapDown = true }
        pedals.addView(downBtn, LinearLayout.LayoutParams((56 * dp).toInt(), (56 * dp).toInt()))
        speed.addView(meter); speed.addView(View(this), LinearLayout.LayoutParams((12 * dp).toInt(), 1)); speed.addView(pedals)
        root.addView(speed, lp(-2, -2, Gravity.BOTTOM or Gravity.END, r = 16, bt = 124)); hud.add(speed)   // above the right steering

        // bottom left: FIRE, showing what you hold
        val fire = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        fireBtn = roundButton(tr("FIRE"), 64, 13f) { hostTapped(); view.tapUse = true }
        fireLabel = text(11f, Color.argb(0xDD, 255, 255, 255), true).apply { gravity = Gravity.CENTER; text = tr("empty") }
        fire.addView(fireBtn, LinearLayout.LayoutParams((64 * dp).toInt(), (64 * dp).toInt())); fire.addView(space(6)); fire.addView(fireLabel)
        root.addView(fire, lp(-2, -2, Gravity.BOTTOM or Gravity.START, l = 30, bt = 124)); hud.add(fire)   // above the left steering

        raceOnly.addAll(listOf(steerL, steerR, speed, fire, timesPanel))

        // board setting layer: a + in the middle, a big SET CORNER button, what the camera sees
        cross = text(44f, Color.WHITE, false).apply { text = "+"; gravity = Gravity.CENTER }
        root.addView(cross, lp(-2, -2, Gravity.CENTER))
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; background = glass(18f, 0x99); setPadding((18 * dp).toInt(), (12 * dp).toInt(), (18 * dp).toInt(), (14 * dp).toInt()) }
        setInfo = text(14f, Color.WHITE, true).apply { gravity = Gravity.CENTER; maxWidth = (460 * dp).toInt() }
        setBtn = text(17f, Color.WHITE, true).apply {
            text = tr("SET TRACK HERE"); gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(Palette.argb(Palette.player, 0.9f)); cornerRadius = 26 * dp }
            setPadding((28 * dp).toInt(), (14 * dp).toInt(), (28 * dp).toInt(), (14 * dp).toInt())
            setOnClickListener { view.setCornerRequest = true; sounds.play("beep", 0.6f, 1.2f) }
        }
        panel.addView(setInfo, LinearLayout.LayoutParams(-2, -2)); panel.addView(space(10)); panel.addView(setBtn, LinearLayout.LayoutParams(-2, -2))
        root.addView(panel, lp(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, bt = 16))
        setup = panel

        // the small window with the other view (bottom centre); tap it to swap
        pipFrame = FrameLayout(this).apply {
            background = GradientDrawable().apply { setColor(Color.TRANSPARENT); cornerRadius = 10 * dp; setStroke((2 * dp).toInt(), Color.argb(0xAA, 255, 255, 255)) }
            setOnClickListener { switchView() }   // the small window shows the next view; tap it to go there
        }
        pipLabel = text(10f, Color.WHITE, true).apply { text = tr("CHASE"); setPadding((8 * dp).toInt(), (4 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt()); background = glass(8f, 0x88) }
        pipFrame.addView(pipLabel, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START))
        root.addView(pipFrame, FrameLayout.LayoutParams(0, 0, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        raceOnly.add(pipFrame)
        root.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> placePip(v.width, v.height) }

        // a ramp coming: which step it needs (green when you are on it)
        rampChip = text(13f, Color.WHITE, true).apply { gravity = Gravity.CENTER; setPadding((12 * dp).toInt(), (7 * dp).toInt(), (12 * dp).toInt(), (7 * dp).toInt()); alpha = 0f }
        root.addView(rampChip, lp(-2, -2, Gravity.BOTTOM or Gravity.END, r = 100, bt = 150))
        lockChip = text(14f, Color.WHITE, true).apply { gravity = Gravity.CENTER; setPadding((14 * dp).toInt(), (7 * dp).toInt(), (14 * dp).toInt(), (7 * dp).toInt()); alpha = 0f }
        root.addView(lockChip, lp(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, bt = 62))   // just above the places

        // colour signal: the screen edge flashes
        edge = View(this).apply { alpha = 0f; isClickable = false }
        root.addView(edge, FrameLayout.LayoutParams(-1, -1))
        return root
    }

    private fun space(h: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, (h * dp).toInt()) }

    private var pinchDist = 0f
    private var firstDownAt = 0L; private var pinching = false
    /** AR: two fingers anywhere grow or shrink the track on the floor or table, before and after it is set (founder, Nov 12). */
    private var arPinch = 0f; private var arPinchSaid = 0L
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) { lastTouch = System.currentTimeMillis(); if (hudHidden) showHud(true) }
        if (skipParty != null) partyTap(ev)
        if (!ar || ev.pointerCount < 2) return super.dispatchTouchEvent(ev)
        val dx = ev.getX(1) - ev.getX(0); val dy = ev.getY(1) - ev.getY(0); val d = kotlin.math.sqrt(dx * dx + dy * dy)
        when (ev.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> arPinch = d
            MotionEvent.ACTION_MOVE -> if (arPinch > 30f && d > 30f) {
                val m = view.sizeM * d / arPinch; arPinch = d
                view.queueEvent { view.resizeAr(m) }
                if (ev.eventTime - arPinchSaid > 250) { arPinchSaid = ev.eventTime; say(TrackChoice.label(TrackChoice.round(m.coerceIn(TrackChoice.MIN_M, TrackChoice.MAX_M))) + tr(" track"), 900) }
            }
            MotionEvent.ACTION_POINTER_UP -> { arPinch = 0f; if (!remote) TrackChoice.setSizeM(this, TrackChoice.round(view.sizeM)); view.holdNotes.add("RESIZED to " + TrackChoice.label(view.sizeM)) }
        }
        return true   // two fingers resize; they never steer
    }
    private fun onZoneTouch(side: Int, e: MotionEvent) {
        if (ar && view.phase != RaceView.Phase.PLACED) { if (e.actionMasked == MotionEvent.ACTION_UP) view.tap(e.rawX, e.rawY); return }
        // every new finger steers, also when another finger already rests on the screen (a grip thumb used to block taps)
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { firstDownAt = e.eventTime; pinching = false }
        if (e.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
            // space view: two fingers landing together (within 0.25 s) turn and zoom the view instead
            if (!ar && e.eventTime - firstDownAt < 250) pinching = true else { steer(side); return }
        }
        if (e.actionMasked == MotionEvent.ACTION_UP) pinching = false
        // space view: two fingers turn and zoom the view; one finger steers
        if (!ar && pinching && e.pointerCount >= 2) {
            val dx = e.getX(1) - e.getX(0); val dy = e.getY(1) - e.getY(0); val d = kotlin.math.sqrt(dx * dx + dy * dy)
            if (e.actionMasked == MotionEvent.ACTION_POINTER_DOWN) pinchDist = d
            if (e.actionMasked == MotionEvent.ACTION_MOVE && e.historySize > 0) {
                view.yaw -= (e.x - e.getHistoricalX(0)) * 0.25f
                view.pitch = (view.pitch + (e.y - e.getHistoricalY(0)) * 0.15f).coerceIn(15f, 85f)
                if (pinchDist > 0) { view.zoom = (view.zoom * pinchDist / d).coerceIn(0.5f, 2.2f * track.width.coerceAtLeast(1f)); pinchDist = d }
            }
            return
        }
        if (e.actionMasked == MotionEvent.ACTION_DOWN) steer(side)
    }

    /** The game's "left"/"right" turned into the side you see on the screen right now. */
    private fun onScreen(side: String): String = (if (view.gameLeftOnScreenLeft) side else when (side) { "left" -> "right"; "right" -> "left"; else -> side }).let { tr(it) }

    /** The race is over for the player: the order as it stands (rivals still on track are placed by where they are). */
    /** The Moon pass warning: a deep sound when its sign first shows; the very first one ever is explained in slow motion. */
    private var moonWarned = false; private var moonSlowUntil = 0L
    private fun moonWarning(need: Int, dist: Float) {
        if (!moonWarned) {
            moonWarned = true
            sounds.play("eclipse", 0.8f, 0.55f)
            if (testStep == null && tutorial == null && !Prefs.seenMoon(this)) {
                Prefs.setSeenMoon(this)
                view.slowMo = 0.3f; moonSlowUntil = System.currentTimeMillis() + 4200
                say(tr("A MOON! Its gravity swings your ship round it. Be at FULL SPEED (step 3) before the launch, or it pulls you in."), 4200)
            } else say(tr("Moon ahead: full speed!"), 1600)
        }
    }

    /**
     * The race record (founder: whatever happens tonight must be registered): a readable summary at the end of the
     * race diary, once per race, when it finishes or when the player leaves it. The full event list is above it.
     */
    private var recorded = false
    private fun recordResult(how: String) {
        if (recorded || !::race.isInitialized || testStep != null) return
        recorded = true
        val r = race
        val mode = if (watching) "watched a race" else if (r.rivals.isNotEmpty()) "vs ${r.rivals.size} rivals, ${r.raceLaps} laps" else "ghost run"
        diary.line("")
        diary.line("===== RESULT ($how) =====")
        diary.line("edition ${if (BuildConfig.LAB) "Lab" else if (BuildConfig.TESTER) "Test" else "beta"} ${BuildConfig.VERSION_NAME}, ${android.os.Build.MODEL}, ${if (ar) "room (AR)" else "space view"}")
        diary.line("mode: $mode; Sun ${view.sky.sun?.name ?: "-"}; planet ${view.sky.planet?.title() ?: "none"}; track ${track.seed}")
        diary.line(String.format(Locale.US, "race time %.1f s, laps done %d, last lap %s s, best lap %s s", r.time / Race.PACE, r.lapsDone, Race.clock(r.lastLapTime), r.best?.let { Race.clock(it.time) } ?: "-"))
        if (r.rivals.isNotEmpty()) {
            if (!watching) diary.line("place: " + (if (r.out) "OUT (damage)" else if (r.finishTime >= 0) "P${r.place()} finished in ${Race.clock(r.finishTime)} s" else "P${r.place()} when leaving"))
            r.order().filter { it != null || !watching }.forEachIndexed { i, rv -> diary.line("  ${i + 1}. " + (rv?.name ?: "PLAYER") + when {
                rv == null && r.out -> " OUT"; rv == null -> if (r.finishTime >= 0) " " + Race.clock(r.finishTime) + " s" else ""; rv.out -> " OUT"; rv.finished() -> " " + Race.clock(rv.finishTime) + " s"; else -> " (still racing)" }) }
        }
        if (r.damageOn()) diary.line(String.format(Locale.US, "damage: hull %.2f, parts %.2f %.2f %.2f %.2f", r.hull(), r.dmg[0], r.dmg[1], r.dmg[2], r.dmg[3]))
        diary.save()
        if (BuildConfig.TESTER && !selfFly) Tester.noteRace(this, org.json.JSONObject().put("how", how).put("mode", mode).put("room", ar)
            .put("sun", view.sky.sun?.name ?: "-").put("planet", view.sky.planet?.title() ?: "none").put("gp", intent.getIntExtra("gp", -1) + 1)
            .put("time", (r.time / Race.PACE).toDouble()).put("laps", r.lapsDone).put("best", r.best?.time?.let { (it / Race.PACE).toDouble() } ?: -1.0)
            .put("place", if (r.rivals.isEmpty() || watching) 0 else if (r.out) -1 else r.place()).put("hull", if (r.damageOn()) r.hull().toDouble() else 1.0))
    }

    /** The Grand Prix result: everyone in race order; still racing counts by position, knocked out scores nothing. */
    private fun recordGp() {
        // ships still racing when the race ends for this phone: finish time estimated from their own average speed so far
        val total = race.raceLaps * track.length(); val est = HashSet<Int>()
        fun guess(prog: Float): Float { val avg = (if (race.time > 1f && prog > 0f) prog / race.time else Physics.STEP_V[1]).coerceAtLeast(Physics.STEP_V[0]); return race.time + (total - prog).coerceAtLeast(0f) / avg }   // floor: a ship that barely moved got 2.7 hours (Nov 15)
        // whose place of MY season each ship is: in a friend's race I may have flown another ship than my season's, then the two trade places
        fun place(rv: Rival) = if (rv.who() == Crew.ship) Crew.placeOf(race.me) else Crew.placeOf(rv.who())
        val ord = race.order().map { rv ->
            if (rv == null) 0 to (if (race.out) -1f else if (race.finishTime >= 0) race.finishTime / Race.PACE else { est.add(0); guess(race.progress()) / Race.PACE })
            else { val who = place(rv)
                who to (if (rv.out) -1f else if (rv.finishTime >= 0) rv.finishTime / Race.PACE else { est.add(who); guess(rv.progress(track)) / Race.PACE }) }
        }
        // racing together: friends' (and the host's) real names on the ships they flew
        val names = HashMap<Int, String>(); val friends = race.rivals.filter { it.friend }.map { place(it) }.toSet()
        for (rv in race.rivals) { val nm = rv.name.removePrefix("★"); if (rv.friend && nm.isNotBlank() && nm != Gp.pilotName(place(rv))) names[place(rv)] = nm }
        Gp.record(this, ord, race.leaps, names, est, friends, race.bends)
        if (::diary.isInitialized) { diary.line("GP RECORDED race ${intent.getIntExtra("gp", -1) + 1}: " + ord.joinToString { "${Gp.pilotName(it.first)} ${it.second}" }); diary.save() }
    }

    // ---------- the winners' celebration (founder, Nov 23, route 3): on the track, then the podium ----------
    private var fanfare: android.media.MediaPlayer? = null
    /** The race's music. Phones that joined or watch stay without it: they are in the same room, and two copies out of step sound awful. */
    private var music: RaceMusic? = null
    private fun startMusic() {
        music?.stop(); music = null
        if (remote || watching || testStep != null) return
        music = RaceMusic(this, view.sky.sun?.index ?: 0) { commentary?.talking == true }.also { it.play(); diary.line("MUSIC ${it.piece} at ${Settings.musicVol(this)}") }
    }
    private val finalRace: Boolean get() = intent.getIntExtra("gp", -1) == Gp.RACES - 1 || previewStage == 2
    /**
     * The party preview (founder, Dec 26: "just see those two parts, start and finish"): the real start, a jump to just before the line,
     * the real finish; then once more as the last race of the Grand Prix. The ship flies itself. No Grand Prix, nothing saved.
     */
    private val preview: Boolean by lazy { intent.getBooleanExtra("party", false) && !intent.hasExtra("gp") && !remote && testStep == null && tutorial == null }
    private var previewStage = 1
    private val toTheLine = Runnable { if (!isFinishing && preview && started) {
        say(tr("Straight to the finish!"), 1600)
        view.queueEvent { val r = race; val end = track.length() - 4.5f; r.lapsDone = r.raceLaps - 1; r.s = end
            for ((i, rv) in r.rivals.withIndex()) { rv.lapsDone = r.raceLaps - 1; rv.s = end - 0.40f - 0.20f * i } }
        view.gate.flags = true; view.gate.colour = floatArrayOf(1f, 0.8f, 0.3f); view.gate.wild = 0.5f; view.driveIn.cheer(0.8f, 9f); view.driveIn.say(tr("LAST LAP!"), "", floatArrayOf(1f, 0.8f, 0.3f)); sounds.play("horns", 0.45f) } }
    /** Friends on several phones, not a Grand Prix race: the celebration is for the best friend (founder, Dec 23). */
    private val forFun: Boolean get() = gpPlanet == null && !gpShared && race.rivals.any { it.friend } && !(remote && !joined && listener?.latest?.let { Link.meta(it) }?.gp == true)
    private fun winnerName(who: Int): String = if (who < 0) (if (watching) intent.getStringExtra("host") ?: tr("HOST") else tr("YOU")) else race.rivals.getOrNull(who)?.name?.removePrefix("★") ?: ""
    /** The moment the race has a winner (any ship, any phone): fireworks (RaceView), a brass fanfare, the name big. */
    private fun onWinner(who: Int) {
        if (isFinishing || testStep != null) return
        // the winner's name on the giant screen, and all the horns
        val wr = race.rivals.getOrNull(who)
        view.driveIn.say(if (who < 0) tr("YOU WIN!") else tr("{0} WINS!", (wr?.name ?: "").removePrefix("★").substringBefore(' ').uppercase()), if (finalRace) tr("THE FINAL") else Race.clock(wr?.finishTime ?: race.finishTime) + " s", wr?.color ?: mineC)
        sounds.play("horns", 0.8f)
        music?.fadeOut()
        fanfare = try { android.media.MediaPlayer.create(this, R.raw.fanfare_track)?.apply { val v = Settings.musicVol(this@RaceActivity); setVolume(v, v); setOnCompletionListener { it.release(); fanfare = null }; start() } } catch (e: Exception) { null }
        val nm = winnerName(who)
        val beaten = forFun && race.rivals.any { !it.friend && it.finished() }   // a computer was faster: say it as it is
        say(if (who < 0 && !watching) (if (beaten) tr("YOU BEAT YOUR FRIENDS!") else tr("YOU WIN!")) else if (beaten) tr("{0} IS THE FIRST FRIEND HOME!", nm.uppercase()) else tr("{0} WINS!", nm.uppercase()), 3200)
        flash(if (who < 0) mineC else race.rivals[who].color, 0.6f)
        // a watching phone never finishes a race of its own: its podium comes a moment after the winner crosses
        if (remote && !joined) ui.postDelayed({ if (!isFinishing) showPodium() }, 3500)
    }
    /** The picture that stands for a ship at the end: always the one pilot its player chose, nickname or not (founder, Dec 24). */
    private fun pictureOf(rv: Rival?): String = if (rv == null) Faces.pic(race.me, race.second) else Faces.pic(rv.who(), rv.second)
    /** The colour of the ship this phone flies (or the host's, when only watching). */
    private val mineC: FloatArray get() = Rival.colorOf(race.me)
    /** What this player is called in this race: the nickname, or the pilot they fly in it. */
    private val myName: String get() = Settings.name(this).ifBlank { PilotNames.of(race.me, race.second) }
    /** The same for the other phones: a child's nickname only with a grown-up's yes (Age). */
    private val sentName: String get() = Settings.nick(this).ifBlank { PilotNames.of(race.me, race.second) }
    /** Who I fly: the pilot picked for this race, or the season's in a Grand Prix, or the last one. */
    private fun board(r: Race) { val s = intent.getIntExtra("ship", -1); val p = if (s >= 0) s to intent.getBooleanExtra("second", false) else if (gpPlanet != null) Crew.ship to Crew.second else PilotNames.last(this); r.fly(p.first.coerceIn(0, 5), p.second) }
    /** The podium film: the top three as they stand (ships still racing by their place now). */
    private fun showPodium() {
        if (testStep != null || isFinishing) return
        val ord = race.celebrated(forFun).take(3)
        val names = Array(3) { "" }; val faces = Array(3) { "" }; val ships = IntArray(3) { -1 }; val cols = FloatArray(9)
        for ((i, rv) in ord.withIndex()) {
            names[i] = rv?.name?.removePrefix("★") ?: if (watching) (intent.getStringExtra("host") ?: tr("HOST")) else myName
            faces[i] = pictureOf(rv)
            ships[i] = rv?.ship ?: (race.me - 1)   // the ship I fly (it always showed the pink one)
            val c = rv?.color ?: mineC; cols[i * 3] = c[0]; cols[i * 3 + 1] = c[1]; cols[i * 3 + 2] = c[2]
        }
        val where = view.sky.planet?.let { "${it.sun.name} · ${it.name}" } ?: view.sky.sun?.name ?: "Six Suns GP"
        val film = PodiumActivity.intent(this, names, faces, ships, cols, finalRace, where); val p = race.place()
        // 4th or lower, or a broken ship: then the pit garage (founder, Dec 23: "We're missing a losers screen")
        if (!watching && (!remote || joined) && race.toGarage(forFun)) film.putExtra("next", GarageActivity.intent(this, p, race.out, finalRace, race.dmg, race.parts, cols.copyOf(3), race.me))
        if (::diary.isInitialized) { diary.line("END SCREENS podium" + (if (film.hasExtra("next")) " + garage" else "") + ", P$p" + (if (forFun) ", friends only" else "")); diary.save() }
        startActivity(film)
    }

    // ---------- Nightlife's door (Nightlife CC, 2026-12-02) ----------
    private var door: NightlifeDoor? = null
    private var nlMatch = ""; private var nlStarted = false; private var nlPlace = 9
    private fun nightlifeStart() {
        val d = door ?: return
        if (nlStarted) return
        nlStarted = true
        nlMatch = ForNightlife.matchId(d, track.seed)
        val me = sentName
        d.phone = if (remote && !joined) "Watching · $me" else me
        if (!remote || joined) { if (d.found) d.join(me) }
        d.offer(nlMatch)
    }
    /** The race is over for this phone: say so on the TVs; the phone that runs the race sends the result. */
    private fun nightlifeFinish() {
        val d = door ?: return
        d.moment()
        if (remote || testStep != null || !d.found) return
        val ord = race.order()
        val people = ArrayList<Triple<String, Int, Float>>()
        for ((i, rv) in ord.withIndex()) {
            if (rv == null) people.add(Triple(sentName, i + 1, if (race.out) -1f else if (race.finishTime > 0) race.finishTime / Race.PACE else race.finishTime))
            else if (rv.human) people.add(Triple(rv.name.removePrefix("★"), i + 1, if (rv.out) -1f else if (rv.finishTime > 0) rv.finishTime / Race.PACE else rv.finishTime))
        }
        val w = ord.firstOrNull()
        val res = ForNightlife.result(nlMatch, people, w?.name?.removePrefix("★") ?: sentName, w == null || w.human)
        d.send("/result", res.toString(), forMs = 60_000)
        ForNightlife.pendingFree = org.json.JSONObject().put("match", nlMatch).put("result", res).toString()
    }

    private fun showFinish() {
        if (finishShown || (remote && !joined)) return
        finishShown = true; music?.fadeOut()
        // my own crossing in slow motion (alone only: friends' phones keep the real time)
        if (testStep == null && !together && !remote && tutorial == null) { view.slowMo = 0.3f; moonSlowUntil = System.currentTimeMillis() + 1500 }
        // the lap of honour flies itself (nobody at the wheel spun out in the first tight turn)
        if (testStep == null && tutorial == null && !remote && !view.autopilot) { lapPilot = true; view.autopilot = true }
        if (testStep == null && tutorial == null && !selfFly) clearScreen(true)
        nightlifeFinish()
        recordResult("finished")
        ui.postDelayed({ stopRecording() }, 5000)   // the saved race keeps 5 s after the line
        // the Grand Prix keeps the result the moment the race is over for you, however the screen is left afterwards
        if (gpPlanet != null && !watching) recordGp()
        // a friend's Grand Prix race: it counts in MY season too, as my next race (founder's pick: each phone keeps its own season)
        if (joined && gpShared && !hostIsMine && Gp.race(this) < Gp.RACES) recordGp()
        val p = race.place()
        if (p != 1) sounds.play("lap")   // a win has its own fanfare (onWinner)
        if (testStep != null) return
        afterFriends(System.currentTimeMillis()) { closing() }
    }
    /** Friends' ships fly inside the host's race, and the podium pauses it: the host waits for them (90 s at most) before the podium. */
    private fun afterFriends(t0: Long, then: () -> Unit) {
        if (isFinishing) return
        val left = if (together && !remote) race.rivals.filter { it.human && !it.out && !it.finished() }.map { it.name.removePrefix("★") } else emptyList()
        if (left.isEmpty() || System.currentTimeMillis() - t0 > 90_000) { then(); return }
        say(tr("Waiting for {0} to finish", left.joinToString(", ")), 1500, always = true)
        ui.postDelayed({ afterFriends(t0, then) }, 1000)
    }
    /** The party goes on until the player taps (founder, Dec 26: "don't let the celebrations die until the player clicks on the screen"); then the podium, or the pit garage. */
    private var skipParty: Runnable? = null; private var skipFrom = 0L; private var lapPilot = false
    /** The last race of my Grand Prix, in my own race or in a friend's that counts for my season. */
    private val lastOfGp: Boolean get() = finalRace || joined && gpShared && !hostIsMine && Gp.race(this) == Gp.RACES - 1
    /** Who the commentators crown: null = not the last race, "" = me, else the ship. The Grand Prix goes by points (just recorded), not by this race; the preview has no points. */
    private fun captain(): String? {
        if (!lastOfGp) return null
        if (preview) return race.order().firstOrNull()?.let { Ships.name(it.ship + 1) } ?: ""
        val who = Gp.standings(this).first().first
        return if (who == 0) "" else Ships.name(Crew.shipAt(who))
    }
    private fun closing() {
        val go = Runnable { if (skipParty != null) { skipParty = null; commentary?.partyOver(); clearScreen(false); view.queueEvent { view.party.keep = false }; podiumNow() } }
        commentary?.goodbye(captain())
        skipParty = go; skipFrom = System.currentTimeMillis() + 2000
        // nobody there to tap (a race that flies itself), or nothing to celebrate (my ship broke): it goes on by itself
        if (selfFly || race.out) { ui.postDelayed(go, if (finalRace) 10000 else 5500); return }
        view.queueEvent { view.party.keep = true }; view.driveIn.cheer(1f, 1e6f)
    }
    /** A tap on the screen ends the party. Not the small window (it changes the view), not two fingers (they resize). */
    private var tapX = 0f; private var tapY = 0f; private var tapOne = false
    private fun partyTap(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { tapX = ev.x; tapY = ev.y; tapOne = skipParty != null && System.currentTimeMillis() > skipFrom }
            MotionEvent.ACTION_POINTER_DOWN -> tapOne = false
            MotionEvent.ACTION_UP -> if (tapOne && kotlin.math.abs(ev.x - tapX) < 24 * dp && kotlin.math.abs(ev.y - tapY) < 24 * dp) {
                tapOne = false; val r = android.graphics.Rect(); val pip = ::pipFrame.isInitialized && pipFrame.isShown && pipFrame.getGlobalVisibleRect(r) && r.contains(ev.x.toInt(), ev.y.toInt())
                if (!pip) skipParty?.run() }
        }
    }
    private fun podiumNow() {
        if (!isFinishing) showPodium()   // the podium first; the results wait under it
        ui.postDelayed({
            val p = race.place()   // read together with the list, so they always agree
            val rows = race.order().filter { it != null || !watching }.map { rv ->
                ResultCard.Row(pictureOf(rv), rv?.name?.removePrefix("★") ?: tr("YOU"), rv?.color ?: mineC, when {
                    if (rv == null) race.out else rv.out -> tr("OUT"); rv == null -> Race.clock(race.finishTime) + " s"; rv.finished() -> Race.clock(rv.finishTime) + " s"; else -> tr("still racing") }, rv == null) }
            val title = if (watching) tr("Race over") else if (race.out) tr("Eliminated") else when (p) { 1 -> tr("You won!"); 2 -> tr("2nd place!"); 3 -> tr("3rd place"); else -> tr("Place {0} of {1}", p, race.rivals.size + 1) }
            if (preview) ResultCard.show(this, title, rows, tr("Only a preview: nothing was saved."), if (previewStage == 1) tr("NOW THE FINAL") else tr("RACE AGAIN"), { previewStage = 3 - previewStage; newRace() }, tr("HOME"), { finish() })
            else if (joined && gpShared && hostIsMine) ResultCard.show(this, title, rows, tr("Your other phone keeps this race in your shared season."), tr("DONE"), { finish() })
            else if (joined && gpShared) ResultCard.show(this, title, rows, tr("This race counts in your own Grand Prix."), tr("CONTINUE"), { startActivity(Intent(this, GpActivity::class.java)); finish() })
            else if ((gpPlanet != null && !watching) || joined) ResultCard.show(this, title, rows, "", if (joined) tr("DONE") else tr("CONTINUE"), { finish() })
            else if (together) ResultCard.show(this, title, rows, "", tr("NEXT RACE"), { startActivity(ChooseActivity.host(this)); finish() }, tr("HOME"), { finish() })
            else ResultCard.show(this, title, rows, "", tr("RACE AGAIN"), { newRace() }, tr("HOME"), { finish() })
            if (selfFly) ui.postDelayed({ if (!isFinishing) { TrackChoice.nextWorld(this); recreate() } }, 12000)   // the next race on its own, on the next of the 30 worlds
        }, 700)
    }

    // ---------- racing together, the host's own ship (Nov 17: "the host's race never ends if nobody flies it") ----------
    private var lastHostTap = 0L; private var hostAuto = false
    private fun hostTapped() {
        lastHostTap = System.currentTimeMillis()
        if (hostAuto && race.finishTime < 0) { hostAuto = false; view.autopilot = selfFly; say(tr("Your ship is yours again"), 1200) }
    }
    /** After 12 s with no tap, while friends race, the host's ship flies itself (so the race always ends); any tap takes it back. */
    private val hostIdleTick = object : Runnable {
        override fun run() {
            if (isFinishing) return
            if (together && started && !hostAuto && !race.out && race.finishTime < 0 && (seats?.names()?.isNotEmpty() == true)) {
                if (lastHostTap == 0L) lastHostTap = System.currentTimeMillis()
                if (System.currentTimeMillis() - lastHostTap > 12000) { hostAuto = true; view.autopilot = true; say(tr("Nobody is flying your ship: it flies itself. Tap to take it back."), 2600) }
            }
            ui.postDelayed(this, 1000)
        }
    }

    private fun steer(side: Int) {
        if (!started) return
        hostTapped()
        if (race.out && race.rivals.isNotEmpty()) { val n = view.nextSpectate(race); if (n.isNotEmpty()) say(tr("Watching {0}", n), 900); measure.spectateSwitches++; return }
        view.steerScreen = side; lastSteerSide = side
        arrow(side, Color.WHITE)
        // the sound comes with the answer (lane change, rail bump, slipping), not with the tap
        measure.steer(race.speedLevel())
    }

    private fun arrow(side: Int, c: Int) {
        val v = if (side < 0) steerL else steerR
        v.animate().cancel(); v.setTextColor(c); v.scaleX = 1.25f; v.scaleY = 1.25f
        v.animate().scaleX(1f).scaleY(1f).setDuration(240).withEndAction { v.setTextColor(Color.argb(0xDD, 255, 255, 255)) }.start()
    }

    /** Size the small window: 30% of the screen width, half as tall, 16 dp above the bottom edge. */
    private fun placePip(sw: Int, sh: Int) {
        if (sw == 0) return
        val pw = (sw * 0.24f).toInt(); val ph = pw / 2; val m = (16 * dp).toInt()
        if (pipH == ph) return
        pipH = ph
        pipFrame.layoutParams = FrameLayout.LayoutParams(pw, ph, Gravity.TOP or Gravity.START).apply { leftMargin = m; topMargin = m }
        // GL pixels count from the bottom left
        view.pip = intArrayOf(m, sh - m - ph, pw, ph)
        cardAtTop = null // re-place the test card
    }

    /** Set the board again: the race stops, the setting layer comes back. */
    private fun setBoardAgain() {
        music?.stop(); music = null
        view.running = false; started = false; view.cam = RaceView.Cam.TABLE; viewBtn.text = tr("CHASE"); pipLabel.text = tr("CHASE")
        view.resetBoard()
        view.queueEvent { race = if (tutorial != null) Race(track, freshTerrain()) else makeRace(); view.race = race; finishShown = false; if (tutorial != null) { val nt = Tutorial(race); tutorial = nt; view.tutorial = nt; ui.post { lessonShown = null; finishedShown = false } } }
        diary.line("BOARD AGAIN"); say(tr("Set the board again"), 1500)
    }

    /** The view goes TABLE → CHASE → 1ST PERSON → TABLE (tap the small window, which shows the next one). */
    private fun switchView() {
        setCam(when (view.cam) { RaceView.Cam.TABLE -> RaceView.Cam.CHASE; RaceView.Cam.CHASE -> RaceView.Cam.POV; RaceView.Cam.POV -> RaceView.Cam.TABLE })
    }

    private fun camName(c: RaceView.Cam) = when (c) { RaceView.Cam.TABLE -> if (ar) tr("TABLE VIEW") else tr("TRACK VIEW"); RaceView.Cam.CHASE -> tr("CHASE"); RaceView.Cam.POV -> tr("1ST PERSON") }

    private fun setCam(c: RaceView.Cam) {
        if (ar && view.phase != RaceView.Phase.PLACED) { say(tr("Set the track first"), 1500); return }
        view.cam = c
        val next = when (c) { RaceView.Cam.TABLE -> RaceView.Cam.CHASE; RaceView.Cam.CHASE -> RaceView.Cam.POV; RaceView.Cam.POV -> RaceView.Cam.TABLE }
        viewBtn.text = camName(next)
        pipLabel.text = camName(next)
        sounds.play("portal", 0.5f, when (c) { RaceView.Cam.TABLE -> 0.9f; RaceView.Cam.CHASE -> 1.05f; RaceView.Cam.POV -> 1.2f })
        flash(Palette.floors[c.ordinal], 0.5f)
        measure.switched(c)
        diary.line(String.format(Locale.US, "%.2f VIEW %s", race.time, camName(c)))
    }

    private var lastFlash = 0L
    /** A colour flash around the screen edge. At most 3 a second (comfort: fast flashing can bother people). */
    private fun flash(c: FloatArray, strength: Float = 1f) {
        if (clearShow || !Settings.flashes(this)) return
        val now = android.os.SystemClock.uptimeMillis(); if (now - lastFlash < 333) return; lastFlash = now
        edge.background = GradientDrawable().apply { setColor(Color.TRANSPARENT); setStroke((10 * dp).toInt(), Palette.argb(c, 0.9f)) }
        edge.animate().cancel(); edge.alpha = strength
        edge.animate().alpha(0f).setDuration(380).setInterpolator(DecelerateInterpolator()).start()
        measure.flashes++
    }

    /** Over the line the screen clears (founder, Dec 26): only the show and the small window stay, no buttons, no words, no flashes, until the player taps. */
    private var clearShow = false; private val cleared = ArrayList<View>()
    private fun clearScreen(on: Boolean) {
        if (on == clearShow) return
        clearShow = on
        if (on) { ui.removeCallbacks(hideBanner); banner.animate().cancel(); banner.alpha = 0f; edge.animate().cancel(); edge.alpha = 0f; keepClear() }
        else { for (v in cleared) v.visibility = View.VISIBLE; cleared.clear() }
    }
    private fun keepClear() {
        if (!clearShow) return
        for (i in 0 until raceRoot.childCount) { val v = raceRoot.getChildAt(i); if (v === view || v === pipFrame || v === banner || v === edge || v.visibility != View.VISIBLE) continue; if (v !in cleared) cleared.add(v); v.visibility = View.INVISIBLE }
    }
    private lateinit var raceRoot: FrameLayout
    /** `always`: also while the screen is clear (waiting for a friend, so a tap that does nothing yet is understood). */
    private fun say(msg: String, ms: Long = 2200, always: Boolean = false) {
        if (clearShow && !always) return
        banner.text = msg; banner.animate().cancel()
        banner.translationY = -8 * dp
        banner.animate().alpha(1f).translationY(0f).setDuration(180).setInterpolator(DecelerateInterpolator()).start()
        ui.removeCallbacks(hideBanner); ui.postDelayed(hideBanner, ms)
    }
    private val hideBanner = Runnable { banner.animate().alpha(0f).setDuration(260).start() }

    // ---------- start, countdown ----------
    /** The indicators and buttons (not the track): they come in on a gust, a different one every race (founder: "mistral"). */
    private val hud = ArrayList<View>(); private var rampShown = false; private var signShown = false
    private val hudAlpha = HashMap<View, Float>()
    private fun mistralIn() {
        val rnd = java.util.Random()
        val ang = rnd.nextFloat() * 2 * Math.PI.toFloat(); val style = rnd.nextInt(3); val swirl = (rnd.nextFloat() - 0.5f) * 540f
        val far = 520 * dp
        for ((i, v) in hud.withIndex()) {
            val target = hudAlpha.getOrPut(v) { v.alpha }
            // 0: all from one side; 1: a spiral round the screen; 2: scattered, each its own way
            val a = when (style) { 0 -> ang + (rnd.nextFloat() - 0.5f) * 0.5f; 1 -> ang + i * 0.9f; else -> rnd.nextFloat() * 6.283f }
            v.translationX = kotlin.math.cos(a) * far; v.translationY = kotlin.math.sin(a) * far * 0.6f
            v.rotation = swirl * (0.4f + rnd.nextFloat() * 0.6f); v.alpha = 0f; v.scaleX = 0.55f; v.scaleY = 0.55f
            v.animate().translationX(0f).translationY(0f).rotation(0f).alpha(target).scaleX(1f).scaleY(1f)
                .setStartDelay((i * 70 + rnd.nextInt(140)).toLong()).setDuration((650 + rnd.nextInt(350)).toLong())
                .setInterpolator(android.view.animation.OvershootInterpolator(0.9f)).start()
        }
    }
    /** A sign blown into view, or away again, on a gust. */
    private fun gustIn(v: View) {
        v.animate().cancel(); if (v.alpha < 0.05f) { v.translationX = 260 * dp; v.rotation = 25f; v.scaleX = 0.7f; v.scaleY = 0.7f }
        v.animate().translationX(0f).rotation(0f).alpha(1f).scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(android.view.animation.OvershootInterpolator(1f)).start() }
    private fun gustOut(v: View) {
        v.animate().cancel(); v.animate().translationX(-260 * dp).rotation(-20f).alpha(0f).scaleX(0.7f).scaleY(0.7f).setDuration(320).withEndAction { v.translationX = 0f; v.rotation = 0f; v.scaleX = 1f; v.scaleY = 1f }.start() }

    /** Made when the countdown starts, so the phone's voices are ready by GO. */
    private fun makeCommentary() {
        if (commentary != null || testStep != null || tutorial != null) return
        commentary = Commentary(this).also { c -> c.onLine = { l -> if (::diary.isInitialized) diary.line("SAY $l") }; ui.postDelayed({ if (::diary.isInitialized) diary.line("COMMENTATORS ${if (c.on) c.voices() else "off"}") }, 3000) }
    }

    private var boomAt = 0L; private var upAt = 0L
    private fun startCountdown() {
        if (started || countingDown) return
        if (together && !hostGo) { showWaitCard(); return }
        makeCommentary()
        countingDown = true
        clearScreen(false)
        if (lapPilot) { lapPilot = false; view.autopilot = selfFly }
        // the festivities start fresh for every race
        view.party.power = if (finalRace) 2f else 1f; view.driveIn.power = view.party.power; view.gate.flags = false; view.gate.wild = 0f; view.gate.colour = floatArrayOf(0.45f, 0.75f, 1f)
        mistralIn()
        var n = 3; val since = System.currentTimeMillis(); val f0 = view.frames
        val go = object : Runnable {
            override fun run() {
                if (isFinishing) return
                // 3 waits for the first pictures: the track is still being made, and the red smoke would go unseen
                if (n == 3 && view.frames < f0 + 3 && System.currentTimeMillis() - since < 20000) { ui.postDelayed(this, 60); return }
                val c = n; if (testStep == null) view.queueEvent { view.party.smoke(c) }   // 3 red, 2 yellow, GO green
                view.driveIn.say(if (c > 0) "$c" else tr("GO"), "", when (c) { 3 -> floatArrayOf(1f, 0.25f, 0.2f); 2, 1 -> floatArrayOf(1f, 0.8f, 0.15f); else -> floatArrayOf(0.25f, 1f, 0.4f) })
                view.driveIn.cheer(if (c > 0) 0.55f else 1f, if (c > 0) 1.5f else 4f); view.gate.lamp = if (c == 1) 2 else c; view.gate.wild = if (c == 0) 0.8f else 0.2f
                if (c == 0) { sounds.play("horns", 0.6f); ui.postDelayed({ if (view.gate.lamp == 0) { view.gate.lamp = -1; if (!view.gate.flags) view.gate.wild = 0f } }, 4000) }
                countdown.text = if (n > 0) "$n" else tr("GO")
                countdown.alpha = 1f; countdown.scaleX = 1.4f; countdown.scaleY = 1.4f
                countdown.animate().scaleX(1f).scaleY(1f).alpha(if (n > 0) 0.9f else 0f).setDuration(if (n > 0) 600 else 700).start()
                if (n > 0) { sounds.play("beep"); n--; ui.postDelayed(this, COUNT_MS) }
                else { sounds.play("go"); started = true; countingDown = false; view.running = true; measure.start(); measure.startCam(view.cam); onStarted() }
            }
        }
        ui.postDelayed(go, 400)
    }
    private var countingDown = false
    private val COUNT_MS = 1500L   // founder, Dec 26: "the countdown a little bit slower" (it was a second)

    /** The host's waiting card: who has joined, and START when everyone is in. */
    private fun showWaitCard() {
        startSharing()
        if (waitCard != null) return
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; background = glass(20f, 0xAA); setPadding((24 * dp).toInt(), (18 * dp).toInt(), (24 * dp).toInt(), (18 * dp).toInt()) }
        card.addView(text(20f, bold = true).apply { text = tr("RACE TOGETHER"); letterSpacing = 0.12f })
        val t = text(15f).apply { gravity = Gravity.CENTER; setPadding(0, (8 * dp).toInt(), 0, (12 * dp).toInt()) }
        card.addView(t)
        card.addView(roundButton(tr("START"), 84, 16f) { race.rivals.forEach { if (!it.human) it.friend = false }; seats?.here()?.forEach { if (Nearby.seen.containsKey(it.id)) Nearby.met(this, it.id, it.name) }; Nearby.leave(this); hostGo = true; waitCard?.visibility = View.GONE; startCountdown() })
        (window.decorView.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as FrameLayout).addView(card, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        waitCard = card; waitText = t
        ui.post(waitTick)
    }
    private val waitTick = object : Runnable {
        override fun run() {
            if (isFinishing || hostGo) return
            val names = seats?.names() ?: emptyList()
            waitText?.text = tr("On the other phones: open Six Suns GP, tap RACE FRIENDS, then JOIN.\n(Same wifi or this phone's hotspot. Up to 5 friends.)\n") + (if (gpPlanet != null) tr("A Grand Prix race: it counts in everyone's own season.\n") else "") + "\n" +
                (if (names.isEmpty()) tr("Nobody has joined yet.") else tr("Joined: ") + names.joinToString(", ")) + tr("\nEmpty seats are flown by the computer.")
            ui.postDelayed(this, 500)
        }
    }

    // ---------- the two-phone link ----------
    /** Watching another phone's race live (Home → WATCH A RACE finds it on the wifi). */
    private val remote: Boolean get() = intent.getBooleanExtra("remote", false)
    /** Lab only (founder, Nov 12): the ship flies itself in PRACTICE, race after race, so a watching phone can film. Never in the GP, tests, guided lap or a joined race. */
    private val selfFly: Boolean get() = (BuildConfig.LAB || BuildConfig.TESTER) && intent.getBooleanExtra("selfFly", false) && gpPlanet == null && testStep == null && tutorial == null && !remote
    /** Racing together: this phone hosts (friends join and fly the rivals' ships), or this phone joined one. */
    private val together: Boolean get() = intent.getBooleanExtra("together", false)
    private val joined: Boolean get() = intent.getBooleanExtra("join", false)
    /** The rival seat this phone flies in a friend's race (-1 = not known yet). */
    @Volatile private var mySeat = -1
    /** Joined a friend's Grand Prix race (it counts in this phone's own season). */
    private val gpShared: Boolean get() = joined && intent.getBooleanExtra("gpShared", false)
    private var seats: Link.Seats? = null; private var guest: Link.Guest? = null; private var hostGo = false
    /** The same number every time, so phones that raced before know each other (since 0.68; it was a new one per race). */
    private val myId by lazy { Nearby.myId(this) }
    /** Racing with my own other phone: the season is one, so its race must not count twice. */
    private var metHost = false; private var hostIsMine = false
    private var waitCard: LinearLayout? = null; private var waitText: TextView? = null; private var hostStarted = false
    private var listener: Link.Feed? = null; private var sender: Link.Sender? = null; private var linkMeta: Link.Meta? = null
    private var web: WebWatch? = null; private lateinit var linkBtn: TextView
    /** The watch link: a QR code and the address, for phones and TVs on the same wifi. */
    private fun showLink() {
        val url = web?.url() ?: run { say(tr("Not on a wifi: the watch link needs one"), 1800); return }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding((20 * dp).toInt(), (12 * dp).toInt(), (20 * dp).toInt(), (8 * dp).toInt()) }
        WebWatch.qr(url, (200 * dp).toInt())?.let { bmp -> box.addView(android.widget.ImageView(this).apply { setImageBitmap(bmp) }, LinearLayout.LayoutParams((200 * dp).toInt(), (200 * dp).toInt())) }
        box.addView(TextView(this).apply { text = url; textSize = 18f; setTypeface(typeface, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER; setPadding(0, (8 * dp).toInt(), 0, 0) })
        box.addView(TextView(this).apply { text = tr("Scan or open this on any phone, tablet or TV on this wifi to watch the race live."); gravity = Gravity.CENTER; setPadding(0, (4 * dp).toInt(), 0, 0) })
        android.app.AlertDialog.Builder(this).setTitle(tr("WATCH THIS RACE")).setView(box).setPositiveButton("OK", null).show()
    }
    // ---------- LOOK: turn the phone, turn the view (watching on the screen) ----------
    private lateinit var lookBtn: TextView
    private lateinit var photoBtn: TextView
    private lateinit var pauseBtn: TextView
    // ---------- REC: the game's own screen recorder (Recorder.kt) ----------
    private lateinit var recBtn: TextView
    private val recTick = object : Runnable { override fun run() {
        if (!::recBtn.isInitialized) return
        if (RecService.running) { val s = ((System.currentTimeMillis() - RecService.startedAt) / 1000).toInt(); recBtn.text = tr("■ STOP  %d:%02d").format(s / 60, s % 60); recBtn.setTextColor(Color.rgb(255, 90, 90))
            if (!hudHidden && System.currentTimeMillis() - lastTouch > 3000) showHud(false)
            ui.postDelayed(this, 500) }
        else { recBtn.text = tr("● REC"); recBtn.setTextColor(Color.WHITE); if (hudHidden) showHud(true) }
    } }
    /** While recording, the buttons fade away after 3 s without a touch so the video shows only the race; any touch brings them back (founder, Nov 15). */
    private var lastTouch = 0L; private var hudHidden = false
    private fun showHud(on: Boolean) {
        hudHidden = !on
        // coming back is instant: a steering tap's flash cancels a running fade-in (the left arrow stayed invisible, Nov 15)
        for (v in hud) { val target = hudAlpha.getOrPut(v) { v.alpha }; v.animate().cancel(); v.scaleX = 1f; v.scaleY = 1f
            if (on) v.alpha = target else v.animate().alpha(0f).setStartDelay(0).setDuration(600).start() }
    }
    /** He films from a metre away: an audible beep when recording starts (one) and stops (two). */
    private fun recBeep(times: Int) {
        try { val tg = android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 90)
            tg.startTone(if (times == 1) android.media.ToneGenerator.TONE_PROP_BEEP else android.media.ToneGenerator.TONE_PROP_BEEP2, 400)
            ui.postDelayed({ tg.release() }, 800) } catch (_: Exception) {}
    }
    private fun toggleRec() {
        if (RecService.running) { RecService.end(this); return }
        // the microphone carries the room and the game's sound; asked once, recording still works without it (picture only)
        val prefs = getSharedPreferences("home", 0)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED && !prefs.getBoolean("askedMic", false)) {
            prefs.edit().putBoolean("askedMic", true).apply(); requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 3); return
        }
        RecService.ask(this)
    }
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(req, res, data)
        if (req != RecService.REQ) return
        if (res != Activity.RESULT_OK || data == null) { say(tr("Recording not started"), 1500); return }
        RecService.onDone = { ok -> recBeep(2); ui.post(recTick); say(if (ok) tr("Video saved · Gallery › Movies › Six Suns GP") else tr("The recording could not be saved"), 3500) }
        RecService.begin(this, res, data); lastTouch = System.currentTimeMillis()
        ui.postDelayed({ if (RecService.running) { recBeep(1); say(tr("Recording · tap STOP when done"), 1500) }; ui.post(recTick) }, 600)
    }
    private fun togglePause() {
        if (!started) return
        view.paused = !view.paused
        pauseBtn.text = if (view.paused) tr("RESUME") else tr("PAUSE")
        if (view.paused) { sounds.keepOnly(emptySet()); commentary?.hush(); music?.pause(); say(tr("PAUSED · two fingers resize the track · tap RESUME to race on"), 4000) }
        else { music?.play(); say(tr("GO!"), 900) }
        if (::diary.isInitialized) diary.line(if (view.paused) "PAUSE" else "RESUME")
    }
    private var parkIdx = -1
    private fun photoStop() {
        val ord = race.order()
        parkIdx++
        if (parkIdx >= ord.size) { parkIdx = -1; view.parkWho = -2; photoBtn.text = tr("PHOTO STOP"); say(tr("Photo stop over"), 1200); return }
        val rv = ord[parkIdx]
        view.parkWho = if (rv == null) -1 else race.rivals.indexOf(rv)
        photoBtn.text = tr("PHOTO STOP {0}/{1}", parkIdx + 1, ord.size)
        say((rv?.name?.removePrefix("★") ?: (intent.getStringExtra("host") ?: tr("The leader"))) + tr(" parks next to you. Tap again for the next ship."), 2600)
    }
    private var looking = false; private var look0: FloatArray? = null; private var view0 = floatArrayOf(0f, 0f)
    private val lookSensor = object : android.hardware.SensorEventListener {
        private val rm = FloatArray(9); private val rr = FloatArray(9); private val o = FloatArray(3)
        override fun onSensorChanged(e: android.hardware.SensorEvent) {
            android.hardware.SensorManager.getRotationMatrixFromVector(rm, e.values)
            android.hardware.SensorManager.remapCoordinateSystem(rm, android.hardware.SensorManager.AXIS_Y, android.hardware.SensorManager.AXIS_MINUS_X, rr)
            android.hardware.SensorManager.getOrientation(rr, o)
            val az = Math.toDegrees(o[0].toDouble()).toFloat(); val pt = Math.toDegrees(o[1].toDouble()).toFloat()
            val b = look0 ?: floatArrayOf(az, pt).also { look0 = it }
            var d = az - b[0]; while (d > 180) d -= 360f; while (d < -180) d += 360f
            view.yaw = view0[0] - d
            view.pitch = (view0[1] + (pt - b[1]) * 0.8f).coerceIn(15f, 85f)
        }
        override fun onAccuracyChanged(s: android.hardware.Sensor?, a: Int) {}
    }
    private fun toggleLook() {
        val sm = getSystemService(SENSOR_SERVICE) as android.hardware.SensorManager
        val sen = sm.getDefaultSensor(android.hardware.Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sm.getDefaultSensor(android.hardware.Sensor.TYPE_ROTATION_VECTOR)
        if (sen == null) { say(tr("This phone has no motion sensor for LOOK"), 1800); return }
        looking = !looking
        if (looking) {
            view.cam = RaceView.Cam.TABLE; pipLabel.text = camName(RaceView.Cam.CHASE)
            look0 = null; view0 = floatArrayOf(view.yaw, view.pitch)
            sm.registerListener(lookSensor, sen, android.hardware.SensorManager.SENSOR_DELAY_GAME)
            say(tr("Turn and tilt the phone to look around. Pinch to come closer."), 2200)
        } else sm.unregisterListener(lookSensor)
        lookBtn.alpha = if (looking) 1f else 0.7f; lookBtn.text = if (looking) tr("LOOK ●") else tr("LOOK")
    }
    private fun stopLook() { if (looking) { looking = false; (getSystemService(SENSOR_SERVICE) as android.hardware.SensorManager).unregisterListener(lookSensor) } }

    private fun startWatching() {
        if (!joined && !ar) lookBtn.visibility = View.VISIBLE
        if (!joined && ar) photoBtn.visibility = View.VISIBLE
        val l: Link.Feed = intent.getStringExtra("replay")?.let { Replay.Player(java.io.File(it)) } ?: Link.Listener(this); listener = l
        view.spectating = !joined
        val hostName = intent.getStringExtra("host") ?: tr("HOST")
        // the lag fix (Nov 23): ships fly on between the host's packets and corrections fade in; my own taps show at once
        val sm = com.metavitae.impossiblerace.engine.Smooth(); var seen: ByteArray? = null
        view.remoteApply = { dt ->
            val b = l.latest
            if (b != null && b !== seen) { seen = b; sm.beforePacket(race); val bends = race.bends; val st = Link.apply(b, race, if (joined) myId else 0, hostName); if (st >= 0) mySeat = st; sm.afterPacket(race)
                if (joined && race.bends > bends) ui.post { sounds.play("chime", 0.8f); say(tr("AROUND THE BEND!") + if (gpShared) " +${Gp.BEND_BONUS}" else "", 1700) } }
            sm.advance(race, dt)
        }
        if (joined) {
            view.guestTaps = { g ->
                if (g.left || g.right) sm.steer(race, g.left)
                if (g.up || g.down) sm.speed(race, g.up)
                guest?.let { gu -> if (g.up) gu.up++; if (g.down) gu.down++; if (g.left) gu.left++; if (g.right) gu.right++; if (g.use) gu.use++; gu.send() } }
            Nearby.use(this, this); ui.postDelayed({ Nearby.leave(this) }, 30_000); ui.post(guestTick)
        }
        started = true; view.running = true
        nightlifeStart()
        for (v in raceOnly) if (v !== timesPanel && v !== pipFrame) v.visibility = View.GONE
        say(if (intent.hasExtra("replay")) tr("SAVED RACE · it plays again at the end") else tr("LIVE · {0}", intent.getStringExtra("host") ?: tr("a race nearby")), 3000)
        ui.post(watchTick)
    }
    /** A friend's phone: say hello to the host 15 times a second (with the taps so far); show when the race starts. */
    private val guestTick = object : Runnable {
        override fun run() {
            if (isFinishing) return
            val l = listener ?: return
            if (guest == null) l.from?.let {
                // a Grand Prix race: my ship flies with my own Engine, Steering, Weapons and Shield parts (made under this Sun = 1.5x)
                val want = if (intent.hasExtra("ship")) intent.getIntExtra("ship", 0) to intent.getBooleanExtra("second", false) else PilotNames.last(this@RaceActivity)
                val sun = intent.getIntExtra("sun", 0); val lv = Gp.parts(this@RaceActivity); val ps = Gp.partSun(this@RaceActivity)
                fun fx(i: Int) = if (gpShared) 1f + Race.PART_STEP[i] * lv[i] * (if (ps[i] >= 0 && ps[i] == sun) 1.5f else 1f) else 1f
                guest = Link.Guest(this@RaceActivity, it, myId, Settings.nick(this@RaceActivity), fx(0), fx(1), fx(2), fx(3), want.first or (if (want.second) 8 else 0), if (gpShared) Link.pack(lv) else 0) }
            guest?.send()
            if (!metHost) { val h = Nearby.idAt(l.from); if (h > 0) { metHost = true; hostIsMine = Nearby.isMine(this@RaceActivity, h); Nearby.met(this@RaceActivity, h, intent.getStringExtra("host") ?: ""); Nearby.leave(this@RaceActivity) } }
            val st = l.latest?.let { Link.started(it) } ?: false
            if (!st && !hostStarted && banner.alpha < 0.1f) say(tr("You're in! Waiting for {0} to start…", intent.getStringExtra("host") ?: tr("the host")), 1500)
            if (st && !hostStarted) { hostStarted = true; sounds.play("go"); say(tr("GO!"), 1200) }
            if (race.finishTime >= 0 && !finishShown) showFinish()
            ui.postDelayed(this, 33)
        }
    }
    private val watchTick = object : Runnable {
        override fun run() {
            if (isFinishing) return
            val l = listener ?: return
            if (!joined) for (v in listOf(steerL, steerR, fireBtn, upBtn, downBtn)) v.visibility = View.GONE
            if (System.currentTimeMillis() - l.latestAt > 3000) { if (skipParty != null) skipParty?.run() else say(tr("Signal lost: the race may be over"), 1500) }   // the host went on to the podium: so do I
            // the racing phone moved on to a new race (self-flying practice): follow it onto the new track
            val m = l.latest?.let { Link.meta(it) }
            if (!joined && m != null && m.seed != intent.getLongExtra("seed", m.seed)) {
                intent.putExtra("rules", m.rules).putExtra("seed", m.seed).putExtra("sizeM", m.sizeM).putExtra("sun", m.sun).putExtra("planet", m.planet)
                    .putExtra("laps", m.laps).putExtra("rivals", m.rivals).putExtra("host", m.host)
                recreate(); return
            }
            ui.postDelayed(this, 1000)
        }
    }
    /** While you race, your race is shared on the wifi so another phone can watch it (Settings: on by default). */
    private fun startSharing() {
        if (remote || testStep != null || watching || tutorial != null || (!Settings.share(this) && !together) || sender != null) return
        val pn = (gpPlanet ?: TrackChoice.planet(this))?.let { it.sun.index * 5 + it.index } ?: -1
        linkMeta = Link.Meta(track.seed, sizeM, view.sky.sun?.index ?: 0, pn, race.raceLaps, race.rivals.size, sentName, together, gp = gpPlanet != null && together)
        if (together) { Nearby.use(this, this, hosting = true); val st = Link.Seats(race.rivals.size) { i -> race.rivals.getOrNull(i)?.who() ?: -1 }; seats = st; view.beforeStep = { r -> st.apply(r) } }
        sender = Link.Sender(this); ui.post(shareTick)
        if (together) ui.post(hostIdleTick)
        // watch by link: any browser on this wifi (iPhones, the bar's TV) can watch this race
        if (Age.watch(this)) web = WebWatch(this, track, { race }, (view.sky.planet?.let { "${it.sun.name.uppercase()} · ${it.name.uppercase()}" } ?: "SIX SUNS GP").let { "SIX SUNS GP · $it" })
        if (web?.ok == true) linkBtn.visibility = View.VISIBLE
    }
    private val shareTick = object : Runnable {
        override fun run() {
            if (isFinishing) return
            val s = sender ?: return; val m = linkMeta ?: return
            if (!started && together) seats?.let { st -> view.queueEvent { if (!started) st.sit(race) } }
            if (started || together) s.send(Link.encode(race, m.copy(started = started)), seats?.addresses() ?: emptyList())
            ui.postDelayed(this, if (together) 33 else 66)   // racing together: 30 a second (Nov 23)
        }
    }

    /** Lyra and Dex, the two commentators (not in the tests or the guided lap). */
    private var commentary: Commentary? = null
    /** Saved races: every race flown on this phone is kept (not tests, the guided lap or watching). */
    private var recorder: Replay.Recorder? = null; private var recMeta: Link.Meta? = null
    private fun startRecording() {
        if (remote || testStep != null || watching || tutorial != null || recorder != null || preview) return
        val pn = (gpPlanet ?: TrackChoice.planet(this))?.let { it.sun.index * 5 + it.index } ?: -1
        recMeta = Link.Meta(track.seed, sizeM, view.sky.sun?.index ?: 0, pn, race.raceLaps, race.rivals.size, android.os.Build.MODEL, false)
        recorder = Replay.Recorder(this); ui.post(recordTick)
    }
    private val recordTick = object : Runnable {
        override fun run() {
            if (isFinishing) return
            val rc = recorder ?: return; val m = recMeta ?: return
            if (started) rc.add(Link.encode(race, m))
            ui.postDelayed(this, 66)
        }
    }
    private fun stopRecording() { recorder?.close(); recorder = null; ui.removeCallbacks(recordTick) }
    private fun onStarted() {
        if (preview) { intent.getStringExtra("cam")?.let { c -> setCam(RaceView.Cam.valueOf(c)) }; view.autopilot = true; ui.removeCallbacks(toTheLine); ui.postDelayed(toTheLine, 8000) }
        startRecording()
        startMusic()
        nightlifeStart()
        startSharing()
        if (testStep == null && tutorial == null) {
            makeCommentary()
            val sn = view.sky.sun?.name ?: "the Suns"; val pl = view.sky.planet?.name ?: "this track"
            ui.postDelayed({ commentary?.start(race, sn, pl, lastOfGp) }, 600)
        }
        val s = testStep ?: return
        if (s.id == "T17") for (i in 1 until 6) ui.postDelayed({ if (!isFinishing) { val sn = Cosmos.SUNS[i]; measure.sunShown(sn.name); swapSun(sn) } }, i * 6000L)
        if (s.id == "T17") measure.sunShown(Cosmos.SUNS[0].name)
        s.give?.let { g -> view.queueEvent { race.held = Item.valueOf(g) } }
        if (auto) script(s.id)
        // steps that need whole laps: long laps (45 s+) don't fit the old windows, so they end as soon as
        // they pass, with up to 4 times the time as a safety net
        if (s.id in LAP_STEPS) { ui.postDelayed(endStep, s.secs * 4000L); ui.postDelayed(earlyEnd, 4000L) }
        else ui.postDelayed(endStep, s.secs * 1000L)
    }
    private val LAP_STEPS = setOf("T10", "T16", "T18", "T19")
    private val earlyEnd = object : Runnable {
        override fun run() {
            val s = testStep ?: return
            if (isFinishing || !view.running) return
            if (measure.verdict(s.id, race).first == TestPlan.Status.PASS) { ui.removeCallbacks(endStep); endStep.run() }
            else ui.postDelayed(this, 2000L)
        }
    }

    /** Put another Sun in the sky (its picture is read here, handed to the drawing thread). */
    private fun swapSun(sn: Cosmos.Sun) {
        val bmp = try { assets.open(sn.texture()).use { android.graphics.BitmapFactory.decodeStream(it) } } catch (e: Exception) { null }
        view.queueEvent { view.sky.sun = sn; view.sky.upload(bmp); view.setSunColor(sn.color) }
        say(sn.name + " (" + sn.wavelength + " Å)", 1500)
    }

    private fun newRace() {
        recordResult("started again"); recorded = false   // before the old race is replaced
        stopRecording(); music?.stop(); music = null
        view.running = false; started = false
        view.queueEvent { race = if (tutorial != null) Race(track, freshTerrain()) else makeRace(); view.race = race; finishShown = false; if (tutorial != null) { val nt = Tutorial(race); tutorial = nt; view.tutorial = nt; ui.post { lessonShown = null; finishedShown = false } } }
        diary.line("NEW RACE"); diary.save()
        startCountdown()
    }

    // ---------- every 100 ms: the floating screen follows the race ----------
    private val tick = object : Runnable {
        override fun run() {
            if (isFinishing) return
            updateHud()
            val setting = ar && view.phase != RaceView.Phase.PLACED
            setup.visibility = if (setting) View.VISIBLE else View.GONE
            cross.visibility = setup.visibility
            for (v in raceOnly) v.visibility = if (setting || (remote && !joined && v !== timesPanel && v !== pipFrame)) View.GONE else View.VISIBLE   // a spectator gets no pilot controls
            keepClear()
            testCard?.let { c -> if (cardAtTop != setting) { cardAtTop = setting
                if (setting) { c.text = testCardText(true); c.layoutParams = lp(-2, -2, Gravity.TOP or Gravity.START, l = 16, t = 16) }
                else { c.text = testCardText(false); c.layoutParams = FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = (16 * dp).toInt() } } } }
            if (setting) {
                view.lastMessage?.let { say(it, 3000); view.lastMessage = null }
                val ph = view.phase
                setBtn.text = tr("SET TRACK HERE")
                setBtn.alpha = if (ph == RaceView.Phase.SEARCHING || view.aim == null) 0.45f else 1f
                cross.setTextColor(if (view.aimOnSurface) Color.rgb(120, 255, 160) else Color.WHITE)
                setInfo.text = when {
                    view.cameraDark -> tr("The camera sees black. Lift the phone and point it at the table.")
                    view.trackingLost -> tr("Move the phone slowly so the camera can see the table.")
                    ph == RaceView.Phase.SEARCHING -> tr("Looking for the table... move the phone slowly over it.")
                    else -> (if (view.aimOnSurface) tr("Surface found. ") else if (view.instantAllowed) tr("Surface not sure yet: you can still place it. ") else "") +
                        tr("Aim the + where the middle of the track goes, tap SET TRACK HERE.\n") +
                        TrackChoice.label(view.sizeM) + tr(" track: two fingers make it bigger or smaller") + (if (view.sizeM >= 2.5f) tr(". It goes all around you.") else ".")
                }
                measure.setup(ph)
            } else if (ar && view.phase == RaceView.Phase.PLACED && !started && !countingDown) {
                measure.placed(view.boardSizeM)
                say(tr("Track set: ") + TrackChoice.describe(track, sizeM), 2500)
                startCountdown()
            }
            while (true) diary.line("ROOM " + (view.holdNotes.poll() ?: break))
            if (ar && view.trackingLost && started) { measure.lost(0.1f); if (banner.alpha < 0.1f) say(tr("Hold on: finding the table again"), 1500) }
            measure.sample(view.fps, view.trianglesLastFrame)
            tutorial?.let { updateLesson(it) }
            if (tutorial == null) pulseTestFocus()
            if (!(started && view.running)) sounds.keepOnly(emptySet())
            ui.postDelayed(this, 100)
        }
    }

    /** Rivals in this race: the home switch, or test T18; never in the guided lap or the other tests. */
    private val watching: Boolean get() = intent.getBooleanExtra("watch", false)
    private val withRivals: Boolean get() = if (testStep != null) testStep?.id in setOf("T18", "T20") else watching || together || gpPlanet != null || selfFly || Prefs.rivals(this)
    private var finishShown = false
    private lateinit var dmgRow: LinearLayout; private val dmgBars = arrayOfNulls<View>(4); private val dmgSaid = BooleanArray(4)
    private fun makeRace(): Race {
        val r = Race(track, freshTerrain())
        // the Sun this race is under (home Suns and Sun-made parts count there); tests stay neutral
        if (testStep == null) { r.raceSun = (gpPlanet?.sun ?: TrackChoice.sun(this)).index; r.climate = r.raceSun }   // and that Sun changes the whole race (Climate)
        // the Grand Prix: the parts bought in the marketplace
        if (gpPlanet != null) { val lv = Gp.parts(this); val ps = Gp.partSun(this); for (i in 0 until 5) { r.parts[i] = lv[i]; r.partSun[i] = ps[i] } }
        if (withRivals) {
            r.addRivals(5, 3, System.nanoTime() and 0xffff)
            // later Suns: harder rivals (Sun 1 kindest)
            r.rivalLevel = (if (testStep != null) 0 else gpPlanet?.sun?.index ?: TrackChoice.sunNo(this)) / 5f
            // founder 2026-12-02 "season grows": each Grand Prix race after the first, rivals sharper (race 1 as before)
            if (testStep == null && gpPlanet != null) r.season = intent.getIntExtra("gp", 0).coerceIn(0, Gp.RACES - 1) / (Gp.RACES - 1f)
            // the computer's ships show how tough they are: engine parts as the season makes them faster, weapons as harder Suns make their hits hurt more
            for (rv in r.rivals) { rv.kit[0] = Math.round(3 * r.season); rv.kit[2] = Math.round(3 * r.rivalLevel) }
            if (watching) r.watchOnly()
        }
        if (testStep == null) board(r)
        // in a Grand Prix the computer's pilots fly with the parts they bought, and their ships show them
        if (withRivals && testStep == null && gpPlanet != null) for (rv in r.rivals) { val own = Gp.rivalParts(this, Crew.placeOf(rv.who())); own.copyInto(rv.parts); own.copyInto(rv.kit) }
        return r
    }

    /** Who is just ahead (and how far, in seconds), or who is closing in from behind: a race, not a ride. */
    private fun showRivalLine(r: Race) {
        val ahead = r.neighbour(1); val behind = r.neighbour(-1)
        val gb = behind?.let { r.gapSeconds(it) } ?: Float.MAX_VALUE
        val ga = ahead?.let { r.gapSeconds(it) } ?: Float.MAX_VALUE
        val first = { n: String -> n.substringBefore(' ').uppercase() }
        when {
            behind != null && gb < 0.6f -> {
                rivalLine.put(tr("▼ {0} CLOSING · ", first(behind.name)) + String.format(Locale.US, "%.1f s", gb))
                rivalLine.setTextColor(Color.rgb(255, 120, 110))
                if (!closingShown) { closingShown = true; rivalLine.scaleX = 1.25f; rivalLine.scaleY = 1.25f; rivalLine.animate().scaleX(1f).scaleY(1f).setDuration(260).start() }
            }
            ahead != null && ga < 4f -> {
                closingShown = false
                rivalLine.put((if (ga < 0.5f) tr("▲ {0} · PASS!", first(ahead.name)) else "▲ ${first(ahead.name)} +") + (if (ga < 0.5f) "" else String.format(Locale.US, "%.1f s", ga)))
                rivalLine.setTextColor(if (ga < 0.5f) Color.rgb(120, 255, 170) else Color.rgb(230, 235, 255))
            }
            else -> { closingShown = false; rivalLine.put("") }
        }
        rivalLine.visibility = View.GONE   // folded into the strip (gap on the one ahead, red ▼ on the one closing)
    }

    /** The rivals' lock (founder, Dec 25: rivals that fight back): who aims at me, red and beeping faster as the shot comes. */
    private fun showLock(r: Race) {
        // somebody is coming down on my ship: said over any aim, red at once (a tap made in the air counts when I land)
        val over = if (watching || remote && !joined || r.out || r.raceDone()) -1 else r.overMe()
        val k = if (watching || remote && !joined || r.out || r.raceDone() || over < 0 && r.lockT < 0.04f) 0f else if (over >= 0) 1f else r.lockT
        if (k <= 0f) { if (lockShown) { lockShown = false; lockHot = false; lockChip.animate().cancel(); lockChip.animate().alpha(0f).setDuration(160).start() }; return }
        val now = android.os.SystemClock.uptimeMillis(); if (k > 0.75f) lockHot = true; val hot = lockHot   // once the shot is coming it stays red until it is over
        lockChip.put(if (over >= 0) tr("{0} IS LANDING ON YOU!", r.rivals.getOrNull(over)?.name?.removePrefix("★")?.substringBefore(' ')?.uppercase() ?: tr("A RIVAL")) else if (hot) tr("CHANGE LANE!") else tr("{0} AIMS AT YOU", r.rivals.getOrNull(r.lockBy)?.name?.removePrefix("★")?.substringBefore(' ')?.uppercase() ?: tr("A RIVAL")))
        repaint(lockChip, (if (hot) 1 else 2)) { GradientDrawable().apply { cornerRadius = 14 * dp; setColor(if (hot) Color.argb(0xE6, 215, 30, 30) else Color.argb(0xCC, 210, 110, 20)) } }
        if (!lockShown) { lockShown = true; lockChip.animate().cancel(); lockChip.scaleX = 1.3f; lockChip.scaleY = 1.3f; lockChip.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start(); buzz.touch(60, 0.8f) }
        if (now - lockBeep > (420 - 270 * k).toLong()) { lockBeep = now; sounds.play("beep", 0.35f + 0.25f * k, 1f + 0.5f * k) }
    }
    /** How loud something at `at` on the track is for me: full beside me, silent far away. */
    private fun loud(at: Float?): Float = if (at == null) 0f else (1f - kotlin.math.abs(race.dist(race.s, at)) / 1.5f).coerceIn(0f, 1f)

    private fun updateHud() {
        val r = race
        // Nightlife: I just took the lead in my own race: my screen to the TVs at once
        if (door != null && !remote && r.rivals.isNotEmpty() && !r.raceDone()) { val p = r.place(); if (p == 1 && nlPlace > 1) door?.moment(); nlPlace = p }
        if (r.rivals.isEmpty() || r.out || r.raceDone()) { if (::rivalLine.isInitialized) rivalLine.visibility = View.GONE }
        lapTime.put(Race.clock(r.lapTime()))
        if (r.damageOn() && !r.out) {
            dmgRow.visibility = View.VISIBLE
            for (i in 0 until 4) { val d = r.dmg[i]; val c = Color.rgb((80 + 175 * d).toInt(), (220 - 170 * d).toInt(), 90)
                dmgBars[i]?.let { b -> repaint(b, (d * 100).toInt()) { GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(c, c, Color.argb(0x33, 255, 255, 255))).apply { cornerRadius = 2 * dp; setGradientCenter(0.5f, 1f - d) } } } }
        } else if (::dmgRow.isInitialized) dmgRow.visibility = View.GONE
        if (r.out && r.rivals.isNotEmpty()) {
            val sp = view.spectated(r)
            bestTime.put(if (watching) tr("WATCHING") else tr("OUT · SPECTATING"))
            gap.put(sp?.let { s -> "${s.name.substringBefore(' ')} P${r.order().indexOf(s) + 1}" } ?: tr("RACE OVER"))
            gap.setTextColor(Color.rgb(200, 210, 255))
            showStandings(r)
            if (r.allDone() && !finishShown) ui.post { showFinish() }
        } else if (r.rivals.isNotEmpty()) {
            val lap = (r.lapsDone + 1).coerceAtMost(r.raceLaps)
            bestTime.put(if (r.raceDone()) tr("FINISHED") else tr("LAP {0}/{1}", lap, r.raceLaps))
            val p = r.place()
            gap.put(""); gap.visibility = View.GONE   // the strip shows the places
            gap.setTextColor(if (p == 1) Color.rgb(120, 255, 170) else if (p <= 3) Color.rgb(255, 230, 140) else Color.rgb(255, 150, 130))
            showRivalLine(r)
            showStandings(r)
        } else bestTime.put(r.best?.let { tr("LAP {0} · BEST {1}", r.lapsDone + 1, Race.clock(it.time)) } ?: tr("LAP 1"))
        val g = r.gapToGhost()
        if (r.rivals.isEmpty() || r.out) gap.visibility = View.VISIBLE
        if (g.isNaN()) { if (r.rivals.isEmpty()) gap.put("") } else {
            gap.put((if (g <= 0) tr("AHEAD ") else tr("BEHIND +")) + String.format(Locale.US, "%.1f s", kotlin.math.abs(g) / Race.PACE))
            gap.setTextColor(if (g <= 0) Color.rgb(120, 255, 170) else Color.rgb(255, 120, 120))
        }
        commentary?.approach(r)
        val lvl = r.speedLevel()
        // a Moon pass is announced from further away (it is the most dangerous piece)
        if (moonSlowUntil > 0 && System.currentTimeMillis() > moonSlowUntil) { view.slowMo = 1f; moonSlowUntil = 0 }
        val moonAhead = if (r.falling == 0) r.rampAhead(Physics.MOON_CLEAN * 1.4f)?.takeIf { it[2] > 0.5f } else null
        if (moonAhead == null) moonWarned = false
        val ramp = moonAhead ?: if (r.falling == 0) r.rampAhead(Physics.RAMP_ASK * 1.75f) else null   // the sign comes sooner since the ships fly faster
        if (ramp != null) {
            val need = ramp[1].toInt(); val on = lvl == need || need >= 3 && lvl > need; val moon = ramp[2] > 0.5f
            rampChip.put(if (moon) (if (need >= 3) tr("MOON · FULL SPEED") else tr("MOON · STEP {0}", need)) + if (lvl >= need && need >= 3 || on) "  ✓" else if (lvl < need) "  ▲" else "  ▼"
                else tr("RAMP · STEP {0}", need) + if (on) "  ✓" else if (lvl < need) "  ▲" else "  ▼")
            repaint(rampChip, (if (on) 1 else if (moon) 2 else 3)) { GradientDrawable().apply { cornerRadius = 14 * dp; setColor(if (on) Color.argb(0xCC, 30, 170, 90) else if (moon) Color.argb(0xDD, 200, 40, 40) else Color.argb(0xCC, 210, 130, 20)) } }
            if (moon && !r.raceDone()) moonWarning(need, ramp[0])
            val sign = moon || tutorial != null
            if (sign != signShown) { signShown = sign; if (sign) gustIn(rampChip) else gustOut(rampChip) }
            if (r.raceDone()) { } else if (!rampShown) { rampShown = true; commentary?.warnRamp(need, moon, lvl) }
            else commentary?.rampStep(need, moon, lvl)
        } else if (rampShown) { rampShown = false; if (signShown) { signShown = false; gustOut(rampChip) } }
        showLock(r)
        for (i in 0 until 4) {
            val on = i < lvl
            val c = if (i == 3) Palette.item(Item.WARP) else Palette.player
            repaint(stepBars[i], (if (on) 1 else 0)) { GradientDrawable().apply { cornerRadius = 3 * dp; setColor(if (on) Palette.argb(c, 1f) else Color.argb(if (i == 3) 0x22 else 0x44, 255, 255, 255)) } }
        }
        stepLabel.put(if (lvl == 4) tr("WARP") else tr("STEP {0}", lvl))
        val h = r.held
        fireLabel.put(h?.let { tr(it.label) } ?: tr("empty"))
        repaint(fireBtn, (h?.ordinal ?: -1)) { GradientDrawable().apply { cornerRadius = 32 * dp; setColor(if (h != null) Palette.argb(Palette.item(h), 0.55f) else Color.argb(0x55, 6, 8, 20)); setStroke((2 * dp).toInt(), if (h != null) Palette.argb(Palette.item(h)) else Color.argb(0x40, 255, 255, 255)) } }
    }

    // ---------- race events: sound, colour, and vibration on the screen (never in the room) ----------
    private fun scColor(): FloatArray = view.sky.sun?.color ?: floatArrayOf(1f, 0.8f, 0.3f)
    private val buzz by lazy { Buzz(this, ar) }
    /** What just happened, in words: only in the guided lap. In a race the only words are the Moon's speed (founder, Dec 24: "No more messages"). */
    private fun hint(msg: String, ms: Long = 2200) { if (tutorial != null) say(msg, ms) }
    private fun onRaceEvents(evs: List<Race.Event>) {
        for (e in evs) {
            diary.line(e.toString()); measure.event(e, race)
            commentary?.event(e, race)
            // the lap of honour is only a show: no bumps, skids or pickups to hear or feel
            if (clearShow && e.type != "FINISH" && e.type != "RIVAL_OUT") continue
            if (!watching && !selfFly && testStep == null) buzz.event(e.type)
            when (e.type) {
                "STEP" -> when {
                    e.detail.startsWith("up") -> { sounds.play("pickup", 0.6f, 0.8f + 0.15f * race.speedStep); flash(Palette.player, 0.6f) }
                    e.detail.startsWith("down") -> { sounds.play("lose", 0.5f, 1.4f); flash(floatArrayOf(0.4f, 0.6f, 1f), 0.6f) }
                    else -> { sounds.play("fizzle", 0.6f); hint(if (e.detail.startsWith("top")) tr("Step 3 is the top. Only a Warp goes faster.") else tr("Step 1 is the slowest"), 1600) }
                }
                "PICKUP" -> { val k = Item.valueOf(e.detail); sounds.play("pickup"); flash(Palette.item(k)); hint(tr("Got: ") + tr(k.label) + (if (k.ammo) tr(" — tap FIRE") else tr(" — tap FIRE to use")), 1800) }
                "FIRE" -> { val k = Item.valueOf(e.detail); sounds.play(if (k == Item.ROCKET) "rocket" else "shot"); flash(Palette.item(k), 0.7f) }
                "EMPTY" -> { sounds.play("fizzle"); flash(floatArrayOf(0.5f, 0.5f, 0.5f), 0.5f); hint(tr("Nothing to fire"), 1200) }
                "USE" -> { val k = Item.valueOf(e.detail); if (k == Item.WARP) { sounds.play("boom", 0.9f); sounds.play("jump", 0.5f) } else sounds.play("power"); flash(Palette.item(k)); if (k == Item.WARP) hint(tr("WARP!"), 1200); if (k == Item.SLOW_GHOST && race.slowTimeT > 0) hint(tr("Slow time: the rivals crawl!"), 1600) }
                "WARP_END" -> { sounds.play("lose", 0.5f, 1.2f); flash(Palette.item(Item.WARP), 0.5f); hint(tr("Back to step {0}", race.speedStep), 1200) }
                "HIT" -> { sounds.play("hit"); flash(Palette.item(Item.valueOf(e.detail))); hint(when (e.detail) { "SLICK" -> tr("Slick! No steering for a moment"); "ICE" -> tr("Ice! You slid a lane"); "GLUE" -> tr("Glue! Slowed down"); else -> tr("Meteorite! Knocked a lane") }, 1600) }
                "SPIN" -> { sounds.play("spin"); flash(floatArrayOf(1f, 0.2f, 0.1f)); hint(if (e.detail == "corner") tr("Too fast for that corner! Brake before turns") else if (e.detail == "stomp") tr("Somebody landed on you!") else tr("Rocket hit!"), 1800) }
                "SKID" -> { sounds.play("skid", 0.7f); flash(floatArrayOf(1f, 0.5f, 0.1f), 0.5f); hint(tr("Too fast! Tap ▼"), 900) }
                "SHIELD" -> { sounds.play("shield"); flash(Palette.item(Item.SHIELD)); hint(when (e.detail) { "WIND" -> tr("Shield held against the wind"); "TWINS" -> tr("Shield held against the pull"); else -> tr("Shield took the hit") }, 1400) }
                "GRIP_SAVED" -> { sounds.play("shield", 0.6f, 1.3f); flash(Palette.item(Item.GRIP)) }
                "HIT_GHOST" -> { sounds.play("win", 0.7f, 1.4f); flash(Palette.ghost); hint(tr("Ghost hit! It lost 1.2 s"), 1600) }
                "GHOST_FIRE" -> sounds.play("shot", 0.4f, 0.7f)
                "FIZZLE" -> sounds.play("fizzle", 0.5f)
                "BLAST" -> loud(race.blasts.lastOrNull()?.get(0)).let { if (it > 0.05f) sounds.play("boom", 0.55f * it, 1.15f) }
                "BEND" -> { sounds.play("chime", 0.8f); say(tr("AROUND THE BEND!") + if (gpPlanet != null) " +${Gp.BEND_BONUS}" else "", 1700) }
                "STOMP" -> { sounds.play("boom", 0.7f, 1.2f); sounds.play("sling", 0.7f, 1.3f); flash(floatArrayOf(0.4f, 1f, 0.5f), 0.6f); say(tr("LANDED ON {0}!", e.detail.removePrefix("★").substringBefore(' ').uppercase()), 1500) }
                "STOMPED" -> { sounds.play("boom", 0.8f, 0.8f); say(tr("{0} LANDED ON YOU!", e.detail.removePrefix("★").substringBefore(' ').uppercase()), 1500) }
                "GRUDGE" -> say(tr("{0} WANTS REVENGE!", e.detail.substringBefore(' ').uppercase()), 1500)
                "CLEAR" -> loud(race.pops.lastOrNull()?.get(0)).let { if (it > 0.05f) sounds.play("hit", 0.5f * it, 1.5f) }   // a peril shot off the road
                "BREAK" -> loud(race.breaks.lastOrNull()?.get(0)).let { if (it > 0.05f) sounds.play("hit", 0.6f * it, 0.7f) }   // a thrown rock breaks apart
                "BUMP" -> sounds.play("hit", 0.4f, 1.5f)   // my thrown rock bounces off a rail
                "JUMP" -> sounds.play("jump"); "HOP" -> sounds.play("jump", 0.35f, 1.4f)
                "MOON" -> { sounds.play("jump"); sounds.play("swish", 0.7f, 0.6f) }
                "CRASH" -> { sounds.play("boom", 0.9f, 0.5f); flash(floatArrayOf(1f, 0.5f, 0.3f), 0.6f) }
                "LANE" -> { sounds.play("swish", 0.55f, if (e.detail == "left") 0.9f else 1.1f); sounds.play("beep", 0.15f, if (e.detail == "left") 0.85f else 1.05f) }
                "BOOST" -> { sounds.play("sling", 0.7f, 1.2f); flash(Palette.player, 0.4f) }
                "RAIL" -> { sounds.play("hit", 0.45f, 0.7f); arrow(lastSteerSide, Color.rgb(255, 90, 90)); hint(tr("Outer lane: steer the other way"), 900) }
                "SLIPPING" -> { sounds.play("skid", 0.5f, 1.3f); arrow(lastSteerSide, Color.rgb(200, 120, 255)); hint(tr("Slick! No steering for a moment"), 900) }
                "LOST" -> sounds.play("fizzle", 0.35f, 1.4f)
                "FALL" -> if (e.detail.startsWith("moon")) { sounds.play("lose"); sounds.play("boom", 0.6f, 0.6f); flash(floatArrayOf(1f, 0.35f, 0.2f)); val need = track.segmentAt(race.s).need
                    say(if (e.detail == "moon_in") tr("Too slow for the Moon! It needs full speed") else tr("Too fast: you flew off into space! It needs STEP {0}", need), 2600) } else { sounds.play("lose"); flash(floatArrayOf(1f, 0.6f, 0.1f)); val need = track.segmentAt(race.s).need
                    hint(if (e.detail == "short") tr("Too slow for the ramp! It needs step {0}", need) else tr("Too fast for the ramp! It needs step {0}", need), 2200) }
                "BACK" -> { sounds.play("portal", 0.6f, 1.3f); flash(Palette.player, 0.5f) }
                "LAND" -> { sounds.play("hit", if (e.detail == "hill") 0.15f else 0.4f, 1.6f); if (e.detail == "moon") { sounds.play("win", 0.6f, 1.2f); hint(tr("Orbit made! Moon pass done"), 1300); if (auto && testStep?.id == "T19") view.queueEvent { race.autoMissMoon = true } }; if (auto && testStep?.id == "T14") view.queueEvent { race.autoMissRamp = true } }
                "LAP" -> if (race.finishTime >= 0f && race.lapsDone > race.raceLaps && race.raceLaps > 0) { } else if (race.rivals.isNotEmpty()) {
                    sounds.play("portal")
                    val left = race.raceLaps - race.lapsDone
                    if (left >= 1 && race.finishTime < 0 && race.rivals.none { it.finished() })   // once somebody won, the winner's name stays
                        view.driveIn.say(if (left == 1) tr("LAST LAP!") else tr("LAP {0}/{1}", race.lapsDone + 1, race.raceLaps), "P${race.place()}", if (left == 1) floatArrayOf(1f, 0.8f, 0.3f) else floatArrayOf(0.5f, 0.8f, 1f))
                    if (left == 1) { view.gate.flags = true; view.gate.colour = floatArrayOf(1f, 0.8f, 0.3f); view.gate.wild = 0.5f; view.driveIn.cheer(0.8f, 9f); sounds.play("horns", 0.45f) }
                    if (left == 1) { sounds.play("lap"); hint(tr("Final lap! You're P{0}", race.place()), 2200) }
                    else if (left > 1) hint(tr("Lap {0} of {1} · P{2}", race.lapsDone + 1, race.raceLaps, race.place()), 1800)
                } else {
                    sounds.play("portal")
                    when {
                        e.detail.startsWith("first") -> { sounds.play("lap"); hint(tr("Lap {0} s. Now race your ghost!", Race.clock(race.lastLapTime)), 3000) }
                        e.detail.startsWith("beat") -> { sounds.play("win"); flash(floatArrayOf(0.4f, 1f, 0.6f)); hint(tr("You beat the ghost! {0} s", Race.clock(race.lastLapTime)), 3000) }
                        else -> { sounds.play("lose"); flash(floatArrayOf(1f, 0.4f, 0.4f), 0.6f); hint(tr("The ghost won. {0} s", Race.clock(race.lastLapTime)), 3000) }
                    }
                    diary.save()
                }
                "BEST" -> if (race.rivals.isEmpty()) hint(tr("New best lap: {0} s — that's the new ghost", e.detail), 3000)
                // the rivals
                "PASS" -> { sounds.play("swish", 0.6f, 1.2f); sounds.play("beep", 0.2f, 1.3f); hint(if (e.detail == "1") tr("P1! You lead!") else tr("Up to P{0}!", e.detail), 1100) }
                "PASSED" -> { sounds.play("swish", 0.5f, 0.8f); hint(tr("Overtaken: P{0}", e.detail), 1000) }
                "BLOCKED" -> { sounds.play("hit", 0.35f, 0.8f); hint(tr("{0} is in your lane: go round", e.detail), 1100) }
                "HIT_RIVAL" -> { sounds.play("boom", 0.7f); flash(floatArrayOf(1f, 0.8f, 0.3f), 0.5f); hint(tr("Hit {0}!", e.detail), 1100) }
                "RIVAL_FIRE" -> loud(race.things.lastOrNull()?.s).let { if (it > 0.05f) sounds.play(if (e.detail == "ROCKET") "rocket" else "shot", 0.35f * it, 0.85f) }
                "RIVAL_FALL" -> hint(tr("{0} came off!", e.detail), 1100)
                "FINISH" -> showFinish()
                "DAMAGE" -> { val part = Race.PARTS.indexOf(e.detail.substringBefore(' ')); val pc = e.detail.substringAfter(' ').toIntOrNull() ?: 0
                    sounds.play("hit", 0.35f, 0.7f)
                    if (part >= 0 && pc >= 50 && !dmgSaid[part]) { dmgSaid[part] = true; hint(when (part) { 0 -> tr("Engine damaged: lower top speed"); 1 -> tr("Steering damaged: slower lane changes"); 2 -> tr("Weapons damaged: shorter shots"); else -> tr("Shield damaged: it lasts less") } + tr(" · the start line repairs"), 1800) } }
                "REPAIR" -> { sounds.play("power", 0.5f, 1.2f); hint(tr("Repair strip: every part mended a little"), 1300); for (i in 0 until 4) dmgSaid[i] = false }
                "OUT" -> { sounds.play("lose"); sounds.play("boom", 0.9f, 0.5f); flash(floatArrayOf(1f, 0.3f, 0.2f))
                    if (view.cam == RaceView.Cam.TABLE) switchView()
                    if (!watching) say(tr("ELIMINATED: too much damage. You're spectating now: tap the screen to switch ships"), 3500) }
                "RIVAL_OUT" -> { sounds.play("boom", 0.8f); val who = e.detail.substringBefore('|'); hint(if (e.detail.endsWith("|you")) tr("You knocked {0} out!", who) else tr("{0} is out!", who), 1600) }
                // the planet's twists
                "PULLED" -> { sounds.play("swish", 0.6f, 0.7f); flash(scColor(), 0.4f); hint(if (e.detail == "rail") tr("Pulled into the rail!") else tr("Pulled {0}: steer back", onScreen(e.detail)), 1000) }
                "GUST" -> { sounds.play("gust", 0.8f); flash(floatArrayOf(0.85f, 0.93f, 1f), 0.5f); hint(tr("Gust! Pushed {0}", if (e.detail == "rail") tr("into the rail") else onScreen(e.detail)), 1100) }
                "HEAT" -> { sounds.play("heat", 0.9f); flash(floatArrayOf(1f, 0.55f, 0.15f), 0.8f); hint(tr("Heat burst! Watch the glowing lane"), 1400) }
                "SLING" -> { sounds.play("sling", 0.9f); flash(scColor(), 0.7f); hint(tr("Ring boost!"), 900) }
                "RING_ROAD" -> { sounds.play("sling", 0.9f); flash(scColor(), 0.5f); hint(tr("The ring carries you!"), 1100) }
                "RING_SLOW" -> { sounds.play("fizzle", 0.4f, 1.2f); hint(tr("Rings need step 2 or 3"), 1200) }
                "GLUE_ZONE" -> { sounds.play("gloop", 0.7f); hint(tr("Glue pool: change lane"), 1000) }
                "ICE_ZONE" -> { sounds.play("chime", 0.6f); hint(tr("Ice: brake early"), 900) }
                "ECLIPSE_SOON" -> { sounds.play("eclipse", 0.7f, 1.2f); hint(tr("Eclipse coming: follow the rails"), 2400) }
                "ECLIPSE" -> sounds.play("eclipse", 0.8f, 0.8f)
                "ECLIPSE_END" -> { sounds.play("power", 0.5f); hint(tr("Light again"), 1000) }
                // the Sun over the whole race (Climate)
                "WIND_SOON" -> { sounds.play("gust", 0.35f, 1.3f); }
                "WIND" -> { sounds.play("gust", 0.9f, 0.9f); flash(floatArrayOf(0.85f, 0.93f, 1f), 0.5f); hint(if (e.detail == "rail") tr("Blown into the rail!") else tr("Wind! Blown {0}", onScreen(e.detail)), 1100) }
                "TAILWIND" -> { sounds.play("gust", 0.4f, 1.4f) }
                "HEADWIND" -> { sounds.play("gust", 0.4f, 0.7f) }
                "TWINS_SOON" -> { sounds.play("swish", 0.35f, 1.3f); }
                "TWINS" -> { sounds.play("swish", 0.8f, 0.6f); flash(scColor(), 0.5f); hint(if (e.detail == "rail") tr("Pulled into the rail!") else tr("Pulled {0}: steer back", onScreen(e.detail)), 1000) }
                "HOT" -> { sounds.play("heat", 0.5f, 1.4f); flash(floatArrayOf(1f, 0.45f, 0.1f), 0.5f); hint(tr("Engine hot! Tap ▼ to cool it"), 1800) }
                "OVERHEAT" -> { sounds.play("heat", 1f); sounds.play("lose", 0.7f); flash(floatArrayOf(1f, 0.25f, 0.05f)); hint(tr("OVERHEATED! Slow for a moment"), 1800) }
                "COOLED" -> { sounds.play("chime", 0.6f); hint(tr("Engine cool: push!"), 1100) }
                "ENGINE_BACK" -> { sounds.play("power", 0.6f); hint(tr("Engine back"), 900) }
            }
        }
    }

    // ---------- the guided lap ----------
    private fun buildLessonCard() {
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; background = glass(18f, 0xCC)
            setPadding((18 * dp).toInt(), (10 * dp).toInt(), (18 * dp).toInt(), (12 * dp).toInt()); alpha = 0f }
        lessonNo = text(11f, Color.argb(0xBB, 255, 255, 255), true).apply { letterSpacing = 0.12f }
        lessonText = text(15f, Color.WHITE, true).apply { gravity = Gravity.CENTER; maxWidth = (360 * dp).toInt() }
        card.addView(lessonNo, LinearLayout.LayoutParams(-2, -2)); card.addView(space(4)); card.addView(lessonText, LinearLayout.LayoutParams(-2, -2))
        (window.decorView as ViewGroup).findViewById<FrameLayout>(android.R.id.content).addView(card, lp(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, bt = 16))
        lessonCard = card
    }

    /** Every 100 ms: show the lesson, pulse the control it is about, say "Nice!", and the end card. */
    private fun updateLesson(tu: Tutorial) {
        val l = tu.current()
        val card = lessonCard ?: return
        if (l?.id != lessonShown) {
            lessonShown = l?.id
            if (l != null) {
                lessonNo?.text = tr("GUIDED LAP · LESSON {0} OF {1}", tu.lessons.indexOf(l) + 1, tu.lessons.size)
                lessonText?.text = tr(l.text)
                card.translationY = 10 * dp; card.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(DecelerateInterpolator()).start()
                sounds.play("power", 0.5f, 1.2f)
            } else card.animate().alpha(0f).setDuration(200).start()
        }
        if (tu.flashSerial != flashSeen) { flashSeen = tu.flashSerial; tu.flash?.let { f -> say(tr(f), 1400); if (f.startsWith("\u2713")) { sounds.play("win", 0.5f, 1.3f); flash(floatArrayOf(0.4f, 1f, 0.6f), 0.6f) } } }
        // the control the lesson is about breathes
        val k = 1f + 0.14f * kotlin.math.sin(System.currentTimeMillis() / 160.0).toFloat()
        val p = l?.point ?: Tutorial.Point.NONE
        for ((v, on) in listOf(steerL to (p == Tutorial.Point.STEER), steerR to (p == Tutorial.Point.STEER), upBtn to (p == Tutorial.Point.UP), downBtn to (p == Tutorial.Point.DOWN), fireBtn to (p == Tutorial.Point.FIRE))) {
            v.scaleX = if (on) k else 1f; v.scaleY = v.scaleX
            if (v === steerL || v === steerR) v.setTextColor(if (on) Color.WHITE else Color.argb(0x70, 255, 255, 255))
        }
        if (tu.finished && !finishedShown) {
            finishedShown = true; Prefs.setTutorialDone(this)
            ui.postDelayed({
                if (isFinishing) return@postDelayed
                view.running = false; card.animate().alpha(0f).setDuration(200).start()
                if (testStep != null) return@postDelayed
                Look.confirm(this, tr("Guided lap done!"), tr("You know every piece now: steering, speed steps, rockets, tight turns, slick, ramps, Warp, Shield, spirals and the portal. Fly it again any time: Home, PRACTICE, GUIDED LAP."), tr("RACE NOW")) {
                    startActivity(Intent(this, RaceActivity::class.java)); finish()
                }
            }, 1800)
        }
    }

    // ---------- how-to card (opens once, reopen with ?) ----------
    private fun showHowTo() {
        if (howTo != null) return
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = glass(20f, 0xDD); setPadding((24 * dp).toInt(), (20 * dp).toInt(), (24 * dp).toInt(), (20 * dp).toInt()) }
        card.addView(text(20f, bold = true).apply { text = tr("How to race") }, LinearLayout.LayoutParams(-2, -2))
        card.addView(space(12))
        val lines = listOf(
            "1  " + (if (ar) tr("Pick the size on the home screen. Aim the + where the middle of the track goes and tap SET TRACK HERE. Big tracks go all around you.") else tr("No camera on this phone: you stand next to the track. Two fingers turn the view and pinch closer.")),
            tr("2  Tap the LEFT or RIGHT half of the screen to change lane. Slow down (▼) before tight corners or you spin out."),
            tr("3  Ramps: just fly, you always land. Moons: be at full speed (step 3) before the launch."),
            tr("4  The small window (top left) shows the next view: tap it to go there. Track view, then CHASE just behind your ship, then 1ST PERSON from its nose."))
        for (l in lines) { card.addView(text(14f).apply { text = l; maxWidth = (440 * dp).toInt() }, LinearLayout.LayoutParams(-2, -2)); card.addView(space(8)) }
        card.addView(space(6))
        val ok = text(15f, bold = true).apply { text = tr("Got it"); gravity = Gravity.CENTER; background = GradientDrawable().apply { setColor(Palette.argb(Palette.player, 0.85f)); cornerRadius = 22 * dp }; setPadding(0, (12 * dp).toInt(), 0, (12 * dp).toInt()) }
        ok.setOnClickListener { Prefs.setSeenHowTo(this); (card.parent as? ViewGroup)?.removeView(card); howTo = null; if (waitsForCard) { waitsForCard = false; startCountdown() } }
        card.addView(ok, LinearLayout.LayoutParams(-1, -2))
        (window.decorView as ViewGroup).findViewById<FrameLayout>(android.R.id.content).addView(card, lp(-2, -2, Gravity.CENTER))
        howTo = card
        card.alpha = 0f; card.scaleX = 0.96f; card.scaleY = 0.96f
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
    }

    // ---------- one test step ----------
    /** The button the test step is about breathes, as in the guided lap, so the step says itself. */
    private fun pulseTestFocus() {
        val f = testStep?.focus ?: return
        val on = started && view.running
        val k = if (on) 1f + 0.16f * kotlin.math.sin(System.currentTimeMillis() / 160.0).toFloat() else 1f
        val views = when (f) { "UPDOWN" -> listOf(upBtn, downBtn); "STEER" -> listOf(steerL, steerR); "FIRE" -> listOf(fireBtn); "VIEW" -> listOf(pipFrame); else -> emptyList() }
        for (v in views) { v.scaleX = k; v.scaleY = k
            if (v === steerL || v === steerR) v.setTextColor(if (on) Color.WHITE else Color.argb(0x70, 255, 255, 255)) }
    }

    /** The whole step while setting up; one short line while racing (so it does not hide the track). */
    private fun testCardText(full: Boolean): String {
        val s = testStep ?: return ""
        return if (full) "${s.id}  ${s.title}\n" + s.todo.mapIndexed { i, t -> "${i + 1}. $t" }.joinToString("\n")
        else "${s.id} ${s.title}: " + s.todo.joinToString(" ")
    }

    private fun showTestCard(s: TestPlan.Step) {
        val c = text(13f).apply {
            text = "${s.id}  ${s.title}\n" + s.todo.mapIndexed { i, t -> "${i + 1}. $t" }.joinToString("\n")
            background = glass(14f, 0xAA); setPadding((14 * dp).toInt(), (10 * dp).toInt(), (14 * dp).toInt(), (10 * dp).toInt())
        }
        (window.decorView as ViewGroup).findViewById<FrameLayout>(android.R.id.content).addView(c, lp(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, bt = 16))
        testCard = c
    }

    private val endStep = Runnable {
        val s = testStep ?: return@Runnable
        view.running = false
        sounds.play("beep"); ui.postDelayed({ sounds.play("beep") }, 300)
        val tu = tutorial
        val (st, line) = if (s.id == "T15") ((if (tu != null && tu.finished && tu.doneCount() == tu.lessons.size) TestPlan.Status.PASS else TestPlan.Status.FAIL) to
            (if (tu == null) "no guided lap" else "lessons ${tu.doneCount()} of ${tu.lessons.size}, tried again ${tu.retries} times, finished ${tu.finished}"))
            else { measure.sunsLoaded = view.sky.loaded; measure.rightWay = view.steerRightWay; measure.wrongWay = view.steerWrongWay; measure.wrongNotes = view.steerNotes.joinToString(" | "); measure.skippedChecks = view.steerSkipped; measure.verdict(s.id, race) }
        finishTest(st, line)
    }

    private fun finishTest(st: TestPlan.Status, line: String) {
        val s = testStep ?: return
        TestPlan.save(this, s.id, st, line)
        val d = Diary(this, "tests/" + TestPlan.run(this), s.id + "_result")
        d.line("${s.id} ${s.title}: ${st.name}"); d.line(line); d.line("phone: ${android.os.Build.MODEL}, ${if (ar) "AR" else "space view"}, auto=$auto, app ${BuildConfig.VERSION_NAME}")
        d.line(""); d.line(measure.dump()); d.save()
        val sum = Diary(this, "tests/" + TestPlan.run(this), "SUMMARY"); sum.line(TestPlan.summary(this)); sum.save()
        if (::diary.isInitialized) diary.save()
        ui.postDelayed({ finish() }, 900)
    }

    /** What the ship does by itself in an automatic (adb) test run: the same taps a person would make. */
    private fun script(id: String) {
        fun at(sec: Float, f: () -> Unit) = ui.postDelayed({ if (!isFinishing) f() }, (sec * 1000).toLong())
        when (id) {
            "T4" -> { for (i in 0 until 4) at(1f + i, { view.tapUp = true }); for (i in 0 until 4) at(6f + i, { view.tapDown = true }) }
            "T5" -> for (st in 0 until 3) { val b = 1f + st * 7f; at(b, { steer(-1) }); at(b + 1.5f, { steer(1) }); at(b + 3f, { steer(-1) }); at(b + 4.5f, { steer(1) }); at(b + 6f, { view.tapUp = true }) }
            "T6" -> { at(1f, { view.tapUp = true }); at(2.5f, { view.tapUse = true }) }
            "T7" -> { at(0.6f, { view.tapUse = true }); at(1.1f, { view.tapUse = true }); at(1.6f, { steer(-1) }) }
            "T8" -> at(1f, { view.tapUse = true })
            "T20" -> { at(4f, { view.queueEvent { race.eliminateForTest() } }); at(9f, { steer(-1) }); at(14f, { steer(1) }) }
            "T13" -> { at(2f, { switchView() }); at(4f, { steer(-1) }); at(6f, { steer(1) }); at(10f, { switchView() }); at(14f, { switchView() }); at(19f, { steer(-1) }) }
        }
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        if (code == 3) { RecService.ask(this); return }
        if (code == 2) {
            if (res.firstOrNull() == PackageManager.PERMISSION_GRANTED) recreate()
            else finishTest(TestPlan.Status.SKIPPED, "camera not allowed (the person said no)")
        }
    }

    /** Races fill the whole screen: the phone's own button bar hides (swipe from the edge brings it back for a moment). */
    private fun fullScreen() {
        if (android.os.Build.VERSION.SDK_INT >= 30) window.insetsController?.let { it.hide(android.view.WindowInsets.Type.systemBars()); it.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
        else @Suppress("DEPRECATION") { window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN) }
    }
    override fun onWindowFocusChanged(has: Boolean) { super.onWindowFocusChanged(has); if (has) fullScreen() }

    override fun onResume() {
        super.onResume()
        fullScreen()
        if (!::view.isInitialized) return
        if (started && !view.paused) music?.play()
        try { view.resumeAr() } catch (e: Throwable) { say(tr("The camera could not start: ") + e.javaClass.simpleName, 5000) }
    }

    override fun onPause() {
        super.onPause()
        if (!::view.isInitialized) return
        if (isFinishing) recordResult("left the race")
        if (isFinishing) door?.stopOffer()
        music?.pause(); view.pauseAr(); sounds.keepOnly(emptySet()); diary.save(); stopLook()
    }

    override fun onDestroy() {
        super.onDestroy(); Nearby.leave(this)
        if (RecService.running && isFinishing) RecService.end(this)
        if (door != null) ForNightlife.close()   // the podium (above this screen) has always ended by now
        stopRecording(); listener?.stop(); sender?.close(); web?.stop(); seats?.stop(); guest?.close()
        commentary?.stop(); music?.stop()
        ui.removeCallbacksAndMessages(null)
        if (::view.isInitialized) { view.closeAr(); sounds.release() }
    }
}

/** Measures a test step: everything is counted by the app, not judged by eye. */
class Measure {
    /** On-screen steering check (from the race view): taps that moved the ship toward the tapped side, and away. */
    var rightWay = 0; var wrongWay = 0; var wrongNotes = ""; var skippedChecks = 0
    var spectateSwitches = 0; private var outSeen = 0; private var rivalFinishes = 0; private var rivalOuts = 0
    private var moonLaunches = 0; private var moonLands = 0; private var moonFails = 0; private var moonCrashes = 0
    private var rivalPasses = 0; private var rivalPassedBy = 0; private var rivalBlocks = 0; private var rivalFires = 0; private var rivalHitsMade = 0; private var finishPlace = 0
    private var t0 = 0L
    val events = ArrayList<String>()
    var flashes = 0
    private val fpsList = ArrayList<Float>(); private var tri = 0
    private var lostS = 0f
    private var tableFoundS = -1f; private var placedS = -1f; private var boardM = 0f; private var setupT0 = 0L
    private val steersAt = IntArray(5)
    private var lanes = 0; private var rails = 0; private var slips = 0; private var lostSteer = 0
    private var falls = 0; private var lands = 0; private var backs = 0
    private var maxStep = 0; private var minStep = 9; private var top = 0; private var bottom = 0
    private var peak = 0f; private var peakLevel = 0; private var afterWarp = -1f; private var chosenAtWarp = 0
    private var shotStart = Float.NaN; private var bumps = 0; private var stopAt = Float.NaN; private var empty = 0; private var shots = 0
    private var rocketFired = false; private var fizzles = 0
    private var jumps = 0; private var laps = 0; private var lapTimes = ArrayList<String>(); private var ghostHits = 0; private var ghostFires = 0; private var spins = 0
    private var bestGap = Float.NaN

    private var pulled = 0; private var glues = 0; private var gusts = 0; private var heats = 0; private var slings = 0; private var ices = 0; private var eclipses = 0
    private val suns = ArrayList<String>(); private val fpsBySun = HashMap<String, ArrayList<Float>>(); private var sunNow = ""
    var sunsLoaded = 0
    fun sunShown(n: String) { suns.add(n); sunNow = n }
    fun start() { t0 = System.currentTimeMillis() }
    private fun now() = (System.currentTimeMillis() - t0) / 1000f

    fun setup(p: RaceView.Phase) {
        if (setupT0 == 0L) setupT0 = System.currentTimeMillis()
        if (p != RaceView.Phase.SEARCHING && tableFoundS < 0) tableFoundS = (System.currentTimeMillis() - setupT0) / 1000f
    }
    fun placed(m: Float) { if (placedS < 0) { placedS = if (setupT0 == 0L) 0f else (System.currentTimeMillis() - setupT0) / 1000f; boardM = m } }
    fun lost(s: Float) { lostS += s }
    fun sample(fps: Float, triangles: Int) { if (t0 > 0 && fps > 0) { fpsList.add(fps); if (sunNow.isNotEmpty()) fpsBySun.getOrPut(sunNow) { ArrayList() }.add(fps); (if (inPov) fpsPov else fpsTable).add(fps); tri = maxOf(tri, triangles) } }
    fun steer(level: Int) { steersAt[level.coerceIn(1, 4)]++ }
    private var inPov = false; private var switches = 0; private val seenCams = HashSet<RaceView.Cam>()
    private val fpsPov = ArrayList<Float>(); private val fpsTable = ArrayList<Float>()
    fun switched(c: RaceView.Cam) { inPov = c != RaceView.Cam.TABLE; switches++; seenCams.add(c) }
    /** The view the step starts in counts as seen (T13 used to miss it). */
    fun startCam(c: RaceView.Cam) { inPov = c != RaceView.Cam.TABLE; seenCams.add(c) }
    private var reachedTop = false; private var backDown = false

    fun event(e: Race.Event, r: Race) {
        events.add(e.toString())
        when (e.type) {
            "STEP" -> { maxStep = maxOf(maxStep, r.speedStep); minStep = minOf(minStep, r.speedStep); if (r.speedStep == 3) reachedTop = true; if (reachedTop && r.speedStep == 1) backDown = true; if (e.detail.startsWith("top")) top++; if (e.detail.startsWith("bottom")) bottom++ }
            "USE" -> if (e.detail == "WARP") { chosenAtWarp = r.speedStep; peak = 0f }
            "WARP_END" -> afterWarp = 0f
            "FIRE" -> { if (e.detail == "ROCKET") rocketFired = true else { shots++; shotStart = r.s } }
            "BUMP" -> bumps++
            "STOP" -> { val t = r.things.lastOrNull { it.stopped && it.owner == Race.Owner.PLAYER }; if (t != null && !shotStart.isNaN()) stopAt = r.dist(shotStart, t.s) }
            "EMPTY" -> empty++
            "FIZZLE", "BLAST" -> fizzles++
            "JUMP" -> jumps++
            "LAP" -> { laps++; lapTimes.add(e.detail) }
            "MOON" -> moonLaunches++
            "PASS" -> rivalPasses++; "PASSED" -> rivalPassedBy++; "BLOCKED" -> rivalBlocks++; "RIVAL_FIRE" -> rivalFires++; "HIT_RIVAL" -> rivalHitsMade++
            "FINISH" -> finishPlace = e.detail.toIntOrNull() ?: 0
            "CRASH" -> moonCrashes++
            "OUT" -> outSeen++; "RIVAL_FINISH" -> rivalFinishes++; "RIVAL_OUT" -> rivalOuts++
            "HIT_GHOST" -> ghostHits++
            "GHOST_FIRE" -> ghostFires++
            "SPIN" -> spins++
            "LANE" -> lanes++
            "RAIL" -> rails++
            "SLIPPING" -> slips++
            "LOST" -> lostSteer++
            "FALL" -> { falls++; if (e.detail.startsWith("moon")) moonFails++ }
            "LAND" -> if (e.detail != "hill") { lands++; if (e.detail == "moon") moonLands++ }
            "BACK" -> backs++
            "PULLED" -> pulled++; "GLUE_ZONE" -> glues++; "GUST" -> gusts++; "HEAT" -> heats++; "SLING", "RING_ROAD" -> slings++; "ICE_ZONE" -> ices++; "ECLIPSE" -> eclipses++
        }
        peak = maxOf(peak, r.v); peakLevel = maxOf(peakLevel, r.speedLevel())
        if (!r.gapToGhost().isNaN()) bestGap = if (bestGap.isNaN()) r.gapToGhost() else minOf(bestGap, r.gapToGhost())
    }

    private fun fpsText(): String {
        if (fpsList.isEmpty()) return "no frames counted"
        val s = fpsList.sorted(); return String.format(Locale.US, "fps avg %.0f, lowest %.0f, %d triangles", s.average(), s.first(), tri)
    }

    fun verdict(id: String, r: Race): Pair<TestPlan.Status, String> {
        val P = TestPlan.Status.PASS; val F = TestPlan.Status.FAIL
        fun v(ok: Boolean, s: String) = (if (ok) P else F) to s
        return when (id) {
            "T1" -> v(placedS in 0f..60f, String.format(Locale.US, "surface found after %.1f s, track set after %.1f s, %.1f m", tableFoundS, placedS, boardM))
            "T2" -> (if (tableFoundS >= 0) P else F) to (if (tableFoundS >= 0) String.format(Locale.US, "white table found after %.1f s, board set %s", tableFoundS, if (placedS >= 0) "yes" else "no") else "white table NOT found in 60 s")
            "T3" -> v(lostS < 2f && placedS >= 0, String.format(Locale.US, "tracking lost for %.1f s while walking; %s", lostS, fpsText()))
            "T4" -> v(reachedTop && backDown, "up to step 3: $reachedTop, back down to step 1: $backDown; highest $maxStep, lowest $minStep; extra taps refused above 3: $top, below 1: $bottom (information only); speed now ${Race.fmt(r.v)}")
            "T5" -> { val taps = steersAt.sum(); val answered = lanes + rails + slips + lostSteer
                v(taps >= 6 && lanes >= 4 && answered >= taps - 1 && lostSteer <= 1 && wrongWay == 0 && rightWay >= 3,
                    "taps $taps: lane changes $lanes, rail bumps $rails, slipping $slips, dropped $lostSteer; taps at step 1: ${steersAt[1]}, step 2: ${steersAt[2]}, step 3: ${steersAt[3]}; spins $spins; moved toward the tapped side ${rightWay}, the wrong way ${wrongWay}, too curved to judge ${skippedChecks}" + (if (wrongNotes.isNotEmpty()) "; WRONG: $wrongNotes" else "")) }
            "T6" -> v(peakLevel == 4 && peak > Physics.STEP_V[2] && afterWarp >= 0 && r.speedStep == chosenAtWarp,
                "warp peak speed ${Race.fmt(peak)} (step 3 is ${Race.fmt(Physics.STEP_V[2])}), level 4 reached: ${peakLevel == 4}, back to step ${r.speedStep} (chosen $chosenAtWarp)")
            "T7" -> v(shots >= 1 && empty >= 1 && !stopAt.isNaN(), "shots $shots, empty taps $empty, rail bumps $bumps, stopped " + (if (stopAt.isNaN()) "not yet" else Race.fmt(stopAt) + " from where it left (minus = behind)") + ", still on track: ${r.things.any { it.stopped && it.owner == Race.Owner.PLAYER }}")
            "T8" -> v(rocketFired && fizzles >= 1, "rocket fired: $rocketFired, blew up: $fizzles")
            "T9" -> v(laps >= 1 && jumps >= 1, "laps ${lapTimes.joinToString()}, jumps $jumps, spins $spins")
            "T10" -> v(laps >= 2 && r.best != null, "laps ${lapTimes.joinToString()}, best gap to ghost ${if (bestGap.isNaN()) "-" else Race.fmt(bestGap)} s, ghost hits $ghostHits, ghost shots replayed $ghostFires")
            "T11" -> { val ok = fpsList.isNotEmpty() && fpsList.average() >= 24; v(ok, fpsText()) }
            "T12" -> v(events.isNotEmpty() && flashes > 0, "events with a sound ${events.size}, colour flashes $flashes, vibration used: no (never in a test)")
            "T13" -> {
                val ok = seenCams.size >= 3 && fpsPov.isNotEmpty() && fpsTable.isNotEmpty() && fpsPov.average() >= 24 && wrongWay == 0
                v(ok, "view switches $switches (seen: ${seenCams.joinToString()}); fps chase/1st person ${avgText(fpsPov)}, track view ${avgText(fpsTable)}; steering taps ${steersAt.sum()}, spins $spins, moved toward the tapped side ${rightWay}, the wrong way ${wrongWay}, too curved to judge ${skippedChecks}" + (if (wrongNotes.isNotEmpty()) "; WRONG: $wrongNotes" else ""))
            }
            "T14" -> v(lands >= 2 && falls == 0, "ramps landed $lands, falls $falls, jumps $jumps")
            "T16" -> v(laps >= 1 && r.terrain.zones.isNotEmpty() && (pulled + glues) >= 1,
                "planet ${r.terrain.planet?.title() ?: "-"}: ${r.terrain.zones.size} twist places; pulled $pulled, glue pools entered $glues, laps ${lapTimes.joinToString()}; ${fpsText()}")
            "T20" -> v(outSeen >= 1 && spectateSwitches >= 2 && (rivalFinishes + rivalOuts) >= 3 && fpsList.isNotEmpty() && fpsList.average() >= 24,
                "knocked out $outSeen, switched ships $spectateSwitches, rivals home $rivalFinishes (out $rivalOuts); ${fpsText()}")
            "T19" -> v(moonLaunches >= 2 && moonLands >= 1 && moonFails >= 1 && fpsList.isNotEmpty() && fpsList.average() >= 24,
                "Moon launches $moonLaunches, orbits made $moonLands, failed on the wrong step $moonFails (into the Moon $moonCrashes); ${fpsText()}")
            "T18" -> v(finishPlace > 0 && fpsList.isNotEmpty() && fpsList.average() >= 24,
                "finished ${if (finishPlace > 0) "P$finishPlace of 5" else "not yet"}; passes $rivalPasses, overtaken $rivalPassedBy, blocked $rivalBlocks, rival shots $rivalFires, rivals hit $rivalHitsMade; ${fpsText()}")
            "T17" -> { val ok = suns.size == 6 && sunsLoaded >= 6 && fpsList.isNotEmpty() && fpsList.average() >= 24
                v(ok, "suns shown ${suns.size} of 6, pictures loaded $sunsLoaded; " + suns.joinToString { n -> n + " " + avgText(fpsBySun[n] ?: emptyList()) + " fps" }) }
            else -> F to "unknown step"
        }
    }

    private fun avgText(l: List<Float>): String =
        if (l.isEmpty()) "-" else String.format(Locale.US, "%.0f (lowest %.0f)", l.average(), l.minOrNull() ?: 0f)

    fun dump(): String = "events:\n" + events.joinToString("\n") + "\n" + fpsText()
}
