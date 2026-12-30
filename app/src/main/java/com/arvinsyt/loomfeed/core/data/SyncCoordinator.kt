package com.arvinsyt.loomfeed.core.data

import com.arvinsyt.loomfeed.core.feed.ArticleContentSanitizer
import com.arvinsyt.loomfeed.core.feed.ArticleFingerprint
import com.arvinsyt.loomfeed.core.feed.FeedParseResult
import com.arvinsyt.loomfeed.core.feed.FeedParser
import com.arvinsyt.loomfeed.core.feed.ParsedArticle
import com.arvinsyt.loomfeed.core.feed.ParsedFeed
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class SyncCoordinator(
    private val localDataSource: FeedLocalDataSource,
    private val feedFetcher: FeedFetcher,
    private val feedParser: FeedParser,
    private val networkMonitor: NetworkMonitor,
    private val clock: Clock,
    private val dispatcherProvider: DispatcherProvider,
    private val concurrencyLimiter: RequestConcurrencyLimiter = RequestConcurrencyLimiter(),
) {

    private val syncScope = CoroutineScope(SupervisorJob() + dispatcherProvider.io)

    private val inFlightMutex = Mutex()
    private val inFlightJobs = mutableMapOf<Long, Deferred<SyncSingleResult>>()
    private val _inFlightFeedIds = MutableStateFlow<Set<Long>>(emptySet())
    val inFlightFeedIds: StateFlow<Set<Long>> = _inFlightFeedIds.asStateFlow()

    suspend fun subscribeFeed(
        rawUrl: String,
        folderId: Long? = null,
        preferredFaviconUrl: String? = null,
        fallbackFaviconUrl: String? = null,
    ): SubscribeResult {
        val normalizedInput = UrlNormalizer.normalizeUserInput(rawUrl)
            ?: return SubscribeResult.Failure(FeedErrorCode.INVALID_URL)

        localDataSource.getFeedByCanonicalUrl(normalizedInput)?.let { existing ->
            return SubscribeResult.AlreadySubscribed(existing)
        }

        if (!networkMonitor.currentStatus().isOnline) {
            return SubscribeResult.Failure(FeedErrorCode.OFFLINE)
        }

        val fetchResult = concurrencyLimiter.withPermit(normalizedInput) {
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

        return subscribePreflightedFeed(
            canonicalUrl = finalCanonicalUrl,
            parsedFeed = parsedFeed,
            folderId = folderId,
            preferredFaviconUrl = preferredFaviconUrl ?: parsedFeed.iconUrl ?: fallbackFaviconUrl,
            etag = success.etag,
            lastModified = success.lastModified,
        )
    }

    internal suspend fun subscribePreflightedFeed(
        canonicalUrl: String,
        parsedFeed: ParsedFeed,
        folderId: Long? = null,
        preferredFaviconUrl: String?,
        etag: String?,
        lastModified: String?,
    ): SubscribeResult {
        val normalizedUrl = UrlNormalizer.normalize(canonicalUrl)
            ?: return SubscribeResult.Failure(FeedErrorCode.INVALID_URL)
        val now = clock.now().toEpochMilli()
        val preparedCandidates = withContext(dispatcherProvider.default) {
            prepareUniqueBatch(parsedFeed.articles, fallbackBaseUrl = normalizedUrl)
        }

        return localDataSource.inTransaction {
            localDataSource.getFeedByCanonicalUrl(normalizedUrl)?.let { existing ->
                return@inTransaction SubscribeResult.AlreadySubscribed(existing)
            }

            val resolvedFolderId = folderId?.takeIf { localDataSource.getFolderById(it) != null }
            val newFeed = Feed(
                canonicalUrl = normalizedUrl,
                siteUrl = parsedFeed.siteUrl,
                remoteTitle = parsedFeed.title,
                folderId = resolvedFolderId,
                faviconUrl = preferredFaviconUrl ?: parsedFeed.iconUrl,
                etag = etag,
                lastModified = lastModified,
                status = FeedStatus.HEALTHY,
                consecutiveFailures = 0,
                lastSyncedAtEpochMillis = now,
                lastSuccessSyncAtEpochMillis = now,
                createdAtEpochMillis = now,
            )
            val feedId = localDataSource.insertFeed(newFeed)
            val persistedFeed = newFeed.copy(id = feedId)

            // Re-attach any Detached Articles for this Canonical Feed URL inside the same transaction
            // before merging the initial batch so 3-tier deduplication prevents any duplicate rows.
            localDataSource.reattachDetachedArticles(
                feedId = feedId,
                canonicalUrl = normalizedUrl,
            )

            val mergeCounts = mergePreparedArticlesIntoFeed(
                feedId = feedId,
                preparedCandidates = preparedCandidates,
                fetchedAtEpochMillis = now,
            )

            SubscribeResult.Subscribed(
                feed = persistedFeed,
                insertedArticleCount = mergeCounts.insertedCount,
            )
        }
    }

    suspend fun syncAllFeeds(): SyncBatchResult {
        if (!networkMonitor.currentStatus().isOnline) {
            return SyncBatchResult.Offline
        }
        return syncFeedsBatch(localDataSource.getAllFeeds())
    }

    suspend fun syncFolder(folderId: Long): SyncBatchResult {
        if (!networkMonitor.currentStatus().isOnline) {
            return SyncBatchResult.Offline
        }
        return syncFeedsBatch(localDataSource.getFeedsByFolderId(folderId))
    }

    private suspend fun syncFeedsBatch(feeds: List<Feed>): SyncBatchResult {
        if (feeds.isEmpty()) {
            return SyncBatchResult.Completed(
                syncedFeedCount = 0,
                failedFeedCount = 0,
                insertedArticleCount = 0,
                skippedBackoffFeedCount = 0,
            )
        }

        val now = clock.now().toEpochMilli()
        val activeInFlight = inFlightFeedIds.value
        val (skippedBackoff, runnableFeeds) = feeds.partition { feed ->
            feed.id !in activeInFlight &&
                SyncBackoffPolicy.isInBackoffCooldown(feed.backoffUntilEpochMillis, now)
        }

        if (runnableFeeds.isEmpty()) {
            return SyncBatchResult.Completed(
                syncedFeedCount = 0,
                failedFeedCount = 0,
                insertedArticleCount = 0,
                skippedBackoffFeedCount = skippedBackoff.size,
            )
        }

        val results = coroutineScope {
            runnableFeeds.map { feed ->
                async { syncFeed(feed.id) }
            }.awaitAll()
        }

        if (results.isNotEmpty() && results.all { it is SyncSingleResult.Offline }) {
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
            skippedBackoffFeedCount = skippedBackoff.size,
        )
    }

    suspend fun syncFeed(feedId: Long): SyncSingleResult {
        if (!networkMonitor.currentStatus().isOnline) {
            return SyncSingleResult.Offline(feedId)
        }

        val sharedDeferred: Deferred<SyncSingleResult> = inFlightMutex.withLock {
            inFlightJobs[feedId] ?: run {
                val created = syncScope.async {
                    try {
                        executeSingleFeedSync(feedId)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        SyncSingleResult.Failed(
                            feedId = feedId,
                            code = FeedErrorCode.NETWORK_ERROR,
                            detail = t.message,
                        )
                    }
                }
                inFlightJobs[feedId] = created
                _inFlightFeedIds.value = inFlightJobs.keys.toSet()
                created.invokeOnCompletion {
                    syncScope.async(NonCancellable) {
                        inFlightMutex.withLock {
                            if (inFlightJobs[feedId] === created) {
                                inFlightJobs.remove(feedId)
                                _inFlightFeedIds.value = inFlightJobs.keys.toSet()
                            }
                        }
                    }
                }
                created
            }
        }

        val outcome = sharedDeferred.await()
        inFlightMutex.withLock {
            if (inFlightJobs[feedId] === sharedDeferred && sharedDeferred.isCompleted) {
                inFlightJobs.remove(feedId)
                _inFlightFeedIds.value = inFlightJobs.keys.toSet()
            }
        }
        return outcome
    }

    private suspend fun executeSingleFeedSync(feedId: Long): SyncSingleResult {
        val snapshotFeed = localDataSource.getFeedById(feedId) ?: return SyncSingleResult.NotFound(feedId)
        if (!networkMonitor.currentStatus().isOnline) {
            return SyncSingleResult.Offline(feedId)
        }

        val fetchResult = concurrencyLimiter.withPermit(snapshotFeed.canonicalUrl) {
            feedFetcher.fetch(
                url = snapshotFeed.canonicalUrl,
                etag = snapshotFeed.etag,
                lastModified = snapshotFeed.lastModified,
            )
        }

        val now = clock.now().toEpochMilli()
        return when (fetchResult) {
            is FeedFetchResult.NotModified -> {
                val finalCanonicalUrl = UrlNormalizer.normalize(fetchResult.canonicalUrlAfterPermanentRedirects)
                    ?: snapshotFeed.canonicalUrl
                localDataSource.inTransaction {
                    val currentFeed = localDataSource.getFeedById(feedId)
                        ?: return@inTransaction SyncSingleResult.NotFound(feedId)
                    recordRedirectCollisionIfAny(currentFeed, finalCanonicalUrl, now)?.let {
                        return@inTransaction it
                    }
                    localDataSource.updateFeed(
                        currentFeed.copy(
                            canonicalUrl = finalCanonicalUrl,
                            etag = fetchResult.etag,
                            lastModified = fetchResult.lastModified,
                            status = FeedStatus.HEALTHY,
                            consecutiveFailures = 0,
                            lastErrorCode = null,
                            lastErrorSummary = null,
                            lastErrorDetail = null,
                            backoffUntilEpochMillis = null,
                            lastSyncedAtEpochMillis = now,
                            lastSuccessSyncAtEpochMillis = now,
                        ),
                    )
                    SyncSingleResult.NotModified(feedId)
                }
            }

            is FeedFetchResult.HttpError -> {
                val summary = "HTTP ${fetchResult.statusCode}"
                val detail = buildString {
                    append(summary)
                    if (fetchResult.message.isNotBlank() && fetchResult.message != summary) {
                        append(' ')
                        append(fetchResult.message)
                    }
                    if (!fetchResult.retryAfterHeader.isNullOrBlank()) {
                        append(" (Retry-After: ")
                        append(fetchResult.retryAfterHeader.trim())
                        append(')')
                    }
                }
                recordFailureTransactional(
                    feedId = feedId,
                    code = FeedErrorCode.HTTP_ERROR,
                    summary = summary,
                    detail = detail,
                    syncedAtEpochMillis = now,
                    httpStatusCode = fetchResult.statusCode,
                    retryAfterHeader = fetchResult.retryAfterHeader,
                )
            }

            is FeedFetchResult.NetworkError -> {
                if (!networkMonitor.currentStatus().isOnline) {
                    return SyncSingleResult.Offline(feedId)
                }
                recordFailureTransactional(
                    feedId = feedId,
                    code = FeedErrorCode.NETWORK_ERROR,
                    summary = fetchResult.message,
                    detail = fetchResult.message,
                    syncedAtEpochMillis = now,
                )
            }

            FeedFetchResult.TooLarge -> {
                recordFailureTransactional(
                    feedId = feedId,
                    code = FeedErrorCode.RESPONSE_TOO_LARGE,
                    summary = "Feed exceeds 5 MB limit",
                    detail = null,
                    syncedAtEpochMillis = now,
                )
            }

            is FeedFetchResult.Success -> {
                val finalCanonicalUrl = UrlNormalizer.normalize(fetchResult.canonicalUrlAfterPermanentRedirects)
                    ?: snapshotFeed.canonicalUrl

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
                        return recordFailureTransactional(
                            feedId = feedId,
                            code = FeedErrorCode.PARSE_ERROR,
                            summary = parsed.reason,
                            detail = parsed.reason,
                            syncedAtEpochMillis = now,
                        )
                    }
                }

                val preparedCandidates = withContext(dispatcherProvider.default) {
                    prepareUniqueBatch(parsedFeed.articles, fallbackBaseUrl = finalCanonicalUrl)
                }

                localDataSource.inTransaction {
                    val currentFeed = localDataSource.getFeedById(feedId)
                        ?: return@inTransaction SyncSingleResult.NotFound(feedId)
                    recordRedirectCollisionIfAny(currentFeed, finalCanonicalUrl, now)?.let {
                        return@inTransaction it
                    }

                    val mergeCounts = mergePreparedArticlesIntoFeed(
                        feedId = feedId,
                        preparedCandidates = preparedCandidates,
                        fetchedAtEpochMillis = now,
                    )

                    localDataSource.updateFeed(
                        currentFeed.copy(
                            canonicalUrl = finalCanonicalUrl,
                            siteUrl = parsedFeed.siteUrl ?: currentFeed.siteUrl,
                            remoteTitle = parsedFeed.title,
                            etag = fetchResult.etag,
                            lastModified = fetchResult.lastModified,
                            status = FeedStatus.HEALTHY,
                            consecutiveFailures = 0,
                            lastErrorCode = null,
                            lastErrorSummary = null,
                            lastErrorDetail = null,
                            backoffUntilEpochMillis = null,
                            lastSyncedAtEpochMillis = now,
                            lastSuccessSyncAtEpochMillis = now,
                        ),
                    )

                    SyncSingleResult.Updated(
                        feedId = feedId,
                        insertedCount = mergeCounts.insertedCount,
                        updatedCount = mergeCounts.updatedCount,
                    )
                }
            }
        }
    }

    private suspend fun recordRedirectCollisionIfAny(
        feed: Feed,
        finalCanonicalUrl: String,
        syncedAtEpochMillis: Long,
    ): SyncSingleResult.Failed? {
        if (finalCanonicalUrl == feed.canonicalUrl) return null
        val other = localDataSource.getFeedByCanonicalUrl(finalCanonicalUrl) ?: return null
        if (other.id == feed.id) return null
        recordFailure(
            feed = feed,
            code = FeedErrorCode.REDIRECT_COLLISION,
            summary = other.displayTitle,
            detail = finalCanonicalUrl,
            syncedAtEpochMillis = syncedAtEpochMillis,
        )
        return SyncSingleResult.Failed(feed.id, FeedErrorCode.REDIRECT_COLLISION, finalCanonicalUrl)
    }

    private suspend fun recordFailureTransactional(
        feedId: Long,
        code: FeedErrorCode,
        summary: String,
        detail: String?,
        syncedAtEpochMillis: Long,
        httpStatusCode: Int? = null,
        retryAfterHeader: String? = null,
    ): SyncSingleResult = localDataSource.inTransaction {
        val currentFeed = localDataSource.getFeedById(feedId)
            ?: return@inTransaction SyncSingleResult.NotFound(feedId)
        recordFailure(
            feed = currentFeed,
            code = code,
            summary = summary,
            detail = detail,
            syncedAtEpochMillis = syncedAtEpochMillis,
            httpStatusCode = httpStatusCode,
            retryAfterHeader = retryAfterHeader,
        )
        SyncSingleResult.Failed(feedId, code, detail ?: summary)
    }

    private suspend fun recordFailure(
        feed: Feed,
        code: FeedErrorCode,
        summary: String,
        detail: String?,
        syncedAtEpochMillis: Long,
        httpStatusCode: Int? = null,
        retryAfterHeader: String? = null,
    ) {
        val nextConsecutiveFailures = feed.consecutiveFailures + 1
        val backoffUntil = SyncBackoffPolicy.computeBackoffUntilEpochMillis(
            nowEpochMillis = syncedAtEpochMillis,
            consecutiveFailures = nextConsecutiveFailures,
            httpStatusCode = httpStatusCode,
            retryAfterHeader = retryAfterHeader,
        )
        localDataSource.updateFeed(
            feed.copy(
                status = FeedStatus.FAILING,
                consecutiveFailures = nextConsecutiveFailures,
                lastErrorCode = code,
                lastErrorSummary = summary,
                lastErrorDetail = detail,
                backoffUntilEpochMillis = backoffUntil,
                lastSyncedAtEpochMillis = syncedAtEpochMillis,
            ),
        )
    }

    private fun prepareUniqueBatch(
        articles: List<ParsedArticle>,
        fallbackBaseUrl: String,
    ): List<PreparedArticleCandidate> {
        val seenRemoteIds = HashSet<String>()
        val seenCanonicalLinks = HashSet<String>()
        val seenFingerprints = HashSet<String>()
        val result = ArrayList<PreparedArticleCandidate>(articles.size)

        for (article in articles) {
            val sanitized = ArticleContentSanitizer.sanitize(
                rawHtml = article.rawBodyHtml,
                rawSummary = article.rawSummary,
                baseUrl = article.baseUrl ?: article.canonicalLink ?: fallbackBaseUrl,
                mediaCoverUrl = article.mediaCoverUrl,
            )
            val normalizedRemoteId = article.remoteId?.trim()?.takeIf { it.isNotEmpty() }
            val normalizedLink = article.canonicalLink?.let { UrlNormalizer.normalize(it) }
            val effectiveTitle = article.title.trim().ifEmpty {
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
                author = article.author?.trim()?.takeIf { it.isNotEmpty() },
                summary = sanitized.summary,
                bodyHtml = sanitized.bodyHtml,
                bodyPlainText = sanitized.bodyPlainText,
                coverImageUrl = sanitized.coverImageUrl,
                publishedAtEpochMillis = article.publishedAtEpochMillis,
            )
        }
        return result
    }

    private fun PreparedArticleCandidate.toNewArticle(
        feedId: Long,
        fetchedAtEpochMillis: Long,
    ): Article = Article(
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
        effectiveDateEpochMillis = computeEffectiveDate(publishedAtEpochMillis, fetchedAtEpochMillis),
        isRead = false,
        isStarred = false,
    )

    private fun computeEffectiveDate(
        publishedAtEpochMillis: Long?,
        fetchedAtEpochMillis: Long,
    ): Long = publishedAtEpochMillis?.coerceAtMost(fetchedAtEpochMillis) ?: fetchedAtEpochMillis

    private suspend fun mergePreparedArticlesIntoFeed(
        feedId: Long,
        preparedCandidates: List<PreparedArticleCandidate>,
        fetchedAtEpochMillis: Long,
    ): ArticleMergeCounts {
        var insertedCount = 0
        var updatedCount = 0

        val existingKeys = localDataSource.getArticleKeysForFeed(feedId)
        val byRemoteId = HashMap<String, StoredArticleMatchKey>(existingKeys.size)
        val byCanonicalLink = HashMap<String, StoredArticleMatchKey>(existingKeys.size)
        val byFingerprint = HashMap<String, StoredArticleMatchKey>(existingKeys.size)

        for (key in existingKeys) {
            key.remoteId?.let { byRemoteId.putIfAbsent(it, key) }
            key.canonicalLink?.let { byCanonicalLink.putIfAbsent(it, key) }
            byFingerprint.putIfAbsent(key.contentFingerprint, key)
        }

        val purgedRecords = localDataSource.getPurgedArticlesForFeed(feedId)
        val purgedByRemoteId = HashMap<String, MutableList<Long>>()
        val purgedByCanonicalLink = HashMap<String, MutableList<Long>>()
        val purgedByFingerprint = HashMap<String, MutableList<Long>>()
        for (record in purgedRecords) {
            record.remoteId?.let { purgedByRemoteId.getOrPut(it) { mutableListOf() }.add(record.id) }
            record.canonicalLink?.let { purgedByCanonicalLink.getOrPut(it) { mutableListOf() }.add(record.id) }
            purgedByFingerprint.getOrPut(record.contentFingerprint) { mutableListOf() }.add(record.id)
        }

        val matchedIds = HashSet<Long>()
        val seenPurgedIds = HashSet<Long>()
        val toInsert = mutableListOf<Article>()

        for (candidate in preparedCandidates) {
            var matchedTombstone = false
            candidate.remoteId?.let { id ->
                purgedByRemoteId[id]?.let { ids ->
                    seenPurgedIds.addAll(ids)
                    matchedTombstone = true
                }
            }
            candidate.canonicalLink?.let { link ->
                purgedByCanonicalLink[link]?.let { ids ->
                    seenPurgedIds.addAll(ids)
                    matchedTombstone = true
                }
            }
            purgedByFingerprint[candidate.contentFingerprint]?.let { ids ->
                seenPurgedIds.addAll(ids)
                matchedTombstone = true
            }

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
            } else if (!matchedTombstone) {
                toInsert += candidate.toNewArticle(
                    feedId = feedId,
                    fetchedAtEpochMillis = fetchedAtEpochMillis,
                )
            }
        }

        if (toInsert.isNotEmpty()) {
            localDataSource.insertArticles(toInsert)
            insertedCount = toInsert.size
        }

        // Reclaim tombstones that were absent in this non-empty Sync and are at least 7 days old.
        if (preparedCandidates.isNotEmpty() && purgedRecords.isNotEmpty()) {
            val tombstoneExpiryCutoff = fetchedAtEpochMillis - TOMBSTONE_RETENTION_MILLIS
            val expiredTombstoneIds = purgedRecords
                .asSequence()
                .filter { record ->
                    record.id !in seenPurgedIds &&
                        record.purgedAtEpochMillis <= tombstoneExpiryCutoff
                }
                .map { it.id }
                .toList()
            if (expiredTombstoneIds.isNotEmpty()) {
                localDataSource.deletePurgedArticles(expiredTombstoneIds)
            }
        }

        return ArticleMergeCounts(
            insertedCount = insertedCount,
            updatedCount = updatedCount,
        )
    }

    private companion object {
        const val TOMBSTONE_RETENTION_MILLIS = 7L * 24L * 60L * 60L * 1_000L
    }

    private data class ArticleMergeCounts(
        val insertedCount: Int,
        val updatedCount: Int,
    )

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
    )
}
