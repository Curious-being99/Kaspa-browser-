package com.example.network.kaspa

import com.example.dapp.DappPsktTransaction
import com.example.network.CryptoUtils
import com.example.network.KaspaWalletService
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RustyKaspaV230UpgradeTest {

    private val testMnemonic = "legal winner thank year wave sausage worth useful legal winner thank yellow"
    private val identity = CryptoUtils.deriveKaspaPublicIdentity(testMnemonic, prefix = "kaspa")
    private val publicKeyHex = identity.publicKeyHex

    @Test
    fun testV230ComputeBudgetConstants() {
        // Rusty Kaspa v2.3.0 PR #1074: Standard Schnorr OpCheckSig compute budget
        assertEquals(10, KaspaTransactionEngine.DEFAULT_V1_COMPUTE_BUDGET)
        assertEquals(12, KaspaTransactionEngine.DEFAULT_KCC20_COMPUTE_BUDGET)
        assertEquals(100L, KaspaTransactionEngine.MASS_PER_COMPUTE_BUDGET_UNIT)
        assertEquals(9_999L, KaspaTransactionEngine.SCRIPT_UNITS_FREE_PER_INPUT)
        assertEquals(10_000L, KaspaTransactionEngine.SCRIPT_UNITS_PER_BUDGET_UNIT)
    }

    @Test
    fun testSighashTypeValidation() {
        // By default (allowNonSighashAll = false), only SIGHASH_ALL (1) is permitted
        assertTrue(DappPsktTransaction.isValidKaspaSighashType(KaspaTransactionEngine.SIGHASH_ALL, allowNonSighashAll = false))
        assertFalse(DappPsktTransaction.isValidKaspaSighashType(KaspaTransactionEngine.SIGHASH_NONE, allowNonSighashAll = false))
        assertFalse(DappPsktTransaction.isValidKaspaSighashType(KaspaTransactionEngine.SIGHASH_SINGLE, allowNonSighashAll = false))
        assertFalse(DappPsktTransaction.isValidKaspaSighashType(KaspaTransactionEngine.SIGHASH_ALL or KaspaTransactionEngine.SIGHASH_ANYONECANPAY, allowNonSighashAll = false))

        // When allowNonSighashAll = true (Rusty Kaspa v2.3.0 PR #1135), valid Kaspa sighash types are permitted
        assertTrue(DappPsktTransaction.isValidKaspaSighashType(KaspaTransactionEngine.SIGHASH_ALL, allowNonSighashAll = true))
        assertTrue(DappPsktTransaction.isValidKaspaSighashType(KaspaTransactionEngine.SIGHASH_NONE, allowNonSighashAll = true))
        assertTrue(DappPsktTransaction.isValidKaspaSighashType(KaspaTransactionEngine.SIGHASH_SINGLE, allowNonSighashAll = true))
        assertTrue(DappPsktTransaction.isValidKaspaSighashType(KaspaTransactionEngine.SIGHASH_ALL or KaspaTransactionEngine.SIGHASH_ANYONECANPAY, allowNonSighashAll = true))
        assertTrue(DappPsktTransaction.isValidKaspaSighashType(KaspaTransactionEngine.SIGHASH_NONE or KaspaTransactionEngine.SIGHASH_ANYONECANPAY, allowNonSighashAll = true))
        assertTrue(DappPsktTransaction.isValidKaspaSighashType(KaspaTransactionEngine.SIGHASH_SINGLE or KaspaTransactionEngine.SIGHASH_ANYONECANPAY, allowNonSighashAll = true))

        // Invalid sighash flags are strictly rejected
        assertFalse(DappPsktTransaction.isValidKaspaSighashType(0, allowNonSighashAll = true))
        assertFalse(DappPsktTransaction.isValidKaspaSighashType(3, allowNonSighashAll = true))
        assertFalse(DappPsktTransaction.isValidKaspaSighashType(7, allowNonSighashAll = true))
        assertFalse(DappPsktTransaction.isValidKaspaSighashType(0x10, allowNonSighashAll = true))
        assertFalse(DappPsktTransaction.isValidKaspaSighashType(0x40, allowNonSighashAll = true))
        assertFalse(DappPsktTransaction.isValidKaspaSighashType(0xff, allowNonSighashAll = true))
    }

    private fun sampleTransactionJson(allowNonSighashAll: Boolean = false): String {
        val userScript = "20" + publicKeyHex + "ac"
        val inputs = JSONArray().put(
            JSONObject()
                .put("previousOutpoint", JSONObject().put("transactionId", "a1".repeat(32)).put("index", 0))
                .put("signatureScript", "")
                .put("sequence", 0)
                .put("sigOpCount", 1)
                .put("utxoEntry", JSONObject()
                    .put("amount", "100000000")
                    .put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript))
                    .put("blockDaaScore", "50000")
                    .put("isCoinbase", false)
                )
        )
        val outputs = JSONArray().put(
            JSONObject()
                .put("amount", "99000000")
                .put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript))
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
        if (allowNonSighashAll) {
            tx.put("allowNonSighashAll", true)
        }
        return tx.toString()
    }

    @Test
    fun testPsktRejectsNonSighashAllByDefault() {
        val txJson = sampleTransactionJson(allowNonSighashAll = false)
        val signInputs = JSONArray().put(
            JSONObject()
                .put("index", 0)
                .put("sighashType", KaspaTransactionEngine.SIGHASH_NONE)
        )

        val ex = assertThrows(IllegalArgumentException::class.java) {
            DappPsktTransaction.prepareForSigning(
                txJsonString = txJson,
                signInputsJson = signInputs,
                walletPublicKeyHex = publicKeyHex,
                allowNonSighashAll = false
            )
        }
        assertTrue(ex.message?.contains("Only SIGHASH_ALL (1) is supported") == true)
    }

    @Test
    fun testPsktPermitsNonSighashAllWhenExplicitlyEnabled() {
        val txJson = sampleTransactionJson(allowNonSighashAll = true)
        val signInputs = JSONArray().put(
            JSONObject()
                .put("index", 0)
                .put("sighashType", KaspaTransactionEngine.SIGHASH_NONE)
        )

        val prepared = DappPsktTransaction.prepareForSigning(
            txJsonString = txJson,
            signInputsJson = signInputs,
            walletPublicKeyHex = publicKeyHex,
            allowNonSighashAll = true
        )
        assertNotNull(prepared)
        assertEquals(1, prepared.signInputs.size)
        assertEquals(KaspaTransactionEngine.SIGHASH_NONE, prepared.signInputs[0].sighashType)
        assertTrue(prepared.allowNonSighashAll)
    }

    @Test
    fun testPsktRejectsUndefinedSighashTypeEvenWithAllowNonSighashAll() {
        val txJson = sampleTransactionJson(allowNonSighashAll = true)
        val signInputs = JSONArray().put(
            JSONObject()
                .put("index", 0)
                .put("sighashType", 0x33) // invalid bits
        )

        val ex = assertThrows(IllegalArgumentException::class.java) {
            DappPsktTransaction.prepareForSigning(
                txJsonString = txJson,
                signInputsJson = signInputs,
                walletPublicKeyHex = publicKeyHex,
                allowNonSighashAll = true
            )
        }
        assertTrue(ex.message?.contains("Unsupported or invalid sighash type") == true)
    }

    @Test
    fun testParseUtxoItemWithCovenantId() {
        val service = KaspaWalletService()
        val covId = "bb".repeat(32)
        val utxoJson = JSONObject()
            .put("outpoint", JSONObject().put("transactionId", "cc".repeat(32)).put("index", 1))
            .put("utxoEntry", JSONObject()
                .put("amount", "50000000")
                .put("scriptPublicKey", JSONObject().put("version", 0).put("script", "20" + publicKeyHex + "ac"))
                .put("blockDaaScore", "123456")
                .put("isCoinbase", false)
                .put("covenantId", covId)
            )

        val parsed = service.parseUtxoItem(utxoJson)
        assertNotNull(parsed)
        assertEquals("cc".repeat(32), parsed!!.outpoint.transactionId)
        assertEquals(1L, parsed.outpoint.index)
        assertEquals(50000000L, parsed.amount)
        assertEquals(covId, parsed.utxoEntry.covenantId)
        assertEquals(123456L, parsed.utxoEntry.blockDaaScore)
    }

    @Test
    fun testGetTransactionsByAcceptingBlockRequiresHashOrDaa() = runBlocking {
        val service = KaspaWalletService()
        val ex = assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                service.getTransactionsByAcceptingBlock(blockHash = null, daaScore = null)
            }
        }
        assertTrue(ex.message?.contains("Either blockHash or daaScore must be provided") == true)
    }
}
