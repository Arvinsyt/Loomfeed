package com.arvinsyt.loomfeed.testing

import androidx.paging.PagingData
import com.arvinsyt.loomfeed.core.data.ArticleSyncedContentUpdate
import com.arvinsyt.loomfeed.core.data.FeedLocalDataSource
import com.arvinsyt.loomfeed.core.data.StoredArticleMatchKey
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedFilter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class InMemoryFeedLocalDataSource : FeedLocalDataSource {

    private val mutex = Mutex()
    private var nextFeedId = 1L
    private var nextArticleId = 1L

    private val feedsFlow = MutableStateFlow<List<Feed>>(emptyList())
    private val articlesFlow = MutableStateFlow<List<Article>>(emptyList())

    override suspend fun <T> inTransaction(block: suspend () -> T): T = block()

    override suspend fun getAllFeeds(): List<Feed> = feedsFlow.value

    override suspend fun getFeedById(feedId: Long): Feed? =
        feedsFlow.value.firstOrNull { it.id == feedId }

    override suspend fun getFeedByCanonicalUrl(canonicalUrl: String): Feed? =
        feedsFlow.value.firstOrNull { it.canonicalUrl == canonicalUrl }

    override suspend fun insertFeed(feed: Feed): Long = mutex.withLock {
        check(feedsFlow.value.none { it.canonicalUrl == feed.canonicalUrl }) {
            "UNIQUE constraint failed: feeds.canonical_url (${feed.canonicalUrl})"
        }
        val assignedId = if (feed.id > 0L) feed.id else nextFeedId++
        feedsFlow.value = feedsFlow.value + feed.copy(id = assignedId)
        assignedId
    }

    override suspend fun updateFeed(feed: Feed) {
        mutex.withLock {
            feedsFlow.value = feedsFlow.value.map { existing ->
                if (existing.id == feed.id) feed else existing
            }
        }
    }

    override suspend fun getArticleKeysForFeed(feedId: Long): List<StoredArticleMatchKey> =
        articlesFlow.value
            .filter { it.feedId == feedId }
            .map { article ->
                StoredArticleMatchKey(
                    id = article.id,
                    remoteId = article.remoteId,
                    canonicalLink = article.canonicalLink,
                    contentFingerprint = article.contentFingerprint,
                    bodyHtml = article.bodyHtml,
                    fetchedAtEpochMillis = article.fetchedAtEpochMillis,
                )
            }

    override suspend fun insertArticles(articles: List<Article>): List<Long> = mutex.withLock {
        val ids = mutableListOf<Long>()
        val inserted = articles.map { article ->
            val assignedId = if (article.id > 0L) article.id else nextArticleId++
            ids += assignedId
            article.copy(id = assignedId)
        }
        articlesFlow.value = articlesFlow.value + inserted
        ids
    }

    override suspend fun updateArticleSyncedContent(update: ArticleSyncedContentUpdate) {
        mutex.withLock {
            articlesFlow.value = articlesFlow.value.map { existing ->
                if (existing.id != update.articleId) {
                    existing
                } else {
                    existing.copy(
                        remoteId = update.remoteId,
                        canonicalLink = update.canonicalLink,
                        contentFingerprint = update.contentFingerprint,
                        title = update.title,
                        author = update.author,
                        summary = update.summary,
                        bodyHtml = update.bodyHtml,
                        bodyPlainText = update.bodyPlainText,
                        coverImageUrl = update.coverImageUrl,
                        publishedAtEpochMillis = update.publishedAtEpochMillis,
                        effectiveDateEpochMillis = update.effectiveDateEpochMillis,
                        readingProgressBlockIndex = if (update.resetReadingProgress) 0 else existing.readingProgressBlockIndex,
                        readingProgressBlockOffset = if (update.resetReadingProgress) 0f else existing.readingProgressBlockOffset,
                    )
                }
            }
        }
    }

    override fun observePagedArticles(filter: FeedFilter): Flow<PagingData<ArticleListItem>> =
        articlesFlow.map { articles ->
            val feedsById = feedsFlow.value.associateBy { it.id }
            val filtered = articles
                .filter { filter == FeedFilter.ALL || !it.isRead }
                .sortedWith(compareByDescending<Article> { it.effectiveDateEpochMillis }.thenByDescending { it.id })
                .map { article ->
                    val feed = article.feedId?.let { feedsById[it] }
                    ArticleListItem(
                        id = article.id,
                        feedId = article.feedId,
                        feedDisplayTitle = feed?.displayTitle ?: article.originFeedTitle.orEmpty(),
                        feedFaviconUrl = feed?.faviconUrl,
                        title = article.title,
                        summary = article.summary,
                        coverImageUrl = article.coverImageUrl,
                        effectiveDateEpochMillis = article.effectiveDateEpochMillis,
                        isRead = article.isRead,
                        isStarred = article.isStarred,
                    )
                }
            PagingData.from(filtered)
        }

    override fun observeUnreadCount(): Flow<Int> =
        articlesFlow.map { articles -> articles.count { !it.isRead } }

    override fun observeTotalCount(): Flow<Int> =
        articlesFlow.map { it.size }

    override fun observeActiveFeedCount(): Flow<Int> =
        feedsFlow.map { it.size }

    fun snapshotArticles(): List<Article> = articlesFlow.value

    suspend fun setUserArticleState(
        articleId: Long,
        isRead: Boolean,
        readAtEpochMillis: Long? = null,
        isStarred: Boolean = false,
        starredAtEpochMillis: Long? = null,
        progressBlockIndex: Int = 0,
        progressBlockOffset: Float = 0f,
    ) {
        mutex.withLock {
            articlesFlow.value = articlesFlow.value.map { article ->
                if (article.id != articleId) {
                    article
                } else {
                    article.copy(
                        isRead = isRead,
                        readAtEpochMillis = readAtEpochMillis,
                        isStarred = isStarred,
                        starredAtEpochMillis = starredAtEpochMillis,
                        readingProgressBlockIndex = progressBlockIndex,
                        readingProgressBlockOffset = progressBlockOffset,
                    )
                }
            }
        }
    }
}
