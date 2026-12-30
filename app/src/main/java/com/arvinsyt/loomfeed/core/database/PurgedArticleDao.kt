package com.arvinsyt.loomfeed.core.database

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query

@Dao
interface PurgedArticleDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(entries: List<PurgedArticleEntity>): List<Long>

    @Query("SELECT * FROM purged_articles WHERE feed_id = :feedId ORDER BY id ASC")
    suspend fun getByFeedId(feedId: Long): List<PurgedArticleEntity>

    @Query("DELETE FROM purged_articles WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>): Int
}
