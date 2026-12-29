package com.arvinsyt.loomfeed.core.data

import androidx.paging.InvalidatingPagingSourceFactory
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import com.arvinsyt.loomfeed.core.database.ArticleCardRow
import com.arvinsyt.loomfeed.core.database.ArticleEntity
import com.arvinsyt.loomfeed.core.database.FeedEntity
import com.arvinsyt.loomfeed.core.database.LoomfeedDatabase
import com.arvinsyt.loomfeed.core.database.StoredArticleKeyRow
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedErrorCode
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.FeedStatus
import com.arvinsyt.loomfeed.core.model.MarkAllAsReadScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

class RoomFeedLocalDataSource(
    private val database: LoomfeedDatabase,
    private val pageSize: Int = DEFAULT_PAGE_SIZE,
) : FeedLocalDataSource {

    private val feedDao = database.feedDao()
    private val articleDao = database.articleDao()

    override suspend fun <T> inTransaction(block: suspend () -> T): T =
        database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                block()
            }
        }

    override suspend fun getAllFeeds(): List<Feed> =
        feedDao.getAll().map { it.toDomain() }

    override suspend fun getFeedById(feedId: Long): Feed? =
        feedDao.getById(feedId)?.toDomain()

    override suspend fun getFeedByCanonicalUrl(canonicalUrl: String): Feed? =
        feedDao.getByCanonicalUrl(canonicalUrl)?.toDomain()

    override suspend fun insertFeed(feed: Feed): Long =
        feedDao.insert(feed.toEntity())

    override suspend fun updateFeed(feed: Feed) {
        feedDao.update(feed.toEntity())
    }

    override suspend fun getArticleKeysForFeed(feedId: Long): List<StoredArticleMatchKey> =
        articleDao.getKeysByFeedId(feedId).map { it.toDomain() }

    override suspend fun insertArticles(articles: List<Article>): List<Long> {
        if (articles.isEmpty()) return emptyList()
        return articleDao.insertAll(articles.map { it.toEntity() })
    }

    override suspend fun updateArticleSyncedContent(update: ArticleSyncedContentUpdate) {
        articleDao.updateSyncedContent(
            articleId = update.articleId,
            remoteId = update.remoteId,
            canonicalLink = update.canonicalLink,
            contentFingerprint = update.contentFingerprint,
            title = update.title,
            author = update.author,
            summary = update.summary,
            bodyHtml = update.bodyHtml,
            bodyPlainText = update.bodyPlainText,
            coverImageUrl = update.coverImageUrl,
            publishedAt = update.publishedAtEpochMillis,
            effectiveDate = update.effectiveDateEpochMillis,
            resetReadingProgress = update.resetReadingProgress,
        )
    }

    override suspend fun setArticleReadStatus(
        articleId: Long,
        isRead: Boolean,
        readAtEpochMillis: Long?,
    ): Boolean = articleDao.updateReadStatus(
        articleId = articleId,
        isRead = isRead,
        readAt = readAtEpochMillis,
    ) > 0

    override suspend fun setArticleStarredStatus(
        articleId: Long,
        isStarred: Boolean,
        starredAtEpochMillis: Long?,
    ): Boolean = articleDao.updateStarredStatus(
        articleId = articleId,
        isStarred = isStarred,
        starredAt = starredAtEpochMillis,
    ) > 0

    override suspend fun markAllAsRead(
        scope: MarkAllAsReadScope,
        cutoffEpochMillis: Long,
        readAtEpochMillis: Long,
    ): Int = when (scope) {
        MarkAllAsReadScope.All -> articleDao.markAllUnreadAsRead(
            cutoffEpochMillis = cutoffEpochMillis,
            readAt = readAtEpochMillis,
        )

        is MarkAllAsReadScope.Folder -> articleDao.markFolderUnreadAsRead(
            folderId = scope.folderId,
            cutoffEpochMillis = cutoffEpochMillis,
            readAt = readAtEpochMillis,
        )

        is MarkAllAsReadScope.Feed -> articleDao.markFeedUnreadAsRead(
            feedId = scope.feedId,
            cutoffEpochMillis = cutoffEpochMillis,
            readAt = readAtEpochMillis,
        )
    }

    override fun observePagedArticles(
        filter: FeedFilter,
        retainedReadArticleIds: StateFlow<Set<Long>>,
    ): Flow<PagingData<ArticleListItem>> {
        val pagingSourceFactory = InvalidatingPagingSourceFactory {
            when (filter) {
                FeedFilter.UNREAD -> {
                    val retained = retainedReadArticleIds.value
                    if (retained.isEmpty()) {
                        articleDao.pagingUnreadArticles()
                    } else {
                        articleDao.pagingUnreadArticlesWithRetained(retained.toList())
                    }
                }

                FeedFilter.ALL -> articleDao.pagingAllArticles()
            }
        }
        return channelFlow {
            val invalidator = if (filter == FeedFilter.UNREAD) {
                launch {
                    retainedReadArticleIds.drop(1).collect {
                        pagingSourceFactory.invalidate()
                    }
                }
            } else {
                null
            }
            try {
                Pager(
                    config = PagingConfig(
                        pageSize = pageSize,
                        prefetchDistance = pageSize / 2,
                        enablePlaceholders = false,
                    ),
                    pagingSourceFactory = pagingSourceFactory,
                ).flow.collect { pagingData ->
                    send(pagingData.map { row -> row.toDomain() })
                }
            } finally {
                invalidator?.cancel()
            }
        }
    }

    override fun observeUnreadCount(): Flow<Int> = articleDao.observeUnreadCount()

    override fun observeTotalCount(): Flow<Int> = articleDao.observeTotalCount()

    override fun observeActiveFeedCount(): Flow<Int> = feedDao.observeCount()

    private companion object {
        const val DEFAULT_PAGE_SIZE = 30
    }
}

private fun FeedEntity.toDomain(): Feed = Feed(
    id = id,
    canonicalUrl = canonicalUrl,
    siteUrl = siteUrl,
    remoteTitle = remoteTitle,
    customTitle = customTitle,
    folderId = folderId,
    faviconUrl = faviconUrl,
    etag = etag,
    lastModified = lastModified,
    status = runCatching { FeedStatus.valueOf(feedStatus) }.getOrDefault(FeedStatus.HEALTHY),
    consecutiveFailures = consecutiveFailures,
    lastErrorCode = lastErrorCode?.let { raw -> runCatching { FeedErrorCode.valueOf(raw) }.getOrNull() },
    lastErrorSummary = lastErrorSummary,
    lastErrorDetail = lastErrorDetail,
    backoffUntilEpochMillis = backoffUntil,
    lastSyncedAtEpochMillis = lastSyncedAt,
    lastSuccessSyncAtEpochMillis = lastSuccessSyncAt,
    createdAtEpochMillis = createdAt,
)

private fun Feed.toEntity(): FeedEntity = FeedEntity(
    id = id,
    canonicalUrl = canonicalUrl,
    siteUrl = siteUrl,
    remoteTitle = remoteTitle,
    customTitle = customTitle,
    folderId = folderId,
    faviconUrl = faviconUrl,
    etag = etag,
    lastModified = lastModified,
    feedStatus = status.name,
    consecutiveFailures = consecutiveFailures,
    lastErrorCode = lastErrorCode?.name,
    lastErrorSummary = lastErrorSummary,
    lastErrorDetail = lastErrorDetail,
    backoffUntil = backoffUntilEpochMillis,
    lastSyncedAt = lastSyncedAtEpochMillis,
    lastSuccessSyncAt = lastSuccessSyncAtEpochMillis,
    createdAt = createdAtEpochMillis,
)

private fun Article.toEntity(): ArticleEntity = ArticleEntity(
    id = id,
    feedId = feedId,
    originFeedTitle = originFeedTitle,
    originCanonicalUrl = originCanonicalUrl,
    originSiteUrl = originSiteUrl,
    remoteId = remoteId,
    canonicalLink = canonicalLink,
    contentFingerprint = contentFingerprint,
    title = title,
    author = author,
    summary = summary,
    bodyHtml = bodyHtml,
    bodyPlainText = bodyPlainText,
    coverImageUrl = coverImageUrl,
    publishedAt = publishedAtEpochMillis,
    fetchedAt = fetchedAtEpochMillis,
    effectiveDate = effectiveDateEpochMillis,
    isRead = isRead,
    readAt = readAtEpochMillis,
    isStarred = isStarred,
    starredAt = starredAtEpochMillis,
    readingProgressBlockIndex = readingProgressBlockIndex,
    readingProgressBlockOffset = readingProgressBlockOffset,
)

private fun StoredArticleKeyRow.toDomain(): StoredArticleMatchKey = StoredArticleMatchKey(
    id = id,
    remoteId = remoteId,
    canonicalLink = canonicalLink,
    contentFingerprint = contentFingerprint,
    bodyHtml = bodyHtml,
    fetchedAtEpochMillis = fetchedAt,
)

private fun ArticleCardRow.toDomain(): ArticleListItem = ArticleListItem(
    id = id,
    feedId = feedId,
    feedDisplayTitle = feedDisplayTitle,
    feedFaviconUrl = feedFaviconUrl,
    canonicalLink = canonicalLink,
    title = title,
    summary = summary,
    coverImageUrl = coverImageUrl,
    effectiveDateEpochMillis = effectiveDate,
    isRead = isRead,
    isStarred = isStarred,
)
