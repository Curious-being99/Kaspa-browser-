package com.example.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

data class PublicGatewayStatus(
    val url: String,
    val reachable: Boolean,
    val responseCode: Int?,
    val latencyMs: Long?
)

object PublicGatewayRegistry {
    private const val REGISTRY_URL = "https://raw.githubusercontent.com/ipfs/public-gateway-checker/main/gateways.json"

    suspend fun discoverAndCheck(): List<PublicGatewayStatus> = withContext(Dispatchers.IO) {
        val gatewayUrls = readRegistry()
        coroutineScope {
            gatewayUrls.map { gateway ->
                async(Dispatchers.IO) { checkGateway(gateway) }
            }.awaitAll()
        }
    }

    private fun readRegistry(): List<String> {
        val connection = (URL(REGISTRY_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (connection.responseCode !in 200..299) return emptyList()
            val text = connection.inputStream.bufferedReader().use { it.readText() }
            val array = JSONArray(text)
            return (0 until array.length()).mapNotNull { index ->
                array.optString(index).takeIf { it.startsWith("https://") }
            }.distinct()
        } finally {
            connection.disconnect()
        }
    }

    private fun checkGateway(gateway: String): PublicGatewayStatus {
        val connection = try {
            (URL(gateway).openConnection() as HttpURLConnection).apply {
                connectTimeout = 3500
                readTimeout = 3500
                requestMethod = "HEAD"
                instanceFollowRedirects = false
            }
        } catch (_: Exception) {
            return PublicGatewayStatus(gateway, false, null, null)
        }
        val start = System.nanoTime()
        return try {
            val code = connection.responseCode
            val latency = (System.nanoTime() - start) / 1_000_000
            PublicGatewayStatus(gateway, code in 200..499, code, latency)
        } catch (_: Exception) {
            PublicGatewayStatus(gateway, false, null, null)
        } finally {
            connection.disconnect()
        }
    }
}
