package com.arvinsyt.loomfeed.core.work

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.Configuration
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.arvinsyt.loomfeed.core.data.BackgroundSyncCoordinator
import com.arvinsyt.loomfeed.core.data.BackgroundSyncCycleResult
import com.arvinsyt.loomfeed.core.data.BackgroundSyncRunner
import com.arvinsyt.loomfeed.core.data.DefaultFeedRepository
import com.arvinsyt.loomfeed.core.data.DefaultUserPreferencesRepository
import com.arvinsyt.loomfeed.core.data.FeedDiscoveryCoordinator
import com.arvinsyt.loomfeed.core.data.RoomFeedLocalDataSource
import com.arvinsyt.loomfeed.core.data.SyncCoordinator
import com.arvinsyt.loomfeed.core.database.LoomfeedDatabase
import com.arvinsyt.loomfeed.core.datastore.UserPreferencesDataSource
import com.arvinsyt.loomfeed.core.feed.FeedParser
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.BackgroundSyncInterval
import com.arvinsyt.loomfeed.core.model.Clock
import com.arvinsyt.loomfeed.core.model.DefaultDispatcherProvider
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.NetworkStatus
import com.arvinsyt.loomfeed.core.model.ReadRetentionPolicy
import com.arvinsyt.loomfeed.core.model.SubscribeResult
import com.arvinsyt.loomfeed.core.model.SyncBatchResult
import com.arvinsyt.loomfeed.core.network.DiscoveryFetchResult
import com.arvinsyt.loomfeed.core.network.DiscoveryFetcher
import com.arvinsyt.loomfeed.core.network.FeedFetchResult
import com.arvinsyt.loomfeed.core.network.FeedFetcher
import com.arvinsyt.loomfeed.core.network.NetworkMonitor
import com.arvinsyt.loomfeed.di.AndroidXmlPullParserFactory
import com.arvinsyt.loomfeed.di.LoomfeedApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class SyncWorkerAndScheduleIntegrationTest {

    private lateinit var context: Context
    private lateinit var database: LoomfeedDatabase
    private lateinit var localDataSource: RoomFeedLocalDataSource
    private lateinit var workManager: WorkManager
    private lateinit var dataStoreDir: File
    private lateinit var dataStoreJob: kotlinx.coroutines.CompletableJob

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder<LoomfeedDatabase>(context)
            .setDriver(BundledSQLiteDriver())
            .build()
        localDataSource = RoomFeedLocalDataSource(database)
        dataStoreDir = File(context.cacheDir, "wm-test-${UUID.randomUUID()}").apply { mkdirs() }
        dataStoreJob = SupervisorJob()

        val config = Configuration.Builder()
            .setExecutor(SynchronousExecutor())
            .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
        workManager = WorkManager.getInstance(context)
    }

    @After
    fun tearDown() = runTest {
        workManager.cancelAllWork().result.get()
        dataStoreJob.cancelAndJoin()
        database.close()
        dataStoreDir.deleteRecursively()
    }

    @Test
    fun applicationProvidesCustomWorkerFactoryThatInstantiatesSyncWorker() {
        val app = context.applicationContext as LoomfeedApplication
        val factory = app.workManagerConfiguration.workerFactory
        assertTrue(factory is LoomfeedWorkerFactory)

        val worker = TestListenableWorkerBuilder<SyncWorker>(context)
            .setWorkerFactory(factory)
            .build()
        assertNotNull(worker)

        // Unknown worker class falls through (factory returns null) so default reflection succeeds
        val fallbackWorker = TestListenableWorkerBuilder<FallbackTestWorker>(context)
            .setWorkerFactory(factory)
            .build()
        assertNotNull(fallbackWorker)
    }

    class FallbackTestWorker(
        appContext: Context,
        params: WorkerParameters,
    ) : CoroutineWorker(appContext, params) {
        override suspend fun doWork(): Result = Result.success()
    }

    @Test
    fun periodicWorkLifecycle_enforcesZeroFeedGuardKeepUpdateCancelAndConstraints() = runTest {
        val t0 = Instant.parse("2026-12-30T08:00:00Z")
        val clock = MutableTestClock(t0)
        val harness = createHarness(
            clock = clock,
            feedFetcher = object : FeedFetcher {
                override suspend fun fetch(url: String, etag: String?, lastModified: String?): FeedFetchResult =
                    FeedFetchResult.Success(
                        canonicalUrlAfterPermanentRedirects = url,
                        bytes = rssBytes("调度测试源"),
                        contentTypeCharset = "UTF-8",
                        etag = "\"v1\"",
                        lastModified = null,
                    )
            },
        )

        // 0 active feeds -> changing interval or Wi-Fi toggle must NOT enqueue periodic work
        harness.preferencesRepository.setBackgroundSyncInterval(BackgroundSyncInterval.HOURS_4)
        harness.preferencesRepository.setSyncWifiOnly(false)
        assertTrue(enqueuedPeriodicWorkInfos().isEmpty())

        // Subscribe 1st feed -> registers periodic work with KEEP, 4h interval, CONNECTED + battery/storage guards
        val sub1 = harness.feedRepository.subscribeFeed("https://schedule-1.example.com/feed.xml")
            as SubscribeResult.Subscribed
        val firstWork = enqueuedPeriodicWorkInfos().single()
        assertEquals(WorkInfo.State.ENQUEUED, firstWork.state)
        assertEquals(TimeUnit.HOURS.toMillis(4), firstWork.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(4), firstWork.initialDelayMillis)
        assertEquals(NetworkType.CONNECTED, firstWork.constraints.requiredNetworkType)
        assertTrue(firstWork.constraints.requiresBatteryNotLow())
        assertTrue(firstWork.constraints.requiresStorageNotLow())

        // Subscribe 2nd feed -> KEEP preserves the exact same work request ID
        val sub2 = harness.feedRepository.subscribeFeed("https://schedule-2.example.com/feed.xml")
            as SubscribeResult.Subscribed
        val afterSecondSub = enqueuedPeriodicWorkInfos().single()
        assertEquals(firstWork.id, afterSecondSub.id)

        // Settings updates interval to 30m and enables Wi-Fi only -> UPDATE changes interval & UNMETERED
        harness.preferencesRepository.setBackgroundSyncInterval(BackgroundSyncInterval.MINUTES_30)
        harness.preferencesRepository.setSyncWifiOnly(true)
        val afterUpdate = enqueuedPeriodicWorkInfos().single()
        assertEquals(TimeUnit.MINUTES.toMillis(30), afterUpdate.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(NetworkType.UNMETERED, afterUpdate.constraints.requiredNetworkType)
        assertTrue(afterUpdate.constraints.requiresBatteryNotLow())
        assertTrue(afterUpdate.constraints.requiresStorageNotLow())

        // Selecting OFF cancels periodic work
        harness.preferencesRepository.setBackgroundSyncInterval(BackgroundSyncInterval.OFF)
        assertTrue(enqueuedPeriodicWorkInfos().isEmpty())

        // Re-enabling to 1h re-registers periodic work with UNMETERED + battery/storage guards
        harness.preferencesRepository.setBackgroundSyncInterval(BackgroundSyncInterval.HOURS_1)
        val reenabled = enqueuedPeriodicWorkInfos().single()
        assertEquals(TimeUnit.HOURS.toMillis(1), reenabled.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(NetworkType.UNMETERED, reenabled.constraints.requiredNetworkType)
        assertTrue(reenabled.constraints.requiresBatteryNotLow())
        assertTrue(reenabled.constraints.requiresStorageNotLow())

        // Unsubscribing 1 of 2 feeds keeps periodic work active
        assertTrue(harness.feedRepository.unsubscribeFeed(sub1.feed.id))
        assertEquals(1, enqueuedPeriodicWorkInfos().size)

        // Unsubscribing last feed cancels periodic work
        assertTrue(harness.feedRepository.unsubscribeFeed(sub2.feed.id))
        assertTrue(enqueuedPeriodicWorkInfos().isEmpty())
    }

    @Test
    fun syncWorker_enforcesFiveMinuteDedupMutualExclusionAlwaysSuccessAnd24hCleanupFallback() = runBlocking {
        val dayMs = 86_400_000L
        val t0 = Instant.parse("2026-12-30T08:00:00Z")
        val clock = MutableTestClock(t0)
        val fetchCount = AtomicInteger(0)
        var fetchStarted: CompletableDeferred<Unit>? = null
        var gate: CompletableDeferred<Unit>? = null
        var nextFetchResult: (String) -> FeedFetchResult = { url ->
            FeedFetchResult.Success(
                canonicalUrlAfterPermanentRedirects = url,
                bytes = rssBytes("后台同步源"),
                contentTypeCharset = "UTF-8",
                etag = "\"etag-${fetchCount.get()}\"",
                lastModified = null,
            )
        }

        val harness = createHarness(
            clock = clock,
            feedFetcher = object : FeedFetcher {
                override suspend fun fetch(url: String, etag: String?, lastModified: String?): FeedFetchResult {
                    fetchCount.incrementAndGet()
                    fetchStarted?.complete(Unit)
                    gate?.await()
                    return nextFetchResult(url)
                }
            },
        )
        harness.preferencesRepository.setReadRetentionPolicy(ReadRetentionPolicy.DAYS_7)

        val feedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://worker-sync.example.com/feed.xml",
                remoteTitle = "后台同步源",
                createdAtEpochMillis = t0.toEpochMilli() - 30 * dayMs,
            ),
        )
        localDataSource.insertArticles(
            listOf(
                expiredReadArticle(feedId, "bg-expired-1", t0.toEpochMilli() - 10 * dayMs),
            ),
        )

        var lastRecordedCycleResult: BackgroundSyncCycleResult? = null
        var onRunnerEntered: (() -> Unit)? = null
        val recordingRunner = object : BackgroundSyncRunner {
            override suspend fun runBackgroundSyncCycle(): BackgroundSyncCycleResult {
                onRunnerEntered?.invoke()
                val outcome = harness.coordinator.runBackgroundSyncCycle()
                lastRecordedCycleResult = outcome
                return outcome
            }
        }
        val workerFactory = LoomfeedWorkerFactory { recordingRunner }

        // 1. Foreground manual Sync + background SyncWorker concurrently -> mutual exclusion (1 fetch total)
        val startedSignal = CompletableDeferred<Unit>()
        val runnerEnteredSignal = CompletableDeferred<Unit>()
        val sharedGate = CompletableDeferred<Unit>()
        fetchStarted = startedSignal
        gate = sharedGate
        onRunnerEntered = { runnerEnteredSignal.complete(Unit) }
        val fgDeferred = async(Dispatchers.Default) { harness.feedRepository.syncAllFeeds() }
        startedSignal.await()
        val bgWorker1 = TestListenableWorkerBuilder<SyncWorker>(context)
            .setWorkerFactory(workerFactory)
            .build()
        val bgDeferred = async(Dispatchers.Default) { bgWorker1.doWork() }
        runnerEnteredSignal.await()
        // Allow background worker to finish quick DataStore/Room reads and attach to in-flight Deferred
        kotlinx.coroutines.delay(250L)
        sharedGate.complete(Unit)

        val fgOutcome = fgDeferred.await() as SyncBatchResult.Completed
        val bgOutcome1 = bgDeferred.await()
        assertEquals(1, fgOutcome.syncedFeedCount)
        assertEquals(ListenableWorker.Result.success(), bgOutcome1)
        assertTrue(
            "Expected background worker to attach in-flight and return Executed, got $lastRecordedCycleResult",
            lastRecordedCycleResult is BackgroundSyncCycleResult.Executed,
        )
        assertEquals(1, fetchCount.get())
        assertEquals(t0.toEpochMilli(), harness.preferencesRepository.preferences.first().lastGlobalSyncAtEpochMillis)
        // First background run also piggybacked 24h cleanup: purged bg-expired-1 while preserving newly synced unread item-1
        assertEquals(1, localDataSource.observeTotalCount().first())
        assertEquals(1, localDataSource.observeUnreadCount().first())
        assertEquals(
            listOf("bg-expired-1"),
            localDataSource.getPurgedArticlesForFeed(feedId).mapNotNull { it.remoteId },
        )
        assertEquals(t0.toEpochMilli(), harness.preferencesRepository.preferences.first().lastCleanupAtEpochMillis)
        onRunnerEntered = null
        fetchStarted = null
        gate = null

        // 2. 4m59s after lastGlobalSyncAt -> SyncWorker silently skips network sync and returns Result.success()
        clock.advanceMillis(4 * 60_000L + 59_000L)
        val bgWorkerSkipped = TestListenableWorkerBuilder<SyncWorker>(context)
            .setWorkerFactory(workerFactory)
            .build()
        assertEquals(ListenableWorker.Result.success(), bgWorkerSkipped.doWork())
        assertTrue(
            "Expected SkippedRecentGlobalSync within 5 minutes, got $lastRecordedCycleResult",
            lastRecordedCycleResult is BackgroundSyncCycleResult.SkippedRecentGlobalSync,
        )
        assertEquals(1, fetchCount.get())

        // 3. Exact 5m00s boundary -> SyncWorker executes sync; even on HTTP 500 failure it returns Result.success()
        clock.advanceMillis(1_000L)
        nextFetchResult = { FeedFetchResult.HttpError(500, "Server Error") }
        val bgWorkerFailed = TestListenableWorkerBuilder<SyncWorker>(context)
            .setWorkerFactory(workerFactory)
            .build()
        assertEquals(ListenableWorker.Result.success(), bgWorkerFailed.doWork())
        assertEquals(2, fetchCount.get())

        // 4. Turn background sync OFF -> verify 24h cleanup fallback on startup idle and manual full Sync
        harness.preferencesRepository.setBackgroundSyncInterval(BackgroundSyncInterval.OFF)
        localDataSource.insertArticles(
            listOf(
                expiredReadArticle(feedId, "off-startup-expired", clock.now().toEpochMilli() - 10 * dayMs),
            ),
        )
        // Within 24h -> startup idle is throttled (1 unread item-1 + 1 expired read = 2)
        clock.advanceMillis(23 * 3_600_000L)
        assertNull(harness.coordinator.onAppStartupIdle())
        assertEquals(2, localDataSource.observeTotalCount().first())

        // At exact 24h -> startup idle purges without triggering any Sync (leaves only unread item-1)
        clock.advanceMillis(3_600_000L)
        val fetchesBeforeStartup = fetchCount.get()
        assertEquals(1, harness.coordinator.onAppStartupIdle())
        assertEquals(fetchesBeforeStartup, fetchCount.get())
        assertEquals(1, localDataSource.observeTotalCount().first())

        // Advance another 24h -> manual full Sync triggers fallback cleanup when OFF
        clock.advanceMillis(dayMs)
        localDataSource.insertArticles(
            listOf(
                expiredReadArticle(feedId, "off-manual-expired", clock.now().toEpochMilli() - 10 * dayMs),
            ),
        )
        nextFetchResult = { url ->
            FeedFetchResult.NotModified(
                canonicalUrlAfterPermanentRedirects = url,
                etag = "\"etag-ok\"",
                lastModified = null,
            )
        }
        val manualFallback = harness.feedRepository.syncAllFeeds() as SyncBatchResult.Completed
        assertEquals(1, manualFallback.syncedFeedCount)
        assertEquals(1, localDataSource.observeTotalCount().first())
        assertEquals(clock.now().toEpochMilli(), harness.preferencesRepository.preferences.first().lastCleanupAtEpochMillis)
    }

    @Test
    fun syncWorker_returnsSuccessEvenIfRunnerThrowsUnexpectedException() = runTest {
        val throwingFactory = LoomfeedWorkerFactory {
            object : BackgroundSyncRunner {
                override suspend fun runBackgroundSyncCycle() = error("Simulated unexpected failure")
            }
        }
        val worker = TestListenableWorkerBuilder<SyncWorker>(context)
            .setWorkerFactory(throwingFactory)
            .build()
        assertEquals(ListenableWorker.Result.success(), worker.doWork())
    }

    private fun enqueuedPeriodicWorkInfos(): List<WorkInfo> =
        workManager.getWorkInfosForUniqueWork(WorkManagerSyncScheduler.UNIQUE_WORK_NAME)
            .get()
            .filter { !it.state.isFinished }

    private fun createHarness(
        clock: Clock,
        feedFetcher: FeedFetcher,
        initialNetworkStatus: NetworkStatus = NetworkStatus.UNMETERED,
    ): WorkerTestHarness {
        val dispatchers = DefaultDispatcherProvider()
        val networkFlow = MutableStateFlow(initialNetworkStatus)
        val networkMonitor = object : NetworkMonitor {
            override val status: Flow<NetworkStatus> = networkFlow
            override fun currentStatus(): NetworkStatus = networkFlow.value
        }
        val dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(dispatchers.io + dataStoreJob),
            produceFile = { File(dataStoreDir, "prefs_${UUID.randomUUID()}.preferences_pb") },
        )
        val parser = FeedParser(AndroidXmlPullParserFactory())
        val syncCoordinator = SyncCoordinator(
            localDataSource = localDataSource,
            feedFetcher = feedFetcher,
            feedParser = parser,
            networkMonitor = networkMonitor,
            clock = clock,
            dispatcherProvider = dispatchers,
        )
        val discoveryCoordinator = FeedDiscoveryCoordinator(
            localDataSource = localDataSource,
            discoveryFetcher = object : DiscoveryFetcher {
                override suspend fun fetchResource(url: String, callTimeoutMillis: Long?): DiscoveryFetchResult =
                    error("Unused")

                override suspend fun probeFaviconExists(url: String, callTimeoutMillis: Long): Boolean =
                    error("Unused")
            },
            feedParser = parser,
            syncCoordinator = syncCoordinator,
            networkMonitor = networkMonitor,
            dispatcherProvider = dispatchers,
        )
        lateinit var coordinator: BackgroundSyncCoordinator
        val preferencesRepository = DefaultUserPreferencesRepository(
            dataSource = UserPreferencesDataSource(dataStore),
            clock = clock,
            onBackgroundSyncSettingsChanged = { coordinator.onSyncSettingsChanged() },
        )
        val feedRepository = DefaultFeedRepository(
            localDataSource = localDataSource,
            syncCoordinator = syncCoordinator,
            discoveryCoordinator = discoveryCoordinator,
            clock = clock,
            onGlobalSyncCompleted = { preferencesRepository.recordGlobalSyncNow() },
            onSubscriptionsChanged = { coordinator.onSubscriptionsChanged() },
            onManualGlobalSyncCompleted = { result -> coordinator.onManualGlobalSyncCompleted(result) },
        )
        coordinator = BackgroundSyncCoordinator(
            feedRepository = feedRepository,
            syncCoordinator = syncCoordinator,
            userPreferencesRepository = preferencesRepository,
            networkMonitor = networkMonitor,
            scheduler = WorkManagerSyncScheduler(workManager),
            clock = clock,
        )
        return WorkerTestHarness(
            feedRepository = feedRepository,
            preferencesRepository = preferencesRepository,
            coordinator = coordinator,
        )
    }

    private data class WorkerTestHarness(
        val feedRepository: DefaultFeedRepository,
        val preferencesRepository: DefaultUserPreferencesRepository,
        val coordinator: BackgroundSyncCoordinator,
    )

    private class MutableTestClock(
        private var current: Instant,
    ) : Clock {
        override fun now(): Instant = current

        fun advanceMillis(deltaMillis: Long) {
            current = current.plusMillis(deltaMillis)
        }
    }

    private fun expiredReadArticle(
        feedId: Long,
        id: String,
        readAtEpochMillis: Long,
    ): Article = Article(
        feedId = feedId,
        remoteId = id,
        canonicalLink = "https://worker-sync.example.com/$id",
        contentFingerprint = "fp-$id",
        title = "过期文章-$id",
        summary = "摘要",
        bodyHtml = "<p>正文</p>",
        bodyPlainText = "正文",
        fetchedAtEpochMillis = readAtEpochMillis - 1_000L,
        effectiveDateEpochMillis = readAtEpochMillis - 1_000L,
        isRead = true,
        readAtEpochMillis = readAtEpochMillis,
        isStarred = false,
    )

    private fun rssBytes(title: String): ByteArray =
        """
        <rss version="2.0">
          <channel>
            <title>$title</title>
            <item>
              <guid>item-1</guid>
              <link>https://example.com/1</link>
              <title>文章一</title>
              <description>内容</description>
            </item>
          </channel>
        </rss>
        """.trimIndent().toByteArray(Charsets.UTF_8)
}
