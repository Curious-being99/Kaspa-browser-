package com.example.network

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.nio.ByteBuffer
import java.security.SecureRandom

data class StunMappedAddress(
    val publicIp: String,
    val publicPort: Int,
    val serverUsed: String
)

/**
 * Real RFC 5389 UDP STUN Binding client + Global IPv6 address enumeration.
 * Zero mock values: sends live UDP STUN Binding Requests to public STUN servers
 * and decodes XOR-MAPPED-ADDRESS / MAPPED-ADDRESS attributes.
 */
object StunNatDiscovery {

    private const val STUN_MAGIC_COOKIE = 0x2112A442
    private const val ATTR_MAPPED_ADDRESS = 0x0001
    private const val ATTR_XOR_MAPPED_ADDRESS = 0x0020
    private val secureRandom = SecureRandom()

    val DEFAULT_STUN_SERVERS = listOf(
        "stun.l.google.com" to 19302,
        "stun1.l.google.com" to 19302,
        "stun.cloudflare.com" to 3478
    )

    fun discoverPublicEndpoint(
        servers: List<Pair<String, Int>> = DEFAULT_STUN_SERVERS,
        timeoutMs: Int = 2500
    ): StunMappedAddress? {
        for ((host, port) in servers) {
            try {
                val txId = ByteArray(12).also { secureRandom.nextBytes(it) }
                val requestBytes = buildBindingRequest(txId)
                DatagramSocket().use { socket ->
                    socket.soTimeout = timeoutMs
                    val addr = InetAddress.getByName(host)
                    socket.send(DatagramPacket(requestBytes, requestBytes.size, addr, port))

                    val recvBuf = ByteArray(1024)
                    val recvPacket = DatagramPacket(recvBuf, recvBuf.size)
                    socket.receive(recvPacket)
                    val parsed = parseBindingResponse(
                        packet = recvBuf,
                        length = recvPacket.length,
                        expectedTxId = txId,
                        serverUsed = "$host:$port"
                    )
                    if (parsed != null) return parsed
                }
            } catch (_: Exception) {
                // Try next public STUN server
            }
        }
        return null
    }

    fun buildBindingRequest(txId: ByteArray): ByteArray {
        require(txId.size == 12) { "RFC 5389 transaction ID must be 12 bytes" }
        val buf = ByteBuffer.allocate(20)
        buf.putShort(0x0001) // Binding Request
        buf.putShort(0x0000) // Message Length
        buf.putInt(STUN_MAGIC_COOKIE)
        buf.put(txId)
        return buf.array()
    }

    fun parseBindingResponse(
        packet: ByteArray,
        length: Int,
        expectedTxId: ByteArray,
        serverUsed: String = "stun"
    ): StunMappedAddress? {
        if (length < 20 || expectedTxId.size != 12) return null
        val buf = ByteBuffer.wrap(packet, 0, length)
        val msgType = buf.short.toInt() and 0xFFFF
        val msgLen = buf.short.toInt() and 0xFFFF
        val cookie = buf.int
        if (msgType != 0x0101 || cookie != STUN_MAGIC_COOKIE) return null

        val rxTxId = ByteArray(12)
        buf.get(rxTxId)
        if (!rxTxId.contentEquals(expectedTxId)) return null

        val endOffset = (20 + msgLen).coerceAtMost(length)
        var fallbackMapped: StunMappedAddress? = null

        while (buf.position() + 4 <= endOffset) {
            val attrType = buf.short.toInt() and 0xFFFF
            val attrLen = buf.short.toInt() and 0xFFFF
            if (buf.position() + attrLen > endOffset) break

            val attrStart = buf.position()
            when (attrType) {
                ATTR_XOR_MAPPED_ADDRESS -> {
                    val decoded = parseXorMappedAttribute(packet, attrStart, attrLen, expectedTxId, serverUsed)
                    if (decoded != null) return decoded
                }
                ATTR_MAPPED_ADDRESS -> {
                    val decoded = parseMappedAttribute(packet, attrStart, attrLen, serverUsed)
                    if (decoded != null && fallbackMapped == null) {
                        fallbackMapped = decoded
                    }
                }
            }

            // STUN attributes are padded to 4-byte boundaries
            val paddedLen = (attrLen + 3) and 3.inv()
            val nextPos = (attrStart + paddedLen).coerceAtMost(endOffset)
            buf.position(nextPos)
        }
        return fallbackMapped
    }

    private fun parseXorMappedAttribute(
        buf: ByteArray,
        offset: Int,
        attrLen: Int,
        txId: ByteArray,
        serverUsed: String
    ): StunMappedAddress? {
        if (attrLen < 8) return null
        val family = buf[offset + 1].toInt() and 0xFF
        val xPort = ((buf[offset + 2].toInt() and 0xFF) shl 8) or (buf[offset + 3].toInt() and 0xFF)
        val port = xPort xor (STUN_MAGIC_COOKIE ushr 16)

        if (family == 0x01 && attrLen >= 8) {
            val rawIp = ByteArray(4)
            rawIp[0] = (buf[offset + 4].toInt() xor ((STUN_MAGIC_COOKIE ushr 24) and 0xFF)).toByte()
            rawIp[1] = (buf[offset + 5].toInt() xor ((STUN_MAGIC_COOKIE ushr 16) and 0xFF)).toByte()
            rawIp[2] = (buf[offset + 6].toInt() xor ((STUN_MAGIC_COOKIE ushr 8) and 0xFF)).toByte()
            rawIp[3] = (buf[offset + 7].toInt() xor (STUN_MAGIC_COOKIE and 0xFF)).toByte()
            val host = InetAddress.getByAddress(rawIp).hostAddress ?: return null
            return StunMappedAddress(host, port, serverUsed)
        }

        if (family == 0x02 && attrLen >= 20) {
            val xorMask = ByteArray(16)
            xorMask[0] = ((STUN_MAGIC_COOKIE ushr 24) and 0xFF).toByte()
            xorMask[1] = ((STUN_MAGIC_COOKIE ushr 16) and 0xFF).toByte()
            xorMask[2] = ((STUN_MAGIC_COOKIE ushr 8) and 0xFF).toByte()
            xorMask[3] = (STUN_MAGIC_COOKIE and 0xFF).toByte()
            System.arraycopy(txId, 0, xorMask, 4, 12)
            val rawIp = ByteArray(16)
            for (i in 0 until 16) {
                rawIp[i] = (buf[offset + 4 + i].toInt() xor xorMask[i].toInt()).toByte()
            }
            val host = InetAddress.getByAddress(rawIp).hostAddress ?: return null
            return StunMappedAddress(host, port, serverUsed)
        }

        return null
    }

    private fun parseMappedAttribute(
        buf: ByteArray,
        offset: Int,
        attrLen: Int,
        serverUsed: String
    ): StunMappedAddress? {
        if (attrLen < 8) return null
        val family = buf[offset + 1].toInt() and 0xFF
        val port = ((buf[offset + 2].toInt() and 0xFF) shl 8) or (buf[offset + 3].toInt() and 0xFF)
        if (family == 0x01 && attrLen >= 8) {
            val rawIp = buf.copyOfRange(offset + 4, offset + 8)
            val host = InetAddress.getByAddress(rawIp).hostAddress ?: return null
            return StunMappedAddress(host, port, serverUsed)
        }
        return null
    }

    /**
     * Enumerates real globally-routable unicast IPv6 addresses assigned to active network interfaces.
     * Useful on cellular 4G/5G and dual-stack networks where IPv4 is behind NAT/CGNAT.
     */
    fun getGlobalIpv6Addresses(): List<String> {
        val result = mutableListOf<String>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (iface.isLoopback || !iface.isUp) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet6Address &&
                        !addr.isLoopbackAddress &&
                        !addr.isLinkLocalAddress &&
                        !addr.isSiteLocalAddress &&
                        !addr.isMulticastAddress &&
                        MeshTunnelProtocol.isPublicRoutableAddress(addr)
                    ) {
                        val host = addr.hostAddress?.substringBefore("%") ?: continue
                        if (host.isNotBlank()) result.add(host)
                    }
                }
            }
        } catch (_: Exception) {}
        return result.distinct()
    }
}
