package com.example.dapp

import com.example.network.CryptoUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

class DappBalanceAndPassphraseAuditTest {

    private val testMnemonic = "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"

    @Test
    fun bip39PassphrasePreservesLeadingAndTrailingSpacesAcrossKaspaAndEvm() {
        val noPassKaspa = CryptoUtils.deriveKaspaKeyPair(testMnemonic, prefix = "kaspa", passphrase = "")
        val trimmedPassKaspa = CryptoUtils.deriveKaspaKeyPair(testMnemonic, prefix = "kaspa", passphrase = "secret")
        val spacedPassKaspa = CryptoUtils.deriveKaspaKeyPair(testMnemonic, prefix = "kaspa", passphrase = " secret ")

        assertNotEquals(noPassKaspa.kaspaAddress, trimmedPassKaspa.kaspaAddress)
        assertNotEquals(trimmedPassKaspa.kaspaAddress, spacedPassKaspa.kaspaAddress)
        assertNotEquals(trimmedPassKaspa.publicKeyHex, spacedPassKaspa.publicKeyHex)

        val trimmedPassEvm = EvmWalletEngine.address(testMnemonic, passphrase = "secret")
        val spacedPassEvm = EvmWalletEngine.address(testMnemonic, passphrase = " secret ")
        assertNotEquals(trimmedPassEvm, spacedPassEvm)

        noPassKaspa.wipe()
        trimmedPassKaspa.wipe()
        spacedPassKaspa.wipe()
    }

    @Test
    fun bip39PassphraseAppliesNfkdNormalization() {
        val composed = "\u00e9" // 'é' NFC
        val decomposed = "e\u0301" // 'e' + combining acute NFD
        val composedKey = CryptoUtils.deriveKaspaKeyPair(testMnemonic, prefix = "kaspa", passphrase = composed)
        val decomposedKey = CryptoUtils.deriveKaspaKeyPair(testMnemonic, prefix = "kaspa", passphrase = decomposed)
        assertEquals(composedKey.publicKeyHex, decomposedKey.publicKeyHex)
        assertEquals(composedKey.kaspaAddress, decomposedKey.kaspaAddress)
        assertEquals(
            EvmWalletEngine.address(testMnemonic, passphrase = composed),
            EvmWalletEngine.address(testMnemonic, passphrase = decomposed)
        )
        composedKey.wipe()
        decomposedKey.wipe()
    }

    @Test
    fun dappBalanceEvaluatorShowsRealZeroAndInsufficientFundsWithoutFakingOnRpcFailure() {
        val zeroConnect = DappBalanceEvaluator.evaluateConnectBalance(Result.success(0L), "Kaspa Mainnet")
        assertFalse(zeroConnect.balanceUnavailable)
        assertEquals("0 KAS", zeroConnect.balanceDisplay)
        assertNotNull(zeroConnect.insufficientFundsMessage)
        assertTrue(zeroConnect.insufficientFundsMessage!!.contains("Insufficient funds"))

        val fundedConnect = DappBalanceEvaluator.evaluateConnectBalance(Result.success(150_000_000L), "Kaspa Mainnet")
        assertFalse(fundedConnect.balanceUnavailable)
        assertEquals("1.5 KAS", fundedConnect.balanceDisplay)
        assertNull(fundedConnect.insufficientFundsMessage)

        val rpcFailConnect = DappBalanceEvaluator.evaluateConnectBalance(
            Result.failure(IllegalStateException("timeout")),
            "Kaspa Mainnet"
        )
        assertTrue(rpcFailConnect.balanceUnavailable)
        assertFalse(rpcFailConnect.balanceDisplay.startsWith("0 "))
        assertNull(rpcFailConnect.insufficientFundsMessage)
    }

    @Test
    fun dappTransactionBalanceEvaluatorFlagsInsufficientFundsForSendAndFees() {
        val tooLow = DappBalanceEvaluator.evaluateTransactionBalance(
            sompiResult = Result.success(50_000_000L), // 0.5 KAS
            requiredSompi = 100_000_000L, // 1.0 KAS
            network = "Kaspa Mainnet"
        )
        assertFalse(tooLow.balanceUnavailable)
        assertEquals("0.5 KAS", tooLow.walletBalanceDisplay)
        assertNotNull(tooLow.insufficientFundsMessage)
        assertTrue(tooLow.insufficientFundsMessage!!.contains("Insufficient funds"))

        val enough = DappBalanceEvaluator.evaluateTransactionBalance(
            sompiResult = Result.success(200_000_000L),
            requiredSompi = 100_000_000L,
            network = "Kaspa Mainnet"
        )
        assertFalse(enough.balanceUnavailable)
        assertNull(enough.insufficientFundsMessage)
    }

    @Test
    fun dappEvmConnectBalanceEvaluatorHandlesZeroPositiveAndRpcErrors() {
        val zeroEvm = DappBalanceEvaluator.evaluateEvmConnectBalance(
            Result.success(BigInteger.ZERO),
            chainName = "Kasplex Mainnet",
            currency = "KAS"
        )
        assertFalse(zeroEvm.balanceUnavailable)
        assertEquals("0 KAS", zeroEvm.balanceDisplay)
        assertTrue(zeroEvm.insufficientFundsMessage!!.contains("Insufficient funds"))

        val rpcErrorEvm = DappBalanceEvaluator.evaluateEvmConnectBalance(
            Result.failure(RuntimeException("unreachable")),
            chainName = "Igra Mainnet",
            currency = "iKAS"
        )
        assertTrue(rpcErrorEvm.balanceUnavailable)
        assertTrue(rpcErrorEvm.balanceDisplay.contains("Unavailable"))
    }

    @Test
    fun currencySymbolDistinguishesKaspaMainnetTestnetAndIgra() {
        assertEquals("KAS", DappBalanceEvaluator.currencySymbolForNetwork("Kaspa Mainnet"))
        assertEquals("tKAS", DappBalanceEvaluator.currencySymbolForNetwork("Kaspa Testnet 10"))
        assertEquals("KAS", DappBalanceEvaluator.currencySymbolForNetwork("Kasplex Mainnet"))
        assertEquals("KAS", DappBalanceEvaluator.currencySymbolForNetwork("Kasplex Testnet"))
        assertEquals("iKAS", DappBalanceEvaluator.currencySymbolForNetwork("Igra Mainnet"))
    }
}
