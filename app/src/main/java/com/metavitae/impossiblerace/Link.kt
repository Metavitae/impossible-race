package com.metavitae.impossiblerace

import android.content.Context
import android.net.wifi.WifiManager
import com.metavitae.impossiblerace.engine.Item
import com.metavitae.impossiblerace.engine.Race
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.util.concurrent.Executors

/**
 * The two-phone link, step 1 (founder, Nov 11): a racing phone shares its race on the wifi, 15 times a second;
 * a watching phone in the same place shows it live, the whole track, with its own free camera.
 * Plain UDP broadcast on the local network: nothing leaves the room, no accounts, no server.
 * One packet carries everything: what race it is (track seed, size, Sun, planet) and where everything is right now.
 */
object Link {
    const val PORT = 47611
    private const val MAGIC = 0x53534750   // "SSGP"

    /** What race it is: enough for the watching phone to build the same track and sky. */
    data class Meta(val seed: Long, val sizeM: Float, val sun: Int, val planet: Int, val laps: Int, val rivals: Int, val host: String)

    // ---------- the racing phone ----------
    class Sender(ctx: Context) {
        private val io = Executors.newSingleThreadExecutor()
        private val sock = try { DatagramSocket().apply { broadcast = true } } catch (e: Exception) { null }
        private val to: InetAddress = broadcastAddress(ctx)
        fun send(bytes: ByteArray) { val s = sock ?: return; io.execute { try { s.send(DatagramPacket(bytes, bytes.size, to, PORT)) } catch (e: Exception) { } } }
        fun close() { io.shutdown(); try { sock?.close() } catch (e: Exception) { } }
    }

    // ---------- the watching phone ----------
    class Listener(ctx: Context) {
        private val lock = try { (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).createMulticastLock("ssgp").apply { setReferenceCounted(false); acquire() } } catch (e: Exception) { null }
        private val sock = try { DatagramSocket(null).apply { reuseAddress = true; broadcast = true; soTimeout = 500; bind(java.net.InetSocketAddress(PORT)) } } catch (e: Exception) { null }
        @Volatile var latest: ByteArray? = null; @Volatile var latestAt = 0L; @Volatile private var running = true
        val ok get() = sock != null
        private val th = Thread {
            val buf = ByteArray(4096)
            while (running) {
                try { val p = DatagramPacket(buf, buf.size); sock?.receive(p) ?: break
                    if (p.length > 8 && ByteBuffer.wrap(p.data, 0, 4).int == MAGIC) { latest = p.data.copyOf(p.length); latestAt = System.currentTimeMillis() }
                } catch (e: Exception) { }
            }
        }.apply { isDaemon = true; start() }
        fun stop() { running = false; try { sock?.close() } catch (e: Exception) { }; try { lock?.release() } catch (e: Exception) { } }
    }

    fun broadcastAddress(ctx: Context): InetAddress = try {
        @Suppress("DEPRECATION") val d = (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).dhcpInfo
        val b = (d.ipAddress and d.netmask) or d.netmask.inv()
        InetAddress.getByAddress(ByteArray(4) { k -> (b shr (k * 8)).toByte() })
    } catch (e: Exception) { InetAddress.getByName("255.255.255.255") }

    // ---------- the packet ----------
    fun encode(r: Race, m: Meta): ByteArray {
        val b = ByteBuffer.allocate(2048)
        b.putInt(MAGIC); b.put(1)
        b.putLong(m.seed); b.putFloat(m.sizeM); b.put(m.sun.toByte()); b.put(m.planet.toByte()); b.put(m.laps.toByte()); b.put(r.rivals.size.toByte())
        val hn = m.host.take(24).toByteArray(); b.put(hn.size.toByte()); b.put(hn)
        b.putFloat(r.time)
        ship(b, r.s, r.off, r.v, r.drop, r.spinT, r.lane, r.lapsDone, r.out, r.finishTime)
        for (rv in r.rivals) ship(b, rv.s, rv.off, rv.v, rv.drop, rv.spinT, rv.lane, rv.lapsDone, rv.out, rv.finishTime)
        val th = r.things.toTypedArray().take(48); b.put(th.size.toByte())
        for (t in th) { b.put(t.kind.ordinal.toByte()); b.put(t.owner.ordinal.toByte()); b.putFloat(t.s); b.putFloat(t.off); b.put(if (t.stopped) 1 else 0) }
        val pk = r.pickups; b.put(pk.size.coerceAtMost(255).toByte()); var bits = 0; var nb = 0
        for ((i, p) in pk.withIndex()) { if (i >= 255) break; if (p.taken) bits = bits or (1 shl nb); nb++; if (nb == 8) { b.put(bits.toByte()); bits = 0; nb = 0 } }
        if (nb > 0) b.put(bits.toByte())
        val bl = r.blasts.toTypedArray().take(8); b.put(bl.size.toByte()); for (x in bl) { b.putFloat(x[0]); b.putFloat(x[1]); b.putFloat(x[2]) }
        return b.array().copyOf(b.position())
    }
    private fun ship(b: ByteBuffer, s: Float, off: Float, v: Float, drop: Float, spin: Float, lane: Int, laps: Int, out: Boolean, fin: Float) {
        b.putFloat(s); b.putFloat(off); b.putFloat(v); b.putFloat(drop); b.putFloat(spin); b.put(lane.toByte()); b.put(laps.toByte()); b.put(if (out) 1 else 0); b.putFloat(fin)
    }

    fun meta(bytes: ByteArray): Meta? = try {
        val b = ByteBuffer.wrap(bytes); b.int; b.get()
        val seed = b.long; val size = b.float; val sun = b.get().toInt(); val planet = b.get().toInt(); val laps = b.get().toInt(); val n = b.get().toInt()
        val hn = ByteArray(b.get().toInt()); b.get(hn)
        Meta(seed, size, sun, planet, laps, n, String(hn))
    } catch (e: Exception) { null }

    /** Put what the racing phone sent into the watching phone's race (it is never stepped there, only drawn). */
    fun apply(bytes: ByteArray, r: Race) {
        try {
            val b = ByteBuffer.wrap(bytes); b.int; b.get(); b.long; b.float; b.get(); b.get(); b.get(); val n = b.get().toInt()
            val hn = b.get().toInt(); b.position(b.position() + hn)
            r.time = b.float
            r.s = b.float; r.off = b.float; r.v = b.float; r.drop = b.float; r.spinT = b.float; r.lane = b.get().toInt(); r.lapsDone = b.get().toInt(); r.out = b.get().toInt() != 0; r.finishTime = b.float
            for (i in 0 until n) { val s = b.float; val off = b.float; val v = b.float; val drop = b.float; val spin = b.float; val lane = b.get().toInt(); val laps = b.get().toInt(); val out = b.get().toInt() != 0; val fin = b.float
                r.rivals.getOrNull(i)?.let { rv -> rv.s = s; rv.off = off; rv.v = v; rv.drop = drop; rv.spinT = spin; rv.lane = lane; rv.lapsDone = laps; rv.out = out; rv.finishTime = fin } }
            val nt = b.get().toInt() and 0xff; val items = Item.values(); val owners = Race.Owner.values()
            val list = ArrayList<Race.Thing>(nt)
            for (i in 0 until nt) { val k = items[b.get().toInt()]; val o = owners[b.get().toInt()]; val s = b.float; val off = b.float; val st = b.get().toInt() != 0; list.add(r.remoteThing(k, o, s, off, st)) }
            synchronized(r.things) { r.things.clear(); r.things.addAll(list) }
            val np = b.get().toInt() and 0xff; var i = 0
            while (i < np) { val bits = b.get().toInt(); for (k in 0 until 8) { if (i + k < np && i + k < r.pickups.size) r.pickups[i + k].taken = (bits shr k) and 1 == 1 }; i += 8 }
            val nbl = b.get().toInt() and 0xff; r.blasts.clear(); for (k in 0 until nbl) r.blasts.add(floatArrayOf(b.float, b.float, b.float))
        } catch (e: Exception) { }
    }
}
