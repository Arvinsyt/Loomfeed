package com.arvinsyt.loomfeed.testing

import com.arvinsyt.loomfeed.core.model.Article

internal fun sampleArticle(
    feedId: Long,
    title: String,
    fetchedAt: Long = 1_000L,
    effectiveDate: Long = fetchedAt,
    isRead: Boolean = false,
    readAt: Long? = null,
    isStarred: Boolean = false,
    starredAt: Long? = null,
    author: String? = null,
    bodyHtml: String = "<p>$title</p>",
    canonicalLink: String? = "https://example.com/$title",
): Article = Article(
    feedId = feedId,
    remoteId = "guid-$title",
    canonicalLink = canonicalLink,
    contentFingerprint = "fp-$title",
    title = title,
    author = author,
    summary = "摘要-$title",
    bodyHtml = bodyHtml,
    bodyPlainText = title,
    fetchedAtEpochMillis = fetchedAt,
    effectiveDateEpochMillis = effectiveDate,
    isRead = isRead,
    readAtEpochMillis = readAt,
    isStarred = isStarred,
    starredAtEpochMillis = starredAt,
)
