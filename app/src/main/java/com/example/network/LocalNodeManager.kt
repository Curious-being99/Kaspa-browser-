package com.example.network

import android.content.Context
import android.net.TrafficStats
import android.os.Build
import android.os.Process
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import com.example.data.AppDatabase
import com.example.data.ContentEntity
import com.example.data.PeerEntity
import com.example.model.NetworkMetrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.runBlocking

class LocalNodeManager(
    private val context: Context,
    private val database: AppDatabase,
    private val scope: CoroutineScope
) {
    companion object {
        private const val MAX_CONCURRENT_PEERS = 24
        private const val MAX_EXIT_TUNNELS = 8
        private const val PREFS_NAME = "kaspa_node_prefs"
        private const val KEY_ALLOW_EXIT_RELAY = "allow_exit_relay"
        private const val KEY_WIFI_ONLY_RELAY = "wifi_only_relay"
        private const val KEY_DAEMON_ENABLED = "daemon_enabled"
        private const val KEY_ALLOW_INTERNET_CONNECTIONS = "allow_internet_connections"
        private const val KEY_ALLOW_REMOTE_EXIT_PEERS = "allow_remote_exit_peers"
        private const val KEY_ALLOW_RELAY_FORWARDING = "allow_relay_forwarding"

        @Volatile
        var activeInstance: LocalNodeManager? = null
            internal set

        fun getInstance(context: Context, database: AppDatabase, scope: CoroutineScope): LocalNodeManager {
            return activeInstance ?: synchronized(this) {
                activeInstance ?: LocalNodeManager(context.applicationContext, database, scope).also {
                    activeInstance = it
                }
            }
        }
    }

    // Dedicated supervisor scope so background P2P operation continues smoothly in the phone background
    // even if a ViewModel or Activity is cleared or rotated. Tests passing a pre-cancelled scope remain deterministic.
    val nodeScope: CoroutineScope = if (scope.isActive) {
        CoroutineScope(SupervisorJob() + Dispatchers.IO)
    } else {
        scope
    }

    private val nodePrefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    val localNodeId: String = try {
        CryptoUtils.getOrCreateLocalPeerId(context)
    } catch (_: Exception) {
        CryptoUtils.generatePeerId()
    }

    private val nodeKeyPair: MeshTunnelProtocol.NodeKeyPair? = try {
        MeshTunnelProtocol.getOrCreateNodeKeyPair(context)
    } catch (_: Exception) {
        null
    }

    private val nodeIdentityKeyPair: MeshTunnelProtocol.NodeIdentityKeyPair? = try {
        MeshTunnelProtocol.getOrCreateNodeIdentityKeyPair(context)
    } catch (_: Exception) {
        null
    }

    private val okHttpClient = CronetClientFactory.buildClient(
        OkHttpClient.Builder()
            .protocols(listOf(okhttp3.Protocol.HTTP_2, okhttp3.Protocol.HTTP_1_1))
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
    )

    // Bounded background-priority thread pool isolates P2P & tunnel I/O from browser UI & WebView rendering
    private val nodeWorkerPool = Executors.newFixedThreadPool(8) { runnable ->
        Thread({
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            } catch (_: Throwable) {}
            runnable.run()
        }, "Kazium-NodeWorker").apply { isDaemon = true }
    }

    private val peerConcurrencySemaphore = Semaphore(MAX_CONCURRENT_PEERS)
    private val exitTunnelSemaphore = Semaphore(MAX_EXIT_TUNNELS)
    private val activeExitTunnelsCounter = AtomicInteger(0)

    private val p2pRxBytesAtomic = AtomicLong(0L)
    private val p2pTxBytesAtomic = AtomicLong(0L)

    private var daemonServerSocket: ServerSocket? = null
    private var daemonJob: Job? = null
    var listeningPort: Int = 8080
        private set

    private var latestPeers: List<PeerEntity> = emptyList()
    private var latestPinnedCount: Int = 0
    private var latestNetworkConnected: Boolean = false
    private var latestHasLocalLink: Boolean = false
    private var latestIsWifi: Boolean = false
    private var daemonSocketBound: Boolean = false

    @Volatile
    var bluetoothMeshManager: BluetoothMeshManager? = null
        private set

    @Volatile
    private var cachedExitHttpClient: OkHttpClient? = null
    @Volatile
    private var cachedExitTargetKey: String = ""

    private val initialAllowExit = try {
        nodePrefs.getBoolean(KEY_ALLOW_EXIT_RELAY, false)
    } catch (_: Exception) { false }

    private val initialWifiOnly = try {
        nodePrefs.getBoolean(KEY_WIFI_ONLY_RELAY, false)
    } catch (_: Exception) { false }

    private val initialDaemonPref = try {
        nodePrefs.getBoolean(KEY_DAEMON_ENABLED, false)
    } catch (_: Exception) { false }

    private val initialAllowInternetConnections = try {
        nodePrefs.getBoolean(KEY_ALLOW_INTERNET_CONNECTIONS, false)
    } catch (_: Exception) { false }

    private val initialAllowRemoteExitPeers = try {
        nodePrefs.getBoolean(KEY_ALLOW_REMOTE_EXIT_PEERS, false)
    } catch (_: Exception) { false }

    private val initialAllowRelayForwarding = try {
        nodePrefs.getBoolean(KEY_ALLOW_RELAY_FORWARDING, false)
    } catch (_: Exception) { false }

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
            streamHistory = emptyList(),
            p2pRxBytes = 0L,
            p2pTxBytes = 0L,
            allowExitRelay = initialAllowExit,
            wifiOnlyRelay = initialWifiOnly,
            useExitPeerForBrowser = false,
            activeExitPeerId = null,
            activeExitPeerName = null,
            activeExitHost = null,
            activeExitPort = 0,
            activeExitRelayTunnels = 0,
            daemonStatusText = if (initialDaemonPref) "Initializing..." else "Stopped",
            serviceIsolatedActive = false,
            nodeX25519PubKeyHex = nodeKeyPair?.publicKeyHex ?: "",
            nodeIdentityFingerprint = nodeIdentityKeyPair?.fingerprint ?: "",
            nodeIdentityPubKeyHex = nodeIdentityKeyPair?.publicKeyHex ?: "",
            allowInternetConnections = initialAllowInternetConnections,
            allowRemoteExitPeers = initialAllowRemoteExitPeers,
            allowRelayForwarding = initialAllowRelayForwarding
        )
    )
    val metrics: StateFlow<NetworkMetrics> = _metrics.asStateFlow()

    val discoveryManager = NetworkDiscoveryManager(context, database, nodeScope)

    init {
        activeInstance = this
        MeshNodeForegroundService.onStopRequestedCallback = {
            if (_metrics.value.isDaemonRunning) {
                stopDaemon()
            }
        }
        discoveryManager.onPeerConnectedCallback = { host, port, caps ->
            nodeScope.launch(Dispatchers.IO) {
                try {
                    syncPeersFromRemote(host, port)
                } catch (_: Exception) {}
                try {
                    val pinnedHex = caps.identityPubKeyHex.takeIf { caps.identityVerified && it.length == 64 }
                    syncContentFromPeer(host, port, expectedIdentityPubKeyHex = pinnedHex)
                } catch (_: Exception) {}
            }
        }

        nodeScope.launch(Dispatchers.IO) {
            try {
                cleanLegacyMockData()
                if (initialDaemonPref) {
                    startLocalDaemon()
                    pingAllPeers()
                } else {
                    _metrics.value = _metrics.value.copy(
                        isDaemonRunning = false,
                        daemonStatusText = "Stopped"
                    )
                    recalculateSwarmMetrics()
                }
            } catch (_: CancellationException) {
                // Expected when scope is cancelled on teardown
            } catch (e: Exception) {
                _metrics.value = _metrics.value.copy(
                    daemonStatusText = "Init error: ${e.message ?: "unknown"}"
                )
            }
        }

        nodeScope.launch(Dispatchers.IO) {
            try {
                observePeersAndContent()
            } catch (_: CancellationException) {
            } catch (_: Exception) {}
        }

        nodeScope.launch(Dispatchers.IO) {
            try {
                observePinnedContentCount()
            } catch (_: CancellationException) {
            } catch (_: Exception) {}
        }

        observeNetworkState()
        startRealTrafficSampler()
    }

    private fun isExitRelayPermittedRightNow(): Boolean {
        val m = _metrics.value
        if (!m.allowExitRelay || !daemonSocketBound || !latestNetworkConnected) return false
        if (m.wifiOnlyRelay && !latestIsWifi) return false
        return true
    }

    fun attachBluetoothMeshManager(btManager: BluetoothMeshManager) {
        bluetoothMeshManager = btManager
        btManager.attachNodeHost {
            BluetoothMeshManager.BtNodeHost(
                localPeerId = localNodeId,
                localNodeName = "Kazium-${Build.MODEL.take(16)}",
                listeningPort = listeningPort,
                localPubKeyHex = nodeKeyPair?.publicKeyHex ?: "",
                localIdentityKeyPair = nodeIdentityKeyPair,
                pinnedBlocksProvider = { latestPinnedCount },
                contentCatalogProvider = ::buildSeededContentCatalog,
                contentFetcher = ::fetchLocalSeededBlock,
                onBytesMoved = ::recordP2pBytes
            )
        }
    }

    private fun recalculateSwarmMetrics() {
        val current = _metrics.value
        val btActive = bluetoothMeshManager?.isMeshRunning?.value == true
        val btPeers = bluetoothMeshManager?.discoveredBtPeersCount?.value ?: 0
        val hasTransportLink = latestNetworkConnected || latestHasLocalLink || (btActive && btPeers > 0)
        val online = hasTransportLink && daemonSocketBound && current.isDaemonRunning
        val onlineRemotePeers = latestPeers.filter { it.isOnline && it.peerId != localNodeId }
        val activeRemoteCount = onlineRemotePeers.size

        val health = if (!current.isDaemonRunning || !daemonSocketBound) {
            0
        } else {
            var score = 25 // Bound listening socket
            if (hasTransportLink) score += 25 // Active WAN, LAN, or Bluetooth transport link up
            if (activeRemoteCount > 0) {
                score += 25 // At least one live verified remote peer
                val rtts = onlineRemotePeers.mapNotNull { p -> p.latencyMs.takeIf { it > 0L } }
                if (rtts.isNotEmpty()) {
                    val avgRtt = rtts.average()
                    score += when {
                        avgRtt <= 250.0 -> 25
                        avgRtt <= 800.0 -> 15
                        else -> 5
                    }
                }
            }
            score.coerceIn(0, 100)
        }

        val statusLabel = when {
            !current.isDaemonRunning -> "Stopped"
            !daemonSocketBound -> "Socket Stopped"
            isExitRelayPermittedRightNow() -> "Listening :$listeningPort · KZM2 + Exit Relay"
            current.allowExitRelay && current.wifiOnlyRelay && !latestIsWifi -> "Listening :$listeningPort · Exit Paused (Wi-Fi Only)"
            !latestNetworkConnected && (latestHasLocalLink || btActive) -> "Listening :$listeningPort · Local Mesh (No WAN)"
            else -> "Listening :$listeningPort · KZM2 Encrypted"
        }

        val updated = current.copy(
            activePeers = activeRemoteCount,
            activeConnectedNodesCount = activeRemoteCount,
            totalPinnedBlocks = latestPinnedCount,
            meshHealthPercentage = health,
            isOnline = online,
            activeExitRelayTunnels = activeExitTunnelsCounter.get(),
            daemonStatusText = statusLabel
        )
        _metrics.value = updated

        if (daemonSocketBound && current.isDaemonRunning) {
            val svcActive = MeshNodeForegroundService.startOrUpdate(
                context = context,
                activePeers = activeRemoteCount,
                speedKbps = updated.currentStreamSpeedKbps,
                port = listeningPort,
                exitRelayEnabled = isExitRelayPermittedRightNow(),
                browserUsingExit = updated.useExitPeerForBrowser && !updated.activeExitHost.isNullOrBlank()
            )
            if (svcActive != updated.serviceIsolatedActive) {
                _metrics.value = _metrics.value.copy(serviceIsolatedActive = svcActive)
            }
        }
    }

    private suspend fun cleanLegacyMockData() {
        try {
            database.contentDao().deleteLegacyMockContents()
            database.trafficAuditDao().deleteLegacyMockAudits()
            database.peerDao().deleteLegacyMockPeers()
            database.peerDao().deleteLegacyBootstrapPlaceholders()
        } catch (_: Exception) {}
    }

    /**
     * Measures genuine network I/O from OS kernel UID TrafficStats and P2P sockets
     * every 1 second. Produces 0.0 KB/s when idle (no synthetic decay curves).
     */
    private fun startRealTrafficSampler() {
        nodeScope.launch(Dispatchers.IO) {
            val myUid = Process.myUid()
            var prevUidRx = readUidRxBytesSafe(myUid)
            var prevUidTx = readUidTxBytesSafe(myUid)
            var prevP2pTotal = p2pRxBytesAtomic.get() + p2pTxBytesAtomic.get()
            var baselineTotalBytes = computeTotalBytes(prevUidRx, prevUidTx, prevP2pTotal)

            while (true) {
                kotlinx.coroutines.delay(1000L)
                val curUidRx = readUidRxBytesSafe(myUid)
                val curUidTx = readUidTxBytesSafe(myUid)
                val curP2pRx = p2pRxBytesAtomic.get()
                val curP2pTx = p2pTxBytesAtomic.get()
                val curP2pTotal = curP2pRx + curP2pTx

                val uidDelta = if (curUidRx >= 0L && curUidTx >= 0L && prevUidRx >= 0L && prevUidTx >= 0L) {
                    ((curUidRx - prevUidRx).coerceAtLeast(0L) + (curUidTx - prevUidTx).coerceAtLeast(0L))
                } else {
                    0L
                }
                val p2pDelta = (curP2pTotal - prevP2pTotal).coerceAtLeast(0L)

                // Use TrafficStats when supported; otherwise fall back to exact P2P socket deltas
                val intervalBytes = if (curUidRx >= 0L && curUidTx >= 0L) {
                    maxOf(uidDelta, p2pDelta)
                } else {
                    p2pDelta
                }

                prevUidRx = curUidRx
                prevUidTx = curUidTx
                prevP2pTotal = curP2pTotal

                val current = _metrics.value
                val realKbps = if (current.isDaemonRunning) {
                    (intervalBytes * 8.0) / 1024.0
                } else {
                    0.0
                }
                val curTotal = computeTotalBytes(curUidRx, curUidTx, curP2pTotal)
                val deltaSinceStart = if (current.isDaemonRunning) {
                    (curTotal - baselineTotalBytes).coerceAtLeast(curP2pTotal)
                } else {
                    0L
                }

                val newHistory = if (current.isDaemonRunning && (realKbps > 0.0 || current.streamHistory.isNotEmpty())) {
                    (current.streamHistory + realKbps.toFloat()).takeLast(25)
                } else emptyList()

                _metrics.value = current.copy(
                    currentStreamSpeedKbps = realKbps,
                    totalDataStreamedBytes = deltaSinceStart,
                    p2pRxBytes = curP2pRx,
                    p2pTxBytes = curP2pTx,
                    streamHistory = newHistory,
                    activeExitRelayTunnels = if (current.isDaemonRunning) activeExitTunnelsCounter.get() else 0
                )

                if (daemonSocketBound && current.isDaemonRunning) {
                    MeshNodeForegroundService.startOrUpdate(
                        context = context,
                        activePeers = current.activePeers,
                        speedKbps = realKbps,
                        port = listeningPort,
                        exitRelayEnabled = isExitRelayPermittedRightNow(),
                        browserUsingExit = current.useExitPeerForBrowser && !current.activeExitHost.isNullOrBlank()
                    )
                }
            }
        }
    }

    private fun readUidRxBytesSafe(uid: Int): Long {
        return try {
            val v = TrafficStats.getUidRxBytes(uid)
            if (v == TrafficStats.UNSUPPORTED.toLong()) -1L else v
        } catch (_: Throwable) {
            -1L
        }
    }

    private fun readUidTxBytesSafe(uid: Int): Long {
        return try {
            val v = TrafficStats.getUidTxBytes(uid)
            if (v == TrafficStats.UNSUPPORTED.toLong()) -1L else v
        } catch (_: Throwable) {
            -1L
        }
    }

    private fun computeTotalBytes(uidRx: Long, uidTx: Long, p2pTotal: Long): Long {
        return if (uidRx >= 0L && uidTx >= 0L) {
            uidRx + uidTx
        } else {
            p2pTotal
        }
    }

    private fun recordP2pBytes(rx: Long, tx: Long) {
        if (rx > 0L) p2pRxBytesAtomic.addAndGet(rx)
        if (tx > 0L) p2pTxBytesAtomic.addAndGet(tx)
    }

    private fun observeNetworkState() {
        nodeScope.launch(Dispatchers.IO) {
            discoveryManager.networkState.collect { netState ->
                latestNetworkConnected = netState.isConnected
                latestHasLocalLink = netState.hasLocalLink
                latestIsWifi = netState.isWifi
                _metrics.value = _metrics.value.copy(
                    activeInterface = netState.interfaceName,
                    localIp = netState.localIpV4Address,
                    natType = netState.natType,
                    publicIp = netState.publicIpV4,
                    publicPort = netState.publicPort,
                    globalIpv6 = netState.globalIpV6,
                    upnpStatus = netState.upnpStatus,
                    wanReachable = netState.wanReachable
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

    private suspend fun observePinnedContentCount() {
        database.contentDao().getContentCount().collect { count ->
            latestPinnedCount = count
            _metrics.value = _metrics.value.copy(totalPinnedBlocks = count)
        }
    }

    suspend fun pingAllPeers() = withContext(Dispatchers.IO) {
        val peers = database.peerDao().getAllPeersList()
        val keyPair = nodeKeyPair
        for (peer in peers) {
            if (peer.peerId == localNodeId) {
                continue
            }

            if (peer.multiaddress.startsWith("/bluetooth/")) {
                // BLE proximity entries are updated passively by BluetoothMeshManager scan callbacks
                continue
            }

            val host = extractHostFromMultiaddress(peer.multiaddress)
            val port = extractPortFromMultiaddress(peer.multiaddress)
            if (host.isNullOrBlank() || port <= 0) {
                database.peerDao().updatePeerLatency(peer.peerId, 0L, false)
                continue
            }

            val encryptedProbe = if (keyPair != null) {
                MeshTunnelProtocol.probeEncryptedHandshake(
                    host = host,
                    port = port,
                    localPeerId = localNodeId,
                    localNodeName = "Kazium-${Build.MODEL.take(16)}",
                    listeningPort = listeningPort,
                    localPubKeyHex = keyPair.publicKeyHex,
                    pinnedBlocks = latestPinnedCount,
                    allowExitRelay = isExitRelayPermittedRightNow(),
                    onBytesMoved = ::recordP2pBytes,
                    localIdentityKeyPair = nodeIdentityKeyPair
                )
            } else null

            if (encryptedProbe != null) {
                val (rtt, caps) = encryptedProbe
                val updatedRegion = buildString {
                    append(if (caps.supportsExitRelay) "Exit Relay · KZM2" else "Encrypted Peer · KZM2")
                    if (host.startsWith("192.168.") || host.startsWith("10.") || host.startsWith("172.")) {
                        append(" · Local Subnet (NSD)")
                    }
                }
                val idVerified = caps.identityVerified && caps.identityFingerprint.isNotBlank()
                val tofuEval = MeshTunnelProtocol.resolveAndPinPeerIdentity(
                    context = context,
                    peerId = peer.peerId,
                    incomingVerifiedPubKeyHex = if (idVerified) caps.identityPubKeyHex else null,
                    incomingRawPubKeyHexIfFailed = caps.unverifiedPresentedPubKeyHex
                )
                database.peerDao().insertPeers(
                    listOf(
                        peer.copy(
                            name = caps.nodeName.ifBlank { peer.name },
                            latencyMs = rtt,
                            isOnline = true,
                            blocksShared = caps.pinnedBlocks.coerceAtLeast(peer.blocksShared),
                            region = updatedRegion,
                            isIdentityVerified = tofuEval.isIdentityVerified,
                            identityFingerprint = tofuEval.currentFingerprint.ifBlank { if (idVerified) caps.identityFingerprint else "" },
                            identityPubKeyHex = if (tofuEval.isIdentityVerified) caps.identityPubKeyHex else "",
                            identityKeyChanged = tofuEval.identityKeyChanged,
                            pinnedIdentityFingerprint = tofuEval.pinnedFingerprint.ifBlank { peer.pinnedIdentityFingerprint }
                        )
                    )
                )
            } else {
                // Strict encrypted KZM2 requirement: if KZM2 probe fails, mark peer offline without clearing TOFU pin
                database.peerDao().updatePeerLatency(peer.peerId, 0L, false)
            }
        }
    }

    /**
     * Records a completed browser/mesh navigation event without inventing synthetic byte sizes.
     * Actual byte throughput is measured via TrafficStats & P2P socket counters.
     */
    fun recordBrowserTraffic(bytes: Long, url: String) {
        val isWeb2 = url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)
        val isMesh = url.startsWith("ipfs://", ignoreCase = true) ||
            url.startsWith("mesh://", ignoreCase = true) ||
            url.startsWith("dweb://", ignoreCase = true) ||
            url.startsWith("p2p://", ignoreCase = true) ||
            url.startsWith("kas://", ignoreCase = true) ||
            url.startsWith("kaspa://", ignoreCase = true) ||
            DomainConstants.isCustomDomain(url)

        val current = _metrics.value
        val knownBytes = if (bytes > 0L) bytes else 0L
        val savedDelta = if (isMesh && knownBytes > 0L) knownBytes else 0L

        _metrics.value = current.copy(
            p2pBandwidthSavedBytes = current.p2pBandwidthSavedBytes + savedDelta,
            centralRequestsResolved = current.centralRequestsResolved + (if (isWeb2 && !current.useExitPeerForBrowser) 1 else 0),
            decentralizedRequestsResolved = current.decentralizedRequestsResolved + (if (isMesh || current.useExitPeerForBrowser) 1 else 0)
        )
    }

    private fun extractHostFromMultiaddress(multiaddr: String): String? {
        val parts = multiaddr.split("/")
        val dnsIndex = parts.indexOfFirst { it == "dns4" || it == "dns" || it == "ip4" || it == "ip6" }
        return if (dnsIndex != -1 && dnsIndex + 1 < parts.size) {
            parts[dnsIndex + 1].takeIf { it.isNotBlank() }
        } else {
            null
        }
    }

    private fun extractPortFromMultiaddress(multiaddr: String): Int {
        val parts = multiaddr.split("/")
        val portIdx = parts.indexOfFirst { it == "tcp" || it == "udp" }
        if (portIdx != -1 && portIdx + 1 < parts.size) {
            return parts[portIdx + 1].toIntOrNull() ?: 8080
        }
        return if (multiaddr.contains("/https")) 443 else 8080
    }

    private fun startLocalDaemon() {
        if (daemonServerSocket != null) return
        daemonJob = nodeScope.launch(Dispatchers.IO) {
            try {
                val server = try {
                    ServerSocket().apply {
                        reuseAddress = true
                        bind(java.net.InetSocketAddress(8080), 50)
                    }.also { listeningPort = 8080 }
                } catch (_: Exception) {
                    ServerSocket().apply {
                        reuseAddress = true
                        bind(java.net.InetSocketAddress(0), 50)
                    }.also { listeningPort = it.localPort }
                }
                daemonServerSocket = server
                daemonSocketBound = true
                _metrics.value = _metrics.value.copy(isDaemonRunning = true)
                recalculateSwarmMetrics()

                discoveryManager.startLocalDiscoveryBroadcast(listeningPort, localNodeId)
                discoveryManager.onDaemonStarted(listeningPort)

                while (daemonServerSocket != null && !server.isClosed) {
                    try {
                        val client = server.accept().apply {
                            keepAlive = true
                            tcpNoDelay = true
                        }
                        if (!peerConcurrencySemaphore.tryAcquire()) {
                            try { client.close() } catch (_: Exception) {}
                            continue
                        }
                        nodeWorkerPool.execute {
                            nodeScope.launch(Dispatchers.IO) {
                                try {
                                    handleIncomingConnection(client)
                                } finally {
                                    peerConcurrencySemaphore.release()
                                }
                            }
                        }
                    } catch (_: Exception) {
                        break
                    }
                }
            } catch (e: Exception) {
                daemonSocketBound = false
                _metrics.value = _metrics.value.copy(
                    isDaemonRunning = false,
                    daemonStatusText = "Bind failed: ${e.message ?: "error"}"
                )
                recalculateSwarmMetrics()
            }
        }
    }

    private suspend fun handleIncomingConnection(client: Socket) = withContext(Dispatchers.IO) {
        try {
            client.soTimeout = 6000
            val bufferedIn = BufferedInputStream(client.getInputStream())
            bufferedIn.mark(8)
            val magicPeek = ByteArray(4)
            var peeked = 0
            while (peeked < 4) {
                val n = bufferedIn.read(magicPeek, peeked, 4 - peeked)
                if (n <= 0) break
                peeked += n
            }

            if (peeked == 4 && magicPeek.contentEquals(MeshTunnelProtocol.MAGIC)) {
                // Rewind isn't even needed because acceptAsResponder(alreadyReadMagic = true) consumes after KZM2,
                // but pass a Socket wrapper whose getInputStream() returns bufferedIn so mark/buffer bytes aren't lost!
                val wrappedSocket = object : Socket() {
                    override fun getInputStream() = bufferedIn
                    override fun getOutputStream() = client.getOutputStream()
                    override fun getInetAddress() = client.inetAddress
                    override fun getPort() = client.port
                    override fun setSoTimeout(timeout: Int) { client.soTimeout = timeout }
                    override fun getSoTimeout() = client.soTimeout
                    override fun isClosed() = client.isClosed
                    override fun close() = client.close()
                }
                MeshTunnelProtocol.handleIncomingEncryptedSession(
                    clientSocket = wrappedSocket,
                    localPeerId = localNodeId,
                    localNodeName = "Kazium-${Build.MODEL.take(16)}",
                    listeningPort = listeningPort,
                    localPubKeyHex = nodeKeyPair?.publicKeyHex ?: "",
                    pinnedBlocksProvider = { latestPinnedCount },
                    onlinePeersProvider = ::buildOnlinePeersJsonArray,
                    allowExitRelay = ::isExitRelayPermittedRightNow,
                    exitTunnelSemaphore = exitTunnelSemaphore,
                    activeTunnelsCounter = activeExitTunnelsCounter,
                    onBytesMoved = ::recordP2pBytes,
                    onTunnelStateChanged = { recalculateSwarmMetrics() },
                    localIdentityKeyPair = nodeIdentityKeyPair,
                    onPeerHandshake = { clientCaps ->
                        val remoteHostAddr = client.inetAddress?.hostAddress
                        if (clientCaps.peerId.isNotBlank() && clientCaps.peerId != localNodeId && !remoteHostAddr.isNullOrBlank()) {
                            nodeScope.launch(Dispatchers.IO) {
                                try {
                                    val port = if (clientCaps.listeningPort in 1..65535) clientCaps.listeningPort else client.port
                                    val formattedAddr = if (remoteHostAddr.contains(":")) "/ip6/$remoteHostAddr/tcp/$port" else "/ip4/$remoteHostAddr/tcp/$port"
                                    val idVerified = clientCaps.identityVerified && clientCaps.identityFingerprint.isNotBlank()
                                    val tofuEval = MeshTunnelProtocol.resolveAndPinPeerIdentity(
                                        context = context,
                                        peerId = clientCaps.peerId,
                                        incomingVerifiedPubKeyHex = if (idVerified) clientCaps.identityPubKeyHex else null,
                                        incomingRawPubKeyHexIfFailed = clientCaps.unverifiedPresentedPubKeyHex
                                    )
                                    database.peerDao().insertPeers(
                                        listOf(
                                            PeerEntity(
                                                peerId = clientCaps.peerId,
                                                name = clientCaps.nodeName.ifBlank { "Kazium Peer ($remoteHostAddr)" },
                                                multiaddress = formattedAddr,
                                                latencyMs = 1L,
                                                isOnline = true,
                                                blocksShared = clientCaps.pinnedBlocks.coerceAtLeast(0),
                                                region = if (clientCaps.supportsExitRelay) "Exit Relay · KZM2" else "Encrypted Peer · KZM2",
                                                isBootstrap = false,
                                                isIdentityVerified = tofuEval.isIdentityVerified,
                                                identityFingerprint = tofuEval.currentFingerprint.ifBlank { if (idVerified) clientCaps.identityFingerprint else "" },
                                                identityPubKeyHex = if (tofuEval.isIdentityVerified) clientCaps.identityPubKeyHex else "",
                                                identityKeyChanged = tofuEval.identityKeyChanged,
                                                pinnedIdentityFingerprint = tofuEval.pinnedFingerprint
                                            )
                                        )
                                    )
                                } catch (_: Exception) {}
                            }
                        }
                    },
                    allowRemoteInternetExit = { _metrics.value.allowRemoteExitPeers },
                    contentCatalogProvider = ::buildSeededContentCatalog,
                    contentFetcher = ::fetchLocalSeededBlock,
                    allowRelayForwarding = { _metrics.value.allowRelayForwarding },
                    knownPeerTargetValidator = ::isKnownMeshPeerTarget
                )
                return@withContext
            }

            // Reject any plaintext HTTP or legacy unencrypted peer handshake attempts cleanly (426 Upgrade Required)
            val errResp = "HTTP/1.1 426 Upgrade Required\r\n" +
                "Content-Type: text/plain\r\n" +
                "Connection: close\r\n\r\n" +
                "Kazium Mesh requires KZM2 encrypted framing.\n"
            try {
                client.getOutputStream().write(errResp.toByteArray(Charsets.UTF_8))
                client.getOutputStream().flush()
            } catch (_: Exception) {}
        } catch (_: Exception) {
        } finally {
            try { client.close() } catch (_: Exception) {}
        }
    }

    private fun buildSeededContentCatalog(): List<MeshTunnelProtocol.MeshContentSummary> {
        return try {
            runBlocking {
                database.contentDao().getSeededContentsSync(100).map { entity ->
                    MeshTunnelProtocol.MeshContentSummary(
                        cid = entity.cid,
                        title = entity.title,
                        contentType = entity.contentType,
                        sizeBytes = entity.sizeBytes,
                        sha256Hash = entity.sha256Hash,
                        protocolPrefix = entity.protocolPrefix,
                        authorPeerId = entity.authorPeerId,
                        authorAddress = entity.authorAddress,
                        signature = entity.signature,
                        createdAt = entity.createdAt
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun fetchLocalSeededBlock(queryOrCid: String): MeshTunnelProtocol.MeshContentBlock? {
        val clean = queryOrCid.trim()
        if (clean.isBlank()) return null
        return try {
            runBlocking {
                val entity = database.contentDao().getContentByCid(clean)?.takeIf { it.isSeeding }
                    ?: database.contentDao().searchSeededContent(clean)
                    ?: return@runBlocking null
                if (entity.content.toByteArray(Charsets.UTF_8).size > MeshTunnelProtocol.MAX_MESH_CONTENT_BYTES) {
                    return@runBlocking null
                }
                addP2pBandwidth(entity.sizeBytes)
                incrementCrossVerifications()
                MeshTunnelProtocol.MeshContentBlock(
                    cid = entity.cid,
                    title = entity.title,
                    content = entity.content,
                    contentType = entity.contentType,
                    sizeBytes = entity.sizeBytes,
                    sha256Hash = entity.sha256Hash,
                    protocolPrefix = entity.protocolPrefix,
                    authorPeerId = entity.authorPeerId,
                    authorAddress = entity.authorAddress,
                    signature = entity.signature,
                    createdAt = entity.createdAt
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun buildOnlinePeersJsonArray(): JSONArray {
        val arr = JSONArray()
        latestPeers.filter {
            it.isOnline && it.peerId != localNodeId && !it.multiaddress.startsWith("/bluetooth/")
        }.take(20).forEach { p ->
            val h = extractHostFromMultiaddress(p.multiaddress) ?: return@forEach
            val port = extractPortFromMultiaddress(p.multiaddress)
            arr.put(
                JSONObject().apply {
                    put("peerId", p.peerId)
                    put("name", p.name)
                    put("host", h)
                    put("port", port)
                    put("supportsExitRelay", p.region.contains("Exit Relay"))
                }
            )
        }
        return arr
    }

    private fun stopLocalDaemon() {
        discoveryManager.stopLocalDiscovery()
        discoveryManager.onDaemonStopped()
        daemonSocketBound = false
        try {
            daemonServerSocket?.close()
        } catch (_: Exception) {}
        daemonServerSocket = null
        daemonJob?.cancel()
        daemonJob = null
        MeshNodeForegroundService.stop(context)
        _metrics.value = _metrics.value.copy(serviceIsolatedActive = false)
    }

    fun scanLocalNetwork() {
        discoveryManager.scanLocalNetwork()
    }

    suspend fun connectToPeer(host: String, port: Int): P2PHandshakeResult {
        val res = discoveryManager.establishP2PConnection(
            host = host,
            port = port,
            onBytesMoved = ::recordP2pBytes
        )
        if (res.success) {
            nodeScope.launch(Dispatchers.IO) {
                syncPeersFromRemote(host, port)
                val peerPin = try {
                    database.peerDao().getAllPeersList()
                        .firstOrNull { it.peerId == res.peerId }
                        ?.identityPubKeyHex
                        ?.takeIf { it.length == 64 }
                } catch (_: Exception) { null }
                syncContentFromPeer(host, port, expectedIdentityPubKeyHex = peerPin)
            }
        }
        return res
    }

    /**
     * Queries a connected peer for other live peers in its swarm (P2P gossip) and
     * verifies each candidate with a real encrypted handshake.
     */
    suspend fun syncPeersFromRemote(
        host: String,
        port: Int,
        hostResolver: ((String) -> List<java.net.InetAddress>)? = null
    ): Int = withContext(Dispatchers.IO) {
        val remoteIsSameLocalNetwork = MeshTunnelProtocol.isHostOnSameLocalNetwork(host, hostResolver)
        val gossiped = MeshTunnelProtocol.fetchPeersOverEncryptedSession(
            host = host,
            port = port,
            onBytesMoved = ::recordP2pBytes,
            hostResolver = hostResolver
        )
        var added = 0
        for (item in gossiped) {
            val peerHost = item.optString("host", "").trim()
            val peerPort = item.optInt("port", 8080)
            val peerId = item.optString("peerId", "")
            val peerName = item.optString("name", "")
            if (peerHost.isBlank() || peerId == localNodeId) continue
            if (!MeshTunnelProtocol.isAllowedGossipPeerHost(peerHost, remoteIsSameLocalNetwork, hostResolver)) continue
            if (peerHost == _metrics.value.localIp && peerPort == listeningPort) continue
            val res = discoveryManager.establishP2PConnection(
                host = peerHost,
                port = peerPort,
                peerIdHint = peerId.takeIf { it.isNotBlank() },
                nodeNameHint = peerName.takeIf { it.isNotBlank() },
                onBytesMoved = ::recordP2pBytes
            )
            if (res.success) added++
        }
        added
    }

    /**
     * Opportunistically replicates verified KZM2 content blocks from a connected peer so surviving
     * nodes and offline browsers continue serving content if the original author disconnects.
     */
    suspend fun syncContentFromPeer(
        host: String,
        port: Int,
        expectedIdentityPubKeyHex: String? = null,
        maxItems: Int = 10
    ): Int = withContext(Dispatchers.IO) {
        var replicated = 0
        var socket: Socket? = null
        var session: MeshTunnelProtocol.EncryptedSession? = null
        try {
            socket = Socket()
            socket.connect(InetSocketAddress(host, port), 5000)
            socket.soTimeout = 10000
            session = MeshTunnelProtocol.EncryptedSession.openAsInitiator(socket, ::recordP2pBytes)
            if (!expectedIdentityPubKeyHex.isNullOrBlank()) {
                MeshTunnelProtocol.verifyPinnedServerIdentity(
                    session = session,
                    expectedIdentityPubKeyHex = expectedIdentityPubKeyHex,
                    localPeerId = localNodeId,
                    localNodeName = "Kazium-${Build.MODEL.take(16)}",
                    listeningPort = listeningPort,
                    localPubKeyHex = nodeKeyPair?.publicKeyHex ?: "",
                    localIdentityKeyPair = nodeIdentityKeyPair
                )
            }
            val catalog = MeshTunnelProtocol.fetchContentCatalogOverSession(session)
            for (summary in catalog) {
                if (replicated >= maxItems) break
                if (summary.sizeBytes <= 0L || summary.sizeBytes > MeshTunnelProtocol.MAX_MESH_CONTENT_BYTES) continue
                val alreadyLocal = database.contentDao().getContentByCid(summary.cid)
                if (alreadyLocal != null) continue
                val block = try {
                    MeshTunnelProtocol.fetchContentOverSession(session, summary.cid)
                } catch (_: Exception) {
                    null
                } ?: continue

                persistVerifiedReplica(block)
                replicated++
            }
        } catch (_: Exception) {
        } finally {
            try { session?.close() } catch (_: Exception) {}
            try { socket?.close() } catch (_: Exception) {}
        }
        replicated
    }

    /**
     * Searches connected KZM2 peers directly, then 1-hop E2E encrypted relays through surviving
     * peers, and finally off-grid Bluetooth RFCOMM peers for decentralized content when local DB misses.
     */
    suspend fun fetchContentFromMeshSwarm(queryOrCid: String): Pair<ContentEntity, String>? = withContext(Dispatchers.IO) {
        val clean = queryOrCid.trim()
        if (clean.isBlank()) return@withContext null

        val allPeers = try { database.peerDao().getAllPeersList() } catch (_: Exception) { emptyList() }
        val tcpPeers = allPeers.filter {
            it.peerId != localNodeId &&
                !it.identityKeyChanged &&
                !it.multiaddress.startsWith("/bluetooth/") &&
                extractHostFromMultiaddress(it.multiaddress) != null
        }.sortedWith(compareByDescending<PeerEntity> { it.isOnline }.thenByDescending { it.isIdentityVerified }.thenBy { it.latencyMs })

        val onlinePeers = mutableListOf<PeerEntity>()
        val unreachablePeers = mutableListOf<PeerEntity>()

        for (peer in tcpPeers) {
            val host = extractHostFromMultiaddress(peer.multiaddress) ?: continue
            val port = extractPortFromMultiaddress(peer.multiaddress)
            if (port <= 0) continue

            if (peer.isOnline) {
                var socket: Socket? = null
                var session: MeshTunnelProtocol.EncryptedSession? = null
                try {
                    socket = Socket()
                    socket.connect(InetSocketAddress(host, port), 4500)
                    socket.soTimeout = 10000
                    session = MeshTunnelProtocol.EncryptedSession.openAsInitiator(socket, ::recordP2pBytes)
                    val pinnedHex = peer.identityPubKeyHex.takeIf { peer.isIdentityVerified && it.length == 64 }
                    if (pinnedHex != null) {
                        MeshTunnelProtocol.verifyPinnedServerIdentity(
                            session = session,
                            expectedIdentityPubKeyHex = pinnedHex,
                            localPeerId = localNodeId,
                            localNodeName = "Kazium-${Build.MODEL.take(16)}",
                            listeningPort = listeningPort,
                            localPubKeyHex = nodeKeyPair?.publicKeyHex ?: "",
                            localIdentityKeyPair = nodeIdentityKeyPair
                        )
                    }
                    val block = MeshTunnelProtocol.fetchContentOverSession(session, clean)
                    onlinePeers.add(peer)
                    if (block != null) {
                        val stored = persistVerifiedReplica(block)
                        addP2pBandwidth(stored.sizeBytes)
                        incrementCrossVerifications()
                        return@withContext Pair(stored, "Peer Mesh (KZM2 Direct · ${peer.name})")
                    }
                } catch (_: Exception) {
                    unreachablePeers.add(peer)
                    try { database.peerDao().updatePeerLatency(peer.peerId, 0L, false) } catch (_: Exception) {}
                } finally {
                    try { session?.close() } catch (_: Exception) {}
                    try { socket?.close() } catch (_: Exception) {}
                }
            } else {
                unreachablePeers.add(peer)
            }
        }

        // Fallback via 1-hop E2E encrypted relay: A -> surviving relay R -> target peer T
        for (relayPeer in onlinePeers) {
            val relayHost = extractHostFromMultiaddress(relayPeer.multiaddress) ?: continue
            val relayPort = extractPortFromMultiaddress(relayPeer.multiaddress)
            if (relayPort <= 0) continue
            val relayPin = relayPeer.identityPubKeyHex.takeIf { relayPeer.isIdentityVerified && it.length == 64 }

            for (targetPeer in unreachablePeers) {
                if (targetPeer.peerId == relayPeer.peerId) continue
                val targetHost = extractHostFromMultiaddress(targetPeer.multiaddress) ?: continue
                val targetPort = extractPortFromMultiaddress(targetPeer.multiaddress)
                if (targetPort <= 0) continue
                val targetPin = targetPeer.identityPubKeyHex.takeIf { targetPeer.isIdentityVerified && it.length == 64 }

                var e2e: MeshTunnelProtocol.EncryptedSession? = null
                var hop: MeshTunnelProtocol.EncryptedSession? = null
                try {
                    val pair = MeshTunnelProtocol.openRelayedEndToEndSession(
                        relayHost = relayHost,
                        relayPort = relayPort,
                        targetHost = targetHost,
                        targetPort = targetPort,
                        visitedPeerIds = listOf(localNodeId),
                        hopsRemaining = 1,
                        expectedRelayIdentityPubKeyHex = relayPin,
                        expectedTargetIdentityPubKeyHex = targetPin,
                        onBytesMoved = ::recordP2pBytes
                    )
                    e2e = pair.first
                    hop = pair.second
                    val block = MeshTunnelProtocol.fetchContentOverSession(e2e, clean)
                    if (block != null) {
                        val stored = persistVerifiedReplica(block)
                        addP2pBandwidth(stored.sizeBytes)
                        incrementCrossVerifications()
                        return@withContext Pair(stored, "E2E Encrypted Relay (${relayPeer.name} -> ${targetPeer.name})")
                    }
                } catch (_: Exception) {
                } finally {
                    try { e2e?.close() } catch (_: Exception) {}
                    try { hop?.close() } catch (_: Exception) {}
                }
            }
        }

        // Off-grid Bluetooth RFCOMM KZM2 fallback when Wi-Fi/Cellular unavailable
        val btBlock = try {
            bluetoothMeshManager?.fetchContentFromBluetoothPeers(
                queryOrCid = clean,
                localPeerId = localNodeId,
                localKeyPair = nodeKeyPair,
                localIdentityKeyPair = nodeIdentityKeyPair,
                onBytesMoved = ::recordP2pBytes
            )
        } catch (_: Exception) { null }

        if (btBlock != null) {
            val stored = persistVerifiedReplica(btBlock)
            addP2pBandwidth(stored.sizeBytes)
            incrementCrossVerifications()
            return@withContext Pair(stored, "Off-Grid Bluetooth KZM2 Mesh")
        }

        null
    }

    private suspend fun persistVerifiedReplica(block: MeshTunnelProtocol.MeshContentBlock): ContentEntity {
        val existing = database.contentDao().getContentByCid(block.cid)
        val entity = ContentEntity(
            cid = block.cid,
            title = block.title,
            content = block.content,
            contentType = block.contentType,
            sizeBytes = block.sizeBytes,
            isPinned = existing?.isPinned ?: false,
            isSeeding = true,
            centralizedMirrorUrl = existing?.centralizedMirrorUrl,
            authorPeerId = block.authorPeerId,
            authorAddress = block.authorAddress,
            signature = block.signature,
            createdAt = block.createdAt,
            sha256Hash = block.sha256Hash,
            protocolPrefix = block.protocolPrefix
        )
        database.contentDao().insertContent(entity)
        return entity
    }

    fun selectExitFailoverCandidates(
        peers: List<PeerEntity>,
        failedPeerId: String?
    ): List<PeerEntity> {
        return peers.filter { peer ->
            peer.peerId != localNodeId &&
                peer.peerId != failedPeerId &&
                !peer.identityKeyChanged &&
                !peer.multiaddress.startsWith("/bluetooth/") &&
                peer.region.contains("Exit Relay", ignoreCase = true) &&
                extractHostFromMultiaddress(peer.multiaddress) != null
        }.sortedWith(
            compareByDescending<PeerEntity> { it.isOnline }
                .thenByDescending { it.isIdentityVerified }
                .thenBy { it.latencyMs }
        )
    }

    fun setAllowExitRelay(enabled: Boolean) {
        nodePrefs.edit().putBoolean(KEY_ALLOW_EXIT_RELAY, enabled).apply()
        _metrics.value = _metrics.value.copy(allowExitRelay = enabled)
        recalculateSwarmMetrics()
    }

    fun setWifiOnlyRelay(wifiOnly: Boolean) {
        nodePrefs.edit().putBoolean(KEY_WIFI_ONLY_RELAY, wifiOnly).apply()
        _metrics.value = _metrics.value.copy(wifiOnlyRelay = wifiOnly)
        recalculateSwarmMetrics()
    }

    fun setAllowInternetConnections(enabled: Boolean) {
        nodePrefs.edit().putBoolean(KEY_ALLOW_INTERNET_CONNECTIONS, enabled).apply()
        val daemonActive = daemonSocketBound && _metrics.value.isDaemonRunning
        _metrics.value = _metrics.value.copy(
            allowInternetConnections = enabled,
            upnpStatus = if (!enabled) "Off (Local network only)" else _metrics.value.upnpStatus,
            wanReachable = if (!enabled) false else _metrics.value.wanReachable,
            publicPort = if (!enabled) 0 else _metrics.value.publicPort
        )
        discoveryManager.updateAllowInternetConnections(
            enabled = enabled,
            daemonRunning = daemonActive,
            listeningPort = listeningPort
        )
        recalculateSwarmMetrics()
    }

    fun setAllowRemoteExitPeers(enabled: Boolean) {
        nodePrefs.edit().putBoolean(KEY_ALLOW_REMOTE_EXIT_PEERS, enabled).apply()
        _metrics.value = _metrics.value.copy(allowRemoteExitPeers = enabled)
        recalculateSwarmMetrics()
    }

    fun setAllowRelayForwarding(enabled: Boolean) {
        nodePrefs.edit().putBoolean(KEY_ALLOW_RELAY_FORWARDING, enabled).apply()
        _metrics.value = _metrics.value.copy(allowRelayForwarding = enabled)
        recalculateSwarmMetrics()
    }

    /**
     * Validates whether targetHost and targetPort correspond to a known Kazium mesh peer
     * that was discovered and handshaken, and only on their mesh listening port.
     */
    fun isKnownMeshPeerTarget(targetHost: String, targetPort: Int): Boolean {
        if (targetHost.isBlank() || targetPort !in 1..65535) return false
        val peers = if (latestPeers.isNotEmpty()) latestPeers else runCatching { database.peerDao().getAllPeersSync() }.getOrDefault(emptyList())
        if (peers.isEmpty()) return false

        val cleanTargetHost = targetHost.trim()
        for (peer in peers) {
            if (peer.peerId == localNodeId) continue
            val peerHost = extractHostFromMultiaddress(peer.multiaddress)?.trim() ?: continue
            val peerPort = extractPortFromMultiaddress(peer.multiaddress)
            if (targetPort != peerPort) continue

            if (cleanTargetHost.equals(peerHost, ignoreCase = true)) {
                return true
            }
            val targetAddrs = try { java.net.InetAddress.getAllByName(cleanTargetHost) } catch (_: Exception) { null }
            val peerAddrs = try { java.net.InetAddress.getAllByName(peerHost) } catch (_: Exception) { null }
            if (targetAddrs != null && peerAddrs != null) {
                val targetSet = targetAddrs.mapNotNull { it.hostAddress }.toSet()
                if (peerAddrs.any { addr -> addr.hostAddress?.let { it in targetSet } == true }) {
                    return true
                }
            }
        }
        return false
    }

    /**
     * Selects a remote Kazium Exit Peer for browser internet tunneling and enables
     * fail-closed WebView Exit Routing. Returns true if the peer has valid host/port.
     */
    fun connectBrowserToExitPeer(peer: PeerEntity): Boolean {
        if (peer.identityKeyChanged) return false
        val host = extractHostFromMultiaddress(peer.multiaddress) ?: return false
        val port = extractPortFromMultiaddress(peer.multiaddress)
        if (port <= 0) return false
        val pinnedHex = peer.identityPubKeyHex.takeIf { peer.isIdentityVerified && it.length == 64 }
        val key = "$host:$port:${pinnedHex ?: ""}"
        synchronized(this) {
            if (cachedExitTargetKey != key) {
                cachedExitHttpClient = MeshTunnelProtocol.createExitRoutedHttpClient(
                    exitHost = host,
                    exitPort = port,
                    onBytesMoved = ::recordP2pBytes,
                    expectedIdentityPubKeyHex = pinnedHex
                )
                cachedExitTargetKey = key
            }
        }
        _metrics.value = _metrics.value.copy(
            useExitPeerForBrowser = true,
            activeExitPeerId = peer.peerId,
            activeExitPeerName = peer.name,
            activeExitHost = host,
            activeExitPort = port
        )
        recalculateSwarmMetrics()
        return true
    }

    fun setUseExitPeerForBrowser(enabled: Boolean) {
        val current = _metrics.value
        if (enabled && (current.activeExitHost.isNullOrBlank() || current.activeExitPort <= 0)) {
            return
        }
        _metrics.value = current.copy(useExitPeerForBrowser = enabled)
        recalculateSwarmMetrics()
    }

    fun disconnectBrowserExitPeer() {
        synchronized(this) {
            cachedExitHttpClient = null
            cachedExitTargetKey = ""
        }
        _metrics.value = _metrics.value.copy(
            useExitPeerForBrowser = false,
            activeExitPeerId = null,
            activeExitPeerName = null,
            activeExitHost = null,
            activeExitPort = 0
        )
        recalculateSwarmMetrics()
    }

    fun isBrowserExitRoutingActive(): Boolean {
        val m = _metrics.value
        return m.useExitPeerForBrowser && !m.activeExitHost.isNullOrBlank() && m.activeExitPort > 0
    }

    /**
     * Executes a WebView GET/HEAD request transparently through the selected remote Kazium Exit Peer
     * using X25519 + ChaCha20-Poly1305 encryption and remote DoH resolution.
     * Automatically fails over to a verified backup Exit Peer if the primary exit peer drops, and
     * remains strictly fail-closed (returns 502, never leaks to local ISP) if all exit peers are down.
     */
    fun executeExitProxiedRequest(request: WebResourceRequest): WebResourceResponse? {
        val client = cachedExitHttpClient ?: return null
        val url = request.url?.toString() ?: return null
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return null
        }

        fun buildOkHttpRequest(): Request {
            val reqBuilder = Request.Builder().url(url)
            if (request.method.equals("HEAD", ignoreCase = true)) {
                reqBuilder.head()
            } else {
                reqBuilder.get()
            }
            request.requestHeaders?.forEach { (k, v) ->
                if (!k.equals("Host", ignoreCase = true) && !k.equals("Content-Length", ignoreCase = true)) {
                    reqBuilder.header(k, v)
                }
            }
            return reqBuilder.build()
        }

        fun toWebResourceResponse(response: okhttp3.Response): WebResourceResponse {
            val body = response.body
            val contentType = response.header("Content-Type") ?: "text/html; charset=utf-8"
            val mimeType = contentType.substringBefore(";").trim().ifBlank { "text/html" }
            val charset = contentType.substringAfter("charset=", "")
                .substringBefore(";")
                .trim()
                .ifBlank { "utf-8" }

            val responseHeaders = mutableMapOf<String, String>()
            for (i in 0 until response.headers.size) {
                responseHeaders[response.headers.name(i)] = response.headers.value(i)
            }

            _metrics.value = _metrics.value.copy(
                decentralizedRequestsResolved = _metrics.value.decentralizedRequestsResolved + 1
            )

            return WebResourceResponse(
                mimeType,
                charset,
                response.code,
                response.message.ifBlank { "OK" },
                responseHeaders,
                body?.byteStream() ?: ByteArrayInputStream(ByteArray(0))
            )
        }

        return try {
            val response = client.newCall(buildOkHttpRequest()).execute()
            toWebResourceResponse(response)
        } catch (primaryErr: IOException) {
            val failedPeerId = _metrics.value.activeExitPeerId
            if (!failedPeerId.isNullOrBlank()) {
                nodeScope.launch(Dispatchers.IO) {
                    try { database.peerDao().updatePeerLatency(failedPeerId, 0L, false) } catch (_: Exception) {}
                }
            }
            val backupCandidates = selectExitFailoverCandidates(latestPeers, failedPeerId)
            for (backup in backupCandidates) {
                val backupHost = extractHostFromMultiaddress(backup.multiaddress) ?: continue
                val backupPort = extractPortFromMultiaddress(backup.multiaddress)
                if (backupPort <= 0) continue

                val keyPair = nodeKeyPair
                val probe = if (keyPair != null) {
                    MeshTunnelProtocol.probeEncryptedHandshake(
                        host = backupHost,
                        port = backupPort,
                        localPeerId = localNodeId,
                        localNodeName = "Kazium-${Build.MODEL.take(16)}",
                        listeningPort = listeningPort,
                        localPubKeyHex = keyPair.publicKeyHex,
                        pinnedBlocks = latestPinnedCount,
                        allowExitRelay = isExitRelayPermittedRightNow(),
                        onBytesMoved = ::recordP2pBytes,
                        localIdentityKeyPair = nodeIdentityKeyPair
                    )
                } else null

                if (probe != null) {
                    val (rtt, caps) = probe
                    if (!caps.supportsExitRelay) continue
                    val idVerified = caps.identityVerified && caps.identityFingerprint.isNotBlank()
                    val tofuEval = MeshTunnelProtocol.resolveAndPinPeerIdentity(
                        context = context,
                        peerId = backup.peerId,
                        incomingVerifiedPubKeyHex = if (idVerified) caps.identityPubKeyHex else null,
                        incomingRawPubKeyHexIfFailed = caps.unverifiedPresentedPubKeyHex
                    )
                    if (tofuEval.identityKeyChanged) continue

                    val promotedPeer = backup.copy(
                        latencyMs = rtt,
                        isOnline = true,
                        isIdentityVerified = tofuEval.isIdentityVerified,
                        identityPubKeyHex = if (tofuEval.isIdentityVerified) caps.identityPubKeyHex else "",
                        identityFingerprint = tofuEval.currentFingerprint.ifBlank { backup.identityFingerprint }
                    )
                    nodeScope.launch(Dispatchers.IO) {
                        try { database.peerDao().insertPeers(listOf(promotedPeer)) } catch (_: Exception) {}
                    }
                    if (connectBrowserToExitPeer(promotedPeer)) {
                        val backupClient = cachedExitHttpClient
                        if (backupClient != null) {
                            try {
                                val retryResp = backupClient.newCall(buildOkHttpRequest()).execute()
                                return toWebResourceResponse(retryResp)
                            } catch (_: Exception) {
                                // Try next backup candidate
                            }
                        }
                    }
                }
            }

            failClosedExitResponse(primaryErr.message ?: "Exit tunnel connection reset")
        } catch (e: Exception) {
            failClosedExitResponse(e.message ?: "Connection reset")
        }
    }

    private fun failClosedExitResponse(reason: String): WebResourceResponse {
        val safeReason = reason
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
        val errHtml = "<html><body style='background:#0B101B;color:#E5EDF7;font-family:sans-serif;padding:24px;'>" +
            "<h3>Kazium Mesh Exit Tunnel Error (Fail-Closed)</h3>" +
            "<p>Request was blocked from leaking to local ISP because the active Exit Peer tunnel failed and no backup Exit Peer was reachable:</p>" +
            "<pre>$safeReason</pre></body></html>"
        return WebResourceResponse(
            "text/html",
            "utf-8",
            502,
            "Mesh Exit Tunnel Error",
            mapOf("Cache-Control" to "no-store"),
            ByteArrayInputStream(errHtml.toByteArray(Charsets.UTF_8))
        )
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
        val gatewayUrl = "https://ipfs.io/ipfs/$cid"

        val entity = ContentEntity(
            cid = cid,
            title = title.ifBlank { "Decentralized Document" },
            content = content,
            contentType = "text/markdown",
            sizeBytes = content.toByteArray(Charsets.UTF_8).size.toLong(),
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
            decentralizedRequestsResolved = _metrics.value.decentralizedRequestsResolved + 1,
            p2pBandwidthSavedBytes = _metrics.value.p2pBandwidthSavedBytes + entity.sizeBytes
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

    fun startDaemon() {
        nodePrefs.edit().putBoolean(KEY_DAEMON_ENABLED, true).apply()
        _metrics.value = _metrics.value.copy(
            isDaemonRunning = true,
            daemonStatusText = "Listening :$listeningPort · KZM2 Encrypted"
        )
        startLocalDaemon()
        nodeScope.launch(Dispatchers.IO) { pingAllPeers() }
        recalculateSwarmMetrics()
    }

    fun stopDaemon() {
        nodePrefs.edit().putBoolean(KEY_DAEMON_ENABLED, false).apply()
        stopLocalDaemon()
        _metrics.value = _metrics.value.copy(
            isDaemonRunning = false,
            currentStreamSpeedKbps = 0.0,
            daemonStatusText = "Stopped"
        )
        recalculateSwarmMetrics()
    }

    fun toggleDaemon() {
        if (_metrics.value.isDaemonRunning) {
            stopDaemon()
        } else {
            startDaemon()
        }
    }

    fun addP2pBandwidth(bytes: Long) {
        if (bytes <= 0L) return
        _metrics.value = _metrics.value.copy(
            p2pBandwidthSavedBytes = _metrics.value.p2pBandwidthSavedBytes + bytes
        )
    }

    fun incrementCrossVerifications() {
        _metrics.value = _metrics.value.copy(
            hybridCrossVerifications = _metrics.value.hybridCrossVerifications + 1
        )
    }
}
