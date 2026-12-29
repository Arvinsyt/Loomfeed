package com.arvinsyt.loomfeed.core.database

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface FeedDao {

    @Query("SELECT * FROM feeds ORDER BY id ASC")
    suspend fun getAll(): List<FeedEntity>

    @Query("SELECT * FROM feeds WHERE id = :feedId LIMIT 1")
    suspend fun getById(feedId: Long): FeedEntity?

    @Query("SELECT * FROM feeds WHERE canonical_url = :canonicalUrl LIMIT 1")
    suspend fun getByCanonicalUrl(canonicalUrl: String): FeedEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(feed: FeedEntity): Long

    @Update
    suspend fun update(feed: FeedEntity)

    @Query("SELECT COUNT(*) FROM feeds")
    fun observeCount(): Flow<Int>
}
