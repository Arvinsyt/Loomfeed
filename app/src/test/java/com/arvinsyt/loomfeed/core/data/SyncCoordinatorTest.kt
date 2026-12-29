package com.arvinsyt.loomfeed.core.data

import com.arvinsyt.loomfeed.core.feed.FeedParser
import com.arvinsyt.loomfeed.core.model.DefaultDispatcherProvider
import com.arvinsyt.loomfeed.core.model.DispatcherProvider
import com.arvinsyt.loomfeed.core.model.FeedErrorCode
import com.arvinsyt.loomfeed.core.model.FeedStatus
import com.arvinsyt.loomfeed.core.model.NetworkStatus
import com.arvinsyt.loomfeed.core.model.SubscribeResult
import com.arvinsyt.loomfeed.core.model.SyncBatchResult
import com.arvinsyt.loomfeed.core.model.SyncSingleResult
import com.arvinsyt.loomfeed.core.network.LoomfeedHttpClientFactory
import com.arvinsyt.loomfeed.core.network.OkHttpFeedFetcher
import com.arvinsyt.loomfeed.testing.FakeClock
import com.arvinsyt.loomfeed.testing.FakeNetworkMonitor
import com.arvinsyt.loomfeed.testing.InMemoryFeedLocalDataSource
import com.arvinsyt.loomfeed.testing.KxmlPullParserFactory
import com.arvinsyt.loomfeed.testing.TestDispatcherProvider
import kotlinx.coroutines.async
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
import java.net.InetAddress
import java.time.Instant
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class SyncCoordinatorTest {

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
    fun subscribeFeed_followsPermanentRedirectNormalizesUrlSanitizesHtmlAndClampsFutureEffectiveDate() = runTest {
        val now = Instant.parse("2026-12-29T04:00:00Z")
        val clock = FakeClock(now)
        val local = InMemoryFeedLocalDataSource()
        val coordinator = createCoordinator(
            local = local,
            clock = clock,
            networkMonitor = FakeNetworkMonitor(NetworkStatus.UNMETERED),
            dispatcherProvider = TestDispatcherProvider(StandardTestDispatcher(testScheduler)),
        )

        val finalUrl = server.url("/canonical/feed.xml").toString()
        server.enqueue(
            MockResponse()
                .setResponseCode(301)
                .addHeader("Location", "/canonical/feed.xml#frag"),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("ETag", "\"etag-v1\"")
                .setBody(
                    """
                    <rss version="2.0">
                      <channel>
                        <title>织物源</title>
                        <item>
                          <guid>future-1</guid>
                          <title>未来时间文章</title>
                          <link>https://example.com/future-1</link>
                          <pubDate>Wed, 30 Dec 2026 12:00:00 GMT</pubDate>
                          <description>&lt;script&gt;bad()&lt;/script&gt;&lt;p&gt;干净正文&lt;/p&gt;</description>
                        </item>
                        <item>
                          <guid>nodate-2</guid>
                          <title>缺省时间文章</title>
                          <link>https://example.com/nodate-2</link>
                          <description>纯摘要</description>
                        </item>
                      </channel>
                    </rss>
                    """.trimIndent(),
                ),
        )

        val result = coordinator.subscribeFeed(server.url("/old/feed.xml#ignore").toString())
        assertTrue("Expected Subscribed, got $result", result is SubscribeResult.Subscribed)
        val subscribed = result as SubscribeResult.Subscribed
        assertEquals(finalUrl, subscribed.feed.canonicalUrl)
        assertEquals("\"etag-v1\"", subscribed.feed.etag)
        assertEquals(2, subscribed.insertedArticleCount)

        val articles = local.snapshotArticles()
        assertEquals(2, articles.size)
        val futureArticle = articles.first { it.remoteId == "future-1" }
        assertEquals(now.toEpochMilli(), futureArticle.effectiveDateEpochMillis)
        assertFalse(futureArticle.bodyHtml.contains("<script", ignoreCase = true))

        val noDateArticle = articles.first { it.remoteId == "nodate-2" }
        assertEquals(now.toEpochMilli(), noDateArticle.effectiveDateEpochMillis)
    }

    @Test
    fun syncFeed_deduplicatesWithinBatchAndAcrossSyncsWhilePreservingReadAndStarredState() = runTest {
        val t0 = Instant.parse("2026-12-29T04:00:00Z")
        val clock = FakeClock(t0)
        val local = InMemoryFeedLocalDataSource()
        val coordinator = createCoordinator(
            local = local,
            clock = clock,
            networkMonitor = FakeNetworkMonitor(NetworkStatus.UNMETERED),
            dispatcherProvider = TestDispatcherProvider(StandardTestDispatcher(testScheduler)),
        )

        // Initial subscribe with duplicate guid inside the same batch
        server.enqueue(
            MockResponse().setBody(
                """
                <rss version="2.0"><channel><title>测试源</title>
                  <item>
                    <guid>id-1</guid>
                    <title>第一篇原文</title>
                    <link>https://example.com/p/1</link>
                    <description>&lt;p&gt;初版正文&lt;/p&gt;</description>
                  </item>
                  <item>
                    <guid>id-1</guid>
                    <title>批次内重复项应被忽略</title>
                    <link>https://example.com/p/1</link>
                    <description>&lt;p&gt;重复正文&lt;/p&gt;</description>
                  </item>
                  <item>
                    <title>无 ID 无链接指纹文章</title>
                    <description>&lt;p&gt;指纹相同正文&lt;/p&gt;</description>
                  </item>
                </channel></rss>
                """.trimIndent(),
            ),
        )

        val subscribed = coordinator.subscribeFeed(server.url("/feed.xml").toString()) as SubscribeResult.Subscribed
        assertEquals(2, local.snapshotArticles().size)

        val firstArticle = local.snapshotArticles().first { it.remoteId == "id-1" }
        local.setUserArticleState(
            articleId = firstArticle.id,
            isRead = true,
            readAtEpochMillis = t0.toEpochMilli() + 1_000L,
            isStarred = true,
            starredAtEpochMillis = t0.toEpochMilli() + 2_000L,
            progressBlockIndex = 3,
            progressBlockOffset = 0.4f,
        )

        // Second sync:
        // 1) remoteId changed from id-1 -> id-1-renamed, matched via canonicalLink -> must update remoteId & body while preserving isRead/isStarred
        // 2) fingerprint-only article reappears -> must dedup, no duplicate row
        // 3) brand new article -> inserted
        clock.advanceByMillis(60_000L)
        server.enqueue(
            MockResponse().setBody(
                """
                <rss version="2.0"><channel><title>测试源</title>
                  <item>
                    <guid>id-1-renamed</guid>
                    <title>第一篇修订标题</title>
                    <link>https://example.com/p/1</link>
                    <description>&lt;p&gt;修订后正文&lt;/p&gt;</description>
                  </item>
                  <item>
                    <title>无 ID 无链接指纹文章</title>
                    <description>&lt;p&gt;指纹相同正文&lt;/p&gt;</description>
                  </item>
                  <item>
                    <guid>id-new</guid>
                    <title>全新文章</title>
                    <link>https://example.com/p/new</link>
                    <description>&lt;p&gt;新内容&lt;/p&gt;</description>
                  </item>
                </channel></rss>
                """.trimIndent(),
            ),
        )

        val syncResult = coordinator.syncFeed(subscribed.feed.id)
        assertTrue("Expected Updated, got $syncResult", syncResult is SyncSingleResult.Updated)
        val updated = syncResult as SyncSingleResult.Updated
        assertEquals(1, updated.insertedCount)
        assertEquals(2, updated.updatedCount)

        val articlesAfter = local.snapshotArticles()
        assertEquals(3, articlesAfter.size)

        val mergedFirst = articlesAfter.first { it.id == firstArticle.id }
        assertEquals("id-1-renamed", mergedFirst.remoteId)
        assertEquals("第一篇修订标题", mergedFirst.title)
        assertEquals("<p>修订后正文</p>", mergedFirst.bodyHtml)
        assertTrue(mergedFirst.isRead)
        assertTrue(mergedFirst.isStarred)
        assertEquals(0, mergedFirst.readingProgressBlockIndex)
        assertEquals(0f, mergedFirst.readingProgressBlockOffset)
    }

    @Test
    fun syncAllFeeds_whenOfflineReturnsOfflineImmediatelyAndNeverMarksFeedFailing() = runTest {
        val clock = FakeClock(Instant.parse("2026-12-29T04:00:00Z"))
        val local = InMemoryFeedLocalDataSource()
        val networkMonitor = FakeNetworkMonitor(NetworkStatus.UNMETERED)
        val coordinator = createCoordinator(
            local = local,
            clock = clock,
            networkMonitor = networkMonitor,
            dispatcherProvider = TestDispatcherProvider(StandardTestDispatcher(testScheduler)),
        )

        server.enqueue(
            MockResponse().setBody("<rss version=\"2.0\"><channel><title>正常源</title></channel></rss>"),
        )
        val subscribed = coordinator.subscribeFeed(server.url("/healthy.xml").toString()) as SubscribeResult.Subscribed

        networkMonitor.setStatus(NetworkStatus.OFFLINE)
        val batchResult = coordinator.syncAllFeeds()
        assertEquals(SyncBatchResult.Offline, batchResult)

        val singleResult = coordinator.syncFeed(subscribed.feed.id)
        assertEquals(SyncSingleResult.Offline(subscribed.feed.id), singleResult)

        val feedAfter = local.getFeedById(subscribed.feed.id)!!
        assertEquals(FeedStatus.HEALTHY, feedAfter.status)
        assertEquals(0, feedAfter.consecutiveFailures)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun syncFeed_deduplicatesConcurrentInFlightRequestsForSameFeed() = runTest {
        val requestCounter = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val count = requestCounter.incrementAndGet()
                return MockResponse()
                    .setBodyDelay(if (count == 1) 0L else 150L, TimeUnit.MILLISECONDS)
                    .setBody(
                        """
                        <rss version="2.0"><channel><title>并发源</title>
                          <item><guid>item-$count</guid><title>文章 $count</title></item>
                        </channel></rss>
                        """.trimIndent(),
                    )
            }
        }

        val local = InMemoryFeedLocalDataSource()
        val coordinator = createCoordinator(
            local = local,
            clock = FakeClock(Instant.parse("2026-12-29T04:00:00Z")),
            networkMonitor = FakeNetworkMonitor(NetworkStatus.UNMETERED),
            dispatcherProvider = DefaultDispatcherProvider(),
        )

        val subscribed = coordinator.subscribeFeed(server.url("/concurrent.xml").toString()) as SubscribeResult.Subscribed

        val firstCall = async { coordinator.syncFeed(subscribed.feed.id) }
        val secondCall = async { coordinator.syncFeed(subscribed.feed.id) }
        val r1 = firstCall.await()
        val r2 = secondCall.await()

        assertEquals(r1, r2)
        assertEquals(2, requestCounter.get()) // 1 for subscribe + 1 shared for both concurrent syncs
        assertTrue(coordinator.inFlightFeedIds.value.isEmpty())
    }

    @Test
    fun syncFeed_marksFeedFailingOnHttpError() = runTest {
        val local = InMemoryFeedLocalDataSource()
        val coordinator = createCoordinator(
            local = local,
            clock = FakeClock(Instant.parse("2026-12-29T04:00:00Z")),
            networkMonitor = FakeNetworkMonitor(NetworkStatus.UNMETERED),
            dispatcherProvider = TestDispatcherProvider(StandardTestDispatcher(testScheduler)),
        )

        server.enqueue(
            MockResponse().setBody("<rss version=\"2.0\"><channel><title>异常测试源</title></channel></rss>"),
        )
        val subscribed = coordinator.subscribeFeed(server.url("/flaky.xml").toString()) as SubscribeResult.Subscribed

        server.enqueue(MockResponse().setResponseCode(500))
        val failed = coordinator.syncFeed(subscribed.feed.id)
        assertTrue(failed is SyncSingleResult.Failed)
        assertEquals(FeedErrorCode.HTTP_ERROR, (failed as SyncSingleResult.Failed).code)

        val feedAfter = local.getFeedById(subscribed.feed.id)!!
        assertEquals(FeedStatus.FAILING, feedAfter.status)
        assertEquals(1, feedAfter.consecutiveFailures)
        assertEquals(FeedErrorCode.HTTP_ERROR, feedAfter.lastErrorCode)
    }

    @Test
    fun syncFeed_handles304NotModifiedAndPinsCanonicalUrlBeforeTemporaryRedirect() = runTest {
        val local = InMemoryFeedLocalDataSource()
        val coordinator = createCoordinator(
            local = local,
            clock = FakeClock(Instant.parse("2026-12-29T04:00:00Z")),
            networkMonitor = FakeNetworkMonitor(NetworkStatus.UNMETERED),
            dispatcherProvider = TestDispatcherProvider(StandardTestDispatcher(testScheduler)),
        )

        val canonicalBeforeTemp = server.url("/pinned/feed.xml").toString()
        // 302 temporary -> 301 permanent must NOT overwrite canonicalUrl
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/temp-hop"))
        server.enqueue(MockResponse().setResponseCode(301).addHeader("Location", "/after-temp/feed.xml"))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("ETag", "\"etag-304\"")
                .setBody("<rss version=\"2.0\"><channel><title>条件请求源</title></channel></rss>"),
        )

        val subscribed = coordinator.subscribeFeed(canonicalBeforeTemp) as SubscribeResult.Subscribed
        assertEquals(canonicalBeforeTemp, subscribed.feed.canonicalUrl)

        server.enqueue(MockResponse().setResponseCode(304))
        val notModified = coordinator.syncFeed(subscribed.feed.id)
        assertEquals(SyncSingleResult.NotModified(subscribed.feed.id), notModified)

        // Verify Conditional GET sent If-None-Match
        repeat(3) { server.takeRequest() } // consume subscribe requests
        val conditionalReq = server.takeRequest()
        assertEquals("\"etag-304\"", conditionalReq.getHeader("If-None-Match"))
    }

    @Test
    fun syncFeed_isolatesSharedInFlightSyncWhenFirstCallerCancels() = runTest {
        val requestCounter = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val count = requestCounter.incrementAndGet()
                return MockResponse()
                    .setBodyDelay(if (count == 1) 0L else 180L, TimeUnit.MILLISECONDS)
                    .setBody(
                        """
                        <rss version="2.0"><channel><title>取消隔离源</title>
                          <item><guid>iso-$count</guid><title>文章 $count</title></item>
                        </channel></rss>
                        """.trimIndent(),
                    )
            }
        }

        val local = InMemoryFeedLocalDataSource()
        val coordinator = createCoordinator(
            local = local,
            clock = FakeClock(Instant.parse("2026-12-29T04:00:00Z")),
            networkMonitor = FakeNetworkMonitor(NetworkStatus.UNMETERED),
            dispatcherProvider = DefaultDispatcherProvider(),
        )

        val subscribed = coordinator.subscribeFeed(server.url("/isolate.xml").toString()) as SubscribeResult.Subscribed

        val callerA = async { coordinator.syncFeed(subscribed.feed.id) }
        val callerB = async { coordinator.syncFeed(subscribed.feed.id) }
        kotlinx.coroutines.yield()
        callerA.cancel()

        val resultB = callerB.await()
        assertTrue("Caller B should still succeed when Caller A cancels, got $resultB", resultB is SyncSingleResult.Updated)
        assertEquals(2, requestCounter.get())
    }

    @Test
    fun syncFeed_preservesCacheHeadersOnParseFailureAndMigratesCanonicalUrlOn308() = runTest {
        val local = InMemoryFeedLocalDataSource()
        val coordinator = createCoordinator(
            local = local,
            clock = FakeClock(Instant.parse("2026-12-29T04:00:00Z")),
            networkMonitor = FakeNetworkMonitor(NetworkStatus.UNMETERED),
            dispatcherProvider = TestDispatcherProvider(StandardTestDispatcher(testScheduler)),
        )

        val initialUrl = server.url("/v1/feed.xml").toString()
        val migratedUrl = server.url("/v2/feed.xml").toString()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("ETag", "\"etag-good\"")
                .addHeader("Last-Modified", "Mon, 28 Dec 2026 08:00:00 GMT")
                .setBody("<rss version=\"2.0\"><channel><title>缓存头源</title></channel></rss>"),
        )
        val subscribed = coordinator.subscribeFeed(initialUrl) as SubscribeResult.Subscribed
        assertEquals("\"etag-good\"", subscribed.feed.etag)
        assertEquals("Mon, 28 Dec 2026 08:00:00 GMT", subscribed.feed.lastModified)

        // 200 OK with new headers + non-feed HTML body -> parse fails; old ETag/Last-Modified/URL MUST be preserved
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("ETag", "\"etag-broken\"")
                .addHeader("Last-Modified", "Tue, 29 Dec 2026 08:00:00 GMT")
                .setBody("<html><body>Temporary error page</body></html>"),
        )
        val parseFailed = coordinator.syncFeed(subscribed.feed.id)
        assertTrue(parseFailed is SyncSingleResult.Failed)
        assertEquals(FeedErrorCode.PARSE_ERROR, (parseFailed as SyncSingleResult.Failed).code)

        val feedAfterParseFail = local.getFeedById(subscribed.feed.id)!!
        assertEquals("\"etag-good\"", feedAfterParseFail.etag)
        assertEquals("Mon, 28 Dec 2026 08:00:00 GMT", feedAfterParseFail.lastModified)
        assertEquals(initialUrl, feedAfterParseFail.canonicalUrl)

        // Next sync returns 308 -> 200 valid feed -> migrates canonicalUrl & persists new cache headers
        server.enqueue(MockResponse().setResponseCode(308).addHeader("Location", "/v2/feed.xml"))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("ETag", "\"etag-v2\"")
                .addHeader("Last-Modified", "Tue, 29 Dec 2026 09:00:00 GMT")
                .setBody("<rss version=\"2.0\"><channel><title>缓存头源 v2</title></channel></rss>"),
        )
        val migrated = coordinator.syncFeed(subscribed.feed.id)
        assertTrue("Expected Updated after 308 migration, got $migrated", migrated is SyncSingleResult.Updated)

        val feedAfterMigration = local.getFeedById(subscribed.feed.id)!!
        assertEquals(migratedUrl, feedAfterMigration.canonicalUrl)
        assertEquals("\"etag-v2\"", feedAfterMigration.etag)
        assertEquals("Tue, 29 Dec 2026 09:00:00 GMT", feedAfterMigration.lastModified)
        assertEquals(FeedStatus.HEALTHY, feedAfterMigration.status)

        // Verify both If-None-Match and If-Modified-Since were sent on the 2nd request
        server.takeRequest() // initial subscribe
        val secondReq = server.takeRequest()
        assertEquals("\"etag-good\"", secondReq.getHeader("If-None-Match"))
        assertEquals("Mon, 28 Dec 2026 08:00:00 GMT", secondReq.getHeader("If-Modified-Since"))
    }

    @Test
    fun syncAllFeeds_enforcesGlobalMax6AndPerHostMax2ConcurrencyGuardrails() = runTest {
        val currentGlobal = AtomicInteger(0)
        val maxObservedGlobal = AtomicInteger(0)
        val currentPerHost = java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>()
        val maxPerHost = java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val host = request.getHeader("Host")?.substringBefore(':').orEmpty()
                val g = currentGlobal.incrementAndGet()
                maxObservedGlobal.accumulateAndGet(g, ::maxOf)
                val hCount = currentPerHost.computeIfAbsent(host) { AtomicInteger(0) }.incrementAndGet()
                maxPerHost.computeIfAbsent(host) { AtomicInteger(0) }.accumulateAndGet(hCount, ::maxOf)
                try {
                    Thread.sleep(90L)
                } finally {
                    currentPerHost.getValue(host).decrementAndGet()
                    currentGlobal.decrementAndGet()
                }
                return MockResponse().setBody(
                    "<rss version=\"2.0\"><channel><title>$host</title></channel></rss>",
                )
            }
        }

        val loopbackDns = object : okhttp3.Dns {
            override fun lookup(hostname: String): List<InetAddress> = listOf(InetAddress.getLoopbackAddress())
        }
        val client = LoomfeedHttpClientFactory.createBaseClient("test")
            .newBuilder()
            .dns(loopbackDns)
            .build()
        val local = InMemoryFeedLocalDataSource()
        val now = Instant.parse("2026-12-29T04:00:00Z").toEpochMilli()

        // 5 feeds on the same host + 9 feeds across distinct hosts = 14 feeds total
        repeat(5) { idx ->
            local.insertFeed(
                com.arvinsyt.loomfeed.core.model.Feed(
                    canonicalUrl = "http://same-host.test:${server.port}/feed-$idx.xml",
                    remoteTitle = "Same $idx",
                    createdAtEpochMillis = now,
                ),
            )
        }
        repeat(9) { idx ->
            local.insertFeed(
                com.arvinsyt.loomfeed.core.model.Feed(
                    canonicalUrl = "http://host-$idx.test:${server.port}/feed.xml",
                    remoteTitle = "Host $idx",
                    createdAtEpochMillis = now,
                ),
            )
        }

        val coordinator = SyncCoordinator(
            localDataSource = local,
            feedFetcher = OkHttpFeedFetcher(client, DefaultDispatcherProvider()),
            feedParser = FeedParser(KxmlPullParserFactory()),
            networkMonitor = FakeNetworkMonitor(NetworkStatus.UNMETERED),
            clock = FakeClock(Instant.parse("2026-12-29T04:00:00Z")),
            dispatcherProvider = DefaultDispatcherProvider(),
        )

        val batchResult = coordinator.syncAllFeeds()
        assertTrue(batchResult is SyncBatchResult.Completed)
        assertEquals(14, (batchResult as SyncBatchResult.Completed).syncedFeedCount)
        assertTrue(
            "Expected global concurrency between 4 and 6 without host starvation, observed ${maxObservedGlobal.get()}",
            maxObservedGlobal.get() in 4..6,
        )
        val sameHostPeak = maxPerHost["same-host.test"]?.get() ?: 0
        assertTrue(
            "Per-host concurrency exceeded 2: observed $sameHostPeak",
            sameHostPeak in 1..2,
        )
    }

    private fun createCoordinator(
        local: InMemoryFeedLocalDataSource,
        clock: FakeClock,
        networkMonitor: FakeNetworkMonitor,
        dispatcherProvider: DispatcherProvider,
    ): SyncCoordinator = SyncCoordinator(
        localDataSource = local,
        feedFetcher = OkHttpFeedFetcher(
            httpClient = LoomfeedHttpClientFactory.createBaseClient("test"),
            dispatcherProvider = dispatcherProvider,
        ),
        feedParser = FeedParser(KxmlPullParserFactory()),
        networkMonitor = networkMonitor,
        clock = clock,
        dispatcherProvider = dispatcherProvider,
    )
}
