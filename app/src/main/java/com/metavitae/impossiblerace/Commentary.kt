package com.metavitae.impossiblerace

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import com.metavitae.impossiblerace.engine.Race
import org.json.JSONObject
import java.text.Normalizer
import kotlin.random.Random

/**
 * The venue (founder: Six Suns GP is played in bars and restaurants): its name and a few specials the commentators
 * mention now and then. Set on the hidden VENUE screen (hold the logo on the home screen).
 */
object Venue {
    private fun p(c: Context) = c.getSharedPreferences("venue", Context.MODE_PRIVATE)
    fun name(c: Context): String = p(c).getString("name", "") ?: ""
    fun specials(c: Context): List<String> = (p(c).getString("specials", "") ?: "").lines().map { it.trim() }.filter { it.isNotEmpty() }
    fun commentators(c: Context): Boolean = p(c).getBoolean("voices", true)
    fun save(c: Context, name: String, specials: String, voices: Boolean) =
        p(c).edit().putString("name", name.trim()).putString("specials", specials.trim()).putBoolean("voices", voices).apply()
}

/**
 * Two race commentators (founder, Nov 11): LYRA (a woman, quick and sharp) and DEX (a man, warm and dry).
 * Recorded voices since 0.60 (founder, Dec 23: "more expressive"): every sentence is a recording in assets/voices, one per
 * ship, place and step, made by narration/commentators. They name the SHIPS, never the pilots, so typed names don't matter.
 * They never talk over each other: one line at a time, a short pause between, the big moments first.
 * The venue's own specials are not spoken for now (they can't be recorded ahead; founder: no bar needs at the moment).
 */
class Commentary(private val ctx: Context) {
    enum class Who { LYRA, DEX }
    private class Variant(val who: Who, val parts: List<String>)
    private val bank = HashMap<String, List<Variant>>()
    private val clips = HashSet<String>()
    private var lastLine = ""
    val on = Settings.voicesOn(ctx)
    private val vol = Settings.voices(ctx)
    /** What the race screen shows as who is talking (for the diary). */
    var lastSaid = ""
    /** Each spoken line, for the race diary (so what was said is on record). */
    var onLine: ((String) -> Unit)? = null

    init {
        try {
            ctx.assets.list("voices")?.forEach { if (it.endsWith(".ogg")) clips.add(it.removeSuffix(".ogg")) }
            val j = JSONObject(ctx.assets.open("voices/bank.json").bufferedReader().readText())
            for (g in j.keys()) { val a = j.getJSONArray(g); bank[g] = (0 until a.length()).map { i -> val o = a.getJSONObject(i); val p = o.getJSONArray("p"); Variant(if (o.getString("w") == "L") Who.LYRA else Who.DEX, (0 until p.length()).map { p.getString(it) }) } }
        } catch (e: Exception) { android.util.Log.e("SixSuns", "commentators", e) }
    }
    /** What they have to work with (for the race diary). */
    fun voices(): String = "recorded, ${clips.size} sentences in ${bank.size} groups"

    /**
     * One voice at a time (founder, Nov 12: they "stumble into each other's words or interrupt"). Lines wait in a short
     * queue and are spoken only after the one before has FINISHED, with a breath between them: 0.5 s before a reply,
     * 1.1 s before a new line. An urgent line never cuts a sentence: it waits for it to end, jumps the queue and drops
     * the chatter behind it; an urgent line older than 4 s is stale and dropped. Chatter is skipped while anyone talks.
     */
    private class Line(val who: Who, val text: String, val files: List<String>, val urgent: Boolean, val reply: Boolean, val at: Long, val ramp: Boolean = false, val expires: Long = 0)
    private val queue = ArrayList<Line>()
    private var speaking = false
    /** Someone is speaking now (the race music steps back). */
    val talking: Boolean get() = speaking
    private var lastEnd = 0L
    private var player: MediaPlayer? = null
    private val ui = android.os.Handler(android.os.Looper.getMainLooper())
    private val pump = object : Runnable {
        override fun run() { next(); if (queue.isNotEmpty()) ui.postDelayed(this, 120) }
    }
    private fun enqueue(l: Line) {
        if (!on) return
        if (l.ramp) queue.removeAll { it.ramp }   // ramps close together: only the newest ramp word is worth saying
        if (l.urgent) { queue.removeAll { !it.urgent }; queue.add(queue.indexOfFirst { !it.urgent }.let { if (it < 0) queue.size else it }, l) }
        else if (l.reply) queue.add(l)
        else { if (speaking || queue.isNotEmpty() || System.currentTimeMillis() - lastEnd < 2500) return; queue.add(l) }
        ui.removeCallbacks(pump); ui.post(pump)
    }
    private fun next() {
        val now = System.currentTimeMillis()
        queue.removeAll { (it.urgent && now - it.at > 4000) || (it.expires > 0 && now > it.expires) }
        if (queue.isEmpty() || speaking) return
        val l = queue.first()
        if (now - lastEnd < (if (l.reply) 500 else 1100)) return
        queue.removeAt(0)
        if (l.text == lastLine) return
        lastLine = l.text; lastSaid = "${l.who.name}: ${l.text}"; onLine?.invoke(lastSaid)
        speaking = true; play(l.files, 0)
    }
    /** Plays the sentences of one line, one after the other, with a short breath between. */
    private fun play(files: List<String>, i: Int) {
        if (!speaking) return
        if (i >= files.size) { speaking = false; lastEnd = System.currentTimeMillis(); ui.removeCallbacks(pump); ui.post(pump); return }
        val m = MediaPlayer(); player = m
        fun over() { if (player !== m) return; player = null; m.release(); if (i + 1 < files.size) ui.postDelayed({ play(files, i + 1) }, 110) else play(files, files.size) }
        try {
            m.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            ctx.assets.openFd("voices/${files[i]}.ogg").use { m.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            m.setVolume(vol, vol); m.setOnCompletionListener { over() }; m.setOnErrorListener { _, _, _ -> over(); true }; m.setOnPreparedListener { it.start() }; m.prepareAsync()
        } catch (e: Exception) { android.util.Log.e("SixSuns", "voice ${files[i]}", e); over() }
    }

    /** The recording's name for a sentence: the same rule as narration/commentators/make_bank.py. */
    private fun file(who: Who, t: String) = (if (who == Who.LYRA) "l_" else "d_") + Normalizer.normalize(t.lowercase(java.util.Locale.ROOT), Normalizer.Form.NFD).replace(Regex("[^\\x00-\\x7f]"), "").replace(Regex("[^a-z0-9]+"), "_").trim('_')
    /** The lines of a group that can be said now: everything filled in, and every sentence recorded. */
    private fun ready(group: String, ship: String?, n: Int?, planet: String?): List<Triple<Who, String, List<String>>> = (bank[group] ?: emptyList()).mapNotNull { v ->
        val said = v.parts.map { it.replace("{s}", ship ?: "{s}").replace("{n}", n?.toString() ?: "{n}").replace("{pl}", planet ?: "{pl}") }
        val f = said.map { file(v.who, it) }
        if (said.any { '{' in it } || f.any { it !in clips }) null else Triple(v.who, said.joinToString(" "), f)
    }
    /** One line, sometimes with a ship's name shouted first, and sometimes the other one answers (after a breath). */
    private fun call(group: String, ship: String? = null, n: Int? = null, planet: String? = null, urgent: Boolean = false, reply: Float = 0.35f, shout: String? = null, mood: String = "excited", bad: Boolean = false) {
        if (!on) return
        val l = ready(group, ship, n, planet).filter { it.second != lastLine }.randomOrNull() ?: return
        val cry = if (shout != null && Random.nextFloat() < 0.35f) ready("shout_$mood", shout, null, null).firstOrNull { it.first == l.first } else null
        val before = queue.size
        enqueue(Line(l.first, listOfNotNull(cry?.second, l.second).joinToString(" "), (cry?.third ?: emptyList()) + l.third, urgent, false, System.currentTimeMillis()))
        if (queue.size > before && Random.nextFloat() < reply) {
            val a = ready("reply", null, null, null).filter { it.first != l.first && !(bad && it.second in CHEERFUL) }.randomOrNull() ?: return
            enqueue(Line(a.first, a.second, a.third, false, true, System.currentTimeMillis()))
        }
    }
    /** The ship a pilot flies (the race knows pilots by name). */
    private fun shipOf(r: Race, pilot: String?): String? = r.rivals.firstOrNull { it.name == pilot }?.let { Ships.name(it.ship + 1) }
    /** The ship this phone's player flies: the one no rival has. */
    private fun mine(r: Race): String { val taken = r.rivals.map { it.ship + 1 }.toSet(); return Ships.name(if (0 !in taken) 0 else (0..5).firstOrNull { it !in taken } ?: 0) }

    /** The lights go out. */
    fun start(r: Race, sun: String, planet: String) {
        if (r.rivals.isEmpty()) call("start_ghost", urgent = true, reply = 0f)
        else call(if (r.rivals.size == 5 && Random.nextFloat() < 0.75f && ready("start", null, null, planet).isNotEmpty()) "start" else "start_any", planet = planet, urgent = true, reply = 0.5f)
    }

    /** Every race event passes by here; most are left alone (the race is loud enough). */
    fun event(e: Race.Event, r: Race) {
        if (!on) return
        val me = mine(r)
        when (e.type) {
            "PASS" -> { val n = e.detail.toIntOrNull() ?: return
                if (n == 1) call("lead", urgent = true, shout = me) else call("up", ship = shipOf(r, r.neighbour(1)?.name), n = n) }
            "PASSED" -> call("down", ship = shipOf(r, r.neighbour(1)?.name), n = e.detail.toIntOrNull(), bad = true)
            "HIT_RIVAL" -> call("hit_them", ship = shipOf(r, e.detail))
            "HIT" -> call(when (e.detail) { "SLICK" -> "hit_oil"; "ICE" -> "hit_ice"; "GLUE" -> "hit_glue"; else -> "hit_rock" }, shout = me, mood = "worried", bad = true)
            "SPIN" -> call(if (e.detail == "corner") "too_fast" else "rocketed", urgent = true, shout = me, mood = "worried", bad = true)
            "RIVAL_OUT" -> call(if (e.detail.endsWith("|you")) "knocked_out" else "rival_down", ship = shipOf(r, e.detail.substringBefore('|')), urgent = true, bad = true)
            "OUT" -> call("you_out", urgent = true, reply = 0.6f, bad = true)
            "USE" -> if (e.detail == "WARP") call("warp", shout = me)
            "LAND" -> if (e.detail == "moon") call("moon", shout = me, mood = "amazed")
            "FALL" -> call("fall", shout = me, mood = "worried", bad = true)
            "LEAP" -> call("leap", reply = 0.4f, shout = me, mood = "amazed")
            "RIVAL_FINISH" -> if (r.finishTime < 0 && r.rivals.count { it.finished() } == 1) call("rival_wins", ship = shipOf(r, e.detail.substringBefore('|')), urgent = true, bad = true)
            "FINISH" -> { val p = e.detail.toIntOrNull() ?: 0
                call(when (p) { 1 -> "win"; 2, 3 -> "podium"; else -> "finished" }, n = p, urgent = true, reply = 0.7f, shout = if (p == 1) me else null, mood = "amazed") }
            "LAP" -> if (r.rivals.isNotEmpty() && r.finishTime < 0 && r.raceLaps - r.lapsDone == 1) call("last_lap", n = r.place(), urgent = true)
        }
    }

    /**
     * The speed a ramp or a Moon pass needs (founder): a warning when its sign appears, said by whoever is free first,
     * then a word when you get onto the right step. Moon passes are the dangerous ones: too slow falls into the Moon,
     * too fast floats away.
     */
    private var warnedOnStep = false
    private var lastRampNeed = 0; private var lastRampWarn = 0L
    /** A ramp word is only useful before the ramp: it is said within 1.8 s or never (founder, Nov 12: ramps too close made them talk over each other). */
    private fun rampLine(group: String, need: Int, urgent: Boolean) {
        val now = System.currentTimeMillis(); val l = ready(group, null, need, null).randomOrNull() ?: return
        enqueue(Line(l.first, l.second, l.third, urgent, false, now, ramp = true, expires = now + 1800))
    }
    fun warnRamp(need: Int, moon: Boolean, step: Int) {
        warnedOnStep = step == need
        val now = System.currentTimeMillis()
        // already on the right step: the green sign says it, no words (a Moon pass still gets its word: it is the dangerous one)
        if (!moon && step == need) return
        // the next ramp wants the same step as the one just called: the sign is enough
        if (!moon && need == lastRampNeed && now - lastRampWarn < 6000) return
        lastRampNeed = need; lastRampWarn = now
        rampLine(when { moon && step < need -> "moon_slow"; moon && step > need -> "moon_fast"; moon -> "moon_ok"; step < need -> "ramp_slow"; else -> "ramp_fast" }, need, urgent = true)
    }
    /** Called while the sign is up: when you reach the asked step, they say so once. */
    fun rampStep(need: Int, moon: Boolean, step: Int) {
        if (warnedOnStep || step != need) return
        warnedOnStep = true
        rampLine(if (moon) "moon_locked" else "ramp_locked", need, urgent = false)
    }

    /** PAUSE: say nothing more for now. */
    fun hush() { ui.removeCallbacksAndMessages(null); queue.clear(); speaking = false; player?.let { player = null; it.release() } }
    fun stop() = hush()

    private companion object { val CHEERFUL = setOf("Love it!", "Don't mind if I do.", "That's racing!", "Classic.") }
}
