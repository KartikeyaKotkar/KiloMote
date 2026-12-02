package com.kilomote.tv.net

import android.content.Context
import android.net.Network
import android.net.wifi.WifiManager
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.Socket
import java.net.URL
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

object TvDiscovery {

    private const val SSDP_ADDR = "239.255.255.250"
    private const val SSDP_PORT = 1900
    private const val WEBOS_PORT = 3001
    private const val SCAN_MS = 3000L

    data class Found(val ip: String, val udn: String?)

    private val locations = ConcurrentHashMap<String, String>()

    private fun ssdpSearch(st: String) =
        "M-SEARCH * HTTP/1.1\r\nHOST: $SSDP_ADDR:$SSDP_PORT\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $st\r\n\r\n"

    fun discoverDetailed(context: Context): List<Found> {
        locations.clear()
        val ips = discoverIps(context)
        return ips.map { ip -> Found(ip, locations[ip]?.let { udnFrom(it) }) }
    }

    fun fingerprint(context: Context, ip: String): String? = try {
        val socket = DatagramSocket().apply { soTimeout = 1000 }
        if (!LanNetwork.isTethered(context, ip)) LanNetwork.get(context)?.bindSocket(socket)
        val data = ssdpSearch("urn:lge-com:service:webos-second-screen:1").toByteArray()
        socket.send(DatagramPacket(data, data.size, InetAddress.getByName(ip), SSDP_PORT))
        val buf = ByteArray(2048)
        val pkt = DatagramPacket(buf, buf.size)
        socket.receive(pkt)
        socket.close()
        locationOf(String(pkt.data, 0, pkt.length))?.let { udnFrom(it) }
    } catch (_: Exception) {
        null
    }

    private fun locationOf(response: String): String? =
        response.lines().firstOrNull { it.startsWith("LOCATION", ignoreCase = true) }
            ?.substringAfter(":")?.trim()?.takeIf { it.isNotEmpty() }

    private fun udnFrom(location: String): String? = try {
        val conn = URL(location).openConnection().apply { connectTimeout = 800; readTimeout = 800 }
        val xml = conn.getInputStream().bufferedReader().use { it.readText() }
        Regex("<UDN>\\s*(?:uuid:)?([^<]+?)\\s*</UDN>", RegexOption.IGNORE_CASE)
            .find(xml)?.groupValues?.get(1)?.trim()
    } catch (_: Exception) {
        null
    }

    private fun discoverIps(context: Context): List<String> {
        val results = Collections.synchronizedSet(LinkedHashSet<String>())
        val network = LanNetwork.get(context)
        val local = getLocalIp(context, network)
        val tethered = LanNetwork.tetheredAddresses(context)
            .filter { local == null || !it.address.copyOf(3).contentEquals(local.address.copyOf(3)) }
        val latch = CountDownLatch(2 + 2 * tethered.size)

        Thread { ssdpScan(context, network, results); latch.countDown() }.start()
        Thread { local?.let { portScan(it, network, results) }; latch.countDown() }.start()
        for (t in tethered) {
            Thread { ssdpScanFrom(context, t, results); latch.countDown() }.start()
            Thread { portScan(t, null, results); latch.countDown() }.start()
        }
        latch.await(SCAN_MS + 1000, TimeUnit.MILLISECONDS)
        return results.toList()
    }

    private fun ssdpScan(context: Context, network: Network?, out: MutableSet<String>) {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val lock = wm.createMulticastLock("kilomote_ssdp").also { it.acquire() }
        try {
            val socket = DatagramSocket().apply { soTimeout = 500 }
            network?.bindSocket(socket)
            val addr = InetAddress.getByName(SSDP_ADDR)
            repeat(2) {
                val data = ssdpSearch("urn:lge-com:service:webos-second-screen:1").toByteArray()
                socket.send(DatagramPacket(data, data.size, addr, SSDP_PORT))
            }
            receiveSsdp(socket, network, out)
            socket.close()
        } catch (_: Exception) {
        } finally {
            if (lock.isHeld) lock.release()
        }
    }

    private fun ssdpScanFrom(context: Context, local: Inet4Address, out: MutableSet<String>) {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val lock = wm.createMulticastLock("kilomote_ssdp_tether").also { it.acquire() }
        try {
            val socket = MulticastSocket(null).apply {
                soTimeout = 500
                bind(InetSocketAddress(local, 0))
            }
            val addr = InetAddress.getByName(SSDP_ADDR)
            repeat(2) {
                val data = ssdpSearch("urn:lge-com:service:webos-second-screen:1").toByteArray()
                socket.send(DatagramPacket(data, data.size, addr, SSDP_PORT))
            }
            receiveSsdp(socket, null, out)
            socket.close()
        } catch (_: Exception) {
        } finally {
            if (lock.isHeld) lock.release()
        }
    }

    private fun receiveSsdp(socket: DatagramSocket, network: Network?, out: MutableSet<String>) {
        val buf = ByteArray(2048)
        val deadline = System.currentTimeMillis() + SCAN_MS
        val checked = HashSet<String>()
        while (System.currentTimeMillis() < deadline) {
            try {
                val pkt = DatagramPacket(buf, buf.size)
                socket.receive(pkt)
                val text = String(pkt.data, 0, pkt.length)
                val ip = pkt.address?.hostAddress?.takeIf { !it.isNullOrBlank() } ?: continue
                locationOf(text)?.let { locations[ip] = it }
                if (checked.add(ip) && isWebOsTv(ip, network)) out.add(ip)
            } catch (_: Exception) {
            }
        }
    }

    private fun portScan(local: Inet4Address, network: Network?, out: MutableSet<String>) {
        val bytes = local.address
        val prefix = "${bytes[0].toInt() and 0xFF}.${bytes[1].toInt() and 0xFF}.${bytes[2].toInt() and 0xFF}"
        val self = local.hostAddress
        val pool = Executors.newFixedThreadPool(32)
        val latch = CountDownLatch(254)
        for (i in 1..254) {
            val ip = "$prefix.$i"
            pool.execute {
                try {
                    if (ip != self && isWebOsTv(ip, network, timeoutMs = 250)) out.add(ip)
                } finally {
                    latch.countDown()
                }
            }
        }
        latch.await(SCAN_MS, TimeUnit.MILLISECONDS)
        pool.shutdownNow()
    }

    private fun isWebOsTv(ip: String, network: Network?, timeoutMs: Int = 500): Boolean = try {
        val s = (network?.socketFactory ?: javax.net.SocketFactory.getDefault()).createSocket()
        s.use {
            it.connect(InetSocketAddress(ip, WEBOS_PORT), timeoutMs)
            true
        }
    } catch (_: Exception) {
        false
    }

    @Suppress("DEPRECATION")
    private fun getLocalIp(context: Context, network: Network?): Inet4Address? {
        if (network != null) {
            val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            val addr = cm.getLinkProperties(network)?.linkAddresses
                ?.map { it.address }?.filterIsInstance<Inet4Address>()
                ?.firstOrNull { !it.isLoopbackAddress }
            if (addr != null) return addr
        }
        return null
    }
}
