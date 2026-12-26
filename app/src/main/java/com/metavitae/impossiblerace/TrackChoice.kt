package com.metavitae.impossiblerace

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import com.metavitae.impossiblerace.engine.Cosmos
import com.metavitae.impossiblerace.engine.Terrain
import com.metavitae.impossiblerace.engine.Track
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Which track to race and how big it is in the real world.
 * The track comes from a number (the same number always makes the same track); NEW TRACK picks a new number.
 * The size is the track's longest side in metres, from the slider (0.5 m to 20 m).
 */
object TrackChoice {
    const val MIN_M = 0.5f
    const val MAX_M = 60f   // founder, Nov 12: ships big enough for a kid's photo
    /** Tests always race the same track, so results can be compared between runs and phones. */
    const val TEST_SEED = 8L   // a loop, 1 ramp far from the start, an asteroid field (re-picked after the Moon pass changed the tracks)
    const val TEST_SIZE_M = 2f
    /** The test track with a Moon pass (step 3, a short loop lap). */
    const val MOON_TEST_SEED = 44L

    private fun p(c: Context) = c.getSharedPreferences("app", Context.MODE_PRIVATE)
    fun seed(c: Context): Long = p(c).getLong("seed", 0L).let { if (it != 0L) it else newSeed(c) }
    fun newSeed(c: Context): Long { val s = 1L + (System.nanoTime() and 0xFFFFF); p(c).edit().putLong("seed", s).apply(); return s }
    // ---- the Six Suns: which Sun is overhead, and which planet (its fixed track and twist), or a free track ----
    /** 0..5 */
    fun sunNo(c: Context): Int = p(c).getInt("sun", 0).coerceIn(0, 5)
    /** 0..4 = that planet of the Sun; -1 = a free track (from NEW TRACK) under the Sun, with only its signature force. */
    fun planetIdx(c: Context): Int = p(c).getInt("planetIdx", 0).coerceIn(-1, 4)
    fun setSun(c: Context, n: Int) = p(c).edit().putInt("sun", ((n % 6) + 6) % 6).apply()
    fun setPlanet(c: Context, i: Int) = p(c).edit().putInt("planetIdx", i.coerceIn(-1, 4)).apply()
    fun sun(c: Context): Cosmos.Sun = Cosmos.SUNS[sunNo(c)]
    fun planet(c: Context): Cosmos.Planet? = planetIdx(c).let { if (it < 0) null else sun(c).planets[it] }
    /** The number the race's track is made from: the planet's own, or the free track's. */
    /** Self-flying practice: move on to the next of the 30 worlds (planet 1..5, then the next Sun). */
    fun nextWorld(c: Context) { val i = planetIdx(c); if (i in 0..3) setPlanet(c, i + 1) else { setSun(c, sunNo(c) + 1); setPlanet(c, 0) } }
    fun raceSeed(c: Context): Long = planet(c)?.seed ?: seed(c)
    /** A fresh ground for a race (each race gets its own: the zones keep their timing in it). */
    fun terrain(c: Context, t: Track): Terrain = planet(c)?.let { Terrain.make(t, it) } ?: Terrain.make(t, sun(c))

    fun sizeM(c: Context): Float = p(c).getFloat("sizeM", 1.0f)
    fun setSizeM(c: Context, m: Float) = p(c).edit().putFloat("sizeM", m.coerceIn(MIN_M, MAX_M)).apply()

    /** Slider position 0..1 to metres, more room for the small sizes (log scale). */
    fun metres(pos: Float): Float = MIN_M * (MAX_M / MIN_M).pow(pos.coerceIn(0f, 1f))
    fun position(m: Float): Float = (ln(m / MIN_M) / ln(MAX_M / MIN_M)).coerceIn(0f, 1f)
    fun round(m: Float): Float = if (m < 3f) (m * 10).roundToInt() / 10f else if (m < 10f) (m * 2).roundToInt() / 2f else m.roundToInt().toFloat()
    fun label(m: Float): String = if (m < 10f) String.format(Locale.US, "%.1f m", m) else String.format(Locale.US, "%.0f m", m)
    fun where(m: Float): String = when {
        m < 1.6f -> tr("Table size")
        m < 4f -> tr("Room floor")
        m <= 8f -> tr("Big room or patio")
        else -> tr("Bigger than most rooms: outdoors")
    }

    /** How long the board is for its width (1.4 to 2.5): some tracks are long and thin, some nearly square. */
    fun sizeX(seed: Long): Float {
        // mix the number first: nearby numbers must give very different shapes (plain Random gave all ~2.1)
        var z = seed + -0x61c8864680b583ebL
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L; z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L; z = z xor (z ushr 31)
        return 1.4f + ((z ushr 40).toFloat() / (1L shl 24).toFloat()) * 1.1f
    }

    /** Height between floors: about 50 cm on big tracks (you look through them), the table look on small ones. */
    fun floorGap(seed: Long, sizeM: Float): Float {
        val widthM = sizeM / sizeX(seed)
        return (0.55f / widthM).coerceIn(0.06f, 0.11f)
    }

    private var cacheKey = ""; private var cache: Track? = null
    /** The track for a number and size (made once, then kept). */
    @Synchronized fun track(seed: Long, sizeM: Float, rules: Int = Track.RULES): Track {
        val gap = floorGap(seed, sizeM)
        val key = seed.toString() + "/" + String.format(Locale.US, "%.3f", gap) + "/" + rules
        cache?.let { if (key == cacheKey) return it }
        val t = Track.generate(seed, sizeX(seed), gap, rules)
        cache = t; cacheKey = key
        return t
    }

    /** "2.4 × 1.2 m, 3 floors, 2 ramps" */
    fun describe(t: Track, sizeM: Float): String {
        // the slider sets one screenful (today's board); a long lap's board is CANVAS times bigger each way
        val perUnit = sizeM / t.roomLength()
        val w = t.width * perUnit
        val ramps = t.segments.count { it.kind == Track.Kind.JUMP }
        val lapM = t.length() * perUnit
        return String.format(Locale.US, tr("%s × %s, %d floors, %s, lap %s"), label(t.sizeX * perUnit), label(w), t.floors(), if (ramps == 0) tr("no ramps") else if (ramps == 1) tr("1 ramp") else tr("{0} ramps", ramps),
            if (lapM < 10) String.format(Locale.US, "%.1f m", lapM) else String.format(Locale.US, "%.0f m", lapM)) +
            (if (t.segments.any { it.kind == Track.Kind.ORBIT }) tr(", a Moon pass") else "") + (if (t.closed) tr(", a loop (no portal)") else "") + (if (t.fieldS0 >= 0) tr(", asteroid field") else "")
    }
}

/** A small top-down picture of the track: each floor in its colour, ramps dotted, the start as a white bar. */
class TrackPreview(c: Context) : View(c) {
    var track: Track? = null; set(v) { field = v; invalidate() }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

    override fun onDraw(cv: Canvas) {
        val t = track ?: return
        val d = resources.displayMetrics.density
        val pad = 8 * d
        val sx = (width - 2 * pad) / t.sizeX; val sz = (height - 2 * pad) / t.width
        val k = minOf(sx, sz)
        val ox = (width - t.sizeX * k) / 2; val oz = (height - t.width * k) / 2
        // lower floors first, so the top floor reads on top
        for (f in 0 until t.floors()) {
            val c = Palette.floors[f]
            for (g in t.segments) {
                val jump = g.air()
                if (!jump && t.drawFloorAt((g.s0 + g.s1) / 2) != f) continue
                if (jump && f != t.floors() - 1) continue
                val path = Path(); var first = true
                for (p in t.points(g.s0, g.s1, 3)) { val x = ox + p[0] * k; val y = oz + p[2] * k; if (first) path.moveTo(x, y) else path.lineTo(x, y); first = false }
                if (jump) {
                    line.color = Palette.argb(floatArrayOf(1f, 1f, 1f), 0.8f); line.strokeWidth = 2 * d
                    line.pathEffect = android.graphics.DashPathEffect(floatArrayOf(3 * d, 4 * d), 0f)
                    cv.drawPath(path, line); line.pathEffect = null
                } else {
                    glow.color = Palette.argb(c, 0.25f); glow.strokeWidth = 7 * d; cv.drawPath(path, glow)
                    line.color = Palette.argb(c, 0.95f); line.strokeWidth = 2.2f * d; cv.drawPath(path, line)
                }
            }
        }
        // the start
        val p = t.pose(0.02f, 0f); val n = 0.06f * k
        line.color = android.graphics.Color.WHITE; line.strokeWidth = 3 * d
        val x = ox + p[0] * k; val y = oz + p[2] * k
        cv.drawLine(x - kotlin.math.sin(p[3]) * n, y + kotlin.math.cos(p[3]) * n, x + kotlin.math.sin(p[3]) * n, y - kotlin.math.cos(p[3]) * n, line)
    }
}
