package com.example.utils

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.network.SigningAuthorizationManager
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Expert Biometric Authentication Helper.
 * Utilizes standard Android BiometricPrompt (via AndroidX) to interact directly with hardware
 * fingerprint, face, or iris sensors, or fallback to device PIN/Pattern/Password.
 */
object BiometricAuthHelper {

    fun Context.findFragmentActivity(): FragmentActivity? {
        var ctx = this
        while (ctx is ContextWrapper) {
            if (ctx is FragmentActivity) return ctx
            ctx = ctx.baseContext
        }
        return null
    }

    /**
     * Checks if any secure hardware biometric or device lock is configured on the device.
     */
    fun isDeviceLockAvailable(context: Context): Boolean {
        val biometricManager = BiometricManager.from(context)
        val result = biometricManager.canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        )
        return result == BiometricManager.BIOMETRIC_SUCCESS
    }

    /**
     * Triggers hardware-backed biometric/device credential prompt specifically for unlocking UI
     * lock overlays. Does NOT issue a signing authorization receipt.
     */
    fun authenticateWithBiometricOrDeviceLock(
        context: Context,
        title: String = "Unlock Kaspa Account",
        subtitle: String = "Authenticate using fingerprint, face, or device PIN",
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        authenticateInternal(
            context = context,
            title = title,
            subtitle = subtitle,
            onSuccess = onSuccess,
            onError = onError
        )
    }

    /**
     * Triggers a fresh biometric/device credential verification specifically for a single
     * cryptographic signing operation and issues a single-use [SigningAuthorizationManager.FreshAuthReceipt].
     */
    fun authenticateForSigning(
        context: Context,
        title: String = "Authorize Signing",
        subtitle: String = "Confirm with fingerprint, face, or device credential",
        onSuccess: (SigningAuthorizationManager.FreshAuthReceipt) -> Unit,
        onError: (String) -> Unit
    ) {
        authenticateInternal(
            context = context,
            title = title,
            subtitle = subtitle,
            onSuccess = {
                onSuccess(SigningAuthorizationManager.issueBiometricOrDeviceCredentialReceipt())
            },
            onError = onError
        )
    }

    private fun authenticateInternal(
        context: Context,
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val activity = context.findFragmentActivity()
        if (activity == null) {
            onError("Hardware biometric prompt requires an active Activity context.")
            return
        }

        val completed = AtomicBoolean(false)
        val executor = ContextCompat.getMainExecutor(activity)

        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                super.onAuthenticationError(errorCode, errString)
                if (completed.compareAndSet(false, true)) {
                    onError(errString.toString())
                }
            }

            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                if (completed.compareAndSet(false, true)) {
                    onSuccess()
                }
            }

            override fun onAuthenticationFailed() {
                super.onAuthenticationFailed()
                // Do NOT abort on a single unrecognized biometric read; BiometricPrompt allows retries
                // and emits onAuthenticationError once lockout/cancel occurs.
            }
        }

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()

        try {
            val biometricPrompt = BiometricPrompt(activity, executor, callback)
            biometricPrompt.authenticate(promptInfo)
        } catch (e: Exception) {
            if (completed.compareAndSet(false, true)) {
                onError("Biometric engine error: ${e.message}")
            }
        }
    }
}
