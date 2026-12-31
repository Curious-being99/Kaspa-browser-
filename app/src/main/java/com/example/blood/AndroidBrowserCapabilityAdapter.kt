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
    STORAGE(1), HISTORY(2), COOKIES(3), NETWORK(4), RESOURCES(5);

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
    private val pending = CapabilityDomain.entries.associateWith { LinkedHashMap<Long, CapabilityIdentity>() }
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
        if (!request.identity.isValid()) return false
        if (request.privateProfile) {
            when (request.domain) {
                CapabilityDomain.STORAGE -> if (request.operation != STORAGE_READ) return false
                CapabilityDomain.HISTORY -> if (request.operation != HISTORY_QUERY) return false
                CapabilityDomain.COOKIES -> if (request.operation != COOKIE_READ) return false
                CapabilityDomain.NETWORK -> if (request.allowCredentials) return false
                CapabilityDomain.RESOURCES -> Unit
            }
        }
        return when (request.domain) {
            CapabilityDomain.STORAGE -> request.origin.isNotBlank() && request.operation in 1..5
            CapabilityDomain.HISTORY -> request.operation in 1..4
            CapabilityDomain.COOKIES -> request.origin.isNotBlank() && request.operation in 1..4
            CapabilityDomain.NETWORK -> request.url.startsWith("https://") || request.url.startsWith("http://")
            CapabilityDomain.RESOURCES -> request.resourceId.isNotBlank() && request.operation in 1..4
        }
    }

    private fun executeOnPlatform(request: BloodCapabilityRequest): BloodCapabilityCompletion {
        val payload = when (request.domain) {
            CapabilityDomain.STORAGE -> executeStorage(request)
            CapabilityDomain.HISTORY -> executeHistory(request)
            CapabilityDomain.COOKIES -> executeCookies(request)
            CapabilityDomain.NETWORK -> executeNetwork(request)
            CapabilityDomain.RESOURCES -> executeResource(request)
        }
        return BloodCapabilityCompletion(request.domain, request.identity, true, 0, payload)
    }

    private fun executeStorage(request: BloodCapabilityRequest): String {
        val prefs = appContext.getSharedPreferences("blood_browser_origin_storage", Context.MODE_PRIVATE)
        val scopedKey = "${request.origin}:${request.key}"
        return when (request.operation) {
            STORAGE_READ -> prefs.getString(scopedKey, null).orEmpty()
            STORAGE_WRITE -> {
                check(prefs.edit().putString(scopedKey, request.value).commit())
                "stored"
            }
            STORAGE_DELETE -> {
                check(prefs.edit().remove(scopedKey).commit())
                "deleted"
            }
            STORAGE_CLEAR_ORIGIN -> {
                val prefix = "${request.origin}:"
                val editor = prefs.edit()
                prefs.all.keys.filter { it.startsWith(prefix) }.forEach(editor::remove)
                check(editor.commit())
                "cleared"
            }
            STORAGE_ENUMERATE -> JSONObject(prefs.all.filterKeys { it.startsWith("${request.origin}:") }).toString()
            else -> error("Unsupported storage operation")
        }
    }

    private fun executeHistory(request: BloodCapabilityRequest): String = runBlocking {
        withContext(Dispatchers.IO) {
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

    private fun executeCookies(request: BloodCapabilityRequest): String {
        val manager = CookieManager.getInstance()
        return when (request.operation) {
            COOKIE_READ -> manager.getCookie(request.origin).orEmpty()
            COOKIE_SET -> {
                check(!request.privateProfile)
                val latch = java.util.concurrent.CountDownLatch(1)
                var accepted = false
                main.post { manager.setCookie(request.origin, request.value) { ok -> accepted = ok; latch.countDown() } }
                check(latch.await(5, java.util.concurrent.TimeUnit.SECONDS) && accepted)
                "set"
            }
            COOKIE_DELETE -> {
                check(!request.privateProfile)
                val latch = java.util.concurrent.CountDownLatch(1)
                main.post { manager.setCookie(request.origin, request.value) { ok -> acceptedCookie(latch, ok) } }
                check(latch.await(5, java.util.concurrent.TimeUnit.SECONDS))
                "deleted"
            }
            COOKIE_CLEAR_ORIGIN -> {
                check(!request.privateProfile)
                val latch = java.util.concurrent.CountDownLatch(1)
                main.post { manager.setCookie(request.origin, " Max-Age=0;") { latch.countDown() } }
                check(latch.await(5, java.util.concurrent.TimeUnit.SECONDS))
                "cleared"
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
            connection.instanceFollowRedirects = true
            if (!request.allowCredentials) {
                connection.setRequestProperty("Cookie", "")
                connection.setRequestProperty("Authorization", "")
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
        const val ERROR_PLATFORM = 9001
    }
}
