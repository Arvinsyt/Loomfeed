package com.arvinsyt.loomfeed.core.data

import androidx.paging.PagingData
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedFilter
import kotlinx.coroutines.flow.Flow

data class StoredArticleMatchKey(
    val id: Long,
    val remoteId: String?,
    val canonicalLink: String?,
    val contentFingerprint: String,
    val bodyHtml: String,
    val fetchedAtEpochMillis: Long,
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

    suspend fun getAllFeeds(): List<Feed>

    suspend fun getFeedById(feedId: Long): Feed?

    suspend fun getFeedByCanonicalUrl(canonicalUrl: String): Feed?

    suspend fun insertFeed(feed: Feed): Long

    suspend fun updateFeed(feed: Feed)

    suspend fun getArticleKeysForFeed(feedId: Long): List<StoredArticleMatchKey>

    suspend fun insertArticles(articles: List<Article>): List<Long>

    suspend fun updateArticleSyncedContent(update: ArticleSyncedContentUpdate)

    fun observePagedArticles(filter: FeedFilter): Flow<PagingData<ArticleListItem>>

    fun observeUnreadCount(): Flow<Int>

    fun observeTotalCount(): Flow<Int>

    fun observeActiveFeedCount(): Flow<Int>
}
