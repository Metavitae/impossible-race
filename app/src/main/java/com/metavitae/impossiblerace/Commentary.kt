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
    /** Their recordings in the game's language (Spanish: narration/commentators/lines_es.txt). */
    private val dir = L.voices
    /**
     * The last race of a Grand Prix has recordings of its own, far more excited (founder, Dec 27: "more emotion into the commentators while the
     * final race"), and lines only heard there (groups "final_…", said before the usual ones). What is missing there is said in the usual voice.
     */
    private val finalDir = "${dir}_final"
    private val finalClips = HashSet<String>()
    private var inFinal = false
    private fun recorded(f: String) = f in clips || ((inFinal || climb() > 0f) && f in finalClips)   // some lines exist only excited (the finish line call)
    private fun path(f: String, hot: Boolean) = if (hot && f in finalClips) "$finalDir/$f.ogg" else "$dir/$f.ogg"
    /**
     * The voices climb to the line in EVERY race (founder, Dec 28, sample 1 "climbs"): from 40% of the last lap the usual lines are said in their
     * excited recordings (the Final's), and the pauses close up, 1.1 s down to 0.3 s at the line, as real race callers do.
     */
    private var race: Race? = null
    /** 0 until 40% of the last lap, 1 at the line and after it. */
    private fun climb(): Float { val r = race ?: return 0f; if (r.raceLaps <= 0 || r.rivals.isEmpty()) return 0f
        val left = r.raceLaps - r.progress() / r.track.length(); return ((0.6f - left) / 0.6f).coerceIn(0f, 1f) }
    private fun closing(from: Long, to: Long): Long = from - ((from - to) * climb()).toLong()
    private var lastLine = ""
    val on = Settings.voicesOn(ctx)
    private val vol = Settings.voices(ctx)
    /** What the race screen shows as who is talking (for the diary). */
    var lastSaid = ""
    /** Each spoken line, for the race diary (so what was said is on record). */
    var onLine: ((String) -> Unit)? = null

    init {
        try {
            ctx.assets.list(dir)?.forEach { if (it.endsWith(".ogg")) clips.add(it.removeSuffix(".ogg")) }
            ctx.assets.list(finalDir)?.forEach { if (it.endsWith(".ogg")) finalClips.add(it.removeSuffix(".ogg")) }
            val j = JSONObject(ctx.assets.open("$dir/bank.json").bufferedReader().readText())
            for (g in j.keys()) { val a = j.getJSONArray(g); bank[g] = (0 until a.length()).map { i -> val o = a.getJSONObject(i); val p = o.getJSONArray("p"); Variant(if (o.getString("w") == "L") Who.LYRA else Who.DEX, (0 until p.length()).map { p.getString(it) }) } }
        } catch (e: Exception) { android.util.Log.e("SixSuns", "commentators", e) }
    }
    /** What they have to work with (for the race diary). */
    fun voices(): String = "recorded ($dir), ${clips.size} sentences in ${bank.size} groups, ${finalClips.size} for the Final"

    /**
     * One voice at a time (founder, Nov 12: they "stumble into each other's words or interrupt"). Lines wait in a short
     * queue and are spoken only after the one before has FINISHED, with a breath between them: 0.5 s before a reply,
     * 1.1 s before a new line. An urgent line never cuts a sentence: it waits for it to end, jumps the queue and drops
     * the chatter behind it; an urgent line older than 4 s is stale and dropped. Chatter is skipped while anyone talks.
     */
    private class Line(val who: Who, val text: String, val files: List<String>, val urgent: Boolean, val reply: Boolean, val at: Long, val ramp: Boolean = false, val expires: Long = 0, val key: String = "", val hot: Boolean = false)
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
    private fun enqueue(line: Line) {
        if (!on) return
        val l = Line(line.who, line.text, line.files, line.urgent, line.reply, line.at, line.ramp, line.expires, line.key, inFinal || climb() > 0f)
        if (l.ramp) queue.removeAll { it.ramp }   // ramps close together: only the newest ramp word is worth saying
        if (l.urgent) { queue.removeAll { !it.urgent }; queue.add(queue.indexOfFirst { !it.urgent }.let { if (it < 0) queue.size else it }, l) }
        else if (l.reply) queue.add(l)
        else { if (speaking || queue.isNotEmpty() || System.currentTimeMillis() - lastEnd < closing(2500, 700)) return; queue.add(l) }
        ui.removeCallbacks(pump); ui.post(pump)
    }
    private fun next() {
        val now = System.currentTimeMillis()
        queue.removeAll { (it.urgent && now - it.at > 4000) || (it.expires > 0 && now > it.expires) }
        if (queue.isEmpty() || speaking) return
        val l = queue.first()
        if (now - lastEnd < (if (l.reply) closing(500, 250) else closing(1100, 300))) return
        queue.removeAt(0)
        if (l.text == lastLine || (l.key.isNotEmpty() && l.key in saidNow)) return
        if (l.key.isNotEmpty()) remember(l.key)
        lastLine = l.text; lastSaid = "${l.who.name}: ${l.text}"; onLine?.invoke(if (l.hot && !inFinal) "$lastSaid (excited)" else lastSaid)
        speaking = true; play(l.files, 0, l.hot)
    }
    /** Plays the sentences of one line, one after the other, with a short breath between. */
    private fun play(files: List<String>, i: Int, hot: Boolean) {
        if (!speaking) return
        if (i >= files.size) { speaking = false; lastEnd = System.currentTimeMillis(); ui.removeCallbacks(pump); ui.post(pump); return }
        val m = MediaPlayer(); player = m
        fun over() { if (player !== m) return; player = null; m.release(); if (i + 1 < files.size) ui.postDelayed({ play(files, i + 1, hot) }, 110) else play(files, files.size, hot) }
        try {
            m.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            ctx.assets.openFd(path(files[i], hot)).use { m.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            m.setVolume(vol, vol); m.setOnCompletionListener { over() }; m.setOnErrorListener { _, _, _ -> over(); true }; m.setOnPreparedListener { it.start() }; m.prepareAsync()
        } catch (e: Exception) { android.util.Log.e("SixSuns", "voice ${files[i]}", e); over() }
    }

    /** The recording's name for a sentence: the same rule as narration/commentators/make_bank.py. */
    private fun file(who: Who, t: String) = (if (who == Who.LYRA) "l_" else "d_") + Normalizer.normalize(t.lowercase(java.util.Locale.ROOT), Normalizer.Form.NFD).replace(Regex("[^\\x00-\\x7f]"), "").replace(Regex("[^a-z0-9]+"), "_").trim('_')
    /** Said in this race already: no line comes twice in one race (founder, Dec 23). The same words about another ship are another line. */
    private val saidNow = HashSet<String>()
    /** Lines of the last few races: others are picked first, so the next race sounds different too. */
    private fun remember(key: String) { saidNow.add(key); RECENT.remove(key); RECENT.addLast(key); while (RECENT.size > 140) RECENT.removeFirst() }
    private val keys = HashMap<String, String>()
    private var sunNow = -1
    /** The lines of a group that can be said now: everything filled in, every sentence recorded, and not said yet in this race. */
    private fun ready(group: String, ship: String?, n: Int?, planet: String?): List<Triple<Who, String, List<String>>> = (bank[group] ?: emptyList()).mapNotNull { v ->
        val key = v.who.name + v.parts.joinToString(" ").replace("{s}", ship ?: "{s}")
        if (key in saidNow || (sunNow != 5 && "Umbra" in key)) return@mapNotNull null
        val said = v.parts.map { it.replace("{s}", ship ?: "{s}").replace("{n}", n?.toString() ?: "{n}").replace("{pl}", planet ?: "{pl}") }
        val f = said.map { file(v.who, it) }
        if (said.any { '{' in it } || f.any { !recorded(it) }) null else Triple(v.who, said.joinToString(" "), f).also { keys[it.second] = key }
    }
    private fun fresh(l: List<Triple<Who, String, List<String>>>) = l.filter { keys[it.second] !in RECENT }.randomOrNull() ?: l.minByOrNull { RECENT.indexOf(keys[it.second]) }
    /** In the Final its own lines come first; once they are said, the usual ones. */
    private fun pick(group: String, ship: String?, n: Int?, planet: String?, only: (Triple<Who, String, List<String>>) -> Boolean = { true }): Triple<Who, String, List<String>>? =
        (if (inFinal) ready("final_" + if (group == "start_any") "start" else group, ship, n, planet).filter(only).randomOrNull() else null) ?: fresh(ready(group, ship, n, planet).filter(only))
    /** One line, sometimes with a ship's name shouted first, and sometimes the other one answers (after a breath). */
    private fun call(group: String, ship: String? = null, n: Int? = null, planet: String? = null, urgent: Boolean = false, reply: Float = 0.35f, shout: String? = null, mood: String = "excited", bad: Boolean = false, within: Long = 0) {
        if (!on) return
        val l = pick(group, ship, n, planet) ?: return
        val cry = if (shout != null && Random.nextFloat() < 0.35f) ready("shout_$mood", shout, null, null).firstOrNull { it.first == l.first } else null
        val before = queue.size
        enqueue(Line(l.first, listOfNotNull(cry?.second, l.second).joinToString(" "), (cry?.third ?: emptyList()) + l.third, urgent, false, System.currentTimeMillis(), expires = if (within > 0) System.currentTimeMillis() + within else 0, key = keys[l.second] ?: ""))
        if (queue.size > before && Random.nextFloat() < reply) {
            val a = pick("reply", null, null, null) { it.first != l.first && !(bad && it.second in CHEERFUL) } ?: return
            enqueue(Line(a.first, a.second, a.third, false, true, System.currentTimeMillis(), key = keys[a.second] ?: ""))
        }
    }
    /** The ship a pilot flies (the race knows pilots by name). */
    private fun shipOf(r: Race, pilot: String?): String? = r.rivals.firstOrNull { it.name == pilot }?.let { Ships.name(it.ship + 1) }
    /** The ship this phone's player flies. */
    private fun mine(r: Race): String = Ships.name(r.me)

    /** The lights go out. */
    fun start(r: Race, sun: String, planet: String, final: Boolean = false) {
        last.clear(); ui.removeCallbacks(farewell); saidNow.clear(); inFinal = final; race = r; lineSaid = false; pace = 0f; paceAt = 0L
        // two lines that make no sense in the last race: there is no next planet, and the Star Captain is only now being made
        if (final) { saidNow.add("LYRAFirst across the line! The Star Captain is watching!"); saidNow.add("DEXP{n}. There's always the next planet.")
            saidNow.add("LYRA¡Cruzas la meta antes que nadie! ¡El Capitán Estelar te está mirando!"); saidNow.add("DEXP{n}. Siempre queda el próximo planeta.") }
        sunNow = r.climate; hurtBy = ""; helpedBy = ""
        if (r.rivals.isEmpty()) call("start_ghost", urgent = true, reply = 0f)
        else call(if (r.rivals.size == 5 && Random.nextFloat() < 0.75f && ready("start", null, null, planet).isNotEmpty()) "start" else "start_any", planet = planet, urgent = true, reply = 0f)
        // then the Sun they race under: a welcome and what to watch for
        if (sunNow >= 0) fresh(ready("sun_$sunNow", null, null, null))?.let { enqueue(Line(it.first, it.second, it.third, false, true, System.currentTimeMillis(), key = keys[it.second] ?: "")) }
    }

    /**
     * "There's the finish line!" (founder, Dec 29): once per race, about 4.5 s before this ship crosses. The time left comes from how fast the race
     * is really moving on screen. If someone is still talking and it could no longer end before the line, it is not said at all.
     */
    private var lineSaid = false; private var pace = 0f; private var paceAt = 0L; private var paceFrom = 0f
    fun approach(r: Race) {
        if (!on || lineSaid || race !== r || r.rivals.isEmpty() || r.raceLaps <= 0 || r.finishTime >= 0f || r.out || r.raceDone()) return
        val now = System.currentTimeMillis(); val at = r.progress().toFloat(); val left = r.raceLaps * r.track.length().toFloat() - at
        if (paceAt == 0L || now - paceAt > 1500) { paceAt = now; paceFrom = at; return }     // the first look, or back from a pause
        if (now - paceAt >= 200) { val v = (at - paceFrom) / (now - paceAt); pace = if (pace <= 0f) v else pace + 0.4f * (v - pace); paceAt = now; paceFrom = at }
        if (pace <= 0f || climb() <= 0f || left / pace > 4500f) return
        lineSaid = true
        val time = (left / pace).toLong() - 2600;   // the call lasts up to 2.5 s
        if (time > 0) call("line", urgent = true, reply = 0f, within = time)
    }

    /** What the Sun just did to you: if a place is lost or won right after, they say why. */
    private var hurtBy = ""; private var hurtAt = 0L; private var helpedBy = ""; private var helpedAt = 0L
    private fun hurt(by: String) { hurtBy = by; hurtAt = System.currentTimeMillis() }
    private fun helped(by: String) { helpedBy = by; helpedAt = System.currentTimeMillis() }
    /** The Sun's part of the race. True = they had something to say (or chose to stay quiet) about it. */
    private fun sunEvent(e: Race.Event, r: Race, me: String): Boolean {
        val now = System.currentTimeMillis(); val dark = r.terrain.eclipseLevel(r.time) >= 1f
        when (e.type) {
            "PASS" -> { val by = if (dark) "dark_gain" else if (helpedBy.isNotEmpty() && now - helpedAt < 6000) helpedBy else return false
                if (e.detail == "1" || ready(by, null, null, null).isEmpty()) return false
                helpedBy = ""; call(by, reply = 0.2f) }
            "PASSED" -> { val by = if (dark) "dark_cost" else if (hurtBy.isNotEmpty() && now - hurtAt < 5000) hurtBy else return false
                if (ready(by, null, null, null).isEmpty()) return false
                hurtBy = ""; call(by, reply = 0.2f, bad = true) }
            "WIND_SOON", "TWINS_SOON" -> if (Random.nextFloat() < 0.4f) call(e.type.lowercase(), reply = 0f, within = 500)
            "WIND" -> { hurt("wind_cost"); if (e.detail == "rail") call("wind_rail", bad = true) else if (Random.nextFloat() < 0.6f) call("wind", bad = true, reply = 0.2f) }
            "TWINS" -> { hurt("twins_cost"); if (e.detail == "rail") call("twins_rail", bad = true) else if (Random.nextFloat() < 0.45f) call("twins", bad = true, reply = 0.2f) }
            "TAILWIND" -> { helped("tail_gain"); call("tail", reply = 0.2f) }
            "HEADWIND" -> call("head", bad = true, reply = 0.2f)
            "HEAT" -> call("burst", bad = true)
            "SKID" -> if (r.climate == 3) { hurt("ice_cost"); if (Random.nextFloat() < 0.6f) call("slide", bad = true, reply = 0.2f) }
            "SPIN" -> { if (e.detail != "corner" || r.climate != 3 || ready("ice_spin", null, null, null).isEmpty()) return false
                hurt("ice_cost"); call("ice_spin", urgent = true, shout = me, mood = "worried", bad = true) }
            "ECLIPSE_SOON" -> call("dark_soon", reply = 0f, within = 1500)
            "ECLIPSE" -> call("dark", reply = 0.3f, bad = true)
            "ECLIPSE_END" -> call("light", reply = 0.2f)
            "PULLED" -> if (Random.nextFloat() < 0.6f) call("pulled", bad = true, reply = 0.2f)
            "GUST" -> call("gust", bad = true)
            "ICE_ZONE" -> if (Random.nextFloat() < 0.5f) call("ice_zone", reply = 0f)
            "GLUE_ZONE" -> call("glue_zone", reply = 0f, bad = true)
            "RING_ROAD", "SLING" -> call("ring", reply = 0.2f)
            "LAP" -> { if (r.rivals.isEmpty() || r.finishTime >= 0 || r.climate < 0 || r.raceLaps - r.lapsDone < 2) return false; call("mid_${r.climate}", reply = 0.3f) }
            else -> return false
        }
        return true
    }

    /** Every race event passes by here; most are left alone (the race is loud enough). */
    fun event(e: Race.Event, r: Race) {
        if (!on) return
        // over the line they talk about the win or the defeat, nothing else (founder, Dec 26: they went on about jumps and speeds)
        if (r.finishTime >= 0f && e.type != "FINISH") return
        val me = mine(r)
        if (sunEvent(e, r, me)) return
        when (e.type) {
            "PASS" -> { val n = e.detail.toIntOrNull() ?: return
                if (n == 1) call("lead", urgent = true, shout = me) else call("up", ship = shipOf(r, r.neighbour(1)?.name), n = n) }
            "PASSED" -> call("down", ship = shipOf(r, r.neighbour(1)?.name), n = e.detail.toIntOrNull(), bad = true)
            "STOMP" -> call("leap", reply = 0.4f, shout = me, mood = "amazed")
            "HIT_RIVAL" -> call("hit_them", ship = shipOf(r, e.detail))
            "HIT" -> call(when (e.detail) { "SLICK" -> "hit_oil"; "ICE" -> "hit_ice"; "GLUE" -> "hit_glue"; else -> "hit_rock" }, shout = me, mood = "worried", bad = true)
            "SPIN" -> if (e.detail != "stomp") call(if (e.detail == "corner") "too_fast" else "rocketed", urgent = true, shout = me, mood = "worried", bad = true)
            "RIVAL_OUT" -> call(if (e.detail.endsWith("|you")) "knocked_out" else "rival_down", ship = shipOf(r, e.detail.substringBefore('|')), urgent = true, bad = true)
            "OUT" -> call("you_out", urgent = true, reply = 0.6f, bad = true)
            "USE" -> if (e.detail == "WARP") call("warp", shout = me) else if (e.detail == "SLOW_GHOST" && r.slowTimeT > 0) call("slow_time")
            "LAND" -> if (e.detail == "moon") call("moon", shout = me, mood = "amazed")
            "FALL" -> call("fall", shout = me, mood = "worried", bad = true)
            "LEAP" -> call("leap", reply = 0.4f, shout = me, mood = "amazed")
            "RIVAL_FINISH" -> if (r.finishTime < 0 && r.rivals.count { it.finished() } == 1) call("rival_wins", ship = shipOf(r, e.detail.substringBefore('|')), urgent = true, bad = true)
            "FINISH" -> { val p = e.detail.toIntOrNull() ?: 0; queue.clear()
                call(when (p) { 1 -> "win"; 2, 3 -> "podium"; else -> "finished" }, n = p, urgent = true, reply = 0f, shout = if (p == 1) me else null, mood = "amazed") }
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
        val now = System.currentTimeMillis(); val l = fresh(ready(group, null, need, null).filter { (keys[it.second] ?: "") + need !in saidNow }) ?: return
        enqueue(Line(l.first, l.second, l.third, urgent, false, now, ramp = true, expires = now + 1800, key = (keys[l.second] ?: "") + need))
    }
    /**
     * The end of the race (founder, Dec 26): after the result, one says goodbye, the other invites everybody to the next race, and they
     * go quiet. After the last race of the Grand Prix they celebrate the new Star Captain first, then say their last goodbye and invite
     * to the next Grand Prix. captain: null = any other race, "" = the player, else the ship that won the Grand Prix.
     */
    private val last = ArrayList<Pair<String, String?>>(); private var lastWho: Who? = null
    fun goodbye(captain: String?) {
        if (!on) return
        last.clear(); lastWho = null; ui.removeCallbacks(farewell); race = null   // the goodbye is calm again
        if (captain != null) { last.add((if (captain.isEmpty()) "captain_you" else "captain") to captain); last.add("captain_cheer" to null); last.add("bye_gp" to null); last.add("invite_gp" to null) }
        else { last.add("bye" to null); last.add("invite" to null) }
        ui.postDelayed(farewell, 1500)
    }
    private val farewell = object : Runnable { override fun run() {
        if (last.isEmpty()) return
        // a breath after the line before, longer before the goodbye itself
        val gap = if (last[0].first.startsWith("bye")) 2500L else 900L
        if (!speaking && queue.isEmpty() && System.currentTimeMillis() - lastEnd > gap) {
            val (g, ship) = last.removeAt(0); val l = ready(g, ship, null, null)
            // they take turns
            fresh(l.filter { it.first != lastWho }.ifEmpty { l })?.let { lastWho = it.first; enqueue(Line(it.first, it.second, it.third, false, true, System.currentTimeMillis(), key = keys[it.second] ?: "")) }
        }
        ui.postDelayed(this, 250) } }
    fun partyOver() { last.clear(); ui.removeCallbacks(farewell); queue.clear() }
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
    fun hush() { ui.removeCallbacksAndMessages(null); last.clear(); queue.clear(); speaking = false; player?.let { player = null; it.release() } }
    fun stop() = hush()

    private companion object {
        val RECENT = ArrayDeque<String>(); val CHEERFUL = setOf("Love it!", "Don't mind if I do.", "That's racing!", "Classic.", "¡Me encanta!", "Con permiso.", "¡Así se corre!", "Un clásico.",
            "What a Final! What a Final, ladies and gentlemen!", "¡Qué Final! ¡Qué Final, señoras y señores!") }
}
