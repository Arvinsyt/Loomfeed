package com.arvinsyt.loomfeed.core.data

import com.arvinsyt.loomfeed.core.feed.ArticleContentSanitizer
import com.arvinsyt.loomfeed.core.feed.ArticleFingerprint
import com.arvinsyt.loomfeed.core.feed.FeedParseResult
import com.arvinsyt.loomfeed.core.feed.FeedParser
import com.arvinsyt.loomfeed.core.feed.ParsedArticle
import com.arvinsyt.loomfeed.core.feed.UrlNormalizer
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.Clock
import com.arvinsyt.loomfeed.core.model.DispatcherProvider
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedErrorCode
import com.arvinsyt.loomfeed.core.model.FeedStatus
import com.arvinsyt.loomfeed.core.model.SubscribeResult
import com.arvinsyt.loomfeed.core.model.SyncBatchResult
import com.arvinsyt.loomfeed.core.model.SyncSingleResult
import com.arvinsyt.loomfeed.core.network.FeedFetchResult
import com.arvinsyt.loomfeed.core.network.FeedFetcher
import com.arvinsyt.loomfeed.core.network.NetworkMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class SyncCoordinator(
    private val localDataSource: FeedLocalDataSource,
    private val feedFetcher: FeedFetcher,
    private val feedParser: FeedParser,
    private val networkMonitor: NetworkMonitor,
    private val clock: Clock,
    private val dispatcherProvider: DispatcherProvider,
    maxConcurrentRequests: Int = DEFAULT_MAX_CONCURRENT_REQUESTS,
    private val maxConcurrentPerHost: Int = DEFAULT_MAX_CONCURRENT_PER_HOST,
) {

    private val globalSemaphore = Semaphore(maxConcurrentRequests)
    private val hostSemaphores = ConcurrentHashMap<String, Semaphore>()

    private val inFlightMutex = Mutex()
    private val inFlightJobs = mutableMapOf<Long, CompletableDeferred<SyncSingleResult>>()
    private val _inFlightFeedIds = MutableStateFlow<Set<Long>>(emptySet())
    val inFlightFeedIds: StateFlow<Set<Long>> = _inFlightFeedIds.asStateFlow()

    suspend fun subscribeFeed(rawUrl: String): SubscribeResult {
        val normalizedInput = UrlNormalizer.normalizeUserInput(rawUrl)
            ?: return SubscribeResult.Failure(FeedErrorCode.INVALID_URL)

        localDataSource.getFeedByCanonicalUrl(normalizedInput)?.let { existing ->
            return SubscribeResult.AlreadySubscribed(existing)
        }

        if (!networkMonitor.currentStatus().isOnline) {
            return SubscribeResult.Failure(FeedErrorCode.OFFLINE)
        }

        val fetchResult = withConcurrencyPermit(normalizedInput) {
            feedFetcher.fetch(normalizedInput)
        }

        val success = when (fetchResult) {
            is FeedFetchResult.Success -> fetchResult
            is FeedFetchResult.NotModified -> {
                return SubscribeResult.Failure(FeedErrorCode.HTTP_ERROR, "HTTP 304")
            }
            is FeedFetchResult.HttpError -> {
                return SubscribeResult.Failure(FeedErrorCode.HTTP_ERROR, "HTTP ${fetchResult.statusCode}")
            }
            is FeedFetchResult.NetworkError -> {
                return SubscribeResult.Failure(FeedErrorCode.NETWORK_ERROR, fetchResult.message)
            }
            FeedFetchResult.TooLarge -> {
                return SubscribeResult.Failure(FeedErrorCode.RESPONSE_TOO_LARGE)
            }
        }

        val finalCanonicalUrl = UrlNormalizer.normalize(success.canonicalUrlAfterPermanentRedirects)
            ?: normalizedInput

        localDataSource.getFeedByCanonicalUrl(finalCanonicalUrl)?.let { existing ->
            return SubscribeResult.AlreadySubscribed(existing)
        }

        val parsed = withContext(dispatcherProvider.default) {
            feedParser.parse(
                bytes = success.bytes,
                sourceUrl = finalCanonicalUrl,
                contentTypeCharset = success.contentTypeCharset,
            )
        }

        val parsedFeed = when (parsed) {
            is FeedParseResult.Success -> parsed.feed
            is FeedParseResult.Failure -> {
                return SubscribeResult.Failure(FeedErrorCode.PARSE_ERROR, parsed.reason)
            }
        }

        val now = clock.now().toEpochMilli()
        val preparedCandidates = withContext(dispatcherProvider.default) {
            prepareUniqueBatch(parsedFeed.entries, fallbackBaseUrl = finalCanonicalUrl)
        }

        return localDataSource.inTransaction {
            localDataSource.getFeedByCanonicalUrl(finalCanonicalUrl)?.let { existing ->
                return@inTransaction SubscribeResult.AlreadySubscribed(existing)
            }

            val newFeed = Feed(
                canonicalUrl = finalCanonicalUrl,
                siteUrl = parsedFeed.siteUrl,
                remoteTitle = parsedFeed.title,
                faviconUrl = parsedFeed.iconUrl,
                etag = success.etag,
                lastModified = success.lastModified,
                status = FeedStatus.HEALTHY,
                consecutiveFailures = 0,
                lastSyncedAtEpochMillis = now,
                lastSuccessSyncAtEpochMillis = now,
                createdAtEpochMillis = now,
            )
            val feedId = localDataSource.insertFeed(newFeed)
            val persistedFeed = newFeed.copy(id = feedId)

            val articles = preparedCandidates.map { candidate ->
                candidate.toNewArticle(feedId = feedId, fetchedAtEpochMillis = now)
            }
            localDataSource.insertArticles(articles)

            SubscribeResult.Subscribed(
                feed = persistedFeed,
                insertedArticleCount = articles.size,
            )
        }
    }

    suspend fun syncAllFeeds(): SyncBatchResult {
        if (!networkMonitor.currentStatus().isOnline) {
            return SyncBatchResult.Offline
        }

        val feeds = localDataSource.getAllFeeds()
        if (feeds.isEmpty()) {
            return SyncBatchResult.Completed(
                syncedFeedCount = 0,
                failedFeedCount = 0,
                insertedArticleCount = 0,
            )
        }

        val results = coroutineScope {
            feeds.map { feed ->
                async { syncFeed(feed.id) }
            }.awaitAll()
        }

        if (results.all { it is SyncSingleResult.Offline }) {
            return SyncBatchResult.Offline
        }

        var syncedCount = 0
        var failedCount = 0
        var insertedCount = 0
        for (result in results) {
            when (result) {
                is SyncSingleResult.Updated -> {
                    syncedCount++
                    insertedCount += result.insertedCount
                }
                is SyncSingleResult.NotModified -> syncedCount++
                is SyncSingleResult.Failed -> failedCount++
                is SyncSingleResult.Offline,
                is SyncSingleResult.NotFound,
                -> Unit
            }
        }

        return SyncBatchResult.Completed(
            syncedFeedCount = syncedCount,
            failedFeedCount = failedCount,
            insertedArticleCount = insertedCount,
        )
    }

    suspend fun syncFeed(feedId: Long): SyncSingleResult {
        if (!networkMonitor.currentStatus().isOnline) {
            return SyncSingleResult.Offline(feedId)
        }

        var existingDeferred: CompletableDeferred<SyncSingleResult>? = null
        var ownedDeferred: CompletableDeferred<SyncSingleResult>? = null

        inFlightMutex.withLock {
            val active = inFlightJobs[feedId]
            if (active != null) {
                existingDeferred = active
            } else {
                val created = CompletableDeferred<SyncSingleResult>()
                inFlightJobs[feedId] = created
                _inFlightFeedIds.value = inFlightJobs.keys.toSet()
                ownedDeferred = created
            }
        }

        existingDeferred?.let { return it.await() }

        val deferred = checkNotNull(ownedDeferred)
        try {
            val outcome = executeSingleFeedSync(feedId)
            deferred.complete(outcome)
            return outcome
        } catch (ce: CancellationException) {
            deferred.cancel(ce)
            throw ce
        } catch (t: Throwable) {
            val fallback = SyncSingleResult.Failed(
                feedId = feedId,
                code = FeedErrorCode.NETWORK_ERROR,
                detail = t.message,
            )
            deferred.complete(fallback)
            return fallback
        } finally {
            withContext(NonCancellable) {
                inFlightMutex.withLock {
                    if (inFlightJobs[feedId] === deferred) {
                        inFlightJobs.remove(feedId)
                        _inFlightFeedIds.value = inFlightJobs.keys.toSet()
                    }
                }
            }
        }
    }

    private suspend fun executeSingleFeedSync(feedId: Long): SyncSingleResult {
        val feed = localDataSource.getFeedById(feedId) ?: return SyncSingleResult.NotFound(feedId)
        if (!networkMonitor.currentStatus().isOnline) {
            return SyncSingleResult.Offline(feedId)
        }

        val fetchResult = withConcurrencyPermit(feed.canonicalUrl) {
            feedFetcher.fetch(
                url = feed.canonicalUrl,
                etag = feed.etag,
                lastModified = feed.lastModified,
            )
        }

        val now = clock.now().toEpochMilli()
        return when (fetchResult) {
            is FeedFetchResult.NotModified -> {
                val finalCanonicalUrl = UrlNormalizer.normalize(fetchResult.canonicalUrlAfterPermanentRedirects)
                    ?: feed.canonicalUrl
                val collision = findRedirectCollision(feed, finalCanonicalUrl)
                if (collision != null) {
                    recordFailure(
                        feed = feed,
                        code = FeedErrorCode.REDIRECT_COLLISION,
                        summary = "Redirect collision with feed #${collision.id}",
                        detail = finalCanonicalUrl,
                        syncedAtEpochMillis = now,
                    )
                    SyncSingleResult.Failed(feedId, FeedErrorCode.REDIRECT_COLLISION, finalCanonicalUrl)
                } else {
                    localDataSource.updateFeed(
                        feed.copy(
                            canonicalUrl = finalCanonicalUrl,
                            etag = fetchResult.etag,
                            lastModified = fetchResult.lastModified,
                            status = FeedStatus.HEALTHY,
                            consecutiveFailures = 0,
                            lastErrorCode = null,
                            lastErrorSummary = null,
                            lastErrorDetail = null,
                            lastSyncedAtEpochMillis = now,
                            lastSuccessSyncAtEpochMillis = now,
                        ),
                    )
                    SyncSingleResult.NotModified(feedId)
                }
            }

            is FeedFetchResult.HttpError -> {
                recordFailure(
                    feed = feed,
                    code = FeedErrorCode.HTTP_ERROR,
                    summary = "HTTP ${fetchResult.statusCode}",
                    detail = fetchResult.message,
                    syncedAtEpochMillis = now,
                )
                SyncSingleResult.Failed(feedId, FeedErrorCode.HTTP_ERROR, "HTTP ${fetchResult.statusCode}")
            }

            is FeedFetchResult.NetworkError -> {
                if (!networkMonitor.currentStatus().isOnline) {
                    return SyncSingleResult.Offline(feedId)
                }
                recordFailure(
                    feed = feed,
                    code = FeedErrorCode.NETWORK_ERROR,
                    summary = fetchResult.message,
                    detail = fetchResult.message,
                    syncedAtEpochMillis = now,
                )
                SyncSingleResult.Failed(feedId, FeedErrorCode.NETWORK_ERROR, fetchResult.message)
            }

            FeedFetchResult.TooLarge -> {
                recordFailure(
                    feed = feed,
                    code = FeedErrorCode.RESPONSE_TOO_LARGE,
                    summary = "Feed exceeds 5 MB limit",
                    detail = null,
                    syncedAtEpochMillis = now,
                )
                SyncSingleResult.Failed(feedId, FeedErrorCode.RESPONSE_TOO_LARGE)
            }

            is FeedFetchResult.Success -> {
                val finalCanonicalUrl = UrlNormalizer.normalize(fetchResult.canonicalUrlAfterPermanentRedirects)
                    ?: feed.canonicalUrl
                val collision = findRedirectCollision(feed, finalCanonicalUrl)
                if (collision != null) {
                    recordFailure(
                        feed = feed,
                        code = FeedErrorCode.REDIRECT_COLLISION,
                        summary = "Redirect collision with feed #${collision.id}",
                        detail = finalCanonicalUrl,
                        syncedAtEpochMillis = now,
                    )
                    return SyncSingleResult.Failed(feedId, FeedErrorCode.REDIRECT_COLLISION, finalCanonicalUrl)
                }

                val parsed = withContext(dispatcherProvider.default) {
                    feedParser.parse(
                        bytes = fetchResult.bytes,
                        sourceUrl = finalCanonicalUrl,
                        contentTypeCharset = fetchResult.contentTypeCharset,
                    )
                }

                val parsedFeed = when (parsed) {
                    is FeedParseResult.Success -> parsed.feed
                    is FeedParseResult.Failure -> {
                        recordFailure(
                            feed = feed,
                            code = FeedErrorCode.PARSE_ERROR,
                            summary = parsed.reason,
                            detail = parsed.reason,
                            syncedAtEpochMillis = now,
                        )
                        return SyncSingleResult.Failed(feedId, FeedErrorCode.PARSE_ERROR, parsed.reason)
                    }
                }

                val preparedCandidates = withContext(dispatcherProvider.default) {
                    prepareUniqueBatch(parsedFeed.entries, fallbackBaseUrl = finalCanonicalUrl)
                }

                var insertedCount = 0
                var updatedCount = 0

                localDataSource.inTransaction {
                    val existingKeys = localDataSource.getArticleKeysForFeed(feedId)
                    val byRemoteId = HashMap<String, StoredArticleMatchKey>(existingKeys.size)
                    val byCanonicalLink = HashMap<String, StoredArticleMatchKey>(existingKeys.size)
                    val byFingerprint = HashMap<String, StoredArticleMatchKey>(existingKeys.size)

                    for (key in existingKeys) {
                        key.remoteId?.let { byRemoteId.putIfAbsent(it, key) }
                        key.canonicalLink?.let { byCanonicalLink.putIfAbsent(it, key) }
                        byFingerprint.putIfAbsent(key.contentFingerprint, key)
                    }

                    val matchedIds = HashSet<Long>()
                    val toInsert = mutableListOf<Article>()

                    for (candidate in preparedCandidates) {
                        val existing = candidate.remoteId?.let { byRemoteId[it] }
                            ?: candidate.canonicalLink?.let { byCanonicalLink[it] }
                            ?: byFingerprint[candidate.contentFingerprint]

                        if (existing != null) {
                            if (matchedIds.add(existing.id)) {
                                val effectiveDate = computeEffectiveDate(
                                    publishedAtEpochMillis = candidate.publishedAtEpochMillis,
                                    fetchedAtEpochMillis = existing.fetchedAtEpochMillis,
                                )
                                localDataSource.updateArticleSyncedContent(
                                    ArticleSyncedContentUpdate(
                                        articleId = existing.id,
                                        remoteId = candidate.remoteId ?: existing.remoteId,
                                        canonicalLink = candidate.canonicalLink ?: existing.canonicalLink,
                                        contentFingerprint = candidate.contentFingerprint,
                                        title = candidate.title,
                                        author = candidate.author,
                                        summary = candidate.summary,
                                        bodyHtml = candidate.bodyHtml,
                                        bodyPlainText = candidate.bodyPlainText,
                                        coverImageUrl = candidate.coverImageUrl,
                                        publishedAtEpochMillis = candidate.publishedAtEpochMillis,
                                        effectiveDateEpochMillis = effectiveDate,
                                        resetReadingProgress = existing.bodyHtml != candidate.bodyHtml,
                                    ),
                                )
                                updatedCount++
                            }
                        } else {
                            toInsert += candidate.toNewArticle(feedId = feedId, fetchedAtEpochMillis = now)
                        }
                    }

                    if (toInsert.isNotEmpty()) {
                        localDataSource.insertArticles(toInsert)
                        insertedCount = toInsert.size
                    }

                    localDataSource.updateFeed(
                        feed.copy(
                            canonicalUrl = finalCanonicalUrl,
                            siteUrl = parsedFeed.siteUrl ?: feed.siteUrl,
                            remoteTitle = parsedFeed.title,
                            faviconUrl = feed.faviconUrl ?: parsedFeed.iconUrl,
                            etag = fetchResult.etag,
                            lastModified = fetchResult.lastModified,
                            status = FeedStatus.HEALTHY,
                            consecutiveFailures = 0,
                            lastErrorCode = null,
                            lastErrorSummary = null,
                            lastErrorDetail = null,
                            lastSyncedAtEpochMillis = now,
                            lastSuccessSyncAtEpochMillis = now,
                        ),
                    )
                }

                SyncSingleResult.Updated(
                    feedId = feedId,
                    insertedCount = insertedCount,
                    updatedCount = updatedCount,
                )
            }
        }
    }

    private suspend fun findRedirectCollision(feed: Feed, finalCanonicalUrl: String): Feed? {
        if (finalCanonicalUrl == feed.canonicalUrl) return null
        val other = localDataSource.getFeedByCanonicalUrl(finalCanonicalUrl) ?: return null
        return if (other.id != feed.id) other else null
    }

    private suspend fun recordFailure(
        feed: Feed,
        code: FeedErrorCode,
        summary: String,
        detail: String?,
        syncedAtEpochMillis: Long,
    ) {
        localDataSource.updateFeed(
            feed.copy(
                status = FeedStatus.FAILING,
                consecutiveFailures = feed.consecutiveFailures + 1,
                lastErrorCode = code.name,
                lastErrorSummary = summary,
                lastErrorDetail = detail,
                lastSyncedAtEpochMillis = syncedAtEpochMillis,
            ),
        )
    }

    private suspend fun <T> withConcurrencyPermit(url: String, block: suspend () -> T): T {
        val hostKey = runCatching { URI(url).host?.lowercase(Locale.ROOT) }.getOrNull().orEmpty()
        val hostSemaphore = hostSemaphores.computeIfAbsent(hostKey) { Semaphore(maxConcurrentPerHost) }
        return globalSemaphore.withPermit {
            hostSemaphore.withPermit {
                block()
            }
        }
    }

    private fun prepareUniqueBatch(
        entries: List<ParsedArticle>,
        fallbackBaseUrl: String,
    ): List<PreparedArticleCandidate> {
        val seenRemoteIds = HashSet<String>()
        val seenCanonicalLinks = HashSet<String>()
        val seenFingerprints = HashSet<String>()
        val result = ArrayList<PreparedArticleCandidate>(entries.size)

        for (entry in entries) {
            val sanitized = ArticleContentSanitizer.sanitize(
                rawHtml = entry.rawBodyHtml,
                rawSummary = entry.rawSummary,
                baseUrl = entry.baseUrl ?: entry.canonicalLink ?: fallbackBaseUrl,
                mediaCoverUrl = entry.mediaCoverUrl,
            )
            val normalizedRemoteId = entry.remoteId?.trim()?.takeIf { it.isNotEmpty() }
            val normalizedLink = entry.canonicalLink?.let { UrlNormalizer.normalize(it) }
            val effectiveTitle = entry.title.trim().ifEmpty {
                sanitized.summary.take(60).ifEmpty { normalizedLink ?: fallbackBaseUrl }
            }
            val fingerprint = ArticleFingerprint.compute(
                title = effectiveTitle,
                bodyPlainText = sanitized.bodyPlainText,
                canonicalLink = normalizedLink,
            )

            val isDuplicate = (normalizedRemoteId != null && normalizedRemoteId in seenRemoteIds) ||
                (normalizedLink != null && normalizedLink in seenCanonicalLinks) ||
                (fingerprint in seenFingerprints)

            if (isDuplicate) continue

            normalizedRemoteId?.let { seenRemoteIds += it }
            normalizedLink?.let { seenCanonicalLinks += it }
            seenFingerprints += fingerprint

            result += PreparedArticleCandidate(
                remoteId = normalizedRemoteId,
                canonicalLink = normalizedLink,
                contentFingerprint = fingerprint,
                title = effectiveTitle,
                author = entry.author?.trim()?.takeIf { it.isNotEmpty() },
                summary = sanitized.summary,
                bodyHtml = sanitized.bodyHtml,
                bodyPlainText = sanitized.bodyPlainText,
                coverImageUrl = sanitized.coverImageUrl,
                publishedAtEpochMillis = entry.publishedAtEpochMillis,
            )
        }
        return result
    }

    private fun computeEffectiveDate(
        publishedAtEpochMillis: Long?,
        fetchedAtEpochMillis: Long,
    ): Long = publishedAtEpochMillis?.coerceAtMost(fetchedAtEpochMillis) ?: fetchedAtEpochMillis

    private data class PreparedArticleCandidate(
        val remoteId: String?,
        val canonicalLink: String?,
        val contentFingerprint: String,
        val title: String,
        val author: String?,
        val summary: String,
        val bodyHtml: String,
        val bodyPlainText: String,
        val coverImageUrl: String?,
        val publishedAtEpochMillis: Long?,
    ) {
        fun toNewArticle(feedId: Long, fetchedAtEpochMillis: Long): Article {
            val effectiveDate = publishedAtEpochMillis?.coerceAtMost(fetchedAtEpochMillis) ?: fetchedAtEpochMillis
            return Article(
                feedId = feedId,
                remoteId = remoteId,
                canonicalLink = canonicalLink,
                contentFingerprint = contentFingerprint,
                title = title,
                author = author,
                summary = summary,
                bodyHtml = bodyHtml,
                bodyPlainText = bodyPlainText,
                coverImageUrl = coverImageUrl,
                publishedAtEpochMillis = publishedAtEpochMillis,
                fetchedAtEpochMillis = fetchedAtEpochMillis,
                effectiveDateEpochMillis = effectiveDate,
                isRead = false,
                isStarred = false,
            )
        }
    }

    companion object {
        const val DEFAULT_MAX_CONCURRENT_REQUESTS = 6
        const val DEFAULT_MAX_CONCURRENT_PER_HOST = 2
    }
}
