package com.example.ui

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.ImageLoader
import coil.compose.SubcomposeAsyncImage
import coil.decode.SvgDecoder
import coil.request.ImageRequest
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Token
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.network.CryptoUtils
import com.example.network.kaspa.KaspaTransactionEngine
import com.example.network.kaspa.Kcc20IndexerClient
import com.example.network.kaspa.Kcc20TokenListRepository
import com.example.network.kaspa.Kcc20WalletToken
import com.example.ui.theme.AmberCentral
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.KaspaTea
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.RedTamper
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceCardBorder
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.utils.BiometricAuthHelper
import com.example.viewmodel.DecentralViewModel
import okhttp3.OkHttpClient
import java.math.BigDecimal

internal object Kcc20CoilImageLoader {
    @Volatile
    private var instance: ImageLoader? = null

    fun get(context: Context): ImageLoader {
        instance?.let { return it }
        return synchronized(this) {
            instance ?: ImageLoader.Builder(context.applicationContext)
                .components {
                    add(SvgDecoder.Factory())
                }
                .okHttpClient {
                    OkHttpClient.Builder()
                        .followRedirects(true)
                        .followSslRedirects(true)
                        .addInterceptor { chain ->
                            val req = chain.request().newBuilder()
                                .header("User-Agent", "Kazium/1.0 (Android)")
                                .build()
                            chain.proceed(req)
                        }
                        .build()
                }
                .crossfade(true)
                .build()
                .also { instance = it }
        }
    }
}

internal data class Kcc20TokenDisplayMeta(
    val cleanCov: String,
    val shortCov: String,
    val isVerified: Boolean,
    val decimalsVerified: Boolean,
    val decimalsAvailable: Boolean,
    val effectiveDecimals: Int,
    val displayName: String,
    val ticker: String,
    val unitLabel: String,
    val formattedBalance: String,
    val formattedAmountWithUnit: String
)

internal fun resolveKcc20TokenDisplayMeta(token: Kcc20WalletToken): Kcc20TokenDisplayMeta {
    val cleanCov = token.contractId.trim().lowercase().removePrefix("0x")
    val shortCov = cleanCov.take(8).ifBlank { "covenant" }
    val isVerified = token.isKnownToken
    val decimalsVerified = token.decimalsVerified
    val decimalsAvailable = token.decimalsAvailable && token.decimals in 0..18
    val effectiveDecimals = if (decimalsAvailable) token.decimals.coerceIn(0, 18) else 0
    val cleanTicker = token.ticker.trim()
    val cleanName = token.name.trim()
    val displayName = when {
        isVerified -> cleanName.ifBlank { cleanTicker.ifBlank { "Token $shortCov" } }
        cleanName.isNotBlank() && !cleanName.startsWith("Unknown token", ignoreCase = true) -> cleanName
        cleanTicker.isNotBlank() -> cleanTicker
        else -> "Unknown token $shortCov"
    }
    val unitLabel = cleanTicker.ifBlank { if (isVerified) displayName else "units" }
    val formattedBalance = if (decimalsAvailable) formatKcc20BalanceDisplay(token.balanceRaw, effectiveDecimals) else "—"
    return Kcc20TokenDisplayMeta(
        cleanCov = cleanCov,
        shortCov = shortCov,
        isVerified = isVerified,
        decimalsVerified = decimalsVerified,
        decimalsAvailable = decimalsAvailable,
        effectiveDecimals = effectiveDecimals,
        displayName = displayName,
        ticker = cleanTicker,
        unitLabel = unitLabel,
        formattedBalance = formattedBalance,
        formattedAmountWithUnit = if (decimalsAvailable) "$formattedBalance $unitLabel" else "Precision unavailable"
    )
}

@Composable
internal fun Kcc20UnverifiedBadge(
    shortCov: String,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = modifier
    ) {
        Surface(
            color = AmberCentral.copy(alpha = 0.16f),
            shape = RoundedCornerShape(4.dp),
            border = BorderStroke(0.5.dp, AmberCentral.copy(alpha = 0.55f)),
            modifier = Modifier.testTag("kcc20_unverified_badge_$shortCov")
        ) {
            Text(
                text = "Unverified",
                color = AmberCentral,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
            )
        }
        Text(
            text = shortCov,
            color = TextSecondary,
            fontSize = 9.5.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.testTag("kcc20_unverified_cov8_$shortCov")
        )
    }
}

@Composable
internal fun Kcc20TokenAvatar(
    covenantId: String,
    explicitImageUrl: String?,
    isMainnet: Boolean,
    badgeText: String,
    contentDescription: String,
    size: Dp,
    fontSize: TextUnit = 11.sp,
    isVerified: Boolean = true,
    modifier: Modifier = Modifier
) {
    val cleanCov = covenantId.trim().lowercase().removePrefix("0x")
    val shortCov = cleanCov.take(8).ifBlank { "covenant" }
    if (!isVerified) {
        Box(
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(SurfaceCard)
                .border(1.dp, SurfaceCardBorder, CircleShape)
                .testTag("kcc20_unverified_placeholder_$shortCov"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Token,
                contentDescription = contentDescription,
                tint = TextSecondary,
                modifier = Modifier.size(size * 0.56f)
            )
        }
        return
    }

    val context = LocalContext.current
    val listEntry = remember(cleanCov) {
        if (cleanCov.matches(Regex("[0-9a-f]{64}"))) {
            Kcc20TokenListRepository.findByCovenantId(cleanCov, context)
        } else null
    }
    val (primaryUrl, fallbackUrl) = remember(cleanCov, explicitImageUrl, isMainnet, listEntry?.imageUrl) {
        Kcc20IndexerClient.resolvePreferredTokenLogoUrl(
            covenantId = cleanCov,
            isMainnet = isMainnet,
            explicitUrl = explicitImageUrl,
            listEntry = listEntry
        )
    }
    var useFallback by remember(primaryUrl, fallbackUrl) { mutableStateOf(false) }
    val activeUrl = if (useFallback) fallbackUrl else (primaryUrl ?: fallbackUrl)
    val imageLoader = remember(context) { Kcc20CoilImageLoader.get(context) }
    val imageRequest = remember(activeUrl, context) {
        activeUrl?.let {
            ImageRequest.Builder(context)
                .data(it)
                .crossfade(true)
                .build()
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(KaspaTea.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center
    ) {
        if (imageRequest != null) {
            SubcomposeAsyncImage(
                model = imageRequest,
                imageLoader = imageLoader,
                contentDescription = contentDescription,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .border(1.dp, SurfaceCardBorder, CircleShape),
                contentScale = ContentScale.Crop,
                onError = {
                    if (!useFallback && !fallbackUrl.isNullOrBlank() && !fallbackUrl.equals(activeUrl, ignoreCase = true)) {
                        useFallback = true
                    }
                },
                loading = {
                    Text(badgeText, color = KaspaTea, fontSize = fontSize, fontWeight = FontWeight.Bold)
                },
                error = {
                    Text(badgeText, color = KaspaTea, fontSize = fontSize, fontWeight = FontWeight.Bold)
                }
            )
        } else {
            Text(badgeText, color = KaspaTea, fontSize = fontSize, fontWeight = FontWeight.Bold)
        }
    }
}

internal fun formatKcc20BalanceDisplay(raw: String, decimals: Int): String {
    val bd = raw.trim().toBigDecimalOrNull() ?: return "0"
    if (bd.compareTo(BigDecimal.ZERO) <= 0) return "0"
    val safeDec = decimals.coerceIn(0, 18)
    return bd.movePointLeft(safeDec).stripTrailingZeros().toPlainString()
}

internal enum class Kcc20AmountValidationError {
    NONE,
    EMPTY,
    INVALID_NUMBER,
    TOO_MANY_DECIMALS,
    INSUFFICIENT_BALANCE
}

internal fun validateKcc20SendAmount(
    amountInput: String,
    balanceRaw: String,
    decimals: Int
): Pair<BigDecimal?, Kcc20AmountValidationError> {
    val trimmed = amountInput.trim()
    if (trimmed.isBlank()) return null to Kcc20AmountValidationError.EMPTY
    val parsed = try {
        BigDecimal(trimmed)
    } catch (_: Exception) {
        return null to Kcc20AmountValidationError.INVALID_NUMBER
    }
    if (parsed.compareTo(BigDecimal.ZERO) <= 0) {
        return null to Kcc20AmountValidationError.INVALID_NUMBER
    }
    val safeDec = decimals.coerceIn(0, 18)
    val baseUnits = try {
        parsed.movePointRight(safeDec).toBigIntegerExact()
    } catch (_: Exception) {
        return null to Kcc20AmountValidationError.TOO_MANY_DECIMALS
    }
    val availUnits = balanceRaw.trim().toBigIntegerOrNull() ?: java.math.BigInteger.ZERO
    if (baseUnits > availUnits) {
        return null to Kcc20AmountValidationError.INSUFFICIENT_BALANCE
    }
    return parsed to Kcc20AmountValidationError.NONE
}

@Composable
internal fun Kcc20SendTabContent(
    token: Kcc20WalletToken,
    senderAddress: String,
    gasBalanceKas: Double,
    selectedNetwork: String,
    isSending: Boolean,
    recipientInput: String,
    onRecipientChange: (String) -> Unit,
    amountInput: String,
    onAmountChange: (String) -> Unit,
    onSubmitClick: () -> Unit,
    statusMessage: String = ""
) {
    val isMainnet = if (selectedNetwork.isNotBlank()) {
        selectedNetwork.contains("Mainnet", ignoreCase = true)
    } else {
        senderAddress.startsWith("kaspa:", ignoreCase = true)
    }
    val expectedPrefix = if (isMainnet) "kaspa" else "kaspatest"
    val gasSymbol = if (isMainnet) "KAS" else "tKAS"
    val meta = remember(token) { resolveKcc20TokenDisplayMeta(token) }
    val effectiveDecimals = meta.effectiveDecimals
    val unitLabel = meta.unitLabel
    val buttonUnit = meta.ticker.ifBlank { meta.shortCov }
    val availableDisplay = meta.formattedBalance

    val cleanRecipient = recipientInput.trim().lowercase()
    val isRecipientEntered = cleanRecipient.isNotBlank()
    val isPrefixMismatch = if (isMainnet) cleanRecipient.startsWith("kaspatest:") else cleanRecipient.startsWith("kaspa:")
    val isValidRecipientFormat = DecentralViewModel.isValidKaspaAddress(cleanRecipient) ||
        CryptoUtils.isValidKaspaAddress(cleanRecipient, expectedPrefix)
    val isAddressSuccess = isRecipientEntered && isValidRecipientFormat && !isPrefixMismatch
    val isAddressError = isRecipientEntered && (!isValidRecipientFormat || isPrefixMismatch)

    val (parsedAmount, amountErr) = remember(amountInput, token.balanceRaw, effectiveDecimals) {
        validateKcc20SendAmount(amountInput, token.balanceRaw, effectiveDecimals)
    }
    val isAmountError = amountInput.isNotBlank() && amountErr != Kcc20AmountValidationError.NONE
    val lowPlainGasWarning = gasBalanceKas < 0.21
    val canSend = meta.decimalsVerified && !isSending && isAddressSuccess &&
        parsedAmount != null && amountErr == Kcc20AmountValidationError.NONE

    val badgeText = if (meta.isVerified) meta.ticker.ifBlank { meta.displayName }.take(2).uppercase() else "?"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, SurfaceCardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Kcc20TokenAvatar(
                                covenantId = token.contractId,
                                explicitImageUrl = token.imageUrl,
                                isMainnet = isMainnet,
                                badgeText = badgeText,
                                contentDescription = "${meta.displayName} icon",
                                size = 36.dp,
                                fontSize = 12.sp,
                                isVerified = true
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                val titleText = if (!meta.isVerified && meta.ticker.isNotBlank() &&
                                    !meta.displayName.equals(meta.ticker, ignoreCase = true)
                                ) {
                                    "${meta.displayName} (${meta.ticker})"
                                } else {
                                    meta.displayName
                                }
                                Text(
                                    text = titleText,
                                    color = TextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!meta.isVerified) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Kcc20UnverifiedBadge(shortCov = meta.shortCov)
                                }
                                Text(
                                    if (meta.decimalsAvailable) {
                                        "L1 KCC-20 Covenant • $effectiveDecimals decimals" +
                                            if (meta.decimalsVerified) " • verified" else " • indexer metadata"
                                    } else "L1 KCC-20 Covenant • precision unavailable",
                                    color = if (meta.decimalsAvailable) TextSecondary else AmberCentral,
                                    fontSize = 11.sp
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = meta.formattedAmountWithUnit,
                            color = KaspaTea,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.testTag("kcc20_send_available_balance")
                        )
                    }
                    Text(
                        text = "Covenant: ${token.contractId}",
                        color = TextMuted,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            OutlinedTextField(
                value = recipientInput,
                onValueChange = onRecipientChange,
                label = { Text("Recipient Address ($expectedPrefix:q...)") },
                placeholder = { Text("$expectedPrefix:q...") },
                supportingText = {
                    when {
                        isAddressSuccess -> Text("✓ Valid $selectedNetwork recipient address", color = KaspaTea, fontWeight = FontWeight.SemiBold)
                        isPrefixMismatch -> Text("Network mismatch: wallet is on $selectedNetwork ($expectedPrefix:)", color = RedTamper)
                        isAddressError -> Text("Enter a valid Kaspa P2PK address starting with $expectedPrefix:", color = RedTamper)
                        else -> Text("Recipient receives the token covenant cell on L1", color = TextMuted)
                    }
                },
                isError = isAddressError,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("kcc20_send_recipient_input"),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = KaspaTea,
                    unfocusedBorderColor = SurfaceCardBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    errorBorderColor = RedTamper
                ),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next),
                singleLine = true,
                enabled = !isSending
            )

            if (!meta.decimalsVerified) {
                Text(
                    "This token is not in the trusted covenant registry. Its decimal precision cannot be verified, so balance conversion and transfers are disabled.",
                    color = AmberCentral,
                    fontSize = 11.sp,
                    modifier = Modifier.testTag("kcc20_unverified_decimals_warning")
                )
            }

            OutlinedTextField(
                value = amountInput,
                onValueChange = onAmountChange,
                label = { Text("Amount ($unitLabel)") },
                placeholder = { Text(if (effectiveDecimals == 0) "0" else "0.0") },
                isError = isAmountError,
                trailingIcon = {
                    Surface(
                        onClick = { onAmountChange(availableDisplay) },
                        enabled = !isSending && meta.decimalsVerified,
                        shape = RoundedCornerShape(6.dp),
                        color = SurfaceDark,
                        border = BorderStroke(1.dp, SurfaceCardBorder),
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Text(
                            text = "MAX",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = KaspaTea,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                },
                supportingText = {
                    when (amountErr) {
                        Kcc20AmountValidationError.INSUFFICIENT_BALANCE ->
                            Text("Insufficient balance: available $availableDisplay $unitLabel", color = RedTamper)
                        Kcc20AmountValidationError.TOO_MANY_DECIMALS ->
                            Text(
                                if (effectiveDecimals == 0) "$unitLabel uses whole units (0 decimal places)"
                                else "$unitLabel supports at most $effectiveDecimals decimal places",
                                color = RedTamper
                            )
                        Kcc20AmountValidationError.INVALID_NUMBER ->
                            Text("Enter a positive $unitLabel amount", color = RedTamper)
                        else ->
                            Text("Available: $availableDisplay $unitLabel", color = TextMuted)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("kcc20_send_amount_input"),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = KaspaTea,
                    unfocusedBorderColor = SurfaceCardBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    errorBorderColor = RedTamper
                ),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (effectiveDecimals == 0) KeyboardType.Number else KeyboardType.Decimal,
                    imeAction = ImeAction.Done
                ),
                singleLine = true,
                enabled = !isSending
            )

            Surface(
                color = SurfaceDark,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, if (!lowPlainGasWarning) SurfaceCardBorder else AmberCentral.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        "L1 Covenant Cell & v1 Fee Notice",
                        color = if (!lowPlainGasWarning) ElectricCyan else AmberCentral,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Executes a v1 covenant transfer (0.2 KAS cell deposit per output + v1 compute/transient fee). Available plain $gasSymbol: ${KaspaTransactionEngine.formatKas(gasBalanceKas)} $gasSymbol.",
                        color = TextSecondary,
                        fontSize = 11.sp,
                        lineHeight = 16.sp
                    )
                    if (lowPlainGasWarning) {
                        Text(
                            "Low plain $gasSymbol: partial transfers creating a change cell need ~0.21+ $gasSymbol; whole-cell or multi-cell merges use existing cell KAS when sufficient.",
                            color = AmberCentral,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        val sendBtnContentColor = if (canSend || isSending) SurfaceDark else TextSecondary
        Button(
            onClick = onSubmitClick,
            enabled = canSend,
            colors = ButtonDefaults.buttonColors(
                containerColor = KaspaTea,
                disabledContainerColor = if (isSending) KaspaTea.copy(alpha = 0.72f) else SurfaceCardBorder
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("kcc20_send_submit_button")
        ) {
            if (isSending) {
                CircularProgressIndicator(color = SurfaceDark, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = statusMessage.ifBlank { "Signing & Broadcasting..." },
                    color = SurfaceDark,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Icon(imageVector = Icons.AutoMirrored.Filled.Send, contentDescription = null, tint = sendBtnContentColor)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Send $buttonUnit",
                    color = sendBtnContentColor,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun ConfirmKcc20SendDialog(
    token: Kcc20WalletToken,
    recipientAddress: String,
    amountDisplay: String,
    selectedNetwork: String,
    isSending: Boolean,
    hasPassword: Boolean = false,
    biometricsEnabled: Boolean = false,
    onVerifyPassword: (String, (Boolean) -> Unit) -> Unit = { _, cb -> cb(false) },
    isDeviceLockAvailableOverride: ((Context) -> Boolean)? = null,
    authenticateBiometricOverride: ((
        context: Context,
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) -> Unit)? = null,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val meta = remember(token) { resolveKcc20TokenDisplayMeta(token) }
    val ticker = meta.ticker.ifBlank { meta.shortCov }
    val unitLabel = meta.unitLabel
    val deviceLockAvailable = remember(context, isDeviceLockAvailableOverride) {
        isDeviceLockAvailableOverride?.invoke(context) ?: BiometricAuthHelper.isDeviceLockAvailable(context)
    }
    val useBiometric = biometricsEnabled && deviceLockAvailable
    val isProtected = useBiometric || hasPassword

    var passwordInput by remember { mutableStateOf("") }
    var authErrorMessage by remember { mutableStateOf<String?>(null) }
    var showPasswordField by remember(useBiometric, hasPassword) { mutableStateOf(!useBiometric && hasPassword) }
    var isVerifyingPassword by remember { mutableStateOf(false) }

    fun verifyPasswordAndConfirm() {
        if (isSending || isVerifyingPassword) return
        if (passwordInput.isBlank()) {
            authErrorMessage = "Enter your wallet password to authorize broadcast."
            return
        }
        isVerifyingPassword = true
        authErrorMessage = null
        onVerifyPassword(passwordInput) { isValid ->
            isVerifyingPassword = false
            if (isValid) {
                onConfirm()
            } else {
                authErrorMessage = "Incorrect wallet password. Please try again."
            }
        }
    }

    fun initiateAuthorization() {
        if (isSending || isVerifyingPassword) return
        if (!isProtected) {
            onConfirm()
            return
        }
        if (useBiometric && !showPasswordField) {
            val authLauncher = authenticateBiometricOverride
                ?: { ctx, title, subtitle, onSuccess, onError ->
                    BiometricAuthHelper.authenticateWithBiometricOrDeviceLock(
                        context = ctx,
                        title = title,
                        subtitle = subtitle,
                        onSuccess = onSuccess,
                        onError = onError
                    )
                }
            authLauncher(
                context,
                "Authorize $ticker Transfer",
                "Authenticate to sign and broadcast $amountDisplay $unitLabel",
                {
                    authErrorMessage = null
                    onConfirm()
                },
                { err ->
                    if (hasPassword) {
                        showPasswordField = true
                        authErrorMessage = "$err. Enter your wallet password below."
                    } else {
                        authErrorMessage = err
                    }
                }
            )
        } else if (hasPassword) {
            showPasswordField = true
            verifyPasswordAndConfirm()
        } else {
            onConfirm()
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isSending && !isVerifyingPassword) onDismiss() },
        modifier = Modifier.widthIn(max = 400.dp),
        containerColor = SurfaceDark,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Confirm $ticker Transfer",
                    color = TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                if (!meta.isVerified) {
                    Kcc20UnverifiedBadge(shortCov = meta.shortCov)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = SurfaceCard,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SurfaceCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("$amountDisplay $unitLabel", color = KaspaTea, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                        Text(
                            text = if (meta.isVerified) {
                                "KCC-20 Covenant Transfer • $selectedNetwork"
                            } else {
                                "Unverified KCC-20 (${meta.shortCov}) • $selectedNetwork"
                            },
                            color = if (meta.isVerified) TextSecondary else AmberCentral,
                            fontSize = 11.sp
                        )
                    }
                }
                Column {
                    Text("TO ADDRESS", color = TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text(recipientAddress, color = TextPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                }
                Column {
                    Text("COVENANT ID", color = TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text(token.contractId, color = TextSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                }

                if (isProtected) {
                    Surface(
                        color = KaspaTea.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, KaspaTea.copy(alpha = 0.3f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("kcc20_confirm_security_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (useBiometric && !showPasswordField) Icons.Default.Fingerprint else Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = KaspaTea,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (useBiometric && !showPasswordField) "Biometric Authorization Active" else "Password Authorization Required",
                                    color = KaspaTea,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = if (useBiometric && !showPasswordField) {
                                    "Hardware biometric or device lock confirmation is required before signing & broadcasting."
                                } else {
                                    "Enter your wallet password to sign and broadcast this KCC-20 transaction."
                                },
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                            if (showPasswordField) {
                                OutlinedTextField(
                                    value = passwordInput,
                                    onValueChange = {
                                        passwordInput = it
                                        authErrorMessage = null
                                    },
                                    label = { Text("Wallet Password") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    enabled = !isSending && !isVerifyingPassword,
                                    isError = authErrorMessage != null,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("kcc20_confirm_password_input"),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = KaspaTea,
                                        unfocusedBorderColor = SurfaceCardBorder,
                                        focusedTextColor = TextPrimary,
                                        unfocusedTextColor = TextPrimary,
                                        errorBorderColor = RedTamper
                                    )
                                )
                            }
                            if (!authErrorMessage.isNullOrBlank()) {
                                Text(
                                    text = authErrorMessage.orEmpty(),
                                    color = RedTamper,
                                    fontSize = 11.sp,
                                    modifier = Modifier.testTag("kcc20_confirm_auth_error")
                                )
                            }
                        }
                    }
                } else {
                    Surface(
                        color = SurfaceCard,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, SurfaceCardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = TextMuted, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Standard signing active (no wallet password or biometric set).", color = TextSecondary, fontSize = 11.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { initiateAuthorization() },
                enabled = !isSending && !isVerifyingPassword,
                colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.height(48.dp).testTag("kcc20_confirm_send_button")
            ) {
                if (isVerifyingPassword) {
                    CircularProgressIndicator(color = SurfaceDark, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                } else if (isProtected) {
                    Icon(
                        imageVector = if (useBiometric && !showPasswordField) Icons.Default.Fingerprint else Icons.Default.Lock,
                        contentDescription = null,
                        tint = SurfaceDark,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(
                    text = if (isProtected) "Authorize & Broadcast" else "Sign & Broadcast",
                    color = SurfaceDark,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSending && !isVerifyingPassword, modifier = Modifier.height(48.dp)) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}

@Composable
internal fun TrackKcc20ContractDialog(
    onTrackContract: (String) -> Result<String>,
    onDismiss: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(max = 400.dp),
        containerColor = SurfaceDark,
        title = {
            Text("Track KCC-20 Covenant", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Paste any 64-character hex KCC-20 covenant ID to scan holdings, metadata, and enable transfers.",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        errorMsg = null
                    },
                    label = { Text("Covenant Contract ID (64 hex)") },
                    placeholder = { Text("b20f807bed62...") },
                    isError = errorMsg != null,
                    supportingText = errorMsg?.let { msg -> { Text(msg, color = RedTamper) } },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("track_kcc20_contract_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = KaspaTea,
                        unfocusedBorderColor = SurfaceCardBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        errorBorderColor = RedTamper
                    )
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val res = onTrackContract(input)
                    res.fold(
                        onSuccess = { onDismiss() },
                        onFailure = { err -> errorMsg = err.message ?: "Invalid contract ID" }
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.height(48.dp).testTag("track_kcc20_contract_confirm")
            ) {
                Text("Track Token", color = SurfaceDark, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}

@Composable
internal fun SendKcc20ModalDialog(
    token: Kcc20WalletToken,
    senderAddress: String,
    gasBalanceKas: Double,
    selectedNetwork: String,
    transferState: DecentralViewModel.Kcc20TransferUiState,
    onSend: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    val matchesContract = transferState.contractId.equals(token.contractId, ignoreCase = true)
    var recipient by remember(token.contractId) {
        mutableStateOf(if (matchesContract) transferState.recipientAddress else "")
    }
    var amount by remember(token.contractId) {
        mutableStateOf(if (matchesContract) transferState.amountDisplay else "")
    }
    val meta = remember(token) { resolveKcc20TokenDisplayMeta(token) }
    val titleUnit = meta.ticker.ifBlank { meta.shortCov }

    Dialog(
        onDismissRequest = { if (!transferState.isSending) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !transferState.isSending)
    ) {
        Surface(
            color = ObsidianBg,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, SurfaceCardBorder),
            modifier = Modifier
                .fillMaxWidth(0.90f)
                .widthIn(max = 420.dp)
                .heightIn(max = 580.dp)
                .padding(vertical = 12.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "Send $titleUnit",
                            color = TextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (!meta.isVerified) {
                            Kcc20UnverifiedBadge(shortCov = meta.shortCov)
                        }
                    }
                    IconButton(onClick = onDismiss, enabled = !transferState.isSending) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                    }
                }

                if (transferState.txId != null && matchesContract) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("Broadcast Successful", color = KaspaTea, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "${transferState.amountDisplay} ${meta.unitLabel} sent",
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "TxID: ${transferState.txId}",
                            color = ElectricCyan,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        Button(
                            onClick = onDismiss,
                            colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text("Done", color = SurfaceDark, fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    if (transferState.error != null && matchesContract) {
                        val bannerColor = if (transferState.isBroadcastTimeout) AmberCentral else RedTamper
                        Surface(
                            color = bannerColor.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, bannerColor.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .testTag("kcc20_transfer_status_banner")
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (transferState.isBroadcastTimeout) {
                                    Text(
                                        "Broadcast Status Uncertain",
                                        color = bannerColor,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    transferState.error,
                                    color = bannerColor,
                                    fontSize = 11.5.sp
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    Kcc20SendTabContent(
                        token = token,
                        senderAddress = senderAddress,
                        gasBalanceKas = gasBalanceKas,
                        selectedNetwork = selectedNetwork,
                        isSending = transferState.isSending,
                        recipientInput = recipient,
                        onRecipientChange = { recipient = it },
                        amountInput = amount,
                        onAmountChange = { amount = it },
                        onSubmitClick = { onSend(recipient, amount) },
                        statusMessage = if (matchesContract) transferState.statusMessage else ""
                    )
                }
            }
        }
    }
}
