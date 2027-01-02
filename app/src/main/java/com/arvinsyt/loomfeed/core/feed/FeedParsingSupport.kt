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

    val XML_ENCODING_REGEX = Regex(
        """<\?xml[^>]*encoding\s*=\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE,
    )

    data class BomMatch(
        val charset: Charset,
        val bomLength: Int,
    )

    fun detectBom(bytes: ByteArray, length: Int = bytes.size): BomMatch? {
        if (length >= 4 &&
            bytes[0] == 0x00.toByte() &&
            bytes[1] == 0x00.toByte() &&
            bytes[2] == 0xFE.toByte() &&
            bytes[3] == 0xFF.toByte()
        ) {
            return BomMatch(Charset.forName("UTF-32BE"), 4)
        }
        if (length >= 4 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xFE.toByte() &&
            bytes[2] == 0x00.toByte() &&
            bytes[3] == 0x00.toByte()
        ) {
            return BomMatch(Charset.forName("UTF-32LE"), 4)
        }
        if (length >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return BomMatch(Charsets.UTF_8, 3)
        }
        if (length >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return BomMatch(Charsets.UTF_16BE, 2)
        }
        if (length >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return BomMatch(Charsets.UTF_16LE, 2)
        }
        return null
    }

    fun isValidXmlCodePoint(codePoint: Int): Boolean =
        codePoint == 0x09 ||
            codePoint == 0x0A ||
            codePoint == 0x0D ||
            (codePoint in 0x20..0xD7FF) ||
            (codePoint in 0xE000..0xFFFD) ||
            (codePoint in 0x10000..0x10FFFF)

    fun decodeBytes(
        bytes: ByteArray,
        contentTypeCharset: String?,
        extractDeclaredCharset: (ByteArray) -> String?,
    ): String {
        detectBom(bytes)?.let { bom ->
            return String(bytes, bom.bomLength, bytes.size - bom.bomLength, bom.charset)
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
