package com.metavitae.impossiblerace

import android.graphics.Color
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import com.metavitae.impossiblerace.engine.Cosmos
import com.metavitae.impossiblerace.engine.Rival
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * THE STAR CAPTAIN (founder, Dec 22: "needs more celebration", "something like Tank!"). The whole Grand Prix is won:
 *  Cut to the founder's take (celebration, take 2): 180 beats a minute, a stab at 0.46 s, a low groove, the band at 5.47 s, a drop at 32 s,
 *  the band again at 37.47 s, the last hit at 44.98 s.
 *  0. the narrator over the eclipse breaking; his last word, "You.", sets off the band;
 *  1. the six Suns light up over the groove, each with fireworks in its colour;  2. you fly with the five rivals in formation, and roll;
 *  3. each rival salutes you: the face, the ship dipping its wings, the home Sun;  4. you, with the six Suns turning round you;
 *  5. the stands, STAR CAPTAIN when the band comes back, the whole sky on the last hit. Every cut falls on a bar of the music. Then the credits.
 */
class StarCaptainActivity : EndFilm() {
    companion object {
        const val BEAT = 60f / 180f; const val BAR = BEAT * 4f
        const val GO = 7.6f; const val STAB = 0.46f        // the first stab (on "You."), and where it is in the recording
        const val BAND = GO + 15 * BEAT                   // the whole band comes in
        fun bar(n: Float) = BAND + n * BAR
        const val STEP = 2.5f * BEAT; fun sun(i: Int) = GO + i * STEP
        val SUNS = GO; val FLY = bar(3f); val SALUTE = bar(10f); val EACH = BAR * 2f; val YOU = bar(20f) - BEAT / 2f; val CROWN = bar(22.5f); val HIT = bar(24f); val LAST = GO + 44.52f
    }
    override val narration = "end"; override val voiceAt = 0.4f
    override val score = "film/captain_score.ogg"; override val scoreAt = GO - STAB
    override val duckUntil = GO - 0.25f
    // "You." is said only to the player; a friend's name lands with the band instead (founder, Dec 22: any of the six can win)
    override val voiceTo by lazy { if (who == 0) 1e9f else (cues.getOrNull(3)?.first ?: 7.2f) - 0.15f }
    private val star by lazy { Gp.starName(this, who).uppercase() }
    private val others by lazy { (0..5).filter { it != who }.map { (if (it == 0) PilotNames.me(this) else Gp.pilotName(it)).substringBefore(' ').uppercase() } }
    override val length = LAST + 4.2f
    private lateinit var big: TextView; private lateinit var small: TextView
    override fun stage(): GLSurfaceView.Renderer = Show(this)
    override fun dress() {
        big = words(50f, Color.rgb(255, 150, 30), 0.14f); root.addView(big, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        small = words(20f, Color.rgb(255, 190, 70), 0.24f); root.addView(small, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
    }
    /** A word that lands on the beat: big, then settling; gone when its time is over. */
    private fun land(v: TextView, s: String, t: Float, from: Float, to: Float, x: Float, y: Float) {
        if (v.text != s) v.text = s
        val u = ((t - from) / 0.28f).coerceIn(0f, 1f); val k = 1f + 0.45f * (1f - u) * (1f - u) * (1f - u)
        v.setTextColor(if (s == tr("STAR CAPTAIN")) Color.rgb(255, 214, 110) else Color.WHITE); v.scaleX = k; v.scaleY = k; v.alpha = (u * 2f).coerceAtMost(1f) * ((to - t) / 0.15f).coerceIn(0f, 1f); v.translationX = x * root.width; v.translationY = y * root.height
    }
    override fun tick(t: Float) { when {
        t < SUNS -> { big.alpha = 0f; small.alpha = 0f }
        t < FLY -> { val i = ((t - SUNS) / STEP).toInt(); if (who != 0 && t >= BAND) land(big, star, t, BAND, FLY, 0f, 0.12f) else big.alpha = 0f; if (t < BAND) land(small, Cosmos.SUNS[i.coerceIn(0, 5)].name.uppercase(), t, sun(i), sun(i + 1), 0f, 0.27f) else land(small, tr("SIX SUNS. ONE CAPTAIN."), t, BAND, FLY, 0f, 0.27f) }
        t < SALUTE -> { big.alpha = 0f; small.alpha = 0f }
        t < YOU -> { val i = ((t - SALUTE) / EACH).toInt().coerceIn(0, 4); val a = SALUTE + i * EACH; val x = if (i % 2 == 0) 0.17f else -0.17f
            land(big, others[i], t, a, a + EACH, x, 0.12f); land(small, tr("SALUTES YOU"), t, a + BEAT, a + EACH, x, 0.24f) }
        t < CROWN -> { big.alpha = 0f; land(small, star, t, YOU + 2 * BEAT, CROWN, 0f, 0.345f) }
        t < HIT -> { big.alpha = 0f; small.alpha = 0f }
        else -> { land(big, tr("STAR CAPTAIN"), t, HIT, length - 0.6f, 0f, 0.02f); land(small, star + " · 501 AGP", t, HIT + 2 * BEAT, length - 0.6f, 0f, 0.155f) }
    } }
    override fun black(t: Float) = maxOf(1f - t / 1.2f, (t - (length - 1.1f)) / 1f)
    override fun next() { startActivity(android.content.Intent(this, EndingActivity::class.java).putExtra("who", who)) }

    private class Show(val act: StarCaptainActivity) : EndSpace(act), GLSurfaceView.Renderer {
        private class Fw(val x: Float, val y: Float, val z: Float, val r: Float, val at: Float, val c: FloatArray)
        private val fw = ArrayList<Fw>()
        init {   // the fireworks are planned with the music, not thrown at random
            val r = java.util.Random(501)
            for (i in 0 until 6) for (k in 0 until 3) fw.add(Fw(sx(i) + (r.nextFloat() - 0.5f) * 3.4f, sy(i) + 0.6f + r.nextFloat() * 1.6f, -13f, 1.5f + r.nextFloat(), sun(i) + k * BEAT * 0.7f, Cosmos.SUNS[i].color))
            for (k in 0 until 8) fw.add(Fw(-8f + k * 2.3f, 1.2f + (k % 3) * 1.1f, -13f, 2.2f, BAND + k * BEAT, Cosmos.SUNS[k % 6].color))
            // above the title, never behind it: the words must stay readable
            var t = HIT; while (t < LAST - BEAT) { val n = 2
                for (j in 0 until n) fw.add(Fw(-8.5f + r.nextFloat() * 17f, 4.0f + r.nextFloat() * 2.4f, -11f - r.nextFloat() * 4f, 1.5f + r.nextFloat() * 1.3f, t + j * 0.08f, if (r.nextInt(4) == 0) GOLD else Cosmos.SUNS[r.nextInt(6)].color))
                t += BEAT }
            for (h in listOf(HIT, LAST)) for (k in 0 until 7) fw.add(Fw(-7.5f + k * 2.5f, 4.6f, -12f, if (h == LAST) 3.4f else 2.8f, h, Cosmos.SUNS[k % 6].color))
            for (k in 0 until 9) fw.add(Fw(-8f + k * 2f, 5.0f + (k % 2), -13f, 2.6f, LAST + 0.12f + k * 0.09f, GOLD))
        }
        private fun sx(i: Int) = (i - 2.5f) * 3.5f
        private fun sy(i: Int) = 0.9f - 0.16f * (i - 2.5f) * (i - 2.5f)
        override fun onSurfaceCreated(g: GL10?, c: EGLConfig?) = initStage()
        override fun onSurfaceChanged(g: GL10?, w: Int, h: Int) { GLES20.glViewport(0, 0, w, h); aspect = w / h.toFloat().coerceAtLeast(1f) }
        private fun works(t: Float, from: Float, to: Float) { for (f in fw) if (f.at >= from - 0.01f && f.at < to) firework(f.x, f.y, f.z, f.r, (t - f.at) / 1.5f, f.c) }
        private fun kick(t: Float): Float { val b = ((t - GO) / BEAT) % 1f; return if (t < GO) 0f else (1f - b) * (1f - b) }   // 1 on each beat, dying away

        override fun onDrawFrame(g: GL10?) {
            act.pictured(); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            val t = act.now
            when {
                // 0. Umbra's eclipse lets go ("The light returns."), and a small ship comes out of the light
                t < SUNS -> { val u = t / SUNS; val e = 1f - ease((t - 2.0f) / 2.6f)
                    cam(0.2f - 0.4f * u, 0.05f, 6.4f - 1.5f * ease(u), 0f, 0.1f, 0f, 42f); starsDraw(); sunAt(5, 0f, 0.15f, 0f, 1.25f, t, e)
                    val ring = (1f - kotlin.math.abs(t - 2.7f) / 1.3f).coerceIn(0f, 1f); glow(1.0f, 0.95f, 0.3f, 2.6f, WHITE, ring * ring); glow(1.0f, 0.95f, 0.3f, 5f, GOLD, ring * 0.5f, 1f, 0.12f)
                    glow(0f, 0.15f, -0.5f, 5f, GOLD, 0.35f * (1f - e))
                    val s = ease((t - 4.0f) / 3f); if (s > 0f) racer(0, 0f, -0.35f - 0.2f * s, 1.2f + 2.6f * s, 4f + 6f * s, 90f - 180f, 0f, 0f, 0.25f + 0.75f * s) }
                // 1. the six Suns, one a bar
                t < FLY -> { val u = (t - SUNS) / (FLY - SUNS); val i = ((t - SUNS) / STEP).toInt(); val pan = sx(minOf(i, 5)) * (1f - ease((t - BAND + 0.3f) / BAR))
                    camX += (pan * 0.55f - camX) * 0.07f
                    cam(camX, 0.2f, 2.5f + 3.5f * ease((t - BAND + 0.3f) / (BAR * 1.2f)) - 0.12f * kick(t), camX * 1.1f, 0.6f, -13f, 46f - 0.6f * u); starsDraw()
                    for (k in 0 until 6) { val on = t - sun(k); if (on < 0f) continue
                        sunAt(k, sx(k), sy(k), -14f, 0.95f * (1f + 0.05f * kick(t)), t, 1f - ease(on / 0.25f)); glow(sx(k), sy(k), -13.5f, 4.5f, Cosmos.SUNS[k].color, 1.4f * (1f - on / 0.7f).coerceIn(0f, 1f)) }
                    works(t, SUNS, FLY) }
                // 2. the formation: the player in front, the five behind, the stars rushing by; one roll together
                t < SALUTE -> { val u = (t - FLY) / (SALUTE - FLY); val a = -0.75f + 2.1f * ease(u); val d = 4.3f - 0.7f * sin(u * PI.toFloat())
                    cam(0.4f + sin(a) * d, 0.5f + 0.9f * u, cos(a) * d, -0.45f, 0f, 0f, 46f); starsDraw()
                    // the Suns pass behind them all the way round: always some of them in sight
                    for (k in 0 until 6) { val b = a + PI.toFloat() + (k - 2.5f) * 0.30f; sunAt(k, sin(b) * 34f, 4.6f - 0.4f * kotlin.math.abs(k - 2.5f) - 2f * u, cos(b) * 34f, 2.0f * (1f + 0.05f * kick(t)), t) }
                    rush(t * 70f, 2.4f, FloatArray(3) { 0.6f }, 0.8f)
                    val roll = 360f * ease((t - bar(6f)) / (BAR * 1.5f)); val bob = 0.05f
                    for (k in 5 downTo 1) { val row = (k + 1) / 2; val side = if (k % 2 == 0) 1f else -1f; val mid = k == 5
                        racer(k, if (mid) -2.3f else -0.95f * row - 0.1f, bob * sin(t * 3f + k), if (mid) 0f else side * 0.95f * row, 13f, 0f, 0f, -roll * side + 4f * sin(t * 2f + k), 1f, 1f + 0.4f * kick(t)) }
                    racer(0, 0.45f, bob * sin(t * 2.6f), 0f, 16f, 0f, 0f, roll, 1.1f, 1.2f + 0.6f * kick(t)) }
                // 3. every rival salutes: the face, the wings dipping, the home Sun behind
                t < YOU -> { val i = ((t - SALUTE) / EACH).toInt().coerceIn(0, 4); val u = ((t - SALUTE) - i * EACH) / EACH; val s = if (i % 2 == 0) -1f else 1f; val c = colour(i + 1); val home = Gp.homeSun(pilot(i + 1))
                    cam(0.25f * s * (1f - u), 0.1f, 6.2f - 0.35f * u, 0f, 0f, 0f, 44f); starsDraw(); sunAt(home, -s * 5.2f, 1.9f, -9f, 1.7f, t)
                    rush(t * 40f, 1.6f, c, 0.35f)
                    val p = ease(u / 0.18f); glow(s * 2.0f, 0.15f, -1f, 3.4f, c, 0.5f); face(faceOf(i + 1), s * (2.0f + 1.6f * (1f - p)), 0.1f, 0f, 1.85f * (1f + 0.02f * kick(t)), c, p)
                    racer(i + 1, -s * (2.7f - 1.9f * u), 0.75f - 0.1f * u, 1.0f, 15f, if (s < 0) 180f else 0f, 8f, 26f * sin((u * 2.2f) * 2f * PI.toFloat()) * (1f - u * 0.4f), 1.1f) }
                // 4. you: the ship turning in the middle of the six Suns, your face in the light
                t < CROWN -> { val u = (t - YOU) / (CROWN - YOU)
                    cam(0f, 0.9f - 0.5f * u, 6.6f - 1.2f * ease(u), 0f, 0.35f, 0f, 44f); starsDraw()
                    // three on each side of you, swaying like a crown: none ever crosses the face
                    for (k in 0 until 6) { val b = (if (k < 3) -1f else 1f) * (0.75f + (k % 3) * 0.72f) + 0.10f * sin(t * 1.1f); sunAt(k, sin(b) * 4.7f, 0.75f + cos(b) * 1.65f, -3f, 0.42f * (1f + 0.08f * kick(t)), t) }
                    face(mine, 0f, 0.75f, -2.2f, 1.95f, GOLD, 0.85f * ease((t - YOU) / 0.5f)); glow(0f, -0.75f, 0f, 2.6f, GOLD, 0.8f + 0.4f * kick(t), 1f, 0.2f)
                    racer(0, 0f, -0.45f + 0.05f * sin(t * 2f), 1.2f, 21f, -40f + 190f * u, 6f, 0f, 1.15f) }
                // 5. the stands, the six Suns over them, everything the six peoples can throw at the sky
                else -> { val u = ((t - CROWN) / (act.length - CROWN)); val rise = ease((t - CROWN) / (HIT - CROWN))
                    cam(1.6f * sin(u * 2.4f), -0.4f + 1.0f * rise, 6.4f - 1.2f * ease(u) - 0.10f * kick(t), 0f, 0.7f, -4f, 50f); starsDraw()
                    for (k in 0 until 6) sunAt(k, (k - 2.5f) * 4.1f, 5.6f - 0.22f * (k - 2.5f) * (k - 2.5f), -19f, 1.15f * (1f + 0.06f * kick(t)), t)
                    works(t, CROWN, act.length); crowd(t, 0.30f, if (t < HIT) 0.15f + 0.6f * rise else 1.1f)
                    for (h in listOf(HIT, LAST)) if (t >= h) glow(0f, 0.6f, -5f, 9f, GOLD, 1.3f * (1f - (t - h) / 0.8f).coerceIn(0f, 1f))
                    glow(0f, -1.55f, -1f, 2.6f, GOLD, 0.9f + 0.4f * kick(t), 1f, 0.16f)
                    for (k in 1..5) { val b = (k - 3) * 0.55f; racer(k, sin(b) * 4.0f, -1.25f + 0.05f * sin(t * 2f + k), -0.6f - cos(b) * 1.2f, 17f, -90f - b * 40f, 0f, 14f * sin(t * 3.1f + k) * rise, 0.95f) }
                    racer(0, 0f, -2.6f + 1.75f * rise + 0.05f * sin(t * 2f), 0.6f, 22f, -60f + (t - CROWN) * 26f, 6f, 0f, 1.2f) }
            }
        }
        private var camX = -4.8f
    }
}
