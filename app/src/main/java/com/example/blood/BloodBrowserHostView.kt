package com.example.blood

import android.content.Context
import android.os.Build
import android.view.View
import android.widget.FrameLayout
import androidx.annotation.Keep
import java.io.File

/**
 * Thin Android host for Blood-authored browser chrome.
 * It forwards Blood commands to the existing Android browser/ViewModel and
 * never creates, configures, or replaces the existing WebView.
 */
class BloodBrowserHostView private constructor(
    context: Context,
    bloodView: View,
    private val bloodView: View,
    private var onCommand: (Int, String) -> Unit
) : FrameLayout(context) {

    init {
        addView(bloodView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /**
     * Publish the committed URL from Android's active WebView to Blood's app
     * thread. BloodView.postEvent copies the payload and serializes delivery.
     */
    fun publishBrowserUrl(url: String) {
        if (url.length > MAX_URL_CHARS) return
        val bytes = url.toByteArray(Charsets.UTF_8)
        try {
            val method = bloodView.javaClass.getMethod(
                "postEvent",
                Int::class.javaPrimitiveType,
                ByteArray::class.java
            )
            method.invoke(bloodView, EVENT_BROWSER_URL, bytes)
        } catch (_: ReflectiveOperationException) {
            // The native Blood view may be detaching; the next browser state
            // update will publish the latest URL after it is attached again.
        } catch (_: SecurityException) {
            // Keep the Kotlin browser operational if reflection is restricted.
        }
    }

    fun setCommandHandler(handler: (Int, String) -> Unit) {
        onCommand = handler
    }

    /** JNI callback from Blood's render thread; dispatch only on Android main. */
    @Keep
    fun onBloodCommand(command: Int, payload: ByteArray) {
        val rawInput = payload.toString(Charsets.UTF_8)
        post { onCommand(command, rawInput) }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        nativeBindHost()
    }

    override fun onDetachedFromWindow() {
        nativeUnbindHost()
        super.onDetachedFromWindow()
    }

    private external fun nativeBindHost()
    private external fun nativeUnbindHost()

    companion object {
        const val COMMAND_NAVIGATE = 1
        const val COMMAND_BACK = 2
        const val COMMAND_FORWARD = 3
        const val COMMAND_RELOAD = 4
        const val COMMAND_NEW_TAB = 5

        // Matches the application-defined code in main.blood. BloodView itself
        // delivers it as ui.android EV_EXTERNAL (wire kind 265).
        private const val EVENT_BROWSER_URL = 1
        private const val MAX_URL_CHARS = 16_384

        private const val BLOOD_VIEW_CLASS = "org.bloodlang.ui.BloodView"
        private const val BLOOD_LIBRARY = "libkazium_blood_browser.so"

        @JvmStatic
        fun isAvailable(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
            if (Build.SUPPORTED_ABIS.none { it == "arm64-v8a" }) return false
            val library = File(context.applicationInfo.nativeLibraryDir, BLOOD_LIBRARY)
            if (!library.isFile || library.length() <= 0L) return false
            return try {
                Class.forName(BLOOD_VIEW_CLASS, false, context.classLoader)
                true
            } catch (_: ReflectiveOperationException) {
                false
            } catch (_: LinkageError) {
                false
            } catch (_: SecurityException) {
                false
            }
        }

        @JvmStatic
        fun createOrNull(
            context: Context,
            onCommand: (Int, String) -> Unit
        ): BloodBrowserHostView? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
            if (Build.SUPPORTED_ABIS.none { it == "arm64-v8a" }) return null
            val library = File(context.applicationInfo.nativeLibraryDir, BLOOD_LIBRARY)
            if (!library.isFile || library.length() <= 0L) return null

            return try {
                System.load(library.absolutePath)
                val viewClass = Class.forName(BLOOD_VIEW_CLASS, true, context.classLoader)
                val constructor = viewClass.getConstructor(Context::class.java)
                val bloodView = constructor.newInstance(context) as? View ?: return null
                BloodBrowserHostView(context, bloodView, bloodView, onCommand)
            } catch (_: ReflectiveOperationException) {
                null
            } catch (_: LinkageError) {
                null
            } catch (_: SecurityException) {
                null
            } catch (_: RuntimeException) {
                null
            }
        }
    }
}
