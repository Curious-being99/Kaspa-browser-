package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.ComicPressButton
import com.example.ui.components.ComicStickerBadge
import com.example.ui.components.comicPanelShadow
import com.example.ui.theme.*
import com.example.viewmodel.DecentralViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DappPromptBottomSheet(
    prompt: DecentralViewModel.DappPromptState,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var copiedAddress by remember { mutableStateOf(false) }
    var actionTriggered by remember(prompt) { mutableStateOf(false) }

    fun safeAction(action: () -> Unit) {
        if (!actionTriggered) {
            actionTriggered = true
            action()
        }
    }

    ModalBottomSheet(
        onDismissRequest = { safeAction(onDismiss) },
        sheetState = sheetState,
        containerColor = SurfaceDark,
        scrimColor = Color.Black.copy(alpha = 0.68f),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 8.dp)
                    .size(width = 44.dp, height = 5.dp)
                    .clip(CircleShape)
                    .background(ComicInkRim)
            )
        },
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            when (prompt) {
                is DecentralViewModel.DappPromptState.Connect -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        PromptHeaderBadge(
                            icon = Icons.Default.AccountBalanceWallet,
                            contentDescription = "Connect Wallet",
                            accent = KaspaTea
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        Text(
                            text = "Connect Wallet",
                            fontFamily = FredokaDisplayFamily,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        OriginAndNetworkPill(
                            origin = prompt.origin,
                            network = prompt.network
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        // Account Info Card
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 3.dp, bottom = 3.dp)
                                .comicPanelShadow(cornerRadius = 16.dp, offsetX = 3.dp, offsetY = 3.dp),
                            shape = RoundedCornerShape(16.dp),
                            color = SurfaceCard,
                            border = BorderStroke(1.75.dp, ComicInkRim)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .background(ElectricCyan.copy(alpha = 0.14f))
                                                .border(1.dp, ElectricCyan.copy(alpha = 0.3f), CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                Icons.Default.Person,
                                                contentDescription = null,
                                                tint = ElectricCyan,
                                                modifier = Modifier.size(21.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = prompt.accountHandle.ifBlank { "Kaspa Primary Account" },
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            val balanceText = prompt.balanceKas.ifBlank { "Loading…" }
                                            val balanceColor = when {
                                                prompt.insufficientFundsMessage != null -> RedTamper
                                                prompt.balanceUnavailable -> AmberCentral
                                                else -> KaspaTea
                                            }
                                            Text(
                                                text = "Balance: $balanceText",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = balanceColor,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    IconButton(
                                        onClick = {
                                            clipboardManager.setText(AnnotatedString(prompt.accountAddress))
                                            copiedAddress = true
                                            scope.launch {
                                                delay(2000)
                                                copiedAddress = false
                                            }
                                        },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (copiedAddress) Icons.Default.Check else Icons.Default.ContentCopy,
                                            contentDescription = "Copy address",
                                            tint = if (copiedAddress) EmeraldMesh else TextSecondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }

                                if (prompt.kcc20Tokens.isNotEmpty()) {
                                    val duplicateTickers = remember(prompt.kcc20Tokens) {
                                        com.example.network.kaspa.findDuplicateKcc20Tickers(prompt.kcc20Tokens)
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    androidx.compose.foundation.lazy.LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        items(prompt.kcc20Tokens.size) { idx ->
                                            val token = prompt.kcc20Tokens[idx]
                                            val meta = resolveKcc20TokenDisplayMeta(token)
                                            val isDuplicate = meta.isVerified && meta.ticker.uppercase() in duplicateTickers
                                            val label = when {
                                                !meta.isVerified -> "${meta.displayName} (Unverified · ${meta.shortCov}): ${meta.formattedAmountWithUnit}"
                                                isDuplicate -> "${meta.formattedBalance} ${meta.ticker} (${token.contractId.take(12)}…)"
                                                else -> "${meta.formattedBalance} ${meta.ticker}"
                                            }
                                            val chipTint = if (meta.isVerified) KaspaTea else AmberCentral
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = chipTint.copy(alpha = 0.12f),
                                                border = BorderStroke(0.5.dp, chipTint.copy(alpha = 0.35f))
                                            ) {
                                                Text(
                                                    text = label,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = chipTint,
                                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp),
                                    color = SurfaceDark,
                                    border = BorderStroke(1.dp, SurfaceCardBorder.copy(alpha = 0.55f))
                                ) {
                                    SelectionContainer {
                                        Text(
                                            text = prompt.accountAddress,
                                            fontSize = 11.5.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = TextSecondary,
                                            lineHeight = 16.sp,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                        )
                                    }
                                }

                                PromptBalanceBanner(
                                    insufficientFundsMessage = prompt.insufficientFundsMessage,
                                    balanceUnavailable = prompt.balanceUnavailable,
                                    unavailableMessage = "Live balance could not be verified from network RPC."
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Permissions Details
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 3.dp, bottom = 3.dp)
                                .comicPanelShadow(cornerRadius = 16.dp, offsetX = 3.dp, offsetY = 3.dp),
                            shape = RoundedCornerShape(16.dp),
                            color = SurfaceCard,
                            border = BorderStroke(1.75.dp, ComicInkRim)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(9.dp)
                            ) {
                                Text(
                                    text = "REQUESTED PERMISSIONS",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.6.sp,
                                    color = TextMuted
                                )
                                PermissionLine(
                                    icon = Icons.Default.CheckCircle,
                                    tint = EmeraldMesh,
                                    text = "View wallet address and account public key"
                                )
                                PermissionLine(
                                    icon = Icons.Default.CheckCircle,
                                    tint = EmeraldMesh,
                                    text = "Request approvals for swaps and transfers"
                                )
                                PermissionLine(
                                    icon = Icons.Default.Shield,
                                    tint = ElectricCyan,
                                    text = "Cannot move funds without your confirmation"
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    PromptActionRow(
                        rejectLabel = "Cancel",
                        approveLabel = "Connect",
                        rejectTestTag = "dapp_connect_cancel_button",
                        approveTestTag = "dapp_connect_approve_button",
                        onReject = { safeAction { prompt.onReject() } },
                        onApprove = { safeAction { prompt.onApprove() } }
                    )
                }

                is DecentralViewModel.DappPromptState.SignTransaction -> {
                    var showTechnicalDetails by remember(prompt) { mutableStateOf(false) }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        PromptHeaderBadge(
                            icon = Icons.Default.SwapHoriz,
                            contentDescription = "Sign Transaction",
                            accent = ElectricCyan
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        Text(
                            text = prompt.title.ifBlank { "Confirm Transaction" },
                            fontFamily = FredokaDisplayFamily,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            textAlign = TextAlign.Center
                        )

                        if (prompt.action.isNotBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = prompt.action,
                                fontFamily = SpaceGroteskFamily,
                                fontSize = 14.sp,
                                color = KaspaTea,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                        }

                        if (prompt.origin.isNotBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            OriginAndNetworkPill(
                                origin = prompt.origin,
                                network = prompt.network
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Summary Key-Value Card (guaranteed single-line right values; left labels wrap cleanly)
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 3.dp, bottom = 3.dp)
                                .comicPanelShadow(cornerRadius = 16.dp, offsetX = 3.dp, offsetY = 3.dp),
                            shape = RoundedCornerShape(16.dp),
                            color = SurfaceCard,
                            border = BorderStroke(1.75.dp, ComicInkRim)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                var needsDivider = false

                                if (prompt.amount.isNotBlank()) {
                                    val formattedAmount = if (prompt.tick.isNotBlank() &&
                                        !prompt.amount.trim().endsWith(prompt.tick, ignoreCase = true)
                                    ) {
                                        "${prompt.amount} ${prompt.tick}"
                                    } else {
                                        prompt.amount
                                    }
                                    PromptSummaryRow(
                                        label = prompt.amountLabel.ifBlank { "Amount" },
                                        value = formattedAmount,
                                        valueColor = KaspaTea,
                                        isLarge = true
                                    )
                                    needsDivider = true
                                }

                                if (prompt.accountAddress.isNotBlank()) {
                                    if (needsDivider) HorizontalDivider(color = SurfaceCardBorder)
                                    val shortAddr = if (prompt.accountAddress.length > 26) {
                                        "${prompt.accountAddress.take(14)}…${prompt.accountAddress.takeLast(8)}"
                                    } else {
                                        prompt.accountAddress
                                    }
                                    PromptSummaryRow(
                                        label = "Signing Wallet",
                                        value = shortAddr,
                                        valueColor = TextPrimary,
                                        monospace = true
                                    )
                                    needsDivider = true
                                }

                                if (prompt.network.isNotBlank()) {
                                    if (needsDivider) HorizontalDivider(color = SurfaceCardBorder)
                                    PromptSummaryRow(
                                        label = "Network",
                                        value = prompt.network,
                                        valueColor = EmeraldMesh,
                                        isBold = true
                                    )
                                    needsDivider = true
                                }

                                if (prompt.feeKas.isNotBlank()) {
                                    if (needsDivider) HorizontalDivider(color = SurfaceCardBorder)
                                    PromptSummaryRow(
                                        label = "Estimated Fee",
                                        value = prompt.feeKas,
                                        valueColor = TextPrimary
                                    )
                                    needsDivider = true
                                }

                                if (prompt.totalAmountKas.isNotBlank() &&
                                    prompt.totalAmountKas.trim() != prompt.amount.trim()
                                ) {
                                    val formattedTotal = if (prompt.tick.isNotBlank() &&
                                        prompt.totalAmountKas.trim().all { it.isDigit() || it == '.' }
                                    ) {
                                        "${prompt.totalAmountKas} ${prompt.tick}"
                                    } else {
                                        prompt.totalAmountKas
                                    }
                                    if (needsDivider) HorizontalDivider(color = SurfaceCardBorder)
                                    PromptSummaryRow(
                                        label = "Total Required",
                                        value = formattedTotal,
                                        valueColor = TextPrimary,
                                        isBold = true
                                    )
                                    needsDivider = true
                                }

                                if (prompt.walletBalanceKas.isNotBlank()) {
                                    if (needsDivider) HorizontalDivider(color = SurfaceCardBorder)
                                    PromptSummaryRow(
                                        label = "Wallet Balance",
                                        value = prompt.walletBalanceKas,
                                        valueColor = when {
                                            prompt.insufficientFundsMessage != null -> RedTamper
                                            prompt.balanceUnavailable -> AmberCentral
                                            else -> KaspaTea
                                        },
                                        isBold = true
                                    )
                                }
                            }
                        }

                        if (prompt.destination.isNotBlank()) {
                            Spacer(modifier = Modifier.height(12.dp))
                            if (prompt.destination.startsWith("Output ")) {
                                PsktOutputsCard(
                                    rawDestination = prompt.destination,
                                    showTechnicalDetails = showTechnicalDetails,
                                    onToggleTechnicalDetails = { showTechnicalDetails = !showTechnicalDetails }
                                )
                            } else {
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(end = 3.dp, bottom = 3.dp)
                                        .comicPanelShadow(cornerRadius = 14.dp, offsetX = 3.dp, offsetY = 3.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    color = SurfaceCard,
                                    border = BorderStroke(1.75.dp, ComicInkRim)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "Destination",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = TextSecondary
                                        )
                                        SelectionContainer {
                                            Text(
                                                text = prompt.destination,
                                                modifier = Modifier.fillMaxWidth(),
                                                fontSize = 11.5.sp,
                                                fontFamily = FontFamily.Monospace,
                                                color = TextPrimary,
                                                lineHeight = 16.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        PromptBalanceBanner(
                            insufficientFundsMessage = prompt.insufficientFundsMessage,
                            balanceUnavailable = prompt.balanceUnavailable,
                            unavailableMessage = "Live wallet balance could not be verified from RPC."
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                Icons.Default.Security,
                                contentDescription = null,
                                tint = ElectricCyan,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (prompt.network.contains("Kasplex", ignoreCase = true) ||
                                    prompt.network.contains("Igra", ignoreCase = true)
                                ) {
                                    "secp256k1 EVM signature verified on-device."
                                } else {
                                    "BIP-340 Schnorr signature. Keys never leave your device."
                                },
                                fontSize = 11.sp,
                                color = TextSecondary
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    PromptActionRow(
                        rejectLabel = "Reject",
                        approveLabel = if (prompt.isBroadcast) "Sign & Send" else "Sign Transaction",
                        rejectTestTag = "dapp_sign_reject_button",
                        approveTestTag = "dapp_sign_approve_button",
                        onReject = { safeAction { prompt.onReject() } },
                        onApprove = { safeAction { prompt.onApprove() } }
                    )
                }

                is DecentralViewModel.DappPromptState.SignMessage -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        PromptHeaderBadge(
                            icon = Icons.Default.Edit,
                            contentDescription = "Sign Message",
                            accent = ElectricCyan
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        Text(
                            text = "Sign Message",
                            fontFamily = FredokaDisplayFamily,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        OriginAndNetworkPill(
                            origin = prompt.origin,
                            network = prompt.network
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 3.dp, bottom = 3.dp)
                                .comicPanelShadow(cornerRadius = 14.dp, offsetX = 3.dp, offsetY = 3.dp),
                            shape = RoundedCornerShape(14.dp),
                            color = SurfaceCard,
                            border = BorderStroke(1.75.dp, ComicInkRim)
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    "Message content",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextMuted
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                SelectionContainer {
                                    Text(
                                        text = prompt.message,
                                        fontSize = 13.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = TextPrimary,
                                        lineHeight = 18.sp
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    PromptActionRow(
                        rejectLabel = "Reject",
                        approveLabel = "Sign Message",
                        rejectTestTag = "dapp_sign_message_reject_button",
                        approveTestTag = "dapp_sign_message_approve_button",
                        onReject = { safeAction { prompt.onReject() } },
                        onApprove = { safeAction { prompt.onApprove() } }
                    )
                }

                is DecentralViewModel.DappPromptState.NoWallet -> {
                    PromptHeaderBadge(
                        icon = Icons.Default.Warning,
                        contentDescription = "No wallet",
                        accent = RedTamper
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = "No Active Kaspa Wallet",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = "To connect to ${prompt.origin} and sign transactions, create or import your Kaspa wallet first.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )

                    Spacer(modifier = Modifier.height(22.dp))

                    PromptActionRow(
                        rejectLabel = "Cancel",
                        approveLabel = "Open Wallet",
                        rejectTestTag = "dapp_nowallet_cancel_button",
                        approveTestTag = "dapp_nowallet_open_button",
                        onReject = { safeAction { prompt.onReject() } },
                        onApprove = { safeAction { prompt.onOpenWallet() } }
                    )
                }

                is DecentralViewModel.DappPromptState.UnlockWallet -> {
                    var passwordInput by remember(prompt) { mutableStateOf("") }
                    var passwordVisible by remember(prompt) { mutableStateOf(false) }
                    var passwordError by remember(prompt) { mutableStateOf<String?>(null) }
                    var isVerifying by remember(prompt) { mutableStateOf(false) }
                    var isAuthenticatingBiometric by remember(prompt) { mutableStateOf(false) }
                    var biometricError by remember(prompt) { mutableStateOf<String?>(null) }

                    PromptHeaderBadge(
                        icon = Icons.Default.Lock,
                        contentDescription = "Wallet Locked",
                        accent = ElectricCyan
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "Wallet Locked",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    OriginAndNetworkPill(
                        origin = prompt.origin,
                        network = ""
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = prompt.reason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )

                    Spacer(modifier = Modifier.height(18.dp))

                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = {
                            passwordInput = it
                            passwordError = null
                        },
                        label = { Text("Wallet Password", color = TextSecondary) },
                        singleLine = true,
                        isError = passwordError != null,
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(
                                    imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (passwordVisible) "Hide password" else "Show password",
                                    tint = TextSecondary
                                )
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = KaspaTea,
                            unfocusedBorderColor = SurfaceCardBorder,
                            focusedLabelColor = KaspaTea,
                            cursorColor = KaspaTea,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )

                    if (passwordError != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = passwordError!!,
                            color = RedTamper,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    if (prompt.onAuthenticateBiometric != null) {
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = {
                                if (isAuthenticatingBiometric) return@OutlinedButton
                                isAuthenticatingBiometric = true
                                biometricError = null
                                prompt.onAuthenticateBiometric.invoke { success ->
                                    isAuthenticatingBiometric = false
                                    if (success) {
                                        safeAction { prompt.onUnlocked() }
                                    } else {
                                        biometricError = "Authentication cancelled or not verified. Wallet remains locked."
                                    }
                                }
                            },
                            enabled = !isAuthenticatingBiometric,
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.5f))
                        ) {
                            if (isAuthenticatingBiometric) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = ElectricCyan,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Fingerprint,
                                    contentDescription = "Biometric",
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                "Unlock with Biometrics",
                                color = ElectricCyan,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp
                            )
                        }
                        if (biometricError != null) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                biometricError!!,
                                color = RedTamper,
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = { safeAction { prompt.onReject() } },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SurfaceCardBorder)
                        ) {
                            Text("Cancel", color = TextPrimary, fontSize = 14.sp, maxLines = 1)
                        }

                        Button(
                            onClick = {
                                if (passwordInput.isBlank()) {
                                    passwordError = "Please enter your wallet password"
                                    return@Button
                                }
                                isVerifying = true
                                prompt.onAuthenticatePassword(passwordInput) { success ->
                                    isVerifying = false
                                    if (!success) {
                                        passwordError = "Incorrect wallet password"
                                    } else {
                                        safeAction { prompt.onUnlocked() }
                                    }
                                }
                            },
                            enabled = !isVerifying,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = KaspaTea)
                        ) {
                            if (isVerifying) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = SurfaceDark,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text(
                                    "Unlock",
                                    color = SurfaceDark,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PromptHeaderBadge(
    icon: ImageVector,
    contentDescription: String,
    accent: Color
) {
    Box(
        modifier = Modifier
            .padding(end = 3.dp, bottom = 3.dp)
            .size(54.dp)
            .comicPanelShadow(cornerRadius = 18.dp, offsetX = 3.dp, offsetY = 3.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(SurfaceCard)
            .border(2.dp, accent, RoundedCornerShape(18.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = accent,
            modifier = Modifier.size(26.dp)
        )
    }
}

@Composable
private fun OriginAndNetworkPill(
    origin: String,
    network: String
) {
    val cleanOrigin = origin.removePrefix("https://").removePrefix("http://").trimEnd('/')
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 2.dp, bottom = 2.dp)
            .comicPanelShadow(cornerRadius = 16.dp, offsetX = 2.dp, offsetY = 2.dp),
        shape = RoundedCornerShape(16.dp),
        color = SurfaceCard,
        border = BorderStroke(1.6.dp, ComicInkRim)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = "Origin",
                tint = ElectricCyan,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = cleanOrigin,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (network.isNotBlank()) {
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = KaspaTea.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, KaspaTea.copy(alpha = 0.35f))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(EmeraldMesh)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = network,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = KaspaTea,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PromptSummaryRow(
    label: String,
    value: String,
    valueColor: Color = TextPrimary,
    isBold: Boolean = false,
    isLarge: Boolean = false,
    monospace: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            color = TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        )
        Text(
            text = value,
            fontSize = if (isLarge) 16.sp else 13.sp,
            fontWeight = when {
                isLarge || isBold -> FontWeight.Bold
                else -> FontWeight.Medium
            },
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            color = valueColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End
        )
    }
}

private data class ParsedPsktOutput(
    val title: String,
    val typeLabel: String,
    val amountLabel: String,
    val isChange: Boolean,
    val recipient: String,
    val technicalLines: List<String>
)

private fun parsePsktOutputs(rawDestination: String): List<ParsedPsktOutput> {
    return rawDestination.split("\n\n").mapNotNull { block ->
        val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return@mapNotNull null
        val header = lines.first()
        val parts = header.split(" — ").map { it.trim() }
        val title = parts.getOrNull(0) ?: "Output"
        val typeLabel = parts.getOrNull(1) ?: "Output"
        val amountLabel = parts.getOrNull(2).orEmpty()
        val isChange = typeLabel.contains("change", ignoreCase = true)
        var recipient = ""
        val tech = mutableListOf<String>()
        for (line in lines.drop(1)) {
            if (line.startsWith("recipient=")) {
                recipient = line.removePrefix("recipient=").trim()
            } else {
                tech.add(line)
            }
        }
        ParsedPsktOutput(
            title = title,
            typeLabel = if (isChange) "Wallet change" else "External",
            amountLabel = amountLabel,
            isChange = isChange,
            recipient = recipient,
            technicalLines = tech
        )
    }
}

@Composable
private fun PsktOutputsCard(
    rawDestination: String,
    showTechnicalDetails: Boolean,
    onToggleTechnicalDetails: () -> Unit
) {
    val parsedOutputs = remember(rawDestination) { parsePsktOutputs(rawDestination) }
    val clipboardManager = LocalClipboardManager.current
    var copiedIndex by remember { mutableIntStateOf(-1) }
    val scope = rememberCoroutineScope()

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 3.dp, bottom = 3.dp)
            .comicPanelShadow(cornerRadius = 16.dp, offsetX = 3.dp, offsetY = 3.dp),
        shape = RoundedCornerShape(16.dp),
        color = SurfaceCard,
        border = BorderStroke(1.75.dp, ComicInkRim)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Transaction Outputs (${parsedOutputs.size})",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextSecondary
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onToggleTechnicalDetails() }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (showTechnicalDetails) "Hide scripts" else "View scripts",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ElectricCyan
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = if (showTechnicalDetails) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            parsedOutputs.forEachIndexed { idx, out ->
                val accentColor = if (out.isChange) EmeraldMesh else ElectricCyan
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = SurfaceDark,
                    border = BorderStroke(1.dp, SurfaceCardBorder.copy(alpha = 0.65f))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            ) {
                                Text(
                                    text = out.title,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = accentColor.copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = out.typeLabel,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = accentColor,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                            if (out.amountLabel.isNotBlank()) {
                                Text(
                                    text = out.amountLabel,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = KaspaTea,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        if (out.recipient.isNotBlank()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SelectionContainer(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = out.recipient,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = TextSecondary,
                                        lineHeight = 15.sp
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        clipboardManager.setText(AnnotatedString(out.recipient))
                                        copiedIndex = idx
                                        scope.launch {
                                            delay(1800)
                                            if (copiedIndex == idx) copiedIndex = -1
                                        }
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = if (copiedIndex == idx) Icons.Default.Check else Icons.Default.ContentCopy,
                                        contentDescription = "Copy output recipient",
                                        tint = if (copiedIndex == idx) EmeraldMesh else TextMuted,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }

                        AnimatedVisibility(visible = showTechnicalDetails && out.technicalLines.isNotEmpty()) {
                            SelectionContainer {
                                Text(
                                    text = out.technicalLines.joinToString("\n"),
                                    fontSize = 10.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = TextMuted,
                                    lineHeight = 14.sp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PromptBalanceBanner(
    insufficientFundsMessage: String?,
    balanceUnavailable: Boolean,
    unavailableMessage: String
) {
    if (insufficientFundsMessage != null) {
        Spacer(modifier = Modifier.height(10.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = RedTamper.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, RedTamper.copy(alpha = 0.48f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = "Insufficient funds",
                    tint = RedTamper,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = "Insufficient funds",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = RedTamper
                    )
                    Text(
                        text = insufficientFundsMessage,
                        fontSize = 11.5.sp,
                        color = TextPrimary,
                        lineHeight = 15.sp
                    )
                }
            }
        }
    } else if (balanceUnavailable) {
        Spacer(modifier = Modifier.height(10.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = AmberCentral.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, AmberCentral.copy(alpha = 0.45f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = "Balance unavailable",
                    tint = AmberCentral,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = unavailableMessage,
                    fontSize = 11.5.sp,
                    color = TextPrimary,
                    lineHeight = 15.sp
                )
            }
        }
    }
}

@Composable
private fun PermissionLine(
    icon: ImageVector,
    tint: Color,
    text: String
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = text,
            fontSize = 13.sp,
            color = TextPrimary
        )
    }
}

@Composable
private fun PromptActionRow(
    rejectLabel: String,
    approveLabel: String,
    rejectTestTag: String,
    approveTestTag: String,
    onReject: () -> Unit,
    onApprove: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ComicPressButton(
            onClick = onReject,
            containerColor = SurfaceCard,
            contentColor = TextPrimary,
            borderColor = ComicInkRim,
            cornerRadius = 14.dp,
            shadowOffset = 3.dp,
            contentPadding = PaddingValues(horizontal = 8.dp),
            modifier = Modifier
                .weight(1f)
                .height(50.dp)
                .testTag(rejectTestTag)
        ) {
            Text(
                text = rejectLabel,
                fontFamily = SpaceGroteskFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }

        ComicPressButton(
            onClick = onApprove,
            containerColor = KaspaTea,
            contentColor = ComicInkOutline,
            borderColor = ComicInkOutline,
            cornerRadius = 14.dp,
            shadowOffset = 3.dp,
            contentPadding = PaddingValues(horizontal = 8.dp),
            modifier = Modifier
                .weight(1f)
                .height(50.dp)
                .testTag(approveTestTag)
        ) {
            Text(
                text = approveLabel,
                fontFamily = SpaceGroteskFamily,
                color = ComicInkOutline,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
