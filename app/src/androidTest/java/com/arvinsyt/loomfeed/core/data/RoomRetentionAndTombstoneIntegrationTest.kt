package com.arvinsyt.loomfeed.core.data

import androidx.paging.testing.asSnapshot
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.arvinsyt.loomfeed.core.database.LoomfeedDatabase
import com.arvinsyt.loomfeed.core.feed.FeedParser
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.Clock
import com.arvinsyt.loomfeed.core.model.DefaultDispatcherProvider
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.NetworkStatus
import com.arvinsyt.loomfeed.core.model.ReadRetentionPolicy
import com.arvinsyt.loomfeed.core.model.SubscribeResult
import com.arvinsyt.loomfeed.core.model.SyncSingleResult
import com.arvinsyt.loomfeed.core.network.DiscoveryFetchResult
import com.arvinsyt.loomfeed.core.network.DiscoveryFetcher
import com.arvinsyt.loomfeed.core.network.FeedFetchResult
import com.arvinsyt.loomfeed.core.network.FeedFetcher
import com.arvinsyt.loomfeed.core.network.NetworkMonitor
import com.arvinsyt.loomfeed.di.AndroidXmlPullParserFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class RoomRetentionAndTombstoneIntegrationTest {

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
    fun retentionCleanup_purgesExpiredAndOverflowBeyond500DeletesFtsAndExemptsStarredAndUnread() = runTest {
        val now = Instant.parse("2026-12-30T12:00:00Z")
        val clock = MutableTestClock(now)
        val repository = createRepository(clock)
        val nowMs = now.toEpochMilli()
        val dayMs = 86_400_000L

        val feedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://room-retention.example.com/feed.xml",
                remoteTitle = "真实Room留存源",
                createdAtEpochMillis = 1_000L,
            ),
        )

        val articles = buildList {
            // 1 expired read-unstarred article (> 7 days)
            add(
                Article(
                    feedId = feedId,
                    remoteId = "expired-1",
                    canonicalLink = "https://room-retention.example.com/expired-1",
                    contentFingerprint = "fp-expired-1",
                    title = "过期已读量子文章",
                    summary = "过期摘要",
                    bodyHtml = "<p>过期量子正文</p>",
                    bodyPlainText = "过期量子正文",
                    fetchedAtEpochMillis = nowMs - 20 * dayMs,
                    effectiveDateEpochMillis = nowMs - 20 * dayMs,
                    isRead = true,
                    readAtEpochMillis = nowMs - 10 * dayMs,
                    isStarred = false,
                ),
            )
            // 503 recent read-unstarred articles (within 7 days, so 3 exceed the 500 hard cap)
            for (idx in 1..503) {
                add(
                    Article(
                        feedId = feedId,
                        remoteId = "cap-$idx",
                        canonicalLink = "https://room-retention.example.com/cap-$idx",
                        contentFingerprint = "fp-cap-$idx",
                        title = "近期已读-$idx",
                        summary = "摘要",
                        bodyHtml = "<p>正文-$idx</p>",
                        bodyPlainText = "正文-$idx",
                        fetchedAtEpochMillis = nowMs - 2 * dayMs + idx,
                        effectiveDateEpochMillis = nowMs - 2 * dayMs + idx,
                        isRead = true,
                        readAtEpochMillis = nowMs - dayMs + idx,
                        isStarred = false,
                    ),
                )
            }
            // Protected: old read + starred
            add(
                Article(
                    feedId = feedId,
                    remoteId = "starred-old",
                    canonicalLink = "https://room-retention.example.com/starred-old",
                    contentFingerprint = "fp-starred-old",
                    title = "收藏永不清理",
                    summary = "收藏摘要",
                    bodyHtml = "<p>收藏正文</p>",
                    bodyPlainText = "收藏正文",
                    fetchedAtEpochMillis = nowMs - 100 * dayMs,
                    effectiveDateEpochMillis = nowMs - 100 * dayMs,
                    isRead = true,
                    readAtEpochMillis = nowMs - 90 * dayMs,
                    isStarred = true,
                    starredAtEpochMillis = nowMs - 90 * dayMs,
                ),
            )
            // Protected: old unread
            add(
                Article(
                    feedId = feedId,
                    remoteId = "unread-old",
                    canonicalLink = "https://room-retention.example.com/unread-old",
                    contentFingerprint = "fp-unread-old",
                    title = "未读永不清理",
                    summary = "未读摘要",
                    bodyHtml = "<p>未读正文</p>",
                    bodyPlainText = "未读正文",
                    fetchedAtEpochMillis = nowMs - 100 * dayMs,
                    effectiveDateEpochMillis = nowMs - 100 * dayMs,
                    isRead = false,
                    readAtEpochMillis = null,
                    isStarred = false,
                ),
            )
        }
        localDataSource.insertArticles(articles)

        // Confirm expired article is indexed in FTS5 before cleanup
        val beforeFts = localDataSource.observePagedSearchResults("过期已读量子").asSnapshot()
        assertEquals(1, beforeFts.size)

        // Run cleanup with DAYS_7: 1 age-expired + 3 overflow beyond 500 = 4 purged
        val purgedCount = repository.runReadArticleRetentionCleanup(ReadRetentionPolicy.DAYS_7)
        assertEquals(4, purgedCount)

        // Remaining articles: 500 recent read + 1 starred + 1 unread = 502
        assertEquals(502, localDataSource.observeTotalCount().first())
        assertEquals(1, localDataSource.observeStarredCount().first())
        assertEquals(1, localDataSource.observeUnreadCount().first())

        // FTS5 row for purged article must be deleted atomically
        val afterFts = localDataSource.observePagedSearchResults("过期已读量子").asSnapshot()
        assertTrue(afterFts.isEmpty())

        // Tombstones created for expired-1 and cap-1..cap-3
        val tombstones = localDataSource.getPurgedArticlesForFeed(feedId)
        assertEquals(4, tombstones.size)
        assertEquals(
            setOf("expired-1", "cap-1", "cap-2", "cap-3"),
            tombstones.mapNotNull { it.remoteId }.toSet(),
        )
    }

    @Test
    fun syncWithRoomTombstones_blocksResurrectionAndReclaimsAbsentTombstonesAfter7Days() = runTest {
        val dayMs = 86_400_000L
        val clock = MutableTestClock(Instant.parse("2026-12-01T00:00:00Z"))
        var currentResponse: FeedFetchResult = FeedFetchResult.Success(
            canonicalUrlAfterPermanentRedirects = "https://room-sync.example.com/feed.xml",
            bytes = rssBytes(
                item("a1", "https://room-sync.example.com/1", "文章一", "正文一"),
                item("a2", "https://room-sync.example.com/2", "文章二", "正文二"),
            ),
            contentTypeCharset = "UTF-8",
            etag = "\"v1\"",
            lastModified = null,
        )
        val repository = createRepository(
            clock = clock,
            feedFetcher = object : FeedFetcher {
                override suspend fun fetch(
                    url: String,
                    etag: String?,
                    lastModified: String?,
                ): FeedFetchResult = currentResponse
            },
        )

        val subscribed = repository.subscribeFeed("https://room-sync.example.com/feed.xml")
            as SubscribeResult.Subscribed
        val feedId = subscribed.feed.id
        localDataSource.getArticleKeysForFeed(feedId).forEach { key ->
            repository.setArticleReadStatus(key.id, isRead = true)
        }

        // Purge both after 8 days
        clock.advanceMillis(8 * dayMs)
        assertEquals(2, repository.runReadArticleRetentionCleanup(ReadRetentionPolicy.DAYS_7))
        assertEquals(0, localDataSource.observeTotalCount().first())

        // Sync returning same items must NOT resurrect either
        val syncBlocked = repository.syncFeed(feedId) as SyncSingleResult.Updated
        assertEquals(0, syncBlocked.insertedCount)
        assertEquals(0, localDataSource.observeTotalCount().first())

        // Advance 7 days; sync now only includes a1 and new a3 (a2 absent)
        clock.advanceMillis(7 * dayMs)
        currentResponse = FeedFetchResult.Success(
            canonicalUrlAfterPermanentRedirects = "https://room-sync.example.com/feed.xml",
            bytes = rssBytes(
                item("a1", "https://room-sync.example.com/1", "文章一", "正文一"),
                item("a3", "https://room-sync.example.com/3", "文章三", "正文三"),
            ),
            contentTypeCharset = "UTF-8",
            etag = "\"v2\"",
            lastModified = null,
        )
        val syncAfter7Days = repository.syncFeed(feedId) as SyncSingleResult.Updated
        assertEquals(1, syncAfter7Days.insertedCount)
        assertEquals(1, localDataSource.observeTotalCount().first())

        // a1 tombstone retained because still in feed; a2 tombstone reclaimed
        val remaining = localDataSource.getPurgedArticlesForFeed(feedId)
        assertEquals(1, remaining.size)
        assertEquals("a1", remaining.single().remoteId)
    }

    private fun createRepository(
        clock: Clock,
        feedFetcher: FeedFetcher = object : FeedFetcher {
            override suspend fun fetch(url: String, etag: String?, lastModified: String?): FeedFetchResult =
                error("Unused")
        },
    ): DefaultFeedRepository {
        val dispatchers = DefaultDispatcherProvider()
        val networkMonitor = object : NetworkMonitor {
            override val status: Flow<NetworkStatus> = MutableStateFlow(NetworkStatus.UNMETERED)
            override fun currentStatus(): NetworkStatus = NetworkStatus.UNMETERED
        }
        val parser = FeedParser(AndroidXmlPullParserFactory())
        val coordinator = SyncCoordinator(
            localDataSource = localDataSource,
            feedFetcher = feedFetcher,
            feedParser = parser,
            networkMonitor = networkMonitor,
            clock = clock,
            dispatcherProvider = dispatchers,
        )
        return DefaultFeedRepository(
            localDataSource = localDataSource,
            syncCoordinator = coordinator,
            discoveryCoordinator = FeedDiscoveryCoordinator(
                localDataSource = localDataSource,
                discoveryFetcher = object : DiscoveryFetcher {
                    override suspend fun fetchResource(url: String, callTimeoutMillis: Long?): DiscoveryFetchResult =
                        error("Unused")

                    override suspend fun probeFaviconExists(url: String, callTimeoutMillis: Long): Boolean =
                        error("Unused")
                },
                feedParser = parser,
                syncCoordinator = coordinator,
                networkMonitor = networkMonitor,
                dispatcherProvider = dispatchers,
            ),
            clock = clock,
        )
    }

    private class MutableTestClock(
        private var current: Instant,
    ) : Clock {
        override fun now(): Instant = current

        fun advanceMillis(deltaMillis: Long) {
            current = current.plusMillis(deltaMillis)
        }
    }

    private fun rssBytes(vararg items: String): ByteArray =
        """
        <rss version="2.0">
          <channel>
            <title>Room墓碑源</title>
            ${items.joinToString("\n")}
          </channel>
        </rss>
        """.trimIndent().toByteArray(Charsets.UTF_8)

    private fun item(
        guid: String,
        link: String,
        title: String,
        body: String,
    ): String =
        """
        <item>
          <guid>$guid</guid>
          <link>$link</link>
          <title>$title</title>
          <description><![CDATA[<p>$body</p>]]></description>
        </item>
        """.trimIndent()
}
