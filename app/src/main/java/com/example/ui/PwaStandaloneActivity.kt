package com.example.ui

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentActivity
import com.example.MainActivity
import com.example.engine.BrowserEngineManager
import com.example.network.CronetClientFactory
import com.example.network.KaspaPrivacyEngine
import com.example.network.KaspaPrivacyRelayEngine
import com.example.network.NativeIntentRoutingEngine
import com.example.network.WebViewAssetLruCache
import com.example.ui.theme.*
import com.example.util.BrowserTabWebViewManager
import com.example.util.KaspaWebViewConfigurator
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream

/**
 * Dedicated Standalone Web Application (PWA / WebAPK) Activity.
 *
 * Implements complete Web Platform standards for installed PWAs:
 * 1. Full Browser Engine Parity (JavaScript, DOM Storage, IndexedDB, Cookies, Service Worker).
 * 2. Independent Window / Document Space (FLAG_ACTIVITY_NEW_DOCUMENT).
 * 3. Lifecycle-safe state restoration with zero unnecessary reloads.
 * 4. Error recovery protection against blank screens.
 */
class PwaStandaloneActivity : FragmentActivity() {

    companion object {
        private const val TAG = "PWA"
    }

    private var targetUrl: String = ""
    private var appTitle: String = ""
    private var webView: WebView? = null
    private var savedWebViewBundle: Bundle? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Global crash handler to protect background renderers
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val msg = throwable.message.orEmpty().lowercase()
            val stack = Log.getStackTraceString(throwable).lowercase()
            val isNonFatal = thread.name.contains("Render", ignoreCase = true) ||
                    thread.name.contains("Chromium", ignoreCase = true) ||
                    thread.name.contains("Chrome", ignoreCase = true) ||
                    msg.contains("rendernode") ||
                    msg.contains("render_node") ||
                    msg.contains("variations") ||
                    msg.contains("mesa") ||
                    msg.contains("gallium") ||
                    msg.contains("gles") ||
                    msg.contains("egl") ||
                    msg.contains("supervised") ||
                    stack.contains("android.webkit") ||
                    stack.contains("org.chromium") ||
                    stack.contains("superviseduser") ||
                    stack.contains("rendernode")
            if (isNonFatal) {
                Log.w(TAG, "Suppressed non-fatal renderer crash in PWA: ${throwable.message}")
                return@setDefaultUncaughtExceptionHandler
            }
            defaultHandler?.uncaughtException(thread, throwable)
        }

        // Prepare Chromium WebView cache/storage directories safely before async startup
        BrowserEngineManager.ensureWebViewDirectories(applicationContext)
        BrowserEngineManager.warmUpEngineAsync(applicationContext) {
            KaspaWebViewConfigurator.initServiceWorkerSupport()
        }

        // Initialize background networking
        try {
            CronetClientFactory.initialize(applicationContext)
            WebViewAssetLruCache.initialize(applicationContext)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to initialize network services in PWA: ${e.message}")
        }

        extractIntentData(intent)
        savedWebViewBundle = savedInstanceState?.getBundle("PWA_WEBVIEW_STATE")
        if (savedWebViewBundle != null) {
            Log.d(TAG, "[PWA] state restored from savedInstanceState")
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView?.canGoBack() == true) {
                    webView?.goBack()
                } else {
                    finish()
                }
            }
        })

        setContent {
            MyApplicationTheme {
                PwaStandaloneScreen(
                    initialUrl = targetUrl,
                    initialTitle = appTitle,
                    savedStateBundle = savedWebViewBundle,
                    onOpenInBrowser = { url ->
                        val browserIntent = Intent(this@PwaStandaloneActivity, MainActivity::class.java).apply {
                            action = Intent.ACTION_VIEW
                            data = Uri.parse(url)
                            putExtra("PWA_URL", url)
                            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        }
                        startActivity(browserIntent)
                        finish()
                    },
                    onCloseApp = { finish() },
                    onWebViewCreated = { wv ->
                        webView = wv
                        Log.d(TAG, "[PWA] WebView created for $targetUrl")
                    }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Idempotent: Never call webView.reload() or loadUrl() from onStart
    }

    override fun onResume() {
        super.onResume()
        // Idempotent: Never call webView.reload() or loadUrl() from onResume
    }

    override fun onPause() {
        super.onPause()
        try {
            CookieManager.getInstance().flush()
        } catch (_: Exception) {}
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        try {
            val bundle = Bundle()
            webView?.let { com.example.engine.BrowserEngineManager.saveWebViewStateBounded(it, bundle) }
            outState.putBundle("PWA_WEBVIEW_STATE", bundle)
            outState.putString("PWA_SAVED_URL", webView?.url ?: targetUrl)
            outState.putString("PWA_SAVED_TITLE", appTitle)
            Log.d(TAG, "[PWA] state saved")
        } catch (e: Exception) {
            Log.w(TAG, "Notice saving PWA instance state: ${e.message}")
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractIntentData(intent)
        val currentWvUrl = webView?.url
        if (targetUrl.isNotBlank() && !BrowserTabWebViewManager.isSameUrl(currentWvUrl, targetUrl)) {
            Log.d(TAG, "[PWA] onNewIntent: loading new URL $targetUrl (was: $currentWvUrl)")
            webView?.loadUrl(targetUrl)
        } else {
            Log.d(TAG, "[PWA] onNewIntent: prevented reload because URL matches ($currentWvUrl)")
        }
    }

    private fun extractIntentData(intent: Intent?) {
        val action = intent?.action ?: Intent.ACTION_VIEW
        val dataUri = intent?.data
        val dataUrl = dataUri?.toString()
        val extraUrl = intent?.getStringExtra("PWA_URL")
            ?: intent?.getStringExtra("PWA_START_URL")

        // Priority: Explicit PWA Intent extra > Intent data URI > default fallback
        val candidateUrl = when {
            !extraUrl.isNullOrBlank() -> extraUrl
            !dataUrl.isNullOrBlank() -> dataUrl
            else -> "https://kaspa.org"
        }.trim()

        val candidateUri = runCatching { Uri.parse(candidateUrl) }.getOrNull()
        val scheme = candidateUri?.scheme?.lowercase()
        targetUrl = when {
            (scheme == "http" || scheme == "https") && !candidateUri.host.isNullOrBlank() -> candidateUrl
            scheme == null && !candidateUrl.contains(":") && candidateUrl.contains(".") -> "https://$candidateUrl"
            else -> "https://kaspa.org"
        }

        appTitle = intent?.getStringExtra("PWA_TITLE")
            ?: intent?.getStringExtra("title")
            ?: runCatching { Uri.parse(targetUrl).host }.getOrNull()
            ?: "Web App"

        // Diagnostics logging (Requirements 1 & 16)
        Log.d(TAG, "[PWA] intent=$intent")
        Log.d(TAG, "[PWA] action=$action")
        Log.d(TAG, "[PWA] data=$dataUri")
        Log.d(TAG, "[PWA] launchUrl=$targetUrl")
    }

    override fun onDestroy() {
        try {
            webView?.stopLoading()
            (webView?.parent as? ViewGroup)?.removeView(webView)
            webView?.destroy()
            webView = null
        } catch (_: Exception) {}
        super.onDestroy()
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PwaStandaloneScreen(
    initialUrl: String,
    initialTitle: String,
    savedStateBundle: Bundle? = null,
    onOpenInBrowser: (String) -> Unit,
    onCloseApp: () -> Unit,
    onWebViewCreated: (WebView) -> Unit
) {
    val context = LocalContext.current

    var currentUrl by remember { mutableStateOf(initialUrl) }
    var pageTitle by remember { mutableStateOf(initialTitle) }
    var isLoading by remember { mutableStateOf(false) }
    val challengeCookieHosts = remember { java.util.concurrent.ConcurrentHashMap.newKeySet<String>() }
    var webProgress by remember { mutableFloatStateOf(0f) }
    var isProgressBarVisible by remember { mutableStateOf(false) }
    val animatedWebProgress by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (isProgressBarVisible) webProgress.coerceIn(0.05f, 1f) else 0f,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = if (webProgress >= 1f) 220 else 180,
            easing = androidx.compose.animation.core.FastOutSlowInEasing
        ),
        label = "pwaWebProgressAnimation"
    )

    LaunchedEffect(webProgress, isLoading) {
        if (isLoading || webProgress > 0f) {
            if (webProgress < 1f) {
                isProgressBarVisible = true
            } else {
                isProgressBarVisible = true
                kotlinx.coroutines.delay(280L)
                isProgressBarVisible = false
            }
        } else {
            isProgressBarVisible = false
        }
    }
    var isRefreshing by remember { mutableStateOf(false) }
    var isDesktopMode by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var canGoBack by remember { mutableStateOf(false) }

    var customVideoView by remember { mutableStateOf<View?>(null) }
    var customVideoCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var pendingPermissionRequest by remember { mutableStateOf<PermissionRequest?>(null) }
    var pendingPermissionOrigin by remember { mutableStateOf<String?>(null) }
    var pendingGeoOrigin by remember { mutableStateOf<String?>(null) }
    var pendingGeoCallback by remember { mutableStateOf<GeolocationPermissions.Callback?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pwaRecreateKey by remember { mutableStateOf(0) }
    val pwaScope = rememberCoroutineScope()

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
    remember {
        com.example.security.CredentialSettingsStore.init(context)
        true
    }
    val pwaWebAuthEnabled by com.example.security.CredentialSettingsStore.webAuthEnabled.collectAsState()
    val pwaOfferToSave by com.example.security.CredentialSettingsStore.offerToSavePasswords.collectAsState()
    val pwaAutoCreatePasskey by com.example.security.CredentialSettingsStore.autoCreatePasskeyEnabled.collectAsState()
    val pwaAllowPasskeyUpgrade by com.example.security.CredentialSettingsStore.allowPasskeyUpgradeEnabled.collectAsState()
    val pwaAutoSignIn by com.example.security.CredentialSettingsStore.autoSignInEnabled.collectAsState()
    val pwaBreachedMap by com.example.security.CredentialSettingsStore.breachedCredentials.collectAsState()

    val pwaVaultRepo = remember {
        com.example.security.PasswordVaultRepository(
            com.example.data.AppDatabase.getDatabase(context).vaultCredentialDao()
        )
    }
    var pwaAutofillEvent by remember { mutableStateOf<com.example.security.AutofillFormEvent?>(null) }
    var pwaMatchingCreds by remember { mutableStateOf<List<com.example.data.VaultCredentialEntity>>(emptyList()) }
    var pwaPendingSave by remember { mutableStateOf<com.example.security.PendingCredentialSave?>(null) }
    var pwaVaultUnlocked by remember { mutableStateOf(false) }
    var pwaPendingPasskeyConfirm by remember { mutableStateOf<com.example.network.PasskeyConfirmationRequest?>(null) }
    var pwaPendingPasskeyRecovery by remember { mutableStateOf<com.example.network.PasskeyRecoveryEvent?>(null) }
    var pwaLastAutoSignedInUrl by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(
        pwaWebAuthEnabled,
        pwaAutoCreatePasskey,
        pwaAllowPasskeyUpgrade,
        pwaAutoSignIn
    ) {
        webViewRef?.let { wv ->
            KaspaWebViewConfigurator.applyWebAuthenticationSupport(wv.settings, pwaWebAuthEnabled)
            com.example.network.KaspaWebAuthnBridge.syncPageScriptAndPolicy(wv, wv.url)
        }
    }

    LaunchedEffect(pwaAutofillEvent) {
        val ev = pwaAutofillEvent
        pwaMatchingCreds = if (ev != null) {
            runCatching { pwaVaultRepo.getMatchingCredentialsForUrl(ev.url) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
    }
    LaunchedEffect(pwaPendingSave, pwaPendingPasskeyRecovery) {
        val targetUrl = pwaPendingSave?.url ?: pwaPendingPasskeyRecovery?.url
        if (targetUrl != null && pwaMatchingCreds.isEmpty()) {
            pwaMatchingCreds = runCatching { pwaVaultRepo.getMatchingCredentialsForUrl(targetUrl) }.getOrDefault(emptyList())
        }
    }
    LaunchedEffect(pwaAutofillEvent, pwaMatchingCreds, pwaVaultUnlocked, pwaAutoSignIn) {
        val ev = pwaAutofillEvent ?: return@LaunchedEffect
        if (ev.isNewPasswordField || !pwaAutoSignIn || !pwaVaultUnlocked) return@LaunchedEffect
        if (pwaLastAutoSignedInUrl == ev.url) return@LaunchedEffect
        val passwordMatches = pwaMatchingCreds.filter { it.hasPassword }
        if (passwordMatches.size == 1) {
            val cred = passwordMatches.first()
            val pw = pwaVaultRepo.decryptPassword(cred)
            if (pw != null) {
                pwaLastAutoSignedInUrl = ev.url
                com.example.security.PasswordAutofillBridge.fillCredentials(
                    webViewRef,
                    cred.username,
                    pw,
                    expectedHost = cred.host
                )
                pwaScope.launch { runCatching { pwaVaultRepo.markUsed(cred.id) } }
                pwaAutofillEvent = null
            }
        }
    }

    val pwaContext = androidx.compose.ui.platform.LocalContext.current
    val fileChooserLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val uris = com.example.util.WebChromeUploadHelper.parseResultUris(result.resultCode, result.data, pwaContext)
            com.example.util.WebChromeUploadHelper.completeUpload(uris)
        } else {
            com.example.util.WebChromeUploadHelper.completeUpload(null)
        }
    }

    DisposableEffect(fileChooserLauncher) {
        com.example.util.WebChromeUploadHelper.activeLauncher = { chooserIntent ->
            try {
                fileChooserLauncher.launch(chooserIntent)
                true
            } catch (e: Throwable) {
                android.util.Log.e("PwaStandaloneActivity", "Failed to launch file chooser: ${e.message}")
                false
            }
        }
        onDispose {
            com.example.util.WebChromeUploadHelper.activeLauncher = null
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val req = pendingPermissionRequest
        val expectedUri = pendingPermissionOrigin?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val expectedHost = expectedUri?.host?.lowercase()
        val activeUrl = webViewRef?.url ?: currentUrl
        val currentOrigin = runCatching { Uri.parse(activeUrl) }.getOrNull()
        val currentHost = currentOrigin?.host?.lowercase()
        val isOriginStillValid = expectedUri?.scheme?.equals("https", ignoreCase = true) == true &&
            expectedHost != null && currentHost != null &&
            (expectedHost == currentHost || expectedHost.endsWith(".$currentHost"))

        if (req != null) {
            val resourcesToGrant = mutableListOf<String>()
            if (req.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE) &&
                grants[android.Manifest.permission.RECORD_AUDIO] == true
            ) {
                resourcesToGrant.add(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
            }
            if (req.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE) &&
                grants[android.Manifest.permission.CAMERA] == true
            ) {
                resourcesToGrant.add(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
            }

            if (isOriginStillValid && resourcesToGrant.isNotEmpty()) {
                req.grant(resourcesToGrant.toTypedArray())
            } else {
                req.deny()
            }
            pendingPermissionRequest = null
            pendingPermissionOrigin = null
        }
    }

    fun applyDesktopModeToggle(wv: WebView, desktop: Boolean) {
        val defaultDeviceUa = try {
            WebSettings.getDefaultUserAgent(context)
        } catch (_: Throwable) {
            null
        }
        wv.stopLoading()
        KaspaPrivacyEngine.applyUserAgentAndMetadata(wv.settings, desktop, defaultDeviceUa)
        wv.setInitialScale(0)
        wv.settings.cacheMode = WebSettings.LOAD_NO_CACHE
        val target = wv.url ?: currentUrl
        if (target.isNotBlank() && !target.startsWith("data:")) {
            wv.loadUrl(target)
        } else {
            wv.settings.cacheMode = WebSettings.LOAD_DEFAULT
        }
    }

    androidx.activity.compose.BackHandler(enabled = canGoBack || webViewRef?.canGoBack() == true) {
        if (webViewRef?.canGoBack() == true) {
            webViewRef?.goBack()
        } else {
            onCloseApp()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Standalone PWA Native Header with Custom Refresh (Non-blocking, does not obstruct PWA viewport or lists)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            color = Color(0xFF0F1523),
            border = androidx.compose.foundation.BorderStroke(1.dp, SurfaceCardBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    if (canGoBack || webViewRef?.canGoBack() == true) {
                        IconButton(
                            onClick = { webViewRef?.goBack() },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = ElectricCyan,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                    }

                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(EmeraldMesh)
                    )
                    Spacer(modifier = Modifier.width(8.dp))

                    Text(
                        text = pageTitle.ifBlank { initialTitle.ifBlank { "Web Application" } },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Custom Refresh Button: manual on-demand reload, removing accidental auto-refresh gestures
                    IconButton(
                        onClick = {
                            if (!isLoading) {
                                isLoading = true
                                isRefreshing = true
                                webProgress = 0.15f
                                val activeUrl = webViewRef?.url.orEmpty()
                                if (activeUrl.isBlank() || activeUrl == "about:blank" || activeUrl.startsWith("kaspa-error://", ignoreCase = true)) {
                                    val target = currentUrl.takeIf { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) } ?: initialUrl
                                    webViewRef?.loadUrl(target)
                                } else {
                                    webViewRef?.reload()
                                }
                            }
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Custom Refresh",
                            tint = if (isLoading) EmeraldMesh else ElectricCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Box {
                        IconButton(
                            onClick = { showMenu = true },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "Options",
                                tint = TextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        ScrollableThreeDotsMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Refresh Page", color = TextPrimary) },
                                leadingIcon = {
                                    Icon(Icons.Default.Refresh, contentDescription = null, tint = ElectricCyan)
                                },
                                onClick = {
                                    showMenu = false
                                    isLoading = true
                                    isRefreshing = true
                                    webProgress = 0.15f
                                    val activeUrl = webViewRef?.url.orEmpty()
                                    if (activeUrl.isBlank() || activeUrl == "about:blank" || activeUrl.startsWith("kaspa-error://", ignoreCase = true)) {
                                        val target = currentUrl.takeIf { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) } ?: initialUrl
                                        webViewRef?.loadUrl(target)
                                    } else {
                                        webViewRef?.reload()
                                    }
                                }
                            )

                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (isDesktopMode) "Request Mobile Site" else "Request Desktop Site",
                                        color = TextPrimary
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        if (isDesktopMode) Icons.Default.PhoneAndroid else Icons.Default.DesktopMac,
                                        contentDescription = null,
                                        tint = ElectricCyan
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    isDesktopMode = !isDesktopMode
                                    webViewRef?.let { wv ->
                                        applyDesktopModeToggle(wv, isDesktopMode)
                                    }
                                }
                            )

                            DropdownMenuItem(
                                text = { Text("Open in Browser", color = TextPrimary) },
                                leadingIcon = {
                                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, tint = ElectricCyan)
                                },
                                onClick = {
                                    showMenu = false
                                    onOpenInBrowser(webViewRef?.url ?: currentUrl)
                                }
                            )

                            DropdownMenuItem(
                                text = { Text("Open in Custom Tab", color = TextPrimary) },
                                leadingIcon = {
                                    Icon(Icons.Default.Language, contentDescription = null, tint = EmeraldMesh)
                                },
                                onClick = {
                                    showMenu = false
                                    com.example.engine.BrowserEngineManager.openInCustomTab(
                                        context,
                                        webViewRef?.url ?: currentUrl
                                    )
                                }
                            )

                            HorizontalDivider(color = SurfaceCardBorder)

                            DropdownMenuItem(
                                text = { Text("Close App", color = RedTamper) },
                                leadingIcon = {
                                    Icon(Icons.Default.Close, contentDescription = null, tint = RedTamper)
                                },
                                onClick = {
                                    showMenu = false
                                    onCloseApp()
                                }
                            )
                        }
                    }
                }
            }
        }

        // Standalone PWA Native Layout - 2dp Chromium progress indicator during page navigation
        AnimatedVisibility(
            visible = isProgressBarVisible,
            enter = fadeIn(animationSpec = androidx.compose.animation.core.tween(durationMillis = 150)),
            exit = fadeOut(animationSpec = androidx.compose.animation.core.tween(durationMillis = 350, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
        ) {
            LinearProgressIndicator(
                progress = { animatedWebProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
                color = ElectricCyan.copy(alpha = 0.85f),
                trackColor = Color.Transparent
            )
        }

        // Standalone Web Viewport - native direct touch dispatch with zero gesture interception
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            androidx.compose.runtime.key(pwaRecreateKey) {
                AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val wv = com.example.ui.NestedWebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        setBackgroundColor(android.graphics.Color.parseColor("#0B0F17"))
                        setLayerType(View.LAYER_TYPE_NONE, null)
                        isHapticFeedbackEnabled = true
                        isVerticalScrollBarEnabled = false
                        isHorizontalScrollBarEnabled = true
                        overScrollMode = View.OVER_SCROLL_NEVER
                        isNestedScrollingEnabled = false
                        setOnScrollChangeListener { _, _, _, _, _ ->
                            // Native touch interception handles this perfectly
                        }

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                        }

                        // Apply full web settings parity (Requirement 3)
                        KaspaWebViewConfigurator.applyWebSettings(
                            webView = this,
                            context = ctx,
                            isDesktop = isDesktopMode,
                            acceptThirdPartyCookies = false,
                            webAuthEnabled = pwaWebAuthEnabled
                        )

                        com.example.security.PasswordAutofillBridge.install(
                            webView = this,
                            onPasswordFormDetected = { ev -> pwaAutofillEvent = ev },
                            onCredentialSubmitted = { pending ->
                                if (com.example.security.CredentialSettingsStore.offerToSavePasswords.value) {
                                    pwaPendingSave = pending
                                }
                            }
                        )

                        com.example.network.KaspaWebAuthnBridge.install(
                            webView = this,
                            scope = pwaScope,
                            onPasskeyRecorded = { info ->
                                pwaScope.launch {
                                    runCatching {
                                        pwaVaultRepo.recordPasskeyCredential(
                                            url = info.url,
                                            rpId = info.rpId,
                                            username = info.username,
                                            siteName = info.siteName
                                        )
                                    }
                                }
                            },
                            onStatusMessage = { msg ->
                                Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                            },
                            onConfirmationRequired = { req -> pwaPendingPasskeyConfirm = req },
                            onRecoveryNeeded = { rec -> pwaPendingPasskeyRecovery = rec }
                        )

                        // Cookie configuration
                        val cookieManager = CookieManager.getInstance()
                        cookieManager.setAcceptCookie(true)
                        cookieManager.setAcceptThirdPartyCookies(this, false)

                        webViewClient = object : WebViewClient() {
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
                                        KaspaWebViewConfigurator.checkAndConfigureForUrl(view, url)
                                    }
                                }
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                if (view != null) {
                                    val defaultDeviceUa = try {
                                        WebSettings.getDefaultUserAgent(ctx)
                                    } catch (_: Throwable) {
                                        null
                                    }
                                    KaspaPrivacyEngine.applyUserAgentAndMetadata(view.settings, isDesktopMode, defaultDeviceUa)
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
                                        CookieManager.getInstance().apply {
                                            setAcceptCookie(true)
                                            setAcceptThirdPartyCookies(view, allowChallengeCookies)
                                        }
                                    } catch (_: Throwable) {}
                                    if (url != null) {
                                        KaspaWebViewConfigurator.checkAndConfigureForUrl(view, url)
                                    }
                                }
                                isLoading = true
                                webProgress = 0.1f
                                canGoBack = view?.canGoBack() == true
                                url?.let {
                                    currentUrl = it
                                    Log.d("PWA", "[PWA] navigation started: $it")
                                }
                                val shieldScript = KaspaPrivacyEngine.getPrivacyShieldScript(
                                    safeGpuMode = !KaspaPrivacyEngine.isDrmRendernodeAvailable,
                                    isDesktop = isDesktopMode,
                                    baseUa = WebSettings.getDefaultUserAgent(ctx)
                                )
                                view?.evaluateJavascript(shieldScript, null)
                                com.example.network.KaspaWebAuthnBridge.syncPageScriptAndPolicy(view, url)
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                isLoading = false
                                isRefreshing = false
                                if (view != null && view.settings.cacheMode != WebSettings.LOAD_DEFAULT) {
                                    view.settings.cacheMode = WebSettings.LOAD_DEFAULT
                                }
                                canGoBack = view?.canGoBack() == true
                                url?.let {
                                    currentUrl = it
                                    Log.d("PWA", "[PWA] navigation finished: $it")
                                }
                                view?.title?.let { if (it.isNotBlank()) pageTitle = it }
                                try {
                                    CookieManager.getInstance().flush()
                                } catch (_: Exception) {}

                                // Soft Keyboard Focus Auto-Scroll Helper
                                view?.evaluateJavascript("""
                                    (function() {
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

                                if (com.example.security.PasswordAutofillBridge.isUrlEligibleForAutofill(url)) {
                                    com.example.security.PasswordAutofillBridge.scanPageForPasswordForms(view, url)
                                    com.example.network.KaspaWebAuthnBridge.syncPageScriptAndPolicy(view, url)
                                } else {
                                    com.example.network.KaspaWebAuthnBridge.syncPageScriptAndPolicy(view, url)
                                    pwaAutofillEvent = null
                                    pwaMatchingCreds = emptyList()
                                }
                            }

                            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                                if (request == null) return null
                                if (request.isForMainFrame) return null
                                val reqUrl = request.url?.toString() ?: return null

                                val reqMethod = request.method ?: "GET"
                                val isGetOrHead = reqMethod.equals("GET", ignoreCase = true) || reqMethod.equals("HEAD", ignoreCase = true)
                                if (!isGetOrHead) {
                                    return null
                                }

                                if (KaspaPrivacyEngine.isEssentialAuthOrCaptchaUrl(reqUrl)) {
                                    val referer = request.requestHeaders?.get("Referer") ?: request.requestHeaders?.get("referer")
                                    val topHost = referer?.let { KaspaPrivacyEngine.extractHostFast(it) }
                                        ?: currentUrl.let { KaspaPrivacyEngine.extractHostFast(it) }
                                    if (!topHost.isNullOrBlank()) {
                                        challengeCookieHosts.add(topHost)
                                    }
                                    view?.post {
                                        try {
                                            val cm = CookieManager.getInstance()
                                            cm.setAcceptCookie(true)
                                            cm.setAcceptThirdPartyCookies(view, true)
                                            cm.flush()
                                        } catch (_: Throwable) {}
                                    }
                                    return null
                                }

                                val mainHost = runCatching { Uri.parse(view?.url ?: currentUrl).host?.lowercase() }.getOrNull()
                                val reqHost = request.url?.host?.lowercase()
                                val isFirstParty = mainHost != null && reqHost != null && (reqHost == mainHost || reqHost.endsWith(".$mainHost") || mainHost.endsWith(".$reqHost"))

                                // Never block styles, fonts, images, media, or game/WASM assets needed for PWA rendering
                                val path = runCatching { request.url?.path?.lowercase() }.getOrNull() ?: ""
                                val isAsset = path.endsWith(".css") || path.endsWith(".woff") || path.endsWith(".woff2") ||
                                    path.endsWith(".ttf") || path.endsWith(".otf") || path.endsWith(".png") ||
                                    path.endsWith(".jpg") || path.endsWith(".jpeg") || path.endsWith(".webp") ||
                                    path.endsWith(".svg") || path.endsWith(".ico") || path.endsWith(".gif") ||
                                    path.endsWith(".wasm") || path.endsWith(".mjs") || path.endsWith(".pck") ||
                                    path.endsWith(".data") || path.endsWith(".unityweb") || path.endsWith(".glb") ||
                                    path.endsWith(".gltf") || path.endsWith(".mp3") || path.endsWith(".ogg") ||
                                    path.endsWith(".opus") || path.endsWith(".wav") || path.endsWith(".mp4") ||
                                    path.endsWith(".webm") || path.endsWith(".ktx") || path.endsWith(".ktx2") ||
                                    path.endsWith(".basis") || path.endsWith(".dds") || path.endsWith(".hdr") ||
                                    path.endsWith(".exr") || path.endsWith(".tga") || path.endsWith(".pvr") ||
                                    path.endsWith(".astc") || path.endsWith(".bin")
                                if (isAsset) {
                                    return null
                                }

                                if (!isFirstParty && KaspaPrivacyEngine.isTrackerOrAd(reqUrl)) {
                                    return WebResourceResponse(
                                        "text/plain",
                                        "UTF-8",
                                        403,
                                        "Blocked by Shield",
                                        mapOf("Access-Control-Allow-Origin" to "*"),
                                        ByteArrayInputStream(ByteArray(0))
                                    )
                                }

                                return super.shouldInterceptRequest(view, request)
                            }

                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val url = request?.url?.toString() ?: return false
                                val hasGesture = request?.hasGesture() ?: false
                                val uri = request?.url

                                if (url.startsWith("kaspa-action://retry", ignoreCase = true)) {
                                    val paramUrl = uri?.getQueryParameter("url").orEmpty()
                                    val retryTarget = when {
                                        paramUrl.startsWith("http://", ignoreCase = true) || paramUrl.startsWith("https://", ignoreCase = true) -> paramUrl
                                        currentUrl.startsWith("http://", ignoreCase = true) || currentUrl.startsWith("https://", ignoreCase = true) -> currentUrl
                                        else -> initialUrl
                                    }
                                    isLoading = true
                                    isRefreshing = true
                                    webProgress = 0.15f
                                    view?.loadUrl(retryTarget)
                                    return true
                                }

                                if (url.startsWith("kaspa-action://home", ignoreCase = true)) {
                                    onCloseApp()
                                    return true
                                }

                                // Support internal PWA routing: same origin / domain stays within the PWA viewport
                                val currentHost = runCatching { Uri.parse(view?.url ?: currentUrl).host?.lowercase() }.getOrNull() ?: ""
                                val targetHost = uri?.host?.lowercase() ?: ""

                                val isSameOrigin = targetHost.isNotEmpty() && (targetHost == currentHost || targetHost.endsWith(".$currentHost"))
                                if (isSameOrigin && (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true))) {
                                    // Let WebView handle client-side routing & standard same-domain pages internally
                                    return false
                                }

                                return NativeIntentRoutingEngine.routeUrl(ctx, url, hasGesture) { fallback ->
                                    view?.loadUrl(fallback)
                                }
                            }

                            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                                super.onReceivedError(view, request, error)
                                Log.e("PWA", "[PWA] Web resource error: ${error?.description} for ${request?.url}")
                                if (request == null || request.isForMainFrame) {
                                    isLoading = false
                                    isRefreshing = false
                                    Log.e("PWA", "[PWA] resource error: ${error?.description}")
                                    val failingUrl = request?.url?.toString() ?: view?.url ?: currentUrl
                                    val errorHtml = KaspaWebViewConfigurator.generateErrorHtml(failingUrl, error?.description?.toString())
                                    view?.loadDataWithBaseURL("kaspa-error://offline/", errorHtml, "text/html", "UTF-8", failingUrl)
                                }
                            }

                            override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, errorResponse: WebResourceResponse?) {
                                super.onReceivedHttpError(view, request, errorResponse)
                                Log.w("PWA", "[PWA] HTTP error: ${errorResponse?.statusCode} for ${request?.url}")
                            }

                            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: android.net.http.SslError?) {
                                handler?.cancel()
                                isLoading = false
                                isRefreshing = false
                                val failingUrl = error?.url ?: currentUrl
                                val sslReason = when (error?.primaryError) {
                                    android.net.http.SslError.SSL_EXPIRED -> "The SSL certificate for this site has expired."
                                    android.net.http.SslError.SSL_IDMISMATCH -> "The SSL certificate host does not match the requested domain."
                                    android.net.http.SslError.SSL_UNTRUSTED -> "The certificate authority is untrusted or self-signed."
                                    android.net.http.SslError.SSL_NOTYETVALID -> "The SSL certificate is not yet valid."
                                    android.net.http.SslError.SSL_DATE_INVALID -> "The device clock or SSL certificate date is invalid."
                                    else -> "SSL Certificate handshake verification failed."
                                }
                                val warningPage = KaspaWebViewConfigurator.generateSslErrorHtml(failingUrl, sslReason)
                                view?.loadDataWithBaseURL(null, warningPage, "text/html", "UTF-8", null)
                            }

                            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                                val didCrash = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) detail?.didCrash() == true else true
                                Log.e("PWA", "[PWA] renderer process gone (didCrash=$didCrash)")
                                try {
                                    (view?.parent as? ViewGroup)?.removeView(view)
                                    view?.destroy()
                                } catch (_: Exception) {}
                                pwaRecreateKey++
                                return true
                            }
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                if (newProgress >= 100) {
                                    webProgress = 1.0f
                                    isLoading = false
                                    isRefreshing = false
                                } else if (isLoading) {
                                    val progressFraction = (newProgress / 100f).coerceIn(0.15f, 0.98f)
                                    if (progressFraction >= webProgress) {
                                        webProgress = progressFraction
                                    }
                                }
                            }

                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                super.onReceivedTitle(view, title)
                                title?.let { if (it.isNotBlank()) pageTitle = it }
                            }

                            override fun onShowFileChooser(
                                webView: WebView?,
                                filePathCallback: ValueCallback<Array<Uri>>?,
                                fileChooserParams: FileChooserParams?
                            ): Boolean {
                                return com.example.util.WebChromeUploadHelper.handleFileChooser(
                                    callback = filePathCallback,
                                    params = fileChooserParams,
                                    context = webView?.context ?: ctx,
                                    onStatusMessage = null
                                )
                            }

                            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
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

                            override fun onGeolocationPermissionsShowPrompt(
                                origin: String?,
                                callback: GeolocationPermissions.Callback?
                            ) {
                                // Hardware GPS Isolation: Zero device coordinates or sensor leakage to PWA apps
                                callback?.invoke(origin, false, false)
                            }

                            override fun onPermissionRequest(request: PermissionRequest?) {
                                if (request != null) {
                                    val reqOrigin = request.origin
                                    val isSecure = reqOrigin?.scheme?.equals("https", ignoreCase = true) == true
                                    val reqHost = reqOrigin?.host?.lowercase()
                                    val activeUrl = webViewRef?.url ?: currentUrl
                                    val currentOrigin = runCatching { Uri.parse(activeUrl) }.getOrNull()
                                    val currentHost = currentOrigin?.host?.lowercase()
                                    val matchesCurrentHost = reqHost != null && currentHost != null &&
                                        (reqHost == currentHost || reqHost.endsWith(".$currentHost"))

                                    if (!isSecure || !matchesCurrentHost) {
                                        request.deny()
                                        return
                                    }

                                    val isProtectedMediaOnly = request.resources.isNotEmpty() && request.resources.all {
                                        it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
                                    }
                                    if (isProtectedMediaOnly) {
                                        request.grant(request.resources)
                                        return
                                    }

                                    // Explicitly reject unknown future resources: only support audio and video
                                    val requestedKnownResources = request.resources.filter {
                                        it == PermissionRequest.RESOURCE_AUDIO_CAPTURE ||
                                        it == PermissionRequest.RESOURCE_VIDEO_CAPTURE
                                    }
                                    if (requestedKnownResources.isEmpty()) {
                                        request.deny()
                                        return
                                    }

                                    pendingPermissionRequest = request
                                    pendingPermissionOrigin = reqOrigin?.toString()
                                    val permissions = mutableListOf<String>()
                                    if (request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) {
                                        permissions.add(android.Manifest.permission.RECORD_AUDIO)
                                    }
                                    if (request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) {
                                        permissions.add(android.Manifest.permission.CAMERA)
                                    }
                                    if (permissions.isNotEmpty()) {
                                        permissionLauncher.launch(permissions.toTypedArray())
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
                                if (resultMsg == null || view == null || !isUserGesture) return false
                                var cleaned = false
                                var tempRef: WebView? = null
                                fun cleanupTemp() {
                                    if (cleaned) return
                                    cleaned = true
                                    val w = tempRef ?: return
                                    w.post {
                                        try {
                                            (w.parent as? ViewGroup)?.removeView(w)
                                            w.webViewClient = object : WebViewClient() {
                                                override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean = true
                                            }
                                            w.stopLoading()
                                            w.destroy()
                                        } catch (_: Throwable) {}
                                    }
                                }
                                val tempWebView = WebView(view.context).apply {
                                    settings.javaScriptEnabled = true
                                    settings.setSupportMultipleWindows(false)
                                    settings.allowFileAccess = false
                                    settings.allowContentAccess = false
                                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                    settings.cacheMode = WebSettings.LOAD_DEFAULT
                                    settings.domStorageEnabled = true
                                    webViewClient = object : WebViewClient() {
                                        override fun onPageStarted(wv: WebView?, url: String?, favicon: Bitmap?) {
                                            super.onPageStarted(wv, url, favicon)
                                            val target = url ?: return
                                            wv?.stopLoading()
                                            if (target.startsWith("http://", ignoreCase = true) || target.startsWith("https://", ignoreCase = true)) {
                                                view.loadUrl(target)
                                            }
                                            cleanupTemp()
                                        }

                                        override fun onRenderProcessGone(wv: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                                            cleanupTemp()
                                            return true
                                        }
                                    }
                                }
                                tempRef = tempWebView
                                val transport = resultMsg.obj as? WebView.WebViewTransport
                                if (transport != null) {
                                    transport.webView = tempWebView
                                    resultMsg.sendToTarget()
                                    view.postDelayed({ cleanupTemp() }, 15_000L)
                                    return true
                                }
                                cleanupTemp()
                                return false
                            }

                            override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                                Toast.makeText(ctx, message ?: "", Toast.LENGTH_SHORT).show()
                                result?.confirm()
                                return true
                            }

                            override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                                result?.confirm()
                                return true
                            }
                        }

                        // Download Handling
                        setDownloadListener { url, userAgent, contentDisposition, mimetype, contentLength ->
                            try {
                                val filename = URLUtil.guessFileName(url, contentDisposition, mimetype)
                                val cookies = try { CookieManager.getInstance().getCookie(url) } catch (_: Exception) { null }
                                val request = DownloadManager.Request(Uri.parse(url)).apply {
                                    setMimeType(mimetype)
                                    cookies?.let { addRequestHeader("Cookie", it) }
                                    addRequestHeader("User-Agent", userAgent)
                                    setDescription("Downloading $filename")
                                    setTitle(filename)
                                    setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                                    setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)
                                }
                                val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
                                dm?.enqueue(request)
                                Toast.makeText(ctx, "Downloading $filename", Toast.LENGTH_SHORT).show()
                            } catch (e: Exception) {
                                Toast.makeText(ctx, "Download failed: ${e.message}", Toast.LENGTH_SHORT).show()
                            }
                        }

                        // In-process state restoration check (Requirement 11)
                        var stateRestored = false
                        if (savedStateBundle != null) {
                            try {
                                val restored = restoreState(savedStateBundle)
                                if (restored != null && restored.size > 0 && !url.isNullOrBlank()) {
                                    stateRestored = true
                                    Log.d("PWA", "[PWA] WebView restored: true (url: $url)")
                                }
                            } catch (e: Exception) {
                                Log.w("PWA", "Notice restoring WebView state in PWA: ${e.message}")
                            }
                        }

                        if (!stateRestored) {
                            val urlToLoad = if (currentUrl.isNotBlank()) currentUrl else initialUrl
                            Log.d("PWA", "[PWA] loadUrl: $urlToLoad")
                            loadUrl(urlToLoad)
                        }
                    }

                    webViewRef = wv
                    onWebViewCreated(wv)
                    wv
                }
            )
            }

            val recoveryEvent = pwaPendingPasskeyRecovery
            if (recoveryEvent != null) {
                PasskeyRecoveryBar(
                    event = recoveryEvent,
                    matchingPasswordCredentials = pwaMatchingCreds,
                    onContinueInCustomTab = {
                        com.example.engine.BrowserEngineManager.openInCustomTab(context, recoveryEvent.url)
                        pwaPendingPasskeyRecovery = null
                    },
                    onOpenPasskeySetup = {
                        pwaPendingPasskeyRecovery = null
                        com.example.engine.BrowserEngineManager.openCredentialProviderSettings(context)
                    },
                    onUseSavedPassword = { cred ->
                        val pw = pwaVaultRepo.decryptPassword(cred)
                        if (pw != null) {
                            com.example.security.PasswordAutofillBridge.fillCredentials(
                                webViewRef,
                                cred.username,
                                pw,
                                expectedHost = cred.host
                            )
                            pwaScope.launch { runCatching { pwaVaultRepo.markUsed(cred.id) } }
                            pwaPendingPasskeyRecovery = null
                            Toast.makeText(context, "Filled saved password for ${cred.host}", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "Could not decrypt saved password", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onDismiss = { pwaPendingPasskeyRecovery = null },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            } else if ((pwaPendingSave != null && pwaOfferToSave) ||
                (pwaAutofillEvent != null &&
                    (pwaMatchingCreds.isNotEmpty() || pwaAutofillEvent?.isNewPasswordField == true))
            ) {
                BrowserAutofillBar(
                    pendingSave = pwaPendingSave,
                    matchingCredentials = pwaMatchingCreds,
                    showGeneratorSuggestion = pwaAutofillEvent?.isNewPasswordField == true || pwaMatchingCreds.isEmpty(),
                    isVaultUnlocked = pwaVaultUnlocked,
                    autoSignInEnabled = pwaAutoSignIn,
                    offerToSavePasswords = pwaOfferToSave,
                    breachedCredentials = pwaBreachedMap,
                    onUnlockAndFill = { cred ->
                        pwaVaultUnlocked = true
                        val pw = pwaVaultRepo.decryptPassword(cred)
                        if (pw != null) {
                            com.example.security.PasswordAutofillBridge.fillCredentials(
                                webViewRef,
                                cred.username,
                                pw,
                                expectedHost = cred.host
                            )
                            pwaScope.launch { runCatching { pwaVaultRepo.markUsed(cred.id) } }
                            pwaAutofillEvent = null
                        } else {
                            Toast.makeText(context, "Could not decrypt saved password", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onFillGeneratedPassword = { gen ->
                        com.example.security.PasswordAutofillBridge.fillGeneratedPassword(webViewRef, gen)
                        Toast.makeText(context, "Strong password filled — submit form to save", Toast.LENGTH_SHORT).show()
                    },
                    onSavePending = { pending ->
                        pwaScope.launch {
                            val savedRes = runCatching {
                                pwaVaultRepo.savePasswordCredential(
                                    url = pending.url,
                                    siteName = pending.siteName,
                                    username = pending.username,
                                    rawPassword = pending.password
                                )
                            }
                            if (savedRes.isSuccess && com.example.security.CredentialSettingsStore.passwordAlertsEnabled.value) {
                                val allCreds = runCatching { pwaVaultRepo.getAllList() }.getOrDefault(emptyList())
                                com.example.security.PasswordBreachMonitor.auditVaultCredentials(
                                    context = context,
                                    credentials = allCreds,
                                    repository = pwaVaultRepo,
                                    notifyOnNewBreach = true
                                )
                            }
                            pwaPendingSave = null
                            Toast.makeText(context, "Login encrypted & saved for ${pending.host}", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onDismissPendingSave = { pwaPendingSave = null },
                    onDismissAutofill = {
                        pwaAutofillEvent = null
                        pwaMatchingCreds = emptyList()
                    },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }

            pwaPendingPasskeyConfirm?.let { confirmReq ->
                PasskeyConfirmationDialog(
                    request = confirmReq,
                    onApprove = {
                        pwaPendingPasskeyConfirm = null
                        confirmReq.onDecision(true)
                    },
                    onDecline = {
                        pwaPendingPasskeyConfirm = null
                        confirmReq.onDecision(false)
                    }
                )
            }

            // Fullscreen Custom Video / HTML5 Game Container Overlay
            customVideoView?.let { videoView ->
                BackHandler {
                    exitFullscreenVideo(invokeCallback = true)
                }
                DisposableEffect(videoView) {
                    com.example.util.FullscreenVideoController.setImmersiveFullscreen(
                        context,
                        fullscreenLandscape = true
                    )
                    onDispose {
                        com.example.util.FullscreenVideoController.detachCustomView(videoView)
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                ) {
                    key(videoView) {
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
                                        videoView
                                    )
                                }
                            },
                            update = { container ->
                                com.example.util.FullscreenVideoController.attachCustomViewToContainer(
                                    container,
                                    videoView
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
                                .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ScreenRotation,
                                contentDescription = "Rotate Fullscreen",
                                tint = Color.White
                            )
                        }
                        IconButton(
                            onClick = { exitFullscreenVideo(invokeCallback = true) },
                            modifier = Modifier
                                .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close Fullscreen",
                                tint = Color.White
                            )
                        }
                    }
                }
            }

            // Location Access Consent Dialog
            if (pendingGeoOrigin != null) {
                AlertDialog(
                    onDismissRequest = {
                        pendingGeoCallback?.invoke(pendingGeoOrigin, false, false)
                        pendingGeoOrigin = null
                        pendingGeoCallback = null
                    },
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.LocationOn, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(22.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Location Permission Request", fontWeight = FontWeight.Bold, color = Color.White, fontSize = 16.sp)
                        }
                    },
                    text = {
                        Text(
                            text = "The standalone web application at \"$pendingGeoOrigin\" wants to access your device location.",
                            color = Color(0xFF94A3B8),
                            fontSize = 14.sp
                        )
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                pendingGeoCallback?.invoke(pendingGeoOrigin, true, false)
                                pendingGeoOrigin = null
                                pendingGeoCallback = null
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = Color(0xFF0B0F17)),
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
                            Text("Deny", color = Color(0xFF94A3B8))
                        }
                    },
                    containerColor = Color(0xFF151A26),
                    shape = RoundedCornerShape(16.dp)
                )
            }
        }
    }
}
