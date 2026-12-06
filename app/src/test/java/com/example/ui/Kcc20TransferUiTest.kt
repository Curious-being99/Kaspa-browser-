package com.example.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.example.network.CryptoUtils
import com.example.network.kaspa.Kcc20WalletToken
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.DecentralViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Kcc20TransferUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleToken(
        contractId: String = "b75a6e90f569965bdeec23c460ebd59e0f0445d8aa8f5d4330fe15c66a47b4d8",
        ticker: String = "KB",
        name: String = "KaspaBrowser",
        balanceRaw: String = "25000",
        decimals: Int = 3
    ) = Kcc20WalletToken(
        contractId = contractId,
        ticker = ticker,
        name = name,
        balanceRaw = balanceRaw,
        decimals = decimals,
        holderCount = 120L,
        validationStatus = "verified",
        marketPriceKas = "1.5",
        marketPriceUsd = "0.18",
        marketPriceSource = "Kascov",
        priceUpdatedAtMs = 1700000000000L,
        priceChange24hPercent = "3.2",
        imageUrl = null
    )

    @Test
    fun sendModalValidatesNetworkPrefixAmountAndPreservesInputsOnError() {
        val mainnetSender = CryptoUtils.deriveKaspaKeyPair(
            "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about",
            prefix = "kaspa"
        )
        val testnetRecipient = CryptoUtils.deriveKaspaKeyPair(
            "legal winner thank year wave sausage worth useful legal winner thank yellow",
            prefix = "kaspatest"
        )
        val mainnetRecipient = CryptoUtils.deriveKaspaKeyPair(
            "legal winner thank year wave sausage worth useful legal winner thank yellow",
            prefix = "kaspa"
        )
        try {
            var submittedRecipient = ""
            var submittedAmount = ""
            var transferState by mutableStateOf(DecentralViewModel.Kcc20TransferUiState())
            val kbToken = sampleToken()

            composeRule.setContent {
                MyApplicationTheme {
                    SendKcc20ModalDialog(
                        token = kbToken,
                        senderAddress = mainnetSender.kaspaAddress,
                        gasBalanceKas = 10.0,
                        selectedNetwork = "Kaspa Mainnet",
                        transferState = transferState,
                        onSend = { toAddr, amt ->
                            submittedRecipient = toAddr
                            submittedAmount = amt
                        },
                        onDismiss = {}
                    )
                }
            }
            composeRule.waitForIdle()

            // Initial empty state disables Send button
            composeRule.onNodeWithTag("kcc20_send_submit_button").assertIsNotEnabled()

            // Entering kaspatest: address on Mainnet flags network mismatch
            composeRule.onNodeWithTag("kcc20_send_recipient_input").performTextInput(testnetRecipient.kaspaAddress)
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Network mismatch", substring = true).performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("kcc20_send_submit_button").assertIsNotEnabled()

            // Replace with valid Mainnet address
            composeRule.onNodeWithTag("kcc20_send_recipient_input").performTextReplacement(mainnetRecipient.kaspaAddress)
            composeRule.waitForIdle()
            composeRule.onNodeWithText("✓ Valid Kaspa Mainnet recipient address").performScrollTo().assertIsDisplayed()

            // Over-balance shows insufficient balance and keeps Send disabled
            composeRule.onNodeWithTag("kcc20_send_amount_input").performTextInput("99")
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Insufficient balance", substring = true).performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("kcc20_send_submit_button").assertIsNotEnabled()

            // MAX fills exact 25 KB and enables Send button
            composeRule.onNodeWithText("MAX").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("kcc20_send_submit_button").assertIsEnabled().performClick()
            composeRule.waitForIdle()

            assertEquals(mainnetRecipient.kaspaAddress, submittedRecipient)
            assertEquals("25", submittedAmount)

            // Transition into active sending phase -> shows live statusMessage & disables controls
            transferState = DecentralViewModel.Kcc20TransferUiState(
                isSending = true,
                contractId = kbToken.contractId,
                ticker = "KB",
                amountDisplay = "25",
                recipientAddress = mainnetRecipient.kaspaAddress,
                statusMessage = "Verifying L1 token cells…"
            )
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Verifying L1 token cells…").assertIsDisplayed()
            composeRule.onNodeWithTag("kcc20_send_submit_button").assertIsNotEnabled()

            // Transition to failure -> displays inline error while keeping form inputs visible
            transferState = DecentralViewModel.Kcc20TransferUiState(
                isSending = false,
                error = "Broadcast rejected by Kaspa node mempool",
                contractId = kbToken.contractId,
                ticker = "KB",
                amountDisplay = "25",
                recipientAddress = mainnetRecipient.kaspaAddress
            )
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Broadcast rejected by Kaspa node mempool").assertIsDisplayed()
            composeRule.onNodeWithTag("kcc20_send_submit_button").assertIsEnabled()
        } finally {
            mainnetSender.wipe()
            testnetRecipient.wipe()
            mainnetRecipient.wipe()
        }
    }

    @Test
    fun zeroDecimalTokenRejectsFractionsAndConfirmDialogTriggersBroadcast() {
        var confirmed = false
        val zeroDecToken = sampleToken(
            contractId = "b20f807bed621ca3ea3aaf1f605c6d16d3e3efc766aedefd089db019ceb30526",
            ticker = "ICE",
            name = "ICE",
            balanceRaw = "100",
            decimals = 0
        )
        val recipient = "kaspatest:qzrsq2mfj9sf7uye3u5q7juejzlr0axk5jz9fpg4vqe76erdyvxxze84k9nk7"
        var showConfirm by mutableStateOf(false)

        composeRule.setContent {
            MyApplicationTheme {
                SendKcc20ModalDialog(
                    token = zeroDecToken,
                    senderAddress = recipient,
                    gasBalanceKas = 0.05, // triggers low plain tKAS notice safely
                    selectedNetwork = "Kaspa Testnet 10",
                    transferState = DecentralViewModel.Kcc20TransferUiState(),
                    onSend = { _, _ -> showConfirm = true },
                    onDismiss = {}
                )
                if (showConfirm) {
                    ConfirmKcc20SendDialog(
                        token = zeroDecToken,
                        recipientAddress = recipient,
                        amountDisplay = "10",
                        selectedNetwork = "Kaspa Testnet 10",
                        isSending = false,
                        onConfirm = { confirmed = true },
                        onDismiss = { showConfirm = false }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Low plain tKAS", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("kcc20_send_recipient_input").performScrollTo().performTextInput(recipient)
        composeRule.onNodeWithTag("kcc20_send_amount_input").performScrollTo().performTextInput("1.5")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("whole units", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("kcc20_send_submit_button").assertIsNotEnabled()

        composeRule.onNodeWithTag("kcc20_send_amount_input").performTextReplacement("10")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("kcc20_send_submit_button").assertIsEnabled().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Confirm ICE Transfer").assertIsDisplayed()
        composeRule.onNodeWithTag("kcc20_confirm_send_button").assertIsEnabled().performClick()
        composeRule.waitForIdle()

        assertTrue(confirmed)
    }

    @Test
    fun confirmKcc20SendDialogRequiresPasswordWhenBiometricInactiveAndRejectsWrongPassword() {
        var confirmedCount = 0
        val token = sampleToken()
        val recipient = "kaspa:qzrsq2mfj9sf7uye3u5q7juejzlr0axk5jz9fpg4vqe76erdyvxxze84k9nk7"

        composeRule.setContent {
            MyApplicationTheme {
                ConfirmKcc20SendDialog(
                    token = token,
                    recipientAddress = recipient,
                    amountDisplay = "5",
                    selectedNetwork = "Kaspa Mainnet",
                    isSending = false,
                    hasPassword = true,
                    biometricsEnabled = false,
                    onVerifyPassword = { pwd, cb -> cb(pwd == "CorrectPass!2026") },
                    onConfirm = { confirmedCount++ },
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("kcc20_confirm_security_card").assertIsDisplayed()
        composeRule.onNodeWithText("Password Authorization Required").assertIsDisplayed()
        composeRule.onNodeWithTag("kcc20_confirm_password_input").performScrollTo().assertIsDisplayed()

        // Blank password rejected
        composeRule.onNodeWithTag("kcc20_confirm_send_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("kcc20_confirm_auth_error").performScrollTo().assertIsDisplayed()
        assertEquals(0, confirmedCount)

        // Wrong password rejected
        composeRule.onNodeWithTag("kcc20_confirm_password_input").performScrollTo().performTextInput("wrong-pwd")
        composeRule.onNodeWithTag("kcc20_confirm_send_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Incorrect wallet password", substring = true).performScrollTo().assertIsDisplayed()
        assertEquals(0, confirmedCount)

        // Valid password authorizes confirm
        composeRule.onNodeWithTag("kcc20_confirm_password_input").performScrollTo().performTextReplacement("CorrectPass!2026")
        composeRule.onNodeWithTag("kcc20_confirm_send_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, confirmedCount)
    }

    @Test
    fun confirmKcc20SendDialogUsesBiometricWhenActiveAndFallsBackToPasswordOnError() {
        var confirmedCount = 0
        var biometricTriggerCount = 0
        var shouldSucceedBiometric = false
        val token = sampleToken()
        val recipient = "kaspa:qzrsq2mfj9sf7uye3u5q7juejzlr0axk5jz9fpg4vqe76erdyvxxze84k9nk7"

        composeRule.setContent {
            MyApplicationTheme {
                ConfirmKcc20SendDialog(
                    token = token,
                    recipientAddress = recipient,
                    amountDisplay = "10",
                    selectedNetwork = "Kaspa Mainnet",
                    isSending = false,
                    hasPassword = true,
                    biometricsEnabled = true,
                    onVerifyPassword = { pwd, cb -> cb(pwd == "FallbackSecret99") },
                    isDeviceLockAvailableOverride = { true },
                    authenticateBiometricOverride = { _, _, _, onSuccess, onError ->
                        biometricTriggerCount++
                        if (shouldSucceedBiometric) onSuccess()
                        else onError("Hardware biometric cancelled")
                    },
                    onConfirm = { confirmedCount++ },
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Biometric Authorization Active").assertIsDisplayed()

        // First click: biometric fails -> switches smoothly to wallet password fallback
        composeRule.onNodeWithTag("kcc20_confirm_send_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, biometricTriggerCount)
        assertEquals(0, confirmedCount)
        composeRule.onNodeWithText("Hardware biometric cancelled. Enter your wallet password below.").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("kcc20_confirm_password_input").performScrollTo().performTextInput("FallbackSecret99")
        composeRule.onNodeWithTag("kcc20_confirm_send_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, confirmedCount)
    }

    @Test
    fun confirmKcc20SendDialogAuthorizesDirectlyOnBiometricSuccess() {
        var directBioConfirmed = false
        val token = sampleToken()
        val recipient = "kaspa:qzrsq2mfj9sf7uye3u5q7juejzlr0axk5jz9fpg4vqe76erdyvxxze84k9nk7"

        composeRule.setContent {
            MyApplicationTheme {
                ConfirmKcc20SendDialog(
                    token = token,
                    recipientAddress = recipient,
                    amountDisplay = "10",
                    selectedNetwork = "Kaspa Mainnet",
                    isSending = false,
                    hasPassword = true,
                    biometricsEnabled = true,
                    onVerifyPassword = { _, cb -> cb(false) },
                    isDeviceLockAvailableOverride = { true },
                    authenticateBiometricOverride = { _, _, _, onSuccess, _ -> onSuccess() },
                    onConfirm = { directBioConfirmed = true },
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Biometric Authorization Active").assertIsDisplayed()
        composeRule.onNodeWithTag("kcc20_confirm_send_button").performClick()
        composeRule.waitForIdle()
        assertTrue(directBioConfirmed)
    }

    @Test
    fun confirmKcc20SendDialogFallsBackToPasswordWhenBiometricToggleEnabledButDeviceLockUnavailable() {
        val token = sampleToken()
        val recipient = "kaspa:qzrsq2mfj9sf7uye3u5q7juejzlr0axk5jz9fpg4vqe76erdyvxxze84k9nk7"
        var confirmed = false

        composeRule.setContent {
            MyApplicationTheme {
                ConfirmKcc20SendDialog(
                    token = token,
                    recipientAddress = recipient,
                    amountDisplay = "2",
                    selectedNetwork = "Kaspa Mainnet",
                    isSending = false,
                    hasPassword = true,
                    biometricsEnabled = true,
                    onVerifyPassword = { pwd, cb -> cb(pwd == "DeviceFallback1") },
                    isDeviceLockAvailableOverride = { false },
                    onConfirm = { confirmed = true },
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Password Authorization Required").assertIsDisplayed()
        composeRule.onNodeWithTag("kcc20_confirm_password_input").performScrollTo().performTextInput("DeviceFallback1")
        composeRule.onNodeWithTag("kcc20_confirm_send_button").performClick()
        composeRule.waitForIdle()
        assertTrue(confirmed)
    }
}

