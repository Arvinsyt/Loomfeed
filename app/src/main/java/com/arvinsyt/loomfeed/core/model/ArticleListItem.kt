package com.arvinsyt.loomfeed.core.model

data class ArticleListItem(
    val id: Long,
    val feedId: Long?,
    val feedDisplayTitle: String,
    val feedFaviconUrl: String?,
    val canonicalLink: String? = null,
    val title: String,
    val summary: String,
    val coverImageUrl: String?,
    val effectiveDateEpochMillis: Long,
    val isRead: Boolean,
    val isStarred: Boolean,
) {
    val isDetached: Boolean
        get() = feedId == null
}
