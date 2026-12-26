package com.metavitae.impossiblerace

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.metavitae.impossiblerace.engine.Twin
import java.util.Calendar

/**
 * The player's age, and what a grown-up allows (founder, Dec 23: "the grown up check and warning comes only when the age selection
 * screen gets a needed age supervision"). Children from 9 play, so Google's Families rules apply. Everything here stays on this
 * phone: it is never sent, saved in a diary or put in the testers' note. Until the age is known, the game stays quiet, as for a child.
 */
object Age {
    private const val LINE = 13; private const val YEAR = 31_557_600_000L
    private fun p(c: Context) = c.applicationContext.getSharedPreferences("age", Context.MODE_PRIVATE)
    fun known(c: Context) = p(c).getInt("age", 0) > 0
    /** The answer grows older with the player. */
    private fun now(c: Context) = p(c).getInt("age", 0).let { if (it <= 0) 0 else it + ((System.currentTimeMillis() - p(c).getLong("at", 0)) / YEAR).toInt().coerceIn(0, 100) }
    private fun child(c: Context) = now(c) < LINE
    fun set(c: Context, age: Int) { p(c).edit().putInt("age", age).putLong("at", System.currentTimeMillis()).apply() }
    /** Ask again at the next start; what a grown-up allowed goes with the old answer, the PIN stays. */
    fun ask(c: Context) { val e = p(c).edit().remove("age").remove("at"); for (k in listOf("friends", "names", "watch", "remember")) e.remove(k); e.commit() }

    /** From 13 on everything is open unless a grown-up closed it; under 13 everything is closed until a grown-up opens it. */
    fun allowed(c: Context, key: String) = known(c) && p(c).getBoolean(key, !child(c))
    fun friends(c: Context) = allowed(c, "friends")
    fun names(c: Context) = friends(c) && allowed(c, "names")
    fun watch(c: Context) = friends(c) && allowed(c, "watch")
    fun remember(c: Context) = friends(c) && allowed(c, "remember")
    fun allow(c: Context, key: String, on: Boolean) = p(c).edit().putBoolean(key, on).apply()
    /** A grown-up said yes: friends, with the typed name. Watching by link stays as it was (off for a child). */
    fun open(c: Context) { val e = p(c).edit().putBoolean("friends", true); if (child(c)) { for (k in listOf("names", "remember")) if (!p(c).contains(k)) e.putBoolean(k, true) }; e.commit() }

    private fun seal(c: Context, pin: String) = Twin.hash("pin/${Nearby.myId(c)}/$pin")
    fun hasPin(c: Context) = p(c).contains("pin")
    fun setPin(c: Context, pin: String) = p(c).edit().putString("pin", seal(c, pin)).remove("lost").apply()
    fun isPin(c: Context, pin: String) = p(c).getString("pin", "") == seal(c, pin)
    /** Five wrong tries in a row: ten minutes of rest. */
    fun resting(c: Context) = System.currentTimeMillis() < p(c).getLong("rest", 0)
    fun wrong(c: Context) { val n = p(c).getInt("wrong", 0) + 1; val e = p(c).edit(); if (n >= 5) e.putInt("wrong", 0).putLong("rest", System.currentTimeMillis() + 600_000) else e.putInt("wrong", n); e.apply() }
    fun right(c: Context) = p(c).edit().remove("wrong").remove("rest").apply()
    /** A lost PIN can be replaced a day later, so a child can't do it in a moment. 0 = nobody asked. */
    fun lostSince(c: Context) = p(c).getLong("lost", 0)
    fun lose(c: Context) = p(c).edit().putLong("lost", System.currentTimeMillis()).apply()
    fun lostLongEnough(c: Context) = lostSince(c).let { it > 0 && System.currentTimeMillis() - it > 86_400_000L }

    var then: (() -> Unit)? = null
    /** Anything shared with other phones goes through here: straight on when allowed, else a grown-up first. */
    fun need(a: Activity, go: () -> Unit) { if (friends(a)) { go(); return }; then = go; a.startActivity(Intent(a, AgeActivity::class.java).putExtra("mode", "friends")) }
}

/** The age question (first start), the grown-up check with the safety rules, and the GROWN-UPS page. */
class AgeActivity : Activity() {
    private val dp get() = resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).toInt()
    private val gold = Color.rgb(255, 205, 110); private val soft = Color.argb(0xDD, 255, 255, 255)
    private lateinit var stage: FrameLayout
    private val mode get() = intent.getStringExtra("mode") ?: "ask"
    private var typed = ""

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        stage = FrameLayout(this).apply { background = Look.space() }; setContentView(stage)
        if (mode == "ask" && android.os.Build.VERSION.SDK_INT >= 33) onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { finishAffinity() }
        if (mode == "ask") askAge() else check()
    }
    @Deprecated("Deprecated in Java") @Suppress("DEPRECATION") override fun onBackPressed() { if (mode == "ask") finishAffinity() else { super.onBackPressed() } }
    override fun onDestroy() { super.onDestroy(); if (isFinishing && !passed) Age.then = null }
    private var passed = false

    // ---------- pieces ----------
    private fun lp(w: Int = -2, h: Int = -2, top: Int = 0, start: Int = 0) = LinearLayout.LayoutParams(w, h).apply { topMargin = px(top); marginStart = px(start) }
    private fun col() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun say(t: String, s: Float, c: Int = Color.WHITE, bold: Boolean = false) = Look.text(this, s, c, bold).apply { text = t; setLineSpacing(0f, 1.18f) }
    private fun head(t: String) = say(t, 13f, gold, true).apply { letterSpacing = 0.12f }
    private fun button(t: String, main: Boolean = false, go: () -> Unit) = Look.text(this, 15f, bold = true).apply { text = t; gravity = Gravity.CENTER; minHeight = px(48); setPadding(px(22), 0, px(22), 0)
        background = if (main) Look.glass(this@AgeActivity, 26f, Palette.argb(Palette.player, 0.85f), Palette.argb(Palette.player)) else Look.glass(this@AgeActivity, 26f); setOnClickListener { go() } }
    private fun box(w: Int, h: Int, s: Float) = Look.text(this, s, gold, true).apply { gravity = Gravity.CENTER; background = Look.glass(this@AgeActivity, 16f, Color.argb(0x99, 10, 12, 30), gold); layoutParams = LinearLayout.LayoutParams(px(w), px(h)) }
    private fun show(v: View) {
        typed = ""; stage.removeAllViews()
        val hold = FrameLayout(this).apply { minimumHeight = resources.displayMetrics.heightPixels - px(8) }
        v.setPadding(px(20), px(12), px(20), px(12))
        // The page keeps its own width and shrinks as a whole when the phone is narrower (side buttons, small phones), so no key is ever cut off.
        val free = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED); v.measure(free, free)
        hold.addView(v, FrameLayout.LayoutParams(v.measuredWidth, -2, Gravity.CENTER))
        hold.addOnLayoutChangeListener { h, _, _, _, _, _, _, _, _ -> if (v.width > 0 && h.width > 0) { val k = minOf(1f, h.width / v.width.toFloat()); v.scaleX = k; v.scaleY = k } }
        stage.addView(ScrollView(this).apply { isFillViewport = true; addView(hold, FrameLayout.LayoutParams(-1, -2)) }, FrameLayout.LayoutParams(-1, -1))
        v.alpha = 0f; v.translationY = 12 * dp; v.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(DecelerateInterpolator()).start()
    }
    /** The number pad: big keys, so nobody meets the phone's keyboard. `last` = the word on the key at the bottom right (or none). */
    private fun pad(max: Int, last: String?, ready: (String) -> Boolean, changed: (String) -> Unit, done: (String) -> Unit): View {
        typed = ""   // every page starts with empty boxes: nothing typed on the page before may show here
        val g = col(); var next: TextView? = null
        fun paint() { val on = ready(typed); next?.alpha = if (on) 1f else 0.4f; next?.isEnabled = on; changed(typed) }
        fun key(t: String, words: String, main: Boolean = false, go: () -> Unit) = Look.text(this, if (t.length > 2) 15f else 21f, bold = true).apply { text = t; gravity = Gravity.CENTER; contentDescription = words
            background = if (main) Look.glass(this@AgeActivity, 26f, Palette.argb(Palette.player, 0.85f), Palette.argb(Palette.player)) else Look.glass(this@AgeActivity, 26f); setOnClickListener { go() } }
        for (r in listOf("123", "456", "789", "<0>")) { val row = LinearLayout(this).apply { isBaselineAligned = false }
            for ((i, ch) in r.withIndex()) { val k = when (ch) {
                '<' -> key("⌫", tr("Delete")) { typed = typed.dropLast(1); paint() }
                '>' -> if (last == null) View(this) else key(last, last, true) { if (ready(typed)) done(typed) }.also { next = it }
                else -> key(ch.toString(), ch.toString()) { if (typed.length < max) { typed += ch; paint() } } }
                row.addView(k, lp(px(72), px(50), 0, if (i > 0) 9 else 0)) }
            g.addView(row, lp(top = if (g.childCount > 0) 9 else 0)) }
        paint(); return g
    }
    // ---------- 1. how old are you? ----------
    /** Age and nickname on one page, the first time only (founder, Dec 24). Neutral, as Google asks: an empty box, no example, and no word about what an age opens. */
    private fun askAge() {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val b = Look.text(this, 26f, Color.WHITE, true).apply { gravity = Gravity.CENTER; background = Look.glass(this@AgeActivity, 16f, Color.argb(0x99, 10, 12, 30), gold) }
        fun ok(t: String) = (t.toIntOrNull() ?: 0) in 1..120
        val next = button(tr("NEXT"), true) { if (ok(typed)) { Age.set(this, typed.toInt()); passed = true; finish() } }.apply { textSize = 18f }
        row.addView(pad(3, null, ::ok, { b.text = it; next.isEnabled = ok(it); next.alpha = if (ok(it)) 1f else 0.4f }) { }, lp())
        val right = col(); right.addView(say(tr("Welcome, pilot."), 30f, bold = true), lp())
        val boxes = LinearLayout(this).apply { isBaselineAligned = false }; val one = col(); val two = col()
        one.addView(say(tr("Age"), 15f, bold = true), lp()); one.addView(b, lp(px(110), px(56), 6)); two.addView(say(tr("Nickname"), 15f, bold = true), lp()); two.addView(nicknameBox(this, 20f), lp(px(250), px(56), 6))
        boxes.addView(one, lp()); boxes.addView(two, lp(start = 16)); right.addView(boxes, lp(top = 16))
        right.addView(say(tr("Your age stays on this phone. No nickname? You race under your pilot's name."), 13f, soft).apply { maxWidth = px(376) }, lp(top = 12))
        right.addView(next, lp(px(376), px(54), 16)); row.addView(right, lp(start = 44))
        show(row)
    }

    // ---------- 2. the grown-up ----------
    private fun check(note: String = "") {
        val pin = Age.hasPin(this) && !Age.lostLongEnough(this)
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }; val left = col()
        left.addView(head(if (mode == "friends") tr("PLAYING WITH OTHER PHONES") else tr("GROWN-UPS")), lp())
        left.addView(say(tr("Fetch a grown-up"), 25f, bold = true), lp(top = 8))
        left.addView(say(if (mode == "friends") tr("Grown-up: in this game, players on the same wifi or hotspot race together and see each other's names. There is no chat.") else tr("Here a grown-up decides what this phone shares with other players."), 14f, soft).apply { maxWidth = px(420) }, lp(top = 10))
        left.addView(say(if (pin) tr("Type your PIN") else tr("What year were you born?"), 15f, bold = true), lp(top = 12))
        val b = box(190, 56, 32f); left.addView(b, lp(px(190), px(56), 8))
        val said = say(note, 13f, Color.rgb(255, 190, 120)).apply { maxWidth = px(420) }; left.addView(said, lp(top = 6))
        val under = LinearLayout(this)
        under.addView(button(if (mode == "friends") tr("NO GROWN-UP HERE · RACE ALONE") else tr("‹ BACK")) { finish() }, lp())
        if (pin) under.addView(button(tr("LOST THE PIN")) { if (Age.lostSince(this) == 0L) Age.lose(this); said.text = tr("You can choose a new PIN 24 hours after asking. Come back here then.") }, lp(start = 12))
        left.addView(under, lp(top = 8)); row.addView(left, lp())
        row.addView(pad(4, tr("NEXT"), { it.length == 4 }, { b.text = if (pin) "●".repeat(it.length) else it }) { t ->
            val good = !Age.resting(this) && if (pin) Age.isPin(this, t) else Calendar.getInstance().get(Calendar.YEAR) - t.toInt() in 19..110
            if (good) { Age.right(this); if (mode == "friends" || !pin) rules(!pin) else controls() }
            else { if (!Age.resting(this)) Age.wrong(this); check(if (Age.resting(this)) tr("Too many tries. Wait ten minutes, then try again.") else if (pin) tr("That isn't the PIN.") else tr("Please ask a grown-up to do this part.")) }
        }, lp(start = 36))
        show(row)
    }

    // ---------- 3. the safety rules, and the PIN the first time ----------
    private fun rules(newPin: Boolean) {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }; val left = col(); var allow: TextView? = null
        if (mode == "friends") {
            left.addView(say(tr("Before you race with friends"), 21f, bold = true), lp())
            for ((i, t) in listOf(tr("Race only with people you know in real life."), tr("Use a nickname. Not your full name, your school or your address."), tr("If anything feels wrong, stop and tell a grown-up.")).withIndex()) {
                val r = LinearLayout(this).apply { isBaselineAligned = false }
                r.addView(Look.text(this, 14f, Color.rgb(4, 18, 26), true).apply { text = "${i + 1}"; gravity = Gravity.CENTER; background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Palette.argb(Palette.floors[1])) } }, lp(px(28), px(28)))
                r.addView(say(t, 15f, soft).apply { maxWidth = px(360) }, lp(top = 4, start = 12)); left.addView(r, lp(top = 12)) }
        } else { left.addView(head(tr("GROWN-UPS")), lp()); left.addView(say(tr("Choose a PIN"), 25f, bold = true), lp(top = 8)); left.addView(say(tr("From now on this page opens only with your PIN."), 14f, soft).apply { maxWidth = px(320) }, lp(top = 10)) }
        fun go() { if (newPin) { if (typed.length != 4) return; Age.setPin(this, typed) }
            if (mode == "friends") { Age.open(this); passed = true; val t = Age.then; Age.then = null; finish(); Handler(Looper.getMainLooper()).postDelayed({ t?.invoke() }, 450) } else controls() }
        val under = LinearLayout(this); under.addView(button(tr("NOT NOW")) { finish() }, lp())
        under.addView(button(if (mode == "friends") tr("ALLOW FRIENDS") else tr("SAVE THE PIN"), true) { go() }.also { allow = it }, lp(start = 14)); left.addView(under, lp(top = 22)); row.addView(left, lp())
        if (newPin) { val right = col().apply { gravity = Gravity.CENTER_HORIZONTAL }; right.addView(say(tr("Grown-up: choose a 4-digit PIN"), 14f, gold, true), lp())
            val four = LinearLayout(this); val bs = List(4) { box(52, 50, 24f) }; for ((i, x) in bs.withIndex()) four.addView(x, lp(px(52), px(50), 0, if (i > 0) 10 else 0)); right.addView(four, lp(top = 10))
            right.addView(pad(4, null, { true }, { t -> for ((i, x) in bs.withIndex()) x.text = t.getOrNull(i)?.toString() ?: ""; val on = t.length == 4; allow?.isEnabled = on; allow?.alpha = if (on) 1f else 0.4f }) { }, lp(top = 12)); row.addView(right, lp(start = 40)) }
        show(row)
        if (newPin) { allow?.isEnabled = false; allow?.alpha = 0.4f }
    }

    // ---------- 4. what this phone may share ----------
    private fun controls() {
        val c = col(); val rows = ArrayList<View>(); val w = px(640)
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }; top.addView(button(tr("‹ BACK")) { finish() }, lp()); top.addView(say(tr("GROWN-UPS"), 20f, bold = true).apply { letterSpacing = 0.1f }, lp(start = 16)); c.addView(top, lp())
        c.addView(say(tr("Turn off anything you don't want on this phone."), 14f, soft), lp(top = 10))
        fun paint() { for (r in rows) { val on = Age.friends(this); r.alpha = if (on) 1f else 0.4f; r.findViewWithTag<View>("sw")?.isEnabled = on } }
        for ((k, t) in listOf("friends" to tr("Play with other phones (HOST, JOIN, MY PHONES)"), "names" to tr("Send the typed names to friends' phones"), "watch" to tr("Let others watch this phone's races"), "remember" to tr("Remember people raced before"))) {
            val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; minimumHeight = px(48) }; r.addView(say(t, 15f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(Switch(this).apply { tag = "sw"; isChecked = Age.allowed(this@AgeActivity, k); minimumHeight = px(48); contentDescription = t; thumbTintList = ColorStateList.valueOf(Color.WHITE)
                trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Palette.argb(Palette.player, 0.9f), Color.argb(0x66, 255, 255, 255)))
                setOnCheckedChangeListener { _, on -> Age.allow(this@AgeActivity, k, on); if (k == "friends") paint() } }, lp())
            if (k != "friends") rows.add(r); c.addView(r, lp(w, -2, 2)) }
        paint()
        val under = LinearLayout(this); under.addView(button(tr("CHANGE THE AGE")) { Look.confirm(this, tr("Ask the age again?"), tr("The game asks once more, and what you allowed here starts over. The PIN stays."), tr("ASK AGAIN")) { Age.ask(this); finish() } }, lp())
        under.addView(button(tr("CHANGE THE PIN")) { rulesForPin() }, lp(start = 14)); c.addView(under, lp(top = 12)); show(c)
    }
    private fun rulesForPin() { intent.putExtra("mode", "grownups"); rules(true) }
}
