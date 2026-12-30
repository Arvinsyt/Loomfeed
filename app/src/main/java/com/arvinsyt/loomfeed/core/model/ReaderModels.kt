package com.arvinsyt.loomfeed.core.model

import kotlinx.serialization.Serializable

data class ReaderArticle(
    val article: Article,
    val feedDisplayTitle: String,
    val feedFaviconUrl: String?,
    val feedSiteUrl: String?,
) {
    val id: Long get() = article.id
    val feedId: Long? get() = article.feedId
    val isDetached: Boolean get() = article.feedId == null
    val title: String get() = article.title
    val author: String? get() = article.author
    val canonicalLink: String? get() = article.canonicalLink
    val summary: String get() = article.summary
    val bodyHtml: String get() = article.bodyHtml
    val effectiveDateEpochMillis: Long get() = article.effectiveDateEpochMillis
    val isRead: Boolean get() = article.isRead
    val isStarred: Boolean get() = article.isStarred
}

@Serializable
sealed interface ReaderQueueSource {
    @Serializable
    data class AllArticles(val filter: FeedFilter) : ReaderQueueSource

    @Serializable
    data class FolderArticles(val folderId: Long, val filter: FeedFilter) : ReaderQueueSource

    @Serializable
    data class FeedArticles(val feedId: Long, val filter: FeedFilter) : ReaderQueueSource

    @Serializable
    data object StarredArticles : ReaderQueueSource
}

data class ReaderQueueItem(
    val articleId: Long,
    val title: String,
)

data class GalleryImage(
    val imageUrl: String,
    val alt: String? = null,
    val caption: String? = null,
    val linkUrl: String? = null,
    val galleryIndex: Int = 0,
)
