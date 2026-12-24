package com.example.network.kaspa

import com.example.network.CryptoUtils
import com.example.network.KaspaWalletService
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigInteger
import java.util.concurrent.ConcurrentHashMap

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Kcc20TransferStallFixTest {

    private val ownerA = "11".repeat(32)
    private val ownerB = "22".repeat(32)
    private val covA = "cbe213cecb9e943edaa31a85a697e8174c7338bbd5d2a38ef94db20b53f7ea44"

    private fun hex(b: ByteArray): String = KbKcc20ScriptCodec.bytesToHex(b)
    private fun unhex(s: String): ByteArray = KbKcc20ScriptCodec.hexToBytes(s)

    @Before
    fun setUp() {
        Kcc20NoteScanner.clearCache()
    }

    @After
    fun tearDown() {
        Kcc20NoteScanner.clearCache()
    }

    @Test
    fun ownerlessRowsRejectedOnGlobalEndpointAndAcceptedOnAddressEndpoint() {
        val ownerlessRow = JSONObject()
            .put("txid", "aa".repeat(32))
            .put("index", 0)
            .put("amount", "500")
        assertFalse(
            "Global token-wide endpoint must reject ownerless rows to avoid probing other users' cells",
            Kcc20KasivoService.matchesWalletOwnerField(
                cellJson = ownerlessRow,
                walletPubKeyHex = ownerA,
                normalizedWalletAddress = "kaspa:qqexample",
                allowMissingOwner = false
            )
        )
        assertTrue(
            "Address-scoped endpoint may accept ownerless rows",
            Kcc20KasivoService.matchesWalletOwnerField(
                cellJson = ownerlessRow,
                walletPubKeyHex = ownerA,
                normalizedWalletAddress = "kaspa:qqexample",
                allowMissingOwner = true
            )
        )

        val ownedByA = JSONObject(ownerlessRow.toString()).put("owner", ownerA)
        val ownedByB = JSONObject(ownerlessRow.toString()).put("owner", ownerB)
        assertTrue(Kcc20KasivoService.matchesWalletOwnerField(ownedByA, ownerA, null, allowMissingOwner = false))
        assertFalse(Kcc20KasivoService.matchesWalletOwnerField(ownedByB, ownerA, null, allowMissingOwner = false))
    }

    @Test
    fun verifyCandidateCellsShortCircuitsOnceAmountCoveredAndCachesSpentOutpoints() = runBlocking {
        val baseProg = Kcc20ReferenceProtocol.pinnedRefProgram!!
        val service = Kcc20KasivoService()
        val pubA = unhex(ownerA)

        // Build 12 distinct candidates (2 batches of 8):
        // - Index 0: spent (not in node UTXO set) -> must be marked spent
        // - Index 1: 600 tokens (live)
        // - Index 2: 500 tokens (live) -> together 1100 >= required 1000
        // - Indices 3..11: live 100..900 tokens; indices 8..11 are in batch 2 and MUST NOT be queried
        val candidates = mutableListOf<Kcc20ReferenceProtocol.CandidateCell>()
        val utxosByAddr = HashMap<String, MutableList<Kcc20ReferenceProtocol.NodeUtxo>>()
        val batch2Addresses = HashSet<String>()

        for (i in 0 until 12) {
            val amount = when (i) {
                0 -> 900L
                1 -> 600L
                2 -> 500L
                else -> 100L + i
            }
            val prog = Kcc20ReferenceProtocol.programFor(
                Kcc20ReferenceProtocol.CellState(amount = BigInteger.valueOf(amount), owner = pubA),
                baseProg
            )
            val addr = Kcc20ReferenceProtocol.p2shAddress(prog, "kaspa")
            val txid = "%02x".format(i + 1).repeat(32)
            candidates += Kcc20ReferenceProtocol.CandidateCell(hex(prog), addr, txid, 0, 20_000_000L)
            if (i >= 8) {
                batch2Addresses += addr
            }
            if (i != 0) {
                utxosByAddr.getOrPut(addr) { mutableListOf() } +=
                    Kcc20ReferenceProtocol.NodeUtxo(txid, 0, 20_000_000L, covA)
            }
        }

        val queriedAddrs = ConcurrentHashMap.newKeySet<String>()
        val pieces = service.verifyCandidateCellsToSpendPieces(
            candidates = candidates,
            tokenId = covA,
            ownerPubKeyHex = ownerA,
            networkPrefix = "kaspa",
            utxosAt = { addr ->
                queriedAddrs.add(addr)
                utxosByAddr[addr].orEmpty()
            },
            requiredAmountBaseUnits = BigInteger.valueOf(1000L)
        )

        val spentTx0 = "%02x".format(1).repeat(32)
        assertTrue(
            "Outpoint absent from node UTXO set must be marked spent",
            Kcc20NoteScanner.isOutpointSpent(spentTx0, 0)
        )
        assertTrue(
            "Batch 2 cells must not be probed once batch 1 already covers requiredAmountBaseUnits",
            batch2Addresses.none { it in queriedAddrs }
        )
        val selected = KbKcc20StandardAssembler.selectMinimalSpendPieces(pieces, BigInteger.valueOf(1000L))
        assertTrue(selected.isNotEmpty())

        // Re-running verification with the spent candidate must skip node UTXO lookup completely
        var reProbeCalls = 0
        val secondRun = service.verifyCandidateCellsToSpendPieces(
            candidates = listOf(candidates[0]),
            tokenId = covA,
            ownerPubKeyHex = ownerA,
            networkPrefix = "kaspa",
            utxosAt = {
                reProbeCalls++
                emptyList()
            }
        )
        assertTrue(secondRun.isEmpty())
        assertEquals("Already-spent outpoint must be skipped before querying node", 0, reProbeCalls)
    }

    @Test
    fun pendingSwapMarksSpentInputOutpointsAndClearCacheResetsThem() {
        val kpA = CryptoUtils.deriveKaspaKeyPair(
            "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about",
            "kaspa"
        )
        try {
            val spentInputTxId = "ee".repeat(32)
            val baseProg = Kcc20ReferenceProtocol.pinnedRefProgram!!
            val nextA = listOf(Kcc20ReferenceProtocol.CellState(amount = BigInteger.valueOf(500L), owner = kpA.publicKeyBytes))
            val pMainA = Kcc20ReferenceProtocol.programFor(nextA[0], baseProg)
            val leaderSigHex = hex(Kcc20ReferenceProtocol.leaderScript(nextA, "41" + "11".repeat(64) + "01", pMainA))

            val pendingTxJson = JSONObject()
                .put("version", 1)
                .put(
                    "inputs",
                    JSONArray().put(
                        JSONObject()
                            .put("previousOutpoint", JSONObject().put("transactionId", spentInputTxId).put("index", 3))
                            .put("signatureScript", leaderSigHex)
                            .put("sequence", 0)
                            .put("sigOpCount", 0)
                            .put("computeBudget", 16)
                    )
                )
                .put(
                    "outputs",
                    JSONArray().put(
                        JSONObject()
                            .put("amount", "20000000")
                            .put("scriptPublicKey", JSONObject().put("version", 0).put("script", Kcc20ReferenceProtocol.p2shScript(pMainA)))
                            .put("covenant", JSONObject().put("authorizingInput", 0).put("covenantId", covA))
                    )
                )
                .put("lockTime", 0)
                .put("subnetworkId", KaspaTransactionEngine.DEFAULT_SUBNETWORK_ID)

            assertFalse(Kcc20NoteScanner.isOutpointSpent(spentInputTxId, 3))
            Kcc20NoteScanner.registerPendingSwapTransaction(
                txJsonString = pendingTxJson.toString(),
                walletAddress = kpA.kaspaAddress,
                walletPublicKeyHex = kpA.publicKeyHex,
                network = "mainnet"
            )
            assertTrue(
                "Spent input outpoint must be recorded immediately after local broadcast/registration",
                Kcc20NoteScanner.isOutpointSpent(spentInputTxId, 3)
            )

            Kcc20NoteScanner.clearCache()
            assertFalse(Kcc20NoteScanner.isOutpointSpent(spentInputTxId, 3))
        } finally {
            kpA.wipe()
        }
    }

    @Test
    fun walletCandidateEndpointsExcludeDeadKaspanetIoHosts() {
        val walletService = KaspaWalletService()
        val mainnet = walletService.getCandidateEndpoints("kaspa:qqexample", "Kaspa Mainnet")
        val tn10 = walletService.getCandidateEndpoints("kaspatest:qqexample", "Kaspa Testnet 10")
        val tn11 = walletService.getCandidateEndpoints("kaspatest:qqexample", "Kaspa Testnet 11")

        assertEquals(listOf("https://kaspire.kaslab.space/api"), mainnet)
        assertEquals(listOf("https://api-tn10.kaspa.org"), tn10)
        assertEquals(listOf("https://api-tn11.kaspa.org"), tn11)
        assertTrue((mainnet + tn10 + tn11).none { it.contains("kaspanet.io", ignoreCase = true) })
    }
}
