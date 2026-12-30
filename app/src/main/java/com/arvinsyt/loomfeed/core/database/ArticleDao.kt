package com.arvinsyt.loomfeed.core.database

import androidx.paging.PagingSource
import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Embedded
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import kotlinx.coroutines.flow.Flow

data class ArticleDetailRow(
    @Embedded
    val article: ArticleEntity,
    @ColumnInfo(name = "feed_display_title")
    val feedDisplayTitle: String,
    @ColumnInfo(name = "feed_favicon_url")
    val feedFaviconUrl: String?,
    @ColumnInfo(name = "feed_site_url")
    val feedSiteUrl: String?,
)

data class ReaderQueueItemRow(
    @ColumnInfo(name = "article_id")
    val articleId: Long,
    @ColumnInfo(name = "title")
    val title: String,
)

data class ArticleCardRow(
    @ColumnInfo(name = "id")
    val id: Long,
    @ColumnInfo(name = "feed_id")
    val feedId: Long?,
    @ColumnInfo(name = "feed_display_title")
    val feedDisplayTitle: String,
    @ColumnInfo(name = "feed_favicon_url")
    val feedFaviconUrl: String?,
    @ColumnInfo(name = "canonical_link")
    val canonicalLink: String?,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "summary")
    val summary: String,
    @ColumnInfo(name = "cover_image_url")
    val coverImageUrl: String?,
    @ColumnInfo(name = "effective_date")
    val effectiveDate: Long,
    @ColumnInfo(name = "is_read")
    val isRead: Boolean,
    @ColumnInfo(name = "is_starred")
    val isStarred: Boolean,
)

data class StoredArticleKeyRow(
    @ColumnInfo(name = "id")
    val id: Long,
    @ColumnInfo(name = "remote_id")
    val remoteId: String?,
    @ColumnInfo(name = "canonical_link")
    val canonicalLink: String?,
    @ColumnInfo(name = "content_fingerprint")
    val contentFingerprint: String,
    @ColumnInfo(name = "body_html")
    val bodyHtml: String,
    @ColumnInfo(name = "fetched_at")
    val fetchedAt: Long,
)

@Dao
interface ArticleDao {

    @Query(
        """
        SELECT id, remote_id, canonical_link, content_fingerprint, body_html, fetched_at
        FROM articles
        WHERE feed_id = :feedId
        ORDER BY id ASC
        """,
    )
    suspend fun getKeysByFeedId(feedId: Long): List<StoredArticleKeyRow>

    @Query("SELECT * FROM articles WHERE id = :articleId LIMIT 1")
    suspend fun getById(articleId: Long): ArticleEntity?

    @Query(
        """
        SELECT
            a.*,
            COALESCE(NULLIF(TRIM(f.custom_title), ''), f.remote_title, a.origin_feed_title, '') AS feed_display_title,
            f.favicon_url AS feed_favicon_url,
            COALESCE(f.site_url, a.origin_site_url) AS feed_site_url
        FROM articles a
        LEFT JOIN feeds f ON a.feed_id = f.id
        WHERE a.id = :articleId
        LIMIT 1
        """,
    )
    fun observeDetailById(articleId: Long): Flow<ArticleDetailRow?>

    @Query(
        """
        SELECT a.id AS article_id, a.title AS title
        FROM articles a
        WHERE a.feed_id IS NOT NULL
          AND (a.is_read = 0 OR a.id = :anchorArticleId)
        ORDER BY a.effective_date DESC, a.id DESC
        """,
    )
    suspend fun getAllUnreadQueueItems(anchorArticleId: Long): List<ReaderQueueItemRow>

    @Query(
        """
        SELECT a.id AS article_id, a.title AS title
        FROM articles a
        WHERE a.feed_id IS NOT NULL
        ORDER BY a.effective_date DESC, a.id DESC
        """,
    )
    suspend fun getAllQueueItems(): List<ReaderQueueItemRow>

    @Query(
        """
        SELECT a.id AS article_id, a.title AS title
        FROM articles a
        INNER JOIN feeds f ON a.feed_id = f.id
        WHERE f.folder_id = :folderId
          AND (a.is_read = 0 OR a.id = :anchorArticleId)
        ORDER BY a.effective_date DESC, a.id DESC
        """,
    )
    suspend fun getFolderUnreadQueueItems(
        folderId: Long,
        anchorArticleId: Long,
    ): List<ReaderQueueItemRow>

    @Query(
        """
        SELECT a.id AS article_id, a.title AS title
        FROM articles a
        INNER JOIN feeds f ON a.feed_id = f.id
        WHERE f.folder_id = :folderId
        ORDER BY a.effective_date DESC, a.id DESC
        """,
    )
    suspend fun getFolderAllQueueItems(folderId: Long): List<ReaderQueueItemRow>

    @Query(
        """
        SELECT a.id AS article_id, a.title AS title
        FROM articles a
        WHERE a.feed_id = :feedId
          AND (a.is_read = 0 OR a.id = :anchorArticleId)
        ORDER BY a.effective_date DESC, a.id DESC
        """,
    )
    suspend fun getFeedUnreadQueueItems(
        feedId: Long,
        anchorArticleId: Long,
    ): List<ReaderQueueItemRow>

    @Query(
        """
        SELECT a.id AS article_id, a.title AS title
        FROM articles a
        WHERE a.feed_id = :feedId
        ORDER BY a.effective_date DESC, a.id DESC
        """,
    )
    suspend fun getFeedAllQueueItems(feedId: Long): List<ReaderQueueItemRow>

    @Query(
        """
        SELECT a.id AS article_id, a.title AS title
        FROM articles a
        WHERE a.is_starred = 1
        ORDER BY a.starred_at DESC, a.id DESC
        """,
    )
    suspend fun getStarredQueueItems(): List<ReaderQueueItemRow>

    @Query("SELECT id FROM articles WHERE feed_id = :feedId AND is_starred = 0")
    suspend fun getUnstarredIdsByFeedId(feedId: Long): List<Long>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(articles: List<ArticleEntity>): List<Long>

    @Query(
        """
        UPDATE articles
        SET remote_id = :remoteId,
            canonical_link = :canonicalLink,
            content_fingerprint = :contentFingerprint,
            title = :title,
            author = :author,
            summary = :summary,
            body_html = :bodyHtml,
            body_plain_text = :bodyPlainText,
            cover_image_url = :coverImageUrl,
            published_at = :publishedAt,
            effective_date = :effectiveDate,
            reading_progress_block_index = CASE WHEN :resetReadingProgress THEN 0 ELSE reading_progress_block_index END,
            reading_progress_block_offset = CASE WHEN :resetReadingProgress THEN 0.0 ELSE reading_progress_block_offset END
        WHERE id = :articleId
        """,
    )
    suspend fun updateSyncedContent(
        articleId: Long,
        remoteId: String?,
        canonicalLink: String?,
        contentFingerprint: String,
        title: String,
        author: String?,
        summary: String,
        bodyHtml: String,
        bodyPlainText: String,
        coverImageUrl: String?,
        publishedAt: Long?,
        effectiveDate: Long,
        resetReadingProgress: Boolean,
    )

    @Query("DELETE FROM articles WHERE feed_id = :feedId AND is_starred = 0")
    suspend fun deleteUnstarredByFeedId(feedId: Long): Int

    @Query(
        """
        UPDATE articles
        SET feed_id = NULL,
            origin_feed_title = :originFeedTitle,
            origin_canonical_url = :originCanonicalUrl,
            origin_site_url = :originSiteUrl
        WHERE feed_id = :feedId
          AND is_starred = 1
        """,
    )
    suspend fun detachStarredByFeedId(
        feedId: Long,
        originFeedTitle: String,
        originCanonicalUrl: String,
        originSiteUrl: String?,
    ): Int

    @Query(
        """
        UPDATE articles
        SET feed_id = :feedId,
            origin_feed_title = NULL,
            origin_canonical_url = NULL,
            origin_site_url = NULL
        WHERE feed_id IS NULL
          AND origin_canonical_url = :canonicalUrl
        """,
    )
    suspend fun reattachDetachedByCanonicalUrl(
        feedId: Long,
        canonicalUrl: String,
    ): Int

    @Query("DELETE FROM articles WHERE id = :articleId AND feed_id IS NULL")
    suspend fun deleteDetachedById(articleId: Long): Int

    @Query(
        """
        $ARTICLE_CARD_SELECT
        WHERE a.feed_id IS NOT NULL
          AND a.is_read = 0
        ORDER BY a.effective_date DESC, a.id DESC
        """,
    )
    fun pagingUnreadArticles(): PagingSource<Int, ArticleCardRow>

    @Query(
        """
        $ARTICLE_CARD_SELECT
        WHERE a.feed_id IS NOT NULL
          AND (a.is_read = 0 OR a.id IN (:retainedArticleIds))
        ORDER BY a.effective_date DESC, a.id DESC
        """,
    )
    fun pagingUnreadArticlesWithRetained(retainedArticleIds: List<Long>): PagingSource<Int, ArticleCardRow>

    @Query(
        """
        $ARTICLE_CARD_SELECT
        WHERE a.feed_id IS NOT NULL
        ORDER BY a.effective_date DESC, a.id DESC
        """,
    )
    fun pagingAllArticles(): PagingSource<Int, ArticleCardRow>

    @Query(
        """
        $ARTICLE_CARD_SELECT
        WHERE f.folder_id = :folderId
          AND a.is_read = 0
        ORDER BY a.effective_date DESC, a.id DESC
        """,
    )
    fun pagingFolderUnreadArticles(folderId: Long): PagingSource<Int, ArticleCardRow>

    @Query(
        """
        $ARTICLE_CARD_SELECT
        WHERE f.folder_id = :folderId
          AND (a.is_read = 0 OR a.id IN (:retainedArticleIds))
        ORDER BY a.effective_date DESC, a.id DESC
        """,
    )
    fun pagingFolderUnreadArticlesWithRetained(
        folderId: Long,
        retainedArticleIds: List<Long>,
    ): PagingSource<Int, ArticleCardRow>

    @Query(
        """
        $ARTICLE_CARD_SELECT
        WHERE f.folder_id = :folderId
        ORDER BY a.effective_date DESC, a.id DESC
        """,
    )
    fun pagingFolderAllArticles(folderId: Long): PagingSource<Int, ArticleCardRow>

    @Query(
        """
        $ARTICLE_CARD_SELECT
        WHERE a.feed_id = :feedId
          AND a.is_read = 0
        ORDER BY a.effective_date DESC, a.id DESC
        """,
    )
    fun pagingFeedUnreadArticles(feedId: Long): PagingSource<Int, ArticleCardRow>

    @Query(
        """
        $ARTICLE_CARD_SELECT
        WHERE a.feed_id = :feedId
          AND (a.is_read = 0 OR a.id IN (:retainedArticleIds))
        ORDER BY a.effective_date DESC, a.id DESC
        """,
    )
    fun pagingFeedUnreadArticlesWithRetained(
        feedId: Long,
        retainedArticleIds: List<Long>,
    ): PagingSource<Int, ArticleCardRow>

    @Query(
        """
        $ARTICLE_CARD_SELECT
        WHERE a.feed_id = :feedId
        ORDER BY a.effective_date DESC, a.id DESC
        """,
    )
    fun pagingFeedAllArticles(feedId: Long): PagingSource<Int, ArticleCardRow>

    @Query(
        """
        $ARTICLE_CARD_SELECT
        WHERE a.is_starred = 1
        ORDER BY a.starred_at DESC, a.id DESC
        """,
    )
    fun pagingStarredArticles(): PagingSource<Int, ArticleCardRow>

    @Query(
        """
        UPDATE articles
        SET is_read = :isRead,
            read_at = :readAt
        WHERE id = :articleId
        """,
    )
    suspend fun updateReadStatus(
        articleId: Long,
        isRead: Boolean,
        readAt: Long?,
    ): Int

    @Query(
        """
        UPDATE articles
        SET is_starred = :isStarred,
            starred_at = :starredAt
        WHERE id = :articleId
        """,
    )
    suspend fun updateStarredStatus(
        articleId: Long,
        isStarred: Boolean,
        starredAt: Long?,
    ): Int

    @Query(
        """
        UPDATE articles
        SET reading_progress_block_index = :blockIndex,
            reading_progress_block_offset = :blockOffsetFraction
        WHERE id = :articleId
        """,
    )
    suspend fun updateReadingProgress(
        articleId: Long,
        blockIndex: Int,
        blockOffsetFraction: Float,
    ): Int

    @Query(
        """
        UPDATE articles
        SET is_read = 1,
            read_at = :readAt
        WHERE feed_id IS NOT NULL
          AND is_read = 0
          AND fetched_at <= :cutoffEpochMillis
        """,
    )
    suspend fun markAllUnreadAsRead(
        cutoffEpochMillis: Long,
        readAt: Long,
    ): Int

    @Query(
        """
        UPDATE articles
        SET is_read = 1,
            read_at = :readAt
        WHERE feed_id = :feedId
          AND is_read = 0
          AND fetched_at <= :cutoffEpochMillis
        """,
    )
    suspend fun markFeedUnreadAsRead(
        feedId: Long,
        cutoffEpochMillis: Long,
        readAt: Long,
    ): Int

    @Query(
        """
        UPDATE articles
        SET is_read = 1,
            read_at = :readAt
        WHERE is_read = 0
          AND fetched_at <= :cutoffEpochMillis
          AND feed_id IN (SELECT id FROM feeds WHERE folder_id = :folderId)
        """,
    )
    suspend fun markFolderUnreadAsRead(
        folderId: Long,
        cutoffEpochMillis: Long,
        readAt: Long,
    ): Int

    @Query("SELECT COUNT(*) FROM articles WHERE feed_id IS NOT NULL AND is_read = 0")
    fun observeUnreadCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM articles WHERE feed_id IS NOT NULL")
    fun observeTotalCount(): Flow<Int>

    @Query(
        """
        SELECT COUNT(*)
        FROM articles a
        INNER JOIN feeds f ON a.feed_id = f.id
        WHERE f.folder_id = :folderId
          AND a.is_read = 0
        """,
    )
    fun observeFolderUnreadCount(folderId: Long): Flow<Int>

    @Query(
        """
        SELECT COUNT(*)
        FROM articles a
        INNER JOIN feeds f ON a.feed_id = f.id
        WHERE f.folder_id = :folderId
        """,
    )
    fun observeFolderTotalCount(folderId: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM articles WHERE feed_id = :feedId AND is_read = 0")
    fun observeFeedUnreadCount(feedId: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM articles WHERE feed_id = :feedId")
    fun observeFeedTotalCount(feedId: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM articles WHERE is_starred = 1")
    fun observeStarredCount(): Flow<Int>

    private companion object {
        const val ARTICLE_CARD_SELECT = """
            SELECT
                a.id AS id,
                a.feed_id AS feed_id,
                COALESCE(NULLIF(TRIM(f.custom_title), ''), f.remote_title, a.origin_feed_title, '') AS feed_display_title,
                f.favicon_url AS feed_favicon_url,
                a.canonical_link AS canonical_link,
                a.title AS title,
                a.summary AS summary,
                a.cover_image_url AS cover_image_url,
                a.effective_date AS effective_date,
                a.is_read AS is_read,
                a.is_starred AS is_starred
            FROM articles a
            LEFT JOIN feeds f ON a.feed_id = f.id
        """
    }
}
