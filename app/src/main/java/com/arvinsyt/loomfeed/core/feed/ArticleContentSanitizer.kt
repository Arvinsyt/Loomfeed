package com.arvinsyt.loomfeed.core.feed

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.safety.Cleaner
import org.jsoup.safety.Safelist
import java.net.URI
import java.util.Locale

data class SanitizedArticleContent(
    val bodyHtml: String,
    val bodyPlainText: String,
    val summary: String,
    val coverImageUrl: String?,
)

object ArticleContentSanitizer {

    const val SUMMARY_MAX_LENGTH = 240

    private val WHITESPACE_REGEX = Regex("\\s+")
    private val SAFE_FRAGMENT_HREF_REGEX = Regex("^#[A-Za-z0-9_.:-]+$")
    private val TRACKING_HOST_KEYWORDS = listOf(
        "doubleclick.net",
        "feedburner.com/~r/",
        "feeds.feedburner.com",
        "feedproxy.google.com",
        "pixel.wp.com",
        "stats.wordpress.com",
        "sb.scorecardresearch.com",
        "analytics.",
    )

    private val BODY_SAFELIST: Safelist = Safelist.none()
        .addTags(
            "p", "br", "hr",
            "h1", "h2", "h3", "h4", "h5", "h6",
            "ul", "ol", "li", "dl", "dt", "dd",
            "blockquote", "pre", "code",
            "a", "img", "figure", "figcaption",
            "table", "thead", "tbody", "tfoot", "tr", "th", "td",
            "strong", "b", "em", "i", "del", "s", "u", "sub", "sup", "mark",
            "span", "div", "section", "article",
        )
        .addAttributes("a", "href", "title", "id")
        .addAttributes("img", "src", "alt", "title", "width", "height")
        .addAttributes("th", "colspan", "rowspan")
        .addAttributes("td", "colspan", "rowspan")
        .addAttributes("code", "class")
        .addAttributes("ol", "start")
        .addAttributes("sup", "id")
        .addAttributes("li", "id")
        .addAttributes("p", "id")
        .addAttributes("div", "id")
        .addAttributes("section", "id")
        .addAttributes("dd", "id")
        .addAttributes("span", "id")
        .addProtocols("a", "href", "http", "https", "mailto")
        .addProtocols("img", "src", "http", "https")

    private val OUTPUT_SETTINGS: Document.OutputSettings = Document.OutputSettings()
        .prettyPrint(false)

    fun sanitize(
        rawHtml: String?,
        rawSummary: String?,
        baseUrl: String?,
        mediaCoverUrl: String?,
    ): SanitizedArticleContent {
        val safeBase = baseUrl?.takeIf { it.isNotBlank() }.orEmpty()
        val dirtyDoc = Jsoup.parseBodyFragment(rawHtml.orEmpty(), safeBase)
        val preservedFragmentMarker = if (safeBase.isEmpty()) {
            val markers = mutableMapOf<String, String>()
            var idx = 0
            for (anchor in dirtyDoc.select("a[href]")) {
                val href = anchor.attr("href").trim()
                if (SAFE_FRAGMENT_HREF_REGEX.matches(href)) {
                    val token = "https://loomfeed.fragment.invalid/${idx++}$href"
                    markers[token] = href
                    anchor.attr("href", token)
                }
            }
            markers
        } else {
            emptyMap()
        }
        val cleanDoc = Cleaner(BODY_SAFELIST).clean(dirtyDoc)
        if (preservedFragmentMarker.isNotEmpty()) {
            for (anchor in cleanDoc.select("a[href]")) {
                val original = preservedFragmentMarker[anchor.attr("href")]
                if (original != null) {
                    anchor.attr("href", original)
                }
            }
        }
        cleanDoc.outputSettings(OUTPUT_SETTINGS)

        val bodyHtml = cleanDoc.body().html().trim()
        val bodyPlainText = collapseWhitespace(cleanDoc.body().text())

        val summaryPlain = rawSummary
            ?.takeIf { it.isNotBlank() }
            ?.let { collapseWhitespace(Jsoup.parseBodyFragment(it, safeBase).text()) }
            ?.takeIf { it.isNotEmpty() }
            ?: bodyPlainText

        val truncatedSummary = truncateSummary(summaryPlain)
        val coverImageUrl = selectCoverImage(
            mediaCoverUrl = mediaCoverUrl,
            cleanBody = cleanDoc.body(),
            baseUrl = safeBase.ifEmpty { null },
        )

        return SanitizedArticleContent(
            bodyHtml = bodyHtml,
            bodyPlainText = bodyPlainText,
            summary = truncatedSummary,
            coverImageUrl = coverImageUrl,
        )
    }

    private fun selectCoverImage(
        mediaCoverUrl: String?,
        cleanBody: Element,
        baseUrl: String?,
    ): String? {
        val resolvedMedia = UrlNormalizer.resolveUrl(baseUrl, mediaCoverUrl)
        if (resolvedMedia != null && isAcceptableCoverUrl(resolvedMedia)) {
            return resolvedMedia
        }

        for (img in cleanBody.select("img[src]")) {
            val rawSrc = img.attr("src").trim()
            if (rawSrc.isEmpty()) continue
            val resolvedSrc = UrlNormalizer.resolveUrl(baseUrl, rawSrc) ?: continue
            if (!isAcceptableCoverUrl(resolvedSrc)) continue
            if (isSmallImage(img)) continue
            return resolvedSrc
        }
        return null
    }

    internal fun isAcceptableCoverUrl(url: String): Boolean {
        if (!FeedParsingSupport.isAcceptableBitmapUrl(url)) return false
        val lower = url.lowercase(Locale.ROOT)
        if (TRACKING_HOST_KEYWORDS.any { lower.contains(it) }) return false
        val path = runCatching { URI(url).path?.lowercase(Locale.ROOT).orEmpty() }.getOrDefault("")
        if (path.endsWith("/spacer.gif") ||
            path.endsWith("/pixel.gif") ||
            path.endsWith("/pixel.png") ||
            path.endsWith("/1x1.gif") ||
            path.endsWith("/1x1.png") ||
            path.endsWith("/beacon.gif")
        ) {
            return false
        }
        return true
    }

    private fun isSmallImage(img: Element): Boolean =
        FeedParsingSupport.isSmallDimensionPx(img.attr("width")) ||
            FeedParsingSupport.isSmallDimensionPx(img.attr("height"))

    private fun collapseWhitespace(text: String): String =
        text.trim().replace(WHITESPACE_REGEX, " ")

    private fun truncateSummary(text: String): String {
        if (text.length <= SUMMARY_MAX_LENGTH) return text
        return text.take(SUMMARY_MAX_LENGTH - 1).trimEnd() + "…"
    }
}
