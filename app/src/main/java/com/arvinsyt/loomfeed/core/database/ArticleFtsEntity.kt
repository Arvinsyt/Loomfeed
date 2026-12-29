package com.arvinsyt.loomfeed.core.database

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Fts5
import androidx.room3.FtsOptions
import androidx.room3.PrimaryKey

@Fts5(tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "article_fts")
data class ArticleFtsEntity(
    @PrimaryKey
    @ColumnInfo(name = "rowid")
    val rowId: Long,
    @ColumnInfo(name = "title_tokens")
    val titleTokens: String,
    @ColumnInfo(name = "feed_title_tokens")
    val feedTitleTokens: String,
    @ColumnInfo(name = "author_tokens")
    val authorTokens: String,
    @ColumnInfo(name = "body_tokens")
    val bodyTokens: String,
)
