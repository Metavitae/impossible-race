package com.metavitae.impossiblerace

import android.content.Context

/** The player's settings for sounds and effects (founder, Nov 11), from the SETTINGS panel on the home screen. */
object Settings {
    private fun p(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
    /** Volumes 0..1. */
    fun fx(c: Context) = p(c).getFloat("fx", 1f)
    fun engines(c: Context) = p(c).getFloat("engines", 1f)
    fun voices(c: Context) = p(c).getFloat("voices", 1f)
    fun voicesOn(c: Context) = p(c).getBoolean("voicesOn", true)
    /** Every piece of music: the opening, the films' orchestra, the fanfares, the credits. (Before 0.61 there was only an on/off for the opening.) */
    fun musicVol(c: Context) = p(c).getFloat("musicVol", if (p(c).getBoolean("music", true)) 1f else 0f)
    /** The narrator of the films and the story (before 0.61 he shared the commentators' volume). */
    fun narrator(c: Context) = p(c).getFloat("narrator", voices(c))
    /** Vibration, 0 = off (screen races only, see Buzz). */
    fun buzzHits(c: Context) = p(c).getFloat("buzzHits", 0.7f)
    fun buzzTouches(c: Context) = p(c).getFloat("buzzTouches", 0.4f)
    /** The narrator's words on screen (films, story, ending): on by default; BIG = larger letters (an accessibility setting, Nov 23). */
    fun subtitles(c: Context) = p(c).getBoolean("subtitles", true)
    fun bigSubtitles(c: Context) = p(c).getBoolean("bigSubtitles", false)
    /** The subtitle text size for a screen's normal size (sp). */
    fun subSize(c: Context, normal: Float) = if (bigSubtitles(c)) normal * 1.45f else normal
    /** Effects that can be too much for some people: flashes on hits, the camera shake, the speed lines. */
    fun flashes(c: Context) = p(c).getBoolean("flashes", true)
    fun shake(c: Context) = p(c).getBoolean("shake", true)
    fun speedLines(c: Context) = p(c).getBoolean("speedLines", true)
    /** Share my race on this wifi so another phone can watch it live (the two-phone link). */
    /** The player's avatar (founder's two pilot sketches): false = the woman, true = the man. */
    fun share(c: Context) = p(c).getBoolean("share", true) && Age.watch(c)
    /** The name the other phones see (founder, Nov 15: "the name fix for everyone"); empty = not chosen yet. */
    fun name(c: Context): String = p(c).getString("name", "") ?: ""
    fun setName(c: Context, v: String) = p(c).edit().putString("name", v.trim().take(12)).apply()
    /** What goes over the wifi: the nickname typed in SETTINGS, or else the pilot's own name. Nobody has to type one (founder, Dec 23). */
    /** Without a grown-up's yes a child's phone says only the character's name (Age). */
    fun shownName(c: Context): String = nick(c).ifBlank { PilotNames.MINE }
    /** Only a typed nickname, or nothing: a friend who joins without one gets the name of the pilot they fly (Link.Seats). */
    fun nick(c: Context): String = if (Age.names(c)) name(c) else ""
    fun set(c: Context, key: String, v: Float) = p(c).edit().putFloat(key, v).apply()
    fun set(c: Context, key: String, v: Boolean) = p(c).edit().putBoolean(key, v).apply()
}
