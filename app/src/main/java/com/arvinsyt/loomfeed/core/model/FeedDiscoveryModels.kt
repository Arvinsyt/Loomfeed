package com.arvinsyt.loomfeed.core.model

data class DiscoveredFeedCandidate(
    val canonicalUrl: String,
    val title: String,
    val siteUrl: String? = null,
    val faviconUrl: String? = null,
    val isCommentFeed: Boolean = false,
    val isAlreadySubscribed: Boolean = false,
    val isPreselected: Boolean = false,
    val isPreflighted: Boolean = false,
)

sealed interface FeedDiscoveryResult {
    data class Discovered(
        val candidates: List<DiscoveredFeedCandidate>,
    ) : FeedDiscoveryResult

    data class Failure(
        val code: FeedErrorCode,
        val detail: String? = null,
    ) : FeedDiscoveryResult
}

data class SubscribeBatchResult(
    val subscribed: List<SubscribeResult.Subscribed>,
    val alreadySubscribed: List<SubscribeResult.AlreadySubscribed>,
    val failures: List<SubscribeResult.Failure>,
) {
    val totalInsertedArticleCount: Int
        get() = subscribed.sumOf { it.insertedArticleCount }
}
