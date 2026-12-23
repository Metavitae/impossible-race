package com.metavitae.impossiblerace

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView

/**
 * The testers' edition only: before anything else, the invite code (Kithe VIP Circle), then what the test sends with
 * I AGREE / No thanks. Back closes the app. Same flow as Handloft Test, in Six Suns GP's own look.
 */
class GateActivity : Activity() {
    private val dp by lazy { resources.displayMetrics.density }
    private lateinit var stage: FrameLayout

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        stage = FrameLayout(this).apply { background = Look.space() }
        setContentView(stage)
        if (android.os.Build.VERSION.SDK_INT >= 36) onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { finishAffinity() }   // Android 16 no longer calls onBackPressed
        if (Tester.code(this).isEmpty() || Tester.off(this)) showCode() else showConsent()
    }

    private fun px(v: Int) = (v * dp).toInt()

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
        background = Look.glass(this@GateActivity, 22f, Color.argb(0xCC, 14, 14, 34))
        setPadding(px(28), px(22), px(28), px(22))
    }

    private fun put(v: LinearLayout, width: Int = 460) {
        stage.removeAllViews()
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val holder = FrameLayout(this)
        holder.addView(v, FrameLayout.LayoutParams(px(width), -2, Gravity.CENTER))
        holder.minimumHeight = resources.displayMetrics.heightPixels
        scroll.addView(holder, FrameLayout.LayoutParams(-1, -2))
        stage.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        v.alpha = 0f; v.translationY = 14 * dp
        v.animate().alpha(1f).translationY(0f).setDuration(260).setInterpolator(DecelerateInterpolator()).start()
    }

    private fun button(label: String, main: Boolean, onTap: () -> Unit) = Look.text(this, 16f, bold = true).apply {
        text = label; gravity = Gravity.CENTER
        background = if (main) Look.glass(this@GateActivity, 26f, Palette.argb(Palette.player, 0.85f), Palette.argb(Palette.player)) else Look.glass(this@GateActivity, 26f)
        setOnClickListener { onTap() }
    }

    private fun showCode() {
        val c = card()
        c.addView(Look.text(this, 11f, Color.argb(0xAA, 255, 255, 255), true).apply { text = "KITHE VIP CIRCLE"; letterSpacing = 0.2f })
        c.addView(View(this), LinearLayout.LayoutParams(1, px(8)))
        c.addView(Look.text(this, 22f, bold = true).apply { text = "Six Suns GP · test"; gravity = Gravity.CENTER })
        c.addView(View(this), LinearLayout.LayoutParams(1, px(6)))
        c.addView(Look.text(this, 13f, Color.argb(0xCC, 255, 255, 255)).apply { text = "Type the code you were sent."; gravity = Gravity.CENTER })
        c.addView(View(this), LinearLayout.LayoutParams(1, px(16)))
        val box = EditText(this).apply {
            hint = "SG-XXXXX"; setHintTextColor(Color.argb(0x55, 255, 255, 255)); setTextColor(Color.WHITE); textSize = 22f
            gravity = Gravity.CENTER; letterSpacing = 0.15f; isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(InputFilter.LengthFilter(10), InputFilter.AllCaps()); imeOptions = EditorInfo.IME_ACTION_DONE
            background = Look.glass(this@GateActivity, 14f); setPadding(px(12), px(10), px(12), px(10))
        }
        c.addView(box, LinearLayout.LayoutParams(px(260), -2))
        c.addView(View(this), LinearLayout.LayoutParams(1, px(10)))
        val said = Look.text(this, 13f, Color.rgb(255, 190, 120)).apply { gravity = Gravity.CENTER; text = if (Tester.off(this@GateActivity)) "This code is switched off. Ask the person who invited you." else "" }
        c.addView(said, LinearLayout.LayoutParams(-1, -2))
        c.addView(View(this), LinearLayout.LayoutParams(1, px(12)))
        var go: View? = null
        fun send() {
            go?.isEnabled = false; said.setTextColor(Color.argb(0xCC, 255, 255, 255)); said.text = "Checking…"
            Tester.claim(this, box.text.toString()) { r ->
                go?.isEnabled = true; said.setTextColor(Color.rgb(255, 190, 120))
                when (r) {
                    "ok" -> showConsent()
                    "unknown" -> said.text = "That code isn't known. Check the 5 letters after SG-."
                    "off" -> said.text = "This code is switched off. Ask the person who invited you."
                    "full" -> said.text = "This code is already in use on another phone."
                    else -> said.text = "No internet. Connect and try again."
                }
            }
        }
        go = button("ENTER", true) { send() }
        box.setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_DONE) { send(); true } else false }
        c.addView(go, LinearLayout.LayoutParams(px(200), px(50)))
        put(c)
    }

    /** Landscape phones are short: the words on the left, the two buttons on the right, so I AGREE is always in sight. */
    private fun showConsent() {
        val c = card().apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        words.addView(Look.text(this, 19f, bold = true).apply { text = "What this test sends" })
        words.addView(View(this), LinearLayout.LayoutParams(1, px(8)))
        words.addView(Look.text(this, 13f, Color.argb(0xDD, 255, 255, 255)).apply {
            setLineSpacing(0f, 1.2f)
            text = "About once a day, on Wi-Fi, a short note to Kithe:\n" +
                "• each race: which Sun, room or screen, your place, laps and times, the ship's damage\n" +
                "• the phone's model, Android version, battery and how warm it got\n" +
                "• what you write in TELL US, only when you send it\n\n" +
                "Never sent: pictures, the camera, your room, your name, where you are."
        })
        c.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        c.addView(View(this), LinearLayout.LayoutParams(px(22), 1))
        val side = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        side.addView(Look.text(this, 12f, Color.rgb(255, 205, 120)).apply {
            gravity = Gravity.CENTER; text = "The deal: race on ${Tester.DEAL_DAYS} different days and tell us what you think once. The finished game is yours, free."
        }, LinearLayout.LayoutParams(px(190), -2))
        side.addView(View(this), LinearLayout.LayoutParams(1, px(14)))
        side.addView(button("I AGREE", true) { Tester.agree(this); finish() }, LinearLayout.LayoutParams(px(190), px(50)))
        side.addView(View(this), LinearLayout.LayoutParams(1, px(10)))
        side.addView(button("No thanks", false) { finishAffinity() }, LinearLayout.LayoutParams(px(190), px(42)))
        c.addView(side)
        put(c, 680)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { finishAffinity() }
}
