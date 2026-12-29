// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.net

import android.net.Network
import io.github.alexprox7.printguin.usb.parseDeviceId
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

private fun tlv(tag: Int, vararg parts: ByteArray) = parts.fold(ByteArray(0)) { a, b -> a + b }.let { byteArrayOf(tag.toByte(), it.size.toByte()) + it }
private fun number(n: Int) = tlv(2, byteArrayOf(n.toByte()))

/** SNMP v1, comunità "public": identità IEEE 1284 della stampante (PWG 5107.2, 1.3.6.1.4.1.2699.1.2.1.2.1.1.3.1). */
private val ASK_ID = tlv(0x30, number(0), tlv(4, "public".toByteArray()), tlv(0xA0, number(1), number(0), number(0),
    tlv(0x30, tlv(0x30, tlv(6, byteArrayOf(0x2B, 6, 1, 4, 1, 0x95.toByte(), 0x0B, 1, 2, 1, 2, 1, 1, 3, 1)), tlv(5)))))

/** L'identità dentro una risposta SNMP. */
fun idInside(reply: String): Map<String, String> = Regex("(?:MFG|MANUFACTURER):[\\x20-\\x7e]*;").find(reply)?.let { parseDeviceId(it.value) }.orEmpty()

/** Chi è la stampante, per quelle senza IPP. Vuota se non risponde. */
fun snmpId(host: String, networks: List<Network>, port: Int = 161): Map<String, String> = runCatching {
    DatagramSocket().use { s ->
        networks.firstOrNull()?.bindSocket(s); s.soTimeout = 1500
        val to = InetAddress.getByName(host); val b = ByteArray(4096); val p = DatagramPacket(b, b.size)
        repeat(3) { s.send(DatagramPacket(ASK_ID, ASK_ID.size, to, port)); if (runCatching { s.receive(p) }.isSuccess && p.address == to) return@runCatching idInside(String(b, 0, p.length, Charsets.ISO_8859_1)) }
        emptyMap()
    }
}.getOrDefault(emptyMap())
