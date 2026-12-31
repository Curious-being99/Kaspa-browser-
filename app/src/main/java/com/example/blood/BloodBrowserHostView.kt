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
    fun publishBrowserUrl(url: String): Boolean {
        if (!isAttachedToWindow || url.length > MAX_URL_CHARS) return false
        val bytes = url.toByteArray(Charsets.UTF_8)
        return try {
            val method = bloodView.javaClass.getMethod(
                "postEvent",
                Int::class.javaPrimitiveType,
                ByteArray::class.java
            )
            // BloodView.postEvent returns false when detached or unable to queue.
            method.invoke(bloodView, EVENT_BROWSER_URL, bytes) as? Boolean ?: false
        } catch (_: ReflectiveOperationException) {
            // Keep the native browser operational if the generated Blood API
            // is unavailable; the next browser-state update can retry.
            false
        } catch (_: SecurityException) {
            false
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
        const val COMMAND_WALLET = 6
        const val COMMAND_AGENT = 7
        const val COMMAND_BOOKMARKS = 8
        const val COMMAND_FIND_PAGE = 9
        const val COMMAND_DEV_CONSOLE = 10
        const val COMMAND_DESKTOP_SITE = 11
        const val COMMAND_SHARE_PAGE = 12
        const val COMMAND_ADD_TO_DEVICE = 13
        const val COMMAND_READER_MODE = 14
        const val COMMAND_TRANSLATE_PAGE = 15
        const val COMMAND_CUSTOMIZE_BACKGROUND = 16
        const val COMMAND_OFFLINE_GAMES = 17
        const val COMMAND_NETWORK_RADAR = 18
        const val COMMAND_KASPA_ORG = 19
        const val COMMAND_BRAID = 20
        const val COMMAND_KASPA_COM = 21
        const val COMMAND_KASPA_STREAM = 22
        const val COMMAND_IGRALABS = 23
        const val COMMAND_KASPAD = 24
        const val COMMAND_KACHAT = 25
        const val COMMAND_KASPLAY = 26
        const val COMMAND_DOTK = 27
        const val COMMAND_KASMAP = 28
        const val COMMAND_KASPA_ROCKET = 29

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
                BloodBrowserHostView(context, bloodView, onCommand)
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
