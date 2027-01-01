package com.example.blood

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import com.example.data.AppDatabase
import com.example.data.HistoryEntity
import com.example.util.BrowserTabWebViewManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Stable identity echoed unchanged by the platform capability adapter. */
internal data class CapabilityIdentity(
    val requestId: Long,
    val sessionId: Long,
    val tabId: Long,
    val sequence: Long
) {
    fun isValid(): Boolean = requestId > 0 && sessionId > 0 && sequence > 0
    fun sameRequest(other: CapabilityIdentity): Boolean =
        requestId == other.requestId && sessionId == other.sessionId &&
            tabId == other.tabId && sequence == other.sequence
}

internal enum class CapabilityDomain(val wireId: Int) {
    STORAGE(1), HISTORY(2), COOKIES(3), NETWORK(4), RESOURCES(5), OAUTH_CALLBACK(6);

    companion object {
        fun fromWire(value: Int): CapabilityDomain? = entries.firstOrNull { it.wireId == value }
    }
}

internal data class BloodCapabilityRequest(
    val domain: CapabilityDomain,
    val identity: CapabilityIdentity,
    val operation: Int,
    val origin: String = "",
    val key: String = "",
    val value: String = "",
    val url: String = "",
    val title: String = "",
    val resourceId: String = "",
    val method: String = "GET",
    val allowCredentials: Boolean = false,
    val privateProfile: Boolean = false
)

internal data class BloodCapabilityCompletion(
    val domain: CapabilityDomain,
    val identity: CapabilityIdentity,
    val succeeded: Boolean,
    val errorCode: Int,
    val payload: String = ""
) {
    fun toJson(): String = JSONObject().apply {
        put("protocol_version", 1)
        put("service_kind", domain.wireId)
        put("request_id", identity.requestId)
        put("session_id", identity.sessionId)
        put("tab_id", identity.tabId)
        put("sequence", identity.sequence)
        put("succeeded", succeeded)
        put("error_code", errorCode)
        put("payload", payload.take(MAX_COMPLETION_PAYLOAD))
    }.toString()

    companion object {
        const val MAX_COMPLETION_PAYLOAD = 256 * 1024
    }
}

/**
 * Correlation gate shared by all service domains. A completion consumes exactly
 * one matching pending request. Replays, cross-domain responses and mismatches
 * cannot consume another request or mutate the success revision.
 */
internal class PendingCapabilityRegistry {
    private val pending = CapabilityDomain.values().associateWith { LinkedHashMap<Long, CapabilityIdentity>() }
        .toMutableMap()
    var successfulRevision: Long = 0
        private set

    @Synchronized
    fun begin(request: BloodCapabilityRequest): Boolean {
        if (!request.identity.isValid()) return false
        val domainPending = pending.getValue(request.domain)
        if (domainPending.containsKey(request.identity.requestId)) return false
        domainPending[request.identity.requestId] = request.identity
        return true
    }

    @Synchronized
    fun accept(completion: BloodCapabilityCompletion): Boolean {
        if (!completion.identity.isValid()) return false
        if (completion.succeeded != (completion.errorCode == 0)) return false
        val domainPending = pending.getValue(completion.domain)
        val expected = domainPending[completion.identity.requestId] ?: return false
        if (!expected.sameRequest(completion.identity)) return false
        domainPending.remove(completion.identity.requestId)
        if (completion.succeeded && completion.errorCode == 0) successfulRevision++
        return true
    }

    @Synchronized
    fun pendingCount(domain: CapabilityDomain): Int = pending.getValue(domain).size
}

internal class AndroidBrowserCapabilityAdapter(
    context: Context,
    private val tabs: BrowserTabWebViewManager,
    private val onCompletion: (BloodCapabilityCompletion) -> Unit
) {
    private val appContext = context.applicationContext
    private val database by lazy { AppDatabase.getDatabase(appContext) }
    private val executor: ExecutorService = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())
    private val registry = PendingCapabilityRegistry()
    private val privateStorage = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val privateCookies = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun putPrivateBound(
        map: java.util.concurrent.ConcurrentHashMap<String, String>,
        key: String,
        value: String
    ) {
        require(value.length <= MAX_PRIVATE_VALUE_CHARS) {
            "Private capability value exceeded size limit"
        }
        synchronized(map) {
            check(map.containsKey(key) || map.size < MAX_PRIVATE_ENTRIES) {
                "Private capability storage exceeded entry limit"
            }
            map[key] = value
        }
    }

    private fun privateCookieKey(request: BloodCapabilityRequest): String =
        "${request.identity.sessionId}:${request.origin}"

    fun submitJson(rawJson: String): Boolean {
        if (rawJson.length > MAX_REQUEST_CHARS) return false
        val json = try { JSONObject(rawJson) } catch (_: Exception) { return false }
        if (json.optInt("protocol_version", -1) != PROTOCOL_VERSION) return false
        val domain = CapabilityDomain.fromWire(json.optInt("service_kind", 0)) ?: return false
        val identity = CapabilityIdentity(
            json.optLong("request_id", 0),
            json.optLong("session_id", 0),
            json.optLong("tab_id", 0),
            json.optLong("sequence", 0)
        )
        val request = BloodCapabilityRequest(
            domain = domain,
            identity = identity,
            operation = json.optInt("operation", 0),
            origin = json.optString("origin", ""),
            key = json.optString("key", ""),
            value = json.optString("value", ""),
            url = json.optString("url", ""),
            title = json.optString("title", ""),
            resourceId = json.optString("resource_id", ""),
            method = json.optString("method", "GET"),
            allowCredentials = json.optBoolean("allow_credentials", false),
            privateProfile = json.optBoolean("private_profile", false)
        )
        return submit(request)
    }

    fun submit(request: BloodCapabilityRequest): Boolean {
        if (!validatePolicy(request) || !registry.begin(request)) return false
        executor.execute {
            val result = try {
                executeOnPlatform(request)
            } catch (_: Throwable) {
                BloodCapabilityCompletion(request.domain, request.identity, false, ERROR_PLATFORM)
            }
            if (!registry.accept(result)) return@execute
            main.post { onCompletion(result) }
        }
        return true
    }

    private fun validatePolicy(request: BloodCapabilityRequest): Boolean {
        // Validate only transport shape and platform-safe bounds here. Privacy,
        // persistence, credential and operation authorization belong to Blood.
        if (!request.identity.isValid()) return false
        return when (request.domain) {
            CapabilityDomain.STORAGE -> request.origin.length <= MAX_ORIGIN_CHARS &&
                request.key.length <= MAX_KEY_CHARS && request.value.length <= MAX_VALUE_CHARS &&
                request.operation in 1..5
            CapabilityDomain.HISTORY -> request.operation in 1..4 &&
                request.url.length <= MAX_URL_CHARS && request.title.length <= MAX_TITLE_CHARS
            CapabilityDomain.COOKIES -> request.origin.length <= MAX_ORIGIN_CHARS &&
                request.key.length <= MAX_KEY_CHARS && request.value.length <= MAX_VALUE_CHARS &&
                request.operation in 1..4
            CapabilityDomain.NETWORK -> request.url.length <= MAX_URL_CHARS &&
                (request.url.startsWith("https://") || request.url.startsWith("http://")) &&
                request.method in setOf("GET", "POST", "PUT", "DELETE")
            CapabilityDomain.RESOURCES -> request.resourceId.length <= MAX_RESOURCE_ID_CHARS &&
                request.resourceId.isNotBlank() && request.operation in 1..4
            CapabilityDomain.OAUTH_CALLBACK -> request.url.length <= MAX_URL_CHARS &&
                request.url.isNotBlank() && request.operation in 1..2
        }
    }

    private fun executeOnPlatform(request: BloodCapabilityRequest): BloodCapabilityCompletion {
        val payload = when (request.domain) {
            CapabilityDomain.STORAGE -> executeStorage(request)
            CapabilityDomain.HISTORY -> executeHistory(request)
            CapabilityDomain.COOKIES -> executeCookies(request)
            CapabilityDomain.NETWORK -> executeNetwork(request)
            CapabilityDomain.RESOURCES -> executeResource(request)
            CapabilityDomain.OAUTH_CALLBACK -> executeOAuthCallback(request)
        }
        return BloodCapabilityCompletion(request.domain, request.identity, true, 0, payload)
    }

    private fun executeStorage(request: BloodCapabilityRequest): String {
        val prefs = appContext.getSharedPreferences("blood_browser_origin_storage", Context.MODE_PRIVATE)
        val prefix = "${request.identity.sessionId}:${request.origin}:"
        val scopedKey = prefix + request.key
        if (request.privateProfile) {
            return when (request.operation) {
                STORAGE_READ -> privateStorage[scopedKey].orEmpty()
                STORAGE_WRITE -> { putPrivateBound(privateStorage, scopedKey, request.value); "stored-ephemeral" }
                STORAGE_DELETE -> { privateStorage.remove(scopedKey); "deleted-ephemeral" }
                STORAGE_CLEAR_ORIGIN -> { privateStorage.keys.filter { it.startsWith(prefix) }.forEach(privateStorage::remove); "cleared-ephemeral" }
                STORAGE_ENUMERATE -> JSONObject(privateStorage.filterKeys { it.startsWith(prefix) }).toString()
                else -> error("Unsupported private storage operation")
            }
        }
        val persistentKey = "${request.origin}:${request.key}"
        return when (request.operation) {
            STORAGE_READ -> prefs.getString(persistentKey, null).orEmpty()
            STORAGE_WRITE -> { check(prefs.edit().putString(persistentKey, request.value).commit()); "stored" }
            STORAGE_DELETE -> { check(prefs.edit().remove(persistentKey).commit()); "deleted" }
            STORAGE_CLEAR_ORIGIN -> {
                val originPrefix = "${request.origin}:"
                val editor = prefs.edit()
                prefs.all.keys.filter { it.startsWith(originPrefix) }.forEach(editor::remove)
                check(editor.commit())
                "cleared"
            }
            STORAGE_ENUMERATE -> JSONObject(prefs.all.filterKeys { it.startsWith("${request.origin}:") }).toString()
            else -> error("Unsupported storage operation")
        }
    }

    private fun executeHistory(request: BloodCapabilityRequest): String = runBlocking {
        withContext(Dispatchers.IO) {
            if (request.privateProfile) {
                check(request.operation == HISTORY_QUERY)
                return@withContext "[]"
            }
            val dao = database.historyDao()
            when (request.operation) {
                HISTORY_APPEND -> {
                    check(!request.privateProfile)
                    dao.insert(HistoryEntity(url = request.url, title = request.title))
                    "inserted"
                }
                HISTORY_QUERY -> dao.getAllHistoryOnce().joinToString(prefix = "[", postfix = "]") {
                    JSONObject().put("id", it.id).put("url", it.url).put("title", it.title).put("timestamp", it.timestamp).toString()
                }
                HISTORY_DELETE -> {
                    check(!request.privateProfile)
                    dao.delete(request.value.toInt())
                    "deleted"
                }
                HISTORY_CLEAR -> {
                    check(!request.privateProfile)
                    dao.clearAll()
                    "cleared"
                }
                else -> error("Unsupported history operation")
            }
        }
    }

    private fun <T> onMainBlocking(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        val latch = java.util.concurrent.CountDownLatch(1)
        val result = java.util.concurrent.atomic.AtomicReference<T>()
        val failure = java.util.concurrent.atomic.AtomicReference<Throwable?>()
        main.post {
            try { result.set(block()) } catch (error: Throwable) { failure.set(error) }
            finally { latch.countDown() }
        }
        check(latch.await(5, java.util.concurrent.TimeUnit.SECONDS)) { "Android main-thread capability timed out" }
        failure.get()?.let { throw it }
        return result.get()
    }

    private fun executeCookies(request: BloodCapabilityRequest): String {
        val manager = CookieManager.getInstance()
        return when (request.operation) {
            COOKIE_READ -> if (request.privateProfile) privateCookies[privateCookieKey(request)].orEmpty()
                else onMainBlocking { manager.getCookie(request.origin).orEmpty() }
            COOKIE_SET -> {
                if (request.privateProfile) {
                    val cookieKey = privateCookieKey(request)
                    val combined = listOf(privateCookies[cookieKey], request.value)
                        .filterNotNull().filter { it.isNotBlank() }.joinToString("; ")
                    putPrivateBound(privateCookies, cookieKey, combined)
                    "set-ephemeral"
                } else {
                    val latch = java.util.concurrent.CountDownLatch(1)
                    var accepted = false
                    main.post { manager.setCookie(request.origin, request.value) { ok -> accepted = ok; latch.countDown() } }
                    check(latch.await(5, java.util.concurrent.TimeUnit.SECONDS) && accepted)
                    "set"
                }
            }
            COOKIE_DELETE -> {
                if (request.privateProfile) {
                    privateCookies.remove(privateCookieKey(request))
                    "deleted-ephemeral"
                } else {
                    val cookieName = request.key.substringBefore("=").trim()
                    check(cookieName.isNotEmpty())
                    val latch = java.util.concurrent.CountDownLatch(1)
                    var accepted = false
                    main.post { manager.setCookie(request.origin, "$cookieName=; Max-Age=0; Path=/") { ok -> accepted = ok; latch.countDown() } }
                    check(latch.await(5, java.util.concurrent.TimeUnit.SECONDS) && accepted)
                    "deleted"
                }
            }
            COOKIE_CLEAR_ORIGIN -> {
                if (request.privateProfile) {
                    privateCookies.remove(request.origin)
                    "cleared-ephemeral"
                } else {
                    val names = onMainBlocking { manager.getCookie(request.origin).orEmpty() }.split(";")
                        .map { it.substringBefore("=").trim() }.filter { it.isNotEmpty() }.distinct()
                    names.forEach { name ->
                        val latch = java.util.concurrent.CountDownLatch(1)
                        var accepted = false
                        main.post { manager.setCookie(request.origin, "$name=; Max-Age=0; Path=/") { ok -> accepted = ok; latch.countDown() } }
                        check(latch.await(5, java.util.concurrent.TimeUnit.SECONDS) && accepted)
                    }
                    "cleared"
                }
            }
            else -> error("Unsupported cookie operation")
        }
    }

    private fun acceptedCookie(latch: java.util.concurrent.CountDownLatch, accepted: Boolean) {
        if (!accepted) android.util.Log.w("BloodCapability", "Cookie deletion was not acknowledged")
        latch.countDown()
    }

    private fun executeNetwork(request: BloodCapabilityRequest): String {
        val connection = URL(request.url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = request.method
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            // Do not forward a manually attached credential across a redirect.
            connection.instanceFollowRedirects = false
            if (request.allowCredentials && !request.privateProfile) {
                val cookies = onMainBlocking { CookieManager.getInstance().getCookie(request.url).orEmpty() }
                if (cookies.isNotBlank()) connection.setRequestProperty("Cookie", cookies)
            }
            if (request.method == "POST" || request.method == "PUT") {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/octet-stream")
                connection.outputStream.use { it.write(request.value.toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..399) connection.inputStream else connection.errorStream
            val body = stream?.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (total < BloodCapabilityCompletion.MAX_COMPLETION_PAYLOAD) {
                    val count = input.read(buffer, 0, minOf(buffer.size, BloodCapabilityCompletion.MAX_COMPLETION_PAYLOAD - total))
                    if (count <= 0) break
                    output.write(buffer, 0, count)
                    total += count
                }
                output.toByteArray().toString(Charsets.UTF_8)
            }.orEmpty()
            check(code in 200..399) { "HTTP $code" }
            return JSONObject().put("status", code).put("body", body).toString()
        } finally {
            connection.disconnect()
        }
    }

    private fun executeResource(request: BloodCapabilityRequest): String {
        val tabId = request.resourceId
        val webView = tabs.getWebView(tabId)
        val latch = java.util.concurrent.CountDownLatch(1)
        var succeeded = false
        main.post {
            try {
                when (request.operation) {
                    RESOURCE_ACQUIRE -> succeeded = webView != null
                    RESOURCE_RELEASE -> {
                        if (webView != null) tabs.destroyTab(tabId, "Blood resource release")
                        succeeded = true
                    }
                    RESOURCE_SUSPEND -> {
                        if (webView != null) tabs.pauseTab(tabId)
                        succeeded = webView != null
                    }
                    RESOURCE_RESUME -> {
                        if (webView != null) tabs.resumeTab(tabId)
                        succeeded = webView != null
                    }
                }
            } finally { latch.countDown() }
        }
        check(latch.await(5, java.util.concurrent.TimeUnit.SECONDS) && succeeded)
        return "resource-${request.operation}"
    }


    /**
     * Executes an OAuth callback launch already authorized by Blood.
     * This is deliberately a platform executor, not an OAuth policy engine.
     * operation 1 = ACTION_VIEW callback URI; 2 = parsed intent:// URI.
     */
    private fun executeOAuthCallback(request: BloodCapabilityRequest): String {
        check(request.operation == OAUTH_CALLBACK_VIEW || request.operation == OAUTH_CALLBACK_INTENT)
        val intent = if (request.operation == OAUTH_CALLBACK_INTENT) {
            android.content.Intent.parseUri(request.url, android.content.Intent.URI_INTENT_SCHEME).apply {
                action = android.content.Intent.ACTION_VIEW
                addCategory(android.content.Intent.CATEGORY_BROWSABLE)
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                val grantFlagsMask = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    android.content.Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    android.content.Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                flags = flags and grantFlagsMask.inv()
                component = null
            }
        } else {
            android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(request.url)).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        // Defense in depth: Blood owns authorization; Android still refuses
        // an explicit self-package target before invoking the OS resolver.
        check(intent.getPackage() != appContext.packageName)
        check(intent.selector?.getPackage() != appContext.packageName)
        return onMainBlocking<String> {
            appContext.startActivity(intent)
            "launched"
        }
    }

    fun close() { executor.shutdown() }

    companion object {
        const val PROTOCOL_VERSION = 1
        const val MAX_REQUEST_CHARS = 32 * 1024
        const val STORAGE_READ = 1
        const val STORAGE_WRITE = 2
        const val STORAGE_DELETE = 3
        const val STORAGE_CLEAR_ORIGIN = 4
        const val STORAGE_ENUMERATE = 5
        const val HISTORY_APPEND = 1
        const val HISTORY_QUERY = 2
        const val HISTORY_DELETE = 3
        const val HISTORY_CLEAR = 4
        const val COOKIE_READ = 1
        const val COOKIE_SET = 2
        const val COOKIE_DELETE = 3
        const val COOKIE_CLEAR_ORIGIN = 4
        const val RESOURCE_ACQUIRE = 1
        const val RESOURCE_RELEASE = 2
        const val RESOURCE_SUSPEND = 3
        const val RESOURCE_RESUME = 4
        const val OAUTH_CALLBACK_VIEW = 1
        const val OAUTH_CALLBACK_INTENT = 2
        private const val MAX_PRIVATE_ENTRIES = 1024
        private const val MAX_PRIVATE_VALUE_CHARS = 64 * 1024
        const val ERROR_PLATFORM = 9001
        private const val MAX_ORIGIN_CHARS = 4096
        private const val MAX_KEY_CHARS = 1024
        private const val MAX_VALUE_CHARS = 256 * 1024
        private const val MAX_URL_CHARS = 16_384
        private const val MAX_TITLE_CHARS = 2_048
        private const val MAX_RESOURCE_ID_CHARS = 128
    }
}
