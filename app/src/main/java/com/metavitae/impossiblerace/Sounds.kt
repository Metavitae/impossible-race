package com.metavitae.impossiblerace

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Every sound is made in code (no sample files, no licences). Signals are SOUND and COLOUR only:
 * Google warns vibration can disturb AR tracking, so this app never vibrates.
 */
class Sounds(ctx: Context) {
    private val pool = SoundPool.Builder().setMaxStreams(8)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    private val ids = HashMap<String, Int>()
    @Volatile var loaded = 0; private set
    private var engineStream = 0
    var on = true

    init {
        pool.setOnLoadCompleteListener { _, _, st -> if (st == 0) loaded++ }
        val dir = File(ctx.cacheDir, "sounds").apply { mkdirs() }
        fun make(name: String, secs: Float, f: (Float) -> Float) {
            val file = File(dir, "$name-v1.wav")
            if (!file.exists()) wav(file, secs, f)
            ids[name] = pool.load(file.path, 1)
        }
        val rnd = java.util.Random(3)
        fun tone(fr: Float, t: Float) = sin(2 * PI * fr * t).toFloat()
        make("engine", 1.0f) { t -> (0.5f * saw(110f * t) + 0.25f * saw(55.5f * t) + 0.1f * (rnd.nextFloat() - 0.5f)) * 0.45f }
        make("beep", 0.18f) { t -> tone(660f, t) * env(t, 0.18f) }
        make("go", 0.45f) { t -> (tone(990f, t) + 0.4f * tone(1980f, t)) * env(t, 0.45f) * 0.7f }
        make("pickup", 0.25f) { t -> tone(600f + 1600f * t, t) * env(t, 0.25f) }
        make("shot", 0.22f) { t -> tone(900f - 2600f * t, t) * env(t, 0.22f) }
        make("rocket", 0.5f) { t -> ((rnd.nextFloat() - 0.5f) * 1.4f + 0.5f * saw(80f + 300f * t)) * env(t, 0.5f) * 0.6f }
        make("hit", 0.35f) { t -> (tone(70f, t) + (rnd.nextFloat() - 0.5f) * exp(-t * 30f)) * env(t, 0.35f) }
        make("spin", 0.7f) { t -> tone(300f + 120f * sin(2 * PI * 9 * t).toFloat(), t) * env(t, 0.7f) * 0.7f }
        make("shield", 0.6f) { t -> (tone(1320f, t) + 0.5f * tone(1760f, t)) * exp(-t * 6f) * 0.6f }
        make("power", 0.4f) { t -> (tone(440f, t) + tone(554f, t) + tone(659f, t)) / 3f * env(t, 0.4f) * 1.4f }
        make("jump", 0.4f) { t -> tone(250f + 900f * t, t) * env(t, 0.4f) * 0.8f }
        make("portal", 0.6f) { t -> (tone(700f + 200f * sin(2 * PI * 13 * t).toFloat(), t) * 0.5f + tone(1400f, t) * 0.3f) * env(t, 0.6f) }
        make("lap", 0.5f) { t -> (if (t < 0.18f) tone(784f, t) else tone(1046f, t)) * env(t, 0.5f) * 0.8f }
        make("win", 1.0f) { t -> val n = floatArrayOf(523f, 659f, 784f, 1046f)[(t / 0.16f).toInt().coerceAtMost(3)]; tone(n, t) * env(t, 1.0f) * 0.8f }
        make("lose", 0.7f) { t -> tone(330f - 120f * t, t) * env(t, 0.7f) * 0.7f }
        make("fizzle", 0.4f) { t -> (rnd.nextFloat() - 0.5f) * exp(-t * 9f) * 0.8f }
    }

    private fun saw(x: Float) = 2f * (x - kotlin.math.floor(x)) - 1f
    private fun env(t: Float, len: Float) = (t / 0.01f).coerceAtMost(1f) * (1f - t / len).coerceAtLeast(0f)

    fun play(name: String, vol: Float = 0.8f, rate: Float = 1f) {
        if (!on) return
        val id = ids[name] ?: return
        pool.play(id, vol, vol, 1, 0, rate)
    }

    /** The engine hum follows the ship's speed (0..1). */
    fun engine(speed01: Float, running: Boolean) {
        val id = ids["engine"] ?: return
        if (!on || !running) { if (engineStream != 0) { pool.stop(engineStream); engineStream = 0 }; return }
        if (engineStream == 0) engineStream = pool.play(id, 0.25f, 0.25f, 0, -1, 0.6f)
        pool.setRate(engineStream, 0.6f + 1.3f * speed01.coerceIn(0f, 1f))
        pool.setVolume(engineStream, 0.12f + 0.2f * speed01, 0.12f + 0.2f * speed01)
    }

    fun release() { pool.release() }

    private fun wav(file: File, secs: Float, f: (Float) -> Float) {
        val rate = 22050; val n = (secs * rate).toInt()
        val bb = ByteBuffer.allocate(44 + n * 2).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray()); bb.putInt(36 + n * 2); bb.put("WAVE".toByteArray())
        bb.put("fmt ".toByteArray()); bb.putInt(16); bb.putShort(1); bb.putShort(1); bb.putInt(rate); bb.putInt(rate * 2); bb.putShort(2); bb.putShort(16)
        bb.put("data".toByteArray()); bb.putInt(n * 2)
        for (i in 0 until n) bb.putShort((f(i / rate.toFloat()).coerceIn(-1f, 1f) * 30000).toInt().toShort())
        FileOutputStream(file).use { it.write(bb.array()) }
    }
}
