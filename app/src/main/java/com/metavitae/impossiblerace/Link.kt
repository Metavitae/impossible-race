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
    data class Meta(val seed: Long, val sizeM: Float, val sun: Int, val planet: Int, val laps: Int, val rivals: Int, val host: String, val together: Boolean = false, val started: Boolean = true, val gp: Boolean = false, val rules: Int = com.metavitae.impossiblerace.engine.Track.RULES)
    /** Racing together: the friends' phones send their taps here (to the host's own address). */
    const val SEAT_PORT = 47612
    private const val TAPS = 0x5353474A   // "SSGJ"

    // ---------- the racing phone ----------
    class Sender(ctx: Context) {
        private val io = Executors.newSingleThreadExecutor()
        private val near = Near(ctx)
        /** To every phone on the wifi (watchers), and straight to each friend racing (Nov 23: broadcasts lose 3 to 15 % of packets, direct ones none). */
        fun send(bytes: ByteArray, direct: List<InetAddress> = emptyList()) { if (io.isShutdown) return; io.execute { near.toAll(bytes, PORT); for (a in direct) near.to(bytes, a, PORT) } }
        fun close() { if (io.isShutdown) return; io.execute { near.close() }; io.shutdown() }
    }

    /** What a watching phone reads: a live race on the wifi (Listener) or a saved one (Replay.Player). */
    interface Feed { val latest: ByteArray?; val latestAt: Long; val from: InetAddress?; fun stop() }

    // ---------- the watching phone ----------
    class Listener(ctx: Context) : Feed {
        private val lock = try { (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).createMulticastLock("ssgp").apply { setReferenceCounted(false); acquire() } } catch (e: Exception) { null }
        private val sock = try { DatagramSocket(null).apply { reuseAddress = true; broadcast = true; soTimeout = 500; bind(java.net.InetSocketAddress(PORT)) } } catch (e: Exception) { null }
        @Volatile override var latest: ByteArray? = null; @Volatile override var latestAt = 0L; @Volatile private var running = true
        /** The racing phone's address (racing together: where the taps go). */
        @Volatile override var from: InetAddress? = null
        val ok get() = sock != null
        private val th = Thread {
            val buf = ByteArray(4096)
            while (running) {
                try { val p = DatagramPacket(buf, buf.size); sock?.receive(p) ?: break
                    if (p.length > 8 && ByteBuffer.wrap(p.data, 0, 4).int == MAGIC) {
                        val got = p.data.copyOf(p.length)
                        latestAt = System.currentTimeMillis()   // still there, even if nothing moves yet (waiting for START)
                        if (latest?.contentEquals(got) == true) continue   // the same packet twice (broadcast + direct)
                        latest = got; from = p.address }
                } catch (e: Exception) { }
            }
        }.apply { isDaemon = true; start() }
        override fun stop() { running = false; try { sock?.close() } catch (e: Exception) { }; try { lock?.release() } catch (e: Exception) { } }
    }

    // ---------- the packet ----------
    fun encode(r: Race, m: Meta): ByteArray {
        val b = ByteBuffer.allocate(2048)
        b.putInt(MAGIC); b.put(2)
        b.putLong(m.seed); b.putFloat(m.sizeM); b.put(m.sun.toByte()); b.put(m.planet.toByte()); b.put(m.laps.toByte()); b.put(r.rivals.size.toByte())
        val hn = m.host.take(24).toByteArray(); b.put(hn.size.toByte()); b.put(hn)
        b.put(((if (m.together) 1 else 0) or (if (m.started) 2 else 0) or (if (m.gp) 4 else 0) or 8).toByte())   // 8: tracks made by rules 2 (since 0.65; saved races from before play on their own old track)
        //   // 4: a Grand Prix race, it counts in every pilot's own season
        b.putFloat(r.time)
        ship(b, r.s, r.off, r.v, r.drop, r.spinT, r.lane, r.lapsDone, r.out, r.finishTime, r.held, r.speedStep)
        for (rv in r.rivals) ship(b, rv.s, rv.off, rv.v, rv.drop, rv.spinT, rv.lane, rv.lapsDone, rv.out, rv.finishTime, rv.held, rv.step)
        val th = r.things.toTypedArray().take(48); b.put(th.size.toByte())
        for (t in th) { b.put(t.kind.ordinal.toByte()); b.put(t.owner.ordinal.toByte()); b.putFloat(t.s); b.putFloat(t.off); b.put(if (t.stopped) 1 else 0) }
        val pk = r.pickups; b.put(pk.size.coerceAtMost(255).toByte()); var bits = 0; var nb = 0
        for ((i, p) in pk.withIndex()) { if (i >= 255) break; if (p.taken) bits = bits or (1 shl nb); nb++; if (nb == 8) { b.put(bits.toByte()); bits = 0; nb = 0 } }
        if (nb > 0) b.put(bits.toByte())
        val bl = r.blasts.toTypedArray().take(8); b.put(bl.size.toByte()); for (x in bl) { b.putFloat(x[0]); b.putFloat(x[1]); b.putFloat(x[2]) }
        // racing together: who flies each rival ship (0 = the computer, else the friend's phone id) and their names
        for (i in r.rivals.indices) { val sid = seatIds.getOrElse(i) { 0 }; b.putInt(sid); val nm = r.rivals[i].name.take(16).toByteArray(); b.put(nm.size.toByte()); b.put(nm) }
        // shields up (Nov 16): the host's ship, then each rival ship (a friend's shield shows on every phone)
        b.put(if (r.shieldT > 0) 1 else 0); for (rv in r.rivals) b.put(if (rv.shieldT > 0) 1 else 0)
        // Brasa (0.65): the engines' heat, 0..100, or 101 = overheated
        fun heat(h: Float, o: Float) = b.put(if (o > 0) 101 else (h * 100).toInt().coerceIn(0, 100).toByte())
        heat(r.heat, r.overT); for (rv in r.rivals) heat(rv.heat, rv.overT)
        // damage and bought parts (0.66): the host's ship, then each rival ship, so everyone sees the same battered ships
        fun hurt(d: FloatArray, k: IntArray) { for (i in 0..3) b.put((d[i] * 100).toInt().coerceIn(0, 100).toByte()); b.put(pack(k).toByte()) }
        hurt(r.dmg, r.parts); for (rv in r.rivals) hurt(rv.dmg, rv.look())
        return b.array().copyOf(b.position())
    }
    /** Four levels of 0..3 in one byte. */
    fun pack(k: IntArray): Int { var v = 0; for (i in 0..3) v = v or (k[i].coerceIn(0, 3) shl (2 * i)); return v }
    fun unpack(v: Int, k: IntArray) { for (i in 0..3) k[i] = (v shr (2 * i)) and 3 }
    private fun ship(b: ByteBuffer, s: Float, off: Float, v: Float, drop: Float, spin: Float, lane: Int, laps: Int, out: Boolean, fin: Float, held: Item?, step: Int) {
        b.putFloat(s); b.putFloat(off); b.putFloat(v); b.putFloat(drop); b.putFloat(spin); b.put(lane.toByte()); b.put(laps.toByte()); b.put(if (out) 1 else 0); b.putFloat(fin)
        b.put((held?.ordinal ?: -1).toByte()); b.put(step.toByte())
    }
    /** The host fills this: the friend's phone id flying each rival ship (0 = computer). */
    @Volatile var seatIds = IntArray(0)

    fun meta(bytes: ByteArray): Meta? = try {
        val b = ByteBuffer.wrap(bytes); b.int; b.get()
        val seed = b.long; val size = b.float; val sun = b.get().toInt(); val planet = b.get().toInt(); val laps = b.get().toInt(); val n = b.get().toInt()
        val hn = ByteArray(b.get().toInt()); b.get(hn); val fl = b.get().toInt()
        Meta(seed, size, sun, planet, laps, n, String(hn), fl and 1 != 0, fl and 2 != 0, fl and 4 != 0, if (fl and 8 != 0) 2 else 1)
    } catch (e: Exception) { null }

    /** Put what the racing phone sent into the watching phone's race (it is never stepped there, only drawn). */
    /**
     * Put what the racing phone sent into this phone's race (it is never stepped here, only drawn).
     * myId: a friend racing together; their own ship is put in the player's place (the camera, YOU, the controls follow it)
     * and the host's ship takes theirs. Returns the seat (rival index) this phone flies, or -1.
     */
    fun apply(bytes: ByteArray, r: Race, myId: Int = 0, hostName: String = ""): Int {
        var seat = -1
        try {
            val b = ByteBuffer.wrap(bytes); b.int; b.get(); b.long; b.float; b.get(); b.get(); b.get(); val n = b.get().toInt()
            val hn = b.get().toInt(); b.position(b.position() + hn); b.get()
            r.time = b.float
            r.s = b.float; r.off = b.float; r.v = b.float; r.drop = b.float; r.spinT = b.float; r.lane = b.get().toInt(); r.lapsDone = b.get().toInt(); r.out = b.get().toInt() != 0; r.finishTime = b.float
            val ph = b.get().toInt(); val pst = b.get().toInt(); r.held = Item.values().getOrNull(ph); r.speedStep = pst.coerceIn(1, 3)
            val held = arrayOfNulls<Item>(n); val steps = IntArray(n)
            for (i in 0 until n) { val s = b.float; val off = b.float; val v = b.float; val drop = b.float; val spin = b.float; val lane = b.get().toInt(); val laps = b.get().toInt(); val out = b.get().toInt() != 0; val fin = b.float
                held[i] = Item.values().getOrNull(b.get().toInt()); steps[i] = b.get().toInt()
                r.rivals.getOrNull(i)?.let { rv -> rv.s = s; rv.off = off; rv.v = v; rv.drop = drop; rv.spinT = spin; rv.lane = lane; rv.lapsDone = laps; rv.out = out; rv.finishTime = fin; rv.held = held[i]; rv.step = steps[i] } }
            val nt = b.get().toInt() and 0xff; val items = Item.values(); val owners = Race.Owner.values()
            val list = ArrayList<Race.Thing>(nt)
            for (i in 0 until nt) { val k = items[b.get().toInt()]; val o = owners[b.get().toInt()]; val s = b.float; val off = b.float; val st = b.get().toInt() != 0; list.add(r.remoteThing(k, o, s, off, st)) }
            synchronized(r.things) { r.things.clear(); r.things.addAll(list) }
            val np = b.get().toInt() and 0xff; var i = 0
            while (i < np) { val bits = b.get().toInt(); for (k in 0 until 8) { if (i + k < np && i + k < r.pickups.size) r.pickups[i + k].taken = (bits shr k) and 1 == 1 }; i += 8 }
            val nbl = b.get().toInt() and 0xff; r.blasts.clear(); for (k in 0 until nbl) r.blasts.add(floatArrayOf(b.float, b.float, b.float))
            for (i in 0 until n) { val sid = b.int; val nm = ByteArray(b.get().toInt()); b.get(nm)
                val rv = r.rivals.getOrNull(i) ?: continue
                if (sid != 0 && sid == myId) seat = i else { if (sid != 0) rv.friend = true; if (nm.isNotEmpty()) rv.name = String(nm) } }   // the computer's pilots too: the host may have named them
            if (b.remaining() >= n + 1) { r.shieldT = if (b.get().toInt() != 0) 1f else 0f; for (i in 0 until n) { val up = b.get().toInt() != 0; r.rivals.getOrNull(i)?.shieldT = if (up) 1f else 0f } }
            if (b.remaining() >= n + 1) { val h = b.get().toInt(); r.heat = h.coerceAtMost(100) / 100f; r.overT = if (h > 100) 1f else 0f; for (i in 0 until n) { val q = b.get().toInt(); r.rivals.getOrNull(i)?.let { it.heat = q.coerceAtMost(100) / 100f; it.overT = if (q > 100) 1f else 0f } } }
            if (b.remaining() >= 5 * (n + 1)) {
                fun hurt(d: FloatArray, k: IntArray) { for (i in 0..3) d[i] = b.get() / 100f; unpack(b.get().toInt() and 0xff, k) }
                hurt(r.dmg, r.parts); for (i in 0 until n) { val rv = r.rivals.getOrNull(i); hurt(rv?.dmg ?: FloatArray(4), rv?.kit ?: IntArray(4)) } }
            if (seat >= 0) {
                // swap: my ship into the player's place, the host's ship into my seat
                val rv = r.rivals[seat]
                val hs = r.s; val ho = r.off; val hv = r.v; val hd = r.drop; val hsp = r.spinT; val hl = r.lane; val hlp = r.lapsDone; val hout = r.out; val hf = r.finishTime
                r.s = rv.s; r.off = rv.off; r.v = rv.v; r.drop = rv.drop; r.spinT = rv.spinT; r.lane = rv.lane; r.lapsDone = rv.lapsDone; r.out = rv.out; r.finishTime = rv.finishTime
                r.held = rv.held; r.speedStep = rv.step.coerceIn(1, 3)
                val hsh = r.shieldT; r.shieldT = rv.shieldT; rv.shieldT = hsh
                for (k in 0..3) { val d = r.dmg[k]; r.dmg[k] = rv.dmg[k]; rv.dmg[k] = d; val p = r.parts[k]; r.parts[k] = rv.kit[k]; rv.kit[k] = p }
                val hh = r.heat; r.heat = rv.heat; rv.heat = hh; val hov = r.overT; r.overT = rv.overT; rv.overT = hov
                rv.s = hs; rv.off = ho; rv.v = hv; rv.drop = hd; rv.spinT = hsp; rv.lane = hl; rv.lapsDone = hlp; rv.out = hout; rv.finishTime = hf; rv.friend = true; rv.name = "★" + hostName.ifBlank { "Host" }
            }
            if (r.finishTime >= 0) r.finishPlace = 1 + r.rivals.count { it.finishTime >= 0 && it.finishTime < r.finishTime }
        } catch (e: Exception) { }
        return seat
    }
    fun started(bytes: ByteArray): Boolean = meta(bytes)?.started ?: true

    // ---------- racing together ----------
    /** A friend's phone: sends its taps to the host 30 times a second (Nov 23; was 15) (running totals, so a lost packet loses nothing). */
    class Guest(ctx: Context, private val host: InetAddress, val id: Int, private val name: String, private val speedX: Float = 1f, private val steerX: Float = 1f,
                private val weaponX: Float = 1f, private val shieldX: Float = 1f, private val wish: Int = 0, private val kit: Int = 0) {
        private val io = Executors.newSingleThreadExecutor()
        private val near = Near(ctx)
        @Volatile var up = 0; @Volatile var down = 0; @Volatile var left = 0; @Volatile var right = 0; @Volatile var use = 0
        fun send() {
            if (io.isShutdown) return
            var nm = name.toByteArray(); if (nm.size > 16) { var k = 16; while (k > 0 && (nm[k].toInt() and 0xC0) == 0x80) k--; nm = nm.copyOf(k) }   // 16 bytes, never half an accented letter
            val b = ByteBuffer.allocate(64).putInt(TAPS).putInt(id).putInt(up).putInt(down).putInt(left).putInt(right).putInt(use).put(nm.size.toByte()).put(nm).putFloat(speedX).putFloat(steerX).putFloat(weaponX).putFloat(shieldX).put(wish.toByte()).put(kit.toByte())   // the pilot they picked and the parts they bought, last: an older host doesn't read them
            val bytes = b.array().copyOf(b.position())
            io.execute { near.to(bytes, host, SEAT_PORT) }
        }
        fun close() { if (io.isShutdown) return; io.execute { near.close() }; io.shutdown() }
    }

    /** The host: friends who join get the ship of the pilot they picked (the next free one if it's taken), and lose it to the computer after 5 s of silence. */
    class Seats(private val seatsMax: Int) {
        class Friend(val id: Int, var name: String, val seat: Int) { @Volatile var addr: InetAddress? = null; var speedX = 1f; var steerX = 1f; var weaponX = 1f; var shieldX = 1f; @Volatile var kit = 0; var up = 0; var down = 0; var left = 0; var right = 0; var use = 0; var seen = 0L; val got = IntArray(5) }
        val friends = java.util.concurrent.ConcurrentHashMap<Int, Friend>()
        @Volatile private var running = true
        private val sock = try { DatagramSocket(null).apply { reuseAddress = true; soTimeout = 500; bind(java.net.InetSocketAddress(SEAT_PORT)) } } catch (e: Exception) { null }
        val ok get() = sock != null
        private val th = Thread {
            val buf = ByteArray(256)
            while (running) {
                try { val p = DatagramPacket(buf, buf.size); sock?.receive(p) ?: break
                    val b = ByteBuffer.wrap(p.data, 0, p.length); if (p.length < 29 || b.int != TAPS) continue
                    val id = b.int; val up = b.int; val dn = b.int; val l = b.int; val rt = b.int; val us = b.int; val nm = ByteArray(b.get().toInt().coerceIn(0, 16)); b.get(nm)
                    var f = friends[id]
                    if (f == null) { val taken = friends.values.map { it.seat }.toSet(); val wish = if (b.remaining() >= 17) b.get(b.position() + 16).toInt() else 0
                        val free = wish.takeIf { it in 0 until seatsMax && it !in taken } ?: (0 until seatsMax).firstOrNull { it !in taken } ?: continue
                        f = Friend(id, String(nm), free); f.got[0] = up; f.got[1] = dn; f.got[2] = l; f.got[3] = rt; f.got[4] = us; friends[id] = f }
                    if (b.remaining() >= 8) { f.speedX = b.float.coerceIn(0.8f, 1.3f); f.steerX = b.float.coerceIn(0.8f, 2f) }
                    if (b.remaining() >= 8) { f.weaponX = b.float.coerceIn(0.8f, 1.6f); f.shieldX = b.float.coerceIn(0.8f, 2.2f) }
                    if (b.remaining() >= 2) { b.get(); f.kit = b.get().toInt() and 0xff }
                    f.addr = p.address
                    synchronized(f) { f.up = up; f.down = dn; f.left = l; f.right = rt; f.use = us; f.seen = System.currentTimeMillis() }
                } catch (e: Exception) { }
            }
        }.apply { isDaemon = true; start() }
        /** On the race's own thread, before each step: the friends' new taps go to their ships. */
        fun apply(r: Race) {
            val now = System.currentTimeMillis(); val ids = IntArray(r.rivals.size)
            for (f in friends.values) {
                val rv = r.rivals.getOrNull(f.seat) ?: continue
                if (now - f.seen > 5000) { rv.human = false; continue }
                if (!rv.human) { rv.human = true; rv.humanStep = rv.step.coerceIn(1, 3) }
                rv.humanSpeedX = f.speedX; rv.humanSteerX = f.steerX; rv.humanWeaponX = f.weaponX; rv.humanShieldX = f.shieldX; unpack(f.kit, rv.friendKit)
                rv.friend = true; if (f.name.isNotBlank()) rv.name = f.name   // the friend's own name on their ship, on every phone (Nov 15)
                ids[f.seat] = f.id   // keeps the pilot's name; the places strip marks it with a star (was the phone model, "231")
                val inp = Race.Input()
                synchronized(f) {
                    val d = intArrayOf(f.up - f.got[0], f.down - f.got[1], f.left - f.got[2], f.right - f.got[3], f.use - f.got[4])
                    f.got[0] = f.up; f.got[1] = f.down; f.got[2] = f.left; f.got[3] = f.right; f.got[4] = f.use
                    for (k in 0 until (d.maxOrNull() ?: 0).coerceIn(0, 4)) {
                        inp.clear(); inp.up = d[0] > k; inp.down = d[1] > k; inp.left = d[2] > k; inp.right = d[3] > k; inp.use = d[4] > k
                        r.humanTaps(rv, inp)
                    }
                }
            }
            seatIds = ids
        }
        /** Where each friend's phone is (the host's packets go straight there too). */
        fun addresses(): List<InetAddress> { val now = System.currentTimeMillis(); return friends.values.filter { now - it.seen < 5000 }.mapNotNull { it.addr }.distinct() }
        /** Friends joined so far (the host's waiting card). */
        fun names(): List<String> = friends.values.filter { System.currentTimeMillis() - it.seen < 5000 }.sortedBy { it.seat }.map { it.name }
        fun stop() { running = false; try { sock?.close() } catch (e: Exception) { } }
    }
}
