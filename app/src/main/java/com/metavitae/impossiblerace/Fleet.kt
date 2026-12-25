package com.metavitae.impossiblerace

import android.opengl.GLES20
import android.opengl.Matrix

/** The files of a ship, 0..5: "ship" (Daybreak) or "rival0".."rival4". */
fun shipKey(who: Int) = if (who <= 0) "ship" else "rival${who - 1}"

/** The six ships in their new bodies and paint, for everything outside the race: the opening, the podium, the Suns' and planets' films, the endings. k = -1 the player's, 0..4 the others'. */
class Fleet(private val ctx: android.content.Context) {
    private val toon = Toon(); private val body = arrayOfNulls<ShipBody>(6); private val tex = IntArray(6); private val em = FloatArray(4); private val o = FloatArray(4); private val w = FloatArray(4)
    /** Call with the screen's GL ready (again after it is lost). `only` = the ships this film needs. */
    fun init(only: Collection<Int> = (-1..4).toList()) {
        toon.init(); toon.inkCap = 1f
        for (k in only) { val i = k + 1; val key = if (k < 0) "ship" else "rival$k"
            try {
                val sz = ctx.assets.open("ships/$key.txt").use { it.readBytes().decodeToString() }.trim().split(" ").map { it.toFloat() }
                body[i] = body[i] ?: ShipBody.read(ctx.assets.open("ships/$key.mesh").use { it.readBytes() }, sz[0], sz[1])
                val b = ctx.assets.open("ships/$key.webp").use { android.graphics.BitmapFactory.decodeStream(it) }
                val id = IntArray(1); GLES20.glGenTextures(1, id, 0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
                android.opengl.GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0); GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D); b.recycle(); tex[i] = id[0]
            } catch (e: Exception) { android.util.Log.w("SixSuns", "ship $key: $e") } }
    }
    /** lit 1 = full colour, 0 = black. Leaves depth testing off and blending on, as it found nothing. */
    fun draw(k: Int, model: FloatArray, view: FloatArray, vp: FloatArray, aspect: Float, lit: Float = 1f) {
        val b = body[k + 1] ?: return; toon.aspect = aspect; em[3] = 1f - lit.coerceIn(0f, 1f); toon.ship(b, tex[k + 1], model, view, vp, OFF, em)
    }
    /** Each engine's place in the world: x, y, z and its radius as drawn (scale = the model's own). */
    inline fun flames(k: Int, model: FloatArray, scale: Float, each: (Float, Float, Float, Float) -> Unit) { for (n in Nozzles.AT[if (k < 0) "ship" else "rival$k"]!!) { val p = at(model, n); each(p[0], p[1], p[2], n[3] * scale) } }
    fun at(model: FloatArray, n: FloatArray): FloatArray { w[0] = n[0] - 0.002f; w[1] = n[1]; w[2] = n[2]; w[3] = 1f; Matrix.multiplyMV(o, 0, model, 0, w, 0); return o }
    companion object {
        private val OFF = FloatArray(4)
    }
}
