package com.example

import com.example.dapp.KaspaDappBridge
import com.example.network.CryptoUtils
import com.example.network.kaspa.KbKcc20ScriptCodec
import com.example.network.kaspa.KbKcc20StandardAssembler
import com.example.network.kaspa.Kcc20KasivoService
import com.example.network.kaspa.Kcc20ReferenceProtocol
import com.example.network.kaspa.Kcc20WalletToken
import com.example.ui.Kcc20AmountValidationError
import com.example.ui.formatKcc20BalanceDisplay
import com.example.ui.validateKcc20SendAmount
import com.example.viewmodel.DecentralViewModel
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.math.BigInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GeneralKcc20TransferTest {

    private fun testKeyPair(fill: Byte = 0x11): ByteArray = ByteArray(32) { fill }

    @Test
    fun unnamedGeneralKcc20TokenFallsBackToUnknownTokenAndZeroDecimals() {
        val arbitraryContract = "1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef"
        val meta = Kcc20KasivoService.resolveTokenMetadataFromJson(arbitraryContract, JSONObject())
        assertEquals("", meta.ticker)
        assertEquals("Unknown token 12345678", meta.name)
        assertEquals(0, meta.decimals)
        assertNull(meta.imageUrl)
        assertEquals(false, meta.isKnownToken)
    }

    @Test
    fun kasivoMetadataUsesIndexerFieldsWithNullImageForUnlistedTokens() {
        val arbitraryContract = "abcdef1234567890abcdef1234567890abcdef1234567890abcdef1234567890"
        val tokenJson = JSONObject()
            .put("claimed_ticker", "ALPHA")
            .put("claimed_name", "Alpha Covenant")
            .put("claimed_decimals", 6)
            .put("icon_url", "https://example.com/alpha.png")
        val meta = Kcc20KasivoService.resolveTokenMetadataFromJson(arbitraryContract, tokenJson)
        assertEquals("ALPHA", meta.ticker)
        assertEquals("Alpha Covenant", meta.name)
        assertEquals(6, meta.decimals)
        assertNull(meta.imageUrl)
        assertEquals(false, meta.isKnownToken)
    }

    @Test
    fun iceKnownTokenUsesBundledTokenListAndIgnoresSpoofedJson() {
        val iceContract = "b20f807bed621ca3ea3aaf1f605c6d16d3e3efc766aedefd089db019ceb30526"
        val spoofedJson = JSONObject()
            .put("ticker", "FAKE_ICE")
            .put("name", "Spoofed Token")
            .put("decimals", 12)
        val meta = Kcc20KasivoService.resolveTokenMetadataFromJson(iceContract, spoofedJson)
        assertEquals("ICE", meta.ticker)
        assertEquals("ICE", meta.name)
        assertEquals(0, meta.decimals)
        assertTrue(meta.isKnownToken)
    }

    @Test
    fun viewModelMergeUsesIndexerMetadataWithNullLogoForUnlistedAndCuratedListForVerified() {
        val arbitraryContract = "9999567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef"
        val scannedPlaceholder = Kcc20WalletToken(
            contractId = arbitraryContract,
            ticker = "999956",
            name = "KCC-20 999956",
            balanceRaw = "15000000",
            decimals = 0,
            holderCount = null,
            validationStatus = "indexed_unlisted",
            marketPriceKas = null,
            marketPriceUsd = null,
            marketPriceSource = "Kaspa Covenant",
            priceUpdatedAtMs = null,
            priceChange24hPercent = null,
            imageUrl = null,
            outpoints = listOf("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef:0"),
            isKnownToken = false
        )
        val enrichedFromKascov = Kcc20WalletToken(
            contractId = arbitraryContract,
            ticker = "ZETA",
            name = "Zeta Protocol",
            balanceRaw = "0",
            decimals = 6,
            holderCount = 42L,
            validationStatus = "verified",
            marketPriceKas = "1.25",
            marketPriceUsd = "0.10",
            marketPriceSource = "Kascov",
            priceUpdatedAtMs = null,
            priceChange24hPercent = "2.5",
            imageUrl = "https://example.com/zeta.png",
            isKnownToken = false
        )

        val merged = DecentralViewModel.mergeKcc20TokenMetadata(scannedPlaceholder, enrichedFromKascov)
        assertEquals("15000000", merged.balanceRaw)
        assertEquals("ZETA", merged.ticker)
        assertEquals("Zeta Protocol", merged.name)
        assertEquals(6, merged.decimals)
        assertEquals("15", merged.balanceFormatted)
        assertEquals(false, merged.isKnownToken)
        assertNull(merged.imageUrl)
        assertEquals(1, merged.outpoints.size)
    }

    @Test
    fun dappBridgeResolvesAnyKcc20TokenWithoutKbSpecialCasing() {
        val customCov = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val walletTokens = listOf(
            Kcc20WalletToken(
                contractId = customCov,
                ticker = "NOVA",
                name = "Nova Token",
                balanceRaw = "500000000",
                decimals = 6,
                holderCount = 10L,
                validationStatus = "verified",
                marketPriceKas = null,
                marketPriceUsd = null,
                marketPriceSource = "Kascov",
                priceUpdatedAtMs = null,
                priceChange24hPercent = null,
                imageUrl = null
            )
        )

        // 1. Lookup by contractId without explicit tick/decimals
        val byCov = KaspaDappBridge.resolveKcc20TransferSpec(
            paramsObj = JSONObject().put("contractId", customCov).put("amt", "2.5"),
            options = null,
            walletTokens = walletTokens
        )
        assertNull(byCov.errorMessage)
        assertEquals(customCov, byCov.covenantId)
        assertEquals("NOVA", byCov.ticker)
        assertEquals(6, byCov.decimals)

        // 2. Lookup by unique wallet ticker
        val byTick = KaspaDappBridge.resolveKcc20TransferSpec(
            paramsObj = JSONObject().put("tick", "nova").put("amt", "1.0"),
            options = null,
            walletTokens = walletTokens
        )
        assertNull(byTick.errorMessage)
        assertEquals(customCov, byTick.covenantId)
        assertEquals(6, byTick.decimals)

        // 3. Rejects ambiguous ticker across two different contracts
        val duplicateTokens = walletTokens + walletTokens[0].copy(
            contractId = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        )
        val ambiguous = KaspaDappBridge.resolveKcc20TransferSpec(
            paramsObj = JSONObject().put("tick", "NOVA").put("amt", "1.0"),
            options = null,
            walletTokens = duplicateTokens
        )
        assertNotNull(ambiguous.errorMessage)
        assertTrue(ambiguous.errorMessage!!.contains("specify covenantId"))
    }

    @Test
    fun stateFieldCellReconstructsVerifiesAndPlansArbitraryReferenceTokenTransfer() = runBlocking {
        val senderPubkey = testKeyPair(0x22)
        val senderHex = KbKcc20ScriptCodec.bytesToHex(senderPubkey)
        val recipientPubkey = testKeyPair(0x33)
        val arbitraryCovenant = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210"
        val txid = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"

        val expectedRefProgram = Kcc20ReferenceProtocol.programFor(
            state = Kcc20ReferenceProtocol.CellState(
                templateHashHex = Kcc20ReferenceProtocol.REF_TEMPLATE_HASH,
                amount = BigInteger.valueOf(500L),
                owner = senderPubkey
            ),
            pinnedProgram = Kcc20ReferenceProtocol.pinnedRefProgram!!
        )
        val derivedAddr = Kcc20ReferenceProtocol.p2shAddress(expectedRefProgram, "kaspatest")

        // Indexer returns ONLY state fields (no raw program / redeemScriptHex)
        val cellJson = JSONObject()
            .put("txid", txid)
            .put("index", 0)
            .put("owner", senderHex)
            .put("amount", "500")
            .put("template", Kcc20ReferenceProtocol.REF_TEMPLATE_HASH)
            .put("address", derivedAddr)

        val candidatesHex = Kcc20KasivoService.extractCandidateProgramHexesFromCellJson(
            cellJson = cellJson,
            ownerPubKeyHex = senderHex,
            networkPrefix = "kaspatest",
            txid = txid,
            vout = 0
        )
        assertEquals(1, candidatesHex.size)

        val verified = Kcc20ReferenceProtocol.verifyCell(
            coin = Kcc20ReferenceProtocol.CandidateCell(
                redeemScriptHex = candidatesHex.first(),
                address = derivedAddr,
                txid = txid,
                vout = 0,
                kasSompi = 20_000_000L
            ),
            expectedCovenantId = arbitraryCovenant,
            networkPrefix = "kaspatest",
            utxosAt = { addr ->
                if (addr == derivedAddr) {
                    listOf(Kcc20ReferenceProtocol.NodeUtxo(txid, 0, 20_000_000L, arbitraryCovenant))
                } else emptyList()
            }
        )
        assertTrue(verified.ok)
        assertEquals(Kcc20ReferenceProtocol.TemplateKind.REFERENCE, verified.templateKind)
        assertEquals(arbitraryCovenant, verified.covenantId)

        // Plan arbitrary covenant transfer from this verified cell
        val piece = KbKcc20StandardAssembler.SpendPiece(
            transactionId = txid,
            index = 0,
            valueSompi = verified.kasSompi,
            redeem = verified.program
        )
        val plan = KbKcc20StandardAssembler.planStandardTransfer(
            pieces = listOf(piece),
            pubkey32 = senderPubkey,
            recipientOwner = recipientPubkey,
            amountBaseUnits = BigInteger.valueOf(200L),
            covenantId = arbitraryCovenant
        )
        assertEquals(arbitraryCovenant, plan.covenantId)
        assertEquals(2, plan.nextStates.size)
        assertEquals(BigInteger.valueOf(200L), plan.nextStates[0].amountBaseUnits)
        assertEquals(BigInteger.valueOf(300L), plan.nextStates[1].amountBaseUnits)
    }

    @Test
    fun uiAmountValidationHandlesZeroAndArbitraryDecimals() {
        // 0-decimal token (e.g. KasSeal Reference KCC-20)
        val (fracParsed, fracErr) = validateKcc20SendAmount("1.5", "100", 0)
        assertNull(fracParsed)
        assertEquals(Kcc20AmountValidationError.TOO_MANY_DECIMALS, fracErr)

        val (wholeParsed, wholeErr) = validateKcc20SendAmount("25", "100", 0)
        assertEquals(BigDecimal("25"), wholeParsed)
        assertEquals(Kcc20AmountValidationError.NONE, wholeErr)

        // 6-decimal token
        assertEquals("12.5", formatKcc20BalanceDisplay("12500000", 6))
        val (overParsed, overErr) = validateKcc20SendAmount("13.0", "12500000", 6)
        assertNull(overParsed)
        assertEquals(Kcc20AmountValidationError.INSUFFICIENT_BALANCE, overErr)
    }

    @Test
    fun v1SubmitPayloadEmitsCleanRustyKaspaRestJsonWithoutDuplicatedAliasesOrMass() {
        val covenantId = "b75a6e90f569965bdeec23c460ebd59e0f0445d8aa8f5d4330fe15c66a47b4d8"
        val tx = com.example.network.kaspa.KaspaTransactionEngine.KaspaTransaction(
            version = 1,
            inputs = listOf(
                com.example.network.kaspa.KaspaTransactionEngine.KaspaTransactionInput(
                    previousOutpoint = com.example.network.kaspa.KaspaTransactionEngine.KaspaOutpoint(
                        transactionId = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                        index = 0L
                    ),
                    signatureScript = "41" + "11".repeat(64) + "01",
                    sequence = 0L,
                    sigOpCount = 0,
                    computeBudget = 64
                )
            ),
            outputs = listOf(
                com.example.network.kaspa.KaspaTransactionEngine.KaspaTransactionOutput(
                    amount = 20_000_000L,
                    scriptPublicKey = com.example.network.kaspa.KaspaTransactionEngine.KaspaScriptPublicKey(
                        version = 0,
                        script = "aa20" + "22".repeat(32) + "87"
                    ),
                    covenant = com.example.network.kaspa.KaspaTransactionEngine.KaspaCovenantBinding(
                        authorizingInput = 0,
                        covenantId = covenantId
                    )
                )
            ),
            mass = 9999L
        )
        val payload = com.example.network.kaspa.KaspaTransactionEngine.buildSubmitPayload(tx, allowOrphan = false)
        assertEquals(false, payload.getBoolean("allowOrphan"))
        val txObj = payload.getJSONObject("transaction")
        assertEquals(1, txObj.getInt("version"))
        assertTrue(!txObj.has("mass"))

        val in0 = txObj.getJSONArray("inputs").getJSONObject(0)
        assertTrue(in0.has("previousOutpoint"))
        assertTrue(!in0.has("previous_outpoint"))
        assertTrue(!in0.has("signature_script"))
        assertEquals(0, in0.getInt("sigOpCount"))
        assertEquals(64, in0.getInt("computeBudget"))
        assertTrue(!in0.has("compute_budget"))

        val out0 = txObj.getJSONArray("outputs").getJSONObject(0)
        assertTrue(out0.has("amount"))
        assertTrue(!out0.has("value"))
        assertTrue(!out0.has("script_public_key"))
        val cov = out0.getJSONObject("covenant")
        assertEquals(0, cov.getInt("authorizingInput"))
        assertEquals(covenantId, cov.getString("covenantId"))
        assertTrue(!cov.has("covenant_id"))
    }

    @Test
    fun cellOwnerMatchesKaspaAddressAndP2pkhBlake3AndReconstructsProgram() {
        val mnemonic = "cat dog elephant fox giraffe horse jaguar koala lion monkey nest owl"
        val kp = CryptoUtils.deriveKaspaKeyPair(mnemonic, prefix = "kaspatest")
        val p2pkhOwner = "p2pkh:${Kcc20KasivoService.blake3Hex(kp.publicKeyHex)}"
        val cellWithAddress = JSONObject()
            .put("txid", "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef")
            .put("index", 0)
            .put("owner", kp.kaspaAddress)
            .put("amount", "250")
            .put("template", Kcc20ReferenceProtocol.REF_TEMPLATE_HASH)

        assertTrue(Kcc20KasivoService.matchesWalletOwnerField(cellWithAddress, kp.publicKeyHex, kp.kaspaAddress))
        val rebuiltFromAddress = Kcc20KasivoService.extractCandidateProgramHexesFromCellJson(
            cellJson = cellWithAddress,
            ownerPubKeyHex = kp.publicKeyHex,
            networkPrefix = "kaspatest"
        )
        assertEquals(1, rebuiltFromAddress.size)

        val cellWithP2pkh = JSONObject(cellWithAddress.toString()).put("owner", p2pkhOwner)
        assertTrue(Kcc20KasivoService.matchesWalletOwnerField(cellWithP2pkh, kp.publicKeyHex, kp.kaspaAddress))
        val rebuiltFromP2pkh = Kcc20KasivoService.extractCandidateProgramHexesFromCellJson(
            cellJson = cellWithP2pkh,
            ownerPubKeyHex = kp.publicKeyHex,
            networkPrefix = "kaspatest"
        )
        assertEquals(rebuiltFromAddress, rebuiltFromP2pkh)
    }

    @Test
    fun singleTokenScanSkipsKronForNonKronTokensAndScopesKronTokens() {
        // KB (KaspaRocket) should skip KRON indexer entirely
        val kbScan = com.example.network.kaspa.Kcc20NoteScanner.selectKronTickersForScan(
            targetContractId = "b75a6e90f569965bdeec23c460ebd59e0f0445d8aa8f5d4330fe15c66a47b4d8",
            isTestnet = false
        )
        assertTrue(kbScan.isEmpty())

        // Arbitrary unknown reference covenant should skip KRON indexer during targeted transfer scan
        val unknownScan = com.example.network.kaspa.Kcc20NoteScanner.selectKronTickersForScan(
            targetContractId = "b20f807bed621ca3ea3aaf1f605c6d16d3e3efc766aedefd089db019ceb30526",
            isTestnet = true
        )
        assertTrue(unknownScan.isEmpty())

        // KRON covenant queries only KRON instead of 7 unrelated tickers
        val kronScan = com.example.network.kaspa.Kcc20NoteScanner.selectKronTickersForScan(
            targetContractId = "7a98370c0d6b037c28089d7b77cd8229120804cb416ef592ddb99e23820544e4",
            isTestnet = false
        )
        assertEquals(listOf("KRON"), kronScan)
    }

    @Test
    fun q4TemplatePropertiesAndKaha20RegistryConformance() {
        val q4Kind = Kcc20ReferenceProtocol.TemplateKind.Q4
        assertEquals(5092, q4Kind.programLength)
        assertEquals(4946, q4Kind.suffixLength)
        assertEquals(4, q4Kind.maxInputs)
        assertEquals(4, q4Kind.maxOutputs)
        assertEquals(Kcc20ReferenceProtocol.Q4_TEMPLATE_HASH, q4Kind.templateHash)
        assertEquals(Kcc20ReferenceProtocol.Q4_VIEW_TEMPLATE_HASH, q4Kind.viewTemplateHash)
        assertEquals(Kcc20ReferenceProtocol.Q4_SUFFIX_BLAKE2B_HASH, q4Kind.suffixHash)

        // KAHA20 covenant from user screenshot is registered
        val kahaCov = "0282cf6d53023ec08e241919c150d742f54b6f61bac2f1b8f81b7e6343845b9f"
        val knownKaha = com.example.network.kaspa.Kcc20NoteScanner.KNOWN_TOKENS[kahaCov]
        assertNotNull(knownKaha)
        assertEquals("KAHA20", knownKaha!!.ticker)
        assertEquals("KAHA20", knownKaha.name)

        // Note scanner template definition matches protocol constants
        val scannerQ4 = com.example.network.kaspa.Kcc20NoteScanner.TEMPLATES["q4"]
        assertNotNull(scannerQ4)
        assertEquals("6b20${Kcc20ReferenceProtocol.Q4_TEMPLATE_HASH}", scannerQ4!!.pre)
        assertEquals(Kcc20ReferenceProtocol.Q4_SUFFIX_BLAKE2B_HASH, scannerQ4.suf)
        assertEquals(Kcc20ReferenceProtocol.Q4_VIEW_TEMPLATE_HASH, scannerQ4.tpl)

        // identifyTemplate error message mentions 5092 as an expected valid length
        try {
            val dummyShort = ByteArray(5000) { 0 }
            dummyShort[0] = 0x6b.toByte()
            dummyShort[1] = 0x20.toByte()
            Kcc20ReferenceProtocol.identifyTemplate(dummyShort)
            org.junit.Assert.fail("identifyTemplate should reject length 5000")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("expected 4031, 5092, or 11458"))
        }
    }
}
