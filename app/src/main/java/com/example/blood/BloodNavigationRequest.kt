package com.example.blood

import java.net.URI
import java.net.URISyntaxException
import java.util.Locale

/**
 * Validates and normalizes navigation destinations submitted by the Blood UI.
 *
 * Only ordinary HTTP(S) web destinations are accepted. The existing browser
 * navigation layer remains responsible for loading the returned URL.
 */
internal object BloodNavigationRequest {
    /**
     * Adds HTTPS to a bare web host and returns a normalized HTTP(S) URL.
     * Returns null for malformed URLs, unsupported schemes, credentials,
     * missing hosts, or invalid ports.
     */
    @JvmStatic
    fun normalize(rawInput: String?): String? {
        val input = rawInput?.trim().orEmpty()
        if (input.isEmpty() || input.any { it.isWhitespace() || it.isISOControl() }) {
            return null
        }

        val hasScheme = SCHEME_PREFIX.containsMatchIn(input)
        val candidate = if (hasScheme) input else "https://$input"

        val uri = try {
            URI(candidate)
        } catch (_: URISyntaxException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        }

        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.isOpaque || uri.rawUserInfo != null) return null

        val host = uri.host ?: return null
        if (host.isBlank() || host.any { it.isWhitespace() }) return null

        val port = uri.port
        if (port != -1 && port !in 1..65535) return null

        // URI.toASCIIString preserves the supplied path/query/fragment while
        // ensuring a host-only URL has the conventional root path.
        val normalized = uri.normalize().toASCIIString()
        val authorityEnd = normalized.indexOf('/', normalized.indexOf("://") + 3)
        return if (authorityEnd == -1 &&
            uri.rawQuery == null && uri.rawFragment == null
        ) {
            "$normalized/"
        } else {
            normalized
        }
    }

    private val SCHEME_PREFIX = Regex("^[A-Za-z][A-Za-z0-9+.-]*:")
}
