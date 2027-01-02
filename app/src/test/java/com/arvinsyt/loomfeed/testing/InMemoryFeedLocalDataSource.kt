package com.arvinsyt.loomfeed.testing

import androidx.paging.InvalidatingPagingSourceFactory
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.arvinsyt.loomfeed.core.data.ArticleSyncedContentUpdate
import com.arvinsyt.loomfeed.core.data.FeedLocalDataSource
import com.arvinsyt.loomfeed.core.data.PurgedArticleRecord
import com.arvinsyt.loomfeed.core.data.StoredArticleMatchKey
import com.arvinsyt.loomfeed.core.feed.ArticleSearchTextProcessor
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.ArticleListScope
import com.arvinsyt.loomfeed.core.model.ArticleSearchResult
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedDirectoryItem
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.Folder
import com.arvinsyt.loomfeed.core.model.MarkAllAsReadScope
import com.arvinsyt.loomfeed.core.model.ReaderArticle
import com.arvinsyt.loomfeed.core.model.ReaderQueueItem
import com.arvinsyt.loomfeed.core.model.ReaderQueueSource
import com.arvinsyt.loomfeed.core.model.ReadingProgress
import com.arvinsyt.loomfeed.core.model.SearchScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class InMemoryFeedLocalDataSource : FeedLocalDataSource {

    private val mutex = Mutex()
    private var nextFolderId = 1L
    private var nextFeedId = 1L
    private var nextArticleId = 1L
    private var nextPurgedArticleId = 1L

    private val foldersFlow = MutableStateFlow<List<Folder>>(emptyList())
    private val feedsFlow = MutableStateFlow<List<Feed>>(emptyList())
    private val articlesFlow = MutableStateFlow<List<Article>>(emptyList())
    private val purgedArticlesFlow = MutableStateFlow<List<PurgedArticleRecord>>(emptyList())

    override suspend fun <T> inTransaction(block: suspend () -> T): T = block()

    override fun observeFolders(): Flow<List<Folder>> = foldersFlow.map { folders ->
        folders.sortedWith(compareBy<Folder> { it.name.lowercase() }.thenBy { it.id })
    }

    override suspend fun getAllFolders(): List<Folder> =
        foldersFlow.value.sortedWith(compareBy<Folder> { it.name.lowercase() }.thenBy { it.id })

    override fun observeFolder(folderId: Long): Flow<Folder?> = foldersFlow.map { folders ->
        folders.firstOrNull { it.id == folderId }
    }

    override suspend fun getFolderById(folderId: Long): Folder? =
        foldersFlow.value.firstOrNull { it.id == folderId }

    override suspend fun getFolderByNormalizedName(normalizedName: String): Folder? =
        foldersFlow.value.firstOrNull { it.normalizedName == normalizedName }

    override suspend fun insertFolder(folder: Folder): Long = mutex.withLock {
        check(foldersFlow.value.none { it.normalizedName == folder.normalizedName }) {
            "UNIQUE constraint failed: folders.normalized_name (${folder.normalizedName})"
        }
        val assignedId = if (folder.id > 0L) folder.id else nextFolderId++
        foldersFlow.value = foldersFlow.value + folder.copy(id = assignedId)
        assignedId
    }

    override suspend fun updateFolderName(
        folderId: Long,
        name: String,
        normalizedName: String,
    ): Boolean = mutex.withLock {
        check(foldersFlow.value.none { it.id != folderId && it.normalizedName == normalizedName }) {
            "UNIQUE constraint failed: folders.normalized_name ($normalizedName)"
        }
        var updated = false
        foldersFlow.value = foldersFlow.value.map { existing ->
            if (existing.id == folderId) {
                updated = true
                existing.copy(name = name)
            } else {
                existing
            }
        }
        updated
    }

    override suspend fun deleteFolder(folderId: Long): Boolean = mutex.withLock {
        val existed = foldersFlow.value.any { it.id == folderId }
        if (!existed) return false
        foldersFlow.value = foldersFlow.value.filterNot { it.id == folderId }
        // Mirror SQLite ON DELETE SET NULL on feeds.folder_id
        feedsFlow.value = feedsFlow.value.map { feed ->
            if (feed.folderId == folderId) feed.copy(folderId = null) else feed
        }
        true
    }

    override suspend fun getAllFeeds(): List<Feed> = feedsFlow.value

    override suspend fun getFeedsByFolderId(folderId: Long): List<Feed> =
        feedsFlow.value.filter { it.folderId == folderId }

    override suspend fun getFeedById(feedId: Long): Feed? =
        feedsFlow.value.firstOrNull { it.id == feedId }

    override fun observeFeed(feedId: Long): Flow<Feed?> =
        feedsFlow.map { feeds -> feeds.firstOrNull { it.id == feedId } }

    override suspend fun getFeedByCanonicalUrl(canonicalUrl: String): Feed? =
        feedsFlow.value.firstOrNull { it.canonicalUrl == canonicalUrl }

    override fun observeFeedsWithUnreadCounts(): Flow<List<FeedDirectoryItem>> =
        combine(feedsFlow, articlesFlow) { feeds, articles ->
            val unreadByFeedId = articles
                .asSequence()
                .filter { !it.isRead && it.feedId != null }
                .groupingBy { it.feedId!! }
                .eachCount()
            feeds
                .sortedWith(compareBy<Feed> { it.displayTitle.lowercase() }.thenBy { it.id })
                .map { feed ->
                    FeedDirectoryItem(
                        feed = feed,
                        unreadCount = unreadByFeedId[feed.id] ?: 0,
                    )
                }
        }

    override suspend fun insertFeed(feed: Feed): Long = mutex.withLock {
        check(feedsFlow.value.none { it.canonicalUrl == feed.canonicalUrl }) {
            "UNIQUE constraint failed: feeds.canonical_url (${feed.canonicalUrl})"
        }
        if (feed.folderId != null) {
            check(foldersFlow.value.any { it.id == feed.folderId }) {
                "FOREIGN KEY constraint failed: feeds.folder_id (${feed.folderId})"
            }
        }
        val assignedId = if (feed.id > 0L) feed.id else nextFeedId++
        feedsFlow.value = feedsFlow.value + feed.copy(id = assignedId)
        assignedId
    }

    override suspend fun updateFeed(feed: Feed) {
        mutex.withLock {
            if (feed.folderId != null) {
                check(foldersFlow.value.any { it.id == feed.folderId }) {
                    "FOREIGN KEY constraint failed: feeds.folder_id (${feed.folderId})"
                }
            }
            feedsFlow.value = feedsFlow.value.map { existing ->
                if (existing.id == feed.id) feed else existing
            }
        }
    }

    override suspend fun updateFeedMetadata(
        feedId: Long,
        customTitle: String?,
        folderId: Long?,
    ): Boolean = mutex.withLock {
        if (folderId != null) {
            check(foldersFlow.value.any { it.id == folderId }) {
                "FOREIGN KEY constraint failed: feeds.folder_id ($folderId)"
            }
        }
        var updated = false
        feedsFlow.value = feedsFlow.value.map { existing ->
            if (existing.id == feedId) {
                updated = true
                existing.copy(
                    customTitle = customTitle,
                    folderId = folderId,
                )
            } else {
                existing
            }
        }
        updated
    }

    override suspend fun unsubscribeFeed(feedId: Long): Boolean = mutex.withLock {
        val feed = feedsFlow.value.firstOrNull { it.id == feedId } ?: return false
        articlesFlow.value = articlesFlow.value.mapNotNull { article ->
            if (article.feedId != feedId) {
                article
            } else if (article.isStarred) {
                article.copy(
                    feedId = null,
                    originFeedTitle = feed.displayTitle,
                    originCanonicalUrl = feed.canonicalUrl,
                    originSiteUrl = feed.siteUrl,
                )
            } else {
                null
            }
        }
        feedsFlow.value = feedsFlow.value.filterNot { it.id == feedId }
        // Mirror SQLite ON DELETE CASCADE on purged_articles.feed_id
        purgedArticlesFlow.value = purgedArticlesFlow.value.filterNot { it.feedId == feedId }
        true
    }

    override suspend fun getArticleKeysForFeed(feedId: Long): List<StoredArticleMatchKey> =
        articlesFlow.value
            .filter { it.feedId == feedId }
            .map { article ->
                StoredArticleMatchKey(
                    id = article.id,
                    remoteId = article.remoteId,
                    canonicalLink = article.canonicalLink,
                    contentFingerprint = article.contentFingerprint,
                    bodyHtml = article.bodyHtml,
                    fetchedAtEpochMillis = article.fetchedAtEpochMillis,
                )
            }

    override suspend fun getPurgedArticlesForFeed(feedId: Long): List<PurgedArticleRecord> =
        purgedArticlesFlow.value
            .filter { it.feedId == feedId }
            .sortedBy { it.id }

    override suspend fun deletePurgedArticles(ids: List<Long>): Int = mutex.withLock {
        if (ids.isEmpty()) return 0
        val idSet = ids.toSet()
        val before = purgedArticlesFlow.value.size
        purgedArticlesFlow.value = purgedArticlesFlow.value.filterNot { it.id in idSet }
        before - purgedArticlesFlow.value.size
    }

    override suspend fun purgeReadUnstarredArticles(
        readAtCutoffEpochMillis: Long?,
        maxReadUnstarredPerFeed: Int,
        purgedAtEpochMillis: Long,
    ): Int = mutex.withLock {
        val safeCap = maxReadUnstarredPerFeed.coerceAtLeast(0)
        val currentArticles = articlesFlow.value
        val toPurgeIds = LinkedHashSet<Long>()

        if (readAtCutoffEpochMillis != null) {
            currentArticles.forEach { article ->
                val readAt = article.readAtEpochMillis
                if (article.feedId != null &&
                    article.isRead &&
                    !article.isStarred &&
                    readAt != null &&
                    readAt <= readAtCutoffEpochMillis
                ) {
                    toPurgeIds += article.id
                }
            }
        }

        currentArticles
            .asSequence()
            .filter { article ->
                article.feedId != null &&
                    article.isRead &&
                    !article.isStarred &&
                    article.id !in toPurgeIds
            }
            .groupBy { it.feedId!! }
            .values
            .forEach { feedReadArticles ->
                if (feedReadArticles.size > safeCap) {
                    val sorted = feedReadArticles.sortedWith(
                        compareByDescending<Article> { it.readAtEpochMillis ?: it.effectiveDateEpochMillis }
                            .thenByDescending { it.effectiveDateEpochMillis }
                            .thenByDescending { it.id },
                    )
                    sorted.drop(safeCap).forEach { overflow ->
                        toPurgeIds += overflow.id
                    }
                }
            }

        if (toPurgeIds.isEmpty()) return 0

        val purgedRows = currentArticles.filter { it.id in toPurgeIds }
        val newTombstones = purgedRows.map { article ->
            PurgedArticleRecord(
                id = nextPurgedArticleId++,
                feedId = article.feedId!!,
                remoteId = article.remoteId,
                canonicalLink = article.canonicalLink,
                contentFingerprint = article.contentFingerprint,
                purgedAtEpochMillis = purgedAtEpochMillis,
            )
        }
        purgedArticlesFlow.value = purgedArticlesFlow.value + newTombstones
        articlesFlow.value = currentArticles.filterNot { it.id in toPurgeIds }
        purgedRows.size
    }

    override suspend fun insertArticles(articles: List<Article>): List<Long> = mutex.withLock {
        val ids = mutableListOf<Long>()
        val inserted = articles.map { article ->
            val assignedId = if (article.id > 0L) article.id else nextArticleId++
            ids += assignedId
            article.copy(id = assignedId)
        }
        articlesFlow.value = articlesFlow.value + inserted
        ids
    }

    override suspend fun updateArticleSyncedContent(update: ArticleSyncedContentUpdate) {
        mutex.withLock {
            articlesFlow.value = articlesFlow.value.map { existing ->
                if (existing.id != update.articleId) {
                    existing
                } else {
                    existing.copy(
                        remoteId = update.remoteId,
                        canonicalLink = update.canonicalLink,
                        contentFingerprint = update.contentFingerprint,
                        title = update.title,
                        author = update.author,
                        summary = update.summary,
                        bodyHtml = update.bodyHtml,
                        bodyPlainText = update.bodyPlainText,
                        coverImageUrl = update.coverImageUrl,
                        publishedAtEpochMillis = update.publishedAtEpochMillis,
                        effectiveDateEpochMillis = update.effectiveDateEpochMillis,
                        readingProgressBlockIndex = if (update.resetReadingProgress) 0 else existing.readingProgressBlockIndex,
                        readingProgressBlockOffset = if (update.resetReadingProgress) 0f else existing.readingProgressBlockOffset,
                    )
                }
            }
        }
    }

    override suspend fun reattachDetachedArticles(
        feedId: Long,
        canonicalUrl: String,
    ): Int = mutex.withLock {
        var count = 0
        articlesFlow.value = articlesFlow.value.map { existing ->
            if (existing.feedId == null && existing.originCanonicalUrl == canonicalUrl) {
                count += 1
                existing.copy(
                    feedId = feedId,
                    originFeedTitle = null,
                    originCanonicalUrl = null,
                    originSiteUrl = null,
                )
            } else {
                existing
            }
        }
        count
    }

    override suspend fun deleteDetachedArticle(articleId: Long): Boolean = mutex.withLock {
        val before = articlesFlow.value.size
        articlesFlow.value = articlesFlow.value.filterNot { it.id == articleId && it.feedId == null }
        articlesFlow.value.size < before
    }

    override suspend fun setArticleReadStatus(
        articleId: Long,
        isRead: Boolean,
        readAtEpochMillis: Long?,
    ): Boolean = updateArticleById(articleId) { existing ->
        existing.copy(
            isRead = isRead,
            readAtEpochMillis = readAtEpochMillis,
        )
    }

    override suspend fun setArticleStarredStatus(
        articleId: Long,
        isStarred: Boolean,
        starredAtEpochMillis: Long?,
    ): Boolean = updateArticleById(articleId) { existing ->
        existing.copy(
            isStarred = isStarred,
            starredAtEpochMillis = starredAtEpochMillis,
        )
    }

    override suspend fun updateArticleReadingProgress(
        articleId: Long,
        progress: ReadingProgress,
    ): Boolean {
        val normalized = progress.normalized()
        return updateArticleById(articleId) { existing ->
            existing.copy(
                readingProgressBlockIndex = normalized.blockIndex,
                readingProgressBlockOffset = normalized.blockOffsetFraction,
            )
        }
    }

    private suspend fun updateArticleById(
        articleId: Long,
        transform: (Article) -> Article,
    ): Boolean = mutex.withLock {
        var updated = false
        articlesFlow.value = articlesFlow.value.map { existing ->
            if (existing.id != articleId) {
                existing
            } else {
                updated = true
                transform(existing)
            }
        }
        updated
    }

    override suspend fun markAllAsRead(
        scope: MarkAllAsReadScope,
        cutoffEpochMillis: Long,
        readAtEpochMillis: Long,
    ): Int = mutex.withLock {
        val folderFeedIds: Set<Long>? = when (scope) {
            is MarkAllAsReadScope.Folder -> feedsFlow.value
                .filter { it.folderId == scope.folderId }
                .map { it.id }
                .toSet()

            else -> null
        }
        var count = 0
        articlesFlow.value = articlesFlow.value.map { existing ->
            val matchesScope = when (scope) {
                MarkAllAsReadScope.All -> existing.feedId != null
                is MarkAllAsReadScope.Feed -> existing.feedId == scope.feedId
                is MarkAllAsReadScope.Folder -> existing.feedId != null && existing.feedId in folderFeedIds.orEmpty()
            }
            if (matchesScope && !existing.isRead && existing.fetchedAtEpochMillis <= cutoffEpochMillis) {
                count += 1
                existing.copy(
                    isRead = true,
                    readAtEpochMillis = readAtEpochMillis,
                )
            } else {
                existing
            }
        }
        count
    }

    override fun observePagedArticles(
        scope: ArticleListScope,
        filter: FeedFilter,
        retainedReadArticleIds: StateFlow<Set<Long>>,
    ): Flow<PagingData<ArticleListItem>> = observePagedSnapshot(
        invalidationTrigger = combine(articlesFlow, feedsFlow, retainedReadArticleIds) { _, _, _ -> Unit },
        snapshotProvider = { buildArticleListItems(scope, filter, retainedReadArticleIds.value) },
    )

    override fun observePagedStarredArticles(): Flow<PagingData<ArticleListItem>> = observePagedSnapshot(
        invalidationTrigger = combine(articlesFlow, feedsFlow) { _, _ -> Unit },
        snapshotProvider = {
            val feedsById = feedsFlow.value.associateBy { it.id }
            articlesFlow.value
                .filter { it.isStarred }
                .sortedWith(
                    compareByDescending<Article> { it.starredAtEpochMillis ?: Long.MIN_VALUE }
                        .thenByDescending { it.id },
                )
                .map { article -> article.toListItem(feedsById) }
        },
    )

    override fun observePagedSearchResults(
        rawQuery: String,
        scope: SearchScope,
    ): Flow<PagingData<ArticleSearchResult>> {
        val compiled = ArticleSearchTextProcessor.compileQuery(rawQuery)
            ?: return observePagedSnapshot(
                invalidationTrigger = combine(articlesFlow, feedsFlow) { _, _ -> Unit },
                snapshotProvider = { emptyList() },
            )
        return observePagedSnapshot(
            invalidationTrigger = combine(articlesFlow, feedsFlow) { _, _ -> Unit },
            snapshotProvider = { buildSearchResults(compiled.highlightTerms, scope) },
        )
    }

    override fun observeReaderArticle(articleId: Long): Flow<ReaderArticle?> =
        combine(articlesFlow, feedsFlow) { articles, feeds ->
            val article = articles.firstOrNull { it.id == articleId } ?: return@combine null
            val feed = article.feedId?.let { id -> feeds.firstOrNull { it.id == id } }
            ReaderArticle(
                article = article,
                feedDisplayTitle = feed?.displayTitle ?: article.originFeedTitle.orEmpty(),
                feedFaviconUrl = feed?.faviconUrl,
                feedSiteUrl = feed?.siteUrl ?: article.originSiteUrl,
            )
        }

    override suspend fun getReaderQueue(
        source: ReaderQueueSource,
        anchorArticleId: Long,
    ): List<ReaderQueueItem> = when (source) {
        is ReaderQueueSource.AllArticles -> buildArticleListItems(
            scope = ArticleListScope.All,
            filter = source.filter,
            retainedReadArticleIds = setOf(anchorArticleId),
        ).map { ReaderQueueItem(articleId = it.id, title = it.title) }

        is ReaderQueueSource.FolderArticles -> buildArticleListItems(
            scope = ArticleListScope.Folder(source.folderId),
            filter = source.filter,
            retainedReadArticleIds = setOf(anchorArticleId),
        ).map { ReaderQueueItem(articleId = it.id, title = it.title) }

        is ReaderQueueSource.FeedArticles -> buildArticleListItems(
            scope = ArticleListScope.Feed(source.feedId),
            filter = source.filter,
            retainedReadArticleIds = setOf(anchorArticleId),
        ).map { ReaderQueueItem(articleId = it.id, title = it.title) }

        ReaderQueueSource.StarredArticles -> articlesFlow.value
            .filter { it.isStarred }
            .sortedWith(
                compareByDescending<Article> { it.starredAtEpochMillis ?: Long.MIN_VALUE }
                    .thenByDescending { it.id },
            )
            .map { ReaderQueueItem(articleId = it.id, title = it.title) }

        is ReaderQueueSource.SearchResults -> {
            val compiled = ArticleSearchTextProcessor.compileQuery(source.rawQuery) ?: return emptyList()
            buildSearchResults(compiled.highlightTerms, source.scope)
                .map { ReaderQueueItem(articleId = it.article.id, title = it.article.title) }
        }
    }

    private fun <T : Any> observePagedSnapshot(
        invalidationTrigger: Flow<Unit>,
        snapshotProvider: () -> List<T>,
    ): Flow<PagingData<T>> {
        val pagingSourceFactory = InvalidatingPagingSourceFactory {
            InMemoryListPagingSource(snapshotProvider())
        }
        return channelFlow {
            val invalidator = launch {
                invalidationTrigger.drop(1).collect {
                    pagingSourceFactory.invalidate()
                }
            }
            try {
                Pager(
                    config = PagingConfig(
                        pageSize = 30,
                        enablePlaceholders = false,
                    ),
                    pagingSourceFactory = pagingSourceFactory,
                ).flow.collect { pagingData ->
                    send(pagingData)
                }
            } finally {
                invalidator.cancel()
            }
        }
    }

    private fun buildSearchResults(
        highlightTerms: List<com.arvinsyt.loomfeed.core.feed.SearchHighlightTerm>,
        scope: SearchScope,
    ): List<ArticleSearchResult> {
        if (highlightTerms.isEmpty()) return emptyList()
        val feedsById = feedsFlow.value.associateBy { it.id }
        val folderFeedIds = (scope as? SearchScope.Folder)?.let { folderScope ->
            feedsFlow.value.filter { it.folderId == folderScope.folderId }.map { it.id }.toSet()
        }
        return articlesFlow.value
            .asSequence()
            .filter { article ->
                when (scope) {
                    SearchScope.All -> true
                    SearchScope.Starred -> article.isStarred
                    is SearchScope.Folder -> article.feedId != null && article.feedId in folderFeedIds.orEmpty()
                    is SearchScope.Feed -> article.feedId == scope.feedId
                }
            }
            .mapNotNull { article ->
                val listItem = article.toListItem(feedsById)
                val authorText = article.author.orEmpty()
                val matchesAllTerms = highlightTerms.all { term ->
                    val single = listOf(term)
                    ArticleSearchTextProcessor.highlightText(article.title, single).highlights.isNotEmpty() ||
                        ArticleSearchTextProcessor.highlightText(listItem.feedDisplayTitle, single).highlights.isNotEmpty() ||
                        ArticleSearchTextProcessor.highlightText(authorText, single).highlights.isNotEmpty() ||
                        ArticleSearchTextProcessor.highlightText(article.bodyPlainText, single).highlights.isNotEmpty()
                }
                if (!matchesAllTerms) return@mapNotNull null

                val titleHl = ArticleSearchTextProcessor.highlightText(article.title, highlightTerms)
                val feedHl = ArticleSearchTextProcessor.highlightText(listItem.feedDisplayTitle, highlightTerms)
                val authorHl = ArticleSearchTextProcessor.highlightText(authorText, highlightTerms)
                val bodyHl = ArticleSearchTextProcessor.highlightText(article.bodyPlainText, highlightTerms)
                val score = titleHl.highlights.size * 10.0 +
                    feedHl.highlights.size * 5.0 +
                    authorHl.highlights.size * 3.0 +
                    bodyHl.highlights.size * 1.0

                val result = ArticleSearchResult(
                    article = listItem,
                    titleHighlighted = titleHl,
                    feedTitleHighlighted = feedHl,
                    authorHighlighted = article.author?.trim()?.takeIf { it.isNotEmpty() }?.let { nonBlankAuthor ->
                        ArticleSearchTextProcessor.highlightText(nonBlankAuthor, highlightTerms)
                    },
                    snippetHighlighted = ArticleSearchTextProcessor.buildContextSnippet(
                        bodyPlainText = article.bodyPlainText,
                        summary = article.summary,
                        terms = highlightTerms,
                    ),
                )
                score to result
            }
            .sortedWith(
                compareByDescending<Pair<Double, ArticleSearchResult>> { it.first }
                    .thenByDescending { it.second.article.effectiveDateEpochMillis }
                    .thenByDescending { it.second.article.id },
            )
            .map { it.second }
            .toList()
    }

    private fun buildArticleListItems(
        scope: ArticleListScope,
        filter: FeedFilter,
        retainedReadArticleIds: Set<Long>,
    ): List<ArticleListItem> {
        val feedsById = feedsFlow.value.associateBy { it.id }
        val folderFeedIds: Set<Long>? = (scope as? ArticleListScope.Folder)?.let { folderScope ->
            feedsFlow.value.filter { it.folderId == folderScope.folderId }.map { it.id }.toSet()
        }
        return articlesFlow.value
            .filter { article ->
                val inScope = when (scope) {
                    ArticleListScope.All -> article.feedId != null
                    is ArticleListScope.Folder -> article.feedId != null && article.feedId in folderFeedIds.orEmpty()
                    is ArticleListScope.Feed -> article.feedId == scope.feedId
                }
                inScope && (filter == FeedFilter.ALL || !article.isRead || article.id in retainedReadArticleIds)
            }
            .sortedWith(compareByDescending<Article> { it.effectiveDateEpochMillis }.thenByDescending { it.id })
            .map { article -> article.toListItem(feedsById) }
    }

    private fun Article.toListItem(feedsById: Map<Long, Feed>): ArticleListItem {
        val feed = feedId?.let { feedsById[it] }
        return ArticleListItem(
            id = id,
            feedId = feedId,
            feedDisplayTitle = feed?.displayTitle ?: originFeedTitle.orEmpty(),
            feedFaviconUrl = feed?.faviconUrl,
            canonicalLink = canonicalLink,
            title = title,
            summary = summary,
            coverImageUrl = coverImageUrl,
            effectiveDateEpochMillis = effectiveDateEpochMillis,
            isRead = isRead,
            isStarred = isStarred,
        )
    }

    override fun observeUnreadCount(scope: ArticleListScope): Flow<Int> =
        combine(articlesFlow, feedsFlow) { articles, feeds ->
            articles.count { !it.isRead && it.matchesScope(scope, feeds) }
        }

    override fun observeTotalCount(scope: ArticleListScope): Flow<Int> =
        combine(articlesFlow, feedsFlow) { articles, feeds ->
            articles.count { it.matchesScope(scope, feeds) }
        }

    override fun observeStarredCount(): Flow<Int> =
        articlesFlow.map { articles -> articles.count { it.isStarred } }

    override fun observeDetachedArticleCount(): Flow<Int> =
        articlesFlow.map { articles -> articles.count { it.feedId == null } }

    override fun observeActiveFeedCount(): Flow<Int> =
        feedsFlow.map { it.size }

    private fun Article.matchesScope(scope: ArticleListScope, feeds: List<Feed>): Boolean = when (scope) {
        ArticleListScope.All -> feedId != null
        is ArticleListScope.Feed -> feedId == scope.feedId
        is ArticleListScope.Folder -> feedId != null && feeds.any { it.id == feedId && it.folderId == scope.folderId }
    }

    fun snapshotArticles(): List<Article> = articlesFlow.value

    suspend fun setUserArticleState(
        articleId: Long,
        isRead: Boolean,
        readAtEpochMillis: Long? = null,
        isStarred: Boolean = false,
        starredAtEpochMillis: Long? = null,
        progressBlockIndex: Int = 0,
        progressBlockOffset: Float = 0f,
    ) {
        mutex.withLock {
            articlesFlow.value = articlesFlow.value.map { article ->
                if (article.id != articleId) {
                    article
                } else {
                    article.copy(
                        isRead = isRead,
                        readAtEpochMillis = readAtEpochMillis,
                        isStarred = isStarred,
                        starredAtEpochMillis = starredAtEpochMillis,
                        readingProgressBlockIndex = progressBlockIndex,
                        readingProgressBlockOffset = progressBlockOffset,
                    )
                }
            }
        }
    }
}

private class InMemoryListPagingSource<T : Any>(
    private val items: List<T>,
) : PagingSource<Int, T>() {
    override fun getRefreshKey(state: PagingState<Int, T>): Int? = null

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, T> =
        LoadResult.Page(
            data = items,
            prevKey = null,
            nextKey = null,
        )
}
