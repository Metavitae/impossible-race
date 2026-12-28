package com.metavitae.impossiblerace

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import com.metavitae.impossiblerace.engine.Track
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The public (founder, Dec 26: "a drive-through cinema, parked ships all over"): rows of ships parked in space beside the finish straight,
 * small groups round the rest of the track, and a giant floating screen after the line. They bob, and flash their lights when it gets
 * exciting. Since Dec 27 they are the founder's five ships: the few near ones drawn fine, one by one; the far ones, simpler, in a few big pieces. GL thread only (but `say` and `cheer` from anywhere).
 */
class DriveIn(private val track: Track, private val ctx: android.content.Context) {
    /** 1 = a race, 2 = the last race of the Grand Prix: twice the public. Set before the first picture. */
    @Volatile var power = 1f
    @Volatile private var cheerUp = 0f; @Volatile private var cheerFor = 0f
    /** The public goes wild, 0..1, for so many seconds. */
    fun cheer(k: Float, secs: Float) { cheerUp = k; cheerFor = secs }
    private class Words(val big: String, val small: String, val c: Int)
    @Volatile private var words: Words? = null; private var shown: Words? = null
    /** What the giant screen says. */
    fun say(big: String, small: String, c: FloatArray) { words = Words(big, small, Color.rgb((c[0] * 255).toInt().coerceIn(0, 255), (c[1] * 255).toInt().coerceIn(0, 255), (c[2] * 255).toInt().coerceIn(0, 255))) }

    private var built = false; private var builtFor = 1f; private var ships: ByteBuffer? = null; private val parked = ArrayList<Parked>(); private var from = IntArray(1); private var glassAt = 0; private var glassN = 0; private var lights: FloatBuffer? = null; private var lightN = 0
    private var shipVbo = 0; private var nearVbo = 0; private var nearProg = 0; private var lightVbo = 0; private var shipProg = 0; private var lightProg = 0; private var screenProg = 0; private var tex = 0
    private var screen: FloatBuffer? = null
    fun fresh() { built = false; shipVbo = 0; nearVbo = 0; nearProg = 0; lightVbo = 0; shipProg = 0; lightProg = 0; screenProg = 0; tex = 0; shown = null }

    /** near 0, far 1 of each of the five. */
    private val kinds: List<Kind> by lazy {
        val b = ByteBuffer.wrap(ctx.assets.open("spectators.bin").use { it.readBytes() }).order(ByteOrder.LITTLE_ENDIAN)
        List(10) { val n = b.int; val g = b.int; val l = b.int; val s = ByteArray(n * CORNER); b.get(s); val w = ByteArray(g * CORNER); b.get(w); Kind(s, w, FloatArray(l * 8) { b.float }) }
    }

    // ---------- where they park ----------
    private val road: List<FloatArray> by lazy { val l = ArrayList<FloatArray>(); var s = 0f; while (s < track.length()) { l.add(track.pose(s, 0f)); s += 0.06f }; l }
    /** Nothing in the way here: no road beside, over or under too near, no Moon. */
    private fun free(x: Float, y: Float, z: Float, side: Float, high: Float): Boolean {
        for (q in road) { val dx = q[0] - x; val dz = q[2] - z; if (dx * dx + dz * dz < side * side && abs(q[1] - y) < high) return false }
        for (g in track.segments) if (g.kind == Track.Kind.ORBIT) { val dx = g.mx - x; val dy = g.my - y; val dz = g.mz - z; val r = g.mr + Track.HALF_W + 0.10f; if (dx * dx + dy * dy + dz * dz < r * r) return false }
        return true
    }
    private fun build() {
        built = true; val r = java.util.Random(track.seed * 31 + 7); parked.clear(); val lv = ArrayList<Float>(); val taken = ArrayList<FloatArray>(); val sc = placeScreen()
        var before = -1
        fun park(s: Float, side: Float, row: Int, toScreen: Boolean) {
            val q = track.pose(track.wrap(s), 0f); val out = Track.HALF_W + 0.085f + row * 0.085f; val nx = -sin(q[3]) * side; val nz = cos(q[3]) * side
            val x = q[0] + nx * out; val z = q[2] + nz * out; val y = q[1] - 0.012f + row * 0.024f
            if (!free(x, y, z, Track.HALF_W + 0.055f, 0.13f)) return
            for (o in taken) { val dx = o[0] - x; val dz = o[2] - z; if (dx * dx + dz * dz < 0.0036f && abs(o[1] - y) < 0.05f) return }
            taken.add(floatArrayOf(x, y, z))
            // near the line they look at the screen; elsewhere at the road
            var fx = -nx; var fz = -nz; if (toScreen && sc != null) { fx = sc[0] - x; fz = sc[2] - z; val l = sqrt(fx * fx + fz * fz).coerceAtLeast(0.01f); fx = fx / l - nx * 0.5f; fz = fz / l - nz * 0.5f }
            val a = kotlin.math.atan2(fz, fx) + (r.nextFloat() - 0.5f) * 0.3f
            val big = 0.85f + r.nextFloat() * 0.35f; var kind = r.nextInt(5); if (kind == before) kind = (kind + 1 + r.nextInt(4)) % 5; before = kind   // never two alike side by side
            val one = Parked(x, y, z, 0.026f * big, cos(a), sin(a), r.nextFloat() * 0.99f, kind); parked.add(one); val li = kinds[kind * 2].lights
            for (i in li.indices step 8) { lv.add(x + (li[i] * one.ca - li[i + 2] * one.sa) * one.k); lv.add(y + li[i + 1] * one.k); lv.add(z + (li[i] * one.sa + li[i + 2] * one.ca) * one.k); lv.add(li[i + 3] * big); for (q in 4..6) lv.add(li[i + q]); lv.add(one.ph + li[i + 7]) }
        }
        val rows = if (power > 1f) 4 else 3
        for (side in floatArrayOf(-1f, 1f)) for (row in 0 until rows) { var s = -0.75f + row * 0.03f; while (s < 0.95f) { if (r.nextFloat() < 0.88f) park(s, side, row, true); s += 0.078f } }
        val groups = if (power > 1f) 26 else 14
        for (g in 0 until groups) { val s0 = 1.3f + (track.length() - 2.4f) * (g + 0.5f) / groups; val side = if (r.nextBoolean()) 1f else -1f; val n = 3 + r.nextInt(3)
            for (k in 0 until n * 2) park(s0 + (k % n) * 0.085f, side, k / n, false) }
        // the far ones, all together: every body, then every glass
        val o = ByteBuffer.allocateDirect(maxOf(CORNER, parked.sumOf { kinds[it.kind * 2 + 1].solid.size + kinds[it.kind * 2 + 1].glass.size })).order(ByteOrder.nativeOrder()); from = IntArray(parked.size + 1)
        for ((i, p) in parked.withIndex()) { from[i] = o.position() / CORNER; bake(o, kinds[p.kind * 2 + 1].solid, p) }
        glassAt = o.position() / CORNER; from[parked.size] = glassAt
        for (p in parked) bake(o, kinds[p.kind * 2 + 1].glass, p)
        glassN = o.position() / CORNER - glassAt; o.flip(); ships = o; lights = pack(lv); lightN = lv.size / 8
    }
    private fun pack(l: List<Float>): FloatBuffer { val b = ByteBuffer.allocateDirect(maxOf(4, l.size * 4)).order(ByteOrder.nativeOrder()).asFloatBuffer(); for (v in l) b.put(v); b.position(0); return b }

    /** One of the five spectator ships (founder's drawings; art/spectators/make.py): solid and glass corners of 20 bytes, and its lights (place, size, colour, 1 = a headlight). */
    private class Kind(val solid: ByteArray, val glass: ByteArray, val lights: FloatArray)
    /** A parked ship: where, its size, its heading, its own beat, which of the five. */
    private class Parked(val x: Float, val y: Float, val z: Float, val k: Float, val ca: Float, val sa: Float, val ph: Float, val kind: Int)
    /** Adds a ship to the pile of far ones, turned and placed. */
    private fun bake(o: ByteBuffer, src: ByteArray, s: Parked) {
        val b = ByteBuffer.wrap(src).order(ByteOrder.nativeOrder())
        while (b.remaining() >= CORNER) {
            val px = b.float; val py = b.float; val pz = b.float; val nx = b.get().toInt(); val ny = b.get(); val nz = b.get().toInt(); val g = b.get(); val c = b.int
            o.putFloat(s.x + (px * s.ca - pz * s.sa) * s.k); o.putFloat(s.y + py * s.k); o.putFloat(s.z + (px * s.sa + pz * s.ca) * s.k)
            o.put((nx * s.ca - nz * s.sa).toInt().coerceIn(-127, 127).toByte()); o.put(ny); o.put((nx * s.sa + nz * s.ca).toInt().coerceIn(-127, 127).toByte()); o.put(g)
            o.putInt(c); o.put(o.position() - 1, (s.ph * 255).toInt().toByte())   // the spare byte of the colour = its beat
        }
    }
    /** The screen: after the line, over the road, facing the ships that come; wherever it stands clear. Gives its middle. */
    private fun placeScreen(): FloatArray? {
        val q = track.pose(track.wrap(0.04f), 0f); val rx = cos(q[3]); val rz = sin(q[3]); var at: FloatArray? = null
        // over the road if it can; else beside it, else higher up
        search@ for (up in floatArrayOf(0.22f, 0.32f, 0.44f, 0.60f)) for (aside in floatArrayOf(0f, 0.55f, -0.55f, 0.80f, -0.80f)) for (d in floatArrayOf(0.70f, 0.85f, 0.55f, 1.05f)) {
            val x = q[0] + rx * d - rz * aside; val y = q[1] + up; val z = q[2] + rz * d + rx * aside
            if (road.none { val dx = it[0] - x; val dz = it[2] - z; dx * dx + dz * dz < 0.15f && abs(it[1] - y) < 0.155f }) { at = floatArrayOf(x, y, z); break@search } }
        val c = at ?: return null
        // it faces the line
        var fx = c[0] - q[0]; var fz = c[2] - q[2]; val l = sqrt(fx * fx + fz * fz); fx /= l; fz /= l
        val hw = 0.34f; val hh = hw * 0.4f; val sx = -fz * hw; val sz = fx * hw
        // seen by the ships that come: their left is the left of the words; the top leans over a little
        val v = floatArrayOf(c[0] - sx - fx * 0.03f, c[1] + hh, c[2] - sz - fz * 0.03f, 0f, 0f, c[0] - sx, c[1] - hh, c[2] - sz, 0f, 1f, c[0] + sx - fx * 0.03f, c[1] + hh, c[2] + sz - fz * 0.03f, 1f, 0f, c[0] + sx, c[1] - hh, c[2] + sz, 1f, 1f)
        screen = pack(v.toList()); return c
    }
    private fun paint(w: Words): Bitmap {
        val b = Bitmap.createBitmap(640, 256, Bitmap.Config.ARGB_8888); val k = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.argb(150, 8, 10, 30); k.drawRoundRect(6f, 6f, 634f, 250f, 26f, 26f, p); p.style = Paint.Style.STROKE; p.strokeWidth = 7f; p.color = w.c; k.drawRoundRect(8f, 8f, 632f, 248f, 26f, 26f, p); p.style = Paint.Style.FILL
        fun line(s: String, y: Float, most: Float, c: Int) { p.typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.ITALIC); p.textAlign = Paint.Align.CENTER; p.textSize = most; val l = p.measureText(s); if (l > 580f) p.textSize = most * 580f / l; p.color = c; k.drawText(s, 320f, y + p.textSize * 0.36f, p) }
        if (w.small.isEmpty()) line(w.big, 128f, 170f, w.c) else { line(w.big, 104f, 120f, w.c); line(w.small, 202f, 46f, Color.WHITE) }
        return b
    }

    // ---------- drawing ----------
    private var calm = 0.12f; private var lastT = -1f; private val mvp = FloatArray(16); private val port = IntArray(4)
    private val near = ArrayList<Int>(); private var seen = BooleanArray(0); private var tall = FloatArray(0); private val nearAt = IntArray(5)
    /** One near ship, fine: its body or its glass. */
    private fun one(s: Parked, glass: Boolean) {
        val k = kinds[s.kind * 2]; val body = k.solid.size / CORNER; val n = if (glass) k.glass.size / CORNER else body; if (n == 0) return
        GLES20.glUniform4f(GLES20.glGetUniformLocation(nearProg, "o"), s.x, s.y, s.z, s.k); GLES20.glUniform3f(GLES20.glGetUniformLocation(nearProg, "r"), s.ca, s.sa, s.ph)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, nearAt[s.kind] + (if (glass) body else 0), n)
    }
    fun draw(m: FloatArray, vp: FloatArray, t: Float, main: Boolean) {
        if (!built || builtFor != power) { builtFor = power; build(); shipProg = 0 }
        if (main) { val dt = if (lastT < 0f) 0f else (t - lastT).coerceIn(0f, 0.1f); lastT = t; if (cheerFor > 0f) cheerFor -= dt
            calm += ((if (cheerFor > 0f) cheerUp else 0.12f) - calm) * (1f - exp(-dt * 5f)) }
        if (shipProg == 0) { shipProg = Gl.program(SHIP_V, SHIP_F); lightProg = Gl.program(LIGHT_V, LIGHT_F); screenProg = Gl.program(SCREEN_V, SCREEN_F)
            nearProg = Gl.program(NEAR_V, SHIP_F)
            if (shipVbo != 0) GLES20.glDeleteBuffers(3, intArrayOf(shipVbo, lightVbo, nearVbo), 0)
            val id = IntArray(3); GLES20.glGenBuffers(3, id, 0); shipVbo = id[0]; lightVbo = id[1]; nearVbo = id[2]
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, shipVbo); ships?.let { GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, it.limit(), it, GLES20.GL_STATIC_DRAW) }; ships = null
            val fine = ByteBuffer.allocateDirect((0..4).sumOf { kinds[it * 2].solid.size + kinds[it * 2].glass.size }).order(ByteOrder.nativeOrder())
            for (k in 0..4) { nearAt[k] = fine.position() / CORNER; fine.put(kinds[k * 2].solid); fine.put(kinds[k * 2].glass) }; fine.flip()
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, nearVbo); GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, fine.limit(), fine, GLES20.GL_STATIC_DRAW)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, lightVbo); GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, lightN * 32, lights, GLES20.GL_STATIC_DRAW); GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0) }
        Matrix.multiplyMM(mvp, 0, vp, 0, m, 0)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_BLEND); GLES20.glDisable(GLES20.GL_CULL_FACE)
        fun at(p: Int, n: String) = GLES20.glGetAttribLocation(p, n)
        fun u(p: Int, n: String) = GLES20.glGetUniformLocation(p, n)
        fun corners(p: Int, on: Boolean) { val a = at(p, "p"); val n = at(p, "n"); val c = at(p, "c")
            if (on) { GLES20.glVertexAttribPointer(a, 3, GLES20.GL_FLOAT, false, CORNER, 0); GLES20.glVertexAttribPointer(n, 4, GLES20.GL_BYTE, true, CORNER, 12); GLES20.glVertexAttribPointer(c, 4, GLES20.GL_UNSIGNED_BYTE, true, CORNER, 16) }
            for (x in intArrayOf(a, n, c)) if (x >= 0) { if (on) GLES20.glEnableVertexAttribArray(x) else GLES20.glDisableVertexAttribArray(x) } }
        fun use(p: Int, vbo: Int, see: Float) { GLES20.glUseProgram(p); GLES20.glUniformMatrix4fv(u(p, "m"), 1, false, mvp, 0); GLES20.glUniform2f(u(p, "k"), t % 1000f, calm); GLES20.glUniform1f(u(p, "see"), see); GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo); corners(p, true) }
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, port, 0)
        val scale = sqrt(m[0] * m[0] + m[1] * m[1] + m[2] * m[2]); val focal = sqrt(vp[1] * vp[1] + vp[5] * vp[5] + vp[9] * vp[9])
        // who is in the picture, and who is near enough (over a tenth of its height) to be drawn fine: 12 at most, in the main picture only
        near.clear(); val wide = focal * port[3] / maxOf(1, port[2])
        if (seen.size < parked.size) { seen = BooleanArray(parked.size); tall = FloatArray(parked.size) }
        for ((i, s) in parked.withIndex()) {
            val w = mvp[3] * s.x + mvp[7] * s.y + mvp[11] * s.z + mvp[15]; val r = s.k * 1.4f * scale
            val cx = mvp[0] * s.x + mvp[4] * s.y + mvp[8] * s.z + mvp[12]; val cy = mvp[1] * s.x + mvp[5] * s.y + mvp[9] * s.z + mvp[13]
            seen[i] = w > -r && abs(cx) < w + r * (wide + 1f) && abs(cy) < w + r * (focal + 1f)
            tall[i] = if (w > 0f) s.k * focal * scale / w else 0f
            if (main && seen[i] && tall[i] > 0.10f) { near.add(i); if (near.size > 12) near.removeAt(near.indices.minByOrNull { tall[near[it]] } ?: 0) }
        }
        for (n in near) seen[n] = false
        if (parked.isNotEmpty()) {
            use(shipProg, shipVbo, 1f)
            var i = 0; while (i < parked.size) { if (!seen[i]) { i++; continue }; var j = i; while (j < parked.size && seen[j]) j++; GLES20.glDrawArrays(GLES20.GL_TRIANGLES, from[i], from[j] - from[i]); i = j }
            corners(shipProg, false)
            if (near.isNotEmpty()) { use(nearProg, nearVbo, 1f); for (n in near) one(parked[n], false); corners(nearProg, false) }
            // the glass, over all of them
            GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glDepthMask(false)
            if (glassN > 0) { use(shipProg, shipVbo, GLASSY); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, glassAt, glassN); corners(shipProg, false) }
            if (near.isNotEmpty()) { use(nearProg, nearVbo, GLASSY); for (n in near) one(parked[n], true); corners(nearProg, false) }
        }
        GLES20.glEnable(GLES20.GL_BLEND); GLES20.glDepthMask(false)
        if (lightN > 0) { GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE); GLES20.glUseProgram(lightProg); GLES20.glUniformMatrix4fv(u(lightProg, "m"), 1, false, mvp, 0); GLES20.glUniform4f(u(lightProg, "k"), t % 1000f, calm, focal * port[3] * 0.5f * scale, port[3] * 0.10f)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, lightVbo); val a = at(lightProg, "p"); val c = at(lightProg, "c")
            GLES20.glVertexAttribPointer(a, 4, GLES20.GL_FLOAT, false, 32, 0); GLES20.glVertexAttribPointer(c, 4, GLES20.GL_FLOAT, false, 32, 16)
            GLES20.glEnableVertexAttribArray(a); GLES20.glEnableVertexAttribArray(c); GLES20.glDrawArrays(GLES20.GL_POINTS, 0, lightN); GLES20.glDisableVertexAttribArray(a); GLES20.glDisableVertexAttribArray(c) }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        val sc = screen; val w = words
        if (sc != null && w != null) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            if (w !== shown) { if (tex == 0) { val id = IntArray(1); GLES20.glGenTextures(1, id, 0); tex = id[0] }; GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
                val b = paint(w); GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0); b.recycle(); shown = w } else GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glUseProgram(screenProg); GLES20.glUniformMatrix4fv(u(screenProg, "m"), 1, false, mvp, 0); GLES20.glUniform1i(u(screenProg, "s"), 0); GLES20.glUniform1f(u(screenProg, "t"), t % 100f)
            val a = at(screenProg, "p"); val c = at(screenProg, "q"); sc.position(0); GLES20.glVertexAttribPointer(a, 3, GLES20.GL_FLOAT, false, 20, sc); sc.position(3); GLES20.glVertexAttribPointer(c, 2, GLES20.GL_FLOAT, false, 20, sc)
            GLES20.glEnableVertexAttribArray(a); GLES20.glEnableVertexAttribArray(c); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4); GLES20.glDisableVertexAttribArray(a); GLES20.glDisableVertexAttribArray(c)
        }
        GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_DEPTH_TEST)
    }

    private companion object {
        /** Bytes of one corner: place 3 floats; direction 3 bytes, glow 1; colour 3 bytes, its beat 1. */
        const val CORNER = 20; const val GLASSY = 0.38f
        // bobbing on the spot, more when it gets exciting. c.w = each ship's own beat
        const val BOB = "float bob(float h){ return sin(k.x*(1.3+h)+h*40.0)*(0.0015+0.0030*k.y)+abs(sin(k.x*7.0+h*30.0))*0.010*max(0.0,k.y-0.4); }"
        // lit from above, never quite dark, and what glows (n.w) glows
        const val LIT = "vec3 lit(vec3 c, vec3 n, float g){ return mix(c*(0.40+0.58*abs(dot(n,vec3(0.30,0.85,0.43)))), c*1.1, step(0.5,g))*see; }"
        const val SHIP_V = "uniform mat4 m; uniform vec2 k; uniform float see; attribute vec3 p; attribute vec4 n; attribute vec4 c; varying vec4 v; $BOB $LIT void main(){ gl_Position=m*vec4(p.x,p.y+bob(c.w),p.z,1.0); v=vec4(lit(c.rgb,n.xyz,n.w),see); }"
        const val NEAR_V = "uniform mat4 m; uniform vec2 k; uniform float see; uniform vec4 o; uniform vec3 r; attribute vec3 p; attribute vec4 n; attribute vec4 c; varying vec4 v; $BOB $LIT void main(){ vec3 q=o.xyz+vec3(p.x*r.x-p.z*r.y,p.y,p.x*r.y+p.z*r.x)*o.w; gl_Position=m*vec4(q.x,q.y+bob(r.z),q.z,1.0); v=vec4(lit(c.rgb,vec3(n.x*r.x-n.z*r.y,n.y,n.x*r.y+n.z*r.x),n.w),see); }"
        const val SHIP_F = "precision mediump float; varying vec4 v; void main(){ gl_FragColor=v; }"
        // headlights (c.w over 1) flash in their own time when it gets exciting
        const val LIGHT_V = "uniform mat4 m; uniform vec4 k; attribute vec4 p; attribute vec4 c; varying vec3 v; $BOB void main(){ float head=step(1.0,c.w); float h=c.w-head; gl_Position=m*vec4(p.x,p.y+bob(h),p.z,1.0); float on=step(0.45,fract(k.x*(2.2+2.0*h)+h*17.0)); float a=mix(0.55,mix(0.40,0.12+0.78*on,smoothstep(0.25,0.7,k.y)),head); gl_PointSize=clamp(p.w*(1.0+0.35*head*on*smoothstep(0.25,0.7,k.y))*k.z/max(gl_Position.w,0.0001),1.5,k.w); v=c.rgb*a; }"
        const val LIGHT_F = "precision mediump float; varying vec3 v; void main(){ vec2 q=gl_PointCoord*2.0-1.0; float d=dot(q,q); if(d>1.0) discard; float g=1.0-d; gl_FragColor=vec4(v*g*g*g+vec3(0.22)*v.r*pow(g,12.0),1.0); }"
        const val SCREEN_V = "uniform mat4 m; attribute vec3 p; attribute vec2 q; varying vec2 v; void main(){ v=q; gl_Position=m*vec4(p,1.0); }"
        const val SCREEN_F = "precision mediump float; uniform sampler2D s; uniform float t; varying vec2 v; void main(){ vec2 q=v; if(!gl_FrontFacing) q.x=1.0-q.x; vec4 c=texture2D(s,q); float l=0.92+0.08*sin(q.y*180.0-t*6.0); gl_FragColor=vec4(c.rgb*l*1.1,c.a); }"
    }
}
