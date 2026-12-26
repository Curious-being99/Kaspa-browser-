package com.example.network

import java.io.File

/**
 * Loads the shared Rust wallet signer once for both Kaspa and EVM JNI entry points.
 *
 * JVM unit tests provide an explicit absolute path because java.library.path can
 * be cached before Gradle test workers apply task-level system properties. Android uses
 * the normal ABI-specific library lookup.
 */
internal object NativeWalletSignerLibrary {
    private const val LIBRARY_NAME = "kaspawallet_signer"
    private const val TEST_LIBRARY_PROPERTY = "kaspawallet.signer.library"
    @Volatile
    private var verifierInitialized = false

    @JvmStatic
    private external fun nativeInitializeRustlsVerifier(context: android.content.Context)

    /**
     * Robolectric executes Android application startup on the host JVM. The host
     * signer library is intentionally not built with Android-only JNI exports, so
     * invoking the Android Rustls initializer there fails with UnsatisfiedLinkError.
     * Real Android devices still require the native verifier before network use.
     */
    private fun isRobolectricRuntime(): Boolean =
        android.os.Build.FINGERPRINT.equals("robolectric", ignoreCase = true)

    @Synchronized
    fun initializeAndroidTls(context: android.content.Context) {
        if (android.os.Build.VERSION.SDK_INT < 24 || verifierInitialized || isRobolectricRuntime()) return
        requireLoaded("Android TLS certificate verifier initialization")
        nativeInitializeRustlsVerifier(context.applicationContext)
        verifierInitialized = true
    }

    fun requireAndroidTlsInitialized(operation: String) {
        if (android.os.Build.VERSION.SDK_INT >= 24 && !isRobolectricRuntime()) {
            check(verifierInitialized) {
                "Android TLS verifier is not initialized before $operation. " +
                    "Application startup must initialize the native verifier."
            }
        }
    }


    private data class LoadResult(
        val isLoaded: Boolean,
        val failure: String?
    )

    private val loadResult: LoadResult = try {
        val explicitPath = System.getProperty(TEST_LIBRARY_PROPERTY)?.takeIf { it.isNotBlank() }
        if (explicitPath != null) {
            val libraryFile = File(explicitPath)
            check(libraryFile.isFile) {
                "Native signer test library does not exist: ${libraryFile.absolutePath}"
            }
            System.load(libraryFile.absolutePath)
        } else {
            System.loadLibrary(LIBRARY_NAME)
        }
        LoadResult(isLoaded = true, failure = null)
    } catch (error: Throwable) {
        LoadResult(
            isLoaded = false,
            failure = "${error.javaClass.simpleName}: ${error.message ?: "native library load failed"}"
        )
    }

    val isLoaded: Boolean
        get() = loadResult.isLoaded

    val loadFailure: String?
        get() = loadResult.failure

    fun isCiEnvironment(): Boolean = System.getenv("CI")
        ?.trim()
        ?.let { it.isNotEmpty() && !it.equals("false", ignoreCase = true) && it != "0" }
        ?: false

    fun isProductionNativeSignerRequired(): Boolean =
        !com.example.BuildConfig.DEBUG || isCiEnvironment()

    fun requireLoaded(operation: String = "wallet signing") {
        check(isLoaded) {
            "Native Rust wallet signer is required for $operation and failed to load: " +
                (loadFailure ?: "library unavailable")
        }
    }
}
