package com.arvinsyt.loomfeed.core.data

import androidx.paging.testing.asSnapshot
import androidx.room3.Room
import androidx.sqlite.SQLiteException
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.arvinsyt.loomfeed.core.database.ArticleFtsEntity
import com.arvinsyt.loomfeed.core.database.LoomfeedDatabase
import com.arvinsyt.loomfeed.core.feed.FeedParser
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.ArticleListScope
import com.arvinsyt.loomfeed.core.model.Clock
import com.arvinsyt.loomfeed.core.model.DefaultDispatcherProvider
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.Folder
import com.arvinsyt.loomfeed.core.model.MarkAllAsReadScope
import com.arvinsyt.loomfeed.core.model.NetworkStatus
import com.arvinsyt.loomfeed.core.model.ReaderQueueSource
import com.arvinsyt.loomfeed.core.model.ReadingProgress
import com.arvinsyt.loomfeed.core.model.SubscribeResult
import com.arvinsyt.loomfeed.core.model.SyncSingleResult
import com.arvinsyt.loomfeed.core.network.FeedFetchResult
import com.arvinsyt.loomfeed.core.network.FeedFetcher
import com.arvinsyt.loomfeed.core.network.NetworkMonitor
import com.arvinsyt.loomfeed.di.AndroidXmlPullParserFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import java.time.Instant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomFeedLocalDataSourceTest {

    private lateinit var database: LoomfeedDatabase
    private lateinit var localDataSource: RoomFeedLocalDataSource

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder<LoomfeedDatabase>(context)
            .setDriver(BundledSQLiteDriver())
            .build()
        localDataSource = RoomFeedLocalDataSource(database, pageSize = 2)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun observePagedArticles_ordersByEffectiveDateDescAndFiltersUnreadVsAll() = runTest {
        val feedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://example.com/feed.xml",
                remoteTitle = "远端标题",
                customTitle = "自定义展示名",
                faviconUrl = "https://example.com/favicon.png",
                createdAtEpochMillis = 1_000L,
            ),
        )

        localDataSource.insertArticles(
            listOf(
                sampleArticle(feedId = feedId, title = "最旧未读", effectiveDate = 100L, isRead = false),
                sampleArticle(feedId = feedId, title = "最新已读", effectiveDate = 300L, isRead = true, isStarred = true),
                sampleArticle(feedId = feedId, title = "居中未读", effectiveDate = 200L, isRead = false),
                sampleArticle(feedId = feedId, title = "最新未读", effectiveDate = 400L, isRead = false),
            ),
        )

        assertEquals(1, localDataSource.observeActiveFeedCount().first())
        assertEquals(3, localDataSource.observeUnreadCount().first())
        assertEquals(4, localDataSource.observeTotalCount().first())

        val unreadItems = localDataSource.observePagedArticles(filter = FeedFilter.UNREAD).asSnapshot {
            scrollTo(index = 2)
        }
        assertEquals(listOf("最新未读", "居中未读", "最旧未读"), unreadItems.map { it.title })
        assertTrue(unreadItems.all { !it.isRead && it.feedDisplayTitle == "自定义展示名" })

        val allItems = localDataSource.observePagedArticles(filter = FeedFilter.ALL).asSnapshot {
            scrollTo(index = 3)
        }
        assertEquals(listOf("最新未读", "最新已读", "居中未读", "最旧未读"), allItems.map { it.title })
        assertTrue(allItems[1].isRead)
        assertTrue(allItems[1].isStarred)
    }

    @Test
    fun updateArticleSyncedContent_preservesReadAndStarredStateWhileResettingProgressWhenBodyChanges() = runTest {
        val feedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://example.com/atom.xml",
                remoteTitle = "技术博客",
                createdAtEpochMillis = 1_000L,
            ),
        )

        val insertedId = localDataSource.insertArticles(
            listOf(
                sampleArticle(
                    feedId = feedId,
                    title = "旧标题",
                    effectiveDate = 500L,
                    isRead = true,
                    isStarred = true,
                    remoteId = "old-guid",
                    canonicalLink = "https://example.com/posts/1",
                    bodyHtml = "<p>旧正文</p>",
                    progressBlockIndex = 4,
                    progressBlockOffset = 0.5f,
                ),
            ),
        ).single()

        localDataSource.updateArticleSyncedContent(
            ArticleSyncedContentUpdate(
                articleId = insertedId,
                remoteId = "new-guid",
                canonicalLink = "https://example.com/posts/1",
                contentFingerprint = "fp-updated",
                title = "新标题",
                author = "林墨",
                summary = "新摘要",
                bodyHtml = "<p>新正文</p>",
                bodyPlainText = "新正文",
                coverImageUrl = "https://example.com/cover.jpg",
                publishedAtEpochMillis = 450L,
                effectiveDateEpochMillis = 450L,
                resetReadingProgress = true,
            ),
        )

        val updatedRow = database.articleDao().getById(insertedId)!!
        assertEquals("new-guid", updatedRow.remoteId)
        assertEquals("新标题", updatedRow.title)
        assertEquals("<p>新正文</p>", updatedRow.bodyHtml)
        assertTrue("Read status must survive sync update", updatedRow.isRead)
        assertEquals(900L, updatedRow.readAt)
        assertTrue("Starred status must survive sync update", updatedRow.isStarred)
        assertEquals(950L, updatedRow.starredAt)
        assertEquals(0, updatedRow.readingProgressBlockIndex)
        assertEquals(0f, updatedRow.readingProgressBlockOffset)
        assertFalse(localDataSource.observeUnreadCount().first() > 0)
    }

    @Test
    fun readAndStarredToggles_preserveIndependenceAndSupportSessionRetainedUnreadPaging() = runTest {
        val feedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://example.com/retain.xml",
                remoteTitle = "织物周刊",
                createdAtEpochMillis = 1_000L,
            ),
        )
        val ids = localDataSource.insertArticles(
            listOf(
                sampleArticle(feedId = feedId, title = "文章A", effectiveDate = 300L, isRead = false),
                sampleArticle(feedId = feedId, title = "文章B", effectiveDate = 200L, isRead = false),
                sampleArticle(feedId = feedId, title = "文章C", effectiveDate = 100L, isRead = false),
            ),
        )

        // Toggle Starred on B -> read status stays unread
        assertTrue(localDataSource.setArticleStarredStatus(ids[1], isStarred = true, starredAtEpochMillis = 5_000L))
        var rowB = database.articleDao().getById(ids[1])!!
        assertTrue(rowB.isStarred)
        assertEquals(5_000L, rowB.starredAt)
        assertFalse(rowB.isRead)
        assertNull(rowB.readAt)

        // Mark B read while retaining B in session
        val retainedIds = MutableStateFlow(setOf(ids[1]))
        assertTrue(localDataSource.setArticleReadStatus(ids[1], isRead = true, readAtEpochMillis = 6_000L))
        rowB = database.articleDao().getById(ids[1])!!
        assertTrue(rowB.isRead)
        assertEquals(6_000L, rowB.readAt)
        assertTrue("Starred must survive read toggle", rowB.isStarred)
        assertEquals(5_000L, rowB.starredAt)

        val unreadWithRetained = localDataSource.observePagedArticles(
            filter = FeedFilter.UNREAD,
            retainedReadArticleIds = retainedIds,
        ).asSnapshot {
            scrollTo(index = 2)
        }
        assertEquals(listOf("文章A", "文章B", "文章C"), unreadWithRetained.map { it.title })
        assertTrue(unreadWithRetained[1].isRead)
        assertEquals("https://example.com/文章B", unreadWithRetained[1].canonicalLink)

        // Clearing read status clears readAt while keeping starredAt
        assertTrue(localDataSource.setArticleReadStatus(ids[1], isRead = false, readAtEpochMillis = null))
        rowB = database.articleDao().getById(ids[1])!!
        assertFalse(rowB.isRead)
        assertNull(rowB.readAt)
        assertTrue(rowB.isStarred)
        assertEquals(5_000L, rowB.starredAt)
    }

    @Test
    fun markAllAsRead_honorsAllFolderFeedScopesCutoffAndStarredStateInRoom() = runTest {
        val folderId = localDataSource.insertFolder(
            Folder(name = "分组七", createdAtEpochMillis = 500L),
        )
        val feedFolder1A = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://a.example.com/feed.xml",
                remoteTitle = "分组源A",
                folderId = folderId,
                createdAtEpochMillis = 1_000L,
            ),
        )
        val feedFolder1B = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://b.example.com/feed.xml",
                remoteTitle = "分组源B",
                folderId = folderId,
                createdAtEpochMillis = 1_000L,
            ),
        )
        val feedUnfiled = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://c.example.com/feed.xml",
                remoteTitle = "未分组源C",
                folderId = null,
                createdAtEpochMillis = 1_000L,
            ),
        )

        val ids = localDataSource.insertArticles(
            listOf(
                sampleArticle(feedId = feedFolder1A, title = "A-截点前收藏未读", effectiveDate = 1_000L, fetchedAt = 1_000L, isRead = false, isStarred = true),
                sampleArticle(feedId = feedFolder1A, title = "A-截点后新到", effectiveDate = 1_001L, fetchedAt = 1_001L, isRead = false),
                sampleArticle(feedId = feedFolder1B, title = "B-同分组未读", effectiveDate = 900L, fetchedAt = 900L, isRead = false),
                sampleArticle(feedId = feedUnfiled, title = "C-未分组未读", effectiveDate = 800L, fetchedAt = 800L, isRead = false),
            ),
        )

        // Feed scope
        assertEquals(
            1,
            localDataSource.markAllAsRead(
                scope = MarkAllAsReadScope.Feed(feedFolder1A),
                cutoffEpochMillis = 1_000L,
                readAtEpochMillis = 20_000L,
            ),
        )
        val row0 = database.articleDao().getById(ids[0])!!
        assertTrue(row0.isRead)
        assertEquals(20_000L, row0.readAt)
        assertTrue(row0.isStarred)
        assertEquals(950L, row0.starredAt)
        assertFalse(database.articleDao().getById(ids[1])!!.isRead)

        // Folder scope
        assertEquals(
            1,
            localDataSource.markAllAsRead(
                scope = MarkAllAsReadScope.Folder(folderId),
                cutoffEpochMillis = 1_000L,
                readAtEpochMillis = 21_000L,
            ),
        )
        assertTrue(database.articleDao().getById(ids[2])!!.isRead)
        assertFalse(database.articleDao().getById(ids[3])!!.isRead)

        // All scope
        assertEquals(
            1,
            localDataSource.markAllAsRead(
                scope = MarkAllAsReadScope.All,
                cutoffEpochMillis = 1_000L,
                readAtEpochMillis = 22_000L,
            ),
        )
        assertTrue(database.articleDao().getById(ids[3])!!.isRead)
        assertFalse("Post-cutoff article stays unread", database.articleDao().getById(ids[1])!!.isRead)
    }

    @Test
    fun folderUniquenessAndDeleteRollback_enforcesNormalizedNameAndMovesFeedsToUnfiled() = runTest {
        val techId = localDataSource.insertFolder(Folder(name = "Tech", createdAtEpochMillis = 1_000L))
        try {
            localDataSource.insertFolder(Folder(name = "  tech  ", createdAtEpochMillis = 2_000L))
            fail("Expected UNIQUE constraint violation for case-insensitive duplicate folder name")
        } catch (_: SQLiteException) {
            // expected
        }

        val feedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://tech.example.com/rss.xml",
                remoteTitle = "技术周报",
                folderId = techId,
                createdAtEpochMillis = 1_500L,
            ),
        )
        val articleId = localDataSource.insertArticles(
            listOf(sampleArticle(feedId = feedId, title = "技术文章", effectiveDate = 2_000L, isRead = false)),
        ).single()

        assertTrue(localDataSource.deleteFolder(techId))

        assertNull(localDataSource.getFolderById(techId))
        val movedFeed = localDataSource.getFeedById(feedId)!!
        assertNull("Deleting folder must move feeds back to Unfiled", movedFeed.folderId)
        assertEquals("技术文章", database.articleDao().getById(articleId)!!.title)
    }

    @Test
    fun unsubscribeDetachReattachAndDeleteDetached_preservesStarredSnapshotsAndCleansUnstarred() = runTest {
        val folderId = localDataSource.insertFolder(Folder(name = "设计", createdAtEpochMillis = 500L))
        val feedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://design.example.com/feed.xml",
                siteUrl = "https://design.example.com",
                remoteTitle = "远端设计源",
                customTitle = "我的设计周刊",
                folderId = folderId,
                createdAtEpochMillis = 1_000L,
            ),
        )
        val otherFeedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://other.example.com/feed.xml",
                remoteTitle = "其他源",
                createdAtEpochMillis = 1_000L,
            ),
        )

        val ids = localDataSource.insertArticles(
            listOf(
                sampleArticle(feedId = feedId, title = "未收藏文章", effectiveDate = 1_000L, isRead = false, isStarred = false),
                sampleArticle(
                    feedId = feedId,
                    title = "已收藏文章一",
                    effectiveDate = 2_000L,
                    isRead = false,
                    isStarred = true,
                    starredAt = 5_000L,
                ),
                sampleArticle(
                    feedId = otherFeedId,
                    title = "他源收藏文章",
                    effectiveDate = 1_500L,
                    isRead = true,
                    isStarred = true,
                    starredAt = 6_000L,
                ),
            ),
        )
        database.articleFtsDao().upsert(
            ArticleFtsEntity(
                rowId = ids[0],
                titleTokens = "未 收藏",
                feedTitleTokens = "设计",
                authorTokens = "",
                bodyTokens = "正文",
            ),
        )

        // Unsubscribe feedId -> deletes unstarred article + FTS row, detaches starred with Display Title snapshot
        assertTrue(localDataSource.unsubscribeFeed(feedId))
        assertNull(localDataSource.getFeedById(feedId))
        assertNull("Unstarred article must be deleted on unsubscribe", database.articleDao().getById(ids[0]))
        assertTrue(
            "Unstarred FTS row must be removed",
            database.articleFtsDao().searchRowIds("收藏").isEmpty(),
        )

        val detached = database.articleDao().getById(ids[1])!!
        assertNull(detached.feedId)
        assertEquals("我的设计周刊", detached.originFeedTitle)
        assertEquals("https://design.example.com/feed.xml", detached.originCanonicalUrl)
        assertEquals("https://design.example.com", detached.originSiteUrl)
        assertTrue(detached.isStarred)

        // Starred paging returns newest starredAt first, including Detached Articles
        val starredItems = localDataSource.observePagedStarredArticles().asSnapshot { scrollTo(index = 1) }
        assertEquals(listOf("他源收藏文章", "已收藏文章一"), starredItems.map { it.title })
        assertTrue(starredItems[1].isDetached)
        assertEquals("我的设计周刊", starredItems[1].feedDisplayTitle)

        // Feed tab counts exclude Detached Articles
        assertEquals(0, localDataSource.observeUnreadCount(ArticleListScope.All).first())
        assertEquals(1, localDataSource.observeTotalCount(ArticleListScope.All).first())
        assertEquals(2, localDataSource.observeStarredCount().first())

        // Re-subscribing same canonical URL re-attaches Detached Articles in same transaction
        val newFeedId = localDataSource.inTransaction {
            val inserted = localDataSource.insertFeed(
                Feed(
                    canonicalUrl = "https://design.example.com/feed.xml",
                    siteUrl = "https://design.example.com",
                    remoteTitle = "远端设计源",
                    createdAtEpochMillis = 9_000L,
                ),
            )
            assertEquals(1, localDataSource.reattachDetachedArticles(inserted, "https://design.example.com/feed.xml"))
            inserted
        }
        val reattached = database.articleDao().getById(ids[1])!!
        assertEquals(newFeedId, reattached.feedId)
        assertNull(reattached.originFeedTitle)
        assertNull(reattached.originCanonicalUrl)
        assertNull(reattached.originSiteUrl)
        assertTrue(reattached.isStarred)

        // Unsubscribe again and confirm deleting Detached Article removes it permanently
        assertTrue(localDataSource.unsubscribeFeed(newFeedId))
        assertTrue(localDataSource.deleteDetachedArticle(ids[1]))
        assertNull(database.articleDao().getById(ids[1]))
        // Active starred article is NOT deleted by deleteDetachedArticle
        assertFalse(localDataSource.deleteDetachedArticle(ids[2]))
        assertEquals("他源收藏文章", database.articleDao().getById(ids[2])!!.title)
    }

    @Test
    fun scopedPagingAndDirectoryUnreadCounts_filterByFolderAndFeedAccurately() = runTest {
        val folderA = localDataSource.insertFolder(Folder(name = "开发", createdAtEpochMillis = 100L))
        val feedA = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://a.example.com/rss.xml",
                remoteTitle = "源A",
                customTitle = "自定义源A",
                folderId = folderA,
                createdAtEpochMillis = 200L,
            ),
        )
        val feedB = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://b.example.com/rss.xml",
                remoteTitle = "未分组源B",
                folderId = null,
                createdAtEpochMillis = 200L,
            ),
        )
        localDataSource.insertArticles(
            listOf(
                sampleArticle(feedId = feedA, title = "A未读", effectiveDate = 300L, isRead = false),
                sampleArticle(feedId = feedA, title = "A已读", effectiveDate = 200L, isRead = true),
                sampleArticle(feedId = feedB, title = "B未读", effectiveDate = 400L, isRead = false),
            ),
        )

        val directory = localDataSource.observeFeedsWithUnreadCounts().first()
        assertEquals(2, directory.size)
        val dirById = directory.associateBy { it.feed.id }
        assertEquals(1, dirById.getValue(feedA).unreadCount)
        assertEquals(1, dirById.getValue(feedB).unreadCount)

        assertEquals(1, localDataSource.observeUnreadCount(ArticleListScope.Folder(folderA)).first())
        assertEquals(2, localDataSource.observeTotalCount(ArticleListScope.Folder(folderA)).first())
        assertEquals(1, localDataSource.observeUnreadCount(ArticleListScope.Feed(feedA)).first())
        assertEquals(2, localDataSource.observeTotalCount(ArticleListScope.Feed(feedA)).first())

        val folderAll = localDataSource.observePagedArticles(
            scope = ArticleListScope.Folder(folderA),
            filter = FeedFilter.ALL,
        ).asSnapshot { scrollTo(index = 1) }
        assertEquals(listOf("A未读", "A已读"), folderAll.map { it.title })

        val feedUnread = localDataSource.observePagedArticles(
            scope = ArticleListScope.Feed(feedB),
            filter = FeedFilter.UNREAD,
        ).asSnapshot()
        assertEquals(listOf("B未读"), feedUnread.map { it.title })
    }

    @Test
    fun syncCoordinatorWithRoom_reattachesDetachedArticlesInTransactionWithZeroDuplicatesAcrossSync() = runTest {
        val canonicalUrl = "https://room-sync.example.com/feed.xml"
        val rssPayload = """
            <rss version="2.0">
              <channel>
                <title>真实Room源</title>
                <link>https://room-sync.example.com</link>
                <item>
                  <guid>guid-starred</guid>
                  <title>收藏不重复文章</title>
                  <link>https://room-sync.example.com/posts/starred</link>
                  <description>收藏正文</description>
                </item>
                <item>
                  <guid>guid-regular</guid>
                  <title>普通文章</title>
                  <link>https://room-sync.example.com/posts/regular</link>
                  <description>普通正文</description>
                </item>
              </channel>
            </rss>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val stubFetcher = object : FeedFetcher {
            override suspend fun fetch(url: String, etag: String?, lastModified: String?): FeedFetchResult =
                FeedFetchResult.Success(
                    bytes = rssPayload,
                    contentTypeCharset = "UTF-8",
                    canonicalUrlAfterPermanentRedirects = canonicalUrl,
                    etag = null,
                    lastModified = null,
                )
        }
        val onlineMonitor = object : NetworkMonitor {
            override val status: Flow<NetworkStatus> = MutableStateFlow(NetworkStatus.UNMETERED)
            override fun currentStatus(): NetworkStatus = NetworkStatus.UNMETERED
        }
        val fixedClock = object : Clock {
            override fun now(): Instant = Instant.ofEpochMilli(50_000L)
        }
        val coordinator = SyncCoordinator(
            localDataSource = localDataSource,
            feedFetcher = stubFetcher,
            feedParser = FeedParser(AndroidXmlPullParserFactory()),
            networkMonitor = onlineMonitor,
            clock = fixedClock,
            dispatcherProvider = DefaultDispatcherProvider(),
        )

        val initialSub = coordinator.subscribeFeed(canonicalUrl) as SubscribeResult.Subscribed
        assertEquals(2, initialSub.insertedArticleCount)

        val initialKeys = localDataSource.getArticleKeysForFeed(initialSub.feed.id)
        val starredId = initialKeys.single { it.remoteId == "guid-starred" }.id
        assertTrue(localDataSource.setArticleStarredStatus(starredId, isStarred = true, starredAtEpochMillis = 51_000L))
        assertTrue(localDataSource.setArticleReadStatus(starredId, isRead = true, readAtEpochMillis = 52_000L))

        // Unsubscribe -> detaches starred, deletes unstarred
        assertTrue(localDataSource.unsubscribeFeed(initialSub.feed.id))
        assertEquals(1, localDataSource.observeStarredCount().first())

        // Re-subscribe in real Room 3 -> re-attaches in same transaction, inserts only the 1 missing article
        val resub = coordinator.subscribeFeed(canonicalUrl) as SubscribeResult.Subscribed
        assertEquals(1, resub.insertedArticleCount)
        assertEquals(2, localDataSource.observeTotalCount(ArticleListScope.Feed(resub.feed.id)).first())

        val reattachedRow = database.articleDao().getById(starredId)!!
        assertEquals(resub.feed.id, reattachedRow.feedId)
        assertNull(reattachedRow.originCanonicalUrl)
        assertTrue(reattachedRow.isStarred)
        assertTrue(reattachedRow.isRead)

        // Subsequent Sync on real Room 3 -> 0 inserted, still exactly 2 rows
        val syncResult = coordinator.syncFeed(resub.feed.id) as SyncSingleResult.Updated
        assertEquals(0, syncResult.insertedCount)
        assertEquals(2, localDataSource.observeTotalCount(ArticleListScope.Feed(resub.feed.id)).first())
    }

    @Test
    fun observeReaderArticleAndReaderQueue_workForActiveAndDetachedArticlesInRoom() = runTest {
        val folderId = localDataSource.insertFolder(Folder(name = "深度", createdAtEpochMillis = 100L))
        val feedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://deep.example.com/rss.xml",
                siteUrl = "https://deep.example.com",
                remoteTitle = "深度远端",
                customTitle = "深度自定义",
                folderId = folderId,
                createdAtEpochMillis = 200L,
            ),
        )
        val ids = localDataSource.insertArticles(
            listOf(
                sampleArticle(feedId = feedId, title = "最新文章", effectiveDate = 3_000L, isRead = false),
                sampleArticle(feedId = feedId, title = "中间已读", effectiveDate = 2_000L, isRead = true),
                sampleArticle(feedId = feedId, title = "最早收藏", effectiveDate = 1_000L, isRead = false, isStarred = true, starredAt = 9_000L),
            ),
        )

        val detail = localDataSource.observeReaderArticle(ids[0]).first()!!
        assertEquals("深度自定义", detail.feedDisplayTitle)
        assertEquals("https://deep.example.com", detail.feedSiteUrl)
        assertFalse(detail.isDetached)

        val unreadWithAnchor = localDataSource.getReaderQueue(
            source = ReaderQueueSource.FolderArticles(folderId, FeedFilter.UNREAD),
            anchorArticleId = ids[1],
        )
        assertEquals(listOf(ids[0], ids[1], ids[2]), unreadWithAnchor.map { it.articleId })

        val starredQueue = localDataSource.getReaderQueue(
            source = ReaderQueueSource.StarredArticles,
            anchorArticleId = ids[2],
        )
        assertEquals(listOf("最早收藏"), starredQueue.map { it.title })

        // Unsubscribe -> starred becomes Detached Article and remains observable in reader
        assertTrue(localDataSource.unsubscribeFeed(feedId))
        val detachedDetail = localDataSource.observeReaderArticle(ids[2]).first()!!
        assertTrue(detachedDetail.isDetached)
        assertEquals("深度自定义", detachedDetail.feedDisplayTitle)
        assertEquals("https://deep.example.com", detachedDetail.feedSiteUrl)
    }

    @Test
    fun updateArticleReadingProgress_persistsNormalizesPreservesAcrossUnreadAndClearsOnZeroOrSync() = runTest {
        val feedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://progress-room.example.com/rss.xml",
                remoteTitle = "进度测试源",
                createdAtEpochMillis = 200L,
            ),
        )
        val articleId = localDataSource.insertArticles(
            listOf(
                sampleArticle(
                    feedId = feedId,
                    title = "长文续读测试",
                    effectiveDate = 3_000L,
                    isRead = true,
                ),
            ),
        ).single()

        assertTrue(
            localDataSource.updateArticleReadingProgress(
                articleId = articleId,
                progress = ReadingProgress(blockIndex = 3, blockOffsetFraction = 0.42f),
            ),
        )
        val afterWrite = localDataSource.observeReaderArticle(articleId).first()!!
        assertEquals(3, afterWrite.readingProgress.blockIndex)
        assertEquals(0.42f, afterWrite.readingProgress.blockOffsetFraction, 0.001f)

        // Marking Unread preserves Reading Progress
        assertTrue(localDataSource.setArticleReadStatus(articleId, isRead = false, readAtEpochMillis = null))
        val afterUnread = localDataSource.observeReaderArticle(articleId).first()!!
        assertFalse(afterUnread.isRead)
        assertEquals(3, afterUnread.readingProgress.blockIndex)
        assertEquals(0.42f, afterUnread.readingProgress.blockOffsetFraction, 0.001f)

        // Out-of-range inputs are normalized safely
        assertTrue(
            localDataSource.updateArticleReadingProgress(
                articleId = articleId,
                progress = ReadingProgress(blockIndex = -5, blockOffsetFraction = 2.5f),
            ),
        )
        val normalized = localDataSource.observeReaderArticle(articleId).first()!!
        assertEquals(0, normalized.readingProgress.blockIndex)
        assertEquals(1.0f, normalized.readingProgress.blockOffsetFraction, 0.001f)

        // Clearing to ZERO resets both fields
        assertTrue(localDataSource.updateArticleReadingProgress(articleId, ReadingProgress.ZERO))
        val cleared = localDataSource.observeReaderArticle(articleId).first()!!
        assertEquals(ReadingProgress.ZERO, cleared.readingProgress)

        // Sync body update with resetReadingProgress = true clears saved Reading Progress
        assertTrue(
            localDataSource.updateArticleReadingProgress(
                articleId = articleId,
                progress = ReadingProgress(blockIndex = 4, blockOffsetFraction = 0.75f),
            ),
        )
        localDataSource.updateArticleSyncedContent(
            ArticleSyncedContentUpdate(
                articleId = articleId,
                remoteId = "guid-长文续读测试",
                canonicalLink = "https://example.com/长文续读测试",
                contentFingerprint = "fp-synced-new",
                title = "长文续读测试",
                author = null,
                summary = "更新后的摘要",
                bodyHtml = "<p>更新后的正文</p>",
                bodyPlainText = "更新后的正文",
                coverImageUrl = null,
                publishedAtEpochMillis = 3_000L,
                effectiveDateEpochMillis = 3_000L,
                resetReadingProgress = true,
            ),
        )
        val afterSync = localDataSource.observeReaderArticle(articleId).first()!!
        assertEquals(ReadingProgress.ZERO, afterSync.readingProgress)
    }

    private fun sampleArticle(
        feedId: Long,
        title: String,
        effectiveDate: Long,
        isRead: Boolean,
        isStarred: Boolean = false,
        starredAt: Long? = if (isStarred) 950L else null,
        fetchedAt: Long = effectiveDate + 10L,
        remoteId: String? = "guid-$title",
        canonicalLink: String? = "https://example.com/$title",
        bodyHtml: String = "<p>$title</p>",
        progressBlockIndex: Int = 0,
        progressBlockOffset: Float = 0f,
    ): Article = Article(
        feedId = feedId,
        remoteId = remoteId,
        canonicalLink = canonicalLink,
        contentFingerprint = "fp-$title",
        title = title,
        summary = "摘要-$title",
        bodyHtml = bodyHtml,
        bodyPlainText = title,
        fetchedAtEpochMillis = fetchedAt,
        effectiveDateEpochMillis = effectiveDate,
        isRead = isRead,
        readAtEpochMillis = if (isRead) 900L else null,
        isStarred = isStarred,
        starredAtEpochMillis = starredAt,
        readingProgressBlockIndex = progressBlockIndex,
        readingProgressBlockOffset = progressBlockOffset,
    )
}
