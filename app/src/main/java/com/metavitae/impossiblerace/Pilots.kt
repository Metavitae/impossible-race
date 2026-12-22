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
 * Pilot 0 = the player (the woman or the man, Settings), 1..5 = the rivals in roster order.
 */
object Pilots {
    private val FILES = arrayOf("", "kessa", "bram", "ilse", "tavo", "mira")
    private val LINES = arrayOf(
        "",
        "She has never taken a corner she hadn't measured twice.",
        "He reads the wind before it blows, then outruns it.",
        "She has never picked a side, and has never lost her balance.",
        "Raised in the dark, he races as if the light were a rumor.",
        "She waits, and waits, and then brakes later than anyone alive.")

    /** The same lines for a real person's name: they say neither he nor she. */
    private val OPEN = arrayOf(
        "",
        "Never takes a corner without measuring it twice.",
        "Reads the wind before it blows, then outruns it.",
        "Never picks a side, and never loses balance.",
        "Raised in the dark, races as if the light were a rumor.",
        "Waits, and waits, and then brakes later than anyone alive.")

    private fun file(a: Activity, who: Int) = if (who == 0) (if (Settings.avatarMan(a)) "player_m" else "player_w") else FILES.getOrElse(who) { "" }

    /** A round face, `size` dp across, with a ring in the pilot's colour. */
    fun face(a: Activity, who: Int, size: Int): View {
        val dp = a.resources.displayMetrics.density
        val ring = Palette.argb(Gp.pilotColor(who))
        val f = file(a, who)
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
        col.addView(face(a, who, 120), LinearLayout.LayoutParams((120 * dp).toInt(), (120 * dp).toInt()))
        col.addView(Look.text(a, 20f, Palette.argb(Gp.pilotColor(who)), true).apply { text = if (who == 0) "YOU" else Gp.pilotName(who); gravity = Gravity.CENTER; setPadding(0, (10 * dp).toInt(), 0, 0) })
        col.addView(Look.text(a, 12f, Color.argb(0xAA, 255, 255, 255), true).apply { text = "HOME SUN · " + Cosmos.SUNS[Gp.homeSun(who)].name.uppercase(); letterSpacing = 0.2f; gravity = Gravity.CENTER })
        val line = (if (who > 0 && PilotNames.renamed(who - 1)) OPEN else LINES).getOrElse(who) { "" }
        if (line.isNotEmpty()) col.addView(Look.text(a, 15f).apply { text = line; gravity = Gravity.CENTER; setPadding(0, (10 * dp).toInt(), 0, 0); maxWidth = (360 * dp).toInt() })
        android.app.AlertDialog.Builder(a).setView(col).setPositiveButton("OK", null).setNeutralButton("Change the names") { _, _ -> a.startActivity(android.content.Intent(a, NamesActivity::class.java)) }.show()
    }
}
