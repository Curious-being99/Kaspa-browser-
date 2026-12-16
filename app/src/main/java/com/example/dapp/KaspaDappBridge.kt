package com.example.dapp

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.lifecycle.viewModelScope
import com.example.network.CryptoUtils
import com.example.network.SigningAuthorizationManager
import com.example.network.kaspa.KaspaTransactionEngine
import com.example.viewmodel.DecentralViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.Collections
import java.util.Locale
import java.util.UUID
import java.util.WeakHashMap
import java.util.concurrent.Executors

object KaspaDappBridge {
    private const val BRIDGE_NAME = "kaspaDappBridge"
    private const val LOG_TAG = "KaspaDappBridge"
    private const val PREFS = "dapp_wallet_permissions"
    private const val MAX_MESSAGE_LENGTH = 4096
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cryptoExecutor = Executors.newSingleThreadExecutor()
    private val installedWebViews = Collections.newSetFromMap(WeakHashMap<WebView, Boolean>())
    private val listenerRegisteredWebViews = Collections.newSetFromMap(WeakHashMap<WebView, Boolean>())
    private val webViewSyncSecrets = WeakHashMap<WebView, String>()

    internal data class ResolvedKcc20TransferSpec(
        val covenantId: String?,
        val ticker: String,
        val decimals: Int,
        val errorMessage: String? = null
    )

    /**
     * Resolves canonical KCC-20 token identity (`covenantId`, display `ticker`, and `decimals`)
     * for any KCC-20 token from explicit dApp parameters, active wallet tokens, and the scanner registry.
     */
    internal fun resolveKcc20TransferSpec(
        paramsObj: JSONObject,
        options: JSONObject?,
        walletTokens: List<com.example.network.kaspa.Kcc20WalletToken>,
        knownTokens: Map<String, com.example.network.kaspa.Kcc20NoteScanner.TokenMetadata> = com.example.network.kaspa.Kcc20NoteScanner.KNOWN_TOKENS
    ): ResolvedKcc20TransferSpec {
        fun firstStr(vararg keys: String): String {
            for (k in keys) {
                val fromParams = paramsObj.optString(k, "").trim()
                if (fromParams.isNotBlank() && fromParams != "null") return fromParams
                val fromOpts = options?.optString(k, "")?.trim().orEmpty()
                if (fromOpts.isNotBlank() && fromOpts != "null") return fromOpts
            }
            return ""
        }

        val rawCov = firstStr("contractId", "contract_id", "covenantId", "covenant_id", "tokenId", "token_id", "contract")
            .lowercase().removePrefix("0x")
        val explicitTick = firstStr("tick", "ticker", "symbol").uppercase()

        if (rawCov.isNotBlank() && !rawCov.matches(Regex("[0-9a-f]{64}"))) {
            return ResolvedKcc20TransferSpec(
                covenantId = null,
                ticker = explicitTick.ifBlank { "KCC-20" },
                decimals = 0,
                errorMessage = "KCC-20 transfer requires a 32-byte hex covenantId"
            )
        }

        val cleanCovId: String? = if (rawCov.isNotBlank()) {
            rawCov
        } else if (explicitTick.isNotBlank() && explicitTick != "KAS") {
            val walletMatches = walletTokens
                .filter { it.ticker.equals(explicitTick, ignoreCase = true) && it.contractId.matches(Regex("(?i)[0-9a-f]{64}")) }
                .map { it.contractId.lowercase() }
                .distinct()
            if (walletMatches.size > 1) {
                return ResolvedKcc20TransferSpec(
                    covenantId = null,
                    ticker = explicitTick,
                    decimals = 0,
                    errorMessage = "Multiple KCC-20 contracts use ticker $explicitTick; specify covenantId explicitly."
                )
            } else if (walletMatches.size == 1) {
                walletMatches.first()
            } else {
                val knownMatches = knownTokens.values
                    .filter { it.ticker.equals(explicitTick, ignoreCase = true) }
                    .map { it.covenantId.lowercase() }
                    .distinct()
                if (knownMatches.size > 1) {
                    return ResolvedKcc20TransferSpec(
                        covenantId = null,
                        ticker = explicitTick,
                        decimals = 0,
                        errorMessage = "Multiple KCC-20 contracts use ticker $explicitTick; specify covenantId explicitly."
                    )
                } else {
                    knownMatches.firstOrNull()
                }
            }
        } else null

        val walletMatch = cleanCovId?.let { id -> walletTokens.firstOrNull { it.contractId.equals(id, ignoreCase = true) } }
        val knownMatch = cleanCovId?.let { id -> knownTokens[id] }

        val resolvedTick = when {
            knownMatch != null && knownMatch.ticker.isNotBlank() -> knownMatch.ticker
            walletMatch != null && walletMatch.ticker.isNotBlank() -> walletMatch.ticker
            cleanCovId != null -> "Unknown token ${cleanCovId.take(8)}"
            else -> explicitTick.ifBlank { "Unknown token" }
        }

        val resolvedDecimals = when {
            knownMatch != null -> knownMatch.decimals
            walletMatch != null -> walletMatch.decimals
            else -> 0
        }.coerceIn(0, 18)

        return ResolvedKcc20TransferSpec(
            covenantId = cleanCovId,
            ticker = resolvedTick,
            decimals = resolvedDecimals,
            errorMessage = if (cleanCovId == null) "KCC-20 transfer requires a 32-byte hex covenantId" else null
        )
    }

    private fun isInstalled(webView: WebView): Boolean =
        synchronized(installedWebViews) { installedWebViews.contains(webView) }

    private fun markInstalled(webView: WebView) {
        synchronized(installedWebViews) { installedWebViews.add(webView) }
    }

    private fun hasListener(webView: WebView): Boolean =
        synchronized(listenerRegisteredWebViews) { listenerRegisteredWebViews.contains(webView) }

    private fun markListenerRegistered(webView: WebView) {
        synchronized(listenerRegisteredWebViews) { listenerRegisteredWebViews.add(webView) }
    }

    private fun syncSecretFor(webView: WebView): String =
        synchronized(webViewSyncSecrets) {
            webViewSyncSecrets.getOrPut(webView) { UUID.randomUUID().toString().replace("-", "") }
        }

    /**
     * Emits provider `accountsChanged` and `chainChanged` events to registered dApp WebViews (Guide §6.7)
     * whenever the user switches active accounts or Kaspa networks. Connected origins receive the new
     * active address; unconnected origins receive `[]`.
     */
    fun notifyProviderStateChanged(
        context: Context,
        network: String,
        account: com.example.data.AccountEntity?
    ) {
        val netId = networkId(network)
        val prefix = when (netId) {
            "mainnet" -> "kaspa"
            "testnet-10", "testnet-11" -> "kaspatest"
            else -> ""
        }
        val activeAddress = if (prefix.isNotBlank() && account != null && !CryptoUtils.isLegacyWallet(account)) {
            val cleanPub = account.publicKeyHex.trim().lowercase().removePrefix("0x")
            if (cleanPub.matches(Regex("[0-9a-f]{64}"))) {
                runCatching { CryptoUtils.encodeRealKaspaAddress(CryptoUtils.hexToBytes(cleanPub), prefix) }.getOrNull()
            } else {
                account.kaspaAddress.takeIf { CryptoUtils.isValidKaspaAddress(it, prefix) }
            }
        } else {
            null
        }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val snapshot = synchronized(webViewSyncSecrets) { webViewSyncSecrets.entries.map { it.key to it.value } }
        if (snapshot.isEmpty()) return

        mainHandler.post {
            for ((view, secret) in snapshot) {
                try {
                    val origin = normalizeOrigin(view.url.orEmpty())
                    val isOriginConnected = origin != null && prefs.getBoolean(origin, false)
                    val accountsJson = if (isOriginConnected && !activeAddress.isNullOrBlank()) {
                        JSONArray().put(activeAddress).toString()
                    } else {
                        "[]"
                    }
                    val chainIdLiteral = if (netId != "unsupported") JSONObject.quote(netId) else "null"
                    val js = "window.dispatchEvent(new CustomEvent('kaspa:__sync_$secret', { detail: { accounts: $accountsJson, chainId: $chainIdLiteral } }));"
                    view.evaluateJavascript(js, null)
                } catch (_: Throwable) {}
            }
        }
    }

    private fun scriptToAddress(scriptPublicKey: KaspaTransactionEngine.KaspaScriptPublicKey, prefix: String): String {
        val s = scriptPublicKey.script.replace(" ", "").lowercase()
        return try {
            if (scriptPublicKey.version == 0 && s.matches(Regex("20[0-9a-f]{64}ac"))) {
                val pubBytes = CryptoUtils.hexToBytes(s.substring(2, 66))
                CryptoUtils.encodeRealKaspaAddress(pubBytes, prefix)
            } else if (scriptPublicKey.version == 0 && s.matches(Regex("aa20[0-9a-f]{64}87"))) {
                val hashBytes = CryptoUtils.hexToBytes(s.substring(4, 68))
                CryptoUtils.encodeP2shAddress(hashBytes, prefix)
            } else {
                s.take(22)
            }
        } catch (_: Throwable) {
            s.take(22)
        }
    }

    fun install(context: Context, webView: WebView, viewModel: DecentralViewModel) {
        val supportsWebMessageListener =
            WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
        val supportsDocumentStartScript =
            WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        if (!supportsWebMessageListener || !supportsDocumentStartScript) {
            Log.w(
                LOG_TAG,
                "Provider installation skipped: WEB_MESSAGE_LISTENER=$supportsWebMessageListener, " +
                    "DOCUMENT_START_SCRIPT=$supportsDocumentStartScript. Update Android System WebView or Chrome."
            )
            return
        }

        try {
            if (!hasListener(webView)) {
                try {
                    WebViewCompat.addWebMessageListener(
                        webView,
                        BRIDGE_NAME,
                        setOf("*")
                    ) { view, message, sourceOrigin, isMainFrame, replyProxy ->
                val origin = normalizeOrigin(sourceOrigin.toString())
                val currentOrigin = normalizeOrigin(view.url.orEmpty())
                if (!isMainFrame || origin == null || origin != currentOrigin) return@addWebMessageListener
                val request = try {
                    JSONObject(message.data ?: return@addWebMessageListener)
                } catch (_: Exception) {
                    return@addWebMessageListener
                }
                val requestId = request.optString("id")
                val method = request.optString("method")
                val params = request.opt("params")
                val account = viewModel.activeAccount.value
                val currentSelectedNet = viewModel.selectedNetwork.value
                val network = currentSelectedNet
                val selectedNetworkId = networkId(network)
                val prefix = when (selectedNetworkId) {
                    "mainnet" -> "kaspa"
                    "testnet-10", "testnet-11" -> "kaspatest"
                    else -> ""
                }
                val isConnected = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getBoolean(origin, false)

                fun respond(
                    result: Any? = null,
                    errorCode: Int? = null,
                    errorMessage: String? = null,
                    errorData: JSONObject? = null
                ) {
                    val response = JSONObject().put("id", requestId)
                    if (errorCode != null) {
                        val errorObject = JSONObject()
                            .put("code", errorCode)
                            .put("message", errorMessage ?: "Request rejected")
                        if (errorData != null) errorObject.put("data", errorData)
                        response.put("error", errorObject)
                    } else {
                        response.put("result", result ?: JSONObject.NULL)
                    }
                    try {
                        replyProxy.postMessage(response.toString())
                    } catch (_: Throwable) {}
                }

                var keyResolutionError: String? = null

                fun <T> withVerifiedPassphraseBytes(
                    active: com.example.data.AccountEntity,
                    block: (ByteArray) -> T
                ): T {
                    val accountId = active.did.takeIf { it.isNotBlank() } ?: active.handle
                    return CryptoUtils.withDecryptedSeedBytesForSigning(active) { mBytes ->
                        require(mBytes.isNotEmpty()) { "Wallet recovery phrase is unavailable" }
                        val checkAndRun: (ByteArray) -> T = { pBytes ->
                            val derivedIdentity = CryptoUtils.deriveKaspaPublicIdentity(
                                mnemonicBytes = mBytes,
                                passphraseBytes = pBytes,
                                prefix = prefix
                            )
                            try {
                                val expectedPub = active.publicKeyHex.trim().removePrefix("0x").removePrefix("0X").lowercase()
                                val mismatch = expectedPub.matches(Regex("[0-9a-f]{64}")) &&
                                    !derivedIdentity.publicKeyHex.equals(expectedPub, ignoreCase = true)
                                if (mismatch) {
                                    keyResolutionError = "This wallet uses a BIP-39 passphrase that is not unlocked on this device. Enter it in Wallet -> Manage -> BIP-39 Passphrase."
                                    throw IllegalStateException(keyResolutionError)
                                }
                            } finally {
                                java.util.Arrays.fill(derivedIdentity.publicKeyBytes, 0.toByte())
                            }
                            block(pBytes)
                        }
                        if (accountId.isBlank()) {
                            checkAndRun(ByteArray(0))
                        } else {
                            try {
                                EvmPassphraseVault.withDecryptedPassphraseBytes(context, accountId, checkAndRun)
                            } catch (e: IllegalStateException) {
                                if (keyResolutionError != null && e.message == keyResolutionError) throw e
                                keyResolutionError = "Saved BIP-39 passphrase is unavailable. Open Wallet -> Manage and re-enter it."
                                throw IllegalStateException(keyResolutionError, e)
                            }
                        }
                    }
                }

                fun currentPublicIdentity(): CryptoUtils.KaspaPublicIdentity? {
                    keyResolutionError = null
                    if (prefix.isBlank()) return null
                    val active = account ?: return null
                    return try {
                        val accountId = active.did.takeIf { it.isNotBlank() } ?: active.handle
                        CryptoUtils.withDecryptedSeedBytesForSigning(active) { mBytes ->
                            require(mBytes.isNotEmpty()) { "Wallet recovery phrase is unavailable" }
                            val deriveAndVerify: (ByteArray) -> CryptoUtils.KaspaPublicIdentity = { pBytes ->
                                val derived = CryptoUtils.deriveKaspaPublicIdentity(
                                    mnemonicBytes = mBytes,
                                    passphraseBytes = pBytes,
                                    prefix = prefix
                                )
                                val expectedPub = active.publicKeyHex.trim().removePrefix("0x").removePrefix("0X").lowercase()
                                if (expectedPub.matches(Regex("[0-9a-f]{64}")) &&
                                    !derived.publicKeyHex.equals(expectedPub, ignoreCase = true)
                                ) {
                                    java.util.Arrays.fill(derived.publicKeyBytes, 0.toByte())
                                    keyResolutionError = "This wallet uses a BIP-39 passphrase that is not unlocked on this device. Enter it in Wallet -> Manage -> BIP-39 Passphrase."
                                    throw IllegalStateException(keyResolutionError)
                                }
                                derived
                            }
                            if (accountId.isBlank()) {
                                deriveAndVerify(ByteArray(0))
                            } else {
                                try {
                                    EvmPassphraseVault.withDecryptedPassphraseBytes(context, accountId, deriveAndVerify)
                                } catch (e: IllegalStateException) {
                                    if (keyResolutionError == null) {
                                        keyResolutionError = "Saved BIP-39 passphrase is unavailable. Open Wallet -> Manage and re-enter it."
                                    }
                                    throw e
                                }
                            }
                        }
                    } catch (error: Throwable) {
                        Log.e(LOG_TAG, "Active wallet seed could not be decrypted; refusing dApp identity derivation", error)
                        if (keyResolutionError == null) keyResolutionError = error.message
                        null
                    }
                }

                fun fetchLiveBalanceSompi(address: String, targetNetwork: String): Result<Long> = runCatching {
                    val json = kotlinx.coroutines.runBlocking {
                        viewModel.walletService.fetchDappBalance(address, targetNetwork)
                    }
                    DappBalanceEvaluator.parseSompiFromBalanceJson(json)
                        ?: throw IllegalStateException("Invalid balance payload returned by $targetNetwork RPC")
                }

                fun ensureUnlocked(onRejectMsg: String = "Wallet is locked. User cancelled unlock", onSuccess: () -> Unit) {
                    if (viewModel.isWalletLocked.value && viewModel.hasWalletPassword.value) {
                        mainHandler.post {
                            viewModel.dappPromptState.value = com.example.viewmodel.DecentralViewModel.DappPromptState.UnlockWallet(
                                origin = origin,
                                reason = "Unlock wallet to authorize request from $origin",
                                onAuthenticatePassword = { pwd, callback ->
                                    viewModel.unlockWalletWithPassword(pwd) { success ->
                                        callback(success)
                                    }
                                },
                                onAuthenticateBiometric = if (viewModel.biometricsEnabled.value) {
                                    { callback ->
                                        com.example.utils.BiometricAuthHelper.authenticateWithBiometricOrDeviceLock(
                                            context = context,
                                            title = "Unlock Kaspa Wallet",
                                            subtitle = "Authenticate to connect to $origin",
                                            onSuccess = {
                                                viewModel.unlockWalletWithBiometric()
                                                callback(true)
                                            },
                                            onError = { callback(false) }
                                        )
                                    }
                                } else null,
                                onUnlocked = {
                                    viewModel.dappPromptState.value = null
                                    onSuccess()
                                },
                                onReject = {
                                    viewModel.dappPromptState.value = null
                                    respond(errorCode = 4001, errorMessage = onRejectMsg)
                                }
                            )
                        }
                    } else {
                        onSuccess()
                    }
                }

                fun ensureConnectedAndUnlocked(identity: CryptoUtils.KaspaPublicIdentity?, onRejectMsg: String = "User rejected connection", onSuccess: () -> Unit) {
                    if (identity == null) {
                        val err = keyResolutionError
                        if (account != null && !err.isNullOrBlank()) {
                            respond(errorCode = 4100, errorMessage = err)
                            return
                        }
                        mainHandler.post {
                            viewModel.dappPromptState.value = com.example.viewmodel.DecentralViewModel.DappPromptState.NoWallet(
                                origin = origin,
                                onOpenWallet = {
                                    viewModel.setTab(com.example.viewmodel.AppTab.KASPA_WALLET)
                                    respond(errorCode = 4001, errorMessage = "User has not created a Kaspa wallet yet")
                                    viewModel.dappPromptState.value = null
                                },
                                onReject = {
                                    respond(errorCode = 4001, errorMessage = "User rejected wallet connection")
                                    viewModel.dappPromptState.value = null
                                }
                            )
                        }
                        return
                    }

                    if (account != null && CryptoUtils.isLegacyWallet(account)) {
                        respond(
                            errorCode = 4100,
                            errorMessage = "Legacy insecure wallet detected. All dApp interactions are blocked. You must migrate your balance to a new secure wallet."
                        )
                        return
                    }

                    val isCurrentlyConnected = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                        .getBoolean(origin, false)

                    if (!isCurrentlyConnected) {
                        cryptoExecutor.execute {
                            val sompiRes = fetchLiveBalanceSompi(identity.kaspaAddress, network)
                            val balState = DappBalanceEvaluator.evaluateConnectBalance(sompiRes, network)
                            viewModel.refreshKcc20Tokens()
                            val activeKcc20 = viewModel.kcc20Tokens.value.filter {
                                (it.balanceRaw.toBigDecimalOrNull() ?: java.math.BigDecimal.ZERO) > java.math.BigDecimal.ZERO
                            }
                            mainHandler.post {
                                viewModel.dappPromptState.value = com.example.viewmodel.DecentralViewModel.DappPromptState.Connect(
                                    origin = origin,
                                    network = network,
                                    accountAddress = identity.kaspaAddress,
                                    accountHandle = account?.handle.orEmpty(),
                                    balanceKas = balState.balanceDisplay,
                                    insufficientFundsMessage = balState.insufficientFundsMessage,
                                    balanceUnavailable = balState.balanceUnavailable,
                                    kcc20Tokens = activeKcc20,
                                    onApprove = {
                                        viewModel.dappPromptState.value = null
                                        ensureUnlocked(onSuccess = {
                                            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                                                .edit().putBoolean(origin, true).apply()
                                            onSuccess()
                                        })
                                    },
                                    onReject = {
                                        respond(errorCode = 4001, errorMessage = onRejectMsg)
                                        viewModel.dappPromptState.value = null
                                    }
                                )
                            }
                        }
                    } else {
                        ensureUnlocked(onSuccess = onSuccess)
                    }
                }

                when (method) {
                    "requestAccounts" -> {
                        val identity = currentPublicIdentity()
                        ensureConnectedAndUnlocked(identity) {
                            respond(JSONArray().put(identity!!.kaspaAddress))
                        }
                    }

                    "requestNetworkAccounts", "getNetworkAccounts" -> {
                        if (method == "getNetworkAccounts" && !isConnected) {
                            respond(JSONObject())
                            return@addWebMessageListener
                        }
                        if (method == "requestNetworkAccounts" && account != null && CryptoUtils.isLegacyWallet(account)) {
                            respond(errorCode = 4100, errorMessage = "Legacy insecure wallet detected. All dApp interactions are blocked. You must migrate your balance to a new secure wallet.")
                            return@addWebMessageListener
                        }
                        val identity = currentPublicIdentity()
                        if (identity == null) {
                            val err = keyResolutionError
                            if (method == "getNetworkAccounts") {
                                respond(JSONObject())
                            } else if (account != null && !err.isNullOrBlank()) {
                                respond(errorCode = 4100, errorMessage = err)
                            } else {
                                mainHandler.post {
                                    viewModel.dappPromptState.value = com.example.viewmodel.DecentralViewModel.DappPromptState.NoWallet(
                                        origin = origin,
                                        onOpenWallet = {
                                            viewModel.setTab(com.example.viewmodel.AppTab.KASPA_WALLET)
                                            respond(errorCode = 4001, errorMessage = "User has not created a Kaspa wallet yet")
                                            viewModel.dappPromptState.value = null
                                        },
                                        onReject = {
                                            respond(errorCode = 4001, errorMessage = "User rejected wallet connection")
                                            viewModel.dappPromptState.value = null
                                        }
                                    )
                                }
                            }
                        } else {
                            val active = account
                            val seedPhrase = active?.seedPhrase.orEmpty()
                            val accountId = active?.did?.takeIf { it.isNotBlank() } ?: active?.handle.orEmpty()
                            val evmAddress = if (seedPhrase.isNotBlank()) {
                                runCatching {
                                    if (accountId.isBlank()) {
                                        EvmWalletEngine.addressBytes(seedPhrase, ByteArray(0))
                                    } else {
                                        EvmPassphraseVault.withDecryptedPassphraseBytes(context, accountId) { pBytes ->
                                            EvmWalletEngine.addressBytes(seedPhrase, pBytes)
                                        }
                                    }
                                }.getOrDefault("0x0000000000000000000000000000000000000000")
                            } else {
                                "0x0000000000000000000000000000000000000000"
                            }
                            val accountsObj = JSONObject()
                                .put(networkId(network), identity.kaspaAddress)
                                .put("kasplex", evmAddress)
                                .put("igra", evmAddress)
                                .put("selected_network", network)
                            if (method == "requestNetworkAccounts" && !isConnected) {
                                cryptoExecutor.execute {
                                    val sompiRes = fetchLiveBalanceSompi(identity.kaspaAddress, network)
                                    val balState = DappBalanceEvaluator.evaluateConnectBalance(sompiRes, network)
                                    mainHandler.post {
                                        viewModel.dappPromptState.value = com.example.viewmodel.DecentralViewModel.DappPromptState.Connect(
                                            origin = origin,
                                            network = "$network (L1 & L2)",
                                            accountAddress = identity.kaspaAddress,
                                            accountHandle = account?.handle.orEmpty(),
                                            balanceKas = balState.balanceDisplay,
                                            insufficientFundsMessage = balState.insufficientFundsMessage,
                                            balanceUnavailable = balState.balanceUnavailable,
                                            onApprove = {
                                                viewModel.dappPromptState.value = null
                                                ensureUnlocked {
                                                    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                                                        .edit().putBoolean(origin, true).apply()
                                                    respond(accountsObj)
                                                }
                                            },
                                            onReject = {
                                                respond(errorCode = 4001, errorMessage = "User rejected network connection")
                                                viewModel.dappPromptState.value = null
                                            }
                                        )
                                    }
                                }
                            } else if (method == "requestNetworkAccounts") {
                                ensureUnlocked {
                                    respond(accountsObj)
                                }
                            } else {
                                respond(accountsObj)
                            }
                        }
                    }

                    "getAccounts" -> {
                        val identity = if (isConnected) currentPublicIdentity() else null
                        respond(if (identity == null) JSONArray() else JSONArray().put(identity.kaspaAddress))
                    }

                    "getNetwork" -> {
                        val id = networkId(network)
                        if (id == "unsupported") {
                            respond(errorCode = -32000, errorMessage = "Native Kaspa provider is unavailable on the selected network: $network")
                        } else {
                            respond(id)
                        }
                    }

                    "getBalance" -> {
                        if (!isConnected) {
                            respond(errorCode = 4100, errorMessage = "Connect this site first")
                        } else {
                            val identity = currentPublicIdentity()
                            if (identity == null) {
                                respond(errorCode = 4100, errorMessage = "No usable active Kaspa wallet")
                            } else {
                                cryptoExecutor.execute {
                                    val balance = try {
                                        kotlinx.coroutines.runBlocking {
                                            viewModel.walletService.fetchDappBalance(identity.kaspaAddress, network)
                                        }
                                    } catch (error: Throwable) {
                                        null
                                    }
                                    mainHandler.post {
                                        if (balance == null) respond(errorCode = -32000, errorMessage = "Unable to fetch live Kaspa balance")
                                        else respond(balance)
                                    }
                                }
                            }
                        }
                    }

                    "getUtxoEntries" -> {
                        if (!isConnected) {
                            respond(errorCode = 4100, errorMessage = "Connect this site first")
                        } else {
                            val identity = currentPublicIdentity()
                            if (identity == null) {
                                respond(errorCode = 4100, errorMessage = "No usable active Kaspa wallet")
                            } else {
                                cryptoExecutor.execute {
                                    val utxos = try {
                                        kotlinx.coroutines.runBlocking {
                                            viewModel.walletService.fetchDappUtxos(identity.kaspaAddress, network)
                                        }
                                    } catch (error: Throwable) {
                                        null
                                    }
                                    mainHandler.post {
                                        if (utxos == null) respond(errorCode = -32000, errorMessage = "Unable to fetch live Kaspa UTXOs")
                                        else respond(utxos)
                                    }
                                }
                            }
                        }
                    }

                    "getPublicKey" -> {
                        if (account != null && CryptoUtils.isLegacyWallet(account)) {
                            respond(errorCode = 4100, errorMessage = "Legacy insecure wallet detected. All dApp interactions are blocked. You must migrate your balance to a new secure wallet.")
                            return@addWebMessageListener
                        }
                        val identity = currentPublicIdentity()
                        if (identity == null) {
                            val err = keyResolutionError
                            if (account != null && !err.isNullOrBlank()) {
                                respond(errorCode = 4100, errorMessage = err)
                            } else {
                                mainHandler.post {
                                    viewModel.dappPromptState.value = com.example.viewmodel.DecentralViewModel.DappPromptState.NoWallet(
                                        origin = origin,
                                        onOpenWallet = {
                                            viewModel.setTab(com.example.viewmodel.AppTab.KASPA_WALLET)
                                            respond(errorCode = 4100, errorMessage = "No usable active Kaspa wallet")
                                            viewModel.dappPromptState.value = null
                                        },
                                        onReject = {
                                            respond(errorCode = 4001, errorMessage = "User rejected wallet connection")
                                            viewModel.dappPromptState.value = null
                                        }
                                    )
                                }
                            }
                        } else if (isConnected) {
                            respond(identity.publicKeyHex)
                        } else {
                            cryptoExecutor.execute {
                                val sompiRes = fetchLiveBalanceSompi(identity.kaspaAddress, network)
                                val balState = DappBalanceEvaluator.evaluateConnectBalance(sompiRes, network)
                                mainHandler.post {
                                    viewModel.dappPromptState.value = com.example.viewmodel.DecentralViewModel.DappPromptState.Connect(
                                        origin = origin,
                                        network = network,
                                        accountAddress = identity.kaspaAddress,
                                        accountHandle = account?.handle.orEmpty(),
                                        balanceKas = balState.balanceDisplay,
                                        insufficientFundsMessage = balState.insufficientFundsMessage,
                                        balanceUnavailable = balState.balanceUnavailable,
                                        onApprove = {
                                            viewModel.dappPromptState.value = null
                                            ensureUnlocked {
                                                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                                                    .edit().putBoolean(origin, true).apply()
                                                respond(identity.publicKeyHex)
                                            }
                                        },
                                        onReject = {
                                            respond(errorCode = 4001, errorMessage = "User rejected wallet connection")
                                            viewModel.dappPromptState.value = null
                                        }
                                    )
                                }
                            }
                        }
                    }

                    "signMessage" -> {
                        if (!isConnected) {
                            respond(errorCode = 4100, errorMessage = "Connect this site first")
                            return@addWebMessageListener
                        }
                        val text = when (params) {
                            is String -> params
                            is JSONArray -> params.optString(0)
                            is JSONObject -> params.optString("message", params.optString("msg"))
                            else -> ""
                        }
                        if (text.isBlank() || text.length > MAX_MESSAGE_LENGTH) {
                            respond(errorCode = -32602, errorMessage = "Message must contain 1-$MAX_MESSAGE_LENGTH characters")
                            return@addWebMessageListener
                        }
                        val active = account
                        val identity = currentPublicIdentity()
                        if (identity == null || active == null) {
                            if (active != null && CryptoUtils.isLegacyWallet(active)) {
                                respond(errorCode = 4100, errorMessage = "Legacy insecure wallet detected. All signing actions are blocked. You must migrate your balance to a new secure wallet.")
                            } else {
                                respond(errorCode = 4100, errorMessage = keyResolutionError ?: "No usable active Kaspa wallet")
                            }
                            return@addWebMessageListener
                        }
                        mainHandler.post {
                            viewModel.dappPromptState.value = com.example.viewmodel.DecentralViewModel.DappPromptState.SignMessage(
                                origin = origin,
                                network = network,
                                accountAddress = identity.kaspaAddress,
                                message = text,
                                onApprove = {
                                    viewModel.dappPromptState.value = null
                                    viewModel.viewModelScope.launch {
                                        val msgBytes = text.toByteArray(Charsets.UTF_8)
                                        try {
                                            val normNet = SigningAuthorizationManager.canonicalKaspaNetworkId(network)
                                            val reviewHash = SigningAuthorizationManager.computeKaspaMsgReview(
                                                messageBytes = msgBytes,
                                                walletPubKey32 = identity.publicKeyBytes,
                                                networkId = normNet
                                            )
                                            val ticket = viewModel.authorizeSigningOperation(
                                                uiContext = context,
                                                title = "Sign Kaspa Message",
                                                subtitle = "Origin: $origin",
                                                opType = SigningAuthorizationManager.OP_KASPA_PERSONAL_MSG,
                                                walletIdentity = identity.publicKeyHex,
                                                networkId = normNet,
                                                reviewHash = reviewHash,
                                                origin = origin
                                            )
                                            cryptoExecutor.execute {
                                                val signature = try {
                                                    withVerifiedPassphraseBytes(active) { pBytes ->
                                                        CryptoUtils.withEphemeralKaspaSigner(active, prefix, pBytes) { signer ->
                                                            signer.signPersonalMessage(msgBytes, normNet, ticket)
                                                        }
                                                    }
                                                } catch (_: Throwable) {
                                                    null
                                                } finally {
                                                    msgBytes.fill(0)
                                                    ticket.revokeAndWipe()
                                                }
                                                mainHandler.post {
                                                    if (signature == null) respond(errorCode = -32603, errorMessage = "Message signing failed")
                                                    else respond(signature)
                                                }
                                            }
                                        } catch (e: Throwable) {
                                            msgBytes.fill(0)
                                            respond(errorCode = 4001, errorMessage = e.message ?: "User rejected message signature")
                                        }
                                    }
                                },
                                onReject = {
                                    viewModel.dappPromptState.value = null
                                    respond(errorCode = 4001, errorMessage = "User rejected message signature")
                                }
                            )
                        }
                    }

                    "signPskt", "signPksk", "signPsktTransaction", "signKcc20Pskt" -> {
                        if (!isConnected) {
                            respond(errorCode = 4100, errorMessage = "Connect this site first")
                            return@addWebMessageListener
                        }
                        val active = account
                        val identity = currentPublicIdentity()
                        if (identity == null || active == null) {
                            if (active != null && CryptoUtils.isLegacyWallet(active)) {
                                respond(errorCode = 4100, errorMessage = "Legacy insecure wallet detected. All signing actions are blocked. You must migrate your balance to a new secure wallet.")
                            } else {
                                respond(errorCode = 4100, errorMessage = keyResolutionError ?: "No usable active Kaspa wallet")
                            }
                            return@addWebMessageListener
                        }
                        val paramsObject = when (params) {
                            is JSONObject -> params
                            is String -> try { JSONObject(params) } catch (_: Exception) { null }
                            is JSONArray -> params.optJSONObject(0)
                            else -> null
                        }
                        if (!identity.kaspaAddress.startsWith("$prefix:", ignoreCase = true)) {
                            respond(errorCode = 4100, errorMessage = "Wallet network prefix mismatch for $network")
                            return@addWebMessageListener
                        }
                        val requestedSender = paramsObject?.optString("sender", "").orEmpty()
                        if (requestedSender.isNotBlank() &&
                            !requestedSender.equals(identity.kaspaAddress, ignoreCase = true)
                        ) {
                            respond(errorCode = 4100, errorMessage = "Requested sender does not match the active wallet")
                            return@addWebMessageListener
                        }
                        val txJson = extractTxJsonString(paramsObject)
                        val options = paramsObject?.optJSONObject("options")
                            ?: paramsObject?.optJSONObject("params")
                        val rawSignInputs = options?.optJSONArray("signInputs")
                            ?: paramsObject?.optJSONArray("signInputs")
                            ?: paramsObject?.optJSONArray("inputs")
                        if (txJson.isBlank() || rawSignInputs == null || rawSignInputs.length() == 0) {
                            respond(errorCode = -32602, errorMessage = "signPskt requires txJsonString and a non-empty options.signInputs array")
                            return@addWebMessageListener
                        }
                        cryptoExecutor.execute {
                            val (signInputs, topLevelRedeemScript) = resolveSignInputsAndRedeemScripts(
                                txJson = txJson,
                                rawSignInputs = rawSignInputs,
                                paramsObject = paramsObject,
                                options = options,
                                walletAddress = identity.kaspaAddress,
                                walletPublicKeyHex = identity.publicKeyHex,
                                network = network
                            )

                            val allowNonSighashAll = options?.optBoolean("allowNonSighashAll", options.optBoolean("allow_non_sighashall", false))
                                ?: (paramsObject?.optBoolean("allowNonSighashAll", paramsObject.optBoolean("allow_non_sighashall", false)) ?: false)

                            val prepared = try {
                                DappPsktTransaction.prepareForSigning(
                                    txJson,
                                    signInputs,
                                    identity.publicKeyHex,
                                    redeemScript = topLevelRedeemScript,
                                    allowNonSighashAll = allowNonSighashAll
                                )
                            } catch (error: Throwable) {
                                mainHandler.post {
                                    respond(errorCode = -32602, errorMessage = error.message ?: "Transaction review failed")
                                }
                                return@execute
                            }
                            val walletScript = "20" + identity.publicKeyHex.lowercase() + "ac"
                            val resolvedDest = prepared.transaction.outputs.mapIndexed { index, out ->
                                val script = out.scriptPublicKey.script.replace(" ", "").lowercase()
                                val isChange = script == walletScript
                                val amount = KaspaTransactionEngine.formatKas(
                                    KaspaTransactionEngine.sompiToKas(out.amount)
                                )
                                val address = runCatching { scriptToAddress(out.scriptPublicKey, prefix) }.getOrNull()
                                buildString {
                                    append("Output ${index + 1} — ${if (isChange) "Wallet change" else "External / contract output"} — $amount KAS")
                                    if (!address.isNullOrBlank()) append("\nrecipient=$address")
                                    else append("\nrecipient=unresolved locking script")
                                    append("\nscriptVersion=${out.scriptPublicKey.version}")
                                    append("\nscript=$script")
                                    out.covenant?.let { cov ->
                                        append("\ncovenantId=${cov.covenantId}")
                                        append("\nauthorizingInput=${cov.authorizingInput}")
                                    } ?: run {
                                        if (prepared.transaction.version >= 1) append("\ncovenant=unbound")
                                    }
                                }
                            }.joinToString("\n\n").ifBlank { "No transaction outputs found" }

                            val sompiRes = fetchLiveBalanceSompi(identity.kaspaAddress, network)
                            val walletSignedInputSompi = prepared.signInputs.sumOf { req ->
                                prepared.utxoEntries.getOrNull(req.index)?.let { entry ->
                                    val s = entry.scriptPublicKey.script.replace(" ", "").lowercase()
                                    if (s == walletScript) entry.amount else 0L
                                } ?: 0L
                            }
                            val txBal = DappBalanceEvaluator.evaluateTransactionBalance(sompiRes, walletSignedInputSompi, network)
                            val unitLabel = DappBalanceEvaluator.currencySymbolForNetwork(network)

                            mainHandler.post {
                                viewModel.dappPromptState.value = com.example.viewmodel.DecentralViewModel.DappPromptState.SignTransaction(
                                    origin = origin,
                                    network = network,
                                    accountAddress = identity.kaspaAddress,
                                    title = "Sign Kaspa Transaction",
                                    action = "PSKT Transaction Signing",
                                    tick = unitLabel,
                                    amount = com.example.network.kaspa.KaspaTransactionEngine.formatKas(com.example.network.kaspa.KaspaTransactionEngine.sompiToKas(prepared.outputSumSompi)),
                                    amountLabel = "Total outputs (includes wallet change)",
                                    destination = resolvedDest,
                                    inputsCount = prepared.signInputs.size,
                                    feeKas = "${prepared.feeKas} $unitLabel",
                                    totalAmountKas = com.example.network.kaspa.KaspaTransactionEngine.formatKas(com.example.network.kaspa.KaspaTransactionEngine.sompiToKas(prepared.outputSumSompi)),
                                    walletBalanceKas = txBal.walletBalanceDisplay,
                                    insufficientFundsMessage = txBal.insufficientFundsMessage,
                                    balanceUnavailable = txBal.balanceUnavailable,
                                    isBroadcast = false,
                                    onApprove = {
                                        viewModel.dappPromptState.value = null
                                        viewModel.viewModelScope.launch {
                                            try {
                                                val normNet = SigningAuthorizationManager.canonicalKaspaNetworkId(prefix)
                                                val resolvedRedeemScripts = prepared.signInputs.mapNotNull { req ->
                                                    (req.redeemScript.takeIf { it.isNotBlank() } ?: prepared.redeemScript.takeIf { it.isNotBlank() })
                                                        ?.let { req.index to it }
                                                }.toMap()
                                                val summary = prepared.reviewSummary ?: SigningAuthorizationManager.computeKaspaTxReview(
                                                    tx = prepared.transaction,
                                                    utxoEntries = prepared.utxoEntries,
                                                    signInputIndices = prepared.signInputs.map { it.index }.toSet(),
                                                    walletPubKey32 = identity.publicKeyBytes,
                                                    networkId = normNet,
                                                    redeemScripts = resolvedRedeemScripts,
                                                    sigHashTypes = prepared.signInputs.associate { it.index to it.sighashType }
                                                )
                                                val ticket = viewModel.authorizeSigningOperation(
                                                    uiContext = context,
                                                    title = "Sign Kaspa Transaction",
                                                    subtitle = "Origin: $origin · Fee: ${prepared.feeKas} $unitLabel",
                                                    opType = SigningAuthorizationManager.OP_KASPA_TX,
                                                    walletIdentity = identity.publicKeyHex,
                                                    networkId = normNet,
                                                    reviewHash = summary.reviewHash,
                                                    origin = origin
                                                )
                                                cryptoExecutor.execute {
                                                    val signingOutcome = try {
                                                        withVerifiedPassphraseBytes(active) { pBytes ->
                                                            val signed = CryptoUtils.withEphemeralKaspaSigner(active, prefix, pBytes) { signer ->
                                                                DappPsktTransaction.signForDapp(prepared, signer, ticket, networkId = normNet)
                                                            }
                                                            Result.success(signed)
                                                        }
                                                    } catch (error: Throwable) {
                                                        Result.failure(error)
                                                    } finally {
                                                        ticket.revokeAndWipe()
                                                    }
                                                    mainHandler.post {
                                                        signingOutcome.fold(
                                                            onSuccess = { signedResult ->
                                                                viewModel.onSwapTransactionSigned(prepared.originalJson.toString())
                                                                viewModel.triggerPostSwapRefresh()
                                                                respond(signedResult)
                                                            },
                                                            onFailure = { error ->
                                                                val diagnostic = JSONObject()
                                                                    .put("type", "kaspa_pskt_signing_failure")
                                                                    .put("network", network)
                                                                    .put("txJsonString", txJson)
                                                                    .put("signInputs", signInputs)
                                                                    .put("redeemScript", options?.optString("redeemScript", "").orEmpty())
                                                                    .put("error", error.message ?: error.javaClass.simpleName)
                                                                    .put("broadcastAttempted", false)
                                                                respond(
                                                                    errorCode = -32603,
                                                                    errorMessage = error.message ?: "Transaction signing failed",
                                                                    errorData = diagnostic
                                                                )
                                                            }
                                                        )
                                                    }
                                                }
                                            } catch (e: Throwable) {
                                                respond(errorCode = 4001, errorMessage = e.message ?: "User rejected transaction signature")
                                            }
                                        }
                                    },
                                    onReject = {
                                        viewModel.dappPromptState.value = null
                                        respond(errorCode = 4001, errorMessage = "User rejected transaction signature")
                                    }
                                )
                            }
                        }
                    }

                    "signKrc20Transaction", "signKcc20Transaction", "signKcc20", "signKrc20", "sendKRC20", "sendKCC20", "transferKRC721", "transferKNS", "mintCovenantWyrm", "actCovenantWyrm" -> {
                        if (!isConnected) {
                            respond(errorCode = 4100, errorMessage = "Connect this site first")
                            return@addWebMessageListener
                        }
                        val active = account
                        val identity = currentPublicIdentity()
                        if (identity == null || active == null) {
                            if (active != null && CryptoUtils.isLegacyWallet(active)) {
                                respond(errorCode = 4100, errorMessage = "Legacy insecure wallet detected. All signing actions are blocked. You must migrate your balance to a new secure wallet.")
                            } else {
                                respond(errorCode = 4100, errorMessage = keyResolutionError ?: "No usable active Kaspa wallet")
                            }
                            return@addWebMessageListener
                        }
                        val isKccMethod = method.contains("kcc", ignoreCase = true)
                        if (isKccMethod && selectedNetworkId != "mainnet" && selectedNetworkId != "testnet-10") {
                            respond(
                                errorCode = 4100,
                                errorMessage = "KCC-20 is only supported on Kaspa Mainnet and Kaspa Testnet 10 (selected: $network)"
                            )
                            return@addWebMessageListener
                        }
                        val paramsObj = when (params) {
                            is JSONObject -> params
                            is JSONArray -> params.optJSONObject(0) ?: JSONObject()
                            is String -> try { JSONObject(params) } catch (_: Exception) { JSONObject() }
                            else -> JSONObject()
                        }
                        val rawTick = paramsObj.optString("tick", paramsObj.optString("ticker", paramsObj.optString("symbol", "")))
                        val op = paramsObj.optString("op", paramsObj.optString("type", "transfer")).lowercase()
                        val amtStr = paramsObj.optString("amt", paramsObj.optString("amount", "0"))
                        val toAddr = paramsObj.optString("to", paramsObj.optString("destination", ""))
                        val rawTxJson = extractTxJsonString(paramsObj)
                        val protocolLabel = if (isKccMethod) "KCC-20" else "KRC-20"

                        val isStructuredTx = rawTxJson.isNotBlank() && (rawTxJson.contains("inputs") || rawTxJson.contains("previousOutpoint") || rawTxJson.contains("previous_outpoint") || rawTxJson.contains("version"))
                        val options = paramsObj.optJSONObject("options")
                            ?: paramsObj.optJSONObject("params")
                        val kccSpec = if (isKccMethod) {
                            resolveKcc20TransferSpec(
                                paramsObj = paramsObj,
                                options = options,
                                walletTokens = viewModel.kcc20Tokens.value
                            )
                        } else null
                        val tick = if (isKccMethod) {
                            kccSpec?.ticker ?: rawTick.uppercase().ifBlank { "KCC-20" }
                        } else {
                            rawTick.uppercase().ifBlank { "KAS" }
                        }
                        val rawSignInputs = options?.optJSONArray("signInputs")
                            ?: paramsObj.optJSONArray("signInputs")
                            ?: JSONArray().put(JSONObject().put("index", 0).put("sighashType", KaspaTransactionEngine.SIGHASH_ALL))

                        cryptoExecutor.execute {
                            val prePrepared = if (isStructuredTx) {
                                val (resolvedSignInputs, resolvedTopRedeem) = resolveSignInputsAndRedeemScripts(
                                    txJson = rawTxJson,
                                    rawSignInputs = rawSignInputs,
                                    paramsObject = paramsObj,
                                    options = options,
                                    walletAddress = identity.kaspaAddress,
                                    walletPublicKeyHex = identity.publicKeyHex,
                                    network = network
                                )
                                val allowNonSighashAll = options?.optBoolean("allowNonSighashAll", options.optBoolean("allow_non_sighashall", false))
                                    ?: (paramsObj?.optBoolean("allowNonSighashAll", paramsObj.optBoolean("allow_non_sighashall", false)) ?: false)
                                try {
                                    DappPsktTransaction.prepareForSigning(
                                        rawTxJson,
                                        resolvedSignInputs,
                                        identity.publicKeyHex,
                                        redeemScript = resolvedTopRedeem,
                                        allowNonSighashAll = allowNonSighashAll
                                    )
                                } catch (e: Throwable) {
                                    mainHandler.post {
                                        respond(errorCode = -32602, errorMessage = "Malformed transaction payload: ${e.message}")
                                    }
                                    return@execute
                                }
                            } else null

                            // SECURITY: Verify prompt parameters against the ACTUAL transaction payload being signed!
                            val externalOutputs = prePrepared?.transaction?.outputs?.filter { out ->
                                val script = out.scriptPublicKey.script.replace(" ", "").lowercase()
                                val walletScript = ("20" + identity.publicKeyHex.lowercase() + "ac")
                                script != walletScript
                            } ?: emptyList()

                            val externalSompi = externalOutputs.sumOf { it.amount }
                            val actualOutgoingKas = if (prePrepared != null) {
                                if (externalOutputs.isNotEmpty()) {
                                    KaspaTransactionEngine.formatKas(KaspaTransactionEngine.sompiToKas(externalSompi))
                                } else {
                                    KaspaTransactionEngine.formatKas(KaspaTransactionEngine.sompiToKas(prePrepared.outputSumSompi))
                                }
                            } else null

                            val resolvedDestination = if (prePrepared != null) {
                                prePrepared.transaction.outputs.mapIndexed { index, out ->
                                    val script = out.scriptPublicKey.script.replace(" ", "").lowercase()
                                    val walletScript = "20" + identity.publicKeyHex.lowercase() + "ac"
                                    val isChange = script == walletScript
                                    val amount = KaspaTransactionEngine.formatKas(
                                        KaspaTransactionEngine.sompiToKas(out.amount)
                                    )
                                    val address = runCatching { scriptToAddress(out.scriptPublicKey, prefix) }.getOrNull()
                                    buildString {
                                        append("Output ${index + 1} — ${if (isChange) "Wallet change" else "External / contract output"} — $amount KAS")
                                        if (!address.isNullOrBlank()) append("\nrecipient=$address")
                                        else append("\nrecipient=unresolved locking script")
                                        append("\nscriptVersion=${out.scriptPublicKey.version}")
                                        append("\nscript=$script")
                                        out.covenant?.let { cov ->
                                            append("\ncovenantId=${cov.covenantId}")
                                            append("\nauthorizingInput=${cov.authorizingInput}")
                                        } ?: run {
                                            if (prePrepared.transaction.version >= 1) append("\ncovenant=unbound")
                                        }
                                    }
                                }.joinToString("\n\n").ifBlank { "No transaction outputs found" }
                            } else {
                                if (toAddr.isNotBlank()) toAddr else identity.kaspaAddress
                            }

                            val resolvedAmount = if (actualOutgoingKas != null) {
                                if (amtStr.isNotBlank() && amtStr != "0") "$amtStr $tick ($actualOutgoingKas KAS)" else "$actualOutgoingKas KAS"
                            } else {
                                amtStr
                            }

                            val sompiRes = fetchLiveBalanceSompi(identity.kaspaAddress, network)
                            val unitLabel = DappBalanceEvaluator.currencySymbolForNetwork(network)
                            val estFeeSompi = if (prePrepared != null) {
                                prePrepared.feeSompi
                            } else {
                                val feeCond = runCatching {
                                    kotlinx.coroutines.runBlocking {
                                        viewModel.walletService.fetchNetworkFeeEstimate(isTestnet = !network.contains("Mainnet", true))
                                    }
                                }.getOrNull()
                                KaspaTransactionEngine.calculatePlannedFee(
                                    inputsCount = 1,
                                    outputsCount = 2,
                                    payloadByteCount = if (isKccMethod) 48 else 64,
                                    sompiPerMass = feeCond?.normalFeerate ?: KaspaTransactionEngine.DEFAULT_SOMPI_PER_MASS
                                )
                            }
                            val resolvedFeeDisplay = if (prePrepared != null) {
                                "${prePrepared.feeKas} $unitLabel"
                            } else {
                                "${KaspaTransactionEngine.formatKas(KaspaTransactionEngine.sompiToKas(estFeeSompi))} $unitLabel"
                            }
                            val requiredSompi = if (prePrepared != null) {
                                val walletScript = "20" + identity.publicKeyHex.lowercase() + "ac"
                                prePrepared.signInputs.sumOf { req ->
                                    prePrepared.utxoEntries.getOrNull(req.index)?.let { entry ->
                                        val s = entry.scriptPublicKey.script.replace(" ", "").lowercase()
                                        if (s == walletScript) entry.amount else 0L
                                    } ?: 0L
                                }
                            } else if (isKccMethod) {
                                estFeeSompi
                            } else {
                                20_000_000L + estFeeSompi
                            }
                            val txBal = DappBalanceEvaluator.evaluateTransactionBalance(sompiRes, requiredSompi, network)

                            mainHandler.post {
                                viewModel.dappPromptState.value = com.example.viewmodel.DecentralViewModel.DappPromptState.SignTransaction(
                                    origin = origin,
                                    network = network,
                                    accountAddress = identity.kaspaAddress,
                                    title = if (prePrepared != null) "Confirm On-Chain Transaction" else "Confirm $tick Transaction",
                                    action = "${op.uppercase()} $tick ($protocolLabel)",
                                    tick = tick,
                                    amount = resolvedAmount,
                                    destination = resolvedDestination,
                                    inputsCount = prePrepared?.transaction?.inputs?.size ?: 1,
                                    feeKas = resolvedFeeDisplay,
                                    totalAmountKas = actualOutgoingKas ?: amtStr,
                                    walletBalanceKas = txBal.walletBalanceDisplay,
                                    insufficientFundsMessage = txBal.insufficientFundsMessage,
                                    balanceUnavailable = txBal.balanceUnavailable,
                                onApprove = {
                                    viewModel.dappPromptState.value = null
                                    viewModel.viewModelScope.launch {
                                        val contractId = paramsObj.optString("contractId",
                                            paramsObj.optString("contract",
                                            paramsObj.optString("tokenId",
                                            paramsObj.optString("covenantId",
                                            paramsObj.optString("covenant_id", "")))))
                                        if (contractId.isNotBlank()) {
                                            viewModel.addTrackedKcc20Contract(contractId)
                                        }
                                        try {
                                            val normNet = SigningAuthorizationManager.canonicalKaspaNetworkId(prefix)
                                            val resolvedRedeemScripts = prePrepared?.signInputs?.mapNotNull { req ->
                                                (req.redeemScript.takeIf { it.isNotBlank() } ?: prePrepared.redeemScript.takeIf { it.isNotBlank() })
                                                    ?.let { req.index to it }
                                            }?.toMap().orEmpty()
                                            val summary = prePrepared?.reviewSummary ?: if (prePrepared != null) {
                                                SigningAuthorizationManager.computeKaspaTxReview(
                                                    tx = prePrepared.transaction,
                                                    utxoEntries = prePrepared.utxoEntries,
                                                    signInputIndices = prePrepared.signInputs.map { it.index }.toSet(),
                                                    walletPubKey32 = identity.publicKeyBytes,
                                                    networkId = normNet,
                                                    redeemScripts = resolvedRedeemScripts,
                                                    sigHashTypes = prePrepared.signInputs.associate { it.index to it.sighashType }
                                                )
                                            } else null

                                            val ticket = if (summary != null) {
                                                viewModel.authorizeSigningOperation(
                                                    uiContext = context,
                                                    title = "Sign $protocolLabel Transaction",
                                                    subtitle = "Origin: $origin · Review: ${summary.shortReviewFingerprint}",
                                                    opType = SigningAuthorizationManager.OP_KASPA_TX,
                                                    walletIdentity = identity.publicKeyHex,
                                                    networkId = normNet,
                                                    reviewHash = summary.reviewHash,
                                                    origin = origin
                                                )
                                            } else null

                                            cryptoExecutor.execute {
                                                // Case A: dApp provided structured PSKT/transaction JSON to sign
                                                if (prePrepared != null && ticket != null) {
                                                    val prepared = prePrepared
                                                    val signingOutcome = try {
                                                        withVerifiedPassphraseBytes(active) { pBytes ->
                                                            val json = CryptoUtils.withEphemeralKaspaSigner(active, prefix, pBytes) { signer ->
                                                                if (isKccMethod) {
                                                                    val explicitNextStates = DappPsktTransaction.parseNextStatesFromJson(
                                                                        paramsObj,
                                                                        options,
                                                                        prepared.originalJson
                                                                    )
                                                                    DappPsktTransaction.signKcc20StructuredTransaction(
                                                                        prepared,
                                                                        signer,
                                                                        ticket,
                                                                        explicitNextStates,
                                                                        networkId = normNet
                                                                    )
                                                                } else {
                                                                    DappPsktTransaction.sign(prepared, signer, ticket, networkId = normNet)
                                                                }
                                                            }
                                                            Result.success(json)
                                                        }
                                                    } catch (err: Throwable) {
                                                        Result.failure<String>(err)
                                                    } finally {
                                                        ticket.revokeAndWipe()
                                                    }
                                                    if (signingOutcome.isFailure) {
                                                        val errMsg = signingOutcome.exceptionOrNull()?.message
                                                            ?.takeIf { it.isNotBlank() }
                                                            ?: "Transaction signing failed; nothing was broadcast"
                                                        mainHandler.post {
                                                            respond(errorCode = -32603, errorMessage = errMsg)
                                                        }
                                                        return@execute
                                                    }
                                                var signedJson = signingOutcome.getOrThrow()

                                                val (submittedTx, receipt) = try {
                                                    kotlinx.coroutines.runBlocking {
                                                        viewModel.walletService.submitDappTransactionWithBudgetWalk(
                                                            tx = prepared.transaction,
                                                            utxoEntries = prepared.utxoEntries,
                                                            actualFeePaidSompi = prepared.feeSompi,
                                                            senderAddress = identity.kaspaAddress,
                                                            networkName = network
                                                        )
                                                    }
                                                } catch (err: Throwable) {
                                                    val timedOut = com.example.network.KaspaWalletService.isTimeoutThrowable(err)
                                                    prepared.transaction to com.example.network.KaspaWalletService.DappBroadcastReceipt(
                                                        accepted = false,
                                                        transactionId = "",
                                                        error = if (timedOut) {
                                                            com.example.network.KaspaWalletService.KCC20_BROADCAST_TIMEOUT_MESSAGE
                                                        } else {
                                                            err.message ?: "Broadcast failed"
                                                        },
                                                        isTimeout = timedOut
                                                    )
                                                }

                                                if (submittedTx.version >= 1 && submittedTx != prepared.transaction) {
                                                    runCatching {
                                                        val rootObj = JSONObject(signedJson)
                                                        val txNode = rootObj.optJSONObject("transaction") ?: rootObj.optJSONObject("tx") ?: rootObj
                                                        val inArr = txNode.optJSONArray("inputs")
                                                        if (inArr != null) {
                                                            submittedTx.inputs.forEachIndexed { idx, inp ->
                                                                inArr.optJSONObject(idx)?.put("computeBudget", inp.computeBudget)
                                                            }
                                                        }
                                                        txNode.put("mass", submittedTx.mass)
                                                        signedJson = rootObj.toString()
                                                    }
                                                }

                                                val realTxId = receipt.transactionId.takeIf { it.isNotBlank() }
                                                    ?: com.example.network.kaspa.KaspaTransactionEngine.calcTransactionId(submittedTx)

                                                if (receipt.accepted) {
                                                    val amtDouble = amtStr.toDoubleOrNull()
                                                    if (amtDouble != null && amtDouble > 0.0) {
                                                        viewModel.recordAndPinToken(
                                                            tick = tick,
                                                            op = op.uppercase(),
                                                            amount = amtDouble,
                                                            txId = realTxId,
                                                            rawJson = signedJson
                                                        )
                                                    }
                                                }

                                                mainHandler.post {
                                                    if (receipt.accepted) {
                                                        viewModel.onSwapTransactionSigned(signedJson)
                                                        viewModel.triggerPostSwapRefresh()
                                                        respond(
                                                            JSONObject()
                                                                .put("commitTxId", realTxId)
                                                                .put("revealTxId", realTxId)
                                                                .put("transactionId", realTxId)
                                                                .put("status", "accepted")
                                                                .put("tick", tick)
                                                                .put("op", op)
                                                                .put("amt", amtStr)
                                                                .put("signedTxJson", signedJson)
                                                        )
                                                    } else {
                                                        val isTimedOut = receipt.isTimeout ||
                                                            com.example.network.KaspaWalletService.isTimeoutMessage(receipt.error)
                                                        respond(
                                                            errorCode = -32000,
                                                            errorMessage = if (isKccMethod && isTimedOut) {
                                                                com.example.network.KaspaWalletService.KCC20_BROADCAST_TIMEOUT_MESSAGE
                                                            } else {
                                                                receipt.error.takeIf { it.isNotBlank() }
                                                                    ?: "Kaspa node did not accept the transaction; it was not recorded as a successful token transfer"
                                                            }
                                                        )
                                                    }
                                                }
                                                return@execute
                                            }

                                            if (method.contains("kcc", ignoreCase = true)) {
                                                val cleanCovId = kccSpec?.covenantId.orEmpty()
                                                val amtDecimal = runCatching { java.math.BigDecimal(amtStr.trim()) }.getOrNull()
                                                val resolvedDecimals = kccSpec?.decimals ?: 0
                                                if (!cleanCovId.matches(Regex("[0-9a-f]{64}"))) {
                                                    mainHandler.post {
                                                        respond(
                                                            errorCode = -32602,
                                                            errorMessage = kccSpec?.errorMessage ?: "KCC-20 transfer requires a 32-byte hex covenantId"
                                                        )
                                                    }
                                                    return@execute
                                                }
                                                if (!toAddr.trim().startsWith("$prefix:", ignoreCase = true)) {
                                                    mainHandler.post {
                                                        respond(
                                                            errorCode = -32602,
                                                            errorMessage = "KCC-20 recipient address must match $network ($prefix:...)"
                                                        )
                                                    }
                                                    return@execute
                                                }
                                                if (amtDecimal != null && amtDecimal > java.math.BigDecimal.ZERO) {
                                                    val res = kotlinx.coroutines.runBlocking {
                                                        viewModel.executeKcc20Transfer(
                                                            contractId = cleanCovId,
                                                            decimals = resolvedDecimals,
                                                            ticker = tick,
                                                            recipientAddress = toAddr,
                                                            amountDisplay = amtDecimal
                                                        )
                                                    }
                                                    mainHandler.post {
                                                        res.fold(
                                                            onSuccess = { txId ->
                                                                viewModel.addTrackedKcc20Contract(cleanCovId)
                                                                viewModel.triggerPostSwapRefresh()
                                                                respond(
                                                                    JSONObject()
                                                                        .put("transactionId", txId)
                                                                        .put("status", "accepted")
                                                                        .put("covenantId", cleanCovId)
                                                                        .put("tick", tick)
                                                                        .put("decimals", resolvedDecimals)
                                                                        .put("op", "transfer")
                                                                        .put("amt", amtStr)
                                                                        .put("to", toAddr)
                                                                )
                                                            },
                                                            onFailure = { err ->
                                                                respond(
                                                                    errorCode = -32000,
                                                                    errorMessage = err.message ?: "KCC-20 transfer failed"
                                                                )
                                                            }
                                                        )
                                                    }
                                                } else {
                                                    mainHandler.post {
                                                        respond(
                                                            errorCode = -32602,
                                                            errorMessage = "KCC-20 transfer requires recipient address and amount > 0."
                                                        )
                                                    }
                                                }
                                                return@execute
                                            }

                                            // KRC-20 transfers must name a valid recipient on the currently selected network.
                                            // Deploy/mint commit outputs remain self-addressed to the active wallet.
                                            val expectedPrefix = if (network.contains("Mainnet", true)) "kaspa" else "kaspatest"
                                            val destination = if (op == "transfer") {
                                                if (!CryptoUtils.isValidKaspaAddress(toAddr, expectedPrefix)) {
                                                    mainHandler.post {
                                                        respond(
                                                            errorCode = -32602,
                                                            errorMessage = "KRC-20 transfer requires an explicit valid $expectedPrefix recipient. No fallback recipient is permitted."
                                                        )
                                                    }
                                                    return@execute
                                                }
                                                toAddr
                                            } else {
                                                identity.kaspaAddress
                                            }

                                            val sendResult = try {
                                                withVerifiedPassphraseBytes(active) { pBytes ->
                                                    kotlinx.coroutines.runBlocking {
                                                        viewModel.walletService.sendKaspa(
                                                            senderAddress = identity.kaspaAddress,
                                                            account = active,
                                                            recipientAddress = destination,
                                                            amountKas = 0.2, // Standard inscription commit amount on Kaspa BlockDAG
                                                            passphraseBytes = pBytes,
                                                            authorizeTransaction = { reviewSummary ->
                                                                viewModel.authorizeSigningOperation(
                                                                    uiContext = context,
                                                                    title = "Inscribe KRC-20 Token",
                                                                    subtitle = "Commit inscription for $tick",
                                                                    opType = SigningAuthorizationManager.OP_KASPA_TX,
                                                                    walletIdentity = identity.publicKeyHex,
                                                                    networkId = SigningAuthorizationManager.canonicalKaspaNetworkId(prefix),
                                                                    reviewHash = reviewSummary.reviewHash,
                                                                    origin = origin
                                                                )
                                                            }
                                                        )
                                                    }
                                                }
                                            } catch (e: Throwable) {
                                                Result.failure(e)
                                            }

                                            mainHandler.post {
                                                if (sendResult.isSuccess) {
                                                    val txItem = sendResult.getOrThrow()
                                                    val amtDouble = amtStr.toDoubleOrNull() ?: 1.0
                                                    viewModel.recordAndPinToken(
                                                        tick = tick,
                                                        op = op.uppercase(),
                                                        amount = amtDouble,
                                                        txId = txItem.txId,
                                                        rawJson = paramsObj.toString(2)
                                                    )
                                                    viewModel.triggerPostSwapRefresh()
                                                    respond(
                                                        JSONObject()
                                                            .put("commitTxId", txItem.txId)
                                                            .put("revealTxId", txItem.txId)
                                                            .put("transactionId", txItem.txId)
                                                            .put("status", "accepted")
                                                            .put("tick", tick)
                                                            .put("op", op)
                                                            .put("amt", amtStr)
                                                    )
                                                } else {
                                                    respond(
                                                        errorCode = -32000,
                                                        errorMessage = sendResult.exceptionOrNull()?.message ?: "Real on-chain transaction failed on Kaspa BlockDAG"
                                                    )
                                                }
                                            }
                                        }
                                    } catch (e: Throwable) {
                                        respond(errorCode = 4001, errorMessage = e.message ?: "User rejected $protocolLabel transaction")
                                    }
                                }
                            },
                                onReject = {
                                    viewModel.dappPromptState.value = null
                                    respond(errorCode = 4001, errorMessage = "User rejected $protocolLabel transaction")
                                }
                            )
                        }
                    }
                }

                    "sendKaspa", "sendTransaction" -> {
                        if (!isConnected) {
                            respond(errorCode = 4100, errorMessage = "Connect this site first")
                            return@addWebMessageListener
                        }
                        val active = account
                        val identity = currentPublicIdentity()
                        if (identity == null || active == null) {
                            if (active != null && CryptoUtils.isLegacyWallet(active)) {
                                respond(errorCode = 4100, errorMessage = "Legacy insecure wallet detected. All signing actions are blocked. You must migrate your balance to a new secure wallet.")
                            } else {
                                respond(errorCode = 4100, errorMessage = keyResolutionError ?: "No usable active Kaspa wallet")
                            }
                            return@addWebMessageListener
                        }
                        val paramsObj = when (params) {
                            is JSONObject -> params
                            is JSONArray -> {
                                val obj = JSONObject()
                                obj.put("to", params.optString(0))
                                obj.put("amount", params.opt(1))
                                obj
                            }
                            else -> JSONObject()
                        }
                        val toAddress = paramsObj.optString("to", paramsObj.optString("address", paramsObj.optString("recipient", ""))).trim()
                        val rawSompi = paramsObj.opt("amountSompi")
                        val rawAmount = if (rawSompi != null) rawSompi else paramsObj.opt("amount")
                        val amountKas: Double = when (rawAmount) {
                            is Number -> {
                                val d = rawAmount.toDouble()
                                if (d >= 10_000.0) d / 100_000_000.0 else d
                            }
                            is String -> {
                                val d = rawAmount.toDoubleOrNull() ?: 0.0
                                if (d >= 10_000.0) d / 100_000_000.0 else d
                            }
                            else -> 0.0
                        }

                        if (toAddress.isBlank() || amountKas <= 0.0 || !toAddress.startsWith("$prefix:", ignoreCase = true)) {
                            respond(errorCode = -32602, errorMessage = "Invalid recipient address or amount for $network")
                            return@addWebMessageListener
                        }

                        cryptoExecutor.execute {
                            val sompiRes = fetchLiveBalanceSompi(identity.kaspaAddress, network)
                            val unitLabel = DappBalanceEvaluator.currencySymbolForNetwork(network)
                            val targetSompis = Math.round(amountKas * 100_000_000.0)
                            val liveUtxos = runCatching {
                                kotlinx.coroutines.runBlocking {
                                    viewModel.walletService.fetchLiveUtxos(identity.kaspaAddress, network)
                                }
                            }.getOrDefault(emptyList())
                            val feeCond = runCatching {
                                kotlinx.coroutines.runBlocking {
                                    viewModel.walletService.fetchNetworkFeeEstimate(isTestnet = !network.contains("Mainnet", true))
                                }
                            }.getOrNull()
                            val txPlan = KaspaTransactionEngine.selectUtxosAndPlanTransaction(
                                availableUtxos = liveUtxos,
                                targetAmountSompis = targetSompis,
                                payloadByteCount = 0,
                                sompiPerMass = feeCond?.normalFeerate ?: KaspaTransactionEngine.DEFAULT_SOMPI_PER_MASS
                            )
                            val requiredSompi = txPlan.requiredTotalSompis.takeIf { it > 0L } ?: targetSompis
                            val txBal = DappBalanceEvaluator.evaluateTransactionBalance(sompiRes, requiredSompi, network)
                            val plannedFeeDisplay = "${KaspaTransactionEngine.formatKas(txPlan.feeKas)} $unitLabel"

                            mainHandler.post {
                                viewModel.dappPromptState.value = com.example.viewmodel.DecentralViewModel.DappPromptState.SignTransaction(
                                    origin = origin,
                                    network = network,
                                    accountAddress = identity.kaspaAddress,
                                    title = "Send Kaspa",
                                    action = "Send $unitLabel Transaction",
                                    tick = unitLabel,
                                    amount = "$amountKas",
                                    destination = toAddress,
                                    inputsCount = txPlan.selectedUtxos.size.coerceAtLeast(1),
                                    feeKas = plannedFeeDisplay,
                                    totalAmountKas = "$amountKas $unitLabel",
                                    walletBalanceKas = txBal.walletBalanceDisplay,
                                    insufficientFundsMessage = txBal.insufficientFundsMessage,
                                    balanceUnavailable = txBal.balanceUnavailable,
                                    onApprove = {
                                        viewModel.dappPromptState.value = null
                                        cryptoExecutor.execute {
                                            val sendResult = try {
                                                withVerifiedPassphraseBytes(active) { pBytes ->
                                                    kotlinx.coroutines.runBlocking {
                                                        viewModel.walletService.sendKaspa(
                                                            senderAddress = identity.kaspaAddress,
                                                            account = active,
                                                            recipientAddress = toAddress,
                                                            amountKas = amountKas,
                                                            passphraseBytes = pBytes,
                                                            authorizeTransaction = { reviewSummary ->
                                                                viewModel.authorizeSigningOperation(
                                                                    uiContext = context,
                                                                    title = "Send Kaspa",
                                                                    subtitle = "Send $amountKas KAS to $toAddress",
                                                                    opType = SigningAuthorizationManager.OP_KASPA_TX,
                                                                    walletIdentity = identity.publicKeyHex,
                                                                    networkId = SigningAuthorizationManager.canonicalKaspaNetworkId(prefix),
                                                                    reviewHash = reviewSummary.reviewHash,
                                                                    origin = origin
                                                                )
                                                            }
                                                        )
                                                    }
                                                }
                                            } catch (e: Throwable) {
                                                Result.failure(e)
                                            }
                                            mainHandler.post {
                                                if (sendResult.isSuccess) {
                                                    val txItem = sendResult.getOrThrow()
                                                    viewModel.triggerPostSwapRefresh()
                                                    respond(txItem.txId)
                                                } else {
                                                    respond(errorCode = -32000, errorMessage = sendResult.exceptionOrNull()?.message ?: "Broadcast failed")
                                                }
                                            }
                                        }
                                    },
                                    onReject = {
                                        viewModel.dappPromptState.value = null
                                        respond(errorCode = 4001, errorMessage = "User rejected transaction")
                                    }
                                )
                            }
                        }
                    }

                    "submitTransaction", "pushTx" -> {
                        if (!isConnected) {
                            respond(errorCode = 4100, errorMessage = "Connect this site first")
                            return@addWebMessageListener
                        }
                        val active = account
                        val identity = currentPublicIdentity()
                        if (identity == null || active == null) {
                            if (active != null && CryptoUtils.isLegacyWallet(active)) {
                                respond(errorCode = 4100, errorMessage = "Legacy insecure wallet detected. All signing actions are blocked. You must migrate your balance to a new secure wallet.")
                            } else {
                                respond(errorCode = 4100, errorMessage = keyResolutionError ?: "No usable active Kaspa wallet")
                            }
                            return@addWebMessageListener
                        }
                        val txJson = when (params) {
                            is String -> params
                            is JSONObject -> params.optString("txJsonString", params.optString("transaction", ""))
                            else -> ""
                        }
                        if (txJson.isBlank()) {
                            respond(errorCode = -32602, errorMessage = "A signed transaction JSON string is required")
                            return@addWebMessageListener
                        }
                        cryptoExecutor.execute {
                            val prepared = try {
                                DappPsktTransaction.inspectForSubmission(txJson)
                            } catch (error: Throwable) {
                                mainHandler.post {
                                    respond(errorCode = -32602, errorMessage = error.message ?: "Transaction validation failed")
                                }
                                return@execute
                            }
                            val sompiRes = fetchLiveBalanceSompi(identity.kaspaAddress, network)
                            val unitLabel = DappBalanceEvaluator.currencySymbolForNetwork(network)
                            val txBal = DappBalanceEvaluator.evaluateTransactionBalance(sompiRes, 0L, network)
                            mainHandler.post {
                                val firstOutput = prepared.transaction.outputs.firstOrNull()
                                val outKas = com.example.network.kaspa.KaspaTransactionEngine.formatKas(
                                    com.example.network.kaspa.KaspaTransactionEngine.sompiToKas(prepared.outputSumSompi)
                                )
                                viewModel.dappPromptState.value = com.example.viewmodel.DecentralViewModel.DappPromptState.SignTransaction(
                                    origin = origin,
                                    network = network,
                                    accountAddress = identity.kaspaAddress,
                                    title = "Submit Kaspa Transaction",
                                    action = "Broadcast Raw Transaction",
                                    tick = unitLabel,
                                    amount = outKas,
                                    destination = firstOutput?.scriptPublicKey?.script?.take(22).orEmpty(),
                                    inputsCount = prepared.signInputs.size,
                                    feeKas = "${prepared.feeKas} $unitLabel",
                                    totalAmountKas = outKas,
                                    walletBalanceKas = txBal.walletBalanceDisplay,
                                    insufficientFundsMessage = txBal.insufficientFundsMessage,
                                    balanceUnavailable = txBal.balanceUnavailable,
                                    onApprove = {
                                        viewModel.dappPromptState.value = null
                                        ensureUnlocked(onRejectMsg = "Wallet is locked. User cancelled transaction submission") {
                                            cryptoExecutor.execute {
                                                val receipt = try {
                                                    kotlinx.coroutines.runBlocking {
                                                        viewModel.walletService.submitDappTransaction(
                                                            prepared.transaction,
                                                            identity.kaspaAddress,
                                                            network
                                                        )
                                                    }
                                                } catch (error: Throwable) {
                                                    null
                                                }
                                                mainHandler.post {
                                                    if (receipt == null) {
                                                        respond(errorCode = -32603, errorMessage = "Transaction submission failed")
                                                    } else if (!receipt.accepted) {
                                                        respond(errorCode = -32000, errorMessage = receipt.error)
                                                    } else {
                                                        viewModel.onSwapTransactionSigned(txJson)
                                                        viewModel.triggerPostSwapRefresh()
                                                        respond(receipt.transactionId)
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    onReject = {
                                        viewModel.dappPromptState.value = null
                                        respond(errorCode = 4001, errorMessage = "User rejected transaction submission")
                                    }
                                )
                            }
                        }
                    }

                    "signPolicyTransaction" -> {
                        if (!isConnected) {
                            respond(errorCode = 4100, errorMessage = "Connect this site first")
                            return@addWebMessageListener
                        }
                        val active = account
                        val identity = currentPublicIdentity()
                        if (identity == null || active == null) {
                            if (active != null && CryptoUtils.isLegacyWallet(active)) {
                                respond(errorCode = 4100, errorMessage = "Legacy insecure wallet detected. All signing actions are blocked. You must migrate your balance to a new secure wallet.")
                            } else {
                                respond(errorCode = 4100, errorMessage = keyResolutionError ?: "No usable active Kaspa wallet")
                            }
                            return@addWebMessageListener
                        }
                        val paramsObject = params as? JSONObject
                        val txJson = extractTxJsonString(paramsObject)
                        val signInputIndexes = paramsObject?.optJSONArray("signInputIndexes")
                        val options = paramsObject?.optJSONObject("options")
                        if (txJson.isBlank() || signInputIndexes == null) {
                            respond(errorCode = -32602, errorMessage = "signPolicyTransaction requires txJsonString and signInputIndexes")
                            return@addWebMessageListener
                        }
                        cryptoExecutor.execute {
                            val rawSignInputs = JSONArray()
                            for (i in 0 until signInputIndexes.length()) {
                                rawSignInputs.put(JSONObject().put("index", signInputIndexes.optInt(i)).put("sighashType", 1))
                            }
                            val (signInputs, resolvedRedeemScript) = resolveSignInputsAndRedeemScripts(
                                txJson = txJson,
                                rawSignInputs = rawSignInputs,
                                paramsObject = paramsObject,
                                options = options,
                                walletAddress = identity.kaspaAddress,
                                walletPublicKeyHex = identity.publicKeyHex,
                                network = network
                            )
                            val prepared = try {
                                DappPsktTransaction.prepareForSigning(txJson, signInputs, identity.publicKeyHex, isPolicy = true, redeemScript = resolvedRedeemScript)
                            } catch (error: Throwable) {
                                mainHandler.post {
                                    respond(errorCode = -32602, errorMessage = error.message ?: "Policy transaction review failed")
                                }
                                return@execute
                            }
                            val sompiRes = fetchLiveBalanceSompi(identity.kaspaAddress, network)
                            val unitLabel = DappBalanceEvaluator.currencySymbolForNetwork(network)
                            val walletScript = "20" + identity.publicKeyHex.lowercase() + "ac"
                            val walletSignedInputSompi = prepared.signInputs.sumOf { req ->
                                prepared.utxoEntries.getOrNull(req.index)?.let { entry ->
                                    val s = entry.scriptPublicKey.script.replace(" ", "").lowercase()
                                    if (s == walletScript) entry.amount else 0L
                                } ?: 0L
                            }
                            val txBal = DappBalanceEvaluator.evaluateTransactionBalance(sompiRes, walletSignedInputSompi, network)
                            mainHandler.post {
                                val outKas = com.example.network.kaspa.KaspaTransactionEngine.formatKas(
                                    com.example.network.kaspa.KaspaTransactionEngine.sompiToKas(prepared.outputSumSompi)
                                )
                                viewModel.dappPromptState.value = com.example.viewmodel.DecentralViewModel.DappPromptState.SignTransaction(
                                    origin = origin,
                                    network = network,
                                    accountAddress = identity.kaspaAddress,
                                    title = "Review KasCoven Policy Transaction",
                                    action = "Sign KasCoven Policy Vault",
                                    tick = unitLabel,
                                    amount = outKas,
                                    destination = "KasCoven Policy Contract",
                                    inputsCount = prepared.signInputs.size,
                                    feeKas = "${prepared.feeKas} $unitLabel",
                                    totalAmountKas = outKas,
                                    walletBalanceKas = txBal.walletBalanceDisplay,
                                    insufficientFundsMessage = txBal.insufficientFundsMessage,
                                    balanceUnavailable = txBal.balanceUnavailable,
                                    onApprove = {
                                        viewModel.dappPromptState.value = null
                                        viewModel.viewModelScope.launch {
                                            try {
                                                val normNet = SigningAuthorizationManager.canonicalKaspaNetworkId(prefix)
                                                val resolvedRedeemScripts = prepared.signInputs.mapNotNull { req ->
                                                    (req.redeemScript.takeIf { it.isNotBlank() } ?: prepared.redeemScript.takeIf { it.isNotBlank() })
                                                        ?.let { req.index to it }
                                                }.toMap()
                                                val summary = prepared.reviewSummary ?: SigningAuthorizationManager.computeKaspaTxReview(
                                                    tx = prepared.transaction,
                                                    utxoEntries = prepared.utxoEntries,
                                                    signInputIndices = prepared.signInputs.map { it.index }.toSet(),
                                                    walletPubKey32 = identity.publicKeyBytes,
                                                    networkId = normNet,
                                                    redeemScripts = resolvedRedeemScripts,
                                                    sigHashTypes = prepared.signInputs.associate { it.index to it.sighashType }
                                                )
                                                val ticket = viewModel.authorizeSigningOperation(
                                                    uiContext = context,
                                                    title = "Sign KasCoven Policy",
                                                    subtitle = "Origin: $origin",
                                                    opType = SigningAuthorizationManager.OP_KASPA_TX,
                                                    walletIdentity = identity.publicKeyHex,
                                                    networkId = normNet,
                                                    reviewHash = summary.reviewHash,
                                                    origin = origin
                                                )
                                                cryptoExecutor.execute {
                                                    val signedJson = try {
                                                        withVerifiedPassphraseBytes(active) { pBytes ->
                                                            CryptoUtils.withEphemeralKaspaSigner(active, prefix, pBytes) { signer ->
                                                                DappPsktTransaction.sign(prepared, signer, ticket, networkId = normNet)
                                                            }
                                                        }
                                                    } catch (error: Throwable) {
                                                        null
                                                    } finally {
                                                        ticket.revokeAndWipe()
                                                    }
                                                    mainHandler.post {
                                                        if (signedJson == null) {
                                                            respond(errorCode = -32603, errorMessage = "Policy signing failed")
                                                        } else {
                                                            val reviewHash = summary.reviewHash.joinToString("") { "%02x".format(it) }
                                                            viewModel.triggerPostSwapRefresh()
                                                            val result = JSONObject()
                                                                .put("signedTxJson", signedJson)
                                                                .put("profile", if (txJson.contains("heartbeat", true)) "DMS_HEARTBEAT" else "VAULT_CREATE")
                                                                .put("reviewHash", reviewHash)
                                                            respond(result)
                                                        }
                                                    }
                                                }
                                            } catch (e: Throwable) {
                                                respond(errorCode = 4001, errorMessage = e.message ?: "User rejected policy signature")
                                            }
                                        }
                                    },
                                    onReject = {
                                        viewModel.dappPromptState.value = null
                                        respond(errorCode = 4001, errorMessage = "User rejected policy signature")
                                    }
                                )
                            }
                        }
                    }

                    "disconnect" -> {
                        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                            .edit().remove(origin).apply()
                        respond(JSONObject().put("disconnected", true))
                    }

                    else -> respond(errorCode = 4200, errorMessage = "Unsupported Kaspa wallet method")
                }
                    }
                    markListenerRegistered(webView)
                    Log.i(LOG_TAG, "Native message listener registered for WebView ${System.identityHashCode(webView)}")
                } catch (error: Throwable) {
                    Log.e(
                        LOG_TAG,
                        "Native message listener registration failed for WebView ${System.identityHashCode(webView)}: ${error.javaClass.name}: ${error.message}",
                        error
                    )
                }
            }

            val script = """
                (() => {
                  try {
                    var __kbHost = (window.location && window.location.hostname) ? window.location.hostname.toLowerCase() : '';
                    var __kbPath = (window.location && window.location.pathname) ? window.location.pathname.toLowerCase() : '';
                    var __kbSearch = (window.location && window.location.search) ? window.location.search.toLowerCase() : '';
                    if (__kbHost.indexOf('challenges.cloudflare.com') !== -1 || __kbHost.indexOf('cloudflare.com') !== -1 ||
                        __kbHost.indexOf('hcaptcha.com') !== -1 || __kbHost.indexOf('recaptcha.net') !== -1 ||
                        __kbHost.indexOf('arkoselabs.com') !== -1 || __kbHost.indexOf('octocaptcha.com') !== -1 ||
                        __kbHost.indexOf('geetest.com') !== -1 || __kbHost.indexOf('friendlycaptcha.com') !== -1 ||
                        __kbHost.indexOf('captcha-delivery.com') !== -1 || __kbHost.indexOf('datadome') !== -1 ||
                        __kbHost.indexOf('perimeterx') !== -1 || __kbHost.indexOf('accounts.google.com') !== -1 ||
                        __kbHost.indexOf('appleid.apple.com') !== -1 || __kbHost.indexOf('login.microsoftonline.com') !== -1 ||
                        __kbHost.indexOf('auth0.com') !== -1 || __kbHost.indexOf('okta.com') !== -1 ||
                        __kbPath.indexOf('/cdn-cgi/') !== -1 || __kbPath.indexOf('/recaptcha') !== -1 ||
                        __kbPath.indexOf('/turnstile') !== -1 || __kbSearch.indexOf('__cf_chl_') !== -1) {
                      return;
                    }
                    if ((document.title && document.title.indexOf('Just a moment') !== -1) ||
                        document.getElementById('challenge-running') ||
                        document.getElementById('challenge-form') ||
                        document.querySelector('script[src*="/cdn-cgi/challenge-platform"], div.cf-turnstile')) {
                      return;
                    }
                    if (window.top !== window.self) {
                      try {
                        if (window.top.location.origin !== window.location.origin) return;
                      } catch (_) {
                        return;
                      }
                    }
                  } catch (_) {}
                  if (window.__kaspaBrowserProviderInstalled) return;
                  const nativeChannel = window.$BRIDGE_NAME || window.kaspaDappPort || window.kaspaBridgePort;
                  if (!nativeChannel || typeof nativeChannel.postMessage !== 'function') {
                    window.__kaspaBrowserProviderInstallWarning = 'native-channel-delayed';
                  } else {
                    try { delete window.__kaspaBrowserProviderInstallWarning; } catch (_) {}
                  }
                  try { delete window.__kaspaBrowserProviderInstallError; } catch (_) {}
                  window.__kaspaBrowserProviderInstalled = true;
                  const pending = new Map();
                  let nextId = 1;
                  const getChannel = () => window.$BRIDGE_NAME || window.kaspaDappPort || window.kaspaBridgePort;
                  const bindChannelListener = () => {
                    const ch = getChannel();
                    if (ch && typeof ch.addEventListener === 'function' && !window.__kaspaChannelBound) {
                      window.__kaspaChannelBound = true;
                      try {
                        ch.addEventListener('message', event => {
                          let response;
                          try { response = JSON.parse(event.data); } catch (_) { return; }
                          const entry = pending.get(String(response.id));
                          if (!entry) return;
                          pending.delete(String(response.id));
                          if (response.error) {
                            const error = new Error(response.error.message || 'Wallet request failed');
                            error.code = response.error.code;
                            entry.reject(error);
                          } else {
                            entry.resolve(response.result);
                          }
                        });
                      } catch (_) {}
                    }
                  };
                  bindChannelListener();

                  const sendMsg = (ch, msgObj, resolve, reject) => {
                    try {
                      ch.postMessage(JSON.stringify(msgObj));
                    } catch (err) {
                      reject(err);
                    }
                  };

                  const request = (method, params) => new Promise((resolve, reject) => {
                    const id = String(nextId++);
                    pending.set(id, { resolve, reject });
                    bindChannelListener();
                    const ch = getChannel();
                    if (ch && typeof ch.postMessage === 'function') {
                      sendMsg(ch, { id, method, params }, resolve, reject);
                    } else {
                      let attempts = 0;
                      const timer = setInterval(() => {
                        attempts++;
                        bindChannelListener();
                        const activeCh = getChannel();
                        if (activeCh && typeof activeCh.postMessage === 'function') {
                          clearInterval(timer);
                          sendMsg(activeCh, { id, method, params }, resolve, reject);
                        } else if (attempts >= 20) {
                          clearInterval(timer);
                          pending.delete(id);
                          reject(Object.assign(new Error('Wallet communication channel unavailable'), { code: -32603 }));
                        }
                      }, 50);
                    }
                  });
                  const listeners = new Map();
                  const emit = (event, value) => {
                    const group = listeners.get(event);
                    if (group) for (const listener of [...group]) {
                      try { listener(value); } catch (_) {}
                    }
                  };
                  const on = (event, listener) => {
                    if (typeof listener !== 'function') return provider;
                    if (!listeners.has(event)) listeners.set(event, new Set());
                    listeners.get(event).add(listener);
                    return provider;
                  };
                  const removeListener = (event, listener) => {
                    listeners.get(event)?.delete(listener);
                    return provider;
                  };
                  const provider = {
                    requestAccounts: async () => {
                      const accounts = await request('requestAccounts');
                      emit('accountsChanged', accounts);
                      return accounts;
                    },
                    getAccounts: async () => {
                      const accounts = await request('getAccounts');
                      emit('accountsChanged', accounts);
                      return accounts;
                    },
                    getNetwork: async () => {
                      const network = await request('getNetwork');
                      emit('chainChanged', network);
                      return network;
                    },
                    getPublicKey: () => request('getPublicKey'),
                    getBalance: () => request('getBalance'),
                    getUtxoEntries: () => request('getUtxoEntries'),
                    signMessage: message => request('signMessage', message),
                    signPskt: (payload, options) => request('signPskt', (typeof payload === 'string') ? { txJsonString: payload, options: options || {} } : (options ? { ...payload, options } : payload)),
                    signKrc20Transaction: payload => request('signKrc20Transaction', payload),
                    signKcc20Transaction: payload => request('signKcc20Transaction', payload),
                    signKcc20: payload => request('signKcc20Transaction', payload),
                    sendKaspa: (to, amount) => request('sendKaspa', { to, amount }),
                    sendTransaction: payload => request('sendTransaction', payload),
                    submitTransaction: txJsonString => request('submitTransaction', txJsonString),
                    pushTx: txJsonString => request('pushTx', txJsonString),
                    signPolicyTransaction: payload => request('signPolicyTransaction', payload),
                    disconnect: async () => {
                      const result = await request('disconnect');
                      emit('accountsChanged', []);
                      emit('disconnect', result);
                      return result;
                    },
                    enable: async () => {
                      const accounts = await request('requestAccounts');
                      emit('accountsChanged', accounts);
                      return accounts;
                    },
                    on,
                    addListener: on,
                    removeListener,
                    off: removeListener
                  };
                  Object.freeze(provider);
                  const browserProvider = Object.freeze({
                    ...provider,
                    connect: async () => {
                      const accounts = await provider.requestAccounts();
                      return { address: accounts[0] || '', accounts };
                    }
                  });
                  const requestCompat = (firstArg, secondArg) => {
                    let method, params;
                    if (typeof firstArg === 'string') {
                      method = firstArg;
                      params = secondArg;
                    } else if (firstArg && typeof firstArg === 'object') {
                      method = firstArg.method;
                      params = firstArg.params;
                    }
                    if (typeof method !== 'string' || !method) {
                      return Promise.reject(Object.assign(new Error('A wallet method is required'), { code: -32600 }));
                    }
                    const aliases = {
                      'kaspa:connect': 'requestAccounts',
                      'kaspa:requestAccounts': 'requestAccounts',
                      'kaspa:getAccounts': 'getAccounts',
                      'kaspa:getNetwork': 'getNetwork',
                      'kaspa:getBalance': 'getBalance',
                      'kaspa:getUtxoEntries': 'getUtxoEntries',
                      'kaspa:getPublicKey': 'getPublicKey',
                      'kaspa:signMessage': 'signMessage',
                      'kaspa:signPskt': 'signPskt',
                      'kaspa:submitTransaction': 'submitTransaction',
                      'kaspa:disconnect': 'disconnect',
                      connect: 'requestAccounts',
                      enable: 'requestAccounts',
                      kaspa_requestAccounts: 'requestAccounts',
                      kaspa_getAccounts: 'getAccounts',
                      kaspa_getNetwork: 'getNetwork',
                      kaspa_getBalance: 'getBalance',
                      kaspa_getUtxoEntries: 'getUtxoEntries',
                      kaspa_getPublicKey: 'getPublicKey',
                      kaspa_signMessage: 'signMessage',
                      kaspa_signPskt: 'signPskt',
                      kaspa_signKrc20Transaction: 'signKrc20Transaction',
                      kasware_signKrc20Transaction: 'signKrc20Transaction',
                      kaspa_signKcc20Transaction: 'signKcc20Transaction',
                      kasware_signKcc20Transaction: 'signKcc20Transaction',
                      signKrc20: 'signKrc20Transaction',
                      signKrc20Transaction: 'signKrc20Transaction',
                      signKcc20: 'signKcc20Transaction',
                      signKcc20Transaction: 'signKcc20Transaction',
                      kaspa_sendKaspa: 'sendKaspa',
                      kasware_sendKaspa: 'sendKaspa',
                      sendKaspa: 'sendKaspa',
                      kaspa_sendTransaction: 'sendTransaction',
                      sendTransaction: 'sendTransaction',
                      kaspa_submitTransaction: 'submitTransaction',
                      kasperia_requestAccounts: 'requestAccounts',
                      kasperia_accounts: 'getAccounts',
                      kasperia_getNetwork: 'getNetwork',
                      kasperia_getBalance: 'getBalance',
                      kasperia_getUtxoEntries: 'getUtxoEntries',
                      kasperia_getPublicKey: 'getPublicKey',
                      kasperia_signMessage: 'signMessage',
                      kasperia_signPskt: 'signPskt',
                      kasperia_signKrc20Transaction: 'signKrc20Transaction',
                      kasperia_signKcc20Transaction: 'signKcc20Transaction',
                      kasperia_sendKaspa: 'sendKaspa',
                      kasperia_sendTransaction: 'sendTransaction',
                      kasperia_submitTransaction: 'submitTransaction',
                      kasperia_disconnect: 'disconnect',
                      kaspire_requestAccounts: 'requestAccounts',
                      kaspire_getAccounts: 'getAccounts',
                      kaspire_getNetwork: 'getNetwork',
                      kaspire_getBalance: 'getBalance',
                      kaspire_getUtxoEntries: 'getUtxoEntries',
                      kaspire_getPublicKey: 'getPublicKey',
                      kaspire_signMessage: 'signMessage',
                      kaspire_signPskt: 'signPskt',
                      kaspire_signKrc20Transaction: 'signKrc20Transaction',
                      kaspire_signKcc20Transaction: 'signKcc20Transaction',
                      kaspire_sendKaspa: 'sendKaspa',
                      kaspire_sendTransaction: 'sendTransaction',
                      kaspire_submitTransaction: 'submitTransaction',
                      kaspire_disconnect: 'disconnect',
                      kaspabrowser_requestAccounts: 'requestAccounts',
                      kaspabrowser_getAccounts: 'getAccounts',
                      kaspabrowser_getNetwork: 'getNetwork',
                      kaspabrowser_getBalance: 'getBalance',
                      kaspabrowser_getUtxoEntries: 'getUtxoEntries',
                      kaspabrowser_getPublicKey: 'getPublicKey',
                      kaspabrowser_signMessage: 'signMessage',
                      kaspabrowser_signPskt: 'signPskt',
                      kaspabrowser_signKrc20Transaction: 'signKrc20Transaction',
                      kaspabrowser_signKcc20Transaction: 'signKcc20Transaction',
                      kaspabrowser_sendKaspa: 'sendKaspa',
                      kaspabrowser_sendTransaction: 'sendTransaction',
                      kaspabrowser_submitTransaction: 'submitTransaction',
                      kaspabrowser_disconnect: 'disconnect',
                      pushTx: 'pushTx',
                      signPolicyTransaction: 'signPolicyTransaction'
                    };
                    const normalized = aliases[method] || method;
                    const value = Array.isArray(params) ? params[0] : params;
                    switch (normalized) {
                      case 'requestAccounts': return request('requestAccounts');
                      case 'getAccounts': return request('getAccounts');
                      case 'getNetwork': return request('getNetwork');
                      case 'getBalance': return request('getBalance');
                      case 'getUtxoEntries': return request('getUtxoEntries');
                      case 'getPublicKey': return request('getPublicKey');
                      case 'signMessage': {
                        const message = value && typeof value === 'object'
                          ? (value.message !== undefined ? value.message : value.msg)
                          : value;
                        return request('signMessage', message);
                      }
                      case 'signPskt': {
                        let payload = (params && typeof params === 'object') ? params : (value && typeof value === 'object' ? value : {});
                        if (typeof value === 'string' && !payload.txJsonString) {
                          payload = { txJsonString: value, options: typeof params === 'object' ? params : {} };
                        } else if (typeof params === 'string') {
                          payload = { txJsonString: params, options: (typeof secondArg === 'object' && secondArg) ? secondArg : {} };
                        }
                        const rawTxVal = payload.txJsonString || payload.psktTransactionJson || payload.pskt || payload.transaction || payload.txJson || payload.rawTx || payload.signedTxJson || '';
                        const txJson = (rawTxVal && typeof rawTxVal === 'object') ? JSON.stringify(rawTxVal) : rawTxVal;
                        const rawOptions = payload.options || {};
                        const signInputs = rawOptions.signInputs || payload.signInputs || rawOptions.signInputIndexes || payload.signInputIndexes || [];
                        if (typeof txJson !== 'string' || !txJson || !Array.isArray(signInputs)) {
                          return Promise.reject(Object.assign(new Error('signPskt requires txJsonString and options.signInputs'), { code: -32602 }));
                        }
                        const mergedOptions = {
                          ...rawOptions,
                          signInputs,
                          ...(payload.redeemScript && !rawOptions.redeemScript ? { redeemScript: payload.redeemScript } : {}),
                          ...(payload.redeem_script && !rawOptions.redeem_script ? { redeem_script: payload.redeem_script } : {}),
                          ...(payload.redeem && !rawOptions.redeem ? { redeem: payload.redeem } : {}),
                          ...(payload.redeemScriptHex && !rawOptions.redeemScriptHex ? { redeemScriptHex: payload.redeemScriptHex } : {}),
                          ...(payload.redeemScripts && !rawOptions.redeemScripts ? { redeemScripts: payload.redeemScripts } : {})
                        };
                        return request('signPskt', {
                          txJsonString: txJson,
                          options: mergedOptions,
                          redeemScript: mergedOptions.redeemScript,
                          redeemScripts: mergedOptions.redeemScripts,
                          sender: payload.sender
                        });
                      }
                      case 'signKrc20Transaction': return request('signKrc20Transaction', value);
                      case 'signKcc20Transaction': return request('signKcc20Transaction', value);
                      case 'sendKaspa': {
                        const to = value && typeof value === 'object' ? (value.to || value.address || value.recipient) : (Array.isArray(params) ? params[0] : '');
                        const amount = value && typeof value === 'object' ? (value.amount !== undefined ? value.amount : value.sompi) : (Array.isArray(params) ? params[1] : 0);
                        return request('sendKaspa', { to, amount });
                      }
                      case 'sendTransaction': {
                        const to = value && typeof value === 'object' ? (value.to || value.address || value.recipient) : (Array.isArray(params) ? params[0] : '');
                        const amount = value && typeof value === 'object' ? (value.amount !== undefined ? value.amount : value.sompi) : (Array.isArray(params) ? params[1] : 0);
                        return request('sendTransaction', { to, amount });
                      }
                      case 'disconnect': return request('disconnect');
                      case 'signPolicyTransaction': {
                        const payload = value && typeof value === 'object' ? value : {};
                        if (typeof payload.txJsonString !== 'string' || !Array.isArray(payload.signInputIndexes)) {
                          return Promise.reject(Object.assign(new Error('signPolicyTransaction requires txJsonString and signInputIndexes'), { code: -32602 }));
                        }
                        return request('signPolicyTransaction', payload);
                      }
                      case 'pushTx':
                      case 'submitTransaction': {
                        const txJsonString = typeof value === 'string'
                          ? value
                          : value && typeof value === 'object'
                            ? (value.txJsonString || value.transaction || value.signedTxJson || '')
                            : '';
                        if (!txJsonString) {
                          return Promise.reject(Object.assign(new Error('A signed transaction JSON string is required'), { code: -32602 }));
                        }
                        return request('submitTransaction', txJsonString);
                      }
                      default:
                        return request(normalized, value !== undefined ? value : params);
                    }
                  };
                  const requestProvider = Object.freeze({
                    ...browserProvider,
                    request: requestCompat
                  });
                  const installAlias = (name, value) => {
                    try {
                      if (!(name in window)) {
                        Object.defineProperty(window, name, {
                          configurable: false, enumerable: true, writable: false, value
                        });
                      }
                    } catch (_) {}
                  };
                  const kaspaBrowserProvider = Object.freeze({
                    ...requestProvider,
                    id: 'org.kaspa.browser',
                    name: 'Kazium',
                    isKaspabrowser: true,
                    isKaspaBrowser: true,
                    isKasware: true,
                    isKastle: true,
                    isKaspire: true,
                    isKaspa: true,
                    isInstalled: true,
                    type: 'extension',
                    version: '1.2.0',
                    request: requestCompat,
                    requestAccounts: () => requestCompat({ method: 'requestAccounts' }),
                    getAccounts: () => requestCompat({ method: 'getAccounts' }),
                    getNetwork: () => requestCompat({ method: 'getNetwork' }),
                    getPublicKey: () => requestCompat({ method: 'getPublicKey' }),
                    getBalance: () => requestCompat({ method: 'getBalance' }),
                    signPskt: (payload, options) => requestCompat({ method: 'signPskt', params: (typeof payload === 'string') ? { txJsonString: payload, options: options || {} } : (options ? { ...payload, options } : payload) }),
                    signKrc20Transaction: payload => requestCompat({ method: 'signKrc20Transaction', params: payload }),
                    signKcc20Transaction: payload => requestCompat({ method: 'signKcc20Transaction', params: payload }),
                    sendKaspa: (to, amount) => requestCompat({ method: 'sendKaspa', params: [to, amount] }),
                    sendTransaction: payload => requestCompat({ method: 'sendTransaction', params: payload }),
                    disconnect: () => requestCompat({ method: 'disconnect' })
                  });
                  installAlias('kastle', Object.freeze({
                    ...requestProvider,
                    isKastle: true,
                    isInstalled: true,
                    isKaspa: true,
                    version: '1.2.0',
                    signPskt: (payload, options) => requestCompat({ method: 'signPskt', params: (typeof payload === 'string') ? { txJsonString: payload, options: options || {} } : (options ? { ...payload, options } : payload) }),
                    signKrc20Transaction: payload => requestCompat({ method: 'signKrc20Transaction', params: payload }),
                    signKcc20Transaction: payload => requestCompat({ method: 'signKcc20Transaction', params: payload }),
                    sendKaspa: (to, amount) => requestCompat({ method: 'sendKaspa', params: [to, amount] }),
                    sendTransaction: payload => requestCompat({ method: 'sendTransaction', params: payload })
                  }));
                  installAlias('kasware', Object.freeze({
                    ...requestProvider,
                    isKasware: true,
                    isInstalled: true,
                    isKaspa: true,
                    version: '1.2.0',
                    getNetwork: () => requestCompat({ method: 'kaspa:getNetwork' }),
                    getAccounts: () => requestCompat({ method: 'kaspa:getAccounts' }),
                    requestAccounts: () => requestCompat({ method: 'kaspa:requestAccounts' }),
                    getBalance: () => requestCompat({ method: 'kaspa:getBalance' }),
                    getPublicKey: () => requestCompat({ method: 'kaspa:getPublicKey' }),
                    signPskt: (payload, options) => requestCompat({ method: 'signPskt', params: (typeof payload === 'string') ? { txJsonString: payload, options: options || {} } : (options ? { ...payload, options } : payload) }),
                    signKrc20Transaction: payload => requestCompat({ method: 'signKrc20Transaction', params: payload }),
                    signKcc20Transaction: payload => requestCompat({ method: 'signKcc20Transaction', params: payload }),
                    sendKaspa: (to, amount) => requestCompat({ method: 'sendKaspa', params: [to, amount] }),
                    sendTransaction: payload => requestCompat({ method: 'sendTransaction', params: payload })
                  }));
                  const kasperiaProvider = {
                    ...requestProvider,
                    isKasperia: true,
                    isInstalled: true,
                    isKaspa: true
                  };
                  Object.defineProperty(kasperiaProvider, 'ethereum', {
                    configurable: false,
                    enumerable: true,
                    get: () => window.ethereum
                  });
                  Object.freeze(kasperiaProvider);
                  installAlias('kasperia', kasperiaProvider);
                  const kaspireProvider = Object.freeze({
                    ...kaspaBrowserProvider,
                    id: 'kaspire',
                    name: 'Kaspire',
                    provider: 'kaspire',
                    isKaspire: true,
                    isKaspabrowser: true,
                    isKaspaBrowser: true,
                    isInstalled: true,
                    isKaspa: true,
                    type: 'extension',
                    version: '1.2.5'
                  });
                  window.kaspire = kaspireProvider;
                  window.isKaspire = true;
                  installAlias('kaspire', kaspireProvider);

                  window.kaspabrowser = kaspaBrowserProvider;
                  window.kaspabrowserProvider = kaspaBrowserProvider;
                  try {
                    Object.defineProperty(window, 'kaspabrowser', {
                      configurable: true, enumerable: true, writable: true, value: kaspaBrowserProvider
                    });
                    Object.defineProperty(window, 'kaspabrowserProvider', {
                      configurable: true, enumerable: true, writable: true, value: kaspaBrowserProvider
                    });
                    Object.defineProperty(window, 'kaspa', {
                      configurable: true, enumerable: true, writable: true, value: kaspaBrowserProvider
                    });
                    Object.defineProperty(window, 'kaspaBrowser', {
                      configurable: true, enumerable: true, writable: true, value: browserProvider
                    });
                  } catch (_) {}

                  window.isKasware = true;
                  window.isKaspa = true;

                  const walletNamespace = window.wallet && typeof window.wallet === 'object' ? window.wallet : {};
                  if (!Object.prototype.hasOwnProperty.call(walletNamespace, 'kaspa')) {
                    try {
                      Object.defineProperty(walletNamespace, 'kaspa', {
                        configurable: false, enumerable: true, writable: false, value: browserProvider
                      });
                      if (window.wallet !== walletNamespace) {
                        Object.defineProperty(window, 'wallet', {
                          configurable: true, enumerable: true, writable: false, value: walletNamespace
                        });
                      }
                    } catch (_) {}
                  }
                  const info = Object.freeze({
                    id: 'org.kaspa.browser',
                    name: 'Kazium',
                    icon: 'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAADAAAAAwCAMAAABg3Am1AAAAyVBMVEX////////d/+7u///M7u53zLsiqpmq3cy77t2Z3cxVu6oAmYhEu6ru/+6q3d3d3d27u7uZmZmIiIjMzMxmzLsRqpmqqqpVVVUiIiIREREzMzNmZmYzqpkRmYgzu5kRqohERESIzLuIzMx3iIiIu7vd7u4AmXeI3cy7qqpmu6oAAAB3qplmu7vu7u53d3fM7t1Eu5m73d27zMyZu6pEqpnM3d1EVURVd3fdzMyZu7uZzMyImZlmqqqqu7uZiIhEM0SZiJm73czu3d1in8iTAAAAAXRSTlMAQObYZgAAAzZJREFUSMedlvt/2jgMwGv8aGy5znOQhyFpNofhAYWuvbvda3f7//+oiVJWAulnZfolD+sryYpk5epqSMhert4kpC+Xaf+MIa/JpfrDxMvqiL4FOVpjfPRzorfGxTU6CSR7negbowq0vKFSaPMK8fIyjOIkjlIFIDIj30FGB4nDm/EkL8pJVU1iaWFqZzVANgQ8P6dNPolTEiZVhGFJa29vkWiDM+Jgvnn/IcvYOG9CQlyrbC1kYLvazk+J/f3H9wsLlsW+RH0poKszw4jL0InsA8+7/WShs6Oo8BiPywSgona40C5tzXrE/u522nWCrUrfYPx8Wi+sqDFTAQksF/wcMABTMCTyfk1IBlNzbVoBAEpSKaU19AV4ujq7lCJbRdUOYEtQWCCqzabQ6btWaLWxih6IvYOAKuHW60k+wZCyboE2tkwvuRJCttpaXgc9YBeTjH3cTNI8IqoTlNzoYGd0xGtJGG6InQAzcZ/7uKpI0oQSYEnp7DkKLiRz+rDvg34AfBd/XBESV/e66zS7s3bu9vmYXf9I7AFo4XPhfZlWu0/y8T5bcG4MtyJzxHGAl/I4AEqsfZ77aLzaO1RWaz3LeI07oPaoAg+Afmh8nPhq9QRI0WLTMaM0r4GPjrvih4eHvFylRRHtHrYicAwNK8o1xsPJAMAf8oSQyjc7D7qlm3ruaouGuK7r7QAQPJQRMY+5R4wJR4yADSBgtLR6c9R2h+9AF7+lRAdjX4yx3FDBYDEiwOxWSQjOARL8/gemCtshT93OgwUBTwDjrOYDAPmSknkngnFRPuo53QDqIdCqUUCFHgJISFzdiTZqmg+WuYCMEHDWrAite8DxmcQ7q9Sff63/tpgY2rbYPGlMGCwGOu5JbizwO7MNHaaGSzwH2n/KGMtGvgZgRoHTMIkINTzLbr9URR5SIUY9oEc4DZqlTVn9GyfVV6zH/wg/PTVODlajBf8/KYsiL5vcV/hBekk9J8LHO2NGJEzHVYHFGIhz/T6xiifrJEmq0vs8JltlBvRPgoqq3HtfNMk3nBHDp/fpeFulURruKqw3vN46EAf130BcMnQH9S+f07/wJ3B18b/GEHO6/B2e60RQJhC35AAAAABJRU5ErkJggg==',
                    methods: ['kaspa:requestAccounts', 'kaspa:getAccounts', 'kaspa:getNetwork', 'kaspa:getBalance', 'kaspa:getUtxoEntries', 'kaspa:getPublicKey', 'kaspa:signMessage', 'kaspa:signPskt', 'kaspa:submitTransaction', 'kaspa:disconnect'],
                    uuid: 'UUID_PLACEHOLDER',
                    rdns: 'org.kaspa.browser'
                  });
                  const announce = () => {
                    const detail = Object.freeze({ info, provider: kaspaBrowserProvider });
                    window.dispatchEvent(new CustomEvent('kaspa:provider', { detail }));
                    window.dispatchEvent(new CustomEvent('kaspire:provider', { detail: Object.freeze({ info: { ...info, id: 'kaspire', name: 'Kaspire', rdns: 'io.kaspire' }, provider: kaspireProvider }) }));
                    window.dispatchEvent(new CustomEvent('kasware:provider', { detail: Object.freeze({ info: { ...info, id: 'kasware', name: 'Kasware', rdns: 'com.kasware.wallet' }, provider: window.kasware }) }));
                  };
                  window.addEventListener('kaspa:requestProvider', announce);
                  window.addEventListener('kaspabrowser#requestProvider', announce);
                  window.addEventListener('kaspire:requestProvider', announce);
                  window.addEventListener('kasware:requestProvider', announce);
                  window.addEventListener('kaspa:__sync_SYNC_SECRET_PLACEHOLDER', (ev) => {
                    try {
                      const d = ev && ev.detail ? ev.detail : {};
                      if (Array.isArray(d.accounts)) emit('accountsChanged', d.accounts);
                      if (typeof d.chainId === 'string' && d.chainId) emit('chainChanged', d.chainId);
                    } catch (_) {}
                  });
                  announce();
                  window.dispatchEvent(new Event('kaspabrowser#initialized'));
                  window.dispatchEvent(new Event('kasperia#initialized'));
                  window.dispatchEvent(new Event('kaspire#initialized'));
                  window.dispatchEvent(new Event('kasware#initialized'));
                })();
            """.trimIndent()
                .replace("UUID_PLACEHOLDER", UUID.randomUUID().toString())
                .replace("SYNC_SECRET_PLACEHOLDER", syncSecretFor(webView))

            if (!isInstalled(webView)) {
                try {
                    WebViewCompat.addDocumentStartJavaScript(webView, script, setOf("*"))
                    Log.i(LOG_TAG, "Provider document-start script registered for WebView ${System.identityHashCode(webView)}")
                    markInstalled(webView)
                } catch (error: Throwable) {
                    Log.e(
                        LOG_TAG,
                        "Provider document-start script registration failed for WebView ${System.identityHashCode(webView)}: ${error.javaClass.name}: ${error.message}",
                        error
                    )
                    throw error
                }
            }
            webView.post {
                try {
                    val curUrl = webView.url.orEmpty()
                    if (!com.example.network.KaspaPrivacyEngine.isEssentialAuthOrCaptchaUrl(curUrl)) {
                        webView.evaluateJavascript(script, null)
                    }
                } catch (error: Throwable) {
                    Log.e(
                        LOG_TAG,
                        "Current-page provider injection failed for WebView ${System.identityHashCode(webView)}: ${error.javaClass.name}: ${error.message}",
                        error
                    )
                }
            }
        } catch (error: Throwable) {
            Log.e(LOG_TAG, "Provider installation failed while configuring WebView messaging or script injection", error)
        }
    }

    fun injectProviderScript(webView: WebView) {
        try {
            webView.post {
                try {
                    webView.evaluateJavascript("if (typeof window.kaspabrowser === 'undefined') { window.dispatchEvent(new Event('kaspabrowser#requestProvider')); }", null)
                } catch (_: Throwable) {}
            }
        } catch (_: Throwable) {}
    }

    private fun extractTxJsonString(paramsObject: JSONObject?): String {
        if (paramsObject == null) return ""
        val keys = listOf("txJsonString", "psktTransactionJson", "pskt", "transaction", "txJson", "rawTx", "signedTxJson")
        for (key in keys) {
            if (!paramsObject.has(key) || paramsObject.isNull(key)) continue
            val obj = paramsObject.optJSONObject(key)
            if (obj != null) return obj.toString()
            val str = paramsObject.optString(key, "").trim()
            if (str.isNotBlank() && str != "null") return str
        }
        return ""
    }

    private val REDEEM_SCRIPT_KEYS = listOf(
        "redeemScript", "redeem_script", "redeem", "redeemScriptHex", "redeem_script_hex",
        "witnessScript", "witness_script", "covenantRedeemScript", "covenant_redeem_script"
    )

    private fun firstRedeemString(json: JSONObject?): String {
        if (json == null) return ""
        return REDEEM_SCRIPT_KEYS.mapNotNull { key ->
            json.optString(key, "").takeIf { it.isNotBlank() && it != "null" }
        }.firstOrNull().orEmpty()
    }

    internal fun resolveSignInputsAndRedeemScripts(
        txJson: String,
        rawSignInputs: JSONArray,
        paramsObject: JSONObject?,
        options: JSONObject?,
        walletAddress: String,
        walletPublicKeyHex: String,
        network: String
    ): Pair<JSONArray, String> {
        val txObj = try { JSONObject(txJson) } catch (_: Exception) { null }
        val txRoot = txObj?.optJSONObject("transaction") ?: txObj?.optJSONObject("tx") ?: txObj
        val txInputsArray = txRoot?.optJSONArray("inputs")
        val txUtxosArray = txRoot?.optJSONArray("utxoEntries")
            ?: txRoot?.optJSONArray("utxos")
            ?: txObj?.optJSONArray("utxoEntries")
            ?: txObj?.optJSONArray("utxos")

        var topLevelRedeemScript = firstRedeemString(options)
            .ifBlank { firstRedeemString(paramsObject) }
            .ifBlank { firstRedeemString(txRoot) }
            .ifBlank { firstRedeemString(txObj) }

        val signInputs = JSONArray()
        for (i in 0 until rawSignInputs.length()) {
            val item = rawSignInputs.opt(i)
            val (idx, shType, reqRedeem) = when (item) {
                is JSONObject -> Triple(
                    item.optInt("index", item.optInt("inputIndex", -1)),
                    if (item.has("sighashType")) item.optInt("sighashType", 1) else 1,
                    firstRedeemString(item)
                )
                is Number -> Triple(item.toInt(), 1, "")
                is String -> Triple(item.toIntOrNull() ?: -1, 1, "")
                else -> Triple(-1, 1, "")
            }

            var finalInputRedeem = reqRedeem
            if (finalInputRedeem.isBlank() && idx >= 0) {
                finalInputRedeem = sequenceOf(
                    options?.optJSONArray("redeemScripts")?.optString(idx, ""),
                    paramsObject?.optJSONArray("redeemScripts")?.optString(idx, ""),
                    txRoot?.optJSONArray("redeemScripts")?.optString(idx, ""),
                    txObj?.optJSONArray("redeemScripts")?.optString(idx, ""),
                    options?.optJSONObject("redeemScripts")?.optString(idx.toString(), ""),
                    paramsObject?.optJSONObject("redeemScripts")?.optString(idx.toString(), ""),
                    txRoot?.optJSONObject("redeemScripts")?.optString(idx.toString(), ""),
                    txObj?.optJSONObject("redeemScripts")?.optString(idx.toString(), "")
                ).filterNotNull().firstOrNull { it.isNotBlank() && it != "null" }.orEmpty()
            }

            if (finalInputRedeem.isBlank() && idx >= 0 && txInputsArray != null && idx < txInputsArray.length()) {
                val txIn = txInputsArray.optJSONObject(idx)
                val utxoIn = txIn?.optJSONObject("utxoEntry")
                    ?: txIn?.optJSONObject("utxo_entry")
                    ?: txIn?.optJSONObject("utxo")
                    ?: txIn?.optJSONObject("entry")
                    ?: txUtxosArray?.optJSONObject(idx)
                    ?: txIn

                finalInputRedeem = firstRedeemString(txIn)
                    .ifBlank { firstRedeemString(utxoIn) }
                    .ifBlank { firstRedeemString(txIn?.optJSONObject("covenant")) }
                    .ifBlank { firstRedeemString(utxoIn?.optJSONObject("covenant")) }

                if (finalInputRedeem.isBlank() && utxoIn != null) {
                    val spk = runCatching {
                        KaspaTransactionEngine.KaspaUtxoEntry.fromJson(utxoIn).scriptPublicKey.script
                    }.getOrElse {
                        utxoIn.optJSONObject("scriptPublicKey")?.optString("script", "")
                            ?: utxoIn.optJSONObject("script_public_key")?.optString("script", "")
                            ?: utxoIn.optString("scriptPublicKey", "")
                            ?: utxoIn.optString("script_public_key", "")
                            ?: utxoIn.optString("script", "")
                    }
                    val p2shMatch = Regex("aa20([0-9a-fA-F]{64})87")
                        .matchEntire(spk.replace(" ", "").lowercase())
                        ?.groupValues?.get(1)
                    if (p2shMatch != null && txIn != null) {
                        val outpointRaw = txIn.opt("previousOutpoint")
                            ?: txIn.opt("previous_outpoint")
                            ?: txIn.opt("outpoint")
                            ?: txIn.opt("prevOutpoint")
                            ?: txIn.opt("prev_outpoint")
                        var prevTxId = ""
                        var prevIdx = -1
                        if (outpointRaw is String) {
                            val str = outpointRaw.trim()
                            if (str.contains(":") || str.contains("/")) {
                                val delim = if (str.contains(":")) ":" else "/"
                                prevTxId = str.substringBefore(delim).trim()
                                prevIdx = str.substringAfter(delim).trim().toIntOrNull() ?: -1
                            } else if (str.matches(Regex("(?i)[0-9a-f]{64}"))) {
                                prevTxId = str
                            }
                        }
                        val outpointObj = (outpointRaw as? JSONObject) ?: txIn
                        if (prevTxId.isBlank()) {
                            prevTxId = listOf(
                                "transactionId", "transaction_id", "txId", "tx_id", "txid", "hash", "tx_hash", "id"
                            ).firstNotNullOfOrNull { key ->
                                outpointObj.optString(key, "").takeIf { it.isNotBlank() }
                                    ?: txIn.optString(key, "").takeIf { it.isNotBlank() }
                            }.orEmpty()
                        }
                        if (prevIdx < 0) {
                            prevIdx = listOf(
                                "index", "outputIndex", "output_index", "outpointIndex", "outpoint_index", "vout", "n"
                            ).firstNotNullOfOrNull { key ->
                                outpointObj.optInt(key, -1).takeIf { it >= 0 }
                                    ?: txIn.optInt(key, -1).takeIf { it >= 0 }
                            } ?: 0
                        }
                        finalInputRedeem = kotlinx.coroutines.runBlocking {
                            com.example.network.kaspa.Kcc20NoteScanner.resolveOrReconstructRedeemScript(
                                txId = prevTxId,
                                outputIndex = prevIdx,
                                p2shScriptHash = p2shMatch,
                                walletAddress = walletAddress,
                                walletPublicKeyHex = walletPublicKeyHex,
                                network = network
                            )
                        }.orEmpty()
                    }
                }
            }

            val resolvedInputObj = JSONObject()
                .put("index", idx)
                .put("sighashType", shType)
            if (finalInputRedeem.isNotBlank()) {
                resolvedInputObj.put("redeemScript", finalInputRedeem)
            }
            signInputs.put(resolvedInputObj)
        }
        return Pair(signInputs, topLevelRedeemScript)
    }

    private fun networkId(network: String): String = when {
        network.equals("Kaspa Mainnet", ignoreCase = true) -> "mainnet"
        network.equals("Kaspa Testnet 10", ignoreCase = true) -> "testnet-10"
        network.equals("Kaspa Testnet 11", ignoreCase = true) -> "testnet-11"
        else -> "unsupported"
    }

    private fun normalizeOrigin(value: String): String? {
        val uri = try {
            URI(value)
        } catch (_: Exception) {
            return null
        }
        if (!uri.scheme.equals("https", true) || uri.rawUserInfo != null) return null
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        val port = uri.port
        if (port == 0 || port > 65535 || port < -1) return null
        val normalizedHost = host.lowercase(Locale.ROOT)
        return if (port == -1 || port == 443) "https://$normalizedHost" else "https://$normalizedHost:$port"
    }
}
