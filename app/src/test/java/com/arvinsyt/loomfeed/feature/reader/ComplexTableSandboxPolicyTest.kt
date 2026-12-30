package com.arvinsyt.loomfeed.feature.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComplexTableSandboxPolicyTest {

    private val lightPalette = ComplexTableThemePalette(
        isDark = false,
        surfaceHex = "#FBF9F5",
        surfaceContainerLowHex = "#F4F0E9",
        surfaceContainerHighHex = "#E7E1D7",
        onSurfaceHex = "#1C1B18",
        outlineVariantHex = "#CFC8BC",
        primaryHex = "#3A5A78",
    )

    private val darkPalette = ComplexTableThemePalette(
        isDark = true,
        surfaceHex = "#000000",
        surfaceContainerLowHex = "#111110",
        surfaceContainerHighHex = "#22221F",
        onSurfaceHex = "#ECE9E2",
        outlineVariantHex = "#3E3C37",
        primaryHex = "#A3C9EB",
    )

    @Test
    fun buildHtml_injectsStrictCspThemeCssAndStripsUnsafeTagsAndHandlers() {
        val rawTableHtml = """
            <table>
              <thead>
                <tr><th colspan="2" onclick="alert(1)">指标汇总</th></tr>
              </thead>
              <tbody>
                <tr>
                  <td><a href="https://example.com/docs" onclick="evil()">文档</a><script>alert('xss')</script></td>
                  <td><img src="https://tracker.example.com/pixel.gif" /><a href="javascript:alert(2)">危险链</a></td>
                </tr>
              </tbody>
            </table>
        """.trimIndent()

        val lightDoc = ComplexTableSandboxDocument.buildHtml(
            rawTableHtml = rawTableHtml,
            palette = lightPalette,
            baseUrl = "https://example.com/posts/1",
        )

        assertTrue(lightDoc.contains("Content-Security-Policy"))
        assertTrue(lightDoc.contains("default-src 'none'"))
        assertTrue(lightDoc.contains("script-src 'none'"))
        assertTrue(lightDoc.contains("img-src 'none'"))
        assertTrue(lightDoc.contains("connect-src 'none'"))
        assertTrue(lightDoc.contains("color-scheme: light"))
        assertTrue(lightDoc.contains("#FBF9F5"))
        assertTrue(lightDoc.contains("colspan=\"2\""))
        assertTrue(lightDoc.contains("https://example.com/docs"))
        assertFalse(lightDoc.contains("<script", ignoreCase = true))
        assertFalse(lightDoc.contains("onclick", ignoreCase = true))
        assertFalse(lightDoc.contains("javascript:", ignoreCase = true))
        assertFalse(lightDoc.contains("<img", ignoreCase = true))

        val darkDoc = ComplexTableSandboxDocument.buildHtml(
            rawTableHtml = rawTableHtml,
            palette = darkPalette,
            baseUrl = "https://example.com/posts/1",
        )
        assertTrue(darkDoc.contains("color-scheme: dark"))
        assertTrue(darkDoc.contains("#000000"))
        assertTrue(darkDoc.contains("#A3C9EB"))
    }

    @Test
    fun decideNavigation_delegatesSafeExternalLinksAndBlocksDangerousSchemes() {
        assertEquals(
            ComplexTableNavigationDecision.OpenExternalLink("https://example.com/report?id=7"),
            ComplexTableNavigationPolicy.decide(
                requestUrl = "https://example.com/report?id=7",
                articleBaseUrl = "https://journal.example.com/post/1",
            ),
        )
        assertEquals(
            ComplexTableNavigationDecision.OpenExternalLink("http://legacy.example.com/a"),
            ComplexTableNavigationPolicy.decide(
                requestUrl = "http://legacy.example.com/a",
                articleBaseUrl = null,
            ),
        )
        assertEquals(
            ComplexTableNavigationDecision.OpenExternalLink("mailto:editor@example.com"),
            ComplexTableNavigationPolicy.decide(
                requestUrl = "mailto:editor@example.com",
                articleBaseUrl = null,
            ),
        )

        val blockedUrls = listOf(
            null,
            "",
            "   ",
            "javascript:alert(1)",
            "file:///etc/passwd",
            "content://com.example.provider/secret",
            "data:text/html,<script>alert(1)</script>",
            "intent://scan/#Intent;scheme=zxing;end",
            "about:blank",
        )
        for (url in blockedUrls) {
            assertEquals(
                "Expected blocked for $url",
                ComplexTableNavigationDecision.Block,
                ComplexTableNavigationPolicy.decide(requestUrl = url, articleBaseUrl = "https://example.com/post"),
            )
        }
    }

    @Test
    fun decideNavigation_resolvesSandboxRelativePathsAndFootnoteFragmentsWithSameHostTolerance() {
        // Bare or sandbox-resolved footnote fragment opens footnote
        assertEquals(
            ComplexTableNavigationDecision.OpenFootnote("fn:2"),
            ComplexTableNavigationPolicy.decide(
                requestUrl = "${ComplexTableSandboxDocument.SANDBOX_BASE_URL}#fn:2",
                articleBaseUrl = "https://example.com/posts/1",
                knownFootnoteIds = setOf("fn:2"),
            ),
        )
        assertEquals(
            ComplexTableNavigationDecision.OpenFootnote("fn:2"),
            ComplexTableNavigationPolicy.decide(
                requestUrl = "#fn:2",
                articleBaseUrl = null,
                knownFootnoteIds = setOf("fn:2"),
            ),
        )
        // Same-host fragment sanitized against feed.xml instead of canonicalLink still opens footnote
        assertEquals(
            ComplexTableNavigationDecision.OpenFootnote("fn:3"),
            ComplexTableNavigationPolicy.decide(
                requestUrl = "https://example.com/feed.xml#fn:3",
                articleBaseUrl = "https://example.com/posts/deep-dive",
                knownFootnoteIds = setOf("fn:3"),
            ),
        )
        // Relative path resolved by WebView onto sandbox origin re-resolves against articleBaseUrl
        assertEquals(
            ComplexTableNavigationDecision.OpenExternalLink("https://example.com/posts/appendix"),
            ComplexTableNavigationPolicy.decide(
                requestUrl = "${ComplexTableSandboxDocument.SANDBOX_BASE_URL}appendix",
                articleBaseUrl = "https://example.com/posts/1",
            ),
        )
        // Unknown sandbox fragment without articleBaseUrl is blocked (never leaked to external browser)
        assertEquals(
            ComplexTableNavigationDecision.Block,
            ComplexTableNavigationPolicy.decide(
                requestUrl = "${ComplexTableSandboxDocument.SANDBOX_BASE_URL}#top",
                articleBaseUrl = null,
            ),
        )
    }

    @Test
    fun buildHtml_rewritesAsciiAndNonAsciiFragmentAnchorsToSyntheticOriginForWebViewInterception() {
        val rawTableHtml = """
            <table>
              <tr><td><a href="#fn:1">1</a></td><td><a href="#注1">注1</a></td></tr>
            </table>
        """.trimIndent()

        val doc = ComplexTableSandboxDocument.buildHtml(
            rawTableHtml = rawTableHtml,
            palette = lightPalette,
            baseUrl = null,
        )

        assertTrue(doc.contains("https://${ComplexTableSandboxDocument.FRAGMENT_HOST}/#fn%3A1"))
        assertTrue(doc.contains("https://${ComplexTableSandboxDocument.FRAGMENT_HOST}/#%E6%B3%A81"))

        assertEquals(
            ComplexTableNavigationDecision.OpenFootnote("fn:1"),
            ComplexTableNavigationPolicy.decide(
                requestUrl = "https://${ComplexTableSandboxDocument.FRAGMENT_HOST}/#fn%3A1",
                knownFootnoteIds = setOf("fn:1", "注1"),
            ),
        )
        assertEquals(
            ComplexTableNavigationDecision.OpenFootnote("注1"),
            ComplexTableNavigationPolicy.decide(
                requestUrl = "https://${ComplexTableSandboxDocument.FRAGMENT_HOST}/#%E6%B3%A81",
                knownFootnoteIds = setOf("fn:1", "注1"),
            ),
        )
    }
}
