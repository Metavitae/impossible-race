package com.metavitae.impossiblerace

import android.content.Context
import android.net.wifi.WifiManager
import com.metavitae.impossiblerace.engine.Item
import com.metavitae.impossiblerace.engine.Race
import com.metavitae.impossiblerace.engine.Rival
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
        b.put(((if (m.together) 1 else 0) or (if (m.started) 2 else 0) or (if (m.gp) 4 else 0) or 8 or 16 or 32 or 64).toByte())   // 8: tracks made by rules 2 (since 0.65; saved races from before play on their own old track); 16: rules 3, the big tracks with four lanes (0.76); 64: rules 4, the hills (0.86)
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
        // (the engines' heat of 0.65 to 0.69: its place stays, empty, so saved races still read)
        for (k in 0..r.rivals.size) b.put(0)
        // damage and bought parts (0.66): the host's ship, then each rival ship, so everyone sees the same battered ships
        fun hurt(d: FloatArray, k: IntArray) { for (i in 0..3) b.put((d[i] * 100).toInt().coerceIn(0, 100).toByte()); b.put(pack(k).toByte()) }
        hurt(r.dmg, r.parts); for (rv in r.rivals) hurt(rv.dmg, rv.look())
        // which of each ship's two pilots flies it (0.71): the host's, then each rival ship's
        b.put(if (r.second) 1 else 0); for (rv in r.rivals) b.put(if (rv.second) 1 else 0)
        // the ship the host flies (0.72): it says which ship is in every place (Rival.swap). Saved races from before end here: Daybreak
        b.put(r.me.toByte())
        // which way each rocket and rock flies (0.79), in hundredths of a radian
        for (t in th) b.put((t.dir * 100).toInt().coerceIn(-127, 127).toByte())
        // thrown rocks in pieces (0.80)
        val bk = r.breaks.toTypedArray().take(8); b.put(bk.size.toByte()); for (x in bk) { b.putFloat(x[0]); b.putFloat(x[1]); b.putFloat(x[2]) }
        // who is being aimed at, and by whom (0.81): the host's ship, then each rival ship
        fun lock(t: Float, by: Int) { b.put((t * 100).toInt().coerceIn(0, 100).toByte()); b.put(by.toByte()) }
        lock(r.lockT, r.lockBy); for (rv in r.rivals) lock(rv.lockT, rv.lockBy)
        // clean leaps and rockets round a bend (0.82): the host's ship, then each rival ship. A friend's phone pays its own Grand Prix bonuses from these
        b.put(r.leaps.coerceAtMost(100).toByte()); b.put(r.bends.coerceAtMost(100).toByte()); for (rv in r.rivals) { b.put(rv.leaps.coerceAtMost(100).toByte()); b.put(rv.bends.coerceAtMost(100).toByte()) }
        // perils shot off the road (0.83)
        val pp = r.pops.toTypedArray().take(8); b.put(pp.size.toByte()); for (x in pp) { b.putFloat(x[0]); b.putFloat(x[1]); b.putFloat(x[2]); b.put(x[3].toInt().toByte()) }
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
        Meta(seed, size, sun, planet, laps, n, String(hn), fl and 1 != 0, fl and 2 != 0, fl and 4 != 0, if (fl and 64 != 0) 4 else if (fl and 16 != 0) 3 else if (fl and 8 != 0) 2 else 1)
    } catch (e: Exception) { null }

    /** Which ships are taken in a race waiting on the wifi, and by whom (the pilot page turns them grey): the host's, then each friend's. */
    fun taken(bytes: ByteArray, myId: Int): Map<Int, String> { val out = LinkedHashMap<Int, String>()
        try { val b = ByteBuffer.wrap(bytes); fun skip(k: Int) { b.position(b.position() + k) }
            skip(4 + 1 + 8 + 4 + 3); val n = b.get().toInt(); val hn = ByteArray(b.get().toInt()); b.get(hn); skip(1 + 4 + 29 * (n + 1))
            skip((b.get().toInt() and 0xff) * 11); skip(((b.get().toInt() and 0xff) + 7) / 8); skip((b.get().toInt() and 0xff) * 12)
            val who = ArrayList<Pair<Int, String>>(); for (i in 0 until n) { val sid = b.int; val nm = ByteArray(b.get().toInt()); b.get(nm); if (sid != 0 && sid != myId) who.add(i to String(nm)) }
            skip(8 * (n + 1)); val h = if (b.remaining() >= 1) b.get().toInt().coerceIn(0, 5) else 0
            out[h] = String(hn); for ((i, nm) in who) out[Rival.swap(h, i + 1)] = nm
        } catch (e: Exception) { }
        return out }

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
            val hn = b.get().toInt(); b.position(b.position() + hn); val fl = b.get().toInt(); r.old = fl and 16 == 0; r.pace = if (fl and 32 != 0) Race.PACE else 1.5f   // 32: the faster races (0.77)
            val g = if (r.old) com.metavitae.impossiblerace.engine.Track.GROW else 1f   // a saved race from before the tracks grew: every place grows with its track
            r.time = b.float
            // every ship is read first and written once, when it is known who flies what: another thread may look at any moment, and
            // for a blink it used to see the host's finish as this phone's own (Dec 23: the friend's race ended the moment the host's did)
            val ships = Array(n + 1) { Read(b.float * g, b.float * g, b.float * g, b.float * g, b.float, b.get().toInt(), b.get().toInt(), b.get().toInt() != 0, b.float, Item.values().getOrNull(b.get().toInt()), b.get().toInt()) }
            val nt = b.get().toInt() and 0xff; val items = Item.values(); val owners = Race.Owner.values()
            val list = ArrayList<Race.Thing>(nt)
            for (i in 0 until nt) { val k = items[b.get().toInt()]; val o = owners[b.get().toInt()]; val s = b.float * g; val off = b.float * g; val st = b.get().toInt() != 0; list.add(r.remoteThing(k, o, s, off, st, 0f)) }
            synchronized(r.things) { r.things.clear(); r.things.addAll(list) }
            val np = b.get().toInt() and 0xff; var i = 0
            while (i < np) { val bits = b.get().toInt(); for (k in 0 until 8) { if (i + k < np && i + k < r.pickups.size) r.pickups[i + k].taken = (bits shr k) and 1 == 1 }; i += 8 }
            val nbl = b.get().toInt() and 0xff; r.blasts.clear(); for (k in 0 until nbl) r.blasts.add(floatArrayOf(b.float * g, b.float * g, b.float))
            for (i in 0 until n) { val sid = b.int; val nm = ByteArray(b.get().toInt()); b.get(nm)
                val rv = r.rivals.getOrNull(i) ?: continue
                if (sid != 0 && sid == myId) seat = i else { if (sid != 0) rv.friend = true; if (nm.isNotEmpty()) rv.name = String(nm) } }   // the computer's pilots too: the host may have named them
            val mine = if (r.rivals.getOrNull(seat) == null) -1 else seat   // the rival place this phone's own ship was sent in
            for (i in 0 until n) { val rv = r.rivals.getOrNull(i) ?: continue; val q = ships[if (i == mine) 0 else i + 1]
                rv.s = q.s; rv.off = q.off; rv.v = q.v; rv.drop = q.drop; rv.spinT = q.spin; rv.lane = q.lane; rv.lapsDone = q.laps; rv.out = q.out; rv.finishTime = q.fin; rv.held = q.held; rv.step = q.step
                if (i == mine) { rv.friend = true; rv.name = "★" + hostName.ifBlank { "Host" } } }
            val me = ships[mine + 1]
            if (me.fin >= 0) r.finishPlace = 1 + r.rivals.count { it.finishTime >= 0 && it.finishTime < me.fin }
            r.s = me.s; r.off = me.off; r.v = me.v; r.drop = me.drop; r.spinT = me.spin; r.lane = me.lane; r.lapsDone = me.laps; r.held = me.held; r.speedStep = me.step.coerceIn(1, 3); r.out = me.out; r.finishTime = me.fin
            r.noteFlights()
            // the rest comes in the same order: the host first, then the seats. k = 0 the host, 1.. the seats; null = this phone's own ship
            fun who(k: Int) = if (k == mine + 1) null else r.rivals.getOrNull(if (k == 0) mine else k - 1)
            fun has(k: Int) = k == mine + 1 || who(k) != null
            if (b.remaining() >= n + 1) for (k in 0..n) { val t = if (b.get().toInt() != 0) 1f else 0f; if (!has(k)) continue; val rv = who(k); if (rv == null) r.shieldT = t else rv.shieldT = t }
            if (b.remaining() >= n + 1) for (k in 0..n) b.get()   // the old engine heat
            if (b.remaining() >= 5 * (n + 1)) for (k in 0..n) { val rv = who(k); val d = if (!has(k)) FloatArray(4) else rv?.dmg ?: r.dmg; val kit = if (!has(k)) IntArray(4) else rv?.kit ?: r.parts
                for (i in 0..3) d[i] = b.get() / 100f; unpack(b.get().toInt() and 0xff, kit) }
            if (b.remaining() >= n + 1) for (k in 0..n) { val two = b.get().toInt() != 0; if (!has(k)) continue; val rv = who(k); if (rv == null) r.second = two else rv.second = two }
            val h = if (b.remaining() >= 1) b.get().toInt().coerceIn(0, 5) else 0
            r.me = if (mine >= 0) Rival.swap(h, mine + 1) else h
            if (b.remaining() >= nt) for (x in list) x.dir = b.get() / 100f
            r.breaks.clear(); if (b.remaining() >= 1) { val nk = b.get().toInt(); for (k in 0 until nk) r.breaks.add(floatArrayOf(b.float, b.float, b.float)); r.matchBreaks() }
            if (b.remaining() >= 2 * (n + 1)) for (k in 0..n) { val t = b.get() / 100f; val by = b.get().toInt(); if (!has(k)) continue; val rv = who(k); if (rv == null) { r.lockT = t; r.lockBy = by } else { rv.lockT = t; rv.lockBy = by } }
            if (b.remaining() >= 2 * (n + 1)) for (k in 0..n) { val lp = b.get().toInt(); val bn = b.get().toInt(); if (!has(k)) continue; val rv = who(k); if (rv == null) { r.leaps = lp; r.bends = bn } else { rv.leaps = lp; rv.bends = bn } }
            r.pops.clear(); if (b.remaining() >= 1) { val nk = b.get().toInt(); for (k in 0 until nk) r.pops.add(floatArrayOf(b.float, b.float, b.float, b.get().toFloat())) }
            for (i in 0 until n) { val rv = r.rivals.getOrNull(i) ?: continue; val ship = if (i == mine) h else Rival.swap(h, i + 1); if (rv.who() != ship) rv.become(ship) }
        } catch (e: Exception) { }
        return seat
    }
    private class Read(val s: Float, val off: Float, val v: Float, val drop: Float, val spin: Float, val lane: Int, val laps: Int, val out: Boolean, val fin: Float, val held: Item?, val step: Int)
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
    class Seats(private val seatsMax: Int, private val shipOf: (Int) -> Int) {
        class Friend(val id: Int, var name: String, val seat: Int, val asked: Boolean) { @Volatile var addr: InetAddress? = null; @Volatile var second = false; var speedX = 1f; var steerX = 1f; var weaponX = 1f; var shieldX = 1f; @Volatile var kit = 0; var up = 0; var down = 0; var left = 0; var right = 0; var use = 0; var seen = 0L; val got = IntArray(5) }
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
                    if (f == null) { val taken = friends.values.map { it.seat }.toSet(); val pick = if (b.remaining() >= 17) b.get(b.position() + 16).toInt() else 0; val wish = (0 until seatsMax).firstOrNull { shipOf(it) == (pick and 7) } ?: -1   // the ship they picked; -1 = it's mine
                        val free = wish.takeIf { it in 0 until seatsMax && it !in taken } ?: (0 until seatsMax).firstOrNull { it !in taken } ?: continue
                        f = Friend(id, String(nm).takeIf { it.isNotBlank() && PilotNames.whose(it) < 0 } ?: PilotNames.of(shipOf(free), free == wish && pick and 8 != 0), free, free == wish); f.got[0] = up; f.got[1] = dn; f.got[2] = l; f.got[3] = rt; f.got[4] = us; friends[id] = f }
                    if (b.remaining() >= 8) { f.speedX = b.float.coerceIn(0.8f, 1.3f); f.steerX = b.float.coerceIn(0.8f, 2f) }
                    if (b.remaining() >= 8) { f.weaponX = b.float.coerceIn(0.8f, 1.6f); f.shieldX = b.float.coerceIn(0.8f, 2.2f) }
                    if (b.remaining() >= 2) { f.second = b.get().toInt() and 8 != 0 && f.asked; f.kit = b.get().toInt() and 0xff }
                    f.addr = p.address
                    // the same phone came back after leaving: its counts start again from zero (its number stays the same since 0.68)
                    if (up + dn + l + rt + us == 0 && System.currentTimeMillis() - f.seen > 500) synchronized(f) { f.got.fill(0) }
                    synchronized(f) { f.up = up; f.down = dn; f.left = l; f.right = rt; f.use = us; f.seen = System.currentTimeMillis() }
                } catch (e: Exception) { }
            }
        }.apply { isDaemon = true; start() }
        /** While the race waits for START: who sits where, so every phone sees its own ship and the pilot page greys the taken ones. Taps don't count yet. */
        fun sit(r: Race) {
            val now = System.currentTimeMillis(); val ids = IntArray(r.rivals.size)
            for ((id, f) in friends) {
                if (now - f.seen > 5000) { friends.remove(id); continue }   // left again before the start: the ship is free
                val rv = r.rivals.getOrNull(f.seat) ?: continue
                rv.friend = true; rv.second = f.second; if (f.name.isNotBlank()) rv.name = f.name; ids[f.seat] = f.id
                synchronized(f) { f.got[0] = f.up; f.got[1] = f.down; f.got[2] = f.left; f.got[3] = f.right; f.got[4] = f.use }
            }
            for ((i, rv) in r.rivals.withIndex()) if (ids[i] == 0 && rv.friend) { rv.friend = false; rv.second = false; rv.name = PilotNames.of(rv.who(), false) }
            seatIds = ids
        }
        /** On the race's own thread, before each step: the friends' new taps go to their ships. */
        fun apply(r: Race) {
            val now = System.currentTimeMillis(); val ids = IntArray(r.rivals.size)
            for (f in friends.values) {
                val rv = r.rivals.getOrNull(f.seat) ?: continue
                if (now - f.seen > 5000) { rv.human = false; continue }
                if (!rv.human) { rv.human = true; rv.humanStep = rv.step.coerceIn(1, 3) }
                rv.humanSpeedX = f.speedX; rv.humanSteerX = f.steerX; rv.humanWeaponX = f.weaponX; rv.humanShieldX = f.shieldX; unpack(f.kit, rv.friendKit)
                rv.friend = true; rv.second = f.second; if (f.name.isNotBlank()) rv.name = f.name   // the friend's own name on their ship, on every phone (Nov 15)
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
        fun here(): List<Friend> = friends.values.filter { System.currentTimeMillis() - it.seen < 5000 }
        /** Friends joined so far (the host's waiting card). */
        fun names(): List<String> = friends.values.filter { System.currentTimeMillis() - it.seen < 5000 }.sortedBy { it.seat }.map { it.name }
        fun stop() { running = false; try { sock?.close() } catch (e: Exception) { } }
    }
}
