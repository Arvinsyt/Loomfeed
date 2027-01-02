package com.arvinsyt.loomfeed.core.feed

import com.arvinsyt.loomfeed.core.model.OpmlExportDocument
import com.arvinsyt.loomfeed.core.model.OpmlExportFeed
import com.arvinsyt.loomfeed.core.model.OpmlExportFolder
import com.arvinsyt.loomfeed.core.model.OpmlFeedOutline
import com.arvinsyt.loomfeed.core.model.OpmlImportErrorCode
import com.arvinsyt.loomfeed.core.model.OpmlParseResult
import com.arvinsyt.loomfeed.testing.KxmlPullParserFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.Charset
import java.time.Instant
import java.time.ZoneOffset

class OpmlParserAndWriterTest {

    private val parser = OpmlParser(KxmlPullParserFactory())

    @Test
    fun parse_flattensNestedFoldersSkipsEmptyFoldersAndDeduplicatesAndCountsInvalid() {
        val opml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <opml version="2.0">
              <head><title>Export</title></head>
              <body>
                <outline text="顶层未分组" xmlUrl="https://unfiled.example.com/feed.xml" htmlUrl="https://unfiled.example.com/" />
                <outline text="空分组" />
                <outline text="嵌套空分组">
                  <outline text="子空分组"></outline>
                </outline>
                <outline text="技术">
                  <outline title="Android 专题" text="Android 备用">
                    <outline text="Kotlin 博客" title="Kotlin Official Blog" xmlUrl="HTTPS://Blog.JetBrains.com:443/kotlin/feed/#top" htmlUrl="https://blog.jetbrains.com/kotlin/" />
                    <outline text="重复 Kotlin" xmlUrl="https://blog.jetbrains.com/kotlin/feed/" />
                    <outline text="非法协议源" xmlUrl="ftp://invalid.example.com/feed.xml" />
                    <outline text="缺少地址的 RSS 项" type="rss" />
                    <outline text="仅含文本标题" xmlUrl="https://textonly.example.com/rss" />
                    <outline xmlUrl="https://notitle.example.com/atom.xml" />
                  </outline>
                </outline>
                <outline text="设计 & 排版">
                  <outline text="纸感周刊 🚀" xmlUrl="https://design.example.com/rss?a=1&b=2" htmlUrl="not-a-valid-url" />
                </outline>
              </body>
            </opml>
        """.trimIndent()

        val progressUpdates = mutableListOf<Int>()
        val result = parser.parse(
            inputStream = ByteArrayInputStream(opml.toByteArray(Charsets.UTF_8)),
            onOutlineProcessed = { progressUpdates += it },
        )

        val success = result as OpmlParseResult.Success
        assertEquals(1, success.skippedDuplicateCount)
        assertEquals(2, success.invalidCount)
        assertTrue(progressUpdates.isNotEmpty())
        assertEquals(
            listOf(
                OpmlFeedOutline(
                    canonicalUrl = "https://unfiled.example.com/feed.xml",
                    title = "顶层未分组",
                    siteUrl = "https://unfiled.example.com/",
                    folderName = null,
                ),
                OpmlFeedOutline(
                    canonicalUrl = "https://blog.jetbrains.com/kotlin/feed/",
                    title = "Kotlin Official Blog",
                    siteUrl = "https://blog.jetbrains.com/kotlin/",
                    folderName = "技术 / Android 专题",
                ),
                OpmlFeedOutline(
                    canonicalUrl = "https://textonly.example.com/rss",
                    title = "仅含文本标题",
                    siteUrl = null,
                    folderName = "技术 / Android 专题",
                ),
                OpmlFeedOutline(
                    canonicalUrl = "https://notitle.example.com/atom.xml",
                    title = "notitle.example.com",
                    siteUrl = null,
                    folderName = "技术 / Android 专题",
                ),
                OpmlFeedOutline(
                    canonicalUrl = "https://design.example.com/rss?a=1&b=2",
                    title = "纸感周刊 🚀",
                    siteUrl = null,
                    folderName = "设计 & 排版",
                ),
            ),
            success.outlines,
        )
    }

    @Test
    fun parse_sniffsBomAndXmlDeclaredEncodingsIncludingGbkAndUtf16() {
        val gbkXml = """
            <?xml version="1.0" encoding="GBK"?>
            <opml version="2.0">
              <body>
                <outline text="中文分组">
                  <outline text="极客公园" xmlUrl="https://gbk.example.com/feed.xml" />
                </outline>
              </body>
            </opml>
        """.trimIndent()
        val gbkBytes = gbkXml.toByteArray(Charset.forName("GBK"))
        val gbkResult = parser.parse(ByteArrayInputStream(gbkBytes)) as OpmlParseResult.Success
        assertEquals(1, gbkResult.outlines.size)
        assertEquals("中文分组", gbkResult.outlines.single().folderName)
        assertEquals("极客公园", gbkResult.outlines.single().title)

        val utf16Xml = """
            <?xml version="1.0" encoding="UTF-16"?>
            <opml version="2.0">
              <body>
                <outline text="UTF16 订阅" xmlUrl="https://utf16.example.com/feed.xml" />
              </body>
            </opml>
        """.trimIndent()
        val utf16LeBom = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + utf16Xml.toByteArray(Charsets.UTF_16LE)
        val utf16Result = parser.parse(ByteArrayInputStream(utf16LeBom)) as OpmlParseResult.Success
        assertEquals("UTF16 订阅", utf16Result.outlines.single().title)

        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
            """<opml version="2.0"><body><outline text="带 BOM 源" xmlUrl="https://bom.example.com/rss" /></body></opml>"""
                .toByteArray(Charsets.UTF_8)
        val utf8BomResult = parser.parse(ByteArrayInputStream(utf8Bom)) as OpmlParseResult.Success
        assertEquals("带 BOM 源", utf8BomResult.outlines.single().title)
    }

    @Test
    fun parse_rejectsStreamsExceedingFiveMegabytesWithoutReadingUnboundedMemory() {
        val header = """<?xml version="1.0" encoding="UTF-8"?><opml version="2.0"><body>"""
        val entry = """<outline text="Feed" xmlUrl="https://limit.example.com/feed" />"""
        val overLimitStream = object : InputStream() {
            private var emitted = 0L
            private val headerBytes = header.toByteArray(Charsets.UTF_8)
            private val entryBytes = entry.toByteArray(Charsets.UTF_8)

            override fun read(): Int {
                val single = ByteArray(1)
                val count = read(single, 0, 1)
                return if (count == -1) -1 else single[0].toInt() and 0xFF
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (emitted > OpmlParser.MAX_OPML_BYTES + 1024L) return -1
                var written = 0
                while (written < len && emitted <= OpmlParser.MAX_OPML_BYTES + 1024L) {
                    val byteVal = if (emitted < headerBytes.size) {
                        headerBytes[emitted.toInt()]
                    } else {
                        entryBytes[((emitted - headerBytes.size) % entryBytes.size).toInt()]
                    }
                    b[off + written] = byteVal
                    emitted += 1
                    written += 1
                }
                return if (written == 0) -1 else written
            }
        }

        val result = parser.parse(overLimitStream)
        val failure = result as OpmlParseResult.Failure
        assertEquals(OpmlImportErrorCode.FILE_TOO_LARGE, failure.code)
    }

    @Test
    fun parse_rejectsNonOpmlOrEmptyDocumentsWithInvalidFormat() {
        val rssXml = """<rss version="2.0"><channel><title>Not OPML</title></channel></rss>"""
        val rssFailure = parser.parse(ByteArrayInputStream(rssXml.toByteArray())) as OpmlParseResult.Failure
        assertEquals(OpmlImportErrorCode.INVALID_FORMAT, rssFailure.code)

        val emptyFailure = parser.parse(ByteArrayInputStream(ByteArray(0))) as OpmlParseResult.Failure
        assertEquals(OpmlImportErrorCode.INVALID_FORMAT, emptyFailure.code)
    }

    @Test
    fun parse_preservesValidEntitiesAfterStrayAmpersandAndSupplementaryUnicodeAtLookaheadBoundary() {
        // 15 ASCII chars after stray '&' followed by a surrogate-pair emoji right on char 16 boundary,
        // plus valid XML entities immediately following stray ampersands, plus blank xmlUrl="" on folder vs leaf.
        val opml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <opml version="2.0">
              <body>
                <outline text="带空属性分组" xmlUrl="">
                  <outline text="AT&T&apos;s &123456789012345🚀 A&&amp;B" xmlUrl="https://entity.example.com/rss?a=1&b=2&amp;c=3" />
                </outline>
                <outline text="空地址叶节点" xmlUrl="" />
              </body>
            </opml>
        """.trimIndent()

        val success = parser.parse(ByteArrayInputStream(opml.toByteArray(Charsets.UTF_8))) as OpmlParseResult.Success
        assertEquals(1, success.invalidCount)
        assertEquals(1, success.outlines.size)
        val entry = success.outlines.single()
        assertEquals("带空属性分组", entry.folderName)
        assertEquals("AT&T's &123456789012345🚀 A&&B", entry.title)
        assertEquals("https://entity.example.com/rss?a=1&b=2&c=3", entry.canonicalUrl)
    }

    @Test
    fun write_emitsStrictUtf8IndentedOpml20AndRoundTripsCleanly() {
        val document = OpmlExportDocument(
            unfiledFeeds = listOf(
                OpmlExportFeed(
                    displayTitle = "未分组 & 独立博客 🚀",
                    canonicalUrl = "https://unfiled.example.com/feed.xml?a=1&b=2",
                    siteUrl = "https://unfiled.example.com/",
                ),
            ),
            folders = listOf(
                OpmlExportFolder(
                    name = "技术 / Android",
                    feeds = listOf(
                        OpmlExportFeed(
                            displayTitle = "Kotlin \"官方\" 博客",
                            canonicalUrl = "https://blog.jetbrains.com/kotlin/feed/",
                            siteUrl = "https://blog.jetbrains.com/kotlin/",
                        ),
                        OpmlExportFeed(
                            displayTitle = "无站点源\t第二段\n换行",
                            canonicalUrl = "https://nosite.example.com/rss",
                            siteUrl = null,
                        ),
                    ),
                ),
                OpmlExportFolder(
                    name = "空分组应跳过",
                    feeds = emptyList(),
                ),
            ),
        )

        val output = ByteArrayOutputStream()
        OpmlWriter.write(
            document = document,
            outputStream = output,
            createdAt = Instant.parse("2027-01-02T08:30:00Z"),
        )

        val xmlText = output.toString(Charsets.UTF_8.name())
        assertTrue(xmlText.startsWith("""<?xml version="1.0" encoding="UTF-8"?>"""))
        assertTrue(xmlText.contains("""<opml version="2.0">"""))
        assertTrue(xmlText.contains("  <head>"))
        assertTrue(xmlText.contains("  <body>"))
        assertTrue(xmlText.contains("    <outline type=\"rss\""))
        assertTrue(xmlText.contains("      <outline type=\"rss\""))
        assertFalse("Empty folders should not be written", xmlText.contains("空分组应跳过"))
        assertTrue(xmlText.contains("&amp;"))
        assertTrue(xmlText.contains("&quot;"))
        assertTrue(xmlText.contains("&#9;"))
        assertTrue(xmlText.contains("&#10;"))

        // Round-trip parse must faithfully recover Unfiled + Folders + Display Title + Canonical Feed URL + htmlUrl
        val reparsed = parser.parse(ByteArrayInputStream(output.toByteArray())) as OpmlParseResult.Success
        assertEquals(0, reparsed.skippedDuplicateCount)
        assertEquals(0, reparsed.invalidCount)
        assertEquals(3, reparsed.outlines.size)

        assertNull(reparsed.outlines[0].folderName)
        assertEquals("未分组 & 独立博客 🚀", reparsed.outlines[0].title)
        assertEquals("https://unfiled.example.com/feed.xml?a=1&b=2", reparsed.outlines[0].canonicalUrl)
        assertEquals("https://unfiled.example.com/", reparsed.outlines[0].siteUrl)

        assertEquals("技术 / Android", reparsed.outlines[1].folderName)
        assertEquals("Kotlin \"官方\" 博客", reparsed.outlines[1].title)
        assertEquals("https://blog.jetbrains.com/kotlin/feed/", reparsed.outlines[1].canonicalUrl)
        assertEquals("https://blog.jetbrains.com/kotlin/", reparsed.outlines[1].siteUrl)

        assertEquals("技术 / Android", reparsed.outlines[2].folderName)
        assertEquals("无站点源\t第二段\n换行", reparsed.outlines[2].title)
        assertNull(reparsed.outlines[2].siteUrl)
    }

    @Test
    fun suggestedFileName_formatsYyyyMmDdDeterministically() {
        val fileName = OpmlWriter.suggestedFileName(
            now = Instant.parse("2027-01-02T02:30:00Z"),
            zoneId = ZoneOffset.UTC,
        )
        assertEquals("loomfeed-subscriptions-20270102.opml", fileName)
    }
}
