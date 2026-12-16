package com.example.dapp

import com.example.network.CryptoUtils
import com.example.network.NativeWalletSignerLibrary
import com.example.network.SigningAuthorizationManager
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.web3j.crypto.Bip32ECKeyPair
import org.web3j.crypto.Credentials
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
        isSignerNativeLoaded = NativeWalletSignerLibrary.isLoaded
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
    private external fun nativeComputeEvmTxReviewHash(
        chainId: Long,
        txJson: String,
        expectedFrom: String?
    ): ByteArray

    @JvmStatic
    private external fun nativeComputeEvmPersonalMessageReviewHash(
        messageBytes: ByteArray
    ): ByteArray

    @JvmStatic
    private external fun nativeComputeEvmTypedDataReviewHash(
        typedDataJson: String
    ): ByteArray

    @JvmStatic
    private external fun nativeComputeEvmEthMessageReviewHash(
        messageBytes: ByteArray
    ): ByteArray

    @JvmStatic
    private external fun nativeEvmSignTransactionAuthorized(
        handle: Long,
        ticket: String,
        networkId: String,
        chainId: Long,
        txJson: String
    ): ByteArray

    @JvmStatic
    private external fun nativeEvmSignPrefixedMessageAuthorized(
        handle: Long,
        ticket: String,
        networkId: String,
        messageBytes: ByteArray
    ): ByteArray

    @JvmStatic
    private external fun nativeEvmSignTypedDataAuthorized(
        handle: Long,
        ticket: String,
        networkId: String,
        typedDataJson: String
    ): ByteArray

    @JvmStatic
    private external fun nativeEvmSignEthMessageAuthorized(
        handle: Long,
        ticket: String,
        networkId: String,
        messageBytes: ByteArray
    ): ByteArray

    @JvmStatic
    private external fun nativeCloseEvmSigningSession(
        handle: Long
    ): Boolean

    internal fun isNativeSignerLoaded(): Boolean = isSignerNativeLoaded

    fun evmNetworkId(chainId: Long): String = "evm:$chainId"

    private fun validateExclusiveFeeFields(txJson: String) {
        val obj = runCatching { JSONObject(txJson) }.getOrNull() ?: return
        validateExclusiveFeeFields(obj)
    }

    private fun validateExclusiveFeeFields(tx: JSONObject) {
        val has1559 = hasNonBlankField(tx, "maxFeePerGas") || hasNonBlankField(tx, "maxPriorityFeePerGas")
        val hasGasPrice = hasNonBlankField(tx, "gasPrice")
        require(!(has1559 && hasGasPrice)) {
            "Cannot combine legacy gasPrice with EIP-1559 fee fields"
        }
    }

    fun computeTxReviewHash(chainId: Long, txJson: String, expectedFrom: String? = null): ByteArray {
        NativeWalletSignerLibrary.requireLoaded("EVM transaction review hash")
        validateExclusiveFeeFields(txJson)
        return nativeComputeEvmTxReviewHash(chainId, txJson, expectedFrom)
    }

    fun rawTransactionToCanonicalJson(
        rawTx: org.web3j.crypto.RawTransaction,
        chainId: Long,
        fromAddress: String
    ): String {
        val tx1559 = rawTx.transaction as? org.web3j.crypto.transaction.type.Transaction1559
        return org.json.JSONObject().apply {
            put("from", fromAddress)
            put("nonce", "0x" + rawTx.nonce.toString(16))
            if (tx1559 != null) {
                put("type", "0x2")
                put("maxFeePerGas", "0x" + tx1559.maxFeePerGas.toString(16))
                put("maxPriorityFeePerGas", "0x" + tx1559.maxPriorityFeePerGas.toString(16))
            } else {
                put("type", "0x0")
                put("gasPrice", "0x" + rawTx.gasPrice.toString(16))
            }
            put("gas", "0x" + rawTx.gasLimit.toString(16))
            put("to", rawTx.to)
            put("value", "0x" + rawTx.value.toString(16))
            put("data", rawTx.data ?: "0x")
            put("chainId", "0x" + chainId.toString(16))
        }.toString()
    }

    fun computeTxReviewHash(rawTx: org.web3j.crypto.RawTransaction, chainId: Long, fromAddress: String): ByteArray {
        return computeTxReviewHash(chainId, rawTransactionToCanonicalJson(rawTx, chainId, fromAddress), fromAddress)
    }

    fun computePersonalMessageReviewHash(messageBytes: ByteArray): ByteArray {
        NativeWalletSignerLibrary.requireLoaded("EVM personal_sign review hash")
        return nativeComputeEvmPersonalMessageReviewHash(messageBytes)
    }

    fun computeTypedDataReviewHash(typedDataJson: String): ByteArray {
        NativeWalletSignerLibrary.requireLoaded("EVM EIP-712 typed-data review hash")
        return nativeComputeEvmTypedDataReviewHash(typedDataJson)
    }

    fun computeEthMessageReviewHash(messageBytes: ByteArray): ByteArray {
        NativeWalletSignerLibrary.requireLoaded("EVM eth_sign review hash")
        return nativeComputeEvmEthMessageReviewHash(messageBytes)
    }

    fun network(chainId: Long): Network = networks.firstOrNull { it.chainId == chainId }
        ?: throw IllegalArgumentException("Unsupported EVM chain ID")

    fun networkFromHex(value: String): Network {
        val id = try {
            BigInteger(value.removePrefix("0x").removePrefix("0X"), 16).toLong()
        } catch (_: Exception) {
            throw IllegalArgumentException("Invalid EVM chain ID")
        }
        return network(id)
    }

    /**
     * Opaque EVM signing capability boundary. Callers cannot extract ECKeyPair/Credentials or reuse
     * the signer once [withEphemeralEvmSigner] / [withEphemeralEvmSignerBytes] exits.
     */
    internal interface EvmSigner {
        val address: String
        fun signPrefixedMessage(message: ByteArray): String
        fun signTypedData(typedDataJson: String): String
        fun signRawHash(hash32: ByteArray): String
        fun signTransaction(rawTx: RawTransaction, chainId: Long): ByteArray
        fun signPrefixedMessageAuthorized(ticket: String, networkId: String, message: ByteArray): String
        fun signTypedDataAuthorized(ticket: String, networkId: String, typedDataJson: String): String
        fun signEthMessageAuthorized(ticket: String, networkId: String, message: ByteArray): String
        fun signTransactionAuthorized(ticket: String, networkId: String, chainId: Long, txJson: String): ByteArray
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
        val pBytes = passphrase.toByteArray(Charsets.UTF_8)
        return try {
            withEphemeralEvmSignerBytes(
                seedPhrase = seedPhrase,
                passphraseBytes = pBytes,
                account = account,
                expectedAddress = expectedAddress,
                block = block
            )
        } finally {
            pBytes.fill(0)
        }
    }

    fun <T> withEphemeralEvmSignerBytes(
        seedPhrase: String = "",
        passphraseBytes: ByteArray = ByteArray(0),
        account: com.example.data.AccountEntity? = null,
        expectedAddress: String? = null,
        block: (EvmSigner) -> T
    ): T {
        if (!isSignerNativeLoaded && NativeWalletSignerLibrary.isProductionNativeSignerRequired()) {
            NativeWalletSignerLibrary.requireLoaded("EVM wallet signing")
        }
        require(passphraseBytes.size <= 256) { "BIP-39 passphrase is too long" }

        val seedScope: ((ByteArray) -> T) -> T = if (account != null) {
            { consumer -> CryptoUtils.withDecryptedSeedBytesForSigning(account, block = consumer) }
        } else {
            { consumer -> CryptoUtils.withDecryptedSeedBytesForSigning(seedPhrase, block = consumer) }
        }

        return seedScope { mBytes ->
            require(mBytes.isNotEmpty()) { "Wallet recovery phrase is unavailable" }
            if (isSignerNativeLoaded) {
                var sessionHandle: Long? = null
                var closed = false
                try {
                    val res = nativeOpenEvmSigningSession(mBytes, passphraseBytes, expectedAddress)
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
                                    throw SecurityException(
                                        "Un-ticketed personal_sign is disabled; use signPrefixedMessageAuthorized"
                                    )
                                }

                                override fun signTypedData(typedDataJson: String): String {
                                    check(!closed) { "Ephemeral EVM signing session has already been closed" }
                                    throw SecurityException(
                                        "Un-ticketed EIP-712 signing is disabled; use signTypedDataAuthorized"
                                    )
                                }

                                override fun signRawHash(hash32: ByteArray): String {
                                    check(!closed) { "Ephemeral EVM signing session has already been closed" }
                                    throw SecurityException(
                                        "Direct raw-hash signing is disabled; use ticket-authorized structured signing"
                                    )
                                }

                                override fun signTransaction(rawTx: RawTransaction, chainId: Long): ByteArray {
                                    check(!closed) { "Ephemeral EVM signing session has already been closed" }
                                    throw SecurityException(
                                        "Un-ticketed raw EVM transaction signing is disabled; use signTransactionAuthorized"
                                    )
                                }

                                override fun signPrefixedMessageAuthorized(
                                    ticket: String,
                                    networkId: String,
                                    message: ByteArray
                                ): String {
                                    check(!closed) { "Ephemeral EVM signing session has already been closed" }
                                    val rawSig = nativeEvmSignPrefixedMessageAuthorized(handle, ticket, networkId, message)
                                    return try {
                                        format65ByteSignature(rawSig)
                                    } finally {
                                        rawSig.fill(0)
                                    }
                                }

                                override fun signTypedDataAuthorized(
                                    ticket: String,
                                    networkId: String,
                                    typedDataJson: String
                                ): String {
                                    check(!closed) { "Ephemeral EVM signing session has already been closed" }
                                    val rawSig = nativeEvmSignTypedDataAuthorized(handle, ticket, networkId, typedDataJson)
                                    return try {
                                        format65ByteSignature(rawSig)
                                    } finally {
                                        rawSig.fill(0)
                                    }
                                }

                                override fun signEthMessageAuthorized(
                                    ticket: String,
                                    networkId: String,
                                    message: ByteArray
                                ): String {
                                    check(!closed) { "Ephemeral EVM signing session has already been closed" }
                                    val rawSig = nativeEvmSignEthMessageAuthorized(handle, ticket, networkId, message)
                                    return try {
                                        format65ByteSignature(rawSig)
                                    } finally {
                                        rawSig.fill(0)
                                    }
                                }

                                override fun signTransactionAuthorized(
                                    ticket: String,
                                    networkId: String,
                                    chainId: Long,
                                    txJson: String
                                ): ByteArray {
                                    check(!closed) { "Ephemeral EVM signing session has already been closed" }
                                    validateExclusiveFeeFields(txJson)
                                    return nativeEvmSignTransactionAuthorized(handle, ticket, networkId, chainId, txJson)
                                }
                            }
                            return@seedScope block(signer)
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
                    sessionHandle?.let {
                        nativeCloseEvmSigningSession(it)
                    }
                }
            }

            check(!NativeWalletSignerLibrary.isProductionNativeSignerRequired()) {
                "Production Kotlin EVM signing fallback is disabled"
            }
            val mnemonic = String(mBytes, Charsets.UTF_8)
            val passphrase = if (passphraseBytes.isEmpty()) "" else String(passphraseBytes, Charsets.UTF_8)
            var credentials: Credentials? = Credentials.create(deriveEvmKeyPair(mnemonic, passphrase))
            var closed = false
            try {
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
                        throw SecurityException("Native Rust signer required for authorized signing")
                    }

                    override fun signTypedData(typedDataJson: String): String {
                        check(!closed) { "Ephemeral EVM signing session has already been closed" }
                        throw SecurityException("Native Rust signer required for authorized signing")
                    }

                    override fun signRawHash(hash32: ByteArray): String {
                        check(!closed) { "Ephemeral EVM signing session has already been closed" }
                        throw SecurityException("Direct raw-hash signing is disabled")
                    }

                    override fun signTransaction(rawTx: RawTransaction, chainId: Long): ByteArray {
                        check(!closed) { "Ephemeral EVM signing session has already been closed" }
                        throw SecurityException("Native Rust signer required for authorized signing")
                    }

                    override fun signPrefixedMessageAuthorized(ticket: String, networkId: String, message: ByteArray): String =
                        throw SecurityException("Native Rust signer unavailable")

                    override fun signTypedDataAuthorized(ticket: String, networkId: String, typedDataJson: String): String =
                        throw SecurityException("Native Rust signer unavailable")

                    override fun signEthMessageAuthorized(ticket: String, networkId: String, message: ByteArray): String =
                        throw SecurityException("Native Rust signer unavailable")

                    override fun signTransactionAuthorized(ticket: String, networkId: String, chainId: Long, txJson: String): ByteArray =
                        throw SecurityException("Native Rust signer unavailable")
                }
                block(signer)
            } finally {
                closed = true
                credentials = null
            }
        }
    }

    private fun format65ByteSignature(sig65: ByteArray): String {
        require(sig65.size == 65) { "EVM signature must be 65 bytes (r, s, v)" }
        val rHex = sig65.copyOfRange(0, 32).joinToString("") { "%02x".format(it) }
        val sHex = sig65.copyOfRange(32, 64).joinToString("") { "%02x".format(it) }
        val vHex = "%02x".format(sig65[64])
        return "0x$rHex$sHex$vHex"
    }

    fun credentials(seedPhrase: String, passphrase: String = ""): Credentials =
        throw SecurityException("Direct Credentials/ECKeyPair extraction is disabled; use ticket-authorized native EVM signer")

    fun credentialsForSigning(
        seedPhrase: String,
        passphrase: String = "",
        account: com.example.data.AccountEntity? = null
    ): Credentials = throw SecurityException(
        "Direct Credentials/ECKeyPair extraction is disabled; use ticket-authorized native EVM signer"
    )

    fun isStandardMnemonic(seedPhrase: String): Boolean {
        return CryptoUtils.withDecryptedSeedBytes(seedPhrase) { bytes ->
            if (bytes.isEmpty()) return@withDecryptedSeedBytes false
            val words = String(bytes, Charsets.UTF_8).split(" ")
            words.size in listOf(12, 15, 18, 21, 24)
        }
    }

    fun address(seedPhrase: String, passphrase: String = ""): String {
        val pBytes = passphrase.toByteArray(Charsets.UTF_8)
        return try {
            addressBytes(seedPhrase, pBytes)
        } finally {
            pBytes.fill(0)
        }
    }

    fun address(seedPhrase: String, passphraseBytes: ByteArray): String =
        addressBytes(seedPhrase, passphraseBytes)

    fun addressBytes(seedPhrase: String, passphraseBytes: ByteArray = ByteArray(0)): String {
        if (!isSignerNativeLoaded && NativeWalletSignerLibrary.isProductionNativeSignerRequired()) {
            NativeWalletSignerLibrary.requireLoaded("EVM address derivation")
        }
        require(passphraseBytes.size <= 256) { "BIP-39 passphrase is too long" }
        return CryptoUtils.withDecryptedSeedBytes(seedPhrase) { mBytes ->
            require(mBytes.isNotEmpty()) { "Wallet recovery phrase is unavailable" }
            if (isSignerNativeLoaded) {
                val res = nativeDeriveEvmAddress(mBytes, passphraseBytes)
                if (res.startsWith("OK:")) {
                    return@withDecryptedSeedBytes res.substring(3).lowercase(Locale.ROOT)
                }
                throw IllegalStateException(
                    res.removePrefix("ERR:").ifBlank { "Native EVM address derivation failed" }
                )
            }
            check(!NativeWalletSignerLibrary.isProductionNativeSignerRequired()) {
                "Production Kotlin EVM address fallback is disabled"
            }
            val mnemonic = String(mBytes, Charsets.UTF_8)
            val passStr = if (passphraseBytes.isEmpty()) "" else String(passphraseBytes, Charsets.UTF_8)
            val derived = deriveEvmKeyPair(mnemonic, passStr)
            "0x" + org.web3j.crypto.Keys.getAddress(derived.publicKey).lowercase(Locale.ROOT)
        }
    }

    fun signPersonalMessage(
        seedPhrase: String,
        message: String,
        passphrase: String = "",
        account: com.example.data.AccountEntity? = null
    ): String {
        throw SecurityException("Fresh biometric/password authorization receipt is required for EVM personal_sign")
    }

    fun signPersonalMessage(
        authReceipt: SigningAuthorizationManager.FreshAuthReceipt,
        seedPhrase: String,
        message: String,
        networkId: String,
        passphraseBytes: ByteArray = ByteArray(0),
        account: com.example.data.AccountEntity? = null
    ): String {
        require(message.length <= 8192) { "Message is too long" }
        val msgBytes = message.toByteArray(Charsets.UTF_8)
        return try {
            val reviewHash = computePersonalMessageReviewHash(msgBytes)
            withEphemeralEvmSignerBytes(seedPhrase, passphraseBytes, account) { signer ->
                SigningAuthorizationManager.withTicket(
                    receipt = authReceipt,
                    opType = SigningAuthorizationManager.OperationType.EVM_PERSONAL_MSG,
                    walletIdentity = signer.address,
                    networkId = networkId,
                    reviewHash = reviewHash
                ) { ticket ->
                    signer.signPrefixedMessageAuthorized(ticket, networkId, msgBytes)
                }
            }
        } finally {
            msgBytes.fill(0)
        }
    }

    fun signPersonalMessageHex(
        authReceipt: SigningAuthorizationManager.FreshAuthReceipt,
        seedPhrase: String,
        messageHex: String,
        networkId: String,
        passphraseBytes: ByteArray = ByteArray(0),
        account: com.example.data.AccountEntity? = null
    ): String {
        require(messageHex.matches(Regex("0x(?:[0-9a-fA-F]{2}){0,8192}"))) { "Invalid personal_sign message encoding" }
        val message = Numeric.hexStringToByteArray(messageHex)
        return try {
            val reviewHash = computePersonalMessageReviewHash(message)
            withEphemeralEvmSignerBytes(seedPhrase, passphraseBytes, account) { signer ->
                SigningAuthorizationManager.withTicket(
                    receipt = authReceipt,
                    opType = SigningAuthorizationManager.OperationType.EVM_PERSONAL_MSG,
                    walletIdentity = signer.address,
                    networkId = networkId,
                    reviewHash = reviewHash
                ) { ticket ->
                    signer.signPrefixedMessageAuthorized(ticket, networkId, message)
                }
            }
        } finally {
            message.fill(0)
        }
    }

    fun signTypedData(
        authReceipt: SigningAuthorizationManager.FreshAuthReceipt,
        seedPhrase: String,
        typedDataJson: String,
        networkId: String,
        passphraseBytes: ByteArray = ByteArray(0),
        account: com.example.data.AccountEntity? = null
    ): String {
        require(typedDataJson.length in 1..32768) { "Typed-data request is empty or too large" }
        val reviewHash = computeTypedDataReviewHash(typedDataJson)
        return withEphemeralEvmSignerBytes(seedPhrase, passphraseBytes, account) { signer ->
            SigningAuthorizationManager.withTicket(
                receipt = authReceipt,
                opType = SigningAuthorizationManager.OperationType.EVM_TYPED_DATA,
                walletIdentity = signer.address,
                networkId = networkId,
                reviewHash = reviewHash
            ) { ticket ->
                signer.signTypedDataAuthorized(ticket, networkId, typedDataJson)
            }
        }
    }

    fun signEthMessage(
        authReceipt: SigningAuthorizationManager.FreshAuthReceipt,
        seedPhrase: String,
        messageHex: String,
        networkId: String,
        passphraseBytes: ByteArray = ByteArray(0),
        account: com.example.data.AccountEntity? = null
    ): String {
        require(messageHex.matches(Regex("0x(?:[0-9a-fA-F]{2}){1,8192}"))) { "Invalid eth_sign message encoding" }
        val message = Numeric.hexStringToByteArray(messageHex)
        return try {
            val reviewHash = computeEthMessageReviewHash(message)
            withEphemeralEvmSignerBytes(seedPhrase, passphraseBytes, account) { signer ->
                SigningAuthorizationManager.withTicket(
                    receipt = authReceipt,
                    opType = SigningAuthorizationManager.OperationType.EVM_ETH_MSG,
                    walletIdentity = signer.address,
                    networkId = networkId,
                    reviewHash = reviewHash
                ) { ticket ->
                    signer.signEthMessageAuthorized(ticket, networkId, message)
                }
            }
        } finally {
            message.fill(0)
        }
    }

    fun signPersonalMessageHex(
        seedPhrase: String,
        messageHex: String,
        chainId: Long,
        authorization: SigningAuthorizationManager.AuthorizationTicket,
        passphrase: String = "",
        account: com.example.data.AccountEntity? = null
    ): String {
        val pBytes = passphrase.toByteArray(Charsets.UTF_8)
        return try {
            signPersonalMessageHex(seedPhrase, messageHex, chainId, authorization.token, pBytes, account)
        } finally {
            pBytes.fill(0)
        }
    }

    fun signPersonalMessageHex(
        seedPhrase: String,
        messageHex: String,
        chainId: Long,
        authorization: SigningAuthorizationManager.AuthorizationTicket,
        passphraseBytes: ByteArray,
        account: com.example.data.AccountEntity? = null
    ): String = signPersonalMessageHex(
        seedPhrase = seedPhrase,
        messageHex = messageHex,
        chainId = chainId,
        authorization = authorization.token,
        passphraseBytes = passphraseBytes,
        account = account
    )

    fun signPersonalMessageHex(
        seedPhrase: String,
        messageHex: String,
        chainId: Long,
        authorization: String,
        passphraseBytes: ByteArray = ByteArray(0),
        account: com.example.data.AccountEntity? = null
    ): String {
        require(messageHex.matches(Regex("0x(?:[0-9a-fA-F]{2}){0,8192}"))) { "Invalid personal_sign message encoding" }
        val message = Numeric.hexStringToByteArray(messageHex)
        val networkId = evmNetworkId(chainId)
        return try {
            withEphemeralEvmSignerBytes(seedPhrase, passphraseBytes, account) { signer ->
                signer.signPrefixedMessageAuthorized(authorization, networkId, message)
            }
        } finally {
            message.fill(0)
        }
    }

    fun signEthMessage(
        seedPhrase: String,
        messageHex: String,
        chainId: Long,
        authorization: SigningAuthorizationManager.AuthorizationTicket,
        passphrase: String = "",
        account: com.example.data.AccountEntity? = null
    ): String {
        val pBytes = passphrase.toByteArray(Charsets.UTF_8)
        return try {
            signEthMessage(seedPhrase, messageHex, chainId, authorization.token, pBytes, account)
        } finally {
            pBytes.fill(0)
        }
    }

    fun signEthMessage(
        seedPhrase: String,
        messageHex: String,
        chainId: Long,
        authorization: SigningAuthorizationManager.AuthorizationTicket,
        passphraseBytes: ByteArray,
        account: com.example.data.AccountEntity? = null
    ): String = signEthMessage(
        seedPhrase = seedPhrase,
        messageHex = messageHex,
        chainId = chainId,
        authorization = authorization.token,
        passphraseBytes = passphraseBytes,
        account = account
    )

    fun signEthMessage(
        seedPhrase: String,
        messageHex: String,
        chainId: Long,
        authorization: String,
        passphraseBytes: ByteArray = ByteArray(0),
        account: com.example.data.AccountEntity? = null
    ): String {
        require(messageHex.matches(Regex("0x(?:[0-9a-fA-F]{2}){1,8192}"))) { "Invalid eth_sign message encoding" }
        val message = Numeric.hexStringToByteArray(messageHex)
        val networkId = evmNetworkId(chainId)
        return try {
            withEphemeralEvmSignerBytes(seedPhrase, passphraseBytes, account) { signer ->
                signer.signEthMessageAuthorized(authorization, networkId, message)
            }
        } finally {
            message.fill(0)
        }
    }

    fun signTypedData(
        seedPhrase: String,
        typedDataJson: String,
        chainId: Long,
        authorization: SigningAuthorizationManager.AuthorizationTicket,
        passphrase: String = "",
        account: com.example.data.AccountEntity? = null
    ): String {
        val pBytes = passphrase.toByteArray(Charsets.UTF_8)
        return try {
            signTypedData(seedPhrase, typedDataJson, chainId, authorization.token, pBytes, account)
        } finally {
            pBytes.fill(0)
        }
    }

    fun signTypedData(
        seedPhrase: String,
        typedDataJson: String,
        chainId: Long,
        authorization: SigningAuthorizationManager.AuthorizationTicket,
        passphraseBytes: ByteArray,
        account: com.example.data.AccountEntity? = null
    ): String = signTypedData(
        seedPhrase = seedPhrase,
        typedDataJson = typedDataJson,
        chainId = chainId,
        authorization = authorization.token,
        passphraseBytes = passphraseBytes,
        account = account
    )

    fun signTypedData(
        seedPhrase: String,
        typedDataJson: String,
        chainId: Long,
        authorization: String,
        passphraseBytes: ByteArray = ByteArray(0),
        account: com.example.data.AccountEntity? = null
    ): String {
        require(typedDataJson.length in 1..32768) { "Typed-data request is empty or too large" }
        val networkId = evmNetworkId(chainId)
        return withEphemeralEvmSignerBytes(seedPhrase, passphraseBytes, account) { signer ->
            signer.signTypedDataAuthorized(authorization, networkId, typedDataJson)
        }
    }

    fun prepareEtherSendTransaction(
        senderAddress: String,
        network: Network,
        toAddress: String,
        amountTokens: Double
    ): org.web3j.crypto.RawTransaction {
        val targetTo = toAddress.trim()
        require(targetTo.matches(Regex("0x[0-9a-fA-F]{40}"))) { "Invalid recipient EVM address" }
        require(amountTokens > 0) { "Amount must be greater than 0" }

        val nonceResp = rpc(network, "eth_getTransactionCount", org.json.JSONArray().put(senderAddress).put("pending"))
        val nonceHex = nonceResp.optString("result", "0x0").removePrefix("0x")
        val nonce = if (nonceHex.isBlank()) BigInteger.ZERO else BigInteger(nonceHex, 16)

        val gasPrice = try {
            val gasResp = rpc(network, "eth_gasPrice", org.json.JSONArray())
            val gasHex = gasResp.optString("result", "0x4a817c800").removePrefix("0x")
            BigInteger(gasHex.ifBlank { "4a817c800" }, 16)
        } catch (_: Exception) {
            BigInteger.valueOf(20_000_000_000L)
        }

        val gasLimit = BigInteger.valueOf(21_000L)
        val valueWei = java.math.BigDecimal(amountTokens.toString())
            .multiply(java.math.BigDecimal.TEN.pow(18))
            .toBigInteger()

        return org.web3j.crypto.RawTransaction.createEtherTransaction(
            nonce,
            gasPrice,
            gasLimit,
            targetTo,
            valueWei
        )
    }

    fun prepareTransaction(
        senderAddress: String,
        network: Network,
        tx: JSONObject
    ): org.web3j.crypto.RawTransaction {
        val nonceResp = rpc(network, "eth_getTransactionCount", org.json.JSONArray().put(senderAddress).put("pending"))
        val nonceHex = nonceResp.optString("result", "0x0").removePrefix("0x")
        val nonce = if (tx.has("nonce") && !tx.isNull("nonce")) {
            val nStr = tx.optString("nonce")
            if (nStr.startsWith("0x", true)) BigInteger(nStr.substring(2), 16) else BigInteger(nStr)
        } else {
            if (nonceHex.isBlank()) BigInteger.ZERO else BigInteger(nonceHex, 16)
        }

        validateExclusiveFeeFields(tx)
        val has1559 = hasNonBlankField(tx, "maxFeePerGas") || hasNonBlankField(tx, "maxPriorityFeePerGas")
        val gasLimit = if (hasNonBlankField(tx, "gas")) {
            quantity(tx, "gas")
        } else if (hasNonBlankField(tx, "gasLimit")) {
            quantity(tx, "gasLimit")
        } else {
            BigInteger.valueOf(90_000L)
        }

        val to = tx.optString("to", "")
        val value = optionalQuantity(tx, "value", BigInteger.ZERO)
        val data = tx.optString("data", "0x").let {
            if (it.isBlank() || it == "null") "0x" else it
        }

        if (has1559) {
            val maxFeePerGas = quantity(tx, "maxFeePerGas")
            val maxPriorityFeePerGas = quantity(tx, "maxPriorityFeePerGas")
            require(maxFeePerGas >= maxPriorityFeePerGas) {
                "Invalid EIP-1559 fee values: maxFeePerGas < maxPriorityFeePerGas"
            }
            return org.web3j.crypto.RawTransaction.createTransaction(
                network.chainId,
                nonce,
                gasLimit,
                to,
                value,
                data,
                maxPriorityFeePerGas,
                maxFeePerGas
            )
        }

        val gasPrice = if (hasNonBlankField(tx, "gasPrice")) {
            quantity(tx, "gasPrice")
        } else {
            try {
                val gasResp = rpc(network, "eth_gasPrice", org.json.JSONArray())
                val gasHex = gasResp.optString("result", "0x4a817c800").removePrefix("0x")
                BigInteger(gasHex.ifBlank { "4a817c800" }, 16)
            } catch (_: Exception) {
                BigInteger.valueOf(20_000_000_000L)
            }
        }

        return org.web3j.crypto.RawTransaction.createTransaction(
            nonce,
            gasPrice,
            gasLimit,
            to,
            value,
            data
        )
    }

    fun signPreparedTransaction(
        seedPhrase: String,
        network: Network,
        rawTx: org.web3j.crypto.RawTransaction,
        expectedSenderAddress: String,
        authorization: SigningAuthorizationManager.AuthorizationTicket,
        passphraseBytes: ByteArray = ByteArray(0),
        account: com.example.data.AccountEntity? = null
    ): String {
        return signPreparedTransaction(
            seedPhrase = seedPhrase,
            network = network,
            rawTx = rawTx,
            expectedSenderAddress = expectedSenderAddress,
            authorization = authorization.token,
            passphraseBytes = passphraseBytes,
            account = account
        )
    }

    fun signPreparedTransaction(
        seedPhrase: String,
        network: Network,
        rawTx: org.web3j.crypto.RawTransaction,
        expectedSenderAddress: String,
        authorization: String,
        passphraseBytes: ByteArray = ByteArray(0),
        account: com.example.data.AccountEntity? = null
    ): String {
        val txJson = rawTransactionToCanonicalJson(rawTx, network.chainId, expectedSenderAddress)
        val networkId = evmNetworkId(network.chainId)
        val signedBytes = withEphemeralEvmSignerBytes(seedPhrase, passphraseBytes, account, expectedSenderAddress) { signer ->
            signer.signTransactionAuthorized(authorization, networkId, network.chainId, txJson)
        }
        return Numeric.toHexString(signedBytes)
    }

    fun broadcastRawTransaction(network: Network, rawHex: String): String {
        val hexValue = if (rawHex.startsWith("0x", ignoreCase = true)) rawHex else "0x$rawHex"
        val broadcastResp = rpc(network, "eth_sendRawTransaction", org.json.JSONArray().put(hexValue))
        val txHash = broadcastResp.optString("result", "")
        if (txHash.isBlank()) {
            val errObj = broadcastResp.optJSONObject("error")
            val msg = errObj?.optString("message") ?: "Failed to broadcast transaction to ${network.name}"
            throw IllegalStateException(msg)
        }
        return txHash
    }

    fun signTransaction(
        seedPhrase: String,
        network: Network,
        tx: JSONObject,
        passphrase: String = "",
        account: com.example.data.AccountEntity? = null
    ): String {
        throw SecurityException("Fresh biometric/password authorization receipt is required for EVM transaction signing")
    }

    fun signTransaction(
        authReceipt: SigningAuthorizationManager.FreshAuthReceipt,
        seedPhrase: String,
        network: Network,
        tx: JSONObject,
        passphraseBytes: ByteArray = ByteArray(0),
        account: com.example.data.AccountEntity? = null
    ): String {
        val activeSeed = account?.seedPhrase ?: seedPhrase
        val derivedAddress = addressBytes(activeSeed, passphraseBytes)
        val from = if (tx.has("from") && !tx.isNull("from")) tx.optString("from", "").lowercase(Locale.ROOT) else ""
        require(from.isBlank() || from == derivedAddress) {
            "Transaction sender does not match the active EVM account"
        }
        val txJson = tx.toString()
        val reviewHash = computeTxReviewHash(network.chainId, txJson, derivedAddress)
        val networkId = evmNetworkId(network.chainId)
        val signed = withEphemeralEvmSignerBytes(
            seedPhrase = activeSeed,
            passphraseBytes = passphraseBytes,
            account = account,
            expectedAddress = derivedAddress
        ) { signer ->
            SigningAuthorizationManager.withTicket(
                receipt = authReceipt,
                opType = SigningAuthorizationManager.OperationType.EVM_TX,
                walletIdentity = signer.address,
                networkId = networkId,
                reviewHash = reviewHash
            ) { ticket ->
                signer.signTransactionAuthorized(ticket, networkId, network.chainId, txJson)
            }
        }
        return Numeric.toHexString(signed)
    }

    fun sendEtherTransaction(
        authReceipt: SigningAuthorizationManager.FreshAuthReceipt,
        seedPhrase: String,
        network: Network,
        toAddress: String,
        amountTokens: Double,
        passphraseBytes: ByteArray = ByteArray(0),
        account: com.example.data.AccountEntity? = null
    ): String {
        val targetTo = toAddress.trim()
        require(targetTo.matches(Regex("0x[0-9a-fA-F]{40}"))) { "Invalid recipient EVM address" }
        require(amountTokens > 0) { "Amount must be greater than 0" }
        val activeSeed = account?.seedPhrase ?: seedPhrase
        val senderAddress = addressBytes(activeSeed, passphraseBytes)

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

        val txJsonObj = JSONObject()
            .put("from", senderAddress)
            .put("to", targetTo)
            .put("nonce", "0x" + nonce.toString(16))
            .put("gasPrice", "0x" + gasPrice.toString(16))
            .put("gas", "0x" + gasLimit.toString(16))
            .put("value", "0x" + valueWei.toString(16))
            .put("data", "0x")
            .put("chainId", network.chainIdHex)

        val hexValue = signTransaction(
            authReceipt = authReceipt,
            seedPhrase = activeSeed,
            network = network,
            tx = txJsonObj,
            passphraseBytes = passphraseBytes,
            account = account
        )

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
