package com.example.network

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinates single-use, context-bound signing authorization tickets with the native Rust signer.
 *
 * Authentication produces a short-lived [FreshAuthReceipt] tied to explicit user confirmation
 * (hardware biometric/device credential or per-operation wallet password verification). Tickets
 * minted from a receipt are bound in Rust to the exact operation type, wallet public identity,
 * network identifier, and canonical review hash of the transaction or message being signed.
 */
object SigningAuthorizationManager {

    private const val RECEIPT_MAX_AGE_MS = 30_000L
    private val latestKaspaV1BudgetByReviewHex = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val boundKaspaV1BudgetByTicket = java.util.concurrent.ConcurrentHashMap<String, String>()

    const val OP_KASPA_TX = 1
    const val OP_KASPA_PERSONAL_MSG = 2
    const val OP_EVM_TX = 3
    const val OP_EVM_PERSONAL_MSG = 4
    const val OP_EVM_TYPED_DATA = 5
    const val OP_EVM_ETH_SIGN = 6
    const val OP_EVM_ETH_MSG = 6

    init {
        NativeWalletSignerLibrary
    }

    enum class OperationType(val code: Int) {
        KASPA_TX(1),
        KASPA_PERSONAL_MSG(2),
        EVM_TX(3),
        EVM_PERSONAL_MSG(4),
        EVM_TYPED_DATA(5),
        EVM_ETH_MSG(6)
    }

    enum class AuthMethod {
        BIOMETRIC_OR_DEVICE_CREDENTIAL,
        WALLET_PASSWORD
    }

    /**
     * Proof that the user freshly authenticated for a single signing operation.
     * Single-use and short-lived; unrelated to app-lock state (`isWalletLocked`).
     */
    class FreshAuthReceipt internal constructor(
        val method: AuthMethod,
        val issuedAtMs: Long = System.currentTimeMillis()
    ) {
        private val consumed = AtomicBoolean(false)

        fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
            nowMs - issuedAtMs > RECEIPT_MAX_AGE_MS

        fun consume(): Boolean {
            if (isExpired()) return false
            return consumed.compareAndSet(false, true)
        }
    }

    class AuthorizationTicket(
        val token: String
    ) {
        private val revoked = AtomicBoolean(false)

        fun revokeAndWipe() {
            if (revoked.compareAndSet(false, true)) {
                revoke(token)
            }
        }

        override fun toString(): String = token
    }

    data class KaspaTxReview(
        val reviewHash: ByteArray,
        val shortReviewFingerprint: String
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is KaspaTxReview) return false
            return reviewHash.contentEquals(other.reviewHash)
        }
        override fun hashCode(): Int = reviewHash.contentHashCode()
    }

    data class EvmTxReview(
        val reviewHash: ByteArray,
        val shortReviewFingerprint: String
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is EvmTxReview) return false
            return reviewHash.contentEquals(other.reviewHash)
        }
        override fun hashCode(): Int = reviewHash.contentHashCode()
    }

    fun canonicalKaspaNetworkId(prefix: String): String =
        if (prefix.trim().lowercase().startsWith("kaspatest")) "kaspatest" else "kaspa"

    fun canonicalEvmNetworkId(chainId: Long): String = "evm:$chainId"

    fun computeKaspaTxReview(
        tx: com.example.network.kaspa.KaspaTransactionEngine.KaspaTransaction,
        utxoEntries: List<com.example.network.kaspa.KaspaTransactionEngine.KaspaUtxoEntry>,
        signInputIndices: Set<Int> = tx.inputs.indices.toSet(),
        walletPubKey32: ByteArray = ByteArray(0),
        networkId: String = "kaspa",
        sigHashTypes: Map<Int, Int> = emptyMap(),
        redeemScripts: Map<Int, String> = emptyMap(),
        isDappSigning: Boolean = false
    ): KaspaTxReview {
        val hash = com.example.network.kaspa.KaspaTransactionEngine.computeReviewHash(
            tx = tx,
            utxoEntries = utxoEntries,
            inputIndices = signInputIndices.sorted(),
            redeemScripts = redeemScripts,
            isDappSigning = isDappSigning,
            sigHashTypes = sigHashTypes
        )
        val fp = hash.take(6).joinToString("") { "%02x".format(it) }
        return KaspaTxReview(reviewHash = hash, shortReviewFingerprint = fp)
    }

    fun computeKaspaMsgReview(
        messageBytes: ByteArray,
        walletPubKey32: ByteArray = ByteArray(0),
        networkId: String = "kaspa"
    ): ByteArray = CryptoUtils.computeKaspaPersonalMessageReviewHash(messageBytes)

    fun computeEvmTxReview(
        rawTx: org.web3j.crypto.RawTransaction,
        chainId: Long,
        fromAddress: String
    ): EvmTxReview {
        val hash = com.example.dapp.EvmWalletEngine.computeTxReviewHash(rawTx, chainId, fromAddress)
        val fp = hash.take(6).joinToString("") { "%02x".format(it) }
        return EvmTxReview(reviewHash = hash, shortReviewFingerprint = fp)
    }

    fun computeEvmMsgReview(
        opType: Int,
        messageBytes: ByteArray,
        chainId: Long,
        address: String
    ): ByteArray {
        return when (opType) {
            OP_EVM_ETH_SIGN, OP_EVM_ETH_MSG -> com.example.dapp.EvmWalletEngine.computeEthMessageReviewHash(messageBytes)
            else -> com.example.dapp.EvmWalletEngine.computePersonalMessageReviewHash(messageBytes)
        }
    }

    fun computeEvmTypedDataReview(
        typedDataBytes: ByteArray,
        chainId: Long,
        address: String
    ): EvmTxReview {
        val hash = com.example.dapp.EvmWalletEngine.computeTypedDataReviewHash(String(typedDataBytes, Charsets.UTF_8))
        val fp = hash.take(6).joinToString("") { "%02x".format(it) }
        return EvmTxReview(reviewHash = hash, shortReviewFingerprint = fp)
    }

    @JvmStatic
    external fun nativeAuthorizeSigningOperation(
        opType: Int,
        walletIdentity: String,
        networkId: String,
        reviewHash: ByteArray
    ): String

    @JvmStatic
    external fun nativeRevokeAuthorizationTicket(ticket: String): Boolean

    internal fun issueBiometricOrDeviceCredentialReceipt(): FreshAuthReceipt =
        FreshAuthReceipt(AuthMethod.BIOMETRIC_OR_DEVICE_CREDENTIAL)

    internal fun issueWalletPasswordReceipt(): FreshAuthReceipt =
        FreshAuthReceipt(AuthMethod.WALLET_PASSWORD)

    fun authorize(
        receipt: FreshAuthReceipt,
        opType: OperationType,
        walletIdentity: String,
        networkId: String,
        reviewHash: ByteArray
    ): String {
        NativeWalletSignerLibrary.requireLoaded("signing authorization")
        if (!receipt.consume()) {
            throw SecurityException("Fresh authentication receipt has expired or was already consumed.")
        }
        require(walletIdentity.isNotBlank()) { "Wallet identity is required for signing authorization" }
        require(networkId.isNotBlank()) { "Network ID is required for signing authorization" }
        require(reviewHash.size == 32) { "Review hash must be 32 bytes" }

        val raw = nativeAuthorizeSigningOperation(
            opType.code,
            walletIdentity,
            networkId,
            reviewHash
        )
        if (raw.startsWith("OK:")) {
            val token = raw.removePrefix("OK:")
            if (opType == OperationType.KASPA_TX) {
                val reviewHex = reviewHash.joinToString("") { "%02x".format(it) }
                latestKaspaV1BudgetByReviewHex[reviewHex]?.let { budgetDigest ->
                    if (boundKaspaV1BudgetByTicket.size > 256) {
                        boundKaspaV1BudgetByTicket.clear()
                    }
                    boundKaspaV1BudgetByTicket[token] = budgetDigest
                }
            }
            return token
        }
        val err = raw.removePrefix("ERR:").ifBlank { "Native signing authorization failed" }
        throw SecurityException(err)
    }

    internal fun recordKaspaV1BudgetBinding(reviewHash: ByteArray, budgetDigest: String) {
        if (reviewHash.size != 32 || budgetDigest.isBlank()) return
        if (latestKaspaV1BudgetByReviewHex.size > 256) {
            latestKaspaV1BudgetByReviewHex.clear()
        }
        val reviewHex = reviewHash.joinToString("") { "%02x".format(it) }
        latestKaspaV1BudgetByReviewHex[reviewHex] = budgetDigest
    }

    internal fun verifyAndConsumeKaspaV1BudgetBinding(ticket: String, actualBudgetDigest: String?) {
        val expected = boundKaspaV1BudgetByTicket.remove(ticket) ?: return
        if (expected != actualBudgetDigest) {
            revoke(ticket)
            throw SecurityException("Transaction v1 computeBudget changed after user approval (reviewHash mismatch)")
        }
    }

    fun authorize(
        receipt: FreshAuthReceipt,
        opType: Int,
        walletIdentity: String,
        networkId: String,
        reviewHash: ByteArray
    ): String {
        val operation = OperationType.values().firstOrNull { it.code == opType } ?: OperationType.KASPA_TX
        return authorize(receipt, operation, walletIdentity, networkId, reviewHash)
    }

    fun authenticateAndIssueTicket(
        context: android.content.Context,
        title: String,
        subtitle: String,
        opType: Int,
        walletIdentity: String,
        networkId: String,
        reviewHash: ByteArray,
        hasWalletPassword: Boolean,
        biometricsEnabled: Boolean,
        onRequirePasswordAuth: ((Boolean) -> Unit) -> Unit,
        onAuthorized: (AuthorizationTicket) -> Unit,
        onRejected: (String) -> Unit
    ) {
        fun issueFromReceipt(receipt: FreshAuthReceipt) {
            try {
                val operationType = when (opType) {
                    OP_KASPA_TX -> OperationType.KASPA_TX
                    OP_KASPA_PERSONAL_MSG -> OperationType.KASPA_PERSONAL_MSG
                    OP_EVM_TX -> OperationType.EVM_TX
                    OP_EVM_PERSONAL_MSG -> OperationType.EVM_PERSONAL_MSG
                    OP_EVM_TYPED_DATA -> OperationType.EVM_TYPED_DATA
                    OP_EVM_ETH_SIGN -> OperationType.EVM_ETH_MSG
                    else -> OperationType.KASPA_TX
                }
                val token = authorize(
                    receipt = receipt,
                    opType = operationType,
                    walletIdentity = walletIdentity,
                    networkId = networkId,
                    reviewHash = reviewHash
                )
                onAuthorized(AuthorizationTicket(token))
            } catch (e: Throwable) {
                onRejected(e.message ?: "Failed to authorize signing operation")
            }
        }

        val deviceLockAvailable = com.example.utils.BiometricAuthHelper.isDeviceLockAvailable(context)
        if (deviceLockAvailable && (biometricsEnabled || !hasWalletPassword)) {
            com.example.utils.BiometricAuthHelper.authenticateForSigning(
                context = context,
                title = title,
                subtitle = subtitle,
                onSuccess = { receipt ->
                    issueFromReceipt(receipt)
                },
                onError = { err ->
                    if (hasWalletPassword) {
                        onRequirePasswordAuth { ok ->
                            if (ok) {
                                issueFromReceipt(issueWalletPasswordReceipt())
                            } else {
                                onRejected("User cancelled password verification")
                            }
                        }
                    } else {
                        onRejected(err)
                    }
                }
            )
        } else if (hasWalletPassword) {
            onRequirePasswordAuth { ok ->
                if (ok) {
                    issueFromReceipt(issueWalletPasswordReceipt())
                } else {
                    onRejected("User cancelled password verification")
                }
            }
        } else {
            onRejected("Configure device lock (PIN/pattern/biometrics) or a wallet password to authorize signing.")
        }
    }

    fun revoke(ticket: String?): Boolean {
        if (ticket.isNullOrBlank()) return false
        boundKaspaV1BudgetByTicket.remove(ticket)
        if (!NativeWalletSignerLibrary.isLoaded) return false
        return runCatching { nativeRevokeAuthorizationTicket(ticket) }.getOrDefault(false)
    }

    inline fun <T> withTicket(
        receipt: FreshAuthReceipt,
        opType: OperationType,
        walletIdentity: String,
        networkId: String,
        reviewHash: ByteArray,
        block: (ticket: String) -> T
    ): T {
        val ticket = authorize(
            receipt = receipt,
            opType = opType,
            walletIdentity = walletIdentity,
            networkId = networkId,
            reviewHash = reviewHash
        )
        try {
            return block(ticket)
        } finally {
            revoke(ticket)
        }
    }
}
