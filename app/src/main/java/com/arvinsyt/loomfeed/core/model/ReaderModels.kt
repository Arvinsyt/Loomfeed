package com.arvinsyt.loomfeed.core.model

import kotlinx.serialization.Serializable

data class ReadingProgress(
    val blockIndex: Int = 0,
    val blockOffsetFraction: Float = 0f,
) {
    val hasSavedPosition: Boolean
        get() = blockIndex > 0 || blockOffsetFraction > 0f

    fun normalized(): ReadingProgress = ReadingProgress(
        blockIndex = blockIndex.coerceAtLeast(0),
        blockOffsetFraction = if (blockOffsetFraction.isFinite()) {
            blockOffsetFraction.coerceIn(0f, 1f)
        } else {
            0f
        },
    )

    companion object {
        val ZERO = ReadingProgress(blockIndex = 0, blockOffsetFraction = 0f)
    }
}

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
    val readingProgress: ReadingProgress
        get() = ReadingProgress(
            blockIndex = article.readingProgressBlockIndex,
            blockOffsetFraction = article.readingProgressBlockOffset,
        ).normalized()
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

    @Serializable
    data class SearchResults(
        val rawQuery: String,
        val scope: SearchScope = SearchScope.All,
    ) : ReaderQueueSource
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
