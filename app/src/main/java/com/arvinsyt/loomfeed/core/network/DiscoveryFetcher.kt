package com.arvinsyt.loomfeed.core.network

import com.arvinsyt.loomfeed.core.feed.UrlNormalizer
import com.arvinsyt.loomfeed.core.model.DispatcherProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.TimeUnit

interface DiscoveryFetcher {
    suspend fun fetchResource(
        url: String,
        callTimeoutMillis: Long? = null,
    ): DiscoveryFetchResult

    suspend fun probeFaviconExists(
        url: String,
        callTimeoutMillis: Long = DEFAULT_FAVICON_PROBE_TIMEOUT_MILLIS,
    ): Boolean

    companion object {
        const val DEFAULT_MAX_HTML_HEAD_BYTES = 1L * 1024L * 1024L
        const val DEFAULT_FAVICON_PROBE_TIMEOUT_MILLIS = 5_000L
    }
}

sealed interface DiscoveryFetchResult {
    data class Content(
        val bytes: ByteArray,
        val contentType: String?,
        val contentTypeCharset: String?,
        val canonicalUrlAfterPermanentRedirects: String,
        val finalUrl: String,
        val etag: String?,
        val lastModified: String?,
    ) : DiscoveryFetchResult {
        val isHtml: Boolean
            get() = HttpRedirectSupport.isHtmlMimeType(contentType)

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Content) return false
            return bytes.contentEquals(other.bytes) &&
                contentType == other.contentType &&
                contentTypeCharset == other.contentTypeCharset &&
                canonicalUrlAfterPermanentRedirects == other.canonicalUrlAfterPermanentRedirects &&
                finalUrl == other.finalUrl &&
                etag == other.etag &&
                lastModified == other.lastModified
        }

        override fun hashCode(): Int {
            var result = bytes.contentHashCode()
            result = 31 * result + (contentType?.hashCode() ?: 0)
            result = 31 * result + (contentTypeCharset?.hashCode() ?: 0)
            result = 31 * result + canonicalUrlAfterPermanentRedirects.hashCode()
            result = 31 * result + finalUrl.hashCode()
            result = 31 * result + (etag?.hashCode() ?: 0)
            result = 31 * result + (lastModified?.hashCode() ?: 0)
            return result
        }
    }

    data class HttpError(
        val statusCode: Int,
        val message: String,
    ) : DiscoveryFetchResult

    data class NetworkError(
        val message: String,
    ) : DiscoveryFetchResult

    data object TooLarge : DiscoveryFetchResult
}

class OkHttpDiscoveryFetcher(
    httpClient: OkHttpClient,
    private val dispatcherProvider: DispatcherProvider,
    private val maxFeedBytes: Long = OkHttpFeedFetcher.DEFAULT_MAX_FEED_BYTES,
    private val maxHtmlHeadBytes: Long = DiscoveryFetcher.DEFAULT_MAX_HTML_HEAD_BYTES,
) : DiscoveryFetcher {

    private val client: OkHttpClient = httpClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    override suspend fun fetchResource(
        url: String,
        callTimeoutMillis: Long?,
    ): DiscoveryFetchResult = withContext(dispatcherProvider.io) {
        val effectiveClient = clientWithTimeout(callTimeoutMillis)
        val execution = HttpRedirectSupport.executeFollowingRedirects(
            client = effectiveClient,
            initialUrl = url,
        ) { targetUrl ->
            Request.Builder()
                .url(targetUrl)
                .header(
                    "Accept",
                    "application/rss+xml, application/atom+xml, application/feed+json, application/json;q=0.9, application/xml;q=0.9, text/html;q=0.8, */*;q=0.7",
                )
                .build()
        }

        val completed = when (execution) {
            is RedirectExecutionOutcome.Completed -> execution
            is RedirectExecutionOutcome.HttpError -> {
                return@withContext DiscoveryFetchResult.HttpError(execution.statusCode, execution.message)
            }
            is RedirectExecutionOutcome.NetworkError -> {
                return@withContext DiscoveryFetchResult.NetworkError(execution.message)
            }
        }

        completed.response.use { res ->
            if (!res.isSuccessful) {
                return@withContext DiscoveryFetchResult.HttpError(
                    statusCode = res.code,
                    message = res.message.ifBlank { "HTTP ${res.code}" },
                )
            }

            val body = res.body
                ?: return@withContext DiscoveryFetchResult.NetworkError("Empty response body")
            val mediaType = body.contentType()
            val mimeType = mediaType?.let { "${it.type}/${it.subtype}".lowercase(Locale.ROOT) }
            val charsetName = mediaType?.charset()?.name()
            val declaredHtml = HttpRedirectSupport.isHtmlMimeType(mimeType)

            if (!declaredHtml && body.contentLength() > maxFeedBytes) {
                completed.call.cancel()
                return@withContext DiscoveryFetchResult.TooLarge
            }

            val payload = try {
                readResourceBody(
                    input = body.byteStream(),
                    declaredHtml = declaredHtml,
                    cancelCall = { completed.call.cancel() },
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (ioe: IOException) {
                return@withContext DiscoveryFetchResult.NetworkError(ioe.message ?: "Failed reading response")
            }

            when (payload) {
                null -> DiscoveryFetchResult.TooLarge
                else -> DiscoveryFetchResult.Content(
                    bytes = payload,
                    contentType = mimeType,
                    contentTypeCharset = charsetName,
                    canonicalUrlAfterPermanentRedirects = completed.canonicalUrlAfterPermanentRedirects,
                    finalUrl = completed.finalUrl,
                    etag = res.header("ETag"),
                    lastModified = res.header("Last-Modified"),
                )
            }
        }
    }

    override suspend fun probeFaviconExists(
        url: String,
        callTimeoutMillis: Long,
    ): Boolean = withContext(dispatcherProvider.io) {
        val normalized = UrlNormalizer.normalize(url) ?: return@withContext false
        val effectiveClient = clientWithTimeout(callTimeoutMillis)

        when (probeMethod(effectiveClient, normalized, useGet = false)) {
            ProbeOutcome.EXISTS -> true
            ProbeOutcome.NOT_FOUND -> false
            ProbeOutcome.METHOD_NOT_ALLOWED ->
                probeMethod(effectiveClient, normalized, useGet = true) == ProbeOutcome.EXISTS
        }
    }

    private fun probeMethod(
        effectiveClient: OkHttpClient,
        startUrl: String,
        useGet: Boolean,
    ): ProbeOutcome {
        val execution = HttpRedirectSupport.executeFollowingRedirects(
            client = effectiveClient,
            initialUrl = startUrl,
            maxRedirects = MAX_FAVICON_REDIRECTS,
        ) { targetUrl ->
            val builder = Request.Builder()
                .url(targetUrl)
                .header("Accept", "image/*, */*;q=0.5")
            if (useGet) builder.get() else builder.head()
            builder.build()
        }

        val completed = execution as? RedirectExecutionOutcome.Completed ?: return ProbeOutcome.NOT_FOUND
        completed.response.use { res ->
            if (!useGet && (res.code == 405 || res.code == 501)) {
                return ProbeOutcome.METHOD_NOT_ALLOWED
            }
            if (!res.isSuccessful) {
                return ProbeOutcome.NOT_FOUND
            }

            val mime = res.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
            if (mime != null && (HttpRedirectSupport.isHtmlMimeType(mime) || mime == "text/plain")) {
                completed.call.cancel()
                return ProbeOutcome.NOT_FOUND
            }
            if (res.header("Content-Length")?.trim()?.toLongOrNull() == 0L) {
                completed.call.cancel()
                return ProbeOutcome.NOT_FOUND
            }
            if (useGet) {
                val body = res.body ?: return ProbeOutcome.NOT_FOUND
                val firstByte = try {
                    body.byteStream().read()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: IOException) {
                    -1
                }
                completed.call.cancel()
                return if (firstByte != -1) ProbeOutcome.EXISTS else ProbeOutcome.NOT_FOUND
            }
            return ProbeOutcome.EXISTS
        }
    }

    private fun readResourceBody(
        input: InputStream,
        declaredHtml: Boolean,
        cancelCall: () -> Unit,
    ): ByteArray? {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        val tailOverlap = ByteArray(CLOSING_HEAD_TAG.size - 1)
        var tailLength = 0
        var isHtmlMode = declaredHtml
        var htmlModeDetermined = declaredHtml

        while (true) {
            val read = input.read(buffer)
            if (read == -1) break

            if (!htmlModeDetermined) {
                val probeBytes = if (output.size() == 0) {
                    buffer.copyOf(read)
                } else {
                    output.toByteArray() + buffer.copyOf(read)
                }
                if (probeBytes.size >= 32 || looksLikeHtmlPrefix(probeBytes)) {
                    isHtmlMode = looksLikeHtmlPrefix(probeBytes)
                    htmlModeDetermined = true
                    if (isHtmlMode && output.size() > 0) {
                        val existing = output.toByteArray()
                        val existingMatch = indexOfAsciiIgnoreCase(existing, CLOSING_HEAD_TAG, 0)
                        if (existingMatch != -1) {
                            cancelCall()
                            return existing.copyOf(existingMatch + CLOSING_HEAD_TAG.size)
                        }
                        tailLength = minOf(existing.size, tailOverlap.size)
                        System.arraycopy(existing, existing.size - tailLength, tailOverlap, 0, tailLength)
                    }
                }
            }

            if (isHtmlMode) {
                val remaining = (maxHtmlHeadBytes - output.size()).toInt()
                if (remaining <= 0) {
                    cancelCall()
                    return output.toByteArray()
                }
                val toWrite = minOf(read, remaining)
                val scanWindow = ByteArray(tailLength + toWrite)
                if (tailLength > 0) {
                    System.arraycopy(tailOverlap, 0, scanWindow, 0, tailLength)
                }
                System.arraycopy(buffer, 0, scanWindow, tailLength, toWrite)

                val matchIndex = indexOfAsciiIgnoreCase(scanWindow, CLOSING_HEAD_TAG, 0)
                if (matchIndex != -1) {
                    val bytesToWriteFromChunk = (matchIndex + CLOSING_HEAD_TAG.size) - tailLength
                    if (bytesToWriteFromChunk > 0) {
                        output.write(buffer, 0, bytesToWriteFromChunk)
                    }
                    cancelCall()
                    return output.toByteArray()
                }

                output.write(buffer, 0, toWrite)
                if (output.size().toLong() >= maxHtmlHeadBytes) {
                    cancelCall()
                    return output.toByteArray()
                }

                val nextTailLength = minOf(scanWindow.size, tailOverlap.size)
                System.arraycopy(scanWindow, scanWindow.size - nextTailLength, tailOverlap, 0, nextTailLength)
                tailLength = nextTailLength
            } else {
                if (output.size().toLong() + read > maxFeedBytes) {
                    cancelCall()
                    return null
                }
                output.write(buffer, 0, read)
            }
        }

        return output.toByteArray()
    }

    private fun looksLikeHtmlPrefix(bytes: ByteArray): Boolean {
        val start = skipBomAndWhitespace(bytes)
        if (start >= bytes.size) return false
        val probeLen = minOf(bytes.size - start, 64)
        val prefix = String(bytes, start, probeLen, Charsets.ISO_8859_1).lowercase(Locale.ROOT)
        return prefix.startsWith("<!doctype html") ||
            prefix.startsWith("<html") ||
            prefix.startsWith("<head")
    }

    private fun skipBomAndWhitespace(bytes: ByteArray): Int {
        var idx = 0
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            idx = 3
        }
        while (idx < bytes.size) {
            val b = bytes[idx].toInt() and 0xFF
            if (b == ' '.code || b == '\t'.code || b == '\n'.code || b == '\r'.code) {
                idx++
            } else {
                break
            }
        }
        return idx
    }

    private fun indexOfAsciiIgnoreCase(haystack: ByteArray, needleLowerAscii: ByteArray, fromIndex: Int): Int {
        val maxStart = haystack.size - needleLowerAscii.size
        if (maxStart < fromIndex) return -1
        for (i in fromIndex..maxStart) {
            var matched = true
            for (j in needleLowerAscii.indices) {
                var hb = haystack[i + j].toInt() and 0xFF
                if (hb in 'A'.code..'Z'.code) {
                    hb += 32
                }
                if (hb != (needleLowerAscii[j].toInt() and 0xFF)) {
                    matched = false
                    break
                }
            }
            if (matched) return i
        }
        return -1
    }

    private fun clientWithTimeout(callTimeoutMillis: Long?): OkHttpClient =
        if (callTimeoutMillis != null) {
            client.newBuilder()
                .callTimeout(callTimeoutMillis, TimeUnit.MILLISECONDS)
                .build()
        } else {
            client
        }

    private enum class ProbeOutcome {
        EXISTS,
        NOT_FOUND,
        METHOD_NOT_ALLOWED,
    }

    private companion object {
        const val MAX_FAVICON_REDIRECTS = 5
        val CLOSING_HEAD_TAG = "</head>".toByteArray(Charsets.US_ASCII)
    }
}
