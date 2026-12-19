package com.shishir.staylinked.wol

import com.shishir.staylinked.data.model.WolTarget
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

object WolSender {

    fun parseMac(mac: String): ByteArray {
        val parts = mac.trim().split(":", "-", ".").filter { it.isNotBlank() }
        require(parts.size == 6) { "MAC must look like AA:BB:CC:DD:EE:FF" }
        return ByteArray(6) { parts[it].toInt(16).toByte() }
    }

    /** Send the magic packet (3x for reliability). Returns true if sent without error. */
    fun wake(target: WolTarget): Boolean {
        return try {
            val mac = parseMac(target.mac)
            val packet = ByteArray(6 + 16 * 6)
            for (i in 0 until 6) packet[i] = 0xFF.toByte()
            for (i in 0 until 16) System.arraycopy(mac, 0, packet, 6 + i * 6, 6)
            val addr = InetAddress.getByName(target.ip.ifBlank { "255.255.255.255" })
            DatagramSocket().use { socket ->
                socket.broadcast = true
                repeat(3) {
                    socket.send(DatagramPacket(packet, packet.size, addr, target.port))
                    Thread.sleep(120)
                }
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Rough reachability check (ping). */
    fun isReachable(ip: String, timeoutMs: Int = 1200): Boolean =
        runCatching { InetAddress.getByName(ip).isReachable(timeoutMs) }.getOrDefault(false)
}