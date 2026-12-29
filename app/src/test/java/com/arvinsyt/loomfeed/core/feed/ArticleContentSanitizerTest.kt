package com.arvinsyt.loomfeed.core.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArticleContentSanitizerTest {

    @Test
    fun sanitize_stripsScriptsInlineStylesAndDangerousLinksWhileResolvingRelativeUrls() {
        val rawHtml = """
            <div style="color:red" onclick="evil()">
              <script>alert('xss')</script>
              <style>p { font-size: 99px; }</style>
              <p style="margin:0">你好 <strong>Loomfeed</strong>，<a href="/posts/2#top" onclick="steal()">阅读更多</a></p>
              <p><a href="javascript:alert(1)">危险链接</a></p>
              <img src="images/hero.jpg" alt="封面" width="600" height="400" style="border:1px solid #000" />
            </div>
        """.trimIndent()

        val result = ArticleContentSanitizer.sanitize(
            rawHtml = rawHtml,
            rawSummary = null,
            baseUrl = "https://example.com/blog/post-1.html",
            mediaCoverUrl = null,
        )

        assertFalse(result.bodyHtml.contains("<script", ignoreCase = true))
        assertFalse(result.bodyHtml.contains("<style", ignoreCase = true))
        assertFalse(result.bodyHtml.contains("style=", ignoreCase = true))
        assertFalse(result.bodyHtml.contains("onclick=", ignoreCase = true))
        assertFalse(result.bodyHtml.contains("javascript:", ignoreCase = true))
        assertTrue(result.bodyHtml.contains("https://example.com/posts/2"))
        assertTrue(result.bodyHtml.contains("https://example.com/blog/images/hero.jpg"))
        assertTrue(result.bodyPlainText.contains("你好 Loomfeed"))
        assertEquals("https://example.com/blog/images/hero.jpg", result.coverImageUrl)
    }

    @Test
    fun sanitize_truncatesSummaryAt240CharsAndFallsBackToBodyPlainText() {
        val longText = "织".repeat(300)
        val fromSummary = ArticleContentSanitizer.sanitize(
            rawHtml = "<p>正文</p>",
            rawSummary = "<p>$longText</p>",
            baseUrl = "https://example.com/",
            mediaCoverUrl = null,
        )
        assertEquals(240, fromSummary.summary.length)
        assertTrue(fromSummary.summary.endsWith("…"))

        val fallback = ArticleContentSanitizer.sanitize(
            rawHtml = "<p>这是从正文回退提取的摘要内容。</p>",
            rawSummary = "   ",
            baseUrl = "https://example.com/",
            mediaCoverUrl = null,
        )
        assertEquals("这是从正文回退提取的摘要内容。", fallback.summary)
    }

    @Test
    fun sanitize_prefersValidMediaCoverAndFiltersSmallSvgAndDataUriImages() {
        val htmlWithDirtyImages = """
            <img src="data:image/png;base64,AAAA" width="300" height="300" />
            <img src="https://example.com/icon.svg?v=1" width="300" height="300" />
            <img src="https://example.com/pixel.gif" width="1" height="1" />
            <img src="https://example.com/avatar.png" width="64" height="64" />
            <img src="https://example.com/real-cover.webp" width="800" height="600" />
        """.trimIndent()

        val bodyFallback = ArticleContentSanitizer.sanitize(
            rawHtml = htmlWithDirtyImages,
            rawSummary = null,
            baseUrl = "https://example.com/",
            mediaCoverUrl = null,
        )
        assertEquals("https://example.com/real-cover.webp", bodyFallback.coverImageUrl)

        val preferredMedia = ArticleContentSanitizer.sanitize(
            rawHtml = htmlWithDirtyImages,
            rawSummary = null,
            baseUrl = "https://example.com/",
            mediaCoverUrl = "https://cdn.example.com/media-cover.jpg",
        )
        assertEquals("https://cdn.example.com/media-cover.jpg", preferredMedia.coverImageUrl)

        val rejectedMediaFallsBack = ArticleContentSanitizer.sanitize(
            rawHtml = "<p>无图正文</p>",
            rawSummary = null,
            baseUrl = "https://example.com/",
            mediaCoverUrl = "https://cdn.example.com/vector.svg",
        )
        assertNull(rejectedMediaFallsBack.coverImageUrl)
    }

    @Test
    fun sanitize_filtersFeedburnerAndTrackingPixelsFromCoverSelection() {
        val html = """
            <img src="https://feeds.feedburner.com/~ff/Blog?d=abc" width="200" height="200" />
            <img src="https://sb.scorecardresearch.com/p?c1=2" width="200" height="200" />
            <img src="https://example.com/track/1x1.png" />
            <img src="https://example.com/media/article-photo.jpg" width="600" height="400" />
        """.trimIndent()

        val result = ArticleContentSanitizer.sanitize(
            rawHtml = html,
            rawSummary = null,
            baseUrl = "https://example.com/",
            mediaCoverUrl = "https://pixel.wp.com/b.gif?host=example.com",
        )
        assertEquals("https://example.com/media/article-photo.jpg", result.coverImageUrl)
    }
}
