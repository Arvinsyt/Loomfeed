package com.arvinsyt.loomfeed.core.data

import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.BackgroundSyncInterval
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedStatus
import com.arvinsyt.loomfeed.core.model.Folder
import com.arvinsyt.loomfeed.core.model.NetworkStatus
import com.arvinsyt.loomfeed.core.model.OpmlExportErrorCode
import com.arvinsyt.loomfeed.core.model.OpmlExportResult
import com.arvinsyt.loomfeed.core.model.OpmlImportErrorCode
import com.arvinsyt.loomfeed.core.model.OpmlImportResult
import com.arvinsyt.loomfeed.core.model.OpmlInitialSyncState
import com.arvinsyt.loomfeed.core.network.FeedFetchResult
import com.arvinsyt.loomfeed.core.network.FeedFetcher
import com.arvinsyt.loomfeed.testing.FakeClock
import com.arvinsyt.loomfeed.testing.FakeNetworkMonitor
import com.arvinsyt.loomfeed.testing.InMemoryFeedLocalDataSource
import com.arvinsyt.loomfeed.testing.RecordedScheduleAction
import com.arvinsyt.loomfeed.testing.RecordingBackgroundSyncScheduler
import com.arvinsyt.loomfeed.testing.TestAppContainer
import com.arvinsyt.loomfeed.testing.TestDispatcherProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class OpmlTransferCoordinatorTest {

    @Test
    fun importOpml_onlineReattachesDetachedSkipsDuplicatesAndRunsNonBlockingInitialSyncOnlyForNewFeeds() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val clock = FakeClock(Instant.parse("2027-01-02T04:00:00Z"))
        val local = InMemoryFeedLocalDataSource()
        val networkMonitor = FakeNetworkMonitor(NetworkStatus.UNMETERED)
        val scheduler = RecordingBackgroundSyncScheduler()

        val existingFolderId = local.insertFolder(
            Folder(name = "Tech / Android", createdAtEpochMillis = 500L),
        )
        local.insertFeed(
            Feed(
                canonicalUrl = "https://existing.example.com/feed.xml",
                remoteTitle = "已存在源",
                folderId = existingFolderId,
                createdAtEpochMillis = 500L,
            ),
        )

        // Detached starred article waiting to be re-attached on OPML re-subscription
        val detachedArticleId = local.insertArticles(
            listOf(
                Article(
                    feedId = null,
                    originFeedTitle = "旧源标题",
                    originCanonicalUrl = "https://reattach.example.com/feed.xml",
                    originSiteUrl = "https://reattach.example.com/",
                    remoteId = "guid-reattach-1",
                    canonicalLink = "https://reattach.example.com/posts/1",
                    contentFingerprint = "fp-1",
                    title = "已收藏的脱钩文章",
                    author = "作者",
                    summary = "摘要",
                    bodyHtml = "<p>正文</p>",
                    bodyPlainText = "正文",
                    fetchedAtEpochMillis = 400L,
                    effectiveDateEpochMillis = 400L,
                    isRead = true,
                    readAtEpochMillis = 450L,
                    isStarred = true,
                    starredAtEpochMillis = 460L,
                ),
            ),
        ).single()

        val gateFeedA = CompletableDeferred<Unit>()
        val gateFeedB = CompletableDeferred<Unit>()
        val fetchedUrls = mutableListOf<String>()
        val fakeFetcher = object : FeedFetcher {
            override suspend fun fetch(
                url: String,
                etag: String?,
                lastModified: String?,
            ): FeedFetchResult {
                fetchedUrls += url
                when (url) {
                    "https://reattach.example.com/feed.xml" -> {
                        gateFeedA.await()
                        val rss = """
                            <?xml version="1.0" encoding="UTF-8"?>
                            <rss version="2.0"><channel><title>重连源远端标题</title>
                              <item>
                                <guid>guid-reattach-1</guid>
                                <title>已收藏的脱钩文章（更新）</title>
                                <link>https://reattach.example.com/posts/1</link>
                                <description>正文</description>
                              </item>
                              <item>
                                <guid>guid-new-2</guid>
                                <title>全新文章</title>
                                <link>https://reattach.example.com/posts/2</link>
                                <description>新内容</description>
                              </item>
                            </channel></rss>
                        """.trimIndent()
                        return FeedFetchResult.Success(
                            canonicalUrlAfterPermanentRedirects = url,
                            bytes = rss.toByteArray(),
                            contentTypeCharset = "UTF-8",
                            etag = "\"e1\"",
                            lastModified = null,
                        )
                    }

                    "https://fresh.example.com/atom.xml" -> {
                        gateFeedB.await()
                        val atom = """
                            <?xml version="1.0" encoding="UTF-8"?>
                            <feed xmlns="http://www.w3.org/2005/Atom">
                              <title>全新订阅</title>
                              <entry>
                                <id>atom-1</id>
                                <title>首篇文章</title>
                                <link href="https://fresh.example.com/1"/>
                                <summary>摘要内容</summary>
                              </entry>
                            </feed>
                        """.trimIndent()
                        return FeedFetchResult.Success(
                            canonicalUrlAfterPermanentRedirects = url,
                            bytes = atom.toByteArray(),
                            contentTypeCharset = "UTF-8",
                            etag = null,
                            lastModified = null,
                        )
                    }

                    else -> error("Unexpected fetch for URL: $url")
                }
            }
        }

        val container = TestAppContainer(
            clock = clock,
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            networkMonitor = networkMonitor,
            feedLocalDataSource = local,
            backgroundSyncScheduler = scheduler,
            feedFetcherOverride = fakeFetcher,
        )

        val opml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <opml version="2.0">
              <body>
                <outline text="tech">
                  <outline text="android">
                    <outline text="重连订阅源" xmlUrl="https://reattach.example.com/feed.xml" htmlUrl="https://reattach.example.com/" />
                    <outline text="重复本地源" xmlUrl="https://existing.example.com/feed.xml" />
                    <outline text="文件内重复" xmlUrl="https://reattach.example.com/feed.xml" />
                  </outline>
                </outline>
                <outline text="仅含重复源的分组">
                  <outline text="重复源" xmlUrl="https://existing.example.com/feed.xml" />
                </outline>
                <outline text="空分组" />
                <outline text="无效源" xmlUrl="not-a-url" />
                <outline text="未分组新源" xmlUrl="https://fresh.example.com/atom.xml" />
              </body>
            </opml>
        """.trimIndent()

        // Import returns immediately (non-blocking) while initial sync is still gated!
        val result = container.opmlTransferCoordinator.importOpml {
            ByteArrayInputStream(opml.toByteArray(Charsets.UTF_8))
        }

        val completed = result as OpmlImportResult.Completed
        assertEquals(2, completed.importedCount)
        assertEquals(3, completed.skippedDuplicateCount) // 1 in-file dup + 2 local dups
        assertEquals(1, completed.invalidCount)
        assertEquals(1, completed.reattachedDetachedCount)
        assertTrue(completed.initialSyncStarted)

        // Existing case-insensitive folder "Tech / Android" reused; empty & dup-only folders NOT created
        val allFolders = local.getAllFolders()
        assertEquals(1, allFolders.size)
        assertEquals("Tech / Android", allFolders.single().name)

        // Detached article was re-attached in the same import transaction BEFORE initial sync ran
        val reattachedBeforeSync = local.snapshotArticles().single { it.id == detachedArticleId }
        val reattachedFeed = local.getFeedByCanonicalUrl("https://reattach.example.com/feed.xml")!!
        assertEquals(reattachedFeed.id, reattachedBeforeSync.feedId)
        assertNull(reattachedBeforeSync.originCanonicalUrl)
        assertEquals(existingFolderId, reattachedFeed.folderId)
        assertEquals(FeedStatus.HEALTHY, reattachedFeed.status)

        // Initial sync progress is immediately visible while fetches are in-flight
        assertEquals(
            OpmlInitialSyncState(totalCount = 2, completedCount = 0),
            container.opmlTransferCoordinator.transferState.value.initialSyncState,
        )
        assertEquals(
            listOf(RecordedScheduleAction.Keep(BackgroundSyncInterval.HOURS_1, wifiOnly = false)),
            scheduler.actions,
        )

        // Complete first feed sync -> progress advances to 1/2
        gateFeedA.complete(Unit)
        runCurrent()
        assertEquals(
            OpmlInitialSyncState(totalCount = 2, completedCount = 1),
            container.opmlTransferCoordinator.transferState.value.initialSyncState,
        )

        // Complete second feed sync -> progress clears to null
        gateFeedB.complete(Unit)
        advanceUntilIdle()
        assertNull(container.opmlTransferCoordinator.transferState.value.initialSyncState)

        // Only the 2 newly imported feeds were synced (NOT existing.example.com)
        assertEquals(
            setOf("https://reattach.example.com/feed.xml", "https://fresh.example.com/atom.xml"),
            fetchedUrls.toSet(),
        )

        // Re-attached article was deduplicated cleanly on initial sync (preserved Starred & Read)
        val reattachedFeedArticles = local.snapshotArticles().filter { it.feedId == reattachedFeed.id }
        assertEquals(2, reattachedFeedArticles.size)
        val keptStarred = reattachedFeedArticles.single { it.id == detachedArticleId }
        assertTrue(keptStarred.isStarred)
        assertTrue(keptStarred.isRead)
        assertEquals("已收藏的脱钩文章（更新）", keptStarred.title)
    }

    @Test
    fun importOpml_offlineKeepsFeedsHealthyAndSilentlyDefersInitialSync() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val local = InMemoryFeedLocalDataSource()
        val networkMonitor = FakeNetworkMonitor(NetworkStatus.OFFLINE)
        var fetchInvocations = 0
        val fakeFetcher = object : FeedFetcher {
            override suspend fun fetch(url: String, etag: String?, lastModified: String?): FeedFetchResult {
                fetchInvocations += 1
                error("Offline import must not invoke FeedFetcher")
            }
        }
        val container = TestAppContainer(
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            networkMonitor = networkMonitor,
            feedLocalDataSource = local,
            feedFetcherOverride = fakeFetcher,
        )

        val opml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <opml version="2.0">
              <body>
                <outline text="离线源" xmlUrl="https://offline.example.com/feed.xml" />
              </body>
            </opml>
        """.trimIndent()

        val result = container.opmlTransferCoordinator.importOpml {
            ByteArrayInputStream(opml.toByteArray(Charsets.UTF_8))
        }
        advanceUntilIdle()

        val completed = result as OpmlImportResult.Completed
        assertEquals(1, completed.importedCount)
        assertFalse(completed.initialSyncStarted)
        assertNull(container.opmlTransferCoordinator.transferState.value.initialSyncState)
        assertNull(container.opmlTransferCoordinator.transferState.value.importError)
        assertEquals(0, fetchInvocations)

        val feed = local.getFeedByCanonicalUrl("https://offline.example.com/feed.xml")
        assertNotNull(feed)
        assertEquals(FeedStatus.HEALTHY, feed!!.status)
        assertEquals(0, feed.consecutiveFailures)
        assertNull(feed.lastSyncedAtEpochMillis)
    }

    @Test
    fun importOpml_surfacesReadAndProviderRuntimeFailuresAndAlwaysResetsImportingFlag() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val container = TestAppContainer(
            dispatcherProvider = TestDispatcherProvider(dispatcher),
        )

        val ioResult = container.opmlTransferCoordinator.importOpml {
            throw IOException("Storage disconnected")
        }

        val ioFailure = ioResult as OpmlImportResult.Failure
        assertEquals(OpmlImportErrorCode.READ_FAILED, ioFailure.code)
        assertFalse(container.opmlTransferCoordinator.transferState.value.isImporting)
        assertEquals(ioFailure, container.opmlTransferCoordinator.transferState.value.importError)

        val providerResult = container.opmlTransferCoordinator.importOpml {
            throw IllegalArgumentException("Broken SAF DocumentsProvider URI")
        }
        val providerFailure = providerResult as OpmlImportResult.Failure
        assertEquals(OpmlImportErrorCode.READ_FAILED, providerFailure.code)
        assertFalse(container.opmlTransferCoordinator.transferState.value.isImporting)
        assertEquals(providerFailure, container.opmlTransferCoordinator.transferState.value.importError)
    }

    @Test
    fun exportOpml_failsWhenZeroFeedsAndRoundTripsDisplayTitleFoldersAndUnfiled() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val localSource = InMemoryFeedLocalDataSource()
        val containerA = TestAppContainer(
            clock = FakeClock(Instant.parse("2027-01-02T10:00:00Z")),
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            networkMonitor = FakeNetworkMonitor(NetworkStatus.OFFLINE),
            feedLocalDataSource = localSource,
        )

        val emptyExport = containerA.opmlTransferCoordinator.exportOpml { ByteArrayOutputStream() }
        assertEquals(OpmlExportResult.Failure(OpmlExportErrorCode.NO_ACTIVE_FEEDS), emptyExport)

        val folderId = localSource.insertFolder(Folder(name = "深度阅读", createdAtEpochMillis = 100L))
        localSource.insertFolder(Folder(name = "空分组", createdAtEpochMillis = 101L))
        localSource.insertFeed(
            Feed(
                canonicalUrl = "https://unfiled.example.com/rss.xml",
                siteUrl = "https://unfiled.example.com/",
                remoteTitle = "远端未分组",
                customTitle = "我的未分组标题",
                folderId = null,
                createdAtEpochMillis = 102L,
            ),
        )
        localSource.insertFeed(
            Feed(
                canonicalUrl = "https://foldered.example.com/atom.xml",
                siteUrl = "https://foldered.example.com/",
                remoteTitle = "远端技术博客",
                customTitle = null,
                folderId = folderId,
                createdAtEpochMillis = 103L,
            ),
        )

        val exportedBytes = ByteArrayOutputStream()
        val exportResult = containerA.opmlTransferCoordinator.exportOpml { exportedBytes }
        assertEquals(OpmlExportResult.Exported(feedCount = 2), exportResult)

        // Import exported OPML into a completely fresh container B (offline) and verify directory structure
        val localTarget = InMemoryFeedLocalDataSource()
        val containerB = TestAppContainer(
            clock = FakeClock(Instant.parse("2027-01-02T11:00:00Z")),
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            networkMonitor = FakeNetworkMonitor(NetworkStatus.OFFLINE),
            feedLocalDataSource = localTarget,
        )
        val reimport = containerB.opmlTransferCoordinator.importOpml {
            ByteArrayInputStream(exportedBytes.toByteArray())
        } as OpmlImportResult.Completed

        assertEquals(2, reimport.importedCount)
        assertEquals(0, reimport.skippedDuplicateCount)
        assertEquals(0, reimport.invalidCount)
        assertEquals(listOf("深度阅读"), localTarget.getAllFolders().map { it.name })

        val targetUnfiled = localTarget.getFeedByCanonicalUrl("https://unfiled.example.com/rss.xml")!!
        assertNull(targetUnfiled.folderId)
        assertEquals("我的未分组标题", targetUnfiled.displayTitle)
        assertEquals("https://unfiled.example.com/", targetUnfiled.siteUrl)

        val targetFoldered = localTarget.getFeedByCanonicalUrl("https://foldered.example.com/atom.xml")!!
        assertNotNull(targetFoldered.folderId)
        assertEquals("远端技术博客", targetFoldered.displayTitle)
        assertEquals("https://foldered.example.com/", targetFoldered.siteUrl)
    }
}
