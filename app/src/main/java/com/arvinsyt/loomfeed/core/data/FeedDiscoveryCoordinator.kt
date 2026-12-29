package com.arvinsyt.loomfeed.core.data

import com.arvinsyt.loomfeed.core.feed.FeedParseResult
import com.arvinsyt.loomfeed.core.feed.FeedParser
import com.arvinsyt.loomfeed.core.feed.HtmlFeedLink
import com.arvinsyt.loomfeed.core.feed.HtmlHeadExtractor
import com.arvinsyt.loomfeed.core.feed.ParsedFeed
import com.arvinsyt.loomfeed.core.feed.UrlNormalizer
import com.arvinsyt.loomfeed.core.model.DiscoveredFeedCandidate
import com.arvinsyt.loomfeed.core.model.DispatcherProvider
import com.arvinsyt.loomfeed.core.model.FeedDiscoveryResult
import com.arvinsyt.loomfeed.core.model.FeedErrorCode
import com.arvinsyt.loomfeed.core.model.SubscribeBatchResult
import com.arvinsyt.loomfeed.core.model.SubscribeResult
import com.arvinsyt.loomfeed.core.network.DiscoveryFetchResult
import com.arvinsyt.loomfeed.core.network.DiscoveryFetcher
import com.arvinsyt.loomfeed.core.network.NetworkMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class FeedDiscoveryCoordinator(
    private val localDataSource: FeedLocalDataSource,
    private val discoveryFetcher: DiscoveryFetcher,
    private val feedParser: FeedParser,
    private val syncCoordinator: SyncCoordinator,
    private val networkMonitor: NetworkMonitor,
    private val dispatcherProvider: DispatcherProvider,
    private val concurrencyLimiter: RequestConcurrencyLimiter = RequestConcurrencyLimiter(),
    private val preflightTimeoutMillis: Long = DEFAULT_PREFLIGHT_TIMEOUT_MILLIS,
) {

    private val preflightCache = ConcurrentHashMap<String, PreflightedFeedPayload>()

    suspend fun discoverFeeds(rawInput: String): FeedDiscoveryResult {
        val trimmed = rawInput.trim()
        val httpsOrExplicit = UrlNormalizer.normalizeWithDefaultScheme(trimmed, "https")
            ?: return FeedDiscoveryResult.Failure(FeedErrorCode.INVALID_URL)

        if (!networkMonitor.currentStatus().isOnline) {
            return FeedDiscoveryResult.Failure(FeedErrorCode.OFFLINE)
        }

        val initialFetch = fetchInitialResource(trimmed, httpsOrExplicit)
        val content = when (initialFetch) {
            is DiscoveryFetchResult.Content -> initialFetch
            DiscoveryFetchResult.TooLarge -> {
                return FeedDiscoveryResult.Failure(FeedErrorCode.RESPONSE_TOO_LARGE)
            }
            is DiscoveryFetchResult.HttpError -> {
                return FeedDiscoveryResult.Failure(FeedErrorCode.HTTP_ERROR, "HTTP ${initialFetch.statusCode}")
            }
            is DiscoveryFetchResult.NetworkError -> {
                return FeedDiscoveryResult.Failure(FeedErrorCode.NETWORK_ERROR, initialFetch.message)
            }
        }

        // Step 1: Direct feed sniff (RSS / Atom / JSON Feed)
        val isExplicitHtml = content.contentType == "text/html" || content.contentType == "application/xhtml+xml"
        if (!isExplicitHtml) {
            val directParse = withContext(dispatcherProvider.default) {
                feedParser.parse(
                    bytes = content.bytes,
                    sourceUrl = content.canonicalUrlAfterPermanentRedirects,
                    contentTypeCharset = content.contentTypeCharset,
                )
            }
            if (directParse is FeedParseResult.Success) {
                val parsedFeed = directParse.feed
                val canonicalUrl = UrlNormalizer.normalize(content.canonicalUrlAfterPermanentRedirects)
                    ?: content.canonicalUrlAfterPermanentRedirects
                val webpageBitmapIcon = parsedFeed.siteUrl?.let { siteUrl ->
                    probeWebpageBitmapFavicon(siteUrl)
                }
                val originProbeCache = HashMap<String, Boolean>()
                val faviconUrl = resolveDiscoveryFavicon(
                    webpageBitmapIcon = webpageBitmapIcon,
                    feedIconUrl = parsedFeed.iconUrl,
                    siteOrFeedUrl = parsedFeed.siteUrl ?: canonicalUrl,
                    originProbeCache = originProbeCache,
                )
                val alreadySubscribed = localDataSource.getFeedByCanonicalUrl(canonicalUrl) != null
                cachePreflighted(
                    PreflightedFeedPayload(
                        canonicalUrl = canonicalUrl,
                        parsedFeed = parsedFeed,
                        etag = content.etag,
                        lastModified = content.lastModified,
                    ),
                )
                val candidate = DiscoveredFeedCandidate(
                    canonicalUrl = canonicalUrl,
                    title = parsedFeed.title,
                    siteUrl = parsedFeed.siteUrl,
                    faviconUrl = faviconUrl,
                    isCommentFeed = HtmlHeadExtractor.isCommentFeed(canonicalUrl, parsedFeed.title),
                    isAlreadySubscribed = alreadySubscribed,
                    isPreselected = !alreadySubscribed,
                    isPreflighted = true,
                )
                return FeedDiscoveryResult.Discovered(listOf(candidate))
            }
        }

        // Step 2: HTML <head> <link rel="alternate"> extraction
        val headMeta = withContext(dispatcherProvider.default) {
            HtmlHeadExtractor.extract(
                bytes = content.bytes,
                pageUrl = content.finalUrl,
                contentTypeCharset = content.contentTypeCharset,
            )
        }
        val webpageBitmapIcon = headMeta.bitmapFaviconUrl
        val originProbeCache = HashMap<String, Boolean>()

        val collectedCandidates = if (headMeta.feedLinks.isNotEmpty()) {
            discoverFromHtmlLinks(
                feedLinks = headMeta.feedLinks,
                pageUrl = content.finalUrl,
                webpageBitmapIcon = webpageBitmapIcon,
                originProbeCache = originProbeCache,
            )
        } else {
            // Step 3: Limited common path fallback
            discoverFromCommonPaths(
                pageUrl = content.finalUrl,
                webpageBitmapIcon = webpageBitmapIcon,
                originProbeCache = originProbeCache,
            )
        }

        if (collectedCandidates.isEmpty()) {
            return FeedDiscoveryResult.Failure(FeedErrorCode.NO_FEEDS_FOUND)
        }

        val ordered = applyOrderingAndPreselection(collectedCandidates)
        return FeedDiscoveryResult.Discovered(ordered)
    }

    suspend fun subscribeDiscoveredFeeds(
        candidates: List<DiscoveredFeedCandidate>,
    ): SubscribeBatchResult {
        val subscribed = mutableListOf<SubscribeResult.Subscribed>()
        val alreadySubscribed = mutableListOf<SubscribeResult.AlreadySubscribed>()
        val failures = mutableListOf<SubscribeResult.Failure>()

        for (candidate in candidates) {
            val cached = preflightCache[candidate.canonicalUrl]
            val result = if (cached != null) {
                syncCoordinator.subscribePreflightedFeed(
                    canonicalUrl = cached.canonicalUrl,
                    parsedFeed = cached.parsedFeed,
                    preferredFaviconUrl = candidate.faviconUrl,
                    etag = cached.etag,
                    lastModified = cached.lastModified,
                )
            } else {
                syncCoordinator.subscribeFeed(
                    rawUrl = candidate.canonicalUrl,
                    preferredFaviconUrl = candidate.faviconUrl,
                )
            }

            when (result) {
                is SubscribeResult.Subscribed -> subscribed += result
                is SubscribeResult.AlreadySubscribed -> alreadySubscribed += result
                is SubscribeResult.Failure -> failures += result
            }
        }

        return SubscribeBatchResult(
            subscribed = subscribed,
            alreadySubscribed = alreadySubscribed,
            failures = failures,
        )
    }

    private suspend fun fetchInitialResource(
        trimmedInput: String,
        httpsOrExplicitUrl: String,
    ): DiscoveryFetchResult {
        val firstResult = concurrencyLimiter.withPermit(httpsOrExplicitUrl) {
            discoveryFetcher.fetchResource(httpsOrExplicitUrl)
        }
        if (firstResult !is DiscoveryFetchResult.NetworkError || UrlNormalizer.hasExplicitScheme(trimmedInput)) {
            return firstResult
        }

        val httpFallbackUrl = UrlNormalizer.normalizeWithDefaultScheme(trimmedInput, "http")
            ?: return firstResult
        return concurrencyLimiter.withPermit(httpFallbackUrl) {
            discoveryFetcher.fetchResource(httpFallbackUrl)
        }
    }

    private suspend fun discoverFromHtmlLinks(
        feedLinks: List<HtmlFeedLink>,
        pageUrl: String,
        webpageBitmapIcon: String?,
        originProbeCache: MutableMap<String, Boolean>,
    ): List<DiscoveredFeedCandidate> {
        val nonCommentLinks = feedLinks.filter { !it.isCommentFeed }
        val commentLinks = feedLinks.filter { it.isCommentFeed }

        val toPreflight = nonCommentLinks.take(MAX_PREFLIGHT_CANDIDATES)
        val overflowNonComment = nonCommentLinks.drop(MAX_PREFLIGHT_CANDIDATES)

        val preflightResults = coroutineScope {
            toPreflight.map { link ->
                async { preflightCandidateUrl(link.url, fallbackTitle = link.title) }
            }.awaitAll()
        }

        val seenCanonicalUrls = LinkedHashSet<String>()
        val candidates = mutableListOf<DiscoveredFeedCandidate>()

        for (preflight in preflightResults.filterNotNull()) {
            if (!seenCanonicalUrls.add(preflight.canonicalUrl)) continue
            cachePreflighted(preflight.payload)
            val alreadySubscribed = localDataSource.getFeedByCanonicalUrl(preflight.canonicalUrl) != null
            val faviconUrl = resolveDiscoveryFavicon(
                webpageBitmapIcon = webpageBitmapIcon,
                feedIconUrl = preflight.payload.parsedFeed.iconUrl,
                siteOrFeedUrl = preflight.payload.parsedFeed.siteUrl ?: pageUrl,
                originProbeCache = originProbeCache,
            )
            candidates += DiscoveredFeedCandidate(
                canonicalUrl = preflight.canonicalUrl,
                title = preflight.payload.parsedFeed.title,
                siteUrl = preflight.payload.parsedFeed.siteUrl ?: pageUrl,
                faviconUrl = faviconUrl,
                isCommentFeed = HtmlHeadExtractor.isCommentFeed(
                    preflight.canonicalUrl,
                    preflight.payload.parsedFeed.title,
                ),
                isAlreadySubscribed = alreadySubscribed,
                isPreselected = false,
                isPreflighted = true,
            )
        }

        for (link in overflowNonComment + commentLinks) {
            if (!seenCanonicalUrls.add(link.url)) continue
            val alreadySubscribed = localDataSource.getFeedByCanonicalUrl(link.url) != null
            val faviconUrl = resolveDiscoveryFavicon(
                webpageBitmapIcon = webpageBitmapIcon,
                feedIconUrl = null,
                siteOrFeedUrl = pageUrl,
                originProbeCache = originProbeCache,
            )
            candidates += DiscoveredFeedCandidate(
                canonicalUrl = link.url,
                title = link.title?.takeIf { it.isNotBlank() } ?: fallbackTitleForUrl(link.url),
                siteUrl = pageUrl,
                faviconUrl = faviconUrl,
                isCommentFeed = link.isCommentFeed,
                isAlreadySubscribed = alreadySubscribed,
                isPreselected = false,
                isPreflighted = false,
            )
        }

        return candidates
    }

    private suspend fun discoverFromCommonPaths(
        pageUrl: String,
        webpageBitmapIcon: String?,
        originProbeCache: MutableMap<String, Boolean>,
    ): List<DiscoveredFeedCandidate> {
        val fallbackUrls = HtmlHeadExtractor.buildCommonFallbackUrls(pageUrl)
        if (fallbackUrls.isEmpty()) return emptyList()

        val preflightResults = coroutineScope {
            fallbackUrls.map { url ->
                async { preflightCandidateUrl(url, fallbackTitle = null) }
            }.awaitAll()
        }

        val seenCanonicalUrls = LinkedHashSet<String>()
        val candidates = mutableListOf<DiscoveredFeedCandidate>()
        for (preflight in preflightResults.filterNotNull()) {
            if (!seenCanonicalUrls.add(preflight.canonicalUrl)) continue
            cachePreflighted(preflight.payload)
            val alreadySubscribed = localDataSource.getFeedByCanonicalUrl(preflight.canonicalUrl) != null
            val faviconUrl = resolveDiscoveryFavicon(
                webpageBitmapIcon = webpageBitmapIcon,
                feedIconUrl = preflight.payload.parsedFeed.iconUrl,
                siteOrFeedUrl = preflight.payload.parsedFeed.siteUrl ?: pageUrl,
                originProbeCache = originProbeCache,
            )
            candidates += DiscoveredFeedCandidate(
                canonicalUrl = preflight.canonicalUrl,
                title = preflight.payload.parsedFeed.title,
                siteUrl = preflight.payload.parsedFeed.siteUrl ?: pageUrl,
                faviconUrl = faviconUrl,
                isCommentFeed = HtmlHeadExtractor.isCommentFeed(
                    preflight.canonicalUrl,
                    preflight.payload.parsedFeed.title,
                ),
                isAlreadySubscribed = alreadySubscribed,
                isPreselected = false,
                isPreflighted = true,
            )
        }
        return candidates
    }

    private suspend fun preflightCandidateUrl(
        candidateUrl: String,
        fallbackTitle: String?,
    ): PreflightSuccess? {
        val fetchResult = concurrencyLimiter.withPermit(candidateUrl) {
            discoveryFetcher.fetchResource(
                url = candidateUrl,
                callTimeoutMillis = preflightTimeoutMillis,
            )
        }
        val content = fetchResult as? DiscoveryFetchResult.Content ?: return null
        val canonicalUrl = UrlNormalizer.normalize(content.canonicalUrlAfterPermanentRedirects)
            ?: candidateUrl
        val parseResult = withContext(dispatcherProvider.default) {
            feedParser.parse(
                bytes = content.bytes,
                sourceUrl = canonicalUrl,
                contentTypeCharset = content.contentTypeCharset,
            )
        }
        val parsedFeed = (parseResult as? FeedParseResult.Success)?.feed ?: return null
        val resolvedFeed = if (parsedFeed.title.isBlank() && !fallbackTitle.isNullOrBlank()) {
            parsedFeed.copy(title = fallbackTitle)
        } else {
            parsedFeed
        }
        return PreflightSuccess(
            canonicalUrl = canonicalUrl,
            payload = PreflightedFeedPayload(
                canonicalUrl = canonicalUrl,
                parsedFeed = resolvedFeed,
                etag = content.etag,
                lastModified = content.lastModified,
            ),
        )
    }

    private suspend fun probeWebpageBitmapFavicon(siteUrl: String): String? {
        val result = try {
            concurrencyLimiter.withPermit(siteUrl) {
                discoveryFetcher.fetchResource(
                    url = siteUrl,
                    callTimeoutMillis = DiscoveryFetcher.DEFAULT_FAVICON_PROBE_TIMEOUT_MILLIS,
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            return null
        }
        val content = result as? DiscoveryFetchResult.Content ?: return null
        return withContext(dispatcherProvider.default) {
            HtmlHeadExtractor.extract(
                bytes = content.bytes,
                pageUrl = content.finalUrl,
                contentTypeCharset = content.contentTypeCharset,
            ).bitmapFaviconUrl
        }
    }

    private suspend fun resolveDiscoveryFavicon(
        webpageBitmapIcon: String?,
        feedIconUrl: String?,
        siteOrFeedUrl: String,
        originProbeCache: MutableMap<String, Boolean>,
    ): String? {
        if (webpageBitmapIcon != null) return webpageBitmapIcon
        val usableFeedIcon = feedIconUrl?.takeIf(::isAcceptableBitmapFavicon)
        if (usableFeedIcon != null) return usableFeedIcon

        val originFavicon = UrlNormalizer.originFaviconUrl(siteOrFeedUrl) ?: return null
        val exists = originProbeCache.getOrPut(originFavicon) {
            concurrencyLimiter.withPermit(originFavicon) {
                discoveryFetcher.probeFaviconExists(originFavicon)
            }
        }
        return if (exists) originFavicon else null
    }

    private fun applyOrderingAndPreselection(
        candidates: List<DiscoveredFeedCandidate>,
    ): List<DiscoveredFeedCandidate> {
        val nonComments = candidates.filter { !it.isCommentFeed }
        val comments = candidates.filter { it.isCommentFeed }
        val ordered = nonComments + comments

        val preselectIndex = ordered.indexOfFirst { !it.isCommentFeed && !it.isAlreadySubscribed }
        return ordered.mapIndexed { index, candidate ->
            candidate.copy(isPreselected = index == preselectIndex)
        }
    }

    private fun isAcceptableBitmapFavicon(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        if (lower.startsWith("data:")) return false
        val path = runCatching { URI(url).path?.lowercase(Locale.ROOT).orEmpty() }.getOrDefault("")
        return !path.endsWith(".svg") && !path.endsWith(".svgz")
    }

    private fun fallbackTitleForUrl(url: String): String =
        runCatching { URI(url).host?.takeIf { it.isNotBlank() } }.getOrNull() ?: url

    private fun cachePreflighted(payload: PreflightedFeedPayload) {
        if (preflightCache.size >= MAX_PREFLIGHT_CACHE_ENTRIES) {
            preflightCache.clear()
        }
        preflightCache[payload.canonicalUrl] = payload
    }

    private data class PreflightedFeedPayload(
        val canonicalUrl: String,
        val parsedFeed: ParsedFeed,
        val etag: String?,
        val lastModified: String?,
    )

    private data class PreflightSuccess(
        val canonicalUrl: String,
        val payload: PreflightedFeedPayload,
    )

    companion object {
        const val MAX_PREFLIGHT_CANDIDATES = 5
        const val DEFAULT_PREFLIGHT_TIMEOUT_MILLIS = 8_000L
        private const val MAX_PREFLIGHT_CACHE_ENTRIES = 32
    }
}
