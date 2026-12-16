package com.example

import com.example.dapp.DappPsktTransaction
import com.example.dapp.EvmPassphraseVault
import com.example.dapp.EvmWalletEngine
import com.example.network.CryptoUtils
import com.example.network.NativeWalletSignerLibrary
import com.example.network.SigningAuthorizationManager
import com.example.network.kaspa.KaspaTransactionEngine
import com.example.utils.BiometricAuthHelper
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.web3j.crypto.RawTransaction
import java.math.BigInteger
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdversarialSigningSecurityTest {

    private val walletAMnemonic = "legal winner thank year wave sausage worth useful legal winner thank yellow"
    private val walletBMnemonic = "letter advice cage absurd amount doctor acoustic avoid letter advice cage above"

    @Before
    fun ensureNativeSignerLoaded() {
        assumeTrue(
            "Native Rust signer library must be loaded: ${NativeWalletSignerLibrary.loadFailure}",
            NativeWalletSignerLibrary.isLoaded
        )
    }

    private fun kaspaTxJson(
        pubKeyHex: String,
        outputAmount: Long = 9_400_000L,
        outputScript: String = "20" + pubKeyHex + "ac",
        inputAmount: Long = 10_000_000L,
        payloadHex: String = "",
        version: Int = 0,
        computeBudget: Int = 0,
        prevTxId: String = "11".repeat(32)
    ): String {
        val userScript = "20" + pubKeyHex + "ac"
        val inputObj = JSONObject()
            .put("previousOutpoint", JSONObject().put("transactionId", prevTxId).put("index", 0))
            .put("signatureScript", "")
            .put("sequence", 0)
            .put("sigOpCount", if (version >= 1) 0 else 1)
            .put(
                "utxoEntry",
                JSONObject()
                    .put("amount", inputAmount.toString())
                    .put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript))
                    .put("blockDaaScore", "1")
                    .put("isCoinbase", false)
            )
        if (computeBudget > 0) {
            inputObj.put("computeBudget", computeBudget)
        }
        return JSONObject()
            .put("version", version)
            .put("inputs", JSONArray().put(inputObj))
            .put(
                "outputs",
                JSONArray().put(
                    JSONObject()
                        .put("amount", outputAmount.toString())
                        .put("scriptPublicKey", JSONObject().put("version", 0).put("script", outputScript))
                )
            )
            .put("lockTime", 0)
            .put("subnetworkId", KaspaTransactionEngine.DEFAULT_SUBNETWORK_ID)
            .put("gas", 0)
            .put("payload", payloadHex)
            .put("mass", 0)
            .toString()
    }

    private fun evmTxJson(
        from: String,
        to: String = "0x1111111111111111111111111111111111111111",
        valueHex: String = "0x1",
        nonceHex: String = "0x0",
        dataHex: String = "0x",
        gasHex: String = "0x5208",
        gasPriceHex: String = "0x3b9aca00"
    ): JSONObject = JSONObject()
        .put("from", from)
        .put("to", to)
        .put("nonce", nonceHex)
        .put("gas", gasHex)
        .put("gasPrice", gasPriceHex)
        .put("value", valueHex)
        .put("data", dataHex)

    // -------------------------------------------------------------------------
    // 1. Fresh biometric/device auth & Fail-Closed Ticket Issuance
    // -------------------------------------------------------------------------

    @Test
    fun receiptIsSingleUseAndExpiredReceiptIsRejected() {
        val id = CryptoUtils.deriveKaspaPublicIdentity(walletAMnemonic)
        val msg = "Single-use auth audit".toByteArray(Charsets.UTF_8)
        val reviewHash = SigningAuthorizationManager.computeKaspaMsgReview(msg)
        val receipt = SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt()

        val firstToken = SigningAuthorizationManager.authorize(
            receipt = receipt,
            opType = SigningAuthorizationManager.OperationType.KASPA_PERSONAL_MSG,
            walletIdentity = id.publicKeyHex,
            networkId = "kaspa",
            reviewHash = reviewHash
        )
        SigningAuthorizationManager.revoke(firstToken)

        assertThrows(SecurityException::class.java) {
            SigningAuthorizationManager.authorize(
                receipt = receipt,
                opType = SigningAuthorizationManager.OperationType.KASPA_PERSONAL_MSG,
                walletIdentity = id.publicKeyHex,
                networkId = "kaspa",
                reviewHash = reviewHash
            )
        }

        val expiredReceipt = SigningAuthorizationManager.FreshAuthReceipt(
            method = SigningAuthorizationManager.AuthMethod.BIOMETRIC_OR_DEVICE_CREDENTIAL,
            issuedAtMs = System.currentTimeMillis() - 180_000L
        )
        assertTrue(expiredReceipt.isExpired())
        assertThrows(SecurityException::class.java) {
            SigningAuthorizationManager.authorize(
                receipt = expiredReceipt,
                opType = SigningAuthorizationManager.OperationType.KASPA_PERSONAL_MSG,
                walletIdentity = id.publicKeyHex,
                networkId = "kaspa",
                reviewHash = reviewHash
            )
        }
    }

    @Test
    fun authenticateAndIssueTicketFailsClosedWithoutAuthAndNeverCachesAcrossOps() {
        val context = RuntimeEnvironment.getApplication()
        val bioService = context.getSystemService(android.hardware.biometrics.BiometricManager::class.java)
        val shadowBio = org.robolectric.shadow.api.Shadow.extract<org.robolectric.shadows.ShadowBiometricManager>(bioService)
        shadowBio.setCanAuthenticate(false)
        assertFalse(BiometricAuthHelper.isDeviceLockAvailable(context))

        val id = CryptoUtils.deriveKaspaPublicIdentity(walletAMnemonic)
        val msg = "Every signing op must re-auth".toByteArray(Charsets.UTF_8)
        val reviewHash = SigningAuthorizationManager.computeKaspaMsgReview(msg)

        // 1a. No device lock and no wallet password -> must reject even if biometricsEnabled=true
        var authorizedCalled = false
        var rejectedReason: String? = null
        SigningAuthorizationManager.authenticateAndIssueTicket(
            context = context,
            title = "Sign",
            subtitle = "Confirm",
            opType = SigningAuthorizationManager.OP_KASPA_PERSONAL_MSG,
            walletIdentity = id.publicKeyHex,
            networkId = "kaspa",
            reviewHash = reviewHash,
            hasWalletPassword = false,
            biometricsEnabled = true,
            onRequirePasswordAuth = { error("Should not prompt for password when none exists") },
            onAuthorized = {
                authorizedCalled = true
                it.revokeAndWipe()
            },
            onRejected = { rejectedReason = it }
        )
        assertFalse(authorizedCalled)
        assertNotNull(rejectedReason)

        // 1b. Even if BiometricManager reports available without an Activity context -> still fails closed
        shadowBio.setCanAuthenticate(true)
        assertTrue(BiometricAuthHelper.isDeviceLockAvailable(context))
        authorizedCalled = false
        rejectedReason = null
        SigningAuthorizationManager.authenticateAndIssueTicket(
            context = context,
            title = "Sign",
            subtitle = "Confirm",
            opType = SigningAuthorizationManager.OP_KASPA_PERSONAL_MSG,
            walletIdentity = id.publicKeyHex,
            networkId = "kaspa",
            reviewHash = reviewHash,
            hasWalletPassword = false,
            biometricsEnabled = true,
            onRequirePasswordAuth = { error("Should not prompt for password when none exists") },
            onAuthorized = {
                authorizedCalled = true
                it.revokeAndWipe()
            },
            onRejected = { rejectedReason = it }
        )
        assertFalse(authorizedCalled)
        assertNotNull(rejectedReason)

        // 2. Cancelled password verification -> must reject
        authorizedCalled = false
        rejectedReason = null
        SigningAuthorizationManager.authenticateAndIssueTicket(
            context = context,
            title = "Sign",
            subtitle = "Confirm",
            opType = SigningAuthorizationManager.OP_KASPA_PERSONAL_MSG,
            walletIdentity = id.publicKeyHex,
            networkId = "kaspa",
            reviewHash = reviewHash,
            hasWalletPassword = true,
            biometricsEnabled = false,
            onRequirePasswordAuth = { reply -> reply(false) },
            onAuthorized = {
                authorizedCalled = true
                it.revokeAndWipe()
            },
            onRejected = { rejectedReason = it }
        )
        assertFalse(authorizedCalled)
        assertNotNull(rejectedReason)

        // 3. Consecutive signing requests MUST invoke fresh auth twice (no cached unlock bypass)
        val promptCount = AtomicInteger(0)
        val issuedTickets = mutableListOf<SigningAuthorizationManager.AuthorizationTicket>()
        repeat(2) {
            SigningAuthorizationManager.authenticateAndIssueTicket(
                context = context,
                title = "Sign",
                subtitle = "Confirm",
                opType = SigningAuthorizationManager.OP_KASPA_PERSONAL_MSG,
                walletIdentity = id.publicKeyHex,
                networkId = "kaspa",
                reviewHash = reviewHash,
                hasWalletPassword = true,
                biometricsEnabled = false,
                onRequirePasswordAuth = { reply ->
                    promptCount.incrementAndGet()
                    reply(true)
                },
                onAuthorized = { issuedTickets.add(it) },
                onRejected = { error("Unexpected rejection: $it") }
            )
        }
        assertEquals(2, promptCount.get())
        assertEquals(2, issuedTickets.size)
        assertFalse(issuedTickets[0].token == issuedTickets[1].token)
        issuedTickets.forEach { it.revokeAndWipe() }
    }

    // -------------------------------------------------------------------------
    // 2. Short-Lived Zeroizable Buffers & Post-Close Session Destruction
    // -------------------------------------------------------------------------

    @Test
    fun passphraseVaultAndEphemeralSessionsZeroBuffersOnExit() {
        val context = RuntimeEnvironment.getApplication()
        val id = CryptoUtils.deriveKaspaPublicIdentity(walletAMnemonic)
        val testProvider = object : java.security.Provider("AndroidKeyStore", 1.0, "Unit test AndroidKeyStore") {
            init {
                put("KeyStore.AndroidKeyStore", SecurityFixesVerificationTest.TestAndroidKeyStoreSpi::class.java.name)
                put("KeyGenerator.AES", SecurityFixesVerificationTest.TestAndroidKeyGeneratorSpi::class.java.name)
            }
        }
        SecurityFixesVerificationTest.TestAndroidKeyStoreState.reset()
        java.security.Security.removeProvider("AndroidKeyStore")
        java.security.Security.insertProviderAt(testProvider, 1)
        try {
            EvmPassphraseVault.save(context, id.publicKeyHex, "secret-bip39-passphrase")

            var capturedBuffer: ByteArray? = null
            val len = EvmPassphraseVault.withDecryptedPassphraseBytes(context, id.publicKeyHex) { buf ->
                capturedBuffer = buf
                assertEquals("secret-bip39-passphrase", String(buf, Charsets.UTF_8))
                buf.size
            }
            assertEquals("secret-bip39-passphrase".length, len)
            assertTrue(requireNotNull(capturedBuffer).all { it == 0.toByte() })

            var capturedSeedBuffer: ByteArray? = null
            CryptoUtils.withDecryptedSeedBytesForSigning(walletAMnemonic) { sBuf ->
                capturedSeedBuffer = sBuf
                assertTrue(sBuf.isNotEmpty())
            }
            assertTrue(requireNotNull(capturedSeedBuffer).all { it == 0.toByte() })
        } finally {
            EvmPassphraseVault.delete(context, id.publicKeyHex)
            java.security.Security.removeProvider("AndroidKeyStore")
            SecurityFixesVerificationTest.TestAndroidKeyStoreState.reset()
        }

        // Closing Kaspa session wipes publicKeyBytes and forbids any further authorized signing
        val msg = "post-close check".toByteArray(Charsets.UTF_8)
        val msgHash = SigningAuthorizationManager.computeKaspaMsgReview(msg)
        var closedKaspa: CryptoUtils.KaspaSighashSigner? = null
        CryptoUtils.withEphemeralKaspaSigner(walletAMnemonic, expectedPublicKeyHex = id.publicKeyHex) { signer ->
            closedKaspa = signer
        }
        val kaspaSignerAfter = requireNotNull(closedKaspa)
        assertTrue(kaspaSignerAfter.publicKeyBytes.all { it == 0.toByte() })
        val freshKaspaTicket = SigningAuthorizationManager.authorize(
            SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
            SigningAuthorizationManager.OperationType.KASPA_PERSONAL_MSG,
            id.publicKeyHex,
            "kaspa",
            msgHash
        )
        try {
            assertThrows(IllegalStateException::class.java) {
                kaspaSignerAfter.signPersonalMessageAuthorized(freshKaspaTicket, "kaspa", msg)
            }
        } finally {
            SigningAuthorizationManager.revoke(freshKaspaTicket)
        }

        // Closing EVM session forbids further authorized signing
        val evmAddr = EvmWalletEngine.address(walletAMnemonic)
        val evmMsgHash = EvmWalletEngine.computePersonalMessageReviewHash(msg)
        var closedEvm: EvmWalletEngine.EvmSigner? = null
        EvmWalletEngine.withEphemeralEvmSigner(walletAMnemonic, expectedAddress = evmAddr) { signer ->
            closedEvm = signer
        }
        val evmSignerAfter = requireNotNull(closedEvm)
        val freshEvmTicket = SigningAuthorizationManager.authorize(
            SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
            SigningAuthorizationManager.OperationType.EVM_PERSONAL_MSG,
            evmAddr,
            EvmWalletEngine.evmNetworkId(202555L),
            evmMsgHash
        )
        try {
            assertThrows(IllegalStateException::class.java) {
                evmSignerAfter.signPrefixedMessageAuthorized(freshEvmTicket, EvmWalletEngine.evmNetworkId(202555L), msg)
            }
        } finally {
            SigningAuthorizationManager.revoke(freshEvmTicket)
        }
    }

    // -------------------------------------------------------------------------
    // 3. Replayed Approvals, Revoked Tickets, & Cross-Context Replay Attacks
    // -------------------------------------------------------------------------

    @Test
    fun replayedAndRevokedTicketsAreRejectedByRustSigner() {
        val idA = CryptoUtils.deriveKaspaPublicIdentity(walletAMnemonic)
        val msg = "Approve swap #1".toByteArray(Charsets.UTF_8)
        val reviewHash = SigningAuthorizationManager.computeKaspaMsgReview(msg)

        // Single-use ticket replay
        CryptoUtils.withEphemeralKaspaSigner(walletAMnemonic, expectedPublicKeyHex = idA.publicKeyHex) { signer ->
            val ticket = SigningAuthorizationManager.authorize(
                SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                SigningAuthorizationManager.OperationType.KASPA_PERSONAL_MSG,
                signer.publicKeyHex,
                "kaspa",
                reviewHash
            )
            val sig = signer.signPersonalMessageAuthorized(ticket, "kaspa", msg)
            assertEquals(128, sig.length)

            assertThrows(SecurityException::class.java) {
                signer.signPersonalMessageAuthorized(ticket, "kaspa", msg)
            }

            // Revoked ticket cannot be used
            val revokedTicket = SigningAuthorizationManager.AuthorizationTicket(
                SigningAuthorizationManager.authorize(
                    SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                    SigningAuthorizationManager.OperationType.KASPA_PERSONAL_MSG,
                    signer.publicKeyHex,
                    "kaspa",
                    reviewHash
                )
            )
            revokedTicket.revokeAndWipe()
            assertThrows(SecurityException::class.java) {
                signer.signPersonalMessageAuthorized(revokedTicket.token, "kaspa", msg)
            }

            // Forged ticket cannot be used
            assertThrows(SecurityException::class.java) {
                signer.signPersonalMessageAuthorized("forged-ticket-token", "kaspa", msg)
            }
        }
    }

    @Test
    fun crossWalletCrossNetworkAndCrossOperationTicketReplayAreRejectedAndBurnTicket() {
        val idA = CryptoUtils.deriveKaspaPublicIdentity(walletAMnemonic, prefix = "kaspa")
        val idB = CryptoUtils.deriveKaspaPublicIdentity(walletBMnemonic, prefix = "kaspa")
        val txJsonA = kaspaTxJson(idA.publicKeyHex)
        val preparedA = DappPsktTransaction.prepareForSigning(txJsonA, JSONArray().put(0), idA.publicKeyHex)
        val reviewHashA = requireNotNull(preparedA.reviewSummary).reviewHash

        // Cross-wallet replay (ticket for A used with signer B)
        val ticketForA = SigningAuthorizationManager.authorize(
            SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
            SigningAuthorizationManager.OperationType.KASPA_TX,
            idA.publicKeyHex,
            "kaspa",
            reviewHashA
        )
        CryptoUtils.withEphemeralKaspaSigner(walletBMnemonic, expectedPublicKeyHex = idB.publicKeyHex) { signerB ->
            val (canonTx, canonSi) = DappPsktTransaction.canonicalTxJsonAndSignInputs(preparedA, isDappSigning = true)
            assertThrows(SecurityException::class.java) {
                signerB.signTransactionAuthorized(ticketForA, "kaspa", canonTx, canonSi)
            }
        }
        // Ticket must have been burned by failed mismatch attempt (or revoked): retrying on A now fails
        CryptoUtils.withEphemeralKaspaSigner(walletAMnemonic, expectedPublicKeyHex = idA.publicKeyHex) { signerA ->
            val (canonTx, canonSi) = DappPsktTransaction.canonicalTxJsonAndSignInputs(preparedA, isDappSigning = true)
            assertThrows(SecurityException::class.java) {
                signerA.signTransactionAuthorized(ticketForA, "kaspa", canonTx, canonSi)
            }
        }

        // Cross-network replay: ticket for kaspa rejected on kaspatest
        val mainnetTicket = SigningAuthorizationManager.authorize(
            SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
            SigningAuthorizationManager.OperationType.KASPA_TX,
            idA.publicKeyHex,
            "kaspa",
            reviewHashA
        )
        CryptoUtils.withEphemeralKaspaSigner(walletAMnemonic, prefix = "kaspatest", expectedPublicKeyHex = idA.publicKeyHex) { signerTestnet ->
            val (canonTx, canonSi) = DappPsktTransaction.canonicalTxJsonAndSignInputs(preparedA, isDappSigning = false)
            assertThrows(SecurityException::class.java) {
                signerTestnet.signTransactionAuthorized(mainnetTicket, "kaspatest", canonTx, canonSi)
            }
        }

        // Cross-operation replay: personal_msg ticket cannot authorize EVM tx or eth_sign
        val evmAddr = EvmWalletEngine.address(walletAMnemonic)
        val payloadBytes = "cross-op".toByteArray(Charsets.UTF_8)
        val msgReview = EvmWalletEngine.computePersonalMessageReviewHash(payloadBytes)
        val personalTicket = SigningAuthorizationManager.authorize(
            SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
            SigningAuthorizationManager.OperationType.EVM_PERSONAL_MSG,
            evmAddr,
            EvmWalletEngine.evmNetworkId(202555L),
            msgReview
        )
        EvmWalletEngine.withEphemeralEvmSigner(walletAMnemonic, expectedAddress = evmAddr) { signer ->
            assertThrows(SecurityException::class.java) {
                signer.signEthMessageAuthorized(personalTicket, EvmWalletEngine.evmNetworkId(202555L), payloadBytes)
            }
            val txJson = evmTxJson(evmAddr).toString()
            assertThrows(SecurityException::class.java) {
                signer.signTransactionAuthorized(personalTicket, EvmWalletEngine.evmNetworkId(202555L), 202555L, txJson)
            }
        }

        // Cross-chain EVM replay: ticket for 202555 rejected on 38833
        val evmTx = evmTxJson(evmAddr)
        val txReview202555 = EvmWalletEngine.computeTxReviewHash(202555L, evmTx.toString(), evmAddr)
        val evmTicket202555 = SigningAuthorizationManager.authorize(
            SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
            SigningAuthorizationManager.OperationType.EVM_TX,
            evmAddr,
            EvmWalletEngine.evmNetworkId(202555L),
            txReview202555
        )
        EvmWalletEngine.withEphemeralEvmSigner(walletAMnemonic, expectedAddress = evmAddr) { signer ->
            assertThrows(SecurityException::class.java) {
                signer.signTransactionAuthorized(
                    evmTicket202555,
                    EvmWalletEngine.evmNetworkId(38833L),
                    38833L,
                    evmTx.toString()
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // 4. Post-Approval Modified Transactions (Kaspa PSKT, EVM Tx, EIP-712)
    // -------------------------------------------------------------------------

    @Test
    fun postApprovalModificationsAreRejectedForKaspaEvmAndTypedData() {
        val idA = CryptoUtils.deriveKaspaPublicIdentity(walletAMnemonic)
        val idAttacker = CryptoUtils.deriveKaspaPublicIdentity(walletBMnemonic)

        val approvedTxJson = kaspaTxJson(idA.publicKeyHex, outputAmount = 9_400_000L, payloadHex = "")
        val approvedPrepared = DappPsktTransaction.prepareForSigning(approvedTxJson, JSONArray().put(0), idA.publicKeyHex)
        val approvedHash = requireNotNull(approvedPrepared.reviewSummary).reviewHash

        // Modified output recipient script
        val modifiedRecipientPrepared = DappPsktTransaction.prepareForSigning(
            kaspaTxJson(idA.publicKeyHex, outputAmount = 9_400_000L, outputScript = "20" + idAttacker.publicKeyHex + "ac"),
            JSONArray().put(0),
            idA.publicKeyHex
        )
        // Modified output amount (fee drain by 1 sompi)
        val modifiedAmountPrepared = DappPsktTransaction.prepareForSigning(
            kaspaTxJson(idA.publicKeyHex, outputAmount = 9_399_999L),
            JSONArray().put(0),
            idA.publicKeyHex
        )
        // Modified payload
        val modifiedPayloadPrepared = DappPsktTransaction.prepareForSigning(
            kaspaTxJson(idA.publicKeyHex, payloadHex = "deadbeef"),
            JSONArray().put(0),
            idA.publicKeyHex
        )
        // Modified v1 computeBudget
        val v1Approved = DappPsktTransaction.prepareForSigning(
            kaspaTxJson(idA.publicKeyHex, version = 1, computeBudget = 16),
            JSONArray().put(0),
            idA.publicKeyHex
        )
        val v1Tampered = DappPsktTransaction.prepareForSigning(
            kaspaTxJson(idA.publicKeyHex, version = 1, computeBudget = 999),
            JSONArray().put(0),
            idA.publicKeyHex
        )

        CryptoUtils.withEphemeralKaspaSigner(walletAMnemonic, expectedPublicKeyHex = idA.publicKeyHex) { signer ->
            listOf(modifiedRecipientPrepared, modifiedAmountPrepared, modifiedPayloadPrepared).forEach { tampered ->
                val ticket = SigningAuthorizationManager.authorize(
                    SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                    SigningAuthorizationManager.OperationType.KASPA_TX,
                    signer.publicKeyHex,
                    "kaspa",
                    approvedHash
                )
                assertThrows(SecurityException::class.java) {
                    DappPsktTransaction.signForDapp(tampered, signer, ticket = ticket, networkId = "kaspa")
                }
            }

            val v1Hash = requireNotNull(v1Approved.reviewSummary).reviewHash
            val v1Ticket = SigningAuthorizationManager.authorize(
                SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                SigningAuthorizationManager.OperationType.KASPA_TX,
                signer.publicKeyHex,
                "kaspa",
                v1Hash
            )
            assertThrows(SecurityException::class.java) {
                DappPsktTransaction.sign(v1Tampered, signer, ticket = v1Ticket, networkId = "kaspa")
            }
        }

        // Post-approval EVM transaction & typed-data modifications
        val evmAddr = EvmWalletEngine.address(walletAMnemonic)
        val approvedEvm = evmTxJson(evmAddr, to = "0x1111111111111111111111111111111111111111", valueHex = "0x10")
        val approvedEvmHash = EvmWalletEngine.computeTxReviewHash(202555L, approvedEvm.toString(), evmAddr)
        val tamperedEvmRecipient = evmTxJson(evmAddr, to = "0x9999999999999999999999999999999999999999", valueHex = "0x10")
        val tamperedEvmValue = evmTxJson(evmAddr, to = "0x1111111111111111111111111111111111111111", valueHex = "0xffffffff")
        val tamperedEvmData = evmTxJson(evmAddr, to = "0x1111111111111111111111111111111111111111", dataHex = "0xa9059cbb")

        EvmWalletEngine.withEphemeralEvmSigner(walletAMnemonic, expectedAddress = evmAddr) { signer ->
            listOf(tamperedEvmRecipient, tamperedEvmValue, tamperedEvmData).forEach { tampered ->
                val ticket = SigningAuthorizationManager.authorize(
                    SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                    SigningAuthorizationManager.OperationType.EVM_TX,
                    evmAddr,
                    EvmWalletEngine.evmNetworkId(202555L),
                    approvedEvmHash
                )
                assertThrows(SecurityException::class.java) {
                    signer.signTransactionAuthorized(
                        ticket,
                        EvmWalletEngine.evmNetworkId(202555L),
                        202555L,
                        tampered.toString()
                    )
                }
            }

            // Post-approval EIP-712 typed-data mutation
            val tdApproved = """{"types":{"EIP712Domain":[{"name":"name","type":"string"},{"name":"version","type":"string"},{"name":"chainId","type":"uint256"}],"Mail":[{"name":"contents","type":"string"}]},"primaryType":"Mail","domain":{"name":"Example","version":"1","chainId":202555},"message":{"contents":"pay 1 KAS"}}"""
            val tdTampered = tdApproved.replace("pay 1 KAS", "pay 1000000 KAS")
            val tdHash = EvmWalletEngine.computeTypedDataReviewHash(tdApproved)
            val tdTicket = SigningAuthorizationManager.authorize(
                SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                SigningAuthorizationManager.OperationType.EVM_TYPED_DATA,
                evmAddr,
                EvmWalletEngine.evmNetworkId(202555L),
                tdHash
            )
            assertThrows(SecurityException::class.java) {
                signer.signTypedDataAuthorized(tdTicket, EvmWalletEngine.evmNetworkId(202555L), tdTampered)
            }
        }
    }

    // -------------------------------------------------------------------------
    // 5. Malicious dApp Payloads Rejected in Rust & Validation Layers
    // -------------------------------------------------------------------------

    @Test
    fun maliciousDappPayloadsAreRejected() {
        val idA = CryptoUtils.deriveKaspaPublicIdentity(walletAMnemonic)
        val idAttacker = CryptoUtils.deriveKaspaPublicIdentity(walletBMnemonic)

        // Outputs > Inputs in Rust computeReviewHash
        val inflatingTx = kaspaTxJson(idA.publicKeyHex, inputAmount = 10_000_000L, outputAmount = 20_000_000L)
        assertThrows(IllegalArgumentException::class.java) {
            DappPsktTransaction.prepareForSigning(inflatingTx, JSONArray().put(0), idA.publicKeyHex)
        }
        assertThrows(IllegalArgumentException::class.java) {
            CryptoUtils.computeKaspaTxReviewHash(inflatingTx, JSONArray().put(0).toString())
        }

        // Duplicate outpoints rejected in Rust computeReviewHash
        val userScript = "20" + idA.publicKeyHex + "ac"
        val dupTx = JSONObject(kaspaTxJson(idA.publicKeyHex)).apply {
            val inp0 = getJSONArray("inputs").getJSONObject(0)
            getJSONArray("inputs").put(JSONObject(inp0.toString()))
        }.toString()
        assertThrows(IllegalArgumentException::class.java) {
            CryptoUtils.computeKaspaTxReviewHash(dupTx, JSONArray().put(0).toString())
        }

        // Spoofed P2SH redeemScript whose hash doesn't match locking script
        val spoofedP2shTx = JSONObject(kaspaTxJson(idA.publicKeyHex)).apply {
            val inp0 = getJSONArray("inputs").getJSONObject(0)
            inp0.getJSONObject("utxoEntry").getJSONObject("scriptPublicKey")
                .put("script", "aa20" + "22".repeat(32) + "87")
        }.toString()
        val spoofSignInputs = JSONArray().put(JSONObject().put("index", 0).put("redeemScript", userScript))
        assertThrows(IllegalArgumentException::class.java) {
            DappPsktTransaction.prepareForSigning(spoofedP2shTx, spoofSignInputs, idA.publicKeyHex)
        }
        val spoofReviewHash = CryptoUtils.computeKaspaTxReviewHash(spoofedP2shTx, spoofSignInputs.toString())
        CryptoUtils.withEphemeralKaspaSigner(walletAMnemonic, expectedPublicKeyHex = idA.publicKeyHex) { signerA ->
            val spoofTicket = SigningAuthorizationManager.authorize(
                SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                SigningAuthorizationManager.OperationType.KASPA_TX,
                signerA.publicKeyHex,
                "kaspa",
                spoofReviewHash
            )
            assertThrows(IllegalStateException::class.java) {
                signerA.signTransactionAuthorized(spoofTicket, "kaspa", spoofedP2shTx, spoofSignInputs.toString())
            }
        }

        // EVM malicious transactions: negative/inconsistent EIP-1559 fees or mixing gasPrice + maxFeePerGas
        val evmAddr = EvmWalletEngine.address(walletAMnemonic)
        val mixedFeeTx = JSONObject()
            .put("from", evmAddr)
            .put("to", "0x1111111111111111111111111111111111111111")
            .put("nonce", "0x0")
            .put("gas", "0x5208")
            .put("gasPrice", "0x3b9aca00")
            .put("maxFeePerGas", "0x77359400")
            .put("maxPriorityFeePerGas", "0x3b9aca00")
        assertThrows(IllegalArgumentException::class.java) {
            EvmWalletEngine.computeTxReviewHash(202555L, mixedFeeTx.toString(), evmAddr)
        }

        val badPriorityTx = JSONObject()
            .put("from", evmAddr)
            .put("to", "0x1111111111111111111111111111111111111111")
            .put("nonce", "0x0")
            .put("gas", "0x5208")
            .put("maxFeePerGas", "0x3b9aca00")
            .put("maxPriorityFeePerGas", "0x77359400")
        assertThrows(IllegalArgumentException::class.java) {
            EvmWalletEngine.computeTxReviewHash(202555L, badPriorityTx.toString(), evmAddr)
        }

        // Attacker pubkey cannot sign wallet A's P2PK input when not dApp signing
        val preparedA = DappPsktTransaction.prepareForSigning(kaspaTxJson(idA.publicKeyHex), JSONArray().put(0), idA.publicKeyHex)
        val (canonA, canonSiA) = DappPsktTransaction.canonicalTxJsonAndSignInputs(preparedA, isDappSigning = false)
        val hashNotDapp = CryptoUtils.computeKaspaTxReviewHash(canonA, canonSiA)
        CryptoUtils.withEphemeralKaspaSigner(walletBMnemonic, expectedPublicKeyHex = idAttacker.publicKeyHex) { signerB ->
            val ticketB = SigningAuthorizationManager.authorize(
                SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                SigningAuthorizationManager.OperationType.KASPA_TX,
                signerB.publicKeyHex,
                "kaspa",
                hashNotDapp
            )
            assertThrows(IllegalStateException::class.java) {
                signerB.signTransactionAuthorized(ticketB, "kaspa", canonA, canonSiA)
            }
        }
    }

    // -------------------------------------------------------------------------
    // 6. JNI Raw-Oracle & Direct Key Extraction Boundaries Permanently Disabled
    // -------------------------------------------------------------------------

    @Test
    fun rawSigningOraclesAndDirectKeyExtractorsThrowSecurityException() {
        val idA = CryptoUtils.deriveKaspaPublicIdentity(walletAMnemonic)
        val evmAddr = EvmWalletEngine.address(walletAMnemonic)
        val msgBytes = "oracle test".toByteArray(Charsets.UTF_8)
        val prepared = DappPsktTransaction.prepareForSigning(
            kaspaTxJson(idA.publicKeyHex),
            JSONArray().put(0),
            idA.publicKeyHex
        )
        val senderScript = KaspaTransactionEngine.decodeAddressToScriptPublicKey(idA.kaspaAddress)
        val utxo = KaspaTransactionEngine.KaspaUtxoEntry(10_000_000L, senderScript)
        val tx = KaspaTransactionEngine.KaspaTransaction(
            version = 0,
            inputs = listOf(KaspaTransactionEngine.KaspaTransactionInput(KaspaTransactionEngine.KaspaOutpoint("11".repeat(32), 0))),
            outputs = listOf(KaspaTransactionEngine.KaspaTransactionOutput(9_400_000L, senderScript))
        )

        assertThrows(SecurityException::class.java) { CryptoUtils.deriveKeyPairFromSeed(walletAMnemonic) }
        assertThrows(SecurityException::class.java) { CryptoUtils.signMessage("hello", walletAMnemonic) }
        assertThrows(SecurityException::class.java) { CryptoUtils.signTransaction("{}", walletAMnemonic) }

        assertThrows(SecurityException::class.java) { KaspaTransactionEngine.signTransaction(tx, listOf(utxo), BigInteger.ONE) }
        assertThrows(SecurityException::class.java) { KaspaTransactionEngine.signUserInputsOnly(tx, listOf(utxo), BigInteger.ONE) }

        assertThrows(SecurityException::class.java) { DappPsktTransaction.sign(prepared, BigInteger.ONE) }
        assertThrows(SecurityException::class.java) { DappPsktTransaction.signForDapp(prepared, BigInteger.ONE) }
        assertThrows(SecurityException::class.java) { DappPsktTransaction.signKcc20StructuredTransaction(prepared, BigInteger.ONE) }

        assertThrows(SecurityException::class.java) { EvmWalletEngine.credentials(walletAMnemonic) }
        assertThrows(SecurityException::class.java) { EvmWalletEngine.credentialsForSigning(walletAMnemonic) }
        assertThrows(SecurityException::class.java) { EvmWalletEngine.signPersonalMessage(walletAMnemonic, "hello") }
        assertThrows(SecurityException::class.java) {
            EvmWalletEngine.signTransaction(walletAMnemonic, EvmWalletEngine.network(202555L), evmTxJson(evmAddr))
        }

        CryptoUtils.withEphemeralKaspaSigner(walletAMnemonic, expectedPublicKeyHex = idA.publicKeyHex) { signer ->
            assertThrows(SecurityException::class.java) { signer.signSighash(ByteArray(32) { 0x01 }) }
            assertThrows(SecurityException::class.java) { signer.signPersonalMessage(msgBytes) }
            assertThrows(SecurityException::class.java) { KaspaTransactionEngine.signTransaction(tx, listOf(utxo), signer) }
            assertThrows(SecurityException::class.java) { KaspaTransactionEngine.signUserInputsOnly(tx, listOf(utxo), signer) }
            assertThrows(SecurityException::class.java) { DappPsktTransaction.sign(prepared, signer, ticket = "", networkId = "kaspa") }
            assertThrows(SecurityException::class.java) { DappPsktTransaction.sign(prepared, signer, ticket = "valid-looking", networkId = "") }
        }

        val rawTx = RawTransaction.createEtherTransaction(
            BigInteger.ZERO,
            BigInteger.valueOf(20_000_000_000L),
            BigInteger.valueOf(21_000L),
            "0x1111111111111111111111111111111111111111",
            BigInteger.ONE
        )
        EvmWalletEngine.withEphemeralEvmSigner(walletAMnemonic, expectedAddress = evmAddr) { signer ->
            assertThrows(SecurityException::class.java) { signer.signPrefixedMessage(msgBytes) }
            assertThrows(SecurityException::class.java) { signer.signTypedData("{}") }
            assertThrows(SecurityException::class.java) { signer.signRawHash(ByteArray(32) { 0x02 }) }
            assertThrows(SecurityException::class.java) { signer.signTransaction(rawTx, 202555L) }
        }

        // Canonicalization determinism check: review hash for Kaspa review summary is 32 bytes & deterministic
        assertArrayEquals(
            requireNotNull(prepared.reviewSummary).reviewHash,
            DappPsktTransaction.computeReviewHash(prepared, isDappSigning = true)
        )
    }
}
