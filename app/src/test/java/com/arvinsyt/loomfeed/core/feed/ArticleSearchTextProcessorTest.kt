package com.arvinsyt.loomfeed.core.feed

import com.arvinsyt.loomfeed.core.model.HighlightSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArticleSearchTextProcessorTest {

    @Test
    fun pretokenizeForIndex_separatesEachCjkCharAndKeepsContiguousLatinAndDigitsIntact() {
        assertEquals(
            "安 卓 Kotlin 协 程 实 战 2026",
            ArticleSearchTextProcessor.pretokenizeForIndex("安卓Kotlin协程实战2026"),
        )
        assertEquals(
            "Room 3 与 FTS5 离 线 搜 索",
            ArticleSearchTextProcessor.pretokenizeForIndex("Room 3与FTS5离线搜索"),
        )
    }

    @Test
    fun pretokenizeForIndex_preservesSupplementaryCjkAndStripsPunctuationSafely() {
        // U+20000 (𠀀) is a CJK Extension B supplementary character (surrogate pair in UTF-16)
        val extB = "\uD840\uDC00"
        val emoji = "\uD83D\uDE80"
        assertEquals(
            "$extB 汉 字 Kotlin 3",
            ArticleSearchTextProcessor.pretokenizeForIndex("${extB}汉字${emoji}Kotlin-3!"),
        )
    }

    @Test
    fun compileQuery_handlesSingleTwoAndThreePlusCjkAndLatinPrefixAndMultiWordAnd() {
        val singleCjk = ArticleSearchTextProcessor.compileQuery("安")
        assertNotNull(singleCjk)
        assertEquals("\"安\"", singleCjk!!.matchExpression)

        val twoCjk = ArticleSearchTextProcessor.compileQuery("安卓")
        assertNotNull(twoCjk)
        assertEquals("\"安 卓\"", twoCjk!!.matchExpression)

        val threePlusCjk = ArticleSearchTextProcessor.compileQuery("离线阅读器")
        assertNotNull(threePlusCjk)
        assertEquals("\"离 线 阅 读 器\"", threePlusCjk!!.matchExpression)

        val latinPrefix = ArticleSearchTextProcessor.compileQuery("Kot")
        assertNotNull(latinPrefix)
        assertEquals("\"Kot\"*", latinPrefix!!.matchExpression)

        val mixed = ArticleSearchTextProcessor.compileQuery("安卓Kotlin 协程 FTS5")
        assertNotNull(mixed)
        assertEquals("\"安 卓\" AND \"Kotlin\"* AND \"协 程\" AND \"FTS5\"*", mixed!!.matchExpression)
    }

    @Test
    fun compileQuery_escapesFts5SpecialSymbolsAndReservedOperators() {
        val reservedOperators = ArticleSearchTextProcessor.compileQuery("OR NOT AND NEAR")
        assertNotNull(reservedOperators)
        assertEquals("\"OR\"* AND \"NOT\"* AND \"AND\"* AND \"NEAR\"*", reservedOperators!!.matchExpression)

        val specialSymbols = ArticleSearchTextProcessor.compileQuery("\"title\":foo* -bar (baz)+")
        assertNotNull(specialSymbols)
        assertEquals("\"title\"* AND \"foo\"* AND \"bar\"* AND \"baz\"*", specialSymbols!!.matchExpression)

        assertNull(ArticleSearchTextProcessor.compileQuery(""))
        assertNull(ArticleSearchTextProcessor.compileQuery("   "))
        assertNull(ArticleSearchTextProcessor.compileQuery("\"\"\" *** --- ::: () ^ {}"))
    }

    @Test
    fun highlightText_matchesCjkSubstringsAndCaseInsensitiveLatinWordPrefixesOnly() {
        val compiled = ArticleSearchTextProcessor.compileQuery("安卓 kot")!!
        val result = ArticleSearchTextProcessor.highlightText(
            text = "深度解析安卓与Kotlin协程，不误标dakota",
            terms = compiled.highlightTerms,
        )

        val highlightedSegments = result.highlights.map { result.text.substring(it.start, it.end) }
        assertEquals(listOf("安卓", "Kot"), highlightedSegments)
        assertFalse(result.text.contains("安 卓"))
    }

    @Test
    fun buildContextSnippet_extracts20LeadingAnd60TrailingCodePointsWithoutPretokenizationSpaces() {
        val prefix = "一二三四五六七八九十一二三四五六七八九十甲乙丙丁戊" // 25 CJK chars
        val keyword = "离线阅读"
        val suffix = "零一二三四五六七八九零一二三四五六七八九零一二三四五六七八九零一二三四五六七八九零一二三四五六七八九零一二三四五六七八九超长尾部" // 64 CJK chars
        val body = prefix + keyword + suffix

        val compiled = ArticleSearchTextProcessor.compileQuery(keyword)!!
        val snippet = ArticleSearchTextProcessor.buildContextSnippet(
            bodyPlainText = body,
            summary = "备用摘要",
            terms = compiled.highlightTerms,
        )

        assertTrue("Snippet should start with ellipsis when truncated at head", snippet.text.startsWith("…"))
        assertTrue("Snippet should end with ellipsis when truncated at tail", snippet.text.endsWith("…"))
        assertFalse("Snippet must never expose pretokenized CJK spaces", snippet.text.contains("离 线"))

        val expectedLeading = prefix.takeLast(20)
        val expectedTrailing = suffix.take(60)
        assertEquals("…$expectedLeading$keyword$expectedTrailing…", snippet.text)

        val highlighted = snippet.highlights.map { snippet.text.substring(it.start, it.end) }
        assertEquals(listOf(keyword), highlighted)
    }

    @Test
    fun buildContextSnippet_preservesSurrogatePairsAtWindowBoundariesAndFallsBackToSummaryWhenBodyMisses() {
        val extB = "\uD840\uDC00"
        val body = extB.repeat(25) + "目标词" + extB.repeat(65)
        val compiled = ArticleSearchTextProcessor.compileQuery("目标词")!!
        val snippet = ArticleSearchTextProcessor.buildContextSnippet(
            bodyPlainText = body,
            summary = "备用摘要",
            terms = compiled.highlightTerms,
        )
        assertEquals("…${extB.repeat(20)}目标词${extB.repeat(60)}…", snippet.text)
        assertEquals(
            listOf(HighlightSpan(snippet.text.indexOf("目标词"), snippet.text.indexOf("目标词") + 3)),
            snippet.highlights,
        )

        val fallbackQuery = ArticleSearchTextProcessor.compileQuery("作者名")!!
        val fallbackSnippet = ArticleSearchTextProcessor.buildContextSnippet(
            bodyPlainText = "正文里面不包含匹配词",
            summary = "这是文章原本的自然摘要",
            terms = fallbackQuery.highlightTerms,
        )
        assertEquals("这是文章原本的自然摘要", fallbackSnippet.text)
        assertTrue(fallbackSnippet.highlights.isEmpty())
    }

    @Test
    fun cjkClassification_handlesIdeographicZeroAndIgnoresCjkPunctuationAndCombiningMarks() {
        assertEquals("二 〇 二 六", ArticleSearchTextProcessor.pretokenizeForIndex("二〇二六"))
        assertEquals("\"二 〇 二 六\"", ArticleSearchTextProcessor.compileQuery("二〇二六")?.matchExpression)

        assertNull("Katakana middle dot alone must not compile to an FTS query", ArticleSearchTextProcessor.compileQuery("・゠"))
        assertEquals(
            "\"ス テ ィ ー ブ\" AND \"ジ ョ ブ ズ\"",
            ArticleSearchTextProcessor.compileQuery("スティーブ・ジョブズ")?.matchExpression,
        )

        // Combining voiced mark stays attached to its kana rather than splitting into a standalone token
        assertEquals("か\u3099 わ", ArticleSearchTextProcessor.pretokenizeForIndex("か\u3099わ"))
    }

    @Test
    fun highlightAndSnippet_foldDiacriticsAndPreserveCombiningMarksMatchingUnicode61() {
        val compiledCafe = ArticleSearchTextProcessor.compileQuery("cafe")!!
        val highlightedComposed = ArticleSearchTextProcessor.highlightText("Welcome to Café au lait", compiledCafe.highlightTerms)
        assertEquals(
            listOf("Café"),
            highlightedComposed.highlights.map { highlightedComposed.text.substring(it.start, it.end) },
        )

        val snippet = ArticleSearchTextProcessor.buildContextSnippet(
            bodyPlainText = "Morning notes about café and résumé formatting.",
            summary = "fallback",
            terms = compiledCafe.highlightTerms,
        )
        assertEquals(listOf("café"), snippet.highlights.map { snippet.text.substring(it.start, it.end) })

        // Decomposed NFD e + combining acute accent must not split the combining mark on prefix "e"
        val compiledE = ArticleSearchTextProcessor.compileQuery("e")!!
        val nfdResult = ArticleSearchTextProcessor.highlightText("e\u0301cole", compiledE.highlightTerms)
        assertEquals(
            listOf("e\u0301"),
            nfdResult.highlights.map { nfdResult.text.substring(it.start, it.end) },
        )
    }
}
