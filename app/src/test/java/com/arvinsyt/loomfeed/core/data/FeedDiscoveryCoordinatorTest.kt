package com.arvinsyt.loomfeed.core.data

import com.arvinsyt.loomfeed.core.feed.FeedParser
import com.arvinsyt.loomfeed.core.model.DefaultDispatcherProvider
import com.arvinsyt.loomfeed.core.model.DispatcherProvider
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedErrorCode
import com.arvinsyt.loomfeed.core.model.FeedDiscoveryResult
import com.arvinsyt.loomfeed.core.model.NetworkStatus
import com.arvinsyt.loomfeed.core.network.LoomfeedHttpClientFactory
import com.arvinsyt.loomfeed.core.network.OkHttpDiscoveryFetcher
import com.arvinsyt.loomfeed.core.network.OkHttpFeedFetcher
import com.arvinsyt.loomfeed.testing.FakeClock
import com.arvinsyt.loomfeed.testing.FakeNetworkMonitor
import com.arvinsyt.loomfeed.testing.InMemoryFeedLocalDataSource
import com.arvinsyt.loomfeed.testing.KxmlPullParserFactory
import com.arvinsyt.loomfeed.testing.TestDispatcherProvider
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

class FeedDiscoveryCoordinatorTest {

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
    fun discoverFeeds_bareDomainFallsBackFromHttpsToHttpAndDirectProbesJsonFeed() = runTest {
        val local = InMemoryFeedLocalDataSource()
        val discovery = createDiscoveryCoordinator(
            local = local,
            dispatcherProvider = DefaultDispatcherProvider(),
        )

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/feed.json" -> MockResponse()
                    .setHeader("Content-Type", "application/feed+json; charset=utf-8")
                    .setBody(
                        """
                        {
                          "version": "https://jsonfeed.org/version/1.1",
                          "title": "直连 JSON 源",
                          "home_page_url": "${server.url("/")}",
                          "favicon": "${server.url("/feed-icon.png")}",
                          "items": [
                            { "id": "j1", "title": "首篇文章", "content_text": "正文" }
                          ]
                        }
                        """.trimIndent(),
                    )
                "/" -> MockResponse()
                    .setHeader("Content-Type", "text/html")
                    .setBody("<html><head><link rel=\"icon\" sizes=\"128x128\" href=\"/web-128.png\"/></head></html>")
                else -> MockResponse().setResponseCode(404)
            }
        }

        // Bare host:port without scheme: https:// fails TLS against HTTP MockWebServer -> falls back to http://
        val bareInput = "${server.hostName}:${server.port}/feed.json"
        val result = discovery.discoverFeeds(bareInput)
        assertTrue("Expected Discovered, got $result", result is FeedDiscoveryResult.Discovered)

        val candidates = (result as FeedDiscoveryResult.Discovered).candidates
        assertEquals(1, candidates.size)
        val candidate = candidates.single()
        assertEquals(server.url("/feed.json").toString(), candidate.canonicalUrl)
        assertEquals("直连 JSON 源", candidate.title)
        assertEquals(server.url("/web-128.png").toString(), candidate.faviconUrl)
        assertTrue(candidate.isPreselected)
        assertFalse(candidate.isAlreadySubscribed)
    }

    @Test
    fun discoverFeeds_preflightsTop5NonCommentCandidatesConverges301MarksSubscribedAndSinksComments() = runTest {
        val local = InMemoryFeedLocalDataSource()
        val now = Instant.parse("2026-12-29T04:00:00Z").toEpochMilli()
        val alreadySubscribedUrl = server.url("/canonical-1.xml").toString()
        local.insertFeed(
            Feed(
                canonicalUrl = alreadySubscribedUrl,
                remoteTitle = "已订阅主源",
                createdAtEpochMillis = now,
            ),
        )

        val hitPaths = ConcurrentHashMap.newKeySet<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                hitPaths += path
                return when (path) {
                    "/" -> MockResponse()
                        .setHeader("Content-Type", "text/html; charset=utf-8")
                        .setBody(
                            """
                            <!doctype html>
                            <html>
                              <head>
                                <title>多源媒体站</title>
                                <link rel="icon" type="image/svg+xml" href="/vector.svg" />
                                <link rel="icon" sizes="16x16" href="/tiny.png" />
                                <link rel="apple-touch-icon" sizes="180x180" href="/apple-180.png" />
                                <link rel="alternate" type="application/rss+xml" title="评论订阅" href="/comments/feed/" />
                                <link rel="alternate" type="application/rss+xml" title="主源 1（旧址）" href="/old-1.xml" />
                                <link rel="alternate" type="application/atom+xml" title="主源 2" href="/feed-2.xml" />
                                <link rel="alternate" type="application/feed+json" title="主源 3" href="/feed-3.json" />
                                <link rel="alternate" type="application/rss+xml" title="主源 4" href="/feed-4.xml" />
                                <link rel="alternate" type="application/rss+xml" title="主源 5（失效）" href="/feed-5-broken.xml" />
                                <link rel="alternate" type="application/rss+xml" title="主源 6（超出前5不预检）" href="/feed-6.xml" />
                              </head>
                              <body>Hello</body>
                            </html>
                            """.trimIndent(),
                        )
                    "/old-1.xml" -> MockResponse()
                        .setResponseCode(301)
                        .addHeader("Location", "/canonical-1.xml")
                    "/canonical-1.xml" -> rssResponse("主源 1 正式标题", "a1")
                    "/feed-2.xml" -> atomResponse("主源 2 Atom", "a2")
                    "/feed-3.json" -> jsonFeedResponse("主源 3 JSON", "a3")
                    "/feed-4.xml" -> rssResponse("主源 4 精选", "a4")
                    "/feed-5-broken.xml" -> MockResponse().setResponseCode(404)
                    "/feed-6.xml" -> rssResponse("主源 6", "a6")
                    "/comments/feed/" -> rssResponse("全站评论", "c1")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val discovery = createDiscoveryCoordinator(
            local = local,
            dispatcherProvider = DefaultDispatcherProvider(),
        )

        val result = discovery.discoverFeeds(server.url("/").toString())
        assertTrue("Expected Discovered, got $result", result is FeedDiscoveryResult.Discovered)
        val candidates = (result as FeedDiscoveryResult.Discovered).candidates

        // Top 5 non-comment links were preflighted (/feed-5-broken dropped on 404);
        // 6th non-comment and comment feed were NOT preflight-fetched!
        assertFalse("6th non-comment candidate must not be preflighted", hitPaths.contains("/feed-6.xml"))
        assertFalse("Comment feed must not be preflighted", hitPaths.contains("/comments/feed/"))

        // Order: 4 valid preflighted non-comment + 1 unpreflighted 6th non-comment + 1 comment feed at bottom
        assertEquals(6, candidates.size)
        assertEquals(alreadySubscribedUrl, candidates[0].canonicalUrl)
        assertTrue(candidates[0].isAlreadySubscribed)
        assertFalse(candidates[0].isPreselected)

        // First unsubscribed non-comment feed is preselected
        assertEquals(server.url("/feed-2.xml").toString(), candidates[1].canonicalUrl)
        assertTrue(candidates[1].isPreselected)
        assertEquals(server.url("/apple-180.png").toString(), candidates[1].faviconUrl)

        assertFalse(candidates[2].isPreselected)
        assertFalse(candidates[3].isPreselected)
        assertEquals(server.url("/feed-6.xml").toString(), candidates[4].canonicalUrl)
        assertFalse(candidates[4].isPreselected)

        // Comment feed sunk to the very bottom and never preselected
        val last = candidates.last()
        assertEquals(server.url("/comments/feed/").toString(), last.canonicalUrl)
        assertTrue(last.isCommentFeed)
        assertFalse(last.isPreselected)

        // Multi-subscribe: select candidates[1] (preflighted Atom) and candidates[2] (preflighted JSON) and candidates[4] (unpreflighted RSS 6)
        val batchResult = discovery.subscribeDiscoveredFeeds(listOf(candidates[1], candidates[2], candidates[4]))
        assertEquals(3, batchResult.subscribed.size)
        assertEquals(0, batchResult.failures.size)
        assertEquals(3, batchResult.totalInsertedArticleCount)
        assertEquals(4, local.getAllFeeds().size)
        assertEquals(server.url("/apple-180.png").toString(), batchResult.subscribed[0].feed.faviconUrl)
    }

    @Test
    fun discoverFeeds_fallsBackToCommonPathsWhenHeadLinksFailAndAppliesFaviconPriority() = runTest {
        val local = InMemoryFeedLocalDataSource()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/" -> MockResponse()
                    .setHeader("Content-Type", "text/html")
                    .setBody(
                        """
                        <html><head>
                          <title>失效链接回退常见路径</title>
                          <link rel="alternate" type="application/rss+xml" href="/stale-404.xml" />
                        </head><body>Hi</body></html>
                        """.trimIndent(),
                    )
                "/feed.xml" -> MockResponse()
                    .setHeader("Content-Type", "application/rss+xml")
                    .setBody(
                        """
                        <rss version="2.0"><channel>
                          <title>带 Feed 图标的常见路径源</title>
                          <image><url>${server.url("/feed-brand.png")}</url></image>
                          <item><guid>feed-icon-1</guid><title>文章 A</title></item>
                        </channel></rss>
                        """.trimIndent(),
                    )
                "/rss.xml" -> MockResponse()
                    .setHeader("Content-Type", "application/rss+xml")
                    .setBody(
                        """
                        <rss version="2.0"><channel>
                          <title>无 Feed 图标源</title>
                          <item><guid>common-1</guid><title>兜底发现文章</title></item>
                        </channel></rss>
                        """.trimIndent(),
                    )
                "/favicon.ico" -> MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "image/x-icon")
                    .setHeader("Content-Length", "64")
                else -> MockResponse().setResponseCode(404)
            }
        }

        val discovery = createDiscoveryCoordinator(
            local = local,
            dispatcherProvider = DefaultDispatcherProvider(),
        )

        val result = discovery.discoverFeeds(server.url("/").toString())
        assertTrue("Expected Discovered via common path fallback, got $result", result is FeedDiscoveryResult.Discovered)
        val candidates = (result as FeedDiscoveryResult.Discovered).candidates
        assertEquals(2, candidates.size)

        // Feed icon beats /favicon.ico when webpage lacks a 48-192px bitmap icon
        val withFeedIcon = candidates.first { it.canonicalUrl == server.url("/feed.xml").toString() }
        assertEquals(server.url("/feed-brand.png").toString(), withFeedIcon.faviconUrl)
        assertTrue(withFeedIcon.isPreselected)

        // When Feed also lacks a bitmap icon, falls back to probed /favicon.ico
        val withOriginIco = candidates.first { it.canonicalUrl == server.url("/rss.xml").toString() }
        assertEquals(server.url("/favicon.ico").toString(), withOriginIco.faviconUrl)
        assertFalse(withOriginIco.isPreselected)
    }

    @Test
    fun discoverFeeds_returnsOfflineOrNoFeedsFoundAppropriately() = runTest {
        val local = InMemoryFeedLocalDataSource()
        val networkMonitor = FakeNetworkMonitor(NetworkStatus.OFFLINE)
        val dispatchers = TestDispatcherProvider(StandardTestDispatcher(testScheduler))
        val discovery = createDiscoveryCoordinator(
            local = local,
            networkMonitor = networkMonitor,
            dispatcherProvider = dispatchers,
        )

        val offlineResult = discovery.discoverFeeds("example.com")
        assertEquals(FeedDiscoveryResult.Failure(FeedErrorCode.OFFLINE), offlineResult)

        networkMonitor.setStatus(NetworkStatus.UNMETERED)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/" -> MockResponse()
                    .setHeader("Content-Type", "text/html")
                    .setBody("<html><head><title>空站</title></head><body>Nothing</body></html>")
                else -> MockResponse().setResponseCode(404)
            }
        }
        val noFeedResult = discovery.discoverFeeds(server.url("/").toString())
        assertEquals(FeedDiscoveryResult.Failure(FeedErrorCode.NO_FEEDS_FOUND), noFeedResult)
    }

    private fun createDiscoveryCoordinator(
        local: InMemoryFeedLocalDataSource,
        networkMonitor: FakeNetworkMonitor = FakeNetworkMonitor(NetworkStatus.UNMETERED),
        dispatcherProvider: DispatcherProvider,
    ): FeedDiscoveryCoordinator {
        val client = LoomfeedHttpClientFactory.createBaseClient("test")
        val parser = FeedParser(KxmlPullParserFactory())
        val limiter = RequestConcurrencyLimiter()
        val syncCoordinator = SyncCoordinator(
            localDataSource = local,
            feedFetcher = OkHttpFeedFetcher(client, dispatcherProvider),
            feedParser = parser,
            networkMonitor = networkMonitor,
            clock = FakeClock(Instant.parse("2026-12-29T04:00:00Z")),
            dispatcherProvider = dispatcherProvider,
            concurrencyLimiter = limiter,
        )
        return FeedDiscoveryCoordinator(
            localDataSource = local,
            discoveryFetcher = OkHttpDiscoveryFetcher(client, dispatcherProvider),
            feedParser = parser,
            syncCoordinator = syncCoordinator,
            networkMonitor = networkMonitor,
            dispatcherProvider = dispatcherProvider,
            concurrencyLimiter = limiter,
        )
    }

    private fun rssResponse(title: String, guid: String): MockResponse = MockResponse()
        .setHeader("Content-Type", "application/rss+xml; charset=utf-8")
        .setBody(
            """
            <rss version="2.0"><channel>
              <title>$title</title>
              <item><guid>$guid</guid><title>$title 文章</title></item>
            </channel></rss>
            """.trimIndent(),
        )

    private fun atomResponse(title: String, id: String): MockResponse = MockResponse()
        .setHeader("Content-Type", "application/atom+xml; charset=utf-8")
        .setBody(
            """
            <feed xmlns="http://www.w3.org/2005/Atom">
              <title>$title</title>
              <entry><id>$id</id><title>$title 条目</title><summary>摘要</summary></entry>
            </feed>
            """.trimIndent(),
        )

    private fun jsonFeedResponse(title: String, id: String): MockResponse = MockResponse()
        .setHeader("Content-Type", "application/feed+json; charset=utf-8")
        .setBody(
            """
            {
              "version": "https://jsonfeed.org/version/1.1",
              "title": "$title",
              "items": [{ "id": "$id", "title": "$title 资讯", "content_text": "内容" }]
            }
            """.trimIndent(),
        )
}
