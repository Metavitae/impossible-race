package com.metavitae.impossiblerace

import android.content.Context
import java.util.Locale

/**
 * The game's language (founder, Dec 25: the Spanish text). The code keeps its English sentences; tr("…") gives the Spanish one from
 * es.txt when the game is in Spanish, or the English itself (also when a sentence is missing there). Values go in as {0}, {1}.
 * The phone's language decides, until the player picks one in SETTINGS.
 */
object L {
    @Volatile private var words: Map<String, String>? = null
    val spanish get() = words != null
    private fun p(c: Context) = c.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
    /** "" = as the phone, "en", "es". */
    fun chosen(c: Context): String = p(c).getString("language", "") ?: ""
    fun choose(c: Context, l: String) { p(c).edit().putString("language", l).apply(); start(c) }
    fun start(c: Context) {
        val l = chosen(c).ifEmpty { android.content.res.Resources.getSystem().configuration.locales[0].language }
        if (l != "es") words = null else if (words == null) words = read()
    }
    private fun read(): Map<String, String> = try {
        val m = HashMap<String, String>(1400)
        L::class.java.getResourceAsStream("/es.txt")!!.bufferedReader().forEachLine { s ->
            val i = if (s.startsWith("#")) -1 else s.indexOf(" => ")
            if (i > 0) m[s.substring(0, i).replace("\\n", "\n")] = s.substring(i + 4).replace("\\n", "\n") }
        m
    } catch (e: Exception) { android.util.Log.w("SixSuns", "es.txt: $e"); emptyMap() }
    fun of(s: String): String = words?.get(s) ?: s
    /** Where the narrator's and the commentators' recordings are (founder, Dec 27: Spanish voices). The Spanish timing.json keeps the English sentences, as tr() and the films' plan look for them. */
    val narration get() = if (spanish) "narration_es" else "narration"
    val voices get() = if (spanish) "voices_es" else "voices"
    fun locale(): Locale = if (spanish) Locale("es", "MX") else Locale.US
}

/** The sentence in the player's language. */
fun tr(s: String): String = L.of(s)
/** The same with values: tr("Race {0} of {1}", 3, 30). */
fun tr(s: String, vararg v: Any?): String {
    val t = L.of(s); val b = StringBuilder(t.length + 24); var i = 0
    while (i < t.length) {
        if (t[i] == '{' && i + 2 < t.length && t[i + 2] == '}' && t[i + 1].isDigit()) { b.append(v.getOrNull(t[i + 1] - '0')); i += 3 } else b.append(t[i++])
    }
    return b.toString()
}
