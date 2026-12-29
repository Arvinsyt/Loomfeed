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

    @Test
    fun parse_jsonFeed11_extractsMetadataAuthorsContentAttachmentsAndPreservesAmpersands() {
        val json = """
            {
              "version": "https://jsonfeed.org/version/1.1",
              "title": "织语 & JSON 日报",
              "home_page_url": "https://json.example.com/blog/",
              "favicon": "/assets/favicon-64.png",
              "icon": "https://json.example.com/assets/icon-512.png",
              "authors": [{ "name": "编辑部" }],
              "items": [
                {
                  "id": "jf-101",
                  "url": "posts/101?a=1&b=2#top",
                  "title": "JSON Feed 1.1 解析 & 实战",
                  "content_html": "<p>正文包含 &amp; 与 <img src=\"img/101.png\"/></p>",
                  "summary": "简短 JSON 摘要 & 说明",
                  "image": "covers/101.jpg",
                  "date_published": "2026-12-28T09:00:00+08:00",
                  "authors": [{ "name": "陆远" }, { "name": "林墨" }]
                },
                {
                  "id": "jf-102",
                  "external_url": "https://external.example.org/note/2",
                  "title": "纯文本与附件封面",
                  "content_text": "第一段 <tag> & 符号\n第二段",
                  "date_modified": "2026-12-27T18:30:00Z",
                  "attachments": [
                    { "url": "https://cdn.example.com/audio.mp3", "mime_type": "audio/mpeg" },
                    { "url": "/media/banner-102.webp", "mime_type": "image/webp" }
                  ]
                }
              ]
            }
        """.trimIndent()
        val withBom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + json.toByteArray(Charsets.UTF_8)

        val result = parser.parse(
            bytes = withBom,
            sourceUrl = "https://json.example.com/feed.json",
            contentTypeCharset = "UTF-8",
        )

        assertTrue("Expected JSON Feed Success, got $result", result is FeedParseResult.Success)
        val feed = (result as FeedParseResult.Success).feed
        assertEquals("织语 & JSON 日报", feed.title)
        assertEquals("https://json.example.com/blog/", feed.siteUrl)
        assertEquals("https://json.example.com/assets/favicon-64.png", feed.iconUrl)
        assertEquals(2, feed.articles.size)

        val first = feed.articles[0]
        assertEquals("jf-101", first.remoteId)
        assertEquals("https://json.example.com/blog/posts/101?a=1&b=2", first.canonicalLink)
        assertEquals("JSON Feed 1.1 解析 & 实战", first.title)
        assertEquals("陆远, 林墨", first.author)
        assertEquals("简短 JSON 摘要 & 说明", first.rawSummary)
        assertEquals("<p>正文包含 &amp; 与 <img src=\"img/101.png\"/></p>", first.rawBodyHtml)
        assertEquals("https://json.example.com/blog/covers/101.jpg", first.mediaCoverUrl)
        assertEquals(Instant.parse("2026-12-28T01:00:00Z").toEpochMilli(), first.publishedAtEpochMillis)

        val second = feed.articles[1]
        assertEquals("jf-102", second.remoteId)
        assertEquals("https://external.example.org/note/2", second.canonicalLink)
        assertEquals("编辑部", second.author)
        assertEquals("https://json.example.com/media/banner-102.webp", second.mediaCoverUrl)
        assertEquals(Instant.parse("2026-12-27T18:30:00Z").toEpochMilli(), second.publishedAtEpochMillis)
        val sanitizedSecond = ArticleContentSanitizer.sanitize(
            rawHtml = second.rawBodyHtml,
            rawSummary = second.rawSummary,
            baseUrl = second.baseUrl,
            mediaCoverUrl = second.mediaCoverUrl,
        )
        assertTrue(sanitizedSecond.bodyPlainText.contains("第一段 <tag> & 符号"))
    }

    @Test
    fun parse_jsonFeed10_supportsLegacyAuthorAndRejectsArbitraryJson() {
        val json10 = """
            {
              "version": "https://jsonfeed.org/version/1",
              "title": "JSON 1.0 订阅源",
              "author": { "name": "旧版作者" },
              "items": [
                {
                  "id": "v1-1",
                  "url": "https://v1.example.com/1",
                  "title": "旧版条目",
                  "banner_image": "https://v1.example.com/banner.png",
                  "content_text": "仅纯文本内容"
                }
              ]
            }
        """.trimIndent()

        val result = parser.parse(json10.toByteArray(Charsets.UTF_8), "https://v1.example.com/feed.json")
        assertTrue("Expected JSON Feed 1.0 Success, got $result", result is FeedParseResult.Success)
        val feed = (result as FeedParseResult.Success).feed
        assertEquals("旧版作者", feed.articles.single().author)
        assertEquals("https://v1.example.com/banner.png", feed.articles.single().mediaCoverUrl)

        val arbitraryJson = """{"status": "ok", "items": [1, 2, 3]}"""
        val failure = parser.parse(arbitraryJson.toByteArray(Charsets.UTF_8), "https://api.example.com/data.json")
        assertTrue("Arbitrary JSON must fail parsing, got $failure", failure is FeedParseResult.Failure)
    }

    @Test
    fun parse_rdf10AndRss091_extractRdfAboutSiblingItemsAndLegacyDoctype() {
        val rdfXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rdf:RDF
              xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"
              xmlns="http://purl.org/rss/1.0/"
              xmlns:dc="http://purl.org/dc/elements/1.1/"
              xmlns:content="http://purl.org/rss/1.0/modules/content/">
              <channel rdf:about="https://rdf.example.org/">
                <title>RDF 1.0 站点</title>
                <link>https://rdf.example.org/</link>
                <items>
                  <rdf:Seq>
                    <rdf:li rdf:resource="https://rdf.example.org/item/1"/>
                  </rdf:Seq>
                </items>
              </channel>
              <image rdf:about="https://rdf.example.org/logo.png">
                <url>https://rdf.example.org/logo.png</url>
              </image>
              <item rdf:about="https://rdf.example.org/item/1">
                <title>RDF 条目标题</title>
                <dc:creator>周原</dc:creator>
                <dc:date>2026-12-26T10:00:00Z</dc:date>
                <description>RDF 摘要</description>
                <content:encoded><![CDATA[<p>RDF 完整正文</p>]]></content:encoded>
              </item>
            </rdf:RDF>
        """.trimIndent()

        val rdfResult = parser.parse(rdfXml.toByteArray(Charsets.UTF_8), "https://rdf.example.org/rss.rdf")
        assertTrue("Expected RDF 1.0 Success, got $rdfResult", rdfResult is FeedParseResult.Success)
        val rdfFeed = (rdfResult as FeedParseResult.Success).feed
        assertEquals("RDF 1.0 站点", rdfFeed.title)
        assertEquals("https://rdf.example.org/logo.png", rdfFeed.iconUrl)
        val rdfArticle = rdfFeed.articles.single()
        assertEquals("https://rdf.example.org/item/1", rdfArticle.remoteId)
        assertEquals("https://rdf.example.org/item/1", rdfArticle.canonicalLink)
        assertEquals("周原", rdfArticle.author)
        assertEquals("<p>RDF 完整正文</p>", rdfArticle.rawBodyHtml)

        val rss090 = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rdf:RDF
              xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"
              xmlns="http://my.netscape.com/rdf/simple/0.9/">
              <channel>
                <title>RSS 0.90 复古站点</title>
                <link>https://retro.example.org/</link>
              </channel>
              <item>
                <title>0.90 命名空间文章</title>
                <link>https://retro.example.org/story-090</link>
                <description>复古正文摘要</description>
              </item>
            </rdf:RDF>
        """.trimIndent()

        val rss090Result = parser.parse(rss090.toByteArray(Charsets.UTF_8), "https://retro.example.org/rss090.rdf")
        assertTrue("Expected RSS 0.90 Success, got $rss090Result", rss090Result is FeedParseResult.Success)
        val retroFeed = (rss090Result as FeedParseResult.Success).feed
        assertEquals("RSS 0.90 复古站点", retroFeed.title)
        val retroArticle = retroFeed.articles.single()
        assertEquals("0.90 命名空间文章", retroArticle.title)
        assertEquals("https://retro.example.org/story-090", retroArticle.canonicalLink)
        assertEquals("复古正文摘要", retroArticle.rawBodyHtml)

        val rss091 = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE rss PUBLIC "-//Netscape Communications//DTD RSS 0.91//EN" "http://my.netscape.com/publish/formats/rss-0.91.dtd">
            <rss version="0.91">
              <channel>
                <title>经典 RSS 0.91</title>
                <link>https://classic.example.org/</link>
                <description>老式站点</description>
                <item>
                  <title>第一篇旧闻</title>
                  <link>https://classic.example.org/story-1</link>
                  <description>简明描述内容</description>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val rss091Result = parser.parse(rss091.toByteArray(Charsets.UTF_8), "https://classic.example.org/rss091.xml")
        assertTrue("Expected RSS 0.91 Success, got $rss091Result", rss091Result is FeedParseResult.Success)
        val classicFeed = (rss091Result as FeedParseResult.Success).feed
        assertEquals("经典 RSS 0.91", classicFeed.title)
        assertEquals("https://classic.example.org/story-1", classicFeed.articles.single().canonicalLink)
    }

    @Test
    fun parse_encodingDetectionPrioritizesBomThenHttpCharsetThenXmlProlog() {
        val utf16Xml = """
            <?xml version="1.0" encoding="ISO-8859-1"?>
            <rss version="2.0"><channel><title>BOM 优先中文</title>
              <item><guid>bom-1</guid><title>UTF16 标题</title></item>
            </channel></rss>
        """.trimIndent()
        val utf16LeWithBom = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + utf16Xml.toByteArray(Charsets.UTF_16LE)
        val bomResult = parser.parse(
            bytes = utf16LeWithBom,
            sourceUrl = "https://example.com/bom.xml",
            contentTypeCharset = "ISO-8859-1",
        )
        assertTrue("Expected BOM Success, got $bomResult", bomResult is FeedParseResult.Success)
        assertEquals("BOM 优先中文", (bomResult as FeedParseResult.Success).feed.title)

        val gbkXmlWithMisleadingProlog = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"><channel><title>HTTP 头覆盖声明</title>
              <item><guid>http-gbk</guid><title>GBK 正文标题</title></item>
            </channel></rss>
        """.trimIndent()
        val gbkBytes = gbkXmlWithMisleadingProlog.toByteArray(Charset.forName("GBK"))
        val httpCharsetResult = parser.parse(
            bytes = gbkBytes,
            sourceUrl = "https://example.com/http-gbk.xml",
            contentTypeCharset = "GBK",
        )
        assertTrue("Expected HTTP charset Success, got $httpCharsetResult", httpCharsetResult is FeedParseResult.Success)
        assertEquals("HTTP 头覆盖声明", (httpCharsetResult as FeedParseResult.Success).feed.title)
    }

    @Test
    fun parse_resolvesInheritedAndContentXmlBaseSkipsInvalidMediaAndHandlesLeadingGarbage() {
        val atomWithBasesAndMedia = """
            <?xml version="1.0" encoding="utf-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom" xmlns:media="http://search.yahoo.com/mrss/" xml:base="https://cdn.example.org/root/">
              <title>多层 Base 源</title>
              <icon>vector.svg</icon>
              <logo>logo-128.png</logo>
              <entry xml:base="2026/12/">
                <id>base-1</id>
                <title>内容级 xml:base</title>
                <link rel="alternate" href="article.html"/>
                <media:group>
                  <media:thumbnail url="tiny.png" width="48" height="48"/>
                  <media:content url="clip.mp4"/>
                  <media:thumbnail url="vector-thumb.svg" width="400" height="300"/>
                  <media:thumbnail url="hero.jpg" width="640" height="360"/>
                </media:group>
                <content type="html" xml:base="assets/">&lt;p&gt;&lt;img src="diagram.png" width="400" height="300"/&gt;&lt;/p&gt;</content>
              </entry>
              <entry xml:base="https://media.example.org/posts/">
                <id>base-2</id>
                <title>继承 xml:base 优先于外部链接</title>
                <link rel="alternate" href="https://external.example.net/read/2"/>
                <content type="html">&lt;p&gt;&lt;img src="chart.png" width="500" height="300"/&gt;&lt;/p&gt;</content>
              </entry>
            </feed>
        """.trimIndent()

        val result = parser.parse(atomWithBasesAndMedia.toByteArray(Charsets.UTF_8), "https://origin.example.org/atom.xml")
        assertTrue("Expected Success, got $result", result is FeedParseResult.Success)
        val parsedFeed = (result as FeedParseResult.Success).feed
        assertEquals("https://cdn.example.org/root/logo-128.png", parsedFeed.iconUrl)

        val firstArticle = parsedFeed.articles[0]
        assertEquals("https://cdn.example.org/root/2026/12/article.html", firstArticle.canonicalLink)
        assertEquals("https://cdn.example.org/root/2026/12/hero.jpg", firstArticle.mediaCoverUrl)
        assertEquals("https://cdn.example.org/root/2026/12/assets/", firstArticle.baseUrl)

        val sanitized = ArticleContentSanitizer.sanitize(
            rawHtml = firstArticle.rawBodyHtml,
            rawSummary = firstArticle.rawSummary,
            baseUrl = firstArticle.baseUrl,
            mediaCoverUrl = null,
        )
        assertEquals("https://cdn.example.org/root/2026/12/assets/diagram.png", sanitized.coverImageUrl)

        val secondArticle = parsedFeed.articles[1]
        assertEquals("https://external.example.net/read/2", secondArticle.canonicalLink)
        assertEquals("https://media.example.org/posts/", secondArticle.baseUrl)
        val sanitizedSecond = ArticleContentSanitizer.sanitize(
            rawHtml = secondArticle.rawBodyHtml,
            rawSummary = secondArticle.rawSummary,
            baseUrl = secondArticle.baseUrl,
            mediaCoverUrl = null,
        )
        assertEquals("https://media.example.org/posts/chart.png", sanitizedSecond.coverImageUrl)

        val dirtyLeadingGarbage = """
            Warning: PHP Deprecated notice in /var/www/feed.php on line 12
            <rss version="2.0" xml:base="https://dirty.example.org/base/">
              <channel>
                <title>脏头部抢救源</title>
                <item>
                  <guid>dirty-1</guid>
                  <title>带脏前缀与未闭合标签</title>
                  <link>post/1</link>
                  <description>第一行<br>第二行</description>
                </item>
              </channel>
        """.trimIndent()

        val fallbackResult = parser.parse(dirtyLeadingGarbage.toByteArray(Charsets.UTF_8), "https://dirty.example.org/rss.xml")
        assertTrue("Expected Jsoup fallback Success, got $fallbackResult", fallbackResult is FeedParseResult.Success)
        val fallbackFeed = (fallbackResult as FeedParseResult.Success).feed
        assertEquals("脏头部抢救源", fallbackFeed.title)
        assertEquals("https://dirty.example.org/base/post/1", fallbackFeed.articles.single().canonicalLink)
    }
}
