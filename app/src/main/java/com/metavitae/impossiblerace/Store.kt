package com.metavitae.impossiblerace

import android.opengl.GLES20
import java.nio.FloatBuffer
import java.util.IdentityHashMap

/**
 * Shapes kept on the graphics chip (Dec 23: the new look sent every shape again for every picture and the 8T fell from 60 to 30 fps).
 * One per drawing surface; clear() when that surface is made again (its old stores died with it). For shapes that never change.
 */
class Store {
    private val ids = IdentityHashMap<FloatBuffer, Int>()
    fun clear() = ids.clear()
    /** Use this shape from the chip; it is sent there the first time. After drawing, call off(). */
    fun on(b: FloatBuffer) {
        val id = ids[b]
        if (id != null) { GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, id); return }
        val n = IntArray(1); GLES20.glGenBuffers(1, n, 0); GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, n[0])
        b.position(0); GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, b.capacity() * 4, b, GLES20.GL_STATIC_DRAW); ids[b] = n[0]
    }
    fun off() = GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
}
