package com.example

import androidx.room.Room
import com.example.data.AppDatabase
import com.example.data.PeerEntity
import com.example.model.NetworkProtocol
import com.example.model.VerificationStatus
import com.example.network.CryptoUtils
import com.example.network.DualStackResolver
import com.example.network.KaspaWalletService
import com.example.network.KrpRelayDaemon
import com.example.network.LocalNodeManager
import com.example.network.MeshTunnelProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Pure-JVM integration and security tests verifying real browser-to-browser decentralized
 * node connectivity, store-and-forward continuity when peers disconnect, E2E multi-hop relay
 * forwarding, fail-closed exit failover, stream transport (Bluetooth/pipe style), and active
 * MITM / tamper / downgrade / SSRF / loop defenses.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MeshBrowserToBrowserResilienceTest {

    private fun createSignedBlock(
        title: String,
        content: String,
        protocolPrefix: String,
        authorPeerId: String,
        authorKey: MeshTunnelProtocol.NodeIdentityKeyPair
    ): MeshTunnelProtocol.MeshContentBlock {
        val cid = CryptoUtils.generateCid(content)
        val sha = CryptoUtils.sha256(content)
        val digest = CryptoUtils.kaspaPersonalMessageHash((content + protocolPrefix).toByteArray(Charsets.UTF_8))
        val sig = CryptoUtils.signSchnorr(authorKey.privateKey, digest)
        return MeshTunnelProtocol.MeshContentBlock(
            cid = cid,
            title = title,
            content = content,
            contentType = "text/html",
            sizeBytes = content.toByteArray(Charsets.UTF_8).size.toLong(),
            sha256Hash = sha,
            protocolPrefix = protocolPrefix,
            authorPeerId = authorPeerId,
            authorAddress = authorKey.publicKeyHex,
            signature = sig,
            createdAt = System.currentTimeMillis()
        )
    }

    private fun toSummary(b: MeshTunnelProtocol.MeshContentBlock) = MeshTunnelProtocol.MeshContentSummary(
        cid = b.cid,
        title = b.title,
        contentType = b.contentType,
        sizeBytes = b.sizeBytes,
        sha256Hash = b.sha256Hash,
        protocolPrefix = b.protocolPrefix,
        authorPeerId = b.authorPeerId,
        authorAddress = b.authorAddress,
        signature = b.signature,
        createdAt = b.createdAt
    )

    private inner class TestMeshNode(
        val peerId: String,
        val nodeName: String,
        val identityKey: MeshTunnelProtocol.NodeIdentityKeyPair,
        val allowExitRelay: Boolean = false,
        val allowRelayForwarding: Boolean = true,
        val relayTargetResolver: ((String) -> List<InetAddress>)? = null,
        val knownPeerTargetValidator: ((String, Int) -> Boolean)? = null
    ) : AutoCloseable {
        val store = ConcurrentHashMap<String, MeshTunnelProtocol.MeshContentBlock>()
        val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val port: Int get() = server.localPort
        val x25519Priv = ByteArray(32) { (it + peerId.hashCode()).toByte() }
        val x25519PubHex = CryptoUtils.bytesToHex(KrpRelayDaemon.x25519PublicFromPrivate(x25519Priv))
        private val exitSem = Semaphore(4)
        private val relaySem = Semaphore(4)
        private val activeTunnels = AtomicInteger(0)
        private val running = AtomicBoolean(true)

        private val acceptThread = Thread({
            while (running.get() && !server.isClosed) {
                val client = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                Thread({
                    try {
                        val magic = ByteArray(4)
                        val inp = client.getInputStream()
                        var got = 0
                        while (got < 4) {
                            val r = inp.read(magic, got, 4 - got)
                            if (r <= 0) break
                            got += r
                        }
                        if (got != 4 || !magic.contentEquals(MeshTunnelProtocol.MAGIC)) {
                            client.getOutputStream().write(
                                "HTTP/1.1 426 Upgrade Required\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8)
                            )
                            client.close()
                            return@Thread
                        }
                        MeshTunnelProtocol.handleIncomingEncryptedSession(
                            clientSocket = client,
                            localPeerId = peerId,
                            localNodeName = nodeName,
                            listeningPort = server.localPort,
                            localPubKeyHex = x25519PubHex,
                            pinnedBlocksProvider = { store.size },
                            onlinePeersProvider = { JSONArray() },
                            allowExitRelay = { allowExitRelay },
                            exitTunnelSemaphore = exitSem,
                            activeTunnelsCounter = activeTunnels,
                            onBytesMoved = { _, _ -> },
                            onTunnelStateChanged = {},
                            localIdentityKeyPair = identityKey,
                            allowRemoteInternetExit = { true },
                            contentCatalogProvider = { store.values.map { toSummary(it) } },
                            contentFetcher = { query ->
                                store[query] ?: store.values.firstOrNull {
                                    it.cid.equals(query, ignoreCase = true) ||
                                        it.protocolPrefix.contains(query, ignoreCase = true) ||
                                        it.title.contains(query, ignoreCase = true)
                                }
                            },
                            allowRelayForwarding = { allowRelayForwarding },
                            relayForwardSemaphore = relaySem,
                            relayTargetResolver = relayTargetResolver,
                            knownPeerTargetValidator = knownPeerTargetValidator
                        )
                    } catch (_: Exception) {
                        try { client.close() } catch (_: Exception) {}
                    }
                }, "NodeWorker-$peerId").apply {
                    isDaemon = true
                    start()
                }
            }
        }, "NodeAccept-$peerId").apply {
            isDaemon = true
            start()
        }

        val isStopped: Boolean
            get() = server.isClosed && !acceptThread.isAlive

        fun seed(block: MeshTunnelProtocol.MeshContentBlock) {
            store[block.cid] = block
        }

        override fun close() {
            running.set(false)
            try { server.close() } catch (_: Exception) {}
            try {
                acceptThread.join(1_000)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    @Test
    fun browserToBrowserDirectEncryptedContentFetchAndSignatureVerification() {
        val aliceId = MeshTunnelProtocol.createIdentityKeyPairFromSecret(ByteArray(32) { (it + 11).toByte() })
        val bobId = MeshTunnelProtocol.createIdentityKeyPairFromSecret(ByteArray(32) { (it + 22).toByte() })

        val signedHtml = """
            <!doctype html><html><head><title>Kaspa Mesh Dispatch</title></head>
            <body><h1>Peer-to-Peer Sovereign Page</h1><p>Delivered cleanly over KZM2.</p></body></html>
        """.trimIndent()
        val publishedBlock = createSignedBlock(
            title = "Kaspa Mesh Dispatch",
            content = signedHtml,
            protocolPrefix = "mesh://dispatch | dispatch.k",
            authorPeerId = "12D3KooWAlice",
            authorKey = aliceId
        )

        TestMeshNode("12D3KooWAlice", "AliceBrowser", aliceId).use { aliceNode ->
            aliceNode.seed(publishedBlock)

            Socket("127.0.0.1", aliceNode.port).use { socket ->
                val session = MeshTunnelProtocol.EncryptedSession.openAsInitiator(socket)
                val caps = MeshTunnelProtocol.verifyPinnedServerIdentity(
                    session = session,
                    expectedIdentityPubKeyHex = aliceId.publicKeyHex,
                    localPeerId = "12D3KooWBob",
                    localNodeName = "BobBrowser",
                    listeningPort = 0,
                    localPubKeyHex = "deadbeef",
                    localIdentityKeyPair = bobId
                )
                assertTrue(caps.identityVerified)
                assertEquals(aliceId.publicKeyHex, caps.identityPubKeyHex)

                val catalog = MeshTunnelProtocol.fetchContentCatalogOverSession(session)
                assertEquals(1, catalog.size)
                assertEquals(publishedBlock.cid, catalog[0].cid)

                val fetched = MeshTunnelProtocol.fetchContentOverSession(session, "dispatch.k")
                assertNotNull("Browser Bob must resolve peer page by .k / mesh query", fetched)
                assertEquals(publishedBlock.cid, fetched!!.cid)
                assertEquals(signedHtml, fetched.content)
                assertEquals(aliceId.publicKeyHex, fetched.authorAddress)
                assertTrue(MeshTunnelProtocol.verifyReceivedContentIntegrity(fetched))
                session.close()
            }
        }
    }

    @Test
    fun storeAndForwardKeepsBrowsingAliveAfterOriginPublisherDisconnects() {
        val publisherId = MeshTunnelProtocol.createIdentityKeyPairFromSecret(ByteArray(32) { (it + 31).toByte() })
        val peerBId = MeshTunnelProtocol.createIdentityKeyPairFromSecret(ByteArray(32) { (it + 32).toByte() })

        val offlineArticle = """
            <html><head><title>Resilient Archive</title></head>
            <body><p>Even if the author's node shuts down, surviving peers keep serving this signed page.</p></body></html>
        """.trimIndent()
        val signedBlock = createSignedBlock(
            title = "Resilient Archive",
            content = offlineArticle,
            protocolPrefix = "mesh://archive",
            authorPeerId = "12D3KooWPublisherA",
            authorKey = publisherId
        )

        val publisherA = TestMeshNode("12D3KooWPublisherA", "PublisherA", publisherId)
        val survivorB = TestMeshNode("12D3KooWSurvivorB", "SurvivorB", peerBId)
        try {
            publisherA.seed(signedBlock)
            // Peer B replicates verified content from Publisher A before Publisher A disconnects
            Socket("127.0.0.1", publisherA.port).use { s ->
                val session = MeshTunnelProtocol.EncryptedSession.openAsInitiator(s)
                MeshTunnelProtocol.verifyPinnedServerIdentity(session, publisherId.publicKeyHex)
                val catalog = MeshTunnelProtocol.fetchContentCatalogOverSession(session)
                assertEquals(1, catalog.size)
                val replicated = MeshTunnelProtocol.fetchContentOverSession(session, catalog[0].cid)!!
                survivorB.seed(replicated)
                session.close()
            }

            // Publisher A loses connection completely
            publisherA.close()
            assertTrue(
                "Publisher A must close its listening socket and stop its accept thread",
                publisherA.isStopped
            )

            // Browser C connects ONLY to surviving Peer B and still browses the verified signed page
            Socket("127.0.0.1", survivorB.port).use { s ->
                val session = MeshTunnelProtocol.EncryptedSession.openAsInitiator(s)
                MeshTunnelProtocol.verifyPinnedServerIdentity(session, peerBId.publicKeyHex)
                val servedByB = MeshTunnelProtocol.fetchContentOverSession(session, signedBlock.cid)
                assertNotNull("Surviving peer B must serve replicated block after A disconnected", servedByB)
                assertEquals(offlineArticle, servedByB!!.content)
                assertEquals(publisherId.publicKeyHex, servedByB.authorAddress)
                assertTrue(MeshTunnelProtocol.verifyReceivedContentIntegrity(servedByB))
                session.close()
            }
        } finally {
            publisherA.close()
            survivorB.close()
        }
    }

    @Test
    fun multiHopEndToEndEncryptedRelayReachesPeerAndEnforcesLoopAndSsrfGuards() {
        val relayId = MeshTunnelProtocol.createIdentityKeyPairFromSecret(ByteArray(32) { (it + 41).toByte() })
        val targetId = MeshTunnelProtocol.createIdentityKeyPairFromSecret(ByteArray(32) { (it + 42).toByte() })

        val secretPayload = "CONFIDENTIAL_MESH_HTML_ONLY_FOR_E2E_ENDPOINTS_" + "7".repeat(128)
        val targetBlock = createSignedBlock(
            title = "Secret Relayed Page",
            content = secretPayload,
            protocolPrefix = "mesh://relayed-page",
            authorPeerId = "12D3KooWTargetC",
            authorKey = targetId
        )

        val targetNode = TestMeshNode("12D3KooWTargetC", "TargetC", targetId)
        val relayRxBytesCounter = AtomicInteger(0)

        // Relay B resolves the logical target host to Target C (test-only resolver) and forwards encrypted bytes
        val relayNode = TestMeshNode(
            peerId = "12D3KooWRelayB",
            nodeName = "RelayB",
            identityKey = relayId,
            relayTargetResolver = { host ->
                if (host == "target-c.mesh.local") listOf(InetAddress.getByName("127.0.0.1"))
                else MeshTunnelProtocol.resolveSafeRelayAddresses(host)
            },
            knownPeerTargetValidator = { host, port ->
                host == "target-c.mesh.local" && port == targetNode.port
            }
        )

        try {
            targetNode.seed(targetBlock)

            // 1. Real E2E KZM2 relay A -> Relay B -> Target C
            val (e2eSession, hopSession) = MeshTunnelProtocol.openRelayedEndToEndSession(
                relayHost = "127.0.0.1",
                relayPort = relayNode.port,
                targetHost = "target-c.mesh.local",
                targetPort = targetNode.port,
                visitedPeerIds = listOf("12D3KooWClientA"),
                hopsRemaining = 1,
                expectedRelayIdentityPubKeyHex = relayId.publicKeyHex,
                expectedTargetIdentityPubKeyHex = targetId.publicKeyHex,
                onBytesMoved = { r, _ -> relayRxBytesCounter.addAndGet(r.toInt()) }
            )
            val fetched = MeshTunnelProtocol.fetchContentOverSession(e2eSession, targetBlock.cid)
            assertNotNull("Relayed E2E session must deliver content from C via B", fetched)
            assertEquals(secretPayload, fetched!!.content)
            assertTrue(relayRxBytesCounter.get() > secretPayload.length)
            e2eSession.close()
            hopSession.close()

            // 2. Routing loop prevention: visitedPeerIds already contains Relay B's peerId
            Socket("127.0.0.1", relayNode.port).use { raw ->
                val loopSess = MeshTunnelProtocol.EncryptedSession.openAsInitiator(raw)
                loopSess.sendControlJson(
                    JSONObject().apply {
                        put("cmd", "P2P_RELAY_FORWARD")
                        put("targetHost", "target-c.mesh.local")
                        put("targetPort", targetNode.port)
                        put("hopsRemaining", 1)
                        put("visitedPeerIds", JSONArray().put("12D3KooWRelayB"))
                    }
                )
                val resp = loopSess.readControlJson()
                assertEquals("DENIED", resp?.optString("status"))
                loopSess.close()
            }

            // 3. Hop cap prevention: hopsRemaining exceeding MAX_RELAY_HOPS is denied
            Socket("127.0.0.1", relayNode.port).use { raw ->
                val hopCapSess = MeshTunnelProtocol.EncryptedSession.openAsInitiator(raw)
                hopCapSess.sendControlJson(
                    JSONObject().apply {
                        put("cmd", "P2P_RELAY_FORWARD")
                        put("targetHost", "target-c.mesh.local")
                        put("targetPort", targetNode.port)
                        put("hopsRemaining", MeshTunnelProtocol.MAX_RELAY_HOPS + 5)
                        put("visitedPeerIds", JSONArray())
                    }
                )
                val resp = hopCapSess.readControlJson()
                assertEquals("DENIED", resp?.optString("status"))
                hopCapSess.close()
            }

            // 4. Known peer and port validation: reject unknown peer targetHost
            Socket("127.0.0.1", relayNode.port).use { raw ->
                val sess = MeshTunnelProtocol.EncryptedSession.openAsInitiator(raw)
                sess.sendControlJson(
                    JSONObject().apply {
                        put("cmd", "P2P_RELAY_FORWARD")
                        put("targetHost", "unknown-peer.mesh.local")
                        put("targetPort", targetNode.port)
                        put("hopsRemaining", 1)
                    }
                )
                val resp = sess.readControlJson()
                assertEquals("DENIED", resp?.optString("status"))
                assertTrue(resp?.optString("error")?.contains("Target is not a known Kazium mesh peer", ignoreCase = true) == true)
                sess.close()
            }

            // 5. Known peer and port validation: reject wrong targetPort on known host
            Socket("127.0.0.1", relayNode.port).use { raw ->
                val sess = MeshTunnelProtocol.EncryptedSession.openAsInitiator(raw)
                sess.sendControlJson(
                    JSONObject().apply {
                        put("cmd", "P2P_RELAY_FORWARD")
                        put("targetHost", "target-c.mesh.local")
                        put("targetPort", 9999) // wrong port
                        put("hopsRemaining", 1)
                    }
                )
                val resp = sess.readControlJson()
                assertEquals("DENIED", resp?.optString("status"))
                sess.close()
            }

            // 6. SSRF guard blocks loopback / metadata / localhost in default relay target resolver
            assertTrue(MeshTunnelProtocol.resolveSafeRelayAddresses("127.0.0.1").isEmpty())
            assertTrue(MeshTunnelProtocol.resolveSafeRelayAddresses("localhost").isEmpty())
            assertTrue(MeshTunnelProtocol.resolveSafeRelayAddresses("169.254.169.254").isEmpty())
            assertTrue(MeshTunnelProtocol.resolveSafeRelayAddresses("::1").isEmpty())
            assertTrue(MeshTunnelProtocol.resolveSafeRelayAddresses("100.64.0.1").isEmpty())
            assertTrue(MeshTunnelProtocol.resolveSafeRelayAddresses("1.1.1.1").isNotEmpty())
        } finally {
            targetNode.close()
            relayNode.close()
        }
    }

    @Test
    fun localNodeManagerRelayForwardingSettingAndPeerTargetValidation() {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val job = Job()
        val scope = CoroutineScope(job)
        val nodeManager = LocalNodeManager(context, db, scope)

        try {
            // Setting is off by default
            assertFalse(nodeManager.metrics.value.allowRelayForwarding)

            // Toggle setting
            nodeManager.setAllowRelayForwarding(true)
            assertTrue(nodeManager.metrics.value.allowRelayForwarding)

            // Unknown peer returns false
            assertFalse(nodeManager.isKnownMeshPeerTarget("192.168.1.50", 8080))

            // Insert discovered peer
            runBlocking {
                db.peerDao().insertPeers(
                    listOf(
                        PeerEntity(
                            peerId = "12D3KooWKnownPeer",
                            name = "KnownPeer",
                            multiaddress = "/ip4/192.168.1.50/tcp/8080",
                            latencyMs = 10L,
                            isOnline = true,
                            blocksShared = 5,
                            region = "Encrypted Peer · KZM2",
                            isBootstrap = false
                        )
                    )
                )
            }

            // Target host & listening port match known peer
            assertTrue(nodeManager.isKnownMeshPeerTarget("192.168.1.50", 8080))

            // Wrong port must be rejected
            assertFalse(nodeManager.isKnownMeshPeerTarget("192.168.1.50", 9090))

            // Another host must be rejected
            assertFalse(nodeManager.isKnownMeshPeerTarget("192.168.1.99", 8080))
        } finally {
            job.cancel()
            db.close()
        }
    }

    @Test
    fun nonLocalRequestingPeerCannotTargetLocalNetworkRelayOrExit() {
        val nonLocalClient = InetAddress.getByName("203.0.113.195")
        assertFalse(MeshTunnelProtocol.isSameLocalNetworkAddress(nonLocalClient))

        val localTarget = InetAddress.getByName("192.168.1.1")
        assertTrue(MeshTunnelProtocol.isSameLocalNetworkAddress(localTarget))

        val relayAddrs = MeshTunnelProtocol.resolveSafeRelayAddresses(
            host = "192.168.1.1",
            allowLanMesh = MeshTunnelProtocol.isSameLocalNetworkAddress(nonLocalClient),
            allowRemoteWan = true
        )
        assertTrue("Local network targets must be excluded when requesting peer is not on same local network", relayAddrs.isEmpty())

        val publicAddrs = MeshTunnelProtocol.resolvePublicAddresses("192.168.1.1")
        assertTrue("Exit tunnel public address resolution must reject private LAN IPs", publicAddrs.isEmpty())
    }

    @Test
    fun exitRelayFailsOverToBackupExitPeerAndFailsClosedWhenAllExitPeersDown() {
        val exit1Id = MeshTunnelProtocol.createIdentityKeyPairFromSecret(ByteArray(32) { (it + 51).toByte() })
        val exit2Id = MeshTunnelProtocol.createIdentityKeyPairFromSecret(ByteArray(32) { (it + 52).toByte() })

        val exitPeer1 = TestMeshNode("12D3KooWExit1", "ExitPeer1", exit1Id, allowExitRelay = true)
        val exitPeer2 = TestMeshNode("12D3KooWExit2", "ExitPeer2", exit2Id, allowExitRelay = true)

        try {
            // Confirm both Exit Peers advertise exit relay and verify pinned Schnorr keys
            val p1 = MeshTunnelProtocol.probeEncryptedHandshake(
                host = "127.0.0.1",
                port = exitPeer1.port,
                localPeerId = "12D3KooWBrowser",
                localNodeName = "Browser",
                listeningPort = 0,
                localPubKeyHex = "aabbcc",
                pinnedBlocks = 0,
                allowExitRelay = false
            )
            assertNotNull(p1)
            assertTrue(p1!!.second.supportsExitRelay)
            assertEquals(exit1Id.publicKeyHex, p1.second.identityPubKeyHex)

            // Shut down primary Exit Peer 1 (simulates user leaving network)
            exitPeer1.close()

            // Exit client pinned to dead Exit Peer 1 MUST fail closed with IOException (no ISP leak!)
            val deadExitClient = MeshTunnelProtocol.createExitRoutedHttpClient(
                exitHost = "127.0.0.1",
                exitPort = exitPeer1.port,
                onBytesMoved = { _, _ -> },
                expectedIdentityPubKeyHex = exit1Id.publicKeyHex
            )
            val deadThrew = try {
                deadExitClient.newCall(
                    okhttp3.Request.Builder().url("https://example.com").build()
                ).execute()
                false
            } catch (_: IOException) {
                true
            }
            assertTrue("Dead exit peer tunnel must fail closed with IOException", deadThrew)

            // Browser fails over to surviving Exit Peer 2 and confirms pinned identity + exit capability
            val p2 = MeshTunnelProtocol.probeEncryptedHandshake(
                host = "127.0.0.1",
                port = exitPeer2.port,
                localPeerId = "12D3KooWBrowser",
                localNodeName = "Browser",
                listeningPort = 0,
                localPubKeyHex = "aabbcc",
                pinnedBlocks = 0,
                allowExitRelay = false
            )
            assertNotNull("Backup Exit Peer 2 must remain reachable when Exit Peer 1 drops", p2)
            assertTrue(p2!!.second.supportsExitRelay)
            assertTrue(p2.second.identityVerified)
            assertEquals(exit2Id.publicKeyHex, p2.second.identityPubKeyHex)

            // Verify pinned identity enforcement rejects MitM / swapped key inside Exit Tunnel SocketFactory
            Socket("127.0.0.1", exitPeer2.port).use { raw ->
                val sess = MeshTunnelProtocol.EncryptedSession.openAsInitiator(raw)
                val pinMismatchThrew = try {
                    MeshTunnelProtocol.verifyPinnedServerIdentity(
                        session = sess,
                        expectedIdentityPubKeyHex = exit1Id.publicKeyHex // Wrong pin!
                    )
                    false
                } catch (_: IOException) {
                    true
                }
                assertTrue("Swapped Exit Peer identity key MUST be rejected before tunneling", pinMismatchThrew)
                sess.close()
            }
        } finally {
            exitPeer1.close()
            exitPeer2.close()
        }
    }

    @Test
    fun tamperedBlockForgedSignatureAndPlaintextDowngradeAreRejected() {
        val serverId = MeshTunnelProtocol.createIdentityKeyPairFromSecret(ByteArray(32) { (it + 61).toByte() })
        val otherId = MeshTunnelProtocol.createIdentityKeyPairFromSecret(ByteArray(32) { (it + 62).toByte() })

        val validBlock = createSignedBlock(
            title = "Signed Page",
            content = "<h1>Original Verified HTML</h1>",
            protocolPrefix = "mesh://signed",
            authorPeerId = "12D3KooWSigner",
            authorKey = serverId
        )
        assertTrue(MeshTunnelProtocol.verifyReceivedContentIntegrity(validBlock))

        // 1. Tampered content body fails SHA-256 + Schnorr check
        val tamperedBody = validBlock.copy(content = "<h1>Injected Evil HTML</h1>")
        assertFalse(MeshTunnelProtocol.verifyReceivedContentIntegrity(tamperedBody))

        // 2. Recomputed SHA-256 with forged/old Schnorr signature still fails author verification
        val forgedSigBlock = tamperedBody.copy(sha256Hash = CryptoUtils.sha256(tamperedBody.content))
        assertFalse(MeshTunnelProtocol.verifyReceivedContentIntegrity(forgedSigBlock))

        // 3. Mismatched author pubkey fails verification
        val wrongAuthorBlock = validBlock.copy(authorAddress = otherId.publicKeyHex)
        assertFalse(MeshTunnelProtocol.verifyReceivedContentIntegrity(wrongAuthorBlock))

        // 4. Live server tampering is rejected over fetchContentOverSession
        TestMeshNode("12D3KooWTamperServer", "TamperNode", serverId).use { tamperServer ->
            tamperServer.seed(forgedSigBlock)

            Socket("127.0.0.1", tamperServer.port).use { socket ->
                val sess = MeshTunnelProtocol.EncryptedSession.openAsInitiator(socket)
                val rejected = try {
                    MeshTunnelProtocol.fetchContentOverSession(sess, forgedSigBlock.cid)
                    false
                } catch (_: IOException) {
                    true
                }
                assertTrue("fetchContentOverSession must throw IOException on forged block", rejected)
                sess.close()
            }

            // 5. Plaintext unencrypted HTTP / handshake client receives 426 Upgrade Required and NO content
            Socket("127.0.0.1", tamperServer.port).use { rawHttp ->
                rawHttp.getOutputStream().write("GET /ipfs/${validBlock.cid} HTTP/1.1\r\n\r\n".toByteArray(Charsets.UTF_8))
                rawHttp.getOutputStream().flush()
                val respText = rawHttp.getInputStream().bufferedReader(Charsets.UTF_8).readText()
                assertTrue("Unencrypted HTTP must be rejected with 426 Upgrade Required", respText.contains("426"))
                assertFalse("Unencrypted response must never leak stored content", respText.contains("Original Verified HTML"))
            }
        }
    }

    @Test
    fun streamBasedKzm2TransportTransfersMultiChunkSignedContentOverNonSocketStreams() {
        val serverId = MeshTunnelProtocol.createIdentityKeyPairFromSecret(ByteArray(32) { (it + 71).toByte() })
        val largeHtml = "<html><body>" + "A1B2C3D4".repeat(24000) + "</body></html>" // ~192 KB > CONTENT_CHUNK_SIZE (128 KB)
        assertTrue(largeHtml.toByteArray(Charsets.UTF_8).size > MeshTunnelProtocol.CONTENT_CHUNK_SIZE)

        val largeBlock = createSignedBlock(
            title = "Large Off-Grid Bundle",
            content = largeHtml,
            protocolPrefix = "mesh://large-bundle",
            authorPeerId = "12D3KooWBtHost",
            authorKey = serverId
        )

        // Paired bidirectional Piped streams (identical abstraction to Android BluetoothSocket streams)
        val c2sIn = PipedInputStream(64 * 1024)
        val c2sOut = PipedOutputStream(c2sIn)
        val s2cIn = PipedInputStream(64 * 1024)
        val s2cOut = PipedOutputStream(s2cIn)

        val serverErr = AtomicReference<Throwable?>()
        val responderThread = Thread {
            try {
                MeshTunnelProtocol.handleIncomingEncryptedStreamSession(
                    rawIn = c2sIn,
                    rawOut = s2cOut,
                    closeable = null,
                    alreadyReadMagic = false,
                    remoteAddress = null,
                    localPeerId = "12D3KooWBtHost",
                    localNodeName = "BtHost",
                    listeningPort = 0,
                    localPubKeyHex = "11223344",
                    pinnedBlocksProvider = { 1 },
                    onlinePeersProvider = { JSONArray() },
                    allowExitRelay = { false },
                    exitTunnelSemaphore = Semaphore(1),
                    activeTunnelsCounter = AtomicInteger(0),
                    onBytesMoved = { _, _ -> },
                    onTunnelStateChanged = {},
                    localIdentityKeyPair = serverId,
                    allowRemoteInternetExit = { false },
                    contentCatalogProvider = { listOf(toSummary(largeBlock)) },
                    contentFetcher = { q -> if (q == largeBlock.cid) largeBlock else null },
                    allowRelayForwarding = { false }
                )
            } catch (t: Throwable) {
                serverErr.set(t)
            }
        }.apply {
            isDaemon = true
            start()
        }

        try {
            val session = MeshTunnelProtocol.EncryptedSession.openStreamAsInitiator(
                rawIn = s2cIn,
                rawOut = c2sOut
            )
            val caps = MeshTunnelProtocol.verifyPinnedServerIdentity(
                session = session,
                expectedIdentityPubKeyHex = serverId.publicKeyHex
            )
            assertTrue(caps.identityVerified)

            val catalog = MeshTunnelProtocol.fetchContentCatalogOverSession(session)
            assertEquals(1, catalog.size)

            val fetched = MeshTunnelProtocol.fetchContentOverSession(session, largeBlock.cid)
            assertNotNull(fetched)
            assertEquals(largeHtml, fetched!!.content)
            assertTrue(MeshTunnelProtocol.verifyReceivedContentIntegrity(fetched))

            session.close()
        } finally {
            try { c2sOut.close() } catch (_: Exception) {}
            try { s2cOut.close() } catch (_: Exception) {}
            try { c2sIn.close() } catch (_: Exception) {}
            try { s2cIn.close() } catch (_: Exception) {}
            responderThread.join(2000)
        }
        serverErr.get()?.let { throw AssertionError("Stream session threw error", it) }
    }

    @Test
    fun dualStackResolverAndLocalNodeManagerBrowsePeerWithoutInternetAndSelectFailover() {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val cancelledScope = CoroutineScope(Job().apply { cancel() })
        val remoteId = MeshTunnelProtocol.createIdentityKeyPairFromSecret(ByteArray(32) { (it + 81).toByte() })
        val html = "<html><head><title>Sovereign Wiki</title></head><body><h1>Zero-Internet Mesh Wiki</h1></body></html>"
        val signedBlock = createSignedBlock(
            title = "Sovereign Wiki",
            content = html,
            protocolPrefix = "mesh://sovereign-wiki",
            authorPeerId = "12D3KooWRemoteWiki",
            authorKey = remoteId
        )

        val remotePeerNode = TestMeshNode("12D3KooWRemoteWiki", "WikiPeer", remoteId)
        try {
            remotePeerNode.seed(signedBlock)
            val nodeManager = LocalNodeManager(context, db, cancelledScope)
            LocalNodeManager.activeInstance = nodeManager
            val resolver = DualStackResolver(db, KaspaWalletService())

            runBlocking {
                db.peerDao().insertPeers(
                    listOf(
                        PeerEntity(
                            peerId = "12D3KooWRemoteWiki",
                            name = "WikiPeer",
                            multiaddress = "/ip4/127.0.0.1/tcp/${remotePeerNode.port}",
                            latencyMs = 15L,
                            isOnline = true,
                            blocksShared = 1,
                            region = "Encrypted Peer · KZM2",
                            isBootstrap = false,
                            isIdentityVerified = true,
                            identityFingerprint = remoteId.fingerprint,
                            identityPubKeyHex = remoteId.publicKeyHex
                        )
                    )
                )

                val firstResolve = resolver.resolve("mesh://sovereign-wiki", NetworkProtocol.DECENTRALIZED_P2P)
                assertEquals(NetworkProtocol.DECENTRALIZED_P2P, firstResolve.resolvedProtocol)
                assertEquals(VerificationStatus.VERIFIED_TAMPER_PROOF, firstResolve.verificationStatus)
                assertEquals(html, firstResolve.content)
                assertTrue(firstResolve.routedVia.contains("KZM2 Direct", ignoreCase = true))

                // Disconnect remote publisher completely — browser must STILL resolve via replicated swarm store!
                remotePeerNode.close()
                val afterDisconnectResolve = resolver.resolve("mesh://sovereign-wiki", NetworkProtocol.DECENTRALIZED_P2P)
                assertEquals(VerificationStatus.VERIFIED_TAMPER_PROOF, afterDisconnectResolve.verificationStatus)
                assertEquals(html, afterDisconnectResolve.content)
            }

            // Verify exit failover ranking ignores compromised identityKeyChanged peers and Bluetooth peers
            val exitCandidates = nodeManager.selectExitFailoverCandidates(
                peers = listOf(
                    PeerEntity("dead_primary", "Primary", "/ip4/203.0.113.1/tcp/8080", 10, true, 1, "Exit Relay · KZM2", false, true, "fp", "11".repeat(32)),
                    PeerEntity("tampered_exit", "BadKey", "/ip4/203.0.113.2/tcp/8080", 5, true, 1, "Exit Relay · KZM2", false, false, "fp", "", identityKeyChanged = true),
                    PeerEntity("bt_peer", "BtPeer", "/bluetooth/mesh/1234", 5, true, 0, "Exit Relay · Bluetooth", false),
                    PeerEntity("slow_backup", "SlowExit", "/ip4/203.0.113.3/tcp/8080", 90, true, 2, "Exit Relay · KZM2", false, true, "fp", "22".repeat(32)),
                    PeerEntity("fast_backup", "FastExit", "/ip4/203.0.113.4/tcp/8080", 20, true, 4, "Exit Relay · KZM2", false, true, "fp", "33".repeat(32))
                ),
                failedPeerId = "dead_primary"
            )
            assertEquals(listOf("fast_backup", "slow_backup"), exitCandidates.map { it.peerId })
        } finally {
            LocalNodeManager.activeInstance = null
            remotePeerNode.close()
            db.close()
        }
    }

    @Test
    fun relayForwardWithoutKnownPeerValidatorIsAlwaysDeniedEvenWithResolver() {
        val relayId = MeshTunnelProtocol.createIdentityKeyPairFromSecret(ByteArray(32) { (it + 91).toByte() })
        val targetId = MeshTunnelProtocol.createIdentityKeyPairFromSecret(ByteArray(32) { (it + 92).toByte() })
        val targetNode = TestMeshNode("12D3KooWTargetNoVal", "TargetNoVal", targetId)

        // relayTargetResolver is provided, but knownPeerTargetValidator is omitted (null).
        // P2P_RELAY_FORWARD MUST fail closed with DENIED rather than falling back to (relayTargetResolver != null).
        val relayNode = TestMeshNode(
            peerId = "12D3KooWRelayNoVal",
            nodeName = "RelayNoVal",
            identityKey = relayId,
            allowRelayForwarding = true,
            relayTargetResolver = { host ->
                if (host == "target-c.mesh.local") listOf(InetAddress.getByName("127.0.0.1"))
                else emptyList()
            },
            knownPeerTargetValidator = null
        )

        try {
            Socket("127.0.0.1", relayNode.port).use { raw ->
                val sess = MeshTunnelProtocol.EncryptedSession.openAsInitiator(raw)
                sess.sendControlJson(
                    JSONObject().apply {
                        put("cmd", "P2P_RELAY_FORWARD")
                        put("targetHost", "target-c.mesh.local")
                        put("targetPort", targetNode.port)
                        put("hopsRemaining", 1)
                    }
                )
                val resp = sess.readControlJson()
                assertNotNull(resp)
                assertEquals("DENIED", resp?.optString("status"))
                assertTrue(
                    resp?.optString("error")?.contains("Target is not a known Kazium mesh peer", ignoreCase = true) == true
                )
                sess.close()
            }
        } finally {
            targetNode.close()
            relayNode.close()
        }
    }

    @Test
    fun gossipSkipsPrivateNetworkAddressesUnlessSharingPeerIsOnSameLocalNetwork() {
        val samplePeers = JSONArray().apply {
            put(JSONObject().apply { put("peerId", "lan1"); put("host", "192.168.1.50"); put("port", 8080) })
            put(JSONObject().apply { put("peerId", "lan2"); put("host", "10.0.0.5"); put("port", 8080) })
            put(JSONObject().apply { put("peerId", "lan3"); put("host", "172.16.0.9"); put("port", 8080) })
            put(JSONObject().apply { put("peerId", "loopback"); put("host", "127.0.0.1"); put("port", 8080) })
            put(JSONObject().apply { put("peerId", "meta"); put("host", "169.254.169.254"); put("port", 80) })
            put(JSONObject().apply { put("peerId", "ula"); put("host", "fd12:3456:789a::1"); put("port", 8080) })
            put(JSONObject().apply { put("peerId", "mdns"); put("host", "printer.local"); put("port", 8080) })
            put(JSONObject().apply { put("peerId", "localhostName"); put("host", "localhost"); put("port", 8080) })
            put(JSONObject().apply { put("peerId", "dnsPriv"); put("host", "internal.corp.example"); put("port", 8080) })
            put(JSONObject().apply { put("peerId", "wan1"); put("host", "203.0.113.10"); put("port", 8080) })
            put(JSONObject().apply { put("peerId", "wan2"); put("host", "198.51.100.20"); put("port", 8080) })
        }

        val testResolver: (String) -> List<InetAddress> = { host ->
            when (host) {
                "internal.corp.example" -> listOf(InetAddress.getByName("192.168.10.25"))
                else -> InetAddress.getAllByName(host).toList()
            }
        }

        // 1. Remote WAN sharing peer (not on same local network) -> only public WAN peers kept
        val wanPeerIsLocal = MeshTunnelProtocol.isHostOnSameLocalNetwork("203.0.113.50", testResolver)
        assertFalse(wanPeerIsLocal)
        val filteredForWan = MeshTunnelProtocol.filterGossipPeers(samplePeers, wanPeerIsLocal, testResolver)
        assertEquals(2, filteredForWan.length())
        assertEquals("wan1", filteredForWan.getJSONObject(0).getString("peerId"))
        assertEquals("wan2", filteredForWan.getJSONObject(1).getString("peerId"))

        // 2. Local LAN sharing peer (on same local network) -> private-network peers are kept
        val lanPeerIsLocal = MeshTunnelProtocol.isHostOnSameLocalNetwork("192.168.1.20", testResolver)
        assertTrue(lanPeerIsLocal)
        val filteredForLan = MeshTunnelProtocol.filterGossipPeers(samplePeers, lanPeerIsLocal, testResolver)
        assertEquals(samplePeers.length(), filteredForLan.length())

        // 3. Live KZM2 P2P_PEERS session from a non-local remoteAddress strips private addresses
        val serverId = MeshTunnelProtocol.createIdentityKeyPairFromSecret(ByteArray(32) { (it + 93).toByte() })
        val c2sIn = PipedInputStream(64 * 1024)
        val c2sOut = PipedOutputStream(c2sIn)
        val s2cIn = PipedInputStream(64 * 1024)
        val s2cOut = PipedOutputStream(s2cIn)
        val responderErr = AtomicReference<Throwable?>()
        val responder = Thread {
            try {
                MeshTunnelProtocol.handleIncomingEncryptedStreamSession(
                    rawIn = c2sIn,
                    rawOut = s2cOut,
                    closeable = null,
                    alreadyReadMagic = false,
                    remoteAddress = InetAddress.getByName("203.0.113.50"),
                    localPeerId = "12D3KooWGossipServer",
                    localNodeName = "GossipServer",
                    listeningPort = 8080,
                    localPubKeyHex = "11223344",
                    pinnedBlocksProvider = { 0 },
                    onlinePeersProvider = {
                        JSONArray().apply {
                            put(JSONObject().apply { put("peerId", "priv1"); put("host", "192.168.1.50"); put("port", 8080) })
                            put(JSONObject().apply { put("peerId", "priv2"); put("host", "10.0.0.5"); put("port", 8080) })
                            put(JSONObject().apply { put("peerId", "pub1"); put("host", "203.0.113.10"); put("port", 8080) })
                        }
                    },
                    allowExitRelay = { false },
                    exitTunnelSemaphore = Semaphore(1),
                    activeTunnelsCounter = AtomicInteger(0),
                    onBytesMoved = { _, _ -> },
                    onTunnelStateChanged = {},
                    localIdentityKeyPair = serverId
                )
            } catch (t: Throwable) {
                responderErr.set(t)
            }
        }.apply {
            isDaemon = true
            start()
        }

        try {
            val session = MeshTunnelProtocol.EncryptedSession.openStreamAsInitiator(s2cIn, c2sOut)
            session.sendControlJson(JSONObject().apply { put("cmd", "P2P_PEERS") })
            val resp = session.readControlJson()
            assertNotNull(resp)
            assertEquals("OK", resp!!.optString("status"))
            val peers = resp.getJSONArray("peers")
            assertEquals(1, peers.length())
            assertEquals("pub1", peers.getJSONObject(0).getString("peerId"))
            assertEquals("203.0.113.10", peers.getJSONObject(0).getString("host"))
            session.close()
        } finally {
            try { c2sOut.close() } catch (_: Exception) {}
            try { s2cOut.close() } catch (_: Exception) {}
            try { c2sIn.close() } catch (_: Exception) {}
            try { s2cIn.close() } catch (_: Exception) {}
            responder.join(2000)
        }
        responderErr.get()?.let { throw AssertionError("P2P_PEERS stream session threw error", it) }
    }
}
