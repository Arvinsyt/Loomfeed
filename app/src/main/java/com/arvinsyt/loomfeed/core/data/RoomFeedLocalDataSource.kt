package com.arvinsyt.loomfeed.core.data

import androidx.paging.InvalidatingPagingSourceFactory
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.map
import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import com.arvinsyt.loomfeed.core.database.ArticleCardRow
import com.arvinsyt.loomfeed.core.database.ArticleDetailRow
import com.arvinsyt.loomfeed.core.database.ArticleEntity
import com.arvinsyt.loomfeed.core.database.ArticleFtsEntity
import com.arvinsyt.loomfeed.core.database.ArticleFtsSourceRow
import com.arvinsyt.loomfeed.core.database.ArticleSearchRow
import com.arvinsyt.loomfeed.core.database.FeedEntity
import com.arvinsyt.loomfeed.core.database.FeedWithUnreadCountRow
import com.arvinsyt.loomfeed.core.database.FolderEntity
import com.arvinsyt.loomfeed.core.database.LoomfeedDatabase
import com.arvinsyt.loomfeed.core.database.PurgeableArticleRow
import com.arvinsyt.loomfeed.core.database.PurgedArticleEntity
import com.arvinsyt.loomfeed.core.database.ReaderQueueItemRow
import com.arvinsyt.loomfeed.core.database.StoredArticleKeyRow
import com.arvinsyt.loomfeed.core.feed.ArticleSearchTextProcessor
import com.arvinsyt.loomfeed.core.feed.SearchHighlightTerm
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.ArticleListScope
import com.arvinsyt.loomfeed.core.model.ArticleSearchResult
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
import com.arvinsyt.loomfeed.core.model.ReadingProgress
import com.arvinsyt.loomfeed.core.model.SearchScope
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class RoomFeedLocalDataSource(
    private val database: LoomfeedDatabase,
    private val pageSize: Int = DEFAULT_PAGE_SIZE,
) : FeedLocalDataSource {

    private val folderDao = database.folderDao()
    private val feedDao = database.feedDao()
    private val articleDao = database.articleDao()
    private val purgedArticleDao = database.purgedArticleDao()
    private val articleFtsDao = database.articleFtsDao()
    private val ftsBackfillMutex = Mutex()
    @Volatile
    private var ftsBackfillChecked = false

    private object ActiveTransactionElement : CoroutineContext.Element {
        override val key: CoroutineContext.Key<*> = Key
        object Key : CoroutineContext.Key<ActiveTransactionElement>
    }

    override suspend fun <T> inTransaction(block: suspend () -> T): T =
        if (coroutineContext[ActiveTransactionElement.Key] != null) {
            block()
        } else {
            database.useWriterConnection { transactor ->
                transactor.immediateTransaction {
                    withContext(ActiveTransactionElement) {
                        block()
                    }
                }
            }
        }

    override fun observeFolders(): Flow<List<Folder>> =
        folderDao.observeAll().map { entities -> entities.map { it.toDomain() } }

    override suspend fun getAllFolders(): List<Folder> =
        folderDao.getAll().map { it.toDomain() }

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
        inTransaction {
            val previousDisplayTitle = feedDao.getById(feed.id)?.toDomain()?.displayTitle
            feedDao.update(feed.toEntity())
            if (previousDisplayTitle != null && previousDisplayTitle != feed.displayTitle) {
                reindexArticlesForFeed(feed.id)
            }
        }
    }

    override suspend fun updateFeedMetadata(
        feedId: Long,
        customTitle: String?,
        folderId: Long?,
    ): Boolean = inTransaction {
        val existing = feedDao.getById(feedId)?.toDomain() ?: return@inTransaction false
        val normalizedCustomTitle = customTitle?.trim()?.takeIf { it.isNotEmpty() }
        val updated = feedDao.updateMetadata(
            feedId = feedId,
            customTitle = normalizedCustomTitle,
            folderId = folderId,
        ) > 0
        if (updated) {
            val nextDisplayTitle = existing.copy(customTitle = normalizedCustomTitle).displayTitle
            if (nextDisplayTitle != existing.displayTitle) {
                reindexArticlesForFeed(feedId)
            }
        }
        updated
    }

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

    override suspend fun getPurgedArticlesForFeed(feedId: Long): List<PurgedArticleRecord> =
        purgedArticleDao.getByFeedId(feedId).map { it.toDomain() }

    override suspend fun deletePurgedArticles(ids: List<Long>): Int {
        if (ids.isEmpty()) return 0
        var totalDeleted = 0
        ids.chunked(SQLITE_BIND_CHUNK_SIZE).forEach { chunk ->
            totalDeleted += purgedArticleDao.deleteByIds(chunk)
        }
        return totalDeleted
    }

    override suspend fun purgeReadUnstarredArticles(
        readAtCutoffEpochMillis: Long?,
        maxReadUnstarredPerFeed: Int,
        purgedAtEpochMillis: Long,
    ): Int = inTransaction {
        val safeCap = maxReadUnstarredPerFeed.coerceAtLeast(0)
        var totalPurged = 0

        if (readAtCutoffEpochMillis != null) {
            val expiredRows = articleDao.getExpiredReadUnstarredArticles(readAtCutoffEpochMillis)
            totalPurged += purgeRowsInTransaction(expiredRows, purgedAtEpochMillis)
        }

        val overflowingFeedIds = articleDao.getFeedIdsExceedingReadUnstarredCap(safeCap)
        for (feedId in overflowingFeedIds) {
            val overflowRows = articleDao.getOverflowReadUnstarredArticlesForFeed(
                feedId = feedId,
                maxReadUnstarredPerFeed = safeCap,
            )
            totalPurged += purgeRowsInTransaction(overflowRows, purgedAtEpochMillis)
        }

        totalPurged
    }

    private suspend fun purgeRowsInTransaction(
        rows: List<PurgeableArticleRow>,
        purgedAtEpochMillis: Long,
    ): Int {
        if (rows.isEmpty()) return 0
        val tombstones = rows.map { row ->
            PurgedArticleEntity(
                feedId = row.feedId,
                remoteId = row.remoteId,
                canonicalLink = row.canonicalLink,
                contentFingerprint = row.contentFingerprint,
                purgedAt = purgedAtEpochMillis,
            )
        }
        tombstones.chunked(SQLITE_BIND_CHUNK_SIZE).forEach { chunk ->
            purgedArticleDao.insertAll(chunk)
        }
        val articleIds = rows.map { it.id }
        articleIds.chunked(SQLITE_BIND_CHUNK_SIZE).forEach { chunk ->
            articleFtsDao.deleteByRowIds(chunk)
            articleDao.deleteByIds(chunk)
        }
        return rows.size
    }

    override suspend fun insertArticles(articles: List<Article>): List<Long> {
        if (articles.isEmpty()) return emptyList()
        return inTransaction {
            val ids = articleDao.insertAll(articles.map { it.toEntity() })
            reindexArticleIds(ids)
            ids
        }
    }

    override suspend fun updateArticleSyncedContent(update: ArticleSyncedContentUpdate) {
        inTransaction {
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
            articleDao.getFtsSourceById(update.articleId)?.let { source ->
                articleFtsDao.upsert(source.toFtsEntity())
            }
        }
    }

    override suspend fun reattachDetachedArticles(
        feedId: Long,
        canonicalUrl: String,
    ): Int = inTransaction {
        val detachedIds = articleDao.getDetachedIdsByCanonicalUrl(canonicalUrl)
        if (detachedIds.isEmpty()) return@inTransaction 0
        val count = articleDao.reattachDetachedByCanonicalUrl(
            feedId = feedId,
            canonicalUrl = canonicalUrl,
        )
        if (count > 0) {
            reindexArticleIds(detachedIds)
        }
        count
    }

    private suspend fun reindexArticleIds(articleIds: List<Long>) {
        if (articleIds.isEmpty()) return
        articleIds.chunked(SQLITE_BIND_CHUNK_SIZE).forEach { chunk ->
            val sources = articleDao.getFtsSourcesByIds(chunk)
            if (sources.isNotEmpty()) {
                articleFtsDao.upsertAll(sources.map { it.toFtsEntity() })
            }
        }
    }

    private suspend fun reindexArticlesForFeed(feedId: Long) {
        val sources = articleDao.getFtsSourcesByFeedId(feedId)
        if (sources.isNotEmpty()) {
            sources.chunked(SQLITE_BIND_CHUNK_SIZE).forEach { chunk ->
                articleFtsDao.upsertAll(chunk.map { it.toFtsEntity() })
            }
        }
    }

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

    override suspend fun updateArticleReadingProgress(
        articleId: Long,
        progress: ReadingProgress,
    ): Boolean {
        val normalized = progress.normalized()
        return articleDao.updateReadingProgress(
            articleId = articleId,
            blockIndex = normalized.blockIndex,
            blockOffsetFraction = normalized.blockOffsetFraction,
        ) > 0
    }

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

    private suspend fun ensureFtsBackfilled() {
        if (ftsBackfillChecked) return
        ftsBackfillMutex.withLock {
            if (ftsBackfillChecked) return
            inTransaction {
                val missingIds = articleDao.getUnindexedArticleIds()
                if (missingIds.isNotEmpty()) {
                    reindexArticleIds(missingIds)
                }
            }
            ftsBackfillChecked = true
        }
    }

    override fun observePagedSearchResults(
        rawQuery: String,
        scope: SearchScope,
    ): Flow<PagingData<ArticleSearchResult>> {
        val compiled = ArticleSearchTextProcessor.compileQuery(rawQuery)
            ?: return Pager(
                config = PagingConfig(
                    pageSize = pageSize,
                    enablePlaceholders = false,
                ),
                pagingSourceFactory = { EmptyArticleSearchPagingSource() },
            ).flow
        return flow {
            ensureFtsBackfilled()
            emitAll(
                Pager(
                    config = PagingConfig(
                        pageSize = pageSize,
                        prefetchDistance = pageSize / 2,
                        enablePlaceholders = false,
                    ),
                    pagingSourceFactory = {
                        when (scope) {
                            SearchScope.All -> articleDao.pagingSearchAll(compiled.matchExpression)
                            SearchScope.Starred -> articleDao.pagingSearchStarred(compiled.matchExpression)
                            is SearchScope.Folder -> articleDao.pagingSearchFolder(scope.folderId, compiled.matchExpression)
                            is SearchScope.Feed -> articleDao.pagingSearchFeed(scope.feedId, compiled.matchExpression)
                        }
                    },
                ).flow.map { pagingData ->
                    pagingData.map { row -> row.toSearchResult(compiled.highlightTerms) }
                },
            )
        }
    }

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

        is ReaderQueueSource.SearchResults -> {
            val compiled = ArticleSearchTextProcessor.compileQuery(source.rawQuery) ?: return emptyList()
            ensureFtsBackfilled()
            when (val searchScope = source.scope) {
                SearchScope.All -> articleDao.getSearchAllQueueItems(compiled.matchExpression)
                SearchScope.Starred -> articleDao.getSearchStarredQueueItems(compiled.matchExpression)
                is SearchScope.Folder -> articleDao.getSearchFolderQueueItems(
                    folderId = searchScope.folderId,
                    matchQuery = compiled.matchExpression,
                )
                is SearchScope.Feed -> articleDao.getSearchFeedQueueItems(
                    feedId = searchScope.feedId,
                    matchQuery = compiled.matchExpression,
                )
            }.map { it.toDomain() }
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

    override fun observeDetachedArticleCount(): Flow<Int> = articleDao.observeDetachedArticleCount()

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

private fun PurgedArticleEntity.toDomain(): PurgedArticleRecord = PurgedArticleRecord(
    id = id,
    feedId = feedId,
    remoteId = remoteId,
    canonicalLink = canonicalLink,
    contentFingerprint = contentFingerprint,
    purgedAtEpochMillis = purgedAt,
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

private fun ArticleFtsSourceRow.toFtsEntity(): ArticleFtsEntity = ArticleFtsEntity(
    rowId = id,
    titleTokens = ArticleSearchTextProcessor.pretokenizeForIndex(title),
    feedTitleTokens = ArticleSearchTextProcessor.pretokenizeForIndex(feedDisplayTitle),
    authorTokens = ArticleSearchTextProcessor.pretokenizeForIndex(author.orEmpty()),
    bodyTokens = ArticleSearchTextProcessor.pretokenizeForIndex(bodyPlainText),
)

private fun ArticleSearchRow.toSearchResult(
    highlightTerms: List<SearchHighlightTerm>,
): ArticleSearchResult = ArticleSearchResult(
    article = ArticleListItem(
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
    ),
    titleHighlighted = ArticleSearchTextProcessor.highlightText(title, highlightTerms),
    feedTitleHighlighted = ArticleSearchTextProcessor.highlightText(feedDisplayTitle, highlightTerms),
    authorHighlighted = author?.trim()?.takeIf { it.isNotEmpty() }?.let { nonBlankAuthor ->
        ArticleSearchTextProcessor.highlightText(nonBlankAuthor, highlightTerms)
    },
    snippetHighlighted = ArticleSearchTextProcessor.buildContextSnippet(
        bodyPlainText = bodyPlainText,
        summary = summary,
        terms = highlightTerms,
    ),
)

private class EmptyArticleSearchPagingSource : PagingSource<Int, ArticleSearchResult>() {
    override fun getRefreshKey(state: PagingState<Int, ArticleSearchResult>): Int? = null

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, ArticleSearchResult> =
        LoadResult.Page(
            data = emptyList(),
            prevKey = null,
            nextKey = null,
        )
}
