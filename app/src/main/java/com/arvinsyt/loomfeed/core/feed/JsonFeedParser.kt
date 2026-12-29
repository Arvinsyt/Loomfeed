package com.arvinsyt.loomfeed.core.feed

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URI
import java.util.Locale

internal object JsonFeedParser {

    private val json = Json {
        isLenient = true
        ignoreUnknownKeys = true
    }

    fun parse(rawJson: String, sourceUrl: String): FeedParseResult {
        val root = try {
            json.parseToJsonElement(rawJson) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return FeedParseResult.Failure("Invalid JSON payload")

        val version = root.stringOrNull("version")?.lowercase(Locale.ROOT)
        if (version == null ||
            (!version.startsWith("https://jsonfeed.org/version/1") &&
                !version.startsWith("http://jsonfeed.org/version/1"))
        ) {
            return FeedParseResult.Failure("Unsupported JSON Feed version: ${version ?: "missing"}")
        }

        val siteUrl = root.stringOrNull("home_page_url")?.let { UrlNormalizer.resolveUrl(sourceUrl, it) }
        val baseUrl = siteUrl ?: sourceUrl
        val title = root.stringOrNull("title")?.takeIf { it.isNotBlank() } ?: fallbackFeedTitle(sourceUrl)
        val iconUrl = selectFeedIcon(root, baseUrl)
        val feedAuthor = extractAuthors(root)

        val itemsArray = root["items"] as? JsonArray ?: JsonArray(emptyList())
        val articles = itemsArray.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            parseItem(obj, baseUrl = baseUrl, fallbackAuthor = feedAuthor)
        }

        return FeedParseResult.Success(
            ParsedFeed(
                title = title,
                siteUrl = siteUrl,
                iconUrl = iconUrl,
                articles = articles,
            ),
        )
    }

    private fun parseItem(
        item: JsonObject,
        baseUrl: String,
        fallbackAuthor: String?,
    ): ParsedArticle {
        val remoteId = item.primitiveContentOrNull("id")
        val canonicalLink = (item.stringOrNull("url") ?: item.stringOrNull("external_url"))
            ?.let { UrlNormalizer.resolveUrl(baseUrl, it) }
        val title = item.stringOrNull("title").orEmpty()
        val author = extractAuthors(item) ?: fallbackAuthor
        val summary = item.stringOrNull("summary")
        val contentHtml = item.stringOrNull("content_html")
        val contentText = item.stringOrNull("content_text")
        val bodyHtml = contentHtml ?: contentText?.let { plainTextToHtml(it) } ?: summary
        val mediaCoverUrl = selectItemCover(item, baseUrl)
        val publishedAt = FeedDateParser.parseToEpochMillis(
            item.stringOrNull("date_published") ?: item.stringOrNull("date_modified"),
        )

        return ParsedArticle(
            remoteId = remoteId,
            canonicalLink = canonicalLink,
            baseUrl = canonicalLink ?: baseUrl,
            title = title,
            author = author,
            rawSummary = summary,
            rawBodyHtml = bodyHtml,
            mediaCoverUrl = mediaCoverUrl,
            publishedAtEpochMillis = publishedAt,
        )
    }

    private fun selectFeedIcon(root: JsonObject, baseUrl: String): String? {
        val candidates = listOfNotNull(
            root.stringOrNull("favicon"),
            root.stringOrNull("icon"),
        )
        for (candidate in candidates) {
            val resolved = UrlNormalizer.resolveUrl(baseUrl, candidate) ?: continue
            if (!isSvgOrDataUri(resolved)) return resolved
        }
        return null
    }

    private fun selectItemCover(item: JsonObject, baseUrl: String): String? {
        val directCandidates = listOfNotNull(
            item.stringOrNull("image"),
            item.stringOrNull("banner_image"),
        )
        for (candidate in directCandidates) {
            val resolved = UrlNormalizer.resolveUrl(baseUrl, candidate) ?: continue
            if (!isSvgOrDataUri(resolved)) return resolved
        }

        val attachments = item["attachments"] as? JsonArray ?: return null
        for (element in attachments) {
            val attachment = element as? JsonObject ?: continue
            val mimeType = attachment.stringOrNull("mime_type")?.lowercase(Locale.ROOT) ?: continue
            if (!mimeType.startsWith("image/") || mimeType == "image/svg+xml") continue
            val resolved = attachment.stringOrNull("url")?.let { UrlNormalizer.resolveUrl(baseUrl, it) }
                ?: continue
            if (!isSvgOrDataUri(resolved)) return resolved
        }
        return null
    }

    private fun extractAuthors(container: JsonObject): String? {
        val authorsArray = container["authors"] as? JsonArray
        if (authorsArray != null) {
            val names = authorsArray.mapNotNull { el ->
                (el as? JsonObject)?.stringOrNull("name")
            }
            if (names.isNotEmpty()) {
                return names.joinToString(", ")
            }
        }
        val legacyAuthor = container["author"] as? JsonObject
        return legacyAuthor?.stringOrNull("name")
    }

    private fun plainTextToHtml(text: String): String {
        val escaped = buildString(text.length) {
            for (ch in text) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    else -> append(ch)
                }
            }
        }
        val paragraphs = escaped.split(Regex("""\r?\n\s*\r?\n"""))
            .map { it.trim().replace(Regex("""\r?\n"""), "<br/>") }
            .filter { it.isNotEmpty() }
        return if (paragraphs.isEmpty()) "" else paragraphs.joinToString("") { "<p>$it</p>" }
    }

    private fun isSvgOrDataUri(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        if (lower.startsWith("data:")) return true
        val path = runCatching { URI(url).path?.lowercase(Locale.ROOT).orEmpty() }.getOrDefault("")
        return path.endsWith(".svg") || path.endsWith(".svgz")
    }

    private fun fallbackFeedTitle(sourceUrl: String): String =
        runCatching { URI(sourceUrl).host?.takeIf { it.isNotBlank() } }.getOrNull() ?: sourceUrl

    private fun JsonObject.stringOrNull(key: String): String? =
        (this[key] as? JsonPrimitive)
            ?.takeIf { it.isString }
            ?.contentOrNull
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    private fun JsonObject.primitiveContentOrNull(key: String): String? {
        val element: JsonElement = this[key] ?: return null
        val primitive = element as? JsonPrimitive ?: return null
        return primitive.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    }
}
