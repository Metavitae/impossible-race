package com.metavitae.impossiblerace

import android.graphics.Color
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import com.metavitae.impossiblerace.engine.Cosmos
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * THE TWO ROADS (after the celebration and the credits). It was a table and a window onto nothing; the founder, Dec 22: "Not one
 * image showing what we're mentioning", and the music and tone "more somber and menacing". Now every line has its picture.
 * No choice and no buttons (Nov 23); the narrator's words are unchanged; it ends on ADMIRALTY OF THE STARS.
 */
class RoadsActivity : EndFilm() {
    override val narration = "after"; override val voiceAt = 4f
    override val score = "film/roads_score.ogg"; override val scoreAt = 0f
    override val length get() = (cues.lastOrNull()?.second ?: 61f) + 6.6f
    override val duckTo = 0.62f
    /** When each picture starts: just before the line that names it. */
    val cuts by lazy { FloatArray(LINES.size) { i -> if (LINES[i] < 0) 0f else (cues.getOrNull(LINES[i])?.first ?: (4f + i * 5f)) - 0.35f } }
    private lateinit var title: TextView
    override fun stage(): GLSurfaceView.Renderer = Roads(this)
    override fun dress() { title = words(29f, Color.rgb(90, 160, 255), 0.2f).apply { text = tr("ADMIRALTY OF THE STARS") }; root.addView(title, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER)) }
    override fun tick(t: Float) { val a = (cues.lastOrNull()?.second ?: 61f) + 0.5f; title.alpha = ((t - a) / 2.2f).coerceIn(0f, 1f) * ((length - t) / 1.4f).coerceIn(0f, 1f); title.scaleX = 1f + 0.012f * (t - a).coerceAtLeast(0f); title.scaleY = title.scaleX; title.translationY = 0.16f * root.height }
    override fun black(t: Float): Float { var d = maxOf(1f - t / 2.5f, (t - (length - 1.6f)) / 1.4f); for (c in cuts) if (c > 0f) d = maxOf(d, 1f - kotlin.math.abs(t - c) / 0.30f); return d }
    override fun next() { }
    companion object { /** The line each picture belongs to. */ val LINES = intArrayOf(-1, 2, 4, 5, 7, 9, 10, 12, 14, 15, 16, 18) }

    private class Roads(val act: RoadsActivity) : EndSpace(act), GLSurfaceView.Renderer {
        override fun onSurfaceCreated(g: GL10?, c: EGLConfig?) = initStage()
        override fun onSurfaceChanged(g: GL10?, w: Int, h: Int) { GLES20.glViewport(0, 0, w, h); aspect = w / h.toFloat().coerceAtLeast(1f) }
        override fun onDrawFrame(g: GL10?) { act.pictured()
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            val t = act.now; val cuts = act.cuts; var i = 0; for (k in cuts.indices) if (t >= cuts[k]) i = k
            val a = cuts[i]; val b = if (i + 1 < cuts.size) cuts[i + 1] else act.length; val u = ((t - a) / (b - a)).coerceIn(0f, 1f); val s = t - a
            when (i) {
                // "Not everything ended with the wars. At the edge of the dark..." : the six Suns fall away behind us, small, and the dark takes the frame
                0 -> { cam(0f, 0.6f + 0.8f * u, 4f + 26f * ease(u), 6f * ease(u), 0.4f, 0f, 44f); starsDraw()
                    for (k in 0 until 6) sunAt(k, (k - 2.5f) * 2.6f, 0.5f * sin(k * 2.1f), -10f - 2f * (k % 3), 0.7f, t)
                    glow(16f, -2f, -4f, 14f, floatArrayOf(0.10f, 0.05f, 0.14f), 0.9f * u); glow(22f, 1f, -8f, 16f, floatArrayOf(0.12f, 0.03f, 0.05f), 0.8f * u) }
                // "never only a race... find their best pilots": six faces in the dark, looked over one by one; one stays lit: yours
                1 -> { cam(0f, 0f, 7.2f - 0.6f * u, 0f, 0f, 0f, 42f); starsDraw()
                    val who = arrayOf(faceOf(1), faceOf(2), faceOf(3), mine, faceOf(4), faceOf(5)); val scan = u * 8.5f
                    for (k in 0 until 6) { val x = (k - 2.5f) * 1.62f; val me = k == 3; val passing = (1f - kotlin.math.abs(scan - k)).coerceIn(0f, 1f); val end = ease((u - 0.72f) / 0.12f)
                        face(who[k], x * (if (me) 1f - 0.5f * end else 1f), 0.15f, if (me) end * 0.8f else 0f, 0.92f + if (me) 0.35f * end else 0f, if (me) GOLD else COLD, if (me) maxOf(0.22f + 0.7f * passing, end) else (0.22f + 0.7f * passing) * (1f - 0.8f * end)) }
                    sheet((scan - 2.5f) * 1.62f, 0.15f, 0.2f, 0.035f, 1.7f, COLD, 0.9f * (1f - ease((u - 0.68f) / 0.08f)), 0.9f, 0.4f) }
                // "Two roads lie ahead": one gold and lit, one cold and dark, and a ship where they part
                2 -> { cam(0f, 1.7f, 6.4f - 1.0f * u, 0f, -0.1f, -4f, 48f); starsDraw(); sunAt(0, -11f, 2.6f, -24f, 2.6f, t)
                    val grow = ease(u / 0.6f)
                    for (k in 0 until 26) { val q = k / 26f; if (q > grow) break; val z = 2.5f - 20f * q; val x = 6.5f * q * q
                        glow(-x, -1.1f + 0.7f * q, z, 0.62f - 0.3f * q, GOLD, 0.75f, 1.2f, 0.4f); glow(x, -1.1f + 0.2f * q, z, 0.62f - 0.3f * q, COLD, 0.55f, 1.2f, 0.4f) }
                    sheet(7.6f, 0.4f, -19f, 0.55f, 1.7f, COLD, 0.8f * grow, 0.4f, 0.1f)
                    racer(0, 0f, -0.35f, 2.0f - 0.8f * u, 10f, 90f, 0f, 0f, 0.8f) }
                // "One stays in the light. The six peoples will cheer your name": the stands, the Suns, your ship over them
                3 -> { cam(-3.0f + 5f * u, 0.4f + 0.5f * u, 5.6f, 0.3f, 0.6f, -4f, 50f); starsDraw()
                    for (k in 0 until 6) sunAt(k, (k - 2.5f) * 4.1f, 5.2f - 0.2f * (k - 2.5f) * (k - 2.5f), -19f, 1.1f, t)
                    for (k in 0 until 12) firework(-7f + (k * 5.3f) % 14f, 2f + (k * 1.7f) % 3f, -12f, 2f, (s - k * 0.42f) / 1.5f, Cosmos.SUNS[k % 6].color)
                    crowd(t, 0.26f, 0.9f); racer(0, -4.2f + 8.4f * u, 0.5f + 0.5f * sin(u * PI.toFloat()), -0.5f, 15f, 0f, 4f, 20f * sin(s * 1.6f), 1.15f) }
                // "Far from the cheering, small lights are beginning to move. Each one a ship.": the stands shrink to a glow; in the dark, lights wake; one passes, close
                4 -> { cam(0f, 0.3f, 6f, 0.6f, 0.2f, 0f, 44f); starsDraw(); glow(-7f, -3.2f, -8f, 5f * (1f - 0.5f * u), GOLD, 0.6f * (1f - u))
                    val r = java.util.Random(77); for (k in 0 until 34) { val x = -9f + r.nextFloat() * 18f; val y = -1.6f + r.nextFloat() * 5f; val z = -16f - r.nextFloat() * 12f; val w = r.nextFloat() * 0.45f; val on = ease((u - w) / 0.1f)
                        glow(x - 2.6f * (u - w).coerceAtLeast(0f), y, z, 0.42f, COLD, on * 0.9f); glow(x - 2.6f * (u - w).coerceAtLeast(0f), y, z, 0.13f, WHITE, on) }
                    val c = ease((u - 0.66f) / 0.34f); if (c > 0f) hull(cruiser, 9f - 10f * c, 0.4f, -1.5f, 2.4f, 180f, COLD, 12f) }
                // "Each one a sphere on a screen the six peoples never see."
                5 -> { cam(0f, 2.2f, 5.6f - 0.5f * u, 0f, 0f, 0f, 44f); screen(t, 1f, 14, 0) }
                // "The door stays open. The other goes through the door.": a door in the dark, light through the gap, your ship in front of it, small
                6 -> { cam(0f, 0.1f, 8f - 5.2f * u * u, 0f, 0.35f, 0f, 44f); starsDraw(); val w = 0.10f + 0.85f * ease((u - 0.25f) / 0.6f)
                    glow(0f, 0.6f, -0.4f, 4.5f, COLD, 0.25f + 0.4f * u); sheet(0f, 0.6f, 0f, w, 1.9f, floatArrayOf(0.75f, 0.9f, 1f), 1.1f, 0.12f, 0.03f)
                    for (q in floatArrayOf(-1f, 1f)) sheet(q * 1.12f, 0.6f, 0.02f, 0.02f, 2.0f, COLD, 0.5f, 0.5f, 0.05f); sheet(0f, 2.62f, 0.02f, 1.14f, 0.02f, COLD, 0.5f, 0.05f, 0.5f)
                    sheet(0f, -1.3f, 2.2f, w * 1.5f, 2.2f, COLD, 0.35f, 0.5f, 0.9f, 90f); racer(0, 0f, -0.72f, 2.6f - 2.3f * u, 6f, 90f, 0f, 0f, 0.35f, 0.8f) }
                // "The Federation has a place for you. Out there the fleets are already moving.": rank after rank of warships over a dark world
                7 -> { cam(-1.5f + 3f * u, 1.7f - 0.7f * u, 8.5f, 0f, 0.2f, -6f, 48f); starsDraw(); sky.lightFrom(30f, 14f, -40f); planetAt(5, 1, -5f, -13f, -22f, 11.5f, t)
                    for (row in 5 downTo 0) for (k in -3..3) hull(cruiser, k * 3.7f + (row % 2) * 1.8f - 6f + s * 0.75f, 0.2f + 0.42f * row + 0.1f * sin(k * 3f + row), -3f - 4.2f * row, 1.35f, 0f, COLD, 6f)
                    for (row in 5 downTo 0) for (k in -3..3) glow(k * 3.7f + (row % 2) * 1.8f - 6f + s * 0.75f - 1.3f, 0.2f + 0.42f * row + 0.1f * sin(k * 3f + row), -3f - 4.2f * row, 0.55f, COLD, 0.8f)
                    racer(0, -2.2f + 1.2f * u, -0.9f, 3.0f, 9f, 0f, 0f, 0f, 0.6f) }
                // "You will not see them.": their lights go out, one rank after another. Only stars, and the gaps in them
                8 -> { cam(1.5f, 1.0f, 8.5f, 0f, 0.2f, -6f, 48f); starsDraw(); for (row in 5 downTo 0) { val on = 1f - ease((s - 0.35f - (5 - row) * 0.22f) / 0.2f); for (k in -3..3) { val x = k * 3.7f + (row % 2) * 1.8f - 3.2f + s * 0.75f; hull(cruiser, x, 0.2f + 0.42f * row, -3f - 4.2f * row, 1.35f, 0f, FloatArray(3) { COLD[it] * on }, 6f); glow(x - 1.3f, 0.2f + 0.42f * row, -3f - 4.2f * row, 0.55f, COLD, 0.8f * on) } } }
                // "only spheres of light on a screen, and you will learn to read them": the screen wakes; among the blue, red
                9 -> { val th = 0.5f * u; cam(sin(th) * 5.2f, 2.0f - 0.7f * u, cos(th) * 5.2f, 0f, 0.1f, 0f, 46f); screen(t, 1f, 12, (9 * ease((u - 0.45f) / 0.5f)).toInt()) }
                // "The enemy is not one of ours. It is bigger than any race.": it comes between us and the stars. The fleet is dust in front of it
                10 -> { cam(0f, -0.5f + 0.5f * u, 9f, 0f, 0.4f, 0f, 48f); starsDraw(); glow(2f, 1f, -40f, 26f, BLOOD, 0.20f + 0.16f * u, 1.5f, 0.7f)
                    // it comes nearer and nearer, until the frame cannot hold it
                    val x = 19f - 15f * ease(u); val near = -17f + 8f * u; hull(giant, x, 1.0f, near, 13f + 3f * u, 178f + 8f * u, BLOOD, 10f * u, -0.4f, 0.35f, -0.85f)
                    val beat = 0.5f + 0.5f * sin(t * 2.2f); for (k in 0 until 7) glow(x - 8.5f + k * 2.3f, 1.0f + 0.5f * sin(k * 1.7f), near + 3.6f, 0.55f + 0.2f * (k % 3), BLOOD, (0.4f + 0.5f * beat) * ease(u * 2f - k * 0.1f))
                    for (k in 0 until 9) hull(cruiser, -5.5f + (k % 3) * 0.9f + 0.4f * u, -1.5f + 0.42f * k * 0.5f, -1.5f - k * 0.8f, 0.24f, 0f, COLD); racer(0, -2.7f + 0.3f * u, -1.0f, 2.2f, 3.2f, 0f, 0f, 0f, 0.7f) }
                // "The Admiralty of the Stars is waiting.": the fleet's lights gather round your ship, facing the red dark; the name
                else -> { val q = ease(u); cam(0f, 0.7f, 5.2f + 3.5f * q, 0f, 0.6f, -6f, 46f); starsDraw(); glow(0f, 1.6f, -40f, 26f, BLOOD, 0.22f * (0.7f + 0.3f * sin(t * 1.3f)), 1.8f, 0.5f)
                    for (k in 0 until 24) { val z = -4f - (k / 8) * 5f; val x = ((k % 8) - 3.5f) * 2.6f; val y = -1.0f + 0.5f * (k / 8) + 0.14f * kotlin.math.abs(k % 8 - 3.5f); val on = ease((s - 0.5f - k * 0.09f) / 0.6f); hull(cruiser, x, y, z, 1.0f, 90f, FloatArray(3) { COLD[it] * on * 0.8f }); glow(x, y, z + 0.95f, 0.5f, COLD, 0.8f * on) }
                    racer(0, 0f, -0.75f, 2.0f, 9f, 90f, 0f, 0f, 0.7f) }
            }
        }
        /** The Admiralty's screen: rings, a sweeping line, every ship a sphere of light on its stalk. */
        private fun screen(t: Float, a: Float, blue: Int, red: Int) {
            for (k in 1..5) ring(k * 0.75f, -0.5f, COLD, 0.40f * a); for (k in 0 until 12) { val q = k * PI.toFloat() / 6f; line(cos(q) * 0.75f, -0.5f, sin(q) * 0.75f, cos(q) * 3.75f, -0.5f, sin(q) * 3.75f, COLD, 0.14f * a) }
            val sw = t * 1.1f; for (k in 0 until 10) line(0f, -0.5f, 0f, cos(sw - k * 0.035f) * 3.75f, -0.5f, sin(sw - k * 0.035f) * 3.75f, COLD, (0.7f - 0.07f * k) * a)
            glow(0f, -0.5f, 0f, 0.35f, GOLD, a)
            for (k in 0 until blue + red) { val foe = k >= blue; val r = java.util.Random(k * 31L + 5); val d = (if (foe) 3.6f - (t * 0.10f) % 1.2f else 0.8f + 1.9f * r.nextFloat()); val q = (if (foe) 0.5f + r.nextFloat() * 1.5f else r.nextFloat() * 6.28f) + t * (if (foe) 0.02f else 0.06f)
                val x = cos(q) * d; val z = sin(q) * d; val y = -0.35f + r.nextFloat() * 1.3f; val seen = 0.55f + 0.45f * (1f - (((sw - q) % 6.2832f + 6.2832f) % 6.2832f) / 6.2832f); val c = if (foe) BLOOD else COLD
                line(x, -0.5f, z, x, y, z, c, 0.35f * a); glow(x, y, z, if (foe) 0.42f else 0.30f, c, seen * a); glow(x, y, z, 0.11f, WHITE, seen * a) }
        }
    }
}
