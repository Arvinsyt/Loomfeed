package com.arvinsyt.loomfeed.core.feed

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.IOException
import java.io.StringReader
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
        val decoded = FeedParsingSupport.decodeBytes(
            bytes = bytes,
            contentTypeCharset = contentTypeCharset,
            extractDeclaredCharset = { raw ->
                val prologProbe = String(raw, 0, minOf(raw.size, 512), Charsets.ISO_8859_1)
                XML_ENCODING_REGEX.find(prologProbe)?.groupValues?.getOrNull(1)
            },
        )
        val trimmedDecoded = decoded.trimStart()
        if (trimmedDecoded.isEmpty()) {
            return FeedParseResult.Failure("Blank feed payload")
        }
        if (trimmedDecoded.startsWith("{")) {
            return JsonFeedParser.parse(trimmedDecoded, normalizedSourceUrl)
        }

        val sanitizedXml = preprocessXml(trimmedDecoded).trimStart()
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

        val baseStack = ArrayDeque<BaseEntry>()
        baseStack.addLast(BaseEntry(url = sourceUrl, hasExplicitXmlBase = false))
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
        baseStack: ArrayDeque<BaseEntry>,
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
                    val currentBase = baseStack.lastOrNull()?.url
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
                                ?.takeIf(FeedParsingSupport::isAcceptableBitmapUrl)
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

        val effectiveTitle = channelTitle?.takeIf { it.isNotBlank() } ?: FeedParsingSupport.fallbackHostTitle(sourceUrl)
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
        baseStack: ArrayDeque<BaseEntry>,
    ): String? {
        var url: String? = null
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> {
                    pushXmlBase(parser, baseStack)
                    depth++
                    if (parser.name.equals("url", ignoreCase = true) && url == null) {
                        val currentBase = baseStack.lastOrNull()?.url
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
        baseStack: ArrayDeque<BaseEntry>,
    ): ParsedArticle {
        val itemBaseEntry = baseStack.lastOrNull()
        val itemBase = itemBaseEntry?.url
        val rdfAbout = readRdfAboutAttribute(parser)
        var remoteId: String? = null
        var guidIsPermaLink = true
        var link: String? = null
        var title = ""
        var dcCreator: String? = null
        var author: String? = null
        var description: String? = null
        var contentEncoded: String? = null
        var contentBaseEntry: BaseEntry? = null
        var descriptionBaseEntry: BaseEntry? = null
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
                    val currentBaseEntry = baseStack.lastOrNull()
                    val currentBase = currentBaseEntry?.url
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
                            contentBaseEntry = currentBaseEntry
                            contentEncoded = readTextAndPop(parser, baseStack).trim().takeIf { it.isNotEmpty() }
                            depth--
                        }
                        name == "description" && isRssCoreNamespace(ns) -> {
                            descriptionBaseEntry = currentBaseEntry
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
                        name == "group" && isMediaNamespace(ns) -> {
                            // Descend into <media:group> to inspect nested media:thumbnail / media:content
                        }
                        name == "thumbnail" && isMediaNamespace(ns) -> {
                            val rawUrl = parser.getAttributeValue(null, "url")
                            if (mediaCoverUrl == null && rawUrl != null && !hasSmallMediaDimension(parser)) {
                                mediaCoverUrl = resolveAcceptableCoverUrl(currentBase, rawUrl)
                            }
                            skipTagAndPop(parser, baseStack)
                            depth--
                        }
                        name == "content" && isMediaNamespace(ns) -> {
                            val rawUrl = parser.getAttributeValue(null, "url")
                            val medium = parser.getAttributeValue(null, "medium")
                            val type = parser.getAttributeValue(null, "type")
                            if (mediaCoverUrl == null &&
                                rawUrl != null &&
                                !hasSmallMediaDimension(parser)
                            ) {
                                val resolved = resolveAcceptableCoverUrl(currentBase, rawUrl)
                                if (resolved != null && isImageMediaContent(medium, type, resolved)) {
                                    mediaCoverUrl = resolved
                                }
                            }
                            skipTagAndPop(parser, baseStack)
                            depth--
                        }
                        name == "enclosure" -> {
                            val rawUrl = parser.getAttributeValue(null, "url")
                            val type = parser.getAttributeValue(null, "type")
                            if (mediaCoverUrl == null &&
                                type?.startsWith("image/", ignoreCase = true) == true &&
                                !type.equals("image/svg+xml", ignoreCase = true) &&
                                rawUrl != null
                            ) {
                                mediaCoverUrl = resolveAcceptableCoverUrl(currentBase, rawUrl)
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

        val effectiveRemoteId = remoteId ?: rdfAbout
        val resolvedLink = link
            ?: if (guidIsPermaLink && remoteId != null) UrlNormalizer.normalize(remoteId) else null
            ?: rdfAbout?.let { UrlNormalizer.resolveUrl(itemBase, it) }
        val effectiveBody = contentEncoded ?: description
        val selectedBaseEntry = (if (contentEncoded != null) contentBaseEntry else descriptionBaseEntry)
            ?: itemBaseEntry
        val effectiveBase = if (selectedBaseEntry?.hasExplicitXmlBase == true) {
            selectedBaseEntry.url
        } else {
            resolvedLink ?: itemBase
        }
        return ParsedArticle(
            remoteId = effectiveRemoteId,
            canonicalLink = resolvedLink,
            baseUrl = effectiveBase,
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
        baseStack: ArrayDeque<BaseEntry>,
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
                    val currentBase = baseStack.lastOrNull()?.url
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
                            val resolved = UrlNormalizer.resolveUrl(currentBase, rawIcon)
                                ?.takeIf(FeedParsingSupport::isAcceptableBitmapUrl)
                            if (iconUrl == null && resolved != null) iconUrl = resolved
                        }
                        "logo" -> {
                            val rawLogo = readTextAndPop(parser, baseStack).trim()
                            val resolved = UrlNormalizer.resolveUrl(currentBase, rawLogo)
                                ?.takeIf(FeedParsingSupport::isAcceptableBitmapUrl)
                            if (logoUrl == null && resolved != null) logoUrl = resolved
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

        val effectiveTitle = feedTitle?.takeIf { it.isNotBlank() } ?: FeedParsingSupport.fallbackHostTitle(sourceUrl)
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
        baseStack: ArrayDeque<BaseEntry>,
    ): ParsedArticle {
        val entryBaseEntry = baseStack.lastOrNull()
        val entryBase = entryBaseEntry?.url
        var remoteId: String? = null
        var alternateLink: String? = null
        var fallbackLink: String? = null
        var title = ""
        var author: String? = null
        var summary: String? = null
        var content: String? = null
        var contentBaseEntry: BaseEntry? = null
        var summaryBaseEntry: BaseEntry? = null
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
                    val currentBaseEntry = baseStack.lastOrNull()
                    val currentBase = currentBaseEntry?.url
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
                                    rel == "enclosure" &&
                                        type?.startsWith("image/") == true &&
                                        type != "image/svg+xml" -> {
                                        if (mediaCoverUrl == null &&
                                            resolved != null &&
                                            ArticleContentSanitizer.isAcceptableCoverUrl(resolved)
                                        ) {
                                            mediaCoverUrl = resolved
                                        }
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
                            summaryBaseEntry = currentBaseEntry
                            val type = parser.getAttributeValue(null, "type")
                            val raw = readAtomTextOrXhtml(parser, baseStack, type).trim()
                            summary = normalizeAtomBodyByType(raw, type)
                            depth--
                        }
                        name == "content" && !isMediaNamespace(ns) -> {
                            contentBaseEntry = currentBaseEntry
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
                        name == "group" && isMediaNamespace(ns) -> {
                            // Descend into <media:group>
                        }
                        name == "thumbnail" && isMediaNamespace(ns) -> {
                            val rawUrl = parser.getAttributeValue(null, "url")
                            if (mediaCoverUrl == null && rawUrl != null && !hasSmallMediaDimension(parser)) {
                                mediaCoverUrl = resolveAcceptableCoverUrl(currentBase, rawUrl)
                            }
                            skipTagAndPop(parser, baseStack)
                            depth--
                        }
                        name == "content" && isMediaNamespace(ns) -> {
                            val rawUrl = parser.getAttributeValue(null, "url")
                            val medium = parser.getAttributeValue(null, "medium")
                            val type = parser.getAttributeValue(null, "type")
                            if (mediaCoverUrl == null &&
                                rawUrl != null &&
                                !hasSmallMediaDimension(parser)
                            ) {
                                val resolved = resolveAcceptableCoverUrl(currentBase, rawUrl)
                                if (resolved != null && isImageMediaContent(medium, type, resolved)) {
                                    mediaCoverUrl = resolved
                                }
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
        val selectedBaseEntry = (if (content != null) contentBaseEntry else summaryBaseEntry)
            ?: entryBaseEntry
        val effectiveBase = if (selectedBaseEntry?.hasExplicitXmlBase == true) {
            selectedBaseEntry.url
        } else {
            resolvedLink ?: entryBase
        }
        return ParsedArticle(
            remoteId = remoteId,
            canonicalLink = resolvedLink,
            baseUrl = effectiveBase,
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
        baseStack: ArrayDeque<BaseEntry>,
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
        baseStack: ArrayDeque<BaseEntry>,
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
                    builder.append(FeedParsingSupport.escapeHtmlText(parser.text.orEmpty()))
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
        baseStack: ArrayDeque<BaseEntry>,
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
        baseStack: ArrayDeque<BaseEntry>,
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

    private fun readXmlBaseAttribute(parser: XmlPullParser): String? {
        val nsBase = parser.getAttributeValue(XML_NAMESPACE, "base")
        if (nsBase != null) return nsBase
        for (i in 0 until parser.attributeCount) {
            if (parser.getAttributeName(i).equals("xml:base", ignoreCase = true)) {
                return parser.getAttributeValue(i)
            }
        }
        return null
    }

    private fun readRdfAboutAttribute(parser: XmlPullParser): String? {
        val nsAbout = parser.getAttributeValue(RDF_NAMESPACE, "about")
        if (!nsAbout.isNullOrBlank()) return nsAbout.trim()
        for (i in 0 until parser.attributeCount) {
            val name = parser.getAttributeName(i)
            if (name.equals("rdf:about", ignoreCase = true) || name.equals("about", ignoreCase = true)) {
                return parser.getAttributeValue(i)?.trim()?.takeIf { it.isNotEmpty() }
            }
        }
        return null
    }

    private fun hasSmallMediaDimension(parser: XmlPullParser): Boolean =
        FeedParsingSupport.isSmallDimensionPx(parser.getAttributeValue(null, "width")) ||
            FeedParsingSupport.isSmallDimensionPx(parser.getAttributeValue(null, "height"))

    private fun resolveAcceptableCoverUrl(baseUrl: String?, rawUrl: String): String? {
        val resolved = UrlNormalizer.resolveUrl(baseUrl, rawUrl) ?: return null
        return resolved.takeIf(ArticleContentSanitizer::isAcceptableCoverUrl)
    }

    private fun pushXmlBase(parser: XmlPullParser, baseStack: ArrayDeque<BaseEntry>) {
        val current = baseStack.lastOrNull()
        val currentBase = current?.url
        val xmlBaseAttr = readXmlBaseAttribute(parser)
        val next = if (!xmlBaseAttr.isNullOrBlank()) {
            BaseEntry(
                url = UrlNormalizer.resolveUrl(currentBase, xmlBaseAttr) ?: currentBase.orEmpty(),
                hasExplicitXmlBase = true,
            )
        } else {
            BaseEntry(
                url = currentBase.orEmpty(),
                hasExplicitXmlBase = current?.hasExplicitXmlBase == true,
            )
        }
        baseStack.addLast(next)
    }

    private fun popXmlBase(baseStack: ArrayDeque<BaseEntry>) {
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
        val rootBase = resolveJsoupXmlBase(root, BaseEntry(sourceUrl, hasExplicitXmlBase = false))
        val channelBase = resolveJsoupXmlBase(channel, rootBase)
        val title = channel.children()
            .firstOrNull { it.tagName().equals("title", ignoreCase = true) }
            ?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: FeedParsingSupport.fallbackHostTitle(sourceUrl)
        val siteUrl = channel.children()
            .firstOrNull { it.tagName().equals("link", ignoreCase = true) }
            ?.text()?.trim()?.let { UrlNormalizer.resolveUrl(channelBase.url, it) }
        val iconUrl = (channel.children() + root.children())
            .firstOrNull { it.tagName().equals("image", ignoreCase = true) }
            ?.children()?.firstOrNull { it.tagName().equals("url", ignoreCase = true) }
            ?.text()?.trim()?.let { UrlNormalizer.resolveUrl(channelBase.url, it) }
            ?.takeIf(FeedParsingSupport::isAcceptableBitmapUrl)

        val items = (channel.children() + root.children())
            .filter { it.tagName().equals("item", ignoreCase = true) }
            .distinct()

        val entries = items.map { item ->
            val itemBase = resolveJsoupXmlBase(item, channelBase)
            val rdfAbout = item.attr("rdf:about").trim().takeIf { it.isNotEmpty() }
                ?: item.attr("about").trim().takeIf { it.isNotEmpty() }
            val guidEl = item.children().firstOrNull { it.tagName().equals("guid", ignoreCase = true) }
            val guidText = guidEl?.text()?.trim()?.takeIf { it.isNotEmpty() }
            val remoteId = guidText ?: rdfAbout
            val guidPermaLink = !guidEl?.attr("isPermaLink").equals("false", ignoreCase = true)
            val linkEl = item.children().firstOrNull { it.tagName().equals("link", ignoreCase = true) }
            val linkBase = linkEl?.let { resolveJsoupXmlBase(it, itemBase) } ?: itemBase
            val rawLink = linkEl?.text()?.trim()
            val canonicalLink = UrlNormalizer.resolveUrl(linkBase.url, rawLink)
                ?: if (guidPermaLink && guidText != null) UrlNormalizer.normalize(guidText) else null
                ?: rdfAbout?.let { UrlNormalizer.resolveUrl(itemBase.url, it) }
            val itemTitle = item.children()
                .firstOrNull { it.tagName().equals("title", ignoreCase = true) }
                ?.text()?.trim().orEmpty()
            val creator = item.children()
                .firstOrNull { it.tagName().equals("dc:creator", ignoreCase = true) }
                ?.text()?.trim()?.takeIf { it.isNotEmpty() }
                ?: item.children().firstOrNull { it.tagName().equals("author", ignoreCase = true) }
                    ?.text()?.trim()?.takeIf { it.isNotEmpty() }
            val descriptionEl = item.children()
                .firstOrNull { it.tagName().equals("description", ignoreCase = true) }
            val description = descriptionEl?.let { extractJsoupContent(it) }
            val contentEncodedEl = item.children()
                .firstOrNull { it.tagName().equals("content:encoded", ignoreCase = true) }
            val contentEncoded = contentEncodedEl?.let { extractJsoupContent(it) }
            val dateText = item.children()
                .firstOrNull {
                    it.tagName().equals("pubDate", ignoreCase = true) ||
                        it.tagName().equals("dc:date", ignoreCase = true)
                }?.text()?.trim()
            val mediaCover = extractJsoupMediaCover(item, itemBase.url)
            val bodyElement = if (contentEncoded != null) contentEncodedEl else descriptionEl
            val bodyBase = bodyElement?.let { resolveJsoupXmlBase(it, itemBase) } ?: itemBase
            val effectiveBase = if (bodyBase.hasExplicitXmlBase) {
                bodyBase.url
            } else {
                canonicalLink ?: itemBase.url
            }

            ParsedArticle(
                remoteId = remoteId,
                canonicalLink = canonicalLink,
                baseUrl = effectiveBase,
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
        val feedBase = resolveJsoupXmlBase(root, BaseEntry(sourceUrl, hasExplicitXmlBase = false))
        val titleEl = root.children().firstOrNull { it.tagName().equals("title", ignoreCase = true) }
        val title = titleEl?.let { decodeAtomPlainText(it.text(), it.attr("type")) }
            ?.takeIf { it.isNotEmpty() }
            ?: FeedParsingSupport.fallbackHostTitle(sourceUrl)
        val siteUrl = root.children()
            .firstOrNull {
                it.tagName().equals("link", ignoreCase = true) &&
                    (it.attr("rel").isBlank() || it.attr("rel").equals("alternate", ignoreCase = true))
            }?.attr("href")?.let { UrlNormalizer.resolveUrl(feedBase.url, it) }
        val iconUrl = root.children()
            .filter { it.tagName().equals("icon", ignoreCase = true) || it.tagName().equals("logo", ignoreCase = true) }
            .firstNotNullOfOrNull { el ->
                UrlNormalizer.resolveUrl(feedBase.url, el.text().trim())
                    ?.takeIf(FeedParsingSupport::isAcceptableBitmapUrl)
            }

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
                val canonicalLink = UrlNormalizer.resolveUrl(entryBase.url, altHref)
                val author = entry.children()
                    .firstOrNull { it.tagName().equals("author", ignoreCase = true) }
                    ?.children()?.firstOrNull { it.tagName().equals("name", ignoreCase = true) }
                    ?.text()?.trim()?.takeIf { it.isNotEmpty() }
                val summaryEl = entry.children()
                    .firstOrNull { it.tagName().equals("summary", ignoreCase = true) }
                val summary = summaryEl?.let { el -> normalizeAtomBodyByType(extractJsoupContent(el).orEmpty(), el.attr("type")) }
                val contentEl = entry.children()
                    .firstOrNull { it.tagName().equals("content", ignoreCase = true) }
                val content = contentEl?.let { el -> normalizeAtomBodyByType(extractJsoupContent(el).orEmpty(), el.attr("type")) }
                val publishedRaw = entry.children()
                    .firstOrNull { it.tagName().equals("published", ignoreCase = true) }?.text()
                    ?: entry.children().firstOrNull { it.tagName().equals("updated", ignoreCase = true) }?.text()
                val mediaCover = extractJsoupMediaCover(entry, entryBase.url)
                    ?: linkEls.firstNotNullOfOrNull { linkEl ->
                        val type = linkEl.attr("type")
                        if (linkEl.attr("rel").equals("enclosure", ignoreCase = true) &&
                            type.startsWith("image/", ignoreCase = true) &&
                            !type.equals("image/svg+xml", ignoreCase = true)
                        ) {
                            resolveAcceptableCoverUrl(entryBase.url, linkEl.attr("href"))
                        } else {
                            null
                        }
                    }
                val bodyElement = if (content != null) contentEl else summaryEl
                val bodyBase = bodyElement?.let { resolveJsoupXmlBase(it, entryBase) } ?: entryBase
                val effectiveBase = if (bodyBase.hasExplicitXmlBase) {
                    bodyBase.url
                } else {
                    canonicalLink ?: entryBase.url
                }

                ParsedArticle(
                    remoteId = remoteId,
                    canonicalLink = canonicalLink,
                    baseUrl = effectiveBase,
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

    private fun resolveJsoupXmlBase(element: Element, inherited: BaseEntry): BaseEntry {
        val attr = element.attr("xml:base").takeIf { it.isNotBlank() } ?: return inherited
        return BaseEntry(
            url = UrlNormalizer.resolveUrl(inherited.url, attr) ?: inherited.url,
            hasExplicitXmlBase = true,
        )
    }

    private fun extractJsoupContent(element: Element): String? {
        val raw = if (element.childrenSize() > 0) element.html() else element.text()
        return raw.trim().takeIf { it.isNotEmpty() }
    }

    private fun extractJsoupMediaCover(parent: Element, baseUrl: String): String? {
        for (child in parent.children()) {
            val childBase = resolveJsoupXmlBase(child, BaseEntry(baseUrl, hasExplicitXmlBase = false)).url
            val tag = child.tagName().lowercase(Locale.ROOT)
            if (tag == "media:group") {
                extractJsoupMediaCover(child, childBase)?.let { return it }
                continue
            }
            val candidateUrl = when {
                tag == "media:thumbnail" && !hasSmallJsoupMediaDimension(child) ->
                    resolveAcceptableCoverUrl(childBase, child.attr("url"))
                tag == "media:content" && !hasSmallJsoupMediaDimension(child) -> {
                    val resolved = resolveAcceptableCoverUrl(childBase, child.attr("url"))
                    resolved?.takeIf {
                        isImageMediaContent(
                            medium = child.attr("medium").ifBlank { null },
                            type = child.attr("type").ifBlank { null },
                            resolvedUrl = it,
                        )
                    }
                }
                tag == "enclosure" &&
                    child.attr("type").startsWith("image/", ignoreCase = true) &&
                    !child.attr("type").equals("image/svg+xml", ignoreCase = true) ->
                    resolveAcceptableCoverUrl(childBase, child.attr("url"))
                else -> null
            }
            if (candidateUrl != null) {
                return candidateUrl
            }
        }
        return null
    }

    private fun hasSmallJsoupMediaDimension(element: Element): Boolean =
        FeedParsingSupport.isSmallDimensionPx(element.attr("width")) ||
            FeedParsingSupport.isSmallDimensionPx(element.attr("height"))

    private fun isMediaNamespace(ns: String): Boolean =
        ns.contains("mrss", ignoreCase = true) || ns.contains("media", ignoreCase = true)

    private fun isRssCoreNamespace(ns: String): Boolean =
        ns.isEmpty() ||
            ns.equals(RSS10_NAMESPACE, ignoreCase = true) ||
            ns.equals(RSS090_NAMESPACE, ignoreCase = true)

    private fun isImageMediaContent(medium: String?, type: String?, resolvedUrl: String): Boolean =
        when {
            medium.equals("image", ignoreCase = true) -> true
            type != null -> type.startsWith("image/", ignoreCase = true) &&
                !type.equals("image/svg+xml", ignoreCase = true)
            medium == null -> FeedParsingSupport.hasBitmapImageExtension(resolvedUrl)
            else -> false
        }

    private fun normalizeAtomBodyByType(raw: String, type: String?): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val isPlainText = type.isNullOrBlank() || type.equals("text", ignoreCase = true)
        return if (isPlainText) FeedParsingSupport.escapeHtmlText(trimmed) else trimmed
    }

    private data class BaseEntry(
        val url: String,
        val hasExplicitXmlBase: Boolean,
    )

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
        const val RSS090_NAMESPACE = "http://my.netscape.com/rdf/simple/0.9/"
        const val RDF_NAMESPACE = "http://www.w3.org/1999/02/22-rdf-syntax-ns#"
        val XML_ENCODING_REGEX = Regex("""<\?xml[^>]*encoding\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val STRAY_AMPERSAND_REGEX = Regex("""&(?!(?:amp|lt|gt|quot|apos|#\d+|#x[0-9a-fA-F]+);)""")
    }
}
