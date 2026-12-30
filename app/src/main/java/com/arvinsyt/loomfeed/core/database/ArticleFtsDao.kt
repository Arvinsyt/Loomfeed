package com.arvinsyt.loomfeed.core.database

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query

@Dao
interface ArticleFtsDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(articleFts: ArticleFtsEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<ArticleFtsEntity>)

    @Query(
        "SELECT rowid FROM article_fts WHERE article_fts MATCH :matchQuery " +
            "ORDER BY bm25(article_fts, 10.0, 5.0, 3.0, 1.0)",
    )
    suspend fun searchRowIds(matchQuery: String): List<Long>

    @Query("DELETE FROM article_fts WHERE rowid = :rowId")
    suspend fun deleteByRowId(rowId: Long)

    @Query("DELETE FROM article_fts WHERE rowid IN (:rowIds)")
    suspend fun deleteByRowIds(rowIds: List<Long>)

    @Query("SELECT sqlite_version()")
    suspend fun sqliteVersion(): String
}
