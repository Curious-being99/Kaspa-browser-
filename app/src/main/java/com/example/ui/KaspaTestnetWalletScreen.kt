package com.example.ui

import com.example.data.AccountEntity
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults

import com.example.network.kaspa.KaspaTransactionEngine
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Dialog
import android.net.Uri
import androidx.compose.runtime.key
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Dns
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.MonetizationOn
import androidx.compose.material.icons.filled.Token
import com.example.ui.theme.PhotoThemeSelectorDialog
import com.example.utils.BiometricAuthHelper
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.example.R
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.TabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.KaspaTransactionItem
import com.example.model.Krc20TokenBalance
import com.example.model.Krc20TokenMetadata
import com.example.model.Krc20TokenTransaction
import com.example.network.kaspa.Kcc20TransactionHistoryItem
import com.example.network.CryptoUtils
import com.example.network.KaspaWalletService
import com.example.ui.components.ComicIconBadgeButton
import com.example.ui.components.ComicPanelCard
import com.example.ui.components.ComicPressButton
import com.example.ui.components.ComicStickerBadge
import com.example.ui.components.KaspaQrCodeView
import com.example.ui.components.comicPanelShadow
import com.example.ui.theme.ComicInkOutline
import com.example.ui.theme.ComicInkRim
import com.example.ui.theme.FredokaDisplayFamily
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SpaceGroteskFamily
import com.example.ui.components.PinnedTokensSection
import com.example.ui.components.Krc20TokenDetailSheet
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Warning
import com.example.ui.theme.AmberCentral
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldMesh
import com.example.ui.theme.KaspaTea
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.RedTamper
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceCardBorder
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.viewmodel.AppTab
import com.example.viewmodel.DecentralViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun KaspaTestnetWalletScreen(
    viewModel: DecentralViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val walletState by viewModel.kaspaWalletState.collectAsState()
    val testnetAddress by viewModel.testnetAddress.collectAsState()
    val mainnetAddress by viewModel.mainnetAddress.collectAsState()
    val activeAccount by viewModel.activeAccount.collectAsState()
    val allAccounts by viewModel.allAccounts.collectAsState()
    val networkFeeCondition by viewModel.networkFeeCondition.collectAsState()
    val isFetchingFeeCondition by viewModel.isFetchingFeeCondition.collectAsState()
    val selectedExplorerUrl by viewModel.selectedExplorerUrl.collectAsState()
    val selectedNetwork by viewModel.selectedNetwork.collectAsState()
    val evmNetworkPrefs = remember {
        context.getSharedPreferences(com.example.dapp.EvmWalletEngine.WALLET_NETWORK_PREFS, Context.MODE_PRIVATE)
    }
    var selectedEvmChainId by remember {
        mutableStateOf(
            runCatching {
                com.example.dapp.EvmWalletEngine.network(evmNetworkPrefs.getLong(com.example.dapp.EvmWalletEngine.WALLET_NETWORK_KEY, 202555L)).chainId
            }.getOrDefault(202555L)
        )
    }
    DisposableEffect(evmNetworkPrefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            if (key == com.example.dapp.EvmWalletEngine.WALLET_NETWORK_KEY) {
                selectedEvmChainId = runCatching { com.example.dapp.EvmWalletEngine.network(prefs.getLong(com.example.dapp.EvmWalletEngine.WALLET_NETWORK_KEY, 202555L)).chainId }.getOrDefault(202555L)
            }
        }
        evmNetworkPrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { evmNetworkPrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    fun selectEvmNetwork(chainId: Long) {
        val target = runCatching { com.example.dapp.EvmWalletEngine.network(chainId) }.getOrNull() ?: return
        scope.launch {
            val verified = runCatching { withContext(Dispatchers.IO) { com.example.dapp.EvmWalletEngine.verifyNetwork(target) } }
            if (verified.isFailure) {
                snackbarHostState.showSnackbar("${target.name} RPC connection failed or returned the wrong chain ID. Network was not changed.")
                return@launch
            }
            selectedEvmChainId = chainId
            evmNetworkPrefs.edit().putLong(com.example.dapp.EvmWalletEngine.WALLET_NETWORK_KEY, chainId).apply()
            val dappChainPrefs = context.getSharedPreferences("evm_dapp_chains", Context.MODE_PRIVATE)
            val editor = dappChainPrefs.edit()
            dappChainPrefs.all.keys.forEach { origin -> editor.putLong(origin, chainId) }
            editor.apply()
            snackbarHostState.showSnackbar("${target.name} RPC connected and chain ID verified.")
        }
    }
    val isMainnet = selectedNetwork.contains("Mainnet", ignoreCase = true)
    val currentWalletAddress = if (isMainnet) (mainnetAddress.ifBlank { viewModel.getMainnetAddressForAccount(activeAccount) }) else (testnetAddress.ifBlank { viewModel.getTestnetAddressForAccount(activeAccount) })

    val currentPhotoTheme by viewModel.currentPhotoTheme.collectAsState()
    val isAutoRotatePhotoTheme by viewModel.isAutoRotatePhotoTheme.collectAsState()
    var showThemeSelectorDialog by remember { mutableStateOf(false) }

    // Auto-lock wallet whenever leaving the wallet screen
    DisposableEffect(Unit) {
        onDispose {
            viewModel.lockWallet()
        }
    }

    val isLocked by viewModel.isWalletLocked.collectAsState()
    val hasWalletPassword by viewModel.hasWalletPassword.collectAsState()
    val biometricsEnabled by viewModel.biometricsEnabled.collectAsState()
    val activeAccountLegacyWarning by viewModel.activeAccountLegacyWarning.collectAsState()
    val legacyMigrationReview by viewModel.legacyMigrationReview.collectAsState()
    val legacyMigrationBusy by viewModel.legacyMigrationBusy.collectAsState()
    val isLegacyWalletFlagged = !activeAccountLegacyWarning.isNullOrBlank()

    var showUnlockBeforeSeedSheet by remember { mutableStateOf(false) }
    var isSeedPhrasePreUnlocked by remember { mutableStateOf(false) }

    var showSeedPhraseDialog by remember { mutableStateOf(false) }
    var seedPhrasePasswordInput by remember { mutableStateOf("") }
    var isSeedPhraseRevealed by remember { mutableStateOf(false) }
    var seedPhraseError by remember { mutableStateOf<String?>(null) }

    var showAccountsDialog by remember { mutableStateOf(false) }
    var showRecoveryScreen by remember { mutableStateOf(false) }
    var showFullWalletSetup by remember { mutableStateOf(false) }
    var fullSetupInitialStep by remember { mutableStateOf(WalletSetupStep.CREATE_DETAILS) }
    var showCreateWalletDialog by remember { mutableStateOf(false) }
    var showImportWalletDialog by remember { mutableStateOf(false) }

    var showSignOutConfirmDialog by remember { mutableStateOf(false) }
    var signOutPasswordInput by remember { mutableStateOf("") }
    var signOutError by remember { mutableStateOf<String?>(null) }

    // Screen Overlays State (Full Page Button UIs)
    var showSendScreen by remember { mutableStateOf(false) }
    var showReceiveScreen by remember { mutableStateOf(false) }
    var showManageScreen by remember { mutableStateOf(false) }
    var showTransactionHistoryScreen by remember { mutableStateOf(false) }
    var showNetworkDetailsScreen by remember { mutableStateOf(false) }
    var showNetworkSwitchScreen by remember { mutableStateOf(false) }
    var showResultOverlay by remember { mutableStateOf(false) }
    var lastResultIsSuccess by remember { mutableStateOf(true) }
    var lastResultIsTimeout by remember { mutableStateOf(false) }
    var lastResultTxId by remember { mutableStateOf("") }
    var lastResultError by remember { mutableStateOf("") }
    var selectedTransactionForDetails by remember { mutableStateOf<KaspaTransactionItem?>(null) }

    // KRC-20 Pinned Tokens State
    val pinnedTokens by viewModel.pinnedTokens.collectAsState()
    val isLoadingKrc20 by viewModel.isLoadingKrc20.collectAsState()
    val kcc20Tokens by viewModel.kcc20Tokens.collectAsState()
    val kcc20BalanceUnavailable by viewModel.kcc20BalanceUnavailable.collectAsState()
    val kcc20Transactions by viewModel.kcc20Transactions.collectAsState()
    val isLoadingKcc20 by viewModel.isLoadingKcc20.collectAsState()
    val kcc20TransferState by viewModel.kcc20TransferState.collectAsState()
    val liveKasUsdPrice by viewModel.liveKasUsdPrice.collectAsState()
    val liveKas24hChange by viewModel.liveKas24hChange.collectAsState()
    var selectedTokenForDetails by remember { mutableStateOf<Krc20TokenBalance?>(null) }
    var selectedKcc20TokenForDetails by remember { mutableStateOf<com.example.network.kaspa.Kcc20WalletToken?>(null) }
    var selectedKcc20TxForDetails by remember { mutableStateOf<Kcc20TransactionHistoryItem?>(null) }

    // Send Form State
    var recipientInput by remember { mutableStateOf("") }
    var amountInput by remember { mutableStateOf("") }
    var selectedSompiPerMass by remember { mutableStateOf<Long>(KaspaTransactionEngine.DEFAULT_SOMPI_PER_MASS) }
    var selectedSendKcc20Token by remember { mutableStateOf<com.example.network.kaspa.Kcc20WalletToken?>(null) }
    var kcc20RecipientInput by remember { mutableStateOf("") }
    var kcc20AmountInput by remember { mutableStateOf("") }
    var showConfirmSendDialog by remember { mutableStateOf(false) }
    var showConfirmKcc20SendDialog by remember { mutableStateOf(false) }
    var showTrackKcc20Dialog by remember { mutableStateOf(false) }
    var showCompoundDialog by remember { mutableStateOf(false) }

    // Observe transaction state to show result overlay
    LaunchedEffect(walletState.isSending, walletState.lastBroadcastTxId, walletState.statusNotice) {
        if (!walletState.isSending) {
            if (walletState.lastBroadcastTxId != null) {
                lastResultIsSuccess = true
                lastResultIsTimeout = false
                lastResultTxId = walletState.lastBroadcastTxId ?: ""
                showResultOverlay = true
                // Close send screen and reset inputs on successful broadcast
                showSendScreen = false
                recipientInput = ""
                amountInput = ""
                viewModel.refreshTestnetWallet()
            } else if (walletState.statusNotice?.startsWith("Error:") == true) {
                lastResultIsSuccess = false
                lastResultIsTimeout = false
                lastResultError = walletState.statusNotice?.removePrefix("Error:")?.trim() ?: "Unknown error"
                showResultOverlay = true
            }
        }
    }

    LaunchedEffect(
        kcc20TransferState.isSending,
        kcc20TransferState.txId,
        kcc20TransferState.error,
        kcc20TransferState.isBroadcastTimeout
    ) {
        if (!kcc20TransferState.isSending) {
            if (kcc20TransferState.txId != null) {
                lastResultIsSuccess = true
                lastResultIsTimeout = false
                lastResultTxId = kcc20TransferState.txId ?: ""
                showResultOverlay = true
                showConfirmKcc20SendDialog = false
                selectedSendKcc20Token = null
                kcc20RecipientInput = ""
                kcc20AmountInput = ""
            } else if (kcc20TransferState.error != null) {
                showConfirmKcc20SendDialog = false
                // Only show the full-screen result overlay if the modal isn't already open showing the inline banner
                if (selectedSendKcc20Token == null) {
                    lastResultIsSuccess = false
                    lastResultIsTimeout = kcc20TransferState.isBroadcastTimeout
                    lastResultError = kcc20TransferState.error ?: if (kcc20TransferState.isBroadcastTimeout) {
                        DecentralViewModel.KCC20_BROADCAST_TIMEOUT_MESSAGE
                    } else {
                        "KCC-20 transfer failed"
                    }
                    showResultOverlay = true
                }
            }
        }
    }

    LaunchedEffect(isLegacyWalletFlagged) {
        if (isLegacyWalletFlagged) {
            showSendScreen = false
            showReceiveScreen = false
            showCompoundDialog = false
            showConfirmSendDialog = false
            showConfirmKcc20SendDialog = false
            showTrackKcc20Dialog = false
            selectedSendKcc20Token = null
        }
    }

    // Handle Hardware/System Back -> Close overlays or Return to Browser Gateway
    BackHandler(enabled = true) {
        if (legacyMigrationReview != null) {
            if (!legacyMigrationBusy) {
                viewModel.cancelLegacyWalletMigrationReview()
            }
        } else if (showTransactionHistoryScreen) {
            showTransactionHistoryScreen = false
        } else if (showResultOverlay) {
            showResultOverlay = false
            viewModel.clearWalletStatusNotice()
            viewModel.clearKcc20TransferState()
        } else if (selectedKcc20TokenForDetails != null) {
            selectedKcc20TokenForDetails = null
        } else if (selectedTokenForDetails != null) {
            selectedTokenForDetails = null
        } else if (showTrackKcc20Dialog) {
            showTrackKcc20Dialog = false
        } else if (showConfirmKcc20SendDialog) {
            showConfirmKcc20SendDialog = false
        } else if (showUnlockBeforeSeedSheet) {
            showUnlockBeforeSeedSheet = false
        } else if (showCompoundDialog) {
            showCompoundDialog = false
        } else if (selectedTransactionForDetails != null) {
            selectedTransactionForDetails = null
        } else if (selectedKcc20TxForDetails != null) {
            selectedKcc20TxForDetails = null
        } else if (showConfirmSendDialog) {
            showConfirmSendDialog = false
        } else if (showRecoveryScreen) {
            showRecoveryScreen = false
            isSeedPhrasePreUnlocked = false
        } else if (showFullWalletSetup) {
            showFullWalletSetup = false
        } else if (selectedSendKcc20Token != null) {
            if (!kcc20TransferState.isSending) {
                selectedSendKcc20Token = null
                viewModel.clearKcc20TransferState()
            }
        } else if (showSendScreen) {
            showSendScreen = false
        } else if (showReceiveScreen) {
            showReceiveScreen = false
        } else if (showNetworkSwitchScreen) {
            showNetworkSwitchScreen = false
        } else if (showNetworkDetailsScreen) {
            showNetworkDetailsScreen = false
        } else if (showManageScreen) {
            showManageScreen = false
        } else {
            viewModel.lockWallet()
            viewModel.setTab(AppTab.BROWSER_GATEWAY)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshTestnetWallet()
        viewModel.refreshNetworkFeeCondition()
    }

    LaunchedEffect(activeAccount?.did, selectedNetwork) {
        if (activeAccount != null) {
            viewModel.refreshKcc20Tokens()
            while (true) {
                kotlinx.coroutines.delay(15_000L)
                if (!kcc20TransferState.isSending && selectedSendKcc20Token == null && !showConfirmKcc20SendDialog) {
                    viewModel.refreshKcc20Tokens()
                }
            }
        }
    }

    LaunchedEffect(testnetAddress) {
        if (testnetAddress.isNotBlank()) {
            viewModel.refreshTestnetWallet()
            viewModel.refreshNetworkFeeCondition()
        }
    }

    LaunchedEffect(showSendScreen) {
        if (showSendScreen) {
            viewModel.refreshNetworkFeeCondition()
            // Dynamically sync fee rate with live RPC network conditions
            selectedSompiPerMass = maxOf(KaspaTransactionEngine.TOCCATA_MINIMUM_STANDARD_FEE_RATE_SOMPI_PER_GRAM, networkFeeCondition.normalFeerate)
        }
    }

    LaunchedEffect(showTransactionHistoryScreen) {
        if (showTransactionHistoryScreen && activeAccount != null) {
            viewModel.refreshKcc20Transactions()
        }
    }

    if (activeAccount == null) {
        WalletSetupFlow(
            viewModel = viewModel,
            onBackToBrowser = { viewModel.setTab(AppTab.BROWSER_GATEWAY) },
            onWalletReady = {
                viewModel.refreshTestnetWallet()
            },
            modifier = modifier
        )
        return
    }

    val rotationTransition = rememberInfiniteTransition(label = "refresh_rotation")
    val refreshAngle by rotationTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "refresh_angle"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg.copy(alpha = 0.35f))
            .testTag("kaspa_testnet_wallet_screen")
    ) {
        val walletScrollState = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(walletScrollState)
                .navigationBarsPadding()
                .padding(bottom = 24.dp)
        ) {

            // Top Header Bar (Cel-Shaded Comic-Ink)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    ComicIconBadgeButton(
                        onClick = { viewModel.setTab(AppTab.BROWSER_GATEWAY) },
                        containerColor = SurfaceCard,
                        borderColor = ComicInkRim,
                        sizeDp = 36.dp,
                        modifier = Modifier.testTag("wallet_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to Browser",
                            tint = TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    // Single Top-Bar Sub-Wallet Button with Wallet Icon
                    Surface(
                        onClick = { showAccountsDialog = true },
                        shape = RoundedCornerShape(14.dp),
                        color = SurfaceCard,
                        border = BorderStroke(1.6.dp, ComicInkRim),
                        modifier = Modifier
                            .padding(end = 2.dp, bottom = 2.dp)
                            .comicPanelShadow(cornerRadius = 14.dp, offsetX = 2.dp, offsetY = 2.dp)
                            .testTag("top_account_pill")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccountBalanceWallet,
                                contentDescription = "Sub-wallet",
                                tint = KaspaTea,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = activeAccount?.handle?.ifBlank { "Wallet" } ?: "Wallet",
                                fontFamily = SpaceGroteskFamily,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = "Switch Sub-Wallet",
                                tint = KaspaTea,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    ComicIconBadgeButton(
                        onClick = { showTransactionHistoryScreen = true },
                        containerColor = SurfaceCard,
                        borderColor = ComicInkRim,
                        sizeDp = 36.dp,
                        modifier = Modifier.testTag("open_transaction_history")
                    ) {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = "Transaction History",
                            tint = KaspaTea,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    ComicIconBadgeButton(
                        onClick = { showManageScreen = true },
                        containerColor = SurfaceCard,
                        borderColor = ComicInkRim,
                        sizeDp = 36.dp,
                        modifier = Modifier.testTag("manage_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Manage",
                            tint = KaspaTea,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    ComicIconBadgeButton(
                        onClick = { viewModel.refreshTestnetWallet() },
                        containerColor = SurfaceCard,
                        borderColor = ElectricCyan.copy(alpha = 0.7f),
                        sizeDp = 36.dp,
                        modifier = Modifier.testTag("refresh_wallet_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh Wallet",
                            tint = KaspaTea,
                            modifier = (if (walletState.isLoading) Modifier.rotate(refreshAngle) else Modifier).size(18.dp)
                        )
                    }
                }
            }

            // Main Hero Balance Card (Cel-Shaded Comic Panel)
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(end = 3.dp, bottom = 3.dp)
                    .comicPanelShadow(cornerRadius = 18.dp, offsetX = 3.dp, offsetY = 3.dp)
                    .testTag("wallet_balance_card"),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                border = BorderStroke(2.dp, ElectricCyan)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val currencySymbol = when {
                        selectedNetwork.contains("Igra", ignoreCase = true) -> "iKAS"
                        selectedNetwork.contains("Testnet", ignoreCase = true) -> "tKAS"
                        else -> "KAS"
                    }
                    val heroDerivationPath = if (viewModel.isEvmNetwork(selectedNetwork)) "m/44'/60'/0'/0/0" else "m/44'/111111'/0'/0/0"

                    Text(
                        text = "%.4f %s".format(walletState.balanceKas, currencySymbol),
                        fontFamily = FredokaDisplayFamily,
                        fontSize = 27.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        letterSpacing = (-0.3).sp,
                        maxLines = 1
                    )

                    if (liveKasUsdPrice > 0.0) {
                        val fiatTotal = walletState.balanceKas * liveKasUsdPrice
                        Text(
                            text = "≈ $%.2f USD".format(fiatTotal),
                            fontFamily = SpaceGroteskFamily,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextSecondary
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(top = 2.dp)
                        ) {
                            Text(
                                text = "1 KAS ≈ $${String.format("%.5f", liveKasUsdPrice)}",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                color = KaspaTea,
                                fontWeight = FontWeight.Bold
                            )
                            if (liveKas24hChange != 0.0) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "${if (liveKas24hChange >= 0) "+" else ""}${String.format("%.2f", liveKas24hChange)}% 24h",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 10.5.sp,
                                    color = if (liveKas24hChange >= 0) EmeraldMesh else RedTamper,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Address Pill with One-Tap Copy
                    Surface(
                        color = SurfaceDark,
                        shape = RoundedCornerShape(11.dp),
                        border = BorderStroke(1.5.dp, ComicInkRim),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 2.dp, bottom = 2.dp)
                            .comicPanelShadow(cornerRadius = 11.dp, offsetX = 2.dp, offsetY = 2.dp)
                            .clickable {
                                if (currentWalletAddress.isNotBlank()) {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(ClipData.newPlainText("Wallet Address", currentWalletAddress))
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Address copied to clipboard!")
                                    }
                                }
                            }
                            .testTag("copy_address_chip")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (currentWalletAddress.isNotBlank()) currentWalletAddress else "Deriving address...",
                                fontSize = 10.5.sp,
                                color = TextSecondary,
                                fontFamily = JetBrainsMonoFamily,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = "Copy",
                                tint = KaspaTea,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(5.dp))
                    Text(
                        text = "Derivation: $heroDerivationPath",
                        fontSize = 9.5.sp,
                        color = TextMuted,
                        fontFamily = JetBrainsMonoFamily
                    )
                }
            }

            if (!activeAccountLegacyWarning.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                LegacyWalletMigrationCard(
                    warningMessage = activeAccountLegacyWarning.orEmpty(),
                    isEvmNetwork = viewModel.isEvmNetwork(selectedNetwork),
                    isBusy = legacyMigrationBusy,
                    onMigrateClick = {
                        if (viewModel.isEvmNetwork(selectedNetwork)) {
                            scope.launch {
                                snackbarHostState.showSnackbar("Switch to a native Kaspa network (Mainnet or Testnet) to migrate funds.")
                            }
                        } else {
                            viewModel.prepareLegacyWalletMigration(
                                sompiPerMass = maxOf(
                                    KaspaTransactionEngine.TOCCATA_MINIMUM_STANDARD_FEE_RATE_SOMPI_PER_GRAM,
                                    networkFeeCondition.normalFeerate
                                )
                            )
                        }
                    }
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Standalone Action Button Bar with even distribution to prevent label clipping
            val blockedAlpha = if (isLegacyWalletFlagged) 0.35f else 1f
            fun showLegacyBlockedNotice() {
                scope.launch {
                    snackbarHostState.showSnackbar(
                        "Blocked (${activeAccountLegacyWarning ?: "legacy wallet"}): Use migration to move all funds to a new secure wallet."
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                QuickActionButton(
                    icon = Icons.AutoMirrored.Filled.Send,
                    label = "Send",
                    color = RedTamper.copy(alpha = 0.8f * blockedAlpha),
                    onClick = {
                        if (isLegacyWalletFlagged) showLegacyBlockedNotice()
                        else showSendScreen = true
                    }
                )
                QuickActionButton(
                    icon = Icons.AutoMirrored.Filled.CallReceived,
                    label = "Receive",
                    color = ElectricCyan.copy(alpha = blockedAlpha),
                    onClick = {
                        if (isLegacyWalletFlagged) showLegacyBlockedNotice()
                        else showReceiveScreen = true
                    }
                )
                QuickActionButton(
                    icon = Icons.Default.Apps,
                    label = "Dapps",
                    color = KaspaTea.copy(alpha = blockedAlpha),
                    onClick = {
                        if (isLegacyWalletFlagged) showLegacyBlockedNotice()
                        else viewModel.setTab(AppTab.DAPPS)
                    }
                )
                QuickActionButton(
                    iconRes = R.drawable.ic_compound_utxo,
                    label = "Compound",
                    color = Color(0xFFF2F2F2).copy(alpha = blockedAlpha),
                    onClick = {
                        if (isLegacyWalletFlagged) {
                            showLegacyBlockedNotice()
                        } else if (walletState.utxosCount <= 1) {
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    if (walletState.utxosCount == 1) "Wallet already optimal (1 UTXO unspent)"
                                    else "No unspent UTXOs to compound"
                                )
                            }
                        } else {
                            showCompoundDialog = true
                        }
                    }
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            // KCC-20 Covenant Token Assets (Kaspa Mainnet & Kaspa Testnet 10)
            if (!viewModel.isEvmNetwork(selectedNetwork) && !selectedNetwork.contains("11")) {
                Kcc20WalletAssetsCard(
                    tokens = kcc20Tokens,
                    isLoading = isLoadingKcc20,
                    isUnavailable = kcc20BalanceUnavailable,
                    isMainnet = isMainnet,
                    isLegacyWalletFlagged = isLegacyWalletFlagged,
                    onRefresh = { viewModel.refreshKcc20Tokens() },
                    onSelectToken = { token -> selectedKcc20TokenForDetails = token },
                    onSendToken = { token ->
                        if (isLegacyWalletFlagged) {
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    activeAccountLegacyWarning ?: "Signing is disabled on legacy insecure wallets."
                                )
                            }
                        } else {
                            viewModel.clearKcc20TransferState()
                            kcc20RecipientInput = ""
                            kcc20AmountInput = ""
                            selectedSendKcc20Token = token
                        }
                    },
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
            }
        }

    if (showTransactionHistoryScreen) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ObsidianBg)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .testTag("wallet_transaction_history_page")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { showTransactionHistoryScreen = false },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to wallet",
                            tint = TextPrimary
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Transaction History",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = "${walletState.recentTransactions.size + kcc20Transactions.size} transactions",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                    IconButton(onClick = {
                        viewModel.refreshTestnetWallet()
                        if (currentWalletAddress.isNotBlank()) {
                            viewModel.refreshKaspaWallet(currentWalletAddress)
                        }
                        viewModel.refreshKcc20Tokens()
                        viewModel.refreshKcc20Transactions()
                    }) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh transactions",
                            tint = KaspaTea
                        )
                    }
                    IconButton(onClick = { viewModel.openTestnetExplorer() }) {
                        Icon(
                            imageVector = Icons.Default.OpenInBrowser,
                            contentDescription = "Open explorer",
                            tint = KaspaTea
                        )
                    }
                }
                HistoryTabContent(
                    transactions = walletState.recentTransactions,
                    kcc20Transactions = kcc20Transactions,
                    isLoading = walletState.isLoading || isLoadingKcc20,
                    onOpenTx = { tx -> selectedTransactionForDetails = tx },
                    onOpenKcc20Tx = { tx -> selectedKcc20TxForDetails = tx },
                    onGetFaucetCoins = { viewModel.openTestnetFaucet(context) },
                    onSendKaspa = {
                        if (isLegacyWalletFlagged) {
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    "Blocked (${activeAccountLegacyWarning ?: "legacy wallet"}): Migrate all funds to a new secure wallet."
                                )
                            }
                        } else {
                            showTransactionHistoryScreen = false
                            showSendScreen = true
                        }
                    },
                    onReceiveKaspa = {
                        if (isLegacyWalletFlagged) {
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    "Blocked (${activeAccountLegacyWarning ?: "legacy wallet"}): Migrate all funds to a new secure wallet."
                                )
                            }
                        } else {
                            showTransactionHistoryScreen = false
                            showReceiveScreen = true
                        }
                    },
                    isMainnet = isMainnet,
                    selectedNetwork = selectedNetwork
                )
            }
        }

        // --- NATIVE MOBILE APP FULL-PAGE OVERLAYS ---

        // Send Screen Overlay
        if (showSendScreen) {
            SendScreenOverlay(
                senderAddress = testnetAddress,
                balanceKas = walletState.balanceKas,
                estimatedInputCount = maxOf(1, walletState.utxosCount),
                isSending = walletState.isSending,
                recipientInput = recipientInput,
                onRecipientChange = { recipientInput = it },
                amountInput = amountInput,
                onAmountChange = { amountInput = it },
                selectedSompiPerMass = selectedSompiPerMass,
                onFeerateChange = { selectedSompiPerMass = it },
                networkFeeCondition = networkFeeCondition,
                isFetchingFeeCondition = isFetchingFeeCondition,
                onRefreshFeeCondition = { viewModel.refreshNetworkFeeCondition() },
                selectedNetwork = selectedNetwork,
                onSendClick = { showConfirmSendDialog = true },
                onClose = { showSendScreen = false }
            )
        }

        // Receive Screen Overlay
        if (showReceiveScreen) {
            ReceiveScreenOverlay(
                address = testnetAddress,
                isMainnet = isMainnet,
                selectedNetwork = selectedNetwork,
                onOpenFaucet = { viewModel.openTestnetFaucet(context) },
                onClose = { showReceiveScreen = false }
            )
        }

        // Manage Settings Screen Overlay
        if (showManageScreen) {
            ManageScreenOverlay(
                viewModel = viewModel,
                activeAccountHandle = activeAccount?.handle ?: "Native Testnet Account",
                activeAccountSeedPhrase = activeAccount?.seedPhrase.orEmpty(),
                activeAccountId = activeAccount?.did?.takeIf { it.isNotBlank() } ?: activeAccount?.handle ?: "active-wallet",
                selectedEvmChainId = selectedEvmChainId,
                onSelectEvmNetwork = ::selectEvmNetwork,
                testnetAddress = testnetAddress,
                allAccountsCount = allAccounts.size,
                selectedNetwork = selectedNetwork,
                onViewSeed = { showUnlockBeforeSeedSheet = true },
                onSignOut = { showSignOutConfirmDialog = true },
                onOpenNetworkSwitch = {
                    showManageScreen = false
                    showNetworkSwitchScreen = true
                },
                onOpenNetworkDetails = {
                    showNetworkDetailsScreen = true
                },
                onClose = { showManageScreen = false }
            )
        }

        // Security Verification BottomSheet Before Viewing Recovery Seed Phrase (Pops up from below)
        if (showUnlockBeforeSeedSheet) {
            UnlockRecoveryBottomSheet(
                viewModel = viewModel,
                onSuccess = {
                    showUnlockBeforeSeedSheet = false
                    isSeedPhrasePreUnlocked = true
                    showRecoveryScreen = true
                },
                onDismiss = {
                    showUnlockBeforeSeedSheet = false
                }
            )
        }

        if (showNetworkDetailsScreen) {
            val customEndpoint by viewModel.customKaspaRestEndpoint.collectAsState()
            NetworkDetailsScreenOverlay(
                selectedNetwork = selectedNetwork,
                testnetAddress = testnetAddress,
                customKaspaRestEndpoint = customEndpoint,
                onOpenNetworkSwitch = {
                    showNetworkDetailsScreen = false
                    showNetworkSwitchScreen = true
                },
                onClose = { showNetworkDetailsScreen = false }
            )
        }

        if (showNetworkSwitchScreen) {
            NetworkSwitchOverlay(
                selectedNetwork = selectedNetwork,
                onSelectNetwork = { network ->
                    viewModel.selectNetwork(network)
                    showNetworkSwitchScreen = false
                },
                onClose = { showNetworkSwitchScreen = false }
            )
        }

        // Full-Page Recovery Screen Overlay
        if (showRecoveryScreen) {
            RecoveryScreenOverlay(
                seedPhrase = viewModel.getActiveSeedPhrase() ?: "",
                viewModel = viewModel,
                isPreUnlocked = isSeedPhrasePreUnlocked,
                onClose = {
                    showRecoveryScreen = false
                    isSeedPhrasePreUnlocked = false
                }
            )
        }

        // Full-Page Setup Flow (Create / Import Wallet)
        if (showFullWalletSetup) {
            WalletSetupFlow(
                viewModel = viewModel,
                onBackToBrowser = { showFullWalletSetup = false },
                onWalletReady = {
                    showFullWalletSetup = false
                    viewModel.refreshTestnetWallet()
                },
                initialStep = fullSetupInitialStep,
                modifier = modifier
            )
        }

        // Accounts Dialog
        if (showAccountsDialog) {
            WalletAccountsDialog(
                allAccounts = allAccounts,
                activeAccount = activeAccount,
                selectedNetwork = selectedNetwork,
                onOpenNetworkSwitch = {
                    showAccountsDialog = false
                    showNetworkSwitchScreen = true
                },
                onSelectAccount = { account ->
                    viewModel.switchAccount(account.did)
                    viewModel.refreshTestnetWallet()
                },
                onCreateNewWallet = {
                    fullSetupInitialStep = WalletSetupStep.CREATE_DETAILS
                    showFullWalletSetup = true
                },
                onImportExistingWallet = {
                    fullSetupInitialStep = WalletSetupStep.IMPORT_PHRASE
                    showFullWalletSetup = true
                },
                onDismiss = { showAccountsDialog = false }
            )
        }

        // Transaction Result Overlay
        if (showResultOverlay) {
            TransactionResultOverlay(
                isSuccess = lastResultIsSuccess,
                isTimeout = lastResultIsTimeout,
                txId = lastResultTxId,
                errorMessage = lastResultError,
                transaction = walletState.recentTransactions.firstOrNull { it.txId == lastResultTxId },
                selectedNetwork = selectedNetwork,
                onViewOnExplorer = {
                    showResultOverlay = false
                    viewModel.openTestnetTxExplorer(lastResultTxId)
                    viewModel.clearWalletStatusNotice()
                    viewModel.clearKcc20TransferState()
                },
                onClose = {
                    showResultOverlay = false
                    viewModel.clearWalletStatusNotice()
                    viewModel.clearKcc20TransferState()
                }
            )
        }

        // Transaction Details Popup Dialog
        if (selectedTransactionForDetails != null) {
            TransactionDetailDialog(
                tx = selectedTransactionForDetails!!,
                selectedNetwork = selectedNetwork,
                onCopyTxId = { txId ->
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Kaspa Transaction ID", txId))
                    scope.launch {
                        snackbarHostState.showSnackbar("Transaction ID copied to clipboard!")
                    }
                },
                onViewOnExplorer = { txId ->
                    selectedTransactionForDetails = null
                    viewModel.openTestnetTxExplorer(txId)
                },
                onDismiss = { selectedTransactionForDetails = null }
            )
        }

        // KCC-20 Covenant Transaction Details Popup Dialog
        if (selectedKcc20TxForDetails != null) {
            Kcc20TransactionDetailDialog(
                tx = selectedKcc20TxForDetails!!,
                isMainnet = isMainnet,
                onCopyTxId = { txId ->
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("KCC-20 Transaction ID", txId))
                    scope.launch {
                        snackbarHostState.showSnackbar("KCC-20 Transaction ID copied to clipboard!")
                    }
                },
                onViewOnExplorer = { txId ->
                    selectedKcc20TxForDetails = null
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://kascov.io/tx/$txId"))
                    context.startActivity(intent)
                },
                onDismiss = { selectedKcc20TxForDetails = null }
            )
        }

        // KRC-20 Token Detail & History Sheet
        if (selectedTokenForDetails != null) {
            Krc20TokenDetailSheet(
                token = selectedTokenForDetails!!,
                onDismiss = { selectedTokenForDetails = null },
                onTogglePin = { tick ->
                    viewModel.togglePinToken(tick)
                    selectedTokenForDetails = selectedTokenForDetails?.let {
                        it.copy(isPinned = !it.isPinned)
                    }
                },
                onOpenSwap = { tick ->
                    selectedTokenForDetails = null
                    viewModel.openSwapDapp()
                },
                onBuyBondingCurve = { batches ->
                    val tick = selectedTokenForDetails?.tick.orEmpty()
                    viewModel.buyBondingCurveToken(tick, batches) { success, msg, txId ->
                        scope.launch {
                            snackbarHostState.showSnackbar(msg)
                        }
                    }
                }
            )
        }

        // KCC-20 Covenant Token Detail Sheet
        if (selectedKcc20TokenForDetails != null) {
            Kcc20TokenDetailSheet(
                token = selectedKcc20TokenForDetails!!,
                isMainnet = isMainnet,
                onDismiss = { selectedKcc20TokenForDetails = null },
                onSendToken = { token ->
                    if (isLegacyWalletFlagged) {
                        selectedKcc20TokenForDetails = null
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                activeAccountLegacyWarning ?: "Signing is disabled on legacy insecure wallets."
                            )
                        }
                    } else {
                        selectedKcc20TokenForDetails = null
                        viewModel.clearKcc20TransferState()
                        kcc20RecipientInput = ""
                        kcc20AmountInput = ""
                        selectedSendKcc20Token = token
                    }
                },
                onOpenExplorer = { contractId ->
                    selectedKcc20TokenForDetails = null
                    viewModel.openUrlInBrowser("https://kascov.io/token/$contractId")
                }
            )
        }

        // Pin Token Search & Import Dialog
        // Compound UTXO Confirmation Dialog
        if (showCompoundDialog) {
            CompoundUtxoDialog(
                utxoCount = walletState.utxosCount,
                balanceKas = walletState.balanceKas,
                isCompounding = walletState.isSending,
                onConfirm = {
                    showCompoundDialog = false
                    viewModel.compoundUtxos()
                },
                onDismiss = { showCompoundDialog = false }
            )
        }

        // Floating Snackbar Host
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp)
        )

        // --- AUTHENTIC LOCK SCREEN OVERLAY ---
        if (isLocked) {
            WalletLockOverlay(
                viewModel = viewModel,
                onUnlock = { 
                    // Clear any local lock screen state if needed
                }
            )
        }
    }

    // Full-Page Confirmation Overlay for Sending
    if (showConfirmSendDialog) {
        val amountNum = amountInput.toDoubleOrNull() ?: 0.0
        val breakdown = viewModel.calculateFeeBreakdown(amountNum, selectedSompiPerMass)
        ConfirmSendScreenOverlay(
            recipientAddress = recipientInput,
            amountKas = amountNum,
            selectedSompiPerMass = selectedSompiPerMass,
            breakdown = breakdown,
            priceUsd = walletState.priceUsd,
            isSending = walletState.isSending,
            selectedNetwork = selectedNetwork,
            viewModel = viewModel,
            onBack = { showConfirmSendDialog = false },
            onBroadcastConfirmed = {
                showConfirmSendDialog = false
                viewModel.sendKaspaTransaction(recipientInput, amountNum, selectedSompiPerMass)
            }
        )
    }

    if (selectedSendKcc20Token != null) {
        SendKcc20ModalDialog(
            token = selectedSendKcc20Token!!,
            senderAddress = currentWalletAddress,
            gasBalanceKas = walletState.balanceKas,
            selectedNetwork = selectedNetwork,
            transferState = kcc20TransferState,
            onSend = { toAddr, amt ->
                kcc20RecipientInput = toAddr
                kcc20AmountInput = amt
                showConfirmKcc20SendDialog = true
            },
            onDismiss = {
                if (!kcc20TransferState.isSending) {
                    selectedSendKcc20Token = null
                    viewModel.clearKcc20TransferState()
                }
            }
        )
    }

    if (showConfirmKcc20SendDialog && selectedSendKcc20Token != null) {
        ConfirmKcc20SendDialog(
            token = selectedSendKcc20Token!!,
            recipientAddress = kcc20RecipientInput.trim(),
            amountDisplay = kcc20AmountInput.trim(),
            selectedNetwork = selectedNetwork,
            isSending = kcc20TransferState.isSending,
            hasPassword = hasWalletPassword,
            biometricsEnabled = biometricsEnabled,
            onVerifyPassword = { password, callback ->
                viewModel.unlockWalletWithPassword(password, callback)
            },
            onConfirm = {
                showConfirmKcc20SendDialog = false
                viewModel.sendKcc20Transaction(
                    token = selectedSendKcc20Token!!,
                    recipientAddress = kcc20RecipientInput,
                    amountInput = kcc20AmountInput
                )
            },
            onDismiss = { showConfirmKcc20SendDialog = false }
        )
    }

    val activeMigrationReview = legacyMigrationReview
    if (activeMigrationReview != null) {
        LegacyMigrationReviewOverlay(
            prepared = activeMigrationReview,
            priceUsd = walletState.priceUsd,
            isBusy = legacyMigrationBusy,
            viewModel = viewModel,
            onBack = { viewModel.cancelLegacyWalletMigrationReview() },
            onConfirmMigration = { viewModel.confirmLegacyWalletMigration() }
        )
    }

    // Seed Phrase Backup Dialog (Secure Click-to-Reveal)
    if (showSeedPhraseDialog) {
        var isSeedRevealed by remember { mutableStateOf(false) }
        var seedRefreshEpoch by remember { mutableStateOf(0) }
        val seedPhrase = remember(showSeedPhraseDialog, isSeedRevealed, seedRefreshEpoch) {
            viewModel.getActiveSeedPhrase() ?: ""
        }
        var passwordInput by remember { mutableStateOf("") }
        var errorText by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { 
                showSeedPhraseDialog = false 
                isSeedRevealed = false
                passwordInput = ""
                errorText = null
            },
            containerColor = SurfaceCard,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(imageVector = Icons.Default.Shield, contentDescription = null, tint = AmberCentral)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Secure Recovery Phrase", fontWeight = FontWeight.Bold, color = TextPrimary)
                }
            },
            text = {
                Column {
                    Text(
                        text = "Your 12-word recovery seed is the master key to your Kaspa TN10 funds. Never share it with anyone.",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    if (isSeedRevealed) {
                        val words = remember(seedPhrase) {
                            if (seedPhrase.isNotBlank()) seedPhrase.trim().split(Regex("\\s+")) else emptyList()
                        }
                        if (words.isEmpty()) {
                            Text(
                                text = "Device biometric or PIN authentication is required to unlock the Keystore wallet key.",
                                fontSize = 12.sp,
                                color = AmberCentral
                            )
                            if (BiometricAuthHelper.isDeviceLockAvailable(context)) {
                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedButton(
                                    onClick = {
                                        BiometricAuthHelper.authenticateWithBiometricOrDeviceLock(
                                            context = context,
                                            title = "Unlock Recovery Phrase",
                                            subtitle = "Authenticate with biometric or device PIN to decrypt Keystore key",
                                            onSuccess = {
                                                errorText = null
                                                seedRefreshEpoch++
                                            },
                                            onError = { err -> errorText = err }
                                        )
                                    },
                                    border = BorderStroke(1.dp, KaspaTea.copy(alpha = 0.6f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Default.Fingerprint, null, tint = KaspaTea, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Authenticate Device Lock", color = KaspaTea)
                                }
                            }
                            if (errorText != null) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(errorText!!, color = RedTamper, fontSize = 11.sp)
                            }
                        } else {
                        var isMasked by remember { mutableStateOf(false) }
                        Surface(
                            color = SurfaceDark,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, SurfaceCardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Recovery Phrase Words",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextMuted
                                    )
                                    IconButton(
                                        onClick = { isMasked = !isMasked },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (!isMasked) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                            contentDescription = if (!isMasked) "Mask Phrase" else "Click to Reveal Phrase",
                                            tint = if (!isMasked) KaspaTea else TextMuted,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                for (rowIdx in 0 until (words.size + 1) / 2) {
                                    val leftIdx = rowIdx * 2
                                    val rightIdx = leftIdx + 1
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (leftIdx < words.size) {
                                            Surface(
                                                color = SurfaceCard,
                                                shape = RoundedCornerShape(8.dp),
                                                border = BorderStroke(1.dp, SurfaceCardBorder.copy(alpha = 0.6f)),
                                                modifier = Modifier.weight(1f).clickable { if (isMasked) isMasked = false }
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text("${leftIdx + 1}.", fontSize = 10.sp, color = TextMuted, fontWeight = FontWeight.Bold, modifier = Modifier.width(18.dp))
                                                    Text(if (!isMasked) words[leftIdx] else "••••••", fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = if (!isMasked) KaspaTea else TextMuted)
                                                }
                                            }
                                        }
                                        if (rightIdx < words.size) {
                                            Surface(
                                                color = SurfaceCard,
                                                shape = RoundedCornerShape(8.dp),
                                                border = BorderStroke(1.dp, SurfaceCardBorder.copy(alpha = 0.6f)),
                                                modifier = Modifier.weight(1f).clickable { if (isMasked) isMasked = false }
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text("${rightIdx + 1}.", fontSize = 10.sp, color = TextMuted, fontWeight = FontWeight.Bold, modifier = Modifier.width(18.dp))
                                                    Text(if (!isMasked) words[rightIdx] else "••••••", fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = if (!isMasked) KaspaTea else TextMuted)
                                                }
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                }
                            }
                        }
                        }
                    } else {
                        Column {
                            OutlinedTextField(
                                value = passwordInput,
                                onValueChange = { 
                                    passwordInput = it
                                    errorText = null 
                                },
                                label = { Text("Enter Wallet Password") },
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth(),
                                isError = errorText != null,
                                supportingText = {
                                    if (errorText != null) Text(errorText!!, color = RedTamper)
                                    else Text("Verify password to reveal your phrase", color = TextMuted)
                                },
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = KaspaTea,
                                    unfocusedBorderColor = SurfaceCardBorder,
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary
                                ),
                                singleLine = true
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(
                                onClick = { 
                                    viewModel.unlockWalletWithPassword(passwordInput) { matches ->
                                        if (matches) {
                                            isSeedRevealed = true
                                            errorText = null
                                        } else {
                                            errorText = "Incorrect password"
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = SurfaceElevated),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(imageVector = Icons.Default.Visibility, contentDescription = null, tint = KaspaTea)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Reveal Recovery Phrase", color = TextPrimary)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (isSeedRevealed) {
                    Button(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Kaspa Seed Phrase", seedPhrase))
                            scope.launch { snackbarHostState.showSnackbar("Seed phrase copied securely!") }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = KaspaTea)
                    ) {
                        Text("Copy Phrase", color = SurfaceDark, fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { 
                    showSeedPhraseDialog = false 
                    isSeedRevealed = false
                    passwordInput = ""
                    errorText = null
                }) {
                    Text("Close", color = TextMuted)
                }
            }
        )
    }

    if (showThemeSelectorDialog) {
        PhotoThemeSelectorDialog(
            currentTheme = currentPhotoTheme,
            isAutoRotate = isAutoRotatePhotoTheme,
            onSelectTheme = { viewModel.selectPhotoTheme(it) },
            onToggleAutoRotate = { viewModel.toggleAutoRotatePhotoTheme(it) },
            onDismissRequest = { showThemeSelectorDialog = false }
        )
    }

    // Create New Wallet Dialog
    if (showCreateWalletDialog) {
        val activeNet by viewModel.selectedNetwork.collectAsState()
        val context = LocalContext.current
        var passphraseInput by remember { mutableStateOf("") }
        var keystoreAuthError by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showCreateWalletDialog = false },
            containerColor = SurfaceCard,
            title = { Text("Create $activeNet Wallet", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text("Generate a new BIP-39 12-word wallet for $activeNet.", fontSize = 12.sp, color = TextSecondary)
                    keystoreAuthError?.let { Text(it, color = RedTamper, fontSize = 12.sp) }
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = passphraseInput,
                        onValueChange = { passphraseInput = it },
                        label = { Text("BIP-39 Passphrase (Optional)") },
                        placeholder = { Text("Leave blank if none") },
                        supportingText = { Text("Optional 13th word extension for additional security", fontSize = 11.sp, color = TextMuted) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = KaspaTea,
                            unfocusedBorderColor = SurfaceCardBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        keystoreAuthError = null
                        BiometricAuthHelper.authenticateWithBiometricOrDeviceLock(
                            context = context,
                            title = "Secure New Wallet",
                            subtitle = "Authenticate with fingerprint, face, or device PIN to initialize the wallet Keystore key",
                            onSuccess = {
                                showCreateWalletDialog = false
                                viewModel.createNewTestnetWallet(null, passphraseInput)
                            },
                            onError = { message -> keystoreAuthError = message }
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = KaspaTea)
                ) {
                    Text("Create Wallet", color = SurfaceDark, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateWalletDialog = false }) {
                    Text("Cancel", color = TextMuted)
                }
            }
        )
    }

    // Import Wallet Dialog
    if (showImportWalletDialog) {
        val activeNet by viewModel.selectedNetwork.collectAsState()
        val context = LocalContext.current
        var mnemonicInput by remember { mutableStateOf("") }
        var passphraseInput by remember { mutableStateOf("") }
        var keystoreAuthError by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showImportWalletDialog = false },
            containerColor = SurfaceCard,
            title = { Text("Import $activeNet Wallet", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text("Enter your 12 or 24-word recovery phrase separated by spaces for $activeNet:", fontSize = 12.sp, color = TextSecondary)
                    keystoreAuthError?.let { Text(it, color = RedTamper, fontSize = 12.sp) }
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = mnemonicInput,
                        onValueChange = { mnemonicInput = it },
                        label = { Text("12/24 Word Seed Phrase") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 4,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = KaspaTea,
                            unfocusedBorderColor = SurfaceCardBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = passphraseInput,
                        onValueChange = { passphraseInput = it },
                        label = { Text("BIP-39 Passphrase (Optional)") },
                        placeholder = { Text("Optional 13th/25th word extension") },
                        supportingText = { Text("Leave blank if this wallet has no passphrase", fontSize = 11.sp, color = TextMuted) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = KaspaTea,
                            unfocusedBorderColor = SurfaceCardBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        keystoreAuthError = null
                        BiometricAuthHelper.authenticateWithBiometricOrDeviceLock(
                            context = context,
                            title = "Secure Wallet Import",
                            subtitle = "Authenticate with fingerprint, face, or device PIN before encrypting the recovery phrase",
                            onSuccess = {
                                showImportWalletDialog = false
                                viewModel.importTestnetWallet(mnemonicInput, null, passphraseInput)
                            },
                            onError = { message -> keystoreAuthError = message }
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                    enabled = mnemonicInput.isNotBlank()
                ) {
                    Text("Import Wallet", color = SurfaceDark, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportWalletDialog = false }) {
                    Text("Cancel", color = TextMuted)
                }
            }
        )
    }

    // Sign Out Confirmation BottomSheet (Pops from below the phone edge)
    if (showSignOutConfirmDialog) {
        SignOutBottomSheet(
            viewModel = viewModel,
            onDismiss = { showSignOutConfirmDialog = false }
        )
    }
}

@Composable
private fun QuickActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    iconRes: Int? = null,
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = color.copy(alpha = 0.16f),
            border = BorderStroke(1.8.dp, color),
            modifier = Modifier
                .padding(end = 2.dp, bottom = 2.5.dp)
                .comicPanelShadow(cornerRadius = 14.dp, offsetX = 2.dp, offsetY = 2.5.dp)
                .size(44.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = color,
                        modifier = Modifier.size(21.dp)
                    )
                } else if (iconRes != null) {
                    Icon(
                        painter = painterResource(id = iconRes),
                        contentDescription = label,
                        tint = color,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            fontFamily = SpaceGroteskFamily,
            fontSize = 11.sp,
            color = TextPrimary,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
internal fun HistoryTabContent(
    transactions: List<KaspaTransactionItem>,
    kcc20Transactions: List<Kcc20TransactionHistoryItem> = emptyList(),
    isLoading: Boolean,
    onOpenTx: (KaspaTransactionItem) -> Unit,
    onOpenKcc20Tx: (Kcc20TransactionHistoryItem) -> Unit = {},
    onGetFaucetCoins: () -> Unit,
    onSendKaspa: (() -> Unit)? = null,
    onReceiveKaspa: (() -> Unit)? = null,
    isMainnet: Boolean,
    selectedNetwork: String = ""
) {
    val isIgra = selectedNetwork.contains("Igra", ignoreCase = true)
    val isKasplex = selectedNetwork.contains("Kasplex", ignoreCase = true)
    val isEvm = isIgra || isKasplex
    val currencySymbol = when {
        isIgra -> "iKAS"
        selectedNetwork.contains("Testnet", ignoreCase = true) && !isKasplex -> "tKAS"
        else -> "KAS"
    }
    var selectedFilterIndex by remember { mutableIntStateOf(0) } // 0: All, 1: Sent, 2: Received, 3: KCC-20
    val filterTabs = listOf("All", "Sent", "Received", "KCC-20")

    val filteredTransactions = remember(transactions, selectedFilterIndex) {
        when (selectedFilterIndex) {
            1 -> transactions.filter { it.type == "SENT" }
            2 -> transactions.filter { it.type == "RECEIVED" }
            else -> transactions
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Transaction History Filter Tabs: All, Sent, Received, KCC-20
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            filterTabs.forEachIndexed { index, title ->
                val isSelected = selectedFilterIndex == index
                val count = when (index) {
                    1 -> transactions.count { it.type == "SENT" }
                    2 -> transactions.count { it.type == "RECEIVED" }
                    3 -> kcc20Transactions.size
                    else -> transactions.size + kcc20Transactions.size
                }
                val tabBorderColor = when {
                    isSelected && index == 1 -> RedTamper
                    isSelected && index == 2 -> KaspaTea
                    isSelected && index == 3 -> KaspaTea
                    isSelected -> KaspaTea
                    else -> SurfaceCardBorder
                }
                val tabTextColor = when {
                    isSelected && index == 1 -> RedTamper
                    isSelected && index == 2 -> KaspaTea
                    isSelected && index == 3 -> KaspaTea
                    isSelected -> KaspaTea
                    else -> TextSecondary
                }
                val badgeColor = when (index) {
                    1 -> RedTamper.copy(alpha = if (isSelected) 0.95f else 0.25f)
                    2 -> KaspaTea.copy(alpha = if (isSelected) 0.95f else 0.25f)
                    3 -> KaspaTea.copy(alpha = if (isSelected) 0.95f else 0.25f)
                    else -> if (isSelected) KaspaTea else SurfaceCardBorder.copy(alpha = 0.7f)
                }
                val badgeTextColor = when {
                    isSelected -> SurfaceDark
                    index == 1 -> RedTamper
                    index == 2 -> KaspaTea
                    index == 3 -> KaspaTea
                    else -> TextMuted
                }

                Surface(
                    onClick = { selectedFilterIndex = index },
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) tabBorderColor.copy(alpha = 0.15f) else SurfaceCard,
                    border = BorderStroke(1.dp, tabBorderColor),
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .testTag("history_tab_${title.lowercase()}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 2.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = title,
                            fontSize = 11.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = tabTextColor,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = badgeColor
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = "$count",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = badgeTextColor,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
        }

        if (isLoading && transactions.isEmpty() && kcc20Transactions.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = KaspaTea)
            }
            return
        }

        // Dedicated KCC-20 Tab
        if (selectedFilterIndex == 3) {
            if (kcc20Transactions.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Surface(
                        shape = CircleShape,
                        color = SurfaceCard,
                        border = BorderStroke(1.dp, SurfaceCardBorder),
                        modifier = Modifier.size(56.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Token,
                                contentDescription = null,
                                tint = KaspaTea,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "No KCC-20 Transactions",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "No KCC-20 covenant transactions recorded yet on the KasCov BlockDAG indexer for this wallet.",
                        fontSize = 12.sp,
                        color = TextSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                val groupedKcc20 = remember(kcc20Transactions) {
                    kcc20Transactions.groupBy { tx ->
                        val sdf = SimpleDateFormat("MMM dd, yyyy", Locale.getDefault())
                        sdf.format(Date(if (tx.timestamp > 1000000000000L) tx.timestamp else tx.timestamp * 1000L))
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    groupedKcc20.forEach { (date, txs) ->
                        item {
                            Text(
                                text = date,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextMuted,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                            )
                        }
                        items(txs, key = { "${it.txId}_${it.tokenContractId}_${it.operation}" }) { tx ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 2.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Kcc20TransactionCard(tx = tx, isMainnet = isMainnet, onClick = { onOpenKcc20Tx(tx) })
                            }
                        }
                    }
                }
            }
            return
        }

        // Standard Filter Tabs (All, Sent, Received)
        val hasAnyItems = (selectedFilterIndex == 0 && (filteredTransactions.isNotEmpty() || kcc20Transactions.isNotEmpty())) ||
            (selectedFilterIndex != 0 && filteredTransactions.isNotEmpty())

        if (!hasAnyItems) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Surface(
                    shape = CircleShape,
                    color = SurfaceCard,
                    border = BorderStroke(1.dp, SurfaceCardBorder),
                    modifier = Modifier.size(56.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = when (selectedFilterIndex) {
                                1 -> Icons.AutoMirrored.Filled.CallMade
                                2 -> Icons.AutoMirrored.Filled.CallReceived
                                else -> Icons.Default.WaterDrop
                            },
                            contentDescription = null,
                            tint = if (selectedFilterIndex == 1) RedTamper else KaspaTea,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = when (selectedFilterIndex) {
                        1 -> "No Sent Transactions"
                        2 -> "No Received Transactions"
                        else -> "No Transactions Yet"
                    },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = when (selectedFilterIndex) {
                        1 -> when {
                            isIgra -> "You have not broadcasted any sent transactions on Igra L2 yet."
                            isKasplex -> "You have not broadcasted any sent transactions on Kasplex EVM yet."
                            else -> "You have not broadcasted any sent transactions from this wallet yet."
                        }
                        2 -> when {
                            isIgra -> "No incoming iKAS transactions recorded yet on Igra L2."
                            isKasplex -> "No incoming KAS transactions recorded yet on Kasplex EVM."
                            else -> "No incoming transactions recorded yet for this wallet address."
                        }
                        else -> when {
                            isIgra -> "Your Igra L2 wallet is ready for execution."
                            isKasplex -> "Your Kasplex EVM wallet is ready for transactions."
                            isMainnet -> "Your Kaspa mainnet wallet is ready for transactions."
                            else -> "Your Kaspa wallet is ready. Request test coins from the faucet to begin."
                        }
                    },
                    fontSize = 12.sp,
                    color = TextSecondary,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(16.dp))
                when (selectedFilterIndex) {
                    1 -> {
                        if (onSendKaspa != null) {
                            Button(
                                onClick = onSendKaspa,
                                colors = ButtonDefaults.buttonColors(containerColor = RedTamper.copy(alpha = 0.85f)),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(imageVector = Icons.AutoMirrored.Filled.Send, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Send $currencySymbol", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    2 -> {
                        if (onReceiveKaspa != null) {
                            Button(
                                onClick = onReceiveKaspa,
                                colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(imageVector = Icons.AutoMirrored.Filled.CallReceived, contentDescription = null, tint = SurfaceDark, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Receive $currencySymbol", color = SurfaceDark, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    else -> {
                        if (!isMainnet && !isEvm) {
                            Button(
                                onClick = onGetFaucetCoins,
                                colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(imageVector = Icons.Default.WaterDrop, contentDescription = null, tint = SurfaceDark, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Get Free Testnet KAS", color = SurfaceDark, fontWeight = FontWeight.Bold)
                            }
                        } else if (onReceiveKaspa != null) {
                            Button(
                                onClick = onReceiveKaspa,
                                colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(imageVector = Icons.AutoMirrored.Filled.CallReceived, contentDescription = null, tint = SurfaceDark, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Receive $currencySymbol", color = SurfaceDark, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        } else {
            val groupedTransactions = remember(filteredTransactions) {
                filteredTransactions.groupBy { tx ->
                    val sdf = SimpleDateFormat("MMM dd, yyyy", Locale.getDefault())
                    sdf.format(Date(if (tx.blockTime > 1000000000000L) tx.blockTime else tx.blockTime * 1000L))
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                // If on "All" tab and there are KCC-20 transactions, show them in a prominent section
                if (selectedFilterIndex == 0 && kcc20Transactions.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "KCC-20 COVENANT TRANSACTIONS",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = KaspaTea,
                                letterSpacing = 1.sp
                            )
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = KaspaTea.copy(alpha = 0.15f)
                            ) {
                                Text(
                                    text = "${kcc20Transactions.size}",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = KaspaTea,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                    items(kcc20Transactions, key = { "kcc20_${it.txId}_${it.tokenContractId}_${it.operation}" }) { tx ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Kcc20TransactionCard(tx = tx, isMainnet = isMainnet, onClick = { onOpenKcc20Tx(tx) })
                        }
                    }
                    if (filteredTransactions.isNotEmpty()) {
                        item {
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "KASPA BLOCKDAG TRANSACTIONS",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextMuted,
                                letterSpacing = 1.sp,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                            )
                        }
                    }
                }

                groupedTransactions.forEach { (date, txs) ->
                    item {
                        Text(
                            text = date,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextMuted,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                        )
                    }
                    items(txs, key = { it.txId }) { tx ->
                        Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 3.dp)) {
                            TransactionCard(tx = tx, selectedNetwork = selectedNetwork, onClick = { onOpenTx(tx) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TransactionCard(
    tx: KaspaTransactionItem,
    selectedNetwork: String = "",
    onClick: () -> Unit
) {
    val isReceive = tx.type == "RECEIVED"
    val isIgra = selectedNetwork.contains("Igra", ignoreCase = true)
    val isKasplex = selectedNetwork.contains("Kasplex", ignoreCase = true)
    val currencySymbol = when {
        isIgra -> "iKAS"
        selectedNetwork.contains("Testnet", ignoreCase = true) && !isKasplex -> "tKAS"
        else -> "KAS"
    }
    val dateStr = remember(tx.blockTime) {
        val sdf = SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault())
        sdf.format(Date(if (tx.blockTime > 1000000000000L) tx.blockTime else tx.blockTime * 1000L))
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = SurfaceDark,
        border = BorderStroke(1.dp, SurfaceCardBorder.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(if (isReceive) KaspaTea.copy(alpha = 0.12f) else RedTamper.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isReceive) Icons.AutoMirrored.Filled.CallReceived else Icons.AutoMirrored.Filled.CallMade,
                            contentDescription = tx.type,
                            tint = if (isReceive) KaspaTea else RedTamper,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Column(modifier = Modifier.weight(1f, fill = false)) {
                        Text(
                            text = if (isReceive) "Received $currencySymbol" else "Sent $currencySymbol",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isReceive) KaspaTea else RedTamper,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = dateStr,
                            fontSize = 11.sp,
                            color = TextMuted,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "${if (isReceive) "+" else "-"}%.4f $currencySymbol".format(tx.amountKas),
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (isReceive) KaspaTea else RedTamper,
                        maxLines = 1,
                        softWrap = false
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Surface(
                        color = if (tx.isAccepted) KaspaTea.copy(alpha = 0.12f) else AmberCentral.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = if (tx.isAccepted) "Accepted" else "Pending",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (tx.isAccepted) KaspaTea else AmberCentral,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            // Extended Details: TxID & Fee / Counterparty
            Spacer(modifier = Modifier.height(6.dp))
            HorizontalDivider(color = SurfaceCardBorder.copy(alpha = 0.25f), thickness = 0.5.dp)
            Spacer(modifier = Modifier.height(6.dp))
            
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Tx: ${tx.txId.take(10)}...${tx.txId.takeLast(6)}",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = TextMuted,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = "Fee: ${KaspaTransactionEngine.formatKas(tx.feeKas)} KAS",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Default,
                    color = if (isReceive) KaspaTea else AmberCentral
                )
            }
        }
    }
}

@Composable
internal fun Kcc20TransactionCard(
    tx: Kcc20TransactionHistoryItem,
    isMainnet: Boolean = false,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current
    val dateStr = remember(tx.timestamp) {
        val sdf = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault())
        sdf.format(Date(if (tx.timestamp > 1000000000000L) tx.timestamp else tx.timestamp * 1000L))
    }
    val isAccepted = tx.status.contains("ACCEPT", true) || tx.status.contains("CONFIRM", true) || tx.status.contains("SUCCESS", true)
    val statusBg = if (isAccepted) KaspaTea.copy(alpha = 0.15f) else AmberCentral.copy(alpha = 0.15f)
    val statusColor = if (isAccepted) KaspaTea else AmberCentral

    val cleanCov = tx.tokenContractId.trim().lowercase().removePrefix("0x")
    val listEntry = remember(cleanCov) {
        if (cleanCov.matches(Regex("[0-9a-f]{64}"))) {
            com.example.network.kaspa.Kcc20TokenListRepository.findByCovenantId(cleanCov, context)
        } else null
    }
    val isUnknownToken = tx.ticker.isBlank()
    val displayTitle = if (isUnknownToken) {
        val shortCov = cleanCov.take(8).ifBlank { "covenant" }
        "${tx.operation} Unknown token $shortCov"
    } else {
        "${tx.operation} ${tx.ticker}"
    }
    val opUpper = tx.operation.trim().uppercase()
    val isOutgoing = opUpper == "SEND" || opUpper == "SELL" || opUpper == "SPEND" || opUpper == "BURN"
    val isIncoming = opUpper == "RECEIVE" || opUpper == "BUY" || opUpper == "MINT"
    val signPrefix = when {
        isOutgoing -> "-"
        isIncoming -> "+"
        else -> ""
    }
    val amountColor = if (isOutgoing) RedTamper else KaspaTea
    val rawQty = tx.amountRaw.trim().takeIf { it.isNotBlank() && it != "0" }
    val amountDisplay = when {
        isUnknownToken -> "$signPrefix${rawQty ?: tx.amount.toLong().toString()}"
        listEntry != null && rawQty != null -> "$signPrefix${formatKcc20BalanceDisplay(rawQty, listEntry.decimals)} ${tx.ticker}"
        else -> {
            val formattedNum = java.math.BigDecimal.valueOf(tx.amount).stripTrailingZeros().toPlainString()
            "$signPrefix$formattedNum ${tx.ticker}"
        }
    }
    val badgeText = if (!isUnknownToken) tx.ticker.take(2).uppercase() else "?"

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = SurfaceDark,
        border = BorderStroke(1.dp, SurfaceCardBorder.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 420.dp)
            .testTag("kcc20_tx_item_${tx.txId.take(8)}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Kcc20TokenAvatar(
                        covenantId = cleanCov,
                        explicitImageUrl = listEntry?.imageUrl,
                        isMainnet = isMainnet,
                        badgeText = badgeText,
                        contentDescription = "$displayTitle token icon",
                        size = 28.dp,
                        fontSize = 10.sp,
                        isVerified = (listEntry != null)
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    Column(modifier = Modifier.weight(1f, fill = false)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = displayTitle,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = KaspaTea.copy(alpha = 0.15f)
                            ) {
                                Text(
                                    text = "KCC-20",
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = KaspaTea,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                            if (listEntry == null) {
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = AmberCentral.copy(alpha = 0.16f),
                                    border = BorderStroke(0.5.dp, AmberCentral.copy(alpha = 0.55f))
                                ) {
                                    Text(
                                        text = "Unverified",
                                        fontSize = 8.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = AmberCentral,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            text = dateStr,
                            fontSize = 10.sp,
                            color = TextMuted,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = amountDisplay,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = amountColor,
                        maxLines = 1,
                        softWrap = false
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Surface(
                        color = statusBg,
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = tx.status.uppercase(),
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = statusColor,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            HorizontalDivider(color = SurfaceCardBorder.copy(alpha = 0.25f), thickness = 0.5.dp)
            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "Tx: ${if (tx.txId.length > 18) "${tx.txId.take(10)}...${tx.txId.takeLast(6)}" else tx.txId}",
                        fontSize = 9.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = TextSecondary,
                        maxLines = 1,
                        softWrap = false
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = "Copy Transaction ID",
                        tint = KaspaTea.copy(alpha = 0.8f),
                        modifier = Modifier
                            .size(12.dp)
                            .clickable {
                                clipboardManager.setText(AnnotatedString(tx.txId))
                                android.widget.Toast.makeText(context, "TxID copied!", android.widget.Toast.LENGTH_SHORT).show()
                            }
                    )
                }

                Text(
                    text = "Kascov Indexer",
                    fontSize = 9.5.sp,
                    color = TextMuted
                )
            }
        }
    }
}

@Composable
private fun Kcc20TransactionDetailDialog(
    tx: Kcc20TransactionHistoryItem,
    isMainnet: Boolean = false,
    onCopyTxId: (String) -> Unit,
    onViewOnExplorer: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val dateStr = remember(tx.timestamp) {
        val sdf = SimpleDateFormat("MMM dd, yyyy HH:mm:ss", Locale.getDefault())
        sdf.format(Date(if (tx.timestamp > 1000000000000L) tx.timestamp else tx.timestamp * 1000L))
    }
    val isAccepted = tx.status.contains("ACCEPT", true) || tx.status.contains("CONFIRM", true) || tx.status.contains("SUCCESS", true)
    val cleanCov = tx.tokenContractId.trim().lowercase().removePrefix("0x")
    val listEntry = remember(cleanCov) {
        if (cleanCov.matches(Regex("[0-9a-f]{64}"))) {
            com.example.network.kaspa.Kcc20TokenListRepository.findByCovenantId(cleanCov, context)
        } else null
    }
    val isUnknownToken = tx.ticker.isBlank()
    val displaySubtitle = if (isUnknownToken) {
        val shortCov = cleanCov.take(8).ifBlank { "covenant" }
        "${tx.operation} Unknown token $shortCov"
    } else {
        "${tx.operation} ${tx.ticker}"
    }
    val opUpper = tx.operation.trim().uppercase()
    val isOutgoing = opUpper == "SEND" || opUpper == "SELL" || opUpper == "SPEND" || opUpper == "BURN"
    val isIncoming = opUpper == "RECEIVE" || opUpper == "BUY" || opUpper == "MINT"
    val signPrefix = when {
        isOutgoing -> "-"
        isIncoming -> "+"
        else -> ""
    }
    val rawQty = tx.amountRaw.trim().takeIf { it.isNotBlank() && it != "0" }
    val amountDisplay = when {
        isUnknownToken -> "$signPrefix${rawQty ?: tx.amount.toLong().toString()}"
        listEntry != null && rawQty != null -> "$signPrefix${formatKcc20BalanceDisplay(rawQty, listEntry.decimals)} ${tx.ticker}"
        else -> {
            val formattedNum = java.math.BigDecimal.valueOf(tx.amount).stripTrailingZeros().toPlainString()
            "$signPrefix$formattedNum ${tx.ticker}"
        }
    }
    val badgeText = if (!isUnknownToken) tx.ticker.take(2).uppercase() else "?"

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = true, dismissOnBackPress = true),
        modifier = Modifier.widthIn(max = 400.dp),
        containerColor = SurfaceDark,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Kcc20TokenAvatar(
                        covenantId = cleanCov,
                        explicitImageUrl = listEntry?.imageUrl,
                        isMainnet = isMainnet,
                        badgeText = badgeText,
                        contentDescription = "$displaySubtitle icon",
                        size = 28.dp,
                        fontSize = 10.sp,
                        isVerified = (listEntry != null)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "KCC-20 Transaction",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }
                Surface(
                    color = if (isAccepted) KaspaTea.copy(alpha = 0.15f) else AmberCentral.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = tx.status.uppercase(),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isAccepted) KaspaTea else AmberCentral,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = SurfaceCard,
                    border = BorderStroke(1.dp, SurfaceCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = displaySubtitle,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextSecondary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = amountDisplay,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (isOutgoing) RedTamper else KaspaTea
                        )
                    }
                }

                Kcc20DetailFieldItem(
                    label = "TRANSACTION ID",
                    value = tx.txId,
                    isMonospace = true,
                    onCopy = { onCopyTxId(tx.txId) }
                )

                Kcc20DetailFieldItem(
                    label = "TIMESTAMP",
                    value = "$dateStr (${tx.timestamp})",
                    isMonospace = false
                )

                Kcc20DetailFieldItem(
                    label = "STATUS",
                    value = tx.status,
                    isMonospace = false
                )

                if (tx.tokenContractId.isNotBlank()) {
                    Kcc20DetailFieldItem(
                        label = "COVENANT CONTRACT ID",
                        value = tx.tokenContractId,
                        isMonospace = true,
                        onCopy = { onCopyTxId(tx.tokenContractId) }
                    )
                }

                if (tx.fromAddress.isNotBlank()) {
                    Kcc20DetailFieldItem(
                        label = "FROM ADDRESS",
                        value = tx.fromAddress,
                        isMonospace = true,
                        onCopy = { onCopyTxId(tx.fromAddress) }
                    )
                }

                if (tx.toAddress.isNotBlank()) {
                    Kcc20DetailFieldItem(
                        label = "TO ADDRESS",
                        value = tx.toAddress,
                        isMonospace = true,
                        onCopy = { onCopyTxId(tx.toAddress) }
                    )
                }

                if (tx.rawJson.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = SurfaceCard,
                        border = BorderStroke(1.dp, SurfaceCardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("RAW COVENANT METADATA", fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = tx.formattedJson(),
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                color = TextSecondary,
                                maxLines = 6,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onViewOnExplorer(tx.txId) },
                colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Default.OpenInBrowser, contentDescription = null, tint = SurfaceDark, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("View on KasCov Explorer", color = SurfaceDark, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = TextSecondary)
            }
        }
    )
}

@Composable
private fun Kcc20DetailFieldItem(
    label: String,
    value: String,
    isMonospace: Boolean = false,
    onCopy: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SurfaceCard, RoundedCornerShape(10.dp))
            .border(1.dp, SurfaceCardBorder.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(label, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = TextMuted, letterSpacing = 0.5.sp)
        Spacer(modifier = Modifier.height(3.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = value,
                fontSize = 11.sp,
                fontFamily = if (isMonospace) FontFamily.Monospace else FontFamily.Default,
                color = TextPrimary,
                modifier = Modifier.weight(1f),
                overflow = TextOverflow.Ellipsis,
                maxLines = 3
            )
            if (onCopy != null) {
                IconButton(onClick = onCopy, modifier = Modifier.size(26.dp)) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = "Copy",
                        tint = KaspaTea,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun KaspaFeeCalculatorSection(
    amountKas: Double,
    balanceKas: Double,
    selectedSompiPerMass: Long,
    onFeerateChange: (Long) -> Unit,
    breakdown: KaspaTransactionEngine.FeeCalculationBreakdown,
    networkCondition: KaspaTransactionEngine.KaspaNetworkFeeCondition,
    isFetchingFeeCondition: Boolean,
    onRefreshFeeCondition: () -> Unit,
    selectedNetwork: String = "",
    currencySymbol: String = "KAS"
) {
    val isEvm = selectedNetwork.contains("Kasplex", ignoreCase = true) || selectedNetwork.contains("Igra", ignoreCase = true)
    Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, SurfaceCardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("kaspa_fee_calculator")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = "Fee Calculator",
                        tint = KaspaTea,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isEvm) "EVM Gas & Execution Parameters" else "Fee & Mass Calculator",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (isEvm) {
                val isIgra = selectedNetwork.contains("Igra", ignoreCase = true)
                val chainId = if (isIgra) (if (selectedNetwork.contains("Galleon", true)) 38836L else 38833L) else (if (selectedNetwork.contains("Testnet", true)) 167012L else 202555L)
                val rpcEndpoint = when {
                    selectedNetwork.contains("Igra Mainnet", true) -> "https://rpc.igralabs.com:8545"
                    selectedNetwork.contains("Galleon", true) -> "https://galleon-testnet.igralabs.com:8545"
                    selectedNetwork.contains("Kasplex Testnet", true) -> "https://rpc.kasplextest.xyz"
                    else -> "https://evmrpc.kasplex.org"
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Active Protocol:", fontSize = 11.sp, color = TextSecondary)
                        Text(if (isIgra) "Igra L2 EVM Execution" else "Kasplex EVM Layer 2", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Sign Derivation Path:", fontSize = 11.sp, color = TextSecondary)
                        Text("m/44'/60'/0'/0/0 (secp256k1)", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = KaspaTea)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Chain ID / Standard Gas:", fontSize = 11.sp, color = TextSecondary)
                        Text("$chainId • 21,000 gas units", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = TextPrimary)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Broadcast Endpoint:", fontSize = 11.sp, color = TextSecondary)
                        Text(rpcEndpoint.substringAfter("://"), fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = ElectricCyan)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = SurfaceCardBorder, thickness = 0.5.dp)
                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = if (isIgra) {
                        "Estimate only. Transactions on Igra L2 use EVM sign derivation path m/44'/60'/0'/0/0 (EIP-155) and broadcast directly to Igra Execution Layer RPC. Gas execution fee is settled in iKAS."
                    } else {
                        "Estimate only. Transactions on Kasplex use EVM sign derivation path m/44'/60'/0'/0/0 (EIP-155) and broadcast directly to Kasplex Layer 2 RPC. Gas execution fee is settled in KAS."
                    },
                    fontSize = 10.sp,
                    color = TextSecondary,
                    lineHeight = 14.sp
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Fee Options", fontSize = 11.sp, color = TextSecondary)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { onRefreshFeeCondition() }
                    ) {
                        if (isFetchingFeeCondition) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(10.dp),
                                color = KaspaTea,
                                strokeWidth = 1.5.dp
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = SurfaceCardBorder, thickness = 0.5.dp)
                Spacer(modifier = Modifier.height(10.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Sign Derivation Path:", fontSize = 11.sp, color = TextSecondary)
                    Text("m/44'/111111'/0'/0/0 (Schnorr)", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = KaspaTea)
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Estimate only. The final fee depends on the actual inputs, outputs, and signed transaction mass.",
                    fontSize = 10.sp,
                    color = TextSecondary,
                    lineHeight = 14.sp
                )

                // Dust warning if output is < 0.02 KAS
                if (breakdown.isDustWarning) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        color = AmberCentral.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, AmberCentral.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = null,
                                tint = AmberCentral,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Notice: Outputs below 0.02 KAS incur higher storage mass to maintain network performance.",
                                fontSize = 10.sp,
                                color = AmberCentral,
                                lineHeight = 14.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SendTabContent(
    senderAddress: String,
    balanceKas: Double,
    estimatedInputCount: Int,
    isSending: Boolean,
    recipientInput: String,
    onRecipientChange: (String) -> Unit,
    amountInput: String,
    onAmountChange: (String) -> Unit,
    selectedSompiPerMass: Long,
    onFeerateChange: (Long) -> Unit,
    networkFeeCondition: KaspaTransactionEngine.KaspaNetworkFeeCondition,
    isFetchingFeeCondition: Boolean,
    onRefreshFeeCondition: () -> Unit,
    selectedNetwork: String = "",
    onSendClick: () -> Unit
) {
    val isIgra = selectedNetwork.contains("Igra", ignoreCase = true)
    val isKasplex = selectedNetwork.contains("Kasplex", ignoreCase = true)
    val isEvm = isIgra || isKasplex || senderAddress.startsWith("0x")
    val currencySymbol = when {
        isIgra -> "iKAS"
        selectedNetwork.contains("Testnet", ignoreCase = true) && !isKasplex -> "tKAS"
        else -> "KAS"
    }

    val amountNum = amountInput.toDoubleOrNull() ?: 0.0
    val isRecipientEntered = recipientInput.trim().isNotBlank()
    val cleanRecipient = recipientInput.trim().lowercase()
    val isTestnetWallet = senderAddress.startsWith("kaspatest:")
    val expectedPrefix = if (isTestnetWallet) "kaspatest" else "kaspa"
    val isPrefixMismatch = if (!isEvm) (if (isTestnetWallet) cleanRecipient.startsWith("kaspa:") else cleanRecipient.startsWith("kaspatest:")) else false

    val isRealAddressValid = if (isEvm) {
        cleanRecipient.startsWith("0x") && cleanRecipient.length == 42 && cleanRecipient.drop(2).all { it in "0123456789abcdef" }
    } else {
        com.example.viewmodel.DecentralViewModel.isValidKaspaAddress(cleanRecipient) ||
            com.example.network.CryptoUtils.isValidKaspaAddress(cleanRecipient, expectedPrefix)
    }

    val isAddressValidOnNetwork = isRealAddressValid && !isPrefixMismatch
    val isAddressError = isRecipientEntered && (!isRealAddressValid || isPrefixMismatch)
    val isAddressSuccess = isRecipientEntered && isAddressValidOnNetwork

    val safeEstimatedInputCount = estimatedInputCount.coerceAtLeast(1)
    val breakdown = remember(amountNum, safeEstimatedInputCount, selectedSompiPerMass) {
        KaspaTransactionEngine.calculateFeeBreakdown(
            amountKas = amountNum,
            inputsCount = safeEstimatedInputCount,
            outputsCount = 2,
            sompiPerMass = selectedSompiPerMass
        )
    }
    val isInsufficientBalance = amountNum > 0.0 && (amountNum + breakdown.feeKas) > balanceKas
    val isAmountError = (amountInput.isNotBlank() && amountNum <= 0.0) || isInsufficientBalance
    val canSend = !isSending && isAddressSuccess && amountNum > 0.0 && !isInsufficientBalance

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            // Recipient Address Input
            OutlinedTextField(
                value = recipientInput,
                onValueChange = onRecipientChange,
                label = { Text(if (isIgra) "Recipient Igra L2 Address" else if (isKasplex) "Recipient Kasplex EVM Address" else "Recipient Address") },
                placeholder = { Text(if (isEvm) "0x..." else (if (isTestnetWallet) "kaspatest:q..." else "kaspa:q...")) },
                supportingText = {
                    when {
                        isAddressSuccess -> Text(if (isIgra) "✓ Valid Igra L2 address" else if (isKasplex) "✓ Valid Kasplex EVM address" else "✓ Valid Kaspa address", color = KaspaTea, fontWeight = FontWeight.SemiBold)
                        isPrefixMismatch -> Text("Network mismatch: Current wallet is on ${if (isTestnetWallet) "Testnet 10 (kaspatest:)" else "Mainnet (kaspa:)"}", color = RedTamper)
                        isAddressError -> Text(if (isEvm) "Invalid EVM hex address (must start with 0x and be 42 characters)" else "Invalid Kaspa address (must start with ${if (isTestnetWallet) "kaspatest:" else "kaspa:"})", color = RedTamper)
                        else -> Text(if (isIgra) "Enter destination 0x address on Igra L2" else if (isKasplex) "Enter destination 0x address on Kasplex EVM" else "Only valid Kaspa address", color = TextMuted)
                    }
                },
                isError = isAddressError,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("send_recipient_input"),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = KaspaTea,
                    unfocusedBorderColor = SurfaceCardBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    errorBorderColor = RedTamper
                ),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next),
                singleLine = true
            )
        }

        item {
            // Amount Input with Max button
            OutlinedTextField(
                value = amountInput,
                onValueChange = onAmountChange,
                label = { Text("Amount ($currencySymbol)") },
                placeholder = { Text("0.0") },
                isError = isAmountError,
                trailingIcon = {
                    Surface(
                        onClick = {
                            val maxSendable = (balanceKas - breakdown.feeKas).coerceAtLeast(0.0)
                            onAmountChange("%.8f".format(maxSendable).trimEnd('0').trimEnd('.'))
                        },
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
                    when {
                        isInsufficientBalance -> Text("Insufficient balance: Required %.6f %s exceeds available %.6f %s".format(amountNum + breakdown.feeKas, currencySymbol, balanceKas, currencySymbol), color = RedTamper)
                        amountInput.isNotBlank() && amountNum <= 0.0 -> Text("Amount must be greater than 0 $currencySymbol", color = RedTamper)
                        else -> Text("Available: %.8f %s".format(balanceKas, currencySymbol), color = TextMuted)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("send_amount_input"),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = KaspaTea,
                    unfocusedBorderColor = SurfaceCardBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    errorBorderColor = RedTamper
                ),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                singleLine = true
            )
        }

        item {
            // Live Interactive Kaspa Fee & Mass Calculator
            KaspaFeeCalculatorSection(
                amountKas = amountNum,
                balanceKas = balanceKas,
                selectedSompiPerMass = selectedSompiPerMass,
                onFeerateChange = onFeerateChange,
                breakdown = breakdown,
                networkCondition = networkFeeCondition,
                isFetchingFeeCondition = isFetchingFeeCondition,
                onRefreshFeeCondition = onRefreshFeeCondition,
                selectedNetwork = selectedNetwork,
                currencySymbol = currencySymbol
            )
        }

        item {
            Button(
                onClick = onSendClick,
                enabled = canSend,
                colors = ButtonDefaults.buttonColors(
                    containerColor = KaspaTea,
                    disabledContainerColor = SurfaceCardBorder
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("send_submit_button")
            ) {
                if (isSending) {
                    CircularProgressIndicator(color = SurfaceDark, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Signing & Broadcasting...", color = SurfaceDark, fontWeight = FontWeight.Bold)
                } else {
                    Icon(imageVector = Icons.AutoMirrored.Filled.Send, contentDescription = null, tint = SurfaceDark)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Send $currencySymbol", color = SurfaceDark, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ReceiveTabContent(
    address: String,
    isMainnet: Boolean,
    selectedNetwork: String = "",
    onOpenFaucet: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isCopied by remember { mutableStateOf(false) }

    val isIgra = selectedNetwork.contains("Igra", ignoreCase = true)
    val isKasplex = selectedNetwork.contains("Kasplex", ignoreCase = true)
    val isEvmAddress = address.startsWith("0x") || isIgra || isKasplex
    val derivationPath = if (isEvmAddress) "m/44'/60'/0'/0/0 (secp256k1 EIP-155)" else "m/44'/111111'/0'/0/0 (Schnorr)"

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            val titleText = when {
                isIgra -> "Your Igra L2 Address"
                isKasplex -> "Your Kasplex EVM Address"
                isMainnet -> "Your Kaspa Mainnet Address"
                else -> "Your Kaspa Testnet Address"
            }
            val subtitleText = when {
                isIgra -> "Scan or copy this address to receive iKAS and tokens on Igra Execution Layer."
                isKasplex -> "Scan or copy this address to receive KAS and tokens on Kasplex Layer 2."
                isMainnet -> "Scan or copy this address to receive Kaspa."
                else -> "Scan or copy this address to receive test coins."
            }
            Text(
                text = titleText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitleText,
                fontSize = 12.sp,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Derivation Path: $derivationPath",
                fontSize = 11.sp,
                color = TextMuted,
                fontFamily = FontFamily.Monospace
            )
        }

        item {
            // QR Code View
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color.White,
                shadowElevation = 8.dp,
                modifier = Modifier.padding(vertical = 8.dp)
            ) {
                KaspaQrCodeView(
                    data = address,
                    size = 220.dp,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        item {
            // Address Box
            Surface(
                color = SurfaceDark,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, SurfaceCardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = address,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        color = KaspaTea,
                        lineHeight = 18.sp
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Kaspa Address", address))
                        isCopied = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                ) {
                    Icon(
                        imageVector = if (isCopied) Icons.Default.Check else Icons.Default.ContentCopy,
                        contentDescription = null,
                        tint = SurfaceDark,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isCopied) "Copied!" else "Copy Address", color = SurfaceDark, fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = {
                        val sendIntent = Intent().apply {
                            action = Intent.ACTION_SEND
                            putExtra(Intent.EXTRA_TEXT, address)
                            type = "text/plain"
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "Share Kaspa Address"))
                    },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, SurfaceCardBorder),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                ) {
                    Icon(imageVector = Icons.Default.Share, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Share", color = TextPrimary)
                }
            }
        }

        if (!isMainnet) {
            item {
                // Faucet Call-To-Action
                Surface(
                    color = SurfaceElevated,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, KaspaTea.copy(alpha = 0.3f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(imageVector = Icons.Default.WaterDrop, contentDescription = null, tint = KaspaTea)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text("Need Test Coins?", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                                Text("Open official Kaspa faucet", fontSize = 11.sp, color = TextSecondary)
                            }
                        }
                        Button(
                            onClick = onOpenFaucet,
                            colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("Open Faucet", color = SurfaceDark, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NetworkSwitchOverlay(
    selectedNetwork: String,
    onSelectNetwork: (String) -> Unit,
    onClose: () -> Unit
) {
    data class NetChoice(
        val name: String,
        val category: String,
        val derivationPath: String,
        val addressFormat: String,
        val description: String,
        val isEvm: Boolean,
        val isMainnet: Boolean
    )

    val allNetworks = listOf(
        // Kaspa L1 Native
        NetChoice(
            name = "Kaspa Mainnet",
            category = "Kaspa Native L1",
            derivationPath = "m/44'/111111'/0'/0/0",
            addressFormat = "kaspa:...",
            description = "Production BlockDAG • 1 BPS L1 • Real KAS",
            isEvm = false,
            isMainnet = true
        ),
        NetChoice(
            name = "Kaspa Testnet 10",
            category = "Kaspa Native L1",
            derivationPath = "m/44'/111111'/0'/0/0",
            addressFormat = "kaspatest:...",
            description = "Public Testnet 10 • Standard L1 • Test tokens",
            isEvm = false,
            isMainnet = false
        ),
        NetChoice(
            name = "Kaspa Testnet 11",
            category = "Kaspa Native L1",
            derivationPath = "m/44'/111111'/0'/0/0",
            addressFormat = "kaspatest:...",
            description = "Public Testnet 11 • High-speed 10 BPS DAG",
            isEvm = false,
            isMainnet = false
        ),
        // Kaspa EVM Ecosystem
        NetChoice(
            name = "Kasplex Mainnet",
            category = "Kaspa EVM Layer 2",
            derivationPath = "m/44'/60'/0'/0/0",
            addressFormat = "0x...",
            description = "Chain ID 202555 • EVM Layer 2 Smart Contracts",
            isEvm = true,
            isMainnet = true
        ),
        NetChoice(
            name = "Igra Mainnet",
            category = "Kaspa EVM Layer 2",
            derivationPath = "m/44'/60'/0'/0/0",
            addressFormat = "0x...",
            description = "Chain ID 38833 • Igra L2 Execution Layer",
            isEvm = true,
            isMainnet = true
        ),
        NetChoice(
            name = "Kasplex Testnet",
            category = "Kaspa EVM Testnet",
            derivationPath = "m/44'/60'/0'/0/0",
            addressFormat = "0x...",
            description = "Chain ID 167012 • Kasplex EVM Testnet",
            isEvm = true,
            isMainnet = false
        ),
        NetChoice(
            name = "Igra Galleon Testnet",
            category = "Kaspa EVM Testnet",
            derivationPath = "m/44'/60'/0'/0/0",
            addressFormat = "0x...",
            description = "Chain ID 38836 • Igra Galleon Dev & Testnet",
            isEvm = true,
            isMainnet = false
        )
    )

    ModalBottomSheet(
        onDismissRequest = onClose,
        containerColor = SurfaceCard,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text("Switch Network", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            Text(
                "Choose network. The wallet instantly switches to that network's address, derivation path, and state.",
                fontSize = 12.5.sp,
                color = TextSecondary,
                modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
            )

            val grouped = allNetworks.groupBy { it.category }
            grouped.forEach { (category, list) ->
                Text(
                    text = category.uppercase(),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextMuted,
                    modifier = Modifier.padding(vertical = 6.dp)
                )

                list.forEach { net ->
                    val isSelected = selectedNetwork == net.name
                    val themeColor = when {
                        net.name.contains("Kasplex", ignoreCase = true) -> ElectricCyan
                        net.name.contains("Igra", ignoreCase = true) -> Color(0xFF7C4DFF)
                        net.isMainnet -> KaspaTea
                        else -> Color(0xFF00B0FF)
                    }

                    Surface(
                        onClick = {
                            onSelectNetwork(net.name)
                            onClose()
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) themeColor.copy(alpha = 0.12f) else SurfaceElevated,
                        border = BorderStroke(1.dp, if (isSelected) themeColor else SurfaceCardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = {
                                    onSelectNetwork(net.name)
                                    onClose()
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = themeColor)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = net.name,
                                        modifier = Modifier.weight(1f),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        color = if (isSelected) themeColor else TextPrimary
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = if (net.isMainnet) KaspaTea.copy(alpha = 0.15f) else Color(0xFF00B0FF).copy(alpha = 0.15f)
                                    ) {
                                        Text(
                                            text = if (net.isMainnet) "MAINNET" else "TESTNET",
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false,
                                            color = if (net.isMainnet) KaspaTea else Color(0xFF00B0FF),
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "${net.description} • ${net.addressFormat}",
                                    fontSize = 11.sp,
                                    color = TextSecondary
                                )
                                Text(
                                    text = "Path: ${net.derivationPath}",
                                    fontSize = 10.sp,
                                    color = TextMuted,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            if (isSelected) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = themeColor.copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = "ACTIVE",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false,
                                        color = themeColor,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun ManageTabContent(
    viewModel: DecentralViewModel,
    activeAccountHandle: String,
    activeAccountSeedPhrase: String,
    activeAccountId: String,
    selectedEvmChainId: Long,
    onSelectEvmNetwork: (Long) -> Unit,
    testnetAddress: String,
    allAccountsCount: Int,
    selectedNetwork: String = "",
    onOpenRecovery: () -> Unit,
    onSignOut: () -> Unit,
    onOpenNetworkSwitch: () -> Unit,
    onOpenNetworkDetails: () -> Unit
) {
    val activeNet = selectedNetwork.ifBlank { viewModel.selectedNetwork.value }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var showBip39PassphraseDialog by remember { mutableStateOf(false) }
    var passphraseStatusMessage by remember { mutableStateOf<String?>(null) }
    var passphraseRequiresUnlock by remember { mutableStateOf(false) }
    var hasCustomPassphrase by remember { mutableStateOf(false) }
    val isBackupConfirmed by viewModel.isRecoveryBackupConfirmed.collectAsState()
    val isKeyBiometricBound by viewModel.isActiveKeyBiometricBound.collectAsState()
    val customKaspaEndpoint by viewModel.customKaspaRestEndpoint.collectAsState()
    var showBiometricKeyWarningDialog by remember { mutableStateOf(false) }
    var showDisableBiometricKeyDialog by remember { mutableStateOf(false) }
    var showCustomEndpointDialog by remember { mutableStateOf(false) }
    var isUpdatingKeyType by remember { mutableStateOf(false) }
    var keyProtectionMessage by remember { mutableStateOf<String?>(null) }
    var keyProtectionIsError by remember { mutableStateOf(false) }

    LaunchedEffect(activeAccountId) {
        keyProtectionMessage = null
        keyProtectionIsError = false
        val status = viewModel.checkActivePassphraseStatus()
        status.onSuccess { nonEmpty ->
            hasCustomPassphrase = nonEmpty
            passphraseRequiresUnlock = false
            passphraseStatusMessage = if (nonEmpty) {
                "Verified BIP-39 passphrase unlocked on this device"
            } else {
                "No BIP-39 passphrase configured (standard seed)"
            }
        }.onFailure { err ->
            hasCustomPassphrase = false
            passphraseRequiresUnlock = true
            passphraseStatusMessage = err.message ?: "BIP-39 passphrase is required to unlock signing"
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth().testTag("wallet_manager_account_card"),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                border = BorderStroke(1.dp, SurfaceCardBorder)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = KaspaTea.copy(alpha = 0.14f),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.AccountBalanceWallet,
                                contentDescription = null,
                                tint = KaspaTea,
                                modifier = Modifier.size(25.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activeAccountHandle.ifBlank { "Kaspa Wallet" },
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (testnetAddress.isNotBlank()) {
                                "${testnetAddress.take(10)}…${testnetAddress.takeLast(6)}"
                            } else {
                                "Wallet address is being prepared"
                            },
                            fontSize = 11.sp,
                            color = TextSecondary,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(7.dp))
                        Text(
                            text = "$allAccountsCount account${if (allAccountsCount == 1) "" else "s"} available",
                            fontSize = 11.sp,
                            color = KaspaTea,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        item {
            Text("NETWORK", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TextMuted)
            Spacer(modifier = Modifier.height(7.dp))
            ManagementOptionCard(
                icon = Icons.Default.Language,
                iconColor = KaspaTea,
                title = selectedNetwork,
                subtitle = "Active wallet network · Tap to switch",
                onClick = onOpenNetworkSwitch
            )
            Spacer(modifier = Modifier.height(9.dp))
            ManagementOptionCard(
                icon = Icons.Default.Info,
                iconColor = KaspaTea,
                title = "Network Details",
                subtitle = "Address format, API endpoint and explorer",
                onClick = onOpenNetworkDetails
            )
            Spacer(modifier = Modifier.height(9.dp))
            ManagementOptionCard(
                icon = Icons.Default.Dns,
                iconColor = KaspaTea,
                title = "Kaspa REST Endpoint",
                subtitle = if (customKaspaEndpoint.isNotBlank()) {
                    "Custom balances endpoint · Native sends use official endpoint"
                } else {
                    "Default balances endpoint · Native sends use official endpoint"
                },
                onClick = { showCustomEndpointDialog = true }
            )
        }



        item {
            Text("SECURITY", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TextMuted)
            Spacer(modifier = Modifier.height(7.dp))
            ManagementOptionCard(
                icon = Icons.Default.Lock,
                iconColor = KaspaTea,
                title = "Recovery Phrase",
                subtitle = if (isBackupConfirmed) {
                    "Backup confirmed · Tap to view your 12 words"
                } else {
                    "Not yet confirmed · View and confirm your backup"
                },
                onClick = onOpenRecovery
            )
            Spacer(modifier = Modifier.height(9.dp))
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("biometric_bound_key_card"),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                border = BorderStroke(1.dp, SurfaceCardBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = KaspaTea.copy(alpha = 0.14f),
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Fingerprint,
                                    contentDescription = null,
                                    tint = KaspaTea,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Biometric-Bound Wallet Key",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Text(
                                text = if (isKeyBiometricBound) {
                                    "On · Seed key is tied to your phone's screen lock"
                                } else {
                                    "Off · Using normal Android Keystore key (recommended)"
                                },
                                fontSize = 11.5.sp,
                                color = TextSecondary,
                                lineHeight = 15.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = isKeyBiometricBound,
                            enabled = !isUpdatingKeyType && (isKeyBiometricBound || isBackupConfirmed),
                            onCheckedChange = { wantEnabled ->
                                keyProtectionMessage = null
                                keyProtectionIsError = false
                                if (wantEnabled) {
                                    showBiometricKeyWarningDialog = true
                                } else {
                                    showDisableBiometricKeyDialog = true
                                }
                            },
                            modifier = Modifier.testTag("biometric_bound_key_switch")
                        )
                    }
                    if (!isKeyBiometricBound && !isBackupConfirmed) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Confirm your 12-word recovery phrase backup first before turning this on.",
                            fontSize = 11.sp,
                            color = AmberCentral,
                            lineHeight = 15.sp
                        )
                    }
                    if (!keyProtectionMessage.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = keyProtectionMessage ?: "",
                            fontSize = 11.sp,
                            color = if (keyProtectionIsError) RedTamper else KaspaTea,
                            lineHeight = 15.sp
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(9.dp))
            ManagementOptionCard(
                icon = Icons.Default.Key,
                iconColor = if (passphraseRequiresUnlock) RedTamper else KaspaTea,
                title = "BIP-39 Passphrase",
                subtitle = passphraseStatusMessage ?: "Verify or unlock optional 13th/25th word",
                onClick = { showBip39PassphraseDialog = true }
            )
        }

        item {
            Text("ACCOUNT", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TextMuted)
            Spacer(modifier = Modifier.height(7.dp))
            ManagementOptionCard(
                icon = Icons.AutoMirrored.Filled.Logout,
                iconColor = RedTamper,
                title = "Sign Out / Disconnect",
                subtitle = "Confirm with your wallet password",
                onClick = onSignOut
            )
        }
    }

    if (showBip39PassphraseDialog) {
        var passphraseInput by remember { mutableStateOf("") }
        var isPassphraseVisible by remember { mutableStateOf(false) }
        var isVerifying by remember { mutableStateOf(false) }
        var dialogError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { if (!isVerifying) showBip39PassphraseDialog = false },
            containerColor = SurfaceCard,
            title = {
                Text("BIP-39 Passphrase", color = TextPrimary, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Enter your exact BIP-39 passphrase (13th/25th word). Passphrases are case-sensitive and spaces are preserved.",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                    if (!passphraseStatusMessage.isNullOrBlank()) {
                        Text(
                            text = passphraseStatusMessage!!,
                            fontSize = 11.sp,
                            color = if (passphraseRequiresUnlock) RedTamper else KaspaTea,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    OutlinedTextField(
                        value = passphraseInput,
                        onValueChange = {
                            passphraseInput = it
                            dialogError = null
                        },
                        label = { Text("BIP-39 Passphrase") },
                        singleLine = true,
                        visualTransformation = if (isPassphraseVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { isPassphraseVisible = !isPassphraseVisible }) {
                                Icon(
                                    imageVector = if (isPassphraseVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (isPassphraseVisible) "Hide Passphrase" else "Show Passphrase",
                                    tint = if (isPassphraseVisible) KaspaTea else TextMuted
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manage_bip39_passphrase_input")
                    )
                    if (!dialogError.isNullOrBlank()) {
                        Text(text = dialogError!!, color = RedTamper, fontSize = 11.5.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        isVerifying = true
                        dialogError = null
                        scope.launch {
                            val result = viewModel.verifyAndUnlockBip39Passphrase(passphraseInput)
                            isVerifying = false
                            result.onSuccess { msg ->
                                hasCustomPassphrase = passphraseInput.isNotEmpty()
                                passphraseRequiresUnlock = false
                                passphraseStatusMessage = msg
                                showBip39PassphraseDialog = false
                            }.onFailure { err ->
                                dialogError = err.message ?: "Passphrase verification failed"
                            }
                        }
                    },
                    enabled = !isVerifying,
                    colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                    modifier = Modifier.testTag("manage_bip39_passphrase_confirm")
                ) {
                    if (isVerifying) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = SurfaceDark
                        )
                    } else {
                        Text("Verify & Save", color = SurfaceDark, fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { if (!isVerifying) showBip39PassphraseDialog = false },
                    enabled = !isVerifying
                ) {
                    Text("Cancel", color = TextMuted)
                }
            }
        )
    }

    if (showBiometricKeyWarningDialog) {
        AlertDialog(
            onDismissRequest = { if (!isUpdatingKeyType) showBiometricKeyWarningDialog = false },
            containerColor = SurfaceCard,
            title = {
                Text(
                    "Turn On Biometric-Bound Key?",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "If you remove your phone's screen lock (PIN, pattern, or password), Android permanently deletes this key and your wallet will be unrecoverable without your 12 words. Only turn this on if you have saved your 12-word recovery phrase somewhere safe.",
                    fontSize = 13.sp,
                    color = TextSecondary,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        isUpdatingKeyType = true
                        scope.launch {
                            val result = viewModel.setBiometricBoundKeyEnabled(true)
                            isUpdatingKeyType = false
                            showBiometricKeyWarningDialog = false
                            result.onSuccess { msg ->
                                keyProtectionMessage = msg
                                keyProtectionIsError = false
                            }.onFailure { err ->
                                keyProtectionMessage = err.message ?: "Could not turn on biometric-bound key."
                                keyProtectionIsError = true
                            }
                        }
                    },
                    enabled = !isUpdatingKeyType,
                    colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                    modifier = Modifier.testTag("confirm_enable_biometric_bound_key_button")
                ) {
                    Text("Turn On", color = SurfaceDark, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { if (!isUpdatingKeyType) showBiometricKeyWarningDialog = false },
                    enabled = !isUpdatingKeyType
                ) {
                    Text("Cancel", color = TextMuted)
                }
            }
        )
    }

    if (showDisableBiometricKeyDialog) {
        AlertDialog(
            onDismissRequest = { if (!isUpdatingKeyType) showDisableBiometricKeyDialog = false },
            containerColor = SurfaceCard,
            title = {
                Text(
                    "Switch to Normal Keystore Key?",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Your wallet seed will be re-encrypted with the normal Android Keystore key so removing your phone's screen lock will not lock out your wallet. Your 12 words stay the same.",
                    fontSize = 13.sp,
                    color = TextSecondary,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        isUpdatingKeyType = true
                        scope.launch {
                            val result = viewModel.setBiometricBoundKeyEnabled(false)
                            isUpdatingKeyType = false
                            showDisableBiometricKeyDialog = false
                            result.onSuccess { msg ->
                                keyProtectionMessage = msg
                                keyProtectionIsError = false
                            }.onFailure { err ->
                                keyProtectionMessage = err.message ?: "Could not switch key type."
                                keyProtectionIsError = true
                            }
                        }
                    },
                    enabled = !isUpdatingKeyType,
                    colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                    modifier = Modifier.testTag("confirm_disable_biometric_bound_key_button")
                ) {
                    Text("Switch", color = SurfaceDark, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { if (!isUpdatingKeyType) showDisableBiometricKeyDialog = false },
                    enabled = !isUpdatingKeyType
                ) {
                    Text("Cancel", color = TextMuted)
                }
            }
        )
    }

    if (showCustomEndpointDialog) {
        var endpointInput by remember(customKaspaEndpoint) { mutableStateOf(customKaspaEndpoint) }
        var endpointError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showCustomEndpointDialog = false },
            containerColor = SurfaceCard,
            title = {
                Text(
                    "Kaspa REST Endpoint",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Optionally enter your own HTTPS Kaspa REST endpoint for Mainnet wallet balances and related display data. This setting does not change native Rust sends: their UTXO reads, block-DAG height checks, and transaction broadcasts continue using the official Kaspa REST endpoint (${com.example.network.KaspaWalletService.DEFAULT_MAINNET_ENDPOINT}). Leave blank to use the default endpoint for balances too.",
                        fontSize = 12.sp,
                        color = TextSecondary,
                        lineHeight = 17.sp
                    )
                    OutlinedTextField(
                        value = endpointInput,
                        onValueChange = {
                            endpointInput = it
                            endpointError = null
                        },
                        label = { Text("Custom HTTPS Endpoint") },
                        placeholder = { Text(com.example.network.KaspaWalletService.DEFAULT_MAINNET_ENDPOINT) },
                        singleLine = true,
                        isError = endpointError != null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("custom_kaspa_endpoint_input")
                    )
                    if (!endpointError.isNullOrBlank()) {
                        Text(text = endpointError ?: "", color = RedTamper, fontSize = 11.5.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.setCustomKaspaRestEndpoint(endpointInput)
                            .onSuccess {
                                showCustomEndpointDialog = false
                                viewModel.refreshTestnetWallet()
                            }
                            .onFailure { err ->
                                endpointError = err.message ?: "Invalid endpoint URL"
                            }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                    modifier = Modifier.testTag("custom_kaspa_endpoint_save_button")
                ) {
                    Text("Save", color = SurfaceDark, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            viewModel.setCustomKaspaRestEndpoint("")
                            showCustomEndpointDialog = false
                            viewModel.refreshTestnetWallet()
                        },
                        modifier = Modifier.testTag("custom_kaspa_endpoint_reset_button")
                    ) {
                        Text("Use Default", color = KaspaTea)
                    }
                    TextButton(onClick = { showCustomEndpointDialog = false }) {
                        Text("Cancel", color = TextMuted)
                    }
                }
            }
        )
    }
}

@Composable
private fun SetupFeatureItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(
            shape = CircleShape,
            color = KaspaTea.copy(alpha = 0.12f),
            modifier = Modifier.size(34.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(imageVector = icon, contentDescription = null, tint = KaspaTea, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(text = title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            Text(text = subtitle, fontSize = 11.sp, color = TextSecondary, lineHeight = 14.sp)
        }
    }
}

@Composable
private fun WalletLockOverlay(
    viewModel: DecentralViewModel,
    onUnlock: () -> Unit
) {
    var passwordInput by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val biometricsEnabled by viewModel.biometricsEnabled.collectAsState()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .clickable(enabled = false) {}, // prevent click through
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                shape = CircleShape,
                color = KaspaTea.copy(alpha = 0.1f),
                modifier = Modifier.size(80.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = KaspaTea,
                        modifier = Modifier.size(36.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "Wallet Locked",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Enter your security password to access your wallet.",
                fontSize = 13.sp,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(32.dp))

            OutlinedTextField(
                value = passwordInput,
                onValueChange = { 
                    passwordInput = it
                    errorText = null
                },
                label = { Text("Wallet Password") },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                isError = errorText != null,
                supportingText = {
                    if (errorText != null) Text(errorText!!, color = RedTamper)
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = KaspaTea,
                    unfocusedBorderColor = SurfaceCardBorder
                )
            )

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = {
                    viewModel.unlockWalletWithPassword(passwordInput) { matches ->
                        if (matches) onUnlock() else errorText = "Incorrect password"
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Unlock Wallet", color = SurfaceDark, fontWeight = FontWeight.Bold)
            }

            if (biometricsEnabled) {
                Spacer(modifier = Modifier.height(16.dp))
                OutlinedButton(
                    onClick = {
                        BiometricAuthHelper.authenticateWithBiometricOrDeviceLock(
                            context = context,
                            title = "Unlock Wallet",
                            subtitle = "Use biometrics to unlock your Kaspa wallet",
                            onSuccess = {
                                viewModel.unlockWalletWithBiometric()
                                onUnlock()
                            },
                            onError = { err ->
                                errorText = err
                            }
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, KaspaTea.copy(alpha = 0.5f))
                ) {
                    Icon(imageVector = Icons.Default.Fingerprint, contentDescription = null, tint = KaspaTea)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Unlock with Biometrics", color = KaspaTea)
                }
            }
        }
    }
}

@Composable
private fun SendScreenOverlay(
    senderAddress: String,
    balanceKas: Double,
    estimatedInputCount: Int,
    isSending: Boolean,
    recipientInput: String,
    onRecipientChange: (String) -> Unit,
    amountInput: String,
    onAmountChange: (String) -> Unit,
    selectedSompiPerMass: Long,
    onFeerateChange: (Long) -> Unit,
    networkFeeCondition: KaspaTransactionEngine.KaspaNetworkFeeCondition,
    isFetchingFeeCondition: Boolean,
    onRefreshFeeCondition: () -> Unit,
    selectedNetwork: String = "",
    onSendClick: () -> Unit,
    onClose: () -> Unit
) {
    val isIgra = selectedNetwork.contains("Igra", ignoreCase = true)
    val isKasplex = selectedNetwork.contains("Kasplex", ignoreCase = true)
    val isEvm = isIgra || isKasplex || senderAddress.startsWith("0x")
    val currencySymbol = when {
        isIgra -> "iKAS"
        selectedNetwork.contains("Testnet", ignoreCase = true) && !isKasplex -> "tKAS"
        else -> "KAS"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .clickable(enabled = false) {} // prevent click through
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Close",
                        tint = TextPrimary
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text("Send $currencySymbol", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            }

            SendTabContent(
                senderAddress = senderAddress,
                balanceKas = balanceKas,
                estimatedInputCount = estimatedInputCount,
                isSending = isSending,
                recipientInput = recipientInput,
                onRecipientChange = onRecipientChange,
                amountInput = amountInput,
                onAmountChange = onAmountChange,
                selectedSompiPerMass = selectedSompiPerMass,
                onFeerateChange = onFeerateChange,
                networkFeeCondition = networkFeeCondition,
                isFetchingFeeCondition = isFetchingFeeCondition,
                onRefreshFeeCondition = onRefreshFeeCondition,
                selectedNetwork = selectedNetwork,
                onSendClick = onSendClick
            )
        }
    }
}

@Composable
private fun ReceiveScreenOverlay(
    address: String,
    isMainnet: Boolean,
    selectedNetwork: String = "",
    onOpenFaucet: () -> Unit,
    onClose: () -> Unit
) {
    val isIgra = selectedNetwork.contains("Igra", ignoreCase = true)
    val isKasplex = selectedNetwork.contains("Kasplex", ignoreCase = true)
    val title = when {
        isIgra -> "Receive iKAS (Igra L2)"
        isKasplex -> "Receive KAS (Kasplex EVM)"
        isMainnet -> "Receive KAS (Mainnet)"
        else -> "Receive KAS (Testnet)"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .clickable(enabled = false) {} // prevent click through
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Close",
                        tint = TextPrimary
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            }
            
            ReceiveTabContent(
                address = address,
                isMainnet = isMainnet,
                selectedNetwork = selectedNetwork,
                onOpenFaucet = onOpenFaucet
            )
        }
    }
}

@Composable
private fun TransactionResultOverlay(
    isSuccess: Boolean,
    txId: String,
    errorMessage: String,
    transaction: KaspaTransactionItem?,
    selectedNetwork: String = "",
    isTimeout: Boolean = false,
    onViewOnExplorer: () -> Unit,
    onClose: () -> Unit
) {
    val isIgra = selectedNetwork.contains("Igra", ignoreCase = true)
    val isKasplex = selectedNetwork.contains("Kasplex", ignoreCase = true)
    val currencySymbol = when {
        isIgra -> "iKAS"
        selectedNetwork.contains("Testnet", ignoreCase = true) && !isKasplex -> "tKAS"
        else -> "KAS"
    }
    val statusAccent = when {
        isSuccess -> KaspaTea
        isTimeout -> AmberCentral
        else -> RedTamper
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg.copy(alpha = 0.95f))
            .clickable(enabled = false) {}
            .testTag("transaction_result_overlay")
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .heightIn(max = maxHeight * 0.94f)
                    .background(SurfaceCard, RoundedCornerShape(24.dp))
                    .border(1.dp, statusAccent.copy(alpha = 0.5f), RoundedCornerShape(24.dp))
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(statusAccent.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = when {
                        isSuccess -> Icons.Default.Check
                        isTimeout -> Icons.Default.History
                        else -> Icons.Default.ErrorOutline
                    },
                    contentDescription = null,
                    tint = statusAccent,
                    modifier = Modifier.size(32.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = when {
                    isSuccess -> "Broadcast Successful"
                    isTimeout -> "Broadcast Status Uncertain"
                    else -> "Broadcast Failed"
                },
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                color = TextPrimary
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = if (isSuccess) {
                    when {
                        isIgra -> "Your transaction has been submitted to the Igra Execution Layer RPC."
                        isKasplex -> "Your transaction has been submitted to the Kasplex EVM Layer 2 RPC."
                        else -> "Your transaction has been submitted to the Kaspa BlockDAG mempool."
                    }
                } else errorMessage,
                fontSize = 13.sp,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                lineHeight = 18.sp
            )

            if (isSuccess && transaction != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Amount sent", fontSize = 12.sp, color = TextSecondary)
                        Text("${KaspaTransactionEngine.formatKas(transaction.amountKas)} $currencySymbol", fontSize = 12.sp, color = TextPrimary)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(if (isIgra) "Igra gas fee" else if (isKasplex) "Kasplex gas fee" else "Network fee", fontSize = 12.sp, color = TextSecondary)
                        Text("${KaspaTransactionEngine.formatKas(transaction.feeKas)} $currencySymbol", fontSize = 12.sp, color = TextPrimary)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Total deduction", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                        Text("${KaspaTransactionEngine.formatKas(transaction.amountKas + transaction.feeKas)} $currencySymbol", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = KaspaTea)
                    }
                }
            }

            if (isSuccess && txId.isNotBlank()) {
                Spacer(modifier = Modifier.height(20.dp))
                Surface(
                    color = SurfaceDark,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Transaction ID", fontSize = 11.sp, color = TextSecondary)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = txId,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = ElectricCyan,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = onViewOnExplorer,
                    colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(44.dp)
                ) {
                    Icon(imageVector = Icons.Default.OpenInBrowser, contentDescription = null, tint = SurfaceDark, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "View on ${if (isIgra) "Igra" else if (isKasplex) "Kasplex" else "Kaspa"} Explorer",
                        color = SurfaceDark,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            }
            Spacer(modifier = Modifier.height(8.dp))
            TextButton(
                onClick = onClose,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                Text("Dismiss", color = TextSecondary)
            }
            }
        }
    }
}

@Composable
private fun ManageScreenOverlay(
    viewModel: DecentralViewModel,
    activeAccountHandle: String,
    activeAccountSeedPhrase: String,
    activeAccountId: String,
    selectedEvmChainId: Long,
    onSelectEvmNetwork: (Long) -> Unit,
    testnetAddress: String,
    allAccountsCount: Int,
    selectedNetwork: String = "",
    onViewSeed: () -> Unit,
    onSignOut: () -> Unit,
    onOpenNetworkSwitch: () -> Unit,
    onOpenNetworkDetails: () -> Unit,
    onClose: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .clickable(enabled = false) {} // prevent click through
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Close",
                        tint = TextPrimary
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text("Wallet Settings & Management", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            }
            
            ManageTabContent(
                viewModel = viewModel,
                activeAccountHandle = activeAccountHandle,
                activeAccountSeedPhrase = activeAccountSeedPhrase,
                activeAccountId = activeAccountId,
                selectedEvmChainId = selectedEvmChainId,
                onSelectEvmNetwork = onSelectEvmNetwork,
                testnetAddress = testnetAddress,
                allAccountsCount = allAccountsCount,
                selectedNetwork = selectedNetwork,
                onOpenRecovery = onViewSeed,
                onSignOut = onSignOut,
                onOpenNetworkSwitch = onOpenNetworkSwitch,
                onOpenNetworkDetails = onOpenNetworkDetails
            )
        }
    }
}


@Composable
private fun CompoundUtxoDialog(
    utxoCount: Int,
    balanceKas: Double,
    isCompounding: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val countToCompound = minOf(utxoCount, 80)
    AlertDialog(
        onDismissRequest = { if (!isCompounding) onDismiss() },
        containerColor = SurfaceCard,
        shape = RoundedCornerShape(20.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFF2F2F2).copy(alpha = 0.15f))
                        .border(1.dp, Color(0xFFF2F2F2).copy(alpha = 0.4f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_compound_utxo),
                        contentDescription = "Compound UTXOs",
                        tint = Color(0xFFF2F2F2),
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = "Compound UTXOs",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Consolidate $countToCompound fragmented UTXO(s) into 1 single unspent output. This optimizes your wallet performance and reduces future transaction mass.",
                    fontSize = 13.sp,
                    color = TextSecondary,
                    lineHeight = 18.sp
                )
                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    color = SurfaceDark,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, SurfaceCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Current UTXO Count", fontSize = 12.sp, color = TextMuted)
                            Text("$utxoCount UTXOs", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Compounding Batch", fontSize = 12.sp, color = TextMuted)
                            Text("$countToCompound -> 1 UTXO", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = KaspaTea)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Total Balance", fontSize = 12.sp, color = TextMuted)
                            Text("${KaspaTransactionEngine.formatKas(balanceKas)} KAS", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ElectricCyan)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !isCompounding,
                colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isCompounding) {
                    CircularProgressIndicator(color = SurfaceDark, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Compounding...", color = SurfaceDark, fontWeight = FontWeight.Bold)
                } else {
                    Icon(painterResource(id = R.drawable.ic_compound_utxo), contentDescription = null, tint = SurfaceDark, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Sweep & Compound Now", color = SurfaceDark, fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            if (!isCompounding) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        }
    )
}

@Composable
private fun TransactionDetailDialog(
    tx: KaspaTransactionItem,
    selectedNetwork: String = "",
    onCopyTxId: (String) -> Unit,
    onViewOnExplorer: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val isReceive = tx.type == "RECEIVED"
    val isIgra = selectedNetwork.contains("Igra", ignoreCase = true)
    val isKasplex = selectedNetwork.contains("Kasplex", ignoreCase = true)
    val isEvm = isIgra || isKasplex
    val currencySymbol = when {
        isIgra -> "iKAS"
        selectedNetwork.contains("Testnet", ignoreCase = true) && !isKasplex -> "tKAS"
        else -> "KAS"
    }

    val dateStr = remember(tx.blockTime) {
        val sdf = SimpleDateFormat("MMM dd, yyyy HH:mm:ss", Locale.getDefault())
        sdf.format(Date(if (tx.blockTime > 1000000000000L) tx.blockTime else tx.blockTime * 1000L))
    }

    val networkProtocolName = when {
        isIgra -> if (selectedNetwork.contains("Galleon", true)) "Igra Galleon Dev & Testnet" else "Igra L2 Execution Layer"
        isKasplex -> if (selectedNetwork.contains("Testnet", true)) "Kasplex EVM Testnet" else "Kasplex EVM Layer 2"
        selectedNetwork.contains("Mainnet", true) -> "Kaspa Native L1 BlockDAG"
        selectedNetwork.contains("11", true) -> "Kaspa Testnet 11 (10 BPS DAG)"
        else -> "Kaspa Testnet 10 (1 BPS DAG)"
    }

    val signDerivationPath = when {
        isEvm -> "m/44'/60'/0'/0/0 (secp256k1 EIP-155)"
        else -> "m/44'/111111'/0'/0/0 (Schnorr / secp256k1)"
    }

    val broadcastEndpoint = when {
        selectedNetwork.contains("Igra Mainnet", true) -> "rpc.igralabs.com:8545"
        selectedNetwork.contains("Galleon", true) -> "galleon-testnet.igralabs.com:8545"
        selectedNetwork.contains("Kasplex Testnet", true) -> "rpc.kasplextest.xyz"
        isKasplex -> "evmrpc.kasplex.org"
        selectedNetwork.contains("Mainnet", true) -> "api.kaspa.org (P2P gRPC)"
        selectedNetwork.contains("11", true) -> "api-tn11.kaspa.org"
        else -> "api-tn10.kaspa.org"
    }

    val explorerName = when {
        isIgra -> "Igra Explorer"
        isKasplex -> "Kasplex Explorer"
        else -> "Kaspa Explorer"
    }

    val counterpartyLabel = if (isReceive) "Sender Address" else "Recipient Address"
    val counterpartyAddress = if (tx.counterpartyAddress.isNotBlank()) {
        tx.counterpartyAddress
    } else {
        if (isReceive) {
            if (isIgra) "Igra L2 Sequencer / Execution Contract" else if (isKasplex) "Kasplex EVM Sequencer" else "Kaspa BlockDAG Network"
        } else {
            "Self / Change Output"
        }
    }

    val addressTypeBadge = if (isEvm) {
        if (isIgra) "Verified Igra L2" else "Verified Kasplex EVM"
    } else {
        "Verified CashAddr"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        shape = RoundedCornerShape(20.dp),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(if (isReceive) KaspaTea.copy(alpha = 0.15f) else RedTamper.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isReceive) Icons.AutoMirrored.Filled.CallReceived else Icons.AutoMirrored.Filled.CallMade,
                            contentDescription = null,
                            tint = if (isReceive) KaspaTea else RedTamper,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f, fill = false)) {
                        Text(
                            text = if (isReceive) "Received Transaction" else "Sent Transaction",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.5.sp,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isReceive) "Incoming funds transfer" else "Outgoing broadcast",
                            fontSize = 10.5.sp,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(6.dp))
                Surface(
                    color = if (tx.isAccepted) KaspaTea.copy(alpha = 0.14f) else AmberCentral.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.wrapContentSize()
                ) {
                    Text(
                        text = if (tx.isAccepted) "Accepted" else "Pending",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (tx.isAccepted) KaspaTea else AmberCentral,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HorizontalDivider(color = SurfaceCardBorder, thickness = 0.5.dp)

                // Hero Cardboard Details (Exact same pattern for both Send & Receive)
                Surface(
                    color = SurfaceDark,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, SurfaceCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Transaction Amount", fontSize = 12.sp, color = TextSecondary)
                            Text(
                                text = "${if (isReceive) "+" else "-"}%.8f $currencySymbol".format(tx.amountKas),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (isReceive) KaspaTea else RedTamper
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(if (isIgra) "Igra Gas Fee" else if (isKasplex) "Kasplex Gas Fee" else "Network Miner Fee", fontSize = 12.sp, color = TextSecondary)
                            Text(
                                text = "${KaspaTransactionEngine.formatKas(tx.feeKas)} $currencySymbol" + if (isReceive) " (Paid by sender)" else "",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isReceive) TextMuted else AmberCentral
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Timestamp", fontSize = 12.sp, color = TextSecondary)
                            Text(
                                text = dateStr,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = TextPrimary
                            )
                        }
                    }
                }

                // Counterparty Address Card (Exact same card pattern for both Send & Receive)
                Surface(
                    color = SurfaceDark,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, SurfaceCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(counterpartyLabel, fontSize = 12.sp, color = TextSecondary, fontWeight = FontWeight.SemiBold)
                            Surface(
                                color = KaspaTea.copy(alpha = 0.12f),
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(
                                    text = addressTypeBadge,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = KaspaTea,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = counterpartyAddress,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = ElectricCyan,
                            lineHeight = 16.sp
                        )
                    }
                }

                // Network & Execution Details Card (Dynamic write-up for Igra, Kasplex, and Kaspa)
                Surface(
                    color = SurfaceDark,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, SurfaceCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Execution & Broadcast Details", fontSize = 12.sp, color = TextSecondary, fontWeight = FontWeight.SemiBold)
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Network:", fontSize = 11.5.sp, color = TextMuted)
                            Text(networkProtocolName, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Sign Derivation Path:", fontSize = 11.5.sp, color = TextMuted)
                            Text(signDerivationPath, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, color = KaspaTea, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Broadcast RPC:", fontSize = 11.5.sp, color = TextMuted)
                            Text(broadcastEndpoint, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, color = ElectricCyan, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (tx.acceptingBlueScore != null) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Accepting Blue Score:", fontSize = 11.5.sp, color = TextMuted)
                                Text("${tx.acceptingBlueScore}", fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, color = TextPrimary)
                            }
                        }
                    }
                }

                // TXID Card
                Surface(
                    color = SurfaceDark,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, SurfaceCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Transaction Hash (TXID)", fontSize = 11.sp, color = TextSecondary)
                            IconButton(
                                onClick = { onCopyTxId(tx.txId) },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "Copy TXID",
                                    tint = KaspaTea,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = tx.txId,
                            fontSize = 10.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = ElectricCyan,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onViewOnExplorer(tx.txId) },
                colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.OpenInBrowser, null, tint = SurfaceDark, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("View on $explorerName", color = SurfaceDark, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Close", color = TextSecondary)
            }
        }
    )
}

@Composable
private fun ConfirmSendScreenOverlay(
    recipientAddress: String,
    amountKas: Double,
    selectedSompiPerMass: Long,
    breakdown: KaspaTransactionEngine.FeeCalculationBreakdown,
    priceUsd: Double,
    isSending: Boolean,
    selectedNetwork: String = "",
    viewModel: DecentralViewModel,
    onBack: () -> Unit,
    onBroadcastConfirmed: () -> Unit
) {
    val isIgra = selectedNetwork.contains("Igra", ignoreCase = true)
    val isKasplex = selectedNetwork.contains("Kasplex", ignoreCase = true)
    val isEvm = isIgra || isKasplex || recipientAddress.startsWith("0x")
    val currencySymbol = when {
        isIgra -> "iKAS"
        selectedNetwork.contains("Testnet", ignoreCase = true) && !isKasplex -> "tKAS"
        else -> "KAS"
    }

    val signDerivationPath = when {
        isEvm -> "m/44'/60'/0'/0/0 (secp256k1 EIP-155)"
        else -> "m/44'/111111'/0'/0/0 (Schnorr / secp256k1)"
    }

    val context = LocalContext.current
    val hasPassword by viewModel.hasWalletPassword.collectAsState()
    val biometricsEnabled by viewModel.biometricsEnabled.collectAsState()

    var passwordInput by remember { mutableStateOf("") }
    var authErrorMessage by remember { mutableStateOf<String?>(null) }
    var showPasswordFallback by remember { mutableStateOf(false) }

    fun proceedToBroadcast() {
        authErrorMessage = null
        onBroadcastConfirmed()
    }

    fun initiateAuthentication() {
        if (isSending) return
        val isProtected = hasPassword || biometricsEnabled
        if (!isProtected) {
            proceedToBroadcast()
            return
        }

        if (biometricsEnabled && BiometricAuthHelper.isDeviceLockAvailable(context)) {
            BiometricAuthHelper.authenticateWithBiometricOrDeviceLock(
                context = context,
                title = "Authorize KAS Broadcast",
                subtitle = "Authenticate to confirm sending %.4f KAS".format(amountKas),
                onSuccess = {
                    proceedToBroadcast()
                },
                onError = { err ->
                    // Biometric-enabled wallets must never reveal a second password
                    // authorization panel on this review screen. Keep the failure visible
                    // and require the user to retry or cancel.
                    if (biometricsEnabled) {
                        showPasswordFallback = false
                        authErrorMessage = err
                    } else if (hasPassword) {
                        showPasswordFallback = true
                        authErrorMessage = "$err. Please enter your wallet password below."
                    } else {
                        authErrorMessage = err
                    }
                }
            )
        } else if (biometricsEnabled) {
            // Do not silently downgrade biometric protection to password entry.
            authErrorMessage = "Biometric or device PIN authentication is unavailable on this device."
        } else if (hasPassword) {
            showPasswordFallback = true
        } else {
            proceedToBroadcast()
        }
    }

    fun verifyPasswordAndProceed() {
        if (passwordInput.isBlank()) {
            authErrorMessage = "Please enter your wallet password to authorize broadcast."
            return
        }
        viewModel.unlockWalletWithPassword(passwordInput) { isValid ->
            if (isValid) {
                proceedToBroadcast()
            } else {
                authErrorMessage = "Incorrect wallet password. Please try again."
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .testTag("confirm_send_screen_overlay")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Clean Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, enabled = !isSending) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = TextPrimary
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Review & Confirm",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = TextPrimary
                )
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    // Header Amount Hero Card
                    Surface(
                        color = SurfaceCard,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, KaspaTea.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(KaspaTea.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = null,
                                    tint = KaspaTea,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = "You are sending",
                                fontSize = 12.sp,
                                color = TextSecondary,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "%.8f $currencySymbol".format(amountKas),
                                fontSize = 26.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = KaspaTea
                            )
                            if (priceUsd > 0.0) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "≈ $%.2f USD".format(amountKas * priceUsd),
                                    fontSize = 13.sp,
                                    color = TextMuted
                                )
                            }
                        }
                    }
                }

                // Recipient Card
                item {
                    Surface(
                        color = SurfaceDark,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, SurfaceCardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Recipient Address",
                                    fontSize = 12.sp,
                                    color = TextSecondary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Surface(
                                    color = KaspaTea.copy(alpha = 0.12f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = if (isEvm) (if (isIgra) "Verified Igra L2" else "Verified Kasplex EVM") else "Verified CashAddr",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = KaspaTea,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = recipientAddress,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                color = ElectricCyan,
                                lineHeight = 18.sp
                            )
                        }
                    }
                }

                // Network Fee & Mass Details Card
                item {
                    Surface(
                        color = SurfaceDark,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, SurfaceCardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = if (isEvm) "EVM Execution & Gas Details" else "Fee Estimate & Transaction Details",
                                fontSize = 12.sp,
                                color = TextSecondary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(12.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Sign Derivation Path:", fontSize = 12.sp, color = TextMuted)
                                Text(
                                    text = signDerivationPath,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Medium,
                                    color = KaspaTea
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(if (isEvm) "Execution Units:" else "Estimated BlockDAG Mass:", fontSize = 12.sp, color = TextMuted)
                                Text(
                                    text = if (isEvm) "21,000 standard gas units" else "${breakdown.totalMass} mass units",
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = TextSecondary
                                )
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                        }
                    }
                }

                // Security State Card
                item {
                    val isProtected = hasPassword || biometricsEnabled
                    Surface(
                        color = if (isProtected) KaspaTea.copy(alpha = 0.08f) else SurfaceCard,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, if (isProtected) KaspaTea.copy(alpha = 0.3f) else SurfaceCardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (isProtected) Icons.Default.Lock else Icons.Default.Check,
                                    contentDescription = null,
                                    tint = if (isProtected) KaspaTea else TextMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (isProtected) "Security Verification Active" else "Standard Authorization",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = if (isProtected) KaspaTea else TextPrimary
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (isProtected) {
                                    if (biometricsEnabled) "Hardware biometric confirmation or PIN is required prior to broadcasting on-chain."
                                    else "Security password verification is required before broadcast."
                                } else {
                                    "No lock protection active. Instant confirmation enabled."
                                },
                                fontSize = 11.sp,
                                color = TextSecondary,
                                lineHeight = 16.sp
                            )

                            if (showPasswordFallback && !biometricsEnabled) {
                                Spacer(modifier = Modifier.height(14.dp))
                                OutlinedTextField(
                                    value = passwordInput,
                                    onValueChange = {
                                        passwordInput = it
                                        authErrorMessage = null
                                    },
                                    label = { Text("Wallet Password") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = KaspaTea,
                                        unfocusedBorderColor = SurfaceCardBorder,
                                        focusedLabelColor = KaspaTea,
                                        unfocusedLabelColor = TextMuted,
                                        focusedTextColor = TextPrimary,
                                        unfocusedTextColor = TextPrimary
                                    ),
                                    singleLine = true,
                                    modifier = Modifier
                                        .widthIn(max = 420.dp)
                                        .fillMaxWidth(0.92f)
                                        .align(Alignment.CenterHorizontally)
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Button(
                                    onClick = { verifyPasswordAndProceed() },
                                    colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Authorize with Password", color = SurfaceDark, fontWeight = FontWeight.Bold)
                                }
                            }

                            if (!authErrorMessage.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = authErrorMessage ?: "",
                                    fontSize = 11.sp,
                                    color = RedTamper,
                                    lineHeight = 15.sp
                                )
                            }
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }

            // Bottom Actions
            Surface(
                color = SurfaceElevated,
                border = BorderStroke(1.dp, SurfaceCardBorder.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Button(
                        onClick = {
                            if (showPasswordFallback) {
                                verifyPasswordAndProceed()
                            } else {
                                initiateAuthentication()
                            }
                        },
                        enabled = !isSending,
                        colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("confirm_and_broadcast_button")
                    ) {
                        if (isSending) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                color = SurfaceDark,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Broadcasting to DAG...", color = SurfaceDark, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(
                                imageVector = if (hasPassword || biometricsEnabled) Icons.Default.Fingerprint else Icons.AutoMirrored.Filled.Send,
                                contentDescription = null,
                                tint = SurfaceDark,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (hasPassword || biometricsEnabled) "Authorize & Broadcast" else "Confirm & Broadcast",
                                color = SurfaceDark,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 15.sp
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    TextButton(
                        onClick = onBack,
                        enabled = !isSending,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                    ) {
                        Text("Cancel", color = TextSecondary, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun LegacyWalletMigrationCard(
    warningMessage: String,
    isEvmNetwork: Boolean,
    isBusy: Boolean,
    onMigrateClick: () -> Unit
) {
    Surface(
        color = RedTamper.copy(alpha = 0.12f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, RedTamper.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("legacy_wallet_warning_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = "Legacy wallet security warning",
                    tint = RedTamper,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Security Action Required",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = RedTamper
                )
            }
            Text(
                text = warningMessage,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                lineHeight = 18.sp
            )
            Text(
                text = if (isEvmNetwork) {
                    "All signing, sends, receives, compounding, and dApp connections are locked. Switch to Kaspa Mainnet or Testnet to create a new SecureRandom BIP-39 wallet and move your entire balance."
                } else {
                    "All other wallet actions are locked. Create a new SecureRandom BIP-39 wallet and sweep your entire balance to it."
                },
                fontSize = 11.5.sp,
                color = TextSecondary,
                lineHeight = 16.sp
            )
            Button(
                onClick = onMigrateClick,
                enabled = !isBusy,
                colors = ButtonDefaults.buttonColors(containerColor = RedTamper),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("migrate_legacy_wallet_button")
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Preparing Secure Migration...",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                } else {
                    Text(
                        text = "Create Secure Wallet & Move All Funds",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun LegacyMigrationReviewOverlay(
    prepared: KaspaWalletService.PreparedFullBalanceTransfer,
    priceUsd: Double,
    isBusy: Boolean,
    viewModel: DecentralViewModel,
    onBack: () -> Unit,
    onConfirmMigration: () -> Unit
) {
    val context = LocalContext.current
    val hasPassword by viewModel.hasWalletPassword.collectAsState()
    val biometricsEnabled by viewModel.biometricsEnabled.collectAsState()
    val legacyKrc20Balances by viewModel.pinnedTokens.collectAsState()
    val legacyKcc20Balances by viewModel.kcc20Tokens.collectAsState()
    val legacyKcc20Unavailable by viewModel.kcc20BalanceUnavailable.collectAsState()
    LaunchedEffect(prepared.senderAddress, prepared.networkName) {
        viewModel.refreshKrc20Tokens()
        viewModel.refreshKcc20Tokens()
    }
    var passwordInput by remember { mutableStateOf("") }
    var authErrorMessage by remember { mutableStateOf<String?>(null) }
    var showPasswordFallback by remember { mutableStateOf(false) }
    var replacementPhraseConfirmed by remember { mutableStateOf(false) }
    val replacementPhrase = remember(prepared.recipientAddress) {
        viewModel.getLegacyMigrationRecoveryPhrase().orEmpty()
    }
    val replacementWords = remember(replacementPhrase) {
        replacementPhrase.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    }
    val hasValidReplacementPhrase = replacementWords.size == 12

    val currencySymbol = if (prepared.networkName.contains("Mainnet", ignoreCase = true)) "KAS" else "tKAS"

    fun proceedToConfirm() {
        if (!hasValidReplacementPhrase || !replacementPhraseConfirmed) {
            authErrorMessage = "Review and confirm all 12 words of the replacement wallet recovery phrase before migration."
            return
        }
        authErrorMessage = null
        onConfirmMigration()
    }

    fun initiateAuthorization() {
        if (isBusy) return
        val isProtected = hasPassword || biometricsEnabled
        if (!isProtected) {
            proceedToConfirm()
            return
        }
        if (biometricsEnabled && BiometricAuthHelper.isDeviceLockAvailable(context)) {
            BiometricAuthHelper.authenticateWithBiometricOrDeviceLock(
                context = context,
                title = "Authorize Full-Balance Migration",
                subtitle = "Move %.8f %s to your new SecureRandom wallet".format(prepared.amountKas, currencySymbol),
                onSuccess = { proceedToConfirm() },
                onError = { err ->
                    if (hasPassword) {
                        showPasswordFallback = true
                        authErrorMessage = "$err. Enter your wallet password below."
                    } else {
                        authErrorMessage = err
                    }
                }
            )
        } else if (hasPassword) {
            showPasswordFallback = true
        } else {
            proceedToConfirm()
        }
    }

    fun verifyPasswordAndProceed() {
        if (passwordInput.isBlank()) {
            authErrorMessage = "Please enter your wallet password to authorize migration."
            return
        }
        viewModel.unlockWalletWithPassword(passwordInput) { isValid ->
            if (isValid) proceedToConfirm()
            else authErrorMessage = "Incorrect wallet password. Please try again."
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .testTag("legacy_migration_review_overlay")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, enabled = !isBusy) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = TextPrimary
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Confirm Secure Migration",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = TextPrimary
                )
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Surface(
                        color = SurfaceCard,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, KaspaTea.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Sweeping Full Balance",
                                fontSize = 12.sp,
                                color = TextSecondary,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "%.8f %s".format(prepared.amountKas, currencySymbol),
                                fontSize = 24.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = KaspaTea
                            )
                            if (priceUsd > 0.0) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "≈ $%.2f USD".format(prepared.amountKas * priceUsd),
                                    fontSize = 12.5.sp,
                                    color = TextMuted
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "100% Sweep • ${prepared.inputCount} UTXO(s) • 0 Change Output",
                                fontSize = 11.sp,
                                color = ElectricCyan,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                item {
                    Surface(
                        color = SurfaceDark,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, SurfaceCardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Source Legacy Address", fontSize = 11.5.sp, color = TextMuted)
                            Text(
                                text = prepared.senderAddress,
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace,
                                color = RedTamper
                            )
                            HorizontalDivider(color = SurfaceCardBorder)
                            Text("New SecureRandom BIP-39 Wallet", fontSize = 11.5.sp, color = TextMuted)
                            Text(
                                text = prepared.recipientAddress,
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace,
                                color = EmeraldMesh
                            )
                            HorizontalDivider(color = SurfaceCardBorder)
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Exact Network Fee:", fontSize = 12.sp, color = TextMuted)
                                Text(
                                    text = "%.8f %s".format(prepared.feeKas, currencySymbol),
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = TextPrimary
                                )
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Transaction Mass:", fontSize = 12.sp, color = TextMuted)
                                Text(
                                    text = "${prepared.mass} mass units",
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }

                item {
                    Surface(
                        color = SurfaceCard,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, KaspaTea.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Replacement wallet recovery phrase", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                            Text(
                                "Write down these 12 words and keep them private. They are the only way to restore the replacement wallet.",
                                fontSize = 11.5.sp,
                                color = TextSecondary
                            )
                            if (hasValidReplacementPhrase) {
                                replacementWords.forEachIndexed { index, word ->
                                    Text(
                                        text = "${index + 1}. $word",
                                        fontSize = 13.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = TextPrimary
                                    )
                                }
                            } else {
                                Text("The replacement recovery phrase could not be decrypted. Migration is blocked.", color = RedTamper, fontSize = 12.sp)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = replacementPhraseConfirmed,
                                    enabled = hasValidReplacementPhrase && !isBusy,
                                    onCheckedChange = { replacementPhraseConfirmed = it }
                                )
                                Text(
                                    "I have saved and checked all 12 words.",
                                    color = TextPrimary,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }

                item {
                    Surface(
                        color = RedTamper.copy(alpha = 0.10f),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, RedTamper.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Other assets are not included in this KAS transfer", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = RedTamper)
                            Text("KRC-20 balances currently loaded for the legacy wallet:", fontSize = 11.5.sp, color = TextSecondary)
                            val positiveKrc20 = legacyKrc20Balances.filter { it.balance > 0.0 }
                            if (positiveKrc20.isEmpty()) {
                                Text("No positive KRC-20 balances are currently loaded.", fontSize = 11.5.sp, color = TextSecondary)
                            } else {
                                positiveKrc20.forEach { token ->
                                    Text("${token.tick}: ${token.balance}", fontSize = 12.sp, color = TextPrimary)
                                }
                            }
                            Text("KCC-20 balances currently loaded for the legacy wallet:", fontSize = 11.5.sp, color = TextSecondary)
                            val positiveKcc20 = legacyKcc20Balances.filter {
                                (it.balanceRaw.toBigDecimalOrNull() ?: java.math.BigDecimal.ZERO).signum() > 0
                            }
                            val legacyDuplicates = remember(positiveKcc20) {
                                com.example.network.kaspa.findDuplicateKcc20Tickers(positiveKcc20)
                            }
                            if (legacyKcc20Unavailable) {
                                Text(stringResource(R.string.kcc20_token_balances_unavailable), fontSize = 11.5.sp, color = AmberCentral)
                            } else if (positiveKcc20.isEmpty()) {
                                Text("No positive KCC-20 balances are currently loaded.", fontSize = 11.5.sp, color = TextSecondary)
                            } else {
                                positiveKcc20.forEach { token ->
                                    val meta = resolveKcc20TokenDisplayMeta(token)
                                    val isDup = meta.isVerified && meta.ticker.uppercase() in legacyDuplicates
                                    val line = when {
                                        !meta.isVerified -> "${meta.displayName} (Unverified · ${meta.shortCov}): ${meta.formattedAmountWithUnit}"
                                        isDup -> "${meta.ticker} (${token.contractId}): ${meta.formattedBalance}"
                                        else -> "${meta.ticker}: ${meta.formattedBalance}"
                                    }
                                    Text(line, fontSize = 12.sp, color = TextPrimary)
                                }
                            }
                            Text(
                                "Kaspa Browser blocks signing from this flagged legacy wallet. KRC-20, KCC-20, and EVM assets cannot be sent from this wallet in the app and are not included in the KAS migration. To move them, restore the original 12-word recovery phrase in a separate wallet that explicitly supports the relevant token standard and network, then send each asset to the matching replacement-wallet address. Verify each token contract, network, and destination in that wallet. Do not erase this legacy wallet until every required transfer is confirmed.",
                                fontSize = 11.5.sp,
                                color = TextSecondary,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }

                if (showPasswordFallback) {
                    item {
                        Surface(
                            color = SurfaceCard,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, KaspaTea.copy(alpha = 0.3f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                OutlinedTextField(
                                    value = passwordInput,
                                    onValueChange = {
                                        passwordInput = it
                                        authErrorMessage = null
                                    },
                                    label = { Text("Wallet Password") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = KaspaTea,
                                        unfocusedBorderColor = SurfaceCardBorder,
                                        focusedLabelColor = KaspaTea,
                                        unfocusedLabelColor = TextMuted,
                                        focusedTextColor = TextPrimary,
                                        unfocusedTextColor = TextPrimary
                                    ),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Button(
                                    onClick = { verifyPasswordAndProceed() },
                                    enabled = !isBusy,
                                    colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Authorize Migration", color = SurfaceDark, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                if (!authErrorMessage.isNullOrBlank()) {
                    item {
                        Text(
                            text = authErrorMessage.orEmpty(),
                            fontSize = 11.5.sp,
                            color = RedTamper
                        )
                    }
                }
            }

            Surface(
                color = SurfaceElevated,
                border = BorderStroke(1.dp, SurfaceCardBorder.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Button(
                        onClick = {
                            if (showPasswordFallback) verifyPasswordAndProceed()
                            else initiateAuthorization()
                        },
                        enabled = !isBusy && hasValidReplacementPhrase && replacementPhraseConfirmed,
                        colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("confirm_legacy_migration_button")
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = SurfaceDark,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Migrating Balance...", color = SurfaceDark, fontWeight = FontWeight.Bold)
                        } else {
                            Text(
                                text = "Send Full Balance to New Secure Wallet",
                                color = SurfaceDark,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.5.sp
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(
                        onClick = onBack,
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                    ) {
                        Text("Cancel", color = TextSecondary, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}


@Composable
private fun WalletAccountsDialog(
    allAccounts: List<AccountEntity>,
    activeAccount: AccountEntity?,
    selectedNetwork: String = "",
    onOpenNetworkSwitch: (() -> Unit)? = null,
    onSelectAccount: (AccountEntity) -> Unit,
    onCreateNewWallet: () -> Unit,
    onImportExistingWallet: () -> Unit,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(onClick = onDismiss)
            .testTag("wallet_accounts_overlay"),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight()
                .clickable(enabled = false) {},
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = SurfaceCard,
            border = BorderStroke(1.dp, SurfaceCardBorder)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(36.dp)
                        .height(4.dp)
                        .background(TextMuted.copy(alpha = 0.4f), RoundedCornerShape(2.dp))
                )
                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Wallets & Accounts",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.5.sp,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (selectedNetwork.isNotBlank() && onOpenNetworkSwitch != null) {
                            Surface(
                                onClick = onOpenNetworkSwitch,
                                shape = RoundedCornerShape(8.dp),
                                color = SurfaceDark,
                                border = BorderStroke(1.dp, SurfaceCardBorder)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = selectedNetwork,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextSecondary,
                                        maxLines = 1
                                    )
                                    Icon(
                                        imageVector = Icons.Default.ArrowDropDown,
                                        contentDescription = "Switch Network",
                                        tint = TextMuted,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                        Surface(
                            color = SurfaceDark,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, KaspaTea.copy(alpha = 0.4f))
                        ) {
                            Text(
                                "${allAccounts.size} Wallets",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = KaspaTea,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text("Select an active wallet or add a new identity:", fontSize = 11.5.sp, color = TextSecondary)
                Spacer(modifier = Modifier.height(10.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 240.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(allAccounts) { account ->
                        val isActive = account.kaspaAddress == activeAccount?.kaspaAddress
                        Surface(
                            onClick = {
                                onSelectAccount(account)
                                onDismiss()
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = SurfaceDark,
                            border = BorderStroke(1.dp, if (isActive) KaspaTea else SurfaceCardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Icon(
                                        imageVector = Icons.Default.AccountBalanceWallet,
                                        contentDescription = null,
                                        tint = if (isActive) KaspaTea else TextMuted,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = account.handle,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            color = if (isActive) KaspaTea else TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = account.kaspaAddress.take(12) + "..." + account.kaspaAddress.takeLast(6),
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = TextMuted,
                                            maxLines = 1
                                        )
                                    }
                                }
                                if (isActive) {
                                    Icon(Icons.Default.Check, contentDescription = "Active", tint = KaspaTea, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = SurfaceCardBorder, thickness = 0.5.dp)
                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onCreateNewWallet()
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, KaspaTea),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = SurfaceDark),
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Icon(Icons.Default.Add, null, tint = KaspaTea, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Create", color = KaspaTea, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }

                    Button(
                        onClick = {
                            onDismiss()
                            onImportExistingWallet()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Icon(Icons.Default.Download, null, tint = SurfaceDark, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Import", color = SurfaceDark, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UnlockRecoveryBottomSheet(
    viewModel: DecentralViewModel,
    onSuccess: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val hasPassword by viewModel.hasWalletPassword.collectAsState()
    val biometricsEnabled by viewModel.biometricsEnabled.collectAsState()

    var passwordInput by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val isBiometricAvailable = remember { BiometricAuthHelper.isDeviceLockAvailable(context) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        contentColor = TextPrimary,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = CircleShape,
                    color = KaspaTea.copy(alpha = 0.15f),
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = KaspaTea,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Security Verification",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "Confirm with your wallet password",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
            }

            Text(
                text = "Your 12-word seed phrase grants master access to all wallet funds. Confirm your password or device authentication to proceed.",
                fontSize = 13.sp,
                color = TextSecondary,
                lineHeight = 18.sp
            )

            if (hasPassword) {
                OutlinedTextField(
                    value = passwordInput,
                    onValueChange = {
                        passwordInput = it
                        errorMessage = null
                    },
                    label = { Text("Wallet Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    isError = errorMessage != null,
                    supportingText = {
                        if (errorMessage != null) {
                            Text(errorMessage ?: "", color = RedTamper, fontSize = 11.sp)
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = KaspaTea,
                        unfocusedBorderColor = SurfaceCardBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        errorBorderColor = RedTamper
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("seed_unlock_password_input")
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AmberCentral.copy(alpha = 0.1f),
                    border = BorderStroke(1.dp, AmberCentral.copy(alpha = 0.3f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Your wallet is currently protected by device credentials. Authorize to reveal your recovery seed phrase.",
                        fontSize = 12.5.sp,
                        color = AmberCentral,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Button(
                onClick = {
                    if (hasPassword) {
                        if (passwordInput.isBlank()) {
                            errorMessage = "Please enter your wallet password"
                            return@Button
                        }
                        viewModel.unlockWalletWithPassword(passwordInput) { matches ->
                            if (matches) onSuccess() else errorMessage = "Incorrect wallet password"
                        }
                    } else if (biometricsEnabled && isBiometricAvailable) {
                        BiometricAuthHelper.authenticateWithBiometricOrDeviceLock(
                            context = context,
                            title = "Unlock Recovery Phrase",
                            subtitle = "Authenticate to view seed phrase",
                            onSuccess = { onSuccess() },
                            onError = { err -> errorMessage = err }
                        )
                    } else {
                        errorMessage =
                            "No wallet password or device authentication is configured. " +
                            "Set up wallet security before revealing your recovery phrase."
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("seed_unlock_confirm_button"),
                colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = SurfaceDark, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (hasPassword) "Unlock & View Phrase" else "Authenticate & View",
                    color = SurfaceDark,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }

            if (biometricsEnabled && isBiometricAvailable) {
                OutlinedButton(
                    onClick = {
                        BiometricAuthHelper.authenticateWithBiometricOrDeviceLock(
                            context = context,
                            title = "Unlock Recovery Phrase",
                            subtitle = "Authenticate to view seed phrase",
                            onSuccess = { onSuccess() },
                            onError = { err -> errorMessage = err }
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .testTag("seed_unlock_biometric_button"),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SurfaceCardBorder)
                ) {
                    Icon(Icons.Default.Fingerprint, contentDescription = null, tint = KaspaTea, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Authorize with Biometrics", color = TextPrimary)
                }
            }

            TextButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Cancel", color = TextSecondary)
            }
        }
    }
}

@Composable
private fun RecoveryScreenOverlay(
    seedPhrase: String,
    viewModel: DecentralViewModel,
    isPreUnlocked: Boolean = false,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hasPassword by viewModel.hasWalletPassword.collectAsState()
    val biometricsEnabled by viewModel.biometricsEnabled.collectAsState()

    var isRevealed by remember { mutableStateOf(isPreUnlocked) }
    var seedRefreshEpoch by remember { mutableStateOf(0) }
    var passwordInput by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var copyNotice by remember { mutableStateOf(false) }

    val resolvedSeedPhrase = remember(seedPhrase, isRevealed, seedRefreshEpoch) {
        if (isRevealed) (viewModel.getActiveSeedPhrase() ?: seedPhrase) else seedPhrase
    }
    val words = remember(resolvedSeedPhrase) {
        if (resolvedSeedPhrase.isNotBlank()) resolvedSeedPhrase.trim().split(Regex("\\s+")) else emptyList()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .clickable(enabled = false) {}
            .testTag("recovery_screen_overlay")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Close",
                        tint = TextPrimary
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Recovery Phrase",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    // Security Warning Card
                    Surface(
                        color = AmberCentral.copy(alpha = 0.1f),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, AmberCentral.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = null,
                                tint = AmberCentral,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Confidential Master Key",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = AmberCentral
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Your 12-word seed phrase gives full control of your wallet funds. Never share it, photograph it, or enter it on untrusted sites.",
                                    fontSize = 11.5.sp,
                                    color = TextSecondary,
                                    lineHeight = 16.sp
                                )
                            }
                        }
                    }
                }

                if (!isRevealed) {
                    item {
                        Surface(
                            color = SurfaceCard,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, SurfaceCardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = KaspaTea,
                                    modifier = Modifier.size(36.dp)
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = "Security Verification Required",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Enter your wallet password or authenticate to reveal the phrase.",
                                    fontSize = 12.sp,
                                    color = TextSecondary,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(16.dp))

                                OutlinedTextField(
                                    value = passwordInput,
                                    onValueChange = {
                                        passwordInput = it
                                        errorMessage = null
                                    },
                                    label = { Text("Wallet Password") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = KaspaTea,
                                        unfocusedBorderColor = SurfaceCardBorder,
                                        focusedTextColor = TextPrimary,
                                        unfocusedTextColor = TextPrimary
                                    ),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )

                                if (!errorMessage.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(errorMessage ?: "", color = RedTamper, fontSize = 11.sp)
                                }

                                Spacer(modifier = Modifier.height(16.dp))

                                Button(
                                    onClick = {
                                        viewModel.unlockWalletWithPassword(passwordInput) { matches ->
                                            if (matches) {
                                                isRevealed = true
                                                errorMessage = null
                                            } else {
                                                errorMessage = "Incorrect password. Please try again."
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().height(48.dp)
                                ) {
                                    Text("Reveal Seed Phrase", color = SurfaceDark, fontWeight = FontWeight.Bold)
                                }

                                if (biometricsEnabled && BiometricAuthHelper.isDeviceLockAvailable(context)) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    OutlinedButton(
                                        onClick = {
                                            BiometricAuthHelper.authenticateWithBiometricOrDeviceLock(
                                                context = context,
                                                title = "Authorize Seed Reveal",
                                                subtitle = "Authenticate to view recovery phrase",
                                                onSuccess = { isRevealed = true },
                                                onError = { err -> errorMessage = err }
                                            )
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, KaspaTea.copy(alpha = 0.5f)),
                                        modifier = Modifier.fillMaxWidth().height(48.dp)
                                    ) {
                                        Icon(Icons.Default.Fingerprint, null, tint = KaspaTea, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Unlock with Biometrics", color = KaspaTea)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    item {
                        var isPhraseMasked by remember { mutableStateOf(false) }
                        Surface(
                            color = SurfaceDark,
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.dp, SurfaceCardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Your 12-Word Recovery Phrase",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextMuted
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = { isPhraseMasked = !isPhraseMasked },
                                            modifier = Modifier.size(32.dp).testTag("mask_reveal_icon")
                                        ) {
                                            Icon(
                                                imageVector = if (!isPhraseMasked) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                                contentDescription = if (!isPhraseMasked) "Mask Phrase" else "Click to Reveal Phrase",
                                                tint = if (!isPhraseMasked) KaspaTea else TextMuted,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(2.dp))
                                        TextButton(
                                            onClick = {
                                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                clipboard.setPrimaryClip(ClipData.newPlainText("Kaspa Recovery Phrase", resolvedSeedPhrase))
                                                copyNotice = true
                                            }
                                        ) {
                                            Icon(Icons.Default.ContentCopy, contentDescription = null, tint = KaspaTea, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(if (copyNotice) "Copied!" else "Copy", color = KaspaTea, fontSize = 12.sp)
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(12.dp))

                                if (words.isEmpty()) {
                                    Text(
                                        text = "Device biometric or PIN authentication is required to unlock the Keystore wallet key.",
                                        fontSize = 12.sp,
                                        color = AmberCentral
                                    )
                                    if (BiometricAuthHelper.isDeviceLockAvailable(context)) {
                                        Spacer(modifier = Modifier.height(10.dp))
                                        OutlinedButton(
                                            onClick = {
                                                BiometricAuthHelper.authenticateWithBiometricOrDeviceLock(
                                                    context = context,
                                                    title = "Authorize Seed Reveal",
                                                    subtitle = "Authenticate with biometric or device PIN to decrypt Keystore key",
                                                    onSuccess = {
                                                        errorMessage = null
                                                        seedRefreshEpoch++
                                                    },
                                                    onError = { err -> errorMessage = err }
                                                )
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            border = BorderStroke(1.dp, KaspaTea.copy(alpha = 0.5f)),
                                            modifier = Modifier.fillMaxWidth().height(44.dp)
                                        ) {
                                            Icon(Icons.Default.Fingerprint, null, tint = KaspaTea, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Unlock Keystore with Biometrics", color = KaspaTea)
                                        }
                                    }
                                    if (!errorMessage.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(errorMessage ?: "", color = RedTamper, fontSize = 11.sp)
                                    }
                                }

                                // Numbered Grid of Words
                                for (rowIdx in 0 until (words.size + 1) / 2) {
                                    val leftIdx = rowIdx * 2
                                    val rightIdx = leftIdx + 1
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        if (leftIdx < words.size) {
                                            Surface(
                                                color = SurfaceCard,
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, SurfaceCardBorder.copy(alpha = 0.6f)),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clickable { if (isPhraseMasked) isPhraseMasked = false }
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = "${leftIdx + 1}.",
                                                        fontSize = 11.sp,
                                                        color = TextMuted,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.width(22.dp)
                                                    )
                                                    Text(
                                                        text = if (!isPhraseMasked) words[leftIdx] else "••••••",
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        fontFamily = FontFamily.Monospace,
                                                        color = if (!isPhraseMasked) KaspaTea else TextMuted
                                                    )
                                                }
                                            }
                                        }

                                        if (rightIdx < words.size) {
                                            Surface(
                                                color = SurfaceCard,
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, SurfaceCardBorder.copy(alpha = 0.6f)),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clickable { if (isPhraseMasked) isPhraseMasked = false }
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = "${rightIdx + 1}.",
                                                        fontSize = 11.sp,
                                                        color = TextMuted,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.width(22.dp)
                                                    )
                                                    Text(
                                                        text = if (!isPhraseMasked) words[rightIdx] else "••••••",
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        fontFamily = FontFamily.Monospace,
                                                        color = if (!isPhraseMasked) KaspaTea else TextMuted
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                }
                            }
                        }
                    }

                    if (words.isNotEmpty()) {
                        item {
                            val isBackupConfirmed by viewModel.isRecoveryBackupConfirmed.collectAsState()
                            var backupCheckboxChecked by remember(isBackupConfirmed) { mutableStateOf(isBackupConfirmed) }
                            Surface(
                                color = SurfaceCard,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (isBackupConfirmed) KaspaTea.copy(alpha = 0.5f) else AmberCentral.copy(alpha = 0.4f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(enabled = !isBackupConfirmed) {
                                                backupCheckboxChecked = !backupCheckboxChecked
                                            }
                                            .testTag("confirm_recovery_backup_checkbox_row")
                                    ) {
                                        Checkbox(
                                            checked = backupCheckboxChecked,
                                            enabled = !isBackupConfirmed,
                                            onCheckedChange = { checked ->
                                                backupCheckboxChecked = checked
                                            },
                                            modifier = Modifier.testTag("confirm_recovery_backup_checkbox")
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = if (isBackupConfirmed) {
                                                "Recovery phrase backup confirmed."
                                            } else {
                                                "I have written down and safely stored my 12-word recovery phrase."
                                            },
                                            fontSize = 12.sp,
                                            color = if (isBackupConfirmed) KaspaTea else TextPrimary,
                                            lineHeight = 16.sp
                                        )
                                    }
                                    if (!isBackupConfirmed) {
                                        Button(
                                            onClick = { viewModel.confirmRecoveryBackup() },
                                            enabled = backupCheckboxChecked,
                                            colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("confirm_recovery_backup_button")
                                        ) {
                                            Text(
                                                text = "Confirm Backup",
                                                color = SurfaceDark,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 14.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Button(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Kaspa Recovery Phrase", resolvedSeedPhrase))
                                copyNotice = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(50.dp)
                        ) {
                            Icon(Icons.Default.ContentCopy, null, tint = SurfaceDark, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (copyNotice) "Phrase Copied!" else "Copy Recovery Phrase",
                                color = SurfaceDark,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }

            // Bottom Close Action
            Surface(
                color = SurfaceElevated,
                border = BorderStroke(1.dp, SurfaceCardBorder.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    TextButton(
                        onClick = onClose,
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    ) {
                        Text("Done", color = TextSecondary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SignOutBottomSheet(
    viewModel: DecentralViewModel,
    onDismiss: () -> Unit
) {
    var passwordInput by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var hasRecoveryPhraseConfirmed by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val biometricsEnabled by viewModel.biometricsEnabled.collectAsState()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        contentColor = TextPrimary,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = CircleShape,
                    color = RedTamper.copy(alpha = 0.15f),
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = null,
                            tint = RedTamper,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Delete Wallet",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "Confirm with your wallet password",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
            }

            Text(
                text = "This erases the wallet from this phone. You can only restore it with its 12-word recovery phrase.",
                fontSize = 13.sp,
                color = TextSecondary,
                lineHeight = 18.sp
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = hasRecoveryPhraseConfirmed,
                    onCheckedChange = {
                        hasRecoveryPhraseConfirmed = it
                        errorMessage = null
                    }
                )
                Text(
                    text = "I confirm I have the 12-word recovery phrase.",
                    fontSize = 12.sp,
                    color = TextPrimary
                )
            }

            OutlinedTextField(
                value = passwordInput,
                onValueChange = {
                    passwordInput = it
                    errorMessage = null
                },
                label = { Text("Wallet Password") },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth().testTag("sign_out_password_input"),
                isError = errorMessage != null,
                supportingText = {
                    if (errorMessage != null) Text(errorMessage!!, color = RedTamper)
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = KaspaTea,
                    unfocusedBorderColor = SurfaceCardBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    errorBorderColor = RedTamper
                ),
                singleLine = true
            )

            Button(
                onClick = {
                    if (!hasRecoveryPhraseConfirmed) {
                        errorMessage = "Confirm that you have your 12-word recovery phrase before deleting this wallet."
                        return@Button
                    }
                    if (passwordInput.isBlank()) {
                        errorMessage = "Please enter your wallet password"
                        return@Button
                    }
                    viewModel.unlockWalletWithPassword(passwordInput) { matches ->
                        if (matches) {
                            viewModel.signOutActiveAccount()
                            viewModel.setTab(AppTab.BROWSER_GATEWAY)
                            onDismiss()
                        } else {
                            errorMessage = "Incorrect wallet password"
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("sign_out_confirm_button"),
                colors = ButtonDefaults.buttonColors(containerColor = RedTamper),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Delete Wallet", color = Color.White, fontWeight = FontWeight.Bold)
            }

            if (biometricsEnabled && BiometricAuthHelper.isDeviceLockAvailable(context)) {
                OutlinedButton(
                    onClick = {
                        if (!hasRecoveryPhraseConfirmed) {
                            errorMessage = "Confirm that you have your 12-word recovery phrase before deleting this wallet."
                            return@OutlinedButton
                        }
                        BiometricAuthHelper.authenticateWithBiometricOrDeviceLock(
                            context = context,
                            title = "Delete Wallet",
                            subtitle = "Authenticate to erase this wallet from this phone",
                            onSuccess = {
                                viewModel.signOutActiveAccount()
                                viewModel.setTab(AppTab.BROWSER_GATEWAY)
                                onDismiss()
                            },
                            onError = { err ->
                                errorMessage = err
                            }
                        )
                    },
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SurfaceCardBorder)
                ) {
                    Icon(Icons.Default.Fingerprint, contentDescription = null, tint = KaspaTea, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Authorize with Biometrics", color = TextPrimary)
                }
            }

            TextButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Cancel", color = TextSecondary)
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun NetworkDetailsScreenOverlay(
    selectedNetwork: String,
    testnetAddress: String,
    customKaspaRestEndpoint: String = "",
    onOpenNetworkSwitch: () -> Unit,
    onClose: () -> Unit
) {
    val isEvm = selectedNetwork.contains("Kasplex", ignoreCase = true) || selectedNetwork.contains("Igra", ignoreCase = true)
    val isIgra = selectedNetwork.contains("Igra", ignoreCase = true)
    val isKasplex = selectedNetwork.contains("Kasplex", ignoreCase = true)
    val isMainnet = selectedNetwork.contains("Mainnet", ignoreCase = true)

    val currencySymbol = when {
        isIgra -> "iKAS"
        selectedNetwork.contains("Testnet", ignoreCase = true) && !isKasplex -> "tKAS"
        else -> "KAS"
    }

    val networkProtocolName = when {
        isIgra -> if (selectedNetwork.contains("Galleon", true)) "Igra Galleon Dev & Testnet" else "Igra L2 Execution Layer"
        isKasplex -> if (selectedNetwork.contains("Testnet", true)) "Kasplex EVM Testnet" else "Kasplex EVM Layer 2"
        selectedNetwork.contains("Mainnet", true) -> "Kaspa Native L1 BlockDAG"
        selectedNetwork.contains("11", true) -> "Kaspa Testnet 11 (10 BPS DAG)"
        else -> "Kaspa Testnet 10 (1 BPS DAG)"
    }

    val signDerivationPath = when {
        isEvm -> "m/44'/60'/0'/0/0 (secp256k1 EIP-155)"
        else -> "m/44'/111111'/0'/0/0 (Schnorr / secp256k1)"
    }

    val broadcastEndpoint = when {
        selectedNetwork.contains("Igra Mainnet", true) -> "https://rpc.igralabs.com:8545"
        selectedNetwork.contains("Galleon", true) -> "https://galleon-testnet.igralabs.com:8545"
        selectedNetwork.contains("Kasplex Testnet", true) -> "https://rpc.kasplextest.xyz"
        isKasplex -> "https://evmrpc.kasplex.org"
        selectedNetwork.contains("Mainnet", true) -> customKaspaRestEndpoint.ifBlank { com.example.network.KaspaWalletService.DEFAULT_MAINNET_ENDPOINT }
        selectedNetwork.contains("11", true) -> com.example.network.KaspaWalletService.DEFAULT_TESTNET_11_ENDPOINT
        else -> com.example.network.KaspaWalletService.DEFAULT_TESTNET_10_ENDPOINT
    }

    val explorerUrl = when {
        selectedNetwork.contains("Kasplex Mainnet", ignoreCase = true) -> "https://explorer.kasplex.org"
        selectedNetwork.contains("Igra Mainnet", ignoreCase = true) -> "https://tidx.igralabs.com/explore"
        selectedNetwork.contains("Kasplex Testnet", ignoreCase = true) -> "https://testnet.kasplex.org"
        selectedNetwork.contains("Galleon", ignoreCase = true) -> "https://galleon.igralabs.com"
        isMainnet -> "https://kaspa.stream"
        selectedNetwork.contains("11", true) -> "https://tn11.kaspa.stream"
        else -> "https://tn10.kaspa.stream"
    }

    val themeColor = when {
        isKasplex -> ElectricCyan
        isIgra -> Color(0xFF7C4DFF)
        isMainnet -> KaspaTea
        else -> Color(0xFF00B0FF)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .clickable(enabled = false) {}
            .testTag("network_details_screen_overlay")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Close",
                        tint = TextPrimary
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Network Details",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Surface(
                        color = SurfaceCard,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, themeColor.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = themeColor.copy(alpha = 0.15f),
                                modifier = Modifier.size(56.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Public,
                                        contentDescription = null,
                                        tint = themeColor,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = selectedNetwork,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = themeColor.copy(alpha = 0.15f)
                            ) {
                                Text(
                                    text = if (isEvm) "EVM LAYER 2" else if (isMainnet) "LAYER 1 MAINNET" else "LAYER 1 TESTNET",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = themeColor,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }

                // Derivation & Sign Path Card
                item {
                    Surface(
                        color = SurfaceDark,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, SurfaceCardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Sign Derivation Path",
                                fontSize = 12.sp,
                                color = TextSecondary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = signDerivationPath,
                                fontSize = 13.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = KaspaTea
                            )
                            Text(
                                text = if (isIgra) {
                                    "Transactions on Igra L2 use standard EVM sign derivation path m/44'/60'/0'/0/0 (EIP-155 secp256k1) and sign execution payloads settled on Igra."
                                } else if (isKasplex) {
                                    "Transactions on Kasplex use EVM sign derivation path m/44'/60'/0'/0/0 (EIP-155 secp256k1) and sign smart contract state transitions."
                                } else {
                                    "Transactions on Kaspa Native use Schnorr/secp256k1 derivation path m/44'/111111'/0'/0/0 for instant UTXO BlockDAG transfers."
                                },
                                fontSize = 11.5.sp,
                                color = TextMuted,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }

                // Broadcast Endpoint & RPC Card
                item {
                    Surface(
                        color = SurfaceDark,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, SurfaceCardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Kaspa REST API Endpoint",
                                    fontSize = 12.sp,
                                    color = TextSecondary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (isEvm) "JSON-RPC (EVM)" else "HTTPS / REST",
                                    fontSize = 10.sp,
                                    color = TextMuted,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            Text(
                                text = broadcastEndpoint,
                                fontSize = 12.5.sp,
                                fontFamily = FontFamily.Monospace,
                                color = ElectricCyan
                            )
                            Text(
                                text = if (isIgra) {
                                    "Transactions broadcast directly to Igra Execution Layer RPC (rpc.igralabs.com:8545). Gas execution fee is settled in iKAS."
                                } else if (isKasplex) {
                                    "Transactions broadcast directly to Kasplex Layer 2 RPC (evmrpc.kasplex.org). Gas fee is settled in KAS."
                                } else {
                                    "Kaspa REST API for network data and signed transaction submission via POST /transactions. The selected network determines the API host."
                                },
                                fontSize = 11.5.sp,
                                color = TextMuted,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }

                // KCC-20 indexer endpoints are separate from native Kaspa REST.
                if (!isEvm && isMainnet) {
                    item {
                        Surface(
                            color = SurfaceDark,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, SurfaceCardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("KCC20 INDEXER ENDPOINTS", fontSize = 12.sp, color = TextSecondary, fontWeight = FontWeight.SemiBold)
                                Text("Primary · Kasvio", fontSize = 12.sp, color = TextPrimary, fontWeight = FontWeight.Bold)
                                Text("https://kasvio.network/api/kcc20/v4", fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, color = ElectricCyan)
                                Text("Fallback · Kascov", fontSize = 12.sp, color = TextPrimary, fontWeight = FontWeight.Bold)
                                Text("https://kascov.io/data/mainnet", fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, color = ElectricCyan)
                                Text("KCC-20 indexer data only. Native KAS UTXOs, signing and transaction submission use the Kaspa REST/node transport above.", fontSize = 11.sp, color = TextMuted, lineHeight = 16.sp)
                            }
                        }
                    }
                }
                // Address & Protocol Specifications Card
                item {
                    Surface(
                        color = SurfaceDark,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, SurfaceCardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "Protocol Specifications",
                                fontSize = 12.sp,
                                color = TextSecondary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Architecture:", fontSize = 12.sp, color = TextMuted)
                                Text(networkProtocolName, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Settlement Currency:", fontSize = 12.sp, color = TextMuted)
                                Text(currencySymbol, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = KaspaTea)
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Address Format:", fontSize = 12.sp, color = TextMuted)
                                Text(if (isEvm) "0x... (EVM Standard)" else if (isMainnet) "kaspa: (CashAddr)" else "kaspatest: (CashAddr)", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = TextPrimary)
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Explorer:", fontSize = 12.sp, color = TextMuted)
                                Text(explorerUrl.substringAfter("://"), fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = ElectricCyan)
                            }
                        }
                    }
                }

                // Switch Network Button
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = onOpenNetworkSwitch,
                        colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(imageVector = Icons.Default.Language, contentDescription = null, tint = SurfaceDark)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Switch Network", color = SurfaceDark, fontWeight = FontWeight.Bold)
                    }
                    Spacer(modifier = Modifier.height(20.dp))
                }
            }
        }
    }
}

enum class WalletSetupStep {
    WELCOME,
    CREATE_DETAILS,
    IMPORT_PHRASE,
    BACKUP_PHRASE
}

@Composable
private fun ManagementOptionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconColor: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = SurfaceDark,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, SurfaceCardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = iconColor.copy(alpha = 0.15f),
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(imageVector = icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(22.dp))
                }
            }
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                Spacer(modifier = Modifier.height(2.dp))
                Text(text = subtitle, fontSize = 12.sp, color = TextSecondary)
            }
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = TextMuted
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletSetupFlow(
    viewModel: DecentralViewModel,
    onBackToBrowser: () -> Unit,
    onWalletReady: () -> Unit = {},
    initialStep: WalletSetupStep = WalletSetupStep.WELCOME,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var currentStep by remember { mutableStateOf(initialStep) }
    var walletName by remember { mutableStateOf("") }
    var walletPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var bip39Passphrase by remember { mutableStateOf("") }
    var importMnemonic by remember { mutableStateOf("") }
    var generatedMnemonic by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var isCreatePasswordVisible by remember { mutableStateOf(false) }
    var isConfirmPasswordVisible by remember { mutableStateOf(false) }
    var isCreatePassphraseVisible by remember { mutableStateOf(false) }

    var isImportPasswordVisible by remember { mutableStateOf(false) }
    var isImportPassphraseVisible by remember { mutableStateOf(false) }
    var isImportPhraseMasked by remember { mutableStateOf(false) }

    var selectedSetupNetwork by remember { mutableStateOf("Kaspa Mainnet") }
    var expandedNetworkDropdown by remember { mutableStateOf(false) }
    val availableNetworks = listOf(
        "Kaspa Mainnet",
        "Kaspa Testnet 10",
        "Kaspa Testnet 11",
        "Kasplex Mainnet",
        "Kasplex Testnet",
        "Igra Mainnet"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    if (currentStep == WalletSetupStep.WELCOME) {
                        onBackToBrowser()
                    } else {
                        currentStep = WalletSetupStep.WELCOME
                    }
                }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = TextPrimary
                    )
                }
            }

            // Content based on step - moved upward with space below
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Top
            ) {
                Spacer(modifier = Modifier.height(16.dp))
                when (currentStep) {
                    WalletSetupStep.WELCOME -> {
                        Surface(
                            shape = CircleShape,
                            color = KaspaTea.copy(alpha = 0.15f),
                            modifier = Modifier.size(84.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.AccountBalanceWallet,
                                    contentDescription = null,
                                    tint = KaspaTea,
                                    modifier = Modifier.size(42.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(20.dp))
                        Text(
                            text = "Welcome to Kaspa Wallet",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Secure non-custodial multi-network wallet for Kaspa BlockDAG, Kasplex EVM, and Igra L2 with BIP39 seed phrase & passphrase support.",
                            fontSize = 13.sp,
                            color = TextSecondary,
                            textAlign = TextAlign.Center,
                            lineHeight = 18.sp
                        )
                        Spacer(modifier = Modifier.height(28.dp))
                        Button(
                            onClick = { currentStep = WalletSetupStep.CREATE_DETAILS },
                            colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(50.dp)
                        ) {
                            Text("Create New Wallet", color = SurfaceDark, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = { currentStep = WalletSetupStep.IMPORT_PHRASE },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                            border = BorderStroke(1.dp, SurfaceCardBorder),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(50.dp)
                        ) {
                            Text("Import Existing Wallet", fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, softWrap = false)
                        }
                        Spacer(modifier = Modifier.height(48.dp))
                    }
                    WalletSetupStep.CREATE_DETAILS -> {
                        Text(
                            text = "Create Wallet",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Configure wallet name, password, network, and optional passphrase.",
                            fontSize = 13.sp,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(24.dp))

                        // Network Dropdown Box
                        ExposedDropdownMenuBox(
                            expanded = expandedNetworkDropdown,
                            onExpandedChange = { expandedNetworkDropdown = !expandedNetworkDropdown },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedTextField(
                                value = selectedSetupNetwork,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Network") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandedNetworkDropdown) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            )
                            ExposedDropdownMenu(
                                expanded = expandedNetworkDropdown,
                                onDismissRequest = { expandedNetworkDropdown = false }
                            ) {
                                availableNetworks.forEach { net ->
                                    DropdownMenuItem(
                                        text = { Text(net) },
                                        onClick = {
                                            selectedSetupNetwork = net
                                            expandedNetworkDropdown = false
                                        }
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedTextField(
                            value = walletName,
                            onValueChange = { walletName = it },
                            label = { Text("Wallet Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedTextField(
                            value = walletPassword,
                            onValueChange = { walletPassword = it },
                            label = { Text("App Encryption Password (min 6 chars)") },
                            visualTransformation = if (isCreatePasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { isCreatePasswordVisible = !isCreatePasswordVisible }) {
                                    Icon(
                                        imageVector = if (isCreatePasswordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (isCreatePasswordVisible) "Hide Password" else "Show Password",
                                        tint = if (isCreatePasswordVisible) KaspaTea else TextMuted
                                    )
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedTextField(
                            value = confirmPassword,
                            onValueChange = { confirmPassword = it },
                            label = { Text("Confirm App Password") },
                            visualTransformation = if (isConfirmPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { isConfirmPasswordVisible = !isConfirmPasswordVisible }) {
                                    Icon(
                                        imageVector = if (isConfirmPasswordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (isConfirmPasswordVisible) "Hide Password" else "Show Password",
                                        tint = if (isConfirmPasswordVisible) KaspaTea else TextMuted
                                    )
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedTextField(
                            value = bip39Passphrase,
                            onValueChange = { bip39Passphrase = it },
                            label = { Text("Passphrase (Optional / 13th word)") },
                            visualTransformation = if (isCreatePassphraseVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { isCreatePassphraseVisible = !isCreatePassphraseVisible }) {
                                    Icon(
                                        imageVector = if (isCreatePassphraseVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (isCreatePassphraseVisible) "Hide Passphrase" else "Show Passphrase",
                                        tint = if (isCreatePassphraseVisible) KaspaTea else TextMuted
                                    )
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (errorMessage != null) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(text = errorMessage ?: "", color = RedTamper, fontSize = 12.sp)
                        }
                        Spacer(modifier = Modifier.height(32.dp))
                        Button(
                            onClick = {
                                if (walletPassword.length < 6) {
                                    errorMessage = "Password must be at least 6 characters"
                                    return@Button
                                }
                                if (walletPassword != confirmPassword) {
                                    errorMessage = "Passwords do not match"
                                    return@Button
                                }
                                viewModel.selectNetwork(selectedSetupNetwork)
                                val mnemonic = com.example.network.CryptoUtils.generateMnemonic()
                                generatedMnemonic = mnemonic
                                currentStep = WalletSetupStep.BACKUP_PHRASE
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(52.dp)
                        ) {
                            Text("Continue to Seed Backup", color = SurfaceDark, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                        Spacer(modifier = Modifier.height(48.dp))
                    }
                    WalletSetupStep.IMPORT_PHRASE -> {
                        Text(
                            text = "Import Recovery Phrase",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Enter your 12 or 24-word recovery phrase, network, and optional passphrase.",
                            fontSize = 13.sp,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(24.dp))

                        // Network Dropdown Box
                        ExposedDropdownMenuBox(
                            expanded = expandedNetworkDropdown,
                            onExpandedChange = { expandedNetworkDropdown = !expandedNetworkDropdown },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedTextField(
                                value = selectedSetupNetwork,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Network") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandedNetworkDropdown) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            )
                            ExposedDropdownMenu(
                                expanded = expandedNetworkDropdown,
                                onDismissRequest = { expandedNetworkDropdown = false }
                            ) {
                                availableNetworks.forEach { net ->
                                    DropdownMenuItem(
                                        text = { Text(net) },
                                        onClick = {
                                            selectedSetupNetwork = net
                                            expandedNetworkDropdown = false
                                        }
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedTextField(
                            value = walletName,
                            onValueChange = { walletName = it },
                            label = { Text("Wallet Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedTextField(
                            value = importMnemonic,
                            onValueChange = { importMnemonic = it },
                            label = { Text("Recovery Phrase (space-separated 12/24 words)") },
                            visualTransformation = if (isImportPhraseMasked) PasswordVisualTransformation() else VisualTransformation.None,
                            trailingIcon = {
                                IconButton(onClick = { isImportPhraseMasked = !isImportPhraseMasked }) {
                                    Icon(
                                        imageVector = if (!isImportPhraseMasked) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (!isImportPhraseMasked) "Mask Recovery Phrase" else "Show Recovery Phrase",
                                        tint = if (!isImportPhraseMasked) KaspaTea else TextMuted
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp),
                            maxLines = 5
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedTextField(
                            value = walletPassword,
                            onValueChange = { walletPassword = it },
                            label = { Text("New App Encryption Password") },
                            visualTransformation = if (isImportPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { isImportPasswordVisible = !isImportPasswordVisible }) {
                                    Icon(
                                        imageVector = if (isImportPasswordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (isImportPasswordVisible) "Hide Password" else "Show Password",
                                        tint = if (isImportPasswordVisible) KaspaTea else TextMuted
                                    )
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedTextField(
                            value = bip39Passphrase,
                            onValueChange = { bip39Passphrase = it },
                            label = { Text("Passphrase (Optional / 13th word)") },
                            visualTransformation = if (isImportPassphraseVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { isImportPassphraseVisible = !isImportPassphraseVisible }) {
                                    Icon(
                                        imageVector = if (isImportPassphraseVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (isImportPassphraseVisible) "Hide Passphrase" else "Show Passphrase",
                                        tint = if (isImportPassphraseVisible) KaspaTea else TextMuted
                                    )
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (errorMessage != null) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(text = errorMessage ?: "", color = RedTamper, fontSize = 12.sp)
                        }
                        Spacer(modifier = Modifier.height(28.dp))
                        Button(
                            onClick = {
                                val wordCount = importMnemonic.trim().split("\\s+".toRegex()).size
                                if (wordCount != 12 && wordCount != 24) {
                                    errorMessage = "Please enter a valid 12 or 24-word recovery phrase (got $wordCount words)"
                                    return@Button
                                }
                                if (walletPassword.length < 6) {
                                    errorMessage = "Password must be at least 6 characters"
                                    return@Button
                                }
                                val finishImport = {
                                    viewModel.selectNetwork(selectedSetupNetwork)
                                    viewModel.importTestnetWallet(
                                        mnemonic = importMnemonic.trim(),
                                        customName = if (walletName.isBlank()) "Imported Wallet" else walletName,
                                        passphrase = bip39Passphrase
                                    )
                                    viewModel.refreshTestnetWallet()
                                    onWalletReady()
                                }
                                BiometricAuthHelper.authenticateWithBiometricOrDeviceLock(
                                    context = context,
                                    title = "Secure Wallet Import",
                                    subtitle = "Authenticate with fingerprint, face, or device PIN to authorize Keystore encryption",
                                    onSuccess = {
                                        viewModel.setWalletPassword(walletPassword, enableBiometrics = true) { saved ->
                                            if (saved) finishImport() else errorMessage = "Could not save wallet password. Please try again."
                                        }
                                    },
                                    onError = { message -> errorMessage = "Wallet import authentication failed: $message" }
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(52.dp)
                        ) {
                            Text("Import Wallet", color = SurfaceDark, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                        Spacer(modifier = Modifier.height(48.dp))
                    }
                    WalletSetupStep.BACKUP_PHRASE -> {
                        val context = LocalContext.current
                        var isRevealed by remember { mutableStateOf(false) }
                        var copyNotice by remember { mutableStateOf(false) }
                        val backupWords = remember(generatedMnemonic) {
                            if (generatedMnemonic.isNotBlank()) generatedMnemonic.trim().split(Regex("\\s+")) else emptyList()
                        }

                        Text(
                            text = "Backup Recovery Phrase",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Write down these words in exact order. This recovery phrase controls your multi-network keys.",
                            fontSize = 13.sp,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                        Surface(
                            color = SurfaceDark,
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.dp, SurfaceCardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .pointerInput(Unit) {
                                    detectTapGestures(
                                        onLongPress = { isRevealed = true },
                                        onTap = { if (!isRevealed) isRevealed = true }
                                    )
                                }
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(
                                            text = "Your Recovery Phrase",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = TextMuted
                                        )
                                        if (!isRevealed) {
                                            Text(
                                                text = "Click or hold eye icon to reveal",
                                                fontSize = 10.sp,
                                                color = KaspaTea.copy(alpha = 0.85f)
                                            )
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        // Mask / Click or Hold to reveal icon
                                        IconButton(
                                            onClick = { isRevealed = !isRevealed },
                                            modifier = Modifier
                                                .size(36.dp)
                                                .pointerInput(Unit) {
                                                    detectTapGestures(
                                                        onLongPress = { isRevealed = true },
                                                        onTap = { isRevealed = !isRevealed }
                                                    )
                                                }
                                        ) {
                                            Icon(
                                                imageVector = if (isRevealed) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                                contentDescription = if (isRevealed) "Mask Phrase" else "Click or Hold to Reveal Phrase",
                                                tint = if (isRevealed) KaspaTea else TextMuted,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(4.dp))
                                        TextButton(
                                            onClick = {
                                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                clipboard.setPrimaryClip(ClipData.newPlainText("Recovery Phrase", generatedMnemonic))
                                                copyNotice = true
                                            }
                                        ) {
                                            Icon(Icons.Default.ContentCopy, contentDescription = null, tint = KaspaTea, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Copy", color = KaspaTea, fontSize = 12.sp)
                                        }
                                    }
                                }
                                if (copyNotice) {
                                    Text(text = "Copied to clipboard!", color = KaspaTea, fontSize = 11.sp, modifier = Modifier.padding(bottom = 8.dp))
                                }
                                Spacer(modifier = Modifier.height(8.dp))

                                // Numbered Grid of Words
                                for (rowIdx in 0 until (backupWords.size + 1) / 2) {
                                    val leftIdx = rowIdx * 2
                                    val rightIdx = leftIdx + 1
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        if (leftIdx < backupWords.size) {
                                            Surface(
                                                color = SurfaceCard,
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, SurfaceCardBorder.copy(alpha = 0.6f)),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clickable { if (!isRevealed) isRevealed = true }
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = "${leftIdx + 1}.",
                                                        fontSize = 11.sp,
                                                        color = TextMuted,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.width(22.dp)
                                                    )
                                                    Text(
                                                        text = if (isRevealed) backupWords[leftIdx] else "••••••",
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        fontFamily = FontFamily.Monospace,
                                                        color = if (isRevealed) KaspaTea else TextMuted
                                                    )
                                                }
                                            }
                                        }

                                        if (rightIdx < backupWords.size) {
                                            Surface(
                                                color = SurfaceCard,
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, SurfaceCardBorder.copy(alpha = 0.6f)),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clickable { if (!isRevealed) isRevealed = true }
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = "${rightIdx + 1}.",
                                                        fontSize = 11.sp,
                                                        color = TextMuted,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.width(22.dp)
                                                    )
                                                    Text(
                                                        text = if (isRevealed) backupWords[rightIdx] else "••••••",
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        fontFamily = FontFamily.Monospace,
                                                        color = if (isRevealed) KaspaTea else TextMuted
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(32.dp))
                        Button(
                            onClick = {
                                val finishSetup = {
                                    viewModel.selectNetwork(selectedSetupNetwork)
                                    viewModel.importTestnetWallet(
                                        mnemonic = generatedMnemonic,
                                        customName = if (walletName.isBlank()) "My Wallet" else walletName,
                                        passphrase = bip39Passphrase
                                    )
                                    viewModel.refreshTestnetWallet()
                                    onWalletReady()
                                }
                                BiometricAuthHelper.authenticateWithBiometricOrDeviceLock(
                                    context = context,
                                    title = "Secure New Wallet",
                                    subtitle = "Authenticate with fingerprint, face, or device PIN before saving the new wallet",
                                    onSuccess = {
                                        if (walletPassword.isBlank()) {
                                            finishSetup()
                                        } else {
                                            viewModel.setWalletPassword(walletPassword, enableBiometrics = true) { saved ->
                                                if (saved) finishSetup() else errorMessage = "Could not save wallet password. Please try again."
                                            }
                                        }
                                    },
                                    onError = { message -> errorMessage = "Wallet creation authentication failed: $message" }
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = KaspaTea),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(52.dp)
                        ) {
                            Text("I’ve Saved My Seed Phrase", color = SurfaceDark, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, softWrap = false)
                        }
                        Spacer(modifier = Modifier.height(48.dp))
                    }
                }
            }
        }
    }
}

@Composable
internal fun Kcc20WalletAssetsCard(
    tokens: List<com.example.network.kaspa.Kcc20WalletToken>,
    isLoading: Boolean,
    isUnavailable: Boolean,
    isMainnet: Boolean,
    isLegacyWalletFlagged: Boolean = false,
    modifier: Modifier = Modifier,
    onRefresh: () -> Unit,
    onSelectToken: (com.example.network.kaspa.Kcc20WalletToken) -> Unit,
    onSendToken: (com.example.network.kaspa.Kcc20WalletToken) -> Unit
) {
    val activeKcc20Tokens = remember(tokens) {
        tokens.filter { (it.balanceRaw.toBigDecimalOrNull() ?: java.math.BigDecimal.ZERO) > java.math.BigDecimal.ZERO }
    }
    val duplicateTickers = remember(activeKcc20Tokens) {
        com.example.network.kaspa.findDuplicateKcc20Tickers(activeKcc20Tokens)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 400.dp)
            .padding(horizontal = 22.dp, vertical = 2.dp)
            .padding(end = 3.dp, bottom = 3.dp)
            .comicPanelShadow(cornerRadius = 16.dp, offsetX = 3.dp, offsetY = 3.dp)
            .background(SurfaceCard, RoundedCornerShape(16.dp))
            .border(1.75.dp, ComicInkRim, RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("wallet_kcc20_assets_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                stringResource(R.string.kcc20_assets_title),
                fontFamily = SpaceGroteskFamily,
                color = ElectricCyan,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (isLoading && activeKcc20Tokens.isNotEmpty()) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(13.dp),
                        color = KaspaTea,
                        strokeWidth = 1.5.dp
                    )
                }
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier
                        .size(34.dp)
                        .testTag("wallet_kcc20_refresh_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh KCC-20 token balances",
                        tint = KaspaTea,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }

        if (isUnavailable) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.ErrorOutline,
                    contentDescription = stringResource(R.string.kcc20_token_balances_unavailable),
                    tint = AmberCentral,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.kcc20_token_balances_unavailable),
                    color = AmberCentral,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.testTag("wallet_kcc20_unavailable_text")
                )
            }
        } else if (activeKcc20Tokens.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (isLoading) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(11.dp),
                            color = KaspaTea,
                            strokeWidth = 1.5.dp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.kcc20_syncing_tokens),
                            color = TextSecondary,
                            fontSize = 11.5.sp
                        )
                    }
                } else {
                    Text(
                        text = stringResource(R.string.kcc20_no_tokens_found),
                        color = TextSecondary,
                        fontSize = 11.5.sp
                    )
                }
            }
        } else {
            activeKcc20Tokens.forEachIndexed { index, token ->
                val meta = resolveKcc20TokenDisplayMeta(token)
                val cleanCov = meta.cleanCov
                val isKnown = meta.isVerified
                val displayName = meta.displayName
                val isDuplicateTicker = isKnown && meta.ticker.uppercase() in duplicateTickers
                val shownAmountText = if (isKnown) {
                    "${meta.formattedBalance} ${meta.ticker}"
                } else {
                    meta.formattedAmountWithUnit
                }
                val priceText = when {
                    !token.marketPriceUsd.isNullOrBlank() -> "≈ $${token.marketPriceUsd} USD"
                    !token.marketPriceKas.isNullOrBlank() -> "≈ ${token.marketPriceKas} KAS"
                    else -> null
                }
                val badgeText = if (isKnown && meta.ticker.isNotBlank()) meta.ticker.take(2).uppercase() else displayName.take(2).uppercase()

                key(cleanCov.ifBlank { "$index" }) {
                    if (index > 0) {
                        HorizontalDivider(color = SurfaceCardBorder, modifier = Modifier.padding(vertical = 6.dp))
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelectToken(token) }
                            .padding(vertical = 2.dp, horizontal = 2.dp)
                            .testTag("wallet_kcc20_token_row_${cleanCov.take(8)}")
                    ) {
                        Kcc20TokenAvatar(
                            covenantId = token.contractId,
                            explicitImageUrl = if (isKnown) token.imageUrl else null,
                            isMainnet = isMainnet,
                            badgeText = badgeText,
                            contentDescription = "$displayName logo",
                            size = 32.dp,
                            fontSize = 11.sp,
                            isVerified = isKnown
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(
                            modifier = Modifier.weight(1f)
                        ) {
                            if (isKnown) {
                                Text(
                                    text = displayName,
                                    color = TextPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else {
                                val unlistedTitle = if (meta.ticker.isNotBlank() &&
                                    !displayName.equals(meta.ticker, ignoreCase = true)
                                ) {
                                    "$displayName (${meta.ticker})"
                                } else {
                                    displayName
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = unlistedTitle,
                                        color = TextPrimary,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Kcc20UnverifiedBadge(shortCov = meta.shortCov)
                                }
                            }
                            if (isDuplicateTicker) {
                                Spacer(modifier = Modifier.height(1.dp))
                                Text(
                                    text = cleanCov,
                                    color = AmberCentral,
                                    fontSize = 9.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("wallet_kcc20_covenant_id_${cleanCov.take(8)}")
                                )
                            }
                            Spacer(modifier = Modifier.height(1.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = shownAmountText,
                                    color = KaspaTea,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (priceText != null) {
                                    Text(
                                        text = priceText,
                                        color = TextSecondary,
                                        fontSize = 10.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (token.outpoints.isNotEmpty()) {
                                Text(
                                    text = "${token.outpoints.size} UTXO${if (token.outpoints.size == 1) "" else "s"}",
                                    color = TextMuted,
                                    fontSize = 9.5.sp
                                )
                            } else if ((token.holderCount ?: 0L) > 0L) {
                                Text(
                                    text = "${token.holderCount} UTXO${if (token.holderCount == 1L) "" else "s"}",
                                    color = TextMuted,
                                    fontSize = 9.5.sp
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        IconButton(
                            onClick = { onSendToken(token) },
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("wallet_kcc20_card_send_${cleanCov.take(8)}")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = if (isKnown) "Send ${meta.ticker}" else "Send ${meta.displayName}",
                                tint = if (isLegacyWalletFlagged) KaspaTea.copy(alpha = 0.35f) else KaspaTea,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun Kcc20TokenDetailSheet(
    token: com.example.network.kaspa.Kcc20WalletToken,
    isMainnet: Boolean = true,
    onDismiss: () -> Unit,
    onSendToken: (com.example.network.kaspa.Kcc20WalletToken) -> Unit = {},
    onOpenExplorer: (String) -> Unit
) {
    val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val meta = remember(token) { resolveKcc20TokenDisplayMeta(token) }
    val isKnown = meta.isVerified
    val displayTitle = meta.displayName
    val displayBadge = if (isKnown) meta.ticker.ifBlank { displayTitle }.take(2).uppercase() else "?"
    val effectiveDecimals = meta.effectiveDecimals
    val buttonUnit = meta.ticker.ifBlank { meta.shortCov }

    val sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SurfaceDark,
        scrimColor = Color.Black.copy(alpha = 0.65f),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .background(SurfaceCardBorder, RoundedCornerShape(2.dp))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp)
                .navigationBarsPadding()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Kcc20TokenAvatar(
                    covenantId = token.contractId,
                    explicitImageUrl = if (isKnown) token.imageUrl else null,
                    isMainnet = isMainnet,
                    badgeText = displayBadge,
                    contentDescription = "$displayTitle logo",
                    size = 48.dp,
                    fontSize = 16.sp,
                    isVerified = isKnown
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(displayTitle, color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(3.dp))
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Surface(
                            color = KaspaTea.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(4.dp),
                            border = BorderStroke(1.dp, KaspaTea.copy(alpha = 0.3f)),
                            modifier = Modifier.align(Alignment.CenterVertically)
                        ) {
                            Text("KCC-20 COVENANT", color = KaspaTea, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                        }
                        if (meta.ticker.isNotBlank()) {
                            Text(
                                meta.ticker,
                                color = TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                        }
                        if (!isKnown) {
                            Box(modifier = Modifier.align(Alignment.CenterVertically)) {
                                Kcc20UnverifiedBadge(shortCov = meta.shortCov)
                            }
                        }
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            val raw = token.balanceRaw.toBigDecimalOrNull()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceCard, RoundedCornerShape(16.dp))
                    .border(1.dp, SurfaceCardBorder, RoundedCornerShape(16.dp))
                    .padding(16.dp)
            ) {
                Text("YOUR HOLDINGS", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = meta.formattedAmountWithUnit,
                    color = KaspaTea,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.testTag("kcc20_detail_balance")
                )
                Spacer(modifier = Modifier.height(4.dp))
                if (meta.decimalsAvailable || token.outpoints.isNotEmpty()) {
                    Text(
                        text = buildString {
                            if (meta.decimalsAvailable) {
                                append("$effectiveDecimals decimal${if (effectiveDecimals == 1) "" else "s"}")
                            }
                            if (token.outpoints.isNotEmpty()) {
                                if (meta.decimalsAvailable) append(" • ")
                                append("${token.outpoints.size} indexed coin outpoint${if (token.outpoints.size == 1) "" else "s"}")
                            }
                        },
                        color = TextSecondary,
                        fontSize = 11.5.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceCard, RoundedCornerShape(16.dp))
                    .border(1.dp, SurfaceCardBorder, RoundedCornerShape(16.dp))
                    .padding(14.dp)
            ) {
                Text("COVENANT CONTRACT ID", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = token.contractId,
                        color = TextPrimary,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            clipboardManager.setText(AnnotatedString(token.contractId))
                            android.widget.Toast.makeText(context, "Contract ID copied!", android.widget.Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy Contract ID", tint = KaspaTea, modifier = Modifier.size(16.dp))
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            val hasSpendableBalance = (raw != null && raw.compareTo(java.math.BigDecimal.ZERO) > 0)
            val detailSendContentColor = if (hasSpendableBalance) SurfaceDark else TextSecondary
            Button(
                onClick = { onSendToken(token) },
                enabled = hasSpendableBalance,
                colors = ButtonDefaults.buttonColors(
                    containerColor = KaspaTea,
                    disabledContainerColor = SurfaceCardBorder
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("kcc20_detail_send_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, tint = detailSendContentColor, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Send $buttonUnit",
                    color = detailSendContentColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedButton(
                onClick = { onOpenExplorer(token.contractId) },
                border = BorderStroke(1.dp, SurfaceCardBorder),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Icon(Icons.Default.OpenInBrowser, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("View Token on KasCov Explorer", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
