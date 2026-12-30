package com.arvinsyt.loomfeed.core.feed

import com.arvinsyt.loomfeed.core.model.DispatcherProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext

class ArticleBodyParserTest {

    @Test
    fun parseSync_mergesContiguousParagraphsAndPreservesBlockAndInlineTypes() {
        val html = """
            <h2>章节标题</h2>
            <p>第一段含 <strong>加粗</strong>、<em>斜体</em>、<code>inline()</code> 和 <a href="https://example.com/ref">外链</a>。</p>
            <p>第二段紧跟第一段，应合并进同一段落组以便跨段选字。</p>
            <blockquote><p>一段纸感引用文字。</p></blockquote>
            <pre><code class="language-kotlin">fun greet() = println("hello")</code></pre>
            <figure>
              <a href="https://example.com/full">
                <img src="https://example.com/img.png" alt="示意图" width="800" height="450" />
              </a>
              <figcaption>图 1：示意图注</figcaption>
            </figure>
            <ol start="3">
              <li>有序条目三</li>
              <li>有序条目四</li>
            </ol>
            <hr />
            <p>分割线后的独立段落。</p>
        """.trimIndent()

        val result = ArticleBodyParser.parseSync(
            html = html,
            baseUrl = "https://example.com/posts/1",
        )

        assertEquals(8, result.blocks.size)

        val heading = result.blocks[0] as ArticleBodyBlock.Heading
        assertEquals(2, heading.level)
        assertEquals("章节标题", heading.text.text)

        val firstGroup = result.blocks[1] as ArticleBodyBlock.ParagraphGroup
        assertEquals(2, firstGroup.paragraphs.size)
        val p1 = firstGroup.paragraphs[0]
        assertTrue(p1.text.contains("加粗"))
        assertTrue(p1.spans.any { it is InlineSpan.Bold && p1.text.substring(it.start, it.end) == "加粗" })
        assertTrue(p1.spans.any { it is InlineSpan.Italic && p1.text.substring(it.start, it.end) == "斜体" })
        assertTrue(p1.spans.any { it is InlineSpan.Code && p1.text.substring(it.start, it.end) == "inline()" })
        assertTrue(
            p1.spans.any {
                it is InlineSpan.Link &&
                    it.url == "https://example.com/ref" &&
                    p1.text.substring(it.start, it.end) == "外链"
            },
        )
        assertEquals("第二段紧跟第一段，应合并进同一段落组以便跨段选字。", firstGroup.paragraphs[1].text)

        val quote = result.blocks[2] as ArticleBodyBlock.Blockquote
        assertEquals(1, quote.blocks.size)
        val quoteGroup = quote.blocks[0] as ArticleBodyBlock.ParagraphGroup
        assertEquals("一段纸感引用文字。", quoteGroup.paragraphs.single().text)

        val code = result.blocks[3] as ArticleBodyBlock.CodeBlock
        assertEquals("kotlin", code.language)
        assertEquals("""fun greet() = println("hello")""", code.code)

        val image = result.blocks[4] as ArticleBodyBlock.ImageBlock
        assertEquals("https://example.com/img.png", image.imageUrl)
        assertEquals("示意图", image.alt)
        assertEquals("图 1：示意图注", image.caption)
        assertEquals("https://example.com/full", image.linkUrl)
        assertEquals(800, image.widthPx)
        assertEquals(450, image.heightPx)

        val list = result.blocks[5] as ArticleBodyBlock.ListBlock
        assertTrue(list.ordered)
        assertEquals(3, list.startIndex)
        assertEquals(listOf("有序条目三", "有序条目四"), list.items.map { it.paragraphs.single().text })

        assertTrue(result.blocks[6] is ArticleBodyBlock.Divider)

        val trailingGroup = result.blocks[7] as ArticleBodyBlock.ParagraphGroup
        assertEquals(listOf("分割线后的独立段落。"), trailingGroup.paragraphs.map { it.text })
    }

    @Test
    fun parseSync_splitsParagraphGroupAroundInlineImagesAndPreservesSupplementaryEmoji() {
        val html = """
            <p>前文段落 🧵 含补充平面字符 𠀀</p>
            <p>紧邻前文<img src="https://example.com/mid.webp" alt="插图" />后半段文本</p>
            <p>尾段应与后半段合并</p>
        """.trimIndent()

        val result = ArticleBodyParser.parseSync(html, baseUrl = "https://example.com/post")

        assertEquals(3, result.blocks.size)
        val before = result.blocks[0] as ArticleBodyBlock.ParagraphGroup
        assertEquals(listOf("前文段落 🧵 含补充平面字符 𠀀", "紧邻前文"), before.paragraphs.map { it.text })
        val image = result.blocks[1] as ArticleBodyBlock.ImageBlock
        assertEquals("https://example.com/mid.webp", image.imageUrl)
        val after = result.blocks[2] as ArticleBodyBlock.ParagraphGroup
        assertEquals(listOf("后半段文本", "尾段应与后半段合并"), after.paragraphs.map { it.text })
    }

    @Test
    fun parseSync_classifiesSimpleAndComplexTablesAccordingToAdr0003() {
        val simpleHtml = """
            <table>
              <thead><tr><th>字段</th><th>默认值</th><th>范围</th><th>说明</th></tr></thead>
              <tbody>
                <tr><td>字号</td><td>16sp</td><td>14–20sp</td><td>正文大小</td></tr>
                <tr><td>行距</td><td>1.7x</td><td>1.5–1.9x</td><td>中文阅读</td></tr>
              </tbody>
            </table>
        """.trimIndent()

        val simpleBlock = ArticleBodyParser.parseSync(simpleHtml).blocks.single() as ArticleBodyBlock.SimpleTable
        assertEquals(listOf("字段", "默认值", "范围", "说明"), simpleBlock.headers.map { it.text })
        assertEquals(2, simpleBlock.rows.size)
        assertEquals("16sp", simpleBlock.rows[0][1].text)

        // Merged cells (colspan > 1) -> ComplexTable with effective spanned column count
        val mergedHtml = """
            <table>
              <tr><th colspan="2">汇总</th><th colspan="2">备注</th></tr>
              <tr><td>A</td><td>1</td><td>ok</td><td>done</td></tr>
            </table>
        """.trimIndent()
        val mergedBlock = ArticleBodyParser.parseSync(mergedHtml).blocks.single() as ArticleBodyBlock.ComplexTable
        assertTrue(mergedBlock.hasMergedCells)
        assertEquals(2, mergedBlock.rowCount)
        assertEquals(4, mergedBlock.columnCount)
        assertTrue(mergedBlock.rawHtml.contains("colspan=\"2\""))

        // All rows using colspan="2" still compute summed column count (4, not 2)
        val allSpannedHtml = """
            <table>
              <tr><th colspan="2">左组</th><th colspan="2">右组</th></tr>
              <tr><td colspan="2">1</td><td colspan="2">2</td></tr>
            </table>
        """.trimIndent()
        val allSpannedBlock = ArticleBodyParser.parseSync(allSpannedHtml).blocks.single() as ArticleBodyBlock.ComplexTable
        assertEquals(4, allSpannedBlock.columnCount)

        // > 4 columns -> ComplexTable
        val wideHtml = """
            <table>
              <tr><th>C1</th><th>C2</th><th>C3</th><th>C4</th><th>C5</th></tr>
              <tr><td>1</td><td>2</td><td>3</td><td>4</td><td>5</td></tr>
            </table>
        """.trimIndent()
        val wideBlock = ArticleBodyParser.parseSync(wideHtml).blocks.single() as ArticleBodyBlock.ComplexTable
        assertFalse(wideBlock.hasMergedCells)
        assertEquals(5, wideBlock.columnCount)

        // > 20 rows -> ComplexTable (20 rows is still simple, 21 rows is complex)
        val rows20 = (1..20).joinToString("") { "<tr><td>行$it</td><td>值$it</td></tr>" }
        val boundarySimple = ArticleBodyParser.parseSync("<table>$rows20</table>").blocks.single()
        assertTrue(boundarySimple is ArticleBodyBlock.SimpleTable)

        val rows21 = (1..21).joinToString("") { "<tr><td>行$it</td><td>值$it</td></tr>" }
        val tallComplex = ArticleBodyParser.parseSync("<table>$rows21</table>").blocks.single() as ArticleBodyBlock.ComplexTable
        assertEquals(21, tallComplex.rowCount)
        assertEquals(2, tallComplex.columnCount)
    }

    @Test
    fun parseSync_extractsRelativeAndResolvedFootnotesAndStripsBacklinks() {
        val rawHtml = """
            <p>纸感排版讲究测距<sup id="fnref:1"><a href="#fn:1">1</a></sup>与留白<sup id="fnref:2"><a href="https://example.com/posts/typography#fn:2">2</a></sup>。</p>
            <h2 id="section-next">下一节</h2>
            <p>可参考<a href="#section-next">下一节</a>的细节。</p>
            <ol>
              <li id="fn:1">每行约 20 个汉字最护眼，详见 <a href="https://example.com/spec">规格</a>。<a href="#fnref:1">↩</a></li>
              <li id="fn:2">留白让视线自然停顿。<a href="#fnref:2">↩︎</a></li>
            </ol>
        """.trimIndent()

        // Run through ArticleContentSanitizer first to mirror real Room storage
        val sanitized = ArticleContentSanitizer.sanitize(
            rawHtml = rawHtml,
            rawSummary = null,
            baseUrl = "https://example.com/posts/typography",
            mediaCoverUrl = null,
        )

        val parsed = ArticleBodyParser.parseSync(
            html = sanitized.bodyHtml,
            baseUrl = "https://example.com/posts/typography",
        )

        assertEquals(2, parsed.footnotes.size)
        val fn1 = parsed.footnotes["fn:1"]!!
        assertEquals("1", fn1.label)
        assertEquals("每行约 20 个汉字最护眼，详见 规格。", fn1.content.text)
        assertFalse(fn1.content.text.contains("↩"))
        assertTrue(fn1.content.spans.any { it is InlineSpan.Link && it.url == "https://example.com/spec" })

        val fn2 = parsed.footnotes["fn:2"]!!
        assertEquals("2", fn2.label)
        assertEquals("留白让视线自然停顿。", fn2.content.text)

        // Paragraph contains FootnoteRef spans, and pure-footnote <ol> is not duplicated as a body ListBlock
        val firstParagraph = (parsed.blocks[0] as ArticleBodyBlock.ParagraphGroup).paragraphs.single()
        val refSpans = firstParagraph.spans.filterIsInstance<InlineSpan.FootnoteRef>()
        assertEquals(listOf("fn:1", "fn:2"), refSpans.map { it.footnoteId })
        assertTrue(parsed.blocks.none { it is ArticleBodyBlock.ListBlock })
        // Heading anchor "#section-next" was NOT misclassified as a footnote
        assertFalse(parsed.footnotes.containsKey("section-next"))
    }

    @Test
    fun parse_runsOnDefaultDispatcherAndUsesLru10MemoryCache() = runTest {
        val delegate = StandardTestDispatcher(testScheduler)
        var defaultDispatchCount = 0
        val countingDefault = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                defaultDispatchCount += 1
                delegate.dispatch(context, block)
            }
        }
        val dispatchers = object : DispatcherProvider {
            override val main: CoroutineDispatcher = delegate
            override val io: CoroutineDispatcher = delegate
            override val default: CoroutineDispatcher = countingDefault
        }

        val parser = ArticleBodyParser(dispatcherProvider = dispatchers)

        // Fill 10 entries
        val firstParsed = parser.parse(articleId = 1L, bodyHtml = "<p>文章 1</p>")
        for (id in 2L..10L) {
            parser.parse(articleId = id, bodyHtml = "<p>文章 $id</p>")
        }
        assertEquals(10, defaultDispatchCount)

        // Accessing article 1 hits LRU cache without re-dispatching to Default and marks it recently used
        val cachedFirst = parser.parse(articleId = 1L, bodyHtml = "<p>文章 1</p>")
        assertSame(firstParsed, cachedFirst)
        assertEquals(10, defaultDispatchCount)

        // Adding article 11 evicts least-recently-used article 2, keeping article 1 cached
        parser.parse(articleId = 11L, bodyHtml = "<p>文章 11</p>")
        assertEquals(11, defaultDispatchCount)

        assertSame(firstParsed, parser.parse(articleId = 1L, bodyHtml = "<p>文章 1</p>"))
        assertEquals(11, defaultDispatchCount)

        // Article 2 was evicted so parsing it dispatches again and returns a new instance
        val reparsedTwo = parser.parse(articleId = 2L, bodyHtml = "<p>文章 2</p>")
        assertEquals(12, defaultDispatchCount)
        assertNotSame(firstParsed, reparsedTwo)
    }

    @Test
    fun parseSync_handlesSanitizedFootnotesAcrossMismatchedXmlBaseBlankBaseAndMultipleParagraphs() {
        val rawHtml = """
            <p>正文引用<sup id="fnref:1"><a href="#fn:1">1</a></sup>。</p>
            <ol>
              <li id="fn:1"><p>脚注第一段。</p><p>脚注第二段。</p><a href="#fnref:1">↩</a></li>
            </ol>
        """.trimIndent()

        // 1. Sanitized with xml:base / feed.xml, later parsed with article canonicalLink on same host
        val sanitizedWithFeedBase = ArticleContentSanitizer.sanitize(
            rawHtml = rawHtml,
            rawSummary = null,
            baseUrl = "https://example.com/feed.xml",
            mediaCoverUrl = null,
        )
        val parsedMismatchedBase = ArticleBodyParser.parseSync(
            html = sanitizedWithFeedBase.bodyHtml,
            baseUrl = "https://example.com/posts/deep-dive",
        )
        val fn1 = parsedMismatchedBase.footnotes["fn:1"]!!
        assertEquals("脚注第一段。\n\n脚注第二段。", fn1.content.text)

        // 2. Sanitized with empty baseUrl still preserves fragment-only footnote links
        val sanitizedWithBlankBase = ArticleContentSanitizer.sanitize(
            rawHtml = rawHtml,
            rawSummary = null,
            baseUrl = null,
            mediaCoverUrl = null,
        )
        val parsedBlankBase = ArticleBodyParser.parseSync(
            html = sanitizedWithBlankBase.bodyHtml,
            baseUrl = null,
        )
        assertEquals("脚注第一段。\n\n脚注第二段。", parsedBlankBase.footnotes["fn:1"]?.content?.text)
    }

    @Test
    fun parseSync_extractsNestedImagesInsideParagraphWrappersAndListItems() {
        val html = """
            <p><span><img src="https://example.com/wrapped.png" alt="包裹图" /></span></p>
            <p><a href="https://example.com/target">图文混排<img src="https://example.com/linked.jpg" alt="带链图" /></a></p>
            <ul>
              <li>列表说明<img src="https://example.com/list-img.webp" alt="列表图" /></li>
            </ul>
        """.trimIndent()

        val parsed = ArticleBodyParser.parseSync(html, baseUrl = "https://example.com/post")
        val images = parsed.blocks.filterIsInstance<ArticleBodyBlock.ImageBlock>()
        assertEquals(2, images.size)
        assertEquals("https://example.com/wrapped.png", images[0].imageUrl)
        assertEquals("https://example.com/linked.jpg", images[1].imageUrl)
        assertEquals("https://example.com/target", images[1].linkUrl)

        val listBlock = parsed.blocks.filterIsInstance<ArticleBodyBlock.ListBlock>().single()
        assertEquals("列表说明", listBlock.items.single().paragraphs.single().text)
        assertEquals("https://example.com/list-img.webp", listBlock.items.single().images.single().imageUrl)
    }

    @Test
    fun parseSync_assignsSequentialGalleryIndicesAcrossTopLevelBlockquoteAndListImages() {
        val html = """
            <figure>
              <a href="https://example.com/detail-1">
                <img src="https://example.com/1.jpg" alt="图一" width="900" height="600" />
              </a>
              <figcaption>第一张带链图</figcaption>
            </figure>
            <p><a href="https://example.com/badge"><img src="https://example.com/badge.png" alt="小徽章" width="88" height="31" /></a></p>
            <blockquote>
              <p>引用说明</p>
              <img src="https://example.com/2.gif" alt="引用动图" />
            </blockquote>
            <ul>
              <li>
                列表图文
                <img src="https://example.com/3.png" alt="列表图" />
                <ul>
                  <li><img src="https://example.com/4.webp" alt="嵌套列表图" /></li>
                </ul>
              </li>
            </ul>
            <p><img src="https://example.com/1.jpg" alt="复用URL第五张" /></p>
        """.trimIndent()

        val parsed = ArticleBodyParser.parseSync(html, baseUrl = "https://example.com/post")

        assertEquals(5, parsed.galleryImages.size)
        assertEquals(listOf(0, 1, 2, 3, 4), parsed.galleryImages.map { it.galleryIndex })
        assertEquals(
            listOf(
                "https://example.com/1.jpg",
                "https://example.com/2.gif",
                "https://example.com/3.png",
                "https://example.com/4.webp",
                "https://example.com/1.jpg",
            ),
            parsed.galleryImages.map { it.imageUrl },
        )
        assertEquals("https://example.com/detail-1", parsed.galleryImages[0].linkUrl)
        assertEquals("第一张带链图", parsed.galleryImages[0].caption)

        val topImage = parsed.blocks[0] as ArticleBodyBlock.ImageBlock
        val smallBadge = parsed.blocks[1] as ArticleBodyBlock.ImageBlock
        val quoteImage = (parsed.blocks[2] as ArticleBodyBlock.Blockquote).blocks[1] as ArticleBodyBlock.ImageBlock
        val listBlock = parsed.blocks[3] as ArticleBodyBlock.ListBlock
        val listImage = listBlock.items.single().images.single()
        val nestedImage = listBlock.items.single().nestedLists.single().items.single().images.single()
        val lastImage = parsed.blocks[4] as ArticleBodyBlock.ImageBlock

        assertEquals(0, topImage.galleryIndex)
        assertEquals(-1, smallBadge.galleryIndex)
        assertEquals(1, quoteImage.galleryIndex)
        assertEquals(2, listImage.galleryIndex)
        assertEquals(3, nestedImage.galleryIndex)
        assertEquals(4, lastImage.galleryIndex)
    }

    @Test
    fun extractDisplayHost_stripsWwwAndRejectsInvalidUrls() {
        assertEquals("example.com", UrlNormalizer.extractDisplayHost("https://www.example.com/posts/1"))
        assertEquals("feeds.loomweekly.example", UrlNormalizer.extractDisplayHost("https://feeds.loomweekly.example/a/b"))
        assertNull(UrlNormalizer.extractDisplayHost("javascript:alert(1)"))
        assertNull(UrlNormalizer.extractDisplayHost("   "))
        assertNull(UrlNormalizer.extractDisplayHost(null))
    }
}
