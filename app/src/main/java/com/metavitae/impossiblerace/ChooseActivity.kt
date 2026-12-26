package com.metavitae.impossiblerace

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.metavitae.impossiblerace.engine.Cosmos
import com.metavitae.impossiblerace.engine.Rival

/**
 * CHOOSE YOUR PILOT (founder, Dec 24): the mode first, then one pilot alone out of the twelve, with their ship.
 * A Grand Prix asks once and keeps the answer until it ends; a single race with friends asks every time, and there a ship
 * somebody already flies is grey, with that person's name under it.
 */
class ChooseActivity : Activity() {
    companion object {
        /** For a new Grand Prix: the answer is kept in the season, RESULT_OK. */
        fun gp(c: Context) = Intent(c, ChooseActivity::class.java).putExtra("mode", "gp")
        /** Then host a race on the track picked in Home. */
        fun host(c: Context) = Intent(c, ChooseActivity::class.java).putExtra("mode", "host")
        /** Then join a friend's race: `race` opens it, `seen` is its last message (who flies what). */
        fun join(c: Context, race: Intent, seen: ByteArray) = Intent(c, ChooseActivity::class.java).putExtra("mode", "join").putExtra("race", race).putExtra("seen", seen)
    }
    private val dp get() = resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).toInt()
    private val ui = Handler(Looper.getMainLooper())
    private val mode get() = intent.getStringExtra("mode") ?: "gp"
    private var ship = 0; private var second = false; private var taken: Map<Int, String> = emptyMap()
    private lateinit var big: FrameLayout; private lateinit var name: TextView; private lateinit var from: TextView; private lateinit var go: TextView; private lateinit var tint: View
    private class Cell(val v: View, val label: TextView, val ship: Int, val second: Boolean)
    private val cells = ArrayList<Cell>()
    private var listener: Link.Listener? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val was = PilotNames.last(this); ship = b?.getInt("ship") ?: was.first; second = b?.getBoolean("second") ?: was.second
        val root = FrameLayout(this).apply { background = Look.space() }
        tint = View(this); root.addView(tint, FrameLayout.LayoutParams(-1, -1))
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        big = FrameLayout(this); left.addView(big, LinearLayout.LayoutParams(px(136), px(136)))
        name = Look.text(this, 22f, bold = true).apply { gravity = Gravity.CENTER }; left.addView(name, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
        from = Look.text(this, 13f, Color.argb(0xCC, 255, 255, 255)).apply { gravity = Gravity.CENTER }; left.addView(from, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(4) })
        go = Look.text(this, 17f, Color.rgb(10, 10, 24), true).apply { gravity = Gravity.CENTER; maxLines = 1; setOnClickListener { chosen() } }; left.addView(go, LinearLayout.LayoutParams(-1, px(52)).apply { topMargin = px(14) })
        row.addView(left, LinearLayout.LayoutParams(px(204), -2))
        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        right.addView(Look.text(this, 23f, bold = true).apply { text = tr("Choose your pilot") })
        right.addView(Look.text(this, 13f, Color.argb(0xCC, 255, 255, 255)).apply { text = when (mode) { "gp" -> tr("Yours for all 30 races, with the ship."); "join" -> tr("For this race only. A grey ship is already taken."); else -> tr("For this race only.") } }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(4); bottomMargin = px(10) })
        val grid = LinearLayout(this)
        for (s in 0..5) { val c = Rival.colorOf(s); val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            col.addView(Look.text(this, 12f, Palette.argb(c), true).apply { text = Ships.name(s); gravity = Gravity.CENTER; maxLines = 1 }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(4) })
            for (two in listOf(false, true)) {
                val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, px(7), 0, px(6)); contentDescription = PilotNames.of(s, two) + ", " + Ships.name(s) }
                v.addView(Pilots.round(this, Faces.pic(s, two), 60, c), LinearLayout.LayoutParams(px(60), px(60)))
                val l = Look.text(this, 13f, bold = true).apply { gravity = Gravity.CENTER; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }; v.addView(l, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(4) })
                v.setOnClickListener { if (s !in taken) { ship = s; second = two; paint() } }
                cells.add(Cell(v, l, s, two)); col.addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(2) }) }
            grid.addView(col, LinearLayout.LayoutParams(px(78), -2).apply { if (s > 0) marginStart = px(2) }) }
        right.addView(grid, LinearLayout.LayoutParams(-2, -2)); row.addView(right, LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(28) })
        root.addView(row, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        root.addView(Look.text(this, 13f, bold = true).apply { text = tr("‹ BACK"); gravity = Gravity.CENTER; background = Look.glass(this@ChooseActivity, 16f); setPadding(px(14), px(10), px(14), px(10)); setOnClickListener { finish() } },
            FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { leftMargin = px(14); topMargin = px(10) })
        setContentView(root)
        // measured at its natural size, then the page shrinks as a whole on a smaller phone, so no pilot is ever cut off
        val free = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED); row.measure(free, free); row.layoutParams = FrameLayout.LayoutParams(row.measuredWidth, row.measuredHeight, Gravity.CENTER)
        root.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> if (row.width > 0 && v.width > 0) { val k = minOf(1.12f, (v.width - px(32)) / row.width.toFloat(), (v.height - px(12)) / row.height.toFloat()); if (row.scaleX != k) { row.scaleX = k; row.scaleY = k } } }
        if (mode == "join") intent.getByteArrayExtra("seen")?.let { taken = Link.taken(it, Nearby.myId(this)) }
        paint()
    }
    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); o.putInt("ship", ship); o.putBoolean("second", second) }

    // a friend can take a ship while I look: the page listens to the waiting race
    private val look = object : Runnable { override fun run() { listener?.latest?.let { val now = Link.taken(it, Nearby.myId(this@ChooseActivity)); if (now.isNotEmpty() && now != taken) { taken = now; paint() } }; ui.postDelayed(this, 400) } }
    override fun onResume() { super.onResume(); if (mode == "join") { listener = Link.Listener(this); ui.post(look) } }
    override fun onPause() { super.onPause(); ui.removeCallbacks(look); listener?.stop(); listener = null }

    private fun paint() {
        if (ship in taken) (0..5).firstOrNull { it !in taken }?.let { ship = it; second = false }
        val c = Rival.colorOf(ship)
        big.removeAllViews(); big.addView(Pilots.round(this, Faces.pic(ship, second), 136, c), FrameLayout.LayoutParams(-1, -1))
        name.text = PilotNames.of(ship, second); from.text = tr("{0}, from {1}", Ships.name(ship), Cosmos.SUNS[Rival.sunOf(ship)].name)
        go.text = tr("RACE AS ") + PilotNames.of(ship, second).substringBefore(' ').uppercase(); go.background = Look.glass(this, 26f, Palette.argb(c), Palette.argb(c))
        tint.background = android.graphics.drawable.GradientDrawable().apply { gradientType = android.graphics.drawable.GradientDrawable.RADIAL_GRADIENT; gradientRadius = resources.displayMetrics.widthPixels * 0.6f; setGradientCenter(0.2f, 0.5f); colors = intArrayOf(Palette.argb(c, 0.30f), Color.TRANSPARENT) }
        for (x in cells) { val on = x.ship == ship && x.second == second; val gone = x.ship in taken
            x.v.alpha = if (gone) 0.32f else if (on) 1f else 0.78f; x.v.isSelected = on; x.v.isEnabled = !gone
            x.label.text = if (gone) taken.getValue(x.ship) else PilotNames.of(x.ship, x.second).substringBefore(' ')
            x.v.background = if (on) Look.glass(this, 14f, Palette.argb(Rival.colorOf(x.ship), 0.24f), Palette.argb(Rival.colorOf(x.ship))) else null }
    }

    private fun chosen() {
        if (mode == "gp") { Gp.choose(this, ship, second); setResult(RESULT_OK); finish(); return }
        PilotNames.setLast(this, ship, second)
        val race = if (mode == "host") Intent(this, RaceActivity::class.java).putExtra("space", true).putExtra("together", true)
            else @Suppress("DEPRECATION") (intent.getParcelableExtra<Intent>("race") ?: return finish())
        startActivity(race.setClass(this, RaceActivity::class.java).putExtra("ship", ship).putExtra("second", second)); finish()
    }
}
