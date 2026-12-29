package com.arvinsyt.loomfeed.core.model

data class FeedDirectoryItem(
    val feed: Feed,
    val unreadCount: Int,
)

sealed interface ArticleListScope {
    data object All : ArticleListScope
    data class Folder(val folderId: Long) : ArticleListScope
    data class Feed(val feedId: Long) : ArticleListScope
}

fun ArticleListScope.toMarkAllAsReadScope(): MarkAllAsReadScope = when (this) {
    ArticleListScope.All -> MarkAllAsReadScope.All
    is ArticleListScope.Folder -> MarkAllAsReadScope.Folder(folderId)
    is ArticleListScope.Feed -> MarkAllAsReadScope.Feed(feedId)
}

sealed interface FolderMutationResult {
    data class Success(val folder: Folder) : FolderMutationResult
    data object BlankName : FolderMutationResult
    data object DuplicateName : FolderMutationResult
    data object NotFound : FolderMutationResult
}

sealed interface UpdateFeedResult {
    data class Updated(val feed: Feed) : UpdateFeedResult
    data object NotFound : UpdateFeedResult
    data object FolderNotFound : UpdateFeedResult
}
