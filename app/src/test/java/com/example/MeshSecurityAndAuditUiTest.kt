package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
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
import kotlinx.coroutines.flow.launchIn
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
    fun meshExitControlsRequireUserDisclosureDialogsAndRenameCardToSameNetwork() {
        var exitShareToggled = false
        var browserExitToggled = false
        val metrics = NetworkMetrics(
            localNodeId = "12D3KooWLocal",
            activePeers = 1,
            totalPinnedBlocks = 0,
            p2pBandwidthSavedBytes = 0L,
            centralRequestsResolved = 0,
            decentralizedRequestsResolved = 0,
            hybridCrossVerifications = 0,
            meshHealthPercentage = 50,
            isDaemonRunning = true,
            allowExitRelay = false,
            useExitPeerForBrowser = false,
            activeExitPeerId = "12D3KooWExit",
            activeExitPeerName = "SameLanPeer",
            activeExitHost = "192.168.1.25",
            activeExitPort = 8080
        )

        composeRule.setContent {
            MyApplicationTheme {
                MeshInternetConnectionCard(
                    metrics = metrics,
                    onToggleAllowExitRelay = { if (it) exitShareToggled = true },
                    onToggleWifiOnly = {},
                    onToggleBrowserExit = { if (it) browserExitToggled = true },
                    onDisconnectExit = {}
                )
            }
        }

        // Card renamed cleanly to clarify same-network scope
        composeRule.onNodeWithText("Nearby Network Internet Sharing").assertIsDisplayed()
        composeRule.onNodeWithText("Works with nearby devices on the same network", substring = true).assertIsDisplayed()

        // Tapping exit relay switch opens disclosure dialog BEFORE turning on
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
    }

    @Test
    fun peerCardShowsVerifiedFingerprintOnlyWhenVerifiedAndLabelsUnverifiedPeers() {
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
        val verifiedPeer = PeerEntity(
            peerId = "12D3KooWVerified1",
            name = "SignedPeer",
            multiaddress = "/ip4/192.168.1.31/tcp/8080",
            latencyMs = 9L,
            isOnline = true,
            blocksShared = 5,
            region = "Encrypted Peer · KZM2",
            isBootstrap = false,
            isIdentityVerified = true,
            identityFingerprint = "SHA256:A1B2:C3D4:E5F6:0123",
            identityPubKeyHex = "ab".repeat(32)
        )

        composeRule.setContent {
            MyApplicationTheme {
                Column {
                    RealPeerItemCard(peer = unverifiedPeer, isActiveExit = false, onCopyAddress = {})
                    RealPeerItemCard(peer = verifiedPeer, isActiveExit = false, onCopyAddress = {})
                }
            }
        }

        composeRule.onNodeWithText("Unverified").assertIsDisplayed()
        composeRule.onNodeWithText("Verified").assertIsDisplayed()
        composeRule.onNodeWithText("Key: SHA256:A1B2:C3D4:E5F6:0123").assertIsDisplayed()
    }

    @Test
    fun normalHttpLoadIsNeverMarkedTamperProofInTrafficAuditOrVerifyIntegrity() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val vm = DecentralViewModel(app, androidx.lifecycle.SavedStateHandle())
        vm.clearAuditLogs().join()

        // StateFlow is WhileSubscribed: activate its Room upstream before navigation.
        val auditSubscription = vm.trafficAudits.launchIn(this)
        try {
            vm.resolveUrl("https://example.com")
            val audits = withTimeout(5_000) {
                vm.trafficAudits.first { entries -> entries.any { it.url == "https://example.com" } }
            }
            val httpAudit = audits.firstOrNull { it.url == "https://example.com" }
        requireNotNull(httpAudit) { "HTTP audit entry must be logged" }
        assertFalse("Normal HTTP/HTTPS loads must NOT be marked isTamperProof = true", httpAudit.isTamperProof)
        assertFalse(
            "Normal HTTP/HTTPS loads must NOT contain VERIFIED_TAMPER_PROOF",
            httpAudit.verificationSummary.contains("VERIFIED_TAMPER_PROOF", ignoreCase = true)
        )

        } finally {
            auditSubscription.cancel()
        }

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
}
