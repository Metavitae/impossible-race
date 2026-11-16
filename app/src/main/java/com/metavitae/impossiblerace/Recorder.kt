package com.metavitae.impossiblerace

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore

/**
 * The game's own RECORD button (founder, Nov 15: the 8T's own screen recorder gave him nothing to film with).
 * Records the screen plus the microphone (the room and the game's sound) straight into the phone's gallery:
 * Movies › Six Suns GP. Android asks once per recording ("start recording?"), that is the system's rule.
 */
class RecService : Service() {
    companion object {
        @Volatile var running = false; private set
        @Volatile var startedAt = 0L; private set
        /** Called on the main thread when a recording is saved (true) or failed (false). */
        var onDone: ((Boolean) -> Unit)? = null
        const val REQ = 77
        private const val CH = "rec"

        /** Ask Android for the screen (the system's own dialog); the answer comes back to the activity's onActivityResult. */
        fun ask(a: Activity) {
            val mpm = a.getSystemService(MediaProjectionManager::class.java)
            @Suppress("DEPRECATION") a.startActivityForResult(mpm.createScreenCaptureIntent(), REQ)
        }
        fun begin(c: Context, code: Int, data: Intent) {
            c.startForegroundService(Intent(c, RecService::class.java).putExtra("code", code).putExtra("data", data))
        }
        fun end(c: Context) { c.startService(Intent(c, RecService::class.java).putExtra("stop", true)) }
    }

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var rec: MediaRecorder? = null
    private var pfd: ParcelFileDescriptor? = null
    private var uri: Uri? = null
    private val ui = Handler(Looper.getMainLooper())

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i == null || i.getBooleanExtra("stop", false)) { finish(true); return START_NOT_STICKY }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Recording", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, CH).setContentTitle("Six Suns GP is recording").setSmallIcon(android.R.drawable.presence_video_online).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) else startForeground(1, n)
        try { start(i.getIntExtra("code", 0), @Suppress("DEPRECATION") i.getParcelableExtra("data")!!) }
        catch (e: Exception) { android.util.Log.e("RecService", "start failed", e); finish(false) }
        return START_NOT_STICKY
    }

    private fun start(code: Int, data: Intent) {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val p = mpm.getMediaProjection(code, data) ?: throw IllegalStateException("no projection")
        projection = p
        p.registerCallback(object : MediaProjection.Callback() { override fun onStop() { ui.post { finish(true) } } }, ui)
        // size: the screen, landscape, scaled so the long side is at most 1920 (every phone's encoder takes that), even numbers
        // the REAL screen size (displayMetrics leaves out the system bar: the video came out squashed with the bar showing, Nov 15)
        val m = resources.displayMetrics
        val real = android.util.DisplayMetrics(); @Suppress("DEPRECATION") getSystemService(DisplayManager::class.java).getDisplay(android.view.Display.DEFAULT_DISPLAY).getRealMetrics(real)
        val bw = maxOf(real.widthPixels, real.heightPixels); val bh = minOf(real.widthPixels, real.heightPixels)
        val k = minOf(1f, 1920f / bw)
        val w = ((bw * k).toInt() / 16) * 16; val h = ((bh * k).toInt() / 16) * 16
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "Six Suns GP " + java.text.SimpleDateFormat("yyyy-MM-dd HH.mm.ss", java.util.Locale.US).format(java.util.Date()) + ".mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Six Suns GP")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val u = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: throw IllegalStateException("no gallery")
        uri = u
        val fd = contentResolver.openFileDescriptor(u, "w") ?: throw IllegalStateException("no file")
        pfd = fd
        val mic = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
        if (mic) r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setVideoSource(MediaRecorder.VideoSource.SURFACE)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
        r.setVideoSize(w, h); r.setVideoFrameRate(30); r.setVideoEncodingBitRate(12_000_000)
        if (mic) { r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC); r.setAudioSamplingRate(44100); r.setAudioEncodingBitRate(160_000) }
        r.setOutputFile(fd.fileDescriptor)
        r.prepare()
        rec = r
        display = p.createVirtualDisplay("six-suns-rec", w, h, m.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, null)
        r.start()
        running = true; startedAt = System.currentTimeMillis()
    }

    private fun finish(ok: Boolean) {
        if (!running && rec == null && projection == null) { stopSelf(); return }
        var saved = ok
        try { rec?.stop() } catch (e: Exception) { saved = false }   // stop() throws when nothing was recorded
        try { rec?.release() } catch (_: Exception) {}
        rec = null
        try { display?.release() } catch (_: Exception) {}
        display = null
        val p = projection; projection = null
        try { p?.stop() } catch (_: Exception) {}
        try { pfd?.close() } catch (_: Exception) {}
        pfd = null
        uri?.let { u ->
            if (saved) contentResolver.update(u, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            else try { contentResolver.delete(u, null, null) } catch (_: Exception) {}
        }
        uri = null
        running = false
        if (Build.VERSION.SDK_INT >= 33) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
        stopSelf()
        val cb = onDone; ui.post { cb?.invoke(saved) }
    }

    override fun onDestroy() { if (running) finish(true); super.onDestroy() }
}
