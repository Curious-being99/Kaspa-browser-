package com.example

import com.example.network.KaspaWalletService
import com.example.network.MeshTunnelProtocol
import com.example.network.StunNatDiscovery
import com.example.network.UpnpPortMapper
import com.example.viewmodel.DecentralViewModel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference

class MeshSecurityUnitVerificationTest {

    @Test
    fun exitRelayAllowsOnlyPorts80And443AndBlocksNonPublicAddresses() {
        assertTrue(MeshTunnelProtocol.isAllowedExitPort(80))
        assertTrue(MeshTunnelProtocol.isAllowedExitPort(443))

        for (blocked in listOf(-1, 0, 21, 22, 25, 53, 110, 445, 3306, 8000, 8080, 8443, 65536)) {
            assertFalse("Port $blocked must be disallowed", MeshTunnelProtocol.isAllowedExitPort(blocked))
        }

        // SSRF protection must block loopback, RFC1918, CGNAT, link-local, and mapped loopback
        assertFalse(MeshTunnelProtocol.isPublicRoutableAddress(InetAddress.getByName("127.0.0.1")))
        assertFalse(MeshTunnelProtocol.isPublicRoutableAddress(InetAddress.getByName("10.0.0.5")))
        assertFalse(MeshTunnelProtocol.isPublicRoutableAddress(InetAddress.getByName("172.16.4.2")))
        assertFalse(MeshTunnelProtocol.isPublicRoutableAddress(InetAddress.getByName("192.168.1.1")))
        assertFalse(MeshTunnelProtocol.isPublicRoutableAddress(InetAddress.getByName("100.64.0.10")))
        assertFalse(MeshTunnelProtocol.isPublicRoutableAddress(InetAddress.getByName("169.254.169.254")))
        assertFalse(MeshTunnelProtocol.isPublicRoutableAddress(InetAddress.getByName("::1")))

        // Public internet IPs remain routable
        assertTrue(MeshTunnelProtocol.isPublicRoutableAddress(InetAddress.getByName("1.1.1.1")))
        assertTrue(MeshTunnelProtocol.isPublicRoutableAddress(InetAddress.getByName("93.184.216.34")))
    }

    @Test
    fun liveKzm2EncryptedSessionTranscriptBindsMutualSchnorrIdentityVerification() {
        val serverIdentity = MeshTunnelProtocol.createIdentityKeyPairFromSecret(ByteArray(32) { (it + 13).toByte() })
        val clientIdentity = MeshTunnelProtocol.createIdentityKeyPairFromSecret(ByteArray(32) { (it + 47).toByte() })

        assertTrue(serverIdentity.fingerprint.startsWith("SHA256:"))
        assertEquals(64, serverIdentity.publicKeyHex.length)
        assertEquals(serverIdentity.fingerprint, MeshTunnelProtocol.computeIdentityFingerprint(serverIdentity.publicKeyHex))

        val server = ServerSocket(0, 2, InetAddress.getByName("127.0.0.1"))
        val serverTranscriptRef = AtomicReference<String>()
        val serverVerifiedClientRef = AtomicReference<Boolean>(false)
        val serverErrorRef = AtomicReference<Throwable?>()

        val serverThread = Thread {
            try {
                server.accept().use { client ->
                    val session = MeshTunnelProtocol.EncryptedSession.acceptAsResponder(
                        socket = client,
                        alreadyReadMagic = false
                    )
                    serverTranscriptRef.set(session.sessionTranscriptHashHex)

                    // Sign server identity bound to the live KZM2 session transcript
                    val serverSig = MeshTunnelProtocol.signHandshakePayload(
                        identityKeyPair = serverIdentity,
                        roleTag = "SERVER",
                        sessionTranscriptHashHex = session.sessionTranscriptHashHex,
                        peerId = "12D3KooWSignedNode",
                        listeningPort = server.localPort,
                        x25519PubKeyHex = "11223344"
                    )
                    val serverFramePayload = "${serverIdentity.publicKeyHex}|$serverSig".toByteArray(Charsets.UTF_8)
                    session.sendFrame(MeshTunnelProtocol.FRAME_DATA, serverFramePayload)

                    val clientFrame = session.readFrame()
                    assertNotNull(clientFrame)
                    assertEquals(MeshTunnelProtocol.FRAME_DATA, clientFrame!!.first)
                    val parts = String(clientFrame.second, Charsets.UTF_8).split("|")
                    assertEquals(2, parts.size)

                    val clientVerified = MeshTunnelProtocol.verifyPeerHandshakeSignature(
                        roleTag = "CLIENT",
                        sessionTranscriptHashHex = session.sessionTranscriptHashHex,
                        peerId = "12D3KooWClientPeer",
                        listeningPort = 8080,
                        x25519PubKeyHex = "aabbccdd",
                        identityPubKeyHex = parts[0],
                        signatureHex = parts[1]
                    )
                    serverVerifiedClientRef.set(clientVerified)
                    session.close()
                }
            } catch (t: Throwable) {
                serverErrorRef.set(t)
            }
        }.apply {
            isDaemon = true
            start()
        }

        try {
            Socket("127.0.0.1", server.localPort).use { raw ->
                val session = MeshTunnelProtocol.EncryptedSession.openAsInitiator(raw)
                assertEquals(64, session.sessionTranscriptHashHex.length)

                val serverFrame = session.readFrame()
                assertNotNull(serverFrame)
                assertEquals(MeshTunnelProtocol.FRAME_DATA, serverFrame!!.first)
                val serverParts = String(serverFrame.second, Charsets.UTF_8).split("|")
                assertEquals(2, serverParts.size)

                val serverVerified = MeshTunnelProtocol.verifyPeerHandshakeSignature(
                    roleTag = "SERVER",
                    sessionTranscriptHashHex = session.sessionTranscriptHashHex,
                    peerId = "12D3KooWSignedNode",
                    listeningPort = server.localPort,
                    x25519PubKeyHex = "11223344",
                    identityPubKeyHex = serverParts[0],
                    signatureHex = serverParts[1]
                )
                assertTrue("Server static BIP-340 Schnorr signature must verify", serverVerified)
                assertEquals(serverIdentity.publicKeyHex, serverParts[0])

                // Send client's signed identity over the encrypted ChaCha20-Poly1305 channel
                val clientSig = MeshTunnelProtocol.signHandshakePayload(
                    identityKeyPair = clientIdentity,
                    roleTag = "CLIENT",
                    sessionTranscriptHashHex = session.sessionTranscriptHashHex,
                    peerId = "12D3KooWClientPeer",
                    listeningPort = 8080,
                    x25519PubKeyHex = "aabbccdd"
                )
                session.sendFrame(
                    MeshTunnelProtocol.FRAME_DATA,
                    "${clientIdentity.publicKeyHex}|$clientSig".toByteArray(Charsets.UTF_8)
                )

                serverThread.join(2000)
                if (serverErrorRef.get() != null) throw serverErrorRef.get()!!
                assertEquals(session.sessionTranscriptHashHex, serverTranscriptRef.get())
                assertTrue("Responder must verify client static Schnorr signature", serverVerifiedClientRef.get())

                // Any field mismatch / MITM replay must fail verification
                assertFalse(
                    MeshTunnelProtocol.verifyPeerHandshakeSignature(
                        roleTag = "SERVER",
                        sessionTranscriptHashHex = "00".repeat(32),
                        peerId = "12D3KooWSignedNode",
                        listeningPort = server.localPort,
                        x25519PubKeyHex = "11223344",
                        identityPubKeyHex = serverParts[0],
                        signatureHex = serverParts[1]
                    )
                )
                assertFalse(
                    MeshTunnelProtocol.verifyPeerHandshakeSignature(
                        roleTag = "CLIENT",
                        sessionTranscriptHashHex = session.sessionTranscriptHashHex,
                        peerId = "12D3KooWSignedNode",
                        listeningPort = server.localPort,
                        x25519PubKeyHex = "11223344",
                        identityPubKeyHex = serverParts[0],
                        signatureHex = serverParts[1]
                    )
                )
                assertFalse(
                    MeshTunnelProtocol.verifyPeerHandshakeSignature(
                        roleTag = "SERVER",
                        sessionTranscriptHashHex = session.sessionTranscriptHashHex,
                        peerId = "12D3KooWSignedNode",
                        listeningPort = server.localPort,
                        x25519PubKeyHex = "11223344",
                        identityPubKeyHex = clientIdentity.publicKeyHex,
                        signatureHex = serverParts[1]
                    )
                )
                assertFalse(
                    MeshTunnelProtocol.verifyPeerHandshakeSignature(
                        roleTag = "SERVER",
                        sessionTranscriptHashHex = session.sessionTranscriptHashHex,
                        peerId = "12D3KooWSignedNode",
                        listeningPort = server.localPort,
                        x25519PubKeyHex = "11223344",
                        identityPubKeyHex = serverParts[0],
                        signatureHex = "ff".repeat(64)
                    )
                )
                session.close()
            }
        } finally {
            try { server.close() } catch (_: Exception) {}
            serverThread.join(1000)
        }
    }

    @Test
    fun stunRfc5389Ipv4Ipv6AndUpnpIgdXmlParsersWorkAccurately() {
        val txId = ByteArray(12) { (it + 3).toByte() }
        val magicCookie = 0x2112A442
        val targetPort = 49152
        val xorPort = targetPort xor (magicCookie ushr 16)
        val rawIp = byteArrayOf(198.toByte(), 51, 100, 77)
        val cookieBytes = ByteBuffer.allocate(4).putInt(magicCookie).array()
        val xorIp = ByteArray(4) { i -> (rawIp[i].toInt() xor cookieBytes[i].toInt()).toByte() }

        val packet = ByteBuffer.allocate(32).apply {
            putShort(0x0101)
            putShort(12)
            putInt(magicCookie)
            put(txId)
            putShort(0x0020) // XOR-MAPPED-ADDRESS
            putShort(8)
            put(0)
            put(1) // IPv4
            putShort(xorPort.toShort())
            put(xorIp)
        }.array()

        val mapped = StunNatDiscovery.parseBindingResponse(packet, packet.size, txId, "unit-stun")
        assertNotNull(mapped)
        assertEquals("198.51.100.77", mapped!!.publicIp)
        assertEquals(49152, mapped.publicPort)
        assertArrayEquals(txId, packet.copyOfRange(8, 20))

        // Verify IPv6 XOR-MAPPED-ADDRESS decoding (RFC 5389 section 15.2)
        val v6Raw = InetAddress.getByName("2001:db8::42").address
        val cookiePlusTx = cookieBytes + txId
        val xorV6 = ByteArray(16) { i -> (v6Raw[i].toInt() xor cookiePlusTx[i].toInt()).toByte() }
        val packetV6 = ByteBuffer.allocate(44).apply {
            putShort(0x0101)
            putShort(24)
            putInt(magicCookie)
            put(txId)
            putShort(0x0020)
            putShort(20)
            put(0)
            put(2) // IPv6
            putShort(xorPort.toShort())
            put(xorV6)
        }.array()
        val mappedV6 = StunNatDiscovery.parseBindingResponse(packetV6, packetV6.size, txId, "unit-stun-v6")
        assertNotNull(mappedV6)
        assertEquals(49152, mappedV6!!.publicPort)
        assertEquals(InetAddress.getByName("2001:db8::42").hostAddress, mappedV6.publicIp)

        // UPnP IGD XML parser
        val igdXml = """
            <root><device><serviceList><service>
                <serviceType>urn:schemas-upnp-org:service:WANIPConnection:1</serviceType>
                <controlURL>/upnp/control/WANIPConn1</controlURL>
            </service></serviceList></device></root>
        """.trimIndent()
        val control = UpnpPortMapper.parseIgdControlUrl("http://192.168.0.1:49152/igd.xml", igdXml)
        assertNotNull(control)
        assertEquals("urn:schemas-upnp-org:service:WANIPConnection:1", control!!.first)
        assertEquals("http://192.168.0.1:49152/upnp/control/WANIPConn1", control.second)
    }

    @Test
    fun kcc20BroadcastTimeoutShowsHistoryWarningAndNeverSaysFailed() {
        val expectedMsg = "The transaction may have been sent. Check your history before trying again."

        // 1. withTimeoutOrNull timeout (receipt = null)
        val nullReceiptRes = DecentralViewModel.resolveKcc20BroadcastFailure(
            receipt = null,
            txId = "aa".repeat(32)
        )
        assertTrue(nullReceiptRes.isFailure)
        val nullErr = nullReceiptRes.exceptionOrNull()!!
        assertTrue(DecentralViewModel.isKcc20BroadcastTimeout(nullErr))
        assertEquals(expectedMsg, nullErr.message)
        assertFalse(nullErr.message!!.contains("failed", ignoreCase = true))

        // 2. SocketTimeoutException wrapped in IOException
        val wrappedTimeoutRes = DecentralViewModel.resolveKcc20BroadcastFailure(
            receipt = null,
            txId = "bb".repeat(32),
            cause = IOException("Wrapper", SocketTimeoutException("Read timed out"))
        )
        val wrappedErr = wrappedTimeoutRes.exceptionOrNull()!!
        assertTrue(DecentralViewModel.isKcc20BroadcastTimeout(wrappedErr))
        assertEquals(expectedMsg, wrappedErr.message)
        assertFalse(wrappedErr.message!!.contains("failed", ignoreCase = true))

        // 3. DappBroadcastReceipt flagged with isTimeout = true or timeout text
        val flaggedReceiptRes = DecentralViewModel.resolveKcc20BroadcastFailure(
            receipt = KaspaWalletService.DappBroadcastReceipt(
                accepted = false,
                transactionId = "cc".repeat(32),
                error = "Connection error (https://api.kaspa.org/transactions): timeout",
                isTimeout = true
            ),
            txId = "cc".repeat(32)
        )
        val receiptErr = flaggedReceiptRes.exceptionOrNull()!!
        assertTrue(DecentralViewModel.isKcc20BroadcastTimeout(receiptErr))
        assertEquals(expectedMsg, receiptErr.message)

        val unflaggedTimeoutTextRes = DecentralViewModel.resolveKcc20BroadcastFailure(
            receipt = KaspaWalletService.DappBroadcastReceipt(
                accepted = false,
                transactionId = "dd".repeat(32),
                error = "Connection error (https://api.kaspa.org/transactions): Read timed out",
                isTimeout = false
            ),
            txId = "dd".repeat(32)
        )
        assertEquals(expectedMsg, unflaggedTimeoutTextRes.exceptionOrNull()!!.message)

        // 4. UI state conversion sets isBroadcastTimeout = true and contains no "failed"
        val uiState = DecentralViewModel.toKcc20TransferErrorUiState(
            err = receiptErr,
            contractId = "ee".repeat(32),
            ticker = "KB",
            amountDisplay = "10",
            recipientAddress = "kaspa:qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqkx9awp4e"
        )
        assertTrue(uiState.isBroadcastTimeout)
        assertEquals(expectedMsg, uiState.error)
        assertFalse(uiState.error!!.contains("failed", ignoreCase = true))
        assertFalse(uiState.statusMessage.contains("failed", ignoreCase = true))

        // 5. Genuine consensus rejection is NOT treated as a timeout
        val rejectedRes = DecentralViewModel.resolveKcc20BroadcastFailure(
            receipt = KaspaWalletService.DappBroadcastReceipt(
                accepted = false,
                transactionId = "",
                error = "Kaspa node returned (400): consensus error orphan",
                isTimeout = false
            ),
            txId = ""
        )
        val rejectedErr = rejectedRes.exceptionOrNull()!!
        assertFalse(DecentralViewModel.isKcc20BroadcastTimeout(rejectedErr))
        val rejectedUi = DecentralViewModel.toKcc20TransferErrorUiState(
            err = rejectedErr,
            contractId = "ee".repeat(32),
            ticker = "KB",
            amountDisplay = "10",
            recipientAddress = "kaspa:qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqkx9awp4e"
        )
        assertFalse(rejectedUi.isBroadcastTimeout)
    }
}
