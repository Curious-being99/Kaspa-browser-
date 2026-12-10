package com.example.ui

import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.ContentEntity
import com.example.ui.components.ComicIconBadgeButton
import com.example.ui.components.ComicPanelCard
import com.example.ui.components.ComicPressButton
import com.example.ui.components.comicPanelShadow
import com.example.ui.theme.ComicInkOutline
import com.example.ui.theme.ComicInkRim
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.FredokaDisplayFamily
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.PhotoBackgroundWrapper
import com.example.ui.theme.PhotoThemePreferences
import com.example.ui.theme.PhotoThemeSelectorDialog
import com.example.ui.theme.RedTamper
import com.example.ui.theme.SpaceGroteskFamily
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceCardBorder
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletBridge
import com.example.viewmodel.AppTab
import com.example.viewmodel.DecentralViewModel

/**
 * Pixel-accurate implementation of the Kazium Home/Start Screen
 * matching the user reference design:
 * - Top Header & Hero Banner with Anime character, Kaspa cap/hoodie, and "Kaspa The Fastest Blockchain"
 * - Interactive hotspot overlays for Logo (Account), Shield (Security), and Gear (Settings / 3-dot menu)
 * - Rounded Pill Search Omnibox
 * - Original Speed Dial Shortcuts Dock (Kaspa.org, Braid, Kaspa.com, Kaspa.stream, igralabs, Kaskad, KaChat, Kasplay, Dotk, Kasmap, KaspaRocket, user custom shortcuts & Add shortcut dialog)
 * - Original Kaspa News section connected directly to live BlockDAG & RSS feeds (categories filter, video cards, news cards, live refresh)
 * - Bottom Navigation Bar with Home, Browser, Wallet, SI Agent, More (3 dots -> triggers 3-dot menu)
 */
@Composable
fun BrowserHomeScreen(
    pinnedContents: List<ContentEntity> = emptyList(),
    viewModel: DecentralViewModel,
    onNavigate: (String) -> Unit,
    onOpenAccount: () -> Unit = {},
    onOpenShield: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenBookmarks: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onOpenQrScanner: () -> Unit = {},
    onSelectTab: (AppTab) -> Unit = {},
    onOpenBrowser: () -> Unit = {},
    onOpenNewTab: () -> Unit = {},
    onOpenDevConsole: () -> Unit = {},
    onToggleDesktopMode: () -> Unit = {},
    onOpenInstallSheet: () -> Unit = {},
    onToggleReaderMode: () -> Unit = {},
    onOpenTranslate: () -> Unit = {},
    onOpenThemeDialog: () -> Unit = {},
    onToggleBookmark: () -> Unit = {},
    isBookmarked: Boolean = false,
    desktopModeEnabled: Boolean = false,
    isReaderMode: Boolean = false,
    isPageTranslated: Boolean = false,
    hasUpdateAvailable: Boolean = false,
    onOpenTabSwitcher: () -> Unit = {},
    tabCount: Int = 1
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    val keyboardController = LocalSoftwareKeyboardController.current

    val blockedTrackersCount by viewModel.blockedTrackersCount.collectAsState()
    val isPrivacyRelayEnabled by viewModel.isPrivacyRelayEnabled.collectAsState()
    val incognitoMode by viewModel.incognitoMode.collectAsState()
    val selectedNetwork by viewModel.selectedNetwork.collectAsState()

    var customShortcuts by remember {
        mutableStateOf(CustomShortcutManager.loadShortcuts(context))
    }
    var showAddDialog by remember { mutableStateOf(false) }
    var shortcutToDelete by remember { mutableStateOf<CustomShortcut?>(null) }
    var addShortcutName by remember { mutableStateOf("") }
    var addShortcutUrl by remember { mutableStateOf("https://") }
    var showMoreMenu by remember { mutableStateOf(false) }

    val homeUiPrefs = remember(context) {
        context.getSharedPreferences("kazium_home_ui_prefs", Context.MODE_PRIVATE)
    }
    var showShortcutsSection by remember {
        mutableStateOf(homeUiPrefs.getBoolean("show_home_shortcuts", true))
    }

    val photoThemePrefs = remember { PhotoThemePreferences(context) }
    var currentPhotoTheme by remember { mutableStateOf(photoThemePrefs.getSavedTheme()) }
    var isAutoRotate by remember { mutableStateOf(photoThemePrefs.isAutoRotateEnabled()) }
    var showPhotoThemeDialog by remember { mutableStateOf(false) }

    // Trigger live background fetch of real Kaspa feeds on startup
    LaunchedEffect(Unit) {
        viewModel.refreshNewsFeeds()
    }

    // Balanced Instant Mode: warm the primary top site for instant first tap
    LaunchedEffect(incognitoMode, isPrivacyRelayEnabled, customShortcuts, pinnedContents) {
        if (incognitoMode || isPrivacyRelayEnabled) {
            com.example.engine.BrowserEngineManager.cancelSpeculativeWork("home_privacy_active")
            return@LaunchedEffect
        }
        val topSiteUrl = customShortcuts.firstOrNull()?.url?.takeIf { it.startsWith("https://", ignoreCase = true) }
            ?: pinnedContents.firstOrNull()?.centralizedMirrorUrl?.takeIf { it.startsWith("https://", ignoreCase = true) }
            ?: "https://kaspa.org"
        kotlinx.coroutines.delay(450L)
        com.example.engine.BrowserEngineManager.scheduleSpeculativePreload(
            context = context,
            rawUrl = topSiteUrl,
            activeWebView = null,
            allowPrerender = false,
            isPrivacyBlocked = incognitoMode || isPrivacyRelayEnabled,
            hasRendererCrash = false
        )
    }

    // Balanced preconnect when typing a domain in the Home search bar
    LaunchedEffect(searchQuery, incognitoMode, isPrivacyRelayEnabled) {
        if (incognitoMode || isPrivacyRelayEnabled) return@LaunchedEffect
        val typed = searchQuery.trim()
        val looksLikeUrl = typed.length >= 4 &&
            !typed.contains(' ') &&
            (typed.startsWith("https://", ignoreCase = true) ||
                (typed.contains('.') && !typed.startsWith("http://", ignoreCase = true)))
        if (!looksLikeUrl) return@LaunchedEffect
        kotlinx.coroutines.delay(250L)
        val candidateUrl = if (typed.startsWith("https://", ignoreCase = true)) typed else "https://$typed"
        com.example.engine.BrowserEngineManager.scheduleSpeculativePreload(
            context = context,
            rawUrl = candidateUrl,
            activeWebView = null,
            allowPrerender = false,
            isPrivacyBlocked = false,
            hasRendererCrash = false
        )
    }

    val homeDensity = LocalDensity.current
    var homeViewportHeightDp by remember { mutableStateOf(640.dp) }
    val moreMenuScrollState = rememberScrollState()

    PhotoBackgroundWrapper(currentTheme = currentPhotoTheme) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { size ->
                    homeViewportHeightDp = with(homeDensity) { size.height.toDp() }
                }
                .background(Color.Transparent)
        ) {
            // HERO COMIC PANEL HEADER + CHUNKY CEL-SHADED OMNIBOX
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp)
            ) {
                val bannerDrawables = listOf(
                    R.drawable.kaspa_hero_header_clean,
                    R.drawable.kaspa_hero_avatar_privacy,
                    R.drawable.kaspa_hero_avatar_charts,
                    R.drawable.kaspa_hero_avatar_payments,
                    R.drawable.kaspa_hero_avatar_nodes,
                    R.drawable.kaspa_hero_avatar_mining
                )
                var bannerIndex by remember { mutableStateOf(0) }

                LaunchedEffect(Unit) {
                    while (true) {
                        kotlinx.coroutines.delay(15000L)
                        bannerIndex = (bannerIndex + 1) % bannerDrawables.size
                    }
                }

                // Comic-framed hero illustration panel with crisp ink divider
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(126.dp)
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .comicPanelShadow(
                            cornerRadius = 18.dp,
                            offsetX = 3.dp,
                            offsetY = 3.dp,
                            shadowColor = ComicInkOutline
                        )
                        .clip(RoundedCornerShape(18.dp))
                        .border(2.dp, ComicInkOutline, RoundedCornerShape(18.dp))
                ) {
                    Crossfade(
                        targetState = bannerDrawables[bannerIndex],
                        animationSpec = tween(durationMillis = 900),
                        modifier = Modifier.fillMaxSize(),
                        label = "avatar_banner_carousel"
                    ) { drawableRes ->
                        Image(
                            painter = painterResource(id = drawableRes),
                            contentDescription = "Kaspa Avatar Showcase",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Crisp graphic top/bottom inked gradient keeping illustration vibrant and legible
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0.0f to ObsidianBg.copy(alpha = 0.62f),
                                    0.42f to ObsidianBg.copy(alpha = 0.14f),
                                    1.0f to ObsidianBg.copy(alpha = 0.72f)
                                )
                            )
                    )

                    // Top Comic Brand Header & Action Badges
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 10.dp, top = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Kaspa",
                                fontFamily = FredokaDisplayFamily,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.3).sp,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Surface(
                                onClick = onOpenShield,
                                shape = RoundedCornerShape(8.dp),
                                color = SurfaceDark.copy(alpha = 0.90f),
                                border = BorderStroke(
                                    1.4.dp,
                                    if (incognitoMode) VioletBridge else ElectricCyan
                                )
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(if (incognitoMode) VioletBridge else ElectricCyan)
                                    )
                                    Text(
                                        text = if (incognitoMode) "INCOGNITO MESH" else "DECENTRALIZED NET",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 9.sp,
                                        letterSpacing = 0.7.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                onClick = {
                                    showShortcutsSection = !showShortcutsSection
                                    homeUiPrefs.edit().putBoolean("show_home_shortcuts", showShortcutsSection).apply()
                                },
                                shape = RoundedCornerShape(9.dp),
                                color = SurfaceDark,
                                border = BorderStroke(1.3.dp, ComicInkRim),
                                modifier = Modifier
                                    .comicPanelShadow(cornerRadius = 9.dp, offsetX = 1.5.dp, offsetY = 1.5.dp)
                                    .size(width = 28.dp, height = 28.dp)
                                    .testTag("home_shortcuts_visibility_toggle")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (showShortcutsSection) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (showShortcutsSection) "Hide Shortcuts" else "Show Shortcuts",
                                        tint = if (showShortcutsSection) TextSecondary else ElectricCyan,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }

                            BrowserTabSwitcherButton(
                                tabCount = tabCount,
                                onClick = onOpenTabSwitcher,
                                tint = TextPrimary,
                                testTag = "home_tab_switcher_square_button"
                            )

                            ComicIconBadgeButton(
                                onClick = onOpenSettings,
                                containerColor = SurfaceDark,
                                borderColor = ComicInkRim,
                                cornerRadius = 11.dp,
                                sizeDp = 34.dp,
                                modifier = Modifier.testTag("home_header_settings_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Settings,
                                    contentDescription = "Settings & Traffic Audit",
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(17.dp)
                                )
                            }

                            Box(contentAlignment = Alignment.TopEnd) {
                                ComicIconBadgeButton(
                                    onClick = { showMoreMenu = true },
                                    containerColor = SurfaceDark,
                                    borderColor = ComicInkRim,
                                    cornerRadius = 11.dp,
                                    sizeDp = 34.dp,
                                    modifier = Modifier.testTag("home_more_menu_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = "More Options",
                                        tint = TextPrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }

                                ScrollableThreeDotsMenu(
                                    expanded = showMoreMenu,
                                    onDismissRequest = { showMoreMenu = false },
                                    maxMenuHeight = 740.dp,
                                    offset = androidx.compose.ui.unit.DpOffset(x = 0.dp, y = 4.dp),
                                    scrollState = moreMenuScrollState,
                                    border = BorderStroke(1.75.dp, ComicInkRim),
                                    modifier = Modifier.testTag("home_more_menu_popup")
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Kaspa Wallet", color = TextPrimary) },
                                        leadingIcon = { Icon(Icons.Default.AccountBalanceWallet, contentDescription = null, tint = Color(0xFF70C7BA)) },
                                        onClick = {
                                            showMoreMenu = false
                                            onSelectTab(AppTab.KASPA_WALLET)
                                        },
                                        modifier = Modifier.testTag("home_menu_wallet")
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Si Agent", color = TextPrimary) },
                                        leadingIcon = { Icon(Icons.Default.SmartToy, contentDescription = null, tint = Color(0xFF70C7BA)) },
                                        onClick = {
                                            showMoreMenu = false
                                            onSelectTab(AppTab.SI_AGENT)
                                        },
                                        modifier = Modifier.testTag("home_menu_si_agent")
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Bookmarks", color = TextPrimary) },
                                        leadingIcon = { Icon(Icons.Default.Bookmark, contentDescription = null, tint = Color(0xFF70C7BA)) },
                                        onClick = {
                                            showMoreMenu = false
                                            onOpenBookmarks()
                                        },
                                        modifier = Modifier.testTag("home_menu_bookmarks")
                                    )
                                    HorizontalDivider(color = SurfaceCardBorder, modifier = Modifier.padding(vertical = 4.dp))
                                    DropdownMenuItem(
                                        text = { Text("New Tab", color = TextPrimary) },
                                        leadingIcon = { Icon(Icons.Default.Add, contentDescription = null, tint = Color(0xFF70C7BA)) },
                                        onClick = {
                                            showMoreMenu = false
                                            onOpenNewTab()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Find in Page", color = TextPrimary) },
                                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = Color(0xFF70C7BA)) },
                                        onClick = {
                                            showMoreMenu = false
                                            onOpenBrowser()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Dev Console", color = TextPrimary) },
                                        leadingIcon = { Icon(Icons.Default.Code, contentDescription = null, tint = Color(0xFF70C7BA)) },
                                        onClick = {
                                            showMoreMenu = false
                                            onOpenDevConsole()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Desktop site", color = TextPrimary) },
                                        leadingIcon = { Icon(Icons.Default.OpenInBrowser, contentDescription = null, tint = Color(0xFF70C7BA)) },
                                        trailingIcon = {
                                            Checkbox(
                                                checked = desktopModeEnabled,
                                                onCheckedChange = null,
                                                colors = CheckboxDefaults.colors(
                                                    checkedColor = Color(0xFF70C7BA),
                                                    checkmarkColor = Color.Black,
                                                    uncheckedColor = Color(0xFF94A3B8)
                                                )
                                            )
                                        },
                                        onClick = {
                                            showMoreMenu = false
                                            onToggleDesktopMode()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Share Page", color = TextPrimary) },
                                        leadingIcon = { Icon(Icons.Default.Share, contentDescription = null, tint = Color(0xFF70C7BA)) },
                                        onClick = {
                                            showMoreMenu = false
                                            val intent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, "https://kaspa.org")
                                            }
                                            context.startActivity(Intent.createChooser(intent, "Share URL"))
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Add to device", color = TextPrimary) },
                                        leadingIcon = { Icon(Icons.Default.InstallMobile, contentDescription = null, tint = Color(0xFF70C7BA)) },
                                        onClick = {
                                            showMoreMenu = false
                                            onOpenInstallSheet()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (isReaderMode) "Exit Reader Mode" else "Reader Mode", color = TextPrimary) },
                                        leadingIcon = { Icon(if (isReaderMode) Icons.Default.Close else Icons.AutoMirrored.Filled.Article, contentDescription = null, tint = Color(0xFF70C7BA)) },
                                        onClick = {
                                            showMoreMenu = false
                                            onToggleReaderMode()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (isPageTranslated) "Page Translator (Active)" else "Translate Page", color = TextPrimary) },
                                        leadingIcon = { Icon(Icons.Default.Translate, contentDescription = "Translate Page", tint = Color(0xFF70C7BA)) },
                                        onClick = {
                                            showMoreMenu = false
                                            onOpenTranslate()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Customize Background", color = TextPrimary) },
                                        leadingIcon = { Icon(Icons.Default.Palette, contentDescription = null, tint = Color(0xFF70C7BA)) },
                                        onClick = {
                                            showMoreMenu = false
                                            showPhotoThemeDialog = true
                                            onOpenThemeDialog()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (showShortcutsSection) "Hide Shortcuts" else "Show Shortcuts", color = TextPrimary) },
                                        leadingIcon = { Icon(if (showShortcutsSection) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = null, tint = Color(0xFF70C7BA)) },
                                        onClick = {
                                            showMoreMenu = false
                                            showShortcutsSection = !showShortcutsSection
                                            homeUiPrefs.edit().putBoolean("show_home_shortcuts", showShortcutsSection).apply()
                                        },
                                        modifier = Modifier.testTag("home_shortcuts_visibility_toggle")
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Offline Game's", color = TextPrimary) },
                                        leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color(0xFF70C7BA)) },
                                        onClick = {
                                            showMoreMenu = false
                                            onNavigate("kaspa://offline-game")
                                        }
                                    )
                                    HorizontalDivider(color = SurfaceCardBorder, modifier = Modifier.padding(vertical = 4.dp))
                                    DropdownMenuItem(
                                        text = { Text("Network (Mesh Radar)", color = TextPrimary) },
                                        leadingIcon = { Icon(Icons.Default.Hub, contentDescription = null, tint = Color(0xFF70C7BA)) },
                                        onClick = {
                                            showMoreMenu = false
                                            onSelectTab(AppTab.MESH_RADAR)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Passwords & Passkeys", color = TextPrimary) },
                                        leadingIcon = { Icon(Icons.Default.Key, contentDescription = null, tint = Color(0xFF70C7BA)) },
                                        onClick = {
                                            showMoreMenu = false
                                            viewModel.setShowPasswordVaultSheet(true)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Passkey Diagnostics", color = TextPrimary) },
                                        leadingIcon = { Icon(Icons.Default.Fingerprint, contentDescription = null, tint = Color(0xFF70C7BA)) },
                                        onClick = {
                                            showMoreMenu = false
                                            viewModel.setShowWebAuthnRpIdDialog(true)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Settings & Traffic Audit", color = TextPrimary) },
                                        leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null, tint = Color(0xFF70C7BA)) },
                                        onClick = {
                                            showMoreMenu = false
                                            onSelectTab(AppTab.TRAFFIC_AUDIT)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text("Update Zone", color = TextPrimary)
                                                if (hasUpdateAvailable) {
                                                    Surface(
                                                        shape = RoundedCornerShape(4.dp),
                                                        color = Color(0xFF70C7BA).copy(alpha = 0.2f)
                                                    ) {
                                                        Text(
                                                            text = "NEW",
                                                            fontSize = 9.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = Color(0xFF70C7BA),
                                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Default.SystemUpdate,
                                                contentDescription = null,
                                                tint = Color(0xFF70C7BA)
                                            )
                                        },
                                        onClick = {
                                            showMoreMenu = false
                                            onSelectTab(AppTab.TRAFFIC_AUDIT)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Library (History & Bookmarks)", color = TextPrimary) },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.LibraryBooks, contentDescription = null, tint = Color(0xFF70C7BA)) },
                                        onClick = {
                                            showMoreMenu = false
                                            onOpenHistory()
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // TACTILE CEL-SHADED SEARCH OMNIBOX overlapping bottom of hero panel
                val omniboxBorderColor = if (searchQuery.isNotBlank()) ElectricCyan else ComicInkRim
                val omniboxShape = RoundedCornerShape(16.dp)
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(end = 3.dp, bottom = 3.dp)
                        .height(48.dp)
                        .comicPanelShadow(
                            cornerRadius = 16.dp,
                            offsetX = 3.dp,
                            offsetY = 3.dp,
                            shadowColor = ComicInkOutline
                        )
                        .clip(omniboxShape)
                        .background(SurfaceCard)
                        .border(2.dp, omniboxBorderColor, omniboxShape)
                        .testTag("home_search_bar_container")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 13.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(Color.White)
                                .border(1.3.dp, ElectricCyan.copy(alpha = 0.75f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_kaspa_launch_square),
                                contentDescription = "Kaspa Logo",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .size(21.dp)
                                    .clip(CircleShape)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = "Search web, .kas, or URL",
                                    fontFamily = SpaceGroteskFamily,
                                    color = TextSecondary.copy(alpha = 0.85f),
                                    fontSize = 13.5.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                cursorBrush = SolidColor(ElectricCyan),
                                textStyle = TextStyle(
                                    fontFamily = SpaceGroteskFamily,
                                    color = TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium
                                ),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(onGo = {
                                    val trimmed = searchQuery.trim()
                                    if (trimmed.isNotBlank()) {
                                        keyboardController?.hide()
                                        onNavigate(trimmed)
                                    }
                                }),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("home_search_omnibox_input")
                            )
                        }

                        if (searchQuery.isNotBlank()) {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Clear search",
                                    tint = TextMuted,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            Surface(
                                onClick = {
                                    val trimmed = searchQuery.trim()
                                    if (trimmed.isNotBlank()) {
                                        keyboardController?.hide()
                                        onNavigate(trimmed)
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = ElectricCyan,
                                border = BorderStroke(1.5.dp, ComicInkOutline),
                                modifier = Modifier.size(32.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = "Go",
                                        tint = ComicInkOutline,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .width(1.5.dp)
                                    .height(20.dp)
                                    .background(SurfaceCardBorder)
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            IconButton(
                                onClick = onOpenBrowser,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = "Open full address bar",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                            IconButton(
                                onClick = onOpenNewTab,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "New Tab",
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            // UNIFIED SCROLLABLE HOME FEED: Full-height layout with tight spacing
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(top = 2.dp, bottom = 12.dp)
                    .testTag("home_scroll_feed")
            ) {
                AnimatedVisibility(
                    visible = showShortcutsSection,
                    enter = fadeIn(tween(200)) + expandVertically(tween(220)),
                    exit = fadeOut(tween(180)) + shrinkVertically(tween(200))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        ComicPanelCard(
                            containerColor = SurfaceCard.copy(alpha = 0.94f),
                            borderColor = ComicInkRim,
                            cornerRadius = 16.dp,
                            shadowOffset = 3.dp,
                            modifier = Modifier
                                .padding(horizontal = 14.dp)
                                .widthIn(max = 520.dp)
                                .fillMaxWidth()
                                .testTag("home_speed_dial_dock")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SpeedDialCircleItem(
                                    label = "Kaspa.org",
                                    iconColor = ElectricCyan,
                                    onClick = { onNavigate("https://kaspa.org") }
                                ) {
                                    KaspaLogoIcon(iconSize = 24.dp)
                                }

                                SpeedDialCircleItem(
                                    label = "Braid",
                                    iconColor = Color(0xFFFBBF24),
                                    onClick = { onNavigate("https://app.braidswap.com") }
                                ) {
                                    BraidSwapLogoIcon(iconSize = 20.dp)
                                }

                                SpeedDialCircleItem(
                                    label = "Kaspa.com",
                                    iconColor = ElectricCyan,
                                    onClick = { onNavigate("https://kaspa.com") }
                                ) {
                                    KaspaComLogoIcon(iconSize = 24.dp)
                                }

                                SpeedDialCircleItem(
                                    label = "Kaspa.stream",
                                    iconColor = Color(0xFF8B5CF6),
                                    onClick = { onNavigate("https://kaspa.stream") }
                                ) {
                                    KaspaStreamLogoIcon(iconSize = 24.dp)
                                }

                                SpeedDialCircleItem(
                                    label = "igralabs.com",
                                    iconColor = ElectricCyan,
                                    onClick = { onNavigate("https://igralabs.com") }
                                ) {
                                    IgraLabsLogoIcon(iconSize = 24.dp)
                                }

                                SpeedDialCircleItem(
                                    label = "Kaskad.live",
                                    iconColor = ElectricCyan,
                                    onClick = { onNavigate("https://kaskad.live") }
                                ) {
                                    KaskadLogoIcon(iconSize = 24.dp)
                                }

                                SpeedDialCircleItem(
                                    label = "KaChat",
                                    iconColor = ElectricCyan,
                                    onClick = { onNavigate("https://kachat.app/home/") }
                                ) {
                                    KaChatLogoIcon(iconSize = 24.dp)
                                }

                                SpeedDialCircleItem(
                                    label = "Kasplay",
                                    iconColor = Color(0xFF35B1B1),
                                    onClick = { onNavigate("https://kasplay.fun/") }
                                ) {
                                    KasplayLogoIcon(iconSize = 24.dp)
                                }

                                SpeedDialCircleItem(
                                    label = "Dotk",
                                    iconColor = ElectricCyan,
                                    onClick = { onNavigate("https://dotk.name/") }
                                ) {
                                    DotkLogoIcon(iconSize = 24.dp)
                                }

                                SpeedDialCircleItem(
                                    label = "Kasmap",
                                    iconColor = ElectricCyan,
                                    onClick = { onNavigate("https://kasmap.org") }
                                ) {
                                    KasmapLogoIcon(iconSize = 24.dp)
                                }

                                SpeedDialCircleItem(
                                    label = "KaspaRocket",
                                    iconColor = Color(0xFF3CD9B8),
                                    onClick = { onNavigate("https://kasparocket.fun") }
                                ) {
                                    KaspaRocketLogoIcon(iconSize = 20.dp)
                                }

                                customShortcuts.forEach { shortcut ->
                                    SpeedDialCircleItem(
                                        label = shortcut.name,
                                        iconColor = ElectricCyan,
                                        onClick = { onNavigate(shortcut.url) },
                                        onLongClick = { shortcutToDelete = shortcut }
                                    ) {
                                        CustomShortcutLogo(
                                            url = shortcut.url,
                                            name = shortcut.name,
                                            iconSize = 22.dp
                                        )
                                    }
                                }

                                SpeedDialCircleItem(
                                    label = "Add new",
                                    iconColor = ElectricCyan,
                                    onClick = {
                                        addShortcutName = ""
                                        addShortcutUrl = "https://"
                                        showAddDialog = true
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = "Add new shortcut",
                                        tint = ElectricCyan,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(5.dp))

                KaspaNewsSection(
                    viewModel = viewModel,
                    onNavigate = onNavigate
                )
            }
        }
    }

    // Add Shortcut Dialog
    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = {
                showAddDialog = false
                addShortcutName = ""
                addShortcutUrl = "https://"
            },
            containerColor = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .comicPanelShadow(cornerRadius = 11.dp, offsetX = 2.dp, offsetY = 2.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(ElectricCyan.copy(alpha = 0.18f))
                            .border(1.6.dp, ElectricCyan, RoundedCornerShape(11.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "Add Shortcut",
                        fontFamily = FredokaDisplayFamily,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "Enter a name and URL for your custom website shortcut.",
                        fontSize = 13.sp,
                        color = TextSecondary
                    )

                    OutlinedTextField(
                        value = addShortcutName,
                        onValueChange = { addShortcutName = it },
                        label = { Text("Name") },
                        placeholder = { Text("e.g., Kaspa BlockDAG") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("custom_shortcut_name_input"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ElectricCyan,
                            unfocusedBorderColor = ComicInkRim,
                            focusedContainerColor = SurfaceDark,
                            unfocusedContainerColor = SurfaceDark,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedLabelColor = ElectricCyan,
                            unfocusedLabelColor = TextSecondary
                        ),
                        shape = RoundedCornerShape(12.dp)
                    )

                    OutlinedTextField(
                        value = addShortcutUrl,
                        onValueChange = { addShortcutUrl = it },
                        label = { Text("URL") },
                        placeholder = { Text("https://...") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Done
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("custom_shortcut_url_input"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ElectricCyan,
                            unfocusedBorderColor = ComicInkRim,
                            focusedContainerColor = SurfaceDark,
                            unfocusedContainerColor = SurfaceDark,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedLabelColor = ElectricCyan,
                            unfocusedLabelColor = TextSecondary
                        ),
                        shape = RoundedCornerShape(12.dp)
                    )

                    val trimmedPreviewUrl = addShortcutUrl.trim()
                    if (trimmedPreviewUrl.length > 8 && trimmedPreviewUrl != "https://") {
                        Surface(
                            color = SurfaceDark,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.5.dp, ComicInkRim),
                            modifier = Modifier
                                .fillMaxWidth()
                                .comicPanelShadow(cornerRadius = 12.dp, offsetX = 2.dp, offsetY = 2.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CustomShortcutLogo(
                                    url = trimmedPreviewUrl,
                                    name = addShortcutName.ifBlank { "Site" },
                                    iconSize = 30.dp
                                )
                                Text(
                                    text = if (addShortcutName.isNotBlank()) addShortcutName else trimmedPreviewUrl,
                                    fontFamily = SpaceGroteskFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                val trimmedUrl = addShortcutUrl.trim()
                val isValid = trimmedUrl.length > 8 && trimmedUrl != "https://"
                ComicPressButton(
                    onClick = {
                        val formattedUrl = if (!trimmedUrl.startsWith("http://") && !trimmedUrl.startsWith("https://")) {
                            "https://$trimmedUrl"
                        } else {
                            trimmedUrl
                        }
                        val formattedName = addShortcutName.trim().ifEmpty {
                            try {
                                val host = android.net.Uri.parse(formattedUrl).host ?: ""
                                host.removePrefix("www.").substringBefore(".").replaceFirstChar { it.uppercase() }
                            } catch (e: Exception) {
                                "Shortcut"
                            }.ifEmpty { "Shortcut" }
                        }
                        val newShortcut = CustomShortcut(
                            name = formattedName,
                            url = formattedUrl
                        )
                        val updated = customShortcuts + newShortcut
                        customShortcuts = updated
                        CustomShortcutManager.saveShortcuts(context, updated)
                        showAddDialog = false
                        addShortcutName = ""
                        addShortcutUrl = "https://"
                    },
                    enabled = isValid,
                    containerColor = ElectricCyan,
                    contentColor = ComicInkOutline,
                    cornerRadius = 10.dp,
                    shadowOffset = 2.5.dp,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("confirm_add_shortcut_button")
                ) {
                    Text("Add Shortcut", fontFamily = SpaceGroteskFamily, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showAddDialog = false
                        addShortcutName = ""
                        addShortcutUrl = "https://"
                    }
                ) {
                    Text("Cancel", fontFamily = SpaceGroteskFamily, fontWeight = FontWeight.SemiBold, color = TextSecondary)
                }
            }
        )
    }

    // Delete Shortcut Confirmation Dialog
    shortcutToDelete?.let { shortcut ->
        AlertDialog(
            onDismissRequest = { shortcutToDelete = null },
            containerColor = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            title = {
                Text(
                    text = "Remove Shortcut",
                    fontFamily = FredokaDisplayFamily,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            },
            text = {
                Text(
                    text = "Do you want to remove '${shortcut.name}' from your shortcuts?",
                    fontSize = 14.sp,
                    color = TextSecondary
                )
            },
            confirmButton = {
                ComicPressButton(
                    onClick = {
                        val updated = customShortcuts.filterNot { it.id == shortcut.id }
                        customShortcuts = updated
                        CustomShortcutManager.saveShortcuts(context, updated)
                        shortcutToDelete = null
                    },
                    containerColor = RedTamper,
                    contentColor = Color.White,
                    cornerRadius = 10.dp,
                    shadowOffset = 2.5.dp,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text("Remove", fontFamily = SpaceGroteskFamily, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { shortcutToDelete = null }) {
                    Text("Cancel", fontFamily = SpaceGroteskFamily, fontWeight = FontWeight.SemiBold, color = TextSecondary)
                }
            }
        )
    }

    if (showPhotoThemeDialog) {
        PhotoThemeSelectorDialog(
            currentTheme = currentPhotoTheme,
            isAutoRotate = isAutoRotate,
            onSelectTheme = { theme ->
                currentPhotoTheme = theme
                photoThemePrefs.saveTheme(theme)
            },
            onToggleAutoRotate = { enabled ->
                isAutoRotate = enabled
                photoThemePrefs.setAutoRotateEnabled(enabled)
            },
            onDismissRequest = { showPhotoThemeDialog = false }
        )
    }
}

@Composable
fun BrowserTabSwitcherButton(
    tabCount: Int,
    onClick: () -> Unit,
    tint: Color = TextPrimary,
    modifier: Modifier = Modifier,
    testTag: String = "tab_switcher_square_button"
) {
    val haptic = LocalHapticFeedback.current
    ComicIconBadgeButton(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onClick()
        },
        containerColor = SurfaceDark,
        borderColor = ComicInkRim,
        cornerRadius = 11.dp,
        sizeDp = 34.dp,
        modifier = modifier.testTag(testTag)
    ) {
        Box(
            modifier = Modifier
                .size(19.dp)
                .border(1.75.dp, tint, RoundedCornerShape(5.dp)),
            contentAlignment = Alignment.Center
        ) {
            val effectiveTabCount = tabCount.coerceAtLeast(1)
            val countText = if (effectiveTabCount > 99) "99+" else effectiveTabCount.toString()
            val textSize = when {
                countText.length >= 3 -> 7.sp
                countText.length == 2 -> 8.5.sp
                else -> 10.sp
            }
            Text(
                text = countText,
                fontFamily = JetBrainsMonoFamily,
                fontSize = textSize,
                fontWeight = FontWeight.Bold,
                color = tint,
                textAlign = TextAlign.Center,
                style = TextStyle(
                    platformStyle = PlatformTextStyle(
                        includeFontPadding = false
                    ),
                    lineHeight = textSize,
                    lineHeightStyle = LineHeightStyle(
                        alignment = LineHeightStyle.Alignment.Center,
                        trim = LineHeightStyle.Trim.Both
                    )
                ),
                modifier = Modifier.wrapContentSize(Alignment.Center)
            )
        }
    }
}
