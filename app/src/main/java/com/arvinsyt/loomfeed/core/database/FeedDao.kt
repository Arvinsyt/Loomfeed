package com.arvinsyt.loomfeed.core.database

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Embedded
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Update
import kotlinx.coroutines.flow.Flow

data class FeedWithUnreadCountRow(
    @Embedded
    val feed: FeedEntity,
    @ColumnInfo(name = "unread_count")
    val unreadCount: Int,
)

@Dao
interface FeedDao {

    @Query("SELECT * FROM feeds ORDER BY id ASC")
    suspend fun getAll(): List<FeedEntity>

    @Query("SELECT * FROM feeds WHERE id = :feedId LIMIT 1")
    suspend fun getById(feedId: Long): FeedEntity?

    @Query("SELECT * FROM feeds WHERE id = :feedId LIMIT 1")
    fun observeById(feedId: Long): Flow<FeedEntity?>

    @Query("SELECT * FROM feeds WHERE folder_id = :folderId ORDER BY id ASC")
    suspend fun getByFolderId(folderId: Long): List<FeedEntity>

    @Query("SELECT * FROM feeds WHERE canonical_url = :canonicalUrl LIMIT 1")
    suspend fun getByCanonicalUrl(canonicalUrl: String): FeedEntity?

    @Query(
        """
        SELECT f.*,
               COALESCE(SUM(CASE WHEN a.is_read = 0 THEN 1 ELSE 0 END), 0) AS unread_count
        FROM feeds f
        LEFT JOIN articles a ON a.feed_id = f.id
        GROUP BY f.id
        ORDER BY COALESCE(NULLIF(TRIM(f.custom_title), ''), f.remote_title) COLLATE NOCASE ASC, f.id ASC
        """,
    )
    fun observeAllWithUnreadCounts(): Flow<List<FeedWithUnreadCountRow>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(feed: FeedEntity): Long

    @Update
    suspend fun update(feed: FeedEntity)

    @Query(
        """
        UPDATE feeds
        SET custom_title = :customTitle,
            folder_id = :folderId
        WHERE id = :feedId
        """,
    )
    suspend fun updateMetadata(
        feedId: Long,
        customTitle: String?,
        folderId: Long?,
    ): Int

    @Query("DELETE FROM feeds WHERE id = :feedId")
    suspend fun deleteById(feedId: Long): Int

    @Query("SELECT COUNT(*) FROM feeds")
    fun observeCount(): Flow<Int>
}
