package com.metavitae.impossiblerace

import android.graphics.Color
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.sin

/**
 * The computer won the Grand Prix (founder, Dec 22: the big celebration is for real people): twelve seconds with that pilot,
 * the face, the ship and the home Sun, and a promise for next year. The band's last bars, from the big hit to the last one.
 */
class RivalCaptainActivity : EndFilm() {
    private companion object { const val HIT = 0.95f; const val LAST = 8.15f }
    override val narration = "none"; override val voiceAt = 0f
    override val score = "film/rival_score.ogg"; override val scoreAt = 0.5f
    override val length = 13f
    private lateinit var big: TextView; private lateinit var small: TextView; private lateinit var next: TextView
    override fun stage(): GLSurfaceView.Renderer = Show(this)
    override fun dress() {
        val w = resources.displayMetrics.widthPixels
        big = words(34f, Color.rgb(255, 150, 30), 0.10f); small = words(17f, Color.rgb(255, 190, 70), 0.24f); next = words(24f, Color.BLACK, 0.08f)
        big.text = Gp.pilotName(who).uppercase(); small.text = tr("STAR CAPTAIN · 501 AGP"); small.setTextColor(Color.rgb(255, 214, 110)); next.text = tr("Next year, the title is yours to take.")
        for (v in listOf(big, small)) root.addView(v, FrameLayout.LayoutParams((w * 0.5f).toInt(), -2, Gravity.CENTER_VERTICAL or Gravity.START))
        root.addView(next, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
    }
    private fun fade(t: Float, a: Float, b: Float) = ((t - a) / 0.3f).coerceIn(0f, 1f) * ((b - t) / 0.4f).coerceIn(0f, 1f)
    override fun tick(t: Float) {
        big.alpha = fade(t, HIT, LAST - 0.2f); big.translationY = 0.10f * root.height
        small.alpha = fade(t, HIT + 1.33f, LAST - 0.2f); small.translationY = 0.21f * root.height
        next.alpha = fade(t, LAST, length - 0.4f); next.translationY = 0.07f * root.height
    }
    override fun black(t: Float) = maxOf(1f - t / 0.9f, (t - (length - 1f)) / 0.9f)
    override fun next() { }

    private class Show(val act: RivalCaptainActivity) : EndSpace(act), GLSurfaceView.Renderer {
        override fun onSurfaceCreated(g: GL10?, c: EGLConfig?) = initStage()
        override fun onSurfaceChanged(g: GL10?, w: Int, h: Int) { GLES20.glViewport(0, 0, w, h); aspect = w / h.toFloat().coerceAtLeast(1f) }
        override fun onDrawFrame(g: GL10?) {
            act.pictured(); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            val t = act.now; val c = colour(0); val home = Gp.homeSun(pilot(0))
            if (t < LAST) { val u = t / LAST
                cam(0.3f * (1f - u), 0.1f, 6.4f - 0.5f * u, 0f, 0f, 0f, 44f); starsDraw(); sunAt(home, -4.6f, 1.9f, -8f, 1.6f, t)
                glow(2.0f, 0.15f, -1f, 3.4f, c, 0.5f); face(mine, 2.0f, 0.1f, 0f, 1.85f, c, ease((t - 0.4f) / 0.8f))
                racer(0, -4.6f + 4.4f * ease(u), 0.95f - 0.15f * u, 1.0f, 15f, 0f, 6f, 20f * sin(u * 2f * PI.toFloat()), 1.1f)
            } else { val u = (t - LAST) / (act.length - LAST)
                // the Sun that waits for you: the player's own, and the player's own ship going to meet it
                cam(0f, 0.3f, 6.4f - 0.6f * u, 0f, 0.2f, 0f, 44f); starsDraw(); sunAt(0, 0f, 2.0f, -9f, 1.5f, t); glow(0f, 2.0f, -9.5f, 7f, GOLD, 0.5f)
                racer(if (pilot(0) == 0) 0 else 1, 0f, -1.35f + 0.5f * u, 2.6f - 3.4f * u, 9f, 90f, 0f, 0f, 1f) }
        }
    }
}
