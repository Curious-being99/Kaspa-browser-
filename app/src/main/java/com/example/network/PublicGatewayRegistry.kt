package com.example.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

data class PublicGatewayStatus(
    val url: String,
    val reachable: Boolean,
    val responseCode: Int?,
    val latencyMs: Long?
)

data class GatewayCrossCheck(
    val gateway: String,
    val body: ByteArray,
    val sha256: String,
    val contentType: String
)

object PublicGatewayRegistry {
    private const val REGISTRY_URL = "https://raw.githubusercontent.com/ipfs/public-gateway-checker/main/gateways.json"
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()

    suspend fun discoverAndCheck(): List<PublicGatewayStatus> = withContext(Dispatchers.IO) {
        val gatewayUrls = fetchGatewayBases()
        coroutineScope {
            gatewayUrls.map { gateway -> async(Dispatchers.IO) { checkGateway(gateway) } }.awaitAll()
        }
    }

    suspend fun fetchGatewayBases(): List<String> = withContext(Dispatchers.IO) {
        val connection = (URL(REGISTRY_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (connection.responseCode !in 200..299) return@withContext emptyList()
            val array = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
            (0 until array.length()).mapNotNull { i ->
                array.optString(i).trim().trimEnd('/').takeIf { it.startsWith("https://") }
            }.distinct()
        } finally {
            connection.disconnect()
        }
    }

    suspend fun crossCheck(cid: String, primaryGateway: String, primaryBody: ByteArray): List<GatewayCrossCheck> = withContext(Dispatchers.IO) {
        if (!isIpfsCid(cid) || primaryBody.size > MAX_CONTENT_BYTES) return@withContext emptyList()
        val primaryHost = runCatching { URL(primaryGateway).host.lowercase() }.getOrNull() ?: return@withContext emptyList()
        val gateways = fetchGatewayBases().filter { base ->
            runCatching { URL(base).host.lowercase() }.getOrNull()?.let { it != primaryHost } == true
        }.distinctBy { runCatching { URL(it).host.lowercase() }.getOrNull() }
        val primaryHash = CryptoUtils.sha256Bytes(primaryBody)
        coroutineScope {
            gateways.take(4).map { gateway ->
                async(Dispatchers.IO) { fetchFromGateway(gateway, cid) }
            }.awaitAll().filterNotNull().filter { result ->
                result.sha256.equals(primaryHash, ignoreCase = true) &&
                    result.body.contentEquals(primaryBody)
            }
        }
    }

    private fun isIpfsCid(cid: String): Boolean =
        cid.matches(Regex("Qm[1-9A-HJ-NP-Za-km-z]{44}")) ||
            cid.matches(Regex("b[a-z2-7]{20,120}"))

    private fun fetchFromGateway(gateway: String, cid: String): GatewayCrossCheck? {
        val request = Request.Builder().url("$gateway/ipfs/$cid").get().build()
        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val bodyStream = response.body ?: return null
                val contentLength = bodyStream.contentLength()
                if (contentLength > MAX_CONTENT_BYTES) return null
                val bytes = bodyStream.byteStream().readBounded(MAX_CONTENT_BYTES) ?: return null
                GatewayCrossCheck(
                    gateway = gateway,
                    body = bytes,
                    sha256 = CryptoUtils.sha256Bytes(bytes),
                    contentType = response.header("Content-Type") ?: "application/octet-stream"
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun java.io.InputStream.readBounded(limit: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            total += read
            if (total > limit) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private const val MAX_CONTENT_BYTES = 8 * 1024 * 1024

    private fun checkGateway(gateway: String): PublicGatewayStatus {
        // Probe an actual, publicly documented IPFS CID. A response from the
        // hostname root (including HTTP 404) proves only that a web server exists,
        // not that the endpoint can serve IPFS content.
        val probeUrl = "$gateway/ipfs/bafybeicn7i3soqdgr7dwnrwytgq4zxy7a5jpkizrvhm5mv6bgjd32wm3q4"
        val connection = try {
            (URL(probeUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 8000
                requestMethod = "GET"
                instanceFollowRedirects = true
                setRequestProperty("Range", "bytes=0-0")
                setRequestProperty("Accept", "application/octet-stream")
            }
        } catch (_: Exception) {
            return PublicGatewayStatus(gateway, false, null, null)
        }
        val start = System.nanoTime()
        return try {
            val code = connection.responseCode
            val hasContent = if (code in 200..299) {
                connection.inputStream.use { it.read() >= 0 }
            } else {
                false
            }
            val latency = (System.nanoTime() - start) / 1_000_000
            PublicGatewayStatus(gateway, hasContent, code, latency)
        } catch (_: Exception) {
            PublicGatewayStatus(gateway, false, null, null)
        } finally {
            connection.disconnect()
        }
    }
}
