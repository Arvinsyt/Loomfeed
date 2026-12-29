package com.arvinsyt.loomfeed.core.feed

data class ParsedFeed(
    val title: String,
    val siteUrl: String?,
    val iconUrl: String?,
    val articles: List<ParsedArticle>,
)

data class ParsedArticle(
    val remoteId: String?,
    val canonicalLink: String?,
    val baseUrl: String?,
    val title: String,
    val author: String?,
    val rawSummary: String?,
    val rawBodyHtml: String?,
    val mediaCoverUrl: String?,
    val publishedAtEpochMillis: Long?,
)

sealed interface FeedParseResult {
    data class Success(val feed: ParsedFeed) : FeedParseResult
    data class Failure(val reason: String) : FeedParseResult
}
