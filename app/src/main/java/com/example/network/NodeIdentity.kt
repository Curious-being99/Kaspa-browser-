package com.example.network

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.security.MessageDigest
import java.security.spec.X509EncodedKeySpec
import java.security.KeyFactory
import java.util.Base64

object NodeIdentity {
    private const val KEY_ALIAS = "kazium_node_identity_ed25519_v1"
    private const val DOMAIN = "kazium-p2p-auth-v1"

    private fun keyPair(): KeyPair {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!store.containsAlias(KEY_ALIAS)) {
            val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
            generator.initialize(KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
            ).setAlgorithmParameterSpec(java.security.spec.ECGenParameterSpec("secp256r1"))
             .setDigests(KeyProperties.DIGEST_SHA256).build())
            generator.generateKeyPair()
        }
        return KeyPair(store.getCertificate(KEY_ALIAS).publicKey, store.getKey(KEY_ALIAS, null) as java.security.PrivateKey)
    }

    fun publicKeyBase64(): String = Base64.getEncoder().encodeToString(keyPair().public.encoded)

    fun peerId(): String = "kz1" + MessageDigest.getInstance("SHA-256")
        .digest(keyPair().public.encoded).joinToString("") { "%02x".format(it) }

    fun sign(message: ByteArray): String {
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(keyPair().private)
        signer.update(message)
        return Base64.getEncoder().encodeToString(signer.sign())
    }

    fun verify(publicKeyBase64: String, message: ByteArray, signatureBase64: String): Boolean = try {
        val keyBytes = Base64.getDecoder().decode(publicKeyBase64)
        val publicKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(keyBytes))
        val verifier = Signature.getInstance("SHA256withECDSA")
        verifier.initVerify(publicKey)
        verifier.update(message)
        verifier.verify(Base64.getDecoder().decode(signatureBase64))
    } catch (_: Exception) { false }

    fun peerIdForPublicKey(publicKeyBase64: String): String {
        val bytes = Base64.getDecoder().decode(publicKeyBase64)
        return "kz1" + MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
    }

    fun signedTranscript(firstNonce: String, secondNonce: String): ByteArray =
        "$DOMAIN|$firstNonce|$secondNonce".toByteArray(Charsets.UTF_8)

    fun nonce(): String = Base64.getEncoder().encodeToString(ByteArray(32).also { java.security.SecureRandom().nextBytes(it) })
}
