package com.metavitae.impossiblerace

import android.content.Context
import android.net.wifi.WifiManager
import com.metavitae.impossiblerace.engine.Race
import com.metavitae.impossiblerace.engine.Track
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Socket
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Watch by link (founder, Nov 11): the racing phone serves a small web page on the bar's wifi.
 * Any phone (iPhones too) or the bar's TV opens http://<this phone>:8080 in a browser (a QR code shows the link)
 * and watches the race live in 3D, the whole track, its own camera. Nothing leaves the local wifi.
 *   /           the page (assets/web/watch.html, drawn with three.js)
 *   /three.js   the 3D library
 *   /track      the track once: both edges, sampled along the lap, with each piece's floor
 *   /ship/   the six painted ships (body, size, picture)
 *   /state      where everyone is now (the page asks ~8 times a second)
 */
class WebWatch(private val ctx: Context, private val track: Track, private val raceNow: () -> Race, private val title: String) {
    private val names = Age.names(ctx)
    private val server = try { ServerSocket(PORT) } catch (e: Exception) { null }
    private val pool = Executors.newFixedThreadPool(4)
    @Volatile private var running = server != null
    val ok get() = server != null
    private val trackJson: String by lazy { buildTrack() }

    init {
        if (server != null) Thread {
            while (running) { try { val s = server.accept(); pool.execute { handle(s) } } catch (e: Exception) { } }
        }.apply { isDaemon = true; start() }
    }
    fun stop() { running = false; try { server?.close() } catch (e: Exception) { }; pool.shutdownNow() }

    /** The link to show (and to put in the QR code). */
    fun url(): String? = ip()?.let { "http://$it:$PORT" }
    private fun ip(): String? = try {
        @Suppress("DEPRECATION") val a = (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).connectionInfo.ipAddress
        if (a == 0) Near.places().firstOrNull()?.second?.address?.hostAddress   // this phone shares its own hotspot
        else String.format(Locale.US, "%d.%d.%d.%d", a and 0xff, (a shr 8) and 0xff, (a shr 16) and 0xff, (a shr 24) and 0xff)
    } catch (e: Exception) { null }

    /** The TV page in the game's language. */
    private fun page(h: String) = if (!L.spanish) h else h.replace(" LIVE · <", " EN VIVO · <").replace(">LAP 1<", ">VUELTA 1<").replace("'LAP '", "'VUELTA '")
        .replace("Drag to look around · pinch or scroll to zoom · double-tap to follow the leader", "Arrastra para mirar · pellizca o usa la rueda para acercarte · toca dos veces para seguir al primer lugar")
        .replace("Waiting for the race…", "Esperando la carrera…")

    private fun handle(s: Socket) {
        try {
            s.soTimeout = 4000
            val r = BufferedReader(InputStreamReader(s.getInputStream()))
            val path = (r.readLine() ?: "").split(' ').getOrElse(1) { "/" }.substringBefore('?')
            val (type, body) = when (path) {
                "/", "/index.html" -> "text/html; charset=utf-8" to asset("web/watch.html").let { page(it) }.replace("{{TITLE}}", title)
                "/three.js" -> "application/javascript" to null
                "/track" -> "application/json" to trackJson
                "/state" -> "application/json" to state()
                else -> SHIP.matchEntire(path)?.let { (if (path.endsWith("webp")) "image/webp" else "application/octet-stream") to null } ?: ("text/plain" to "not here")
            }
            val out = s.getOutputStream()
            val bytes = body?.toByteArray() ?: ctx.assets.open(if (path == "/three.js") "web/three.min.js" else "ships/" + path.removePrefix("/ship/")).use { it.readBytes() }
            out.write(("HTTP/1.1 200 OK\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\nCache-Control: no-store\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n").toByteArray())
            out.write(bytes); out.flush()
        } catch (e: Exception) { } finally { try { s.close() } catch (e: Exception) { } }
    }
    private fun asset(p: String) = ctx.assets.open(p).bufferedReader().readText()

    private fun f(x: Float) = String.format(Locale.US, "%.4f", x)
    private fun buildTrack(): String {
        val L = track.length(); val n = (L / 0.0175f).toInt().coerceIn(200, 4000)
        val sb = StringBuilder("{\"len\":${f(L)},\"floors\":[")
        sb.append(Palette.floors.joinToString(",") { c -> "\"#%02x%02x%02x\"".format((c[0] * 255).toInt(), (c[1] * 255).toInt(), (c[2] * 255).toInt()) })
        sb.append("],\"pts\":[")
        for (i in 0..n) {
            val s0 = L * i / n; val a = track.pose(s0, -Track.HALF_W); val b = track.pose(s0, Track.HALF_W)
            if (i > 0) sb.append(',')
            sb.append("[${f(a[0])},${f(a[1])},${f(a[2])},${f(b[0])},${f(b[1])},${f(b[2])},${track.drawFloorAt(s0)}]")
        }
        sb.append("]}"); return sb.toString()
    }
    private fun hex(c: FloatArray) = "\"#%02x%02x%02x\"".format((c[0] * 255).toInt().coerceIn(0, 255), (c[1] * 255).toInt().coerceIn(0, 255), (c[2] * 255).toInt().coerceIn(0, 255))
    private fun state(): String {
        val r = raceNow()
        val sb = StringBuilder("{\"lap\":${r.lapsDone + 1},\"laps\":${r.raceLaps},\"ships\":[")
        val ord = r.order(); var first = true
        for ((i, rv) in ord.withIndex()) {
            val me = rv == null
            val s0 = if (me) r.s else rv!!.s; val off = if (me) r.off else rv!!.off; val drop = if (me) r.low() else rv!!.low(track)
            val q = track.pose(s0, off)
            if (!first) sb.append(','); first = false
            val name = if (me) "PILOT" else (if (names || !rv!!.friend) rv!!.name else PilotNames.of(rv.who(), rv.second)).substringBefore(' ').uppercase()
            val out = if (me) r.out else rv!!.out
            sb.append("{\"n\":\"$name\",\"c\":${hex(if (me) com.metavitae.impossiblerace.engine.Rival.colorOf(r.me) else rv!!.color)},\"p\":${i + 1},\"me\":$me,\"k\":\"${shipKey(if (me) r.me else rv!!.who())}\",\"out\":$out,\"x\":${f(q[0])},\"y\":${f(q[1] - drop)},\"z\":${f(q[2])},\"h\":${f(q[3])}}")
        }
        sb.append("],\"things\":[")
        val th = r.things.toTypedArray(); first = true
        for (t in th.take(60)) { val q = track.pose(t.s, t.off); if (!first) sb.append(','); first = false
            sb.append("{\"c\":${hex(Palette.item(t.kind))},\"x\":${f(q[0])},\"y\":${f(q[1])},\"z\":${f(q[2])},\"r\":${t.isRocket()}}") }
        sb.append("]}"); return sb.toString()
    }

    companion object {
        const val PORT = 8080
        /** The painted ships of the race, for the page: /ship/rival0.mesh, .txt, .webp */
        private val SHIP = Regex("/ship/(ship|rival[0-4])\\.(mesh|txt|webp)")
        /** A QR code of the link, as a bitmap (zxing). */
        fun qr(text: String, size: Int): android.graphics.Bitmap? = try {
            val m = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, size, size)
            val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
            for (x in 0 until size) for (y in 0 until size) bmp.setPixel(x, y, if (m[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
            bmp
        } catch (e: Exception) { null }
    }
}
