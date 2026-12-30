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
import android.widget.Toast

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
    fun confirm(a: Activity, title: String, body: String, yes: String, no: String = tr("Cancel"), onNo: () -> Unit = {}, onYes: () -> Unit) {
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
        val cancel = text(a, 15f, bold = true).apply { this.text = no; gravity = Gravity.CENTER; background = glass(a, 22f); setPadding((22 * d).toInt(), (12 * d).toInt(), (22 * d).toInt(), (12 * d).toInt()); tag = "cancel" }
        val ok = text(a, 15f, bold = true).apply { this.text = yes; gravity = Gravity.CENTER; background = glass(a, 22f, Palette.argb(Palette.player, 0.85f)); setPadding((22 * d).toInt(), (12 * d).toInt(), (22 * d).toInt(), (12 * d).toInt()); tag = "yes" }
        cancel.setOnClickListener { close(); onNo() }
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

    // ---------- two panels that swap in depth (founder: "mistral", the mistral.ai depth-swap) ----------
    // the one you leave sinks back (shrinks, fades), the next comes forward; each panel has its own colour,
    // and the marker at the top lights where you are
    private val panels = ArrayList<View>(); private val fit = FloatArray(6) { 1f }; private var current = 0
    private lateinit var tint: View; private var tintColor = 0
    private val crumbs = ArrayList<TextView>()
    private val easeOut = android.view.animation.PathInterpolator(0.23f, 1f, 0.32f, 1f)

    private var madeIn = false
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); L.start(this); madeIn = L.spanish
        val root = FrameLayout(this).apply { background = Look.space() }
        tint = View(this); root.addView(tint, FrameLayout.LayoutParams(-1, -1))
        val stage = FrameLayout(this)
        root.addView(stage, FrameLayout.LayoutParams(-1, -1))
        // panels: 0 HOME, 1 PRACTICE (also the track for a race I host), 2 and 5 empty, 3 WATCH, 4 friends. MORE is gone (founder, Dec 24)
        val menu = buildMenu(); val practice = buildPractice(); val settings = View(this); val watch = buildWatch(); val friend = buildFriend(); val more = View(this)
        for (v in listOf(menu, practice, settings, watch, friend, more)) { stage.addView(v, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)); panels.add(v); if (v !== menu) v.visibility = View.INVISIBLE }
        arNote = buildArNote(); root.addView(arNote, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        if (BuildConfig.TESTER) {
            // the testers' pill (top right): days toward the deal, tap = TELL US; UPDATE appears under it when a newer one is out
            val pills = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
            fun pill(t: TextView) = t.apply { textSize = 12f; background = Look.glass(this@HomeActivity, 16f); setPadding((14 * dp).toInt(), (8 * dp).toInt(), (14 * dp).toInt(), (8 * dp).toInt()) }
            testerLine = pill(small("") { tellUs() })
            updateBtn = pill(big(tr("NEW VERSION · UPDATE"), Palette.player) { Updater.start(this) { say -> Toast.makeText(this, say, Toast.LENGTH_LONG).show() } }).apply { visibility = View.GONE }
            pills.addView(testerLine, LinearLayout.LayoutParams(-2, -2))
            pills.addView(updateBtn, LinearLayout.LayoutParams(-2, -2).apply { topMargin = (8 * dp).toInt() })
            root.addView(pills, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { rightMargin = (16 * dp).toInt(); topMargin = (12 * dp).toInt() })
        }
        offer = buildOffer(); root.addView(offer, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = (10 * dp).toInt() })
        setContentView(root)
        // each panel shrinks to fit a narrower screen (never cut off)
        root.post {
            val free = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            for ((i, pnl) in panels.withIndex()) {
                pnl.measure(free, free)
                val needW = pnl.measuredWidth.toFloat(); val needH = pnl.measuredHeight.toFloat()
                val availW = root.width - 24 * dp; val availH = root.height - (if (i == 0) arNote.height + 28 * dp else 56 * dp)   // Home keeps clear of Google's line at the bottom
                if (i == 0) {   // Home sits in the middle of what Google's line leaves free
                    fit[0] = minOf(1f, availW / needW, availH / needH)
                    pnl.layoutParams = FrameLayout.LayoutParams(needW.toInt(), needH.toInt(), Gravity.CENTER).apply { bottomMargin = arNote.height / 2 }   // a centred view moves by the whole margin
                } else if (needW > 0 && needH > 0 && (needW > availW || needH > availH)) {
                    fit[i] = minOf(availW / needW, availH / needH)
                    pnl.layoutParams = FrameLayout.LayoutParams(needW.toInt(), needH.toInt(), Gravity.CENTER).apply { topMargin = (20 * dp).toInt() }
                }
                pnl.scaleX = fit[i]; pnl.scaleY = fit[i]
            }
            paintTint(panelColor(0)); lightCrumb(0)
            staggerIn(menuButtons)
        }
        showSize(TrackChoice.sizeM(this), true)
    }

    private fun openSettings() = startActivity(Intent(this, SettingsActivity::class.java))
    private lateinit var arNote: TextView
    /** Google asks every app with its AR for this line on the main menu (developers.google.com/ar/develop/privacy-requirements). */
    private fun buildArNote() = Look.text(this, 10f, Color.argb(0xBB, 255, 255, 255)).apply {
        val privacy = "Google Privacy Policy"; val terms = "Google Terms of Service"
        val all = "This application runs on Google Play Services for AR (ARCore), which is provided by Google and governed by the $privacy. Its use is subject to the $terms."
        text = android.text.SpannableString(all).apply { for ((w, url) in listOf(privacy to "https://policies.google.com/privacy", terms to "https://policies.google.com/terms")) {
            val at = all.indexOf(w)
            setSpan(object : android.text.style.ClickableSpan() { override fun onClick(v: View) { try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) } catch (e: Exception) { Toast.makeText(this@HomeActivity, url, Toast.LENGTH_LONG).show() } } }, at, at + w.length, 0) } }
        movementMethod = android.text.method.LinkMovementMethod.getInstance(); setLinkTextColor(Color.rgb(160, 200, 255)); gravity = Gravity.CENTER
        setPadding((24 * dp).toInt(), (4 * dp).toInt(), (24 * dp).toInt(), (8 * dp).toInt())
    }
    private val menuButtons = ArrayList<View>()
    /** HOME (founder, Dec 24): your pilot on the left; the mode on the right, a Grand Prix alone or with friends, a single race with friends, practice. */
    private fun buildMenu(): View {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val me = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        faceBox = FrameLayout(this).apply { setOnClickListener { Pilots.card(this@HomeActivity, 0) } }; me.addView(faceBox, LinearLayout.LayoutParams((140 * dp).toInt(), (140 * dp).toInt()))
        meName = Look.text(this, 21f, bold = true).apply { gravity = Gravity.CENTER; maxLines = 1 }; me.addView(meName, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (12 * dp).toInt() })
        meLine = Look.text(this, 13f, Color.argb(0xCC, 255, 255, 255)).apply { gravity = Gravity.CENTER }; me.addView(meLine, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (4 * dp).toInt() })
        row.addView(me, LinearLayout.LayoutParams((196 * dp).toInt(), -2)); menuButtons.add(me)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; val w = (462 * dp).toInt()
        fun add(v: View, top: Int, h: Int = -2) { col.addView(v, LinearLayout.LayoutParams(w, if (h > 0) (h * dp).toInt() else h).apply { topMargin = (top * dp).toInt() }); menuButtons.add(v) }
        // hold the name: the hidden VENUE screen (the bar's name and specials for the commentators)
        add(Look.text(this, 23f, bold = true).apply { text = Names.APP + if (BuildConfig.LAB) " · LAB" else ""; letterSpacing = 0.06f; setShadowLayer(16f, 0f, 0f, Color.argb(0xAA, 255, 185, 56)); if (!BuildConfig.PLAY) setOnLongClickListener { venueScreen(); true } }, 0)
        fun head(t: String) = Look.text(this, 14f, bold = true).apply { text = t }
        fun door(t: String, line: String, c: FloatArray, main: Boolean, go: () -> Unit): Pair<View, TextView> {
            val l = Look.text(this, 13f, if (main) Color.WHITE else Color.argb(0xCC, 255, 255, 255)).apply { text = line; maxLines = 1
                // the Spanish line is longer: it gets a little smaller instead of being cut (Dec 28)
                setAutoSizeTextTypeUniformWithConfiguration(10, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP) }
            val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL; setPadding((16 * dp).toInt(), 0, (12 * dp).toInt(), 0)
                background = Look.glass(this@HomeActivity, 18f, if (main) Color.rgb(206, 56, 122) else Palette.argb(c, 0.24f), Palette.argb(c)); addView(Look.text(this@HomeActivity, 18f, bold = true).apply { text = t; maxLines = 1
                    // a long name (RETA A TUS AMIGOS) gets a little smaller instead of a second line
                    setAutoSizeTextTypeUniformWithConfiguration(12, 18, 1, android.util.TypedValue.COMPLEX_UNIT_SP) }, LinearLayout.LayoutParams(-1, (25 * dp).toInt())); addView(l, LinearLayout.LayoutParams(-1, (20 * dp).toInt()).apply { topMargin = (1 * dp).toInt() }); setOnClickListener { go() } }
            return v to l }
        fun pair(a: View, b: View) = LinearLayout(this).apply { addView(a, LinearLayout.LayoutParams(0, -1, 1f)); addView(b, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = (12 * dp).toInt() }) }
        val alone = door(tr("ALONE"), "", Palette.player, true) { startActivity(Intent(this, GpActivity::class.java)) }; gpLine = alone.second
        val both = door(tr("WITH FRIENDS"), tr("Your next race, together"), floatArrayOf(1f, 0.72f, 0.30f), false) { openFriends(true) }
        add(head("Grand Prix"), 10); add(pair(alone.first, both.first), 5, 56)
        val single = door(tr("RACE FRIENDS"), tr("Any track"), floatArrayOf(0.20f, 0.75f, 0.90f), false) { openFriends(false) }
        val alike = door(tr("PRACTICE"), tr("Any track, no points"), floatArrayOf(0.60f, 0.48f, 1f), false) { setHosting(false); swap(1) }
        add(head(tr("Single races")), 10); add(pair(single.first, alike.first), 5, 56)
        // founder, Dec 25: watching was a small link nobody found; now a door of its own, as wide as the two above
        add(door(tr("WATCH A RACE"), tr("A friend's on this wifi, or your saved ones"), floatArrayOf(0.24f, 0.78f, 0.75f), false) { swap(3) }.first, 10, 54)
        val last = LinearLayout(this)
        fun link(t: String, go: () -> Unit) = small(t) { go() }.apply { setPadding((18 * dp).toInt(), 0, (18 * dp).toInt(), 0) }.also { last.addView(it, LinearLayout.LayoutParams(-2, -1).apply { if (last.childCount > 0) marginStart = (10 * dp).toInt() }) }
        newGp = link(tr("New Grand Prix")) { askNewGp() }; link(tr("Settings")) { openSettings() }
        if (PARTY_BUTTON) link(tr("WATCH THE PARTY")) { watchParty() }
        testBtn = small("TEST") {}
        if (BuildConfig.LAB) { holdButton(testBtn, { startActivity(Intent(this, TestActivity::class.java)) }, { askStartOver(this) }); last.addView(testBtn, LinearLayout.LayoutParams((110 * dp).toInt(), -1).apply { marginStart = (10 * dp).toInt() }) }
        add(last, 10, 44)
        row.addView(col, LinearLayout.LayoutParams(-2, -2).apply { marginStart = (26 * dp).toInt() })
        return row
    }
    /** Only for the testing days (founder, Dec 26): the start and the finish of a race, then of the final. Turn it off before the game goes out. */
    private val PARTY_BUTTON = !BuildConfig.PLAY
    private fun watchParty() {
        fun go(room: Boolean) {
            if (room && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { requestPermissions(arrayOf(Manifest.permission.CAMERA), 77); return }
            startActivity(Intent(this, RaceActivity::class.java).putExtra("party", true).putExtra("space", !room)) }
        if (!RaceView.arAvailable(this)) { go(false); return }
        Look.confirm(this, tr("Watch the party"), tr("Just the start and the finish of a race, then of the final. The ship flies itself and nothing is saved."), tr("IN THE ROOM"), tr("ON SCREEN"), { go(false) }) { go(true) }
    }
    private lateinit var faceBox: FrameLayout; private lateinit var meName: TextView; private lateinit var meLine: TextView; private lateinit var newGp: View
    /** The season's pilot, or the last one flown while a new Grand Prix has none yet. */
    private fun showMe() {
        val p = if (Gp.needsPilot(this)) PilotNames.last(this) else Crew.ship to Crew.second; val own = PilotNames.of(p.first, p.second); val nick = Settings.name(this)
        faceBox.removeAllViews(); faceBox.addView(Pilots.round(this, Faces.pic(p.first, p.second), 140, com.metavitae.impossiblerace.engine.Rival.colorOf(p.first)), FrameLayout.LayoutParams(-1, -1)); faceBox.contentDescription = own; faceBox.isClickable = !Gp.needsPilot(this)
        meName.text = nick.ifBlank { own }; meLine.text = if (nick.isBlank()) Ships.name(p.first) else tr("flying as {0}", own)
    }
    /** A new Grand Prix ends the one going on, so it is asked first; the old one stays as a copy in MY PHONES. */
    private fun askNewGp() {
        fun go() { Season.keep(); Gp.reset(this); startActivity(Intent(this, GpActivity::class.java)) }
        Look.confirm(this, tr("Start a new Grand Prix?"), (if (Gp.race(this) >= Gp.RACES) tr("Your last one is finished.") else tr("The one you're in stops at race {0} of {1}, with {2} points.", Gp.race(this) + 1, Gp.RACES, Gp.points(this)[0])) + tr(" A copy is kept in Settings, My phones. Then you choose your pilot again."), tr("NEW GRAND PRIX"), tr("KEEP THIS ONE")) { go() }
    }

    /** WATCH: a live race on this wifi (or the five rivals on their own), saved races, and the self-flying races for filming. */
    private fun buildWatch(): View {
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun head(t: String) = Look.text(this, 14f, bold = true).apply { text = t }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(small(tr("‹ HOME")) { swap(0) }.apply { textSize = 13f }, LinearLayout.LayoutParams((104 * dp).toInt(), (44 * dp).toInt())); top.addView(Look.text(this, 23f, bold = true).apply { text = tr("Watch") }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = (18 * dp).toInt() }); page.addView(top)
        val cols = LinearLayout(this); val races = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; val films = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        races.addView(head(tr("Races")))
        fun card(t: String, line: String, c: FloatArray, go: (TextView) -> Unit): View { val name = Look.text(this, 17f, bold = true).apply { text = t }
            return LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL; setPadding((16 * dp).toInt(), 0, (10 * dp).toInt(), 0); background = Look.glass(this@HomeActivity, 18f, Palette.argb(c, 0.24f), Palette.argb(c)); addView(name); addView(Look.text(this@HomeActivity, 13f, Color.argb(0xCC, 255, 255, 255)).apply { text = line }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = (3 * dp).toInt() }); setOnClickListener { go(name) } } }
        fun put(v: View, h: Int, top: Int) = races.addView(v, LinearLayout.LayoutParams((244 * dp).toInt(), (h * dp).toInt()).apply { topMargin = (top * dp).toInt() })
        put(card(tr("LIVE RACE"), tr("A friend racing on this wifi"), Palette.player) { findRaceToWatch(it) }, 62, 6)
        put(card(tr("SAVED RACES"), tr("Yours, to watch and film"), floatArrayOf(0.20f, 0.75f, 0.90f)) { savedRaces() }, 62, 10)
        // founder, Nov 12: the POCO flies race after race on its own (through the 30 worlds) while the 8T watches and films
        if (BuildConfig.LAB || BuildConfig.TESTER) put(small(tr("SELF-FLYING RACES · for filming")) { startActivity(Intent(this, RaceActivity::class.java).putExtra("space", true).putExtra("selfFly", true)) }, 44, 10)
        films.addView(head(tr("Films"))); val gold = floatArrayOf(1f, 0.72f, 0.30f)
        for (r in 0..1) { val line = LinearLayout(this)
            for (k in 0..2) { val i = r * 3 + k; val sn = com.metavitae.impossiblerace.engine.Cosmos.SUNS[i]
                val v = android.widget.ImageView(this).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP; background = Look.glass(this@HomeActivity, 16f, Palette.argb(sn.color, 0.3f), Palette.argb(sn.color)); clipToOutline = true; foreground = Look.glass(this@HomeActivity, 16f, Color.TRANSPARENT, Palette.argb(sn.color)); contentDescription = tr("{0}: the films of this Sun and its planets", sn.name); setOnClickListener { startActivity(ScenesActivity.sun(this@HomeActivity, i)) } }
                sunTiles.add(v); line.addView(v, LinearLayout.LayoutParams((140 * dp).toInt(), (68 * dp).toInt()).apply { if (k > 0) marginStart = (10 * dp).toInt() }) }
            films.addView(line, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ((if (r == 0) 6 else 10) * dp).toInt() }) }
        val end = LinearLayout(this)
        for ((t, act) in listOf<Pair<String, () -> Unit>>(tr("THE STORY") to { startActivity(Intent(this, CinemaActivity::class.java).putExtra("mode", "origin")) }, tr("PODIUMS AND ENDINGS") to { startActivity(Intent(this, ScenesActivity::class.java)) }))
            end.addView(small(t) { act() }.apply { background = Look.glass(this@HomeActivity, 18f, Palette.argb(gold, 0.22f), Palette.argb(gold)) }, LinearLayout.LayoutParams((215 * dp).toInt(), (46 * dp).toInt()).apply { if (end.childCount > 0) marginStart = (10 * dp).toInt() })
        films.addView(end, LinearLayout.LayoutParams(-2, -2).apply { topMargin = (10 * dp).toInt() })
        cols.addView(races); cols.addView(films, LinearLayout.LayoutParams(-2, -2).apply { marginStart = (28 * dp).toInt() }); page.addView(cols, LinearLayout.LayoutParams(-2, -2).apply { topMargin = (12 * dp).toInt() })
        return page
    }
    private val sunTiles = ArrayList<android.widget.ImageView>()
    /** Each Sun cut out of its own painted sheet, read once, away from the screen thread. */
    private fun paintSuns() { if (sunTiles.firstOrNull()?.drawable != null) return
        val at = arrayOf(.485f to .36f, .49f to .35f, .49f to .33f, .477f to .48f, .485f to .36f, .47f to .35f)
        Thread { for ((i, v) in sunTiles.withIndex()) try {
            val d = assets.open("systems/${com.metavitae.impossiblerace.engine.Cosmos.SUNS[i].name.lowercase()}.jpg").use { @Suppress("DEPRECATION") android.graphics.BitmapRegionDecoder.newInstance(it, false) } ?: continue
            val w = d.width * 0.36f; val h = w * 0.486f; val x = (d.width * at[i].first - w / 2).toInt(); val y = (d.height * at[i].second - h / 2).toInt().coerceAtLeast(0)
            val b = d.decodeRegion(android.graphics.Rect(x, y, x + w.toInt(), y + h.toInt()), android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }); d.recycle(); ui.post { v.setImageBitmap(b) } } catch (e: Exception) { } }.start() }

    /** RACE FRIENDS: two phones on the same wifi. One taps HOST, the other taps JOIN; nothing else to find. */
    private fun buildFriend(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding((16 * dp).toInt(), 0, (16 * dp).toInt(), 0) }   // room so JOIN's edge isn't cut
        col.addView(Look.text(this, 22f, bold = true).apply { text = tr("RACE FRIENDS"); letterSpacing = 0.1f; gravity = Gravity.CENTER; friendTitle = this }, LinearLayout.LayoutParams(-2, -2))
        col.addView(Look.text(this, 12f, Color.argb(0xBB, 255, 255, 255)).apply { text = tr("Same wifi, or one phone on the other's hotspot (no internet needed). One taps HOST, the other taps JOIN."); gravity = Gravity.CENTER }, LinearLayout.LayoutParams((420 * dp).toInt(), -2))
        col.addView(View(this), LinearLayout.LayoutParams(1, (18 * dp).toInt()))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun door(title: String, line: String, c: FloatArray, onTap: (TextView) -> Unit): View {
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
            var b: TextView? = null
            b = big(title, c) { onTap(b!!) }.apply { textSize = 20f }
            box.addView(b, LinearLayout.LayoutParams((196 * dp).toInt(), (64 * dp).toInt()))   // 2 x 196 + 24 = 416 dp, inside the 420 dp line above (at 200 JOIN was cut)
            box.addView(Look.text(this, 12f, Color.argb(0xAA, 255, 255, 255)).apply { text = line; gravity = Gravity.CENTER; setPadding(0, (8 * dp).toInt(), 0, 0) }, LinearLayout.LayoutParams((200 * dp).toInt(), -2))
            return box
        }
        row.addView(door(tr("HOST"), tr("Start the race.\nYour friends join in."), Palette.player) { Age.need(this) { if (friendsGp) startActivity(Intent(this, GpActivity::class.java).putExtra("friends", true)) else { setHosting(true); swap(1) } } })
        row.addView(View(this), LinearLayout.LayoutParams((24 * dp).toInt(), 1))
        row.addView(door(tr("JOIN"), tr("Find your friend's race\nand fly in it."), Palette.floors[1]) { b -> Age.need(this) { joinFriend(b) } })
        col.addView(row)
        friendLine = Look.text(this, 13f, Color.argb(0xCC, 255, 255, 255)).apply { gravity = Gravity.CENTER; minLines = 2 }
        col.addView(friendLine, LinearLayout.LayoutParams((420 * dp).toInt(), -2).apply { topMargin = (18 * dp).toInt() })
        friendNote = Look.text(this, 12f, Color.rgb(255, 200, 120)).apply { gravity = Gravity.CENTER; visibility = View.GONE }
        col.addView(friendNote, LinearLayout.LayoutParams((420 * dp).toInt(), -2).apply { topMargin = (12 * dp).toInt() })
        col.addView(View(this), LinearLayout.LayoutParams(1, (16 * dp).toInt()))
        col.addView(small(tr("‹ HOME")) { swap(0) }.apply { textSize = 12f }, LinearLayout.LayoutParams((120 * dp).toInt(), (38 * dp).toInt()))
        return col
    }
    private lateinit var friendNote: TextView; private lateinit var friendTitle: TextView; private lateinit var friendLine: TextView
    /** The same page for both: my next Grand Prix race with friends, or one race on any track. */
    private var friendsGp = false
    private fun openFriends(gp: Boolean) { friendsGp = gp; friendNote.visibility = View.GONE; friendTitle.text = if (gp) tr("GRAND PRIX WITH FRIENDS") else tr("RACE FRIENDS")
        friendLine.text = if (gp) tr("You host your next Grand Prix race. It counts for everyone in their own Grand Prix, each with their own pilot.") else tr("One race on any track, no points. Everyone chooses a pilot for each race.")
        swap(4) }
    /** The track page serves two: practice, or the track of a race I host. */
    private var hosting = false; private lateinit var trackTitle: TextView; private lateinit var trackLine: TextView; private lateinit var trackGo: TextView; private val soloOnly = ArrayList<View>()
    private fun setHosting(on: Boolean) { hosting = on; trackTitle.text = if (on) tr("THE TRACK") else tr("PRACTICE"); trackLine.text = if (on) tr("For your race with friends") else tr("No Grand Prix, no points"); trackGo.text = if (on) tr("CHOOSE PILOT ›") else tr("START"); trackGo.textSize = if (on) 17f else 20f; for (v in soloOnly) v.visibility = if (on) View.GONE else View.VISIBLE }
    /** JOIN: listen up to 6 s for a race hosted on this wifi and go straight in (no question in between). */
    private fun joinFriend(btn: TextView, who: Nearby.Seen? = null) {
        val l = Link.Listener(this)
        friendNote.visibility = View.GONE
        if (!l.ok) { l.stop(); friendNote.text = tr("This phone isn't on a wifi. Join the same wifi as your friend, then tap JOIN."); friendNote.visibility = View.VISIBLE; return }
        btn.text = tr("Looking…"); btn.isEnabled = false; joining = true
        val t0 = System.currentTimeMillis()
        val look = object : Runnable { override fun run() {
            val m = l.latest?.let { Link.meta(it) }
            if (m != null && m.together && (who == null || l.from == who.addr)) {
                joining = false; l.stop(); btn.text = tr("JOIN"); btn.isEnabled = true
                enter(l.latest!!, Intent(this@HomeActivity, RaceActivity::class.java).putExtra("space", true).putExtra("remote", true).putExtra("rules", m.rules).putExtra("seed", m.seed).putExtra("sizeM", m.sizeM)
                    .putExtra("sun", m.sun).putExtra("planet", m.planet).putExtra("laps", m.laps).putExtra("rivals", m.rivals).putExtra("host", m.host).putExtra("join", true).putExtra("gpShared", m.gp), m.gp)
            } else if (System.currentTimeMillis() - t0 > 6000) {
                joining = false; if (who != null) { showOffer(null); openFriends(false) }; l.stop(); btn.text = tr("JOIN"); btn.isEnabled = true
                friendNote.text = if (m != null) tr("{0} is racing alone right now (watch it from WATCH). Ask them to tap HOST, then tap JOIN again.", m.host)
                    else tr("No race found. Your friend taps HOST first (same wifi or hotspot), then you tap JOIN again.")
                friendNote.visibility = View.VISIBLE
            } else ui.postDelayed(this, 300)
        } }
        ui.postDelayed(look, 300)
    }

    /** Into a friend's race: with my season's pilot when it is a Grand Prix race and nobody flies that ship yet; otherwise the pilot page first. */
    private fun enter(seen: ByteArray, race: Intent, gp: Boolean) {
        if (gp && !Gp.needsPilot(this) && Crew.ship !in Link.taken(seen, Nearby.myId(this))) startActivity(race.putExtra("ship", Crew.ship).putExtra("second", Crew.second))
        else startActivity(ChooseActivity.join(this, race, seen))
    }

    /** PRACTICE: race any track under any Sun, no Grand Prix: the ghost or the five rivals, in the room or on the screen. */
    private fun buildPractice(): View {
        val cols = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val ctl = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val w = (230 * dp).toInt()
        ctl.addView(Look.text(this, 22f, bold = true).apply { text = tr("PRACTICE"); letterSpacing = 0.1f; gravity = Gravity.CENTER; trackTitle = this }, LinearLayout.LayoutParams(w, -2))
        ctl.addView(Look.text(this, 11f, Color.argb(0x99, 255, 255, 255)).apply { text = tr("No Grand Prix, no points"); gravity = Gravity.CENTER; trackLine = this }, LinearLayout.LayoutParams(w, -2))
        ctl.addView(View(this), LinearLayout.LayoutParams(1, (16 * dp).toInt()))
        // founder, Nov 15: one START; "against" and "where" are two small choices, not three separate games
        ctl.addView(choice(w, tr("AGAINST"), tr("5 RIVALS"), tr("GHOST"), Prefs.rivals(this)) { Prefs.setRivals(this, it) }.also { soloOnly.add(it) })
        if (RaceView.arAvailable(this)) {
            ctl.addView(View(this), LinearLayout.LayoutParams(1, (10 * dp).toInt()))
            ctl.addView(choice(w, tr("WHERE"), tr("IN THE ROOM"), tr("ON SCREEN"), practiceRoom()) { getSharedPreferences("home", 0).edit().putBoolean("room", it).apply() }.also { soloOnly.add(it) })
        }
        ctl.addView(View(this), LinearLayout.LayoutParams(1, (16 * dp).toInt()))
        ctl.addView(big(tr("START"), Palette.player) { if (hosting) startActivity(ChooseActivity.host(this)) else startRace(!(RaceView.arAvailable(this) && practiceRoom())) }.apply { textSize = 20f; trackGo = this }, LinearLayout.LayoutParams(w, (56 * dp).toInt()))
        ctl.addView(small(tr("GUIDED LAP")) { startTutorial() }.also { soloOnly.add(it) }, LinearLayout.LayoutParams(w, (44 * dp).toInt()).apply { topMargin = (10 * dp).toInt() })
        ctl.addView(View(this), LinearLayout.LayoutParams(1, (12 * dp).toInt()))
        ctl.addView(small(tr("‹ BACK")) { swap(if (hosting) 4 else 0) }.apply { textSize = 12f }, LinearLayout.LayoutParams((120 * dp).toInt(), (38 * dp).toInt()))
        cols.addView(ctl)
        cols.addView(View(this), LinearLayout.LayoutParams((20 * dp).toInt(), 1))

        // the track card (picture, size slider, new track)
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = Look.glass(this@HomeActivity, 20f); setPadding((16 * dp).toInt(), (12 * dp).toInt(), (16 * dp).toInt(), (14 * dp).toInt()) }
        card.addView(Look.text(this, 11f, Color.argb(0xAA, 255, 255, 255), true).apply { text = tr("TRACK"); letterSpacing = 0.15f })
        card.addView(View(this), LinearLayout.LayoutParams(1, (6 * dp).toInt()))
        preview = TrackPreview(this)
        card.addView(preview, LinearLayout.LayoutParams((260 * dp).toInt(), (112 * dp).toInt()))
        card.addView(View(this), LinearLayout.LayoutParams(1, (4 * dp).toInt()))
        trackInfo = Look.text(this, 12f, Color.argb(0xCC, 255, 255, 255)).apply { maxWidth = (260 * dp).toInt(); minLines = 4; maxLines = 4 }   // fixed height: the words arrive after the panel is measured (they pushed NEW TRACK off, Nov 15)
        card.addView(trackInfo)
        card.addView(View(this), LinearLayout.LayoutParams(1, (14 * dp).toInt()))
        val sizeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        sizeRow.addView(Look.text(this, 11f, Color.argb(0xAA, 255, 255, 255), true).apply { text = tr("SIZE  "); letterSpacing = 0.15f })
        sizeValue = Look.text(this, 18f, bold = true); sizeRow.addView(sizeValue)
        sizeWhere = Look.text(this, 12f, Color.argb(0xAA, 255, 255, 255)).apply { setPadding((10 * dp).toInt(), 0, 0, (1 * dp).toInt()) }
        card.addView(sizeRow)
        card.addView(sizeWhere.apply { setPadding(0, (2 * dp).toInt(), 0, 0); maxWidth = (260 * dp).toInt() })   // own line: next to the size it wrapped and pushed NEW TRACK off the card (Nov 15)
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
        val newTrack = small(tr("NEW TRACK")) { TrackChoice.newSeed(this); TrackChoice.setPlanet(this, -1); showCosmos(); makeTrack() }
        card.addView(newTrack, LinearLayout.LayoutParams((260 * dp).toInt(), (44 * dp).toInt()))
        cols.addView(card)
        cols.addView(View(this), LinearLayout.LayoutParams((20 * dp).toInt(), 1))
        cols.addView(buildCosmosCard())
        return cols
    }

    private fun practiceRoom() = getSharedPreferences("home", 0).getBoolean("room", true)
    /** A small label over two side-by-side halves; the chosen half is lit. */
    private fun choice(w: Int, label: String, a: String, b: String, aOn: Boolean, pick: (Boolean) -> Unit): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(Look.text(this, 10f, Color.argb(0xAA, 255, 255, 255), true).apply { text = label; letterSpacing = 0.15f; setPadding((6 * dp).toInt(), 0, 0, (4 * dp).toInt()) })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; background = Look.glass(this@HomeActivity, 20f); setPadding((3 * dp).toInt(), (3 * dp).toInt(), (3 * dp).toInt(), (3 * dp).toInt()) }
        val halves = listOf(a, b).map { Look.text(this, 12f, bold = true).apply { text = it; gravity = Gravity.CENTER } }
        fun light(on: Boolean) { for ((i, h) in halves.withIndex()) { val lit = (i == 0) == on
            h.background = if (lit) Look.glass(this, 17f, Palette.argb(Palette.player, 0.7f), Palette.argb(Palette.player)) else null
            h.setTextColor(if (lit) Color.WHITE else Color.argb(0x99, 255, 255, 255)) } }
        for ((i, h) in halves.withIndex()) { h.setOnClickListener { light(i == 0); pick(i == 0) }; row.addView(h, LinearLayout.LayoutParams(0, (36 * dp).toInt(), 1f)) }
        light(aOn)
        box.addView(row, LinearLayout.LayoutParams(w, -2))
        return box
    }

    /** Each panel's own colour: HOME the player's pink, PRACTICE the chosen Sun's, SETTINGS a calm blue. */
    private fun panelColor(i: Int): Int = when (i) { 0 -> Palette.argb(Palette.player, 1f); 2 -> Color.rgb(90, 150, 255); 3 -> Color.rgb(60, 200, 190); 4 -> Palette.argb(Palette.floors[1], 1f); 5 -> Color.rgb(150, 110, 230); else -> Palette.argb(TrackChoice.sun(this).color, 1f) }

    private fun paintTint(c: Int) {
        tintColor = c
        tint.background = android.graphics.drawable.GradientDrawable().apply {
            gradientType = android.graphics.drawable.GradientDrawable.RADIAL_GRADIENT; gradientRadius = resources.displayMetrics.widthPixels * 0.7f
            colors = intArrayOf(Color.argb(0x38, Color.red(c), Color.green(c), Color.blue(c)), Color.TRANSPARENT)
        }
    }
    private fun lightCrumb(i: Int) {
        for (c in crumbs) {
            val k = c.tag as Int; val on = k == i; val col = panelColor(k)
            c.setTextColor(if (on) Color.WHITE else Color.argb(0x77, 255, 255, 255))
            c.background = if (on) Look.glass(this, 12f, Color.argb(0x55, Color.red(col), Color.green(col), Color.blue(col)), Color.argb(0xCC, Color.red(col), Color.green(col), Color.blue(col))) else null
        }
    }
    /** The depth-swap: the panel you leave sinks back, the next comes forward (going back reverses it). */
    private fun swap(to: Int) {
        if (to == current || to !in panels.indices) return
        val out = panels[current]; val inn = panels[to]; val forward = depth(to) > depth(current)
        val fo = fit[current]; val fi = fit[to]
        out.animate().cancel(); inn.animate().cancel()
        if (inn.visibility != View.VISIBLE) { inn.alpha = 0f; val s0 = (if (forward) 1.10f else 0.86f) * fi; inn.scaleX = s0; inn.scaleY = s0; inn.visibility = View.VISIBLE }
        val so = (if (forward) 0.86f else 1.10f) * fo
        out.animate().alpha(0f).scaleX(so).scaleY(so).setStartDelay(0).setDuration(420).setInterpolator(easeOut).withEndAction { out.visibility = View.INVISIBLE }.start()
        inn.animate().alpha(1f).scaleX(fi).scaleY(fi).setStartDelay(60).setDuration(420).setInterpolator(easeOut).start()
        // the colour of the new panel washes in behind it
        val from = tintColor; val target = panelColor(to)
        android.animation.ValueAnimator.ofArgb(from, target).apply { duration = 420; interpolator = easeOut; addUpdateListener { paintTint(it.animatedValue as Int) } }.start()
        current = to; if (to == 3) paintSuns(); arNote.visibility = if (to == 0) View.VISIBLE else View.GONE; lightCrumb(to); listenBack(to != 0)
    }
    /** How deep a panel sits: HOME, then the others; the track of a race I host lies behind RACE FRIENDS. */
    private fun depth(i: Int) = if (i == 0) 0 else if (i == 1 && hosting) 2 else 1
    /** The first time HOME opens: its buttons rise in one after another (40 ms apart). */
    private fun staggerIn(vs: List<View>) {
        for ((i, v) in vs.withIndex()) {
            v.alpha = 0f; v.translationY = 16 * dp
            v.animate().alpha(1f).translationY(0f).setStartDelay((120 + i * 40).toLong()).setDuration(320).setInterpolator(easeOut).start()
        }
    }
    // Android 16 no longer calls onBackPressed: it asks for a listener, held only while a panel is open (on HOME, back leaves the game)
    private var backListener: Any? = null
    private fun listenBack(on: Boolean) {
        if (android.os.Build.VERSION.SDK_INT < 36 || on == (backListener != null)) return
        if (on) backListener = android.window.OnBackInvokedCallback { if (current != 0) swap(if (depth(current) == 2) 4 else 0) }.also { onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, it) }
        else { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backListener as android.window.OnBackInvokedCallback); backListener = null }
    }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (current != 0) swap(if (depth(current) == 2) 4 else 0) else @Suppress("DEPRECATION") super.onBackPressed() }

    /** Saved races: pick one, then watch it in the room (camera, your own track) or on the screen. */
    private fun savedRaces() {
        val list = Replay.list(this)
        if (list.isEmpty()) { Look.confirm(this, tr("No saved races yet"), tr("Every race flown on this phone is kept here (the last 20). Fly one, then come back."), "OK") { }; return }
        android.app.AlertDialog.Builder(this).setTitle(tr("Saved races")).setItems(list.map { it.title }.toTypedArray()) { _, i -> watchSaved(list[i]) }.show()
    }
    private fun watchSaved(s: Replay.Saved) {
        val m = s.meta
        fun go(room: Boolean) = startActivity(Intent(this, RaceActivity::class.java).putExtra("space", !room).putExtra("room", room).putExtra("remote", true)
            .putExtra("replay", s.file.absolutePath).putExtra("rules", m.rules).putExtra("seed", m.seed).putExtra("sizeM", m.sizeM).putExtra("sun", m.sun).putExtra("planet", m.planet)
            .putExtra("laps", m.laps).putExtra("rivals", m.rivals).putExtra("host", tr("Saved race")))
        if (RaceView.arAvailable(this)) android.app.AlertDialog.Builder(this).setTitle(s.title)
            .setMessage(tr("Watch it in the room (the race on the floor or table, walk round it) or on the screen? It plays again at the end."))
            .setPositiveButton(tr("IN THE ROOM")) { _, _ -> go(true) }.setNegativeButton(tr("ON THE SCREEN")) { _, _ -> go(false) }.show()
        else go(false)
    }

    /** Listen 1.5 s for a race shared on this wifi: found = watch it live; none = the rivals race on their own. */
    private fun findRaceToWatch(btn: TextView) {
        val l = Link.Listener(this)
        if (!l.ok) { l.stop(); startActivity(Intent(this, RaceActivity::class.java).putExtra("space", true).putExtra("watch", true)); return }
        btn.text = tr("Looking…")
        ui.postDelayed({
            val bytes = l.latest; l.stop(); btn.text = tr("LIVE RACE")
            val m = bytes?.let { Link.meta(it) }
            if (m == null) startActivity(Intent(this, RaceActivity::class.java).putExtra("space", true).putExtra("watch", true))
            else {
                // room = watch through the camera, the race on the real floor or table (founder, Nov 12); never when joining
                fun go(join: Boolean, room: Boolean = false) = (if (join) { i: Intent -> enter(bytes, i.putExtra("gpShared", m.gp), m.gp) } else { i: Intent -> startActivity(i) })(Intent(this, RaceActivity::class.java).putExtra("space", !room).putExtra("room", room).putExtra("remote", true).putExtra("rules", m.rules).putExtra("seed", m.seed).putExtra("sizeM", m.sizeM)
                    .putExtra("sun", m.sun).putExtra("planet", m.planet).putExtra("laps", m.laps).putExtra("rivals", m.rivals).putExtra("host", m.host).putExtra("join", join))
                if (m.together) android.app.AlertDialog.Builder(this).setTitle(tr("Race together"))
                    .setMessage(tr("{0} has a race waiting on this wifi. Join it and fly one of the ships?", m.host))
                    .setPositiveButton(tr("JOIN THE RACE")) { _, _ -> Age.need(this@HomeActivity) { go(true) } }.setNegativeButton(tr("WATCH ON SCREEN")) { _, _ -> go(false) }
                    .apply { if (RaceView.arAvailable(this@HomeActivity)) setNeutralButton(tr("WATCH IN THE ROOM")) { _, _ -> go(false, true) } }.show()
                else if (RaceView.arAvailable(this)) android.app.AlertDialog.Builder(this).setTitle(tr("A race is on nearby"))
                    .setMessage(tr("{0} is racing right now on this wifi. Watch it live in the room (the race on the floor or table, walk round it) or on the screen?", m.host))
                    .setPositiveButton(tr("IN THE ROOM")) { _, _ -> go(false, true) }.setNegativeButton(tr("ON THE SCREEN")) { _, _ -> go(false) }.show()
                else Look.confirm(this, tr("A race is on nearby"), tr("{0} is racing right now on this wifi. Watch it live?", m.host), tr("WATCH LIVE")) { go(false) }
            }
        }, 1500)
    }

    /** The venue's own settings: its name, its specials (one per line), commentators on or off. */
    private fun venueScreen() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding((20 * dp).toInt(), (8 * dp).toInt(), (20 * dp).toInt(), 0) }
        val name = android.widget.EditText(this).apply { hint = tr("Venue name (e.g. The Harbor Tap)"); setText(Venue.name(this@HomeActivity)); isSingleLine = true }
        val specials = android.widget.EditText(this).apply { hint = tr("Specials, one per line (e.g. happy hour until 7, two-for-one wings)"); setText(Venue.specials(this@HomeActivity).joinToString("\n")); minLines = 3 }
        val voices = android.widget.CheckBox(this).apply { text = tr("Commentators Lyra and Dex"); isChecked = Settings.voicesOn(this@HomeActivity) }
        box.addView(name); box.addView(specials); box.addView(voices)
        android.app.AlertDialog.Builder(this).setTitle(tr("VENUE")).setView(box)
            .setPositiveButton(tr("SAVE")) { _, _ -> Venue.save(this, name.text.toString(), specials.text.toString(), voices.isChecked); Settings.set(this, "voicesOn", voices.isChecked) }
            .setNegativeButton(tr("Cancel"), null).show()
    }

    /** Show a size; when `save`, keep it and make the track for it. */
    private fun showSize(m: Float, save: Boolean) {
        sizeValue.text = TrackChoice.label(m); sizeWhere.text = TrackChoice.where(m)
        if (save) { TrackChoice.setSizeM(this, m); makeTrack() }
    }

    /** Make the track away from the screen thread (it can take a second on a slow phone). */
    private fun makeTrack() {
        val seed = TrackChoice.raceSeed(this); val m = TrackChoice.sizeM(this); val job = ++making
        trackInfo.text = tr("Making the track..."); preview.animate().alpha(0.35f).setDuration(120).start()
        Thread {
            val t = TrackChoice.track(seed, m)
            ui.post {
                if (job != making || isFinishing) return@post
                preview.track = t; preview.animate().alpha(1f).setDuration(220).start()
                trackInfo.text = (TrackChoice.planet(this)?.let { tr("Planet {0}, track {1}: ", it.name, t.seed) } ?: tr("Free track {0}: ", t.seed)) + TrackChoice.describe(t, m)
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
        card.addView(Look.text(this, 11f, Color.argb(0xAA, 255, 255, 255), true).apply { text = tr("SUN"); letterSpacing = 0.15f })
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
        card.addView(Look.text(this, 11f, Color.argb(0xAA, 255, 255, 255), true).apply { text = tr("PLANET"); letterSpacing = 0.15f })
        card.addView(View(this), LinearLayout.LayoutParams(1, (6 * dp).toInt()))
        planetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        card.addView(planetRow, LinearLayout.LayoutParams(w, -2))
        card.addView(View(this), LinearLayout.LayoutParams(1, (6 * dp).toInt()))
        planetName = Look.text(this, 14f, bold = true); card.addView(planetName, LinearLayout.LayoutParams(w, -2))
        planetHow = Look.text(this, 11f, Color.argb(0xCC, 255, 255, 255)); card.addView(planetHow, LinearLayout.LayoutParams(w, -2))
        card.addView(Look.text(this, 9f, Color.argb(0x77, 255, 255, 255)).apply { text = tr("Sun images: NOAA GOES-19 SUVI (public domain). Not endorsed by NOAA."); setPadding(0, (8 * dp).toInt(), 0, 0) }, LinearLayout.LayoutParams(w, -2))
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
        if (::tint.isInitialized && current == 1) { paintTint(panelColor(1)); lightCrumb(1) }
        sunName.text = sn.name; sunName.setShadowLayer(16f, 0f, 0f, Palette.argb(sn.color, 0.9f))
        sunLine.text = tr("Sun {0} of 6 · {1} · {2}", sn.index + 1, arrayOf("", tr("kind"), tr("fierce"), tr("harsh"))[sn.harshness], tr(sn.force()).lowercase())
        planetRow.removeAllViews()
        for (i in -1 until 5) {
            val on = i == pi
            val chip = Look.text(this, 12f, bold = true).apply {
                gravity = Gravity.CENTER
                if (i < 0) { text = tr("FREE"); background = Look.glass(this@HomeActivity, 14f, if (on) Palette.argb(sn.color, 0.45f) else Color.argb(0x44, 10, 12, 30), if (on) Color.WHITE else Color.argb(0x50, 255, 255, 255)) }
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
        if (pl == null) { planetName.text = tr("Free track under {0}", sn.name); planetHow.text = tr("A new track from NEW TRACK. {0}", tr(sn.forceHow())) }
        else { planetName.text = "${pl.index + 1} ${pl.name} · ${tr(pl.twist.label)}"; planetHow.text = tr(sn.forceHow()) + " " + tr(pl.twist.how) }
    }

    override fun onPause() { super.onPause(); sunPic.onPause(); ui.removeCallbacks(lookAround); Season.changed = null; Season.question = null; Season.answered = null; Nearby.leave(this) }
    // ---------- my other phones and people I raced (founder, Dec 23: "recognize previous multiplayers and reconnect automatically") ----------
    private lateinit var offer: LinearLayout; private lateinit var offerText: TextView; private var offerFrom: Nearby.Seen? = null; private var refused = 0L; private var refusedId = 0
    /** Slides in at the top when someone known is hosting: one tap and you fly in their race. Never joins without the tap. */
    private fun buildOffer() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; background = Look.glass(this@HomeActivity, 30f, Color.argb(0xEE, 14, 14, 34), Palette.argb(Palette.floors[1])); setPadding((20 * dp).toInt(), (6 * dp).toInt(), (6 * dp).toInt(), (6 * dp).toInt()); visibility = View.GONE
        offerText = Look.text(this@HomeActivity, 15f, bold = true); addView(offerText)
        addView(small(tr("NOT NOW")) { refusedId = offerFrom?.id ?: 0; refused = System.currentTimeMillis(); showOffer(null) }, LinearLayout.LayoutParams((96 * dp).toInt(), (48 * dp).toInt()).apply { marginStart = (16 * dp).toInt() })
        var b: TextView? = null
        b = big(tr("JOIN"), Palette.floors[1]) { val s = offerFrom; if (s != null) joinFriend(b!!, s) }; addView(b, LinearLayout.LayoutParams((112 * dp).toInt(), (48 * dp).toInt()).apply { marginStart = (12 * dp).toInt() }) }
    private fun showOffer(s: Nearby.Seen?) {
        val was = offerFrom != null; offerFrom = s; offer.animate().cancel()
        if (s == null) { if (was) offer.animate().alpha(0f).translationY(-24 * dp).setDuration(160).withEndAction { offer.visibility = View.GONE }.start(); return }
        offerText.text = if (Nearby.isMine(this, s.id)) tr("Your other phone is hosting a race") else tr("{0} is waiting for you", s.name)
        if (!was) { offer.visibility = View.VISIBLE; offer.alpha = 0f; offer.translationY = -24 * dp }
        offer.animate().alpha(1f).translationY(0f).setDuration(260).setInterpolator(easeOut).withEndAction(null).start()
    }
    private val lookAround = object : Runnable { override fun run() {
        val s = Nearby.knownHost(this@HomeActivity)?.takeIf { it.id != refusedId || System.currentTimeMillis() - refused > 120_000 }
        if (s?.id != offerFrom?.id && !joining) showOffer(s)
        ui.postDelayed(this, 700) } }
    private var joining = false
    private lateinit var gpLine: TextView
    /** Where your Grand Prix stands, under the RACE button. */
    private fun showGpLine() {
        val n = Gp.race(this); showMe(); newGp.visibility = if (Gp.needsPilot(this)) View.GONE else View.VISIBLE
        gpLine.text = if (Gp.needsPilot(this)) tr("Start one, 30 races") else if (n >= Gp.RACES) tr("Finished · the Star Captain") else tr("Race {0} of {1} · {2} points", n + 1, Gp.RACES, Gp.points(this)[0])
    }
    private lateinit var testerLine: TextView
    private lateinit var updateBtn: TextView
    private fun showTester() {
        if (!BuildConfig.TESTER || !::testerLine.isInitialized) return
        val d = Tester.days(this).size
        testerLine.text = tr("Test days {0}/{1} · ", minOf(d, Tester.DEAL_DAYS), Tester.DEAL_DAYS) + when {
            d >= Tester.DEAL_DAYS && Tester.thoughtsSent(this) -> tr("the game is yours ✓")
            Tester.thoughtsSent(this) -> tr("TELL US more")
            else -> tr("TELL US") }
        updateBtn.visibility = if (Tester.newer(this)) View.VISIBLE else View.GONE
    }

    /** TELL US: a few lines from the tester, sent with the report (counts toward the deal once). */
    private fun tellUs() {
        val d = dp
        val content = findViewById<FrameLayout>(android.R.id.content)
        val shade = FrameLayout(this).apply { setBackgroundColor(Color.argb(0xAA, 0, 0, 0)); isClickable = true }
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = Look.glass(this@HomeActivity, 20f, Color.argb(0xEE, 14, 14, 34)); setPadding((22 * d).toInt(), (18 * d).toInt(), (22 * d).toInt(), (18 * d).toInt()) }
        card.addView(Look.text(this, 18f, bold = true).apply { text = tr("Tell us what you think") })
        card.addView(View(this), LinearLayout.LayoutParams(1, (8 * d).toInt()))
        val box = android.widget.EditText(this).apply {
            hint = tr("What did you love? What was confusing? What broke?"); setHintTextColor(Color.argb(0x66, 255, 255, 255)); setTextColor(Color.WHITE); textSize = 14f
            minLines = 3; maxLines = 5; gravity = Gravity.TOP or Gravity.START; background = Look.glass(this@HomeActivity, 12f); setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            filters = arrayOf(android.text.InputFilter.LengthFilter(3900))
        }
        card.addView(box, LinearLayout.LayoutParams((440 * d).toInt(), -2))
        val said = Look.text(this, 12f, Color.rgb(255, 190, 120))
        card.addView(said, LinearLayout.LayoutParams(-2, -2).apply { topMargin = (6 * d).toInt() })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        val close = small(tr("Close")) { content.removeView(shade) }
        val send = big(tr("SEND"), Palette.player) {}
        send.setOnClickListener {
            if (box.text.isBlank()) { said.text = tr("Write something first."); return@setOnClickListener }
            send.isEnabled = false; said.text = tr("Sending…")
            Tester.send(this, "feedback", box.text.toString()) { ok ->
                send.isEnabled = true
                if (ok) { content.removeView(shade); showTester(); Toast.makeText(this, tr("Sent. Thank you!"), Toast.LENGTH_SHORT).show() }
                else said.text = tr("Not sent: no internet? Try again later.")
            }
        }
        row.addView(close, LinearLayout.LayoutParams((110 * d).toInt(), (44 * d).toInt())); row.addView(View(this), LinearLayout.LayoutParams((12 * d).toInt(), 1))
        row.addView(send, LinearLayout.LayoutParams((140 * d).toInt(), (44 * d).toInt()))
        card.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (12 * d).toInt() })
        shade.addView(card, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        content.addView(shade, FrameLayout.LayoutParams(-1, -1))
    }

    override fun onResume() { super.onResume()
        if (madeIn != L.spanish) { recreate(); return }   // the language was changed in SETTINGS
        if (!Tester.allowed(this)) { startActivity(Intent(this, GateActivity::class.java)); return }
        if (!Age.known(this)) { startActivity(Intent(this, AgeActivity::class.java)); @Suppress("DEPRECATION") overridePendingTransition(0, 0); sunPic.onResume(); return }
        if (BuildConfig.TESTER) { showTester(); Tester.checkLatest(this) { showTester() }; Tester.maybeDaily(this) }
        Season.changed = { from -> SeasonAsk.close(this); showGpLine(); Toast.makeText(this, tr("Your season came over from {0}", from), Toast.LENGTH_LONG).show() }; Season.question = { SeasonAsk.show(this) }; Season.answered = { SeasonAsk.close(this) }
        Nearby.use(this, this, sync = true); ui.removeCallbacks(lookAround); ui.post(lookAround); if (Season.waiting != null) Season.question?.invoke()
        sunPic.onResume(); if (::gpLine.isInitialized) showGpLine(); val n = TestPlan.next(this); testBtn.text = if (n == null) "TEST · DONE" else "TEST · ${n.id}" }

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
        if (!Prefs.tutorialDone(this)) { learnFirst(this, { startTutorial() }) { startRace(space) }; return }
        if (!space && RaceView.arAvailable(this) && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), 1); return
        }
        startActivity(Intent(this, RaceActivity::class.java).putExtra("space", space))
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        val i = Intent(this, RaceActivity::class.java).putExtra("space", res.firstOrNull() != PackageManager.PERMISSION_GRANTED)
        if (code == 77) i.putExtra("party", true)   // it was asked by WATCH THE PARTY
        startActivity(i)
    }

    companion object {
        /** The first race on this phone: the guided lap is offered, not forced (founder, Dec 24). */
        fun learnFirst(a: Activity, learn: () -> Unit, race: () -> Unit) = Look.confirm(a, tr("Your first race?"), tr("One short lap shows you every piece of the track. You can always find it in Practice."), tr("LEARN FIRST"), tr("RACE NOW"), { Prefs.setTutorialDone(a); race() }) { Prefs.setTutorialDone(a); learn() }
        fun askStartOver(a: Activity, after: () -> Unit = {}) {
            val first = TestPlan.steps.first()
            Look.confirm(a, "Start over from ${first.id}?", "Every step is marked not run again. Earlier results stay on the phone in their own dated folder.", "Start over") {
                TestPlan.startOver(a); after()
                (a as? HomeActivity)?.onResume()
            }
        }
    }
}
