package com.metavitae.impossiblerace

import android.content.Context
import android.graphics.BitmapFactory
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import com.metavitae.impossiblerace.engine.Cosmos
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/** The home screen's Sun card: the chosen Sun, alive (its own size, shape and moving skin: SunPainter). */
class SunCardView(c: Context) : GLSurfaceView(c) {
    @Volatile var kind = 0
    private val painter = SunPainter()
    private val P = FloatArray(16)
    private var tex = 0; private var t0 = 0L; private var aspect = 2f
    init {
        setEGLContextClientVersion(2)
        setRenderer(object : Renderer {
            override fun onSurfaceCreated(g: GL10?, cfg: EGLConfig?) {
                GLES20.glClearColor(0.012f, 0.014f, 0.035f, 1f)
                painter.init()
                val bm = c.assets.open(Cosmos.SUNS[0].texture()).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 2 }) }
                val id = IntArray(1); GLES20.glGenTextures(1, id, 0); tex = id[0]
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
                if (bm != null) { GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bm, 0); bm.recycle() }
                t0 = System.nanoTime()
            }
            override fun onSurfaceChanged(g: GL10?, w: Int, h: Int) {
                GLES20.glViewport(0, 0, w, h); aspect = w / h.toFloat()
                Matrix.perspectiveM(P, 0, 40f, aspect, 0.1f, 20f)
            }
            override fun onDrawFrame(g: GL10?) {
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glEnable(GLES20.GL_BLEND)
                val k = kind.coerceIn(0, 5); val t = (System.nanoTime() - t0) / 1e9f
                // fit every Sun in the card: the reference size is chosen so the biggest look still fits
                val visH = 3f * 0.364f   // half the height seen at distance 3 (fov 40)
                val r = 0.36f * visH
                painter.draw(P, 0f, 0f, -3f, r, k, Cosmos.SUNS[k].color, t, 0f, 1f, tex)
                try { Thread.sleep(12) } catch (_: InterruptedException) {}
            }
        })
    }
}
