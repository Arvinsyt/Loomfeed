# Use Room 3 with Bundled SQLite and Paging 3 for Local Persistence

Loomfeed persists **Feeds**, **Folders**, **Articles**, and **Detached Articles** using AndroidX Room 3 (`androidx.room3` with KSP) paired with `androidx.sqlite:sqlite-bundled` (`BundledSQLiteDriver`) and `room3-paging` (`androidx.paging`) for paginated article streams and search results. We chose this over Android's framework SQLite, Room 2.8, or SQLDelight to guarantee a consistent modern SQLite engine with FTS5 compiled in across all devices down to `minSdk = 24`, gain first-party `@Fts5` and coroutine/`Flow` support, and keep large local article lists memory-bounded without custom pagination plumbing.

## Considered Options

- **Room 3 (or Room 2.8) with Android framework SQLite (`AndroidSQLiteDriver`)**: Avoids shipping native SQLite `.so` binaries, but AOSP framework SQLite omits `-DSQLITE_ENABLE_FTS5` by default and ships SQLite versions older than `3.34.0` (no `trigram`) through API 33, breaking uniform offline Chinese full-text search across devices.
- **Room 2.8 (`androidx.room`) + `sqlite-bundled`**: Maintenance branch supporting `SQLiteDriver`, but lacks Room 3's `@Fts5` annotation and Kotlin-first KSP-only API surface, creating avoidable migration debt for a greenfield 2026 app.
- **SQLDelight (`2.4.x`)**: Eliminates KSP in favor of `.sq` files, but lags AGP 9 Built-in Kotlin adoption and still requires manually bridging a bundled SQLite driver on Android to guarantee FTS5 on API 24+.
- **Plain `Flow<List<...>>` without Paging 3**: Simplifies list adapters and optimistic item updates, but increases memory and diffing overhead as local **Article** histories grow across dozens of **Feeds**.

## Consequences

- Packaging `androidx.sqlite:sqlite-bundled` adds native `.so` binaries per ABI (expected ~hundreds of KB to ~1 MB), which is acceptable for a local-first reader whose core offline search depends on FTS5.
- Room 3 uses KSP (`2.3.x`) with exported `schemas/` JSON for deterministic migration testing; the initial project skeleton build must verify `androidx.room3:3.0.3` Kotlin metadata compatibility with our `Kotlin 2.2.10` baseline and `org.gradle.configuration-cache=true`, plus an API 24 emulator FTS5 smoke test (upgrading Kotlin to `2.3.x` only if Room 3 metadata requires it).
- Paginated article streams (`LazyPagingItems`) are scoped to long lists (timeline, **Starred**, single **Feed**/**Folder**, and search), while subscription directories and single-**Article** reading remain plain `Flow` queries.
