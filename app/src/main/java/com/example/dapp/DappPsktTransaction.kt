package com.example.dapp

import com.example.network.CryptoUtils
import com.example.network.kaspa.KaspaTransactionEngine
import com.example.network.kaspa.Kcc20NoteScanner
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger

internal object DappPsktTransaction {
    private const val MAX_TRANSACTION_JSON_CHARS = 256 * 1024
    private const val MAX_INPUTS = 256
    private const val MAX_OUTPUTS = 256

    data class SignInput(val index: Int, val sighashType: Int, val redeemScript: String = "")

    data class Prepared(
        val originalJson: JSONObject,
        val transaction: KaspaTransactionEngine.KaspaTransaction,
        val utxoEntries: List<KaspaTransactionEngine.KaspaUtxoEntry>,
        val signInputs: List<SignInput>,
        val inputSumSompi: Long,
        val outputSumSompi: Long,
        val feeSompi: Long,
        val redeemScript: String = "",
        val walletPublicKeyHex: String = ""
    ) {
        val feeKas: String
            get() = KaspaTransactionEngine.formatKas(KaspaTransactionEngine.sompiToKas(feeSompi))
    }

    fun prepareForSigning(
        txJsonString: String,
        signInputsJson: JSONArray,
        walletPublicKeyHex: String,
        isPolicy: Boolean = false,
        redeemScript: String = ""
    ): Prepared {
        require(walletPublicKeyHex.matches(Regex("(?i)[0-9a-f]{64}"))) {
            "Invalid active wallet public key"
        }
        require(signInputsJson.length() in 1..MAX_INPUTS) { "Select at least one input to sign" }
        val requests = (0 until signInputsJson.length()).map { index ->
            val numOrObj = signInputsJson.opt(index)
            val (inputIndex, sighashType, redeemScript) = when (numOrObj) {
                is JSONObject -> {
                    val idx = numOrObj.optInt("index", numOrObj.optInt("inputIndex", -1))
                    val shType = if (numOrObj.has("sighashType")) numOrObj.optInt("sighashType", KaspaTransactionEngine.SIGHASH_ALL) else KaspaTransactionEngine.SIGHASH_ALL
                    val rScript = sequenceOf(
                        "redeemScript", "redeem_script", "redeem", "redeemScriptHex", "redeem_script_hex",
                        "witnessScript", "witness_script", "covenantRedeemScript", "covenant_redeem_script"
                    ).mapNotNull { key ->
                        numOrObj.optString(key, "").takeIf { it.isNotBlank() }
                    }.firstOrNull().orEmpty()
                    Triple(idx, shType, rScript)
                }
                is Number -> {
                    Triple(numOrObj.toInt(), KaspaTransactionEngine.SIGHASH_ALL, "")
                }
                is String -> {
                    Triple(numOrObj.toIntOrNull() ?: -1, KaspaTransactionEngine.SIGHASH_ALL, "")
                }
                else -> throw IllegalArgumentException("Invalid signInputs entry")
            }
            require(sighashType == KaspaTransactionEngine.SIGHASH_ALL) {
                "Only SIGHASH_ALL (1) is supported"
            }
            SignInput(inputIndex, sighashType, redeemScript)
        }
        require(requests.map { it.index }.distinct().size == requests.size) {
            "Duplicate input index requested"
        }
        val prepared = parseAndValidate(txJsonString, requests, redeemScript).copy(
            walletPublicKeyHex = walletPublicKeyHex.lowercase()
        )
        val expectedScript = "20" + walletPublicKeyHex.lowercase() + "ac"
        val resolvedRequests = mutableListOf<SignInput>()
        for (request in prepared.signInputs) {
            require(request.index in prepared.transaction.inputs.indices) {
                "Input index is out of range"
            }
            val input = prepared.transaction.inputs[request.index]
            require(input.signatureScript.isBlank()) {
                "Refusing to overwrite an existing signature script"
            }
            val utxoScript = prepared.utxoEntries[request.index].scriptPublicKey.script
                .replace(" ", "").lowercase()
            val pubHex = walletPublicKeyHex.lowercase()

            val utxo = prepared.utxoEntries[request.index]
            require(utxo.amount > 0L) {
                "Input ${request.index} has an invalid or missing UTXO amount"
            }

            // Only sign standard version-0 P2PK outputs whose complete locking script
            // exactly commits to this wallet key. Substring matches are not ownership proofs.
            if (utxo.scriptPublicKey.version == 0 && utxoScript == expectedScript) {
                resolvedRequests.add(request)
                continue
            }

            val p2shHash = Regex("aa20([0-9a-f]{64})87").matchEntire(utxoScript)?.groupValues?.get(1)
            if (utxo.scriptPublicKey.version == 0 && p2shHash != null) {
                var redeem = request.redeemScript.takeIf { it.isNotBlank() }

                if (redeem.isNullOrBlank()) {
                    val prevOut = prepared.transaction.inputs.getOrNull(request.index)?.previousOutpoint
                    redeem = Kcc20NoteScanner.findRedeemScript(prevOut?.transactionId, prevOut?.index, p2shHash)
                }

                val finalRedeem = redeem?.takeIf { it.isNotBlank() }
                    ?: throw IllegalArgumentException("P2SH input ${request.index} requires its redeemScript")
                require(finalRedeem.matches(Regex("(?i)([0-9a-f]{2})+"))) {
                    "P2SH redeemScript for input ${request.index} is malformed"
                }
                val redeemHex = finalRedeem.lowercase()
                val redeemBytes = hexToBytes(redeemHex)
                val actualHash = CryptoUtils.blake2b256(redeemBytes)
                    .joinToString("") { "%02x".format(it) }
                require(actualHash.equals(p2shHash, ignoreCase = true)) {
                    "P2SH redeemScript does not match input ${request.index} locking script"
                }
                val isStandardP2pk = (redeemHex == expectedScript)
                val identifiedKcc20 = runCatching {
                    com.example.network.kaspa.Kcc20ReferenceProtocol.identifyTemplate(redeemBytes)
                }.getOrNull()
                // Covenant ownership is accepted only for a positively identified,
                // pinned KCC-20 template. A public-key substring in an arbitrary
                // redeem script is not proof of covenant semantics or signing authority.
                val isCovenantNote = if (identifiedKcc20 != null) {
                    val cellState = com.example.network.kaspa.Kcc20ReferenceProtocol.stateOf(redeemBytes)
                    require(cellState.amount.signum() >= 0) {
                        "KCC-20 input ${request.index} has negative token amount"
                    }
                    val stateOwnerHex = cellState.owner.joinToString("") { "%02x".format(it.toInt() and 0xff) }
                    val normalBorrowPath = cellState.borrowScheme == 0x00
                    val ownerAuthorizationPresent = when (cellState.ownerScheme) {
                        0x00 -> stateOwnerHex == pubHex
                        0x01 -> CryptoUtils.blake3(hexToBytes(pubHex)).contentEquals(cellState.owner)
                        0x02 -> true // exact compressed-key hash is verified inside the native ECDSA signer
                        0x03 -> prepared.utxoEntries.any { candidate ->
                            candidate.scriptPublicKey.version == 0 &&
                                candidate.scriptPublicKey.script.replace(" ", "").equals("aa20$stateOwnerHex" + "87", ignoreCase = true)
                        }
                        0x04 -> prepared.utxoEntries.any { candidate ->
                            candidate.covenantId?.trim()?.lowercase()?.removePrefix("0x") == stateOwnerHex
                        }
                        else -> false
                    }
                    normalBorrowPath && ownerAuthorizationPresent
                } else {
                    false
                }
                require(isStandardP2pk || isCovenantNote) {
                    "P2SH input ${request.index} has no verified wallet authorization path; KCC-20 owner schemes 0x01..0x04, borrow schemes 0x01..0x03, and non-zero extension commitments require protocol-specific witness adapters"
                }
                resolvedRequests.add(request.copy(redeemScript = finalRedeem))
                continue
            }

            throw IllegalArgumentException(
                "Input ${request.index} is not an exact supported P2PK/P2SH-P2PK deposit for the active wallet key " +
                    "(scriptVersion=${utxo.scriptPublicKey.version}, amountSompi=${utxo.amount})"
            )
        }
        return prepared.copy(signInputs = resolvedRequests)
    }

    fun inspectForSubmission(txJsonString: String): Prepared {
        val prepared = parseAndValidate(txJsonString, emptyList(), "")
        prepared.transaction.inputs.forEachIndexed { index, input ->
            require(input.signatureScript.length % 2 == 0 &&
                input.signatureScript.matches(Regex("[0-9a-fA-F]*"))) {
                "Input $index has a malformed signature script"
            }
            val lockingScript = prepared.utxoEntries[index].scriptPublicKey.script
                .replace(" ", "").lowercase()
            if (lockingScript.matches(Regex("20[0-9a-f]{64}ac"))) {
                require(input.signatureScript.isNotBlank()) {
                    "Input $index is a P2PK input without a signature"
                }
            }
        }
        return prepared
    }

    private fun <T> withScalarSigner(
        privateKey: BigInteger,
        walletPublicKeyHex: String,
        block: (CryptoUtils.KaspaSighashSigner) -> T
    ): T {
        val secretBytes32 = CryptoUtils.to32ByteArray(privateKey)
        val pubBytes = hexToBytes(walletPublicKeyHex)
        val addr = if (pubBytes.size == 32) CryptoUtils.encodeRealKaspaAddress(pubBytes, "kaspa") else ""
        var closed = false
        val signer = object : CryptoUtils.KaspaSighashSigner {
            override val publicKeyBytes: ByteArray get() = pubBytes.copyOf()
            override val publicKeyHex: String = walletPublicKeyHex.lowercase()
            override val kaspaAddress: String = addr
            override fun signSighash(sighash32: ByteArray): String {
                check(!closed) { "Signer already closed" }
                return CryptoUtils.signSchnorr(secretBytes32, sighash32)
            }
            override fun signPersonalMessage(messageBytes: ByteArray): String {
                check(!closed) { "Signer already closed" }
                val hash = CryptoUtils.kaspaPersonalMessageHash(messageBytes)
                return try {
                    CryptoUtils.signSchnorr(secretBytes32, hash)
                } finally {
                    hash.fill(0)
                }
            }
        }
        return try {
            block(signer)
        } finally {
            closed = true
            secretBytes32.fill(0)
            pubBytes.fill(0)
        }
    }

    fun sign(prepared: Prepared, privateKey: BigInteger, isDappSigning: Boolean = false): String =
        withScalarSigner(privateKey, prepared.walletPublicKeyHex) { signer ->
            sign(prepared, signer, isDappSigning)
        }

    fun sign(
        prepared: Prepared,
        signer: CryptoUtils.KaspaSighashSigner,
        isDappSigning: Boolean = false
    ): String {
        val walletPublicKey = hexToBytes(prepared.walletPublicKeyHex)
        require(walletPublicKey.size == 32 && signer.publicKeyBytes.contentEquals(walletPublicKey)) {
            "Signer public key does not match the prepared transaction wallet"
        }
        val signedRoot = JSONObject(prepared.originalJson.toString())
        val txRoot = signedRoot.optJSONObject("transaction") ?: signedRoot.optJSONObject("tx") ?: signedRoot
        val inputArray = txRoot.optJSONArray("inputs")
            ?: throw IllegalArgumentException("Transaction inputs are missing")
        for (request in prepared.signInputs) {
            val input = prepared.transaction.inputs[request.index]
            val utxoEntry = prepared.utxoEntries[request.index]
            val lockingScriptForSigning = utxoEntry.scriptPublicKey.script.replace(" ", "").lowercase()
            if (isDappSigning && Regex("^(?:0000)?aa20[0-9a-f]{64}87$").matches(lockingScriptForSigning)) {
                throw IllegalArgumentException(
                    "P2SH covenant input " + request.index + " cannot use the generic P2PK signer; " +
                        "provide its complete protocol-built unlocking script or use a verified covenant adapter"
                )
            }
            if (isDappSigning && !Regex("^20[0-9a-f]{64}ac$").matches(lockingScriptForSigning)) {
                throw IllegalArgumentException(
                    "Input " + request.index + " is not a wallet-owned standard P2PK input; generic dApp signing is not authorized"
                )
            }

            val sighash = KaspaTransactionEngine.calcSchnorrSignatureHash(
                prepared.transaction,
                request.index,
                request.sighashType,
                utxoEntry
            )
            val signature = signer.signSighash(sighash)
            require(CryptoUtils.verifySchnorrSignature(signature, sighash, walletPublicKey)) {
                "Input ${request.index} signature failed local Schnorr verification for the active wallet key"
            }
            val lockingScript = utxoEntry.scriptPublicKey.script.replace(" ", "").lowercase()
            val redeem = if (!isDappSigning && Regex("aa20[0-9a-f]{64}87").matches(lockingScript)) {
                val prevOut = input.previousOutpoint
                val p2shHash = Regex("aa20([0-9a-f]{64})87").matchEntire(lockingScript)?.groupValues?.get(1)
                val redeemScript = request.redeemScript.takeIf { it.isNotBlank() }
                    ?: Kcc20NoteScanner.findRedeemScript(prevOut.transactionId, prevOut.index, p2shHash)
                    ?: throw IllegalArgumentException("P2SH redeemScript is required for input ${request.index}")
                pushDataScript(redeemScript.lowercase())
            } else {
                ""
            }
            // For external dApp PSKT signing (isDappSigning=true), the dApp coordinator requires a plain
            // SIGHASH_ALL Schnorr signature script: 0x41 (OP_DATA_65) + 64-byte Schnorr signature + 0x01 (SIGHASH_ALL).
            // Exactly 66 bytes (132 hex characters), matching Braid SDK / Kaspa dApp sigsOf regex /^41[0-9a-f]{128}01$/i.
            val signatureScript = "41" + signature + "01" + redeem
            input.signatureScript = signatureScript
            val originalInput = inputArray.optJSONObject(request.index)
                ?: throw IllegalArgumentException("Transaction input is malformed")
            // Safe-JSON carries the serialized unlocking script in this canonical field.
            // Do not add wallet-specific signature aliases to the transaction input.
            originalInput.put("signatureScript", signatureScript)
        }
        return signedRoot.toString()
    }

    /**
     * Signs a structured KCC-20 transaction prepared by the wallet bridge:
     * - For P2SH inputs matching a pinned KCC-20 template (Reference or KB), wraps the wallet's
     *   `41 || sig64 || 01` signature inside `leaderScript(nextStates, ...)` (tag `79c71c23`)
     *   or `delegatorScript(...)` (tag `fd3ef14a`) per Guide §3 / §6.1 step 4, rather than emitting
     *   an invalid plain P2SH-P2PK unlock `41 || sig64 || 01 || push(program)`.
     * - For plain P2PK inputs and non-KCC-20 P2SH scripts, keeps standard Schnorr / P2SH scripts.
     * - Updates `tx.mass` on Version 1 transactions and enforces rusty-kaspa v2.1.0 limits + relay floor.
     */
    fun signKcc20StructuredTransaction(
        prepared: Prepared,
        privateKey: BigInteger,
        explicitNextStates: List<com.example.network.kaspa.Kcc20ReferenceProtocol.CellState>? = null
    ): String = withScalarSigner(privateKey, prepared.walletPublicKeyHex) { signer ->
        signKcc20StructuredTransaction(prepared, signer, explicitNextStates)
    }

    fun signKcc20StructuredTransaction(
        prepared: Prepared,
        signer: CryptoUtils.KaspaSighashSigner,
        explicitNextStates: List<com.example.network.kaspa.Kcc20ReferenceProtocol.CellState>? = null
    ): String {
        val walletPublicKey = hexToBytes(prepared.walletPublicKeyHex)
        require(walletPublicKey.size == 32 && signer.publicKeyBytes.contentEquals(walletPublicKey)) {
            "Signer public key does not match the prepared transaction wallet"
        }
        val signedRoot = JSONObject(prepared.originalJson.toString())
        val txRoot = signedRoot.optJSONObject("transaction") ?: signedRoot.optJSONObject("tx") ?: signedRoot
        val inputArray = txRoot.optJSONArray("inputs")
            ?: throw IllegalArgumentException("Transaction inputs are missing")
        val outputArray = txRoot.optJSONArray("outputs") ?: JSONArray()

        for (request in prepared.signInputs) {
            val input = prepared.transaction.inputs[request.index]
            val utxoEntry = prepared.utxoEntries[request.index]
            val lockingScript = utxoEntry.scriptPublicKey.script.replace(" ", "").lowercase()
            val p2shHash = Regex("aa20([0-9a-f]{64})87").matchEntire(lockingScript)?.groupValues?.get(1)
            val redeemHex = if (p2shHash != null) {
                val prevOut = input.previousOutpoint
                val supplied = request.redeemScript.takeIf { it.isNotBlank() }
                    ?: Kcc20NoteScanner.findRedeemScript(prevOut.transactionId, prevOut.index, p2shHash)
                    ?: throw IllegalArgumentException("P2SH redeemScript is required for input ${request.index}")
                require(supplied.matches(Regex("(?i)([0-9a-f]{2})+"))) {
                    "P2SH redeemScript for input ${request.index} is malformed"
                }
                val digest = CryptoUtils.blake2b256(hexToBytes(supplied))
                    .joinToString("") { "%02x".format(it.toInt() and 0xff) }
                require(digest.equals(p2shHash, ignoreCase = true)) {
                    "P2SH redeemScript does not match input ${request.index} locking script"
                }
                supplied.lowercase()
            } else null
            val redeemBytes = redeemHex?.let(::hexToBytes)
            val identified = redeemBytes?.let { bytes ->
                runCatching { com.example.network.kaspa.Kcc20ReferenceProtocol.identifyTemplate(bytes) }.getOrNull()
            }
            val spendState = if (identified != null && redeemBytes != null) {
                com.example.network.kaspa.Kcc20ReferenceProtocol.stateOf(redeemBytes)
            } else null

            val ownerWitness: ByteArray?
            val walletSigScriptHex: String
            if (spendState != null) {
                require(prepared.transaction.version >= 1) {
                    "KCC-20 cell input ${request.index} requires transaction version 1"
                }
                require(spendState.amount.signum() >= 0) {
                    "KCC-20 input ${request.index} has a negative token amount"
                }
                require(spendState.borrowScheme == 0x00) {
                    "KCC-20 input ${request.index} borrow_scheme ${spendState.borrowScheme} has no verified borrow-path fixture; refusing to fabricate a borrow witness"
                }
                val inputCov = utxoEntry.covenantId?.trim()?.lowercase()?.removePrefix("0x")
                val ownerHex = spendState.owner.joinToString("") { "%02x".format(it.toInt() and 0xff) }
                val sighash = if (spendState.ownerScheme == 0x00 ||
                    spendState.ownerScheme == 0x01 || spendState.ownerScheme == 0x02) {
                    KaspaTransactionEngine.calcSchnorrSignatureHash(
                        prepared.transaction, request.index, request.sighashType, utxoEntry
                    )
                } else null

                ownerWitness = when (spendState.ownerScheme) {
                    0x00 -> {
                        require(spendState.owner.contentEquals(walletPublicKey)) {
                            "KCC-20 input ${request.index} owner does not match active wallet x-only public key"
                        }
                        val sig = signer.signSighash(requireNotNull(sighash))
                        require(CryptoUtils.verifySchnorrSignature(sig, requireNotNull(sighash), walletPublicKey)) {
                            "KCC-20 input ${request.index} Schnorr signature failed local verification"
                        }
                        walletSigScriptHex = "41" + sig + "01"
                        hexToBytes(sig + "01")
                    }
                    0x01 -> {
                        val pub = signer.publicKeyBytes
                        require(CryptoUtils.blake3(pub).contentEquals(spendState.owner)) {
                            "KCC-20 input ${request.index} P2PKH-Schnorr owner hash does not match active wallet key"
                        }
                        val sig = signer.signSighash(requireNotNull(sighash))
                        require(CryptoUtils.verifySchnorrSignature(sig, requireNotNull(sighash), pub)) {
                            "KCC-20 input ${request.index} P2PKH-Schnorr signature failed local verification"
                        }
                        walletSigScriptHex = ""
                        pub + hexToBytes(sig + "01")
                    }
                    0x02 -> {
                        val compressedHex = signer.compressedEcdsaPublicKeyHex().lowercase()
                        require(compressedHex.matches(Regex("02[0-9a-f]{64}|03[0-9a-f]{64}"))) {
                            "Native ECDSA signer returned an invalid compressed public key"
                        }
                        val compressed = hexToBytes(compressedHex)
                        require(CryptoUtils.blake3(compressed).contentEquals(spendState.owner)) {
                            "KCC-20 input ${request.index} P2PKH-ECDSA owner hash does not match active wallet key"
                        }
                        val sig = signer.signEcdsaSighash(requireNotNull(sighash))
                        require(sig.matches(Regex("[0-9a-fA-F]{128}"))) {
                            "Native ECDSA signer returned an invalid compact signature"
                        }
                        walletSigScriptHex = ""
                        compressed + hexToBytes(sig + "01")
                    }
                    0x03 -> {
                        val matchingIndex = prepared.utxoEntries.indices.firstOrNull { idx ->
                            val candidate = prepared.utxoEntries[idx]
                            candidate.scriptPublicKey.version == 0 &&
                                candidate.scriptPublicKey.script.replace(" ", "").equals("aa20$ownerHex" + "87", ignoreCase = true)
                        } ?: throw IllegalArgumentException(
                            "KCC-20 input ${request.index} owner_scheme 0x03 requires a co-spent input with P2SH(owner)"
                        )
                        require(matchingIndex in 0..255) {
                            "KCC-20 input ${request.index} owner_scheme 0x03 input index exceeds one-byte witness range"
                        }
                        walletSigScriptHex = ""
                        byteArrayOf(matchingIndex.toByte())
                    }
                    0x04 -> {
                        require(prepared.utxoEntries.any { candidate ->
                            candidate.covenantId?.trim()?.lowercase()?.removePrefix("0x") == ownerHex
                        }) {
                            "KCC-20 input ${request.index} owner_scheme 0x04 requires a co-spent input with covenant ID $ownerHex"
                        }
                        walletSigScriptHex = ""
                        ByteArray(0)
                    }
                    else -> throw IllegalArgumentException(
                        "KCC-20 input ${request.index} has unsupported owner_scheme ${spendState.ownerScheme}"
                    )
                }
                // The extension commitment is a family invariant, not a zero-only flag.
                // Check supplied peer cells and all continuations against the leader state.
                if (!inputCov.isNullOrBlank()) {
                    prepared.signInputs.filter { peer ->
                        peer.index != request.index &&
                            prepared.utxoEntries[peer.index].covenantId?.trim()?.lowercase()?.removePrefix("0x") == inputCov
                    }.forEach { peer ->
                        val peerRedeem = peer.redeemScript.takeIf { it.isNotBlank() }
                            ?: throw IllegalArgumentException(
                                "KCC-20 family input ${peer.index} requires its own redeemScript to validate extension_commitment"
                            )
                        val peerState = com.example.network.kaspa.Kcc20ReferenceProtocol.stateOf(hexToBytes(peerRedeem))
                        require(peerState.extensionCommitment.contentEquals(spendState.extensionCommitment)) {
                            "KCC-20 family input ${peer.index} extension_commitment differs from input ${request.index}"
                        }
                    }
                }
            } else {
                val sighash = KaspaTransactionEngine.calcSchnorrSignatureHash(
                    prepared.transaction, request.index, request.sighashType, utxoEntry
                )
                val sig = signer.signSighash(sighash)
                require(CryptoUtils.verifySchnorrSignature(sig, sighash, walletPublicKey)) {
                    "Input ${request.index} signature failed local Schnorr verification for the active wallet key"
                }
                walletSigScriptHex = "41" + sig + "01"
                ownerWitness = null
            }

            val signatureScript = if (spendState != null && redeemBytes != null) {
                val inputCov = utxoEntry.covenantId?.trim()?.lowercase()?.removePrefix("0x")
                val continuationsForThisInput = prepared.transaction.outputs.withIndex().filter { (_, out) ->
                    val cov = out.covenant ?: return@filter false
                    cov.authorizingInput == request.index &&
                        (inputCov.isNullOrBlank() || cov.covenantId.equals(inputCov, ignoreCase = true))
                }
                val hasEarlierSameFamilyCell = !inputCov.isNullOrBlank() &&
                    (0 until request.index).any { prevIdx ->
                        prepared.utxoEntries.getOrNull(prevIdx)?.covenantId?.equals(inputCov, ignoreCase = true) == true
                    }
                val isDelegator = hasEarlierSameFamilyCell && continuationsForThisInput.isEmpty()
                val assembledBytes = if (isDelegator) {
                    com.example.network.kaspa.Kcc20ReferenceProtocol.delegatorScriptWithOwnerWitness(
                        requireNotNull(ownerWitness), redeemBytes
                    )
                } else {
                    val leaderConts = if (continuationsForThisInput.isNotEmpty()) {
                        continuationsForThisInput
                    } else if (!inputCov.isNullOrBlank()) {
                        prepared.transaction.outputs.withIndex().filter { (_, out) ->
                            out.covenant?.covenantId.equals(inputCov, ignoreCase = true)
                        }
                    } else {
                        prepared.transaction.outputs.withIndex().filter { (_, out) -> out.covenant != null }
                    }
                    require(leaderConts.isNotEmpty()) {
                        "KCC-20 leader input ${request.index} has no bound continuation outputs"
                    }
                    val nextStates = if (explicitNextStates != null && explicitNextStates.size == leaderConts.size) {
                        explicitNextStates
                    } else {
                        leaderConts.map { (outIdx, out) ->
                            val outJson = outputArray.optJSONObject(outIdx)
                            val outRedeemHex = sequenceOf(
                                "redeemScript", "redeem_script", "redeemScriptHex", "redeem_script_hex", "program", "programHex", "program_hex"
                            ).mapNotNull { key ->
                                outJson?.optString(key, "")?.takeIf { it.isNotBlank() && it != "null" }
                            }.firstOrNull() ?: throw IllegalArgumentException(
                                "KCC-20 leader input ${request.index} requires nextStates or output[$outIdx] redeemScript"
                            )
                            val outProgram = hexToBytes(outRedeemHex)
                            val outTemplate = com.example.network.kaspa.Kcc20ReferenceProtocol.identifyTemplate(outProgram)
                            require(outTemplate == identified) {
                                "Output $outIdx template does not match KCC-20 leader input ${request.index}"
                            }
                            require(com.example.network.kaspa.Kcc20ReferenceProtocol.p2shScript(outProgram)
                                .equals(out.scriptPublicKey.script.replace(" ", ""), ignoreCase = true)) {
                                "Output $outIdx P2SH hash does not match its supplied redeemScript"
                            }
                            com.example.network.kaspa.Kcc20ReferenceProtocol.stateOf(outProgram)
                        }
                    }
                    require(nextStates.size == leaderConts.size) {
                        "KCC-20 nextStates count does not match continuation outputs for input ${request.index}"
                    }
                    require(nextStates.all { it.extensionCommitment.contentEquals(spendState.extensionCommitment) }) {
                        "KCC-20 continuation extension_commitment must match the leader input"
                    }
                    leaderConts.forEachIndexed { k, (_, out) ->
                        val rebuilt = com.example.network.kaspa.Kcc20ReferenceProtocol.programFor(nextStates[k], redeemBytes)
                        require(com.example.network.kaspa.Kcc20ReferenceProtocol.p2shScript(rebuilt)
                            .equals(out.scriptPublicKey.script.replace(" ", ""), ignoreCase = true)) {
                            "KCC-20 continuation output does not match nextStates[$k]"
                        }
                    }
                    com.example.network.kaspa.Kcc20ReferenceProtocol.leaderScriptWithOwnerWitness(
                        nextStates, requireNotNull(ownerWitness), redeemBytes
                    )
                }
                assembledBytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
            } else if (p2shHash != null && redeemHex != null) {
                walletSigScriptHex + pushDataScript(redeemHex)
            } else {
                walletSigScriptHex
            }

            input.signatureScript = signatureScript
            val originalInput = inputArray.optJSONObject(request.index)
                ?: throw IllegalArgumentException("Transaction input is malformed")
            originalInput.put("signatureScript", signatureScript)
        }

        if (prepared.transaction.version >= 1) {
            val report = KaspaTransactionEngine.assessV1MempoolMass(prepared.transaction, prepared.utxoEntries)
            require(report.withinLimits) {
                report.limitViolationReason ?: "Signed v1 transaction exceeds rusty-kaspa v2.1.0 mempool limits"
            }
            require(prepared.feeSompi >= report.minRelayFeeSompi) {
                "Signed v1 transaction fee (${prepared.feeSompi} sompi) is below minimum relay floor (${report.minRelayFeeSompi} sompi)"
            }
            prepared.transaction.mass = report.normalizedMaxMass
            txRoot.put("mass", report.normalizedMaxMass)
        }
        return signedRoot.toString()
    }

    fun parseNextStatesFromJson(vararg objects: JSONObject?): List<com.example.network.kaspa.Kcc20ReferenceProtocol.CellState>? {
        val array = objects.firstNotNullOfOrNull { obj ->
            obj?.optJSONArray("nextStates") ?: obj?.optJSONArray("next_states")
        } ?: return null
        require(array.length() > 0) { "nextStates must contain at least one successor state" }

        return (0 until array.length()).map { idx ->
            val item = array.optJSONObject(idx)
                ?: throw IllegalArgumentException("nextStates[$idx] must be an object")
            val amountStr = sequenceOf("amount", "value", "amountBaseUnits", "amount_base_units")
                .mapNotNull { key ->
                    if (item.has(key) && !item.isNull(key)) item.optString(key, "").trim().takeIf { it.isNotEmpty() } else null
                }.firstOrNull()
                ?: throw IllegalArgumentException("nextStates[$idx].amount is required")
            val amount = amountStr.toBigIntegerOrNull()
                ?: throw IllegalArgumentException("nextStates[$idx].amount must be an integer")
            require(amount.signum() >= 0) { "nextStates[$idx].amount cannot be negative" }

            val ownerHex = item.optString("owner", "").trim().lowercase().removePrefix("0x")
            require(ownerHex.matches(Regex("[0-9a-f]{64}"))) {
                "nextStates[$idx].owner must be exactly 32 bytes of hex"
            }
            val ownerScheme = item.optInt("ownerScheme", item.optInt("owner_scheme", -1))
            val borrowScheme = item.optInt("borrowScheme", item.optInt("borrow_scheme", -1))
            require(ownerScheme in 0..4) { "nextStates[$idx].ownerScheme must be in 0..4" }
            require(borrowScheme in 0..3) { "nextStates[$idx].borrowScheme must be in 0..3" }

            val borrowGuardHex = item.optString("borrowGuard", item.optString("borrow_guard", ""))
                .trim().lowercase().removePrefix("0x")
            val borrowGuard = if (borrowGuardHex.isBlank() && borrowScheme == 0) {
                ByteArray(32)
            } else {
                require(borrowGuardHex.matches(Regex("[0-9a-f]{64}"))) {
                    "nextStates[$idx].borrowGuard must be exactly 32 bytes for borrowScheme $borrowScheme"
                }
                hexToBytes(borrowGuardHex)
            }

            val extHex = item.optString("extensionCommitment", item.optString("extension_commitment", ""))
                .trim().lowercase().removePrefix("0x")
            val extensionCommitment = if (extHex.isBlank()) {
                ByteArray(32)
            } else {
                require(extHex.matches(Regex("[0-9a-f]{64}"))) {
                    "nextStates[$idx].extensionCommitment must be exactly 32 bytes"
                }
                hexToBytes(extHex)
            }

            com.example.network.kaspa.Kcc20ReferenceProtocol.CellState(
                amount = amount,
                owner = hexToBytes(ownerHex),
                ownerScheme = ownerScheme,
                borrowScheme = borrowScheme,
                borrowGuard = borrowGuard,
                extensionCommitment = extensionCommitment
            )
        }
    }

    fun signForDapp(prepared: Prepared, privateKey: BigInteger): String =
        sign(prepared, privateKey, isDappSigning = true)

    fun signForDapp(prepared: Prepared, signer: CryptoUtils.KaspaSighashSigner): String =
        sign(prepared, signer, isDappSigning = true)

    private fun parseAndValidate(txJsonString: String, signInputs: List<SignInput>, redeemScript: String): Prepared {
        require(txJsonString.isNotBlank() && txJsonString.length <= MAX_TRANSACTION_JSON_CHARS) {
            "Transaction JSON is empty or too large"
        }
        val root = try {
            JSONObject(txJsonString)
        } catch (_: Exception) {
            throw IllegalArgumentException("Invalid transaction JSON")
        }
        val txRoot = root.optJSONObject("transaction") ?: root.optJSONObject("tx") ?: root
        val txVersion = txRoot.optInt("version", 0)
        val inputArray = txRoot.optJSONArray("inputs")
            ?: throw IllegalArgumentException("Transaction inputs are missing")
        val outputArray = txRoot.optJSONArray("outputs")
            ?: throw IllegalArgumentException("Transaction outputs are missing")
        require(inputArray.length() in 1..MAX_INPUTS) { "Invalid input count" }
        require(outputArray.length() in 1..MAX_OUTPUTS) { "Invalid output count" }

        val utxoEntries = ArrayList<KaspaTransactionEngine.KaspaUtxoEntry>(inputArray.length())
        val inputs = ArrayList<KaspaTransactionEngine.KaspaTransactionInput>(inputArray.length())
        val seenOutpoints = HashSet<String>()
        val inputRedeemScripts = ArrayList<String>(inputArray.length())
        var inputSum = 0L
        for (index in 0 until inputArray.length()) {
            val item = inputArray.optJSONObject(index)
                ?: throw IllegalArgumentException("Transaction input $index is malformed")

            val outpointRaw = item.opt("previousOutpoint")
                ?: item.opt("previous_outpoint")
                ?: item.opt("outpoint")
                ?: item.opt("prevOutpoint")
                ?: item.opt("prev_outpoint")

            var parsedTxId = ""
            var parsedOutIndex = -1L

            if (outpointRaw is String) {
                val str = outpointRaw.trim()
                if (str.contains(":") || str.contains("/")) {
                    val delimiter = if (str.contains(":")) ":" else "/"
                    parsedTxId = str.substringBefore(delimiter).trim()
                    parsedOutIndex = str.substringAfter(delimiter).trim().toLongOrNull() ?: -1L
                } else if (str.matches(Regex("(?i)[0-9a-f]{64}"))) {
                    parsedTxId = str
                }
            }

            val outpointObj = when (outpointRaw) {
                is JSONObject -> outpointRaw
                else -> item
            }

            if (parsedTxId.isBlank()) {
                parsedTxId = outpointObj.optString("transactionId", 
                    outpointObj.optString("transaction_id", 
                    outpointObj.optString("txId", 
                    outpointObj.optString("tx_id", 
                    outpointObj.optString("txid", 
                    outpointObj.optString("hash",
                    outpointObj.optString("tx_hash", 
                    outpointObj.optString("id",
                    item.optString("transactionId",
                    item.optString("transaction_id",
                    item.optString("txId",
                    item.optString("tx_id",
                    item.optString("txid",
                    item.optString("hash", ""))))))))))))))
            }

            if (parsedOutIndex < 0L) {
                parsedOutIndex = outpointObj.optLong("index", 
                    outpointObj.optLong("outputIndex", 
                    outpointObj.optLong("output_index",
                    outpointObj.optLong("outpointIndex",
                    outpointObj.optLong("outpoint_index",
                    outpointObj.optLong("vout", 
                    outpointObj.optLong("n",
                    item.optLong("index",
                    item.optLong("outputIndex",
                    item.optLong("output_index",
                    item.optLong("vout", -1L)))))))))))
            }

            val txId = parsedTxId
            val outIndex = parsedOutIndex
            require(txId.matches(Regex("(?i)[0-9a-f]{64}"))) { "Input $index is missing its previous outpoint or has an invalid transaction id" }
            require(outIndex >= 0L && outIndex <= 0xffffffffL) { "Input $index has an invalid outpoint index" }
            require(seenOutpoints.add("${txId.lowercase()}:$outIndex")) {
                "Transaction contains duplicate outpoints"
            }
            val utxoJson = item.optJSONObject("utxoEntry")
                ?: item.optJSONObject("utxo_entry")
                ?: item.optJSONObject("utxo")
                ?: item.optJSONObject("entry")
                ?: txRoot.optJSONArray("utxoEntries")?.optJSONObject(index)
                ?: root.optJSONArray("utxoEntries")?.optJSONObject(index)
                ?: txRoot.optJSONArray("utxos")?.optJSONObject(index)
                ?: root.optJSONArray("utxos")?.optJSONObject(index)
                ?: item // Fallback: check if UTXO fields are at the top level
            val utxo = KaspaTransactionEngine.KaspaUtxoEntry.fromJson(utxoJson)
            val inputRedeemScript = sequenceOf(
                "redeemScript", "redeem_script", "redeem", "redeemScriptHex", "redeem_script_hex",
                "witnessScript", "witness_script", "covenantRedeemScript", "covenant_redeem_script"
            ).mapNotNull { key ->
                item.optString(key, "").takeIf { it.isNotBlank() }
                    ?: utxoJson.optString(key, "").takeIf { it.isNotBlank() }
                    ?: item.optJSONObject("covenant")?.optString(key, "")?.takeIf { it.isNotBlank() }
                    ?: utxoJson.optJSONObject("covenant")?.optString(key, "")?.takeIf { it.isNotBlank() }
            }.firstOrNull()
                ?: txRoot.optJSONArray("redeemScripts")?.optString(index, "")?.takeIf { it.isNotBlank() }
                ?: root.optJSONArray("redeemScripts")?.optString(index, "")?.takeIf { it.isNotBlank() }
                ?: txRoot.optJSONObject("redeemScripts")?.optString(index.toString(), "")?.takeIf { it.isNotBlank() }
                ?: root.optJSONObject("redeemScripts")?.optString(index.toString(), "")?.takeIf { it.isNotBlank() }
                ?: run {
                    val p2shMatch = Regex("aa20([0-9a-f]{64})87").matchEntire(utxo.scriptPublicKey.script.replace(" ", "").lowercase())?.groupValues?.get(1)
                    Kcc20NoteScanner.findRedeemScript(txId, outIndex, p2shMatch) ?: ""
                }
            inputRedeemScripts += inputRedeemScript
            require(utxo.amount > 0L) { "Input $index has an invalid UTXO amount" }
            require(utxo.scriptPublicKey.script.matches(Regex("(?i)([0-9a-f]{2})+"))) {
                "Input $index has an invalid UTXO script"
            }
            inputSum = Math.addExact(inputSum, utxo.amount)
            utxoEntries += utxo
            val computeBudget = item.optInt("computeBudget", item.optInt("compute_budget", 0))
            require(computeBudget in 0..0xffff) { "Input $index has invalid computeBudget $computeBudget" }
            val defaultSigOpCount = if (txVersion >= 1) 0 else 1
            inputs += KaspaTransactionEngine.KaspaTransactionInput(
                previousOutpoint = KaspaTransactionEngine.KaspaOutpoint(txId.lowercase(), outIndex),
                signatureScript = item.optString("signatureScript", item.optString("signature_script", "")),
                sequence = item.optLong("sequence", 0L),
                sigOpCount = item.optInt("sigOpCount", item.optInt("sig_op_count", defaultSigOpCount)),
                computeBudget = computeBudget
            )
        }

        val outputs = ArrayList<KaspaTransactionEngine.KaspaTransactionOutput>(outputArray.length())
        var outputSum = 0L
        for (index in 0 until outputArray.length()) {
            val item = outputArray.optJSONObject(index)
                ?: throw IllegalArgumentException("Transaction output $index is malformed")
            val amount = sequenceOf("value", "amount")
                .mapNotNull { key -> if (item.has(key)) item.optString(key).trim().toLongOrNull() else null }
                .firstOrNull() ?: -1L
            require(amount >= 0L) { "Output $index has an invalid amount" }
            val script = parseOutputScriptPublicKey(item, index)
            require(script.script.matches(Regex("(?i)([0-9a-f]{2})+"))) {
                "Output $index has an invalid script"
            }
            outputSum = Math.addExact(outputSum, amount)
            val covenantJson = item.optJSONObject("covenant")
            val covenant = covenantJson?.let {
                require(txVersion >= 1) {
                    "Output $index covenant binding requires transaction version 1"
                }
                val authInput = it.optInt("authorizingInput", it.optInt("authorizing_input", -1))
                val covId = it.optString("covenantId", it.optString("covenant_id", ""))
                    .trim().lowercase().removePrefix("0x")
                require(authInput in inputs.indices) {
                    "Output $index covenant authorizingInput ($authInput) is out of bounds"
                }
                require(covId.matches(Regex("[0-9a-f]{64}"))) {
                    "Output $index has invalid covenantId"
                }
                KaspaTransactionEngine.KaspaCovenantBinding(
                    authorizingInput = authInput,
                    covenantId = covId
                )
            }
            outputs += KaspaTransactionEngine.KaspaTransactionOutput(amount, script, covenant)
        }
        require(inputSum >= outputSum) { "Transaction outputs exceed the declared input value" }
        val fee = inputSum - outputSum
        require(fee >= 0L) {
            "Transaction outputs ($outputSum sompi) exceed inputs ($inputSum sompi)"
        }

        val tx = KaspaTransactionEngine.KaspaTransaction(
            version = txVersion,
            inputs = inputs,
            outputs = outputs,
            lockTime = txRoot.optLong("lockTime", txRoot.optLong("lock_time", 0L)),
            subnetworkId = txRoot.optString("subnetworkId", txRoot.optString("subnetwork_id", KaspaTransactionEngine.DEFAULT_SUBNETWORK_ID)),
            gas = txRoot.optLong("gas", 0L),
            payload = txRoot.optString("payload", ""),
            mass = txRoot.optLong("mass", 0L)
        )
        if (tx.version >= 1) {
            val report = KaspaTransactionEngine.assessV1MempoolMass(tx, utxoEntries)
            require(report.withinLimits) {
                report.limitViolationReason ?: "Transaction mass exceeds rusty-kaspa v2.1.0 mempool limits"
            }
        } else {
            val calculatedMass = KaspaTransactionEngine.calculateMass(tx, utxoEntries)
            require(calculatedMass <= KaspaTransactionEngine.MAXIMUM_STANDARD_TRANSACTION_MASS) {
                "Transaction mass exceeds the standard mempool limit"
            }
        }
        val resolvedSignInputs = signInputs.map { request ->
            if (request.redeemScript.isNotBlank()) request
            else {
                val fromList = inputRedeemScripts.getOrNull(request.index).orEmpty()
                val prevOut = inputs.getOrNull(request.index)?.previousOutpoint
                val utxo = utxoEntries.getOrNull(request.index)
                val p2shMatch = utxo?.let { Regex("aa20([0-9a-f]{64})87").matchEntire(it.scriptPublicKey.script.replace(" ", "").lowercase())?.groupValues?.get(1) }
                val fromCache = Kcc20NoteScanner.findRedeemScript(prevOut?.transactionId, prevOut?.index, p2shMatch).orEmpty()
                request.copy(
                    redeemScript = fromList.ifBlank { fromCache }
                )
            }
        }
        return Prepared(root, tx, utxoEntries, resolvedSignInputs, inputSum, outputSum, fee, redeemScript)
    }

    private fun parseOutputScriptPublicKey(
        output: JSONObject,
        index: Int
    ): KaspaTransactionEngine.KaspaScriptPublicKey {
        val nested = output.optJSONObject("scriptPublicKey")
            ?: output.optJSONObject("script_public_key")
        if (nested != null) {
            return KaspaTransactionEngine.KaspaScriptPublicKey.fromJson(nested)
        }

        // Some PSKT producers flatten the script public key to its hex script.
        // Accept only an explicit script field; never derive one from an address or input.
        val flatScript = sequenceOf(
            "scriptPublicKey",
            "script_public_key",
            "script",
            "scriptPublicKeyHex",
            "script_public_key_hex"
        ).mapNotNull { key ->
            if (!output.has(key) || output.isNull(key)) null
            else output.optString(key).trim().takeIf { it.isNotEmpty() && it != "null" }
        }.firstOrNull()

        if (flatScript != null) {
            val explicitVersion = sequenceOf(
                "scriptPublicKeyVersion",
                "script_public_key_version",
                "version"
            ).firstOrNull { output.has(it) && !output.isNull(it) }
                ?.let { output.optInt(it, 0) }
            return KaspaTransactionEngine.parseFlatScriptPublicKey(flatScript, explicitVersion)
        }

        throw IllegalArgumentException(
            "Output $index is missing its script public key (expected scriptPublicKey or script_public_key object, or an explicit script hex field)"
        )
    }

    private fun hexToBytes(value: String): ByteArray =
        value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun pushDataScript(dataHex: String): String {
        val byteLength = dataHex.length / 2
        val prefix = when {
            byteLength <= 75 -> "%02x".format(byteLength)
            byteLength <= 255 -> "4c" + "%02x".format(byteLength)
            byteLength <= 65535 -> "4d" + "%04x".format(Integer.reverseBytes(byteLength).ushr(16))
            else -> throw IllegalArgumentException("P2SH redeemScript is too large")
        }
        return prefix + dataHex
    }

    fun reviewText(prepared: Prepared, origin: String, network: String, address: String): String {
        val lines = ArrayList<String>()
        lines += "Website: $origin"
        lines += "Network: $network"
        lines += "Account: $address"
        lines += "Inputs to sign: ${prepared.signInputs.size}"
        lines += "Total amount: ${KaspaTransactionEngine.formatKas(KaspaTransactionEngine.sompiToKas(prepared.outputSumSompi))} KAS"
        lines += "Estimated fee: ${prepared.feeKas} KAS"
        return lines.joinToString("\n")
    }
}
