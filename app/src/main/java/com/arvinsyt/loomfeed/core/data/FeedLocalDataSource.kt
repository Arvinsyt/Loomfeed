package com.arvinsyt.loomfeed.core.data

import androidx.paging.PagingData
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.ArticleListScope
import com.arvinsyt.loomfeed.core.model.ArticleSearchResult
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedDirectoryItem
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.Folder
import com.arvinsyt.loomfeed.core.model.MarkAllAsReadScope
import com.arvinsyt.loomfeed.core.model.ReaderArticle
import com.arvinsyt.loomfeed.core.model.ReaderQueueItem
import com.arvinsyt.loomfeed.core.model.ReaderQueueSource
import com.arvinsyt.loomfeed.core.model.ReadingProgress
import com.arvinsyt.loomfeed.core.model.SearchScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

val EmptyArticleIdSetFlow: StateFlow<Set<Long>> = MutableStateFlow(emptySet())

data class StoredArticleMatchKey(
    val id: Long,
    val remoteId: String?,
    val canonicalLink: String?,
    val contentFingerprint: String,
    val bodyHtml: String,
    val fetchedAtEpochMillis: Long,
)

data class PurgedArticleRecord(
    val id: Long,
    val feedId: Long,
    val remoteId: String?,
    val canonicalLink: String?,
    val contentFingerprint: String,
    val purgedAtEpochMillis: Long,
)

data class ArticleSyncedContentUpdate(
    val articleId: Long,
    val remoteId: String?,
    val canonicalLink: String?,
    val contentFingerprint: String,
    val title: String,
    val author: String?,
    val summary: String,
    val bodyHtml: String,
    val bodyPlainText: String,
    val coverImageUrl: String?,
    val publishedAtEpochMillis: Long?,
    val effectiveDateEpochMillis: Long,
    val resetReadingProgress: Boolean,
)

interface FeedLocalDataSource {

    suspend fun <T> inTransaction(block: suspend () -> T): T

    fun observeFolders(): Flow<List<Folder>>

    suspend fun getAllFolders(): List<Folder>

    fun observeFolder(folderId: Long): Flow<Folder?>

    suspend fun getFolderById(folderId: Long): Folder?

    suspend fun getFolderByNormalizedName(normalizedName: String): Folder?

    suspend fun insertFolder(folder: Folder): Long

    suspend fun updateFolderName(
        folderId: Long,
        name: String,
        normalizedName: String,
    ): Boolean

    suspend fun deleteFolder(folderId: Long): Boolean

    suspend fun getAllFeeds(): List<Feed>

    suspend fun getFeedsByFolderId(folderId: Long): List<Feed>

    suspend fun getFeedById(feedId: Long): Feed?

    fun observeFeed(feedId: Long): Flow<Feed?>

    suspend fun getFeedByCanonicalUrl(canonicalUrl: String): Feed?

    fun observeFeedsWithUnreadCounts(): Flow<List<FeedDirectoryItem>>

    suspend fun insertFeed(feed: Feed): Long

    suspend fun updateFeed(feed: Feed)

    suspend fun updateFeedMetadata(
        feedId: Long,
        customTitle: String?,
        folderId: Long?,
    ): Boolean

    suspend fun unsubscribeFeed(feedId: Long): Boolean

    suspend fun getArticleKeysForFeed(feedId: Long): List<StoredArticleMatchKey>

    suspend fun getPurgedArticlesForFeed(feedId: Long): List<PurgedArticleRecord>

    suspend fun deletePurgedArticles(ids: List<Long>): Int

    suspend fun purgeReadUnstarredArticles(
        readAtCutoffEpochMillis: Long?,
        maxReadUnstarredPerFeed: Int,
        purgedAtEpochMillis: Long,
    ): Int

    suspend fun insertArticles(articles: List<Article>): List<Long>

    suspend fun updateArticleSyncedContent(update: ArticleSyncedContentUpdate)

    suspend fun reattachDetachedArticles(
        feedId: Long,
        canonicalUrl: String,
    ): Int

    suspend fun deleteDetachedArticle(articleId: Long): Boolean

    suspend fun setArticleReadStatus(
        articleId: Long,
        isRead: Boolean,
        readAtEpochMillis: Long?,
    ): Boolean

    suspend fun setArticleStarredStatus(
        articleId: Long,
        isStarred: Boolean,
        starredAtEpochMillis: Long?,
    ): Boolean

    suspend fun updateArticleReadingProgress(
        articleId: Long,
        progress: ReadingProgress,
    ): Boolean

    suspend fun markAllAsRead(
        scope: MarkAllAsReadScope,
        cutoffEpochMillis: Long,
        readAtEpochMillis: Long,
    ): Int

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
}
