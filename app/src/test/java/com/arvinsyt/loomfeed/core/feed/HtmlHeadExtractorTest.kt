package com.arvinsyt.loomfeed.core.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class HtmlHeadExtractorTest {

    @Test
    fun extract_discoversRssAtomJsonLinksResolvesBaseAndSinksCommentFeeds() {
        val html = """
            <!doctype html>
            <html>
              <head>
                <meta charset="utf-8" />
                <base href="https://blog.example.com/site/" />
                <title>织物博客</title>
                <link rel="alternate" type="application/rss+xml" title="评论订阅" href="/comments/feed/" />
                <link rel="alternate" type="application/rss+xml" title="主站 RSS" href="feed.xml" />
                <link rel="alternate" type="application/atom+xml" title="Atom 源" href="/atom.xml#frag" />
                <link rel="alternate" type="application/feed+json" title="JSON Feed" href="feed.json" />
                <link rel="alternate" type="application/rss+xml" title="重复主站" href="https://blog.example.com/site/feed.xml" />
                <link rel="alternate" type="application/json+oembed" title="oEmbed" href="/oembed.json" />
                <link rel="stylesheet" href="/style.css" />
              </head>
              <body></body>
            </html>
        """.trimIndent()

        val result = HtmlHeadExtractor.extract(
            bytes = html.toByteArray(Charsets.UTF_8),
            pageUrl = "https://blog.example.com/",
        )

        assertEquals("织物博客", result.pageTitle)
        assertEquals(4, result.feedLinks.size)
        assertEquals("https://blog.example.com/site/feed.xml", result.feedLinks[0].url)
        assertFalse(result.feedLinks[0].isCommentFeed)
        assertEquals("https://blog.example.com/atom.xml", result.feedLinks[1].url)
        assertFalse(result.feedLinks[1].isCommentFeed)
        assertEquals("https://blog.example.com/site/feed.json", result.feedLinks[2].url)
        assertFalse(result.feedLinks[2].isCommentFeed)
        assertEquals("https://blog.example.com/comments/feed/", result.feedLinks[3].url)
        assertTrue(result.feedLinks[3].isCommentFeed)
    }

    @Test
    fun extract_selectsBitmapFaviconBetween48And192AndIgnoresSvgTinyAndOversizedIcons() {
        val html = """
            <html>
              <head>
                <link rel="icon" type="image/svg+xml" href="/logo.svg" />
                <link rel="icon" sizes="16x16" href="/icon-16.png" />
                <link rel="icon" sizes="32x32" href="/icon-32.png" />
                <link rel="icon" sizes="512x512" href="/icon-512.png" />
                <link rel="apple-touch-icon" sizes="180x180" href="/apple-180.png" />
                <link rel="icon" sizes="96x96" href="/icon-96.png" />
              </head>
            </html>
        """.trimIndent()

        val result = HtmlHeadExtractor.extract(
            bytes = html.toByteArray(Charsets.UTF_8),
            pageUrl = "https://example.org/news/",
        )

        assertEquals("https://example.org/icon-96.png", result.bitmapFaviconUrl)

        val onlyOutOfRangeHtml = """
            <html>
              <head>
                <link rel="icon" type="image/svg+xml" href="/logo.svg" />
                <link rel="icon" sizes="32x32" href="/icon-32.png" />
                <link rel="icon" sizes="512x512" href="/icon-512.png" />
                <link rel="icon" href="data:image/png;base64,AAAA" />
              </head>
            </html>
        """.trimIndent()

        val outOfRangeResult = HtmlHeadExtractor.extract(
            bytes = onlyOutOfRangeHtml.toByteArray(Charsets.UTF_8),
            pageUrl = "https://example.org/",
        )
        assertNull(outOfRangeResult.bitmapFaviconUrl)
    }

    @Test
    fun extract_detectsHtmlMetaCharsetForGbkPage() {
        val html = """
            <html>
              <head>
                <meta http-equiv="Content-Type" content="text/html; charset=GBK" />
                <title>中文编码站点</title>
                <link rel="alternate" type="application/rss+xml" title="科技资讯" href="/rss.xml" />
              </head>
            </html>
        """.trimIndent()

        val result = HtmlHeadExtractor.extract(
            bytes = html.toByteArray(Charset.forName("GBK")),
            pageUrl = "https://gbk.example.cn/",
        )

        assertEquals("中文编码站点", result.pageTitle)
        assertEquals("科技资讯", result.feedLinks.single().title)
    }

    @Test
    fun buildCommonFallbackUrls_generatesBoundedDeduplicatedFeedPaths() {
        val rootPaths = HtmlHeadExtractor.buildCommonFallbackUrls("https://example.com/")
        assertTrue(rootPaths.contains("https://example.com/feed"))
        assertTrue(rootPaths.contains("https://example.com/feed.xml"))
        assertTrue(rootPaths.contains("https://example.com/rss.xml"))
        assertTrue(rootPaths.contains("https://example.com/atom.xml"))
        assertTrue(rootPaths.contains("https://example.com/feed.json"))
        assertTrue(rootPaths.size <= 8)
        assertEquals(rootPaths.distinct(), rootPaths)

        val subpathUrls = HtmlHeadExtractor.buildCommonFallbackUrls("https://example.com/blog/posts")
        assertTrue(subpathUrls.first().startsWith("https://example.com/blog/"))
        assertTrue(subpathUrls.contains("https://example.com/feed"))
        assertTrue(subpathUrls.size <= 8)
    }
}
