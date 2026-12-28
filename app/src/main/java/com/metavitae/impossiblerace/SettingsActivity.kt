package com.metavitae.impossiblerace

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

/**
 * The phone's vibration (founder, Dec 23), in two strengths the player sets: HITS (crashes, spins, falls) and TOUCHES
 * (pickups, shots, lane changes). Only in races on the screen: Google warns that vibration disturbs AR tracking, so a
 * race in the room (`room` = true) never vibrates.
 */
class Buzz(ctx: Context, private val room: Boolean) {
    private val hits = Settings.buzzHits(ctx); private val touches = Settings.buzzTouches(ctx)
    private val vib: Vibrator? = try {
        (if (android.os.Build.VERSION.SDK_INT >= 31) (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        else @Suppress("DEPRECATION") (ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)).takeIf { it.hasVibrator() }
    } catch (e: Exception) { null }
    val works get() = vib != null

    /** What each race event feels like. */
    fun event(type: String) { when (type) {
        "HIT" -> hit(180, 0.8f); "SPIN" -> hit(320, 1f); "CRASH" -> hit(240, 0.9f); "FALL" -> hit(380, 1f); "OUT" -> hit(500, 1f)
        "SHIELD" -> hit(120, 0.6f); "SKID" -> hit(80, 0.5f); "RAIL" -> hit(60, 0.6f); "WIND", "TWINS" -> hit(110, 0.6f); "OVERHEAT" -> hit(300, 0.9f); "LAND" -> hit(70, 0.5f)
        "PICKUP" -> touch(35, 0.7f); "FIRE" -> touch(45, 0.8f); "USE" -> touch(90, 0.9f); "LANE" -> touch(15, 0.4f); "STEP" -> touch(20, 0.5f)
        "LAP" -> touch(80, 0.7f); "FINISH" -> touch(250, 1f)
    } }
    fun hit(ms: Long, strength: Float) = go(ms, strength * hits)
    fun touch(ms: Long, strength: Float) = go(ms, strength * touches)
    private fun go(ms: Long, s: Float) {
        if (room || s <= 0.01f) return
        val v = vib ?: return
        // a phone that can't vibrate softly does a shorter one instead
        val e = if (v.hasAmplitudeControl()) VibrationEffect.createOneShot(ms, (s * 255).toInt().coerceIn(1, 255)) else VibrationEffect.createOneShot((ms * s).toLong().coerceAtLeast(8), VibrationEffect.DEFAULT_AMPLITUDE)
        try { @Suppress("DEPRECATION") v.vibrate(e, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build()) } catch (_: Exception) {}
    }
}

/** SETTINGS: every volume, the vibration, the nickname, and what the screen shows. Each slider plays an example when you let go. */
class SettingsActivity : Activity() {
    private val dp get() = resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).toInt()
    private val ui = Handler(Looper.getMainLooper())
    private val sounds by lazy { Sounds(this) }
    private var soundsMade = false
    private var sample: MediaPlayer? = null
    private lateinit var col: LinearLayout

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = FrameLayout(this).apply { background = Look.space() }
        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(24), px(68), px(24), px(28)) }

        head(tr("YOU"), tr("Your nickname in every race. Leave it empty and you race under your pilot's name."))
        row(tr("Nickname"), nicknameBox(this), px(250))
        row(tr("My phones: one season on all of them"), open { Age.need(this) { startActivity(android.content.Intent(this, PhonesActivity::class.java)) } }, -2)

        // the game's language: one tap changes it, this page and HOME are drawn again
        row("Language · Idioma", Look.text(this, 13f, bold = true).apply { text = if (L.spanish) "ESPAÑOL" else "ENGLISH"; gravity = Gravity.CENTER; minHeight = px(48); background = Look.glass(this@SettingsActivity, 24f); setPadding(px(24), 0, px(24), 0)
            setOnClickListener { L.choose(this@SettingsActivity, if (L.spanish) "en" else "es"); recreate() } }, -2)

        head(tr("VOLUME"), tr("Let go of a slider to hear it. The phone's own volume buttons still change everything together."))
        slider(tr("Music"), "musicVol", Settings.musicVol(this)) { v -> hear(v) { MediaPlayer.create(this, R.raw.fanfare_track) } }
        slider(tr("Narrator"), "narrator", Settings.narrator(this)) { v -> hear(v) { asset("${L.narration}/sun0.ogg") } }
        toggle(tr("Commentators Lyra and Dex"), "voicesOn", Settings.voicesOn(this))
        slider(tr("Commentators"), "voices", Settings.voices(this)) { v -> hear(v) { asset(if (L.spanish) "voices_es/l_que_buena_maniobra.ogg" else "voices/l_nice_move.ogg") } }
        slider(tr("Sound effects"), "fx", Settings.fx(this)) { v -> withSounds { it.fxVol = v; it.play("pickup") } }
        slider(tr("Engines and whoosh"), "engines", Settings.engines(this)) { v -> withSounds { it.loopVol = v; it.loop("try", "engine", 0.6f, 0f, 1f); ui.postDelayed({ it.stopLoop("try") }, 1000) } }

        head(tr("VIBRATION"), if (Buzz(this, false).works) tr("Only in races on the screen. In the room the phone stays still, because shaking confuses the camera.") else tr("This phone can't vibrate."))
        slider(tr("Hits and crashes"), "buzzHits", Settings.buzzHits(this)) { Buzz(this, false).hit(240, 0.9f) }
        slider(tr("Pickups, shots and steering"), "buzzTouches", Settings.buzzTouches(this)) { Buzz(this, false).touch(45, 0.8f) }

        head(tr("SCREEN"), tr("Turn off whatever feels like too much."))
        toggle(tr("Subtitles (the narrator's words)"), "subtitles", Settings.subtitles(this))
        toggle(tr("Big subtitles"), "bigSubtitles", Settings.bigSubtitles(this))
        toggle(tr("Flashes on hits"), "flashes", Settings.flashes(this))
        toggle(tr("Screen shake"), "shake", Settings.shake(this))
        toggle(tr("Speed lines"), "speedLines", Settings.speedLines(this))

        head(tr("PLAYING TOGETHER"), null)
        if (Age.watch(this)) toggle(tr("Share my races on this wifi"), "share", Settings.share(this))
        row(tr("Grown-ups: what this phone shares"), open { startActivity(android.content.Intent(this, AgeActivity::class.java).putExtra("mode", "grownups")) }, -2)

        root.addView(ScrollView(this).apply { addView(col) }, FrameLayout.LayoutParams(-1, -1))
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(16), px(10), px(24), px(8)); setBackgroundColor(Color.argb(0xE6, 6, 5, 20)) }
        bar.addView(Look.text(this, 13f, bold = true).apply { text = tr("‹ BACK"); gravity = Gravity.CENTER; background = Look.glass(this@SettingsActivity, 16f); setPadding(px(16), px(12), px(16), px(12)); setOnClickListener { finish() } })
        bar.addView(Look.text(this, 20f, bold = true).apply { text = tr("SETTINGS"); letterSpacing = 0.1f; setPadding(px(16), 0, 0, 0) })
        root.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        setContentView(root)
    }

    private fun open(go: () -> Unit) = Look.text(this, 13f, bold = true).apply { text = tr("OPEN"); gravity = Gravity.CENTER; minHeight = px(48); background = Look.glass(this@SettingsActivity, 24f); setPadding(px(24), 0, px(24), 0); setOnClickListener { go() } }
    private fun head(t: String, line: String?) {
        col.addView(Look.text(this, 15f, Color.rgb(255, 205, 110), true).apply { text = t; letterSpacing = 0.14f }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(if (col.childCount == 0) 6 else 30) })
        if (line != null) col.addView(Look.text(this, 13f, Color.argb(0xBB, 255, 255, 255)).apply { text = line }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(6) })
    }
    private fun row(label: String, control: View, w: Int = 0): LinearLayout {
        val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; minimumHeight = px(52) }
        r.addView(Look.text(this, 15f, bold = true).apply { text = label }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(12) })
        r.addView(control, if (w == 0) LinearLayout.LayoutParams(0, px(48), 1.2f) else LinearLayout.LayoutParams(w, -2))
        col.addView(r, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(4) })
        return r
    }
    private fun toggle(label: String, key: String, now: Boolean) {
        val s = Switch(this).apply {
            isChecked = now; minimumHeight = px(48); contentDescription = label; thumbTintList = ColorStateList.valueOf(Color.WHITE)
            trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Palette.argb(Palette.player, 0.9f), Color.argb(0x66, 255, 255, 255)))
            setOnCheckedChangeListener { _, on -> Settings.set(this@SettingsActivity, key, on) }
        }
        row(label, s, -2)
    }
    private fun slider(label: String, key: String, now: Float, example: (Float) -> Unit) {
        val pct = Look.text(this, 14f, bold = true).apply { gravity = Gravity.END; minWidth = px(56) }
        fun say(v: Int) { pct.text = if (v == 0) tr("OFF") else "$v%" }
        val bar = SeekBar(this).apply {
            max = 100; progress = Math.round(now * 100); contentDescription = label
            progressTintList = ColorStateList.valueOf(Palette.argb(Palette.player)); thumbTintList = ColorStateList.valueOf(Color.WHITE)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, v: Int, user: Boolean) { say(v); if (user) Settings.set(this@SettingsActivity, key, v / 100f) }
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) { if (sb.progress > 0) example(sb.progress / 100f) }
            })
        }
        say(bar.progress); row(label, bar).addView(pct)
    }

    // ---------- the examples ----------
    private val hush = Runnable { stopSample() }
    private fun stopSample() { ui.removeCallbacks(hush); sample?.let { try { it.release() } catch (_: Exception) {} }; sample = null }
    private fun asset(path: String) = MediaPlayer().apply { assets.openFd(path).use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }; prepare() }
    /** Three seconds of the real thing at the new volume. */
    private fun hear(v: Float, make: () -> MediaPlayer?) {
        stopSample()
        sample = try { make()?.apply { setVolume(v, v); start() } } catch (e: Exception) { null }
        ui.postDelayed(hush, 3000)
    }
    /** The race sounds load in a moment the first time: the example waits for them. */
    private fun withSounds(go: (Sounds) -> Unit) { val first = !soundsMade; soundsMade = true; val s = sounds; ui.postDelayed({ if (!isDestroyed) go(s) }, if (first) 700L else 0L) }

    override fun onPause() { super.onPause(); stopSample(); if (soundsMade) sounds.keepOnly(emptySet()) }
    override fun onDestroy() { super.onDestroy(); ui.removeCallbacksAndMessages(null); if (soundsMade) sounds.release() }
}
