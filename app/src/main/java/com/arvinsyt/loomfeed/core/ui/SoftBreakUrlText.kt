package com.arvinsyt.loomfeed.core.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString

private const val ZERO_WIDTH_SPACE: Char = '\u200B'
private val URL_TOKEN_REGEX = Regex("""(?:https?://|www\.)\S+""", RegexOption.IGNORE_CASE)

private fun isUrlSoftBreakDelimiter(codePoint: Int): Boolean = when (codePoint) {
    '/'.code,
    '?'.code,
    '&'.code,
    '='.code,
    '-'.code,
    '_'.code,
    '.'.code,
    '#'.code,
    -> true
    else -> false
}

/**
 * Inserts zero-width soft line-break opportunities after URL delimiters inside `http(s)://` and
 * `www.` tokens for non-selectable text surfaces so ultra-long URLs wrap cleanly under large
 * `fontScale` without clipping or awkward line gaps.
 */
fun insertUrlSoftBreaks(text: String): String {
    if (text.isEmpty()) return text
    val matches = URL_TOKEN_REGEX.findAll(text).toList()
    if (matches.isEmpty()) return text
    return buildSoftBrokenTextAndIndexMap(text, matches).first
}

/**
 * Same as [insertUrlSoftBreaks] for non-selectable [AnnotatedString] surfaces, remapping all span,
 * paragraph, and link annotation ranges accurately while leaving link target URLs untouched.
 */
fun insertUrlSoftBreaks(annotated: AnnotatedString): AnnotatedString {
    val raw = annotated.text
    if (raw.isEmpty()) return annotated
    val matches = URL_TOKEN_REGEX.findAll(raw).toList()
    if (matches.isEmpty()) return annotated
    val (newText, indexMap) = buildSoftBrokenTextAndIndexMap(raw, matches)
    if (newText == raw) return annotated

    return buildAnnotatedString {
        append(newText)
        annotated.spanStyles.forEach { range ->
            val mappedStart = indexMap[range.start.coerceIn(0, raw.length)]
            val mappedEnd = indexMap[range.end.coerceIn(0, raw.length)]
            if (mappedStart < mappedEnd) {
                addStyle(range.item, mappedStart, mappedEnd)
            }
        }
        annotated.paragraphStyles.forEach { range ->
            val mappedStart = indexMap[range.start.coerceIn(0, raw.length)]
            val mappedEnd = indexMap[range.end.coerceIn(0, raw.length)]
            if (mappedStart < mappedEnd) {
                addStyle(range.item, mappedStart, mappedEnd)
            }
        }
        annotated.getLinkAnnotations(0, raw.length).forEach { range ->
            val mappedStart = indexMap[range.start.coerceIn(0, raw.length)]
            val mappedEnd = indexMap[range.end.coerceIn(0, raw.length)]
            if (mappedStart < mappedEnd) {
                when (val item = range.item) {
                    is LinkAnnotation.Clickable -> addLink(item, mappedStart, mappedEnd)
                    is LinkAnnotation.Url -> addLink(item, mappedStart, mappedEnd)
                }
            }
        }
    }
}

private fun buildSoftBrokenTextAndIndexMap(
    raw: String,
    matches: List<MatchResult>,
): Pair<String, IntArray> {
    val indexMap = IntArray(raw.length + 1)
    val builder = StringBuilder(raw.length + 16)
    var cursor = 0

    fun appendNextCodePoint(): Int {
        indexMap[cursor] = builder.length
        val cp = raw.codePointAt(cursor)
        val count = Character.charCount(cp)
        val nextCursor = cursor + count
        builder.append(raw, cursor, nextCursor)
        for (offset in 1 until count) {
            indexMap[cursor + offset] = builder.length
        }
        cursor = nextCursor
        return cp
    }

    for (match in matches) {
        val matchStart = match.range.first
        val matchEndExclusive = match.range.last + 1

        while (cursor < matchStart) {
            appendNextCodePoint()
        }

        while (cursor < matchEndExclusive) {
            val cp = appendNextCodePoint()
            if (isUrlSoftBreakDelimiter(cp) && cursor < matchEndExclusive) {
                val nextCp = raw.codePointAt(cursor)
                val isDoubleSlash = cp == '/'.code && nextCp == '/'.code
                if (!isDoubleSlash && nextCp != ZERO_WIDTH_SPACE.code) {
                    builder.append(ZERO_WIDTH_SPACE)
                }
            }
        }
    }

    while (cursor < raw.length) {
        appendNextCodePoint()
    }
    indexMap[raw.length] = builder.length
    return builder.toString() to indexMap
}
