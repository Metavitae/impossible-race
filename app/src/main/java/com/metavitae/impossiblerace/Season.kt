package com.metavitae.impossiblerace

import android.content.Context
import android.content.SharedPreferences
import com.metavitae.impossiblerace.engine.Twin
import org.json.JSONObject
import java.io.File

/**
 * One Grand Prix season on all my phones (founder, Dec 23: "I just played on the POCO. Why isn't it being registered?").
 * Every change (a race, a part bought, a new Grand Prix) is counted on the phone where it happened, so linked phones know which
 * season is newer and the other one follows. When both moved on apart, the player picks, and the one not picked is kept as a copy.
 */
object Season : Nearby.Game {
    private lateinit var app: Context
    fun init(c: Context) { app = c.applicationContext; Nearby.game = this }
    private fun gp() = app.getSharedPreferences("gp", Context.MODE_PRIVATE)
    private fun scenes() = app.getSharedPreferences("scenes", Context.MODE_PRIVATE)
    private fun own() = app.getSharedPreferences("season", Context.MODE_PRIVATE)
    /** Which films have already played is not a change of the season. */
    private val QUIET = setOf("cineRace", "cineStage")
    private fun content(m: Map<String, *>) = m.filterKeys { it !in QUIET }.toSortedMap().entries.joinToString("\n") { "${it.key}=${it.value}" }

    // ---------- counting changes ----------
    private class Now(val clock: String, val hash: String)
    /** Any difference since the last look is a change made on this phone. */
    @Synchronized private fun now(): Now {
        val h = Twin.hash(content(gp().all)); val o = own(); var ck = o.getString("clock", "")!!
        if (h != o.getString("hash", "")) { ck = Twin.bump(ck, Nearby.myId(app)); o.edit().putString("clock", ck).putString("hash", h).putLong("at", System.currentTimeMillis()).putString("by", Nearby.label(app)).commit() }
        return Now(ck, h)
    }
    private fun fresh(m: Map<String, *>) = ((m["race"] as? Int) ?: 0) == 0 && m["result"] == null && (m["points"] as? String).orEmpty().all { it == '0' || it == ',' }
    override fun stamp(): String { val n = now(); return n.clock + "|" + n.hash }

    // ---------- to and from text ----------
    private fun out(p: SharedPreferences) = JSONObject().apply { for ((k, v) in p.all) if (v is Int || v is Boolean || v is String) put(k, v) }
    private fun map(o: JSONObject?): Map<String, Any> { val m = HashMap<String, Any>(); if (o != null) for (k in o.keys()) { val v = o.get(k); if (k.length < 24 && (v is Int || v is Boolean || v is String)) m[k] = v }; return m }
    @Synchronized override fun save(): String { val n = now(); val o = own()
        return JSONObject().put("v", 1).put("clock", n.clock).put("hash", n.hash).put("gp", out(gp())).put("scenes", out(scenes())).put("name", Settings.name(app)).put("phone", Nearby.label(app)).put("at", o.getLong("at", 0)).put("by", o.getString("by", "")).toString() }
    class Card(val text: String) { val o = JSONObject(text); val gp = map(o.getJSONObject("gp")); val phone: String = o.optString("phone").take(24); val at = o.optLong("at"); val by: String = o.optString("by").take(24)
        val race = (gp["race"] as? Int) ?: 0; val points = (gp["points"] as? String)?.substringBefore(',')?.toIntOrNull() ?: 0; val money = (gp["money"] as? Int) ?: 0
        val line get() = (if (race >= Gp.RACES) tr("Grand Prix finished") else tr("Race {0} of {1}", race + 1, Gp.RACES)) + tr(" · {0} pts · {1} credits", points, money) }
    /** A save another version or a broken phone wrote must never reach the season. */
    private fun sane(k: Card): Boolean = k.o.optInt("v") == 1 && k.race in 0..Gp.RACES && k.money >= 0 && Twin.hash(content(k.gp)) == k.o.optString("hash") && k.o.optString("clock").isNotBlank() &&
        listOf("race", "money", "lastPrize", "lastLeapBonus", "cineRace", "cineStage").all { k.gp[it] == null || k.gp[it] is Int } && (k.gp["pilotShip"] ?: 0).let { it is Int && it in 0..5 } && (k.gp["pilotSecond"] ?: false) is Boolean && listOf("points", "parts", "partSun", "result", "friendPts").all { k.gp[it] == null || k.gp[it] is String }
    private fun write(p: SharedPreferences, m: Map<String, Any>) { val e = p.edit().clear(); for ((k, v) in m) when (v) { is Int -> e.putInt(k, v); is Boolean -> e.putBoolean(k, v); is String -> e.putString(k, v) }; e.commit(); Crew.load(app) }

    // ---------- meeting my other phone ----------
    /** The open screen: the season was changed by another phone / a choice is waiting. */
    var changed: ((String) -> Unit)? = null; var question: (() -> Unit)? = null; /** settled on the other phone */ var answered: (() -> Unit)? = null
    var waiting: Card? = null; private set
    private var later = ""
    override fun got(from: Int, text: String) {
        if (!Nearby.syncing || !Nearby.isMine(app, from)) return
        val k = try { Card(text).takeIf { sane(it) } } catch (e: Exception) { null } ?: return
        val n = now(); val theirs = k.o.getString("clock"); val th = k.o.getString("hash")
        films(map(k.o.optJSONObject("scenes"))); if (Settings.name(app).isBlank()) k.o.optString("name").takeIf { it.isNotBlank() }?.let { Settings.setName(app, it) }
        when (Twin.decide(n.clock, n.hash, fresh(gp().all), theirs, th, fresh(k.gp))) {
            Twin.Verdict.SAME, Twin.Verdict.MINE -> { waiting = null; answered?.invoke() }
            Twin.Verdict.MERGE -> { waiting = null; answered?.invoke(); own().edit().putString("clock", Twin.join(n.clock, theirs)).commit() }
            Twin.Verdict.THEIRS -> { waiting = null; copy("last.json", save()); take(k, theirs); changed?.invoke(k.phone) }
            Twin.Verdict.ASK -> { waiting = k; if (later != n.hash + th) question?.invoke() }
        }
    }
    /** Put another season in place of this phone's. Films this phone already showed for the same race don't play again. */
    @Synchronized private fun take(k: Card, clock: String) {
        val g = gp(); val m = HashMap(k.gp); val r = m["cineRace"]
        if (r != null && r == g.getInt("cineRace", -1)) m["cineStage"] = maxOf(g.getInt("cineStage", 0), (m["cineStage"] as? Int) ?: 0)
        write(g, m); own().edit().putString("clock", clock).putString("hash", Twin.hash(content(g.all))).putLong("at", k.at).putString("by", k.by).commit()
    }
    /** Scenes earned on any phone are earned on all of them; nothing is ever taken away. */
    private fun films(o: Map<String, Any>) { val s = scenes(); val e = s.edit()
        (o["to"] as? Int)?.let { if (it in 0..Gp.RACES && it > s.getInt("to", -1)) e.putInt("to", it) }
        for (b in listOf("ending", "rival")) if (o[b] == true) e.putBoolean(b, true)
        for ((x, v) in o) if (x.startsWith("star") && v is String && !s.contains(x)) e.putString(x, v)
        e.apply() }
    fun mineCard() = Card(save())
    /** The player's choice. The other season stays on this phone as a copy. */
    fun choose(this_: Boolean) { val k = waiting ?: return; waiting = null; val n = now(); val ck = Twin.bump(Twin.join(n.clock, k.o.getString("clock")), Nearby.myId(app))
        if (this_) { copy(null, k.text); own().edit().putString("clock", ck).commit() } else { copy(null, save()); take(k, ck); changed?.invoke(k.phone) } }
    fun notNow() { waiting?.let { later = now().hash + it.o.getString("hash") } }

    // ---------- copies ----------
    private fun dir() = File(app.filesDir, "seasons").apply { mkdirs() }
    private fun copy(name: String?, text: String) { val f = File(dir(), name ?: "copy-${System.currentTimeMillis()}.json"); val t = File(dir(), "new.tmp"); t.writeText(text); t.renameTo(f); copies().drop(10).forEach { it.first.delete() } }
    /** Before a new Grand Prix starts over this one: the old season stays as a copy (MY PHONES brings it back). */
    fun keep() = copy(null, save())
    fun copies(): List<Pair<File, Card>> = (dir().listFiles() ?: emptyArray()).filter { it.name.startsWith("copy-") }.sortedByDescending { it.name }.mapNotNull { f -> try { f to Card(f.readText()) } catch (e: Exception) { null } }
    /** A kept season comes back; the present one becomes a copy in its place. */
    fun bringBack(f: File) { val k = try { Card(f.readText()).takeIf { sane(it) } } catch (e: Exception) { null } ?: return; val n = now(); copy(null, save()); take(k, Twin.bump(Twin.join(n.clock, k.o.getString("clock")), Nearby.myId(app))); f.delete() }
}
