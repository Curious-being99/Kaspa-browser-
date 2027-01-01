package com.example.blood

import android.content.Context
import android.webkit.WebView
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.webkit.WebViewFeature
import com.example.engine.BrowserEngineManager
import com.example.util.BrowserTabWebViewManager
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "KazviewBloodCoordinator"

/**
 * Versioned, bounded two-way protocol between the Blood browser model and the
 * Android Kazview coordinator. Android remains the executor for platform APIs;
 * Blood receives explicit capability and applied-state reports.
 */
internal class KazviewBloodCoordinator(
    context: Context,
    private val postEvent: (Int, ByteArray) -> Boolean
) {
    private val appContext = context.applicationContext ?: context
    private val revision = AtomicLong(0L)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var tabManager: BrowserTabWebViewManager? = null
    @Volatile private var activeTabId: (() -> String?)? = null
    @Volatile private var requestHibernation: (((Boolean) -> Unit) -> Unit)? = null
    @Volatile private var capabilityAdapter: AndroidBrowserCapabilityAdapter? = null

    /** Android remains authoritative for WebView lifecycle and security decisions. */
    fun attachTabs(
        manager: BrowserTabWebViewManager,
        activeTabProvider: () -> String?,
        onHibernationRequested: ((Boolean) -> Unit) -> Unit
    ) {
        tabManager = manager
        activeTabId = activeTabProvider
        requestHibernation = onHibernationRequested
        capabilityAdapter?.close()
        capabilityAdapter = AndroidBrowserCapabilityAdapter(appContext, manager) { completion ->
            postEvent(EVENT_BLOOD_SERVICE_COMPLETION, completion.toJson().toByteArray(Charsets.UTF_8))
        }
        publishSnapshot()
    }

    /** Android remains authoritative for WebView lifecycle and security decisions. */
    fun publishSnapshot(): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            val posted = mainHandler.post { publishSnapshot() }
            if (!posted) logWarn("Unable to schedule browser snapshot on the main thread")
            return posted
        }
        return try {
            publishSnapshotOnMain()
        } catch (t: Throwable) {
            logWarn("Failed to publish browser snapshot", t)
            false
        }
    }

    private fun publishSnapshotOnMain(): Boolean {
        val status = BrowserEngineManager.engineStatus.value
        val manager = tabManager
        val activeId = runCatching { activeTabId?.invoke() }.getOrNull()
        val capabilities = JSONObject().apply {
            put("multi_process", status.isMultiProcess)
            put("webauthn", status.supportsWebAuthn)
            put("document_start_script", status.supportsDocumentStartScript)
            put("web_message_listener", status.supportsWebMessageListener)
            put("proxy_override", status.supportsProxyOverride)
            put("back_forward_cache", runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.BACK_FORWARD_CACHE) }.getOrDefault(false))
            put("back_forward_cache_settings", runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.BACK_FORWARD_CACHE_SETTINGS) }.getOrDefault(false))
            put("speculative_loading", runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.SPECULATIVE_LOADING) }.getOrDefault(false))
            put("offscreen_pre_raster", runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.OFF_SCREEN_PRERASTER) }.getOrDefault(false))
            put("attribution_registration_behavior", runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.ATTRIBUTION_REGISTRATION_BEHAVIOR) }.getOrDefault(false))
            put("requested_with_header_allowlist", runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST) }.getOrDefault(false))
            put("multi_profile", status.multiProfileSupported)
            put("renderer_process_warmup", runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.WARM_UP_RENDERER_PROCESS) }.getOrDefault(false))
            put("url_prefetch", status.supportsUrlPrefetch)
            put("url_prerender", status.supportsUrlPrerender)
            put("service_worker", runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE) }.getOrDefault(false))
        }
        val metrics = JSONObject().apply {
            put("startup_duration_ms", status.startupDurationMs)
            put("ui_blocking_locations_count", status.uiBlockingLocationsCount)
            put("quic_hints_count", status.quicHintsCount)
            put("preconnect_count", status.preconnectCount)
            put("prefetch_attempts_count", status.prefetchAttemptsCount)
            put("prerender_attempts_count", status.prerenderAttemptsCount)
            put("prerender_activations_count", status.prerenderActivationsCount)
            put("prerender_cancelled_count", status.prerenderCancelledCount)
            put("memory_evictions_count", status.memoryEvictionsCount)
            put("mmap_warm_count", status.mmapWarmCount)
            put("manifest_warm_count", status.manifestWarmCount)
            put("visual_commits_count", status.visualCommitsCount)
            put("last_first_paint_ms", status.lastFirstPaintMs)
            put("last_ttfb_ms", status.lastTtfbMs)
            put("last_dom_interactive_ms", status.lastDomInteractiveMs)
            put("last_fcp_ms", status.lastFcpMs)
            put("frozen_tabs_count", status.frozenTabsCount)
            put("hibernated_tabs_count", status.hibernatedTabsCount)
        }
        val runtime = JSONObject().apply {
            put("startup_state", status.asyncStartupState)
            put("startup_complete", status.asyncStartupState != "Pending" && status.asyncStartupState.isNotBlank())
            put("standby_renderer_ready", status.standbyRendererReady)
            put("standby_renderer_available", status.standbyRendererReady)
            put("stealth_profile_active", status.stealthProfileActive)
            put("native_engine_mode", status.nativeEngineMode)
            put("passkey_support_mode", status.passkeySupportMode)
            put("passkey_downgraded_by_system", status.passkeyDowngradedBySystem)
            put("webauthn_enabled", status.supportsWebAuthn)
            put("back_forward_cache_enabled", status.backForwardCacheEnabled)
            put("speculative_web_settings_enabled", status.speculativeWebSettingsEnabled)
            put("attribution_privacy_disabled", status.attributionPrivacyDisabled)
            put("offscreen_pre_raster_enabled", status.offscreenPreRasterEnabled)
            put("multi_profile_supported", status.multiProfileSupported)
            put("has_set_origin_permission", status.hasSetOriginPermission)
            put("is_debug_signed", status.isDebugSigned)
            put("is_default_browser_role_held", status.isDefaultBrowserRoleHeld)
            put("async_startup_duration_ms", status.startupDurationMs)
            put("ui_blocking_locations_count", status.uiBlockingLocationsCount)
            put("webview_package", status.webViewPackage)
            put("webview_version", status.webViewVersion)
            put("package_name", status.packageName)
            put("signing_sha256", status.signingSha256)
            put("custom_tabs_provider", status.customTabsProvider ?: "")
        }
        val tabs = JSONArray()
        manager?.getAllWebViews()?.forEach { (id, webView) ->
            if (id.length <= MAX_TAB_ID_CHARS) {
                tabs.put(tabSnapshot(id, webView, id == activeId, manager))
            }
        }
        val json = JSONObject().apply {
            put("protocol_version", PROTOCOL_VERSION)
            put("revision", revision.incrementAndGet())
            put("active_tab_id", activeId.orEmpty())
            put("tab_count", tabs.length())
            put("capabilities", capabilities)
            put("metrics", metrics)
            put("runtime", runtime)
            put("tabs", tabs)
        }.toString()
        if (json.length > MAX_SNAPSHOT_CHARS) {
            logWarn("Snapshot rejected: payload exceeds $MAX_SNAPSHOT_CHARS characters")
            return false
        }
        return postEvent(EVENT_KAZVIEW_SNAPSHOT, json.toByteArray(Charsets.UTF_8))
    }

    private fun tabSnapshot(
        id: String,
        webView: WebView,
        active: Boolean,
        manager: BrowserTabWebViewManager
    ): JSONObject = JSONObject().apply {
        put("tab_id", id)
        put("profile_id", if (id.contains("incognito", true)) "stealth" else "default")
        put("is_active", active)
        put("is_loading", webView.progress in 1..99)
        put("can_go_back", webView.canGoBack())
        put("can_go_forward", webView.canGoForward())
        put("is_frozen", manager.isTabFrozen(id))
        put("is_hibernated", false)
        put("progress_percent", webView.progress)
        put("scroll_x", webView.scrollX)
        put("scroll_y", webView.scrollY)
        put("history_entry_count", webView.copyBackForwardList().size)
        put("url", webView.url.orEmpty().take(MAX_URL_CHARS))
        put("title", webView.title.orEmpty().take(MAX_TITLE_CHARS))
    }

    /** Android remains authoritative for WebView lifecycle and security decisions. */
    fun handleCommand(command: Int, rawJson: String): Boolean {
        if (rawJson.length > MAX_REQUEST_CHARS) {
            logWarn("Coordinator command $command rejected: payload exceeds $MAX_REQUEST_CHARS characters")
            return false
        }
        if (command == CMD_SERVICE_REQUEST) {
            return capabilityAdapter?.submitJson(rawJson) == true
        }
        val request = try { JSONObject(rawJson) } catch (t: Exception) {
            logWarn("Coordinator command $command contains malformed JSON", t)
            return false
        }
        if (request.optInt("protocol_version", -1) != PROTOCOL_VERSION) return false
        val url = request.optString("url", "")
        val tabId = request.optString("tab_id", "")
        val reason = request.optString("reason", "Blood coordinator request").take(256)
        if (url.length > MAX_URL_CHARS || tabId.length > MAX_TAB_ID_CHARS) return false
        val privacyMode = request.optBoolean("privacy_mode", false)
        val requestId = request.optLong("request_id", 0L)
        if (requestId <= 0L) return false
        val webView = tabManager?.getWebView(tabId)
        val handled = try {
            when (command) {
                CMD_REFRESH_STATUS -> {
                    BrowserEngineManager.refreshEngineStatus(appContext)
                    true
                }
                CMD_WARM_UP -> {
                    BrowserEngineManager.warmUpEngineAsync(appContext) { publishSnapshot() }
                    true
                }
                CMD_APPLY_PROFILE_OPTIMIZATIONS -> {
                    BrowserEngineManager.applyProfileOptimizations()
                    true
                }
                CMD_PREPARE_STANDBY -> {
                    BrowserEngineManager.prepareStandbyWebView(appContext, privacyMode) { ready ->
                        publishSnapshot()
                        postCommandResult(command, requestId, ready)
                    }
                    true
                }
                CMD_EVICT_STANDBY -> BrowserEngineManager.evictStandbyWebView()
                CMD_PRECONNECT -> BrowserEngineManager.preconnectOrigin(url, privacyMode)
                CMD_SCHEDULE_SPECULATIVE_LOAD -> {
                    val active = webView ?: activeTabId?.invoke()?.let { tabManager?.getWebView(it) }
                    active != null && BrowserEngineManager.scheduleSpeculativePreload(
                        appContext, url, active, allowPrerender = !privacyMode, isPrivacyBlocked = privacyMode
                    )
                }
                CMD_CANCEL_SPECULATIVE_WORK -> BrowserEngineManager.cancelSpeculativeWork(reason)
                CMD_CLEAR_SITE_DATA -> {
                    if (url.isBlank()) false else {
                        BrowserEngineManager.clearSiteData(url) { publishSnapshot() }
                        true
                    }
                }
                CMD_OPEN_CUSTOM_TAB -> BrowserEngineManager.openInCustomTab(appContext, url)
                CMD_PAUSE_TAB -> if (tabId.isBlank()) false else {
                    tabManager?.pauseTab(tabId)
                    tabManager?.hasWebView(tabId) == true
                }
                CMD_RESUME_TAB -> if (tabId.isBlank()) false else {
                    tabManager?.resumeTab(tabId)
                    tabManager?.hasWebView(tabId) == true
                }
                CMD_SAVE_TAB_STATE -> if (tabId.isBlank()) false else {
                    tabManager?.saveTabBundle(tabId) != null
                }
                CMD_DESTROY_TAB -> if (tabId.isBlank()) false else {
                    val exists = tabManager?.hasWebView(tabId) == true
                    if (exists) tabManager?.destroyTab(tabId, reason)
                    exists
                }
                // The ViewModel captures on the UI thread, commits all tab rows
                // in one Room transaction, then destroys only unchanged WebViews.
                CMD_HIBERNATE_COLD_TABS -> {
                    val callback = requestHibernation ?: return false
                    callback { succeeded ->
                        postCommandResult(command, requestId, succeeded)
                        publishSnapshot()
                    }
                    true
                }
                else -> return false
            }
        } catch (t: Throwable) {
            logWarn("Coordinator command $command failed", t)
            false
        }
        if (command != CMD_PREPARE_STANDBY && command != CMD_HIBERNATE_COLD_TABS) postCommandResult(command, requestId, handled)
        publishSnapshot()
        return handled
    }

    /** Android remains authoritative for WebView lifecycle and security decisions. */
    fun close() {
        capabilityAdapter?.close()
        capabilityAdapter = null
        tabManager = null
        activeTabId = null
        requestHibernation = null
    }

    private fun logWarn(msg: String, t: Throwable? = null) {
        Log.w(TAG, msg, t)
    }

    private fun postCommandResult(command: Int, requestId: Long, accepted: Boolean) {
        val result = JSONObject().apply {
            put("protocol_version", PROTOCOL_VERSION)
            put("request_id", requestId)
            put("command", command)
            put("accepted", accepted)
        }.toString()
        postEvent(EVENT_KAZVIEW_COMMAND_RESULT, result.toByteArray(Charsets.UTF_8))
    }

    companion object {
        const val PROTOCOL_VERSION = 1
        const val CMD_SERVICE_REQUEST = 1017
        const val EVENT_BLOOD_SERVICE_COMPLETION = 7
        const val EVENT_KAZVIEW_SNAPSHOT = 5
        const val EVENT_KAZVIEW_COMMAND_RESULT = 6
        const val CMD_REFRESH_STATUS = 1001
        const val CMD_WARM_UP = 1002
        const val CMD_APPLY_PROFILE_OPTIMIZATIONS = 1003
        const val CMD_PREPARE_STANDBY = 1004
        const val CMD_EVICT_STANDBY = 1006
        const val CMD_PRECONNECT = 1007
        const val CMD_SCHEDULE_SPECULATIVE_LOAD = 1008
        const val CMD_CANCEL_SPECULATIVE_WORK = 1009
        const val CMD_CLEAR_SITE_DATA = 1010
        const val CMD_OPEN_CUSTOM_TAB = 1011
        const val CMD_PAUSE_TAB = 1012
        const val CMD_RESUME_TAB = 1013
        const val CMD_HIBERNATE_COLD_TABS = 1014
        const val CMD_SAVE_TAB_STATE = 1015
        const val CMD_DESTROY_TAB = 1016
        private const val MAX_REQUEST_CHARS = 32 * 1024
        private const val MAX_SNAPSHOT_CHARS = 256 * 1024
        private const val MAX_URL_CHARS = 16_384
        private const val MAX_TAB_ID_CHARS = 128
        private const val MAX_TITLE_CHARS = 2_048
    }
}
