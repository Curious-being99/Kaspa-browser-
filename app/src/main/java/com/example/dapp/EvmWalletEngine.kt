package com.example.dapp

import com.example.network.CryptoUtils
import org.json.JSONObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.web3j.crypto.Bip32ECKeyPair
import org.web3j.crypto.Credentials
import org.web3j.crypto.MnemonicUtils
import org.web3j.crypto.RawTransaction
import org.web3j.crypto.Sign
import org.web3j.crypto.TransactionEncoder
import org.web3j.utils.Numeric
import java.math.BigInteger
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

internal object EvmWalletEngine {
    data class Network(
        val chainId: Long,
        val name: String,
        val rpcUrl: String,
        val currency: String,
        val explorerUrl: String = ""
    ) {
        val chainIdHex: String get() = "0x" + chainId.toString(16)
    }

    val networks = listOf(
        Network(202555L, "Kasplex Mainnet", "https://evmrpc.kasplex.org", "KAS", "https://explorer.kasplex.org"),
        Network(38833L, "Igra Mainnet", "https://rpc.igralabs.com:8545", "iKAS", "https://tidx.igralabs.com/explore"),
        Network(167012L, "Kasplex Testnet", "https://rpc.kasplextest.xyz", "KAS", "https://testnet.kasplex.org"),
        Network(38836L, "Igra Galleon Testnet", "https://galleon-testnet.igralabs.com:8545", "iKAS", "https://galleon.igralabs.com")
    )

    const val ACCOUNT_PATH = "m/44'/60'/0'/0/0"
    const val WALLET_NETWORK_PREFS = "evm_wallet_network"
    const val WALLET_NETWORK_KEY = "selected_chain_id"

    private val requestIds = AtomicLong(1)
    private val rpcClient = okhttp3.OkHttpClient.Builder()
        .callTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    private var isSignerNativeLoaded = false

    init {
        isSignerNativeLoaded = com.example.network.NativeWalletSignerLibrary.isLoaded
    }

    @JvmStatic
    private external fun nativeDeriveEvmAddress(
        mnemonicBytes: ByteArray,
        passphraseBytes: ByteArray
    ): String

    @JvmStatic
    private external fun nativeOpenEvmSigningSession(
        mnemonicBytes: ByteArray,
        passphraseBytes: ByteArray,
        expectedAddress: String?
    ): String

    @JvmStatic
    private external fun nativeEvmSignPrefixedMessage(
        handle: Long,
        messageBytes: ByteArray
    ): ByteArray

    @JvmStatic
    private external fun nativeEvmSignRawHash(
        handle: Long,
        hash32: ByteArray
    ): ByteArray

    @JvmStatic
    private external fun nativeCloseEvmSigningSession(
        handle: Long
    ): Boolean

    internal fun isNativeSignerLoaded(): Boolean = isSignerNativeLoaded

    fun network(chainId: Long): Network = networks.firstOrNull { it.chainId == chainId }
        ?: throw IllegalArgumentException("Unsupported EVM chain ID")

    fun networkFromHex(value: String): Network {
        val id = try { BigInteger(value.removePrefix("0x").removePrefix("0X"), 16).toLong() }
        catch (_: Exception) { throw IllegalArgumentException("Invalid EVM chain ID") }
        return network(id)
    }

    /**
     * Opaque EVM signing capability boundary. Callers cannot extract ECKeyPair/Credentials or reuse
     * the signer once [withEphemeralEvmSigner] exits.
     */
    internal interface EvmSigner {
        val address: String
        fun signPrefixedMessage(message: ByteArray): String
        fun signTypedData(typedDataJson: String): String
        fun signRawHash(hash32: ByteArray): String
        fun signTransaction(rawTx: RawTransaction, chainId: Long): ByteArray
    }

    private fun deriveEvmKeyPair(
        mnemonic: String,
        passphrase: String
    ): Bip32ECKeyPair {
        val seed = CryptoUtils.mnemonicToSeed(mnemonic, passphrase)
        return try {
            val master = Bip32ECKeyPair.generateKeyPair(seed)
            val path = intArrayOf(
                44 or Int.MIN_VALUE,
                60 or Int.MIN_VALUE,
                Int.MIN_VALUE,
                0,
                0
            )
            Bip32ECKeyPair.deriveKeyPair(master, path)
        } finally {
            java.util.Arrays.fill(seed, 0.toByte())
        }
    }

    fun <T> withEphemeralEvmSigner(
        seedPhrase: String,
        passphrase: String = "",
        account: com.example.data.AccountEntity? = null,
        expectedAddress: String? = null,
        block: (EvmSigner) -> T
    ): T {
        if (!isSignerNativeLoaded && com.example.network.NativeWalletSignerLibrary.isProductionNativeSignerRequired()) {
            com.example.network.NativeWalletSignerLibrary.requireLoaded("EVM wallet signing")
        }
        val mnemonic = (if (account != null) {
            CryptoUtils.getDecryptedSeedForSigning(account)
        } else {
            CryptoUtils.getDecryptedSeedForSigning(seedPhrase)
        }).trim().replace("\\s+".toRegex(), " ").lowercase(Locale.ROOT)
        require(mnemonic.isNotBlank()) { "Wallet recovery phrase is unavailable" }
        require(passphrase.length <= 256) { "BIP-39 passphrase is too long" }

        if (isSignerNativeLoaded) {
            val mBytes = mnemonic.toByteArray(Charsets.UTF_8)
            val pBytes = passphrase.toByteArray(Charsets.UTF_8)
            var sessionHandle: Long? = null
            var closed = false
            try {
                val res = nativeOpenEvmSigningSession(mBytes, pBytes, expectedAddress)
                if (res.startsWith("OK:")) {
                    val parts = res.substring(3).split("|")
                    if (parts.size >= 2) {
                        val handle = parts[0].toLong()
                        sessionHandle = handle
                        val derivedAddress = parts[1].lowercase(Locale.ROOT)

                        val signer = object : EvmSigner {
                            override val address: String = derivedAddress

                            override fun signPrefixedMessage(message: ByteArray): String {
                                check(!closed) { "Ephemeral EVM signing session has already been closed" }
                                val rawSig = nativeEvmSignPrefixedMessage(handle, message)
                                return try {
                                    format65ByteSignature(rawSig)
                                } finally {
                                    rawSig.fill(0)
                                }
                            }

                            override fun signTypedData(typedDataJson: String): String {
                                check(!closed) { "Ephemeral EVM signing session has already been closed" }
                                val hash32 = org.web3j.crypto.StructuredDataEncoder(typedDataJson).hashStructuredData()
                                return try {
                                    signRawHash(hash32)
                                } finally {
                                    hash32.fill(0)
                                }
                            }

                            override fun signRawHash(hash32: ByteArray): String {
                                check(!closed) { "Ephemeral EVM signing session has already been closed" }
                                require(hash32.size == 32) { "Hash to sign must be exactly 32 bytes" }
                                val rawSig = nativeEvmSignRawHash(handle, hash32)
                                return try {
                                    format65ByteSignature(rawSig)
                                } finally {
                                    rawSig.fill(0)
                                }
                            }

                            override fun signTransaction(rawTx: RawTransaction, chainId: Long): ByteArray {
                                check(!closed) { "Ephemeral EVM signing session has already been closed" }
                                val isLegacy = rawTx.type.isLegacy
                                val txBytesWithoutSig = when {
                                    rawTx.type.isEip4844 -> TransactionEncoder.encode4844(rawTx)
                                    isLegacy -> TransactionEncoder.encode(rawTx, chainId)
                                    else -> TransactionEncoder.encode(rawTx)
                                }
                                val txHash = try {
                                    org.web3j.crypto.Hash.sha3(txBytesWithoutSig)
                                } finally {
                                    txBytesWithoutSig.fill(0)
                                }
                                val rawSig = try {
                                    nativeEvmSignRawHash(handle, txHash)
                                } finally {
                                    txHash.fill(0)
                                }
                                return try {
                                    require(rawSig.size == 65) { "EVM signature must be 65 bytes (r, s, v)" }
                                    val r = rawSig.copyOfRange(0, 32)
                                    val s = rawSig.copyOfRange(32, 64)
                                    val baseSig = Sign.SignatureData(rawSig[64], r, s)
                                    val finalSig = if (isLegacy) {
                                        TransactionEncoder.createEip155SignatureData(baseSig, chainId)
                                    } else {
                                        baseSig
                                    }
                                    try {
                                        TransactionEncoder.encode(rawTx, finalSig)
                                    } finally {
                                        r.fill(0)
                                        s.fill(0)
                                    }
                                } finally {
                                    rawSig.fill(0)
                                }
                            }
                        }
                        return block(signer)
                    }
                    throw IllegalStateException("Malformed native EVM signing session response")
                } else if (res.startsWith("ERR:")) {
                    val errMsg = res.removePrefix("ERR:")
                    if (errMsg.contains("does not match the active wallet")) {
                        throw IllegalArgumentException(errMsg)
                    }
                    throw IllegalStateException(errMsg)
                } else {
                    throw IllegalStateException("Unexpected native EVM signing session response")
                }
            } finally {
                closed = true
                mBytes.fill(0)
                pBytes.fill(0)
                sessionHandle?.let {
                    nativeCloseEvmSigningSession(it)
                }
            }
        }

        check(!com.example.network.NativeWalletSignerLibrary.isProductionNativeSignerRequired()) {
            "Production Kotlin EVM signing fallback is disabled"
        }
        var credentials: Credentials? = Credentials.create(deriveEvmKeyPair(mnemonic, passphrase))
        var closed = false
        return try {
            val activeCredentials = credentials!!
            val derivedAddress = activeCredentials.address.lowercase(Locale.ROOT)
            if (!expectedAddress.isNullOrBlank()) {
                require(derivedAddress.equals(expectedAddress.trim(), ignoreCase = true)) {
                    "Derived EVM signing address does not match the active wallet"
                }
            }
            val signer = object : EvmSigner {
                override val address: String = derivedAddress

                override fun signPrefixedMessage(message: ByteArray): String {
                    check(!closed) { "Ephemeral EVM signing session has already been closed" }
                    val signed = Sign.signPrefixedMessage(message, activeCredentials.ecKeyPair)
                    return encodeSignatureHex(signed)
                }

                override fun signTypedData(typedDataJson: String): String {
                    check(!closed) { "Ephemeral EVM signing session has already been closed" }
                    val signed = Sign.signTypedData(typedDataJson, activeCredentials.ecKeyPair)
                    return encodeSignatureHex(signed)
                }

                override fun signRawHash(hash32: ByteArray): String {
                    check(!closed) { "Ephemeral EVM signing session has already been closed" }
                    require(hash32.size == 32) { "Hash to sign must be exactly 32 bytes" }
                    val signed = Sign.signMessage(hash32, activeCredentials.ecKeyPair, false)
                    return encodeSignatureHex(signed)
                }

                override fun signTransaction(rawTx: RawTransaction, chainId: Long): ByteArray {
                    check(!closed) { "Ephemeral EVM signing session has already been closed" }
                    return TransactionEncoder.signMessage(rawTx, chainId, activeCredentials)
                }
            }
            block(signer)
        } finally {
            closed = true
            credentials = null
        }
    }

    private fun format65ByteSignature(sig65: ByteArray): String {
        require(sig65.size == 65) { "EVM signature must be 65 bytes (r, s, v)" }
        val rHex = sig65.copyOfRange(0, 32).joinToString("") { "%02x".format(it) }
        val sHex = sig65.copyOfRange(32, 64).joinToString("") { "%02x".format(it) }
        val vHex = "%02x".format(sig65[64])
        return "0x$rHex$sHex$vHex"
    }

    private fun encodeSignatureHex(signature: Sign.SignatureData): String =
        "0x" + Numeric.toHexStringNoPrefixZeroPadded(BigInteger(1, signature.r), 64) +
            Numeric.toHexStringNoPrefixZeroPadded(BigInteger(1, signature.s), 64) +
            String.format(Locale.ROOT, "%02x", signature.v[0].toInt() and 0xff)

    fun credentials(seedPhrase: String, passphrase: String = ""): Credentials =
        credentialsForSigning(seedPhrase, passphrase)

    fun credentialsForSigning(
        seedPhrase: String,
        passphrase: String = "",
        account: com.example.data.AccountEntity? = null
    ): Credentials {
        val mnemonic = (if (account != null) {
            CryptoUtils.getDecryptedSeedForSigning(account)
        } else {
            CryptoUtils.getDecryptedSeedForSigning(seedPhrase)
        }).trim().replace("\\s+".toRegex(), " ").lowercase(Locale.ROOT)
        require(mnemonic.isNotBlank()) { "Wallet recovery phrase is unavailable" }
        require(passphrase.length <= 256) { "BIP-39 passphrase is too long" }
        return Credentials.create(deriveEvmKeyPair(mnemonic, passphrase))
    }

    fun isStandardMnemonic(seedPhrase: String): Boolean {
        val mnemonic = CryptoUtils.getDecryptedSeed(seedPhrase)
            .trim().replace("\\s+".toRegex(), " ").lowercase(Locale.ROOT)
        if (mnemonic.isBlank()) return false
        return try {
            MnemonicUtils.validateMnemonic(mnemonic)
        } catch (_: Throwable) {
            val words = mnemonic.split(" ")
            words.size in listOf(12, 15, 18, 21, 24)
        }
    }

    fun address(seedPhrase: String, passphrase: String = ""): String {
        if (!isSignerNativeLoaded && com.example.network.NativeWalletSignerLibrary.isProductionNativeSignerRequired()) {
            com.example.network.NativeWalletSignerLibrary.requireLoaded("EVM address derivation")
        }
        val mnemonic = CryptoUtils.getDecryptedSeed(seedPhrase)
            .trim().replace("\\s+".toRegex(), " ").lowercase(Locale.ROOT)
        require(mnemonic.isNotBlank()) { "Wallet recovery phrase is unavailable" }
        require(passphrase.length <= 256) { "BIP-39 passphrase is too long" }
        if (isSignerNativeLoaded) {
            val mBytes = mnemonic.toByteArray(Charsets.UTF_8)
            val pBytes = passphrase.toByteArray(Charsets.UTF_8)
            try {
                val res = nativeDeriveEvmAddress(mBytes, pBytes)
                if (res.startsWith("OK:")) {
                    return res.substring(3).lowercase(Locale.ROOT)
                }
                throw IllegalStateException(
                    res.removePrefix("ERR:").ifBlank { "Native EVM address derivation failed" }
                )
            } finally {
                mBytes.fill(0)
                pBytes.fill(0)
            }
        }
        check(!com.example.network.NativeWalletSignerLibrary.isProductionNativeSignerRequired()) {
            "Production Kotlin EVM address fallback is disabled"
        }
        val derived = deriveEvmKeyPair(mnemonic, passphrase)
        return "0x" + org.web3j.crypto.Keys.getAddress(derived.publicKey).lowercase(Locale.ROOT)
    }

    fun signPersonalMessage(seedPhrase: String, message: String, passphrase: String = "", account: com.example.data.AccountEntity? = null): String {
        require(message.length <= 8192) { "Message is too long" }
        return withEphemeralEvmSigner(seedPhrase, passphrase, account) { signer ->
            signer.signPrefixedMessage(message.toByteArray(Charsets.UTF_8))
        }
    }

    fun signPersonalMessageHex(seedPhrase: String, messageHex: String, passphrase: String = "", account: com.example.data.AccountEntity? = null): String {
        require(messageHex.matches(Regex("0x(?:[0-9a-fA-F]{2}){0,8192}"))) { "Invalid personal_sign message encoding" }
        val message = Numeric.hexStringToByteArray(messageHex)
        return withEphemeralEvmSigner(seedPhrase, passphrase, account) { signer ->
            signer.signPrefixedMessage(message)
        }
    }

    fun signTypedData(seedPhrase: String, typedDataJson: String, passphrase: String = "", account: com.example.data.AccountEntity? = null): String {
        require(typedDataJson.length in 1..32768) { "Typed-data request is empty or too large" }
        return withEphemeralEvmSigner(seedPhrase, passphrase, account) { signer ->
            signer.signTypedData(typedDataJson)
        }
    }

    fun signEthMessage(seedPhrase: String, messageHex: String, passphrase: String = "", account: com.example.data.AccountEntity? = null): String {
        require(messageHex.matches(Regex("0x(?:[0-9a-fA-F]{2}){1,8192}"))) { "Invalid eth_sign message encoding" }
        val message = Numeric.hexStringToByteArray(messageHex)
        val hash = org.web3j.crypto.Hash.sha3(message)
        return try {
            withEphemeralEvmSigner(seedPhrase, passphrase, account) { signer ->
                signer.signRawHash(hash)
            }
        } finally {
            hash.fill(0)
        }
    }

    fun signTransaction(seedPhrase: String, network: Network, tx: JSONObject, passphrase: String = "", account: com.example.data.AccountEntity? = null): String {
        val signingSeed = if (account != null) {
            CryptoUtils.getDecryptedSeedForSigning(account)
        } else {
            CryptoUtils.getDecryptedSeedForSigning(seedPhrase)
        }
        val derivedAddress = address(signingSeed, passphrase)
        val from = if (tx.has("from") && !tx.isNull("from")) tx.optString("from", "").lowercase(Locale.ROOT) else ""
        require(from.isBlank() || from == derivedAddress) {
            "Transaction sender does not match the active EVM account"
        }
        if (hasNonBlankField(tx, "chainId")) {
            val requestedId = parseQuantity(tx.optString("chainId")).toLong()
            require(requestedId == network.chainId) { "Transaction chain ID does not match the selected network" }
        }
        val to = tx.optString("to", "")
        require(to.matches(Regex("0x[0-9a-fA-F]{40}"))) { "Only standard EVM destination addresses are supported" }
        val nonce = quantity(tx, "nonce")
        val gasLimit = if (hasNonBlankField(tx, "gas")) quantity(tx, "gas") else quantity(tx, "gasLimit")
        val value = optionalQuantity(tx, "value")
        val rawData = when {
            tx.has("data") && !tx.isNull("data") -> tx.optString("data")
            tx.has("input") && !tx.isNull("input") -> tx.optString("input")
            else -> "0x"
        }
        val data = if (rawData.isEmpty()) "0x" else rawData
        require(data.matches(Regex("0x(?:[0-9a-fA-F]{2})*"))) { "Invalid transaction data" }
        require(gasLimit > BigInteger.ZERO) { "Transaction gas limit must be positive" }
        val hasEip1559Fees = hasNonBlankField(tx, "maxFeePerGas") || hasNonBlankField(tx, "maxPriorityFeePerGas")
        if (hasNonBlankField(tx, "type")) {
            val transactionType = optionalQuantity(tx, "type").toInt()
            require(
                if (hasEip1559Fees) transactionType == 2 else transactionType == 0
            ) { "Only legacy type-0 and EIP-1559 type-2 transactions are supported" }
        }
        val raw = if (hasEip1559Fees) {
            require(hasNonBlankField(tx, "maxFeePerGas") && hasNonBlankField(tx, "maxPriorityFeePerGas")) {
                "Both EIP-1559 fee fields are required"
            }
            val maxFee = quantity(tx, "maxFeePerGas")
            val priority = quantity(tx, "maxPriorityFeePerGas")
            require(maxFee >= priority && priority >= BigInteger.ZERO) { "Invalid EIP-1559 fee values" }
            require(!hasNonBlankField(tx, "type") || optionalQuantity(tx, "type").toInt() == 2) {
                "Only EIP-1559 type-2 transactions are supported"
            }
            RawTransaction.createTransaction(
                network.chainId, nonce, gasLimit, to, value, data, priority, maxFee
            )
        } else {
            require(hasNonBlankField(tx, "gasPrice")) { "Transaction must include gasPrice or EIP-1559 fee fields" }
            RawTransaction.createTransaction(nonce, quantity(tx, "gasPrice"), gasLimit, to, value, data)
        }
        val signed = withEphemeralEvmSigner(
            seedPhrase = signingSeed,
            passphrase = passphrase,
            account = account,
            expectedAddress = derivedAddress
        ) { signer ->
            signer.signTransaction(raw, network.chainId)
        }
        return Numeric.toHexString(signed)
    }

    fun sendEtherTransaction(
        seedPhrase: String,
        network: Network,
        toAddress: String,
        amountTokens: Double,
        passphrase: String = "",
        account: com.example.data.AccountEntity? = null
    ): String {
        val targetTo = toAddress.trim()
        require(targetTo.matches(Regex("0x[0-9a-fA-F]{40}"))) { "Invalid recipient EVM address" }
        require(amountTokens > 0) { "Amount must be greater than 0" }
        val signingSeed = if (account != null) {
            CryptoUtils.getDecryptedSeedForSigning(account)
        } else {
            CryptoUtils.getDecryptedSeedForSigning(seedPhrase)
        }
        val senderAddress = address(signingSeed, passphrase)

        // 1. Fetch current transaction count (nonce) before opening any signing scope
        val nonceResp = rpc(network, "eth_getTransactionCount", org.json.JSONArray().put(senderAddress).put("pending"))
        val nonceHex = nonceResp.optString("result", "0x0").removePrefix("0x")
        val nonce = if (nonceHex.isBlank()) BigInteger.ZERO else BigInteger(nonceHex, 16)

        // 2. Fetch network gas price
        val gasPrice = try {
            val gasResp = rpc(network, "eth_gasPrice", org.json.JSONArray())
            val gasHex = gasResp.optString("result", "0x4a817c800").removePrefix("0x")
            BigInteger(gasHex.ifBlank { "4a817c800" }, 16)
        } catch (_: Exception) {
            BigInteger.valueOf(20_000_000_000L) // 20 Gwei fallback
        }

        val gasLimit = BigInteger.valueOf(21_000L)
        val valueWei = java.math.BigDecimal(amountTokens.toString())
            .multiply(java.math.BigDecimal.TEN.pow(18))
            .toBigInteger()

        val rawTx = RawTransaction.createEtherTransaction(
            nonce,
            gasPrice,
            gasLimit,
            targetTo,
            valueWei
        )
        val signedMessage = withEphemeralEvmSigner(
            seedPhrase = signingSeed,
            passphrase = passphrase,
            account = account,
            expectedAddress = senderAddress
        ) { signer ->
            signer.signTransaction(rawTx, network.chainId)
        }
        val hexValue = Numeric.toHexString(signedMessage)

        // 3. Broadcast to network RPC
        val broadcastResp = rpc(network, "eth_sendRawTransaction", org.json.JSONArray().put(hexValue))
        val txHash = broadcastResp.optString("result", "")
        if (txHash.isBlank()) {
            throw IllegalStateException("Failed to broadcast transaction to ${network.name}")
        }
        return txHash
    }

    fun verifyNetwork(network: Network) {
        val actual = rpc(network, "eth_chainId", org.json.JSONArray()).optString("result")
        val actualId = try {
            BigInteger(actual.removePrefix("0x").removePrefix("0X"), 16).toLong()
        } catch (_: Exception) {
            throw IllegalStateException("${network.name} RPC returned an invalid chain ID")
        }
        require(actualId == network.chainId) {
            "${network.name} RPC chain ID mismatch: expected ${network.chainId}, received $actualId"
        }
    }

    fun rpc(network: Network, method: String, params: org.json.JSONArray): JSONObject {
        require(method.matches(Regex("eth_[A-Za-z0-9]+|net_version|web3_clientVersion"))) { "Unsupported JSON-RPC method" }
        val id = requestIds.getAndIncrement()
        val payload = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id)
            .put("method", method)
            .put("params", params)
        val request = okhttp3.Request.Builder()
            .url(network.rpcUrl)
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("Accept", "application/json")
            .build()
        rpcClient.newCall(request).execute().use { response ->
            require(response.isSuccessful) { "EVM RPC endpoint returned HTTP ${response.code}" }
            val body = response.body?.string().orEmpty()
            require(body.length <= 2 * 1024 * 1024) { "EVM RPC response is too large" }
            val result = JSONObject(body)
            if (result.has("error")) {
                val error = result.optJSONObject("error")
                throw IllegalStateException(error?.optString("message") ?: "EVM RPC request failed")
            }
            return JSONObject().put("result", result.opt("result") ?: JSONObject.NULL)
        }
    }

    private fun hasNonBlankField(tx: JSONObject, key: String): Boolean =
        tx.has(key) && !tx.isNull(key) && tx.optString(key).trim().isNotEmpty()

    private fun quantity(tx: JSONObject, key: String): BigInteger {
        require(hasNonBlankField(tx, key)) { "Missing transaction field: $key" }
        return parseQuantity(tx.optString(key).trim())
    }

    private fun optionalQuantity(tx: JSONObject, key: String, default: BigInteger = BigInteger.ZERO): BigInteger =
        if (hasNonBlankField(tx, key)) parseQuantity(tx.optString(key).trim()) else default

    private fun parseQuantity(value: String): BigInteger {
        val trimmed = value.trim()
        require(trimmed.matches(Regex("0x[0-9a-fA-F]+|[0-9]+"))) { "Invalid EVM quantity" }
        return if (trimmed.startsWith("0x", true)) BigInteger(trimmed.substring(2), 16) else BigInteger(trimmed)
    }

    private fun String.toRequestBody(mediaType: okhttp3.MediaType) =
        this.toRequestBody(contentType = mediaType)

}
