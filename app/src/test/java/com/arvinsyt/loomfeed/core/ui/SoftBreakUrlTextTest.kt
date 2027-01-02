package com.arvinsyt.loomfeed.core.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SoftBreakUrlTextTest {

    @Test
    fun insertUrlSoftBreaks_leavesProseWithoutUrlsUnchanged() {
        val prose = "这是一段没有网址的中文摘要，包含 English words 和数字 2026。"
        assertEquals(prose, insertUrlSoftBreaks(prose))

        val annotated = AnnotatedString(prose)
        assertEquals(annotated, insertUrlSoftBreaks(annotated))
    }

    @Test
    fun insertUrlSoftBreaks_insertsZeroWidthBreaksAtUrlDelimitersWithoutSplittingProtocolSlashes() {
        val raw = "参考 https://example.com/2026/01/very-long-article_slug?ref=loomfeed&page=2#top 详情"
        val wrapped = insertUrlSoftBreaks(raw)

        // Protocol double-slash stays intact as "//" followed by ZWSP
        assertTrue(wrapped.contains("https://\u200Bexample.\u200Bcom/\u200B2026/\u200B01/\u200B"))
        assertTrue(wrapped.contains("very-\u200Blong-\u200Barticle_\u200Bslug?\u200Bref=\u200Bloomfeed&\u200Bpage=\u200B2#\u200Btop"))
        assertFalse(wrapped.contains("/\u200B/"))
        // Stripping ZWSP recovers the exact original text
        assertEquals(raw, wrapped.replace("\u200B", ""))
    }

    @Test
    fun insertUrlSoftBreaks_remapsSpanStylesAndLinkAnnotationsPreservingOriginalUrl() {
        val url = "https://loomfeed.example.org/docs/guide?topic=accessibility&mode=large"
        val prefix = "查看 "
        val suffix = " 指南"
        val annotated = buildAnnotatedString {
            append(prefix)
            val start = length
            append(url)
            val end = length
            addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, end)
            addLink(
                clickable = LinkAnnotation.Clickable(
                    tag = "link:$url",
                    linkInteractionListener = {},
                ),
                start = start,
                end = end,
            )
            append(suffix)
        }

        val result = insertUrlSoftBreaks(annotated)
        assertEquals(annotated.text, result.text.replace("\u200B", ""))
        assertTrue(result.text.contains("\u200B"))

        assertEquals(1, result.spanStyles.size)
        val span = result.spanStyles.single()
        assertEquals(url, result.text.substring(span.start, span.end).replace("\u200B", ""))

        val links = result.getLinkAnnotations(0, result.length)
        assertEquals(1, links.size)
        val link = links.single()
        assertEquals(url, result.text.substring(link.start, link.end).replace("\u200B", ""))
        assertEquals("link:$url", (link.item as LinkAnnotation.Clickable).tag)
    }

    @Test
    fun insertUrlSoftBreaks_preservesSupplementaryEmojiAndCjkAroundUrls() {
        val raw = "🎉新版本 https://example.com/release/v1.0.0 𠀀发布"
        val wrapped = insertUrlSoftBreaks(raw)
        assertEquals(raw, wrapped.replace("\u200B", ""))
        assertTrue(wrapped.startsWith("🎉新版本 "))
        assertTrue(wrapped.endsWith(" 𠀀发布"))
    }
}
