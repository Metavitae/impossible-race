package com.metavitae.impossiblerace

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.LinearLayout

/** The end of a race: the place big in the winner's light, every pilot with face and time, then what to do next (it was a plain grey box). */
object ResultCard {
    /** who = pilot 0..5 for the portrait, or -1 (a friend with a nickname: its first letter in their colour). */
    class Row(val face: String, val name: String, val color: FloatArray, val time: String, val me: Boolean)
    private val easeOut = android.view.animation.PathInterpolator(0.23f, 1f, 0.32f, 1f)

    fun show(a: Activity, title: String, rows: List<Row>, note: String, main: String, onMain: () -> Unit, other: String? = null, onOther: () -> Unit = {}) {
        val d = a.resources.displayMetrics.density; fun px(v: Int) = (v * d).toInt()
        val content = a.findViewById<FrameLayout>(android.R.id.content)
        val win = rows.firstOrNull()?.color ?: Palette.player
        val shade = FrameLayout(a).apply { isClickable = true; setBackgroundColor(Color.argb(0xB8, 3, 3, 12)) }
        shade.addView(View(a).apply { background = GradientDrawable().apply { gradientType = GradientDrawable.RADIAL_GRADIENT; gradientRadius = a.resources.displayMetrics.widthPixels * 0.45f
            colors = intArrayOf(Palette.argb(win, 0.34f), Color.TRANSPARENT) } }, FrameLayout.LayoutParams(-1, -1))
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(px(24), px(14), px(24), px(14)) }
        val parts = ArrayList<View>()
        fun add(v: View, w: Int, h: Int, top: Int) { col.addView(v, LinearLayout.LayoutParams(w, h).apply { topMargin = px(top) }); parts.add(v) }
        add(Look.text(a, 32f, bold = true).apply { text = title; gravity = Gravity.CENTER; setShadowLayer(22f, 0f, 0f, Palette.argb(win, 1f)) }, -2, -2, 0)
        for ((i, r) in rows.withIndex()) {
            val line = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(12), px(3), px(14), px(3)); if (r.me) background = Look.glass(a, 12f, Color.argb(0x40, 255, 255, 255), Palette.argb(r.color, 0.8f)) }
            line.addView(Look.text(a, 16f, bold = true).apply { text = "${i + 1}" }, LinearLayout.LayoutParams(px(26), -2))
            val face = if (r.face.isNotEmpty()) Pilots.round(a, 0, r.face, 30, r.color) else Look.text(a, 14f, Palette.argb(r.color, 1f), true).apply { text = r.name.take(1).uppercase(); gravity = Gravity.CENTER
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.rgb(30, 30, 40)); setStroke(px(2), Palette.argb(r.color, 1f)) } }
            line.addView(face, LinearLayout.LayoutParams(px(30), px(30)).apply { marginEnd = px(12) })
            line.addView(Look.text(a, 15f, bold = true).apply { text = r.name; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
            line.addView(Look.text(a, 14f, Color.rgb(255, 230, 140), true).apply { text = r.time; gravity = Gravity.END; fontFeatureSettings = "tnum" }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(12) })
            add(line, px(360), -2, if (i == 0) 12 else 4)
        }
        if (note.isNotEmpty()) add(Look.text(a, 12f, Color.argb(0xCC, 255, 255, 255)).apply { text = note; gravity = Gravity.CENTER; maxWidth = px(360) }, -2, -2, 8)
        var gone = false
        fun close(then: () -> Unit) { if (gone) return; gone = true; content.removeView(shade); then() }
        fun button(t: String, strong: Boolean, tap: () -> Unit) = Look.text(a, if (strong) 17f else 14f, bold = true).apply { text = t; gravity = Gravity.CENTER; minHeight = px(48); minWidth = px(120)
            background = if (strong) Look.glass(a, 24f, Palette.argb(Palette.player, 0.85f), Palette.argb(Palette.player, 1f)) else Look.glass(a, 24f)
            setPadding(px(26), px(10), px(26), px(10)); setOnClickListener { close(tap) } }
        val buttons = LinearLayout(a).apply { gravity = Gravity.CENTER }
        if (other != null) buttons.addView(button(other, false, onOther), LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(14) })
        buttons.addView(button(main, true, onMain))
        add(buttons, -2, -2, 16)
        shade.addView(col, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        content.addView(shade, FrameLayout.LayoutParams(-1, -1))
        // a small screen: the whole card shrinks, its buttons are never cut
        val free = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED); col.measure(free, free)
        val k = minOf(1f, content.height / col.measuredHeight.toFloat().coerceAtLeast(1f), content.width / col.measuredWidth.toFloat().coerceAtLeast(1f))
        if (k < 1f && k > 0f) { col.layoutParams = FrameLayout.LayoutParams(col.measuredWidth, col.measuredHeight, Gravity.CENTER); col.scaleX = k; col.scaleY = k }
        // it is laid under the podium film: the lines come in, one after another, when the podium leaves
        for (v in parts) { v.alpha = 0f; v.translationY = 12 * d }
        fun play() { for ((i, v) in parts.withIndex()) v.animate().alpha(1f).translationY(0f).setStartDelay(i * 50L).setDuration(280).setInterpolator(easeOut).start() }
        if (a.hasWindowFocus()) play() else shade.viewTreeObserver.addOnWindowFocusChangeListener(object : ViewTreeObserver.OnWindowFocusChangeListener {
            override fun onWindowFocusChanged(has: Boolean) { if (has) { play(); shade.post { if (shade.viewTreeObserver.isAlive) shade.viewTreeObserver.removeOnWindowFocusChangeListener(this) } } } })
    }
}
