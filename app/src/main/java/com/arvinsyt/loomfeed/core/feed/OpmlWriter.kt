package com.arvinsyt.loomfeed.core.feed

import com.arvinsyt.loomfeed.core.model.OpmlExportDocument
import com.arvinsyt.loomfeed.core.model.OpmlExportFeed
import java.io.BufferedWriter
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

object OpmlWriter {

    private val FILE_NAME_DATE_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMdd", Locale.US)

    private val RFC_1123_UTC_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.RFC_1123_DATE_TIME.withZone(ZoneOffset.UTC)

    fun suggestedFileName(
        now: Instant,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val datePart = FILE_NAME_DATE_FORMATTER.format(now.atZone(zoneId))
        return "loomfeed-subscriptions-$datePart.opml"
    }

    fun write(
        document: OpmlExportDocument,
        outputStream: OutputStream,
        createdAt: Instant,
    ) {
        val writer = BufferedWriter(OutputStreamWriter(outputStream, Charsets.UTF_8))
        writer.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        writer.write("<opml version=\"2.0\">\n")
        writer.write("  <head>\n")
        writer.write("    <title>")
        writer.write(escapeXmlText(DEFAULT_TITLE))
        writer.write("</title>\n")
        writer.write("    <dateCreated>")
        writer.write(escapeXmlText(RFC_1123_UTC_FORMATTER.format(createdAt)))
        writer.write("</dateCreated>\n")
        writer.write("  </head>\n")
        writer.write("  <body>\n")

        for (feed in document.unfiledFeeds) {
            writeFeedOutline(writer = writer, feed = feed, indent = "    ")
        }

        for (folder in document.folders) {
            if (folder.feeds.isEmpty()) continue
            val escapedFolderName = escapeXmlAttribute(folder.name)
            writer.write("    <outline text=\"")
            writer.write(escapedFolderName)
            writer.write("\" title=\"")
            writer.write(escapedFolderName)
            writer.write("\">\n")
            for (feed in folder.feeds) {
                writeFeedOutline(writer = writer, feed = feed, indent = "      ")
            }
            writer.write("    </outline>\n")
        }

        writer.write("  </body>\n")
        writer.write("</opml>\n")
        writer.flush()
    }

    private fun writeFeedOutline(
        writer: BufferedWriter,
        feed: OpmlExportFeed,
        indent: String,
    ) {
        val escapedTitle = escapeXmlAttribute(feed.displayTitle)
        val escapedXmlUrl = escapeXmlAttribute(feed.canonicalUrl)
        writer.write(indent)
        writer.write("<outline type=\"rss\" text=\"")
        writer.write(escapedTitle)
        writer.write("\" title=\"")
        writer.write(escapedTitle)
        writer.write("\" xmlUrl=\"")
        writer.write(escapedXmlUrl)
        writer.write("\"")
        val siteUrl = feed.siteUrl?.trim()?.takeIf { it.isNotEmpty() }
        if (siteUrl != null) {
            writer.write(" htmlUrl=\"")
            writer.write(escapeXmlAttribute(siteUrl))
            writer.write("\"")
        }
        writer.write(" />\n")
    }

    private fun escapeXmlText(input: String): String = escapeXml(input, isAttribute = false)

    private fun escapeXmlAttribute(input: String): String = escapeXml(input, isAttribute = true)

    private fun escapeXml(input: String, isAttribute: Boolean): String = buildString(input.length) {
        var index = 0
        while (index < input.length) {
            val codePoint = input.codePointAt(index)
            val charCount = Character.charCount(codePoint)
            when {
                codePoint == '&'.code -> append("&amp;")
                codePoint == '<'.code -> append("&lt;")
                codePoint == '>'.code -> append("&gt;")
                isAttribute && codePoint == '"'.code -> append("&quot;")
                isAttribute && codePoint == '\''.code -> append("&apos;")
                isAttribute && codePoint == '\t'.code -> append("&#9;")
                isAttribute && codePoint == '\n'.code -> append("&#10;")
                isAttribute && codePoint == '\r'.code -> append("&#13;")
                FeedParsingSupport.isValidXmlCodePoint(codePoint) -> appendCodePoint(codePoint)
            }
            index += charCount
        }
    }

    private const val DEFAULT_TITLE = "Loomfeed Subscriptions"
}
