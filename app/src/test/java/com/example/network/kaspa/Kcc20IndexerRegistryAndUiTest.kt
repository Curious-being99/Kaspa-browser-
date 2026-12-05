package com.example.network.kaspa

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.ui.Kcc20WalletAssetsCard
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Kcc20IndexerRegistryAndUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val kbCov = "b75a6e90f569965bdeec23c460ebd59e0f0445d8aa8f5d4330fe15c66a47b4d8"
    private val iceCov = "b20f807bed621ca3ea3aaf1f605c6d16d3e3efc766aedefd089db019ceb30526"
    private val unlistedCov = "abcdef1234567890abcdef1234567890abcdef1234567890abcdef1234567890"
    private val mainnetAddr = "kaspa:qzrsq2mfj9sf7uye3u5q7juejzlr0axk5jz9fpg4vqe76erdyvxxze84k9nk7"
    private val testnetAddr = "kaspatest:qzrsq2mfj9sf7uye3u5q7juejzlr0axk5jz9fpg4vqe76erdyvxxze84k9nk7"

    @Test
    fun indexerUrlQueriesByWalletAddressOnlyForMainnetAndTestnet() {
        val mainnetUrl = Kcc20IndexerClient.buildAddressHoldingsUrl(mainnetAddr, "mainnet")
        assertTrue(mainnetUrl.startsWith(Kcc20IndexerConfig.INDEXER_BASE_URL))
        assertTrue(mainnetUrl.contains("/data/mainnet/addr/"))
        assertTrue(mainnetUrl.endsWith(".json"))
        assertFalse(mainnetUrl.contains("?"))

        val testnetUrl = Kcc20IndexerClient.buildAddressHoldingsUrl(testnetAddr, "testnet-10")
        assertTrue(testnetUrl.startsWith(Kcc20IndexerConfig.INDEXER_BASE_URL))
        assertTrue(testnetUrl.contains("/data/testnet-10/addr/"))
        assertTrue(testnetUrl.endsWith(".json"))
        assertFalse(testnetUrl.contains("?"))
    }

    @Test
    fun localHttpIndexerStoresCovenantAmountOutpointsAndIgnoresSpoofedIndexerNames() {
        runBlocking {
            val tx1 = "1111111111111111111111111111111111111111111111111111111111111111"
            val tx2 = "2222222222222222222222222222222222222222222222222222222222222222"
            val tx3 = "3333333333333333333333333333333333333333333333333333333333333333"
            val responseJson = """
                {
                  "cells": [
                    {
                      "covenant_id": "$kbCov",
                      "txid": "$tx1",
                      "index": 0,
                      "amount": "1500",
                      "ticker": "FAKE_KB",
                      "name": "Malicious Spoof",
                      "decimals": 18
                    },
                    {
                      "covenant_id": "$kbCov",
                      "txid": "$tx2",
                      "index": 1,
                      "amount": "2500",
                      "ticker": "FAKE_KB",
                      "name": "Malicious Spoof",
                      "decimals": 18
                    },
                    {
                      "covenant_id": "$unlistedCov",
                      "txid": "$tx3",
                      "index": 0,
                      "amount": "987654321",
                      "ticker": "BITCOIN",
                      "name": "Real Bitcoin Claim",
                      "decimals": 8
                    }
                  ]
                }
            """.trimIndent()

            var capturedRequestLine = ""
            val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
            val serverThread = thread(start = true) {
                server.use { srv ->
                    val socket = srv.accept()
                    socket.use { s ->
                        val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                        capturedRequestLine = reader.readLine().orEmpty()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isBlank()) break
                        }
                        val bytes = responseJson.toByteArray(Charsets.UTF_8)
                        val headers = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                        s.getOutputStream().write(headers.toByteArray(Charsets.UTF_8))
                        s.getOutputStream().write(bytes)
                        s.getOutputStream().flush()
                    }
                }
            }

            val res = Kcc20IndexerClient.fetchWalletTokenHoldings(
                walletAddress = mainnetAddr,
                network = "mainnet",
                baseUrl = "http://127.0.0.1:${server.localPort}"
            )
            serverThread.join(3000L)

            assertTrue(capturedRequestLine.startsWith("GET /data/mainnet/addr/"))
            assertTrue(capturedRequestLine.contains(".json HTTP/1.1"))
            assertFalse(capturedRequestLine.contains("?"))

            assertTrue(res.isSuccess)
            val tokens = res.getOrThrow()
            assertEquals(2, tokens.size)

            val kbToken = tokens.first { it.contractId == kbCov }
            assertEquals("KaspaBrowser", kbToken.name)
            assertEquals("KB", kbToken.ticker)
            assertEquals(3, kbToken.decimals)
            assertTrue(kbToken.isKnownToken)
            assertEquals("4000", kbToken.balanceRaw)
            assertEquals("4", kbToken.balanceFormatted)
            assertEquals(listOf("$tx1:0", "$tx2:1"), kbToken.outpoints)
            assertEquals(2, kbToken.coins.size)

            val unknownToken = tokens.first { it.contractId == unlistedCov }
            assertEquals("Unknown token abcdef12", unknownToken.name)
            assertEquals("", unknownToken.ticker)
            assertEquals(0, unknownToken.decimals)
            assertFalse(unknownToken.isKnownToken)
            assertEquals("987654321", unknownToken.balanceRaw)
            assertEquals("987654321", unknownToken.balanceFormatted)
            assertEquals(listOf("$tx3:0"), unknownToken.outpoints)
        }
    }

    @Test
    fun canonicalKascovTokenHoldingsFormatParsedWithCuratedMetadataAndUnlistedFallbacks() {
        val curatedList = mapOf(
            kbCov to Kcc20TokenListEntry(
                covenantId = kbCov,
                name = "KaspaBrowser",
                ticker = "KB",
                decimals = 3,
                network = "mainnet",
                launchpad = "KaspaRocket"
            )
        )
        val kascovAddrPayload = """
            {
              "address": "$mainnetAddr",
              "network": "mainnet",
              "token_holdings": [
                {
                  "token_id": "$kbCov",
                  "balance": 4582256,
                  "balance_str": "4582256",
                  "cells": 2,
                  "claimed_name": "Spoofed Name",
                  "claimed_ticker": "SPOOF",
                  "display_decimals": 18
                },
                {
                  "token_id": "$unlistedCov",
                  "balance": 1052266,
                  "balance_str": "1052266",
                  "cells": 1,
                  "claimed_name": "Malicious Token",
                  "claimed_ticker": "MALICIOUS",
                  "display_decimals": 6
                }
              ]
            }
        """.trimIndent()

        val tokens = Kcc20IndexerClient.parseAddressHoldingsResponse(kascovAddrPayload, curatedList)
        assertEquals(2, tokens.size)

        val kb = tokens.first { it.contractId == kbCov }
        assertEquals("KaspaBrowser", kb.name)
        assertEquals("KB", kb.ticker)
        assertEquals(3, kb.decimals)
        assertEquals("4582256", kb.balanceRaw)
        assertEquals("4582.256", kb.balanceFormatted)
        assertEquals(2L, kb.holderCount)
        assertTrue(kb.isKnownToken)

        val unlisted = tokens.first { it.contractId == unlistedCov }
        assertEquals("Unknown token abcdef12", unlisted.name)
        assertEquals("", unlisted.ticker)
        assertEquals(0, unlisted.decimals)
        assertEquals("1052266", unlisted.balanceRaw)
        assertEquals("1052266", unlisted.balanceFormatted)
        assertEquals(1L, unlisted.holderCount)
        assertFalse(unlisted.isKnownToken)
    }

    @Test
    fun livePublicKascovIndexerFetchesRealAddressWithoutMocks() {
        runBlocking {
            // Live top-holder on mainnet
            val realMainnetHolder = "kaspa:qqya2p947hvssscce5kflu5fw77m3cvzj0aswman8lgltwl79pltx2dswnxuc"
            val result = Kcc20IndexerClient.fetchWalletTokenHoldings(
                walletAddress = realMainnetHolder,
                network = "mainnet"
            )
            assertTrue("Expected live kascov indexer to succeed for real address: $result", result.isSuccess)
            val tokens = result.getOrThrow()
            assertTrue("Expected at least one token holding on real holder", tokens.isNotEmpty())
            val kbToken = tokens.firstOrNull { it.contractId == kbCov }
            if (kbToken != null) {
                assertEquals("KaspaBrowser", kbToken.name)
                assertEquals("KB", kbToken.ticker)
                assertEquals(3, kbToken.decimals)
                assertTrue(kbToken.isKnownToken)
            }
        }
    }

    @Test
    fun indexerErrorReturnsFailureAndUiShowsUnavailableNeverZero() {
        runBlocking {
            val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
            val serverThread = thread(start = true) {
                server.use { srv ->
                    val socket = srv.accept()
                    socket.use { s ->
                        val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isBlank()) break
                        }
                        val resp = "HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        s.getOutputStream().write(resp.toByteArray(Charsets.UTF_8))
                        s.getOutputStream().flush()
                    }
                }
            }

            val failure = Kcc20IndexerClient.fetchWalletTokenHoldings(
                walletAddress = mainnetAddr,
                network = "mainnet",
                baseUrl = "http://127.0.0.1:${server.localPort}"
            )
            serverThread.join(3000L)
            assertTrue(failure.isFailure)
        }

        composeRule.setContent {
            MyApplicationTheme {
                Kcc20WalletAssetsCard(
                    tokens = emptyList(),
                    isLoading = false,
                    isUnavailable = true,
                    isMainnet = true,
                    onRefresh = {},
                    onSelectToken = {},
                    onSendToken = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("wallet_kcc20_unavailable_text").assertIsDisplayed()
        composeRule.onNodeWithText("Token balances unavailable.").assertIsDisplayed()
        composeRule.onAllNodesWithText("0", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("No KCC-20 tokens found in wallet").assertCountEquals(0)
    }

    @Test
    fun uiShowsDuplicateTickerCovenantIdsNextToBothAndUnknownTokenInBaseUnits() {
        val fakeKbCov = "deadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeef"
        val kbReal = Kcc20WalletToken(
            contractId = kbCov,
            ticker = "KB",
            name = "KaspaBrowser",
            balanceRaw = "5000",
            decimals = 3,
            holderCount = null,
            validationStatus = "indexed_listed",
            marketPriceKas = null,
            marketPriceUsd = null,
            marketPriceSource = "Bundled",
            priceUpdatedAtMs = null,
            priceChange24hPercent = null,
            imageUrl = null,
            outpoints = listOf("1111111111111111111111111111111111111111111111111111111111111111:0"),
            isKnownToken = true
        )
        val kbCopy = kbReal.copy(
            contractId = fakeKbCov,
            name = "KB Copycat",
            balanceRaw = "1000"
        )
        val unknownToken = Kcc20WalletToken(
            contractId = unlistedCov,
            ticker = "",
            name = "Unknown token abcdef12",
            balanceRaw = "4200050",
            decimals = 0,
            holderCount = null,
            validationStatus = "indexed_unlisted",
            marketPriceKas = null,
            marketPriceUsd = null,
            marketPriceSource = null,
            priceUpdatedAtMs = null,
            priceChange24hPercent = null,
            imageUrl = null,
            outpoints = listOf("3333333333333333333333333333333333333333333333333333333333333333:0"),
            isKnownToken = false
        )

        var refreshed = false
        composeRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Kcc20WalletAssetsCard(
                        tokens = listOf(kbReal, kbCopy, unknownToken),
                        isLoading = false,
                        isUnavailable = false,
                        isMainnet = true,
                        onRefresh = { refreshed = true },
                        onSelectToken = {},
                        onSendToken = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Duplicate ticker shows covenant ID next to BOTH tokens
        composeRule.onNodeWithTag("wallet_kcc20_token_row_${kbCov.take(8)}").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_kcc20_token_row_${fakeKbCov.take(8)}").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_kcc20_covenant_id_${kbCov.take(8)}", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_kcc20_covenant_id_${fakeKbCov.take(8)}", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText(kbCov, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText(fakeKbCov, useUnmergedTree = true).assertIsDisplayed()

        // Unknown token displays as "Unknown token <first 8>" + raw base units with no decimals applied
        composeRule.onNodeWithTag("wallet_kcc20_token_row_${unlistedCov.take(8)}").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Unknown token abcdef12", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("4200050 base units", useUnmergedTree = true).assertIsDisplayed()

        // Refresh button invokes callback
        composeRule.onNodeWithTag("wallet_kcc20_refresh_button").performScrollTo().performClick()
        assertTrue(refreshed)
    }

    @Test
    fun bundledTokenListLoadsBothMainnetAndTestnetEntriesByCovenantId() {
        Kcc20TokenListRepository.resetCacheForTests()
        val list = Kcc20TokenListRepository.loadTokenList()
        val kb = list[kbCov]
        val ice = list[iceCov]
        assertNotNull(kb)
        assertNotNull(ice)
        assertEquals("KB", kb!!.ticker)
        assertEquals("mainnet", kb.network)
        assertEquals("ICE", ice!!.ticker)
        assertEquals("testnet-10", ice.network)
    }
}
