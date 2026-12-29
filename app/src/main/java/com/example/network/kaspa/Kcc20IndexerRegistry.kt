package com.example.network.kaspa

import com.example.network.CryptoUtils

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicReference

/**
 * Single configuration home for the KCC-20 indexer and curated token list.
 */
object Kcc20IndexerConfig {
    /** Base URL for querying KCC-20 holdings by wallet address only. */
    const val INDEXER_BASE_URL = "https://kascov.io"
    const val KASVIO_PRIMARY_API_V4 = "https://kasvio.network/api/kcc20/v4"
    const val FALLBACK_INDEXER_BASE_URL = "https://kascov.io/data/mainnet"

    /** Bundled asset filename for the verified covenant-ID-keyed token metadata list. */
    const val BUNDLED_TOKEN_LIST_ASSET = "kcc20_tokens.json"
}

/**
 * Individual KCC-20 token UTXO/coin entry reported by the indexer for display & tracking.
 */
data class Kcc20TokenCoin(
    val outpoint: String,
    val txId: String,
    val index: Int,
    val amountBaseUnits: String,
    val sompiAmount: Long? = null
)

/**
 * Curated metadata entry loaded exclusively from the bundled token list keyed by covenant ID.
 */
data class Kcc20TokenListEntry(
    val covenantId: String,
    val name: String,
    val ticker: String,
    val decimals: Int,
    val network: String? = null,
    val launchpad: String = "Kaspa Covenant",
    val imageUrl: String? = null
)

/**
 * Loads curated KCC-20 token metadata keyed strictly by covenant ID from [Kcc20IndexerConfig.BUNDLED_TOKEN_LIST_ASSET].
 * Never trusts or reads token names, tickers, or decimals reported by an arbitrary indexer or contract response.
 */
object Kcc20TokenListRepository {
    private val cachedEntries = AtomicReference<Map<String, Kcc20TokenListEntry>?>(null)

    fun loadTokenList(context: Context? = null): Map<String, Kcc20TokenListEntry> {
        cachedEntries.get()?.let { return it }

        val jsonText = readBundledJsonText(context)
        val parsed = if (!jsonText.isNullOrBlank()) {
            parseTokenListJson(jsonText)
        } else {
            emptyMap()
        }
        if (parsed.isNotEmpty()) {
            cachedEntries.compareAndSet(null, parsed)
            return cachedEntries.get() ?: parsed
        }
        return parsed
    }

    internal fun resetCacheForTests() {
        cachedEntries.set(null)
    }

    fun findByCovenantId(
        covenantId: String,
        context: Context? = null,
        tokenListOverride: Map<String, Kcc20TokenListEntry>? = null
    ): Kcc20TokenListEntry? {
        val cleanId = covenantId.trim().lowercase().removePrefix("0x")
        if (!cleanId.matches(Regex("[0-9a-f]{64}"))) return null
        val registry = tokenListOverride ?: loadTokenList(context)
        return registry[cleanId]
    }

    internal fun parseTokenListJson(jsonText: String): Map<String, Kcc20TokenListEntry> {
        val root = JSONObject(jsonText)
        val tokensObj = root.optJSONObject("tokens") ?: root
        val out = LinkedHashMap<String, Kcc20TokenListEntry>()
        val keys = tokensObj.keys()
        while (keys.hasNext()) {
            val rawKey = keys.next()
            val cleanId = rawKey.trim().lowercase().removePrefix("0x")
            if (!cleanId.matches(Regex("[0-9a-f]{64}"))) continue
            val entryObj = tokensObj.optJSONObject(rawKey) ?: continue
            val name = entryObj.optString("name", "").trim()
            val ticker = entryObj.optString("ticker", "").trim()
            if (name.isBlank() && ticker.isBlank()) continue
            val decimals = entryObj.optInt("decimals", 0).coerceIn(0, 18)
            val network = entryObj.optString("network", "").trim().takeIf { it.isNotBlank() && it != "null" }
            val launchpad = entryObj.optString("launchpad", "Kaspa Covenant").trim().ifBlank { "Kaspa Covenant" }
            val imageUrl = Kcc20IndexerClient.normalizeKcc20ImageUrl(entryObj.optString("imageUrl", ""))
            out[cleanId] = Kcc20TokenListEntry(
                covenantId = cleanId,
                name = name.ifBlank { ticker },
                ticker = ticker,
                decimals = decimals,
                network = network,
                launchpad = launchpad,
                imageUrl = imageUrl
            )
        }
        return out
    }

    private fun readBundledJsonText(context: Context?): String? {
        if (context != null) {
            runCatching {
                context.assets.open(Kcc20IndexerConfig.BUNDLED_TOKEN_LIST_ASSET).bufferedReader().use { it.readText() }
            }.getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
        }

        val candidateFiles = listOf(
            File("src/main/assets/${Kcc20IndexerConfig.BUNDLED_TOKEN_LIST_ASSET}"),
            File("app/src/main/assets/${Kcc20IndexerConfig.BUNDLED_TOKEN_LIST_ASSET}"),
            File("../app/src/main/assets/${Kcc20IndexerConfig.BUNDLED_TOKEN_LIST_ASSET}")
        )
        for (file in candidateFiles) {
            if (file.isFile) {
                runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
            }
        }

        val classLoader = Kcc20TokenListRepository::class.java.classLoader
        listOf(
            "assets/${Kcc20IndexerConfig.BUNDLED_TOKEN_LIST_ASSET}",
            Kcc20IndexerConfig.BUNDLED_TOKEN_LIST_ASSET
        ).forEach { resourcePath ->
            runCatching {
                classLoader?.getResourceAsStream(resourcePath)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }
}

/**
 * Fetches wallet KCC-20 token holdings for display only from the configured KCC-20 indexer.
 * Queries ONLY by the wallet's own Kaspa address (`mainnet` or `testnet-10`), sending nothing else.
 */
object Kcc20IndexerClient {
    private val HEX_64 = Regex("[0-9a-f]{64}")
    private val catalogImages = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val catalogLoadedAtMs = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private const val CATALOG_TTL_MS = 10 * 60 * 1000L

    fun normalizeKcc20ImageUrl(
        rawUrl: String?,
        baseUrl: String = Kcc20IndexerConfig.INDEXER_BASE_URL
    ): String? {
        val trimmed = rawUrl?.trim()?.takeIf { it.isNotBlank() && it != "null" } ?: return null
        val cleanBase = baseUrl.trim().trimEnd('/')
        return when {
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> "$cleanBase$trimmed"
            trimmed.startsWith("ipfs://", ignoreCase = true) -> {
                val cidPath = trimmed.substring(7).trimStart('/').removePrefix("ipfs/")
                if (cidPath.isNotBlank()) "https://ipfs.io/ipfs/$cidPath" else null
            }
            else -> null
        }
    }

    fun resolveCachedTokenImageUrl(covenantId: String, network: String): String? {
        val net = normalizeKascovNetwork(network) ?: return null
        val cleanId = covenantId.trim().lowercase().removePrefix("0x")
        if (!cleanId.matches(HEX_64)) return null
        return catalogImages["$net:$cleanId"]
    }

    fun resolvePreferredTokenLogoUrl(
        covenantId: String,
        isMainnet: Boolean,
        explicitUrl: String? = null,
        listEntry: Kcc20TokenListEntry? = null
    ): Pair<String?, String?> {
        val cleanCov = covenantId.trim().lowercase().removePrefix("0x")
        val kascovNet = if (isMainnet) "mainnet" else "testnet-10"
        val validCov = cleanCov.matches(HEX_64)
        val kascovImg = if (validCov) "${Kcc20IndexerConfig.INDEXER_BASE_URL}/img/$kascovNet/$cleanCov" else null
        val cachedImg = if (validCov) catalogImages["$kascovNet:$cleanCov"] else null
        val primary = normalizeKcc20ImageUrl(explicitUrl)
            ?: normalizeKcc20ImageUrl(listEntry?.imageUrl)
            ?: cachedImg
            ?: kascovImg
        val fallback = if (kascovImg != null && !kascovImg.equals(primary, ignoreCase = true)) {
            kascovImg
        } else {
            cachedImg?.takeIf { !it.equals(primary, ignoreCase = true) }
        }
        return primary to fallback
    }

    fun buildAddressHoldingsUrl(
        walletAddress: String,
        network: String,
        baseUrl: String = Kcc20IndexerConfig.INDEXER_BASE_URL
    ): String {
        val kascovNet = normalizeKascovNetwork(network)
            ?: throw IllegalArgumentException("Unsupported KCC-20 network: $network")
        val cleanAddress = walletAddress.trim().lowercase()
        val expectedPrefix = if (kascovNet == "mainnet") "kaspa:" else "kaspatest:"
        require(cleanAddress.startsWith(expectedPrefix) && cleanAddress.length > expectedPrefix.length + 10) {
            "Wallet address must match selected KCC-20 network ($expectedPrefix...)"
        }
        val cleanBase = baseUrl.trim().trimEnd('/')
        require(cleanBase.startsWith("http://") || cleanBase.startsWith("https://")) {
            "Invalid KCC-20 indexer base URL: $baseUrl"
        }
        // Kascov's documented address route takes the literal Kaspa address as
        // one path segment: /data/{network}/addr/{address}.json. Do not form-query
        // encode the colon in the address; some edge proxies route the encoded
        // segment differently from the documented canonical path.
        return "$cleanBase/data/$kascovNet/addr/$cleanAddress.json"
    }

    fun buildTokenEventsUrl(
        covenantId: String,
        network: String,
        limit: Int = 200,
        order: String = "desc",
        baseUrl: String = Kcc20IndexerConfig.INDEXER_BASE_URL
    ): String {
        val kascovNet = normalizeKascovNetwork(network)
            ?: throw IllegalArgumentException("Unsupported KCC-20 network: $network")
        val cleanId = covenantId.trim().lowercase().removePrefix("0x")
        require(cleanId.matches(HEX_64)) { "Invalid KCC-20 covenant ID" }
        require(order == "asc" || order == "desc") { "Invalid KCC-20 event order: $order" }
        val cleanBase = baseUrl.trim().trimEnd('/')
        require(cleanBase.startsWith("http://") || cleanBase.startsWith("https://")) {
            "Invalid KCC-20 indexer base URL: $baseUrl"
        }
        return "$cleanBase/data/$kascovNet/token/$cleanId/events?limit=${limit.coerceIn(1, 5000)}&order=$order"
    }

    fun buildOwnerTransfersUrl(
        ownerKey: String,
        network: String,
        limit: Int = 100,
        baseUrl: String = Kcc20IndexerConfig.INDEXER_BASE_URL
    ): String {
        val kascovNet = normalizeKascovNetwork(network)
            ?: throw IllegalArgumentException("Unsupported KCC-20 network: $network")
        val cleanOwner = ownerKey.trim().lowercase().removePrefix("0x")
        require(cleanOwner.matches(HEX_64) || cleanOwner.startsWith("p2pkh:") || cleanOwner.startsWith("p2pkh-ecdsa:")) {
            "Invalid owner key for KCC-20 transfers query"
        }
        val cleanBase = baseUrl.trim().trimEnd('/')
        require(cleanBase.startsWith("http://") || cleanBase.startsWith("https://")) {
            "Invalid KCC-20 indexer base URL: $baseUrl"
        }
        val encodedOwner = URLEncoder.encode(cleanOwner, Charsets.UTF_8.name())
        return "$cleanBase/data/$kascovNet/transfers?owner=$encodedOwner&limit=${limit.coerceIn(1, 200)}"
    }

    private fun httpGetStringWithRetry(
        urlStr: String,
        attempts: Int = 3,
        connectMs: Int = 8000,
        readMs: Int = 12000
    ): Pair<Int, String?> {
        var lastResponse: Pair<Int, String?> = 0 to null
        repeat(attempts.coerceAtLeast(1)) { attempt ->
            lastResponse = httpGetString(urlStr, connectMs, readMs)
            val transient = lastResponse.first == 429 ||
                lastResponse.first == 500 ||
                lastResponse.first == 502 ||
                lastResponse.first == 503 ||
                lastResponse.first == 504
            if (!transient || attempt == attempts - 1) return lastResponse
            Thread.sleep(400L * (attempt + 1))
        }
        return lastResponse
    }

    private fun httpGetString(urlStr: String, connectMs: Int = 8000, readMs: Int = 12000): Pair<Int, String?> {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = connectMs
            readTimeout = readMs
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "Kazium/1.0 (Android)")
        }
        return try {
            val code = conn.responseCode
            val body = if (code == HttpURLConnection.HTTP_OK) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
            code to body
        } finally {
            conn.disconnect()
        }
    }

    suspend fun fetchWalletTokenHoldings(
        walletAddress: String,
        network: String,
        context: Context? = null,
        baseUrl: String = Kcc20IndexerConfig.INDEXER_BASE_URL,
        tokenListOverride: Map<String, Kcc20TokenListEntry>? = null
    ): Result<List<Kcc20WalletToken>> = withContext(Dispatchers.IO) {
        try {
            val kascovNet = normalizeKascovNetwork(network) ?: "mainnet"
            val urlStr = buildAddressHoldingsUrl(walletAddress, network, baseUrl)
            val (code, body) = httpGetStringWithRetry(urlStr)
            if (code != HttpURLConnection.HTTP_OK || body == null) {
                return@withContext Result.failure(
                    IOException("KCC-20 indexer returned HTTP $code")
                )
            }
            if (body.isBlank()) {
                return@withContext Result.failure(IOException("KCC-20 indexer returned an empty response"))
            }
            val tokenList = tokenListOverride ?: Kcc20TokenListRepository.loadTokenList(context)
            val cleanBase = baseUrl.trim().trimEnd('/')
            val isLocalLoopback = cleanBase.contains("127.0.0.1") || cleanBase.contains("localhost")
            val parsed = parseAddressHoldingsResponse(
                responseBody = body,
                tokenList = tokenList,
                network = kascovNet
            )
            if (!isLocalLoopback && parsed.any { t ->
                    if (!t.isKnownToken) return@any false
                    val cov = t.contractId.lowercase()
                    val listEntry = tokenList[cov]
                    val fallbackUrl = "${Kcc20IndexerConfig.INDEXER_BASE_URL}/img/$kascovNet/$cov"
                    listEntry?.imageUrl == null && t.imageUrl == fallbackUrl
                }
            ) {
                refreshCatalogImageCache(kascovNet, cleanBase)
            }
            val enriched = parsed.map { token ->
                if (!token.isKnownToken) {
                    if (token.imageUrl != null) token.copy(imageUrl = null) else token
                } else {
                    val cov = token.contractId.lowercase()
                    val fallbackUrl = "${Kcc20IndexerConfig.INDEXER_BASE_URL}/img/$kascovNet/$cov"
                    val catalogImg = catalogImages["$kascovNet:$cov"]
                    if (token.imageUrl == fallbackUrl && !catalogImg.isNullOrBlank()) {
                        token.copy(imageUrl = catalogImg)
                    } else {
                        token
                    }
                }
            }
            Result.success(enriched)
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    suspend fun refreshCatalogImageCache(
        network: String,
        baseUrl: String = Kcc20IndexerConfig.INDEXER_BASE_URL
    ) = withContext(Dispatchers.IO) {
        val kascovNet = normalizeKascovNetwork(network) ?: return@withContext
        val now = System.currentTimeMillis()
        val lastLoaded = catalogLoadedAtMs[kascovNet] ?: 0L
        if (now - lastLoaded < CATALOG_TTL_MS) return@withContext

        val cleanBase = baseUrl.trim().trimEnd('/')
        val url = "$cleanBase/data/$kascovNet/tokens.json"
        val (code, body) = runCatching { httpGetString(url, connectMs = 5000, readMs = 8000) }
            .getOrDefault(0 to null)
        if (code != HttpURLConnection.HTTP_OK || body.isNullOrBlank()) return@withContext

        runCatching {
            val root = JSONObject(body)
            val arr = root.optJSONArray("tokens") ?: return@runCatching
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val covId = sequenceOf("covenant_id", "covenantId", "token_id", "tokenId")
                    .mapNotNull { obj.optString(it, "").trim().lowercase().removePrefix("0x").takeIf { v -> v.matches(HEX_64) } }
                    .firstOrNull() ?: continue
                val img = sequenceOf(
                    "claimed_image", "listed_image", "image", "image_url", "imageUrl",
                    "listedImage", "claimedImage", "icon", "icon_url", "logo", "logo_url"
                ).mapNotNull { normalizeKcc20ImageUrl(obj.optString(it, ""), cleanBase) }
                    .firstOrNull()
                    ?: obj.optString("claimed_image_hash", "").trim().takeIf { it.isNotBlank() && it != "null" }
                        ?.let { "$cleanBase/img/$kascovNet/$covId" }
                if (!img.isNullOrBlank()) {
                    catalogImages["$kascovNet:$covId"] = img
                }
            }
            catalogLoadedAtMs[kascovNet] = now
        }
    }

    /**
     * Fetches real KCC-20 transaction history for a wallet address from the KCC-20 indexer:
     * 1. Queries `{base}/data/{network}/addr/{address}.json` (trades, pubkey, chain tip DAA/time).
     * 2. Queries `{base}/data/{network}/transfers?owner={pubkey}&limit=100` (on-chain transfers, splits, merges).
     * Resolves names, tickers, and decimals strictly from [tokenListOverride] / bundled token list.
     */
    suspend fun fetchWalletHistory(
        walletAddress: String,
        network: String,
        context: Context? = null,
        baseUrl: String = Kcc20IndexerConfig.INDEXER_BASE_URL,
        tokenListOverride: Map<String, Kcc20TokenListEntry>? = null
    ): Result<List<Kcc20TransactionHistoryItem>> = withContext(Dispatchers.IO) {
        try {
            val kascovNet = normalizeKascovNetwork(network)
                ?: return@withContext Result.failure(IllegalArgumentException("Unsupported KCC-20 network: $network"))
            val cleanAddress = walletAddress.trim().lowercase()
            val addrUrl = buildAddressHoldingsUrl(cleanAddress, kascovNet, baseUrl)
            val (addrCode, addrBody) = try {
                httpGetString(addrUrl)
            } catch (e: Throwable) {
                0 to null
            }

            if (addrCode !in listOf(HttpURLConnection.HTTP_OK, HttpURLConnection.HTTP_NOT_FOUND) && addrBody == null) {
                // Still check if we can resolve pubkey locally and try transfers; if both fail, propagate failure
            }

            val addrRoot = addrBody?.takeIf { it.isNotBlank() }?.let {
                runCatching { JSONObject(it) }.getOrNull()
            }
            val ownerFromAddr = addrRoot?.let { root ->
                root.optString("pubkey", "").trim().lowercase().removePrefix("0x").takeIf { it.matches(HEX_64) }
                    ?: root.optString("owner", "").trim().lowercase().removePrefix("0x").let { raw ->
                        if (raw.length == 66 && (raw.startsWith("00") || raw.startsWith("01"))) raw.substring(2) else raw
                    }.takeIf { it.matches(HEX_64) }
            }
            val decodedPubKey = ownerFromAddr ?: runCatching {
                val spk = KaspaTransactionEngine.decodeAddressToScriptPublicKey(cleanAddress)
                if (spk.version == 0 && spk.script.length == 68 && spk.script.startsWith("20") && spk.script.endsWith("ac")) {
                    spk.script.substring(2, 66).lowercase()
                } else null
            }.getOrNull()

            var transfersCode = 0
            var transfersBody: String? = null
            if (!decodedPubKey.isNullOrBlank()) {
                val transfersUrl = buildOwnerTransfersUrl(decodedPubKey, kascovNet, limit = 100, baseUrl = baseUrl)
                val trResp = runCatching { httpGetString(transfersUrl) }.getOrNull()
                if (trResp != null) {
                    transfersCode = trResp.first
                    transfersBody = trResp.second
                }
            }

            val addrFailed = addrCode != HttpURLConnection.HTTP_OK && addrCode != HttpURLConnection.HTTP_NOT_FOUND
            val transfersFailed = decodedPubKey.isNullOrBlank() ||
                (transfersCode != HttpURLConnection.HTTP_OK && transfersCode != HttpURLConnection.HTTP_NOT_FOUND)
            if (addrFailed && transfersFailed) {
                return@withContext Result.failure(
                    IOException("KCC-20 history indexer unavailable (addr HTTP $addrCode, transfers HTTP $transfersCode)")
                )
            }

            // Kascov's global /transfers feed is intentionally limited to tokens
            // bound to verified markets. Wallet history must also include ordinary
            // KCC-20 covenant activity, so fetch each token's documented event page
            // for covenant IDs actually returned by this address lookup.
            val tokenIds = linkedSetOf<String>()
            addrRoot?.optJSONArray("covenants")?.let { rows ->
                for (i in 0 until rows.length()) {
                    val row = rows.optJSONObject(i) ?: continue
                    val id = sequenceOf("covenant_id", "covenantId", "token_id", "tokenId")
                        .mapNotNull { key ->
                            row.optString(key, "").trim().lowercase().removePrefix("0x")
                                .takeIf { it.matches(HEX_64) }
                        }.firstOrNull()
                    if (id != null) tokenIds += id
                }
            }
            addrRoot?.let { root ->
                for (arrayKey in listOf("token_holdings", "tokens", "holdings", "balances")) {
                    val rows = root.optJSONArray(arrayKey) ?: continue
                    for (i in 0 until rows.length()) {
                        val row = rows.optJSONObject(i) ?: continue
                        val id = sequenceOf("covenant_id", "covenantId", "token_id", "tokenId", "contractId")
                            .mapNotNull { key ->
                                row.optString(key, "").trim().lowercase().removePrefix("0x")
                                    .takeIf { it.matches(HEX_64) }
                            }.firstOrNull()
                        if (id != null) tokenIds += id
                    }
                }
            }

            val tokenEvents = JSONArray()
            for (tokenId in tokenIds) {
                val tokenUrl = buildTokenEventsUrl(tokenId, kascovNet, limit = 200, order = "desc", baseUrl = baseUrl)
                val tokenResponse = runCatching { httpGetString(tokenUrl) }.getOrNull() ?: continue
                if (tokenResponse.first != HttpURLConnection.HTTP_OK || tokenResponse.second.isNullOrBlank()) continue
                val tokenRoot = runCatching { JSONObject(tokenResponse.second!!) }.getOrNull() ?: continue
                val events = tokenRoot.optJSONArray("events") ?: continue
                for (i in 0 until events.length()) {
                    val source = events.optJSONObject(i) ?: continue
                    val event = JSONObject(source.toString())
                    if (!event.has("token_id")) event.put("token_id", tokenId)
                    if (!event.has("kind") && event.has("token_kind")) {
                        event.put("kind", event.optString("token_kind"))
                    }
                    tokenEvents.put(event)
                }
            }

            val combinedTransfers = JSONArray()
            transfersBody?.let { body ->
                runCatching {
                    val root = JSONObject(body)
                    val rows = root.optJSONArray("transfers") ?: root.optJSONArray("items")
                        ?: root.optJSONArray("events") ?: root.optJSONArray("result")
                    if (rows != null) for (i in 0 until rows.length()) rows.optJSONObject(i)?.let(combinedTransfers::put)
                }.onFailure {
                    runCatching {
                        val rows = JSONArray(body)
                        for (i in 0 until rows.length()) rows.optJSONObject(i)?.let(combinedTransfers::put)
                    }
                }
            }
            for (i in 0 until tokenEvents.length()) combinedTransfers.put(tokenEvents.getJSONObject(i))
            val combinedTransfersBody = if (combinedTransfers.length() > 0) {
                JSONObject().put("events", combinedTransfers).toString()
            } else transfersBody

            val tokenList = tokenListOverride ?: Kcc20TokenListRepository.loadTokenList(context)
            val history = parseAddressHistoryResponses(
                walletAddress = cleanAddress,
                ownerPubKeyHex = decodedPubKey,
                addrResponseBody = addrBody,
                transfersResponseBody = combinedTransfersBody,
                tokenList = tokenList
            )
            Result.success(history)
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    /**
     * Parses KCC-20 indexer JSON returned for a single wallet address into display-only [Kcc20WalletToken] entries.
     * - Stores `contractId`, summed `balanceRaw` (base units), and all reported `coins`/`outpoints`.
     * - Resolves names/tickers/decimals strictly from [tokenList] keyed by covenant ID.
     * - Never uses any name, ticker, or decimals claimed in [responseBody].
     * - Unlisted covenants use `"Unknown token <first8>"`, empty ticker, and `decimals = 0`.
     */
    fun parseAddressHoldingsResponse(
        responseBody: String,
        tokenList: Map<String, Kcc20TokenListEntry>,
        network: String = "mainnet"
    ): List<Kcc20WalletToken> {
        val kascovNet = normalizeKascovNetwork(network) ?: "mainnet"
        val trimmed = responseBody.trim()
        if (trimmed.isBlank()) {
            throw IOException("Empty KCC-20 indexer payload")
        }

        data class Bucket(
            val coins: LinkedHashMap<String, Kcc20TokenCoin> = linkedMapOf(),
            var coinAmountSum: BigInteger = BigInteger.ZERO,
            var explicitTotalBaseUnits: BigInteger? = null,
            val extraOutpoints: LinkedHashSet<String> = linkedSetOf(),
            var cellCount: Int = 0,
            var imageUrl: String? = null,
            var name: String? = null,
            var ticker: String? = null,
            var decimals: Int = -1
        )

        val buckets = LinkedHashMap<String, Bucket>()

        fun extractOutpoint(obj: JSONObject): Pair<String, Int>? {
            val outpointStr = sequenceOf("outpoint", "cell_outpoint", "cellOutpoint")
                .mapNotNull { obj.optString(it, "").trim().takeIf { v -> v.contains(":") } }
                .firstOrNull()
            if (outpointStr != null) {
                val parts = outpointStr.split(":")
                if (parts.size == 2) {
                    val txId = parts[0].trim().lowercase().removePrefix("0x")
                    val idx = parts[1].trim().toIntOrNull()
                    if (txId.matches(HEX_64) && idx != null && idx >= 0) {
                        return txId to idx
                    }
                }
            }

            val nestedOp = obj.optJSONObject("outpoint")
                ?: obj.optJSONObject("previousOutpoint")
                ?: obj.optJSONObject("previous_outpoint")
            val txSource = nestedOp ?: obj
            val txId = sequenceOf("txid", "txId", "transaction_id", "transactionId", "tx_id")
                .mapNotNull { key ->
                    txSource.optString(key, "").trim().lowercase().removePrefix("0x").takeIf { it.matches(HEX_64) }
                }
                .firstOrNull() ?: return null

            val vout = sequenceOf("index", "output_index", "outputIndex", "vout")
                .firstOrNull { txSource.has(it) && !txSource.isNull(it) }
                ?.let { txSource.optInt(it, -1) }
                ?: sequenceOf("index", "output_index", "outputIndex", "vout")
                    .firstOrNull { obj.has(it) && !obj.isNull(it) }
                    ?.let { obj.optInt(it, -1) }
                ?: -1
            if (vout < 0) return null
            return txId to vout
        }

        fun extractBaseUnits(obj: JSONObject): BigInteger? {
            val keys = listOf(
                "amount_base_units", "amountBaseUnits",
                "raw_amount", "rawAmount",
                "balance_raw", "balanceRaw",
                "token_amount", "tokenAmount",
                "balance_str", "balanceStr", "balance", "amount"
            )
            for (k in keys) {
                if (!obj.has(k) || obj.isNull(k)) continue
                val raw = obj.opt(k)?.toString()?.trim()?.takeIf { it.isNotBlank() && it != "null" } ?: continue
                val bi = raw.toBigIntegerOrNull()
                if (bi != null && bi.signum() >= 0) return bi
            }
            return null
        }

        fun extractSompi(obj: JSONObject): Long? {
            for (k in listOf("value_sompi", "amount_sompi", "kas_sompi", "sompi")) {
                if (obj.has(k) && !obj.isNull(k)) {
                    val v = obj.optLong(k, -1L)
                    if (v > 0L) return v
                }
            }
            val utxoEntry = obj.optJSONObject("utxoEntry") ?: obj.optJSONObject("utxo_entry")
            if (utxoEntry != null && utxoEntry.has("amount") && !utxoEntry.isNull("amount")) {
                val v = utxoEntry.optLong("amount", -1L)
                if (v > 0L) return v
            }
            return null
        }

        fun extractCovenantId(obj: JSONObject, fallbackId: String? = null): String? {
            val direct = sequenceOf("token_id", "tokenId", "covenant_id", "covenantId", "contract_id", "contractId", "class")
                .mapNotNull { key ->
                    obj.optString(key, "").trim().lowercase().removePrefix("0x").takeIf {
                        it.matches(HEX_64) && it != "0000000000000000000000000000000000000000000000000000000000000000"
                    }
                }
                .firstOrNull()
            if (direct != null) return direct
            val nestedCov = obj.optJSONObject("covenant")?.let { cov ->
                sequenceOf("token_id", "tokenId", "covenant_id", "covenantId")
                    .mapNotNull { cov.optString(it, "").trim().lowercase().removePrefix("0x").takeIf { v -> v.matches(HEX_64) } }
                    .firstOrNull()
            }
            return nestedCov ?: fallbackId
        }

        fun ingestBucketMetadata(obj: JSONObject, bucket: Bucket) {
            // Indexer releases may nest token metadata rather than flattening it
            // onto each holding. Accept those fields as display-only claims.
            val metadataSources = listOfNotNull(
                obj.optJSONObject("token"),
                obj.optJSONObject("metadata"),
                obj.optJSONObject("token_info"),
                obj.optJSONObject("tokenInfo"),
                obj.optJSONObject("token_metadata"),
                obj.optJSONObject("tokenMetadata"),
                obj.optJSONObject("token_details"),
                obj.optJSONObject("tokenDetails"),
                obj
            )
            if (bucket.name == null) {
                val hName = metadataSources.asSequence().mapNotNull { source ->
                    sequenceOf("listed_name", "listedName", "claimed_name", "claimedName", "token_name", "tokenName", "name", "title", "label")
                        .mapNotNull { key -> source.optString(key, "").trim().takeIf {
                            it.isNotBlank() && !it.equals("null", ignoreCase = true) && !it.startsWith("Unknown token", ignoreCase = true)
                        } }.firstOrNull()
                }.firstOrNull()
                if (hName != null) bucket.name = hName
            }
            if (bucket.ticker == null) {
                val hTicker = metadataSources.asSequence().mapNotNull { source ->
                    sequenceOf("listed_ticker", "listedTicker", "claimed_ticker", "claimedTicker", "token_ticker", "tokenTicker", "ticker", "symbol", "tick")
                        .mapNotNull { key -> source.optString(key, "").trim().takeIf {
                            it.isNotBlank() && !it.equals("null", ignoreCase = true)
                        } }.firstOrNull()
                }.firstOrNull()
                if (hTicker != null) bucket.ticker = hTicker
            }
            if (bucket.decimals < 0) {
                val hDecimals = metadataSources.asSequence().mapNotNull { source ->
                    sequenceOf("listed_decimals", "listedDecimals", "display_decimals", "displayDecimals", "claimed_decimals", "claimedDecimals", "decimals", "precision", "decimal")
                        .mapNotNull { key ->
                            if (!source.has(key) || source.isNull(key)) null
                            else source.opt(key)?.toString()?.trim()?.toIntOrNull()?.takeIf { d -> d in 0..18 }
                        }.firstOrNull()
                }.firstOrNull()
                if (hDecimals != null) bucket.decimals = hDecimals
            }
            if (bucket.imageUrl == null) {
                bucket.imageUrl = metadataSources.asSequence().flatMap { source ->
                    sequenceOf("listed_image", "listedImage", "claimed_image", "claimedImage",
                        "image", "image_url", "imageUrl", "icon", "icon_url", "iconUrl",
                        "logo", "logo_url", "logoUrl")
                        .mapNotNull { key -> normalizeKcc20ImageUrl(source.optString(key, "")) }
                }.firstOrNull()
            }
        }

        fun ingestCellObject(cell: JSONObject, fallbackCovId: String? = null) {
            if (cell.optBoolean("is_spent", false) || cell.optBoolean("spent", false)) return
            val covId = extractCovenantId(cell, fallbackCovId) ?: return
            val bucket = buckets.getOrPut(covId) { Bucket() }
            ingestBucketMetadata(cell, bucket)
            val amt = extractBaseUnits(cell)
            val op = extractOutpoint(cell)
            if (op != null) {
                val (txId, idx) = op
                val key = "$txId:$idx"
                if (!bucket.coins.containsKey(key)) {
                    val coinAmt = amt ?: BigInteger.ZERO
                    bucket.coins[key] = Kcc20TokenCoin(
                        outpoint = key,
                        txId = txId,
                        index = idx,
                        amountBaseUnits = coinAmt.toString(),
                        sompiAmount = extractSompi(cell)
                    )
                    bucket.coinAmountSum += coinAmt
                }
                bucket.extraOutpoints.add(key)
            } else if (amt != null && bucket.coins.isEmpty()) {
                bucket.explicitTotalBaseUnits = (bucket.explicitTotalBaseUnits ?: BigInteger.ZERO) + amt
            }
        }

        fun ingestHoldingObject(holding: JSONObject) {
            val covId = extractCovenantId(holding) ?: return
            val bucket = buckets.getOrPut(covId) { Bucket() }
            ingestBucketMetadata(holding, bucket)
            val explicitTotal = extractBaseUnits(holding)
            if (explicitTotal != null) {
                bucket.explicitTotalBaseUnits = (bucket.explicitTotalBaseUnits ?: BigInteger.ZERO) + explicitTotal
            }
            if (holding.has("cells") && !holding.isNull("cells")) {
                val cellsVal = holding.opt("cells")
                if (cellsVal is Number) {
                    bucket.cellCount += cellsVal.toInt()
                } else if (cellsVal is JSONArray) {
                    for (i in 0 until cellsVal.length()) {
                        cellsVal.optJSONObject(i)?.let { ingestCellObject(it, covId) }
                    }
                }
            }
            val nestedCoinArrays = listOf("coins", "utxos")
            for (arrKey in nestedCoinArrays) {
                val arr = holding.optJSONArray(arrKey) ?: continue
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { ingestCellObject(it, covId) }
                }
            }
            val outpointsArr = holding.optJSONArray("outpoints")
            if (outpointsArr != null) {
                for (i in 0 until outpointsArr.length()) {
                    val item = outpointsArr.opt(i)
                    when (item) {
                        is JSONObject -> ingestCellObject(item, covId)
                        is String -> {
                            val parts = item.trim().split(":")
                            if (parts.size == 2) {
                                val txId = parts[0].trim().lowercase().removePrefix("0x")
                                val idx = parts[1].trim().toIntOrNull()
                                if (txId.matches(HEX_64) && idx != null && idx >= 0) {
                                    val opKey = "$txId:$idx"
                                    bucket.extraOutpoints.add(opKey)
                                    if (!bucket.coins.containsKey(opKey)) {
                                        bucket.coins[opKey] = Kcc20TokenCoin(
                                            outpoint = opKey,
                                            txId = txId,
                                            index = idx,
                                            amountBaseUnits = "0"
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (explicitTotal == null && bucket.coins.isEmpty() && holding.has("amount")) {
                ingestCellObject(holding, covId)
            }
            val claimedImg = sequenceOf(
                "claimed_image", "listed_image", "image", "image_url", "imageUrl",
                "listedImage", "claimedImage", "icon", "icon_url", "logo", "logo_url"
            ).mapNotNull { normalizeKcc20ImageUrl(holding.optString(it, "")) }
                .firstOrNull()
            if (claimedImg != null && bucket.imageUrl == null) {
                bucket.imageUrl = claimedImg
            }
        }

        if (trimmed.startsWith("[")) {
            val arr = JSONArray(trimmed)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                if (obj.has("coins") || obj.has("outpoints") || obj.has("utxos") || obj.has("token_id") || obj.has("balance_str")) {
                    ingestHoldingObject(obj)
                } else {
                    ingestCellObject(obj)
                }
            }
        } else {
            val root = JSONObject(trimmed)
            if (root.has("error") && !root.isNull("error")) {
                val errVal = root.optString("error", "").trim()
                if (errVal.isNotBlank() && errVal != "null" && errVal != "false") {
                    throw IOException("KCC-20 indexer error: $errVal")
                }
            }
            val cellArray = root.optJSONArray("cells")
                ?: root.optJSONArray("utxos")
                ?: root.optJSONArray("coins")
                ?: root.optJSONArray("data")
            val holdingsArray = root.optJSONArray("token_holdings")
                ?: root.optJSONArray("tokens")
                ?: root.optJSONArray("holdings")
                ?: root.optJSONArray("balances")

            if (cellArray == null && holdingsArray == null) {
                val isAddressPayload = root.has("address") || root.has("network") || root.has("owner") || root.has("pubkey")
                if (!isAddressPayload) {
                    throw IOException("Unexpected KCC-20 indexer JSON schema")
                }
            }

            if (cellArray != null) {
                for (i in 0 until cellArray.length()) {
                    val obj = cellArray.optJSONObject(i) ?: continue
                    ingestCellObject(obj)
                }
            }
            if (holdingsArray != null) {
                for (i in 0 until holdingsArray.length()) {
                    val obj = holdingsArray.optJSONObject(i) ?: continue
                    ingestHoldingObject(obj)
                }
            }
        }

        val now = System.currentTimeMillis()
        return buckets.entries.mapNotNull { (covId, bucket) ->
            val totalBaseUnits = if (bucket.coins.isNotEmpty() && bucket.coinAmountSum.signum() > 0) {
                bucket.coinAmountSum
            } else {
                bucket.explicitTotalBaseUnits ?: bucket.coinAmountSum
            }
            if (totalBaseUnits.signum() <= 0) return@mapNotNull null

            val listEntry = tokenList[covId]
            val trustedListEntry = listEntry?.takeIf {
                it.network.isNullOrBlank() || normalizeKascovNetwork(it.network) == kascovNet
            }
            val isKnown = trustedListEntry != null
            val indexerName = bucket.name?.trim().takeIf {
                !it.isNullOrBlank() && !it.equals("null", ignoreCase = true) && !it.startsWith("Unknown token", ignoreCase = true)
            }
            val indexerTicker = bucket.ticker?.trim().takeIf { !it.isNullOrBlank() && !it.equals("null", ignoreCase = true) }
            val indexerDecimals = bucket.decimals.takeIf { it >= 0 }

            val displayName = trustedListEntry?.name
                ?: indexerName
                ?: indexerTicker
                ?: "Unknown token ${covId.take(8)}"
            val displayTicker = trustedListEntry?.ticker
                ?: indexerTicker
                ?: ""
            // Indexer precision is a claim, not trusted token metadata.
            val decimalsVerified = trustedListEntry != null
            val decimalsAvailable = trustedListEntry != null || bucket.decimals in 0..18
            val displayDecimals = trustedListEntry?.decimals?.coerceIn(0, 18)
                ?: bucket.decimals.takeIf { it in 0..18 }
                ?: 0

            val coinsList = bucket.coins.values.toList()
            val allOutpoints = (coinsList.map { it.outpoint } + bucket.extraOutpoints).distinct()

            // Only covenant IDs present in the trusted, network-matched token list
            // may resolve to a logo. Indexer-claimed images are untrusted metadata.
            val resolvedImage = trustedListEntry?.imageUrl
                ?: if (isKnown) catalogImages["$kascovNet:$covId"]
                    ?: "${Kcc20IndexerConfig.INDEXER_BASE_URL}/img/$kascovNet/$covId"
                else null

            Kcc20WalletToken(
                contractId = covId,
                ticker = displayTicker,
                name = displayName,
                balanceRaw = totalBaseUnits.toString(),
                decimals = displayDecimals,
                decimalsVerified = decimalsVerified,
                decimalsAvailable = decimalsAvailable,
                holderCount = if (bucket.cellCount > 0) bucket.cellCount.toLong() else null,
                validationStatus = if (isKnown) "indexed_listed" else "indexed_unlisted",
                marketPriceKas = null,
                marketPriceUsd = null,
                marketPriceSource = trustedListEntry?.launchpad,
                priceUpdatedAtMs = now,
                priceChange24hPercent = null,
                imageUrl = resolvedImage,
                outpoints = allOutpoints,
                coins = coinsList,
                isKnownToken = isKnown
            )
        }
    }

    /**
     * Parses Kascov address response (`trades[]`, optional `transfers[]`/`events[]`) and owner-filtered
     * `/transfers?owner=...` feed into deduplicated [Kcc20TransactionHistoryItem] records sorted newest-first.
     * Token tickers & decimals are resolved strictly from [tokenList] keyed by covenant ID.
     */
    fun parseAddressHistoryResponses(
        walletAddress: String,
        ownerPubKeyHex: String?,
        addrResponseBody: String?,
        transfersResponseBody: String?,
        tokenList: Map<String, Kcc20TokenListEntry>
    ): List<Kcc20TransactionHistoryItem> {
        val cleanAddress = walletAddress.trim().lowercase()
        val networkPrefix = cleanAddress.substringBefore(':').takeIf { it.isNotBlank() }
            ?: "kaspa"

        // Kascov movement owners may be covenant:<script-hash>, not wallet
        // addresses. Convert only this explicitly typed P2SH owner form using
        // Kaspa's canonical address codec. Never display arbitrary 32-byte IDs
        // as addresses: their script type cannot be inferred from hex alone.
        fun resolveOwnerAddress(rawOwner: String): String {
            val owner = rawOwner.trim().lowercase()
            if (owner.isBlank()) return ""
            if (owner.startsWith("$networkPrefix:")) {
                return owner.takeIf { CryptoUtils.isValidKaspaAddress(it, networkPrefix) }.orEmpty()
            }
            val covenantHash = owner.removePrefix("covenant:").removePrefix("0x")
                .takeIf { owner.startsWith("covenant:") }
            if (covenantHash != null && covenantHash.matches(HEX_64)) {
                return runCatching {
                    CryptoUtils.encodeP2shAddress(
                        CryptoUtils.hexToBytes(covenantHash),
                        prefix = networkPrefix
                    )
                }.getOrDefault("")
            }

            // Kascov owner fields also encode P2PK owners as either p2pk:<x-only-key>,
            // 00<x-only-key>, or a bare x-only public key. This path is intentionally
            // limited to owner_from/owner_to values; token/contract IDs are never passed
            // through this resolver.
            val p2pkHex = when {
                owner.startsWith("p2pk:") -> owner.removePrefix("p2pk:").removePrefix("0x")
                owner.startsWith("00") && owner.length == 66 -> owner.substring(2)
                owner.matches(HEX_64) -> owner
                else -> ""
            }
            if (p2pkHex.matches(HEX_64)) {
                return runCatching {
                    CryptoUtils.encodeRealKaspaAddress(
                        CryptoUtils.hexToBytes(p2pkHex),
                        prefix = networkPrefix
                    )
                }.getOrDefault("")
            }
            return ""
        }

        val itemsByKey = LinkedHashMap<String, Kcc20TransactionHistoryItem>()
        val tradeTimeByTxId = HashMap<String, Long>()

        val addrRoot = addrResponseBody?.trim()?.takeIf { it.isNotBlank() && it.startsWith("{") }?.let {
            runCatching { JSONObject(it) }.getOrNull()
        }
        val tipAtMs = addrRoot?.let {
            it.optLong("tip_at_ms", 0L).takeIf { v -> v > 0L }
                ?: it.optLong("generated_at_ms", 0L).takeIf { v -> v > 0L }
        }
        val tipDaa = addrRoot?.optLong("tip_daa", 0L)?.takeIf { it > 0L }
        val resolvedPubKey = addrRoot?.let { root ->
            root.optString("pubkey", "").trim().lowercase().removePrefix("0x").takeIf { it.matches(HEX_64) }
                ?: root.optString("owner", "").trim().lowercase().removePrefix("0x").let { raw ->
                    if (raw.length == 66 && (raw.startsWith("00") || raw.startsWith("01"))) raw.substring(2) else raw
                }.takeIf { it.matches(HEX_64) }
        } ?: ownerPubKeyHex?.trim()?.lowercase()?.removePrefix("0x")?.takeIf { it.matches(HEX_64) }

        fun estimateTimestampFromDaa(acceptingDaa: Long): Long {
            if (acceptingDaa > 0L && tipAtMs != null && tipDaa != null && tipDaa >= acceptingDaa) {
                val deltaMs = (tipDaa - acceptingDaa) * 100L // 10 BPS = 100ms per DAA score
                val est = tipAtMs - deltaMs
                if (est > 0L) return est
            }
            return tipAtMs ?: System.currentTimeMillis()
        }

        fun matchesOwner(candidate: String?): Boolean {
            val clean = candidate?.trim()?.lowercase()?.removePrefix("0x") ?: return false
            if (clean.isBlank() || clean == "null") return false
            if (clean == cleanAddress) return true
            val pub = resolvedPubKey ?: return false
            return clean == pub ||
                (clean.length == 66 && (clean.startsWith("00") || clean.startsWith("01")) && clean.substring(2) == pub) ||
                clean == "p2pk:$pub" ||
                clean == "p2pk-schnorr:$pub"
        }

        fun resolveExactAmountAndDouble(rawStr: String, decimals: Int): Pair<String, Double> {
            val bi = rawStr.trim().toBigIntegerOrNull() ?: BigInteger.ZERO
            val dbl = runCatching {
                bi.toBigDecimal().movePointLeft(decimals.coerceIn(0, 18)).toDouble()
            }.getOrDefault(0.0)
            return bi.toString() to dbl
        }

        fun ingestTradeObject(trade: JSONObject) {
            val txId = sequenceOf("txid", "txId", "transaction_id", "hash")
                .mapNotNull { trade.optString(it, "").trim().lowercase().removePrefix("0x").takeIf { v -> v.matches(HEX_64) } }
                .firstOrNull() ?: return
            val tokenId = sequenceOf("token_id", "tokenId", "covenant_id", "covenantId", "contractId")
                .mapNotNull { trade.optString(it, "").trim().lowercase().removePrefix("0x").takeIf { v -> v.matches(HEX_64) } }
                .firstOrNull() ?: return
            val side = trade.optString("side", trade.optString("operation", "")).trim().lowercase()
            val op = when (side) {
                "buy", "bid" -> "BUY"
                "sell", "ask" -> "SELL"
                else -> "SWAP"
            }
            val rawAmtStr = sequenceOf("base_amount_str", "baseAmountStr", "base_amount", "amountRaw", "amount")
                .firstOrNull { trade.has(it) && !trade.isNull(it) }
                ?.let { trade.opt(it)?.toString()?.trim()?.takeIf { v -> v.isNotBlank() && v != "null" } }
                ?: "0"
            val listEntry = tokenList[tokenId]
            val ticker = listEntry?.ticker ?: sequenceOf(
                "listed_ticker", "listedTicker", "claimed_ticker", "claimedTicker",
                "token_ticker", "tokenTicker", "ticker", "symbol", "tick"
            ).mapNotNull { k ->
                trade.optString(k, "").trim().takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            }.firstOrNull().orEmpty()
            val decimals = (listEntry?.decimals ?: sequenceOf(
                "listed_decimals", "listedDecimals", "display_decimals", "displayDecimals",
                "claimed_decimals", "claimedDecimals", "decimals", "precision", "decimal"
            ).firstOrNull { trade.has(it) && !trade.isNull(it) }
                ?.let { k -> trade.opt(k)?.toString()?.trim()?.toIntOrNull()?.takeIf { it >= 0 } }
                ?: 0).coerceIn(0, 18)
            val (exactRaw, amountDouble) = resolveExactAmountAndDouble(rawAmtStr, decimals)
            val acceptingDaa = trade.optLong("accepting_daa", 0L)
            val ts = trade.optLong("accepting_time_ms", trade.optLong("timestamp", 0L))
                .takeIf { it > 0L }
                ?: estimateTimestampFromDaa(acceptingDaa)
            tradeTimeByTxId[txId] = ts

            val marketCov = trade.optString("market_covenant_id", "").trim().lowercase()
            val cpAddr = trade.optString("counterparty_address", cleanAddress).trim().ifBlank { cleanAddress }
            // market_covenant_id is explicitly a covenant/script identifier,
            // unlike movement owner fields which may contain P2PK public keys.
            val marketAddress = marketCov.takeIf { it.matches(HEX_64) }
                ?.let { resolveOwnerAddress("covenant:$it") }.orEmpty()
            val fromAddr = if (op == "BUY") marketAddress else cpAddr
            val toAddr = if (op == "BUY") cpAddr else marketAddress
            val status = if (acceptingDaa > 0L) "ACCEPTED" else "PENDING"

            itemsByKey["$txId:$tokenId"] = Kcc20TransactionHistoryItem(
                txId = txId,
                tokenContractId = tokenId,
                ticker = ticker,
                operation = op,
                amount = amountDouble,
                amountRaw = exactRaw,
                fromAddress = resolveOwnerAddress(fromAddr),
                toAddress = resolveOwnerAddress(toAddr),
                timestamp = ts,
                status = status,
                feeKas = 0.0001,
                protocolType = KaspaProtocolType.KCC20_COVENANT,
                rawJson = trade.toString()
            )
        }

        fun ingestTransferEventObject(ev: JSONObject) {
            val txId = sequenceOf("txid", "txId", "transaction_id", "hash")
                .mapNotNull { ev.optString(it, "").trim().lowercase().removePrefix("0x").takeIf { v -> v.matches(HEX_64) } }
                .firstOrNull() ?: return
            val tokenId = sequenceOf("token_id", "tokenId", "covenant_id", "covenantId", "contractId")
                .mapNotNull { ev.optString(it, "").trim().lowercase().removePrefix("0x").takeIf { v -> v.matches(HEX_64) } }
                .firstOrNull() ?: return

            val key = "$txId:$tokenId"
            if (itemsByKey.containsKey(key)) {
                // Already recorded as an authoritative trade row with exact quote & accepting_time_ms
                return
            }

            val mktAct = ev.optJSONObject("market_activity")
            val mktSide = mktAct?.optString("side", "")?.trim()?.lowercase()
            val mktIdRaw = mktAct?.optString("market_id", "")?.trim()?.lowercase().orEmpty()
            val mktId = mktIdRaw.takeIf { it.matches(HEX_64) }
                ?.let { resolveOwnerAddress("covenant:$it") }.orEmpty()

            var outgoingSum = BigInteger.ZERO
            var incomingSum = BigInteger.ZERO
            var selfSum = BigInteger.ZERO
            val fromSources = LinkedHashSet<String>()
            val toTargets = LinkedHashSet<String>()

            fun processMovementList(arr: JSONArray?) {
                if (arr == null) return
                for (i in 0 until arr.length()) {
                    val m = arr.optJSONObject(i) ?: continue
                    val from = m.optString("owner_from", m.optString("from", "")).trim()
                    val to = m.optString("owner_to", m.optString("to", "")).trim()
                    val amt = m.opt("amount")?.toString()?.trim()?.toBigIntegerOrNull() ?: continue
                    if (amt.signum() <= 0) continue
                    val fromMe = matchesOwner(from)
                    val toMe = matchesOwner(to)
                    when {
                        fromMe && !toMe -> {
                            outgoingSum += amt
                            if (to.isNotBlank()) toTargets.add(to)
                        }
                        toMe && !fromMe -> {
                            incomingSum += amt
                            if (from.isNotBlank()) fromSources.add(from)
                        }
                        fromMe && toMe -> {
                            selfSum += amt
                        }
                    }
                }
            }

            val movements = ev.optJSONObject("attribution")?.optJSONArray("movements")
            processMovementList(movements)
            if (outgoingSum == BigInteger.ZERO && incomingSum == BigInteger.ZERO) {
                val deltas = ev.optJSONArray("deltas")
                processMovementList(deltas)
            }

            val kind = ev.optString("token_kind", ev.optString("kind", ev.optString("op", "transfer"))).trim().uppercase().ifBlank { "TRANSFER" }
            val (op, netAmountBi, fromAddr, toAddr) = when {
                mktSide == "buy" -> Quad(
                    "BUY",
                    if (incomingSum > BigInteger.ZERO) incomingSum else outgoingSum.takeIf { it > BigInteger.ZERO } ?: selfSum,
                    mktId.ifBlank { fromSources.firstOrNull().orEmpty() },
                    cleanAddress
                )
                mktSide == "sell" -> Quad(
                    "SELL",
                    if (outgoingSum > BigInteger.ZERO) outgoingSum else incomingSum.takeIf { it > BigInteger.ZERO } ?: selfSum,
                    cleanAddress,
                    mktId.ifBlank { toTargets.firstOrNull().orEmpty() }
                )
                outgoingSum > BigInteger.ZERO && incomingSum == BigInteger.ZERO -> Quad(
                    "SEND",
                    outgoingSum,
                    cleanAddress,
                    toTargets.firstOrNull().orEmpty()
                )
                incomingSum > BigInteger.ZERO && outgoingSum == BigInteger.ZERO -> Quad(
                    "RECEIVE",
                    incomingSum,
                    fromSources.firstOrNull().orEmpty(),
                    cleanAddress
                )
                outgoingSum > BigInteger.ZERO && incomingSum > BigInteger.ZERO -> {
                    if (incomingSum >= outgoingSum) {
                        Quad("RECEIVE", incomingSum - outgoingSum, fromSources.firstOrNull().orEmpty(), cleanAddress)
                    } else {
                        Quad("SEND", outgoingSum - incomingSum, cleanAddress, toTargets.firstOrNull().orEmpty())
                    }
                }
                selfSum > BigInteger.ZERO -> Quad(kind, selfSum, cleanAddress, cleanAddress)
                else -> {
                    // Fallback for custom single-record history objects (e.g. from /history)
                    val rawFallback = sequenceOf("amountRaw", "amt", "amount")
                        .firstOrNull { ev.has(it) && !ev.isNull(it) }
                        ?.let { ev.opt(it)?.toString()?.trim()?.toBigIntegerOrNull() }
                        ?: BigInteger.ZERO
                    if (rawFallback <= BigInteger.ZERO) return
                    val fFrom = ev.optString("owner_from", ev.optString("fromAddress", ev.optString("from", ""))).trim()
                    val fTo = ev.optString("owner_to", ev.optString("toAddress", ev.optString("to", ""))).trim()
                    val fOp = when {
                        matchesOwner(fFrom) && !matchesOwner(fTo) -> "SEND"
                        matchesOwner(fTo) && !matchesOwner(fFrom) -> "RECEIVE"
                        else -> kind
                    }
                    Quad(fOp, rawFallback, fFrom, fTo)
                }
            }
            if (netAmountBi <= BigInteger.ZERO) return

            val listEntry = tokenList[tokenId]
            val ticker = listEntry?.ticker ?: sequenceOf(
                "listed_ticker", "listedTicker", "claimed_ticker", "claimedTicker",
                "token_ticker", "tokenTicker", "ticker", "symbol", "tick"
            ).mapNotNull { k ->
                ev.optString(k, "").trim().takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            }.firstOrNull().orEmpty()
            val decimals = (listEntry?.decimals ?: sequenceOf(
                "listed_decimals", "listedDecimals", "display_decimals", "displayDecimals",
                "claimed_decimals", "claimedDecimals", "decimals", "precision", "decimal"
            ).firstOrNull { ev.has(it) && !ev.isNull(it) }
                ?.let { k -> ev.opt(k)?.toString()?.trim()?.toIntOrNull()?.takeIf { it >= 0 } }
                ?: 0).coerceIn(0, 18)
            val (exactRaw, amountDouble) = resolveExactAmountAndDouble(netAmountBi.toString(), decimals)
            val acceptingDaa = ev.optLong("accepting_daa", 0L)
            val ts = tradeTimeByTxId[txId]
                ?: ev.optLong("accepting_time_ms", ev.optLong("timestamp", ev.optLong("mtsAdd", 0L))).takeIf { it > 0L }
                ?: estimateTimestampFromDaa(acceptingDaa)
            val status = ev.optString("status", "").takeIf { it.isNotBlank() && it != "null" }
                ?: if (acceptingDaa > 0L) "ACCEPTED" else "PENDING"

            itemsByKey[key] = Kcc20TransactionHistoryItem(
                txId = txId,
                tokenContractId = tokenId,
                ticker = ticker,
                operation = op,
                amount = amountDouble,
                amountRaw = exactRaw,
                fromAddress = resolveOwnerAddress(fromAddr),
                toAddress = resolveOwnerAddress(toAddr),
                timestamp = ts,
                status = status,
                feeKas = 0.0001,
                protocolType = KaspaProtocolType.KCC20_COVENANT,
                rawJson = ev.toString()
            )
        }

        if (addrRoot != null) {
            val trades = addrRoot.optJSONArray("trades")
            if (trades != null) {
                for (i in 0 until trades.length()) {
                    trades.optJSONObject(i)?.let { ingestTradeObject(it) }
                }
            }
            for (k in listOf("transfers", "history", "items", "events")) {
                val arr = addrRoot.optJSONArray(k) ?: continue
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { ingestTransferEventObject(it) }
                }
            }
        }

        val trTrim = transfersResponseBody?.trim()
        if (!trTrim.isNullOrBlank()) {
            val trArray: JSONArray? = when {
                trTrim.startsWith("[") -> runCatching { JSONArray(trTrim) }.getOrNull()
                trTrim.startsWith("{") -> runCatching {
                    val obj = JSONObject(trTrim)
                    obj.optJSONArray("transfers") ?: obj.optJSONArray("items") ?: obj.optJSONArray("events") ?: obj.optJSONArray("result")
                }.getOrNull()
                else -> null
            }
            if (trArray != null) {
                for (i in 0 until trArray.length()) {
                    trArray.optJSONObject(i)?.let { ingestTransferEventObject(it) }
                }
            }
        }

        return itemsByKey.values.sortedByDescending { it.timestamp }
    }

    private data class Quad(
        val op: String,
        val amount: BigInteger,
        val from: String,
        val to: String
    )
}

/**
 * Returns normalized uppercase tickers shared by more than one distinct covenant ID.
 */
fun findDuplicateKcc20Tickers(tokens: List<Kcc20WalletToken>): Set<String> {
    val contractsByTicker = LinkedHashMap<String, MutableSet<String>>()
    for (token in tokens) {
        val tick = token.ticker.trim().uppercase()
        if (tick.isBlank()) continue
        val cleanId = token.contractId.trim().lowercase().removePrefix("0x")
        contractsByTicker.getOrPut(tick) { mutableSetOf() }.add(cleanId)
    }
    return contractsByTicker.filterValues { it.size > 1 }.keys
}
