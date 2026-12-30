package com.arvinsyt.loomfeed.core.feed

data class ParsedArticleBody(
    val blocks: List<ArticleBodyBlock>,
    val footnotes: Map<String, ArticleFootnote> = emptyMap(),
    val galleryImages: List<ArticleBodyBlock.ImageBlock> = emptyList(),
)

data class ArticleFootnote(
    val id: String,
    val label: String,
    val content: RichText,
)

data class RichText(
    val text: String,
    val spans: List<InlineSpan> = emptyList(),
) {
    val isBlank: Boolean
        get() = text.isBlank()

    companion object {
        val EMPTY = RichText(text = "", spans = emptyList())
    }
}

sealed interface InlineSpan {
    val start: Int
    val end: Int

    data class Bold(override val start: Int, override val end: Int) : InlineSpan

    data class Italic(override val start: Int, override val end: Int) : InlineSpan

    data class Underline(override val start: Int, override val end: Int) : InlineSpan

    data class Strikethrough(override val start: Int, override val end: Int) : InlineSpan

    data class Code(override val start: Int, override val end: Int) : InlineSpan

    data class Superscript(override val start: Int, override val end: Int) : InlineSpan

    data class Subscript(override val start: Int, override val end: Int) : InlineSpan

    data class Mark(override val start: Int, override val end: Int) : InlineSpan

    data class Link(
        override val start: Int,
        override val end: Int,
        val url: String,
    ) : InlineSpan

    data class FootnoteRef(
        override val start: Int,
        override val end: Int,
        val footnoteId: String,
        val label: String,
    ) : InlineSpan
}

data class ListItemBlock(
    val paragraphs: List<RichText>,
    val images: List<ArticleBodyBlock.ImageBlock> = emptyList(),
    val nestedLists: List<ArticleBodyBlock.ListBlock> = emptyList(),
)

sealed interface ArticleBodyBlock {
    data class Heading(
        val level: Int,
        val text: RichText,
    ) : ArticleBodyBlock

    data class ParagraphGroup(
        val paragraphs: List<RichText>,
    ) : ArticleBodyBlock

    data class Blockquote(
        val blocks: List<ArticleBodyBlock>,
    ) : ArticleBodyBlock

    data class ListBlock(
        val ordered: Boolean,
        val startIndex: Int = 1,
        val items: List<ListItemBlock>,
    ) : ArticleBodyBlock

    data object Divider : ArticleBodyBlock

    data class ImageBlock(
        val imageUrl: String,
        val alt: String? = null,
        val caption: String? = null,
        val linkUrl: String? = null,
        val widthPx: Int? = null,
        val heightPx: Int? = null,
        val galleryIndex: Int = 0,
    ) : ArticleBodyBlock

    data class CodeBlock(
        val code: String,
        val language: String? = null,
    ) : ArticleBodyBlock

    data class SimpleTable(
        val headers: List<RichText>,
        val rows: List<List<RichText>>,
    ) : ArticleBodyBlock

    data class ComplexTable(
        val rawHtml: String,
        val rowCount: Int,
        val columnCount: Int,
        val hasMergedCells: Boolean,
        val caption: String? = null,
    ) : ArticleBodyBlock
}
