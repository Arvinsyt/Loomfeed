package com.arvinsyt.loomfeed.core.data

import com.arvinsyt.loomfeed.core.model.BackgroundSyncInterval
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedStatus
import com.arvinsyt.loomfeed.core.model.NetworkStatus
import com.arvinsyt.loomfeed.core.model.ReadRetentionPolicy
import com.arvinsyt.loomfeed.core.model.SubscribeResult
import com.arvinsyt.loomfeed.core.model.SyncBatchResult
import com.arvinsyt.loomfeed.core.network.FeedFetchResult
import com.arvinsyt.loomfeed.core.network.FeedFetcher
import com.arvinsyt.loomfeed.testing.FakeClock
import com.arvinsyt.loomfeed.testing.FakeNetworkMonitor
import com.arvinsyt.loomfeed.testing.InMemoryFeedLocalDataSource
import com.arvinsyt.loomfeed.testing.RecordedScheduleAction
import com.arvinsyt.loomfeed.testing.RecordingBackgroundSyncScheduler
import com.arvinsyt.loomfeed.testing.TestAppContainer
import com.arvinsyt.loomfeed.testing.TestDispatcherProvider
import com.arvinsyt.loomfeed.testing.sampleArticle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class BackgroundSyncCoordinatorTest {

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
    fun scheduleLifecycle_neverSchedulesWithZeroFeedsUsesKeepOnSubscribeUpdateOnSettingsAndCancelsOnOffOrZeroFeeds() = runTest {
        val clock = FakeClock(Instant.parse("2026-12-30T08:00:00Z"))
        val scheduler = RecordingBackgroundSyncScheduler()
        val local = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            clock = clock,
            dispatcherProvider = TestDispatcherProvider(StandardTestDispatcher(testScheduler)),
            networkMonitor = FakeNetworkMonitor(NetworkStatus.UNMETERED),
            feedLocalDataSource = local,
            backgroundSyncScheduler = scheduler,
        )

        // 0 active feeds -> changing interval or wifiOnly must NEVER enqueue periodic work
        container.userPreferencesRepository.setBackgroundSyncInterval(BackgroundSyncInterval.HOURS_4)
        container.userPreferencesRepository.setSyncWifiOnly(true)
        assertEquals(
            listOf(RecordedScheduleAction.Cancel, RecordedScheduleAction.Cancel),
            scheduler.actions,
        )
        scheduler.clear()

        // Subscribe 1st feed -> registers periodic work idempotently with KEEP using latest preferences
        server.enqueue(MockResponse().setBody(rssXml("源一")))
        val sub1 = container.feedRepository.subscribeFeed(server.url("/feed1.xml").toString())
            as SubscribeResult.Subscribed
        assertEquals(
            listOf(RecordedScheduleAction.Keep(BackgroundSyncInterval.HOURS_4, wifiOnly = true)),
            scheduler.actions,
        )
        scheduler.clear()

        // Subscribe 2nd feed -> keeps idempotent KEEP
        server.enqueue(MockResponse().setBody(rssXml("源二")))
        val sub2 = container.feedRepository.subscribeFeed(server.url("/feed2.xml").toString())
            as SubscribeResult.Subscribed
        assertEquals(
            listOf(RecordedScheduleAction.Keep(BackgroundSyncInterval.HOURS_4, wifiOnly = true)),
            scheduler.actions,
        )
        scheduler.clear()

        // Settings updates interval & wifiOnly while feeds exist -> UPDATE
        container.userPreferencesRepository.setBackgroundSyncInterval(BackgroundSyncInterval.HOURS_12)
        container.userPreferencesRepository.setSyncWifiOnly(false)
        assertEquals(
            listOf(
                RecordedScheduleAction.Update(BackgroundSyncInterval.HOURS_12, wifiOnly = true),
                RecordedScheduleAction.Update(BackgroundSyncInterval.HOURS_12, wifiOnly = false),
            ),
            scheduler.actions,
        )
        scheduler.clear()

        // Setting interval to OFF cancels periodic work
        container.userPreferencesRepository.setBackgroundSyncInterval(BackgroundSyncInterval.OFF)
        assertEquals(listOf(RecordedScheduleAction.Cancel), scheduler.actions)
        scheduler.clear()

        // Re-enabling interval uses UPDATE
        container.userPreferencesRepository.setBackgroundSyncInterval(BackgroundSyncInterval.MINUTES_30)
        assertEquals(
            listOf(RecordedScheduleAction.Update(BackgroundSyncInterval.MINUTES_30, wifiOnly = false)),
            scheduler.actions,
        )
        scheduler.clear()

        // Unsubscribe 1 of 2 feeds -> still active, uses KEEP
        assertTrue(container.feedRepository.unsubscribeFeed(sub1.feed.id))
        assertEquals(
            listOf(RecordedScheduleAction.Keep(BackgroundSyncInterval.MINUTES_30, wifiOnly = false)),
            scheduler.actions,
        )
        scheduler.clear()

        // Unsubscribe last feed -> cancels periodic work
        assertTrue(container.feedRepository.unsubscribeFeed(sub2.feed.id))
        assertEquals(listOf(RecordedScheduleAction.Cancel), scheduler.actions)
        scheduler.clear()

        // Subscribing while OFF must remain cancelled
        container.userPreferencesRepository.setBackgroundSyncInterval(BackgroundSyncInterval.OFF)
        scheduler.clear()
        server.enqueue(MockResponse().setBody(rssXml("关闭态源")))
        container.feedRepository.subscribeFeed(server.url("/feed3.xml").toString())
        assertEquals(listOf(RecordedScheduleAction.Cancel), scheduler.actions)
    }

    @Test
    fun fiveMinuteDedup_skipsOnlyBackgroundSyncAndNeverBlocksManualSync() = runTest {
        val t0 = Instant.parse("2026-12-30T08:00:00Z")
        val clock = FakeClock(t0)
        val scheduler = RecordingBackgroundSyncScheduler()
        val local = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            clock = clock,
            dispatcherProvider = TestDispatcherProvider(StandardTestDispatcher(testScheduler)),
            networkMonitor = FakeNetworkMonitor(NetworkStatus.UNMETERED),
            feedLocalDataSource = local,
            backgroundSyncScheduler = scheduler,
        )

        val feedUrl = server.url("/dedup.xml").toString()
        local.insertFeed(
            Feed(
                canonicalUrl = feedUrl,
                remoteTitle = "防重测试源",
                createdAtEpochMillis = t0.toEpochMilli() - 10_000L,
            ),
        )

        // Manual sync at T0 succeeds -> stamps lastGlobalSyncAt = T0
        server.enqueue(MockResponse().setBody(rssXml("防重测试源")))
        val manual1 = container.feedRepository.syncAllFeeds() as SyncBatchResult.Completed
        assertEquals(1, manual1.syncedFeedCount)
        assertEquals(t0.toEpochMilli(), container.userPreferencesRepository.preferences.first().lastGlobalSyncAtEpochMillis)
        assertEquals(1, server.requestCount)

        // Background sync at T0 + 4m59s -> silently skipped, 0 new network requests
        clock.advanceByMillis(4 * 60_000L + 59_000L)
        val bgSkipped = container.backgroundSyncCoordinator.runBackgroundSyncCycle()
        assertTrue("Expected SkippedRecentGlobalSync, got $bgSkipped", bgSkipped is BackgroundSyncCycleResult.SkippedRecentGlobalSync)
        assertEquals(1, server.requestCount)

        // Manual sync immediately after (still < 5m from T0) -> ALWAYS executes real sync
        server.enqueue(MockResponse().setBody(rssXml("防重测试源")))
        val manual2 = container.feedRepository.syncAllFeeds() as SyncBatchResult.Completed
        assertEquals(1, manual2.syncedFeedCount)
        assertEquals(2, server.requestCount)
        val tManual2 = clock.now().toEpochMilli()
        assertEquals(tManual2, container.userPreferencesRepository.preferences.first().lastGlobalSyncAtEpochMillis)

        // Background sync at exact +5m00s after manual2 -> executes real sync
        clock.advanceByMillis(5 * 60_000L)
        server.enqueue(MockResponse().setBody(rssXml("防重测试源")))
        val bgExecuted = container.backgroundSyncCoordinator.runBackgroundSyncCycle()
        assertTrue("Expected Executed, got $bgExecuted", bgExecuted is BackgroundSyncCycleResult.Executed)
        assertEquals(3, server.requestCount)
        assertEquals(
            clock.now().toEpochMilli(),
            container.userPreferencesRepository.preferences.first().lastGlobalSyncAtEpochMillis,
        )
    }

    @Test
    fun backgroundAndForegroundSync_shareInFlightSyncCoordinatorWithoutDuplicateHttpRequests() = runTest {
        val requestCounter = AtomicInteger(0)
        val fetchStarted = CompletableDeferred<Unit>()
        val fetchRelease = CompletableDeferred<Unit>()
        val gatedFetcher = object : FeedFetcher {
            override suspend fun fetch(
                url: String,
                etag: String?,
                lastModified: String?,
            ): FeedFetchResult {
                val count = requestCounter.incrementAndGet()
                fetchStarted.complete(Unit)
                fetchRelease.await()
                return FeedFetchResult.Success(
                    canonicalUrlAfterPermanentRedirects = url,
                    bytes = rssXml("互斥源", itemGuid = "item-$count").toByteArray(Charsets.UTF_8),
                    contentTypeCharset = "UTF-8",
                    etag = "\"etag-$count\"",
                    lastModified = null,
                )
            }
        }

        val t0 = Instant.parse("2026-12-30T08:00:00Z")
        val clock = FakeClock(t0)
        val local = InMemoryFeedLocalDataSource()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val container = TestAppContainer(
            clock = clock,
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            networkMonitor = FakeNetworkMonitor(NetworkStatus.UNMETERED),
            feedLocalDataSource = local,
            backgroundSyncScheduler = RecordingBackgroundSyncScheduler(),
            feedFetcherOverride = gatedFetcher,
        )
        val feedId = local.insertFeed(
            Feed(
                canonicalUrl = "https://shared.example.com/feed.xml",
                remoteTitle = "互斥源",
                createdAtEpochMillis = t0.toEpochMilli() - 10_000L,
            ),
        )

        val foreground = async { container.feedRepository.syncAllFeeds() }
        runCurrent()
        fetchStarted.await()
        assertTrue(feedId in container.feedRepository.inFlightFeedIds.value)

        // Start background sync while foreground request is paused in-flight
        val background = async { container.backgroundSyncCoordinator.runBackgroundSyncCycle() }
        runCurrent()
        assertEquals(1, requestCounter.get())

        // Release the single shared fetch and confirm both callers complete with Executed
        fetchRelease.complete(Unit)
        val fgResult = foreground.await() as SyncBatchResult.Completed
        val bgResult = background.await() as BackgroundSyncCycleResult.Executed

        assertEquals(1, fgResult.syncedFeedCount)
        assertEquals(1, (bgResult.batchResult as SyncBatchResult.Completed).syncedFeedCount)
        assertEquals(1, requestCounter.get())
    }

    @Test
    fun retentionCleanup_piggybacksOnBackgroundSyncWith24hThrottleAndFallsBackOnStartupIdleAndManualSyncWhenOff() = runTest {
        val dayMs = 86_400_000L
        val t0 = Instant.parse("2026-12-30T08:00:00Z")
        val clock = FakeClock(t0)
        val scheduler = RecordingBackgroundSyncScheduler()
        val local = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            clock = clock,
            dispatcherProvider = TestDispatcherProvider(StandardTestDispatcher(testScheduler)),
            networkMonitor = FakeNetworkMonitor(NetworkStatus.UNMETERED),
            feedLocalDataSource = local,
            backgroundSyncScheduler = scheduler,
        )

        container.userPreferencesRepository.setReadRetentionPolicy(ReadRetentionPolicy.DAYS_7)
        val feedId = local.insertFeed(
            Feed(
                canonicalUrl = server.url("/cleanup.xml").toString(),
                remoteTitle = "清理测试源",
                createdAtEpochMillis = t0.toEpochMilli() - 30 * dayMs,
            ),
        )
        local.insertArticles(
            listOf(
                sampleArticle(
                    feedId = feedId,
                    title = "过期已读-1",
                    effectiveDate = t0.toEpochMilli() - 10 * dayMs,
                    isRead = true,
                    readAt = t0.toEpochMilli() - 10 * dayMs,
                ),
                sampleArticle(
                    feedId = feedId,
                    title = "未读保留",
                    effectiveDate = t0.toEpochMilli() - 20 * dayMs,
                    isRead = false,
                ),
            ),
        )

        // Startup idle while background sync is enabled (HOURS_1): reconciles KEEP, NEVER syncs, skips fallback cleanup
        scheduler.clear()
        val startupWhenEnabled = container.backgroundSyncCoordinator.onAppStartupIdle()
        assertNull(startupWhenEnabled)
        assertEquals(0, server.requestCount)
        assertEquals(
            listOf(RecordedScheduleAction.Keep(BackgroundSyncInterval.HOURS_1, wifiOnly = false)),
            scheduler.actions,
        )
        assertEquals(2, local.observeTotalCount().first())

        // Background sync cycle #1: runs sync + 24h cleanup (purges 1 expired read article)
        server.enqueue(MockResponse().setBody(rssXml("清理测试源")))
        val cycle1 = container.backgroundSyncCoordinator.runBackgroundSyncCycle() as BackgroundSyncCycleResult.Executed
        assertEquals(1, cycle1.cleanupPurgedCount)
        assertEquals(t0.toEpochMilli(), container.userPreferencesRepository.preferences.first().lastCleanupAtEpochMillis)
        assertEquals(1, local.observeTotalCount().first())

        // Insert another expired read article and advance 23h59m59s -> still throttled (< 24h)
        clock.advanceByMillis(dayMs - 1_000L)
        local.insertArticles(
            listOf(
                sampleArticle(
                    feedId = feedId,
                    title = "过期已读-2",
                    effectiveDate = clock.now().toEpochMilli() - 10 * dayMs,
                    isRead = true,
                    readAt = clock.now().toEpochMilli() - 10 * dayMs,
                ),
            ),
        )
        server.enqueue(MockResponse().setBody(rssXml("清理测试源")))
        val cycle2 = container.backgroundSyncCoordinator.runBackgroundSyncCycle() as BackgroundSyncCycleResult.Executed
        assertNull(cycle2.cleanupPurgedCount)
        assertEquals(2, local.observeTotalCount().first())

        // Advance final 1s (exact 24h) -> cleanup runs again
        clock.advanceByMillis(1_000L)
        // Only 1s since lastGlobalSyncAt -> background sync hits 5-min dedup skip, but 24h cleanup still executes!
        val cycle3 = container.backgroundSyncCoordinator.runBackgroundSyncCycle() as BackgroundSyncCycleResult.SkippedRecentGlobalSync
        assertEquals(1, cycle3.cleanupPurgedCount)
        assertEquals(1, local.observeTotalCount().first())
        assertEquals(clock.now().toEpochMilli(), container.userPreferencesRepository.preferences.first().lastCleanupAtEpochMillis)

        // Now turn background sync OFF -> test startup idle fallback & manual full Sync fallback
        container.userPreferencesRepository.setBackgroundSyncInterval(BackgroundSyncInterval.OFF)
        scheduler.clear()

        // Insert expired read article #3; at +23h startup idle is throttled
        clock.advanceByMillis(23 * 3_600_000L)
        local.insertArticles(
            listOf(
                sampleArticle(
                    feedId = feedId,
                    title = "过期已读-3",
                    effectiveDate = clock.now().toEpochMilli() - 10 * dayMs,
                    isRead = true,
                    readAt = clock.now().toEpochMilli() - 10 * dayMs,
                ),
            ),
        )
        assertNull(container.backgroundSyncCoordinator.onAppStartupIdle())
        assertEquals(2, local.observeTotalCount().first())

        // Advance 1h (exact 24h since last cleanup) -> startup idle runs fallback cleanup without any network sync
        clock.advanceByMillis(3_600_000L)
        val requestsBeforeStartup = server.requestCount
        val startupFallbackPurged = container.backgroundSyncCoordinator.onAppStartupIdle()
        assertEquals(1, startupFallbackPurged)
        assertEquals(requestsBeforeStartup, server.requestCount)
        assertEquals(1, local.observeTotalCount().first())

        // Advance 24h again -> manual full Sync runs fallback cleanup when OFF
        clock.advanceByMillis(dayMs)
        local.insertArticles(
            listOf(
                sampleArticle(
                    feedId = feedId,
                    title = "过期已读-4",
                    effectiveDate = clock.now().toEpochMilli() - 10 * dayMs,
                    isRead = true,
                    readAt = clock.now().toEpochMilli() - 10 * dayMs,
                ),
            ),
        )
        server.enqueue(MockResponse().setBody(rssXml("清理测试源")))
        val manualSyncResult = container.feedRepository.syncAllFeeds() as SyncBatchResult.Completed
        assertEquals(1, manualSyncResult.syncedFeedCount)
        assertEquals(1, local.observeTotalCount().first())
        assertEquals(clock.now().toEpochMilli(), container.userPreferencesRepository.preferences.first().lastCleanupAtEpochMillis)
    }

    @Test
    fun backgroundSync_skipsWhenDisabledOrMeteredWifiOnlyOrOfflineWithoutPollutingFeedStatus() = runTest {
        val t0 = Instant.parse("2026-12-30T08:00:00Z")
        val clock = FakeClock(t0)
        val networkMonitor = FakeNetworkMonitor(NetworkStatus.METERED)
        val scheduler = RecordingBackgroundSyncScheduler()
        val local = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            clock = clock,
            dispatcherProvider = TestDispatcherProvider(StandardTestDispatcher(testScheduler)),
            networkMonitor = networkMonitor,
            feedLocalDataSource = local,
            backgroundSyncScheduler = scheduler,
        )

        val feedId = local.insertFeed(
            Feed(
                canonicalUrl = server.url("/guard.xml").toString(),
                remoteTitle = "网络守卫源",
                createdAtEpochMillis = t0.toEpochMilli() - 10_000L,
            ),
        )

        // syncWifiOnly = true on METERED -> skips network without polluting FeedStatus
        container.userPreferencesRepository.setSyncWifiOnly(true)
        val meteredResult = container.backgroundSyncCoordinator.runBackgroundSyncCycle()
        assertTrue(meteredResult is BackgroundSyncCycleResult.SkippedMeteredNetwork)
        assertEquals(0, server.requestCount)
        assertEquals(FeedStatus.HEALTHY, local.getFeedById(feedId)!!.status)

        // OFFLINE with syncWifiOnly = false -> returns Offline without polluting FeedStatus
        container.userPreferencesRepository.setSyncWifiOnly(false)
        networkMonitor.setStatus(NetworkStatus.OFFLINE)
        val offlineResult = container.backgroundSyncCoordinator.runBackgroundSyncCycle() as BackgroundSyncCycleResult.Executed
        assertEquals(SyncBatchResult.Offline, offlineResult.batchResult)
        assertEquals(0, server.requestCount)
        assertEquals(FeedStatus.HEALTHY, local.getFeedById(feedId)!!.status)

        // Background sync OFF -> SkippedDisabled + cancels periodic work
        container.userPreferencesRepository.setBackgroundSyncInterval(BackgroundSyncInterval.OFF)
        scheduler.clear()
        val offResult = container.backgroundSyncCoordinator.runBackgroundSyncCycle()
        assertEquals(BackgroundSyncCycleResult.SkippedDisabled, offResult)
        assertEquals(listOf(RecordedScheduleAction.Cancel), scheduler.actions)
    }

    private fun rssXml(title: String, itemGuid: String? = null): String = buildString {
        append("""<rss version="2.0"><channel><title>$title</title>""")
        if (itemGuid != null) {
            append("""<item><guid>$itemGuid</guid><title>文章 $itemGuid</title><description>内容</description></item>""")
        }
        append("</channel></rss>")
    }
}
