# Toolchain Gotchas (Room 3.0.3 & Material 3 Expressive 1.5.0)

Non-obvious API differences from Room 2.x and Material 3 1.3.x that do not show up in `libs.versions.toml`:

## Room 3 (`androidx.room3:3.0.3`)

- **Paging 3 DAOs**: Any `@Database` or `@Dao` returning `PagingSource<Int, T>` requires `@DaoReturnTypeConverters(PagingSourceDaoReturnTypeConverter::class)` (`androidx.room3.paging.PagingSourceDaoReturnTypeConverter`); otherwise KSP fails with "Not sure how to convert the query result".
- **Migrations**: `androidx.room3.migration.Migration.migrate` is a `suspend fun migrate(connection: SQLiteConnection)` using `androidx.sqlite.execSQL` (not `SupportSQLiteDatabase`). `MigrationTestHelper(instrumentation, file, driver, databaseClass)` exposes `suspend` `createDatabase(version)` and `runMigrationsAndValidate(version, migrations)` returning `SQLiteConnection`.
- **Transactions**: Use `database.useWriterConnection { transactor -> transactor.immediateTransaction { ... } }` (`androidx.room3.useWriterConnection`, `androidx.room3.immediateTransaction`) instead of `withTransaction`.
- **Bundled SQLite**: `sqlite-bundled` ships Android native `.so` binaries only; Room runtime and Paging tests belong in `src/androidTest/` (use an in-memory `FeedLocalDataSource` for Host JVM unit tests).

## Material 3 Expressive (`material3:1.5.0`)

- **`ModalBottomSheet` state**: `rememberModalBottomSheetState` is deprecated (`-Werror` fails the build). Use `rememberBottomSheetState(initialValue = SheetValue.Hidden)`—note `skipPartiallyExpanded` is removed from `rememberBottomSheetState`.
- **Connected segmented toggles**: Use `ToggleButton` with `ButtonGroupDefaults.connectedLeadingButtonShapes()` / `connectedTrailingButtonShapes()` and `Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)`.
- **Navigation badges in Compose UI tests**: `NavigationBarItem` merges descendants; assert `Badge` text via `useUnmergedTree = true`.
