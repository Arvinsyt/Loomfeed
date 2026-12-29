package com.arvinsyt.loomfeed.core.data

import androidx.paging.InvalidatingPagingSourceFactory
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import com.arvinsyt.loomfeed.core.database.ArticleCardRow
import com.arvinsyt.loomfeed.core.database.ArticleDetailRow
import com.arvinsyt.loomfeed.core.database.ArticleEntity
import com.arvinsyt.loomfeed.core.database.FeedEntity
import com.arvinsyt.loomfeed.core.database.FeedWithUnreadCountRow
import com.arvinsyt.loomfeed.core.database.FolderEntity
import com.arvinsyt.loomfeed.core.database.LoomfeedDatabase
import com.arvinsyt.loomfeed.core.database.ReaderQueueItemRow
import com.arvinsyt.loomfeed.core.database.StoredArticleKeyRow
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.ArticleListScope
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedDirectoryItem
import com.arvinsyt.loomfeed.core.model.FeedErrorCode
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.FeedStatus
import com.arvinsyt.loomfeed.core.model.Folder
import com.arvinsyt.loomfeed.core.model.MarkAllAsReadScope
import com.arvinsyt.loomfeed.core.model.ReaderArticle
import com.arvinsyt.loomfeed.core.model.ReaderQueueItem
import com.arvinsyt.loomfeed.core.model.ReaderQueueSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class RoomFeedLocalDataSource(
    private val database: LoomfeedDatabase,
    private val pageSize: Int = DEFAULT_PAGE_SIZE,
) : FeedLocalDataSource {

    private val folderDao = database.folderDao()
    private val feedDao = database.feedDao()
    private val articleDao = database.articleDao()
    private val articleFtsDao = database.articleFtsDao()

    override suspend fun <T> inTransaction(block: suspend () -> T): T =
        database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                block()
            }
        }

    override fun observeFolders(): Flow<List<Folder>> =
        folderDao.observeAll().map { entities -> entities.map { it.toDomain() } }

    override fun observeFolder(folderId: Long): Flow<Folder?> =
        folderDao.observeById(folderId).map { it?.toDomain() }

    override suspend fun getFolderById(folderId: Long): Folder? =
        folderDao.getById(folderId)?.toDomain()

    override suspend fun getFolderByNormalizedName(normalizedName: String): Folder? =
        folderDao.getByNormalizedName(normalizedName)?.toDomain()

    override suspend fun insertFolder(folder: Folder): Long =
        folderDao.insert(folder.toEntity())

    override suspend fun updateFolderName(
        folderId: Long,
        name: String,
        normalizedName: String,
    ): Boolean = folderDao.updateName(
        folderId = folderId,
        name = name,
        normalizedName = normalizedName,
    ) > 0

    override suspend fun deleteFolder(folderId: Long): Boolean =
        folderDao.deleteById(folderId) > 0

    override suspend fun getAllFeeds(): List<Feed> =
        feedDao.getAll().map { it.toDomain() }

    override suspend fun getFeedsByFolderId(folderId: Long): List<Feed> =
        feedDao.getByFolderId(folderId).map { it.toDomain() }

    override suspend fun getFeedById(feedId: Long): Feed? =
        feedDao.getById(feedId)?.toDomain()

    override fun observeFeed(feedId: Long): Flow<Feed?> =
        feedDao.observeById(feedId).map { it?.toDomain() }

    override suspend fun getFeedByCanonicalUrl(canonicalUrl: String): Feed? =
        feedDao.getByCanonicalUrl(canonicalUrl)?.toDomain()

    override fun observeFeedsWithUnreadCounts(): Flow<List<FeedDirectoryItem>> =
        feedDao.observeAllWithUnreadCounts().map { rows -> rows.map { it.toDomain() } }

    override suspend fun insertFeed(feed: Feed): Long =
        feedDao.insert(feed.toEntity())

    override suspend fun updateFeed(feed: Feed) {
        feedDao.update(feed.toEntity())
    }

    override suspend fun updateFeedMetadata(
        feedId: Long,
        customTitle: String?,
        folderId: Long?,
    ): Boolean = feedDao.updateMetadata(
        feedId = feedId,
        customTitle = customTitle,
        folderId = folderId,
    ) > 0

    override suspend fun unsubscribeFeed(feedId: Long): Boolean = inTransaction {
        val feed = feedDao.getById(feedId)?.toDomain() ?: return@inTransaction false
        val unstarredIds = articleDao.getUnstarredIdsByFeedId(feedId)
        if (unstarredIds.isNotEmpty()) {
            unstarredIds.chunked(SQLITE_BIND_CHUNK_SIZE).forEach { chunk ->
                articleFtsDao.deleteByRowIds(chunk)
            }
        }
        articleDao.deleteUnstarredByFeedId(feedId)
        articleDao.detachStarredByFeedId(
            feedId = feedId,
            originFeedTitle = feed.displayTitle,
            originCanonicalUrl = feed.canonicalUrl,
            originSiteUrl = feed.siteUrl,
        )
        feedDao.deleteById(feedId) > 0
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

    override suspend fun reattachDetachedArticles(
        feedId: Long,
        canonicalUrl: String,
    ): Int = articleDao.reattachDetachedByCanonicalUrl(
        feedId = feedId,
        canonicalUrl = canonicalUrl,
    )

    override suspend fun deleteDetachedArticle(articleId: Long): Boolean = inTransaction {
        val deleted = articleDao.deleteDetachedById(articleId)
        if (deleted > 0) {
            articleFtsDao.deleteByRowId(articleId)
            true
        } else {
            false
        }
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
        scope: ArticleListScope,
        filter: FeedFilter,
        retainedReadArticleIds: StateFlow<Set<Long>>,
    ): Flow<PagingData<ArticleListItem>> {
        val pagingSourceFactory = InvalidatingPagingSourceFactory {
            val retained = retainedReadArticleIds.value
            when (scope) {
                ArticleListScope.All -> when (filter) {
                    FeedFilter.UNREAD -> if (retained.isEmpty()) {
                        articleDao.pagingUnreadArticles()
                    } else {
                        articleDao.pagingUnreadArticlesWithRetained(retained.toList())
                    }
                    FeedFilter.ALL -> articleDao.pagingAllArticles()
                }

                is ArticleListScope.Folder -> when (filter) {
                    FeedFilter.UNREAD -> if (retained.isEmpty()) {
                        articleDao.pagingFolderUnreadArticles(scope.folderId)
                    } else {
                        articleDao.pagingFolderUnreadArticlesWithRetained(scope.folderId, retained.toList())
                    }
                    FeedFilter.ALL -> articleDao.pagingFolderAllArticles(scope.folderId)
                }

                is ArticleListScope.Feed -> when (filter) {
                    FeedFilter.UNREAD -> if (retained.isEmpty()) {
                        articleDao.pagingFeedUnreadArticles(scope.feedId)
                    } else {
                        articleDao.pagingFeedUnreadArticlesWithRetained(scope.feedId, retained.toList())
                    }
                    FeedFilter.ALL -> articleDao.pagingFeedAllArticles(scope.feedId)
                }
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

    override fun observePagedStarredArticles(): Flow<PagingData<ArticleListItem>> =
        Pager(
            config = PagingConfig(
                pageSize = pageSize,
                prefetchDistance = pageSize / 2,
                enablePlaceholders = false,
            ),
            pagingSourceFactory = { articleDao.pagingStarredArticles() },
        ).flow.map { pagingData -> pagingData.map { row -> row.toDomain() } }

    override fun observeReaderArticle(articleId: Long): Flow<ReaderArticle?> =
        articleDao.observeDetailById(articleId).map { row -> row?.toDomain() }

    override suspend fun getReaderQueue(
        source: ReaderQueueSource,
        anchorArticleId: Long,
    ): List<ReaderQueueItem> = when (source) {
        is ReaderQueueSource.AllArticles -> when (source.filter) {
            FeedFilter.UNREAD -> articleDao.getAllUnreadQueueItems(anchorArticleId)
            FeedFilter.ALL -> articleDao.getAllQueueItems()
        }.map { it.toDomain() }

        is ReaderQueueSource.FolderArticles -> when (source.filter) {
            FeedFilter.UNREAD -> articleDao.getFolderUnreadQueueItems(source.folderId, anchorArticleId)
            FeedFilter.ALL -> articleDao.getFolderAllQueueItems(source.folderId)
        }.map { it.toDomain() }

        is ReaderQueueSource.FeedArticles -> when (source.filter) {
            FeedFilter.UNREAD -> articleDao.getFeedUnreadQueueItems(source.feedId, anchorArticleId)
            FeedFilter.ALL -> articleDao.getFeedAllQueueItems(source.feedId)
        }.map { it.toDomain() }

        ReaderQueueSource.StarredArticles -> articleDao.getStarredQueueItems().map { it.toDomain() }

        is ReaderQueueSource.ExplicitIds -> {
            if (source.articleIds.isEmpty()) {
                emptyList()
            } else {
                val rowsById = source.articleIds
                    .distinct()
                    .chunked(SQLITE_BIND_CHUNK_SIZE)
                    .flatMap { chunk -> articleDao.getQueueItemsByIds(chunk) }
                    .associateBy { it.articleId }
                source.articleIds.mapNotNull { id -> rowsById[id]?.toDomain() }
            }
        }
    }

    override fun observeUnreadCount(scope: ArticleListScope): Flow<Int> = when (scope) {
        ArticleListScope.All -> articleDao.observeUnreadCount()
        is ArticleListScope.Folder -> articleDao.observeFolderUnreadCount(scope.folderId)
        is ArticleListScope.Feed -> articleDao.observeFeedUnreadCount(scope.feedId)
    }

    override fun observeTotalCount(scope: ArticleListScope): Flow<Int> = when (scope) {
        ArticleListScope.All -> articleDao.observeTotalCount()
        is ArticleListScope.Folder -> articleDao.observeFolderTotalCount(scope.folderId)
        is ArticleListScope.Feed -> articleDao.observeFeedTotalCount(scope.feedId)
    }

    override fun observeStarredCount(): Flow<Int> = articleDao.observeStarredCount()

    override fun observeActiveFeedCount(): Flow<Int> = feedDao.observeCount()

    private companion object {
        const val DEFAULT_PAGE_SIZE = 30
        const val SQLITE_BIND_CHUNK_SIZE = 500
    }
}

private fun FolderEntity.toDomain(): Folder = Folder(
    id = id,
    name = name,
    createdAtEpochMillis = createdAt,
)

private fun Folder.toEntity(): FolderEntity = FolderEntity(
    id = id,
    name = name,
    normalizedName = normalizedName,
    createdAt = createdAtEpochMillis,
)

private fun FeedWithUnreadCountRow.toDomain(): FeedDirectoryItem = FeedDirectoryItem(
    feed = feed.toDomain(),
    unreadCount = unreadCount,
)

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

private fun ArticleEntity.toDomain(): Article = Article(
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
    publishedAtEpochMillis = publishedAt,
    fetchedAtEpochMillis = fetchedAt,
    effectiveDateEpochMillis = effectiveDate,
    isRead = isRead,
    readAtEpochMillis = readAt,
    isStarred = isStarred,
    starredAtEpochMillis = starredAt,
    readingProgressBlockIndex = readingProgressBlockIndex,
    readingProgressBlockOffset = readingProgressBlockOffset,
)

private fun ArticleDetailRow.toDomain(): ReaderArticle = ReaderArticle(
    article = article.toDomain(),
    feedDisplayTitle = feedDisplayTitle,
    feedFaviconUrl = feedFaviconUrl,
    feedSiteUrl = feedSiteUrl,
)

private fun ReaderQueueItemRow.toDomain(): ReaderQueueItem = ReaderQueueItem(
    articleId = articleId,
    title = title,
)
