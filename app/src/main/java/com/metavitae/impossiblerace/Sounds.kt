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
 * Every sound is made in code (no sample files, no licences). Vibration lives in Buzz
 * (SettingsActivity.kt), only for races on the screen: Google warns it can disturb AR tracking.
 */
class Sounds(private val ctx: Context) {
    private val pool = SoundPool.Builder().setMaxStreams(14)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    private val ids = HashMap<String, Int>()
    @Volatile var loaded = 0; private set
    private var engineStream = 0
    var on = true
    /** The player's volumes (Settings): one-shot effects, and the engine / whoosh loops. */
    var fxVol = 1f; var loopVol = 1f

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
        // whooshes: soft filtered noise, made to loop without a click (the end fades into the start)
        loopFile("whoosh", 2.0f, 900f, 0.9f)
        loopFile("rocketloop", 1.2f, 2600f, 0.8f)
        loopFile("meteorloop", 1.5f, 500f, 1.0f)
        make("beep", 0.18f) { t -> tone(660f, t) * env(t, 0.18f) }
        make("go", 0.45f) { t -> (tone(990f, t) + 0.4f * tone(1980f, t)) * env(t, 0.45f) * 0.7f }
        // the public's horns: five ships, each its own two notes, not quite together
        make("horns", 1.7f) { t -> var x = 0f; for (k in 0 until 5) { val at = 0.13f * k; val u = t - at; val on = u > 0f && u < 1.25f && (u % 0.46f) < (if (k % 2 == 0) 0.34f else 0.44f); if (on) { val fr = 262f * floatArrayOf(1f, 1.26f, 0.84f, 1.5f, 1.12f)[k]; val e = minOf(1f, (u % 0.46f) * 40f); x += (saw(fr * u) + saw(fr * 1.26f * u)) * 0.085f * e } }; x * minOf(1f, (1.7f - t) * 6f) }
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
        // feel pass: an engine hum that loops cleanly (whole-number frequencies over exactly 1 s), a tyre-ish skid hiss,
        // a lane-change swish and the Warp boom
        make("engine", 1.0f) { t -> val th = 0.75f + 0.25f * sin(2 * PI * 8 * t).toFloat()
            (0.55f * saw(55f * t) + 0.35f * tone(110f, t) + 0.18f * tone(165f, t) + 0.08f * saw(220f * t)) * th * 0.55f }
        loopFile("skidloop", 1.0f, 3800f, 0.7f)
        make("swish", 0.28f) { t -> (rnd.nextFloat() - 0.5f) * sin(PI * t / 0.28f).toFloat() * (0.6f + 0.4f * sin(2 * PI * (300f + 2500f * t) * t).toFloat()) * 0.9f }
        make("boom", 0.9f) { t -> (tone(48f - 18f * t, t) * 1.0f + (rnd.nextFloat() - 0.5f) * exp(-t * 14f) * 0.8f) * exp(-t * 3.2f) }
        make("gust", 0.7f) { t -> (rnd.nextFloat() - 0.5f) * sin(PI * t / 0.7f).toFloat() * (0.5f + 0.5f * sin(2 * PI * (120f + 400f * t) * t).toFloat()) * 1.2f }
        make("heat", 0.8f) { t -> (tone(55f + 30f * t, t) * 0.8f + (rnd.nextFloat() - 0.5f) * 0.9f * exp(-t * 4f)) * env(t, 0.8f) }
        make("sling", 0.5f) { t -> (tone(500f + 1800f * t * t, t) + 0.4f * tone(1000f + 3600f * t * t, t)) * env(t, 0.5f) * 0.6f }
        make("gloop", 0.35f) { t -> tone(180f - 120f * t + 40f * sin(2 * PI * 18 * t).toFloat(), t) * env(t, 0.35f) }
        make("chime", 0.6f) { t -> (tone(1568f, t) + 0.6f * tone(2349f, t) + 0.3f * tone(3136f, t)) * exp(-t * 5f) * 0.45f }
        make("eclipse", 1.6f) { t -> (tone(110f, t) + 0.6f * tone(165f, t) + 0.4f * tone(220f + 2f * t, t)) * env(t, 1.6f) * 0.55f }
        make("skid", 0.45f) { t -> (tone(1400f + 300f * sin(2 * PI * 31 * t).toFloat(), t) * 0.3f + (rnd.nextFloat() - 0.5f) * 0.5f) * env(t, 0.45f) }
    }

    private fun saw(x: Float) = 2f * (x - kotlin.math.floor(x)) - 1f
    private fun env(t: Float, len: Float) = (t / 0.01f).coerceAtMost(1f) * (1f - t / len).coerceAtLeast(0f)

    fun play(name: String, vol: Float = 0.8f, rate: Float = 1f) {
        if (!on) return
        val id = ids[name] ?: return
        val v = (vol * fxVol).coerceIn(0f, 1f); if (v <= 0.001f) return
        pool.play(id, v, v, 1, 0, rate)
    }

    private val loops = HashMap<String, Int>()

    /** Start or update a looping sound: volume 0..1, pan -1 (left) .. +1 (right), rate 0.5..2 (Doppler and speed). */
    @Synchronized fun loop(key: String, name: String, volIn: Float, pan: Float, rate: Float) {
        val id = ids[name] ?: return
        val vol = volIn * loopVol
        if (!on) { stopLoop(key); return }
        val l = (vol * (1f - pan.coerceIn(-1f, 1f)) / 2f * 1.4f).coerceIn(0f, 1f); val r = (vol * (1f + pan.coerceIn(-1f, 1f)) / 2f * 1.4f).coerceIn(0f, 1f)
        var st = loops[key] ?: 0
        if (st == 0) { st = pool.play(id, l, r, 0, -1, rate.coerceIn(0.5f, 2f)); loops[key] = st }
        else { pool.setVolume(st, l, r); pool.setRate(st, rate.coerceIn(0.5f, 2f)) }
    }
    @Synchronized fun stopLoop(key: String) { loops.remove(key)?.let { pool.stop(it) } }
    /** Stop every loop whose key is not in `keep`. */
    @Synchronized fun keepOnly(keep: Set<String>) { for (k in loops.keys.toList()) if (k !in keep) stopLoop(k) }

    private fun loopFile(name: String, secs: Float, cutoff: Float, gain: Float) {
        val file = File(File(ctx.cacheDir, "sounds").apply { mkdirs() }, "$name-v2.wav")
        if (!file.exists()) {
            val rate = 22050; val n = (secs * rate).toInt(); val fade = (0.25f * rate).toInt()
            val rnd = java.util.Random(name.hashCode().toLong())
            val raw = FloatArray(n + fade)
            var lp = 0f; var lp2 = 0f
            for (i in raw.indices) {
                // cutoff drifts slowly so the whoosh breathes
                val c = cutoff * (0.75f + 0.25f * sin(2 * PI * i / rate * 0.7).toFloat())
                val k = (2 * PI * c / rate).toFloat().coerceAtMost(0.9f)
                lp += k * ((rnd.nextFloat() * 2 - 1) - lp); lp2 += k * (lp - lp2)
                raw[i] = lp2
            }
            var peak = 1e-6f; for (x in raw) peak = maxOf(peak, kotlin.math.abs(x))
            wav(file, secs) { t -> val i = (t * rate).toInt().coerceIn(0, n - 1)
                val v = if (i < fade) { val w = i / fade.toFloat(); raw[i] * w + raw[n + i] * (1 - w) } else raw[i]
                v / peak * gain * 0.8f }
        }
        ids[name] = pool.load(file.path, 1)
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
