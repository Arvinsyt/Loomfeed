package com.arvinsyt.loomfeed.core.model

enum class FeedErrorCode {
    INVALID_URL,
    OFFLINE,
    HTTP_ERROR,
    NETWORK_ERROR,
    RESPONSE_TOO_LARGE,
    PARSE_ERROR,
    REDIRECT_COLLISION,
    NO_FEEDS_FOUND,
}

sealed interface SubscribeResult {
    data class Subscribed(
        val feed: Feed,
        val insertedArticleCount: Int,
    ) : SubscribeResult

    data class AlreadySubscribed(
        val existingFeed: Feed,
    ) : SubscribeResult

    data class Failure(
        val code: FeedErrorCode,
        val detail: String? = null,
    ) : SubscribeResult
}

sealed interface SyncSingleResult {
    data class Updated(
        val feedId: Long,
        val insertedCount: Int,
        val updatedCount: Int,
    ) : SyncSingleResult

    data class NotModified(
        val feedId: Long,
    ) : SyncSingleResult

    data class Offline(
        val feedId: Long,
    ) : SyncSingleResult

    data class Failed(
        val feedId: Long,
        val code: FeedErrorCode,
        val detail: String? = null,
    ) : SyncSingleResult

    data class NotFound(
        val feedId: Long,
    ) : SyncSingleResult
}

sealed interface SyncBatchResult {
    data object Offline : SyncBatchResult

    data class Completed(
        val syncedFeedCount: Int,
        val failedFeedCount: Int,
        val insertedArticleCount: Int,
        val skippedBackoffFeedCount: Int = 0,
    ) : SyncBatchResult
}
