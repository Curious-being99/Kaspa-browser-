package com.example

import com.example.dapp.DappPsktTransaction
import com.example.dapp.EvmWalletEngine
import com.example.data.AccountEntity
import com.example.network.CryptoUtils
import com.example.network.SigningAuthorizationManager
import com.example.network.kaspa.KaspaTransactionEngine
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.w3c.dom.Element
import org.web3j.crypto.RawTransaction
import java.io.File
import java.math.BigInteger
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DappSigningAndBackupAuditTest {

    private val legacyVectorMnemonic =
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"

    private fun resolveAppMainFile(relativePath: String): File {
        val candidates = listOf(
            File("src/main/$relativePath"),
            File("app/src/main/$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: throw AssertionError("Could not locate $relativePath in working directory ${File(".").absolutePath}")
    }

    private fun parseExcludePairs(parentElement: Element): Set<Pair<String, String>> {
        val excludes = parentElement.getElementsByTagName("exclude")
        val pairs = LinkedHashSet<Pair<String, String>>()
        for (i in 0 until excludes.length) {
            val el = excludes.item(i) as? Element ?: continue
            pairs.add(el.getAttribute("domain") to el.getAttribute("path"))
        }
        return pairs
    }

    @Test
    fun backupAndDataExtractionRulesExcludeAllSensitiveWalletAndSecurityStores() {
        val manifestText = resolveAppMainFile("AndroidManifest.xml").readText()
        assertTrue(manifestText.contains("android:fullBackupContent=\"@xml/backup_rules\""))
        assertTrue(manifestText.contains("android:dataExtractionRules=\"@xml/data_extraction_rules\""))

        val factory = DocumentBuilderFactory.newInstance()
        val backupDoc = factory.newDocumentBuilder().parse(resolveAppMainFile("res/xml/backup_rules.xml"))
        val extractionDoc = factory.newDocumentBuilder().parse(resolveAppMainFile("res/xml/data_extraction_rules.xml"))

        val fullBackupExcludes = parseExcludePairs(backupDoc.documentElement)
        val cloudBackupEl = extractionDoc.getElementsByTagName("cloud-backup").item(0) as Element
        val deviceTransferEl = extractionDoc.getElementsByTagName("device-transfer").item(0) as Element
        val cloudBackupExcludes = parseExcludePairs(cloudBackupEl)
        val deviceTransferExcludes = parseExcludePairs(deviceTransferEl)

        val requiredDatabases = listOf(
            "decentralnet_db",
            "decentralnet_db-shm",
            "decentralnet_db-wal",
            "decentralnet_db-journal"
        )
        val requiredSharedPrefs = listOf(
            "kaspa_wallet_security.xml",
            "evm_passphrase_vault.xml",
            "kaspa_node_prefs.xml",
            "app_prefs.xml",
            "dapp_wallet_permissions.xml",
            "evm_dapp_permissions.xml",
            "evm_wallet_network.xml",
            "evm_dapp_chains.xml",
            "kcc20_tracked_contracts_prefs.xml",
            "krc20_pinned_tokens_prefs.xml",
            "kazium_authenticator_2fa_vault.xml",
            "kazium_browser_app_lock.xml",
            "kazium_password_csprng_state.xml",
            "kaspa_browser_settings.xml",
            "kaspa_password_alerts.xml",
            "kaspa_peer_key_pins.xml",
            "si_agent_groq.xml",
            "browser_installed_pwas.xml",
            "kaspa_proxy_prefs.xml",
            "kazium_si_agent_prefs.xml",
            "si_agent_learned_knowledge.xml",
            "si_agent_conversation_memory.xml"
        )
        val requiredWebViewDomains = listOf("root" to "app_webview", "file" to "app_webview")

        val allExpected = buildSet {
            requiredDatabases.forEach { add("database" to it) }
            requiredSharedPrefs.forEach { add("sharedpref" to it) }
            addAll(requiredWebViewDomains)
        }

        assertEquals(allExpected, fullBackupExcludes)
        assertEquals(allExpected, cloudBackupExcludes)
        assertEquals(allExpected, deviceTransferExcludes)
    }

    @Test
    fun ephemeralKaspaSignerSignsValidSighashAndScrubsAfterScopeClose() {
        val safeMnemonic = CryptoUtils.generateMnemonic()
        val identity = CryptoUtils.deriveKaspaPublicIdentity(safeMnemonic, prefix = "kaspa")
        val userScript = "20" + identity.publicKeyHex + "ac"
        val txJson = JSONObject()
            .put("version", 0)
            .put(
                "inputs",
                JSONArray().put(
                    JSONObject()
                        .put("previousOutpoint", JSONObject().put("transactionId", "01".repeat(32)).put("index", 0))
                        .put("signatureScript", "")
                        .put("sequence", 0)
                        .put("sigOpCount", 1)
                        .put(
                            "utxoEntry",
                            JSONObject()
                                .put("amount", "10000000")
                                .put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript))
                                .put("blockDaaScore", "1")
                                .put("isCoinbase", false)
                        )
                )
            )
            .put(
                "outputs",
                JSONArray().put(
                    JSONObject()
                        .put("amount", "9900000")
                        .put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript))
                )
            )
            .put("lockTime", 0)
            .put("subnetworkId", KaspaTransactionEngine.DEFAULT_SUBNETWORK_ID)
            .put("gas", 0)
            .put("payload", "")
            .put("mass", 0)
            .toString()

        val prepared = DappPsktTransaction.prepareForSigning(
            txJson,
            JSONArray().put(JSONObject().put("index", 0).put("sighashType", KaspaTransactionEngine.SIGHASH_ALL)),
            identity.publicKeyHex
        )

        var leakedSignerRef: CryptoUtils.KaspaSighashSigner? = null
        val personalMessage = "Kazium dApp Security Boundary Audit".toByteArray(Charsets.UTF_8)
        val txReviewHash = requireNotNull(prepared.reviewSummary).reviewHash
        val msgReviewHash = SigningAuthorizationManager.computeKaspaMsgReview(personalMessage)
        val (signedTxJson, personalSigHex) = CryptoUtils.withEphemeralKaspaSigner(
            seedPhrase = safeMnemonic,
            prefix = "kaspa",
            expectedPublicKeyHex = identity.publicKeyHex
        ) { signer ->
            leakedSignerRef = signer
            val signed = SigningAuthorizationManager.withTicket(
                receipt = SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                opType = SigningAuthorizationManager.OperationType.KASPA_TX,
                walletIdentity = signer.publicKeyHex,
                networkId = "kaspa",
                reviewHash = txReviewHash
            ) { ticket ->
                DappPsktTransaction.signForDapp(prepared, signer, ticket = ticket, networkId = "kaspa")
            }
            val msgSig = SigningAuthorizationManager.withTicket(
                receipt = SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                opType = SigningAuthorizationManager.OperationType.KASPA_PERSONAL_MSG,
                walletIdentity = signer.publicKeyHex,
                networkId = "kaspa",
                reviewHash = msgReviewHash
            ) { ticket ->
                signer.signPersonalMessageAuthorized(ticket, "kaspa", personalMessage)
            }
            assertThrows(SecurityException::class.java) {
                signer.signPersonalMessage(personalMessage)
            }
            signed to msgSig
        }

        val signedRoot = JSONObject(signedTxJson)
        val signedSigScript = signedRoot.getJSONArray("inputs").getJSONObject(0).getString("signatureScript")
        assertTrue(signedSigScript.matches(Regex("41[0-9a-f]{128}01")))
        val txSigHex = signedSigScript.substring(2, 130)
        val sighash = KaspaTransactionEngine.calcSchnorrSignatureHash(
            prepared.transaction,
            0,
            KaspaTransactionEngine.SIGHASH_ALL,
            prepared.utxoEntries[0]
        )
        assertTrue(CryptoUtils.verifySchnorrSignature(txSigHex, sighash, identity.publicKeyBytes))
        assertTrue(CryptoUtils.verifyKaspaPersonalMessage(personalSigHex, personalMessage, identity.publicKeyBytes))

        val postCloseSigner = requireNotNull(leakedSignerRef)
        assertTrue(postCloseSigner.publicKeyBytes.all { it == 0.toByte() })
        assertThrows(SecurityException::class.java) {
            postCloseSigner.signSighash(sighash)
        }
        assertThrows(SecurityException::class.java) {
            postCloseSigner.signPersonalMessage(personalMessage)
        }
        val postCloseTicket = SigningAuthorizationManager.authorize(
            SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
            SigningAuthorizationManager.OperationType.KASPA_PERSONAL_MSG,
            identity.publicKeyHex,
            "kaspa",
            msgReviewHash
        )
        try {
            assertThrows(IllegalStateException::class.java) {
                postCloseSigner.signPersonalMessageAuthorized(postCloseTicket, "kaspa", personalMessage)
            }
        } finally {
            SigningAuthorizationManager.revoke(postCloseTicket)
        }
        assertFalse(postCloseSigner.publicKeyBytes.contentEquals(identity.publicKeyBytes))
    }

    @Test
    fun deriveKaspaPublicIdentityAndSignerRejectMismatchesAndLegacyAccounts() {
        val safeMnemonic = CryptoUtils.generateMnemonic()
        val identity = CryptoUtils.deriveKaspaPublicIdentity(safeMnemonic, prefix = "kaspa")
        val kp = CryptoUtils.deriveKaspaKeyPair(safeMnemonic, prefix = "kaspa")
        try {
            assertArrayEquals(kp.publicKeyBytes, identity.publicKeyBytes)
            assertEquals(kp.publicKeyHex, identity.publicKeyHex)
            assertEquals(kp.kaspaAddress, identity.kaspaAddress)
        } finally {
            kp.wipe()
        }

        val otherIdentity = CryptoUtils.deriveKaspaPublicIdentity(
            safeMnemonic,
            prefix = "kaspa",
            passphrase = "mismatch-passphrase"
        )
        assertThrows(IllegalArgumentException::class.java) {
            CryptoUtils.withEphemeralKaspaSigner(
                seedPhrase = safeMnemonic,
                prefix = "kaspa",
                passphrase = "",
                expectedPublicKeyHex = otherIdentity.publicKeyHex
            ) { }
        }

        val legacyIdentity = CryptoUtils.deriveKaspaPublicIdentity(legacyVectorMnemonic, prefix = "kaspa")
        val legacyAccount = AccountEntity(
            did = "did:kaspa:legacy",
            handle = "Legacy",
            kaspaAddress = legacyIdentity.kaspaAddress,
            peerId = "peer-legacy",
            publicKeyHex = legacyIdentity.publicKeyHex,
            seedPhrase = legacyVectorMnemonic,
            accountType = "LEGACY_INSECURE"
        )
        assertThrows(IllegalStateException::class.java) {
            CryptoUtils.withEphemeralKaspaSigner(account = legacyAccount, prefix = "kaspa") { }
        }
        assertThrows(IllegalStateException::class.java) {
            CryptoUtils.withEphemeralKaspaSigner(seedPhrase = legacyVectorMnemonic, prefix = "kaspa") { }
        }

        val userScript = "20" + identity.publicKeyHex + "ac"
        val txJson = JSONObject()
            .put("version", 0)
            .put(
                "inputs",
                JSONArray().put(
                    JSONObject()
                        .put("previousOutpoint", JSONObject().put("transactionId", "02".repeat(32)).put("index", 0))
                        .put("signatureScript", "")
                        .put("sequence", 0)
                        .put("sigOpCount", 1)
                        .put(
                            "utxoEntry",
                            JSONObject()
                                .put("amount", "10000000")
                                .put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript))
                                .put("blockDaaScore", "1")
                                .put("isCoinbase", false)
                        )
                )
            )
            .put(
                "outputs",
                JSONArray().put(
                    JSONObject()
                        .put("amount", "9900000")
                        .put("scriptPublicKey", JSONObject().put("version", 0).put("script", userScript))
                )
            )
            .toString()
        val prepared = DappPsktTransaction.prepareForSigning(
            txJson,
            JSONArray().put(JSONObject().put("index", 0).put("sighashType", KaspaTransactionEngine.SIGHASH_ALL)),
            identity.publicKeyHex
        )

        val reviewHash = requireNotNull(prepared.reviewSummary).reviewHash
        CryptoUtils.withEphemeralKaspaSigner(
            seedPhrase = safeMnemonic,
            prefix = "kaspa",
            passphrase = "mismatch-passphrase"
        ) { wrongSigner ->
            SigningAuthorizationManager.withTicket(
                receipt = SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                opType = SigningAuthorizationManager.OperationType.KASPA_TX,
                walletIdentity = wrongSigner.publicKeyHex,
                networkId = "kaspa",
                reviewHash = reviewHash
            ) { ticket ->
                assertThrows(IllegalArgumentException::class.java) {
                    DappPsktTransaction.sign(prepared, wrongSigner, ticket = ticket, networkId = "kaspa")
                }
            }
        }
    }

    @Test
    fun kaspaTransactionEngineEphemeralSignerSignsAndPreservesCovenants() {
        val safeMnemonic = CryptoUtils.generateMnemonic()
        val identity = CryptoUtils.deriveKaspaPublicIdentity(safeMnemonic, prefix = "kaspa")
        val userScript = KaspaTransactionEngine.KaspaScriptPublicKey(
            version = 0,
            script = "20" + identity.publicKeyHex + "ac"
        )
        val prefilledCovenantScript = "5120" + "cd".repeat(32)

        val entries = listOf(
            KaspaTransactionEngine.KaspaUtxoEntry(
                amount = 5_000_000L,
                scriptPublicKey = KaspaTransactionEngine.KaspaScriptPublicKey(0, "20" + "ab".repeat(32) + "ae"),
                blockDaaScore = 10L
            ),
            KaspaTransactionEngine.KaspaUtxoEntry(
                amount = 10_000_000L,
                scriptPublicKey = userScript,
                blockDaaScore = 11L
            )
        )

        val txPartial = KaspaTransactionEngine.KaspaTransaction(
            version = 0,
            inputs = mutableListOf(
                KaspaTransactionEngine.KaspaTransactionInput(
                    previousOutpoint = KaspaTransactionEngine.KaspaOutpoint("11".repeat(32), 0),
                    signatureScript = prefilledCovenantScript
                ),
                KaspaTransactionEngine.KaspaTransactionInput(
                    previousOutpoint = KaspaTransactionEngine.KaspaOutpoint("22".repeat(32), 1),
                    signatureScript = ""
                )
            ),
            outputs = mutableListOf(
                KaspaTransactionEngine.KaspaTransactionOutput(14_900_000L, userScript)
            )
        )

        val partialReviewHash = KaspaTransactionEngine.computeReviewHash(
            txPartial,
            entries,
            inputIndices = listOf(1)
        )
        CryptoUtils.withEphemeralKaspaSigner(
            seedPhrase = safeMnemonic,
            prefix = "kaspa",
            expectedPublicKeyHex = identity.publicKeyHex
        ) { signer ->
            SigningAuthorizationManager.withTicket(
                receipt = SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                opType = SigningAuthorizationManager.OperationType.KASPA_TX,
                walletIdentity = signer.publicKeyHex,
                networkId = "kaspa",
                reviewHash = partialReviewHash
            ) { ticket ->
                KaspaTransactionEngine.signUserInputsOnlyAuthorized(txPartial, entries, signer, ticket, "kaspa")
            }
        }

        assertEquals(prefilledCovenantScript, txPartial.inputs[0].signatureScript)
        val userSigScript = txPartial.inputs[1].signatureScript
        assertTrue(userSigScript.matches(Regex("41[0-9a-f]{128}01")))
        val partialSighash = KaspaTransactionEngine.calcSchnorrSignatureHash(
            txPartial,
            1,
            KaspaTransactionEngine.SIGHASH_ALL,
            entries[1]
        )
        assertTrue(
            CryptoUtils.verifySchnorrSignature(
                userSigScript.substring(2, 130),
                partialSighash,
                identity.publicKeyBytes
            )
        )

        val fullEntries = listOf(entries[1])
        val txFull = KaspaTransactionEngine.KaspaTransaction(
            version = 0,
            inputs = mutableListOf(
                KaspaTransactionEngine.KaspaTransactionInput(
                    previousOutpoint = KaspaTransactionEngine.KaspaOutpoint("33".repeat(32), 0),
                    signatureScript = ""
                )
            ),
            outputs = mutableListOf(
                KaspaTransactionEngine.KaspaTransactionOutput(9_900_000L, userScript)
            )
        )

        var closedSigner: CryptoUtils.KaspaSighashSigner? = null
        val fullReviewHash = KaspaTransactionEngine.computeReviewHash(txFull, fullEntries)
        CryptoUtils.withEphemeralKaspaSigner(
            seedPhrase = safeMnemonic,
            prefix = "kaspa",
            expectedPublicKeyHex = identity.publicKeyHex
        ) { signer ->
            closedSigner = signer
            assertThrows(SecurityException::class.java) {
                KaspaTransactionEngine.signTransaction(txFull, fullEntries, signer)
            }
            SigningAuthorizationManager.withTicket(
                receipt = SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                opType = SigningAuthorizationManager.OperationType.KASPA_TX,
                walletIdentity = signer.publicKeyHex,
                networkId = "kaspa",
                reviewHash = fullReviewHash
            ) { ticket ->
                KaspaTransactionEngine.signTransactionAuthorized(txFull, fullEntries, signer, ticket, "kaspa")
            }
        }

        val fullSigScript = txFull.inputs[0].signatureScript
        assertTrue(fullSigScript.matches(Regex("41[0-9a-f]{128}01")))
        val fullSighash = KaspaTransactionEngine.calcSchnorrSignatureHash(
            txFull,
            0,
            KaspaTransactionEngine.SIGHASH_ALL,
            fullEntries[0]
        )
        assertTrue(
            CryptoUtils.verifySchnorrSignature(
                fullSigScript.substring(2, 130),
                fullSighash,
                identity.publicKeyBytes
            )
        )
        val closedTicket = SigningAuthorizationManager.authorize(
            SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
            SigningAuthorizationManager.OperationType.KASPA_TX,
            identity.publicKeyHex,
            "kaspa",
            fullReviewHash
        )
        try {
            assertThrows(IllegalStateException::class.java) {
                KaspaTransactionEngine.signTransactionAuthorized(
                    txFull,
                    fullEntries,
                    requireNotNull(closedSigner),
                    closedTicket,
                    "kaspa"
                )
            }
        } finally {
            SigningAuthorizationManager.revoke(closedTicket)
        }
    }

    @Test
    fun authorizedLegacyMigrationSignerAllowsMigrationOnlyWhenAuthorized() {
        val legacyIdentity = CryptoUtils.deriveKaspaPublicIdentity(legacyVectorMnemonic, prefix = "kaspa")
        assertThrows(IllegalStateException::class.java) {
            CryptoUtils.withEphemeralKaspaSigner(
                seedPhrase = legacyVectorMnemonic,
                prefix = "kaspa",
                isAuthorizedMigration = false
            ) { }
        }

        val migMsg = "Migrate legacy balance".toByteArray(Charsets.UTF_8)
        val migReviewHash = SigningAuthorizationManager.computeKaspaMsgReview(migMsg)
        val sigHex = CryptoUtils.withEphemeralKaspaSigner(
            seedPhrase = legacyVectorMnemonic,
            prefix = "kaspa",
            expectedPublicKeyHex = legacyIdentity.publicKeyHex,
            isAuthorizedMigration = true
        ) { signer ->
            assertThrows(SecurityException::class.java) {
                signer.signSighash(ByteArray(32) { 0x5a })
            }
            SigningAuthorizationManager.withTicket(
                receipt = SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                opType = SigningAuthorizationManager.OperationType.KASPA_PERSONAL_MSG,
                walletIdentity = signer.publicKeyHex,
                networkId = "kaspa",
                reviewHash = migReviewHash
            ) { ticket ->
                signer.signPersonalMessageAuthorized(ticket, "kaspa", migMsg)
            }
        }
        assertTrue(CryptoUtils.verifyKaspaPersonalMessage(sigHex, migMsg, legacyIdentity.publicKeyBytes))
    }

    @Test
    fun evmEphemeralSignerEnforcesScopeAndAddressBinding() {
        val safeMnemonic = CryptoUtils.generateMnemonic()
        val expectedAddress = EvmWalletEngine.address(safeMnemonic)
        val recipient = "0x1111111111111111111111111111111111111111"
        val rawTx = RawTransaction.createEtherTransaction(
            BigInteger.ONE,
            BigInteger.valueOf(20_000_000_000L),
            BigInteger.valueOf(21_000L),
            recipient,
            BigInteger.valueOf(1_000_000_000_000_000L)
        )

        var leakedSigner: EvmWalletEngine.EvmSigner? = null
        val messageBytes = "EVM Isolation Audit".toByteArray(Charsets.UTF_8)
        val rawHash = ByteArray(32) { 0x3c }
        val evmNetworkId = EvmWalletEngine.evmNetworkId(202555L)
        val msgReviewHash = EvmWalletEngine.computePersonalMessageReviewHash(messageBytes)
        val txReviewHash = EvmWalletEngine.computeTxReviewHash(rawTx, 202555L, expectedAddress)
        val canonicalTxJson = EvmWalletEngine.rawTransactionToCanonicalJson(rawTx, 202555L, expectedAddress)
        val (msgSig, txBytes) = EvmWalletEngine.withEphemeralEvmSigner(
            seedPhrase = safeMnemonic,
            expectedAddress = expectedAddress
        ) { signer ->
            leakedSigner = signer
            assertEquals(expectedAddress.lowercase(), signer.address)
            assertThrows(SecurityException::class.java) { signer.signPrefixedMessage(messageBytes) }
            assertThrows(SecurityException::class.java) { signer.signRawHash(rawHash) }
            assertThrows(SecurityException::class.java) { signer.signTransaction(rawTx, 202555L) }
            val signedMsg = SigningAuthorizationManager.withTicket(
                receipt = SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                opType = SigningAuthorizationManager.OperationType.EVM_PERSONAL_MSG,
                walletIdentity = signer.address,
                networkId = evmNetworkId,
                reviewHash = msgReviewHash
            ) { ticket ->
                signer.signPrefixedMessageAuthorized(ticket, evmNetworkId, messageBytes)
            }
            val signedTx = SigningAuthorizationManager.withTicket(
                receipt = SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                opType = SigningAuthorizationManager.OperationType.EVM_TX,
                walletIdentity = signer.address,
                networkId = evmNetworkId,
                reviewHash = txReviewHash
            ) { ticket ->
                signer.signTransactionAuthorized(ticket, evmNetworkId, 202555L, canonicalTxJson)
            }
            signedMsg to signedTx
        }

        assertEquals(
            EvmWalletEngine.signPersonalMessage(
                authReceipt = SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                seedPhrase = safeMnemonic,
                message = "EVM Isolation Audit",
                networkId = evmNetworkId
            ),
            msgSig
        )
        assertTrue(txBytes.isNotEmpty())

        assertThrows(IllegalArgumentException::class.java) {
            EvmWalletEngine.withEphemeralEvmSigner(
                seedPhrase = safeMnemonic,
                expectedAddress = "0x2222222222222222222222222222222222222222"
            ) { }
        }
        assertThrows(IllegalStateException::class.java) {
            EvmWalletEngine.withEphemeralEvmSigner(seedPhrase = legacyVectorMnemonic) { }
        }

        val postClose = requireNotNull(leakedSigner)
        assertThrows(IllegalStateException::class.java) {
            postClose.signPrefixedMessage(messageBytes)
        }
        assertThrows(IllegalStateException::class.java) {
            postClose.signTypedData("{}")
        }
        assertThrows(IllegalStateException::class.java) {
            postClose.signRawHash(rawHash)
        }
        assertThrows(IllegalStateException::class.java) {
            postClose.signTransaction(rawTx, 202555L)
        }
    }

    @Test
    fun nativeRustSignerBoundaryIntegratesSafelyAndProducesVerifiableSignatures() {
        val isCiEnvironment = System.getenv("CI")
            ?.trim()
            ?.let { it.isNotEmpty() && !it.equals("false", ignoreCase = true) && it != "0" }
            ?: false
        if (!isCiEnvironment) {
            org.junit.Assume.assumeTrue(
                "Skipping native Rust signer test because CI is not set (library not loaded: " +
                    (com.example.network.NativeWalletSignerLibrary.loadFailure ?: "not found") + ")",
                com.example.network.NativeWalletSignerLibrary.isLoaded
            )
        }
        assertTrue(
            "Expected native Kaspa Rust signer to be loaded; loader failure: " +
                (com.example.network.NativeWalletSignerLibrary.loadFailure ?: "unknown"),
            CryptoUtils.isNativeSignerLoaded()
        )
        assertTrue(
            "Expected native EVM Rust signer to be loaded; loader failure: " +
                (com.example.network.NativeWalletSignerLibrary.loadFailure ?: "unknown"),
            EvmWalletEngine.isNativeSignerLoaded()
        )

        val testSeed = CryptoUtils.generateMnemonic()
        val kaspaId = CryptoUtils.deriveKaspaPublicIdentity(testSeed)
        assertTrue(kaspaId.publicKeyHex.matches(Regex("[0-9a-f]{64}")))
        assertTrue(kaspaId.kaspaAddress.startsWith("kaspa:"))

        val testMsg = "Native Rust boundary audit".toByteArray(Charsets.UTF_8)
        val kaspaMsgReviewHash = SigningAuthorizationManager.computeKaspaMsgReview(testMsg)
        val kaspaSig = CryptoUtils.withEphemeralKaspaSigner(
            seedPhrase = testSeed,
            expectedPublicKeyHex = kaspaId.publicKeyHex
        ) { signer ->
            assertEquals(kaspaId.publicKeyHex, signer.publicKeyHex)
            assertEquals(kaspaId.kaspaAddress, signer.kaspaAddress)
            assertThrows(SecurityException::class.java) { signer.signSighash(ByteArray(32) { 0x42 }) }
            SigningAuthorizationManager.withTicket(
                receipt = SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                opType = SigningAuthorizationManager.OperationType.KASPA_PERSONAL_MSG,
                walletIdentity = signer.publicKeyHex,
                networkId = "kaspa",
                reviewHash = kaspaMsgReviewHash
            ) { ticket ->
                signer.signPersonalMessageAuthorized(ticket, "kaspa", testMsg)
            }
        }
        assertTrue(CryptoUtils.verifyKaspaPersonalMessage(kaspaSig, testMsg, kaspaId.publicKeyBytes))

        val evmAddr = EvmWalletEngine.address(testSeed)
        assertTrue(evmAddr.matches(Regex("0x[0-9a-f]{40}")))

        val recipient = "0x1111111111111111111111111111111111111111"
        val legacyTx = RawTransaction.createEtherTransaction(
            BigInteger.ONE,
            BigInteger.valueOf(20_000_000_000L),
            BigInteger.valueOf(21_000L),
            recipient,
            BigInteger.valueOf(1_000_000_000_000_000L)
        )
        val eip1559Tx = RawTransaction.createEtherTransaction(
            202555L,
            BigInteger.TWO,
            BigInteger.valueOf(21_000L),
            recipient,
            BigInteger.valueOf(1_000_000_000_000_000L),
            BigInteger.valueOf(1_000_000_000L),
            BigInteger.valueOf(25_000_000_000L)
        )

        val evmNetworkId = EvmWalletEngine.evmNetworkId(202555L)
        val legacyCanonical = EvmWalletEngine.rawTransactionToCanonicalJson(legacyTx, 202555L, evmAddr)
        val eipCanonical = EvmWalletEngine.rawTransactionToCanonicalJson(eip1559Tx, 202555L, evmAddr)
        val legacyReviewHash = EvmWalletEngine.computeTxReviewHash(legacyTx, 202555L, evmAddr)
        val eipReviewHash = EvmWalletEngine.computeTxReviewHash(eip1559Tx, 202555L, evmAddr)
        val (signedLegacy, signed1559) = EvmWalletEngine.withEphemeralEvmSigner(
            seedPhrase = testSeed,
            expectedAddress = evmAddr
        ) { signer ->
            assertEquals(evmAddr.lowercase(), signer.address.lowercase())
            assertThrows(SecurityException::class.java) { signer.signRawHash(ByteArray(32) { 0x7e }) }
            val leg = SigningAuthorizationManager.withTicket(
                receipt = SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                opType = SigningAuthorizationManager.OperationType.EVM_TX,
                walletIdentity = signer.address,
                networkId = evmNetworkId,
                reviewHash = legacyReviewHash
            ) { ticket ->
                signer.signTransactionAuthorized(ticket, evmNetworkId, 202555L, legacyCanonical)
            }
            val eip = SigningAuthorizationManager.withTicket(
                receipt = SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                opType = SigningAuthorizationManager.OperationType.EVM_TX,
                walletIdentity = signer.address,
                networkId = evmNetworkId,
                reviewHash = eipReviewHash
            ) { ticket ->
                signer.signTransactionAuthorized(ticket, evmNetworkId, 202555L, eipCanonical)
            }
            leg to eip
        }

        val decodedLegacy = org.web3j.crypto.TransactionDecoder.decode(org.web3j.utils.Numeric.toHexString(signedLegacy))
                as org.web3j.crypto.SignedRawTransaction
        assertEquals(evmAddr.lowercase(), decodedLegacy.from.lowercase())

        val decoded1559 = org.web3j.crypto.TransactionDecoder.decode(org.web3j.utils.Numeric.toHexString(signed1559))
                as org.web3j.crypto.SignedRawTransaction
        assertEquals(evmAddr.lowercase(), decoded1559.from.lowercase())
    }

    @Test
    fun evmSignTransactionMatchesWeb3jParityAndHonorsAccountEntity() {
        val safeMnemonic = CryptoUtils.generateMnemonic()
        val network = EvmWalletEngine.network(202555L)
        val passphrase = "audit-bip39-passphrase"
        val passphraseBytes = passphrase.toByteArray(Charsets.UTF_8)
        val expectedAddress = EvmWalletEngine.addressBytes(safeMnemonic, passphraseBytes)
        val recipient = "0x3333333333333333333333333333333333333333"

        // Derive Web3j reference credentials directly from BIP-39/BIP-44 in test scope
        val bip39Seed = org.web3j.crypto.MnemonicUtils.generateSeed(safeMnemonic, passphrase)
        val master = org.web3j.crypto.Bip32ECKeyPair.generateKeyPair(bip39Seed)
        val path = intArrayOf(
            44 or org.web3j.crypto.Bip32ECKeyPair.HARDENED_BIT,
            60 or org.web3j.crypto.Bip32ECKeyPair.HARDENED_BIT,
            0 or org.web3j.crypto.Bip32ECKeyPair.HARDENED_BIT,
            0,
            0
        )
        val refCreds = org.web3j.crypto.Credentials.create(org.web3j.crypto.Bip32ECKeyPair.deriveKeyPair(master, path))
        java.util.Arrays.fill(bip39Seed, 0.toByte())
        assertThrows(SecurityException::class.java) {
            EvmWalletEngine.credentials(safeMnemonic, passphrase)
        }

        // 1. Legacy type-0 tx with nullable optional fields ("data": null, "value": null, "chainId": null)
        val legacyJson = JSONObject()
            .put("from", expectedAddress)
            .put("to", recipient)
            .put("nonce", "0x3")
            .put("gas", "0x5208")
            .put("gasPrice", "0x4a817c800")
            .put("value", JSONObject.NULL)
            .put("data", JSONObject.NULL)
            .put("chainId", JSONObject.NULL)

        val signedLegacyHex = EvmWalletEngine.signTransaction(
            authReceipt = SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
            seedPhrase = safeMnemonic,
            network = network,
            tx = legacyJson,
            passphraseBytes = passphraseBytes
        )
        val refLegacyRaw = RawTransaction.createTransaction(
            BigInteger.valueOf(3L),
            BigInteger.valueOf(20_000_000_000L),
            BigInteger.valueOf(21_000L),
            recipient,
            BigInteger.ZERO,
            "0x"
        )
        val refLegacyHex = org.web3j.utils.Numeric.toHexString(
            org.web3j.crypto.TransactionEncoder.signMessage(refLegacyRaw, network.chainId, refCreds)
        )
        assertEquals(refLegacyHex, signedLegacyHex)

        val decodedLegacy = org.web3j.crypto.TransactionDecoder.decode(signedLegacyHex)
            as org.web3j.crypto.SignedRawTransaction
        assertEquals(expectedAddress.lowercase(), decodedLegacy.from.lowercase())

        // 2. EIP-1559 type-2 tx via encrypted AccountEntity (and blank seedPhrase + gasLimit alias)
        val kaspaId = CryptoUtils.deriveKaspaPublicIdentity(safeMnemonic, passphrase = passphrase)
        val account = AccountEntity(
            did = "did:key:z6MkuAuditEvmAccount",
            handle = "EVM Audit",
            kaspaAddress = kaspaId.kaspaAddress,
            peerId = "12D3KooWAudit",
            publicKeyHex = kaspaId.publicKeyHex,
            seedPhrase = safeMnemonic,
            accountType = "DECENTRALIZED_NATIVE"
        )
        val eip1559Json = JSONObject()
            .put("from", expectedAddress)
            .put("to", recipient)
            .put("nonce", "0x4")
            .put("gasLimit", "0x5208")
            .put("maxPriorityFeePerGas", "0x3b9aca00")
            .put("maxFeePerGas", "0x77359400")
            .put("value", "0x2386f26fc10000")
            .put("data", "")
            .put("type", "0x2")

        val signed1559Hex = EvmWalletEngine.signTransaction(
            authReceipt = SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
            seedPhrase = "",
            network = network,
            tx = eip1559Json,
            passphraseBytes = passphraseBytes,
            account = account
        )
        val ref1559Raw = RawTransaction.createTransaction(
            network.chainId,
            BigInteger.valueOf(4L),
            BigInteger.valueOf(21_000L),
            recipient,
            BigInteger("10000000000000000"),
            "0x",
            BigInteger.valueOf(1_000_000_000L),
            BigInteger.valueOf(2_000_000_000L)
        )
        val ref1559Hex = org.web3j.utils.Numeric.toHexString(
            org.web3j.crypto.TransactionEncoder.signMessage(ref1559Raw, network.chainId, refCreds)
        )
        assertEquals(ref1559Hex, signed1559Hex)

        val decoded1559 = org.web3j.crypto.TransactionDecoder.decode(signed1559Hex)
            as org.web3j.crypto.SignedRawTransaction
        assertTrue(decoded1559.type.isEip1559)
        assertEquals(expectedAddress.lowercase(), decoded1559.from.lowercase())
        val vInt = BigInteger(1, decoded1559.signatureData.v).toInt()
        assertTrue("Expected decoded EIP-1559 SignatureData.v in {27, 28}, got $vInt", vInt == 27 || vInt == 28)
        val rawBytes1559 = org.web3j.utils.Numeric.hexStringToByteArray(signed1559Hex)
        assertEquals(0x02.toByte(), rawBytes1559[0])
        val rlpRoot = org.web3j.rlp.RlpDecoder.decode(rawBytes1559.copyOfRange(1, rawBytes1559.size))
        val rlpItems = (rlpRoot.values[0] as org.web3j.rlp.RlpList).values
        val wireYParity = (rlpItems[9] as org.web3j.rlp.RlpString).asPositiveBigInteger().toInt()
        assertTrue("Expected wire-format EIP-1559 yParity in {0, 1}, got $wireYParity", wireYParity == 0 || wireYParity == 1)

        // 3. Legacy insecure account must be rejected even when calling EvmWalletEngine.signTransaction directly
        val legacyIdentity = CryptoUtils.deriveKaspaPublicIdentity(legacyVectorMnemonic)
        val legacyAccount = AccountEntity(
            did = "did:kaspa:legacy-evm",
            handle = "Legacy EVM",
            kaspaAddress = legacyIdentity.kaspaAddress,
            peerId = "peer-legacy-evm",
            publicKeyHex = legacyIdentity.publicKeyHex,
            seedPhrase = legacyVectorMnemonic,
            accountType = "LEGACY_INSECURE"
        )
        assertThrows(IllegalStateException::class.java) {
            EvmWalletEngine.signTransaction(
                authReceipt = SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                seedPhrase = "",
                network = network,
                tx = legacyJson.put("from", EvmWalletEngine.address(legacyVectorMnemonic)),
                account = legacyAccount
            )
        }
        passphraseBytes.fill(0)
    }

    @Test
    fun kaspaSignTransactionVerifiesAgainstDerivedIdentityAndPassphrase() {
        val safeMnemonic = CryptoUtils.generateMnemonic()
        val passphrase = "kaspa-audit-passphrase"
        val passBytes = passphrase.toByteArray(Charsets.UTF_8)
        val identity = CryptoUtils.deriveKaspaPublicIdentity(
            seedPhrase = safeMnemonic,
            prefix = "kaspatest",
            passphrase = passphrase
        )
        assertThrows(SecurityException::class.java) {
            CryptoUtils.signTransaction("""{"version":0}""", safeMnemonic, passphrase)
        }
        val senderScript = KaspaTransactionEngine.decodeAddressToScriptPublicKey(identity.kaspaAddress)
        val entry = KaspaTransactionEngine.KaspaUtxoEntry(10_000_000L, senderScript)
        val tx = KaspaTransactionEngine.KaspaTransaction(
            version = 0,
            inputs = listOf(
                KaspaTransactionEngine.KaspaTransactionInput(
                    KaspaTransactionEngine.KaspaOutpoint("aa".repeat(32), 0L)
                )
            ),
            outputs = listOf(KaspaTransactionEngine.KaspaTransactionOutput(9_900_000L, senderScript))
        )
        val reviewHash = KaspaTransactionEngine.computeReviewHash(tx, listOf(entry))
        CryptoUtils.withEphemeralKaspaSignerBytes(
            seedPhrase = safeMnemonic,
            prefix = "kaspatest",
            passphraseBytes = passBytes,
            expectedPublicKeyHex = identity.publicKeyHex
        ) { signer ->
            SigningAuthorizationManager.withTicket(
                receipt = SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                opType = SigningAuthorizationManager.OperationType.KASPA_TX,
                walletIdentity = signer.publicKeyHex,
                networkId = "kaspatest",
                reviewHash = reviewHash
            ) { ticket ->
                KaspaTransactionEngine.signTransactionAuthorized(tx, listOf(entry), signer, ticket, "kaspatest")
            }
        }
        val sigHex = tx.inputs[0].signatureScript.substring(2, 130)
        val sighash = KaspaTransactionEngine.calcSchnorrSignatureHash(tx, 0, KaspaTransactionEngine.SIGHASH_ALL, entry)
        assertTrue(CryptoUtils.verifySchnorrSignature(sigHex, sighash, identity.publicKeyBytes))

        val wrongIdentity = CryptoUtils.deriveKaspaPublicIdentity(
            seedPhrase = safeMnemonic,
            prefix = "kaspatest",
            passphrase = ""
        )
        assertFalse(CryptoUtils.verifySchnorrSignature(sigHex, sighash, wrongIdentity.publicKeyBytes))
        passBytes.fill(0)
    }

    @Test
    fun keystoreCiphertextRecognitionAndFailClosedNativeSignerCheckWork() {
        assertTrue(CryptoUtils.isHardwareKeystoreCiphertext("hw1:abc"))
        assertTrue(CryptoUtils.isHardwareKeystoreCiphertext("hw2:abc"))
        assertTrue(CryptoUtils.isHardwareKeystoreCiphertext("hw2a:abc"))
        assertFalse(CryptoUtils.isHardwareKeystoreCiphertext("plain words here"))
        assertFalse(CryptoUtils.isHardwareKeystoreCiphertext("hws1:site"))

        val mnemonic = CryptoUtils.generateMnemonic()
        val encrypted = CryptoUtils.encryptAes256(mnemonic, keyPhrase = "recovery-passphrase")
        val decrypted = CryptoUtils.decryptAes256(encrypted, keyPhrase = "recovery-passphrase")
        assertEquals(mnemonic, decrypted)

        if (!com.example.network.NativeWalletSignerLibrary.isLoaded) {
            assertThrows(IllegalStateException::class.java) {
                com.example.network.NativeWalletSignerLibrary.requireLoaded("unit-test check")
            }
        }
    }
}

