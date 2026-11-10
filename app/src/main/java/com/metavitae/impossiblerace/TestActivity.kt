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
import android.widget.TextView

/**
 * The test plan screen: every step with where it stands (next, passed, failed, skipped, not run).
 * Big button = run the next step. Tap a step = run just that one again. Hold "Start over" = new round.
 * adb door for CC: --es run T4 (one step), --ez all true (every step from the next one on), --ez auto true (the ship
 * makes the taps itself), --ez reset true (start over without asking: only from adb, never from a finger).
 */
class TestActivity : Activity() {
    private lateinit var list: LinearLayout
    private lateinit var runBtn: TextView
    private var auto = false; private var chain = false
    private val tried = HashSet<String>()
    private val dp get() = resources.displayMetrics.density

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        auto = intent.getBooleanExtra("auto", false)
        chain = intent.getBooleanExtra("all", false)
        if (intent.getBooleanExtra("reset", false)) TestPlan.startOver(this)
        val root = FrameLayout(this).apply { background = Look.space() }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding((24 * dp).toInt(), (16 * dp).toInt(), (24 * dp).toInt(), (16 * dp).toInt()) }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(Look.text(this, 22f, bold = true).apply { text = "Test plan" }, LinearLayout.LayoutParams(0, -2, 1f))
        val over = Look.text(this, 13f, bold = true).apply { text = "Start over"; gravity = Gravity.CENTER; background = Look.glass(this@TestActivity, 20f); setPadding((16 * dp).toInt(), (10 * dp).toInt(), (16 * dp).toInt(), (10 * dp).toInt()) }
        over.setOnClickListener { HomeActivity.askStartOver(this) { refresh() } }
        head.addView(over)
        head.addView(View(this), LinearLayout.LayoutParams((12 * dp).toInt(), 1))
        runBtn = Look.text(this, 15f, bold = true).apply { gravity = Gravity.CENTER; setPadding((22 * dp).toInt(), (12 * dp).toInt(), (22 * dp).toInt(), (12 * dp).toInt()) }
        runBtn.setOnClickListener { TestPlan.next(this)?.let { runStep(it) } }
        head.addView(runBtn)
        col.addView(head)
        col.addView(Look.text(this, 12f, Color.argb(0x99, 255, 255, 255)).apply { text = "Results go to Download/ImpossibleRace/tests/${TestPlan.run(this@TestActivity)}. Each step: 3-2-1 and a beep to start, two beeps at the end."; setPadding(0, (6 * dp).toInt(), 0, (10 * dp).toInt()) })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        refresh()
        intent.getStringExtra("run")?.let { id -> TestPlan.steps.firstOrNull { it.id == id }?.let { runStep(it) } }
            ?: if (chain) TestPlan.next(this)?.let { runStep(it) } else Unit
    }

    private fun refresh() {
        list.removeAllViews()
        val next = TestPlan.next(this)
        for (s in TestPlan.steps) {
            val st = TestPlan.status(this, s.id); val isNext = s == next
            val (label, col) = when {
                isNext -> "NEXT" to Palette.floors[1]
                st == TestPlan.Status.PASS -> "PASSED" to floatArrayOf(0.3f, 1f, 0.55f)
                st == TestPlan.Status.FAIL -> "FAILED" to floatArrayOf(1f, 0.35f, 0.35f)
                st == TestPlan.Status.SKIPPED -> "SKIPPED" to floatArrayOf(0.7f, 0.7f, 0.7f)
                else -> "NOT RUN" to floatArrayOf(0.5f, 0.5f, 0.6f)
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = Look.glass(this@TestActivity, 14f, if (isNext) Palette.argb(Palette.floors[1], 0.18f) else Color.argb(0x44, 10, 12, 30))
                setPadding((14 * dp).toInt(), (10 * dp).toInt(), (14 * dp).toInt(), (10 * dp).toInt())
            }
            row.addView(Look.text(this, 15f, bold = true).apply { text = s.id }, LinearLayout.LayoutParams((48 * dp).toInt(), -2))
            val mid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            mid.addView(Look.text(this, 15f, bold = true).apply { text = s.title + if (s.ar) "  · camera" else "" })
            val res = TestPlan.result(this, s.id)
            if (res.isNotEmpty()) mid.addView(Look.text(this, 12f, Color.argb(0xBB, 255, 255, 255)).apply { text = res; setPadding(0, (3 * dp).toInt(), 0, 0) })
            row.addView(mid, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(Look.text(this, 11f, bold = true).apply { text = label; setTextColor(Palette.argb(col)); setPadding((10 * dp).toInt(), 0, 0, 0) })
            row.setOnClickListener {
                if (st == TestPlan.Status.NOT_RUN) runStep(s)
                else Look.confirm(this, "Run ${s.id} again?", "Only ${s.id} runs again. The other steps keep their results.", "Run again") { runStep(s) }
            }
            list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = (8 * dp).toInt() })
        }
        if (next == null) { runBtn.text = "ALL DONE"; runBtn.background = Look.glass(this, 22f) }
        else { runBtn.text = "RUN ${next.id}"; runBtn.background = Look.glass(this, 22f, Palette.argb(Palette.player, 0.85f), Palette.argb(Palette.player)) }
    }

    private fun runStep(s: TestPlan.Step) {
        tried.add(s.id)
        startActivityForResult(Intent(this, RaceActivity::class.java).putExtra("test", s.id).putExtra("auto", auto).putExtra("space", intent.getBooleanExtra("space", false)), 7)
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        refresh()
        if (chain) TestPlan.next(this)?.takeIf { it.id !in tried }?.let { n -> window.decorView.postDelayed({ if (!isFinishing) runStep(n) }, 1500) }
    }
}
