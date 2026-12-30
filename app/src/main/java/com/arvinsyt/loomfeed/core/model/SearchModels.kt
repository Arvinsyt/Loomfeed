package com.arvinsyt.loomfeed.core.model

import kotlinx.serialization.Serializable

@Serializable
sealed interface SearchScope {
    @Serializable
    data object All : SearchScope

    @Serializable
    data object Starred : SearchScope

    @Serializable
    data class Folder(val folderId: Long) : SearchScope

    @Serializable
    data class Feed(val feedId: Long) : SearchScope
}

data class HighlightSpan(
    val start: Int,
    val end: Int,
) {
    init {
        require(start >= 0 && end > start) {
            "HighlightSpan requires 0 <= start < end, got [$start, $end)"
        }
    }
}

data class HighlightedText(
    val text: String,
    val highlights: List<HighlightSpan> = emptyList(),
)

data class ArticleSearchResult(
    val article: ArticleListItem,
    val titleHighlighted: HighlightedText,
    val feedTitleHighlighted: HighlightedText,
    val authorHighlighted: HighlightedText?,
    val snippetHighlighted: HighlightedText,
)
