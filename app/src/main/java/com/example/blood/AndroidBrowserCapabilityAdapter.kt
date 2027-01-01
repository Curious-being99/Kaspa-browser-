package com.example.blood

import android.util.Log
import android.webkit.WebView
import com.example.util.BrowserTabWebViewManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "BloodCapabilityAdapter"
private const val BLOOD_CAPABILITY_PROTOCOL_VERSION = 1
private const val BLOOD_MAX_COMPLETION_PAYLOAD = 256 * 1024

/** Stable identity echoed unchanged by the platform capability adapter. */
internal data class CapabilityIdentity(
    val requestId: Long,
    val sessionId: Long,
    val tabId: Long,
    val sequence: Long
) {
    fun isValid(): Boolean = requestId > 0L && sessionId > 0L && sequence > 0L

    fun sameRequest(other: CapabilityIdentity): Boolean =
        requestId == other.requestId &&
            sessionId == other.sessionId &&
            tabId == other.tabId &&
            sequence == other.sequence
}

internal enum class CapabilityDomain(val wireId: Int) {
    RESOURCES(5);

    companion object {
        fun fromWire(value: Int): CapabilityDomain? =
            entries.firstOrNull { it.wireId == value }
    }
}

internal data class BloodCapabilityRequest(
    val domain: CapabilityDomain,
    val identity: CapabilityIdentity,
    val operation: Int,
    val resourceId: String = ""
)

internal data class BloodCapabilityCompletion(
    val domain: CapabilityDomain,
    val identity: CapabilityIdentity,
    val succeeded: Boolean,
    val errorCode: Int,
    val payload: String = ""
) {
    fun toJson(): String = JSONObject().apply {
        // These literals intentionally match the adapter's protocol constants.
        put("protocol_version", BLOOD_CAPABILITY_PROTOCOL_VERSION)
        put("service_kind", domain.wireId)
        put("request_id", identity.requestId)
        put("session_id", identity.sessionId)
        put("tab_id", identity.tabId)
        put("sequence", identity.sequence)
        put("succeeded", succeeded)
        put("error_code", errorCode)
        put("payload", payload.take(BLOOD_MAX_COMPLETION_PAYLOAD))
    }.toString()
}

/**
 * Correlation gate. Exactly one completion may consume a pending request.
 */
internal class PendingCapabilityRegistry {
    private val pending = ConcurrentHashMap<Long, CapabilityIdentity>()

    @Synchronized
    fun begin(request: BloodCapabilityRequest): Boolean {
        if (!request.identity.isValid()) return false
        return pending.putIfAbsent(request.identity.requestId, request.identity) == null
    }

    @Synchronized
    fun clear() {
        pending.clear()
    }

    @Synchronized
    fun accept(completion: BloodCapabilityCompletion): Boolean {
        if (!completion.identity.isValid()) return false
        if (completion.succeeded != (completion.errorCode == 0)) return false

        val expected = pending[completion.identity.requestId] ?: return false
        if (!expected.sameRequest(completion.identity)) return false

        pending.remove(completion.identity.requestId)
        return true
    }
}

internal class AndroidBrowserCapabilityAdapter(
    private val tabs: BrowserTabWebViewManager,
    private val onCompletion: (BloodCapabilityCompletion) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val registry = PendingCapabilityRegistry()
    private val closed = AtomicBoolean(false)

    /** Releases pending capability work when this adapter is detached. */
    fun close() {
        if (!closed.compareAndSet(false, true)) return
        registry.clear()
        scope.cancel()
        Log.d(TAG, "Adapter closed")
    }

    fun submitJson(rawJson: String): Boolean {
        if (closed.get()) {
            Log.w(TAG, "Rejected request: adapter is closed")
            return false
        }
        if (rawJson.length > MAX_REQUEST_CHARS) {
            Log.w(TAG, "Rejected oversized request (${rawJson.length} chars)")
            return false
        }

        val json = runCatching { JSONObject(rawJson) }.getOrNull() ?: run {
            Log.w(TAG, "Rejected malformed JSON")
            return false
        }
        if (json.optInt("protocol_version", -1) != PROTOCOL_VERSION) {
            Log.w(TAG, "Rejected protocol version mismatch")
            return false
        }

        val domain = CapabilityDomain.fromWire(json.optInt("service_kind", 0)) ?: run {
            Log.w(TAG, "Rejected unsupported service_kind")
            return false
        }
        val identity = CapabilityIdentity(
            requestId = json.optLong("request_id", 0),
            sessionId = json.optLong("session_id", 0),
            tabId = json.optLong("tab_id", 0),
            sequence = json.optLong("sequence", 0)
        )

        val request = BloodCapabilityRequest(
            domain = domain,
            identity = identity,
            operation = json.optInt("operation", 0),
            resourceId = json.optString("resource_id", "")
        )
        return submit(request)
    }

    fun submit(request: BloodCapabilityRequest): Boolean {
        if (closed.get()) {
            Log.w(TAG, "Rejected request: adapter is closed")
            return false
        }
        if (!validatePolicy(request)) {
            Log.w(
                TAG,
                "Policy rejected ${request.domain} op=${request.operation}"
            )
            return false
        }
        if (!registry.begin(request)) {
            Log.w(TAG, "Duplicate or invalid request id=${request.identity.requestId}")
            return false
        }

        scope.launch {
            val completion = try {
                executeOnPlatform(request)
            } catch (t: Throwable) {
                Log.w(TAG, "Platform execution failed", t)
                BloodCapabilityCompletion(
                    domain = request.domain,
                    identity = request.identity,
                    succeeded = false,
                    errorCode = ERROR_PLATFORM
                )
            }

            if (registry.accept(completion)) {
                withContext(Dispatchers.Main) {
                    onCompletion(completion)
                }
            } else {
                Log.w(TAG, "Completion rejected by registry for request ${request.identity.requestId}")
            }
        }
        return true
    }

    private fun validatePolicy(request: BloodCapabilityRequest): Boolean {
        if (!request.identity.isValid()) return false
        return when (request.domain) {
            CapabilityDomain.RESOURCES ->
                request.resourceId.isNotBlank() &&
                    request.resourceId.length <= MAX_RESOURCE_ID_CHARS &&
                    request.operation in RESOURCE_OPS
        }
    }

    private suspend fun executeOnPlatform(request: BloodCapabilityRequest): BloodCapabilityCompletion {
        val payload = when (request.domain) {
            CapabilityDomain.RESOURCES -> executeResource(request)
        }
        return BloodCapabilityCompletion(
            domain = request.domain,
            identity = request.identity,
            succeeded = true,
            errorCode = 0,
            payload = payload
        )
    }

    private suspend fun executeResource(request: BloodCapabilityRequest): String =
        withContext(Dispatchers.Main) {
            val webView: WebView? = tabs.getWebView(request.resourceId)
            when (request.operation) {
                RESOURCE_ACQUIRE -> if (webView != null) "ok" else "missing"
                RESOURCE_RELEASE -> {
                    if (webView != null) {
                        tabs.destroyTab(request.resourceId, "Blood resource release")
                    }
                    "released"
                }
                else -> "unsupported"
            }
        }

    companion object {
        private const val PROTOCOL_VERSION = BLOOD_CAPABILITY_PROTOCOL_VERSION
        private const val MAX_REQUEST_CHARS = 64 * 1024
        private const val MAX_RESOURCE_ID_CHARS = 256
        private const val ERROR_PLATFORM = 1

        private const val RESOURCE_ACQUIRE = 1
        private const val RESOURCE_RELEASE = 2
        private val RESOURCE_OPS = setOf(RESOURCE_ACQUIRE, RESOURCE_RELEASE)
    }
}
