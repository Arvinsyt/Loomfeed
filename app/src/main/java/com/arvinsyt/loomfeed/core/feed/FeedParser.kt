package com.arvinsyt.loomfeed.core.feed

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.IOException
import java.io.StringReader
import java.nio.charset.Charset
import java.util.Locale

class FeedParser(
    private val xmlPullParserFactory: XmlPullParserFactory,
) {

    fun parse(
        bytes: ByteArray,
        sourceUrl: String,
        contentTypeCharset: String? = null,
    ): FeedParseResult {
        if (bytes.isEmpty()) {
            return FeedParseResult.Failure("Empty feed payload")
        }

        val normalizedSourceUrl = UrlNormalizer.normalize(sourceUrl) ?: sourceUrl
        val decoded = decodeBytes(bytes, contentTypeCharset)
        val sanitizedXml = preprocessXml(decoded).trimStart()
        if (sanitizedXml.isEmpty()) {
            return FeedParseResult.Failure("Blank feed payload")
        }

        return try {
            parseWithPullParser(sanitizedXml, normalizedSourceUrl)
        } catch (_: XmlPullParserException) {
            parseWithJsoupFallback(sanitizedXml, normalizedSourceUrl)
        } catch (_: IOException) {
            parseWithJsoupFallback(sanitizedXml, normalizedSourceUrl)
        }
    }

    private fun parseWithPullParser(xml: String, sourceUrl: String): FeedParseResult {
        val parser = xmlPullParserFactory.create()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(StringReader(xml))

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT && eventType != XmlPullParser.START_TAG) {
            eventType = parser.next()
        }
        if (eventType != XmlPullParser.START_TAG) {
            return FeedParseResult.Failure("No root XML element found")
        }

        val baseStack = ArrayDeque<String>()
        baseStack.addLast(sourceUrl)
        pushXmlBase(parser, baseStack)

        val rootName = parser.name.lowercase(Locale.ROOT)
        return when (rootName) {
            "rss", "rdf" -> parseRss(parser, baseStack, sourceUrl)
            "feed" -> parseAtom(parser, baseStack, sourceUrl)
            else -> FeedParseResult.Failure("Unsupported feed root element: <$rootName>")
        }
    }

    private fun parseRss(
        parser: XmlPullParser,
        baseStack: ArrayDeque<String>,
        sourceUrl: String,
    ): FeedParseResult {
        var channelTitle: String? = null
        var siteUrl: String? = null
        var iconUrl: String? = null
        val articles = mutableListOf<ParsedArticle>()

        var eventType = parser.next()
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    pushXmlBase(parser, baseStack)
                    val localName = parser.name.lowercase(Locale.ROOT)
                    val currentBase = baseStack.lastOrNull()
                    when (localName) {
                        "channel" -> {
                            // Descend into <channel>
                        }
                        "title" -> if (channelTitle == null) {
                            channelTitle = readTextAndPop(parser, baseStack).trim()
                        } else {
                            skipTagAndPop(parser, baseStack)
                        }
                        "link" -> if (siteUrl == null) {
                            val linkText = readTextAndPop(parser, baseStack).trim()
                            siteUrl = UrlNormalizer.resolveUrl(currentBase, linkText)
                        } else {
                            skipTagAndPop(parser, baseStack)
                        }
                        "image" -> {
                            val parsedIcon = parseRssChannelImage(parser, baseStack)
                            if (iconUrl == null) iconUrl = parsedIcon
                        }
                        "item" -> {
                            articles += parseRssItem(parser, baseStack)
                        }
                        else -> skipTagAndPop(parser, baseStack)
                    }
                }
                XmlPullParser.END_TAG -> {
                    popXmlBase(baseStack)
                }
            }
            eventType = parser.next()
        }

        val effectiveTitle = channelTitle?.takeIf { it.isNotBlank() } ?: fallbackFeedTitle(sourceUrl)
        return FeedParseResult.Success(
            ParsedFeed(
                title = effectiveTitle,
                siteUrl = siteUrl,
                iconUrl = iconUrl,
                articles = articles,
            ),
        )
    }

    private fun parseRssChannelImage(
        parser: XmlPullParser,
        baseStack: ArrayDeque<String>,
    ): String? {
        var url: String? = null
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> {
                    pushXmlBase(parser, baseStack)
                    depth++
                    if (parser.name.equals("url", ignoreCase = true) && url == null) {
                        val currentBase = baseStack.lastOrNull()
                        val rawUrl = readTextAndPop(parser, baseStack).trim()
                        url = UrlNormalizer.resolveUrl(currentBase, rawUrl)
                        depth--
                    }
                }
                XmlPullParser.END_TAG -> {
                    popXmlBase(baseStack)
                    depth--
                }
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        return url
    }

    private fun parseRssItem(
        parser: XmlPullParser,
        baseStack: ArrayDeque<String>,
    ): ParsedArticle {
        val itemBase = baseStack.lastOrNull()
        var remoteId: String? = null
        var guidIsPermaLink = true
        var link: String? = null
        var title = ""
        var dcCreator: String? = null
        var author: String? = null
        var description: String? = null
        var contentEncoded: String? = null
        var mediaCoverUrl: String? = null
        var publishedAt: Long? = null

        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> {
                    pushXmlBase(parser, baseStack)
                    depth++
                    val ns = parser.namespace.orEmpty()
                    val name = parser.name.lowercase(Locale.ROOT)
                    val currentBase = baseStack.lastOrNull()
                    when {
                        name == "guid" -> {
                            val permaAttr = parser.getAttributeValue(null, "isPermaLink")
                            guidIsPermaLink = !permaAttr.equals("false", ignoreCase = true)
                            remoteId = readTextAndPop(parser, baseStack).trim().takeIf { it.isNotEmpty() }
                            depth--
                        }
                        name == "title" && isRssCoreNamespace(ns) -> {
                            title = readTextAndPop(parser, baseStack).trim()
                            depth--
                        }
                        name == "link" && isRssCoreNamespace(ns) -> {
                            val rawLink = readTextAndPop(parser, baseStack).trim()
                            if (link == null) {
                                link = UrlNormalizer.resolveUrl(currentBase, rawLink)
                            }
                            depth--
                        }
                        name == "creator" && ns.contains("dc") -> {
                            dcCreator = readTextAndPop(parser, baseStack).trim().takeIf { it.isNotEmpty() }
                            depth--
                        }
                        name == "author" && isRssCoreNamespace(ns) -> {
                            author = readTextAndPop(parser, baseStack).trim().takeIf { it.isNotEmpty() }
                            depth--
                        }
                        name == "encoded" && ns.contains("content") -> {
                            contentEncoded = readTextAndPop(parser, baseStack).trim().takeIf { it.isNotEmpty() }
                            depth--
                        }
                        name == "description" && isRssCoreNamespace(ns) -> {
                            description = readTextAndPop(parser, baseStack).trim().takeIf { it.isNotEmpty() }
                            depth--
                        }
                        (name == "pubdate" && isRssCoreNamespace(ns)) || (name == "date" && ns.contains("dc")) -> {
                            val rawDate = readTextAndPop(parser, baseStack).trim()
                            if (publishedAt == null) {
                                publishedAt = FeedDateParser.parseToEpochMillis(rawDate)
                            }
                            depth--
                        }
                        name == "thumbnail" && isMediaNamespace(ns) -> {
                            val rawUrl = parser.getAttributeValue(null, "url")
                            if (mediaCoverUrl == null && rawUrl != null) {
                                mediaCoverUrl = UrlNormalizer.resolveUrl(currentBase, rawUrl)
                            }
                            skipTagAndPop(parser, baseStack)
                            depth--
                        }
                        name == "content" && isMediaNamespace(ns) -> {
                            val rawUrl = parser.getAttributeValue(null, "url")
                            val medium = parser.getAttributeValue(null, "medium")
                            val type = parser.getAttributeValue(null, "type")
                            if (mediaCoverUrl == null && isImageMediaContent(medium, type) && rawUrl != null) {
                                mediaCoverUrl = UrlNormalizer.resolveUrl(currentBase, rawUrl)
                            }
                            skipTagAndPop(parser, baseStack)
                            depth--
                        }
                        name == "enclosure" -> {
                            val rawUrl = parser.getAttributeValue(null, "url")
                            val type = parser.getAttributeValue(null, "type")
                            if (mediaCoverUrl == null && type?.startsWith("image/", ignoreCase = true) == true && rawUrl != null) {
                                mediaCoverUrl = UrlNormalizer.resolveUrl(currentBase, rawUrl)
                            }
                            skipTagAndPop(parser, baseStack)
                            depth--
                        }
                        else -> {
                            skipTagAndPop(parser, baseStack)
                            depth--
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    popXmlBase(baseStack)
                    depth--
                }
                XmlPullParser.END_DOCUMENT -> break
            }
        }

        val resolvedLink = link ?: if (guidIsPermaLink && remoteId != null) {
            UrlNormalizer.normalize(remoteId)
        } else {
            null
        }
        val effectiveBody = contentEncoded ?: description
        return ParsedArticle(
            remoteId = remoteId,
            canonicalLink = resolvedLink,
            baseUrl = resolvedLink ?: itemBase,
            title = title,
            author = dcCreator ?: author,
            rawSummary = description,
            rawBodyHtml = effectiveBody,
            mediaCoverUrl = mediaCoverUrl,
            publishedAtEpochMillis = publishedAt,
        )
    }

    private fun parseAtom(
        parser: XmlPullParser,
        baseStack: ArrayDeque<String>,
        sourceUrl: String,
    ): FeedParseResult {
        var feedTitle: String? = null
        var siteUrl: String? = null
        var iconUrl: String? = null
        var logoUrl: String? = null
        val articles = mutableListOf<ParsedArticle>()

        var eventType = parser.next()
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    pushXmlBase(parser, baseStack)
                    val name = parser.name.lowercase(Locale.ROOT)
                    val currentBase = baseStack.lastOrNull()
                    when (name) {
                        "title" -> {
                            val type = parser.getAttributeValue(null, "type")
                            val raw = readAtomTextOrXhtml(parser, baseStack, type)
                            if (feedTitle == null) feedTitle = decodeAtomPlainText(raw, type)
                        }
                        "link" -> {
                            val rel = parser.getAttributeValue(null, "rel")?.lowercase(Locale.ROOT)
                            val href = parser.getAttributeValue(null, "href")
                            if ((rel == null || rel == "alternate") && href != null && siteUrl == null) {
                                siteUrl = UrlNormalizer.resolveUrl(currentBase, href)
                            }
                            skipTagAndPop(parser, baseStack)
                        }
                        "icon" -> {
                            val rawIcon = readTextAndPop(parser, baseStack).trim()
                            if (iconUrl == null) iconUrl = UrlNormalizer.resolveUrl(currentBase, rawIcon)
                        }
                        "logo" -> {
                            val rawLogo = readTextAndPop(parser, baseStack).trim()
                            if (logoUrl == null) logoUrl = UrlNormalizer.resolveUrl(currentBase, rawLogo)
                        }
                        "entry" -> {
                            articles += parseAtomEntry(parser, baseStack)
                        }
                        else -> skipTagAndPop(parser, baseStack)
                    }
                }
                XmlPullParser.END_TAG -> {
                    popXmlBase(baseStack)
                }
            }
            eventType = parser.next()
        }

        val effectiveTitle = feedTitle?.takeIf { it.isNotBlank() } ?: fallbackFeedTitle(sourceUrl)
        return FeedParseResult.Success(
            ParsedFeed(
                title = effectiveTitle,
                siteUrl = siteUrl,
                iconUrl = iconUrl ?: logoUrl,
                articles = articles,
            ),
        )
    }

    private fun parseAtomEntry(
        parser: XmlPullParser,
        baseStack: ArrayDeque<String>,
    ): ParsedArticle {
        val entryBase = baseStack.lastOrNull()
        var remoteId: String? = null
        var alternateLink: String? = null
        var fallbackLink: String? = null
        var title = ""
        var author: String? = null
        var summary: String? = null
        var content: String? = null
        var mediaCoverUrl: String? = null
        var published: Long? = null
        var updated: Long? = null

        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> {
                    pushXmlBase(parser, baseStack)
                    depth++
                    val ns = parser.namespace.orEmpty()
                    val name = parser.name.lowercase(Locale.ROOT)
                    val currentBase = baseStack.lastOrNull()
                    when {
                        name == "id" -> {
                            remoteId = readTextAndPop(parser, baseStack).trim().takeIf { it.isNotEmpty() }
                            depth--
                        }
                        name == "title" -> {
                            val type = parser.getAttributeValue(null, "type")
                            val raw = readAtomTextOrXhtml(parser, baseStack, type)
                            title = decodeAtomPlainText(raw, type)
                            depth--
                        }
                        name == "link" -> {
                            val rel = parser.getAttributeValue(null, "rel")?.lowercase(Locale.ROOT)
                            val type = parser.getAttributeValue(null, "type")?.lowercase(Locale.ROOT)
                            val href = parser.getAttributeValue(null, "href")
                            if (href != null) {
                                val resolved = UrlNormalizer.resolveUrl(currentBase, href)
                                when {
                                    rel == "enclosure" && type?.startsWith("image/") == true -> {
                                        if (mediaCoverUrl == null) mediaCoverUrl = resolved
                                    }
                                    rel == "alternate" -> {
                                        if (alternateLink == null && (type == null || type.contains("html"))) {
                                            alternateLink = resolved
                                        } else if (fallbackLink == null) {
                                            fallbackLink = resolved
                                        }
                                    }
                                    rel == null -> {
                                        if (fallbackLink == null) fallbackLink = resolved
                                    }
                                }
                            }
                            skipTagAndPop(parser, baseStack)
                            depth--
                        }
                        name == "author" -> {
                            val parsedAuthor = parseAtomAuthorName(parser, baseStack)
                            if (author == null && parsedAuthor != null) author = parsedAuthor
                            depth--
                        }
                        name == "summary" -> {
                            val type = parser.getAttributeValue(null, "type")
                            val raw = readAtomTextOrXhtml(parser, baseStack, type).trim()
                            summary = normalizeAtomBodyByType(raw, type)
                            depth--
                        }
                        name == "content" && !isMediaNamespace(ns) -> {
                            val type = parser.getAttributeValue(null, "type")
                            val raw = readAtomTextOrXhtml(parser, baseStack, type).trim()
                            content = normalizeAtomBodyByType(raw, type)
                            depth--
                        }
                        name == "published" -> {
                            val raw = readTextAndPop(parser, baseStack).trim()
                            published = FeedDateParser.parseToEpochMillis(raw)
                            depth--
                        }
                        name == "updated" -> {
                            val raw = readTextAndPop(parser, baseStack).trim()
                            updated = FeedDateParser.parseToEpochMillis(raw)
                            depth--
                        }
                        name == "thumbnail" && isMediaNamespace(ns) -> {
                            val rawUrl = parser.getAttributeValue(null, "url")
                            if (mediaCoverUrl == null && rawUrl != null) {
                                mediaCoverUrl = UrlNormalizer.resolveUrl(currentBase, rawUrl)
                            }
                            skipTagAndPop(parser, baseStack)
                            depth--
                        }
                        name == "content" && isMediaNamespace(ns) -> {
                            val rawUrl = parser.getAttributeValue(null, "url")
                            val medium = parser.getAttributeValue(null, "medium")
                            val type = parser.getAttributeValue(null, "type")
                            if (mediaCoverUrl == null && isImageMediaContent(medium, type) && rawUrl != null) {
                                mediaCoverUrl = UrlNormalizer.resolveUrl(currentBase, rawUrl)
                            }
                            skipTagAndPop(parser, baseStack)
                            depth--
                        }
                        else -> {
                            skipTagAndPop(parser, baseStack)
                            depth--
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    popXmlBase(baseStack)
                    depth--
                }
                XmlPullParser.END_DOCUMENT -> break
            }
        }

        val resolvedLink = alternateLink ?: fallbackLink
        val effectiveBody = content ?: summary
        return ParsedArticle(
            remoteId = remoteId,
            canonicalLink = resolvedLink,
            baseUrl = resolvedLink ?: entryBase,
            title = title,
            author = author,
            rawSummary = summary,
            rawBodyHtml = effectiveBody,
            mediaCoverUrl = mediaCoverUrl,
            publishedAtEpochMillis = published ?: updated,
        )
    }

    private fun parseAtomAuthorName(
        parser: XmlPullParser,
        baseStack: ArrayDeque<String>,
    ): String? {
        var nameText: String? = null
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> {
                    pushXmlBase(parser, baseStack)
                    depth++
                    if (parser.name.equals("name", ignoreCase = true) && nameText == null) {
                        nameText = readTextAndPop(parser, baseStack).trim().takeIf { it.isNotEmpty() }
                        depth--
                    } else {
                        skipTagAndPop(parser, baseStack)
                        depth--
                    }
                }
                XmlPullParser.END_TAG -> {
                    popXmlBase(baseStack)
                    depth--
                }
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        return nameText
    }

    private fun readAtomTextOrXhtml(
        parser: XmlPullParser,
        baseStack: ArrayDeque<String>,
        type: String?,
    ): String {
        if (!type.equals("xhtml", ignoreCase = true)) {
            return readTextAndPop(parser, baseStack)
        }
        val builder = StringBuilder()
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> {
                    pushXmlBase(parser, baseStack)
                    depth++
                    builder.append('<').append(parser.name)
                    for (i in 0 until parser.attributeCount) {
                        val attrName = parser.getAttributeName(i)
                        val attrVal = parser.getAttributeValue(i)
                            .replace("&", "&amp;")
                            .replace("\"", "&quot;")
                        builder.append(' ').append(attrName).append("=\"").append(attrVal).append('"')
                    }
                    builder.append('>')
                }
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> {
                    builder.append(escapeHtmlText(parser.text.orEmpty()))
                }
                XmlPullParser.END_TAG -> {
                    popXmlBase(baseStack)
                    depth--
                    if (depth > 0) {
                        builder.append("</").append(parser.name).append('>')
                    }
                }
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        return builder.toString()
    }

    private fun decodeAtomPlainText(raw: String, type: String?): String =
        if (type.equals("html", ignoreCase = true) || type.equals("xhtml", ignoreCase = true)) {
            Jsoup.parseBodyFragment(raw).text().trim()
        } else {
            raw.trim()
        }

    private fun readTextAndPop(
        parser: XmlPullParser,
        baseStack: ArrayDeque<String>,
    ): String {
        val builder = StringBuilder()
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> {
                    builder.append(parser.text.orEmpty())
                }
                XmlPullParser.START_TAG -> {
                    pushXmlBase(parser, baseStack)
                    depth++
                }
                XmlPullParser.END_TAG -> {
                    popXmlBase(baseStack)
                    depth--
                }
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        return builder.toString()
    }

    private fun skipTagAndPop(
        parser: XmlPullParser,
        baseStack: ArrayDeque<String>,
    ) {
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> {
                    pushXmlBase(parser, baseStack)
                    depth++
                }
                XmlPullParser.END_TAG -> {
                    popXmlBase(baseStack)
                    depth--
                }
                XmlPullParser.END_DOCUMENT -> break
            }
        }
    }

    private fun pushXmlBase(parser: XmlPullParser, baseStack: ArrayDeque<String>) {
        val currentBase = baseStack.lastOrNull()
        var xmlBaseAttr = parser.getAttributeValue(XML_NAMESPACE, "base")
        if (xmlBaseAttr == null) {
            for (i in 0 until parser.attributeCount) {
                val attrName = parser.getAttributeName(i)
                if (attrName.equals("xml:base", ignoreCase = true)) {
                    xmlBaseAttr = parser.getAttributeValue(i)
                    break
                }
            }
        }
        val nextBase = if (!xmlBaseAttr.isNullOrBlank()) {
            UrlNormalizer.resolveUrl(currentBase, xmlBaseAttr) ?: currentBase.orEmpty()
        } else {
            currentBase.orEmpty()
        }
        baseStack.addLast(nextBase)
    }

    private fun popXmlBase(baseStack: ArrayDeque<String>) {
        if (baseStack.size > 1) {
            baseStack.removeLast()
        }
    }

    private fun parseWithJsoupFallback(xml: String, sourceUrl: String): FeedParseResult {
        val doc = Jsoup.parse(xml, sourceUrl, Parser.xmlParser())
        val root = doc.children().firstOrNull { !it.tagName().startsWith("?") }
            ?: return FeedParseResult.Failure("No valid XML root in lenient parse")

        val rootTag = root.tagName().substringAfter(':').lowercase(Locale.ROOT)
        return when (rootTag) {
            "rss", "rdf" -> parseRssJsoup(root, sourceUrl)
            "feed" -> parseAtomJsoup(root, sourceUrl)
            else -> FeedParseResult.Failure("Unsupported document root in lenient parse: <$rootTag>")
        }
    }

    private fun parseRssJsoup(root: Element, sourceUrl: String): FeedParseResult {
        val channel = root.children().firstOrNull { it.tagName().equals("channel", ignoreCase = true) } ?: root
        val channelBase = resolveJsoupXmlBase(channel, resolveJsoupXmlBase(root, sourceUrl))
        val title = channel.children()
            .firstOrNull { it.tagName().equals("title", ignoreCase = true) }
            ?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: fallbackFeedTitle(sourceUrl)
        val siteUrl = channel.children()
            .firstOrNull { it.tagName().equals("link", ignoreCase = true) }
            ?.text()?.trim()?.let { UrlNormalizer.resolveUrl(channelBase, it) }
        val iconUrl = channel.children()
            .firstOrNull { it.tagName().equals("image", ignoreCase = true) }
            ?.children()?.firstOrNull { it.tagName().equals("url", ignoreCase = true) }
            ?.text()?.trim()?.let { UrlNormalizer.resolveUrl(channelBase, it) }

        val items = (channel.children() + root.children())
            .filter { it.tagName().equals("item", ignoreCase = true) }
            .distinct()

        val entries = items.map { item ->
            val itemBase = resolveJsoupXmlBase(item, channelBase)
            val guidEl = item.children().firstOrNull { it.tagName().equals("guid", ignoreCase = true) }
            val remoteId = guidEl?.text()?.trim()?.takeIf { it.isNotEmpty() }
            val guidPermaLink = !guidEl?.attr("isPermaLink").equals("false", ignoreCase = true)
            val rawLink = item.children()
                .firstOrNull { it.tagName().equals("link", ignoreCase = true) }
                ?.text()?.trim()
            val canonicalLink = UrlNormalizer.resolveUrl(itemBase, rawLink)
                ?: if (guidPermaLink && remoteId != null) UrlNormalizer.normalize(remoteId) else null
            val itemTitle = item.children()
                .firstOrNull { it.tagName().equals("title", ignoreCase = true) }
                ?.text()?.trim().orEmpty()
            val creator = item.children()
                .firstOrNull { it.tagName().equals("dc:creator", ignoreCase = true) }
                ?.text()?.trim()?.takeIf { it.isNotEmpty() }
                ?: item.children().firstOrNull { it.tagName().equals("author", ignoreCase = true) }
                    ?.text()?.trim()?.takeIf { it.isNotEmpty() }
            val description = item.children()
                .firstOrNull { it.tagName().equals("description", ignoreCase = true) }
                ?.let { extractJsoupContent(it) }
            val contentEncoded = item.children()
                .firstOrNull { it.tagName().equals("content:encoded", ignoreCase = true) }
                ?.let { extractJsoupContent(it) }
            val dateText = item.children()
                .firstOrNull {
                    it.tagName().equals("pubDate", ignoreCase = true) ||
                        it.tagName().equals("dc:date", ignoreCase = true)
                }?.text()?.trim()
            val mediaCover = extractJsoupMediaCover(item, itemBase)

            ParsedArticle(
                remoteId = remoteId,
                canonicalLink = canonicalLink,
                baseUrl = canonicalLink ?: itemBase,
                title = itemTitle,
                author = creator,
                rawSummary = description,
                rawBodyHtml = contentEncoded ?: description,
                mediaCoverUrl = mediaCover,
                publishedAtEpochMillis = FeedDateParser.parseToEpochMillis(dateText),
            )
        }

        return FeedParseResult.Success(
            ParsedFeed(
                title = title,
                siteUrl = siteUrl,
                iconUrl = iconUrl,
                articles = entries,
            ),
        )
    }

    private fun parseAtomJsoup(root: Element, sourceUrl: String): FeedParseResult {
        val feedBase = resolveJsoupXmlBase(root, sourceUrl)
        val titleEl = root.children().firstOrNull { it.tagName().equals("title", ignoreCase = true) }
        val title = titleEl?.let { decodeAtomPlainText(it.text(), it.attr("type")) }
            ?.takeIf { it.isNotEmpty() }
            ?: fallbackFeedTitle(sourceUrl)
        val siteUrl = root.children()
            .firstOrNull {
                it.tagName().equals("link", ignoreCase = true) &&
                    (it.attr("rel").isBlank() || it.attr("rel").equals("alternate", ignoreCase = true))
            }?.attr("href")?.let { UrlNormalizer.resolveUrl(feedBase, it) }
        val iconUrl = root.children()
            .firstOrNull { it.tagName().equals("icon", ignoreCase = true) || it.tagName().equals("logo", ignoreCase = true) }
            ?.text()?.trim()?.let { UrlNormalizer.resolveUrl(feedBase, it) }

        val articles = root.children()
            .filter { it.tagName().equals("entry", ignoreCase = true) }
            .map { entry ->
                val entryBase = resolveJsoupXmlBase(entry, feedBase)
                val remoteId = entry.children()
                    .firstOrNull { it.tagName().equals("id", ignoreCase = true) }
                    ?.text()?.trim()?.takeIf { it.isNotEmpty() }
                val entryTitleEl = entry.children().firstOrNull { it.tagName().equals("title", ignoreCase = true) }
                val entryTitle = entryTitleEl?.let { decodeAtomPlainText(it.text(), it.attr("type")) }.orEmpty()
                val linkEls = entry.children().filter { it.tagName().equals("link", ignoreCase = true) }
                val altHref = linkEls.firstOrNull { it.attr("rel").equals("alternate", ignoreCase = true) }?.attr("href")
                    ?: linkEls.firstOrNull { it.attr("rel").isBlank() }?.attr("href")
                val canonicalLink = UrlNormalizer.resolveUrl(entryBase, altHref)
                val author = entry.children()
                    .firstOrNull { it.tagName().equals("author", ignoreCase = true) }
                    ?.children()?.firstOrNull { it.tagName().equals("name", ignoreCase = true) }
                    ?.text()?.trim()?.takeIf { it.isNotEmpty() }
                val summary = entry.children()
                    .firstOrNull { it.tagName().equals("summary", ignoreCase = true) }
                    ?.let { el -> normalizeAtomBodyByType(extractJsoupContent(el).orEmpty(), el.attr("type")) }
                val content = entry.children()
                    .firstOrNull { it.tagName().equals("content", ignoreCase = true) }
                    ?.let { el -> normalizeAtomBodyByType(extractJsoupContent(el).orEmpty(), el.attr("type")) }
                val publishedRaw = entry.children()
                    .firstOrNull { it.tagName().equals("published", ignoreCase = true) }?.text()
                    ?: entry.children().firstOrNull { it.tagName().equals("updated", ignoreCase = true) }?.text()
                val mediaCover = extractJsoupMediaCover(entry, entryBase)
                    ?: linkEls.firstOrNull {
                        it.attr("rel").equals("enclosure", ignoreCase = true) &&
                            it.attr("type").startsWith("image/", ignoreCase = true)
                    }?.attr("href")?.let { UrlNormalizer.resolveUrl(entryBase, it) }

                ParsedArticle(
                    remoteId = remoteId,
                    canonicalLink = canonicalLink,
                    baseUrl = canonicalLink ?: entryBase,
                    title = entryTitle,
                    author = author,
                    rawSummary = summary,
                    rawBodyHtml = content ?: summary,
                    mediaCoverUrl = mediaCover,
                    publishedAtEpochMillis = FeedDateParser.parseToEpochMillis(publishedRaw),
                )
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

    private fun resolveJsoupXmlBase(element: Element, fallbackBase: String): String {
        val attr = element.attr("xml:base").takeIf { it.isNotBlank() } ?: return fallbackBase
        return UrlNormalizer.resolveUrl(fallbackBase, attr) ?: fallbackBase
    }

    private fun extractJsoupContent(element: Element): String? {
        val raw = if (element.childrenSize() > 0) element.html() else element.text()
        return raw.trim().takeIf { it.isNotEmpty() }
    }

    private fun extractJsoupMediaCover(parent: Element, baseUrl: String): String? {
        for (child in parent.children()) {
            val tag = child.tagName().lowercase(Locale.ROOT)
            val url = when {
                tag == "media:thumbnail" -> child.attr("url")
                tag == "media:content" && isImageMediaContent(
                    medium = child.attr("medium").ifBlank { null },
                    type = child.attr("type").ifBlank { null },
                ) -> child.attr("url")
                tag == "enclosure" && child.attr("type").startsWith("image/", ignoreCase = true) -> child.attr("url")
                else -> ""
            }
            if (url.isNotBlank()) {
                return UrlNormalizer.resolveUrl(baseUrl, url)
            }
        }
        return null
    }

    private fun fallbackFeedTitle(sourceUrl: String): String =
        runCatching { java.net.URI(sourceUrl).host?.takeIf { it.isNotBlank() } }.getOrNull() ?: sourceUrl

    private fun isMediaNamespace(ns: String): Boolean =
        ns.contains("mrss", ignoreCase = true) || ns.contains("media", ignoreCase = true)

    private fun isRssCoreNamespace(ns: String): Boolean =
        ns.isEmpty() || ns.equals(RSS10_NAMESPACE, ignoreCase = true)

    private fun isImageMediaContent(medium: String?, type: String?): Boolean =
        medium.equals("image", ignoreCase = true) ||
            type?.startsWith("image/", ignoreCase = true) == true ||
            (medium == null && type == null)

    private fun normalizeAtomBodyByType(raw: String, type: String?): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val isPlainText = type.isNullOrBlank() || type.equals("text", ignoreCase = true)
        return if (isPlainText) escapeHtmlText(trimmed) else trimmed
    }

    private fun escapeHtmlText(text: String): String = buildString(text.length) {
        for (ch in text) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                else -> append(ch)
            }
        }
    }

    private fun decodeBytes(bytes: ByteArray, contentTypeCharset: String?): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }

        val httpCharset = resolveCharset(contentTypeCharset)
        if (httpCharset != null) {
            return String(bytes, httpCharset)
        }

        val prologProbe = String(bytes, 0, minOf(bytes.size, 512), Charsets.ISO_8859_1)
        val declaredEncoding = XML_ENCODING_REGEX.find(prologProbe)?.groupValues?.getOrNull(1)
        val prologCharset = resolveCharset(declaredEncoding) ?: Charsets.UTF_8
        return String(bytes, prologCharset)
    }

    private fun resolveCharset(name: String?): Charset? {
        val trimmed = name?.trim()?.trim('"', '\'')?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching {
            if (Charset.isSupported(trimmed)) Charset.forName(trimmed) else null
        }.getOrNull()
    }

    private fun preprocessXml(input: String): String {
        val cleaned = buildString(input.length) {
            var index = 0
            while (index < input.length) {
                val codePoint = input.codePointAt(index)
                val valid = codePoint == 0x09 ||
                    codePoint == 0x0A ||
                    codePoint == 0x0D ||
                    (codePoint in 0x20..0xD7FF) ||
                    (codePoint in 0xE000..0xFFFD) ||
                    (codePoint in 0x10000..0x10FFFF)
                if (valid) {
                    appendCodePoint(codePoint)
                }
                index += Character.charCount(codePoint)
            }
        }
        return escapeStrayAmpersandsOutsideCdata(cleaned)
    }

    private fun escapeStrayAmpersandsOutsideCdata(xml: String): String {
        val result = StringBuilder(xml.length + 16)
        var index = 0
        while (index < xml.length) {
            val cdataStart = xml.indexOf("<![CDATA[", startIndex = index)
            if (cdataStart == -1) {
                result.append(escapeStrayAmpersands(xml.substring(index)))
                break
            }
            result.append(escapeStrayAmpersands(xml.substring(index, cdataStart)))
            val cdataEnd = xml.indexOf("]]>", startIndex = cdataStart + 9)
            if (cdataEnd == -1) {
                result.append(xml.substring(cdataStart))
                break
            }
            result.append(xml.substring(cdataStart, cdataEnd + 3))
            index = cdataEnd + 3
        }
        return result.toString()
    }

    private fun escapeStrayAmpersands(segment: String): String =
        STRAY_AMPERSAND_REGEX.replace(segment, "&amp;")

    private companion object {
        const val XML_NAMESPACE = "http://www.w3.org/XML/1998/namespace"
        const val RSS10_NAMESPACE = "http://purl.org/rss/1.0/"
        val XML_ENCODING_REGEX = Regex("""<\?xml[^>]*encoding\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val STRAY_AMPERSAND_REGEX = Regex("""&(?!(?:amp|lt|gt|quot|apos|#\d+|#x[0-9a-fA-F]+);)""")
    }
}
