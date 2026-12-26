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
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import com.metavitae.impossiblerace.engine.Rival

/**
 * Who flies what (founder, Dec 24). Six ships, two pilots each; a player is one pilot alone, with a nickname or the pilot's own name.
 * Two numbers for a pilot: the SHIP 0..5 (0 = Daybreak, then as in Rival) and the PLACE in this phone's season (0 = the player, 1..5 the
 * computer's). When the player flies another ship, Daybreak stands in that ship's place (Rival.swap), for the whole Grand Prix.
 */
object PilotNames {
    const val MAX = 12
    private fun p(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
    /** The ship a name belongs to, or -1 = a real person's nickname. */
    fun whose(name: String): Int = (0..5).firstOrNull { name == Rival.pilot(it, false) || name == Rival.pilot(it, true) } ?: -1
    /** Both characters of a ship: "Kessa Vane & Ren Halvar". */
    fun both(ship: Int) = of(ship, false) + " & " + of(ship, true)
    fun of(ship: Int, second: Boolean): String = Rival.pilot(ship.coerceIn(0, 5), second)
    /** The season's pilot by its own name; the nickname, if there is one, wins everywhere. */
    fun mine(): String = of(Crew.ship, Crew.second)
    fun me(c: Context): String = Settings.name(c).ifBlank { mine() }
    /** Who plays a place of the season in the credits: the friends who flew it this Grand Prix, else the character as itself. */
    fun actor(c: Context, place: Int): String = Gp.castOf(c, place).filter { whose(it) < 0 }.take(3).joinToString(" · ").ifBlank { tr("Themselves") }
    /** The pilot flown last, for practice and to start the choice from (single races). */
    fun last(c: Context): Pair<Int, Boolean> = if (p(c).contains("lastShip")) p(c).getInt("lastShip", 0).coerceIn(0, 5) to p(c).getBoolean("lastSecond", false) else Crew.ship to Crew.second
    fun setLast(c: Context, ship: Int, second: Boolean) = p(c).edit().putInt("lastShip", ship).putBoolean("lastSecond", second).apply()
    /** Before 0.72 the player was always Daybreak's: false = Nica, true = Leo. A season begun then keeps that pilot. */
    fun before(c: Context) = p(c).getBoolean("avatarMan", false)
}

/** The pilot of the season on this phone: chosen when the Grand Prix starts, the same until it ends (founder, Dec 24). */
object Crew {
    @Volatile var ship = 0; private set
    @Volatile var second = false; private set
    fun load(c: Context) { val g = c.getSharedPreferences("gp", Context.MODE_PRIVATE); if (g.contains("pilotShip")) { ship = g.getInt("pilotShip", 0).coerceIn(0, 5); second = g.getBoolean("pilotSecond", false) } else { ship = 0; second = PilotNames.before(c) } }
    /** The ship in a place of the season, and the place of a ship. */
    fun shipAt(place: Int) = Rival.swap(ship, place)
    fun placeOf(s: Int) = Rival.swap(ship, s)
    fun picture(place: Int) = Faces.pic(shipAt(place), place == 0 && second)
}

/** The six ships' names (founder, Dec 23), in the pilots' order: 0 = the player's. The commentators call the ships, not the pilots. */
object Ships {
    private val NAMES = arrayOf("Daybreak", "Icicle", "Anvil", "Twinspark", "Nightjar", "Salamandra")
    fun name(i: Int) = NAMES[i.coerceIn(0, 5)]
}

/** The names are in place before any screen opens. */
class SixSunsApp : Application() {
    override fun onCreate() { super.onCreate(); L.start(this); Crew.load(this); Season.init(this); if (android.os.Build.VERSION.SDK_INT >= 35) registerActivityLifecycleCallbacks(Edges) }
}

/**
 * Android 15 and later draw every app under the camera hole and the phone's own bars. This keeps each screen clear of them,
 * exactly where it sat before. A race hides the bars, so only the camera hole counts there.
 */
@androidx.annotation.RequiresApi(35)
private object Edges : Application.ActivityLifecycleCallbacks {
    override fun onActivityPostCreated(a: Activity, b: Bundle?) {
        val content = a.findViewById<View>(android.R.id.content) ?: return
        val typing = a is AgeActivity || a is SettingsActivity || a is GateActivity   // these have boxes to type in: stay above the keyboard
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

/** The nickname's box: Settings and the welcome page. Saved as you type. */
fun nicknameBox(a: Activity, size: Float = 17f): EditText { val dp = a.resources.displayMetrics.density
    return EditText(a).apply {
        // no keyboard guesses: it swapped a typed name for the phone account's (Nov 15)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD; importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        setText(Settings.name(a)); filters = arrayOf(InputFilter.LengthFilter(PilotNames.MAX)); isSingleLine = true; textSize = size; setTextColor(Color.WHITE); typeface = android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.BOLD)
        background = Look.glass(a, 16f, Color.argb(0x99, 10, 12, 30), Color.argb(0x88, 255, 255, 255)); setPadding((16 * dp).toInt(), 0, (16 * dp).toInt(), 0); minHeight = (48 * dp).toInt(); contentDescription = tr("Your nickname"); imeOptions = EditorInfo.IME_ACTION_DONE
        addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(e: Editable?) { Settings.setName(a, e?.toString() ?: "") }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}; override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {} })
    } }
