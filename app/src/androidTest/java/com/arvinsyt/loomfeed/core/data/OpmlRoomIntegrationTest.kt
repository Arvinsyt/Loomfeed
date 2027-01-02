package com.arvinsyt.loomfeed.core.data

import androidx.paging.testing.asSnapshot
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.arvinsyt.loomfeed.core.database.LoomfeedDatabase
import com.arvinsyt.loomfeed.core.feed.FeedParser
import com.arvinsyt.loomfeed.core.feed.OpmlParser
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.Clock
import com.arvinsyt.loomfeed.core.model.DispatcherProvider
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedStatus
import com.arvinsyt.loomfeed.core.model.NetworkStatus
import com.arvinsyt.loomfeed.core.model.OpmlImportResult
import com.arvinsyt.loomfeed.core.network.FeedFetchResult
import com.arvinsyt.loomfeed.core.network.FeedFetcher
import com.arvinsyt.loomfeed.core.network.NetworkMonitor
import com.arvinsyt.loomfeed.di.AndroidXmlPullParserFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class OpmlRoomIntegrationTest {

    private lateinit var database: LoomfeedDatabase
    private lateinit var localDataSource: RoomFeedLocalDataSource

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder<LoomfeedDatabase>(context)
            .setDriver(BundledSQLiteDriver())
            .build()
        localDataSource = RoomFeedLocalDataSource(database, pageSize = 20)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun opmlImport_reattachesDetachedArticleAndUpdatesFts5InSameTransactionAndRunsOnlineInitialSync() = runTest {
        val xmlFactory = AndroidXmlPullParserFactory()
        val fixedClock = object : Clock {
            override fun now(): Instant = Instant.parse("2027-01-02T08:00:00Z")
        }
        val networkFlow = MutableStateFlow(NetworkStatus.UNMETERED)
        val networkMonitor = object : NetworkMonitor {
            override val status: StateFlow<NetworkStatus> = networkFlow
            override fun currentStatus(): NetworkStatus = networkFlow.value
        }
        val dispatchers = object : DispatcherProvider {
            override val io: CoroutineDispatcher = Dispatchers.IO
            override val default: CoroutineDispatcher = Dispatchers.Default
            override val main: CoroutineDispatcher = Dispatchers.Main
        }

        // Seed a feed with a starred article, then unsubscribe it to create a Detached Article
        val originalFeedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://loom.example.com/feed.xml",
                remoteTitle = "旧织布机博客",
                createdAtEpochMillis = 1_000L,
            ),
        )
        localDataSource.insertArticles(
            listOf(
                Article(
                    feedId = originalFeedId,
                    remoteId = "post-starred-1",
                    canonicalLink = "https://loom.example.com/posts/1",
                    contentFingerprint = "fp-starred-1",
                    title = "离线阅读器架构笔记",
                    author = "林墨",
                    summary = "保留的收藏正文",
                    bodyHtml = "<p>保留的收藏正文</p>",
                    bodyPlainText = "保留的收藏正文",
                    fetchedAtEpochMillis = 2_000L,
                    effectiveDateEpochMillis = 2_000L,
                    isRead = true,
                    readAtEpochMillis = 2_500L,
                    isStarred = true,
                    starredAtEpochMillis = 2_600L,
                ),
            ),
        )
        assertTrue(localDataSource.unsubscribeFeed(originalFeedId))
        assertEquals(1, localDataSource.observeDetachedArticleCount().first())

        val initialSyncGate = CompletableDeferred<Unit>()
        val fakeFetcher = object : FeedFetcher {
            override suspend fun fetch(url: String, etag: String?, lastModified: String?): FeedFetchResult {
                initialSyncGate.await()
                val rss = """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <rss version="2.0"><channel><title>首轮同步后远端标题</title>
                      <item>
                        <guid>post-starred-1</guid>
                        <title>离线阅读器架构笔记</title>
                        <link>https://loom.example.com/posts/1</link>
                        <description>保留的收藏正文</description>
                      </item>
                      <item>
                        <guid>post-new-2</guid>
                        <title>首轮同步新文章</title>
                        <link>https://loom.example.com/posts/2</link>
                        <description>同步成功拉取的新内容</description>
                      </item>
                    </channel></rss>
                """.trimIndent()
                return FeedFetchResult.Success(
                    canonicalUrlAfterPermanentRedirects = url,
                    bytes = rss.toByteArray(Charsets.UTF_8),
                    contentTypeCharset = "UTF-8",
                    etag = "\"etag-1\"",
                    lastModified = null,
                )
            }
        }

        val syncCoordinator = SyncCoordinator(
            localDataSource = localDataSource,
            feedFetcher = fakeFetcher,
            feedParser = FeedParser(xmlFactory),
            networkMonitor = networkMonitor,
            clock = fixedClock,
            dispatcherProvider = dispatchers,
        )
        val coordinator = DefaultOpmlTransferCoordinator(
            localDataSource = localDataSource,
            opmlParser = OpmlParser(xmlFactory),
            syncCoordinator = syncCoordinator,
            networkMonitor = networkMonitor,
            clock = fixedClock,
            dispatcherProvider = dispatchers,
        )

        val opml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <opml version="2.0">
              <body>
                <outline text="工程">
                  <outline text="移动端">
                    <outline text="OPML重连标题" xmlUrl="https://loom.example.com/feed.xml" htmlUrl="https://loom.example.com/" />
                  </outline>
                </outline>
              </body>
            </opml>
        """.trimIndent()

        val result = coordinator.importOpml { ByteArrayInputStream(opml.toByteArray(Charsets.UTF_8)) }
        val completed = result as OpmlImportResult.Completed
        assertEquals(1, completed.importedCount)
        assertEquals(1, completed.reattachedDetachedCount)
        assertTrue(completed.initialSyncStarted)
        assertEquals(0, localDataSource.observeDetachedArticleCount().first())

        // Verify article_fts was updated in the SAME import transaction BEFORE initial sync finishes
        val ftsImmediatelyAfterImport = localDataSource.observePagedSearchResults("OPML重连标题").asSnapshot()
        assertEquals(1, ftsImmediatelyAfterImport.size)
        assertEquals("离线阅读器架构笔记", ftsImmediatelyAfterImport.single().article.title)
        assertTrue(ftsImmediatelyAfterImport.single().article.isStarred)

        // Release async initial sync and wait on real Dispatchers.IO clock
        initialSyncGate.complete(Unit)
        withContext(Dispatchers.Default) {
            withTimeout(10_000L) {
                coordinator.transferState.first { it.initialSyncState == null }
            }
        }

        // Initial sync deduplicated cleanly and refreshed FTS5 with the remote feed title
        val ftsAfterInitialSync = localDataSource.observePagedSearchResults("首轮同步后远端标题").asSnapshot()
        assertEquals(2, ftsAfterInitialSync.size)
        assertTrue(ftsAfterInitialSync.any { it.article.title == "离线阅读器架构笔记" && it.article.isStarred })
        assertTrue(ftsAfterInitialSync.any { it.article.title == "首轮同步新文章" })

        // Now test offline import in the same Room database -> stays Healthy and defers sync
        networkFlow.value = NetworkStatus.OFFLINE
        val offlineOpml = """
            <opml version="2.0">
              <body>
                <outline text="离线保留源" xmlUrl="https://offline-room.example.com/rss" />
              </body>
            </opml>
        """.trimIndent()
        val offlineResult = coordinator.importOpml {
            ByteArrayInputStream(offlineOpml.toByteArray(Charsets.UTF_8))
        } as OpmlImportResult.Completed
        assertEquals(1, offlineResult.importedCount)
        assertFalse(offlineResult.initialSyncStarted)
        assertNull(coordinator.transferState.value.initialSyncState)

        val offlineFeed = localDataSource.getFeedByCanonicalUrl("https://offline-room.example.com/rss")!!
        assertEquals(FeedStatus.HEALTHY, offlineFeed.status)
        assertNull(offlineFeed.lastSyncedAtEpochMillis)
    }
}
