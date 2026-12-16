package com.example.network.kaspa

import com.example.network.CryptoUtils
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.math.BigInteger

/**
 * Official Kaspa BlockDAG Transaction & Cryptographic Sighash Engine
 * Strictly follows Rusty-Kaspa (kaspa-consensus-core, kaspa-txscript, kaspa-wallet-core) standard.
 */
object KaspaTransactionEngine {

    // Domain separation keys from rusty-kaspa / kaspa-hashes
    val KEY_TRANSACTION_SIGNING_HASH: ByteArray = "TransactionSigningHash".toByteArray(Charsets.UTF_8)
    val KEY_TRANSACTION_HASH: ByteArray = "TransactionHash".toByteArray(Charsets.UTF_8)
    val KEY_TRANSACTION_ID: ByteArray = "TransactionID".toByteArray(Charsets.UTF_8)
    val KEY_PERSONAL_MESSAGE_HASH: ByteArray = "PersonalMessageSigningHash".toByteArray(Charsets.UTF_8)
    val KEY_COVENANT_ID_HASH: ByteArray = "CovenantIDHash".toByteArray(Charsets.UTF_8)

    // Kaspa Sighash Flags
    const val SIGHASH_ALL = 0x01
    const val SIGHASH_NONE = 0x02
    const val SIGHASH_SINGLE = 0x04
    const val SIGHASH_ANYONECANPAY = 0x80
    const val SIGHASH_MASK = 0x07

    // Default Subnetwork ID for native Kaspa L1 transactions (20 zero bytes)
    const val DEFAULT_SUBNETWORK_ID = "0000000000000000000000000000000000000000"

    // ==========================================
    // Data Models (matching RpcTransaction in rusty-kaspa)
    // ==========================================

    data class KaspaOutpoint(
        val transactionId: String,
        val index: Long
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("transactionId", transactionId)
            put("transaction_id", transactionId)
            put("txId", transactionId)
            put("index", index)
            put("outputIndex", index)
        }

        fun toRestSubmitJson(): JSONObject = JSONObject().apply {
            put("transactionId", transactionId)
            put("index", index)
        }

        companion object {
            fun fromJson(json: JSONObject): KaspaOutpoint {
                val txId = json.optString("transactionId", json.optString("transaction_id", ""))
                val idx = json.optLong("index", 0L)
                return KaspaOutpoint(txId, idx)
            }
        }
    }

    data class KaspaScriptPublicKey(
        val version: Int = 0,
        val script: String
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("version", version)
            put("scriptPublicKey", script)
            put("script", script)
        }

        fun toRestSubmitJson(): JSONObject = JSONObject().apply {
            put("version", version)
            put("scriptPublicKey", script)
        }

        companion object {
            fun fromJson(json: JSONObject): KaspaScriptPublicKey {
                val explicitVersion = sequenceOf("version", "scriptPublicKeyVersion", "script_public_key_version")
                    .firstOrNull { json.has(it) && !json.isNull(it) }
                    ?.let { json.optInt(it, 0) }
                val script = json.optString("scriptPublicKey",
                    json.optString("script_public_key",
                    json.optString("script", "")))
                return parseFlatScriptPublicKey(script, explicitVersion)
            }
        }
    }

    fun parseFlatScriptPublicKey(rawScript: String, explicitVersion: Int? = null): KaspaScriptPublicKey {
        val clean = rawScript.trim().removePrefix("0x").lowercase()
        require(clean.isNotEmpty() && clean.length % 2 == 0 && clean.matches(Regex("[0-9a-f]+"))) {
            "Malformed flat script public key"
        }
        return if (explicitVersion == null && clean.startsWith("0000")) {
            KaspaScriptPublicKey(version = 0, script = clean.substring(4))
        } else {
            KaspaScriptPublicKey(version = explicitVersion ?: 0, script = clean)
        }
    }

    data class KaspaUtxoEntry(
        val amount: Long,
        val scriptPublicKey: KaspaScriptPublicKey,
        val blockDaaScore: Long = 0L,
        val isCoinbase: Boolean = false,
        val covenantId: String? = null
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("amount", amount.toString())
            put("scriptPublicKey", scriptPublicKey.toJson())
            put("script_public_key", scriptPublicKey.toJson())
            put("blockDaaScore", blockDaaScore.toString())
            put("block_daa_score", blockDaaScore.toString())
            put("isCoinbase", isCoinbase)
            put("is_coinbase", isCoinbase)
            if (!covenantId.isNullOrBlank()) {
                put("covenantId", covenantId.lowercase())
                put("covenant_id", covenantId.lowercase())
            }
        }

        companion object {
            fun fromJson(json: JSONObject): KaspaUtxoEntry {
                val amt = json.optLong("amount", json.optString("amount", "0").toLongOrNull() ?: 0L)
                val scriptObj = json.optJSONObject("scriptPublicKey") ?: json.optJSONObject("script_public_key")
                val scriptPubKey = if (scriptObj != null) {
                    KaspaScriptPublicKey.fromJson(scriptObj)
                } else {
                    val rawScript = json.optString("scriptPublicKey",
                        json.optString("script_public_key",
                        json.optString("script", "")))
                    val explicitVersion = sequenceOf("version", "scriptPublicKeyVersion", "script_public_key_version")
                        .firstOrNull { json.has(it) && !json.isNull(it) }
                        ?.let { json.optInt(it, 0) }
                    parseFlatScriptPublicKey(rawScript, explicitVersion)
                }
                val daa = json.optLong("blockDaaScore", json.optLong("block_daa_score", 0L))
                val isCoinbase = json.optBoolean("isCoinbase", json.optBoolean("is_coinbase", false))
                val rawCov = json.optString("covenantId", json.optString("covenant_id", ""))
                    .ifBlank {
                        val covObj = json.optJSONObject("covenant")
                        covObj?.optString("covenantId", covObj.optString("covenant_id", "")) ?: ""
                    }
                    .trim()
                    .lowercase()
                    .removePrefix("0x")
                val covenantId = rawCov.takeIf { it.isNotBlank() && it != "null" }
                return KaspaUtxoEntry(amt, scriptPubKey, daa, isCoinbase, covenantId)
            }
        }
    }

    data class KaspaUtxo(
        val outpoint: KaspaOutpoint,
        val utxoEntry: KaspaUtxoEntry
    ) {
        val amount: Long get() = utxoEntry.amount
    }

    data class KaspaTransactionInput(
        val previousOutpoint: KaspaOutpoint,
        var signatureScript: String = "",
        val sequence: Long = 0L,
        val sigOpCount: Int = 1,
        val computeBudget: Int = 0
    ) {
        fun toJson(txVersion: Int = 0): JSONObject = JSONObject().apply {
            val opJson = previousOutpoint.toJson()
            put("previousOutpoint", opJson)
            put("previous_outpoint", opJson)
            put("outpoint", opJson)
            put("signatureScript", signatureScript)
            put("signature_script", signatureScript)
            put("sequence", sequence)
            put("sigOpCount", if (txVersion >= 1) 0 else sigOpCount)
            put("sig_op_count", if (txVersion >= 1) 0 else sigOpCount)
            if (txVersion >= 1 || computeBudget > 0) {
                put("computeBudget", computeBudget)
                put("compute_budget", computeBudget)
            }
        }

        fun toRestSubmitJson(txVersion: Int = 0): JSONObject = JSONObject().apply {
            put("previousOutpoint", previousOutpoint.toRestSubmitJson())
            put("signatureScript", signatureScript)
            put("sequence", sequence)
            put("sigOpCount", if (txVersion >= 1) 0 else sigOpCount)
            if (txVersion >= 1 || computeBudget > 0) {
                put("computeBudget", computeBudget)
            }
        }
    }

    data class KaspaCovenantBinding(
        val authorizingInput: Int = 0,
        val covenantId: String
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("authorizingInput", authorizingInput)
            put("authorizing_input", authorizingInput)
            put("covenantId", covenantId)
            put("covenant_id", covenantId)
        }

        fun toRestSubmitJson(): JSONObject = JSONObject().apply {
            put("authorizingInput", authorizingInput)
            put("covenantId", covenantId.lowercase())
        }
    }

    data class KaspaTransactionOutput(
        val amount: Long,
        val scriptPublicKey: KaspaScriptPublicKey,
        val covenant: KaspaCovenantBinding? = null
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("amount", amount)
            put("value", amount)
            put("scriptPublicKey", scriptPublicKey.toJson())
            put("script_public_key", scriptPublicKey.toJson())
            if (covenant != null) {
                put("covenant", covenant.toJson())
            }
        }

        fun toRestSubmitJson(): JSONObject = JSONObject().apply {
            put("amount", amount)
            put("scriptPublicKey", scriptPublicKey.toRestSubmitJson())
            if (covenant != null) {
                put("covenant", covenant.toRestSubmitJson())
            }
        }
    }

    // Kaspa Consensus & Mass Constants (rusty-kaspa / kaspa-consensus-core)
    const val SOMPI_PER_KAS = 100_000_000L
    // Product-level minimum fee floor: 0.0056 KAS = 560,000 sompi.
    const val MINIMUM_WALLET_TRANSACTION_FEE_SOMPIS = 560_000L
    const val SOMPI_PER_KAS_DOUBLE = 100_000_000.0
    const val STORAGE_MASS_PARAMETER = 1_000_000_000_000L // 10^12 = SOMPI_PER_KAS * 10,000 (KIP-0009)
    const val MASS_PER_TX_BYTE = 1L
    const val MASS_PER_SCRIPT_PUB_KEY_BYTE = 10L
    const val MASS_PER_SIG_OP = 1000L
    // Rusty-Kaspa v2.3.0 transaction v1 compute budget & mass limits (consensus/core/src/mass & config/params.rs)
    const val DEFAULT_V1_COMPUTE_BUDGET = 10
    const val DEFAULT_KCC20_COMPUTE_BUDGET = 12
    const val MASS_PER_COMPUTE_BUDGET_UNIT = 100L
    const val SCRIPT_UNITS_FREE_PER_INPUT = 9_999L
    const val SCRIPT_UNITS_PER_BUDGET_UNIT = 10_000L
    const val TRANSIENT_BYTE_TO_MASS_FACTOR = 4L
    const val MAXIMUM_V1_COMPUTE_MASS = 500_000L
    const val MAXIMUM_V1_STORAGE_MASS = 500_000L
    const val MAXIMUM_V1_TRANSIENT_MASS = 1_000_000L
    // Kaspa v0 mempool standard rule: maximum allowed mass for an individual transaction is 100,000 grams.
    const val MAXIMUM_STANDARD_TRANSACTION_MASS = 100_000L
    // Kaspa consensus rule: maximum allowed mass for an entire block (all transactions combined) is 500,000 grams.
    const val MAXIMUM_BLOCK_MASS = 500_000L
    // Advisory client-side batching threshold for a single transaction.
    const val CLIENT_SOFT_TRANSACTION_MASS_LIMIT = 100_000L
    // Toccata RPC submission policy: minimum standard rate is 100 sompi per gram.
    const val DEFAULT_SOMPI_PER_MASS = 100L
    // Deprecated legacy display constants retained for source compatibility only.
    // They are not used as transaction fee floors; fees are calculated from mass and policy.
    const val PRIORITY_FEE_SOMPIS = 690_000L
    const val NORMAL_FEE_SOMPIS = 570_000L
    const val FAST_FEE_SOMPIS = 690_000L
    const val MINIMUM_NETWORK_FEE_SOMPIS = 570_000L
    const val RUSTY_KASPA_MINIMUM_FEE_SOMPIS = 570_000L
    const val DUST_THRESHOLD_SOMPIS = 2_000_000L // 0.02 KAS (outputs below this incur high storage mass per KIP-9)
    const val STANDARD_SIGNATURE_SCRIPT_BYTES = 66 // 1 (0x41) + 64 (Schnorr Sig) + 1 (SIGHASH_ALL)
    const val STANDARD_P2PK_SCRIPT_BYTES = 34 // 1 (0x20) + 32 (pubkey) + 1 (0xac)

    fun sompiToKas(sompis: Long): Double = sompis / SOMPI_PER_KAS_DOUBLE
    fun kasToSompi(kas: Double): Long = Math.round(kas * SOMPI_PER_KAS_DOUBLE)
    fun formatKas(kas: Double): String = String.format(java.util.Locale.US, "%.8f", kas).trimEnd('0').trimEnd('.')
    fun formatKasPadded(kas: Double): String = String.format(java.util.Locale.US, "%.8f", kas)

    data class DynamicFeeEstimate(
        val feeSompi: Long,
        val feeKas: Double,
        val feeKasFormatted: String,
        val estimatedSize: Long,
        val computeMass: Long,
        val storageMass: Long,
        val totalMass: Long,
        val feerateSompiPerGram: Long
    )

    data class TransactionPlan(
        val selectedUtxos: List<KaspaUtxo>,
        val calculatedMass: Long,
        val feeSompis: Long,
        val feeKas: Double,
        val changeSompis: Long,
        val isSufficient: Boolean,
        val requiredTotalSompis: Long,
        val accumulatedSompis: Long,
        val sompiPerMass: Long = DEFAULT_SOMPI_PER_MASS
    )

    data class KaspaTransaction(
        val version: Int = 0,
        val inputs: List<KaspaTransactionInput>,
        val outputs: List<KaspaTransactionOutput>,
        val lockTime: Long = 0L,
        val subnetworkId: String = DEFAULT_SUBNETWORK_ID,
        val gas: Long = 0L,
        val payload: String = "",
        var mass: Long = 0L
    ) {
        /**
         * Calculates authentic Kaspa BlockDAG transaction mass (compute + serialized size + storage mass)
         * according to rusty-kaspa consensus rules.
         */
        fun calculateMass(): Long {
            return KaspaTransactionEngine.calculateMass(this)
        }

        fun toJson(): JSONObject = JSONObject().apply {
            put("version", version)
            val inputsArr = JSONArray()
            inputs.forEach { inputsArr.put(it.toJson(version)) }
            put("inputs", inputsArr)

            val outputsArr = JSONArray()
            outputs.forEach { outputsArr.put(it.toJson()) }
            put("outputs", outputsArr)

            put("lockTime", lockTime)
            put("subnetworkId", subnetworkId)
            put("gas", gas)
            put("payload", payload)
            put("mass", if (mass > 0L) mass else calculateMass())
        }

        fun toRestSubmitJson(): JSONObject = JSONObject().apply {
            put("version", version)
            val inputsArr = JSONArray()
            inputs.forEach { inputsArr.put(it.toRestSubmitJson(version)) }
            put("inputs", inputsArr)

            val outputsArr = JSONArray()
            outputs.forEach { outputsArr.put(it.toRestSubmitJson()) }
            put("outputs", outputsArr)

            put("lockTime", lockTime)
            put("subnetworkId", subnetworkId)
            put("gas", gas)
            put("payload", payload)
        }
    }

    // ==========================================
    // Kaspa Address to ScriptPublicKey (pay_to_address_script)
    // ==========================================

    /**
     * Decodes a Kaspa address into its canonical ScriptPublicKey
     * P2PK Schnorr (version 0): 0x20 + 32-byte pubkey + 0xac (OP_CHECKSIG)
     * P2PK ECDSA (version 1): 0x21 + 33-byte pubkey + 0xac (OP_CHECKSIG)
     * P2SH (version 8): 0xaa + 0x20 + 32-byte hash + 0x87 (OP_EQUAL)
     */
    fun addressToScriptPublicKey(address: String): KaspaScriptPublicKey = decodeAddressToScriptPublicKey(address)

    fun decodeAddressToScriptPublicKey(address: String): KaspaScriptPublicKey {
        val trimmed = address.trim().lowercase()
        val colonIdx = trimmed.indexOf(':')
        if (colonIdx < 0) {
            throw IllegalArgumentException("Invalid Kaspa address: missing network prefix (e.g. kaspa:)")
        }
        val prefix = trimmed.substring(0, colonIdx)
        val payloadStr = trimmed.substring(colonIdx + 1)

        val charset = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
        val data5Bit = ByteArray(payloadStr.length)
        for (i in payloadStr.indices) {
            val idx = charset.indexOf(payloadStr[i])
            if (idx < 0) {
                throw IllegalArgumentException("Invalid CashAddr character '${payloadStr[i]}' in address")
            }
            data5Bit[i] = idx.toByte()
        }

        if (CryptoUtils.kaspaPolymod(prefix, data5Bit) != 0L) {
            throw IllegalArgumentException("Kaspa address checksum verification failed for $address")
        }

        if (data5Bit.size < 8) {
            throw IllegalArgumentException("Kaspa address payload is too short")
        }

        val payloadWithoutChecksum = data5Bit.copyOfRange(0, data5Bit.size - 8)
        val rawBytes = convert5To8Bits(payloadWithoutChecksum)
        if (rawBytes.isEmpty()) {
            throw IllegalArgumentException("Failed to decode 5-bit address payload to 8-bit bytes")
        }

        val version = rawBytes[0].toInt() and 0xff
        val pubKeyBytes = rawBytes.copyOfRange(1, rawBytes.size)
        val pubKeyHex = pubKeyBytes.joinToString("") { "%02x".format(it) }

        val scriptHex = when (version) {
            0 -> "20" + pubKeyHex + "ac" // P2PK Schnorr: OP_DATA_32 (0x20) + 32 bytes + OP_CHECKSIG (0xac)
            1 -> "21" + pubKeyHex + "ac" // P2PK ECDSA: OP_DATA_33 (0x21) + 33 bytes + OP_CHECKSIG (0xac)
            8 -> "aa20" + pubKeyHex + "87" // P2SH: OP_BLAKE2B (0xaa) + OP_DATA_32 (0x20) + 32 bytes + OP_EQUAL (0x87)
            else -> "20" + pubKeyHex + "ac"
        }

        return KaspaScriptPublicKey(version = 0, script = scriptHex)
    }

    fun payToPubKeyScript(pubKey32Bytes: ByteArray): KaspaScriptPublicKey {
        val pubKeyHex = pubKey32Bytes.joinToString("") { "%02x".format(it) }
        return KaspaScriptPublicKey(version = 0, script = "20" + pubKeyHex + "ac")
    }

    private fun convert5To8Bits(data5Bit: ByteArray): ByteArray {
        var acc = 0
        var bits = 0
        val out = mutableListOf<Byte>()
        val maxv = 255
        for (value in data5Bit) {
            val b = value.toInt() and 0x1f
            acc = (acc shl 5) or b
            bits += 5
            while (bits >= 8) {
                bits -= 8
                out.add(((acc ushr bits) and maxv).toByte())
            }
        }
        return out.toByteArray()
    }

    // ==========================================
    // Kaspa Rusty Little-Endian Binary Encoders
    // ==========================================

    private fun writeUInt16LE(stream: ByteArrayOutputStream, value: Int) {
        stream.write(value and 0xff)
        stream.write((value ushr 8) and 0xff)
    }

    private fun writeUInt32LE(stream: ByteArrayOutputStream, value: Long) {
        stream.write((value and 0xffL).toInt())
        stream.write(((value ushr 8) and 0xffL).toInt())
        stream.write(((value ushr 16) and 0xffL).toInt())
        stream.write(((value ushr 24) and 0xffL).toInt())
    }

    private fun writeUInt64LE(stream: ByteArrayOutputStream, value: Long) {
        for (i in 0 until 8) {
            stream.write(((value ushr (i * 8)) and 0xffL).toInt())
        }
    }

    private fun writeByte(stream: ByteArrayOutputStream, value: Byte) {
        stream.write(value.toInt() and 0xff)
    }

    private fun writeHex(stream: ByteArrayOutputStream, hexStr: String) {
        if (hexStr.isBlank()) return
        val clean = if (hexStr.length % 2 != 0) "0$hexStr" else hexStr
        val bytes = hexToBytes(clean)
        stream.write(bytes)
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim().removePrefix("0x")
        if (clean.isEmpty()) return ByteArray(0)
        val len = clean.length
        val data = ByteArray(len / 2)
        var i = 0
        while (i < len) {
            data[i / 2] = ((Character.digit(clean[i], 16) shl 4) + Character.digit(clean[i + 1], 16)).toByte()
            i += 2
        }
        return data
    }

    private fun decodeCovenantId(value: String): ByteArray {
        val clean = value.trim().replace(Regex("(?i)^0x"), "")
        require(clean.length == 64 && clean.matches(Regex("[0-9a-fA-F]{64}"))) {
            "Covenant ID must be a 32-byte hexadecimal value"
        }
        return ByteArray(32) { index ->
            clean.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }

    private fun writeSighashOutput(stream: ByteArrayOutputStream, output: KaspaTransactionOutput, transactionVersion: Int) {
        writeUInt64LE(stream, output.amount)
        writeUInt16LE(stream, output.scriptPublicKey.version)
        val scriptBytes = hexToBytes(output.scriptPublicKey.script)
        writeUInt64LE(stream, scriptBytes.size.toLong())
        stream.write(scriptBytes)
        if (transactionVersion >= 1) {
            val covenant = output.covenant
            writeByte(stream, (if (covenant == null) 0 else 1).toByte())
            if (covenant != null) {
                require(covenant.authorizingInput in 0..0xffff) { "Covenant authorizing input is outside the u16 range" }
                val covenantId = decodeCovenantId(covenant.covenantId)
                writeUInt16LE(stream, covenant.authorizingInput)
                stream.write(covenantId)
            }
        }
    }

    // ==========================================
    // Kaspa Rusty Sighash Calculation (calc_schnorr_signature_hash)
    // ==========================================

    /**
     * Calculates the exact BIP-143 style Kaspa Transaction Signing Hash
     * strictly adhering to kaspa-consensus-core & kaspa-txscript algorithms.
     */
    fun calcSchnorrSignatureHash(
        tx: KaspaTransaction,
        inputIndex: Int,
        sigHashType: Int = SIGHASH_ALL,
        utxoEntry: KaspaUtxoEntry
    ): ByteArray {
        require(inputIndex in tx.inputs.indices) { "Input index $inputIndex out of bounds (inputs size: ${tx.inputs.size})" }

        // 1. previousOutputsHash (32 bytes)
        val previousOutputsHash: ByteArray = if ((sigHashType and SIGHASH_ANYONECANPAY) == 0) {
            val bos = ByteArrayOutputStream()
            for (input in tx.inputs) {
                val txIdBytes = hexToBytes(input.previousOutpoint.transactionId)
                val padTxId = if (txIdBytes.size == 32) txIdBytes else ByteArray(32).also {
                    System.arraycopy(txIdBytes, 0, it, 0, minOf(txIdBytes.size, 32))
                }
                bos.write(padTxId)
                writeUInt32LE(bos, input.previousOutpoint.index)
            }
            CryptoUtils.blake2b256(bos.toByteArray(), KEY_TRANSACTION_SIGNING_HASH)
        } else {
            ByteArray(32)
        }

        // 2. sequencesHash (32 bytes)
        val sequencesHash: ByteArray = if (
            (sigHashType and SIGHASH_ANYONECANPAY) == 0 &&
            (sigHashType and SIGHASH_MASK) != SIGHASH_SINGLE &&
            (sigHashType and SIGHASH_MASK) != SIGHASH_NONE
        ) {
            val bos = ByteArrayOutputStream()
            for (input in tx.inputs) {
                writeUInt64LE(bos, input.sequence)
            }
            CryptoUtils.blake2b256(bos.toByteArray(), KEY_TRANSACTION_SIGNING_HASH)
        } else {
            ByteArray(32)
        }

        val sigOpCountsHash: ByteArray? = if (tx.version < 1) {
            if ((sigHashType and SIGHASH_ANYONECANPAY) == 0) {
                val bos = ByteArrayOutputStream()
                for (input in tx.inputs) writeByte(bos, input.sigOpCount.toByte())
                CryptoUtils.blake2b256(bos.toByteArray(), KEY_TRANSACTION_SIGNING_HASH)
            } else ByteArray(32)
        } else null

        // 4. Input-specific data for inputIndex
        val inputBos = ByteArrayOutputStream()
        val currentInput = tx.inputs[inputIndex]
        val txIdBytes = hexToBytes(currentInput.previousOutpoint.transactionId)
        val padTxId = if (txIdBytes.size == 32) txIdBytes else ByteArray(32).also {
            System.arraycopy(txIdBytes, 0, it, 0, minOf(txIdBytes.size, 32))
        }
        inputBos.write(padTxId)
        writeUInt32LE(inputBos, currentInput.previousOutpoint.index)
        writeUInt16LE(inputBos, utxoEntry.scriptPublicKey.version)
        val scriptBytes = hexToBytes(utxoEntry.scriptPublicKey.script)
        writeUInt64LE(inputBos, scriptBytes.size.toLong())
        inputBos.write(scriptBytes)
        writeUInt64LE(inputBos, utxoEntry.amount)
        writeUInt64LE(inputBos, currentInput.sequence)
        if (tx.version < 1) writeByte(inputBos, currentInput.sigOpCount.toByte())
        val inputSpecificData = inputBos.toByteArray()

        // 5. outputsHash (32 bytes)
        val outputsHash: ByteArray = when (sigHashType and SIGHASH_MASK) {
            SIGHASH_ALL -> {
                val bos = ByteArrayOutputStream()
                for (output in tx.outputs) {
                    writeSighashOutput(bos, output, tx.version)
                }
                CryptoUtils.blake2b256(bos.toByteArray(), KEY_TRANSACTION_SIGNING_HASH)
            }
            SIGHASH_SINGLE -> {
                if (inputIndex < tx.outputs.size) {
                    val bos = ByteArrayOutputStream()
                    val output = tx.outputs[inputIndex]
                    writeSighashOutput(bos, output, tx.version)
                    CryptoUtils.blake2b256(bos.toByteArray(), KEY_TRANSACTION_SIGNING_HASH)
                } else {
                    ByteArray(32)
                }
            }
            else -> ByteArray(32)
        }

        // 6. Payload hash (32 bytes) - rusty-kaspa consensus: ZERO_HASH for native tx with empty payload
        val isNativeSubnetwork = tx.subnetworkId.isBlank() || 
            tx.subnetworkId == DEFAULT_SUBNETWORK_ID || 
            hexToBytes(tx.subnetworkId).all { it == 0.toByte() }
        val payloadHash: ByteArray = if (isNativeSubnetwork && tx.payload.isBlank()) {
            ByteArray(32) // ZERO_HASH
        } else {
            val payloadBytes = hexToBytes(tx.payload)
            val pBos = ByteArrayOutputStream()
            writeUInt64LE(pBos, payloadBytes.size.toLong())
            pBos.write(payloadBytes)
            CryptoUtils.blake2b256(pBos.toByteArray(), KEY_TRANSACTION_SIGNING_HASH)
        }

        // 7. Subnetwork ID (20 bytes)
        val subnetworkBytes = hexToBytes(tx.subnetworkId)
        val padSubnetwork = if (subnetworkBytes.size == 20) subnetworkBytes else ByteArray(20)

        // 8. Combine into outer sighash buffer
        val totalBos = ByteArrayOutputStream()
        writeUInt16LE(totalBos, tx.version)
        totalBos.write(previousOutputsHash)
        totalBos.write(sequencesHash)
        sigOpCountsHash?.let { totalBos.write(it) }
        totalBos.write(inputSpecificData)
        totalBos.write(outputsHash)
        writeUInt64LE(totalBos, tx.lockTime)
        totalBos.write(padSubnetwork)
        writeUInt64LE(totalBos, tx.gas)
        totalBos.write(payloadHash)
        // Kaspa BIP-143 specification: SigHashType is strictly serialized as 1-byte unsigned (single byte)
        writeByte(totalBos, sigHashType.toByte())

        // Final digest with TransactionSigningHash key
        return CryptoUtils.blake2b256(totalBos.toByteArray(), KEY_TRANSACTION_SIGNING_HASH)
    }

    // ==========================================
    // Kaspa Non-Malleable Transaction ID (calc_tx_id)
    // Strictly follows rusty-kaspa consensus rules (Blake2b-256 with key "TransactionID")
    // ==========================================

    /**
     * Calculates the non-malleable Kaspa Transaction ID (Blake2b-256 with key "TransactionID")
     * following rusty-kaspa consensus rules.
     * Note: Signature scripts and sigOpCounts are excluded for version 0 transactions.
     */
    fun calcTransactionId(tx: KaspaTransaction): String {
        val bos = ByteArrayOutputStream()
        writeUInt16LE(bos, tx.version)
        writeUInt64LE(bos, tx.inputs.size.toLong())

        for (input in tx.inputs) {
            val txIdBytes = hexToBytes(input.previousOutpoint.transactionId)
            val padTxId = if (txIdBytes.size == 32) txIdBytes else ByteArray(32).also {
                System.arraycopy(txIdBytes, 0, it, 0, minOf(txIdBytes.size, 32))
            }
            bos.write(padTxId)
            writeUInt32LE(bos, input.previousOutpoint.index)
            // Excludes signatureScript (writes 0-length slice), sigOpCount, and v1 computeBudget.
            writeUInt64LE(bos, 0L)
            writeUInt64LE(bos, input.sequence)
        }

        writeUInt64LE(bos, tx.outputs.size.toLong())
        for (output in tx.outputs) {
            writeSighashOutput(bos, output, tx.version)
        }

        writeUInt64LE(bos, tx.lockTime)
        val subnetworkBytes = hexToBytes(tx.subnetworkId)
        val padSubnetwork = if (subnetworkBytes.size == 20) subnetworkBytes else ByteArray(20)
        bos.write(padSubnetwork)
        writeUInt64LE(bos, tx.gas)

        val payloadBytes = hexToBytes(tx.payload)
        writeUInt64LE(bos, payloadBytes.size.toLong())
        bos.write(payloadBytes)

        val digest = CryptoUtils.blake2b256(bos.toByteArray(), KEY_TRANSACTION_ID)
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * Calculates the transaction hash (committing to mass, signatures, compute budgets/sigOpCounts, and covenant bindings).
     */
    fun calcTransactionHash(tx: KaspaTransaction): String {
        val bos = ByteArrayOutputStream()
        writeUInt16LE(bos, tx.version)
        writeUInt64LE(bos, tx.inputs.size.toLong())

        for (input in tx.inputs) {
            val txIdBytes = hexToBytes(input.previousOutpoint.transactionId)
            val padTxId = if (txIdBytes.size == 32) txIdBytes else ByteArray(32).also {
                System.arraycopy(txIdBytes, 0, it, 0, minOf(txIdBytes.size, 32))
            }
            bos.write(padTxId)
            writeUInt32LE(bos, input.previousOutpoint.index)
            val sigScriptBytes = hexToBytes(input.signatureScript)
            writeUInt64LE(bos, sigScriptBytes.size.toLong())
            bos.write(sigScriptBytes)
            if (tx.version >= 1) {
                writeUInt16LE(bos, input.computeBudget.coerceIn(0, 0xffff))
            } else {
                writeByte(bos, input.sigOpCount.toByte())
            }
            writeUInt64LE(bos, input.sequence)
        }

        writeUInt64LE(bos, tx.outputs.size.toLong())
        for (output in tx.outputs) {
            writeSighashOutput(bos, output, tx.version)
        }

        writeUInt64LE(bos, tx.lockTime)
        val subnetworkBytes = hexToBytes(tx.subnetworkId)
        val padSubnetwork = if (subnetworkBytes.size == 20) subnetworkBytes else ByteArray(20)
        bos.write(padSubnetwork)
        writeUInt64LE(bos, tx.gas)

        val payloadBytes = hexToBytes(tx.payload)
        writeUInt64LE(bos, payloadBytes.size.toLong())
        bos.write(payloadBytes)

        if (tx.mass > 0L) {
            writeUInt64LE(bos, tx.mass)
        }

        val digest = CryptoUtils.blake2b256(bos.toByteArray(), KEY_TRANSACTION_HASH)
        return digest.joinToString("") { "%02x".format(it) }
    }

    // ==========================================
    // Transaction Signing (BIP-340 Schnorr + 0x41 signatureScript)
    // ==========================================

    data class KaspaSignInput(
        val index: Int,
        val sighashType: Int = SIGHASH_ALL,
        val redeemScript: String = "",
        val isDappSigning: Boolean = false
    )

    data class KaspaTxReview(
        val transaction: KaspaTransaction,
        val utxoEntries: List<KaspaUtxoEntry>,
        val signInputs: List<KaspaSignInput>,
        val networkId: String,
        val reviewHash: ByteArray
    ) {
        val shortReviewFingerprint: String
            get() = reviewHash.take(6).joinToString("") { "%02x".format(it) }

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is KaspaTxReview) return false
            return reviewHash.contentEquals(other.reviewHash) &&
                networkId == other.networkId &&
                signInputs == other.signInputs
        }

        override fun hashCode(): Int {
            var result = reviewHash.contentHashCode()
            result = 31 * result + networkId.hashCode()
            result = 31 * result + signInputs.hashCode()
            return result
        }
    }

    fun txJsonForNativeSigning(
        tx: KaspaTransaction,
        utxoEntries: List<KaspaUtxoEntry>
    ): String {
        require(utxoEntries.size == tx.inputs.size) {
            "UTXO entries list size must match transaction inputs size"
        }
        val inputsArr = JSONArray()
        tx.inputs.forEachIndexed { idx, input ->
            val inpObj = input.toJson(tx.version)
            inpObj.put("utxoEntry", utxoEntries[idx].toJson())
            inputsArr.put(inpObj)
        }
        val outputsArr = JSONArray()
        tx.outputs.forEach { outputsArr.put(it.toJson()) }
        return JSONObject().apply {
            put("version", tx.version)
            put("inputs", inputsArr)
            put("outputs", outputsArr)
            put("lockTime", tx.lockTime)
            put("subnetworkId", tx.subnetworkId)
            put("gas", tx.gas)
            put("payload", tx.payload)
        }.toString()
    }

    fun buildSignInputsJson(
        indices: List<Int>,
        redeemScripts: Map<Int, String> = emptyMap(),
        isDappSigning: Boolean = false,
        sigHashTypes: Map<Int, Int> = emptyMap()
    ): String {
        val arr = JSONArray()
        for (idx in indices) {
            val obj = JSONObject()
                .put("index", idx)
                .put("sighashType", sigHashTypes[idx] ?: SIGHASH_ALL)
                .put("isDappSigning", isDappSigning)
            val rs = redeemScripts[idx]?.trim()?.takeIf { it.isNotEmpty() }
            if (rs != null) {
                obj.put("redeemScript", rs.lowercase())
            }
            arr.put(obj)
        }
        return arr.toString()
    }

    fun computeReviewHash(
        tx: KaspaTransaction,
        utxoEntries: List<KaspaUtxoEntry>,
        inputIndices: List<Int> = tx.inputs.indices.toList(),
        redeemScripts: Map<Int, String> = emptyMap(),
        isDappSigning: Boolean = false,
        sigHashTypes: Map<Int, Int> = emptyMap()
    ): ByteArray {
        val txJson = txJsonForNativeSigning(tx, utxoEntries)
        val signInputsJson = buildSignInputsJson(inputIndices, redeemScripts, isDappSigning, sigHashTypes)
        return CryptoUtils.computeKaspaTxReviewHash(txJson, signInputsJson)
    }

    fun signTransactionAuthorized(
        tx: KaspaTransaction,
        utxoEntries: List<KaspaUtxoEntry>,
        signer: CryptoUtils.KaspaSighashSigner,
        ticket: String,
        networkId: String,
        redeemScripts: Map<Int, String> = emptyMap()
    ): KaspaTransaction {
        require(utxoEntries.size == tx.inputs.size) { "UTXO entries list size must match transaction inputs size" }
        val indices = tx.inputs.indices.toList()
        val txJson = txJsonForNativeSigning(tx, utxoEntries)
        val signInputsJson = buildSignInputsJson(indices, redeemScripts, isDappSigning = false)
        val nativeRes = signer.signTransactionAuthorized(ticket, networkId, txJson, signInputsJson)
        val sigs = nativeRes.getJSONArray("signatures")
        for (sIdx in 0 until sigs.length()) {
            val entry = sigs.getJSONObject(sIdx)
            val idx = entry.getInt("index")
            val sigHex = entry.getString("signatureHex")
            val sigScript = entry.optString("signatureScript", "")
            val sighash = calcSchnorrSignatureHash(tx, idx, SIGHASH_ALL, utxoEntries[idx])
            require(CryptoUtils.verifySchnorrSignature(sigHex, sighash, signer.publicKeyBytes)) {
                "Input $idx signature failed local Schnorr verification"
            }
            tx.inputs[idx].signatureScript = sigScript.ifBlank { "41" + sigHex + "01" }
        }
        tx.mass = calculateMass(tx, utxoEntries)
        return tx
    }

    fun signUserInputsOnlyAuthorized(
        tx: KaspaTransaction,
        utxoEntries: List<KaspaUtxoEntry>,
        signer: CryptoUtils.KaspaSighashSigner,
        ticket: String,
        networkId: String,
        redeemScripts: Map<Int, String> = emptyMap()
    ): KaspaTransaction {
        require(utxoEntries.size == tx.inputs.size) { "UTXO entries list size must match transaction inputs size" }
        val indices = tx.inputs.indices.filter { tx.inputs[it].signatureScript.isEmpty() }
        if (indices.isEmpty()) {
            tx.mass = calculateMass(tx, utxoEntries)
            return tx
        }
        val txJson = txJsonForNativeSigning(tx, utxoEntries)
        val signInputsJson = buildSignInputsJson(indices, redeemScripts, isDappSigning = false)
        val nativeRes = signer.signTransactionAuthorized(ticket, networkId, txJson, signInputsJson)
        val sigs = nativeRes.getJSONArray("signatures")
        for (sIdx in 0 until sigs.length()) {
            val entry = sigs.getJSONObject(sIdx)
            val idx = entry.getInt("index")
            val sigHex = entry.getString("signatureHex")
            val sigScript = entry.optString("signatureScript", "")
            val sighash = calcSchnorrSignatureHash(tx, idx, SIGHASH_ALL, utxoEntries[idx])
            require(CryptoUtils.verifySchnorrSignature(sigHex, sighash, signer.publicKeyBytes)) {
                "Input $idx signature failed local Schnorr verification"
            }
            tx.inputs[idx].signatureScript = sigScript.ifBlank { "41" + sigHex + "01" }
        }
        tx.mass = calculateMass(tx, utxoEntries)
        return tx
    }

    /**
     * Unticketed Kaspa transaction signing is permanently disabled; use [signTransactionAuthorized].
     */
    fun signTransaction(
        tx: KaspaTransaction,
        utxoEntries: List<KaspaUtxoEntry>,
        signer: CryptoUtils.KaspaSighashSigner
    ): KaspaTransaction {
        throw SecurityException(
            "Unticketed Kaspa transaction signing is disabled; use signTransactionAuthorized with a verified ticket"
        )
    }

    fun signTransaction(
        tx: KaspaTransaction,
        utxoEntries: List<KaspaUtxoEntry>,
        privateKey: BigInteger
    ): KaspaTransaction {
        throw SecurityException(
            "Direct privateKey BigInteger Kaspa signing is disabled; use signTransactionAuthorized with a verified ticket"
        )
    }

    /**
     * Unticketed Kaspa user-input signing is permanently disabled; use [signUserInputsOnlyAuthorized].
     */
    fun signUserInputsOnly(
        tx: KaspaTransaction,
        utxoEntries: List<KaspaUtxoEntry>,
        signer: CryptoUtils.KaspaSighashSigner
    ): KaspaTransaction {
        throw SecurityException(
            "Unticketed Kaspa user-input signing is disabled; use signUserInputsOnlyAuthorized with a verified ticket"
        )
    }

    fun signUserInputsOnly(
        tx: KaspaTransaction,
        utxoEntries: List<KaspaUtxoEntry>,
        privateKey: BigInteger
    ): KaspaTransaction {
        throw SecurityException(
            "Direct privateKey BigInteger Kaspa signing is disabled; use signUserInputsOnlyAuthorized with a verified ticket"
        )
    }

    // ==========================================
    // Kaspa Mass Calculation & Consensus Fee Rules
    // (Consensus-accurate rusty-kaspa implementation)
    // ==========================================

    /**
     * Calculates transaction compute mass based on serialized byte size, script public key bytes, and signature operations.
     */
    fun calculateComputeMass(inputsCount: Int, outputsCount: Int, totalSigOps: Int, payloadByteCount: Int = 0): Long {
        require(payloadByteCount >= 0) { "Payload byte count cannot be negative" }
        val safeInputs = maxOf(1, inputsCount)
        val safeOutputs = maxOf(1, outputsCount)
        val serializedBytes = calculateEstimatedSerializedByteSize(safeInputs, safeOutputs, payloadByteCount)
        val scriptPubKeyGrams = Math.multiplyExact(
            safeOutputs.toLong(),
            (2L + STANDARD_P2PK_SCRIPT_BYTES) * MASS_PER_SCRIPT_PUB_KEY_BYTE
        )
        val sigOpGrams = Math.multiplyExact(totalSigOps.coerceAtLeast(0).toLong(), MASS_PER_SIG_OP)
        return Math.addExact(Math.addExact(serializedBytes * MASS_PER_TX_BYTE, scriptPubKeyGrams), sigOpGrams)
    }

    fun calculateFeeMass(computeMass: Long, serializedBytes: Long): Long {
        require(computeMass >= 0L) { "Compute mass cannot be negative" }
        require(serializedBytes >= 0L) { "Serialized size cannot be negative" }
        return maxOf(computeMass, Math.multiplyExact(serializedBytes, 2L))
    }

    /**
     * Calculates the exact serialized byte length of a Kaspa Transaction (rusty-kaspa v2.1.0).
     * Includes 2-byte v1 computeBudget per input and 34-byte covenant binding per bound output.
     */
    fun calculateSerializedByteSize(tx: KaspaTransaction): Long {
        var size = 0L
        size += 2L // version (uint16)
        size += 8L // inputs count (uint64)
        for (input in tx.inputs) {
            size += 32L // previousOutpoint transactionId
            size += 4L  // previousOutpoint index (uint32)
            val sigScriptBytes = input.signatureScript.length / 2
            size += 8L // signatureScript length (uint64)
            size += sigScriptBytes
            size += 8L  // sequence (uint64)
            if (tx.version >= 1) size += 2L // v1 computeBudget (uint16)
        }

        size += 8L // outputs count (uint64)
        for (output in tx.outputs) {
            size += 8L // amount (uint64)
            size += 2L // scriptPublicKey version (uint16)
            val scriptBytes = output.scriptPublicKey.script.length / 2
            size += 8L // script length (uint64)
            size += scriptBytes
            if (tx.version >= 1 && output.covenant != null) {
                size += 34L // authorizingInput (u16 = 2B) + covenantId (32B)
            }
        }

        size += 8L  // lockTime (uint64)
        size += 20L // subnetworkId (20 bytes)
        size += 8L  // gas (uint64)
        size += 32L // payload hash (32 bytes HASH_SIZE)
        val payloadBytes = if (tx.payload.isNotBlank()) tx.payload.length / 2 else 0
        size += 8L  // payload length (uint64)
        size += payloadBytes

        return size
    }

    /**
     * Exact rusty-kaspa v2.1.0 compute mass for a built transaction (v0 and v1).
     * compute = size + 10 * sum(2 + spkBytes) + (v1 ? 100 * sum(computeBudget) : 1000 * sum(sigOpCount))
     */
    fun calculateComputeMass(tx: KaspaTransaction): Long {
        val size = calculateSerializedByteSize(tx)
        val scriptPubKeyGrams = tx.outputs.fold(0L) { total, output ->
            val scriptLen = if (output.scriptPublicKey.script.isNotBlank()) {
                output.scriptPublicKey.script.length / 2
            } else {
                STANDARD_P2PK_SCRIPT_BYTES
            }
            Math.addExact(total, Math.multiplyExact(2L + scriptLen, MASS_PER_SCRIPT_PUB_KEY_BYTE))
        }
        val executionGrams = if (tx.version >= 1) {
            Math.multiplyExact(
                tx.inputs.sumOf { it.computeBudget.coerceAtLeast(0).toLong() },
                MASS_PER_COMPUTE_BUDGET_UNIT
            )
        } else {
            Math.multiplyExact(
                tx.inputs.sumOf { it.sigOpCount.coerceAtLeast(0).toLong() },
                MASS_PER_SIG_OP
            )
        }
        return Math.addExact(Math.addExact(size * MASS_PER_TX_BYTE, scriptPubKeyGrams), executionGrams)
    }

    fun calculateTransientMass(tx: KaspaTransaction): Long =
        Math.multiplyExact(calculateSerializedByteSize(tx), TRANSIENT_BYTE_TO_MASS_FACTOR)

    /**
     * Relay fee floor in sompi (100 * max(compute, ceil(transient * 0.5)), storage excluded).
     */
    fun calculateMinRelayFeeSompi(tx: KaspaTransaction): Long {
        val compute = calculateComputeMass(tx)
        val transient = calculateTransientMass(tx)
        val halfCeilTransient = (transient + 1L) / 2L
        return Math.multiplyExact(
            TOCCATA_MINIMUM_STANDARD_FEE_RATE_SOMPI_PER_GRAM,
            maxOf(compute, halfCeilTransient)
        )
    }

    /**
     * Computes minimum required v1 computeBudget for an input consuming [usedUnits] script units.
     * Each input gets 9,999 units free; each budget unit adds 10,000 units.
     */
    fun budgetForScriptUnits(usedUnits: Long): Int {
        if (usedUnits <= SCRIPT_UNITS_FREE_PER_INPUT) return 0
        val excess = usedUnits - SCRIPT_UNITS_FREE_PER_INPUT
        return ((excess + SCRIPT_UNITS_PER_BUDGET_UNIT - 1L) / SCRIPT_UNITS_PER_BUDGET_UNIT).toInt()
    }

    /**
     * KIP-0009 UTXO plurality: ceil((63 + spkBytes + (covenant ? 32 : 0)) / 100).
     * P2PK (34B, unbound) -> 1; P2SH cell (35B, covenant bound) -> 2.
     */
    fun utxoPlurality(scriptBytes: Int, hasCovenant: Boolean): Long {
        val effective = 63L + scriptBytes.coerceAtLeast(0) + (if (hasCovenant) 32L else 0L)
        return (effective + 99L) / 100L
    }

    /**
     * Calculates the estimated serialized byte size for planned inputs, outputs, and payload.
     */
    fun calculateEstimatedSerializedByteSize(inputsCount: Int, outputsCount: Int, payloadByteCount: Int = 0): Long {
        val safeInputs = maxOf(1, inputsCount)
        val safeOutputs = maxOf(1, outputsCount)
        var size = 0L
        size += 2L // version (uint16)
        size += 8L // inputs count (uint64)
        for (i in 0 until safeInputs) {
            size += 32L // previousOutpoint transactionId
            size += 4L  // previousOutpoint index (uint32)
            size += 8L  // signatureScript length (uint64)
            size += STANDARD_SIGNATURE_SCRIPT_BYTES // 66 bytes
            size += 8L  // sequence (uint64)
        }
        size += 8L // outputs count (uint64)
        for (i in 0 until safeOutputs) {
            size += 8L // amount (uint64)
            size += 2L // scriptPublicKey version (uint16)
            size += 8L // script length (uint64)
            size += STANDARD_P2PK_SCRIPT_BYTES // 34 bytes
        }
        size += 8L  // lockTime (uint64)
        size += 20L // subnetworkId (20 bytes)
        size += 8L  // gas (uint64)
        size += 32L // payload hash (32 bytes)
        size += 8L  // payload length (uint64)
        size += payloadByteCount
        return size
    }

    /**
     * Calculates storage mass (KIP-0009 state mass factor).
     * Canonically evaluates max(0, C * (|O| / H(O) - |I| / A(I))) where C = 10^12 Sompi (STORAGE_MASS_PARAMETER).
     * Disincentivizes state bloat and dust creation.
     */
    fun calculateStorageMass(
        inputAmounts: List<Long>,
        outputAmounts: List<Long>
    ): Long {
        if (outputAmounts.isEmpty()) return 0L
        val stormParam = STORAGE_MASS_PARAMETER
        var harmonicOuts = 0L
        for (outAmt in outputAmounts) {
            if (outAmt <= 0L) continue
            // Standard P2PK script fits into 100-byte unit (plurality = 1)
            harmonicOuts += stormParam / outAmt
        }
        val insPlurality = inputAmounts.size.toLong()
        val outsPlurality = outputAmounts.size.toLong()
        if (insPlurality == 0L) return harmonicOuts

        val relaxedPath = (outsPlurality == 1L || insPlurality == 1L || (outsPlurality == 2L && insPlurality == 2L))
        if (relaxedPath) {
            var harmonicIns = 0L
            for (inAmt in inputAmounts) {
                if (inAmt <= 0L) continue
                harmonicIns += stormParam / inAmt
            }
            return (harmonicOuts - harmonicIns).coerceAtLeast(0L)
        }

        var sumIns = 0L
        for (inAmt in inputAmounts) sumIns += inAmt
        val meanIns = (sumIns / insPlurality).coerceAtLeast(1L)
        val arithmeticIns = insPlurality * (stormParam / meanIns)
        return (harmonicOuts - arithmeticIns).coerceAtLeast(0L)
    }

    /**
     * Full KIP-0009 storage mass with UTXO plurality (rusty-kaspa v2.1.0 consensus/core/src/mass/mod.rs).
     */
    fun calculateStorageMass(
        utxoEntries: List<KaspaUtxoEntry>,
        outputs: List<KaspaTransactionOutput>,
        transactionVersion: Int = 1
    ): Long {
        if (outputs.isEmpty()) return 0L
        val cBig = BigInteger.valueOf(STORAGE_MASS_PARAMETER)
        var outsP = 0L
        var harmOuts = BigInteger.ZERO
        for (out in outputs) {
            if (out.amount <= 0L) continue
            val p = utxoPlurality(
                scriptBytes = out.scriptPublicKey.script.length / 2,
                hasCovenant = transactionVersion >= 1 && out.covenant != null
            )
            outsP += p
            val pBig = BigInteger.valueOf(p)
            harmOuts = harmOuts.add(cBig.multiply(pBig).multiply(pBig).divide(BigInteger.valueOf(out.amount)))
        }
        if (utxoEntries.isEmpty()) {
            return harmOuts.coerceAtMost(BigInteger.valueOf(Long.MAX_VALUE)).toLong()
        }
        val insP = utxoEntries.sumOf { entry ->
            utxoPlurality(
                scriptBytes = entry.scriptPublicKey.script.length / 2,
                hasCovenant = transactionVersion >= 1 && !entry.covenantId.isNullOrBlank()
            )
        }
        val relaxed = (outsP == 1L) || (utxoEntries.size <= 2 && (insP == 1L || (outsP == 2L && insP == 2L)))
        if (relaxed) {
            var harmIns = BigInteger.ZERO
            for (entry in utxoEntries) {
                if (entry.amount <= 0L) continue
                val p = utxoPlurality(
                    scriptBytes = entry.scriptPublicKey.script.length / 2,
                    hasCovenant = transactionVersion >= 1 && !entry.covenantId.isNullOrBlank()
                )
                val pBig = BigInteger.valueOf(p)
                harmIns = harmIns.add(cBig.multiply(pBig).multiply(pBig).divide(BigInteger.valueOf(entry.amount)))
            }
            val diff = harmOuts.subtract(harmIns)
            return if (diff.signum() > 0) diff.coerceAtMost(BigInteger.valueOf(Long.MAX_VALUE)).toLong() else 0L
        }
        val sumIns = utxoEntries.fold(BigInteger.ZERO) { acc, entry ->
            acc.add(BigInteger.valueOf(entry.amount.coerceAtLeast(0L)))
        }
        val insPBig = BigInteger.valueOf(insP.coerceAtLeast(1L))
        var mean = sumIns.divide(insPBig)
        if (mean < BigInteger.ONE) mean = BigInteger.ONE
        val arith = insPBig.multiply(cBig.divide(mean))
        val diff = harmOuts.subtract(arith)
        return if (diff.signum() > 0) diff.coerceAtMost(BigInteger.valueOf(Long.MAX_VALUE)).toLong() else 0L
    }

    fun calculateStorageMass(outputs: List<KaspaTransactionOutput>): Long {
        return calculateStorageMass(emptyList(), outputs, transactionVersion = 1)
    }

    data class MempoolMassReport(
        val computeMass: Long,
        val storageMass: Long,
        val transientMass: Long,
        val normalizedMaxMass: Long,
        val minRelayFeeSompi: Long,
        val withinLimits: Boolean,
        val limitViolationReason: String? = null
    )

    /**
     * Checks rusty-kaspa v2.1.0 per-transaction mempool limits:
     * compute <= 500,000, storage <= 500,000, transient <= 1,000,000.
     */
    fun assessV1MempoolMass(
        tx: KaspaTransaction,
        utxoEntries: List<KaspaUtxoEntry>
    ): MempoolMassReport {
        val compute = calculateComputeMass(tx)
        val storage = calculateStorageMass(utxoEntries, tx.outputs, tx.version)
        val transient = calculateTransientMass(tx)
        val normalizedMax = maxOf(compute, storage, (transient + 1L) / 2L)
        val minRelayFee = calculateMinRelayFeeSompi(tx)
        val violation = when {
            compute > MAXIMUM_V1_COMPUTE_MASS ->
                "transaction compute mass of $compute exceeds v2.1.0 limit $MAXIMUM_V1_COMPUTE_MASS"
            storage > MAXIMUM_V1_STORAGE_MASS ->
                "transaction storage mass of $storage is larger than max allowed size of $MAXIMUM_V1_STORAGE_MASS"
            transient > MAXIMUM_V1_TRANSIENT_MASS ->
                "transaction transient mass of $transient exceeds v2.1.0 limit $MAXIMUM_V1_TRANSIENT_MASS"
            else -> null
        }
        return MempoolMassReport(
            computeMass = compute,
            storageMass = storage,
            transientMass = transient,
            normalizedMaxMass = normalizedMax,
            minRelayFeeSompi = minRelayFee,
            withinLimits = violation == null,
            limitViolationReason = violation
        )
    }

    /**
     * Calculates the overall consensus mass of a Kaspa transaction with full UTXO metadata (including covenant plurality).
     */
    @JvmName("calculateMassWithUtxos")
    fun calculateMass(tx: KaspaTransaction, utxoEntries: List<KaspaUtxoEntry>): Long {
        val computeMass = calculateComputeMass(tx)
        val storageMass = calculateStorageMass(utxoEntries, tx.outputs, tx.version)
        return if (tx.version >= 1) {
            val halfTransient = (calculateTransientMass(tx) + 1L) / 2L
            maxOf(computeMass, storageMass, halfTransient)
        } else {
            maxOf(computeMass, storageMass)
        }
    }

    /**
     * Calculates the overall consensus mass of a Kaspa transaction.
     * mass = max(compute_mass, storage_mass)
     */
    fun calculateMass(tx: KaspaTransaction, inputAmounts: List<Long> = emptyList()): Long {
        val computeMass = calculateComputeMass(tx)
        val storageMass = if (tx.version >= 1 && tx.outputs.any { it.covenant != null }) {
            val dummyUtxos = inputAmounts.map { amt ->
                KaspaUtxoEntry(amount = amt, scriptPublicKey = KaspaScriptPublicKey(0, "20" + "00".repeat(32) + "ac"))
            }
            calculateStorageMass(dummyUtxos, tx.outputs, tx.version)
        } else {
            calculateStorageMass(inputAmounts, tx.outputs.map { it.amount })
        }
        return maxOf(computeMass, storageMass)
    }

    /**
     * Estimates transaction mass prior to signing and UTXO finalization.
     */
    fun estimateTransactionMass(
        inputsCount: Int,
        outputsCount: Int,
        payloadByteCount: Int = 0,
        inputAmounts: List<Long> = emptyList(),
        outputAmounts: List<Long> = emptyList()
    ): Long {
        val safeInputs = maxOf(1, inputsCount)
        val safeOutputs = maxOf(1, outputsCount)
        val totalSigOps = safeInputs * 1 // Standard P2PK
        val computeMass = calculateComputeMass(safeInputs, safeOutputs, totalSigOps, payloadByteCount)
        val estimatedBytes = calculateEstimatedSerializedByteSize(safeInputs, safeOutputs, payloadByteCount)
        return calculateFeeMass(computeMass, estimatedBytes)
    }

    /**
     * Calculates the exact transaction fee in Sompis for a given mass and sompi/mass feerate.
     */
    fun calculateFeeForMass(mass: Long, sompiPerMass: Long = DEFAULT_SOMPI_PER_MASS): Long {
        require(mass >= 0L) { "Transaction mass cannot be negative" }
        require(sompiPerMass >= 0L) { "Fee rate cannot be negative" }
        val effectiveMass = mass
        val effectiveRate = maxOf(sompiPerMass, TOCCATA_MINIMUM_STANDARD_FEE_RATE_SOMPI_PER_GRAM)
        return Math.multiplyExact(effectiveMass, effectiveRate)
    }

    /**
     * Toccata minimum-standard fee policy used by Rusty-Kaspa nodes:
     * 100 sompi * max(compute grams, 2 * serialized transaction bytes).
     *
     * This is a mempool/relay policy floor, not a consensus fee rule. The local
     * compute-gram estimate must remain conservative until compared against the
     * exact Rusty-Kaspa implementation and validated on an activated Testnet-10 node.
     */
    const val TOCCATA_MINIMUM_STANDARD_FEE_RATE_SOMPI_PER_GRAM = 100L

    fun calculateToccataMinimumStandardFee(
        inputsCount: Int,
        outputsCount: Int,
        payloadByteCount: Int = 0
    ): Long {
        require(inputsCount > 0) { "A standard transaction must contain at least one input" }
        require(outputsCount > 0) { "A standard transaction must contain at least one output" }
        require(payloadByteCount >= 0) { "Payload byte count cannot be negative" }

        val estimatedBytes = calculateEstimatedSerializedByteSize(
            inputsCount,
            outputsCount,
            payloadByteCount
        )
        val sigOps = inputsCount.toLong()
        val scriptPublicKeyGrams = Math.multiplyExact(
            outputsCount.toLong(),
            (2L + STANDARD_P2PK_SCRIPT_BYTES) * MASS_PER_SCRIPT_PUB_KEY_BYTE
        )
        val computeGrams = Math.addExact(
            Math.addExact(estimatedBytes, scriptPublicKeyGrams),
            Math.multiplyExact(sigOps.coerceAtMost(Int.MAX_VALUE.toLong()), MASS_PER_SIG_OP)
        )
        val transientGrams = Math.multiplyExact(estimatedBytes, 2L)
        val feeGrams = maxOf(computeGrams, transientGrams)
        return Math.multiplyExact(feeGrams, TOCCATA_MINIMUM_STANDARD_FEE_RATE_SOMPI_PER_GRAM)
    }

    /**
     * Computes the Toccata minimum-standard fee from the transaction's actual
     * signed serialization size. The compute-gram term uses this engine's local
     * estimator and therefore still requires cross-checking against Rusty-Kaspa.
     */
    fun calculateToccataMinimumStandardFee(tx: KaspaTransaction): Long {
        require(tx.inputs.isNotEmpty()) { "A standard transaction must contain at least one input" }
        require(tx.outputs.isNotEmpty()) { "A standard transaction must contain at least one output" }
        return calculateMinRelayFeeSompi(tx)
    }

    /**
     * Estimates transaction fee in KAS units (8 decimals).
     */
    fun estimateFeeKas(
        inputsCount: Int,
        outputsCount: Int,
        payloadByteCount: Int = 0,
        sompiPerMass: Long = DEFAULT_SOMPI_PER_MASS,
        inputAmounts: List<Long> = emptyList(),
        outputAmounts: List<Long> = emptyList()
    ): Double {
        val mass = estimateTransactionMass(inputsCount, outputsCount, payloadByteCount, inputAmounts, outputAmounts)
        val rateBasedFee = calculateFeeForMass(mass, sompiPerMass)
        val minimumStandardFee = calculateToccataMinimumStandardFee(
            inputsCount,
            outputsCount,
            payloadByteCount
        )
        return sompiToKas(maxOf(rateBasedFee, minimumStandardFee))
    }

    /**
     * Real-time network fee conditions fetched from Kaspa RPC node.
     */
    data class KaspaNetworkFeeCondition(
        val lowFeerate: Long = TOCCATA_MINIMUM_STANDARD_FEE_RATE_SOMPI_PER_GRAM,
        val normalFeerate: Long = TOCCATA_MINIMUM_STANDARD_FEE_RATE_SOMPI_PER_GRAM,
        val priorityFeerate: Long = TOCCATA_MINIMUM_STANDARD_FEE_RATE_SOMPI_PER_GRAM,
        val lowEstimatedSeconds: Int = 30,
        val normalEstimatedSeconds: Int = 5,
        val priorityEstimatedSeconds: Int = 1,
        val mempoolCount: Long = 0L,
        val virtualDaaScore: Long = 0L,
        val networkBps: Double = 10.0,
        val networkCongestion: String = "Optimal (Fast DAG Finality)",
        val lastUpdatedTs: Long = System.currentTimeMillis(),
        val sourceNode: String = "Kaspa TN10 RPC (api-tn10.kaspa.org)"
    )

    data class FeeEstimateOption(
        val tierKey: String,             // "economy", "normal", "priority", "custom"
        val label: String,               // "Economy", "Normal (Recommended)", "Priority", etc.
        val sompiPerMass: Long,          // feerate in Sompi / gram
        val estimatedSeconds: Int,       // estimated inclusion time in seconds
        val feeSompis: Long,             // calculated fee in Sompis
        val feeKas: Double,              // calculated fee in KAS
        val totalRequiredKas: Double     // targetAmountKas + feeKas
    )

    data class FeeRangeCalculationBreakdown(
        val estimatedSize: Long,
        val computeMass: Long,
        val storageMass: Long,
        val totalMass: Long,
        val targetAmountKas: Double,
        val isDustWarning: Boolean,
        val networkCondition: KaspaNetworkFeeCondition,
        val economyOption: FeeEstimateOption,
        val normalOption: FeeEstimateOption,
        val priorityOption: FeeEstimateOption,
        val selectedOption: FeeEstimateOption,
        val minFeeKas: Double,
        val maxFeeKas: Double,
        val minFeeSompis: Long,
        val maxFeeSompis: Long
    )

    /**
     * Comprehensive Fee & Mass Calculation Breakdown for UI and Fee Calculator.
     */
    data class FeeCalculationBreakdown(
        val estimatedSize: Long,
        val computeMass: Long,
        val storageMass: Long,
        val totalMass: Long,
        val sompiPerMass: Long,
        val feeSompis: Long,
        val feeKas: Double,
        val targetAmountKas: Double,
        val totalRequiredKas: Double,
        val isDustWarning: Boolean
    )

    fun calculateFeeBreakdown(
        amountKas: Double,
        inputsCount: Int = 1,
        outputsCount: Int = 2,
        sompiPerMass: Long = DEFAULT_SOMPI_PER_MASS,
        inputAmounts: List<Long> = emptyList()
    ): FeeCalculationBreakdown {
        val amountSompis = kasToSompi(amountKas)
        val outputAmounts = if (amountSompis > 0L) listOf(amountSompis) else emptyList()
        val safeInputs = maxOf(1, inputsCount)
        val safeOutputs = maxOf(1, outputsCount)
        val size = calculateEstimatedSerializedByteSize(safeInputs, safeOutputs)
        val computeMass = calculateComputeMass(
            safeInputs,
            safeOutputs,
            safeInputs,
            payloadByteCount = 0
        )
        // Standard non-dust transactions with adequate inputs do not suffer storage mass bloat.
        // This is an estimate: the final fee is recalculated from the actual selected UTXOs
        // and signed transaction before broadcast.
        val storageMass = if (inputAmounts.isNotEmpty() || (amountSompis > 0L && amountSompis < DUST_THRESHOLD_SOMPIS)) {
            calculateStorageMass(inputAmounts, outputAmounts)
        } else {
            0L
        }
        val totalMass = calculateFeeMass(computeMass, size)
        val massFee = calculateFeeForMass(totalMass, sompiPerMass)
        // Match the minimum-standard relay floor used by the transaction planner; a
        // feerate estimate alone must not understate the minimum-standard fee.
        val minimumStandardFee = calculateToccataMinimumStandardFee(
            safeInputs,
            safeOutputs,
            payloadByteCount = 0
        )
        val feeSompis = maxOf(massFee, minimumStandardFee, MINIMUM_WALLET_TRANSACTION_FEE_SOMPIS)
        val feeKas = sompiToKas(feeSompis)
        val totalRequiredKas = amountKas + feeKas
        val isDustWarning = amountSompis in 1 until DUST_THRESHOLD_SOMPIS

        return FeeCalculationBreakdown(
            estimatedSize = size,
            computeMass = computeMass,
            storageMass = storageMass,
            totalMass = totalMass,
            sompiPerMass = sompiPerMass,
            feeSompis = feeSompis,
            feeKas = feeKas,
            targetAmountKas = amountKas,
            totalRequiredKas = totalRequiredKas,
            isDustWarning = isDustWarning
        )
    }

    /**
     * Estimates dynamic fee returning structured DynamicFeeEstimate for easy consumption by UI & Builders.
     */
    fun estimateDynamicFee(
        amountKas: Double,
        inputsCount: Int = 1,
        outputsCount: Int = 2,
        sompiPerMass: Long = DEFAULT_SOMPI_PER_MASS,
        inputAmounts: List<Long> = emptyList(),
        payloadByteCount: Int = 0
    ): DynamicFeeEstimate {
        val amountSompis = kasToSompi(amountKas)
        val outputAmounts = if (amountSompis > 0L) listOf(amountSompis) else emptyList()
        val safeInputs = maxOf(1, inputsCount)
        val safeOutputs = maxOf(1, outputsCount)
        val estimatedSize = calculateEstimatedSerializedByteSize(safeInputs, safeOutputs, payloadByteCount)
        val computeMass = calculateComputeMass(safeInputs, safeOutputs, safeInputs, payloadByteCount)
        val storageMass = if (inputAmounts.isNotEmpty() || (amountSompis > 0L && amountSompis < DUST_THRESHOLD_SOMPIS)) {
            calculateStorageMass(inputAmounts, outputAmounts)
        } else {
            0L
        }
        val totalMass = calculateFeeMass(computeMass, estimatedSize)
        val massFee = calculateFeeForMass(totalMass, sompiPerMass)
        val minimumStandardFee = calculateToccataMinimumStandardFee(
            safeInputs,
            safeOutputs,
            payloadByteCount
        )
        val feeSompi = maxOf(massFee, minimumStandardFee, MINIMUM_WALLET_TRANSACTION_FEE_SOMPIS)
        val feeKas = sompiToKas(feeSompi)

        return DynamicFeeEstimate(
            feeSompi = feeSompi,
            feeKas = feeKas,
            feeKasFormatted = formatKasPadded(feeKas),
            estimatedSize = estimatedSize,
            computeMass = computeMass,
            storageMass = storageMass,
            totalMass = totalMass,
            feerateSompiPerGram = sompiPerMass
        )
    }

    /**
     * Calculates real-time estimated fee range (Economy, Normal, Priority, and Selected)
     * based on live RPC network conditions.
     */
    fun calculateFeeRangeBreakdown(
        amountKas: Double,
        inputsCount: Int = 1,
        outputsCount: Int = 2,
        inputAmounts: List<Long> = emptyList(),
        networkCondition: KaspaNetworkFeeCondition = KaspaNetworkFeeCondition()
    ): FeeRangeCalculationBreakdown {
        val amountSompis = kasToSompi(amountKas)
        val outputAmounts = if (amountSompis > 0L) listOf(amountSompis) else emptyList()
        val safeInputs = maxOf(1, inputsCount)
        val safeOutputs = maxOf(1, outputsCount)
        val size = 2L + 8L + (safeInputs * (36L + 8L + STANDARD_SIGNATURE_SCRIPT_BYTES + 8L)) +
                8L + (safeOutputs * (8L + 2L + 8L + STANDARD_P2PK_SCRIPT_BYTES)) +
                8L + 20L + 8L + 32L + 8L
        val computeMass = calculateComputeMass(safeInputs, safeOutputs, safeInputs, payloadByteCount = 0)
        val storageMass = calculateStorageMass(inputAmounts, outputAmounts)
        val totalMass = calculateFeeMass(computeMass, size)

        val minimumStandardFee = calculateToccataMinimumStandardFee(
            safeInputs,
            safeOutputs,
            payloadByteCount = 0
        )
        val ecoFee = maxOf(calculateFeeForMass(totalMass, networkCondition.lowFeerate), minimumStandardFee, MINIMUM_WALLET_TRANSACTION_FEE_SOMPIS)
        val normFee = maxOf(calculateFeeForMass(totalMass, networkCondition.normalFeerate), minimumStandardFee, MINIMUM_WALLET_TRANSACTION_FEE_SOMPIS)
        val prioFee = maxOf(calculateFeeForMass(totalMass, networkCondition.priorityFeerate), minimumStandardFee, MINIMUM_WALLET_TRANSACTION_FEE_SOMPIS)
        
        // Use Normal as the default/selected option
        val selectedFee = normFee 

        val ecoOpt = FeeEstimateOption(
            tierKey = "economy",
            label = "Economy",
            sompiPerMass = networkCondition.lowFeerate,
            estimatedSeconds = networkCondition.lowEstimatedSeconds,
            feeSompis = ecoFee,
            feeKas = sompiToKas(ecoFee),
            totalRequiredKas = amountKas + sompiToKas(ecoFee)
        )
        val normOpt = FeeEstimateOption(
            tierKey = "normal",
            label = "Normal (Recommended)",
            sompiPerMass = networkCondition.normalFeerate,
            estimatedSeconds = networkCondition.normalEstimatedSeconds,
            feeSompis = normFee,
            feeKas = sompiToKas(normFee),
            totalRequiredKas = amountKas + sompiToKas(normFee)
        )
        val prioOpt = FeeEstimateOption(
            tierKey = "priority",
            label = "Priority (Fast)",
            sompiPerMass = networkCondition.priorityFeerate,
            estimatedSeconds = networkCondition.priorityEstimatedSeconds,
            feeSompis = prioFee,
            feeKas = sompiToKas(prioFee),
            totalRequiredKas = amountKas + sompiToKas(prioFee)
        )
        val selOpt = FeeEstimateOption(
            tierKey = "normal",
            label = "Normal (Recommended)",
            sompiPerMass = networkCondition.normalFeerate,
            estimatedSeconds = networkCondition.normalEstimatedSeconds,
            feeSompis = normFee,
            feeKas = sompiToKas(normFee),
            totalRequiredKas = amountKas + sompiToKas(normFee)
        )

        return FeeRangeCalculationBreakdown(
            estimatedSize = size,
            computeMass = computeMass,
            storageMass = storageMass,
            totalMass = totalMass,
            targetAmountKas = amountKas,
            isDustWarning = amountSompis in 1 until DUST_THRESHOLD_SOMPIS,
            networkCondition = networkCondition,
            economyOption = ecoOpt,
            normalOption = normOpt,
            priorityOption = prioOpt,
            selectedOption = selOpt,
            minFeeKas = sompiToKas(ecoFee),
            maxFeeKas = sompiToKas(prioFee),
            minFeeSompis = ecoFee,
            maxFeeSompis = prioFee
        )
    }

    fun calculatePlannedFee(
        inputsCount: Int,
        outputsCount: Int,
        payloadByteCount: Int = 0,
        sompiPerMass: Long = DEFAULT_SOMPI_PER_MASS,
        inputAmounts: List<Long> = emptyList(),
        outputAmounts: List<Long> = emptyList()
    ): Long {
        val estimatedMass = estimateTransactionMass(
            inputsCount,
            outputsCount,
            payloadByteCount,
            inputAmounts,
            outputAmounts
        )
        val rateBasedFee = calculateFeeForMass(estimatedMass, sompiPerMass)
        val minimumStandardFee = calculateToccataMinimumStandardFee(
            inputsCount,
            outputsCount,
            payloadByteCount
        )
        return maxOf(minimumStandardFee, rateBasedFee, MINIMUM_WALLET_TRANSACTION_FEE_SOMPIS)
    }

    /**
     * Selects UTXOs iteratively, calculating real mass and fee at each iteration step.
     */
    fun selectUtxosAndPlanTransaction(
        availableUtxos: List<KaspaUtxo>,
        targetAmountSompis: Long,
        payloadByteCount: Int = 0,
        sompiPerMass: Long = DEFAULT_SOMPI_PER_MASS
    ): TransactionPlan {
        require(targetAmountSompis > 0L) { "Target amount must be positive" }
        require(payloadByteCount >= 0) { "Payload byte count cannot be negative" }
        require(sompiPerMass >= 0L) { "Fee rate cannot be negative" }

        fun plan(selected: List<KaspaUtxo>, accumulated: Long): TransactionPlan {
            val safeInputs = selected.size.coerceAtLeast(1)
            val inputAmounts = selected.map { it.utxoEntry.amount }
            var fee = calculatePlannedFee(safeInputs, 1, payloadByteCount, sompiPerMass, inputAmounts, listOf(targetAmountSompis))
            var outputs = listOf(targetAmountSompis)
            var mass = estimateTransactionMass(safeInputs, 1, payloadByteCount, inputAmounts, outputs)
            // Iterate because fee changes change the change-output value and storage mass.
            repeat(12) {
                val remaining = accumulated - targetAmountSompis - fee
                outputs = if (remaining > 0L) listOf(targetAmountSompis, remaining) else listOf(targetAmountSompis)
                mass = estimateTransactionMass(safeInputs, outputs.size, payloadByteCount, inputAmounts, outputs)
                val nextFee = calculatePlannedFee(safeInputs, outputs.size, payloadByteCount, sompiPerMass, inputAmounts, outputs)
                if (nextFee != fee) fee = nextFee
            }
            val remainder = accumulated - targetAmountSompis - fee
            outputs = if (remainder > 0L) listOf(targetAmountSompis, remainder) else listOf(targetAmountSompis)
            mass = estimateTransactionMass(safeInputs, outputs.size, payloadByteCount, inputAmounts, outputs)
            fee = calculatePlannedFee(safeInputs, outputs.size, payloadByteCount, sompiPerMass, inputAmounts, outputs)
            val change = accumulated - targetAmountSompis - fee
            val requiredTotal = Math.addExact(targetAmountSompis, fee)
            return TransactionPlan(
                selectedUtxos = selected,
                calculatedMass = mass,
                feeSompis = fee,
                feeKas = sompiToKas(fee),
                changeSompis = if (change > 0L) change else 0L,
                isSufficient = selected.isNotEmpty() && accumulated >= requiredTotal,
                requiredTotalSompis = requiredTotal,
                accumulatedSompis = accumulated,
                sompiPerMass = sompiPerMass
            )
        }

        if (availableUtxos.isEmpty()) return plan(emptyList(), 0L).copy(isSufficient = false)
        val selected = mutableListOf<KaspaUtxo>()
        var accumulated = 0L
        var result = plan(selected, accumulated)
        for (utxo in availableUtxos.sortedByDescending { it.utxoEntry.amount }) {
            selected.add(utxo)
            accumulated = Math.addExact(accumulated, utxo.utxoEntry.amount)
            result = plan(selected.toList(), accumulated)
            if (result.isSufficient) break
        }
        return result
    }
    /**
     * Builds standard submission payload for Kaspa Node RPC and REST API
     */
    fun buildSubmitPayload(tx: KaspaTransaction, allowOrphan: Boolean = false): JSONObject {
        return JSONObject().apply {
            put("transaction", tx.toRestSubmitJson())
            put("allowOrphan", allowOrphan)
        }
    }

    fun buildRpcJsonPayload(tx: KaspaTransaction, id: Long = 1L, allowOrphan: Boolean = false): JSONObject {
        val params = JSONObject().apply {
            put("transaction", tx.toRestSubmitJson())
            put("allowOrphan", allowOrphan)
        }
        return JSONObject().apply {
            put("id", id)
            put("jsonrpc", "2.0")
            put("method", "submitTransaction")
            put("params", params)
        }
    }
}