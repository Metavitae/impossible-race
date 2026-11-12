package com.metavitae.impossiblerace

import android.content.Context
import com.metavitae.impossiblerace.engine.Cosmos
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Saved races (founder, Nov 12: "soon enough someone will ask for saved races so they could film them").
 * Every race keeps the same messages it sends on the wifi for watchers (Link.encode, 15 a second) in a file;
 * playing the file back feeds WATCH IN THE ROOM / ON THE SCREEN exactly like a live race. The last 20 are kept.
 * File: records of [ms since start: int][length: unsigned short][message bytes].
 */
object Replay {
    private const val KEEP = 20
    fun dir(c: Context) = File(c.filesDir, "replays").apply { mkdirs() }

    class Recorder(c: Context) {
        private val folder = dir(c)
        private val f = File(folder, "race-${System.currentTimeMillis()}.ssr")
        private val out = try { DataOutputStream(BufferedOutputStream(FileOutputStream(f), 1 shl 16)) } catch (e: Exception) { null }
        private val t0 = System.currentTimeMillis(); private var n = 0; private var closed = false
        fun add(bytes: ByteArray) {
            if (closed || bytes.size > 65535) return
            try { out?.run { writeInt((System.currentTimeMillis() - t0).toInt()); writeShort(bytes.size); write(bytes) }; n++ } catch (e: Exception) { }
        }
        fun close() {
            if (closed) return; closed = true
            try { out?.close() } catch (e: Exception) { }
            if (n < 15 * 20) f.delete()   // under about 20 s of racing: not worth keeping
            folder.listFiles { x -> x.name.endsWith(".ssr") }?.sortedByDescending { it.lastModified() }?.drop(KEEP)?.forEach { it.delete() }
        }
    }

    data class Saved(val file: File, val meta: Link.Meta, val seconds: Int, val title: String)

    fun list(c: Context): List<Saved> {
        val fmt = java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.US)
        return dir(c).listFiles { x -> x.name.endsWith(".ssr") }?.sortedByDescending { it.lastModified() }?.mapNotNull { f ->
            try {
                DataInputStream(BufferedInputStream(FileInputStream(f))).use { i ->
                    i.readInt(); val first = ByteArray(i.readUnsignedShort()); i.readFully(first)
                    val m = Link.meta(first) ?: return@mapNotNull null
                    var last = 0
                    try { while (true) { last = i.readInt(); i.skipBytes(i.readUnsignedShort()) } } catch (e: EOFException) { }
                    val where = if (m.planet >= 0) Cosmos.planet(m.planet).title() else Cosmos.SUNS[m.sun.coerceIn(0, 5)].name + " · free track"
                    val s = last / 1000
                    Saved(f, m, s, "$where · ${fmt.format(java.util.Date(f.lastModified()))} · ${s / 60}:${String.format(java.util.Locale.US, "%02d", s % 60)}")
                }
            } catch (e: Exception) { null }
        } ?: emptyList()
    }

    /** Plays a saved race as if it were live on the wifi; at the end it holds 6 s, then plays again (another take). */
    class Player(file: File) : Link.Feed {
        @Volatile override var latest: ByteArray? = null
        @Volatile override var latestAt = 0L
        override val from: java.net.InetAddress? = null
        @Volatile private var running = true
        private val th = Thread {
            val recs = ArrayList<Pair<Int, ByteArray>>()
            try {
                DataInputStream(BufferedInputStream(FileInputStream(file))).use { i ->
                    while (true) { val t = i.readInt(); val b = ByteArray(i.readUnsignedShort()); i.readFully(b); recs.add(t to b) }
                }
            } catch (e: Exception) { }
            try {
                while (running && recs.isNotEmpty()) {
                    val start = System.currentTimeMillis()
                    for ((t, b) in recs) {
                        if (!running) break
                        val wait = start + t - System.currentTimeMillis(); if (wait > 0) Thread.sleep(wait)
                        latest = b; latestAt = System.currentTimeMillis()
                    }
                    var k = 0; while (running && k < 60) { Thread.sleep(100); latestAt = System.currentTimeMillis(); k++ }
                }
            } catch (e: InterruptedException) { }
        }.apply { isDaemon = true; start() }
        override fun stop() { running = false }
    }
}
