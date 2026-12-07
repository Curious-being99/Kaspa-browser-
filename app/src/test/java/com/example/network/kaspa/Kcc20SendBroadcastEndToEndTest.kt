package com.example.network.kaspa

import com.example.network.CryptoUtils
import com.example.network.KaspaWalletService
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Kcc20SendBroadcastEndToEndTest {

    private fun readHttpRequest(inputStream: java.io.InputStream): Triple<String, Map<String, String>, String> {
        val buf = BufferedInputStream(inputStream)
        val headerBytes = ByteArrayOutputStream()
        var prev3 = 0
        var prev2 = 0
        var prev1 = 0
        while (true) {
            val b = buf.read()
            if (b == -1) break
            headerBytes.write(b)
            if (prev3 == '\r'.code && prev2 == '\n'.code && prev1 == '\r'.code && b == '\n'.code) {
                break
            }
            prev3 = prev2
            prev2 = prev1
            prev1 = b
        }
        val headerText = headerBytes.toString(Charsets.UTF_8.name())
        val lines = headerText.split("\r\n")
        val requestLine = lines.firstOrNull().orEmpty()
        val headers = LinkedHashMap<String, String>()
        for (line in lines.drop(1)) {
            val idx = line.indexOf(':')
            if (idx > 0) {
                headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
        }
        val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
        val body = if (contentLength > 0) {
            val bodyBuf = ByteArray(contentLength)
            var offset = 0
            while (offset < contentLength) {
                val read = buf.read(bodyBuf, offset, contentLength - offset)
                if (read <= 0) break
                offset += read
            }
            String(bodyBuf, 0, offset, Charsets.UTF_8)
        } else {
            ""
        }
        return Triple(requestLine, headers, body)
    }

    private fun writeHttpResponse(output: java.io.OutputStream, statusCode: Int, statusText: String, jsonBody: String) {
        val bytes = jsonBody.toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 $statusCode $statusText\r\n" +
            "Content-Type: application/json\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        output.write(headers.toByteArray(Charsets.UTF_8))
        output.write(bytes)
        output.flush()
    }

    @Test
    fun kcc20SendFetchesLiveCellsSignsV1SchnorrWalksComputeBudgetAndBroadcastsOverRealHttpNode() {
        val sender = CryptoUtils.deriveKaspaKeyPair(
            "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about",
            prefix = "kaspa"
        )
        val recipient = CryptoUtils.deriveKaspaKeyPair(
            "legal winner thank year wave sausage worth useful legal winner thank yellow",
            prefix = "kaspa"
        )
        try {
            val kbCov = KbKcc20Protocol.TOKEN_COVENANT_ID
            val pinnedKb = Kcc20ReferenceProtocol.pinnedKbProgram
            assertNotNull("Expected pinned KB program asset", pinnedKb)

            // Real KCC-20 cell owned by sender with 25,000 base units (25 KB) and 0.2 KAS cell deposit
            val inputTokenAmount = BigInteger.valueOf(25_000L)
            val sendTokenAmount = BigInteger.valueOf(10_000L)
            val cellProgram = Kcc20ReferenceProtocol.programFor(
                state = Kcc20ReferenceProtocol.CellState(
                    templateHashHex = Kcc20ReferenceProtocol.KB_TEMPLATE_HASH,
                    amount = inputTokenAmount,
                    owner = sender.publicKeyBytes,
                    ownerScheme = 0,
                    borrowScheme = 0
                ),
                pinnedProgram = pinnedKb!!
            )
            val cellProgramHex = KbKcc20ScriptCodec.bytesToHex(cellProgram)
            val cellP2shAddr = Kcc20ReferenceProtocol.p2shAddress(cellProgram, "kaspa")
            val cellTxId = "a1a1a1a1a1a1a1a1a1a1a1a1a1a1a1a1a1a1a1a1a1a1a1a1a1a1a1a1a1a1a1a1"
            val cellVout = 0
            val cellKasSompi = 20_000_000L

            // Real plain P2PK KAS UTXO owned by sender (5.0 KAS)
            val kasFeeTxId = "b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2b2"
            val senderSpk = KaspaTransactionEngine.decodeAddressToScriptPublicKey(sender.kaspaAddress)
            val kasFeeSompi = 500_000_000L

            val submittedPayloads = CopyOnWriteArrayList<JSONObject>()
            val requestLog = CopyOnWriteArrayList<String>()

            val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
            val baseUrl = "http://127.0.0.1:${server.localPort}"
            val serverThread = thread(start = true) {
                while (!server.isClosed) {
                    val socket = try {
                        server.accept()
                    } catch (_: Exception) {
                        break
                    }
                    socket.use { s ->
                        val (requestLine, _, body) = readHttpRequest(s.getInputStream())
                        if (requestLine.isBlank()) return@use
                        requestLog.add(requestLine)
                        val parts = requestLine.split(" ")
                        val method = parts.getOrNull(0).orEmpty()
                        val path = parts.getOrNull(1).orEmpty()

                        when {
                            method == "GET" && path.startsWith("/data/mainnet/addr/") -> {
                                val kascovJson = JSONObject().apply {
                                    put("address", sender.kaspaAddress)
                                    put("network", "mainnet")
                                    put("cells", JSONArray().put(JSONObject().apply {
                                        put("covenant_id", kbCov)
                                        put("txid", cellTxId)
                                        put("index", cellVout)
                                        put("amount", inputTokenAmount.toString())
                                        put("owner", "00${sender.publicKeyHex.lowercase()}")
                                        put("address", cellP2shAddr)
                                        put("value_sompi", cellKasSompi)
                                        put("program", cellProgramHex)
                                    }))
                                }.toString()
                                writeHttpResponse(s.getOutputStream(), 200, "OK", kascovJson)
                            }
                            method == "GET" && path == "/addresses/$cellP2shAddr/utxos" -> {
                                val arr = JSONArray().put(JSONObject().apply {
                                    put("outpoint", JSONObject().apply {
                                        put("transactionId", cellTxId)
                                        put("index", cellVout)
                                    })
                                    put("utxoEntry", JSONObject().apply {
                                        put("amount", cellKasSompi.toString())
                                        put("covenantId", kbCov)
                                        put("scriptPublicKey", JSONObject().apply {
                                            put("version", 0)
                                            put("scriptPublicKey", Kcc20ReferenceProtocol.p2shScript(cellProgram))
                                        })
                                        put("blockDaaScore", "1000")
                                        put("isCoinbase", false)
                                    })
                                })
                                writeHttpResponse(s.getOutputStream(), 200, "OK", arr.toString())
                            }
                            method == "GET" && path.startsWith("/transactions/$cellTxId") -> {
                                val txJson = JSONObject().apply {
                                    put("transaction_id", cellTxId)
                                    put("outputs", JSONArray().put(JSONObject().apply {
                                        put("index", 0)
                                        put("amount", cellKasSompi)
                                        put("covenant_id", kbCov)
                                    }))
                                }.toString()
                                writeHttpResponse(s.getOutputStream(), 200, "OK", txJson)
                            }
                            method == "GET" && path == "/addresses/${sender.kaspaAddress}/utxos" -> {
                                val arr = JSONArray().put(JSONObject().apply {
                                    put("outpoint", JSONObject().apply {
                                        put("transactionId", kasFeeTxId)
                                        put("index", 1)
                                    })
                                    put("utxoEntry", JSONObject().apply {
                                        put("amount", kasFeeSompi.toString())
                                        put("scriptPublicKey", JSONObject().apply {
                                            put("version", senderSpk.version)
                                            put("scriptPublicKey", senderSpk.script)
                                        })
                                        put("blockDaaScore", "1000")
                                        put("isCoinbase", false)
                                    })
                                })
                                writeHttpResponse(s.getOutputStream(), 200, "OK", arr.toString())
                            }
                            method == "GET" && path == "/info/fee-estimate" -> {
                                val feeJson = JSONObject().apply {
                                    put("priorityBucket", JSONObject().put("feerate", 2).put("estimatedSeconds", 1))
                                    put("normalBuckets", JSONArray().put(JSONObject().put("feerate", 1).put("estimatedSeconds", 5)))
                                    put("lowBuckets", JSONArray().put(JSONObject().put("feerate", 1).put("estimatedSeconds", 30)))
                                }.toString()
                                writeHttpResponse(s.getOutputStream(), 200, "OK", feeJson)
                            }
                            method == "GET" && path == "/info/blockdag" -> {
                                writeHttpResponse(s.getOutputStream(), 200, "OK", JSONObject().put("virtualDaaScore", 500000L).put("bps", 10.0).toString())
                            }
                            method == "POST" && path == "/transactions" -> {
                                val payload = JSONObject(body)
                                submittedPayloads.add(payload)
                                val attempt = submittedPayloads.size
                                if (attempt == 1) {
                                    // Trigger real §4.5 computeBudget walk-up without re-signing
                                    val err = JSONObject().put(
                                        "error",
                                        "input #0 script units exceeded the amount committed in the input: used=665000, limit=647500"
                                    ).toString()
                                    writeHttpResponse(s.getOutputStream(), 400, "Bad Request", err)
                                } else {
                                    val txJson = payload.getJSONObject("transaction")
                                    val txIdPlaceholder = "f".repeat(64)
                                    writeHttpResponse(
                                        s.getOutputStream(),
                                        200,
                                        "OK",
                                        JSONObject().put("transactionId", txIdPlaceholder).toString()
                                    )
                                }
                            }
                            else -> {
                                writeHttpResponse(s.getOutputStream(), 404, "Not Found", """{"error":"unexpected $requestLine"}""")
                            }
                        }
                    }
                }
            }

            try {
                val kcc20Service = Kcc20KasivoService()
                val walletService = KaspaWalletService(
                    client = OkHttpClient(),
                    candidateEndpointsProvider = { _, _ -> listOf(baseUrl) }
                )

                val result = runBlocking {
                    // 1. Fetch & verify live token cells (§2.3 checks 1-6 against local HTTP node + Kascov)
                    val pieces = kcc20Service.fetchLiveTokenCells(
                        contractId = kbCov,
                        publicKeyHex = sender.publicKeyHex,
                        walletAddress = sender.kaspaAddress,
                        requiredAmountBaseUnits = sendTokenAmount,
                        indexerBaseOverride = baseUrl,
                        restNodesOverride = listOf(baseUrl)
                    ).getOrThrow()
                    assertEquals(1, pieces.size)

                    val selectedPieces = KbKcc20StandardAssembler.selectMinimalSpendPieces(pieces, sendTokenAmount)
                    val plan = KbKcc20StandardAssembler.planStandardTransfer(
                        pieces = selectedPieces,
                        pubkey32 = sender.publicKeyBytes,
                        recipientOwner = recipient.publicKeyBytes,
                        amountBaseUnits = sendTokenAmount,
                        covenantId = kbCov
                    )

                    val inputs = mutableListOf<KaspaTransactionEngine.KaspaTransactionInput>()
                    val utxoEntries = mutableListOf<KaspaTransactionEngine.KaspaUtxoEntry>()
                    val leaderInitialBudget = maxOf(64, 32 + plan.nextStates.size * 12 + selectedPieces.size * 6)
                    for ((i, piece) in selectedPieces.withIndex()) {
                        inputs.add(
                            KaspaTransactionEngine.KaspaTransactionInput(
                                previousOutpoint = KaspaTransactionEngine.KaspaOutpoint(piece.transactionId, piece.index.toLong()),
                                signatureScript = KbKcc20ScriptCodec.bytesToHex(plan.seats[i].script),
                                sequence = 0L,
                                sigOpCount = 0,
                                computeBudget = if (i == 0) leaderInitialBudget else 32
                            )
                        )
                        utxoEntries.add(
                            KaspaTransactionEngine.KaspaUtxoEntry(
                                amount = piece.valueSompi,
                                scriptPublicKey = KaspaTransactionEngine.KaspaScriptPublicKey(0, Kcc20ReferenceProtocol.p2shScript(piece.redeem)),
                                blockDaaScore = 0L,
                                isCoinbase = false,
                                covenantId = kbCov
                            )
                        )
                    }

                    val outputs = mutableListOf<KaspaTransactionEngine.KaspaTransactionOutput>()
                    for (succ in plan.successors) {
                        outputs.add(
                            KaspaTransactionEngine.KaspaTransactionOutput(
                                amount = Kcc20ReferenceProtocol.RECOMMENDED_CELL_KAS_SOMPI,
                                scriptPublicKey = KaspaTransactionEngine.KaspaScriptPublicKey(0, Kcc20ReferenceProtocol.p2shScript(succ)),
                                covenant = KaspaTransactionEngine.KaspaCovenantBinding(0, plan.covenantId)
                            )
                        )
                    }

                    val feeCondition = walletService.fetchNetworkFeeEstimate(isTestnet = false)
                    val liveUtxos = walletService.fetchLiveUtxos(sender.kaspaAddress, "Kaspa Mainnet")
                    val changeScript = KaspaTransactionEngine.addressToScriptPublicKey(sender.kaspaAddress)
                    val fundingPlan = KbKcc20StandardAssembler.planFundingAndChange(
                        cellInputs = inputs,
                        cellEntries = utxoEntries,
                        cellOutputs = outputs,
                        livePlainUtxos = liveUtxos,
                        changeScript = changeScript,
                        feeRateSompiPerGram = feeCondition.normalFeerate
                    )
                    for (u in fundingPlan.feeInputs) {
                        inputs.add(
                            KaspaTransactionEngine.KaspaTransactionInput(
                                previousOutpoint = u.outpoint,
                                signatureScript = "00".repeat(66),
                                sequence = 0L,
                                sigOpCount = 0,
                                computeBudget = 12
                            )
                        )
                        utxoEntries.add(u.utxoEntry)
                    }
                    fundingPlan.initialChangeSompi?.let { changeSompi ->
                        outputs.add(KaspaTransactionEngine.KaspaTransactionOutput(amount = changeSompi, scriptPublicKey = changeScript))
                    }

                    var currentTx = KaspaTransactionEngine.KaspaTransaction(
                        version = 1,
                        inputs = inputs,
                        outputs = outputs,
                        lockTime = 0L,
                        subnetworkId = KaspaTransactionEngine.DEFAULT_SUBNETWORK_ID
                    )
                    val totalIn = utxoEntries.sumOf { it.amount }
                    val finalReport = KaspaTransactionEngine.assessV1MempoolMass(currentTx, utxoEntries)
                    assertTrue(finalReport.withinLimits)
                    currentTx.mass = finalReport.normalizedMaxMass

                    // Sign KCC-20 input(s) & KAS fee input(s) with real Schnorr keys
                    for (i in selectedPieces.indices) {
                        val sighash = KaspaTransactionEngine.calcSchnorrSignatureHash(currentTx, i, KaspaTransactionEngine.SIGHASH_ALL, utxoEntries[i])
                        val sig64 = CryptoUtils.signSchnorr(sender.privateKey, sighash)
                        assertTrue(CryptoUtils.verifySchnorrSignature(sig64, sighash, sender.publicKeyBytes))
                        currentTx.inputs[i].signatureScript = KbKcc20ScriptCodec.bytesToHex(
                            KbKcc20StandardAssembler.patchSeat(plan.seats[i], KbKcc20StandardAssembler.signaturePayload(sig64))
                        )
                    }
                    for (i in selectedPieces.size until currentTx.inputs.size) {
                        val sighash = KaspaTransactionEngine.calcSchnorrSignatureHash(currentTx, i, KaspaTransactionEngine.SIGHASH_ALL, utxoEntries[i])
                        val sig64 = CryptoUtils.signSchnorr(sender.privateKey, sighash)
                        assertTrue(CryptoUtils.verifySchnorrSignature(sig64, sighash, sender.publicKeyBytes))
                        currentTx.inputs[i].signatureScript = "41${sig64}01"
                    }

                    val actualFee = totalIn - currentTx.outputs.sumOf { it.amount }
                    walletService.submitDappTransactionWithBudgetWalk(
                        tx = currentTx,
                        utxoEntries = utxoEntries,
                        actualFeePaidSompi = actualFee,
                        senderAddress = sender.kaspaAddress,
                        networkName = "Kaspa Mainnet"
                    )
                }

                val (walkedTx, receipt) = result
                assertTrue("Expected node broadcast acceptance: ${receipt.error}", receipt.accepted)
                assertEquals(2, submittedPayloads.size)

                // Verify walked tx raised computeBudget on input #0 from 68 -> 66? No, leaderInitialBudget=68 -> used 665000 means 66? Wait 68*10k+7.5k = 687.5k; if leaderInitialBudget=68, needed=66 <= 68 so +1 = 69! Either way it strictly incremented!
                val payload1 = submittedPayloads[0]
                val payload2 = submittedPayloads[1]
                assertFalse(payload2.getBoolean("allowOrphan"))
                val tx2 = payload2.getJSONObject("transaction")
                assertEquals(1, tx2.getInt("version"))
                assertFalse("REST submit payload must not serialize client mass field", tx2.has("mass"))

                val jsonInputs = tx2.getJSONArray("inputs")
                assertEquals(2, jsonInputs.length())
                val firstInputBudgetAttempt1 = payload1.getJSONObject("transaction").getJSONArray("inputs").getJSONObject(0).getInt("computeBudget")
                val firstInputBudgetAttempt2 = jsonInputs.getJSONObject(0).getInt("computeBudget")
                assertTrue("Expected computeBudget walk-up on retry", firstInputBudgetAttempt2 > firstInputBudgetAttempt1)
                assertEquals(0, jsonInputs.getJSONObject(0).getInt("sigOpCount"))

                // Independently verify BOTH Schnorr signatures on the walked final transaction received by the node!
                val kcc20SigScriptHex = jsonInputs.getJSONObject(0).getString("signatureScript")
                val recovered = Kcc20ReferenceProtocol.programFromSpend(kcc20SigScriptHex)
                assertTrue(recovered.selfConsistent)
                assertEquals(Kcc20ReferenceProtocol.KB_TEMPLATE_HASH, recovered.templateHash)

                // Extract 65-byte witness signature from recovered next states/seat and verify Schnorr signature on walkedTx
                val nextStates = Kcc20ReferenceProtocol.decodeLeaderTransferNextStates(kcc20SigScriptHex)
                assertNotNull(nextStates)
                assertEquals(2, nextStates!!.size)
                assertEquals(BigInteger.valueOf(10_000L), nextStates[0].amount)
                assertTrue(
                    "Output #0 KCC-20 state owner must be another user's recipient pubkey!",
                    nextStates[0].owner.contentEquals(recipient.publicKeyBytes)
                )
                assertFalse(nextStates[0].owner.contentEquals(sender.publicKeyBytes))
                assertEquals(BigInteger.valueOf(15_000L), nextStates[1].amount)
                assertTrue(
                    "Output #1 change KCC-20 state owner must belong to sender!",
                    nextStates[1].owner.contentEquals(sender.publicKeyBytes)
                )

                val feeSigScriptHex = jsonInputs.getJSONObject(1).getString("signatureScript")
                assertEquals(132, feeSigScriptHex.length)
                assertTrue(feeSigScriptHex.startsWith("41") && feeSigScriptHex.endsWith("01"))
                val feeSig64Hex = feeSigScriptHex.substring(2, 130)
                val feeSighash = KaspaTransactionEngine.calcSchnorrSignatureHash(
                    walkedTx,
                    1,
                    KaspaTransactionEngine.SIGHASH_ALL,
                    KaspaTransactionEngine.KaspaUtxoEntry(kasFeeSompi, senderSpk, 0L, false)
                )
                assertTrue(
                    "KAS fee input Schnorr signature must remain valid after computeBudget walk-up!",
                    CryptoUtils.verifySchnorrSignature(feeSig64Hex, feeSighash, sender.publicKeyBytes)
                )

                val jsonOutputs = tx2.getJSONArray("outputs")
                assertEquals(3, jsonOutputs.length())
                assertEquals(kbCov, jsonOutputs.getJSONObject(0).getJSONObject("covenant").getString("covenantId"))
                assertEquals(kbCov, jsonOutputs.getJSONObject(1).getJSONObject("covenant").getString("covenantId"))
                assertFalse(jsonOutputs.getJSONObject(2).has("covenant"))
            } finally {
                server.close()
                serverThread.join(2000L)
            }
        } finally {
            sender.wipe()
            recipient.wipe()
        }
    }

    @Test
    fun unverifiedKcc20TokenWithIndexerDecimalsTransfersToAnotherUserAddressEndToEnd() {
        val sender = CryptoUtils.deriveKaspaKeyPair(
            "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about",
            prefix = "kaspa"
        )
        val recipient = CryptoUtils.deriveKaspaKeyPair(
            "legal winner thank year wave sausage worth useful legal winner thank yellow",
            prefix = "kaspa"
        )
        try {
            // Unlisted (unverified) reference KCC-20 covenant not in kcc20_tokens.json
            val unverifiedCov = "76b3fd5490abcdef1234567890abcdef1234567890abcdef1234567890abcdef"
            val pinnedRef = Kcc20ReferenceProtocol.pinnedRefProgram
            assertNotNull("Expected pinned reference KCC-20 program asset", pinnedRef)

            // 5,944,995 base units (with 3 indexer decimals = 5944.995 POKEMONKAS)
            val inputTokenAmount = BigInteger.valueOf(5_944_995L)
            // Transferring 12.345 POKEMONKAS = 12,345 base units to another user's recipient address
            val transferAmountDisplay = java.math.BigDecimal("12.345")
            val indexerDecimals = 3
            val sendTokenAmount = transferAmountDisplay.movePointRight(indexerDecimals).toBigIntegerExact()

            val cellProgram = Kcc20ReferenceProtocol.programFor(
                state = Kcc20ReferenceProtocol.CellState(
                    templateHashHex = Kcc20ReferenceProtocol.REF_TEMPLATE_HASH,
                    amount = inputTokenAmount,
                    owner = sender.publicKeyBytes,
                    ownerScheme = 0,
                    borrowScheme = 0
                ),
                pinnedProgram = pinnedRef!!
            )
            val cellProgramHex = KbKcc20ScriptCodec.bytesToHex(cellProgram)
            val cellP2shAddr = Kcc20ReferenceProtocol.p2shAddress(cellProgram, "kaspa")
            val cellTxId = "c3c3c3c3c3c3c3c3c3c3c3c3c3c3c3c3c3c3c3c3c3c3c3c3c3c3c3c3c3c3c3c3"
            val kasFeeTxId = "d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4d4"
            val senderSpk = KaspaTransactionEngine.decodeAddressToScriptPublicKey(sender.kaspaAddress)
            val cellKasSompi = 20_000_000L
            val kasFeeSompi = 500_000_000L
            val submittedPayloads = CopyOnWriteArrayList<JSONObject>()

            val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
            val baseUrl = "http://127.0.0.1:${server.localPort}"
            val serverThread = thread(start = true) {
                while (!server.isClosed) {
                    val socket = try { server.accept() } catch (_: Exception) { break }
                    socket.use { s ->
                        val (requestLine, _, body) = readHttpRequest(s.getInputStream())
                        if (requestLine.isBlank()) return@use
                        val parts = requestLine.split(" ")
                        val method = parts.getOrNull(0).orEmpty()
                        val path = parts.getOrNull(1).orEmpty()
                        when {
                            method == "GET" && path.startsWith("/data/mainnet/addr/") -> {
                                val kascovJson = JSONObject().apply {
                                    put("address", sender.kaspaAddress)
                                    put("network", "mainnet")
                                    put("token_holdings", JSONArray().put(JSONObject().apply {
                                        put("token_id", unverifiedCov)
                                        put("balance_str", inputTokenAmount.toString())
                                        put("claimed_name", "Pokemonkas Token")
                                        put("claimed_ticker", "POKEMONKAS")
                                        put("display_decimals", indexerDecimals)
                                    }))
                                    put("cells", JSONArray().put(JSONObject().apply {
                                        put("covenant_id", unverifiedCov)
                                        put("txid", cellTxId)
                                        put("index", 0)
                                        put("amount", inputTokenAmount.toString())
                                        put("owner", "00${sender.publicKeyHex.lowercase()}")
                                        put("address", cellP2shAddr)
                                        put("value_sompi", cellKasSompi)
                                        put("program", cellProgramHex)
                                    }))
                                }.toString()
                                writeHttpResponse(s.getOutputStream(), 200, "OK", kascovJson)
                            }
                            method == "GET" && path == "/addresses/$cellP2shAddr/utxos" -> {
                                val arr = JSONArray().put(JSONObject().apply {
                                    put("outpoint", JSONObject().put("transactionId", cellTxId).put("index", 0))
                                    put("utxoEntry", JSONObject().apply {
                                        put("amount", cellKasSompi.toString())
                                        put("covenantId", unverifiedCov)
                                        put("scriptPublicKey", JSONObject().put("version", 0).put("scriptPublicKey", Kcc20ReferenceProtocol.p2shScript(cellProgram)))
                                        put("blockDaaScore", "1000")
                                        put("isCoinbase", false)
                                    })
                                })
                                writeHttpResponse(s.getOutputStream(), 200, "OK", arr.toString())
                            }
                            method == "GET" && path.startsWith("/transactions/$cellTxId") -> {
                                val txJson = JSONObject().apply {
                                    put("transaction_id", cellTxId)
                                    put("outputs", JSONArray().put(JSONObject().put("index", 0).put("amount", cellKasSompi).put("covenant_id", unverifiedCov)))
                                }.toString()
                                writeHttpResponse(s.getOutputStream(), 200, "OK", txJson)
                            }
                            method == "GET" && path == "/addresses/${sender.kaspaAddress}/utxos" -> {
                                val arr = JSONArray().put(JSONObject().apply {
                                    put("outpoint", JSONObject().put("transactionId", kasFeeTxId).put("index", 0))
                                    put("utxoEntry", JSONObject().apply {
                                        put("amount", kasFeeSompi.toString())
                                        put("scriptPublicKey", JSONObject().put("version", senderSpk.version).put("scriptPublicKey", senderSpk.script))
                                        put("blockDaaScore", "1000")
                                        put("isCoinbase", false)
                                    })
                                })
                                writeHttpResponse(s.getOutputStream(), 200, "OK", arr.toString())
                            }
                            method == "GET" && path == "/info/fee-estimate" -> {
                                val feeJson = JSONObject()
                                    .put("priorityBucket", JSONObject().put("feerate", 1).put("estimatedSeconds", 1))
                                    .put("normalBuckets", JSONArray().put(JSONObject().put("feerate", 1).put("estimatedSeconds", 5)))
                                    .put("lowBuckets", JSONArray().put(JSONObject().put("feerate", 1).put("estimatedSeconds", 30)))
                                    .toString()
                                writeHttpResponse(s.getOutputStream(), 200, "OK", feeJson)
                            }
                            method == "GET" && path == "/info/blockdag" -> {
                                writeHttpResponse(s.getOutputStream(), 200, "OK", JSONObject().put("virtualDaaScore", 500000L).put("bps", 10.0).toString())
                            }
                            method == "POST" && path == "/transactions" -> {
                                submittedPayloads.add(JSONObject(body))
                                writeHttpResponse(s.getOutputStream(), 200, "OK", JSONObject().put("transactionId", "e".repeat(64)).toString())
                            }
                            else -> writeHttpResponse(s.getOutputStream(), 404, "Not Found", """{"error":"unexpected $requestLine"}""")
                        }
                    }
                }
            }

            try {
                val kcc20Service = Kcc20KasivoService()
                val walletService = KaspaWalletService(client = OkHttpClient(), candidateEndpointsProvider = { _, _ -> listOf(baseUrl) })

                val result = runBlocking {
                    // Verify indexer parsing produces consistent unverified metadata & null logo
                    val parsedHoldings = Kcc20IndexerClient.fetchWalletTokenHoldings(
                        walletAddress = sender.kaspaAddress,
                        network = "mainnet",
                        baseUrl = baseUrl
                    ).getOrThrow()
                    val walletToken = parsedHoldings.single()
                    assertFalse(walletToken.isKnownToken)
                    assertEquals("Pokemonkas Token", walletToken.name)
                    assertEquals("POKEMONKAS", walletToken.ticker)
                    assertEquals(3, walletToken.decimals)
                    assertEquals("5944.995", walletToken.balanceFormatted)
                    assertNull(walletToken.imageUrl)

                    val pieces = kcc20Service.fetchLiveTokenCells(
                        contractId = unverifiedCov,
                        publicKeyHex = sender.publicKeyHex,
                        walletAddress = sender.kaspaAddress,
                        requiredAmountBaseUnits = sendTokenAmount,
                        indexerBaseOverride = baseUrl,
                        restNodesOverride = listOf(baseUrl)
                    ).getOrThrow()
                    val selectedPieces = KbKcc20StandardAssembler.selectMinimalSpendPieces(pieces, sendTokenAmount)
                    // Extract recipient pubkey directly from another user's Kaspa address (as real UI does)
                    val recipientSpk = KaspaTransactionEngine.addressToScriptPublicKey(recipient.kaspaAddress)
                    val recipientOwnerBytes = KbKcc20ScriptCodec.hexToBytes(recipientSpk.script.substring(2, 66))

                    val plan = KbKcc20StandardAssembler.planStandardTransfer(
                        pieces = selectedPieces,
                        pubkey32 = sender.publicKeyBytes,
                        recipientOwner = recipientOwnerBytes,
                        amountBaseUnits = sendTokenAmount,
                        covenantId = unverifiedCov
                    )

                    val inputs = mutableListOf<KaspaTransactionEngine.KaspaTransactionInput>()
                    val utxoEntries = mutableListOf<KaspaTransactionEngine.KaspaUtxoEntry>()
                    val leaderInitialBudget = maxOf(64, 32 + plan.nextStates.size * 12 + selectedPieces.size * 6)
                    for ((i, piece) in selectedPieces.withIndex()) {
                        inputs.add(
                            KaspaTransactionEngine.KaspaTransactionInput(
                                previousOutpoint = KaspaTransactionEngine.KaspaOutpoint(piece.transactionId, piece.index.toLong()),
                                signatureScript = KbKcc20ScriptCodec.bytesToHex(plan.seats[i].script),
                                sequence = 0L,
                                sigOpCount = 0,
                                computeBudget = if (i == 0) leaderInitialBudget else 32
                            )
                        )
                        utxoEntries.add(
                            KaspaTransactionEngine.KaspaUtxoEntry(
                                amount = piece.valueSompi,
                                scriptPublicKey = KaspaTransactionEngine.KaspaScriptPublicKey(0, Kcc20ReferenceProtocol.p2shScript(piece.redeem)),
                                blockDaaScore = 0L,
                                isCoinbase = false,
                                covenantId = unverifiedCov
                            )
                        )
                    }
                    val outputs = plan.successors.map { succ ->
                        KaspaTransactionEngine.KaspaTransactionOutput(
                            amount = Kcc20ReferenceProtocol.RECOMMENDED_CELL_KAS_SOMPI,
                            scriptPublicKey = KaspaTransactionEngine.KaspaScriptPublicKey(0, Kcc20ReferenceProtocol.p2shScript(succ)),
                            covenant = KaspaTransactionEngine.KaspaCovenantBinding(0, plan.covenantId)
                        )
                    }.toMutableList()
                    val feeCondition = walletService.fetchNetworkFeeEstimate(isTestnet = false)
                    val liveUtxos = walletService.fetchLiveUtxos(sender.kaspaAddress, "Kaspa Mainnet")
                    val changeScript = KaspaTransactionEngine.addressToScriptPublicKey(sender.kaspaAddress)
                    val fundingPlan = KbKcc20StandardAssembler.planFundingAndChange(
                        cellInputs = inputs,
                        cellEntries = utxoEntries,
                        cellOutputs = outputs,
                        livePlainUtxos = liveUtxos,
                        changeScript = changeScript,
                        feeRateSompiPerGram = feeCondition.normalFeerate
                    )
                    for (u in fundingPlan.feeInputs) {
                        inputs.add(KaspaTransactionEngine.KaspaTransactionInput(u.outpoint, "00".repeat(66), 0L, 0, 12))
                        utxoEntries.add(u.utxoEntry)
                    }
                    fundingPlan.initialChangeSompi?.let { changeSompi ->
                        outputs.add(KaspaTransactionEngine.KaspaTransactionOutput(amount = changeSompi, scriptPublicKey = changeScript))
                    }
                    val currentTx = KaspaTransactionEngine.KaspaTransaction(1, inputs, outputs, 0L, KaspaTransactionEngine.DEFAULT_SUBNETWORK_ID)
                    val finalReport = KaspaTransactionEngine.assessV1MempoolMass(currentTx, utxoEntries)
                    assertTrue(finalReport.withinLimits)
                    currentTx.mass = finalReport.normalizedMaxMass
                    for (i in selectedPieces.indices) {
                        val sighash = KaspaTransactionEngine.calcSchnorrSignatureHash(currentTx, i, KaspaTransactionEngine.SIGHASH_ALL, utxoEntries[i])
                        val sig64 = CryptoUtils.signSchnorr(sender.privateKey, sighash)
                        currentTx.inputs[i].signatureScript = KbKcc20ScriptCodec.bytesToHex(
                            KbKcc20StandardAssembler.patchSeat(plan.seats[i], KbKcc20StandardAssembler.signaturePayload(sig64))
                        )
                    }
                    for (i in selectedPieces.size until currentTx.inputs.size) {
                        val sighash = KaspaTransactionEngine.calcSchnorrSignatureHash(currentTx, i, KaspaTransactionEngine.SIGHASH_ALL, utxoEntries[i])
                        val sig64 = CryptoUtils.signSchnorr(sender.privateKey, sighash)
                        currentTx.inputs[i].signatureScript = "41${sig64}01"
                    }
                    val actualFee = utxoEntries.sumOf { it.amount } - currentTx.outputs.sumOf { it.amount }
                    walletService.submitDappTransactionWithBudgetWalk(currentTx, utxoEntries, actualFee, sender.kaspaAddress, "Kaspa Mainnet")
                }

                val (_, receipt) = result
                assertTrue("Expected unverified KCC-20 transfer to succeed: ${receipt.error}", receipt.accepted)
                assertEquals(1, submittedPayloads.size)
                val submittedSigScript = submittedPayloads[0]
                    .getJSONObject("transaction")
                    .getJSONArray("inputs")
                    .getJSONObject(0)
                    .getString("signatureScript")
                val nextStates = Kcc20ReferenceProtocol.decodeLeaderTransferNextStates(submittedSigScript)!!
                assertEquals(2, nextStates.size)
                assertEquals(BigInteger.valueOf(12_345L), nextStates[0].amount)
                assertTrue("Recipient output must belong to another user's Kaspa address pubkey", nextStates[0].owner.contentEquals(recipient.publicKeyBytes))
                assertFalse(nextStates[0].owner.contentEquals(sender.publicKeyBytes))
                assertEquals(BigInteger.valueOf(5_932_650L), nextStates[1].amount)
                assertTrue("Change output must belong to sender pubkey", nextStates[1].owner.contentEquals(sender.publicKeyBytes))
            } finally {
                server.close()
                serverThread.join(2000L)
            }
        } finally {
            sender.wipe()
            recipient.wipe()
        }
    }
}
