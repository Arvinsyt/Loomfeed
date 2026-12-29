package com.arvinsyt.loomfeed.core.model

data class Feed(
    val id: Long = 0L,
    val canonicalUrl: String,
    val siteUrl: String? = null,
    val remoteTitle: String,
    val customTitle: String? = null,
    val folderId: Long? = null,
    val faviconUrl: String? = null,
    val etag: String? = null,
    val lastModified: String? = null,
    val status: FeedStatus = FeedStatus.HEALTHY,
    val consecutiveFailures: Int = 0,
    val lastErrorCode: FeedErrorCode? = null,
    val lastErrorSummary: String? = null,
    val lastErrorDetail: String? = null,
    val backoffUntilEpochMillis: Long? = null,
    val lastSyncedAtEpochMillis: Long? = null,
    val lastSuccessSyncAtEpochMillis: Long? = null,
    val createdAtEpochMillis: Long,
) {
    val displayTitle: String
        get() = customTitle?.takeIf { it.isNotBlank() } ?: remoteTitle
}
