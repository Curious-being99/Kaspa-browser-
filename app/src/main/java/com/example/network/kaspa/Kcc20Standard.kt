package com.example.network.kaspa

import java.math.BigInteger

/**
 * Deployment-neutral KCC-20 primitives.
 *
 * This file deliberately contains no token ticker, covenant ID, template hash,
 * compiler identity, or deployment-specific program offsets. A deployment
 * descriptor must be obtained from and authenticated against that token's
 * published KCC-1/KCC-20 artifact and on-chain lineage before it is used.
 */
object Kcc20Standard {
    const val STATE_SIZE = 112
    const val AMOUNT_SIZE = 8
    const val OWNER_SIZE = 32
    const val GUARD_SIZE = 32
    const val EXTENSION_COMMITMENT_SIZE = 32
    const val MAX_TOTAL_AMOUNT = Long.MAX_VALUE

    val standardOwnerSchemes: Set<Int> = setOf(0x00, 0x01, 0x02, 0x03, 0x04)
    val standardBorrowSchemes: Set<Int> = setOf(0x00, 0x01, 0x02, 0x03)

    data class State(
        val amount: BigInteger,
        val owner: ByteArray,
        val ownerScheme: Int,
        val borrowScheme: Int,
        val borrowGuard: ByteArray,
        val extensionCommitment: ByteArray
    )

    /**
     * Values in this descriptor are deployment metadata, not constants.
     * Populate only after validating the artifact and matching its genesis
     * provenance/covenant ID against authenticated chain data.
     */
    data class Deployment(
        val covenantId: String,
        val templateHash: String,
        val transferEntrypoint: String,
        val delegatorEntrypoint: String,
        val maxTokenInputs: Int,
        val maxTokenOutputs: Int,
        val supportedOwnerSchemes: Set<Int>,
        val supportedBorrowSchemes: Set<Int>,
        val stateStart: Int,
        val stateLength: Int,
        val artifactDigest: String
    ) {
        fun validate(): Deployment {
            require(covenantId.matches(Regex("[0-9a-fA-F]{64}"))) { "Invalid covenant ID" }
            require(templateHash.matches(Regex("[0-9a-fA-F]{64}"))) { "Invalid template hash" }
            require(transferEntrypoint.isNotBlank() && delegatorEntrypoint.isNotBlank()) {
                "Missing transfer entrypoint metadata"
            }
            require(maxTokenInputs in 1..255 && maxTokenOutputs in 1..255) {
                "Invalid deployment transfer bounds"
            }
            require(supportedOwnerSchemes.isNotEmpty() &&
                supportedOwnerSchemes.all { it in standardOwnerSchemes }) {
                "Deployment declares an unsupported KCC-2 owner scheme"
            }
            require(supportedBorrowSchemes.containsAll(standardBorrowSchemes)) {
                "A conforming KCC-20 deployment must support all standard borrow schemes"
            }
            require(stateStart >= 0 && stateLength == STATE_SIZE) {
                "Unsupported KCC-20 state location or size"
            }
            require(artifactDigest.matches(Regex("[0-9a-fA-F]{64}"))) {
                "Missing authenticated artifact digest"
            }
            return this
        }
    }

    /** Decode the KCC-1 fixed-width KCC20State record (six canonical pushes). */
    fun decodeState(bytes: ByteArray): State {
        require(bytes.size == STATE_SIZE) { "KCC-20 state must be $STATE_SIZE bytes" }
        var offset = 0
        fun field(length: Int, name: String): ByteArray {
            require(offset < bytes.size && (bytes[offset++].toInt() and 0xff) == length) {
                "Invalid KCC-1 encoding for $name"
            }
            require(offset + length <= bytes.size) { "Truncated KCC-20 $name" }
            return bytes.copyOfRange(offset, offset + length).also { offset += length }
        }

        val amountBytes = field(AMOUNT_SIZE, "amount")
        val owner = field(OWNER_SIZE, "owner")
        val ownerScheme = field(1, "owner_scheme")[0].toInt() and 0xff
        val borrowScheme = field(1, "borrow_scheme")[0].toInt() and 0xff
        val guard = field(GUARD_SIZE, "borrow_guard")
        val extension = field(EXTENSION_COMMITMENT_SIZE, "extension_commitment")
        require(offset == bytes.size) { "Trailing bytes in KCC-20 state" }
        require((amountBytes[7].toInt() and 0x80) == 0) { "Negative KCC-20 amount" }
        val amount = BigInteger(1, amountBytes.reversedArray())
        require(amount <= BigInteger.valueOf(MAX_TOTAL_AMOUNT)) { "KCC-20 amount exceeds 2^63-1" }
        require(ownerScheme in standardOwnerSchemes) { "Reserved KCC-2 owner scheme" }
        require(borrowScheme in standardBorrowSchemes) { "Reserved KCC-20 borrow scheme" }
        return State(amount, owner, ownerScheme, borrowScheme, guard, extension)
    }

    fun encodeState(state: State): ByteArray {
        require(state.amount.signum() >= 0 &&
            state.amount <= BigInteger.valueOf(MAX_TOTAL_AMOUNT)) { "Invalid KCC-20 amount" }
        require(state.owner.size == OWNER_SIZE) { "Owner must be 32 bytes" }
        require(state.borrowGuard.size == GUARD_SIZE) { "Borrow guard must be 32 bytes" }
        require(state.extensionCommitment.size == EXTENSION_COMMITMENT_SIZE) {
            "Extension commitment must be 32 bytes"
        }
        require(state.ownerScheme in standardOwnerSchemes) { "Reserved KCC-2 owner scheme" }
        require(state.borrowScheme in standardBorrowSchemes) { "Reserved KCC-20 borrow scheme" }
        val amount = state.amount.toLong()
        val amountBytes = ByteArray(AMOUNT_SIZE) { i -> (amount ushr (8 * i)).toByte() }
        val fields = listOf(
            amountBytes, state.owner, byteArrayOf(state.ownerScheme.toByte()),
            byteArrayOf(state.borrowScheme.toByte()), state.borrowGuard,
            state.extensionCommitment
        )
        val result = ByteArray(STATE_SIZE)
        var offset = 0
        fields.forEach { value ->
            result[offset++] = value.size.toByte()
            value.copyInto(result, offset)
            offset += value.size
        }
        require(offset == STATE_SIZE)
        return result
    }

    /** Standard transfer conservation and shared-extension checks. */
    fun validateNormalTransfer(
        inputs: List<State>,
        outputs: List<State>,
        deployment: Deployment
    ) {
        deployment.validate()
        require(inputs.isNotEmpty() && inputs.size <= deployment.maxTokenInputs) {
            "Token input count exceeds deployment bounds"
        }
        require(outputs.isNotEmpty() && outputs.size <= deployment.maxTokenOutputs) {
            "Token output count exceeds deployment bounds"
        }
        require(inputs.all { it.ownerScheme in deployment.supportedOwnerSchemes } &&
            outputs.all { it.ownerScheme in deployment.supportedOwnerSchemes }) {
            "Owner scheme is not supported by this deployment"
        }
        val commitment = inputs.first().extensionCommitment
        require(inputs.all { it.extensionCommitment.contentEquals(commitment) } &&
            outputs.all { it.extensionCommitment.contentEquals(commitment) }) {
            "KCC-20 transfer cannot change extension_commitment"
        }
        val inputTotal = inputs.fold(BigInteger.ZERO) { total, state -> total + state.amount }
        val outputTotal = outputs.fold(BigInteger.ZERO) { total, state -> total + state.amount }
        require(inputTotal <= BigInteger.valueOf(MAX_TOTAL_AMOUNT) &&
            outputTotal <= inputTotal) { "KCC-20 amount is invalid or not conserved" }
    }
}
