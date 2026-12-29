package com.arvinsyt.loomfeed.core.network

import com.arvinsyt.loomfeed.core.feed.UrlNormalizer
import kotlinx.coroutines.CancellationException
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.Locale

internal sealed interface RedirectExecutionOutcome {
    data class Completed(
        val call: Call,
        val response: Response,
        val canonicalUrlAfterPermanentRedirects: String,
        val finalUrl: String,
    ) : RedirectExecutionOutcome

    data class HttpError(
        val statusCode: Int,
        val message: String,
    ) : RedirectExecutionOutcome

    data class NetworkError(
        val message: String,
    ) : RedirectExecutionOutcome
}

internal object HttpRedirectSupport {

    private const val MAX_REDIRECTS = 10
    val REDIRECT_CODES: Set<Int> = setOf(301, 302, 303, 307, 308)

    fun isHtmlMimeType(mimeType: String?): Boolean {
        val lower = mimeType?.lowercase(Locale.ROOT) ?: return false
        return lower == "text/html" || lower == "application/xhtml+xml"
    }

    fun executeFollowingRedirects(
        client: OkHttpClient,
        initialUrl: String,
        maxRedirects: Int = MAX_REDIRECTS,
        buildRequest: (String) -> Request,
    ): RedirectExecutionOutcome {
        var currentUrl = UrlNormalizer.normalize(initialUrl)
            ?: return RedirectExecutionOutcome.NetworkError("Invalid URL: $initialUrl")
        var canonicalUrl = currentUrl
        var seenTemporaryRedirect = false
        var redirects = 0

        while (true) {
            val call = client.newCall(buildRequest(currentUrl))
            val response = try {
                call.execute()
            } catch (ce: CancellationException) {
                throw ce
            } catch (ioe: IOException) {
                return RedirectExecutionOutcome.NetworkError(ioe.message ?: "Network error")
            }

            val code = response.code
            if (code in REDIRECT_CODES) {
                val location = response.header("Location")
                response.close()
                if (location == null) {
                    return RedirectExecutionOutcome.HttpError(code, "Redirect missing Location header")
                }
                if (redirects >= maxRedirects) {
                    return RedirectExecutionOutcome.NetworkError("Too many redirects")
                }
                val nextUrl = UrlNormalizer.resolveUrl(currentUrl, location)
                    ?: return RedirectExecutionOutcome.NetworkError("Invalid redirect target: $location")
                if (code == 301 || code == 308) {
                    if (!seenTemporaryRedirect) {
                        canonicalUrl = nextUrl
                    }
                } else {
                    seenTemporaryRedirect = true
                }
                currentUrl = nextUrl
                redirects++
                continue
            }

            return RedirectExecutionOutcome.Completed(
                call = call,
                response = response,
                canonicalUrlAfterPermanentRedirects = canonicalUrl,
                finalUrl = currentUrl,
            )
        }
    }
}
