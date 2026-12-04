package com.example.network

import android.content.Context
import android.util.Log
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * High-Performance Disk-Based LRU Cache for WebView Assets.
 *
 * Caches static Web assets (CSS, JS, Fonts, Images, WASM, IPFS / KNS decentralized node assets)
 * on disk with an LRU (Least-Recently-Used) eviction strategy to reduce network bandwidth,
 * lower node latency, and accelerate loading of decentralized network resources.
 */
object WebViewAssetLruCache {

    private const val TAG = "WebViewAssetLruCache"

    // Default Cache Config: 256 MB max size, 5,000 max entries
    private const val DEFAULT_MAX_SIZE_BYTES = 256L * 1024L * 1024L // 256MB
    private const val DEFAULT_MAX_ENTRIES = 5000
    private const val MAX_INFLIGHT_WARMS = 8

    private var cacheDir: File? = null
    private var maxSizeBytes: Long = DEFAULT_MAX_SIZE_BYTES
    private var maxEntries: Int = DEFAULT_MAX_ENTRIES

    private val rwLock = ReentrantReadWriteLock()
    private val warmScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inflightWarms = ConcurrentHashMap.newKeySet<String>()

    // Metrics counters
    private val hitCount = AtomicLong(0)
    private val missCount = AtomicLong(0)
    private val evictionCount = AtomicLong(0)
    private val currentTotalSize = AtomicLong(0)

    private const val DEFAULT_ASSET_TTL_MS = 15L * 60L * 1000L // 15 minutes
    private const val MAX_ASSET_TTL_MS = 24L * 60L * 60L * 1000L // 24 hours

    private val STRIPPED_RESPONSE_HEADERS = setOf(
        "content-type",
        "content-encoding",
        "content-length",
        "transfer-encoding",
        "connection",
        "keep-alive",
        "proxy-connection",
        "upgrade",
        "set-cookie"
    )

    private data class CacheMetadata(
        val key: String,
        val url: String,
        val mimeType: String,
        val encoding: String?,
        val contentLength: Long,
        @Volatile var lastAccessed: Long,
        val expiresAt: Long,
        val responseHeaders: Map<String, String>
    )

    // In-memory index of entries sorted by access time for LRU tracking
    private val memoryIndex = ConcurrentHashMap<String, CacheMetadata>()

    private val httpClient: OkHttpClient by lazy {
        CronetClientFactory.buildClient(
            OkHttpClient.Builder()
                .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                .followRedirects(true)
        )
    }

    fun initialize(context: Context, maxSize: Long = DEFAULT_MAX_SIZE_BYTES, maxItems: Int = DEFAULT_MAX_ENTRIES) {
        rwLock.write {
            val dir = File(context.cacheDir, "webview_asset_lru_cache")
            if (!dir.exists()) {
                dir.mkdirs()
            }
            cacheDir = dir
            maxSizeBytes = maxSize
            maxEntries = maxItems

            // Read existing cached files and restore index
            memoryIndex.clear()
            var totalBytes = 0L

            dir.listFiles()?.filter { it.extension == "meta" }?.forEach { metaFile ->
                try {
                    val meta = parseMetaFile(metaFile)
                    val dataFile = File(dir, "${meta.key}.data")
                    if (dataFile.exists()) {
                        memoryIndex[meta.key] = meta
                        totalBytes += dataFile.length()
                    } else {
                        metaFile.delete()
                    }
                } catch (_: Exception) {
                    metaFile.delete()
                }
            }

            currentTotalSize.set(totalBytes)
            trimToSize()
            Log.d(TAG, "WebViewAssetLruCache initialized: $totalBytes bytes across ${memoryIndex.size} assets.")
        }
    }

    /**
     * Determines whether a given request URL & method should be intercepted & cached.
     */
    fun shouldCache(url: String, method: String = "GET", isMainFrame: Boolean = false): Boolean {
        if (!method.equals("GET", ignoreCase = true)) return false
        if (isMainFrame) return false // Main frame HTML pages change dynamically; skip main frame

        val lowerUrl = url.lowercase()

        // Never cache sensitive auth, login, or anti-bot/CAPTCHA challenge endpoints
        if (KaspaPrivacyEngine.isGoogleAccountOrAuthUrl(lowerUrl) ||
            KaspaPrivacyEngine.isEssentialAuthOrCaptchaUrl(url) ||
            lowerUrl.contains("/cdn-cgi/") || lowerUrl.contains("cloudflare") ||
            lowerUrl.contains("hcaptcha") || lowerUrl.contains("recaptcha") ||
            lowerUrl.contains("arkose") || lowerUrl.contains("geetest") ||
            lowerUrl.contains("friendlycaptcha") || lowerUrl.contains("funcaptcha") ||
            lowerUrl.contains("datadome") || lowerUrl.contains("captcha-delivery") ||
            lowerUrl.contains("px-cdn") || lowerUrl.contains("turnstile") ||
            lowerUrl.contains("challenge") || lowerUrl.contains("__cf_chl_") ||
            lowerUrl.contains("/login") || lowerUrl.contains("/auth") ||
            lowerUrl.contains("/oauth") || lowerUrl.contains("/token")
        ) {
            return false
        }

        // Cache static web assets and decentralized node assets (IPFS, KNS, Kaspa nodes, CDNs)
        val path = try { java.net.URI(url).path?.lowercase() ?: "" } catch (_: Exception) { "" }

        val isStaticExtension = path.endsWith(".css") || path.endsWith(".js") || path.endsWith(".mjs") ||
                path.endsWith(".woff") || path.endsWith(".woff2") || path.endsWith(".ttf") ||
                path.endsWith(".otf") || path.endsWith(".eot") ||
                path.endsWith(".png") || path.endsWith(".jpg") || path.endsWith(".jpeg") ||
                path.endsWith(".webp") || path.endsWith(".svg") || path.endsWith(".ico") ||
                path.endsWith(".gif") || path.endsWith(".avif")

        // Never cache WASM, video/audio streams, or Kaspa API/dynamic nodes
        val isMediaExtension = path.endsWith(".mp4") || path.endsWith(".m4v") || path.endsWith(".m4s") ||
                path.endsWith(".webm") || path.endsWith(".ts") || path.endsWith(".m3u8") ||
                path.endsWith(".mpd") || path.endsWith(".mov") || path.endsWith(".mkv") ||
                path.endsWith(".avi") || path.endsWith(".flv") || path.endsWith(".ogv") ||
                path.endsWith(".mp3") || path.endsWith(".m4a") || path.endsWith(".ogg") ||
                path.endsWith(".opus") || path.endsWith(".wav") || path.endsWith(".aac") ||
                path.endsWith(".flac")
        if (isMediaExtension ||
            lowerUrl.contains("videoplayback") ||
            lowerUrl.contains("/video/") ||
            lowerUrl.contains("/videos/") ||
            lowerUrl.contains("/audio/") ||
            path.endsWith(".wasm") ||
            lowerUrl.contains("/api/") ||
            lowerUrl.contains("kaspa") ||
            lowerUrl.contains("linktr.ee") ||
            lowerUrl.contains("igralabs")
        ) return false

        val isDecentralizedStaticAsset = lowerUrl.contains("/ipfs/") || lowerUrl.contains("/ipns/") ||
                lowerUrl.contains("/kns/") || lowerUrl.contains(".kas/") ||
                lowerUrl.contains("/static/") || lowerUrl.contains("/assets/")

        return isStaticExtension || isDecentralizedStaticAsset
    }

    /**
     * Attempts to fetch a fresh, header-safe cached asset from disk.
     * Returns WebResourceResponse if hit and valid for [requestOrigin], or null on miss/expiry/CORS mismatch.
     */
    fun get(url: String, requestOrigin: String? = null): WebResourceResponse? {
        val dir = cacheDir ?: return null
        val key = CryptoUtils.sha256(url)
        val now = System.currentTimeMillis()

        rwLock.read {
            val meta = memoryIndex[key] ?: run {
                missCount.incrementAndGet()
                return null
            }

            if (now > meta.expiresAt) {
                memoryIndex.remove(key)
                missCount.incrementAndGet()
                return null
            }

            if (!requestOrigin.isNullOrBlank()) {
                val acao = meta.responseHeaders.entries
                    .firstOrNull { it.key.equals("access-control-allow-origin", ignoreCase = true) }
                    ?.value?.trim()
                val sameHostOrigin = try {
                    val assetUri = java.net.URI(url)
                    val assetScheme = assetUri.scheme?.lowercase()
                    val assetHost = assetUri.host?.lowercase()
                    val reqUri = java.net.URI(requestOrigin)
                    assetScheme == reqUri.scheme?.lowercase() && assetHost == reqUri.host?.lowercase() && assetUri.port == reqUri.port
                } catch (_: Exception) {
                    false
                }
                if (!sameHostOrigin && acao != "*" && !acao.equals(requestOrigin.trim(), ignoreCase = true)) {
                    missCount.incrementAndGet()
                    return null
                }
            }

            val dataFile = File(dir, "$key.data")
            if (!dataFile.exists() || !dataFile.canRead()) {
                memoryIndex.remove(key)
                missCount.incrementAndGet()
                return null
            }

            // Update LRU access time
            meta.lastAccessed = now
            hitCount.incrementAndGet()

            return try {
                val inputStream = NativeMmapCacheEngine.openMmapStream(dataFile)

                var resolvedMime = meta.mimeType
                val path = try { java.net.URI(url).path?.lowercase() ?: "" } catch (_: Exception) { url.lowercase() }
                if (path.endsWith(".wasm")) {
                    resolvedMime = "application/wasm"
                } else if (path.endsWith(".mjs")) {
                    resolvedMime = "application/javascript"
                }

                val resolvedEncoding = if (resolvedMime == "application/wasm") null else meta.encoding
                val finalHeaders = sanitizeResponseHeaders(meta.responseHeaders).toMutableMap()
                finalHeaders["Content-Type"] = if (resolvedEncoding != null) "$resolvedMime; charset=$resolvedEncoding" else resolvedMime
                finalHeaders["Content-Length"] = dataFile.length().toString()

                WebResourceResponse(
                    resolvedMime,
                    resolvedEncoding,
                    200,
                    "OK",
                    finalHeaders,
                    inputStream
                )
            } catch (e: Exception) {
                missCount.incrementAndGet()
                null
            }
        }
    }

    /**
     * Network fetch & cache method for intercepted WebResourceRequests.
     */
    fun fetchAndCache(url: String, requestHeaders: Map<String, String>? = null): WebResourceResponse? {
        val reqOrigin = requestHeaders?.entries
            ?.firstOrNull { it.key.equals("origin", ignoreCase = true) }
            ?.value
        val cached = get(url, reqOrigin)
        if (cached != null) return cached

        // Network Fetch
        return try {
            val reqBuilder = okhttp3.Request.Builder().url(url)
            requestHeaders?.forEach { (k, v) ->
                if (!k.equals("Host", ignoreCase = true) && !k.equals("Accept-Encoding", ignoreCase = true) && !k.equals("Cookie", ignoreCase = true)) {
                    reqBuilder.addHeader(k, v)
                }
            }

            // Inject WebView cookies to support auth-gated fetches (do not persist cookie-authenticated responses to shared disk cache)
            val cookies = android.webkit.CookieManager.getInstance().getCookie(url)
            val hasCookies = !cookies.isNullOrEmpty()
            if (hasCookies) {
                reqBuilder.addHeader("Cookie", cookies)
            }

            httpClient.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    return null
                }

                val body = response.body ?: return null
                val bytes = body.bytes()
                val rawContentType = response.header("Content-Type") ?: deduceMimeType(url)
                val (mimeType, encoding) = parseContentType(rawContentType, url)

                val cacheControlHeader = response.header("Cache-Control").orEmpty().lowercase()
                val varyHeader = response.header("Vary").orEmpty().lowercase()
                val isPrivateOrNoStore = cacheControlHeader.contains("no-store") ||
                    cacheControlHeader.contains("private") ||
                    cacheControlHeader.contains("no-cache") ||
                    cacheControlHeader.contains("must-revalidate") ||
                    cacheControlHeader.contains("max-age=0") ||
                    varyHeader.contains("*") ||
                    varyHeader.contains("origin")

                val headers = mutableMapOf<String, String>()
                response.headers.names().forEach { name ->
                    if (!STRIPPED_RESPONSE_HEADERS.contains(name.lowercase())) {
                        response.header(name)?.let { valStr ->
                            headers[name] = valStr
                        }
                    }
                }
                headers["X-Kaspa-LRU-Cache"] = if (!hasCookies && !isPrivateOrNoStore) "STORED" else "BYPASS"

                val finalEncoding = if (mimeType == "application/wasm") null else encoding
                headers["Content-Type"] = if (finalEncoding != null) "$mimeType; charset=$finalEncoding" else mimeType
                headers["Content-Length"] = bytes.size.toString()

                // Store in disk LRU cache only when response is non-personalized and cacheable
                if (!hasCookies && !isPrivateOrNoStore) {
                    val ttlMs = parseTtlMs(cacheControlHeader)
                    put(url, mimeType, finalEncoding, headers, bytes, ttlMs)
                }

                WebResourceResponse(
                    mimeType,
                    finalEncoding,
                    200,
                    "OK",
                    headers,
                    ByteArrayInputStream(bytes)
                )
            }
        } catch (e: Exception) {
            null
        }
    }

    fun isCached(url: String): Boolean {
        val dir = cacheDir ?: return false
        val key = CryptoUtils.sha256(url)
        val meta = memoryIndex[key] ?: return false
        return File(dir, "${meta.key}.data").exists()
    }

    /**
     * Enqueues non-blocking background warming of static HTTPS subresources over Cronet HTTP/3
     * so repeat navigations and same-site transitions hit POSIX mmap directly on zero-copy reads.
     */
    fun warmSubresourceAsync(
        url: String,
        requestHeaders: Map<String, String>? = null,
        onWarmed: (() -> Unit)? = null
    ): Boolean {
        if (cacheDir == null) return false
        if (!url.startsWith("https://", ignoreCase = true)) return false
        if (!shouldCache(url, method = "GET", isMainFrame = false)) return false
        if (isCached(url)) return false
        if (inflightWarms.size >= MAX_INFLIGHT_WARMS) return false
        if (!inflightWarms.add(url)) return false

        warmScope.launch {
            try {
                val resp = fetchAndCache(url, requestHeaders)
                if (resp != null && isCached(url)) {
                    onWarmed?.invoke()
                }
            } catch (_: Throwable) {
            } finally {
                inflightWarms.remove(url)
            }
        }
        return true
    }

    fun sanitizeResponseHeaders(headers: Map<String, String>): Map<String, String> {
        val cleaned = mutableMapOf<String, String>()
        headers.forEach { (k, v) ->
            if (!STRIPPED_RESPONSE_HEADERS.contains(k.lowercase())) {
                cleaned[k] = v
            }
        }
        return cleaned
    }

    private fun parseTtlMs(cacheControlHeader: String): Long {
        val match = Regex("(?:s-maxage|max-age)=(\\d+)").find(cacheControlHeader)
        val seconds = match?.groupValues?.getOrNull(1)?.toLongOrNull()
        return if (seconds != null && seconds > 0L) {
            (seconds * 1000L).coerceIn(30_000L, MAX_ASSET_TTL_MS)
        } else {
            DEFAULT_ASSET_TTL_MS
        }
    }

    /**
     * Stores an asset in the disk LRU cache.
     */
    fun put(
        url: String,
        mimeType: String,
        encoding: String?,
        headers: Map<String, String>,
        data: ByteArray,
        ttlMs: Long = DEFAULT_ASSET_TTL_MS
    ) {
        val dir = cacheDir ?: return
        if (data.isEmpty() || data.size > (maxSizeBytes / 4)) return // Skip huge single files > 64MB (at 256MB max)

        val key = CryptoUtils.sha256(url)
        val now = System.currentTimeMillis()
        val safeHeaders = sanitizeResponseHeaders(headers)

        rwLock.write {
            try {
                val dataFile = File(dir, "$key.data")
                val metaFile = File(dir, "$key.meta")

                FileOutputStream(dataFile).use { it.write(data) }

                val meta = CacheMetadata(
                    key = key,
                    url = url,
                    mimeType = mimeType,
                    encoding = encoding,
                    contentLength = data.size.toLong(),
                    lastAccessed = now,
                    expiresAt = now + ttlMs.coerceIn(1L, MAX_ASSET_TTL_MS),
                    responseHeaders = safeHeaders
                )

                writeMetaFile(metaFile, meta)

                val old = memoryIndex.put(key, meta)
                if (old != null) {
                    currentTotalSize.addAndGet(-old.contentLength)
                }
                currentTotalSize.addAndGet(data.size.toLong())

                trimToSize()
            } catch (_: Exception) {}
        }
    }

    /**
     * Evicts least-recently-used items when cache exceeds maxSizeBytes or maxEntries.
     */
    private fun trimToSize() {
        val dir = cacheDir ?: return

        while (memoryIndex.size > maxEntries || currentTotalSize.get() > maxSizeBytes) {
            // Find oldest accessed entry
            val oldest = memoryIndex.values.minByOrNull { it.lastAccessed } ?: break

            memoryIndex.remove(oldest.key)
            currentTotalSize.addAndGet(-oldest.contentLength)
            evictionCount.incrementAndGet()

            File(dir, "${oldest.key}.data").delete()
            File(dir, "${oldest.key}.meta").delete()
        }
    }

    fun clearCache() {
        rwLock.write {
            cacheDir?.listFiles()?.forEach { it.delete() }
            memoryIndex.clear()
            currentTotalSize.set(0)
            hitCount.set(0)
            missCount.set(0)
            evictionCount.set(0)
        }
    }

    // Diagnostics / Audit getters
    fun getHitCount(): Long = hitCount.get()
    fun getMissCount(): Long = missCount.get()
    fun getEvictionCount(): Long = evictionCount.get()
    fun getCurrentSize(): Long = currentTotalSize.get()
    fun getEntryCount(): Int = memoryIndex.size

    private fun writeMetaFile(file: File, meta: CacheMetadata) {
        fun cleanLine(s: String): String = s.replace("\r", "").replace("\n", "")
        file.bufferedWriter().use { writer ->
            writer.write("key=${cleanLine(meta.key)}\n")
            writer.write("url=${cleanLine(meta.url)}\n")
            writer.write("mimeType=${cleanLine(meta.mimeType)}\n")
            writer.write("encoding=${cleanLine(meta.encoding ?: "")}\n")
            writer.write("contentLength=${meta.contentLength}\n")
            writer.write("lastAccessed=${meta.lastAccessed}\n")
            writer.write("expiresAt=${meta.expiresAt}\n")
            meta.responseHeaders.forEach { (k, v) ->
                writer.write("header:${cleanLine(k)}=${cleanLine(v)}\n")
            }
        }
    }

    private fun parseMetaFile(file: File): CacheMetadata {
        var key = ""
        var url = ""
        var mimeType = "application/octet-stream"
        var encoding: String? = null
        var contentLength = 0L
        var lastAccessed = 0L
        var expiresAt = 0L
        val headers = mutableMapOf<String, String>()

        file.forEachLine { line ->
            when {
                line.startsWith("key=") -> key = line.removePrefix("key=")
                line.startsWith("url=") -> url = line.removePrefix("url=")
                line.startsWith("mimeType=") -> mimeType = line.removePrefix("mimeType=")
                line.startsWith("encoding=") -> encoding = line.removePrefix("encoding=").ifEmpty { null }
                line.startsWith("contentLength=") -> contentLength = line.removePrefix("contentLength=").toLongOrNull() ?: 0L
                line.startsWith("lastAccessed=") -> lastAccessed = line.removePrefix("lastAccessed=").toLongOrNull() ?: 0L
                line.startsWith("expiresAt=") -> expiresAt = line.removePrefix("expiresAt=").toLongOrNull() ?: 0L
                line.startsWith("header:") -> {
                    val kv = line.removePrefix("header:").split("=", limit = 2)
                    if (kv.size == 2) {
                        headers[kv[0]] = kv[1]
                    }
                }
            }
        }

        val resolvedExpiresAt = if (expiresAt > 0L) expiresAt else (lastAccessed + DEFAULT_ASSET_TTL_MS)
        return CacheMetadata(key, url, mimeType, encoding, contentLength, lastAccessed, resolvedExpiresAt, headers)
    }

    private fun deduceMimeType(url: String): String {
        val path = try { java.net.URI(url).path?.lowercase() ?: "" } catch (_: Exception) { url.lowercase() }
        return when {
            path.endsWith(".css") -> "text/css"
            path.endsWith(".js") || path.endsWith(".mjs") -> "application/javascript"
            path.endsWith(".json") -> "application/json"
            path.endsWith(".png") -> "image/png"
            path.endsWith(".jpg") || path.endsWith(".jpeg") -> "image/jpeg"
            path.endsWith(".webp") -> "image/webp"
            path.endsWith(".svg") -> "image/svg+xml"
            path.endsWith(".ico") -> "image/x-icon"
            path.endsWith(".gif") -> "image/gif"
            path.endsWith(".avif") -> "image/avif"
            path.endsWith(".woff") -> "font/woff"
            path.endsWith(".woff2") -> "font/woff2"
            path.endsWith(".ttf") -> "font/ttf"
            path.endsWith(".otf") -> "font/otf"
            path.endsWith(".wasm") -> "application/wasm"
            path.endsWith(".html") || path.endsWith(".htm") -> "text/html"
            else -> "application/octet-stream"
        }
    }

    private fun parseContentType(contentType: String, url: String): Pair<String, String?> {
        val parts = contentType.split(";").map { it.trim() }
        var mime = parts.firstOrNull()?.ifEmpty { null } ?: deduceMimeType(url)
        
        // CRITICAL: Force strict mime types for specialized web modules like WebAssembly.
        // Many web servers mistakenly serve .wasm files as application/octet-stream, which breaks WebAssembly.instantiateStreaming.
        val path = try { java.net.URI(url).path?.lowercase() ?: "" } catch (_: Exception) { url.lowercase() }
        if (path.endsWith(".wasm")) {
            mime = "application/wasm"
        } else if (path.endsWith(".mjs")) {
            mime = "application/javascript"
        }

        var encoding: String? = null
        for (part in parts.drop(1)) {
            if (part.startsWith("charset=", ignoreCase = true)) {
                encoding = part.substring("charset=".length).trim()
            }
        }
        return Pair(mime, encoding)
    }
}
