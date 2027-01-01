package com.example.ui

import com.example.data.*
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.net.http.SslError
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.ui.graphics.toArgb
import kotlin.coroutines.resume
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.Canvas
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Shortcut
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.AddToHomeScreen
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import com.example.data.AccountEntity
import com.example.network.CryptoUtils

import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.paint
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp


import coil.compose.AsyncImage

import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.material.icons.filled.Article
import com.example.data.BookmarkEntity
import com.example.data.ContentEntity
import com.example.model.NetworkProtocol
import com.example.model.ResolvedResource
import com.example.model.VerificationStatus
import com.example.R
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material3.minimumInteractiveComponentSize
import com.example.ui.components.ComicIconBadgeButton
import com.example.ui.components.ComicPanelCard
import com.example.ui.components.ComicPressButton
import com.example.ui.components.ComicStickerBadge
import com.example.ui.components.comicPanelShadow
import com.example.ui.theme.AmberCentral
import com.example.ui.theme.ComicInkOutline
import com.example.ui.theme.ComicInkRim
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldMesh
import com.example.ui.theme.FredokaDisplayFamily
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.PlusJakartaSansFamily
import com.example.ui.theme.RedTamper
import com.example.ui.theme.SpaceGroteskFamily
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceCardBorder
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.network.KaspaPrivacyEngine
import com.example.network.KaspaPrivacyRelayEngine
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.KaspaTea
import com.example.ui.theme.VioletBridge
import com.example.viewmodel.DecentralViewModel
import com.example.viewmodel.KaspaAddressValidationResult
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

// Desktop viewport scripts are browser presentation state, not privacy-engine behavior.
private val browserDesktopViewportScriptHandlers =
    java.util.Collections.synchronizedMap(
        java.util.WeakHashMap<android.webkit.WebView, androidx.webkit.ScriptHandler>()
    )

private fun installBrowserDesktopViewportAtDocumentStart(
    webView: android.webkit.WebView,
    isDesktop: Boolean
) {
    try {
        browserDesktopViewportScriptHandlers.remove(webView)?.remove()
        if (!androidx.webkit.WebViewFeature.isFeatureSupported(
                androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT
            )
        ) return
        val handler = androidx.webkit.WebViewCompat.addDocumentStartJavaScript(
            webView,
            getBrowserDesktopViewportScript(isDesktop),
            setOf("*")
        )
        browserDesktopViewportScriptHandlers[webView] = handler
    } catch (_: Throwable) {
        // onPageFinished applies the same viewport script as a compatibility fallback.
    }
}

data class BrowserTab(
    val id: String = java.util.UUID.randomUUID().toString(),
    val url: String = "",
    val title: String = "New Tab",
    val resource: ResolvedResource? = null
)

internal val DIRECT_DOWNLOAD_EXTENSIONS = setOf(
    // Video
    "mp4", "m4v", "mkv", "webm", "avi", "mov", "wmv", "3gp", "3gpp", "flv", "ogv",
    // Audio
    "mp3", "wav", "ogg", "oga", "flac", "m4a", "aac", "opus", "wma",
    // Documents & eBooks
    "pdf", "epub", "mobi", "azw", "azw3", "djvu", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
    // Archives & Compressed
    "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "iso", "torrent", "cab", "dmg", "pkg", "deb", "rpm",
    // Android Executables / Packages / Installers
    "apk", "xapk", "apks", "aab", "exe", "msi", "bin", "jar"
)

internal fun isDownloadableExtension(ext: String): Boolean =
    DIRECT_DOWNLOAD_EXTENSIONS.contains(ext.lowercase())

internal fun isDirectDownloadableUrl(rawUrl: String): Boolean {
    val clean = rawUrl.trim()
    val uri = runCatching { android.net.Uri.parse(clean) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase() ?: return false
    if (scheme != "http" && scheme != "https") return false

    val path = uri.path?.lowercase() ?: ""
    val pathExt = path.substringAfterLast('.', "")
    if (pathExt.isNotEmpty() && isDownloadableExtension(pathExt)) {
        return true
    }

    val query = uri.query?.lowercase() ?: ""
    if (query.contains("response-content-disposition=attachment") ||
        (query.contains("export=download") && (query.contains("id=") || query.contains("file=")))
    ) {
        return true
    }

    return false
}

internal fun executeImageDownload(
    context: android.content.Context,
    targetImgUrl: String,
    viewModel: DecentralViewModel,
    webViewInstance: WebView?
) {
    try {
        val downloadId = System.currentTimeMillis()
        val cleanFileName: String

        if (targetImgUrl.startsWith("data:", ignoreCase = true)) {
            val ext = when {
                targetImgUrl.startsWith("data:image/png", ignoreCase = true) -> "png"
                targetImgUrl.startsWith("data:image/jpeg", ignoreCase = true) || targetImgUrl.startsWith("data:image/jpg", ignoreCase = true) -> "jpg"
                targetImgUrl.startsWith("data:image/webp", ignoreCase = true) -> "webp"
                targetImgUrl.startsWith("data:image/svg", ignoreCase = true) -> "svg"
                targetImgUrl.startsWith("data:image/gif", ignoreCase = true) -> "gif"
                else -> "png"
            }
            cleanFileName = "image_${System.currentTimeMillis()}.$ext"
            viewModel.addDownload(downloadId, cleanFileName, targetImgUrl)
            viewModel.saveBase64ImageDownload(context, downloadId, targetImgUrl, cleanFileName)
            viewModel.setStatusMessage("Downloading image: $cleanFileName")
            android.widget.Toast.makeText(context, "Downloading $cleanFileName", android.widget.Toast.LENGTH_SHORT).show()
            return
        }

        // Standard HTTP / HTTPS URL
        val rawFilename = android.webkit.URLUtil.guessFileName(targetImgUrl, null, "image/*")
        if (rawFilename.isBlank() || rawFilename == "downloadfile" || !rawFilename.contains(".")) {
            val urlClean = targetImgUrl.substringBefore("?").substringBefore("#")
            val lastSegment = urlClean.substringAfterLast("/").trim()
            val guessedExt = when {
                lastSegment.endsWith(".png", true) -> "png"
                lastSegment.endsWith(".jpg", true) || lastSegment.endsWith(".jpeg", true) -> "jpg"
                lastSegment.endsWith(".webp", true) -> "webp"
                lastSegment.endsWith(".svg", true) -> "svg"
                lastSegment.endsWith(".gif", true) -> "gif"
                targetImgUrl.contains("format=webp", true) -> "webp"
                targetImgUrl.contains("format=png", true) -> "png"
                targetImgUrl.contains("format=jpg", true) || targetImgUrl.contains("format=jpeg", true) -> "jpg"
                else -> "jpg"
            }
            cleanFileName = if (lastSegment.isNotBlank() && lastSegment.length < 40 && !lastSegment.contains(".")) {
                "${lastSegment}_${System.currentTimeMillis()}.$guessedExt"
            } else {
                "image_${System.currentTimeMillis()}.$guessedExt"
            }
        } else {
            cleanFileName = rawFilename
        }

        val sanitizedFileName = cleanFileName.replace(Regex("[\\\\/:*?\"<>|]"), "_")

        val cookies = try {
            android.webkit.CookieManager.getInstance().getCookie(targetImgUrl)
        } catch (_: Exception) {
            null
        }
        val userAgent = webViewInstance?.settings?.userAgentString
        val referer = webViewInstance?.url ?: targetImgUrl

        viewModel.addDownload(downloadId, sanitizedFileName, targetImgUrl)
        viewModel.startDownload(context, downloadId, targetImgUrl, sanitizedFileName, cookies, userAgent, referer)
        viewModel.setStatusMessage("Downloading image: $sanitizedFileName")
        android.widget.Toast.makeText(context, "Downloading $sanitizedFileName", android.widget.Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
        viewModel.setStatusMessage("Image download failed: ${e.message}")
        android.widget.Toast.makeText(context, "Image download failed: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun HubActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String? = null,
    iconTint: Color = TextPrimary,
    titleColor: Color = TextPrimary,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(18.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = titleColor
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = TextMuted
                )
            }
        }
    }
}

/**
 * Compatibility container for the browser's preserved WebView.
 *
 * Pull-to-refresh is intentionally disabled: the page (including nested CSS
 * scroll areas such as token lists and dropdowns) must receive every touch gesture.
 */
class BrowserSwipeRefreshLayout @JvmOverloads constructor(
    context: android.content.Context,
    attrs: android.util.AttributeSet? = null
) : androidx.swiperefreshlayout.widget.SwipeRefreshLayout(context, attrs) {

    var targetWebView: android.webkit.WebView? = null
    var isGestureAllowed: Boolean = false
        set(value) {
            field = false
            isEnabled = false
        }

    override fun onInterceptTouchEvent(ev: android.view.MotionEvent): Boolean = false

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: android.view.MotionEvent): Boolean = false

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@SuppressLint("SetJavaScriptEnabled", "WrongConstant", "NewApi")
@Composable
fun BrowserGatewayScreen(viewModel: DecentralViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val defaultDeviceUa = remember {
        try {
            android.webkit.WebSettings.getDefaultUserAgent(context)
        } catch (_: Throwable) {
            null
        }
    }
    val tabs by viewModel.browserTabs.collectAsState()
    val activeTabId by viewModel.activeTabId.collectAsState()
    val backgroundPlaybackEnabled by viewModel.backgroundPlaybackEnabled.collectAsState()
    var showTabSwitcher by remember { mutableStateOf(false) }
    var showBrowserMenu by remember { mutableStateOf(false) }
    var showProviderDiagnostics by remember { mutableStateOf(false) }
    var providerDiagnosticsText by remember { mutableStateOf("Not run yet. Tap Refresh to inspect this page.") }
    var consoleLogs by remember { mutableStateOf(listOf<String>()) }
    var consoleFilter by remember { mutableStateOf("All") }
    var evalInput by remember { mutableStateOf("") }
    var evalResult by remember { mutableStateOf("") }
    var pageInfoText by remember { mutableStateOf("") }
    var networkInfoText by remember { mutableStateOf("Tap Refresh to inspect resources loaded by the current document.") }
    var domSnapshotText by remember { mutableStateOf("Tap Refresh to inspect the current DOM.") }
    var selectedDevTab by remember { mutableIntStateOf(0) }

    val themePrefs = remember { context.getSharedPreferences("kaspa_browser_theme", android.content.Context.MODE_PRIVATE) }
    val proxyPrefs = remember { context.getSharedPreferences("kaspa_proxy_prefs", android.content.Context.MODE_PRIVATE) }
    val progressTracker = remember { com.example.util.ToolbarProgressTracker() }
    val lastUiConfigByWebView = remember { java.util.WeakHashMap<WebView, String>() }
    var browserTheme by remember { mutableStateOf(themePrefs.getString("selected_theme", "classic_dark") ?: "classic_dark") }
    var customBgColorHex by remember { mutableStateOf(themePrefs.getString("custom_bg_hex", "#12141C") ?: "#12141C") }
    var showThemeDialog by remember { mutableStateOf(false) }

    var isReaderMode by remember { mutableStateOf(false) }
    var originalPageUrl by remember { mutableStateOf("") }
    var isExtractingOrLoadingReaderMode by remember { mutableStateOf(false) }
    var readerTitle by remember { mutableStateOf("") }
    var readerContent by remember { mutableStateOf("") }
    var readerLeadImage by remember { mutableStateOf("") }
    var readerFontSize by remember { mutableIntStateOf(themePrefs.getInt("reader_font_size", 18)) }

    fun saveBrowserTheme(theme: String, hex: String = customBgColorHex) {
        browserTheme = theme
        customBgColorHex = hex
        themePrefs.edit().putString("selected_theme", theme).putString("custom_bg_hex", hex).apply()
    }

    var longPressedLinkUrl by remember { mutableStateOf<String?>(null) }
    var longPressedImageUrl by remember { mutableStateOf<String?>(null) }
    var longPressedImageTitle by remember { mutableStateOf<String?>(null) }
    var isLongPressedImage by remember { mutableStateOf(false) }
    var showLinkContextMenu by remember { mutableStateOf(false) }
    val linkContextMenuSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val bookmarks by viewModel.bookmarks.collectAsState()
    val searchEngine by viewModel.searchEngine.collectAsState()
    val updateStatus by viewModel.updateStatus.collectAsState()

    val currentPhotoTheme by viewModel.currentPhotoTheme.collectAsState()
    val isAutoRotatePhotoTheme by viewModel.isAutoRotatePhotoTheme.collectAsState()
    var showPhotoThemeDialog by remember { mutableStateOf(false) }

    val hasWalletPassword by viewModel.hasWalletPassword.collectAsState()
    val biometricsEnabled by viewModel.biometricsEnabled.collectAsState()

    var showFindInPage by remember { mutableStateOf(false) }
    var findInPageQuery by remember { mutableStateOf("") }

    var showTranslateBar by remember { mutableStateOf(false) }
    var selectedTargetLanguage by remember { mutableStateOf("en") }
    var isPageTranslated by remember { mutableStateOf(false) }
    var isTranslating by remember { mutableStateOf(false) }
    var preGatewayOriginalUrl by remember { mutableStateOf<String?>(null) }
    var activeTranslationJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val translatorScope = rememberCoroutineScope()

    var jsAlertMessage by remember { mutableStateOf<String?>(null) }
    var jsAlertResult by remember { mutableStateOf<android.webkit.JsResult?>(null) }

    var jsConfirmMessage by remember { mutableStateOf<String?>(null) }
    var jsConfirmResult by remember { mutableStateOf<android.webkit.JsResult?>(null) }

    var jsPromptMessage by remember { mutableStateOf<String?>(null) }
    var jsPromptDefaultValue by remember { mutableStateOf("") }
    var jsPromptResult by remember { mutableStateOf<android.webkit.JsPromptResult?>(null) }
    var jsPromptInputText by remember { mutableStateOf("") }

    var pendingGeoOrigin by remember { mutableStateOf<String?>(null) }
    var pendingGeoCallback by remember { mutableStateOf<android.webkit.GeolocationPermissions.Callback?>(null) }
    var customVideoView by remember { mutableStateOf<android.view.View?>(null) }
    var customVideoCallback by remember { mutableStateOf<android.webkit.WebChromeClient.CustomViewCallback?>(null) }
    var isInputFocused by remember { mutableStateOf(false) }
    var webViewInstance by remember { mutableStateOf<WebView?>(null) }

    fun exitFullscreenVideo(invokeCallback: Boolean) {
        com.example.util.FullscreenVideoController.runOnMainThread {
            val cb = customVideoCallback
            val oldView = customVideoView
            customVideoView = null
            customVideoCallback = null
            com.example.util.FullscreenVideoController.detachCustomView(oldView)
            com.example.util.FullscreenVideoController.setImmersiveFullscreen(context, fullscreenLandscape = false)
            if (invokeCallback && cb != null) {
                try {
                    cb.onCustomViewHidden()
                } catch (_: Throwable) {}
            }
        }
    }

    fun refreshProviderDiagnostics() {
        val supportsMessageListener = androidx.webkit.WebViewFeature.isFeatureSupported(
            androidx.webkit.WebViewFeature.WEB_MESSAGE_LISTENER
        )
        val supportsDocumentStartScript = androidx.webkit.WebViewFeature.isFeatureSupported(
            androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT
        )
        val featureSummary = "WEB_MESSAGE_LISTENER: ${if (supportsMessageListener) "SUPPORTED" else "UNSUPPORTED"}\n" +
            "DOCUMENT_START_SCRIPT: ${if (supportsDocumentStartScript) "SUPPORTED" else "UNSUPPORTED"}"
        val currentWebView = webViewInstance
        if (currentWebView == null) {
            providerDiagnosticsText = "$featureSummary\nNo active browser WebView is available."
            return
        }
        providerDiagnosticsText = "$featureSummary\nChecking current page..."
        val diagnosticScript = """
            JSON.stringify({
                page: location.href,
                readyState: document.readyState,
                providerInstallMarker: window.__kaspaBrowserProviderInstalled === true,
                bridgeChannel: typeof window.kaspaDappBridge,
                kaspabrowser: typeof window.kaspabrowser,
                kaspabrowserFlag: window.kaspabrowser?.isKaspabrowser === true,
                requestFunction: typeof window.kaspabrowser?.request,
                kaspire: typeof window.kaspire,
                kaspireFlag: window.kaspire?.isKaspire === true,
                kaspaAlias: typeof window.kaspa,
                kaspaBrowserAlias: typeof window.kaspaBrowser,
                providerDescriptor: Object.getOwnPropertyDescriptor(window, 'kaspabrowser')?.configurable ?? null
            })
        """.trimIndent()
        try {
            currentWebView.evaluateJavascript(diagnosticScript) { rawResult ->
                val pageResult = runCatching {
                    org.json.JSONTokener(rawResult).nextValue() as? String
                }.getOrNull() ?: rawResult
                providerDiagnosticsText = "$featureSummary\n\n$pageResult"
            }
        } catch (error: Throwable) {
            providerDiagnosticsText = "$featureSummary\n\nJavaScript inspection failed: ${error.message ?: error.javaClass.simpleName}"
        }
    }
    fun injectConsoleCapture() {
        val wv = webViewInstance ?: return
        val script = """
            (function() {
                if (window.__kaspaConsoleCaptured) return;
                window.__kaspaConsoleCaptured = true;
                window.__kaspaConsoleLogs = window.__kaspaConsoleLogs || [];
                ['log', 'info', 'warn', 'error', 'debug'].forEach(function(level) {
                    var original = console[level];
                    if (typeof original !== 'function') return;
                    console[level] = function() {
                        try {
                            var args = Array.prototype.slice.call(arguments).map(function(value) {
                                try { return value !== null && typeof value === 'object' ? JSON.stringify(value) : String(value); }
                                catch (_) { return String(value); }
                            });
                            window.__kaspaConsoleLogs.push({level: level, text: args.join(' '), timestamp: Date.now()});
                            if (window.__kaspaConsoleLogs.length > 400) window.__kaspaConsoleLogs.shift();
                        } catch (_) {}
                        return original.apply(this, arguments);
                    };
                });
            })();
        """.trimIndent()
        try { wv.evaluateJavascript(script, null) } catch (_: Throwable) {}
    }

    fun pullConsoleLogs() {
        val wv = webViewInstance ?: run {
            consoleLogs = listOf("(no active WebView)")
            return
        }
        val script = """(function() { return JSON.stringify((window.__kaspaConsoleLogs || []).slice(-200)); })()"""
        try {
            wv.evaluateJavascript(script) { raw ->
                val parsed = runCatching {
                    val json = org.json.JSONTokener(raw).nextValue() as? String ?: raw
                    val array = org.json.JSONArray(json)
                    (0 until array.length()).map { index ->
                        val item = array.getJSONObject(index)
                        "[${item.optString("level", "log").uppercase()}] ${item.optString("text", "")}"
                    }
                }.getOrElse { listOf("Failed to read console: $raw") }
                consoleLogs = if (parsed.isEmpty()) listOf("(console is empty)") else parsed
            }
        } catch (error: Throwable) {
            consoleLogs = listOf("Console pull failed: ${error.message ?: error.javaClass.simpleName}")
        }
    }

    fun evaluateInPage(expression: String) {
        val wv = webViewInstance ?: run { evalResult = "No active WebView"; return }
        val trimmed = expression.trim()
        if (trimmed.isEmpty()) return
        val quotedExpression = org.json.JSONObject.quote(trimmed)
        val script = """
            (function() {
                try {
                    var result = (0, eval)($quotedExpression);
                    if (result === undefined) return "undefined";
                    if (result === null) return "null";
                    if (typeof result === "object") {
                        try { return JSON.stringify(result, null, 2); } catch (_) { return String(result); }
                    }
                    return String(result);
                } catch (error) {
                    return "Error: " + (error && error.message ? error.message : String(error));
                }
            })()
        """.trimIndent()
        try {
            wv.evaluateJavascript(script) { raw ->
                evalResult = runCatching { org.json.JSONTokener(raw).nextValue() as? String ?: raw }
                    .getOrNull() ?: raw ?: "(null)"
            }
        } catch (error: Throwable) {
            evalResult = "Evaluation failed: ${error.message ?: error.javaClass.simpleName}"
        }
    }

    fun refreshNetworkResources() {
        val wv = webViewInstance ?: run { networkInfoText = "No active WebView"; return }
        val script = """
            JSON.stringify(performance.getEntriesByType('resource').slice(-250).map(function(e) {
                return {
                    name: e.name,
                    type: e.initiatorType || 'other',
                    durationMs: Math.round(e.duration),
                    transferBytes: e.transferSize || 0,
                    encodedBytes: e.encodedBodySize || 0,
                    decodedBytes: e.decodedBodySize || 0
                };
            }))
        """.trimIndent()
        try {
            wv.evaluateJavascript(script) { raw ->
                networkInfoText = runCatching {
                    val json = org.json.JSONTokener(raw).nextValue() as? String ?: raw
                    val items = org.json.JSONArray(json)
                    if (items.length() == 0) "No resource timing entries are available for this document." else buildString {
                        appendLine("Resources: ${items.length()} (latest 250)")
                        appendLine("Note: Resource Timing is not a complete HTTP inspector; cross-origin sizes may be zero.")
                        appendLine()
                        for (i in 0 until items.length()) {
                            val item = items.getJSONObject(i)
                            appendLine("[${item.optString("type")}] ${item.optString("name")}")
                            appendLine("  ${item.optLong("durationMs")} ms | transfer ${item.optLong("transferBytes")} B | encoded ${item.optLong("encodedBytes")} B | decoded ${item.optLong("decodedBytes")} B")
                        }
                    }
                }.getOrElse { "Could not read resource timing: ${it.message ?: it.javaClass.simpleName}" }
            }
        } catch (error: Throwable) {
            networkInfoText = "Network inspection failed: ${error.message ?: error.javaClass.simpleName}"
        }
    }

    fun refreshDomSnapshot() {
        val wv = webViewInstance ?: run { domSnapshotText = "No active WebView"; return }
        val script = """
            (function() {
                var nodes = Array.prototype.slice.call(document.querySelectorAll('html, body, body *')).slice(0, 300);
                return JSON.stringify(nodes.map(function(n) {
                    return {
                        tag: n.tagName ? n.tagName.toLowerCase() : '',
                        id: n.id || '',
                        classes: typeof n.className === 'string' ? n.className : '',
                        text: (n.children.length ? '' : (n.textContent || '').trim().slice(0, 160)),
                        children: n.children.length
                    };
                }));
            })()
        """.trimIndent()
        try {
            wv.evaluateJavascript(script) { raw ->
                domSnapshotText = runCatching {
                    val json = org.json.JSONTokener(raw).nextValue() as? String ?: raw
                    val nodes = org.json.JSONArray(json)
                    buildString {
                        appendLine("DOM snapshot (first ${nodes.length()} nodes; max 300)")
                        appendLine()
                        for (i in 0 until nodes.length()) {
                            val node = nodes.getJSONObject(i)
                            append(node.optString("tag"))
                            node.optString("id").takeIf { it.isNotBlank() }?.let { append("#").append(it) }
                            node.optString("classes").split(" ").filter { it.isNotBlank() }.take(3).forEach { append(".").append(it) }
                            append("  children=").append(node.optInt("children"))
                            node.optString("text").takeIf { it.isNotBlank() }?.let { append("  ").append(it) }
                            appendLine()
                        }
                    }
                }.getOrElse { "Could not read DOM: ${it.message ?: it.javaClass.simpleName}" }
            }
        } catch (error: Throwable) {
            domSnapshotText = "DOM inspection failed: ${error.message ?: error.javaClass.simpleName}"
        }
    }

    fun refreshPageInfo() {
        val wv = webViewInstance ?: run { pageInfoText = "No active WebView"; return }
        val script = """
            JSON.stringify({
                url: location.href, title: document.title, readyState: document.readyState,
                userAgent: navigator.userAgent, viewport: window.innerWidth + 'x' + window.innerHeight,
                scroll: window.scrollX + ',' + window.scrollY,
                elements: document.getElementsByTagName('*').length,
                scripts: document.scripts.length, links: document.links.length
            })
        """.trimIndent()
        try {
            wv.evaluateJavascript(script) { raw ->
                pageInfoText = runCatching {
                    val json = org.json.JSONTokener(raw).nextValue() as? String ?: raw
                    val info = org.json.JSONObject(json)
                    buildString {
                        appendLine("URL: ${info.optString("url")}")
                        appendLine("Title: ${info.optString("title")}")
                        appendLine("Ready: ${info.optString("readyState")}")
                        appendLine("Viewport: ${info.optString("viewport")}")
                        appendLine("Scroll: ${info.optString("scroll")}")
                        appendLine("Elements: ${info.optInt("elements")}")
                        appendLine("Scripts: ${info.optInt("scripts")}")
                        appendLine("Links: ${info.optInt("links")}")
                        appendLine()
                        appendLine("User-Agent:")
                        append(info.optString("userAgent"))
                    }
                }.getOrElse { "Page info failed: $raw" }
            }
        } catch (error: Throwable) {
            pageInfoText = "Page info failed: ${error.message ?: error.javaClass.simpleName}"
        }
    }

    fun openDevConsole() {
        showProviderDiagnostics = true
        injectConsoleCapture()
        pullConsoleLogs()
        refreshPageInfo()
        refreshProviderDiagnostics()
    }

    var lastDownloadedUrl by remember { mutableStateOf<String?>(null) }
    var lastDownloadTimestamp by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    var lastSuccessfulWebUrl by remember(activeTabId) { mutableStateOf("") }
    var activeAutofillEvent by remember { mutableStateOf<com.example.security.AutofillFormEvent?>(null) }
    var matchingAutofillCredentials by remember { mutableStateOf<List<com.example.data.VaultCredentialEntity>>(emptyList()) }
    var pendingCredentialSave by remember { mutableStateOf<com.example.security.PendingCredentialSave?>(null) }
    var pendingPasskeyConfirm by remember { mutableStateOf<com.example.network.PasskeyConfirmationRequest?>(null) }
    var pendingPasskeyRecovery by remember { mutableStateOf<com.example.network.PasskeyRecoveryEvent?>(null) }
    var lastAutoSignedInUrl by remember(activeTabId) { mutableStateOf<String?>(null) }
    val isVaultUnlocked by viewModel.isVaultUnlocked.collectAsState()

    LaunchedEffect(activeAutofillEvent) {
        val ev = activeAutofillEvent
        matchingAutofillCredentials = if (ev != null) {
            viewModel.getMatchingVaultCredentials(ev.url)
        } else {
            emptyList()
        }
    }
    LaunchedEffect(pendingCredentialSave) {
        val ps = pendingCredentialSave
        if (ps != null && matchingAutofillCredentials.isEmpty()) {
            matchingAutofillCredentials = viewModel.getMatchingVaultCredentials(ps.url)
        }
    }
    LaunchedEffect(pendingPasskeyRecovery) {
        val rec = pendingPasskeyRecovery
        if (rec != null && matchingAutofillCredentials.isEmpty()) {
            matchingAutofillCredentials = viewModel.getMatchingVaultCredentials(rec.url)
        }
    }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) {
                try {
                    com.example.util.BrowserStateLog.save("Lifecycle ON_PAUSE: saving active tab state")
                    viewModel.saveActiveTabState("Lifecycle ON_PAUSE")
                    if (!backgroundPlaybackEnabled) {
                        webViewInstance?.onPause()
                    } else {
                        webViewInstance?.resumeTimers()
                    }
                } catch (_: Exception) {}
            } else if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                try {
                    com.example.util.BrowserStateLog.save("Lifecycle ON_STOP: saving active tab state and auto-locking wallet")
                    viewModel.saveActiveTabState("Lifecycle ON_STOP")
                    // Auto-lock the wallet when app moves to background
                    viewModel.lockWallet()
                    if (backgroundPlaybackEnabled) {
                        webViewInstance?.resumeTimers()
                    }
                } catch (_: Exception) {}
            } else if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                try {
                    com.example.util.BrowserStateLog.navigation("Lifecycle ON_RESUME: preserving active tab without reload")
                    webViewInstance?.onResume()
                } catch (_: Exception) {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            try {
                jsAlertResult?.cancel()
                jsConfirmResult?.cancel()
                jsPromptResult?.cancel()
                pendingGeoCallback?.invoke(pendingGeoOrigin, false, false)
                exitFullscreenVideo(invokeCallback = true)
            } catch (_: Exception) {}
            try {
                viewModel.saveActiveTabState("DisposableEffect onDispose")
                if (!viewModel.backgroundPlaybackEnabled.value) {
                    webViewInstance?.onPause()
                } else {
                    webViewInstance?.resumeTimers()
                }
            } catch (_: Exception) {}
        }
    }
    var webViewRecreateKey by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var rendererCrashCount by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var lastCrashTimestamp by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    var pageNavStartMs by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var isWebLoading by remember { mutableStateOf(false) }
    var hasMainPageFinished by remember { mutableStateOf(false) }
    var viewSourceMode by remember { mutableStateOf(false) }
    val urlFocusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current

    LaunchedEffect(isWebLoading) {
        if (!isWebLoading) {
            (webViewInstance?.parent as? androidx.swiperefreshlayout.widget.SwipeRefreshLayout)?.isRefreshing = false
        }
    }

    val urlInput by viewModel.urlInput.collectAsState()
    val kaspaAddressValidation by viewModel.kaspaAddressValidation.collectAsState()
    val isKaspaAddress = kaspaAddressValidation?.isValid == true
    val selectedProtocol by viewModel.selectedProtocol.collectAsState()
    val currentResource by viewModel.currentResource.collectAsState()
    val navigationSessionId by viewModel.navigationSessionId.collectAsState()

    // Start the Chrome/Brave-style progress bar once as soon as a real top-level navigation session begins.
    LaunchedEffect(navigationSessionId) {
        val res = currentResource
        if (res != null && res.content.isBlank() && com.example.util.ToolbarProgressTracker.isTrackableUrl(res.url)) {
            hasMainPageFinished = false
            isWebLoading = true
            pageNavStartMs = android.os.SystemClock.elapsedRealtime()
            progressTracker.startNavigation(res.url, sessionId = navigationSessionId, forceRestart = true)
        }
    }

    // Reconcile loading indicator only when Chromium legitimately reaches 100% on a trackable URL
    // (never cut off slow mobile connections that are still actively downloading).
    LaunchedEffect(isWebLoading, navigationSessionId, activeTabId) {
        while (isWebLoading) {
            kotlinx.coroutines.delay(500L)
            val wv = webViewInstance
            val res = currentResource
            if (res == null || !com.example.util.ToolbarProgressTracker.isTrackableUrl(res.url)) {
                isWebLoading = false
                hasMainPageFinished = true
                progressTracker.resetImmediately()
                viewModel.setIsLoading(false)
                break
            }
            val wvUrl = wv?.url
            val wvProgress = wv?.progress ?: 0
            if (wv != null &&
                wvProgress >= 100 &&
                com.example.util.ToolbarProgressTracker.isTrackableUrl(wvUrl) &&
                progressTracker.finishNavigationIfMatches(wvUrl, wvUrl, wvProgress)
            ) {
                isWebLoading = false
                hasMainPageFinished = true
                viewModel.setIsLoading(false)
                (wv.parent as? androidx.swiperefreshlayout.widget.SwipeRefreshLayout)?.isRefreshing = false
                break
            }
        }
    }

    var textFieldValue by remember {
        mutableStateOf(
            androidx.compose.ui.text.input.TextFieldValue(
                text = urlInput,
                selection = androidx.compose.ui.text.TextRange(urlInput.length)
            )
        )
    }

    LaunchedEffect(isInputFocused) {
        if (isInputFocused) {
            try {
                urlFocusRequester.requestFocus()
            } catch (_: Exception) {}
            if (textFieldValue.text.isNotEmpty()) {
                textFieldValue = textFieldValue.copy(
                    selection = androidx.compose.ui.text.TextRange(0, textFieldValue.text.length)
                )
            }
        } else {
            focusManager.clearFocus()
        }
    }

    LaunchedEffect(urlInput) {
        if (!isInputFocused && textFieldValue.text != urlInput) {
            textFieldValue = androidx.compose.ui.text.input.TextFieldValue(
                text = urlInput,
                selection = androidx.compose.ui.text.TextRange(urlInput.length)
            )
        }
    }

    LaunchedEffect(currentResource) {
        if (currentResource != null && currentResource?.content?.isNotBlank() == true) {
            isWebLoading = false
            hasMainPageFinished = true
            progressTracker.finishNavigation()
            viewModel.setIsLoading(false)
        }
    }

    LaunchedEffect(activeTabId) {
        val tabId = activeTabId ?: return@LaunchedEffect
        com.example.engine.BrowserEngineManager.cancelSpeculativeWork("tab_switched")
        viewModel.webViewTabManager.activateTab(tabId)
        val tabWv = viewModel.webViewTabManager.getWebView(tabId)
        val tabUrl = tabWv?.url
        // Publish only committed WebView state; never overwrite an address
        // currently being edited in the Compose toolbar.
        val tabProg = tabWv?.progress ?: 0
        if (tabWv != null && com.example.util.ToolbarProgressTracker.isTrackableUrl(tabUrl)) {
            if (tabProg in 1..99) {
                hasMainPageFinished = false
                isWebLoading = true
                progressTracker.startNavigation(tabUrl, sessionId = navigationSessionId, forceRestart = true)
                progressTracker.onProgressChanged(tabProg)
            } else if (tabProg >= 100) {
                hasMainPageFinished = true
                isWebLoading = false
                viewModel.setIsLoading(false)
                progressTracker.resetImmediately()
            }
        }
        viewModel.webViewTabManager.logMemorySnapshot(context, "tab-activated:$tabId")
    }

    // Balanced Kazview type-ahead warmup: preconnect + capability-gated prefetch while editing URLs,
    // immediately suppressed & cancelled when Tor/Relay/Incognito is active or input clears.
    val incognitoMode by viewModel.incognitoMode.collectAsState()
    val isPrivacyRelayEnabled by viewModel.isPrivacyRelayEnabled.collectAsState()
    LaunchedEffect(textFieldValue.text, isInputFocused, incognitoMode, isPrivacyRelayEnabled) {
        if (!isInputFocused) return@LaunchedEffect
        if (incognitoMode || isPrivacyRelayEnabled || rendererCrashCount > 0) {
            com.example.engine.BrowserEngineManager.cancelSpeculativeWork("privacy_or_crash")
            return@LaunchedEffect
        }
        val typed = textFieldValue.text.trim()
        val looksLikeUrl = typed.length >= 4 &&
            !typed.contains(' ') &&
            (typed.startsWith("https://", ignoreCase = true) ||
                (typed.contains('.') && !typed.startsWith("http://", ignoreCase = true)))
        if (!looksLikeUrl) {
            com.example.engine.BrowserEngineManager.cancelSpeculativeWork("search_query")
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(250L)
        val candidateUrl = if (typed.startsWith("https://", ignoreCase = true)) {
            typed
        } else {
            "https://$typed"
        }
        com.example.engine.BrowserEngineManager.scheduleSpeculativePreload(
            context = context,
            rawUrl = candidateUrl,
            activeWebView = webViewInstance,
            allowPrerender = false,
            isPrivacyBlocked = incognitoMode || isPrivacyRelayEnabled,
            hasRendererCrash = rendererCrashCount > 0
        )
    }

    LaunchedEffect(activeTabId, webViewInstance, backgroundPlaybackEnabled) {
        com.example.util.BrowserBackgroundPlayback.configure(
            context = context,
            webView = webViewInstance,
            isEnabled = backgroundPlaybackEnabled
        )
    }

    LaunchedEffect(activeTabId, urlInput, currentResource?.title) {
        val curId = activeTabId ?: return@LaunchedEffect
        val currentTab = tabs.find { it.id == curId }
        if (currentTab != null && urlInput.isNotBlank() && (currentResource != null || urlInput == currentTab.url)) {
            val title = currentResource?.title ?: urlInput
            viewModel.updateActiveTabMetadata(curId, urlInput, title)
        }
    }

    fun toggleReaderMode() {
        if (isReaderMode) {
            isReaderMode = false
            isExtractingOrLoadingReaderMode = false
            val restoreUrl = if (originalPageUrl.isNotBlank() && !originalPageUrl.startsWith("data:")) originalPageUrl else urlInput
            if (restoreUrl.isNotBlank() && !restoreUrl.startsWith("data:")) {
                webViewInstance?.loadUrl(restoreUrl)
            } else {
                com.example.util.BrowserStateLog.reload("Exit Reader Mode reload")
                webViewInstance?.reload()
            }
            viewModel.setStatusMessage("Exited Reader Mode")
        } else {
            val currentUrl = webViewInstance?.url ?: urlInput
            if (currentUrl.isNotBlank() && !currentUrl.startsWith("data:")) {
                originalPageUrl = currentUrl
            }
            viewModel.setStatusMessage("Extracting reader content...")
            isExtractingOrLoadingReaderMode = true

            webViewInstance?.evaluateJavascript(com.example.network.KaspaReaderMode.JS_EXTRACT_CONTENT) { rawResult ->
                if (rawResult.isNullOrBlank() || rawResult == "null") {
                    isExtractingOrLoadingReaderMode = false
                    viewModel.setStatusMessage("Could not extract article content")
                    return@evaluateJavascript
                }
                try {
                    var clean = rawResult.trim()
                    if (clean.startsWith("\"") && clean.endsWith("\"")) {
                        clean = clean.substring(1, clean.length - 1)
                    }
                    val decodedJson = java.net.URLDecoder.decode(clean, "UTF-8")
                    val json = org.json.JSONObject(decodedJson)
                    val title = json.optString("title", "Reader View")
                    val leadImage = json.optString("leadImage", "")
                    val content = json.optString("content", "")

                    if (content.isBlank() || content.length < 30) {
                        isExtractingOrLoadingReaderMode = false
                        viewModel.setStatusMessage("No article content found on page")
                        return@evaluateJavascript
                    }

                    readerTitle = title
                    readerContent = content
                    readerLeadImage = leadImage
                    isReaderMode = true

                    val readerHtml = com.example.network.KaspaReaderMode.getReaderHtml(
                        title = title,
                        content = content,
                        leadImage = leadImage,
                        theme = "dark",
                        fontSizeSp = readerFontSize
                    )
                    webViewInstance?.loadDataWithBaseURL(originalPageUrl.ifBlank { urlInput }, readerHtml, "text/html", "UTF-8", null)
                    viewModel.setStatusMessage("Reader Mode Enabled")
                } catch (e: Exception) {
                    isExtractingOrLoadingReaderMode = false
                    viewModel.setStatusMessage("Unable to format page into Reader Mode")
                }
            }
        }
    }

    fun executeGatewayTranslation(targetLang: String) {
        activeTranslationJob?.cancel()
        activeTranslationJob = null
        val targetWebView = webViewInstance
        if (targetWebView == null) {
            isTranslating = false
            viewModel.setStatusMessage("Open a website first to translate it")
            return
        }

        val currentUrl = targetWebView.url?.takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        } ?: urlInput
        if (!currentUrl.startsWith("https://", ignoreCase = true) &&
            !currentUrl.startsWith("http://", ignoreCase = true)
        ) {
            isTranslating = false
            viewModel.setStatusMessage("Translate Page works only on HTTP or HTTPS websites")
            return
        }

        val language = SupportedLanguage.ALL.firstOrNull {
            it.code.equals(targetLang, ignoreCase = true)
        }
        if (language == null) {
            isTranslating = false
            viewModel.setStatusMessage("Unsupported translation language")
            return
        }

        val originalUrl = preGatewayOriginalUrl
            ?: com.example.util.WebPageTranslator.extractOriginalFromGatewayUrl(currentUrl)
            ?: currentUrl
        val gatewayUrl = com.example.util.WebPageTranslator.buildGatewayTranslateUrl(originalUrl, language.code)
        if (gatewayUrl == null) {
            isTranslating = false
            viewModel.setStatusMessage("Gateway translation unavailable for this URL")
            return
        }

        preGatewayOriginalUrl = originalUrl
        selectedTargetLanguage = language.code
        isTranslating = false
        isPageTranslated = true
        viewModel.setStatusMessage("Loading Gateway translation (${language.name})...")
        targetWebView.loadUrl(gatewayUrl)
    }

    fun revertPageTranslation() {
        activeTranslationJob?.cancel()
        activeTranslationJob = null
        val targetWebView = webViewInstance
        if (targetWebView == null) {
            isPageTranslated = false
            isTranslating = false
            preGatewayOriginalUrl = null
            viewModel.setStatusMessage("Cannot restore translation: no active webpage")
            return
        }

        val currentUrl = targetWebView.url.orEmpty()
        val gatewayOrig = preGatewayOriginalUrl
            ?: com.example.util.WebPageTranslator.extractOriginalFromGatewayUrl(currentUrl)
        if (com.example.util.WebPageTranslator.isGatewayTranslateUrl(currentUrl) && !gatewayOrig.isNullOrBlank()) {
            preGatewayOriginalUrl = null
            isPageTranslated = false
            isTranslating = false
            viewModel.setStatusMessage("Restoring original webpage...")
            targetWebView.loadUrl(gatewayOrig)
            return
        }

        isTranslating = true
        targetWebView.evaluateJavascript(com.example.util.WebPageTranslator.JS_RESTORE_ORIGINALS) { result ->
            isTranslating = false
            preGatewayOriginalUrl = null
            when (result?.trim('"')) {
                "restore-requested", "not-translated" -> {
                    isPageTranslated = false
                    viewModel.setStatusMessage("Original page language restored")
                }
                else -> {
                    isPageTranslated = false
                    viewModel.setStatusMessage("Could not restore original text; try refreshing the page")
                }
            }
        }
    }

    fun executeInPageTranslation(targetLang: String) {
        activeTranslationJob?.cancel()
        activeTranslationJob = null
        val targetWebView = webViewInstance
        if (targetWebView == null) {
            isTranslating = false
            viewModel.setStatusMessage("Open a website first to translate it")
            return
        }

        val effectiveUrl = targetWebView.url?.takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        } ?: urlInput
        if (!effectiveUrl.startsWith("https://", ignoreCase = true) &&
            !effectiveUrl.startsWith("http://", ignoreCase = true)
        ) {
            isTranslating = false
            viewModel.setStatusMessage("Translate Page works only on HTTP or HTTPS websites")
            return
        }

        if (com.example.util.WebPageTranslator.isGatewayTranslateUrl(effectiveUrl)) {
            executeGatewayTranslation(targetLang)
            return
        }

        val language = SupportedLanguage.ALL.firstOrNull {
            it.code.equals(targetLang, ignoreCase = true)
        }
        if (language == null) {
            isTranslating = false
            viewModel.setStatusMessage("Unsupported translation language")
            return
        }

        val safeLang = com.example.util.WebPageTranslator.normalizeLanguageCode(language.code)
        if (safeLang == null) {
            isTranslating = false
            viewModel.setStatusMessage("Unsupported translation language")
            return
        }

        isTranslating = true
        selectedTargetLanguage = language.code
        viewModel.setStatusMessage("Translating page to ${language.name}...")

        targetWebView.evaluateJavascript(com.example.util.WebPageTranslator.JS_EXTRACT_TEXT_NODES) { rawResult ->
            val extracted = com.example.util.WebPageTranslator.parseExtractedPageText(rawResult)
            if (!extracted.ok || extracted.texts.isEmpty()) {
                isTranslating = false
                isPageTranslated = false
                viewModel.setStatusMessage("No translatable text detected on this page")
                return@evaluateJavascript
            }

            activeTranslationJob = translatorScope.launch {
                try {
                    val translationResult = com.example.util.WebPageTranslator.translateStrings(
                        strings = extracted.texts,
                        targetLang = safeLang
                    )
                    if (!isActive) return@launch

                    if (translationResult.translations.isEmpty()) {
                        isTranslating = false
                        isPageTranslated = false
                        val errorMsg = if (translationResult.unsupportedLanguage) {
                            "${language.name} is not supported by the translation server"
                        } else {
                            "Translation service unreachable — check your connection"
                        }
                        viewModel.setStatusMessage(errorMsg)
                        return@launch
                    }

                    if (webViewInstance !== targetWebView) {
                        isTranslating = false
                        return@launch
                    }

                    val applyScript = com.example.util.WebPageTranslator.buildApplyTranslationsScript(
                        translationResult.translations
                    )
                    targetWebView.evaluateJavascript(applyScript) { appliedRaw ->
                        isTranslating = false
                        val appliedCount = appliedRaw?.trim()?.toIntOrNull() ?: 0
                        if (appliedCount > 0) {
                            isPageTranslated = true
                            viewModel.setStatusMessage("Page translated to ${language.name}")
                        } else {
                            isPageTranslated = false
                            viewModel.setStatusMessage("Could not apply translation on this page")
                        }
                    }
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    isTranslating = false
                    isPageTranslated = false
                    viewModel.setStatusMessage("Unable to translate this page")
                }
            }
        }
    }

    LaunchedEffect(currentResource) {
        if (currentResource == null) {
            activeTranslationJob?.cancel()
            activeTranslationJob = null
            isTranslating = false
            isPageTranslated = false
            preGatewayOriginalUrl = null
            try {
                webViewInstance?.stopLoading()
            } catch (_: Exception) {}
            progressTracker.resetImmediately()
            isWebLoading = false
            hasMainPageFinished = false
            activeAutofillEvent = null
            matchingAutofillCredentials = emptyList()
            pendingCredentialSave = null
        }
    }

    LaunchedEffect(navigationSessionId) {
        // Clear old modal prompts on fresh navigation to prevent background dialog deadlock
        jsAlertResult?.cancel()
        jsAlertResult = null
        jsAlertMessage = null
        jsConfirmResult?.cancel()
        jsConfirmResult = null
        jsConfirmMessage = null
        jsPromptResult?.cancel()
        jsPromptResult = null
        jsPromptMessage = null
        activeAutofillEvent = null
        matchingAutofillCredentials = emptyList()
    }

    val pinnedContents by viewModel.pinnedContents.collectAsState()
    val bloodNewsItems by viewModel.newsFeedItems.collectAsState()
    val bloodNewsRefreshing by viewModel.isNewsRefreshing.collectAsState()

    val blockTrackers by viewModel.blockTrackers.collectAsState()
    val enableDownloads by viewModel.enableDownloads.collectAsState()
    val enableUploads by viewModel.enableUploads.collectAsState()
    val encryptedLocalStorage by viewModel.encryptedLocalStorage.collectAsState()
    val thirdPartyCookies by viewModel.thirdPartyCookies.collectAsState()
    val blockThirdPartyCookies by viewModel.blockThirdPartyCookies.collectAsState()
    val strictDecentralizedMode by viewModel.strictDecentralizedMode.collectAsState()
    val sendDntHeaders by viewModel.sendDntHeaders.collectAsState()
    val httpsOnlyMode by viewModel.httpsOnlyMode.collectAsState()
    val desktopModeEnabled by viewModel.desktopModeEnabled.collectAsState()
    val activeAccount by viewModel.activeAccount.collectAsState()
    val allAccounts by viewModel.allAccounts.collectAsState()
    val webAuthEnabled by viewModel.webAuthEnabled.collectAsState()
    val offerToSavePasswords by viewModel.offerToSavePasswords.collectAsState()
    val autoCreatePasskeyEnabled by viewModel.autoCreatePasskeyEnabled.collectAsState()
    val allowPasskeyUpgradeEnabled by viewModel.allowPasskeyUpgradeEnabled.collectAsState()
    val autoSignInEnabled by viewModel.autoSignInEnabled.collectAsState()
    val breachedCredentials by viewModel.breachedCredentials.collectAsState()
    val showWebAuthnRpIdDialog by viewModel.showWebAuthnRpIdDialog.collectAsState()
    val isStandalonePwaMode by viewModel.isStandalonePwaMode.collectAsState()
    val challengeCookieHosts = remember { java.util.concurrent.ConcurrentHashMap.newKeySet<String>() }

    fun applyDesktopModeAndReload(newMode: Boolean) {
        viewModel.toggleDesktopMode(newMode)
        webViewInstance?.let { wv ->
            // Replace the document-start script before reloading so the next document
            // cannot inherit a script compiled with the previous desktop/mobile setting.
            installBrowserDesktopViewportAtDocumentStart(wv, newMode)
            KaspaPrivacyEngine.installPrivacyShieldAtDocumentStart(
                webView = wv,
                isDesktop = newMode,
                baseUa = defaultDeviceUa,
                safeGpuMode = !KaspaPrivacyEngine.isDrmRendernodeAvailable || rendererCrashCount > 0
            )
            val rawUrl = KaspaPrivacyEngine.resolveUrlForDesktopToggle(
                webViewUrl = wv.url,
                urlInput = urlInput,
                resourceUrl = currentResource?.url
            )
            wv.stopLoading()
            // BrowserGatewayScreen owns desktop viewport behavior; the privacy engine only
            // applies User-Agent and Client Hints.
            KaspaPrivacyEngine.applyUserAgentAndMetadata(wv.settings, newMode, defaultDeviceUa)
            // Match Android Chrome desktop-site behavior: fit the 980px layout initially.
            // Pinch zoom remains available because the viewport does not disable user scaling.
            wv.settings.useWideViewPort = true
            wv.settings.loadWithOverviewMode = true
            wv.setInitialScale(0)
            wv.settings.cacheMode = WebSettings.LOAD_NO_CACHE
            val curUrl = if (newMode && !rawUrl.isNullOrBlank()) {
                KaspaPrivacyEngine.convertMobileUrlToDesktop(rawUrl)
            } else if (!newMode && !rawUrl.isNullOrBlank()) {
                KaspaPrivacyEngine.convertDesktopUrlToMobile(rawUrl)
            } else {
                rawUrl
            }
            if (!curUrl.isNullOrBlank()) {
                try {
                    val curHost = KaspaPrivacyEngine.extractHostFast(curUrl)
                    if (curHost != null && (curHost.contains("faucet") || curHost.contains("kaspa") || KaspaPrivacyEngine.isEssentialAuthOrCaptchaUrl(curUrl))) {
                        challengeCookieHosts.add(curHost)
                    }
                    val allowChallengeCookies = thirdPartyCookies ||
                        (curHost != null && challengeCookieHosts.contains(curHost)) ||
                        KaspaPrivacyEngine.isGoogleAuthUrl(curUrl) ||
                        KaspaPrivacyEngine.isEssentialAuthOrCaptchaUrl(curUrl)
                    val cm = android.webkit.CookieManager.getInstance()
                    cm.setAcceptCookie(true)
                    cm.setAcceptThirdPartyCookies(wv, allowChallengeCookies)
                } catch (_: Throwable) {}
            }
            if (!curUrl.isNullOrBlank() && curUrl != rawUrl) {
                viewModel.setUrlInput(curUrl)
                viewModel.updateCurrentUrl(curUrl)
            }
            if (!curUrl.isNullOrBlank() && (curUrl.startsWith("http://", ignoreCase = true) || curUrl.startsWith("https://", ignoreCase = true))) {
                hasMainPageFinished = false
                isWebLoading = true
                progressTracker.startNavigation(curUrl, sessionId = navigationSessionId, forceRestart = true)
                com.example.util.WebViewSingleLoadGuard.markDispatched(wv, navigationSessionId, curUrl)
                wv.tag = Pair(curUrl, navigationSessionId)
                wv.loadUrl(curUrl, KaspaPrivacyEngine.getDesktopHeaders(newMode, defaultDeviceUa))
            } else if (!curUrl.isNullOrBlank()) {
                hasMainPageFinished = false
                isWebLoading = true
                progressTracker.startNavigation(curUrl, sessionId = navigationSessionId, forceRestart = true)
                com.example.util.WebViewSingleLoadGuard.markDispatched(wv, navigationSessionId, curUrl)
                wv.tag = Pair(curUrl, navigationSessionId)
                wv.loadUrl(curUrl)
            } else {
                wv.settings.cacheMode = WebSettings.LOAD_DEFAULT
                viewModel.setStatusMessage("No page URL available to reload after changing desktop mode")
            }
        }
    }

    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var showSecuritySheet by remember { mutableStateOf(false) }
    var showInstallSheet by remember { mutableStateOf(false) }

    // Keep the native callback reading the latest Compose address text even
    // though the native Blood view itself is remembered across recompositions.
    val latestBloodAddress = androidx.compose.runtime.rememberUpdatedState(textFieldValue.text)
    val latestBloodActiveTabId = androidx.compose.runtime.rememberUpdatedState(activeTabId)
    val bloodGoHost = remember(context) {
        if (com.example.BuildConfig.BLOOD_GO_CONTROL_ENABLED) {
            com.example.blood.BloodBrowserHostView.createOrNull(context) { command, payload ->
                when (command) {
                    com.example.blood.BloodBrowserHostView.COMMAND_NAVIGATE -> {
                        // Forward the raw text unchanged. The existing ViewModel
                        // owns URL/search resolution and special browser commands.
                        val submitted = payload.ifBlank { latestBloodAddress.value }
                        if (submitted.isNotBlank()) {
                            isInputFocused = false
                            focusManager.clearFocus()
                            viewSourceMode = false
                            viewModel.onUserSubmitUrl(submitted)
                        }
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_BACK -> {
                        isInputFocused = false
                        focusManager.clearFocus()
                        val activeWebView = activeTabId?.let { viewModel.webViewTabManager.getWebView(it) }
                        if (activeWebView?.canGoBack() == true) activeWebView.goBack()
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_FORWARD -> {
                        isInputFocused = false
                        focusManager.clearFocus()
                        val activeWebView = activeTabId?.let { viewModel.webViewTabManager.getWebView(it) }
                        if (activeWebView?.canGoForward() == true) activeWebView.goForward()
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_RELOAD -> {
                        val activeWebView = activeTabId?.let { viewModel.webViewTabManager.getWebView(it) }
                        activeWebView?.reload()
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_NEW_TAB -> {
                        isInputFocused = false
                        focusManager.clearFocus()
                        viewModel.createNewTab()
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_WALLET -> {
                        viewModel.setTab(com.example.viewmodel.AppTab.KASPA_WALLET)
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_AGENT -> {
                        viewModel.setTab(com.example.viewmodel.AppTab.SI_AGENT)
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_BOOKMARKS -> {
                        viewModel.setTab(com.example.viewmodel.AppTab.LIBRARY)
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_FIND_PAGE -> {
                        showFindInPage = true
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_DEV_CONSOLE -> {
                        openDevConsole()
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_DESKTOP_SITE -> {
                        applyDesktopModeAndReload(!desktopModeEnabled)
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_READER_MODE -> {
                        toggleReaderMode()
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_SHARE_PAGE -> {
                        val shareUrl = activeTabId?.let { viewModel.webViewTabManager.getWebView(it)?.url }.orEmpty()
                        if (shareUrl.isNotBlank()) {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, shareUrl)
                            }
                            context.startActivity(Intent.createChooser(intent, "Share URL"))
                        }
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_ADD_TO_DEVICE -> {
                        showInstallSheet = true
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_TRANSLATE_PAGE -> {
                        showTranslateBar = true
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_CUSTOMIZE_BACKGROUND -> {
                        showThemeDialog = true
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_OFFLINE_GAMES -> {
                        viewModel.onUserSubmitUrl("kaspa://offline-game")
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_NETWORK_RADAR -> {
                        viewModel.setTab(com.example.viewmodel.AppTab.MESH_RADAR)
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_HOME_SETTINGS -> {
                        viewModel.setTab(com.example.viewmodel.AppTab.TRAFFIC_AUDIT)
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_HOME_HISTORY -> {
                        viewModel.setTab(com.example.viewmodel.AppTab.LIBRARY)
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_HOME_PASSWORDS -> {
                        viewModel.setShowPasswordVaultSheet(true)
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_HOME_PASSKEY_DIAGNOSTICS -> {
                        viewModel.setShowWebAuthnRpIdDialog(true)
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_HOME_UPDATE -> {
                        viewModel.setTab(com.example.viewmodel.AppTab.TRAFFIC_AUDIT)
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_HOME_QR -> {
                        viewModel.setStatusMessage("QR scanner is not available yet")
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_REFRESH_NEWS -> {
                        viewModel.refreshNewsFeeds()
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_OPEN_NEWS -> {
                        if (payload.isNotBlank()) {
                            viewSourceMode = false
                            viewModel.onUserSubmitUrl(payload)
                        }
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_KASPA_ORG -> {
                        viewModel.onUserSubmitUrl("https://kaspa.org")
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_BRAID -> {
                        viewModel.onUserSubmitUrl("https://app.braidswap.com")
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_KASPA_COM -> {
                        viewModel.onUserSubmitUrl("https://kaspa.com")
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_KASPA_STREAM -> {
                        viewModel.onUserSubmitUrl("https://kaspa.stream")
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_IGRALABS -> {
                        viewModel.onUserSubmitUrl("https://igralabs.com")
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_KASPAD -> {
                        viewModel.onUserSubmitUrl("https://kaskad.live")
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_KACHAT -> {
                        viewModel.onUserSubmitUrl("https://kachat.app/home/")
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_KASPLAY -> {
                        viewModel.onUserSubmitUrl("https://kasplay.fun/")
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_DOTK -> {
                        viewModel.onUserSubmitUrl("https://dotk.name/")
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_KASMAP -> {
                        viewModel.onUserSubmitUrl("https://kasmap.org")
                    }
                    com.example.blood.BloodBrowserHostView.COMMAND_KASPA_ROCKET -> {
                        viewModel.onUserSubmitUrl("https://kasparocket.fun")
                    }
                }
            }?.also { host ->
                host.attachKazviewCoordinator(
                    viewModel.webViewTabManager,
                    { latestBloodActiveTabId.value },
                    { complete -> viewModel.requestColdTabHibernation(onComplete = complete) }
                )
            }
        } else null
    }


    // Publish the current committed URL after the Blood host has been created.
    LaunchedEffect(activeTabId) {
        val tabId = activeTabId ?: return@LaunchedEffect
        val tabUrl = viewModel.webViewTabManager.getWebView(tabId)?.url
        if (!isInputFocused) bloodGoHost?.publishBrowserUrl(tabUrl.orEmpty())
    }

    LaunchedEffect(activeTabId, webViewInstance, urlInput, isWebLoading) {
        bloodGoHost?.publishKazviewState()
    }
    var showProtocolMenu by remember { mutableStateOf(false) }

    var accountDialogInitialTab by remember { mutableStateOf(0) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val installSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var pendingPermissionRequest by remember { mutableStateOf<android.webkit.PermissionRequest?>(null) }
    var pendingPermissionOrigin by remember { mutableStateOf<String?>(null) }
    val permissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions.entries.all { it.value }
        val req = pendingPermissionRequest
        val expectedUri = pendingPermissionOrigin?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val expectedHost = expectedUri?.host?.lowercase()
        val currentUrl = webViewInstance?.url ?: ""
        val currentOrigin = runCatching { Uri.parse(currentUrl) }.getOrNull()
        val currentHost = currentOrigin?.host?.lowercase()
        val isOriginStillValid = expectedUri?.scheme?.equals("https", ignoreCase = true) == true &&
            expectedHost != null && currentHost != null &&
            (expectedHost == currentHost || expectedHost.endsWith(".$currentHost"))

        if (isOriginStillValid && req != null) {
            val resourcesToGrant = mutableListOf<String>()
            if (req.resources.contains(android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE) &&
                permissions[android.Manifest.permission.RECORD_AUDIO] == true
            ) {
                resourcesToGrant.add(android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE)
            }
            if (req.resources.contains(android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE) &&
                permissions[android.Manifest.permission.CAMERA] == true
            ) {
                resourcesToGrant.add(android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE)
            }

            if (resourcesToGrant.isNotEmpty()) {
                req.grant(resourcesToGrant.toTypedArray())
            } else {
                req.deny()
            }
        } else {
            req?.deny()
        }
        pendingPermissionRequest = null
        pendingPermissionOrigin = null
    }

    val uploadContext = androidx.compose.ui.platform.LocalContext.current
    val fileChooserLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val uris = com.example.util.WebChromeUploadHelper.parseResultUris(result.resultCode, result.data, uploadContext)
            com.example.util.WebChromeUploadHelper.completeUpload(uris)
        } else {
            com.example.util.WebChromeUploadHelper.completeUpload(null)
        }
    }

    // Keep active upload launcher fresh and resilient across compositions and preserved tabs
    androidx.compose.runtime.DisposableEffect(fileChooserLauncher) {
        com.example.util.WebChromeUploadHelper.activeLauncher = { chooserIntent ->
            try {
                fileChooserLauncher.launch(chooserIntent)
                true
            } catch (e: Throwable) {
                android.util.Log.e("BrowserGatewayScreen", "Failed to launch file chooser: ${e.message}")
                false
            }
        }
        onDispose {
            // Do NOT cancel active upload on dispose; the system file picker pauses the activity.
            com.example.util.WebChromeUploadHelper.activeLauncher = null
        }
    }

    LaunchedEffect(
        webAuthEnabled,
        autoCreatePasskeyEnabled,
        allowPasskeyUpgradeEnabled,
        autoSignInEnabled
    ) {
        webViewInstance?.let { wv ->
            com.example.util.KaspaWebViewConfigurator.applyWebAuthenticationSupport(wv.settings, webAuthEnabled)
            com.example.network.KaspaWebAuthnBridge.syncPageScriptAndPolicy(wv, wv.url)
        }
    }

    LaunchedEffect(activeAutofillEvent, matchingAutofillCredentials, isVaultUnlocked, autoSignInEnabled) {
        val ev = activeAutofillEvent ?: return@LaunchedEffect
        if (ev.isNewPasswordField || !autoSignInEnabled || !isVaultUnlocked) return@LaunchedEffect
        if (lastAutoSignedInUrl == ev.url) return@LaunchedEffect
        val passwordMatches = matchingAutofillCredentials.filter { it.hasPassword }
        if (passwordMatches.size == 1) {
            val cred = passwordMatches.first()
            val rawPass = viewModel.decryptVaultPassword(cred)
            if (rawPass != null) {
                lastAutoSignedInUrl = ev.url
                com.example.security.PasswordAutofillBridge.fillCredentials(
                    webViewInstance,
                    cred.username,
                    rawPass,
                    expectedHost = cred.host
                )
                viewModel.markVaultCredentialUsed(cred.id)
                activeAutofillEvent = null
                viewModel.setStatusMessage("Auto signed in to ${cred.host}")
            }
        }
    }

    val status = currentResource?.verificationStatus ?: VerificationStatus.UNVERIFIED
    val shieldColor = when (status) {
        VerificationStatus.VERIFIED_TAMPER_PROOF, VerificationStatus.MIRROR_MATCHED -> EmeraldMesh
        VerificationStatus.TAMPERED_HASH_MISMATCH -> RedTamper
        VerificationStatus.UNVERIFIED -> AmberCentral
    }

    val isOfflineArcade = remember(currentResource) {
        val res = currentResource ?: return@remember false
        com.example.network.DomainConstants.isOfflineArcadeUrl(res.url) ||
            res.cid == "kaspa-offline-arcade"
    }

    val isHtml = remember(currentResource) {
        val res = currentResource ?: return@remember false
        res.contentType.contains("html", ignoreCase = true) ||
                res.content.trim().startsWith("<!DOCTYPE", ignoreCase = true) ||
                res.content.trim().startsWith("<html", ignoreCase = true) ||
                res.content.contains("</html>", ignoreCase = true) ||
                res.url.startsWith("http://", ignoreCase = true) ||
                res.url.startsWith("https://", ignoreCase = true) ||
                res.url.startsWith("kas://", ignoreCase = true) ||
                res.url.startsWith("kaspa://", ignoreCase = true) ||
                res.url.startsWith("ipfs://", ignoreCase = true) ||
                res.url.startsWith("dnet://", ignoreCase = true) ||
                res.url.startsWith("mesh://", ignoreCase = true) ||
                res.url.startsWith("kns://", ignoreCase = true)
    }

    androidx.activity.compose.BackHandler(enabled = isInputFocused || showTabSwitcher || isReaderMode || showFindInPage || showTranslateBar || (currentResource != null && (!isOfflineArcade && canGoBack || !isOfflineArcade && webViewInstance?.canGoBack() == true)) || currentResource != null || (tabs.size > 1 && activeTabId != null)) {
        if (isInputFocused) {
            isInputFocused = false
            focusManager.clearFocus()
            textFieldValue = androidx.compose.ui.text.input.TextFieldValue(
                text = urlInput,
                selection = androidx.compose.ui.text.TextRange(urlInput.length)
            )
        } else if (showFindInPage) {
            showFindInPage = false
            findInPageQuery = ""
            webViewInstance?.clearMatches()
        } else if (showTranslateBar) {
            showTranslateBar = false
        } else if (isReaderMode) {
            toggleReaderMode()
        } else if (showTabSwitcher) {
            showTabSwitcher = false
        } else if (currentResource != null && !isOfflineArcade && webViewInstance?.canGoBack() == true) {
            webViewInstance?.goBack()
            canGoBack = webViewInstance?.canGoBack() == true
            canGoForward = webViewInstance?.canGoForward() == true
        } else if (currentResource != null) {
            val activeTab = tabs.find { it.id == activeTabId }
            if (activeTab != null && activeTab.isExternal && tabs.size > 1 && activeTabId != null) {
                viewModel.closeTab(activeTabId!!)
            } else {
                viewModel.resetToHome()
            }
        } else if (tabs.size > 1 && activeTabId != null) {
            viewModel.closeTab(activeTabId!!)
        }
    }

    val currentBgColor: Color = remember(browserTheme, customBgColorHex) {
        when (browserTheme) {
            "oled_obsidian" -> Color(0xFF000000)
            "aurora_gradient" -> Color(0xFF0F172A)
            "cyber_gradient" -> Color(0xFF042F2E)
            "warm_sepia" -> Color(0xFF292524)
            "midnight_purple" -> Color(0xFF1E1035)
            "soft_slate" -> Color(0xFF1E293B)
            "pure_white" -> Color(0xFFFFFFFF)
            "dropbox_pattern" -> Color(0xFF181B24)
            "kaspa_matrix" -> Color(0xFF0C131D)
            "custom_hex" -> try {
                val hex = customBgColorHex.trim().removePrefix("#")
                val parseHex = if (hex.length == 6) "FF$hex" else hex
                Color(android.graphics.Color.parseColor("#$parseHex"))
            } catch (_: Exception) {
                Color(0xFF181B24)
            }
            else -> Color(0xFF12141C).copy(alpha = 0.35f) // "classic_dark"
        }
    }

    val backgroundModifier = remember(browserTheme, currentBgColor) {
        when (browserTheme) {
            "aurora_gradient" -> Modifier.background(Brush.verticalGradient(listOf(Color(0xFF0F172A), Color(0xFF1E1B4B), Color(0xFF090A0F))))
            "cyber_gradient" -> Modifier.background(Brush.verticalGradient(listOf(Color(0xFF0B0F17), Color(0xFF042F2E), Color(0xFF090A0F))))
            "dropbox_pattern", "custom_hex", "kaspa_matrix" -> Modifier.drawBehind {
                drawRect(color = currentBgColor)
                // Professional Dropbox-style isometric dot matrix grid pattern
                val dotRadius = 1.25.dp.toPx()
                val spacing = 22.dp.toPx()
                val isLight = (currentBgColor.red * 0.299f + currentBgColor.green * 0.587f + currentBgColor.blue * 0.114f) > 0.5f
                val dotColor = if (browserTheme == "kaspa_matrix") {
                    Color(0xFF70C7BA).copy(alpha = 0.14f)
                } else if (isLight) {
                    Color(0xFF1E293B).copy(alpha = 0.09f)
                } else {
                    Color(0xFF94A3B8).copy(alpha = 0.09f)
                }
                val cols = (size.width / spacing).toInt() + 1
                val rows = (size.height / spacing).toInt() + 1
                for (c in 0..cols) {
                    for (r in 0..rows) {
                        drawCircle(
                            color = dotColor,
                            radius = dotRadius,
                            center = androidx.compose.ui.geometry.Offset(c * spacing, r * spacing)
                        )
                    }
                }
            }
            else -> Modifier.background(currentBgColor)
        }
    }

    val topBarSurfaceColor = remember(browserTheme, currentBgColor) {
        when (browserTheme) {
            "oled_obsidian" -> Color(0xFF000000)
            "pure_white" -> Color(0xFFF8FAFC)
            "dropbox_pattern", "custom_hex" -> currentBgColor
            "kaspa_matrix" -> Color(0xFF090E16)
            else -> SurfaceDark
        }
    }

    val layoutDensity = LocalDensity.current
    var browserViewportHeightDp by remember { mutableStateOf(640.dp) }
    val browserMenuScrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                browserViewportHeightDp = with(layoutDensity) { size.height.toDp() }
            }
            .imePadding()
            .then(backgroundModifier)
    ) {
        // TOP BROWSER BAR: Shown when viewing an active web page or when input is focused
        val scope = rememberCoroutineScope()
        val isViewingWebPage = currentResource != null
        if (!isStandalonePwaMode && (isViewingWebPage || isInputFocused)) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("browser_address_bar"),
                color = if (browserTheme == "oled_obsidian" || browserTheme == "pure_white") topBarSurfaceColor else SurfaceDark,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp
            ) {
                Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                    if (isInputFocused) {
                    // FOCUSED SEARCH HEADER (Cel-Shaded Comic Omnibox)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                isInputFocused = false
                                focusManager.clearFocus()
                                textFieldValue = androidx.compose.ui.text.input.TextFieldValue(
                                    text = urlInput,
                                    selection = androidx.compose.ui.text.TextRange(urlInput.length)
                                )
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Cancel Search",
                                tint = TextPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(4.dp))

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = SurfaceCard,
                            border = androidx.compose.foundation.BorderStroke(
                                width = 1.8.dp,
                                color = if (isKaspaAddress) KaspaTea else ElectricCyan
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 2.dp, bottom = 3.dp)
                                .comicPanelShadow(cornerRadius = 16.dp, offsetX = 2.dp, offsetY = 3.dp)
                                .height(44.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isKaspaAddress) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Kaspa Network Address Detected",
                                        tint = KaspaTea,
                                        modifier = Modifier
                                            .size(18.dp)
                                            .testTag("kaspa_address_indicator_icon")
                                    )
                                } else {
                                    Image(
                                        painter = painterResource(id = R.drawable.ic_kaspa_launch_square),
                                        contentDescription = "Kaspa Search",
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .testTag("kaspa_search_logo_icon")
                                    )
                                }

                                Spacer(modifier = Modifier.width(8.dp))

                                if (bloodGoHost == null) {
                                    Box(
                                        modifier = Modifier.weight(1f),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        if (textFieldValue.text.isEmpty()) {
                                            Text(
                                                text = "Search or type URL",
                                                color = TextMuted,
                                                fontSize = 14.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        BasicTextField(
                                            value = textFieldValue,
                                            onValueChange = { newValue ->
                                                textFieldValue = newValue
                                                if (urlInput != newValue.text) {
                                                    viewModel.setUrlInput(newValue.text)
                                                }
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .focusRequester(urlFocusRequester)
                                                .onFocusChanged { focusState ->
                                                    if (focusState.isFocused) {
                                                        isInputFocused = true
                                                    }
                                                }
                                                .onKeyEvent { keyEvent ->
                                                    if ((keyEvent.key == Key.Enter || keyEvent.key == Key.NumPadEnter) &&
                                                        keyEvent.type == KeyEventType.KeyUp) {
                                                        android.util.Log.d("BrowserGateway", "Search-submit handler invoked via Enter key: input='${textFieldValue.text}'")
                                                        isInputFocused = false
                                                        focusManager.clearFocus()
                                                        viewSourceMode = false
                                                        val input = textFieldValue.text.trim()
                                                        if (input.isNotBlank()) {
                                                            viewModel.onUserSubmitUrl(input)
                                                        }
                                                        android.util.Log.d("BrowserGateway", "Search-submit handler finished via Enter key")
                                                        true
                                                    } else {
                                                        false
                                                    }
                                                }
                                                .testTag("url_input_field"),
                                            singleLine = true,
                                            cursorBrush = SolidColor(if (isKaspaAddress) KaspaTea else ElectricCyan),
                                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                            keyboardActions = KeyboardActions(
                                                onGo = {
                                                    android.util.Log.d("BrowserGateway", "Search-submit handler invoked via onGo: input='${textFieldValue.text}'")
                                                    isInputFocused = false
                                                    focusManager.clearFocus()
                                                    viewSourceMode = false
                                                    val input = textFieldValue.text.trim()
                                                    if (input == "/" || input.equals("/agent", ignoreCase = true) || input.equals("/ai", ignoreCase = true) || input.startsWith("/si", ignoreCase = true) || input.equals("agent", ignoreCase = true)) {
                                                        viewModel.setTab(com.example.viewmodel.AppTab.SI_AGENT)
                                                    } else if (input.isNotBlank()) {
                                                        viewModel.onUserSubmitUrl(input)
                                                    }
                                                    android.util.Log.d("BrowserGateway", "Search-submit handler finished via onGo")
                                                },
                                                onSearch = {
                                                    android.util.Log.d("BrowserGateway", "Search-submit handler invoked via onSearch: input='${textFieldValue.text}'")
                                                    isInputFocused = false
                                                    focusManager.clearFocus()
                                                    viewSourceMode = false
                                                    val input = textFieldValue.text.trim()
                                                    if (input == "/" || input.equals("/agent", ignoreCase = true) || input.equals("/ai", ignoreCase = true) || input.startsWith("/si", ignoreCase = true) || input.equals("agent", ignoreCase = true)) {
                                                        viewModel.setTab(com.example.viewmodel.AppTab.SI_AGENT)
                                                    } else if (input.isNotBlank()) {
                                                        viewModel.onUserSubmitUrl(input)
                                                    }
                                                    android.util.Log.d("BrowserGateway", "Search-submit handler finished via onSearch")
                                                },
                                                onDone = {
                                                    android.util.Log.d("BrowserGateway", "Search-submit handler invoked via onDone: input='${textFieldValue.text}'")
                                                    isInputFocused = false
                                                    focusManager.clearFocus()
                                                    viewSourceMode = false
                                                    val input = textFieldValue.text.trim()
                                                    if (input == "/" || input.equals("/agent", ignoreCase = true) || input.equals("/ai", ignoreCase = true) || input.startsWith("/si", ignoreCase = true) || input.equals("agent", ignoreCase = true)) {
                                                        viewModel.setTab(com.example.viewmodel.AppTab.SI_AGENT)
                                                    } else if (input.isNotBlank()) {
                                                        viewModel.onUserSubmitUrl(input)
                                                    }
                                                    android.util.Log.d("BrowserGateway", "Search-submit handler finished via onDone")
                                                }
                                            ),
                                            textStyle = TextStyle(
                                                fontFamily = FontFamily.SansSerif,
                                                fontSize = 14.sp,
                                                color = TextPrimary
                                            )
                                        )
                                    }
                                }

                                if (bloodGoHost != null) {
                                    AndroidView(
                                        factory = { bloodGoHost },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(40.dp)
                                            .testTag("blood_browser_chrome")
                                    )
                                } else {
                                    // Exact Kotlin fallback while Blood is unavailable or disabled.
                                    IconButton(
                                        onClick = {
                                            val input = textFieldValue.text.trim()
                                            if (input == "/" || input.equals("/agent", ignoreCase = true) ||
                                                input.equals("/ai", ignoreCase = true) ||
                                                input.startsWith("/si", ignoreCase = true) ||
                                                input.equals("agent", ignoreCase = true)
                                            ) {
                                                isInputFocused = false
                                                focusManager.clearFocus()
                                                viewModel.setTab(com.example.viewmodel.AppTab.SI_AGENT)
                                            } else if (input.isNotBlank()) {
                                                isInputFocused = false
                                                focusManager.clearFocus()
                                                viewSourceMode = false
                                                viewModel.onUserSubmitUrl(input)
                                            }
                                        },
                                        modifier = Modifier
                                            .size(width = 48.dp, height = 40.dp)
                                            .testTag("kotlin_go_fallback")
                                    ) {
                                        Text("Go", color = TextPrimary, fontSize = 13.sp)
                                    }
                                }

                                if (textFieldValue.text.isNotEmpty()) {
                                    IconButton(
                                        onClick = {
                                            viewModel.setUrlInput("")
                                            textFieldValue = androidx.compose.ui.text.input.TextFieldValue(
                                                "",
                                                selection = androidx.compose.ui.text.TextRange.Zero
                                            )
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Clear,
                                            contentDescription = "Clear input",
                                            tint = TextMuted,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.width(4.dp))
                        IconButton(
                            onClick = {
                                android.util.Log.d("BrowserGateway", "New-tab '+' handler invoked")
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                isInputFocused = false
                                focusManager.clearFocus()
                                viewModel.createNewTab()
                                android.util.Log.d("BrowserGateway", "New-tab '+' handler finished")
                            },
                            modifier = Modifier
                                .size(32.dp)
                                .testTag("new_tab_plus_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "New Tab",
                                tint = TextPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    // Compact visual feedback banner immediately under focused input
                    androidx.compose.animation.AnimatedVisibility(
                        visible = isKaspaAddress && kaspaAddressValidation != null,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        kaspaAddressValidation?.let { valResult ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp, start = 40.dp, end = 6.dp, bottom = 4.dp)
                                    .comicPanelShadow(cornerRadius = 10.dp, offsetX = 2.dp, offsetY = 2.dp)
                                    .testTag("kaspa_address_detected_banner"),
                                shape = RoundedCornerShape(10.dp),
                                color = SurfaceElevated,
                                border = androidx.compose.foundation.BorderStroke(1.5.dp, KaspaTea)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "Kaspa Valid Address",
                                            tint = KaspaTea,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Valid ${valResult.networkName} • ${valResult.addressType}",
                                            fontFamily = SpaceGroteskFamily,
                                            color = KaspaTea,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = if (valResult.checksumValid) "Checksum Verified ✓" else "Format Valid ✓",
                                        fontFamily = JetBrainsMonoFamily,
                                        color = EmeraldMesh,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // NORMAL UNFOCUSED BROWSING HEADER
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (currentResource != null) {
                            IconButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    if (webViewInstance?.canGoBack() == true) {
                                        webViewInstance?.goBack()
                                    } else {
                                        val activeTab = tabs.find { it.id == activeTabId }
                                        if (activeTab != null && activeTab.isExternal && tabs.size > 1 && activeTabId != null) {
                                            viewModel.closeTab(activeTabId!!)
                                        } else {
                                            viewModel.resetToHome()
                                        }
                                    }
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back",
                                    tint = TextPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        } else {
                            IconButton(
                                onClick = { viewModel.resetToHome() },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Home,
                                    contentDescription = "Home",
                                    tint = TextMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(4.dp))

                        // Main URL Pill Container
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = SurfaceCard,
                            border = androidx.compose.foundation.BorderStroke(
                                width = 1.75.dp,
                                color = if (isKaspaAddress) KaspaTea else ComicInkRim
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 2.dp, bottom = 3.dp)
                                .comicPanelShadow(cornerRadius = 16.dp, offsetX = 2.dp, offsetY = 3.dp)
                                .height(43.dp)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    isInputFocused = true
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Protocol Mode Indicator Icon
                                Box {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = SurfaceDark,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable { showProtocolMenu = true }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            if (isKaspaAddress) {
                                                Icon(
                                                    imageVector = Icons.Default.CheckCircle,
                                                    contentDescription = "Kaspa Valid Address",
                                                    tint = KaspaTea,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            } else {
                                                Image(
                                                    painter = painterResource(id = R.drawable.ic_kaspa_launch_square),
                                                    contentDescription = "Kaspa Protocol Logo",
                                                    modifier = Modifier
                                                        .size(20.dp)
                                                        .clip(CircleShape)
                                                )
                                            }
                                        }
                                    }

                                    DropdownMenu(
                                        expanded = showProtocolMenu,
                                        onDismissRequest = { showProtocolMenu = false },
                                        modifier = Modifier.background(SurfaceDark)
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Hybrid Verified (Auto)", color = ElectricCyan, fontSize = 12.sp) },
                                            onClick = {
                                                viewModel.setProtocol(NetworkProtocol.HYBRID_COEXISTENCE)
                                                showProtocolMenu = false
                                                viewModel.resolveUrl()
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("P2P Mesh (Zero-Trust)", color = EmeraldMesh, fontSize = 12.sp) },
                                            onClick = {
                                                viewModel.setProtocol(NetworkProtocol.DECENTRALIZED_P2P)
                                                showProtocolMenu = false
                                                viewModel.resolveUrl()
                                            }
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(6.dp))

                                Box(
                                    modifier = Modifier.weight(1f),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = if (urlInput.isBlank()) "Search or type URL" else urlInput,
                                            color = if (urlInput.isBlank()) TextMuted else TextPrimary,
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (isKaspaAddress) {
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = KaspaTea.copy(alpha = 0.2f),
                                                border = androidx.compose.foundation.BorderStroke(1.dp, KaspaTea.copy(alpha = 0.6f)),
                                                modifier = Modifier.testTag("kaspa_unfocused_address_badge")
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.CheckCircle,
                                                        contentDescription = null,
                                                        tint = KaspaTea,
                                                        modifier = Modifier.size(10.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(3.dp))
                                                    Text(
                                                        text = "Kaspa Address",
                                                        color = KaspaTea,
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.width(4.dp))

                                Row(
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (urlInput.isNotEmpty()) {
                                        IconButton(
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                if (isWebLoading) {
                                                    webViewInstance?.stopLoading()
                                                    isWebLoading = false
                                                    hasMainPageFinished = true
                                                    progressTracker.finishNavigation()
                                                    viewModel.setIsLoading(false)
                                                } else {
                                                    com.example.util.BrowserStateLog.reload("User clicked omnibar reload")
                                                    val wv = webViewInstance
                                                    val wvUrl = wv?.url.orEmpty()
                                                    val fallbackTarget = listOf(
                                                        wvUrl,
                                                        currentResource?.url.orEmpty(),
                                                        lastSuccessfulWebUrl,
                                                        urlInput
                                                    ).firstOrNull {
                                                        it.startsWith("http://", ignoreCase = true) ||
                                                            it.startsWith("https://", ignoreCase = true)
                                                    } ?: currentResource?.url?.takeIf { it.isNotBlank() } ?: urlInput

                                                    val hasCommittedHistory = wv != null && runCatching {
                                                        val history = wv.copyBackForwardList()
                                                        history.size > 0 && history.currentItem != null
                                                    }.getOrDefault(false)

                                                    if (wv == null) {
                                                        if (fallbackTarget.isNotBlank()) {
                                                            rendererCrashCount = 0
                                                            webViewRecreateKey++
                                                            viewModel.onUserSubmitUrl(fallbackTarget)
                                                        }
                                                    } else if (wvUrl.isBlank() ||
                                                        wvUrl.equals("about:blank", ignoreCase = true) ||
                                                        wvUrl.startsWith("kaspa-error://", ignoreCase = true) ||
                                                        !hasCommittedHistory
                                                    ) {
                                                        if (fallbackTarget.startsWith("http://", ignoreCase = true) ||
                                                            fallbackTarget.startsWith("https://", ignoreCase = true)
                                                        ) {
                                                            val isWebStore = fallbackTarget.contains("chromewebstore.google.com") ||
                                                                fallbackTarget.contains("chrome.google.com/webstore")
                                                            val headers = KaspaPrivacyEngine.getDesktopHeaders(
                                                                viewModel.desktopModeEnabled.value || isWebStore,
                                                                defaultDeviceUa
                                                            )
                                                            hasMainPageFinished = false
                                                            isWebLoading = true
                                                            pageNavStartMs = android.os.SystemClock.elapsedRealtime()
                                                            progressTracker.startNavigation(fallbackTarget, sessionId = navigationSessionId, forceRestart = true)
                                                            com.example.util.WebViewSingleLoadGuard.markDispatched(wv, navigationSessionId, fallbackTarget)
                                                            wv.tag = Pair(fallbackTarget, navigationSessionId)
                                                            wv.stopLoading()
                                                            wv.loadUrl(fallbackTarget, headers)
                                                        } else if (fallbackTarget.isNotBlank()) {
                                                            viewModel.onUserSubmitUrl(fallbackTarget)
                                                        }
                                                    } else {
                                                        hasMainPageFinished = false
                                                        isWebLoading = true
                                                        pageNavStartMs = android.os.SystemClock.elapsedRealtime()
                                                        progressTracker.startNavigation(wvUrl, sessionId = navigationSessionId, forceRestart = true)
                                                        wv.reload()
                                                    }
                                                }
                                            },
                                            modifier = Modifier.size(26.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isWebLoading) Icons.Default.Close else Icons.Default.Refresh,
                                                contentDescription = if (isWebLoading) "Stop Loading" else "Reload",
                                                tint = if (isWebLoading) ElectricCyan else TextMuted,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.width(4.dp))

                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                viewModel.createNewTab()
                            },
                            modifier = Modifier
                                .size(32.dp)
                                .testTag("new_tab_plus_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "New Tab",
                                tint = TextPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(4.dp))

                        BrowserTabSwitcherButton(
                            tabCount = if (tabs.isEmpty()) 1 else tabs.size,
                            onClick = { showTabSwitcher = true },
                            tint = TextPrimary,
                            testTag = "tab_switcher_square_button"
                        )

                        Spacer(modifier = Modifier.width(4.dp))

                        ComicIconBadgeButton(
                            onClick = {
                                viewModel.setTab(com.example.viewmodel.AppTab.KASPA_WALLET)
                            },
                            containerColor = SurfaceCard,
                            borderColor = KaspaTea,
                            cornerRadius = 11.dp,
                            sizeDp = 34.dp,
                            modifier = Modifier.testTag("quick_wallet_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccountBalanceWallet,
                                contentDescription = "Open Wallet",
                                tint = KaspaTea,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(2.dp))

                        Box(contentAlignment = Alignment.TopEnd) {
                            if (currentResource != null) {
                                IconButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        showBrowserMenu = true
                                    },
                                    modifier = Modifier
                                        .sizeIn(minWidth = 36.dp, minHeight = 40.dp)
                                        .testTag("three_dots_menu_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = "More Options",
                                        tint = TextPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            
                            ScrollableThreeDotsMenu(
                                expanded = showBrowserMenu,
                                onDismissRequest = { showBrowserMenu = false },
                                maxMenuHeight = 740.dp,
                                offset = androidx.compose.ui.unit.DpOffset(x = 0.dp, y = 4.dp),
                                scrollState = browserMenuScrollState,
                                border = androidx.compose.foundation.BorderStroke(1.75.dp, ComicInkRim),
                                modifier = Modifier.testTag("three_dots_menu_popup")
                            ) {
                                if (urlInput.isNotEmpty()) {
                                    val isBookmarked = remember(urlInput, bookmarks) {
                                        bookmarks.any { it.url == urlInput }
                                    }
                                    DropdownMenuItem(
                                        text = { Text(if (isBookmarked) "Remove Bookmark" else "Bookmark Page", color = TextPrimary) },
                                        leadingIcon = { Icon(if (isBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder, contentDescription = null, tint = ElectricCyan) },
                                        onClick = {
                                            showBrowserMenu = false
                                            viewModel.toggleBookmark(urlInput, currentResource?.title ?: urlInput)
                                        }
                                    )
                                    HorizontalDivider(color = SurfaceCardBorder, modifier = Modifier.padding(vertical = 4.dp))
                                }
                                DropdownMenuItem(
                                    text = { Text("New Tab", color = TextPrimary) },
                                    leadingIcon = { Icon(Icons.Default.Add, contentDescription = null, tint = ElectricCyan) },
                                    onClick = {
                                        android.util.Log.d("BrowserMenu", "New Tab clicked")
                                        showBrowserMenu = false
                                        viewModel.createNewTab()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Find in Page", color = TextPrimary) },
                                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextMuted) },
                                    onClick = {
                                        showFindInPage = true
                                        showBrowserMenu = false
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Dev Console", color = TextPrimary) },
                                    leadingIcon = { Icon(Icons.Default.Code, contentDescription = null, tint = ElectricCyan) },
                                    onClick = {
                                        showBrowserMenu = false
                                        openDevConsole()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Desktop site", color = TextPrimary) },
                                    leadingIcon = { Icon(Icons.Default.OpenInBrowser, contentDescription = null, tint = if (desktopModeEnabled) ElectricCyan else TextMuted) },
                                    trailingIcon = {
                                        Checkbox(
                                            checked = desktopModeEnabled,
                                            onCheckedChange = null,
                                            colors = CheckboxDefaults.colors(
                                                checkedColor = ElectricCyan,
                                                checkmarkColor = Color.Black,
                                                uncheckedColor = TextMuted
                                            )
                                        )
                                    },
                                    onClick = {
                                        showBrowserMenu = false
                                        applyDesktopModeAndReload(!desktopModeEnabled)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Share Page", color = TextPrimary) },
                                    leadingIcon = { Icon(Icons.Default.Share, contentDescription = null, tint = TextMuted) },
                                    onClick = {
                                        showBrowserMenu = false
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, urlInput)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "Share URL"))
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Add to device", color = TextPrimary) },
                                    leadingIcon = { Icon(Icons.Default.InstallMobile, contentDescription = null, tint = ElectricCyan) },
                                    onClick = {
                                        showBrowserMenu = false
                                        showInstallSheet = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (isReaderMode) "Exit Reader Mode" else "Reader Mode", color = TextPrimary) },
                                    leadingIcon = { Icon(if (isReaderMode) Icons.Default.Close else Icons.AutoMirrored.Filled.Article, contentDescription = null, tint = ElectricCyan) },
                                    onClick = {
                                        showBrowserMenu = false
                                        toggleReaderMode()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (isPageTranslated) "Page Translator (Active)" else "Translate Page", color = TextPrimary) },
                                    leadingIcon = { Icon(Icons.Default.Translate, contentDescription = "Translate Page", tint = if (isPageTranslated) KaspaTea else ElectricCyan) },
                                    onClick = {
                                        showBrowserMenu = false
                                        showTranslateBar = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Si Agent", color = TextPrimary) },
                                    leadingIcon = { Icon(Icons.Default.SmartToy, contentDescription = "Si Agent", tint = KaspaTea) },
                                    onClick = {
                                        showBrowserMenu = false
                                        viewModel.setTab(com.example.viewmodel.AppTab.SI_AGENT)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Customize Background", color = TextPrimary) },
                                    leadingIcon = { Icon(Icons.Default.Palette, contentDescription = null, tint = ElectricCyan) },
                                    onClick = {
                                        showBrowserMenu = false
                                        showThemeDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Offline Game's", color = TextPrimary) },
                                    leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null, tint = KaspaTea) },
                                    onClick = {
                                        showBrowserMenu = false
                                        viewModel.onUserSubmitUrl("kaspa://offline-game")
                                    }
                                )
                                 HorizontalDivider(color = SurfaceCardBorder, modifier = Modifier.padding(vertical = 4.dp))
                                DropdownMenuItem(
                                    text = { Text("Kaspa Wallet", color = TextPrimary) },
                                    leadingIcon = { Icon(Icons.Default.AccountBalanceWallet, contentDescription = null, tint = KaspaTea) },
                                    onClick = {
                                        showBrowserMenu = false
                                        viewModel.setTab(com.example.viewmodel.AppTab.KASPA_WALLET)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Network (Mesh Radar)", color = TextPrimary) },
                                    leadingIcon = { Icon(Icons.Default.Hub, contentDescription = null, tint = ElectricCyan) },
                                    onClick = {
                                        showBrowserMenu = false
                                        viewModel.setTab(com.example.viewmodel.AppTab.MESH_RADAR)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Passwords & Passkeys", color = TextPrimary) },
                                    leadingIcon = { Icon(Icons.Default.Key, contentDescription = null, tint = ElectricCyan) },
                                    onClick = {
                                        showBrowserMenu = false
                                        viewModel.setShowPasswordVaultSheet(true)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Passkey Diagnostics", color = TextPrimary) },
                                    leadingIcon = { Icon(Icons.Default.Fingerprint, contentDescription = null, tint = EmeraldMesh) },
                                    onClick = {
                                        showBrowserMenu = false
                                        viewModel.setShowWebAuthnRpIdDialog(true)
                                    }
                                )
                                val activeHttpUrl = (webViewInstance?.url ?: urlInput).takeIf {
                                    it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
                                }
                                if (activeHttpUrl != null) {
                                    DropdownMenuItem(
                                        text = { Text("Open in Custom Tab", color = TextPrimary) },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, tint = ElectricCyan) },
                                        onClick = {
                                            showBrowserMenu = false
                                            com.example.engine.BrowserEngineManager.openInCustomTab(context, activeHttpUrl)
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Settings & Traffic Audit", color = TextPrimary) },
                                    leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null, tint = ElectricCyan) },
                                    onClick = {
                                        showBrowserMenu = false
                                        viewModel.setTab(com.example.viewmodel.AppTab.TRAFFIC_AUDIT)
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
                                            if (updateStatus is com.example.model.UpdateStatus.Available) {
                                                Surface(
                                                    shape = RoundedCornerShape(4.dp),
                                                    color = KaspaTea.copy(alpha = 0.2f)
                                                ) {
                                                    Text(
                                                        text = "NEW",
                                                        fontSize = 9.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = KaspaTea,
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
                                            tint = if (updateStatus is com.example.model.UpdateStatus.Available) KaspaTea else ElectricCyan
                                        )
                                    },
                                    onClick = {
                                        android.util.Log.d("BrowserMenu", "Update Zone clicked")
                                        showBrowserMenu = false
                                        viewModel.setTab(com.example.viewmodel.AppTab.TRAFFIC_AUDIT)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Library (History & Bookmarks)", color = TextPrimary) },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.LibraryBooks, contentDescription = null, tint = ElectricCyan) },
                                    onClick = {
                                        showBrowserMenu = false
                                        viewModel.setTab(com.example.viewmodel.AppTab.LIBRARY)
                                    }
                                )
                            }
                        }
                    }
                }

                if (showProviderDiagnostics) {
                    androidx.compose.ui.window.Dialog(onDismissRequest = { showProviderDiagnostics = false }) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = SurfaceCard,
                            modifier = Modifier.fillMaxWidth().padding(8.dp)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Kaspa Dev Console", color = TextPrimary, fontWeight = FontWeight.Bold)
                                    TextButton(onClick = { showProviderDiagnostics = false }) { Text("Close", color = TextMuted) }
                                }
                                Text(
                                    "Inspect console output, evaluate JavaScript, and view page diagnostics. JavaScript runs in this page context; only run code you trust.",
                                    color = TextSecondary, fontSize = 12.sp
                                )
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf("Console", "Evaluate", "Elements", "Network", "Page", "Diagnostics", "Full DevTools").forEachIndexed { index, label ->
                                        val selected = selectedDevTab == index
                                        Text(
                                            text = label,
                                            color = if (selected) Color.Black else TextPrimary,
                                            fontSize = 12.sp,
                                            modifier = Modifier
                                                .background(if (selected) ElectricCyan else SurfaceDark, RoundedCornerShape(8.dp))
                                                .clickable { selectedDevTab = index }
                                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                                Surface(
                                    color = SurfaceDark,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().height(280.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)
                                    ) {
                                        when (selectedDevTab) {
                                            0 -> {
                                                val visibleLogs = consoleLogs.filter { line ->
                                                    when (consoleFilter) {
                                                        "Errors" -> line.startsWith("[ERROR]")
                                                        "Warnings" -> line.startsWith("[WARN]")
                                                        "Info" -> line.startsWith("[INFO]") || line.startsWith("[LOG]") || line.startsWith("[DEBUG]")
                                                        else -> true
                                                    }
                                                }
                                                if (visibleLogs.isEmpty()) {
                                                    Text("(no matching console messages)", color = TextSecondary, fontSize = 12.sp)
                                                } else {
                                                    visibleLogs.forEach { line ->
                                                        val lineColor = when {
                                                            line.startsWith("[ERROR]") -> Color(0xFFFF6B6B)
                                                            line.startsWith("[WARN]") -> Color(0xFFFFC857)
                                                            else -> TextPrimary
                                                        }
                                                        Text(line, color = lineColor, fontSize = 12.sp)
                                                        Spacer(Modifier.height(4.dp))
                                                    }
                                                }
                                            }
                                            1 -> Text(if (evalResult.isBlank()) "Enter an expression and tap Run." else evalResult, color = TextPrimary, fontSize = 12.sp)
                                            2 -> Text(
                                                "DOM snapshot\\n\\n" + domSnapshotText,
                                                color = TextPrimary,
                                                fontSize = 12.sp
                                            )
                                            3 -> Text(
                                                "Network resource timing\\n\\n" + networkInfoText +
                                                    "\\n\\nFor full request/response headers, status codes, request blocking and initiator stacks, use Chromium DevTools Protocol (Full DevTools).",
                                                color = TextPrimary,
                                                fontSize = 12.sp
                                            )
                                            4 -> Text(if (pageInfoText.isBlank()) "Loading page info…" else pageInfoText, color = TextPrimary, fontSize = 12.sp)
                                            5 -> Text(providerDiagnosticsText, color = TextPrimary, fontSize = 12.sp)
                                            else -> Text(
                                                "Full Chromium DevTools\\n\\n" +
                                                    if (android.os.Build.VERSION.SDK_INT >= 24 && com.example.BuildConfig.DEBUG) {
                                                        "Available in this debug build through Chrome DevTools Protocol.\\n\\n" +
                                                        "1. Connect this Android device to a computer with USB debugging enabled.\\n" +
                                                        "2. Install/open Google Chrome on the computer.\\n" +
                                                        "3. Visit chrome://inspect/#devices and enable Discover USB devices.\\n" +
                                                        "4. Find Kazium's WebView and choose Inspect.\\n\\n" +
                                                        "This opens the actual Chromium DevTools frontend with Elements, Network, Sources, breakpoints, stepping, Console and Performance panels. Keep USB debugging trusted and disconnect when finished."
                                                    } else {
                                                        "Remote WebView debugging is disabled in release builds. Install a debuggable build to use chrome://inspect. The in-app console remains available."
                                                    },
                                                color = TextPrimary,
                                                fontSize = 12.sp
                                            )
                                        }
                                    }
                                }
                                if (selectedDevTab == 1) {
                                    BasicTextField(
                                        value = evalInput,
                                        onValueChange = { evalInput = it },
                                        textStyle = TextStyle(color = TextPrimary, fontSize = 14.sp),
                                        cursorBrush = SolidColor(ElectricCyan),
                                        modifier = Modifier.fillMaxWidth()
                                            .background(SurfaceDark, RoundedCornerShape(8.dp)).padding(10.dp),
                                        decorationBox = { inner ->
                                            if (evalInput.isEmpty()) Text("document.title", color = TextMuted, fontSize = 14.sp)
                                            inner()
                                        }
                                    )
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    when (selectedDevTab) {
                                        0 -> {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                listOf("All", "Errors", "Warnings", "Info").forEach { filter ->
                                                    TextButton(onClick = { consoleFilter = filter }) {
                                                        Text(filter, color = if (consoleFilter == filter) ElectricCyan else TextMuted, fontSize = 11.sp)
                                                    }
                                                }
                                                TextButton(onClick = { consoleLogs = emptyList() }) { Text("Clear", color = ElectricCyan) }
                                                TextButton(onClick = { pullConsoleLogs() }) { Text("Refresh", color = ElectricCyan) }
                                            }
                                        }
                                        1 -> TextButton(onClick = { evaluateInPage(evalInput) }) { Text("Run", color = ElectricCyan) }
                                        2 -> TextButton(onClick = { refreshDomSnapshot() }) { Text("Refresh", color = ElectricCyan) }
                                        3 -> TextButton(onClick = { refreshNetworkResources() }) { Text("Refresh", color = ElectricCyan) }
                                        4 -> TextButton(onClick = { refreshPageInfo() }) { Text("Refresh", color = ElectricCyan) }
                                        5 -> TextButton(onClick = { refreshProviderDiagnostics() }) { Text("Refresh", color = ElectricCyan) }
                                        else -> TextButton(onClick = {}) { Text("USB / Chrome required", color = TextMuted) }
                                    }
                                }
                            }
                        }
                    }
                }

                // Find in Page Bar
                if (showFindInPage) {
                    FindInPageBar(
                        query = findInPageQuery,
                        onQueryChange = { 
                            findInPageQuery = it
                            webViewInstance?.findAllAsync(it)
                        },
                        onNext = { webViewInstance?.findNext(true) },
                        onPrevious = { webViewInstance?.findNext(false) },
                        onClose = { 
                            showFindInPage = false
                            findInPageQuery = ""
                            webViewInstance?.clearMatches()
                        }
                    )
                }

                // Reader Mode Active Header Controls
                AnimatedVisibility(
                    visible = isReaderMode,
                    enter = fadeIn() + slideInVertically(),
                    exit = fadeOut() + slideOutVertically()
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = SurfaceCard,
                        border = androidx.compose.foundation.BorderStroke(1.dp, SurfaceCardBorder)
                    ) {
                        Row(
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Article,
                                    contentDescription = null,
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Reader View", color = ElectricCyan, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                IconButton(
                                    onClick = {
                                        if (readerFontSize > 12) {
                                            readerFontSize -= 2
                                            themePrefs.edit().putInt("reader_font_size", readerFontSize).apply()
                                            val html = com.example.network.KaspaReaderMode.getReaderHtml(
                                                readerTitle, readerContent, readerLeadImage, "dark", readerFontSize
                                            )
                                            webViewInstance?.loadDataWithBaseURL(urlInput, html, "text/html", "UTF-8", null)
                                        }
                                    },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Text("A-", color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }

                                IconButton(
                                    onClick = {
                                        if (readerFontSize < 34) {
                                            readerFontSize += 2
                                            themePrefs.edit().putInt("reader_font_size", readerFontSize).apply()
                                            val html = com.example.network.KaspaReaderMode.getReaderHtml(
                                                readerTitle, readerContent, readerLeadImage, "dark", readerFontSize
                                            )
                                            webViewInstance?.loadDataWithBaseURL(urlInput, html, "text/html", "UTF-8", null)
                                        }
                                    },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Text("A+", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }

                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = SurfaceDark,
                                    border = androidx.compose.foundation.BorderStroke(1.dp, SurfaceCardBorder),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            toggleReaderMode()
                                        }
                                ) {
                                    Text(
                                        text = "Exit",
                                        color = TextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // BROWSER VIEWPORT: Full-Screen in-app rendering
        val resource = currentResource
        Box(
            modifier = Modifier
                .fillMaxSize()
                .weight(1f)
                .then(if (resource != null) Modifier.navigationBarsPadding() else Modifier)
                .then(backgroundModifier)
        ) {

            if (resource == null) {
                // Redesigned Kaspa Browser Home Screen matching reference design
                BrowserHomeScreen(
                    pinnedContents = pinnedContents,
                    viewModel = viewModel,
                    onNavigate = { url ->
                        viewSourceMode = false
                        viewModel.onUserSubmitUrl(url)
                    },

                    onOpenShield = { showSecuritySheet = true },
                    onOpenSettings = { viewModel.setTab(com.example.viewmodel.AppTab.TRAFFIC_AUDIT) },
                    onOpenBookmarks = { viewModel.setTab(com.example.viewmodel.AppTab.LIBRARY) },
                    onOpenHistory = { viewModel.setTab(com.example.viewmodel.AppTab.LIBRARY) },
                    onSelectTab = { appTab -> viewModel.setTab(appTab) },
                    onOpenBrowser = { isInputFocused = true },
                    onOpenNewTab = { viewModel.createNewTab() },
                    onOpenDevConsole = {
                        openDevConsole()
                    },
                    onToggleDesktopMode = {
                        applyDesktopModeAndReload(!desktopModeEnabled)
                    },
                    onOpenInstallSheet = { showInstallSheet = true },
                    onToggleReaderMode = { toggleReaderMode() },
                    onOpenTranslate = { showTranslateBar = true },
                    onOpenThemeDialog = { showThemeDialog = true },
                    onToggleBookmark = {
                        val targetUrl = urlInput.ifBlank { "https://kaspa.org" }
                        viewModel.toggleBookmark(targetUrl, currentResource?.title ?: "Kaspa Browser")
                    },
                    isBookmarked = bookmarks.any { it.url == (urlInput.ifBlank { "https://kaspa.org" }) },
                    desktopModeEnabled = desktopModeEnabled,
                    isReaderMode = isReaderMode,
                    isPageTranslated = isPageTranslated,
                    hasUpdateAvailable = updateStatus is com.example.model.UpdateStatus.Available,
                    onOpenTabSwitcher = { showTabSwitcher = true },
                    tabCount = tabs.size.coerceAtLeast(1)
                ).also {
                    bloodGoHost?.publishNewsItems(bloodNewsItems)
                }
            } else if (isOfflineArcade) {
                androidx.compose.runtime.DisposableEffect(Unit) {
                    if (!backgroundPlaybackEnabled) {
                        viewModel.webViewTabManager.pauseAllTabs()
                    }
                    onDispose {
                        activeTabId?.let { tid ->
                            viewModel.webViewTabManager.resumeTab(tid)
                        }
                    }
                }
                OfflineArcadeScreen(
                    onBackHome = { viewModel.resetToHome() },
                    modifier = Modifier.fillMaxSize()
                )
            } else if (isHtml && !viewSourceMode) {
                // IN-APP WEB VIEW: Renders full web pages inside its own dedicated isolated container!
                androidx.compose.runtime.key(activeTabId, webViewRecreateKey) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clipToBounds()
                    ) {
                        AndroidView(
                            factory = { ctx ->
                        val browserBgColor = currentBgColor.toArgb()

                        BrowserSwipeRefreshLayout(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            setBackgroundColor(browserBgColor)
                            setColorSchemeColors(
                                android.graphics.Color.parseColor("#00E5FF"),
                                android.graphics.Color.parseColor("#10B981")
                            )
                            setProgressBackgroundColorSchemeColor(android.graphics.Color.parseColor("#131B2E"))

                            val currentTabId = activeTabId ?: tabs.firstOrNull()?.id ?: "default_tab"
                            val currentTab = tabs.find { it.id == currentTabId }
                            val savedBundle = com.example.util.BrowserTabWebViewManager.byteArrayToBundle(currentTab?.webViewState)

                            val (webView, isNewlyCreated) = viewModel.webViewTabManager.getOrCreateWebView(
                                tabId = currentTabId,
                                context = ctx,
                                savedStateBundle = savedBundle,
                                isIncognito = viewModel.incognitoMode.value
                            ) { newWv ->
                                com.example.engine.BrowserEngineManager.assignProfileForTab(
                                    newWv,
                                    viewModel.incognitoMode.value
                                )
                                newWv.apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                setLayerType(android.view.View.LAYER_TYPE_NONE, null)
                                setInitialScale(0)
                                overScrollMode = android.view.View.OVER_SCROLL_IF_CONTENT_SCROLLS
                                isNestedScrollingEnabled = false
                                 setOnScrollChangeListener { _, scrollX, scrollY, _, _ ->
                                     viewModel.updateTabScroll(currentTabId, scrollX, scrollY)
                                 }
                                isHapticFeedbackEnabled = true
                                isVerticalScrollBarEnabled = true
                                isHorizontalScrollBarEnabled = true
                                scrollBarStyle = android.view.View.SCROLLBARS_INSIDE_OVERLAY
                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                    setRendererPriorityPolicy(android.webkit.WebView.RENDERER_PRIORITY_IMPORTANT, false)
                                }
                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                                webViewRenderProcessClient = object : android.webkit.WebViewRenderProcessClient() {
                                    override fun onRenderProcessUnresponsive(view: WebView, renderer: android.webkit.WebViewRenderProcess?) {
                                        android.util.Log.d("BrowserGatewayScreen", "Chromium render process busy - continuing native render")
                                    }

                                    override fun onRenderProcessResponsive(view: WebView, renderer: android.webkit.WebViewRenderProcess?) {
                                        android.util.Log.d("BrowserGatewayScreen", "Chromium render process responsive")
                                    }
                                }
                            }
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                mediaPlaybackRequiresUserGesture = false
                                setGeolocationEnabled(false)
                                allowFileAccess = false
                                allowContentAccess = false
                                @Suppress("DEPRECATION")
                                allowFileAccessFromFileURLs = false
                                @Suppress("DEPRECATION")
                                allowUniversalAccessFromFileURLs = false
                                setSupportZoom(true)
                                builtInZoomControls = true
                                displayZoomControls = false
                                textZoom = 100
                                javaScriptCanOpenWindowsAutomatically = false
                                setSupportMultipleWindows(true)
                                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW

                                // Dynamic theme rendering based on system theme is disabled to allow sites to render their own CSS
                                // FORCE_DARK and ALGORITHMIC_DARKENING removed to prevent "black page" issues.
                                
                                // Native FIDO2 / WebAuthn Passkeys support via AndroidX Webkit (FOR_BROWSER)
                                com.example.util.KaspaWebViewConfigurator.applyWebAuthenticationSupport(this, webAuthEnabled)
                                com.example.util.KaspaWebViewConfigurator.applyKazviewSettings(this)

                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                    safeBrowsingEnabled = true
                                }
                                layoutAlgorithm = WebSettings.LayoutAlgorithm.NORMAL
                                // Match Chrome's initial overview fit for the 980px desktop viewport.
                                // User zoom remains enabled; the mobile viewport is restored by the
                                // browser-owned viewport script when desktop mode is disabled.
                                useWideViewPort = true
                                loadWithOverviewMode = true
                                setInitialScale(0)
                                cacheMode = WebSettings.LOAD_DEFAULT
                                loadsImagesAutomatically = true
                                blockNetworkImage = false
                                blockNetworkLoads = false
                                KaspaPrivacyEngine.applyUserAgentAndMetadata(this, desktopModeEnabled, defaultDeviceUa)
                            }

                            // Install a replaceable document-start script tied to the persisted mode.
                            installBrowserDesktopViewportAtDocumentStart(
                                this,
                                viewModel.desktopModeEnabled.value
                            )
                            KaspaPrivacyEngine.installPrivacyShieldAtDocumentStart(
                                webView = this,
                                isDesktop = viewModel.desktopModeEnabled.value,
                                baseUa = defaultDeviceUa,
                                safeGpuMode = !KaspaPrivacyEngine.isDrmRendernodeAvailable || rendererCrashCount > 0
                            )

                            com.example.dapp.EvmDappBridge.install(
                                context = ctx,
                                webView = this,
                                viewModel = viewModel
                            )

                            // Long-press context menu for links and images (Chrome-style Hub trigger)
                            setOnLongClickListener { v ->
                                val wv = v as? WebView
                                val result = wv?.hitTestResult
                                if (result != null) {
                                    val type = result.type
                                    val extra = result.extra
                                    val isImg = type == WebView.HitTestResult.IMAGE_TYPE || type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
                                    
                                    if (type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
                                        // For linked image, fetch both link and image URL asynchronously via hit test message
                                        val message = android.os.Handler(android.os.Looper.getMainLooper()).obtainMessage()
                                        message.target = object : android.os.Handler(android.os.Looper.getMainLooper()) {
                                            override fun handleMessage(msg: android.os.Message) {
                                                val src = msg.data.getString("src")
                                                val url = msg.data.getString("url")
                                                val title = msg.data.getString("title")
                                                longPressedImageUrl = if (!src.isNullOrBlank()) src else extra
                                                longPressedLinkUrl = if (!url.isNullOrBlank()) url else null
                                                longPressedImageTitle = if (!title.isNullOrBlank()) title else null
                                                isLongPressedImage = true
                                                showLinkContextMenu = true
                                            }
                                        }
                                        wv.requestFocusNodeHref(message)
                                        return@setOnLongClickListener true
                                    } else if (type == WebView.HitTestResult.IMAGE_TYPE && !extra.isNullOrBlank()) {
                                        longPressedImageUrl = extra
                                        longPressedLinkUrl = null
                                        longPressedImageTitle = null
                                        isLongPressedImage = true
                                        showLinkContextMenu = true
                                        return@setOnLongClickListener true
                                    } else if (!extra.isNullOrBlank() && (
                                        type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                                        type == WebView.HitTestResult.GEO_TYPE ||
                                        type == WebView.HitTestResult.EMAIL_TYPE ||
                                        type == WebView.HitTestResult.PHONE_TYPE
                                    )) {
                                        longPressedImageUrl = null
                                        longPressedLinkUrl = extra
                                        longPressedImageTitle = null
                                        isLongPressedImage = false
                                        showLinkContextMenu = true
                                        return@setOnLongClickListener true
                                    }
                                }
                                false
                            }

                            // Touch & Gesture navigation (Edge-only swipe Back/Forward so in-game swipes are never interrupted)
                            val wv = this
                            val edgeThresholdPx = 48f * ctx.resources.displayMetrics.density
                            val gestureDetector = android.view.GestureDetector(ctx, object : android.view.GestureDetector.SimpleOnGestureListener() {
                                override fun onFling(e1: android.view.MotionEvent?, e2: android.view.MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                                    if (e1 == null) return false
                                    val deltaX = e2.x - e1.x
                                    val deltaY = e2.y - e1.y
                                    val viewWidth = wv.width
                                    val fromLeftEdge = e1.x <= edgeThresholdPx
                                    val fromRightEdge = viewWidth > 0 && e1.x >= (viewWidth - edgeThresholdPx)
                                    if (Math.abs(deltaX) > Math.abs(deltaY) && Math.abs(deltaX) > 150 && Math.abs(velocityX) > 150) {
                                        if (deltaX > 0 && fromLeftEdge) {
                                            if (canGoBack()) {
                                                goBack()
                                                return true
                                            }
                                        } else if (deltaX < 0 && fromRightEdge) {
                                            if (canGoForward()) {
                                                goForward()
                                                return true
                                            }
                                        }
                                    }
                                    return false
                                }
                            })
                            @android.annotation.SuppressLint("ClickableViewAccessibility")
                            setOnTouchListener { _, event ->
                                gestureDetector.onTouchEvent(event)
                                false
                            }

                            android.webkit.CookieManager.getInstance().apply {
                                setAcceptCookie(true)
                                setAcceptThirdPartyCookies(wv, thirdPartyCookies)
                            }
                            setBackgroundColor(browserBgColor)
                            isHapticFeedbackEnabled = true

                            fun handleDeepLinkOrNavigate(targetWv: WebView?, rawUrl: String, hasGesture: Boolean): Boolean {
                                val targetView = targetWv ?: wv
                                val targetCtx = targetView?.context ?: context
                                val cleanUrl = com.example.network.DomainConstants.normalizeKaspaScheme(rawUrl)
                                val currentPageUrl = targetView?.url ?: viewModel.currentResource.value?.url ?: viewModel.urlInput.value
                                val currentHost = runCatching { Uri.parse(currentPageUrl).host?.lowercase() }.getOrNull() ?: ""
                                val targetUri = runCatching { Uri.parse(cleanUrl) }.getOrNull()
                                val targetHost = targetUri?.host?.lowercase() ?: ""
                                val targetPath = targetUri?.path?.lowercase() ?: ""
                                val targetScheme = targetUri?.scheme?.lowercase() ?: ""
                                
                                val isDownloadableMediaOrFile = isDirectDownloadableUrl(cleanUrl)

                                if (isDownloadableMediaOrFile) {
                                    if (!enableDownloads) {
                                        viewModel.setStatusMessage("Downloads are disabled in Settings")
                                        return true
                                    }
                                    val now = System.currentTimeMillis()
                                    if (cleanUrl != lastDownloadedUrl || (now - lastDownloadTimestamp >= 4000L)) {
                                        lastDownloadedUrl = cleanUrl
                                        lastDownloadTimestamp = now
                                        val filename = android.webkit.URLUtil.guessFileName(cleanUrl, null, null)
                                        val downloadId = System.currentTimeMillis()
                                        val cookies = try {
                                            android.webkit.CookieManager.getInstance().getCookie(cleanUrl)
                                        } catch (_: Exception) {
                                            null
                                        }
                                        val userAgent = try { targetView?.settings?.userAgentString } catch (_: Exception) { null }
                                        val referer = try { targetView?.url } catch (_: Exception) { null }
                                        viewModel.addDownload(downloadId, filename, cleanUrl)
                                        viewModel.startDownload(context, downloadId, cleanUrl, filename, cookies, userAgent, referer)
                                        viewModel.setStatusMessage("Download started: $filename")
                                        android.widget.Toast.makeText(context, "Downloading $filename", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                    return true
                                }

                                if (cleanUrl.startsWith("otpauth://", ignoreCase = true)) {
                                    viewModel.importOtpAuthUri(
                                        rawUri = cleanUrl,
                                        siteUrl = targetView?.url
                                    )
                                    return true
                                }

                                if (cleanUrl.startsWith("kaspa-action://arcade", ignoreCase = true) ||
                                    cleanUrl.startsWith("kaspa-action://play-offline", ignoreCase = true)
                                ) {
                                    viewModel.onUserSubmitUrl("kaspa://offline-game")
                                    return true
                                }

                                return if (cleanUrl.startsWith("ipfs://", ignoreCase = true) ||
                                    cleanUrl.startsWith("mesh://", ignoreCase = true) ||
                                    cleanUrl.startsWith("dweb://", ignoreCase = true) ||
                                    cleanUrl.startsWith("p2p://", ignoreCase = true) ||
                                    cleanUrl.startsWith("kas://", ignoreCase = true) ||
                                    cleanUrl.startsWith("kaspa://", ignoreCase = true) ||
                                    cleanUrl.startsWith("dnet://", ignoreCase = true) ||
                                    cleanUrl.startsWith("kns://", ignoreCase = true) ||
                                    cleanUrl.startsWith("hyper://", ignoreCase = true)
                                ) {
                                    viewModel.resolveUrl(cleanUrl)
                                    true
                                } else if (!hasGesture && (
                                    cleanUrl.startsWith("market://", ignoreCase = true) ||
                                    targetHost.contains("play.google.com") ||
                                    targetHost.contains("apps.apple.com") ||
                                    targetHost.contains("itunes.apple.com") ||
                                    targetHost.contains("onelink.me") ||
                                    targetHost.contains("adjust.com") ||
                                    targetHost.contains("smart.link") ||
                                    targetHost.contains("branch.io") ||
                                    targetHost.contains("app.link")
                                )) {
                                    // Suppress non-gesture background redirects attempting to force store downloads or install trackers
                                    true
                                } else {
                                    com.example.network.NativeIntentRoutingEngine.routeUrl(
                                        context = targetCtx,
                                        rawUrl = cleanUrl,
                                        hasUserGesture = hasGesture,
                                        onFallbackWebUrl = { fallbackUrl ->
                                            viewModel.setUrlInput(fallbackUrl)
                                            targetView?.loadUrl(fallbackUrl)
                                        }
                                    )
                                }
                            }

                            webChromeClient = object : WebChromeClient() {
                                override fun onConsoleMessage(message: android.webkit.ConsoleMessage): Boolean {
                                    val level = when (message.messageLevel()) {
                                        android.webkit.ConsoleMessage.MessageLevel.ERROR -> "ERROR"
                                        android.webkit.ConsoleMessage.MessageLevel.WARNING -> "WARN"
                                        android.webkit.ConsoleMessage.MessageLevel.TIP -> "INFO"
                                        android.webkit.ConsoleMessage.MessageLevel.LOG -> "LOG"
                                        android.webkit.ConsoleMessage.MessageLevel.DEBUG -> "DEBUG"
                                    }
                                    val source = message.sourceId().substringAfterLast('/').ifBlank { message.sourceId() }
                                    val entry = "[$level] $source:${message.lineNumber()} — ${message.message()}"
                                    consoleLogs = (consoleLogs + entry).takeLast(500)
                                    return true
                                }

                                override fun onJsAlert(
                                    view: WebView?,
                                    url: String?,
                                    message: String?,
                                    result: android.webkit.JsResult?
                                ): Boolean {
                                    jsAlertMessage = message
                                    jsAlertResult = result
                                    return true
                                }

                                override fun onJsConfirm(
                                    view: WebView?,
                                    url: String?,
                                    message: String?,
                                    result: android.webkit.JsResult?
                                ): Boolean {
                                    jsConfirmMessage = message
                                    jsConfirmResult = result
                                    return true
                                }

                                override fun onJsPrompt(
                                    view: WebView?,
                                    url: String?,
                                    message: String?,
                                    defaultValue: String?,
                                    result: android.webkit.JsPromptResult?
                                ): Boolean {
                                    jsPromptMessage = message
                                    jsPromptDefaultValue = defaultValue ?: ""
                                    jsPromptInputText = defaultValue ?: ""
                                    jsPromptResult = result
                                    return true
                                }

                                override fun onJsBeforeUnload(
                                    view: WebView?,
                                    url: String?,
                                    message: String?,
                                    result: android.webkit.JsResult?
                                ): Boolean {
                                    result?.confirm()
                                    return true
                                }

                                override fun onGeolocationPermissionsShowPrompt(
                                    origin: String?,
                                    callback: android.webkit.GeolocationPermissions.Callback?
                                ) {
                                    if (viewModel.isPrivacyRelayEnabled.value) {
                                        // Hardware GPS Isolation: Zero device coordinates or sensor leakage to websites
                                        callback?.invoke(origin, false, false)
                                    } else {
                                        pendingGeoOrigin = origin
                                        pendingGeoCallback = callback
                                    }
                                }
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    val viewUrl = view?.url
                                    if (view != null && view === activeTabId?.let { viewModel.webViewTabManager.getWebView(it) } && !isInputFocused) {
                                        bloodGoHost?.publishBrowserUrl(viewUrl.orEmpty())
                                    }
                                    val pendingTarget = progressTracker.state.value.activeUrl ?: currentResource?.url
                                    if (newProgress >= 100) {
                                        val completed = progressTracker.finishNavigationIfMatches(
                                            finishedUrl = viewUrl,
                                            webViewCurrentUrl = viewUrl,
                                            webViewProgress = newProgress
                                        )
                                        if (completed || !com.example.util.ToolbarProgressTracker.isTrackableUrl(pendingTarget)) {
                                            hasMainPageFinished = true
                                            if (isWebLoading) {
                                                isWebLoading = false
                                            }
                                            viewModel.setIsLoading(false)
                                            (view?.parent as? androidx.swiperefreshlayout.widget.SwipeRefreshLayout)?.let { swipe ->
                                                swipe.isRefreshing = false
                                            }
                                            val cur = viewUrl ?: ""
                                            if (cur.isNotBlank() && !cur.startsWith("data:") && !cur.startsWith("about:") && !cur.startsWith("kaspa-error:", ignoreCase = true)) {
                                                viewModel.recordBrowserTraffic(cur, 0L)
                                            }
                                        }
                                    } else if (newProgress > 0) {
                                        val isInitialBlankTick = viewUrl.equals("about:blank", ignoreCase = true) &&
                                            com.example.util.ToolbarProgressTracker.isTrackableUrl(pendingTarget)
                                        if (!isInitialBlankTick) {
                                            progressTracker.onProgressChanged(newProgress)
                                            if (!hasMainPageFinished && !isWebLoading) {
                                                isWebLoading = true
                                            }
                                        }
                                    }
                                }

                                override fun onReceivedTitle(view: WebView?, title: String?) {
                                    super.onReceivedTitle(view, title)
                                    title?.let {
                                        if (it.isNotBlank() && !it.startsWith("http://") && !it.startsWith("https://")) {
                                            viewModel.updateResourceTitle(it)
                                        }
                                    }
                                }

                                override fun onPermissionRequest(request: android.webkit.PermissionRequest?) {
                                    if (request != null) {
                                        val reqOrigin = request.origin
                                        val isSecure = reqOrigin?.scheme?.equals("https", ignoreCase = true) == true
                                        val reqHost = reqOrigin?.host?.lowercase()
                                        val currentUrl = webViewInstance?.url ?: ""
                                        val currentOrigin = runCatching { Uri.parse(currentUrl) }.getOrNull()
                                        val currentHost = currentOrigin?.host?.lowercase()
                                        val matchesCurrentHost = reqHost != null && currentHost != null &&
                                            (reqHost == currentHost || reqHost.endsWith(".$currentHost"))

                                        if (!isSecure || !matchesCurrentHost) {
                                            request.deny()
                                            return
                                        }

                                        // Allow EME Protected Media ID (Widevine/DRM video playback) on verified same-origin HTTPS pages
                                        val isProtectedMediaOnly = request.resources.isNotEmpty() && request.resources.all {
                                            it == android.webkit.PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
                                        }
                                        if (isProtectedMediaOnly) {
                                            request.grant(request.resources)
                                            return
                                        }

                                        // Explicitly reject unknown future resources: only support audio and video capture (+ protected media above)
                                        val requestedKnownResources = request.resources.filter {
                                            it == android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE ||
                                            it == android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE
                                        }

                                        if (requestedKnownResources.isEmpty()) {
                                            request.deny()
                                            return
                                        }

                                        pendingPermissionRequest = request
                                        pendingPermissionOrigin = reqOrigin?.toString()
                                        val androidPermissions = mutableListOf<String>()
                                        if (request.resources.contains(android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE)) {
                                            androidPermissions.add(android.Manifest.permission.RECORD_AUDIO)
                                        }
                                        if (request.resources.contains(android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE)) {
                                            androidPermissions.add(android.Manifest.permission.CAMERA)
                                        }
                                        if (androidPermissions.isNotEmpty()) {
                                            permissionLauncher.launch(androidPermissions.toTypedArray())
                                        } else {
                                            request.deny()
                                            pendingPermissionRequest = null
                                            pendingPermissionOrigin = null
                                        }
                                    }
                                }

                                override fun onCreateWindow(
                                    view: WebView?,
                                    isDialog: Boolean,
                                    isUserGesture: Boolean,
                                    resultMsg: android.os.Message?
                                ): Boolean {
                                    if (resultMsg == null || view == null) return false
                                    // SECURITY: Block all unrequested popups, adware, redirects and fake websites!
                                    // Require explicit user interaction gesture before creating any new window/tab!
                                    if (!isUserGesture) {
                                        return false
                                    }

                                    var tempCleanedUp = false
                                    var tempWebViewRef: WebView? = null
                                    fun destroyTempWebView() {
                                        if (tempCleanedUp) return
                                        tempCleanedUp = true
                                        val wv = tempWebViewRef ?: return
                                        wv.post {
                                            try {
                                                (wv.parent as? ViewGroup)?.removeView(wv)
                                                wv.webViewClient = object : WebViewClient() {
                                                    override fun onRenderProcessGone(view: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean = true
                                                }
                                                wv.stopLoading()
                                                wv.destroy()
                                            } catch (_: Throwable) {}
                                        }
                                    }

                                    fun handleTargetUrl(wv: WebView?, target: String, gesture: Boolean): Boolean {
                                        if (target.isBlank() || target == "about:blank") return false
                                        wv?.stopLoading()
                                        if (isDirectDownloadableUrl(target)) {
                                            if (!enableDownloads) {
                                                viewModel.setStatusMessage("Downloads are disabled in Settings")
                                                destroyTempWebView()
                                                return true
                                            }
                                            val filename = android.webkit.URLUtil.guessFileName(target, null, null)
                                            val downloadId = System.currentTimeMillis()
                                            val cookies = try { android.webkit.CookieManager.getInstance().getCookie(target) } catch (_: Exception) { null }
                                            val userAgent = try { view.settings?.userAgentString } catch (_: Exception) { null }
                                            val referer = try { view.url } catch (_: Exception) { null }
                                            viewModel.addDownload(downloadId, filename, target)
                                            viewModel.startDownload(view.context, downloadId, target, filename, cookies, userAgent, referer)
                                            viewModel.setStatusMessage("Download started: $filename")
                                            android.widget.Toast.makeText(view.context, "Downloading $filename", android.widget.Toast.LENGTH_SHORT).show()
                                            destroyTempWebView()
                                            return true
                                        }
                                        viewModel.createNewTab(target, title = "New Tab", isExternal = true)
                                        destroyTempWebView()
                                        return true
                                    }

                                    val tempWebView = WebView(view.context).apply {
                                        settings.javaScriptEnabled = true
                                        settings.setSupportMultipleWindows(false)
                                        settings.allowFileAccess = false
                                        settings.allowContentAccess = false
                                        @Suppress("DEPRECATION")
                                        settings.allowFileAccessFromFileURLs = false
                                        @Suppress("DEPRECATION")
                                        settings.allowUniversalAccessFromFileURLs = false
                                        settings.setGeolocationEnabled(false)
                                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                        settings.cacheMode = WebSettings.LOAD_DEFAULT
                                        settings.domStorageEnabled = true
                                        com.example.util.KaspaWebViewConfigurator.applyKazviewSettings(settings)
                                        KaspaPrivacyEngine.applyUserAgentAndMetadata(settings, viewModel.desktopModeEnabled.value, defaultDeviceUa)
                                        val cm = android.webkit.CookieManager.getInstance()
                                        cm.setAcceptCookie(true)
                                        cm.setAcceptThirdPartyCookies(this, thirdPartyCookies)
                                        setDownloadListener { dUrl, dUserAgent, dContentDisposition, dMimetype, _ ->
                                            stopLoading()
                                            if (!enableDownloads) {
                                                viewModel.setStatusMessage("Downloads are disabled in Settings")
                                                destroyTempWebView()
                                                return@setDownloadListener
                                            }
                                            val filename = android.webkit.URLUtil.guessFileName(dUrl, dContentDisposition, dMimetype)
                                            val downloadId = System.currentTimeMillis()
                                            val cookies = try { android.webkit.CookieManager.getInstance().getCookie(dUrl) } catch (_: Exception) { null }
                                            val referer = try { view.url } catch (_: Exception) { null }
                                            viewModel.addDownload(downloadId, filename, dUrl)
                                            viewModel.startDownload(view.context, downloadId, dUrl, filename, cookies, dUserAgent, referer)
                                            viewModel.setStatusMessage("Download started: $filename")
                                            android.widget.Toast.makeText(view.context, "Downloading $filename", android.widget.Toast.LENGTH_SHORT).show()
                                            destroyTempWebView()
                                        }
                                        webViewClient = object : WebViewClient() {
                                            override fun onReceivedSslError(wv: WebView?, handler: SslErrorHandler?, error: SslError?) {
                                                handler?.cancel()
                                                destroyTempWebView()
                                            }

                                            override fun onRenderProcessGone(wv: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                                                destroyTempWebView()
                                                return true
                                            }

                                            override fun onPageStarted(wv: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                                super.onPageStarted(wv, url, favicon)
                                                if (wv != null && wv === activeTabId?.let { viewModel.webViewTabManager.getWebView(it) } && !isInputFocused) {
                                                    bloodGoHost?.publishBrowserUrl(url ?: wv.url.orEmpty())
                                                }
                                                if (wv != null) {
                                                    if (url != null) {
                                                        com.example.util.KaspaWebViewConfigurator.checkAndConfigureForUrl(wv, url)
                                                    }
                                                    if (url == null || !KaspaPrivacyEngine.isEssentialAuthOrCaptchaUrl(url)) {
                                                        com.example.dapp.KaspaDappBridge.injectProviderScript(wv)
                                                    }
                                                }
                                                val target = url ?: return
                                                handleTargetUrl(wv, target, isUserGesture)
                                            }

                                            override fun shouldOverrideUrlLoading(wv: WebView?, request: WebResourceRequest?): Boolean {
                                                val target = request?.url?.toString() ?: return false
                                                val gesture = request?.hasGesture() ?: isUserGesture
                                                val intercepted = handleDeepLinkOrNavigate(view, target, gesture)
                                                if (!intercepted) {
                                                    handleTargetUrl(wv, target, gesture)
                                                } else {
                                                    destroyTempWebView()
                                                }
                                                return true
                                            }

                                            @Deprecated("Deprecated in Java")
                                            override fun shouldOverrideUrlLoading(wv: WebView?, url: String?): Boolean {
                                                val target = url ?: return false
                                                val intercepted = handleDeepLinkOrNavigate(view, target, isUserGesture)
                                                if (!intercepted) {
                                                    handleTargetUrl(wv, target, isUserGesture)
                                                } else {
                                                    destroyTempWebView()
                                                }
                                                return true
                                            }
                                        }
                                    }
                                    tempWebViewRef = tempWebView
                                    val transport = resultMsg.obj as? WebView.WebViewTransport
                                    if (transport != null) {
                                        transport.webView = tempWebView
                                        resultMsg.sendToTarget()
                                        view.postDelayed({ destroyTempWebView() }, 45_000L)
                                        return true
                                    }
                                    destroyTempWebView()
                                    return false
                                }

                                override fun onShowFileChooser(
                                    webView: WebView?,
                                    filePathCallback: android.webkit.ValueCallback<Array<android.net.Uri>>?,
                                    fileChooserParams: FileChooserParams?
                                ): Boolean {
                                    if (!enableUploads) {
                                        viewModel.setStatusMessage("File uploads are disabled in Settings")
                                        filePathCallback?.onReceiveValue(null)
                                        return true
                                    }
                                    return com.example.util.WebChromeUploadHelper.handleFileChooser(
                                        callback = filePathCallback,
                                        params = fileChooserParams,
                                        context = webView?.context ?: ctx,
                                        onStatusMessage = { viewModel.setStatusMessage(it) }
                                    )
                                }

                                override fun onShowCustomView(
                                    view: android.view.View?,
                                    callback: WebChromeClient.CustomViewCallback?
                                ) {
                                    if (view == null) {
                                        callback?.onCustomViewHidden()
                                        return
                                    }
                                    com.example.util.FullscreenVideoController.runOnMainThread {
                                        val previousView = customVideoView
                                        val previousCallback = customVideoCallback
                                        if (previousView === view) {
                                            customVideoCallback = callback
                                            return@runOnMainThread
                                        }
                                        if (previousView != null) {
                                            com.example.util.FullscreenVideoController.detachCustomView(previousView)
                                            customVideoView = null
                                            customVideoCallback = null
                                            try {
                                                previousCallback?.onCustomViewHidden()
                                            } catch (_: Throwable) {}
                                        }
                                        customVideoView = view
                                        customVideoCallback = callback
                                        com.example.util.FullscreenVideoController.setImmersiveFullscreen(
                                            ctx,
                                            fullscreenLandscape = true
                                        )
                                    }
                                }

                                override fun onHideCustomView() {
                                    exitFullscreenVideo(invokeCallback = false)
                                }

                                override fun getDefaultVideoPoster(): android.graphics.Bitmap? {
                                    return try {
                                        android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
                                    } catch (_: Throwable) {
                                        null
                                    }
                                }
                            }

                            setDownloadListener { url, userAgent, contentDisposition, mimetype, contentLength ->
                                if (!enableDownloads) {
                                    viewModel.setStatusMessage("Downloads are disabled in Settings")
                                    return@setDownloadListener
                                }
                                val now = System.currentTimeMillis()
                                if (url == lastDownloadedUrl && (now - lastDownloadTimestamp < 1000L)) {
                                    return@setDownloadListener
                                }
                                lastDownloadedUrl = url
                                lastDownloadTimestamp = now

                                // Crucial: Stop loading and prevent the webview from displaying the download link!
                                wv.stopLoading()
                                if (wv.canGoBack()) {
                                    wv.goBack()
                                }
                                if (lastSuccessfulWebUrl.isNotBlank()) {
                                    viewModel.updateCurrentUrl(lastSuccessfulWebUrl)
                                } else {
                                    val currentWvUrl = wv.url
                                    if (!currentWvUrl.isNullOrBlank() && currentWvUrl != url) {
                                        viewModel.updateCurrentUrl(currentWvUrl)
                                    }
                                }
                                hasMainPageFinished = true
                                isWebLoading = false
                                progressTracker.finishNavigation()
                                viewModel.setIsLoading(false)

                                try {
                                    val filename = android.webkit.URLUtil.guessFileName(url, contentDisposition, mimetype)
                                    val downloadId = System.currentTimeMillis()
                                    val cookies = try {
                                        android.webkit.CookieManager.getInstance().getCookie(url)
                                    } catch (_: Exception) {
                                        null
                                    }
                                    val referer = try { if (lastSuccessfulWebUrl.isNotBlank()) lastSuccessfulWebUrl else webViewInstance?.url } catch (_: Exception) { null }
                                    viewModel.addDownload(downloadId, filename, url)
                                    viewModel.startDownload(context, downloadId, url, filename, cookies, userAgent, referer)
                                    viewModel.setStatusMessage("Download started: $filename")
                                    android.widget.Toast.makeText(context, "Downloading $filename", android.widget.Toast.LENGTH_SHORT).show()
                                } catch (e: Exception) {
                                    viewModel.setStatusMessage("Download failed: ${e.message}")
                                }
                            }

                            webViewClient = object : WebViewClient() {
                                override fun onSafeBrowsingHit(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    threatType: Int,
                                    callback: android.webkit.SafeBrowsingResponse?
                                ) {
                                    val host = request?.url?.host ?: "unknown"
                                    viewModel.logBlockedTracker("[MALICIOUS PHISHING DETECTED] $host")
                                    viewModel.setStatusMessage("Blocked access to potentially harmful phishing/malware site: $host")
                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
                                    callback?.backToSafety(true)
                                } else {
                                    webViewInstance?.loadUrl("about:blank")
                                }
                                }
                                override fun onLoadResource(view: WebView?, url: String?) {
                                    super.onLoadResource(view, url)
                                    if (view != null && url != null) {
                                        val host = KaspaPrivacyEngine.extractHostFast(url)
                                        if (KaspaPrivacyEngine.isGoogleAuthUrl(url) ||
                                            KaspaPrivacyEngine.isEssentialAuthOrCaptchaUrl(url) ||
                                            (host != null && KaspaPrivacyEngine.isEssentialAuthOrCaptchaDomain(host))
                                        ) {
                                            view.url?.let { KaspaPrivacyEngine.extractHostFast(it) }?.let { topHost ->
                                                challengeCookieHosts.add(topHost)
                                            }
                                            com.example.util.KaspaWebViewConfigurator.checkAndConfigureForUrl(view, url)
                                        }
                                    }
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    if (!url.isNullOrBlank() &&
                                        url.equals("about:blank", ignoreCase = true) &&
                                        com.example.util.ToolbarProgressTracker.isTrackableUrl(currentResource?.url)
                                    ) {
                                        return
                                    }
                                    val wasFinished = hasMainPageFinished
                                    if (pageNavStartMs == 0L || wasFinished) {
                                        pageNavStartMs = android.os.SystemClock.elapsedRealtime()
                                    }
                                    if (view != null) {
                                        val isDesktop = viewModel.desktopModeEnabled.value
                                        KaspaPrivacyEngine.applyUserAgentAndMetadata(view.settings, isDesktop, defaultDeviceUa)
                                        try {
                                            val pageHost = url?.let { KaspaPrivacyEngine.extractHostFast(it) }
                                            val isChallengeUrl = url != null && (
                                                KaspaPrivacyEngine.isGoogleAuthUrl(url) ||
                                                    KaspaPrivacyEngine.isEssentialAuthOrCaptchaUrl(url)
                                                )
                                            if (isChallengeUrl && !pageHost.isNullOrBlank()) {
                                                challengeCookieHosts.add(pageHost)
                                            }
                                            val allowChallengeCookies = (pageHost != null && challengeCookieHosts.contains(pageHost)) ||
                                                isChallengeUrl
                                            android.webkit.CookieManager.getInstance().apply {
                                                setAcceptCookie(true)
                                                setAcceptThirdPartyCookies(view, thirdPartyCookies || allowChallengeCookies)
                                            }
                                        } catch (_: Throwable) {}
                                    }
                                    if (view != null && url != null) {
                                        com.example.util.KaspaWebViewConfigurator.checkAndConfigureForUrl(view, url)
                                    }
                                    if (!isReaderMode && !isExtractingOrLoadingReaderMode) {
                                        // normal page load
                                    } else if (url != null && !url.startsWith("data:") && url != originalPageUrl) {
                                        isReaderMode = false
                                        isExtractingOrLoadingReaderMode = false
                                    }
                                    hasMainPageFinished = false
                                    isWebLoading = true
                                    progressTracker.startNavigation(url, sessionId = navigationSessionId, forceRestart = wasFinished)
                                    if (url != null && !url.startsWith("data:") && !com.example.util.WebPageTranslator.isGatewayTranslateUrl(url)) {
                                        activeTranslationJob?.cancel()
                                        activeTranslationJob = null
                                        isTranslating = false
                                        isPageTranslated = false
                                        preGatewayOriginalUrl = null
                                    }
                                    canGoBack = view?.canGoBack() == true
                                    canGoForward = view?.canGoForward() == true
                                    url?.let {
                                        if (isDirectDownloadableUrl(it)) {
                                            view?.stopLoading()
                                            return
                                        }
                                        val isNavigableUrl = it.startsWith("http://", ignoreCase = true) ||
                                            it.startsWith("https://", ignoreCase = true) ||
                                            it.startsWith("kas://", ignoreCase = true) ||
                                            it.startsWith("kaspa://", ignoreCase = true) ||
                                            it.startsWith("ipfs://", ignoreCase = true) ||
                                            it.startsWith("dnet://", ignoreCase = true) ||
                                            it.startsWith("mesh://", ignoreCase = true) ||
                                            it.startsWith("dweb://", ignoreCase = true) ||
                                            it.startsWith("p2p://", ignoreCase = true) ||
                                            it.startsWith("kns://", ignoreCase = true) ||
                                            it.startsWith("hyper://", ignoreCase = true)

                                        val alreadyMatchesUrlBar = com.example.util.BrowserTabWebViewManager.isSameUrl(it, urlInput) ||
                                            (urlInput.isNotBlank() && viewModel.extractSearchQuery(it) == urlInput)
                                        if (isNavigableUrl && !alreadyMatchesUrlBar) {
                                            view?.tag = Pair(it, navigationSessionId)
                                            viewModel.updateCurrentUrl(it)
                                        }
                                    }

                                    val hasDocStart = androidx.webkit.WebViewFeature.isFeatureSupported(
                                        androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT
                                    )
                                    if (!hasDocStart) {
                                        view?.evaluateJavascript(
                                            KaspaPrivacyEngine.getPrivacyShieldScript(
                                                safeGpuMode = !KaspaPrivacyEngine.isDrmRendernodeAvailable || rendererCrashCount > 0,
                                                isDesktop = viewModel.desktopModeEnabled.value,
                                                baseUa = defaultDeviceUa
                                            ),
                                            null
                                        )
                                    }

                                    // Inject WebRTC STUN/TURN UDP Leak Shield ONLY when a custom proxy/relay is active;
                                    // stripping WebRTC on direct connections causes sites to falsely demand "turn off your VPN" and fail bot checks.
                                    val isCustomProxyActive = try {
                                        proxyPrefs.getBoolean("custom_proxy_enabled", false)
                                    } catch (_: Throwable) {
                                        false
                                    }
                                    if (isCustomProxyActive) {
                                        // Do not patch WebRTC/geolocation APIs on pages embedding
                                        // third-party verification widgets. Turnstile runs inside an
                                        // iframe, but the parent page's modified APIs can still affect
                                        // browser-integrity checks. Wait until load so dynamic widgets
                                        // have a chance to appear before installing the relay shield.
                                        val relayShieldScript = """
                                            (function() {
                                                if (window.__kaspa_relay_shield_schedule) return;
                                                window.__kaspa_relay_shield_schedule = true;
                                                var challengeSelector =
                                                    'div.cf-turnstile, iframe[src*="challenges.cloudflare.com"], ' +
                                                    '.g-recaptcha, iframe[src*="recaptcha"], .h-captcha, ' +
                                                    'iframe[src*="hcaptcha"], script[src*="/cdn-cgi/challenge-platform"], ' +
                                                    '#challenge-running, #challenge-stage';
                                                function hasVerificationWidget() {
                                                    try {
                                                        return !!document.querySelector(challengeSelector);
                                                    } catch (_) {
                                                        return true;
                                                    }
                                                }
                                                function installRelayShield() {
                                                    if (window.__kaspa_relay_shield_active || hasVerificationWidget()) return;
                                                    window.__kaspa_relay_shield = true;
                                                    ${KaspaPrivacyEngine.JS_PRIVACY_SHIELD_INJECTION}
                                                    ${KaspaPrivacyRelayEngine.getWebRtcLeakShieldScript()}
                                                    window.__kaspa_relay_shield_active = true;
                                                }
                                                function scheduleInstall() {
                                                    window.setTimeout(installRelayShield, 1500);
                                                }
                                                if (document.readyState === 'complete') {
                                                    scheduleInstall();
                                                } else {
                                                    window.addEventListener('load', scheduleInstall, { once: true });
                                                }
                                            })();
                                        """.trimIndent()
                                        view?.evaluateJavascript(relayShieldScript, null)
                                    }

                                    if (backgroundPlaybackEnabled) {
                                        view?.evaluateJavascript(
                                            com.example.util.BrowserBackgroundPlayback.getBackgroundPlaybackScript(),
                                            null
                                        )
                                    }

                                    if (url != null && url.startsWith("https://", ignoreCase = true) &&
                                        !KaspaPrivacyEngine.isBotChallengeInterstitialUrl(url)
                                    ) {
                                        com.example.network.KaspaWebAuthnBridge.syncPageScriptAndPolicy(view, url)
                                    }
                                    val startedHost = url?.let { KaspaPrivacyEngine.extractHostFast(it) }
                                    if (pendingPasskeyRecovery != null && startedHost != null &&
                                        !com.example.security.PasswordVaultRepository.isHostMatch(pendingPasskeyRecovery!!.host, startedHost)
                                    ) {
                                        pendingPasskeyRecovery = null
                                    }
                                    // Do not run duplicate OkHttp asset pre-fetching during an active top-level navigation
                                    // so Chromium retains full slow-network bandwidth for the main document & bundles.
                                }

                                override fun onPageCommitVisible(view: WebView?, url: String?) {
                                    super.onPageCommitVisible(view, url)
                                    if (pageNavStartMs > 0L) {
                                        val firstPaintMs = (android.os.SystemClock.elapsedRealtime() - pageNavStartMs).coerceAtLeast(1L)
                                        com.example.engine.BrowserEngineManager.recordFirstPaintLatency(firstPaintMs)
                                    }
                                    if (view != null && androidx.webkit.WebViewFeature.isFeatureSupported(
                                            androidx.webkit.WebViewFeature.VISUAL_STATE_CALLBACK
                                        )
                                    ) {
                                        runCatching {
                                            androidx.webkit.WebViewCompat.postVisualStateCallback(
                                                view,
                                                pageNavStartMs,
                                                object : androidx.webkit.WebViewCompat.VisualStateCallback {
                                                    override fun onComplete(requestId: Long) {
                                                        com.example.engine.BrowserEngineManager.recordVisualCommit()
                                                    }
                                                }
                                            )
                                        }
                                    }
                                    progressTracker.onVisualCommit()
                                    if (url != null &&
                                        url.startsWith("https://", ignoreCase = true) &&
                                        !viewModel.incognitoMode.value &&
                                        !viewModel.isPrivacyRelayEnabled.value &&
                                        rendererCrashCount == 0
                                    ) {
                                        com.example.engine.BrowserEngineManager.prepareStandbyWebView(
                                            view?.context ?: context,
                                            isIncognito = false
                                        )
                                    }
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    val curUrl = view?.url
                                    if (view != null && view === activeTabId?.let { viewModel.webViewTabManager.getWebView(it) } && !isInputFocused) {
                                        bloodGoHost?.publishBrowserUrl(curUrl.orEmpty())
                                    }
                                    val curProg = view?.progress ?: 100
                                    val isBlankWhileTrackable = !com.example.util.ToolbarProgressTracker.isTrackableUrl(url) &&
                                        (com.example.util.ToolbarProgressTracker.isTrackableUrl(currentResource?.url) ||
                                            com.example.util.ToolbarProgressTracker.isTrackableUrl(curUrl))
                                    val isSupersededRedirectFinish = curProg in 1..94 &&
                                        !url.isNullOrBlank() &&
                                        !curUrl.isNullOrBlank() &&
                                        com.example.util.ToolbarProgressTracker.isTrackableUrl(curUrl) &&
                                        !com.example.util.BrowserTabWebViewManager.isSameUrl(url, curUrl)
                                    if (isBlankWhileTrackable || isSupersededRedirectFinish) {
                                        return
                                    }
                                    val isChallengeOrAuthUrl = !url.isNullOrBlank() && (
                                        KaspaPrivacyEngine.isGoogleAuthUrl(url) ||
                                            KaspaPrivacyEngine.isEssentialAuthOrCaptchaUrl(url)
                                        )
                                    // Reassert the selected mode after the final redirect commits.
                                    // Some sites replace viewport metadata during startup; keep the
                                    // browser's desktop selection authoritative for this page load.
                                    if (view != null && !isChallengeOrAuthUrl) {
                                        val desktopModeForPage = viewModel.desktopModeEnabled.value
                                        KaspaPrivacyEngine.applyUserAgentAndMetadata(
                                            view.settings,
                                            desktopModeForPage,
                                            defaultDeviceUa
                                        )
                                        view.evaluateJavascript(
                                            getBrowserDesktopViewportScript(isDesktop = desktopModeForPage),
                                            null
                                        )
                                    }
                                    val finishedHost = url?.let { KaspaPrivacyEngine.extractHostFast(url) }
                                    val isChallengeHost = finishedHost != null && challengeCookieHosts.contains(finishedHost)
                                    if (isChallengeOrAuthUrl || isChallengeHost) {
                                        runCatching { android.webkit.CookieManager.getInstance().flush() }
                                    }
                                    if (view != null && url?.startsWith("https://", ignoreCase = true) == true && !isChallengeOrAuthUrl) {
                                        com.example.dapp.KaspaDappBridge.install(
                                            context = view.context,
                                            webView = view,
                                            viewModel = viewModel
                                        )
                                    }
                                    // Soft Keyboard Focus Auto-Scroll Helper: skip challenge/CAPTCHA pages
                                    if (!isChallengeOrAuthUrl) {
                                        view?.evaluateJavascript("""
                                            (function() {
                                                if ((document.title && document.title.indexOf('Just a moment') !== -1) ||
                                                    document.getElementById('challenge-running') ||
                                                    document.getElementById('challenge-form') ||
                                                    document.querySelector('script[src*="/cdn-cgi/challenge-platform"], div.cf-turnstile')) {
                                                    return;
                                                }
                                                if (window.__kaspaAutoKeyboardScrollInit) return;
                                                window.__kaspaAutoKeyboardScrollInit = true;
                                                document.addEventListener('focusin', function(e) {
                                                    if (e.target && (e.target.tagName === 'INPUT' || e.target.tagName === 'TEXTAREA' || e.target.isContentEditable)) {
                                                        setTimeout(function() {
                                                            try {
                                                                e.target.scrollIntoView({ behavior: 'smooth', block: 'center', inline: 'nearest' });
                                                            } catch(_) {}
                                                        }, 300);
                                                    }
                                                }, true);
                                            })();
                                        """.trimIndent(), null)
                                    }
                                    isWebLoading = false
                                    hasMainPageFinished = true
                                    if (view != null && view.settings.cacheMode != WebSettings.LOAD_DEFAULT) {
                                        view.settings.cacheMode = WebSettings.LOAD_DEFAULT
                                    }
                                    (view?.parent as? androidx.swiperefreshlayout.widget.SwipeRefreshLayout)?.isRefreshing = false
                                    progressTracker.finishNavigationIfMatches(url, curUrl, curProg)
                                    viewModel.setIsLoading(false)
                                    canGoBack = view?.canGoBack() == true
                                    canGoForward = view?.canGoForward() == true
                                    url?.let {
                                        val isNavigableUrl = it.startsWith("http://", ignoreCase = true) ||
                                            it.startsWith("https://", ignoreCase = true) ||
                                            it.startsWith("kas://", ignoreCase = true) ||
                                            it.startsWith("kaspa://", ignoreCase = true) ||
                                            it.startsWith("ipfs://", ignoreCase = true) ||
                                            it.startsWith("dnet://", ignoreCase = true) ||
                                            it.startsWith("mesh://", ignoreCase = true) ||
                                            it.startsWith("dweb://", ignoreCase = true) ||
                                            it.startsWith("p2p://", ignoreCase = true) ||
                                            it.startsWith("kns://", ignoreCase = true) ||
                                            it.startsWith("hyper://", ignoreCase = true)

                                        if (isNavigableUrl) {
                                            view?.tag = Pair(it, navigationSessionId)
                                            if (!it.startsWith("about:") && !it.startsWith("data:") && !isDirectDownloadableUrl(it)) {
                                                lastSuccessfulWebUrl = it
                                            }
                                            viewModel.updateCurrentUrl(it)
                                            viewModel.addToHistory(it, view?.title ?: it)
                                            com.example.util.BrowserStateLog.navigation("Navigation complete for $it")
                                            viewModel.scheduleSaveDebounced("Navigation complete: $it")
                                            activeTabId?.let { tabId ->
                                                val savedScroll = viewModel.webViewTabManager.getTabScroll(tabId)
                                                if (savedScroll != null && (savedScroll.first > 0 || savedScroll.second > 0)) {
                                                    view?.post {
                                                        try {
                                                            view.scrollTo(savedScroll.first, savedScroll.second)
                                                        } catch (_: Throwable) {}
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    if (!androidx.webkit.WebViewFeature.isFeatureSupported(
                                            androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT
                                        )
                                    ) {
                                        view?.evaluateJavascript(
                                            KaspaPrivacyEngine.getPrivacyShieldScript(
                                                safeGpuMode = !KaspaPrivacyEngine.isDrmRendernodeAvailable || rendererCrashCount > 0,
                                                isDesktop = viewModel.desktopModeEnabled.value,
                                                baseUa = defaultDeviceUa
                                            ),
                                            null
                                        )
                                    }

                                    if (blockTrackers && !isChallengeOrAuthUrl) {
                                        view?.evaluateJavascript(
                                            com.example.network.UBlockEngine.getCosmeticHidingCss(),
                                            null
                                        )
                                    }

                                    if (backgroundPlaybackEnabled && !isChallengeOrAuthUrl) {
                                        view?.evaluateJavascript(
                                            com.example.util.BrowserBackgroundPlayback.getBackgroundPlaybackScript(),
                                            null
                                        )
                                    }

                                    val isBotInterstitial = !url.isNullOrBlank() && KaspaPrivacyEngine.isBotChallengeInterstitialUrl(url)
                                    if (!isBotInterstitial && com.example.security.PasswordAutofillBridge.isUrlEligibleForAutofill(url)) {
                                        com.example.security.PasswordAutofillBridge.scanPageForPasswordForms(view, url)
                                        com.example.network.KaspaWebAuthnBridge.syncPageScriptAndPolicy(view, url)
                                    } else {
                                        if (!isBotInterstitial && url?.startsWith("https://", ignoreCase = true) == true) {
                                            com.example.network.KaspaWebAuthnBridge.syncPageScriptAndPolicy(view, url)
                                        }
                                        activeAutofillEvent = null
                                        matchingAutofillCredentials = emptyList()
                                    }

                                    // Automatic PWA Manifest, Metadata & real W3C Web Vitals (TTFB/DOM/FCP) extraction
                                    val currentLoadedUrl = url ?: ""
                                    if (currentLoadedUrl.startsWith("http://") || currentLoadedUrl.startsWith("https://") || currentLoadedUrl.startsWith("kas://")) {
                                        view?.evaluateJavascript("""
                                            (function() {
                                                try {
                                                    var t = document.title || '';
                                                    var m = document.querySelector('link[rel="manifest"]');
                                                    var manifestUrl = m ? m.href : '';
                                                    var iconEl = document.querySelector('link[rel="apple-touch-icon"]') || 
                                                                 document.querySelector('link[rel="icon"][sizes="512x512"]') || 
                                                                 document.querySelector('link[rel="icon"][sizes="192x192"]') || 
                                                                 document.querySelector('link[rel="icon"]');
                                                    var iconUrl = iconEl ? iconEl.href : '';
                                                    var nav = performance && performance.getEntriesByType ? performance.getEntriesByType('navigation')[0] : null;
                                                    var ttfb = nav && nav.responseStart > 0 && nav.requestStart >= 0 ? Math.round(nav.responseStart - nav.requestStart) : 0;
                                                    var domInt = nav && nav.domInteractive > 0 ? Math.round(nav.domInteractive - (nav.fetchStart || 0)) : 0;
                                                    var paints = performance && performance.getEntriesByType ? performance.getEntriesByType('paint') : [];
                                                    var fcp = 0;
                                                    for (var i = 0; i < paints.length; i++) {
                                                        if (paints[i].name === 'first-contentful-paint' && paints[i].startTime > 0) {
                                                            fcp = Math.round(paints[i].startTime);
                                                            break;
                                                        }
                                                    }
                                                    return JSON.stringify({ 
                                                        title: t, 
                                                        icon: iconUrl, 
                                                        manifestUrl: manifestUrl, 
                                                        hasManifest: m !== null,
                                                        ttfb: ttfb,
                                                        dom: domInt,
                                                        fcp: fcp
                                                    });
                                                } catch(e) { return '{}'; }
                                            })();
                                        """.trimIndent()) { result ->
                                            try {
                                                if (!result.isNullOrBlank() && result != "null") {
                                                    val raw = if (result.startsWith("\"") && result.endsWith("\"")) {
                                                        org.json.JSONTokener(result).nextValue().toString()
                                                    } else result
                                                    val json = org.json.JSONObject(raw)
                                                    val t = json.optString("title", "")
                                                    val ic = json.optString("icon", "")
                                                    val mf = json.optString("manifestUrl", "")
                                                    val hasM = json.optBoolean("hasManifest", false)
                                                    viewModel.setDetectedPwa(
                                                        title = if (t.isNotBlank()) t else (view?.title ?: ""),
                                                        url = currentLoadedUrl,
                                                        iconUrl = if (ic.isNotBlank()) ic else null,
                                                        manifestUrl = if (mf.isNotBlank()) mf else null,
                                                        hasManifest = hasM
                                                    )
                                                    com.example.engine.BrowserEngineManager.recordWebVitals(
                                                        ttfbMs = json.optLong("ttfb", 0L),
                                                        domInteractiveMs = json.optLong("dom", 0L),
                                                        fcpMs = json.optLong("fcp", 0L)
                                                    )
                                                }
                                            } catch (_: Exception) {
                                                viewModel.setDetectedPwa(view?.title ?: "", currentLoadedUrl, null, null, false)
                                            }
                                        }
                                    }
                                }

                                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                                    super.doUpdateVisitedHistory(view, url, isReload)
                                    canGoBack = view?.canGoBack() == true
                                    canGoForward = view?.canGoForward() == true
                                    url?.let {
                                        val isNavigableUrl = it.startsWith("http://", ignoreCase = true) ||
                                            it.startsWith("https://", ignoreCase = true) ||
                                            it.startsWith("kas://", ignoreCase = true) ||
                                            it.startsWith("kaspa://", ignoreCase = true) ||
                                            it.startsWith("ipfs://", ignoreCase = true) ||
                                            it.startsWith("dnet://", ignoreCase = true) ||
                                            it.startsWith("mesh://", ignoreCase = true) ||
                                            it.startsWith("dweb://", ignoreCase = true) ||
                                            it.startsWith("p2p://", ignoreCase = true) ||
                                            it.startsWith("kns://", ignoreCase = true) ||
                                            it.startsWith("hyper://", ignoreCase = true)

                                        if (isNavigableUrl) {
                                            view?.tag = Pair(it, navigationSessionId)
                                            viewModel.updateCurrentUrl(it)
                                        }
                                    }
                                }

                                override fun onRenderProcessGone(view: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                                    val didCrash = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                        detail?.didCrash() == true
                                    } else {
                                        true
                                    }
                                    android.util.Log.w("BrowserGatewayScreen", "WebView renderer process gone (didCrash=$didCrash)")
                                    val tabId = activeTabId ?: "default_tab"
                                    val previousUrl = viewModel.urlInput.value

                                    // Safely detach dead WebView from view hierarchy immediately per Termination Handling API
                                    try {
                                        (view?.parent as? android.view.ViewGroup)?.removeView(view)
                                        view?.destroy()
                                    } catch (_: Throwable) {}

                                    viewModel.webViewTabManager.destroyTab(tabId, "renderer crash")
                                    com.example.engine.BrowserEngineManager.cancelSpeculativeWork("renderer_gone")
                                    com.example.engine.BrowserEngineManager.evictStandbyWebView()
                                    webViewInstance = null

                                    val now = System.currentTimeMillis()
                                    if (now - lastCrashTimestamp < 30_000L) {
                                        rendererCrashCount++
                                    } else {
                                        rendererCrashCount = 1
                                    }
                                    lastCrashTimestamp = now

                                    if (rendererCrashCount < 3 && !previousUrl.isNullOrBlank() && previousUrl != "about:blank") {
                                        viewModel.resolveUrl(previousUrl)
                                    } else if (rendererCrashCount >= 3) {
                                        viewModel.setStatusMessage("Page renderer restarted after repeated crashes — tap Reload to retry")
                                    }
                                    webViewRecreateKey++
                                    return true
                                }

                                 override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                                    if (request == null) return null

                                    // Opt-in Encrypted Mesh Exit Peer routing: runs on Chromium's background I/O thread
                                    // without blocking UI or triggering WebView SELinux 127.0.0.1 loopback limits.
                                    if (viewModel.nodeManager.isBrowserExitRoutingActive()) {
                                        val method = request.method ?: "GET"
                                        if (method.equals("GET", ignoreCase = true) || method.equals("HEAD", ignoreCase = true)) {
                                            val proxied = viewModel.nodeManager.executeExitProxiedRequest(request)
                                            if (proxied != null) return proxied
                                        }
                                    }

                                    // CRITICAL HIGH PERFORMANCE: Main frame requests MUST load natively via Chromium's direct socket engine without blocking.
                                    if (request.isForMainFrame) {
                                        return null
                                    }

                                    val reqUrl = request.url?.toString() ?: return null
                                    val reqUrlLower = reqUrl.lowercase()
                                    val path = request.url?.path?.lowercase() ?: ""

                                    // Android WebResourceRequest has no body payload for POST/PUT/DELETE.
                                    // Never intercept non-GET requests or essential authentication & captcha endpoints.
                                    val reqMethod = request.method ?: "GET"
                                    val isGetOrHead = reqMethod.equals("GET", ignoreCase = true) || reqMethod.equals("HEAD", ignoreCase = true)
                                    if (!isGetOrHead) {
                                        return null
                                    }

                                    val isAuthOrCaptcha = KaspaPrivacyEngine.isEssentialAuthOrCaptchaUrl(reqUrl) ||
                                        reqUrlLower.contains("/cdn-cgi/")
                                    if (isAuthOrCaptcha) {
                                        val referer = request.requestHeaders?.get("Referer") ?: request.requestHeaders?.get("referer")
                                        val topHost = referer?.let { KaspaPrivacyEngine.extractHostFast(it) }
                                            ?: viewModel.urlInput.value.let { KaspaPrivacyEngine.extractHostFast(it) }
                                        if (!topHost.isNullOrBlank()) {
                                            challengeCookieHosts.add(topHost)
                                        }
                                        if (view != null) {
                                            // shouldInterceptRequest runs before Chromium sends this request.
                                            // Apply the CAPTCHA cookie exception synchronously here; posting it
                                            // to the UI thread races the challenge request and can drop its
                                            // cross-site cookies before the setting takes effect.
                                            try {
                                                val cm = android.webkit.CookieManager.getInstance()
                                                cm.setAcceptCookie(true)
                                                cm.setAcceptThirdPartyCookies(view, true)
                                            } catch (_: Throwable) {}
                                        }
                                        return null
                                    }

                                    // Native KRP/1 and Tor privacy relay shielding is handled at the transport layer
                                    // via WebViewProxyManager (ProxyController), keeping isForMainFrame 100% native and unhindered.

                                    // CRITICAL: Never block styles, fonts, images, image videos (thumbnails/posters), or video/audio media streams
                                    val isStyleOrFont = path.endsWith(".css") || path.endsWith(".woff") || path.endsWith(".woff2") ||
                                        path.endsWith(".ttf") || path.endsWith(".otf") || path.endsWith(".eot")
                                    val isImageOrGraphic = path.endsWith(".png") || path.endsWith(".jpg") || path.endsWith(".jpeg") ||
                                        path.endsWith(".webp") || path.endsWith(".gif") || path.endsWith(".svg") ||
                                        path.endsWith(".ico") || path.endsWith(".bmp") || path.endsWith(".avif") ||
                                        path.endsWith(".heic") || path.endsWith(".heif") || path.endsWith(".tiff")
                                    val isVideoOrAudioStream = path.endsWith(".mp4") || path.endsWith(".webm") || path.endsWith(".m4v") ||
                                        path.endsWith(".m4a") || path.endsWith(".m4s") || path.endsWith(".mp3") ||
                                        path.endsWith(".ogg") || path.endsWith(".opus") || path.endsWith(".ogv") || path.endsWith(".ts") ||
                                        path.endsWith(".m3u8") || path.endsWith(".mpd") || path.endsWith(".flv") ||
                                        path.endsWith(".avi") || path.endsWith(".mov") || path.endsWith(".wav") ||
                                        path.endsWith(".aac")
                                    val isGameOrWasmAsset = path.endsWith(".wasm") || path.endsWith(".mjs") ||
                                        path.endsWith(".pck") || path.endsWith(".data") || path.endsWith(".unityweb") ||
                                        path.endsWith(".mem") || path.endsWith(".atlas") || path.endsWith(".fnt") ||
                                        path.endsWith(".glb") || path.endsWith(".gltf") || path.endsWith(".obj") ||
                                        path.endsWith(".mtl") || path.endsWith(".glsl") || path.endsWith(".vert") ||
                                        path.endsWith(".frag") || path.endsWith(".ktx") || path.endsWith(".ktx2") ||
                                        path.endsWith(".basis") || path.endsWith(".dds") || path.endsWith(".hdr") ||
                                        path.endsWith(".exr") || path.endsWith(".tga") || path.endsWith(".pvr") ||
                                        path.endsWith(".astc") || path.endsWith(".bin")

                                    val acceptHeader = request.requestHeaders?.get("Accept")?.lowercase()
                                        ?: request.requestHeaders?.get("accept")?.lowercase()
                                    val isMediaAccept = acceptHeader?.contains("image/") == true ||
                                        acceptHeader?.contains("video/") == true ||
                                        acceptHeader?.contains("audio/") == true ||
                                        acceptHeader?.contains("media") == true ||
                                        acceptHeader?.contains("text/css") == true

                                    val isMediaStreamEndpoint = reqUrlLower.contains("videoplayback") ||
                                        reqUrlLower.contains("/thumb") ||
                                        reqUrlLower.contains("/poster") ||
                                        reqUrlLower.contains("/video/") ||
                                        reqUrlLower.contains("/videos/") ||
                                        reqUrlLower.contains("/images/") ||
                                        reqUrlLower.contains("/img/") ||
                                        reqUrlLower.contains("stream") ||
                                        reqUrlLower.contains("blob:")

                                    val hasRangeHeader = request.requestHeaders?.keys?.any {
                                        it.equals("Range", ignoreCase = true)
                                    } == true

                                    if (isVideoOrAudioStream || isMediaStreamEndpoint || hasRangeHeader || isMediaAccept) {
                                        return null
                                    }

                                    if (com.example.network.WebViewAssetLruCache.shouldCache(reqUrl, request.method, request.isForMainFrame)) {
                                        val isCriticalStatic = isStyleOrFont || path.endsWith(".js") || path.endsWith(".mjs")
                                        val privacyBlocked = viewModel.incognitoMode.value || viewModel.isPrivacyRelayEnabled.value
                                        if (isCriticalStatic && !privacyBlocked) {
                                            val refOrigin = request.requestHeaders?.get("Referer")
                                                ?: request.requestHeaders?.get("referer")
                                                ?: viewModel.urlInput.value
                                            com.example.network.OriginAssetManifestStore.recordCriticalAsset(
                                                pageUrlOrOrigin = refOrigin,
                                                assetUrl = reqUrl,
                                                isPrivacyBlocked = false
                                            )
                                        }
                                        val requestOrigin = request.requestHeaders?.get("Origin")
                                            ?: request.requestHeaders?.get("origin")
                                        val cachedResponse = com.example.network.WebViewAssetLruCache.get(reqUrl, requestOrigin)
                                        if (cachedResponse != null) {
                                            return cachedResponse
                                        }
                                    }

                                    if (isStyleOrFont || isImageOrGraphic || isGameOrWasmAsset) {
                                        return null
                                    }

                                    if (reqUrlLower.contains("undefined") || reqUrlLower.contains("null")) {
                                        return null
                                    }

                                    // Thread-safe first-party detection without calling view.url on the background thread
                                    val referer = request.requestHeaders?.get("Referer") ?: request.requestHeaders?.get("referer")
                                    val pageHost = referer?.let { runCatching { android.net.Uri.parse(it).host }.getOrNull() }?.lowercase()
                                        ?: viewModel.urlInput.value.let { runCatching { android.net.Uri.parse(it).host }.getOrNull() }?.lowercase()
                                    val resourceHost = request.url?.host?.lowercase()

                                    val pageRoot = pageHost?.let { h ->
                                        val parts = h.split('.')
                                        if (parts.size >= 2) "${parts[parts.size - 2]}.${parts[parts.size - 1]}" else h
                                    }
                                    val resourceRoot = resourceHost?.let { h ->
                                        val parts = h.split('.')
                                        if (parts.size >= 2) "${parts[parts.size - 2]}.${parts[parts.size - 1]}" else h
                                    }

                                    val isFirstParty = pageHost != null && resourceHost != null &&
                                        (resourceHost == pageHost || resourceHost.endsWith(".$pageHost") || (pageRoot != null && pageRoot == resourceRoot))

                                    // Never block Google Account login, OAuth tokens, user profiles, or authentication requests
                                    val isGoogleAccountRequest = KaspaPrivacyEngine.isGoogleAccountOrAuthUrl(reqUrl) ||
                                        (resourceHost != null && KaspaPrivacyEngine.isGoogleAccountDomain(resourceHost)) ||
                                        (pageHost != null && KaspaPrivacyEngine.isGoogleAccountDomain(pageHost))

                                    if (isGoogleAccountRequest) {
                                        return null
                                    }

                                    if (blockTrackers && !isFirstParty && KaspaPrivacyEngine.isTrackerOrAd(reqUrl)) {
                                        val host = resourceHost ?: reqUrl
                                        viewModel.logBlockedTracker(host)
                                        return WebResourceResponse(
                                            "text/plain",
                                            "UTF-8",
                                            403,
                                            "Blocked by uBlock Engine",
                                            mapOf("Access-Control-Allow-Origin" to "*"),
                                            java.io.ByteArrayInputStream(ByteArray(0))
                                        )
                                    }
                                    return null
                                }

                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                    val targetUrl = request?.url?.toString() ?: return false
                                    val hasGesture = request?.hasGesture() ?: false

                                    if (targetUrl.startsWith("kaspa-action://retry", ignoreCase = true)) {
                                        val paramUrl = android.net.Uri.parse(targetUrl).getQueryParameter("url") ?: ""
                                        val cleanUrl = if (paramUrl.isNotBlank()) paramUrl else (view?.url ?: urlInput)
                                        if (cleanUrl.startsWith("http://", ignoreCase = true) || cleanUrl.startsWith("https://", ignoreCase = true)) {
                                            viewModel.updateCurrentUrl(cleanUrl)
                                            viewModel.setIsLoading(true)
                                            hasMainPageFinished = false
                                            isWebLoading = true
                                            progressTracker.startNavigation(cleanUrl, sessionId = navigationSessionId, forceRestart = true)
                                            val isWebStore = cleanUrl.contains("chromewebstore.google.com") || cleanUrl.contains("chrome.google.com/webstore")
                                            val headers = KaspaPrivacyEngine.getDesktopHeaders(viewModel.desktopModeEnabled.value || isWebStore, defaultDeviceUa)
                                            if (view != null) {
                                                com.example.util.WebViewSingleLoadGuard.markDispatched(view, navigationSessionId, cleanUrl)
                                                view.tag = Pair(cleanUrl, navigationSessionId)
                                                view.loadUrl(cleanUrl, headers)
                                            }
                                        } else {
                                            isWebLoading = true
                                            viewModel.resolveUrl()
                                        }
                                        return true
                                    }

                                    if (targetUrl.startsWith("kaspa-action://home", ignoreCase = true)) {
                                        viewModel.resetToHome()
                                        return true
                                    }

                                    if (targetUrl.startsWith("kaspa-action://arcade", ignoreCase = true) ||
                                        targetUrl.startsWith("kaspa-action://play-offline", ignoreCase = true)
                                    ) {
                                        viewModel.onUserSubmitUrl("kaspa://offline-game")
                                        return true
                                    }

                                    if (strictDecentralizedMode && targetUrl.startsWith("http://", ignoreCase = true)) {
                                        viewModel.setStatusMessage("Blocked unencrypted http:// URL under Strict Pure Decentralized Mode")
                                        return true
                                    }

                                    if (httpsOnlyMode && targetUrl.startsWith("http://", ignoreCase = true) && !KaspaPrivacyEngine.isLocalOrPrivateHttpUrl(targetUrl)) {
                                        val httpsUrl = targetUrl.replaceFirst("http://", "https://", ignoreCase = true)
                                        if (view != null) {
                                            com.example.util.WebViewSingleLoadGuard.markDispatched(view, navigationSessionId, httpsUrl)
                                            view.tag = Pair(httpsUrl, navigationSessionId)
                                            view.loadUrl(httpsUrl)
                                        }
                                        return true
                                    }

                                    val effectiveUrl = if (request?.isForMainFrame != false && viewModel.desktopModeEnabled.value) {
                                        KaspaPrivacyEngine.convertMobileUrlToDesktop(targetUrl)
                                    } else {
                                        targetUrl
                                    }
                                    if (request?.isForMainFrame != false && effectiveUrl != targetUrl) {
                                        val isWebStore = effectiveUrl.contains("chromewebstore.google.com") || effectiveUrl.contains("chrome.google.com/webstore")
                                        val headers = KaspaPrivacyEngine.getDesktopHeaders(true, defaultDeviceUa)
                                        if (view != null) {
                                            com.example.util.WebViewSingleLoadGuard.markDispatched(view, navigationSessionId, effectiveUrl)
                                            view.tag = Pair(effectiveUrl, navigationSessionId)
                                            view.loadUrl(effectiveUrl, headers)
                                        }
                                        return true
                                    }

                                    val handled = handleDeepLinkOrNavigate(view, targetUrl, hasGesture)
                                    if (handled) {
                                        return true
                                    }

                                    val isTopFrame = request?.isForMainFrame != false
                                    if (isTopFrame) {
                                        val shouldRestart = hasGesture || hasMainPageFinished
                                        hasMainPageFinished = false
                                        isWebLoading = true
                                        if (shouldRestart || pageNavStartMs == 0L) {
                                            pageNavStartMs = android.os.SystemClock.elapsedRealtime()
                                        }
                                        progressTracker.startNavigation(
                                            url = effectiveUrl,
                                            sessionId = navigationSessionId,
                                            forceRestart = shouldRestart
                                        )
                                    }

                                    if (effectiveUrl.startsWith("https://", ignoreCase = true) &&
                                        !viewModel.incognitoMode.value &&
                                        !viewModel.isPrivacyRelayEnabled.value
                                    ) {
                                        com.example.engine.BrowserEngineManager.preconnectOrigin(
                                            effectiveUrl,
                                            isPrivacyRelayActive = false
                                        )
                                    }

                                    return false
                                }

                                @Deprecated("Deprecated in Java")
                                override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                                    val targetUrl = url ?: return false

                                    if (targetUrl.startsWith("kaspa-action://retry", ignoreCase = true)) {
                                        val paramUrl = android.net.Uri.parse(targetUrl).getQueryParameter("url") ?: ""
                                        val cleanUrl = if (paramUrl.isNotBlank()) paramUrl else (view?.url ?: urlInput)
                                        if (cleanUrl.startsWith("http://", ignoreCase = true) || cleanUrl.startsWith("https://", ignoreCase = true)) {
                                            viewModel.updateCurrentUrl(cleanUrl)
                                            viewModel.setIsLoading(true)
                                            hasMainPageFinished = false
                                            isWebLoading = true
                                            progressTracker.startNavigation(cleanUrl, sessionId = navigationSessionId, forceRestart = true)
                                            val isWebStore = cleanUrl.contains("chromewebstore.google.com") || cleanUrl.contains("chrome.google.com/webstore")
                                            val headers = KaspaPrivacyEngine.getDesktopHeaders(viewModel.desktopModeEnabled.value || isWebStore, defaultDeviceUa)
                                            if (view != null) {
                                                com.example.util.WebViewSingleLoadGuard.markDispatched(view, navigationSessionId, cleanUrl)
                                                view.tag = Pair(cleanUrl, navigationSessionId)
                                                view.loadUrl(cleanUrl, headers)
                                            }
                                        } else {
                                            isWebLoading = true
                                            viewModel.resolveUrl()
                                        }
                                        return true
                                    }

                                    if (targetUrl.startsWith("kaspa-action://home", ignoreCase = true)) {
                                        viewModel.resetToHome()
                                        return true
                                    }

                                    if (targetUrl.startsWith("kaspa-action://arcade", ignoreCase = true) ||
                                        targetUrl.startsWith("kaspa-action://play-offline", ignoreCase = true)
                                    ) {
                                        viewModel.onUserSubmitUrl("kaspa://offline-game")
                                        return true
                                    }

                                    if (strictDecentralizedMode && targetUrl.startsWith("http://", ignoreCase = true)) {
                                        viewModel.setStatusMessage("Blocked unencrypted http:// URL under Strict Pure Decentralized Mode")
                                        return true
                                    }

                                    if (httpsOnlyMode && targetUrl.startsWith("http://", ignoreCase = true) && !KaspaPrivacyEngine.isLocalOrPrivateHttpUrl(targetUrl)) {
                                        val httpsUrl = targetUrl.replaceFirst("http://", "https://", ignoreCase = true)
                                        if (view != null) {
                                            com.example.util.WebViewSingleLoadGuard.markDispatched(view, navigationSessionId, httpsUrl)
                                            view.tag = Pair(httpsUrl, navigationSessionId)
                                            view.loadUrl(httpsUrl)
                                        }
                                        return true
                                    }

                                    if (viewModel.desktopModeEnabled.value) {
                                        val converted = KaspaPrivacyEngine.convertMobileUrlToDesktop(targetUrl)
                                        if (converted != targetUrl) {
                                            val headers = KaspaPrivacyEngine.getDesktopHeaders(true, defaultDeviceUa)
                                            if (view != null) {
                                                com.example.util.WebViewSingleLoadGuard.markDispatched(view, navigationSessionId, converted)
                                                view.tag = Pair(converted, navigationSessionId)
                                                view.loadUrl(converted, headers)
                                            }
                                            return true
                                        }
                                    }

                                    val handled = handleDeepLinkOrNavigate(view, targetUrl, false)
                                    if (handled) {
                                        return true
                                    }

                                    return false
                                }

                                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                                    super.onReceivedError(view, request, error)
                                    val failingUrl = request?.url?.toString() ?: view?.url ?: ""
                                    val errorDesc = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                                        error?.description?.toString().orEmpty()
                                    } else {
                                        ""
                                    }
                                    if (errorDesc.contains("ERR_ABORTED", ignoreCase = true) ||
                                        errorDesc.contains("ERR_BLOCKED_BY_CLIENT", ignoreCase = true)
                                    ) {
                                        return
                                    }
                                    if (failingUrl.startsWith("market://", ignoreCase = true) ||
                                        failingUrl.startsWith("intent://", ignoreCase = true) ||
                                        failingUrl.startsWith("snssdk", ignoreCase = true) ||
                                        failingUrl.startsWith("tiktok:", ignoreCase = true) ||
                                        failingUrl.startsWith("aweme:", ignoreCase = true) ||
                                        failingUrl.startsWith("bytedance:", ignoreCase = true) ||
                                        failingUrl.contains("play.google.com") ||
                                        failingUrl.contains("apps.apple.com") ||
                                        failingUrl.contains("onelink.me") ||
                                        failingUrl.contains("adjust.com")
                                    ) {
                                        return
                                    }
                                    if (request == null || request.isForMainFrame) {
                                        val activeExpectedUrl = progressTracker.state.value.activeUrl
                                            ?: view?.url
                                            ?: currentResource?.url
                                        if (failingUrl.isNotBlank() &&
                                            !activeExpectedUrl.isNullOrBlank() &&
                                            com.example.util.ToolbarProgressTracker.isTrackableUrl(activeExpectedUrl) &&
                                            !com.example.util.BrowserTabWebViewManager.isSameUrl(failingUrl, activeExpectedUrl) &&
                                            !com.example.util.BrowserTabWebViewManager.isSameUrl(failingUrl, view?.url)
                                        ) {
                                            return
                                        }
                                        isWebLoading = false
                                        hasMainPageFinished = true
                                        progressTracker.finishNavigation()
                                        viewModel.setIsLoading(false)
                                        (view?.parent as? androidx.swiperefreshlayout.widget.SwipeRefreshLayout)?.isRefreshing = false
                                        if (failingUrl.startsWith("http://", ignoreCase = true) || failingUrl.startsWith("https://", ignoreCase = true)) {
                                            val errorPage = com.example.util.KaspaWebViewConfigurator.generateErrorHtml(
                                                failingUrl = failingUrl,
                                                errorDescription = error?.description?.toString()
                                            )
                                            if (view != null) {
                                                com.example.util.WebViewSingleLoadGuard.markDispatched(view, navigationSessionId, "kaspa-error://offline/", "kaspa-error")
                                                view.tag = Pair("kaspa-error://offline/", navigationSessionId)
                                                view.loadDataWithBaseURL("kaspa-error://offline/", errorPage, "text/html", "UTF-8", failingUrl)
                                            }
                                        }
                                    }
                                }

                                override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                                    handler?.cancel()
                                    isWebLoading = false
                                    hasMainPageFinished = true
                                    progressTracker.finishNavigation()
                                    viewModel.setIsLoading(false)
                                    (view?.parent as? androidx.swiperefreshlayout.widget.SwipeRefreshLayout)?.isRefreshing = false
                                    val failingUrl = error?.url ?: ""
                                    val sslReason = when (error?.primaryError) {
                                        android.net.http.SslError.SSL_EXPIRED -> "The SSL certificate for this site has expired."
                                        android.net.http.SslError.SSL_IDMISMATCH -> "The SSL certificate host does not match the requested domain."
                                        android.net.http.SslError.SSL_UNTRUSTED -> "The certificate authority is untrusted or self-signed."
                                        android.net.http.SslError.SSL_NOTYETVALID -> "The SSL certificate is not yet valid."
                                        android.net.http.SslError.SSL_DATE_INVALID -> "The device or certificate clock/date is invalid."
                                        else -> "SSL Certificate handshake verification failed."
                                    }
                                    val sslWarningPage = com.example.util.KaspaWebViewConfigurator.generateSslErrorHtml(failingUrl, sslReason)
                                    if (view != null) {
                                        com.example.util.WebViewSingleLoadGuard.markDispatched(view, navigationSessionId, "kaspa-error://ssl/", "kaspa-ssl-error")
                                        view.loadDataWithBaseURL(null, sslWarningPage, "text/html", "UTF-8", null)
                                    }
                                }
                            }

                            webViewInstance = this
                        }
                        }

                        // Re-attach the Kaspa dApp bridge to preserved/restored WebViews as well as new ones.
                        // KaspaDappBridge.install is idempotent per WebView, so this does not duplicate listeners.
                        com.example.dapp.KaspaDappBridge.install(
                            context = ctx,
                            webView = webView,
                            viewModel = viewModel
                        )

                        com.example.security.PasswordAutofillBridge.install(
                            webView = webView,
                            onPasswordFormDetected = { event ->
                                activeAutofillEvent = event
                            },
                            onCredentialSubmitted = { pending ->
                                if (viewModel.offerToSavePasswords.value) {
                                    pendingCredentialSave = pending
                                }
                            }
                        )

                        com.example.network.KaspaWebAuthnBridge.install(
                            webView = webView,
                            scope = scope,
                            onPasskeyRecorded = { info ->
                                viewModel.recordPasskeyCredential(
                                    url = info.url,
                                    rpId = info.rpId,
                                    username = info.username,
                                    siteName = info.siteName
                                )
                            },
                            onStatusMessage = { msg -> viewModel.setStatusMessage(msg) },
                            onConfirmationRequired = { req -> pendingPasskeyConfirm = req },
                            onRecoveryNeeded = { rec -> pendingPasskeyRecovery = rec }
                        )

                        (webView.parent as? ViewGroup)?.removeView(webView)
                        addView(webView)
                        webViewInstance = webView
                        targetWebView = webView

                        if (!isNewlyCreated || savedBundle != null) {
                            com.example.util.BrowserStateLog.tabSwitch("Reusing preserved WebView for tab $currentTabId (current url=${webView.url})")
                            val existingUrl = webView.url
                            if (com.example.util.WebViewSingleLoadGuard.isUnloadedWebViewUrl(existingUrl)) {
                                com.example.util.WebViewSingleLoadGuard.clear(webView)
                            } else {
                                com.example.util.WebViewSingleLoadGuard.markDispatched(webView, navigationSessionId, existingUrl!!)
                            }
                            webView.tag = Pair(resource.url, navigationSessionId)
                            if (currentTab != null && (currentTab.scrollX > 0 || currentTab.scrollY > 0)) {
                                webView.scrollTo(currentTab.scrollX, currentTab.scrollY)
                                com.example.util.BrowserStateLog.restore("Restored scroll for tab $currentTabId to (${currentTab.scrollX}, ${currentTab.scrollY})")
                            }
                        }

                    }
                },
                update = { containerLayout ->
                    try {
                        val webView = (0 until containerLayout.childCount)
                            .mapNotNull { containerLayout.getChildAt(it) as? WebView }
                            .firstOrNull() ?: return@AndroidView

                        val swipeRefresh = containerLayout as? BrowserSwipeRefreshLayout
                        if (swipeRefresh != null) {
                            swipeRefresh.targetWebView = webView
                            if (!isWebLoading && swipeRefresh.isRefreshing) {
                                swipeRefresh.isRefreshing = false
                            }
                        }

                        webViewInstance = webView
                        canGoBack = webView.canGoBack()
                        canGoForward = webView.canGoForward()

                        if (isReaderMode) {
                            val readerBgInt = android.graphics.Color.parseColor("#0F172A")
                            if (lastUiConfigByWebView[webView] != "reader:$readerBgInt") {
                                containerLayout.setBackgroundColor(readerBgInt)
                                webView.setBackgroundColor(readerBgInt)
                                lastUiConfigByWebView[webView] = "reader:$readerBgInt"
                            }
                            swipeRefresh?.isEnabled = false
                            return@AndroidView
                        }

                        val activeBrowserBgInt = currentBgColor.toArgb()
                        val currentUrl = resource.url
                        val currentHost = KaspaPrivacyEngine.extractHostFast(currentUrl)
                        val allowAuthOrChallengeCookies = thirdPartyCookies ||
                            (currentHost != null && challengeCookieHosts.contains(currentHost)) ||
                            KaspaPrivacyEngine.isGoogleAuthUrl(currentUrl) ||
                            KaspaPrivacyEngine.isEssentialAuthOrCaptchaUrl(currentUrl)

                        // Memoize UI/WebView settings per WebView instance so Compose recompositions
                        // do zero redundant Binder/Cookie/Settings work during page rendering.
                        val configSignature = "$activeBrowserBgInt|$allowAuthOrChallengeCookies|$desktopModeEnabled|$webAuthEnabled"
                        if (lastUiConfigByWebView[webView] != configSignature) {
                            lastUiConfigByWebView[webView] = configSignature
                            containerLayout.setBackgroundColor(activeBrowserBgInt)
                            webView.setBackgroundColor(activeBrowserBgInt)
                            if (allowAuthOrChallengeCookies) {
                                android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
                            }
                            KaspaPrivacyEngine.applyUserAgentAndMetadata(webView.settings, desktopModeEnabled, defaultDeviceUa)
                            com.example.util.KaspaWebViewConfigurator.applyWebAuthenticationSupport(webView.settings, webAuthEnabled)
                        }

                        val isDirectHttp = resource.url.startsWith("http://", ignoreCase = true) || resource.url.startsWith("https://", ignoreCase = true)

                        if (isDirectHttp) {
                            val isWebStore = resource.url.contains("chromewebstore.google.com") || resource.url.contains("chrome.google.com/webstore")
                            val isRecentDownload = (resource.url == lastDownloadedUrl && (System.currentTimeMillis() - lastDownloadTimestamp < 30000L))
                            val dispatchedState = com.example.util.WebViewSingleLoadGuard.getDispatchedState(webView)
                            val shouldLoad = com.example.util.WebViewSingleLoadGuard.shouldDispatchHttpLoad(
                                currentState = dispatchedState,
                                sessionId = navigationSessionId,
                                targetUrl = resource.url,
                                webViewCurrentUrl = webView.url
                            )

                            if (!shouldLoad) {
                                com.example.util.BrowserStateLog.loadUrl("Single-load guard skipped duplicate load for session=$navigationSessionId (${resource.url})")
                            } else if (!isRecentDownload) {
                                val finalUrl = if (httpsOnlyMode && resource.url.startsWith("http://", ignoreCase = true) && !KaspaPrivacyEngine.isLocalOrPrivateHttpUrl(resource.url)) {
                                    resource.url.replaceFirst("http://", "https://", ignoreCase = true)
                                } else {
                                    resource.url
                                }
                                com.example.util.BrowserStateLog.loadUrl("Navigating tab once to $finalUrl (session=$navigationSessionId)")
                                com.example.util.WebViewSingleLoadGuard.markDispatched(webView, navigationSessionId, finalUrl)
                                webView.tag = Pair(finalUrl, navigationSessionId)
                                hasMainPageFinished = false
                                isWebLoading = true
                                progressTracker.startNavigation(finalUrl, sessionId = navigationSessionId)
                                val desktopHeaders = KaspaPrivacyEngine.getDesktopHeaders(desktopModeEnabled || isWebStore, defaultDeviceUa)
                                webView.loadUrl(finalUrl, desktopHeaders)
                            }
                        } else {
                            val cidKey = if (resource.cid.isNotBlank()) resource.cid else "kaspa"
                            val loadKey = "${resource.url}_$cidKey"
                            val dispatchedState = com.example.util.WebViewSingleLoadGuard.getDispatchedState(webView)
                            val shouldLoadData = com.example.util.WebViewSingleLoadGuard.shouldDispatchDataLoad(
                                currentState = dispatchedState,
                                sessionId = navigationSessionId,
                                dataLoadKey = loadKey
                            )

                            if (shouldLoadData) {
                                com.example.util.WebViewSingleLoadGuard.markDispatched(webView, navigationSessionId, resource.url, loadKey)
                                webView.tag = Pair(loadKey, navigationSessionId)
                                val isSearch = resource.url.startsWith("kaspa://search", ignoreCase = true) ||
                                    resource.url.startsWith("https://search", ignoreCase = true) ||
                                    resource.url.startsWith("http://search", ignoreCase = true)

                                val isLocalKaspaResource = resource.url.startsWith("kaspa://", ignoreCase = true) ||
                                    resource.url.startsWith("kas://", ignoreCase = true) ||
                                    resource.url.startsWith("kns://", ignoreCase = true) ||
                                    resource.url.startsWith("kaspa:", ignoreCase = true)

                                val baseUrl = when {
                                    isLocalKaspaResource -> "https://kaspa.local/"
                                    !isSearch && resource.cid.isNotBlank() -> "https://${resource.cid}.ipfs.dweb.link/"
                                    resource.url.isNotBlank() -> resource.url
                                    else -> "about:blank"
                                }
                                webView.loadDataWithBaseURL(
                                    baseUrl,
                                    resource.content,
                                    "text/html",
                                    "UTF-8",
                                    baseUrl
                                )
                                isWebLoading = false
                                hasMainPageFinished = true
                                progressTracker.finishNavigation()
                                viewModel.setIsLoading(false)
                            }
                        }
                    } catch (e: Throwable) {
                        android.util.Log.w("BrowserGatewayScreen", "Error during webView update: ${e.message}")
                    }
                },
                onRelease = { containerLayout ->
                    val swipeRefresh = containerLayout as? BrowserSwipeRefreshLayout
                    swipeRefresh?.targetWebView = null
                    swipeRefresh?.setOnRefreshListener(null)
                    swipeRefresh?.setOnChildScrollUpCallback(null)
                    val webView = (0 until containerLayout.childCount)
                        .mapNotNull { containerLayout.getChildAt(it) as? WebView }
                        .firstOrNull()
                    if (webView != null) {
                        val tabId = activeTabId ?: ""
                        if (tabId.isNotBlank()) {
                            try {
                                viewModel.updateTabScroll(tabId, webView.scrollX, webView.scrollY)
                                viewModel.webViewTabManager.saveTabBundle(tabId)
                            } catch (_: Throwable) {}
                        }
                        com.example.util.BrowserStateLog.save("Preserved WebView on UI release for tab $tabId (no reload/destroy)")
                        try {
                            containerLayout.removeView(webView)
                        } catch (_: Throwable) {}
                    }
                },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
            } else {
                // NATIVE DOCUMENT READER: Markdown / Text / Source Code
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, SurfaceCardBorder)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = resource.title,
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimary,
                                        fontSize = 15.sp
                                    )
                                    Text(
                                        text = resource.url,
                                        color = ElectricCyan,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }

                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = SurfaceCard,
                                    modifier = Modifier.clickable { viewSourceMode = !viewSourceMode }
                                ) {
                                    Text(
                                        text = if (viewSourceMode) "Raw Payload" else "Markdown Document",
                                        fontSize = 10.sp,
                                        color = EmeraldMesh,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))
                            HorizontalDivider(color = SurfaceCardBorder)
                            Spacer(modifier = Modifier.height(12.dp))

                            Text(
                                text = resource.content,
                                fontSize = 13.sp,
                                lineHeight = 20.sp,
                                color = TextPrimary,
                                fontFamily = if (viewSourceMode) FontFamily.Monospace else FontFamily.Default
                            )

                            Spacer(modifier = Modifier.height(16.dp))

                            // Action Bar
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${(resource.sizeBytes / 1024.0).let { "%.1f KB".format(it) }} • ${resource.contentType}",
                                    fontSize = 11.sp,
                                    color = TextMuted
                                )

                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    IconButton(
                                        onClick = { clipboardManager.setText(AnnotatedString(resource.cid)) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy CID", tint = TextSecondary, modifier = Modifier.size(15.dp))
                                    }

                                    IconButton(
                                        onClick = {
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_SUBJECT, resource.title)
                                                putExtra(Intent.EXTRA_TEXT, "${resource.title}\n${resource.url}\nCID: ${resource.cid}\n\n${resource.content}")
                                            }
                                            context.startActivity(Intent.createChooser(shareIntent, "Share"))
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Default.Share, contentDescription = "Share", tint = TextSecondary, modifier = Modifier.size(15.dp))
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Floating Audit Card
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = SurfaceDark,
                        border = androidx.compose.foundation.BorderStroke(1.dp, SurfaceCardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.setTab(com.example.viewmodel.AppTab.TRAFFIC_AUDIT) }
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Security, contentDescription = null, tint = EmeraldMesh, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Cryptographic Verification & Route",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                            }
                            Text(
                                text = "${resource.latencyMs}ms",
                                fontSize = 11.sp,
                                color = TextMuted
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                }
            }

            // Chrome & Brave-style scoped top-edge progress indicator (single smooth monotonic pass)
            com.example.util.ChromeStyleLoadingProgressBar(
                tracker = progressTracker,
                modifier = Modifier.align(Alignment.TopCenter)
            )

            // Compact Floating Page Translator Bar (overlays top of viewport without pushing webpage down)
            val isTopBarShown = !isStandalonePwaMode && (currentResource != null || isInputFocused)
            PageTranslatorBar(
                isVisible = showTranslateBar && !isOfflineArcade,
                selectedTargetLanguage = selectedTargetLanguage,
                isTranslated = isPageTranslated,
                isTranslating = isTranslating,
                onSelectLanguage = { selectedTargetLanguage = it },
                onTranslate = { lang -> executeInPageTranslation(lang) },
                onRevert = { revertPageTranslation() },
                onClose = {
                    showTranslateBar = false
                    isTranslating = false
                },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .then(if (!isTopBarShown) Modifier.statusBarsPadding() else Modifier)
            )

            val recoveryEvent = pendingPasskeyRecovery
            if (recoveryEvent != null && !isInputFocused && !isReaderMode) {
                PasskeyRecoveryBar(
                    event = recoveryEvent,
                    matchingPasswordCredentials = matchingAutofillCredentials,
                    onContinueInCustomTab = {
                        com.example.engine.BrowserEngineManager.openInCustomTab(context, recoveryEvent.url)
                        pendingPasskeyRecovery = null
                    },
                    onOpenPasskeySetup = {
                        pendingPasskeyRecovery = null
                        viewModel.setShowWebAuthnRpIdDialog(true)
                    },
                    onUseSavedPassword = { cred ->
                        val rawPass = viewModel.decryptVaultPassword(cred)
                        if (rawPass != null) {
                            com.example.security.PasswordAutofillBridge.fillCredentials(
                                webViewInstance,
                                cred.username,
                                rawPass,
                                expectedHost = cred.host
                            )
                            viewModel.markVaultCredentialUsed(cred.id)
                            pendingPasskeyRecovery = null
                            viewModel.setStatusMessage("Filled saved password for ${cred.host}")
                        } else {
                            viewModel.setStatusMessage("Could not decrypt saved password")
                        }
                    },
                    onDismiss = { pendingPasskeyRecovery = null },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            } else if (currentResource != null && !isInputFocused && !isReaderMode &&
                ((pendingCredentialSave != null && offerToSavePasswords) ||
                    (activeAutofillEvent != null &&
                        (matchingAutofillCredentials.isNotEmpty() || activeAutofillEvent?.isNewPasswordField == true)))
            ) {
                BrowserAutofillBar(
                    pendingSave = pendingCredentialSave,
                    matchingCredentials = matchingAutofillCredentials,
                    showGeneratorSuggestion = activeAutofillEvent?.isNewPasswordField == true || matchingAutofillCredentials.isEmpty(),
                    isVaultUnlocked = isVaultUnlocked,
                    autoSignInEnabled = autoSignInEnabled,
                    offerToSavePasswords = offerToSavePasswords,
                    breachedCredentials = breachedCredentials,
                    onUnlockAndFill = { cred ->
                        viewModel.unlockVault()
                        val rawPass = viewModel.decryptVaultPassword(cred)
                        if (rawPass != null) {
                            com.example.security.PasswordAutofillBridge.fillCredentials(
                                webViewInstance,
                                cred.username,
                                rawPass,
                                expectedHost = cred.host
                            )
                            viewModel.markVaultCredentialUsed(cred.id)
                            activeAutofillEvent = null
                        } else {
                            viewModel.setStatusMessage("Could not decrypt saved password")
                        }
                    },
                    onFillGeneratedPassword = { genPass ->
                        com.example.security.PasswordAutofillBridge.fillGeneratedPassword(webViewInstance, genPass)
                        viewModel.setStatusMessage("Strong password filled — submit form to save to Vault")
                    },
                    onSavePending = { pending ->
                        viewModel.saveVaultPassword(
                            url = pending.url,
                            siteName = pending.siteName,
                            username = pending.username,
                            rawPassword = pending.password
                        )
                        pendingCredentialSave = null
                    },
                    onDismissPendingSave = { pendingCredentialSave = null },
                    onDismissAutofill = {
                        activeAutofillEvent = null
                        matchingAutofillCredentials = emptyList()
                    },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }

            pendingPasskeyConfirm?.let { confirmReq ->
                PasskeyConfirmationDialog(
                    request = confirmReq,
                    onApprove = {
                        pendingPasskeyConfirm = null
                        confirmReq.onDecision(true)
                    },
                    onDecline = {
                        pendingPasskeyConfirm = null
                        confirmReq.onDecision(false)
                    }
                )
            }
        }

            // FULL-SCREEN PROFESSIONAL SEARCH OVERLAY PANEL
            if (isInputFocused) {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null
                        ) {
                            isInputFocused = false
                            focusManager.clearFocus()
                        },
                    color = Color.Transparent
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        // Quick Action Buttons Row (Paste / Copy)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val clipText = try { clipboardManager.getText()?.text } catch (_: Exception) { null }
                            if (!clipText.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = SurfaceCard,
                                    border = androidx.compose.foundation.BorderStroke(1.dp, SurfaceCardBorder),
                                    modifier = Modifier.clickable {
                                        val pasted = clipText.trim()
                                        viewModel.setUrlInput(pasted)
                                        textFieldValue = androidx.compose.ui.text.input.TextFieldValue(
                                            text = pasted,
                                            selection = androidx.compose.ui.text.TextRange(pasted.length)
                                        )
                                        viewModel.onUserSubmitUrl(pasted)
                                        isInputFocused = false
                                        focusManager.clearFocus()
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ContentPaste,
                                            contentDescription = null,
                                            tint = ElectricCyan,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Paste from clipboard",
                                            color = TextPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }

                            if (urlInput.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = SurfaceCard,
                                    border = androidx.compose.foundation.BorderStroke(1.dp, SurfaceCardBorder),
                                    modifier = Modifier.clickable {
                                        try {
                                            clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(urlInput))
                                            viewModel.setStatusMessage("URL copied to clipboard")
                                        } catch (_: Exception) {}
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ContentCopy,
                                            contentDescription = null,
                                            tint = EmeraldMesh,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Copy link",
                                            color = TextPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        val currentTyping = textFieldValue.text.trim()
                        val query = currentTyping.lowercase()
                        val liveFetchedSuggestions by viewModel.liveSuggestions.collectAsState()

                        LaunchedEffect(query) {
                            val trimmedQuery = query.trim()
                            if (trimmedQuery.length < 2 ||
                                trimmedQuery.startsWith("http://", ignoreCase = true) ||
                                trimmedQuery.startsWith("https://", ignoreCase = true)
                            ) {
                                viewModel.fetchSearchSuggestions(trimmedQuery)
                            } else {
                                kotlinx.coroutines.delay(300)
                                viewModel.fetchSearchSuggestions(trimmedQuery)
                            }
                        }

                        // Smart Omnibar Intelligent Resolvers (Instantaneous Real-Time Feedback on Keystroke)
                        val mathResult = remember(currentTyping) { com.example.omnibar.SmartOmnibarEngine.evaluateMath(currentTyping) }
                        val isKaspaPrice = remember(query) { com.example.omnibar.SmartOmnibarEngine.isKaspaPriceQuery(query) }
                        var marketData by remember { mutableStateOf(com.example.omnibar.KaspaMarketData()) }
                        LaunchedEffect(isKaspaPrice) {
                            if (isKaspaPrice) {
                                marketData = com.example.omnibar.SmartOmnibarEngine.getLiveMarketData()
                            }
                        }
                        val isBuyKaspa = remember(query) { com.example.omnibar.SmartOmnibarEngine.isBuyKaspaQuery(query) }
                        val typoCorrection = remember(query) { com.example.omnibar.SmartOmnibarEngine.findTypoCorrection(query) }
                        val websitePreview = remember(currentTyping) { com.example.omnibar.SmartOmnibarEngine.getWebsitePreview(currentTyping) }
                        var expandedPreviewUrl by remember { mutableStateOf<String?>(null) }

                        if (expandedPreviewUrl != null) {
                            com.example.ui.components.WebsiteLivePreviewModal(
                                previewUrl = expandedPreviewUrl!!,
                                onOpenFullPage = { url ->
                                    expandedPreviewUrl = null
                                    viewModel.setUrlInput(url)
                                    textFieldValue = androidx.compose.ui.text.input.TextFieldValue(
                                        text = url,
                                        selection = androidx.compose.ui.text.TextRange(url.length)
                                    )
                                    viewModel.onUserSubmitUrl(url)
                                    isInputFocused = false
                                    focusManager.clearFocus()
                                },
                                onDismiss = {
                                    expandedPreviewUrl = null
                                }
                            )
                        }

                        // 1. Instant Math Calculator Result Card
                        if (mathResult != null) {
                            SmartMathCard(
                                result = mathResult,
                                onCopy = { ans ->
                                    try {
                                        clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(ans))
                                        viewModel.setStatusMessage("Result copied: $ans")
                                    } catch (_: Exception) {}
                                },
                                onApply = { ans ->
                                    viewModel.setUrlInput(ans)
                                    textFieldValue = androidx.compose.ui.text.input.TextFieldValue(
                                        text = ans,
                                        selection = androidx.compose.ui.text.TextRange(ans.length)
                                    )
                                }
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                        }

                        // 2. Real-Time Kaspa Price & Market Ticker Card
                        if (isKaspaPrice) {
                            KaspaPriceMarketCard(
                                marketData = marketData,
                                onBuyKaspa = {
                                    val buyUrl = "https://www.mexc.com/exchange/KAS_USDT"
                                    viewModel.setUrlInput(buyUrl)
                                    textFieldValue = androidx.compose.ui.text.input.TextFieldValue(
                                        text = buyUrl,
                                        selection = androidx.compose.ui.text.TextRange(buyUrl.length)
                                    )
                                    viewModel.onUserSubmitUrl(buyUrl)
                                    isInputFocused = false
                                    focusManager.clearFocus()
                                },
                                onOpenChart = {
                                    val chartUrl = "https://www.coingecko.com/en/coins/kaspa"
                                    viewModel.setUrlInput(chartUrl)
                                    textFieldValue = androidx.compose.ui.text.input.TextFieldValue(
                                        text = chartUrl,
                                        selection = androidx.compose.ui.text.TextRange(chartUrl.length)
                                    )
                                    viewModel.onUserSubmitUrl(chartUrl)
                                    isInputFocused = false
                                    focusManager.clearFocus()
                                }
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                        }

                        // 3. Where to Buy Kaspa Direct Action Gateway
                        if (isBuyKaspa) {
                            BuyKaspaGatewayCard(
                                options = com.example.omnibar.SmartOmnibarEngine.verifiedBuyOptions,
                                onSelectOption = { targetUrl ->
                                    viewModel.setUrlInput(targetUrl)
                                    textFieldValue = androidx.compose.ui.text.input.TextFieldValue(
                                        text = targetUrl,
                                        selection = androidx.compose.ui.text.TextRange(targetUrl.length)
                                    )
                                    viewModel.onUserSubmitUrl(targetUrl)
                                    isInputFocused = false
                                    focusManager.clearFocus()
                                }
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                        }

                        // 4. Smart Typo Correction ("Did You Mean?")
                        if (!typoCorrection.isNullOrBlank() && typoCorrection != query) {
                            DidYouMeanBanner(
                                suggestion = typoCorrection,
                                onApplySuggestion = { corrected ->
                                    viewModel.setUrlInput(corrected)
                                    textFieldValue = androidx.compose.ui.text.input.TextFieldValue(
                                        text = corrected,
                                        selection = androidx.compose.ui.text.TextRange(corrected.length)
                                    )
                                    viewModel.onUserSubmitUrl(corrected)
                                    isInputFocused = false
                                    focusManager.clearFocus()
                                }
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                        }

                        // 5. Instant Website Real-Time Preview Card
                        if (websitePreview != null && !isKaspaPrice && !isBuyKaspa) {
                            WebsitePreviewCard(
                                preview = websitePreview,
                                onOpen = { targetUrl ->
                                    viewModel.setUrlInput(targetUrl)
                                    textFieldValue = androidx.compose.ui.text.input.TextFieldValue(
                                        text = targetUrl,
                                        selection = androidx.compose.ui.text.TextRange(targetUrl.length)
                                    )
                                    viewModel.onUserSubmitUrl(targetUrl)
                                    isInputFocused = false
                                    focusManager.clearFocus()
                                },
                                onCopyUrl = { targetUrl ->
                                    try {
                                        clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(targetUrl))
                                        viewModel.setStatusMessage("Website URL copied: $targetUrl")
                                    } catch (_: Exception) {}
                                },
                                onExpandPreview = { targetUrl ->
                                    expandedPreviewUrl = targetUrl
                                }
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                        }

                        val predefined = listOf(
                            Triple("kaspa.stream", "Kaspa BlockDAG Explorer", "kaspa.stream"),
                            Triple("kaspa.org", "Kaspa Proof-of-Work BlockDAG", "kaspa.org"),
                            Triple("kaspa.com", "Kaspa Ecosystem & Markets", "kaspa.com"),
                            Triple("kasrace.com", "Kasrace 4D Realtime Explorer", "kasrace.com"),
                            Triple("kaskad.live", "Kaskad Decentralized Network", "kaskad.live"),
                            Triple("dot.k", ".k Decentralized Kaspa Domains", "dot.k"),
                            Triple("reddit.com/r/kaspa", "Kaspa Reddit Community", "reddit.com/r/kaspa"),
                            Triple("discord.gg/kaspa", "Kaspa Discord Server", "discord.gg/kaspa")
                        )

                        val suggestionsList = remember(query, liveFetchedSuggestions) {
                            val list = mutableListOf<Triple<String, String, Boolean>>()
                            if (query.isNotEmpty()) {
                                list.add(Triple(query, "Search Keyword", true))

                                for (sug in liveFetchedSuggestions) {
                                    if (!sug.equals(query, ignoreCase = true)) {
                                        list.add(Triple(sug, "Search Suggestion", true))
                                    }
                                }

                                if (query.contains(".") || query.startsWith("http")) {
                                    val directUrl = if (query.startsWith("http")) query else "https://$query"
                                    list.add(Triple(directUrl, "Open Website", false))
                                }

                                val matches = predefined.filter {
                                    it.first.contains(query) || it.second.lowercase().contains(query)
                                }
                                for (m in matches) {
                                    list.add(Triple(m.second, m.first, false))
                                }
                            } else {
                                for (p in predefined) {
                                    list.add(Triple(p.second, p.first, false))
                                }
                            }
                            list
                        }

                        Text(
                            text = if (query.isEmpty()) "Quick Navigation" else "Search Suggestions",
                            color = TextMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                        )

                        suggestionsList.take(8).forEach { item ->
                            val isSearch = item.third
                            val mainTitle = item.first
                            val subtitleText = item.second

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = SurfaceCard,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp)
                                    .clickable {
                                        viewModel.setUrlInput(mainTitle)
                                        textFieldValue = androidx.compose.ui.text.input.TextFieldValue(
                                            text = mainTitle,
                                            selection = androidx.compose.ui.text.TextRange(mainTitle.length)
                                        )
                                        viewSourceMode = false
                                        viewModel.onUserSubmitUrl(mainTitle)
                                        isInputFocused = false
                                        focusManager.clearFocus()
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .background(SurfaceDark),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (isSearch) Icons.Default.Search else Icons.Default.Language,
                                            contentDescription = null,
                                            tint = ElectricCyan,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = mainTitle,
                                            color = TextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = subtitleText,
                                            color = TextMuted,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = null,
                                        tint = TextMuted,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

    // Install Sheet (matching download UL pattern, with Install, Shortcut, and Button)
    if (showInstallSheet) {
        ModalBottomSheet(
            onDismissRequest = { showInstallSheet = false },
            sheetState = installSheetState,
            containerColor = SurfaceDark,
            tonalElevation = 8.dp,
            dragHandle = {
                Box(
                    modifier = Modifier
                        .padding(vertical = 10.dp)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(SurfaceCardBorder)
                )
            }
        ) {
            InstallSheetContent(
                viewModel = viewModel,
                currentResource = currentResource,
                urlInput = urlInput,
                onClose = {
                    scope.launch { installSheetState.hide() }.invokeOnCompletion { showInstallSheet = false }
                }
            )
        }
    }

    // Real Web3 DApp Prompt Bottom Sheet (Connect, Sign, Tokens)
    val dappPrompt by viewModel.dappPromptState.collectAsState()
    if (dappPrompt != null) {
        DappPromptBottomSheet(
            prompt = dappPrompt!!,
            onDismiss = {
                val current = dappPrompt
                if (current != null) {
                    when (current) {
                        is com.example.viewmodel.DecentralViewModel.DappPromptState.Connect -> current.onReject()
                        is com.example.viewmodel.DecentralViewModel.DappPromptState.SignTransaction -> current.onReject()
                        is com.example.viewmodel.DecentralViewModel.DappPromptState.SignMessage -> current.onReject()
                        is com.example.viewmodel.DecentralViewModel.DappPromptState.NoWallet -> current.onReject()
                        is com.example.viewmodel.DecentralViewModel.DappPromptState.UnlockWallet -> current.onReject()
                    }
                }
                viewModel.dappPromptState.value = null
            }
        )
    }






    if (showPhotoThemeDialog) {
        com.example.ui.theme.PhotoThemeSelectorDialog(
            currentTheme = currentPhotoTheme,
            isAutoRotate = isAutoRotatePhotoTheme,
            onSelectTheme = { viewModel.selectPhotoTheme(it) },
            onToggleAutoRotate = { viewModel.toggleAutoRotatePhotoTheme(it) },
            onDismissRequest = { showPhotoThemeDialog = false }
        )
    }

    // Browser Background Theme Customization Dialog & Color Selector
    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            containerColor = SurfaceDark,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Palette, contentDescription = null, tint = ElectricCyan)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Customize Browser Background", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Select a background color or curated theme for your browser:", color = TextSecondary, fontSize = 12.sp)

                    Text("Quick Color Palette", color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val colorSwatches = listOf(
                            "#000000", "#12141C", "#0F172A", "#042F2E",
                            "#1E1035", "#292524", "#0F2027", "#1E293B", "#FFFFFF"
                        )
                        colorSwatches.forEach { hex ->
                            val parsedColor = try {
                                Color(android.graphics.Color.parseColor(hex))
                            } catch (_: Exception) { Color.DarkGray }

                            val isSelected = browserTheme == "custom_hex" && customBgColorHex.equals(hex, ignoreCase = true)

                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(parsedColor)
                                    .border(
                                        width = if (isSelected) 2.5.dp else 1.dp,
                                        color = if (isSelected) ElectricCyan else SurfaceCardBorder,
                                        shape = CircleShape
                                    )
                                    .clickable {
                                        saveBrowserTheme("custom_hex", hex)
                                    }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = customBgColorHex,
                            onValueChange = { newHex ->
                                customBgColorHex = newHex
                                if (newHex.length >= 6) {
                                    saveBrowserTheme("custom_hex", newHex)
                                }
                            },
                            label = { Text("Custom Color Hex", color = TextMuted, fontSize = 11.sp) },
                            placeholder = { Text("#12141C", color = TextMuted) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = ElectricCyan,
                                unfocusedBorderColor = SurfaceCardBorder,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            )
                        )

                        val previewColor = try {
                            val h = customBgColorHex.trim().removePrefix("#")
                            val p = if (h.length == 6) "FF$h" else h
                            Color(android.graphics.Color.parseColor("#$p"))
                        } catch (_: Exception) { Color.Transparent }

                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(previewColor)
                                .border(1.dp, SurfaceCardBorder, RoundedCornerShape(8.dp))
                        )
                    }

                    HorizontalDivider(color = SurfaceCardBorder, modifier = Modifier.padding(vertical = 2.dp))

                    Text("Curated Preset Themes", color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)

                    ThemeOptionCard(
                        title = "Dropbox Cardboard Grid",
                        subtitle = "Professional isometric dot-matrix pattern (#181B24)",
                        isSelected = browserTheme == "dropbox_pattern",
                        onClick = { saveBrowserTheme("dropbox_pattern", "#181B24") }
                    )
                    ThemeOptionCard(
                        title = "Kaspa Matrix",
                        subtitle = "Teal grid on deep obsidian (#0C131D)",
                        isSelected = browserTheme == "kaspa_matrix",
                        onClick = { saveBrowserTheme("kaspa_matrix", "#0C131D") }
                    )
                    ThemeOptionCard(
                        title = "Classic Dark Slate",
                        subtitle = "Standard clean dark background (#12141C)",
                        isSelected = browserTheme == "classic_dark",
                        onClick = { saveBrowserTheme("classic_dark", "#12141C") }
                    )
                    ThemeOptionCard(
                        title = "OLED Obsidian Black",
                        subtitle = "Deep pure black (#000000) for high contrast",
                        isSelected = browserTheme == "oled_obsidian",
                        onClick = { saveBrowserTheme("oled_obsidian", "#000000") }
                    )
                    ThemeOptionCard(
                        title = "Aurora Indigo Gradient",
                        subtitle = "Subtle deep indigo and blue gradient",
                        isSelected = browserTheme == "aurora_gradient",
                        onClick = { saveBrowserTheme("aurora_gradient", "#0F172A") }
                    )
                    ThemeOptionCard(
                        title = "Teal Slate Gradient",
                        subtitle = "Deep teal and slate gradient",
                        isSelected = browserTheme == "cyber_gradient",
                        onClick = { saveBrowserTheme("cyber_gradient", "#042F2E") }
                    )
                    ThemeOptionCard(
                        title = "Warm Sepia Coffee",
                        subtitle = "Relaxing warm dark sepia tone (#292524)",
                        isSelected = browserTheme == "warm_sepia",
                        onClick = { saveBrowserTheme("warm_sepia", "#292524") }
                    )
                    ThemeOptionCard(
                        title = "Midnight Violet",
                        subtitle = "Deep purple dark canvas (#1E1035)",
                        isSelected = browserTheme == "midnight_purple",
                        onClick = { saveBrowserTheme("midnight_purple", "#1E1035") }
                    )
                    ThemeOptionCard(
                        title = "Soft Light Slate",
                        subtitle = "Soft slate dark blue (#1E293B)",
                        isSelected = browserTheme == "soft_slate",
                        onClick = { saveBrowserTheme("soft_slate", "#1E293B") }
                    )
                    ThemeOptionCard(
                        title = "Crisp Light Canvas",
                        subtitle = "Clean light background (#FFFFFF)",
                        isSelected = browserTheme == "pure_white",
                        onClick = { saveBrowserTheme("pure_white", "#FFFFFF") }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) {
                    Text("Done", color = ElectricCyan, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // HTML5 FULLSCREEN VIDEO CONTAINER OVERLAY
    customVideoView?.let { activeVideoView ->
        androidx.activity.compose.BackHandler {
            exitFullscreenVideo(invokeCallback = true)
        }
        androidx.compose.runtime.DisposableEffect(activeVideoView) {
            com.example.util.FullscreenVideoController.setImmersiveFullscreen(
                context,
                fullscreenLandscape = true
            )
            onDispose {
                com.example.util.FullscreenVideoController.detachCustomView(activeVideoView)
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .zIndex(9999f)
        ) {
            androidx.compose.runtime.key(activeVideoView) {
                AndroidView(
                    factory = { viewCtx ->
                        android.widget.FrameLayout(viewCtx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            setBackgroundColor(android.graphics.Color.BLACK)
                            com.example.util.FullscreenVideoController.attachCustomViewToContainer(
                                this,
                                activeVideoView
                            )
                        }
                    },
                    update = { container ->
                        com.example.util.FullscreenVideoController.attachCustomViewToContainer(
                            container,
                            activeVideoView
                        )
                    },
                    onRelease = { container ->
                        container.removeAllViews()
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = {
                        com.example.util.FullscreenVideoController.toggleOrientationWhileFullscreen(context)
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Default.ScreenRotation,
                        contentDescription = "Rotate Fullscreen Video",
                        tint = Color.White
                    )
                }
                IconButton(
                    onClick = { exitFullscreenVideo(invokeCallback = true) },
                    modifier = Modifier
                        .size(48.dp)
                        .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close Fullscreen Video",
                        tint = Color.White
                    )
                }
            }
        }
    }

    // CUSTOM IN-BROWSER JS ALERTS, CONFIRMS, PROMPTS & LOCATION OVERLAYS
    if (jsAlertMessage != null) {
        AlertDialog(
            onDismissRequest = {
                jsAlertResult?.cancel()
                jsAlertMessage = null
                jsAlertResult = null
            },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Site Notification", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                }
            },
            text = {
                Text(jsAlertMessage ?: "", fontSize = 14.sp, color = TextSecondary)
            },
            confirmButton = {
                Button(
                    onClick = {
                        jsAlertResult?.confirm()
                        jsAlertMessage = null
                        jsAlertResult = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = ObsidianBg),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("OK", fontWeight = FontWeight.Bold)
                }
            },
            containerColor = SurfaceCard,
            shape = RoundedCornerShape(16.dp)
        )
    }

    if (jsConfirmMessage != null) {
        AlertDialog(
            onDismissRequest = {
                jsConfirmResult?.cancel()
                jsConfirmMessage = null
                jsConfirmResult = null
            },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Confirm Action", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                }
            },
            text = {
                Text(jsConfirmMessage ?: "", fontSize = 14.sp, color = TextSecondary)
            },
            confirmButton = {
                Button(
                    onClick = {
                        jsConfirmResult?.confirm()
                        jsConfirmMessage = null
                        jsConfirmResult = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = ObsidianBg),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Confirm", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        jsConfirmResult?.cancel()
                        jsConfirmMessage = null
                        jsConfirmResult = null
                    }
                ) {
                    Text("Cancel", color = TextMuted)
                }
            },
            containerColor = SurfaceCard,
            shape = RoundedCornerShape(16.dp)
        )
    }

    if (jsPromptMessage != null) {
        AlertDialog(
            onDismissRequest = {
                jsPromptResult?.cancel()
                jsPromptMessage = null
                jsPromptResult = null
            },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Site Request", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                }
            },
            text = {
                Column {
                    Text(jsPromptMessage ?: "", fontSize = 14.sp, color = TextSecondary)
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = jsPromptInputText,
                        onValueChange = { jsPromptInputText = it },
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ElectricCyan,
                            unfocusedBorderColor = SurfaceCardBorder,
                            focusedContainerColor = SurfaceDark,
                            unfocusedContainerColor = SurfaceDark,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        shape = RoundedCornerShape(8.dp)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        jsPromptResult?.confirm(jsPromptInputText)
                        jsPromptMessage = null
                        jsPromptResult = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = ObsidianBg),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Submit", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        jsPromptResult?.cancel()
                        jsPromptMessage = null
                        jsPromptResult = null
                    }
                ) {
                    Text("Cancel", color = TextMuted)
                }
            },
            containerColor = SurfaceCard,
            shape = RoundedCornerShape(16.dp)
        )
    }

    if (pendingGeoOrigin != null) {
        AlertDialog(
            onDismissRequest = {
                pendingGeoCallback?.invoke(pendingGeoOrigin, false, false)
                pendingGeoOrigin = null
                pendingGeoCallback = null
            },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Location Permission Request", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                }
            },
            text = {
                Text(
                    text = "The website at \"$pendingGeoOrigin\" wants to access your device's physical location. DecentralNet isolates and protects your geolocation info.",
                    fontSize = 14.sp,
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingGeoCallback?.invoke(pendingGeoOrigin, true, true)
                        pendingGeoOrigin = null
                        pendingGeoCallback = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = ObsidianBg),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Allow Access", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingGeoCallback?.invoke(pendingGeoOrigin, false, false)
                        pendingGeoOrigin = null
                        pendingGeoCallback = null
                    }
                ) {
                    Text("Deny", color = TextMuted)
                }
            },
            containerColor = SurfaceCard,
            shape = RoundedCornerShape(16.dp)
        )
    }

    if (showLinkContextMenu && (longPressedLinkUrl != null || longPressedImageUrl != null)) {
        val linkUrl = longPressedLinkUrl ?: (longPressedImageUrl ?: "")
        val imageUrl = longPressedImageUrl
        val isImage = isLongPressedImage || imageUrl != null
        val hasSeparateLink = !longPressedLinkUrl.isNullOrBlank() && longPressedLinkUrl != imageUrl

        ModalBottomSheet(
            onDismissRequest = {
                showLinkContextMenu = false
                longPressedLinkUrl = null
                longPressedImageUrl = null
                longPressedImageTitle = null
                isLongPressedImage = false
            },
            sheetState = linkContextMenuSheetState,
            containerColor = SurfaceDark,
            tonalElevation = 8.dp,
            dragHandle = {
                Box(
                    modifier = Modifier
                        .padding(vertical = 10.dp)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(SurfaceCardBorder)
                )
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp)
            ) {
                // Header preview (100% like Chrome)
                if (isImage && !imageUrl.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(SurfaceCard)
                                .border(1.dp, SurfaceCardBorder, RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            AsyncImage(
                                model = imageUrl,
                                contentDescription = "Image preview",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            val displayTitle = if (!longPressedImageTitle.isNullOrBlank()) {
                                longPressedImageTitle
                            } else {
                                val clean = imageUrl.substringBefore("?").substringBefore("#")
                                val seg = clean.substringAfterLast("/")
                                if (seg.isNotBlank() && seg.length < 50 && !seg.contains("=")) seg else "Image"
                            }
                            Text(
                                text = displayTitle ?: "Image",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val hostDisplay = try {
                                val parsedUri = android.net.Uri.parse(imageUrl)
                                if (imageUrl.startsWith("data:", true)) "Embedded image"
                                else if (imageUrl.startsWith("blob:", true)) "Blob image"
                                else parsedUri.host ?: imageUrl
                            } catch (_: Exception) {
                                imageUrl
                            }
                            Text(
                                text = hostDisplay,
                                fontSize = 12.sp,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(SurfaceCard)
                                .border(1.dp, SurfaceCardBorder, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Link, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(22.dp))
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            val hostDisplay = try {
                                android.net.Uri.parse(linkUrl).host ?: linkUrl
                            } catch (_: Exception) {
                                linkUrl
                            }
                            Text(
                                text = hostDisplay,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = linkUrl,
                                fontSize = 12.sp,
                                color = ElectricCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                HorizontalDivider(color = SurfaceCardBorder, thickness = 1.dp)
                Spacer(modifier = Modifier.height(6.dp))

                // Actions
                if (isImage && !imageUrl.isNullOrBlank()) {
                    // 1. Download image
                    HubActionRow(
                        icon = Icons.Default.Download,
                        title = "Download image",
                        onClick = {
                            scope.launch { linkContextMenuSheetState.hide() }.invokeOnCompletion {
                                showLinkContextMenu = false
                                val target = imageUrl
                                longPressedLinkUrl = null
                                longPressedImageUrl = null
                                longPressedImageTitle = null
                                isLongPressedImage = false
                                executeImageDownload(context, target, viewModel, webViewInstance)
                            }
                        }
                    )

                    // 2. Share image
                    HubActionRow(
                        icon = Icons.Default.Share,
                        title = "Share image",
                        onClick = {
                            scope.launch { linkContextMenuSheetState.hide() }.invokeOnCompletion {
                                showLinkContextMenu = false
                                val target = imageUrl
                                longPressedLinkUrl = null
                                longPressedImageUrl = null
                                longPressedImageTitle = null
                                isLongPressedImage = false
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, target)
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "Share Image"))
                            }
                        }
                    )

                    // 3. Copy image address
                    HubActionRow(
                        icon = Icons.Default.ContentCopy,
                        title = "Copy image address",
                        onClick = {
                            scope.launch { linkContextMenuSheetState.hide() }.invokeOnCompletion {
                                showLinkContextMenu = false
                                val target = imageUrl
                                longPressedLinkUrl = null
                                longPressedImageUrl = null
                                longPressedImageTitle = null
                                isLongPressedImage = false
                                clipboardManager.setText(AnnotatedString(target))
                                viewModel.setStatusMessage("Image address copied to clipboard")
                                android.widget.Toast.makeText(context, "Image address copied", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    )

                    // If image is inside an anchor link:
                    if (hasSeparateLink && !longPressedLinkUrl.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        HorizontalDivider(color = SurfaceCardBorder, thickness = 1.dp)
                        Text(
                            text = "LINK",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextMuted,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                        )

                        HubActionRow(
                            icon = Icons.AutoMirrored.Filled.OpenInNew,
                            title = "Open link in new tab",
                            onClick = {
                                scope.launch { linkContextMenuSheetState.hide() }.invokeOnCompletion {
                                    showLinkContextMenu = false
                                    val target = longPressedLinkUrl ?: ""
                                    longPressedLinkUrl = null
                                    longPressedImageUrl = null
                                    longPressedImageTitle = null
                                    isLongPressedImage = false
                                    viewModel.createNewTab(target, "New Tab")
                                }
                            }
                        )

                        HubActionRow(
                            icon = Icons.AutoMirrored.Filled.OpenInNew,
                            title = "Open link in background tab",
                            onClick = {
                                scope.launch { linkContextMenuSheetState.hide() }.invokeOnCompletion {
                                    showLinkContextMenu = false
                                    val target = longPressedLinkUrl ?: ""
                                    longPressedLinkUrl = null
                                    longPressedImageUrl = null
                                    longPressedImageTitle = null
                                    isLongPressedImage = false
                                    viewModel.openBackgroundTab(target, "New Tab")
                                }
                            }
                        )

                        HubActionRow(
                            icon = Icons.Default.ContentCopy,
                            title = "Copy link address",
                            onClick = {
                                scope.launch { linkContextMenuSheetState.hide() }.invokeOnCompletion {
                                    showLinkContextMenu = false
                                    val target = longPressedLinkUrl ?: ""
                                    longPressedLinkUrl = null
                                    longPressedImageUrl = null
                                    longPressedImageTitle = null
                                    isLongPressedImage = false
                                    clipboardManager.setText(AnnotatedString(target))
                                    viewModel.setStatusMessage("Link address copied to clipboard")
                                    android.widget.Toast.makeText(context, "Link address copied", android.widget.Toast.LENGTH_SHORT).show()
                                }
                            }
                        )

                        HubActionRow(
                            icon = Icons.Default.Share,
                            title = "Share link",
                            onClick = {
                                scope.launch { linkContextMenuSheetState.hide() }.invokeOnCompletion {
                                    showLinkContextMenu = false
                                    val target = longPressedLinkUrl ?: ""
                                    longPressedLinkUrl = null
                                    longPressedImageUrl = null
                                    longPressedImageTitle = null
                                    isLongPressedImage = false
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, target)
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, "Share Link"))
                                }
                            }
                        )

                        HubActionRow(
                            icon = Icons.Default.Download,
                            title = "Download link",
                            onClick = {
                                scope.launch { linkContextMenuSheetState.hide() }.invokeOnCompletion {
                                    showLinkContextMenu = false
                                    val target = longPressedLinkUrl ?: ""
                                    longPressedLinkUrl = null
                                    longPressedImageUrl = null
                                    longPressedImageTitle = null
                                    isLongPressedImage = false
                                    if (target.isNotBlank()) {
                                        val filename = android.webkit.URLUtil.guessFileName(target, null, null)
                                        val downloadId = System.currentTimeMillis()
                                        val cookies = try { android.webkit.CookieManager.getInstance().getCookie(target) } catch (_: Exception) { null }
                                        val userAgent = try { webViewInstance?.settings?.userAgentString } catch (_: Exception) { null }
                                        val referer = try { webViewInstance?.url } catch (_: Exception) { null }
                                        viewModel.addDownload(downloadId, filename, target)
                                        viewModel.startDownload(context, downloadId, target, filename, cookies, userAgent, referer)
                                        viewModel.setStatusMessage("Download started: $filename")
                                        android.widget.Toast.makeText(context, "Downloading $filename", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        )
                    }
                } else {
                    // Pure Link actions
                    HubActionRow(
                        icon = Icons.Default.Add,
                        title = "Open link in new tab",
                        onClick = {
                            scope.launch { linkContextMenuSheetState.hide() }.invokeOnCompletion {
                                showLinkContextMenu = false
                                val target = linkUrl
                                longPressedLinkUrl = null
                                longPressedImageUrl = null
                                longPressedImageTitle = null
                                isLongPressedImage = false
                                viewModel.createNewTab(target, "New Tab")
                            }
                        }
                    )

                    HubActionRow(
                        icon = Icons.AutoMirrored.Filled.OpenInNew,
                        title = "Open link in background tab",
                        onClick = {
                            scope.launch { linkContextMenuSheetState.hide() }.invokeOnCompletion {
                                showLinkContextMenu = false
                                val target = linkUrl
                                longPressedLinkUrl = null
                                longPressedImageUrl = null
                                longPressedImageTitle = null
                                isLongPressedImage = false
                                viewModel.openBackgroundTab(target, "New Tab")
                            }
                        }
                    )

                    HubActionRow(
                        icon = Icons.Default.ContentCopy,
                        title = "Copy link address",
                        onClick = {
                            scope.launch { linkContextMenuSheetState.hide() }.invokeOnCompletion {
                                showLinkContextMenu = false
                                val target = linkUrl
                                longPressedLinkUrl = null
                                longPressedImageUrl = null
                                longPressedImageTitle = null
                                isLongPressedImage = false
                                clipboardManager.setText(AnnotatedString(target))
                                viewModel.setStatusMessage("Link address copied to clipboard")
                                android.widget.Toast.makeText(context, "Link address copied", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    )

                    HubActionRow(
                        icon = Icons.Default.Share,
                        title = "Share link",
                        onClick = {
                            scope.launch { linkContextMenuSheetState.hide() }.invokeOnCompletion {
                                showLinkContextMenu = false
                                val target = linkUrl
                                longPressedLinkUrl = null
                                longPressedImageUrl = null
                                longPressedImageTitle = null
                                isLongPressedImage = false
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, target)
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "Share Link"))
                            }
                        }
                    )

                    HubActionRow(
                        icon = Icons.Default.Download,
                        title = "Download link",
                        onClick = {
                            scope.launch { linkContextMenuSheetState.hide() }.invokeOnCompletion {
                                showLinkContextMenu = false
                                val target = linkUrl
                                longPressedLinkUrl = null
                                longPressedImageUrl = null
                                longPressedImageTitle = null
                                isLongPressedImage = false
                                if (target.isNotBlank()) {
                                    val filename = android.webkit.URLUtil.guessFileName(target, null, null)
                                    val downloadId = System.currentTimeMillis()
                                    val cookies = try { android.webkit.CookieManager.getInstance().getCookie(target) } catch (_: Exception) { null }
                                    val userAgent = try { webViewInstance?.settings?.userAgentString } catch (_: Exception) { null }
                                    val referer = try { webViewInstance?.url } catch (_: Exception) { null }
                                    viewModel.addDownload(downloadId, filename, target)
                                    viewModel.startDownload(context, downloadId, target, filename, cookies, userAgent, referer)
                                    viewModel.setStatusMessage("Download started: $filename")
                                    android.widget.Toast.makeText(context, "Downloading $filename", android.widget.Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    )
                }
            }
        }
    }

    // MULTI-TAB SWITCHER FULL-SCREEN OVERLAY
    if (showTabSwitcher) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = ObsidianBg
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
            ) {
                // Header Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ComicIconBadgeButton(
                        onClick = { showTabSwitcher = false },
                        containerColor = SurfaceCard,
                        borderColor = ComicInkRim,
                        sizeDp = 38.dp
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = "${maxOf(1, tabs.size)} open tabs",
                        fontFamily = FredokaDisplayFamily,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    ComicIconBadgeButton(
                        onClick = {
                            viewModel.createNewTab()
                            showTabSwitcher = false
                        },
                        containerColor = ElectricCyan,
                        borderColor = ComicInkOutline,
                        sizeDp = 38.dp
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "New Tab",
                            tint = ComicInkOutline,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                HorizontalDivider(color = ComicInkOutline, thickness = 2.dp)

                // Grid of open tabs
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(tabs) { tab ->
                        val isActive = tab.id == activeTabId
                        ComicPanelCard(
                            onClick = {
                                viewModel.setActiveTab(tab.id)
                                showTabSwitcher = false
                            },
                            containerColor = if (isActive) SurfaceCard else SurfaceDark,
                            borderColor = if (isActive) ElectricCyan else ComicInkRim,
                            cornerRadius = 14.dp,
                            borderWidth = 2.dp,
                            shadowOffset = 3.dp,
                            accentStripeColor = if (isActive) ElectricCyan else SurfaceCardBorder,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(134.dp)
                        ) {
                            Box(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            text = tab.title,
                                            fontFamily = SpaceGroteskFamily,
                                            color = TextPrimary,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = if (tab.url.isEmpty()) "Home screen" else tab.url,
                                            fontFamily = JetBrainsMonoFamily,
                                            color = TextMuted,
                                            fontSize = 10.5.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (isActive) {
                                            ComicStickerBadge(
                                                text = "ACTIVE",
                                                accentColor = ElectricCyan,
                                                containerColor = ElectricCyan.copy(alpha = 0.16f),
                                                textColor = ElectricCyan
                                            )
                                        } else {
                                            Spacer(modifier = Modifier.width(1.dp))
                                        }
                                        IconButton(
                                            onClick = { viewModel.closeTab(tab.id) },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = "Close Tab",
                                                tint = TextMuted,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom New Tab CTA bar
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = SurfaceDark
                ) {
                    Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
                        HorizontalDivider(color = ComicInkOutline, thickness = 2.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.Center
                        ) {
                            ComicPressButton(
                                onClick = {
                                    viewModel.createNewTab()
                                    showTabSwitcher = false
                                },
                                containerColor = ElectricCyan,
                                contentColor = ComicInkOutline,
                                cornerRadius = 14.dp,
                                shadowOffset = 3.dp,
                                modifier = Modifier.fillMaxWidth().height(50.dp)
                            ) {
                                Icon(imageVector = Icons.Default.Add, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("New Tab", fontFamily = SpaceGroteskFamily, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}


@Composable
fun GoogleLogoIcon(modifier: Modifier = Modifier, iconSize: Dp = 24.dp) {
    Canvas(modifier = modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        val strokeWidth = w * 0.22f
        val radius = (w - strokeWidth) / 2f
        val center = androidx.compose.ui.geometry.Offset(w / 2f, h / 2f)

        // Draw Google G with 4 segmented arcs and a blue horizontal bar
        val red = Color(0xFFEA4335)
        val yellow = Color(0xFFFBBC05)
        val green = Color(0xFF70C7BA)
        val blue = Color(0xFF4285F4)

        val arcStyle = androidx.compose.ui.graphics.drawscope.Stroke(
            width = strokeWidth,
            cap = androidx.compose.ui.graphics.StrokeCap.Butt
        )

        // Yellow: Left arc
        drawArc(
            color = yellow,
            startAngle = 135f,
            sweepAngle = 90f,
            useCenter = false,
            style = arcStyle,
            size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f),
            topLeft = androidx.compose.ui.geometry.Offset(strokeWidth / 2f, strokeWidth / 2f)
        )

        // Green: Bottom arc
        drawArc(
            color = green,
            startAngle = 40f,
            sweepAngle = 100f,
            useCenter = false,
            style = arcStyle,
            size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f),
            topLeft = androidx.compose.ui.geometry.Offset(strokeWidth / 2f, strokeWidth / 2f)
        )

        // Red: Top arc
        drawArc(
            color = red,
            startAngle = 220f,
            sweepAngle = 100f,
            useCenter = false,
            style = arcStyle,
            size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f),
            topLeft = androidx.compose.ui.geometry.Offset(strokeWidth / 2f, strokeWidth / 2f)
        )

        // Blue: Right arc
        drawArc(
            color = blue,
            startAngle = -40f,
            sweepAngle = 85f,
            useCenter = false,
            style = arcStyle,
            size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f),
            topLeft = androidx.compose.ui.geometry.Offset(strokeWidth / 2f, strokeWidth / 2f)
        )

        // Draw horizontal blue bar extending to the center of G
        drawLine(
            color = blue,
            start = androidx.compose.ui.geometry.Offset(w / 2f, h / 2f),
            end = androidx.compose.ui.geometry.Offset(w - strokeWidth / 2f, h / 2f),
            strokeWidth = strokeWidth
        )
    }
}

@Composable
fun KaspaLogoIcon(modifier: Modifier = Modifier, iconSize: Dp = 24.dp) {
    Canvas(modifier = modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        val kaspaColor = Color(0xFF70C7BA) // Kaspa Teal

        // Solid round coin background
        drawCircle(
            color = kaspaColor,
            radius = w / 2f,
            center = androidx.compose.ui.geometry.Offset(w / 2f, h / 2f)
        )

        // Real Kaspa logo: Stylized white "reverse K" inside the coin
        val strokeWidth = w * 0.12f

        // Vertical bar on the right side
        drawLine(
            color = Color.White,
            start = androidx.compose.ui.geometry.Offset(w * 0.68f, h * 0.22f),
            end = androidx.compose.ui.geometry.Offset(w * 0.68f, h * 0.78f),
            strokeWidth = strokeWidth,
            cap = androidx.compose.ui.graphics.StrokeCap.Round
        )

        // Upper diagonal going up-left
        drawLine(
            color = Color.White,
            start = androidx.compose.ui.geometry.Offset(w * 0.68f, h * 0.5f),
            end = androidx.compose.ui.geometry.Offset(w * 0.32f, h * 0.25f),
            strokeWidth = strokeWidth,
            cap = androidx.compose.ui.graphics.StrokeCap.Round
        )

        // Lower diagonal going down-left
        drawLine(
            color = Color.White,
            start = androidx.compose.ui.geometry.Offset(w * 0.68f, h * 0.5f),
            end = androidx.compose.ui.geometry.Offset(w * 0.32f, h * 0.75f),
            strokeWidth = strokeWidth,
            cap = androidx.compose.ui.graphics.StrokeCap.Round
        )
    }
}

@Composable
fun BraidSwapLogoIcon(modifier: Modifier = Modifier, iconSize: Dp = 24.dp) {
    Canvas(modifier = modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        val teal = Color(0xFF70C7BA)
        val cyan = Color(0xFF38BDF8)
        val stroke = w * 0.12f

        // Intertwined braided figure-8 ribbon path
        val leftLoop = Path().apply {
            moveTo(w * 0.5f, h * 0.5f)
            cubicTo(w * 0.32f, h * 0.22f, w * 0.12f, h * 0.22f, w * 0.12f, h * 0.5f)
            cubicTo(w * 0.12f, h * 0.78f, w * 0.32f, h * 0.78f, w * 0.5f, h * 0.5f)
        }
        val rightLoop = Path().apply {
            moveTo(w * 0.5f, h * 0.5f)
            cubicTo(w * 0.68f, h * 0.78f, w * 0.88f, h * 0.78f, w * 0.88f, h * 0.5f)
            cubicTo(w * 0.88f, h * 0.22f, w * 0.68f, h * 0.22f, w * 0.5f, h * 0.5f)
        }

        drawPath(
            path = leftLoop,
            color = teal,
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = stroke,
                cap = StrokeCap.Round
            )
        )
        drawPath(
            path = rightLoop,
            color = cyan,
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = stroke,
                cap = StrokeCap.Round
            )
        )
        drawCircle(
            color = Color.White,
            radius = w * 0.06f,
            center = androidx.compose.ui.geometry.Offset(w * 0.5f, h * 0.5f)
        )
    }
}

@Composable
fun KaspaRocketLogoIcon(modifier: Modifier = Modifier, iconSize: Dp = 30.dp) {
    Box(
        modifier = modifier
            .size(iconSize)
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFF3CD9B8)),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(3.dp)
        ) {
            val w = size.width
            val h = size.height
            val strokeW = w * 0.11f
            val stroke = androidx.compose.ui.graphics.drawscope.Stroke(
                width = strokeW,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
            val black = Color(0xFF0F0F0F)

            // Rocket body
            val rocketBody = Path().apply {
                moveTo(w * 0.38f, h * 0.58f)
                cubicTo(w * 0.38f, h * 0.36f, w * 0.56f, h * 0.18f, w * 0.78f, h * 0.22f)
                cubicTo(w * 0.82f, h * 0.44f, w * 0.64f, h * 0.62f, w * 0.42f, h * 0.62f)
                close()
            }
            drawPath(path = rocketBody, color = black, style = stroke)

            // Top-left fin
            val topFin = Path().apply {
                moveTo(w * 0.42f, h * 0.42f)
                cubicTo(w * 0.26f, h * 0.42f, w * 0.26f, h * 0.54f, w * 0.40f, h * 0.56f)
            }
            drawPath(path = topFin, color = black, style = stroke)

            // Bottom-right fin
            val bottomFin = Path().apply {
                moveTo(w * 0.58f, h * 0.60f)
                cubicTo(w * 0.60f, h * 0.74f, w * 0.48f, h * 0.74f, w * 0.44f, h * 0.60f)
            }
            drawPath(path = bottomFin, color = black, style = stroke)

            // Exhaust flame drop at bottom-left
            val flame = Path().apply {
                moveTo(w * 0.30f, h * 0.64f)
                cubicTo(w * 0.18f, h * 0.68f, w * 0.20f, h * 0.82f, w * 0.28f, h * 0.80f)
                cubicTo(w * 0.34f, h * 0.76f, w * 0.34f, h * 0.68f, w * 0.30f, h * 0.64f)
            }
            drawPath(path = flame, color = black, style = stroke)
        }
    }
}

@Composable
fun KaspaComLogoIcon(modifier: Modifier = Modifier, iconSize: Dp = 24.dp) {
    Canvas(modifier = modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        val tealColor = Color(0xFF70C7BA)

        // 1. Draw slanted orbital ring in the background (light grey) using DrawScope.rotate
        rotate(degrees = -22f, pivot = androidx.compose.ui.geometry.Offset(w / 2f, h / 2f)) {
            drawOval(
                color = Color(0xFFE2E8F0),
                topLeft = androidx.compose.ui.geometry.Offset(w * 0.05f, h * 0.32f),
                size = androidx.compose.ui.geometry.Size(w * 0.9f, h * 0.36f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = w * 0.07f,
                    cap = StrokeCap.Round
                )
            )
        }

        // 2. Draw central merged K + C symbol (Teal)
        val strokeWidth = w * 0.12f

        // Central vertical stem
        drawLine(
            color = tealColor,
            start = androidx.compose.ui.geometry.Offset(w * 0.48f, h * 0.23f),
            end = androidx.compose.ui.geometry.Offset(w * 0.48f, h * 0.77f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )

        // Left upper diagonal leg
        drawLine(
            color = tealColor,
            start = androidx.compose.ui.geometry.Offset(w * 0.48f, h * 0.5f),
            end = androidx.compose.ui.geometry.Offset(w * 0.22f, h * 0.32f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )

        // Left lower diagonal leg
        drawLine(
            color = tealColor,
            start = androidx.compose.ui.geometry.Offset(w * 0.48f, h * 0.5f),
            end = androidx.compose.ui.geometry.Offset(w * 0.22f, h * 0.68f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )

        // Right curved C-shaped arm (A clean capital letter 'C' opening to the right, with its leftmost back curve touching near the central stem)
        val cPath = Path().apply {
            moveTo(w * 0.74f, h * 0.26f)
            cubicTo(
                w * 0.42f, h * 0.22f,  // Control point 1 (pulls curve up-left)
                w * 0.42f, h * 0.78f,  // Control point 2 (pulls curve down-left)
                w * 0.74f, h * 0.74f   // End point at bottom-right
            )
        }
        drawPath(
            path = cPath,
            color = tealColor,
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = strokeWidth,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )

        // 3. Draw five-pointed teal star on bottom right of the ring
        val starCx = w * 0.71f
        val starCy = h * 0.71f
        val starOuterRad = w * 0.08f
        val starInnerRad = w * 0.035f
        
        val starPath = Path().apply {
            var rot = Math.PI / 2 * 3
            val step = Math.PI / 5
            moveTo(starCx, starCy - starOuterRad)
            for (i in 0 until 5) {
                lineTo(
                    (starCx + Math.cos(rot) * starOuterRad).toFloat(),
                    (starCy + Math.sin(rot) * starOuterRad).toFloat()
                )
                rot += step
                lineTo(
                    (starCx + Math.cos(rot) * starInnerRad).toFloat(),
                    (starCy + Math.sin(rot) * starInnerRad).toFloat()
                )
                rot += step
            }
            close()
        }
        drawPath(
            path = starPath,
            color = tealColor
        )
    }
}

@Composable
fun KaspaStreamLogoIcon(modifier: Modifier = Modifier, iconSize: Dp = 24.dp) {
    Canvas(modifier = modifier.size(iconSize)) {
        val w = size.width
        val h = size.height

        // 1. Draw soft circular coin background with vibrant cyan-to-purple gradient
        val gradient = androidx.compose.ui.graphics.Brush.linearGradient(
            colors = listOf(Color(0xFF22D3EE), Color(0xFF8B5CF6)),
            start = androidx.compose.ui.geometry.Offset(0f, 0f),
            end = androidx.compose.ui.geometry.Offset(w, h)
        )
        drawCircle(
            brush = gradient,
            radius = w / 2f,
            center = androidx.compose.ui.geometry.Offset(w / 2f, h / 2f)
        )

        // 2. Draw clean white stylized "Reverse K" in the center
        val strokeWidth = w * 0.12f

        // Vertical bar on the right side
        drawLine(
            color = Color.White,
            start = androidx.compose.ui.geometry.Offset(w * 0.68f, h * 0.22f),
            end = androidx.compose.ui.geometry.Offset(w * 0.68f, h * 0.78f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )

        // Upper diagonal going up-left
        drawLine(
            color = Color.White,
            start = androidx.compose.ui.geometry.Offset(w * 0.68f, h * 0.5f),
            end = androidx.compose.ui.geometry.Offset(w * 0.32f, h * 0.25f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )

        // Lower diagonal going down-left
        drawLine(
            color = Color.White,
            start = androidx.compose.ui.geometry.Offset(w * 0.68f, h * 0.5f),
            end = androidx.compose.ui.geometry.Offset(w * 0.32f, h * 0.75f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun IgraLabsLogoIcon(modifier: Modifier = Modifier, iconSize: Dp = 24.dp) {
    Canvas(modifier = modifier.size(iconSize)) {
        val w = size.width
        val h = size.height

        // Define Left Shape Path (Lime Green Face)
        val leftPath = Path().apply {
            moveTo(w * 0.40f, h * 0.50f)
            // Top-right prong
            lineTo(w * 0.52f, h * 0.38f)
            lineTo(w * 0.34f, h * 0.20f)
            lineTo(w * 0.30f, h * 0.23f)
            lineTo(w * 0.44f, h * 0.39f)
            
            // Horizontal left prong
            lineTo(w * 0.16f, h * 0.40f)
            lineTo(w * 0.17f, h * 0.46f)
            lineTo(w * 0.35f, h * 0.46f)
            
            // Bottom-left diagonal prong
            lineTo(w * 0.17f, h * 0.65f)
            lineTo(w * 0.21f, h * 0.68f)
            lineTo(w * 0.34f, h * 0.55f)
            
            // Bottom vertical-ish prong
            lineTo(w * 0.31f, h * 0.80f)
            lineTo(w * 0.38f, h * 0.82f)
            lineTo(w * 0.40f, h * 0.57f)
            close()
        }

        // Define Right Shape Path (Lime Green Face)
        val rightPath = Path().apply {
            moveTo(w * 0.60f, h * 0.50f)
            
            // Top vertical prong
            lineTo(w * 0.58f, h * 0.14f)
            lineTo(w * 0.65f, h * 0.17f)
            lineTo(w * 0.61f, h * 0.43f)
            
            // Top-right diagonal prong
            lineTo(w * 0.80f, h * 0.28f)
            lineTo(w * 0.83f, h * 0.35f)
            lineTo(w * 0.65f, h * 0.48f)
            
            // Horizontal right prong
            lineTo(w * 0.84f, h * 0.54f)
            lineTo(w * 0.81f, h * 0.61f)
            lineTo(w * 0.60f, h * 0.54f)
            
            // Bottom-right diagonal prong
            lineTo(w * 0.65f, h * 0.77f)
            lineTo(w * 0.58f, h * 0.79f)
            lineTo(w * 0.50f, h * 0.58f)
            close()
        }

        // 1. Draw 3D extrusion/shadows in cyan/blue
        val shadowColor = Color(0xFF0EA5E9)
        drawPath(
            path = leftPath,
            color = shadowColor
        )
        drawPath(
            path = rightPath,
            color = shadowColor
        )

        // Draw slightly shifted main face for 3D extrusion illusion
        translate(left = -w * 0.02f, top = -h * 0.02f) {
            drawPath(
                path = leftPath,
                color = Color(0xFF70C7BA) // Kaspa Tea Color
            )
            drawPath(
                path = rightPath,
                color = Color(0xFF70C7BA) // Kaspa Tea Color
            )
        }
    }
}

@Composable
fun KaChatLogoIcon(modifier: Modifier = Modifier, iconSize: Dp = 24.dp) {
    Canvas(modifier = modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        val chatTeal = Color(0xFF70C7BA) // Match the exact soft teal/cyan chat bubble color

        // 1. Draw elegant chat bubble path with bottom-left pointer tail
        val bubblePath = Path().apply {
            moveTo(w * 0.5f, h * 0.15f)
            // Top and right curves
            cubicTo(w * 0.88f, h * 0.15f, w * 0.95f, h * 0.32f, w * 0.95f, h * 0.48f)
            cubicTo(w * 0.95f, h * 0.64f, w * 0.85f, h * 0.78f, w * 0.5f, h * 0.78f)
            
            // Pointer tail on bottom-left
            lineTo(w * 0.20f, h * 0.85f)
            lineTo(w * 0.24f, h * 0.68f)
            
            // Left curves back to top
            cubicTo(w * 0.10f, h * 0.62f, w * 0.10f, h * 0.45f, w * 0.10f, h * 0.32f)
            cubicTo(w * 0.10f, h * 0.18f, w * 0.25f, h * 0.15f, w * 0.5f, h * 0.15f)
            close()
        }
        drawPath(
            path = bubblePath,
            color = chatTeal
        )

        // 2. Draw clean white stylized "Reverse K" inside the chat bubble
        val strokeWidth = w * 0.09f

        // Vertical bar on the right side of the inner area
        drawLine(
            color = Color.White,
            start = androidx.compose.ui.geometry.Offset(w * 0.64f, h * 0.28f),
            end = androidx.compose.ui.geometry.Offset(w * 0.64f, h * 0.68f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )

        // Upper diagonal going up-left
        drawLine(
            color = Color.White,
            start = androidx.compose.ui.geometry.Offset(w * 0.64f, h * 0.48f),
            end = androidx.compose.ui.geometry.Offset(w * 0.36f, h * 0.32f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )

        // Lower diagonal going down-left
        drawLine(
            color = Color.White,
            start = androidx.compose.ui.geometry.Offset(w * 0.64f, h * 0.48f),
            end = androidx.compose.ui.geometry.Offset(w * 0.36f, h * 0.64f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun KasplayLogoIcon(modifier: Modifier = Modifier, iconSize: Dp = 24.dp) {
    Canvas(modifier = modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        val cyanColor = Color(0xFF35B1B1)  // Clean playful cyan from the logo
        val pinkColor = Color(0xFFD81B8A)  // Playful hot pink from the logo
        val strokeWidth = w * 0.16f

        // 1. Bottom-Left Diagonal Leg (Pink)
        drawLine(
            color = pinkColor,
            start = androidx.compose.ui.geometry.Offset(w * 0.42f, h * 0.52f),
            end = androidx.compose.ui.geometry.Offset(w * 0.16f, h * 0.78f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )

        // 2. Main Cyan "K" Structure:
        // Top-Left to Center-Right Diagonal
        drawLine(
            color = cyanColor,
            start = androidx.compose.ui.geometry.Offset(w * 0.16f, h * 0.22f),
            end = androidx.compose.ui.geometry.Offset(w * 0.72f, h * 0.78f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )

        // Right Vertical Stem
        drawLine(
            color = cyanColor,
            start = androidx.compose.ui.geometry.Offset(w * 0.72f, h * 0.16f),
            end = androidx.compose.ui.geometry.Offset(w * 0.72f, h * 0.84f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )

        // 3. Playful features inside:
        // A. Hot Pink Play Button Triangle (Pointing Left/Up-Left) inside the vertical stem
        val triPath = Path().apply {
            moveTo(w * 0.72f, h * 0.32f)
            lineTo(w * 0.58f, h * 0.34f)
            lineTo(w * 0.72f, h * 0.44f)
            close()
        }
        drawPath(
            path = triPath,
            color = pinkColor
        )

        // B. Happy Smile curve beneath the play button
        val smilePath = Path().apply {
            moveTo(w * 0.44f, h * 0.52f)
            quadraticTo(
                w * 0.62f, h * 0.66f, // Control point below
                w * 0.76f, h * 0.52f  // Right anchor point
            )
        }
        drawPath(
            path = smilePath,
            color = pinkColor,
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = w * 0.06f,
                cap = StrokeCap.Round
            )
        )
    }
}

@Composable
fun MyKaiLogoIcon(modifier: Modifier = Modifier, iconSize: Dp = 36.dp) {
    Canvas(modifier = modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        val tealColor = Color(0xFF00C896) // Vivid teal/turquoise matching logo exactly
        val whiteColor = Color.White

        // 1. Top Antenna
        drawLine(
            color = tealColor,
            start = androidx.compose.ui.geometry.Offset(w * 0.5f, h * 0.02f),
            end = androidx.compose.ui.geometry.Offset(w * 0.5f, h * 0.12f),
            strokeWidth = w * 0.07f,
            cap = StrokeCap.Round
        )

        // 2. Head (Horizontal rounded pill)
        drawRoundRect(
            color = tealColor,
            topLeft = androidx.compose.ui.geometry.Offset(w * 0.16f, h * 0.12f),
            size = androidx.compose.ui.geometry.Size(w * 0.68f, h * 0.36f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(h * 0.18f, h * 0.18f)
        )

        // Eyes (Two solid white circles)
        val eyeRadius = w * 0.06f
        val eyeY = h * 0.30f
        drawCircle(
            color = whiteColor,
            radius = eyeRadius,
            center = androidx.compose.ui.geometry.Offset(w * 0.37f, eyeY)
        )
        drawCircle(
            color = whiteColor,
            radius = eyeRadius,
            center = androidx.compose.ui.geometry.Offset(w * 0.63f, eyeY)
        )

        // 3. Body (Solid teal circle below head)
        val bodyCenter = androidx.compose.ui.geometry.Offset(w * 0.5f, h * 0.72f)
        val bodyRadius = w * 0.26f
        drawCircle(
            color = tealColor,
            radius = bodyRadius,
            center = bodyCenter
        )

        // 4. Network Graph inside Body
        val n1 = androidx.compose.ui.geometry.Offset(bodyCenter.x, bodyCenter.y - bodyRadius * 0.45f)
        val n2 = androidx.compose.ui.geometry.Offset(bodyCenter.x - bodyRadius * 0.45f, bodyCenter.y + bodyRadius * 0.35f)
        val n3 = androidx.compose.ui.geometry.Offset(bodyCenter.x + bodyRadius * 0.45f, bodyCenter.y + bodyRadius * 0.35f)
        val linkStroke = w * 0.045f

        // Connecting lines
        drawLine(color = whiteColor, start = n1, end = n2, strokeWidth = linkStroke, cap = StrokeCap.Round)
        drawLine(color = whiteColor, start = n2, end = n3, strokeWidth = linkStroke, cap = StrokeCap.Round)
        drawLine(color = whiteColor, start = n3, end = n1, strokeWidth = linkStroke, cap = StrokeCap.Round)

        // Node circles
        val nodeRadius = w * 0.048f
        drawCircle(color = whiteColor, radius = nodeRadius, center = n1)
        drawCircle(color = whiteColor, radius = nodeRadius, center = n2)
        drawCircle(color = whiteColor, radius = nodeRadius, center = n3)
    }
}

@Composable
fun MyKaiAppLogoIcon(modifier: Modifier = Modifier, iconSize: Dp = 36.dp) {
    Canvas(modifier = modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        val kaiGreen = Color(0xFF70C7BA)
        val sw = w * 0.10f
        val yTop = h * 0.28f
        val yBot = h * 0.72f
        val yMid = (yTop + yBot) / 2f

        // --- Letter K ---
        val kLeft = w * 0.08f
        val kRight = w * 0.32f
        drawLine(kaiGreen, androidx.compose.ui.geometry.Offset(kLeft, yTop), androidx.compose.ui.geometry.Offset(kLeft, yBot), sw, StrokeCap.Butt)
        drawLine(kaiGreen, androidx.compose.ui.geometry.Offset(kLeft, yMid), androidx.compose.ui.geometry.Offset(kRight, yTop), sw, StrokeCap.Butt)
        drawLine(kaiGreen, androidx.compose.ui.geometry.Offset(kLeft, yMid), androidx.compose.ui.geometry.Offset(kRight, yBot), sw, StrokeCap.Butt)

        // --- Letter A ---
        val aTopX = w * 0.51f
        val aLeftX = w * 0.38f
        val aRightX = w * 0.64f
        drawLine(kaiGreen, androidx.compose.ui.geometry.Offset(aTopX, yTop), androidx.compose.ui.geometry.Offset(aLeftX, yBot), sw, StrokeCap.Butt)
        drawLine(kaiGreen, androidx.compose.ui.geometry.Offset(aTopX, yTop), androidx.compose.ui.geometry.Offset(aRightX, yBot), sw, StrokeCap.Butt)
        val crossY = yTop + (yBot - yTop) * 0.58f
        val crossL = aTopX + (aLeftX - aTopX) * 0.58f
        val crossR = aTopX + (aRightX - aTopX) * 0.58f
        drawLine(kaiGreen, androidx.compose.ui.geometry.Offset(crossL, crossY), androidx.compose.ui.geometry.Offset(crossR, crossY), sw * 0.85f, StrokeCap.Butt)

        // --- Letter I ---
        val iX = w * 0.82f
        val iSerifW = w * 0.09f
        drawLine(kaiGreen, androidx.compose.ui.geometry.Offset(iX, yTop), androidx.compose.ui.geometry.Offset(iX, yBot), sw, StrokeCap.Butt)
        drawLine(kaiGreen, androidx.compose.ui.geometry.Offset(iX - iSerifW, yTop), androidx.compose.ui.geometry.Offset(iX + iSerifW, yTop), sw, StrokeCap.Butt)
        drawLine(kaiGreen, androidx.compose.ui.geometry.Offset(iX - iSerifW, yBot), androidx.compose.ui.geometry.Offset(iX + iSerifW, yBot), sw, StrokeCap.Butt)
    }
}

@Composable
fun KaskadLogoIcon(modifier: Modifier = Modifier, iconSize: Dp = 36.dp) {
    Canvas(modifier = modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        val kaskadGreen = Color(0xFF70C7BA) // Kaspa Tea color matching Kaskad logo

        // Draw 3 horizontal cascading wave layers
        val waveStarts = listOf(h * 0.16f, h * 0.42f, h * 0.68f)
        for (yStart in waveStarts) {
            val path = Path().apply {
                // Start left rounded corner
                moveTo(w * 0.08f, yStart + h * 0.12f)
                // Top curve flowing right
                cubicTo(
                    w * 0.10f, yStart,
                    w * 0.50f, yStart,
                    w * 0.90f, yStart + h * 0.02f
                )
                // Downward curving right tail tip
                cubicTo(
                    w * 0.95f, yStart + h * 0.12f,
                    w * 0.92f, yStart + h * 0.22f,
                    w * 0.88f, yStart + h * 0.26f
                )
                // Bottom curve returning left
                cubicTo(
                    w * 0.50f, yStart + h * 0.19f,
                    w * 0.15f, yStart + h * 0.19f,
                    w * 0.08f, yStart + h * 0.20f
                )
                // Left end join
                cubicTo(
                    w * 0.04f, yStart + h * 0.18f,
                    w * 0.04f, yStart + h * 0.14f,
                    w * 0.08f, yStart + h * 0.12f
                )
                close()
            }
            drawPath(path = path, color = kaskadGreen)
        }
    }
}

@Composable
fun DotkLogoIcon(modifier: Modifier = Modifier, iconSize: Dp = 36.dp) {
    Canvas(modifier = modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        val bgDark = Color(0xFF0B121C)
        val mintTeal = Color(0xFF4EE0B5)
        val strokeW = w * 0.085f

        // Dark circular base
        drawCircle(
            color = bgDark,
            radius = w * 0.48f
        )

        // Outer segmented circular ring (3 arcs with gaps)
        val ringRect = androidx.compose.ui.geometry.Rect(
            w * 0.10f,
            h * 0.10f,
            w * 0.90f,
            h * 0.90f
        )
        val ringStroke = androidx.compose.ui.graphics.drawscope.Stroke(
            width = strokeW,
            cap = StrokeCap.Round
        )

        // Arc 1: Top-Right
        drawArc(
            color = mintTeal,
            startAngle = -40f,
            sweepAngle = 105f,
            useCenter = false,
            topLeft = ringRect.topLeft,
            size = ringRect.size,
            style = ringStroke
        )

        // Arc 2: Bottom
        drawArc(
            color = mintTeal,
            startAngle = 80f,
            sweepAngle = 110f,
            useCenter = false,
            topLeft = ringRect.topLeft,
            size = ringRect.size,
            style = ringStroke
        )

        // Arc 3: Top-Left
        drawArc(
            color = mintTeal,
            startAngle = 205f,
            sweepAngle = 85f,
            useCenter = false,
            topLeft = ringRect.topLeft,
            size = ringRect.size,
            style = ringStroke
        )

        // Inner solid dot '.'
        drawCircle(
            color = mintTeal,
            radius = w * 0.075f,
            center = androidx.compose.ui.geometry.Offset(w * 0.31f, h * 0.60f)
        )

        // Lowercase 'k'
        val kStemX = w * 0.47f
        val kStemTop = h * 0.33f
        val kStemBot = h * 0.67f
        val kJointY = h * 0.52f

        // Stem
        drawLine(
            color = mintTeal,
            start = androidx.compose.ui.geometry.Offset(kStemX, kStemTop),
            end = androidx.compose.ui.geometry.Offset(kStemX, kStemBot),
            strokeWidth = strokeW,
            cap = StrokeCap.Square
        )

        // Upper arm
        drawLine(
            color = mintTeal,
            start = androidx.compose.ui.geometry.Offset(kStemX, kJointY),
            end = androidx.compose.ui.geometry.Offset(w * 0.68f, h * 0.42f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )

        // Lower arm
        drawLine(
            color = mintTeal,
            start = androidx.compose.ui.geometry.Offset(kStemX, kJointY),
            end = androidx.compose.ui.geometry.Offset(w * 0.70f, h * 0.67f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun KasmapLogoIcon(modifier: Modifier = Modifier, iconSize: Dp = 36.dp) {
    Image(
        painter = painterResource(id = R.drawable.ic_kasmap_logo),
        contentDescription = "Kasmap",
        modifier = modifier.size(iconSize),
        contentScale = ContentScale.Fit
    )
}

data class CustomShortcut(
    val id: String = java.util.UUID.randomUUID().toString(),
    val name: String,
    val url: String
)

object CustomShortcutManager {
    private const val PREFS_NAME = "browser_custom_shortcuts"
    private const val KEY_SHORTCUTS = "shortcuts_list"

    fun loadShortcuts(context: android.content.Context): List<CustomShortcut> {
        val prefs = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
        val rawJson = prefs.getString(KEY_SHORTCUTS, null) ?: return emptyList()
        val list = mutableListOf<CustomShortcut>()
        try {
            val array = org.json.JSONArray(rawJson)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                list.add(
                    CustomShortcut(
                        id = obj.optString("id", java.util.UUID.randomUUID().toString()),
                        name = obj.optString("name", "Shortcut"),
                        url = obj.optString("url", "https://")
                    )
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return list
    }

    fun saveShortcuts(context: android.content.Context, shortcuts: List<CustomShortcut>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
        val array = org.json.JSONArray()
        for (item in shortcuts) {
            val obj = org.json.JSONObject().apply {
                put("id", item.id)
                put("name", item.name)
                put("url", item.url)
            }
            array.put(obj)
        }
        prefs.edit().putString(KEY_SHORTCUTS, array.toString()).apply()
    }
}

@Composable
fun CustomShortcutLogo(
    url: String,
    name: String,
    modifier: Modifier = Modifier,
    iconSize: androidx.compose.ui.unit.Dp = 30.dp
) {
    val cleanUrl = remember(url) {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            "https://$trimmed"
        } else {
            trimmed
        }
    }
    val domain = remember(cleanUrl) {
        try {
            val host = android.net.Uri.parse(cleanUrl).host ?: cleanUrl
            host.removePrefix("www.")
        } catch (e: Exception) {
            cleanUrl
        }
    }
    val faviconUrl = remember(domain) {
        if (domain.isNotBlank()) "https://www.google.com/s2/favicons?domain=$domain&sz=128" else ""
    }

    var loadFailed by remember(url) { mutableStateOf(false) }

    Box(
        modifier = modifier.size(48.dp),
        contentAlignment = Alignment.Center
    ) {
        if (!loadFailed && faviconUrl.isNotEmpty()) {
            AsyncImage(
                model = coil.request.ImageRequest.Builder(LocalContext.current)
                    .data(faviconUrl)
                    .crossfade(true)
                    .build(),
                contentDescription = name,
                contentScale = ContentScale.Fit,
                onError = { loadFailed = true },
                onSuccess = { loadFailed = false },
                modifier = Modifier.size(iconSize)
            )
        } else {
            val initial = (name.firstOrNull() ?: domain.firstOrNull() ?: '?')
                .uppercaseChar().toString()
            Text(
                text = initial,
                color = Color(0xFF70C7BA),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun BraidSpeedDialLogo(iconSize: Dp = 30.dp) {
    BraidSwapLogoIcon(iconSize = iconSize)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SpeedDialCircleItem(
    label: String,
    iconColor: Color,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    sublabel: String? = null,
    iconContent: @Composable () -> Unit
) {
    val clickModifier = if (onLongClick != null) {
        Modifier.combinedClickable(
            onClick = onClick,
            onLongClick = onLongClick
        )
    } else {
        Modifier.clickable(onClick = onClick)
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .then(clickModifier)
            .width(56.dp)
            .padding(vertical = 2.dp)
    ) {
        Box(
            modifier = Modifier
                .size(39.dp)
                .comicPanelShadow(
                    cornerRadius = 12.dp,
                    offsetX = 2.dp,
                    offsetY = 2.dp,
                    shadowColor = ComicInkOutline
                )
                .clip(RoundedCornerShape(12.dp))
                .background(SurfaceDark)
                .border(1.6.dp, iconColor.copy(alpha = 0.65f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            iconContent()
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = label,
            fontFamily = SpaceGroteskFamily,
            fontSize = 9.5.sp,
            letterSpacing = 0.1.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = TextPrimary,
            fontWeight = FontWeight.Bold
        )
        if (!sublabel.isNullOrBlank()) {
            Text(
                text = sublabel,
                fontFamily = JetBrainsMonoFamily,
                fontSize = 8.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = TextMuted
            )
        }
    }
}

@Composable
fun DiscoverFeedCard(
    title: String,
    desc: String,
    category: String,
    onClick: () -> Unit
) {
    ComicPanelCard(
        onClick = onClick,
        containerColor = SurfaceCard,
        borderColor = ComicInkRim,
        cornerRadius = 16.dp,
        borderWidth = 1.75.dp,
        shadowOffset = 3.dp,
        accentStripeColor = ElectricCyan,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ComicStickerBadge(
                    text = category.uppercase(),
                    accentColor = ElectricCyan,
                    containerColor = SurfaceDark,
                    textColor = ElectricCyan
                )
                Icon(
                    imageVector = Icons.Default.OpenInBrowser,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = title,
                fontFamily = SpaceGroteskFamily,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                lineHeight = 19.sp
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = desc,
                fontSize = 12.sp,
                color = TextSecondary,
                lineHeight = 16.sp
            )
        }
    }
}

@Composable
fun BrowserSpeedDial(
    pinnedContents: List<ContentEntity>,
    viewModel: DecentralViewModel,
    onNavigate: (String) -> Unit
) {
    val context = LocalContext.current
    var customShortcuts by remember {
        mutableStateOf(CustomShortcutManager.loadShortcuts(context))
    }
    var showAddDialog by remember { mutableStateOf(false) }
    var shortcutToDelete by remember { mutableStateOf<CustomShortcut?>(null) }
    var addShortcutName by remember { mutableStateOf("") }
    var addShortcutUrl by remember { mutableStateOf("https://") }
    val currentPhotoTheme by viewModel.currentPhotoTheme.collectAsState()

    val themeResId = currentPhotoTheme.drawableRes
    Box(
        modifier = Modifier
            .fillMaxSize()
    ) {
        if (themeResId != null) {
            Image(
                painter = painterResource(id = themeResId),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF0C0D10),
                                Color(0xFF141824),
                                Color(0xFF0A0C12)
                              )
                        )
                    )
            )
        }
        // Dark translucent overlay for card readability (Chrome/Brave style)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f))
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
        // 1. COMPACT NARROW SPEED DIAL SHORTCUTS CONTAINER
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF13151C).copy(alpha = 0.86f),
                border = androidx.compose.foundation.BorderStroke(0.75.dp, Color.White.copy(alpha = 0.09f)),
                modifier = Modifier
                    .padding(horizontal = 20.dp, vertical = 6.dp)
                    .widthIn(max = 460.dp)
                    .fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                // Item 1: Kaspa.org
                SpeedDialCircleItem(
                    label = "Kaspa.org",
                    iconColor = Color(0xFF70C7BA),
                    onClick = { onNavigate("https://kaspa.org") }
                ) {
                    KaspaLogoIcon(iconSize = 36.dp)
                }


                SpeedDialCircleItem(
                    label = "Braid",
                    iconColor = Color(0xFFFBBF24),
                    onClick = { onNavigate("https://app.braidswap.com") }
                ) {
                    BraidSwapLogoIcon(iconSize = 30.dp)
                }

                // Item 3: Kaspa.com
                SpeedDialCircleItem(
                    label = "Kaspa.com",
                    iconColor = Color(0xFF70C7BA),
                    onClick = { onNavigate("https://kaspa.com") }
                ) {
                    KaspaComLogoIcon(iconSize = 36.dp)
                }

                // Item 4: Kaspa.stream
                SpeedDialCircleItem(
                    label = "Kaspa.stream",
                    iconColor = Color(0xFF8B5CF6),
                    onClick = { onNavigate("https://kaspa.stream") }
                ) {
                    KaspaStreamLogoIcon(iconSize = 36.dp)
                }

                // Item 5: igralabs.com
                SpeedDialCircleItem(
                    label = "igralabs.com",
                    iconColor = Color(0xFF70C7BA),
                    onClick = { onNavigate("https://igralabs.com") }
                ) {
                    IgraLabsLogoIcon(iconSize = 36.dp)
                }

                // Item 6: Kaskad.live
                SpeedDialCircleItem(
                    label = "Kaskad.live",
                    iconColor = Color(0xFF70C7BA),
                    onClick = { onNavigate("https://kaskad.live") }
                ) {
                    KaskadLogoIcon(iconSize = 36.dp)
                }

                // Item 7: KaChat
                SpeedDialCircleItem(
                    label = "KaChat",
                    iconColor = Color(0xFF70C7BA),
                    onClick = { onNavigate("https://kachat.app/home/") }
                ) {
                    KaChatLogoIcon(iconSize = 36.dp)
                }

                // Item 8: Kasplay
                SpeedDialCircleItem(
                    label = "Kasplay",
                    iconColor = Color(0xFF35B1B1),
                    onClick = { onNavigate("https://kasplay.fun/") }
                ) {
                    KasplayLogoIcon(iconSize = 36.dp)
                }

                // Item 9: Dotk
                SpeedDialCircleItem(
                    label = "Dotk",
                    iconColor = Color(0xFF70C7BA),
                    onClick = { onNavigate("https://dotk.name/") }
                ) {
                    DotkLogoIcon(iconSize = 36.dp)
                }

                // Item 10: Kasmap
                SpeedDialCircleItem(
                    label = "Kasmap",
                    iconColor = Color(0xFF70C7BA),
                    onClick = { onNavigate("https://kasmap.org") }
                ) {
                    KasmapLogoIcon(iconSize = 36.dp)
                }

                // Item 11: KaspaRocket
                SpeedDialCircleItem(
                    label = "KaspaRocket",
                    iconColor = Color(0xFF3CD9B8),
                    onClick = { onNavigate("https://kasparocket.fun") }
                ) {
                    KaspaRocketLogoIcon(iconSize = 30.dp)
                }



                // Custom User Shortcuts
                customShortcuts.forEach { shortcut ->
                    SpeedDialCircleItem(
                        label = shortcut.name,
                        iconColor = Color(0xFF70C7BA),
                        onClick = { onNavigate(shortcut.url) },
                        onLongClick = { shortcutToDelete = shortcut }
                    ) {
                        CustomShortcutLogo(
                            url = shortcut.url,
                            name = shortcut.name,
                            iconSize = 30.dp
                        )
                    }
                }

                // Item: Add New
                SpeedDialCircleItem(
                    label = "Add new",
                    iconColor = Color(0xFF70C7BA),
                    onClick = {
                        addShortcutName = ""
                        addShortcutUrl = "https://"
                        showAddDialog = true
                    }
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(Color(0xFF161D2B), CircleShape)
                            .border(
                                width = 1.5.dp,
                                color = SurfaceCardBorder,
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add new shortcut",
                            tint = Color(0xFF70C7BA),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // News Feed Section with side padding
        Column(
            modifier = Modifier
                .fillMaxWidth()
        ) {
            KaspaNewsSection(viewModel = viewModel, onNavigate = onNavigate)
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Photo Attribution badge (Brave / Chrome style)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.Start
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.5f),
                shape = RoundedCornerShape(4.dp)
            ) {
                Text(
                    text = "Photo by Curated Art Collection",
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(32.dp))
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
            shape = RoundedCornerShape(16.dp),
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(Color(0xFF70C7BA).copy(alpha = 0.15f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            tint = Color(0xFF70C7BA),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "Add Shortcut",
                        fontSize = 18.sp,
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
                            focusedBorderColor = Color(0xFF70C7BA),
                            unfocusedBorderColor = SurfaceCardBorder,
                            focusedContainerColor = SurfaceDark,
                            unfocusedContainerColor = SurfaceDark,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedLabelColor = Color(0xFF70C7BA),
                            unfocusedLabelColor = TextSecondary
                        ),
                        shape = RoundedCornerShape(10.dp)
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
                            focusedBorderColor = Color(0xFF70C7BA),
                            unfocusedBorderColor = SurfaceCardBorder,
                            focusedContainerColor = SurfaceDark,
                            unfocusedContainerColor = SurfaceDark,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedLabelColor = Color(0xFF70C7BA),
                            unfocusedLabelColor = TextSecondary
                        ),
                        shape = RoundedCornerShape(10.dp)
                    )

                    // Real-time Logo Preview (30dp)
                    val trimmedPreviewUrl = addShortcutUrl.trim()
                    if (trimmedPreviewUrl.length > 8 && trimmedPreviewUrl != "https://") {
                        Surface(
                            color = SurfaceDark,
                            shape = RoundedCornerShape(10.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, SurfaceCardBorder),
                            modifier = Modifier.fillMaxWidth()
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
                Button(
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
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF70C7BA),
                        contentColor = Color(0xFF0F111A),
                        disabledContainerColor = Color(0xFF70C7BA).copy(alpha = 0.3f),
                        disabledContentColor = Color.White.copy(alpha = 0.4f)
                    ),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.testTag("confirm_add_shortcut_button")
                ) {
                    Text("Add Shortcut", fontWeight = FontWeight.Bold)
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
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    // Delete Shortcut Confirmation Dialog
    shortcutToDelete?.let { shortcut ->
        AlertDialog(
            onDismissRequest = { shortcutToDelete = null },
            containerColor = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            title = {
                Text(
                    text = "Remove Shortcut",
                    fontSize = 18.sp,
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
                Button(
                    onClick = {
                        val updated = customShortcuts.filterNot { it.id == shortcut.id }
                        customShortcuts = updated
                        CustomShortcutManager.saveShortcuts(context, updated)
                        shortcutToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RedTamper,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Remove", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { shortcutToDelete = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
    }
}

@Composable
fun BookmarkPill(label: String, tag: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = SurfaceCard,
        border = androidx.compose.foundation.BorderStroke(1.dp, SurfaceCardBorder),
        modifier = Modifier
            .testTag(tag)
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            color = TextSecondary,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

fun openDownloadedFile(context: android.content.Context, downloadId: Long, fileName: String, originUrl: String) {
    try {
        val dm = context.getSystemService(android.content.Context.DOWNLOAD_SERVICE) as android.app.DownloadManager
        
        // 1. Try dm.getUriForDownloadedFile
        var uri = try { dm.getUriForDownloadedFile(downloadId) } catch (e: Exception) { null }
        var mime = if (uri != null) dm.getMimeTypeForDownloadedFile(downloadId) else null
        
        // 2. If null, try accessing physical file in app Downloads or public Downloads folder using FileProvider
        if (uri == null && fileName.isNotEmpty()) {
            val appDownloadFolder = context.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS)
            val publicDownloadFolder = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
            val physicalFile = listOfNotNull(
                appDownloadFolder?.let { java.io.File(it, fileName) },
                java.io.File(publicDownloadFolder, fileName)
            ).firstOrNull { it.exists() }

            if (physicalFile != null && physicalFile.exists()) {
                val authority = "${context.packageName}.fileprovider"
                uri = androidx.core.content.FileProvider.getUriForFile(context, authority, physicalFile)
                mime = com.example.viewmodel.resolveUniversalMimeType(physicalFile.name, null)
            }
        }

        if (mime.isNullOrBlank() || mime == "*/*") {
            mime = com.example.viewmodel.resolveUniversalMimeType(fileName, null)
        }
        
        // 3. Launch ACTION_VIEW Intent if we found a valid Uri
        if (uri != null) {
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                if (mime == "application/vnd.android.package-archive") {
                    context.startActivity(intent)
                } else {
                    val chooser = android.content.Intent.createChooser(intent, "Open $fileName").apply {
                        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(chooser)
                }
                return
            } catch (actEx: Exception) {
                try {
                    context.startActivity(intent)
                    return
                } catch (_: Exception) {}
            }
        }
        
        // Fallback: Open system downloads manager app
        val downloadsIntent = android.content.Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(downloadsIntent)
    } catch (e: Exception) {
        try {
            val downloadsIntent = android.content.Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(downloadsIntent)
        } catch (ex: Exception) {
            // ignore
        }
    }
}


@Composable
fun InstallSheetContent(
    viewModel: DecentralViewModel,
    currentResource: ResolvedResource?,
    urlInput: String,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val detectedPwa by viewModel.currentPagePwa.collectAsState()
    val installedPwas by viewModel.installedPwas.collectAsState()
    val activeUrl = detectedPwa?.url?.ifBlank { null } 
        ?: if (urlInput.isNotBlank()) urlInput else currentResource?.url ?: ""
    val activeTitle = detectedPwa?.name?.ifBlank { null } 
        ?: currentResource?.title?.ifBlank { null } 
        ?: if (urlInput.isNotBlank()) urlInput else "Web App"
    val isPwaSupported = detectedPwa?.hasManifest == true || !detectedPwa?.manifestUrl.isNullOrBlank()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .verticalScroll(rememberScrollState())
    ) {
        // Title Row (same pattern as download UL)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.InstallMobile,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Add to Device",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        viewModel.refreshInstalledPwas()
                        android.widget.Toast.makeText(context, "PWA list refreshed", android.widget.Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh installed PWAs",
                        tint = ElectricCyan,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Clear, contentDescription = "Close", tint = TextSecondary, modifier = Modifier.size(20.dp))
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Same UL / Card container pattern as download UL
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = SurfaceCard,
            border = androidx.compose.foundation.BorderStroke(1.dp, SurfaceCardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                if (activeUrl.isBlank()) {
                    Text(
                        text = "No active webpage loaded to install.",
                        fontSize = 12.sp,
                        color = TextMuted,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                } else {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        // Current Webpage / PWA Item Card in UL
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = SurfaceDark,
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                SurfaceCardBorder
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(
                                            text = activeTitle,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = activeUrl,
                                            fontSize = 10.sp,
                                            color = TextMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Surface(
                                        color = if (isPwaSupported) EmeraldMesh.copy(alpha = 0.15f) else ElectricCyan.copy(alpha = 0.15f),
                                        shape = RoundedCornerShape(4.dp),
                                        modifier = Modifier.padding(start = 4.dp)
                                    ) {
                                        Text(
                                            text = if (isPwaSupported) "App Ready to Install" else "Web App",
                                            color = if (isPwaSupported) EmeraldMesh else ElectricCyan,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                // Real-time Install Action Button
                                Button(
                                    onClick = {
                                        android.widget.Toast.makeText(context, "Installing \"$activeTitle\" in real-time...", android.widget.Toast.LENGTH_SHORT).show()
                                        viewModel.installPwa(context, activeTitle, activeUrl)
                                        onClose()
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ElectricCyan,
                                        contentColor = Color.Black
                                    ),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(38.dp),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.InstallMobile,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Add to device",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        // Installed PWAs in the UL
                        if (installedPwas.isNotEmpty()) {
                            Text(
                                text = "Installed PWAs",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextMuted,
                                modifier = Modifier.padding(top = 4.dp)
                            )

                            installedPwas.forEach { pwa ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = SurfaceDark,
                                    border = androidx.compose.foundation.BorderStroke(1.dp, SurfaceCardBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                                Text(
                                                    text = pwa.name,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = TextPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = pwa.url,
                                                    fontSize = 10.sp,
                                                    color = TextMuted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }

                                            Surface(
                                                color = EmeraldMesh.copy(alpha = 0.15f),
                                                shape = RoundedCornerShape(4.dp)
                                            ) {
                                                Text(
                                                    text = "Installed",
                                                    color = EmeraldMesh,
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.height(8.dp))

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.End,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            OutlinedButton(
                                                onClick = {
                                                    viewModel.removeInstalledPwa(pwa.id)
                                                },
                                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.Red),
                                                border = androidx.compose.foundation.BorderStroke(1.dp, Color.Red.copy(alpha = 0.3f)),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                                modifier = Modifier.height(30.dp),
                                                shape = RoundedCornerShape(6.dp)
                                            ) {
                                                Icon(Icons.Default.Delete, contentDescription = null, tint = Color.Red, modifier = Modifier.size(13.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Remove", fontSize = 11.sp, fontWeight = FontWeight.Normal, color = Color.Red)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
fun PrivacyToggleItem(
    title: String,
    description: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    painter: androidx.compose.ui.graphics.painter.Painter? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.Top
        ) {
            if (painter != null) {
                Icon(
                    painter = painter,
                    contentDescription = null,
                    tint = if (checked) ElectricCyan else TextMuted,
                    modifier = Modifier.size(18.dp).padding(top = 2.dp)
                )
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (checked) ElectricCyan else TextMuted,
                    modifier = Modifier.size(18.dp).padding(top = 2.dp)
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(text = title, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                Text(text = description, fontSize = 10.sp, color = TextSecondary, lineHeight = 13.sp)
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = ElectricCyan,
                uncheckedThumbColor = TextMuted,
                uncheckedTrackColor = SurfaceCard
            )
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KaspaNewsSection(
    viewModel: DecentralViewModel? = null,
    onNavigate: (String) -> Unit
) {
    val newsContext = LocalContext.current
    val homeUiPrefs = remember(newsContext) {
        newsContext.getSharedPreferences("kazium_home_ui_prefs", android.content.Context.MODE_PRIVATE)
    }
    var showNewsFeed by remember {
        mutableStateOf(homeUiPrefs.getBoolean("show_home_news_feed", true))
    }
    var selectedFilter by remember { mutableStateOf<String?>(null) }
    var visibleItemCount by remember(selectedFilter) { mutableStateOf(15) }

    val defaultItems = remember { emptyList<com.example.data.KaspaNewsItem>() }
    val newsItemsState by (viewModel?.newsFeedItems ?: remember {
        kotlinx.coroutines.flow.MutableStateFlow(defaultItems)
    }).collectAsState()
    val isNewsRefreshing by (viewModel?.isNewsRefreshing ?: remember {
        kotlinx.coroutines.flow.MutableStateFlow(false)
    }).collectAsState()

    val newsItems = if (newsItemsState.isNotEmpty()) newsItemsState else defaultItems

    val refreshRotation = if (isNewsRefreshing) {
        val infiniteTransition = rememberInfiniteTransition(label = "news_refresh_spin")
        val angle by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "news_refresh_angle"
        )
        angle
    } else {
        0f
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("news_feed_section")
    ) {
        if (!showNewsFeed) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(1.dp)
                        .background(ComicInkRim.copy(alpha = 0.4f))
                )

                Surface(
                    onClick = {
                        showNewsFeed = true
                        homeUiPrefs.edit().putBoolean("show_home_news_feed", true).apply()
                    },
                    shape = RoundedCornerShape(8.dp),
                    color = SurfaceDark,
                    border = androidx.compose.foundation.BorderStroke(
                        width = 1.3.dp,
                        color = ElectricCyan.copy(alpha = 0.65f)
                    ),
                    modifier = Modifier
                        .comicPanelShadow(cornerRadius = 8.dp, offsetX = 1.5.dp, offsetY = 1.5.dp)
                        .size(width = 28.dp, height = 22.dp)
                        .testTag("news_feed_visibility_toggle")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Visibility,
                            contentDescription = stringResource(R.string.news_show_feed),
                            tint = ElectricCyan,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showNewsFeed,
            enter = fadeIn(tween(200)) + expandVertically(tween(220)),
            exit = fadeOut(tween(180)) + shrinkVertically(tween(200))
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Wrapping category bar + inline working refresh & hide controls
                val colorScheme = MaterialTheme.colorScheme
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 10.dp, top = 0.dp, bottom = 6.dp)
                        .testTag("news_category_row"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val categories = listOf(
                            "All" to stringResource(R.string.news_cat_all),
                            "News" to stringResource(R.string.news_cat_news),
                            "YouTube" to stringResource(R.string.news_cat_youtube),
                            "Reddit" to stringResource(R.string.news_cat_reddit),
                            "GitHub" to stringResource(R.string.news_cat_github)
                        )
                        categories.forEach { (catKey, catLabel) ->
                            val isSelected = if (catKey == "All") selectedFilter == null else selectedFilter == catKey
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) {
                                    ElectricCyan
                                } else {
                                    SurfaceCard
                                },
                                border = androidx.compose.foundation.BorderStroke(
                                    width = 1.5.dp,
                                    color = if (isSelected) ComicInkOutline else ComicInkRim
                                ),
                                modifier = Modifier
                                    .padding(end = 2.dp, bottom = 2.dp)
                                    .comicPanelShadow(cornerRadius = 10.dp, offsetX = 2.dp, offsetY = 2.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        selectedFilter = if (catKey == "All" || selectedFilter == catKey) null else catKey
                                    }
                                    .testTag("news_category_chip_${catKey.lowercase()}")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                ) {
                                    when (catKey) {
                                        "Reddit" -> {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_reddit_logo),
                                                contentDescription = null,
                                                tint = if (isSelected) ComicInkOutline else TextSecondary,
                                                modifier = Modifier.size(10.dp)
                                            )
                                            Spacer(modifier = Modifier.width(3.dp))
                                        }
                                        "GitHub" -> {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_github_logo),
                                                contentDescription = null,
                                                tint = if (isSelected) ComicInkOutline else TextSecondary,
                                                modifier = Modifier.size(10.dp)
                                            )
                                            Spacer(modifier = Modifier.width(3.dp))
                                        }
                                        "YouTube" -> {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_youtube_logo),
                                                contentDescription = null,
                                                tint = if (isSelected) ComicInkOutline else TextSecondary,
                                                modifier = Modifier.size(10.dp)
                                            )
                                            Spacer(modifier = Modifier.width(3.dp))
                                        }
                                    }
                                    Text(
                                        text = catLabel,
                                        fontFamily = SpaceGroteskFamily,
                                        fontSize = 10.5.sp,
                                        letterSpacing = 0.2.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSelected) ComicInkOutline else TextSecondary,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .width(1.5.dp)
                            .height(18.dp)
                            .background(ComicInkRim)
                    )
                    Spacer(modifier = Modifier.width(4.dp))

                    // Working feed refresh button anchored inline with category controls
                    Surface(
                        onClick = { viewModel?.refreshNewsFeeds() },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isNewsRefreshing) {
                            ElectricCyan
                        } else {
                            SurfaceCard
                        },
                        border = androidx.compose.foundation.BorderStroke(
                            width = 1.5.dp,
                            color = if (isNewsRefreshing) ComicInkOutline else ComicInkRim
                        ),
                        modifier = Modifier
                            .padding(end = 4.dp, bottom = 2.dp)
                            .comicPanelShadow(cornerRadius = 10.dp, offsetX = 2.dp, offsetY = 2.dp)
                            .size(width = 30.dp, height = 28.dp)
                            .testTag("news_feed_refresh_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.news_refresh_feeds),
                                tint = if (isNewsRefreshing) ComicInkOutline else ElectricCyan,
                                modifier = Modifier
                                    .size(15.dp)
                                    .graphicsLayer { rotationZ = refreshRotation }
                            )
                        }
                    }

                    // Compact professional hide button for News Feed UI
                    Surface(
                        onClick = {
                            showNewsFeed = false
                            homeUiPrefs.edit().putBoolean("show_home_news_feed", false).apply()
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = SurfaceCard,
                        border = androidx.compose.foundation.BorderStroke(
                            width = 1.5.dp,
                            color = ComicInkRim
                        ),
                        modifier = Modifier
                            .padding(end = 2.dp, bottom = 2.dp)
                            .comicPanelShadow(cornerRadius = 10.dp, offsetX = 2.dp, offsetY = 2.dp)
                            .size(width = 30.dp, height = 28.dp)
                            .testTag("news_feed_visibility_toggle")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.VisibilityOff,
                                contentDescription = stringResource(R.string.news_hide_feed),
                                tint = TextSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }

                val filteredItems = remember(newsItems, selectedFilter) {
                    val deduplicated = newsItems.distinctBy { getKaspaNewsDeduplicationKey(it) }
                    when (selectedFilter) {
                        null, "All" -> deduplicated.sortedByDescending { it.epochMillis }
                        "YouTube" -> deduplicated.filter {
                            it.category.equals("YouTube", ignoreCase = true) ||
                            it.videoId != null ||
                            it.url.contains("youtube") ||
                            it.url.contains("youtu.be")
                        }.sortedByDescending { it.epochMillis }
                        "News", "Kaspa News" -> deduplicated.filter {
                            it.category.contains("News", ignoreCase = true) ||
                            (!it.category.equals("YouTube", ignoreCase = true) &&
                                !it.category.equals("Reddit", ignoreCase = true) &&
                                !it.category.equals("GitHub", ignoreCase = true) &&
                                it.videoId == null &&
                                !it.url.contains("youtube") &&
                                !it.url.contains("youtu.be") &&
                                !it.url.contains("reddit.com") &&
                                !it.url.contains("github.com"))
                        }.sortedByDescending { it.epochMillis }
                        "Reddit" -> deduplicated.filter {
                            it.category.equals("Reddit", ignoreCase = true) ||
                            it.url.contains("reddit.com")
                        }.sortedByDescending { it.epochMillis }
                        "GitHub" -> deduplicated.filter {
                            it.category.equals("GitHub", ignoreCase = true) ||
                            it.url.contains("github.com")
                        }.sortedByDescending { it.epochMillis }
                        else -> {
                            val filter = selectedFilter
                            if (filter != null) {
                                deduplicated.filter {
                                    it.category.contains(filter, ignoreCase = true)
                                }.sortedByDescending { it.epochMillis }
                            } else {
                                deduplicated.sortedByDescending { it.epochMillis }
                            }
                        }
                    }
                }

                if (filteredItems.isEmpty()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                        border = androidx.compose.foundation.BorderStroke(1.6.dp, ComicInkRim),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .padding(end = 3.dp, bottom = 3.dp)
                            .comicPanelShadow(cornerRadius = 14.dp, offsetX = 3.dp, offsetY = 3.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(22.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isNewsRefreshing) {
                                    stringResource(R.string.news_syncing_updates)
                                } else {
                                    stringResource(R.string.news_empty_category)
                                },
                                fontFamily = JetBrainsMonoFamily,
                                color = TextSecondary,
                                fontSize = 11.5.sp,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }
                } else {
                    val displayedItems = remember(filteredItems, visibleItemCount) {
                        filteredItems.take(visibleItemCount)
                    }
                    val leadStoryKey = remember(displayedItems) {
                        displayedItems.firstOrNull { !isVideoNewsItem(it) }?.let { getKaspaNewsDeduplicationKey(it) }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .testTag("news_editorial_stream"),
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        displayedItems.forEachIndexed { index, item ->
                            when {
                                isVideoNewsItem(item) -> {
                                    YouTubeVideoCard(
                                        item = item,
                                        onNavigate = onNavigate,
                                        isFeatured = index == 0
                                    )
                                }
                                leadStoryKey != null && getKaspaNewsDeduplicationKey(item) == leadStoryKey -> {
                                    LeadEditorialNewsCard(item = item, onNavigate = onNavigate)
                                }
                                index % 5 == 4 && !item.imageUrl.isNullOrBlank() -> {
                                    PhotoFeatureNewsCard(item = item, onNavigate = onNavigate)
                                }
                                else -> {
                                    NewsFeedCard(item = item, onNavigate = onNavigate)
                                }
                            }
                        }
                    }

                    if (filteredItems.size > visibleItemCount) {
                        Spacer(modifier = Modifier.height(12.dp))
                        ComicPressButton(
                            onClick = { visibleItemCount += 15 },
                            containerColor = SurfaceCard,
                            contentColor = ElectricCyan,
                            borderColor = ComicInkRim,
                            cornerRadius = 12.dp,
                            shadowOffset = 2.5.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp)
                                .height(44.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.news_more_stories, filteredItems.size - visibleItemCount),
                                fontFamily = SpaceGroteskFamily,
                                fontSize = 12.sp,
                                letterSpacing = 0.6.sp,
                                fontWeight = FontWeight.Bold,
                                color = ElectricCyan
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun isVideoNewsItem(item: KaspaNewsItem): Boolean {
    return item.category.equals("YouTube", ignoreCase = true) ||
        !item.videoId.isNullOrBlank() ||
        item.url.contains("youtube.com/watch") ||
        item.url.contains("youtu.be/")
}

private fun extractEditorialHost(url: String): String {
    return try {
        val host = Uri.parse(url).host.orEmpty().lowercase().removePrefix("www.")
        host
    } catch (_: Exception) {
        ""
    }
}

private fun extractEditorialPublisher(item: KaspaNewsItem, defaultPublisher: String): String {
    val host = extractEditorialHost(item.url)
    return when {
        item.category.equals("GitHub", ignoreCase = true) || host.contains("github.com") -> {
            val repo = Regex("github\\.com/[^/]+/([^/?#]+)", RegexOption.IGNORE_CASE)
                .find(item.url)?.groupValues?.get(1)?.trim()
            if (!repo.isNullOrBlank()) repo else item.author.ifBlank { item.category.ifBlank { defaultPublisher } }
        }
        item.category.equals("Reddit", ignoreCase = true) || host.contains("reddit.com") -> {
            val sub = Regex("reddit\\.com/(r/[^/?#]+)", RegexOption.IGNORE_CASE)
                .find(item.url)?.groupValues?.get(1)?.trim()
            if (!sub.isNullOrBlank()) sub else item.author.ifBlank { item.category.ifBlank { defaultPublisher } }
        }
        item.category.equals("YouTube", ignoreCase = true) -> {
            item.author.takeIf { it.isNotBlank() && !it.equals("Kaspa Channel", true) }
                ?: item.category.ifBlank { defaultPublisher }
        }
        else -> {
            val cleanedAuthor = item.author.trim()
            when {
                cleanedAuthor.isNotBlank() &&
                    !cleanedAuthor.equals("Kaspa News", ignoreCase = true) &&
                    !cleanedAuthor.equals("news.google.com", ignoreCase = true) -> cleanedAuthor
                host.isNotBlank() && host != "news.google.com" ->
                    host.substringBefore('.')
                        .split('-', '_')
                        .filter { it.isNotBlank() }
                        .joinToString(" ") { part -> part.replaceFirstChar { ch -> ch.uppercase() } }
                        .ifBlank { defaultPublisher }
                item.title.contains(" - ") ->
                    item.title.substringAfterLast(" - ").trim().takeIf { it.length in 2..36 } ?: defaultPublisher
                else -> defaultPublisher
            }
        }
    }
}

private fun cleanEditorialHeadline(item: KaspaNewsItem, publisher: String): String {
    val trimmed = item.title.trim()
    val suffixByPublisher = " - $publisher"
    return when {
        trimmed.endsWith(suffixByPublisher, ignoreCase = true) && trimmed.length > suffixByPublisher.length + 12 ->
            trimmed.dropLast(suffixByPublisher.length).trim()
        trimmed.endsWith(" - YouTube", ignoreCase = true) && trimmed.length > 20 ->
            trimmed.dropLast(" - YouTube".length).trim()
        else -> trimmed
    }
}

private fun cleanEditorialSummary(item: KaspaNewsItem, headline: String): String {
    val d = item.desc.trim()
    if (d.isBlank() ||
        d.equals("Click to view full blockDAG update.", ignoreCase = true) ||
        d.equals(item.title.trim(), ignoreCase = true) ||
        d.equals(headline, ignoreCase = true)
    ) {
        return ""
    }
    return d
}

@Composable
private fun newsCategoryAccentColor(category: String): Color = when (category) {
    "GitHub" -> MaterialTheme.colorScheme.secondary
    "Reddit" -> AmberCentral
    "X", "X Feeds" -> MaterialTheme.colorScheme.onSurface
    "YouTube" -> MaterialTheme.colorScheme.error
    else -> MaterialTheme.colorScheme.primary
}

@Composable
private fun newsCategoryDrawableId(category: String): Int? = when (category) {
    "GitHub" -> R.drawable.ic_github_logo
    "Reddit" -> R.drawable.ic_reddit_logo
    "X", "X Feeds" -> R.drawable.ic_x_logo
    "YouTube" -> R.drawable.ic_youtube_logo
    else -> null
}

fun formatEpochToTime(epochMillis: Long, originalFallback: String): String {
    if (epochMillis <= 0L) return originalFallback.ifBlank { "Now" }
    val now = System.currentTimeMillis()
    val diff = now - epochMillis
    val minutes = diff / 60_000
    val hours = diff / 3600_000
    val days = diff / 86400_000

    return when {
        diff < 60_000 -> "Just now"
        minutes < 60 -> "${minutes}m ago"
        hours < 24 -> "${hours}h ago"
        days < 7 -> "${days}d ago"
        else -> {
            val dateFormat = java.text.SimpleDateFormat("MMM dd, yyyy", java.util.Locale.getDefault())
            dateFormat.format(java.util.Date(epochMillis))
        }
    }
}

@Composable
private fun LeadEditorialNewsCard(
    item: KaspaNewsItem,
    onNavigate: (String) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val defaultPublisher = stringResource(R.string.news_desk_fallback)
    val brandColor = newsCategoryAccentColor(item.category)
    val brandDrawableId = newsCategoryDrawableId(item.category)
    val publisher = remember(item.author, item.url, item.category, item.title, defaultPublisher) {
        extractEditorialPublisher(item, defaultPublisher)
    }
    val headline = remember(item.title, publisher) { cleanEditorialHeadline(item, publisher) }
    val summary = remember(item.desc, headline) { cleanEditorialSummary(item, headline) }
    val displayTime = remember(item.epochMillis) { formatEpochToTime(item.epochMillis, item.timestamp) }
    var heroLoadFailed by remember(item.imageUrl) { mutableStateOf(false) }
    val showRemoteHero = !item.imageUrl.isNullOrBlank() && !heroLoadFailed

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SurfaceCard,
        shadowElevation = 0.dp,
        border = androidx.compose.foundation.BorderStroke(
            width = 1.8.dp,
            color = brandColor.copy(alpha = 0.72f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 3.dp, bottom = 3.dp)
            .comicPanelShadow(cornerRadius = 16.dp, offsetX = 3.dp, offsetY = 3.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable { onNavigate(item.url) }
            .testTag("news_lead_story_card")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (showRemoteHero) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(2.05f)
                        .background(colorScheme.surfaceContainer)
                ) {
                    AsyncImage(
                        model = coil.request.ImageRequest.Builder(LocalContext.current)
                            .data(item.imageUrl)
                            .crossfade(true)
                            .build(),
                        contentDescription = headline,
                        contentScale = ContentScale.Crop,
                        onError = { heroLoadFailed = true },
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        colorScheme.surfaceContainerHigh.copy(alpha = 0.96f)
                                    )
                                )
                            )
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = colorScheme.surfaceContainer.copy(alpha = 0.92f),
                        border = androidx.compose.foundation.BorderStroke(0.75.dp, brandColor.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.news_lead_story),
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 8.5.sp,
                            letterSpacing = 0.8.sp,
                            fontWeight = FontWeight.Bold,
                            color = brandColor,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    brandColor.copy(alpha = 0.90f),
                                    brandColor.copy(alpha = 0.25f),
                                    Color.Transparent
                                )
                            )
                        )
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.weight(1f, fill = false)
                    ) {
                        if (!showRemoteHero) {
                            Surface(
                                shape = RoundedCornerShape(5.dp),
                                color = brandColor.copy(alpha = 0.14f),
                                border = androidx.compose.foundation.BorderStroke(0.6.dp, brandColor.copy(alpha = 0.45f))
                            ) {
                                Text(
                                    text = stringResource(R.string.news_lead_story),
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 8.sp,
                                    letterSpacing = 0.7.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = brandColor,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (brandDrawableId != null) {
                            Icon(
                                painter = painterResource(brandDrawableId),
                                contentDescription = null,
                                tint = brandColor,
                                modifier = Modifier.size(11.dp)
                            )
                        } else if (showRemoteHero) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(brandColor)
                            )
                        }
                        Text(
                            text = publisher.uppercase(),
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 10.sp,
                            letterSpacing = 0.6.sp,
                            fontWeight = FontWeight.Bold,
                            color = brandColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (item.category.equals("GitHub", ignoreCase = true) && item.author.isNotBlank()) {
                            Text(
                                text = "· ${item.author}",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 9.5.sp,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = displayTime,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 9.5.sp,
                        color = TextMuted
                    )
                }

                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = colorScheme.onSurface.copy(alpha = 0.10f),
                    modifier = Modifier.padding(vertical = 8.dp)
                )

                Text(
                    text = headline,
                    fontSize = 16.5.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )

                if (summary.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = summary,
                        fontSize = 12.5.sp,
                        lineHeight = 17.5.sp,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun PhotoFeatureNewsCard(
    item: KaspaNewsItem,
    onNavigate: (String) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val defaultPublisher = stringResource(R.string.news_desk_fallback)
    val brandColor = newsCategoryAccentColor(item.category)
    val brandDrawableId = newsCategoryDrawableId(item.category)
    val publisher = remember(item.author, item.url, item.category, item.title, defaultPublisher) {
        extractEditorialPublisher(item, defaultPublisher)
    }
    val headline = remember(item.title, publisher) { cleanEditorialHeadline(item, publisher) }
    val displayTime = remember(item.epochMillis) { formatEpochToTime(item.epochMillis, item.timestamp) }
    var imageFailed by remember(item.imageUrl) { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(15.dp),
        color = SurfaceCard,
        shadowElevation = 0.dp,
        border = androidx.compose.foundation.BorderStroke(
            width = 1.75.dp,
            color = ComicInkRim
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 3.dp, bottom = 3.dp)
            .comicPanelShadow(cornerRadius = 15.dp, offsetX = 3.dp, offsetY = 3.dp)
            .clip(RoundedCornerShape(15.dp))
            .clickable { onNavigate(item.url) }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (!item.imageUrl.isNullOrBlank() && !imageFailed) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(2.35f)
                        .background(colorScheme.surfaceContainerHigh)
                ) {
                    AsyncImage(
                        model = coil.request.ImageRequest.Builder(LocalContext.current)
                            .data(item.imageUrl)
                            .crossfade(true)
                            .build(),
                        contentDescription = headline,
                        contentScale = ContentScale.Crop,
                        onError = { imageFailed = true },
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color.Transparent,
                                        colorScheme.surfaceContainer.copy(alpha = 0.96f)
                                    )
                                )
                            )
                    )
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.weight(1f, fill = false)
                    ) {
                        if (brandDrawableId != null) {
                            Icon(
                                painter = painterResource(brandDrawableId),
                                contentDescription = null,
                                tint = brandColor,
                                modifier = Modifier.size(10.dp)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(brandColor)
                            )
                        }
                        Text(
                            text = publisher.uppercase(),
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.5.sp,
                            letterSpacing = 0.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = brandColor.copy(alpha = 0.94f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = displayTime,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 9.5.sp,
                        color = TextMuted
                    )
                }
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = colorScheme.onSurface.copy(alpha = 0.09f),
                    modifier = Modifier.padding(vertical = 7.dp)
                )
                Text(
                    text = headline,
                    fontSize = 14.5.sp,
                    lineHeight = 19.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun NewsFeedCard(item: KaspaNewsItem, onNavigate: (String) -> Unit) {
    val colorScheme = MaterialTheme.colorScheme
    val defaultPublisher = stringResource(R.string.news_desk_fallback)
    val brandColor = newsCategoryAccentColor(item.category)
    val brandDrawableId = newsCategoryDrawableId(item.category)
    val publisher = remember(item.author, item.url, item.category, item.title, defaultPublisher) {
        extractEditorialPublisher(item, defaultPublisher)
    }
    val headline = remember(item.title, publisher) { cleanEditorialHeadline(item, publisher) }
    val summary = remember(item.desc, headline) { cleanEditorialSummary(item, headline) }
    val displayTime = remember(item.epochMillis) { formatEpochToTime(item.epochMillis, item.timestamp) }
    val isRecent = remember(item.epochMillis) { (System.currentTimeMillis() - item.epochMillis) < 60_000 }
    val hostLabel = remember(item.url) { extractEditorialHost(item.url).takeIf { it.isNotBlank() && it != "news.google.com" } }
    var thumbLoadFailed by remember(item.imageUrl) { mutableStateOf(false) }
    val showRemoteThumb = !item.imageUrl.isNullOrBlank() && !thumbLoadFailed

    Surface(
        shape = RoundedCornerShape(15.dp),
        color = SurfaceCard,
        shadowElevation = 0.dp,
        border = androidx.compose.foundation.BorderStroke(
            width = 1.75.dp,
            color = ComicInkRim
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 3.dp, bottom = 3.dp)
            .comicPanelShadow(cornerRadius = 15.dp, offsetX = 3.dp, offsetY = 3.dp)
            .clip(RoundedCornerShape(15.dp))
            .clickable { onNavigate(item.url) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    if (brandDrawableId != null) {
                        Icon(
                            painter = painterResource(brandDrawableId),
                            contentDescription = null,
                            tint = brandColor,
                            modifier = Modifier.size(10.dp)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(brandColor)
                        )
                    }
                    Text(
                        text = publisher.uppercase(),
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 9.5.sp,
                        letterSpacing = 0.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = brandColor.copy(alpha = 0.95f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.category.equals("GitHub", ignoreCase = true) && item.author.isNotBlank()) {
                        Text(
                            text = "· ${item.author}",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.sp,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = displayTime,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 9.5.sp,
                    color = if (isRecent) colorScheme.primary else TextMuted,
                    fontWeight = if (isRecent) FontWeight.SemiBold else FontWeight.Normal
                )
            }

            HorizontalDivider(
                thickness = 0.5.dp,
                color = colorScheme.onSurface.copy(alpha = 0.09f),
                modifier = Modifier.padding(vertical = 7.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = headline,
                        fontSize = 14.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (summary.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = summary,
                            fontSize = 11.5.sp,
                            color = colorScheme.onSurfaceVariant,
                            lineHeight = 15.5.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (hostLabel != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = hostLabel,
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.5.sp,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (showRemoteThumb) {
                    Spacer(modifier = Modifier.width(12.dp))
                    val thumbShape = RoundedCornerShape(9.dp)
                    AsyncImage(
                        model = coil.request.ImageRequest.Builder(LocalContext.current)
                            .data(item.imageUrl)
                            .crossfade(true)
                            .build(),
                        contentDescription = headline,
                        contentScale = ContentScale.Crop,
                        onError = { thumbLoadFailed = true },
                        modifier = Modifier
                            .width(92.dp)
                            .aspectRatio(4f / 3f)
                            .clip(thumbShape)
                            .border(0.75.dp, colorScheme.onSurface.copy(alpha = 0.14f), thumbShape)
                            .background(colorScheme.surfaceContainerHigh)
                    )
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeVideoCard(
    item: KaspaNewsItem,
    onNavigate: (String) -> Unit,
    isFeatured: Boolean = false
) {
    val rawId = item.videoId?.trim()?.takeIf {
        it.isNotBlank() && !it.equals("undefined", ignoreCase = true) && !it.equals("null", ignoreCase = true)
    } ?: extractYouTubeVideoId(item.url)
    val effectiveVideoId = rawId?.takeIf {
        it.isNotBlank() &&
            !it.equals("undefined", ignoreCase = true) &&
            !it.equals("null", ignoreCase = true) &&
            Regex("^[A-Za-z0-9_-]{6,20}$").matches(it)
    }

    if (effectiveVideoId == null) {
        NewsFeedCard(item = item, onNavigate = onNavigate)
        return
    }

    var isPlaying by remember { mutableStateOf(false) }

    val colorScheme = MaterialTheme.colorScheme
    val brandColor = colorScheme.error
    val brandDrawableId = R.drawable.ic_youtube_logo
    val defaultPublisher = stringResource(R.string.news_desk_fallback)
    val videoPublisher = remember(item.author, item.url, item.category, item.title, defaultPublisher) {
        extractEditorialPublisher(item, defaultPublisher)
    }
    val videoHeadline = remember(item.title, videoPublisher) { cleanEditorialHeadline(item, videoPublisher) }
    val videoSummary = remember(item.desc, videoHeadline) { cleanEditorialSummary(item, videoHeadline) }
    val displayTime = remember(item.epochMillis) { formatEpochToTime(item.epochMillis, item.timestamp) }
    val isRecent = remember(item.epochMillis) { (System.currentTimeMillis() - item.epochMillis) < 60_000 }

    Surface(
        shape = RoundedCornerShape(15.dp),
        color = SurfaceCard,
        shadowElevation = 0.dp,
        border = androidx.compose.foundation.BorderStroke(
            width = 1.75.dp,
            color = if (isFeatured) brandColor.copy(alpha = 0.72f) else ComicInkRim
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 3.dp, bottom = 3.dp)
            .comicPanelShadow(cornerRadius = 15.dp, offsetX = 3.dp, offsetY = 3.dp)
            .clip(RoundedCornerShape(15.dp))
            .testTag("news_video_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    if (isFeatured) {
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = brandColor.copy(alpha = 0.14f),
                            border = androidx.compose.foundation.BorderStroke(0.6.dp, brandColor.copy(alpha = 0.45f))
                        ) {
                            Text(
                                text = stringResource(R.string.news_featured_video),
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 8.sp,
                                letterSpacing = 0.7.sp,
                                fontWeight = FontWeight.Bold,
                                color = brandColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Icon(
                        painter = painterResource(brandDrawableId),
                        contentDescription = null,
                        tint = brandColor,
                        modifier = Modifier.size(10.dp)
                    )
                    Text(
                        text = videoPublisher.uppercase(),
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 9.5.sp,
                        letterSpacing = 0.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = brandColor.copy(alpha = 0.95f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = displayTime,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 9.5.sp,
                        color = if (isRecent) colorScheme.primary else TextMuted,
                        fontWeight = if (isRecent) FontWeight.SemiBold else FontWeight.Normal
                    )
                    if (isPlaying) {
                        Surface(
                            shape = CircleShape,
                            color = colorScheme.surfaceContainerHigh,
                            border = androidx.compose.foundation.BorderStroke(
                                0.65.dp,
                                colorScheme.onSurface.copy(alpha = 0.18f)
                            ),
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .clickable { isPlaying = false }
                                .testTag("news_video_close_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(R.string.news_close_video),
                                    tint = colorScheme.onSurface,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(
                thickness = 0.5.dp,
                color = colorScheme.onSurface.copy(alpha = 0.09f),
                modifier = Modifier.padding(vertical = 7.dp)
            )

            if (isPlaying) {
                val playerShape = RoundedCornerShape(9.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(playerShape)
                        .border(0.75.dp, colorScheme.onSurface.copy(alpha = 0.14f), playerShape)
                        .background(colorScheme.scrim)
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            android.webkit.WebView(ctx).apply {
                                layoutParams = android.view.ViewGroup.LayoutParams(
                                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                    android.view.ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                setLayerType(android.view.View.LAYER_TYPE_NONE, null)
                                overScrollMode = android.view.View.OVER_SCROLL_NEVER
                                isVerticalScrollBarEnabled = false
                                isHorizontalScrollBarEnabled = false

                                val cookieManager = android.webkit.CookieManager.getInstance()
                                cookieManager.setAcceptCookie(true)
                                // This standalone YouTube player has no access to the browser
                                // screen's cookie-preference state. Keep third-party cookies disabled
                                // here rather than referencing an out-of-scope preference.
                                cookieManager.setAcceptThirdPartyCookies(this, false)

                                settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    mediaPlaybackRequiresUserGesture = false
                                    loadWithOverviewMode = false
                                    useWideViewPort = false
                                    textZoom = 100
                                    allowFileAccess = false
                                    allowContentAccess = false
                                    @Suppress("DEPRECATION")
                                    allowFileAccessFromFileURLs = false
                                    @Suppress("DEPRECATION")
                                    allowUniversalAccessFromFileURLs = false
                                    javaScriptCanOpenWindowsAutomatically = false
                                    setGeolocationEnabled(false)
                                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                        safeBrowsingEnabled = true
                                    }
                                    com.example.util.KaspaWebViewConfigurator.applyKazviewSettings(this)
                                    val defaultUa = userAgentString
                                    userAgentString = defaultUa.replace("; wv", "")
                                    domStorageEnabled = true
                                    mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                    cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
                                }
                                webChromeClient = object : android.webkit.WebChromeClient() {
                                    override fun getDefaultVideoPoster(): android.graphics.Bitmap? {
                                        return android.graphics.Bitmap.createBitmap(16, 16, android.graphics.Bitmap.Config.ARGB_8888)
                                    }
                                    override fun onPermissionRequest(request: android.webkit.PermissionRequest?) {
                                        request?.deny()
                                    }
                                }
                                webViewClient = object : android.webkit.WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: android.webkit.WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                                        val uri = request?.url ?: return false
                                        val targetUrl = uri.toString()
                                        val scheme = uri.scheme?.lowercase().orEmpty()
                                        val host = uri.host?.lowercase().orEmpty()
                                        val path = uri.path.orEmpty()
                                        if (scheme == "about" || scheme == "data") return false
                                        val isTrustedYoutubeEmbed = scheme == "https" &&
                                            (host == "www.youtube-nocookie.com" || host == "youtube-nocookie.com") &&
                                            path.startsWith("/embed/")
                                        if (isTrustedYoutubeEmbed) return false
                                        if (scheme == "http" || scheme == "https") {
                                            onNavigate(targetUrl)
                                        }
                                        return true
                                    }
                                    override fun onSafeBrowsingHit(
                                        view: android.webkit.WebView?,
                                        request: android.webkit.WebResourceRequest?,
                                        threatType: Int,
                                        callback: android.webkit.SafeBrowsingResponse?
                                    ) {
                                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
                                            callback?.backToSafety(true)
                                        }
                                    }
                                    @SuppressLint("WebViewClientOnReceivedSslError")
                                    override fun onReceivedSslError(
                                        view: android.webkit.WebView?,
                                        handler: android.webkit.SslErrorHandler?,
                                        error: android.net.http.SslError?
                                    ) {
                                        handler?.cancel()
                                    }
                                    override fun onRenderProcessGone(view: android.webkit.WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                                        (view?.parent as? android.view.ViewGroup)?.removeView(view)
                                        try {
                                            view?.destroy()
                                        } catch (_: Exception) {}
                                        return true
                                    }
                                }

                                val embedHtml = """
                                    <!DOCTYPE html>
                                    <html lang="en">
                                    <head>
                                    <meta charset="utf-8">
                                    <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
                                    <meta name="referrer" content="strict-origin-when-cross-origin">
                                    <style>
                                        * { margin:0; padding:0; box-sizing:border-box; background:#000; }
                                        body, html { width:100%; height:100%; overflow:hidden; }
                                        iframe { width:100%; height:100%; border:none; display:block; }
                                    </style>
                                    </head>
                                    <body>
                                    <iframe 
                                        src="https://www.youtube-nocookie.com/embed/$effectiveVideoId?autoplay=1&playsinline=1&rel=0&enablejsapi=1&fs=1&widget_referrer=https%3A%2F%2Fwww.youtube-nocookie.com" 
                                        frameborder="0"
                                        allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share" 
                                        referrerpolicy="strict-origin-when-cross-origin"
                                        allowfullscreen>
                                    </iframe>
                                    </body>
                                    </html>
                                """.trimIndent()
                                loadDataWithBaseURL("https://www.youtube-nocookie.com", embedHtml, "text/html", "UTF-8", "https://www.youtube-nocookie.com")
                            }
                        },
                        onRelease = { webView ->
                            webView.stopLoading()
                            webView.loadUrl("about:blank")
                            webView.destroy()
                        }
                    )
                }

                Spacer(modifier = Modifier.height(9.dp))

                Text(
                    text = videoHeadline,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { onNavigate(item.url) }
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onNavigate(item.url) }
                    ) {
                        Text(
                            text = videoHeadline,
                            fontSize = 14.sp,
                            lineHeight = 19.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurface,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (videoSummary.isNotBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = videoSummary,
                                fontSize = 11.5.sp,
                                color = colorScheme.onSurfaceVariant,
                                lineHeight = 15.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    val thumbShape = RoundedCornerShape(9.dp)
                    Box(
                        modifier = Modifier
                            .width(124.dp)
                            .aspectRatio(16f / 9f)
                            .clip(thumbShape)
                            .border(0.75.dp, colorScheme.onSurface.copy(alpha = 0.16f), thumbShape)
                            .background(colorScheme.surfaceContainerHigh)
                            .clickable { isPlaying = true }
                            .testTag("news_video_play_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        AsyncImage(
                            model = coil.request.ImageRequest.Builder(LocalContext.current)
                                .data("https://img.youtube.com/vi/$effectiveVideoId/hqdefault.jpg")
                                .crossfade(true)
                                .build(),
                            contentDescription = videoHeadline,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            colorScheme.scrim.copy(alpha = 0.14f),
                                            colorScheme.scrim.copy(alpha = 0.56f)
                                        )
                                    )
                                )
                        )
                        Surface(
                            shape = CircleShape,
                            color = colorScheme.surfaceContainer.copy(alpha = 0.84f),
                            border = androidx.compose.foundation.BorderStroke(
                                0.85.dp,
                                colorScheme.onSurface.copy(alpha = 0.34f)
                            ),
                            modifier = Modifier.size(32.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = stringResource(R.string.news_play_video),
                                    tint = colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        if (!item.duration.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = colorScheme.surfaceContainer.copy(alpha = 0.90f),
                                border = androidx.compose.foundation.BorderStroke(
                                    0.5.dp,
                                    colorScheme.onSurface.copy(alpha = 0.18f)
                                ),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(4.dp)
                            ) {
                                Text(
                                    text = item.duration,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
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
fun FindInPageBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onClose: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = SurfaceDark,
        border = androidx.compose.foundation.BorderStroke(1.5.dp, ComicInkOutline)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "Close Find", tint = TextMuted)
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .weight(1f)
                    .background(SurfaceCard, RoundedCornerShape(10.dp))
                    .border(1.5.dp, ComicInkRim, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                textStyle = TextStyle(color = TextPrimary, fontSize = 14.sp),
                cursorBrush = SolidColor(ElectricCyan),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search)
            )
            IconButton(onClick = onPrevious) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Previous", tint = TextMuted)
            }
            IconButton(onClick = onNext) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Next", tint = TextMuted)
            }
        }
    }
}

@Composable
fun ThemeOptionCard(
    title: String,
    subtitle: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    ComicPanelCard(
        onClick = onClick,
        containerColor = if (isSelected) SurfaceElevated else SurfaceDark,
        borderColor = if (isSelected) ElectricCyan else ComicInkRim,
        cornerRadius = 12.dp,
        borderWidth = 1.75.dp,
        shadowOffset = 2.5.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontFamily = SpaceGroteskFamily,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(text = subtitle, color = TextMuted, fontSize = 12.sp)
            }
            if (isSelected) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Selected",
                    tint = ElectricCyan,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/**
     * Dynamic top-frame viewport layout helper for Desktop mode presentation.
     * Evaluates desktop mode from runtime navigator.userAgent so WebView reloads after toggling
     * Desktop Mode ON/OFF take effect cleanly, skips subframes and CAPTCHA/challenge pages
     * (by URL at document-start AND dynamically if a widget mounts later), and never tampers
     * with native HTMLMetaElement / navigator prototypes.
     */
    /**
     * Applies a conventional desktop layout viewport without forcing an oversized CSS
     * minimum width. WebView's loadWithOverviewMode performs the initial fit-to-screen;
     * pinch zoom and horizontal panning remain available to the user.
     */
    internal fun getBrowserDesktopViewportScript(isDesktop: Boolean): String {
        return """
        (function() {
            try {
                if (window.top !== window.self) return;

                var host = (window.location && window.location.hostname || '').toLowerCase();
                var path = (window.location && window.location.pathname || '').toLowerCase();
                var search = (window.location && window.location.search || '').toLowerCase();

                function isChallengeDocument() {
                    try {
                        if (host.indexOf('challenges.cloudflare.com') !== -1 ||
                            host.indexOf('hcaptcha.com') !== -1 ||
                            host.indexOf('recaptcha.net') !== -1 ||
                            host.indexOf('arkoselabs.com') !== -1 ||
                            host.indexOf('octocaptcha.com') !== -1 ||
                            host.indexOf('geetest.com') !== -1 ||
                            host.indexOf('friendlycaptcha.com') !== -1 ||
                            host.indexOf('captcha-delivery.com') !== -1 ||
                            host.indexOf('datadome.co') !== -1 ||
                            host.indexOf('accounts.google.com') !== -1 ||
                            path.indexOf('/cdn-cgi/') !== -1 ||
                            path.indexOf('/recaptcha') !== -1 ||
                            path.indexOf('/hcaptcha') !== -1 ||
                            path.indexOf('/turnstile') !== -1 ||
                            search.indexOf('__cf_chl_') !== -1) return true;

                        var title = (document.title || '').toLowerCase();
                        var cloudflareChallengeTitle = 'Just a moment';
                        var managedChallengeTitle = 'Performing security verification';
                        return title.indexOf(cloudflareChallengeTitle.toLowerCase()) !== -1 ||
                            title.indexOf(managedChallengeTitle.toLowerCase()) !== -1 ||
                            title.indexOf('security verification') !== -1 ||
                            title.indexOf('attention required') !== -1 ||
                            !!document.getElementById('challenge-running') ||
                            !!document.getElementById('challenge-form') ||
                            !!document.getElementById('challenge-stage') ||
                            !!document.getElementById('challenge-error-title') ||
                            !!document.querySelector(
                                'script[src*="/cdn-cgi/challenge-platform"], div.cf-turnstile, .g-recaptcha, .h-captcha'
                            );
                    } catch (_) {
                        return true;
                    }
                }

                var isDesktopMode = $isDesktop;
                var DESKTOP_VIEWPORT = 'width=980, user-scalable=yes';
                var MOBILE_VIEWPORT = 'width=device-width, initial-scale=1.0';
                var observer = window.__kaspa_desktop_observer;
                if (observer) {
                    observer.disconnect();
                    window.__kaspa_desktop_observer = null;
                }

                function cleanupDesktopOverrides() {
                    try {
                        var desktopStyle = document.getElementById('__kaspa_desktop_css');
                        if (desktopStyle && desktopStyle.parentNode) {
                            desktopStyle.parentNode.removeChild(desktopStyle);
                        }
                        var metas = document.querySelectorAll('meta[name="viewport"]');
                        for (var i = metas.length - 1; i >= 0; i--) {
                            if (metas[i].getAttribute('data-kaspa-created') === '1') {
                                if (metas[i].parentNode) metas[i].parentNode.removeChild(metas[i]);
                            } else {
                                var original = metas[i].getAttribute('data-kaspa-orig-viewport');
                                if (original !== null) {
                                    metas[i].setAttribute('content', original);
                                    metas[i].removeAttribute('data-kaspa-orig-viewport');
                                }
                            }
                        }
                    } catch (_) {}
                }

                function startDesktopMode() {
                    try {
                        if (window.top !== window.self || isChallengeDocument()) return;
                        // A viewport meta element belongs in <head>. At document-start
                        // document.head may not exist yet; never insert it under <html>.
                        var head = document.head;
                        if (!head) return;
                        var metas = document.querySelectorAll('meta[name="viewport"]');

                        if (isDesktopMode) {
                            if (!metas.length) {
                                var meta = document.createElement('meta');
                                meta.name = 'viewport';
                                meta.content = DESKTOP_VIEWPORT;
                                meta.setAttribute('data-kaspa-created', '1');
                                head.insertBefore(meta, head.firstChild);
                            } else {
                                for (var i = 0; i < metas.length; i++) {
                                    if (metas[i].getAttribute('data-kaspa-orig-viewport') === null &&
                                        metas[i].getAttribute('data-kaspa-created') !== '1') {
                                        metas[i].setAttribute(
                                            'data-kaspa-orig-viewport',
                                            metas[i].getAttribute('content') || ''
                                        );
                                    }
                                    if (metas[i].getAttribute('content') !== DESKTOP_VIEWPORT) {
                                        metas[i].setAttribute('content', DESKTOP_VIEWPORT);
                                    }
                                }
                            }
                        } else {
                            cleanupDesktopOverrides();
                        }
                    } catch (_) {}
                }

                if (isDesktopMode) {
                    if (document.readyState === 'loading') {
                        document.addEventListener('DOMContentLoaded', startDesktopMode, { once: true });
                    } else {
                        startDesktopMode();
                    }

                    // Observe the document element, not only the current head: at
                    // document-start the head may be created after this script runs.
                    var targetNode = document; // Document exists before <html>/<head> during document-start injection.
                    if (targetNode && window.MutationObserver) {
                        var mo = new MutationObserver(function(records) {
                            if (isChallengeDocument()) {
                                cleanupDesktopOverrides();
                                mo.disconnect();
                                window.__kaspa_desktop_observer = null;
                                return;
                            }
                            for (var i = 0; i < records.length; i++) {
                                var record = records[i];
                                if (record.type === 'childList' || record.type === 'attributes') {
                                    startDesktopMode();
                                    break;
                                }
                            }
                        });
                        mo.observe(targetNode, {
                            childList: true,
                            subtree: true,
                            attributes: true,
                            attributeFilter: ['name', 'content']
                        });
                        window.__kaspa_desktop_observer = mo;
                    }
                } else {
                    // Desktop mode is off: remove desktop overrides, then explicitly restore
                    // the standard full-device-width responsive mobile viewport.
                    cleanupDesktopOverrides();
                    var mobileHead = document.head;
                    if (mobileHead) {
                        var mobileMetas = document.querySelectorAll('meta[name="viewport"]');
                        if (!mobileMetas.length) {
                            var mobileMeta = document.createElement('meta');
                            mobileMeta.name = 'viewport';
                            mobileMeta.content = MOBILE_VIEWPORT;
                            mobileMeta.setAttribute('data-kaspa-mobile', '1');
                            mobileHead.insertBefore(mobileMeta, mobileHead.firstChild);
                        } else {
                            for (var j = 0; j < mobileMetas.length; j++) {
                                mobileMetas[j].setAttribute('content', MOBILE_VIEWPORT);
                            }
                        }
                    }
                }
            } catch (_) {}
        })();
        """.trimIndent()
    }
