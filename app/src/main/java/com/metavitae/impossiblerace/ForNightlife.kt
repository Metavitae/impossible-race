package com.metavitae.impossiblerace

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * What Six Suns GP tells Nightlife (Nightlife CC, 2026-12-02; its game id is "sixsuns"). One door per app, shared by the
 * race screen and the podium, so the podium (our own celebration) can still go to the bar's TVs.
 *
 *  - every phone in a race (the host, friends who joined, phones watching) offers its OWN screen; Nightlife takes turns
 *  - a player's phone says /join with its name when its race starts
 *  - the phone that runs the race (not a friend's, not a watcher's) sends /result at its finish, and /free once its
 *    podium is over, so Nightlife moves on to the next match
 *  - a big moment (taking the lead, crossing the line) asks Nightlife to put this phone on air at once
 * Nothing is ever saved. With no Nightlife on the wifi nothing at all is sent.
 */
object ForNightlife {
    const val GAME = "sixsuns"
    private var door: NightlifeDoor? = null
    private var share: ScreenShare? = null
    /** The /free waiting for our podium to end (host only), or null. */
    @Volatile var pendingFree: String? = null

    fun door(c: Context): NightlifeDoor = door ?: NightlifeDoor(c, GAME) { android.util.Log.i("Nightlife", it) }.also { door = it; share = ScreenShare(it); it.open() }
    /** Call on the GL thread right after a frame is drawn (race screen or podium). */
    fun afterFrame(w: Int, h: Int) { share?.after(w, h) }
    /** Podium over (or skipped): send the waiting /free and stop offering this screen. */
    fun podiumDone() {
        val d = door ?: return
        pendingFree?.let { d.send("/free", it) }; pendingFree = null
        d.stopOffer()
    }
    fun close() { door?.close(); share?.close(); door = null; share = null; pendingFree = null }

    /** The match to report under: Nightlife's live match if it called one out, else our own. */
    fun matchId(d: NightlifeDoor, seed: Long) = d.beaconMatch ?: "ss-$seed"

    /**
     * The end result: the PEOPLE in the race, placed among themselves (1 = the best-placed person). Computer pilots are not
     * players; if one of them won the race, the note says so.
     * people: (name, overall place 1..6, finish time s or -1 = out / still racing)
     */
    fun result(match: String, people: List<Triple<String, Int, Float>>, winner: String, winnerIsPerson: Boolean): JSONObject {
        val players = JSONArray()
        people.sortedBy { it.second }.forEachIndexed { k, (name, place, _) ->
            players.put(JSONObject().put("name", name).put("place", k + 1).put("score", 7 - place))   // score = ships beaten + 1
        }
        val iso = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", java.util.Locale.US).format(java.util.Date())
        val note = "Race won by $winner" + (if (winnerIsPerson) "" else " (computer pilot)") +
            people.firstOrNull { it.second == people.minOf { p -> p.second } }?.third?.takeIf { it > 0 }?.let { " · best person %.1f s".format(java.util.Locale.US, it) }.orEmpty()
        return JSONObject().put("game", GAME).put("match", match).put("ended", iso).put("players", players).put("note", note)
    }
}
