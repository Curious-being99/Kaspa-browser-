package com.example.network.kaspa

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Read-only adapter for Kasvio's address-scoped KCC-20 index.
 *
 * The indexer is a discovery/display source only. Its rows are never converted
 * into trusted UTXO entries or passed to the native signer. Before a spend,
 * Rust must re-fetch each outpoint from the connected Kaspa node and authenticate
 * the exact node-returned UTXO and covenant program.
 */
object KasvioKcc20IndexerClient {
    const val API_BASE_URL = "https://kasvio.network/api/kcc20/v1"
    private const val DEFAULT_PAGE_SIZE = 100
    private const val MAX_PAGES = 20
    private const val CONNECT_TIMEOUT_MS = 7_000
    private const val READ_TIMEOUT_MS = 12_000

    data class AddressSnapshot(
        val address: String,
        val network: String,
        val referenceRevision: String,
        val tokens: List<JSONObject>,
        val pagesRead: Int
    )

    /**
     * Fetch all address-scoped KCC-20 token rows using the opaque page cursor.
     * Any page failure, identity mismatch, repeated cursor, duplicate token ID,
     * or revision change fails the whole snapshot instead of reporting a false
     * zero/partial balance.
     */
    suspend fun fetchAddressTokens(
        address: String,
        network: String,
        baseUrl: String = API_BASE_URL,
        pageSize: Int = DEFAULT_PAGE_SIZE
    ): Result<AddressSnapshot> = withContext(Dispatchers.IO) {
        try {
            val normalizedNetwork = normalizeNetwork(network)
                ?: throw IllegalArgumentException("Unsupported Kasvio network: $network")
            val cleanAddress = address.trim().lowercase()
            val expectedPrefix = if (normalizedNetwork == "mainnet") "kaspa:" else "kaspatest:"
            require(cleanAddress.startsWith(expectedPrefix) && cleanAddress.length > expectedPrefix.length + 10) {
                "Wallet address does not match selected network ($expectedPrefix...)"
            }
            val cleanBase = baseUrl.trim().trimEnd('/')
            require(cleanBase.startsWith("https://", ignoreCase = true)) {
                "Kasvio indexer must use HTTPS"
            }
            val limit = pageSize.coerceIn(1, 100)
            val encodedAddress = URLEncoder.encode(cleanAddress, Charsets.UTF_8.name()).replace("+", "%20")
            val tokenRows = mutableListOf<JSONObject>()
            val seenTokenIds = HashSet<String>()
            val seenCursors = HashSet<String>()
            var cursor: String? = null
            var revision: String? = null
            var pages = 0

            do {
                if (pages >= MAX_PAGES) {
                    throw IOException("Kasvio address pagination exceeded the $MAX_PAGES page safety limit")
                }
                val cursorQuery = cursor?.let {
                    "&cursor=" + URLEncoder.encode(it, Charsets.UTF_8.name()).replace("+", "%20")
                }.orEmpty()
                val requestUrl = "$cleanBase/addresses/$encodedAddress/tokens?limit=$limit$cursorQuery"
                val root = getJson(requestUrl)
                validateEnvelope(root, cleanAddress, normalizedNetwork)

                val pageRevision = firstString(
                    root,
                    "referenceRevision", "reference_revision", "revision", "snapshotRevision", "snapshot_revision"
                ) ?: throw IOException("Kasvio response omitted its reference revision")
                if (revision == null) revision = pageRevision
                else if (revision != pageRevision) {
                    throw IOException("Kasvio index revision changed during address pagination; retry the snapshot")
                }

                val rows = root.optJSONArray("tokens")
                    ?: root.optJSONObject("data")?.optJSONArray("tokens")
                    ?: root.optJSONArray("items")
                    ?: throw IOException("Kasvio response did not contain a token array")
                for (i in 0 until rows.length()) {
                    val row = rows.optJSONObject(i)
                        ?: throw IOException("Kasvio returned a malformed token row")
                    validateRowOwner(row, cleanAddress)
                    val tokenId = firstString(
                        row, "covenantId", "covenant_id", "tokenId", "token_id", "contractId", "contract_id"
                    )?.lowercase()?.removePrefix("0x")
                        ?: throw IOException("Kasvio token row omitted its covenant identity")
                    if (!tokenId.matches(Regex("[0-9a-f]{64}"))) {
                        throw IOException("Kasvio returned an invalid KCC-20 covenant ID")
                    }
                    if (!seenTokenIds.add(tokenId)) {
                        throw IOException("Kasvio returned a duplicate token across address pages")
                    }
                    tokenRows += row
                }

                pages++
                cursor = firstString(
                    root, "nextCursor", "next_cursor", "nextPageCursor", "next_page_cursor"
                ) ?: root.optJSONObject("pagination")?.let {
                    firstString(it, "nextCursor", "next_cursor", "next")
                }
                if (cursor != null && !seenCursors.add(cursor)) {
                    throw IOException("Kasvio repeated an address-page cursor")
                }
            } while (!cursor.isNullOrBlank())

            Result.success(
                AddressSnapshot(
                    address = cleanAddress,
                    network = normalizedNetwork,
                    referenceRevision = revision ?: throw IOException("Kasvio returned no snapshot revision"),
                    tokens = tokenRows,
                    pagesRead = pages
                )
            )
        } catch (error: Throwable) {
            Result.failure(error)
        }
    }

    private fun validateEnvelope(root: JSONObject, address: String, network: String) {
        val responseAddress = firstString(root, "address", "walletAddress", "wallet_address")
            ?: throw IOException("Kasvio response omitted the queried wallet address")
        if (!responseAddress.equals(address, ignoreCase = true)) {
            throw IOException("Kasvio response address does not match the requested wallet")
        }
        val responseNetwork = firstString(root, "network", "networkId", "network_id")
            ?: throw IOException("Kasvio response omitted its network identity")
        val normalizedResponse = normalizeNetwork(responseNetwork)
            ?: throw IOException("Kasvio returned an unsupported network identity")
        if (normalizedResponse != network) {
            throw IOException("Kasvio response network does not match the selected wallet network")
        }
    }

    private fun validateRowOwner(row: JSONObject, address: String) {
        val owner = firstString(
            row, "ownerAddress", "owner_address", "address", "holderAddress", "holder_address"
        )
        if (owner != null && !owner.equals(address, ignoreCase = true)) {
            throw IOException("Kasvio token row belongs to a different wallet address")
        }
    }

    private fun firstString(json: JSONObject, vararg keys: String): String? {
        for (key in keys) {
            if (!json.has(key) || json.isNull(key)) continue
            val value = json.opt(key)?.toString()?.trim().orEmpty()
            if (value.isNotBlank() && !value.equals("null", ignoreCase = true)) return value
        }
        return null
    }

    private fun normalizeNetwork(value: String): String? = when (
        value.trim().lowercase().replace('_', '-').replace(' ', '-')
    ) {
        "mainnet", "kaspa-mainnet", "kaspa" -> "mainnet"
        "testnet-10", "testnet10", "kaspa-testnet-10", "kaspatest" -> "testnet-10"
        else -> null
    }

    private fun getJson(url: String): JSONObject {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "KaspaBrowserWallet/1.0 (Kasvio KCC-20)")
        }
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                throw IOException("Kasvio KCC-20 indexer returned HTTP $code")
            }
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            if (body.isBlank()) throw IOException("Kasvio returned an empty KCC-20 response")
            return JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }
}
