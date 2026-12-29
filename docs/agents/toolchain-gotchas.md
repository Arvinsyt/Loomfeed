# Toolchain Gotchas (Room 3.0.3 & Material 3 Expressive 1.5.0)

Non-obvious API differences from Room 2.x and Material 3 1.3.x that do not show up in `libs.versions.toml`:

## Room 3 (`androidx.room3:3.0.3`)

- **Paging 3 DAOs**: Any `@Database` or `@Dao` returning `PagingSource<Int, T>` requires `@DaoReturnTypeConverters(PagingSourceDaoReturnTypeConverter::class)` (`androidx.room3.paging.PagingSourceDaoReturnTypeConverter`); otherwise KSP fails with "Not sure how to convert the query result".
- **Migrations**: `androidx.room3.migration.Migration.migrate` is a `suspend fun migrate(connection: SQLiteConnection)` using `androidx.sqlite.execSQL` (not `SupportSQLiteDatabase`). `MigrationTestHelper(instrumentation, file, driver, databaseClass)` exposes `suspend` `createDatabase(version)` and `runMigrationsAndValidate(version, migrations)` returning `SQLiteConnection`. Delete the test DB in `@Before` (`instrumentation.targetContext.deleteDatabase(TEST_DB_NAME)`) when a test class has multiple migration tests; `MigrationTestHelper` does not wipe the file between tests.
- **Transactions**: Use `database.useWriterConnection { transactor -> transactor.immediateTransaction { ... } }` (`androidx.room3.useWriterConnection`, `androidx.room3.immediateTransaction`) instead of `withTransaction`.
- **Bundled SQLite**: `sqlite-bundled` ships Android native `.so` binaries only; Room runtime and Paging tests belong in `src/androidTest/` (use an in-memory `FeedLocalDataSource` for Host JVM unit tests).

## Material 3 Expressive (`material3:1.5.0`)

- **`ModalBottomSheet` state**: `rememberModalBottomSheetState` is deprecated (`-Werror` fails the build). Use `rememberBottomSheetState(initialValue = SheetValue.Hidden)`—note `skipPartiallyExpanded` is removed from `rememberBottomSheetState`. When a sheet must open fully expanded, expand reactively via `LaunchedEffect(sheetState.currentValue) { if (sheetState.currentValue == SheetValue.PartiallyExpanded) sheetState.expand() }` instead of calling `expand()` on initial composition (which races with `ModalBottomSheet`'s internal `show()`).
- **Dialog / Sheet clicks in Compose UI tests**: Call `composeRule.waitForIdle()` after `performClick()` inside a `ModalBottomSheet` or `AlertDialog` before asserting plain JUnit state flags so the dialog frame finishes dispatching clicks on software-rendered emulators.
- **Scrolling a `LazyColumn` with horizontal scrollers in Compose UI tests**: Match the list with `hasScrollToKeyAction()` instead of `hasScrollAction()` whenever children use `horizontalScroll`, `LazyRow`, or `HorizontalPager`, which also expose `ScrollBy` and fail single-node matchers.
- **Connected segmented toggles**: Use `ToggleButton` with `ButtonGroupDefaults.connectedLeadingButtonShapes()` / `connectedTrailingButtonShapes()` and `Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)`.
- **Segmented list stacks**: Use `SegmentedListItem(onClick, onLongClick, shapes = ListItemDefaults.segmentedShapes(index, count), colors = ListItemDefaults.segmentedColors(containerColor = ...))` inside a `Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap))` (use the non-clickable overload without `onClick` for static headers).
- **Navigation badges in Compose UI tests**: `NavigationBarItem` merges descendants; assert `Badge` text via `useUnmergedTree = true`.

## Paging 3 & ViewModel Host JVM Testing (`androidx.paging:3.5.3`)

- **`asSnapshot()` on Host JVM**: Set `Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))` (reset in `@After`) and back in-memory fakes with a real `Pager` + `PagingSource` + `InvalidatingPagingSourceFactory` rather than a hot `StateFlow`/`combine` emitting `PagingData.from(...)`, which never completes `LoadStates` and hangs `asSnapshot()` for 60s.
- **Collecting `stateIn(WhileSubscribed)` inside `runTest`**: Pass the `UnconfinedTestDispatcher` explicitly (`backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }`) or call `runCurrent()` before reading `uiState.value`; plain `backgroundScope.launch` runs on `runTest`'s `StandardTestDispatcher` even after `Dispatchers.setMain(UnconfinedTestDispatcher(...))`.

## OkHttp & MockWebServer (`4.12.1`)

- **`GET /favicon.ico` in `QueueDispatcher`**: `MockWebServer`'s default `QueueDispatcher` intercepts `GET /favicon.ico HTTP/1.1` with a synthetic 404 without dequeuing from `responseQueue`, shifting every later `enqueue(...)` response. Use a custom `Dispatcher` in any test that requests `/favicon.ico`.
- **`HEAD` responses**: OkHttp attaches an empty `ResponseBody` (`contentLength() == 0L`) to `HEAD` responses regardless of headers. Read `response.header("Content-Length")` and `response.header("Content-Type")` directly, and configure mock responses with `setHeader("Content-Length", ...)` (rather than `addHeader`, which appends beside `MockResponse`'s default `0`).
