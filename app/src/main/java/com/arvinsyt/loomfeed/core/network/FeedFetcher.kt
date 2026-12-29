package com.arvinsyt.loomfeed.core.network

import com.arvinsyt.loomfeed.core.feed.UrlNormalizer
import com.arvinsyt.loomfeed.core.model.DispatcherProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException

sealed interface FeedFetchResult {
    data class Success(
        val bytes: ByteArray,
        val contentTypeCharset: String?,
        val canonicalUrlAfterPermanentRedirects: String,
        val etag: String?,
        val lastModified: String?,
    ) : FeedFetchResult {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Success) return false
            return bytes.contentEquals(other.bytes) &&
                contentTypeCharset == other.contentTypeCharset &&
                canonicalUrlAfterPermanentRedirects == other.canonicalUrlAfterPermanentRedirects &&
                etag == other.etag &&
                lastModified == other.lastModified
        }

        override fun hashCode(): Int {
            var result = bytes.contentHashCode()
            result = 31 * result + (contentTypeCharset?.hashCode() ?: 0)
            result = 31 * result + canonicalUrlAfterPermanentRedirects.hashCode()
            result = 31 * result + (etag?.hashCode() ?: 0)
            result = 31 * result + (lastModified?.hashCode() ?: 0)
            return result
        }
    }

    data class NotModified(
        val canonicalUrlAfterPermanentRedirects: String,
        val etag: String?,
        val lastModified: String?,
    ) : FeedFetchResult

    data class HttpError(
        val statusCode: Int,
        val message: String,
    ) : FeedFetchResult

    data class NetworkError(
        val message: String,
    ) : FeedFetchResult

    data object TooLarge : FeedFetchResult
}

interface FeedFetcher {
    suspend fun fetch(
        url: String,
        etag: String? = null,
        lastModified: String? = null,
        callTimeoutMillis: Long? = null,
    ): FeedFetchResult
}

class OkHttpFeedFetcher(
    httpClient: OkHttpClient,
    private val dispatcherProvider: DispatcherProvider,
    private val maxBytes: Long = DEFAULT_MAX_FEED_BYTES,
) : FeedFetcher {

    private val client: OkHttpClient = httpClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    override suspend fun fetch(
        url: String,
        etag: String?,
        lastModified: String?,
        callTimeoutMillis: Long?,
    ): FeedFetchResult = withContext(dispatcherProvider.io) {
        var currentUrl = UrlNormalizer.normalize(url)
            ?: return@withContext FeedFetchResult.NetworkError("Invalid URL: $url")
        var canonicalUrl = currentUrl
        var seenTemporaryRedirect = false
        var redirects = 0
        val effectiveClient = if (callTimeoutMillis != null) {
            client.newBuilder()
                .callTimeout(callTimeoutMillis, java.util.concurrent.TimeUnit.MILLISECONDS)
                .build()
        } else {
            client
        }

        while (true) {
            val requestBuilder = Request.Builder()
                .url(currentUrl)
                .header(
                    "Accept",
                    "application/rss+xml, application/atom+xml, application/feed+json, application/json;q=0.9, application/xml;q=0.9, text/xml;q=0.8, */*;q=0.7",
                )
            if (!etag.isNullOrBlank()) {
                requestBuilder.header("If-None-Match", etag)
            }
            if (!lastModified.isNullOrBlank()) {
                requestBuilder.header("If-Modified-Since", lastModified)
            }

            val response: Response = try {
                effectiveClient.newCall(requestBuilder.build()).execute()
            } catch (ce: CancellationException) {
                throw ce
            } catch (ioe: IOException) {
                return@withContext FeedFetchResult.NetworkError(ioe.message ?: "Network error")
            }

            response.use { res ->
                val code = res.code
                if (code in REDIRECT_CODES) {
                    val location = res.header("Location")
                        ?: return@withContext FeedFetchResult.HttpError(code, "Redirect missing Location header")
                    if (redirects >= MAX_REDIRECTS) {
                        return@withContext FeedFetchResult.NetworkError("Too many redirects")
                    }
                    val nextUrl = UrlNormalizer.resolveUrl(currentUrl, location)
                        ?: return@withContext FeedFetchResult.NetworkError("Invalid redirect target: $location")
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

                if (code == 304) {
                    return@withContext FeedFetchResult.NotModified(
                        canonicalUrlAfterPermanentRedirects = canonicalUrl,
                        etag = res.header("ETag") ?: etag,
                        lastModified = res.header("Last-Modified") ?: lastModified,
                    )
                }

                if (!res.isSuccessful) {
                    return@withContext FeedFetchResult.HttpError(
                        statusCode = code,
                        message = res.message.ifBlank { "HTTP $code" },
                    )
                }

                val body = res.body
                    ?: return@withContext FeedFetchResult.NetworkError("Empty response body")
                val contentLength = body.contentLength()
                if (contentLength > maxBytes) {
                    return@withContext FeedFetchResult.TooLarge
                }

                val payload = try {
                    readBytesWithLimit(body.byteStream(), maxBytes)
                        ?: return@withContext FeedFetchResult.TooLarge
                } catch (ce: CancellationException) {
                    throw ce
                } catch (ioe: IOException) {
                    return@withContext FeedFetchResult.NetworkError(ioe.message ?: "Failed reading response")
                }

                return@withContext FeedFetchResult.Success(
                    bytes = payload,
                    contentTypeCharset = body.contentType()?.charset()?.name(),
                    canonicalUrlAfterPermanentRedirects = canonicalUrl,
                    etag = res.header("ETag"),
                    lastModified = res.header("Last-Modified"),
                )
            }
        }

        @Suppress("UNREACHABLE_CODE")
        FeedFetchResult.NetworkError("Unexpected redirect loop exit")
    }

    private fun readBytesWithLimit(input: java.io.InputStream, limit: Long): ByteArray? {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            total += read
            if (total > limit) return null
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    companion object {
        const val DEFAULT_MAX_FEED_BYTES = 5L * 1024L * 1024L
        private const val MAX_REDIRECTS = 10
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
