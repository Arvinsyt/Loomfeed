package com.arvinsyt.loomfeed.core.feed

import com.arvinsyt.loomfeed.core.model.DispatcherProvider
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.net.URI
import java.util.Locale

class ArticleBodyParser(
    private val dispatcherProvider: DispatcherProvider,
    private val maxCacheEntries: Int = DEFAULT_CACHE_SIZE,
) {
    private val cacheLock = Any()
    private val cache = object : LinkedHashMap<CacheKey, ParsedArticleBody>(
        maxCacheEntries.coerceAtLeast(1) + 1,
        0.75f,
        true,
    ) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, ParsedArticleBody>?): Boolean =
            size > maxCacheEntries
    }

    suspend fun parse(
        articleId: Long,
        bodyHtml: String,
        baseUrl: String? = null,
    ): ParsedArticleBody {
        val key = CacheKey(
            articleId = articleId,
            bodyHtml = bodyHtml,
            baseUrl = baseUrl,
        )
        synchronized(cacheLock) {
            cache[key]?.let { return it }
        }
        val parsed = withContext(dispatcherProvider.default) {
            parseSync(html = bodyHtml, baseUrl = baseUrl)
        }
        synchronized(cacheLock) {
            cache[key] = parsed
        }
        return parsed
    }

    private data class CacheKey(
        val articleId: Long,
        val bodyHtml: String,
        val baseUrl: String?,
    )

    companion object {
        private const val DEFAULT_CACHE_SIZE = 10
        private const val SIMPLE_TABLE_MAX_COLUMNS = 4
        private const val SIMPLE_TABLE_MAX_ROWS = 20
        private const val REGULAR_IMAGE_MIN_DECLARED_PX = 120

        private val LANGUAGE_CLASS_REGEX = Regex("""(?:^|\s)(?:language|lang)-([a-zA-Z0-9_+#.-]+)""")
        private val FOOTNOTE_ID_REGEX = Regex("""(?i)^(fn|footnote|note|endnote|ref|cite|bib)(?:[-_:.]|\d).*""")
        private val FOOTNOTE_LABEL_REGEX = Regex("""^(?:\[?\d+]?|[*†‡§]+|注\d+)$""")
        private val BACKLINK_TEXT_SET = setOf("↩", "↩︎", "↩️", "↑", "^", "⏎", "back", "返回")
        private val HEADING_TAGS = setOf("h1", "h2", "h3", "h4", "h5", "h6")
        private val WRAPPER_CONTAINER_TAGS = setOf("div", "section", "article", "main", "aside", "header", "footer")
        private val FOOTNOTE_BLOCK_BREAK_TAGS = setOf("p", "div", "blockquote", "li", "dd", "dt")
        private val BLOCK_TAGS = setOf(
            "p", "h1", "h2", "h3", "h4", "h5", "h6",
            "blockquote", "pre", "ul", "ol", "li", "dl", "dt", "dd",
            "hr", "figure", "table", "div", "section", "article", "main", "aside", "header", "footer",
        )
        private val TABLE_OUTPUT_SETTINGS: Document.OutputSettings = Document.OutputSettings()
            .prettyPrint(false)

        internal fun parseSync(
            html: String,
            baseUrl: String? = null,
        ): ParsedArticleBody {
            if (html.isBlank()) {
                return ParsedArticleBody(blocks = emptyList(), footnotes = emptyMap())
            }
            val safeBase = baseUrl?.trim().orEmpty()
            val document = Jsoup.parseBodyFragment(html, safeBase)
            document.outputSettings(TABLE_OUTPUT_SETTINGS)

            val resolvedBase = safeBase.ifEmpty { null }
            val footnoteIndex = extractFootnotes(
                body = document.body(),
                baseUrl = resolvedBase,
            )
            val rawBlocks = BlockConverter(
                baseUrl = resolvedBase,
                footnoteIndex = footnoteIndex,
            ).parseContainerBlocks(document.body())
            val galleryImages = mutableListOf<ArticleBodyBlock.ImageBlock>()
            val indexedBlocks = assignGalleryIndices(rawBlocks, galleryImages)
            return ParsedArticleBody(
                blocks = indexedBlocks,
                footnotes = footnoteIndex.footnotes,
                galleryImages = galleryImages.toList(),
            )
        }

        private fun assignGalleryIndices(
            blocks: List<ArticleBodyBlock>,
            galleryOut: MutableList<ArticleBodyBlock.ImageBlock>,
        ): List<ArticleBodyBlock> = blocks.map { block ->
            when (block) {
                is ArticleBodyBlock.ImageBlock -> indexImageBlock(block, galleryOut)

                is ArticleBodyBlock.Blockquote -> {
                    block.copy(blocks = assignGalleryIndices(block.blocks, galleryOut))
                }

                is ArticleBodyBlock.ListBlock -> {
                    block.copy(items = assignListItemGalleryIndices(block.items, galleryOut))
                }

                else -> block
            }
        }

        private fun assignListItemGalleryIndices(
            items: List<ListItemBlock>,
            galleryOut: MutableList<ArticleBodyBlock.ImageBlock>,
        ): List<ListItemBlock> = items.map { item ->
            val indexedImages = item.images.map { img -> indexImageBlock(img, galleryOut) }
            val indexedNested = item.nestedLists.map { nested ->
                nested.copy(items = assignListItemGalleryIndices(nested.items, galleryOut))
            }
            item.copy(images = indexedImages, nestedLists = indexedNested)
        }

        private fun indexImageBlock(
            block: ArticleBodyBlock.ImageBlock,
            galleryOut: MutableList<ArticleBodyBlock.ImageBlock>,
        ): ArticleBodyBlock.ImageBlock {
            if (!isGalleryEligibleImage(block)) {
                return block.copy(galleryIndex = -1)
            }
            val indexed = block.copy(galleryIndex = galleryOut.size)
            galleryOut += indexed
            return indexed
        }

        private fun isGalleryEligibleImage(block: ArticleBodyBlock.ImageBlock): Boolean {
            val w = block.widthPx
            val h = block.heightPx
            if (w == null && h == null) return true
            val maxDeclared = when {
                w != null && h != null -> maxOf(w, h)
                w != null -> w
                else -> h!!
            }
            return maxDeclared >= REGULAR_IMAGE_MIN_DECLARED_PX
        }

        private class FootnoteIndex(
            val footnotes: Map<String, ArticleFootnote>,
            val refAnchorToFootnoteId: Map<Element, String>,
            val consumedDefinitionListItems: Set<Element>,
        ) {
            companion object {
                val EMPTY = FootnoteIndex(
                    footnotes = emptyMap(),
                    refAnchorToFootnoteId = emptyMap(),
                    consumedDefinitionListItems = emptySet(),
                )
            }
        }

        private fun extractFootnotes(
            body: Element,
            baseUrl: String?,
        ): FootnoteIndex {
            val baseUri = baseUrl?.let { runCatching { URI(stripFragment(it)) }.getOrNull() }
            val footnotes = linkedMapOf<String, ArticleFootnote>()
            val refAnchorToFootnoteId = mutableMapOf<Element, String>()
            val consumedListItems = mutableSetOf<Element>()

            for (anchor in body.select("a[href]")) {
                val rawHref = anchor.attr("href").trim()
                val targetId = extractCandidateDocumentFragment(rawHref, baseUri) ?: continue
                val target = body.getElementById(targetId) ?: continue
                if (target === body || target.tagName().lowercase(Locale.ROOT) in HEADING_TAGS) continue
                if (isAncestorOrSelf(target, anchor)) continue
                if (!looksLikeFootnoteRef(anchor, targetId, target)) continue

                val definitionContainer = resolveFootnoteDefinitionContainer(target) ?: continue
                if (isAncestorOrSelf(definitionContainer, anchor)) continue

                val label = cleanFootnoteLabel(anchor.text(), fallbackIndex = footnotes.size + 1)
                if (targetId !in footnotes) {
                    val content = extractFootnoteContent(
                        definitionElement = definitionContainer,
                        anchor = anchor,
                        baseUrl = baseUrl,
                    )
                    if (!content.isBlank) {
                        footnotes[targetId] = ArticleFootnote(
                            id = targetId,
                            label = label,
                            content = content,
                        )
                        if (definitionContainer.tagName().equals("li", ignoreCase = true)) {
                            consumedListItems.add(definitionContainer)
                        }
                    }
                }
                if (targetId in footnotes) {
                    refAnchorToFootnoteId[anchor] = targetId
                }
            }

            return FootnoteIndex(
                footnotes = footnotes,
                refAnchorToFootnoteId = refAnchorToFootnoteId,
                consumedDefinitionListItems = consumedListItems,
            )
        }

        private fun extractCandidateDocumentFragment(
            rawHref: String,
            baseUri: URI?,
        ): String? {
            if (rawHref.isEmpty()) return null
            if (rawHref.startsWith("#")) {
                return rawHref.substring(1).trim().takeIf { it.isNotEmpty() }
            }
            val hashIndex = rawHref.indexOf('#')
            if (hashIndex <= 0 || hashIndex == rawHref.lastIndex) return null
            val fragment = rawHref.substring(hashIndex + 1).trim()
            if (fragment.isEmpty()) return null

            val prefix = rawHref.substring(0, hashIndex)
            val linkUri = runCatching { URI(stripFragment(prefix)) }.getOrNull() ?: return null
            val linkHost = linkUri.host?.lowercase(Locale.ROOT) ?: return null
            // Accept same-origin resolved fragments because Sync sanitization may have resolved
            // relative "#fn:1" against xml:base or feed.canonicalUrl instead of article.canonicalLink.
            if (baseUri == null) return fragment
            val baseHost = baseUri.host?.lowercase(Locale.ROOT)
            return if (baseHost == null || baseHost == linkHost) fragment else null
        }

        private fun stripFragment(url: String): String {
            val withoutHash = url.substringBefore('#')
            return UrlNormalizer.normalize(withoutHash) ?: withoutHash.trim()
        }

        private fun isAncestorOrSelf(candidate: Element, node: Element): Boolean {
            var current: Element? = node
            while (current != null) {
                if (current === candidate) return true
                current = current.parent()
            }
            return false
        }

        private fun looksLikeFootnoteRef(
            anchor: Element,
            targetId: String,
            target: Element,
        ): Boolean {
            val parentTag = anchor.parent()?.tagName()?.lowercase(Locale.ROOT)
            if (parentTag == "sup" || anchor.selectFirst("sup") != null) return true
            if (FOOTNOTE_ID_REGEX.matches(targetId)) return true
            val anchorId = anchor.id()
            if (anchorId.isNotEmpty() && FOOTNOTE_ID_REGEX.matches(anchorId)) return true
            val text = anchor.text().trim()
            if (FOOTNOTE_LABEL_REGEX.matches(text)) return true
            val targetTag = target.tagName().lowercase(Locale.ROOT)
            return targetTag == "li" && target.parent()?.tagName()?.lowercase(Locale.ROOT) in setOf("ol", "ul")
        }

        private fun resolveFootnoteDefinitionContainer(target: Element): Element? {
            val tag = target.tagName().lowercase(Locale.ROOT)
            if (tag == "a" && target.text().isBlank()) {
                val parent = target.parent()
                if (parent != null && parent.tagName().lowercase(Locale.ROOT) in setOf("li", "p", "div", "dd")) {
                    return parent
                }
            }
            return target
        }

        private fun cleanFootnoteLabel(rawText: String, fallbackIndex: Int): String {
            val trimmed = rawText.trim().removePrefix("[").removeSuffix("]").trim()
            return trimmed.ifEmpty { fallbackIndex.toString() }
        }

        private fun extractFootnoteContent(
            definitionElement: Element,
            anchor: Element,
            baseUrl: String?,
        ): RichText {
            val clone = definitionElement.clone()
            val refId = anchor.id().ifEmpty { anchor.parent()?.id().orEmpty() }
            for (backLink in clone.select("a")) {
                val text = backLink.text().trim().lowercase(Locale.ROOT)
                val href = backLink.attr("href").trim()
                val pointsToRef = refId.isNotEmpty() &&
                    (href == "#$refId" || href.endsWith("#$refId"))
                if (pointsToRef || text in BACKLINK_TEXT_SET || text.startsWith("↩")) {
                    backLink.remove()
                }
            }
            return BlockConverter(
                baseUrl = baseUrl,
                footnoteIndex = FootnoteIndex.EMPTY,
            ).extractRichText(
                nodes = clone.childNodes(),
                preserveBlockBreaks = true,
            )
        }

        private class BlockConverter(
            private val baseUrl: String?,
            private val footnoteIndex: FootnoteIndex,
        ) {
            fun parseContainerBlocks(container: Element): List<ArticleBodyBlock> {
                val result = mutableListOf<ArticleBodyBlock>()
                val pendingParagraphs = mutableListOf<RichText>()
                val inlineBuffer = mutableListOf<Node>()

                fun flushParagraphGroup() {
                    flushInlineNodesTo(inlineBuffer, pendingParagraphs)
                    if (pendingParagraphs.isNotEmpty()) {
                        result += ArticleBodyBlock.ParagraphGroup(pendingParagraphs.toList())
                        pendingParagraphs.clear()
                    }
                }

                for (child in container.childNodes()) {
                    when (child) {
                        is TextNode -> {
                            if (!child.isBlank || inlineBuffer.isNotEmpty()) {
                                inlineBuffer.add(child)
                            }
                        }

                        is Element -> {
                            val tag = child.tagName().lowercase(Locale.ROOT)
                            when {
                                tag in HEADING_TAGS -> {
                                    flushParagraphGroup()
                                    val level = tag.substring(1).toIntOrNull()?.coerceIn(1, 6) ?: 2
                                    val richText = extractRichText(child.childNodes())
                                    if (!richText.isBlank) {
                                        result += ArticleBodyBlock.Heading(level = level, text = richText)
                                    }
                                }

                                tag == "p" -> {
                                    flushInlineNodesTo(inlineBuffer, pendingParagraphs)
                                    parseParagraphElement(
                                        paragraph = child,
                                        pendingParagraphs = pendingParagraphs,
                                        flushParagraphGroup = ::flushParagraphGroup,
                                        emitBlock = { result += it },
                                    )
                                }

                                tag == "blockquote" -> {
                                    flushParagraphGroup()
                                    val inner = parseContainerBlocks(child)
                                    if (inner.isNotEmpty()) {
                                        result += ArticleBodyBlock.Blockquote(inner)
                                    }
                                }

                                tag == "pre" -> {
                                    flushParagraphGroup()
                                    parseCodeBlock(child)?.let { result += it }
                                }

                                tag == "ul" || tag == "ol" -> {
                                    flushParagraphGroup()
                                    parseListBlock(child)?.let { result += it }
                                }

                                tag == "dl" -> {
                                    flushParagraphGroup()
                                    parseDefinitionList(child)?.let { result += it }
                                }

                                tag == "hr" -> {
                                    flushParagraphGroup()
                                    result += ArticleBodyBlock.Divider
                                }

                                tag == "figure" -> {
                                    flushParagraphGroup()
                                    parseFigureElement(child)?.let { result += it }
                                        ?: result.addAll(parseContainerBlocks(child))
                                }

                                tag == "img" || (tag == "a" && isStandaloneImageAnchor(child)) -> {
                                    flushParagraphGroup()
                                    extractStandaloneImageBlock(child)?.let { result += it }
                                }

                                tag == "table" -> {
                                    flushParagraphGroup()
                                    parseTableElement(child)?.let { result += it }
                                }

                                tag in WRAPPER_CONTAINER_TAGS -> {
                                    if (containsBlockChildren(child) ||
                                        child.selectFirst("img, table, pre, ul, ol, blockquote, hr") != null
                                    ) {
                                        flushInlineNodesTo(inlineBuffer, pendingParagraphs)
                                        val nested = parseContainerBlocks(child)
                                        for (block in nested) {
                                            if (block is ArticleBodyBlock.ParagraphGroup) {
                                                pendingParagraphs.addAll(block.paragraphs)
                                            } else {
                                                flushParagraphGroup()
                                                result += block
                                            }
                                        }
                                    } else {
                                        flushInlineNodesTo(inlineBuffer, pendingParagraphs)
                                        val text = extractRichText(child.childNodes())
                                        if (!text.isBlank) {
                                            pendingParagraphs += text
                                        }
                                    }
                                }

                                else -> inlineBuffer.add(child)
                            }
                        }
                    }
                }

                flushParagraphGroup()
                return result
            }

            private fun flushInlineNodesTo(
                inlineNodes: MutableList<Node>,
                targetParagraphs: MutableList<RichText>,
            ) {
                if (inlineNodes.isEmpty()) return
                val richText = extractRichText(inlineNodes)
                inlineNodes.clear()
                if (!richText.isBlank) {
                    targetParagraphs += richText
                }
            }

            private fun parseParagraphElement(
                paragraph: Element,
                pendingParagraphs: MutableList<RichText>,
                flushParagraphGroup: () -> Unit,
                emitBlock: (ArticleBodyBlock) -> Unit,
            ) {
                if (paragraph.selectFirst("img") == null) {
                    val richText = extractRichText(paragraph.childNodes())
                    if (!richText.isBlank) {
                        pendingParagraphs += richText
                    }
                    return
                }

                val inlineChunk = mutableListOf<Node>()

                fun walk(nodes: List<Node>, activeLinkUrl: String?) {
                    for (child in nodes) {
                        if (child is Element) {
                            val tag = child.tagName().lowercase(Locale.ROOT)
                            when {
                                tag == "img" -> {
                                    flushInlineNodesTo(inlineChunk, pendingParagraphs)
                                    val imageBlock = parseImageElement(
                                        img = child,
                                        linkUrl = activeLinkUrl,
                                        caption = null,
                                    )
                                    if (imageBlock != null) {
                                        flushParagraphGroup()
                                        emitBlock(imageBlock)
                                    }
                                }

                                child.selectFirst("img") != null -> {
                                    val nextLinkUrl = if (tag == "a") {
                                        resolveSafeLinkUrl(child.attr("href")) ?: activeLinkUrl
                                    } else {
                                        activeLinkUrl
                                    }
                                    walk(child.childNodes(), nextLinkUrl)
                                }

                                else -> inlineChunk.add(child)
                            }
                        } else {
                            inlineChunk.add(child)
                        }
                    }
                }

                walk(paragraph.childNodes(), activeLinkUrl = null)
                flushInlineNodesTo(inlineChunk, pendingParagraphs)
            }

            private fun extractStandaloneImageBlock(element: Element): ArticleBodyBlock.ImageBlock? {
                val tag = element.tagName().lowercase(Locale.ROOT)
                return when {
                    tag == "img" -> parseImageElement(element, linkUrl = null, caption = null)
                    tag == "a" && isStandaloneImageAnchor(element) -> {
                        val img = element.selectFirst("img") ?: return null
                        parseImageElement(
                            img = img,
                            linkUrl = resolveSafeLinkUrl(element.attr("href")),
                            caption = null,
                        )
                    }

                    else -> null
                }
            }

            private fun parseFigureElement(figure: Element): ArticleBodyBlock? {
                val table = figure.selectFirst("table")
                if (table != null) {
                    val caption = figure.selectFirst("figcaption")?.text()?.trim()?.takeIf { it.isNotEmpty() }
                    return parseTableElement(table, externalCaption = caption)
                }

                val img = figure.selectFirst("img") ?: return null
                val parentAnchor = img.parents().firstOrNull {
                    it.tagName().equals("a", ignoreCase = true) && isAncestorOrSelf(figure, it)
                }
                val linkUrl = parentAnchor?.let { resolveSafeLinkUrl(it.attr("href")) }
                val caption = figure.selectFirst("figcaption")?.text()?.trim()?.takeIf { it.isNotEmpty() }
                return parseImageElement(
                    img = img,
                    linkUrl = linkUrl,
                    caption = caption,
                )
            }

            private fun parseImageElement(
                img: Element,
                linkUrl: String?,
                caption: String?,
            ): ArticleBodyBlock.ImageBlock? {
                val rawSrc = img.attr("src").trim()
                if (rawSrc.isEmpty() || rawSrc.startsWith("data:", ignoreCase = true)) return null
                val resolvedSrc = UrlNormalizer.resolveUrl(baseUrl, rawSrc) ?: return null
                val widthPx = parsePositiveIntPx(img.attr("width"))
                val heightPx = parsePositiveIntPx(img.attr("height"))
                if (widthPx != null && heightPx != null && widthPx <= 1 && heightPx <= 1) return null

                val alt = img.attr("alt").trim().takeIf { it.isNotEmpty() }
                    ?: img.attr("title").trim().takeIf { it.isNotEmpty() }

                return ArticleBodyBlock.ImageBlock(
                    imageUrl = resolvedSrc,
                    alt = alt,
                    caption = caption,
                    linkUrl = linkUrl,
                    widthPx = widthPx,
                    heightPx = heightPx,
                )
            }

            private fun parseListBlock(listElement: Element): ArticleBodyBlock.ListBlock? {
                val ordered = listElement.tagName().equals("ol", ignoreCase = true)
                val startIndex = if (ordered) {
                    listElement.attr("start").trim().toIntOrNull()?.coerceAtLeast(0) ?: 1
                } else {
                    1
                }
                val items = mutableListOf<ListItemBlock>()
                for (li in listElement.children()) {
                    if (!li.tagName().equals("li", ignoreCase = true)) continue
                    if (li in footnoteIndex.consumedDefinitionListItems) continue
                    parseListItem(li)?.let { items += it }
                }
                if (items.isEmpty()) return null
                return ArticleBodyBlock.ListBlock(
                    ordered = ordered,
                    startIndex = startIndex,
                    items = items,
                )
            }

            private fun parseListItem(li: Element): ListItemBlock? {
                val paragraphs = mutableListOf<RichText>()
                val images = mutableListOf<ArticleBodyBlock.ImageBlock>()
                val nestedLists = mutableListOf<ArticleBodyBlock.ListBlock>()
                val inlineNodes = mutableListOf<Node>()

                fun collectInlineOrImages(nodes: List<Node>, activeLinkUrl: String?) {
                    for (child in nodes) {
                        if (child is Element) {
                            val tag = child.tagName().lowercase(Locale.ROOT)
                            when {
                                tag == "ul" || tag == "ol" -> {
                                    flushInlineNodesTo(inlineNodes, paragraphs)
                                    parseListBlock(child)?.let { nestedLists += it }
                                }

                                tag == "img" -> {
                                    flushInlineNodesTo(inlineNodes, paragraphs)
                                    parseImageElement(child, linkUrl = activeLinkUrl, caption = null)
                                        ?.let { images += it }
                                }

                                tag == "figure" -> {
                                    flushInlineNodesTo(inlineNodes, paragraphs)
                                    val figImage = parseFigureElement(child) as? ArticleBodyBlock.ImageBlock
                                    if (figImage != null) {
                                        images += figImage
                                    }
                                }

                                tag == "p" || tag == "div" -> {
                                    flushInlineNodesTo(inlineNodes, paragraphs)
                                    collectInlineOrImages(child.childNodes(), activeLinkUrl)
                                    flushInlineNodesTo(inlineNodes, paragraphs)
                                }

                                child.selectFirst("img") != null -> {
                                    val nextLink = if (tag == "a") {
                                        resolveSafeLinkUrl(child.attr("href")) ?: activeLinkUrl
                                    } else {
                                        activeLinkUrl
                                    }
                                    collectInlineOrImages(child.childNodes(), nextLink)
                                }

                                else -> inlineNodes.add(child)
                            }
                        } else {
                            inlineNodes.add(child)
                        }
                    }
                }

                collectInlineOrImages(li.childNodes(), activeLinkUrl = null)
                flushInlineNodesTo(inlineNodes, paragraphs)

                if (paragraphs.isEmpty() && images.isEmpty() && nestedLists.isEmpty()) return null
                return ListItemBlock(
                    paragraphs = paragraphs,
                    images = images,
                    nestedLists = nestedLists,
                )
            }

            private fun parseDefinitionList(dl: Element): ArticleBodyBlock.ListBlock? {
                val items = mutableListOf<ListItemBlock>()
                var pendingTerm: RichText? = null
                for (child in dl.children()) {
                    when (child.tagName().lowercase(Locale.ROOT)) {
                        "dt" -> {
                            pendingTerm?.let { items += ListItemBlock(paragraphs = listOf(it)) }
                            val rawTerm = extractRichText(child.childNodes())
                            pendingTerm = if (!rawTerm.isBlank) {
                                RichText(
                                    text = rawTerm.text,
                                    spans = rawTerm.spans + InlineSpan.Bold(0, rawTerm.text.length),
                                )
                            } else {
                                null
                            }
                        }

                        "dd" -> {
                            val desc = extractRichText(child.childNodes())
                            val term = pendingTerm
                            pendingTerm = null
                            val paragraphs = buildList {
                                if (term != null) add(term)
                                if (!desc.isBlank) add(desc)
                            }
                            if (paragraphs.isNotEmpty()) {
                                items += ListItemBlock(paragraphs = paragraphs)
                            }
                        }
                    }
                }
                pendingTerm?.let { items += ListItemBlock(paragraphs = listOf(it)) }
                if (items.isEmpty()) return null
                return ArticleBodyBlock.ListBlock(ordered = false, startIndex = 1, items = items)
            }

            private fun parseTableElement(
                table: Element,
                externalCaption: String? = null,
            ): ArticleBodyBlock? {
                val caption = externalCaption
                    ?: table.children().firstOrNull { it.tagName().equals("caption", ignoreCase = true) }
                        ?.text()?.trim()?.takeIf { it.isNotEmpty() }

                val directRows = collectDirectTableRows(table)
                if (directRows.isEmpty()) return null

                var hasNestedTable = false
                var hasMergedCells = false
                var maxColumns = 0

                val parsedRows = mutableListOf<Pair<Boolean, List<RichText>>>()
                for ((isTheadRow, tr) in directRows) {
                    val cells = tr.children().filter {
                        it.tagName().equals("th", ignoreCase = true) ||
                            it.tagName().equals("td", ignoreCase = true)
                    }
                    if (cells.isEmpty()) continue

                    var allHeaderCells = true
                    var rowColumnSpanSum = 0
                    val cellTexts = mutableListOf<RichText>()
                    for (cell in cells) {
                        if (!cell.tagName().equals("th", ignoreCase = true)) {
                            allHeaderCells = false
                        }
                        if (cell.selectFirst("table") != null) {
                            hasNestedTable = true
                        }
                        val colspan = (cell.attr("colspan").trim().toIntOrNull() ?: 1).coerceAtLeast(1)
                        val rowspan = (cell.attr("rowspan").trim().toIntOrNull() ?: 1).coerceAtLeast(1)
                        rowColumnSpanSum += colspan
                        if (colspan > 1 || rowspan > 1) {
                            hasMergedCells = true
                        }
                        cellTexts += extractRichText(cell.childNodes())
                    }
                    if (rowColumnSpanSum > maxColumns) {
                        maxColumns = rowColumnSpanSum
                    }
                    parsedRows += (isTheadRow || allHeaderCells) to cellTexts
                }

                if (parsedRows.isEmpty() || maxColumns == 0) return null

                val totalRows = parsedRows.size
                val isComplex = hasNestedTable ||
                    hasMergedCells ||
                    maxColumns > SIMPLE_TABLE_MAX_COLUMNS ||
                    totalRows > SIMPLE_TABLE_MAX_ROWS

                if (isComplex) {
                    return ArticleBodyBlock.ComplexTable(
                        rawHtml = table.outerHtml(),
                        rowCount = totalRows,
                        columnCount = maxColumns,
                        hasMergedCells = hasMergedCells,
                        caption = caption,
                    )
                }

                val firstRowIsHeader = parsedRows.first().first
                val headers = if (firstRowIsHeader) {
                    padRow(parsedRows.first().second, maxColumns)
                } else {
                    emptyList()
                }
                val bodyRows = (if (firstRowIsHeader) parsedRows.drop(1) else parsedRows)
                    .map { padRow(it.second, maxColumns) }

                return ArticleBodyBlock.SimpleTable(
                    headers = headers,
                    rows = bodyRows,
                )
            }

            fun extractRichText(
                nodes: List<Node>,
                preserveBlockBreaks: Boolean = false,
            ): RichText {
                val builder = RichTextBuilder()
                appendInlineChildren(nodes, builder, preserveBlockBreaks)
                return builder.build()
            }

            private fun appendInlineChildren(
                nodes: List<Node>,
                builder: RichTextBuilder,
                preserveBlockBreaks: Boolean,
            ) {
                for (node in nodes) {
                    appendInlineNode(node, builder, preserveBlockBreaks)
                }
            }

            private fun appendInlineNode(
                node: Node,
                builder: RichTextBuilder,
                preserveBlockBreaks: Boolean,
            ) {
                when (node) {
                    is TextNode -> builder.appendCollapsedText(node.wholeText)
                    is Element -> {
                        val tag = node.tagName().lowercase(Locale.ROOT)
                        val simpleSpanFactory: ((Int, Int) -> InlineSpan)? = when (tag) {
                            "strong", "b" -> InlineSpan::Bold
                            "em", "i" -> InlineSpan::Italic
                            "u" -> InlineSpan::Underline
                            "del", "s", "strike" -> InlineSpan::Strikethrough
                            "code" -> InlineSpan::Code
                            "mark" -> InlineSpan::Mark
                            "sub" -> InlineSpan::Subscript
                            else -> null
                        }
                        when {
                            simpleSpanFactory != null -> builder.withSpan(simpleSpanFactory) {
                                appendInlineChildren(node.childNodes(), builder, preserveBlockBreaks)
                            }

                            tag == "br" -> builder.appendNewline()
                            tag == "img" -> Unit

                            preserveBlockBreaks && tag in FOOTNOTE_BLOCK_BREAK_TAGS -> {
                                builder.appendParagraphBreak()
                                appendInlineChildren(node.childNodes(), builder, preserveBlockBreaks = true)
                                builder.appendParagraphBreak()
                            }

                            tag == "sup" -> {
                                val soleFootnoteAnchor = node.children().singleOrNull()
                                    ?.takeIf { it.tagName().equals("a", ignoreCase = true) }
                                    ?.takeIf { it in footnoteIndex.refAnchorToFootnoteId }
                                if (soleFootnoteAnchor != null) {
                                    appendFootnoteRef(soleFootnoteAnchor, builder)
                                } else {
                                    builder.withSpan(InlineSpan::Superscript) {
                                        appendInlineChildren(node.childNodes(), builder, preserveBlockBreaks)
                                    }
                                }
                            }

                            tag == "a" -> {
                                val footnoteId = footnoteIndex.refAnchorToFootnoteId[node]
                                if (footnoteId != null) {
                                    appendFootnoteRef(node, builder)
                                } else {
                                    val resolvedUrl = resolveSafeLinkUrl(node.attr("href"))
                                    if (resolvedUrl != null) {
                                        builder.withSpan({ s, e -> InlineSpan.Link(s, e, resolvedUrl) }) {
                                            appendInlineChildren(node.childNodes(), builder, preserveBlockBreaks)
                                        }
                                    } else {
                                        appendInlineChildren(node.childNodes(), builder, preserveBlockBreaks)
                                    }
                                }
                            }

                            else -> appendInlineChildren(node.childNodes(), builder, preserveBlockBreaks)
                        }
                    }
                }
            }

            private fun appendFootnoteRef(
                anchor: Element,
                builder: RichTextBuilder,
            ) {
                val footnoteId = footnoteIndex.refAnchorToFootnoteId[anchor] ?: return
                val label = footnoteIndex.footnotes[footnoteId]?.label
                    ?: cleanFootnoteLabel(anchor.text(), fallbackIndex = 1)
                val displayToken = "[$label]"
                builder.withSpan({ s, e ->
                    InlineSpan.FootnoteRef(
                        start = s,
                        end = e,
                        footnoteId = footnoteId,
                        label = label,
                    )
                }) {
                    builder.appendLiteral(displayToken)
                }
            }

            private fun resolveSafeLinkUrl(rawHref: String?): String? {
                val trimmed = rawHref?.trim().orEmpty()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) return null
                val lower = trimmed.lowercase(Locale.ROOT)
                if (lower.startsWith("mailto:")) {
                    return trimmed
                }
                val normalized = UrlNormalizer.resolveUrl(baseUrl, trimmed) ?: return null
                val hashIndex = trimmed.indexOf('#')
                if (hashIndex in 0 until trimmed.lastIndex) {
                    val fragment = trimmed.substring(hashIndex)
                    return runCatching { URI(normalized).toString() + fragment }.getOrDefault(normalized)
                }
                return normalized
            }
        }

        private fun containsBlockChildren(element: Element): Boolean =
            element.children().any { it.tagName().lowercase(Locale.ROOT) in BLOCK_TAGS }

        private fun isStandaloneImageAnchor(anchor: Element): Boolean {
            val imgs = anchor.select("img")
            return imgs.size == 1 && anchor.text().isBlank()
        }

        private fun parseCodeBlock(preElement: Element): ArticleBodyBlock.CodeBlock? {
            val codeElement = preElement.children().firstOrNull { it.tagName().equals("code", ignoreCase = true) }
            val rawCode = (codeElement ?: preElement).wholeText()
            val normalizedCode = rawCode
                .replace("\r\n", "\n")
                .replace("\r", "\n")
                .removePrefix("\n")
                .removeSuffix("\n")
            if (normalizedCode.isBlank()) return null

            val language = extractLanguage(codeElement) ?: extractLanguage(preElement)
            return ArticleBodyBlock.CodeBlock(
                code = normalizedCode,
                language = language,
            )
        }

        private fun extractLanguage(element: Element?): String? {
            val classAttr = element?.attr("class").orEmpty()
            if (classAttr.isBlank()) return null
            val match = LANGUAGE_CLASS_REGEX.find(classAttr) ?: return null
            return match.groupValues[1].lowercase(Locale.ROOT).takeIf { it.isNotBlank() }
        }

        private fun parsePositiveIntPx(raw: String?): Int? {
            val cleaned = raw?.trim()?.lowercase(Locale.ROOT)?.removeSuffix("px")?.trim() ?: return null
            if (cleaned.isEmpty() || cleaned.endsWith("%")) return null
            return cleaned.toDoubleOrNull()?.toInt()?.takeIf { it > 0 }
        }

        private fun collectDirectTableRows(table: Element): List<Pair<Boolean, Element>> {
            val rows = mutableListOf<Pair<Boolean, Element>>()
            for (child in table.children()) {
                when (child.tagName().lowercase(Locale.ROOT)) {
                    "thead" -> child.children()
                        .filter { it.tagName().equals("tr", ignoreCase = true) }
                        .forEach { rows += true to it }

                    "tbody", "tfoot" -> child.children()
                        .filter { it.tagName().equals("tr", ignoreCase = true) }
                        .forEach { rows += false to it }

                    "tr" -> rows += false to child
                }
            }
            return rows
        }

        private fun padRow(row: List<RichText>, targetColumns: Int): List<RichText> =
            if (row.size >= targetColumns) {
                row
            } else {
                row + List(targetColumns - row.size) { RichText.EMPTY }
            }
    }
}

private class RichTextBuilder {
    private val sb = StringBuilder()
    private val spans = mutableListOf<InlineSpan>()
    private var pendingSpace = false
    private var pendingParagraphBreak = false

    fun appendCollapsedText(raw: String) {
        var index = 0
        while (index < raw.length) {
            val cp = raw.codePointAt(index)
            val charCount = Character.charCount(cp)
            if (Character.isWhitespace(cp)) {
                if (sb.isNotEmpty() && sb.last() != '\n' && !pendingParagraphBreak) {
                    pendingSpace = true
                }
            } else {
                flushSeparators()
                sb.appendCodePoint(cp)
            }
            index += charCount
        }
    }

    fun appendLiteral(text: String) {
        if (text.isEmpty()) return
        if (pendingParagraphBreak && sb.isNotEmpty()) {
            flushSeparators()
        } else {
            pendingSpace = false
        }
        sb.append(text)
    }

    fun appendNewline() {
        pendingSpace = false
        if (sb.isNotEmpty() && sb.last() != '\n') {
            sb.append('\n')
        }
    }

    fun appendParagraphBreak() {
        pendingSpace = false
        if (sb.isNotEmpty()) {
            pendingParagraphBreak = true
        }
    }

    private fun flushSeparators() {
        if (pendingParagraphBreak) {
            if (sb.isNotEmpty()) {
                if (sb.endsWith("\n\n")) {
                    // already separated
                } else if (sb.last() == '\n') {
                    sb.append('\n')
                } else {
                    sb.append("\n\n")
                }
            }
            pendingParagraphBreak = false
            pendingSpace = false
        } else if (pendingSpace) {
            sb.append(' ')
            pendingSpace = false
        }
    }

    fun withSpan(
        factory: (start: Int, end: Int) -> InlineSpan,
        block: () -> Unit,
    ) {
        val hadPendingSeparator = pendingSpace || pendingParagraphBreak
        val startBefore = sb.length
        block()
        val end = sb.length
        var actualStart = startBefore
        if (hadPendingSeparator) {
            while (actualStart < end && sb[actualStart].isWhitespace()) {
                actualStart += 1
            }
        }
        if (actualStart < end) {
            spans += factory(actualStart, end)
        }
    }

    fun build(): RichText {
        val rawText = sb.toString()
        val trimmedStart = rawText.indexOfFirst { !it.isWhitespace() }
        if (trimmedStart == -1) return RichText.EMPTY
        val trimmedEnd = rawText.indexOfLast { !it.isWhitespace() } + 1
        val finalText = rawText.substring(trimmedStart, trimmedEnd)
        val adjustedSpans = spans.mapNotNull { span ->
            val newStart = (span.start - trimmedStart).coerceIn(0, finalText.length)
            val newEnd = (span.end - trimmedStart).coerceIn(0, finalText.length)
            if (newStart >= newEnd) {
                null
            } else {
                span.withRange(newStart, newEnd)
            }
        }
        return RichText(text = finalText, spans = adjustedSpans)
    }

    private fun InlineSpan.withRange(newStart: Int, newEnd: Int): InlineSpan = when (this) {
        is InlineSpan.Bold -> copy(start = newStart, end = newEnd)
        is InlineSpan.Italic -> copy(start = newStart, end = newEnd)
        is InlineSpan.Underline -> copy(start = newStart, end = newEnd)
        is InlineSpan.Strikethrough -> copy(start = newStart, end = newEnd)
        is InlineSpan.Code -> copy(start = newStart, end = newEnd)
        is InlineSpan.Superscript -> copy(start = newStart, end = newEnd)
        is InlineSpan.Subscript -> copy(start = newStart, end = newEnd)
        is InlineSpan.Mark -> copy(start = newStart, end = newEnd)
        is InlineSpan.Link -> copy(start = newStart, end = newEnd)
        is InlineSpan.FootnoteRef -> copy(start = newStart, end = newEnd)
    }
}
