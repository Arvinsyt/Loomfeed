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
 * `www.` tokens so ultra-long URLs wrap cleanly under large `fontScale` without clipping or
 * pushing onto awkward blank lines.
 */
fun insertUrlSoftBreaks(text: String): String {
    if (text.isEmpty() || !URL_TOKEN_REGEX.containsMatchIn(text)) {
        return text
    }
    return buildSoftBrokenTextAndIndexMap(text).first
}

/**
 * Same as [insertUrlSoftBreaks] for [AnnotatedString], remapping all span, paragraph, and link
 * annotation ranges accurately while leaving link target URLs untouched.
 */
fun insertUrlSoftBreaks(annotated: AnnotatedString): AnnotatedString {
    val raw = annotated.text
    if (raw.isEmpty() || !URL_TOKEN_REGEX.containsMatchIn(raw)) {
        return annotated
    }
    val (newText, indexMap) = buildSoftBrokenTextAndIndexMap(raw)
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

private fun buildSoftBrokenTextAndIndexMap(raw: String): Pair<String, IntArray> {
    val matches = URL_TOKEN_REGEX.findAll(raw).toList()
    if (matches.isEmpty()) {
        return raw to IntArray(raw.length + 1) { it }
    }

    val indexMap = IntArray(raw.length + 1)
    val builder = StringBuilder(raw.length + 16)
    var cursor = 0

    for (match in matches) {
        val matchStart = match.range.first
        val matchEndExclusive = match.range.last + 1

        while (cursor < matchStart) {
            indexMap[cursor] = builder.length
            val cp = raw.codePointAt(cursor)
            val count = Character.charCount(cp)
            builder.append(raw, cursor, cursor + count)
            for (offset in 1 until count) {
                indexMap[cursor + offset] = builder.length
            }
            cursor += count
        }

        while (cursor < matchEndExclusive) {
            indexMap[cursor] = builder.length
            val cp = raw.codePointAt(cursor)
            val count = Character.charCount(cp)
            val nextCursor = cursor + count
            builder.append(raw, cursor, nextCursor)
            for (offset in 1 until count) {
                indexMap[cursor + offset] = builder.length
            }

            if (isUrlSoftBreakDelimiter(cp) && nextCursor < matchEndExclusive) {
                val nextCp = raw.codePointAt(nextCursor)
                val isDoubleSlash = cp == '/'.code && nextCp == '/'.code
                if (!isDoubleSlash && nextCp != ZERO_WIDTH_SPACE.code) {
                    builder.append(ZERO_WIDTH_SPACE)
                }
            }
            cursor = nextCursor
        }
    }

    while (cursor < raw.length) {
        indexMap[cursor] = builder.length
        val cp = raw.codePointAt(cursor)
        val count = Character.charCount(cp)
        builder.append(raw, cursor, cursor + count)
        for (offset in 1 until count) {
            indexMap[cursor + offset] = builder.length
        }
        cursor += count
    }
    indexMap[raw.length] = builder.length
    return builder.toString() to indexMap
}
