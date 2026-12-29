package com.arvinsyt.loomfeed.core.model

data class Article(
    val id: Long = 0L,
    val feedId: Long?,
    val originFeedTitle: String? = null,
    val originCanonicalUrl: String? = null,
    val originSiteUrl: String? = null,
    val remoteId: String? = null,
    val canonicalLink: String? = null,
    val contentFingerprint: String,
    val title: String,
    val author: String? = null,
    val summary: String,
    val bodyHtml: String,
    val bodyPlainText: String,
    val coverImageUrl: String? = null,
    val publishedAtEpochMillis: Long? = null,
    val fetchedAtEpochMillis: Long,
    val effectiveDateEpochMillis: Long,
    val isRead: Boolean = false,
    val readAtEpochMillis: Long? = null,
    val isStarred: Boolean = false,
    val starredAtEpochMillis: Long? = null,
    val readingProgressBlockIndex: Int = 0,
    val readingProgressBlockOffset: Float = 0f,
) {
    val isDetached: Boolean
        get() = feedId == null
}
