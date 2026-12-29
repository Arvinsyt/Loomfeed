package com.arvinsyt.loomfeed.core.feed

import java.net.URI
import java.nio.charset.Charset
import java.util.Locale

internal object FeedParsingSupport {

    const val MIN_MEDIA_DIMENSION_PX = 100

    private val BITMAP_IMAGE_EXTENSIONS = listOf(
        ".jpg",
        ".jpeg",
        ".png",
        ".webp",
        ".gif",
        ".avif",
        ".bmp",
    )

    fun decodeBytes(
        bytes: ByteArray,
        contentTypeCharset: String?,
        extractDeclaredCharset: (ByteArray) -> String?,
    ): String {
        if (bytes.size >= 4 &&
            bytes[0] == 0x00.toByte() &&
            bytes[1] == 0x00.toByte() &&
            bytes[2] == 0xFE.toByte() &&
            bytes[3] == 0xFF.toByte()
        ) {
            return String(bytes, 4, bytes.size - 4, Charset.forName("UTF-32BE"))
        }
        if (bytes.size >= 4 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xFE.toByte() &&
            bytes[2] == 0x00.toByte() &&
            bytes[3] == 0x00.toByte()
        ) {
            return String(bytes, 4, bytes.size - 4, Charset.forName("UTF-32LE"))
        }
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }

        resolveCharset(contentTypeCharset)?.let { return String(bytes, it) }

        val declaredCharset = resolveCharset(extractDeclaredCharset(bytes)) ?: Charsets.UTF_8
        return String(bytes, declaredCharset)
    }

    fun resolveCharset(name: String?): Charset? {
        val trimmed = name?.trim()?.trim('"', '\'')?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching {
            if (Charset.isSupported(trimmed)) Charset.forName(trimmed) else null
        }.getOrNull()
    }

    fun escapeHtmlText(text: String): String = buildString(text.length) {
        for (ch in text) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                else -> append(ch)
            }
        }
    }

    fun isAcceptableBitmapUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        if (lower.startsWith("data:")) return false
        val path = runCatching { URI(url).path?.lowercase(Locale.ROOT).orEmpty() }.getOrDefault("")
        return !path.endsWith(".svg") && !path.endsWith(".svgz")
    }

    fun hasBitmapImageExtension(url: String): Boolean {
        val path = runCatching { URI(url).path?.lowercase(Locale.ROOT).orEmpty() }.getOrDefault("")
        return BITMAP_IMAGE_EXTENSIONS.any { path.endsWith(it) }
    }

    fun parseDimensionPx(raw: String?): Int? {
        val trimmed = raw?.trim()?.lowercase(Locale.ROOT)?.removeSuffix("px")?.trim() ?: return null
        if (trimmed.isEmpty() || trimmed.endsWith("%")) return null
        return trimmed.toDoubleOrNull()?.toInt()
    }

    fun isSmallDimensionPx(raw: String?): Boolean {
        val value = parseDimensionPx(raw) ?: return false
        return value < MIN_MEDIA_DIMENSION_PX
    }

    fun fallbackHostTitle(url: String): String =
        runCatching { URI(url).host?.takeIf { it.isNotBlank() } }.getOrNull() ?: url
}
