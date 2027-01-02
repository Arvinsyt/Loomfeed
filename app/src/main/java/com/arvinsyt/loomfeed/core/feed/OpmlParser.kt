package com.arvinsyt.loomfeed.core.feed

import com.arvinsyt.loomfeed.core.model.OpmlFeedOutline
import com.arvinsyt.loomfeed.core.model.OpmlImportErrorCode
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
) {

    fun parse(
        inputStream: InputStream,
        onOutlineProcessed: (Int) -> Unit = {},
    ): OpmlParseResult {
        val bounded = BoundedOpmlInputStream(inputStream, MAX_OPML_BYTES)
        val buffered = BufferedInputStream(bounded, BUFFER_SIZE)

        return try {
            val sniffed = sniffEncoding(buffered)
            if (sniffed.isEmpty) {
                return OpmlParseResult.Failure(OpmlImportErrorCode.INVALID_FORMAT, "Empty OPML input")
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
            OpmlParseResult.Failure(OpmlImportErrorCode.FILE_TOO_LARGE)
        } catch (e: XmlPullParserException) {
            OpmlParseResult.Failure(OpmlImportErrorCode.INVALID_FORMAT, e.message)
        } catch (e: IOException) {
            OpmlParseResult.Failure(OpmlImportErrorCode.READ_FAILED, e.message)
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
            return OpmlParseResult.Failure(OpmlImportErrorCode.INVALID_FORMAT, "No root XML element")
        }
        if (!parser.name.equals("opml", ignoreCase = true)) {
            return OpmlParseResult.Failure(
                OpmlImportErrorCode.INVALID_FORMAT,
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
                        val nonBlankXmlUrl = attrs.xmlUrl?.trim()?.takeIf { it.isNotEmpty() }

                        if (nonBlankXmlUrl != null) {
                            processedOutlines += 1
                            onOutlineProcessed(processedOutlines)
                            val normalizedUrl = UrlNormalizer.normalize(nonBlankXmlUrl)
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
                                    isInvalidIfLeaf = false,
                                ),
                            )
                        } else {
                            // Some exporters emit xmlUrl="" or type="rss" on folder containers.
                            // Push the folder path while descending; only count as invalid on END_TAG
                            // if it turns out to be a leaf with no child <outline> elements.
                            val isPotentialFeed = attrs.hasXmlUrl ||
                                attrs.type?.trim()?.lowercase(Locale.ROOT) in FEED_TYPES
                            val pushedFolder = if (outlineTitle != null) {
                                activeFolderSegments.addLast(outlineTitle)
                                true
                            } else {
                                false
                            }
                            outlineStack.addLast(
                                OutlineFrame(
                                    pushedFolderSegment = pushedFolder,
                                    isInvalidIfLeaf = isPotentialFeed,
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
                                    if (frame.isInvalidIfLeaf && !frame.hadChildOutline) {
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
            return OpmlParseResult.Failure(OpmlImportErrorCode.INVALID_FORMAT, "Missing <body> element")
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

        val bom = FeedParsingSupport.detectBom(header, readTotal)
        if (bom != null) {
            skipExact(buffered, bom.bomLength)
            return SniffedEncoding(charset = bom.charset, isEmpty = false)
        }

        val utf16NoBom = detectUtf16WithoutBom(header, readTotal)
        if (utf16NoBom != null) {
            return SniffedEncoding(charset = utf16NoBom, isEmpty = false)
        }

        val prolog = String(header, 0, readTotal, Charsets.ISO_8859_1)
        val declaredName = FeedParsingSupport.XML_ENCODING_REGEX.find(prolog)?.groupValues?.getOrNull(1)
        val charset = FeedParsingSupport.resolveCharset(declaredName) ?: Charsets.UTF_8
        return SniffedEncoding(charset = charset, isEmpty = false)
    }

    private fun detectUtf16WithoutBom(bytes: ByteArray, length: Int): Charset? {
        if (length < 4) return null
        if (bytes[0] == 0x00.toByte() && bytes[1] == '<'.code.toByte() &&
            bytes[2] == 0x00.toByte() &&
            (bytes[3] == '?'.code.toByte() || bytes[3] == 'o'.code.toByte() || bytes[3] == 'O'.code.toByte())
        ) {
            return Charsets.UTF_16BE
        }
        if (bytes[0] == '<'.code.toByte() && bytes[1] == 0x00.toByte() &&
            (bytes[2] == '?'.code.toByte() || bytes[2] == 'o'.code.toByte() || bytes[2] == 'O'.code.toByte()) &&
            bytes[3] == 0x00.toByte()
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
            // BoundedOpmlInputStream throws OpmlTooLargeException if total exceeds MAX_OPML_BYTES.
        }
    }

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
        val isInvalidIfLeaf: Boolean,
        var hadChildOutline: Boolean = false,
    )

    companion object {
        internal const val MAX_OPML_BYTES: Long = 5L * 1024L * 1024L
        private const val FOLDER_PATH_SEPARATOR: String = " / "
        private const val BUFFER_SIZE: Int = 8192
        private const val HEADER_PROBE_BYTES: Int = 1024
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
 * - Drops leading whitespace / BOM chars before the XML prolog or root tag.
 * - Filters illegal XML 1.0 control characters while preserving UTF-16 surrogate pairs
 *   (emojis and supplementary CJK characters) via code-point-aware reading.
 * - Escapes unescaped stray '&' characters outside valid XML entity references without
 *   corrupting subsequent valid entities.
 */
private class SanitizingXmlReader(
    private val source: Reader,
) : Reader() {
    private val pending = ArrayDeque<Char>()
    private var unreadChar: Int = -1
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

    private fun readNextChar(): Int {
        if (unreadChar != -1) {
            val ch = unreadChar
            unreadChar = -1
            return ch
        }
        val raw = source.read()
        if (raw == -1) {
            eof = true
        }
        return raw
    }

    private fun unread(rawChar: Int) {
        unreadChar = rawChar
        eof = false
    }

    private fun fillNextToken() {
        while (!eof && pending.isEmpty()) {
            val raw = readNextChar()
            if (raw == -1) return
            val ch = raw.toChar()

            if (!sawNonWhitespace) {
                if (ch.isWhitespace() || ch == '\uFEFF') {
                    continue
                }
                sawNonWhitespace = true
            }

            if (Character.isHighSurrogate(ch)) {
                val nextRaw = readNextChar()
                if (nextRaw == -1) return
                val low = nextRaw.toChar()
                if (Character.isLowSurrogate(low)) {
                    val codePoint = Character.toCodePoint(ch, low)
                    if (FeedParsingSupport.isValidXmlCodePoint(codePoint)) {
                        pending.addLast(ch)
                        pending.addLast(low)
                        return
                    }
                } else {
                    // Preserve the valid non-surrogate character after a lone high surrogate.
                    unread(nextRaw)
                }
                continue
            }

            if (Character.isLowSurrogate(ch)) {
                continue
            }

            if (!FeedParsingSupport.isValidXmlCodePoint(ch.code)) {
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
        val lookahead = StringBuilder(MAX_ENTITY_LOOKAHEAD + 2)
        var terminatedBySemicolon = false
        while (lookahead.length < MAX_ENTITY_LOOKAHEAD) {
            val nextRaw = readNextChar()
            if (nextRaw == -1) break
            val nextCh = nextRaw.toChar()
            if (nextCh == '&' || nextCh == '<' || nextCh == '>' || nextCh.isWhitespace()) {
                // Push back delimiter so the next token (e.g. a valid &amp; immediately following
                // a stray '&') is processed cleanly by fillNextToken().
                unread(nextRaw)
                break
            }
            if (Character.isHighSurrogate(nextCh)) {
                val lowRaw = readNextChar()
                if (lowRaw != -1) {
                    val lowCh = lowRaw.toChar()
                    if (Character.isLowSurrogate(lowCh)) {
                        lookahead.append(nextCh)
                        lookahead.append(lowCh)
                    } else {
                        unread(lowRaw)
                    }
                }
                // Entity names are strictly ASCII; a supplementary character cannot be part of one.
                break
            }
            lookahead.append(nextCh)
            if (nextCh == ';') {
                terminatedBySemicolon = true
                break
            }
        }

        val body = lookahead.toString()
        if (terminatedBySemicolon && isValidXmlEntityBody(body.dropLast(1))) {
            pending.addLast('&')
            enqueueSanitizedCodePoints(body)
        } else {
            pending.addLast('&')
            pending.addLast('a')
            pending.addLast('m')
            pending.addLast('p')
            pending.addLast(';')
            enqueueSanitizedCodePoints(body)
        }
    }

    private fun enqueueSanitizedCodePoints(text: String) {
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            val charCount = Character.charCount(codePoint)
            if (FeedParsingSupport.isValidXmlCodePoint(codePoint)) {
                for (offset in 0 until charCount) {
                    pending.addLast(text[index + offset])
                }
            }
            index += charCount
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

    override fun close() {
        source.close()
    }

    private companion object {
        const val MAX_ENTITY_LOOKAHEAD = 16
    }
}
