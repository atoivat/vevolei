package com.vevolei.app.network

import java.net.Inet4Address
import java.net.NetworkInterface

object IpResolver {

    private val hotspotInterfacePrefixes = listOf("ap", "swlan", "softap", "wlan", "rndis")

    /**
     * Best-effort lookup for the host device's local hotspot IPv4 address.
     * Avoids hardcoding 192.168.43.1 since OEM Android versions vary.
     */
    fun findHotspotIpv4(): String? {
        val candidates = mutableListOf<Pair<Int, String>>()
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces() }.getOrNull()
            ?: return null

        while (interfaces.hasMoreElements()) {
            val iface = interfaces.nextElement()
            if (!runCatching { iface.isUp && !iface.isLoopback }.getOrDefault(false)) continue

            val name = iface.name.orEmpty().lowercase()
            val addrs = iface.inetAddresses
            while (addrs.hasMoreElements()) {
                val addr = addrs.nextElement()
                if (addr !is Inet4Address || addr.isLoopbackAddress) continue
                val ip = addr.hostAddress ?: continue
                val score = scoreCandidate(name, ip)
                candidates.add(score to ip)
            }
        }
        return candidates.maxByOrNull { it.first }?.second
    }

    private fun scoreCandidate(ifaceName: String, ip: String): Int {
        var score = 0
        if (hotspotInterfacePrefixes.any { ifaceName.startsWith(it) }) score += 20
        if (ifaceName.startsWith("ap") || ifaceName.startsWith("swlan") || ifaceName.startsWith("softap")) {
            score += 30
        }
        if (ip.startsWith("192.168.43.")) score += 40
        else if (ip.startsWith("192.168.49.")) score += 35
        else if (ip.startsWith("192.168.")) score += 20
        else if (ip.startsWith("10.")) score += 10
        return score
    }
}
