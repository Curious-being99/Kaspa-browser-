package com.example.dapp

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.lifecycle.viewModelScope
import com.example.network.SigningAuthorizationManager
import com.example.viewmodel.DecentralViewModel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.web3j.utils.Numeric
import java.math.BigInteger
import java.net.URI
import java.util.Locale
import java.util.concurrent.Executors

internal object EvmDappBridge {
    private const val BRIDGE = "kaspaBrowserEvmBridge"
    private const val PREFS = "evm_dapp_permissions"
    private const val CHAIN_PREFS = "evm_dapp_chains"
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val readMethods = setOf(
        "eth_blockNumber", "eth_getBalance", "eth_getCode", "eth_call",
        "eth_estimateGas", "eth_gasPrice", "eth_maxPriorityFeePerGas",
        "eth_getTransactionCount", "eth_getBlockByNumber", "eth_getBlockByHash",
        "eth_getTransactionByHash", "eth_getTransactionReceipt", "eth_getLogs",
        "eth_feeHistory", "eth_getStorageAt", "eth_chainId", "net_version",
        "web3_clientVersion"
    )

    fun install(context: Context, webView: WebView, viewModel: DecentralViewModel) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        ) return
        try {
            WebViewCompat.addWebMessageListener(webView, BRIDGE, setOf("*")) { view, message, sourceOrigin, isMainFrame, replyProxy ->
                val origin = normalizeOrigin(sourceOrigin.toString())
                if (!isMainFrame || origin == null || origin != normalizeOrigin(view.url.orEmpty())) return@addWebMessageListener
                val request = try {
                    val data = message.data ?: return@addWebMessageListener
                    if (data.length > 512 * 1024) return@addWebMessageListener
                    JSONObject(data)
                } catch (_: Exception) { return@addWebMessageListener }
                val requestId = request.opt("id") ?: JSONObject.NULL
                val method = request.optString("method")
                val params = request.optJSONArray("params") ?: JSONArray()
                val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val connected = prefs.getBoolean(origin, false)
                val account = viewModel.activeAccount.value
                val seedPhrase = account?.seedPhrase.orEmpty()
                val accountId = account?.did?.takeIf { it.isNotBlank() } ?: account?.handle.orEmpty()
                val expectedPub = account?.publicKeyHex?.trim()?.removePrefix("0x")?.removePrefix("0X")?.lowercase().orEmpty()
                fun <T> withVerifiedEvmPassphraseBytes(block: (ByteArray) -> T): T {
                    val verifyAndRun: (ByteArray) -> T = { pBytes ->
                        if (seedPhrase.isNotBlank() && expectedPub.matches(Regex("[0-9a-f]{64}"))) {
                            val derivedIdentity = com.example.network.CryptoUtils.deriveKaspaPublicIdentityBytes(
                                seedPhrase = seedPhrase,
                                prefix = "kaspa",
                                passphraseBytes = pBytes
                            )
                            val matches = derivedIdentity.publicKeyHex.equals(expectedPub, ignoreCase = true)
                            java.util.Arrays.fill(derivedIdentity.publicKeyBytes, 0.toByte())
                            if (!matches) {
                                throw IllegalStateException(
                                    "This wallet uses a BIP-39 passphrase that is not unlocked on this device. Enter it in Wallet -> Manage -> BIP-39 Passphrase."
                                )
                            }
                        }
                        block(pBytes)
                    }
                    return if (accountId.isBlank()) {
                        verifyAndRun(ByteArray(0))
                    } else {
                        EvmPassphraseVault.withDecryptedPassphraseBytes(context, accountId, verifyAndRun)
                    }
                }
                val evmAddressLoad = if (seedPhrase.isBlank()) {
                    Result.success("")
                } else {
                    runCatching {
                        withVerifiedEvmPassphraseBytes { pBytes ->
                            EvmWalletEngine.addressBytes(seedPhrase, pBytes)
                        }
                    }
                }
                val passphraseError = evmAddressLoad.exceptionOrNull()?.message
                    ?: "Saved BIP-39 passphrase is unavailable. Open Wallet -> Manage -> BIP-39 Passphrase."
                val standardMnemonic = runCatching { EvmWalletEngine.isStandardMnemonic(seedPhrase) }.getOrDefault(false)
                val currentEvmAddress = evmAddressLoad.getOrDefault("")
                val legacyPhraseUnconfirmed = seedPhrase.isNotBlank() && !standardMnemonic &&
                    !runCatching {
                        EvmPassphraseVault.isLegacyPhraseConfirmed(context, accountId, currentEvmAddress)
                    }.getOrDefault(false)
                val isLegacyWallet = account != null && com.example.network.CryptoUtils.isLegacyWallet(account)
                val chainPrefs = context.getSharedPreferences(CHAIN_PREFS, Context.MODE_PRIVATE)
                val walletNetworkPrefs = context.getSharedPreferences(EvmWalletEngine.WALLET_NETWORK_PREFS, Context.MODE_PRIVATE)
                val selectedWalletChain = walletNetworkPrefs.getLong(EvmWalletEngine.WALLET_NETWORK_KEY, 202555L)
                val chain = try {
                    EvmWalletEngine.network(chainPrefs.getLong(origin, selectedWalletChain))
                } catch (_: Exception) {
                    EvmWalletEngine.network(selectedWalletChain)
                }

                fun respond(result: Any? = null, code: Int? = null, error: String? = null) {
                    val envelope = JSONObject().put("id", requestId)
                    if (code != null) envelope.put("error", JSONObject().put("code", code).put("message", error ?: "Request rejected"))
                    else envelope.put("result", result ?: JSONObject.NULL)
                    try { replyProxy.postMessage(envelope.toString()) } catch (_: Throwable) {}
                }

                fun rpc(network: EvmWalletEngine.Network, rpcMethod: String, rpcParams: JSONArray): Any? {
                    val response = EvmWalletEngine.rpc(network, rpcMethod, rpcParams)
                    return response.opt("result")
                }

                fun ensureUnlocked(onSuccess: () -> Unit) {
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
                                    respond(code = 4001, error = "Wallet is locked. User cancelled unlock request.")
                                }
                            )
                        }
                    } else {
                        onSuccess()
                    }
                }

                fun requestConnection() {
                    if (isLegacyWallet) {
                        respond(code = 4100, error = "Legacy insecure wallet detected. dApp access is blocked; please migrate to a secure wallet.")
                        return
                    }
                    if (legacyPhraseUnconfirmed) {
                        respond(code = 4100, error = "Review and confirm the derived legacy EVM address in wallet settings before connecting dApps")
                        return
                    }
                    if (evmAddressLoad.isFailure) {
                        respond(code = 4100, error = passphraseError)
                        return
                    }
                    if (seedPhrase.isBlank()) {
                        mainHandler.post {
                            viewModel.dappPromptState.value = com.example.viewmodel.DecentralViewModel.DappPromptState.NoWallet(
                                origin = origin,
                                onOpenWallet = {
                                    viewModel.setTab(com.example.viewmodel.AppTab.KASPA_WALLET)
                                    respond(code = 4100, error = "No active wallet is available")
                                    viewModel.dappPromptState.value = null
                                },
                                onReject = {
                                    respond(code = 4001, error = "User rejected wallet connection")
                                    viewModel.dappPromptState.value = null
                                }
                            )
                        }
                        return
                    }
                    val evmAddress = evmAddressLoad.getOrElse { e ->
                        respond(code = 4100, error = e.message ?: "EVM account derivation failed")
                        return
                    }
                    if (connected) {
                        ensureUnlocked {
                            respond(JSONArray().put(evmAddress))
                        }
                        return
                    }
                    executor.execute {
                        val weiResult = runCatching {
                            val rpcResult = rpc(chain, "eth_getBalance", JSONArray().put(evmAddress).put("latest"))
                            val rawBalance = rpcResult?.takeIf { it != JSONObject.NULL }?.toString()?.trim()
                                ?.takeIf { it.isNotBlank() }
                                ?: throw IllegalStateException("Empty eth_getBalance response")
                            if (rawBalance.startsWith("0x", true)) BigInteger(rawBalance.substring(2), 16)
                            else BigInteger(rawBalance)
                        }
                        val balState = DappBalanceEvaluator.evaluateEvmConnectBalance(
                            weiResult = weiResult,
                            chainName = chain.name,
                            currency = chain.currency
                        )
                        mainHandler.post {
                            viewModel.dappPromptState.value = com.example.viewmodel.DecentralViewModel.DappPromptState.Connect(
                                origin = origin,
                                network = chain.name,
                                accountAddress = evmAddress,
                                accountHandle = account?.handle.orEmpty().ifBlank { "Kaspa EVM Account" },
                                balanceKas = balState.balanceDisplay,
                                insufficientFundsMessage = balState.insufficientFundsMessage,
                                balanceUnavailable = balState.balanceUnavailable,
                                onApprove = {
                                    prefs.edit().putBoolean(origin, true).apply()
                                    viewModel.dappPromptState.value = null
                                    ensureUnlocked {
                                        respond(JSONArray().put(evmAddress))
                                    }
                                },
                                onReject = {
                                    respond(code = 4001, error = "User rejected wallet connection")
                                    viewModel.dappPromptState.value = null
                                }
                            )
                        }
                    }
                }

                when (method) {
                    "eth_requestAccounts" -> requestConnection()
                    "eth_accounts" -> {
                        if (legacyPhraseUnconfirmed) respond(code = 4100, error = "Confirm the legacy EVM address in wallet settings before connecting dApps")
                        else if (evmAddressLoad.isFailure) respond(code = 4100, error = passphraseError)
                        else if (!connected || seedPhrase.isBlank()) respond(JSONArray())
                        else respond(JSONArray().put(currentEvmAddress))
                    }
                    "eth_chainId" -> respond(chain.chainIdHex)
                    "net_version" -> respond(chain.chainId.toString())
                    "wallet_switchEthereumChain" -> {
                        val first = params.optJSONObject(0)
                        val requested = first?.optString("chainId").orEmpty()
                        val target = try { EvmWalletEngine.networkFromHex(requested) } catch (_: Throwable) {
                            respond(code = 4902, error = "Only Kasplex Mainnet and Igra Mainnet are supported")
                            return@addWebMessageListener
                        }
                        mainHandler.post {
                            viewModel.dappPromptState.value = com.example.viewmodel.DecentralViewModel.DappPromptState.SignTransaction(
                                origin = origin,
                                network = target.name,
                                accountAddress = currentEvmAddress,
                                title = "Switch EVM Network",
                                action = "Switch network to ${target.name} (Chain ID: ${target.chainId})",
                                tick = target.currency,
                                amount = "",
                                destination = "",
                                inputsCount = 0,
                                feeKas = "0",
                                totalAmountKas = "",
                                onApprove = {
                                    viewModel.dappPromptState.value = null
                                    chainPrefs.edit().putLong(origin, target.chainId).apply()
                                    walletNetworkPrefs.edit().putLong(EvmWalletEngine.WALLET_NETWORK_KEY, target.chainId).apply()
                                    respond(JSONObject.NULL)
                                    try {
                                        replyProxy.postMessage(JSONObject().put("event", "chainChanged").put("chainId", target.chainIdHex).toString())
                                    } catch (_: Throwable) {}
                                },
                                onReject = {
                                    viewModel.dappPromptState.value = null
                                    respond(code = 4001, error = "User rejected network switch")
                                }
                            )
                        }
                    }
                    "wallet_addEthereumChain" -> {
                        val requested = params.optJSONObject(0)?.optString("chainId").orEmpty()
                        val target = try { EvmWalletEngine.networkFromHex(requested) } catch (_: Throwable) {
                            respond(code = 4902, error = "Custom EVM networks are disabled")
                            return@addWebMessageListener
                        }
                        respond(code = 4902, error = "${target.name} is built in; use wallet_switchEthereumChain")
                    }
                    "personal_sign" -> {
                        if (isLegacyWallet) {
                            respond(code = 4100, error = "Legacy insecure wallet detected. Signing is blocked; migrate to a secure wallet.")
                            return@addWebMessageListener
                        }
                        if (legacyPhraseUnconfirmed) {
                            respond(code = 4100, error = "Confirm the legacy EVM address in wallet settings before signing")
                            return@addWebMessageListener
                        }
                        if (evmAddressLoad.isFailure) {
                            respond(code = 4100, error = passphraseError)
                            return@addWebMessageListener
                        }
                        if (!connected) {
                            respond(code = 4100, error = "Connect this site first")
                            return@addWebMessageListener
                        }
                        val messageHex = params.optString(0)
                        val requestedAddress = params.optString(1).lowercase(Locale.ROOT)
                        val address = evmAddressLoad.getOrElse { e ->
                            respond(code = 4100, error = e.message ?: "EVM account unavailable")
                            return@addWebMessageListener
                        }
                        if (requestedAddress != address.lowercase(Locale.ROOT) || !messageHex.matches(Regex("0x(?:[0-9a-fA-F]{2}){0,8192}"))) {
                            respond(code = -32602, error = "Invalid address or message encoding")
                            return@addWebMessageListener
                        }
                        val messageBytes = try { org.web3j.utils.Numeric.hexStringToByteArray(messageHex) } catch (_: Throwable) {
                            respond(code = -32602, error = "Invalid message encoding")
                            return@addWebMessageListener
                        }
                        val messageText = String(messageBytes, Charsets.UTF_8)
                        mainHandler.post {
                            viewModel.dappPromptState.value = com.example.viewmodel.DecentralViewModel.DappPromptState.SignMessage(
                                origin = origin,
                                network = chain.name,
                                accountAddress = address,
                                message = messageText,
                                onApprove = {
                                    viewModel.dappPromptState.value = null
                                    viewModel.viewModelScope.launch {
                                        try {
                                            val reviewHash = try {
                                                SigningAuthorizationManager.computeEvmMsgReview(
                                                    SigningAuthorizationManager.OP_EVM_PERSONAL_MSG,
                                                    messageBytes,
                                                    chain.chainId,
                                                    address
                                                )
                                            } finally {
                                                messageBytes.fill(0)
                                            }
                                            val ticket = viewModel.authorizeSigningOperation(
                                                uiContext = context,
                                                title = "Sign Personal Message",
                                                subtitle = "Origin: $origin",
                                                opType = SigningAuthorizationManager.OP_EVM_PERSONAL_MSG,
                                                walletIdentity = address,
                                                networkId = SigningAuthorizationManager.canonicalEvmNetworkId(chain.chainId),
                                                reviewHash = reviewHash,
                                                origin = origin
                                            )
                                            executor.execute {
                                                try {
                                                    val sig = withVerifiedEvmPassphraseBytes { pBytes ->
                                                        EvmWalletEngine.signPersonalMessageHex(
                                                            seedPhrase = seedPhrase,
                                                            messageHex = messageHex,
                                                            chainId = chain.chainId,
                                                            authorization = ticket,
                                                            passphraseBytes = pBytes,
                                                            account = account
                                                        )
                                                    }
                                                    mainHandler.post { respond(sig) }
                                                } catch (e: Throwable) {
                                                    mainHandler.post { respond(code = -32603, error = e.message ?: "Signing failed") }
                                                } finally {
                                                    ticket.revokeAndWipe()
                                                }
                                            }
                                        } catch (e: Throwable) {
                                            messageBytes.fill(0)
                                            respond(code = 4001, error = e.message ?: "User rejected message signature")
                                        }
                                    }
                                },
                                onReject = {
                                    messageBytes.fill(0)
                                    viewModel.dappPromptState.value = null
                                    respond(code = 4001, error = "User rejected message signature")
                                }
                            )
                        }
                    }
                    "eth_sign" -> {
                        if (isLegacyWallet) {
                            respond(code = 4100, error = "Legacy insecure wallet detected. Signing is blocked; migrate to a secure wallet.")
                            return@addWebMessageListener
                        }
                        if (legacyPhraseUnconfirmed) {
                            respond(code = 4100, error = "Confirm the legacy EVM address in wallet settings before signing")
                            return@addWebMessageListener
                        }
                        if (evmAddressLoad.isFailure) {
                            respond(code = 4100, error = passphraseError)
                            return@addWebMessageListener
                        }
                        if (!connected) {
                            respond(code = 4100, error = "Connect this site first")
                            return@addWebMessageListener
                        }
                        val requestedAddress = params.optString(0).lowercase(Locale.ROOT)
                        val messageHex = params.optString(1)
                        val address = evmAddressLoad.getOrElse { e ->
                            respond(code = 4100, error = e.message ?: "EVM account unavailable")
                            return@addWebMessageListener
                        }
                        if (requestedAddress != address.lowercase(Locale.ROOT) ||
                            !messageHex.matches(Regex("0x(?:[0-9a-fA-F]{2}){1,8192}"))
                        ) {
                            respond(code = -32602, error = "Invalid address or eth_sign message encoding")
                            return@addWebMessageListener
                        }
                        mainHandler.post {
                            viewModel.dappPromptState.value = com.example.viewmodel.DecentralViewModel.DappPromptState.SignMessage(
                                origin = origin,
                                network = chain.name,
                                accountAddress = address,
                                message = "Raw-hash signature request:\n$messageHex",
                                onApprove = {
                                    viewModel.dappPromptState.value = null
                                    viewModel.viewModelScope.launch {
                                        try {
                                            val msgBytes = Numeric.hexStringToByteArray(messageHex)
                                            val reviewHash = try {
                                                SigningAuthorizationManager.computeEvmMsgReview(
                                                    SigningAuthorizationManager.OP_EVM_ETH_SIGN,
                                                    msgBytes,
                                                    chain.chainId,
                                                    address
                                                )
                                            } finally {
                                                msgBytes.fill(0)
                                            }
                                            val ticket = viewModel.authorizeSigningOperation(
                                                uiContext = context,
                                                title = "eth_sign Message",
                                                subtitle = "Origin: $origin",
                                                opType = SigningAuthorizationManager.OP_EVM_ETH_SIGN,
                                                walletIdentity = address,
                                                networkId = SigningAuthorizationManager.canonicalEvmNetworkId(chain.chainId),
                                                reviewHash = reviewHash,
                                                origin = origin
                                            )
                                            executor.execute {
                                                try {
                                                    val signature = withVerifiedEvmPassphraseBytes { pBytes ->
                                                        EvmWalletEngine.signEthMessage(
                                                            seedPhrase = seedPhrase,
                                                            messageHex = messageHex,
                                                            chainId = chain.chainId,
                                                            authorization = ticket,
                                                            passphraseBytes = pBytes,
                                                            account = account
                                                        )
                                                    }
                                                    mainHandler.post { respond(signature) }
                                                } catch (e: Throwable) {
                                                    mainHandler.post { respond(code = -32603, error = e.message ?: "eth_sign failed") }
                                                } finally {
                                                    ticket.revokeAndWipe()
                                                }
                                            }
                                        } catch (e: Throwable) {
                                            respond(code = 4001, error = e.message ?: "User rejected eth_sign")
                                        }
                                    }
                                },
                                onReject = {
                                    viewModel.dappPromptState.value = null
                                    respond(code = 4001, error = "User rejected eth_sign")
                                }
                            )
                        }
                    }
                    "eth_signTypedData_v4", "eth_signTypedData_v3", "eth_signTypedData" -> {
                        if (isLegacyWallet) {
                            respond(code = 4100, error = "Legacy insecure wallet detected. Signing is blocked; migrate to a secure wallet.")
                            return@addWebMessageListener
                        }
                        if (legacyPhraseUnconfirmed) {
                            respond(code = 4100, error = "Confirm the legacy EVM address in wallet settings before signing")
                            return@addWebMessageListener
                        }
                        if (evmAddressLoad.isFailure) {
                            respond(code = 4100, error = passphraseError)
                            return@addWebMessageListener
                        }
                        if (!connected) {
                            respond(code = 4100, error = "Connect this site first")
                            return@addWebMessageListener
                        }
                        val requestedAddress = params.optString(0).lowercase(Locale.ROOT)
                        val typedData = params.optString(1)
                        if (typedData.isBlank() || typedData.length > 32768) {
                            respond(code = -32602, error = "Typed-data payload is empty or too large")
                            return@addWebMessageListener
                        }
                        val address = evmAddressLoad.getOrElse { e ->
                            respond(code = 4100, error = e.message ?: "EVM account unavailable")
                            return@addWebMessageListener
                        }
                        if (requestedAddress != address.lowercase(Locale.ROOT)) {
                            respond(code = -32602, error = "Requested account does not match the active EVM account")
                            return@addWebMessageListener
                        }
                        val typedObject = try { JSONObject(typedData) } catch (_: Throwable) {
                            respond(code = -32602, error = "Invalid EIP-712 JSON")
                            return@addWebMessageListener
                        }
                        if (method == "eth_signTypedData_v3") {
                            val types = typedObject.optJSONObject("types")
                            var hasArrayField = false
                            if (types != null) {
                                val typeNames = types.keys()
                                while (typeNames.hasNext()) {
                                    val fields = types.optJSONArray(typeNames.next()) ?: continue
                                    for (fieldIndex in 0 until fields.length()) {
                                        val fieldType = fields.optJSONObject(fieldIndex)?.optString("type").orEmpty()
                                        if (fieldType.contains("[")) {
                                            hasArrayField = true
                                            break
                                        }
                                    }
                                    if (hasArrayField) break
                                }
                            }
                            if (hasArrayField) {
                                respond(code = -32602, error = "EIP-712 v3 does not support array fields; use eth_signTypedData_v4")
                                return@addWebMessageListener
                            }
                        }
                        val domainChainId = typedObject.optJSONObject("domain")?.opt("chainId")
                        if (domainChainId != null) {
                            val id = try {
                                val raw = domainChainId.toString()
                                if (raw.startsWith("0x", true)) BigInteger(raw.substring(2), 16).toLong() else BigInteger(raw).toLong()
                            } catch (_: Throwable) {
                                respond(code = -32602, error = "Invalid EIP-712 domain chain ID")
                                return@addWebMessageListener
                            }
                            if (id != chain.chainId) {
                                respond(code = 4901, error = "Typed-data domain chain ID does not match the selected network")
                                return@addWebMessageListener
                            }
                        }
                        mainHandler.post {
                            viewModel.dappPromptState.value = com.example.viewmodel.DecentralViewModel.DappPromptState.SignMessage(
                                origin = origin,
                                network = chain.name,
                                accountAddress = address,
                                message = "EIP-712 Typed Data:\n$typedData",
                                onApprove = {
                                    viewModel.dappPromptState.value = null
                                    viewModel.viewModelScope.launch {
                                        try {
                                            val typedBytes = typedData.toByteArray(Charsets.UTF_8)
                                            val reviewSummary = try {
                                                SigningAuthorizationManager.computeEvmTypedDataReview(
                                                    typedBytes,
                                                    chain.chainId,
                                                    address
                                                )
                                            } finally {
                                                typedBytes.fill(0)
                                            }
                                            val ticket = viewModel.authorizeSigningOperation(
                                                uiContext = context,
                                                title = "Sign Typed Data (EIP-712)",
                                                subtitle = "Origin: $origin",
                                                opType = SigningAuthorizationManager.OP_EVM_TYPED_DATA,
                                                walletIdentity = address,
                                                networkId = SigningAuthorizationManager.canonicalEvmNetworkId(chain.chainId),
                                                reviewHash = reviewSummary.reviewHash,
                                                origin = origin
                                            )
                                            executor.execute {
                                                try {
                                                    val signature = withVerifiedEvmPassphraseBytes { pBytes ->
                                                        EvmWalletEngine.signTypedData(
                                                            seedPhrase = seedPhrase,
                                                            typedDataJson = typedData,
                                                            chainId = chain.chainId,
                                                            authorization = ticket,
                                                            passphraseBytes = pBytes,
                                                            account = account
                                                        )
                                                    }
                                                    mainHandler.post { respond(signature) }
                                                } catch (e: Throwable) {
                                                    mainHandler.post { respond(code = -32603, error = e.message ?: "Typed-data signing failed") }
                                                } finally {
                                                    ticket.revokeAndWipe()
                                                }
                                            }
                                        } catch (e: Throwable) {
                                            respond(code = 4001, error = e.message ?: "User rejected typed-data signature")
                                        }
                                    }
                                },
                                onReject = {
                                    viewModel.dappPromptState.value = null
                                    respond(code = 4001, error = "User rejected typed-data signature")
                                }
                            )
                        }
                    }
                    "eth_sendTransaction", "eth_signTransaction" -> {
                        if (isLegacyWallet) {
                            respond(code = 4100, error = "Legacy insecure wallet detected. Transactions are blocked; migrate to a secure wallet.")
                            return@addWebMessageListener
                        }
                        if (legacyPhraseUnconfirmed) {
                            respond(code = 4100, error = "Confirm the legacy EVM address in wallet settings before signing")
                            return@addWebMessageListener
                        }
                        if (evmAddressLoad.isFailure) {
                            respond(code = 4100, error = passphraseError)
                            return@addWebMessageListener
                        }
                        if (!connected) {
                            respond(code = 4100, error = "Connect this site first")
                            return@addWebMessageListener
                        }
                        val txInput = params.optJSONObject(0)
                        if (txInput == null) {
                            respond(code = -32602, error = "Transaction object is required")
                            return@addWebMessageListener
                        }
                        if (!txInput.optString("to").matches(Regex("0x[0-9a-fA-F]{40}"))) {
                            respond(code = -32602, error = "Contract creation and invalid destination addresses are not supported")
                            return@addWebMessageListener
                        }
                        fun hasField(obj: JSONObject, key: String): Boolean =
                            obj.has(key) && !obj.isNull(key) && obj.optString(key).trim().isNotEmpty()
                        fun rpcHex(rpcMethod: String, rpcParams: JSONArray): String {
                            val raw = rpc(chain, rpcMethod, rpcParams)
                            return raw?.takeIf { it != JSONObject.NULL }?.toString()?.trim()
                                ?.takeIf { it.isNotBlank() }
                                ?: throw IllegalStateException("Empty $rpcMethod response")
                        }
                        val has1559Fee = hasField(txInput, "maxFeePerGas") || hasField(txInput, "maxPriorityFeePerGas")
                        val hasBoth1559Fees = hasField(txInput, "maxFeePerGas") && hasField(txInput, "maxPriorityFeePerGas")
                        val requestedType = if (hasField(txInput, "type")) txInput.optString("type").trim().lowercase(Locale.ROOT) else ""
                        if (requestedType.isNotBlank() && requestedType !in setOf("0x0", "0", "0x2", "2")) {
                            respond(code = -32602, error = "Only legacy type-0 and EIP-1559 type-2 transactions are supported")
                            return@addWebMessageListener
                        }
                        if (has1559Fee && !hasBoth1559Fees) {
                            respond(code = -32602, error = "EIP-1559 transactions require both maxFeePerGas and maxPriorityFeePerGas")
                            return@addWebMessageListener
                        }
                        if (requestedType in setOf("0x2", "2") && !hasBoth1559Fees) {
                            respond(code = -32602, error = "Type-2 transactions must include both EIP-1559 fee fields")
                            return@addWebMessageListener
                        }
                        if (has1559Fee && requestedType in setOf("0x0", "0")) {
                            respond(code = -32602, error = "Legacy type-0 transactions cannot include EIP-1559 fee fields")
                            return@addWebMessageListener
                        }
                        executor.execute {
                            try {
                                val address = evmAddressLoad.getOrThrow()
                                val tx = JSONObject(txInput.toString())
                                listOf("nonce", "gas", "gasLimit", "gasPrice", "maxFeePerGas", "maxPriorityFeePerGas", "value", "type", "chainId", "data", "input")
                                    .forEach { key ->
                                        if (tx.has(key) && (tx.isNull(key) || tx.optString(key).isBlank())) {
                                            tx.remove(key)
                                        }
                                    }
                                val from = if (hasField(tx, "from")) tx.optString("from", address).lowercase(Locale.ROOT) else address.lowercase(Locale.ROOT)
                                require(from == address.lowercase(Locale.ROOT)) { "Transaction sender does not match the active EVM account" }
                                if (hasField(tx, "chainId")) {
                                    val requestedChain = tx.optString("chainId").trim()
                                    val txChain = if (requestedChain.startsWith("0x", true)) {
                                        BigInteger(requestedChain.substring(2), 16).toLong()
                                    } else {
                                        requestedChain.toLong()
                                    }
                                    require(txChain == chain.chainId) { "Transaction chain ID does not match the selected network" }
                                }
                                tx.put("from", address)
                                if (!hasField(tx, "nonce")) tx.put("nonce", rpcHex("eth_getTransactionCount", JSONArray().put(address).put("pending")))
                                if (!hasField(tx, "gas") && !hasField(tx, "gasLimit")) tx.put("gas", rpcHex("eth_estimateGas", JSONArray().put(tx).put("latest")))
                                if (!hasField(tx, "gas") && hasField(tx, "gasLimit")) tx.put("gas", tx.get("gasLimit"))
                                if (!has1559Fee && !hasField(tx, "gasPrice")) tx.put("gasPrice", rpcHex("eth_gasPrice", JSONArray()))
                                val gas = tx.optString("gas", tx.optString("gasLimit", "unknown"))
                                val value = if (hasField(tx, "value")) tx.optString("value") else "0x0"
                                val to = tx.optString("to", "")
                                val feePerGas = if (has1559Fee) tx.optString("maxFeePerGas") else tx.optString("gasPrice")
                                val feeLabel = if (has1559Fee) "Max fee per gas (wei)" else "Gas price (wei)"
                                fun quantity(raw: String): BigInteger {
                                    val trimmed = raw.trim()
                                    return if (trimmed.startsWith("0x", true)) BigInteger(trimmed.substring(2), 16) else BigInteger(trimmed)
                                }
                                val maximumFeeAmount = runCatching { quantity(gas) * quantity(feePerGas) }.getOrNull()
                                val maximumFee = maximumFeeAmount?.toString() ?: "Unavailable"
                                val txValue = runCatching { quantity(value) }.getOrElse {
                                    mainHandler.post { respond(code = -32602, error = "Invalid transaction value") }
                                    return@execute
                                }
                                val nativeBalance = try {
                                    quantity(rpcHex("eth_getBalance", JSONArray().put(address).put("pending")))
                                } catch (e: Throwable) {
                                    mainHandler.post { respond(code = -32603, error = "Could not verify ${chain.currency} balance for network fees: ${e.message ?: "RPC request failed"}") }
                                    return@execute
                                }
                                val requiredMaximum = maximumFeeAmount?.add(txValue)
                                if (requiredMaximum == null) {
                                    mainHandler.post { respond(code = -32602, error = "Unable to calculate the maximum transaction cost") }
                                    return@execute
                                }
                                if (nativeBalance < requiredMaximum) {
                                    val balanceNative = java.math.BigDecimal(nativeBalance).movePointLeft(18).stripTrailingZeros().toPlainString()
                                    val requiredNative = java.math.BigDecimal(requiredMaximum).movePointLeft(18).stripTrailingZeros().toPlainString()
                                    mainHandler.post {
                                        respond(code = -32000, error = "Insufficient ${chain.currency} on ${chain.name}. Balance: $balanceNative ${chain.currency}; maximum required including value and network fee: $requiredNative ${chain.currency}. Fund this network's native gas token before retrying.")
                                    }
                                    return@execute
                                }
                                mainHandler.post {
                                    val valNative = java.math.BigDecimal(txValue).movePointLeft(18).stripTrailingZeros().toPlainString()
                                    viewModel.dappPromptState.value = com.example.viewmodel.DecentralViewModel.DappPromptState.SignTransaction(
                                        origin = origin,
                                        network = chain.name,
                                        accountAddress = address,
                                        title = if (method == "eth_signTransaction") "Sign EVM Transaction" else "Send EVM Transaction",
                                        action = "EVM Contract / Transfer (${chain.name})",
                                        tick = chain.currency,
                                        amount = valNative,
                                        destination = to,
                                        inputsCount = 1,
                                        feeKas = "$maximumFee wei",
                                        totalAmountKas = "$valNative ${chain.currency}",
                                        walletBalanceKas = DappBalanceEvaluator.formatWei(nativeBalance, chain.currency),
                                        onApprove = {
                                            viewModel.dappPromptState.value = null
                                            viewModel.viewModelScope.launch {
                                                try {
                                                    val rawTx = EvmWalletEngine.prepareTransaction(address, chain, tx)
                                                    val reviewSummary = SigningAuthorizationManager.computeEvmTxReview(
                                                        rawTx = rawTx,
                                                        chainId = chain.chainId,
                                                        fromAddress = address
                                                    )
                                                    val ticket = viewModel.authorizeSigningOperation(
                                                        uiContext = context,
                                                        title = if (method == "eth_signTransaction") "Sign EVM Transaction" else "Send EVM Transaction",
                                                        subtitle = "Origin: $origin",
                                                        opType = SigningAuthorizationManager.OP_EVM_TX,
                                                        walletIdentity = address,
                                                        networkId = SigningAuthorizationManager.canonicalEvmNetworkId(chain.chainId),
                                                        reviewHash = reviewSummary.reviewHash,
                                                        origin = origin
                                                    )
                                                    executor.execute {
                                                        try {
                                                            val raw = withVerifiedEvmPassphraseBytes { pBytes ->
                                                                EvmWalletEngine.signPreparedTransaction(
                                                                    seedPhrase = seedPhrase,
                                                                    network = chain,
                                                                    rawTx = rawTx,
                                                                    expectedSenderAddress = address,
                                                                    authorization = ticket,
                                                                    passphraseBytes = pBytes,
                                                                    account = account
                                                                )
                                                            }
                                                            if (method == "eth_signTransaction") {
                                                                mainHandler.post { respond(raw) }
                                                            } else {
                                                                val hash = rpc(chain, "eth_sendRawTransaction", JSONArray().put(raw))
                                                                mainHandler.post {
                                                                    viewModel.triggerPostSwapRefresh()
                                                                    respond(hash)
                                                                }
                                                            }
                                                        } catch (e: Throwable) {
                                                            mainHandler.post { respond(code = -32603, error = e.message ?: "Transaction signing or submission failed") }
                                                        } finally {
                                                            ticket.revokeAndWipe()
                                                        }
                                                    }
                                                } catch (e: Throwable) {
                                                    respond(code = 4001, error = e.message ?: "User rejected transaction")
                                                }
                                            }
                                        },
                                        onReject = {
                                            viewModel.dappPromptState.value = null
                                            respond(code = 4001, error = "User rejected transaction")
                                        }
                                    )
                                }
                            } catch (e: Throwable) {
                                mainHandler.post { respond(code = -32602, error = e.message ?: "Transaction preparation failed") }
                            }
                        }
                    }
                    "eth_sendRawTransaction" ->
                        respond(code = 4200, error = "Raw transaction submission is disabled; use the wallet-approved transaction flow")
                    else -> {
                        if (method !in readMethods) {
                            respond(code = -32601, error = "Unsupported EVM provider method")
                            return@addWebMessageListener
                        }
                        executor.execute {
                            try { val result = rpc(chain, method, params); mainHandler.post { respond(result) } }
                            catch (e: Throwable) { mainHandler.post { respond(code = -32603, error = e.message ?: "EVM RPC request failed") } }
                        }
                    }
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
                  if (window.__kaspaBrowserEthereumInstalled) return;
                  window.__kaspaBrowserEthereumInstalled = true;
                  const pending = new Map();
                  const listeners = new Map();
                  let nextId = 1;
                  let currentChainId = null;
                  let currentAccounts = [];
                  const channel = window.$BRIDGE;
                  if (!channel || typeof channel.postMessage !== 'function') return;
                  const emit = (name, value) => window.dispatchEvent(new CustomEvent(name, { detail: value }));
                  channel.addEventListener('message', event => {
                    let response;
                    try { response = JSON.parse(event.data); } catch (_) { return; }
                    if (response.event === 'chainChanged') {
                      currentChainId = response.chainId;
                      emit('chainChanged', currentChainId);
                      return;
                    }
                    const entry = pending.get(String(response.id));
                    if (!entry) return;
                    pending.delete(String(response.id));
                    if (response.error) {
                      const error = new Error(response.error.message || 'Wallet request failed');
                      error.code = response.error.code;
                      entry.reject(error);
                    } else {
                      if (entry.method === 'wallet_switchEthereumChain') {
                        currentChainId = entry.chainId;
                        emit('chainChanged', currentChainId);
                      }
                      if (entry.method === 'eth_requestAccounts' || entry.method === 'eth_accounts') {
                        currentAccounts = Array.isArray(response.result) ? response.result : [];
                        emit('accountsChanged', currentAccounts);
                      }
                      if (entry.method === 'eth_chainId') currentChainId = response.result;
                      if (entry.method === 'eth_requestAccounts') {
                        if (currentChainId) emit('connect', {chainId: currentChainId});
                        else request({method: 'eth_chainId'}).then(chainId => {
                          currentChainId = chainId;
                          emit('connect', {chainId});
                        }).catch(() => {});
                      }
                      entry.resolve(response.result);
                    }
                  });
                  const request = ({method, params = []}) => new Promise((resolve, reject) => {
                    const id = String(nextId++);
                    const entry = {resolve, reject, method};
                    if (method === 'wallet_switchEthereumChain' && params[0]) entry.chainId = params[0].chainId;
                    pending.set(id, entry);
                    try { channel.postMessage(JSON.stringify({id, method, params})); }
                    catch (error) { pending.delete(id); reject(error); }
                  });
                  const ethereum = {
                    isKaspaBrowser: true,
                    isKaspire: true,
                    isKasware: true,
                    isMetaMask: false,
                    request,
                    enable: () => request({method: 'eth_requestAccounts'}),
                    sendAsync: (payload, callback) => request(payload).then(result => callback(null, {id: payload.id, jsonrpc: '2.0', result})).catch(error => callback(error, null)),
                    send: (methodOrPayload, params) => typeof methodOrPayload === 'string' ? request({method: methodOrPayload, params: params || []}) : request(methodOrPayload),
                    on: (event, listener) => {
                      if (typeof listener !== 'function') return ethereum;
                      const wrapped = e => listener(e.detail);
                      if (!listeners.has(event)) listeners.set(event, new Map());
                      listeners.get(event).set(listener, wrapped);
                      window.addEventListener(event, wrapped);
                      return ethereum;
                    },
                    removeListener: (event, listener) => {
                      const group = listeners.get(event);
                      const wrapped = group && group.get(listener);
                      if (wrapped) {
                        window.removeEventListener(event, wrapped);
                        group.delete(listener);
                      }
                      return ethereum;
                    },
                    off: (event, listener) => ethereum.removeListener(event, listener)
                  };
                  Object.defineProperties(ethereum, {
                    selectedAddress: { enumerable: true, get: () => currentAccounts[0] || null },
                    chainId: { enumerable: true, get: () => currentChainId },
                    networkVersion: { enumerable: true, get: () => currentChainId ? String(parseInt(currentChainId, 16)) : null }
                  });
                  Object.defineProperty(window, 'kaspaBrowser', {configurable: false, enumerable: true, writable: false, value: ethereum});
                  Object.defineProperty(window, 'ethereum', {configurable: false, enumerable: true, writable: false, value: ethereum});
                  const providerInfo = Object.freeze({
                    uuid: 'UUID_PLACEHOLDER',
                    name: 'Kazium',
                    icon: "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAADAAAAAwCAMAAABg3Am1AAAAyVBMVEX////////d/+7u///M7u53zLsiqpmq3cy77t2Z3cxVu6oAmYhEu6ru/+6q3d3d3d27u7uZmZmIiIjMzMxmzLsRqpmqqqpVVVUiIiIREREzMzNmZmYzqpkRmYgzu5kRqohERESIzLuIzMx3iIiIu7vd7u4AmXeI3cy7qqpmu6oAAAB3qplmu7vu7u53d3fM7t1Eu5m73d27zMyZu6pEqpnM3d1EVURVd3fdzMyZu7uZzMyImZlmqqqqu7uZiIhEM0SZiJm73czu3d1in8iTAAAAAXRSTlMAQObYZgAAAzZJREFUSMedlvt/2jgMwGv8aGy5znOQhyFpNofhAYWuvbvda3f7//+oiVJWAulnZfolD+sryYpk5epqSMhert4kpC+Xaf+MIa/JpfrDxMvqiL4FOVpjfPRzorfGxTU6CSR7negbowq0vKFSaPMK8fIyjOIkjlIFIDIj30FGB4nDm/EkL8pJVU1iaWFqZzVANgQ8P6dNPolTEiZVhGFJa29vkWiDM+Jgvnn/IcvYOG9CQlyrbC1kYLvazk+J/f3H9wsLlsW+RH0poKszw4jL0InsA8+7/WShs6Oo8BiPywSgona40C5tzXrE/u522nWCrUrfYPx8Wi+sqDFTAQksF/wcMABTMCTyfk1IBlNzbVoBAEpSKaU19AV4ujq7lCJbRdUOYEtQWCCqzabQ6btWaLWxih6IvYOAKuHW60k+wZCyboE2tkwvuRJCttpaXgc9YBeTjH3cTNI8IqoTlNzoYGd0xGtJGG6InQAzcZ/7uKpI0oQSYEnp7DkKLiRz+rDvg34AfBd/XBESV/e66zS7s3bu9vmYXf9I7AFo4XPhfZlWu0/y8T5bcG4MtyJzxHGAl/I4AEqsfZ77aLzaO1RWaz3LeI07oPaoAg+Afmh8nPhq9QRI0WLTMaM0r4GPjrvih4eHvFylRRHtHrYicAwNK8o1xsPJAMAf8oSQyjc7D7qlm3ruaouGuK7r7QAQPJQRMY+5R4wJR4yADSBgtLR6c9R2h+9AF7+lRAdjX4yx3FDBYDEiwOxWSQjOARL8/gemCtshT93OgwUBTwDjrOYDAPmSknkngnFRPuo53QDqIdCqUUCFHgJISFzdiTZqmg+WuYCMEHDWrAite8DxmcQ7q9Sff63/tpgY2rbYPGlMGCwGOu5JbizwO7MNHaaGSzwH2n/KGMtGvgZgRoHTMIkINTzLbr9URR5SIUY9oEc4DZqlTVn9GyfVV6zH/wg/PTVODlajBf8/KYsiL5vcV/hBekk9J8LHO2NGJEzHVYHFGIhz/T6xiifrJEmq0vs8JltlBvRPgoqq3HtfNMk3nBHDp/fpeFulURruKqw3vN46EAf130BcMnQH9S+f07/wJ3B18b/GEHO6/B2e60RQJhC35AAAAABJRU5ErkJggg==",
                    rdns: 'xyz.kaspabrowser'
                  });
                  const announceProvider = () => window.dispatchEvent(new CustomEvent('eip6963:announceProvider', {
                    detail: Object.freeze({info: providerInfo, provider: ethereum})
                  }));
                  window.addEventListener('eip6963:requestProvider', announceProvider);
                  announceProvider();
                  request({method: 'eth_chainId'}).catch(() => {});
                  window.dispatchEvent(new Event('ethereum#initialized'));
                })();
            """.trimIndent().replace("UUID_PLACEHOLDER", java.util.UUID.randomUUID().toString())
            WebViewCompat.addDocumentStartJavaScript(webView, script, setOf("*"))
        } catch (_: Throwable) {
            // EVM provider stays unavailable if secure WebView messaging is unsupported.
        }
    }

    private fun normalizeOrigin(value: String): String? {
        val uri = try { URI(value) } catch (_: Exception) { return null }
        if (!uri.scheme.equals("https", true) || uri.rawUserInfo != null) return null
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        if (uri.port == 0 || uri.port > 65535 || uri.port < -1) return null
        return if (uri.port == -1 || uri.port == 443) "https://${host.lowercase(Locale.ROOT)}"
        else "https://${host.lowercase(Locale.ROOT)}:${uri.port}"
    }
}
