package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldMesh
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceCardBorder
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.viewmodel.AppTab
import com.example.viewmodel.DecentralViewModel

import com.example.ui.theme.PhotoBackgroundWrapper
import com.example.ui.theme.PhotoThemeSelectorDialog

@Composable
fun MainScreen(viewModel: DecentralViewModel = viewModel()) {
    val activeTab by viewModel.activeTab.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()
    val isStandalonePwaMode by viewModel.isStandalonePwaMode.collectAsState()
    val showUpdateAvailableDialog by viewModel.showUpdateAvailableDialog.collectAsState()
    val showPasswordVaultSheet by viewModel.showPasswordVaultSheet.collectAsState()
    val showWebAuthnRpIdDialog by viewModel.showWebAuthnRpIdDialog.collectAsState()
    val currentResource by viewModel.currentResource.collectAsState()
    val urlInput by viewModel.urlInput.collectAsState()
    val currentPhotoTheme by viewModel.currentPhotoTheme.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    val onboardingCompleted by viewModel.onboardingCompleted.collectAsState()
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        com.example.security.BrowserLockStore.init(context)
    }
    val isBrowserLockEnabled by com.example.security.BrowserLockStore.isBrowserLockEnabled.collectAsState()
    val isBrowserUnlocked by com.example.security.BrowserLockStore.isBrowserUnlocked.collectAsState()
    val hasCustomBrowserLockPassword by com.example.security.BrowserLockStore.hasCustomLockPassword.collectAsState()
    val sharedPrefs = remember { context.getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE) }
    var onboardingStep by remember(onboardingCompleted) {
        mutableStateOf(if (onboardingCompleted || sharedPrefs.getBoolean("has_seen_tutorial_v1", false)) 2 else 0)
    }

    val defaultBrowserLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { _ -> }

    fun requestDefaultBrowser() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            val roleManager = context.getSystemService(android.content.Context.ROLE_SERVICE) as? android.app.role.RoleManager
            roleManager?.let {
                if (it.isRoleAvailable(android.app.role.RoleManager.ROLE_BROWSER) &&
                    !it.isRoleHeld(android.app.role.RoleManager.ROLE_BROWSER)) {
                    try {
                        val intent = it.createRequestRoleIntent(android.app.role.RoleManager.ROLE_BROWSER)
                        defaultBrowserLauncher.launch(intent)
                    } catch (e: Exception) {}
                }
            }
        }
    }

    LaunchedEffect(statusMessage) {
        statusMessage?.let { msg ->
            val walletBroadcastResult = msg.contains("Broadcasted! Tx:", ignoreCase = true) ||
                msg.contains("Testnet 10 failed:", ignoreCase = true) ||
                msg.contains("Mainnet failed:", ignoreCase = true) ||
                msg.contains("Broadcast Failed", ignoreCase = true) ||
                msg.contains("Fee/change planning", ignoreCase = true) ||
                msg.contains("Insufficient funds", ignoreCase = true)
            if (!walletBroadcastResult) {
                snackbarHostState.showSnackbar(msg)
            }
            viewModel.clearStatusMessage()
        }
    }

    PhotoBackgroundWrapper(currentTheme = currentPhotoTheme) {
        if (isBrowserLockEnabled && !isBrowserUnlocked) {
            BiometricUnlockView(
                hasCustomPassword = hasCustomBrowserLockPassword,
                onVerifyPassword = { candidate ->
                    com.example.security.BrowserLockStore.verifyLockPassword(context, candidate)
                },
                onDeviceCredentialRecovered = {
                    com.example.security.BrowserLockStore.clearCustomLockPasswordAfterDeviceUnlock(context)
                },
                onUnlockSucceeded = {
                    // Marks browser UI unlocked only — wallet signing remains independently gated.
                    com.example.security.BrowserLockStore.markBrowserUnlocked()
                }
            )
        } else {
        Box(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets.systemBars.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
            ) { paddingValues ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                ) {
                    when (activeTab) {
                        AppTab.BROWSER_GATEWAY -> BrowserGatewayScreen(viewModel = viewModel)
                        AppTab.MESH_RADAR -> MeshRadarScreen(viewModel = viewModel)
                        AppTab.TRAFFIC_AUDIT -> TrafficAuditScreen(viewModel = viewModel)
                        AppTab.LIBRARY -> LibraryScreen(viewModel = viewModel)
                        AppTab.KASPA_WALLET -> KaspaTestnetWalletScreen(viewModel = viewModel)
                        AppTab.SI_AGENT -> SiAgentScreen(
                            viewModel = viewModel,
                            onClose = { viewModel.setTab(AppTab.BROWSER_GATEWAY) }
                        )
                        AppTab.DAPPS -> DappsScreen(viewModel = viewModel)
                    }
                }
            }

        // IN-APP UPDATE MODAL PROMPT
        if (showUpdateAvailableDialog) {
            AppUpdateDialog(
                viewModel = viewModel,
                onDismissRequest = { viewModel.dismissUpdateDialog() }
            )
        }

        val activePageUrl = currentResource?.url?.takeIf { it.startsWith("http", ignoreCase = true) }
            ?: urlInput.takeIf { it.startsWith("http", ignoreCase = true) }

        if (showPasswordVaultSheet) {
            PasswordVaultSheet(
                viewModel = viewModel,
                currentPageUrl = activePageUrl,
                onNavigateToUrl = { targetUrl ->
                    viewModel.setTab(AppTab.BROWSER_GATEWAY)
                    viewModel.onUserSubmitUrl(targetUrl)
                },
                onDismiss = { viewModel.setShowPasswordVaultSheet(false) }
            )
        }

        if (showWebAuthnRpIdDialog) {
            WebAuthnDiagnosticsDialog(
                currentUrl = activePageUrl,
                viewModel = viewModel,
                onDismiss = { viewModel.setShowWebAuthnRpIdDialog(false) }
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                    )
                )
                .padding(bottom = 12.dp)
        )

        // PERSISTENT FIRST-LAUNCH ONLY SPLASH OVERLAY (Minimalist with all card boxes and writeups removed)
        if (onboardingStep < 2 && !isStandalonePwaMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ObsidianBg)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp)
                ) {
                    // Top Bar with Skip Action
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = {
                                viewModel.setOnboardingCompleted(true)
                                sharedPrefs.edit().putBoolean("has_seen_tutorial_v1", true).apply()
                                onboardingStep = 2
                                requestDefaultBrowser()
                            }
                        ) {
                            Text(
                                text = "Skip",
                                color = TextMuted,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    // Step 0: Minimal Welcome Screen
                    if (onboardingStep == 0) {
                        Spacer(modifier = Modifier.weight(1f))

                        SplashLaunchLogo(sizeDp = 88)

                        Spacer(modifier = Modifier.height(24.dp))

                        Text(
                            text = "Kazium",
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            letterSpacing = 0.4.sp
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        Text(
                            text = "Private Browser & Kaspa Wallet",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = ElectricCyan,
                            letterSpacing = 0.2.sp
                        )

                        Spacer(modifier = Modifier.weight(1f))

                        // Step Indicator (Circles)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(ElectricCyan)
                            )
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(SurfaceCardBorder)
                            )
                        }

                        Spacer(modifier = Modifier.height(18.dp))

                        // Next Button
                        Button(
                            onClick = { onboardingStep = 1 },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ElectricCyan,
                                contentColor = ObsidianBg
                            ),
                            contentPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp),
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier
                                .height(44.dp)
                                .widthIn(min = 160.dp, max = 220.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = "Next",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.3.sp
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(40.dp))
                    } else {
                        // Step 1: Next Tutorial Screen with Missions Write-up (Card-free)
                        Spacer(modifier = Modifier.weight(0.3f))

                        SplashLaunchLogo(sizeDp = 64)

                        Spacer(modifier = Modifier.height(14.dp))

                        Text(
                            text = "Core Missions",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            letterSpacing = 0.3.sp
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        Text(
                            text = "Peer-to-Peer Web & Native Assets",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = ElectricCyan,
                            letterSpacing = 0.2.sp
                        )

                        Spacer(modifier = Modifier.height(24.dp))

                        // Clean mission statements without card boxes
                        Column(
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 380.dp)
                                .padding(horizontal = 8.dp)
                        ) {
                            MissionRow(
                                icon = Icons.Default.Hub,
                                title = "Decentralized Mesh Routing",
                                description = "Distributed peer-to-peer content delivery and resilient lookup without centralized DNS gatekeepers."
                            )
                            MissionRow(
                                icon = Icons.Default.Speed,
                                title = "Web Networking & Privacy Controls",
                                description = "Uses the configured Android networking stack and best-effort request filtering. No Tor anonymity or HTTP/3-only guarantee."
                            )
                            MissionRow(
                                icon = Icons.Default.Security,
                                title = "Privacy & Security Controls",
                                description = "Includes tracker filtering and local wallet-key protection. These controls cannot guarantee zero tracking or anonymity."
                            )
                        }

                        Spacer(modifier = Modifier.weight(0.5f))

                        // Step Indicator (Circles)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(SurfaceCardBorder)
                            )
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(ElectricCyan)
                            )
                        }

                        Spacer(modifier = Modifier.height(20.dp))

                        // Tutorial Action Buttons with flexbox row alignment (align-items: center, gap: 8dp)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .testTag("browser-nav-container")
                                .fillMaxWidth()
                                .widthIn(max = 360.dp)
                                .padding(horizontal = 8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onboardingStep = 0 },
                                shape = RoundedCornerShape(20.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, SurfaceCardBorder),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                            ) {
                                Text(
                                    text = "Back",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            Button(
                                onClick = {
                                    viewModel.setOnboardingCompleted(true)
                                    sharedPrefs.edit().putBoolean("has_seen_tutorial_v1", true).apply()
                                    onboardingStep = 2
                                    requestDefaultBrowser()
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ElectricCyan,
                                    contentColor = ObsidianBg
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                                shape = RoundedCornerShape(20.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = "Enter",
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.2.sp
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(28.dp))
                    }
                }
            }
        }
        }
    }
}
}

/**
 * Splash Tutorial Logo displaying clean reverse K Kaspa logo without cardboard container.
 */
@Composable
private fun SplashLaunchLogo(
    modifier: Modifier = Modifier,
    sizeDp: Int = 72
) {
    Box(
        modifier = modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(Color(0xFF0C0D10)),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_kaspa_launch_square),
            contentDescription = "Kaspa Logo",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
        )
    }
}

/**
 * Clean, card-free mission row highlighting core decentralized browser objectives.
 */
@Composable
private fun MissionRow(
    icon: ImageVector,
    title: String,
    description: String? = null,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = if (description != null) Alignment.Top else Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(SurfaceDark),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = ElectricCyan,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                letterSpacing = 0.2.sp
            )
            if (description != null) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = description,
                    fontSize = 11.5.sp,
                    color = TextSecondary,
                    lineHeight = 16.5.sp
                )
            }
        }
    }
}


