package com.metavitae.impossiblerace

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.util.Base64
import com.metavitae.impossiblerace.engine.Twin
import org.json.JSONArray
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

/**
 * Who is around, on the same wifi or hotspot (founder, Dec 23): my own other phones (linked once, they share one season) and
 * people I raced before (they can be joined again with one tap). While a menu is open each phone says "I'm here" once a second.
 * Nothing leaves the room; saves only travel between linked phones, sealed (see engine Twin). Knows nothing about the game:
 * the game hands in what to share (`game`), so other Kithe games can reuse this file with their own MAGIC.
 */
object Nearby {
    private const val MAGIC = 0x53534750 xor 0x4E454152; private const val PORT = 47613; private const val TALK = 47614
    private const val HOSTING = 1; private const val LINKING = 2; private const val SYNCING = 4
    interface Game { /** changes whenever the save changes */ fun stamp(): String; fun save(): String; /** on the main thread */ fun got(from: Int, text: String) }
    class Seen(val id: Int, val name: String, val flags: Int, val stamp: Long, val addr: InetAddress, val at: Long) {
        val fresh get() = System.currentTimeMillis() - at < 3500; val hosting get() = fresh && flags and HOSTING != 0; val linking get() = fresh && flags and LINKING != 0; val syncing get() = fresh && flags and SYNCING != 0 }
    val seen = ConcurrentHashMap<Int, Seen>()
    @Volatile var game: Game? = null
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var app: Context

    // ---------- this phone, my other phones, people I raced ----------
    private fun p(c: Context) = c.applicationContext.getSharedPreferences("phones", Context.MODE_PRIVATE)
    /** A random number made on this phone the first time; it says nothing about the phone or its owner. */
    @Synchronized fun myId(c: Context): Int { val o = p(c).getInt("id", 0); if (o > 0) return o; val n = java.security.SecureRandom().nextInt(Int.MAX_VALUE - 1) + 1; p(c).edit().putInt("id", n).commit(); return n }
    /** The phone's own name as its owner knows it ("OnePlus 8T"). */
    fun label(c: Context): String = (try { android.provider.Settings.Global.getString(c.contentResolver, "device_name") } catch (e: Exception) { null })?.trim()?.ifBlank { null }?.take(20) ?: android.os.Build.MODEL
    class Mine(val id: Int, val name: String, val key: ByteArray)
    @Synchronized fun mine(c: Context): List<Mine> = try { val a = JSONArray(p(c).getString("mine", "[]")); (0 until a.length()).map { val o = a.getJSONObject(it); Mine(o.getInt("id"), o.getString("name"), Base64.decode(o.getString("key"), Base64.NO_WRAP)) } } catch (e: Exception) { emptyList() }
    @Synchronized private fun keep(c: Context, l: List<Mine>) { val a = JSONArray(); for (m in l) a.put(JSONObject().put("id", m.id).put("name", m.name).put("key", Base64.encodeToString(m.key, Base64.NO_WRAP))); p(c).edit().putString("mine", a.toString()).commit() }
    fun unlink(c: Context, id: Int) = keep(c, mine(c).filter { it.id != id })
    fun isMine(c: Context, id: Int) = mine(c).any { it.id == id }
    class Player(val id: Int, val name: String, val last: Long, val races: Int)
    /** The last 20 people raced, newest first. */
    fun players(c: Context): List<Player> = try { val a = JSONArray(p(c).getString("players", "[]")); (0 until a.length()).map { val o = a.getJSONObject(it); Player(o.getInt("id"), o.getString("name"), o.getLong("last"), o.getInt("races")) } } catch (e: Exception) { emptyList() }
    private fun put(c: Context, l: List<Player>) { val a = JSONArray(); for (x in l.take(20)) a.put(JSONObject().put("id", x.id).put("name", x.name).put("last", x.last).put("races", x.races)); p(c).edit().putString("players", a.toString()).apply() }
    fun met(c: Context, id: Int, name: String) { if (!Age.remember(c) || id <= 0 || id == myId(c) || isMine(c, id)) return; val l = players(c); val o = l.firstOrNull { it.id == id }
        put(c, listOf(Player(id, name.removePrefix("★").take(16).ifBlank { o?.name ?: "A friend" }, System.currentTimeMillis(), (o?.races ?: 0) + 1)) + l.filter { it.id != id }) }
    fun forget(c: Context, id: Int) = put(c, players(c).filter { it.id != id })
    /** The phone at this address, or 0. */
    fun idAt(a: InetAddress?): Int = if (a == null) 0 else seen.values.filter { it.addr == a }.maxByOrNull { it.at }?.id ?: 0
    /** Someone I know is waiting for pilots right now. */
    fun knownHost(c: Context): Seen? { if (!Age.friends(c)) return null; val know = (if (Age.remember(c)) players(c).map { it.id } else emptyList()) + mine(c).map { it.id }; return seen.values.filter { it.hosting && it.id in know }.maxByOrNull { it.at } }

    // ---------- on while a screen needs it ----------
    private class Use(val hosting: Boolean, val linking: Boolean, val sync: Boolean)
    private val users = LinkedHashMap<Any, Use>(); @Volatile private var run: Run? = null
    @Volatile private var flags = 0
    val syncing get() = flags and SYNCING != 0
    private fun count() { flags = users.values.fold(0) { f, u -> f or (if (u.hosting) HOSTING else 0) or (if (u.linking) LINKING else 0) or (if (u.sync) SYNCING else 0) } }
    /** Main thread: from onResume (or when a race starts to wait for friends) until leave(). */
    fun use(c: Context, who: Any, hosting: Boolean = false, linking: Boolean = false, sync: Boolean = false) { app = c.applicationContext; if (!Age.friends(c)) return; ui.removeCallbacks(rest); users[who] = Use(hosting, linking, sync); count(); if (run == null) run = Run(app).also { it.open() } }
    fun leave(who: Any) { if (users.remove(who) == null) return; count(); if (users.isEmpty()) ui.postDelayed(rest, 1500) }   // the next screen usually takes over within a moment
    private val rest = Runnable { if (users.isEmpty()) { run?.close(); run = null } }
    /** The save is only read on the main thread, between two taps: never halfway through a purchase or a race being written down. */
    private fun <T> calm(f: () -> T): T { val t = java.util.concurrent.FutureTask(f); ui.post(t); return t.get(3, java.util.concurrent.TimeUnit.SECONDS) }
    private fun short(s: String): Long = ByteBuffer.wrap(Twin.sha(s.toByteArray())).long

    /** The page that links phones: shows the digits, then calls the answer. */
    @Volatile var ask: ((code: String, answer: (Boolean) -> Unit) -> Unit)? = null
    @Volatile var linked: ((Mine?) -> Unit)? = null
    @Volatile private var linkBusy = false
    fun link(to: Seen) { val r = run ?: return; Thread { r.link(to) }.start() }

    private class Run(val c: Context) {
        private val lock = try { (c.getSystemService(Context.WIFI_SERVICE) as WifiManager).createMulticastLock("nearby").apply { setReferenceCounted(false); acquire() } } catch (e: Exception) { null }
        private val near = Near(c); private val me = myId(c)
        @Volatile private var on = true; private var ear: DatagramSocket? = null; private var door: ServerSocket? = null
        private val tried = HashMap<Int, Pair<String, Long>>()
        fun open() { for (t in listOf<() -> Unit>(::hear, ::say, ::answer)) Thread { try { t() } catch (e: Exception) { } }.apply { isDaemon = true; start() } }
        fun close() { on = false; try { ear?.close() } catch (e: Exception) { }; try { door?.close() } catch (e: Exception) { }; try { lock?.release() } catch (e: Exception) { } }

        private fun hear() {
            val s = DatagramSocket(null).apply { reuseAddress = true; broadcast = true; bind(InetSocketAddress(PORT)) }; ear = s; if (!on) { s.close(); return }
            val buf = ByteArray(128)
            while (on) try { val k = DatagramPacket(buf, buf.size); s.receive(k); val b = ByteBuffer.wrap(k.data, 0, k.length)
                if (b.int != MAGIC || b.get().toInt() != 1) continue
                val id = b.int; if (id == me || id <= 0) continue; val f = b.get().toInt(); val st = b.long; val n = ByteArray(b.get().toInt().coerceIn(0, 48)); b.get(n)
                if (seen.size > 60) seen.values.filter { !it.fresh }.forEach { seen.remove(it.id) }
                seen[id] = Seen(id, String(n).take(24), f, st, k.address, System.currentTimeMillis())
            } catch (e: Exception) { if (s.isClosed) break }
        }
        /** Once a second: "I'm here", and a look whether a linked phone has another save than mine. The lower number starts the talk. */
        private fun say() {
            while (on) {
                try {
                    val own = mine(c); val f = flags; val mineNow = game?.let { calm { it.stamp() } } ?: ""
                    if (f and (HOSTING or LINKING) != 0 || own.isNotEmpty() || Age.remember(c)) {
                        val n = clip(if (f and LINKING != 0) label(c) else Settings.shownName(c)); val b = ByteBuffer.allocate(80).putInt(MAGIC).put(1).putInt(me).put(f.toByte()).putLong(short(mineNow)).put(n.size.toByte()).put(n)
                        near.toAll(b.array().copyOf(b.position()), PORT)
                    }
                    if (f and SYNCING != 0) for (o in own) { val s = seen[o.id] ?: continue; if (me > o.id || !s.syncing || s.stamp == short(mineNow)) continue
                        val pair = "$mineNow/${s.stamp}"; val t = tried[o.id]; if (t != null && t.first == pair && System.currentTimeMillis() - t.second < 20_000) continue
                        tried[o.id] = pair to System.currentTimeMillis(); swap(s) }
                } catch (e: Exception) { }
                Thread.sleep(1000)
            }
            near.close()
        }
        private fun clip(s: String): ByteArray { val b = s.toByteArray(); if (b.size <= 40) return b; var k = 40; while (k > 0 && (b[k].toInt() and 0xC0) == 0x80) k--; return b.copyOf(k) }
        private fun call(a: InetAddress, wait: Int): Socket = Near.tcp(c, a, TALK).apply { soTimeout = wait }
        private fun keyOf(id: Int) = mine(c).firstOrNull { it.id == id }?.key
        private fun swap(s: Seen) { val g = game ?: return; val text = calm { g.save() }; call(s.addr, 5000).use { k -> k.getOutputStream().write('S'.code); Twin.swap(k.getInputStream(), k.getOutputStream(), true, me, s.id, { keyOf(it) }, text)?.let { r -> ui.post { g.got(r.id, r.text) } } } }

        private fun answer() {
            val d = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(TALK)) }; door = d; if (!on) { d.close(); return }
            while (on) { val k = try { d.accept() } catch (e: Exception) { break }
                Thread { try { k.use { k.soTimeout = 5000; when (k.getInputStream().read()) {
                    'S'.code -> { val g = game; if (g != null && syncing) Twin.swap(k.getInputStream(), k.getOutputStream(), false, me, 0, { keyOf(it) }, calm { g.save() })?.let { r -> ui.post { g.got(r.id, r.text) } } }
                    'L'.code -> if (flags and LINKING != 0) handshake(k, false)
                } } } catch (e: Exception) { } }.apply { isDaemon = true; start() } }
        }
        fun link(to: Seen) { try { call(to.addr, 5000).use { it.getOutputStream().write('L'.code); handshake(it, true) } } catch (e: Exception) { ui.post { linked?.invoke(null) } } }
        private fun handshake(k: Socket, start: Boolean) {
            synchronized(Nearby) { if (linkBusy) return; linkBusy = true }
            try {
                val r = Twin.link(k.getInputStream(), k.getOutputStream(), start, me, label(c)) { code ->
                    k.soTimeout = 100_000; val said = java.util.concurrent.ArrayBlockingQueue<Boolean>(1); ui.post { val a = ask; if (a == null) said.offer(false) else a(code) { said.offer(it) } }
                    said.poll(90, java.util.concurrent.TimeUnit.SECONDS) ?: false }
                val m = r?.let { Mine(it.id, it.name, it.key) }; if (m != null) { keep(c, mine(c).filter { it.id != m.id } + m); forget(c, m.id) }
                ui.post { linked?.invoke(m) }
            } finally { linkBusy = false }
        }
    }
}
