/*
 * Ricerca dei PC con Horizon Workspace nella rete locale. L'agente del PC risponde a "HZW?" sulla porta
 * UDP 47811 con {"app":"horizon-workspace","id":…,"name":…,"port":…}. Mandiamo la domanda in broadcast e,
 * per le reti che lo bloccano, a ogni indirizzo della rete (al massimo un /24 per interfaccia).
 */
package org.horizon.workspace.shared

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

data class FoundPC(val addr: String, val id: String, val name: String, val port: Int)

object Discovery {
    suspend fun scan(seconds: Double = 4.0, extra: List<String> = emptyList()): List<FoundPC> = withContext(Dispatchers.IO) {
        val targets = LinkedHashSet<InetAddress>()
        targets += InetAddress.getByName("255.255.255.255")
        extra.forEach { try { targets += InetAddress.getByName(it) } catch (e: Exception) {} }
        try {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                if (!ni.isUp || ni.isLoopback) continue
                for (ia in ni.interfaceAddresses) {
                    val a = ia.address as? Inet4Address ?: continue
                    ia.broadcast?.let { targets += it }
                    val prefix = maxOf(ia.networkPrefixLength.toInt(), 24)
                    val ip = a.address.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xff) }
                    val mask = (0xffffffffL shl (32 - prefix)) and 0xffffffffL
                    val net = ip and mask
                    val count = (mask.inv() and 0xffffffffL)
                    for (h in 1 until count) {
                        val t = net or h
                        if (t == ip) continue
                        targets += InetAddress.getByAddress(byteArrayOf((t shr 24).toByte(), (t shr 16).toByte(), (t shr 8).toByte(), t.toByte()))
                    }
                }
            }
        } catch (e: Exception) {}
        val results = LinkedHashMap<String, FoundPC>()
        DatagramSocket().use { s ->
            s.broadcast = true
            s.soTimeout = 200
            val msg = "HZW?".toByteArray()
            val end = System.currentTimeMillis() + (seconds * 1000).toLong()
            var round = 0
            val buf = ByteArray(1024)
            while (System.currentTimeMillis() < end) {
                if (round < 2) {        // due giri di domande, per i pacchetti persi
                    for (t in targets) try { s.send(DatagramPacket(msg, msg.size, t, HZ.DISCOVERY_PORT)) } catch (e: Exception) {}
                    round++
                }
                val until = System.currentTimeMillis() + if (round < 2) 1200 else 200
                while (System.currentTimeMillis() < until) {
                    val p = DatagramPacket(buf, buf.size)
                    try { s.receive(p) } catch (e: SocketTimeoutException) { continue } catch (e: Exception) { break }
                    try {
                        val o = HzJson.parseToJsonElement(String(p.data, 0, p.length)).jsonObject
                        if (o["app"]?.jsonPrimitive?.contentOrNull != "horizon-workspace") continue
                        val id = o["id"]?.jsonPrimitive?.contentOrNull ?: continue
                        val addr = p.address.hostAddress ?: continue
                        results[id] = FoundPC(addr, id, o["name"]?.jsonPrimitive?.contentOrNull ?: addr,
                                              o["port"]?.jsonPrimitive?.intOrNull ?: HZ.DEFAULT_PORT)
                    } catch (e: Exception) {}
                }
            }
        }
        results.values.sortedBy { it.name.lowercase() }
    }
}
