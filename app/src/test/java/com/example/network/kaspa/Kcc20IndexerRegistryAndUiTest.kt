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
import com.example.ui.Kcc20TokenDetailSheet
import com.example.ui.Kcc20WalletAssetsCard
import com.example.ui.SendKcc20ModalDialog
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.DecentralViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
    fun tokenEventsUrlUsesDocumentedKascovRouteWithoutPlaceholders() {
        val covenantId = "a".repeat(64)
        assertEquals(
            "https://kascov.io/data/mainnet/token/$covenantId/events?limit=200&order=desc",
            Kcc20IndexerClient.buildTokenEventsUrl(covenantId, "mainnet")
        )
        assertEquals(
            "https://kascov.io/data/testnet-10/token/$covenantId/events?limit=50&order=asc",
            Kcc20IndexerClient.buildTokenEventsUrl(
                covenantId, "testnet-10", limit = 50, order = "asc"
            )
        )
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
            assertEquals("Real Bitcoin Claim", unknownToken.name)
            assertEquals("BITCOIN", unknownToken.ticker)
            assertEquals(8, unknownToken.decimals)
            assertFalse(unknownToken.isKnownToken)
            assertNull(unknownToken.imageUrl)
            assertEquals("987654321", unknownToken.balanceRaw)
            assertEquals("9.87654321", unknownToken.balanceFormatted)
            assertEquals(listOf("$tx3:0"), unknownToken.outpoints)
        }
    }

    @Test
    fun canonicalKascovTokenHoldingsFormatParsedWithCuratedMetadataAndUnlistedFallbacks() {
        val unlistedWithoutMetaCov = "ffffffff34567890abcdef1234567890abcdef1234567890abcdef1234567890"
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
                  "balance": 5944995,
                  "balance_str": "5944995",
                  "cells": 1,
                  "name": "patient-olive-urchin",
                  "claimed_name": "Pokemonkas Token",
                  "claimed_ticker": "POKEMONKAS",
                  "display_decimals": 3,
                  "claimed_image": "https://example.com/poke.png"
                },
                {
                  "token_id": "$unlistedWithoutMetaCov",
                  "balance": 1052266,
                  "balance_str": "1052266",
                  "cells": 1
                }
              ]
            }
        """.trimIndent()

        val tokens = Kcc20IndexerClient.parseAddressHoldingsResponse(kascovAddrPayload, curatedList)
        assertEquals(3, tokens.size)

        val kb = tokens.first { it.contractId == kbCov }
        assertEquals("KaspaBrowser", kb.name)
        assertEquals("KB", kb.ticker)
        assertEquals(3, kb.decimals)
        assertEquals("4582256", kb.balanceRaw)
        assertEquals("4582.256", kb.balanceFormatted)
        assertEquals(2L, kb.holderCount)
        assertTrue(kb.isKnownToken)

        val pokemonkas = tokens.first { it.contractId == unlistedCov }
        assertEquals("Pokemonkas Token", pokemonkas.name)
        assertEquals("POKEMONKAS", pokemonkas.ticker)
        assertEquals(3, pokemonkas.decimals)
        assertEquals("5944995", pokemonkas.balanceRaw)
        assertEquals("5944.995", pokemonkas.balanceFormatted)
        assertNull(pokemonkas.imageUrl)
        assertEquals(1L, pokemonkas.holderCount)
        assertFalse(pokemonkas.isKnownToken)

        val fallbackOnly = tokens.first { it.contractId == unlistedWithoutMetaCov }
        assertEquals("Unknown token ffffffff", fallbackOnly.name)
        assertEquals("", fallbackOnly.ticker)
        assertEquals(0, fallbackOnly.decimals)
        assertEquals("1052266", fallbackOnly.balanceRaw)
        assertEquals("1052266", fallbackOnly.balanceFormatted)
        assertNull(fallbackOnly.imageUrl)
        assertFalse(fallbackOnly.isKnownToken)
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
            // The address endpoint may validly return zero holdings if the live
            // holder has moved or burned its last token since this test was authored.
            val kbToken = tokens.firstOrNull { it.contractId == kbCov }
            if (kbToken != null) {
                assertEquals("KaspaBrowser", kbToken.name)
                assertEquals("KB", kbToken.ticker)
                assertEquals(3, kbToken.decimals)
                assertTrue(kbToken.isKnownToken)
            }
            for (t in tokens) {
                assertTrue("Expected non-blank name for ${t.contractId}", t.name.isNotBlank())
                assertTrue("Expected valid decimals for ${t.contractId}", t.decimals in 0..18)
                if (!t.isKnownToken) {
                    assertNull("Unverified token ${t.contractId} must have null imageUrl", t.imageUrl)
                }
            }
        }
    }

    @Test
    fun parseAddressHistoryResponsesCombinesTradesAndTransfersWithCuratedMetadata() {
        val ownerPub = "1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef"
        val txTrade = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val txSend = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        val txRecvUnlisted = "cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc"
        val otherPub = "fedcba0987654321fedcba0987654321fedcba0987654321fedcba0987654321"
        val marketCov = "dddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddd"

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

        val addrJson = """
            {
              "address": "$mainnetAddr",
              "pubkey": "$ownerPub",
              "owner": "00$ownerPub",
              "tip_at_ms": 1765000010000,
              "tip_daa": 100100,
              "trades": [
                {
                  "txid": "$txTrade",
                  "token_id": "$kbCov",
                  "side": "buy",
                  "base_amount": "12500",
                  "quote_sompi": 50000000,
                  "accepting_daa": 100090,
                  "accepting_time_ms": 1765000005000,
                  "counterparty_address": "$mainnetAddr",
                  "market_covenant_id": "$marketCov"
                }
              ]
            }
        """.trimIndent()

        // Include duplicate entry for txTrade (should be skipped in favor of authoritative trade),
        // an outgoing send of KB with self-change back to owner (net outgoing = 4000 base units = 4 KB),
        // and an incoming transfer of an unlisted covenant token.
        val transfersJson = """
            {
              "transfers": [
                {
                  "txid": "$txTrade",
                  "token_id": "$kbCov",
                  "kind": "transfer",
                  "accepting_daa": 100090,
                  "market_activity": { "kind": "trade", "side": "buy", "market_id": "$marketCov" },
                  "attribution": {
                    "movements": [
                      { "amount": 12500, "owner_from": "$marketCov", "owner_to": "00$ownerPub" }
                    ]
                  }
                },
                {
                  "txid": "$txSend",
                  "token_id": "$kbCov",
                  "kind": "transfer",
                  "accepting_daa": 100080,
                  "attribution": {
                    "movements": [
                      { "amount": 4000, "owner_from": "00$ownerPub", "owner_to": "$otherPub" },
                      { "amount": 6000, "owner_from": "00$ownerPub", "owner_to": "00$ownerPub" }
                    ]
                  }
                },
                {
                  "txid": "$txRecvUnlisted",
                  "token_id": "$unlistedCov",
                  "kind": "transfer",
                  "accepting_daa": 100050,
                  "attribution": {
                    "movements": [
                      { "amount": 98765, "owner_from": "$otherPub", "owner_to": "p2pk:$ownerPub" }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val history = Kcc20IndexerClient.parseAddressHistoryResponses(
            walletAddress = mainnetAddr,
            ownerPubKeyHex = ownerPub,
            addrResponseBody = addrJson,
            transfersResponseBody = transfersJson,
            tokenList = curatedList
        )

        assertEquals(3, history.size)
        // Sorted newest-first: txTrade (1765000005000), txSend (tip - 20*100 = 1765000008000 -> wait 100100-100080=20 -> 2000ms), txRecvUnlisted
        val tradeItem = history.first { it.txId == txTrade }
        assertEquals("BUY", tradeItem.operation)
        assertEquals("KB", tradeItem.ticker)
        assertEquals("12500", tradeItem.amountRaw)
        assertEquals(12.5, tradeItem.amount, 0.0001)
        assertEquals(1765000005000L, tradeItem.timestamp)

        val sendItem = history.first { it.txId == txSend }
        assertEquals("SEND", sendItem.operation)
        assertEquals("KB", sendItem.ticker)
        assertEquals("4000", sendItem.amountRaw) // change movement to self excluded
        assertEquals(4.0, sendItem.amount, 0.0001)
        assertEquals(1765000008000L, sendItem.timestamp)
        assertEquals(mainnetAddr, sendItem.fromAddress)
        assertEquals(
            com.example.network.CryptoUtils.encodeRealKaspaAddress(
                com.example.network.CryptoUtils.hexToBytes(otherPub), prefix = "kaspa"
            ),
            sendItem.toAddress
        )

        val unlistedItem = history.first { it.txId == txRecvUnlisted }
        assertEquals("RECEIVE", unlistedItem.operation)
        assertEquals("", unlistedItem.ticker) // curated list does not have unlistedCov
        assertEquals("98765", unlistedItem.amountRaw)
        assertEquals(1765000005000L, unlistedItem.timestamp)
        // P2PK movement owners must be rendered as checksummed Kaspa addresses,
        // never as raw 32-byte hexadecimal keys.
        assertTrue(unlistedItem.fromAddress.startsWith("kaspa:"))
        assertTrue(unlistedItem.toAddress.startsWith("kaspa:"))
        assertTrue(com.example.network.CryptoUtils.isValidKaspaAddress(unlistedItem.fromAddress))
        assertTrue(com.example.network.CryptoUtils.isValidKaspaAddress(unlistedItem.toAddress))
    }

    @Test
    fun localHttpIndexerFetchesHistoryFromAddrAndTransfersByAddress() {
        runBlocking {
            val spk = KaspaTransactionEngine.decodeAddressToScriptPublicKey(mainnetAddr)
            val ownerPub = spk.script.substring(2, 66).lowercase()
            val tx1 = "1111111111111111111111111111111111111111111111111111111111111111"
            val tx2 = "2222222222222222222222222222222222222222222222222222222222222222"
            val otherPub = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"

            val addrPayload = """
                {
                  "address": "$mainnetAddr",
                  "pubkey": "$ownerPub",
                  "owner": "00$ownerPub",
                  "tip_at_ms": 1765000050000,
                  "tip_daa": 200500,
                  "trades": [
                    {
                      "txid": "$tx1",
                      "token_id": "$kbCov",
                      "side": "sell",
                      "base_amount": "2500",
                      "accepting_daa": 200490,
                      "accepting_time_ms": 1765000049000,
                      "counterparty_address": "$mainnetAddr",
                      "market_covenant_id": "$otherPub"
                    }
                  ]
                }
            """.trimIndent()

            val transfersPayload = """
                {
                  "transfers": [
                    {
                      "txid": "$tx2",
                      "token_id": "$kbCov",
                      "kind": "transfer",
                      "accepting_daa": 200400,
                      "attribution": {
                        "movements": [
                          { "amount": 7500, "owner_from": "$otherPub", "owner_to": "00$ownerPub" }
                        ]
                      }
                    }
                  ]
                }
            """.trimIndent()

            val capturedPaths = mutableListOf<String>()
            val server = ServerSocket(0, 2, InetAddress.getByName("127.0.0.1"))
            val serverThread = thread(start = true) {
                server.use { srv ->
                    repeat(2) {
                        val socket = srv.accept()
                        socket.use { s ->
                            val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                            val reqLine = reader.readLine().orEmpty()
                            capturedPaths.add(reqLine)
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (line.isBlank()) break
                            }
                            val body = if (reqLine.contains("/transfers")) transfersPayload else addrPayload
                            val bytes = body.toByteArray(Charsets.UTF_8)
                            val headers = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                            s.getOutputStream().write(headers.toByteArray(Charsets.UTF_8))
                            s.getOutputStream().write(bytes)
                            s.getOutputStream().flush()
                        }
                    }
                }
            }

            val res = Kcc20IndexerClient.fetchWalletHistory(
                walletAddress = mainnetAddr,
                network = "mainnet",
                baseUrl = "http://127.0.0.1:${server.localPort}"
            )
            serverThread.join(4000L)

            assertEquals(2, capturedPaths.size)
            assertTrue(capturedPaths[0].contains("/data/mainnet/addr/"))
            assertTrue(capturedPaths[1].contains("/data/mainnet/transfers?owner=$ownerPub"))

            assertTrue(res.isSuccess)
            val items = res.getOrThrow()
            assertEquals(2, items.size)
            assertEquals("SELL", items[0].operation)
            assertEquals("KB", items[0].ticker)
            assertEquals(2.5, items[0].amount, 0.0001)
            assertEquals("RECEIVE", items[1].operation)
            assertEquals("KB", items[1].ticker)
            assertEquals(7.5, items[1].amount, 0.0001)
        }
    }

    @Test
    fun livePublicKascovIndexerFetchesRealAddressHistoryWithoutMocks() {
        runBlocking {
            val realMainnetHolder = "kaspa:qqya2p947hvssscce5kflu5fw77m3cvzj0aswman8lgltwl79pltx2dswnxuc"
            val result = Kcc20IndexerClient.fetchWalletHistory(
                walletAddress = realMainnetHolder,
                network = "mainnet"
            )
            if (result.isFailure) {
                val failureMessage = result.exceptionOrNull()?.message.orEmpty()
                val bothEndpointsUnavailable = Regex(
                    """addr HTTP 5\d{2}, transfers HTTP 5\d{2}"""
                ).containsMatchIn(failureMessage)
                org.junit.Assume.assumeFalse(
                    "Live Kascov smoke test skipped because both public history endpoints are unavailable: $failureMessage",
                    bothEndpointsUnavailable
                )
            }
            assertTrue("Expected live Kascov history fetch to succeed: $result", result.isSuccess)
            val items = result.getOrThrow()
            assertTrue("Expected live address to have recorded KCC-20 trades or transfers", items.isNotEmpty())
            val first = items.first()
            assertTrue(first.txId.matches(Regex("[0-9a-f]{64}")))
            assertTrue(first.tokenContractId.matches(Regex("[0-9a-f]{64}")))
            assertTrue(first.amountRaw.toBigIntegerOrNull()?.signum() ?: 0 > 0)
        }
    }

    @Test
    fun historyCardUiRendersOutgoingSignUnlistedBaseUnitsAndCuratedAmounts() {
        val tx1 = "1111111111111111111111111111111111111111111111111111111111111111"
        val tx2 = "2222222222222222222222222222222222222222222222222222222222222222"
        val sendKb = Kcc20TransactionHistoryItem(
            txId = tx1,
            tokenContractId = kbCov,
            ticker = "KB",
            operation = "SEND",
            amount = 4.5,
            amountRaw = "4500",
            fromAddress = mainnetAddr,
            toAddress = "kaspa:qother",
            timestamp = 1765000049000L,
            status = "ACCEPTED",
            feeKas = 0.0001
        )
        val recvUnknown = Kcc20TransactionHistoryItem(
            txId = tx2,
            tokenContractId = unlistedCov,
            ticker = "",
            operation = "RECEIVE",
            amount = 98765.0,
            amountRaw = "98765",
            fromAddress = "kaspa:qother",
            toAddress = mainnetAddr,
            timestamp = 1765000010000L,
            status = "ACCEPTED",
            feeKas = 0.0001
        )

        composeRule.setContent {
            MyApplicationTheme {
                Column {
                    com.example.ui.Kcc20TransactionCard(tx = sendKb, isMainnet = true, onClick = {})
                    com.example.ui.Kcc20TransactionCard(tx = recvUnknown, isMainnet = true, onClick = {})
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("kcc20_tx_item_${tx1.take(8)}").assertIsDisplayed()
        composeRule.onNodeWithText("SEND KB", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("-4.5 KB", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("kcc20_tx_item_${tx2.take(8)}").assertIsDisplayed()
        composeRule.onNodeWithText("RECEIVE Unknown token abcdef12", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("+98765 base units", useUnmergedTree = true).assertIsDisplayed()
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

        // Unlisted token displays Unverified badge, first 8 chars, placeholder icon, and consistent base units
        composeRule.onNodeWithTag("wallet_kcc20_token_row_${unlistedCov.take(8)}").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("kcc20_unverified_placeholder_${unlistedCov.take(8)}", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("kcc20_unverified_badge_${unlistedCov.take(8)}", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("kcc20_unverified_cov8_${unlistedCov.take(8)}", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Unknown token abcdef12", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("4200050 units", useUnmergedTree = true).assertIsDisplayed()

        // Refresh button invokes callback
        composeRule.onNodeWithTag("wallet_kcc20_refresh_button").performScrollTo().performClick()
        assertTrue(refreshed)
    }

    @Test
    fun unverifiedTokenMatchesDecimalsBadgePlaceholderAndNameAcrossListDetailAndSendScreens() {
        val pokeCov = "76b3fd5490abcdef1234567890abcdef1234567890abcdef1234567890abcdef"
        val pokeToken = Kcc20WalletToken(
            contractId = pokeCov,
            ticker = "POKEMONKAS",
            name = "Pokemonkas Token",
            balanceRaw = "5944995",
            decimals = 3,
            holderCount = 1L,
            validationStatus = "indexed_unlisted",
            marketPriceKas = null,
            marketPriceUsd = null,
            marketPriceSource = null,
            priceUpdatedAtMs = null,
            priceChange24hPercent = null,
            imageUrl = "https://kascov.io/should-not-display.png",
            outpoints = listOf("1111111111111111111111111111111111111111111111111111111111111111:0"),
            isKnownToken = false
        )

        // 1. Wallet list card
        composeRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Kcc20WalletAssetsCard(
                        tokens = listOf(pokeToken),
                        isLoading = false,
                        isUnavailable = false,
                        isMainnet = true,
                        onRefresh = {},
                        onSelectToken = {},
                        onSendToken = {}
                    )
                    SendKcc20ModalDialog(
                        token = pokeToken,
                        senderAddress = mainnetAddr,
                        gasBalanceKas = 5.0,
                        selectedNetwork = "Kaspa Mainnet",
                        transferState = DecentralViewModel.Kcc20TransferUiState(),
                        onSend = { _, _ -> },
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Wallet list displays indexer name + ticker, Unverified badge, 8-char covenant ID, plain placeholder, and 3-decimal balance
        composeRule.onNodeWithTag("wallet_kcc20_token_row_76b3fd54").performScrollTo().assertIsDisplayed()
        val nameNodes = composeRule.onAllNodesWithText("Pokemonkas Token (POKEMONKAS)", useUnmergedTree = true)
        nameNodes.assertCountEquals(2) // wallet list + send modal header
        nameNodes[0].assertIsDisplayed()
        nameNodes[1].assertIsDisplayed()
        composeRule.onAllNodesWithText("Unverified", useUnmergedTree = true).assertCountEquals(3) // wallet list + send modal header + send card
        composeRule.onAllNodesWithText("76b3fd54", useUnmergedTree = true).assertCountEquals(3)
        val balanceNodes = composeRule.onAllNodesWithText("5944.995 POKEMONKAS", useUnmergedTree = true)
        balanceNodes.assertCountEquals(2) // wallet list + send screen exact match!
        balanceNodes[0].assertIsDisplayed()
        balanceNodes[1].assertIsDisplayed()

        // Plain placeholder icon and exact formatted balance rendered on both list and send screen
        composeRule.onNodeWithTag("kcc20_send_available_balance", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun unverifiedTokenDetailSheetMatchesBalanceDecimalsBadgeAndPlaceholder() {
        val pokeCov = "76b3fd5490abcdef1234567890abcdef1234567890abcdef1234567890abcdef"
        val pokeToken = Kcc20WalletToken(
            contractId = pokeCov,
            ticker = "POKEMONKAS",
            name = "Pokemonkas Token",
            balanceRaw = "5944995",
            decimals = 3,
            holderCount = 1L,
            validationStatus = "indexed_unlisted",
            marketPriceKas = null,
            marketPriceUsd = null,
            marketPriceSource = null,
            priceUpdatedAtMs = null,
            priceChange24hPercent = null,
            imageUrl = "https://kascov.io/should-not-display.png",
            outpoints = listOf("1111111111111111111111111111111111111111111111111111111111111111:0"),
            isKnownToken = false
        )

        composeRule.setContent {
            MyApplicationTheme {
                Kcc20TokenDetailSheet(
                    token = pokeToken,
                    isMainnet = true,
                    onDismiss = {},
                    onSendToken = {},
                    onOpenExplorer = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Pokemonkas Token", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("kcc20_unverified_placeholder_76b3fd54", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("kcc20_unverified_badge_76b3fd54", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("kcc20_unverified_cov8_76b3fd54", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("kcc20_detail_balance", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("5944.995 POKEMONKAS", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("3 decimals", substring = true, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("kcc20_detail_send_button", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Send POKEMONKAS", useUnmergedTree = true).assertIsDisplayed()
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

    @Test
    fun resolveOwnerPubKeyHexMatches66HexKascovSchemePrefixAndP2pk() {
        val rawPub = "09d504283893da00305abec937cb62547fb040d28d0ff4802c611fa6770e7e17"
        val kascovOwnerWithScheme = "00$rawPub"
        val p2pkOwner = "p2pk:$rawPub"

        val resolvedFromKascov = Kcc20KasivoService.resolveOwnerPubKeyHex(kascovOwnerWithScheme, rawPub)
        assertEquals(rawPub, resolvedFromKascov)

        val resolvedFromP2pk = Kcc20KasivoService.resolveOwnerPubKeyHex(p2pkOwner, rawPub)
        assertEquals(rawPub, resolvedFromP2pk)

        val resolvedDirect = Kcc20KasivoService.resolveOwnerPubKeyHex(rawPub, rawPub)
        assertEquals(rawPub, resolvedDirect)
    }

    @Test
    fun unverifiedTokensNeverReceiveLogoUrlsWhileVerifiedCatalogImagesResolve() {
        val payloadWithUnlistedImage = """
            {
              "address": "$mainnetAddr",
              "network": "mainnet",
              "token_holdings": [
                {
                  "token_id": "$unlistedCov",
                  "balance": 1000,
                  "claimed_name": "Test Image Token",
                  "claimed_ticker": "TIT",
                  "claimed_image": "https://example.com/token.png"
                },
                {
                  "token_id": "$kbCov",
                  "balance": 2000
                }
              ]
            }
        """.trimIndent()
        val curated = Kcc20TokenListRepository.loadTokenList()
        val tokens = Kcc20IndexerClient.parseAddressHoldingsResponse(payloadWithUnlistedImage, curated)
        assertEquals(2, tokens.size)
        val unlisted = tokens.first { it.contractId == unlistedCov }
        assertFalse(unlisted.isKnownToken)
        assertNull("Unverified tokens must not expose claimed logo URLs", unlisted.imageUrl)

        val verified = tokens.first { it.contractId == kbCov }
        assertTrue(verified.isKnownToken)
        assertEquals("${Kcc20IndexerConfig.INDEXER_BASE_URL}/img/mainnet/$kbCov", verified.imageUrl)
    }

    @Test
    fun normalizeImageUrlSupportsListedImageRelativeAndIpfsAndCoilSvgDecoderIsRegistered() {
        assertEquals(
            "https://kascov.io/img/mainnet/$kbCov",
            Kcc20IndexerClient.normalizeKcc20ImageUrl("/img/mainnet/$kbCov")
        )
        assertEquals(
            "https://cdn.example.com/logo.svg",
            Kcc20IndexerClient.normalizeKcc20ImageUrl("//cdn.example.com/logo.svg")
        )
        assertEquals(
            "https://ipfs.io/ipfs/QmTestHash123/logo.png",
            Kcc20IndexerClient.normalizeKcc20ImageUrl("ipfs://QmTestHash123/logo.png")
        )

        val listedPayload = """
            {
              "address": "$mainnetAddr",
              "network": "mainnet",
              "token_holdings": [
                {
                  "token_id": "$unlistedCov",
                  "balance": 5000,
                  "listed_image": "/img/mainnet/$unlistedCov.svg"
                }
              ]
            }
        """.trimIndent()
        val fakeVerifiedList = mapOf(
            unlistedCov to Kcc20TokenListEntry(
                covenantId = unlistedCov,
                name = "Verified Test Token",
                ticker = "VTT",
                decimals = 3,
                network = "mainnet",
                imageUrl = "${Kcc20IndexerConfig.INDEXER_BASE_URL}/img/mainnet/$unlistedCov.svg"
            )
        )
        val parsed = Kcc20IndexerClient.parseAddressHoldingsResponse(listedPayload, fakeVerifiedList)
        assertEquals(1, parsed.size)
        assertEquals("${Kcc20IndexerConfig.INDEXER_BASE_URL}/img/mainnet/$unlistedCov.svg", parsed[0].imageUrl)

        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val loader = com.example.ui.Kcc20CoilImageLoader.get(context)
        val hasSvgDecoder = loader.components.decoderFactories.any { it is coil.decode.SvgDecoder.Factory }
        assertTrue("Expected Kcc20CoilImageLoader to register SvgDecoder.Factory", hasSvgDecoder)
    }

    @Test
    fun everyCuratedAndLiveKascovTokenImageReturnsHttp200Image() {
        Kcc20TokenListRepository.resetCacheForTests()
        val curated = Kcc20TokenListRepository.loadTokenList()
        assertTrue(curated.isNotEmpty())

        fun fetchImageContentType(urlStr: String): Pair<Int, String> {
            val conn = (java.net.URL(urlStr).openConnection() as java.net.HttpURLConnection).apply {
                instanceFollowRedirects = true
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 10000
                setRequestProperty("User-Agent", "Kazium/1.0 (Android)")
                setRequestProperty("Accept", "image/*,*/*;q=0.8")
            }
            return try {
                val code = conn.responseCode
                org.junit.Assume.assumeTrue(
                    "Kascov image endpoint temporarily unavailable (HTTP $code): $urlStr",
                    code !in 500..599
                )
                val contentType = conn.contentType?.lowercase().orEmpty()
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                stream?.use { it.readBytes() }
                code to contentType
            } finally {
                conn.disconnect()
            }
        }

        for ((covId, entry) in curated) {
            val url = entry.imageUrl
            if (url != null) {
                val (code, contentType) = fetchImageContentType(url)
                assertEquals("Curated logo HTTP failed for ${entry.ticker} ($url)", 200, code)
                assertTrue(
                    "Curated logo Content-Type must be image/* for ${entry.ticker} ($url), got '$contentType'",
                    contentType.startsWith("image/")
                )
            } else if (entry.network == "mainnet") {
                throw AssertionError("Missing curated mainnet imageUrl for ${entry.ticker} ($covId)")
            }
        }

        val liveTokens = runBlocking {
            Kcc20IndexerClient.refreshCatalogImageCache("mainnet")
            val result = Kcc20IndexerClient.fetchWalletTokenHoldings(
                walletAddress = "kaspa:qqya2p947hvssscce5kflu5fw77m3cvzj0aswman8lgltwl79pltx2dswnxuc",
                network = "mainnet"
            )
            val failureMessage = result.exceptionOrNull()?.message.orEmpty()
            org.junit.Assume.assumeFalse(
                "Kascov holdings endpoint temporarily unavailable: $failureMessage",
                Regex("""HTTP 5\d{2}""").containsMatchIn(failureMessage)
            )
            result.getOrThrow()
        }
        assertTrue("Expected live wallet tokens from Kascov", liveTokens.isNotEmpty())
        for (tok in liveTokens) {
            if (!tok.isKnownToken && tok.imageUrl == null) {
                // Unlisted tokens may legitimately have no logo metadata.
                continue
            }
            val (primary, fallback) = Kcc20IndexerClient.resolvePreferredTokenLogoUrl(
                covenantId = tok.contractId,
                isMainnet = true,
                explicitUrl = tok.imageUrl,
                listEntry = curated[tok.contractId]
            )
            val candidates = listOfNotNull(primary, fallback).distinct()
            assertTrue("Expected at least one image candidate for ${tok.contractId}", candidates.isNotEmpty())
            val resolvedOk = candidates.any { candidateUrl ->
                val (code, ct) = fetchImageContentType(candidateUrl)
                code == 200 && ct.startsWith("image/")
            }
            assertTrue(
                "Expected at least one HTTP 200 image/* URL for ${tok.ticker.ifBlank { tok.contractId }}, checked $candidates",
                resolvedOk
            )
        }
    }
}

