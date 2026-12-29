package com.arvinsyt.loomfeed.core.database

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey

@Entity(
    tableName = "articles",
    foreignKeys = [
        ForeignKey(
            entity = FeedEntity::class,
            parentColumns = ["id"],
            childColumns = ["feed_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["effective_date"], orders = [Index.Order.DESC]),
        Index(value = ["is_read", "effective_date"], orders = [Index.Order.ASC, Index.Order.DESC]),
        Index(value = ["is_starred", "starred_at"], orders = [Index.Order.ASC, Index.Order.DESC]),
        Index(value = ["feed_id", "remote_id"]),
        Index(value = ["feed_id", "canonical_link"]),
        Index(value = ["feed_id", "content_fingerprint"]),
        Index(value = ["is_read", "is_starred", "read_at"]),
    ],
)
data class ArticleEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "feed_id")
    val feedId: Long? = null,
    @ColumnInfo(name = "origin_feed_title")
    val originFeedTitle: String? = null,
    @ColumnInfo(name = "origin_canonical_url")
    val originCanonicalUrl: String? = null,
    @ColumnInfo(name = "origin_site_url")
    val originSiteUrl: String? = null,
    @ColumnInfo(name = "remote_id")
    val remoteId: String? = null,
    @ColumnInfo(name = "canonical_link")
    val canonicalLink: String? = null,
    @ColumnInfo(name = "content_fingerprint")
    val contentFingerprint: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "author")
    val author: String? = null,
    @ColumnInfo(name = "summary")
    val summary: String,
    @ColumnInfo(name = "body_html")
    val bodyHtml: String,
    @ColumnInfo(name = "body_plain_text")
    val bodyPlainText: String,
    @ColumnInfo(name = "cover_image_url")
    val coverImageUrl: String? = null,
    @ColumnInfo(name = "published_at")
    val publishedAt: Long? = null,
    @ColumnInfo(name = "fetched_at")
    val fetchedAt: Long,
    @ColumnInfo(name = "effective_date")
    val effectiveDate: Long,
    @ColumnInfo(name = "is_read")
    val isRead: Boolean,
    @ColumnInfo(name = "read_at")
    val readAt: Long? = null,
    @ColumnInfo(name = "is_starred")
    val isStarred: Boolean,
    @ColumnInfo(name = "starred_at")
    val starredAt: Long? = null,
    @ColumnInfo(name = "reading_progress_block_index")
    val readingProgressBlockIndex: Int,
    @ColumnInfo(name = "reading_progress_block_offset")
    val readingProgressBlockOffset: Float,
)
