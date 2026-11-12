package com.metavitae.impossiblerace

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.concurrent.thread

/**
 * The testers' edition only (Kithe VIP Circle, the same server and the same codes as Handloft and Moonbook; founder
 * 2026-11-12: "the database just needs for us to be included"). One code per person: the 5 letters after "SG-" are the
 * person, so their Handloft or Moonbook code works here too. One phone per code.
 *
 * The report: one short line per race (mode, Sun, room or screen, place, laps, times, hull) plus phone model, Android,
 * battery and its heat. Never sent: pictures, the camera, the room, names, where the phone is. About once a day on
 * Wi-Fi, plus "Tell us what you think" on Home.
 */
object Tester {
    private const val API = "https://divgldlowyrootqthwnb.supabase.co/rest/v1/rpc/"
    private const val KEY = "sb_publishable_dYayObHWmIMX4uN_OPsT7g_SaMwn6xi"
    const val APP = "sixsuns"
    private const val DAY_MS = 20L * 60 * 60 * 1000
    /** The deal: race on 15 different days and send your thoughts once = the finished game, free. */
    const val DEAL_DAYS = 15
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var sending = false

    private fun prefs(c: Context) = c.getSharedPreferences("tester", Context.MODE_PRIVATE)
    private fun today() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun code(c: Context): String = prefs(c).getString("code", "") ?: ""
    fun consented(c: Context) = prefs(c).getBoolean("consented", false)
    fun off(c: Context) = prefs(c).getBoolean("off", false)
    /** Lab and beta: always. Testers' edition: with a code, consent, and not switched off. */
    fun allowed(c: Context) = !BuildConfig.TESTER || (code(c).isNotEmpty() && consented(c) && !off(c))
    fun agree(c: Context) = prefs(c).edit().putBoolean("consented", true).apply()
    fun thoughtsSent(c: Context) = prefs(c).getBoolean("thoughtsSent", false)
    fun days(c: Context): Set<String> = prefs(c).getStringSet("days", emptySet()) ?: emptySet()
    fun latest(c: Context): String = prefs(c).getString("latest", "") ?: ""
    fun newer(c: Context): Boolean = newer(latest(c), BuildConfig.VERSION_NAME)

    fun newer(a: String, b: String): Boolean {
        val x = a.split(".").map { it.toIntOrNull() ?: 0 }; val y = b.split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) { val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }; if (d != 0) return d > 0 }
        return false
    }

    private fun phoneId(c: Context): String = prefs(c).getString("phone", null) ?: UUID.randomUUID().toString().also { prefs(c).edit().putString("phone", it).apply() }

    private fun call(fn: String, body: JSONObject): String {
        val conn = URL(API + fn).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"; conn.connectTimeout = 15000; conn.readTimeout = 15000; conn.doOutput = true
            conn.setRequestProperty("apikey", KEY); conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            if (conn.responseCode !in 200..299) throw IllegalStateException("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().readText()
        } finally { conn.disconnect() }
    }

    /** "ok", "unknown", "off", "full" (already on another phone) or "net" (no internet). */
    fun claim(c: Context, typed: String, done: (String) -> Unit) {
        val five = typed.trim().uppercase(Locale.US).replace(Regex("[^A-Z0-9]"), "").takeLast(5)
        val code = "SG-$five"
        val app = c.applicationContext
        thread {
            val r = if (five.length < 5) "unknown" else runCatching {
                call("claim_code", JSONObject().put("p_code", code).put("p_phone", phoneId(app)).put("p_model", "${Build.MANUFACTURER} ${Build.MODEL}").put("p_app", APP)).trim('"', ' ', '\n')
            }.getOrDefault("net")
            if (r == "ok") prefs(app).edit().putString("code", code).putBoolean("off", false).apply()
            main.post { done(r) }
        }
    }

    /** One race, called from the race record (RaceActivity.recordResult). Kept on the phone until the next report. */
    fun noteRace(c: Context, race: JSONObject) {
        if (!BuildConfig.TESTER) return
        val p = prefs(c)
        val list = runCatching { JSONArray(p.getString("races", "[]")) }.getOrDefault(JSONArray())
        if (list.length() < 200) list.put(race.put("day", today()))
        val days = HashSet(days(c)).apply { if (race.optDouble("time", 0.0) >= 30.0) add(today()) }
        p.edit().putString("races", list.toString()).putStringSet("days", days).apply()
    }

    /** The newest version, asked when Home opens (at most every 30 minutes). */
    fun checkLatest(c: Context, then: () -> Unit = {}) {
        if (!BuildConfig.TESTER) return
        val p = prefs(c); val now = System.currentTimeMillis()
        if (now - p.getLong("latestAskedAt", 0L) < 30L * 60 * 1000) return
        p.edit().putLong("latestAskedAt", now).apply()
        val app = c.applicationContext
        thread {
            runCatching { call("latest_version", JSONObject().put("p_app", APP)).trim('"', ' ', '\n') }
                .getOrNull()?.takeIf { it.isNotEmpty() && it != "null" }?.let { prefs(app).edit().putString("latest", it).apply(); main.post(then) }
        }
    }

    /** About once a day when Home opens: on Wi-Fi, or on mobile data after 3 days without Wi-Fi. */
    fun maybeDaily(c: Context) {
        if (!BuildConfig.TESTER || code(c).isEmpty() || !consented(c)) return
        val since = System.currentTimeMillis() - prefs(c).getLong("lastAt", 0L)
        if (since < DAY_MS) return
        val net = runCatching { c.getSystemService(ConnectivityManager::class.java)?.let { it.getNetworkCapabilities(it.activeNetwork) } }.getOrNull()
        if (net?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true && since < 3 * 24 * 60 * 60 * 1000L) return
        send(c, "daily", "") {}
    }

    /** Sends a report now; done(true) when it arrived. The races go only once. */
    fun send(c: Context, kind: String, note: String, done: (Boolean) -> Unit) {
        if (!BuildConfig.TESTER || code(c).isEmpty() || sending) { done(false); return }
        sending = true
        val app = c.applicationContext
        thread {
            val ok = runCatching {
                val races = prefs(app).getString("races", "[]") ?: "[]"
                val bat = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val body = JSONObject()
                    .put("phone", "${Build.MANUFACTURER} ${Build.MODEL}").put("android", Build.VERSION.RELEASE)
                    .put("language", Locale.getDefault().language)
                    .put("races", JSONArray(races))
                    .put("days_used", JSONArray(days(app).sorted()))
                    .put("battery_pct", bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1)
                    .put("battery_c", (bat?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0)
                val r = JSONObject(call("send_report", JSONObject().put("p_code", code(app)).put("p_phone", phoneId(app)).put("p_app", APP)
                    .put("p_version", BuildConfig.VERSION_NAME).put("p_kind", kind).put("p_body", body).put("p_note", note.take(3900))))
                val e = prefs(app).edit().putString("latest", r.optString("latest", ""))
                if (!r.optBoolean("active", true)) e.putBoolean("off", true)
                if (r.optBoolean("ok")) {
                    e.putLong("lastAt", System.currentTimeMillis())
                    // keep any race that finished while this was on its way
                    val now = runCatching { JSONArray(prefs(app).getString("races", "[]")) }.getOrDefault(JSONArray())
                    val left = JSONArray(); for (i in JSONArray(races).length() until now.length()) left.put(now.get(i))
                    e.putString("races", left.toString())
                    if (kind == "feedback") e.putBoolean("thoughtsSent", true)
                }
                e.apply()
                r.optBoolean("ok")
            }.getOrDefault(false)
            sending = false
            main.post { done(ok) }
        }
    }
}
