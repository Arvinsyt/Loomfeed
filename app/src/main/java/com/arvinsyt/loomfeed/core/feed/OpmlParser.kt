package com.arvinsyt.loomfeed.core.feed

import com.arvinsyt.loomfeed.core.model.OpmlErrorCode
import com.arvinsyt.loomfeed.core.model.OpmlFeedOutline
import com.arvinsyt.loomfeed.core.model.OpmlParseResult
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.Reader
import java.nio.charset.Charset
import java.util.Locale

class OpmlParser(
    private val xmlPullParserFactory: XmlPullParserFactory,
    private val maxBytes: Long = MAX_OPML_BYTES,
) {

    fun parse(
        inputStream: InputStream,
        onOutlineProcessed: (Int) -> Unit = {},
    ): OpmlParseResult {
        val bounded = BoundedOpmlInputStream(inputStream, maxBytes)
        val buffered = BufferedInputStream(bounded, BUFFER_SIZE)

        return try {
            val sniffed = sniffEncoding(buffered)
            if (sniffed.isEmpty) {
                return OpmlParseResult.Failure(OpmlErrorCode.INVALID_FORMAT, "Empty OPML input")
            }

            val reader = SanitizingXmlReader(
                InputStreamReader(buffered, sniffed.charset),
            )
            val parsed = parseStream(reader, onOutlineProcessed)
            if (parsed is OpmlParseResult.Success) {
                drainRemainingWithinLimit(buffered)
            }
            parsed
        } catch (_: OpmlTooLargeException) {
            OpmlParseResult.Failure(OpmlErrorCode.FILE_TOO_LARGE)
        } catch (e: XmlPullParserException) {
            OpmlParseResult.Failure(OpmlErrorCode.INVALID_FORMAT, e.message)
        } catch (e: IOException) {
            OpmlParseResult.Failure(OpmlErrorCode.READ_FAILED, e.message)
        }
    }

    private fun parseStream(
        reader: Reader,
        onOutlineProcessed: (Int) -> Unit,
    ): OpmlParseResult {
        val parser = xmlPullParserFactory.create()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(reader)

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT && eventType != XmlPullParser.START_TAG) {
            eventType = parser.next()
        }
        if (eventType != XmlPullParser.START_TAG) {
            return OpmlParseResult.Failure(OpmlErrorCode.INVALID_FORMAT, "No root XML element")
        }
        if (!parser.name.equals("opml", ignoreCase = true)) {
            return OpmlParseResult.Failure(
                OpmlErrorCode.INVALID_FORMAT,
                "Unexpected root element: <${parser.name}>",
            )
        }

        val outlines = mutableListOf<OpmlFeedOutline>()
        val seenCanonicalUrls = HashSet<String>()
        val activeFolderSegments = ArrayDeque<String>()
        val outlineStack = ArrayDeque<OutlineFrame>()
        var inBody = false
        var sawBody = false
        var skippedDuplicateCount = 0
        var invalidCount = 0
        var processedOutlines = 0

        eventType = parser.next()
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    val tagName = parser.name.lowercase(Locale.ROOT)
                    if (!inBody) {
                        if (tagName == "body") {
                            inBody = true
                            sawBody = true
                        }
                    } else if (tagName == "outline") {
                        outlineStack.lastOrNull()?.hadChildOutline = true

                        val attrs = readOutlineAttributes(parser)
                        val outlineTitle = attrs.title?.trim()?.takeIf { it.isNotEmpty() }
                            ?: attrs.text?.trim()?.takeIf { it.isNotEmpty() }

                        if (attrs.hasXmlUrl) {
                            processedOutlines += 1
                            onOutlineProcessed(processedOutlines)
                            val normalizedUrl = attrs.xmlUrl?.let(UrlNormalizer::normalize)
                            if (normalizedUrl == null) {
                                invalidCount += 1
                            } else if (!seenCanonicalUrls.add(normalizedUrl)) {
                                skippedDuplicateCount += 1
                            } else {
                                val folderName = activeFolderSegments
                                    .takeIf { it.isNotEmpty() }
                                    ?.joinToString(FOLDER_PATH_SEPARATOR)
                                val siteUrl = attrs.htmlUrl?.let(UrlNormalizer::normalize)
                                val effectiveTitle = outlineTitle
                                    ?: FeedParsingSupport.fallbackHostTitle(normalizedUrl)
                                outlines += OpmlFeedOutline(
                                    canonicalUrl = normalizedUrl,
                                    title = effectiveTitle,
                                    siteUrl = siteUrl,
                                    folderName = folderName,
                                )
                            }
                            outlineStack.addLast(
                                OutlineFrame(
                                    pushedFolderSegment = false,
                                    isPotentialFeedWithoutUrl = false,
                                ),
                            )
                        } else {
                            val isPotentialFeed = attrs.type?.trim()?.lowercase(Locale.ROOT) in FEED_TYPES
                            val pushedFolder = if (outlineTitle != null) {
                                activeFolderSegments.addLast(outlineTitle)
                                true
                            } else {
                                false
                            }
                            outlineStack.addLast(
                                OutlineFrame(
                                    pushedFolderSegment = pushedFolder,
                                    isPotentialFeedWithoutUrl = isPotentialFeed,
                                ),
                            )
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    val tagName = parser.name.lowercase(Locale.ROOT)
                    if (inBody) {
                        when (tagName) {
                            "outline" -> {
                                val frame = outlineStack.removeLastOrNull()
                                if (frame != null) {
                                    if (frame.pushedFolderSegment && activeFolderSegments.isNotEmpty()) {
                                        activeFolderSegments.removeLast()
                                    }
                                    if (frame.isPotentialFeedWithoutUrl && !frame.hadChildOutline) {
                                        processedOutlines += 1
                                        onOutlineProcessed(processedOutlines)
                                        invalidCount += 1
                                    }
                                }
                            }

                            "body" -> {
                                inBody = false
                            }
                        }
                    }
                }
            }
            eventType = parser.next()
        }

        if (!sawBody) {
            return OpmlParseResult.Failure(OpmlErrorCode.INVALID_FORMAT, "Missing <body> element")
        }

        return OpmlParseResult.Success(
            outlines = outlines,
            skippedDuplicateCount = skippedDuplicateCount,
            invalidCount = invalidCount,
        )
    }

    private fun readOutlineAttributes(parser: XmlPullParser): OutlineAttributes {
        var hasXmlUrl = false
        var xmlUrl: String? = null
        var htmlUrl: String? = null
        var title: String? = null
        var text: String? = null
        var type: String? = null

        for (i in 0 until parser.attributeCount) {
            val name = parser.getAttributeName(i)
            val value = parser.getAttributeValue(i)
            when {
                name.equals("xmlUrl", ignoreCase = true) -> {
                    hasXmlUrl = true
                    xmlUrl = value
                }
                name.equals("htmlUrl", ignoreCase = true) -> htmlUrl = value
                name.equals("title", ignoreCase = true) -> title = value
                name.equals("text", ignoreCase = true) -> text = value
                name.equals("type", ignoreCase = true) -> type = value
            }
        }
        return OutlineAttributes(
            hasXmlUrl = hasXmlUrl,
            xmlUrl = xmlUrl,
            htmlUrl = htmlUrl,
            title = title,
            text = text,
            type = type,
        )
    }

    private fun sniffEncoding(buffered: BufferedInputStream): SniffedEncoding {
        buffered.mark(HEADER_PROBE_BYTES)
        val header = ByteArray(HEADER_PROBE_BYTES)
        var readTotal = 0
        while (readTotal < HEADER_PROBE_BYTES) {
            val n = buffered.read(header, readTotal, HEADER_PROBE_BYTES - readTotal)
            if (n == -1) break
            readTotal += n
        }
        buffered.reset()

        if (readTotal == 0) {
            return SniffedEncoding(charset = Charsets.UTF_8, isEmpty = true)
        }

        val bom = detectBom(header, readTotal)
        if (bom != null) {
            skipExact(buffered, bom.bomLength)
            return SniffedEncoding(charset = bom.charset, isEmpty = false)
        }

        val utf16NoBom = detectUtf16WithoutBom(header, readTotal)
        if (utf16NoBom != null) {
            return SniffedEncoding(charset = utf16NoBom, isEmpty = false)
        }

        val prolog = String(header, 0, readTotal, Charsets.ISO_8859_1)
        val declaredName = XML_ENCODING_REGEX.find(prolog)?.groupValues?.getOrNull(1)
        val charset = FeedParsingSupport.resolveCharset(declaredName) ?: Charsets.UTF_8
        return SniffedEncoding(charset = charset, isEmpty = false)
    }

    private fun detectBom(bytes: ByteArray, length: Int): BomMatch? {
        if (length >= 4 &&
            bytes[0] == 0x00.toByte() &&
            bytes[1] == 0x00.toByte() &&
            bytes[2] == 0xFE.toByte() &&
            bytes[3] == 0xFF.toByte()
        ) {
            return BomMatch(Charset.forName("UTF-32BE"), 4)
        }
        if (length >= 4 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xFE.toByte() &&
            bytes[2] == 0x00.toByte() &&
            bytes[3] == 0x00.toByte()
        ) {
            return BomMatch(Charset.forName("UTF-32LE"), 4)
        }
        if (length >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return BomMatch(Charsets.UTF_8, 3)
        }
        if (length >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return BomMatch(Charsets.UTF_16BE, 2)
        }
        if (length >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return BomMatch(Charsets.UTF_16LE, 2)
        }
        return null
    }

    private fun detectUtf16WithoutBom(bytes: ByteArray, length: Int): Charset? {
        if (length < 4) return null
        if (bytes[0] == 0x00.toByte() && bytes[1] == '<'.code.toByte() &&
            bytes[2] == 0x00.toByte() && (bytes[3] == '?'.code.toByte() || bytes[3] == 'o'.code.toByte() || bytes[3] == 'O'.code.toByte())
        ) {
            return Charsets.UTF_16BE
        }
        if (bytes[0] == '<'.code.toByte() && bytes[1] == 0x00.toByte() &&
            (bytes[2] == '?'.code.toByte() || bytes[2] == 'o'.code.toByte() || bytes[2] == 'O'.code.toByte()) && bytes[3] == 0x00.toByte()
        ) {
            return Charsets.UTF_16LE
        }
        return null
    }

    private fun skipExact(stream: InputStream, count: Int) {
        var remaining = count.toLong()
        while (remaining > 0L) {
            val skipped = stream.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                if (stream.read() == -1) break
                remaining -= 1L
            }
        }
    }

    private fun drainRemainingWithinLimit(stream: InputStream) {
        val scratch = ByteArray(4096)
        while (stream.read(scratch) != -1) {
            // BoundedOpmlInputStream throws OpmlTooLargeException if total exceeds maxBytes.
        }
    }

    private data class BomMatch(
        val charset: Charset,
        val bomLength: Int,
    )

    private data class SniffedEncoding(
        val charset: Charset,
        val isEmpty: Boolean,
    )

    private data class OutlineAttributes(
        val hasXmlUrl: Boolean,
        val xmlUrl: String?,
        val htmlUrl: String?,
        val title: String?,
        val text: String?,
        val type: String?,
    )

    private data class OutlineFrame(
        val pushedFolderSegment: Boolean,
        val isPotentialFeedWithoutUrl: Boolean,
        var hadChildOutline: Boolean = false,
    )

    companion object {
        const val MAX_OPML_BYTES: Long = 5L * 1024L * 1024L
        const val FOLDER_PATH_SEPARATOR: String = " / "
        private const val BUFFER_SIZE: Int = 8192
        private const val HEADER_PROBE_BYTES: Int = 1024
        private val XML_ENCODING_REGEX = Regex(
            """<\?xml[^>]*encoding\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE,
        )
        private val FEED_TYPES = setOf("rss", "atom", "feed", "json")
    }
}

private class OpmlTooLargeException : IOException("OPML file exceeds 5 MB limit")

private class BoundedOpmlInputStream(
    private val delegate: InputStream,
    private val maxBytes: Long,
) : InputStream() {
    private var bytesRead: Long = 0L

    override fun read(): Int {
        val value = delegate.read()
        if (value != -1) {
            bytesRead += 1L
            if (bytesRead > maxBytes) {
                throw OpmlTooLargeException()
            }
        }
        return value
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val count = delegate.read(b, off, len)
        if (count > 0) {
            bytesRead += count.toLong()
            if (bytesRead > maxBytes) {
                throw OpmlTooLargeException()
            }
        }
        return count
    }

    override fun close() {
        delegate.close()
    }
}

/**
 * Streaming [Reader] wrapper that:
 * - Drops leading whitespace before the XML prolog/root tag.
 * - Filters illegal XML 1.0 control characters while preserving UTF-16 surrogate pairs (emojis / CJK Ext B).
 * - Escapes unescaped stray '&' characters outside valid XML entity references.
 */
private class SanitizingXmlReader(
    private val source: Reader,
) : Reader() {
    private val pending = ArrayDeque<Char>()
    private var sawNonWhitespace = false
    private var eof = false

    override fun read(cbuf: CharArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        var written = 0
        while (written < len) {
            if (pending.isEmpty()) {
                if (eof) break
                fillNextToken()
                if (pending.isEmpty()) break
            }
            cbuf[off + written] = pending.removeFirst()
            written += 1
        }
        return if (written == 0) -1 else written
    }

    private fun fillNextToken() {
        while (!eof && pending.isEmpty()) {
            val raw = source.read()
            if (raw == -1) {
                eof = true
                return
            }
            val ch = raw.toChar()

            if (!sawNonWhitespace) {
                if (ch.isWhitespace() || ch == '\uFEFF') {
                    continue
                }
                sawNonWhitespace = true
            }

            if (Character.isHighSurrogate(ch)) {
                val nextRaw = source.read()
                if (nextRaw == -1) {
                    eof = true
                    return
                }
                val low = nextRaw.toChar()
                if (Character.isLowSurrogate(low)) {
                    val codePoint = Character.toCodePoint(ch, low)
                    if (codePoint in 0x10000..0x10FFFF) {
                        pending.addLast(ch)
                        pending.addLast(low)
                        return
                    }
                }
                continue
            }

            if (Character.isLowSurrogate(ch)) {
                continue
            }

            val cp = ch.code
            if (!isValidBmpXmlChar(cp)) {
                continue
            }

            if (ch == '&') {
                handleAmpersand()
                return
            }

            pending.addLast(ch)
            return
        }
    }

    private fun handleAmpersand() {
        val lookahead = StringBuilder(MAX_ENTITY_LOOKAHEAD)
        var terminatedBySemicolon = false
        while (lookahead.length < MAX_ENTITY_LOOKAHEAD) {
            val nextRaw = source.read()
            if (nextRaw == -1) {
                eof = true
                break
            }
            val nextCh = nextRaw.toChar()
            lookahead.append(nextCh)
            if (nextCh == ';') {
                terminatedBySemicolon = true
                break
            }
            if (nextCh == '&' || nextCh == '<' || nextCh == '>' || nextCh.isWhitespace()) {
                break
            }
        }

        val body = lookahead.toString()
        if (terminatedBySemicolon && isValidXmlEntityBody(body.dropLast(1))) {
            pending.addLast('&')
            for (c in body) {
                enqueueSanitizedChar(c)
            }
        } else {
            pending.addLast('&')
            pending.addLast('a')
            pending.addLast('m')
            pending.addLast('p')
            pending.addLast(';')
            var i = 0
            while (i < body.length) {
                val c = body[i]
                if (c == '&') {
                    // Escape consecutive ampersands safely without recursion
                    val remaining = body.substring(i + 1)
                    if (remaining.endsWith(";") && isValidXmlEntityBody(remaining.dropLast(1))) {
                        pending.addLast('&')
                    } else {
                        pending.addLast('&')
                        pending.addLast('a')
                        pending.addLast('m')
                        pending.addLast('p')
                        pending.addLast(';')
                    }
                } else {
                    enqueueSanitizedChar(c)
                }
                i += 1
            }
        }
    }

    private fun enqueueSanitizedChar(ch: Char) {
        if (Character.isHighSurrogate(ch) || Character.isLowSurrogate(ch) || isValidBmpXmlChar(ch.code)) {
            pending.addLast(ch)
        }
    }

    private fun isValidXmlEntityBody(name: String): Boolean {
        if (name.isEmpty()) return false
        return when (name) {
            "amp", "lt", "gt", "quot", "apos" -> true
            else -> when {
                name.startsWith("#x") || name.startsWith("#X") -> {
                    val hex = name.substring(2)
                    hex.isNotEmpty() && hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
                }
                name.startsWith("#") -> {
                    val dec = name.substring(1)
                    dec.isNotEmpty() && dec.all { it in '0'..'9' }
                }
                else -> false
            }
        }
    }

    private fun isValidBmpXmlChar(codePoint: Int): Boolean =
        codePoint == 0x09 ||
            codePoint == 0x0A ||
            codePoint == 0x0D ||
            (codePoint in 0x20..0xD7FF) ||
            (codePoint in 0xE000..0xFFFD)

    override fun close() {
        source.close()
    }

    private companion object {
        const val MAX_ENTITY_LOOKAHEAD = 16
    }
}
