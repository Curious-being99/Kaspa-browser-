package com.example.blood

import android.content.Context
import android.os.Build
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import java.io.File

/**
 * Isolated host for the pinned BloodView prototype.
 *
 * This class deliberately does not own or reconfigure the app's WebView. The caller
 * supplies the navigation callback so the existing browser/ViewModel remains the
 * authority for URL policy, navigation state, desktop mode, cookies and page loading.
 *
 * BloodView is loaded only when the native library is packaged for this device.
 * Unsupported devices and incomplete builds return null from [createOrNull], allowing
 * the existing Kotlin browser UI to remain active without a crash.
 */
class BloodBrowserHostView private constructor(
    context: Context,
    bloodView: View,
    private var onNavigate: (String) -> Unit
) : LinearLayout(context) {

    private val address = EditText(context)

    init {
        orientation = VERTICAL

        addView(
            bloodView,
            LayoutParams(LayoutParams.MATCH_PARENT, dp(176))
        )

        val addressRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }

        address.apply {
            hint = "Enter website address"
            singleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_URI
            setOnEditorActionListener { _, actionId, event ->
                val enter = event?.keyCode == android.view.KeyEvent.KEYCODE_ENTER &&
                    event?.action == android.view.KeyEvent.ACTION_DOWN
                if (actionId == EditorInfo.IME_ACTION_GO || enter) {
                    submitAddress()
                    true
                } else {
                    false
                }
            }
        }

        addressRow.addView(
            address,
            LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        )
        addressRow.addView(Button(context).apply {
            text = "Go"
            setOnClickListener { submitAddress() }
        }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        addView(
            addressRow,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        )
    }

    /** Update the destination handler without recreating the native Blood surface. */
    fun setNavigationHandler(handler: (String) -> Unit) {
        onNavigate = handler
    }

    private fun submitAddress() {
        val destination = BloodNavigationRequest.normalize(address.text?.toString().orEmpty())
        if (destination == null) {
            address.error = "Enter a valid HTTP or HTTPS website address"
            return
        }
        address.error = null
        onNavigate(destination)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        private const val BLOOD_VIEW_CLASS = "org.bloodlang.ui.BloodView"
        private const val BLOOD_LIBRARY = "libkazium_blood_browser.so"

        /**
         * Cheap availability gate used by Compose before inserting the optional native
         * surface. This does not load the library or mutate browser state.
         */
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

        /**
         * Creates the Blood host only on the ABI/API combination that has a built
         * Blood library and generated official BloodView Java class.
         *
         * Returns null on unsupported devices or incomplete APKs. It never falls
         * back to a fake Blood view.
         */
        @JvmStatic
        fun createOrNull(
            context: Context,
            onNavigate: (String) -> Unit
        ): BloodBrowserHostView? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
            if (Build.SUPPORTED_ABIS.none { it == "arm64-v8a" }) return null

            val library = File(context.applicationInfo.nativeLibraryDir, BLOOD_LIBRARY)
            if (!library.isFile || library.length() <= 0L) return null

            return try {
                System.load(library.absolutePath)
                val viewClass = Class.forName(
                    BLOOD_VIEW_CLASS,
                    true,
                    context.classLoader
                )
                val constructor = viewClass.getConstructor(Context::class.java)
                val bloodView = constructor.newInstance(context) as? View ?: return null
                BloodBrowserHostView(context, bloodView, onNavigate)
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

/**
 * Validates a user-entered website destination before passing it to the existing
 * browser navigation handler. Only HTTP(S) is allowed; script, file and content
 * schemes are intentionally rejected.
 */
internal object BloodNavigationRequest {
    fun normalize(raw: String): String? {
        val value = raw.trim()
        if (value.isEmpty() || value.any(Char::isWhitespace)) return null

        val candidate = if ("://" in value) value else "https://$value"
        return try {
            val uri = java.net.URI(candidate).normalize()
            val scheme = uri.scheme?.lowercase() ?: return null
            if (scheme != "http" && scheme != "https") return null
            if (uri.host.isNullOrBlank() || uri.rawUserInfo != null) return null
            if (uri.port !in -1..65535) return null
            uri.toASCIIString()
        } catch (_: java.net.URISyntaxException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
