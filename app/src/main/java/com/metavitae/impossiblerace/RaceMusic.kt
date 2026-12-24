package com.metavitae.impossiblerace

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper

/**
 * The race's own music (founder, Dec 23: "Loved Surf take 1", and on Dec 24 "all five" surf tunes, one for each other Sun).
 * It starts on GO and repeats until someone wins; it steps back while Lyra or Dex speak, so every word is heard.
 * The pieces are cut to repeat on the beat by narration/band/race_loops.py. The MUSIC slider in Settings rules it.
 */
class RaceMusic(ctx: Context, sun: Int, private val talking: () -> Boolean) {
    val piece = PIECES[sun.coerceIn(0, 5)]
    private val vol = Settings.musicVol(ctx)
    private val ui = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null; private var ready = false; private var wanted = false
    private var level = 0f; private var ending = false

    init {
        if (vol > 0f) try {
            player = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                ctx.assets.openFd("race_music/$piece.ogg").use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                isLooping = true; setVolume(0f, 0f)
                setOnPreparedListener { ready = true; if (wanted) go() }
                setOnErrorListener { _, what, extra -> android.util.Log.e("SixSuns", "race music $what $extra"); stop(); true }
                prepareAsync()
            }
        } catch (e: Exception) { android.util.Log.e("SixSuns", "race music", e); stop() }
    }
    private val step = object : Runnable {
        override fun run() {
            val p = player ?: return
            val to = if (ending) 0f else if (talking()) UNDER else FULL
            level += (to - level) * (if (to < level) 0.22f else 0.08f)   // down quickly, back up gently
            if (ending && level < 0.01f) { stop(); return }
            p.setVolume(level * vol, level * vol); ui.postDelayed(this, 40)
        }
    }
    private fun go() { player?.start(); ui.removeCallbacks(step); ui.post(step) }
    /** GO, RESUME, or back from another app. */
    fun play() { if (ending) return; wanted = true; if (ready) go() }
    fun pause() { wanted = false; ui.removeCallbacks(step); if (ready) try { player?.pause() } catch (_: Exception) {} }
    /** The race has a winner: the music leaves the stage to the fanfare. */
    fun fadeOut() { ending = true; if (!wanted) stop() }
    fun stop() { ui.removeCallbacksAndMessages(null); wanted = false; ready = false; player?.release(); player = null }

    companion object {
        /** One piece per Sun: Auren, Cobre, Brasa, Cian, Albor, Umbra. The favourite opens the game. */
        val PIECES = listOf("surf_1", "sun_cobre", "sun_brasa", "sun_cian", "sun_albor", "sun_umbra")   // every Sun its own surf tune (founder, Dec 24)
        private const val FULL = 0.62f; private const val UNDER = 0.24f
    }
}
