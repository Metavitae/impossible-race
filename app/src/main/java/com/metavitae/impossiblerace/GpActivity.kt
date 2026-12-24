package com.metavitae.impossiblerace

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.metavitae.impossiblerace.engine.Cosmos
import com.metavitae.impossiblerace.engine.Race
import java.util.Locale

/**
 * The Grand Prix journey (founder, Nov 11), one screen after another with the depth-swap
 * (the screen you leave sinks back, the next comes forward, each tinted by its Sun or planet):
 *   the Sun (once, before its first planet) → the planet → the track (START) → the race
 *   → results and points → prize money → the marketplace (parts made under the next Sun) → the next planet …
 * Progress lives in [Gp]; leaving and coming back carries on where you were.
 */
class GpActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private val dp get() = resources.displayMetrics.density
    private lateinit var stage: FrameLayout
    private lateinit var tint: View
    private var current: View? = null
    private var tintColor = Color.TRANSPARENT
    private val easeOut = android.view.animation.PathInterpolator(0.23f, 1f, 0.32f, 1f)
    private var sunViews = ArrayList<SunCardView>()
    private var shownRace = -2; private var shownResult = false; private var shownNames = ""

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = FrameLayout(this).apply { background = Look.space() }
        tint = View(this); root.addView(tint, FrameLayout.LayoutParams(-1, -1))
        stage = FrameLayout(this); root.addView(stage, FrameLayout.LayoutParams(-1, -1))
        val home = Look.text(this, 12f, bold = true).apply { text = "‹ HOME"; letterSpacing = 0.12f; setPadding((12 * dp).toInt(), (6 * dp).toInt(), (12 * dp).toInt(), (6 * dp).toInt())
            background = Look.glass(this@GpActivity, 14f); setOnClickListener { finish() } }
        root.addView(home, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { leftMargin = (16 * dp).toInt(); topMargin = (12 * dp).toInt() })
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        Season.changed = { recreate() }; Nearby.use(this, this, sync = true)   // my other phone raced: this screen starts again where the season stands now
        for (s in sunViews) s.onResume()
        // the names were changed on the PILOTS page: draw this screen again with them
        val nms = (1..5).joinToString { Gp.pilotName(it) }; if (nms != shownNames) { shownNames = nms; shownRace = -2; shownResult = false }
        // where the Grand Prix stands decides the first screen: the results of the race just run, or the next race's way in
        val race = Gp.race(this); val res = Gp.result(this) != null
        if (res) { if (!(shownResult && race == shownRace && current != null)) { shownRace = race; shownResult = true; show(resultsPanel()) }; return }
        shownResult = false
        if (race >= Gp.RACES) { if (shownRace != race || current == null) { shownRace = race; show(finalePanel()) }; return }
        nextStep(race)
    }

    /**
     * The way into a race: the cinematic presentations play first, each once (the Grand Prix's origin before race 1,
     * the Sun's system before its first planet, then the planet), told by the narrator over the founder's sheets.
     * Then the track and START.
     */
    private fun nextStep(race: Int) {
        val want = listOfNotNull(if (race == 0) "origin" else null, if (race % 5 == 0) "sun" else null, "planet")
        val st = Gp.cineStage(this, race)
        if (st < want.size) {
            Gp.setCineStage(this, race, st + 1)
            val pl = Cosmos.planet(race)
            startActivity(Intent(this, CinemaActivity::class.java).putExtra("mode", want[st]).putExtra("sun", pl.sun.index).putExtra("planet", race))
            @Suppress("DEPRECATION") overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            return
        }
        if (shownRace != race || current == null) { shownRace = race; val pl = Gp.planet(this)!!; show(trackPanel(pl), col(pl.color)) }
    }
    override fun onPause() { super.onPause(); Season.changed = null; Nearby.leave(this); for (s in sunViews) s.onPause() }

    // ---------- the depth-swap ----------
    private fun show(next: View, color: Int = tintColor) {
        val out = current; current = next
        next.alpha = 0f
        stage.addView(next, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        // measure at its natural size first, then shrink the whole panel to fit (a squeezed panel cut its last button)
        stage.post {
            val k = measureFit(next)
            next.scaleX = 1.10f * k; next.scaleY = 1.10f * k
            next.animate().alpha(1f).scaleX(k).scaleY(k).setStartDelay(60).setDuration(420).setInterpolator(easeOut).start()
        }
        out?.animate()?.cancel()
        out?.animate()?.alpha(0f)?.scaleX(out.scaleX * 0.86f)?.scaleY(out.scaleY * 0.86f)?.setStartDelay(0)?.setDuration(420)?.setInterpolator(easeOut)?.withEndAction {
            stage.removeView(out); (out as? ViewGroup)?.let { g -> dropSuns(g) } }?.start()
        if (color != tintColor) {
            android.animation.ValueAnimator.ofArgb(tintColor, color).apply { duration = 420; interpolator = easeOut; addUpdateListener { paintTint(it.animatedValue as Int) } }.start()
        }
        tintColor = color
    }
    /** Size a panel to its natural size and return the scale that fits it on the screen. */
    private fun measureFit(v: View): Float {
        val free = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        v.measure(free, free)
        val nw = v.measuredWidth; val nh = v.measuredHeight
        val aw = stage.width - 24 * dp; val ah = stage.height - 60 * dp
        v.layoutParams = FrameLayout.LayoutParams(nw, nh, Gravity.CENTER).apply { topMargin = (16 * dp).toInt() }
        return if (nw > 0 && nh > 0) minOf(1f, aw / nw, ah / nh) else 1f
    }
    /** A panel whose text changed after it arrived: measure again (no animation). */
    private fun refit(v: View) { if (v.parent == null) return; v.animate().cancel(); val k = measureFit(v); v.alpha = 1f; v.scaleX = k; v.scaleY = k }

    private fun dropSuns(g: ViewGroup) { for (i in 0 until g.childCount) { val c = g.getChildAt(i); if (c is SunCardView) { c.onPause(); sunViews.remove(c) } else if (c is ViewGroup) dropSuns(c) } }
    private fun paintTint(c: Int) {
        tint.background = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT; gradientRadius = resources.displayMetrics.widthPixels * 0.7f
            colors = intArrayOf(Color.argb(0x40, Color.red(c), Color.green(c), Color.blue(c)), Color.TRANSPARENT)
        }
    }
    private fun col(c: FloatArray) = Palette.argb(c, 1f)

    // ---------- building blocks ----------
    private fun panel(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
        background = Look.glass(this@GpActivity, 22f); setPadding((24 * dp).toInt(), (16 * dp).toInt(), (24 * dp).toInt(), (18 * dp).toInt()) }
    private fun label(t: String, c: Int = Color.argb(0xAA, 255, 255, 255)) = Look.text(this, 11f, c, true).apply { text = t; letterSpacing = 0.18f; gravity = Gravity.CENTER }
    private fun title(t: String, c: Int) = Look.text(this, 30f, bold = true).apply { text = t; gravity = Gravity.CENTER; setShadowLayer(18f, 0f, 0f, c) }
    private fun body(t: String, w: Int = 380) = Look.text(this, 13f, Color.argb(0xDD, 255, 255, 255)).apply { text = t; gravity = Gravity.CENTER; maxWidth = (w * dp).toInt() }
    private fun gap(h: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, (h * dp).toInt()) }
    private fun button(t: String, c: FloatArray? = null, onTap: () -> Unit) = Look.text(this, if (c != null) 17f else 14f, bold = true).apply {
        text = t; gravity = Gravity.CENTER
        background = if (c != null) Look.glass(this@GpActivity, 26f, Palette.argb(c, 0.85f), Palette.argb(c)) else Look.glass(this@GpActivity, 22f)
        setPadding((26 * dp).toInt(), (12 * dp).toInt(), (26 * dp).toInt(), (12 * dp).toInt())
        setOnClickListener { onTap() }
    }
    private fun LinearLayout.add(v: View, w: Int = -2, h: Int = -2) {
        // a spacer keeps its own fixed size (a plain View on wrap-content would swallow the whole panel)
        if (w == -2 && h == -2 && v.layoutParams is LinearLayout.LayoutParams) { addView(v); return }
        addView(v, LinearLayout.LayoutParams(if (w > 0) (w * dp).toInt() else w, if (h > 0) (h * dp).toInt() else h))
    }
    private fun raceLine(n: Int): String { val pl = Cosmos.planet(n); return "RACE ${n + 1} OF ${Gp.RACES}  ·  SUN ${pl.sun.index + 1}  ·  PLANET ${pl.index + 1} OF 5" }

    // ---------- 1. the Sun ----------
    private fun sunPanel(sn: Cosmos.Sun): View {
        val p = panel()
        p.add(label("SUN ${sn.index + 1} OF 6"))
        val pic = SunCardView(this).apply { kind = sn.index }; sunViews.add(pic)
        p.add(pic, 300, 130)
        p.add(title(sn.name, col(sn.color)))
        p.add(gap(4))
        p.add(body(Gp.SUN_STORY[sn.index]))
        p.add(gap(8))
        p.add(body("On every planet here: ${sn.force().lowercase()}. ${sn.forceHow()}").apply { setTextColor(col(sn.color)) })
        val home = (0 until 6).filter { Gp.homeSun(it) == sn.index }.joinToString(", ") { if (it == 0) "your" else Gp.pilotName(it).substringBefore(' ') + "'s" }
        if (home.isNotEmpty()) { p.add(gap(6)); p.add(body("Home Sun of $home ship: faster here.").apply { textSize = 12f }) }
        p.add(gap(16))
        p.add(button("MEET ITS PLANETS  ›", sn.color) { show(planetPanel(Gp.planet(this)!!), col(Gp.planet(this)!!.color)) })
        paintTint(col(sn.color)); tintColor = col(sn.color)
        return p
    }

    // ---------- 2. the planet ----------
    private fun planetPanel(pl: Cosmos.Planet): View {
        val p = panel()
        p.add(label(raceLine(Gp.race(this))))
        p.add(gap(10))
        val disc = View(this).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL
            colors = intArrayOf(col(pl.color), Palette.argb(pl.band, 1f)); gradientType = GradientDrawable.RADIAL_GRADIENT; gradientRadius = 60 * dp
            if (pl.rings) setStroke((3 * dp).toInt(), Color.argb(0xAA, 255, 255, 255)) } }
        p.add(disc, 96, 96)
        p.add(gap(8))
        p.add(title(pl.name, col(pl.color)))
        p.add(label("UNDER ${pl.sun.name.uppercase()}", col(pl.sun.color)))
        p.add(gap(8))
        p.add(body("${pl.twist.label}: ${pl.twist.how}\nUnder ${pl.sun.name}: ${pl.sun.forceHow()}"))
        p.add(gap(16))
        p.add(button("SEE THE TRACK  ›", pl.color) { show(trackPanel(pl)) })
        if (current == null) { paintTint(col(pl.color)); tintColor = col(pl.color) }
        return p
    }

    // ---------- 3. the track, and START ----------
    private fun trackPanel(pl: Cosmos.Planet): View {
        val p = panel()
        p.add(label("${pl.name.uppercase()} · THE TRACK"))
        val pv = TrackPreview(this); p.add(pv, 300, 120)
        val info = body("Making the track..."); p.add(info)
        val m = TrackChoice.sizeM(this)
        Thread { val t = TrackChoice.track(pl.seed, m); ui.post { if (!isFinishing) { pv.track = t; info.text = TrackChoice.describe(t, m) + "\n3 laps · 6 pilots"; refit(p) } } }.start()
        p.add(gap(8))
        val st = Gp.standings(this); val me = st.indexOfFirst { it.first == 0 } + 1
        p.add(body(if (Gp.race(this) == 0) "The Grand Prix starts here. Points for the first six, prize money for you." else "You are P$me in the Grand Prix with ${Gp.points(this)[0]} points · ${Gp.money(this)} credits").apply { textSize = 12f })
        p.add(gap(14))
        p.add(button("START  ›", Palette.player) { start(Gp.race(this)) })
        // founder, Nov 15: up to six pilots. Friends on the same wifi tap RACE A FRIEND › JOIN; the race counts in each one's own season
        p.add(gap(8))
        p.add(button("START WITH FRIENDS  ›") { if (!Prefs.tutorialDone(this)) start(Gp.race(this)) else Age.need(this) { Look.withName(this) { startActivity(Intent(this, RaceActivity::class.java).putExtra("space", true).putExtra("gp", Gp.race(this)).putExtra("together", true)) } } })
        return p
    }
    private var pendingRace = -1
    private fun start(n: Int) {
        if (!Prefs.tutorialDone(this)) { Prefs.setTutorialDone(this); startActivity(Intent(this, RaceActivity::class.java).putExtra("tutorial", true).putExtra("space", true)); return }
        val ar = RaceView.arAvailable(this)
        if (ar && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { pendingRace = n; requestPermissions(arrayOf(Manifest.permission.CAMERA), 1); return }
        startActivity(Intent(this, RaceActivity::class.java).putExtra("space", !ar).putExtra("gp", n))
    }
    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        if (pendingRace < 0) return
        startActivity(Intent(this, RaceActivity::class.java).putExtra("space", res.firstOrNull() != PackageManager.PERMISSION_GRANTED).putExtra("gp", pendingRace)); pendingRace = -1
    }

    // ---------- 4. results and points ----------
    private fun resultsPanel(): View {
        val res = Gp.result(this) ?: return trackPanel(Gp.planet(this)!!)
        val pl = Cosmos.planet(Gp.race(this))
        val p = panel()
        p.add(label("RESULTS · ${pl.name.uppercase()}"))
        p.add(gap(6))
        val my = res.firstOrNull { it.first == 0 }?.second ?: 0
        p.add(title(when (my) { 1 -> "You won!"; 2 -> "2nd place"; 3 -> "3rd place"; 0 -> "Race over"; else -> "${my}th place" }, col(Palette.player)))
        p.add(gap(8))
        val est = Gp.resultEstimated(this)
        for ((who, place, time) in res) {
            val pts = if (time >= 0) Gp.PTS.getOrElse(place - 1) { 0 } else 0
            // a friend who flew this pilot's ship shows by their own name (★); a ship still racing at the end gets an estimated time (~)
            val nm = Gp.resultName(this, who)?.let { "★ $it" }
            p.add(row("$place", who, if (time < 0) "OUT" else if (time > 0) String.format(Locale.US, if (who in est) "~%.1f s" else "%.2f s", time) else "", "+$pts", who == 0, nm))
        }
        if (est.isNotEmpty()) p.add(body("~ still racing at the end: the time is an estimate").apply { textSize = 11f })
        p.add(gap(14))
        p.add(button("PRIZES  ›", Palette.player) { show(prizesPanel()) })
        paintTint(col(pl.color)); tintColor = col(pl.color)
        return p
    }
    /** One line: place, the pilot's colour dot and name, a middle text, a right text. */
    private fun row(place: String, who: Int, mid: String, right: String, me: Boolean, name: String? = null): View {
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding((10 * dp).toInt(), (3 * dp).toInt(), (10 * dp).toInt(), (3 * dp).toInt())
            if (me) background = Look.glass(this@GpActivity, 8f, Color.argb(0x44, 255, 255, 255)) }
        fun cell(t: String, w: Int, c: Int = Color.WHITE, g: Int = Gravity.START) = Look.text(this, 13f, c, true).apply { text = t; gravity = g; maxLines = 1 }.also { r.addView(it, LinearLayout.LayoutParams((w * dp).toInt(), -2)) }
        cell(place, 26)
        r.addView(Pilots.face(this, who, 26), LinearLayout.LayoutParams((26 * dp).toInt(), (26 * dp).toInt()).apply { marginEnd = (8 * dp).toInt() })
        cell(name ?: Gp.pilotName(who), 140)
        r.setOnClickListener { Pilots.card(this, who) }   // tap a pilot: meet them
        cell(mid, 90, Color.argb(0xBB, 255, 255, 255), Gravity.END)
        cell(right, 60, Color.rgb(255, 230, 140), Gravity.END)
        return r
    }

    // ---------- 5. prize money (and the Grand Prix standings) ----------
    private fun prizesPanel(): View {
        val p = panel()
        p.add(label("PRIZE MONEY"))
        val prize = Gp.lastPrize(this); val my = Gp.myPlace(this)
        p.add(title("+$prize", Color.rgb(255, 210, 90)))
        p.add(body(if (prize > 0) "credits for P$my" else "no prize this time").apply { textSize = 12f })
        Gp.lastLeapBonus(this).takeIf { it > 0 }?.let { b -> p.add(body("+$b leap bonus · ${b / Gp.LEAP_BONUS} clean ${if (b / Gp.LEAP_BONUS == 1) "leap" else "leaps"}").apply { textSize = 12f; setTextColor(Color.rgb(150, 230, 255)) }) }
        p.add(body("You have ${Gp.money(this)} credits").apply { setTextColor(Color.rgb(255, 230, 140)) })
        p.add(gap(10))
        p.add(label("GRAND PRIX STANDINGS · tap a pilot to meet them"))
        for ((i, e) in Gp.standings(this).withIndex()) p.add(row("${i + 1}", e.first, "", "${e.second} pts", e.first == 0))
        p.add(gap(14))
        p.add(button("MARKETPLACE  ›", floatArrayOf(1f, 0.82f, 0.35f)) { show(marketPanel()) })
        return p
    }

    // ---------- 6. the marketplace ----------
    private fun marketPanel(): View {
        val next = (Gp.race(this) + 1).coerceAtMost(Gp.RACES - 1)
        val sn = Cosmos.planet(next).sun
        val p = panel()
        p.add(label("MARKETPLACE"))
        p.add(body("Parts made under ${sn.name}, the Sun of your next race: there they work 1.5 times as well.").apply { textSize = 12f; setTextColor(col(sn.color)) })
        val money = Look.text(this, 15f, Color.rgb(255, 230, 140), true).apply { gravity = Gravity.CENTER }
        p.add(money)
        p.add(gap(6))
        val effect = arrayOf("top speed", "lane change", "shot and rocket speed", "shield time", "radar sphere")
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun refresh() {
            money.text = "${Gp.money(this)} credits"
            rows.removeAllViews()
            val lv = Gp.parts(this); val ps = Gp.partSun(this)
            for (i in 0 until 4) {   // part 5, the radar, left the shop with the radar spheres (founder, Nov 15)
                val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, (3 * dp).toInt(), 0, (3 * dp).toInt()) }
                // what the next level looks like (at the top: what you have)
                r.addView(android.widget.ImageView(this).apply { scaleType = android.widget.ImageView.ScaleType.FIT_CENTER; contentDescription = "${Race.PART_NAMES[i]} level ${(lv[i] + 1).coerceAtMost(Gp.MAX_LEVEL)}"
                    try { setImageBitmap(assets.open("parts/$i${(lv[i] + 1).coerceAtMost(Gp.MAX_LEVEL)}.webp").use { android.graphics.BitmapFactory.decodeStream(it) }) } catch (e: Exception) { } }, LinearLayout.LayoutParams((56 * dp).toInt(), (42 * dp).toInt()).apply { rightMargin = (8 * dp).toInt() })
                r.addView(Look.text(this, 14f, bold = true).apply { text = Race.PART_NAMES[i] }, LinearLayout.LayoutParams((86 * dp).toInt(), -2))
                r.addView(Look.text(this, 14f, Color.rgb(255, 210, 90), true).apply { text = "●".repeat(lv[i]) + "○".repeat(Gp.MAX_LEVEL - lv[i]) }, LinearLayout.LayoutParams((56 * dp).toInt(), -2))
                val made = if (ps[i] >= 0) " · ${Cosmos.SUNS[ps[i]].name}-made" else ""
                r.addView(Look.text(this, 11f, Color.argb(0xBB, 255, 255, 255)).apply { text = "+${String.format(Locale.US, "%.1f", Race.PART_STEP[i] * 100).removeSuffix(".0")}% ${effect[i]}$made"; maxLines = 1 }, LinearLayout.LayoutParams((210 * dp).toInt(), -2))
                val buy = if (lv[i] >= Gp.MAX_LEVEL) Look.text(this, 12f, Color.argb(0x88, 255, 255, 255), true).apply { text = "TOP" ; gravity = Gravity.CENTER }
                    else button("${Gp.PRICE[lv[i]]}") {
                        if (Gp.buy(this, i, sn.index)) refresh() else money.animate().translationX(8 * dp).setDuration(60).withEndAction { money.animate().translationX(0f).setDuration(120).start() }.start()
                    }.apply { textSize = 12f; setPadding((14 * dp).toInt(), (6 * dp).toInt(), (14 * dp).toInt(), (6 * dp).toInt()); alpha = if (Gp.money(this@GpActivity) >= Gp.PRICE[lv[i]]) 1f else 0.45f }
                r.addView(buy, LinearLayout.LayoutParams((84 * dp).toInt(), -2))
                rows.addView(r)
            }
        }
        refresh()
        p.add(rows)
        p.add(gap(12))
        p.add(button(if (Gp.race(this) + 1 >= Gp.RACES) "THE FINALE  ›" else "NEXT RACE  ›", Palette.player) {
            Gp.advance(this); shownResult = false
            val n = Gp.race(this)
            if (n >= Gp.RACES) { shownRace = n; show(finalePanel()) } else { shownRace = -2; nextStep(n) }
        })
        return p
    }

    // ---------- the end: the Star Captain (the big final race comes later) ----------
    private fun finalePanel(): View {
        val p = panel()
        p.add(label("THE SIX SUNS GRAND PRIX IS OVER"))
        val st = Gp.standings(this); val champ = st.first().first
        // a real person is the Star Captain, with any of the six pilots: the celebration, the credits and the two roads, once.
        // The computer won: the short scene (founder, Dec 22)
        if (Gp.byPerson(this, champ)) { if (!Gp.endingSeen(this)) { Gp.setStar(this, champ); startActivity(Intent(this, CinemaActivity::class.java).putExtra("mode", "end").putExtra("who", champ)) } }
        else if (!Gp.rivalSeen(this)) { Gp.setRivalSeen(this); startActivity(Intent(this, RivalCaptainActivity::class.java).putExtra("who", champ)) }
        p.add(title(if (champ == 0) "You are the Star Captain!" else "${if (Gp.byPerson(this, champ)) Gp.starName(this, champ) else Gp.pilotName(champ)} is the Star Captain", col(Gp.pilotColor(champ))))
        p.add(gap(8))
        for ((i, e) in st.withIndex()) p.add(row("${i + 1}", e.first, "", "${e.second} pts", e.first == 0))
        p.add(gap(14))
        p.add(button("NEW GRAND PRIX", Palette.player) { Gp.reset(this); shownRace = -2; nextStep(0) })
        return p
    }
}

private typealias ViewGroup = android.view.ViewGroup
