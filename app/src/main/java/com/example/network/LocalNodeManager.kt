package com.example.network

import android.content.Context
import com.example.data.AppDatabase
import com.example.data.ContentEntity
import com.example.data.PeerEntity
import com.example.model.NetworkMetrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.ServerSocket
import java.net.Socket

class LocalNodeManager(
    private val context: Context,
    private val database: AppDatabase,
    private val scope: CoroutineScope
) {
    val localNodeId: String = try {
        CryptoUtils.getOrCreateLocalPeerId(context)
    } catch (e: Exception) {
        CryptoUtils.generatePeerId()
    }

    private var daemonServerSocket: ServerSocket? = null
    private var daemonJob: Job? = null
    private var peerRefreshJob: Job? = null
    var listeningPort: Int = 0
        private set

    private var latestPeers: List<PeerEntity> = emptyList()
    private var latestNetworkConnected: Boolean = false

    private val _metrics = MutableStateFlow(
        NetworkMetrics(
            localNodeId = localNodeId,
            activePeers = 0,
            totalPinnedBlocks = 0,
            p2pBandwidthSavedBytes = 0L,
            centralRequestsResolved = 0,
            decentralizedRequestsResolved = 0,
            hybridCrossVerifications = 0,
            meshHealthPercentage = 0,
            isDaemonRunning = false,
            isOnline = false,
            currentStreamSpeedKbps = 0.0,
            totalDataStreamedBytes = 0L,
            activeConnectedNodesCount = 0,
            streamHistory = emptyList()
        )
    )
    val metrics: StateFlow<NetworkMetrics> = _metrics.asStateFlow()

    private val _publicGatewayStatuses = MutableStateFlow<List<PublicGatewayStatus>>(emptyList())
    val publicGatewayStatuses: StateFlow<List<PublicGatewayStatus>> = _publicGatewayStatuses.asStateFlow()

    private val _gatewayDiscoveryComplete = MutableStateFlow(false)
    val gatewayDiscoveryComplete: StateFlow<Boolean> = _gatewayDiscoveryComplete.asStateFlow()

    val discoveryManager = NetworkDiscoveryManager(context, database, scope)

    init {
        // Node startup is user-controlled; browser launch must not open node sockets.

        scope.launch(Dispatchers.IO) {
            try {
                database.peerDao().deleteBootstrapPeers()
                cleanLegacyMockData()
            } catch (e: Exception) {
                android.util.Log.w("LocalNodeManager", "Legacy peer cleanup failed: ${e.message}")
            }
        }

        // Public gateways are independent of the local node. Refresh the real
        // registry and probe every listed gateway periodically; never retain stale
        // success values when the registry or network cannot be reached.
        scope.launch(Dispatchers.IO) {
            while (isActive) {
                try {
                    _publicGatewayStatuses.value = PublicGatewayRegistry.discoverAndCheck()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _publicGatewayStatuses.value = emptyList()
                    android.util.Log.w("LocalNodeManager", "Public gateway discovery failed: ${e.message}")
                } finally {
                    _gatewayDiscoveryComplete.value = true
                }
                delay(15 * 60 * 1000L)
            }
        }

        scope.launch(Dispatchers.IO) {
            try {
                observePeersAndContent()
            } catch (e: CancellationException) {
                // Expected when scope is cancelled on teardown
            } catch (e: Exception) {
                android.util.Log.w("LocalNodeManager", "Peers collection error: ${e.message}")
            }
        }
        observeNetworkState()

    }

    private suspend fun cleanLegacyMockData() {
        database.contentDao().deleteLegacyMockContents()
        database.trafficAuditDao().deleteLegacyMockAudits()
        database.peerDao().deleteLegacyMockPeers()
    }

    fun recordVerifiedGatewayCrossCheck() {
        _metrics.value = _metrics.value.copy(
            hybridCrossVerifications = _metrics.value.hybridCrossVerifications + 1
        )
    }

    private fun recalculateSwarmMetrics() {
        val isOnline = latestNetworkConnected && _metrics.value.isDaemonRunning
        val directPeers = latestPeers.filter { !it.isBootstrap && it.peerId != localNodeId }
        val reachablePeers = directPeers.count { it.isOnline }
        val health = if (directPeers.isEmpty()) 0 else reachablePeers * 100 / directPeers.size
        _metrics.value = _metrics.value.copy(
            activePeers = reachablePeers,
            activeConnectedNodesCount = reachablePeers + if (_metrics.value.isDaemonRunning) 1 else 0,
            meshHealthPercentage = health,
            isOnline = isOnline
        )
    }

    private fun observeNetworkState() {
        scope.launch(Dispatchers.IO) {
            discoveryManager.networkState.collect { netState ->
                latestNetworkConnected = netState.isConnected
                _metrics.value = _metrics.value.copy(
                    activeInterface = netState.interfaceName,
                    localIp = netState.localIpV4Address,
                    natType = netState.natType
                )
                recalculateSwarmMetrics()
            }
        }
    }

    private suspend fun observePeersAndContent() {
        database.peerDao().getAllPeers().collect { peers ->
            latestPeers = peers
            recalculateSwarmMetrics()
        }
    }

    suspend fun pingAllPeers() = withContext(Dispatchers.IO) {
        if (!_metrics.value.isDaemonRunning) return@withContext
        val peers = database.peerDao().getAllPeersList().filter { !it.isBootstrap && it.peerId != localNodeId }
        for (peer in peers) {
            val parts = peer.multiaddress.split("/")
            val hostIndex = parts.indexOfFirst { it == "ip4" || it == "dns4" || it == "dns" }
            val portIndex = parts.indexOf("tcp")
            val host = if (hostIndex >= 0 && hostIndex + 1 < parts.size) parts[hostIndex + 1] else ""
            val port = if (portIndex >= 0 && portIndex + 1 < parts.size) parts[portIndex + 1].toIntOrNull() else null
            if (host.isBlank() || port == null || port !in 1..65535) {
                database.peerDao().updatePeerLatency(peer.peerId, 0L, false)
                continue
            }
            val result = discoveryManager.establishP2PConnection(host, port, peer.peerId, peer.name)
            if (!result.success) database.peerDao().updatePeerLatency(peer.peerId, 0L, false)
        }
    }

    fun startDaemon(ownerScope: CoroutineScope = scope) {
        if (daemonServerSocket != null || daemonJob?.isActive == true) return
        daemonJob = ownerScope.launch(Dispatchers.IO) {
            var retryDelayMs = 1_000L
            while (isActive) {
                var listener: ServerSocket? = null
                try {
                    listener = ServerSocket().apply {
                        reuseAddress = true
                        bind(java.net.InetSocketAddress(0), 50)
                    }
                    daemonServerSocket = listener
                    listeningPort = listener.localPort
                    _metrics.value = _metrics.value.copy(isDaemonRunning = true)
                    recalculateSwarmMetrics()
                    discoveryManager.startLocalDiscoveryBroadcast(listeningPort, localNodeId, ownerScope)
                    retryDelayMs = 1_000L
                    pingAllPeers()
                    peerRefreshJob?.cancel()
                    peerRefreshJob = ownerScope.launch(Dispatchers.IO) {
                        while (isActive && daemonServerSocket === listener && !listener.isClosed) {
                            delay(30_000)
                            if (daemonServerSocket === listener && !listener.isClosed) pingAllPeers()
                        }
                    }
                    while (isActive && daemonServerSocket === listener && !listener.isClosed) {
                        val client = listener.accept()
                        ownerScope.launch(Dispatchers.IO) { handleIncomingConnection(client) }
                    }
                } catch (e: java.net.SocketException) {
                    if (isActive) android.util.Log.w("LocalNodeManager", "Node listener socket failed; restarting: ${e.message}")
                } catch (e: Exception) {
                    if (isActive) android.util.Log.w("LocalNodeManager", "Node listener failed; restarting: ${e.message}")
                } finally {
                    try { listener?.close() } catch (_: Exception) {}
                    if (daemonServerSocket === listener) daemonServerSocket = null
                    peerRefreshJob?.cancel()
                    peerRefreshJob = null
                    discoveryManager.stopLocalDiscovery()
                    _metrics.value = _metrics.value.copy(isDaemonRunning = false)
                    recalculateSwarmMetrics()
                }
                if (isActive) {
                    delay(retryDelayMs)
                    retryDelayMs = (retryDelayMs * 2).coerceAtMost(30_000L)
                }
            }
        }
    }

    private suspend fun handleIncomingConnection(client: Socket) = withContext(Dispatchers.IO) {
        var reader: BufferedReader? = null
        var writer: OutputStreamWriter? = null
        try {
            client.soTimeout = 4000
            reader = BufferedReader(InputStreamReader(client.getInputStream()))
            writer = OutputStreamWriter(client.getOutputStream())
            val requestLine = reader.readLine() ?: ""

            val remoteHost = client.inetAddress?.hostAddress ?: return@withContext

            if (requestLine.startsWith("{")) {
                val reqJson = JSONObject(requestLine)
                val incomingPeerId = reqJson.optString("fromPeerId")
                val incomingNodeName = reqJson.optString("fromNodeName")
                val incomingPort = reqJson.optInt("listeningPort", -1)
                val validHandshake = reqJson.optString("cmd") == "P2P_HANDSHAKE" &&
                    reqJson.optString("protocol") == "/dnet/p2p/1.0.0" &&
                    incomingPeerId.matches(Regex("^12D3KooW[a-fA-F0-9]{24}$")) &&
                    incomingPeerId != localNodeId &&
                    incomingPort in 1..65535
                if (!validHandshake) {
                    writer.write(JSONObject().put("status", "ERR").put("error", "Invalid handshake").toString() + "\n")
                    writer.flush()
                    return@withContext
                }
                // Inbound IDs are self-asserted. Record the observation, but keep it offline until
                // an outbound handshake independently verifies reachability.
                database.peerDao().insertPeers(listOf(PeerEntity(
                    peerId = incomingPeerId,
                    name = incomingNodeName.ifBlank { incomingPeerId },
                    multiaddress = "/ip4/$remoteHost/tcp/$incomingPort",
                    latencyMs = 0L,
                    isOnline = false,
                    blocksShared = 0,
                    region = "Inbound TCP observed; identity unverified",
                    isBootstrap = false
                )))
                val ack = JSONObject().apply {
                    put("cmd", "P2P_HANDSHAKE_ACK")
                    put("status", "OK")
                    put("peerId", localNodeId)
                    put("nodeName", "Kazium Node")
                    put("listeningPort", listeningPort)
                    put("protocol", "/dnet/p2p/1.0.0")
                }
                writer.write(ack.toString() + "\n")
                writer.flush()
            } else if (requestLine.startsWith("GET /ipfs/") || requestLine.startsWith("GET /block/")) {
                // P2P Block retrieval request
                val path = requestLine.split(" ").getOrNull(1) ?: ""
                val rawCid = path.substringAfterLast("/").substringBefore("?").substringBefore("#")
                val cid = rawCid.filter { it.isLetterOrDigit() }
                val entity = if (cid.isNotEmpty()) database.contentDao().getContentByCid(cid) else null

                if (entity != null) {
                    val body = entity.content
                    val bodyBytes = body.toByteArray()
                    val contentTypeHeader = if (entity.contentType.contains("html")) "text/html; charset=utf-8" else "${entity.contentType}; charset=utf-8"
                    val response = "HTTP/1.1 200 OK\r\n" +
                            "Content-Type: $contentTypeHeader\r\n" +
                            "Content-Length: ${bodyBytes.size}\r\n" +
                            "X-DecentralNet-Peer: $localNodeId\r\n" +
                            "X-Content-CID: ${entity.cid}\r\n" +
                            "X-Content-SHA256: ${entity.sha256Hash}\r\n" +
                            "Access-Control-Allow-Origin: *\r\n" +
                            "Connection: close\r\n\r\n" +
                            body
                    writer.write(response)
                    writer.flush()
                    _metrics.value = _metrics.value.copy(
                        p2pBandwidthSavedBytes = _metrics.value.p2pBandwidthSavedBytes + bodyBytes.size.toLong()
                    )
                } else {
                    val notFound = "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                    writer.write(notFound)
                    writer.flush()
                }
            } else {
                // Default HTTP Node Banner
                val responseBody = "DecentralNet Daemon: Local node $localNodeId listening on port $listeningPort\n"
                val httpResponse = "HTTP/1.1 200 OK\r\n" +
                        "Content-Type: text/plain\r\n" +
                        "Content-Length: ${responseBody.toByteArray().size}\r\n" +
                        "Connection: close\r\n\r\n" +
                        responseBody

                writer.write(httpResponse)
                writer.flush()
            }
        } catch (_: Exception) {
            // Connection handled or terminated
        } finally {
            try { writer?.close() } catch (_: Exception) {}
            try { reader?.close() } catch (_: Exception) {}
            try { client.close() } catch (_: Exception) {}
        }
    }

    fun stopDaemon() {
        discoveryManager.stopLocalDiscovery()
        try {
            daemonServerSocket?.close()
        } catch (_: Exception) {}
        daemonServerSocket = null
        peerRefreshJob?.cancel()
        peerRefreshJob = null
        daemonJob?.cancel()
        daemonJob = null
        _metrics.value = _metrics.value.copy(isDaemonRunning = false)
        recalculateSwarmMetrics()
    }

    fun scanLocalNetwork() {
        discoveryManager.scanLocalNetwork()
    }

    suspend fun connectToPeer(host: String, port: Int): P2PHandshakeResult {
        return discoveryManager.establishP2PConnection(host, port)
    }

    suspend fun publishContent(
        title: String,
        content: String,
        slugOrName: String,
        authorAddress: String = "",
        signature: String = ""
    ): ContentEntity = withContext(Dispatchers.IO) {
        val hash = CryptoUtils.sha256(content)
        val cid = CryptoUtils.generateCid(content)
        val cleanSlug = DomainConstants.removeDomainSuffix(slugOrName.trim().lowercase().replace(" ", "-"))
        val protocolPrefix = if (cleanSlug.isNotEmpty()) "mesh://$cleanSlug | ${DomainConstants.formatDomain(cleanSlug)}" else "ipfs://$cid"
        val gatewayUrl = _publicGatewayStatuses.value
            .firstOrNull { it.reachable }
            ?.url
            ?.let { "$it/ipfs/$cid" }

        val entity = ContentEntity(
            cid = cid,
            title = title.ifBlank { "Decentralized Document" },
            content = content,
            contentType = "text/markdown",
            sizeBytes = content.toByteArray().size.toLong(),
            isPinned = true,
            isSeeding = true,
            centralizedMirrorUrl = gatewayUrl,
            authorPeerId = localNodeId,
            authorAddress = authorAddress,
            signature = signature,
            createdAt = System.currentTimeMillis(),
            sha256Hash = hash,
            protocolPrefix = protocolPrefix
        )

        database.contentDao().insertContent(entity)

        _metrics.value = _metrics.value.copy(
            totalPinnedBlocks = _metrics.value.totalPinnedBlocks + 1,
            decentralizedRequestsResolved = _metrics.value.decentralizedRequestsResolved + 1
        )

        entity
    }

    suspend fun togglePin(cid: String) = withContext(Dispatchers.IO) {
        val item = database.contentDao().getContentByCid(cid) ?: return@withContext
        val updated = item.copy(isPinned = !item.isPinned, isSeeding = !item.isPinned)
        database.contentDao().updateContent(updated)
    }

    suspend fun deletePinned(cid: String) = withContext(Dispatchers.IO) {
        val item = database.contentDao().getContentByCid(cid) ?: return@withContext
        database.contentDao().deleteContent(item)
    }

    fun toggleDaemon() {
        if (_metrics.value.isDaemonRunning || daemonJob?.isActive == true) {
            stopDaemon()
        } else {
            startDaemon()
        }
    }

}
