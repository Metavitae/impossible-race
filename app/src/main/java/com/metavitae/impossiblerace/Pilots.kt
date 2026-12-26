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
 * Faces and cards go by the season's places (0 = the player), the lines by ship. Each ship has two pilots to choose from (founder, Dec 24).
 */
object Pilots {
    /** One line for the two of them. */
    private val LINES = arrayOf(
        tr("Two dreamers from the golden Sun, and the fastest little ship on Auren."),
        tr("They have never taken a corner they hadn't measured twice."),
        tr("They read the wind before it blows, then outrun it."),
        tr("They never pick a side, and never lose their balance."),
        tr("Raised in the dark, they race as if the light were a rumor."),
        tr("They wait, and wait, and then brake later than anyone alive."))


    /** A round face, `size` dp across, with a ring in the pilot's colour. */
    fun face(a: Activity, who: Int, size: Int, color: FloatArray = Gp.pilotColor(who)): View = round(a, Crew.picture(who), size, color)
    fun round(a: Activity, f: String, size: Int, color: FloatArray): View {
        val dp = a.resources.displayMetrics.density
        val ring = Palette.argb(color)
        val bmp = if (f.isEmpty()) null else try { a.assets.open("pilots/$f.jpg").use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = if (size * dp <= 256) 2 else 1 }) } } catch (e: Exception) { null }
        val frame = FrameLayout(a).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(0xFF, 30, 30, 40)); setStroke((1.5f * dp).toInt().coerceAtLeast(1), ring) }; clipToOutline = true
            foreground = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.TRANSPARENT); setStroke(((if (size > 80) 3f else 2f) * dp).toInt(), ring) }   // over the picture, or its square corners hide the ring at the sides
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND }
        if (bmp != null) frame.addView(ImageView(a).apply { setImageBitmap(bmp); scaleType = ImageView.ScaleType.CENTER_CROP; val pad = (1.5f * dp).toInt(); setPadding(pad, pad, pad, pad) }, FrameLayout.LayoutParams(-1, -1))
        return frame
    }

    /** The pilot's card: the face, the name, the home Sun and the one line. */
    fun card(a: Activity, who: Int) {
        val dp = a.resources.displayMetrics.density
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding((22 * dp).toInt(), (18 * dp).toInt(), (22 * dp).toInt(), (6 * dp).toInt()) }
        // your own pilot alone; for a rival's ship, the two who fly it
        val ship = Crew.shipAt(who); val two = LinearLayout(a).apply { gravity = Gravity.CENTER }
        for ((k, f) in (if (who == 0) listOf(Crew.picture(0)) else listOf(Faces.one(ship), Faces.two(ship))).withIndex()) two.addView(round(a, f, 112, Gp.pilotColor(who)), LinearLayout.LayoutParams((112 * dp).toInt(), (112 * dp).toInt()).apply { if (k > 0) marginStart = (10 * dp).toInt() })
        col.addView(two)
        col.addView(Look.text(a, 20f, Palette.argb(Gp.pilotColor(who)), true).apply { text = if (who == 0) PilotNames.me(a) else PilotNames.both(ship); gravity = Gravity.CENTER; setPadding(0, (10 * dp).toInt(), 0, 0) })
        col.addView(Look.text(a, 12f, Color.argb(0xAA, 255, 255, 255), true).apply { text = tr("HOME SUN · ") + Cosmos.SUNS[Gp.homeSun(who)].name.uppercase(); letterSpacing = 0.2f; gravity = Gravity.CENTER })
        if (who == 0) col.addView(Look.text(a, 13f, Color.argb(0xCC, 255, 255, 255)).apply { text = tr("{0}, until this Grand Prix ends", PilotNames.mine()); gravity = Gravity.CENTER; setPadding(0, (6 * dp).toInt(), 0, 0) })
        val line = LINES.getOrElse(ship) { "" }
        if (line.isNotEmpty()) col.addView(Look.text(a, 15f).apply { text = tr(line); gravity = Gravity.CENTER; setPadding(0, (10 * dp).toInt(), 0, 0); maxWidth = (360 * dp).toInt() })
        android.app.AlertDialog.Builder(a).setView(col).setPositiveButton("OK", null).show()
    }
}
