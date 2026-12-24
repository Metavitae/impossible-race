package com.metavitae.impossiblerace

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * The phones around us, on a shared wifi or on a hotspot (founder, Dec 23: race on a hotspot, with no internet).
 * Two things need care there: the phone that shares its hotspot is on no wifi itself, so its own networks are asked for
 * directly; and a phone on a wifi without internet sends everything over its mobile data, unless told to use the wifi.
 * Use from one thread at a time; nothing here ever leaves the room.
 */
class Near(ctx: Context) {
    private class Line(val name: String, val own: InetAddress, val bits: Int, val all: InetAddress, val sock: DatagramSocket)
    private val cm = ctx.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private var lines: List<Line> = emptyList(); private var asked = 0L
    private val any = try { DatagramSocket().apply { broadcast = true } } catch (e: Exception) { null }

    /** Every few seconds: a hotspot may be switched on, or a wifi joined, while the game is open. */
    private fun look() {
        val now = System.currentTimeMillis(); if (now - asked < 3000) return; asked = now
        val found = places(); if (found.size == lines.size && found.all { f -> lines.any { it.name == f.first && it.own == f.second.address } }) return
        val old = lines
        lines = found.mapNotNull { (n, a) -> try { val s = DatagramSocket().apply { broadcast = true }; wifi(n)?.bindSocket(s); Line(n, a.address, a.networkPrefixLength.toInt(), a.broadcast, s) } catch (e: Exception) { null } }
        for (l in old) try { l.sock.close() } catch (e: Exception) { }
    }
    @Suppress("DEPRECATION") private fun wifi(name: String) = try { cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true && cm.getLinkProperties(it)?.interfaceName == name } } catch (e: Exception) { null }

    /** To everyone nearby, on every wifi and hotspot this phone is part of. */
    fun toAll(bytes: ByteArray, port: Int) { look()
        if (lines.isEmpty()) put(any, bytes, InetAddress.getByName("255.255.255.255"), port)
        for (l in lines) put(l.sock, bytes, l.all, port) }
    /** To one phone. */
    fun to(bytes: ByteArray, a: InetAddress, port: Int) { look(); put(lines.firstOrNull { same(it.own, a, it.bits) }?.sock ?: any, bytes, a, port) }
    private fun put(s: DatagramSocket?, bytes: ByteArray, a: InetAddress, port: Int) { try { s?.send(DatagramPacket(bytes, bytes.size, a, port)) } catch (e: Exception) { asked = 0L } }
    fun close() { for (l in lines) try { l.sock.close() } catch (e: Exception) { }; lines = emptyList(); try { any?.close() } catch (e: Exception) { } }

    companion object {
        /** A direct line to one phone nearby, by the wifi or hotspot it is on (a wifi without internet would otherwise be passed over). */
        @Suppress("DEPRECATION") fun tcp(ctx: Context, a: InetAddress, port: Int): java.net.Socket {
            val s = java.net.Socket(); val at = places().firstOrNull { same(it.second.address, a, it.second.networkPrefixLength.toInt()) }
            try {
                if (at != null) { val cm = ctx.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                    cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true && cm.getLinkProperties(it)?.interfaceName == at.first }?.bindSocket(s) }
                s.connect(java.net.InetSocketAddress(a, port), 3000); return s
            } catch (e: Exception) { s.close(); throw e }
        }
        /** This phone's own places on wifis and hotspots (never the mobile network). */
        fun places(): List<Pair<String, java.net.InterfaceAddress>> = try {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.isPointToPoint && !Regex("^(rmnet|ccmni|pdp|tun|ppp|dummy|v4-)").containsMatchIn(it.name) }
                .flatMap { n -> n.interfaceAddresses.filter { it.address is Inet4Address && it.broadcast != null }.map { n.name to it } }
        } catch (e: Exception) { emptyList() }
        fun same(a: InetAddress, b: InetAddress, bits: Int): Boolean { val x = a.address; val y = b.address; if (x.size != y.size) return false
            for (i in 0 until bits) if ((x[i / 8].toInt() xor y[i / 8].toInt()) shr (7 - i % 8) and 1 != 0) return false
            return true }
    }
}
