package com.arvinsyt.loomfeed.core.feed

import com.arvinsyt.loomfeed.core.model.HighlightSpan
import com.arvinsyt.loomfeed.core.model.HighlightedText
import java.text.Normalizer
import java.util.Locale

sealed interface SearchHighlightTerm {
    data class CjkPhrase(val text: String) : SearchHighlightTerm
    data class AlnumPrefix(val text: String) : SearchHighlightTerm
}

data class CompiledSearchQuery(
    val matchExpression: String,
    val highlightTerms: List<SearchHighlightTerm>,
)

object ArticleSearchTextProcessor {

    private const val SNIPPET_LEADING_CODE_POINTS = 20
    private const val SNIPPET_TRAILING_CODE_POINTS = 60

    fun pretokenizeForIndex(text: String): String {
        if (text.isEmpty()) return ""
        val out = StringBuilder(text.length + text.length / 4)
        var inAlnum = false
        var hasPreviousToken = false
        var index = 0
        while (index < text.length) {
            val cp = text.codePointAt(index)
            val charCount = Character.charCount(cp)
            when {
                isCjkCodePoint(cp) -> {
                    if (out.isNotEmpty()) out.append(' ')
                    out.appendCodePoint(cp)
                    inAlnum = false
                    hasPreviousToken = true
                }
                isAlnumCodePoint(cp) -> {
                    if (!inAlnum && out.isNotEmpty()) out.append(' ')
                    out.appendCodePoint(cp)
                    inAlnum = true
                    hasPreviousToken = true
                }
                hasPreviousToken && isCombiningMark(cp) -> {
                    out.appendCodePoint(cp)
                }
                else -> {
                    inAlnum = false
                    hasPreviousToken = false
                }
            }
            index += charCount
        }
        return out.toString()
    }

    fun compileQuery(rawQuery: String): CompiledSearchQuery? {
        if (rawQuery.isBlank()) return null

        val ftsClauses = mutableListOf<String>()
        val highlightTerms = mutableListOf<SearchHighlightTerm>()
        val seenHighlightKeys = HashSet<String>()

        val currentCjk = StringBuilder()
        val currentAlnum = StringBuilder()

        fun flushCjk() {
            if (currentCjk.isEmpty()) return
            val phrase = currentCjk.toString()
            currentCjk.setLength(0)
            val spaced = pretokenizeForIndex(phrase)
            if (spaced.isNotEmpty()) {
                ftsClauses += "\"${escapeFtsQuotes(spaced)}\""
                if (seenHighlightKeys.add("cjk:$phrase")) {
                    highlightTerms += SearchHighlightTerm.CjkPhrase(phrase)
                }
            }
        }

        fun flushAlnum() {
            if (currentAlnum.isEmpty()) return
            val token = currentAlnum.toString()
            currentAlnum.setLength(0)
            ftsClauses += "\"${escapeFtsQuotes(token)}\"*"
            val folded = foldAlnumForMatching(token)
            if (folded.isNotEmpty() && seenHighlightKeys.add("alnum:$folded")) {
                highlightTerms += SearchHighlightTerm.AlnumPrefix(folded)
            }
        }

        var index = 0
        while (index < rawQuery.length) {
            val cp = rawQuery.codePointAt(index)
            val charCount = Character.charCount(cp)
            when {
                isCjkCodePoint(cp) -> {
                    flushAlnum()
                    currentCjk.appendCodePoint(cp)
                }
                isAlnumCodePoint(cp) -> {
                    flushCjk()
                    currentAlnum.appendCodePoint(cp)
                }
                isCombiningMark(cp) -> {
                    if (currentCjk.isNotEmpty()) {
                        currentCjk.appendCodePoint(cp)
                    } else if (currentAlnum.isNotEmpty()) {
                        currentAlnum.appendCodePoint(cp)
                    }
                }
                else -> {
                    flushCjk()
                    flushAlnum()
                }
            }
            index += charCount
        }
        flushCjk()
        flushAlnum()

        if (ftsClauses.isEmpty()) return null
        return CompiledSearchQuery(
            matchExpression = ftsClauses.joinToString(" AND "),
            highlightTerms = highlightTerms,
        )
    }

    fun highlightText(
        text: String,
        terms: List<SearchHighlightTerm>,
    ): HighlightedText {
        if (text.isEmpty() || terms.isEmpty()) return HighlightedText(text)
        val spans = findHighlightSpans(text, terms)
        return HighlightedText(text = text, highlights = spans)
    }

    fun buildContextSnippet(
        bodyPlainText: String,
        summary: String,
        terms: List<SearchHighlightTerm>,
    ): HighlightedText {
        val normalizedBody = normalizeWhitespace(bodyPlainText)
        if (normalizedBody.isNotEmpty() && terms.isNotEmpty()) {
            val bodySpans = findHighlightSpans(normalizedBody, terms)
            if (bodySpans.isNotEmpty()) {
                val first = bodySpans.first()
                val windowStart = retreatCodePoints(normalizedBody, first.start, SNIPPET_LEADING_CODE_POINTS)
                val windowEnd = advanceCodePoints(normalizedBody, first.end, SNIPPET_TRAILING_CODE_POINTS)
                val hasLeadingEllipsis = windowStart > 0
                val hasTrailingEllipsis = windowEnd < normalizedBody.length
                val snippetText = buildString {
                    if (hasLeadingEllipsis) append('…')
                    append(normalizedBody, windowStart, windowEnd)
                    if (hasTrailingEllipsis) append('…')
                }
                val prefixOffset = if (hasLeadingEllipsis) 1 else 0
                val shiftedSpans = bodySpans.mapNotNull { span ->
                    val clippedStart = span.start.coerceAtLeast(windowStart)
                    val clippedEnd = span.end.coerceAtMost(windowEnd)
                    if (clippedStart < clippedEnd) {
                        HighlightSpan(
                            start = (clippedStart - windowStart) + prefixOffset,
                            end = (clippedEnd - windowStart) + prefixOffset,
                        )
                    } else {
                        null
                    }
                }
                return HighlightedText(text = snippetText, highlights = shiftedSpans)
            }
        }

        val normalizedSummary = normalizeWhitespace(summary)
        val fallbackText = if (normalizedSummary.isNotEmpty()) {
            normalizedSummary
        } else {
            truncateCodePoints(normalizedBody, SNIPPET_LEADING_CODE_POINTS + SNIPPET_TRAILING_CODE_POINTS)
        }
        return highlightText(fallbackText, terms)
    }

    private fun findHighlightSpans(
        text: String,
        terms: List<SearchHighlightTerm>,
    ): List<HighlightSpan> {
        val rawSpans = mutableListOf<HighlightSpan>()

        val cjkTerms = terms.filterIsInstance<SearchHighlightTerm.CjkPhrase>()
        for (term in cjkTerms) {
            val needle = term.text
            if (needle.isEmpty()) continue
            var searchFrom = 0
            while (searchFrom <= text.length - needle.length) {
                val found = text.indexOf(needle, startIndex = searchFrom)
                if (found < 0) break
                val matchEnd = extendOverTrailingCombiningMarks(text, found + needle.length)
                rawSpans += HighlightSpan(found, matchEnd)
                searchFrom = matchEnd
            }
        }

        val alnumTerms = terms.filterIsInstance<SearchHighlightTerm.AlnumPrefix>()
            .map { foldAlnumForMatching(it.text) }
            .filter { it.isNotEmpty() }
        if (alnumTerms.isNotEmpty()) {
            var index = 0
            while (index < text.length) {
                val cp = text.codePointAt(index)
                if (isAlnumCodePoint(cp)) {
                    val wordStart = index
                    index += Character.charCount(cp)
                    while (index < text.length) {
                        val nextCp = text.codePointAt(index)
                        if (isAlnumCodePoint(nextCp) || isCombiningMark(nextCp)) {
                            index += Character.charCount(nextCp)
                        } else {
                            break
                        }
                    }
                    val wordEnd = index
                    val foldedWord = foldWordWithOriginalEndOffsets(text, wordStart, wordEnd)
                    for (prefix in alnumTerms) {
                        if (foldedWord.folded.startsWith(prefix)) {
                            val rawEnd = foldedWord.originalEndOffsets[prefix.length - 1]
                            val safeEnd = extendOverTrailingCombiningMarks(text, rawEnd).coerceAtMost(wordEnd)
                            if (safeEnd > wordStart) {
                                rawSpans += HighlightSpan(wordStart, safeEnd)
                            }
                        }
                    }
                } else {
                    index += Character.charCount(cp)
                }
            }
        }

        return mergeSpans(rawSpans)
    }

    private data class FoldedWord(
        val folded: String,
        val originalEndOffsets: IntArray,
    )

    private fun foldWordWithOriginalEndOffsets(
        text: String,
        wordStart: Int,
        wordEnd: Int,
    ): FoldedWord {
        val foldedBuilder = StringBuilder(wordEnd - wordStart)
        val endOffsets = ArrayList<Int>(wordEnd - wordStart)
        var i = wordStart
        while (i < wordEnd) {
            val cp = text.codePointAt(i)
            val nextIndex = i + Character.charCount(cp)
            if (!isCombiningMark(cp)) {
                val clusterEnd = extendOverTrailingCombiningMarks(text, nextIndex).coerceAtMost(wordEnd)
                val foldedUnit = foldSingleCodePoint(cp)
                for (ch in foldedUnit) {
                    foldedBuilder.append(ch)
                    endOffsets += clusterEnd
                }
                i = clusterEnd
            } else {
                i = nextIndex
            }
        }
        return FoldedWord(
            folded = foldedBuilder.toString(),
            originalEndOffsets = IntArray(endOffsets.size) { endOffsets[it] },
        )
    }

    private fun foldAlnumForMatching(value: String): String {
        if (value.isEmpty()) return ""
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val cp = value.codePointAt(i)
            i += Character.charCount(cp)
            if (!isCombiningMark(cp)) {
                out.append(foldSingleCodePoint(cp))
            }
        }
        return out.toString()
    }

    private fun foldSingleCodePoint(cp: Int): String {
        val raw = String(Character.toChars(cp))
        val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD)
        val stripped = StringBuilder(decomposed.length)
        var i = 0
        while (i < decomposed.length) {
            val dcp = decomposed.codePointAt(i)
            i += Character.charCount(dcp)
            if (!isCombiningMark(dcp)) {
                stripped.appendCodePoint(dcp)
            }
        }
        return stripped.toString().lowercase(Locale.ROOT)
    }

    private fun extendOverTrailingCombiningMarks(text: String, offset: Int): Int {
        var idx = offset.coerceIn(0, text.length)
        while (idx < text.length) {
            val cp = text.codePointAt(idx)
            if (isCombiningMark(cp)) {
                idx += Character.charCount(cp)
            } else {
                break
            }
        }
        return idx
    }

    private fun mergeSpans(spans: List<HighlightSpan>): List<HighlightSpan> {
        if (spans.size <= 1) return spans
        val sorted = spans.sortedWith(compareBy<HighlightSpan> { it.start }.thenBy { it.end })
        val merged = mutableListOf<HighlightSpan>()
        var current = sorted.first()
        for (i in 1 until sorted.size) {
            val next = sorted[i]
            if (next.start <= current.end) {
                current = HighlightSpan(current.start, maxOf(current.end, next.end))
            } else {
                merged += current
                current = next
            }
        }
        merged += current
        return merged
    }

    private fun normalizeWhitespace(text: String): String {
        if (text.isEmpty()) return ""
        val out = StringBuilder(text.length)
        var pendingSpace = false
        var index = 0
        while (index < text.length) {
            val cp = text.codePointAt(index)
            val charCount = Character.charCount(cp)
            if (Character.isWhitespace(cp)) {
                if (out.isNotEmpty()) pendingSpace = true
            } else {
                if (pendingSpace) {
                    out.append(' ')
                    pendingSpace = false
                }
                out.appendCodePoint(cp)
            }
            index += charCount
        }
        return out.toString()
    }

    private fun retreatCodePoints(text: String, startIndex: Int, maxCodePoints: Int): Int {
        var index = startIndex.coerceIn(0, text.length)
        var remaining = maxCodePoints.coerceAtLeast(0)
        while (index > 0 && remaining > 0) {
            val cp = text.codePointBefore(index)
            index -= Character.charCount(cp)
            remaining -= 1
        }
        return index
    }

    private fun advanceCodePoints(text: String, startIndex: Int, maxCodePoints: Int): Int {
        var index = startIndex.coerceIn(0, text.length)
        var remaining = maxCodePoints.coerceAtLeast(0)
        while (index < text.length && remaining > 0) {
            val cp = text.codePointAt(index)
            index += Character.charCount(cp)
            remaining -= 1
        }
        return index
    }

    private fun truncateCodePoints(text: String, maxCodePoints: Int): String {
        if (text.isEmpty() || maxCodePoints <= 0) return ""
        val end = advanceCodePoints(text, 0, maxCodePoints)
        return if (end < text.length) {
            text.substring(0, end) + "…"
        } else {
            text
        }
    }

    private fun escapeFtsQuotes(value: String): String = value.replace("\"", "\"\"")

    private fun isCjkCodePoint(cp: Int): Boolean {
        if (cp == 0x3007) return true
        if (!Character.isLetterOrDigit(cp)) return false
        return cp in 0x4E00..0x9FFF ||
            cp in 0x3400..0x4DBF ||
            cp in 0x20000..0x2A6DF ||
            cp in 0x2A700..0x2CEAF ||
            cp in 0x2CEB0..0x2EBEF ||
            cp in 0x30000..0x323AF ||
            cp in 0xF900..0xFAFF ||
            cp in 0x2F800..0x2FA1F ||
            cp in 0x3040..0x309F ||
            cp in 0x30A0..0x30FF ||
            cp in 0x31F0..0x31FF ||
            cp in 0x3100..0x312F ||
            cp in 0x3130..0x318F ||
            cp in 0x1100..0x11FF ||
            cp in 0xAC00..0xD7AF
    }

    private fun isAlnumCodePoint(cp: Int): Boolean =
        !isCjkCodePoint(cp) && Character.isLetterOrDigit(cp)

    private fun isCombiningMark(cp: Int): Boolean {
        val type = Character.getType(cp)
        return type == Character.NON_SPACING_MARK.toInt() ||
            type == Character.COMBINING_SPACING_MARK.toInt()
    }
}
