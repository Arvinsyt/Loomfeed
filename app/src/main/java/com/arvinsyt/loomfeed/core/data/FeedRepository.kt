package com.arvinsyt.loomfeed.core.data

import androidx.paging.PagingData
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.SubscribeResult
import com.arvinsyt.loomfeed.core.model.SyncBatchResult
import com.arvinsyt.loomfeed.core.model.SyncSingleResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface FeedRepository {
    val inFlightFeedIds: StateFlow<Set<Long>>

    fun observePagedArticles(filter: FeedFilter): Flow<PagingData<ArticleListItem>>

    fun observeUnreadCount(): Flow<Int>

    fun observeTotalCount(): Flow<Int>

    fun observeActiveFeedCount(): Flow<Int>

    suspend fun subscribeFeed(rawUrl: String): SubscribeResult

    suspend fun syncAllFeeds(): SyncBatchResult

    suspend fun syncFeed(feedId: Long): SyncSingleResult
}

class DefaultFeedRepository(
    private val localDataSource: FeedLocalDataSource,
    private val syncCoordinator: SyncCoordinator,
) : FeedRepository {

    override val inFlightFeedIds: StateFlow<Set<Long>> = syncCoordinator.inFlightFeedIds

    override fun observePagedArticles(filter: FeedFilter): Flow<PagingData<ArticleListItem>> =
        localDataSource.observePagedArticles(filter)

    override fun observeUnreadCount(): Flow<Int> = localDataSource.observeUnreadCount()

    override fun observeTotalCount(): Flow<Int> = localDataSource.observeTotalCount()

    override fun observeActiveFeedCount(): Flow<Int> = localDataSource.observeActiveFeedCount()

    override suspend fun subscribeFeed(rawUrl: String): SubscribeResult =
        syncCoordinator.subscribeFeed(rawUrl)

    override suspend fun syncAllFeeds(): SyncBatchResult =
        syncCoordinator.syncAllFeeds()

    override suspend fun syncFeed(feedId: Long): SyncSingleResult =
        syncCoordinator.syncFeed(feedId)
}
