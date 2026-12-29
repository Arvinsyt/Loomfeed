package com.arvinsyt.loomfeed.core.feed

import java.net.URI
import java.net.URISyntaxException
import java.util.Locale

object UrlNormalizer {

    private val EXPLICIT_SCHEME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:(?://|(?![0-9]+(?:/|\\?|#|$)))")

    fun normalize(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null

        val uri = try {
            URI(trimmed)
        } catch (_: URISyntaxException) {
            return null
        }

        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "http" && scheme != "https") return null

        val host = uri.host?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: return null
        val port = uri.port
        val isDefaultPort = (scheme == "http" && port == 80) || (scheme == "https" && port == 443)
        val effectivePort = if (port == -1 || isDefaultPort) null else port

        val userInfo = uri.rawUserInfo?.let { "$it@" }.orEmpty()
        val portSuffix = effectivePort?.let { ":$it" }.orEmpty()
        val path = uri.rawPath.orEmpty()
        val query = uri.rawQuery?.let { "?$it" }.orEmpty()

        return "$scheme://$userInfo$host$portSuffix$path$query"
    }

    fun normalizeUserInput(rawInput: String): String? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null
        val candidate = if (EXPLICIT_SCHEME_REGEX.containsMatchIn(trimmed)) {
            trimmed
        } else {
            "https://$trimmed"
        }
        return normalize(candidate)
    }

    fun resolveUrl(baseUrl: String?, candidate: String?): String? {
        val trimmed = candidate?.trim().orEmpty()
        if (trimmed.isEmpty()) return null

        if (trimmed.startsWith("//")) {
            val baseScheme = baseUrl?.let { runCatching { URI(it.trim()).scheme?.lowercase(Locale.ROOT) }.getOrNull() }
                ?.takeIf { it == "http" || it == "https" }
                ?: "https"
            return normalize("$baseScheme:$trimmed")
        }

        if (EXPLICIT_SCHEME_REGEX.containsMatchIn(trimmed)) {
            return normalize(trimmed)
        }

        val base = baseUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val resolved = try {
            URI(base).resolve(trimmed).toString()
        } catch (_: IllegalArgumentException) {
            return null
        } catch (_: URISyntaxException) {
            return null
        }
        return normalize(resolved)
    }
}
