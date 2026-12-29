package com.arvinsyt.loomfeed.testing

import androidx.paging.InvalidatingPagingSourceFactory
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.arvinsyt.loomfeed.core.data.ArticleSyncedContentUpdate
import com.arvinsyt.loomfeed.core.data.FeedLocalDataSource
import com.arvinsyt.loomfeed.core.data.StoredArticleMatchKey
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.MarkAllAsReadScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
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

    override suspend fun setArticleReadStatus(
        articleId: Long,
        isRead: Boolean,
        readAtEpochMillis: Long?,
    ): Boolean = mutex.withLock {
        var updated = false
        articlesFlow.value = articlesFlow.value.map { existing ->
            if (existing.id != articleId) {
                existing
            } else {
                updated = true
                existing.copy(
                    isRead = isRead,
                    readAtEpochMillis = readAtEpochMillis,
                )
            }
        }
        updated
    }

    override suspend fun setArticleStarredStatus(
        articleId: Long,
        isStarred: Boolean,
        starredAtEpochMillis: Long?,
    ): Boolean = mutex.withLock {
        var updated = false
        articlesFlow.value = articlesFlow.value.map { existing ->
            if (existing.id != articleId) {
                existing
            } else {
                updated = true
                existing.copy(
                    isStarred = isStarred,
                    starredAtEpochMillis = starredAtEpochMillis,
                )
            }
        }
        updated
    }

    override suspend fun markAllAsRead(
        scope: MarkAllAsReadScope,
        cutoffEpochMillis: Long,
        readAtEpochMillis: Long,
    ): Int = mutex.withLock {
        val folderFeedIds: Set<Long>? = when (scope) {
            is MarkAllAsReadScope.Folder -> feedsFlow.value
                .filter { it.folderId == scope.folderId }
                .map { it.id }
                .toSet()

            else -> null
        }
        var count = 0
        articlesFlow.value = articlesFlow.value.map { existing ->
            val matchesScope = when (scope) {
                MarkAllAsReadScope.All -> true
                is MarkAllAsReadScope.Feed -> existing.feedId == scope.feedId
                is MarkAllAsReadScope.Folder -> existing.feedId != null && existing.feedId in folderFeedIds.orEmpty()
            }
            if (matchesScope && !existing.isRead && existing.fetchedAtEpochMillis <= cutoffEpochMillis) {
                count += 1
                existing.copy(
                    isRead = true,
                    readAtEpochMillis = readAtEpochMillis,
                )
            } else {
                existing
            }
        }
        count
    }

    override fun observePagedArticles(
        filter: FeedFilter,
        retainedReadArticleIds: StateFlow<Set<Long>>,
    ): Flow<PagingData<ArticleListItem>> {
        val pagingSourceFactory = InvalidatingPagingSourceFactory {
            val snapshot = buildArticleListItems(filter, retainedReadArticleIds.value)
            InMemoryListPagingSource(snapshot)
        }
        return channelFlow {
            val invalidator = launch {
                combine(
                    articlesFlow,
                    feedsFlow,
                    retainedReadArticleIds,
                ) { _, _, _ -> Unit }
                    .drop(1)
                    .collect {
                        pagingSourceFactory.invalidate()
                    }
            }
            try {
                Pager(
                    config = PagingConfig(
                        pageSize = 30,
                        enablePlaceholders = false,
                    ),
                    pagingSourceFactory = pagingSourceFactory,
                ).flow.collect { pagingData ->
                    send(pagingData)
                }
            } finally {
                invalidator.cancel()
            }
        }
    }

    private fun buildArticleListItems(
        filter: FeedFilter,
        retainedReadArticleIds: Set<Long>,
    ): List<ArticleListItem> {
        val feedsById = feedsFlow.value.associateBy { it.id }
        return articlesFlow.value
            .filter { filter == FeedFilter.ALL || !it.isRead || it.id in retainedReadArticleIds }
            .sortedWith(compareByDescending<Article> { it.effectiveDateEpochMillis }.thenByDescending { it.id })
            .map { article ->
                val feed = article.feedId?.let { feedsById[it] }
                ArticleListItem(
                    id = article.id,
                    feedId = article.feedId,
                    feedDisplayTitle = feed?.displayTitle ?: article.originFeedTitle.orEmpty(),
                    feedFaviconUrl = feed?.faviconUrl,
                    canonicalLink = article.canonicalLink,
                    title = article.title,
                    summary = article.summary,
                    coverImageUrl = article.coverImageUrl,
                    effectiveDateEpochMillis = article.effectiveDateEpochMillis,
                    isRead = article.isRead,
                    isStarred = article.isStarred,
                )
            }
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

private class InMemoryListPagingSource(
    private val items: List<ArticleListItem>,
) : PagingSource<Int, ArticleListItem>() {
    override fun getRefreshKey(state: PagingState<Int, ArticleListItem>): Int? = null

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, ArticleListItem> =
        LoadResult.Page(
            data = items,
            prevKey = null,
            nextKey = null,
        )
}
