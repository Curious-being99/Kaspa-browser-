package com.example.network

import java.security.MessageDigest

object CryptoUtils {

    private var isNativeLoaded = false
    private var isSignerNativeLoaded = false

    init {
        try {
            System.loadLibrary("kaspasearch")
            isNativeLoaded = true
        } catch (_: Throwable) {
            isNativeLoaded = false
        }
        isSignerNativeLoaded = NativeWalletSignerLibrary.isLoaded
    }

    @JvmStatic
    private external fun nativeDeriveKaspaPublicIdentity(
        mnemonicBytes: ByteArray,
        passphraseBytes: ByteArray,
        prefix: String?
    ): String

    @JvmStatic
    private external fun nativeGenerateKaspaZkProof(
        mnemonicBytes: ByteArray,
        passphraseBytes: ByteArray,
        customHandle: String?,
        prefix: String?,
        timestampMs: Long
    ): String

    @JvmStatic
    private external fun nativeOpenKaspaSigningSession(
        mnemonicBytes: ByteArray,
        passphraseBytes: ByteArray,
        prefix: String?,
        expectedPubkeyHex: String?
    ): String

    @JvmStatic
    private external fun nativeKaspaSignSighash(
        handle: Long,
        sighash32: ByteArray
    ): String

    @JvmStatic
    private external fun nativeKaspaSignPersonalMessage(
        handle: Long,
        messageBytes: ByteArray
    ): String

    @JvmStatic
    private external fun nativeComputeKaspaTxReviewHash(
        txJsonUtf8: ByteArray,
        signInputsJsonUtf8: ByteArray
    ): ByteArray

    @JvmStatic
    private external fun nativeComputeKaspaPersonalMessageReviewHash(
        messageBytes: ByteArray
    ): ByteArray

    @JvmStatic
    private external fun nativeKaspaSignTransactionAuthorized(
        handle: Long,
        ticket: String,
        networkId: String,
        txJsonUtf8: ByteArray,
        signInputsJsonUtf8: ByteArray
    ): String

    @JvmStatic
    private external fun nativeKaspaSignPersonalMessageAuthorized(
        handle: Long,
        ticket: String,
        networkId: String,
        messageBytes: ByteArray
    ): String

    @JvmStatic
    private external fun nativeCloseSigningSession(
        handle: Long
    ): Boolean

    internal fun isNativeSignerLoaded(): Boolean = isSignerNativeLoaded

    fun computeKaspaTxReviewHash(txJson: String, signInputsJson: String = "[]"): ByteArray {
        NativeWalletSignerLibrary.requireLoaded("Kaspa transaction review hash")
        val txBytes = txJson.toByteArray(Charsets.UTF_8)
        val signInputsBytes = signInputsJson.toByteArray(Charsets.UTF_8)
        try {
            val reviewHash = nativeComputeKaspaTxReviewHash(txBytes, signInputsBytes)
            computeKaspaV1BudgetFingerprint(txJson)?.let { budgetDigest ->
                SigningAuthorizationManager.recordKaspaV1BudgetBinding(reviewHash, budgetDigest)
            }
            return reviewHash
        } finally {
            txBytes.fill(0)
            signInputsBytes.fill(0)
        }
    }

    private fun computeKaspaV1BudgetFingerprint(txJson: String): String? {
        val obj = runCatching { org.json.JSONObject(txJson) }.getOrNull() ?: return null
        val txRoot = obj.optJSONObject("transaction") ?: obj.optJSONObject("tx") ?: obj
        val version = txRoot.optInt("version", 0)
        val inputs = txRoot.optJSONArray("inputs") ?: return null
        var hasBudget = false
        val sb = StringBuilder().append("v=").append(version).append('|')
        for (i in 0 until inputs.length()) {
            val inp = inputs.optJSONObject(i) ?: continue
            val budget = inp.optInt("computeBudget", inp.optInt("compute_budget", 0))
            if (budget > 0) hasBudget = true
            sb.append(i).append(':').append(budget).append(';')
        }
        if (version < 1 && !hasBudget) return null
        return sha256(sb.toString())
    }

    private fun verifyKaspaInputOwnershipAndRedeemScripts(
        txJson: String,
        signInputsJson: String,
        signerPubHex: String
    ) {
        val txObj = runCatching { org.json.JSONObject(txJson) }.getOrNull() ?: return
        val txRoot = txObj.optJSONObject("transaction") ?: txObj.optJSONObject("tx") ?: txObj
        val inputs = txRoot.optJSONArray("inputs") ?: return
        val signArr = runCatching { org.json.JSONArray(signInputsJson) }.getOrNull() ?: return
        val p2pkRegex = Regex("^20([0-9a-f]{64})ac$")
        val p2shRegex = Regex("^aa20([0-9a-f]{64})87$")
        val normalizedSignerPub = signerPubHex.trim().lowercase()
        for (i in 0 until signArr.length()) {
            val req = signArr.optJSONObject(i)
            val inputIdx = if (req != null) req.optInt("index", req.optInt("inputIndex", -1)) else signArr.optInt(i, -1)
            if (inputIdx !in 0 until inputs.length()) continue
            val inpObj = inputs.optJSONObject(inputIdx) ?: continue
            val utxoObj = inpObj.optJSONObject("utxoEntry")
                ?: inpObj.optJSONObject("utxo_entry")
                ?: continue
            val spkObj = utxoObj.optJSONObject("scriptPublicKey")
                ?: utxoObj.optJSONObject("script_public_key")
                ?: continue
            val scriptHex = spkObj.optString("script", "").replace(" ", "").lowercase()

            val isDappSigning = req?.optBoolean("isDappSigning", req.optBoolean("is_dapp_signing", false)) ?: false
            val p2pkMatch = p2pkRegex.matchEntire(scriptHex)
            if (!isDappSigning && p2pkMatch != null && p2pkMatch.groupValues[1] != normalizedSignerPub) {
                throw IllegalStateException("Input P2PK script does not belong to active wallet public key")
            }

            val redeemHex = (
                req?.optString("redeemScript", "")?.takeIf { it.isNotBlank() }
                    ?: req?.optString("redeem_script", "")?.takeIf { it.isNotBlank() }
                )?.trim()?.lowercase() ?: continue
            val match = p2shRegex.matchEntire(scriptHex) ?: continue
            val expectedHashHex = match.groupValues[1]
            require(redeemHex.length % 2 == 0 && redeemHex.matches(Regex("[0-9a-f]+"))) {
                "Malformed P2SH redeemScript"
            }
            val actualHashHex = blake2b256(hexToBytes(redeemHex)).joinToString("") { "%02x".format(it) }
            if (actualHashHex != expectedHashHex) {
                throw IllegalStateException("Redeem script does not match P2SH scriptPublicKey")
            }
        }
    }

    fun computeKaspaPersonalMessageReviewHash(messageBytes: ByteArray): ByteArray {
        NativeWalletSignerLibrary.requireLoaded("Kaspa personal message review hash")
        return nativeComputeKaspaPersonalMessageReviewHash(messageBytes)
    }

    @JvmStatic
    private external fun nativeSha256(input: String): String

    @JvmStatic
    private external fun nativeSha256Raw(input: ByteArray): ByteArray

    @JvmStatic
    private external fun nativeSha256Bytes(input: ByteArray): String

    @JvmStatic
    private external fun nativeHexToBytes(hex: String): ByteArray

    @JvmStatic
    private external fun nativeGenerateCid(content: String): String

    private val client: okhttp3.OkHttpClient by lazy {
        CronetClientFactory.buildClient(
            okhttp3.OkHttpClient.Builder()
                .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
        )
    }

    private const val KASPA_CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"

    fun sha256(input: String): String {
        if (isNativeLoaded) {
            try {
                return nativeSha256(input)
            } catch (_: Throwable) {}
        }
        val digest = MessageDigest.getInstance("SHA-256")
        val hashBytes = digest.digest(input.toByteArray(Charsets.UTF_8))
        return hashBytes.joinToString("") { "%02x".format(it) }
    }

    fun sha256Raw(input: ByteArray): ByteArray {
        if (isNativeLoaded) {
            try {
                return nativeSha256Raw(input)
            } catch (_: Throwable) {}
        }
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(input)
    }

    fun sha256Bytes(input: ByteArray): String {
        if (isNativeLoaded) {
            try {
                return nativeSha256Bytes(input)
            } catch (_: Throwable) {}
        }
        val digest = MessageDigest.getInstance("SHA-256")
        val hashBytes = digest.digest(input)
        return hashBytes.joinToString("") { "%02x".format(it) }
    }

    fun bytesToHex(bytes: ByteArray): String {
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun hexToBytes(hex: String): ByteArray {
        if (isNativeLoaded) {
            try {
                return nativeHexToBytes(hex)
            } catch (_: Throwable) {}
        }
        var cleanHex = hex.replace(" ", "").replace("0x", "").lowercase()
        if (cleanHex.isEmpty()) return ByteArray(0)
        if (cleanHex.length % 2 != 0) {
            cleanHex = "0$cleanHex"
        }
        val len = cleanHex.length
        val data = ByteArray(len / 2)
        var i = 0
        while (i < len - 1) {
            val d1 = Character.digit(cleanHex[i], 16)
            val d2 = Character.digit(cleanHex[i + 1], 16)
            if (d1 == -1 || d2 == -1) break
            data[i / 2] = ((d1 shl 4) + d2).toByte()
            i += 2
        }
        return data
    }

    // Real Kaspa CashAddr polymod & bit conversion implementation
    fun kaspaPolymod(prefix: String, payload: ByteArray): Long {
        var c = 1L
        for (ch in prefix) {
            val d = ch.code and 0x1f
            val c0 = (c ushr 35).toInt()
            c = ((c and 0x07FFFFFFFFL) shl 5) xor d.toLong()
            if ((c0 and 0x01) != 0) c = c xor 0x98f2bc8e61L
            if ((c0 and 0x02) != 0) c = c xor 0x79b76d99e2L
            if ((c0 and 0x04) != 0) c = c xor 0xf33e5fb3c4L
            if ((c0 and 0x08) != 0) c = c xor 0xae2eabe2a8L
            if ((c0 and 0x10) != 0) c = c xor 0x1e4f43e470L
        }
        // Separator 0
        val c0 = (c ushr 35).toInt()
        c = ((c and 0x07FFFFFFFFL) shl 5) xor 0L
        if ((c0 and 0x01) != 0) c = c xor 0x98f2bc8e61L
        if ((c0 and 0x02) != 0) c = c xor 0x79b76d99e2L
        if ((c0 and 0x04) != 0) c = c xor 0xf33e5fb3c4L
        if ((c0 and 0x08) != 0) c = c xor 0xae2eabe2a8L
        if ((c0 and 0x10) != 0) c = c xor 0x1e4f43e470L

        for (b in payload) {
            val d = b.toLong() and 0x1fL
            val c0_ = (c ushr 35).toInt()
            c = ((c and 0x07FFFFFFFFL) shl 5) xor d
            if ((c0_ and 0x01) != 0) c = c xor 0x98f2bc8e61L
            if ((c0_ and 0x02) != 0) c = c xor 0x79b76d99e2L
            if ((c0_ and 0x04) != 0) c = c xor 0xf33e5fb3c4L
            if ((c0_ and 0x08) != 0) c = c xor 0xae2eabe2a8L
            if ((c0_ and 0x10) != 0) c = c xor 0x1e4f43e470L
        }
        return c xor 1L
    }

    private fun convertBits(data: ByteArray, fromBits: Int, toBits: Int, pad: Boolean): ByteArray {
        var acc = 0
        var bits = 0
        val out = mutableListOf<Byte>()
        val maxv = (1 shl toBits) - 1
        for (value in data) {
            val b = value.toInt() and 0xff
            acc = (acc shl fromBits) or b
            bits += fromBits
            while (bits >= toBits) {
                bits -= toBits
                out.add(((acc ushr bits) and maxv).toByte())
            }
        }
        if (pad) {
            if (bits > 0) {
                out.add(((acc shl (toBits - bits)) and maxv).toByte())
            }
        }
        return out.toByteArray()
    }

    fun encodeKaspaAddress(payload32Bytes: ByteArray, version: Byte = 0x00, prefix: String = "kaspa"): String {
        val versionAndPayload = ByteArray(1 + payload32Bytes.size)
        versionAndPayload[0] = version
        System.arraycopy(payload32Bytes, 0, versionAndPayload, 1, payload32Bytes.size)

        val payload5Bits = convertBits(versionAndPayload, 8, 5, true)
        val payloadWithZeroChecksum = ByteArray(payload5Bits.size + 8)
        System.arraycopy(payload5Bits, 0, payloadWithZeroChecksum, 0, payload5Bits.size)

        val checksum = kaspaPolymod(prefix, payloadWithZeroChecksum)
        val full5Bit = ByteArray(payload5Bits.size + 8)
        System.arraycopy(payload5Bits, 0, full5Bit, 0, payload5Bits.size)
        for (i in 0 until 8) {
            full5Bit[payload5Bits.size + i] = ((checksum ushr (5 * (7 - i))) and 0x1fL).toByte()
        }

        val encoded = buildString(full5Bit.size) {
            for (b in full5Bit) {
                append(KASPA_CHARSET[b.toInt() and 0x1f])
            }
        }
        return "$prefix:$encoded"
    }

    fun encodeRealKaspaAddress(pubKey32Bytes: ByteArray, prefix: String = "kaspa"): String {
        return encodeKaspaAddress(pubKey32Bytes, version = 0x00, prefix = prefix)
    }

    fun encodeP2shAddress(scriptHash32Bytes: ByteArray, prefix: String = "kaspa"): String {
        return encodeKaspaAddress(scriptHash32Bytes, version = 0x08.toByte(), prefix = prefix)
    }

    fun isValidKaspaAddress(address: String, expectedPrefix: String = "kaspa"): Boolean {
        val clean = address.trim().lowercase()
        if (!clean.startsWith("$expectedPrefix:")) return false
        val payloadPart = clean.removePrefix("$expectedPrefix:")
        if (payloadPart.length !in 61..63) return false
        val data5Bit = ByteArray(payloadPart.length)
        for (i in payloadPart.indices) {
            val idx = KASPA_CHARSET.indexOf(payloadPart[i])
            if (idx < 0) return false
            data5Bit[i] = idx.toByte()
        }
        return kaspaPolymod(expectedPrefix, data5Bit) == 0L
    }

    fun isValidTestnetAddress(address: String): Boolean = isValidKaspaAddress(address, "kaspatest")

    fun isAnyValidKaspaAddress(address: String): Boolean {
        val clean = address.trim().lowercase()
        val colonIdx = clean.indexOf(':')
        if (colonIdx == -1) return false
        val prefix = clean.substring(0, colonIdx)
        if (prefix != "kaspa" && prefix != "kaspatest" && prefix != "kaspadev" && prefix != "kaspasim") return false
        return isValidKaspaAddress(clean, prefix)
    }

    /**
     * Extracts the 32-byte Schnorr public key payload from a standard Kaspa address (prefix:qp...).
     */
    fun extractPublicKeyFromAddress(address: String): ByteArray? {
        return try {
            val colonIdx = address.indexOf(':')
            if (colonIdx == -1) return null
            val prefix = address.substring(0, colonIdx)
            val payloadPart = address.substring(colonIdx + 1)
            if (payloadPart.length != 61) return null
            val data5Bit = ByteArray(payloadPart.length)
            for (i in payloadPart.indices) {
                val idx = KASPA_CHARSET.indexOf(payloadPart[i])
                if (idx < 0) return null
                data5Bit[i] = idx.toByte()
            }
            if (kaspaPolymod(prefix, data5Bit) != 0L) return null
            val payloadWithoutChecksum = data5Bit.copyOfRange(0, data5Bit.size - 8)
            val decoded8Bit = convertBits(payloadWithoutChecksum, 5, 8, false)
            if (decoded8Bit.size < 33) return null
            // Byte 0 is version (0x00 for standard pubkey), bytes 1..32 is the 32-byte public key
            decoded8Bit.copyOfRange(1, 33)
        } catch (_: Exception) {
            null
        }
    }

    fun generateCid(content: String): String {
        if (isNativeLoaded) {
            try {
                return nativeGenerateCid(content)
            } catch (_: Throwable) {}
        }
        val rawHash = sha256(content)
        val shortBase32 = rawHash.take(32)
            .map { c -> if (c in '0'..'9') ('a' + (c - '0')) else c }
            .joinToString("")
        return "bafybei$shortBase32"
    }

    fun generatePeerId(): String {
        val randomBytes = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
        val randomHex = randomBytes.joinToString("") { "%02x".format(it) }
        return "12D3KooW" + randomHex.take(24)
    }

    fun getOrCreateLocalPeerId(context: android.content.Context): String {
        return try {
            val prefs = context.getSharedPreferences("kaspa_node_prefs", android.content.Context.MODE_PRIVATE)
            var peerId = prefs.getString("local_peer_id", null)
            if (peerId.isNullOrEmpty()) {
                peerId = generatePeerId()
                prefs.edit().putString("local_peer_id", peerId).apply()
            }
            peerId ?: generatePeerId()
        } catch (e: Exception) {
            generatePeerId()
        }
    }

    private const val ANDROID_KEYSTORE_NAME = "AndroidKeyStore"
    private const val MASTER_KEY_ALIAS = "KaspaWalletMasterKey_v1"
    private const val MASTER_KEY_V2_ALIAS = "KaspaWalletMasterKey_v2"
    private const val MASTER_KEY_V2_AUTH_ALIAS = "KaspaWalletMasterKey_v2_auth"
    private const val HARDWARE_KEY_PREFIX = "hw1:"
    private const val HARDWARE_KEY_V2_PREFIX = "hw2:"
    private const val HARDWARE_KEY_V2_AUTH_PREFIX = "hw2a:"
    private const val SITE_ISOLATED_HW_PREFIX = "hws1:"
    private const val SITE_ISOLATED_SW_PREFIX = "sws1:"
    private const val KEYSTORE_USER_AUTH_VALIDITY_SECONDS = 300

    private val appContextRef = java.util.concurrent.atomic.AtomicReference<android.content.Context?>(null)
    @Volatile
    private var strongBoxSupportCache: Boolean? = null

    fun initAppContext(context: android.content.Context) {
        appContextRef.compareAndSet(null, context.applicationContext)
    }

    fun isHardwareKeystoreCiphertext(cipherText: String): Boolean =
        cipherText.startsWith(HARDWARE_KEY_PREFIX) ||
            cipherText.startsWith(HARDWARE_KEY_V2_PREFIX) ||
            cipherText.startsWith(HARDWARE_KEY_V2_AUTH_PREFIX)

    data class KeystoreSecurityStatus(
        val keyAlias: String,
        val keyAvailable: Boolean,
        val isHardwareBacked: Boolean,
        val isStrongBoxBacked: Boolean,
        val userAuthenticationRequired: Boolean,
        val unlockedDeviceRequired: Boolean
    )

    private enum class DeviceLockState {
        SECURE,
        UNSECURED,
        UNKNOWN_NO_CONTEXT
    }

    private fun getDeviceLockState(): DeviceLockState {
        val ctx = appContextRef.get() ?: return DeviceLockState.UNKNOWN_NO_CONTEXT
        return try {
            val km = ctx.getSystemService(android.content.Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
            when {
                km == null -> DeviceLockState.UNKNOWN_NO_CONTEXT
                km.isDeviceSecure -> DeviceLockState.SECURE
                else -> DeviceLockState.UNSECURED
            }
        } catch (_: Throwable) {
            DeviceLockState.UNKNOWN_NO_CONTEXT
        }
    }

    private fun isDeviceLockSecure(): Boolean = getDeviceLockState() == DeviceLockState.SECURE

    private fun isAndroidKeyStoreAvailable(): Boolean {
        return try {
            java.security.KeyStore.getInstance(ANDROID_KEYSTORE_NAME).apply { load(null) }
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun isStrongBoxHardwareAvailable(): Boolean {
        strongBoxSupportCache?.let { return it }
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.P) {
            strongBoxSupportCache = false
            return false
        }
        val ctx = appContextRef.get()
        if (ctx != null) {
            val hasFeature = runCatching {
                ctx.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_STRONGBOX_KEYSTORE)
            }.getOrDefault(false)
            if (!hasFeature) {
                strongBoxSupportCache = false
                return false
            }
        }
        return true
    }

    private fun getExistingHardwareKey(alias: String): javax.crypto.SecretKey? {
        return try {
            val keyStore = java.security.KeyStore.getInstance(ANDROID_KEYSTORE_NAME).apply { load(null) }
            if (keyStore.containsAlias(alias)) {
                (keyStore.getKey(alias, null) as? javax.crypto.SecretKey)
                    ?: (keyStore.getEntry(alias, null) as? java.security.KeyStore.SecretKeyEntry)?.secretKey
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun buildKeyGenSpecV2(
        alias: String,
        useStrongBox: Boolean,
        requireUserAuth: Boolean
    ): android.security.keystore.KeyGenParameterSpec {
        val builder = android.security.keystore.KeyGenParameterSpec.Builder(
            alias,
            android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            if (isDeviceLockSecure()) {
                builder.setUnlockedDeviceRequired(true)
            }
            if (useStrongBox) {
                builder.setIsStrongBoxBacked(true)
            }
        }
        if (requireUserAuth && isDeviceLockSecure()) {
            builder.setUserAuthenticationRequired(true)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                builder.setInvalidatedByBiometricEnrollment(false)
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                builder.setUserAuthenticationParameters(
                    KEYSTORE_USER_AUTH_VALIDITY_SECONDS,
                    android.security.keystore.KeyProperties.AUTH_BIOMETRIC_STRONG or
                        android.security.keystore.KeyProperties.AUTH_DEVICE_CREDENTIAL
                )
            } else {
                @Suppress("DEPRECATION")
                builder.setUserAuthenticationValidityDurationSeconds(KEYSTORE_USER_AUTH_VALIDITY_SECONDS)
            }
        }
        return builder.build()
    }

    private fun getOrCreateHardwareKeyV2(requireUserAuth: Boolean = false): Pair<String, javax.crypto.SecretKey>? {
        if (!isAndroidKeyStoreAvailable()) return null

        val lockState = getDeviceLockState()
        if (requireUserAuth && lockState == DeviceLockState.UNKNOWN_NO_CONTEXT) {
            throw IllegalStateException(
                "Application context must be initialized before creating an authenticated Keystore key"
            )
        }
        val canAuthBind = requireUserAuth && (lockState == DeviceLockState.SECURE)
        val alias = if (canAuthBind) MASTER_KEY_V2_AUTH_ALIAS else MASTER_KEY_V2_ALIAS
        val prefix = if (canAuthBind) HARDWARE_KEY_V2_AUTH_PREFIX else HARDWARE_KEY_V2_PREFIX

        val keyStore = java.security.KeyStore.getInstance(ANDROID_KEYSTORE_NAME).apply { load(null) }
        if (keyStore.containsAlias(alias)) {
            val existingKey = (keyStore.getKey(alias, null) as? javax.crypto.SecretKey)
                ?: (keyStore.getEntry(alias, null) as? java.security.KeyStore.SecretKeyEntry)?.secretKey
                ?: throw IllegalStateException("Existing Keystore key '$alias' could not be loaded")
            return prefix to existingKey
        }

        val keyGen = javax.crypto.KeyGenerator.getInstance(
            android.security.keystore.KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE_NAME
        )
        if (isStrongBoxHardwareAvailable()) {
            try {
                keyGen.init(buildKeyGenSpecV2(alias, useStrongBox = true, requireUserAuth = canAuthBind))
                val key = keyGen.generateKey()
                strongBoxSupportCache = true
                return prefix to key
            } catch (e: Throwable) {
                val isStrongBoxUnavailable =
                    (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P &&
                        e is android.security.keystore.StrongBoxUnavailableException) ||
                        e is java.security.ProviderException
                if (isStrongBoxUnavailable) {
                    strongBoxSupportCache = false
                } else {
                    throw e
                }
            }
        }
        keyGen.init(buildKeyGenSpecV2(alias, useStrongBox = false, requireUserAuth = canAuthBind))
        return prefix to keyGen.generateKey()
    }

    fun evaluateKeystoreSecurity(alias: String = MASTER_KEY_V2_ALIAS): KeystoreSecurityStatus {
        val key = getExistingHardwareKey(alias)
            ?: return KeystoreSecurityStatus(
                keyAlias = alias,
                keyAvailable = false,
                isHardwareBacked = false,
                isStrongBoxBacked = false,
                userAuthenticationRequired = false,
                unlockedDeviceRequired = false
            )
        return try {
            val factory = javax.crypto.SecretKeyFactory.getInstance(key.algorithm, ANDROID_KEYSTORE_NAME)
            val info = factory.getKeySpec(key, android.security.keystore.KeyInfo::class.java) as android.security.keystore.KeyInfo
            val strongBox = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                info.securityLevel == android.security.keystore.KeyProperties.SECURITY_LEVEL_STRONGBOX
            } else {
                false
            }
            val hardwareBacked = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                info.securityLevel == android.security.keystore.KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT ||
                    info.securityLevel == android.security.keystore.KeyProperties.SECURITY_LEVEL_STRONGBOX
            } else {
                @Suppress("DEPRECATION")
                info.isInsideSecureHardware
            }
            val unlockedRequired = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                isDeviceLockSecure() && alias != MASTER_KEY_ALIAS
            } else {
                false
            }
            KeystoreSecurityStatus(
                keyAlias = alias,
                keyAvailable = true,
                isHardwareBacked = hardwareBacked,
                isStrongBoxBacked = strongBox,
                userAuthenticationRequired = info.isUserAuthenticationRequired,
                unlockedDeviceRequired = unlockedRequired
            )
        } catch (_: Throwable) {
            KeystoreSecurityStatus(
                keyAlias = alias,
                keyAvailable = true,
                isHardwareBacked = false,
                isStrongBoxBacked = false,
                userAuthenticationRequired = false,
                unlockedDeviceRequired = false
            )
        }
    }

    private fun getOrCreateHardwareKey(): javax.crypto.SecretKey? {
        return try {
            val keyStore = java.security.KeyStore.getInstance(ANDROID_KEYSTORE_NAME).apply { load(null) }
            if (keyStore.containsAlias(MASTER_KEY_ALIAS)) {
                (keyStore.getEntry(MASTER_KEY_ALIAS, null) as? java.security.KeyStore.SecretKeyEntry)?.secretKey
            } else {
                val keyGen = javax.crypto.KeyGenerator.getInstance(
                    android.security.keystore.KeyProperties.KEY_ALGORITHM_AES,
                    ANDROID_KEYSTORE_NAME
                )
                val keyGenSpec = android.security.keystore.KeyGenParameterSpec.Builder(
                    MASTER_KEY_ALIAS,
                    android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
                keyGen.init(keyGenSpec)
                keyGen.generateKey()
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun encryptWithHardwareKey(
        plainBytes: ByteArray,
        prefix: String,
        hwKey: javax.crypto.SecretKey
    ): String {
        var iv = ByteArray(0)
        var encrypted = ByteArray(0)
        var combined = ByteArray(0)
        return try {
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, hwKey)
            iv = cipher.iv ?: throw IllegalStateException("Keystore cipher did not return an IV")
            encrypted = cipher.doFinal(plainBytes)
            combined = ByteArray(iv.size + encrypted.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
            prefix + encodeBase64(combined)
        } catch (authError: android.security.keystore.UserNotAuthenticatedException) {
            throw IllegalStateException(
                "Device biometric or PIN authentication is required to unlock the Keystore wallet key",
                authError
            )
        } catch (invalidatedError: android.security.keystore.KeyPermanentlyInvalidatedException) {
            throw IllegalStateException(
                "Keystore wallet key was invalidated after device lock changes; restore wallet with recovery phrase",
                invalidatedError
            )
        } finally {
            iv.fill(0)
            encrypted.fill(0)
            combined.fill(0)
        }
    }

    private fun <T> decryptWithHardwareKeyBytes(
        rawBase64: String,
        hwKey: javax.crypto.SecretKey,
        block: (ByteArray) -> T
    ): T {
        val combined = decodeBase64(rawBase64)
        if (combined.size < 12) {
            combined.fill(0)
            throw IllegalArgumentException("Invalid cipher text length")
        }
        val iv = ByteArray(12)
        val encryptedSize = combined.size - 12
        val encrypted = ByteArray(encryptedSize)
        var decryptedBytes = ByteArray(0)
        return try {
            System.arraycopy(combined, 0, iv, 0, 12)
            System.arraycopy(combined, 12, encrypted, 0, encryptedSize)
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            val gcmSpec = javax.crypto.spec.GCMParameterSpec(128, iv)
            cipher.init(javax.crypto.Cipher.DECRYPT_MODE, hwKey, gcmSpec)
            decryptedBytes = cipher.doFinal(encrypted)
            block(decryptedBytes)
        } catch (authError: android.security.keystore.UserNotAuthenticatedException) {
            throw IllegalStateException(
                "Device biometric or PIN authentication is required to unlock the Keystore wallet key",
                authError
            )
        } catch (invalidatedError: android.security.keystore.KeyPermanentlyInvalidatedException) {
            throw IllegalStateException(
                "Keystore wallet key was invalidated after device lock changes; restore wallet with recovery phrase",
                invalidatedError
            )
        } finally {
            decryptedBytes.fill(0)
            iv.fill(0)
            encrypted.fill(0)
            combined.fill(0)
        }
    }

    fun encryptAes256Bytes(
        plainBytes: ByteArray,
        keyPhrase: String = "",
        requireUserAuth: Boolean = false
    ): String {
        if (isAndroidKeyStoreAvailable()) {
            val v2Entry = getOrCreateHardwareKeyV2(requireUserAuth = requireUserAuth)
                ?: throw IllegalStateException("Android Keystore key is unavailable")
            return encryptWithHardwareKey(plainBytes, v2Entry.first, v2Entry.second)
        }

        // Fail closed when Android Keystore is unavailable. Never encrypt wallet secrets
        // with a source-code-known fallback key or downgrade authenticated Keystore keys
        // to legacy unauthenticated aliases. Explicit phrases are retained only for
        // controlled non-Android unit-test workflows.
        require(keyPhrase.isNotBlank()) {
            "Android Keystore is unavailable; refusing to encrypt wallet secrets with a fallback key"
        }
        val keyPhraseBytes = keyPhrase.toByteArray(Charsets.UTF_8)
        val keyBytes = try {
            sha256Raw(keyPhraseBytes)
        } finally {
            keyPhraseBytes.fill(0)
        }
        val iv = ByteArray(12)
        java.security.SecureRandom().nextBytes(iv)
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        val keySpec = javax.crypto.spec.SecretKeySpec(keyBytes, "AES")
        val gcmSpec = javax.crypto.spec.GCMParameterSpec(128, iv)
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, keySpec, gcmSpec)
        val encrypted = cipher.doFinal(plainBytes)
        val combined = ByteArray(iv.size + encrypted.size)
        return try {
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
            encodeBase64(combined)
        } finally {
            keyBytes.fill(0)
            iv.fill(0)
            encrypted.fill(0)
            combined.fill(0)
        }
    }

    fun encryptAes256(
        plainText: String,
        keyPhrase: String = "",
        requireUserAuth: Boolean = false
    ): String {
        val plainBytes = plainText.toByteArray(Charsets.UTF_8)
        return try {
            encryptAes256Bytes(plainBytes, keyPhrase = keyPhrase, requireUserAuth = requireUserAuth)
        } finally {
            plainBytes.fill(0)
        }
    }

    fun <T> withDecryptedAes256Bytes(
        cipherTextBase64: String,
        keyPhrase: String = "",
        block: (ByteArray) -> T
    ): T {
        if (cipherTextBase64.startsWith(HARDWARE_KEY_V2_AUTH_PREFIX)) {
            val hwKey = getExistingHardwareKey(MASTER_KEY_V2_AUTH_ALIAS)
                ?: throw IllegalStateException("Authenticated Keystore wallet key is unavailable")
            return decryptWithHardwareKeyBytes(
                cipherTextBase64.removePrefix(HARDWARE_KEY_V2_AUTH_PREFIX),
                hwKey,
                block
            )
        }
        if (cipherTextBase64.startsWith(HARDWARE_KEY_V2_PREFIX)) {
            val hwKey = getExistingHardwareKey(MASTER_KEY_V2_ALIAS)
                ?: throw IllegalStateException("Hardened Keystore wallet key is unavailable")
            return decryptWithHardwareKeyBytes(
                cipherTextBase64.removePrefix(HARDWARE_KEY_V2_PREFIX),
                hwKey,
                block
            )
        }
        if (cipherTextBase64.startsWith(HARDWARE_KEY_PREFIX)) {
            val hwKey = getOrCreateHardwareKey()
            if (hwKey != null) {
                return decryptWithHardwareKeyBytes(
                    cipherTextBase64.removePrefix(HARDWARE_KEY_PREFIX),
                    hwKey,
                    block
                )
            }
        }

        // Password-based decryption is allowed only with a caller-supplied phrase.
        // No source-code-known or implicit legacy keys are ever attempted.
        require(keyPhrase.isNotBlank()) {
            "A decryption phrase is required for non-Keystore ciphertext"
        }
        val cleanCipher = cipherTextBase64.removePrefix(HARDWARE_KEY_PREFIX)
        val combined = decodeBase64(cleanCipher)
        if (combined.size < 12) {
            combined.fill(0)
            throw IllegalArgumentException("Invalid cipher text length")
        }

        val iv = ByteArray(12)
        System.arraycopy(combined, 0, iv, 0, 12)

        val encryptedSize = combined.size - 12
        val encrypted = ByteArray(encryptedSize)
        System.arraycopy(combined, 12, encrypted, 0, encryptedSize)

        val keyPhraseBytes = keyPhrase.toByteArray(Charsets.UTF_8)
        val keyBytes = try {
            sha256Raw(keyPhraseBytes)
        } finally {
            keyPhraseBytes.fill(0)
        }
        var decryptedBytes = ByteArray(0)
        return try {
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            val keySpec = javax.crypto.spec.SecretKeySpec(keyBytes, "AES")
            val gcmSpec = javax.crypto.spec.GCMParameterSpec(128, iv)
            cipher.init(javax.crypto.Cipher.DECRYPT_MODE, keySpec, gcmSpec)
            decryptedBytes = cipher.doFinal(encrypted)
            block(decryptedBytes)
        } finally {
            decryptedBytes.fill(0)
            keyBytes.fill(0)
            encrypted.fill(0)
            combined.fill(0)
            iv.fill(0)
        }
    }

    fun decryptAes256(cipherTextBase64: String, keyPhrase: String = ""): String =
        withDecryptedAes256Bytes(cipherTextBase64, keyPhrase = keyPhrase) { bytes ->
            String(bytes, Charsets.UTF_8)
        }

    /**
     * Encrypts a 2FA secret (TOTP/HOTP) at rest using AES-256-GCM bound to the normalized site
     * scope and record ID via Additional Authenticated Data (AAD) and, when key-phrase derived,
     * an isolated per-site HMAC-SHA256 subkey. Moving ciphertext to another site record fails
     * GCM tag verification immediately.
     */
    fun encryptSiteIsolatedAes256(
        plainText: String,
        siteScope: String,
        recordId: String,
        keyPhrase: String = ""
    ): String {
        val cleanScope = siteScope.trim().lowercase(java.util.Locale.ROOT).ifBlank { "default" }
        val cleanId = recordId.trim().ifBlank { "0" }
        val aadBytes = "kazium-2fa-v1|$cleanScope|$cleanId".toByteArray(Charsets.UTF_8)
        val plainBytes = plainText.toByteArray(Charsets.UTF_8)
        try {
            val hwKey = getOrCreateHardwareKey()
            if (hwKey != null) {
                try {
                    val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, hwKey)
                    cipher.updateAAD(aadBytes)
                    val iv = cipher.iv
                    val encrypted = cipher.doFinal(plainBytes)
                    val combined = ByteArray(iv.size + encrypted.size)
                    System.arraycopy(iv, 0, combined, 0, iv.size)
                    System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
                    return SITE_ISOLATED_HW_PREFIX + encodeBase64(combined)
                } catch (_: Throwable) {}
            }

            require(keyPhrase.isNotBlank()) {
                "Android Keystore is unavailable; refusing to encrypt 2FA secret without key isolation phrase"
            }
            val siteKeyBytes = deriveSiteSubkeyBytes(keyPhrase, cleanScope, cleanId)
            val iv = ByteArray(12).also { java.security.SecureRandom().nextBytes(it) }
            try {
                val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
                val keySpec = javax.crypto.spec.SecretKeySpec(siteKeyBytes, "AES")
                cipher.init(
                    javax.crypto.Cipher.ENCRYPT_MODE,
                    keySpec,
                    javax.crypto.spec.GCMParameterSpec(128, iv)
                )
                cipher.updateAAD(aadBytes)
                val encrypted = cipher.doFinal(plainBytes)
                val combined = ByteArray(iv.size + encrypted.size)
                System.arraycopy(iv, 0, combined, 0, iv.size)
                System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
                return SITE_ISOLATED_SW_PREFIX + encodeBase64(combined)
            } finally {
                siteKeyBytes.fill(0)
                iv.fill(0)
            }
        } finally {
            plainBytes.fill(0)
            aadBytes.fill(0)
        }
    }

    /**
     * Decrypts a site-isolated 2FA secret encrypted via [encryptSiteIsolatedAes256], verifying
     * GCM authentication tag and site-scope AAD binding. Also supports legacy non-isolated
     * AES-256-GCM records transparently for backward compatibility.
     */
    fun decryptSiteIsolatedAes256(
        cipherText: String,
        siteScope: String,
        recordId: String,
        keyPhrase: String = ""
    ): String {
        val cleanScope = siteScope.trim().lowercase(java.util.Locale.ROOT).ifBlank { "default" }
        val cleanId = recordId.trim().ifBlank { "0" }
        val aadBytes = "kazium-2fa-v1|$cleanScope|$cleanId".toByteArray(Charsets.UTF_8)
        try {
            if (cipherText.startsWith(SITE_ISOLATED_HW_PREFIX)) {
                val hwKey = getOrCreateHardwareKey()
                    ?: throw IllegalStateException("Android Keystore unavailable for hardware 2FA secret")
                val combined = decodeBase64(cipherText.removePrefix(SITE_ISOLATED_HW_PREFIX))
                require(combined.size > 12) { "Invalid cipher text length" }
                val iv = combined.copyOfRange(0, 12)
                val encrypted = combined.copyOfRange(12, combined.size)
                val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(
                    javax.crypto.Cipher.DECRYPT_MODE,
                    hwKey,
                    javax.crypto.spec.GCMParameterSpec(128, iv)
                )
                cipher.updateAAD(aadBytes)
                val decrypted = cipher.doFinal(encrypted)
                return try {
                    String(decrypted, Charsets.UTF_8)
                } finally {
                    decrypted.fill(0)
                    iv.fill(0)
                    encrypted.fill(0)
                    combined.fill(0)
                }
            }
            if (cipherText.startsWith(SITE_ISOLATED_SW_PREFIX)) {
                require(keyPhrase.isNotBlank()) {
                    "A decryption phrase is required for non-Keystore site-isolated ciphertext"
                }
                val combined = decodeBase64(cipherText.removePrefix(SITE_ISOLATED_SW_PREFIX))
                require(combined.size > 12) { "Invalid cipher text length" }
                val iv = combined.copyOfRange(0, 12)
                val encrypted = combined.copyOfRange(12, combined.size)
                val siteKeyBytes = deriveSiteSubkeyBytes(keyPhrase, cleanScope, cleanId)
                try {
                    val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
                    val keySpec = javax.crypto.spec.SecretKeySpec(siteKeyBytes, "AES")
                    cipher.init(
                        javax.crypto.Cipher.DECRYPT_MODE,
                        keySpec,
                        javax.crypto.spec.GCMParameterSpec(128, iv)
                    )
                    cipher.updateAAD(aadBytes)
                    val decrypted = cipher.doFinal(encrypted)
                    return try {
                        String(decrypted, Charsets.UTF_8)
                    } finally {
                        decrypted.fill(0)
                    }
                } finally {
                    siteKeyBytes.fill(0)
                    iv.fill(0)
                    encrypted.fill(0)
                    combined.fill(0)
                }
            }
            return decryptAes256(cipherText, keyPhrase = keyPhrase)
        } finally {
            aadBytes.fill(0)
        }
    }

    private fun deriveSiteSubkeyBytes(
        keyPhrase: String,
        cleanScope: String,
        cleanId: String
    ): ByteArray {
        val masterBytes = sha256Raw(keyPhrase.toByteArray(Charsets.UTF_8))
        return try {
            val mac = javax.crypto.Mac.getInstance("HmacSHA256")
            mac.init(javax.crypto.spec.SecretKeySpec(masterBytes, "HmacSHA256"))
            mac.doFinal("kazium-site-2fa-key|$cleanScope|$cleanId".toByteArray(Charsets.UTF_8))
        } finally {
            masterBytes.fill(0)
        }
    }


    @android.annotation.SuppressLint("NewApi")
    fun encodeBase64(bytes: ByteArray): String {
        return try {
            android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
        } catch (_: RuntimeException) {
            java.util.Base64.getEncoder().withoutPadding().encodeToString(bytes)
        }
    }

    @android.annotation.SuppressLint("NewApi")
    fun decodeBase64(str: String): ByteArray {
        val cleanStr = str.trim().filter { !it.isWhitespace() }
        return try {
            android.util.Base64.decode(cleanStr, android.util.Base64.NO_WRAP)
        } catch (_: RuntimeException) {
            java.util.Base64.getDecoder().decode(cleanStr)
        }
    }

    // Kaspa secp256k1 Curve Constants
    val SECP256K1_P: java.math.BigInteger = java.math.BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEFFFFFC2F", 16)
    val SECP256K1_N: java.math.BigInteger = java.math.BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEBAAEDCE6AF48A03BBFD25E8CD0364141", 16)
    val SECP256K1_GX: java.math.BigInteger = java.math.BigInteger("79BE667EF9DCBBAC55A06295CE870B07029BFCDB2DCE28D959F2815B16F81798", 16)
    val SECP256K1_GY: java.math.BigInteger = java.math.BigInteger("483ADA7726A3C4655DA4FBFC0E1108A8FD17B448A68554199C47D08FFB10D4B8", 16)
    private val P_PLUS_1_OVER_4: java.math.BigInteger = SECP256K1_P.add(java.math.BigInteger.ONE).shiftRight(2)

    data class ECPoint(val x: java.math.BigInteger, val y: java.math.BigInteger) {
        val isInfinity: Boolean get() = x == java.math.BigInteger.ZERO && y == java.math.BigInteger.ZERO
        companion object {
            val INFINITY = ECPoint(java.math.BigInteger.ZERO, java.math.BigInteger.ZERO)
            val G = ECPoint(SECP256K1_GX, SECP256K1_GY)
        }
    }

    fun pointAdd(p1: ECPoint, p2: ECPoint): ECPoint {
        if (p1.isInfinity) return p2
        if (p2.isInfinity) return p1
        if (p1.x == p2.x) {
            if (p1.y != p2.y || p1.y == java.math.BigInteger.ZERO) {
                return ECPoint.INFINITY
            }
            // Point doubling: slope m = (3 * x1^2) / (2 * y1) mod p
            val num = p1.x.multiply(p1.x).mod(SECP256K1_P).multiply(java.math.BigInteger.valueOf(3)).mod(SECP256K1_P)
            val den = p1.y.shiftLeft(1).modInverse(SECP256K1_P)
            val m = num.multiply(den).mod(SECP256K1_P)
            val x3 = m.multiply(m).subtract(p1.x.shiftLeft(1)).mod(SECP256K1_P)
            val y3 = m.multiply(p1.x.subtract(x3)).subtract(p1.y).mod(SECP256K1_P)
            return ECPoint(x3, y3)
        } else {
            // Point addition: slope m = (y2 - y1) / (x2 - x1) mod p
            val num = p2.y.subtract(p1.y).mod(SECP256K1_P)
            val den = p2.x.subtract(p1.x).mod(SECP256K1_P).modInverse(SECP256K1_P)
            val m = num.multiply(den).mod(SECP256K1_P)
            val x3 = m.multiply(m).subtract(p1.x).subtract(p2.x).mod(SECP256K1_P)
            val y3 = m.multiply(p1.x.subtract(x3)).subtract(p1.y).mod(SECP256K1_P)
            return ECPoint(x3, y3)
        }
    }

    fun pointMultiply(k: java.math.BigInteger, point: ECPoint = ECPoint.G): ECPoint {
        var scalar = k.mod(SECP256K1_N)
        if (scalar == java.math.BigInteger.ZERO || point.isInfinity) return ECPoint.INFINITY
        var result = ECPoint.INFINITY
        var current = point
        while (scalar > java.math.BigInteger.ZERO) {
            if (scalar.testBit(0)) {
                result = pointAdd(result, current)
            }
            current = pointAdd(current, current)
            scalar = scalar.shiftRight(1)
        }
        return result
    }

    fun to32ByteArray(value: java.math.BigInteger): ByteArray {
        val raw = value.toByteArray()
        val result = ByteArray(32)
        if (raw.size >= 32) {
            System.arraycopy(raw, raw.size - 32, result, 0, 32)
        } else {
            System.arraycopy(raw, 0, result, 32 - raw.size, raw.size)
        }
        return result
    }

    // HMAC-SHA512
    fun hmacSha512(key: ByteArray, data: ByteArray): ByteArray {
        val mac = javax.crypto.Mac.getInstance("HmacSHA512")
        mac.init(javax.crypto.spec.SecretKeySpec(key, "HmacSHA512"))
        return mac.doFinal(data)
    }

    fun mnemonicToSeed(mnemonic: String, passphrase: String = ""): ByteArray {
        val normalizedMnemonic = java.text.Normalizer.normalize(
            mnemonic.trim().split(Regex("\\s+")).joinToString(" "),
            java.text.Normalizer.Form.NFKD
        )
        val normalizedPassphrase = java.text.Normalizer.normalize(
            passphrase,
            java.text.Normalizer.Form.NFKD
        )
        val password = normalizedMnemonic.toByteArray(Charsets.UTF_8)
        val salt = ("mnemonic" + normalizedPassphrase).toByteArray(Charsets.UTF_8)
        val saltWithIndex = ByteArray(salt.size + 4)
        System.arraycopy(salt, 0, saltWithIndex, 0, salt.size)
        saltWithIndex[salt.size + 3] = 1

        var u = ByteArray(0)
        val xorSum = ByteArray(64)
        try {
            val mac = javax.crypto.Mac.getInstance("HmacSHA512")
            mac.init(javax.crypto.spec.SecretKeySpec(password, "HmacSHA512"))
            u = mac.doFinal(saltWithIndex)
            System.arraycopy(u, 0, xorSum, 0, xorSum.size)
            for (iteration in 2..2048) {
                val next = mac.doFinal(u)
                java.util.Arrays.fill(u, 0.toByte())
                u = next
                for (i in xorSum.indices) {
                    xorSum[i] = (xorSum[i].toInt() xor u[i].toInt()).toByte()
                }
            }
            return xorSum.clone()
        } finally {
            java.util.Arrays.fill(password, 0.toByte())
            java.util.Arrays.fill(salt, 0.toByte())
            java.util.Arrays.fill(saltWithIndex, 0.toByte())
            java.util.Arrays.fill(u, 0.toByte())
            java.util.Arrays.fill(xorSum, 0.toByte())
        }
    }

    private fun mnemonicBytesToSeed(mnemonicBytes: ByteArray, passphraseBytes: ByteArray = ByteArray(0)): ByteArray {
        val hasHighOrNonSpaceWs = mnemonicBytes.any { b ->
            val u = b.toInt() and 0xff
            u >= 0x80 || (u < 0x20)
        }
        val password: ByteArray = if (!hasHighOrNonSpaceWs && mnemonicBytes.isNotEmpty()) {
            mnemonicBytes.copyOf()
        } else {
            val mChars = Charsets.UTF_8.decode(java.nio.ByteBuffer.wrap(mnemonicBytes))
            val norm = java.text.Normalizer.normalize(mChars, java.text.Normalizer.Form.NFKD)
            if (mChars.hasArray()) java.util.Arrays.fill(mChars.array(), '\u0000')
            norm.toByteArray(Charsets.UTF_8)
        }
        val passSuffix: ByteArray = if (passphraseBytes.isEmpty()) {
            ByteArray(0)
        } else if (passphraseBytes.none { (it.toInt() and 0xff) >= 0x80 }) {
            passphraseBytes.copyOf()
        } else {
            val pChars = Charsets.UTF_8.decode(java.nio.ByteBuffer.wrap(passphraseBytes))
            val normP = java.text.Normalizer.normalize(pChars, java.text.Normalizer.Form.NFKD)
            if (pChars.hasArray()) java.util.Arrays.fill(pChars.array(), '\u0000')
            normP.toByteArray(Charsets.UTF_8)
        }
        val saltPrefix = "mnemonic".toByteArray(Charsets.US_ASCII)
        val saltWithIndex = ByteArray(saltPrefix.size + passSuffix.size + 4)
        System.arraycopy(saltPrefix, 0, saltWithIndex, 0, saltPrefix.size)
        if (passSuffix.isNotEmpty()) {
            System.arraycopy(passSuffix, 0, saltWithIndex, saltPrefix.size, passSuffix.size)
        }
        saltWithIndex[saltPrefix.size + passSuffix.size + 3] = 1

        var u = ByteArray(0)
        val xorSum = ByteArray(64)
        try {
            val mac = javax.crypto.Mac.getInstance("HmacSHA512")
            mac.init(javax.crypto.spec.SecretKeySpec(password, "HmacSHA512"))
            u = mac.doFinal(saltWithIndex)
            System.arraycopy(u, 0, xorSum, 0, xorSum.size)
            for (iteration in 2..2048) {
                val next = mac.doFinal(u)
                java.util.Arrays.fill(u, 0.toByte())
                u = next
                for (i in xorSum.indices) {
                    xorSum[i] = (xorSum[i].toInt() xor u[i].toInt()).toByte()
                }
            }
            return xorSum.clone()
        } finally {
            java.util.Arrays.fill(password, 0.toByte())
            java.util.Arrays.fill(passSuffix, 0.toByte())
            java.util.Arrays.fill(saltWithIndex, 0.toByte())
            java.util.Arrays.fill(u, 0.toByte())
            java.util.Arrays.fill(xorSum, 0.toByte())
        }
    }

    // BIP-32 / BIP-44 Derivation with Kaspa Coin Type 111111'
    // Path: m/44'/111111'/0'/0/0 (Kaspa Origin Standard)
    fun deriveKaspaPrivateKey(seed: ByteArray): java.math.BigInteger {
        val master = hmacSha512("Bitcoin seed".toByteArray(Charsets.UTF_8), seed)
        var k = java.math.BigInteger(1, master.copyOfRange(0, 32))
        var chainCode = master.copyOfRange(32, 64)
        master.fill(0)

        // Path indices: 44', 111111', 0', 0, 0
        val path = longArrayOf(
            0x8000002CL,      // 44'
            0x80000000L or 111111L, // 111111' (Kaspa Coin Type)
            0x80000000L or 0L,       // 0' (Account 0)
            0L,               // 0 (External / Receive)
            0L                // 0 (Address Index 0)
        )

        val data = ByteArray(37)
        try {
            for (idx in path) {
                data.fill(0)
                val isHardened = (idx and 0x80000000L) != 0L
                if (isHardened) {
                    data[0] = 0x00
                    val kBytes = to32ByteArray(k)
                    try {
                        System.arraycopy(kBytes, 0, data, 1, 32)
                    } finally {
                        kBytes.fill(0)
                    }
                } else {
                    val pubPoint = pointMultiply(k, ECPoint.G)
                    data[0] = if (pubPoint.y.testBit(0)) 0x03.toByte() else 0x02.toByte()
                    val xBytes = to32ByteArray(pubPoint.x)
                    System.arraycopy(xBytes, 0, data, 1, 32)
                }
                data[33] = ((idx ushr 24) and 0xffL).toByte()
                data[34] = ((idx ushr 16) and 0xffL).toByte()
                data[35] = ((idx ushr 8) and 0xffL).toByte()
                data[36] = (idx and 0xffL).toByte()

                val i = hmacSha512(chainCode, data)
                val ilBytes = i.copyOfRange(0, 32)
                val nextChain = i.copyOfRange(32, 64)
                i.fill(0)
                chainCode.fill(0)
                chainCode = nextChain
                try {
                    val il = java.math.BigInteger(1, ilBytes)
                    k = il.add(k).mod(SECP256K1_N)
                } finally {
                    ilBytes.fill(0)
                }
            }
            return k
        } finally {
            data.fill(0)
            chainCode.fill(0)
        }
    }

    data class KaspaPublicIdentity(
        val publicKeyBytes: ByteArray,
        val publicKeyHex: String,
        val kaspaAddress: String
    )

    /**
     * Opaque signing boundary for dApp and PSKT transaction paths.
     * Callers never inspect or retain raw private key scalars or byte arrays.
     */
    interface KaspaSighashSigner {
        val publicKeyBytes: ByteArray
        val publicKeyHex: String
        val kaspaAddress: String
        fun signSighash(sighash32: ByteArray): String
        fun signPersonalMessage(messageBytes: ByteArray): String
        fun signTransactionAuthorized(
            ticket: String,
            networkId: String,
            txJson: String,
            signInputsJson: String
        ): org.json.JSONObject = throw SecurityException(
            "Native Rust transaction reconstruction and ticket verification is required for Kaspa signing"
        )
        fun signPersonalMessageAuthorized(
            ticket: String,
            networkId: String,
            messageBytes: ByteArray
        ): String = throw SecurityException(
            "Native Rust ticket verification is required for Kaspa personal message signing"
        )
        fun signTransaction(
            tx: com.example.network.kaspa.KaspaTransactionEngine.KaspaTransaction,
            utxoEntries: List<com.example.network.kaspa.KaspaTransactionEngine.KaspaUtxoEntry>,
            signInputIndices: Set<Int> = tx.inputs.indices.toSet(),
            networkId: String = "kaspa",
            authorization: SigningAuthorizationManager.AuthorizationTicket,
            redeemScripts: Map<Int, String> = emptyMap(),
            sigHashTypes: Map<Int, Int> = emptyMap(),
            isDappSigning: Boolean = false
        ): Map<Int, String> {
            val txJson = com.example.network.kaspa.KaspaTransactionEngine.txJsonForNativeSigning(tx, utxoEntries)
            val signInputsJson = com.example.network.kaspa.KaspaTransactionEngine.buildSignInputsJson(
                indices = signInputIndices.sorted(),
                redeemScripts = redeemScripts,
                isDappSigning = isDappSigning,
                sigHashTypes = sigHashTypes
            )
            val nativeRes = signTransactionAuthorized(authorization.token, networkId, txJson, signInputsJson)
            val sigs = nativeRes.getJSONArray("signatures")
            val out = HashMap<Int, String>(sigs.length())
            for (i in 0 until sigs.length()) {
                val entry = sigs.getJSONObject(i)
                out[entry.getInt("index")] = entry.getString("signatureHex")
            }
            return out
        }
        fun signPersonalMessage(
            messageBytes: ByteArray,
            networkId: String,
            authorization: SigningAuthorizationManager.AuthorizationTicket
        ): String = signPersonalMessageAuthorized(authorization.token, networkId, messageBytes)
    }

    data class KaspaKeyPair(
        var privateKey: java.math.BigInteger,
        val publicKeyBytes: ByteArray, // 32-byte Schnorr public key
        val publicKeyHex: String,
        val kaspaAddress: String
    ) {
        /**
         * Secure in-memory scrubbing/zeroization of sensitive cryptographic buffers.
         */
        fun wipe() {
            java.util.Arrays.fill(publicKeyBytes, 0.toByte())
            privateKey = java.math.BigInteger.ZERO
        }
    }

    /**
     * Derives ONLY the public identity (x-only public key & Kaspa address) and scrubs
     * all seed/scalar material immediately before returning.
     */
    fun deriveKaspaPublicIdentity(
        seedPhrase: String,
        prefix: String = "kaspa",
        passphrase: String = ""
    ): KaspaPublicIdentity {
        val passBytes = passphrase.toByteArray(Charsets.UTF_8)
        return try {
            deriveKaspaPublicIdentityBytes(seedPhrase, prefix, passBytes)
        } finally {
            passBytes.fill(0)
        }
    }

    fun deriveKaspaPublicIdentity(
        mnemonicBytes: ByteArray,
        passphraseBytes: ByteArray = ByteArray(0),
        prefix: String = "kaspa"
    ): KaspaPublicIdentity {
        if (!isSignerNativeLoaded && NativeWalletSignerLibrary.isProductionNativeSignerRequired()) {
            NativeWalletSignerLibrary.requireLoaded("Kaspa identity derivation")
        }
        if (isSignerNativeLoaded) {
            val res = nativeDeriveKaspaPublicIdentity(mnemonicBytes, passphraseBytes, prefix)
            if (res.startsWith("OK:")) {
                val parts = res.substring(3).split("|")
                if (parts.size >= 2) {
                    val pubHex = parts[0]
                    val addr = parts[1]
                    val pubBytes = hexToBytes(pubHex)
                    return KaspaPublicIdentity(
                        publicKeyBytes = pubBytes,
                        publicKeyHex = pubHex,
                        kaspaAddress = addr
                    )
                }
            }
            val err = res.removePrefix("ERR:").ifBlank { "Native Kaspa identity derivation failed" }
            throw IllegalStateException(err)
        }
        check(!NativeWalletSignerLibrary.isProductionNativeSignerRequired()) {
            "Production Kotlin identity derivation fallback is disabled"
        }
        val phrase = String(mnemonicBytes, Charsets.UTF_8)
        val pass = if (passphraseBytes.isEmpty()) "" else String(passphraseBytes, Charsets.UTF_8)
        return deriveKaspaPublicIdentity(phrase, prefix, pass)
    }

    fun deriveKaspaPublicIdentityBytes(
        seedPhrase: String,
        prefix: String = "kaspa",
        passphraseBytes: ByteArray = ByteArray(0)
    ): KaspaPublicIdentity {
        if (!isSignerNativeLoaded && NativeWalletSignerLibrary.isProductionNativeSignerRequired()) {
            NativeWalletSignerLibrary.requireLoaded("Kaspa identity derivation")
        }
        return withDecryptedSeedBytes(seedPhrase) { mBytes ->
            if (isSignerNativeLoaded) {
                val res = nativeDeriveKaspaPublicIdentity(mBytes, passphraseBytes, prefix)
                if (res.startsWith("OK:")) {
                    val parts = res.substring(3).split("|")
                    if (parts.size >= 2) {
                        val pubHex = parts[0]
                        val addr = parts[1]
                        val pubBytes = hexToBytes(pubHex)
                        return@withDecryptedSeedBytes KaspaPublicIdentity(
                            publicKeyBytes = pubBytes,
                            publicKeyHex = pubHex,
                            kaspaAddress = addr
                        )
                    }
                    throw IllegalStateException("Malformed native Kaspa identity response")
                }
                throw IllegalStateException(
                    res.removePrefix("ERR:").ifBlank { "Native Kaspa identity derivation failed" }
                )
            }
            check(!NativeWalletSignerLibrary.isProductionNativeSignerRequired()) {
                "Production Kotlin identity derivation fallback is disabled"
            }
            val decryptedSeed = String(mBytes, Charsets.UTF_8)
            val passStr = if (passphraseBytes.isEmpty()) "" else String(passphraseBytes, Charsets.UTF_8)
            val kp = deriveKaspaKeyPair(decryptedSeed, prefix = prefix, passphrase = passStr)
            try {
                val pubCopy = kp.publicKeyBytes.copyOf()
                KaspaPublicIdentity(
                    publicKeyBytes = pubCopy,
                    publicKeyHex = kp.publicKeyHex,
                    kaspaAddress = kp.kaspaAddress
                )
            } finally {
                kp.wipe()
            }
        }
    }

    /**
     * Executes [block] inside an ephemeral, auto-zeroizing signing scope bound to an
     * authorized [com.example.data.AccountEntity]. Legacy insecure accounts fail closed.
     */
    fun <T> withEphemeralKaspaSigner(
        account: com.example.data.AccountEntity,
        prefix: String = "kaspa",
        passphrase: String = "",
        isAuthorizedMigration: Boolean = false,
        block: (KaspaSighashSigner) -> T
    ): T {
        val passBytes = passphrase.toByteArray(Charsets.UTF_8)
        return try {
            withEphemeralKaspaSignerBytes(
                account = account,
                prefix = prefix,
                passphraseBytes = passBytes,
                isAuthorizedMigration = isAuthorizedMigration,
                block = block
            )
        } finally {
            passBytes.fill(0)
        }
    }

    fun <T> withEphemeralKaspaSigner(
        account: com.example.data.AccountEntity,
        prefix: String = "kaspa",
        passphraseBytes: ByteArray,
        isAuthorizedMigration: Boolean = false,
        block: (KaspaSighashSigner) -> T
    ): T = withEphemeralKaspaSignerBytes(
        account = account,
        prefix = prefix,
        passphraseBytes = passphraseBytes,
        isAuthorizedMigration = isAuthorizedMigration,
        block = block
    )

    fun <T> withEphemeralKaspaSignerBytes(
        account: com.example.data.AccountEntity,
        prefix: String = "kaspa",
        passphraseBytes: ByteArray = ByteArray(0),
        isAuthorizedMigration: Boolean = false,
        block: (KaspaSighashSigner) -> T
    ): T {
        val expectedPub = account.publicKeyHex.trim().removePrefix("0x").removePrefix("0X").lowercase()
        val expectedNormalized = expectedPub.takeIf { it.matches(Regex("[0-9a-f]{64}")) }
        return withDecryptedSeedBytesForSigning(
            account = account,
            isAuthorizedMigration = isAuthorizedMigration
        ) { mBytes ->
            withEphemeralKaspaSignerWithSeedBytes(
                mBytes = mBytes,
                prefix = prefix,
                passphraseBytes = passphraseBytes,
                expectedPublicKeyHex = expectedNormalized,
                isAuthorizedMigration = isAuthorizedMigration,
                block = block
            )
        }
    }

    fun <T> withEphemeralKaspaSignerBytes(
        seedPhrase: String,
        prefix: String = "kaspa",
        passphraseBytes: ByteArray = ByteArray(0),
        expectedPublicKeyHex: String? = null,
        isAuthorizedMigration: Boolean = false,
        block: (KaspaSighashSigner) -> T
    ): T {
        return withDecryptedSeedBytesForSigning(
            seedPhrase = seedPhrase,
            isAuthorizedMigration = isAuthorizedMigration
        ) { mBytes ->
            withEphemeralKaspaSignerWithSeedBytes(
                mBytes = mBytes,
                prefix = prefix,
                passphraseBytes = passphraseBytes,
                expectedPublicKeyHex = expectedPublicKeyHex,
                isAuthorizedMigration = isAuthorizedMigration,
                block = block
            )
        }
    }

    fun <T> withEphemeralKaspaSigner(
        seedPhrase: String,
        prefix: String = "kaspa",
        passphrase: String = "",
        expectedPublicKeyHex: String? = null,
        isAuthorizedMigration: Boolean = false,
        block: (KaspaSighashSigner) -> T
    ): T {
        val passBytes = passphrase.toByteArray(Charsets.UTF_8)
        return try {
            withEphemeralKaspaSignerBytes(
                seedPhrase = seedPhrase,
                prefix = prefix,
                passphraseBytes = passBytes,
                expectedPublicKeyHex = expectedPublicKeyHex,
                isAuthorizedMigration = isAuthorizedMigration,
                block = block
            )
        } finally {
            passBytes.fill(0)
        }
    }

    fun <T> withEphemeralKaspaSigner(
        seedPhrase: String,
        prefix: String = "kaspa",
        passphraseBytes: ByteArray,
        expectedPublicKeyHex: String? = null,
        isAuthorizedMigration: Boolean = false,
        block: (KaspaSighashSigner) -> T
    ): T = withEphemeralKaspaSignerBytes(
        seedPhrase = seedPhrase,
        prefix = prefix,
        passphraseBytes = passphraseBytes,
        expectedPublicKeyHex = expectedPublicKeyHex,
        isAuthorizedMigration = isAuthorizedMigration,
        block = block
    )

    private fun <T> withEphemeralKaspaSignerWithSeedBytes(
        mBytes: ByteArray,
        prefix: String = "kaspa",
        passphraseBytes: ByteArray = ByteArray(0),
        expectedPublicKeyHex: String? = null,
        isAuthorizedMigration: Boolean = false,
        block: (KaspaSighashSigner) -> T
    ): T {
        if (!isSignerNativeLoaded && NativeWalletSignerLibrary.isProductionNativeSignerRequired()) {
            NativeWalletSignerLibrary.requireLoaded("Kaspa transaction/message signing")
        }
        if (isSignerNativeLoaded) {
            var sessionHandle: Long? = null
            var pubBytes = ByteArray(0)
            var closed = false
            try {
                val res = nativeOpenKaspaSigningSession(mBytes, passphraseBytes, prefix, expectedPublicKeyHex)
                if (res.startsWith("OK:")) {
                    val parts = res.substring(3).split("|")
                    if (parts.size >= 3) {
                        val handle = parts[0].toLong()
                        sessionHandle = handle
                        val pubHex = parts[1]
                        val addr = parts[2]
                        pubBytes = hexToBytes(pubHex)

                        val signer = object : KaspaSighashSigner {
                            override val publicKeyBytes: ByteArray get() = pubBytes.copyOf()
                            override val publicKeyHex: String = pubHex
                            override val kaspaAddress: String = addr

                            override fun signSighash(sighash32: ByteArray): String {
                                throw SecurityException(
                                    "Un-ticketed raw sighash signing is disabled; use signTransactionAuthorized with a verified approval ticket"
                                )
                            }

                            override fun signPersonalMessage(messageBytes: ByteArray): String {
                                throw SecurityException(
                                    "Un-ticketed personal message signing is disabled; use signPersonalMessageAuthorized with a verified approval ticket"
                                )
                            }

                            override fun signTransactionAuthorized(
                                ticket: String,
                                networkId: String,
                                txJson: String,
                                signInputsJson: String
                            ): org.json.JSONObject {
                                check(!closed) { "Ephemeral signing session has already been closed and scrubbed" }
                                SigningAuthorizationManager.verifyAndConsumeKaspaV1BudgetBinding(
                                    ticket,
                                    computeKaspaV1BudgetFingerprint(txJson)
                                )
                                try {
                                    verifyKaspaInputOwnershipAndRedeemScripts(txJson, signInputsJson, pubHex)
                                } catch (e: Throwable) {
                                    SigningAuthorizationManager.revoke(ticket)
                                    throw e
                                }
                                val txBytes = txJson.toByteArray(Charsets.UTF_8)
                                val signInputsBytes = signInputsJson.toByteArray(Charsets.UTF_8)
                                val sRes = try {
                                    nativeKaspaSignTransactionAuthorized(
                                        handle,
                                        ticket,
                                        networkId,
                                        txBytes,
                                        signInputsBytes
                                    )
                                } finally {
                                    txBytes.fill(0)
                                    signInputsBytes.fill(0)
                                }
                                if (sRes.startsWith("OK:")) {
                                    return org.json.JSONObject(sRes.substring(3))
                                }
                                val err = sRes.removePrefix("ERR:").ifBlank { "Authorized native Kaspa signing failed" }
                                if (err.contains("ticket", ignoreCase = true) || err.contains("approval", ignoreCase = true)) {
                                    throw SecurityException(err)
                                }
                                throw IllegalStateException(err)
                            }

                            override fun signPersonalMessageAuthorized(
                                ticket: String,
                                networkId: String,
                                messageBytes: ByteArray
                            ): String {
                                check(!closed) { "Ephemeral signing session has already been closed and scrubbed" }
                                val sRes = nativeKaspaSignPersonalMessageAuthorized(
                                    handle,
                                    ticket,
                                    networkId,
                                    messageBytes
                                )
                                if (sRes.startsWith("OK:")) {
                                    return sRes.substring(3)
                                }
                                val err = sRes.removePrefix("ERR:").ifBlank { "Authorized native personal message signing failed" }
                                if (err.contains("ticket", ignoreCase = true) || err.contains("approval", ignoreCase = true)) {
                                    throw SecurityException(err)
                                }
                                throw IllegalStateException(err)
                            }
                        }
                        return block(signer)
                    }
                    throw IllegalStateException("Malformed native Kaspa signing session response")
                } else if (res.startsWith("ERR:")) {
                    val errMsg = res.removePrefix("ERR:")
                    if (errMsg.contains("does not match the active wallet identity")) {
                        throw IllegalArgumentException(errMsg)
                    }
                    throw IllegalStateException(errMsg)
                } else {
                    throw IllegalStateException("Unexpected native Kaspa signing session response")
                }
            } finally {
                closed = true
                pubBytes.fill(0)
                sessionHandle?.let {
                    nativeCloseSigningSession(it)
                }
            }
        }

        check(!NativeWalletSignerLibrary.isProductionNativeSignerRequired()) {
            "Production Kotlin signing fallback is disabled"
        }
        val authorizedSeed = String(mBytes, Charsets.UTF_8)
        val passStr = if (passphraseBytes.isEmpty()) "" else String(passphraseBytes, Charsets.UTF_8)
        val kp = deriveKaspaKeyPair(
            authorizedSeed,
            prefix = prefix,
            passphrase = passStr,
            isAuthorizedMigration = isAuthorizedMigration
        )
        var secretBytes32 = ByteArray(0)
        var pubBytes = ByteArray(0)
        var closed = false
        return try {
            secretBytes32 = to32ByteArray(kp.privateKey)
            pubBytes = kp.publicKeyBytes.copyOf()
            val pubHex = kp.publicKeyHex
            val addr = kp.kaspaAddress
            kp.wipe()
            require(secretBytes32.any { it != 0.toByte() }) {
                "Derived signing key is invalid"
            }
            if (!expectedPublicKeyHex.isNullOrBlank()) {
                require(pubHex.equals(expectedPubKeyNormalized(expectedPublicKeyHex), ignoreCase = true)) {
                    "Derived signing key does not match the active wallet identity"
                }
            }
            val signer = object : KaspaSighashSigner {
                override val publicKeyBytes: ByteArray get() = pubBytes.copyOf()
                override val publicKeyHex: String = pubHex
                override val kaspaAddress: String = addr
                override fun signSighash(sighash32: ByteArray): String {
                    throw SecurityException(
                        "Un-ticketed raw sighash signing is disabled; use signTransactionAuthorized with a verified approval ticket"
                    )
                }
                override fun signPersonalMessage(messageBytes: ByteArray): String {
                    throw SecurityException(
                        "Un-ticketed personal message signing is disabled; use signPersonalMessageAuthorized with a verified approval ticket"
                    )
                }
            }
            block(signer)
        } finally {
            closed = true
            kp.wipe()
            secretBytes32.fill(0)
            pubBytes.fill(0)
        }
    }

    private fun expectedPubKeyNormalized(hex: String): String =
        hex.trim().removePrefix("0x").removePrefix("0X").lowercase()

    fun deriveKaspaKeyPair(
        seedPhrase: String,
        prefix: String = "kaspa",
        passphrase: String = "",
        isAuthorizedMigration: Boolean = false
    ): KaspaKeyPair {
        val decryptedSeed = getDecryptedSeed(seedPhrase)
        val seed = mnemonicToSeed(decryptedSeed, passphrase)
        var privKey = try {
            deriveKaspaPrivateKey(seed)
        } finally {
            java.util.Arrays.fill(seed, 0.toByte())
        }

        var pubPoint = pointMultiply(privKey, ECPoint.G)

        // Kaspa BIP-340 Schnorr convention: Ensure pubkey Y coordinate is even
        if (pubPoint.y.testBit(0)) {
            privKey = SECP256K1_N.subtract(privKey)
            pubPoint = ECPoint(pubPoint.x, SECP256K1_P.subtract(pubPoint.y))
        }

        val pubKey32 = to32ByteArray(pubPoint.x)
        val pubKeyHex = pubKey32.joinToString("") { "%02x".format(it) }
        val address = encodeRealKaspaAddress(pubKey32, prefix)

        return KaspaKeyPair(
            privateKey = privKey,
            publicKeyBytes = pubKey32,
            publicKeyHex = pubKeyHex,
            kaspaAddress = address
        )
    }

    private fun deriveKaspaKeyPairBytes(
        mnemonicBytes: ByteArray,
        passphraseBytes: ByteArray = ByteArray(0),
        prefix: String = "kaspa"
    ): KaspaKeyPair {
        val seed = mnemonicBytesToSeed(mnemonicBytes, passphraseBytes)
        var privKey = try {
            deriveKaspaPrivateKey(seed)
        } finally {
            java.util.Arrays.fill(seed, 0.toByte())
        }
        var pubPoint = pointMultiply(privKey, ECPoint.G)
        if (pubPoint.y.testBit(0)) {
            privKey = SECP256K1_N.subtract(privKey)
            pubPoint = ECPoint(pubPoint.x, SECP256K1_P.subtract(pubPoint.y))
        }
        val pubKey32 = to32ByteArray(pubPoint.x)
        val pubKeyHex = pubKey32.joinToString("") { "%02x".format(it) }
        val address = encodeRealKaspaAddress(pubKey32, prefix)
        return KaspaKeyPair(
            privateKey = privKey,
            publicKeyBytes = pubKey32,
            publicKeyHex = pubKeyHex,
            kaspaAddress = address
        )
    }

    fun deriveKaspaAddress(seedPhrase: String, prefix: String = "kaspa", passphrase: String = ""): String {
        val id = deriveKaspaPublicIdentity(seedPhrase, prefix = prefix, passphrase = passphrase)
        id.publicKeyBytes.fill(0)
        return id.kaspaAddress
    }

    // ==========================================
    // Kaspa Rusty Reference Blake2b-256 Implementation (RFC 7693 & kaspa-hashes)
    // ==========================================
    class Blake2b256(key: ByteArray? = null) {
        private val h = LongArray(8)
        private val buf = ByteArray(128)
        private var bufLen = 0
        private var t0 = 0L
        private var t1 = 0L

        companion object {
            val IV = longArrayOf(
                0x6a09e667f3bcc908UL.toLong(), 0xbb67ae8584caa73bUL.toLong(),
                0x3c6ef372fe94f82bUL.toLong(), 0xa54ff53a5f1d36f1UL.toLong(),
                0x510e527fade682d1UL.toLong(), 0x9b05688c2b3e6c1fUL.toLong(),
                0x1f83d9abfb41bd6bUL.toLong(), 0x5be0cd19137e2179UL.toLong()
            )

            private val SIGMA = arrayOf(
                intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
                intArrayOf(14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3),
                intArrayOf(11, 8, 12, 0, 5, 2, 15, 13, 10, 14, 3, 6, 7, 1, 9, 4),
                intArrayOf(7, 9, 3, 1, 13, 12, 11, 14, 2, 6, 5, 10, 4, 0, 15, 8),
                intArrayOf(9, 0, 5, 7, 2, 4, 10, 15, 14, 1, 11, 12, 6, 8, 3, 13),
                intArrayOf(2, 12, 6, 10, 0, 11, 8, 3, 4, 13, 7, 5, 15, 14, 1, 9),
                intArrayOf(12, 5, 1, 15, 14, 13, 4, 10, 0, 7, 6, 3, 9, 2, 8, 11),
                intArrayOf(13, 11, 7, 14, 12, 1, 3, 9, 5, 0, 15, 4, 8, 6, 2, 10),
                intArrayOf(6, 15, 14, 9, 11, 3, 0, 8, 12, 2, 13, 7, 1, 4, 10, 5),
                intArrayOf(10, 2, 8, 4, 7, 6, 1, 5, 15, 11, 9, 14, 3, 12, 13, 0),
                intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
                intArrayOf(14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3)
            )
        }

        init {
            val keyLen = key?.size ?: 0
            require(keyLen <= 64) { "Key size must not exceed 64 bytes" }
            for (i in 0 until 8) {
                h[i] = IV[i]
            }
            // Blake2b parameter block: digest length = 32, key length = keyLen, fanout = 1, depth = 1
            h[0] = h[0] xor 0x01010000L xor (keyLen.toLong() shl 8) xor 32L

            if (key != null && key.isNotEmpty()) {
                val keyBlock = ByteArray(128)
                System.arraycopy(key, 0, keyBlock, 0, key.size)
                update(keyBlock, 0, 128)
            }
        }

        private fun incrementCounter(inc: Long) {
            val old = t0
            t0 += inc
            if (java.lang.Long.compareUnsigned(t0, old) < 0) {
                t1++
            }
        }

        fun update(data: ByteArray, offset: Int = 0, length: Int = data.size) {
            var inOff = offset
            var inLen = length
            while (inLen > 0) {
                val fill = 128 - bufLen
                if (inLen > fill) {
                    System.arraycopy(data, inOff, buf, bufLen, fill)
                    bufLen += fill
                    incrementCounter(128L)
                    compress(buf, isLast = false)
                    bufLen = 0
                    inOff += fill
                    inLen -= fill
                } else {
                    System.arraycopy(data, inOff, buf, bufLen, inLen)
                    bufLen += inLen
                    inOff += inLen
                    inLen = 0
                }
            }
        }

        fun digest(): ByteArray {
            incrementCounter(bufLen.toLong())
            for (i in bufLen until 128) {
                buf[i] = 0
            }
            compress(buf, isLast = true)

            val out = ByteArray(32)
            for (i in 0 until 4) {
                val v = h[i]
                for (j in 0 until 8) {
                    out[i * 8 + j] = ((v ushr (j * 8)) and 0xffL).toByte()
                }
            }
            return out
        }

        private fun compress(block: ByteArray, isLast: Boolean) {
            val m = LongArray(16)
            for (i in 0 until 16) {
                var w = 0L
                for (j in 0 until 8) {
                    w = w or ((block[i * 8 + j].toLong() and 0xffL) shl (j * 8))
                }
                m[i] = w
            }

            val v = LongArray(16)
            for (i in 0 until 8) v[i] = h[i]
            for (i in 0 until 8) v[i + 8] = IV[i]
            v[12] = v[12] xor t0
            v[13] = v[13] xor t1
            if (isLast) {
                v[14] = v[14] xor -1L
            }

            for (r in 0 until 12) {
                val s = SIGMA[r]
                g(v, 0, 4, 8, 12, m[s[0]], m[s[1]])
                g(v, 1, 5, 9, 13, m[s[2]], m[s[3]])
                g(v, 2, 6, 10, 14, m[s[4]], m[s[5]])
                g(v, 3, 7, 11, 15, m[s[6]], m[s[7]])
                g(v, 0, 5, 10, 15, m[s[8]], m[s[9]])
                g(v, 1, 6, 11, 12, m[s[10]], m[s[11]])
                g(v, 2, 7, 8, 13, m[s[12]], m[s[13]])
                g(v, 3, 4, 9, 14, m[s[14]], m[s[15]])
            }

            for (i in 0 until 8) {
                h[i] = h[i] xor v[i] xor v[i + 8]
            }
        }

        private fun g(v: LongArray, a: Int, b: Int, c: Int, d: Int, x: Long, y: Long) {
            v[a] = v[a] + v[b] + x
            v[d] = java.lang.Long.rotateRight(v[d] xor v[a], 32)
            v[c] = v[c] + v[d]
            v[b] = java.lang.Long.rotateRight(v[b] xor v[c], 24)
            v[a] = v[a] + v[b] + y
            v[d] = java.lang.Long.rotateRight(v[d] xor v[a], 16)
            v[c] = v[c] + v[d]
            v[b] = java.lang.Long.rotateRight(v[b] xor v[c], 63)
        }
    }

    fun blake2b256(data: ByteArray, key: ByteArray? = null): ByteArray {
        val b = Blake2b256(key)
        b.update(data)
        return b.digest()
    }

    fun blake3(data: ByteArray): ByteArray {
        return Blake3.hash(data)
    }

    // Kaspa Rusty reference domain-separated personal message hash (KIP-5 / kaspa-hashes)
    fun kaspaPersonalMessageHash(message: ByteArray): ByteArray {
        val key = "PersonalMessageSigningHash".toByteArray(Charsets.UTF_8)
        return blake2b256(message, key)
    }

    // Kaspa Rusty reference domain-separated transaction sighash (rusty-kaspa / kaspa-consensus-core)
    fun kaspaTransactionSigningHash(txPayload: ByteArray): ByteArray {
        val key = "TransactionSigningHash".toByteArray(Charsets.UTF_8)
        return blake2b256(txPayload, key)
    }

    // Sign message according to rusty-kaspa standard:
    // 1. Hash with keyed Blake2b-256 using key "PersonalMessageSigningHash"
    // 2. Sign 32-byte digest with BIP-340 Schnorr on secp256k1
    fun signKaspaPersonalMessage(privateKey: java.math.BigInteger, message: ByteArray): String {
        val hash = kaspaPersonalMessageHash(message)
        return signSchnorr(privateKey, hash)
    }

    fun verifyKaspaPersonalMessage(signatureHex: String, message: ByteArray, pubKey32Bytes: ByteArray): Boolean {
        val hash = kaspaPersonalMessageHash(message)
        return verifySchnorrSignature(signatureHex, hash, pubKey32Bytes)
    }

    // Sign transaction according to rusty-kaspa standard:
    // 1. Hash with keyed Blake2b-256 using key "TransactionSigningHash"
    // 2. Sign 32-byte digest with BIP-340 Schnorr on secp256k1
    fun signKaspaTransaction(privateKey: java.math.BigInteger, txPayload: ByteArray): String {
        val sighash = kaspaTransactionSigningHash(txPayload)
        return signSchnorr(privateKey, sighash)
    }

    fun verifyKaspaTransaction(signatureHex: String, txPayload: ByteArray, pubKey32Bytes: ByteArray): Boolean {
        val sighash = kaspaTransactionSigningHash(txPayload)
        return verifySchnorrSignature(signatureHex, sighash, pubKey32Bytes)
    }

    // BIP-340 Domain Separated Tagged Hash used in Kaspa rusty-kaspa and kaspad
    fun taggedHash(tag: String, msg: ByteArray): ByteArray {
        val tagHash = sha256Raw(tag.toByteArray(Charsets.UTF_8))
        return sha256Raw(tagHash + tagHash + msg)
    }

    // BIP-340 Schnorr Signature generation strictly following Kaspa origin code (rusty-kaspa / kaspad)
    fun signSchnorr(privateKeyBytes: ByteArray, messageHash32: ByteArray, auxRand32: ByteArray? = null): String {
        require(privateKeyBytes.size == 32) { "Private key scalar must be 32 bytes" }
        val scalar = java.math.BigInteger(1, privateKeyBytes)
        return signSchnorr(scalar, messageHash32, auxRand32)
    }

    fun signSchnorr(privateKey: java.math.BigInteger, messageHash32: ByteArray, auxRand32: ByteArray? = null): String {
        var d = privateKey.mod(SECP256K1_N)
        var p = pointMultiply(d, ECPoint.G)
        if (p.y.testBit(0)) {
            d = SECP256K1_N.subtract(d)
            p = ECPoint(p.x, SECP256K1_P.subtract(p.y))
        }

        val dBytes = to32ByteArray(d)
        val pBytes = to32ByteArray(p.x)
        val a = auxRand32 ?: ByteArray(32)
        val t = ByteArray(32)
        var auxTagged = ByteArray(0)
        var nonceSeed = ByteArray(0)
        var rBytes = ByteArray(0)
        var challengeHash = ByteArray(0)
        var sBytes = ByteArray(0)

        try {
            // BIP-340 deterministic nonce generation using tagged hash
            auxTagged = taggedHash("BIP0340/aux", a)
            for (i in 0 until 32) {
                t[i] = (dBytes[i].toInt() xor auxTagged[i].toInt()).toByte()
            }
            nonceSeed = taggedHash("BIP0340/nonce", t + pBytes + messageHash32)
            var k = java.math.BigInteger(1, nonceSeed).mod(SECP256K1_N)
            if (k == java.math.BigInteger.ZERO) k = java.math.BigInteger.ONE

            var rPoint = pointMultiply(k, ECPoint.G)
            if (rPoint.y.testBit(0)) {
                k = SECP256K1_N.subtract(k)
                rPoint = ECPoint(rPoint.x, SECP256K1_P.subtract(rPoint.y))
            }

            rBytes = to32ByteArray(rPoint.x)
            challengeHash = taggedHash("BIP0340/challenge", rBytes + pBytes + messageHash32)
            val e = java.math.BigInteger(1, challengeHash).mod(SECP256K1_N)

            val s = k.add(e.multiply(d)).mod(SECP256K1_N)
            sBytes = to32ByteArray(s)

            val sig64 = rBytes + sBytes
            return sig64.joinToString("") { "%02x".format(it) }
        } finally {
            // Secure in-memory scrubbing/zeroization of all sensitive scalars, nonces, and tagged hashes
            dBytes.fill(0)
            t.fill(0)
            auxTagged.fill(0)
            nonceSeed.fill(0)
            challengeHash.fill(0)
            sBytes.fill(0)
            rBytes.fill(0)
        }
    }

    // BIP-340 Schnorr Signature verification strictly following Kaspa origin code (rusty-kaspa / kaspad)
    fun verifySchnorrSignature(signatureHex: String, messageHash32: ByteArray, pubKey32Bytes: ByteArray): Boolean {
        return try {
            val sigBytes = hexToBytes(signatureHex)
            if (sigBytes.size != 64) return false
            val rBytes = sigBytes.copyOfRange(0, 32)
            val sBytes = sigBytes.copyOfRange(32, 64)

            val r = java.math.BigInteger(1, rBytes)
            val s = java.math.BigInteger(1, sBytes)
            if (r >= SECP256K1_P || s >= SECP256K1_N) return false

            val px = java.math.BigInteger(1, pubKey32Bytes)
            val ySquared = px.pow(3).add(java.math.BigInteger.valueOf(7)).mod(SECP256K1_P)
            var py = ySquared.modPow(P_PLUS_1_OVER_4, SECP256K1_P)
            if (py.multiply(py).mod(SECP256K1_P) != ySquared) return false
            if (py.testBit(0)) {
                py = SECP256K1_P.subtract(py)
            }

            val pPoint = ECPoint(px, py)
            val challengeHash = taggedHash("BIP0340/challenge", rBytes + pubKey32Bytes + messageHash32)
            val e = java.math.BigInteger(1, challengeHash).mod(SECP256K1_N)

            val sG = pointMultiply(s, ECPoint.G)
            val negP = ECPoint(pPoint.x, SECP256K1_P.subtract(pPoint.y))
            val eP = pointMultiply(e, negP)
            val rPrime = pointAdd(sG, eP)

            if (rPrime.isInfinity) return false
            if (rPrime.y.testBit(0)) return false
            rPrime.x == r
        } catch (_: Exception) {
            false
        }
    }

    // Kaspa BlockDAG Cryptography & Schnorr Signature Verification (rusty-kaspa standard)
    fun verifyKaspaLinkProof(payload: String, url: String, pubKeyHex: String = "", providedSignature: String = ""): com.example.model.KaspaProof {
        val messageBytes = (payload + url).toByteArray(Charsets.UTF_8)
        val messageHash32 = kaspaPersonalMessageHash(messageBytes)
        
        var pubKey32: ByteArray? = null
        var isValid = false
        var kaspaAddr = "kaspa:unverified"
        var schnorrSig = providedSignature

        if (pubKeyHex.isNotBlank() && providedSignature.isNotBlank()) {
            try {
                val decodedPubKey = hexToBytes(pubKeyHex)
                if (decodedPubKey.size == 32) {
                    pubKey32 = decodedPubKey
                    isValid = verifySchnorrSignature(providedSignature, messageHash32, decodedPubKey)
                    kaspaAddr = encodeRealKaspaAddress(decodedPubKey, "kaspa")
                }
            } catch (e: Exception) {
                // Verification failed due to format error
            }
        }
        
        var txHash = "0x" + blake2b256(url.toByteArray(Charsets.UTF_8) + messageHash32).joinToString("") { "%02x".format(it) }
        var currentBlockHeight = 0L

        try {
            val request = okhttp3.Request.Builder()
                .url("https://api.kaspa.org/info/blockdag")
                .header("User-Agent", "DecentralNet-P2P/1.0")
                .build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val json = response.body?.string() ?: ""
                    val match = """"virtualDaaScore"\s*:\s*"?(\d+)"?""".toRegex().find(json)
                    if (match != null) {
                        currentBlockHeight = match.groupValues[1].toLong()
                    }
                }
            }
        } catch (_: Exception) {}

        if (isValid && kaspaAddr.startsWith("kaspa:") && kaspaAddr != "kaspa:unverified") {
            try {
                val request = okhttp3.Request.Builder()
                    .url("https://api.kaspa.org/addresses/$kaspaAddr/transactions?limit=1")
                    .header("User-Agent", "DecentralNet-P2P/1.0")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        val txJson = response.body?.string() ?: ""
                        val txMatch = """"transaction_id"\s*:\s*"([^"]+)"""".toRegex().find(txJson)
                        if (txMatch != null) {
                            txHash = txMatch.groupValues[1]
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        if (currentBlockHeight <= 0L) {
            currentBlockHeight = 550_000_000L + (System.currentTimeMillis() / 1000L)
        }

        return com.example.model.KaspaProof(
            address = kaspaAddr,
            blockDagTxHash = txHash,
            blockHeight = currentBlockHeight,
            schnorrSignature = schnorrSig,
            isVerified = isValid
        )
    }

    private val LOW_ENTROPY_BIP39_PREFIX_256: Set<String> = """abandon ability able about above absent absorb abstract absurd abuse access accident account accuse achieve acid acoustic acquire across act action actor actress actual adapt add addict address adjust admit adult advance advice aerobic affair afford afraid again age agent agree ahead aim air airport aisle alarm album alcohol alert alien all alley allow almost alone alpha already also alter always amateur amazing among amount amused analyst anchor ancient anger angle angry animal ankle announce annual another answer antenna antique anxiety any apart apology appear apple approve april arch arctic area arena argue arm armed armor army around arrange arrest arrive arrow art artefact artist artwork ask aspect assault asset assist assume asthma athlete atom attack attend attitude attract auction audit august aunt author auto autumn average avocado avoid awake aware away awesome awful awkward axis baby bachelor bacon badge bag balance balcony ball bamboo banana banner bar barely bargain barrel base basic basket battle beach bean beauty because become beef before begin behave behind believe below belt bench benefit best betray better between beyond bicycle bid bike bind biology bird birth bitter black blade blame blanket blast bleak bless blind blood blossom blouse blue blur blush board boat body boil bomb bone bonus book boost border boring borrow boss bottom bounce box boy bracket brain brand brass brave bread breeze brick bridge brief bright bring brisk broccoli broken bronze broom brother brown brush bubble buddy budget buffalo build bulb bulk bullet bundle bunker burden burger burst bus business busy butter buyer buzz cabbage cabin cable"""
        .trim()
        .split(Regex("\\s+"))
        .also { words ->
            check(words.size == 256 && words.toSet().size == 256) {
                }
        }
        .toSet()

    private const val LEGACY_GENERATOR_CUTOFF_UTC_MS = 1_792_195_200_000L

    fun isValidBip39Mnemonic(mnemonic: String): Boolean {
        val words = mnemonic.trim().lowercase().split(Regex("\\s+"))
        if (words.size != 12 && words.size != 15 && words.size != 18 &&
            words.size != 21 && words.size != 24
        ) return false
        return try {
            org.web3j.crypto.MnemonicUtils.validateMnemonic(words.joinToString(" "))
        } catch (_: Throwable) {
            false
        }
    }

    fun generateMnemonic(): String {
        val entropy = ByteArray(16)
        java.security.SecureRandom().nextBytes(entropy)
        return try {
            org.web3j.crypto.MnemonicUtils.generateMnemonic(entropy).also { mnemonic ->
                check(isValidBip39Mnemonic(mnemonic) && mnemonic.trim().split(Regex("\\s+")).size == 12) {
                }
            }
        } finally {
            java.util.Arrays.fill(entropy, 0.toByte())
        }
    }

    private fun normalizeAsciiSeedBytes(rawBytes: ByteArray): ByteArray {
        val out = ByteArray(rawBytes.size)
        var outIdx = 0
        var inWord = false
        for (b in rawBytes) {
            val c = b.toInt() and 0xff
            val isSep = c == ' '.code || c == ','.code || c == '\n'.code || c == '\r'.code || c == '\t'.code
            if (isSep) {
                if (inWord && outIdx > 0) {
                    out[outIdx++] = ' '.code.toByte()
                    inWord = false
                }
            } else {
                val lower = if (c in 'A'.code..'Z'.code) (c + 32) else c
                out[outIdx++] = lower.toByte()
                inWord = true
            }
        }
        val finalLen = if (outIdx > 0 && out[outIdx - 1] == ' '.code.toByte()) outIdx - 1 else outIdx
        val trimmed = out.copyOfRange(0, finalLen)
        out.fill(0)
        return trimmed
    }

    private fun countAndValidateSeedWordsBytes(normalized: ByteArray): Int {
        if (normalized.isEmpty()) return 0
        var count = 1
        for (b in normalized) {
            val c = b.toInt() and 0xff
            if (c == ' '.code) {
                count++
            } else if (c !in 'a'.code..'z'.code) {
                return -1
            }
        }
        return count
    }

    private fun hasLegacyMnemonicFingerprintBytes(normalized: ByteArray): Boolean {
        val count = countAndValidateSeedWordsBytes(normalized)
        if (count != 12) return false
        var start = 0
        for (i in 0..normalized.size) {
            if (i == normalized.size || normalized[i] == ' '.code.toByte()) {
                val word = String(normalized, start, i - start, Charsets.US_ASCII)
                if (word !in LOW_ENTROPY_BIP39_PREFIX_256) return false
                start = i + 1
            }
        }
        return true
    }

    fun <T> withDecryptedSeedBytes(
        seedPhrase: String,
        keyPhrase: String = "",
        block: (ByteArray) -> T
    ): T {
        val rawTrimmed = seedPhrase.trim()
        if (rawTrimmed.isBlank()) {
            return block(ByteArray(0))
        }

        // Fast check without copying an already-encrypted base64 blob through normalization if it isn't plaintext spaces
        val hasRawWords = rawTrimmed.indexOf(' ') >= 0 || rawTrimmed.indexOf(',') >= 0 ||
            rawTrimmed.indexOf('\n') >= 0 || rawTrimmed.indexOf('\t') >= 0
        if (hasRawWords) {
            val rawBytes = rawTrimmed.toByteArray(Charsets.UTF_8)
            val norm = try {
                normalizeAsciiSeedBytes(rawBytes)
            } finally {
                rawBytes.fill(0)
            }
            val wc = countAndValidateSeedWordsBytes(norm)
            if (wc in 12..24) {
                return try {
                    block(norm)
                } finally {
                    norm.fill(0)
                }
            }
            norm.fill(0)
        }

        return try {
            withDecryptedAes256Bytes(rawTrimmed, keyPhrase = keyPhrase) { decryptedBytes ->
                val norm = normalizeAsciiSeedBytes(decryptedBytes)
                try {
                    val wc = countAndValidateSeedWordsBytes(norm)
                    require(wc in 12..24) { "Decrypted wallet recovery phrase is invalid" }
                    block(norm)
                } finally {
                    norm.fill(0)
                }
            }
        } catch (error: Exception) {
            throw IllegalStateException(
                "Unable to decrypt wallet recovery phrase; refusing to derive keys from encrypted storage",
                error
            )
        }
    }

    fun getDecryptedSeed(seedPhrase: String, keyPhrase: String = ""): String =
        withDecryptedSeedBytes(seedPhrase, keyPhrase = keyPhrase) { bytes ->
            if (bytes.isEmpty()) "" else String(bytes, Charsets.UTF_8)
        }

    fun deriveKeyPairFromSeed(seedPhrase: String, passphrase: String = ""): java.security.KeyPair {
        throw SecurityException(
            "Direct KeyPair extraction from wallet recovery phrase is disabled; use deriveKaspaPublicIdentity or ephemeral native signing"
        )
    }

    internal fun signMessageAuthorizedBytes(
        messageBytes: ByteArray,
        seedPhrase: String,
        authReceipt: SigningAuthorizationManager.FreshAuthReceipt,
        networkId: String = "kaspa",
        prefix: String = "kaspa",
        passphraseBytes: ByteArray = ByteArray(0),
        expectedPublicKeyHex: String? = null,
        isAuthorizedMigration: Boolean = false
    ): String {
        val reviewHash = computeKaspaPersonalMessageReviewHash(messageBytes)
        return withEphemeralKaspaSignerBytes(
            seedPhrase = seedPhrase,
            prefix = prefix,
            passphraseBytes = passphraseBytes,
            expectedPublicKeyHex = expectedPublicKeyHex,
            isAuthorizedMigration = isAuthorizedMigration
        ) { signer ->
            SigningAuthorizationManager.withTicket(
                receipt = authReceipt,
                opType = SigningAuthorizationManager.OperationType.KASPA_PERSONAL_MSG,
                walletIdentity = signer.publicKeyHex,
                networkId = networkId,
                reviewHash = reviewHash
            ) { ticket ->
                signer.signPersonalMessageAuthorized(ticket, networkId, messageBytes)
            }
        }
    }

    internal fun signMessageAuthorized(
        message: String,
        seedPhrase: String,
        authReceipt: SigningAuthorizationManager.FreshAuthReceipt,
        networkId: String = "kaspa",
        prefix: String = "kaspa",
        passphraseBytes: ByteArray = ByteArray(0),
        expectedPublicKeyHex: String? = null,
        isAuthorizedMigration: Boolean = false
    ): String {
        val msgBytes = message.toByteArray(Charsets.UTF_8)
        return try {
            signMessageAuthorizedBytes(
                messageBytes = msgBytes,
                seedPhrase = seedPhrase,
                authReceipt = authReceipt,
                networkId = networkId,
                prefix = prefix,
                passphraseBytes = passphraseBytes,
                expectedPublicKeyHex = expectedPublicKeyHex,
                isAuthorizedMigration = isAuthorizedMigration
            )
        } finally {
            msgBytes.fill(0)
        }
    }

    fun signMessage(message: String, seedPhrase: String, passphrase: String = ""): String {
        throw SecurityException(
            "Unticketed Kaspa personal message signing is disabled; use signMessageAuthorized with FreshAuthReceipt"
        )
    }

    fun verifyMessage(message: String, signatureHex: String, pubKey32Bytes: ByteArray): Boolean {
        val msgBytes = message.toByteArray(Charsets.UTF_8)
        return try {
            verifyKaspaPersonalMessage(signatureHex, msgBytes, pubKey32Bytes)
        } finally {
            msgBytes.fill(0)
        }
    }

    fun signTransaction(txPayload: String, seedPhrase: String, passphrase: String = ""): String {
        throw SecurityException(
            "Unticketed Kaspa transaction signing is disabled; use KaspaTransactionEngine.signTransactionAuthorized with a verified ticket"
        )
    }

    fun verifyTransaction(txPayload: String, signatureHex: String, pubKey32Bytes: ByteArray): Boolean {
        val payloadBytes = txPayload.toByteArray(Charsets.UTF_8)
        return try {
            verifyKaspaTransaction(signatureHex, payloadBytes, pubKey32Bytes)
        } finally {
            payloadBytes.fill(0)
        }
    }

    fun hasLegacyMnemonicFingerprint(decryptedSeed: String): Boolean {
        val raw = decryptedSeed.trim().lowercase(java.util.Locale.ROOT).toByteArray(Charsets.UTF_8)
        return try {
            val norm = normalizeAsciiSeedBytes(raw)
            try {
                hasLegacyMnemonicFingerprintBytes(norm)
            } finally {
                norm.fill(0)
            }
        } finally {
            raw.fill(0)
        }
    }

    fun isLegacyWallet(
        account: com.example.data.AccountEntity?,
        decryptedSeed: String? = null
    ): Boolean {
        if (account == null) return false
        if (account.accountType == "GOOGLE_ZK_BRIDGE") return true
        if (decryptedSeed != null) {
            return decryptedSeed.isNotBlank() && hasLegacyMnemonicFingerprint(decryptedSeed)
        }
        return runCatching {
            withDecryptedSeedBytes(account.seedPhrase) { bytes ->
                bytes.isNotEmpty() && hasLegacyMnemonicFingerprintBytes(bytes)
            }
        }.getOrDefault(false)
    }

    fun isLegacySeed(seedPhraseOrDecrypted: String): Boolean =
        runCatching {
            withDecryptedSeedBytes(seedPhraseOrDecrypted) { bytes ->
                bytes.isNotEmpty() && hasLegacyMnemonicFingerprintBytes(bytes)
            }
        }.getOrDefault(false)

    fun <T> withDecryptedSeedBytesForSigning(
        account: com.example.data.AccountEntity,
        keyPhrase: String = "",
        isAuthorizedMigration: Boolean = false,
        block: (ByteArray) -> T
    ): T {
        if (account.accountType == "GOOGLE_ZK_BRIDGE" && !isAuthorizedMigration) {
            throw IllegalStateException(
                "Legacy insecure wallet detected. All signing actions are blocked. " +
                    "You must migrate your balance to a new secure wallet."
            )
        }
        return withDecryptedSeedBytes(account.seedPhrase, keyPhrase = keyPhrase) { bytes ->
            if (hasLegacyMnemonicFingerprintBytes(bytes) && !isAuthorizedMigration) {
                throw IllegalStateException(
                    "Legacy insecure wallet detected. All signing actions are blocked. " +
                        "You must migrate your balance to a new secure wallet."
                )
            }
            block(bytes)
        }
    }

    fun <T> withDecryptedSeedBytesForSigning(
        seedPhrase: String,
        account: com.example.data.AccountEntity? = null,
        keyPhrase: String = "",
        isAuthorizedMigration: Boolean = false,
        block: (ByteArray) -> T
    ): T {
        if (account != null && account.accountType == "GOOGLE_ZK_BRIDGE" && !isAuthorizedMigration) {
            throw IllegalStateException(
                "Legacy insecure wallet detected. All signing actions are blocked. " +
                    "You must migrate your balance to a new secure wallet."
            )
        }
        return withDecryptedSeedBytes(seedPhrase, keyPhrase = keyPhrase) { bytes ->
            val legacy = hasLegacyMnemonicFingerprintBytes(bytes)
            if (legacy && !isAuthorizedMigration) {
                throw IllegalStateException(
                    "Legacy insecure wallet detected. All signing actions are blocked. " +
                        "You must migrate your balance to a new secure wallet."
                )
            }
            block(bytes)
        }
    }

    // Deliberately no String-returning signing recovery API. Callers must use
    // withDecryptedSeedBytesForSigning and wipe any derived byte buffers in finally.
    fun deriveDecentralizedAccount(
        customHandle: String? = null,
        seedMnemonic: String? = null,
        networkPrefix: String = "kaspatest",
        passphrase: String = "",
        encryptionKeyPhrase: String = "",
        accountType: String = "DECENTRALIZED_NATIVE",
        requireUserAuth: Boolean = true
    ): com.example.data.AccountEntity {
        val passBytes = passphrase.toByteArray(Charsets.UTF_8)
        return try {
            deriveDecentralizedAccount(
                customHandle = customHandle,
                seedMnemonic = seedMnemonic,
                networkPrefix = networkPrefix,
                passphraseBytes = passBytes,
                encryptionKeyPhrase = encryptionKeyPhrase,
                accountType = accountType,
                requireUserAuth = requireUserAuth
            )
        } finally {
            passBytes.fill(0)
        }
    }

    fun deriveDecentralizedAccount(
        customHandle: String? = null,
        seedMnemonic: String? = null,
        networkPrefix: String = "kaspatest",
        passphraseBytes: ByteArray,
        encryptionKeyPhrase: String = "",
        accountType: String = "DECENTRALIZED_NATIVE",
        requireUserAuth: Boolean = true
    ): com.example.data.AccountEntity {
        if (!isSignerNativeLoaded && NativeWalletSignerLibrary.isProductionNativeSignerRequired()) {
            NativeWalletSignerLibrary.requireLoaded("Kaspa decentralized account derivation")
        }
        val createdAt = System.currentTimeMillis()
        val withMnemonicBytes: ((ByteArray) -> com.example.data.AccountEntity) -> com.example.data.AccountEntity =
            if (seedMnemonic != null) {
                { block -> withDecryptedSeedBytes(seedMnemonic, keyPhrase = encryptionKeyPhrase, block = block) }
            } else {
                { block ->
                    val gen = generateMnemonic()
                    val rawBytes = gen.toByteArray(Charsets.UTF_8)
                    val norm = normalizeAsciiSeedBytes(rawBytes)
                    rawBytes.fill(0)
                    try {
                        block(norm)
                    } finally {
                        norm.fill(0)
                    }
                }
            }

        return withMnemonicBytes { mnemonicBytes ->
            val encryptedMnemonic = encryptAes256Bytes(
                mnemonicBytes,
                keyPhrase = encryptionKeyPhrase,
                requireUserAuth = requireUserAuth
            )
            if (isSignerNativeLoaded) {
                val nativeResOrNull = try {
                    nativeGenerateKaspaZkProof(
                        mnemonicBytes = mnemonicBytes,
                        passphraseBytes = passphraseBytes,
                        customHandle = customHandle,
                        prefix = networkPrefix,
                        timestampMs = createdAt
                    )
                } catch (_: UnsatisfiedLinkError) {
                    null
                }
                if (nativeResOrNull != null) {
                    if (!nativeResOrNull.startsWith("OK:")) {
                        throw IllegalStateException(
                            nativeResOrNull.removePrefix("ERR:").ifBlank { "Native Kaspa ZK account derivation failed" }
                        )
                    }
                    val obj = org.json.JSONObject(nativeResOrNull.substring(3))
                    val zkJsonObj = obj.getJSONObject("zkProof")
                    return@withMnemonicBytes com.example.data.AccountEntity(
                        did = obj.getString("did"),
                        handle = obj.getString("handle"),
                        kaspaAddress = obj.getString("kaspaAddress"),
                        peerId = obj.getString("peerId"),
                        publicKeyHex = obj.getString("publicKeyHex"),
                        seedPhrase = encryptedMnemonic,
                        accountType = accountType,
                        zkProofJson = zkJsonObj.toString(),
                        createdAt = createdAt,
                        isActive = true
                    )
                }
                // Prebuilt native library lacks nativeGenerateKaspaZkProof symbol:
                // derive public identity in Rust's Zeroizing buffer and generate the Schnorr ZKP
                // using wiped ephemeral byte buffers verified against the Rust identity.
                val idRes = nativeDeriveKaspaPublicIdentity(mnemonicBytes, passphraseBytes, networkPrefix)
                if (!idRes.startsWith("OK:")) {
                    throw IllegalStateException(
                        idRes.removePrefix("ERR:").ifBlank { "Native Kaspa identity derivation failed" }
                    )
                }
                val idParts = idRes.substring(3).split("|")
                require(idParts.size >= 2) { "Malformed native Kaspa identity response" }
                val nativePubHex = idParts[0]
                val nativeAddr = idParts[1]
                val kaspaKey = deriveKaspaKeyPairBytes(mnemonicBytes, passphraseBytes, prefix = networkPrefix)
                return@withMnemonicBytes try {
                    require(kaspaKey.publicKeyHex.equals(nativePubHex, ignoreCase = true)) {
                        "Derived ZK proof key does not match native Kaspa identity"
                    }
                    val did = "did:key:z6Mku" + nativePubHex.take(38)
                    val peerId = "12D3KooW" + nativePubHex.take(24)
                    val handle = customHandle?.trim()?.ifBlank { null }
                        ?: "Kaspa Account (${nativeAddr.takeLast(6)})"
                    val zkProof = com.example.network.zk.ZkProofEngine.generateZkProof(
                        privateKey = kaspaKey.privateKey,
                        statement = "zk-identity:${did}|${nativeAddr}|account:$handle"
                    )
                    com.example.data.AccountEntity(
                        did = did,
                        handle = handle,
                        kaspaAddress = nativeAddr,
                        peerId = peerId,
                        publicKeyHex = nativePubHex,
                        seedPhrase = encryptedMnemonic,
                        accountType = accountType,
                        zkProofJson = zkProof.toJsonString(),
                        createdAt = createdAt,
                        isActive = true
                    )
                } finally {
                    kaspaKey.wipe()
                }
            }

            check(!NativeWalletSignerLibrary.isProductionNativeSignerRequired()) {
                "Production Kotlin ZK identity fallback is disabled"
            }
            val kaspaKey = deriveKaspaKeyPairBytes(mnemonicBytes, passphraseBytes, prefix = networkPrefix)
            try {
                val did = "did:key:z6Mku" + kaspaKey.publicKeyHex.take(38)
                val peerId = "12D3KooW" + kaspaKey.publicKeyHex.take(24)
                val handle = customHandle?.trim()?.ifBlank { null }
                    ?: "Kaspa Account (${kaspaKey.kaspaAddress.takeLast(6)})"
                val zkProof = com.example.network.zk.ZkProofEngine.generateZkProof(
                    privateKey = kaspaKey.privateKey,
                    statement = "zk-identity:${did}|${kaspaKey.kaspaAddress}|account:$handle"
                )
                com.example.data.AccountEntity(
                    did = did,
                    handle = handle,
                    kaspaAddress = kaspaKey.kaspaAddress,
                    peerId = peerId,
                    publicKeyHex = kaspaKey.publicKeyHex,
                    seedPhrase = encryptedMnemonic,
                    accountType = accountType,
                    zkProofJson = zkProof.toJsonString(),
                    createdAt = createdAt,
                    isActive = true
                )
            } finally {
                kaspaKey.wipe()
            }
        }
    }

    fun legacyWalletWarning(
        storedSeed: String,
        createdAt: Long,
        accountType: String = "DECENTRALIZED_NATIVE"
    ): String? {
        if (accountType == "GOOGLE_ZK_BRIDGE") return "compromised"
        if (storedSeed.isBlank()) return null
        val isLowEntropy = runCatching {
            withDecryptedSeedBytes(storedSeed) { bytes ->
                hasLegacyMnemonicFingerprintBytes(bytes)
            }
        }.getOrDefault(false)
        if (!isLowEntropy) return null

        return if (createdAt <= LEGACY_GENERATOR_CUTOFF_UTC_MS) {
            "made with a non-secure generator, move your funds now"
        } else {
            "old wallet format, please move your funds"
        }
    }

}


