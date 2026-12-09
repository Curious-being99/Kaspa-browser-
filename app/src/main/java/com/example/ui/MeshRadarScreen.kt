package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Cable
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.SensorsOff
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.PeerEntity
import com.example.model.NetworkMetrics
import com.example.network.NsdDiscoveryState
import com.example.ui.components.ComicIconBadgeButton
import com.example.ui.components.ComicStickerBadge
import com.example.ui.components.comicPanelShadow
import com.example.ui.theme.AmberCentral
import com.example.ui.theme.ComicInkOutline
import com.example.ui.theme.ComicInkRim
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldMesh
import com.example.ui.theme.FredokaDisplayFamily
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SpaceGroteskFamily
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceCardBorder
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletBridge
import com.example.viewmodel.AppTab
import com.example.viewmodel.DecentralViewModel

@Composable
fun MeshRadarScreen(viewModel: DecentralViewModel, modifier: Modifier = Modifier) {
    androidx.activity.compose.BackHandler {
        viewModel.setTab(AppTab.BROWSER_GATEWAY)
    }

    val metrics by viewModel.metrics.collectAsState()
    val peers by viewModel.peers.collectAsState()
    val nsdState by viewModel.nsdState.collectAsState()
    val clipboardManager = LocalClipboardManager.current

    var peerFilter by remember { mutableStateOf("ALL") }
    var showConnectDialog by remember { mutableStateOf(false) }
    var pendingExitPeer by remember { mutableStateOf<PeerEntity?>(null) }

    val filteredPeers = remember(peers, peerFilter) {
        when (peerFilter) {
            "LAN" -> peers.filter {
                it.region.contains("NSD", ignoreCase = true) ||
                    it.region.contains("Local Subnet", ignoreCase = true)
            }
            "BLE" -> peers.filter {
                it.region.contains("Bluetooth", ignoreCase = true) ||
                    it.multiaddress.startsWith("/bluetooth/")
            }
            "EXIT" -> peers.filter {
                it.region.contains("Exit Relay", ignoreCase = true) ||
                    it.peerId == metrics.activeExitPeerId
            }
            else -> peers
        }
    }

    if (showConnectDialog) {
        ManualP2PConnectionDialog(
            onDismiss = { showConnectDialog = false },
            onConnect = { host, port ->
                showConnectDialog = false
                viewModel.connectToP2PPeer(host, port)
            }
        )
    }

    pendingExitPeer?.let { targetPeer ->
        ExitPeerPrivacyWarningDialog(
            peerName = targetPeer.name,
            onDismiss = { pendingExitPeer = null },
            onConfirm = {
                val confirmed = targetPeer
                pendingExitPeer = null
                viewModel.usePeerAsInternetExit(confirmed)
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg.copy(alpha = 0.35f))
            .padding(horizontal = 12.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(12.dp))

            // Screen Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    ComicIconBadgeButton(
                        onClick = { viewModel.setTab(AppTab.BROWSER_GATEWAY) },
                        containerColor = SurfaceCard,
                        borderColor = ComicInkRim,
                        sizeDp = 40.dp,
                        cornerRadius = 12.dp,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to Browser",
                            tint = TextPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            metrics.isOnline && metrics.isDaemonRunning -> EmeraldMesh
                                            metrics.isDaemonRunning -> ElectricCyan
                                            else -> AmberCentral
                                        }
                                    )
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Mesh Radar",
                                fontFamily = FredokaDisplayFamily,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = if (metrics.serviceIsolatedActive) {
                                "Foreground Service Active · KZM2 Encrypted"
                            } else {
                                "Background-Priority Engine · KZM2 Encrypted"
                            },
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 10.sp,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ComicIconBadgeButton(
                        onClick = { viewModel.refreshPeerLatencies() },
                        containerColor = SurfaceCard,
                        borderColor = ElectricCyan,
                        sizeDp = 40.dp,
                        cornerRadius = 12.dp,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("refresh_peers_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Probe Peer Reachability",
                            tint = ElectricCyan,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    ComicIconBadgeButton(
                        onClick = { viewModel.toggleDaemon() },
                        containerColor = if (metrics.isDaemonRunning) EmeraldMesh.copy(alpha = 0.16f) else AmberCentral.copy(alpha = 0.16f),
                        borderColor = if (metrics.isDaemonRunning) EmeraldMesh else AmberCentral,
                        sizeDp = 40.dp,
                        cornerRadius = 12.dp,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("toggle_daemon_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PowerSettingsNew,
                            contentDescription = if (metrics.isDaemonRunning) "Stop Mesh Node" else "Start Mesh Node",
                            tint = if (metrics.isDaemonRunning) EmeraldMesh else AmberCentral,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Real Node Status Hero Card
            val localIpLabel = metrics.localIp.ifBlank { "127.0.0.1" }
            val fullLocalMultiaddr = "/ip4/$localIpLabel/tcp/${viewModel.nodeManager.listeningPort}/p2p/${metrics.localNodeId}"
            RealDaemonStatusCard(
                metrics = metrics,
                daemonPort = viewModel.nodeManager.listeningPort,
                onCopyNodeId = {
                    clipboardManager.setText(AnnotatedString(fullLocalMultiaddr))
                    viewModel.setStatusMessage("Copied multiaddress to clipboard")
                }
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Real Internet Connection & Exit Relay Controls
            MeshInternetConnectionCard(
                metrics = metrics,
                onToggleAllowInternetConnections = { viewModel.setAllowInternetConnections(it) },
                onToggleAllowExitRelay = { viewModel.setAllowExitRelay(it) },
                onToggleWifiOnly = { viewModel.setWifiOnlyRelay(it) },
                onToggleRemoteExitPeers = { viewModel.setAllowRemoteExitPeers(it) },
                onToggleRelayForwarding = { viewModel.setAllowRelayForwarding(it) },
                onToggleBrowserExit = { viewModel.setUseExitPeerForBrowser(it) },
                onDisconnectExit = { viewModel.disconnectExitPeer() }
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Real NsdManager Discovery Service Card (mDNS / DNS-SD P2P Node Discovery)
            NsdDiscoveryCard(
                nsdState = nsdState,
                onScanLocalNetwork = { viewModel.scanLocalNsdNetwork() },
                onManualConnect = { showConnectDialog = true }
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Real Telemetry Metrics Grid (Zero Synthetic Math)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val signedPeersCount = peers.count {
                        it.isOnline &&
                            it.peerId != metrics.localNodeId &&
                            it.isIdentityVerified &&
                            !it.identityKeyChanged &&
                            it.identityFingerprint.isNotBlank()
                    }
                    RealMetricTile(
                        label = "Remote Peers",
                        value = "${metrics.activePeers}",
                        unit = "$signedPeersCount Signed · ${metrics.activePeers} Online",
                        icon = Icons.Default.Hub,
                        color = if (metrics.activePeers > 0) EmeraldMesh else TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    val speedFormatted = if (metrics.currentStreamSpeedKbps >= 1024.0) {
                        "${"%.1f".format(metrics.currentStreamSpeedKbps / 1024.0)} MB/s"
                    } else {
                        "${"%.1f".format(metrics.currentStreamSpeedKbps)} KB/s"
                    }
                    RealMetricTile(
                        label = "Live Throughput",
                        value = speedFormatted,
                        unit = "OS UID + Socket Delta",
                        icon = Icons.Default.Speed,
                        color = ElectricCyan,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val p2pTotal = metrics.p2pRxBytes + metrics.p2pTxBytes
                    RealMetricTile(
                        label = "P2P Traffic",
                        value = formatByteCount(p2pTotal),
                        unit = "RX ${formatByteCount(metrics.p2pRxBytes)} · TX ${formatByteCount(metrics.p2pTxBytes)}",
                        icon = Icons.Default.SwapVert,
                        color = VioletBridge,
                        modifier = Modifier.weight(1f)
                    )
                    RealMetricTile(
                        label = "P2P / Cache Saved",
                        value = formatByteCount(metrics.p2pBandwidthSavedBytes),
                        unit = "Verified Checks: ${metrics.hybridCrossVerifications}",
                        icon = Icons.Default.Security,
                        color = AmberCentral,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Peer Swarm Section Header & Real Filter Chips
            val onlineCount = peers.count { it.isOnline && it.peerId != metrics.localNodeId }
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Discovered & Connected Peers ($onlineCount/${peers.size} Online)",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = peerFilter == "ALL",
                        onClick = { peerFilter = "ALL" },
                        label = { Text("All (${peers.size})", fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SurfaceElevated,
                            selectedLabelColor = TextPrimary
                        )
                    )
                    FilterChip(
                        selected = peerFilter == "LAN",
                        onClick = { peerFilter = "LAN" },
                        label = { Text("LAN (mDNS)", fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SurfaceElevated,
                            selectedLabelColor = EmeraldMesh
                        )
                    )
                    FilterChip(
                        selected = peerFilter == "BLE",
                        onClick = { peerFilter = "BLE" },
                        label = { Text("Bluetooth", fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SurfaceElevated,
                            selectedLabelColor = ElectricCyan
                        )
                    )
                    FilterChip(
                        selected = peerFilter == "EXIT",
                        onClick = { peerFilter = "EXIT" },
                        label = { Text("Exit Nodes", fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SurfaceElevated,
                            selectedLabelColor = VioletBridge
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }

        if (filteredPeers.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = SurfaceDark,
                    border = BorderStroke(1.dp, SurfaceCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.SensorsOff,
                            contentDescription = "No peers discovered",
                            tint = TextMuted,
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = when (peerFilter) {
                                "LAN" -> "No LAN Peers Found"
                                "BLE" -> "No Bluetooth Mesh Peers Found"
                                "EXIT" -> "No Exit Relay Peers Available"
                                else -> "0 Live P2P Peers Connected"
                            },
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = TextPrimary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = when (peerFilter) {
                                "EXIT" -> "Connect to another Kazium device with 'Share Internet Connection (Exit Relay)' turned on."
                                "BLE" -> "Enable Bluetooth Mesh in the Privacy & Security tab to scan for nearby BLE nodes."
                                else -> "Run a LAN mDNS scan or tap 'Direct Connect' above to link directly with another Kazium node."
                            },
                            fontSize = 11.sp,
                            color = TextSecondary,
                            textAlign = TextAlign.Center,
                            lineHeight = 15.sp
                        )
                    }
                }
            }
        }

        items(filteredPeers, key = { it.peerId }) { peer ->
            val hostPort = remember(peer.multiaddress) { extractIpAndPort(peer.multiaddress) }
            RealPeerItemCard(
                peer = peer,
                isActiveExit = peer.peerId == metrics.activeExitPeerId && metrics.useExitPeerForBrowser,
                onCopyAddress = {
                    clipboardManager.setText(AnnotatedString(peer.multiaddress))
                    viewModel.setStatusMessage("Copied peer multiaddress")
                },
                onPingPeer = {
                    if (hostPort != null) {
                        viewModel.connectToP2PPeer(hostPort.first, hostPort.second)
                    } else {
                        viewModel.refreshPeerLatencies()
                    }
                },
                onSyncPeers = {
                    if (hostPort != null) {
                        viewModel.syncPeersFromRemotePeer(hostPort.first, hostPort.second)
                    }
                },
                onSelectAsExit = {
                    pendingExitPeer = peer
                }
            )
            Spacer(modifier = Modifier.height(8.dp))
        }

        item {
            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

@Composable
fun RealDaemonStatusCard(
    metrics: NetworkMetrics,
    daemonPort: Int,
    onCopyNodeId: () -> Unit
) {
    var expanded by remember { mutableStateOf(true) }
    val isNodeActive = metrics.isDaemonRunning && metrics.isOnline

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 3.dp, bottom = 3.dp)
            .comicPanelShadow(
                cornerRadius = 18.dp,
                offsetX = 3.dp,
                offsetY = 3.dp,
                shadowColor = ComicInkOutline
            )
            .testTag("node_telemetry_card"),
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(
            1.8.dp,
            if (isNodeActive) EmeraldMesh.copy(alpha = 0.75f) else ComicInkRim
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(
                                when {
                                    isNodeActive -> EmeraldMesh.copy(alpha = 0.18f)
                                    metrics.isDaemonRunning -> ElectricCyan.copy(alpha = 0.18f)
                                    else -> AmberCentral.copy(alpha = 0.18f)
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Hub,
                            contentDescription = "Local Node Status",
                            tint = when {
                                isNodeActive -> EmeraldMesh
                                metrics.isDaemonRunning -> ElectricCyan
                                else -> AmberCentral
                            },
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Local Mesh Node",
                                fontFamily = SpaceGroteskFamily,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                fontSize = 15.sp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            ComicStickerBadge(
                                text = when {
                                    isNodeActive -> "ONLINE"
                                    metrics.isDaemonRunning -> "BOUND"
                                    else -> "STOPPED"
                                },
                                accentColor = when {
                                    isNodeActive -> EmeraldMesh
                                    metrics.isDaemonRunning -> ElectricCyan
                                    else -> AmberCentral
                                },
                                textColor = when {
                                    isNodeActive -> EmeraldMesh
                                    metrics.isDaemonRunning -> ElectricCyan
                                    else -> AmberCentral
                                }
                            )
                        }
                        Text(
                            text = metrics.daemonStatusText,
                            fontSize = 11.sp,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = TextSecondary
                )
            }

            if (expanded) {
                Spacer(modifier = Modifier.height(12.dp))

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SurfaceDark,
                    border = BorderStroke(1.dp, SurfaceCardBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Node Multiaddress (${metrics.localIp.ifBlank { "No LAN IP" }})",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = TextSecondary
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = if (metrics.localIp.isNotBlank()) {
                                    "/ip4/${metrics.localIp}/tcp/$daemonPort/p2p/${metrics.localNodeId}"
                                } else {
                                    "p2p/${metrics.localNodeId}"
                                },
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = ElectricCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (metrics.nodeIdentityFingerprint.isNotBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Identity: ${metrics.nodeIdentityFingerprint}",
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    color = EmeraldMesh
                                )
                            }
                            if (metrics.nodeX25519PubKeyHex.isNotBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "X25519: ${metrics.nodeX25519PubKeyHex.take(16)}...",
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = TextMuted
                                )
                            }
                            if (metrics.publicIp.isNotBlank() || metrics.globalIpv6.isNotBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                val wanSummary = buildString {
                                    if (metrics.publicIp.isNotBlank()) {
                                        append("STUN WAN: ${metrics.publicIp}")
                                        if (metrics.publicPort > 0) append(":${metrics.publicPort}")
                                    }
                                    if (metrics.globalIpv6.isNotBlank()) {
                                        if (isNotEmpty()) append(" · ")
                                        append("IPv6: /ip6/${metrics.globalIpv6}/tcp/$daemonPort")
                                    }
                                }
                                Text(
                                    text = wanSummary,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = if (metrics.wanReachable) ElectricCyan else AmberCentral,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        IconButton(
                            onClick = onCopyNodeId,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("copy_node_id_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = "Copy Node Multiaddress",
                                tint = ElectricCyan,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = SurfaceElevated,
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(text = "Interface:", fontSize = 10.sp, color = TextSecondary)
                            Text(
                                text = metrics.activeInterface.substringBefore(" "),
                                fontSize = 10.sp,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = SurfaceElevated,
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(text = "Health:", fontSize = 10.sp, color = TextSecondary)
                            Text(
                                text = "${metrics.meshHealthPercentage}%",
                                fontSize = 10.sp,
                                color = when {
                                    metrics.meshHealthPercentage >= 75 -> EmeraldMesh
                                    metrics.meshHealthPercentage >= 40 -> ElectricCyan
                                    else -> AmberCentral
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "NAT: ${metrics.natType}",
                        fontSize = 11.sp,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "Pinned Blocks: ${metrics.totalPinnedBlocks}",
                        fontSize = 11.sp,
                        color = ElectricCyan,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
fun MeshInternetConnectionCard(
    metrics: NetworkMetrics,
    onToggleAllowExitRelay: (Boolean) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onToggleBrowserExit: (Boolean) -> Unit,
    onDisconnectExit: () -> Unit,
    onToggleAllowInternetConnections: (Boolean) -> Unit = {},
    onToggleRemoteExitPeers: (Boolean) -> Unit = {},
    onToggleRelayForwarding: (Boolean) -> Unit = {}
) {
    var showEnableInternetConnectionsConfirm by remember { mutableStateOf(false) }
    var showEnableExitRelayConfirm by remember { mutableStateOf(false) }
    var showEnableRemoteExitPeersConfirm by remember { mutableStateOf(false) }
    var showEnableBrowserExitConfirm by remember { mutableStateOf(false) }

    if (showEnableInternetConnectionsConfirm) {
        AllowInternetConnectionsWarningDialog(
            onDismiss = { showEnableInternetConnectionsConfirm = false },
            onConfirm = {
                showEnableInternetConnectionsConfirm = false
                onToggleAllowInternetConnections(true)
            }
        )
    }

    if (showEnableExitRelayConfirm) {
        ExitRelayShareWarningDialog(
            onDismiss = { showEnableExitRelayConfirm = false },
            onConfirm = {
                showEnableExitRelayConfirm = false
                onToggleAllowExitRelay(true)
            }
        )
    }

    if (showEnableRemoteExitPeersConfirm) {
        RemoteExitPeersWarningDialog(
            onDismiss = { showEnableRemoteExitPeersConfirm = false },
            onConfirm = {
                showEnableRemoteExitPeersConfirm = false
                onToggleRemoteExitPeers(true)
            }
        )
    }

    if (showEnableBrowserExitConfirm) {
        ExitPeerPrivacyWarningDialog(
            peerName = metrics.activeExitPeerName ?: metrics.activeExitHost ?: "Selected Peer",
            onDismiss = { showEnableBrowserExitConfirm = false },
            onConfirm = {
                showEnableBrowserExitConfirm = false
                onToggleBrowserExit(true)
            }
        )
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 3.dp, bottom = 3.dp)
            .comicPanelShadow(
                cornerRadius = 18.dp,
                offsetX = 3.dp,
                offsetY = 3.dp,
                shadowColor = ComicInkOutline
            )
            .testTag("mesh_internet_connection_card"),
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(
            1.8.dp,
            if (metrics.allowInternetConnections || metrics.allowExitRelay || metrics.useExitPeerForBrowser) {
                EmeraldMesh.copy(alpha = 0.7f)
            } else {
                ComicInkRim
            }
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Router,
                    contentDescription = "Mesh Network Reachability",
                    tint = ElectricCyan,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = if (metrics.allowInternetConnections) {
                            "Internet-Reachable Mesh Sharing"
                        } else {
                            "Nearby Network Internet Sharing"
                        },
                        fontFamily = SpaceGroteskFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = TextPrimary
                    )
                    Text(
                        text = if (metrics.allowInternetConnections) {
                            "Reachable from the internet · Ports 80/443 only"
                        } else {
                            "Works with nearby devices on the same network · Ports 80/443 only"
                        },
                        fontSize = 11.sp,
                        color = if (metrics.allowInternetConnections) ElectricCyan else TextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Option 0: Allow inbound P2P connections from the internet via router UPnP port forwarding
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = SurfaceDark,
                border = BorderStroke(1.dp, SurfaceCardBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Allow connections from the internet",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = if (metrics.allowInternetConnections) {
                                "On · UPnP: ${metrics.upnpStatus}"
                            } else {
                                "Off · Local network discovery only (UPnP closed)"
                            },
                            fontSize = 10.sp,
                            color = if (metrics.allowInternetConnections) ElectricCyan else TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Switch(
                        checked = metrics.allowInternetConnections,
                        onCheckedChange = { enabled ->
                            if (enabled && !metrics.allowInternetConnections) {
                                showEnableInternetConnectionsConfirm = true
                            } else {
                                onToggleAllowInternetConnections(enabled)
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = ObsidianBg,
                            checkedTrackColor = ElectricCyan
                        ),
                        modifier = Modifier.testTag("allow_internet_connections_switch")
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Option 1: Act as an Exit Relay Peer
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = SurfaceDark,
                border = BorderStroke(1.dp, SurfaceCardBorder)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Share Internet Connection (Exit Relay)",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Text(
                                text = if (metrics.allowExitRelay) {
                                    "Active · Ports 80/443 only · ${metrics.activeExitRelayTunnels}/8 tunnel(s) · LAN blocked"
                                } else {
                                    "Off · Only serving same-network discovery & local blocks"
                                },
                                fontSize = 10.sp,
                                color = if (metrics.allowExitRelay) EmeraldMesh else TextSecondary
                            )
                        }
                        Switch(
                            checked = metrics.allowExitRelay,
                            onCheckedChange = { enabled ->
                                if (enabled && !metrics.allowExitRelay) {
                                    showEnableExitRelayConfirm = true
                                } else {
                                    onToggleAllowExitRelay(enabled)
                                }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = ObsidianBg,
                                checkedTrackColor = EmeraldMesh
                            ),
                            modifier = Modifier.testTag("exit_relay_switch")
                        )
                    }

                    if (metrics.allowExitRelay) {
                        Spacer(modifier = Modifier.height(8.dp))
                        HorizontalDivider(color = SurfaceCardBorder)
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Wifi,
                                    contentDescription = null,
                                    tint = if (metrics.wifiOnlyRelay) ElectricCyan else AmberCentral,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Pause relay on metered cellular (Wi-Fi only)",
                                    fontSize = 11.sp,
                                    color = TextSecondary
                                )
                            }
                            Switch(
                                checked = metrics.wifiOnlyRelay,
                                onCheckedChange = onToggleWifiOnly,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = ObsidianBg,
                                    checkedTrackColor = ElectricCyan
                                ),
                                modifier = Modifier.testTag("wifi_only_relay_switch")
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        HorizontalDivider(color = SurfaceCardBorder)
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Allow internet peers to use exit relay",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                                Text(
                                    text = if (metrics.allowRemoteExitPeers) {
                                        "Internet peers allowed · External IPs can tunnel web traffic"
                                    } else {
                                        "Off · Same local network peers only"
                                    },
                                    fontSize = 10.sp,
                                    color = if (metrics.allowRemoteExitPeers) AmberCentral else TextSecondary
                                )
                            }
                            Switch(
                                checked = metrics.allowRemoteExitPeers,
                                onCheckedChange = { enabled ->
                                    if (enabled && !metrics.allowRemoteExitPeers) {
                                        showEnableRemoteExitPeersConfirm = true
                                    } else {
                                        onToggleRemoteExitPeers(enabled)
                                    }
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = ObsidianBg,
                                    checkedTrackColor = AmberCentral
                                ),
                                modifier = Modifier.testTag("remote_exit_peers_switch")
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Option 1B: Relay traffic for other Kazium nodes (Multi-hop P2P mesh relay)
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = SurfaceDark,
                border = BorderStroke(1.dp, SurfaceCardBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Relay traffic for other Kazium nodes",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = if (metrics.allowRelayForwarding) {
                                "On · Forwarding encrypted mesh traffic between verified Kazium peers"
                            } else {
                                "Off · Node does not relay third-party peer traffic"
                            },
                            fontSize = 10.sp,
                            color = if (metrics.allowRelayForwarding) EmeraldMesh else TextSecondary
                        )
                    }
                    Switch(
                        checked = metrics.allowRelayForwarding,
                        onCheckedChange = onToggleRelayForwarding,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = ObsidianBg,
                            checkedTrackColor = EmeraldMesh
                        ),
                        modifier = Modifier.testTag("relay_traffic_switch")
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Option 2: Route Browser through an Exit Peer
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = SurfaceDark,
                border = BorderStroke(1.dp, SurfaceCardBorder)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Browser Exit Peer Tunnel",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Text(
                                text = if (!metrics.activeExitHost.isNullOrBlank()) {
                                    "Target: ${metrics.activeExitPeerName ?: metrics.activeExitHost} (${metrics.activeExitHost}:${metrics.activeExitPort})"
                                } else {
                                    "No Exit Peer selected · Choose 'Use Exit' on a same-network peer below"
                                },
                                fontSize = 10.sp,
                                color = if (metrics.useExitPeerForBrowser) ElectricCyan else TextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (!metrics.activeExitHost.isNullOrBlank()) {
                            Switch(
                                checked = metrics.useExitPeerForBrowser,
                                onCheckedChange = { enabled ->
                                    if (enabled && !metrics.useExitPeerForBrowser) {
                                        showEnableBrowserExitConfirm = true
                                    } else {
                                        onToggleBrowserExit(enabled)
                                    }
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = ObsidianBg,
                                    checkedTrackColor = ElectricCyan
                                ),
                                modifier = Modifier.testTag("browser_exit_tunnel_switch")
                            )
                        }
                    }

                    if (!metrics.activeExitHost.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onDisconnectExit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("disconnect_exit_peer_button"),
                            border = BorderStroke(1.dp, AmberCentral.copy(alpha = 0.5f)),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "Disconnect Exit Peer (Restore Direct Browsing)",
                                fontSize = 11.sp,
                                color = AmberCentral,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ExitRelayShareWarningDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Turn On Exit Sharing?",
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Other people's internet traffic will go out through your connection and data plan.",
                    fontSize = 13.sp,
                    color = TextPrimary
                )
                Text(
                    text = "Only web ports 80 and 443 to public internet addresses are allowed. Local subnet and private IP ranges remain blocked.",
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldMesh),
                modifier = Modifier.testTag("confirm_exit_relay_dialog_button")
            ) {
                Text("Turn On Sharing", color = ObsidianBg, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("cancel_exit_relay_dialog_button")
            ) {
                Text("Cancel", color = TextMuted)
            }
        },
        containerColor = SurfaceDark,
        shape = RoundedCornerShape(24.dp)
    )
}

@Composable
fun AllowInternetConnectionsWarningDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Allow Internet Connections?",
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "This opens a port on your router so anyone on the internet can reach this device.",
                    fontSize = 13.sp,
                    color = TextPrimary
                )
                Text(
                    text = "When this setting is turned off or the mesh node stops, the UPnP router mapping is deleted automatically.",
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan),
                modifier = Modifier.testTag("confirm_internet_connections_dialog_button")
            ) {
                Text("Allow", color = ObsidianBg, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("cancel_internet_connections_dialog_button")
            ) {
                Text("Cancel", color = TextMuted)
            }
        },
        containerColor = SurfaceDark,
        shape = RoundedCornerShape(24.dp)
    )
}

@Composable
fun RemoteExitPeersWarningDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Allow Internet Exit Peers?",
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Peers outside your local Wi-Fi or LAN will be able to tunnel web traffic through your internet connection and public IP address.",
                    fontSize = 13.sp,
                    color = TextPrimary
                )
                Text(
                    text = "Keep this off if you only want nearby devices on the same local network to use your exit relay.",
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = AmberCentral),
                modifier = Modifier.testTag("confirm_remote_exit_peers_dialog_button")
            ) {
                Text("Allow Internet Peers", color = ObsidianBg, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("cancel_remote_exit_peers_dialog_button")
            ) {
                Text("Cancel", color = TextMuted)
            }
        },
        containerColor = SurfaceDark,
        shape = RoundedCornerShape(24.dp)
    )
}

@Composable
fun ExitPeerPrivacyWarningDialog(
    peerName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Route Browser Through Peer?",
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "This peer can see which sites you visit.",
                    fontSize = 13.sp,
                    color = TextPrimary
                )
                Text(
                    text = "Selected exit node: $peerName",
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan),
                modifier = Modifier.testTag("confirm_browser_exit_dialog_button")
            ) {
                Text("Continue", color = ObsidianBg, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("cancel_browser_exit_dialog_button")
            ) {
                Text("Cancel", color = TextMuted)
            }
        },
        containerColor = SurfaceDark,
        shape = RoundedCornerShape(24.dp)
    )
}

@Composable
fun RealMetricTile(
    label: String,
    value: String,
    unit: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .padding(end = 2.dp, bottom = 2.dp)
            .comicPanelShadow(
                cornerRadius = 14.dp,
                offsetX = 2.dp,
                offsetY = 2.dp,
                shadowColor = ComicInkOutline
            ),
        shape = RoundedCornerShape(14.dp),
        color = SurfaceCard,
        border = BorderStroke(1.6.dp, ComicInkRim)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = label,
                    fontFamily = SpaceGroteskFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextSecondary
                )
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(color.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = color,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = value,
                fontFamily = FredokaDisplayFamily,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = unit,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun RealPeerItemCard(
    peer: PeerEntity,
    isActiveExit: Boolean,
    onCopyAddress: () -> Unit,
    onPingPeer: () -> Unit = {},
    onSyncPeers: () -> Unit = {},
    onSelectAsExit: () -> Unit = {}
) {
    val isNsdPeer = peer.region.contains("NSD", ignoreCase = true) || peer.region.contains("Local Subnet", ignoreCase = true)
    val isBlePeer = peer.region.contains("Bluetooth", ignoreCase = true) || peer.multiaddress.startsWith("/bluetooth/")
    val isExitCapable = peer.region.contains("Exit Relay", ignoreCase = true)
    val canDirectDial = !isBlePeer && extractIpAndPort(peer.multiaddress) != null

    val alertRed = Color(0xFFEF4444)
    val isSignedIdentity = peer.isIdentityVerified && !peer.identityKeyChanged && peer.identityFingerprint.isNotBlank()

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 3.dp, bottom = 3.dp)
            .comicPanelShadow(
                cornerRadius = 16.dp,
                offsetX = 3.dp,
                offsetY = 3.dp,
                shadowColor = ComicInkOutline
            )
            .testTag("peer_card_${peer.peerId}"),
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            1.75.dp,
            when {
                peer.identityKeyChanged -> alertRed.copy(alpha = 0.8f)
                isActiveExit -> ElectricCyan.copy(alpha = 0.8f)
                else -> ComicInkRim
            }
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    peer.identityKeyChanged -> alertRed.copy(alpha = 0.2f)
                                    isActiveExit -> ElectricCyan.copy(alpha = 0.2f)
                                    isExitCapable -> VioletBridge.copy(alpha = 0.15f)
                                    isBlePeer -> ElectricCyan.copy(alpha = 0.15f)
                                    isNsdPeer -> EmeraldMesh.copy(alpha = 0.15f)
                                    else -> SurfaceElevated
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when {
                                peer.identityKeyChanged -> Icons.Default.Warning
                                isExitCapable || isActiveExit -> Icons.Default.Public
                                isBlePeer -> Icons.Default.Bluetooth
                                isNsdPeer -> Icons.Default.Sensors
                                else -> Icons.Default.Hub
                            },
                            contentDescription = "Peer Type",
                            tint = when {
                                peer.identityKeyChanged -> alertRed
                                isActiveExit -> ElectricCyan
                                isExitCapable -> VioletBridge
                                isBlePeer -> ElectricCyan
                                isNsdPeer -> EmeraldMesh
                                else -> TextPrimary
                            },
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = peer.name,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = when {
                                    isSignedIdentity -> EmeraldMesh.copy(alpha = 0.2f)
                                    peer.identityKeyChanged -> alertRed.copy(alpha = 0.2f)
                                    else -> AmberCentral.copy(alpha = 0.2f)
                                }
                            ) {
                                Text(
                                    text = if (isSignedIdentity) "Signed" else "Unverified",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = when {
                                        isSignedIdentity -> EmeraldMesh
                                        peer.identityKeyChanged -> alertRed
                                        else -> AmberCentral
                                    },
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                            if (isExitCapable) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = VioletBridge.copy(alpha = 0.2f)
                                ) {
                                    Text(
                                        text = "EXIT",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = VioletBridge,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                            } else if (isBlePeer) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = ElectricCyan.copy(alpha = 0.2f)
                                ) {
                                    Text(
                                        text = "BLE",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = ElectricCyan,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                            } else if (isNsdPeer) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = EmeraldMesh.copy(alpha = 0.2f)
                                ) {
                                    Text(
                                        text = "mDNS",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = EmeraldMesh,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(2.dp))

                        Text(
                            text = peer.multiaddress,
                            fontSize = 11.sp,
                            color = TextSecondary,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { onCopyAddress() }
                        )

                        if (isSignedIdentity) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Key: ${peer.identityFingerprint}",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = EmeraldMesh,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Pinned Blocks: ${peer.blocksShared} · ${peer.region}",
                            fontSize = 10.sp,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Column(horizontalAlignment = Alignment.End) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (peer.isOnline) EmeraldMesh else AmberCentral)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = when {
                                !peer.isOnline -> "--"
                                peer.latencyMs > 0L -> "${peer.latencyMs}ms"
                                else -> "Live"
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (peer.isOnline) TextPrimary else TextMuted
                        )
                    }
                    Text(
                        text = if (peer.isOnline) "Connected" else "Unreachable",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (peer.isOnline) EmeraldMesh else AmberCentral
                    )
                }
            }

            if (peer.identityKeyChanged) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = alertRed.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, alertRed.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("peer_key_change_warning_${peer.peerId}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = "Peer key changed warning",
                            tint = alertRed,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Warning: Peer identity key changed",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = alertRed
                            )
                            Text(
                                text = buildString {
                                    append("First seen: ")
                                    append(peer.pinnedIdentityFingerprint.ifBlank { "Recorded key" })
                                    if (peer.identityFingerprint.isNotBlank()) {
                                        append(" · New: ")
                                        append(peer.identityFingerprint)
                                    }
                                    append(" · Marked Unverified.")
                                },
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }

            if (canDirectDial) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onPingPeer,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize(),
                        border = BorderStroke(1.dp, SurfaceCardBorder),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Handshake Peer",
                            tint = EmeraldMesh,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Handshake", fontSize = 11.sp, color = TextPrimary)
                    }

                    OutlinedButton(
                        onClick = onSyncPeers,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize(),
                        border = BorderStroke(1.dp, SurfaceCardBorder),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Sync,
                            contentDescription = "Sync Peers via Gossip",
                            tint = ElectricCyan,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Sync Peers", fontSize = 11.sp, color = TextPrimary)
                    }

                    Button(
                        onClick = onSelectAsExit,
                        enabled = !isActiveExit,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isActiveExit) ElectricCyan.copy(alpha = 0.25f) else VioletBridge.copy(alpha = 0.25f)
                        ),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = if (isActiveExit) "Active Exit" else "Use Exit",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isActiveExit) ElectricCyan else TextPrimary,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun NsdDiscoveryCard(
    nsdState: NsdDiscoveryState,
    onScanLocalNetwork: () -> Unit,
    onManualConnect: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 3.dp, bottom = 3.dp)
            .comicPanelShadow(
                cornerRadius = 18.dp,
                offsetX = 3.dp,
                offsetY = 3.dp,
                shadowColor = ComicInkOutline
            )
            .testTag("nsd_discovery_card"),
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.8.dp, ComicInkRim)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(EmeraldMesh.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (nsdState.isBroadcasting) Icons.Default.Sensors else Icons.Default.SensorsOff,
                            contentDescription = "mDNS Status",
                            tint = if (nsdState.isBroadcasting) EmeraldMesh else AmberCentral,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "mDNS / NSD Local Discovery",
                            fontFamily = SpaceGroteskFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = TextPrimary
                        )
                        Text(
                            text = "Zero-Config LAN Peer Discovery (${nsdState.activeLocalNodesCount} Found)",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = TextSecondary
                )
            }

            if (expanded) {
                Spacer(modifier = Modifier.height(12.dp))

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SurfaceDark,
                    border = BorderStroke(1.dp, SurfaceCardBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(text = "Service Type:", fontSize = 11.sp, color = TextSecondary, fontWeight = FontWeight.Medium)
                            Text(
                                text = nsdState.serviceType,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = ElectricCyan
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(text = "Registered As:", fontSize = 11.sp, color = TextSecondary, fontWeight = FontWeight.Medium)
                            Text(
                                text = nsdState.registeredServiceName ?: "Not Broadcasting",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(text = "Status Feed:", fontSize = 11.sp, color = TextSecondary, fontWeight = FontWeight.Medium)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = nsdState.lastDiscoveryEvent,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Medium,
                                color = if (nsdState.isScanning) ElectricCyan else TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onScanLocalNetwork,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("scan_local_nsd_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = SurfaceElevated),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, SurfaceCardBorder)
                    ) {
                        if (nsdState.isScanning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                color = ElectricCyan,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = "Scanning...", color = ElectricCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(
                                imageVector = Icons.Default.Sensors,
                                contentDescription = null,
                                tint = ElectricCyan,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = "Scan LAN (NSD)", color = ElectricCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Button(
                        onClick = onManualConnect,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("manual_p2p_connect_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = SurfaceElevated),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, SurfaceCardBorder)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Cable,
                            contentDescription = null,
                            tint = EmeraldMesh,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = "Direct Connect", color = EmeraldMesh, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun ManualP2PConnectionDialog(
    onDismiss: () -> Unit,
    onConnect: (String, Int) -> Unit
) {
    var host by remember { mutableStateOf("") }
    var portText by remember { mutableStateOf("8080") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Direct P2P Node Connection",
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
        },
        text = {
            Column {
                Text(
                    text = "Initiate an encrypted X25519 + ChaCha20-Poly1305 handshake with another Kazium node on LAN or WAN.",
                    fontSize = 12.sp,
                    color = TextSecondary
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("Peer IP / Hostname") },
                    placeholder = { Text("Enter peer hostname") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ElectricCyan,
                        unfocusedBorderColor = SurfaceCardBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("manual_host_input")
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it },
                    label = { Text("Peer Port") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ElectricCyan,
                        unfocusedBorderColor = SurfaceCardBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("manual_port_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val port = portText.toIntOrNull() ?: 8080
                    if (host.isNotBlank()) {
                        onConnect(host.trim(), port)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldMesh),
                modifier = Modifier.testTag("confirm_manual_connect_button")
            ) {
                Text("Connect", color = ObsidianBg, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextMuted)
            }
        },
        containerColor = SurfaceDark,
        shape = RoundedCornerShape(24.dp)
    )
}

private fun extractIpAndPort(multiaddr: String): Pair<String, Int>? {
    if (multiaddr.startsWith("/bluetooth/")) return null
    val parts = multiaddr.split("/")
    val hostIdx = parts.indexOfFirst { it == "ip4" || it == "dns4" || it == "dns" || it == "ip6" }
    val portIdx = parts.indexOfFirst { it == "tcp" || it == "udp" }
    if (hostIdx == -1 || hostIdx + 1 >= parts.size) return null
    val host = parts[hostIdx + 1].trim()
    if (host.isBlank()) return null
    val port = if (portIdx != -1 && portIdx + 1 < parts.size) {
        parts[portIdx + 1].toIntOrNull() ?: 8080
    } else 8080
    return Pair(host, port)
}

private fun formatByteCount(bytes: Long): String {
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${"%.1f".format(bytes / 1024.0)} KB"
        bytes < 1024L * 1024L * 1024L -> "${"%.2f".format(bytes / (1024.0 * 1024.0))} MB"
        else -> "${"%.2f".format(bytes / (1024.0 * 1024.0 * 1024.0))} GB"
    }
}
