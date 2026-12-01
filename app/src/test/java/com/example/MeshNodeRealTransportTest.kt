package com.example

import androidx.room.Room
import com.example.data.AppDatabase
import com.example.data.PeerEntity
import com.example.network.LocalNodeManager
import com.example.network.MeshTunnelProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MeshNodeRealTransportTest {

    @Test
    fun ssrfGuardBlocksPrivateLoopbackAndLinkLocalAddresses() {
        assertFalse(MeshTunnelProtocol.isPublicRoutableAddress(InetAddress.getByName("127.0.0.1")))
        assertFalse(MeshTunnelProtocol.isPublicRoutableAddress(InetAddress.getByName("10.0.0.1")))
        assertFalse(MeshTunnelProtocol.isPublicRoutableAddress(InetAddress.getByName("192.168.1.1")))
        assertFalse(MeshTunnelProtocol.isPublicRoutableAddress(InetAddress.getByName("172.16.5.4")))
        assertFalse(MeshTunnelProtocol.isPublicRoutableAddress(InetAddress.getByName("169.254.169.254")))
        assertFalse(MeshTunnelProtocol.isPublicRoutableAddress(InetAddress.getByName("100.64.0.1")))
        assertFalse(MeshTunnelProtocol.isPublicRoutableAddress(InetAddress.getByName("0.0.0.0")))
        assertFalse(MeshTunnelProtocol.isPublicRoutableAddress(InetAddress.getByName("::1")))
        assertTrue(MeshTunnelProtocol.resolvePublicAddresses("localhost").isEmpty())

        assertTrue(MeshTunnelProtocol.isPublicRoutableAddress(InetAddress.getByName("1.1.1.1")))
        assertTrue(MeshTunnelProtocol.isPublicRoutableAddress(InetAddress.getByName("8.8.8.8")))
    }

    @Test
    fun encryptedSessionRoundtripVerifiesHandshakeGossipAndSsrfDenial() {
        val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        val sem = Semaphore(4)
        val activeTunnels = AtomicInteger(0)
        val rxTotal = AtomicLong(0L)
        val txTotal = AtomicLong(0L)

        val serverThread = Thread {
            repeat(3) {
                val client = server.accept()
                val magic = ByteArray(4)
                client.getInputStream().read(magic)
                assertTrue(magic.contentEquals(MeshTunnelProtocol.MAGIC))
                MeshTunnelProtocol.handleIncomingEncryptedSession(
                    clientSocket = client,
                    localPeerId = "12D3KooWRemoteTestNode",
                    localNodeName = "RemoteTestKazium",
                    listeningPort = server.localPort,
                    localPubKeyHex = "00112233",
                    pinnedBlocksProvider = { 5 },
                    onlinePeersProvider = {
                        JSONArray().put(
                            JSONObject().apply {
                                put("peerId", "12D3KooWGossipPeer1")
                                put("name", "GossipNode")
                                put("host", "203.0.113.10")
                                put("port", 8080)
                            }
                        )
                    },
                    allowExitRelay = { true },
                    exitTunnelSemaphore = sem,
                    activeTunnelsCounter = activeTunnels,
                    onBytesMoved = { _, _ -> },
                    onTunnelStateChanged = {}
                )
            }
        }.apply {
            isDaemon = true
            start()
        }

        try {
            // 1. Real Encrypted Handshake
            val probe = MeshTunnelProtocol.probeEncryptedHandshake(
                host = "127.0.0.1",
                port = server.localPort,
                localPeerId = "12D3KooWLocalTest",
                localNodeName = "LocalTest",
                listeningPort = 8080,
                localPubKeyHex = "aabbcc",
                pinnedBlocks = 2,
                allowExitRelay = false,
                onBytesMoved = { r, t -> rxTotal.addAndGet(r); txTotal.addAndGet(t) }
            )
            assertNotNull("Encrypted KZM2 handshake must succeed", probe)
            val (_, caps) = probe!!
            assertEquals("12D3KooWRemoteTestNode", caps.peerId)
            assertEquals("RemoteTestKazium", caps.nodeName)
            assertEquals(5, caps.pinnedBlocks)
            assertTrue(caps.supportsExitRelay)
            assertTrue("Exact RX bytes must be > 0", rxTotal.get() > 0L)
            assertTrue("Exact TX bytes must be > 0", txTotal.get() > 0L)

            // 2. Real Encrypted Peer Exchange (Gossip)
            val gossip = MeshTunnelProtocol.fetchPeersOverEncryptedSession("127.0.0.1", server.localPort)
            assertEquals(1, gossip.size)
            assertEquals("12D3KooWGossipPeer1", gossip[0].getString("peerId"))

            // 3. Real SSRF Enforcement over Encrypted Exit Tunnel Request
            Socket("127.0.0.1", server.localPort).use { rawSock ->
                val session = MeshTunnelProtocol.EncryptedSession.openAsInitiator(rawSock)
                session.sendControlJson(
                    JSONObject().apply {
                        put("cmd", "P2P_TUNNEL_CONNECT")
                        put("host", "192.168.1.1")
                        put("port", 80)
                    }
                )
                val resp = session.readControlJson()
                assertNotNull(resp)
                assertEquals("FORBIDDEN", resp!!.getString("status"))
                session.close()
            }
        } finally {
            try { server.close() } catch (_: Exception) {}
            serverThread.join(1000)
        }
    }

    @Test
    fun localNodeManagerUsesZeroSyntheticMetricsAndNoHardcodedSavings() {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val cancelledScope = CoroutineScope(Job().apply { cancel() })
        try {
            val manager = LocalNodeManager(context, db, cancelledScope)
            val initial = manager.metrics.value
            assertEquals(0, initial.activePeers)
            assertEquals(0, initial.meshHealthPercentage)
            assertEquals(0L, initial.p2pBandwidthSavedBytes)
            assertEquals(0L, initial.p2pRxBytes)
            assertEquals(0L, initial.p2pTxBytes)
            assertFalse(initial.isOnline)

            // Recording HTTP traffic with unknown byte length (0L) must NOT fabricate 350KB or 20% saved bytes
            manager.recordBrowserTraffic(0L, "https://example.com")
            val afterHttp = manager.metrics.value
            assertEquals(0L, afterHttp.p2pBandwidthSavedBytes)
            assertEquals(1, afterHttp.centralRequestsResolved)

            // Selecting an Exit Peer updates active exit state honestly
            val peer = PeerEntity(
                peerId = "12D3KooWExitNode1",
                name = "PeerExit",
                multiaddress = "/ip4/203.0.113.5/tcp/8080",
                latencyMs = 45L,
                isOnline = true,
                blocksShared = 3,
                region = "Exit Relay · KZM2",
                isBootstrap = false
            )
            assertTrue(manager.connectBrowserToExitPeer(peer))
            assertTrue(manager.isBrowserExitRoutingActive())
            assertEquals("PeerExit", manager.metrics.value.activeExitPeerName)

            manager.disconnectBrowserExitPeer()
            assertFalse(manager.isBrowserExitRoutingActive())
        } finally {
            db.close()
        }
    }

    @Test
    fun localNodeManagerClickToStartAndClickToStopOnly() {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val cancelledScope = CoroutineScope(Job().apply { cancel() })
        try {
            val manager = LocalNodeManager(context, db, cancelledScope)
            // Strictly starts stopped (no automatic start on cold launch)
            assertFalse(manager.metrics.value.isDaemonRunning)
            assertEquals("Stopped", manager.metrics.value.daemonStatusText)
            assertEquals(0.0, manager.metrics.value.currentStreamSpeedKbps, 0.001)

            // Click to start
            manager.startDaemon()
            assertTrue(manager.metrics.value.isDaemonRunning)

            // Click to stop
            manager.stopDaemon()
            assertFalse(manager.metrics.value.isDaemonRunning)
            assertEquals("Stopped", manager.metrics.value.daemonStatusText)
            assertEquals(0.0, manager.metrics.value.currentStreamSpeedKbps, 0.001)
        } finally {
            db.close()
        }
    }

    @Test
    fun mediaPlaybackCacheExclusionAndScriptChecks() {
        assertFalse(com.example.network.WebViewAssetLruCache.shouldCache("https://cdn.example.com/assets/video.mp4"))
        assertFalse(com.example.network.WebViewAssetLruCache.shouldCache("https://cdn.example.com/static/chunk.m4s"))
        assertFalse(com.example.network.WebViewAssetLruCache.shouldCache("https://cdn.example.com/stream/playlist.m3u8"))
        assertFalse(com.example.network.WebViewAssetLruCache.shouldCache("https://example.com/videoplayback?id=123"))
        assertTrue(com.example.network.WebViewAssetLruCache.shouldCache("https://cdn.example.com/static/app.js"))

        val script = com.example.util.BrowserBackgroundPlayback.getBackgroundPlaybackScript()
        assertTrue(script.contains("lastVisibilityTransitionTime"))
        assertTrue(script.contains("recentlyBackgrounded && !isUserTriggered"))
    }

    @Test
    fun exitRelayRestrictsTargetPortsToHttpAndHttpsOnly() {
        assertTrue(MeshTunnelProtocol.isAllowedExitPort(80))
        assertTrue(MeshTunnelProtocol.isAllowedExitPort(443))
        assertFalse(MeshTunnelProtocol.isAllowedExitPort(22))
        assertFalse(MeshTunnelProtocol.isAllowedExitPort(25))
        assertFalse(MeshTunnelProtocol.isAllowedExitPort(3306))
        assertFalse(MeshTunnelProtocol.isAllowedExitPort(8080))

        val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        val sem = Semaphore(2)
        val activeTunnels = AtomicInteger(0)
        val serverThread = Thread {
            val client = server.accept()
            val magic = ByteArray(4)
            client.getInputStream().read(magic)
            MeshTunnelProtocol.handleIncomingEncryptedSession(
                clientSocket = client,
                localPeerId = "12D3KooWExitPortGuard",
                localNodeName = "ExitPortGuard",
                listeningPort = server.localPort,
                localPubKeyHex = "001122",
                pinnedBlocksProvider = { 0 },
                onlinePeersProvider = { JSONArray() },
                allowExitRelay = { true },
                exitTunnelSemaphore = sem,
                activeTunnelsCounter = activeTunnels,
                onBytesMoved = { _, _ -> },
                onTunnelStateChanged = {}
            )
        }.apply {
            isDaemon = true
            start()
        }

        try {
            Socket("127.0.0.1", server.localPort).use { raw ->
                val session = MeshTunnelProtocol.EncryptedSession.openAsInitiator(raw)
                session.sendControlJson(
                    JSONObject().apply {
                        put("cmd", "P2P_TUNNEL_CONNECT")
                        put("host", "1.1.1.1")
                        put("port", 22)
                    }
                )
                val resp = session.readControlJson()
                assertNotNull(resp)
                assertEquals("FORBIDDEN", resp!!.getString("status"))
                session.close()
            }
        } finally {
            try { server.close() } catch (_: Exception) {}
            serverThread.join(1000)
        }
    }

    @Test
    fun signedHandshakeVerifiesStaticKeyAndRejectsForgedOrMismatchedTranscript() {
        val serverIdentity = MeshTunnelProtocol.createIdentityKeyPairFromSecret(ByteArray(32) { (it + 7).toByte() })
        val clientIdentity = MeshTunnelProtocol.createIdentityKeyPairFromSecret(ByteArray(32) { (it + 31).toByte() })
        val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        val sem = Semaphore(2)
        val activeTunnels = AtomicInteger(0)

        val serverThread = Thread {
            val client = server.accept()
            val magic = ByteArray(4)
            client.getInputStream().read(magic)
            MeshTunnelProtocol.handleIncomingEncryptedSession(
                clientSocket = client,
                localPeerId = "12D3KooWSignedServer",
                localNodeName = "SignedServer",
                listeningPort = server.localPort,
                localPubKeyHex = "11223344",
                pinnedBlocksProvider = { 4 },
                onlinePeersProvider = { JSONArray() },
                allowExitRelay = { false },
                exitTunnelSemaphore = sem,
                activeTunnelsCounter = activeTunnels,
                onBytesMoved = { _, _ -> },
                onTunnelStateChanged = {},
                localIdentityKeyPair = serverIdentity
            )
        }.apply {
            isDaemon = true
            start()
        }

        try {
            val probe = MeshTunnelProtocol.probeEncryptedHandshake(
                host = "127.0.0.1",
                port = server.localPort,
                localPeerId = "12D3KooWSignedClient",
                localNodeName = "SignedClient",
                listeningPort = 8080,
                localPubKeyHex = "aabbccdd",
                pinnedBlocks = 1,
                allowExitRelay = false,
                localIdentityKeyPair = clientIdentity
            )
            assertNotNull(probe)
            val (_, caps) = probe!!
            assertTrue("Server static Schnorr handshake signature must verify", caps.identityVerified)
            assertEquals(serverIdentity.fingerprint, caps.identityFingerprint)
            assertEquals(serverIdentity.publicKeyHex, caps.identityPubKeyHex)

            // Signature computed for one session transcript MUST NOT verify against a different transcript (MitM defense)
            val realSig = MeshTunnelProtocol.signHandshakePayload(
                identityKeyPair = serverIdentity,
                roleTag = "SERVER",
                sessionTranscriptHashHex = "aa".repeat(32),
                peerId = "12D3KooWSignedServer",
                listeningPort = server.localPort,
                x25519PubKeyHex = "11223344"
            )
            assertTrue(
                MeshTunnelProtocol.verifyPeerHandshakeSignature(
                    roleTag = "SERVER",
                    sessionTranscriptHashHex = "aa".repeat(32),
                    peerId = "12D3KooWSignedServer",
                    listeningPort = server.localPort,
                    x25519PubKeyHex = "11223344",
                    identityPubKeyHex = serverIdentity.publicKeyHex,
                    signatureHex = realSig
                )
            )
            assertFalse(
                MeshTunnelProtocol.verifyPeerHandshakeSignature(
                    roleTag = "SERVER",
                    sessionTranscriptHashHex = "bb".repeat(32),
                    peerId = "12D3KooWSignedServer",
                    listeningPort = server.localPort,
                    x25519PubKeyHex = "11223344",
                    identityPubKeyHex = serverIdentity.publicKeyHex,
                    signatureHex = realSig
                )
            )
            assertFalse(
                MeshTunnelProtocol.verifyPeerHandshakeSignature(
                    roleTag = "SERVER",
                    sessionTranscriptHashHex = "aa".repeat(32),
                    peerId = "12D3KooWSignedServer",
                    listeningPort = server.localPort,
                    x25519PubKeyHex = "11223344",
                    identityPubKeyHex = clientIdentity.publicKeyHex,
                    signatureHex = realSig
                )
            )
        } finally {
            try { server.close() } catch (_: Exception) {}
            serverThread.join(1000)
        }
    }

    @Test
    fun stunAndUpnpParsersDecodeRealPacketsAndXml() {
        val txId = ByteArray(12) { (it + 1).toByte() }
        // Craft RFC 5389 Binding Success Response with XOR-MAPPED-ADDRESS = 203.0.113.42:54321
        val magicCookie = 0x2112A442
        val targetPort = 54321
        val xorPort = targetPort xor (magicCookie ushr 16)
        val rawIp = byteArrayOf(203.toByte(), 0, 113, 42)
        val cookieBytes = java.nio.ByteBuffer.allocate(4).putInt(magicCookie).array()
        val xorIp = ByteArray(4) { i -> (rawIp[i].toInt() xor cookieBytes[i].toInt()).toByte() }

        val packet = java.nio.ByteBuffer.allocate(32).apply {
            putShort(0x0101) // Binding Response
            putShort(12)     // Attribute length (4 hdr + 8 value)
            putInt(magicCookie)
            put(txId)
            putShort(0x0020) // XOR-MAPPED-ADDRESS
            putShort(8)
            put(0)
            put(1)           // IPv4 family
            putShort(xorPort.toShort())
            put(xorIp)
        }.array()

        val parsed = com.example.network.StunNatDiscovery.parseBindingResponse(packet, packet.size, txId, "test-stun")
        assertNotNull(parsed)
        assertEquals("203.0.113.42", parsed!!.publicIp)
        assertEquals(54321, parsed.publicPort)

        val igdXml = """
            <root><device><serviceList><service>
                <serviceType>urn:schemas-upnp-org:service:WANIPConnection:1</serviceType>
                <controlURL>/ctl/IPConn</controlURL>
            </service></serviceList></device></root>
        """.trimIndent()
        val parsedUpnp = com.example.network.UpnpPortMapper.parseIgdControlUrl("http://192.168.1.1:5000/rootDesc.xml", igdXml)
        assertNotNull(parsedUpnp)
        assertEquals("urn:schemas-upnp-org:service:WANIPConnection:1", parsedUpnp!!.first)
        assertEquals("http://192.168.1.1:5000/ctl/IPConn", parsedUpnp.second)
    }
}
