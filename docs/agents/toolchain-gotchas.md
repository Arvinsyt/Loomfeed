# Toolchain Gotchas (Room 3.0.3 & Material 3 Expressive 1.5.0)

Non-obvious API differences from Room 2.x and Material 3 1.3.x that do not show up in `libs.versions.toml`:

## Room 3 (`androidx.room3:3.0.3`)

- **Paging 3 DAOs**: Any `@Database` or `@Dao` returning `PagingSource<Int, T>` requires `@DaoReturnTypeConverters(PagingSourceDaoReturnTypeConverter::class)` (`androidx.room3.paging.PagingSourceDaoReturnTypeConverter`); otherwise KSP fails with "Not sure how to convert the query result".
- **Migrations**: `androidx.room3.migration.Migration.migrate` is a `suspend fun migrate(connection: SQLiteConnection)` using `androidx.sqlite.execSQL` (not `SupportSQLiteDatabase`). `MigrationTestHelper(instrumentation, file, driver, databaseClass)` exposes `suspend` `createDatabase(version)` and `runMigrationsAndValidate(version, migrations)` returning `SQLiteConnection`. Delete the test DB in `@Before` (`instrumentation.targetContext.deleteDatabase(TEST_DB_NAME)`) when a test class has multiple migration tests; `MigrationTestHelper` does not wipe the file between tests.
- **Transactions**: Use `database.useWriterConnection { transactor -> transactor.immediateTransaction { ... } }` (`androidx.room3.useWriterConnection`, `androidx.room3.immediateTransaction`) instead of `withTransaction`. Compose nested data-layer transactions through `FeedLocalDataSource.inTransaction` (which tracks coroutine-context re-entrancy) rather than nesting raw `useWriterConnection` calls directly.
- **Bundled SQLite**: `sqlite-bundled` ships Android native `.so` binaries only; Room runtime and Paging tests belong in `src/androidTest/` (use an in-memory `FeedLocalDataSource` for Host JVM unit tests).

## Material 3 Expressive (`material3:1.5.0`)

- **`ModalBottomSheet` state**: `rememberModalBottomSheetState` is deprecated (`-Werror` fails the build). Use `rememberBottomSheetState(initialValue = SheetValue.Hidden)`—note `skipPartiallyExpanded` is removed from `rememberBottomSheetState`. When a sheet must open fully expanded, expand reactively via `LaunchedEffect(sheetState.currentValue) { if (sheetState.currentValue == SheetValue.PartiallyExpanded) sheetState.expand() }` instead of calling `expand()` on initial composition (which races with `ModalBottomSheet`'s internal `show()`).
- **Dialog / Sheet clicks in Compose UI tests**: Call `composeRule.waitForIdle()` after `performClick()` inside a `ModalBottomSheet` or `AlertDialog` before asserting plain JUnit state flags so the dialog frame finishes dispatching clicks on software-rendered emulators.
- **Dialog duplicate text in Compose UI tests**: `onNodeWithText(...)` searches both the underlying `Activity` and open `Dialog` windows; when a dialog repeats text already on screen (such as an image caption), scope assertions with `hasText(...) and hasAnyAncestor(isDialog())`.
- **Scrolling a `LazyColumn` with horizontal scrollers in Compose UI tests**: Match the list with `hasScrollToKeyAction()` instead of `hasScrollAction()` whenever children use `horizontalScroll`, `LazyRow`, or `HorizontalPager`, which also expose `ScrollBy` and fail single-node matchers.
- **Connected segmented toggles**: Use `ToggleButton` with `ButtonGroupDefaults.connectedLeadingButtonShapes()` / `connectedMiddleButtonShapes()` / `connectedTrailingButtonShapes()` and `Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)`.
- **Segmented list stacks**: Use `SegmentedListItem(onClick, onLongClick, shapes = ListItemDefaults.segmentedShapes(index, count), colors = ListItemDefaults.segmentedColors(containerColor = ...))` inside a `Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap))` (use the non-clickable overload without `onClick` for static headers).
- **Merged semantics descendants in Compose UI tests**: `NavigationBarItem` and cards using `semantics(mergeDescendants = true)` (such as `ArticleCard`) merge descendants; assert child `Badge` text or inner `testTag`s via `useUnmergedTree = true`.
- **Compose UI test rule**: Import `androidx.compose.ui.test.junit4.v2.createComposeRule` (not the deprecated non-`v2` overload, which fails `-Werror`).
- **`BasicTextField` state API**: The `BasicTextField(value, onValueChange)` overload is deprecated (`-Werror` fails the build). Use `BasicTextField(state = rememberTextFieldState(...), lineLimits = TextFieldLineLimits.SingleLine, decorator = { innerTextField -> ... })` and place placeholders inside `decorator` so TalkBack and UI test `performTextInput` target the same semantics node.

## Paging 3 & ViewModel Host JVM Testing (`androidx.paging:3.5.3`)

- **`asSnapshot()` on Host JVM**: Set `Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))` (reset in `@After`) and back in-memory fakes and empty-query branches with a real `Pager` + `PagingSource` + `InvalidatingPagingSourceFactory` rather than a hot `StateFlow`/`combine` emitting `PagingData.from(...)` or `flowOf(PagingData.empty())`, which never completes `LoadStates` and hangs `asSnapshot()` for 60s (enforced for `core/data` and `feature/` by `ArchitectureBoundariesTest`).
- **Collecting `stateIn(WhileSubscribed)` inside `runTest`**: Pass the `UnconfinedTestDispatcher` explicitly (`backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }`) or call `runCurrent()` before reading `uiState.value`; plain `backgroundScope.launch` runs on `runTest`'s `StandardTestDispatcher` even after `Dispatchers.setMain(UnconfinedTestDispatcher(...))`.

## OkHttp & MockWebServer (`4.12.1`)

- **`GET /favicon.ico` in `QueueDispatcher`**: `MockWebServer`'s default `QueueDispatcher` intercepts `GET /favicon.ico HTTP/1.1` with a synthetic 404 without dequeuing from `responseQueue`, shifting every later `enqueue(...)` response. Use a custom `Dispatcher` in any test that requests `/favicon.ico`.
- **`HEAD` responses**: OkHttp attaches an empty `ResponseBody` (`contentLength() == 0L`) to `HEAD` responses regardless of headers. Read `response.header("Content-Length")` and `response.header("Content-Type")` directly, and configure mock responses with `setHeader("Content-Length", ...)` (rather than `addHeader`, which appends beside `MockResponse`'s default `0`).

## DataStore Preferences (`androidx.datastore:1.3.0`)

- **Windows Host JVM tests**: Both `PreferenceDataStoreFactory.create(produceFile = ...)` and `createWithPath(...)` delegate to Android `FileStorage` (`FileMoves.android.kt`), which falls back to `File.renameTo()` when `Build.VERSION.SDK_INT == 0` and fails on Windows whenever overwriting an existing `.preferences_pb` file. Always create Host JVM test DataStores via `createTestPreferencesDataStore(...)` (`OkioStorage(FileSystem.SYSTEM, PreferencesSerializer)`), run them on a test-scheduler dispatcher, and await `job.cancelAndJoin()` before reopening the same file.

## Coil 3 (`coil3:3.6.3`) & WebView (`androidx.webkit:1.17.1`)

- **Freezing GIFs on frame 0 under Reduce Motion**: `coil-gif`'s `repeatCount(0)` means zero repeats (plays the animation once and stops on the last frame). Force static frame-0 decoding with `decoderFactory(BitmapFactoryDecoder.Factory())` on `ImageRequest`, and pair it with `memoryCacheKeyExtra(...)` because Coil 3 excludes `decoderFactory` from `MemoryCache.Key` (otherwise runtime Reduce Motion toggles collide with cached animated drawables).
- **`CachePolicy.DISABLED` (`only-if-cached`) in Coil 3**: On a disk-cache miss, Coil 3 `NetworkFetcher` still invokes the OkHttp client with `Cache-Control: only-if-cached, max-stale=2147483647`. `LoomfeedHttpClientFactory.createCoilClient` short-circuits `request.cacheControl.onlyIfCached` with `504` before downstream application interceptors or network I/O run.
- **`DiskCache.Builder.maxSizePercent` floor**: Coil 3 defaults `minimumMaxSizeBytes` to `10 MB` (which exceeds a 5% cap below `200 MB` free space) and requires `> 0`; pass `minimumMaxSizeBytes(1L)` when enforcing a strict percentage ceiling.
- **Offline `AsyncImage` seeding in Compose UI tests**: Writing only `editor.data` to Coil's `DiskCache` without HTTP `editor.metadata` makes `OkHttpNetworkFetcher` reject the cache entry and attempt network I/O. Seed `SingletonImageLoader.get(context).memoryCache` with `MemoryCache.Key(url)` for offline UI tests, and test `DiskCache` raw-byte readers directly via `DiskCache.openSnapshot(url)`.
- **Intercepting `#fragment` links in sandboxed `WebView`**: Chromium treats bare `href="#id"` clicks as same-document navigations and never calls `shouldOverrideUrlLoading()` (even with JavaScript disabled). Rewrite `#fragment` anchors to a distinct synthetic `.invalid` origin before `loadDataWithBaseURL` so clicks become cross-origin navigations and reliably reach `shouldOverrideUrlLoading()`.

## WorkManager (`androidx.work:2.12.0`)

- **`PeriodicWorkRequestBuilder` immediate first run**: `PeriodicWorkRequestBuilder` defaults `initialDelay` to `0` and may execute immediately on `enqueueUniquePeriodicWork`; set `setInitialDelay(...)` when enqueueing must not trigger an immediate background run (such as after subscribing or on startup reconciliation).
- **Testing `Result.success()`-collapsing workers**: When a worker intentionally returns `Result.success()` across both execution and silent-skip branches (such as `SyncWorker`), wrap its runner in `LoomfeedWorkerFactory` tests to assert the concrete domain outcome (e.g. `Executed` vs `SkippedRecentGlobalSync`) rather than inferring execution from `Result.success()` alone.

## Coroutines Testing & Android SAF

- **`withTimeout` inside `runTest` with real dispatchers**: Inside `runTest`, bare `withTimeout(...)` advances virtual test time and expires immediately before real-dispatcher work (`Dispatchers.IO`, `Dispatchers.Default`, or Room/WorkManager callbacks) completes; wrap real-time waits in `withContext(Dispatchers.Default) { withTimeout(...) { ... } }` or use `runBlocking`.
- **SAF `CreateDocument` for custom extensions (`.opml`)**: Passing `"text/xml"` or `"application/xml"` makes DocumentsUI append `.xml` onto `.opml` filenames, and some providers reject `"wt"` mode on `openOutputStream`; pass `"text/x-opml"` and fall back from `openOutputStream(uri, "wt")` to `openOutputStream(uri)`.

## AGP 9 (`9.5.3`) R8 Optimization

- **Keep rules source folder**: Enable full Release optimization with `optimization { enable = true }` and place R8 keep rules under `app/src/main/keepRules/*.keep`. `optimization { keepRules { files.add(...) } }` is deprecated in AGP 9.5.3, and `:app:minifyReleaseWithR8` rejects non-`.keep` extensions (such as `.pro`) inside `keepRules` folders.
