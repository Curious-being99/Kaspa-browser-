package com.example.network.kaspa

import com.example.network.CryptoUtils

/**
 * Protocol-specific covenant spending boundary.
 *
 * An adapter must be implemented from that protocol's published specification and
 * consensus conformance fixtures. This registry deliberately has no generic witness
 * fallback: a covenant which has no registered adapter cannot be signed.
 */
data class CovenantSpendContext(
    val inputIndex: Int,
    val lockingScriptVersion: Int,
    val lockingScriptHex: String,
    val redeemScriptHex: String,
    /** Exact transaction JSON supplied to the signing request; adapters must not mutate it. */
    val transactionJson: String,
    /** Exact sign-input JSON supplied by the dApp. */
    val signInputJson: String,
    /** Authenticated previous-output metadata for this input. */
    val previousOutputJson: String
)

interface CovenantSpendAdapter {
    /** Stable protocol identifier, e.g. "kcc20". */
    val protocolId: String

    /** Immutable protocol/specification revision used by this implementation. */
    val specificationRevision: String

    /** IDs of checked-in consensus conformance fixtures exercised by this adapter. */
    val conformanceFixtureIds: Set<String>

    /** Match only authenticated, protocol-specific deployment/template artifacts. */
    fun matches(redeemScript: ByteArray): Boolean

    /** Build the complete consensus witness for this input, including protocol-required pushes. */
    fun buildUnlockingScript(context: CovenantSpendContext): ByteArray
}

class CovenantSpendAdapterRegistry(adapters: List<CovenantSpendAdapter>) {
    private val registered = adapters.toList()

    init {
        require(registered.map { it.protocolId }.distinct().size == registered.size) {
            "Duplicate covenant adapter protocolId"
        }
        registered.forEach { adapter ->
            require(adapter.protocolId.matches(Regex("[a-z0-9][a-z0-9._-]{1,63}"))) {
                "Invalid covenant adapter protocolId"
            }
            require(adapter.specificationRevision.isNotBlank()) {
                "Covenant adapter ${adapter.protocolId} has no specification revision"
            }
            require(adapter.conformanceFixtureIds.isNotEmpty() &&
                adapter.conformanceFixtureIds.all { it.isNotBlank() }) {
                "Covenant adapter ${adapter.protocolId} has no conformance fixtures"
            }
        }
    }

    /**
     * Authenticate this input's own redeem script against its own P2SH commitment,
     * then dispatch to exactly one protocol adapter. No script reuse or synthesis.
     */
    fun buildUnlockingScript(context: CovenantSpendContext): ByteArray {
        require(context.inputIndex >= 0) { "Invalid covenant input index" }
        require(context.lockingScriptVersion == 0) {
            "Covenant input ${context.inputIndex} has unsupported script version ${context.lockingScriptVersion}"
        }
        val locking = context.lockingScriptHex.replace(" ", "").lowercase()
        val committedHash = Regex("aa20([0-9a-f]{64})87").matchEntire(locking)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("Input ${context.inputIndex} is not a supported P2SH locking script")

        val redeemHex = context.redeemScriptHex
        require(redeemHex.matches(Regex("(?i)([0-9a-f]{2})+"))) {
            "P2SH input ${context.inputIndex} requires its own valid redeemScript"
        }
        val redeem = decodeHex(redeemHex)
        val actualHash = CryptoUtils.blake2b256(redeem)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        require(actualHash.equals(committedHash, ignoreCase = true)) {
            "P2SH redeemScript does not match input ${context.inputIndex} locking script"
        }

        val matches = registered.filter { adapter ->
            runCatching { adapter.matches(redeem.copyOf()) }.getOrDefault(false)
        }
        require(matches.size == 1) {
            when (matches.size) {
                0 -> "No verified covenant witness adapter is registered for input ${context.inputIndex}"
                else -> "Multiple covenant adapters match input ${context.inputIndex}; refusing ambiguous witness construction"
            }
        }
        val adapter = matches.single()
        // Do not impose a generic non-empty-witness rule here: witness shape and
        // whether an empty argument is valid are protocol-defined consensus rules.
        // The adapter must return the complete unlocking script for this input.
        return adapter.buildUnlockingScript(context.copy(redeemScriptHex = redeemHex.lowercase()))
    }

    private fun decodeHex(value: String): ByteArray =
        ByteArray(value.length / 2) { index ->
            value.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
}
