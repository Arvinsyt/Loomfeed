package com.arvinsyt.loomfeed.core.feed

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URI
import java.nio.charset.Charset
import java.util.Locale
import kotlin.math.abs

data class HtmlFeedLink(
    val url: String,
    val title: String?,
    val isCommentFeed: Boolean,
)

data class HtmlHeadMetadata(
    val pageTitle: String?,
    val feedLinks: List<HtmlFeedLink>,
    val bitmapFaviconUrl: String?,
)

object HtmlHeadExtractor {

    private const val MIN_FAVICON_PX = 48
    private const val MAX_FAVICON_PX = 192
    private const val TARGET_FAVICON_PX = 128
    private const val MAX_COMMON_FALLBACK_URLS = 8

    private val FEED_MIME_TYPES = setOf(
        "application/rss+xml",
        "application/atom+xml",
        "application/feed+json",
        "application/rdf+xml",
        "application/json",
    )

    private val GENERIC_XML_MIME_TYPES = setOf(
        "application/xml",
        "text/xml",
    )

    private val NON_FEED_LINK_HINTS = listOf(
        "oembed",
        "opensearch",
        "wlwmanifest",
        "rsd",
        "sitemap",
    )

    private val COMMENT_URL_HINTS = listOf(
        "/comments/feed",
        "/comments/rss",
        "/comments/atom",
        "comments.xml",
        "comments-rss",
        "comments_rss",
        "feed=comments-rss",
        "comment-feed",
    )

    private val COMMENT_TITLE_HINTS = listOf(
        "comments feed",
        "comments for",
        "» comments",
        "评论订阅",
        "所有评论",
        "的评论",
        "最新评论",
    )

    private val ROOT_COMMON_FEED_PATHS = listOf(
        "/feed",
        "/feed.xml",
        "/rss.xml",
        "/atom.xml",
        "/rss",
        "/feed.json",
        "/index.xml",
    )

    private val SUBPATH_COMMON_FEED_SUFFIXES = listOf(
        "feed",
        "rss.xml",
        "atom.xml",
    )

    private val META_CHARSET_REGEX = Regex(
        """<meta[^>]+charset\s*=\s*["']?\s*([a-zA-Z0-9._-]+)""",
        RegexOption.IGNORE_CASE,
    )

    private val ICON_SIZE_REGEX = Regex("""(\d+)\s*[xX]\s*(\d+)""")

    fun extract(
        bytes: ByteArray,
        pageUrl: String,
        contentTypeCharset: String? = null,
    ): HtmlHeadMetadata {
        if (bytes.isEmpty()) {
            return HtmlHeadMetadata(pageTitle = null, feedLinks = emptyList(), bitmapFaviconUrl = null)
        }

        val normalizedPageUrl = UrlNormalizer.normalize(pageUrl) ?: pageUrl
        val html = decodeHtmlBytes(bytes, contentTypeCharset)
        val document = Jsoup.parse(html, normalizedPageUrl)

        val headElement = document.head()
        val baseHref = headElement.selectFirst("base[href]")?.attr("href")?.trim()
        val effectiveBase = UrlNormalizer.resolveUrl(normalizedPageUrl, baseHref) ?: normalizedPageUrl
        val pageTitle = document.title().trim().takeIf { it.isNotEmpty() }

        val linksScope = if (headElement.childrenSize() > 0) headElement else document
        val feedLinks = extractFeedLinks(linksScope, effectiveBase)
        val bitmapFaviconUrl = extractBestBitmapFavicon(linksScope, effectiveBase)

        return HtmlHeadMetadata(
            pageTitle = pageTitle,
            feedLinks = feedLinks,
            bitmapFaviconUrl = bitmapFaviconUrl,
        )
    }

    fun isCommentFeed(url: String, title: String?): Boolean {
        val lowerUrl = url.lowercase(Locale.ROOT)
        if (COMMENT_URL_HINTS.any { lowerUrl.contains(it) }) return true

        val lowerTitle = title?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (lowerTitle.isEmpty()) return false
        if (COMMENT_TITLE_HINTS.any { lowerTitle.contains(it) }) return true
        return lowerTitle == "comments" || lowerTitle == "评论"
    }

    fun buildCommonFallbackUrls(pageUrl: String): List<String> {
        val normalized = UrlNormalizer.normalize(pageUrl) ?: return emptyList()
        val uri = runCatching { URI(normalized) }.getOrNull() ?: return emptyList()
        val scheme = uri.scheme ?: return emptyList()
        val host = uri.host ?: return emptyList()
        val portSuffix = if (uri.port != -1) ":${uri.port}" else ""
        val origin = "$scheme://$host$portSuffix"

        val candidates = LinkedHashSet<String>()
        val rawPath = uri.rawPath.orEmpty()
        val dirPath = extractDirectoryPrefix(rawPath)
        if (dirPath != null) {
            for (suffix in SUBPATH_COMMON_FEED_SUFFIXES) {
                UrlNormalizer.normalize("$origin$dirPath$suffix")?.let { candidates += it }
            }
        }
        for (path in ROOT_COMMON_FEED_PATHS) {
            UrlNormalizer.normalize("$origin$path")?.let { candidates += it }
        }
        return candidates.take(MAX_COMMON_FALLBACK_URLS)
    }

    private fun extractDirectoryPrefix(rawPath: String): String? {
        val trimmed = rawPath.trim()
        if (trimmed.isEmpty() || trimmed == "/") return null
        val slashIndex = trimmed.lastIndexOf('/')
        val candidateDir = if (trimmed.endsWith("/")) {
            trimmed
        } else if (slashIndex > 0) {
            trimmed.substring(0, slashIndex + 1)
        } else {
            return null
        }
        return candidateDir.takeIf { it != "/" }
    }

    private fun extractFeedLinks(scope: Element, baseUrl: String): List<HtmlFeedLink> {
        val seenUrls = LinkedHashSet<String>()
        val mainLinks = mutableListOf<HtmlFeedLink>()
        val commentLinks = mutableListOf<HtmlFeedLink>()

        for (link in scope.select("link[rel][href]")) {
            val relTokens = link.attr("rel").lowercase(Locale.ROOT).split(Regex("\\s+"))
            if ("alternate" !in relTokens) continue

            val rawType = link.attr("type").substringBefore(';').trim().lowercase(Locale.ROOT)
            if (!isFeedMimeType(rawType, link.attr("href"), link.attr("title"))) continue

            val resolvedUrl = UrlNormalizer.resolveUrl(baseUrl, link.attr("href")) ?: continue
            if (!seenUrls.add(resolvedUrl)) continue

            val title = link.attr("title").trim().takeIf { it.isNotEmpty() }
            val comment = isCommentFeed(resolvedUrl, title)
            val candidate = HtmlFeedLink(
                url = resolvedUrl,
                title = title,
                isCommentFeed = comment,
            )
            if (comment) {
                commentLinks += candidate
            } else {
                mainLinks += candidate
            }
        }

        return mainLinks + commentLinks
    }

    private fun isFeedMimeType(mimeType: String, rawHref: String, rawTitle: String): Boolean {
        if (mimeType.isEmpty()) return false
        val combinedMeta = "$mimeType $rawHref $rawTitle".lowercase(Locale.ROOT)
        if (NON_FEED_LINK_HINTS.any { combinedMeta.contains(it) }) return false
        if (mimeType in FEED_MIME_TYPES) return true
        if (mimeType in GENERIC_XML_MIME_TYPES) {
            val lowerHref = rawHref.lowercase(Locale.ROOT)
            return lowerHref.contains("rss") ||
                lowerHref.contains("atom") ||
                lowerHref.contains("feed")
        }
        return false
    }

    private fun extractBestBitmapFavicon(scope: Element, baseUrl: String): String? {
        var bestSizedUrl: String? = null
        var bestSizedDistance = Int.MAX_VALUE
        var bestSizedDimension = -1
        var unsizedAppleTouchUrl: String? = null

        for (link in scope.select("link[rel][href]")) {
            val relTokens = link.attr("rel").lowercase(Locale.ROOT).split(Regex("\\s+")).toSet()
            val isAppleTouch = "apple-touch-icon" in relTokens || "apple-touch-icon-precomposed" in relTokens
            val isIcon = "icon" in relTokens
            if (!isIcon && !isAppleTouch) continue

            val mimeType = link.attr("type").substringBefore(';').trim().lowercase(Locale.ROOT)
            if (mimeType == "image/svg+xml") continue

            val resolvedUrl = UrlNormalizer.resolveUrl(baseUrl, link.attr("href")) ?: continue
            if (!isBitmapIconUrl(resolvedUrl)) continue

            val sizesAttr = link.attr("sizes").trim()
            if (sizesAttr.isNotEmpty()) {
                val matchedDimensions = ICON_SIZE_REGEX.findAll(sizesAttr).mapNotNull { match ->
                    val width = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                    val height = match.groupValues[2].toIntOrNull() ?: return@mapNotNull null
                    val dim = minOf(width, height)
                    dim.takeIf { it in MIN_FAVICON_PX..MAX_FAVICON_PX }
                }.toList()

                for (dim in matchedDimensions) {
                    val distance = abs(dim - TARGET_FAVICON_PX)
                    if (distance < bestSizedDistance ||
                        (distance == bestSizedDistance && dim > bestSizedDimension)
                    ) {
                        bestSizedDistance = distance
                        bestSizedDimension = dim
                        bestSizedUrl = resolvedUrl
                    }
                }
            } else if (isAppleTouch && unsizedAppleTouchUrl == null) {
                unsizedAppleTouchUrl = resolvedUrl
            }
        }

        return bestSizedUrl ?: unsizedAppleTouchUrl
    }

    private fun isBitmapIconUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        if (lower.startsWith("data:")) return false
        val path = runCatching { URI(url).path?.lowercase(Locale.ROOT).orEmpty() }.getOrDefault("")
        return !path.endsWith(".svg") && !path.endsWith(".svgz")
    }

    private fun decodeHtmlBytes(bytes: ByteArray, contentTypeCharset: String?): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }

        resolveCharset(contentTypeCharset)?.let { return String(bytes, it) }

        val probe = String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1)
        val metaCharset = META_CHARSET_REGEX.find(probe)?.groupValues?.getOrNull(1)
        val resolved = resolveCharset(metaCharset) ?: Charsets.UTF_8
        return String(bytes, resolved)
    }

    private fun resolveCharset(name: String?): Charset? {
        val trimmed = name?.trim()?.trim('"', '\'')?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching {
            if (Charset.isSupported(trimmed)) Charset.forName(trimmed) else null
        }.getOrNull()
    }
}
