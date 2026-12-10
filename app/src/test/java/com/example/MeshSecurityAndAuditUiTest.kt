package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.data.PeerEntity
import com.example.model.NetworkMetrics
import com.example.ui.MeshInternetConnectionCard
import com.example.ui.RealPeerItemCard
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.DecentralViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MeshSecurityAndAuditUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun meshExitControlsRequireUserDisclosureDialogsAndUpdateInternetLabel() {
        var internetToggled = false
        var exitShareToggled = false
        var remoteExitToggled = false
        var browserExitToggled = false
        val baseMetrics = NetworkMetrics(
            localNodeId = "12D3KooWLocal",
            activePeers = 1,
            totalPinnedBlocks = 0,
            p2pBandwidthSavedBytes = 0L,
            centralRequestsResolved = 0,
            decentralizedRequestsResolved = 0,
            hybridCrossVerifications = 0,
            meshHealthPercentage = 50,
            isDaemonRunning = true,
            allowInternetConnections = false,
            allowExitRelay = false,
            allowRemoteExitPeers = false,
            useExitPeerForBrowser = false,
            activeExitPeerId = "12D3KooWExit",
            activeExitPeerName = "SameLanPeer",
            activeExitHost = "192.168.1.25",
            activeExitPort = 8080
        )

        var currentMetrics by mutableStateOf(baseMetrics)

        composeRule.setContent {
            MyApplicationTheme {
                MeshInternetConnectionCard(
                    metrics = currentMetrics,
                    onToggleAllowInternetConnections = { if (it) internetToggled = true },
                    onToggleAllowExitRelay = { if (it) exitShareToggled = true },
                    onToggleWifiOnly = {},
                    onToggleRemoteExitPeers = { if (it) remoteExitToggled = true },
                    onToggleBrowserExit = { if (it) browserExitToggled = true },
                    onDisconnectExit = {}
                )
            }
        }

        // Same-network label when internet connections is off
        composeRule.onNodeWithText("Works with nearby devices on the same network", substring = true).assertIsDisplayed()

        // Tapping Allow connections from the internet opens exact UPnP warning dialog BEFORE enabling
        composeRule.onNodeWithTag("allow_internet_connections_switch").performClick()
        assertFalse("Internet connections must not turn on before user accepts warning", internetToggled)
        composeRule.onNodeWithText("This opens a port on your router so anyone on the internet can reach this device.").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_internet_connections_dialog_button").performClick()
        assertTrue("Internet connections must turn on after user confirms dialog", internetToggled)

        // Tapping exit relay switch opens disclosure dialog BEFORE turning on
        composeRule.onNodeWithText("Share Internet Connection (Exit Relay)").assertIsDisplayed()
        composeRule.onNodeWithTag("exit_relay_switch").performClick()
        assertFalse("Exit relay must not turn on before user accepts warning", exitShareToggled)
        composeRule.onNodeWithText("Other people's internet traffic will go out through your connection and data plan.").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_exit_relay_dialog_button").performClick()
        assertTrue("Exit relay must turn on after user confirms dialog", exitShareToggled)

        // Tapping browser exit tunnel switch opens privacy warning BEFORE routing traffic
        composeRule.onNodeWithTag("browser_exit_tunnel_switch").performClick()
        assertFalse("Browser exit routing must not turn on before user accepts warning", browserExitToggled)
        composeRule.onNodeWithText("This peer can see which sites you visit.").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_browser_exit_dialog_button").performClick()
        assertTrue("Browser exit routing must turn on after user confirms dialog", browserExitToggled)

        // Now update state to internet-reachable mode with exit relay active
        currentMetrics = baseMetrics.copy(
            allowInternetConnections = true,
            allowExitRelay = true,
            allowRemoteExitPeers = false
        )

        // Reachable-from-internet label when on
        composeRule.onNodeWithText("Reachable from the internet", substring = true).assertIsDisplayed()

        // Tapping remote exit peers switch opens separate internet-peers warning BEFORE enabling
        composeRule.onNodeWithTag("remote_exit_peers_switch").performClick()
        assertFalse("Remote internet exit peers must not turn on before user accepts warning", remoteExitToggled)
        composeRule.onNodeWithText("Allow Internet Exit Peers?").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_remote_exit_peers_dialog_button").performClick()
        assertTrue("Remote internet exit peers must turn on after user confirms dialog", remoteExitToggled)
    }

    @Test
    fun peerCardShowsSignedBadgeAndTofuKeyChangeWarning() {
        val unverifiedPeer = PeerEntity(
            peerId = "12D3KooWUnverified1",
            name = "UnsignedPeer",
            multiaddress = "/ip4/192.168.1.30/tcp/8080",
            latencyMs = 15L,
            isOnline = true,
            blocksShared = 2,
            region = "Local Subnet (NSD / mDNS)",
            isBootstrap = false,
            isIdentityVerified = false,
            identityFingerprint = "",
            identityPubKeyHex = ""
        )
        val signedPeer = PeerEntity(
            peerId = "12D3KooWSigned1",
            name = "SignedPeer",
            multiaddress = "/ip4/192.168.1.31/tcp/8080",
            latencyMs = 9L,
            isOnline = true,
            blocksShared = 5,
            region = "Encrypted Peer · KZM2",
            isBootstrap = false,
            isIdentityVerified = true,
            identityFingerprint = "SHA256:A1B2:C3D4:E5F6:0123",
            identityPubKeyHex = "ab".repeat(32),
            identityKeyChanged = false,
            pinnedIdentityFingerprint = "SHA256:A1B2:C3D4:E5F6:0123"
        )
        val keyChangedPeer = PeerEntity(
            peerId = "12D3KooWKeyChanged1",
            name = "SwappedKeyPeer",
            multiaddress = "/ip4/192.168.1.32/tcp/8080",
            latencyMs = 11L,
            isOnline = true,
            blocksShared = 1,
            region = "Encrypted Peer · KZM2",
            isBootstrap = false,
            isIdentityVerified = false,
            identityFingerprint = "SHA256:9999:8888:7777:6666",
            identityPubKeyHex = "",
            identityKeyChanged = true,
            pinnedIdentityFingerprint = "SHA256:1111:2222:3333:4444"
        )

        composeRule.setContent {
            MyApplicationTheme {
                Column {
                    RealPeerItemCard(peer = unverifiedPeer, isActiveExit = false, onCopyAddress = {})
                    RealPeerItemCard(peer = signedPeer, isActiveExit = false, onCopyAddress = {})
                    RealPeerItemCard(peer = keyChangedPeer, isActiveExit = false, onCopyAddress = {})
                }
            }
        }

        composeRule.onNodeWithText("Signed").assertExists()
        composeRule.onAllNodesWithText("Unverified").assertCountEquals(2)
        composeRule.onNodeWithText("Key: SHA256:A1B2:C3D4:E5F6:0123").assertExists()
        composeRule.onNodeWithTag("peer_key_change_warning_12D3KooWKeyChanged1").assertExists()
        composeRule.onNodeWithText("Warning: Peer identity key changed").assertExists()
    }

    @Test
    fun normalHttpLoadIsNeverMarkedTamperProofInTrafficAuditOrVerifyIntegrity() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val vm = DecentralViewModel(app, androidx.lifecycle.SavedStateHandle())
        vm.clearAuditLogs().join()

        vm.resolveUrl("https://example.com")
        val auditDao = com.example.data.AppDatabase.getDatabase(app).trafficAuditDao()
        val httpAudit = withTimeout(10_000) {
            auditDao.getRecentAudits().first { entries ->
                entries.any { it.url == "https://example.com" }
            }.first { it.url == "https://example.com" }
        }
        assertFalse("Normal HTTP/HTTPS loads must NOT be marked isTamperProof = true", httpAudit.isTamperProof)
        assertFalse(
            "Normal HTTP/HTTPS loads must NOT contain VERIFIED_TAMPER_PROOF",
            httpAudit.verificationSummary.contains("VERIFIED_TAMPER_PROOF", ignoreCase = true)
        )

        val beforeCrossChecks = vm.metrics.value.hybridCrossVerifications
        vm.verifyResourceIntegrity(notifyUser = true)
        assertEquals(
            "Empty-content HTTP page must NOT increment cross-verifications by hashing the URL",
            beforeCrossChecks,
            vm.metrics.value.hybridCrossVerifications
        )
    }

    @Test
    fun kcc20TimeoutBannerDisplaysUncertainHistoryWarningNotFailed() {
        val timeoutState = DecentralViewModel.toKcc20TransferErrorUiState(
            err = DecentralViewModel.Kcc20BroadcastTimeoutException(txId = "aa".repeat(32)),
            contractId = "bb".repeat(32),
            ticker = "KB",
            amountDisplay = "10",
            recipientAddress = "kaspa:qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqkx9awp4e"
        )
        val token = com.example.network.kaspa.Kcc20WalletToken(
            contractId = "bb".repeat(32),
            ticker = "KB",
            name = "KasBrowser",
            balanceRaw = "100000",
            decimals = 3,
            holderCount = null,
            validationStatus = "verified",
            marketPriceKas = null,
            marketPriceUsd = null,
            marketPriceSource = null,
            priceUpdatedAtMs = null,
            priceChange24hPercent = null,
            imageUrl = null
        )
        composeRule.setContent {
            com.example.ui.SendKcc20ModalDialog(
                token = token,
                senderAddress = "kaspa:qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqkx9awp4e",
                gasBalanceKas = 5.0,
                selectedNetwork = "Kaspa Mainnet",
                transferState = timeoutState,
                onSend = { _, _ -> },
                onDismiss = {}
            )
        }
        composeRule.onNodeWithText("The transaction may have been sent. Check your history before trying again.").assertIsDisplayed()
        composeRule.onAllNodesWithText("failed", substring = true, ignoreCase = true).assertCountEquals(0)
    }

    @Test
    fun encryptedResponderDeniesWanExitTunnelUntilRemoteExitAllowed() {
        val wanIp = java.net.InetAddress.getByName("198.51.100.42")
        val server = java.net.ServerSocket(0, 2, java.net.InetAddress.getByName("127.0.0.1"))
        val permitRemoteFlag = java.util.concurrent.atomic.AtomicBoolean(false)
        val sem = java.util.concurrent.Semaphore(4)
        val active = java.util.concurrent.atomic.AtomicInteger(0)

        val acceptLoop = Thread {
            try {
                while (!server.isClosed) {
                    val realSock = try { server.accept() } catch (_: Exception) { break }
                    val wrappedRemoteSock = object : java.net.Socket() {
                        override fun getInputStream() = realSock.getInputStream()
                        override fun getOutputStream() = realSock.getOutputStream()
                        override fun getInetAddress(): java.net.InetAddress = wanIp
                        override fun getPort() = realSock.port
                        override fun setSoTimeout(timeout: Int) { realSock.soTimeout = timeout }
                        override fun getSoTimeout() = realSock.soTimeout
                        override fun isClosed() = realSock.isClosed
                        override fun close() = realSock.close()
                    }
                    val magic = ByteArray(4)
                    wrappedRemoteSock.getInputStream().read(magic)
                    com.example.network.MeshTunnelProtocol.handleIncomingEncryptedSession(
                        clientSocket = wrappedRemoteSock,
                        localPeerId = "12D3KooWExitHost",
                        localNodeName = "HostNode",
                        listeningPort = server.localPort,
                        localPubKeyHex = "11".repeat(32),
                        pinnedBlocksProvider = { 0 },
                        onlinePeersProvider = { org.json.JSONArray() },
                        allowExitRelay = { true },
                        exitTunnelSemaphore = sem,
                        activeTunnelsCounter = active,
                        onBytesMoved = { _, _ -> },
                        onTunnelStateChanged = {},
                        allowRemoteInternetExit = { permitRemoteFlag.get() }
                    )
                }
            } catch (_: Exception) {}
        }.apply {
            isDaemon = true
            start()
        }

        try {
            java.net.Socket("127.0.0.1", server.localPort).use { s ->
                val sess = com.example.network.MeshTunnelProtocol.EncryptedSession.openAsInitiator(s)
                sess.sendControlJson(org.json.JSONObject().apply {
                    put("cmd", "P2P_HANDSHAKE")
                    put("fromPeerId", "12D3KooWWan")
                })
                val resp = sess.readControlJson()!!
                assertFalse(resp.optBoolean("supportsExitRelay"))
                sess.close()
            }
            java.net.Socket("127.0.0.1", server.localPort).use { s ->
                val sess = com.example.network.MeshTunnelProtocol.EncryptedSession.openAsInitiator(s)
                sess.sendControlJson(org.json.JSONObject().apply {
                    put("cmd", "P2P_TUNNEL_CONNECT")
                    put("host", "1.1.1.1")
                    put("port", 443)
                })
                val resp = sess.readControlJson()!!
                assertEquals("DENIED", resp.optString("status"))
                sess.close()
            }

            permitRemoteFlag.set(true)
            java.net.Socket("127.0.0.1", server.localPort).use { s ->
                val sess = com.example.network.MeshTunnelProtocol.EncryptedSession.openAsInitiator(s)
                sess.sendControlJson(org.json.JSONObject().apply {
                    put("cmd", "P2P_HANDSHAKE")
                    put("fromPeerId", "12D3KooWWan")
                })
                val resp = sess.readControlJson()!!
                assertTrue(resp.optBoolean("supportsExitRelay"))
                sess.close()
            }
        } finally {
            try { server.close() } catch (_: Exception) {}
            acceptLoop.join(1000)
        }
    }

    @Test
    fun homeNewsFeedOmitsLiveWriteupAndKeepsWorkingRefresh() {
        val app = RuntimeEnvironment.getApplication()
        val vm = DecentralViewModel(app, androidx.lifecycle.SavedStateHandle())
        composeRule.setContent {
            MyApplicationTheme {
                com.example.ui.KaspaNewsSection(
                    viewModel = vm,
                    onNavigate = {}
                )
            }
        }

        composeRule.onNodeWithTag("news_category_row").assertIsDisplayed()
        composeRule.onNodeWithTag("news_category_chip_github").assertIsDisplayed()
        composeRule.onNodeWithTag("news_feed_refresh_button").assertIsDisplayed()
        composeRule.onAllNodesWithText("Kaspa Feed", substring = true, ignoreCase = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("Updating Feed", substring = true, ignoreCase = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("LIVE", ignoreCase = false).assertCountEquals(0)

        composeRule.onNodeWithTag("news_feed_refresh_button").performClick()
        composeRule.onNodeWithTag("news_category_chip_github").performClick()
        composeRule.onNodeWithTag("news_category_chip_news").performClick()
        composeRule.onNodeWithTag("news_category_chip_all").performClick()

        // News feed hide/show toggle collapses and restores cleanly without extra write-ups
        composeRule.onNodeWithTag("news_feed_visibility_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("NEWS • HIDDEN", substring = true).assertCountEquals(0)
        composeRule.onNodeWithTag("news_category_row").assertDoesNotExist()
        composeRule.onNodeWithTag("news_feed_visibility_toggle").assertIsDisplayed()

        composeRule.onNodeWithTag("news_feed_visibility_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("news_category_row").assertIsDisplayed()
    }

    @Test
    fun browserHomeScreenOmitsBottomPadMovesActionsToThreeDotMenuAndTogglesShortcuts() {
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("kazium_home_ui_prefs", android.content.Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        val vm = DecentralViewModel(app, androidx.lifecycle.SavedStateHandle())
        val selectedTabs = mutableListOf<com.example.viewmodel.AppTab>()
        var bookmarksOpened = 0

        composeRule.setContent {
            MyApplicationTheme {
                com.example.ui.BrowserHomeScreen(
                    viewModel = vm,
                    onNavigate = {},
                    onOpenBookmarks = { bookmarksOpened++ },
                    onSelectTab = { selectedTabs.add(it) }
                )
            }
        }
        composeRule.waitForIdle()

        // Bottom pad & Home icon/button must be omitted; SHORTCUTS text write-up must be omitted
        composeRule.onAllNodesWithText("Home", ignoreCase = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("SHORTCUTS", substring = true).assertCountEquals(0)

        // Shortcuts visible initially, and clicking the header little icon hides then restores them without pushing an extra ul bar
        composeRule.onNodeWithTag("home_speed_dial_dock").assertIsDisplayed()
        composeRule.onNodeWithTag("home_shortcuts_visibility_toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("home_shortcuts_visibility_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_speed_dial_dock").assertDoesNotExist()
        composeRule.onNodeWithTag("home_shortcuts_visibility_toggle").assertIsDisplayed()

        composeRule.onNodeWithTag("home_shortcuts_visibility_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_speed_dial_dock").assertIsDisplayed()

        // 3-dot menu exposes Kaspa Wallet, Si Agent, and Bookmarks without any Home button
        composeRule.onNodeWithTag("home_more_menu_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_more_menu_popup").assertIsDisplayed()
        composeRule.onAllNodesWithText("Home", ignoreCase = true).assertCountEquals(0)
        composeRule.onNodeWithTag("home_menu_wallet").assertIsDisplayed()
        composeRule.onNodeWithTag("home_menu_si_agent").assertIsDisplayed()
        composeRule.onNodeWithTag("home_menu_bookmarks").assertIsDisplayed()

        composeRule.onNodeWithTag("home_menu_wallet").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(com.example.viewmodel.AppTab.KASPA_WALLET), selectedTabs)

        composeRule.onNodeWithTag("home_more_menu_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_menu_si_agent").performClick()
        composeRule.waitForIdle()
        assertEquals(
            listOf(com.example.viewmodel.AppTab.KASPA_WALLET, com.example.viewmodel.AppTab.SI_AGENT),
            selectedTabs
        )

        composeRule.onNodeWithTag("home_more_menu_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_menu_bookmarks").performClick()
        composeRule.waitForIdle()
        assertEquals(1, bookmarksOpened)
    }
}
