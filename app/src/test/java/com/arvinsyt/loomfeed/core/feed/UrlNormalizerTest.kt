package com.arvinsyt.loomfeed.core.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UrlNormalizerTest {

    @Test
    fun normalize_lowercasesSchemeAndHostAndStripsDefaultPortsAndFragment() {
        assertEquals(
            "http://example.com/feed.xml",
            UrlNormalizer.normalize("  HTTP://Example.COM:80/feed.xml#top  "),
        )
        assertEquals(
            "https://blog.example.org/atom.xml",
            UrlNormalizer.normalize("HTTPS://Blog.Example.ORG:443/atom.xml#section-2"),
        )
    }

    @Test
    fun normalize_preservesNonDefaultPortQueryOrderAndTrailingSlash() {
        assertEquals(
            "https://example.com:8443/rss/?b=2&a=1&b=3",
            UrlNormalizer.normalize("https://EXAMPLE.COM:8443/rss/?b=2&a=1&b=3#ignore"),
        )
        assertEquals(
            "https://example.com/rss",
            UrlNormalizer.normalize("https://example.com/rss"),
        )
        assertEquals(
            "https://example.com/rss/",
            UrlNormalizer.normalize("https://example.com/rss/"),
        )
    }

    @Test
    fun normalize_rejectsBlankAndNonHttpSchemes() {
        assertNull(UrlNormalizer.normalize(""))
        assertNull(UrlNormalizer.normalize("   "))
        assertNull(UrlNormalizer.normalize("javascript:alert(1)"))
        assertNull(UrlNormalizer.normalize("ftp://example.com/feed.xml"))
        assertNull(UrlNormalizer.normalize("not a url"))
    }

    @Test
    fun normalizeUserInput_prependsHttpsForBareHostAndHostWithPort() {
        assertEquals(
            "https://example.com/feed.xml",
            UrlNormalizer.normalizeUserInput("Example.COM/feed.xml#hash"),
        )
        assertEquals(
            "https://localhost:8080/rss.xml",
            UrlNormalizer.normalizeUserInput("localhost:8080/rss.xml"),
        )
        assertEquals(
            "https://example.com:8443/atom.xml",
            UrlNormalizer.normalizeUserInput("Example.COM:8443/atom.xml"),
        )
        assertEquals(
            "http://localhost:8080/rss.xml",
            UrlNormalizer.normalizeUserInput("http://LOCALHOST:8080/rss.xml"),
        )
        assertNull(UrlNormalizer.normalizeUserInput("javascript:alert(1)"))
    }

    @Test
    fun resolveUrl_resolvesRelativeLinksAgainstXmlBaseAndNormalizes() {
        assertEquals(
            "https://example.com/blog/posts/hello.html",
            UrlNormalizer.resolveUrl("https://example.com/blog/feed.xml", "posts/hello.html#comments"),
        )
        assertEquals(
            "https://cdn.example.com/img/cover.png",
            UrlNormalizer.resolveUrl("https://example.com/blog/feed.xml", "//cdn.example.com/img/cover.png"),
        )
        assertNull(
            UrlNormalizer.resolveUrl("https://example.com/blog/feed.xml", "javascript:void(0)"),
        )
    }

    @Test
    fun schemeAndOriginHelpers_detectBareDomainSupportHttpFallbackAndBuildOriginFavicon() {
        assertEquals(false, UrlNormalizer.hasExplicitScheme("example.com/blog"))
        assertEquals(false, UrlNormalizer.hasExplicitScheme("localhost:8080/feed"))
        assertEquals(true, UrlNormalizer.hasExplicitScheme("https://example.com"))
        assertEquals(true, UrlNormalizer.hasExplicitScheme("http://example.com"))

        assertEquals(
            "http://example.com/blog",
            UrlNormalizer.normalizeWithDefaultScheme("Example.COM/blog#top", "http"),
        )
        assertEquals(
            "https://example.com/blog",
            UrlNormalizer.normalizeWithDefaultScheme("https://example.com/blog", "http"),
        )
        assertEquals(
            "https://example.com/favicon.ico",
            UrlNormalizer.originFaviconUrl("https://example.com:443/blog/post-1"),
        )
        assertEquals(
            "http://localhost:8080/favicon.ico",
            UrlNormalizer.originFaviconUrl("http://localhost:8080/rss.xml"),
        )
    }
}
