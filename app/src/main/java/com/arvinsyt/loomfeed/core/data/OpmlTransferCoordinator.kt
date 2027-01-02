package com.arvinsyt.loomfeed.core.data

import com.arvinsyt.loomfeed.core.feed.OpmlParser
import com.arvinsyt.loomfeed.core.feed.OpmlWriter
import com.arvinsyt.loomfeed.core.model.Clock
import com.arvinsyt.loomfeed.core.model.DispatcherProvider
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedStatus
import com.arvinsyt.loomfeed.core.model.Folder
import com.arvinsyt.loomfeed.core.model.OpmlErrorCode
import com.arvinsyt.loomfeed.core.model.OpmlExportDocument
import com.arvinsyt.loomfeed.core.model.OpmlExportFeed
import com.arvinsyt.loomfeed.core.model.OpmlExportFolder
import com.arvinsyt.loomfeed.core.model.OpmlExportResult
import com.arvinsyt.loomfeed.core.model.OpmlImportResult
import com.arvinsyt.loomfeed.core.model.OpmlInitialSyncState
import com.arvinsyt.loomfeed.core.model.OpmlParseResult
import com.arvinsyt.loomfeed.core.model.OpmlTransferUiState
import com.arvinsyt.loomfeed.core.network.NetworkMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.ZoneId
import java.util.Locale

interface OpmlTransferCoordinator {
    val transferState: StateFlow<OpmlTransferUiState>

    fun suggestedExportFileName(zoneId: ZoneId = ZoneId.systemDefault()): String

    fun startImport(openInputStream: () -> InputStream?)

    suspend fun importOpml(openInputStream: () -> InputStream?): OpmlImportResult

    suspend fun exportOpml(openOutputStream: () -> OutputStream?): OpmlExportResult

    fun dismissImportSummary()

    fun dismissImportError()
}

class DefaultOpmlTransferCoordinator(
    private val localDataSource: FeedLocalDataSource,
    private val opmlParser: OpmlParser,
    private val syncCoordinator: SyncCoordinator,
    private val networkMonitor: NetworkMonitor,
    private val clock: Clock,
    private val dispatcherProvider: DispatcherProvider,
    private val onSubscriptionsChanged: suspend () -> Unit = {},
) : OpmlTransferCoordinator {

    private val coordinatorScope = CoroutineScope(SupervisorJob() + dispatcherProvider.io)
    private val importMutex = Mutex()
    private val initialSyncMutex = Mutex()
    private val initialSyncPendingIds = LinkedHashSet<Long>()
    private var initialSyncTotalCount = 0
    private var initialSyncCompletedCount = 0

    private val _transferState = MutableStateFlow(OpmlTransferUiState())
    override val transferState: StateFlow<OpmlTransferUiState> = _transferState.asStateFlow()

    override fun suggestedExportFileName(zoneId: ZoneId): String =
        OpmlWriter.suggestedFileName(now = clock.now(), zoneId = zoneId)

    override fun startImport(openInputStream: () -> InputStream?) {
        coordinatorScope.launch {
            importOpml(openInputStream)
        }
    }

    override suspend fun importOpml(openInputStream: () -> InputStream?): OpmlImportResult =
        importMutex.withLock {
            _transferState.update {
                it.copy(
                    isImporting = true,
                    importProcessedOutlines = 0,
                    importSummary = null,
                    importError = null,
                )
            }

            try {
                val parseResult = withContext(dispatcherProvider.io) {
                    val stream = try {
                        openInputStream()
                    } catch (e: IOException) {
                        return@withContext OpmlParseResult.Failure(OpmlErrorCode.READ_FAILED, e.message)
                    } catch (e: SecurityException) {
                        return@withContext OpmlParseResult.Failure(OpmlErrorCode.READ_FAILED, e.message)
                    }
                    if (stream == null) {
                        return@withContext OpmlParseResult.Failure(
                            OpmlErrorCode.READ_FAILED,
                            "Unable to open OPML input stream",
                        )
                    }
                    stream.use { input ->
                        opmlParser.parse(input) { processed ->
                            _transferState.update { current ->
                                current.copy(importProcessedOutlines = processed)
                            }
                        }
                    }
                }

                when (parseResult) {
                    is OpmlParseResult.Failure -> {
                        val failure = OpmlImportResult.Failure(
                            code = parseResult.code,
                            detail = parseResult.detail,
                        )
                        _transferState.update {
                            it.copy(
                                isImporting = false,
                                importError = failure,
                            )
                        }
                        failure
                    }

                    is OpmlParseResult.Success -> {
                        val persisted = withContext(NonCancellable) {
                            persistParsedOutlines(parseResult)
                        }

                        if (persisted.importedFeedIds.isNotEmpty()) {
                            withContext(NonCancellable) {
                                onSubscriptionsChanged()
                            }
                        }

                        val shouldStartInitialSync = persisted.importedFeedIds.isNotEmpty() &&
                            networkMonitor.currentStatus().isOnline
                        if (shouldStartInitialSync) {
                            launchInitialSyncAsync(persisted.importedFeedIds)
                        }

                        val completed = OpmlImportResult.Completed(
                            importedCount = persisted.importedFeedIds.size,
                            skippedDuplicateCount = parseResult.skippedDuplicateCount + persisted.localDuplicateCount,
                            invalidCount = parseResult.invalidCount,
                            reattachedDetachedCount = persisted.reattachedDetachedCount,
                            initialSyncStarted = shouldStartInitialSync,
                            importedFeedIds = persisted.importedFeedIds,
                        )
                        _transferState.update {
                            it.copy(
                                isImporting = false,
                                importSummary = completed,
                                importError = null,
                            )
                        }
                        completed
                    }
                }
            } catch (ce: CancellationException) {
                _transferState.update { it.copy(isImporting = false) }
                throw ce
            } catch (e: IOException) {
                val failure = OpmlImportResult.Failure(OpmlErrorCode.READ_FAILED, e.message)
                _transferState.update {
                    it.copy(
                        isImporting = false,
                        importError = failure,
                    )
                }
                failure
            } catch (e: SecurityException) {
                val failure = OpmlImportResult.Failure(OpmlErrorCode.READ_FAILED, e.message)
                _transferState.update {
                    it.copy(
                        isImporting = false,
                        importError = failure,
                    )
                }
                failure
            }
        }

    override suspend fun exportOpml(openOutputStream: () -> OutputStream?): OpmlExportResult {
        val snapshot = localDataSource.inTransaction {
            val folders = localDataSource.getAllFolders()
            val feeds = localDataSource.getAllFeeds()
            folders to feeds
        }
        val folders = snapshot.first
        val feeds = snapshot.second
        if (feeds.isEmpty()) {
            return OpmlExportResult.Failure(OpmlErrorCode.NO_ACTIVE_FEEDS)
        }

        val sortedFeeds = feeds.sortedWith(
            compareBy<Feed> { it.displayTitle.lowercase(Locale.ROOT) }.thenBy { it.id },
        )
        val unfiledFeeds = sortedFeeds
            .filter { it.folderId == null }
            .map { feed -> feed.toExportFeed() }
        val feedsByFolderId = sortedFeeds
            .filter { it.folderId != null }
            .groupBy { it.folderId!! }

        val exportFolders = folders
            .sortedWith(compareBy<Folder> { it.name.lowercase(Locale.ROOT) }.thenBy { it.id })
            .mapNotNull { folder ->
                val folderFeeds = feedsByFolderId[folder.id].orEmpty().map { it.toExportFeed() }
                if (folderFeeds.isEmpty()) {
                    null
                } else {
                    OpmlExportFolder(
                        name = folder.name,
                        feeds = folderFeeds,
                    )
                }
            }

        val document = OpmlExportDocument(
            unfiledFeeds = unfiledFeeds,
            folders = exportFolders,
        )

        return withContext(dispatcherProvider.io) {
            try {
                val stream = openOutputStream()
                    ?: return@withContext OpmlExportResult.Failure(
                        code = OpmlErrorCode.WRITE_FAILED,
                        detail = "Unable to open OPML output stream",
                    )
                stream.use { output ->
                    OpmlWriter.write(
                        document = document,
                        outputStream = output,
                        createdAt = clock.now(),
                    )
                }
                OpmlExportResult.Exported(
                    feedCount = feeds.size,
                    folderCount = exportFolders.size,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: IOException) {
                OpmlExportResult.Failure(OpmlErrorCode.WRITE_FAILED, e.message)
            } catch (e: SecurityException) {
                OpmlExportResult.Failure(OpmlErrorCode.WRITE_FAILED, e.message)
            }
        }
    }

    override fun dismissImportSummary() {
        _transferState.update { it.copy(importSummary = null) }
    }

    override fun dismissImportError() {
        _transferState.update { it.copy(importError = null) }
    }

    private suspend fun persistParsedOutlines(
        parsed: OpmlParseResult.Success,
    ): PersistedImportStats = localDataSource.inTransaction {
        val now = clock.now().toEpochMilli()
        val foldersByNormalizedName = localDataSource.getAllFolders()
            .associateBy { it.normalizedName }
            .toMutableMap()
        val existingCanonicalUrls = localDataSource.getAllFeeds()
            .mapTo(HashSet()) { it.canonicalUrl }

        val importedFeedIds = mutableListOf<Long>()
        var localDuplicateCount = 0
        var reattachedDetachedCount = 0

        for (outline in parsed.outlines) {
            if (!existingCanonicalUrls.add(outline.canonicalUrl)) {
                localDuplicateCount += 1
                continue
            }

            val folderId = outline.folderName?.let { rawFolderName ->
                val normalizedName = Folder.normalizeName(rawFolderName)
                val existingFolder = foldersByNormalizedName[normalizedName]
                if (existingFolder != null) {
                    existingFolder.id
                } else {
                    val folder = Folder(
                        name = rawFolderName,
                        createdAtEpochMillis = now,
                    )
                    val insertedFolderId = localDataSource.insertFolder(folder)
                    foldersByNormalizedName[normalizedName] = folder.copy(id = insertedFolderId)
                    insertedFolderId
                }
            }

            val feed = Feed(
                canonicalUrl = outline.canonicalUrl,
                siteUrl = outline.siteUrl,
                remoteTitle = outline.title,
                customTitle = null,
                folderId = folderId,
                faviconUrl = null,
                etag = null,
                lastModified = null,
                status = FeedStatus.HEALTHY,
                consecutiveFailures = 0,
                lastSyncedAtEpochMillis = null,
                lastSuccessSyncAtEpochMillis = null,
                createdAtEpochMillis = now,
            )
            val feedId = localDataSource.insertFeed(feed)
            importedFeedIds += feedId

            // Re-attach any Detached Articles matching this Canonical Feed URL inside the same
            // Room transaction so article_fts and 3-tier deduplication stay immediately consistent.
            reattachedDetachedCount += localDataSource.reattachDetachedArticles(
                feedId = feedId,
                canonicalUrl = outline.canonicalUrl,
            )
        }

        PersistedImportStats(
            importedFeedIds = importedFeedIds,
            localDuplicateCount = localDuplicateCount,
            reattachedDetachedCount = reattachedDetachedCount,
        )
    }

    private suspend fun launchInitialSyncAsync(feedIds: List<Long>) {
        val trackedIds = initialSyncMutex.withLock {
            val newlyAdded = feedIds.filter { initialSyncPendingIds.add(it) }
            if (newlyAdded.isNotEmpty()) {
                initialSyncTotalCount += newlyAdded.size
                _transferState.update { state ->
                    state.copy(
                        initialSyncState = OpmlInitialSyncState(
                            totalCount = initialSyncTotalCount,
                            completedCount = initialSyncCompletedCount,
                        ),
                    )
                }
            }
            newlyAdded
        }
        if (trackedIds.isEmpty()) return

        coordinatorScope.launch {
            coroutineScope {
                trackedIds.forEach { feedId ->
                    launch {
                        try {
                            syncCoordinator.syncFeed(feedId)
                        } finally {
                            withContext(NonCancellable) {
                                initialSyncMutex.withLock {
                                    initialSyncPendingIds.remove(feedId)
                                    initialSyncCompletedCount += 1
                                    if (initialSyncPendingIds.isEmpty()) {
                                        initialSyncTotalCount = 0
                                        initialSyncCompletedCount = 0
                                        _transferState.update { it.copy(initialSyncState = null) }
                                    } else {
                                        _transferState.update { state ->
                                            state.copy(
                                                initialSyncState = OpmlInitialSyncState(
                                                    totalCount = initialSyncTotalCount,
                                                    completedCount = initialSyncCompletedCount,
                                                ),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun Feed.toExportFeed(): OpmlExportFeed = OpmlExportFeed(
        displayTitle = displayTitle,
        canonicalUrl = canonicalUrl,
        siteUrl = siteUrl,
    )

    private data class PersistedImportStats(
        val importedFeedIds: List<Long>,
        val localDuplicateCount: Int,
        val reattachedDetachedCount: Int,
    )
}
