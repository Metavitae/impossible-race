package com.metavitae.impossiblerace

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A race diary on the phone: Download/ImpossibleRace/<folder>/<time>_<name>.txt,
 * so CC can read afterwards exactly how a race went (laps, pickups, hits, spins).
 */
class Diary(private val ctx: Context, private val folder: String, name: String) {
    private val sb = StringBuilder()
    private var uri: Uri? = null
    private val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
    private val fileName = "${stamp}_$name.txt"

    fun line(s: String) { synchronized(sb) { sb.append(s).append('\n') } }

    /** Writes everything so far (overwrites the same file each time). */
    fun save() {
        if (BuildConfig.PLAY) return   // the Google Play edition leaves no diaries on the phone
        try {
            val r = ctx.contentResolver
            if (uri == null) {
                val v = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/${BuildConfig.FILES}/$folder")
                }
                uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
            }
            val u = uri ?: return
            val text = synchronized(sb) { sb.toString() }
            r.openOutputStream(u, "wt")?.use { it.write(text.toByteArray()) }
        } catch (e: Throwable) { /* a diary must never stop the race */ }
    }
}
