package com.metavitae.impossiblerace

import android.content.Context
import com.metavitae.impossiblerace.engine.Cosmos
import com.metavitae.impossiblerace.engine.Rival

/**
 * The Grand Prix, saved on the phone (founder, Nov 11): 30 races, five planets under each of the six Suns, in order.
 * After each race: points and prize money by place, then the marketplace (parts made under a Sun work best there).
 * Pilots by PLACE: 0 = the player, 1..5 = the computer's, the same ones for all 30 races (Crew says which ship is in each place).
 */
object Gp {
    const val RACES = 30
    /** Points and credits by place, 1st to 6th. */
    val PTS = intArrayOf(10, 7, 5, 3, 2, 1)
    val PRIZE = intArrayOf(1200, 900, 700, 500, 350, 200)
    /** What the next level of a part costs (level 0→1, 1→2, 2→3). */
    val PRICE: IntArray = com.metavitae.impossiblerace.engine.Shop.PRICE
    /** What the computer's pilot in place `i` has bought by now, from its own points (founder, Dec 25: "rivals buy parts too"). */
    fun rivalParts(c: Context, i: Int): IntArray = com.metavitae.impossiblerace.engine.Shop.parts(Crew.shipAt(i), points(c)[i], race(c) + if (result(c) != null) 1 else 0)
    const val MAX_LEVEL = 3

    private fun p(c: Context) = c.getSharedPreferences("gp", Context.MODE_PRIVATE)
    private fun ints(c: Context, key: String, n: Int, def: Int): IntArray {
        val s = p(c).getString(key, null) ?: return IntArray(n) { def }
        val v = s.split(',').mapNotNull { it.toIntOrNull() }
        return IntArray(n) { v.getOrElse(it) { def } }
    }
    private fun put(c: Context, key: String, a: IntArray) = p(c).edit().putString(key, a.joinToString(",")).apply()

    /** The next race (0..29); 30 = the Grand Prix is over. */
    fun race(c: Context): Int = p(c).getInt("race", 0)
    fun planet(c: Context): Cosmos.Planet? = race(c).takeIf { it < RACES }?.let { Cosmos.planet(it) }
    fun points(c: Context): IntArray = ints(c, "points", 6, 0)
    fun money(c: Context): Int = p(c).getInt("money", 0)
    fun parts(c: Context): IntArray = ints(c, "parts", 5, 0)
    fun partSun(c: Context): IntArray = ints(c, "partSun", 5, -1)

    fun pilotName(i: Int): String = if (i == 0) tr("YOU") else PilotNames.of(Crew.shipAt(i), false)
    fun pilotColor(i: Int): FloatArray = Rival.colorOf(Crew.shipAt(i))
    fun homeSun(i: Int): Int = Rival.sunOf(Crew.shipAt(i))
    /** A new Grand Prix with nobody chosen for it yet. */
    fun needsPilot(c: Context) = !p(c).contains("pilotShip") && race(c) == 0 && result(c) == null
    /** The pilot for this Grand Prix, until it ends or a new one starts. */
    fun choose(c: Context, ship: Int, second: Boolean) { p(c).edit().putInt("pilotShip", ship).putBoolean("pilotSecond", second).commit(); Crew.load(c); PilotNames.setLast(c, ship, second) }

    /** The race just run, waiting to be shown: (pilot, place 1..6, finish time or -1 = out). */
    fun result(c: Context): List<Triple<Int, Int, Float>>? {
        val s = p(c).getString("result", null) ?: return null
        return s.split(';').mapNotNull { e -> val f = e.split(','); if (f.size < 3) null else Triple(f[0].toInt(), f[1].toInt(), f[2].toFloat()) }
    }
    /** The place the player took in the race just run (1..6), or 0. */
    fun myPlace(c: Context): Int = result(c)?.firstOrNull { it.first == 0 }?.second ?: 0

    /** A race finished: keep the order, add the points and the player's prize. Pilots that are out score nothing. */
    /** Bonus credits for each clean leap (founder, Nov 12: "maybe win exp"; credits buy the upgrades). */
    const val LEAP_BONUS = 60
    /** A rocket that hit a ship round a bend (Race.bends). */
    const val BEND_BONUS = 60
    fun lastBendBonus(c: Context): Int = p(c).getInt("lastBendBonus", 0)
    fun lastLeapBonus(c: Context): Int = p(c).getInt("lastLeapBonus", 0)
    /** Racing together: who really flew a pilot's ship in the race just run (pilot → the person's name). */
    fun resultName(c: Context, who: Int): String? = p(c).getString("resultNames", "")!!.split('|').firstOrNull { it.startsWith("$who=") }?.substringAfter('=')
    /** Pilots still racing when the race ended for this phone: their times are estimates. */
    fun resultEstimated(c: Context): Set<Int> = p(c).getString("resultEst", "")!!.split(',').mapNotNull { it.toIntOrNull() }.toSet()
    fun record(c: Context, order: List<Pair<Int, Float>>, leaps: Int = 0, names: Map<Int, String> = emptyMap(), estimated: Set<Int> = emptySet(), friends: Set<Int> = names.keys, bends: Int = 0) {
        if (result(c) != null) return
        val pts = points(c); val byFriends = ints(c, "friendPts", 6, 0)
        val rows = order.mapIndexed { i, (who, time) ->
            if (time >= 0 && i < PTS.size) { pts[who] += PTS[i]; if (who in friends) byFriends[who] += PTS[i] }
            "$who,${i + 1},$time"
        }
        put(c, "points", pts); put(c, "friendPts", byFriends)
        val me = order.indexOfFirst { it.first == 0 }
        val prize = if (me >= 0 && order[me].second >= 0) PRIZE.getOrElse(me) { 0 } else 0
        val bonus = leaps * LEAP_BONUS; val bendBonus = bends * BEND_BONUS
        for ((who, n) in names) castAdd(c, who, n)
        p(c).edit().putString("result", rows.joinToString(";")).putInt("money", money(c) + prize + bonus + bendBonus).putInt("lastBendBonus", bendBonus).putInt("lastPrize", prize).putInt("lastLeapBonus", bonus)
            .putString("resultNames", names.entries.joinToString("|") { "${it.key}=${it.value.replace("|", "")}" }).putString("resultEst", estimated.joinToString(",")).apply()
    }
    /** THE CAST (founder, Dec 22: the players "as performing the characters, like actors do in the movies"): the friends who flew a pilot's
     *  ship in this Grand Prix, in the order they came. Someone else in the same seat another day is named beside them. */
    fun castOf(c: Context, who: Int): List<String> = p(c).getString("cast$who", "")!!.split('|').filter { it.isNotBlank() }
    private fun castAdd(c: Context, who: Int, name: String) { val n = name.replace("|", "").trim(); val l = castOf(c, who); if (n.isNotEmpty() && n !in l) p(c).edit().putString("cast$who", (l + n).joinToString("|")).apply() }
    /** A person won with pilot `who`: the player, or friends who brought in at least half of that pilot's points (founder, Dec 22:
     *  "a celebration for real people"). Otherwise the computer won, and gets the short scene. */
    fun byPerson(c: Context, who: Int) = who == 0 || personWon(points(c)[who], ints(c, "friendPts", 6, 0)[who])
    fun personWon(points: Int, byFriends: Int) = byFriends > 0 && byFriends * 2 >= points
    private fun scenes(c: Context) = c.getSharedPreferences("scenes", Context.MODE_PRIVATE)
    /** The name of the Star Captain when pilot `who` wins: the person's; kept after the Grand Prix is reset, for SCENES. */
    fun starName(c: Context, who: Int): String = if (who == 0) PilotNames.me(c) else (if (byPerson(c, who)) castOf(c, who).take(2).joinToString(" & ") else "")
        .ifBlank { scenes(c).getString("star$who", "")!! }.ifBlank { pilotName(who) }
    fun starEarned(c: Context, who: Int) = scenes(c).contains("star$who") || (who == 0 && endingEarned(c))
    fun setStar(c: Context, who: Int) { val n = starName(c, who); setEndingSeen(c); scenes(c).edit().putString("star$who", if (who == 0) "" else n).apply() }
    /** The computer's short scene plays once per Grand Prix too. */
    fun rivalSeen(c: Context) = p(c).getBoolean("rivalSeen", false)
    fun setRivalSeen(c: Context) { p(c).edit().putBoolean("rivalSeen", true).apply(); scenes(c).edit().putBoolean("rival", true).apply() }
    fun rivalEarned(c: Context) = scenes(c).getBoolean("rival", false)
    fun lastPrize(c: Context): Int = p(c).getInt("lastPrize", 0)

    /** Results shown and the market visited: on to the next race. */
    fun advance(c: Context) { if (race(c) + 1 >= RACES) sceneReached(c, RACES); p(c).edit().remove("result").remove("resultNames").remove("resultEst").putInt("race", race(c) + 1).apply() }

    /** Buy the next level of a part, made under `sun`. False when there's no money or it is at the top level. */
    fun buy(c: Context, part: Int, sun: Int): Boolean {
        val lv = parts(c); if (lv[part] >= MAX_LEVEL) return false
        val cost = PRICE[lv[part]]; val m = money(c); if (m < cost) return false
        lv[part]++; val ps = partSun(c); ps[part] = sun
        put(c, "parts", lv); put(c, "partSun", ps); p(c).edit().putInt("money", m - cost).apply()
        return true
    }

    /** Standings: pilots sorted by points (ties: the player first). */
    fun standings(c: Context): List<Pair<Int, Int>> = points(c).withIndex().map { it.index to it.value }.sortedWith(compareBy({ -it.second }, { it.first }))

    /** The choice in the plain room after the Grand Prix ("door" or "stay"); the next game reads it, so a new Grand Prix keeps it. */
    fun after(c: Context): String? = p(c).getString("after", null)
    fun setAfter(c: Context, v: String) = p(c).edit().putString("after", v).apply()
    /** The ending (credits and the plain room) plays once per Grand Prix won. */
    fun endingSeen(c: Context) = p(c).getBoolean("endingSeen", false)
    fun setEndingSeen(c: Context) { c.getSharedPreferences("scenes", Context.MODE_PRIVATE).edit().putBoolean("ending", true).apply(); p(c).edit().putBoolean("endingSeen", true).apply() }
    fun reset(c: Context) { sceneReached(c, scenesTo(c)); val a = after(c); p(c).edit().clear().apply(); if (a != null) setAfter(c, a); Crew.load(c) }

    /** How many of a race's presentations have played (origin, the Sun, the planet): each plays once per race. */
    fun cineStage(c: Context, race: Int): Int = if (p(c).getInt("cineRace", -1) == race) p(c).getInt("cineStage", 0) else 0
    fun setCineStage(c: Context, race: Int, st: Int) { sceneReached(c, race); p(c).edit().putInt("cineRace", race).putInt("cineStage", st).apply() }

    // ---------- the scenes a player has earned (founder, Dec 22: "earned by winning, players don't see them ahead of time") ----------
    private fun sceneReached(c: Context, race: Int) { val s = c.getSharedPreferences("scenes", Context.MODE_PRIVATE); if (race > s.getInt("to", -1)) s.edit().putInt("to", race).apply() }
    /** The farthest race whose films have played, over every Grand Prix on this phone: -1 none yet, RACES = the Final is won. */
    fun scenesTo(c: Context): Int { val r = race(c); return maxOf(c.getSharedPreferences("scenes", Context.MODE_PRIVATE).getInt("to", -1), if (r >= RACES || cineStage(c, r) > 0) r else r - 1) }
    fun endingEarned(c: Context) = endingSeen(c) || c.getSharedPreferences("scenes", Context.MODE_PRIVATE).getBoolean("ending", false)

    /** Short words for each Sun's story screen (its force and its planets come from the Cosmos). */
    val SUN_STORY = arrayOf(
        "The first and kindest Sun, round and golden. Every pilot learns to race in its light.",
        "A squashed copper Sun that spins so fast its stripes blur. Its planets feel every turn of it.",
        "A giant of slow lava cells, so big it fills the sky. Its heat rises off the tracks.",
        "Tiny, sharp and bright as a crystal. Its cold light reaches every corner of its planets.",
        "One Sun with two spiral storms that never stop turning. Its pull comes in waves.",
        "The dark Sun, ringed and spotted. Few pilots have raced here, and fewer have finished."
    )
}
