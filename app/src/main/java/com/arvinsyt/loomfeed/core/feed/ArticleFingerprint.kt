package com.arvinsyt.loomfeed.core.feed

import java.security.MessageDigest

object ArticleFingerprint {

    private val WHITESPACE_REGEX = Regex("\\s+")

    fun compute(
        title: String,
        bodyPlainText: String,
        canonicalLink: String?,
    ): String {
        val normalizedTitle = title.trim().replace(WHITESPACE_REGEX, " ").lowercase()
        val normalizedBody = bodyPlainText.trim().replace(WHITESPACE_REGEX, " ").take(512).lowercase()
        val normalizedLink = canonicalLink.orEmpty().trim().lowercase()
        val payload = "$normalizedTitle\u0000$normalizedBody\u0000$normalizedLink"
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
        return digest.joinToString(separator = "") { byte -> "%02x".format(byte) }
    }
}
