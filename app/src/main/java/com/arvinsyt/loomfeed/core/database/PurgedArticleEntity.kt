package com.arvinsyt.loomfeed.core.database

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey

@Entity(
    tableName = "purged_articles",
    foreignKeys = [
        ForeignKey(
            entity = FeedEntity::class,
            parentColumns = ["id"],
            childColumns = ["feed_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["feed_id", "remote_id"]),
        Index(value = ["feed_id", "canonical_link"]),
        Index(value = ["feed_id", "content_fingerprint"]),
        Index(value = ["feed_id", "purged_at"]),
    ],
)
data class PurgedArticleEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "feed_id")
    val feedId: Long,
    @ColumnInfo(name = "remote_id")
    val remoteId: String?,
    @ColumnInfo(name = "canonical_link")
    val canonicalLink: String?,
    @ColumnInfo(name = "content_fingerprint")
    val contentFingerprint: String,
    @ColumnInfo(name = "purged_at")
    val purgedAt: Long,
)
