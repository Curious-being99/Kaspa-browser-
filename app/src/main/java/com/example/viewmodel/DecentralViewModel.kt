package com.example.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.example.data.AppDatabase
import com.example.data.AccountEntity
import com.example.data.ContentEntity
import com.example.data.PeerEntity
import com.example.data.TrafficAuditEntity
import com.example.data.HistoryEntity
import com.example.data.BookmarkEntity
import com.example.data.BrowserTabEntity
import com.example.data.BrowserSessionEntity
import com.example.data.DomainEntity
import com.example.data.NewsArticleEntity
import com.example.data.TransactionEntity
import com.example.data.KaspaNewsItem
import com.example.data.toKaspaNewsItem
import com.example.data.toEntity
import com.example.data.fetchLatestKaspaFeeds
import com.example.data.isRelevantKaspaNews
import com.example.network.kaspa.KaspaDomainRegistry
import com.example.network.kaspa.KaspaTransactionEngine
import com.example.network.kaspa.DomainAvailability
import com.example.network.KaspaPriceService
import com.example.util.BrowserStateLog
import com.example.util.BrowserTabWebViewManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

import com.example.model.KaspaWalletState
import com.example.model.KaspaTransactionItem
import com.example.model.NetworkMetrics
import com.example.model.NetworkProtocol
import com.example.model.ResolvedResource
import com.example.model.VerificationStatus
import com.example.model.AppUpdateInfo
import com.example.model.Krc20TokenBalance
import com.example.model.Krc20TokenMetadata
import com.example.model.Krc20TokenTransaction
import com.example.network.kaspa.Krc20Service
import com.example.network.kaspa.Kcc20KasivoService
import com.example.network.kaspa.Kcc20WalletToken
import com.example.network.kaspa.Kcc20TransactionHistoryItem
import com.example.network.kaspa.KbKcc20StandardAssembler
import com.example.network.kaspa.KbKcc20ScriptCodec
import com.example.network.kaspa.Kcc20NoteScanner
import java.math.BigDecimal
import com.example.model.UpdateStatus
import com.example.network.AppUpdateManager
import com.example.network.CryptoUtils
import com.example.network.DomainConstants
import com.example.network.DualStackResolver
import com.example.network.KaspaPrivacyRelayEngine
import com.example.network.SigningAuthorizationManager
import com.example.network.KaspaRelayCircuit
import com.example.network.KaspaWalletService
import com.example.network.LocalNodeManager
import com.example.network.UBlockEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class AppTab {
    BROWSER_GATEWAY,
    MESH_RADAR,
    TRAFFIC_AUDIT,
    LIBRARY,
    KASPA_WALLET,
    SI_AGENT,
    DAPPS
}

enum class SearchEngine(val baseUrl: String, val displayName: String) {
    DUCKDUCKGO("https://duckduckgo.com/?q=", "DuckDuckGo"),
    BRAVE("https://search.brave.com/search?q=", "Brave Search"),
    GOOGLE("https://www.google.com/search?q=", "Google"),
    BING("https://www.bing.com/search?q=", "Bing"),
    STARTPAGE("https://www.startpage.com/sp/search?query=", "Startpage"),
    ECOSIA("https://www.ecosia.org/search?q=", "Ecosia"),
    QWANT("https://www.qwant.com/?q=", "Qwant"),
    YAHOO("https://search.yahoo.com/search?p=", "Yahoo"),
    KAGI("https://kagi.com/search?q=", "Kagi")
}

data class ActiveDownload(
    val downloadId: Long,
    val fileName: String,
    val url: String,
    val progress: Float, // 0.0 to 1.0
    val bytesDownloaded: Long,
    val bytesTotal: Long,
    val status: String // "Pending", "Downloading", "Success", "Failed"
)

data class KaspaAddressValidationResult(
    val isValid: Boolean,
    val rawInput: String = "",
    val cleanAddress: String = "",
    val networkPrefix: String = "",
    val networkName: String = "",
    val addressType: String = "",
    val payload: String = "",
    val checksumValid: Boolean = false,
    val truncatedAddress: String = "",
    val explorerUrl: String = ""
)

typealias DappPromptState = DecentralViewModel.DappPromptState


fun extractFilenameFromDisposition(disposition: String?): String? {
    if (disposition.isNullOrBlank()) return null
    try {
        val utf8Match = Regex("filename\\*=(?:UTF-8|utf-8)''([^;\\r\\n]+)").find(disposition)
        if (utf8Match != null) {
            val encoded = utf8Match.groupValues[1].trim('"', '\'')
            return try {
                java.net.URLDecoder.decode(encoded, "UTF-8")
            } catch (_: Exception) { encoded }
        }
        val standardMatch = Regex("filename=\"?([^\";\\r\\n]+)\"?").find(disposition)
        if (standardMatch != null) {
            return standardMatch.groupValues[1].trim('"', '\'')
        }
    } catch (_: Exception) {}
    return null
}

fun resolveUniversalMimeType(fileName: String, serverContentType: String? = null): String {
    val cleanServerType = serverContentType?.split(";")?.firstOrNull()?.trim()?.lowercase()
    if (!cleanServerType.isNullOrBlank() &&
        cleanServerType != "application/octet-stream" &&
        cleanServerType != "binary/octet-stream" &&
        cleanServerType != "application/download" &&
        cleanServerType != "application/force-download" &&
        cleanServerType != "text/plain") {
        return cleanServerType
    }

    val ext = fileName.substringAfterLast('.', "").lowercase()
    if (ext.isNotEmpty()) {
        val mapMime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        if (!mapMime.isNullOrBlank()) {
            return mapMime
        }
    }

    return when (ext) {
        // Android / Package Executables
        "apk" -> "application/vnd.android.package-archive"
        "aab" -> "application/octet-stream"
        "xapk", "apks" -> "application/zip"
        
        // Documents
        "pdf" -> "application/pdf"
        "doc" -> "application/msword"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xls" -> "application/vnd.ms-excel"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "ppt" -> "application/vnd.ms-powerpoint"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        "odt" -> "application/vnd.oasis.opendocument.text"
        "ods" -> "application/vnd.oasis.opendocument.spreadsheet"
        "odp" -> "application/vnd.oasis.opendocument.presentation"
        "rtf" -> "application/rtf"
        "txt", "log", "ini", "conf" -> "text/plain"
        "csv" -> "text/csv"
        "tsv" -> "text/tab-separated-values"
        "epub" -> "application/epub+zip"
        "mobi" -> "application/x-mobipocket-ebook"

        // Audio
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "ogg", "oga" -> "audio/ogg"
        "flac" -> "audio/flac"
        "m4a", "aac" -> "audio/mp4"
        "opus" -> "audio/opus"
        "mid", "midi" -> "audio/midi"
        "wma" -> "audio/x-ms-wma"

        // Video
        "mp4", "m4v" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "avi" -> "video/x-msvideo"
        "mov" -> "video/quicktime"
        "wmv" -> "video/x-ms-wmv"
        "3gp", "3gpp" -> "video/3gpp"
        "flv" -> "video/x-flv"
        "ts" -> "video/mp2t"

        // Images
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "svg" -> "image/svg+xml"
        "avif" -> "image/avif"
        "bmp" -> "image/bmp"
        "ico" -> "image/x-icon"
        "tiff", "tif" -> "image/tiff"
        "heic" -> "image/heic"
        "heif" -> "image/heif"

        // Archives
        "zip" -> "application/zip"
        "rar" -> "application/x-rar-compressed"
        "7z" -> "application/x-7z-compressed"
        "tar" -> "application/x-tar"
        "gz", "tgz" -> "application/gzip"
        "bz2" -> "application/x-bzip2"
        "xz" -> "application/x-xz"
        "iso" -> "application/x-iso9660-image"

        // Code / Web / Data
        "json" -> "application/json"
        "xml" -> "application/xml"
        "html", "htm" -> "text/html"
        "css" -> "text/css"
        "js", "mjs" -> "text/javascript"
        "wasm" -> "application/wasm"
        "torrent" -> "application/x-bittorrent"

        else -> if (!cleanServerType.isNullOrBlank()) cleanServerType else "application/octet-stream"
    }
}

class DecentralViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {

    init {
        CryptoUtils.initAppContext(application)
    }

    class Kcc20BroadcastTimeoutException(
        val txId: String = "",
        message: String = KaspaWalletService.KCC20_BROADCAST_TIMEOUT_MESSAGE,
        cause: Throwable? = null
    ) : java.io.IOException(message, cause)

    data class Kcc20TransferUiState(
        val isSending: Boolean = false,
        val txId: String? = null,
        val error: String? = null,
        val isBroadcastTimeout: Boolean = false,
        val contractId: String = "",
        val ticker: String = "",
        val amountDisplay: String = "",
        val recipientAddress: String = "",
        val statusMessage: String = ""
    )

    sealed class DappPromptState {
        data class Connect(
            val origin: String,
            val network: String,
            val accountAddress: String,
            val accountHandle: String = "",
            val balanceKas: String = "",
            val insufficientFundsMessage: String? = null,
            val balanceUnavailable: Boolean = false,
            val kcc20Tokens: List<Kcc20WalletToken> = emptyList(),
            val onApprove: () -> Unit,
            val onReject: () -> Unit
        ) : DappPromptState()

        data class SignTransaction(
            val origin: String,
            val network: String,
            val accountAddress: String,
            val title: String,
            val action: String,
            val tick: String,
            val amount: String,
            val amountLabel: String = "Amount",
            val destination: String,
            val inputsCount: Int = 1,
            val feeKas: String = "",
            val totalAmountKas: String = "",
            val walletBalanceKas: String = "",
            val insufficientFundsMessage: String? = null,
            val balanceUnavailable: Boolean = false,
            val isBroadcast: Boolean = true,
            val reviewHashShort: String = "",
            val onApprove: () -> Unit,
            val onReject: () -> Unit
        ) : DappPromptState()

        data class SignMessage(
            val origin: String,
            val network: String,
            val accountAddress: String,
            val message: String,
            val reviewHashShort: String = "",
            val onApprove: () -> Unit,
            val onReject: () -> Unit
        ) : DappPromptState()

        data class NoWallet(
            val origin: String,
            val onOpenWallet: () -> Unit,
            val onReject: () -> Unit
        ) : DappPromptState()

        data class UnlockWallet(
            val origin: String,
            val reason: String = "Unlock wallet to complete dApp request",
            val onAuthenticatePassword: (String, (Boolean) -> Unit) -> Unit,
            val onAuthenticateBiometric: (((Boolean) -> Unit) -> Unit)? = null,
            val onUnlocked: () -> Unit,
            val onReject: () -> Unit
        ) : DappPromptState()
    }

    val webViewTabManager = BrowserTabWebViewManager()
    private val appPrefs = application.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

    init {
        com.example.util.BrowserBackgroundPlayback.onMediaStateChanged = { playing, title, url ->
            _isMediaPlaying.value = playing
            _mediaTitle.value = title
            _mediaUrl.value = url
        }
    }

    @Volatile
    private var explicitIntentUrlHandled: Boolean = false

    fun setPendingExplicitUrl(url: String) {
        explicitIntentUrlHandled = true
    }

    private val _onboardingCompleted = MutableStateFlow(
        savedStateHandle.get<Boolean>("onboarding_completed")
            ?: (appPrefs.getBoolean("has_seen_tutorial_v1", false) || appPrefs.getBoolean("onboarding_completed", false))
    )
    val onboardingCompleted: StateFlow<Boolean> = _onboardingCompleted.asStateFlow()

    fun setOnboardingCompleted(completed: Boolean) {
        _onboardingCompleted.value = completed
        savedStateHandle["onboarding_completed"] = completed
        appPrefs.edit().putBoolean("has_seen_tutorial_v1", completed).putBoolean("onboarding_completed", completed).apply()
        viewModelScope.launch(Dispatchers.IO) {
            val session = database.browserSessionDao().getSession() ?: BrowserSessionEntity()
            database.browserSessionDao().saveSession(session.copy(onboardingCompleted = completed))
            BrowserStateLog.save("Onboarding completed set to: $completed")
        }
    }

    private val database = AppDatabase.getDatabase(application)
    val passwordVaultRepository by lazy {
        com.example.security.PasswordVaultRepository(database.vaultCredentialDao())
    }
    val vaultCredentials: StateFlow<List<com.example.data.VaultCredentialEntity>> =
        passwordVaultRepository.allCredentials.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )
    val authenticatorRepository by lazy {
        com.example.security.AuthenticatorRepository(
            dao = database.authenticatorSecretDao(),
            context = application
        )
    }
    val authenticatorAccounts: StateFlow<List<com.example.security.AuthenticatorAccount>> =
        authenticatorRepository.accountsFlow.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    private val _showPasswordVaultSheet = MutableStateFlow(false)
    val showPasswordVaultSheet: StateFlow<Boolean> = _showPasswordVaultSheet.asStateFlow()

    private val _isVaultUnlocked = MutableStateFlow(false)
    val isVaultUnlocked: StateFlow<Boolean> = _isVaultUnlocked.asStateFlow()

    val offerToSavePasswords: StateFlow<Boolean> = com.example.security.CredentialSettingsStore.offerToSavePasswords
    val autoCreatePasskeyEnabled: StateFlow<Boolean> = com.example.security.CredentialSettingsStore.autoCreatePasskeyEnabled
    val allowPasskeyUpgradeEnabled: StateFlow<Boolean> = com.example.security.CredentialSettingsStore.allowPasskeyUpgradeEnabled
    val autoSignInEnabled: StateFlow<Boolean> = com.example.security.CredentialSettingsStore.autoSignInEnabled
    val passwordAlertsEnabled: StateFlow<Boolean> = com.example.security.CredentialSettingsStore.passwordAlertsEnabled
    val breachedCredentials: StateFlow<Map<String, Int>> = com.example.security.CredentialSettingsStore.breachedCredentials
    val isCheckingBreaches: StateFlow<Boolean> = com.example.security.CredentialSettingsStore.isCheckingBreaches
    val lastBreachCheckAtMs: StateFlow<Long> = com.example.security.CredentialSettingsStore.lastBreachCheckAtMs

    fun setShowPasswordVaultSheet(show: Boolean) {
        _showPasswordVaultSheet.value = show
    }

    fun unlockVault() {
        _isVaultUnlocked.value = true
        if (passwordAlertsEnabled.value) {
            checkSavedPasswordsForBreaches(notifyOnNewBreach = true, userInitiated = false)
        }
    }

    fun lockVault() {
        _isVaultUnlocked.value = false
    }

    init {
        com.example.security.CredentialSettingsStore.init(application)
        com.example.security.PasswordBreachMonitor.ensureNotificationChannel(application)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                database.newsArticleDao().purgeStaleArticles()
            } catch (_: Exception) {}
        }
    }
    private val kaspaWalletService = KaspaWalletService()
    val walletService: KaspaWalletService get() = kaspaWalletService
    private val resolver = DualStackResolver(database, kaspaWalletService)
    val nodeManager = LocalNodeManager.getInstance(application, database, viewModelScope)

    val metrics: StateFlow<NetworkMetrics> = nodeManager.metrics
    val nsdState = nodeManager.discoveryManager.nsdState
    val bluetoothMeshManager = com.example.network.BluetoothMeshManager(application, database, viewModelScope).also {
        nodeManager.attachBluetoothMeshManager(it)
    }

    val isBluetoothMeshRunning: StateFlow<Boolean> = bluetoothMeshManager.isMeshRunning
    val isBluetoothEnabled: StateFlow<Boolean> = bluetoothMeshManager.isBluetoothEnabled
    val discoveredBtPeersCount: StateFlow<Int> = bluetoothMeshManager.discoveredBtPeersCount

    fun startBluetoothMesh(): Boolean {
        return bluetoothMeshManager.startMesh()
    }

    fun stopBluetoothMesh() {
        bluetoothMeshManager.stopMesh()
    }

    fun updateBluetoothState() {
        bluetoothMeshManager.updateBluetoothState()
    }

    val pinnedContents: StateFlow<List<ContentEntity>> = database.contentDao()
        .getAllContents()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val peers: StateFlow<List<PeerEntity>> = database.peerDao()
        .getAllPeers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val trafficAudits: StateFlow<List<TrafficAuditEntity>> = database.trafficAuditDao()
        .getRecentAudits()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val history: StateFlow<List<HistoryEntity>> = database.historyDao()
        .getAllHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val bookmarks: StateFlow<List<BookmarkEntity>> = database.bookmarkDao()
        .getAllBookmarks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val browserTabs: StateFlow<List<BrowserTabEntity>> = database.browserTabDao()
        .getAllTabs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _isStandalonePwaMode = MutableStateFlow(false)
    val isStandalonePwaMode: StateFlow<Boolean> = _isStandalonePwaMode.asStateFlow()

    fun setStandalonePwaMode(enabled: Boolean) {
        _isStandalonePwaMode.value = enabled
    }

    private val _isMediaPlaying = MutableStateFlow(false)
    val isMediaPlaying: StateFlow<Boolean> = _isMediaPlaying.asStateFlow()

    private val _mediaTitle = MutableStateFlow("")
    val mediaTitle: StateFlow<String> = _mediaTitle.asStateFlow()

    private val _mediaUrl = MutableStateFlow("")
    val mediaUrl: StateFlow<String> = _mediaUrl.asStateFlow()

    fun toggleMediaPlayback() {
        com.example.util.BrowserBackgroundPlayback.control(!_isMediaPlaying.value)
    }

    val newsFeedItems: StateFlow<List<KaspaNewsItem>> = database.newsArticleDao()
        .getAllNews()
        .map { list ->
            list.map { it.toKaspaNewsItem() }
                .filter { item ->
                    if (!isRelevantKaspaNews(item)) return@filter false
                    val isUnavailable = item.title.contains("private video", ignoreCase = true) ||
                            item.title.contains("deleted video", ignoreCase = true) ||
                            item.title.contains("video unavailable", ignoreCase = true) ||
                            item.desc.contains("this video is unavailable", ignoreCase = true)

                    val isFakeOrCommunity = item.author.contains("Kaspa Community", ignoreCase = true) ||
                            item.author.contains("Kaspa Video", ignoreCase = true) ||
                            item.title.contains("Kaspa Community", ignoreCase = true) ||
                            item.desc.contains("Kaspa Community", ignoreCase = true) ||
                            item.title.contains("airdrop claim", ignoreCase = true) ||
                            item.title.contains("free kaspa", ignoreCase = true)

                    val isKaspaCurrencyYoutube = (item.category == "YouTube" || !item.videoId.isNullOrBlank() || item.url.contains("youtube.com") || item.url.contains("youtu.be")) &&
                            (item.author.contains("Kaspa Currency", ignoreCase = true) ||
                             item.author.contains("KaspaCurrency", ignoreCase = true) ||
                             item.title.contains("Kaspa Currency", ignoreCase = true) ||
                             item.title.contains("KaspaCurrency", ignoreCase = true) ||
                             item.desc.contains("Kaspa Currency", ignoreCase = true) ||
                             item.desc.contains("KaspaCurrency", ignoreCase = true))

                    val isFakeXFeed = item.category.equals("X", ignoreCase = true) ||
                            item.url.contains("x.com") ||
                            item.url.contains("twitter.com") ||
                            item.url.contains("nitter")

                    val isInvalidYoutube = item.category == "YouTube" && (item.videoId.isNullOrBlank() || item.videoId.length != 11)

                    !isUnavailable && !isFakeOrCommunity && !isFakeXFeed && !isKaspaCurrencyYoutube && !isInvalidYoutube
                }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _isNewsRefreshing = MutableStateFlow(false)
    val isNewsRefreshing = _isNewsRefreshing.asStateFlow()

    fun refreshNewsFeeds() {
        if (_isNewsRefreshing.value) return
        _isNewsRefreshing.value = true
        viewModelScope.launch {
            try {
                // Delete stale articles containing outdated author tags
                database.newsArticleDao().purgeStaleArticles()

                val fetched = fetchLatestKaspaFeeds()
                if (fetched.isNotEmpty()) {
                    val entities = fetched.map { it.toEntity() }
                    database.newsArticleDao().insertAll(entities)
                    com.example.news.KaspaNewsNotificationWorker.markItemsSeen(getApplication(), fetched)
                }
            } catch (e: Exception) {
                android.util.Log.d("DecentralViewModel", "News refresh notice: ${e.message}")
            } finally {
                _isNewsRefreshing.value = false
            }
        }
    }

    private val securityPrefs = application.getSharedPreferences("kaspa_wallet_security", android.content.Context.MODE_PRIVATE)
    private val walletPasswordOperationMutex = Mutex()
    private val walletLockGeneration = java.util.concurrent.atomic.AtomicLong(0L)

    private val themePrefs = com.example.ui.theme.PhotoThemePreferences(application)
    private val _currentPhotoTheme = MutableStateFlow(themePrefs.getSavedTheme())
    val currentPhotoTheme: StateFlow<com.example.ui.theme.PhotoTheme> = _currentPhotoTheme.asStateFlow()

    private val _isAutoRotatePhotoTheme = MutableStateFlow(themePrefs.isAutoRotateEnabled())
    val isAutoRotatePhotoTheme: StateFlow<Boolean> = _isAutoRotatePhotoTheme.asStateFlow()

    fun selectPhotoTheme(theme: com.example.ui.theme.PhotoTheme) {
        _currentPhotoTheme.value = theme
        themePrefs.saveTheme(theme)
    }

    fun toggleAutoRotatePhotoTheme(enabled: Boolean) {
        _isAutoRotatePhotoTheme.value = enabled
        themePrefs.setAutoRotateEnabled(enabled)
    }

    fun cyclePhotoTheme() {
        val next = com.example.ui.theme.PhotoTheme.nextTheme(_currentPhotoTheme.value)
        selectPhotoTheme(next)
    }

    private val _hasWalletPassword = MutableStateFlow(
        !securityPrefs.getString("wallet_pwd_hash", null).isNullOrBlank()
    )
    val hasWalletPassword = _hasWalletPassword.asStateFlow()

    private val _isWalletLocked = MutableStateFlow(_hasWalletPassword.value)
    val isWalletLocked = _isWalletLocked.asStateFlow()

    private val _biometricsEnabled = MutableStateFlow(securityPrefs.getBoolean("biometrics_enabled", true))
    val biometricsEnabled = _biometricsEnabled.asStateFlow()

    companion object {
        const val WALLET_PASSWORD_KDF = "pbkdf2_hmac_sha256"
        const val WALLET_PASSWORD_ITERATIONS = 600_000
        const val WALLET_PASSWORD_SALT_BYTES = 16
        const val WALLET_PASSWORD_KEY_BYTES = 32
        const val LEGACY_WALLET_PASSWORD_SALT = "_kaspa_salt_v1"
        const val KCC20_BROADCAST_TIMEOUT_MESSAGE =
            KaspaWalletService.KCC20_BROADCAST_TIMEOUT_MESSAGE

        fun isKcc20BroadcastTimeout(throwable: Throwable?): Boolean {
            var cur = throwable
            var depth = 0
            while (cur != null && depth < 12) {
                if (cur is Kcc20BroadcastTimeoutException) return true
                cur = cur.cause
                depth++
            }
            return KaspaWalletService.isTimeoutThrowable(throwable)
        }

        internal fun resolveKcc20BroadcastFailure(
            receipt: KaspaWalletService.DappBroadcastReceipt?,
            txId: String,
            cause: Throwable? = null
        ): Result<String> {
            if (receipt == null) {
                return if (cause == null || isKcc20BroadcastTimeout(cause)) {
                    Result.failure(Kcc20BroadcastTimeoutException(txId = txId, cause = cause))
                } else {
                    Result.failure(
                        IllegalStateException(
                            "KCC-20 transfer failed safely: ${cause.message ?: cause.javaClass.simpleName}",
                            cause
                        )
                    )
                }
            }
            if (receipt.accepted) {
                return Result.success(receipt.transactionId.ifBlank { txId })
            }
            if (receipt.isTimeout || KaspaWalletService.isTimeoutMessage(receipt.error)) {
                return Result.failure(
                    Kcc20BroadcastTimeoutException(txId = receipt.transactionId.ifBlank { txId })
                )
            }
            return Result.failure(
                java.io.IOException(receipt.error.ifBlank { "Broadcast rejected by Kaspa node mempool" })
            )
        }

        internal fun toKcc20TransferErrorUiState(
            err: Throwable,
            contractId: String,
            ticker: String,
            amountDisplay: String,
            recipientAddress: String
        ): Kcc20TransferUiState {
            val timedOut = isKcc20BroadcastTimeout(err)
            val displayMsg = if (timedOut) {
                KCC20_BROADCAST_TIMEOUT_MESSAGE
            } else {
                err.message ?: "KCC-20 transfer failed"
            }
            return Kcc20TransferUiState(
                isSending = false,
                txId = null,
                error = displayMsg,
                isBroadcastTimeout = timedOut,
                contractId = contractId,
                ticker = ticker,
                amountDisplay = amountDisplay,
                recipientAddress = recipientAddress,
                statusMessage = if (timedOut) KCC20_BROADCAST_TIMEOUT_MESSAGE else ""
            )
        }
        /**
         * Regular expression matching standard Kaspa network address format:
         * (kaspa|kaspatest|kaspadev|kaspasim):<61-63 chars in CashAddr charset>
         * Also tolerates optional browser scheme prefix "kaspa://".
         */
        val KASPA_ADDRESS_REGEX = Regex(
            "^(?:kaspa://)?(kaspa|kaspatest|kaspadev|kaspasim):([qpzry9x8gf2tvdw0s3jn54khce6mua7l]{61,63})$",
            RegexOption.IGNORE_CASE
        )

        /**
         * Matches standalone CashAddr base-32 payload without network prefix.
         */
        val KASPA_PAYLOAD_ONLY_REGEX = Regex(
            "^[qpzry9x8gf2tvdw0s3jn54khce6mua7l]{61,63}$",
            RegexOption.IGNORE_CASE
        )

        /**
         * Resolves KCC-20 display metadata from the bundled covenant-ID token list when verified,
         * ignoring any indexer overrides on listed tokens. For unlisted (unverified) tokens, preserves
         * indexer name/ticker/decimals (defaulting to 0 decimals and "Unknown token <first8>" when absent)
         * while enforcing `imageUrl = null` so unverified tokens never render logos.
         */
        internal fun mergeKcc20TokenMetadata(
            scanned: Kcc20WalletToken,
            enriched: Kcc20WalletToken?,
            tokenListOverride: Map<String, com.example.network.kaspa.Kcc20TokenListEntry>? = null
        ): Kcc20WalletToken {
            val cleanId = scanned.contractId.trim().lowercase().removePrefix("0x")
                .ifBlank { enriched?.contractId?.trim()?.lowercase()?.removePrefix("0x").orEmpty() }
            val listEntry = com.example.network.kaspa.Kcc20TokenListRepository.findByCovenantId(
                covenantId = cleanId,
                tokenListOverride = tokenListOverride
            )
            val isKnown = listEntry != null
            val scanName = scanned.name.trim().takeIf {
                it.isNotBlank() &&
                    !it.startsWith("Unknown token", ignoreCase = true) &&
                    !it.startsWith("KCC-20 ", ignoreCase = true)
            }
            val enrichName = enriched?.name?.trim()?.takeIf {
                it.isNotBlank() &&
                    !it.startsWith("Unknown token", ignoreCase = true) &&
                    !it.startsWith("KCC-20 ", ignoreCase = true)
            }
            val scanTicker = scanned.ticker.trim().takeIf {
                it.isNotBlank() && it != cleanId.take(6)
            }
            val enrichTicker = enriched?.ticker?.trim()?.takeIf { it.isNotBlank() }

            val resolvedName = listEntry?.name
                ?: scanName
                ?: enrichName
                ?: scanTicker
                ?: enrichTicker
                ?: "Unknown token ${cleanId.take(8)}"
            val resolvedTicker = listEntry?.ticker
                ?: scanTicker
                ?: enrichTicker
                ?: ""
            val resolvedDecimals = listEntry?.decimals
                ?: enriched?.decimals?.takeIf { it > 0 }
                ?: scanned.decimals.takeIf { it >= 0 }
                ?: enriched?.decimals?.takeIf { it >= 0 }
                ?: 0

            return (enriched ?: scanned).copy(
                contractId = cleanId,
                balanceRaw = scanned.balanceRaw,
                ticker = resolvedTicker,
                name = resolvedName,
                decimals = resolvedDecimals.coerceIn(0, 18),
                imageUrl = if (isKnown) (listEntry?.imageUrl ?: scanned.imageUrl ?: enriched?.imageUrl) else null,
                marketPriceSource = listEntry?.launchpad ?: (enriched ?: scanned).marketPriceSource,
                outpoints = scanned.outpoints.ifEmpty { enriched?.outpoints.orEmpty() },
                coins = scanned.coins.ifEmpty { enriched?.coins.orEmpty() },
                isKnownToken = isKnown
            )
        }

        fun isValidKaspaAddress(input: String): Boolean = validateKaspaAddress(input).isValid

        fun validateKaspaAddress(input: String): KaspaAddressValidationResult {
            val trimmed = input.trim()
            if (trimmed.isBlank()) {
                return KaspaAddressValidationResult(isValid = false, rawInput = input)
            }

            // Clean trailing slashes or URL query artifacts
            val sanitized = trimmed.removeSuffix("/").trim()

            // 1. Direct match with standard prefix (e.g., kaspa:q..., kaspatest:q...)
            val match = KASPA_ADDRESS_REGEX.matchEntire(sanitized)
            if (match != null) {
                val prefix = match.groupValues[1].lowercase()
                val payload = match.groupValues[2].lowercase()
                return buildValidationResult(input, "$prefix:$payload", prefix, payload)
            }

            // 2. Strip protocol prefix if entered as browser URL like kaspa://
            val stripped = if (sanitized.startsWith("kaspa://", ignoreCase = true)) {
                sanitized.substring(8).trim()
            } else {
                sanitized
            }

            val matchStripped = KASPA_ADDRESS_REGEX.matchEntire(stripped)
            if (matchStripped != null) {
                val prefix = matchStripped.groupValues[1].lowercase()
                val payload = matchStripped.groupValues[2].lowercase()
                return buildValidationResult(input, "$prefix:$payload", prefix, payload)
            }

            // 3. Fallback for prefix-less 61 or 63 character CashAddr payload
            if (KASPA_PAYLOAD_ONLY_REGEX.matches(stripped)) {
                val payload = stripped.lowercase()
                val testnetRes = buildValidationResult(input, "kaspatest:$payload", "kaspatest", payload)
                if (testnetRes.checksumValid) return testnetRes
                val mainnetRes = buildValidationResult(input, "kaspa:$payload", "kaspa", payload)
                if (mainnetRes.checksumValid || payload.startsWith("q") || payload.startsWith("p") || payload.startsWith("s")) {
                    return mainnetRes
                }
            }

            return KaspaAddressValidationResult(isValid = false, rawInput = input)
        }

        private fun buildValidationResult(
            rawInput: String,
            cleanAddress: String,
            prefix: String,
            payload: String
        ): KaspaAddressValidationResult {
            val networkName = when (prefix) {
                "kaspa" -> "Kaspa Mainnet"
                "kaspatest" -> "Kaspa Testnet"
                "kaspadev" -> "Kaspa Devnet"
                "kaspasim" -> "Kaspa Simnet"
                else -> "Kaspa Network"
            }

            val addressType = when {
                payload.startsWith("q") -> "P2PK Schnorr"
                payload.startsWith("p") -> "P2SH Script"
                payload.startsWith("s") -> "P2PK ECDSA"
                else -> "CashAddr"
            }

            // Validate polymod checksum
            var checksumPassed = false
            try {
                val charset = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
                val data5Bit = ByteArray(payload.length)
                var allValid = true
                for (i in payload.indices) {
                    val idx = charset.indexOf(payload[i])
                    if (idx < 0) {
                        allValid = false
                        break
                    }
                    data5Bit[i] = idx.toByte()
                }
                if (allValid) {
                    checksumPassed = CryptoUtils.kaspaPolymod(prefix, data5Bit) == 0L
                }
            } catch (_: Exception) {
                checksumPassed = false
            }

            val truncated = if (cleanAddress.length > 22) {
                "${cleanAddress.take(12)}...${cleanAddress.takeLast(6)}"
            } else {
                cleanAddress
            }

            val explorerUrl = when (prefix) {
                "kaspatest" -> "https://tn10.kaspa.stream/addresses/$cleanAddress"
                "kaspadev" -> "https://explorer-devnet.kaspa.org/addresses/$cleanAddress"
                else -> "https://kaspa.stream/addresses/$cleanAddress"
            }

            return KaspaAddressValidationResult(
                isValid = true,
                rawInput = rawInput,
                cleanAddress = cleanAddress,
                networkPrefix = prefix,
                networkName = networkName,
                addressType = addressType,
                payload = payload,
                checksumValid = checksumPassed,
                truncatedAddress = truncated,
                explorerUrl = explorerUrl
            )
        }
    }

    private fun deriveWalletPasswordHash(password: String, salt: ByteArray, iterations: Int): ByteArray? {
        var spec: javax.crypto.spec.PBEKeySpec? = null
        return try {
            spec = javax.crypto.spec.PBEKeySpec(
                password.toCharArray(),
                salt,
                iterations,
                WALLET_PASSWORD_KEY_BYTES * 8
            )
            // Use the bundled Bouncy Castle provider so API 24–25 do not
            // depend on Android's API-26+ PBKDF2WithHmacSHA256 provider.
            javax.crypto.SecretKeyFactory.getInstance(
                "PBKDF2WITHHMACSHA256",
                org.bouncycastle.jce.provider.BouncyCastleProvider()
            ).generateSecret(spec).encoded
        } catch (_: java.security.GeneralSecurityException) {
            null
        } finally {
            spec?.clearPassword()
        }
    }

    private fun saveDerivedWalletPassword(password: String, enableBiometrics: Boolean): Boolean {
        val salt = ByteArray(WALLET_PASSWORD_SALT_BYTES)
        var derivedHash: ByteArray? = null
        return try {
            java.security.SecureRandom().nextBytes(salt)
            derivedHash = deriveWalletPasswordHash(password, salt, WALLET_PASSWORD_ITERATIONS)
                ?: return false
            securityPrefs.edit()
                .putString("wallet_pwd_hash", android.util.Base64.encodeToString(derivedHash, android.util.Base64.NO_WRAP))
                .putString("wallet_pwd_salt", android.util.Base64.encodeToString(salt, android.util.Base64.NO_WRAP))
                .putString("wallet_pwd_kdf", WALLET_PASSWORD_KDF)
                .putInt("wallet_pwd_iterations", WALLET_PASSWORD_ITERATIONS)
                .putBoolean("biometrics_enabled", enableBiometrics)
                .apply()
            true
        } catch (_: Exception) {
            false
        } finally {
            salt.fill(0)
            derivedHash?.fill(0)
        }
    }

    fun setWalletPassword(
        password: String,
        enableBiometrics: Boolean = true,
        onResult: (Boolean) -> Unit
    ) {
        if (password.isBlank()) {
            onResult(false)
            return
        }
        viewModelScope.launch {
            val saved = walletPasswordOperationMutex.withLock {
                withContext(Dispatchers.Default) {
                    saveDerivedWalletPassword(password, enableBiometrics)
                }
            }
            if (saved) {
                _hasWalletPassword.value = true
                _biometricsEnabled.value = enableBiometrics
                _isWalletLocked.value = false
            }
            onResult(saved)
        }
    }

    fun unlockWalletWithPassword(password: String, onResult: (Boolean) -> Unit) {
        if (password.isBlank()) {
            onResult(false)
            return
        }
        // Capture the current lock generation before starting expensive KDF work.
        // If the app backgrounds while verification runs, lockWallet() increments
        // this value and the delayed result must not unlock the wallet afterward.
        val requestLockGeneration = walletLockGeneration.get()
        viewModelScope.launch {
            val matches = walletPasswordOperationMutex.withLock {
                withContext(Dispatchers.Default) {
                    verifyWalletPassword(password)
                }
            }
            val requestStillCurrent = requestLockGeneration == walletLockGeneration.get()
            if (matches && requestStillCurrent) {
                _isWalletLocked.value = false
            }
            onResult(matches && requestStillCurrent)
        }
    }

    private fun verifyWalletPassword(password: String): Boolean {
        val storedHash = securityPrefs.getString("wallet_pwd_hash", null)
            ?.takeIf { it.isNotBlank() }
            ?: return false

        val kdf = securityPrefs.getString("wallet_pwd_kdf", null)
        val matches = if (kdf == WALLET_PASSWORD_KDF) {
            val saltEncoded = securityPrefs.getString("wallet_pwd_salt", null) ?: return false
            val iterations = securityPrefs.getInt("wallet_pwd_iterations", -1)
            if (iterations != WALLET_PASSWORD_ITERATIONS) return false

            val expectedHash = try {
                android.util.Base64.decode(storedHash, android.util.Base64.NO_WRAP)
            } catch (_: IllegalArgumentException) {
                return false
            }
            val salt = try {
                android.util.Base64.decode(saltEncoded, android.util.Base64.NO_WRAP)
            } catch (_: IllegalArgumentException) {
                expectedHash.fill(0)
                return false
            }
            var derivedHash: ByteArray? = null
            try {
                if (salt.size != WALLET_PASSWORD_SALT_BYTES || expectedHash.size != WALLET_PASSWORD_KEY_BYTES) {
                    return false
                }
                derivedHash = deriveWalletPasswordHash(password, salt, iterations) ?: return false
                java.security.MessageDigest.isEqual(derivedHash, expectedHash)
            } finally {
                expectedHash.fill(0)
                salt.fill(0)
                derivedHash?.fill(0)
            }
        } else if (kdf.isNullOrBlank()) {
            val legacyHash = CryptoUtils.sha256(password + LEGACY_WALLET_PASSWORD_SALT)
            val legacyMatches = java.security.MessageDigest.isEqual(
                legacyHash.toByteArray(Charsets.UTF_8),
                storedHash.toByteArray(Charsets.UTF_8)
            )
            if (legacyMatches) {
                saveDerivedWalletPassword(password, securityPrefs.getBoolean("biometrics_enabled", true))
            }
            legacyMatches
        } else {
            false
        }
        return matches
    }

    fun unlockWalletWithBiometric() {
        _isWalletLocked.value = false
    }

    private var activeUiContextRef: java.lang.ref.WeakReference<Context> =
        java.lang.ref.WeakReference(null)

    fun registerUiContext(context: Context) {
        activeUiContextRef = java.lang.ref.WeakReference(context)
    }

    private fun resolveUiContext(explicit: Context?): Context =
        explicit ?: activeUiContextRef.get() ?: getApplication()

    fun verifyFreshSigningPassword(password: String, onResult: (Boolean) -> Unit) {
        if (password.isBlank()) {
            onResult(false)
            return
        }
        viewModelScope.launch {
            val matches = walletPasswordOperationMutex.withLock {
                withContext(Dispatchers.Default) {
                    verifyWalletPassword(password)
                }
            }
            onResult(matches)
        }
    }

    suspend fun authorizeSigningOperation(
        uiContext: Context? = null,
        title: String,
        subtitle: String,
        opType: Int,
        walletIdentity: String,
        networkId: String,
        reviewHash: ByteArray,
        origin: String = "Kazium Native Wallet"
    ): SigningAuthorizationManager.AuthorizationTicket {
        val deferred = kotlinx.coroutines.CompletableDeferred<SigningAuthorizationManager.AuthorizationTicket>()
        val resolvedContext = resolveUiContext(uiContext)
        SigningAuthorizationManager.authenticateAndIssueTicket(
            context = resolvedContext,
            title = title,
            subtitle = subtitle,
            opType = opType,
            walletIdentity = walletIdentity,
            networkId = networkId,
            reviewHash = reviewHash,
            hasWalletPassword = _hasWalletPassword.value,
            biometricsEnabled = _biometricsEnabled.value,
            onRequirePasswordAuth = { onVerified ->
                dappPromptState.value = DappPromptState.UnlockWallet(
                    origin = origin,
                    reason = subtitle.ifBlank { title },
                    onAuthenticatePassword = { pwd, cb ->
                        verifyFreshSigningPassword(pwd) { ok -> cb(ok) }
                    },
                    onUnlocked = {
                        dappPromptState.value = null
                        onVerified(true)
                    },
                    onReject = {
                        dappPromptState.value = null
                        onVerified(false)
                    }
                )
            },
            onAuthorized = { ticket ->
                if (!deferred.complete(ticket)) {
                    ticket.revokeAndWipe()
                }
            },
            onRejected = { msg ->
                deferred.completeExceptionally(SecurityException(msg))
            }
        )
        return try {
            deferred.await()
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            if (deferred.isCompleted) {
                runCatching { deferred.getCompleted().revokeAndWipe() }
            }
            throw cancel
        }
    }

    fun lockWallet() {
        // Invalidate password checks already in flight before changing lock state.
        walletLockGeneration.incrementAndGet()
        lockVault()
        // Do not lock an account that has no configured wallet password:
        // the lock screen cannot authenticate it or enroll a password safely.
        // Once a password is configured, normal auto-lock behavior applies.
        if (_hasWalletPassword.value) {
            _isWalletLocked.value = true
        }
    }

    private val initialTabId = savedStateHandle.get<String>("active_tab_id")
        ?: appPrefs.getString("last_active_tab_id", null)
    private val initialTabUrl = savedStateHandle.get<String>("active_tab_url")
        ?: appPrefs.getString("last_active_tab_url", "") ?: ""
    private val initialTabTitle = savedStateHandle.get<String>("active_tab_title")
        ?: appPrefs.getString("last_active_tab_title", "") ?: ""

    private val _activeTabId = MutableStateFlow<String?>(initialTabId)
    val activeTabId: StateFlow<String?> = _activeTabId.asStateFlow()

    private val closedTabIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var debounceSaveJob: Job? = null

    fun scheduleSaveDebounced(reason: String, delayMs: Long = 300L) {
        debounceSaveJob?.cancel()
        debounceSaveJob = viewModelScope.launch(Dispatchers.IO) {
            delay(delayMs)
            persistBrowserState(reason)
        }
    }

    suspend fun persistBrowserState(reason: String) {
        try {
            val currentActiveId = _activeTabId.value
            val isCompleted = _onboardingCompleted.value

            val session = BrowserSessionEntity(
                id = "singleton",
                activeTabId = currentActiveId,
                onboardingCompleted = isCompleted,
                lastSavedTimestamp = System.currentTimeMillis()
            )
            database.browserSessionDao().saveSession(session)

            val tabs = database.browserTabDao().getAllTabsList()
                .filter { !closedTabIds.contains(it.id) }
            val updatedTabs = tabs.map { tab ->
                val scroll = webViewTabManager.getTabScroll(tab.id)
                val bundle = webViewTabManager.saveTabBundle(tab.id)
                val bundleBytes = BrowserTabWebViewManager.bundleToByteArray(bundle) ?: tab.webViewState
                val history = webViewTabManager.extractHistoryJson(tab.id)
                val historyToSave = if (history != "[]") history else tab.historyJson
                tab.copy(
                    scrollX = scroll?.first ?: tab.scrollX,
                    scrollY = scroll?.second ?: tab.scrollY,
                    historyJson = historyToSave,
                    webViewState = bundleBytes
                )
            }
            database.browserTabDao().insertAll(updatedTabs)
            val currentTab = updatedTabs.find { it.id == currentActiveId }
            if (currentTab != null) {
                appPrefs.edit()
                    .putString("last_active_tab_id", currentTab.id)
                    .putString("last_active_tab_url", currentTab.url)
                    .putString("last_active_tab_title", currentTab.title)
                    .apply()
                savedStateHandle["active_tab_id"] = currentTab.id
                savedStateHandle["active_tab_url"] = currentTab.url
                savedStateHandle["active_tab_title"] = currentTab.title
            }
            BrowserStateLog.save("Persisted browser state for ${updatedTabs.size} tabs ($reason)")
        } catch (e: Exception) {
            android.util.Log.w("DecentralViewModel", "Error persisting browser state: ${e.message}")
        }
    }

    fun saveAllTabsState(reason: String) {
        viewModelScope.launch(Dispatchers.IO) {
            persistBrowserState(reason)
        }
    }

    fun saveActiveTabState(reason: String) {
        val activeId = _activeTabId.value ?: return
        if (closedTabIds.contains(activeId)) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (closedTabIds.contains(activeId)) return@launch
                val tab = database.browserTabDao().getTabById(activeId) ?: return@launch
                val scroll = webViewTabManager.getTabScroll(activeId)
                val bundle = webViewTabManager.saveTabBundle(activeId)
                val bundleBytes = BrowserTabWebViewManager.bundleToByteArray(bundle) ?: tab.webViewState
                val history = webViewTabManager.extractHistoryJson(activeId)
                val historyToSave = if (history != "[]") history else tab.historyJson
                val updated = tab.copy(
                    scrollX = scroll?.first ?: tab.scrollX,
                    scrollY = scroll?.second ?: tab.scrollY,
                    historyJson = historyToSave,
                    webViewState = bundleBytes,
                    lastAccessed = System.currentTimeMillis()
                )
                database.browserTabDao().insert(updated)
                BrowserStateLog.save("Active tab $activeId saved ($reason)")
            } catch (e: Exception) {
                android.util.Log.w("DecentralViewModel", "Error saving active tab: ${e.message}")
            }
        }
    }

    fun trimMemoryUnderPressure(level: Int) {
        val appContext = getApplication<android.app.Application>()
        com.example.engine.BrowserEngineManager.trimMemory(level, appContext)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            val activeId = _activeTabId.value
            viewModelScope.launch {
                try {
                    val hibernatedRecords = mutableListOf<Triple<String, ByteArray?, Pair<Int, Int>?>>()
                    val hibernatedHistories = mutableMapOf<String, String>()
                    webViewTabManager.hibernateColdTabsIfNeeded(
                        activeTabId = activeId,
                        maxLiveWebViews = if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) 1 else 2
                    ) { coldId, bundle, scroll, historyJson ->
                        val bytes = BrowserTabWebViewManager.bundleToByteArray(bundle)
                        hibernatedRecords.add(Triple(coldId, bytes, scroll))
                        if (historyJson != "[]") {
                            hibernatedHistories[coldId] = historyJson
                        }
                    }
                    if (hibernatedRecords.isNotEmpty()) {
                        withContext(Dispatchers.IO) {
                            hibernatedRecords.forEach { (coldId, bytes, scroll) ->
                                val coldTab = database.browserTabDao().getTabById(coldId) ?: return@forEach
                                database.browserTabDao().insert(
                                    coldTab.copy(
                                        webViewState = bytes ?: coldTab.webViewState,
                                        scrollX = scroll?.first ?: coldTab.scrollX,
                                        scrollY = scroll?.second ?: coldTab.scrollY,
                                        historyJson = hibernatedHistories[coldId] ?: coldTab.historyJson
                                    )
                                )
                            }
                        }
                    }
                } catch (t: Throwable) {
                    android.util.Log.w("DecentralViewModel", "trimMemoryUnderPressure notice: ${t.message}")
                }
            }
        }
    }

    fun setActiveTab(id: String?) {
        if (id == null || id == _activeTabId.value) return
        val prevId = _activeTabId.value
        if (prevId != null && !_backgroundPlaybackEnabled.value) webViewTabManager.pauseTab(prevId)
        webViewTabManager.resumeTab(id)
        BrowserStateLog.tabSwitch("Switching active tab from $prevId to $id")

        // Synchronize resource/URL state BEFORE emitting _activeTabId so Compose never renders
        // the incoming tab's WebView against the outgoing tab's currentResource.
        val cachedTab = browserTabs.value.find { it.id == id }
        if (cachedTab != null) {
            if (cachedTab.url.isBlank()) {
                _navigationSessionId.value = _navigationSessionId.value + 1
                _urlInput.value = ""
                _currentResource.value = null
                _isLoading.value = false
            } else {
                _urlInput.value = cachedTab.url
                val isHttp = cachedTab.url.startsWith("http://", ignoreCase = true) || cachedTab.url.startsWith("https://", ignoreCase = true)
                if (isHttp) {
                    val host = try { java.net.URI(cachedTab.url).host ?: cachedTab.url } catch (_: Exception) { cachedTab.url }
                    _currentResource.value = ResolvedResource(
                        url = cachedTab.url,
                        resolvedProtocol = NetworkProtocol.CENTRALIZED_HTTP,
                        cid = com.example.network.CryptoUtils.generateCid(cachedTab.url),
                        title = if (cachedTab.title.isNotBlank()) cachedTab.title else host,
                        content = "",
                        contentType = "text/html",
                        sizeBytes = 0L,
                        latencyMs = 15L,
                        centralizedUrl = cachedTab.url,
                        centralizedLatencyMs = 15L,
                        centralizedIp = "Direct High-Speed Stack",
                        verificationStatus = VerificationStatus.UNVERIFIED,
                        cryptographicHash = com.example.network.CryptoUtils.sha256(cachedTab.url),
                        routedVia = "Direct High-Speed Web Stack: $host"
                    )
                    _isLoading.value = false
                } else {
                    resolveUrl(cachedTab.url)
                }
            }
        }
        _activeTabId.value = id
        savedStateHandle["active_tab_id"] = id

        viewModelScope.launch {
            val tab = database.browserTabDao().getTabById(id) ?: cachedTab
            if (tab != null) {
                appPrefs.edit()
                    .putString("last_active_tab_id", id)
                    .putString("last_active_tab_url", tab.url)
                    .putString("last_active_tab_title", tab.title)
                    .apply()
                savedStateHandle["active_tab_id"] = id
                savedStateHandle["active_tab_url"] = tab.url
                savedStateHandle["active_tab_title"] = tab.title
                database.browserTabDao().insert(tab.copy(lastAccessed = System.currentTimeMillis()))
                val hibernatedRecords = mutableListOf<Triple<String, ByteArray?, Pair<Int, Int>?>>()
                val hibernatedHistories = mutableMapOf<String, String>()
                webViewTabManager.hibernateColdTabsIfNeeded(activeTabId = id, maxLiveWebViews = 6) { coldId, bundle, scroll, historyJson ->
                    val bytes = BrowserTabWebViewManager.bundleToByteArray(bundle)
                    hibernatedRecords.add(Triple(coldId, bytes, scroll))
                    if (historyJson != "[]") {
                        hibernatedHistories[coldId] = historyJson
                    }
                }
                if (hibernatedRecords.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        hibernatedRecords.forEach { (coldId, bytes, scroll) ->
                            val coldTab = database.browserTabDao().getTabById(coldId) ?: return@forEach
                            database.browserTabDao().insert(
                                coldTab.copy(
                                    webViewState = bytes ?: coldTab.webViewState,
                                    scrollX = scroll?.first ?: coldTab.scrollX,
                                    scrollY = scroll?.second ?: coldTab.scrollY,
                                    historyJson = hibernatedHistories[coldId] ?: coldTab.historyJson
                                )
                            )
                        }
                    }
                }
                if (cachedTab == null) {
                    if (tab.url.isBlank()) {
                        resetToHome()
                    } else {
                        _urlInput.value = tab.url
                        val isHttp = tab.url.startsWith("http://", ignoreCase = true) || tab.url.startsWith("https://", ignoreCase = true)
                        if (isHttp) {
                            val host = try { java.net.URI(tab.url).host ?: tab.url } catch (_: Exception) { tab.url }
                            _currentResource.value = ResolvedResource(
                                url = tab.url,
                                resolvedProtocol = NetworkProtocol.CENTRALIZED_HTTP,
                                cid = com.example.network.CryptoUtils.generateCid(tab.url),
                                title = if (tab.title.isNotBlank()) tab.title else host,
                                content = "",
                                contentType = "text/html",
                                sizeBytes = 0L,
                                latencyMs = 15L,
                                centralizedUrl = tab.url,
                                centralizedLatencyMs = 15L,
                                centralizedIp = "Direct High-Speed Stack",
                                verificationStatus = VerificationStatus.UNVERIFIED,
                                cryptographicHash = com.example.network.CryptoUtils.sha256(tab.url),
                                routedVia = "Direct High-Speed Web Stack: $host"
                            )
                            _isLoading.value = false
                        } else {
                            resolveUrl(tab.url)
                        }
                    }
                }
            }
            scheduleSaveDebounced("active tab changed to $id")
        }
    }

    private fun updateTabAccessTime(id: String) {
        viewModelScope.launch {
            val tab = database.browserTabDao().getTabById(id)
            if (tab != null) {
                database.browserTabDao().insert(tab.copy(lastAccessed = System.currentTimeMillis()))
            }
        }
    }

    fun updateTabScroll(id: String, scrollX: Int, scrollY: Int) {
        webViewTabManager.saveTabScroll(id, scrollX, scrollY)
        scheduleSaveDebounced("scroll changed for tab $id: ($scrollX, $scrollY)")
    }

    fun createNewTab(url: String = "", title: String = if (url.isBlank()) "Home" else "New Tab", isExternal: Boolean = false) {
        android.util.Log.d("BrowserGateway", "createNewTab: start - url='$url', title='$title', isExternal=$isExternal")
        viewModelScope.launch {
            try {
                val tabs = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    database.browserTabDao().getAllTabsList()
                }
                val maxOrder = tabs.maxOfOrNull { it.tabOrder } ?: 0
                val newId = java.util.UUID.randomUUID().toString()
                val newTab = BrowserTabEntity(
                    id = newId,
                    url = url,
                    title = title,
                    tabOrder = maxOrder + 1,
                    lastAccessed = System.currentTimeMillis(),
                    isExternal = isExternal
                )
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    database.browserTabDao().insert(newTab)
                }
                val prevId = _activeTabId.value
                if (prevId != null && !_backgroundPlaybackEnabled.value) {
                    webViewTabManager.pauseTab(prevId)
                }
                // Update resource/URL BEFORE switching _activeTabId so the new tab never mounts
                _activeTabId.value = newId
                savedStateHandle["active_tab_id"] = newId
                if (url.isBlank()) {
                    _navigationSessionId.value = _navigationSessionId.value + 1
                    _urlInput.value = ""
                    _currentResource.value = null
                    _statusMessage.value = null
                    _isLoading.value = false
                    appPrefs.edit()
                        .putString("last_active_tab_url", "")
                        .putString("last_active_tab_title", "Home")
                        .apply()
                    savedStateHandle["active_tab_url"] = ""
                    savedStateHandle["active_tab_title"] = "Home"
                } else {
                    resolveUrl(url)
                }
                BrowserStateLog.save("Created new tab $newId ($title)")
                scheduleSaveDebounced("new tab created: $newId")
                android.util.Log.d("BrowserGateway", "createNewTab: finish - created newId=$newId, totalTabs=${tabs.size + 1}")
            } catch (e: Throwable) {
                android.util.Log.e("BrowserGateway", "createNewTab: error creating tab", e)
            }
        }
    }

    fun openBackgroundTab(url: String, title: String = "New Tab") {
        viewModelScope.launch {
            val tabs = database.browserTabDao().getAllTabsList()
            val maxOrder = tabs.maxOfOrNull { it.tabOrder } ?: 0
            val newId = java.util.UUID.randomUUID().toString()
            val newTab = BrowserTabEntity(
                id = newId,
                url = url,
                title = title,
                tabOrder = maxOrder + 1,
                lastAccessed = System.currentTimeMillis()
            )
            database.browserTabDao().insert(newTab)
            BrowserStateLog.save("Background tab created $newId")
            _statusMessage.value = "Tab opened in background"
            scheduleSaveDebounced("background tab created: $newId")
        }
    }

    fun closeTab(id: String) {
        closedTabIds.add(id)
        debounceSaveJob?.cancel()
        viewModelScope.launch {
            webViewTabManager.destroyTab(id, "tab closed by user")
            val tabs = database.browserTabDao().getAllTabsList()
            val target = tabs.find { it.id == id }
            if (target != null) {
                database.browserTabDao().delete(target)
            }
            val remaining = tabs.filter { it.id != id && !closedTabIds.contains(it.id) }
            BrowserStateLog.save("Tab $id closed, ${remaining.size} remaining")

            if (_activeTabId.value == id) {
                if (remaining.isNotEmpty()) {
                    val nextTab = remaining.maxByOrNull { it.lastAccessed } ?: remaining.first()
                    if (nextTab.url.isBlank()) {
                        _navigationSessionId.value = _navigationSessionId.value + 1
                        _urlInput.value = ""
                        _currentResource.value = null
                        _statusMessage.value = null
                        _isLoading.value = false
                    } else {
                        _urlInput.value = nextTab.url
                        val isHttp = nextTab.url.startsWith("http://", ignoreCase = true) || nextTab.url.startsWith("https://", ignoreCase = true)
                        if (isHttp) {
                            val host = try { java.net.URI(nextTab.url).host ?: nextTab.url } catch (_: Exception) { nextTab.url }
                            _currentResource.value = ResolvedResource(
                                url = nextTab.url,
                                resolvedProtocol = NetworkProtocol.CENTRALIZED_HTTP,
                                cid = com.example.network.CryptoUtils.generateCid(nextTab.url),
                                title = if (nextTab.title.isNotBlank()) nextTab.title else host,
                                content = "",
                                contentType = "text/html",
                                sizeBytes = 0L,
                                latencyMs = 15L,
                                centralizedUrl = nextTab.url,
                                centralizedLatencyMs = 15L,
                                centralizedIp = "Direct High-Speed Stack",
                                verificationStatus = VerificationStatus.UNVERIFIED,
                                cryptographicHash = com.example.network.CryptoUtils.sha256(nextTab.url),
                                routedVia = "Direct High-Speed Web Stack: $host"
                            )
                            _isLoading.value = false
                        } else {
                            resolveUrl(nextTab.url)
                        }
                    }
                    _activeTabId.value = nextTab.id
                    savedStateHandle["active_tab_id"] = nextTab.id
                } else {
                    val newId = java.util.UUID.randomUUID().toString()
                    val newTab = BrowserTabEntity(
                        id = newId,
                        url = "",
                        title = "Home",
                        tabOrder = 1,
                        lastAccessed = System.currentTimeMillis()
                    )
                    database.browserTabDao().insert(newTab)
                    _navigationSessionId.value = _navigationSessionId.value + 1
                    _urlInput.value = ""
                    _currentResource.value = null
                    _statusMessage.value = null
                    _isLoading.value = false
                    _activeTabId.value = newId
                    savedStateHandle["active_tab_id"] = newId
                }
            }

            // Immediately persist updated session so cold restart never restores the closed tab
            val currentActiveId = _activeTabId.value
            val isCompleted = _onboardingCompleted.value
            val session = BrowserSessionEntity(
                id = "singleton",
                activeTabId = currentActiveId,
                onboardingCompleted = isCompleted,
                lastSavedTimestamp = System.currentTimeMillis()
            )
            database.browserSessionDao().saveSession(session)
        }
    }

    fun updateTab(id: String, url: String, title: String) {
        if (closedTabIds.contains(id)) return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            if (closedTabIds.contains(id)) return@launch
            val existing = database.browserTabDao().getTabById(id) ?: return@launch
            if (existing.url == url && existing.title == title) {
                return@launch
            }
            database.browserTabDao().insert(
                existing.copy(
                    url = url,
                    title = title,
                    lastAccessed = System.currentTimeMillis()
                )
            )
            scheduleSaveDebounced("tab updated: $url")
        }
    }

    fun updateActiveTabMetadata(tabId: String? = null, url: String, title: String) {
        val id = tabId ?: _activeTabId.value ?: return
        if (id != _activeTabId.value || closedTabIds.contains(id)) return
        updateTab(id, url, title)
    }

    fun suspendInactiveTabs() {
        viewModelScope.launch {
            val tabs = database.browserTabDao().getAllTabsList()
            val now = System.currentTimeMillis()
            val fiveMinutes = 5 * 60 * 1000
            tabs.forEach { tab ->
                if (tab.id != _activeTabId.value && !tab.isSuspended && now - tab.lastAccessed > fiveMinutes) {
                    database.browserTabDao().insert(tab.copy(isSuspended = true))
                }
            }
        }
    }

    fun clearAllTabs() {
        debounceSaveJob?.cancel()
        viewModelScope.launch {
            val tabs = database.browserTabDao().getAllTabsList()
            tabs.forEach { closedTabIds.add(it.id) }
            webViewTabManager.destroyAll("clear all tabs")
            database.browserTabDao().clearAll()
            val newId = java.util.UUID.randomUUID().toString()
            val homeTab = BrowserTabEntity(id = newId, url = "", title = "Home", lastAccessed = System.currentTimeMillis())
            database.browserTabDao().insert(homeTab)
            _activeTabId.value = newId
            savedStateHandle["active_tab_id"] = newId
            resetToHome()
            val session = BrowserSessionEntity(
                id = "singleton",
                activeTabId = newId,
                onboardingCompleted = _onboardingCompleted.value,
                lastSavedTimestamp = System.currentTimeMillis()
            )
            database.browserSessionDao().saveSession(session)
        }
    }

    val activeAccount: StateFlow<AccountEntity?> = database.accountDao()
        .getActiveAccount()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val allAccounts: StateFlow<List<AccountEntity>> = database.accountDao()
        .getAllAccounts()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val domainRegistry = KaspaDomainRegistry(database, kaspaWalletService)

    val allDomains: StateFlow<List<DomainEntity>> = database.domainDao()
        .getAllDomains()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _kaspaWalletState = MutableStateFlow(KaspaWalletState())
    val kaspaWalletState: StateFlow<KaspaWalletState> = _kaspaWalletState.asStateFlow()

    private val _legacyMigrationReview =
        MutableStateFlow<KaspaWalletService.PreparedFullBalanceTransfer?>(null)
    val legacyMigrationReview: StateFlow<KaspaWalletService.PreparedFullBalanceTransfer?> =
        _legacyMigrationReview.asStateFlow()
    private val _legacyMigrationBusy = MutableStateFlow(false)
    val legacyMigrationBusy: StateFlow<Boolean> = _legacyMigrationBusy.asStateFlow()
    private val _legacyMigrationAccount = MutableStateFlow<AccountEntity?>(null)
    val legacyMigrationAccount: StateFlow<AccountEntity?> = _legacyMigrationAccount.asStateFlow()
    private val _legacyMigrationSourceDid = MutableStateFlow<String?>(null)

    private val _activeAccountLegacyWarning = MutableStateFlow<String?>(null)
    val activeAccountLegacyWarning: StateFlow<String?> = _activeAccountLegacyWarning.asStateFlow()

    val krc20Service: Krc20Service by lazy { Krc20Service(getApplication()) }
    private val kcc20Service by lazy { Kcc20KasivoService(getApplication()) }
    private val _kcc20Tokens = MutableStateFlow<List<Kcc20WalletToken>>(emptyList())
    val kcc20Tokens: StateFlow<List<Kcc20WalletToken>> = _kcc20Tokens.asStateFlow()
    private val _kcc20BalanceUnavailable = MutableStateFlow(false)
    val kcc20BalanceUnavailable: StateFlow<Boolean> = _kcc20BalanceUnavailable.asStateFlow()
    private val _kcc20Transactions = MutableStateFlow<List<Kcc20TransactionHistoryItem>>(emptyList())
    val kcc20Transactions: StateFlow<List<Kcc20TransactionHistoryItem>> = _kcc20Transactions.asStateFlow()
    private val _liveKasUsdPrice = MutableStateFlow<Double>(0.0)
    val liveKasUsdPrice: StateFlow<Double> = _liveKasUsdPrice.asStateFlow()
    private val _liveKas24hChange = MutableStateFlow<Double>(0.0)
    val liveKas24hChange: StateFlow<Double> = _liveKas24hChange.asStateFlow()
    private val _isLoadingKcc20 = MutableStateFlow(false)
    val isLoadingKcc20: StateFlow<Boolean> = _isLoadingKcc20.asStateFlow()
    private val _kcc20TransferState = MutableStateFlow(Kcc20TransferUiState())
    val kcc20TransferState: StateFlow<Kcc20TransferUiState> = _kcc20TransferState.asStateFlow()
    private val kcc20RefreshMutex = Mutex()
    private val kcc20HistoryMutex = Mutex()
    private val kcc20Prefs by lazy {
        getApplication<Application>().getSharedPreferences("kcc20_tracked_contracts_prefs", Context.MODE_PRIVATE)
    }

    private fun loadTrackedContractIds(): List<String> {
        val saved = try { kcc20Prefs.getStringSet("tracked_ids", null) } catch (_: Exception) { null }
        return saved.orEmpty().map { it.lowercase() }.distinct()
    }

    private fun persistTrackedContractIds(ids: List<String>) {
        try {
            kcc20Prefs.edit().putStringSet("tracked_ids", ids.map { it.lowercase() }.toSet()).apply()
        } catch (_: Exception) {}
    }

    private val _kcc20ContractIds = MutableStateFlow<List<String>>(loadTrackedContractIds())
    val kcc20ContractIds: StateFlow<List<String>> = _kcc20ContractIds.asStateFlow()

    private var postSwapRefreshJob: kotlinx.coroutines.Job? = null

    fun onSwapTransactionSigned(txJsonString: String) {
        if (txJsonString.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val account = activeAccount.value
            val network = _selectedNetwork.value
            if (account != null) {
                val walletAddress = if (network.contains("Mainnet", ignoreCase = true)) {
                    getMainnetAddressForAccount(account)
                } else {
                    getTestnetAddressForAccount(account)
                }
                if (walletAddress.isNotBlank()) {
                    try {
                        Kcc20NoteScanner.registerPendingSwapTransaction(
                            txJsonString = txJsonString,
                            walletAddress = walletAddress,
                            walletPublicKeyHex = account.publicKeyHex,
                            network = network
                        )
                    } catch (_: Exception) {}
                }
            }
            triggerPostSwapRefresh()
        }
    }

    fun triggerPostSwapRefresh() {
        postSwapRefreshJob?.cancel()
        postSwapRefreshJob = viewModelScope.launch {
            val intervals = listOf(0L, 800L, 1600L, 2600L, 4000L, 6500L, 10000L)
            for (delayMs in intervals) {
                if (delayMs > 0L) {
                    kotlinx.coroutines.delay(delayMs)
                }
                try {
                    refreshTestnetWallet()
                    refreshKaspaWallet()
                    refreshKrc20Tokens()
                    refreshKcc20Tokens()
                    refreshKcc20Transactions()
                } catch (_: Exception) {}
            }
        }
    }

    fun addTrackedKcc20Contract(contractId: String) {
        trackKcc20Contract(contractId)
    }

    fun trackKcc20Contract(contractId: String): Result<String> {
        val clean = contractId.trim().lowercase().removePrefix("0x")
        if (!clean.matches(Regex("[0-9a-f]{64}"))) {
            return Result.failure(IllegalArgumentException("Contract ID must be a 64-character hex KCC-20 covenant ID"))
        }
        if (!_kcc20ContractIds.value.map { it.lowercase() }.contains(clean)) {
            val updated = (_kcc20ContractIds.value + clean).distinct()
            _kcc20ContractIds.value = updated
            persistTrackedContractIds(updated)
            triggerPostSwapRefresh()
        } else {
            refreshKcc20Tokens()
        }
        return Result.success(clean)
    }

    fun clearKcc20TransferState() {
        _kcc20TransferState.value = Kcc20TransferUiState()
    }

    /**
     * Initiates a general L1 KCC-20 covenant transfer from wallet UI for any KCC-20 token.
     */
    fun sendKcc20Transaction(
        token: Kcc20WalletToken,
        recipientAddress: String,
        amountInput: String,
        uiContext: Context? = null
    ) {
        if (_kcc20TransferState.value.isSending) return
        val cleanCov = token.contractId.trim().lowercase().removePrefix("0x")
        val cleanTicker = token.ticker.trim()
        val ticker = when {
            cleanTicker.isNotBlank() -> cleanTicker
            token.name.isNotBlank() -> token.name.trim()
            else -> "Unknown token ${cleanCov.take(8)}"
        }
        val effectiveDecimals = token.decimals.coerceIn(0, 18)
        val cleanRecipient = recipientAddress.trim()
        val parsedAmount = try {
            BigDecimal(amountInput.trim())
        } catch (_: Exception) {
            null
        }
        if (parsedAmount == null || parsedAmount.compareTo(BigDecimal.ZERO) <= 0) {
            _kcc20TransferState.value = Kcc20TransferUiState(
                isSending = false,
                error = "Enter a valid positive $ticker amount.",
                contractId = token.contractId,
                ticker = ticker,
                amountDisplay = amountInput.trim(),
                recipientAddress = cleanRecipient
            )
            return
        }

        _kcc20TransferState.value = Kcc20TransferUiState(
            isSending = true,
            contractId = token.contractId,
            ticker = ticker,
            amountDisplay = amountInput.trim(),
            recipientAddress = cleanRecipient,
            statusMessage = "Validating transfer parameters…"
        )

        viewModelScope.launch {
            val result = executeKcc20Transfer(
                contractId = token.contractId,
                decimals = effectiveDecimals,
                ticker = ticker,
                recipientAddress = cleanRecipient,
                amountDisplay = parsedAmount,
                uiContext = uiContext,
                onProgress = { stage ->
                    val current = _kcc20TransferState.value
                    if (current.isSending && current.contractId.equals(token.contractId, ignoreCase = true)) {
                        _kcc20TransferState.value = current.copy(statusMessage = stage)
                    }
                }
            )
            result.fold(
                onSuccess = { txId ->
                    val safeDecimals = effectiveDecimals
                    val rawStr = runCatching {
                        parsedAmount.movePointRight(safeDecimals).toBigIntegerExact().toString()
                    }.getOrDefault("0")
                    val acc = activeAccount.value
                    val isMainnet = _selectedNetwork.value.contains("Mainnet", ignoreCase = true)
                    val senderAddr = if (acc != null) {
                        if (isMainnet) getMainnetAddressForAccount(acc) else getTestnetAddressForAccount(acc)
                    } else ""
                    val newHistory = Kcc20TransactionHistoryItem(
                        txId = txId,
                        tokenContractId = token.contractId.trim().lowercase().removePrefix("0x"),
                        ticker = cleanTicker,
                        operation = "SEND",
                        amount = parsedAmount.toDouble(),
                        amountRaw = rawStr,
                        fromAddress = senderAddr,
                        toAddress = cleanRecipient,
                        timestamp = System.currentTimeMillis(),
                        status = "ACCEPTED",
                        feeKas = 0.0001,
                        protocolType = com.example.network.kaspa.KaspaProtocolType.KCC20_COVENANT
                    )
                    _kcc20Transactions.value = (listOf(newHistory) + _kcc20Transactions.value.filter { it.txId != txId })
                        .sortedByDescending { it.timestamp }
                    val cleanCid = token.contractId.trim().lowercase().removePrefix("0x")
                    if (cleanCid.matches(Regex("[0-9a-f]{64}")) &&
                        !_kcc20ContractIds.value.any { it.equals(cleanCid, ignoreCase = true) }
                    ) {
                        val updated = (_kcc20ContractIds.value + cleanCid).distinct()
                        _kcc20ContractIds.value = updated
                        persistTrackedContractIds(updated)
                    }
                    _kcc20TransferState.value = Kcc20TransferUiState(
                        isSending = false,
                        txId = txId,
                        error = null,
                        contractId = token.contractId,
                        ticker = ticker,
                        amountDisplay = parsedAmount.stripTrailingZeros().toPlainString(),
                        recipientAddress = cleanRecipient,
                        statusMessage = "Accepted on Kaspa BlockDAG"
                    )
                    triggerPostSwapRefresh()
                },
                onFailure = { err ->
                    _kcc20TransferState.value = toKcc20TransferErrorUiState(
                        err = err,
                        contractId = token.contractId,
                        ticker = ticker,
                        amountDisplay = amountInput.trim(),
                        recipientAddress = cleanRecipient
                    )
                }
            )
        }
    }

    val dappPromptState = MutableStateFlow<DappPromptState?>(null)


    private val _pinnedTokens = MutableStateFlow<List<Krc20TokenBalance>>(emptyList())
    val pinnedTokens: StateFlow<List<Krc20TokenBalance>> = _pinnedTokens.asStateFlow()

    private val _isLoadingKrc20 = MutableStateFlow<Boolean>(false)
    val isLoadingKrc20: StateFlow<Boolean> = _isLoadingKrc20.asStateFlow()

    private val _networkFeeCondition = MutableStateFlow(KaspaTransactionEngine.KaspaNetworkFeeCondition())
    val networkFeeCondition: StateFlow<KaspaTransactionEngine.KaspaNetworkFeeCondition> = _networkFeeCondition.asStateFlow()

    private val _isFetchingFeeCondition = MutableStateFlow(false)
    val isFetchingFeeCondition: StateFlow<Boolean> = _isFetchingFeeCondition.asStateFlow()

    // Working Testnet 10 Explorers: default to Kaspa Stream TN10 (https://tn10.kaspa.stream)
    val testnetExplorerOptions = listOf(
        "Kaspa Stream TN10 (tn10.kaspa.stream)" to "https://tn10.kaspa.stream",
        "Kaspanet TN10 (explorer-tn10.kaspanet.io)" to "https://explorer-tn10.kaspanet.io",
        "Katnip TN10" to "https://katnip-tn10.kaspa.org",
        "Kaspa Stream (TESTNET-10)" to "https://kaspa.stream/TESTNET-10"
    )
    private val _selectedExplorerUrl = MutableStateFlow(
        appPrefs.getString("selected_testnet_explorer", null).let { saved ->
            if (saved.isNullOrBlank() || saved.contains("tn10.kaspa.stream")) {
                appPrefs.edit().putString("selected_testnet_explorer", "https://kaspa.stream").apply()
                "https://kaspa.stream"
            } else {
                saved
            }
        }
    )
    val selectedExplorerUrl: StateFlow<String> = _selectedExplorerUrl.asStateFlow()

    private val _selectedNetwork = MutableStateFlow(
        appPrefs.getString("selected_kaspa_network", null).let { saved ->
            if (saved.isNullOrBlank()) {
                appPrefs.edit().putString("selected_kaspa_network", "Kaspa Mainnet").apply()
                "Kaspa Mainnet"
            } else {
                saved
            }
        }
    )
    val selectedNetwork: StateFlow<String> = _selectedNetwork.asStateFlow()

    fun isEvmNetwork(networkName: String = _selectedNetwork.value): Boolean {
        return networkName.contains("Kasplex", ignoreCase = true) ||
               networkName.contains("Igra", ignoreCase = true) ||
               networkName.contains("EVM", ignoreCase = true)
    }

    fun getEvmChainIdForNetwork(networkName: String = _selectedNetwork.value): Long {
        return when {
            networkName.contains("Kasplex Testnet", ignoreCase = true) -> 167012L
            networkName.contains("Kasplex", ignoreCase = true) -> 202555L
            networkName.contains("Galleon", ignoreCase = true) -> 38836L
            networkName.contains("Igra", ignoreCase = true) -> 38833L
            else -> 202555L
        }
    }

    fun selectNetwork(networkName: String) {
        _selectedNetwork.value = networkName
        appPrefs.edit().putString("selected_kaspa_network", networkName).apply()
        _kcc20Tokens.value = emptyList()
        _kcc20BalanceUnavailable.value = false
        _kcc20Transactions.value = emptyList()

        val isEvm = isEvmNetwork(networkName)
        if (isEvm) {
            val chainId = getEvmChainIdForNetwork(networkName)
            appPrefs.edit().putLong(com.example.dapp.EvmWalletEngine.WALLET_NETWORK_KEY, chainId).apply()
            try {
                getApplication<Application>().getSharedPreferences(com.example.dapp.EvmWalletEngine.WALLET_NETWORK_PREFS, Context.MODE_PRIVATE)
                    .edit().putLong(com.example.dapp.EvmWalletEngine.WALLET_NETWORK_KEY, chainId).apply()
            } catch (_: Exception) {}
        }

        val explorer = when {
            networkName.contains("Kasplex Mainnet", ignoreCase = true) -> "https://explorer.kasplex.org"
            networkName.contains("Igra Mainnet", ignoreCase = true) -> "https://tidx.igralabs.com/explore"
            networkName.contains("Kasplex Testnet", ignoreCase = true) -> "https://testnet.kasplex.org"
            networkName.contains("Galleon", ignoreCase = true) -> "https://galleon.igralabs.com"
            networkName.contains("Mainnet", ignoreCase = true) -> "https://kaspa.stream"
            networkName.contains("Testnet 11", ignoreCase = true) -> "https://tn11.kaspa.stream"
            else -> "https://tn10.kaspa.stream"
        }
        _selectedExplorerUrl.value = explorer
        appPrefs.edit().putString("selected_testnet_explorer", explorer).apply()

        com.example.dapp.KaspaDappBridge.notifyProviderStateChanged(
            context = getApplication(),
            network = networkName,
            account = activeAccount.value
        )

        val currentAcc = activeAccount.value
        if (currentAcc != null) {
            viewModelScope.launch {
                try {
                    val newAddress = withContext(Dispatchers.IO) {
                        val pBytes = loadStoredPassphraseBytes(currentAcc)
                        try {
                            if (isEvm) {
                                val derivedPub = CryptoUtils.withDecryptedSeedBytes(currentAcc.seedPhrase) { mBytes ->
                                    val id = CryptoUtils.deriveKaspaPublicIdentity(
                                        mnemonicBytes = mBytes,
                                        passphraseBytes = pBytes,
                                        prefix = "kaspa"
                                    )
                                    id.publicKeyBytes.fill(0)
                                    id.publicKeyHex
                                }
                                verifyAccountPassphraseMatch(currentAcc, derivedPub)
                                com.example.dapp.EvmWalletEngine.address(currentAcc.seedPhrase, pBytes)
                            } else {
                                val prefix = if (networkName.contains("Mainnet", ignoreCase = true)) "kaspa" else "kaspatest"
                                val existing = getKaspaAddressFromPublicKey(currentAcc, prefix)
                                if (existing.isNotBlank()) {
                                    existing
                                } else {
                                    val (derivedPub, addr) = CryptoUtils.withDecryptedSeedBytes(currentAcc.seedPhrase) { mBytes ->
                                        val id = CryptoUtils.deriveKaspaPublicIdentity(
                                            mnemonicBytes = mBytes,
                                            passphraseBytes = pBytes,
                                            prefix = prefix
                                        )
                                        id.publicKeyBytes.fill(0)
                                        id.publicKeyHex to id.kaspaAddress
                                    }
                                    verifyAccountPassphraseMatch(currentAcc, derivedPub)
                                    addr
                                }
                            }
                        } finally {
                            pBytes.fill(0)
                        }
                    }
                    val updatedAcc = currentAcc.copy(kaspaAddress = newAddress)
                    database.accountDao().insertAccount(updatedAcc)
                    com.example.dapp.KaspaDappBridge.notifyProviderStateChanged(
                        context = getApplication(),
                        network = networkName,
                        account = updatedAcc
                    )
                    refreshTestnetWallet()
                } catch (e: Throwable) {
                    _statusMessage.value = e.message ?: "Failed to switch network"
                }
            }
        }
    }

    private fun loadStoredPassphraseBytes(account: AccountEntity?): ByteArray {
        if (account == null) return ByteArray(0)
        val accountId = account.did.takeIf { it.isNotBlank() } ?: account.handle
        if (accountId.isBlank()) return ByteArray(0)
        return com.example.dapp.EvmPassphraseVault.loadBytes(getApplication(), accountId)
    }

    private suspend fun verifyAccountPassphraseMatch(
        account: AccountEntity,
        derivedPublicKeyHex: String
    ) {
        val expectedPub = account.publicKeyHex.trim().removePrefix("0x").removePrefix("0X").lowercase()
        when {
            expectedPub.isEmpty() -> {
                val rowsPinned = database.accountDao().pinPublicKeyIfMissing(
                    did = account.did,
                    publicKeyHex = derivedPublicKeyHex
                )
                val latestAccount = database.accountDao().getAccountByDid(account.did)
                    ?: throw IllegalStateException("Wallet account no longer exists.")
                val latestPub = latestAccount.publicKeyHex.trim()
                    .removePrefix("0x").removePrefix("0X").lowercase()
                if (!latestPub.equals(derivedPublicKeyHex, ignoreCase = true)) {
                    throw IllegalStateException(
                        if (rowsPinned == 0) "Wallet identity changed while unlocking. Lock the wallet and try again."
                        else "Unable to persist the wallet public key. Unlock was cancelled."
                    )
                }
            }
            !expectedPub.matches(Regex("[0-9a-f]{64}")) -> {
                throw IllegalStateException("Saved wallet public key is invalid. Restore or repair this wallet before signing.")
            }
            !derivedPublicKeyHex.equals(expectedPub, ignoreCase = true) -> {
                throw IllegalStateException(
                    "This wallet uses a BIP-39 passphrase that is not unlocked on this device. Open Wallet -> Manage -> BIP-39 Passphrase to enter it."
                )
            }
        }
    }

    private suspend fun <T> withVerifiedPassphraseBytes(
        account: AccountEntity,
        prefix: String = "kaspa",
        isAuthorizedMigration: Boolean = false,
        block: suspend (ByteArray) -> T
    ): Result<T> = runCatching {
        val passphraseBytes = loadStoredPassphraseBytes(account)
        try {
            CryptoUtils.withDecryptedSeedBytesForSigning(
                account = account,
                isAuthorizedMigration = isAuthorizedMigration
            ) { mnemonicBytes ->
                // Verified lazily below inside suspend scope
                mnemonicBytes.size
            }
            val derived = CryptoUtils.withDecryptedSeedBytesForSigning(
                account = account,
                isAuthorizedMigration = isAuthorizedMigration
            ) { mnemonicBytes ->
                CryptoUtils.deriveKaspaPublicIdentity(
                    mnemonicBytes = mnemonicBytes,
                    passphraseBytes = passphraseBytes,
                    prefix = prefix
                )
            }
            try {
                verifyAccountPassphraseMatch(account, derived.publicKeyHex)
            } finally {
                derived.publicKeyBytes.fill(0)
            }
            block(passphraseBytes)
        } finally {
            passphraseBytes.fill(0)
        }
    }

    suspend fun checkActivePassphraseStatus(): Result<Boolean> =
        withContext(Dispatchers.IO) {
            runCatching {
                val account = activeAccount.value
                    ?: throw IllegalStateException("No active wallet found.")
                val pBytes = loadStoredPassphraseBytes(account)
                try {
                    CryptoUtils.withDecryptedSeedBytes(account.seedPhrase) { mBytes ->
                        val expectedPub = account.publicKeyHex.trim().removePrefix("0x").removePrefix("0X").lowercase()
                        val derived = CryptoUtils.deriveKaspaPublicIdentity(mBytes, pBytes, prefix = "kaspa")
                        try {
                            if (expectedPub.matches(Regex("[0-9a-f]{64}")) &&
                                !derived.publicKeyHex.equals(expectedPub, ignoreCase = true)
                            ) {
                                throw IllegalStateException(
                                    "This wallet uses a BIP-39 passphrase that is not unlocked on this device. Open Wallet -> Manage -> BIP-39 Passphrase to enter it."
                                )
                            }
                        } finally {
                            derived.publicKeyBytes.fill(0)
                        }
                    }
                    pBytes.isNotEmpty()
                } finally {
                    pBytes.fill(0)
                }
            }
        }

    suspend fun verifyAndUnlockBip39Passphrase(passphrase: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val account = activeAccount.value
                    ?: throw IllegalStateException("No active wallet found.")
                val currentNet = _selectedNetwork.value
                val prefix = if (currentNet.contains("Mainnet", ignoreCase = true)) "kaspa" else "kaspatest"
                val pBytes = passphrase.toByteArray(Charsets.UTF_8)
                try {
                    val derived = CryptoUtils.withDecryptedSeedBytesForSigning(account = account) { mBytes ->
                        CryptoUtils.deriveKaspaPublicIdentity(
                            mnemonicBytes = mBytes,
                            passphraseBytes = pBytes,
                            prefix = prefix
                        )
                    }
                    val expectedPub = account.publicKeyHex.trim().removePrefix("0x").removePrefix("0X").lowercase()
                    val matches = !expectedPub.matches(Regex("[0-9a-f]{64}")) ||
                        derived.publicKeyHex.equals(expectedPub, ignoreCase = true)
                    derived.publicKeyBytes.fill(0)
                    if (!matches) {
                        throw IllegalArgumentException("Incorrect BIP-39 passphrase for this wallet.")
                    }
                    val accountId = account.did.takeIf { it.isNotBlank() } ?: account.handle
                    require(accountId.isNotBlank()) { "Active wallet identifier is missing." }
                    com.example.dapp.EvmPassphraseVault.saveBytes(getApplication(), accountId, pBytes)
                    val updatedAccount = if (isEvmNetwork(currentNet)) {
                        val evmAddress = com.example.dapp.EvmWalletEngine.address(account.seedPhrase, pBytes)
                        account.copy(kaspaAddress = evmAddress).also {
                            database.accountDao().insertAccount(it)
                        }
                    } else {
                        account
                    }
                    com.example.dapp.KaspaDappBridge.notifyProviderStateChanged(
                        context = getApplication(),
                        network = currentNet,
                        account = updatedAccount
                    )
                    refreshTestnetWallet()
                    if (pBytes.isEmpty()) {
                        "Cleared stored BIP-39 passphrase."
                    } else {
                        "BIP-39 passphrase verified and unlocked."
                    }
                } finally {
                    pBytes.fill(0)
                }
            }
        }

    fun setExplorerPreference(url: String) {
        _selectedExplorerUrl.value = url
        appPrefs.edit().putString("selected_testnet_explorer", url).apply()
    }

    private fun getKaspaAddressFromPublicKey(account: AccountEntity?, prefix: String): String {
        if (account == null) return ""
        val publicKeyHex = account.publicKeyHex.trim().removePrefix("0x").removePrefix("0X")
        if (publicKeyHex.matches(Regex("[0-9a-fA-F]{64}"))) {
            return try {
                CryptoUtils.encodeRealKaspaAddress(CryptoUtils.hexToBytes(publicKeyHex), prefix)
            } catch (_: Exception) {
                ""
            }
        }
        val storedAddress = account.kaspaAddress
        return storedAddress.takeIf { CryptoUtils.isValidKaspaAddress(it, prefix) }.orEmpty()
    }

    fun getTestnetAddressForAccount(account: AccountEntity?): String {
        if (account == null) return ""
        val currentNet = _selectedNetwork.value
        if (isEvmNetwork(currentNet)) {
            return try {
                val pBytes = loadStoredPassphraseBytes(account)
                try {
                    val expectedPub = account.publicKeyHex.trim().removePrefix("0x").removePrefix("0X").lowercase()
                    if (expectedPub.matches(Regex("[0-9a-f]{64}"))) {
                        val matches = CryptoUtils.withDecryptedSeedBytes(account.seedPhrase) { mBytes ->
                            val derived = CryptoUtils.deriveKaspaPublicIdentity(
                                mnemonicBytes = mBytes,
                                passphraseBytes = pBytes,
                                prefix = "kaspa"
                            )
                            try {
                                derived.publicKeyHex.equals(expectedPub, ignoreCase = true)
                            } finally {
                                derived.publicKeyBytes.fill(0)
                            }
                        }
                        if (!matches) {
                            return account.kaspaAddress.takeIf { it.startsWith("0x", ignoreCase = true) }.orEmpty()
                        }
                    }
                    com.example.dapp.EvmWalletEngine.address(account.seedPhrase, pBytes)
                } finally {
                    pBytes.fill(0)
                }
            } catch (_: Throwable) {
                if (account.kaspaAddress.startsWith("0x", ignoreCase = true)) account.kaspaAddress else ""
            }
        }
        val expectedPrefix = if (currentNet.contains("Mainnet", ignoreCase = true)) "kaspa" else "kaspatest"
        return getKaspaAddressFromPublicKey(account, expectedPrefix)
    }

    val testnetAddress: StateFlow<String> = combine(activeAccount, _selectedNetwork) { acc, _ ->
        getTestnetAddressForAccount(acc)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, "")

    fun getMainnetAddressForAccount(account: AccountEntity?): String {
        return getKaspaAddressFromPublicKey(account, "kaspa")
    }

    val mainnetAddress: StateFlow<String> = combine(activeAccount, _selectedNetwork) { acc, _ ->
        getMainnetAddressForAccount(acc)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, "")

    suspend fun getActiveAccountFromDb(): AccountEntity? {
        val current = activeAccount.value
        if (current != null) return current
        val list = kotlinx.coroutines.withContext(Dispatchers.IO) { database.accountDao().getAllAccountsList() }
        val existingActive = list.firstOrNull { it.isActive }
        if (existingActive != null) return existingActive
        val firstExisting = list.firstOrNull()
        if (firstExisting != null) {
            kotlinx.coroutines.withContext(Dispatchers.IO) { database.accountDao().setActive(firstExisting.did) }
            return firstExisting.copy(isActive = true)
        }
        return null
    }

    private val _activeTab = MutableStateFlow(AppTab.BROWSER_GATEWAY)
    val activeTab: StateFlow<AppTab> = _activeTab.asStateFlow()

    private val _urlInput = MutableStateFlow(initialTabUrl)
    val urlInput: StateFlow<String> = _urlInput.asStateFlow()

    val kaspaAddressValidation: StateFlow<KaspaAddressValidationResult?> = _urlInput
        .map { input ->
            if (input.isBlank()) null
            else {
                val res = validateKaspaAddress(input)
                if (res.isValid) res else null
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _selectedProtocol = MutableStateFlow(NetworkProtocol.HYBRID_COEXISTENCE)
    val selectedProtocol: StateFlow<NetworkProtocol> = _selectedProtocol.asStateFlow()

    private val _currentResource = MutableStateFlow<ResolvedResource?>(
        if (initialTabUrl.isNotBlank() && (initialTabUrl.startsWith("http://", ignoreCase = true) || initialTabUrl.startsWith("https://", ignoreCase = true))) {
            val host = try { java.net.URI(initialTabUrl).host ?: initialTabUrl } catch (_: Exception) { initialTabUrl }
            ResolvedResource(
                url = initialTabUrl,
                resolvedProtocol = NetworkProtocol.CENTRALIZED_HTTP,
                cid = com.example.network.CryptoUtils.generateCid(initialTabUrl),
                title = if (initialTabTitle.isNotBlank()) initialTabTitle else host,
                content = "",
                contentType = "text/html",
                sizeBytes = 0L,
                latencyMs = 10L,
                centralizedUrl = initialTabUrl,
                centralizedLatencyMs = 10L,
                centralizedIp = "Direct High-Speed Stack",
                verificationStatus = VerificationStatus.UNVERIFIED,
                cryptographicHash = com.example.network.CryptoUtils.sha256(initialTabUrl),
                routedVia = "Direct High-Speed Web Stack: $host"
            )
        } else null
    )
    val currentResource: StateFlow<ResolvedResource?> = _currentResource.asStateFlow()

    private val _navigationSessionId = MutableStateFlow(0)
    val navigationSessionId: StateFlow<Int> = _navigationSessionId.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _isGoogleSessionActive = MutableStateFlow(false)
    val isGoogleSessionActive: StateFlow<Boolean> = _isGoogleSessionActive.asStateFlow()

    private val _zkVerificationResult = MutableStateFlow<String?>(null)
    val zkVerificationResult: StateFlow<String?> = _zkVerificationResult.asStateFlow()

    // Granular Web Extensions & Security Settings
    private val _kaspaVerifierEnabled = MutableStateFlow(true)
    val kaspaVerifierEnabled: StateFlow<Boolean> = _kaspaVerifierEnabled.asStateFlow()

    private val _kaspaResolverEnabled = MutableStateFlow(true)
    val kaspaResolverEnabled: StateFlow<Boolean> = _kaspaResolverEnabled.asStateFlow()

    private val _blockTrackers = MutableStateFlow(true)
    val blockTrackers: StateFlow<Boolean> = _blockTrackers.asStateFlow()

    private val _enableDownloads = MutableStateFlow(true)
    val enableDownloads: StateFlow<Boolean> = _enableDownloads.asStateFlow()

    private val _enableUploads = MutableStateFlow(true)
    val enableUploads: StateFlow<Boolean> = _enableUploads.asStateFlow()

    private val _encryptedLocalStorage = MutableStateFlow(true)
    val encryptedLocalStorage: StateFlow<Boolean> = _encryptedLocalStorage.asStateFlow()

    private val browserSettingsPrefs = application.getSharedPreferences("kaspa_browser_settings", android.content.Context.MODE_PRIVATE)

    private val _thirdPartyCookies = MutableStateFlow(
        browserSettingsPrefs.getBoolean("third_party_cookies_enabled", true)
    )
    val thirdPartyCookies: StateFlow<Boolean> = _thirdPartyCookies.asStateFlow()

    private val _blockThirdPartyCookies = MutableStateFlow(!_thirdPartyCookies.value)
    val blockThirdPartyCookies: StateFlow<Boolean> = _blockThirdPartyCookies.asStateFlow()

    private val _strictDecentralizedMode = MutableStateFlow(false)
    val strictDecentralizedMode: StateFlow<Boolean> = _strictDecentralizedMode.asStateFlow()

    private val _sendDntHeaders = MutableStateFlow(true)
    val sendDntHeaders: StateFlow<Boolean> = _sendDntHeaders.asStateFlow()

    private val _incognitoMode = MutableStateFlow(false)
    val incognitoMode: StateFlow<Boolean> = _incognitoMode.asStateFlow()

    private val _desktopModeEnabled = MutableStateFlow(browserSettingsPrefs.getBoolean("desktop_mode_enabled", false))
    val desktopModeEnabled: StateFlow<Boolean> = _desktopModeEnabled.asStateFlow()

    private val _enablePullToRefresh = MutableStateFlow(browserSettingsPrefs.getBoolean("pull_to_refresh_enabled", false))
    val enablePullToRefresh: StateFlow<Boolean> = _enablePullToRefresh.asStateFlow()

    private val _backgroundPlaybackEnabled = MutableStateFlow(
        browserSettingsPrefs.getBoolean("background_playback_enabled", true)
    )
    val backgroundPlaybackEnabled: StateFlow<Boolean> = _backgroundPlaybackEnabled.asStateFlow()

    private val _httpsOnlyMode = MutableStateFlow(true)
    val httpsOnlyMode: StateFlow<Boolean> = _httpsOnlyMode.asStateFlow()

    val webAuthEnabled: StateFlow<Boolean> = com.example.security.CredentialSettingsStore.webAuthEnabled

    private val _showWebAuthnRpIdDialog = MutableStateFlow(false)
    val showWebAuthnRpIdDialog: StateFlow<Boolean> = _showWebAuthnRpIdDialog.asStateFlow()

    private val _searchEngine = MutableStateFlow(
        runCatching {
            val saved = browserSettingsPrefs.getString("default_search_engine", SearchEngine.DUCKDUCKGO.name)
            if (saved == "KASPA" || saved.isNullOrBlank()) {
                SearchEngine.DUCKDUCKGO
            } else {
                SearchEngine.valueOf(saved)
            }
        }.getOrDefault(SearchEngine.DUCKDUCKGO)
    )
    val searchEngine: StateFlow<SearchEngine> = _searchEngine.asStateFlow()

    private val _isPrivacyRelayEnabled = MutableStateFlow(
        browserSettingsPrefs.getBoolean("kaspa_privacy_relay_enabled", true)
    )
    val isPrivacyRelayEnabled: StateFlow<Boolean> = _isPrivacyRelayEnabled.asStateFlow()

    private val _activeRelayCircuit = MutableStateFlow<KaspaRelayCircuit?>(
        try { KaspaPrivacyRelayEngine.getActiveCircuit() } catch (_: Throwable) { null }
    )
    val activeRelayCircuit: StateFlow<KaspaRelayCircuit?> = _activeRelayCircuit.asStateFlow()

    fun togglePrivacyRelay(enabled: Boolean) {
        _isPrivacyRelayEnabled.value = enabled
        browserSettingsPrefs.edit().putBoolean("kaspa_privacy_relay_enabled", enabled).apply()
        if (enabled) {
            com.example.network.LightweightTorEngine.start()
            com.example.network.KrpRelayDaemon.start()
            // Keep native WebView connection direct without loopback proxy cutoff
            com.example.network.WebViewProxyManager.clearProxy()
            _activeRelayCircuit.value = KaspaPrivacyRelayEngine.getActiveCircuit()
            _statusMessage.value = "Relay services started; WebView traffic may connect directly"
        } else {
            com.example.network.WebViewProxyManager.clearProxy()
            com.example.network.LightweightTorEngine.stop()
            _statusMessage.value = "Kaspa Privacy Relay Disabled"
        }
    }

    fun rotatePrivacyRelayCircuit() {
        val newCircuit = KaspaPrivacyRelayEngine.rotateCircuit()
        _activeRelayCircuit.value = newCircuit
        _statusMessage.value = "Refreshed Relay Session: ${newCircuit.circuitId} (${newCircuit.entryNode.countryCode} ➔ ${newCircuit.exitNode.countryCode})"
    }

    fun refreshRelayCircuitState() {
        _activeRelayCircuit.value = KaspaPrivacyRelayEngine.getActiveCircuit()
    }

    private val _liveSuggestions = MutableStateFlow<List<String>>(emptyList())
    val liveSuggestions: StateFlow<List<String>> = _liveSuggestions.asStateFlow()

    // Prevent out-of-order suggestion responses from replacing results for newer input.
    private var suggestionsRequestId = 0L
    private var suggestionsJob: Job? = null

    fun fetchSearchSuggestions(query: String) {
        val trimmed = query.trim()
        val requestId = ++suggestionsRequestId
        suggestionsJob?.cancel()

        if (trimmed.length < 2 ||
            trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            _liveSuggestions.value = emptyList()
            return
        }

        // Do not leave old-query suggestions tappable while the new query is loading.
        _liveSuggestions.value = emptyList()
        suggestionsJob = viewModelScope.launch(Dispatchers.IO) {
            var connection: java.net.HttpURLConnection? = null
            try {
                val encoded = java.net.URLEncoder.encode(trimmed, "UTF-8")
                val url = "https://suggestqueries.google.com/complete/search?client=chrome&q=$encoded"
                connection = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                    connectTimeout = 2000
                    readTimeout = 2000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "Mozilla/5.0")
                }

                if (connection.responseCode == 200) {
                    val response = connection.inputStream.bufferedReader().use { it.readText() }
                    val json = org.json.JSONArray(response)
                    val results = mutableListOf<String>()
                    if (json.length() >= 2) {
                        val suggestions = json.getJSONArray(1)
                        for (i in 0 until suggestions.length()) {
                            val value = suggestions.optString(i).trim()
                            if (value.isNotEmpty()) results.add(value)
                        }
                    }

                    if (requestId == suggestionsRequestId && isActive) {
                        _liveSuggestions.value = results.distinct().take(6)
                    }
                } else if (requestId == suggestionsRequestId && isActive) {
                    _liveSuggestions.value = emptyList()
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (requestId == suggestionsRequestId && isActive) {
                    _liveSuggestions.value = emptyList()
                }
            } finally {
                connection?.disconnect()
            }
        }
    }

    private val _blockedTrackersCount = MutableStateFlow(0)
    val blockedTrackersCount: StateFlow<Int> = _blockedTrackersCount.asStateFlow()

    private val _activeDownloads = MutableStateFlow<List<ActiveDownload>>(emptyList())
    val activeDownloads: StateFlow<List<ActiveDownload>> = _activeDownloads.asStateFlow()

    private val _blockedTrackerLogs = MutableStateFlow<List<String>>(emptyList())
    val blockedTrackerLogs: StateFlow<List<String>> = _blockedTrackerLogs.asStateFlow()

    // Real uBlock Engine state
    val uBlockRulesCount: StateFlow<Int> = UBlockEngine.rulesCount
    val uBlockIsUpdating: StateFlow<Boolean> = UBlockEngine.isUpdating
    val uBlockStatus: StateFlow<String> = UBlockEngine.lastUpdateStatus

    fun updateUBlockFilters(onResult: ((Boolean, String) -> Unit)? = null) {
        UBlockEngine.updateFilters(getApplication(), onResult)
    }

    private val pwaPrefs by lazy {
        getApplication<Application>().getSharedPreferences("browser_installed_pwas", android.content.Context.MODE_PRIVATE)
    }

    private fun loadInstalledPwas(): List<com.example.network.InstalledPwa> {
        return try {
            val jsonStr = pwaPrefs.getString("installed_pwas_json", null) ?: return emptyList()
            val array = org.json.JSONArray(jsonStr)
            val list = mutableListOf<com.example.network.InstalledPwa>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                list.add(
                    com.example.network.InstalledPwa(
                        id = obj.optString("id", "pwa_$i"),
                        name = obj.optString("name", "Web App"),
                        url = obj.optString("url", ""),
                        iconUrl = if (obj.has("iconUrl") && !obj.isNull("iconUrl")) obj.optString("iconUrl") else null,
                        manifestUrl = if (obj.has("manifestUrl") && !obj.isNull("manifestUrl")) obj.optString("manifestUrl") else null,
                        hasManifest = obj.optBoolean("hasManifest", false),
                        installedAt = obj.optLong("installedAt", System.currentTimeMillis())
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveInstalledPwas(pwas: List<com.example.network.InstalledPwa>) {
        try {
            val array = org.json.JSONArray()
            for (pwa in pwas) {
                val obj = org.json.JSONObject().apply {
                    put("id", pwa.id)
                    put("name", pwa.name)
                    put("url", pwa.url)
                    put("iconUrl", pwa.iconUrl ?: org.json.JSONObject.NULL)
                    put("manifestUrl", pwa.manifestUrl ?: org.json.JSONObject.NULL)
                    put("hasManifest", pwa.hasManifest)
                    put("installedAt", pwa.installedAt)
                }
                array.put(obj)
            }
            pwaPrefs.edit().putString("installed_pwas_json", array.toString()).apply()
        } catch (_: Exception) {}
    }

    private val _installedPwas = MutableStateFlow<List<com.example.network.InstalledPwa>>(loadInstalledPwas())
    val installedPwas: StateFlow<List<com.example.network.InstalledPwa>> = _installedPwas.asStateFlow()

    private val _currentPagePwa = MutableStateFlow<com.example.network.InstalledPwa?>(null)
    val currentPagePwa: StateFlow<com.example.network.InstalledPwa?> = _currentPagePwa.asStateFlow()

    fun toggleKaspaVerifier(enabled: Boolean) { _kaspaVerifierEnabled.value = enabled }
    fun toggleKaspaResolver(enabled: Boolean) { _kaspaResolverEnabled.value = enabled }
    fun toggleBlockTrackers(enabled: Boolean) { _blockTrackers.value = enabled }
    fun toggleDownloads(enabled: Boolean) { _enableDownloads.value = enabled }
    fun toggleUploads(enabled: Boolean) { _enableUploads.value = enabled }
    fun toggleEncryptedLocalStorage(enabled: Boolean) { _encryptedLocalStorage.value = enabled }
    fun toggleThirdPartyCookies(enabled: Boolean) {
        _thirdPartyCookies.value = enabled
        _blockThirdPartyCookies.value = !enabled
        browserSettingsPrefs.edit().putBoolean("third_party_cookies_enabled", enabled).apply()
    }
    fun toggleBlockThirdPartyCookies(enabled: Boolean) {
        _blockThirdPartyCookies.value = enabled
        _thirdPartyCookies.value = !enabled
        browserSettingsPrefs.edit().putBoolean("third_party_cookies_enabled", !enabled).apply()
    }
    fun toggleStrictDecentralizedMode(enabled: Boolean) { _strictDecentralizedMode.value = enabled }
    fun toggleSendDntHeaders(enabled: Boolean) { _sendDntHeaders.value = enabled }
    fun toggleIncognitoMode(enabled: Boolean) { _incognitoMode.value = enabled }
    fun toggleDesktopMode(enabled: Boolean) {
        _desktopModeEnabled.value = enabled
        browserSettingsPrefs.edit().putBoolean("desktop_mode_enabled", enabled).apply()
    }
    fun togglePullToRefresh(enabled: Boolean) {
        _enablePullToRefresh.value = enabled
        browserSettingsPrefs.edit().putBoolean("pull_to_refresh_enabled", enabled).apply()
    }

    fun toggleBackgroundPlayback(enabled: Boolean) {
        _backgroundPlaybackEnabled.value = enabled
        browserSettingsPrefs.edit().putBoolean("background_playback_enabled", enabled).apply()
    }
    fun toggleHttpsOnlyMode(enabled: Boolean) { _httpsOnlyMode.value = enabled }
    fun toggleWebAuth(enabled: Boolean) {
        com.example.security.CredentialSettingsStore.setWebAuthEnabled(getApplication(), enabled)
    }
    fun toggleOfferToSavePasswords(enabled: Boolean) {
        com.example.security.CredentialSettingsStore.setOfferToSavePasswords(getApplication(), enabled)
    }
    fun toggleAutoCreatePasskey(enabled: Boolean) {
        com.example.security.CredentialSettingsStore.setAutoCreatePasskeyEnabled(getApplication(), enabled)
    }
    fun toggleAllowPasskeyUpgrade(enabled: Boolean) {
        com.example.security.CredentialSettingsStore.setAllowPasskeyUpgradeEnabled(getApplication(), enabled)
    }
    fun toggleAutoSignIn(enabled: Boolean) {
        com.example.security.CredentialSettingsStore.setAutoSignInEnabled(getApplication(), enabled)
    }
    fun togglePasswordAlerts(enabled: Boolean) {
        com.example.security.CredentialSettingsStore.setPasswordAlertsEnabled(getApplication(), enabled)
        if (enabled) {
            checkSavedPasswordsForBreaches(notifyOnNewBreach = true, userInitiated = true)
        }
    }
    fun setShowWebAuthnRpIdDialog(show: Boolean) { _showWebAuthnRpIdDialog.value = show }

    fun checkSavedPasswordsForBreaches(
        notifyOnNewBreach: Boolean = true,
        userInitiated: Boolean = true
    ) {
        viewModelScope.launch {
            val allCreds = runCatching { passwordVaultRepository.getAllList() }.getOrDefault(emptyList())
            val summary = com.example.security.PasswordBreachMonitor.auditVaultCredentials(
                context = getApplication(),
                credentials = allCreds,
                repository = passwordVaultRepository,
                notifyOnNewBreach = notifyOnNewBreach
            )
            if (userInitiated) {
                val foundCount = summary.breachedMap.size
                _statusMessage.value = when {
                    summary.checkedCount == 0 -> "No saved passwords to check"
                    foundCount > 0 -> "Password alert: $foundCount saved password(s) found in online breaches"
                    summary.networkErrors > 0 -> "Breach check incomplete (${summary.networkErrors} network timeout)"
                    else -> "All ${summary.checkedCount} saved password(s) checked — 0 breaches found"
                }
            } else if (summary.newlyNotifiedCount > 0) {
                _statusMessage.value = "Password alert: ${summary.newlyNotifiedCount} saved password(s) found online"
            }
        }
    }

    suspend fun getMatchingVaultCredentials(url: String): List<com.example.data.VaultCredentialEntity> {
        return try {
            passwordVaultRepository.getMatchingCredentialsForUrl(url)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun decryptVaultPassword(entity: com.example.data.VaultCredentialEntity): String? {
        return passwordVaultRepository.decryptPassword(entity)
    }

    fun saveVaultPassword(
        url: String,
        siteName: String,
        username: String,
        rawPassword: String,
        notes: String = "",
        onDone: ((Result<com.example.data.VaultCredentialEntity>) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val res = runCatching {
                passwordVaultRepository.savePasswordCredential(
                    url = url,
                    siteName = siteName,
                    username = username,
                    rawPassword = rawPassword,
                    notes = notes
                )
            }
            if (res.isSuccess) {
                val saved = res.getOrNull()
                val host = saved?.host ?: ""
                if (saved != null) {
                    com.example.security.CredentialSettingsStore.removeCredentialBreachState(getApplication(), saved.id)
                }
                _statusMessage.value = "Login encrypted & saved for $host"
                if (passwordAlertsEnabled.value) {
                    checkSavedPasswordsForBreaches(notifyOnNewBreach = true, userInitiated = false)
                }
            } else {
                _statusMessage.value = "Failed to save login: ${res.exceptionOrNull()?.message ?: "Unknown error"}"
            }
            onDone?.invoke(res)
        }
    }

    fun updateVaultCredential(
        id: String,
        siteName: String,
        originUrl: String,
        username: String,
        newRawPassword: String?,
        notes: String,
        onDone: ((Boolean) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val updated = runCatching {
                passwordVaultRepository.updateCredential(
                    id = id,
                    siteName = siteName,
                    originUrl = originUrl,
                    username = username,
                    newRawPassword = newRawPassword,
                    notes = notes
                )
            }.getOrNull()
            if (updated != null) {
                if (!newRawPassword.isNullOrBlank()) {
                    com.example.security.CredentialSettingsStore.removeCredentialBreachState(getApplication(), updated.id)
                    if (passwordAlertsEnabled.value) {
                        checkSavedPasswordsForBreaches(notifyOnNewBreach = true, userInitiated = false)
                    }
                }
                _statusMessage.value = "Saved login updated for ${updated.host}"
                onDone?.invoke(true)
            } else {
                _statusMessage.value = "Could not update credential"
                onDone?.invoke(false)
            }
        }
    }

    suspend fun saveAuthenticatorSecretSuspend(
        accountTitle: String,
        rawBase32Secret: String,
        type: com.example.security.OtpAuthType,
        siteUrl: String? = null
    ): Result<com.example.security.AuthenticatorAccount> {
        return runCatching {
            val added = authenticatorRepository.addManualSuspend(
                issuer = accountTitle,
                accountName = "",
                rawBase32Secret = rawBase32Secret,
                type = type,
                algorithm = com.example.security.OtpHashAlgorithm.SHA1,
                digits = 6,
                periodSeconds = 30,
                siteUrl = siteUrl
            )
            _statusMessage.value = "2FA key saved for ${added.issuer}"
            added
        }
    }

    fun importOtpAuthUri(rawUri: String, siteUrl: String? = null) {
        viewModelScope.launch {
            runCatching {
                authenticatorRepository.addFromOtpAuthUriSuspend(rawUri = rawUri, siteUrl = siteUrl)
            }.onSuccess { added ->
                _statusMessage.value = "Added 2FA Authenticator key for ${added.issuer}"
                setShowPasswordVaultSheet(true)
            }.onFailure { err ->
                _statusMessage.value = "Invalid 2FA key link: ${err.message}"
            }
        }
    }

    fun incrementAuthenticatorHotp(id: String, label: String) {
        viewModelScope.launch {
            runCatching {
                authenticatorRepository.incrementHotpCounterSuspend(id)
            }.onSuccess { modified ->
                if (modified != null) {
                    _statusMessage.value = "Generated next HOTP counter (#${modified.counter}) for $label"
                }
            }
        }
    }

    fun deleteAuthenticatorAccount(id: String, label: String) {
        viewModelScope.launch {
            runCatching {
                authenticatorRepository.deleteAccountSuspend(id)
            }.onSuccess {
                _statusMessage.value = "Removed 2FA key for $label"
            }
        }
    }

    fun deleteVaultCredential(id: String) {
        viewModelScope.launch {
            passwordVaultRepository.deleteCredential(id)
            com.example.security.CredentialSettingsStore.removeCredentialBreachState(getApplication(), id)
            _statusMessage.value = "Credential removed from vault"
        }
    }

    fun recordPasskeyCredential(url: String, rpId: String, username: String, siteName: String = "") {
        viewModelScope.launch {
            runCatching {
                passwordVaultRepository.recordPasskeyCredential(
                    url = url,
                    rpId = rpId,
                    username = username,
                    siteName = siteName
                )
            }
        }
    }

    fun markVaultCredentialUsed(id: String) {
        viewModelScope.launch {
            runCatching { passwordVaultRepository.markUsed(id) }
        }
    }
    fun setSearchEngine(engine: SearchEngine) {
        _searchEngine.value = engine
        browserSettingsPrefs.edit().putString("default_search_engine", engine.name).apply()
    }

    // In-App Sideload Update Zone & Installer State
    private val updateManager by lazy { AppUpdateManager.getInstance() }
    private val updatePrefs by lazy {
        getApplication<Application>().getSharedPreferences("kaspa_update_prefs", android.content.Context.MODE_PRIVATE)
    }

    private val _updateStatus = MutableStateFlow<UpdateStatus>(UpdateStatus.Idle)
    val updateStatus: StateFlow<UpdateStatus> = _updateStatus.asStateFlow()

    private val _isAutoCheckUpdatesEnabled = MutableStateFlow(
        updatePrefs.getBoolean("auto_check_updates_enabled", true)
    )
    val isAutoCheckUpdatesEnabled: StateFlow<Boolean> = _isAutoCheckUpdatesEnabled.asStateFlow()

    private val _customUpdateManifestUrl = MutableStateFlow(
        updatePrefs.getString("custom_manifest_url", "") ?: ""
    )
    val customUpdateManifestUrl: StateFlow<String> = _customUpdateManifestUrl.asStateFlow()

    private val _showUpdateAvailableDialog = MutableStateFlow(false)
    val showUpdateAvailableDialog: StateFlow<Boolean> = _showUpdateAvailableDialog.asStateFlow()

    fun checkForUpdates(isUserInitiated: Boolean = true) {
        viewModelScope.launch {
            _updateStatus.value = UpdateStatus.Checking
            val result = updateManager.checkForUpdates(
                context = getApplication(),
                customEndpoint = _customUpdateManifestUrl.value.takeIf { it.isNotBlank() }
            )
            result.onSuccess { info ->
                if (info.isUpdateAvailable) {
                    _updateStatus.value = UpdateStatus.Available(info)
                    _showUpdateAvailableDialog.value = true
                    _statusMessage.value = "New update available: v${info.latestVersionName}"
                } else {
                    _updateStatus.value = UpdateStatus.UpToDate(info.currentVersionName)
                    if (isUserInitiated) {
                        _statusMessage.value = "You are on the latest version (v${info.currentVersionName})"
                    }
                }
            }.onFailure { e ->
                if (isUserInitiated) {
                    _updateStatus.value = UpdateStatus.Error(e.message ?: "Failed to check for updates")
                    _statusMessage.value = "Update check failed: ${e.message}"
                } else {
                    // Suppress error state for automatic checks on startup to avoid intrusive "Network Error" when connection is warming up
                    _updateStatus.value = UpdateStatus.Idle
                }
            }
        }
    }

    fun downloadAndInstallUpdate(context: android.content.Context) {
        val current = _updateStatus.value
        val updateInfo = when (current) {
            is UpdateStatus.Available -> current.updateInfo
            is UpdateStatus.ReadyToInstall -> current.updateInfo
            is UpdateStatus.Downloading -> current.updateInfo
            else -> return
        }

        viewModelScope.launch {
            _updateStatus.value = UpdateStatus.Downloading(0, 0, updateInfo.apkSizeBytes, updateInfo)
            val result = updateManager.downloadApk(
                context = context,
                updateInfo = updateInfo,
                onProgress = { percent, downloaded, total ->
                    _updateStatus.value = UpdateStatus.Downloading(percent, downloaded, total, updateInfo)
                }
            )

            result.onSuccess { apkFile ->
                _updateStatus.value = UpdateStatus.ReadyToInstall(apkFile, updateInfo)
                _statusMessage.value = "Update downloaded! Launching Android package installer..."
                installReadyApk(context)
            }.onFailure { err ->
                _updateStatus.value = UpdateStatus.Error(err.message ?: "Download failed")
                _statusMessage.value = "Download failed: ${err.message}"
            }
        }
    }

    fun installReadyApk(context: android.content.Context) {
        val current = _updateStatus.value
        if (current is UpdateStatus.ReadyToInstall) {
            val installResult = updateManager.installApk(context, current.apkFile)
            installResult.onSuccess {
                _statusMessage.value = "Package installer launched"
                // Store the successfully installed release tag name so we don't nag the user again after update
                val prefs = context.getSharedPreferences("kaspa_update_prefs", android.content.Context.MODE_PRIVATE)
                prefs.edit().putString("last_installed_release_tag", current.updateInfo.latestVersionName).apply()
            }.onFailure { err ->
                _statusMessage.value = "Install notice: ${err.message}"
            }
        }
    }

    fun toggleAutoCheckUpdates(enabled: Boolean) {
        _isAutoCheckUpdatesEnabled.value = enabled
        updatePrefs.edit().putBoolean("auto_check_updates_enabled", enabled).apply()
    }

    fun setCustomUpdateManifestUrl(url: String) {
        _customUpdateManifestUrl.value = url
        updatePrefs.edit().putString("custom_manifest_url", url).apply()
    }

    fun dismissUpdateDialog() {
        _showUpdateAvailableDialog.value = false
    }

    fun forceShowUpdateDialog() {
        val current = _updateStatus.value
        val info = when (current) {
            is UpdateStatus.Available -> current.updateInfo
            is UpdateStatus.ReadyToInstall -> current.updateInfo
            is UpdateStatus.Downloading -> current.updateInfo
            else -> com.example.model.AppUpdateInfo(
                latestVersionName = "1.0.1",
                latestVersionCode = 2,
                currentVersionName = com.example.BuildConfig.VERSION_NAME,
                currentVersionCode = 1,
                isUpdateAvailable = true,
                releaseTitle = "KaspaBrowser Official Release v1.0.1",
                releaseNotes = "• Official GitHub Release build\n• In-app sideload engine updates\n• BlockDAG Testnet 10 synchronization\n• Performance and security enhancements",
                releaseDate = "October 06, 2026",
                downloadUrl = "https://github.com/Curious-being99/Kaspa-browser-/releases/latest/download/KaspaBrowser-release-signed.apk",
                apkSizeBytes = 29_884_416L,
                apkSizeFormatted = "28.5 MB",
                sha256Checksum = null
            )
        }
        _updateStatus.value = UpdateStatus.Available(info)
        _showUpdateAvailableDialog.value = true
    }

    fun addToHistory(url: String, title: String) {
        if (url.startsWith("about:") || url.startsWith("data:") || _incognitoMode.value) return
        viewModelScope.launch {
            database.historyDao().insert(HistoryEntity(url = url, title = title))
        }
    }

    fun toggleBookmark(url: String, title: String) {
        viewModelScope.launch {
            val isBookmarked = database.bookmarkDao().isBookmarked(url)
            if (isBookmarked) {
                database.bookmarkDao().delete(BookmarkEntity(url, title))
            } else {
                database.bookmarkDao().insert(BookmarkEntity(url, title))
            }
        }
    }

    suspend fun isBookmarked(url: String): Boolean {
        return database.bookmarkDao().isBookmarked(url)
    }

    fun deleteHistoryItem(id: Int) {
        viewModelScope.launch {
            database.historyDao().delete(id)
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            database.historyDao().clearAll()
        }
    }

    fun logBlockedTracker(domainOrUrl: String) {
        viewModelScope.launch(Dispatchers.Default) {
            _blockedTrackersCount.value += 1
            val current = _blockedTrackerLogs.value
            if (current.firstOrNull() != domainOrUrl) {
                _blockedTrackerLogs.value = (listOf(domainOrUrl) + current).take(50)
            }
        }
    }

    fun clearBlockedTrackerLogs() {
        _blockedTrackersCount.value = 0
        _blockedTrackerLogs.value = emptyList()
    }

    init {
        // Initialize uBlock Engine with rules and local cache
        UBlockEngine.init(getApplication())

        // Delete any legacy mock accounts so user has clean slate
        viewModelScope.launch(Dispatchers.IO) {
            try {
                database.accountDao().deleteLegacyMockAccounts()
                database.domainDao().deleteLegacyMockDomains()
                val allAccounts = database.accountDao().getAllAccountsList()
                if (allAccounts.isNotEmpty()) {
                    // Never silently restore an account after sign-out. Account selection
                    // must be an explicit user action when no wallet is active.
                    for (acc in allAccounts) {
                        val cleanHandle = if (acc.handle.contains(".k") || acc.handle.startsWith("@kas")) {
                            "Kaspa Account (${acc.kaspaAddress.takeLast(6)})"
                        } else {
                            acc.handle
                        }

                        if (!CryptoUtils.isAnyValidKaspaAddress(acc.kaspaAddress) || acc.zkProofJson.isNullOrBlank() || cleanHandle != acc.handle) {
                            // Rebuild native wallet identity from the existing locally stored seed.
                            // Account identity never depends on external account metadata.
                            val existingNetworkPrefix = if (acc.kaspaAddress.startsWith("kaspa:", ignoreCase = true)) "kaspa" else "kaspatest"
                            val pBytes = runCatching { loadStoredPassphraseBytes(acc) }.getOrNull() ?: continue
                            try {
                                val expectedPub = acc.publicKeyHex.trim().removePrefix("0x").removePrefix("0X").lowercase()
                                val refreshedAcc = CryptoUtils.deriveDecentralizedAccount(
                                    customHandle = cleanHandle,
                                    seedMnemonic = acc.seedPhrase,
                                    networkPrefix = existingNetworkPrefix,
                                    passphraseBytes = pBytes,
                                    accountType = acc.accountType
                                ).copy(
                                    isActive = acc.isActive,
                                    createdAt = acc.createdAt,
                                    accountType = acc.accountType
                                )
                                if (expectedPub.matches(Regex("[0-9a-f]{64}")) && !refreshedAcc.publicKeyHex.equals(expectedPub, ignoreCase = true)) {
                                    // Wallet uses a BIP-39 passphrase that is not unlocked on this device; never overwrite its identity.
                                    continue
                                }
                                database.accountDao().insertAccount(refreshedAcc)
                            } finally {
                                pBytes.fill(0)
                            }
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        // Keep Kaspa Wallet synced with active account on Testnet 10
        viewModelScope.launch {
            activeAccount.collect { account ->
                _activeAccountLegacyWarning.value = account?.let {
                    CryptoUtils.legacyWalletWarning(
                        storedSeed = it.seedPhrase,
                        createdAt = it.createdAt,
                        accountType = it.accountType
                    )
                }
                val testnetAddr = getTestnetAddressForAccount(account)
                if (testnetAddr.isNotBlank()) {
                    refreshKaspaWallet(testnetAddr)
                    refreshKcc20Tokens()
                }
            }
        }

        // Initial automatic check for updates on startup
        viewModelScope.launch {
            if (_isAutoCheckUpdatesEnabled.value) {
                delay(2000)
                checkForUpdates(isUserInitiated = false)
            }
        }

        // Automatic Background Theme Cycler (rotates photo themes every 30 seconds)
        viewModelScope.launch {
            while (isActive) {
                delay(30000L) // 30 seconds
                if (_isAutoRotatePhotoTheme.value) {
                    cyclePhotoTheme()
                }
            }
        }

        // Initial news feed refresh on startup to populate feeds immediately
        viewModelScope.launch {
            delay(300)
            refreshNewsFeeds()
        }

        // Real-time background endpoint polling for KCC-20 tokens & transactions every 15 seconds without user notice
        viewModelScope.launch {
            while (isActive) {
                delay(15000L) // 15 seconds
                try {
                    refreshKcc20Tokens()
                } catch (_: Exception) {}
            }
        }

        // Cold-start restoration of browser session and tabs BEFORE initial navigation
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val session = database.browserSessionDao().getSession()
                if (session != null) {
                    if (session.onboardingCompleted) {
                        _onboardingCompleted.value = true
                        savedStateHandle["onboarding_completed"] = true
                    }
                }
                val tabs = database.browserTabDao().getAllTabsList()
                if (tabs.isEmpty()) {
                    if (!explicitIntentUrlHandled) {
                        val newId = java.util.UUID.randomUUID().toString()
                        val initialTab = BrowserTabEntity(id = newId, url = "", title = "Home", lastAccessed = System.currentTimeMillis())
                        database.browserTabDao().insert(initialTab)
                        _activeTabId.value = newId
                        savedStateHandle["active_tab_id"] = newId
                        BrowserStateLog.restore("Cold-start: no existing tabs, created initial home tab $newId")
                    }
                } else {
                    if (explicitIntentUrlHandled) {
                        BrowserStateLog.restore("Cold-start: preserved explicit intent URL priority over ${tabs.size} persisted tabs")
                    } else {
                        val targetTab = if (!session?.activeTabId.isNullOrBlank()) {
                            tabs.find { it.id == session.activeTabId } ?: tabs.maxByOrNull { it.lastAccessed } ?: tabs.first()
                        } else {
                            tabs.maxByOrNull { it.lastAccessed } ?: tabs.first()
                        }

                        // Normalize external tabs so they don't linger with one-off behavior across sessions
                        tabs.filter { it.isExternal }.forEach {
                            database.browserTabDao().insert(it.copy(isExternal = false))
                        }

                        val shouldStartOnHome = targetTab.url.isBlank()

                        if (shouldStartOnHome) {
                            val resolvedHomeId = tabs.find { it.url.isBlank() }?.id ?: run {
                                val newId = java.util.UUID.randomUUID().toString()
                                val freshHomeTab = BrowserTabEntity(
                                    id = newId,
                                    url = "",
                                    title = "Home",
                                    tabOrder = (tabs.maxOfOrNull { it.tabOrder } ?: 0) + 1,
                                    lastAccessed = System.currentTimeMillis()
                                )
                                database.browserTabDao().insert(freshHomeTab)
                                newId
                            }
                            _navigationSessionId.value = _navigationSessionId.value + 1
                            _urlInput.value = ""
                            _currentResource.value = null
                            _statusMessage.value = null
                            _isLoading.value = false
                            _activeTabId.value = resolvedHomeId
                            savedStateHandle["active_tab_id"] = resolvedHomeId
                            savedStateHandle["active_tab_url"] = ""
                            savedStateHandle["active_tab_title"] = "Home"
                            BrowserStateLog.restore("Cold-start: started on Home screen, preserved ${tabs.size} tabs")
                        } else {
                            if (targetTab.url.isNotBlank()) {
                                _urlInput.value = targetTab.url
                                val isHttp = targetTab.url.startsWith("http://", ignoreCase = true) || targetTab.url.startsWith("https://", ignoreCase = true)
                                if (isHttp) {
                                    if (_currentResource.value?.url != targetTab.url) {
                                        val host = try { java.net.URI(targetTab.url).host ?: targetTab.url } catch (_: Exception) { targetTab.url }
                                        _currentResource.value = ResolvedResource(
                                            url = targetTab.url,
                                            resolvedProtocol = NetworkProtocol.CENTRALIZED_HTTP,
                                            cid = com.example.network.CryptoUtils.generateCid(targetTab.url),
                                            title = if (targetTab.title.isNotBlank()) targetTab.title else host,
                                            content = "",
                                            contentType = "text/html",
                                            sizeBytes = 0L,
                                            latencyMs = 15L,
                                            centralizedUrl = targetTab.url,
                                            centralizedLatencyMs = 15L,
                                            centralizedIp = "Direct High-Speed Stack",
                                            verificationStatus = VerificationStatus.UNVERIFIED,
                                            cryptographicHash = com.example.network.CryptoUtils.sha256(targetTab.url),
                                            routedVia = "Direct High-Speed Web Stack: $host"
                                        )
                                    }
                                    _isLoading.value = false
                                } else {
                                    resolveUrl(targetTab.url)
                                }
                            }
                            _activeTabId.value = targetTab.id
                            savedStateHandle["active_tab_id"] = targetTab.id
                            BrowserStateLog.restore("Cold-start: restored ${tabs.size} tabs, active tab: ${targetTab.id} (url: ${targetTab.url})")
                        }
                    }
                }
            } catch (e: Exception) {
                android.util.Log.w("DecentralViewModel", "Notice restoring browser tabs: ${e.message}")
            }
        }

        // Initialize and persist latest news cache so it catches naturally and never resets
        // Removed placeholder initialization per user request

        // Periodic background news fetcher every 3 minutes so news continuously updates
        viewModelScope.launch {
            while (isActive) {
                kotlinx.coroutines.delay(3 * 60_000L)
                refreshNewsFeeds()
            }
        }
    }

    fun refreshKaspaWallet(address: String? = null) {
        val targetAddress = address ?: testnetAddress.value.ifBlank { activeAccount.value?.let { getTestnetAddressForAccount(it) } } ?: return
        if (targetAddress.isBlank()) return
        val currentNet = _selectedNetwork.value
        viewModelScope.launch {
            _kaspaWalletState.value = _kaspaWalletState.value.copy(isLoading = true)
            if (isEvmNetwork(currentNet)) {
                val localEntities = try {
                    database.transactionDao().getTransactionsForNetwork(currentNet)
                } catch (_: Exception) {
                    emptyList()
                }
                val localTxItems = localEntities.map { entity ->
                    KaspaTransactionItem(
                        txId = entity.txId,
                        blockTime = entity.blockTime,
                        amountKas = entity.amountKas,
                        type = entity.type,
                        isAccepted = entity.isAccepted,
                        feeKas = entity.feeKas,
                        counterpartyAddress = entity.counterpartyAddress
                    )
                }
                try {
                    val chainId = getEvmChainIdForNetwork(currentNet)
                    val net = com.example.dapp.EvmWalletEngine.network(chainId)
                    val params = org.json.JSONArray().put(targetAddress).put("latest")
                    val resp = withContext(Dispatchers.IO) { com.example.dapp.EvmWalletEngine.rpc(net, "eth_getBalance", params) }
                    val resultHex = resp?.optString("result", "0x0") ?: "0x0"
                    val cleanHex = resultHex.removePrefix("0x").ifBlank { "0" }
                    val balanceWei = java.math.BigInteger(cleanHex, 16)
                    val balanceTokens = balanceWei.toDouble() / 1e18
                    _kaspaWalletState.value = _kaspaWalletState.value.copy(
                        isLoading = false,
                        kaspaAddress = targetAddress,
                        balanceKas = balanceTokens,
                        balanceSompis = (balanceTokens * 100_000_000).toLong(),
                        networkStatus = currentNet,
                        recentTransactions = localTxItems,
                        statusNotice = null
                    )
                } catch (_: Exception) {
                    _kaspaWalletState.value = _kaspaWalletState.value.copy(
                        isLoading = false,
                        kaspaAddress = targetAddress,
                        networkStatus = currentNet,
                        recentTransactions = localTxItems
                    )
                }
                return@launch
            }

            val updated = try {
                kaspaWalletService.fetchWalletState(targetAddress, _selectedNetwork.value)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _kaspaWalletState.value = _kaspaWalletState.value.copy(
                    isLoading = false,
                    statusNotice = "Unable to refresh wallet balance. Check your connection and try again."
                )
                return@launch
            }

            // Query local stored transactions to ensure recently broadcasted sent transactions are preserved
            val localEntities = try {
                database.transactionDao().getTransactionsForNetwork(_selectedNetwork.value)
            } catch (_: Exception) {
                emptyList()
            }
            val localTxItems = localEntities.map { entity ->
                KaspaTransactionItem(
                    txId = entity.txId,
                    blockTime = entity.blockTime,
                    amountKas = entity.amountKas,
                    type = entity.type,
                    isAccepted = entity.isAccepted,
                    feeKas = entity.feeKas,
                    counterpartyAddress = entity.counterpartyAddress
                )
            }
            
            // Preserve locally recorded SENT type when the API returns the same txId with
            // incomplete or incorrectly classified input details. Remote confirmation metadata
            // may update the local item, but must not turn a known outgoing tx into RECEIVED.
            val localById = localTxItems.associateBy { it.txId }
            val remoteMap = updated.recentTransactions.associateBy { it.txId }
            val mergedById = linkedMapOf<String, KaspaTransactionItem>()
            for (remoteTx in updated.recentTransactions) {
                val localTx = localById[remoteTx.txId]
                mergedById[remoteTx.txId] = if (localTx?.type == "SENT" && remoteTx.type != "SENT") {
                    localTx.copy(isAccepted = remoteTx.isAccepted)
                } else {
                    remoteTx
                }
            }
            for (localTx in localTxItems) {
                if (!mergedById.containsKey(localTx.txId)) mergedById[localTx.txId] = localTx
            }
            val mergedList = mergedById.values.sortedByDescending { it.blockTime }

            // A just-broadcast SENT tx can appear in Room before the address API's
            // history catches up. While any locally persisted outgoing tx is absent
            // from the remote history, retain the already-adjusted displayed balance.
            // This avoids immediately restoring the pre-send balance on refresh. Once
            // the API reports the tx, the authoritative API balance is used again.
            // Use the latest successful remote snapshot as the balance source.
            // Local transaction history is merged for display, not used to pin balances.
            val safeBalanceSompis = updated.balanceSompis
            val safeBalanceKas = safeBalanceSompis / 100_000_000.0
            val safeBalanceUsd = safeBalanceKas * updated.priceUsd

            _kaspaWalletState.value = updated.copy(
                kaspaAddress = targetAddress,
                balanceSompis = safeBalanceSompis,
                balanceKas = safeBalanceKas,
                balanceUsd = safeBalanceUsd,
                recentTransactions = mergedList,
                networkStatus = _selectedNetwork.value
            )
        }
        refreshNetworkFeeCondition()
    }

    fun clearWalletStatusNotice() {
        _kaspaWalletState.value = _kaspaWalletState.value.copy(
            statusNotice = null,
            lastBroadcastTxId = null
        )
    }

    fun refreshNetworkFeeCondition() {
        viewModelScope.launch {
            _isFetchingFeeCondition.value = true
            try {
                val net = _selectedNetwork.value
                val isTestnet = !net.contains("Mainnet", ignoreCase = true)
                val cond = kaspaWalletService.fetchNetworkFeeEstimate(isTestnet = isTestnet)
                _networkFeeCondition.value = cond
            } catch (_: Exception) {}
            finally {
                _isFetchingFeeCondition.value = false
            }
        }
    }


    fun refreshKcc20Tokens() {
        viewModelScope.launch {
            if (_kcc20TransferState.value.isSending) return@launch
            kcc20RefreshMutex.withLock {
                if (_kcc20TransferState.value.isSending) return@withLock
                val account = activeAccount.value ?: run {
                    _kcc20Tokens.value = emptyList()
                    _kcc20BalanceUnavailable.value = false
                    return@withLock
                }
                val network = _selectedNetwork.value
                // KCC-20 is only active on Kaspa Mainnet and Kaspa Testnet 10.
                if (isEvmNetwork(network) || network.contains("11")) {
                    _kcc20Tokens.value = emptyList()
                    _kcc20Transactions.value = emptyList()
                    _kcc20BalanceUnavailable.value = false
                    return@withLock
                }
                val isMainnet = network.contains("Mainnet", ignoreCase = true)
                val kascovNetwork = if (isMainnet) "mainnet" else "testnet-10"
                val expectedPrefix = if (isMainnet) "kaspa:" else "kaspatest:"

                val walletAddress = if (isMainnet) {
                    getMainnetAddressForAccount(account)
                } else {
                    getTestnetAddressForAccount(account)
                }
                if (walletAddress.isBlank() || !walletAddress.startsWith(expectedPrefix, ignoreCase = true)) {
                    _kcc20Tokens.value = emptyList()
                    _kcc20BalanceUnavailable.value = true
                    return@withLock
                }

                _isLoadingKcc20.value = true
                try {
                    // Query KCC-20 indexer strictly by the wallet's own address only; send nothing else.
                    val holdingsResult = com.example.network.kaspa.Kcc20IndexerClient.fetchWalletTokenHoldings(
                        walletAddress = walletAddress,
                        network = kascovNetwork,
                        context = getApplication()
                    )
                    holdingsResult.fold(
                        onSuccess = { indexedTokens ->
                            _kcc20BalanceUnavailable.value = false
                            _kcc20Tokens.value = indexedTokens
                        },
                        onFailure = {
                            _kcc20BalanceUnavailable.value = true
                            _kcc20Tokens.value = emptyList()
                        }
                    )
                } catch (_: Throwable) {
                    _kcc20BalanceUnavailable.value = true
                    _kcc20Tokens.value = emptyList()
                } finally {
                    _isLoadingKcc20.value = false
                }
                viewModelScope.launch {
                    refreshKcc20TransactionsSuspend()
                }
            }
        }
    }

    fun refreshKcc20Transactions() {
        viewModelScope.launch {
            refreshKcc20TransactionsSuspend()
        }
    }

    suspend fun refreshKcc20TransactionsSuspend() {
        kcc20HistoryMutex.withLock {
            val account = activeAccount.value ?: run {
                _kcc20Transactions.value = emptyList()
                return@withLock
            }
            val network = _selectedNetwork.value
            // Guide §1 / §6.6: KCC-20 is only active on Kaspa Mainnet and Kaspa Testnet 10.
            if (isEvmNetwork(network) || network.contains("11")) {
                _kcc20Transactions.value = emptyList()
                return@withLock
            }
            val isMainnet = network.contains("Mainnet", ignoreCase = true)
            val kascovNetwork = if (isMainnet) "mainnet" else "testnet-10"
            val expectedPrefix = if (isMainnet) "kaspa:" else "kaspatest:"
            val walletAddress = if (isMainnet) {
                getMainnetAddressForAccount(account)
            } else {
                getTestnetAddressForAccount(account)
            }
            if (walletAddress.isBlank() || !walletAddress.startsWith(expectedPrefix, ignoreCase = true)) {
                _kcc20Transactions.value = emptyList()
                return@withLock
            }

            try {
                // Fetch KCC-20 history directly from Kascov indexer by wallet address (trades + owner transfers)
                val historyResult = com.example.network.kaspa.Kcc20IndexerClient.fetchWalletHistory(
                    walletAddress = walletAddress,
                    network = kascovNetwork,
                    context = getApplication()
                )
                historyResult.getOrNull()?.let { items ->
                    if (items.isNotEmpty()) {
                        com.example.network.kaspa.Kcc20IndexerClient.refreshCatalogImageCache(kascovNetwork)
                    }
                }
                val existingForAddress = _kcc20Transactions.value.filter { item ->
                    item.fromAddress.equals(walletAddress, ignoreCase = true) ||
                        item.toAddress.equals(walletAddress, ignoreCase = true)
                }
                historyResult.onSuccess { indexedItems ->
                    val merged = LinkedHashMap<String, Kcc20TransactionHistoryItem>()
                    for (item in indexedItems) {
                        val key = "${item.txId.lowercase()}:${item.tokenContractId.lowercase()}"
                        merged[key] = item
                    }
                    // Preserve any freshly-broadcast local tx for this address if the indexer hasn't indexed it yet
                    for (localItem in existingForAddress) {
                        val key = "${localItem.txId.lowercase()}:${localItem.tokenContractId.lowercase()}"
                        if (!merged.containsKey(key)) {
                            merged[key] = localItem
                        }
                    }
                    _kcc20Transactions.value = merged.values.sortedByDescending { it.timestamp }
                }.onFailure {
                    // Retain only items belonging to the active address
                    _kcc20Transactions.value = existingForAddress.sortedByDescending { it.timestamp }
                }
            } catch (_: Exception) {
            }
        }
    }

    fun refreshTestnetWallet() {
        refreshKaspaWallet(testnetAddress.value)
        refreshKrc20Tokens()
        refreshKcc20Tokens()
        refreshKcc20Transactions()
    }

    fun refreshKrc20Tokens() {
        val address = testnetAddress.value.ifBlank { activeAccount.value?.kaspaAddress.orEmpty() }
        viewModelScope.launch {
            _isLoadingKrc20.value = true
            try {
                val pinnedTickers = krc20Service.getPinnedTickers()
                val list = mutableListOf<Krc20TokenBalance>()
                for (ticker in pinnedTickers) {
                    val tokenBal = krc20Service.getTokenBalance(address, ticker, isPinned = true)
                    list.add(tokenBal)
                }
                _pinnedTokens.value = list
            } catch (_: Exception) {
            } finally {
                _isLoadingKrc20.value = false
            }
        }
    }

    fun togglePinToken(tick: String) {
        val isCurrentlyPinned = _pinnedTokens.value.any { it.tick.equals(tick, ignoreCase = true) && it.isPinned }
        krc20Service.setPinned(tick, !isCurrentlyPinned)
        refreshKrc20Tokens()
    }

    fun importAndPinToken(query: String, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val upper = query.trim().uppercase()
            if (upper.isBlank()) {
                onResult(false, "Token ticker or ID cannot be empty")
                return@launch
            }
            try {
                val result = krc20Service.fetchTokenMetadata(upper)
                if (result.isSuccess) {
                    val meta = result.getOrThrow()
                    krc20Service.setPinned(meta.tick, true)
                    refreshKrc20Tokens()
                    onResult(true, "Successfully pinned ${meta.tick} (Token ID: ${meta.tokenId.take(12)}...)")
                } else {
                    onResult(false, "Could not find KRC-20 token for '$query'")
                }
            } catch (e: Exception) {
                onResult(false, e.message ?: "Failed to import token")
            }
        }
    }

    fun recordAndPinToken(
        tick: String,
        op: String,
        amount: Double,
        txId: String,
        rawJson: String
    ) {
        viewModelScope.launch {
            val upper = tick.uppercase().trim()
            val meta = krc20Service.fetchTokenMetadata(upper).getOrNull()
            val tokenId = meta?.tokenId ?: ""
            val tx = Krc20TokenTransaction(
                txId = txId,
                tokenId = tokenId,
                tick = upper,
                op = op.uppercase(),
                amount = amount,
                amountRaw = (amount * 100_000_000).toLong().toString(),
                fromAddress = activeAccount.value?.kaspaAddress.orEmpty(),
                toAddress = "",
                timestamp = System.currentTimeMillis(),
                status = "ACCEPTED",
                feeKas = 0.0001,
                rawJson = rawJson
            )
            krc20Service.recordTransaction(tx)
            krc20Service.setPinned(upper, true)
            triggerPostSwapRefresh()
        }
    }

    fun buyBondingCurveToken(
        tick: String,
        batches: Int = 1,
        onResult: (Boolean, String, String?) -> Unit
    ) {
        // Fail closed: the current path does not obtain a protocol-verified quote or
        // construct the required commit/reveal transaction. A self-payment is not a purchase.
        onResult(
            false,
            "Bonding-curve purchases are temporarily paused for security. No KAS was sent.",
            null
        )
    }

    fun calculateFeeBreakdown(
        amountKas: Double,
        sompiPerMass: Long = _networkFeeCondition.value.normalFeerate
    ): KaspaTransactionEngine.FeeCalculationBreakdown {
        return KaspaTransactionEngine.calculateFeeBreakdown(
            amountKas = amountKas,
            inputsCount = maxOf(1, _kaspaWalletState.value.utxosCount),
            outputsCount = 2,
            sompiPerMass = sompiPerMass
        )
    }

    fun calculateFeeRangeBreakdown(
        amountKas: Double
    ): KaspaTransactionEngine.FeeRangeCalculationBreakdown {
        return KaspaTransactionEngine.calculateFeeRangeBreakdown(
            amountKas = amountKas,
            inputsCount = maxOf(1, _kaspaWalletState.value.utxosCount),
            outputsCount = 2,
            networkCondition = _networkFeeCondition.value
        )
    }

    /**
     * Executes an authentic L1 KCC-20 covenant transfer on the selected network per `/kcc20-Guide.md`:
     * 1. Validates token identity strictly by 32-byte `contractId` (covenant ID), decimals, and recipient network prefix (§6.6).
     * 2. Fetches and verifies live cells against the Kaspa node (`Kcc20CellVerifier` §2.3 checks 1–6).
     * 3. Plans minimal-input transfer via [KbKcc20StandardAssembler] (supports both 4,031B Reference max 3/3 and 11,458B KB max 10/10).
     * 4. Builds a **Version 1** transaction (`sigOpCount = 0`, measured `computeBudget`, 0.2 KAS per cell output >= 0.08 KAS floor).
     * 5. Selects unbound plain P2PK UTXOs (`covenantId == null`), prices fees by hand on `max(compute, ceil(transient * 0.5))`,
     *    enforces rusty-kaspa v2.1.0 limits (`compute <= 500k`, `storage <= 500k`, `transient <= 1M`), and verifies all Schnorr sigs locally.
     * 6. Submits with §4.5 `computeBudget` retry-walk (without re-signing) if script units exceed initial committed allowance.
     */
    suspend fun executeKcc20Transfer(
        contractId: String,
        decimals: Int,
        ticker: String,
        recipientAddress: String,
        amountDisplay: BigDecimal,
        uiContext: Context? = null,
        onProgress: (String) -> Unit = {}
    ): Result<String> = withContext(Dispatchers.IO) {
        val account = activeAccount.value
            ?: return@withContext Result.failure(IllegalStateException("No active wallet account found"))
        val cleanContractId = contractId.trim().lowercase().removePrefix("0x")
        if (!cleanContractId.matches(Regex("[0-9a-f]{64}"))) {
            return@withContext Result.failure(IllegalArgumentException("KCC-20 transfer requires a 32-byte hex covenant ID"))
        }
        val currentNet = _selectedNetwork.value
        if (isEvmNetwork(currentNet) || currentNet.contains("11")) {
            return@withContext Result.failure(
                IllegalStateException("KCC-20 is only supported on Kaspa Mainnet and Kaspa Testnet 10 (selected: $currentNet).")
            )
        }
        val isMainnet = currentNet.contains("Mainnet", ignoreCase = true)
        val expectedPrefix = if (isMainnet) "kaspa" else "kaspatest"
        val cleanRecipient = recipientAddress.trim()

        if (!cleanRecipient.startsWith("$expectedPrefix:", ignoreCase = true) || cleanRecipient.length < 40) {
            return@withContext Result.failure(IllegalArgumentException("Recipient must be a valid $currentNet address ($expectedPrefix:q...)"))
        }

        // 1. Decode recipient 32-byte public key / script hash from Kaspa address
        val recipientPubkey32 = try {
            CryptoUtils.extractPublicKeyFromAddress(cleanRecipient) ?: run {
                val scriptPubKey = KaspaTransactionEngine.decodeAddressToScriptPublicKey(cleanRecipient)
                val scriptHex = scriptPubKey.script
                val hexPayload = when {
                    scriptHex.startsWith("20") && scriptHex.length >= 66 -> scriptHex.substring(2, 66)
                    scriptHex.startsWith("aa20") && scriptHex.length >= 68 -> scriptHex.substring(4, 68)
                    else -> scriptHex.takeLast(64)
                }
                KbKcc20ScriptCodec.hexToBytes(hexPayload)
            }
        } catch (e: Exception) {
            return@withContext Result.failure(IllegalArgumentException("Invalid Kaspa recipient address: ${e.message}"))
        }
        require(recipientPubkey32.size == 32) { "Decoded recipient key must be 32 bytes" }

        // 2. Derive wallet public identity from short-lived zeroized seed/passphrase buffers (§6.6)
        val identity = withVerifiedPassphraseBytes(account, expectedPrefix) { pBytes ->
            CryptoUtils.withDecryptedSeedBytesForSigning(account = account) { mBytes ->
                CryptoUtils.deriveKaspaPublicIdentity(
                    mnemonicBytes = mBytes,
                    passphraseBytes = pBytes,
                    prefix = expectedPrefix
                )
            }
        }.getOrElse { err ->
            return@withContext Result.failure(
                IllegalStateException(err.message ?: "Failed to derive wallet identity for KCC-20 transfer", err)
            )
        }

        try {
            if (!identity.kaspaAddress.startsWith("$expectedPrefix:", ignoreCase = true)) {
                return@withContext Result.failure(IllegalStateException("Wallet address prefix mismatch for $currentNet"))
            }

            // 3. Exact integer base units (§8: no floating-point precision loss)
            val safeDecimals = decimals.coerceIn(0, 18)
            val baseUnits = try {
                amountDisplay.movePointRight(safeDecimals).toBigIntegerExact()
            } catch (_: Exception) {
                return@withContext Result.failure(IllegalArgumentException("Amount has more than $safeDecimals decimal places for $ticker"))
            }
            if (baseUnits.signum() <= 0) {
                return@withContext Result.failure(IllegalArgumentException("Transfer amount must be positive"))
            }

            // 4. Fetch & cryptographically verify live cells for cleanContractId (§2.3 checks 1–6)
            onProgress("Verifying L1 token cells…")
            val cellFetchResult = kotlinx.coroutines.withTimeoutOrNull(35_000L) {
                kcc20Service.fetchLiveTokenCells(
                    contractId = cleanContractId,
                    publicKeyHex = identity.publicKeyHex,
                    walletAddress = identity.kaspaAddress,
                    requiredAmountBaseUnits = baseUnits
                )
            } ?: return@withContext Result.failure(
                IllegalStateException("Timed out verifying $ticker L1 covenant cells. Please retry.")
            )
            val pieces = cellFetchResult.getOrElse { err ->
                return@withContext Result.failure(err)
            }

            if (pieces.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException("No verified live $ticker ($cleanContractId) covenant cells found for ${identity.kaspaAddress.take(16)}... on $currentNet.")
                )
            }

            // 5. Select minimum verified token cells
            onProgress("Planning KCC-20 cell transfer…")
            val selectedPieces = try {
                KbKcc20StandardAssembler.selectMinimalSpendPieces(
                    pieces = pieces,
                    amountBaseUnits = baseUnits
                )
            } catch (e: Exception) {
                return@withContext Result.failure(e)
            }

            // 6. Plan KCC-20 transfer with explicit covenantId
            val plan = try {
                KbKcc20StandardAssembler.planStandardTransfer(
                    pieces = selectedPieces,
                    pubkey32 = identity.publicKeyBytes,
                    recipientOwner = recipientPubkey32,
                    amountBaseUnits = baseUnits,
                    covenantId = cleanContractId
                )
            } catch (e: Exception) {
                return@withContext Result.failure(e)
            }

            // 7. Build cell inputs & UTXO entries (Version 1: sigOpCount = 0, safe computeBudget headroom, covenantId set)
            val inputs = mutableListOf<KaspaTransactionEngine.KaspaTransactionInput>()
            val utxoEntries = mutableListOf<KaspaTransactionEngine.KaspaUtxoEntry>()
            val leaderInitialBudget = maxOf(64, 32 + plan.nextStates.size * 12 + selectedPieces.size * 6)
            val delegatorInitialBudget = 32

            for ((i, piece) in selectedPieces.withIndex()) {
                inputs.add(
                    KaspaTransactionEngine.KaspaTransactionInput(
                        previousOutpoint = KaspaTransactionEngine.KaspaOutpoint(
                            transactionId = piece.transactionId,
                            index = piece.index.toLong()
                        ),
                        signatureScript = KbKcc20ScriptCodec.bytesToHex(plan.seats[i].script),
                        sequence = 0L,
                        sigOpCount = 0,
                        computeBudget = if (i == 0) leaderInitialBudget else delegatorInitialBudget
                    )
                )
                utxoEntries.add(
                    KaspaTransactionEngine.KaspaUtxoEntry(
                        amount = piece.valueSompi,
                        scriptPublicKey = KaspaTransactionEngine.KaspaScriptPublicKey(
                            version = 0,
                            script = com.example.network.kaspa.Kcc20ReferenceProtocol.p2shScript(piece.redeem)
                        ),
                        blockDaaScore = 0L,
                        isCoinbase = false,
                        covenantId = cleanContractId
                    )
                )
            }

            val outputs = mutableListOf<KaspaTransactionEngine.KaspaTransactionOutput>()
            val cellOutputDepositSompi = com.example.network.kaspa.Kcc20ReferenceProtocol.RECOMMENDED_CELL_KAS_SOMPI
            for (succ in plan.successors) {
                outputs.add(
                    KaspaTransactionEngine.KaspaTransactionOutput(
                        amount = cellOutputDepositSompi, // 0.2 KAS (>= 0.08 KAS v2.1.0 storage floor)
                        scriptPublicKey = KaspaTransactionEngine.KaspaScriptPublicKey(
                            version = 0,
                            script = com.example.network.kaspa.Kcc20ReferenceProtocol.p2shScript(succ)
                        ),
                        covenant = KaspaTransactionEngine.KaspaCovenantBinding(
                            authorizingInput = 0,
                            covenantId = plan.covenantId
                        )
                    )
                )
            }

            // 8. Select plain unbound P2PK KAS UTXOs (never accidentally spend a covenant-bound UTXO for fees)
            onProgress("Checking UTXOs & v1 fee rules…")
            val walletP2pkScript = "20" + identity.publicKeyHex.lowercase() + "ac"
            val feeAndUtxos = kotlinx.coroutines.withTimeoutOrNull(15_000L) {
                val networkFees = walletService.fetchNetworkFeeEstimate(isTestnet = !isMainnet)
                val feeRate = maxOf(
                    networkFees.normalFeerate,
                    KaspaTransactionEngine.TOCCATA_MINIMUM_STANDARD_FEE_RATE_SOMPI_PER_GRAM
                )
                val liveKas = walletService.fetchLiveUtxos(identity.kaspaAddress, currentNet)
                    .filter { u ->
                        u.utxoEntry.amount > 0L &&
                            u.utxoEntry.covenantId.isNullOrBlank() &&
                            u.utxoEntry.scriptPublicKey.version == 0 &&
                            u.utxoEntry.scriptPublicKey.script.replace(" ", "").equals(walletP2pkScript, ignoreCase = true)
                    }
                    .sortedByDescending { it.utxoEntry.amount }
                feeRate to liveKas
            } ?: return@withContext Result.failure(
                IllegalStateException("Timed out fetching KAS UTXOs & v1 fee rules. Please retry.")
            )
            val feeRateSompiPerGram = feeAndUtxos.first
            val liveKasUtxos = feeAndUtxos.second

            val tokenInputSompis = utxoEntries.take(selectedPieces.size).sumOf { it.amount }
            val minimumChangeSompis = KaspaTransactionEngine.DUST_THRESHOLD_SOMPIS
            val changeScript = KaspaTransactionEngine.addressToScriptPublicKey(identity.kaspaAddress)

            fun buildCandidateTx(
                curInputs: List<KaspaTransactionEngine.KaspaTransactionInput>,
                curOutputs: List<KaspaTransactionEngine.KaspaTransactionOutput>
            ): KaspaTransactionEngine.KaspaTransaction =
                KaspaTransactionEngine.KaspaTransaction(
                    version = 1,
                    inputs = curInputs,
                    outputs = curOutputs,
                    lockTime = 0L,
                    subnetworkId = KaspaTransactionEngine.DEFAULT_SUBNETWORK_ID
                )

            // Select minimal unbound plain KAS inputs (0 extra inputs on cell merges when cell KAS suffices per §3.3)
            val fundingPlan = try {
                KbKcc20StandardAssembler.planFundingAndChange(
                    cellInputs = inputs,
                    cellEntries = utxoEntries,
                    cellOutputs = outputs,
                    livePlainUtxos = liveKasUtxos,
                    changeScript = changeScript,
                    feeRateSompiPerGram = feeRateSompiPerGram,
                    minimumChangeSompis = minimumChangeSompis
                )
            } catch (e: Exception) {
                return@withContext Result.failure(e)
            }

            val totalInSompi = Math.addExact(tokenInputSompis, fundingPlan.feeInputs.sumOf { it.utxoEntry.amount })
            for (u in fundingPlan.feeInputs) {
                inputs.add(
                    KaspaTransactionEngine.KaspaTransactionInput(
                        previousOutpoint = u.outpoint,
                        signatureScript = "00".repeat(66),
                        sequence = 0L,
                        sigOpCount = 0,
                        computeBudget = 12
                    )
                )
                utxoEntries.add(u.utxoEntry)
            }
            fundingPlan.initialChangeSompi?.let { changeSompi ->
                outputs.add(KaspaTransactionEngine.KaspaTransactionOutput(amount = changeSompi, scriptPublicKey = changeScript))
            }

            // 9. Pre-converge v1 fees & storage mass, issue single-use hardware-authorized ticket,
            //    then sign in one Rust ephemeral signer pass (v1 SIGHASH_ALL).
            var feeConverged = false
            var currentTx = buildCandidateTx(inputs.map { it.copy() }, outputs.toList())
            var finalReport = KaspaTransactionEngine.assessV1MempoolMass(currentTx, utxoEntries)

            for (feePass in 0 until 5) {
                currentTx = currentTx.copy(outputs = outputs.toList())
                finalReport = KaspaTransactionEngine.assessV1MempoolMass(currentTx, utxoEntries)
                currentTx.mass = finalReport.normalizedMaxMass
                val massForFee = maxOf(finalReport.computeMass, (finalReport.transientMass + 1L) / 2L)
                val requiredFeeSompis = maxOf(
                    Math.multiplyExact(massForFee, feeRateSompiPerGram),
                    finalReport.minRelayFeeSompi,
                    KaspaTransactionEngine.MINIMUM_WALLET_TRANSACTION_FEE_SOMPIS
                )
                val actualFeeSompis = totalInSompi - currentTx.outputs.sumOf { it.amount }
                val storageExceeded = finalReport.storageMass > KaspaTransactionEngine.MAXIMUM_V1_STORAGE_MASS

                if (actualFeeSompis >= requiredFeeSompis && !storageExceeded) {
                    feeConverged = true
                    break
                }

                val changeOutputIndex = outputs.indexOfLast { it.scriptPublicKey == changeScript }
                if (storageExceeded) {
                    if (changeOutputIndex >= 0 && outputs[changeOutputIndex].amount <= 2_000_000L) {
                        // Drop tiny KAS change output (<= 0.02 KAS) that causes storage-mass spike (Guide §8)
                        outputs.removeAt(changeOutputIndex)
                        continue
                    }
                    throw IllegalStateException(
                        finalReport.limitViolationReason
                            ?: "KCC-20 transaction exceeds v2.1.0 storage mass limit (${finalReport.storageMass} g > 500,000 g)."
                    )
                }
                val deficitSompis = requiredFeeSompis - actualFeeSompis
                if (changeOutputIndex < 0) {
                    throw IllegalStateException("KCC-20 v1 fee preflight needs an additional $deficitSompis sompi, but no KAS change output remains.")
                }
                val adjustedChange = outputs[changeOutputIndex].amount - deficitSompis
                if (adjustedChange >= minimumChangeSompis) {
                    outputs[changeOutputIndex] = outputs[changeOutputIndex].copy(amount = adjustedChange)
                } else {
                    // Remaining dust (< 0.02 KAS) would exceed dust threshold or spike storage mass; absorb into fee
                    outputs.removeAt(changeOutputIndex)
                }
            }

            if (!feeConverged) {
                return@withContext Result.failure(IllegalStateException("KCC-20 fee/storage preflight did not converge (${finalReport.limitViolationReason ?: "insufficient fee"})"))
            }
            if (!finalReport.withinLimits) {
                return@withContext Result.failure(IllegalStateException(finalReport.limitViolationReason ?: "KCC-20 v1 mempool mass limits exceeded"))
            }

            val actualFeePaid = totalInSompi - currentTx.outputs.sumOf { it.amount }
            if (actualFeePaid < finalReport.minRelayFeeSompi) {
                return@withContext Result.failure(IllegalStateException("Fee $actualFeePaid sompi is below v1 relay floor ${finalReport.minRelayFeeSompi} sompi"))
            }

            onProgress("Awaiting transaction authorization…")
            val normNet = SigningAuthorizationManager.canonicalKaspaNetworkId(expectedPrefix)
            val signIndices = currentTx.inputs.indices.toSet()
            val reviewSummary = SigningAuthorizationManager.computeKaspaTxReview(
                tx = currentTx,
                utxoEntries = utxoEntries,
                signInputIndices = signIndices,
                walletPubKey32 = identity.publicKeyBytes,
                networkId = normNet
            )
            val ticket = authorizeSigningOperation(
                uiContext = uiContext,
                title = "Confirm $ticker Transfer",
                subtitle = "${amountDisplay.stripTrailingZeros().toPlainString()} $ticker to ${cleanRecipient.take(14)}...",
                opType = SigningAuthorizationManager.OP_KASPA_TX,
                walletIdentity = identity.publicKeyHex,
                networkId = normNet,
                reviewHash = reviewSummary.reviewHash
            )

            onProgress("Signing v1 Schnorr covenant tx…")
            try {
                withVerifiedPassphraseBytes(account, expectedPrefix) { pBytes ->
                    CryptoUtils.withEphemeralKaspaSigner(
                        account = account,
                        prefix = expectedPrefix,
                        passphraseBytes = pBytes
                    ) { signer ->
                        val sigsByIndex = signer.signTransaction(
                            tx = currentTx,
                            utxoEntries = utxoEntries,
                            signInputIndices = signIndices,
                            networkId = normNet,
                            authorization = ticket
                        )
                        for (i in selectedPieces.indices) {
                            val sighash = KaspaTransactionEngine.calcSchnorrSignatureHash(
                                currentTx, i, KaspaTransactionEngine.SIGHASH_ALL, utxoEntries[i]
                            )
                            val sig64Hex = sigsByIndex[i]
                                ?: throw IllegalStateException("Missing Rust signature on KCC-20 input $i")
                            require(CryptoUtils.verifySchnorrSignature(sig64Hex, sighash, identity.publicKeyBytes)) {
                                "Local Schnorr verification failed on KCC-20 input $i"
                            }
                            val sig65 = KbKcc20StandardAssembler.signaturePayload(sig64Hex)
                            val patched = KbKcc20StandardAssembler.patchSeat(plan.seats[i], sig65)
                            currentTx.inputs[i].signatureScript = KbKcc20ScriptCodec.bytesToHex(patched)
                        }
                        for (i in selectedPieces.size until currentTx.inputs.size) {
                            val sighash = KaspaTransactionEngine.calcSchnorrSignatureHash(
                                currentTx, i, KaspaTransactionEngine.SIGHASH_ALL, utxoEntries[i]
                            )
                            val sig64Hex = sigsByIndex[i]
                                ?: throw IllegalStateException("Missing Rust signature on KAS input $i")
                            require(CryptoUtils.verifySchnorrSignature(sig64Hex, sighash, identity.publicKeyBytes)) {
                                "Local Schnorr verification failed on KAS input $i"
                            }
                            currentTx.inputs[i].signatureScript = "41" + sig64Hex + "01"
                        }
                    }
                }.getOrElse { throw it }
            } finally {
                ticket.revokeAndWipe()
            }

            finalReport = KaspaTransactionEngine.assessV1MempoolMass(currentTx, utxoEntries)
            currentTx.mass = finalReport.normalizedMaxMass
            if (!finalReport.withinLimits) {
                return@withContext Result.failure(IllegalStateException(finalReport.limitViolationReason ?: "KCC-20 v1 mempool mass limits exceeded"))
            }
            if (actualFeePaid < finalReport.minRelayFeeSompi) {
                return@withContext Result.failure(IllegalStateException("Fee $actualFeePaid sompi is below v1 relay floor ${finalReport.minRelayFeeSompi} sompi"))
            }

            // 10. Submit with Guide §4.5 computeBudget walk-up without re-signing
            val preSubmitTxId = runCatching { KaspaTransactionEngine.calcTransactionId(currentTx) }.getOrDefault("")
            onProgress("Broadcasting to Kaspa BlockDAG…")
            val submittedPair = try {
                kotlinx.coroutines.withTimeoutOrNull(30_000L) {
                    walletService.submitDappTransactionWithBudgetWalk(
                        tx = currentTx,
                        utxoEntries = utxoEntries,
                        actualFeePaidSompi = actualFeePaid,
                        senderAddress = identity.kaspaAddress,
                        networkName = _selectedNetwork.value
                    )
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (broadcastErr: Exception) {
                return@withContext resolveKcc20BroadcastFailure(
                    receipt = null,
                    txId = preSubmitTxId,
                    cause = broadcastErr
                )
            }
            if (submittedPair == null) {
                return@withContext resolveKcc20BroadcastFailure(
                    receipt = null,
                    txId = preSubmitTxId
                )
            }
            val (txToSubmit, receipt) = submittedPair

            val txId = KaspaTransactionEngine.calcTransactionId(txToSubmit)
            if (receipt.accepted) {
                val confirmedId = receipt.transactionId.ifBlank { txId }
                runCatching {
                    val payloadObj = KaspaTransactionEngine.buildSubmitPayload(txToSubmit, allowOrphan = false)
                    payloadObj.put("txId", confirmedId)
                    com.example.network.kaspa.Kcc20NoteScanner.registerPendingSwapTransaction(
                        txJsonString = payloadObj.toString(),
                        walletAddress = identity.kaspaAddress,
                        walletPublicKeyHex = identity.publicKeyHex,
                        network = if (isMainnet) "mainnet" else "testnet-10"
                    )
                }
                triggerPostSwapRefresh()
                Result.success(confirmedId)
            } else {
                resolveKcc20BroadcastFailure(receipt = receipt, txId = txId)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is Kcc20BroadcastTimeoutException) {
                Result.failure(e)
            } else {
                Result.failure(
                    IllegalStateException(
                        "KCC-20 transfer failed safely: ${e.message ?: e.javaClass.simpleName}",
                        e
                    )
                )
            }
        } finally {
            identity.publicKeyBytes.fill(0)
        }
    }

    /**
     * Creates and securely persists a replacement wallet without switching away
     * from the legacy account. Prepares an exact full-balance transfer for review.
     */
    fun prepareLegacyWalletMigration(
        sompiPerMass: Long = KaspaTransactionEngine.DEFAULT_SOMPI_PER_MASS
    ) {
        if (_legacyMigrationBusy.value) return
        viewModelScope.launch {
            _legacyMigrationBusy.value = true
            try {
                val source = activeAccount.value
                    ?: throw IllegalStateException("No active source wallet is available.")
                val network = _selectedNetwork.value
                require(!isEvmNetwork(network)) { "Legacy wallet migration is only available on native Kaspa networks." }
                val isMainnet = network.contains("Mainnet", ignoreCase = true)
                val prefix = if (isMainnet) "kaspa" else "kaspatest"
                val sourceAddress = if (isMainnet) getMainnetAddressForAccount(source) else getTestnetAddressForAccount(source)
                require(sourceAddress.startsWith("$prefix:")) { "The source address does not match the selected network $network." }

                val existingStaged = _legacyMigrationAccount.value
                    ?.takeIf {
                        _legacyMigrationSourceDid.value == source.did &&
                            it.did != source.did && it.kaspaAddress.startsWith("$prefix:")
                    }
                val destination = existingStaged ?: run {
                    // generateMnemonic() uses SecureRandom; deriveDecentralizedAccount()
                    // encrypts through Android Keystore and wipes its derived private key
                    // in a finally block before returning the account record.
                    val generated = CryptoUtils.deriveDecentralizedAccount(
                        customHandle = "Secure replacement for ${source.handle}",
                        networkPrefix = prefix
                    ).copy(
                        isActive = false,
                        accountType = "DECENTRALIZED_NATIVE"
                    )
                    require(CryptoUtils.isHardwareKeystoreCiphertext(generated.seedPhrase)) {
                        "Android Keystore encryption is required for a replacement wallet. Nothing was transferred."
                    }
                    require(generated.kaspaAddress.startsWith("$prefix:")) {
                        "Replacement wallet address does not match the selected network."
                    }
                    withContext(Dispatchers.IO) {
                        database.accountDao().insertAccount(generated)
                    }
                    _legacyMigrationAccount.value = generated
                    _legacyMigrationSourceDid.value = source.did
                    generated
                }
                withVerifiedPassphraseBytes(source, prefix, isAuthorizedMigration = true) { _ -> Unit }
                    .getOrElse { throw it }
                val prepared = kaspaWalletService.prepareFullBalanceTransfer(
                    senderAddress = sourceAddress,
                    recipientAddress = destination.kaspaAddress,
                    networkName = network,
                    sompiPerMass = sompiPerMass
                ).getOrElse { throw it }
                require(prepared.senderAddress == sourceAddress && prepared.recipientAddress == destination.kaspaAddress) {
                    "Prepared migration addresses changed unexpectedly."
                }
                _legacyMigrationReview.value = prepared
                _statusMessage.value = "Replacement wallet ready for native transaction review."
            } catch (e: Exception) {
                _legacyMigrationReview.value = null
                _statusMessage.value = "Migration preparation failed: ${e.message ?: e.javaClass.simpleName}. The original wallet remains active."
            } finally {
                _legacyMigrationBusy.value = false
            }
        }
    }

    fun getLegacyMigrationRecoveryPhrase(): String? {
        val replacement = _legacyMigrationAccount.value ?: return null
        return runCatching { CryptoUtils.getDecryptedSeed(replacement.seedPhrase) }.getOrNull()
    }

    fun cancelLegacyWalletMigrationReview() {
        _legacyMigrationReview.value = null
        // Keep the encrypted, inactive replacement account so the user can retry
        // without generating another recovery phrase. It is not activated or funded.
    }

    /**
     * Authorizes the prepared full-balance transfer with fresh biometric/password verification
     * bound to its canonical Rust review hash, then signs and broadcasts cleanly.
     */
    fun confirmLegacyWalletMigration(uiContext: Context? = null) {
        val prepared = _legacyMigrationReview.value ?: return
        if (_legacyMigrationBusy.value) return
        viewModelScope.launch {
            _legacyMigrationBusy.value = true
            var submittedResult: KaspaTransactionItem? = null
            _kaspaWalletState.value = _kaspaWalletState.value.copy(
                isSending = true, lastBroadcastTxId = null, statusNotice = null
            )
            try {
                val source = activeAccount.value
                    ?: throw IllegalStateException("The source wallet is no longer active.")
                val destination = _legacyMigrationAccount.value
                    ?: throw IllegalStateException("The replacement wallet record is missing.")
                require(source.did != destination.did) { "Source and destination wallets must be different." }
                require(_legacyMigrationSourceDid.value == source.did) {
                    "The active source account changed after migration preparation. Nothing was broadcast."
                }
                require(_selectedNetwork.value == prepared.networkName) {
                    "The selected network changed after review. Reopen migration review on the intended network."
                }
                require(prepared.senderAddress == (if (prepared.networkName.contains("Mainnet", true))
                    getMainnetAddressForAccount(source) else getTestnetAddressForAccount(source))) {
                    "The source account changed after review. Nothing was broadcast."
                }
                require(prepared.recipientAddress == destination.kaspaAddress) {
                    "The replacement wallet changed after review. Nothing was broadcast."
                }
                val reviewSummary = prepared.reviewSummary
                    ?: throw IllegalStateException("Prepared migration review digest is missing. Reopen migration review.")
                val prefix = if (prepared.networkName.contains("Mainnet", ignoreCase = true)) "kaspa" else "kaspatest"
                val normNet = SigningAuthorizationManager.canonicalKaspaNetworkId(prefix)
                val walletPubHex = source.publicKeyHex.trim().removePrefix("0x").removePrefix("0X").lowercase()
                    .takeIf { it.matches(Regex("[0-9a-f]{64}")) }
                    ?: withVerifiedPassphraseBytes(source, prefix, isAuthorizedMigration = true) { pBytes ->
                        CryptoUtils.withDecryptedSeedBytesForSigning(account = source, isAuthorizedMigration = true) { mBytes ->
                            val id = CryptoUtils.deriveKaspaPublicIdentity(mBytes, pBytes, prefix)
                            id.publicKeyBytes.fill(0)
                            id.publicKeyHex
                        }
                    }.getOrElse { throw it }

                val ticket = authorizeSigningOperation(
                    uiContext = uiContext,
                    title = "Authorize Wallet Migration",
                    subtitle = "Sweep balance to ${destination.kaspaAddress.take(14)}...",
                    opType = SigningAuthorizationManager.OP_KASPA_TX,
                    walletIdentity = walletPubHex,
                    networkId = normNet,
                    reviewHash = reviewSummary.reviewHash
                )
                val result = try {
                    withVerifiedPassphraseBytes(source, prefix, isAuthorizedMigration = true) { pBytes ->
                        kaspaWalletService.broadcastPreparedFullBalanceTransfer(
                            prepared = prepared,
                            account = source,
                            passphraseBytes = pBytes,
                            authorization = ticket
                        ).getOrElse { throw it }
                    }.getOrElse { throw it }
                } finally {
                    ticket.revokeAndWipe()
                }
                submittedResult = result

                withContext(Dispatchers.IO) {
                    database.withTransaction {
                        database.transactionDao().insert(TransactionEntity(
                            txId = result.txId,
                            blockTime = result.blockTime,
                            amountKas = result.amountKas,
                            type = "SENT",
                            isAccepted = false,
                            feeKas = result.feeKas,
                            counterpartyAddress = result.counterpartyAddress,
                            network = prepared.networkName
                        ))
                        database.accountDao().deactivateAll()
                        database.accountDao().setActive(destination.did)
                    }
                }
                _legacyMigrationReview.value = null
                _legacyMigrationAccount.value = null
                _legacyMigrationSourceDid.value = null
                _kaspaWalletState.value = _kaspaWalletState.value.copy(
                    isSending = false,
                    kaspaAddress = destination.kaspaAddress,
                    balanceKas = 0.0,
                    balanceSompis = 0L,
                    lastBroadcastTxId = result.txId,
                    recentTransactions = listOf(result) + _kaspaWalletState.value.recentTransactions,
                    statusNotice = "Migration transaction submitted to ${prepared.networkName}. Awaiting network acceptance."
                )
                _statusMessage.value = "Migration submitted. The replacement wallet is now active; verify network acceptance before considering the migration complete."
                refreshTestnetWallet()
            } catch (e: Exception) {
                val submitted = submittedResult
                if (submitted != null) {
                    _legacyMigrationReview.value = null
                    _kaspaWalletState.value = _kaspaWalletState.value.copy(
                        isSending = false,
                        lastBroadcastTxId = submitted.txId,
                        recentTransactions = listOf(submitted) + _kaspaWalletState.value.recentTransactions,
                        statusNotice = "Migration transaction ${submitted.txId} was submitted, but local wallet activation failed. Do not submit another migration. The replacement wallet remains saved in your accounts."
                    )
                    _statusMessage.value = "Transaction submitted as ${submitted.txId}, but local wallet activation failed: ${e.message ?: e.javaClass.simpleName}. Keep the source wallet and replacement wallet; verify the transaction on the selected network before taking further action."
                } else {
                    _kaspaWalletState.value = _kaspaWalletState.value.copy(
                        isSending = false,
                        lastBroadcastTxId = null,
                        statusNotice = "Error: Migration not completed. ${e.message ?: e.javaClass.simpleName}"
                    )
                    _statusMessage.value = "Migration not completed: ${e.message ?: e.javaClass.simpleName}. The original wallet remains active."
                }
            } finally {
                _legacyMigrationBusy.value = false
            }
        }
    }

    fun sendKaspaTransaction(
        recipientAddress: String,
        amountKas: Double,
        sompiPerMass: Long = KaspaTransactionEngine.DEFAULT_SOMPI_PER_MASS,
        uiContext: Context? = null
    ) {
        val senderAcc = activeAccount.value ?: return
        val currentNet = _selectedNetwork.value
        viewModelScope.launch {
            _kaspaWalletState.value = _kaspaWalletState.value.copy(isSending = true, lastBroadcastTxId = null, statusNotice = null)
            if (isEvmNetwork(currentNet)) {
                val cleanRecipient = recipientAddress.trim()
                if (!cleanRecipient.matches(Regex("^0x[0-9a-fA-F]{40}$"))) {
                    val errMsg = "Invalid EVM address. Please enter a valid 0x recipient address for $currentNet."
                    _statusMessage.value = errMsg
                    _kaspaWalletState.value = _kaspaWalletState.value.copy(
                        isSending = false,
                        statusNotice = "Error: $errMsg"
                    )
                    return@launch
                }
                val chainId = getEvmChainIdForNetwork(currentNet)
                val net = com.example.dapp.EvmWalletEngine.network(chainId)
                try {
                    val (fromAddress, preparedTx) = withContext(Dispatchers.IO) {
                        withVerifiedPassphraseBytes(senderAcc, "kaspa") { pBytes ->
                            val evmAddr = com.example.dapp.EvmWalletEngine.address(senderAcc.seedPhrase, pBytes)
                            val prep = com.example.dapp.EvmWalletEngine.prepareEtherSendTransaction(
                                senderAddress = evmAddr,
                                network = net,
                                toAddress = cleanRecipient,
                                amountTokens = amountKas
                            )
                            evmAddr to prep
                        }.getOrElse { throw it }
                    }
                    val review = SigningAuthorizationManager.computeEvmTxReview(
                        rawTx = preparedTx,
                        chainId = net.chainId,
                        fromAddress = fromAddress
                    )
                    val ticket = authorizeSigningOperation(
                        uiContext = uiContext,
                        title = "Confirm ${net.currency} Send",
                        subtitle = "$amountKas ${net.currency} to ${cleanRecipient.take(10)}...",
                        opType = SigningAuthorizationManager.OP_EVM_TX,
                        walletIdentity = fromAddress,
                        networkId = SigningAuthorizationManager.canonicalEvmNetworkId(net.chainId),
                        reviewHash = review.reviewHash
                    )
                    val txHash = try {
                        withContext(Dispatchers.IO) {
                            withVerifiedPassphraseBytes(senderAcc, "kaspa") { pBytes ->
                                val rawHex = com.example.dapp.EvmWalletEngine.signPreparedTransaction(
                                    seedPhrase = senderAcc.seedPhrase,
                                    network = net,
                                    rawTx = preparedTx,
                                    expectedSenderAddress = fromAddress,
                                    authorization = ticket,
                                    passphraseBytes = pBytes,
                                    account = senderAcc
                                )
                                com.example.dapp.EvmWalletEngine.broadcastRawTransaction(net, rawHex)
                            }.getOrElse { throw it }
                        }
                    } finally {
                        ticket.revokeAndWipe()
                    }
                    val estFee = 0.00042
                    val txItem = KaspaTransactionItem(
                        txId = txHash,
                        blockTime = System.currentTimeMillis(),
                        amountKas = amountKas,
                        type = "SENT",
                        isAccepted = true,
                        feeKas = estFee,
                        counterpartyAddress = cleanRecipient
                    )
                    withContext(Dispatchers.IO) {
                        database.transactionDao().insert(TransactionEntity(
                            txId = txItem.txId,
                            blockTime = txItem.blockTime,
                            amountKas = txItem.amountKas,
                            type = txItem.type,
                            isAccepted = true,
                            feeKas = txItem.feeKas,
                            counterpartyAddress = cleanRecipient,
                            network = currentNet
                        ))
                    }
                    val updatedTxs = listOf(txItem) + _kaspaWalletState.value.recentTransactions.filter { it.txId != txHash }
                    val updatedBalance = (_kaspaWalletState.value.balanceKas - amountKas - estFee).coerceAtLeast(0.0)
                    _kaspaWalletState.value = _kaspaWalletState.value.copy(
                        isSending = false,
                        balanceKas = updatedBalance,
                        lastBroadcastTxId = txHash,
                        recentTransactions = updatedTxs,
                        statusNotice = "Transaction successfully broadcast to $currentNet"
                    )
                    triggerPostSwapRefresh()
                } catch (e: Exception) {
                    val errMsg = e.message ?: "Failed to broadcast transaction to $currentNet"
                    _statusMessage.value = errMsg
                    _kaspaWalletState.value = _kaspaWalletState.value.copy(
                        isSending = false,
                        statusNotice = "Error: $errMsg"
                    )
                }
                return@launch
            }
            try {
                val rawRecipient = recipientAddress.trim().lowercase()
                val isMainnetTarget = rawRecipient.startsWith("kaspa:") || _selectedNetwork.value.lowercase().contains("mainnet")
                val expectedPrefix = if (isMainnetTarget) "kaspa" else "kaspatest"
                val normNet = SigningAuthorizationManager.canonicalKaspaNetworkId(expectedPrefix)

                val senderAddress = if (isMainnetTarget) {
                    getMainnetAddressForAccount(senderAcc)
                } else {
                    getTestnetAddressForAccount(senderAcc)
                }

                val targetRecipient = if (!rawRecipient.contains(":")) {
                    "$expectedPrefix:$rawRecipient"
                } else {
                    rawRecipient
                }

                if (!CryptoUtils.isValidKaspaAddress(targetRecipient, expectedPrefix)) {
                    val errMsg = if (targetRecipient.startsWith("kaspa:") && expectedPrefix == "kaspatest") {
                        "Network mismatch: Target is Mainnet (kaspa:). Switching to Mainnet address verification."
                    } else if (targetRecipient.startsWith("kaspatest:") && expectedPrefix == "kaspa") {
                        "Network mismatch: Target is Testnet 10 (kaspatest:). Switching to Testnet verification."
                    } else {
                        "Invalid address. Please enter a valid $expectedPrefix:q... Kaspa address"
                    }
                    _statusMessage.value = errMsg
                    _kaspaWalletState.value = _kaspaWalletState.value.copy(
                        isSending = false,
                        statusNotice = "Error: $errMsg"
                    )
                    return@launch
                }

                val walletPubHex = senderAcc.publicKeyHex.trim().removePrefix("0x").removePrefix("0X").lowercase()
                    .takeIf { it.matches(Regex("[0-9a-f]{64}")) }
                    ?: withContext(Dispatchers.IO) {
                        withVerifiedPassphraseBytes(senderAcc, expectedPrefix) { pBytes ->
                            CryptoUtils.withDecryptedSeedBytesForSigning(account = senderAcc) { mBytes ->
                                val id = CryptoUtils.deriveKaspaPublicIdentity(mBytes, pBytes, expectedPrefix)
                                id.publicKeyBytes.fill(0)
                                id.publicKeyHex
                            }
                        }.getOrElse { throw it }
                    }

                val result = withContext(Dispatchers.IO) {
                    withVerifiedPassphraseBytes(senderAcc, expectedPrefix) { pBytes ->
                        kaspaWalletService.sendKaspa(
                            senderAddress = senderAddress,
                            account = senderAcc,
                            recipientAddress = targetRecipient,
                            amountKas = amountKas,
                            sompiPerMass = sompiPerMass,
                            networkName = currentNet,
                            passphraseBytes = pBytes
                        ) { review ->
                            authorizeSigningOperation(
                                uiContext = uiContext,
                                title = "Confirm Kaspa Send",
                                subtitle = "$amountKas KAS to ${targetRecipient.take(16)}...",
                                opType = SigningAuthorizationManager.OP_KASPA_TX,
                                walletIdentity = walletPubHex,
                                networkId = normNet,
                                reviewHash = review.reviewHash
                            )
                        }.getOrElse { throw it }
                    }
                }
                result.onSuccess { txItem ->
                    // Persist the outgoing transaction immediately as pending.
                    withContext(Dispatchers.IO) {
                        database.transactionDao().insert(TransactionEntity(
                            txId = txItem.txId,
                            blockTime = txItem.blockTime,
                            amountKas = txItem.amountKas,
                            type = txItem.type,
                            isAccepted = false,
                            feeKas = txItem.feeKas,
                            counterpartyAddress = txItem.counterpartyAddress,
                            network = _selectedNetwork.value
                        ))
                    }

                    val pendingTx = txItem.copy(isAccepted = false)
                    val updatedTxs = listOf(pendingTx) + _kaspaWalletState.value.recentTransactions.filter { it.txId != txItem.txId }
                    val updatedBalance = (_kaspaWalletState.value.balanceKas - amountKas - txItem.feeKas).coerceAtLeast(0.0)
                    _kaspaWalletState.value = _kaspaWalletState.value.copy(
                        isSending = false,
                        balanceKas = updatedBalance,
                        balanceUsd = updatedBalance * _kaspaWalletState.value.priceUsd,
                        lastBroadcastTxId = txItem.txId,
                        recentTransactions = updatedTxs,
                        statusNotice = "Transaction pending mempool acceptance"
                    )
                    triggerPostSwapRefresh()

                    // Poll acceptance in the background; the user should not need to refresh manually.
                    viewModelScope.launch {
                        try {
                            val confirmation = kaspaWalletService.waitForAcceptance(
                                txId = txItem.txId,
                                networkName = _selectedNetwork.value,
                                timeoutMs = 5 * 60_000L,
                                pollIntervalMs = 3_000L
                            )
                            if (confirmation.accepted == true) {
                                withContext(Dispatchers.IO) {
                                    database.transactionDao().insert(TransactionEntity(
                                        txId = txItem.txId,
                                        blockTime = txItem.blockTime,
                                        amountKas = txItem.amountKas,
                                        type = txItem.type,
                                        isAccepted = true,
                                        feeKas = txItem.feeKas,
                                        counterpartyAddress = txItem.counterpartyAddress,
                                        network = _selectedNetwork.value
                                    ))
                                }
                                _kaspaWalletState.value = _kaspaWalletState.value.copy(
                                    recentTransactions = _kaspaWalletState.value.recentTransactions.map {
                                        if (it.txId == txItem.txId) it.copy(
                                            isAccepted = true,
                                            acceptingBlueScore = confirmation.acceptingBlueScore,
                                            confirmationCount = confirmation.confirmationCount
                                        ) else it
                                    },
                                    statusNotice = "Transaction accepted by the Kaspa network"
                                )
                                triggerPostSwapRefresh()
                            }
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            // Keep the transaction pending; a later wallet refresh can reconcile it.
                        }
                    }
                }.onFailure { err ->
                    val errorMsg = err.message ?: "Transaction broadcast failed"
                    val networkLabel = if (isMainnetTarget) "Mainnet" else "Testnet 10"
                    _statusMessage.value = "$networkLabel failed: $errorMsg"
                    _kaspaWalletState.value = _kaspaWalletState.value.copy(
                        isSending = false,
                        lastBroadcastTxId = null,
                        statusNotice = "Error: $errorMsg"
                    )
                }
            } catch (e: Exception) {
                val errorMsg = e.message ?: "Unexpected error during transaction"
                _statusMessage.value = "Transaction error: $errorMsg"
                _kaspaWalletState.value = _kaspaWalletState.value.copy(
                    isSending = false,
                    lastBroadcastTxId = null,
                    statusNotice = "Error: $errorMsg"
                )
            } finally {
                // Guaranteed immediate backoff: never leave button in sending/frozen state
                if (_kaspaWalletState.value.isSending) {
                    _kaspaWalletState.value = _kaspaWalletState.value.copy(isSending = false)
                }
            }
        }
    }

    fun compoundUtxos(uiContext: Context? = null) {
        val senderAcc = activeAccount.value ?: return
        viewModelScope.launch {
            val networkAtBroadcast = _selectedNetwork.value
            if (isEvmNetwork(networkAtBroadcast)) {
                _kaspaWalletState.value = _kaspaWalletState.value.copy(
                    isSending = false,
                    statusNotice = "UTXO compounding is only available on Kaspa networks."
                )
                return@launch
            }
            _kaspaWalletState.value = _kaspaWalletState.value.copy(
                isSending = true,
                lastBroadcastTxId = null,
                statusNotice = "Compounding UTXOs..."
            )
            try {
                val isMainnet = networkAtBroadcast.contains("Mainnet", ignoreCase = true)
                val expectedPrefix = if (isMainnet) "kaspa" else "kaspatest"
                val normNet = SigningAuthorizationManager.canonicalKaspaNetworkId(expectedPrefix)
                val result = withContext(Dispatchers.IO) {
                    withVerifiedPassphraseBytes(senderAcc, expectedPrefix) { pBytes ->
                        val senderIdentity = CryptoUtils.withDecryptedSeedBytesForSigning(account = senderAcc) { mBytes ->
                            CryptoUtils.deriveKaspaPublicIdentity(
                                mnemonicBytes = mBytes,
                                passphraseBytes = pBytes,
                                prefix = expectedPrefix
                            )
                        }
                        val senderAddress = senderIdentity.kaspaAddress
                        val walletPubHex = senderIdentity.publicKeyHex
                        senderIdentity.publicKeyBytes.fill(0)
                        val addressPrefix = "$expectedPrefix:"
                        require(senderAddress.startsWith(addressPrefix, ignoreCase = true)) {
                            "The active wallet address does not match the selected Kaspa network."
                        }
                        kaspaWalletService.compoundUtxos(
                            senderAddress = senderAddress,
                            account = senderAcc,
                            networkName = networkAtBroadcast,
                            passphraseBytes = pBytes
                        ) { review ->
                            authorizeSigningOperation(
                                uiContext = uiContext,
                                title = "Confirm UTXO Compound",
                                subtitle = "Consolidate wallet UTXOs",
                                opType = SigningAuthorizationManager.OP_KASPA_TX,
                                walletIdentity = walletPubHex,
                                networkId = normNet,
                                reviewHash = review.reviewHash
                            )
                        }.getOrElse { throw it }
                    }
                }
                result.onSuccess { txItem ->
                    val senderAddress = txItem.counterpartyAddress
                    withContext(Dispatchers.IO) {
                        database.transactionDao().insert(TransactionEntity(
                            txId = txItem.txId,
                            blockTime = txItem.blockTime,
                            amountKas = txItem.amountKas,
                            type = txItem.type,
                            isAccepted = false,
                            feeKas = txItem.feeKas,
                            counterpartyAddress = txItem.counterpartyAddress,
                            network = networkAtBroadcast
                        ))
                    }
                    val pendingTx = txItem.copy(isAccepted = false)
                    val updatedTxs = listOf(pendingTx) + _kaspaWalletState.value.recentTransactions.filter { it.txId != txItem.txId }
                    val updatedBalance = (_kaspaWalletState.value.balanceKas - txItem.feeKas).coerceAtLeast(0.0)
                    _kaspaWalletState.value = _kaspaWalletState.value.copy(
                        isSending = false,
                        balanceKas = updatedBalance,
                        balanceUsd = updatedBalance * _kaspaWalletState.value.priceUsd,
                        lastBroadcastTxId = txItem.txId,
                        recentTransactions = updatedTxs,
                        statusNotice = "Compounded UTXOs successfully broadcasted!"
                    )

                    viewModelScope.launch {
                        try {
                            val confirmation = kaspaWalletService.waitForAcceptance(
                                txId = txItem.txId,
                                networkName = networkAtBroadcast
                            )
                            if (confirmation.accepted == true) {
                                withContext(Dispatchers.IO) {
                                    database.transactionDao().insert(TransactionEntity(
                                        txId = txItem.txId,
                                        blockTime = txItem.blockTime,
                                        amountKas = txItem.amountKas,
                                        type = txItem.type,
                                        isAccepted = true,
                                        feeKas = txItem.feeKas,
                                        counterpartyAddress = txItem.counterpartyAddress,
                                        network = networkAtBroadcast
                                    ))
                                }
                                if (_selectedNetwork.value == networkAtBroadcast) {
                                    refreshKaspaWallet(senderAddress)
                                    refreshKcc20Tokens()
                                }
                            }
                        } catch (_: Exception) {}
                    }
                }.onFailure { err ->
                    val errorMsg = err.message ?: "Failed to compound UTXOs"
                    _statusMessage.value = errorMsg
                    _kaspaWalletState.value = _kaspaWalletState.value.copy(
                        isSending = false,
                        lastBroadcastTxId = null,
                        statusNotice = "Error: $errorMsg"
                    )
                }
            } catch (e: Exception) {
                val errorMsg = e.message ?: "Unexpected error during compounding"
                _statusMessage.value = errorMsg
                _kaspaWalletState.value = _kaspaWalletState.value.copy(
                    isSending = false,
                    lastBroadcastTxId = null,
                    statusNotice = "Error: $errorMsg"
                )
            } finally {
                if (_kaspaWalletState.value.isSending) {
                    _kaspaWalletState.value = _kaspaWalletState.value.copy(isSending = false)
                }
            }
        }
    }

    fun createNewTestnetWallet(customName: String? = null, passphrase: String = "") {
        viewModelScope.launch {
            val pBytes = passphrase.toByteArray(Charsets.UTF_8)
            try {
                val currentNet = _selectedNetwork.value
                val isMainnet = currentNet.contains("Mainnet", ignoreCase = true)
                val isTn11 = currentNet.contains("11")
                val networkPrefix = if (isMainnet) "kaspa" else "kaspatest"
                val defaultName = when {
                    isMainnet -> "Kaspa Mainnet Wallet"
                    isTn11 -> "Kaspa TN11 Wallet"
                    else -> "Kaspa TN10 Wallet"
                }
                val networkStatusName = when {
                    isMainnet -> "Kaspa BlockDAG Mainnet"
                    isTn11 -> "Kaspa BlockDAG Testnet 11"
                    else -> "Kaspa BlockDAG Testnet 10"
                }
                val newAcc = CryptoUtils.deriveDecentralizedAccount(
                    customHandle = customName?.ifBlank { null } ?: defaultName,
                    networkPrefix = networkPrefix,
                    passphraseBytes = pBytes
                )
                database.accountDao().deactivateAll()
                database.accountDao().insertAccount(newAcc)
                com.example.dapp.EvmPassphraseVault.saveBytes(getApplication(), newAcc.did, pBytes)
                val displayAddr = getTestnetAddressForAccount(newAcc).ifBlank { newAcc.kaspaAddress }
                _kaspaWalletState.value = _kaspaWalletState.value.copy(
                    isLoading = true,
                    kaspaAddress = displayAddr,
                    statusNotice = "Scanning on-chain $networkStatusName for ${displayAddr.take(18)}..."
                )
                _statusMessage.value = "Created $defaultName. Performing on-chain scan..."

                // Immediate full on-chain scan
                val scanned = kaspaWalletService.fetchWalletState(displayAddr, _selectedNetwork.value)
                _kaspaWalletState.value = scanned.copy(
                    kaspaAddress = displayAddr,
                    networkStatus = networkStatusName,
                    statusNotice = null
                )
                _kcc20Tokens.value = emptyList()
                _kcc20BalanceUnavailable.value = false
                refreshKcc20Tokens()
                _statusMessage.value = "Wallet active: ${displayAddr.take(16)}... (%.4f KAS on-chain)".format(scanned.balanceKas)
            } catch (e: Exception) {
                _statusMessage.value = "Failed to create wallet: ${e.message}"
            } finally {
                pBytes.fill(0)
            }
        }
    }

    fun importTestnetWallet(mnemonic: String, customName: String? = null, passphrase: String = "") {
        viewModelScope.launch {
            val pBytes = passphrase.toByteArray(Charsets.UTF_8)
            try {
                val cleanMnemonic = mnemonic.trim()
                val words = cleanMnemonic.split("\\s+".toRegex())
                if (words.size != 12 && words.size != 24) {
                    _statusMessage.value = "Invalid seed phrase: Expected 12 or 24 words, got ${words.size}"
                    return@launch
                }
                val currentNet = _selectedNetwork.value
                val isMainnet = currentNet.contains("Mainnet", ignoreCase = true)
                val isTn11 = currentNet.contains("11")
                val networkPrefix = if (isMainnet) "kaspa" else "kaspatest"
                val defaultName = when {
                    isMainnet -> "Kaspa Mainnet Wallet"
                    isTn11 -> "Kaspa TN11 Wallet"
                    else -> "Kaspa TN10 Wallet"
                }
                val networkStatusName = when {
                    isMainnet -> "Kaspa BlockDAG Mainnet"
                    isTn11 -> "Kaspa BlockDAG Testnet 11"
                    else -> "Kaspa BlockDAG Testnet 10"
                }
                val importedAcc = CryptoUtils.deriveDecentralizedAccount(
                    customHandle = customName?.ifBlank { null } ?: defaultName,
                    seedMnemonic = cleanMnemonic,
                    networkPrefix = networkPrefix,
                    passphraseBytes = pBytes
                )
                database.accountDao().deactivateAll()
                database.accountDao().insertAccount(importedAcc)
                com.example.dapp.EvmPassphraseVault.saveBytes(getApplication(), importedAcc.did, pBytes)
                val displayAddr = getTestnetAddressForAccount(importedAcc).ifBlank { importedAcc.kaspaAddress }
                _kaspaWalletState.value = _kaspaWalletState.value.copy(
                    isLoading = true,
                    kaspaAddress = displayAddr,
                    statusNotice = "Scanning on-chain $networkStatusName for ${displayAddr.take(18)}..."
                )
                _statusMessage.value = "Imported $defaultName. Performing on-chain BlockDAG scan..."

                // Immediate full on-chain scan
                val scanned = kaspaWalletService.fetchWalletState(displayAddr, _selectedNetwork.value)
                _kaspaWalletState.value = scanned.copy(
                    kaspaAddress = displayAddr,
                    networkStatus = networkStatusName,
                    statusNotice = null
                )
                _kcc20Tokens.value = emptyList()
                _kcc20BalanceUnavailable.value = false
                refreshKcc20Tokens()
                _statusMessage.value = "Wallet imported: ${displayAddr.take(16)}... (%.4f KAS on-chain)".format(scanned.balanceKas)
            } catch (e: Exception) {
                _statusMessage.value = "Failed to import wallet: ${e.message}"
            } finally {
                pBytes.fill(0)
            }
        }
    }

    fun openTestnetFaucet(context: android.content.Context? = null) {
        val isMainnet = _selectedNetwork.value.contains("Mainnet", ignoreCase = true)
        if (isMainnet) {
            _statusMessage.value = "Faucet is only available on Kaspa Testnet, not Mainnet."
            return
        }
        val address = testnetAddress.value
        if (address.isNotBlank() && context != null) {
            val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("Kaspa Testnet 10 Address", address))
        }
        _statusMessage.value = "Address copied! Opening Kaspa Testnet 10 Faucet..."
        openUrlInBrowser("https://faucet-tn10.kaspanet.io", isExternal = false)
    }

    fun openSwapDapp() {
        if (!_selectedNetwork.value.contains("Mainnet", ignoreCase = true)) {
            selectNetwork("Kaspa Mainnet")
        }
        _statusMessage.value = "Opening BraidSwap Mainnet DEX (app.braidswap.com)..."
        openUrlInBrowser("https://app.braidswap.com", isExternal = false)
    }

    fun openTestnetExplorer(address: String? = null) {
        val target = address ?: testnetAddress.value
        val base = _selectedExplorerUrl.value.trimEnd('/')
        val url = if (target.isNotBlank()) {
            if (base.contains("kaspa.stream")) {
                "$base/addresses/$target"
            } else if (base.contains("katnip")) {
                "$base/addr/$target"
            } else if (base.contains("igralabs.com") || base.contains("kasplex.org")) {
                "$base/address/$target"
            } else {
                "$base/addresses/$target"
            }
        } else {
            base
        }
        openUrlInBrowser(url, isExternal = false)
    }

    fun openTestnetTxExplorer(txId: String) {
        val base = _selectedExplorerUrl.value.trimEnd('/')
        val cleanBase = if (base.contains("(")) base.substringAfterLast("(").substringBefore(")").trim() else base
        val finalBase = cleanBase.trimEnd('/')
        val url = if (finalBase.contains("kaspa.stream")) {
            "$finalBase/transactions/$txId"
        } else if (finalBase.contains("katnip") || finalBase.contains("igralabs.com") || finalBase.contains("kasplex.org")) {
            "$finalBase/tx/$txId"
        } else {
            "$finalBase/transactions/$txId"
        }
        openUrlInBrowser(url, isExternal = false)
    }

    fun getActiveSeedPhrase(): String? {
        val acc = activeAccount.value ?: return null
        return try {
            CryptoUtils.getDecryptedSeed(acc.seedPhrase)
        } catch (_: Exception) {
            null
        }
    }


    fun switchAccount(did: String) {
        viewModelScope.launch {
            try {
                database.accountDao().deactivateAll()
                database.accountDao().setActive(did)
                val acc = database.accountDao().getAccountByDid(did)
                _kcc20Tokens.value = emptyList()
                _kcc20BalanceUnavailable.value = false
                _kcc20Transactions.value = emptyList()
                com.example.dapp.KaspaDappBridge.notifyProviderStateChanged(
                    context = getApplication(),
                    network = _selectedNetwork.value,
                    account = acc
                )
                refreshTestnetWallet()
                _statusMessage.value = "Switched to account: ${acc?.handle ?: did.take(16)}"
            } catch (e: Exception) {
                _statusMessage.value = "Failed to switch account: ${e.message}"
            }
        }
    }

    fun deleteAccount(account: AccountEntity) {
        viewModelScope.launch {
            try {
                database.accountDao().deleteAccount(account)
                com.example.dapp.EvmPassphraseVault.delete(getApplication(), account.did)
                if (account.handle.isNotBlank() && account.handle != account.did) {
                    com.example.dapp.EvmPassphraseVault.delete(getApplication(), account.handle)
                }
                _statusMessage.value = "Removed account: ${account.handle}"
            } catch (e: Exception) {
                _statusMessage.value = "Failed to delete account: ${e.message}"
            }
        }
    }

    fun signOutActiveAccount() {
        viewModelScope.launch {
            try {
                // Sign out removes only the currently active wallet from local persistence.
                // Other saved accounts are left untouched.
                val activeAccount = database.accountDao()
                    .getAllAccountsList()
                    .firstOrNull { it.isActive }

                if (activeAccount != null) {
                    database.accountDao().deleteAccount(activeAccount)
                    com.example.dapp.EvmPassphraseVault.delete(getApplication(), activeAccount.did)
                    if (activeAccount.handle.isNotBlank() && activeAccount.handle != activeAccount.did) {
                        com.example.dapp.EvmPassphraseVault.delete(getApplication(), activeAccount.handle)
                    }
                }
                database.accountDao().deactivateAll()

                _legacyMigrationReview.value = null
                _legacyMigrationAccount.value = null
                _legacyMigrationSourceDid.value = null

                _statusMessage.value = "Signed out. Active wallet removed from this device."
            } catch (e: Exception) {
                _statusMessage.value = "Failed to sign out: ${e.message}"
            }
        }
    }

    fun openUrlInBrowser(url: String, isExternal: Boolean = true, isStandalonePwa: Boolean = false) {
        if (isExternal) {
            explicitIntentUrlHandled = true
        }
        viewModelScope.launch {
            if (isStandalonePwa) {
                _isStandalonePwaMode.value = true
            }
            _activeTab.value = AppTab.BROWSER_GATEWAY
            val cleanTarget = url.trim()
            if (cleanTarget.isBlank()) return@launch

            val tabs = database.browserTabDao().getAllTabsList()
            val activeId = _activeTabId.value
            val activeTab = tabs.find { it.id == activeId }
            val host = try { java.net.URI(cleanTarget).host ?: cleanTarget } catch (_: Exception) { cleanTarget }
            val tabTitle = if (!host.isNullOrBlank()) host else "External Link"

            if (isExternal) {
                // For external intents (app launching from outside), always open in a brand new tab to protect the user's active tabs.
                val newId = java.util.UUID.randomUUID().toString()
                val newTab = BrowserTabEntity(
                    id = newId,
                    url = cleanTarget,
                    title = tabTitle,
                    lastAccessed = System.currentTimeMillis(),
                    isExternal = true
                )
                database.browserTabDao().insert(newTab)
                if (activeId != null && !_backgroundPlaybackEnabled.value) {
                    webViewTabManager.pauseTab(activeId)
                }
                _activeTabId.value = newId
                savedStateHandle["active_tab_id"] = newId
                resolveUrl(cleanTarget)
            } else {
                // Inside the browser (clicking bookmark, history, or speed dial), load it in the CURRENT active tab.
                if (activeTab != null) {
                    val updatedTab = activeTab.copy(
                        url = cleanTarget,
                        title = tabTitle,
                        lastAccessed = System.currentTimeMillis()
                    )
                    database.browserTabDao().insert(updatedTab)
                    resolveUrl(cleanTarget)
                } else {
                    // Fallback: create new tab if no active tab exists
                    val newId = java.util.UUID.randomUUID().toString()
                    val newTab = BrowserTabEntity(
                        id = newId,
                        url = cleanTarget,
                        title = tabTitle,
                        lastAccessed = System.currentTimeMillis()
                    )
                    database.browserTabDao().insert(newTab)
                    _activeTabId.value = newId
                    savedStateHandle["active_tab_id"] = newId
                    resolveUrl(cleanTarget)
                }
            }
        }
    }

    fun onUserSubmitUrl(rawUrl: String? = null) {
        val input = (rawUrl ?: _urlInput.value).trim()
        android.util.Log.d("BrowserGateway", "onUserSubmitUrl: start - input='$input'")
        viewModelScope.launch {
            try {
                if (input.equals("wallet", ignoreCase = true) ||
                    input.equals("kaspa wallet", ignoreCase = true) ||
                    input.equals("testnet wallet", ignoreCase = true) ||
                    input.equals("tn10", ignoreCase = true) ||
                    input.equals("kaspa testnet wallet", ignoreCase = true)
                ) {
                    setTab(AppTab.KASPA_WALLET)
                    android.util.Log.d("BrowserGateway", "onUserSubmitUrl: redirected to KASPA_WALLET tab")
                    return@launch
                }
                if (input.equals("update", ignoreCase = true) ||
                    input.equals("updates", ignoreCase = true) ||
                    input.equals("update zone", ignoreCase = true) ||
                    input.equals("check update", ignoreCase = true) ||
                    input.equals("check updates", ignoreCase = true) ||
                    input.equals("sideload", ignoreCase = true)
                ) {
                    setTab(AppTab.TRAFFIC_AUDIT)
                    checkForUpdates(isUserInitiated = true)
                    android.util.Log.d("BrowserGateway", "onUserSubmitUrl: redirected to TRAFFIC_AUDIT tab")
                    return@launch
                }
                val normalized = normalizeUrlOrQuery(input)
                val target = if (_desktopModeEnabled.value) {
                    com.example.network.KaspaPrivacyEngine.convertMobileUrlToDesktop(normalized)
                } else {
                    normalized
                }
                if (target.isBlank()) {
                    android.util.Log.d("BrowserGateway", "onUserSubmitUrl: target is blank, skipping")
                    return@launch
                }

                val extractedQuery = extractSearchQuery(target)
                val displayInput = if (!extractedQuery.isNullOrBlank()) {
                    extractedQuery
                } else if (!input.startsWith("http://", true) && !input.startsWith("https://", true) && !input.contains(".")) {
                    input
                } else {
                    target
                }
                com.example.engine.BrowserEngineManager.preconnectOrigin(
                    rawUrl = target,
                    isPrivacyRelayActive = _isPrivacyRelayEnabled.value || _incognitoMode.value
                )

                val activeId = _activeTabId.value
                val activeTab = if (activeId != null) {
                    browserTabs.value.find { it.id == activeId } ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        database.browserTabDao().getTabById(activeId)
                    }
                } else null

                if (activeTab != null && activeTab.isExternal) {
                    // When open link from another platforms it opens in our browser, not to persist when typing another link it moves to a new tab
                    val host = try { java.net.URI(target).host ?: target } catch (_: Exception) { target }
                    val newId = java.util.UUID.randomUUID().toString()
                    val newTab = BrowserTabEntity(
                        id = newId,
                        url = target,
                        title = if (!host.isNullOrBlank()) host else "New Tab",
                        lastAccessed = System.currentTimeMillis(),
                        isExternal = false
                    )
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        database.browserTabDao().insert(newTab)
                    }
                    if (!_backgroundPlaybackEnabled.value) {
                        webViewTabManager.pauseTab(activeTab.id)
                    }
                    _activeTabId.value = newId
                    savedStateHandle["active_tab_id"] = newId
                    resolveUrl(target, overrideDisplayInput = displayInput)
                } else {
                    resolveUrl(target, overrideDisplayInput = displayInput)
                }
                android.util.Log.d("BrowserGateway", "onUserSubmitUrl: finish - target='$target', displayInput='$displayInput'")
            } catch (e: Throwable) {
                android.util.Log.e("BrowserGateway", "onUserSubmitUrl: error submitting url", e)
            }
        }
    }

    fun setTab(tab: AppTab) {
        val previousTab = _activeTab.value
        _activeTab.value = tab
        if (previousTab == AppTab.KASPA_WALLET && tab != AppTab.KASPA_WALLET) {
            lockWallet()
        } else if (tab == AppTab.KASPA_WALLET && previousTab != AppTab.KASPA_WALLET) {
            refreshKcc20Tokens()
        }
        if (_isAutoRotatePhotoTheme.value) {
            cyclePhotoTheme()
        }
    }

    fun setUrlInput(url: String) {
        _urlInput.value = url
    }

    fun setCurrentResource(res: ResolvedResource?) {
        _currentResource.value = res
    }

    fun setProtocol(protocol: NetworkProtocol) {
        _selectedProtocol.value = protocol
    }

    fun setStatusMessage(msg: String) {
        _statusMessage.value = msg
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun resetToHome() {
        _navigationSessionId.value = _navigationSessionId.value + 1
        _urlInput.value = ""
        _currentResource.value = null
        _statusMessage.value = null
        _isLoading.value = false

        appPrefs.edit()
            .putString("last_active_tab_url", "")
            .putString("last_active_tab_title", "Home")
            .apply()
        savedStateHandle["active_tab_url"] = ""
        savedStateHandle["active_tab_title"] = "Home"

        val activeId = _activeTabId.value
        if (activeId != null) {
            webViewTabManager.destroyTab(activeId, "reset to home")
            viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                val existing = database.browserTabDao().getTabById(activeId)
                if (existing != null) {
                    database.browserTabDao().insert(
                        existing.copy(
                            url = "",
                            title = "Home",
                            webViewState = null,
                            scrollX = 0,
                            scrollY = 0,
                            historyJson = "[]",
                            isExternal = false,
                            lastAccessed = System.currentTimeMillis()
                        )
                    )
                }
            }
        }
    }

    fun normalizeUrlOrQuery(raw: String): String {
        val trimmed = DomainConstants.normalizeKaspaScheme(raw)
        if (trimmed.isBlank()) return ""

        // Check if input is a valid Kaspa network address
        val kaspaCheck = validateKaspaAddress(trimmed)
        if (kaspaCheck.isValid) {
            return kaspaCheck.cleanAddress
        }

        // Catch unresolvable internal search placeholder URLs (e.g. https://search?q=...) without breaking search.brave.com or search.yahoo.com
        val parsedUri = runCatching { android.net.Uri.parse(trimmed) }.getOrNull()
        val parsedHost = parsedUri?.host?.lowercase()
        val isInternalSearchPlaceholder = (parsedHost == "search" || trimmed.startsWith("https://search?", ignoreCase = true) ||
                trimmed.startsWith("http://search?", ignoreCase = true) ||
                trimmed.startsWith("kaspa://search", ignoreCase = true) ||
                trimmed.startsWith("kas://search", ignoreCase = true))

        if (isInternalSearchPlaceholder) {
            val q = if (trimmed.contains("q=")) trimmed.substringAfter("q=").substringBefore("&") else ""
            val enc = try { java.net.URLEncoder.encode(q, "UTF-8") } catch (_: Exception) { q }
            val base = if (_searchEngine.value.baseUrl == "https://search?q=" || _searchEngine.value.baseUrl.isBlank()) {
                "https://duckduckgo.com/?q="
            } else {
                _searchEngine.value.baseUrl
            }
            return "$base$enc"
        }

        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("ipfs://", ignoreCase = true) ||
            trimmed.startsWith("mesh://", ignoreCase = true) ||
            trimmed.startsWith("dweb://", ignoreCase = true) ||
            trimmed.startsWith("p2p://", ignoreCase = true) ||
            trimmed.startsWith("kas://", ignoreCase = true) ||
            trimmed.startsWith("kaspa://", ignoreCase = true) ||
            trimmed.startsWith("kaspa:", ignoreCase = true) ||
            trimmed.startsWith("kaspatest:", ignoreCase = true) ||
            trimmed.startsWith("kaspadev:", ignoreCase = true) ||
            trimmed.startsWith("kaspasim:", ignoreCase = true) ||
            trimmed.startsWith("dnet://", ignoreCase = true) ||
            trimmed.startsWith("kns://", ignoreCase = true) ||
            trimmed.startsWith("hyper://", ignoreCase = true) ||
            trimmed.startsWith("magnet:", ignoreCase = true)
        ) {
            return trimmed
        }

        // Decentralized domain extensions
        if (DomainConstants.isCustomDomain(trimmed)) {
            return "kas://$trimmed"
        }
        if (trimmed.endsWith(".mesh", ignoreCase = true)) {
            return "mesh://$trimmed"
        }
        if (trimmed.endsWith(".eth", ignoreCase = true)) {
            return "dweb://$trimmed"
        }

        // IPFS hashes (v0 or v1)
        if ((trimmed.startsWith("Qm") && trimmed.length == 46) || (trimmed.startsWith("bafy") && trimmed.length >= 50)) {
            return "ipfs://$trimmed"
        }

        // Check if input looks like a web address (e.g. domain.tld, subdomain.domain.tld, localhost, IP address)
        val hasWhitespace = trimmed.any { it.isWhitespace() }
        val hasDot = trimmed.contains(".")
        val isLocalhost = trimmed.matches(Regex("^localhost(:\\d+)?(/.*)?$", RegexOption.IGNORE_CASE))
        val isIpv6Loopback = trimmed.matches(Regex("^\\[::1\\](:\\d+)?(/.*)?$"))
        val isIp = trimmed.matches(Regex("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}(:\\d+)?(/.*)?$"))

        if (!hasWhitespace && (hasDot || isLocalhost || isIpv6Loopback || isIp)) {
            val candidateHost = trimmed.substringBefore('/').let { hostPort ->
                if (hostPort.startsWith("[")) hostPort else hostPort.substringBefore(':')
            }
            val defaultScheme = if (com.example.network.KaspaPrivacyEngine.isLocalOrPrivateHost(candidateHost)) "http://" else "https://"
            return "$defaultScheme$trimmed"
        }

        // Search fallback using selected engine
        val encoded = try {
            java.net.URLEncoder.encode(trimmed, "UTF-8")
        } catch (_: Exception) {
            trimmed
        }
        return "${_searchEngine.value.baseUrl}$encoded"
    }

    fun extractSearchQuery(url: String): String? {
        if (url.isBlank()) return null
        return try {
            val uri = android.net.Uri.parse(url)
            val host = uri.host?.lowercase() ?: ""
            val path = uri.path?.lowercase() ?: ""

            val rawQuery = when {
                // DuckDuckGo
                host.contains("duckduckgo.com") || host.contains("duck.com") -> {
                    uri.getQueryParameter("q")
                }
                // Brave Search
                host.contains("search.brave.com") || host.contains("brave.com") -> {
                    uri.getQueryParameter("q")
                }
                // Google
                host.contains("google.") && (path.contains("search") || path.contains("webhp") || path.isEmpty() || path == "/") -> {
                    uri.getQueryParameter("q") ?: uri.getQueryParameter("query")
                }
                // Bing
                host.contains("bing.com") -> {
                    uri.getQueryParameter("q")
                }
                // Startpage
                host.contains("startpage.com") -> {
                    uri.getQueryParameter("query") ?: uri.getQueryParameter("q")
                }
                // Ecosia
                host.contains("ecosia.org") -> {
                    uri.getQueryParameter("q")
                }
                // Qwant
                host.contains("qwant.com") -> {
                    uri.getQueryParameter("q")
                }
                // Yahoo
                host.contains("yahoo.com") && path.contains("search") -> {
                    uri.getQueryParameter("p") ?: uri.getQueryParameter("q")
                }
                // Baidu
                host.contains("baidu.com") -> {
                    uri.getQueryParameter("wd") ?: uri.getQueryParameter("word")
                }
                // Yandex
                host.contains("yandex.") && path.contains("search") -> {
                    uri.getQueryParameter("text") ?: uri.getQueryParameter("q")
                }
                // Kagi
                host.contains("kagi.com") -> {
                    uri.getQueryParameter("q")
                }
                // General /search?q=... or ?q=... or ?query=...
                (path.contains("search") || host.contains("search")) && (!uri.getQueryParameter("q").isNullOrBlank() || !uri.getQueryParameter("query").isNullOrBlank()) -> {
                    uri.getQueryParameter("q") ?: uri.getQueryParameter("query")
                }
                else -> null
            }
            rawQuery?.replace("+", " ")?.trim()?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            when {
                url.contains("?q=") -> url.substringAfter("?q=").substringBefore("&").let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() ?: it.replace("+", " ") }
                url.contains("&q=") -> url.substringAfter("&q=").substringBefore("&").let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() ?: it.replace("+", " ") }
                url.contains("?query=") -> url.substringAfter("?query=").substringBefore("&").let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() ?: it.replace("+", " ") }
                url.contains("?p=") && url.contains("yahoo") -> url.substringAfter("?p=").substringBefore("&").let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() ?: it.replace("+", " ") }
                else -> null
            }?.trim()?.takeIf { it.isNotBlank() }
        }
    }

    fun updateCurrentUrl(newUrl: String) {
        if (newUrl.isBlank() ||
            newUrl.startsWith("data:") ||
            newUrl.startsWith("about:") ||
            newUrl.startsWith("kaspa-error:", ignoreCase = true) ||
            newUrl.contains(".ipfs.dweb.link")
        ) return
        val extractedQuery = extractSearchQuery(newUrl)
        val displayUrl = if (!extractedQuery.isNullOrBlank()) extractedQuery else newUrl
        if (_urlInput.value != displayUrl && !com.example.util.BrowserTabWebViewManager.isSameUrl(_urlInput.value, displayUrl)) {
            _urlInput.value = displayUrl
        }
        val activeId = _activeTabId.value
        if (activeId != null) {
            if (newUrl.isNotBlank() && !newUrl.startsWith("data:") && !newUrl.startsWith("about:")) {
                appPrefs.edit()
                    .putString("last_active_tab_id", activeId)
                    .putString("last_active_tab_url", newUrl)
                    .apply()
                savedStateHandle["active_tab_id"] = activeId
                savedStateHandle["active_tab_url"] = newUrl
            }
            viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                val tab = database.browserTabDao().getTabById(activeId)
                if (tab != null && !com.example.util.BrowserTabWebViewManager.isSameUrl(tab.url, newUrl)) {
                    database.browserTabDao().insert(tab.copy(url = newUrl, lastAccessed = System.currentTimeMillis()))
                }
            }
        }
        val current = _currentResource.value
        if (current == null) {
            if (newUrl.startsWith("http://") || newUrl.startsWith("https://")) {
                val host = try { java.net.URI(newUrl).host ?: newUrl } catch (_: Exception) { newUrl }
                _currentResource.value = ResolvedResource(
                    url = newUrl,
                    resolvedProtocol = NetworkProtocol.CENTRALIZED_HTTP,
                    cid = com.example.network.CryptoUtils.generateCid(newUrl),
                    title = host,
                    content = "",
                    contentType = "text/html",
                    sizeBytes = 0L,
                    latencyMs = 15L,
                    centralizedUrl = newUrl,
                    centralizedLatencyMs = 15L,
                    centralizedIp = "Direct High-Speed Stack",
                    verificationStatus = VerificationStatus.UNVERIFIED,
                    cryptographicHash = com.example.network.CryptoUtils.sha256(newUrl),
                    routedVia = "Direct High-Speed Web Stack: $host"
                )
            }
            return
        }
        if (newUrl.startsWith("http://") || newUrl.startsWith("https://")) {
            val host = try { java.net.URI(newUrl).host ?: newUrl } catch (_: Exception) { newUrl }
            if (com.example.util.BrowserTabWebViewManager.isSameUrl(current.url, newUrl)) return
            _currentResource.value = current.copy(
                url = newUrl,
                title = if (current.title.isBlank() || current.title == "HTTP Connection Error") host else current.title,
                centralizedUrl = newUrl,
                cryptographicHash = com.example.network.CryptoUtils.sha256(newUrl)
            )
        }
    }

    fun updateResourceTitle(newTitle: String) {
        val current = _currentResource.value
        if (current != null && newTitle.isNotBlank() && !newTitle.startsWith("http://") && !newTitle.startsWith("https://")) {
            _currentResource.value = current.copy(title = newTitle)
        }
    }

    fun resolveUrl(url: String? = null, overrideDisplayInput: String? = null) {
        _navigationSessionId.value = _navigationSessionId.value + 1
        val raw = url ?: _urlInput.value
        if (raw.isBlank()) {
            _currentResource.value = null
            _isLoading.value = false
            return
        }

        val normalized = normalizeUrlOrQuery(raw)
        val target = if (_desktopModeEnabled.value) {
            com.example.network.KaspaPrivacyEngine.convertMobileUrlToDesktop(normalized)
        } else {
            normalized
        }
        val extractedQuery = extractSearchQuery(target)
        val displayInput = overrideDisplayInput ?: if (!extractedQuery.isNullOrBlank()) {
            extractedQuery
        } else if (!raw.startsWith("http://", true) && !raw.startsWith("https://", true) && !raw.contains(".")) {
            raw
        } else {
            target
        }
        _urlInput.value = displayInput
        _isLoading.value = true

        val isHttp = target.startsWith("http://", ignoreCase = true) || target.startsWith("https://", ignoreCase = true)
        val currentSessionId = _navigationSessionId.value
        android.util.Log.d("BrowserGateway", "resolveUrl: start - raw='$raw', target='$target', isHttp=$isHttp, sessionId=$currentSessionId")

        // Instantly set resource so the WebView renders the website directly
        val httpHost = try { java.net.URI(target).host ?: target } catch (_: Exception) { target }
        _currentResource.value = ResolvedResource(
            url = target,
            resolvedProtocol = NetworkProtocol.CENTRALIZED_HTTP,
            cid = com.example.network.CryptoUtils.generateCid(target),
            title = if (!displayInput.isNullOrBlank()) displayInput else httpHost,
            content = "",
            contentType = "text/html",
            sizeBytes = 0L,
            latencyMs = 10L,
            centralizedUrl = target,
            centralizedLatencyMs = 10L,
            centralizedIp = "Direct High-Speed Stack",
            verificationStatus = VerificationStatus.UNVERIFIED,
            cryptographicHash = "",
            routedVia = "Direct High-Speed Web Stack: $httpHost"
        )

        appPrefs.edit()
            .putString("last_active_tab_url", target)
            .putString("last_active_tab_title", displayInput)
            .apply()
        savedStateHandle["active_tab_url"] = target
        savedStateHandle["active_tab_title"] = displayInput

        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (isHttp) {
                    // WebView handles native HTTP/HTTPS transport directly; byte throughput is measured via OS TrafficStats.
                    nodeManager.recordBrowserTraffic(0L, target)
                    try {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            database.trafficAuditDao().insertAudit(
                                com.example.data.TrafficAuditEntity(
                                    timestamp = System.currentTimeMillis(),
                                    url = target,
                                    protocol = if (nodeManager.isBrowserExitRoutingActive()) NetworkProtocol.DECENTRALIZED_P2P.name else NetworkProtocol.CENTRALIZED_HTTP.name,
                                    routeTaken = if (nodeManager.isBrowserExitRoutingActive()) {
                                        "Encrypted KZM2 Exit Peer: ${nodeManager.metrics.value.activeExitPeerName ?: httpHost}"
                                    } else {
                                        "Direct High-Speed Web Stack: $httpHost"
                                    },
                                    latencyMs = 10L,
                                    isTamperProof = false,
                                    verificationSummary = if (nodeManager.isBrowserExitRoutingActive()) {
                                        "Encrypted Exit Peer route (page body not hashed)"
                                    } else {
                                        "Standard HTTPS/HTTP WebView load (no content hash verification)"
                                    }
                                )
                            )
                        }
                    } catch (_: Exception) {}
                } else {
                    val result = resolver.resolve(target, _selectedProtocol.value, _desktopModeEnabled.value, _searchEngine.value.baseUrl)
                    if (_navigationSessionId.value == currentSessionId) {
                        _currentResource.value = result
                        verifyResourceIntegrity(notifyUser = false)

                        nodeManager.recordBrowserTraffic(result.sizeBytes.coerceAtLeast(0L), target)

                        if (result.resolvedProtocol == NetworkProtocol.DECENTRALIZED_P2P ||
                            result.resolvedProtocol == NetworkProtocol.HYBRID_COEXISTENCE) {
                            if (result.verificationStatus == VerificationStatus.VERIFIED_TAMPER_PROOF ||
                                result.verificationStatus == VerificationStatus.MIRROR_MATCHED) {
                                nodeManager.incrementCrossVerifications()
                            }
                        }
                    }
                }
                android.util.Log.d("BrowserGateway", "resolveUrl: finish - target='$target', sessionId=$currentSessionId")
            } catch (e: Exception) {
                android.util.Log.e("BrowserGateway", "resolveUrl: error resolving url", e)
                if (_navigationSessionId.value == currentSessionId) {
                    _statusMessage.value = "Failed to resolve: ${e.localizedMessage}"
                }
            } finally {
                if (!isHttp && _navigationSessionId.value == currentSessionId) {
                    _isLoading.value = false
                }
            }
        }
    }

    fun setIsLoading(loading: Boolean) {
        _isLoading.value = loading
    }

    fun recordBrowserTraffic(url: String, measuredBytes: Long = 0L) {
        nodeManager.recordBrowserTraffic(measuredBytes.coerceAtLeast(0L), url)
    }

    fun publishNewContent(
        title: String,
        content: String,
        slug: String,
        uiContext: Context? = null,
        onComplete: () -> Unit
    ) {
        if (content.isBlank()) {
            _statusMessage.value = "Content cannot be empty"
            return
        }

        val account = activeAccount.value

        viewModelScope.launch {
            _isLoading.value = true
            try {
                var authorAddress = ""
                var signature = ""

                if (account != null) {
                    val cleanSlug = DomainConstants.removeDomainSuffix(slug.trim().lowercase().replace(" ", "-"))
                    val cid = CryptoUtils.generateCid(content)
                    val protocolPrefix = if (cleanSlug.isNotEmpty()) "mesh://$cleanSlug | ${DomainConstants.formatDomain(cleanSlug)}" else "ipfs://$cid"
                    val prefix = if (_selectedNetwork.value.contains("Mainnet", ignoreCase = true)) "kaspa" else "kaspatest"
                    val normNet = SigningAuthorizationManager.canonicalKaspaNetworkId(prefix)
                    val walletPubHex = account.publicKeyHex.trim().removePrefix("0x").removePrefix("0X").lowercase()
                        .takeIf { it.matches(Regex("[0-9a-f]{64}")) }
                        ?: withContext(Dispatchers.IO) {
                            withVerifiedPassphraseBytes(account, prefix) { pBytes ->
                                CryptoUtils.withDecryptedSeedBytesForSigning(account = account) { mBytes ->
                                    val id = CryptoUtils.deriveKaspaPublicIdentity(mBytes, pBytes, prefix)
                                    id.publicKeyBytes.fill(0)
                                    id.publicKeyHex
                                }
                            }.getOrElse { throw it }
                        }
                    authorAddress = walletPubHex
                    val messageBytes = (content + protocolPrefix).toByteArray(Charsets.UTF_8)
                    val reviewHash = SigningAuthorizationManager.computeKaspaMsgReview(
                        messageBytes = messageBytes,
                        walletPubKey32 = CryptoUtils.hexToBytes(walletPubHex),
                        networkId = normNet
                    )
                    val ticket = authorizeSigningOperation(
                        uiContext = uiContext,
                        title = "Sign Mesh Publication",
                        subtitle = protocolPrefix,
                        opType = SigningAuthorizationManager.OP_KASPA_PERSONAL_MSG,
                        walletIdentity = walletPubHex,
                        networkId = normNet,
                        reviewHash = reviewHash,
                        origin = "Kazium Mesh Publisher"
                    )
                    signature = try {
                        withContext(Dispatchers.IO) {
                            withVerifiedPassphraseBytes(account, prefix) { pBytes ->
                                CryptoUtils.withEphemeralKaspaSigner(
                                    account = account,
                                    prefix = prefix,
                                    passphraseBytes = pBytes
                                ) { signer ->
                                    signer.signPersonalMessage(
                                        messageBytes = messageBytes,
                                        networkId = normNet,
                                        authorization = ticket
                                    )
                                }
                            }.getOrElse { throw it }
                        }
                    } finally {
                        ticket.revokeAndWipe()
                        messageBytes.fill(0)
                    }
                }

                val entity = nodeManager.publishContent(title, content, slug, authorAddress, signature)
                _statusMessage.value = "Published to decentralized swarm! CID: ${entity.cid.take(16)}..."
                _urlInput.value = entity.protocolPrefix
                _currentResource.value = resolver.resolve(entity.protocolPrefix, NetworkProtocol.HYBRID_COEXISTENCE)
                _activeTab.value = AppTab.BROWSER_GATEWAY
                onComplete()
            } catch (e: Exception) {
                _statusMessage.value = "Publish error: ${e.message ?: e.localizedMessage}"
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun verifyResourceIntegrity(notifyUser: Boolean = true) {
        val current = _currentResource.value ?: return
        if (current.content.isBlank() || current.cryptographicHash.isBlank()) {
            if (notifyUser) {
                _statusMessage.value = "Standard web page loads have no local payload hash to verify."
            }
            return
        }
        val calculatedHash = com.example.network.CryptoUtils.sha256(current.content)
        val isMatch = calculatedHash.equals(current.cryptographicHash, ignoreCase = true)

        if (isMatch) {
            if (notifyUser) {
                _statusMessage.value = "Cryptographic Verification Passed: SHA-256 matches content digest ($calculatedHash)."
            }
            nodeManager.incrementCrossVerifications()
        } else {
            if (notifyUser) {
                _statusMessage.value = "Warning: Hash mismatch detected between payload and content digest."
            }
        }
    }

    fun refreshPeerLatencies() {
        viewModelScope.launch {
            _statusMessage.value = "Testing connectivity to decentralized gateways..."
            nodeManager.pingAllPeers()
            _statusMessage.value = "Gateway ping complete. Latency and status updated."
        }
    }

    fun togglePin(cid: String) {
        viewModelScope.launch {
            nodeManager.togglePin(cid)
        }
    }

    fun deleteContent(cid: String) {
        viewModelScope.launch {
            nodeManager.deletePinned(cid)
        }
    }

    fun toggleDaemon() {
        nodeManager.toggleDaemon()
    }

    fun startDaemon() {
        nodeManager.startDaemon()
    }

    fun stopDaemon() {
        nodeManager.stopDaemon()
    }

    fun scanLocalNsdNetwork() {
        _statusMessage.value = "Starting NsdManager mDNS scan on local network..."
        nodeManager.scanLocalNetwork()
    }

    fun connectToP2PPeer(host: String, port: Int) {
        viewModelScope.launch {
            _statusMessage.value = "Connecting to P2P peer at $host:$port..."
            val result = nodeManager.connectToPeer(host, port)
            if (result.success) {
                _statusMessage.value = "Encrypted P2P link established with ${result.nodeName} (${result.latencyMs}ms)"
            } else {
                _statusMessage.value = "P2P Connection failed: ${result.errorMessage}"
            }
        }
    }

    fun setAllowExitRelay(enabled: Boolean) {
        nodeManager.setAllowExitRelay(enabled)
        _statusMessage.value = if (enabled) {
            "Exit Relay enabled · Peers can tunnel public internet requests through this node"
        } else {
            "Exit Relay disabled · Local content & discovery only"
        }
    }

    fun setWifiOnlyRelay(wifiOnly: Boolean) {
        nodeManager.setWifiOnlyRelay(wifiOnly)
    }

    fun setAllowInternetConnections(enabled: Boolean) {
        nodeManager.setAllowInternetConnections(enabled)
        _statusMessage.value = if (enabled) {
            "Internet connections enabled · Requesting router port mapping"
        } else {
            "Internet connections disabled · Closing router port mapping"
        }
    }

    fun setAllowRemoteExitPeers(enabled: Boolean) {
        nodeManager.setAllowRemoteExitPeers(enabled)
        _statusMessage.value = if (enabled) {
            "Exit relay now accepts peers from the internet (Ports 80/443 only)"
        } else {
            "Exit relay restricted to peers on the same local network"
        }
    }

    fun setAllowRelayForwarding(enabled: Boolean) {
        nodeManager.setAllowRelayForwarding(enabled)
        _statusMessage.value = if (enabled) {
            "Relay forwarding enabled · Relaying traffic for other Kazium nodes"
        } else {
            "Relay forwarding disabled · Direct peer requests only"
        }
    }

    fun usePeerAsInternetExit(peer: PeerEntity) {
        val ok = nodeManager.connectBrowserToExitPeer(peer)
        _statusMessage.value = if (ok) {
            "Browser traffic routed via encrypted Exit Peer: ${peer.name}"
        } else {
            "Peer has no direct IP/port multiaddress for Exit tunneling"
        }
    }

    fun setUseExitPeerForBrowser(enabled: Boolean) {
        nodeManager.setUseExitPeerForBrowser(enabled)
    }

    fun disconnectExitPeer() {
        nodeManager.disconnectBrowserExitPeer()
        _statusMessage.value = "Disconnected Exit Peer · Browser using direct connection"
    }

    fun syncPeersFromRemotePeer(host: String, port: Int) {
        viewModelScope.launch {
            val count = nodeManager.syncPeersFromRemote(host, port)
            _statusMessage.value = if (count > 0) {
                "Synced $count verified peer(s) via P2P gossip"
            } else {
                "No additional reachable peers reported by $host:$port"
            }
        }
    }

    fun clearAuditLogs(): Job {
        return viewModelScope.launch(Dispatchers.IO) {
            database.trafficAuditDao().clearAudits()
            _statusMessage.value = "Audit logs cleared."
        }
    }

    fun clearBrowsingData(context: android.content.Context) {
        viewModelScope.launch {
            // 1. Clear Database History
            database.historyDao().clearAll()
            // 2. Clear System Cookies
            android.webkit.CookieManager.getInstance().removeAllCookies(null)
            android.webkit.CookieManager.getInstance().flush()
            // 3. Clear Web Storage (LocalStorage, IndexedDB)
            android.webkit.WebStorage.getInstance().deleteAllData()
            // 4. Clear Kazview isolated Stealth profile if active
            com.example.engine.BrowserEngineManager.clearStealthProfile()
            
            _statusMessage.value = "Browsing data, cookies, and cache cleared (saved logins preserved)"
        }
    }

    fun addDownload(id: Long, fileName: String, url: String) {
        val newDownload = ActiveDownload(
            downloadId = id,
            fileName = fileName,
            url = url,
            progress = 0.02f,
            bytesDownloaded = 0L,
            bytesTotal = 0L,
            status = "Downloading"
        )
        _activeDownloads.value = _activeDownloads.value.filter { it.downloadId != id } + newDownload
    }

    fun updateDownloadFileName(id: Long, newFileName: String) {
        _activeDownloads.value = _activeDownloads.value.map {
            if (it.downloadId == id) it.copy(fileName = newFileName) else it
        }
    }

    fun updateDownloadProgress(id: Long, progress: Float, bytesDownloaded: Long, bytesTotal: Long, status: String) {
        _activeDownloads.value = _activeDownloads.value.map {
            if (it.downloadId == id) {
                it.copy(
                    progress = progress,
                    bytesDownloaded = bytesDownloaded,
                    bytesTotal = bytesTotal,
                    status = status
                )
            } else it
        }
    }

    fun saveBase64ImageDownload(
        context: android.content.Context,
        downloadId: Long,
        dataUrl: String,
        fileName: String
    ) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val appDownloadsDir = context.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS)
                ?: context.filesDir
            try {
                updateDownloadProgress(downloadId, 0.1f, 0L, 0L, "Saving")
                val commaIndex = dataUrl.indexOf(',')
                var mimeFromData: String? = null
                val bytes = if (commaIndex != -1) {
                    val metadata = dataUrl.substring(5, commaIndex)
                    mimeFromData = metadata.split(";").firstOrNull()?.trim()
                    val rawData = dataUrl.substring(commaIndex + 1)
                    if (metadata.contains("base64", ignoreCase = true)) {
                        android.util.Base64.decode(rawData, android.util.Base64.DEFAULT)
                    } else {
                        java.net.URLDecoder.decode(rawData, "UTF-8").toByteArray(Charsets.UTF_8)
                    }
                } else {
                    android.util.Base64.decode(dataUrl, android.util.Base64.DEFAULT)
                }

                var actualFileName = fileName
                val mimeType = resolveUniversalMimeType(actualFileName, mimeFromData)
                if (!actualFileName.contains(".")) {
                    val ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType)
                    if (!ext.isNullOrBlank()) {
                        actualFileName = "$actualFileName.$ext"
                        updateDownloadFileName(downloadId, actualFileName)
                    }
                }

                val targetFile = java.io.File(appDownloadsDir, actualFileName)
                targetFile.outputStream().use { fos ->
                    fos.write(bytes)
                    fos.flush()
                }

                // Register with System DownloadManager so OS posts completed notification and shows in Downloads app
                try {
                    val dm = context.getSystemService(android.content.Context.DOWNLOAD_SERVICE) as? android.app.DownloadManager
                    @Suppress("DEPRECATION")
                    dm?.addCompletedDownload(
                        actualFileName,
                        "Downloaded via Kazium",
                        true,
                        mimeType,
                        targetFile.absolutePath,
                        bytes.size.toLong(),
                        true
                    )
                } catch (_: Exception) {}

                // Export to public MediaStore downloads so file is visible in device system Downloads app and gallery
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    val values = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, actualFileName)
                        put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mimeType)
                        put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
                    }
                    val uri = context.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    if (uri != null) {
                        context.contentResolver.openOutputStream(uri)?.use { os ->
                            os.write(bytes)
                        }
                    }
                } else {
                    val publicDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                    if (publicDir.exists() || publicDir.mkdirs()) {
                        val publicFile = java.io.File(publicDir, actualFileName)
                        publicFile.outputStream().use { os ->
                            os.write(bytes)
                        }
                        android.media.MediaScannerConnection.scanFile(context, arrayOf(publicFile.absolutePath), arrayOf(mimeType), null)
                    }
                }
                updateDownloadProgress(downloadId, 1.0f, bytes.size.toLong(), bytes.size.toLong(), "Success")
            } catch (e: Exception) {
                updateDownloadProgress(downloadId, 0f, 0L, 0L, "Failed: ${e.message}")
            }
        }
    }

    fun startDownload(
        context: android.content.Context,
        downloadId: Long,
        urlStr: String,
        fileName: String,
        cookies: String? = null,
        userAgent: String? = null,
        referer: String? = null
    ) {
        if (urlStr.startsWith("data:", ignoreCase = true)) {
            saveBase64ImageDownload(context, downloadId, urlStr, fileName)
            return
        }

        // Use ViewModel-level IO scope to ensure download survives screen transitions cleanly
        viewModelScope.launch(Dispatchers.IO) {
            var streamSuccess = false
            val appDownloadsDir = context.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS)
                ?: context.filesDir
            var activeFileName = fileName.replace(Regex("[/\\\\?%*:|\"<>]"), "_")
            var targetFile = java.io.File(appDownloadsDir, activeFileName)

            try {
                updateDownloadProgress(downloadId, 0.02f, 0L, 0L, "Downloading")
                var currentUrl = urlStr
                var redirectCount = 0
                var connection: java.net.HttpURLConnection? = null

                while (redirectCount < 8) {
                    val url = java.net.URL(currentUrl)
                    connection = url.openConnection() as java.net.HttpURLConnection
                    connection.instanceFollowRedirects = true
                    connection.connectTimeout = 20000
                    connection.readTimeout = 45000
                    connection.requestMethod = "GET"
                    val defaultUa = "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"
                    connection.setRequestProperty("User-Agent", if (!userAgent.isNullOrBlank()) userAgent else defaultUa)
                    if (!cookies.isNullOrBlank()) {
                        connection.setRequestProperty("Cookie", cookies)
                    }
                    if (!referer.isNullOrBlank()) {
                        connection.setRequestProperty("Referer", referer)
                    }
                    connection.setRequestProperty("Accept-Encoding", "identity")
                    connection.connect()

                    val responseCode = connection.responseCode
                    if (responseCode in 300..399) {
                        val newUrl = connection.getHeaderField("Location")
                        if (!newUrl.isNullOrBlank()) {
                            currentUrl = if (newUrl.startsWith("http", ignoreCase = true)) newUrl else {
                                val base = java.net.URL(currentUrl)
                                java.net.URL(base, newUrl).toString()
                            }
                            redirectCount++
                            connection.disconnect()
                            continue
                        }
                    }
                    break
                }

                val conn = connection
                if (conn != null && conn.responseCode in 200..299) {
                    val serverContentType = conn.contentType
                    val disposition = conn.getHeaderField("Content-Disposition")
                    val extractedName = extractFilenameFromDisposition(disposition)

                    if (!extractedName.isNullOrBlank()) {
                        activeFileName = extractedName.replace(Regex("[/\\\\?%*:|\"<>]"), "_")
                    } else if (activeFileName.endsWith(".bin", ignoreCase = true) || !activeFileName.contains(".")) {
                        // Check if server provides a recognizable Content-Type to enrich extension
                        val cleanMime = serverContentType?.split(";")?.firstOrNull()?.trim()
                        val extFromMime = if (!cleanMime.isNullOrBlank()) {
                            android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(cleanMime)
                        } else null
                        if (!extFromMime.isNullOrBlank()) {
                            val baseName = if (activeFileName.endsWith(".bin", ignoreCase = true)) {
                                activeFileName.removeSuffix(".bin")
                            } else activeFileName
                            activeFileName = "$baseName.$extFromMime"
                        }
                    }

                    if (activeFileName != fileName) {
                        updateDownloadFileName(downloadId, activeFileName)
                        targetFile = java.io.File(appDownloadsDir, activeFileName)
                    }

                    val totalBytes = conn.contentLengthLong.let { if (it > 0) it else 0L }
                    
                    var bytesDownloaded = 0L
                    val buffer = ByteArray(65536)
                    var bytesRead: Int
                    val inputStream = conn.inputStream
                    val outputStream = java.io.FileOutputStream(targetFile)

                    var lastUpdate = System.currentTimeMillis()

                    while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                        outputStream.write(buffer, 0, bytesRead)
                        bytesDownloaded += bytesRead
                        val now = System.currentTimeMillis()
                        if (now - lastUpdate > 120) {
                            lastUpdate = now
                            val progress = if (totalBytes > 0) {
                                (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0.02f, 0.99f)
                            } else {
                                (1f - (1f / (1f + bytesDownloaded.toFloat() / 1000000f))) * 0.95f
                            }
                            updateDownloadProgress(downloadId, progress, bytesDownloaded, totalBytes, "Downloading")
                        }
                    }
                    outputStream.flush()
                    outputStream.close()
                    inputStream.close()
                    conn.disconnect()

                    val finalTotal = if (totalBytes > 0) totalBytes else bytesDownloaded
                    updateDownloadProgress(downloadId, 1.0f, bytesDownloaded, finalTotal, "Success")
                    streamSuccess = true

                    val mimeType = resolveUniversalMimeType(activeFileName, serverContentType)

                    // Register with System DownloadManager so OS posts completed notification and shows in Downloads app
                    try {
                        val dm = context.getSystemService(android.content.Context.DOWNLOAD_SERVICE) as? android.app.DownloadManager
                        @Suppress("DEPRECATION")
                        dm?.addCompletedDownload(
                            activeFileName,
                            "Downloaded via Kazium",
                            true,
                            mimeType,
                            targetFile.absolutePath,
                            bytesDownloaded,
                            true
                        )
                    } catch (_: Exception) {}

                    // Export to public MediaStore downloads so file is visible in device system Downloads app and third party viewers
                    try {
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                            val values = android.content.ContentValues().apply {
                                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, activeFileName)
                                put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mimeType)
                                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
                            }
                            val uri = context.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                            if (uri != null) {
                                context.contentResolver.openOutputStream(uri)?.use { os ->
                                    java.io.FileInputStream(targetFile).use { isStream ->
                                        isStream.copyTo(os)
                                    }
                                }
                            }
                        } else {
                            val publicDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                            if (publicDir.exists() || publicDir.mkdirs()) {
                                val publicFile = java.io.File(publicDir, activeFileName)
                                java.io.FileInputStream(targetFile).use { isStream ->
                                    java.io.FileOutputStream(publicFile).use { os ->
                                        isStream.copyTo(os)
                                    }
                                }
                                android.media.MediaScannerConnection.scanFile(context, arrayOf(publicFile.absolutePath), arrayOf(mimeType), null)
                            }
                        }
                    } catch (_: Exception) {}

                    // Scan file so MediaStore and Files app recognize any format immediately
                    try {
                        android.media.MediaScannerConnection.scanFile(
                            context,
                            arrayOf(targetFile.absolutePath),
                            arrayOf(mimeType),
                            null
                        )
                    } catch (_: Exception) {}
                }
            } catch (_: Exception) {
            }

            if (!streamSuccess) {
                try {
                    if (targetFile.exists()) {
                        targetFile.delete()
                    }
                } catch (_: Exception) {}
                updateDownloadProgress(downloadId, 0f, 0L, 0L, "Failed")
            }
        }
    }

    fun startMonitoringDownload(context: android.content.Context, downloadId: Long, fileName: String = "") {
        viewModelScope.launch {
            val dm = context.getSystemService(android.content.Context.DOWNLOAD_SERVICE) as android.app.DownloadManager
            var downloading = true
            var attempts = 0
            val maxAttempts = 120
            val targetFile = if (fileName.isNotBlank()) {
                java.io.File(
                    android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS),
                    fileName
                )
            } else null

            while (downloading) {
                kotlinx.coroutines.delay(1000)
                attempts++
                val query = android.app.DownloadManager.Query().setFilterById(downloadId)
                val cursor = try { dm.query(query) } catch (e: Exception) { null }
                if (cursor != null && cursor.moveToFirst()) {
                    val bytesDownloadedIndex = cursor.getColumnIndex(android.app.DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                    val bytesTotalIndex = cursor.getColumnIndex(android.app.DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                    val statusIndex = cursor.getColumnIndex(android.app.DownloadManager.COLUMN_STATUS)
                    
                    val bytesDownloaded = if (bytesDownloadedIndex != -1) cursor.getLong(bytesDownloadedIndex) else 0L
                    val bytesTotal = if (bytesTotalIndex != -1) cursor.getLong(bytesTotalIndex) else 0L
                    val statusInt = if (statusIndex != -1) cursor.getInt(statusIndex) else android.app.DownloadManager.STATUS_FAILED
                    
                    val calculatedProgress = if (bytesTotal > 0) bytesDownloaded.toFloat() / bytesTotal.toFloat() else 0f
                    val statusStr = when (statusInt) {
                        android.app.DownloadManager.STATUS_RUNNING -> "Downloading"
                        android.app.DownloadManager.STATUS_SUCCESSFUL -> "Success"
                        android.app.DownloadManager.STATUS_FAILED -> "Failed"
                        android.app.DownloadManager.STATUS_PENDING -> "Downloading"
                        android.app.DownloadManager.STATUS_PAUSED -> "Downloading"
                        else -> "Downloading"
                    }

                    val activeProgress = if (statusStr == "Downloading" && calculatedProgress < 0.05f) 0.05f else calculatedProgress
                    
                    if (statusInt == android.app.DownloadManager.STATUS_SUCCESSFUL) {
                        val finalSize = if (bytesTotal > 0) bytesTotal else (targetFile?.length() ?: bytesDownloaded)
                        updateDownloadProgress(downloadId, 1.0f, finalSize, finalSize, "Success")
                        downloading = false
                    } else if (statusInt == android.app.DownloadManager.STATUS_FAILED) {
                        updateDownloadProgress(downloadId, 0f, bytesDownloaded, bytesTotal, "Failed")
                        downloading = false
                    } else {
                        updateDownloadProgress(downloadId, activeProgress, bytesDownloaded, bytesTotal, statusStr)
                    }
                    cursor.close()
                } else {
                    cursor?.close()
                    if (targetFile != null && targetFile.exists() && targetFile.length() > 0) {
                        val length = targetFile.length()
                        updateDownloadProgress(downloadId, 1.0f, length, length, "Success")
                        downloading = false
                    } else if (attempts >= maxAttempts) {
                        updateDownloadProgress(downloadId, 0f, 0L, 0L, "Failed")
                        downloading = false
                    }
                }
            }
        }
    }

    fun triggerRealTestDownload(context: android.content.Context) {
        val testUrl = "https://proof.ovh.net/files/10Mb.dat"
        val filename = "test_10mb.dat"
        val downloadId = System.currentTimeMillis()
        addDownload(downloadId, filename, testUrl)
        startDownload(context, downloadId, testUrl, filename)
        _statusMessage.value = "Real download initiated: $filename"
    }

    fun redownload(context: android.content.Context, url: String, filename: String) {
        val downloadId = System.currentTimeMillis()
        val cookies = try {
            android.webkit.CookieManager.getInstance().getCookie(url)
        } catch (_: Exception) {
            null
        }
        addDownload(downloadId, filename, url)
        startDownload(context, downloadId, url, filename, cookies)
        _statusMessage.value = "Redownload started: $filename"
    }

    fun setDetectedPwa(
        title: String,
        url: String,
        iconUrl: String?,
        manifestUrl: String? = null,
        hasManifest: Boolean = false
    ) {
        if (url.isNotBlank() && (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("kas://") || url.startsWith("mesh://"))) {
            _currentPagePwa.value = com.example.network.InstalledPwa(
                id = "pwa_${url.hashCode()}",
                name = title.ifBlank { "Web App" },
                url = url,
                iconUrl = iconUrl,
                manifestUrl = manifestUrl,
                hasManifest = hasManifest
            )
        }
    }

    fun installCurrentPwa(context: android.content.Context) {
        val current = _currentPagePwa.value ?: run {
            val url = _urlInput.value
            val title = _currentResource.value?.title ?: if (url.isNotBlank()) url else "Web App"
            if (url.isNotBlank()) com.example.network.InstalledPwa("pwa_${url.hashCode()}", title, url) else null
        } ?: run {
            android.widget.Toast.makeText(context, "No active web page loaded to install", android.widget.Toast.LENGTH_SHORT).show()
            return
        }

        viewModelScope.launch {
            _statusMessage.value = "Checking PWA support and downloading website logo..."
            val result = com.example.network.PwaShortcutHelper.installWebsitePwa(
                context = context,
                url = current.url,
                fallbackTitle = current.name,
                manifestUrl = current.manifestUrl,
                iconUrl = current.iconUrl
            )
            _statusMessage.value = result.second
            if (result.first) {
                val existing = _installedPwas.value.filter { it.url != current.url }
                _installedPwas.value = listOf(current) + existing
                saveInstalledPwas(_installedPwas.value)
            }
        }
    }

    fun installPwa(
        context: android.content.Context,
        title: String,
        url: String,
        manifestUrl: String? = null,
        iconUrl: String? = null
    ) {
        viewModelScope.launch {
            _statusMessage.value = "Checking PWA support and downloading website logo..."
            val currentPwa = _currentPagePwa.value
            val targetManifestUrl = manifestUrl ?: if (currentPwa?.url == url) currentPwa.manifestUrl else null
            val targetIconUrl = iconUrl ?: if (currentPwa?.url == url) currentPwa.iconUrl else null

            val result = com.example.network.PwaShortcutHelper.installWebsitePwa(
                context = context,
                url = url,
                fallbackTitle = title,
                manifestUrl = targetManifestUrl,
                iconUrl = targetIconUrl
            )
            _statusMessage.value = result.second
            if (result.first) {
                val pwa = com.example.network.InstalledPwa("pwa_${url.hashCode()}", title, url, targetIconUrl, targetManifestUrl, true)
                val existing = _installedPwas.value.filter { it.url != url }
                _installedPwas.value = listOf(pwa) + existing
                saveInstalledPwas(_installedPwas.value)
            }
        }
    }

    fun removeInstalledPwa(id: String) {
        _installedPwas.value = _installedPwas.value.filter { it.id != id }
        saveInstalledPwas(_installedPwas.value)
        _statusMessage.value = "Removed PWA from library"
    }

    fun refreshInstalledPwas() {
        _installedPwas.value = loadInstalledPwas()
        _statusMessage.value = "Updated installed PWAs"
    }

    fun installApkFile(context: android.content.Context, downloadId: Long, fileName: String): Pair<Boolean, String> {
        val result = com.example.network.PwaShortcutHelper.installApk(context, downloadId, fileName)
        _statusMessage.value = result.second
        return result
    }

    fun createDownloadShortcut(context: android.content.Context, fileName: String, url: String, downloadId: Long): Pair<Boolean, String> {
        val result = com.example.network.PwaShortcutHelper.createDownloadShortcut(context, fileName, url, downloadId)
        _statusMessage.value = result.second
        return result
    }

    /**
     * Regex-based validator for Kaspa network addresses entered in the browser's URL bar.
     * Validates Mainnet (kaspa), Testnet (kaspatest), Devnet (kaspadev), and Simnet (kaspasim)
     * CashAddr payloads conforming to standard 61-char (Schnorr/P2SH) and 63-char (ECDSA) lengths.
     */
    fun validateKaspaAddress(input: String): KaspaAddressValidationResult =
        Companion.validateKaspaAddress(input)

    fun isValidKaspaAddress(input: String): Boolean =
        Companion.isValidKaspaAddress(input)

}
