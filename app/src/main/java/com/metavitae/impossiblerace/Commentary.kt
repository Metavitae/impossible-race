package com.metavitae.impossiblerace

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import com.metavitae.impossiblerace.engine.Race
import java.util.Locale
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
 * The phone speaks with its own voices (free, offline). Every line comes from a ready-written bank with blanks the race
 * fills in (names, places, the planet, the venue's specials), so it stays fresh without an AI model on the phone.
 * They never talk over each other: one line at a time, a short pause between, the big moments first.
 */
class Commentary(private val ctx: Context) : TextToSpeech.OnInitListener {
    private val tts = TextToSpeech(ctx, this)
    private var ready = false
    private var lyraVoice: Voice? = null; private var dexVoice: Voice? = null
    private var lastSpoke = 0L; private var lastPromo = 0L; private var lastLine = ""
    private val venue = Venue.name(ctx); private val specials = Venue.specials(ctx)
    val on = Settings.voicesOn(ctx)
    private val vol = Settings.voices(ctx)
    private fun params() = android.os.Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, vol) }
    /** What the race screen shows as who is talking (for the diary). */
    var lastSaid = ""
    /** Each spoken line, for the race diary (so what was said is on record). */
    var onLine: ((String) -> Unit)? = null

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        tts.language = Locale.US
        try {
            val vs = tts.voices?.filter { it.locale.language == "en" && !it.isNetworkConnectionRequired } ?: emptyList()
            // Google's offline US voices: these names are women's / men's voices; otherwise any voice, told apart by pitch
            val women = listOf("en-us-x-tpf-local", "en-us-x-sfg-local", "en-us-x-iob-local", "en-us-x-tpc-local")
            val men = listOf("en-us-x-iol-local", "en-us-x-iom-local", "en-us-x-tpd-local", "en-gb-x-rjs-local")
            lyraVoice = women.firstNotNullOfOrNull { n -> vs.firstOrNull { it.name == n } } ?: vs.firstOrNull { it.name.contains("female", true) }
            dexVoice = men.firstNotNullOfOrNull { n -> vs.firstOrNull { it.name == n } } ?: vs.firstOrNull { it.name.contains("male", true) && !it.name.contains("female", true) }
        } catch (e: Exception) { }
        listen()
        ready = true
    }
    /** The voices it found (for the race diary). */
    fun voices(): String = "Lyra ${lyraVoice?.name ?: "default voice, higher"} · Dex ${dexVoice?.name ?: "default voice, lower"}"

    private enum class Who { LYRA, DEX }
    /**
     * One voice at a time (founder, Nov 12: they "stumble into each other's words or interrupt"). Lines wait in a short
     * queue and are spoken only after the one before has FINISHED, with a breath between them: 0.5 s before a reply,
     * 1.1 s before a new line. An urgent line never cuts a sentence: it waits for it to end, jumps the queue and drops
     * the chatter behind it; an urgent line older than 4 s is stale and dropped. Chatter is skipped while anyone talks.
     */
    private class Line(val who: Who, val text: String, val urgent: Boolean, val reply: Boolean, val at: Long, val ramp: Boolean = false, val expires: Long = 0)
    private val queue = ArrayList<Line>()
    @Volatile private var speaking = false
    @Volatile private var lastEnd = 0L
    private val ui = android.os.Handler(android.os.Looper.getMainLooper())
    private val pump = object : Runnable {
        override fun run() {
            next(); if (queue.isNotEmpty()) ui.postDelayed(this, 120)
        }
    }
    private fun listen() {
        tts.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
            override fun onStart(id: String?) { speaking = true }
            override fun onDone(id: String?) { speaking = false; lastEnd = System.currentTimeMillis(); ui.post(pump) }
            @Deprecated("Deprecated in Java") override fun onError(id: String?) { speaking = false; lastEnd = System.currentTimeMillis(); ui.post(pump) }
        })
    }
    private fun enqueue(l: Line) {
        if (!ready || !on) return
        if (l.ramp) queue.removeAll { it.ramp }   // ramps close together: only the newest ramp word is worth saying
        if (l.urgent) { queue.removeAll { !it.urgent }; queue.add(queue.indexOfFirst { !it.urgent }.let { if (it < 0) queue.size else it }, l) }
        else if (l.reply) queue.add(l)
        else { if (speaking || tts.isSpeaking || queue.isNotEmpty() || System.currentTimeMillis() - lastEnd < 2500) return; queue.add(l) }
        ui.removeCallbacks(pump); ui.post(pump)
    }
    private fun next() {
        val now = System.currentTimeMillis()
        queue.removeAll { (it.urgent && now - it.at > 4000) || (it.expires > 0 && now > it.expires) }
        if (queue.isEmpty() || speaking || tts.isSpeaking) return
        val l = queue.first()
        if (now - lastEnd < (if (l.reply) 500 else 1100)) return
        queue.removeAt(0)
        if (l.text == lastLine) return
        lastLine = l.text; lastSpoke = now; lastSaid = "${l.who.name}: ${l.text}"; onLine?.invoke(lastSaid)
        val v = if (l.who == Who.LYRA) lyraVoice else dexVoice
        if (v != null) { tts.voice = v; tts.setPitch(1f) } else tts.setPitch(if (l.who == Who.LYRA) 1.25f else 0.8f)
        tts.setSpeechRate(if (l.who == Who.LYRA) 1.05f else 0.98f)
        speaking = true
        tts.speak(l.text, TextToSpeech.QUEUE_ADD, params(), "c$now")
    }
    private fun say(who: Who, text: String, urgent: Boolean = false) = enqueue(Line(who, text, urgent, false, System.currentTimeMillis()))
    /** One line, then sometimes the other one answers (after a breath). */
    private fun call(lines: Array<String>, vararg kv: Pair<String, String>, urgent: Boolean = false, reply: Float = 0.35f) {
        val who = if (Random.nextBoolean()) Who.LYRA else Who.DEX
        val before = queue.size
        say(who, fill(lines.random(), kv), urgent)
        if (queue.size > before && Random.nextFloat() < reply && on && ready) {
            val other = if (who == Who.LYRA) Who.DEX else Who.LYRA
            enqueue(Line(other, if (other == Who.LYRA) LYRA_REPLY.random() else DEX_REPLY.random(), false, true, System.currentTimeMillis()))
        }
    }
    private fun fill(t: String, kv: Array<out Pair<String, String>>): String { var s = t; for ((k, v) in kv) s = s.replace("{$k}", v); return s }
    private fun first(n: String) = n.substringBefore(' ')

    /** The lights go out. */
    fun start(r: Race, sun: String, planet: String) {
        if (r.rivals.isEmpty()) call(START_GHOST, "sun" to sun, "pl" to planet, urgent = true, reply = 0f)
        else call(START, "sun" to sun, "pl" to planet, urgent = true, reply = 0.5f)
    }

    /** Every race event passes by here; most are left alone (the race is loud enough). */
    fun event(e: Race.Event, r: Race) {
        if (!on) return
        when (e.type) {
            "PASS" -> { val n = e.detail.toIntOrNull() ?: return
                if (n == 1) call(LEAD, urgent = true) else call(UP, "n" to "$n", "p" to (r.neighbour(1)?.name?.let(::first) ?: "the pack")) }
            "PASSED" -> { val by = r.neighbour(1)?.name?.let(::first) ?: "a rival"; call(DOWN, "p" to by, "n" to e.detail) }
            "HIT_RIVAL" -> call(HIT_THEM, "p" to first(e.detail))
            "HIT" -> call(when (e.detail) { "SLICK" -> HIT_OIL; "ICE" -> HIT_ICE; "GLUE" -> HIT_GLUE; else -> HIT_ROCK })
            "SPIN" -> call(if (e.detail == "corner") TOO_FAST else ROCKETED, urgent = true)
            "RIVAL_OUT" -> { val who = first(e.detail.substringBefore('|')); call(if (e.detail.endsWith("|you")) KNOCKED_OUT else RIVAL_DOWN, "p" to who, urgent = true) }
            "OUT" -> call(YOU_OUT, urgent = true, reply = 0.6f)
            "USE" -> if (e.detail == "WARP") call(WARP)
            "LAND" -> if (e.detail == "moon") call(MOON)
            "FALL" -> call(FALL)
            "LEAP" -> call(LEAP, urgent = false, reply = 0.4f)
            "RIVAL_FINISH" -> if (r.finishTime < 0 && r.rivals.count { it.finished() } == 1) call(RIVAL_WINS, "p" to first(e.detail.substringBefore('|')), urgent = true)
            "FINISH" -> { val p = e.detail.toIntOrNull() ?: 0
                call(when (p) { 1 -> WIN; 2, 3 -> PODIUM; else -> FINISHED }, "n" to "$p", urgent = true, reply = 0.7f) }
            "LAP" -> if (r.rivals.isNotEmpty() && r.finishTime < 0) {
                val left = r.raceLaps - r.lapsDone
                if (left == 1) call(LAST_LAP, "n" to "${r.place()}", urgent = true)
                else if (left > 1) promo()
            }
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
    private fun rampLine(lines: Array<String>, need: Int, urgent: Boolean) {
        val now = System.currentTimeMillis()
        enqueue(Line(if (Random.nextBoolean()) Who.LYRA else Who.DEX, fill(lines.random(), arrayOf("n" to "$need")), urgent, false, now, ramp = true, expires = now + 1800))
    }
    fun warnRamp(need: Int, moon: Boolean, step: Int) {
        warnedOnStep = step == need
        val now = System.currentTimeMillis()
        // already on the right step: the green sign says it, no words (a Moon pass still gets its word: it is the dangerous one)
        if (!moon && step == need) return
        // the next ramp wants the same step as the one just called: the sign is enough
        if (!moon && need == lastRampNeed && now - lastRampWarn < 6000) return
        lastRampNeed = need; lastRampWarn = now
        val lines = when {
            moon && step < need -> MOON_SLOW; moon && step > need -> MOON_FAST; moon -> MOON_OK
            step < need -> RAMP_SLOW; else -> RAMP_FAST }
        rampLine(lines, need, urgent = true)
    }
    /** Called while the sign is up: when you reach the asked step, they say so once. */
    fun rampStep(need: Int, moon: Boolean, step: Int) {
        if (warnedOnStep || step != need) return
        warnedOnStep = true
        rampLine(if (moon) MOON_LOCKED else RAMP_LOCKED, need, urgent = false)
    }

    /** The venue's specials, at most once a lap and never more than every 40 s. */
    private fun promo() {
        if (venue.isEmpty() || specials.isEmpty()) return
        val now = System.currentTimeMillis(); if (now - lastPromo < 40_000) return
        lastPromo = now
        call(PROMO, "venue" to venue, "special" to specials.random(), reply = 0.6f)
    }

    /** PAUSE: say nothing more for now. */
    fun hush() { ui.removeCallbacks(pump); queue.clear(); try { tts.stop() } catch (e: Exception) { }; speaking = false }
    fun stop() { ui.removeCallbacks(pump); queue.clear(); try { tts.stop(); tts.shutdown() } catch (e: Exception) { } }

    companion object {
        val START = arrayOf(
            "Lights out under {sun}! Six pilots, three laps of {pl}!",
            "And they're away on {pl}! Keep your eyes on that front pack.",
            "Green light! {sun} is watching, and so are we.",
            "Here we go, {pl}! Clean start, nobody wants to be last into turn one.",
            "Engines lit! Three laps, six pilots, one winner on {pl}.")
        val START_GHOST = arrayOf("Just you and your ghost on {pl}. Beat your best lap!", "Ghost run under {sun}. The only rival is your own best time.")
        val LEAD = arrayOf("And you take the lead! P1!", "Into first place! Now hold it!", "You're leading the Six Suns Grand Prix! The light is yours!", "P1! Everyone else is looking at your engines now.")
        val UP = arrayOf("Up to P{n}! {p} is next.", "Nice move, P{n} now!", "Another one passed, P{n}. {p}, look out!", "Clean overtake, that's P{n}.")
        val DOWN = arrayOf("Oh, {p} slips past. Down to P{n}.", "{p} goes through! P{n} now, fight back!", "Lost a place to {p}. P{n}.", "{p} found a gap there. P{n}.")
        val HIT_THEM = arrayOf("Direct hit on {p}!", "Got {p}! That will slow them down.", "{p} takes the hit! Ruthless.", "Bang! {p} is spinning!")
        val HIT_OIL = arrayOf("Oil plasma! No grip at all!", "Straight through the oil, careful now!", "Slippery! Somebody left a gift on the track.")
        val HIT_ICE = arrayOf("Ice bomb! Sliding a lane!", "Frozen out! That's an ice bomb.", "Ice on the track, and you found it.")
        val HIT_GLUE = arrayOf("Glue! Stuck like a fly.", "Into the glue pool, that hurts the speed.", "Sticky! Get out of that lane.")
        val HIT_ROCK = arrayOf("Meteor rock! Knocked sideways!", "Rock hit! Hold it together!", "That meteorite had your name on it.")
        val TOO_FAST = arrayOf("Too hot into that corner!", "Way too fast there, spinning!", "Brakes! You need brakes before the turns!")
        val ROCKETED = arrayOf("Rocket hit! You're spinning!", "Boom! Somebody fired a rocket at you!", "Rocket! That's going to cost a place or two.")
        val KNOCKED_OUT = arrayOf("You knocked {p} out of the race!", "{p} is done! And it was you!", "That's the end for {p}, and you did it!")
        val RIVAL_DOWN = arrayOf("{p} is out of the race!", "We lose {p}! Too much damage.", "{p}'s ship has had enough.")
        val YOU_OUT = arrayOf("That's it, the ship can't take any more. You're out.", "Out of the race! Stay and watch, it's not over for them.", "Your ship is done for today. Watch and learn.")
        val LEAP = arrayOf("What a leap! Clean landing, bonus credits!", "Look at that hang time! And down clean.", "Leap and land! The crowd loves that.", "Floating on this light world, and a perfect landing!")
        val WARP = arrayOf("Warp! Look at that speed!", "There goes the Warp!", "Warp drive! Hold on to something!")
        val MOON = arrayOf("Moon pass made! Beautiful orbit!", "Around the Moon and down again, perfect!", "What a Moon pass!")
        val FALL = arrayOf("Off the ramp and into the dark!", "Missed the landing!", "Wrong step for that ramp, down they go!")
        val RIVAL_WINS = arrayOf("{p} takes the flag! Fight for the rest!", "{p} wins it! But the places still count.", "Chequered flag for {p}!")
        val LAST_LAP = arrayOf("Final lap! You're P{n}!", "Last lap, P{n}! Everything you've got!", "One lap to go, sitting P{n}.")
        val WIN = arrayOf("You win! What a race!", "Victory under the Six Suns! Take a bow!", "First across the line! The Star Captain is watching!", "You won it! Incredible driving!")
        val PODIUM = arrayOf("P{n}! On the podium!", "Finished P{n}, that's a podium!", "A podium in P{n}, well raced!")
        val FINISHED = arrayOf("Across the line in P{n}.", "P{n} at the finish. The marketplace awaits.", "That's P{n}. There's always the next planet.")
        val PROMO = arrayOf(
            "Quick word from {venue}: {special}.",
            "While they race, {venue} says: {special}.",
            "Pit stop thought from {venue}: {special}.",
            "Big lap coming! And over at {venue}, {special}.",
            "{venue} wants you to know: {special}.")
        val RAMP_SLOW = arrayOf("Ramp ahead! It needs step {n}, speed up!", "Ramp coming, step {n}! You're too slow for it!", "Step {n} for that ramp! More speed!")
        val RAMP_FAST = arrayOf("Ramp ahead, step {n}! Ease off a little!", "Too fast for that ramp, it wants step {n}!", "Step {n} on the ramp, brake down!")
        val RAMP_OK = arrayOf("Ramp ahead, step {n}, and you're right on it.", "Step {n} ramp, perfect speed, hold it!", "There's the ramp. Step {n}, you're good.")
        val MOON_SLOW = arrayOf("Moon pass! Step {n} or you fall into the Moon! Faster!", "Moon ahead! Too slow and it pulls you in! Step {n}!", "Careful, Moon pass needs step {n}! Speed up!")
        val MOON_FAST = arrayOf("Moon pass, step {n}! Too fast and you float off into space! Brake!", "Easy! The Moon wants step {n}, you're too quick!", "Step {n} for the Moon! Slow down or you'll drift away!")
        val MOON_OK = arrayOf("Moon pass coming, step {n}, perfect! Hold it there!", "There's the Moon. Step {n}, you're set, don't touch anything!", "Step {n} for the Moon, and that's exactly where you are.")
        val RAMP_LOCKED = arrayOf("That's the step!", "Right speed now!", "Locked in for the ramp!")
        val MOON_LOCKED = arrayOf("Step {n}, that's it! Now ride the orbit!", "Perfect, you'll make the Moon pass!", "Locked in! Around the Moon you go!")
        val LYRA_REPLY = arrayOf("Unbelievable!", "I did not see that coming.", "Oh, come on!", "That's racing!", "Love it!", "Brave. Very brave.")
        val DEX_REPLY = arrayOf("Steady now.", "I've seen that before. Not often.", "That'll leave a mark.", "Classic.", "Don't mind if I do.", "Mm. Bold.")
    }
}
