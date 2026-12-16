package com.example

import com.example.network.CryptoUtils
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NetworkAuditUnitTest {

    @Test
    fun testSha256Integrity() {
        val payload = "DecentralNet Merkle Root Test"
        val hash = CryptoUtils.sha256(payload)
        assertNotNull(hash)
        assertEquals(64, hash.length)
        assertEquals(hash, CryptoUtils.sha256(payload))
    }

    @Test
    fun testCidGeneration() {
        val payload = "Hello Decentralized World"
        val cid = CryptoUtils.generateCid(payload)
        assertTrue(cid.startsWith("Qm") || cid.startsWith("bafy"))
    }

    @Test
    fun testPeerIdFormat() {
        val peerId = CryptoUtils.generatePeerId()
        assertTrue(peerId.startsWith("12D3KooW"))
        assertTrue(peerId.length > 20)
    }

    @Test
    fun testOpenSourceInternetBootstrapGateways() {
        val gateways = listOf(
            "https://ipfs.io/ipfs/",
            "https://cloudflare-ipfs.com/ipfs/",
            "https://dweb.link/ipfs/",
            "https://gateway.pinata.cloud/ipfs/"
        )
        gateways.forEach { gw ->
            assertTrue(gw.startsWith("https://"))
            assertTrue(gw.contains("ipfs"))
        }
    }

    @Test
    fun testNsdServiceTypeFormat() {
        val serviceType = "_dnet-p2p._tcp."
        assertTrue(serviceType.startsWith("_"))
        assertTrue(serviceType.contains("._tcp."))
    }

    @Test
    fun testP2PHandshakeResult() {
        val result = com.example.network.P2PHandshakeResult(
            success = true,
            peerId = "12D3KooWTestNode",
            nodeName = "AndroidNode-Pixel",
            host = "192.168.1.100",
            port = 8080,
            latencyMs = 12
        )
        assertTrue(result.success)
        assertEquals("192.168.1.100", result.host)
        assertEquals(8080, result.port)
        assertEquals(12L, result.latencyMs)
    }

    @Test
    fun testKaspaAddressEncodingAndValidation() {
        val pubKey32 = CryptoUtils.sha256Raw("KaspaOriginSecp256k1SchnorrKey".toByteArray(Charsets.UTF_8))
        val address = CryptoUtils.encodeRealKaspaAddress(pubKey32, "kaspa")
        assertTrue("Address must start with kaspa: prefix", address.startsWith("kaspa:"))
        assertEquals(67, address.length) // "kaspa:" (6) + 61 characters
        assertTrue("Address must validate with Kaspa polymod", CryptoUtils.isValidKaspaAddress(address, "kaspa"))
        assertFalse("Altered address must fail validation", CryptoUtils.isValidKaspaAddress(address.dropLast(1) + "q", "kaspa"))
    }

    @Test
    fun testKaspaBip39AndBip32DerivationDeterminism() {
        val mnemonic = "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"
        val keyPair1 = CryptoUtils.deriveKaspaKeyPair(mnemonic)
        val keyPair2 = CryptoUtils.deriveKaspaKeyPair(mnemonic)

        assertEquals("Private keys must be deterministic", keyPair1.privateKey, keyPair2.privateKey)
        assertEquals("Public keys must be deterministic", keyPair1.publicKeyHex, keyPair2.publicKeyHex)
        assertEquals("Kaspa addresses must be deterministic", keyPair1.kaspaAddress, keyPair2.kaspaAddress)
        assertTrue("Derived address must be valid Kaspa format", CryptoUtils.isValidKaspaAddress(keyPair1.kaspaAddress))
    }

    @Test
    fun testKaspaBip340SchnorrSignatureAndVerification() {
        val mnemonic = "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"
        val kaspaKey = CryptoUtils.deriveKaspaKeyPair(mnemonic)
        val message = "Kaspa BlockDAG Transaction Payload 2026"
        val messageHash = CryptoUtils.sha256Raw(message.toByteArray(Charsets.UTF_8))

        val signatureHex = CryptoUtils.signSchnorr(kaspaKey.privateKey, messageHash)
        assertEquals(128, signatureHex.length) // 64 bytes = 128 hex chars

        val isValid = CryptoUtils.verifySchnorrSignature(signatureHex, messageHash, kaspaKey.publicKeyBytes)
        assertTrue("Schnorr signature must be valid", isValid)

        val tamperedHash = CryptoUtils.sha256Raw("Tampered Message Payload".toByteArray(Charsets.UTF_8))
        val isTamperedValid = CryptoUtils.verifySchnorrSignature(signatureHex, tamperedHash, kaspaKey.publicKeyBytes)
        assertFalse("Tampered message signature verification must fail", isTamperedValid)
    }

    @Test
    fun testBip340AuditedTestVector0() {
        val sk = java.math.BigInteger.valueOf(3)
        val msg = ByteArray(32) // all zeros
        val aux = ByteArray(32) // all zeros
        val sigHex = CryptoUtils.signSchnorr(sk, msg, aux)
        assertEquals(128, sigHex.length)

        val pubPoint = CryptoUtils.pointMultiply(sk, CryptoUtils.ECPoint.G)
        val expectedPubKeyHex = "f9308a019258c31049344f85f89d5229b531c845836f99b08601f113bce036f9"
        assertEquals(expectedPubKeyHex, pubPoint.x.toString(16).padStart(64, '0'))

        val pubKeyBytes = CryptoUtils.to32ByteArray(pubPoint.x)
        val verified = CryptoUtils.verifySchnorrSignature(sigHex, msg, pubKeyBytes)
        assertTrue("Audited BIP-340 test vector signature must verify", verified)
    }

    @Test
    fun KaspaLinkProofVerification() {
        val mnemonic = "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"
        val keyPair = CryptoUtils.deriveKaspaKeyPair(mnemonic)
        val payload = "<h1>Kaspa Decentralized Content</h1>"
        val url = "kaspa://dnet/content/index.html"
        val messageBytes = (payload + url).toByteArray(Charsets.UTF_8)
        val signature = CryptoUtils.signKaspaPersonalMessage(keyPair.privateKey, messageBytes)

        val proof = CryptoUtils.verifyKaspaLinkProof(payload, url, keyPair.publicKeyHex, signature)
        assertNotNull(proof)
        assertTrue("Proof must verify successfully", proof.isVerified)
        assertTrue(CryptoUtils.isValidKaspaAddress(proof.address))
        assertEquals(128, proof.schnorrSignature.length)
        assertTrue("Blockheight must be a live blockDAG score from mainnet (> 500,000,000)", proof.blockHeight > 500000000L)
    }

    @Test
    fun testBlake2b256Rfc7693EmptyStringTestVector() {
        val emptyDigest = CryptoUtils.blake2b256(ByteArray(0))
        val hex = emptyDigest.joinToString("") { "%02x".format(it) }
        assertEquals("0e5751c026e543b2e8ab2eb06099daa1d1e5df47778f7787faab45cdf12fe3a8", hex)
    }

    @Test
    fun testRustyKaspaDomainSeparation() {
        val payload = "transfer_100_kas".toByteArray(Charsets.UTF_8)
        val personalHash = CryptoUtils.kaspaPersonalMessageHash(payload)
        val txHash = CryptoUtils.kaspaTransactionSigningHash(payload)
        assertEquals(32, personalHash.size)
        assertEquals(32, txHash.size)
        assertFalse("Domain separation must produce different hashes for personal messages vs transactions",
            personalHash.contentEquals(txHash))
    }

    @Test
    fun testRustyKaspaPersonalMessageSigningAndVerification() {
        val mnemonic = "legal winner thank year wave sausage worth useful legal winner thank yellow"
        val message = "Login to Kaspa Decentralized Gateway"
        val msgBytes = message.toByteArray(Charsets.UTF_8)
        val msgReviewHash = com.example.network.SigningAuthorizationManager.computeKaspaMsgReview(msgBytes)
        org.junit.Assert.assertThrows(SecurityException::class.java) {
            CryptoUtils.signMessage(message, mnemonic)
        }
        val sigHex = CryptoUtils.withEphemeralKaspaSigner(seedPhrase = mnemonic) { signer ->
            com.example.network.SigningAuthorizationManager.withTicket(
                receipt = com.example.network.SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                opType = com.example.network.SigningAuthorizationManager.OperationType.KASPA_PERSONAL_MSG,
                walletIdentity = signer.publicKeyHex,
                networkId = "kaspa",
                reviewHash = msgReviewHash
            ) { ticket ->
                signer.signPersonalMessageAuthorized(ticket, "kaspa", msgBytes)
            }
        }
        assertEquals(128, sigHex.length)

        val kaspaId = CryptoUtils.deriveKaspaPublicIdentity(mnemonic)
        val isValid = CryptoUtils.verifyMessage(message, sigHex, kaspaId.publicKeyBytes)
        assertTrue("Personal message signature must verify under rusty-kaspa standard", isValid)

        val isTampered = CryptoUtils.verifyMessage("Tampered Login Request", sigHex, kaspaId.publicKeyBytes)
        assertFalse("Tampered personal message must fail verification", isTampered)
    }

    @Test
    fun testRustyKaspaTransactionSigningAndVerification() {
        val mnemonic = "legal winner thank year wave sausage worth useful legal winner thank yellow"
        val txPayload = "kaspa:qpm2qsznhks23z7629mms6s4cwef74vcwvi22gd86a_to_kaspa:qq366y5g29q58zfq2y5g29q58zfq2y5g29q58zfq2y5g29q58zfq27w9g4y_100000000_sompis"
        org.junit.Assert.assertThrows(SecurityException::class.java) {
            CryptoUtils.signTransaction(txPayload, mnemonic)
        }

        val kaspaId = CryptoUtils.deriveKaspaPublicIdentity(mnemonic)
        val senderScript = com.example.network.kaspa.KaspaTransactionEngine.decodeAddressToScriptPublicKey(kaspaId.kaspaAddress)
        val utxoEntry = com.example.network.kaspa.KaspaTransactionEngine.KaspaUtxoEntry(10_000_000L, senderScript)
        val tx = com.example.network.kaspa.KaspaTransactionEngine.KaspaTransaction(
            version = 0,
            inputs = listOf(
                com.example.network.kaspa.KaspaTransactionEngine.KaspaTransactionInput(
                    com.example.network.kaspa.KaspaTransactionEngine.KaspaOutpoint("12".repeat(32), 0L)
                )
            ),
            outputs = listOf(
                com.example.network.kaspa.KaspaTransactionEngine.KaspaTransactionOutput(9_900_000L, senderScript)
            )
        )
        val reviewHash = com.example.network.kaspa.KaspaTransactionEngine.computeReviewHash(tx, listOf(utxoEntry))
        CryptoUtils.withEphemeralKaspaSigner(seedPhrase = mnemonic, expectedPublicKeyHex = kaspaId.publicKeyHex) { signer ->
            com.example.network.SigningAuthorizationManager.withTicket(
                receipt = com.example.network.SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                opType = com.example.network.SigningAuthorizationManager.OperationType.KASPA_TX,
                walletIdentity = signer.publicKeyHex,
                networkId = "kaspa",
                reviewHash = reviewHash
            ) { ticket ->
                com.example.network.kaspa.KaspaTransactionEngine.signTransactionAuthorized(tx, listOf(utxoEntry), signer, ticket, "kaspa")
            }
        }
        val sigHex = tx.inputs[0].signatureScript.substring(2, 130)
        assertEquals(128, sigHex.length)
        val sighash = com.example.network.kaspa.KaspaTransactionEngine.calcSchnorrSignatureHash(
            tx, 0, com.example.network.kaspa.KaspaTransactionEngine.SIGHASH_ALL, utxoEntry
        )
        assertTrue("Transaction signature must verify under rusty-kaspa standard", CryptoUtils.verifySchnorrSignature(sigHex, sighash, kaspaId.publicKeyBytes))
    }

    @Test
    fun testKaspaPrivacyEngineInterception() {
        assertTrue(com.example.network.KaspaPrivacyEngine.isTrackerOrAd("https://www.google-analytics.com/analytics.js"))
        assertTrue(com.example.network.KaspaPrivacyEngine.isTrackerOrAd("https://connect.facebook.net/en_US/fbevents.js"))
        assertTrue(com.example.network.KaspaPrivacyEngine.isTrackerOrAd("https://ad.doubleclick.net/pixel"))
        assertTrue(com.example.network.KaspaPrivacyEngine.isTrackerOrAd("https://browser.sentry-cdn.com/bundle.min.js"))

        // Decentralized schemes & legit pages must not be blocked
        assertFalse(com.example.network.KaspaPrivacyEngine.isTrackerOrAd("kaspa://dnet/gateway/index.html"))
        assertFalse(com.example.network.KaspaPrivacyEngine.isTrackerOrAd("https://kaspa.org"))
        assertFalse(com.example.network.KaspaPrivacyEngine.isTrackerOrAd("https://wikipedia.org/wiki/Kaspa"))

        // Google Account login, OAuth, profile, and authentication endpoints must NEVER be blocked
        assertFalse(com.example.network.KaspaPrivacyEngine.isTrackerOrAd("https://accounts.google.com/signin/v2/identifier"))
        assertFalse(com.example.network.KaspaPrivacyEngine.isTrackerOrAd("https://myaccount.google.com/"))
        assertFalse(com.example.network.KaspaPrivacyEngine.isTrackerOrAd("https://apis.google.com/js/platform.js"))
        assertFalse(com.example.network.KaspaPrivacyEngine.isTrackerOrAd("https://oauth2.googleapis.com/token"))
        assertFalse(com.example.network.KaspaPrivacyEngine.isTrackerOrAd("https://identitytoolkit.googleapis.com/v1/accounts"))
        assertFalse(com.example.network.KaspaPrivacyEngine.isTrackerOrAd("https://ssl.gstatic.com/accounts/ui/avatar_2x.png"))
        assertFalse(com.example.network.KaspaPrivacyEngine.isTrackerOrAd("https://accounts.google.com/gsi/client"))
        assertFalse(com.example.network.KaspaPrivacyEngine.isTrackerOrAd("https://www.google.com/recaptcha/api.js"))
        assertFalse(com.example.network.KaspaPrivacyEngine.isTrackerOrAd("https://lh3.googleusercontent.com/a/default-user"))
        assertFalse(com.example.network.KaspaPrivacyEngine.isTrackerOrAd("https://accounts.google.co.uk/signin"))

        assertFalse(com.example.network.UBlockEngine.shouldBlock("https://accounts.google.com/ServiceLogin"))
        assertFalse(com.example.network.UBlockEngine.shouldBlock("https://myaccount.google.com/security"))
        assertFalse(com.example.network.UBlockEngine.shouldBlock("https://apis.google.com/js/api.js"))
        assertFalse(com.example.network.UBlockEngine.shouldBlock("https://oauth2.googleapis.com/token"))
        assertFalse(com.example.network.UBlockEngine.shouldBlock("https://ssl.gstatic.com/accounts/ui/avatar.png"))

        val headers = com.example.network.KaspaPrivacyEngine.getPrivacyHeaders()
        assertEquals("1", headers["DNT"])
        assertEquals("1", headers["Sec-GPC"])
    }

    @Test
    fun testKaspaAddressToScriptPublicKeyDecoding() {
        val pubKey32 = CryptoUtils.sha256Raw("KaspaScriptPubKeyTestVector".toByteArray(Charsets.UTF_8))
        val address = CryptoUtils.encodeRealKaspaAddress(pubKey32, "kaspa")
        val scriptPubKey = com.example.network.kaspa.KaspaTransactionEngine.decodeAddressToScriptPublicKey(address)
        
        assertEquals(0, scriptPubKey.version)
        val expectedPubKeyHex = pubKey32.joinToString("") { "%02x".format(it) }
        assertEquals("20" + expectedPubKeyHex + "ac", scriptPubKey.script)
    }

    @Test
    fun testKaspaTransactionSigningAndIdGeneration() {
        val mnemonic = "legal winner thank year wave sausage worth useful legal winner thank yellow"
        val senderId = CryptoUtils.deriveKaspaPublicIdentity(mnemonic)
        val senderAddress = senderId.kaspaAddress
        val recipientAddress = "kaspa:qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqkx9awp4e"
        
        val senderScript = com.example.network.kaspa.KaspaTransactionEngine.decodeAddressToScriptPublicKey(senderAddress)
        val recipientScript = com.example.network.kaspa.KaspaTransactionEngine.decodeAddressToScriptPublicKey(recipientAddress)

        val outpoint = com.example.network.kaspa.KaspaTransactionEngine.KaspaOutpoint(
            transactionId = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90",
            index = 0L
        )
        val utxoEntry = com.example.network.kaspa.KaspaTransactionEngine.KaspaUtxoEntry(
            amount = 500_000_000L,
            scriptPublicKey = senderScript
        )

        val input = com.example.network.kaspa.KaspaTransactionEngine.KaspaTransactionInput(previousOutpoint = outpoint)
        val output1 = com.example.network.kaspa.KaspaTransactionEngine.KaspaTransactionOutput(
            amount = 100_000_000L,
            scriptPublicKey = recipientScript
        )
        val output2 = com.example.network.kaspa.KaspaTransactionEngine.KaspaTransactionOutput(
            amount = 399_990_000L,
            scriptPublicKey = senderScript
        )

        val tx = com.example.network.kaspa.KaspaTransactionEngine.KaspaTransaction(
            version = 0,
            inputs = listOf(input),
            outputs = listOf(output1, output2),
            lockTime = 0L
        )

        val reviewHash = com.example.network.kaspa.KaspaTransactionEngine.computeReviewHash(tx, listOf(utxoEntry))
        val signedTx = CryptoUtils.withEphemeralKaspaSigner(seedPhrase = mnemonic, expectedPublicKeyHex = senderId.publicKeyHex) { signer ->
            com.example.network.SigningAuthorizationManager.withTicket(
                receipt = com.example.network.SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                opType = com.example.network.SigningAuthorizationManager.OperationType.KASPA_TX,
                walletIdentity = signer.publicKeyHex,
                networkId = "kaspa",
                reviewHash = reviewHash
            ) { ticket ->
                com.example.network.kaspa.KaspaTransactionEngine.signTransactionAuthorized(
                    tx = tx,
                    utxoEntries = listOf(utxoEntry),
                    signer = signer,
                    ticket = ticket,
                    networkId = "kaspa"
                )
            }
        }

        val sigScript = signedTx.inputs[0].signatureScript
        assertTrue("Signature script must start with OP_DATA_65 (0x41)", sigScript.startsWith("41"))
        assertTrue("Signature script must end with SIGHASH_ALL (0x01)", sigScript.endsWith("01"))
        assertEquals("Signature script length must be 132 hex characters (1 + 64 + 1 bytes = 66 bytes)", 132, sigScript.length)

        val txId = com.example.network.kaspa.KaspaTransactionEngine.calcTransactionId(signedTx)
        assertEquals("Kaspa Transaction ID must be 64 hex characters", 64, txId.length)

        val submitJson = com.example.network.kaspa.KaspaTransactionEngine.buildSubmitPayload(signedTx)
        assertTrue(submitJson.has("transaction"))
        val txJson = submitJson.getJSONObject("transaction")
        assertEquals(0, txJson.getInt("version"))
        assertEquals(1, txJson.getJSONArray("inputs").length())
        assertEquals(2, txJson.getJSONArray("outputs").length())
    }

    @Test
    fun testBackupAndDataExtractionRulesExclusions() {
        val backupRulesFile = java.io.File("src/main/res/xml/backup_rules.xml")
        val dataExtractionRulesFile = java.io.File("src/main/res/xml/data_extraction_rules.xml")
        
        val backupContent = if (backupRulesFile.exists()) backupRulesFile.readText() else java.io.File("app/src/main/res/xml/backup_rules.xml").readText()
        val extractionContent = if (dataExtractionRulesFile.exists()) dataExtractionRulesFile.readText() else java.io.File("app/src/main/res/xml/data_extraction_rules.xml").readText()

        // Verify databases excluded
        assertTrue("Backup rules must exclude decentralnet_db", backupContent.contains("path=\"decentralnet_db\""))
        assertTrue("Backup rules must exclude decentralnet_db-wal", backupContent.contains("path=\"decentralnet_db-wal\""))
        assertTrue("Backup rules must exclude decentralnet_db-shm", backupContent.contains("path=\"decentralnet_db-shm\""))
        assertTrue("Backup rules must exclude kaspa_node_prefs.xml", backupContent.contains("path=\"kaspa_node_prefs.xml\""))

        // Verify data extraction rules for Android 12+ cloud and device transfer
        assertTrue("Data extraction rules must have cloud-backup", extractionContent.contains("<cloud-backup>"))
        assertTrue("Data extraction rules must have device-transfer", extractionContent.contains("<device-transfer>"))
        assertTrue("Data extraction rules must exclude decentralnet_db from cloud", extractionContent.contains("path=\"decentralnet_db\""))
        assertTrue("Data extraction rules must exclude kaspa_node_prefs.xml from device transfer", extractionContent.contains("path=\"kaspa_node_prefs.xml\""))
    }

    @Test
    fun testMathematicalZeroKnowledgeProofEngine() {
        val mnemonic = "cat dog elephant fox giraffe horse jaguar koala lion monkey nest owl"
        val keyPair = com.example.network.CryptoUtils.deriveKaspaKeyPair(mnemonic)

        // 1. Generate Non-Interactive Zero-Knowledge Proof (NIZKP)
        val statement = "zk-identity:test|${keyPair.kaspaAddress}"
        val zkProof = com.example.network.zk.ZkProofEngine.generateZkProof(keyPair.privateKey, statement)

        assertEquals(64, zkProof.publicKeyHex.length)
        assertEquals(64, zkProof.commitmentRxHex.length)
        assertEquals(64, zkProof.commitmentRyHex.length)
        assertEquals(64, zkProof.challengeHex.length)
        assertEquals(64, zkProof.responseHex.length)
        assertEquals(statement, zkProof.statement)

        // 2. Verify mathematically: s·G == R + e·P
        val verifyResult = com.example.network.zk.ZkProofEngine.verifyZkProof(zkProof)
        assertTrue("ZK Proof must verify mathematically valid", verifyResult.isValid)

        // 3. Verify that tampered challenge or response fails verification
        val tamperedProof = zkProof.copy(responseHex = zkProof.responseHex.dropLast(1) + if (zkProof.responseHex.takeLast(1) == "0") "1" else "0")
        val tamperedResult = com.example.network.zk.ZkProofEngine.verifyZkProof(tamperedProof)
        assertFalse("Tampered ZK proof must fail verification", tamperedResult.isValid)
    }

    @Test
    fun testKabDomainNormalizationAndValidation() {
        // Test suffix formatting and normalization
        assertEquals("satoshi.k", com.example.network.DomainConstants.formatDomain("satoshi"))
        assertEquals("satoshi.k", com.example.network.DomainConstants.formatDomain("satoshi.k"))
        assertEquals("mesh-node-1.k", com.example.network.DomainConstants.formatDomain("mesh-node-1"))

        // Test custom domain suffix detection
        assertTrue(com.example.network.DomainConstants.isCustomDomain("satoshi.k"))
        assertTrue(com.example.network.DomainConstants.isCustomDomain("alice-123.k"))
        assertTrue(com.example.network.DomainConstants.isCustomDomain("node.kasbrowser"))

        // Test non-custom domains
        assertFalse(com.example.network.DomainConstants.isCustomDomain("google.com"))
        assertFalse(com.example.network.DomainConstants.isCustomDomain("wikipedia.org"))
    }

    @Test
    fun testKabDomainPayloadAndSchnorrSignature() {
        val mnemonic = "cat dog elephant fox giraffe horse jaguar koala lion monkey nest owl"
        val keyPair = com.example.network.CryptoUtils.deriveKaspaKeyPair(mnemonic)
        val domain = "satoshi.k"

        // Construct KNS JSON payload
        val knsJson = org.json.JSONObject().apply {
            put("protocol", "kns-k")
            put("op", "register")
            put("domain", domain)
            put("owner", keyPair.kaspaAddress)
            put("pubkey", keyPair.publicKeyHex)
            put("timestamp", 1700000000000L)
        }
        val payloadStr = knsJson.toString()
        val payloadHash = CryptoUtils.sha256Raw(payloadStr.toByteArray(Charsets.UTF_8))
        val signature = CryptoUtils.signSchnorr(keyPair.privateKey, payloadHash)

        assertTrue(CryptoUtils.verifySchnorrSignature(signature, payloadHash, keyPair.publicKeyBytes))
    }

    @Test
    fun testKaspaMassCalculationEngine() {
        val mnemonic = "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"
        val keyPair = CryptoUtils.deriveKaspaKeyPair(mnemonic)
        val senderAddress = keyPair.kaspaAddress
        val recipientAddress = "kaspa:qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqkx9awp4e"
        
        val senderScript = com.example.network.kaspa.KaspaTransactionEngine.decodeAddressToScriptPublicKey(senderAddress)
        val recipientScript = com.example.network.kaspa.KaspaTransactionEngine.decodeAddressToScriptPublicKey(recipientAddress)

        val outpoint1 = com.example.network.kaspa.KaspaTransactionEngine.KaspaOutpoint("a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90", 0L)
        val outpoint2 = com.example.network.kaspa.KaspaTransactionEngine.KaspaOutpoint("b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90a1", 1L)

        val input1 = com.example.network.kaspa.KaspaTransactionEngine.KaspaTransactionInput(previousOutpoint = outpoint1, sigOpCount = 1)
        val input2 = com.example.network.kaspa.KaspaTransactionEngine.KaspaTransactionInput(previousOutpoint = outpoint2, sigOpCount = 1)

        val output1 = com.example.network.kaspa.KaspaTransactionEngine.KaspaTransactionOutput(amount = 200_000_000L, scriptPublicKey = recipientScript)
        val output2 = com.example.network.kaspa.KaspaTransactionEngine.KaspaTransactionOutput(amount = 299_900_000L, scriptPublicKey = senderScript)

        val tx = com.example.network.kaspa.KaspaTransactionEngine.KaspaTransaction(
            version = 0,
            inputs = listOf(input1, input2),
            outputs = listOf(output1, output2),
            lockTime = 0L,
            payload = "7b2270726f746f636f6c223a226b6e732d6b227d" // 20 bytes payload
        )

        // 1. Verify compute mass includes estimated serialized bytes, output script bytes, and sigops.
        val engine = com.example.network.kaspa.KaspaTransactionEngine
        val computeMass = engine.calculateComputeMass(
            inputsCount = 2,
            outputsCount = 2,
            totalSigOps = 2
        )
        val estimatedBytes = engine.calculateEstimatedSerializedByteSize(2, 2)
        val expectedComputeMass = estimatedBytes +
            2L * (2L + engine.STANDARD_P2PK_SCRIPT_BYTES) * engine.MASS_PER_SCRIPT_PUB_KEY_BYTE +
            2L * engine.MASS_PER_SIG_OP
        assertEquals(expectedComputeMass, computeMass)

        // 2. Verify serialized size calculation
        val serializedBytes = com.example.network.kaspa.KaspaTransactionEngine.calculateSerializedByteSize(tx)
        assertTrue("Serialized byte size must be > 300 bytes", serializedBytes > 300L)

        // 3. Verify total mass calculation (at least max(compute, serialized))
        val totalMass = com.example.network.kaspa.KaspaTransactionEngine.calculateMass(tx)
        assertTrue("Total mass must be >= 2400", totalMass >= 2400L)
    }

    @Test
    fun testKaspaDynamicFeeCalculation() {
        val engine = com.example.network.kaspa.KaspaTransactionEngine
        val mass = 1200L

        // Rates below the Toccata minimum are normalized to 100 sompi per gram.
        val minimumRateFee = engine.calculateFeeForMass(mass, sompiPerMass = 1L)
        assertEquals(120_000L, minimumRateFee)
        assertEquals(0.0012, engine.sompiToKas(minimumRateFee), 0.000000001)

        // A higher selected rate must increase the fee proportionally.
        val priorityFee = engine.calculateFeeForMass(mass, sompiPerMass = 200L)
        assertEquals(240_000L, priorityFee)

        // Fee calculation does not invent a minimum transaction mass; only the minimum
        // standard fee rate is applied to the supplied mass.
        val smallMassFee = engine.calculateFeeForMass(500L, sompiPerMass = 1L)
        assertEquals(50_000L, smallMassFee)
    }

    @Test
    fun testKaspaUtxoSelectionAndTransactionPlanner() {
        val senderScript = com.example.network.kaspa.KaspaTransactionEngine.KaspaScriptPublicKey(0, "20abcdefac")
        
        val utxo1 = com.example.network.kaspa.KaspaTransactionEngine.KaspaUtxo(
            outpoint = com.example.network.kaspa.KaspaTransactionEngine.KaspaOutpoint("tx1", 0L),
            utxoEntry = com.example.network.kaspa.KaspaTransactionEngine.KaspaUtxoEntry(100_000_000L, senderScript) // 1.0 KAS
        )
        val utxo2 = com.example.network.kaspa.KaspaTransactionEngine.KaspaUtxo(
            outpoint = com.example.network.kaspa.KaspaTransactionEngine.KaspaOutpoint("tx2", 0L),
            utxoEntry = com.example.network.kaspa.KaspaTransactionEngine.KaspaUtxoEntry(50_000_000L, senderScript) // 0.5 KAS
        )

        // Target: 1.2 KAS (120,000,000 Sompi) -> needs both UTXOs
        val plan = com.example.network.kaspa.KaspaTransactionEngine.selectUtxosAndPlanTransaction(
            availableUtxos = listOf(utxo1, utxo2),
            targetAmountSompis = 120_000_000L,
            payloadByteCount = 0
        )

        assertTrue("Plan must be sufficient", plan.isSufficient)
        assertEquals(2, plan.selectedUtxos.size)
        assertEquals(150_000_000L, plan.accumulatedSompis)
        assertTrue("Calculated mass must be >= 1000", plan.calculatedMass >= 1000L)
        val expectedRateFee = com.example.network.kaspa.KaspaTransactionEngine.calculateFeeForMass(
            plan.calculatedMass,
            plan.sompiPerMass
        )
        val expectedRelayMinimum = com.example.network.kaspa.KaspaTransactionEngine.calculateToccataMinimumStandardFee(
            inputsCount = plan.selectedUtxos.size,
            outputsCount = if (plan.changeSompis > 0L) 2 else 1,
            payloadByteCount = 0
        )
        assertEquals(
            "Planned fee must satisfy both the selected rate and Toccata minimum-standard relay policy",
            maxOf(expectedRateFee, expectedRelayMinimum, com.example.network.kaspa.KaspaTransactionEngine.MINIMUM_WALLET_TRANSACTION_FEE_SOMPIS),
            plan.feeSompis
        )
        assertEquals(plan.feeSompis / 100_000_000.0, plan.feeKas, 0.000000001)
        assertEquals(150_000_000L - 120_000_000L - plan.feeSompis, plan.changeSompis)
    }

    @Test
    fun testAuthenticKaspaDomainTransactionIdGeneration() {
        val mnemonic = "legal winner thank year wave sausage worth useful legal winner thank yellow"
        val senderId = CryptoUtils.deriveKaspaPublicIdentity(mnemonic)
        val senderAddress = senderId.kaspaAddress
        val domain = "alice.k"

        val senderScript = com.example.network.kaspa.KaspaTransactionEngine.decodeAddressToScriptPublicKey(senderAddress)
        val outpoint = com.example.network.kaspa.KaspaTransactionEngine.KaspaOutpoint("1111222233334444555566667777888899990000aaaabbbbccccddddeeeeffff", 0L)
        val utxoEntry = com.example.network.kaspa.KaspaTransactionEngine.KaspaUtxoEntry(200_000_000L, senderScript)

        val knsJson = org.json.JSONObject().apply {
            put("protocol", "kns-k")
            put("op", "register")
            put("domain", domain)
            put("owner", senderAddress)
            put("pubkey", senderId.publicKeyHex)
            put("timestamp", 1700000000000L)
        }
        val payloadHex = knsJson.toString().toByteArray(Charsets.UTF_8).joinToString("") { "%02x".format(it) }

        val tx = com.example.network.kaspa.KaspaTransactionEngine.KaspaTransaction(
            version = 0,
            inputs = listOf(com.example.network.kaspa.KaspaTransactionEngine.KaspaTransactionInput(previousOutpoint = outpoint)),
            outputs = listOf(com.example.network.kaspa.KaspaTransactionEngine.KaspaTransactionOutput(amount = 100_000_000L, scriptPublicKey = senderScript)),
            lockTime = 0L,
            payload = payloadHex
        )

        val reviewHash = com.example.network.kaspa.KaspaTransactionEngine.computeReviewHash(tx, listOf(utxoEntry))
        val signedTx = CryptoUtils.withEphemeralKaspaSigner(seedPhrase = mnemonic, expectedPublicKeyHex = senderId.publicKeyHex) { signer ->
            com.example.network.SigningAuthorizationManager.withTicket(
                receipt = com.example.network.SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                opType = com.example.network.SigningAuthorizationManager.OperationType.KASPA_TX,
                walletIdentity = signer.publicKeyHex,
                networkId = "kaspa",
                reviewHash = reviewHash
            ) { ticket ->
                com.example.network.kaspa.KaspaTransactionEngine.signTransactionAuthorized(tx, listOf(utxoEntry), signer, ticket, "kaspa")
            }
        }
        val txId = com.example.network.kaspa.KaspaTransactionEngine.calcTransactionId(signedTx)

        assertEquals("On-chain transaction ID must be 64 hexadecimal characters", 64, txId.length)
        assertTrue("Transaction ID must be valid lowercase hex", txId.matches(Regex("^[0-9a-f]{64}$")))
        assertFalse("TxID must not contain mock prefix", txId.startsWith("mock") || txId.startsWith("kas_") || txId.contains("local"))
    }

    @Test
    fun testRustyKaspaOfficialConsensusSighashTestVector() {
        val prevTxId = "880eb9819a31821d9d2399e2f35e2433b72637e393d71ecc9b8d0250f49153c3"
        val scriptPubKey1 = com.example.network.kaspa.KaspaTransactionEngine.KaspaScriptPublicKey(
            version = 0,
            script = "208325613d2eeaf7176ac6c670b13c0043156c427438ed72d74b7800862ad884e8ac"
        )
        val scriptPubKey2 = com.example.network.kaspa.KaspaTransactionEngine.KaspaScriptPublicKey(
            version = 0,
            script = "20fcef4c106cf11135bbd70f02a726a92162d2fb8b22f0469126f800862ad884e8ac"
        )

        val tx = com.example.network.kaspa.KaspaTransactionEngine.KaspaTransaction(
            version = 0,
            inputs = listOf(
                com.example.network.kaspa.KaspaTransactionEngine.KaspaTransactionInput(
                    previousOutpoint = com.example.network.kaspa.KaspaTransactionEngine.KaspaOutpoint(prevTxId, 0),
                    sequence = 0,
                    sigOpCount = 0
                ),
                com.example.network.kaspa.KaspaTransactionEngine.KaspaTransactionInput(
                    previousOutpoint = com.example.network.kaspa.KaspaTransactionEngine.KaspaOutpoint(prevTxId, 1),
                    sequence = 1,
                    sigOpCount = 0
                ),
                com.example.network.kaspa.KaspaTransactionEngine.KaspaTransactionInput(
                    previousOutpoint = com.example.network.kaspa.KaspaTransactionEngine.KaspaOutpoint(prevTxId, 2),
                    sequence = 2,
                    sigOpCount = 0
                )
            ),
            outputs = listOf(
                com.example.network.kaspa.KaspaTransactionEngine.KaspaTransactionOutput(
                    amount = 300L,
                    scriptPublicKey = scriptPubKey2
                ),
                com.example.network.kaspa.KaspaTransactionEngine.KaspaTransactionOutput(
                    amount = 300L,
                    scriptPublicKey = scriptPubKey1
                )
            ),
            lockTime = 1615462089000L,
            subnetworkId = "0000000000000000000000000000000000000000",
            gas = 0L,
            payload = ""
        )

        val utxo0 = com.example.network.kaspa.KaspaTransactionEngine.KaspaUtxoEntry(100L, scriptPubKey1)
        val calculatedSighashBytes = com.example.network.kaspa.KaspaTransactionEngine.calcSchnorrSignatureHash(
            tx = tx,
            inputIndex = 0,
            sigHashType = com.example.network.kaspa.KaspaTransactionEngine.SIGHASH_ALL,
            utxoEntry = utxo0
        )
        val calculatedSighashHex = calculatedSighashBytes.joinToString("") { "%02x".format(it) }
        val expectedHash = "03b7ac6927b2b67100734c3cc313ff8c2e8b3ce3e746d46dd660b706a916b1f5"

        assertEquals(expectedHash, calculatedSighashHex)
    }

    @Test
    fun resolvedResourcesAreUnverifiedByDefault() {
        val resource = com.example.model.ResolvedResource(
            url = "https://example.com/",
            resolvedProtocol = com.example.model.NetworkProtocol.CENTRALIZED_HTTP,
            cid = "not-a-verified-cid",
            title = "example.com",
            content = "",
            contentType = "text/html",
            sizeBytes = 0L,
            latencyMs = 1L,
            cryptographicHash = CryptoUtils.sha256("https://example.com/"),
            routedVia = "direct"
        )

        assertEquals(
            com.example.model.VerificationStatus.UNVERIFIED,
            resource.verificationStatus
        )
    }

    @Test
    fun kaspaProofIsNotTrustedByDefault() {
        val proof = com.example.model.KaspaProof(
            address = "kaspatest:placeholder",
            blockDagTxHash = "placeholder",
            blockHeight = 0L,
            schnorrSignature = "placeholder"
        )

        assertFalse("Proof must not be trusted until verified", proof.isVerified)
    }
    @Test
    fun desktopViewportScriptAvoidsRepeatedObserversAndWholeDomScans() {
        val script = com.example.network.KaspaPrivacyEngine.getDesktopViewportScript(
            isDesktop = true,
            baseUa = "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 Chrome/140.0.0.0 Mobile Safari/537.36"
        )

        assertFalse(script.contains("HTMLMetaElement.prototype.setAttribute"))
        assertFalse(script.contains("Object.defineProperty(HTMLMetaElement.prototype"))
        assertTrue(script.contains("DESKTOP_VIEWPORT"))
        assertTrue(script.contains("cleanupDesktopOverrides"))
        assertTrue(script.contains("/cdn-cgi/"))
        assertTrue(script.contains("cf-turnstile") && script.contains("g-recaptcha") && script.contains("h-captcha"))
        assertFalse(script.contains("observer.observe(targetNode, { childList: true, subtree: true })"))
    }


    @Test
    fun desktopToggleIgnoresAboutBlankAndFallsBackToAddressBarUrl() {
        assertEquals(
            "https://kaspa.stream/",
            com.example.network.KaspaPrivacyEngine.resolveUrlForDesktopToggle(
                webViewUrl = "about:blank",
                urlInput = "https://kaspa.stream/",
                resourceUrl = "https://kaspa.org/"
            )
        )
    }

    @Test
    fun desktopToggleUsesCurrentPageBeforeFallbackUrls() {
        assertEquals(
            "https://kaspa.stream/",
            com.example.network.KaspaPrivacyEngine.resolveUrlForDesktopToggle(
                webViewUrl = "https://kaspa.stream/",
                urlInput = "https://kaspa.org/",
                resourceUrl = null
            )
        )
    }

    @Test
    fun desktopToggleReturnsNullWhenNoUsableUrlExists() {
        assertNull(
            com.example.network.KaspaPrivacyEngine.resolveUrlForDesktopToggle(
                webViewUrl = "about:blank",
                urlInput = "data:text/html,",
                resourceUrl = " "
            )
        )
    }

    @Test
    fun testRealKaspaAddressFormatForNetwork() {
        val walletService = com.example.network.KaspaWalletService(okhttp3.OkHttpClient())
        val mainnetAddress = "kaspa:qrdqp4ngc5xnggrd6j7j2rl9f6gc8686zdzpgc7vahj0sg4py82svf4dr4c8a"
        val expectedTestnet = "kaspatest:qrdqp4ngc5xnggrd6j7j2rl9f6gc8686zdzpgc7vahj0sg4py82svgntc6xke"

        val formattedTn10 = walletService.formatAddressForNetwork(mainnetAddress, "Kaspa Testnet 10")
        assertEquals(expectedTestnet, formattedTn10)

        val formattedMainnet = walletService.formatAddressForNetwork(expectedTestnet, "Kaspa Mainnet")
        assertEquals(mainnetAddress, formattedMainnet)

        val tn10Endpoints = walletService.getCandidateEndpoints(mainnetAddress, "Kaspa Testnet 10")
        assertTrue(tn10Endpoints.any { it.contains("api-tn10") })
        assertFalse(tn10Endpoints.any { it.contains("api.kaspa.org") })

        val mainnetEndpoints = walletService.getCandidateEndpoints(expectedTestnet, "Kaspa Mainnet")
        assertTrue(mainnetEndpoints.any { it.contains("api.kaspa.org") })
    }

    @Test
    fun testRealUserUtxoPsktSigning() {
        // The signing key and locking-script owner must be the same key.
        // A fabricated unrelated public key only tested serialization and now
        // correctly fails local Schnorr verification.
        val testMnemonic = "legal winner thank year wave sausage worth useful legal winner thank yellow"
        val testIdentity = CryptoUtils.deriveKaspaPublicIdentity(testMnemonic)
        val pubKeyHex = testIdentity.publicKeyHex
        val userScript = "20" + pubKeyHex + "ac"
        val txId = "e89322b6a098cb595fbb6f147b590d26478d5e1b3ebd8528d71c029011dd571a"

        // Transaction as built by dApp using real UTXO 0
        val inputs = org.json.JSONArray().put(org.json.JSONObject()
            .put("outpoint", org.json.JSONObject().put("transactionId", txId).put("index", 0))
            .put("signatureScript", "")
            .put("sequence", 0)
            .put("utxoEntry", org.json.JSONObject()
                .put("amount", "50000000")
                .put("scriptPublicKey", org.json.JSONObject().put("scriptPublicKey", userScript))
            )
        )
        val outputs = org.json.JSONArray()
            .put(org.json.JSONObject().put("amount", "20000000").put("scriptPublicKey", org.json.JSONObject().put("scriptPublicKey", userScript)))
            .put(org.json.JSONObject().put("amount", "29900000").put("scriptPublicKey", org.json.JSONObject().put("scriptPublicKey", userScript)))

        val txJson = org.json.JSONObject().put("inputs", inputs).put("outputs", outputs).toString()

        val prepared = com.example.dapp.DappPsktTransaction.prepareForSigning(
            txJson,
            org.json.JSONArray().put(0),
            pubKeyHex
        )
        assertEquals(txId, prepared.transaction.inputs[0].previousOutpoint.transactionId)
        assertEquals(0L, prepared.transaction.inputs[0].previousOutpoint.index)
        assertEquals(50000000L, prepared.utxoEntries[0].amount)

        // Sign with the ticket-authorized native signer matching the UTXO locking script.
        val reviewHash = requireNotNull(prepared.reviewSummary).reviewHash
        val signedResult = CryptoUtils.withEphemeralKaspaSigner(seedPhrase = testMnemonic, expectedPublicKeyHex = pubKeyHex) { signer ->
            com.example.network.SigningAuthorizationManager.withTicket(
                receipt = com.example.network.SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt(),
                opType = com.example.network.SigningAuthorizationManager.OperationType.KASPA_TX,
                walletIdentity = signer.publicKeyHex,
                networkId = "kaspa",
                reviewHash = reviewHash
            ) { ticket ->
                com.example.dapp.DappPsktTransaction.signForDapp(
                    prepared,
                    signer,
                    ticket = ticket,
                    networkId = "kaspa"
                )
            }
        }
        val signedTx = org.json.JSONObject(signedResult)
        val firstInput = signedTx.getJSONArray("inputs").getJSONObject(0)
        assertTrue(firstInput.getString("signatureScript").startsWith("41"))
    }
}
