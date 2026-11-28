package com.example.network

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log

object NativeIntentRoutingEngine {
    private const val TAG = "NativeIntentRouting"

    private val KNOWN_APP_DOMAINS = mapOf(
        "youtube.com" to "com.google.android.youtube",
        "youtu.be" to "com.google.android.youtube",
        "open.spotify.com" to "com.spotify.music",
        "t.me" to "org.telegram.messenger",
        "telegram.me" to "org.telegram.messenger",
        "twitter.com" to "com.twitter.android",
        "x.com" to "com.twitter.android",
        "instagram.com" to "com.instagram.android",
        "maps.google.com" to "com.google.android.apps.maps",
        "whatsapp.com" to "com.whatsapp"
    )

    /**
     * Routes external navigation only when initiated by a user gesture.
     * Returns true when an external/protocol URL is consumed, false for normal web navigation.
     */
    fun routeUrl(
        context: Context,
        rawUrl: String,
        hasUserGesture: Boolean,
        onFallbackWebUrl: (String) -> Unit
    ): Boolean {
        val cleanUrl = rawUrl.trim()
        if (cleanUrl.isBlank()) return false

        if (cleanUrl.startsWith("intent://", ignoreCase = true)) {
            if (!hasUserGesture) return true
            return try {
                val grantFlagsMask = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                val parsedIntent = Intent.parseUri(cleanUrl, Intent.URI_INTENT_SCHEME).apply {
                    action = Intent.ACTION_VIEW
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    flags = flags and grantFlagsMask.inv()
                    component = null
                }
                parsedIntent.selector?.let {
                    it.action = Intent.ACTION_VIEW
                    it.addCategory(Intent.CATEGORY_BROWSABLE)
                    it.component = null
                    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    it.flags = it.flags and grantFlagsMask.inv()
                }

                if (parsedIntent.packageName == context.packageName ||
                    parsedIntent.selector?.packageName == context.packageName
                ) {
                    Log.w(TAG, "Blocked intent:// targeting host application package")
                    return true
                }

                try {
                    context.startActivity(parsedIntent)
                    true
                } catch (_: ActivityNotFoundException) {
                    val fallbackUrl = parsedIntent.getStringExtra("browser_fallback_url")?.trim()
                    if (!fallbackUrl.isNullOrBlank()) {
                        val fallbackUri = runCatching { Uri.parse(fallbackUrl) }.getOrNull()
                        val fallbackScheme = fallbackUri?.scheme?.lowercase()
                        val isSafeHttpFallback = (fallbackScheme == "http" || fallbackScheme == "https") &&
                            !fallbackUri.host.isNullOrBlank() &&
                            !fallbackUrl.contains("play.google.com/store", ignoreCase = true)
                        if (isSafeHttpFallback) onFallbackWebUrl(fallbackUrl)
                    }
                    true
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to launch parsed intent: ${e.message}")
                    true
                }
            } catch (e: Exception) {
                Log.w(TAG, "Malformed intent URI: ${e.message}")
                true
            }
        }

        val uri = runCatching { Uri.parse(cleanUrl) }.getOrNull()
        val scheme = uri?.scheme?.lowercase().orEmpty()

        if (scheme.isNotBlank() &&
            scheme != "http" && scheme != "https" &&
            scheme != "about" && scheme != "data" &&
            scheme != "javascript" && scheme != "blob" &&
            scheme != "file" && scheme != "content"
        ) {
            if (!hasUserGesture) return true
            return try {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
                true
            } catch (e: Exception) {
                Log.d(TAG, "No external handler for scheme $scheme: ${e.message}")
                true
            }
        }

        if (hasUserGesture && (scheme == "http" || scheme == "https")) {
            val host = uri?.host?.lowercase().orEmpty()
            for ((domain, packageName) in KNOWN_APP_DOMAINS) {
                if (host == domain || host.endsWith(".$domain")) {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, uri).apply {
                            setPackage(packageName)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        })
                        return true
                    } catch (_: ActivityNotFoundException) {
                        // The app is not installed; keep the URL in the browser.
                    } catch (e: Exception) {
                        Log.d(TAG, "App launch failed for $domain: ${e.message}")
                    }
                }
            }
        }

        return false
    }
}
