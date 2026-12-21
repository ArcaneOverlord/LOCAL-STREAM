package com.arcane.localstream.server

import java.net.Inet4Address
import java.net.NetworkInterface

object NetworkAddressResolver {

    /**
     * Returns non-loopback, non-link-local IPv4 addresses sorted with LAN/Hotspot prefixes first.
     */
    fun getLocalIpv4Addresses(): List<String> {
        val addresses = mutableListOf<String>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        val host = addr.hostAddress ?: continue
                        addresses.add(host)
                    }
                }
            }
        } catch (_: Exception) {
            return emptyList()
        }

        return addresses.distinct().sortedBy { ip ->
            when {
                ip.startsWith("192.168.") -> 0
                ip.startsWith("10.") -> 1
                ip.startsWith("172.") -> 2
                ip.startsWith("192.0.0.") -> 9
                else -> 5
            }
        }
    }
}
