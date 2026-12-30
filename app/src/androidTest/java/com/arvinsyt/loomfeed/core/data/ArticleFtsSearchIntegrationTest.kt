package com.arvinsyt.loomfeed.core.data

import androidx.paging.testing.asSnapshot
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.arvinsyt.loomfeed.core.database.LoomfeedDatabase
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.Folder
import com.arvinsyt.loomfeed.core.model.ReaderQueueSource
import com.arvinsyt.loomfeed.core.model.SearchScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ArticleFtsSearchIntegrationTest {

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
    fun fts5Search_matches1_2_3PlusCjkMixedEnglishPrefixAndEscapesReservedOperators() = runTest {
        val feedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://search.example.com/feed.xml",
                remoteTitle = "开源技术周刊",
                createdAtEpochMillis = 1_000L,
            ),
        )
        localDataSource.insertArticles(
            listOf(
                sampleArticle(
                    feedId = feedId,
                    title = "安卓Kotlin协程离线阅读器实战",
                    author = "林墨",
                    bodyPlainText = "本文详细介绍Room3与FTS5如何在本地实现毫秒级简体中文全文检索，并支持OR与NOT关键字测试。",
                    effectiveDate = 3_000L,
                ),
                sampleArticle(
                    feedId = feedId,
                    title = "纸感书刊排版设计指南",
                    author = "苏禾",
                    bodyPlainText = "探讨浅色纸白与纯黑AMOLED主题的对比度层级。",
                    effectiveDate = 2_000L,
                ),
            ),
        )

        // 1-char CJK
        val oneChar = localDataSource.observePagedSearchResults("墨").asSnapshot()
        assertEquals(listOf("安卓Kotlin协程离线阅读器实战"), oneChar.map { it.article.title })

        // 2-char adjacent CJK phrase (must not match non-adjacent characters)
        val twoChar = localDataSource.observePagedSearchResults("安卓").asSnapshot()
        assertEquals(listOf("安卓Kotlin协程离线阅读器实战"), twoChar.map { it.article.title })
        val reversedPhrase = localDataSource.observePagedSearchResults("卓安").asSnapshot()
        assertTrue("Non-adjacent reversed CJK phrase must not match", reversedPhrase.isEmpty())

        // 3+ char CJK phrase
        val threePlus = localDataSource.observePagedSearchResults("离线阅读器").asSnapshot()
        assertEquals(listOf("安卓Kotlin协程离线阅读器实战"), threePlus.map { it.article.title })

        // Mixed Chinese + English prefix + multi-word AND
        val mixed = localDataSource.observePagedSearchResults("安卓 Kot 简体中文").asSnapshot()
        assertEquals(listOf("安卓Kotlin协程离线阅读器实战"), mixed.map { it.article.title })
        val snippet = mixed.single().snippetHighlighted
        assertFalse("Snippet must not contain pretokenized spaces", snippet.text.contains("简 体"))
        assertTrue(snippet.highlights.any { snippet.text.substring(it.start, it.end) == "简体中文" })

        // Reserved FTS5 operators & punctuation never throw SQLiteException and still match literal words
        val reserved = localDataSource.observePagedSearchResults("OR NOT \"*\" -").asSnapshot()
        assertEquals(listOf("安卓Kotlin协程离线阅读器实战"), reserved.map { it.article.title })

        val onlySymbols = localDataSource.observePagedSearchResults("\"\"\" *** --- ::: ()").asSnapshot()
        assertTrue(onlySymbols.isEmpty())
    }

    @Test
    fun fts5Search_ranksByBm25ColumnWeightsAndBreaksTiesByEffectiveDateDesc() = runTest {
        val keyword = "量子织布"
        val normalFeedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://normal.example.com/feed.xml",
                remoteTitle = "普通技术源",
                createdAtEpochMillis = 1_000L,
            ),
        )
        val matchingFeedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://feedmatch.example.com/feed.xml",
                remoteTitle = keyword,
                createdAtEpochMillis = 1_000L,
            ),
        )

        localDataSource.insertArticles(
            listOf(
                sampleArticle(
                    feedId = normalFeedId,
                    title = "普通标题一",
                    author = "普通作者",
                    bodyPlainText = "正文提及$keyword",
                    effectiveDate = 5_000L,
                ),
                sampleArticle(
                    feedId = normalFeedId,
                    title = "普通标题二",
                    author = keyword,
                    bodyPlainText = "完全无关正文内容",
                    effectiveDate = 4_000L,
                ),
                sampleArticle(
                    feedId = matchingFeedId,
                    title = "普通标题三",
                    author = "普通作者",
                    bodyPlainText = "完全无关正文内容",
                    effectiveDate = 3_000L,
                ),
                sampleArticle(
                    feedId = normalFeedId,
                    title = keyword,
                    author = "普通作者",
                    bodyPlainText = "完全无关正文内容",
                    effectiveDate = 1_000L,
                ),
                sampleArticle(
                    feedId = normalFeedId,
                    title = keyword,
                    author = "普通作者",
                    bodyPlainText = "完全无关正文内容",
                    effectiveDate = 2_000L,
                ),
            ),
        )

        val ranked = localDataSource.observePagedSearchResults(keyword).asSnapshot()
        assertEquals(
            listOf(
                2_000L, // Title match (weight 10.0), newer Effective Date
                1_000L, // Title match (weight 10.0), older Effective Date
                3_000L, // Feed Display Title match (weight 5.0)
                4_000L, // Author match (weight 3.0)
                5_000L, // Body match (weight 1.0)
            ),
            ranked.map { it.article.effectiveDateEpochMillis },
        )

        // Reader queue order matches BM25 + Effective Date ranking
        val queue = localDataSource.getReaderQueue(
            source = ReaderQueueSource.SearchResults(rawQuery = keyword, scope = SearchScope.All),
            anchorArticleId = ranked.first().article.id,
        )
        assertEquals(ranked.map { it.article.id }, queue.map { it.articleId })
    }

    @Test
    fun fts5Sync_staysConsistentAcrossFeedRenameRemoteTitleUpdateSyncEditUnsubscribeAndDetachedReattach() = runTest {
        val folderId = localDataSource.insertFolder(Folder(name = "架构", createdAtEpochMillis = 500L))
        val feedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://sync-fts.example.com/rss.xml",
                siteUrl = "https://sync-fts.example.com",
                remoteTitle = "初始远端源名",
                folderId = folderId,
                createdAtEpochMillis = 1_000L,
            ),
        )
        val ids = localDataSource.insertArticles(
            listOf(
                sampleArticle(
                    feedId = feedId,
                    title = "未收藏文章",
                    bodyPlainText = "待清理普通正文",
                    effectiveDate = 1_000L,
                    isStarred = false,
                ),
                sampleArticle(
                    feedId = feedId,
                    title = "收藏文章原标题",
                    bodyPlainText = "初始收藏正文内容",
                    effectiveDate = 2_000L,
                    isStarred = true,
                ),
            ),
        )

        // 1. Custom Title rename updates article_fts in transaction (old title gone, new title hits)
        assertTrue(localDataSource.updateFeedMetadata(feedId, customTitle = "定制织物源", folderId = folderId))
        assertTrue(localDataSource.observePagedSearchResults("初始远端源名").asSnapshot().isEmpty())
        assertEquals(2, localDataSource.observePagedSearchResults("定制织物源").asSnapshot().size)

        // 2. Sync content update refreshes title & body in article_fts
        localDataSource.updateArticleSyncedContent(
            ArticleSyncedContentUpdate(
                articleId = ids[1],
                remoteId = "guid-收藏文章原标题",
                canonicalLink = "https://example.com/收藏文章原标题",
                contentFingerprint = "fp-new",
                title = "收藏文章更新标题",
                author = "新作者",
                summary = "新摘要",
                bodyHtml = "<p>全新同步正文</p>",
                bodyPlainText = "全新同步正文",
                coverImageUrl = null,
                publishedAtEpochMillis = 2_000L,
                effectiveDateEpochMillis = 2_000L,
                resetReadingProgress = true,
            ),
        )
        assertTrue(localDataSource.observePagedSearchResults("初始收藏正文内容").asSnapshot().isEmpty())
        assertEquals(
            listOf("收藏文章更新标题"),
            localDataSource.observePagedSearchResults("全新同步正文").asSnapshot().map { it.article.title },
        )

        // 3. Clearing Custom Title falls back to Remote Title, and Remote Title update via updateFeed syncs FTS
        assertTrue(localDataSource.updateFeedMetadata(feedId, customTitle = null, folderId = folderId))
        val updatedFeed = localDataSource.getFeedById(feedId)!!
        localDataSource.updateFeed(updatedFeed.copy(remoteTitle = "最新远端名称"))
        assertTrue(localDataSource.observePagedSearchResults("定制织物源").asSnapshot().isEmpty())
        assertEquals(2, localDataSource.observePagedSearchResults("最新远端名称").asSnapshot().size)

        // 4. Scoped search by Folder / Feed / Starred
        assertEquals(
            2,
            localDataSource.observePagedSearchResults("最新远端名称", SearchScope.Folder(folderId)).asSnapshot().size,
        )
        assertEquals(
            1,
            localDataSource.observePagedSearchResults("最新远端名称", SearchScope.Starred).asSnapshot().size,
        )

        // 5. Unsubscribe deletes unstarred FTS row and keeps Detached Article searchable
        assertTrue(localDataSource.unsubscribeFeed(feedId))
        assertEquals(1, localDataSource.observeDetachedArticleCount().first())
        assertTrue(localDataSource.observePagedSearchResults("待清理普通正文").asSnapshot().isEmpty())
        val detachedHits = localDataSource.observePagedSearchResults("最新远端名称").asSnapshot()
        assertEquals(1, detachedHits.size)
        assertTrue(detachedHits.single().article.isDetached)

        // 6. Re-subscribing same Canonical Feed URL with a new Display Title re-attaches & updates FTS in same tx
        val newFeedId = localDataSource.inTransaction {
            val insertedId = localDataSource.insertFeed(
                Feed(
                    canonicalUrl = "https://sync-fts.example.com/rss.xml",
                    siteUrl = "https://sync-fts.example.com",
                    remoteTitle = "重订后全新源名",
                    createdAtEpochMillis = 9_000L,
                ),
            )
            assertEquals(1, localDataSource.reattachDetachedArticles(insertedId, "https://sync-fts.example.com/rss.xml"))
            insertedId
        }
        assertEquals(0, localDataSource.observeDetachedArticleCount().first())
        assertTrue(
            "Old detached origin title must be replaced in FTS after reattach",
            localDataSource.observePagedSearchResults("最新远端名称").asSnapshot().isEmpty(),
        )
        val reattachedHits = localDataSource.observePagedSearchResults("重订后全新源名", SearchScope.Feed(newFeedId)).asSnapshot()
        assertEquals(listOf("收藏文章更新标题"), reattachedHits.map { it.article.title })
        assertFalse(reattachedHits.single().article.isDetached)

        // 7. Unsubscribe again and delete Detached Article removes it from FTS
        assertTrue(localDataSource.unsubscribeFeed(newFeedId))
        assertTrue(localDataSource.deleteDetachedArticle(ids[1]))
        assertTrue(localDataSource.observePagedSearchResults("全新同步正文").asSnapshot().isEmpty())
    }

    @Test
    fun fts5Search_backfillsPreExistingUnindexedV3ArticlesAndHighlightsDiacriticsAndAuthor() = runTest {
        val feedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://legacy-v3.example.com/feed.xml",
                remoteTitle = "历史存量源",
                createdAtEpochMillis = 1_000L,
            ),
        )
        // Insert directly via ArticleDao without writing article_fts (simulates pre-#29 v3 database)
        database.articleDao().insertAll(
            listOf(
                com.arvinsyt.loomfeed.core.database.ArticleEntity(
                    feedId = feedId,
                    contentFingerprint = "fp-legacy",
                    title = "升级前的存量文章",
                    author = "林墨",
                    summary = "摘要",
                    bodyHtml = "<p>Inside Café du Monde.</p>",
                    bodyPlainText = "Inside Café du Monde.",
                    fetchedAt = 2_000L,
                    effectiveDate = 2_000L,
                    isRead = false,
                    isStarred = false,
                    readingProgressBlockIndex = 0,
                    readingProgressBlockOffset = 0f,
                ),
            ),
        )

        val cafeHits = localDataSource.observePagedSearchResults("cafe").asSnapshot()
        assertEquals(listOf("升级前的存量文章"), cafeHits.map { it.article.title })
        val snippet = cafeHits.single().snippetHighlighted
        assertEquals(
            listOf("Café"),
            snippet.highlights.map { snippet.text.substring(it.start, it.end) },
        )

        val authorHits = localDataSource.observePagedSearchResults("林墨").asSnapshot()
        assertEquals(listOf("升级前的存量文章"), authorHits.map { it.article.title })
        val authorHl = authorHits.single().authorHighlighted
        assertEquals(
            listOf("林墨"),
            authorHl!!.highlights.map { authorHl.text.substring(it.start, it.end) },
        )
    }

    private fun sampleArticle(
        feedId: Long,
        title: String,
        bodyPlainText: String,
        effectiveDate: Long,
        author: String? = null,
        isStarred: Boolean = false,
    ): Article = Article(
        feedId = feedId,
        remoteId = "guid-$title-$effectiveDate",
        canonicalLink = "https://example.com/$title-$effectiveDate",
        contentFingerprint = "fp-$title-$effectiveDate",
        title = title,
        author = author,
        summary = "摘要-$title",
        bodyHtml = "<p>$bodyPlainText</p>",
        bodyPlainText = bodyPlainText,
        fetchedAtEpochMillis = effectiveDate + 10L,
        effectiveDateEpochMillis = effectiveDate,
        isRead = false,
        isStarred = isStarred,
        starredAtEpochMillis = if (isStarred) effectiveDate + 20L else null,
    )
}
