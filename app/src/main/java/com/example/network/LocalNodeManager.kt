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
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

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
    private var latestIsWifi: Boolean = false
    private var daemonSocketBound: Boolean = false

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
            allowRemoteExitPeers = initialAllowRemoteExitPeers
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

    private fun recalculateSwarmMetrics() {
        val current = _metrics.value
        val online = latestNetworkConnected && daemonSocketBound && current.isDaemonRunning
        val onlineRemotePeers = latestPeers.filter { it.isOnline && it.peerId != localNodeId }
        val activeRemoteCount = onlineRemotePeers.size

        val health = if (!current.isDaemonRunning || !daemonSocketBound) {
            0
        } else {
            var score = 25 // Bound listening socket
            if (latestNetworkConnected) score += 25 // Active interface up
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
                // Fall back to direct TCP probe without mutating pinned TOFU warning if offline
                val start = System.currentTimeMillis()
                var isOnline = false
                var latency = 0L
                try {
                    Socket().use { s ->
                        s.connect(java.net.InetSocketAddress(host, port), 3500)
                        latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                        isOnline = true
                    }
                } catch (_: Exception) {
                    isOnline = false
                    latency = 0L
                }
                database.peerDao().insertPeers(
                    listOf(
                        peer.copy(
                            latencyMs = latency,
                            isOnline = isOnline,
                            isIdentityVerified = false,
                            identityFingerprint = "",
                            identityPubKeyHex = ""
                        )
                    )
                )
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
                    allowRemoteInternetExit = { _metrics.value.allowRemoteExitPeers }
                )
                return@withContext
            }

            bufferedIn.reset()
            val reader = BufferedReader(InputStreamReader(bufferedIn))
            val writer = OutputStreamWriter(client.getOutputStream())
            val requestLine = reader.readLine() ?: ""
            if (requestLine.isNotEmpty()) {
                recordP2pBytes(requestLine.toByteArray(Charsets.UTF_8).size.toLong(), 0L)
            }

            val remoteHost = client.inetAddress?.hostAddress ?: return@withContext

            if (requestLine.startsWith("{") && requestLine.contains("P2P_HANDSHAKE")) {
                try {
                    val reqJson = JSONObject(requestLine)
                    val incomingPeerId = reqJson.optString("fromPeerId", "")
                        .take(64)
                        .filter { it.isLetterOrDigit() || it == '-' || it == '_' }
                    if (incomingPeerId.isNotBlank() && incomingPeerId != localNodeId) {
                        val incomingNodeName = reqJson.optString("fromNodeName", "Kazium Peer ($remoteHost)").take(48)
                        val incomingPort = reqJson.optInt("listeningPort", client.port).coerceIn(1, 65535)
                        val incomingBlocks = reqJson.optInt("blocks", 0).coerceAtLeast(0)
                        val incomingExit = reqJson.optBoolean("supportsExitRelay", false)

                        val formattedAddr = if (remoteHost.contains(":")) "/ip6/$remoteHost/tcp/$incomingPort" else "/ip4/$remoteHost/tcp/$incomingPort"
                        val peerEntity = PeerEntity(
                            peerId = incomingPeerId,
                            name = incomingNodeName,
                            multiaddress = formattedAddr,
                            latencyMs = 1L,
                            isOnline = true,
                            blocksShared = incomingBlocks,
                            region = if (incomingExit) "Exit Relay · Local Subnet (NSD)" else "Local Subnet (NSD / mDNS)",
                            isBootstrap = false,
                            isIdentityVerified = false,
                            identityFingerprint = "",
                            identityPubKeyHex = ""
                        )
                        database.peerDao().insertPeers(listOf(peerEntity))
                    }

                    val respJson = JSONObject().apply {
                        put("status", "OK")
                        put("peerId", localNodeId)
                        put("nodeName", "Kazium-${Build.MODEL.take(16)}")
                        put("blocks", latestPinnedCount)
                        put("supportsExitRelay", isExitRelayPermittedRightNow())
                        put("x25519PubKey", nodeKeyPair?.publicKeyHex ?: "")
                        put("protocol", MeshTunnelProtocol.PROTOCOL_VERSION)
                        put("timestamp", System.currentTimeMillis())
                    }
                    val respText = respJson.toString() + "\n"
                    writer.write(respText)
                    writer.flush()
                    recordP2pBytes(0L, respText.toByteArray(Charsets.UTF_8).size.toLong())
                } catch (_: Exception) {
                    val err = "{\"status\":\"ERR\"}\n"
                    writer.write(err)
                    writer.flush()
                    recordP2pBytes(0L, err.toByteArray(Charsets.UTF_8).size.toLong())
                }
            } else if (requestLine.startsWith("GET /ipfs/") || requestLine.startsWith("GET /block/")) {
                val path = requestLine.split(" ").getOrNull(1) ?: ""
                val rawCid = path.substringAfterLast("/").substringBefore("?").substringBefore("#")
                val cid = rawCid.filter { it.isLetterOrDigit() }
                val entity = if (cid.isNotEmpty()) database.contentDao().getContentByCid(cid) else null

                if (entity != null) {
                    val body = entity.content
                    val bodyBytes = body.toByteArray(Charsets.UTF_8)
                    val contentTypeHeader = if (entity.contentType.contains("html")) "text/html; charset=utf-8" else "${entity.contentType}; charset=utf-8"
                    val headers = "HTTP/1.1 200 OK\r\n" +
                        "Content-Type: $contentTypeHeader\r\n" +
                        "Content-Length: ${bodyBytes.size}\r\n" +
                        "X-Kazium-Peer: $localNodeId\r\n" +
                        "X-Content-CID: ${entity.cid}\r\n" +
                        "X-Content-SHA256: ${entity.sha256Hash}\r\n" +
                        "Connection: close\r\n\r\n"
                    val fullResp = headers + body
                    writer.write(fullResp)
                    writer.flush()

                    val totalBytes = fullResp.toByteArray(Charsets.UTF_8).size.toLong()
                    recordP2pBytes(0L, totalBytes)
                    addP2pBandwidth(bodyBytes.size.toLong())
                    incrementCrossVerifications()
                } else {
                    val notFound = "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                    writer.write(notFound)
                    writer.flush()
                    recordP2pBytes(0L, notFound.toByteArray(Charsets.UTF_8).size.toLong())
                }
            } else {
                val infoJson = JSONObject().apply {
                    put("node", "kazium-mesh")
                    put("peerId", localNodeId)
                    put("port", listeningPort)
                    put("protocol", MeshTunnelProtocol.PROTOCOL_VERSION)
                    put("exitRelay", isExitRelayPermittedRightNow())
                }.toString()
                val httpResponse = "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: application/json\r\n" +
                    "Content-Length: ${infoJson.toByteArray(Charsets.UTF_8).size}\r\n" +
                    "Connection: close\r\n\r\n" +
                    infoJson
                writer.write(httpResponse)
                writer.flush()
                recordP2pBytes(0L, httpResponse.toByteArray(Charsets.UTF_8).size.toLong())
            }
        } catch (_: Exception) {
        } finally {
            try { client.close() } catch (_: Exception) {}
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
            }
        }
        return res
    }

    /**
     * Queries a connected peer for other live peers in its swarm (P2P gossip) and
     * verifies each candidate with a real encrypted handshake.
     */
    suspend fun syncPeersFromRemote(host: String, port: Int): Int = withContext(Dispatchers.IO) {
        val gossiped = MeshTunnelProtocol.fetchPeersOverEncryptedSession(
            host = host,
            port = port,
            onBytesMoved = ::recordP2pBytes
        )
        var added = 0
        for (item in gossiped) {
            val peerHost = item.optString("host", "").trim()
            val peerPort = item.optInt("port", 8080)
            val peerId = item.optString("peerId", "")
            val peerName = item.optString("name", "")
            if (peerHost.isBlank() || peerId == localNodeId) continue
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

    /**
     * Selects a remote Kazium Exit Peer for browser internet tunneling and enables
     * fail-closed WebView Exit Routing. Returns true if the peer has valid host/port.
     */
    fun connectBrowserToExitPeer(peer: PeerEntity): Boolean {
        val host = extractHostFromMultiaddress(peer.multiaddress) ?: return false
        val port = extractPortFromMultiaddress(peer.multiaddress)
        if (port <= 0) return false
        val key = "$host:$port"
        synchronized(this) {
            if (cachedExitTargetKey != key) {
                cachedExitHttpClient = MeshTunnelProtocol.createExitRoutedHttpClient(
                    exitHost = host,
                    exitPort = port,
                    onBytesMoved = ::recordP2pBytes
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
     * Fail-closed: if the exit tunnel drops, returns 502 instead of silently bypassing to local ISP.
     */
    fun executeExitProxiedRequest(request: WebResourceRequest): WebResourceResponse? {
        val client = cachedExitHttpClient ?: return null
        val url = request.url?.toString() ?: return null
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return null
        }

        return try {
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

            val response = client.newCall(reqBuilder.build()).execute()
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

            WebResourceResponse(
                mimeType,
                charset,
                response.code,
                response.message.ifBlank { "OK" },
                responseHeaders,
                body?.byteStream() ?: ByteArrayInputStream(ByteArray(0))
            )
        } catch (e: Exception) {
            val errHtml = "<html><body style='background:#0B101B;color:#E5EDF7;font-family:sans-serif;padding:24px;'>" +
                "<h3>Kazium Mesh Exit Tunnel Error (Fail-Closed)</h3>" +
                "<p>Request was blocked from leaking to local ISP because the active Exit Peer tunnel failed:</p>" +
                "<pre>${e.message ?: "Connection reset"}</pre></body></html>"
            WebResourceResponse(
                "text/html",
                "utf-8",
                502,
                "Mesh Exit Tunnel Error",
                mapOf("Cache-Control" to "no-store"),
                ByteArrayInputStream(errHtml.toByteArray(Charsets.UTF_8))
            )
        }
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
