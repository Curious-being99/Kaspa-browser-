package com.example.network.kaspa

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
            val imageUrl = entryObj.optString("imageUrl", "").trim().takeIf {
                it.startsWith("http://") || it.startsWith("https://")
            }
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
        val encodedAddr = URLEncoder.encode(cleanAddress, Charsets.UTF_8.name())
        return "$cleanBase/data/$kascovNet/addr/$encodedAddr.json"
    }

    suspend fun fetchWalletTokenHoldings(
        walletAddress: String,
        network: String,
        context: Context? = null,
        baseUrl: String = Kcc20IndexerConfig.INDEXER_BASE_URL,
        tokenListOverride: Map<String, Kcc20TokenListEntry>? = null
    ): Result<List<Kcc20WalletToken>> = withContext(Dispatchers.IO) {
        try {
            val urlStr = buildAddressHoldingsUrl(walletAddress, network, baseUrl)
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 12000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "Kazium/1.0 (Android)")
            }
            val body = try {
                val code = conn.responseCode
                if (code != HttpURLConnection.HTTP_OK) {
                    return@withContext Result.failure(
                        IOException("KCC-20 indexer returned HTTP $code")
                    )
                }
                conn.inputStream.bufferedReader().use { it.readText() }
            } finally {
                conn.disconnect()
            }

            if (body.isBlank()) {
                return@withContext Result.failure(IOException("KCC-20 indexer returned an empty response"))
            }
            val tokenList = tokenListOverride ?: Kcc20TokenListRepository.loadTokenList(context)
            val tokens = parseAddressHoldingsResponse(
                responseBody = body,
                tokenList = tokenList
            )
            Result.success(tokens)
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
        tokenList: Map<String, Kcc20TokenListEntry>
    ): List<Kcc20WalletToken> {
        val trimmed = responseBody.trim()
        if (trimmed.isBlank()) {
            throw IOException("Empty KCC-20 indexer payload")
        }

        data class Bucket(
            val coins: LinkedHashMap<String, Kcc20TokenCoin> = linkedMapOf(),
            var coinAmountSum: BigInteger = BigInteger.ZERO,
            var explicitTotalBaseUnits: BigInteger? = null,
            val extraOutpoints: LinkedHashSet<String> = linkedSetOf(),
            var cellCount: Int = 0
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

        fun ingestCellObject(cell: JSONObject, fallbackCovId: String? = null) {
            if (cell.optBoolean("is_spent", false) || cell.optBoolean("spent", false)) return
            val covId = extractCovenantId(cell, fallbackCovId) ?: return
            val bucket = buckets.getOrPut(covId) { Bucket() }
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
            val isKnown = listEntry != null
            val displayName = listEntry?.name ?: "Unknown token ${covId.take(8)}"
            val displayTicker = listEntry?.ticker ?: ""
            val displayDecimals = listEntry?.decimals ?: 0

            val coinsList = bucket.coins.values.toList()
            val allOutpoints = (coinsList.map { it.outpoint } + bucket.extraOutpoints).distinct()

            Kcc20WalletToken(
                contractId = covId,
                ticker = displayTicker,
                name = displayName,
                balanceRaw = totalBaseUnits.toString(),
                decimals = displayDecimals,
                holderCount = if (bucket.cellCount > 0) bucket.cellCount.toLong() else null,
                validationStatus = if (isKnown) "indexed_listed" else "indexed_unlisted",
                marketPriceKas = null,
                marketPriceUsd = null,
                marketPriceSource = listEntry?.launchpad,
                priceUpdatedAtMs = now,
                priceChange24hPercent = null,
                imageUrl = listEntry?.imageUrl,
                outpoints = allOutpoints,
                coins = coinsList,
                isKnownToken = isKnown
            )
        }
    }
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
