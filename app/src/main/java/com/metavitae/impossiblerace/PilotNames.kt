package com.metavitae.impossiblerace

import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import com.metavitae.impossiblerace.engine.Cosmos
import com.metavitae.impossiblerace.engine.Rival

/**
 * The pilots' names (founder, Dec 22: "The character names are placeholders for the real player's names"). The five rivals carry
 * the names typed here everywhere: races, standings, podium, commentators, films, credits. An empty name = the character's own.
 */
object PilotNames {
    const val MAX = 12
    private val OWN = Array(Rival.ROSTER_TEMPLATE.size) { Rival.ROSTER_TEMPLATE[it].name }
    private fun p(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
    fun character(i: Int) = OWN[i]
    /** Whose name this is: 0 = the player's pilot, 1..5 = the rivals, -1 = a real person's nickname. */
    fun whose(name: String): Int = if (name == MINE) 0 else OWN.indexOf(name).let { if (it < 0) SECOND.indexOf(name) else it + 1 }
    /** The player's pilot is a character too: this name stands wherever the player has not typed one (founder, Dec 22: never "You"). Works for both faces. */
    const val MINE = "Nica Aurel"
    /** The second pilot of each ship (founder's yes, Dec 23): 0 = the player's ship, then the rivals in roster order. */
    private val SECOND = arrayOf("Leo Aurel", "Ren Halvar", "Zuri Tamm", "Lio Serrat", "Vex Moray", "Idris Kohl")
    fun second(who: Int) = SECOND.getOrElse(who) { "" }
    /** Both characters of a ship: "Kessa Vane & Ren Halvar". */
    fun both(who: Int) = (if (who == 0) MINE else OWN[who - 1]) + " & " + second(who)
    /** One pilot's name. */
    fun of(who: Int, second: Boolean) = if (second) second(who) else if (who == 0) MINE else OWN[who - 1]
    /** The one of the two this player chose for their own ship, and for the ship they fly when they join a friend. */
    fun isSecond(c: Context) = p(c).getBoolean("avatarMan", false)
    fun setSecond(c: Context, v: Boolean) = p(c).edit().putBoolean("avatarMan", v).apply()
    fun wishSecond(c: Context) = p(c).getBoolean("wishSecond", false)
    fun mine(c: Context) = of(0, isSecond(c))
    fun me(c: Context): String = Settings.name(c).ifBlank { mine(c) }
    fun typed(c: Context, i: Int): String = p(c).getString("rival$i", "") ?: ""
    /** Who plays character i in the credits: the friends who flew it this Grand Prix, else the name typed for it, else the character as itself. */
    fun actor(c: Context, i: Int): String = Gp.castOf(c, i + 1).filter { it != OWN[i] && it != second(i + 1) }.take(3).joinToString(" · ").ifBlank { typed(c, i) }.ifBlank { "Themselves" }
    /** The pilot this phone asks for when it joins a friend's race (0..4). */
    fun wish(c: Context) = p(c).getInt("wishPilot", 0).coerceIn(0, OWN.size - 1)
    fun setWish(c: Context, i: Int, second: Boolean) = p(c).edit().putInt("wishPilot", i).putBoolean("wishSecond", second).apply()
    fun renamed(i: Int) = Rival.ROSTER_TEMPLATE[i].name != OWN[i]
    fun set(c: Context, i: Int, v: String) { p(c).edit().putString("rival$i", v.trim().take(MAX)).apply(); Rival.ROSTER_TEMPLATE[i].name = v.trim().take(MAX).ifBlank { OWN[i] } }
    fun apply(c: Context) { for (i in OWN.indices) Rival.ROSTER_TEMPLATE[i].name = typed(c, i).ifBlank { OWN[i] } }
}

/** The six ships' names (founder, Dec 23), in the pilots' order: 0 = the player's. The commentators call the ships, not the pilots. */
object Ships {
    private val NAMES = arrayOf("Daybreak", "Icicle", "Anvil", "Twinspark", "Nightjar", "Salamandra")
    fun name(i: Int) = NAMES[i.coerceIn(0, 5)]
}

/** The names are in place before any screen opens. */
class SixSunsApp : Application() {
    override fun onCreate() { super.onCreate(); PilotNames.apply(this); Season.init(this); if (android.os.Build.VERSION.SDK_INT >= 35) registerActivityLifecycleCallbacks(Edges) }
}

/**
 * Android 15 and later draw every app under the camera hole and the phone's own bars. This keeps each screen clear of them,
 * exactly where it sat before. A race hides the bars, so only the camera hole counts there.
 */
@androidx.annotation.RequiresApi(35)
private object Edges : Application.ActivityLifecycleCallbacks {
    override fun onActivityPostCreated(a: Activity, b: Bundle?) {
        val content = a.findViewById<View>(android.R.id.content) ?: return
        val typing = a is NamesActivity || a is SettingsActivity || a is GateActivity   // these have boxes to type in: stay above the keyboard
        content.setBackgroundColor(Color.BLACK)
        a.window.isNavigationBarContrastEnforced = false   // else Android lays a pale veil over the button strip
        content.setOnApplyWindowInsetsListener { v, w ->
            val t = android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout() or (if (typing) android.view.WindowInsets.Type.ime() else 0)
            val i = w.getInsets(t); v.setPadding(i.left, i.top, i.right, i.bottom); w
        }
        content.requestApplyInsets()
    }
    override fun onActivityCreated(a: Activity, b: Bundle?) {}
    override fun onActivityStarted(a: Activity) {}
    override fun onActivityResumed(a: Activity) {}
    override fun onActivityPaused(a: Activity) {}
    override fun onActivityStopped(a: Activity) {}
    override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
    override fun onActivityDestroyed(a: Activity) {}
}

/** PILOTS: six faces, six names to type. Saved as you type. */
class NamesActivity : Activity() {
    private val dp get() = resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).toInt()
    private val boxes = ArrayList<EditText>()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = FrameLayout(this).apply { background = Look.space() }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(24), px(64), px(24), px(20)) }
        for (r in 0 until 3) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (k in 0 until 2) row.addView(pilotCard(this, r * 2 + k, boxes), LinearLayout.LayoutParams(0, -2, 1f).apply { if (k > 0) marginStart = px(16) })
            col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(if (r == 0) 0 else 12) })
        }
        col.addView(Look.text(this, 12f, Color.argb(0xBB, 255, 255, 255)).apply { text = "Leave a name empty and the character's own name comes back. A friend who joins on their phone brings their own name." }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(14) })
        root.addView(ScrollView(this).apply { addView(col) }, FrameLayout.LayoutParams(-1, -1))
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(16), px(10), px(24), px(8)); setBackgroundColor(Color.argb(0xE6, 6, 5, 20)) }
        bar.addView(button("‹ BACK") { finish() })
        bar.addView(Look.text(this, 20f, bold = true).apply { text = "PILOTS"; letterSpacing = 0.1f; setPadding(px(16), 0, px(14), 0) })
        bar.addView(Look.text(this, 12f, Color.argb(0xAA, 255, 255, 255)).apply { text = "Tap a name and type who is racing." }, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(button("CHARACTER NAMES") { for (i in 1 until boxes.size) boxes[i].setText("") }.apply { contentDescription = "Give the five rivals their character names back" })
        root.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        setContentView(root)
    }
    private fun button(t: String, go: () -> Unit) = Look.text(this, 13f, bold = true).apply { text = t; gravity = Gravity.CENTER; background = Look.glass(this@NamesActivity, 16f); setPadding(px(16), px(12), px(16), px(12)); setOnClickListener { go() } }

}

/** One pilot: the face, the home Sun in small letters, the name in a box. 0 = the player. */
fun pilotCard(a: Activity, who: Int, boxes: ArrayList<EditText>): View {
    val dp = a.resources.displayMetrics.density; fun px(v: Int) = (v * dp).toInt()
    val c = Palette.argb(Gp.pilotColor(who), 1f)
    val card = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; background = Look.glass(a, 14f, Color.argb(0x66, 10, 12, 30), Palette.argb(Gp.pilotColor(who), 0.65f)); setPadding(px(12), px(8), px(14), px(8)) }
    if (who == 0) card.addView(Pilots.choice(a, 52, false), LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(12) })
    else card.addView(Pilots.face(a, who, 52), LinearLayout.LayoutParams(px(52), px(52)).apply { marginEnd = px(12) })
    val side = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    side.addView(Look.text(a, 10f, c, true).apply { text = (if (who == 0) "YOU · " else "") + (Ships.name(who) + " · " + Cosmos.SUNS[Gp.homeSun(who)].name).uppercase(); letterSpacing = 0.12f })
    val box = EditText(a).apply {
        // no keyboard guesses: it swapped a typed name for the phone account's (Nov 15)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD; importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        setText(if (who == 0) Settings.name(a) else PilotNames.typed(a, who - 1)); hint = if (who == 0) "Your nickname" else PilotNames.character(who - 1)
        filters = arrayOf(InputFilter.LengthFilter(PilotNames.MAX)); isSingleLine = true; textSize = 17f; setTextColor(Color.WHITE); setHintTextColor(Color.argb(0x88, 255, 255, 255)); minHeight = px(48)
        backgroundTintList = android.content.res.ColorStateList.valueOf(c); contentDescription = if (who == 0) "Your nickname" else "Name for " + PilotNames.character(who - 1)
        imeOptions = if (who < 5) EditorInfo.IME_ACTION_NEXT else EditorInfo.IME_ACTION_DONE
        addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(e: Editable?) { val v = e?.toString() ?: ""; if (who == 0) Settings.setName(a, v) else PilotNames.set(a, who - 1, v) }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}; override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {} })
    }
    boxes.add(box); side.addView(box, LinearLayout.LayoutParams(-1, -2))
    card.addView(side, LinearLayout.LayoutParams(0, -2, 1f))
    return card
}
