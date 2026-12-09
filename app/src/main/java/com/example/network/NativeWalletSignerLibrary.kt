package com.example.network

import java.io.File

/**
 * Loads the shared Rust wallet signer once for both Kaspa and EVM JNI entry points.
 *
 * JVM unit tests provide an explicit absolute path because java.library.path can be
 * cached before Gradle test workers apply task-level system properties. Android uses
 * the normal ABI-specific library lookup.
 */
internal object NativeWalletSignerLibrary {
    private const val LIBRARY_NAME = "kaspawallet_signer"
    private const val TEST_LIBRARY_PROPERTY = "kaspawallet.signer.library"

    val loadFailure: String?
    val isLoaded: Boolean

    init {
        val explicitPath = System.getProperty(TEST_LIBRARY_PROPERTY)?.takeIf { it.isNotBlank() }
        try {
            if (explicitPath != null) {
                val libraryFile = File(explicitPath)
                check(libraryFile.isFile) {
                    "Native signer test library does not exist: ${libraryFile.absolutePath}"
                }
                System.load(libraryFile.absolutePath)
            } else {
                System.loadLibrary(LIBRARY_NAME)
            }
            isLoaded = true
            loadFailure = null
        } catch (error: Throwable) {
            isLoaded = false
            loadFailure = "${error.javaClass.simpleName}: ${error.message ?: "native library load failed"}"
        }
    }
}
