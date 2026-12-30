package com.metavitae.impossiblerace

import android.app.Activity
import android.content.Context
import org.json.JSONObject

/*
 * The Google Play edition (founder, Dec 30): the invite codes, the testers' report, the self-updater and Nightlife's door
 * are not in this app at all. The shared screens still name them, so here they are empty. The real ones: src/ours.
 */
object Tester {
    const val DEAL_DAYS = 15
    fun allowed(c: Context) = true
    fun days(c: Context): Set<String> = emptySet()
    fun thoughtsSent(c: Context) = false
    fun newer(c: Context) = false
    fun noteRace(c: Context, race: JSONObject) {}
    fun checkLatest(c: Context, then: () -> Unit = {}) {}
    fun maybeDaily(c: Context) {}
    fun send(c: Context, kind: String, note: String, done: (Boolean) -> Unit) = done(false)
}

object Updater { fun start(a: Activity, say: (String) -> Unit) {} }

class GateActivity : Activity()

class NightlifeDoor {
    val found get() = false
    var phone = ""
    fun join(name: String) {}
    fun offer(match: String) {}
    fun stopOffer() {}
    fun moment() {}
    fun send(path: String, json: String, forMs: Long = 0) {}
}

object ForNightlife {
    var pendingFree: String? = null
    fun door(c: Context): NightlifeDoor? = null
    fun afterFrame(w: Int, h: Int) {}
    fun podiumDone() {}
    fun close() {}
    fun matchId(d: NightlifeDoor, seed: Long) = ""
    fun result(match: String, people: List<Triple<String, Int, Float>>, winner: String, winnerIsPerson: Boolean) = JSONObject()
}
