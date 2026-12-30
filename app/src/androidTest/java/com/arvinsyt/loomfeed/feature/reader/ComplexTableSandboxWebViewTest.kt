package com.arvinsyt.loomfeed.feature.reader

import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ComplexTableSandboxWebViewTest {

    @Test
    fun configureSandboxedTableWebView_enforcesDefenseInDepthSettings() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext

        instrumentation.runOnMainSync {
            val webView = WebView(context)
            try {
                configureSandboxedTableWebView(webView)
                val settings = webView.settings

                assertFalse(settings.javaScriptEnabled)
                assertFalse(settings.allowFileAccess)
                assertFalse(settings.allowContentAccess)
                assertFalse(settings.domStorageEnabled)
                assertFalse(settings.javaScriptCanOpenWindowsAutomatically)
                assertFalse(settings.loadsImagesAutomatically)
                assertTrue(settings.blockNetworkLoads)
                assertTrue(settings.blockNetworkImage)
                assertEquals(WebSettings.MIXED_CONTENT_NEVER_ALLOW, settings.mixedContentMode)
                assertEquals(WebSettings.LOAD_NO_CACHE, settings.cacheMode)
            } finally {
                webView.destroy()
            }
        }
    }

    @Test
    fun sandboxWebViewClient_interceptsAllNavigationsAndBlocksSubresourceNetworkLoads() {
        val openedLinks = mutableListOf<String>()
        val openedFootnotes = mutableListOf<String>()
        val client = ComplexTableSandboxWebViewClient(
            articleBaseUrlProvider = { "https://journal.example.com/posts/27" },
            knownFootnoteIdsProvider = { setOf("fn:1") },
            onOpenLink = { openedLinks += it },
            onOpenFootnote = { openedFootnotes += it },
        )

        // Safe external link is intercepted (returns true so WebView never navigates) and delegated
        assertTrue(client.shouldOverrideUrlLoading(null, fakeRequest("https://example.com/spec")))
        assertEquals(listOf("https://example.com/spec"), openedLinks)

        // Dangerous schemes are blocked and never delegated
        assertTrue(client.shouldOverrideUrlLoading(null, fakeRequest("javascript:alert(1)")))
        assertTrue(client.shouldOverrideUrlLoading(null, fakeRequest("file:///etc/passwd")))
        assertTrue(client.shouldOverrideUrlLoading(null, fakeRequest("content://com.example/secret")))
        assertEquals(listOf("https://example.com/spec"), openedLinks)

        // Sandbox footnote fragment delegates to footnote preview
        assertTrue(
            client.shouldOverrideUrlLoading(
                null,
                fakeRequest("${ComplexTableSandboxDocument.SANDBOX_BASE_URL}#fn:1"),
            ),
        )
        assertEquals(listOf("fn:1"), openedFootnotes)

        // Subresource requests are rejected with synthetic 403 empty response
        val blockedResponse = client.shouldInterceptRequest(
            null,
            fakeRequest("https://tracker.example.com/pixel.png"),
        )
        assertEquals(403, blockedResponse.statusCode)
        assertEquals(0, blockedResponse.data.readBytes().size)
    }

    private fun fakeRequest(rawUrl: String): WebResourceRequest = object : WebResourceRequest {
        override fun getUrl(): Uri = rawUrl.toUri()
        override fun isForMainFrame(): Boolean = true
        override fun isRedirect(): Boolean = false
        override fun hasGesture(): Boolean = true
        override fun getMethod(): String = "GET"
        override fun getRequestHeaders(): MutableMap<String, String> = mutableMapOf()
    }
}
