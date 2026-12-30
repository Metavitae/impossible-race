package com.metavitae.impossiblerace

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * UPDATE on NEW VERSION (tester build only, founder, Handloft Oct 29; Six Suns GP Nov 12: "update the testers' phones without making them reinstall"):
 * downloads the newest Six Suns GP Test from the install page's public GitHub release (same name every version) and opens
 * Android's own installer over this one, so the code, the Grand Prix and the settings stay. Android asks once to let Handloft
 * Test install apps; after that it is one tap on Android's "Update".
 */
object Updater {
    private const val URL_APK = "https://github.com/Metavitae/sixsuns-test/releases/latest/download/SixSunsGP-Test.apk"
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var busy = false

    fun start(a: Activity, say: (String) -> Unit) {
        if (busy) return
        // the first time: Android's "Install unknown apps" switch for Six Suns GP Test; UPDATE again after turning it on
        if (!a.packageManager.canRequestPackageInstalls()) {
            say("Turn on \"Allow from this source\", come back, and tap UPDATE again.")
            runCatching { a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${a.packageName}"))) }
            return
        }
        busy = true
        val app = a.applicationContext
        val file = File(File(app.cacheDir, "updates").apply { mkdirs() }, "SixSunsGP-Test.apk")
        Thread {
            val result = runCatching {
                val conn = URL(URL_APK).openConnection() as HttpURLConnection
                try {
                    conn.connectTimeout = 15000; conn.readTimeout = 30000; conn.instanceFollowRedirects = true
                    if (conn.responseCode !in 200..299) throw IllegalStateException("HTTP ${conn.responseCode}")
                    val total = conn.contentLengthLong
                    var got = 0L; var shown = -1
                    conn.inputStream.use { inp -> file.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = inp.read(buf); if (n < 0) break
                            out.write(buf, 0, n); got += n
                            val pct = if (total > 0) (got * 100 / total).toInt() else -1
                            if (pct >= 0 && pct / 10 != shown) { shown = pct / 10; main.post { say("Downloading… $pct%") } }
                        }
                    } }
                } finally { conn.disconnect() }
                // only a real, newer Six Suns GP Test goes to the installer
                val info = app.packageManager.getPackageArchiveInfo(file.path, 0) ?: throw IllegalStateException("not an app")
                if (info.packageName != app.packageName) throw IllegalStateException("another app")
                if (!Tester.newer(info.versionName ?: "", BuildConfig.VERSION_NAME)) "same"
                else "ok"
            }
            main.post {
                busy = false
                when (result.getOrNull()) {
                    "ok" -> {
                        say("Tap Update on Android's screen.")
                        val uri = FileProvider.getUriForFile(app, "${app.packageName}.updates", file)
                        runCatching { a.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                            .onFailure { say("The installer didn't open. Use the Drive folder this time.") }
                    }
                    "same" -> say("The newest version isn't ready yet. Try again in a few minutes.")
                    else -> say("Not downloaded: no internet? Try again later.")
                }
            }
        }.start()
    }
}
