package com.example.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.example.BuildConfig
import com.example.network.CryptoUtils
import com.example.network.NativeWalletSignerLibrary
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Keystore-backed persistence and bounded HTTPS transport for the Rust policy engine. */
class ThreatPolicyAndroid private constructor(context: Context) {
    private val app = context.applicationContext
    private val file = AtomicFile(File(app.filesDir, "threat-policy-v1.bin"))
    private val lock = Any()

    companion object {
        private const val KEY_ALIAS = "kaspa.wallet.threat-policy.aes256gcm.v1"
        private const val AAD = "kaspa-wallet/threat-policy/v1"
        private const val MAX_STATE = 4 * 1024 * 1024
        private const val MAX_FEED = 2 * 1024 * 1024
        @Volatile private var instance: ThreatPolicyAndroid? = null

        fun initialize(context: Context): ThreatPolicyAndroid =
            instance ?: synchronized(this) {
                instance ?: ThreatPolicyAndroid(context).also {
                    it.restoreBeforeWalletUse()
                    instance = it
                }
            }
    }

    private fun key(create: Boolean): SecretKey? {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        if (!create) return null
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .setUserAuthenticationRequired(false)
                .build()
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: ByteArray): ByteArray {
        require(plain.size <= MAX_STATE)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true) ?: error("Android Keystore key unavailable"))
        cipher.updateAAD(AAD.toByteArray(Charsets.UTF_8))
        val encrypted = cipher.doFinal(plain)
        val nonce = cipher.iv
        check(nonce.size == 12)
        return byteArrayOf(1) + nonce + encrypted
    }

    private fun decrypt(envelope: ByteArray): ByteArray {
        require(envelope.size in 29..(MAX_STATE + 64) && envelope[0].toInt() == 1)
        val secret = key(false) ?: error("Threat state key is missing")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(128, envelope.copyOfRange(1, 13)))
        cipher.updateAAD(AAD.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(envelope.copyOfRange(13, envelope.size))
    }

    private fun persistFromRust() = synchronized(lock) {
        val plain = CryptoUtils.exportThreatPolicyStateNative()
        require(plain.size <= MAX_STATE)
        try {
            val sealed = encrypt(plain)
            val output = file.startWrite()
            try {
                output.write(sealed)
                file.finishWrite(output)
            } catch (error: Throwable) {
                file.failWrite(output)
                throw error
            } finally {
                sealed.fill(0)
            }
        } finally {
            plain.fill(0)
        }
    }

    /** Must complete before wallet signing is enabled. Missing/corrupt state fails closed. */
    private fun restoreBeforeWalletUse() = synchronized(lock) {
        NativeWalletSignerLibrary.requireLoaded("threat-policy initialization")
        if (!file.baseFile.exists()) {
            // New installation: initialize the native policy before any wallet
            // signing entrypoint can be used, then persist the encrypted state.
            CryptoUtils.initializeEmptyThreatPolicyNative()
            persistFromRust()
            return
        }
        val sealed = file.openRead().use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(out.size() + count <= MAX_STATE + 64) { "Encrypted threat state exceeds limit" }
                out.write(buffer, 0, count)
            }
            out.toByteArray()
        }
        val plain = decrypt(sealed)
        try {
            CryptoUtils.loadThreatPolicyStateNative(plain)
        } finally {
            plain.fill(0)
            sealed.fill(0)
        }
    }

    /** Downloads a signed binary payload and detached SLH-DSA signature over HTTPS. */
    fun refreshFeed(): Result<Unit> = runCatching {
        val endpoint = BuildConfig.THREAT_FEED_URL.trim()
        require(endpoint.startsWith("https://", ignoreCase = true)) {
            "Threat-feed HTTPS endpoint is not configured in this release"
        }
        val payload = download(endpoint, MAX_FEED)
        val signature = download("$endpoint.sig", 256 * 1024)
        try {
            CryptoUtils.installThreatFeedNative(payload, signature)
            persistFromRust()
        } finally {
            payload.fill(0)
            signature.fill(0)
        }
    }

    /** Root public key comes from release configuration, never from the feed. */
    fun enrollFeedKey(enrollmentJson: ByteArray, rootSignature: ByteArray): Result<Unit> = runCatching {
        val rootHex = BuildConfig.THREAT_FEED_ROOT_PUBLIC_KEY_HEX.trim()
        require(rootHex.matches(Regex("(?i)[0-9a-f]{128}"))) {
            "Threat-feed root public key is not provisioned in this release"
        }
        val value = JSONObject(String(enrollmentJson, Charsets.UTF_8))
        val key = hex(value.getString("public_key"))
        CryptoUtils.enrollThreatFeedKeyNative(
            hex(rootHex), key, value.getLong("generation"),
            value.getLong("not_before"), value.getLong("expires_at"), rootSignature
        )
        persistFromRust()
    }

    /** Rotate the active feed key only when both the old key and provisioned root authorize it. */
    fun rotateFeedKey(
        enrollmentJson: ByteArray,
        oldKeySignature: ByteArray,
        rootSignature: ByteArray
    ): Result<Unit> = runCatching {
        val rootHex = BuildConfig.THREAT_FEED_ROOT_PUBLIC_KEY_HEX.trim()
        require(rootHex.matches(Regex("(?i)[0-9a-f]{128}"))) {
            "Threat-feed root public key is not provisioned in this release"
        }
        val value = JSONObject(String(enrollmentJson, Charsets.UTF_8))
        val key = hex(value.getString("public_key"))
        CryptoUtils.rotateThreatFeedKeyNative(
            hex(rootHex), key, value.getLong("generation"),
            value.getLong("not_before"), value.getLong("expires_at"),
            oldKeySignature, rootSignature
        )
        persistFromRust()
    }

    fun blockAddress(address: String, reason: String): Result<Unit> = runCatching {
        CryptoUtils.blockThreatAddressNative(address, reason)
        persistFromRust()
    }

    fun reportAddress(address: String, note: String): Result<Unit> = runCatching {
        CryptoUtils.reportThreatAddressNative(address, note)
        persistFromRust()
    }

    private fun download(raw: String, limit: Int): ByteArray {
        val url = URL(raw)
        require(url.protocol.equals("https", true))
        val request = url.openConnection() as HttpURLConnection
        request.connectTimeout = 8_000
        request.readTimeout = 12_000
        request.instanceFollowRedirects = false
        request.requestMethod = "GET"
        request.setRequestProperty("Accept", "application/octet-stream")
        try {
            check(request.responseCode == HttpURLConnection.HTTP_OK) {
                "Threat-feed server returned HTTP ${request.responseCode}"
            }
            val declared = request.contentLengthLong
            require(declared in 1..limit.toLong()) { "Threat-feed content length is invalid" }
            return request.inputStream.use { input ->
                val out = ByteArrayOutputStream(declared.toInt())
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= limit) { "Threat-feed response exceeds limit" }
                    out.write(buffer, 0, count)
                }
                require(total == declared.toInt()) { "Threat-feed response is truncated" }
                out.toByteArray()
            }
        } finally {
            request.disconnect()
        }
    }

    private fun hex(value: String): ByteArray {
        require(value.isNotEmpty() && value.length % 2 == 0 && value.matches(Regex("(?i)[0-9a-f]+")))
        return ByteArray(value.length / 2) { index ->
            value.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }
}
