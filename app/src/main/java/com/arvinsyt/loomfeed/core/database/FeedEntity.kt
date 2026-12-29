package com.arvinsyt.loomfeed.core.database

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey

@Entity(
    tableName = "feeds",
    foreignKeys = [
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folder_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["canonical_url"], unique = true),
        Index(value = ["folder_id"]),
    ],
)
data class FeedEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "canonical_url")
    val canonicalUrl: String,
    @ColumnInfo(name = "site_url")
    val siteUrl: String? = null,
    @ColumnInfo(name = "remote_title")
    val remoteTitle: String,
    @ColumnInfo(name = "custom_title")
    val customTitle: String? = null,
    @ColumnInfo(name = "folder_id")
    val folderId: Long? = null,
    @ColumnInfo(name = "favicon_url")
    val faviconUrl: String? = null,
    @ColumnInfo(name = "etag")
    val etag: String? = null,
    @ColumnInfo(name = "last_modified")
    val lastModified: String? = null,
    @ColumnInfo(name = "feed_status")
    val feedStatus: String,
    @ColumnInfo(name = "consecutive_failures")
    val consecutiveFailures: Int,
    @ColumnInfo(name = "last_error_code")
    val lastErrorCode: String? = null,
    @ColumnInfo(name = "last_error_summary")
    val lastErrorSummary: String? = null,
    @ColumnInfo(name = "last_error_detail")
    val lastErrorDetail: String? = null,
    @ColumnInfo(name = "backoff_until")
    val backoffUntil: Long? = null,
    @ColumnInfo(name = "last_synced_at")
    val lastSyncedAt: Long? = null,
    @ColumnInfo(name = "last_success_sync_at")
    val lastSuccessSyncAt: Long? = null,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
)
