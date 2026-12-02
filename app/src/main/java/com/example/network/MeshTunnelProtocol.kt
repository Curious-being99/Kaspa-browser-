package com.example.network

import android.content.Context
import android.util.Log
import okhttp3.Dns
import okhttp3.OkHttpClient
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.security.Security
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.SocketFactory

/**
 * Real encrypted P2P transport and decentralized internet-exit tunnel protocol (/kazium/mesh/2.0).
 *
 * Uses RFC 7748 X25519 ephemeral key exchange, RFC 5869 HKDF-SHA256 directional session keys,
 * and RFC 8439 ChaCha20-Poly1305 AEAD framing over TCP sockets.
 *
 * - No mock responses, no hardcoded peer lists, no synthetic byte counters.
 * - Enforces strict SSRF protection before opening any outbound Exit Relay target socket.
 */
object MeshTunnelProtocol {

    private const val TAG = "MeshTunnelProtocol"
    val MAGIC = byteArrayOf('K'.code.toByte(), 'Z'.code.toByte(), 'M'.code.toByte(), '2'.code.toByte())
    const val PROTOCOL_VERSION = "/kazium/mesh/2.0"

    const val FRAME_CONTROL: Byte = 0x01
    const val FRAME_DATA: Byte = 0x02
    const val FRAME_CLOSE: Byte = 0x03

    private const val MAX_FRAME_BYTES = 256 * 1024
    private const val HANDSHAKE_TIMEOUT_MS = 6000
    private const val TUNNEL_IDLE_TIMEOUT_MS = 180000
    val ALLOWED_EXIT_PORTS = setOf(80, 443)

    private val secureRandom = SecureRandom()

    fun isAllowedExitPort(port: Int): Boolean = port in ALLOWED_EXIT_PORTS

    data class NodeKeyPair(
        val privateKey: ByteArray,
        val publicKey: ByteArray,
        val publicKeyHex: String
    )

    data class NodeIdentityKeyPair(
        val privateKey: BigInteger,
        val publicKey32: ByteArray,
        val publicKeyHex: String,
        val fingerprint: String
    )

    data class PeerCapabilities(
        val peerId: String,
        val nodeName: String,
        val listeningPort: Int,
        val x25519PublicKeyHex: String,
        val pinnedBlocks: Int,
        val supportsExitRelay: Boolean,
        val protocols: List<String>,
        val identityVerified: Boolean = false,
        val identityFingerprint: String = "",
        val identityPubKeyHex: String = "",
        val unverifiedPresentedPubKeyHex: String = ""
    )

    enum class TofuKeyStatus {
        UNVERIFIED,
        FIRST_SEEN_PINNED,
        MATCHED,
        KEY_CHANGED
    }

    data class TofuKeyEvaluation(
        val status: TofuKeyStatus,
        val isIdentityVerified: Boolean,
        val identityKeyChanged: Boolean,
        val pinnedPubKeyHex: String,
        val pinnedFingerprint: String,
        val currentFingerprint: String
    )

    fun computeIdentityFingerprint(pubKeyHex: String): String {
        val clean = pubKeyHex.trim().lowercase()
        if (clean.length != 64) return ""
        val bytes = CryptoUtils.hexToBytes(clean)
        if (bytes.size != 32) return ""
        val sha = CryptoUtils.sha256Bytes(bytes).uppercase()
        return "SHA256:" + sha.take(16).chunked(4).joinToString(":")
    }

    fun evaluateTofuKeyPin(
        existingPinnedPubKeyHex: String?,
        incomingVerifiedPubKeyHex: String?
    ): TofuKeyEvaluation {
        val cleanPinned = existingPinnedPubKeyHex?.trim()?.lowercase()?.takeIf { it.length == 64 }.orEmpty()
        val pinnedFp = if (cleanPinned.isNotEmpty()) computeIdentityFingerprint(cleanPinned) else ""
        val cleanIncoming = incomingVerifiedPubKeyHex?.trim()?.lowercase()?.takeIf { it.length == 64 }.orEmpty()
        val incomingFp = if (cleanIncoming.isNotEmpty()) computeIdentityFingerprint(cleanIncoming) else ""

        if (cleanIncoming.isEmpty() || incomingFp.isEmpty()) {
            return TofuKeyEvaluation(
                status = TofuKeyStatus.UNVERIFIED,
                isIdentityVerified = false,
                identityKeyChanged = false,
                pinnedPubKeyHex = cleanPinned,
                pinnedFingerprint = pinnedFp,
                currentFingerprint = ""
            )
        }

        if (cleanPinned.isEmpty()) {
            return TofuKeyEvaluation(
                status = TofuKeyStatus.FIRST_SEEN_PINNED,
                isIdentityVerified = true,
                identityKeyChanged = false,
                pinnedPubKeyHex = cleanIncoming,
                pinnedFingerprint = incomingFp,
                currentFingerprint = incomingFp
            )
        }

        return if (cleanPinned == cleanIncoming) {
            TofuKeyEvaluation(
                status = TofuKeyStatus.MATCHED,
                isIdentityVerified = true,
                identityKeyChanged = false,
                pinnedPubKeyHex = cleanPinned,
                pinnedFingerprint = pinnedFp,
                currentFingerprint = incomingFp
            )
        } else {
            TofuKeyEvaluation(
                status = TofuKeyStatus.KEY_CHANGED,
                isIdentityVerified = false,
                identityKeyChanged = true,
                pinnedPubKeyHex = cleanPinned,
                pinnedFingerprint = pinnedFp,
                currentFingerprint = incomingFp
            )
        }
    }

    fun resolveAndPinPeerIdentity(
        context: Context,
        peerId: String,
        incomingVerifiedPubKeyHex: String?,
        incomingRawPubKeyHexIfFailed: String? = null
    ): TofuKeyEvaluation {
        val prefs = context.getSharedPreferences("kaspa_peer_key_pins", Context.MODE_PRIVATE)
        val key = "pin_$peerId"
        val existingPinned = prefs.getString(key, null)?.trim()?.lowercase().orEmpty()
        val eval = evaluateTofuKeyPin(existingPinned, incomingVerifiedPubKeyHex)

        if (eval.status == TofuKeyStatus.FIRST_SEEN_PINNED && eval.pinnedPubKeyHex.isNotBlank()) {
            prefs.edit().putString(key, eval.pinnedPubKeyHex).apply()
            return eval
        }

        // If verification failed or signature was forged against a previously pinned key,
        // flag key change if a different key was presented while preserving the original pin.
        if (eval.status == TofuKeyStatus.UNVERIFIED && existingPinned.length == 64) {
            val rawIncoming = incomingRawPubKeyHexIfFailed?.trim()?.lowercase().orEmpty()
            val rawChanged = rawIncoming.length == 64 && rawIncoming != existingPinned
            if (rawChanged) {
                return TofuKeyEvaluation(
                    status = TofuKeyStatus.KEY_CHANGED,
                    isIdentityVerified = false,
                    identityKeyChanged = true,
                    pinnedPubKeyHex = existingPinned,
                    pinnedFingerprint = computeIdentityFingerprint(existingPinned),
                    currentFingerprint = computeIdentityFingerprint(rawIncoming)
                )
            }
        }
        return eval
    }

    fun createIdentityKeyPairFromSecret(secretBytes: ByteArray): NodeIdentityKeyPair {
        var d = BigInteger(1, secretBytes).mod(CryptoUtils.SECP256K1_N)
        if (d == BigInteger.ZERO) d = BigInteger.ONE
        var p = CryptoUtils.pointMultiply(d, CryptoUtils.ECPoint.G)
        if (p.y.testBit(0)) {
            d = CryptoUtils.SECP256K1_N.subtract(d)
            p = CryptoUtils.ECPoint(p.x, CryptoUtils.SECP256K1_P.subtract(p.y))
        }
        val pub32 = CryptoUtils.to32ByteArray(p.x)
        val pubHex = CryptoUtils.bytesToHex(pub32)
        return NodeIdentityKeyPair(
            privateKey = d,
            publicKey32 = pub32,
            publicKeyHex = pubHex,
            fingerprint = computeIdentityFingerprint(pubHex)
        )
    }

    fun getOrCreateNodeIdentityKeyPair(context: Context): NodeIdentityKeyPair {
        val prefs = context.getSharedPreferences("kaspa_node_prefs", Context.MODE_PRIVATE)
        val existingHex = prefs.getString("node_identity_secp_priv_hex", null)?.trim()
        val privBytes = if (!existingHex.isNullOrBlank() && existingHex.length == 64) {
            CryptoUtils.hexToBytes(existingHex)
        } else {
            ByteArray(32).also { secureRandom.nextBytes(it) }
        }
        val keyPair = createIdentityKeyPairFromSecret(privBytes)
        if (existingHex.isNullOrBlank() || existingHex.length != 64) {
            val normalizedHex = CryptoUtils.bytesToHex(CryptoUtils.to32ByteArray(keyPair.privateKey))
            prefs.edit().putString("node_identity_secp_priv_hex", normalizedHex).apply()
        }
        return keyPair
    }

    fun computeHandshakeDigest(
        roleTag: String,
        sessionTranscriptHashHex: String,
        peerId: String,
        listeningPort: Int,
        x25519PubKeyHex: String
    ): ByteArray {
        val payload = "$roleTag|$sessionTranscriptHashHex|$peerId|$listeningPort|$x25519PubKeyHex"
        return CryptoUtils.taggedHash("KaziumMesh/HandshakeV1", payload.toByteArray(Charsets.UTF_8))
    }

    fun signHandshakePayload(
        identityKeyPair: NodeIdentityKeyPair,
        roleTag: String,
        sessionTranscriptHashHex: String,
        peerId: String,
        listeningPort: Int,
        x25519PubKeyHex: String
    ): String {
        val digest = computeHandshakeDigest(
            roleTag = roleTag,
            sessionTranscriptHashHex = sessionTranscriptHashHex,
            peerId = peerId,
            listeningPort = listeningPort,
            x25519PubKeyHex = x25519PubKeyHex
        )
        return CryptoUtils.signSchnorr(identityKeyPair.privateKey, digest)
    }

    fun verifyPeerHandshakeSignature(
        roleTag: String,
        sessionTranscriptHashHex: String,
        peerId: String,
        listeningPort: Int,
        x25519PubKeyHex: String,
        identityPubKeyHex: String,
        signatureHex: String
    ): Boolean {
        val cleanPubHex = identityPubKeyHex.trim().lowercase()
        val cleanSigHex = signatureHex.trim().lowercase()
        if (cleanPubHex.length != 64 || cleanSigHex.length != 128) return false
        val pubBytes = CryptoUtils.hexToBytes(cleanPubHex)
        if (pubBytes.size != 32) return false
        val digest = computeHandshakeDigest(
            roleTag = roleTag,
            sessionTranscriptHashHex = sessionTranscriptHashHex,
            peerId = peerId,
            listeningPort = listeningPort,
            x25519PubKeyHex = x25519PubKeyHex
        )
        return CryptoUtils.verifySchnorrSignature(cleanSigHex, digest, pubBytes)
    }

    fun getOrCreateNodeKeyPair(context: Context): NodeKeyPair {
        val prefs = context.getSharedPreferences("kaspa_node_prefs", Context.MODE_PRIVATE)
        val existingHex = prefs.getString("node_x25519_priv_hex", null)
        val privBytes = if (!existingHex.isNullOrBlank() && existingHex.length == 64) {
            CryptoUtils.hexToBytes(existingHex)
        } else {
            ByteArray(32).also { bytes ->
                secureRandom.nextBytes(bytes)
                prefs.edit().putString("node_x25519_priv_hex", CryptoUtils.bytesToHex(bytes)).apply()
            }
        }
        val pubBytes = KrpRelayDaemon.x25519PublicFromPrivate(privBytes)
        return NodeKeyPair(
            privateKey = privBytes,
            publicKey = pubBytes,
            publicKeyHex = CryptoUtils.bytesToHex(pubBytes)
        )
    }

    /**
     * Strictly rejects loopback, RFC1918 private, link-local, multicast, CGNAT, and wildcard IPs
     * so remote peers using this device as an Exit Relay cannot probe the user's LAN or localhost.
     */
    fun isPublicRoutableAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress ||
            address.isLoopbackAddress ||
            address.isLinkLocalAddress ||
            address.isSiteLocalAddress ||
            address.isMulticastAddress
        ) {
            return false
        }
        val raw = address.address
        if (address is Inet4Address && raw.size == 4) {
            val b0 = raw[0].toInt() and 0xFF
            val b1 = raw[1].toInt() and 0xFF
            // 0.0.0.0/8, 10.0.0.0/8, 100.64.0.0/10 (CGNAT), 127.0.0.0/8, 169.254.0.0/16, 172.16.0.0/12, 192.168.0.0/16, >=224.0.0.0
            if (b0 == 0 || b0 == 10 || b0 == 127 || b0 >= 224) return false
            if (b0 == 100 && b1 in 64..127) return false
            if (b0 == 169 && b1 == 254) return false
            if (b0 == 172 && b1 in 16..31) return false
            if (b0 == 192 && b1 == 168) return false
            return true
        }
        if (address is Inet6Address && raw.size == 16) {
            val firstByte = raw[0].toInt() and 0xFF
            // Reject ULA fc00::/7
            if ((firstByte and 0xFE) == 0xFC) return false
            // Reject IPv4-mapped ::ffff:a.b.c.d pointing at private/local IPv4
            val isV4Mapped = (0..9).all { raw[it].toInt() == 0 } &&
                raw[10] == 0xFF.toByte() && raw[11] == 0xFF.toByte()
            if (isV4Mapped) {
                val v4 = InetAddress.getByAddress(raw.copyOfRange(12, 16))
                return isPublicRoutableAddress(v4)
            }
            return true
        }
        return false
    }

    /**
     * Checks whether a connecting peer IP belongs to the same local network (loopback, link-local,
     * RFC1918 private LAN, or IPv6 ULA). Rejects CGNAT (100.64.0.0/10) and public internet IPs.
     */
    fun isSameLocalNetworkAddress(address: InetAddress?): Boolean {
        if (address == null) return false
        val raw = address.address
        if (address is Inet6Address && raw.size == 16) {
            val isV4Mapped = (0..9).all { raw[it].toInt() == 0 } &&
                raw[10] == 0xFF.toByte() && raw[11] == 0xFF.toByte()
            if (isV4Mapped) {
                val v4 = InetAddress.getByAddress(raw.copyOfRange(12, 16))
                return isSameLocalNetworkAddress(v4)
            }
            if (address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress) {
                return true
            }
            val firstByte = raw[0].toInt() and 0xFF
            // Unique Local Address fc00::/7
            return (firstByte and 0xFE) == 0xFC
        }
        if (address is Inet4Address && raw.size == 4) {
            if (address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress) {
                return true
            }
            val b0 = raw[0].toInt() and 0xFF
            val b1 = raw[1].toInt() and 0xFF
            // Exclude CGNAT 100.64.0.0/10 (carrier-shared WAN) and 0.0.0.0/8 / multicast
            if (b0 == 10 || b0 == 127) return true
            if (b0 == 169 && b1 == 254) return true
            if (b0 == 172 && b1 in 16..31) return true
            if (b0 == 192 && b1 == 168) return true
            return false
        }
        return false
    }

    data class ExitRelayAccessDecision(
        val allowed: Boolean,
        val supportsExitRelayAdvertised: Boolean,
        val denyReason: String?
    )

    fun evaluateExitRelayAccess(
        clientAddress: InetAddress?,
        allowExitRelay: Boolean,
        allowRemoteInternetExit: Boolean
    ): ExitRelayAccessDecision {
        val allowed = isExitPeerAuthorized(clientAddress, allowExitRelay, allowRemoteInternetExit)
        val denyReason = when {
            allowed -> null
            !allowExitRelay -> "Exit relay disabled on this node"
            else -> "Exit relay is restricted to same-local-network peers"
        }
        return ExitRelayAccessDecision(
            allowed = allowed,
            supportsExitRelayAdvertised = allowed,
            denyReason = denyReason
        )
    }

    fun isExitPeerAuthorized(
        clientAddress: InetAddress?,
        allowExitRelay: Boolean,
        allowRemoteInternetExit: Boolean
    ): Boolean {
        if (!allowExitRelay) return false
        if (allowRemoteInternetExit) return true
        return isSameLocalNetworkAddress(clientAddress)
    }

    fun resolvePublicAddresses(host: String): List<InetAddress> {
        val clean = host.trim()
        if (clean.isBlank() ||
            clean.equals("localhost", ignoreCase = true) ||
            clean.endsWith(".local", ignoreCase = true)
        ) {
            return emptyList()
        }
        val all = try {
            InetAddress.getAllByName(clean)
        } catch (_: Exception) {
            return emptyList()
        }
        return all.filter { isPublicRoutableAddress(it) }
    }

    /**
     * Authenticated ChaCha20-Poly1305 encrypted duplex transport session over an open TCP socket.
     */
    class EncryptedSession private constructor(
        private val socket: Socket,
        private val input: DataInputStream,
        private val output: DataOutputStream,
        private val txKey: ByteArray,
        private val rxKey: ByteArray,
        private val txDirPrefix: Int,
        private val rxDirPrefix: Int,
        val sessionTranscriptHashHex: String,
        private val onBytesMoved: (rxBytes: Long, txBytes: Long) -> Unit
    ) : AutoCloseable {

        private val txSeq = AtomicLong(0L)
        private val rxSeq = AtomicLong(0L)
        private val writeLock = Any()
        private val readLock = Any()
        private val closed = AtomicBoolean(false)

        fun sendFrame(type: Byte, payload: ByteArray) {
            if (closed.get()) throw IOException("Encrypted session is closed")
            if (payload.size > MAX_FRAME_BYTES) {
                throw IOException("Payload exceeds max frame size: ${payload.size}")
            }
            synchronized(writeLock) {
                val seq = txSeq.getAndIncrement()
                val nonce = buildNonce(txDirPrefix, seq)
                val aad = buildAad(type, seq)
                val (ciphertext, tag) = aeadEncrypt(txKey, nonce, payload, aad)
                val totalLen = ciphertext.size + tag.size

                output.writeByte(type.toInt())
                output.writeInt(totalLen)
                output.write(ciphertext)
                output.write(tag)
                output.flush()
                onBytesMoved(0L, (5 + totalLen).toLong())
            }
        }

        fun sendControlJson(json: JSONObject) {
            sendFrame(FRAME_CONTROL, json.toString().toByteArray(Charsets.UTF_8))
        }

        fun readFrame(): Pair<Byte, ByteArray>? {
            if (closed.get()) return null
            synchronized(readLock) {
                val type = try {
                    input.readByte()
                } catch (_: EOFException) {
                    return null
                }
                val totalLen = input.readInt()
                if (totalLen < 16 || totalLen > MAX_FRAME_BYTES + 16) {
                    throw IOException("Invalid encrypted frame length: $totalLen")
                }
                val body = ByteArray(totalLen)
                input.readFully(body)
                onBytesMoved((5 + totalLen).toLong(), 0L)

                val seq = rxSeq.getAndIncrement()
                val nonce = buildNonce(rxDirPrefix, seq)
                val aad = buildAad(type, seq)
                val cipherLen = totalLen - 16
                val ciphertext = body.copyOfRange(0, cipherLen)
                val tag = body.copyOfRange(cipherLen, totalLen)
                val plaintext = aeadDecrypt(rxKey, nonce, ciphertext, tag, aad)
                return Pair(type, plaintext)
            }
        }

        fun readControlJson(): JSONObject? {
            val (type, payload) = readFrame() ?: return null
            if (type != FRAME_CONTROL) return null
            return JSONObject(String(payload, Charsets.UTF_8))
        }

        override fun close() {
            if (closed.compareAndSet(false, true)) {
                txKey.fill(0)
                rxKey.fill(0)
                try { socket.close() } catch (_: Exception) {}
            }
        }

        companion object {
            fun openAsInitiator(
                socket: Socket,
                onBytesMoved: (rxBytes: Long, txBytes: Long) -> Unit = { _, _ -> }
            ): EncryptedSession {
                try { socket.keepAlive = true } catch (_: Exception) {}
                try { socket.tcpNoDelay = true } catch (_: Exception) {}
                val prevTimeout = socket.soTimeout
                socket.soTimeout = HANDSHAKE_TIMEOUT_MS
                val input = DataInputStream(socket.getInputStream())
                val output = DataOutputStream(socket.getOutputStream())

                val ephPriv = ByteArray(32).also { secureRandom.nextBytes(it) }
                val ephPub = KrpRelayDaemon.x25519PublicFromPrivate(ephPriv)

                output.write(MAGIC)
                output.write(ephPub)
                output.flush()
                onBytesMoved(0L, 36L)

                val respMagic = ByteArray(4)
                input.readFully(respMagic)
                if (!respMagic.contentEquals(MAGIC)) {
                    throw IOException("Peer does not support KZM2 encrypted mesh framing")
                }
                val peerEphPub = ByteArray(32)
                input.readFully(peerEphPub)
                onBytesMoved(36L, 0L)

                val shared = KrpRelayDaemon.x25519DiffieHellman(ephPriv, peerEphPub)
                ephPriv.fill(0)
                val salt = ephPub + peerEphPub
                val transcriptHashHex = CryptoUtils.sha256Bytes(salt)
                val c2sKey = KrpRelayDaemon.hkdfSha256(salt, shared, "KaziumMesh-v2-c2s".toByteArray(), 32)
                val s2cKey = KrpRelayDaemon.hkdfSha256(salt, shared, "KaziumMesh-v2-s2c".toByteArray(), 32)
                shared.fill(0)

                socket.soTimeout = prevTimeout
                return EncryptedSession(
                    socket = socket,
                    input = input,
                    output = output,
                    txKey = c2sKey,
                    rxKey = s2cKey,
                    txDirPrefix = 0x43325300, // "C2S\0"
                    rxDirPrefix = 0x53324300, // "S2C\0"
                    sessionTranscriptHashHex = transcriptHashHex,
                    onBytesMoved = onBytesMoved
                )
            }

            fun acceptAsResponder(
                socket: Socket,
                alreadyReadMagic: Boolean = true,
                onBytesMoved: (rxBytes: Long, txBytes: Long) -> Unit = { _, _ -> }
            ): EncryptedSession {
                try { socket.keepAlive = true } catch (_: Exception) {}
                try { socket.tcpNoDelay = true } catch (_: Exception) {}
                val prevTimeout = socket.soTimeout
                socket.soTimeout = HANDSHAKE_TIMEOUT_MS
                val input = DataInputStream(socket.getInputStream())
                val output = DataOutputStream(socket.getOutputStream())

                if (!alreadyReadMagic) {
                    val reqMagic = ByteArray(4)
                    input.readFully(reqMagic)
                    if (!reqMagic.contentEquals(MAGIC)) {
                        throw IOException("Invalid KZM2 magic header")
                    }
                    onBytesMoved(4L, 0L)
                }

                val peerEphPub = ByteArray(32)
                input.readFully(peerEphPub)
                onBytesMoved(32L, 0L)

                val ephPriv = ByteArray(32).also { secureRandom.nextBytes(it) }
                val ephPub = KrpRelayDaemon.x25519PublicFromPrivate(ephPriv)

                output.write(MAGIC)
                output.write(ephPub)
                output.flush()
                onBytesMoved(0L, 36L)

                val shared = KrpRelayDaemon.x25519DiffieHellman(ephPriv, peerEphPub)
                ephPriv.fill(0)
                val salt = peerEphPub + ephPub
                val transcriptHashHex = CryptoUtils.sha256Bytes(salt)
                val c2sKey = KrpRelayDaemon.hkdfSha256(salt, shared, "KaziumMesh-v2-c2s".toByteArray(), 32)
                val s2cKey = KrpRelayDaemon.hkdfSha256(salt, shared, "KaziumMesh-v2-s2c".toByteArray(), 32)
                shared.fill(0)

                socket.soTimeout = prevTimeout
                return EncryptedSession(
                    socket = socket,
                    input = input,
                    output = output,
                    txKey = s2cKey,
                    rxKey = c2sKey,
                    txDirPrefix = 0x53324300, // "S2C\0"
                    rxDirPrefix = 0x43325300, // "C2S\0"
                    sessionTranscriptHashHex = transcriptHashHex,
                    onBytesMoved = onBytesMoved
                )
            }

            private fun buildNonce(dirPrefix: Int, seq: Long): ByteArray {
                return ByteBuffer.allocate(12)
                    .putInt(dirPrefix)
                    .putLong(seq)
                    .array()
            }

            private fun buildAad(frameType: Byte, seq: Long): ByteArray {
                return ByteBuffer.allocate(9)
                    .put(frameType)
                    .putLong(seq)
                    .array()
            }
        }
    }

    private fun ensureBcProvider() {
        if (Security.getProvider("BC") == null) {
            try {
                Security.addProvider(BouncyCastleProvider())
            } catch (_: Throwable) {}
        }
    }

    private fun getCipher(): Cipher {
        val algorithms = listOf(
            "ChaCha20/Poly1305/NoPadding",
            "ChaCha20-Poly1305/None/NoPadding",
            "ChaCha20-Poly1305"
        )
        for (alg in algorithms) {
            try {
                return Cipher.getInstance(alg)
            } catch (_: Throwable) {}
        }
        ensureBcProvider()
        return Cipher.getInstance("ChaCha20-Poly1305", "BC")
    }

    fun aeadEncrypt(
        key: ByteArray,
        nonce: ByteArray,
        plaintext: ByteArray,
        aad: ByteArray
    ): Pair<ByteArray, ByteArray> {
        val cipher = getCipher()
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "ChaCha20"), IvParameterSpec(nonce))
        cipher.updateAAD(aad)
        val out = cipher.doFinal(plaintext)
        val cipherLen = out.size - 16
        return Pair(out.copyOfRange(0, cipherLen), out.copyOfRange(cipherLen, out.size))
    }

    fun aeadDecrypt(
        key: ByteArray,
        nonce: ByteArray,
        ciphertext: ByteArray,
        tag: ByteArray,
        aad: ByteArray
    ): ByteArray {
        val cipher = getCipher()
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "ChaCha20"), IvParameterSpec(nonce))
        cipher.updateAAD(aad)
        val combined = ByteArray(ciphertext.size + tag.size)
        System.arraycopy(ciphertext, 0, combined, 0, ciphertext.size)
        System.arraycopy(tag, 0, combined, ciphertext.size, tag.size)
        return cipher.doFinal(combined)
    }

    /**
     * Handles an incoming encrypted KZM2 session on the local node daemon.
     */
    fun handleIncomingEncryptedSession(
        clientSocket: Socket,
        localPeerId: String,
        localNodeName: String,
        listeningPort: Int,
        localPubKeyHex: String,
        pinnedBlocksProvider: () -> Int,
        onlinePeersProvider: () -> JSONArray,
        allowExitRelay: () -> Boolean,
        exitTunnelSemaphore: Semaphore,
        activeTunnelsCounter: AtomicInteger,
        onBytesMoved: (rxBytes: Long, txBytes: Long) -> Unit,
        onTunnelStateChanged: () -> Unit,
        localIdentityKeyPair: NodeIdentityKeyPair? = null,
        onPeerHandshake: ((PeerCapabilities) -> Unit)? = null,
        allowRemoteInternetExit: () -> Boolean = { false }
    ) {
        var session: EncryptedSession? = null
        try {
            clientSocket.soTimeout = TUNNEL_IDLE_TIMEOUT_MS
            session = EncryptedSession.acceptAsResponder(
                socket = clientSocket,
                alreadyReadMagic = true,
                onBytesMoved = onBytesMoved
            )
            val request = session.readControlJson() ?: return
            val cmd = request.optString("cmd", "")
            val remoteAddress = clientSocket.inetAddress
            val exitAccess = evaluateExitRelayAccess(
                clientAddress = remoteAddress,
                allowExitRelay = allowExitRelay(),
                allowRemoteInternetExit = allowRemoteInternetExit()
            )
            val clientExitAuthorized = exitAccess.allowed

            when (cmd) {
                "P2P_HANDSHAKE" -> {
                    val clientPeerId = request.optString("fromPeerId", "")
                    val clientNodeName = request.optString("fromNodeName", "")
                    val clientPort = request.optInt("listeningPort", 0)
                    val clientX25519 = request.optString("x25519PubKey", "")
                    val clientBlocks = request.optInt("blocks", 0)
                    val clientExit = request.optBoolean("supportsExitRelay", false)
                    val clientIdPub = request.optString("identityPubKey", "")
                    val clientSig = request.optString("handshakeSignature", "")
                    val clientVerified = if (clientPeerId.isNotBlank() && clientIdPub.isNotBlank() && clientSig.isNotBlank()) {
                        verifyPeerHandshakeSignature(
                            roleTag = "CLIENT",
                            sessionTranscriptHashHex = session.sessionTranscriptHashHex,
                            peerId = clientPeerId,
                            listeningPort = clientPort,
                            x25519PubKeyHex = clientX25519,
                            identityPubKeyHex = clientIdPub,
                            signatureHex = clientSig
                        )
                    } else false
                    if (clientPeerId.isNotBlank() && onPeerHandshake != null) {
                        val fp = if (clientVerified) computeIdentityFingerprint(clientIdPub) else ""
                        onPeerHandshake.invoke(
                            PeerCapabilities(
                                peerId = clientPeerId,
                                nodeName = clientNodeName,
                                listeningPort = clientPort,
                                x25519PublicKeyHex = clientX25519,
                                pinnedBlocks = clientBlocks,
                                supportsExitRelay = clientExit,
                                protocols = listOf(PROTOCOL_VERSION),
                                identityVerified = clientVerified && fp.isNotBlank(),
                                identityFingerprint = fp,
                                identityPubKeyHex = if (clientVerified && fp.isNotBlank()) clientIdPub.lowercase() else "",
                                unverifiedPresentedPubKeyHex = if (!clientVerified && clientIdPub.isNotBlank()) clientIdPub.lowercase() else ""
                            )
                        )
                    }

                    val caps = JSONArray().apply {
                        put("content/1.0")
                        put("peerset/1.0")
                        put("doh/1.0")
                        if (clientExitAuthorized) put("exit-tunnel/1.0")
                    }
                    val serverSignature = localIdentityKeyPair?.let { kp ->
                        signHandshakePayload(
                            identityKeyPair = kp,
                            roleTag = "SERVER",
                            sessionTranscriptHashHex = session.sessionTranscriptHashHex,
                            peerId = localPeerId,
                            listeningPort = listeningPort,
                            x25519PubKeyHex = localPubKeyHex
                        )
                    }
                    session.sendControlJson(
                        JSONObject().apply {
                            put("status", "OK")
                            put("peerId", localPeerId)
                            put("nodeName", localNodeName)
                            put("listeningPort", listeningPort)
                            put("x25519PubKey", localPubKeyHex)
                            put("blocks", pinnedBlocksProvider())
                            put("supportsExitRelay", clientExitAuthorized)
                            put("capabilities", caps)
                            put("protocol", PROTOCOL_VERSION)
                            put("timestamp", System.currentTimeMillis())
                            if (localIdentityKeyPair != null && !serverSignature.isNullOrBlank()) {
                                put("identityPubKey", localIdentityKeyPair.publicKeyHex)
                                put("identityFingerprint", localIdentityKeyPair.fingerprint)
                                put("handshakeSignature", serverSignature)
                            }
                        }
                    )
                }

                "P2P_PEERS" -> {
                    session.sendControlJson(
                        JSONObject().apply {
                            put("status", "OK")
                            put("peerId", localPeerId)
                            put("peers", onlinePeersProvider())
                        }
                    )
                }

                "P2P_DOH_RESOLVE" -> {
                    if (!clientExitAuthorized) {
                        val denyReason = exitAccess.denyReason ?: "Exit relay is restricted to same-local-network peers"
                        session.sendControlJson(
                            JSONObject().apply {
                                put("status", "DENIED")
                                put("error", denyReason)
                            }
                        )
                        return
                    }
                    val hostname = request.optString("hostname", "").trim()
                    val resolved = resolvePublicAddresses(hostname)
                    if (resolved.isEmpty()) {
                        session.sendControlJson(
                            JSONObject().apply {
                                put("status", "ERR")
                                put("error", "DNS resolution failed or non-public address")
                            }
                        )
                    } else {
                        val ips = JSONArray()
                        resolved.forEach { addr ->
                            addr.hostAddress?.let { ips.put(it) }
                        }
                        session.sendControlJson(
                            JSONObject().apply {
                                put("status", "OK")
                                put("hostname", hostname)
                                put("addresses", ips)
                            }
                        )
                    }
                }

                "P2P_TUNNEL_CONNECT" -> {
                    if (!clientExitAuthorized) {
                        val denyReason = exitAccess.denyReason ?: "Exit relay is restricted to same-local-network peers"
                        session.sendControlJson(
                            JSONObject().apply {
                                put("status", "DENIED")
                                put("error", denyReason)
                            }
                        )
                        return
                    }
                    if (!exitTunnelSemaphore.tryAcquire()) {
                        session.sendControlJson(
                            JSONObject().apply {
                                put("status", "BUSY")
                                put("error", "Exit tunnel concurrency limit reached")
                            }
                        )
                        return
                    }

                    var upstream: Socket? = null
                    try {
                        activeTunnelsCounter.incrementAndGet()
                        onTunnelStateChanged()

                        val targetHost = request.optString("host", "").trim()
                        val targetPort = request.optInt("port", -1)
                        if (targetHost.isBlank() || targetPort !in 1..65535) {
                            session.sendControlJson(
                                JSONObject().apply {
                                    put("status", "ERR")
                                    put("error", "Invalid tunnel target")
                                }
                            )
                            return
                        }

                        if (!isAllowedExitPort(targetPort)) {
                            session.sendControlJson(
                                JSONObject().apply {
                                    put("status", "FORBIDDEN")
                                    put("error", "Exit relay only permits HTTP/HTTPS ports 80 and 443")
                                }
                            )
                            return
                        }

                        val safeAddrs = resolvePublicAddresses(targetHost)
                        if (safeAddrs.isEmpty()) {
                            session.sendControlJson(
                                JSONObject().apply {
                                    put("status", "FORBIDDEN")
                                    put("error", "Target resolved to non-public/blocked IP range")
                                }
                            )
                            return
                        }

                        upstream = Socket()
                        upstream.connect(InetSocketAddress(safeAddrs.first(), targetPort), 10000)
                        upstream.soTimeout = TUNNEL_IDLE_TIMEOUT_MS

                        session.sendControlJson(
                            JSONObject().apply {
                                put("status", "CONNECTED")
                                put("remoteIp", safeAddrs.first().hostAddress ?: targetHost)
                                put("port", targetPort)
                            }
                        )

                        pumpBidirectionalTunnel(
                            session = session,
                            rawSocket = upstream,
                            onBytesMoved = onBytesMoved
                        )
                    } catch (e: Exception) {
                        Log.d(TAG, "Exit tunnel error: ${e.message}")
                        try {
                            session.sendControlJson(
                                JSONObject().apply {
                                    put("status", "ERR")
                                    put("error", e.message ?: "Upstream connection failed")
                                }
                            )
                        } catch (_: Exception) {}
                    } finally {
                        try { upstream?.close() } catch (_: Exception) {}
                        activeTunnelsCounter.decrementAndGet()
                        exitTunnelSemaphore.release()
                        onTunnelStateChanged()
                    }
                }

                else -> {
                    session.sendControlJson(
                        JSONObject().apply {
                            put("status", "ERR")
                            put("error", "Unsupported KZM2 command: $cmd")
                        }
                    )
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Encrypted session ended: ${e.message}")
        } finally {
            try { session?.close() } catch (_: Exception) {}
            try { clientSocket.close() } catch (_: Exception) {}
        }
    }

    /**
     * Queries a remote Kazium peer over an encrypted KZM2 session for its known online peers.
     */
    fun fetchPeersOverEncryptedSession(
        host: String,
        port: Int,
        onBytesMoved: (rxBytes: Long, txBytes: Long) -> Unit = { _, _ -> }
    ): List<JSONObject> {
        var socket: Socket? = null
        var session: EncryptedSession? = null
        return try {
            socket = Socket()
            socket.connect(InetSocketAddress(host, port), 4500)
            socket.soTimeout = 5000
            session = EncryptedSession.openAsInitiator(socket, onBytesMoved)
            session.sendControlJson(JSONObject().apply { put("cmd", "P2P_PEERS") })
            val resp = session.readControlJson() ?: return emptyList()
            if (resp.optString("status") != "OK") return emptyList()
            val arr = resp.optJSONArray("peers") ?: return emptyList()
            val out = mutableListOf<JSONObject>()
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { out.add(it) }
            }
            out
        } catch (_: Exception) {
            emptyList()
        } finally {
            try { session?.close() } catch (_: Exception) {}
            try { socket?.close() } catch (_: Exception) {}
        }
    }

    /**
     * Performs a real encrypted X25519 + ChaCha20-Poly1305 handshake with a Kazium peer,
     * returning real latency and advertised capabilities.
     */
    fun probeEncryptedHandshake(
        host: String,
        port: Int,
        localPeerId: String,
        localNodeName: String,
        listeningPort: Int,
        localPubKeyHex: String,
        pinnedBlocks: Int,
        allowExitRelay: Boolean,
        onBytesMoved: (rxBytes: Long, txBytes: Long) -> Unit = { _, _ -> },
        localIdentityKeyPair: NodeIdentityKeyPair? = null
    ): Pair<Long, PeerCapabilities>? {
        val start = System.currentTimeMillis()
        var socket: Socket? = null
        var session: EncryptedSession? = null
        return try {
            socket = Socket()
            socket.connect(InetSocketAddress(host, port), 4500)
            socket.soTimeout = 5000
            session = EncryptedSession.openAsInitiator(socket, onBytesMoved)
            val clientSig = localIdentityKeyPair?.let { kp ->
                signHandshakePayload(
                    identityKeyPair = kp,
                    roleTag = "CLIENT",
                    sessionTranscriptHashHex = session.sessionTranscriptHashHex,
                    peerId = localPeerId,
                    listeningPort = listeningPort,
                    x25519PubKeyHex = localPubKeyHex
                )
            }
            session.sendControlJson(
                JSONObject().apply {
                    put("cmd", "P2P_HANDSHAKE")
                    put("fromPeerId", localPeerId)
                    put("fromNodeName", localNodeName)
                    put("listeningPort", listeningPort)
                    put("x25519PubKey", localPubKeyHex)
                    put("blocks", pinnedBlocks)
                    put("supportsExitRelay", allowExitRelay)
                    put("protocol", PROTOCOL_VERSION)
                    if (localIdentityKeyPair != null && !clientSig.isNullOrBlank()) {
                        put("identityPubKey", localIdentityKeyPair.publicKeyHex)
                        put("identityFingerprint", localIdentityKeyPair.fingerprint)
                        put("handshakeSignature", clientSig)
                    }
                }
            )
            val resp = session.readControlJson() ?: return null
            val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            if (resp.optString("status") != "OK") return null

            val respPeerId = resp.optString("peerId", "")
            val respListeningPort = resp.optInt("listeningPort", port)
            val respX25519 = resp.optString("x25519PubKey", "")
            val respIdPubHex = resp.optString("identityPubKey", "")
            val respIdFingerprint = resp.optString("identityFingerprint", "")
            val respSignature = resp.optString("handshakeSignature", "")

            val expectedFingerprint = computeIdentityFingerprint(respIdPubHex)
            val signatureValid = if (respIdPubHex.isNotBlank() && respSignature.isNotBlank() && expectedFingerprint.isNotBlank()) {
                val fingerprintMatches = respIdFingerprint.isBlank() || respIdFingerprint.equals(expectedFingerprint, ignoreCase = true)
                fingerprintMatches && verifyPeerHandshakeSignature(
                    roleTag = "SERVER",
                    sessionTranscriptHashHex = session.sessionTranscriptHashHex,
                    peerId = respPeerId,
                    listeningPort = respListeningPort,
                    x25519PubKeyHex = respX25519,
                    identityPubKeyHex = respIdPubHex,
                    signatureHex = respSignature
                )
            } else {
                false
            }

            val capsArr = resp.optJSONArray("capabilities")
            val protocols = mutableListOf<String>()
            if (capsArr != null) {
                for (i in 0 until capsArr.length()) {
                    capsArr.optString(i).takeIf { it.isNotBlank() }?.let { protocols.add(it) }
                }
            }
            val caps = PeerCapabilities(
                peerId = respPeerId,
                nodeName = resp.optString("nodeName", "Kazium Peer ($host)"),
                listeningPort = respListeningPort,
                x25519PublicKeyHex = respX25519,
                pinnedBlocks = resp.optInt("blocks", 0),
                supportsExitRelay = resp.optBoolean("supportsExitRelay", false),
                protocols = protocols,
                identityVerified = signatureValid,
                identityFingerprint = if (signatureValid) expectedFingerprint else "",
                identityPubKeyHex = if (signatureValid) respIdPubHex.lowercase() else "",
                unverifiedPresentedPubKeyHex = if (!signatureValid && respIdPubHex.isNotBlank()) respIdPubHex.lowercase() else ""
            )
            Pair(latency, caps)
        } catch (_: Exception) {
            null
        } finally {
            try { session?.close() } catch (_: Exception) {}
            try { socket?.close() } catch (_: Exception) {}
        }
    }

    /**
     * Resolves DNS over the connected remote Kazium Exit Peer so DNS queries do not hit local ISP.
     */
    fun resolveDnsOverPeer(
        exitHost: String,
        exitPort: Int,
        hostname: String,
        onBytesMoved: (rxBytes: Long, txBytes: Long) -> Unit = { _, _ -> }
    ): List<InetAddress> {
        var socket: Socket? = null
        var session: EncryptedSession? = null
        return try {
            socket = Socket()
            socket.connect(InetSocketAddress(exitHost, exitPort), 5000)
            socket.soTimeout = 7000
            session = EncryptedSession.openAsInitiator(socket, onBytesMoved)
            session.sendControlJson(
                JSONObject().apply {
                    put("cmd", "P2P_DOH_RESOLVE")
                    put("hostname", hostname)
                }
            )
            val resp = session.readControlJson() ?: return emptyList()
            if (resp.optString("status") != "OK") return emptyList()
            val arr = resp.optJSONArray("addresses") ?: return emptyList()
            val out = mutableListOf<InetAddress>()
            for (i in 0 until arr.length()) {
                val ipStr = arr.optString(i, "").trim()
                if (ipStr.isNotEmpty()) {
                    val parsed = InetAddress.getByName(ipStr)
                    // Bind original hostname so OkHttp passes it to SocketFactory & TLS SNI
                    out.add(InetAddress.getByAddress(hostname, parsed.address))
                }
            }
            out
        } catch (_: Exception) {
            emptyList()
        } finally {
            try { session?.close() } catch (_: Exception) {}
            try { socket?.close() } catch (_: Exception) {}
        }
    }

    /**
     * Builds an OkHttpClient whose DNS and TCP streams travel exclusively over an encrypted
     * KZM2 P2P tunnel to the specified remote Kazium Exit Peer.
     */
    fun createExitRoutedHttpClient(
        exitHost: String,
        exitPort: Int,
        onBytesMoved: (rxBytes: Long, txBytes: Long) -> Unit
    ): OkHttpClient {
        val tunnelFactory = MeshExitTunnelSocketFactory(exitHost, exitPort, onBytesMoved)
        return OkHttpClient.Builder()
            .socketFactory(tunnelFactory)
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    val remoteResolved = resolveDnsOverPeer(exitHost, exitPort, hostname, onBytesMoved)
                    if (remoteResolved.isEmpty()) {
                        throw java.net.UnknownHostException("Mesh exit peer could not resolve $hostname")
                    }
                    return remoteResolved
                }
            })
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /**
     * SocketFactory returning a real OS-backed loopback Socket piped cleanly through an
     * encrypted KZM2 P2P_TUNNEL_CONNECT session to the Exit Peer. Conscrypt TLS wraps this
     * Socket natively because it owns a real connected FileDescriptor inside the app UID.
     */
    class MeshExitTunnelSocketFactory(
        private val exitHost: String,
        private val exitPort: Int,
        private val onBytesMoved: (rxBytes: Long, txBytes: Long) -> Unit
    ) : SocketFactory() {

        private val pumpExecutor: ExecutorService = Executors.newCachedThreadPool { runnable ->
            Thread(runnable, "Kazium-ExitTunnel").apply { isDaemon = true }
        }

        override fun createSocket(): Socket = TunneledBridgeSocket()

        override fun createSocket(host: String, port: Int): Socket {
            val s = TunneledBridgeSocket()
            s.connect(InetSocketAddress(host, port), 15000)
            return s
        }

        override fun createSocket(host: String, port: Int, localHost: InetAddress?, localPort: Int): Socket {
            return createSocket(host, port)
        }

        override fun createSocket(host: InetAddress, port: Int): Socket {
            val s = TunneledBridgeSocket()
            s.connect(InetSocketAddress(host, port), 15000)
            return s
        }

        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress?, localPort: Int): Socket {
            return createSocket(address, port)
        }

        private inner class TunneledBridgeSocket : Socket() {
            private var localBridgeClient: Socket? = null
            private var localBridgeServerSocket: ServerSocket? = null
            private var p2pSession: EncryptedSession? = null
            private val isClosedFlag = AtomicBoolean(false)

            override fun connect(endpoint: SocketAddress?) {
                connect(endpoint, 15000)
            }

            override fun connect(endpoint: SocketAddress?, timeout: Int) {
                val isa = endpoint as? InetSocketAddress
                    ?: throw IOException("Unsupported SocketAddress: $endpoint")
                val targetHost = isa.hostString?.takeIf { it.isNotBlank() }
                    ?: isa.address?.hostName
                    ?: isa.address?.hostAddress
                    ?: throw IOException("Missing target host")
                val targetPort = isa.port
                if (!isAllowedExitPort(targetPort)) {
                    throw IOException("Exit relay only allows HTTP/HTTPS ports 80 and 443 (requested $targetPort)")
                }

                val remoteP2pSocket = Socket()
                try { remoteP2pSocket.keepAlive = true } catch (_: Exception) {}
                try { remoteP2pSocket.tcpNoDelay = true } catch (_: Exception) {}
                remoteP2pSocket.connect(InetSocketAddress(exitHost, exitPort), timeout.coerceIn(2000, 15000))
                remoteP2pSocket.soTimeout = TUNNEL_IDLE_TIMEOUT_MS
                val session = EncryptedSession.openAsInitiator(remoteP2pSocket, onBytesMoved)
                p2pSession = session

                session.sendControlJson(
                    JSONObject().apply {
                        put("cmd", "P2P_TUNNEL_CONNECT")
                        put("host", targetHost)
                        put("port", targetPort)
                    }
                )
                val ack = session.readControlJson()
                    ?: throw IOException("Exit peer closed before tunnel confirmation")
                if (ack.optString("status") != "CONNECTED") {
                    session.close()
                    throw IOException(ack.optString("error", "Exit peer refused tunnel"))
                }

                val bridgeServer = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
                localBridgeServerSocket = bridgeServer
                val client = Socket()
                client.connect(InetSocketAddress("127.0.0.1", bridgeServer.localPort), 3000)
                val serverPeer = bridgeServer.accept()
                bridgeServer.close()
                localBridgeClient = client

                pumpExecutor.execute {
                    try {
                        pumpBidirectionalTunnel(session, serverPeer, onBytesMoved)
                    } finally {
                        try { serverPeer.close() } catch (_: Exception) {}
                        try { session.close() } catch (_: Exception) {}
                    }
                }
            }

            override fun getInputStream(): InputStream =
                localBridgeClient?.getInputStream() ?: throw IOException("Not connected")

            override fun getOutputStream(): OutputStream =
                localBridgeClient?.getOutputStream() ?: throw IOException("Not connected")

            override fun setSoTimeout(timeout: Int) {
                localBridgeClient?.soTimeout = timeout
            }

            override fun getSoTimeout(): Int = localBridgeClient?.soTimeout ?: 0

            override fun isConnected(): Boolean = localBridgeClient?.isConnected == true && !isClosedFlag.get()

            override fun isClosed(): Boolean = isClosedFlag.get()

            override fun getInetAddress(): InetAddress? = localBridgeClient?.inetAddress

            override fun getLocalAddress(): InetAddress =
                localBridgeClient?.localAddress ?: InetAddress.getByName("127.0.0.1")

            override fun getPort(): Int = localBridgeClient?.port ?: 0

            override fun getLocalPort(): Int = localBridgeClient?.localPort ?: 0

            override fun getRemoteSocketAddress(): SocketAddress? = localBridgeClient?.remoteSocketAddress

            override fun close() {
                if (isClosedFlag.compareAndSet(false, true)) {
                    try { localBridgeClient?.close() } catch (_: Exception) {}
                    try { localBridgeServerSocket?.close() } catch (_: Exception) {}
                    try { p2pSession?.close() } catch (_: Exception) {}
                }
            }
        }
    }

    private fun pumpBidirectionalTunnel(
        session: EncryptedSession,
        rawSocket: Socket,
        @Suppress("UNUSED_PARAMETER") onBytesMoved: (rxBytes: Long, txBytes: Long) -> Unit
    ) {
        try { rawSocket.keepAlive = true } catch (_: Exception) {}
        try { rawSocket.tcpNoDelay = true } catch (_: Exception) {}
        val rawIn = rawSocket.getInputStream()
        val rawOut = rawSocket.getOutputStream()
        val done = AtomicBoolean(false)

        val rawToSessionThread = Thread({
            val buf = ByteArray(16 * 1024)
            try {
                while (!done.get()) {
                    val read = rawIn.read(buf)
                    if (read <= 0) break
                    val chunk = if (read == buf.size) buf else buf.copyOfRange(0, read)
                    session.sendFrame(FRAME_DATA, chunk)
                }
                try {
                    session.sendFrame(FRAME_CLOSE, byteArrayOf(0))
                } catch (_: Exception) {}
            } catch (_: Exception) {
            } finally {
                done.set(true)
            }
        }, "Kazium-Tunnel-Up").apply {
            isDaemon = true
            start()
        }

        try {
            while (!done.get()) {
                val frame = session.readFrame() ?: break
                when (frame.first) {
                    FRAME_DATA -> {
                        rawOut.write(frame.second)
                        rawOut.flush()
                    }
                    FRAME_CLOSE -> break
                }
            }
        } catch (_: Exception) {
        } finally {
            done.set(true)
            try { rawSocket.close() } catch (_: Exception) {}
            try { rawToSessionThread.join(1000) } catch (_: Exception) {}
        }
    }
}
