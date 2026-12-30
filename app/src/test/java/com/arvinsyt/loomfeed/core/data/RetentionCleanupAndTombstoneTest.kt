package com.arvinsyt.loomfeed.core.data

import com.arvinsyt.loomfeed.core.feed.FeedParser
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.NetworkStatus
import com.arvinsyt.loomfeed.core.model.ReadRetentionPolicy
import com.arvinsyt.loomfeed.core.model.SubscribeResult
import com.arvinsyt.loomfeed.core.model.SyncSingleResult
import com.arvinsyt.loomfeed.core.network.DiscoveryFetchResult
import com.arvinsyt.loomfeed.core.network.DiscoveryFetcher
import com.arvinsyt.loomfeed.core.network.FeedFetchResult
import com.arvinsyt.loomfeed.core.network.FeedFetcher
import com.arvinsyt.loomfeed.testing.FakeClock
import com.arvinsyt.loomfeed.testing.FakeNetworkMonitor
import com.arvinsyt.loomfeed.testing.InMemoryFeedLocalDataSource
import com.arvinsyt.loomfeed.testing.KxmlPullParserFactory
import com.arvinsyt.loomfeed.testing.TestDispatcherProvider
import com.arvinsyt.loomfeed.testing.sampleArticle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class RetentionCleanupAndTombstoneTest {

    @Test
    fun cleanup_purgesOnlyReadUnstarredPastRetentionDaysAndPreservesStarredAndUnread() = runTest {
        val now = Instant.parse("2026-12-30T12:00:00Z")
        val clock = FakeClock(now)
        val local = InMemoryFeedLocalDataSource()
        val repository = createRepository(local, clock, StandardTestDispatcher(testScheduler))

        val feedId = local.insertFeed(
            Feed(
                canonicalUrl = "https://retention.example.com/feed.xml",
                remoteTitle = "留存测试源",
                createdAtEpochMillis = 1_000L,
            ),
        )
        val nowMs = now.toEpochMilli()
        val dayMs = 86_400_000L

        local.insertArticles(
            listOf(
                sampleArticle(
                    feedId = feedId,
                    title = "过期已读未收藏",
                    effectiveDate = nowMs - 40 * dayMs,
                    isRead = true,
                    readAt = nowMs - 30 * dayMs,
                    isStarred = false,
                ),
                sampleArticle(
                    feedId = feedId,
                    title = "未过期已读未收藏",
                    effectiveDate = nowMs - 40 * dayMs,
                    isRead = true,
                    readAt = nowMs - 30 * dayMs + 1L,
                    isStarred = false,
                ),
                sampleArticle(
                    feedId = feedId,
                    title = "过期已读但已收藏",
                    effectiveDate = nowMs - 90 * dayMs,
                    isRead = true,
                    readAt = nowMs - 60 * dayMs,
                    isStarred = true,
                    starredAt = nowMs - 60 * dayMs,
                ),
                sampleArticle(
                    feedId = feedId,
                    title = "很久以前的未读文章",
                    effectiveDate = nowMs - 120 * dayMs,
                    isRead = false,
                    readAt = null,
                    isStarred = false,
                ),
                Article(
                    feedId = null,
                    originFeedTitle = "旧源",
                    originCanonicalUrl = "https://old.example.com/feed.xml",
                    contentFingerprint = "fp-detached",
                    title = "脱钩已读收藏文章",
                    summary = "摘要",
                    bodyHtml = "<p>正文</p>",
                    bodyPlainText = "正文",
                    fetchedAtEpochMillis = nowMs - 100 * dayMs,
                    effectiveDateEpochMillis = nowMs - 100 * dayMs,
                    isRead = true,
                    readAtEpochMillis = nowMs - 90 * dayMs,
                    isStarred = true,
                    starredAtEpochMillis = nowMs - 90 * dayMs,
                ),
            ),
        )

        val purged = repository.runReadArticleRetentionCleanup(ReadRetentionPolicy.DAYS_30)

        assertEquals(1, purged)
        assertEquals(3, local.observeTotalCount().first())
        assertEquals(1, local.observeUnreadCount().first())
        assertEquals(2, local.observeStarredCount().first())
        assertEquals(1, local.observeDetachedArticleCount().first())

        val tombstones = local.getPurgedArticlesForFeed(feedId)
        assertEquals(1, tombstones.size)
        assertEquals("guid-过期已读未收藏", tombstones.single().remoteId)
        assertEquals(nowMs, tombstones.single().purgedAtEpochMillis)
    }

    @Test
    fun cleanup_enforces500ReadUnstarredCapPerFeedEvenUnderNeverPolicy() = runTest {
        val now = Instant.parse("2026-12-30T12:00:00Z")
        val clock = FakeClock(now)
        val local = InMemoryFeedLocalDataSource()
        val repository = createRepository(local, clock, StandardTestDispatcher(testScheduler))

        val feedId = local.insertFeed(
            Feed(
                canonicalUrl = "https://cap.example.com/feed.xml",
                remoteTitle = "高频源",
                createdAtEpochMillis = 1_000L,
            ),
        )
        val nowMs = now.toEpochMilli()

        val readArticles = (1..505).map { idx ->
            sampleArticle(
                feedId = feedId,
                title = "已读文章-$idx",
                fetchedAt = nowMs - 10_000L + idx,
                effectiveDate = nowMs - 10_000L + idx,
                isRead = true,
                readAt = nowMs - 1_000L + idx,
                isStarred = false,
            )
        }
        val extraProtected = listOf(
            sampleArticle(
                feedId = feedId,
                title = "额外未读",
                effectiveDate = nowMs - 50_000L,
                isRead = false,
            ),
            sampleArticle(
                feedId = feedId,
                title = "额外收藏",
                effectiveDate = nowMs - 50_000L,
                isRead = true,
                readAt = nowMs - 50_000L,
                isStarred = true,
                starredAt = nowMs - 50_000L,
            ),
        )
        local.insertArticles(readArticles + extraProtected)

        val purged = repository.runReadArticleRetentionCleanup(ReadRetentionPolicy.NEVER)

        assertEquals(5, purged)
        assertEquals(502, local.observeTotalCount().first())
        assertEquals(1, local.observeUnreadCount().first())
        assertEquals(1, local.observeStarredCount().first())

        val tombstones = local.getPurgedArticlesForFeed(feedId)
        assertEquals(5, tombstones.size)
        assertEquals(
            (1..5).map { "guid-已读文章-$it" }.toSet(),
            tombstones.mapNotNull { it.remoteId }.toSet(),
        )
    }

    @Test
    fun sync_skipsTombstonedArticlesByRemoteIdLinkOrFingerprintAndReclaimsExpiredUnseenAfter7Days() = runTest {
        val dayMs = 86_400_000L
        val t0 = Instant.parse("2026-12-01T00:00:00Z")
        val clock = FakeClock(t0)
        val local = InMemoryFeedLocalDataSource()
        var currentResponse: FeedFetchResult = FeedFetchResult.Success(
            canonicalUrlAfterPermanentRedirects = "https://tombstone.example.com/feed.xml",
            bytes = rssBytes(
                item(guid = "id-1", link = "https://tombstone.example.com/1", title = "第一篇", body = "第一篇正文"),
                item(guid = "id-2", link = "https://tombstone.example.com/2", title = "第二篇", body = "第二篇正文"),
                item(guid = null, link = null, title = "无链接指纹篇", body = "纯指纹匹配正文"),
            ),
            contentTypeCharset = "UTF-8",
            etag = "\"v1\"",
            lastModified = null,
        )
        val repository = createRepository(
            local = local,
            clock = clock,
            dispatcher = StandardTestDispatcher(testScheduler),
            feedFetcher = object : FeedFetcher {
                override suspend fun fetch(
                    url: String,
                    etag: String?,
                    lastModified: String?,
                ): FeedFetchResult = currentResponse
            },
        )

        val subscribed = repository.subscribeFeed("https://tombstone.example.com/feed.xml")
            as SubscribeResult.Subscribed
        val feedId = subscribed.feed.id
        assertEquals(3, subscribed.insertedArticleCount)

        // Mark all 3 articles read at t0
        local.getArticleKeysForFeed(feedId).forEach { key ->
            repository.setArticleReadStatus(key.id, isRead = true)
        }

        // Advance 8 days and purge with DAYS_7 -> all 3 become tombstones at t0 + 8d
        clock.advanceByMillis(8 * dayMs)
        assertEquals(3, repository.runReadArticleRetentionCleanup(ReadRetentionPolicy.DAYS_7))
        assertEquals(0, local.observeTotalCount().first())
        assertEquals(3, local.getPurgedArticlesForFeed(feedId).size)

        // Next sync returns:
        // - id-1 matched by remoteId
        // - id-2 matched by canonicalLink (guid changed)
        // - fingerprint-only item matched by contentFingerprint (no guid, no link)
        // - id-4 brand new article
        currentResponse = FeedFetchResult.Success(
            canonicalUrlAfterPermanentRedirects = "https://tombstone.example.com/feed.xml",
            bytes = rssBytes(
                item(guid = "id-1", link = "https://tombstone.example.com/1-moved", title = "第一篇改标题", body = "第一篇新内容"),
                item(guid = "id-2-new-guid", link = "https://tombstone.example.com/2", title = "第二篇改GUID", body = "第二篇新内容"),
                item(guid = null, link = null, title = "无链接指纹篇", body = "纯指纹匹配正文"),
                item(guid = "id-4", link = "https://tombstone.example.com/4", title = "全新第四篇", body = "全新内容"),
            ),
            contentTypeCharset = "UTF-8",
            etag = "\"v2\"",
            lastModified = null,
        )
        val syncDay8 = repository.syncFeed(feedId) as SyncSingleResult.Updated
        assertEquals(1, syncDay8.insertedCount)
        assertEquals(1, local.observeTotalCount().first())
        assertEquals(3, local.getPurgedArticlesForFeed(feedId).size)

        // Advance 7 days (total 7 days since purge). First hit 304 -> tombstones must NOT be reclaimed!
        clock.advanceByMillis(7 * dayMs)
        currentResponse = FeedFetchResult.NotModified(
            canonicalUrlAfterPermanentRedirects = "https://tombstone.example.com/feed.xml",
            etag = "\"v2\"",
            lastModified = null,
        )
        assertTrue(repository.syncFeed(feedId) is SyncSingleResult.NotModified)
        assertEquals(3, local.getPurgedArticlesForFeed(feedId).size)

        // Non-304 sync with empty feed -> tombstones must NOT be reclaimed!
        currentResponse = FeedFetchResult.Success(
            canonicalUrlAfterPermanentRedirects = "https://tombstone.example.com/feed.xml",
            bytes = rssBytes(),
            contentTypeCharset = "UTF-8",
            etag = "\"v2-empty\"",
            lastModified = null,
        )
        repository.syncFeed(feedId)
        assertEquals(3, local.getPurgedArticlesForFeed(feedId).size)

        // Non-304 sync with non-empty items where id-1 still appears, id-2 & fingerprint item are gone:
        // -> id-1 tombstone stays (still seen), the other two tombstones are reclaimed (>= 7 days & unseen)
        currentResponse = FeedFetchResult.Success(
            canonicalUrlAfterPermanentRedirects = "https://tombstone.example.com/feed.xml",
            bytes = rssBytes(
                item(guid = "id-1", link = "https://tombstone.example.com/1-moved", title = "第一篇改标题", body = "第一篇新内容"),
                item(guid = "id-4", link = "https://tombstone.example.com/4", title = "全新第四篇", body = "全新内容"),
            ),
            contentTypeCharset = "UTF-8",
            etag = "\"v3\"",
            lastModified = null,
        )
        val syncDay15 = repository.syncFeed(feedId) as SyncSingleResult.Updated
        assertEquals(0, syncDay15.insertedCount)
        val remainingTombstones = local.getPurgedArticlesForFeed(feedId)
        assertEquals(1, remainingTombstones.size)
        assertEquals("id-1", remainingTombstones.single().remoteId)

        // Unsubscribing the feed cascades tombstone deletion
        assertTrue(repository.unsubscribeFeed(feedId))
        assertTrue(local.getPurgedArticlesForFeed(feedId).isEmpty())
    }

    @Test
    fun syncAllFeeds_recordsGlobalSyncTimestampOnlyWhenAtLeastOneFeedSynced() = runTest {
        val clock = FakeClock(Instant.parse("2026-12-30T08:00:00Z"))
        val local = InMemoryFeedLocalDataSource()
        var fetchResponse: FeedFetchResult = FeedFetchResult.HttpError(500, "Server Error")
        var globalSyncRecordedCount = 0
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dispatchers = TestDispatcherProvider(dispatcher)
        val networkMonitor = FakeNetworkMonitor(NetworkStatus.UNMETERED)
        val parser = FeedParser(KxmlPullParserFactory())
        val coordinator = SyncCoordinator(
            localDataSource = local,
            feedFetcher = object : FeedFetcher {
                override suspend fun fetch(url: String, etag: String?, lastModified: String?): FeedFetchResult =
                    fetchResponse
            },
            feedParser = parser,
            networkMonitor = networkMonitor,
            clock = clock,
            dispatcherProvider = dispatchers,
        )
        val repository = DefaultFeedRepository(
            localDataSource = local,
            syncCoordinator = coordinator,
            discoveryCoordinator = FeedDiscoveryCoordinator(
                localDataSource = local,
                discoveryFetcher = UnusedDiscoveryFetcher,
                feedParser = parser,
                syncCoordinator = coordinator,
                networkMonitor = networkMonitor,
                dispatcherProvider = dispatchers,
            ),
            clock = clock,
            onGlobalSyncCompleted = { globalSyncRecordedCount += 1 },
        )

        // 0 feeds -> must not stamp lastGlobalSyncAt
        repository.syncAllFeeds()
        assertEquals(0, globalSyncRecordedCount)

        // 1 feed that fails -> must not stamp lastGlobalSyncAt
        local.insertFeed(
            Feed(
                canonicalUrl = "https://global-sync.example.com/feed.xml",
                remoteTitle = "测试源",
                createdAtEpochMillis = 1_000L,
            ),
        )
        repository.syncAllFeeds()
        assertEquals(0, globalSyncRecordedCount)

        // 1 feed succeeds (304) -> stamps lastGlobalSyncAt
        fetchResponse = FeedFetchResult.NotModified(
            canonicalUrlAfterPermanentRedirects = "https://global-sync.example.com/feed.xml",
            etag = "\"v1\"",
            lastModified = null,
        )
        repository.syncAllFeeds()
        assertEquals(1, globalSyncRecordedCount)
    }

    private fun createRepository(
        local: InMemoryFeedLocalDataSource,
        clock: FakeClock,
        dispatcher: TestDispatcher,
        feedFetcher: FeedFetcher = UnusedFeedFetcher,
    ): DefaultFeedRepository {
        val dispatchers = TestDispatcherProvider(dispatcher)
        val networkMonitor = FakeNetworkMonitor(NetworkStatus.UNMETERED)
        val parser = FeedParser(KxmlPullParserFactory())
        val coordinator = SyncCoordinator(
            localDataSource = local,
            feedFetcher = feedFetcher,
            feedParser = parser,
            networkMonitor = networkMonitor,
            clock = clock,
            dispatcherProvider = dispatchers,
        )
        return DefaultFeedRepository(
            localDataSource = local,
            syncCoordinator = coordinator,
            discoveryCoordinator = FeedDiscoveryCoordinator(
                localDataSource = local,
                discoveryFetcher = UnusedDiscoveryFetcher,
                feedParser = parser,
                syncCoordinator = coordinator,
                networkMonitor = networkMonitor,
                dispatcherProvider = dispatchers,
            ),
            clock = clock,
        )
    }

    private object UnusedFeedFetcher : FeedFetcher {
        override suspend fun fetch(
            url: String,
            etag: String?,
            lastModified: String?,
        ): FeedFetchResult = error("Unused")
    }

    private object UnusedDiscoveryFetcher : DiscoveryFetcher {
        override suspend fun fetchResource(
            url: String,
            callTimeoutMillis: Long?,
        ): DiscoveryFetchResult = error("Unused")

        override suspend fun probeFaviconExists(
            url: String,
            callTimeoutMillis: Long,
        ): Boolean = error("Unused")
    }

    private fun rssBytes(vararg items: String): ByteArray =
        """
        <rss version="2.0">
          <channel>
            <title>墓碑源</title>
            ${items.joinToString("\n")}
          </channel>
        </rss>
        """.trimIndent().toByteArray(Charsets.UTF_8)

    private fun item(
        guid: String?,
        link: String?,
        title: String,
        body: String,
    ): String = buildString {
        appendLine("<item>")
        if (guid != null) appendLine("  <guid>$guid</guid>")
        if (link != null) appendLine("  <link>$link</link>")
        appendLine("  <title>$title</title>")
        appendLine("  <description><![CDATA[<p>$body</p>]]></description>")
        append("</item>")
    }
}
