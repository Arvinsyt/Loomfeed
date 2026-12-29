package com.arvinsyt.loomfeed.core.data

import androidx.paging.testing.asSnapshot
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.arvinsyt.loomfeed.core.database.LoomfeedDatabase
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.MarkAllAsReadScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

        val unreadItems = localDataSource.observePagedArticles(FeedFilter.UNREAD).asSnapshot {
            scrollTo(index = 2)
        }
        assertEquals(listOf("最新未读", "居中未读", "最旧未读"), unreadItems.map { it.title })
        assertTrue(unreadItems.all { !it.isRead && it.feedDisplayTitle == "自定义展示名" })

        val allItems = localDataSource.observePagedArticles(FeedFilter.ALL).asSnapshot {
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

        val unreadWithRetained = localDataSource.observePagedArticles(FeedFilter.UNREAD, retainedIds).asSnapshot {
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
        val feedFolder1A = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://a.example.com/feed.xml",
                remoteTitle = "分组源A",
                folderId = 7L,
                createdAtEpochMillis = 1_000L,
            ),
        )
        val feedFolder1B = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://b.example.com/feed.xml",
                remoteTitle = "分组源B",
                folderId = 7L,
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
                scope = MarkAllAsReadScope.Folder(7L),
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

    private fun sampleArticle(
        feedId: Long,
        title: String,
        effectiveDate: Long,
        isRead: Boolean,
        isStarred: Boolean = false,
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
        starredAtEpochMillis = if (isStarred) 950L else null,
        readingProgressBlockIndex = progressBlockIndex,
        readingProgressBlockOffset = progressBlockOffset,
    )
}
