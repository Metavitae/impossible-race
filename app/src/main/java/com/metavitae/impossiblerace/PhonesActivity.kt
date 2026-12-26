package com.metavitae.impossiblerace

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** MY PHONES: link this player's phones so they share one season, the people raced before, and the seasons kept as copies. */
class PhonesActivity : Activity() {
    private val dp get() = resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).toInt()
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var col: LinearLayout; private lateinit var root: FrameLayout
    private var shown = ""; private var trying = false; private var note = ""; private var codeCard: View? = null; private var answer: ((Boolean) -> Unit)? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        root = FrameLayout(this).apply { background = Look.space() }
        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(24), px(68), px(24), px(28)) }
        root.addView(ScrollView(this).apply { addView(col) }, FrameLayout.LayoutParams(-1, -1))
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(16), px(10), px(24), px(8)); setBackgroundColor(Color.argb(0xE6, 6, 5, 20)) }
        bar.addView(button(tr("‹ BACK")) { finish() })
        bar.addView(Look.text(this, 20f, bold = true).apply { text = tr("MY PHONES"); letterSpacing = 0.1f; setPadding(px(16), 0, 0, 0) })
        root.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        setContentView(root)
    }
    override fun onResume() {
        super.onResume()
        Nearby.ask = { code, a -> showCode(code, a) }
        Nearby.linked = { m -> trying = false; closeCode(); note = if (m != null) tr("Linked with {0}. From now on both phones share one season.", m.name) else tr("Not linked. Check that both phones are on this page and on the same wifi, then try again."); shown = "" }
        Season.answered = { SeasonAsk.close(this) }; Season.changed = { from -> SeasonAsk.close(this); note = tr("This season just came over from {0}.", from); shown = "" }; Season.question = { SeasonAsk.show(this) }
        Nearby.use(this, this, linking = true, sync = true); ui.post(tick)
        if (Season.waiting != null) SeasonAsk.show(this)
    }
    override fun onPause() { super.onPause(); ui.removeCallbacks(tick); answer?.invoke(false); closeCode(); Nearby.ask = null; Nearby.linked = null; Season.changed = null; Season.question = null; Season.answered = null; Nearby.leave(this) }
    private val tick = object : Runnable { override fun run() { draw(); ui.postDelayed(this, 700) } }

    /** Drawn again only when something is different, so a tap never lands on a button that just moved. */
    private fun draw() {
        val mine = Nearby.mine(this); val near = Nearby.seen.values.filter { it.linking && mine.none { m -> m.id == it.id } }.sortedBy { it.id }
        val folk = Nearby.players(this); val copies = Season.copies(); val card = Season.mineCard()
        val now = mine.joinToString { "${it.id}${Nearby.seen[it.id]?.fresh}" } + "|" + near.joinToString { "${it.id}${it.name}" } + "|" + folk.joinToString { "${it.id}${it.races}${Nearby.seen[it.id]?.fresh}" } + "|" + copies.joinToString { it.first.name } + "|" + note + trying + card.line + Season.waiting?.line
        if (now == shown) return; shown = now; col.removeAllViews()

        head(tr("YOUR SEASON"), null)
        line(card.line + (if (card.by.isNotEmpty() && mine.isNotEmpty()) tr(" · last raced on {0}", card.by) else ""), 15f, Color.WHITE)
        if (note.isNotEmpty()) line(note, 14f, Color.rgb(255, 205, 110))
        if (Season.waiting != null) row(tr("Your phones have two different seasons."), null, tr("CHOOSE ONE"), true) { SeasonAsk.show(this) }

        head(tr("LINKED PHONES"), if (mine.isEmpty()) tr("Do you play on more than one phone? Link them once: start a season on one, carry on with it on the other.") else tr("They trade the season by themselves when both have the game's menu open on the same wifi or hotspot."))
        for (m in mine) row(m.name, if (Nearby.seen[m.id]?.fresh == true) tr("Here now") else tr("Not nearby"), tr("UNLINK")) { Look.confirm(this, tr("Unlink {0}?", m.name), tr("Each phone keeps the season it has now, and they stop sharing. Do the same on the other phone."), tr("UNLINK")) { Nearby.unlink(this, m.id); note = "" } }

        head(if (mine.isEmpty()) tr("LINK A PHONE") else tr("LINK ANOTHER PHONE"), tr("Open this same page on your other phone (Settings, My phones), on the same wifi or hotspot. It appears here."))
        for (s in near) row(s.name, tr("On this page now"), if (trying) tr("WAIT…") else tr("LINK"), true) { if (!trying) { trying = true; note = ""; Nearby.link(s); ui.postDelayed({ if (codeCard == null) trying = false }, 9000) } }
        if (near.isEmpty()) line(tr("Looking for your other phone…"), 14f, Color.argb(0x99, 255, 255, 255))

        head(tr("PEOPLE YOU RACED"), if (folk.isEmpty()) tr("Friends you race with show up here. Next time one of them hosts nearby, the game offers to join with one tap.") else tr("When one of them hosts nearby, the game offers to join with one tap."))
        val day = SimpleDateFormat("d MMM", L.locale())
        for (f in folk) row(f.name, (if (Nearby.seen[f.id]?.fresh == true) tr("Here now · ") else "") + tr("{0} {1} · last on {2}", f.races, if (f.races == 1) tr("race") else tr("races"), day.format(Date(f.last))), tr("FORGET")) { Look.confirm(this, tr("Forget {0}?", f.name), tr("The game stops offering their races. You can still join them from RACE A FRIEND."), tr("FORGET")) { Nearby.forget(this, f.id) } }

        if (copies.isNotEmpty()) { head(tr("SEASONS KEPT AS A COPY"), tr("The ones you didn't pick. The game keeps the last ten."))
            val whenF = SimpleDateFormat("d MMM, HH:mm", L.locale())
            for ((f, k) in copies) row(k.line, tr("From {0} · {1}", k.phone, whenF.format(Date(k.at))), tr("BRING BACK")) { Look.confirm(this, tr("Bring this season back?"), tr("{0}\n\nThe season you have now is kept as a copy.", k.line), tr("BRING BACK")) { Season.bringBack(f); note = tr("That season is back.") } } }
    }
    private fun head(t: String, l: String?) {
        col.addView(Look.text(this, 15f, Color.rgb(255, 205, 110), true).apply { text = t; letterSpacing = 0.14f }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(if (col.childCount == 0) 6 else 30) })
        if (l != null) line(l, 13f, Color.argb(0xBB, 255, 255, 255))
    }
    private fun line(t: String, s: Float, c: Int) = col.addView(Look.text(this, s, c).apply { text = t; setLineSpacing(0f, 1.15f) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(6) })
    private fun row(t: String, under: String?, act: String, main: Boolean = false, go: () -> Unit) {
        val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; background = Look.glass(this@PhonesActivity, 14f); setPadding(px(16), px(8), px(8), px(8)) }
        val side = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        side.addView(Look.text(this, 16f, bold = true).apply { text = t })
        if (under != null) side.addView(Look.text(this, 12f, Color.argb(0xBB, 255, 255, 255)).apply { text = under; setPadding(0, px(4), 0, 0) })
        r.addView(side, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(12) }); r.addView(button(act, main, go).apply { contentDescription = "$act $t" })
        col.addView(r, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
    }
    private fun button(t: String, main: Boolean = false, go: () -> Unit) = Look.text(this, 13f, bold = true).apply { text = t; gravity = Gravity.CENTER; minHeight = px(48); minWidth = px(96)
        background = if (main) Look.glass(this@PhonesActivity, 24f, Palette.argb(Palette.player, 0.85f), Palette.argb(Palette.player)) else Look.glass(this@PhonesActivity, 24f); setPadding(px(18), 0, px(18), 0); setOnClickListener { go() } }

    // ---------- the six digits ----------
    private fun showCode(code: String, a: (Boolean) -> Unit) {
        closeCode(); answer = a
        val shade = FrameLayout(this).apply { setBackgroundColor(Color.argb(0xB0, 0, 0, 0)); isClickable = true }
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; background = Look.glass(this@PhonesActivity, 20f, Color.argb(0xF2, 14, 14, 34)); setPadding(px(28), px(20), px(28), px(20)) }
        card.addView(Look.text(this, 17f, bold = true).apply { text = tr("Is this number on both phones?") }, LinearLayout.LayoutParams(-2, -2))
        card.addView(Look.text(this, 46f, Color.rgb(255, 205, 110), true).apply { text = code.take(3) + " " + code.drop(3); letterSpacing = 0.1f; setPadding(0, px(14), 0, px(14)); contentDescription = code.toList().joinToString(" ") }, LinearLayout.LayoutParams(-2, -2))
        val done = Look.text(this, 13f, Color.argb(0xBB, 255, 255, 255)).apply { text = tr("Tap YES on both. Tap NO if it isn't your phone."); gravity = Gravity.CENTER }; card.addView(done, LinearLayout.LayoutParams(-2, -2))
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(0, px(18), 0, 0) }
        row.addView(button(tr("NO")) { answer = null; a(false); trying = false; closeCode() })
        row.addView(button(tr("YES, THE SAME"), true) { answer = null; a(true); row.visibility = View.INVISIBLE; done.text = tr("Now tap YES on the other phone.") }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(16) })
        card.addView(row, LinearLayout.LayoutParams(-2, -2)); shade.addView(card, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)); root.addView(shade, FrameLayout.LayoutParams(-1, -1)); codeCard = shade
        card.alpha = 0f; card.translationY = 12 * dp; card.animate().alpha(1f).translationY(0f).setDuration(200).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
    }
    private fun closeCode() { codeCard?.let { root.removeView(it) }; codeCard = null; answer = null }
    @Deprecated("Deprecated in Java") @Suppress("DEPRECATION") override fun onBackPressed() { if (codeCard != null) { answer?.invoke(false); trying = false; closeCode() } else { super.onBackPressed() } }
}

/** Two seasons grew apart: both side by side, one tap picks. Nothing is lost either way. */
object SeasonAsk {
    private const val TAG = "season-ask"
    fun close(a: Activity) { val c = a.findViewById<FrameLayout>(android.R.id.content); c.findViewWithTag<View>(TAG)?.let { c.removeView(it) } }
    fun show(a: Activity) {
        val k = Season.waiting ?: return; val content = a.findViewById<FrameLayout>(android.R.id.content); if (content.findViewWithTag<View>(TAG) != null) return
        val d = a.resources.displayMetrics.density; val me = Season.mineCard()
        fun px(v: Int) = (v * d).toInt()
        val shade = FrameLayout(a).apply { tag = TAG; setBackgroundColor(Color.argb(0xB0, 0, 0, 0)); isClickable = true }
        val card = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; background = Look.glass(a, 20f, Color.argb(0xF2, 14, 14, 34)); setPadding(px(24), px(18), px(24), px(16)) }
        card.addView(Look.text(a, 19f, bold = true).apply { text = tr("Which season do you want to keep?") }, LinearLayout.LayoutParams(-2, -2))
        card.addView(Look.text(a, 13f, Color.argb(0xCC, 255, 255, 255)).apply { text = tr("Both phones carry on with it. The other one is kept as a copy in MY PHONES."); gravity = Gravity.CENTER; setPadding(0, px(8), 0, px(16)) }, LinearLayout.LayoutParams(-2, -2))
        val row = LinearLayout(a)
        fun pick(title: String, s: Season.Card, mine: Boolean) = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; background = Look.glass(a, 16f, Color.argb(0x66, 10, 12, 30), Palette.argb(if (mine) Palette.player else Palette.floors[1])); setPadding(px(14), px(16), px(14), px(16))
            addView(Look.text(a, 12f, Palette.argb(if (mine) Palette.player else Palette.floors[1]), true).apply { text = title.uppercase(); letterSpacing = 0.1f; gravity = Gravity.CENTER })
            addView(Look.text(a, 20f, bold = true).apply { text = if (s.race >= Gp.RACES) tr("Finished") else tr("Race {0} of {1}", s.race + 1, Gp.RACES); setPadding(0, px(8), 0, px(4)) })
            addView(Look.text(a, 14f).apply { text = tr("{0} points · {1} credits", s.points, s.money) })
            contentDescription = tr("Keep the season of {0}. {1}", title, s.line); setOnClickListener { content.removeView(shade); Season.choose(mine) } }
        row.addView(pick(tr("This phone"), me, true), LinearLayout.LayoutParams(px(220), -2)); row.addView(pick(k.phone, k, false), LinearLayout.LayoutParams(px(220), -2).apply { marginStart = px(16) }); card.addView(row, LinearLayout.LayoutParams(-2, -2))   // every line as wide as it needs: one narrow line used to squeeze the rest
        card.addView(Look.text(a, 14f, Color.argb(0xCC, 255, 255, 255), true).apply { text = tr("Not now"); gravity = Gravity.CENTER; minHeight = px(48); minWidth = px(120); setOnClickListener { Season.notNow(); content.removeView(shade) } }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(8) })
        shade.addView(card, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)); content.addView(shade, FrameLayout.LayoutParams(-1, -1))
        card.alpha = 0f; card.translationY = 12 * d; card.animate().alpha(1f).translationY(0f).setDuration(200).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
    }
}
