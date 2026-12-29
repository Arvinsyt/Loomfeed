package com.arvinsyt.loomfeed.core.data

import androidx.paging.PagingData
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.Clock
import com.arvinsyt.loomfeed.core.model.DiscoveredFeedCandidate
import com.arvinsyt.loomfeed.core.model.FeedDiscoveryResult
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.MarkAllAsReadScope
import com.arvinsyt.loomfeed.core.model.SubscribeBatchResult
import com.arvinsyt.loomfeed.core.model.SubscribeResult
import com.arvinsyt.loomfeed.core.model.SyncBatchResult
import com.arvinsyt.loomfeed.core.model.SyncSingleResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface FeedRepository {
    val inFlightFeedIds: StateFlow<Set<Long>>

    fun observePagedArticles(
        filter: FeedFilter,
        retainedReadArticleIds: StateFlow<Set<Long>> = EmptyArticleIdSetFlow,
    ): Flow<PagingData<ArticleListItem>>

    fun observeUnreadCount(): Flow<Int>

    fun observeTotalCount(): Flow<Int>

    fun observeActiveFeedCount(): Flow<Int>

    suspend fun discoverFeeds(rawInput: String): FeedDiscoveryResult

    suspend fun subscribeDiscoveredFeeds(candidates: List<DiscoveredFeedCandidate>): SubscribeBatchResult

    suspend fun subscribeFeed(rawUrl: String): SubscribeResult

    suspend fun syncAllFeeds(): SyncBatchResult

    suspend fun syncFeed(feedId: Long): SyncSingleResult

    suspend fun setArticleReadStatus(articleId: Long, isRead: Boolean): Boolean

    suspend fun setArticleStarredStatus(articleId: Long, isStarred: Boolean): Boolean

    suspend fun markAllAsRead(
        scope: MarkAllAsReadScope,
        cutoffEpochMillis: Long,
    ): Int
}

class DefaultFeedRepository(
    private val localDataSource: FeedLocalDataSource,
    private val syncCoordinator: SyncCoordinator,
    private val discoveryCoordinator: FeedDiscoveryCoordinator,
    private val clock: Clock,
) : FeedRepository {

    override val inFlightFeedIds: StateFlow<Set<Long>> = syncCoordinator.inFlightFeedIds

    override fun observePagedArticles(
        filter: FeedFilter,
        retainedReadArticleIds: StateFlow<Set<Long>>,
    ): Flow<PagingData<ArticleListItem>> =
        localDataSource.observePagedArticles(filter, retainedReadArticleIds)

    override fun observeUnreadCount(): Flow<Int> = localDataSource.observeUnreadCount()

    override fun observeTotalCount(): Flow<Int> = localDataSource.observeTotalCount()

    override fun observeActiveFeedCount(): Flow<Int> = localDataSource.observeActiveFeedCount()

    override suspend fun discoverFeeds(rawInput: String): FeedDiscoveryResult =
        discoveryCoordinator.discoverFeeds(rawInput)

    override suspend fun subscribeDiscoveredFeeds(
        candidates: List<DiscoveredFeedCandidate>,
    ): SubscribeBatchResult = discoveryCoordinator.subscribeDiscoveredFeeds(candidates)

    override suspend fun subscribeFeed(rawUrl: String): SubscribeResult =
        syncCoordinator.subscribeFeed(rawUrl)

    override suspend fun syncAllFeeds(): SyncBatchResult =
        syncCoordinator.syncAllFeeds()

    override suspend fun syncFeed(feedId: Long): SyncSingleResult =
        syncCoordinator.syncFeed(feedId)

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

    override suspend fun markAllAsRead(
        scope: MarkAllAsReadScope,
        cutoffEpochMillis: Long,
    ): Int = localDataSource.markAllAsRead(
        scope = scope,
        cutoffEpochMillis = cutoffEpochMillis,
        readAtEpochMillis = clock.now().toEpochMilli(),
    )
}
