package com.arvinsyt.loomfeed.core.ui

import java.net.URI
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class DetectedImageFormat(
    val mimeType: String,
    val extension: String,
)

internal object ImageFormatSniffer {

    private val FILE_TIMESTAMP_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS", Locale.ROOT).withZone(ZoneOffset.UTC)

    private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    fun sniff(
        headerBytes: ByteArray,
        fallbackUrl: String? = null,
    ): DetectedImageFormat {
        if (headerBytes.size >= 8 && matchesPrefix(headerBytes, PNG_SIGNATURE)) {
            return DetectedImageFormat(mimeType = "image/png", extension = "png")
        }
        if (headerBytes.size >= 3 &&
            headerBytes[0] == 0xFF.toByte() &&
            headerBytes[1] == 0xD8.toByte() &&
            headerBytes[2] == 0xFF.toByte()
        ) {
            return DetectedImageFormat(mimeType = "image/jpeg", extension = "jpg")
        }
        if (headerBytes.size >= 6) {
            val head6 = String(headerBytes, 0, 6, Charsets.US_ASCII)
            if (head6 == "GIF87a" || head6 == "GIF89a") {
                return DetectedImageFormat(mimeType = "image/gif", extension = "gif")
            }
        }
        if (headerBytes.size >= 12) {
            val riff = String(headerBytes, 0, 4, Charsets.US_ASCII)
            val webp = String(headerBytes, 8, 4, Charsets.US_ASCII)
            if (riff == "RIFF" && webp == "WEBP") {
                return DetectedImageFormat(mimeType = "image/webp", extension = "webp")
            }
            val boxType = String(headerBytes, 4, 4, Charsets.US_ASCII)
            if (boxType == "ftyp") {
                val brand = String(headerBytes, 8, 4, Charsets.US_ASCII).lowercase(Locale.ROOT)
                if (brand == "avif" || brand == "avis") {
                    return DetectedImageFormat(mimeType = "image/avif", extension = "avif")
                }
                if (brand == "heic" || brand == "heix" || brand == "mif1" || brand == "msf1") {
                    return DetectedImageFormat(mimeType = "image/heif", extension = "heic")
                }
            }
        }
        if (headerBytes.size >= 2 && headerBytes[0] == 0x42.toByte() && headerBytes[1] == 0x4D.toByte()) {
            return DetectedImageFormat(mimeType = "image/bmp", extension = "bmp")
        }

        return sniffFromUrl(fallbackUrl)
            ?: DetectedImageFormat(mimeType = "image/jpeg", extension = "jpg")
    }

    fun buildExportFileName(
        instant: Instant,
        extension: String,
    ): String {
        val safeExt = extension.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }.ifEmpty { "jpg" }
        val stamp = FILE_TIMESTAMP_FORMATTER.format(instant)
        return "loomfeed-$stamp.$safeExt"
    }

    private fun sniffFromUrl(fallbackUrl: String?): DetectedImageFormat? {
        val trimmed = fallbackUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val path = runCatching { URI(trimmed).path }.getOrNull().orEmpty()
        val ext = path.substringAfterLast('/', "")
            .substringAfterLast('.', "")
            .lowercase(Locale.ROOT)
        return when (ext) {
            "png" -> DetectedImageFormat("image/png", "png")
            "jpg", "jpeg" -> DetectedImageFormat("image/jpeg", "jpg")
            "gif" -> DetectedImageFormat("image/gif", "gif")
            "webp" -> DetectedImageFormat("image/webp", "webp")
            "avif" -> DetectedImageFormat("image/avif", "avif")
            "heic", "heif" -> DetectedImageFormat("image/heif", "heic")
            "bmp" -> DetectedImageFormat("image/bmp", "bmp")
            else -> null
        }
    }

    private fun matchesPrefix(bytes: ByteArray, prefix: ByteArray): Boolean {
        for (i in prefix.indices) {
            if (bytes[i] != prefix[i]) return false
        }
        return true
    }
}
