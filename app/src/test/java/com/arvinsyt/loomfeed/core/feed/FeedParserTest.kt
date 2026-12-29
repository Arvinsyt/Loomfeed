package com.arvinsyt.loomfeed.core.feed

import com.arvinsyt.loomfeed.testing.KxmlPullParserFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset
import java.time.Instant

class FeedParserTest {

    private val parser = FeedParser(KxmlPullParserFactory())

    @Test
    fun parse_rss20_extractsChannelMetadataEntriesNamespacesAndDates() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"
                 xmlns:content="http://purl.org/rss/1.0/modules/content/"
                 xmlns:dc="http://purl.org/dc/elements/1.1/"
                 xmlns:media="http://search.yahoo.com/mrss/">
              <channel>
                <title>织语周刊</title>
                <link>https://Example.COM/blog#top</link>
                <image>
                  <url>https://example.com/assets/logo.png</url>
                </image>
                <item>
                  <guid isPermaLink="false">post-101</guid>
                  <title>Android Room 3 实践</title>
                  <link>https://Example.COM:443/posts/101?ref=rss#comments</link>
                  <dc:creator>林墨</dc:creator>
                  <pubDate>Mon, 28 Dec 2026 08:30:00 +0800</pubDate>
                  <description>简短摘要内容</description>
                  <content:encoded><![CDATA[<p>完整正文段落</p><img src="/img/101.png"/>]]></content:encoded>
                  <media:thumbnail url="https://cdn.example.com/thumb/101.jpg"/>
                </item>
                <item>
                  <guid isPermaLink="true">https://example.com/posts/102</guid>
                  <title>仅摘要文章</title>
                  <author>editor@example.com</author>
                  <pubDate>Sun, 27 Dec 2026 12:00:00 GMT</pubDate>
                  <description>&lt;p&gt;仅有摘要 HTML&lt;/p&gt;</description>
                  <enclosure url="https://cdn.example.com/enc/102.webp" type="image/webp" length="12345"/>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val result = parser.parse(
            bytes = xml.toByteArray(Charsets.UTF_8),
            sourceUrl = "https://example.com/feed.xml",
        )

        assertTrue("Expected Success, got $result", result is FeedParseResult.Success)
        val feed = (result as FeedParseResult.Success).feed
        assertEquals("织语周刊", feed.title)
        assertEquals("https://example.com/blog", feed.siteUrl)
        assertEquals("https://example.com/assets/logo.png", feed.iconUrl)
        assertEquals(2, feed.articles.size)

        val first = feed.articles[0]
        assertEquals("post-101", first.remoteId)
        assertEquals("https://example.com/posts/101?ref=rss", first.canonicalLink)
        assertEquals("Android Room 3 实践", first.title)
        assertEquals("林墨", first.author)
        assertEquals("简短摘要内容", first.rawSummary)
        assertEquals("<p>完整正文段落</p><img src=\"/img/101.png\"/>", first.rawBodyHtml)
        assertEquals("https://cdn.example.com/thumb/101.jpg", first.mediaCoverUrl)
        assertEquals(Instant.parse("2026-12-28T00:30:00Z").toEpochMilli(), first.publishedAtEpochMillis)

        val second = feed.articles[1]
        assertEquals("https://example.com/posts/102", second.remoteId)
        assertEquals("https://example.com/posts/102", second.canonicalLink)
        assertEquals("editor@example.com", second.author)
        assertEquals("<p>仅有摘要 HTML</p>", second.rawBodyHtml)
        assertEquals("https://cdn.example.com/enc/102.webp", second.mediaCoverUrl)
        assertEquals(Instant.parse("2026-12-27T12:00:00Z").toEpochMilli(), second.publishedAtEpochMillis)
    }

    @Test
    fun parse_atom10_resolvesXmlBaseAndSelectsAlternateLinkAndContent() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom" xml:base="https://journal.example.org/issue/">
              <title>纸感随笔</title>
              <link rel="self" href="atom.xml"/>
              <link rel="alternate" type="text/html" href="/home"/>
              <icon>icon.png</icon>
              <entry xml:base="2026/">
                <id>urn:uuid:atom-entry-1</id>
                <title>排版细节与行距</title>
                <link rel="replies" href="comments/1"/>
                <link rel="alternate" href="typography.html#top"/>
                <link rel="enclosure" type="image/png" href="cover.png"/>
                <author><name>苏禾</name></author>
                <published>2026-12-28T10:15:30+08:00</published>
                <updated>2026-12-28T12:00:00+08:00</updated>
                <summary>摘要说明</summary>
                <content type="html">&lt;p&gt;正文详情&lt;/p&gt;</content>
              </entry>
            </feed>
        """.trimIndent()

        val result = parser.parse(
            bytes = xml.toByteArray(Charsets.UTF_8),
            sourceUrl = "https://journal.example.org/issue/atom.xml",
        )

        assertTrue("Expected Success, got $result", result is FeedParseResult.Success)
        val feed = (result as FeedParseResult.Success).feed
        assertEquals("纸感随笔", feed.title)
        assertEquals("https://journal.example.org/home", feed.siteUrl)
        assertEquals("https://journal.example.org/issue/icon.png", feed.iconUrl)
        assertEquals(1, feed.articles.size)

        val entry = feed.articles.single()
        assertEquals("urn:uuid:atom-entry-1", entry.remoteId)
        assertEquals("https://journal.example.org/issue/2026/typography.html", entry.canonicalLink)
        assertEquals("https://journal.example.org/issue/2026/cover.png", entry.mediaCoverUrl)
        assertEquals("苏禾", entry.author)
        assertEquals("摘要说明", entry.rawSummary)
        assertEquals("<p>正文详情</p>", entry.rawBodyHtml)
        assertEquals(Instant.parse("2026-12-28T02:15:30Z").toEpochMilli(), entry.publishedAtEpochMillis)
    }

    @Test
    fun parse_handlesGbkXmlPrologAndStrayAmpersandAndIllegalControlChars() {
        val xml = "<?xml version=\"1.0\" encoding=\"GBK\"?>\n" +
            "<rss version=\"2.0\"><channel>" +
            "<title>中文与编码 & 测试</title>" +
            "<item><guid>gbk-1</guid><title>标题\u0007含控制符 & 符号</title>" +
            "<link>https://example.com/gbk?a=1&b=2</link>" +
            "<description>正文内容</description></item>" +
            "</channel></rss>"
        val gbkBytes = xml.toByteArray(Charset.forName("GBK"))

        val result = parser.parse(
            bytes = gbkBytes,
            sourceUrl = "https://example.com/gbk.xml",
        )

        assertTrue("Expected Success, got $result", result is FeedParseResult.Success)
        val feed = (result as FeedParseResult.Success).feed
        assertEquals("中文与编码 & 测试", feed.title)
        assertEquals("标题含控制符 & 符号", feed.articles.single().title)
        assertEquals("https://example.com/gbk?a=1&b=2", feed.articles.single().canonicalLink)
    }

    @Test
    fun parse_fallsBackToJsoupLenientXmlOnMalformedDocument() {
        val brokenXml = """
            <rss version="2.0">
              <channel>
                <title>宽容回退源</title>
                <item>
                  <guid>broken-1</guid>
                  <title>未闭合标签抢救</title>
                  <link>https://example.com/broken-1</link>
                  <description>内容还在<br>继续阅读</description>
                </item>
              </channel>
        """.trimIndent()

        val result = parser.parse(
            bytes = brokenXml.toByteArray(Charsets.UTF_8),
            sourceUrl = "https://example.com/broken.xml",
        )

        assertTrue("Expected Success via Jsoup fallback, got $result", result is FeedParseResult.Success)
        val feed = (result as FeedParseResult.Success).feed
        assertEquals("宽容回退源", feed.title)
        assertEquals(1, feed.articles.size)
        assertEquals("broken-1", feed.articles.single().remoteId)
        assertEquals("未闭合标签抢救", feed.articles.single().title)
    }

    @Test
    fun parse_preservesEmojisAndEscapesAtomXhtmlAndPlainTextAngleBrackets() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <title>🚀 织语发布</title>
              <entry>
                <id>emoji-1</id>
                <title>Kotlin List&lt;String&gt; 实战 🎉</title>
                <summary type="text">泛型示例 List&lt;Int&gt; &amp; Map</summary>
                <content type="xhtml">
                  <div xmlns="http://www.w3.org/1999/xhtml"><pre>if (a &lt; b &amp;&amp; b &gt; 0) 🚀</pre></div>
                </content>
              </entry>
            </feed>
        """.trimIndent()

        val result = parser.parse(xml.toByteArray(Charsets.UTF_8), "https://example.com/atom.xml")
        assertTrue("Expected Success, got $result", result is FeedParseResult.Success)
        val feed = (result as FeedParseResult.Success).feed
        assertEquals("🚀 织语发布", feed.title)
        val article = feed.articles.single()
        assertEquals("Kotlin List<String> 实战 🎉", article.title)

        val sanitized = ArticleContentSanitizer.sanitize(
            rawHtml = article.rawBodyHtml,
            rawSummary = article.rawSummary,
            baseUrl = article.baseUrl,
            mediaCoverUrl = article.mediaCoverUrl,
        )
        assertEquals("泛型示例 List<Int> & Map", sanitized.summary)
        assertTrue(sanitized.bodyPlainText.contains("if (a < b && b > 0) 🚀"))
    }

    @Test
    fun parse_returnsFailureForHtmlPageOrEmptyDocument() {
        val html = "<!DOCTYPE html><html><head><title>Not a feed</title></head><body>Hello</body></html>"
        val htmlResult = parser.parse(html.toByteArray(), "https://example.com/")
        assertTrue(htmlResult is FeedParseResult.Failure)

        val emptyResult = parser.parse(ByteArray(0), "https://example.com/")
        assertTrue(emptyResult is FeedParseResult.Failure)
    }
}
