package com.example.dapp

import com.example.network.CryptoUtils
import com.example.network.kaspa.KaspaTransactionEngine
import com.example.network.kaspa.Kcc20NoteScanner
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DappPsktTransactionTest {
    private val privateKey = BigInteger.ONE
    private val publicKeyHex = CryptoUtils.to32ByteArray(CryptoUtils.pointMultiply(privateKey).x)
        .joinToString("") { "%02x".format(it) }

    /** Build a real pinned KCC-20 cell; arbitrary scripts containing a pubkey are not valid ownership proofs. */
    private fun validKcc20RedeemScript(amount: Long = 1L): String {
        val baseProgram = com.example.network.kaspa.Kcc20ReferenceProtocol.pinnedRefProgram
            ?: error("Pinned KCC-20 reference program is unavailable in unit-test resources")
        val state = com.example.network.kaspa.Kcc20ReferenceProtocol.CellState(
            amount = BigInteger.valueOf(amount),
            owner = CryptoUtils.hexToBytes(publicKeyHex)
        )
        return com.example.network.kaspa.Kcc20ReferenceProtocol.programFor(state, baseProgram)
            .joinToString("") { "%02x".format(it) }
    }

    private fun transactionJson(nested: Boolean = false, covenantSigScript: String = "51"): String {
        val userScript = "20" + publicKeyHex + "ac"
        val covenantScript = "aa20" + "11".repeat(32) + "87"
        val inputs = JSONArray()
            .put(JSONObject()
                .put("previousOutpoint", JSONObject().put("transactionId", "01".repeat(32)).put("index", 0))
                .put("signatureScript", "")
                .put("sequence", 0)
                .put("sigOpCount", 1)
                .put("utxoEntry", JSONObject().put("amount", "10000000").put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript)).put("blockDaaScore", "1").put("isCoinbase", false)))
            .put(JSONObject()
                .put("previousOutpoint", JSONObject().put("transactionId", "02".repeat(32)).put("index", 1))
                .put("signatureScript", covenantSigScript)
                .put("sequence", 0)
                .put("sigOpCount", 0)
                .put("utxoEntry", JSONObject().put("amount", "10000000").put("scriptPublicKey", JSONObject().put("version", 0).put("script", covenantScript)).put("blockDaaScore", "1").put("isCoinbase", false)))
        val outputs = JSONArray()
            .put(JSONObject().put("amount", "19400000").put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript)))
        val tx = JSONObject()
            .put("version", 0)
            .put("inputs", inputs)
            .put("outputs", outputs)
            .put("lockTime", 0)
            .put("subnetworkId", KaspaTransactionEngine.DEFAULT_SUBNETWORK_ID)
            .put("gas", 0)
            .put("payload", "")
            .put("mass", 0)
        return if (nested) JSONObject().put("transaction", tx).put("meta", JSONObject().put("kept", true)).toString() else tx.toString()
    }

    @Test
    fun signsOnlyRequestedP2pkInputAndPreservesCovenantInputAndMetadata() {
        val original = JSONObject(transactionJson(nested = true))
        val beforeCovenantInput = original.getJSONObject("transaction").getJSONArray("inputs").getJSONObject(1).toString()
        val prepared = DappPsktTransaction.prepareForSigning(
            transactionJson(nested = true),
            JSONArray().put(JSONObject().put("index", 0).put("sighashType", KaspaTransactionEngine.SIGHASH_ALL)),
            publicKeyHex
        )
        val signed = JSONObject(DappPsktTransaction.sign(prepared, privateKey))
        val signedInputs = signed.getJSONObject("transaction").getJSONArray("inputs")
        val signedSignature = signedInputs.getJSONObject(0).getString("signatureScript").substring(2, 130)
        val sighash = KaspaTransactionEngine.calcSchnorrSignatureHash(
            prepared.transaction, 0, KaspaTransactionEngine.SIGHASH_ALL, prepared.utxoEntries[0]
        )
        assertTrue(CryptoUtils.verifySchnorrSignature(signedSignature, sighash, CryptoUtils.hexToBytes(publicKeyHex)))
        assertTrue(signedInputs.getJSONObject(0).getString("signatureScript").isNotBlank())
        assertEquals(beforeCovenantInput, signedInputs.getJSONObject(1).toString())
        assertTrue(signed.getJSONObject("meta").getBoolean("kept"))
    }

    @Test
    fun signsWalletOwnedP2shInputUsingLockingScriptAndPreservesMass() {
        val redeemScript = "20" + publicKeyHex + "ac"
        val p2shHash = CryptoUtils.blake2b256(
            redeemScript.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        ).joinToString("") { "%02x".format(it) }
        val json = JSONObject(transactionJson(covenantSigScript = ""))
        val p2shInput = json.getJSONArray("inputs").getJSONObject(1)
        p2shInput.getJSONObject("utxoEntry").getJSONObject("scriptPublicKey")
            .put("version", 0)
            .put("script", "aa20" + p2shHash + "87")
        val originalMass = json.getLong("mass")
        val prepared = DappPsktTransaction.prepareForSigning(
            json.toString(),
            JSONArray().put(JSONObject()
                .put("index", 1)
                .put("sighashType", KaspaTransactionEngine.SIGHASH_ALL)
                .put("redeemScript", redeemScript)),
            publicKeyHex
        )
        val signed = JSONObject(DappPsktTransaction.sign(prepared, privateKey))
        val signedInput = signed.getJSONArray("inputs").getJSONObject(1)
        val signatureScript = signedInput.getString("signatureScript")
        assertTrue(signatureScript.startsWith("41"))
        assertTrue(signatureScript.endsWith("20" + publicKeyHex + "ac"))
        assertEquals(originalMass, signed.getLong("mass"))
    }

    @Test
    fun enforcesExistingWalletMinimumFeePolicy() {
        val prepared = DappPsktTransaction.prepareForSigning(
            transactionJson(),
            JSONArray().put(JSONObject().put("index", 0).put("sighashType", KaspaTransactionEngine.SIGHASH_ALL)),
            publicKeyHex
        )
        assertEquals(600000L, prepared.feeSompi)
        assertTrue(prepared.feeSompi >= KaspaTransactionEngine.MINIMUM_WALLET_TRANSACTION_FEE_SOMPIS)
    }

    @Test
    fun submissionAllowsPreservedNonP2pkScriptButRequiresP2pkSignature() {
        val prepared = DappPsktTransaction.prepareForSigning(
            transactionJson(),
            JSONArray().put(JSONObject().put("index", 0).put("sighashType", KaspaTransactionEngine.SIGHASH_ALL)),
            publicKeyHex
        )
        val signedJson = DappPsktTransaction.sign(prepared, privateKey)
        val inspected = DappPsktTransaction.inspectForSubmission(signedJson)
        assertFalse(inspected.transaction.inputs[0].signatureScript.isBlank())
        assertEquals("51", inspected.transaction.inputs[1].signatureScript)
    }

    @Test
    fun submissionAllowsEmptyProtocolInputScriptWhilePreservingP2pkSignature() {
        val prepared = DappPsktTransaction.prepareForSigning(
            transactionJson(covenantSigScript = ""),
            JSONArray().put(JSONObject().put("index", 0).put("sighashType", KaspaTransactionEngine.SIGHASH_ALL)),
            publicKeyHex
        )
        val signedJson = DappPsktTransaction.sign(prepared, privateKey)
        val inspected = DappPsktTransaction.inspectForSubmission(signedJson)
        assertFalse(inspected.transaction.inputs[0].signatureScript.isBlank())
        assertEquals("", inspected.transaction.inputs[1].signatureScript)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDuplicateOutpointsBeforeSigning() {
        val json = JSONObject(transactionJson())
        val inputs = json.getJSONArray("inputs")
        inputs.getJSONObject(1).put("previousOutpoint", JSONObject().put("transactionId", "01".repeat(32)).put("index", 0))
        DappPsktTransaction.prepareForSigning(
            json.toString(),
            JSONArray().put(JSONObject().put("index", 0).put("sighashType", KaspaTransactionEngine.SIGHASH_ALL)),
            publicKeyHex
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsScriptsThatOnlyContainTheWalletPublicKeyAsASubstring() {
        val json = JSONObject(transactionJson())
        val utxoScript = json.getJSONArray("inputs").getJSONObject(0)
            .getJSONObject("utxoEntry").getJSONObject("scriptPublicKey")
        utxoScript.put("script", "51" + publicKeyHex + "51")
        DappPsktTransaction.prepareForSigning(
            json.toString(),
            JSONArray().put(JSONObject().put("index", 0).put("sighashType", KaspaTransactionEngine.SIGHASH_ALL)),
            publicKeyHex
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesToSignInputNotOwnedByActiveWallet() {
        val otherKey = CryptoUtils.to32ByteArray(CryptoUtils.pointMultiply(BigInteger.valueOf(2)).x)
            .joinToString("") { "%02x".format(it) }
        DappPsktTransaction.prepareForSigning(
            transactionJson(),
            JSONArray().put(JSONObject().put("index", 0).put("sighashType", KaspaTransactionEngine.SIGHASH_ALL)),
            otherKey
        )
    }

    @Test
    fun parsesFlatInputsWithTxidAndVoutAliases() {
        val userScript = "20" + publicKeyHex + "ac"
        val flatInputs = JSONArray().put(JSONObject()
            .put("txid", "aa".repeat(32))
            .put("vout", 0)
            .put("signatureScript", "")
            .put("sequence", 0)
            .put("sigOpCount", 1)
            .put("amount", "10000000")
            .put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript))
            .put("blockDaaScore", "1")
            .put("isCoinbase", false)
        )
        val outputs = JSONArray().put(
            JSONObject().put("amount", "9400000").put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript))
        )
        val tx = JSONObject()
            .put("version", 0)
            .put("inputs", flatInputs)
            .put("outputs", outputs)

        val prepared = DappPsktTransaction.prepareForSigning(
            tx.toString(),
            JSONArray().put(JSONObject().put("index", 0).put("sighashType", KaspaTransactionEngine.SIGHASH_ALL)),
            publicKeyHex
        )
        assertEquals("aa".repeat(32), prepared.transaction.inputs[0].previousOutpoint.transactionId)
        assertEquals(0L, prepared.transaction.inputs[0].previousOutpoint.index)
        assertEquals(10000000L, prepared.utxoEntries[0].amount)
    }

    @Test
    fun parsesSnakeCasePreviousOutpointAndAliases() {
        val userScript = "20" + publicKeyHex + "ac"
        val snakeInputs = JSONArray().put(JSONObject()
            .put("previous_outpoint", JSONObject().put("transaction_id", "bb".repeat(32)).put("output_index", 2))
            .put("signature_script", "")
            .put("sequence", 0)
            .put("sig_op_count", 1)
            .put("utxo_entry", JSONObject().put("amount", "15000000").put("script_public_key", JSONObject().put("version", 0).put("script", userScript)))
        )
        val outputs = JSONArray().put(
            JSONObject().put("amount", "14400000").put("script_public_key", JSONObject().put("version", 0).put("script", userScript))
        )
        val tx = JSONObject()
            .put("version", 0)
            .put("inputs", snakeInputs)
            .put("outputs", outputs)

        val prepared = DappPsktTransaction.prepareForSigning(
            tx.toString(),
            JSONArray().put(JSONObject().put("index", 0).put("sighashType", KaspaTransactionEngine.SIGHASH_ALL)),
            publicKeyHex
        )
        assertEquals("bb".repeat(32), prepared.transaction.inputs[0].previousOutpoint.transactionId)
        assertEquals(2L, prepared.transaction.inputs[0].previousOutpoint.index)
        assertEquals(15000000L, prepared.utxoEntries[0].amount)
    }

    @Test
    fun signForDappReturnsOnlySignedSafeJsonString() {
        val original = JSONObject(transactionJson())
        val prepared = DappPsktTransaction.prepareForSigning(
            original.toString(),
            JSONArray().put(JSONObject().put("index", 0).put("sighashType", KaspaTransactionEngine.SIGHASH_ALL)),
            publicKeyHex
        )
        val result = DappPsktTransaction.signForDapp(prepared, privateKey)
        assertTrue(result.isNotBlank())
        val signedObj = JSONObject(result)
        val firstInput = signedObj.getJSONArray("inputs").getJSONObject(0)
        val signatureScript = firstInput.getString("signatureScript")
        assertTrue(signatureScript.matches(Regex("(?i)^41[0-9a-f]{128}01$")))
        assertFalse(firstInput.has("signature"))
        assertFalse(firstInput.has("rawSignature"))
        assertFalse(firstInput.has("sig_script"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun throwsWhenInput0IsMissingPreviousOutpoint() {
        val userScript = "20" + publicKeyHex + "ac"
        // Completely missing outpoint info
        val badInputs = JSONArray().put(JSONObject()
            .put("signatureScript", "")
            .put("sequence", 0)
            .put("amount", "10000000")
            .put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript))
        )
        val outputs = JSONArray().put(
            JSONObject().put("amount", "9400000").put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript))
        )
        val tx = JSONObject().put("inputs", badInputs).put("outputs", outputs)
        DappPsktTransaction.prepareForSigning(
            tx.toString(),
            JSONArray().put(JSONObject().put("index", 0).put("sighashType", KaspaTransactionEngine.SIGHASH_ALL)),
            publicKeyHex
        )
    }

    @Test
    fun parsesOutpointObjectAndIntegerSignInputs() {
        val userScript = "20" + publicKeyHex + "ac"
        val inputs = JSONArray().put(JSONObject()
            .put("outpoint", JSONObject().put("transactionId", "cc".repeat(32)).put("index", 1))
            .put("signatureScript", "")
            .put("sequence", 0)
            .put("utxoEntry", JSONObject().put("amount", "20000000").put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript)))
        )
        val outputs = JSONArray().put(
            JSONObject().put("amount", "19400000").put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript))
        )
        val tx = JSONObject().put("inputs", inputs).put("outputs", outputs)
        val prepared = DappPsktTransaction.prepareForSigning(
            tx.toString(),
            JSONArray().put(0), // Raw integer signInputs
            publicKeyHex
        )
        assertEquals("cc".repeat(32), prepared.transaction.inputs[0].previousOutpoint.transactionId)
        assertEquals(1L, prepared.transaction.inputs[0].previousOutpoint.index)
        assertEquals(20000000L, prepared.utxoEntries[0].amount)
    }

    @Test
    fun parsesStringOutpointFormat() {
        val userScript = "20" + publicKeyHex + "ac"
        val txId = "dd".repeat(32)
        val inputs = JSONArray().put(JSONObject()
            .put("outpoint", "$txId:3")
            .put("signatureScript", "")
            .put("sequence", 0)
            .put("utxoEntry", JSONObject().put("amount", "25000000").put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript)))
        )
        val outputs = JSONArray().put(
            JSONObject().put("amount", "24400000").put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript))
        )
        val tx = JSONObject().put("inputs", inputs).put("outputs", outputs)
        val prepared = DappPsktTransaction.prepareForSigning(
            tx.toString(),
            JSONArray().put(JSONObject().put("index", 0)), // signInputs without explicit sighashType
            publicKeyHex
        )
        assertEquals(txId, prepared.transaction.inputs[0].previousOutpoint.transactionId)
        assertEquals(3L, prepared.transaction.inputs[0].previousOutpoint.index)
    }

    @Test
    fun parsesStandardKaspaValueOutputsAsNumbersAndStrings() {
        val userScript = "20" + publicKeyHex + "ac"
        val inputs = JSONArray().put(JSONObject()
            .put("previousOutpoint", JSONObject().put("transactionId", "ee".repeat(32)).put("index", 0))
            .put("signatureScript", "")
            .put("sequence", 0)
            .put("sigOpCount", 1)
            .put("utxoEntry", JSONObject()
                .put("amount", "10000000000")
                .put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript))
                .put("blockDaaScore", "1")
                .put("isCoinbase", false))
        )
        val outputs = JSONArray()
            .put(JSONObject().put("value", 4000000000L)
                .put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript)))
            .put(JSONObject().put("value", "5000000000")
                .put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript)))
        val tx = JSONObject()
            .put("version", 0)
            .put("inputs", inputs)
            .put("outputs", outputs)
            .put("lockTime", 0)
            .put("subnetworkId", KaspaTransactionEngine.DEFAULT_SUBNETWORK_ID)
            .put("gas", 0)
            .put("payload", "")
            .put("mass", 0)

        val prepared = DappPsktTransaction.prepareForSigning(
            tx.toString(),
            JSONArray().put(0),
            publicKeyHex
        )

        assertEquals(9000000000L, prepared.outputSumSompi)
        assertEquals(1000000000L, prepared.feeSompi)
        assertEquals(4000000000L, prepared.transaction.outputs[0].amount)
        assertEquals(5000000000L, prepared.transaction.outputs[1].amount)
    }

    @Test
    fun parsesFlatScriptPublicKeyOutputFields() {
        val userScript = "20" + publicKeyHex + "ac"
        val tx = JSONObject(transactionJson())
        val outputs = tx.getJSONArray("outputs")
        val first = outputs.getJSONObject(0)
        first.remove("scriptPublicKey")
        first.put("scriptPublicKey", userScript)

        val prepared = DappPsktTransaction.prepareForSigning(
            tx.toString(), JSONArray().put(0), publicKeyHex
        )

        assertEquals(userScript, prepared.transaction.outputs[0].scriptPublicKey.script)
    }

    @Test
    fun parsesWasmSafeJsonFlatVersionPrefixedInputAndOutputScriptsBeforeSigning() {
        val userScript = "20" + publicKeyHex + "ac"
        val json = JSONObject(transactionJson())
        val inputUtxo = json.getJSONArray("inputs").getJSONObject(0)
            .getJSONObject("utxoEntry")
        inputUtxo.put("scriptPublicKey", "0000" + userScript)
        val output = json.getJSONArray("outputs").getJSONObject(0)
        output.put("scriptPublicKey", "0000" + userScript)

        val prepared = DappPsktTransaction.prepareForSigning(
            json.toString(),
            JSONArray().put(0),
            publicKeyHex
        )

        assertEquals(0, prepared.utxoEntries[0].scriptPublicKey.version)
        assertEquals(userScript, prepared.utxoEntries[0].scriptPublicKey.script)
        assertEquals(0, prepared.transaction.outputs[0].scriptPublicKey.version)
        assertEquals(userScript, prepared.transaction.outputs[0].scriptPublicKey.script)

        val signed = JSONObject(DappPsktTransaction.sign(prepared, privateKey))
        val signature = signed.getJSONArray("inputs").getJSONObject(0)
            .getString("signatureScript").substring(2, 130)
        val sighash = KaspaTransactionEngine.calcSchnorrSignatureHash(
            prepared.transaction, 0, KaspaTransactionEngine.SIGHASH_ALL, prepared.utxoEntries[0]
        )
        assertTrue(CryptoUtils.verifySchnorrSignature(
            signature, sighash, CryptoUtils.hexToBytes(publicKeyHex)
        ))
    }

    @Test
    fun prefersValueAndFallsBackToAmountForOutputAmounts() {
        val userScript = "20" + publicKeyHex + "ac"
        val inputs = JSONArray().put(JSONObject()
            .put("previousOutpoint", JSONObject().put("transactionId", "ff".repeat(32)).put("index", 0))
            .put("signatureScript", "")
            .put("sequence", 0)
            .put("sigOpCount", 1)
            .put("utxoEntry", JSONObject()
                .put("amount", "10000000000")
                .put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript))
                .put("blockDaaScore", "1")
                .put("isCoinbase", false))
        )
        val outputs = JSONArray()
            .put(JSONObject().put("value", "3000000000").put("amount", "1")
                .put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript)))
            .put(JSONObject().put("amount", 6000000000L)
                .put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript)))
        val tx = JSONObject().put("inputs", inputs).put("outputs", outputs)

        val prepared = DappPsktTransaction.prepareForSigning(
            tx.toString(), JSONArray().put(0), publicKeyHex
        )

        assertEquals(9000000000L, prepared.outputSumSompi)
        assertEquals(3000000000L, prepared.transaction.outputs[0].amount)
        assertEquals(6000000000L, prepared.transaction.outputs[1].amount)
    }

    @Test
    fun versionOneSighashDoesNotCommitToSigOpCounts() {
        val script = "20" + publicKeyHex + "ac"
        val utxo = KaspaTransactionEngine.KaspaUtxoEntry(10_000_000L, KaspaTransactionEngine.KaspaScriptPublicKey(0, script))
        fun tx(count: Int) = KaspaTransactionEngine.KaspaTransaction(1,
            listOf(KaspaTransactionEngine.KaspaTransactionInput(KaspaTransactionEngine.KaspaOutpoint("11".repeat(32), 0), sequence = 7, sigOpCount = count)),
            listOf(KaspaTransactionEngine.KaspaTransactionOutput(9_400_000L, KaspaTransactionEngine.KaspaScriptPublicKey(0, script))))
        assertTrue(KaspaTransactionEngine.calcSchnorrSignatureHash(tx(1), 0, 1, utxo)
            .contentEquals(KaspaTransactionEngine.calcSchnorrSignatureHash(tx(99), 0, 1, utxo)))
    }

    @Test
    fun versionZeroSighashStillCommitsToSigOpCounts() {
        val script = "20" + publicKeyHex + "ac"
        val utxo = KaspaTransactionEngine.KaspaUtxoEntry(10_000_000L, KaspaTransactionEngine.KaspaScriptPublicKey(0, script))
        fun tx(count: Int) = KaspaTransactionEngine.KaspaTransaction(0,
            listOf(KaspaTransactionEngine.KaspaTransactionInput(KaspaTransactionEngine.KaspaOutpoint("22".repeat(32), 0), sequence = 7, sigOpCount = count)),
            listOf(KaspaTransactionEngine.KaspaTransactionOutput(9_400_000L, KaspaTransactionEngine.KaspaScriptPublicKey(0, script))))
        assertFalse(KaspaTransactionEngine.calcSchnorrSignatureHash(tx(1), 0, 1, utxo)
            .contentEquals(KaspaTransactionEngine.calcSchnorrSignatureHash(tx(99), 0, 1, utxo)))
    }

    @Test
    fun versionOneSighashNormalizesPrefixedUppercaseCovenantId() {
        val script = "20" + publicKeyHex + "ac"
        val utxo = KaspaTransactionEngine.KaspaUtxoEntry(10_000_000L, KaspaTransactionEngine.KaspaScriptPublicKey(0, script))
        fun hash(covenantId: String): ByteArray {
            val tx = KaspaTransactionEngine.KaspaTransaction(
                version = 1,
                inputs = listOf(KaspaTransactionEngine.KaspaTransactionInput(
                    KaspaTransactionEngine.KaspaOutpoint("33".repeat(32), 0), sequence = 7
                )),
                outputs = listOf(KaspaTransactionEngine.KaspaTransactionOutput(
                    9_400_000L,
                    KaspaTransactionEngine.KaspaScriptPublicKey(0, script),
                    KaspaTransactionEngine.KaspaCovenantBinding(0, covenantId)
                ))
            )
            return KaspaTransactionEngine.calcSchnorrSignatureHash(tx, 0, 1, utxo)
        }
        val canonical = "ab".repeat(32)
        assertTrue(hash(canonical).contentEquals(hash("0X" + canonical.uppercase())))
    }

    @Test(expected = IllegalArgumentException::class)
    fun versionOneSighashRejectsMalformedCovenantId() {
        val script = "20" + publicKeyHex + "ac"
        val utxo = KaspaTransactionEngine.KaspaUtxoEntry(10_000_000L, KaspaTransactionEngine.KaspaScriptPublicKey(0, script))
        val tx = KaspaTransactionEngine.KaspaTransaction(
            version = 1,
            inputs = listOf(KaspaTransactionEngine.KaspaTransactionInput(
                KaspaTransactionEngine.KaspaOutpoint("33".repeat(32), 0), sequence = 7
            )),
            outputs = listOf(KaspaTransactionEngine.KaspaTransactionOutput(
                9_400_000L,
                KaspaTransactionEngine.KaspaScriptPublicKey(0, script),
                KaspaTransactionEngine.KaspaCovenantBinding(0, "0x1234")
            ))
        )
        KaspaTransactionEngine.calcSchnorrSignatureHash(tx, 0, 1, utxo)
    }

    @Test
    fun versionOneSighashCommitsToCovenantPresenceAndFields() {
        val script = "20" + publicKeyHex + "ac"
        val utxo = KaspaTransactionEngine.KaspaUtxoEntry(10_000_000L, KaspaTransactionEngine.KaspaScriptPublicKey(0, script))
        fun tx(binding: KaspaTransactionEngine.KaspaCovenantBinding?) =
            KaspaTransactionEngine.KaspaTransaction(1,
                listOf(KaspaTransactionEngine.KaspaTransactionInput(KaspaTransactionEngine.KaspaOutpoint("33".repeat(32), 0), sequence = 7)),
                listOf(KaspaTransactionEngine.KaspaTransactionOutput(9_400_000L, KaspaTransactionEngine.KaspaScriptPublicKey(0, script), binding)))
        val absent = KaspaTransactionEngine.calcSchnorrSignatureHash(tx(null), 0, 1, utxo)
        val present = KaspaTransactionEngine.calcSchnorrSignatureHash(tx(KaspaTransactionEngine.KaspaCovenantBinding(0, "44".repeat(32))), 0, 1, utxo)
        val changed = KaspaTransactionEngine.calcSchnorrSignatureHash(tx(KaspaTransactionEngine.KaspaCovenantBinding(0, "55".repeat(32))), 0, 1, utxo)
        assertFalse(absent.contentEquals(present))
        assertFalse(present.contentEquals(changed))
    }

    @Test
    fun braidSwapKcc20SwapAutoResolvesRedeemScriptFromCacheAndSignsSuccessfully() {
        // Use a cryptographically valid, pinned KCC-20 reference program with this wallet as owner.
        val covenantRedeemScript = validKcc20RedeemScript(amount = 25L)

        // Calculate P2SH hash for the covenant note UTXO
        val p2shHash = CryptoUtils.blake2b256(
            CryptoUtils.hexToBytes(covenantRedeemScript)
        ).joinToString("") { "%02x".format(it) }
        val covenantLockingScript = "aa20" + p2shHash + "87"

        val txId = "4a".repeat(32)
        val vout = 0

        // Simulate Braid Swap PSKT spending this KCC-20 note UTXO at input 0
        val inputs = JSONArray().put(JSONObject()
            .put("previousOutpoint", JSONObject().put("transactionId", txId).put("index", vout))
            .put("signatureScript", "")
            .put("sequence", 0)
            .put("sigOpCount", 1)
            .put("utxoEntry", JSONObject()
                .put("amount", "2500000000") // 25 KAS
                .put("scriptPublicKey", JSONObject().put("version", 0).put("script", covenantLockingScript))
                .put("blockDaaScore", "100")
                .put("isCoinbase", false)
            )
        )
        // Output delivers KAS back to user wallet
        val outputs = JSONArray().put(JSONObject()
            .put("amount", "2207210000") // ~22.0721 KAS received
            .put("scriptPublicKey", JSONObject().put("version", 0).put("script", "20" + publicKeyHex + "ac"))
        )
        val tx = JSONObject()
            .put("version", 0)
            .put("inputs", inputs)
            .put("outputs", outputs)
            .put("lockTime", 0)
            .put("subnetworkId", KaspaTransactionEngine.DEFAULT_SUBNETWORK_ID)
            .put("gas", 0)
            .put("payload", "")
            .put("mass", 0)

        // Precondition: Kcc20NoteScanner registered the note redeem script into cache
        Kcc20NoteScanner.registerRedeemScript(txId, vout, p2shHash, covenantRedeemScript)

        // Braid Swap requests signature for input 0 WITHOUT specifying redeemScript in signInputs
        val signInputs = JSONArray().put(JSONObject().put("index", 0))

        val prepared = DappPsktTransaction.prepareForSigning(
            tx.toString(),
            signInputs,
            publicKeyHex
        )

        // Verify that redeemScript was automatically resolved
        assertEquals(covenantRedeemScript, prepared.signInputs[0].redeemScript)

        // Sign the prepared transaction with the wallet's private key
        val result = DappPsktTransaction.signForDapp(prepared, privateKey)
        val signedTxJson = JSONObject(result)
        val signedInput0 = signedTxJson.getJSONArray("inputs").getJSONObject(0)
        val sigScript = signedInput0.getString("signatureScript")

        // For Braid Router / dApp compatibility, signForDapp MUST return a plain SIGHASH_ALL Schnorr signature:
        // 0x41 (OP_DATA_65) + 64-byte Schnorr + 0x01 (SIGHASH_ALL), exactly 132 hex characters without trailing redeem bytecode.
        assertTrue("Signature script must not be empty", sigScript.isNotBlank())
        assertEquals("Signature script must be exactly 132 hex characters (66 bytes)", 132, sigScript.length)
        assertTrue("Signature script must match Braid SDK's plain SIGHASH_ALL Schnorr regex", sigScript.matches(Regex("(?i)^41[0-9a-f]{128}01$")))

        // Verify cryptographic Schnorr signature
        val schnorrSigHex = sigScript.substring(2, 130)
        val sighash = KaspaTransactionEngine.calcSchnorrSignatureHash(
            prepared.transaction, 0, KaspaTransactionEngine.SIGHASH_ALL, prepared.utxoEntries[0]
        )
        assertTrue(CryptoUtils.verifySchnorrSignature(schnorrSigHex, sighash, CryptoUtils.hexToBytes(publicKeyHex)))
    }

    @Test
    fun signsKcc20CovenantNoteWithExplicitRedeemScriptProvidedByDapp() {
        val covenantRedeemScript = validKcc20RedeemScript(amount = 10L)
        val p2shHash = CryptoUtils.blake2b256(CryptoUtils.hexToBytes(covenantRedeemScript))
            .joinToString("") { "%02x".format(it) }

        val inputs = JSONArray().put(JSONObject()
            .put("previousOutpoint", JSONObject().put("transactionId", "5b".repeat(32)).put("index", 0))
            .put("signatureScript", "")
            .put("sequence", 0)
            .put("utxoEntry", JSONObject()
                .put("amount", "10000000")
                .put("scriptPublicKey", JSONObject().put("version", 0).put("script", "aa20" + p2shHash + "87"))
            )
        )
        val outputs = JSONArray().put(JSONObject()
            .put("amount", "9000000")
            .put("scriptPublicKey", JSONObject().put("version", 0).put("script", "20" + publicKeyHex + "ac"))
        )
        val tx = JSONObject().put("inputs", inputs).put("outputs", outputs)

        val prepared = DappPsktTransaction.prepareForSigning(
            tx.toString(),
            JSONArray().put(JSONObject().put("index", 0).put("redeemScript", covenantRedeemScript)),
            publicKeyHex
        )
        assertEquals(covenantRedeemScript, prepared.signInputs[0].redeemScript)

        val signed = JSONObject(DappPsktTransaction.sign(prepared, privateKey))
        val sigScript = signed.getJSONArray("inputs").getJSONObject(0).getString("signatureScript")
        assertTrue(sigScript.contains(covenantRedeemScript))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsCovenantNoteBelongingToAnotherWalletPublicKey() {
        val otherKey = "33".repeat(32)
        val covenantRedeemScript = ("6b20" + "11".repeat(32) + "20" + otherKey + "5152ac").lowercase()
        val p2shHash = CryptoUtils.blake2b256(CryptoUtils.hexToBytes(covenantRedeemScript))
            .joinToString("") { "%02x".format(it) }

        val inputs = JSONArray().put(JSONObject()
            .put("previousOutpoint", JSONObject().put("transactionId", "6c".repeat(32)).put("index", 0))
            .put("signatureScript", "")
            .put("sequence", 0)
            .put("utxoEntry", JSONObject()
                .put("amount", "10000000")
                .put("scriptPublicKey", JSONObject().put("version", 0).put("script", "aa20" + p2shHash + "87"))
            )
        )
        val outputs = JSONArray().put(JSONObject()
            .put("amount", "9000000")
            .put("scriptPublicKey", JSONObject().put("version", 0).put("script", "20" + publicKeyHex + "ac"))
        )
        val tx = JSONObject().put("inputs", inputs).put("outputs", outputs)

        // Attempt to sign input 0 with other wallet's key in redeemScript
        DappPsktTransaction.prepareForSigning(
            tx.toString(),
            JSONArray().put(JSONObject().put("index", 0).put("redeemScript", covenantRedeemScript)),
            publicKeyHex
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsP2shInputWhenRedeemScriptIsMissingAndNotCached() {
        val unknownP2shScript = "aa20" + "99".repeat(32) + "87"
        val inputs = JSONArray().put(JSONObject()
            .put("previousOutpoint", JSONObject().put("transactionId", "7d".repeat(32)).put("index", 0))
            .put("signatureScript", "")
            .put("sequence", 0)
            .put("utxoEntry", JSONObject()
                .put("amount", "10000000")
                .put("scriptPublicKey", JSONObject().put("version", 0).put("script", unknownP2shScript))
            )
        )
        val outputs = JSONArray().put(JSONObject()
            .put("amount", "9000000")
            .put("scriptPublicKey", JSONObject().put("version", 0).put("script", "20" + publicKeyHex + "ac"))
        )
        val tx = JSONObject().put("inputs", inputs).put("outputs", outputs)

        // Braid Swap sends signInputs without redeemScript and it's not in cache
        DappPsktTransaction.prepareForSigning(
            tx.toString(),
            JSONArray().put(JSONObject().put("index", 0)),
            publicKeyHex
        )
    }

    @Test
    fun kcc20ToKcc20SignsOnlyWalletFundingInputAndPreservesUnrequestedCovenantInput() {
        val userScript = "20" + publicKeyHex + "ac"
        val covenantScript = "aa20" + "44".repeat(32) + "87"
        val inputs = JSONArray()
            .put(JSONObject()
                .put("previousOutpoint", JSONObject().put("transactionId", "c1".repeat(32)).put("index", 0))
                .put("signatureScript", "")
                .put("sequence", 0)
                .put("sigOpCount", 1)
                .put("utxoEntry", JSONObject()
                    .put("amount", "10000000000")
                    .put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript))
                )
            )
            .put(JSONObject()
                .put("previousOutpoint", JSONObject().put("transactionId", "c2".repeat(32)).put("index", 1))
                .put("signatureScript", "51")
                .put("sequence", 0)
                .put("sigOpCount", 1)
                .put("utxoEntry", JSONObject()
                    .put("amount", "10000000000")
                    .put("scriptPublicKey", JSONObject().put("version", 0).put("script", covenantScript))
                )
            )
        val outputs = JSONArray()
            .put(JSONObject()
                .put("amount", "10000000000")
                .put("scriptPublicKey", JSONObject().put("version", 0).put("script", covenantScript))
            )
            .put(JSONObject()
                .put("amount", "9990000000")
                .put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript))
            )
        val tx = JSONObject()
            .put("version", 1)
            .put("inputs", inputs)
            .put("outputs", outputs)
            .put("lockTime", 0)
            .put("subnetworkId", KaspaTransactionEngine.DEFAULT_SUBNETWORK_ID)
            .put("gas", 0)
            .put("payload", "")
            .put("mass", 0)
        val unrequestedCovenantInputBefore = inputs.getJSONObject(1).toString()

        // KCC20 -> KCC20: only the wallet-owned P2PK funding input is requested.
        val signInputs = JSONArray().put(
            JSONObject().put("index", 0).put("sighashType", KaspaTransactionEngine.SIGHASH_ALL)
        )
        val prepared = DappPsktTransaction.prepareForSigning(tx.toString(), signInputs, publicKeyHex)
        assertTrue(prepared.feeSompi >= KaspaTransactionEngine.calculateToccataMinimumStandardFee(prepared.transaction))
        val result = DappPsktTransaction.signForDapp(prepared, privateKey)
        val resultTx = JSONObject(result)
        val resultInputs = resultTx.getJSONArray("inputs")

        assertEquals(2, resultInputs.length())
        assertEquals(unrequestedCovenantInputBefore, resultInputs.getJSONObject(1).toString())
        val fundingSignatureScript = resultInputs.getJSONObject(0).getString("signatureScript")
        assertTrue(fundingSignatureScript.matches(Regex("(?i)^41[0-9a-f]{128}01$")))

        val signatureHex = fundingSignatureScript.substring(2, 130)
        val sighash = KaspaTransactionEngine.calcSchnorrSignatureHash(
            prepared.transaction, 0, KaspaTransactionEngine.SIGHASH_ALL, prepared.utxoEntries[0]
        )
        assertTrue(CryptoUtils.verifySchnorrSignature(
            signatureHex, sighash, CryptoUtils.hexToBytes(publicKeyHex)
        ))

        // Ensure the token output is still present in the returned Safe-JSON.
        assertEquals(covenantScript, resultTx.getJSONArray("outputs")
            .getJSONObject(0).getJSONObject("scriptPublicKey").getString("script"))
    }

    @Test
    fun reverseSwapSigningReturnsAllInputsAtCanonicalIndicesForBraidSdk() {
        val userScript = "20" + publicKeyHex + "ac"
        val covenantScript = "aa20" + "33".repeat(32) + "87"
        
        // Input 0: Token note (unsigned covenant, presence-owned)
        // Input 1: Wallet KAS fee input (signed, index 1)
        val inputs = JSONArray()
            .put(JSONObject()
                .put("previousOutpoint", JSONObject().put("transactionId", "aa".repeat(32)).put("index", 0))
                .put("signatureScript", "")
                .put("sequence", 0)
                .put("sigOpCount", 0)
                .put("utxoEntry", JSONObject()
                    .put("amount", "500000000000") // 5000 ICE note
                    .put("scriptPublicKey", JSONObject().put("version", 0).put("script", covenantScript))
                )
            )
            .put(JSONObject()
                .put("previousOutpoint", JSONObject().put("transactionId", "bb".repeat(32)).put("index", 1))
                .put("signatureScript", "")
                .put("sequence", 0)
                .put("sigOpCount", 1)
                .put("utxoEntry", JSONObject()
                    .put("amount", "100000000") // 1 KAS fee UTXO
                    .put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript))
                )
            )

        val outputs = JSONArray()
            .put(JSONObject()
                .put("amount", "90000000")
                .put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript))
            )

        val tx = JSONObject()
            .put("version", 1)
            .put("inputs", inputs)
            .put("outputs", outputs)
            .put("lockTime", 0)
            .put("subnetworkId", KaspaTransactionEngine.DEFAULT_SUBNETWORK_ID)
            .put("gas", 0)
            .put("payload", "")

        val signInputsJson = JSONArray().put(
            JSONObject().put("index", 1).put("sighashType", KaspaTransactionEngine.SIGHASH_ALL)
        )

        val prepared = DappPsktTransaction.prepareForSigning(
            tx.toString(),
            signInputsJson,
            publicKeyHex
        )

        val result = DappPsktTransaction.signForDapp(prepared, privateKey)

        // 1. Result must have the complete inputs array containing both inputs (length 2)
        val resultInputs = JSONObject(result).getJSONArray("inputs")
        assertEquals(2, resultInputs.length())

        // The covenant/token input was not requested and must remain unchanged.
        assertEquals(inputs.getJSONObject(0).toString(), resultInputs.getJSONObject(0).toString())

        // Only the requested wallet P2PK funding input is signed.
        val input1Script = resultInputs.getJSONObject(1).getString("signatureScript")
        assertEquals(132, input1Script.length)
        assertTrue(input1Script.matches(Regex("(?i)^41[0-9a-f]{128}01$")))

        // 2. Braid SDK sigsOf regex compatibility test:
        // /41[0-9a-f]{128}01/ extracts the 64-byte Schnorr signature
        val sigFromRegex = Regex("(?i)^41([0-9a-f]{128})01$").matchEntire(input1Script)?.groupValues?.get(1)
        assertTrue("Signature must match Braid SDK's sigsOf regex", sigFromRegex != null)

        // 3. Cryptographic Schnorr verification
        val sighash = KaspaTransactionEngine.calcSchnorrSignatureHash(
            prepared.transaction, 1, KaspaTransactionEngine.SIGHASH_ALL, prepared.utxoEntries[1]
        )
        assertTrue(CryptoUtils.verifySchnorrSignature(sigFromRegex!!, sighash, CryptoUtils.hexToBytes(publicKeyHex)))

        // The provider result is the serialized Safe-JSON string, not a multi-alias object.
        assertTrue(result.isNotBlank())
    }

    @Test
    fun resolvesDistinctRedeemScriptsForMultipleP2shInputsWithoutCrossReuse() {
        val first = validKcc20RedeemScript(amount = 25L)
        val second = validKcc20RedeemScript(amount = 40L)
        assertFalse(first.equals(second, ignoreCase = true))
        val hash1 = CryptoUtils.blake2b256(CryptoUtils.hexToBytes(first)).joinToString("") { "%02x".format(it) }
        val hash2 = CryptoUtils.blake2b256(CryptoUtils.hexToBytes(second)).joinToString("") { "%02x".format(it) }
        val inputs = JSONArray()
        listOf(hash1, hash2).forEachIndexed { index, hash ->
            inputs.put(JSONObject()
                .put("previousOutpoint", JSONObject().put("transactionId", (if (index == 0) "a1" else "b2").repeat(32)).put("index", index))
                .put("signatureScript", "")
                .put("sequence", 0)
                .put("utxoEntry", JSONObject()
                    .put("amount", "2500000000")
                    .put("scriptPublicKey", "aa20" + hash + "87")))
        }
        val outputs = JSONArray().put(JSONObject()
            .put("amount", "4900000000")
            .put("scriptPublicKey", "20" + publicKeyHex + "ac"))
        val txJson = JSONObject().put("inputs", inputs).put("outputs", outputs).toString()
        val descriptors = JSONArray()
            .put(JSONObject().put("index", 0).put("redeemScript", first))
            .put(JSONObject().put("index", 1).put("redeemScript", second))
        val (resolved, _) = KaspaDappBridge.resolveSignInputsAndRedeemScripts(
            txJson, descriptors, null, null, "kaspatest:placeholder", publicKeyHex, "Kaspa Testnet 10"
        )
        assertEquals(first, resolved.getJSONObject(0).getString("redeemScript"))
        assertEquals(second, resolved.getJSONObject(1).getString("redeemScript"))
        val prepared = DappPsktTransaction.prepareForSigning(txJson, resolved, publicKeyHex)
        assertEquals(first, prepared.signInputs[0].redeemScript)
        assertEquals(second, prepared.signInputs[1].redeemScript)
    }

    @Test
    fun rejectsWrongRedeemScriptForSpecificP2shInput() {
        val first = validKcc20RedeemScript(amount = 25L)
        val second = validKcc20RedeemScript(amount = 40L)
        val hash1 = CryptoUtils.blake2b256(CryptoUtils.hexToBytes(first)).joinToString("") { "%02x".format(it) }
        val hash2 = CryptoUtils.blake2b256(CryptoUtils.hexToBytes(second)).joinToString("") { "%02x".format(it) }
        val inputs = JSONArray()
            .put(JSONObject().put("previousOutpoint", JSONObject().put("transactionId", "c3".repeat(32)).put("index", 0))
                .put("signatureScript", "").put("sequence", 0)
                .put("utxoEntry", JSONObject().put("amount", "2500000000").put("scriptPublicKey", "aa20" + hash1 + "87")))
            .put(JSONObject().put("previousOutpoint", JSONObject().put("transactionId", "d4".repeat(32)).put("index", 1))
                .put("signatureScript", "").put("sequence", 0)
                .put("utxoEntry", JSONObject().put("amount", "2500000000").put("scriptPublicKey", "aa20" + hash2 + "87")))
        val outputs = JSONArray().put(JSONObject().put("amount", "4900000000").put("scriptPublicKey", "20" + publicKeyHex + "ac"))
        val txJson = JSONObject().put("inputs", inputs).put("outputs", outputs).toString()
        val descriptors = JSONArray()
            .put(JSONObject().put("index", 0).put("redeemScript", first))
            .put(JSONObject().put("index", 1).put("redeemScript", first))
        val (resolved, _) = KaspaDappBridge.resolveSignInputsAndRedeemScripts(
            txJson, descriptors, null, null, "kaspatest:placeholder", publicKeyHex, "Kaspa Testnet 10"
        )
        try {
            DappPsktTransaction.prepareForSigning(txJson, resolved, publicKeyHex)
            fail("Expected per-input P2SH commitment mismatch")
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message.orEmpty().contains("does not match input 1"))
        }
    }

    @Test
    fun resolvesFlatScriptPublicKeyP2shAndTopLevelRedeemScriptViaDappBridge() {
        val covenantRedeemScript = validKcc20RedeemScript(amount = 25L)
        val p2shHash = CryptoUtils.blake2b256(CryptoUtils.hexToBytes(covenantRedeemScript))
            .joinToString("") { "%02x".format(it) }
        val flatLockingScript = "0000aa20" + p2shHash + "87"
        val txId = "9e".repeat(32)
        val vout = 0

        Kcc20NoteScanner.registerRedeemScript(txId, vout, p2shHash, covenantRedeemScript)

        val inputs = JSONArray().put(JSONObject()
            .put("outpoint", "$txId:$vout")
            .put("signatureScript", "")
            .put("sequence", 0)
            .put("utxoEntry", JSONObject()
                .put("amount", "2500000000")
                .put("scriptPublicKey", flatLockingScript)
            )
        )
        val outputs = JSONArray().put(JSONObject()
            .put("amount", "2400000000")
            .put("scriptPublicKey", "000020" + publicKeyHex + "ac")
        )
        val txJson = JSONObject().put("tx", JSONObject().put("inputs", inputs).put("outputs", outputs)).toString()
        val rawSignInputs = JSONArray().put(JSONObject().put("index", 0))

        val (resolvedSignInputs, resolvedTopRedeem) = KaspaDappBridge.resolveSignInputsAndRedeemScripts(
            txJson = txJson,
            rawSignInputs = rawSignInputs,
            paramsObject = null,
            options = null,
            walletAddress = "kaspatest:placeholder",
            walletPublicKeyHex = publicKeyHex,
            network = "Kaspa Testnet 10"
        )

        assertEquals(covenantRedeemScript, resolvedSignInputs.getJSONObject(0).getString("redeemScript"))
        val prepared = DappPsktTransaction.prepareForSigning(
            txJson,
            resolvedSignInputs,
            publicKeyHex,
            redeemScript = resolvedTopRedeem
        )
        assertEquals(covenantRedeemScript, prepared.signInputs[0].redeemScript)

        val signedTxWrapper = JSONObject(DappPsktTransaction.sign(prepared, privateKey))
        val sigScript = signedTxWrapper.getJSONObject("tx").getJSONArray("inputs").getJSONObject(0)
            .getString("signatureScript")
        assertTrue(sigScript.contains(covenantRedeemScript))
    }

    @Test
    fun resolvesSingleKeyP2shP2pkInput0WithoutExplicitRedeemScript() {
        val expectedP2pkRedeem = ("20" + publicKeyHex + "ac").lowercase()
        val p2shHash = CryptoUtils.blake2b256(CryptoUtils.hexToBytes(expectedP2pkRedeem))
            .joinToString("") { "%02x".format(it) }

        val inputs = JSONArray().put(JSONObject()
            .put("previousOutpoint", JSONObject().put("transactionId", "8f".repeat(32)).put("index", 0))
            .put("signatureScript", "")
            .put("sequence", 0)
            .put("utxoEntry", JSONObject()
                .put("amount", "10000000")
                .put("scriptPublicKey", "aa20" + p2shHash + "87")
            )
        )
        val outputs = JSONArray().put(JSONObject()
            .put("amount", "9000000")
            .put("scriptPublicKey", JSONObject().put("version", 0).put("script", expectedP2pkRedeem))
        )
        val txJson = JSONObject().put("inputs", inputs).put("outputs", outputs).toString()

        val prepared = DappPsktTransaction.prepareForSigning(
            txJson,
            JSONArray().put(JSONObject().put("index", 0)),
            publicKeyHex
        )
        assertEquals(expectedP2pkRedeem, prepared.signInputs[0].redeemScript)

        val signed = JSONObject(DappPsktTransaction.sign(prepared, privateKey))
        val sigScript = signed.getJSONArray("inputs").getJSONObject(0).getString("signatureScript")
        assertTrue(sigScript.startsWith("41"))
        assertTrue(sigScript.endsWith(expectedP2pkRedeem))
    }

    @Test
    fun structuredKcc20SigningBuildsLeaderAndDelegatorScriptsAndEnforcesSection10() {
        val kp = CryptoUtils.deriveKaspaKeyPair(
            "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about",
            "kaspa"
        )
        val kpRecipient = CryptoUtils.deriveKaspaKeyPair(
            "legal winner thank year wave sausage worth useful legal winner thank yellow",
            "kaspa"
        )
        try {
            val baseProg = com.example.network.kaspa.Kcc20ReferenceProtocol.pinnedRefProgram!!
            val covId = "cbe213cecb9e943edaa31a85a697e8174c7338bbd5d2a38ef94db20b53f7ea44"
            val leaderState = com.example.network.kaspa.Kcc20ReferenceProtocol.CellState(
                amount = BigInteger.valueOf(600L),
                owner = kp.publicKeyBytes
            )
            val delegatorState = com.example.network.kaspa.Kcc20ReferenceProtocol.CellState(
                amount = BigInteger.valueOf(400L),
                owner = kp.publicKeyBytes
            )
            val leaderRedeem = com.example.network.kaspa.Kcc20ReferenceProtocol.programFor(leaderState, baseProg)
            val delegatorRedeem = com.example.network.kaspa.Kcc20ReferenceProtocol.programFor(delegatorState, baseProg)
            val nextStates = listOf(
                com.example.network.kaspa.Kcc20ReferenceProtocol.CellState(amount = BigInteger.valueOf(750L), owner = kpRecipient.publicKeyBytes),
                com.example.network.kaspa.Kcc20ReferenceProtocol.CellState(amount = BigInteger.valueOf(250L), owner = kp.publicKeyBytes)
            )
            val cont0Redeem = com.example.network.kaspa.Kcc20ReferenceProtocol.programFor(nextStates[0], baseProg)
            val cont1Redeem = com.example.network.kaspa.Kcc20ReferenceProtocol.programFor(nextStates[1], baseProg)
            fun toHex(b: ByteArray) = b.joinToString("") { "%02x".format(it.toInt() and 0xff) }
            val userSpk = "20" + kp.publicKeyHex + "ac"

            val v1TxJson = JSONObject()
                .put("version", 1)
                .put(
                    "inputs",
                    JSONArray()
                        .put(
                            JSONObject()
                                .put("previousOutpoint", JSONObject().put("transactionId", "11".repeat(32)).put("index", 0))
                                .put("signatureScript", "")
                                .put("sequence", 0)
                                .put("computeBudget", 16)
                                .put(
                                    "utxoEntry",
                                    JSONObject()
                                        .put("amount", "20000000")
                                        .put("scriptPublicKey", JSONObject().put("version", 0).put("script", com.example.network.kaspa.Kcc20ReferenceProtocol.p2shScript(leaderRedeem)))
                                        .put("covenantId", covId)
                                )
                                .put("redeemScript", toHex(leaderRedeem))
                        )
                        .put(
                            JSONObject()
                                .put("previousOutpoint", JSONObject().put("transactionId", "22".repeat(32)).put("index", 0))
                                .put("signatureScript", "")
                                .put("sequence", 0)
                                .put("computeBudget", 14)
                                .put(
                                    "utxoEntry",
                                    JSONObject()
                                        .put("amount", "20000000")
                                        .put("scriptPublicKey", JSONObject().put("version", 0).put("script", com.example.network.kaspa.Kcc20ReferenceProtocol.p2shScript(delegatorRedeem)))
                                        .put("covenantId", covId)
                                )
                                .put("redeemScript", toHex(delegatorRedeem))
                        )
                        .put(
                            JSONObject()
                                .put("previousOutpoint", JSONObject().put("transactionId", "33".repeat(32)).put("index", 0))
                                .put("signatureScript", "")
                                .put("sequence", 0)
                                .put("computeBudget", 12)
                                .put(
                                    "utxoEntry",
                                    JSONObject()
                                        .put("amount", "50000000")
                                        .put("scriptPublicKey", JSONObject().put("version", 0).put("script", userSpk))
                                )
                        )
                )
                .put(
                    "outputs",
                    JSONArray()
                        .put(
                            JSONObject()
                                .put("amount", "20000000")
                                .put("scriptPublicKey", JSONObject().put("version", 0).put("script", com.example.network.kaspa.Kcc20ReferenceProtocol.p2shScript(cont0Redeem)))
                                .put("covenant", JSONObject().put("authorizingInput", 0).put("covenantId", covId))
                                .put("redeemScript", toHex(cont0Redeem))
                        )
                        .put(
                            JSONObject()
                                .put("amount", "20000000")
                                .put("scriptPublicKey", JSONObject().put("version", 0).put("script", com.example.network.kaspa.Kcc20ReferenceProtocol.p2shScript(cont1Redeem)))
                                .put("covenant", JSONObject().put("authorizingInput", 0).put("covenantId", covId))
                                .put("redeemScript", toHex(cont1Redeem))
                        )
                        .put(
                            JSONObject()
                                .put("amount", "40000000")
                                .put("scriptPublicKey", JSONObject().put("version", 0).put("script", userSpk))
                        )
                )

            val signInputs = JSONArray().put(0).put(1).put(2)
            val prepared = DappPsktTransaction.prepareForSigning(v1TxJson.toString(), signInputs, kp.publicKeyHex)
            val signedStr = DappPsktTransaction.signKcc20StructuredTransaction(prepared, kp.privateKey, nextStates)
            val signedJson = JSONObject(signedStr)
            assertTrue(signedJson.getLong("mass") > 0L)

            val signedInputs = signedJson.getJSONArray("inputs")
            val leaderSig = signedInputs.getJSONObject(0).getString("signatureScript")
            val delegatorSig = signedInputs.getJSONObject(1).getString("signatureScript")
            val kasSig = signedInputs.getJSONObject(2).getString("signatureScript")
            // Leader carries 79c71c23 dispatch tag + ends with leader program
            assertTrue(leaderSig.contains("79c71c23"))
            assertTrue(leaderSig.endsWith(toHex(leaderRedeem)))
            // Delegator carries fd3ef14a dispatch tag + ends with delegator program
            assertTrue(delegatorSig.contains("fd3ef14a"))
            assertTrue(delegatorSig.endsWith(toHex(delegatorRedeem)))
            // Plain P2PK KAS input keeps bare 66-byte signature script
            assertTrue(kasSig.matches(Regex("(?i)^41[0-9a-f]{128}01$")))

            // §10 check: non-zero extensionCommitment on a cell must be refused during prepareForSigning
            val badExtState = leaderState.copy(extensionCommitment = ByteArray(32) { 0x09 })
            val badExtRedeem = com.example.network.kaspa.Kcc20ReferenceProtocol.programFor(badExtState, baseProg)
            val badExtTx = JSONObject(v1TxJson.toString()).apply {
                val inp0 = getJSONArray("inputs").getJSONObject(0)
                inp0.put("redeemScript", toHex(badExtRedeem))
                inp0.getJSONObject("utxoEntry").getJSONObject("scriptPublicKey")
                    .put("script", com.example.network.kaspa.Kcc20ReferenceProtocol.p2shScript(badExtRedeem))
            }
            var extFailed = false
            try {
                DappPsktTransaction.prepareForSigning(badExtTx.toString(), signInputs, kp.publicKeyHex)
            } catch (_: IllegalArgumentException) {
                extFailed = true
            }
            assertTrue("Non-zero extensionCommitment must be refused per §10", extFailed)

            // Version 0 tx carrying output covenant must be refused
            val badV0Tx = JSONObject(v1TxJson.toString()).put("version", 0)
            var v0Failed = false
            try {
                DappPsktTransaction.prepareForSigning(badV0Tx.toString(), signInputs, kp.publicKeyHex)
            } catch (_: IllegalArgumentException) {
                v0Failed = true
            }
            assertTrue("Version 0 transaction with output covenant must be refused", v0Failed)
        } finally {
            kp.wipe()
            kpRecipient.wipe()
        }
    }
    @Test
    fun kcc20OwnerWitnessAbiPreservesLeaderPathAndOwnerBytes() {
        val ownerWitness = byteArrayOf(0x11, 0x22, 0x33)
        val program = byteArrayOf(0x51)
        val script = com.example.network.kaspa.Kcc20ReferenceProtocol.leaderScriptWithOwnerWitness(
            listOf(
                com.example.network.kaspa.Kcc20ReferenceProtocol.CellState(
                    amount = BigInteger.ONE,
                    owner = ByteArray(32) { 0x11 }
                )
            ),
            ownerWitness,
            program
        )
        val pushes = com.example.network.kaspa.Kcc20ReferenceProtocol.parseAllPushes(
            script.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        )
        assertEquals(9, pushes.size)
        assertTrue(pushes[6].contentEquals(byteArrayOf(0x00, 0x11, 0x22, 0x33)))
        assertTrue(pushes.last().contentEquals(program))
    }

    @Test
    fun kcc20CovenantIdOwnerAllowsEmptyLeaderAndDelegatorWitness() {
        val program = byteArrayOf(0x51)
        val nextState = listOf(
            com.example.network.kaspa.Kcc20ReferenceProtocol.CellState(
                amount = BigInteger.ONE,
                owner = ByteArray(32) { 0x22 },
                ownerScheme = 0x04
            )
        )
        val leader = com.example.network.kaspa.Kcc20ReferenceProtocol.leaderScriptWithOwnerWitness(
            nextState, ByteArray(0), program
        )
        val leaderPushes = com.example.network.kaspa.Kcc20ReferenceProtocol.parseAllPushes(
            leader.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        )
        assertTrue(leaderPushes[6].contentEquals(byteArrayOf(0x00)))

        val delegator = com.example.network.kaspa.Kcc20ReferenceProtocol.delegatorScriptWithOwnerWitness(
            ByteArray(0), program
        )
        val delegatorPushes = com.example.network.kaspa.Kcc20ReferenceProtocol.parseAllPushes(
            delegator.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        )
        assertEquals(3, delegatorPushes.size)
        assertTrue(delegatorPushes[0].isEmpty())
        assertTrue(delegatorPushes.last().contentEquals(program))
    }

    @Test
    fun kcc20BorrowWitnessUsesBorrowPathByteAndExactWitnessBytes() {
        val witness = byteArrayOf(0x12, 0x34, 0x56)
        val program = byteArrayOf(0x51)
        val script = com.example.network.kaspa.Kcc20ReferenceProtocol.leaderScriptWithBorrowWitness(
            listOf(
                com.example.network.kaspa.Kcc20ReferenceProtocol.CellState(
                    amount = BigInteger.ONE,
                    owner = ByteArray(32) { 0x11 }
                )
            ),
            witness,
            program
        )
        val pushes = com.example.network.kaspa.Kcc20ReferenceProtocol.parseAllPushes(
            script.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        )
        assertTrue(pushes[6].contentEquals(byteArrayOf(0x01, 0x12, 0x34, 0x56)))
        assertTrue(pushes.last().contentEquals(program))
    }

    @Test
    fun kcc20BorrowThresholdReadsOnlyFirstEightGuardBytesAsSignedMagnitude() {
        val guard = ByteArray(32)
        guard[0] = 0xf4.toByte()
        guard[1] = 0x01
        val threshold = com.example.network.kaspa.Kcc20ReferenceProtocol.effectiveBorrowThreshold(guard)
        assertEquals(BigInteger.valueOf(500), threshold)
        assertEquals(BigInteger.ZERO,
            com.example.network.kaspa.Kcc20ReferenceProtocol.effectiveBorrowThreshold(ByteArray(32)))
    }

}
