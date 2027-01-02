package com.arvinsyt.loomfeed.core.data

import androidx.paging.PagingData
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.ArticleListScope
import com.arvinsyt.loomfeed.core.model.ArticleSearchResult
import com.arvinsyt.loomfeed.core.model.Clock
import com.arvinsyt.loomfeed.core.model.DiscoveredFeedCandidate
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedDirectoryItem
import com.arvinsyt.loomfeed.core.model.FeedDiscoveryResult
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.Folder
import com.arvinsyt.loomfeed.core.model.FolderMutationResult
import com.arvinsyt.loomfeed.core.model.MarkAllAsReadScope
import com.arvinsyt.loomfeed.core.model.ReadRetentionPolicy
import com.arvinsyt.loomfeed.core.model.ReaderArticle
import com.arvinsyt.loomfeed.core.model.ReaderQueueItem
import com.arvinsyt.loomfeed.core.model.ReaderQueueSource
import com.arvinsyt.loomfeed.core.model.ReadingProgress
import com.arvinsyt.loomfeed.core.model.SearchScope
import com.arvinsyt.loomfeed.core.model.SubscribeBatchResult
import com.arvinsyt.loomfeed.core.model.SubscribeResult
import com.arvinsyt.loomfeed.core.model.SyncBatchResult
import com.arvinsyt.loomfeed.core.model.SyncSingleResult
import com.arvinsyt.loomfeed.core.model.UpdateFeedResult
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

interface FeedRepository {
    val inFlightFeedIds: StateFlow<Set<Long>>

    fun observeFolders(): Flow<List<Folder>>

    fun observeFolder(folderId: Long): Flow<Folder?>

    fun observeFeed(feedId: Long): Flow<Feed?>

    fun observeFeedsWithUnreadCounts(): Flow<List<FeedDirectoryItem>>

    fun observePagedArticles(
        scope: ArticleListScope = ArticleListScope.All,
        filter: FeedFilter,
        retainedReadArticleIds: StateFlow<Set<Long>> = EmptyArticleIdSetFlow,
    ): Flow<PagingData<ArticleListItem>>

    fun observePagedStarredArticles(): Flow<PagingData<ArticleListItem>>

    fun observePagedSearchResults(
        rawQuery: String,
        scope: SearchScope = SearchScope.All,
    ): Flow<PagingData<ArticleSearchResult>>

    fun observeReaderArticle(articleId: Long): Flow<ReaderArticle?>

    suspend fun getReaderQueue(
        source: ReaderQueueSource,
        anchorArticleId: Long,
    ): List<ReaderQueueItem>

    fun observeUnreadCount(scope: ArticleListScope = ArticleListScope.All): Flow<Int>

    fun observeTotalCount(scope: ArticleListScope = ArticleListScope.All): Flow<Int>

    fun observeStarredCount(): Flow<Int>

    fun observeDetachedArticleCount(): Flow<Int>

    fun observeActiveFeedCount(): Flow<Int>

    suspend fun createFolder(name: String): FolderMutationResult

    suspend fun renameFolder(folderId: Long, newName: String): FolderMutationResult

    suspend fun deleteFolder(folderId: Long): Boolean

    suspend fun updateFeed(
        feedId: Long,
        customTitle: String?,
        folderId: Long?,
    ): UpdateFeedResult

    suspend fun unsubscribeFeed(feedId: Long): Boolean

    suspend fun discoverFeeds(rawInput: String): FeedDiscoveryResult

    suspend fun subscribeDiscoveredFeeds(
        candidates: List<DiscoveredFeedCandidate>,
        folderId: Long? = null,
    ): SubscribeBatchResult

    suspend fun subscribeFeed(
        rawUrl: String,
        folderId: Long? = null,
    ): SubscribeResult

    suspend fun syncAllFeeds(): SyncBatchResult

    suspend fun syncFolder(folderId: Long): SyncBatchResult

    suspend fun syncFeed(feedId: Long): SyncSingleResult

    suspend fun syncScope(scope: ArticleListScope): SyncBatchResult

    suspend fun setArticleReadStatus(articleId: Long, isRead: Boolean): Boolean

    suspend fun setArticleStarredStatus(articleId: Long, isStarred: Boolean): Boolean

    suspend fun updateArticleReadingProgress(
        articleId: Long,
        progress: ReadingProgress,
    ): Boolean

    suspend fun deleteDetachedArticle(articleId: Long): Boolean

    suspend fun markAllAsRead(
        scope: MarkAllAsReadScope,
        cutoffEpochMillis: Long,
    ): Int

    suspend fun runReadArticleRetentionCleanup(
        policy: ReadRetentionPolicy,
    ): Int
}

class DefaultFeedRepository(
    private val localDataSource: FeedLocalDataSource,
    private val syncCoordinator: SyncCoordinator,
    private val discoveryCoordinator: FeedDiscoveryCoordinator,
    private val clock: Clock,
    private val onGlobalSyncCompleted: suspend () -> Unit = {},
    private val onSubscriptionsChanged: suspend () -> Unit = {},
    private val onManualGlobalSyncCompleted: suspend (SyncBatchResult) -> Unit = {},
) : FeedRepository {

    override val inFlightFeedIds: StateFlow<Set<Long>> = syncCoordinator.inFlightFeedIds

    override fun observeFolders(): Flow<List<Folder>> = localDataSource.observeFolders()

    override fun observeFolder(folderId: Long): Flow<Folder?> = localDataSource.observeFolder(folderId)

    override fun observeFeed(feedId: Long): Flow<Feed?> = localDataSource.observeFeed(feedId)

    override fun observeFeedsWithUnreadCounts(): Flow<List<FeedDirectoryItem>> =
        localDataSource.observeFeedsWithUnreadCounts()

    override fun observePagedArticles(
        scope: ArticleListScope,
        filter: FeedFilter,
        retainedReadArticleIds: StateFlow<Set<Long>>,
    ): Flow<PagingData<ArticleListItem>> =
        localDataSource.observePagedArticles(scope, filter, retainedReadArticleIds)

    override fun observePagedStarredArticles(): Flow<PagingData<ArticleListItem>> =
        localDataSource.observePagedStarredArticles()

    override fun observePagedSearchResults(
        rawQuery: String,
        scope: SearchScope,
    ): Flow<PagingData<ArticleSearchResult>> =
        localDataSource.observePagedSearchResults(rawQuery, scope)

    override fun observeReaderArticle(articleId: Long): Flow<ReaderArticle?> =
        localDataSource.observeReaderArticle(articleId)

    override suspend fun getReaderQueue(
        source: ReaderQueueSource,
        anchorArticleId: Long,
    ): List<ReaderQueueItem> = localDataSource.getReaderQueue(source, anchorArticleId)

    override fun observeUnreadCount(scope: ArticleListScope): Flow<Int> =
        localDataSource.observeUnreadCount(scope)

    override fun observeTotalCount(scope: ArticleListScope): Flow<Int> =
        localDataSource.observeTotalCount(scope)

    override fun observeStarredCount(): Flow<Int> = localDataSource.observeStarredCount()

    override fun observeDetachedArticleCount(): Flow<Int> = localDataSource.observeDetachedArticleCount()

    override fun observeActiveFeedCount(): Flow<Int> = localDataSource.observeActiveFeedCount()

    override suspend fun createFolder(name: String): FolderMutationResult {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return FolderMutationResult.BlankName
        val normalized = Folder.normalizeName(trimmed)
        return localDataSource.inTransaction {
            if (localDataSource.getFolderByNormalizedName(normalized) != null) {
                return@inTransaction FolderMutationResult.DuplicateName
            }
            val folder = Folder(
                name = trimmed,
                createdAtEpochMillis = clock.now().toEpochMilli(),
            )
            val id = localDataSource.insertFolder(folder)
            FolderMutationResult.Success(folder.copy(id = id))
        }
    }

    override suspend fun renameFolder(folderId: Long, newName: String): FolderMutationResult {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return FolderMutationResult.BlankName
        val normalized = Folder.normalizeName(trimmed)
        return localDataSource.inTransaction {
            val existing = localDataSource.getFolderById(folderId)
                ?: return@inTransaction FolderMutationResult.NotFound
            val conflict = localDataSource.getFolderByNormalizedName(normalized)
            if (conflict != null && conflict.id != folderId) {
                return@inTransaction FolderMutationResult.DuplicateName
            }
            localDataSource.updateFolderName(
                folderId = folderId,
                name = trimmed,
                normalizedName = normalized,
            )
            FolderMutationResult.Success(existing.copy(name = trimmed))
        }
    }

    override suspend fun deleteFolder(folderId: Long): Boolean =
        localDataSource.deleteFolder(folderId)

    override suspend fun updateFeed(
        feedId: Long,
        customTitle: String?,
        folderId: Long?,
    ): UpdateFeedResult {
        val normalizedCustomTitle = customTitle?.trim()?.takeIf { it.isNotEmpty() }
        return localDataSource.inTransaction {
            val existing = localDataSource.getFeedById(feedId)
                ?: return@inTransaction UpdateFeedResult.NotFound
            if (folderId != null && localDataSource.getFolderById(folderId) == null) {
                return@inTransaction UpdateFeedResult.FolderNotFound
            }
            localDataSource.updateFeedMetadata(
                feedId = feedId,
                customTitle = normalizedCustomTitle,
                folderId = folderId,
            )
            UpdateFeedResult.Updated(
                existing.copy(
                    customTitle = normalizedCustomTitle,
                    folderId = folderId,
                ),
            )
        }
    }

    override suspend fun unsubscribeFeed(feedId: Long): Boolean {
        val removed = localDataSource.unsubscribeFeed(feedId)
        if (removed) {
            withContext(NonCancellable) {
                onSubscriptionsChanged()
            }
        }
        return removed
    }

    override suspend fun discoverFeeds(rawInput: String): FeedDiscoveryResult =
        discoveryCoordinator.discoverFeeds(rawInput)

    override suspend fun subscribeDiscoveredFeeds(
        candidates: List<DiscoveredFeedCandidate>,
        folderId: Long?,
    ): SubscribeBatchResult {
        val result = discoveryCoordinator.subscribeDiscoveredFeeds(candidates, folderId)
        if (result.subscribed.isNotEmpty()) {
            withContext(NonCancellable) {
                onSubscriptionsChanged()
            }
        }
        return result
    }

    override suspend fun subscribeFeed(
        rawUrl: String,
        folderId: Long?,
    ): SubscribeResult {
        val result = syncCoordinator.subscribeFeed(rawUrl = rawUrl, folderId = folderId)
        if (result is SubscribeResult.Subscribed) {
            withContext(NonCancellable) {
                onSubscriptionsChanged()
            }
        }
        return result
    }

    override suspend fun syncAllFeeds(): SyncBatchResult {
        val result = syncCoordinator.syncAllFeeds()
        if (result is SyncBatchResult.Completed && result.syncedFeedCount > 0) {
            withContext(NonCancellable) {
                onGlobalSyncCompleted()
            }
        }
        withContext(NonCancellable) {
            onManualGlobalSyncCompleted(result)
        }
        return result
    }

    override suspend fun syncFolder(folderId: Long): SyncBatchResult = syncCoordinator.syncFolder(folderId)

    override suspend fun syncFeed(feedId: Long): SyncSingleResult = syncCoordinator.syncFeed(feedId)

    override suspend fun syncScope(scope: ArticleListScope): SyncBatchResult = when (scope) {
        ArticleListScope.All -> syncAllFeeds()
        is ArticleListScope.Folder -> syncFolder(scope.folderId)
        is ArticleListScope.Feed -> when (val single = syncFeed(scope.feedId)) {
            is SyncSingleResult.Offline -> SyncBatchResult.Offline
            is SyncSingleResult.Failed -> SyncBatchResult.Completed(
                syncedFeedCount = 0,
                failedFeedCount = 1,
                insertedArticleCount = 0,
            )
            is SyncSingleResult.Updated -> SyncBatchResult.Completed(
                syncedFeedCount = 1,
                failedFeedCount = 0,
                insertedArticleCount = single.insertedCount,
            )
            is SyncSingleResult.NotModified -> SyncBatchResult.Completed(
                syncedFeedCount = 1,
                failedFeedCount = 0,
                insertedArticleCount = 0,
            )
            is SyncSingleResult.NotFound -> SyncBatchResult.Completed(
                syncedFeedCount = 0,
                failedFeedCount = 0,
                insertedArticleCount = 0,
            )
        }
    }

    override suspend fun setArticleReadStatus(articleId: Long, isRead: Boolean): Boolean =
        localDataSource.setArticleReadStatus(
            articleId = articleId,
            isRead = isRead,
            readAtEpochMillis = if (isRead) clock.now().toEpochMilli() else null,
        )

    override suspend fun setArticleStarredStatus(articleId: Long, isStarred: Boolean): Boolean =
        localDataSource.setArticleStarredStatus(
            articleId = articleId,
            isStarred = isStarred,
            starredAtEpochMillis = if (isStarred) clock.now().toEpochMilli() else null,
        )

    override suspend fun updateArticleReadingProgress(
        articleId: Long,
        progress: ReadingProgress,
    ): Boolean = localDataSource.updateArticleReadingProgress(
        articleId = articleId,
        progress = progress.normalized(),
    )

    override suspend fun deleteDetachedArticle(articleId: Long): Boolean =
        localDataSource.deleteDetachedArticle(articleId)

    override suspend fun markAllAsRead(
        scope: MarkAllAsReadScope,
        cutoffEpochMillis: Long,
    ): Int = localDataSource.markAllAsRead(
        scope = scope,
        cutoffEpochMillis = cutoffEpochMillis,
        readAtEpochMillis = clock.now().toEpochMilli(),
    )

    override suspend fun runReadArticleRetentionCleanup(
        policy: ReadRetentionPolicy,
    ): Int {
        val nowEpochMillis = clock.now().toEpochMilli()
        val readAtCutoffEpochMillis = policy.retentionDays?.let { days ->
            nowEpochMillis - days.toLong() * MILLIS_PER_DAY
        }
        return localDataSource.purgeReadUnstarredArticles(
            readAtCutoffEpochMillis = readAtCutoffEpochMillis,
            maxReadUnstarredPerFeed = MAX_READ_UNSTARRED_PER_FEED,
            purgedAtEpochMillis = nowEpochMillis,
        )
    }

    private companion object {
        const val MAX_READ_UNSTARRED_PER_FEED: Int = 500
        const val MILLIS_PER_DAY: Long = 24L * 60L * 60L * 1_000L
    }
}
