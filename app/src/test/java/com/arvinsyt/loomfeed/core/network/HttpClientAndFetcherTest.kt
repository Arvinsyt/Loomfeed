package com.arvinsyt.loomfeed.core.network

import com.arvinsyt.loomfeed.testing.TestDispatcherProvider
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class HttpClientAndFetcherTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun baseClient_configuresUserAgentBrotliAndRequiredTimeouts() = runTest {
        val client = LoomfeedHttpClientFactory.createBaseClient("1.2.3")
        assertEquals(10_000, client.connectTimeoutMillis)
        assertEquals(15_000, client.readTimeoutMillis)
        assertEquals(25_000, client.callTimeoutMillis)

        server.enqueue(MockResponse().setBody("<rss version=\"2.0\"><channel><title>OK</title></channel></rss>"))
        val fetcher = OkHttpFeedFetcher(
            httpClient = client,
            dispatcherProvider = TestDispatcherProvider(StandardTestDispatcher(testScheduler)),
        )
        val result = fetcher.fetch(server.url("/feed.xml").toString())
        assertTrue(result is FeedFetchResult.Success)

        val request = server.takeRequest()
        assertEquals(
            "Loomfeed/1.2.3 (Android; +https://github.com/Arvinsyt/Loomfeed)",
            request.getHeader("User-Agent"),
        )
        val acceptEncoding = request.getHeader("Accept-Encoding").orEmpty()
        assertTrue("Expected Brotli in Accept-Encoding, got '$acceptEncoding'", acceptEncoding.contains("br"))
        val accept = request.getHeader("Accept").orEmpty()
        assertTrue("Expected JSON Feed MIME in Accept, got '$accept'", accept.contains("application/feed+json"))
    }

    @Test
    fun feedFetcher_enforces5MbCapAndTracks308PermanentVs307TemporaryRedirects() = runTest {
        val client = LoomfeedHttpClientFactory.createBaseClient("test")
        val dispatchers = TestDispatcherProvider(StandardTestDispatcher(testScheduler))
        val fetcher = OkHttpFeedFetcher(
            httpClient = client,
            dispatcherProvider = dispatchers,
            maxBytes = 1024L,
        )

        // Chunked response exceeding limit must return TooLarge
        server.enqueue(MockResponse().setChunkedBody("x".repeat(2048), 256))
        val tooLarge = fetcher.fetch(server.url("/huge.xml").toString())
        assertEquals(FeedFetchResult.TooLarge, tooLarge)

        // 308 permanent redirect updates canonical URL; subsequent 307 temporary does NOT overwrite it
        val permanentTarget = server.url("/moved-permanently/feed.xml").toString()
        server.enqueue(MockResponse().setResponseCode(308).addHeader("Location", "/moved-permanently/feed.xml"))
        server.enqueue(MockResponse().setResponseCode(307).addHeader("Location", "/temp-mirror/feed.xml"))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("ETag", "\"etag-308\"")
                .addHeader("Last-Modified", "Mon, 28 Dec 2026 00:00:00 GMT")
                .setBody("<rss version=\"2.0\"><channel><title>Moved</title></channel></rss>"),
        )

        val movedResult = fetcher.fetch(server.url("/old/feed.xml").toString())
        assertTrue("Expected Success, got $movedResult", movedResult is FeedFetchResult.Success)
        val success = movedResult as FeedFetchResult.Success
        assertEquals(permanentTarget, success.canonicalUrlAfterPermanentRedirects)
        assertEquals("\"etag-308\"", success.etag)
        assertEquals("Mon, 28 Dec 2026 00:00:00 GMT", success.lastModified)
    }

    @Test
    fun discoveryFetcher_stopsAtClosingHeadTagAndCapsHtmlHeadAt1Mb() = runTest {
        val client = LoomfeedHttpClientFactory.createBaseClient("test")
        val dispatchers = TestDispatcherProvider(StandardTestDispatcher(testScheduler))
        val fetcher = OkHttpDiscoveryFetcher(
            httpClient = client,
            dispatcherProvider = dispatchers,
            maxFeedBytes = 2048L,
            maxHtmlHeadBytes = 1024L,
        )

        // Huge HTML page whose </head> finishes early inside a > 10KB body
        val head = "<!doctype html><html><head><link rel=\"alternate\" type=\"application/rss+xml\" href=\"/rss.xml\"/></HEAD>"
        val giantBody = "<body>" + "A".repeat(16_384) + "</body></html>"
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/html; charset=utf-8")
                .setChunkedBody(head + giantBody, 64),
        )

        val headResult = fetcher.fetchResource(server.url("/").toString())
        assertTrue("Expected Content, got $headResult", headResult is DiscoveryFetchResult.Content)
        val content = headResult as DiscoveryFetchResult.Content
        assertTrue("Expected early stop at </head>", content.stoppedAtHeadEnd)
        val decoded = content.bytes.toString(Charsets.UTF_8)
        assertTrue(decoded.endsWith("</HEAD>"))
        assertFalse("Must not read trailing body after </head>", decoded.contains("AAAA"))

        // HTML without </head> exceeding maxHtmlHeadBytes stops at the 1 KB test cap
        val unclosedHead = "<html><head><title>Unclosed</title>" + "B".repeat(4096)
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/html; charset=utf-8")
                .setChunkedBody(unclosedHead, 128),
        )

        val cappedResult = fetcher.fetchResource(server.url("/no-head-close").toString())
        assertTrue("Expected Content capped at maxHtmlHeadBytes, got $cappedResult", cappedResult is DiscoveryFetchResult.Content)
        val capped = cappedResult as DiscoveryFetchResult.Content
        assertFalse(capped.stoppedAtHeadEnd)
        assertEquals(1024, capped.bytes.size)
    }

    @Test
    fun discoveryFetcher_probesFaviconAndRespectsCustomPerCallTimeout() = runTest {
        val client = LoomfeedHttpClientFactory.createBaseClient("test")
        val dispatchers = TestDispatcherProvider(StandardTestDispatcher(testScheduler))
        val fetcher = OkHttpDiscoveryFetcher(
            httpClient = client,
            dispatcherProvider = dispatchers,
        )

        // Use a custom path-based Dispatcher because MockWebServer's default QueueDispatcher
        // intercepts "GET /favicon.ico HTTP/1.1" with a synthetic 404 without dequeuing.
        var faviconAttempt = 0
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse =
                when (request.path) {
                    "/favicon.ico" -> {
                        faviconAttempt++
                        when {
                            faviconAttempt == 1 && request.method == "HEAD" -> MockResponse()
                                .setResponseCode(200)
                                .setHeader("Content-Type", "image/x-icon")
                                .setHeader("Content-Length", "128")
                            faviconAttempt == 2 && request.method == "HEAD" -> MockResponse()
                                .setResponseCode(405)
                            faviconAttempt == 3 && request.method == "GET" -> MockResponse()
                                .setResponseCode(200)
                                .setHeader("Content-Type", "text/html")
                                .setBody("<html>404</html>")
                            else -> MockResponse().setResponseCode(404)
                        }
                    }
                    "/slow.xml" -> MockResponse()
                        .setHeadersDelay(400L, TimeUnit.MILLISECONDS)
                        .setBody("<rss version=\"2.0\"><channel><title>Slow</title></channel></rss>")
                    else -> MockResponse().setResponseCode(404)
                }
        }

        assertTrue(fetcher.probeFaviconExists(server.url("/favicon.ico").toString()))
        assertEquals("HEAD", server.takeRequest().method)

        // 405 on HEAD falls back to GET; text/html soft-404 must be rejected
        assertFalse(fetcher.probeFaviconExists(server.url("/favicon.ico").toString()))
        assertEquals("HEAD", server.takeRequest().method)
        assertEquals("GET", server.takeRequest().method)

        // Short per-call timeout aborts slow preflight
        val timedOut = fetcher.fetchResource(
            url = server.url("/slow.xml").toString(),
            callTimeoutMillis = 100L,
        )
        assertTrue("Expected NetworkError on timeout, got $timedOut", timedOut is DiscoveryFetchResult.NetworkError)
    }
}
