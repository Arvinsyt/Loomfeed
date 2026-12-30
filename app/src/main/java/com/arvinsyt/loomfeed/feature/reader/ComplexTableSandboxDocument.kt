package com.arvinsyt.loomfeed.feature.reader

import com.arvinsyt.loomfeed.core.feed.UrlNormalizer
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.safety.Cleaner
import org.jsoup.safety.Safelist
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

internal data class ComplexTableThemePalette(
    val isDark: Boolean,
    val surfaceHex: String,
    val surfaceContainerLowHex: String,
    val surfaceContainerHighHex: String,
    val onSurfaceHex: String,
    val outlineVariantHex: String,
    val primaryHex: String,
)

internal sealed interface ComplexTableNavigationDecision {
    data class OpenExternalLink(val url: String) : ComplexTableNavigationDecision
    data class OpenFootnote(val footnoteId: String) : ComplexTableNavigationDecision
    data object Block : ComplexTableNavigationDecision
}

internal object ComplexTableSandboxDocument {

    const val SANDBOX_HOST = "loomfeed.sandbox.invalid"
    const val SANDBOX_BASE_URL = "https://$SANDBOX_HOST/"
    const val FRAGMENT_HOST = "loomfeed.fragment.invalid"

    private const val STRICT_CSP =
        "default-src 'none'; " +
            "style-src 'unsafe-inline'; " +
            "script-src 'none'; " +
            "img-src 'none'; " +
            "connect-src 'none'; " +
            "font-src 'none'; " +
            "frame-src 'none'; " +
            "object-src 'none'; " +
            "media-src 'none'; " +
            "base-uri 'none'; " +
            "form-action 'none';"

    private val SAFE_FRAGMENT_HREF_REGEX = Regex("^#[^\\s<>\"']+$")

    private val TABLE_SANDBOX_SAFELIST: Safelist = Safelist.none()
        .addTags(
            "table", "caption", "colgroup", "col",
            "thead", "tbody", "tfoot", "tr", "th", "td",
            "p", "br", "span", "div", "a",
            "strong", "b", "em", "i", "u", "s", "del", "code", "pre", "sub", "sup", "mark",
            "ul", "ol", "li",
        )
        .addAttributes("th", "colspan", "rowspan", "scope")
        .addAttributes("td", "colspan", "rowspan")
        .addAttributes("col", "span")
        .addAttributes("colgroup", "span")
        .addAttributes("a", "href", "title")
        .addProtocols("a", "href", "http", "https", "mailto")

    private val OUTPUT_SETTINGS: Document.OutputSettings = Document.OutputSettings()
        .prettyPrint(false)

    fun buildHtml(
        rawTableHtml: String,
        palette: ComplexTableThemePalette,
        baseUrl: String? = null,
    ): String {
        val safeBase = baseUrl?.trim().orEmpty()
        val dirtyDoc = Jsoup.parseBodyFragment(rawTableHtml, safeBase)
        // Rewrite bare #fragment anchors onto a distinct synthetic .invalid origin so WebView
        // treats clicks as cross-origin navigations and always invokes shouldOverrideUrlLoading().
        for (anchor in dirtyDoc.select("a[href]")) {
            val href = anchor.attr("href").trim()
            if (SAFE_FRAGMENT_HREF_REGEX.matches(href)) {
                val encodedFragment = URLEncoder.encode(href.substring(1), "UTF-8")
                    .replace("+", "%20")
                anchor.attr("href", "https://$FRAGMENT_HOST/#$encodedFragment")
            }
        }

        val cleanDoc = Cleaner(TABLE_SANDBOX_SAFELIST).clean(dirtyDoc)
        cleanDoc.outputSettings(OUTPUT_SETTINGS)
        val cleanTableHtml = cleanDoc.body().html().trim()
        val colorSchemeName = if (palette.isDark) "dark" else "light"

        return """
            <!doctype html>
            <html lang="zh-CN">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=5.0, user-scalable=yes" />
              <meta http-equiv="Content-Security-Policy" content="$STRICT_CSP" />
              <style>
                :root {
                  color-scheme: $colorSchemeName;
                }
                * {
                  box-sizing: border-box;
                }
                html, body {
                  margin: 0;
                  padding: 0;
                  background-color: ${palette.surfaceHex};
                  color: ${palette.onSurfaceHex};
                  font-family: -apple-system, BlinkMacSystemFont, "Noto Sans CJK SC", "PingFang SC", Roboto, sans-serif;
                  font-size: 14px;
                  line-height: 1.55;
                  -webkit-text-size-adjust: 100%;
                }
                body {
                  padding: 16px;
                  overflow: auto;
                }
                table {
                  border-collapse: collapse;
                  border-spacing: 0;
                  min-width: 100%;
                  width: max-content;
                  background-color: ${palette.surfaceHex};
                  border: 1px solid ${palette.outlineVariantHex};
                  font-variant-numeric: tabular-nums;
                }
                caption {
                  caption-side: top;
                  text-align: left;
                  font-weight: 600;
                  color: ${palette.onSurfaceHex};
                  padding: 0 0 10px 0;
                }
                th, td {
                  border: 1px solid ${palette.outlineVariantHex};
                  padding: 10px 12px;
                  text-align: left;
                  vertical-align: top;
                  max-width: 320px;
                  word-break: break-word;
                  overflow-wrap: anywhere;
                }
                th {
                  background-color: ${palette.surfaceContainerHighHex};
                  color: ${palette.onSurfaceHex};
                  font-weight: 600;
                }
                tbody tr:nth-child(even) td {
                  background-color: ${palette.surfaceContainerLowHex};
                }
                a {
                  color: ${palette.primaryHex};
                  text-decoration: underline;
                }
                code, pre {
                  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
                  font-size: 0.9em;
                  background-color: ${palette.surfaceContainerHighHex};
                  padding: 1px 4px;
                  border-radius: 4px;
                }
                p {
                  margin: 0 0 6px 0;
                }
                p:last-child {
                  margin-bottom: 0;
                }
              </style>
            </head>
            <body>
              $cleanTableHtml
            </body>
            </html>
        """.trimIndent()
    }
}

internal object ComplexTableNavigationPolicy {

    fun decide(
        requestUrl: String?,
        articleBaseUrl: String? = null,
        knownFootnoteIds: Set<String> = emptySet(),
    ): ComplexTableNavigationDecision {
        val trimmed = requestUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return ComplexTableNavigationDecision.Block

        if (trimmed.startsWith("#")) {
            return resolveFragment(
                fragment = decodeFragment(trimmed.substring(1).trim()),
                articleBaseUrl = articleBaseUrl,
                knownFootnoteIds = knownFootnoteIds,
            )
        }

        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower.startsWith("mailto:")) {
            return ComplexTableNavigationDecision.OpenExternalLink(trimmed)
        }
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return ComplexTableNavigationDecision.Block
        }

        val parsed = runCatching { URI(trimmed) }.getOrNull()
            ?: return ComplexTableNavigationDecision.Block
        val host = parsed.host?.lowercase(Locale.ROOT).orEmpty()
        if (host.isEmpty()) return ComplexTableNavigationDecision.Block

        if (host == ComplexTableSandboxDocument.SANDBOX_HOST || host == ComplexTableSandboxDocument.FRAGMENT_HOST) {
            val rawFragment = parsed.rawFragment?.trim().orEmpty()
            val path = parsed.rawPath.orEmpty()
            val query = parsed.rawQuery?.let { "?$it" }.orEmpty()
            val isRootOnly = path.isEmpty() || path == "/"
            if (isRootOnly && query.isEmpty()) {
                return if (rawFragment.isNotEmpty()) {
                    resolveFragment(
                        fragment = decodeFragment(rawFragment),
                        articleBaseUrl = articleBaseUrl,
                        knownFootnoteIds = knownFootnoteIds,
                    )
                } else {
                    ComplexTableNavigationDecision.Block
                }
            }
            if (host == ComplexTableSandboxDocument.FRAGMENT_HOST) {
                return if (rawFragment.isNotEmpty()) {
                    resolveFragment(
                        fragment = decodeFragment(rawFragment),
                        articleBaseUrl = articleBaseUrl,
                        knownFootnoteIds = knownFootnoteIds,
                    )
                } else {
                    ComplexTableNavigationDecision.Block
                }
            }
            val relativeTarget = buildString {
                append(path.removePrefix("/"))
                append(query)
                if (rawFragment.isNotEmpty()) {
                    append('#')
                    append(rawFragment)
                }
            }
            val resolved = resolveAgainstBase(articleBaseUrl, relativeTarget)
                ?: return ComplexTableNavigationDecision.Block
            return ComplexTableNavigationDecision.OpenExternalLink(resolved)
        }

        if (host.endsWith(".invalid")) {
            return ComplexTableNavigationDecision.Block
        }

        val rawFragment = parsed.rawFragment?.trim().orEmpty()
        if (rawFragment.isNotEmpty()) {
            val decodedFragment = decodeFragment(rawFragment)
            if (decodedFragment in knownFootnoteIds) {
                val baseHost = articleBaseUrl?.let {
                    runCatching { URI(it.substringBefore('#')).host?.lowercase(Locale.ROOT) }.getOrNull()
                }
                if (baseHost == null || baseHost == host) {
                    return ComplexTableNavigationDecision.OpenFootnote(decodedFragment)
                }
            }
        }

        return ComplexTableNavigationDecision.OpenExternalLink(trimmed)
    }

    private fun decodeFragment(raw: String): String =
        runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)

    private fun resolveFragment(
        fragment: String,
        articleBaseUrl: String?,
        knownFootnoteIds: Set<String>,
    ): ComplexTableNavigationDecision {
        if (fragment.isEmpty()) return ComplexTableNavigationDecision.Block
        if (fragment in knownFootnoteIds) {
            return ComplexTableNavigationDecision.OpenFootnote(fragment)
        }
        val safeBase = articleBaseUrl?.trim()?.substringBefore('#')
            ?.takeIf { UrlNormalizer.normalize(it) != null }
            ?: return ComplexTableNavigationDecision.Block
        return ComplexTableNavigationDecision.OpenExternalLink("$safeBase#$fragment")
    }

    private fun resolveAgainstBase(baseUrl: String?, relative: String): String? {
        val safeBase = baseUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val hashIndex = relative.indexOf('#')
        val pathPart = if (hashIndex >= 0) relative.substring(0, hashIndex) else relative
        val fragmentPart = if (hashIndex in 0 until relative.lastIndex) relative.substring(hashIndex) else ""
        val resolvedBase = UrlNormalizer.resolveUrl(safeBase, pathPart) ?: return null
        return resolvedBase + fragmentPart
    }
}
