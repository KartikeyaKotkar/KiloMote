package com.kilomote.tv.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.NetworkInterface

object LanNetwork {

    @Suppress("DEPRECATION")
    fun get(context: Context): Network? = try {
        val cm = context.applicationContext
            .getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        cm.allNetworks.firstOrNull { n ->
            cm.getNetworkCapabilities(n)?.let {
                it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            } == true
        }
    } catch (_: Exception) {
        null
    }

    @Suppress("DEPRECATION")
    fun tetheredAddresses(context: Context): List<Inet4Address> = try {
        val cm = context.applicationContext
            .getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val owned = cm.allNetworks
            .flatMap { n -> cm.getLinkProperties(n)?.linkAddresses?.map { it.address } ?: emptyList() }
            .toSet()
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback && !it.isPointToPoint }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .filter { it.isSiteLocalAddress && it !in owned }
    } catch (_: Exception) {
        emptyList()
    }

    fun isTethered(context: Context, ip: String): Boolean {
        val prefix = ip.substringBeforeLast('.', "") + "."
        return prefix.length > 1 && tetheredAddresses(context).any { it.hostAddress?.startsWith(prefix) == true }
    }
}
