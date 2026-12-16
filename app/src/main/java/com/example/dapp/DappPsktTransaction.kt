package com.example.dapp

import com.example.network.CryptoUtils
import com.example.network.SigningAuthorizationManager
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
        val walletPublicKeyHex: String = "",
        val allowNonSighashAll: Boolean = false
    ) {
        val feeKas: String
            get() = KaspaTransactionEngine.formatKas(KaspaTransactionEngine.sompiToKas(feeSompi))

        val reviewSummary: SigningAuthorizationManager.KaspaTxReview?
            get() = if (walletPublicKeyHex.isBlank() || signInputs.isEmpty()) {
                null
            } else {
                val hash = computeReviewHash(this, isDappSigning = false)
                SigningAuthorizationManager.KaspaTxReview(
                    reviewHash = hash,
                    shortReviewFingerprint = hash.take(6).joinToString("") { "%02x".format(it) }
                )
            }
    }

    fun isValidKaspaSighashType(sighashType: Int, allowNonSighashAll: Boolean): Boolean {
        if (!allowNonSighashAll) {
            return sighashType == KaspaTransactionEngine.SIGHASH_ALL
        }
        val base = sighashType and KaspaTransactionEngine.SIGHASH_MASK
        val validBase = base == KaspaTransactionEngine.SIGHASH_ALL ||
                        base == KaspaTransactionEngine.SIGHASH_NONE ||
                        base == KaspaTransactionEngine.SIGHASH_SINGLE
        val allowedBits = KaspaTransactionEngine.SIGHASH_ANYONECANPAY or KaspaTransactionEngine.SIGHASH_MASK
        val extraBits = sighashType and allowedBits.inv()
        return validBase && extraBits == 0
    }

    fun prepareForSigning(
        txJsonString: String,
        signInputsJson: JSONArray,
        walletPublicKeyHex: String,
        isPolicy: Boolean = false,
        redeemScript: String = "",
        allowNonSighashAll: Boolean = false
    ): Prepared {
        require(walletPublicKeyHex.matches(Regex("(?i)[0-9a-f]{64}"))) {
            "Invalid active wallet public key"
        }
        val effectiveAllowNonSighashAll = allowNonSighashAll || runCatching {
            val root = JSONObject(txJsonString)
            val txObj = root.optJSONObject("transaction") ?: root.optJSONObject("tx")
            root.optBoolean("allowNonSighashAll", root.optBoolean("allow_non_sighashall",
                txObj?.optBoolean("allowNonSighashAll", txObj.optBoolean("allow_non_sighashall", false)) ?: false))
        }.getOrDefault(false)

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
            require(isValidKaspaSighashType(sighashType, effectiveAllowNonSighashAll)) {
                if (!effectiveAllowNonSighashAll) {
                    "Only SIGHASH_ALL (1) is supported unless allowNonSighashAll is enabled"
                } else {
                    "Unsupported or invalid sighash type: $sighashType"
                }
            }
            SignInput(inputIndex, sighashType, redeemScript)
        }
        require(requests.map { it.index }.distinct().size == requests.size) {
            "Duplicate input index requested"
        }
        val prepared = parseAndValidate(txJsonString, requests, redeemScript).copy(
            walletPublicKeyHex = walletPublicKeyHex.lowercase(),
            allowNonSighashAll = effectiveAllowNonSighashAll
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
                    ?: prepared.redeemScript.takeIf { it.isNotBlank() }

                if (redeem.isNullOrBlank()) {
                    val prevOut = prepared.transaction.inputs.getOrNull(request.index)?.previousOutpoint
                    redeem = Kcc20NoteScanner.findRedeemScript(prevOut?.transactionId, prevOut?.index, p2shHash)
                }

                if (redeem.isNullOrBlank()) {
                    val expectedP2shHash = CryptoUtils.blake2b256(hexToBytes(expectedScript))
                        .joinToString("") { "%02x".format(it) }
                    if (expectedP2shHash.equals(p2shHash, ignoreCase = true)) {
                        redeem = expectedScript
                    }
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
                val isCovenantNote = if (identifiedKcc20 != null) {
                    val cellState = com.example.network.kaspa.Kcc20ReferenceProtocol.stateOf(redeemBytes)
                    require(cellState.borrowScheme == 0) {
                        "KCC-20 input ${request.index} borrow_scheme ${cellState.borrowScheme} is not supported (§10)"
                    }
                    require(cellState.extensionCommitment.all { it == 0.toByte() }) {
                        "KCC-20 input ${request.index} non-zero extension_commitment is not supported (§10)"
                    }
                    require(cellState.amount.signum() >= 0) {
                        "KCC-20 input ${request.index} has negative token amount"
                    }
                    val stateOwnerHex = cellState.owner.joinToString("") { "%02x".format(it.toInt() and 0xff) }
                    cellState.ownerScheme == 0x00 && stateOwnerHex == pubHex
                } else {
                    (redeemHex.contains("20" + pubHex) || redeemHex.contains(pubHex)) &&
                        (redeemHex.length >= 68)
                }
                require(isStandardP2pk || isCovenantNote) {
                    "P2SH input ${request.index} is not a supported single-key P2PK deposit or owner-0x00 KCC-20 cell for the active wallet key"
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

    fun canonicalTxJsonAndSignInputs(
        prepared: Prepared,
        isDappSigning: Boolean = false
    ): Pair<String, String> {
        val tx = prepared.transaction
        val inputsArr = JSONArray()
        tx.inputs.forEachIndexed { idx, inp ->
            val utxo = prepared.utxoEntries[idx]
            val inpObj = inp.toJson(tx.version)
            inpObj.put("utxoEntry", utxo.toJson())
            inputsArr.put(inpObj)
        }
        val outputsArr = JSONArray()
        tx.outputs.forEach { out ->
            outputsArr.put(out.toJson())
        }
        val txJson = JSONObject()
            .put("version", tx.version)
            .put("inputs", inputsArr)
            .put("outputs", outputsArr)
            .put("lockTime", tx.lockTime)
            .put("subnetworkId", tx.subnetworkId)
            .put("gas", tx.gas)
            .put("payload", tx.payload)
            .toString()

        val signInputsArr = JSONArray()
        prepared.signInputs.forEach { req ->
            val reqObj = JSONObject()
                .put("index", req.index)
                .put("sighashType", req.sighashType)
                .put("isDappSigning", isDappSigning)
            val resolvedRedeem = req.redeemScript.takeIf { it.isNotBlank() }
                ?: prepared.redeemScript.takeIf { it.isNotBlank() }
            if (!resolvedRedeem.isNullOrBlank()) {
                reqObj.put("redeemScript", resolvedRedeem.lowercase())
            }
            signInputsArr.put(reqObj)
        }
        return txJson to signInputsArr.toString()
    }

    fun computeReviewHash(prepared: Prepared, isDappSigning: Boolean = false): ByteArray {
        val (txJson, signInputsJson) = canonicalTxJsonAndSignInputs(prepared, isDappSigning)
        return CryptoUtils.computeKaspaTxReviewHash(txJson, signInputsJson)
    }

    fun sign(prepared: Prepared, privateKey: BigInteger, isDappSigning: Boolean = false): String {
        throw SecurityException(
            "Direct privateKey BigInteger PSKT signing is disabled; use ticket-authorized native signer"
        )
    }

    fun sign(
        prepared: Prepared,
        signer: CryptoUtils.KaspaSighashSigner,
        authorization: SigningAuthorizationManager.AuthorizationTicket,
        isDappSigning: Boolean = false,
        networkId: String = "kaspa"
    ): String = sign(
        prepared = prepared,
        signer = signer,
        isDappSigning = isDappSigning,
        ticket = authorization.token,
        networkId = networkId
    )

    fun sign(
        prepared: Prepared,
        signer: CryptoUtils.KaspaSighashSigner,
        isDappSigning: Boolean = false,
        ticket: String = "",
        networkId: String = ""
    ): String {
        val walletPublicKey = hexToBytes(prepared.walletPublicKeyHex)
        require(walletPublicKey.size == 32 && signer.publicKeyBytes.contentEquals(walletPublicKey)) {
            "Signer public key does not match the prepared transaction wallet"
        }
        if (ticket.isBlank() || networkId.isBlank()) {
            throw SecurityException("Signing authorization ticket and network ID are required for Kaspa PSKT signing")
        }
        val (txJson, signInputsJson) = canonicalTxJsonAndSignInputs(prepared, isDappSigning)
        val nativeSigned = signer.signTransactionAuthorized(ticket, networkId, txJson, signInputsJson)
        val signaturesArr = nativeSigned.getJSONArray("signatures")
        val sigMap = HashMap<Int, Pair<String, String>>(signaturesArr.length())
        for (i in 0 until signaturesArr.length()) {
            val entry = signaturesArr.getJSONObject(i)
            val idx = entry.getInt("index")
            val sigHex = entry.getString("signatureHex")
            val sigScript = entry.optString("signatureScript", "")
            sigMap[idx] = sigHex to sigScript
        }

        val signedRoot = JSONObject(prepared.originalJson.toString())
        val txRoot = signedRoot.optJSONObject("transaction") ?: signedRoot.optJSONObject("tx") ?: signedRoot
        val inputArray = txRoot.optJSONArray("inputs")
            ?: throw IllegalArgumentException("Transaction inputs are missing")
        for (request in prepared.signInputs) {
            val input = prepared.transaction.inputs[request.index]
            val utxoEntry = prepared.utxoEntries[request.index]
            val (signature, nativeSigScript) = sigMap[request.index]
                ?: throw IllegalStateException("Native signer did not return signature for input ${request.index}")

            val sighash = KaspaTransactionEngine.calcSchnorrSignatureHash(
                prepared.transaction,
                request.index,
                request.sighashType,
                utxoEntry
            )
            require(CryptoUtils.verifySchnorrSignature(signature, sighash, walletPublicKey)) {
                "Input ${request.index} signature failed local Schnorr verification for the active wallet key"
            }
            val lockingScript = utxoEntry.scriptPublicKey.script.replace(" ", "").lowercase()
            val redeem = if (!isDappSigning && Regex("aa20[0-9a-f]{64}87").matches(lockingScript)) {
                val prevOut = input.previousOutpoint
                val p2shHash = Regex("aa20([0-9a-f]{64})87").matchEntire(lockingScript)?.groupValues?.get(1)
                val redeemScript = request.redeemScript.takeIf { it.isNotBlank() }
                    ?: prepared.redeemScript.takeIf { it.isNotBlank() }
                    ?: Kcc20NoteScanner.findRedeemScript(prevOut.transactionId, prevOut.index, p2shHash)
                    ?: throw IllegalArgumentException("P2SH redeemScript is required for input ${request.index}")
                pushDataScript(redeemScript.lowercase())
            } else {
                ""
            }
            val signatureScript = if (!isDappSigning && nativeSigScript.isNotBlank()) {
                nativeSigScript
            } else {
                "41" + signature + "%02x".format(request.sighashType) + redeem
            }
            input.signatureScript = signatureScript
            val originalInput = inputArray.optJSONObject(request.index)
                ?: throw IllegalArgumentException("Transaction input is malformed")
            originalInput.put("signatureScript", signatureScript)
        }
        return signedRoot.toString()
    }

    /**
     * Signs a structured KCC-20 transaction prepared by the wallet bridge:
     * - Executes ticketed signing in Rust via [signTransactionAuthorized].
     * - For P2SH inputs matching a pinned KCC-20 template (Reference or KB), wraps the wallet's
     *   `41 || sig64 || 01` signature inside `leaderScript(nextStates, ...)` or `delegatorScript(...)`.
     * - Updates `tx.mass` on Version 1 transactions and enforces rusty-kaspa v2.1.0 limits + relay floor.
     */
    fun signKcc20StructuredTransaction(
        prepared: Prepared,
        privateKey: BigInteger,
        explicitNextStates: List<com.example.network.kaspa.Kcc20ReferenceProtocol.CellState>? = null
    ): String {
        throw SecurityException(
            "Direct privateKey BigInteger KCC-20 signing is disabled; use ticket-authorized native signer"
        )
    }

    fun signKcc20StructuredTransaction(
        prepared: Prepared,
        signer: CryptoUtils.KaspaSighashSigner,
        authorization: SigningAuthorizationManager.AuthorizationTicket,
        explicitNextStates: List<com.example.network.kaspa.Kcc20ReferenceProtocol.CellState>? = null,
        networkId: String = "kaspa"
    ): String = signKcc20StructuredTransaction(
        prepared = prepared,
        signer = signer,
        explicitNextStates = explicitNextStates,
        ticket = authorization.token,
        networkId = networkId
    )

    fun signKcc20StructuredTransaction(
        prepared: Prepared,
        signer: CryptoUtils.KaspaSighashSigner,
        explicitNextStates: List<com.example.network.kaspa.Kcc20ReferenceProtocol.CellState>? = null,
        ticket: String = "",
        networkId: String = ""
    ): String {
        val walletPublicKey = hexToBytes(prepared.walletPublicKeyHex)
        require(walletPublicKey.size == 32 && signer.publicKeyBytes.contentEquals(walletPublicKey)) {
            "Signer public key does not match the prepared transaction wallet"
        }
        if (ticket.isBlank() || networkId.isBlank()) {
            throw SecurityException("Signing authorization ticket and network ID are required for KCC-20 signing")
        }
        val (txJson, signInputsJson) = canonicalTxJsonAndSignInputs(prepared, isDappSigning = false)
        val nativeSigned = signer.signTransactionAuthorized(ticket, networkId, txJson, signInputsJson)
        val signaturesArr = nativeSigned.getJSONArray("signatures")
        val sigHexByIndex = HashMap<Int, String>(signaturesArr.length())
        for (i in 0 until signaturesArr.length()) {
            val entry = signaturesArr.getJSONObject(i)
            sigHexByIndex[entry.getInt("index")] = entry.getString("signatureHex")
        }

        val signedRoot = JSONObject(prepared.originalJson.toString())
        val txRoot = signedRoot.optJSONObject("transaction") ?: signedRoot.optJSONObject("tx") ?: signedRoot
        val inputArray = txRoot.optJSONArray("inputs")
            ?: throw IllegalArgumentException("Transaction inputs are missing")
        val outputArray = txRoot.optJSONArray("outputs") ?: JSONArray()

        for (request in prepared.signInputs) {
            val input = prepared.transaction.inputs[request.index]
            val utxoEntry = prepared.utxoEntries[request.index]
            val sighash = KaspaTransactionEngine.calcSchnorrSignatureHash(
                prepared.transaction,
                request.index,
                request.sighashType,
                utxoEntry
            )
            val signature = sigHexByIndex[request.index]
                ?: throw IllegalStateException("Native signer did not return signature for input ${request.index}")
            require(CryptoUtils.verifySchnorrSignature(signature, sighash, walletPublicKey)) {
                "Input ${request.index} signature failed local Schnorr verification for the active wallet key"
            }

            val walletSigScriptHex = "41" + signature + "%02x".format(request.sighashType)
            val lockingScript = utxoEntry.scriptPublicKey.script.replace(" ", "").lowercase()
            val p2shHash = Regex("aa20([0-9a-f]{64})87").matchEntire(lockingScript)?.groupValues?.get(1)

            val signatureScript = if (p2shHash != null) {
                val prevOut = input.previousOutpoint
                val redeemHex = (request.redeemScript.takeIf { it.isNotBlank() }
                    ?: prepared.redeemScript.takeIf { it.isNotBlank() }
                    ?: Kcc20NoteScanner.findRedeemScript(prevOut.transactionId, prevOut.index, p2shHash)
                    ?: throw IllegalArgumentException("P2SH redeemScript is required for input ${request.index}"))
                    .lowercase()
                val redeemBytes = hexToBytes(redeemHex)
                val identified = runCatching {
                    com.example.network.kaspa.Kcc20ReferenceProtocol.identifyTemplate(redeemBytes)
                }.getOrNull()

                if (identified != null) {
                    require(prepared.transaction.version >= 1) {
                        "KCC-20 cell input ${request.index} requires transaction version 1 (sigOpCount=0, computeBudget)"
                    }
                    val inputCov = utxoEntry.covenantId?.trim()?.lowercase()?.removePrefix("0x")
                    val continuationsForThisInput = prepared.transaction.outputs.withIndex().filter { (_, out) ->
                        val cov = out.covenant ?: return@filter false
                        cov.authorizingInput == request.index &&
                            (inputCov.isNullOrBlank() || cov.covenantId.equals(inputCov, ignoreCase = true))
                    }
                    val hasEarlierSameFamilyCell = if (!inputCov.isNullOrBlank()) {
                        (0 until request.index).any { prevIdx ->
                            prepared.utxoEntries.getOrNull(prevIdx)?.covenantId?.equals(inputCov, ignoreCase = true) == true
                        }
                    } else false

                    val isDelegator = hasEarlierSameFamilyCell && continuationsForThisInput.isEmpty()
                    val assembledBytes = if (isDelegator) {
                        com.example.network.kaspa.Kcc20ReferenceProtocol.delegatorScript(walletSigScriptHex, redeemBytes)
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
                                ).mapNotNull { k -> outJson?.optString(k, "")?.takeIf { it.isNotBlank() && it != "null" } }
                                    .firstOrNull()
                                    ?: throw IllegalArgumentException(
                                        "KCC-20 leader input ${request.index} requires nextStates or output[$outIdx] redeemScript to build transfer signature script"
                                    )
                                val outRedeemBytes = hexToBytes(outRedeemHex)
                                val outTemplate = com.example.network.kaspa.Kcc20ReferenceProtocol.identifyTemplate(outRedeemBytes)
                                    ?: throw IllegalArgumentException("Output $outIdx redeemScript does not match pinned KCC-20 template")
                                require(outTemplate == identified) {
                                    "Output $outIdx template (${outTemplate.id}) does not match leader template (${identified.id})"
                                }
                                val expectedOutSpk = com.example.network.kaspa.Kcc20ReferenceProtocol.p2shScript(outRedeemBytes)
                                require(expectedOutSpk.equals(out.scriptPublicKey.script.replace(" ", ""), ignoreCase = true)) {
                                    "Output $outIdx scriptPublicKey does not match its KCC-20 redeemScript P2SH hash"
                                }
                                com.example.network.kaspa.Kcc20ReferenceProtocol.stateOf(outRedeemBytes)
                            }
                        }
                        leaderConts.forEachIndexed { k, (outIdx, out) ->
                            val rebuilt = com.example.network.kaspa.Kcc20ReferenceProtocol.programFor(nextStates[k], redeemBytes)
                            val rebuiltSpk = com.example.network.kaspa.Kcc20ReferenceProtocol.p2shScript(rebuilt)
                            require(rebuiltSpk.equals(out.scriptPublicKey.script.replace(" ", ""), ignoreCase = true)) {
                                "Continuation output $outIdx P2SH mismatch against nextStates[$k]"
                            }
                        }
                        com.example.network.kaspa.Kcc20ReferenceProtocol.leaderScript(nextStates, walletSigScriptHex, redeemBytes)
                    }
                    assembledBytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
                } else {
                    walletSigScriptHex + pushDataScript(redeemHex)
                }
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
        if (array.length() == 0) return null
        return (0 until array.length()).mapNotNull { idx ->
            val item = array.optJSONObject(idx) ?: return null
            val amountStr = sequenceOf("amount", "value", "amountBaseUnits", "amount_base_units")
                .mapNotNull { k -> if (item.has(k) && !item.isNull(k)) item.optString(k, "").trim().takeIf { it.isNotEmpty() } else null }
                .firstOrNull() ?: return null
            val amount = amountStr.toBigIntegerOrNull() ?: return null
            val ownerHex = item.optString("owner", "").trim().lowercase().removePrefix("0x")
            if (!ownerHex.matches(Regex("[0-9a-f]{64}"))) return null
            val ownerScheme = item.optInt("ownerScheme", item.optInt("owner_scheme", 0))
            val borrowScheme = item.optInt("borrowScheme", item.optInt("borrow_scheme", 0))
            val borrowGuardHex = item.optString("borrowGuard", item.optString("borrow_guard", "")).trim().lowercase().removePrefix("0x")
            val borrowGuard = if (borrowGuardHex.matches(Regex("[0-9a-f]{64}"))) hexToBytes(borrowGuardHex) else ByteArray(32)
            val extHex = item.optString("extensionCommitment", item.optString("extension_commitment", "")).trim().lowercase().removePrefix("0x")
            val ext = if (extHex.matches(Regex("[0-9a-f]{64}"))) hexToBytes(extHex) else ByteArray(32)
            com.example.network.kaspa.Kcc20ReferenceProtocol.CellState(
                amount = amount,
                owner = hexToBytes(ownerHex),
                ownerScheme = ownerScheme,
                borrowScheme = borrowScheme,
                borrowGuard = borrowGuard,
                extensionCommitment = ext
            )
        }
    }

    fun signForDapp(prepared: Prepared, privateKey: BigInteger): String =
        sign(prepared, privateKey, isDappSigning = true)

    fun signForDapp(
        prepared: Prepared,
        signer: CryptoUtils.KaspaSighashSigner,
        authorization: SigningAuthorizationManager.AuthorizationTicket,
        networkId: String = "kaspa"
    ): String = sign(prepared, signer, isDappSigning = true, ticket = authorization.token, networkId = networkId)

    fun signForDapp(
        prepared: Prepared,
        signer: CryptoUtils.KaspaSighashSigner,
        ticket: String = "",
        networkId: String = ""
    ): String = sign(prepared, signer, isDappSigning = true, ticket = ticket, networkId = networkId)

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
                ?: sequenceOf("redeemScript", "redeem_script", "redeem", "redeemScriptHex", "redeem_script_hex")
                    .mapNotNull { key ->
                        txRoot.optString(key, "").takeIf { it.isNotBlank() }
                            ?: root.optString(key, "").takeIf { it.isNotBlank() }
                    }.firstOrNull().orEmpty().ifBlank {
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
