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
@Config(sdk = [34])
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
}
