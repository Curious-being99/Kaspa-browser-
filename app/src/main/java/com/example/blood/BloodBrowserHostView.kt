package com.example.blood

import android.content.Context
import android.os.Build
import android.view.View
import android.widget.FrameLayout
import androidx.annotation.Keep
import com.example.R
import com.example.BuildConfig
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

    @Volatile private var nativeHostBound = false

    init {
        // A process-stable generated ID lets Android associate BloodView's
        // own saved snapshot with the same child after Activity recreation.
        if (bloodView.id == View.NO_ID) bloodView.id = R.id.kazium_blood_view
        isSaveEnabled = true
        setSaveFromParentEnabled(true)
        addView(bloodView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private val kazviewCoordinator = KazviewBloodCoordinator(context) { event, bytes ->
        postBloodEvent(event, bytes)
    }

    /** Android remains authoritative for WebView lifecycle and security decisions. */
    /** Attach the existing tab registry; this does not create or reconfigure WebViews. */
    fun attachKazviewCoordinator(
        manager: com.example.util.BrowserTabWebViewManager,
        activeTabProvider: () -> String?,
        onHibernationRequested: ((Boolean) -> Unit) -> Unit
    ) {
        kazviewCoordinator.attachTabs(manager, activeTabProvider, onHibernationRequested)
    }

    /** Android remains authoritative for WebView lifecycle and security decisions. */
    fun publishKazviewState(): Boolean = kazviewCoordinator.publishSnapshot()

    /** Release coordinator resources when the owning browser screen is permanently disposed. */
    fun closeBloodCoordinator() {
        kazviewCoordinator.close()
    }

    /**
     * Publish the committed URL from Android's active WebView to Blood's app
     * thread. BloodView.postEvent copies the payload and serializes delivery.
     */
    /** Android remains authoritative for WebView lifecycle and security decisions. */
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

    /** Android remains authoritative for WebView lifecycle and security decisions. */
    fun setCommandHandler(handler: (Int, String) -> Unit) {
        onCommand = handler
    }

    /** Android remains authoritative for WebView lifecycle and security decisions. */
    fun publishNewsItems(items: List<com.example.data.KaspaNewsItem>): Boolean {
        if (items.size > MAX_NEWS_ITEMS) return false
        val array = org.json.JSONArray()
        for (item in items) {
            if (item.url.isBlank() || item.url.length > MAX_URL_CHARS) continue
            array.put(org.json.JSONObject().apply {
                put("title", item.title.take(2048))
                put("desc", item.desc.take(4096))
                put("url", item.url)
                put("category", item.category)
                put("timestamp", item.timestamp)
                put("author", item.author.take(512))
                put("video_id", item.videoId.orEmpty())
                put("duration", item.duration.orEmpty())
                put("image_url", item.imageUrl.orEmpty())
            })
        }
        return postBloodEvent(EVENT_NEWS_ITEMS, array.toString().toByteArray(Charsets.UTF_8))
    }

    private fun publishHomePreferences() {
        val prefs = context.getSharedPreferences(HOME_UI_PREFS, Context.MODE_PRIVATE)
        val payload = org.json.JSONObject().apply {
            put("shortcuts_visible", prefs.getBoolean(KEY_SHOW_SHORTCUTS, true))
            put("news_visible", prefs.getBoolean(KEY_SHOW_NEWS, true))
        }
        postBloodEvent(EVENT_HOME_PREFERENCES, payload.toString().toByteArray(Charsets.UTF_8))
    }

    private fun setHomeSectionVisibility(key: String, visible: Boolean) {
        context.getSharedPreferences(HOME_UI_PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(key, visible).apply()
        publishHomePreferences()
    }

    /**
     * Uses the same SharedPreferences contract as the original Kotlin
     * CustomShortcutManager. Blood owns the shortcut UI/model; Android owns
     * durable storage and returns the canonical persisted snapshot.
     */
    private fun loadCustomShortcutsJson(): String {
        val prefs = context.getSharedPreferences(SHORTCUT_PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(SHORTCUTS_KEY, null) ?: return "[]"
        return try {
            val source = org.json.JSONArray(raw)
            if (source.length() > MAX_CUSTOM_SHORTCUTS) return raw
            val canonical = org.json.JSONArray()
            val seenIds = HashSet<String>()
            for (index in 0 until source.length()) {
                val item = source.optJSONObject(index) ?: return raw
                // Match the original CustomShortcutManager defaults while
                // retaining every existing, non-empty ID exactly as stored.
                // The original CustomShortcutManager persists these fields verbatim.
                // Do not trim or regenerate an existing ID: it is the identity used
                // by the original long-press/remove flow.
                val storedId = item.optString("id", "")
                val id = if (storedId.isBlank()) {
                    java.util.UUID.randomUUID().toString()
                } else {
                    storedId
                }
                val name = item.optString("name", "Shortcut")
                val url = item.optString("url", "https://")
                if (id.length > 128 || !seenIds.add(id)) return raw
                if (name.length > 256 || url.length > MAX_URL_CHARS) return raw
                canonical.put(org.json.JSONObject().apply {
                    put("id", id)
                    put("name", name)
                    put("url", url)
                })
            }
            val normalized = canonical.toString()
            // Persist only the compatibility migration (missing IDs/defaults).
            // Existing records and IDs are not reordered or replaced.
            if (normalized != raw) {
                prefs.edit().putString(SHORTCUTS_KEY, normalized).commit()
            }
            normalized
        } catch (_: org.json.JSONException) {
            // Never overwrite unreadable legacy data with an empty list.
            raw
        }
    }

    private fun addCustomShortcut(rawInput: String): Boolean {
        if (rawInput.length > MAX_URL_CHARS + 512) return false
        return try {
            val input = org.json.JSONObject(rawInput)
            val rawUrl = input.optString("url", "").trim()
            if (rawUrl.isEmpty() || rawUrl.length > MAX_URL_CHARS) return false
            val formattedUrl = if (
                rawUrl.startsWith("http://", ignoreCase = true) ||
                rawUrl.startsWith("https://", ignoreCase = true)
            ) rawUrl else "https://$rawUrl"
            val uri = android.net.Uri.parse(formattedUrl)
            val scheme = uri.scheme?.lowercase()
            if ((scheme != "http" && scheme != "https") || uri.host.isNullOrBlank()) return false
            val suppliedName = input.optString("name", "").trim()
            val derivedName = uri.host.orEmpty().removePrefix("www.")
                .substringBefore(".").replaceFirstChar { it.uppercase() }
            val name = (suppliedName.ifEmpty { derivedName.ifEmpty { "Shortcut" } })
                .takeIf { it.length <= 256 } ?: return false
            val prefs = context.getSharedPreferences(SHORTCUT_PREFS, Context.MODE_PRIVATE)
            val current = org.json.JSONArray(loadCustomShortcutsJson())
            if (current.length() >= MAX_CUSTOM_SHORTCUTS) return false
            val id = java.util.UUID.randomUUID().toString()
            current.put(org.json.JSONObject().apply {
                put("id", id)
                put("name", name)
                put("url", formattedUrl)
            })
            saveCustomShortcutsJson(current.toString())
        } catch (_: org.json.JSONException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private fun removeCustomShortcut(id: String): Boolean {
        if (id.isEmpty() || id.length > 128) return false
        return try {
            val current = org.json.JSONArray(loadCustomShortcutsJson())
            val updated = org.json.JSONArray()
            var removed = false
            for (index in 0 until current.length()) {
                val item = current.optJSONObject(index) ?: return false
                if (!removed && item.optString("id", "") == id) {
                    removed = true
                } else {
                    updated.put(item)
                }
            }
            if (!removed) return false
            saveCustomShortcutsJson(updated.toString())
        } catch (_: org.json.JSONException) {
            false
        }
    }

    private fun saveCustomShortcutsJson(rawJson: String): Boolean {
        if (rawJson.length > MAX_SHORTCUTS_JSON_CHARS) return false
        return try {
            val source = org.json.JSONArray(rawJson)
            if (source.length() > MAX_CUSTOM_SHORTCUTS) return false
            val ids = HashSet<String>()
            val normalized = org.json.JSONArray()
            for (index in 0 until source.length()) {
                val item = source.optJSONObject(index) ?: return false
                val id = item.optString("id", "")
                val name = item.optString("name", "")
                val url = item.optString("url", "")
                val scheme = android.net.Uri.parse(url).scheme?.lowercase()
                if (id.isEmpty() || id.length > 128 || !ids.add(id)) return false
                if (name.isEmpty() || name.length > 256) return false
                if (url.length !in 9..MAX_URL_CHARS) return false
                if (scheme != "http" && scheme != "https") return false
                normalized.put(org.json.JSONObject().apply {
                    put("id", id)
                    put("name", name)
                    put("url", url)
                })
            }
            context.getSharedPreferences(SHORTCUT_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(SHORTCUTS_KEY, normalized.toString())
                .commit()
        } catch (_: org.json.JSONException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private fun publishCustomShortcuts() {
        val bytes = loadCustomShortcutsJson().toByteArray(Charsets.UTF_8)
        postBloodEvent(EVENT_CUSTOM_SHORTCUTS, bytes)
    }

    private fun postBloodEvent(event: Int, bytes: ByteArray): Boolean {
        if (!isAttachedToWindow || bytes.size > MAX_SHORTCUTS_JSON_CHARS) return false
        return try {
            val method = bloodView.javaClass.getMethod(
                "postEvent",
                Int::class.javaPrimitiveType,
                ByteArray::class.java
            )
            method.invoke(bloodView, event, bytes) as? Boolean ?: false
        } catch (_: ReflectiveOperationException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    /** JNI callback from Blood's render thread; dispatch only on Android main. */
    @Keep
    /** Android remains authoritative for WebView lifecycle and security decisions. */
    fun onBloodCommand(command: Int, payload: ByteArray) {
        val rawInput = payload.toString(Charsets.UTF_8)
        post {
            if (command in KazviewBloodCoordinator.CMD_REFRESH_STATUS..KazviewBloodCoordinator.CMD_DESTROY_TAB) {
                val handled = kazviewCoordinator.handleCommand(command, rawInput)
                if (!handled) android.util.Log.w("BloodBrowserHostView", "Kazview command rejected: $command")
                return@post
            }
            when (command) {
                COMMAND_NAVIGATE -> {
                    // Blood supplies only the candidate URL. Kotlin retains the
                    // established gesture/OAuth/intent allow-list and launch policy.
                    val consumed = com.example.network.NativeIntentRoutingEngine.routeUrl(
                        context = context,
                        rawUrl = rawInput,
                        hasUserGesture = true,
                        onFallbackWebUrl = { fallbackUrl ->
                            onCommand(COMMAND_NAVIGATE, fallbackUrl)
                        }
                    )
                    if (!consumed) {
                        android.util.Log.d(
                            "BloodBrowserHostView",
                            "NativeIntentRouting did not consume; forwarding to host"
                        )
                        onCommand(command, rawInput)
                    }
                }
                COMMAND_SAVE_CUSTOM_SHORTCUTS -> {
                    if (saveCustomShortcutsJson(rawInput)) publishCustomShortcuts()
                }
                COMMAND_ADD_CUSTOM_SHORTCUT -> {
                    if (addCustomShortcut(rawInput)) publishCustomShortcuts()
                }
                COMMAND_REMOVE_CUSTOM_SHORTCUT -> {
                    if (removeCustomShortcut(rawInput)) publishCustomShortcuts()
                }
                COMMAND_TOGGLE_SHORTCUTS -> setHomeSectionVisibility(KEY_SHOW_SHORTCUTS, rawInput == "1")
                COMMAND_TOGGLE_NEWS -> setHomeSectionVisibility(KEY_SHOW_NEWS, rawInput == "1")
                else -> onCommand(command, rawInput)
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!nativeHostBound) {
            runCatching { nativeBindHost() }
                .onSuccess { nativeHostBound = true }
                .onFailure {
                    android.util.Log.e("BloodBrowserHostView", "Failed to bind Blood native host", it)
                }
        }
        post {
            if (!isAttachedToWindow || !nativeHostBound) return@post
            publishCustomShortcuts()
            publishHomePreferences()
            kazviewCoordinator.publishSnapshot()
        }
    }

    override fun onDetachedFromWindow() {
        if (nativeHostBound) {
            nativeHostBound = false
            runCatching { nativeUnbindHost() }
                .onFailure {
                    android.util.Log.w("BloodBrowserHostView", "Blood native host unbind notice", it)
                }
        }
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
        const val COMMAND_SAVE_CUSTOM_SHORTCUTS = 30
        const val COMMAND_ADD_CUSTOM_SHORTCUT = 31
        const val COMMAND_REMOVE_CUSTOM_SHORTCUT = 32
        const val COMMAND_HOME_SETTINGS = 33
        const val COMMAND_HOME_HISTORY = 34
        const val COMMAND_HOME_PASSWORDS = 35
        const val COMMAND_HOME_PASSKEY_DIAGNOSTICS = 36
        const val COMMAND_HOME_UPDATE = 37
        const val COMMAND_HOME_QR = 38
        const val COMMAND_TOGGLE_SHORTCUTS = 39
        const val COMMAND_TOGGLE_NEWS = 40
        const val COMMAND_REFRESH_NEWS = 41
        const val COMMAND_OPEN_NEWS = 42

        private const val SHORTCUT_PREFS = "browser_custom_shortcuts"
        private const val SHORTCUTS_KEY = "shortcuts_list"
        private const val MAX_CUSTOM_SHORTCUTS = 128
        private const val MAX_SHORTCUTS_JSON_CHARS = 256 * 1024
        private const val MAX_URL_CHARS = 16_384

        // Matches the application-defined code in main.blood. BloodView itself
        // delivers it as ui.android EV_EXTERNAL (wire kind 265).
        private const val EVENT_BROWSER_URL = 1
        private const val EVENT_CUSTOM_SHORTCUTS = 2
        private const val EVENT_NEWS_ITEMS = 3
        private const val EVENT_HOME_PREFERENCES = 4
        private const val EVENT_KAZVIEW_COMMAND_RESULT = 6
        private const val HOME_UI_PREFS = "kazium_home_ui_prefs"
        private const val KEY_SHOW_SHORTCUTS = "show_home_shortcuts"
        private const val KEY_SHOW_NEWS = "show_home_news_feed"
        private const val MAX_NEWS_ITEMS = 250

        private const val BLOOD_VIEW_CLASS = "org.bloodlang.ui.BloodView"
        private const val BLOOD_LIBRARY = "libkazium_blood_browser.so"

        @JvmStatic
        fun isAvailable(context: Context): Boolean {
            if (!BuildConfig.BLOOD_ENABLED) return false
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
            if (!BuildConfig.BLOOD_ENABLED) return null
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
