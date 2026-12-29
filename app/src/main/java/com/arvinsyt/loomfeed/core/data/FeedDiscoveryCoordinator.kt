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
    private val unpreflightedFaviconPlans = ConcurrentHashMap<String, UnpreflightedFaviconPlan>()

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

        // Step 1: Direct feed probe (RSS / Atom / JSON Feed)
        if (!content.isHtml) {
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
                val faviconResolver = DiscoveryFaviconResolver(webpageBitmapIcon)
                val faviconUrl = faviconResolver.resolve(
                    feedIconUrl = parsedFeed.iconUrl,
                    siteOrFeedUrl = parsedFeed.siteUrl ?: canonicalUrl,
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
                    faviconUrl = faviconUrl,
                    isCommentFeed = HtmlHeadExtractor.isCommentFeed(canonicalUrl, parsedFeed.title),
                    isAlreadySubscribed = alreadySubscribed,
                    isPreselected = !alreadySubscribed,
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
        val faviconResolver = DiscoveryFaviconResolver(headMeta.bitmapFaviconUrl)

        var collectedCandidates = if (headMeta.feedLinks.isNotEmpty()) {
            discoverFromHtmlLinks(
                feedLinks = headMeta.feedLinks,
                pageUrl = content.finalUrl,
                faviconResolver = faviconResolver,
            )
        } else {
            emptyList()
        }

        // Step 3: Limited common path fallback when <head> yielded no valid candidates
        if (collectedCandidates.isEmpty()) {
            collectedCandidates = discoverFromCommonPaths(
                pageUrl = content.finalUrl,
                faviconResolver = faviconResolver,
            )
        }

        if (collectedCandidates.isEmpty()) {
            return FeedDiscoveryResult.Failure(FeedErrorCode.NO_FEEDS_FOUND)
        }

        return FeedDiscoveryResult.Discovered(applyOrderingAndPreselection(collectedCandidates))
    }

    suspend fun subscribeDiscoveredFeeds(
        candidates: List<DiscoveredFeedCandidate>,
        folderId: Long? = null,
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
                    folderId = folderId,
                    preferredFaviconUrl = candidate.faviconUrl,
                    etag = cached.etag,
                    lastModified = cached.lastModified,
                )
            } else {
                val faviconPlan = unpreflightedFaviconPlans[candidate.canonicalUrl]
                syncCoordinator.subscribeFeed(
                    rawUrl = candidate.canonicalUrl,
                    folderId = folderId,
                    preferredFaviconUrl = faviconPlan?.webpageBitmapIcon,
                    fallbackFaviconUrl = faviconPlan?.originFaviconUrl ?: candidate.faviconUrl,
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
        faviconResolver: DiscoveryFaviconResolver,
    ): List<DiscoveredFeedCandidate> {
        val nonCommentLinks = feedLinks.filter { !it.isCommentFeed }
        val commentLinks = feedLinks.filter { it.isCommentFeed }

        val toPreflight = nonCommentLinks.take(MAX_PREFLIGHT_CANDIDATES)
        val overflowNonComment = nonCommentLinks.drop(MAX_PREFLIGHT_CANDIDATES)

        val seenCanonicalUrls = LinkedHashSet<String>()
        val candidates = collectPreflightedCandidates(
            targets = toPreflight.map { it.url to it.title },
            pageUrl = pageUrl,
            faviconResolver = faviconResolver,
            seenCanonicalUrls = seenCanonicalUrls,
        ).toMutableList()

        for (link in overflowNonComment + commentLinks) {
            if (!seenCanonicalUrls.add(link.url)) continue
            val alreadySubscribed = localDataSource.getFeedByCanonicalUrl(link.url) != null
            val originFavicon = if (faviconResolver.webpageBitmapIcon == null) {
                faviconResolver.resolveOriginFavicon(pageUrl)
            } else {
                null
            }
            cacheUnpreflightedFaviconPlan(
                url = link.url,
                plan = UnpreflightedFaviconPlan(
                    webpageBitmapIcon = faviconResolver.webpageBitmapIcon,
                    originFaviconUrl = originFavicon,
                ),
            )
            candidates += DiscoveredFeedCandidate(
                canonicalUrl = link.url,
                title = link.title?.takeIf { it.isNotBlank() } ?: fallbackTitleForUrl(link.url),
                faviconUrl = faviconResolver.webpageBitmapIcon ?: originFavicon,
                isCommentFeed = link.isCommentFeed,
                isAlreadySubscribed = alreadySubscribed,
                isPreselected = false,
            )
        }

        return candidates
    }

    private suspend fun discoverFromCommonPaths(
        pageUrl: String,
        faviconResolver: DiscoveryFaviconResolver,
    ): List<DiscoveredFeedCandidate> {
        val fallbackUrls = HtmlHeadExtractor.buildCommonFallbackUrls(pageUrl)
        if (fallbackUrls.isEmpty()) return emptyList()
        return collectPreflightedCandidates(
            targets = fallbackUrls.map { it to null },
            pageUrl = pageUrl,
            faviconResolver = faviconResolver,
            seenCanonicalUrls = LinkedHashSet(),
        )
    }

    private suspend fun collectPreflightedCandidates(
        targets: List<Pair<String, String?>>,
        pageUrl: String,
        faviconResolver: DiscoveryFaviconResolver,
        seenCanonicalUrls: MutableSet<String>,
    ): List<DiscoveredFeedCandidate> {
        val payloads = coroutineScope {
            targets.map { (url, fallbackTitle) ->
                async { preflightCandidateUrl(url, fallbackTitle) }
            }.awaitAll()
        }

        val candidates = mutableListOf<DiscoveredFeedCandidate>()
        for (payload in payloads.filterNotNull()) {
            if (!seenCanonicalUrls.add(payload.canonicalUrl)) continue
            cachePreflighted(payload)
            val alreadySubscribed = localDataSource.getFeedByCanonicalUrl(payload.canonicalUrl) != null
            val faviconUrl = faviconResolver.resolve(
                feedIconUrl = payload.parsedFeed.iconUrl,
                siteOrFeedUrl = payload.parsedFeed.siteUrl ?: pageUrl,
            )
            candidates += DiscoveredFeedCandidate(
                canonicalUrl = payload.canonicalUrl,
                title = payload.parsedFeed.title,
                faviconUrl = faviconUrl,
                isCommentFeed = HtmlHeadExtractor.isCommentFeed(
                    payload.canonicalUrl,
                    payload.parsedFeed.title,
                ),
                isAlreadySubscribed = alreadySubscribed,
                isPreselected = false,
            )
        }
        return candidates
    }

    private suspend fun preflightCandidateUrl(
        candidateUrl: String,
        fallbackTitle: String?,
    ): PreflightedFeedPayload? {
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
        return PreflightedFeedPayload(
            canonicalUrl = canonicalUrl,
            parsedFeed = resolvedFeed,
            etag = content.etag,
            lastModified = content.lastModified,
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

    private fun fallbackTitleForUrl(url: String): String =
        runCatching { URI(url).host?.takeIf { it.isNotBlank() } }.getOrNull() ?: url

    private fun cachePreflighted(payload: PreflightedFeedPayload) {
        if (preflightCache.size >= MAX_PREFLIGHT_CACHE_ENTRIES) {
            preflightCache.clear()
        }
        preflightCache[payload.canonicalUrl] = payload
    }

    private fun cacheUnpreflightedFaviconPlan(url: String, plan: UnpreflightedFaviconPlan) {
        if (unpreflightedFaviconPlans.size >= MAX_PREFLIGHT_CACHE_ENTRIES) {
            unpreflightedFaviconPlans.clear()
        }
        unpreflightedFaviconPlans[url] = plan
    }

    private inner class DiscoveryFaviconResolver(
        val webpageBitmapIcon: String?,
    ) {
        private val originProbeCache = HashMap<String, Boolean>()

        suspend fun resolve(feedIconUrl: String?, siteOrFeedUrl: String): String? {
            if (webpageBitmapIcon != null) return webpageBitmapIcon
            if (feedIconUrl != null) return feedIconUrl
            return resolveOriginFavicon(siteOrFeedUrl)
        }

        suspend fun resolveOriginFavicon(siteOrFeedUrl: String): String? {
            val originFavicon = UrlNormalizer.originFaviconUrl(siteOrFeedUrl) ?: return null
            val exists = originProbeCache.getOrPut(originFavicon) {
                concurrencyLimiter.withPermit(originFavicon) {
                    discoveryFetcher.probeFaviconExists(originFavicon)
                }
            }
            return if (exists) originFavicon else null
        }
    }

    private data class PreflightedFeedPayload(
        val canonicalUrl: String,
        val parsedFeed: ParsedFeed,
        val etag: String?,
        val lastModified: String?,
    )

    private data class UnpreflightedFaviconPlan(
        val webpageBitmapIcon: String?,
        val originFaviconUrl: String?,
    )

    companion object {
        private const val MAX_PREFLIGHT_CANDIDATES = 5
        const val DEFAULT_PREFLIGHT_TIMEOUT_MILLIS = 8_000L
        private const val MAX_PREFLIGHT_CACHE_ENTRIES = 32
    }
}
