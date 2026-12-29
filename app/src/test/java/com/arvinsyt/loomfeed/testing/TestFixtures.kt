package com.arvinsyt.loomfeed.testing

import com.arvinsyt.loomfeed.core.model.Article

internal fun sampleArticle(
    feedId: Long,
    title: String,
    fetchedAt: Long,
    effectiveDate: Long,
    isRead: Boolean = false,
    readAt: Long? = null,
    isStarred: Boolean = false,
    starredAt: Long? = null,
): Article = Article(
    feedId = feedId,
    remoteId = "guid-$title",
    canonicalLink = "https://example.com/$title",
    contentFingerprint = "fp-$title",
    title = title,
    summary = "摘要-$title",
    bodyHtml = "<p>$title</p>",
    bodyPlainText = title,
    fetchedAtEpochMillis = fetchedAt,
    effectiveDateEpochMillis = effectiveDate,
    isRead = isRead,
    readAtEpochMillis = readAt,
    isStarred = isStarred,
    starredAtEpochMillis = starredAt,
)
