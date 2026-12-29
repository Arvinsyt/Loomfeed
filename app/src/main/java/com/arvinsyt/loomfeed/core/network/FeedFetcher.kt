package com.arvinsyt.loomfeed.core.network

import com.arvinsyt.loomfeed.core.model.DispatcherProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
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
        val retryAfterHeader: String? = null,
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
    ): FeedFetchResult = withContext(dispatcherProvider.io) {
        val execution = HttpRedirectSupport.executeFollowingRedirects(
            client = client,
            initialUrl = url,
        ) { targetUrl ->
            val builder = Request.Builder()
                .url(targetUrl)
                .header(
                    "Accept",
                    "application/rss+xml, application/atom+xml, application/feed+json, application/json;q=0.9, application/xml;q=0.9, text/xml;q=0.8, */*;q=0.7",
                )
            if (!etag.isNullOrBlank()) {
                builder.header("If-None-Match", etag)
            }
            if (!lastModified.isNullOrBlank()) {
                builder.header("If-Modified-Since", lastModified)
            }
            builder.build()
        }

        val completed = when (execution) {
            is RedirectExecutionOutcome.Completed -> execution
            is RedirectExecutionOutcome.HttpError -> {
                return@withContext FeedFetchResult.HttpError(execution.statusCode, execution.message)
            }
            is RedirectExecutionOutcome.NetworkError -> {
                return@withContext FeedFetchResult.NetworkError(execution.message)
            }
        }

        completed.response.use { res ->
            if (res.code == 304) {
                return@withContext FeedFetchResult.NotModified(
                    canonicalUrlAfterPermanentRedirects = completed.canonicalUrlAfterPermanentRedirects,
                    etag = res.header("ETag") ?: etag,
                    lastModified = res.header("Last-Modified") ?: lastModified,
                )
            }

            if (!res.isSuccessful) {
                return@withContext FeedFetchResult.HttpError(
                    statusCode = res.code,
                    message = res.message.ifBlank { "HTTP ${res.code}" },
                    retryAfterHeader = res.header("Retry-After"),
                )
            }

            val body = res.body
                ?: return@withContext FeedFetchResult.NetworkError("Empty response body")
            if (body.contentLength() > maxBytes) {
                completed.call.cancel()
                return@withContext FeedFetchResult.TooLarge
            }

            val payload = try {
                readBytesWithLimit(body.byteStream(), maxBytes)
                    ?: run {
                        completed.call.cancel()
                        return@withContext FeedFetchResult.TooLarge
                    }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ioe: IOException) {
                return@withContext FeedFetchResult.NetworkError(ioe.message ?: "Failed reading response")
            }

            FeedFetchResult.Success(
                bytes = payload,
                contentTypeCharset = body.contentType()?.charset()?.name(),
                canonicalUrlAfterPermanentRedirects = completed.canonicalUrlAfterPermanentRedirects,
                etag = res.header("ETag"),
                lastModified = res.header("Last-Modified"),
            )
        }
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
    }
}
