package com.arvinsyt.loomfeed.core.network

import com.arvinsyt.loomfeed.core.feed.UrlNormalizer
import com.arvinsyt.loomfeed.core.model.DispatcherProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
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
        val stoppedAtHeadEnd: Boolean,
    ) : DiscoveryFetchResult {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Content) return false
            return bytes.contentEquals(other.bytes) &&
                contentType == other.contentType &&
                contentTypeCharset == other.contentTypeCharset &&
                canonicalUrlAfterPermanentRedirects == other.canonicalUrlAfterPermanentRedirects &&
                finalUrl == other.finalUrl &&
                etag == other.etag &&
                lastModified == other.lastModified &&
                stoppedAtHeadEnd == other.stoppedAtHeadEnd
        }

        override fun hashCode(): Int {
            var result = bytes.contentHashCode()
            result = 31 * result + (contentType?.hashCode() ?: 0)
            result = 31 * result + (contentTypeCharset?.hashCode() ?: 0)
            result = 31 * result + canonicalUrlAfterPermanentRedirects.hashCode()
            result = 31 * result + finalUrl.hashCode()
            result = 31 * result + (etag?.hashCode() ?: 0)
            result = 31 * result + (lastModified?.hashCode() ?: 0)
            result = 31 * result + stoppedAtHeadEnd.hashCode()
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
        var currentUrl = UrlNormalizer.normalize(url)
            ?: return@withContext DiscoveryFetchResult.NetworkError("Invalid URL: $url")
        var canonicalUrl = currentUrl
        var seenTemporaryRedirect = false
        var redirects = 0
        val effectiveClient = clientWithTimeout(callTimeoutMillis)

        while (true) {
            val request = Request.Builder()
                .url(currentUrl)
                .header(
                    "Accept",
                    "application/rss+xml, application/atom+xml, application/feed+json, application/json;q=0.9, application/xml;q=0.9, text/html;q=0.8, */*;q=0.7",
                )
                .build()

            val call: Call = effectiveClient.newCall(request)
            val response: Response = try {
                call.execute()
            } catch (ce: CancellationException) {
                throw ce
            } catch (ioe: IOException) {
                return@withContext DiscoveryFetchResult.NetworkError(ioe.message ?: "Network error")
            }

            response.use { res ->
                val code = res.code
                if (code in REDIRECT_CODES) {
                    val location = res.header("Location")
                        ?: return@withContext DiscoveryFetchResult.HttpError(code, "Redirect missing Location header")
                    if (redirects >= MAX_REDIRECTS) {
                        return@withContext DiscoveryFetchResult.NetworkError("Too many redirects")
                    }
                    val nextUrl = UrlNormalizer.resolveUrl(currentUrl, location)
                        ?: return@withContext DiscoveryFetchResult.NetworkError("Invalid redirect target: $location")
                    if (code == 301 || code == 308) {
                        if (!seenTemporaryRedirect) {
                            canonicalUrl = nextUrl
                        }
                    } else {
                        seenTemporaryRedirect = true
                    }
                    currentUrl = nextUrl
                    redirects++
                    return@use
                }

                if (!res.isSuccessful) {
                    return@withContext DiscoveryFetchResult.HttpError(
                        statusCode = code,
                        message = res.message.ifBlank { "HTTP $code" },
                    )
                }

                val body = res.body
                    ?: return@withContext DiscoveryFetchResult.NetworkError("Empty response body")
                val mediaType = body.contentType()
                val mimeType = mediaType?.let { "${it.type}/${it.subtype}".lowercase(Locale.ROOT) }
                val charsetName = mediaType?.charset()?.name()
                val declaredHtml = mimeType == "text/html" || mimeType == "application/xhtml+xml"

                if (!declaredHtml) {
                    val contentLength = body.contentLength()
                    if (contentLength > maxFeedBytes) {
                        call.cancel()
                        return@withContext DiscoveryFetchResult.TooLarge
                    }
                }

                val readResult = try {
                    readResourceBody(
                        input = body.byteStream(),
                        declaredHtml = declaredHtml,
                        cancelCall = { call.cancel() },
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (ioe: IOException) {
                    return@withContext DiscoveryFetchResult.NetworkError(ioe.message ?: "Failed reading response")
                }

                return@withContext when (readResult) {
                    ReadOutcome.TooLarge -> DiscoveryFetchResult.TooLarge
                    is ReadOutcome.Data -> DiscoveryFetchResult.Content(
                        bytes = readResult.bytes,
                        contentType = mimeType,
                        contentTypeCharset = charsetName,
                        canonicalUrlAfterPermanentRedirects = canonicalUrl,
                        finalUrl = currentUrl,
                        etag = res.header("ETag"),
                        lastModified = res.header("Last-Modified"),
                        stoppedAtHeadEnd = readResult.stoppedAtHeadEnd,
                    )
                }
            }
        }

        @Suppress("UNREACHABLE_CODE")
        DiscoveryFetchResult.NetworkError("Unexpected redirect loop exit")
    }

    override suspend fun probeFaviconExists(
        url: String,
        callTimeoutMillis: Long,
    ): Boolean = withContext(dispatcherProvider.io) {
        val normalized = UrlNormalizer.normalize(url) ?: return@withContext false
        val effectiveClient = clientWithTimeout(callTimeoutMillis)

        when (val headOutcome = probeMethod(effectiveClient, normalized, useGet = false)) {
            ProbeOutcome.EXISTS -> true
            ProbeOutcome.NOT_FOUND -> false
            ProbeOutcome.METHOD_NOT_ALLOWED -> probeMethod(effectiveClient, normalized, useGet = true) == ProbeOutcome.EXISTS
        }
    }

    private fun probeMethod(
        effectiveClient: OkHttpClient,
        startUrl: String,
        useGet: Boolean,
    ): ProbeOutcome {
        var currentUrl = startUrl
        var redirects = 0

        while (true) {
            val builder = Request.Builder()
                .url(currentUrl)
                .header("Accept", "image/*, */*;q=0.5")
            if (useGet) {
                builder.get()
            } else {
                builder.head()
            }

            val call = effectiveClient.newCall(builder.build())
            val response = try {
                call.execute()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: IOException) {
                return ProbeOutcome.NOT_FOUND
            }

            response.use { res ->
                val code = res.code
                if (code in REDIRECT_CODES) {
                    val location = res.header("Location") ?: return ProbeOutcome.NOT_FOUND
                    if (redirects >= MAX_FAVICON_REDIRECTS) return ProbeOutcome.NOT_FOUND
                    currentUrl = UrlNormalizer.resolveUrl(currentUrl, location) ?: return ProbeOutcome.NOT_FOUND
                    redirects++
                    return@use
                }

                if (!useGet && (code == 405 || code == 501)) {
                    return ProbeOutcome.METHOD_NOT_ALLOWED
                }
                if (!res.isSuccessful) {
                    return ProbeOutcome.NOT_FOUND
                }

                val body = res.body
                val contentTypeHeader = res.header("Content-Type")
                val mime = contentTypeHeader?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
                if (mime != null && (mime == "text/html" || mime == "application/xhtml+xml" || mime == "text/plain")) {
                    call.cancel()
                    return ProbeOutcome.NOT_FOUND
                }
                val declaredContentLength = res.header("Content-Length")?.trim()?.toLongOrNull()
                if (declaredContentLength == 0L) {
                    call.cancel()
                    return ProbeOutcome.NOT_FOUND
                }
                if (useGet && body != null) {
                    val firstByte = try {
                        body.byteStream().read()
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: IOException) {
                        -1
                    }
                    call.cancel()
                    return if (firstByte != -1) ProbeOutcome.EXISTS else ProbeOutcome.NOT_FOUND
                }
                return ProbeOutcome.EXISTS
            }
        }
    }

    private fun readResourceBody(
        input: InputStream,
        declaredHtml: Boolean,
        cancelCall: () -> Unit,
    ): ReadOutcome {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        var isHtmlMode = declaredHtml
        var sniffed = declaredHtml

        while (true) {
            val read = input.read(buffer)
            if (read == -1) break

            if (!sniffed) {
                val probeBytes = if (output.size() == 0) {
                    buffer.copyOf(read)
                } else {
                    output.toByteArray() + buffer.copyOf(read)
                }
                if (probeBytes.size >= 32 || looksLikeHtmlPrefix(probeBytes)) {
                    isHtmlMode = looksLikeHtmlPrefix(probeBytes)
                    sniffed = true
                }
            }

            if (isHtmlMode) {
                val remaining = (maxHtmlHeadBytes - output.size()).toInt()
                if (remaining <= 0) {
                    cancelCall()
                    return ReadOutcome.Data(output.toByteArray(), stoppedAtHeadEnd = false)
                }
                val toWrite = minOf(read, remaining)
                val prevSize = output.size()
                output.write(buffer, 0, toWrite)

                val currentBytes = output.toByteArray()
                val searchStart = (prevSize - CLOSING_HEAD_TAG.size).coerceAtLeast(0)
                val headEndIndex = indexOfAsciiIgnoreCase(currentBytes, CLOSING_HEAD_TAG, searchStart)
                if (headEndIndex != -1) {
                    val endExclusive = headEndIndex + CLOSING_HEAD_TAG.size
                    cancelCall()
                    return ReadOutcome.Data(
                        bytes = currentBytes.copyOf(endExclusive),
                        stoppedAtHeadEnd = true,
                    )
                }
                if (output.size().toLong() >= maxHtmlHeadBytes) {
                    cancelCall()
                    return ReadOutcome.Data(currentBytes, stoppedAtHeadEnd = false)
                }
            } else {
                if (output.size().toLong() + read > maxFeedBytes) {
                    cancelCall()
                    return ReadOutcome.TooLarge
                }
                output.write(buffer, 0, read)
            }
        }

        return ReadOutcome.Data(output.toByteArray(), stoppedAtHeadEnd = false)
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

    private sealed interface ReadOutcome {
        data class Data(
            val bytes: ByteArray,
            val stoppedAtHeadEnd: Boolean,
        ) : ReadOutcome

        data object TooLarge : ReadOutcome
    }

    private companion object {
        const val MAX_REDIRECTS = 10
        const val MAX_FAVICON_REDIRECTS = 5
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        val CLOSING_HEAD_TAG = "</head>".toByteArray(Charsets.US_ASCII)
    }
}
