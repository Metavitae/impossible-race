package com.metavitae.impossiblerace

import android.app.Activity
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import com.metavitae.impossiblerace.engine.Cosmos

/**
 * The pilots' faces (from the founder's sketches, assets/pilots) and their one line each (story, clean version, Nov 12).
 * Pilot 0 = the player, 1..5 = the rivals in roster order. Each ship has two pilots to choose from (founder, Dec 24).
 */
object Pilots {
    /** One line for the two of them. */
    private val LINES = arrayOf(
        "Two dreamers from the golden Sun, and the fastest little ship on Auren.",
        "They have never taken a corner they hadn't measured twice.",
        "They read the wind before it blows, then outrun it.",
        "They never pick a side, and never lose their balance.",
        "Raised in the dark, they race as if the light were a rumor.",
        "They wait, and wait, and then brake later than anyone alive.")


    /** A round face, `size` dp across, with a ring in the pilot's colour. */
    fun face(a: Activity, who: Int, size: Int, color: FloatArray = Gp.pilotColor(who)): View = round(a, who, if (who == 0) Faces.mine(a) else Faces.one(who), size, color)
    /** The two pilots of the player's own ship, side by side: tap one and that one is you, everywhere. */
    fun choice(a: Activity, size: Int, names: Boolean, onPick: () -> Unit = {}): View {
        val dp = a.resources.displayMetrics.density; val row = LinearLayout(a).apply { gravity = Gravity.CENTER }; val both = ArrayList<View>()
        fun paint() { for ((k, v) in both.withIndex()) { val on = PilotNames.isSecond(a) == (k == 1); v.alpha = if (on) 1f else 0.4f; v.isSelected = on; v.scaleX = if (on) 1f else 0.86f; v.scaleY = v.scaleX } }
        for (k in 0..1) { val v = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; contentDescription = "Play as " + PilotNames.of(0, k == 1) }
            v.addView(round(a, 0, Faces.pic(0, k == 1), size), LinearLayout.LayoutParams((size * dp).toInt(), (size * dp).toInt()))
            if (names) v.addView(Look.text(a, 12f, bold = true).apply { text = PilotNames.of(0, k == 1).substringBefore(' '); gravity = Gravity.CENTER })
            v.setOnClickListener { PilotNames.setSecond(a, k == 1); paint(); onPick() }; both.add(v); row.addView(v, LinearLayout.LayoutParams(-2, -2).apply { if (k > 0) marginStart = (6 * dp).toInt() }) }
        paint(); return row
    }
    fun round(a: Activity, who: Int, f: String, size: Int, color: FloatArray = Gp.pilotColor(who)): View {
        val dp = a.resources.displayMetrics.density
        val ring = Palette.argb(color)
        val bmp = if (f.isEmpty()) null else try { a.assets.open("pilots/$f.jpg").use { BitmapFactory.decodeStream(it) } } catch (e: Exception) { null }
        val frame = FrameLayout(a).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(0xFF, 30, 30, 40)); setStroke((1.5f * dp).toInt().coerceAtLeast(1), ring) }; clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND }
        if (bmp != null) frame.addView(ImageView(a).apply { setImageBitmap(bmp); scaleType = ImageView.ScaleType.CENTER_CROP; val pad = (1.5f * dp).toInt(); setPadding(pad, pad, pad, pad) }, FrameLayout.LayoutParams(-1, -1))
        else frame.addView(Look.text(a, size * 0.42f, ring, true).apply { text = Gp.pilotName(who).take(1); gravity = Gravity.CENTER }, FrameLayout.LayoutParams(-1, -1))
        return frame
    }

    /** The pilot's card: the face, the name, the home Sun and the one line. */
    fun card(a: Activity, who: Int) {
        val dp = a.resources.displayMetrics.density
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding((22 * dp).toInt(), (18 * dp).toInt(), (22 * dp).toInt(), (6 * dp).toInt()) }
        // the two pilots of the ship, each on their own; on your ship, tap the one you play
        if (who == 0) col.addView(choice(a, 112, true)) else {
        val two = LinearLayout(a).apply { gravity = Gravity.CENTER }
        for ((k, f) in listOf(Faces.one(who), Faces.two(who)).withIndex()) two.addView(round(a, who, f, 112), LinearLayout.LayoutParams((112 * dp).toInt(), (112 * dp).toInt()).apply { if (k > 0) marginStart = (10 * dp).toInt() })
        col.addView(two) }
        col.addView(Look.text(a, 20f, Palette.argb(Gp.pilotColor(who)), true).apply { text = if (who == 0) "YOU" else if (PilotNames.renamed(who - 1)) Gp.pilotName(who) else PilotNames.both(who); gravity = Gravity.CENTER; setPadding(0, (10 * dp).toInt(), 0, 0) })
        col.addView(Look.text(a, 12f, Color.argb(0xAA, 255, 255, 255), true).apply { text = "HOME SUN · " + Cosmos.SUNS[Gp.homeSun(who)].name.uppercase(); letterSpacing = 0.2f; gravity = Gravity.CENTER })
        if (who == 0 || PilotNames.renamed(who - 1)) col.addView(Look.text(a, 13f, Color.argb(0xCC, 255, 255, 255)).apply { text = if (who == 0) "Tap the pilot you want to be" else PilotNames.both(who); gravity = Gravity.CENTER; setPadding(0, (6 * dp).toInt(), 0, 0) })
        val line = LINES.getOrElse(who) { "" }
        if (line.isNotEmpty()) col.addView(Look.text(a, 15f).apply { text = line; gravity = Gravity.CENTER; setPadding(0, (10 * dp).toInt(), 0, 0); maxWidth = (360 * dp).toInt() })
        android.app.AlertDialog.Builder(a).setView(col).setPositiveButton("OK", null).setNeutralButton("Change the names") { _, _ -> a.startActivity(android.content.Intent(a, NamesActivity::class.java)) }.show()
    }
}
