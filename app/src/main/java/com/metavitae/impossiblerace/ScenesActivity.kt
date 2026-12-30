package com.metavitae.impossiblerace

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import com.metavitae.impossiblerace.engine.Cosmos
import com.metavitae.impossiblerace.engine.Rival

/**
 * SCENES (founder, Dec 22: "Could I see those scenes without playing it to the end?"): every film of the game, one tap each.
 * Each scene plays on its own: nothing here changes the Grand Prix. Players see only the scenes they have earned (founder,
 * Dec 22): one opens when their season has reached it, and stays open. The founder's own edition keeps them all open.
 */
class ScenesActivity : Activity() {
    private val dp get() = resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = FrameLayout(this).apply { background = Look.space() }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(24), px(56), px(24), px(28)) }
        val only = intent.getIntExtra("sun", -1)
        if (only < 0) {
        head(col, tr("PODIUMS AND ENDINGS"), 0)
        row(col, listOf(
            Item(tr("The podium"), GOLD, need = 1) { podium(false) },
            Item(tr("The pit garage"), GOLD, need = 1) { startActivity(GarageActivity.intent(this, 5, false, false, floatArrayOf(0.5f, 0.6f, 0.4f, 0.3f), intArrayOf(1, 1, 1, 1, 0), Palette.player)) },
            Item(tr("The Final's podium"), GOLD, need = Gp.RACES) { podium(true) },
            Item(tr("The credits"), GOLD, need = ENDING) { alone(EndingActivity::class.java) },
            Item(tr("The two roads"), floatArrayOf(0.75f, 0.85f, 1f), need = ENDING) { alone(RoadsActivity::class.java) }), 0)
        // the same celebration, whoever wins (founder, Dec 22)
        head(col, tr("THE STAR CAPTAIN, WHEN THE WINNER IS"), 26)
        row(col, (0..5).map { w -> Item((if (w == 0) PilotNames.me(this) else Gp.pilotName(w)).substringBefore(' '), Gp.pilotColor(w), need = STAR + w) { startActivity(Intent(this, StarCaptainActivity::class.java).putExtra("alone", true).putExtra("who", w)) } } +
            Item(tr("The computer"), GOLD, need = RIVAL) { startActivity(Intent(this, RivalCaptainActivity::class.java).putExtra("alone", true).putExtra("who", 1)) }, 0)
        } else for (s in listOf(Cosmos.SUNS[only.coerceIn(0, 5)])) {
            head(col, tr("THE SUN AND ITS FIVE PLANETS"), 0)
            val items = ArrayList<Item>()
            items.add(Item(s.name, s.color, true, s.index * 5) { startActivity(Intent(this, FilmActivity::class.java).putExtra("sun", s.index)) })
            for (p in s.planets) items.add(Item(p.name, p.color, need = s.index * 5 + p.index) { startActivity(Intent(this, PlanetFilmActivity::class.java).putExtra("planet", s.index * 5 + p.index)) })
            row(col, items, 12)
        }
        root.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = true; addView(col) }, FrameLayout.LayoutParams(-1, -1))
        // the way back stays in sight while the list scrolls under it
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(16), px(10), px(24), px(8)); setBackgroundColor(Color.argb(0xE6, 6, 5, 20)) }
        bar.addView(Look.text(this, 13f, bold = true).apply { text = tr("‹ BACK"); gravity = Gravity.CENTER; background = Look.glass(this@ScenesActivity, 16f); setPadding(px(16), px(10), px(16), px(10)); setOnClickListener { finish() } })
        bar.addView(Look.text(this, 20f, bold = true).apply { text = if (only < 0) tr("FILMS") else Cosmos.SUNS[only.coerceIn(0, 5)].name.uppercase(); letterSpacing = 0.1f; setPadding(px(16), 0, px(14), 0) })
        bar.addView(Look.text(this, 12f, Color.argb(0xAA, 255, 255, 255)).apply { text = if (LOCKED) tr("Race on to open the next one.") else tr("Tap one to watch it. Your Grand Prix stays as it is.") })
        root.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        setContentView(root)
    }

    private class Item(val name: String, val color: FloatArray, val strong: Boolean = false, val need: Int = 0, val go: () -> Unit)
    private fun head(col: LinearLayout, t: String, top: Int) = col.addView(Look.text(this, 11f, Color.argb(0xAA, 255, 255, 255), true).apply { text = t; letterSpacing = 0.18f },
        LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(top + 6); bottomMargin = px(10) })
    /** One row of equal buttons; a Sun's own button is filled with its colour, its planets carry theirs on the edge. */
    private fun row(col: LinearLayout, items: List<Item>, top: Int) {
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((i, it) in items.withIndex()) {
            val open = !LOCKED || when (it.need) { ENDING -> Gp.endingEarned(this); RIVAL -> Gp.rivalEarned(this); in STAR..STAR + 5 -> Gp.starEarned(this, it.need - STAR); else -> Gp.scenesTo(this) >= it.need }
            val v = Look.text(this, if (it.strong) 15f else 13f, bold = true).apply { text = if (open) it.name else "🔒"; contentDescription = if (open) it.name else tr("Not reached yet"); alpha = if (open) 1f else 0.45f; gravity = Gravity.CENTER; maxLines = 2; setPadding(px(6), px(6), px(6), px(6)); minHeight = px(48)
                background = Look.glass(this@ScenesActivity, 14f, if (it.strong) Palette.argb(it.color, 0.38f) else Color.argb(0x66, 10, 12, 30), Palette.argb(it.color, if (it.strong) 1f else 0.65f))
                if (open) setOnClickListener { _ -> it.go() } }
            r.addView(v, LinearLayout.LayoutParams(0, -1, 1f).apply { if (i > 0) marginStart = px(12) })
        }
        col.addView(r, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(top) })
    }

    private fun alone(c: Class<*>) = startActivity(Intent(this, c).putExtra("alone", true))
    /** The podium with the player first and two of the rivals beside them. */
    private fun podium(final: Boolean) {
        val three = intArrayOf(0, 1, 3)
        startActivity(PodiumActivity.intent(this, Array(3) { if (it == 0) PilotNames.me(this) else Gp.pilotName(three[it]) }, Array(3) { Crew.picture(three[it]) },
            IntArray(3) { Crew.shipAt(three[it]) - 1 }, FloatArray(9) { Gp.pilotColor(three[it / 3])[it % 3] }, final,
            Cosmos.planet(if (final) Gp.RACES - 1 else 0).let { "${it.sun.name} · ${it.name}" }))
    }
    companion object {
        /** Testers and Google Play players open the films by racing; our own phones see them all. */
        private val LOCKED = BuildConfig.TESTER || BuildConfig.PLAY
        fun sun(c: android.content.Context, i: Int) = Intent(c, ScenesActivity::class.java).putExtra("sun", i)
        private const val ENDING = 999; private const val RIVAL = 998; private const val STAR = 1000; private val GOLD = floatArrayOf(1f, 0.82f, 0.35f) }
}
