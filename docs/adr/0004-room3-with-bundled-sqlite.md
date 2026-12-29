# Use Room 3 with Bundled SQLite and Paging 3 for Local Persistence

Loomfeed persists **Feeds**, **Folders**, **Articles**, and **Detached Articles** using AndroidX Room 3 (`androidx.room3` with KSP) paired with `androidx.sqlite:sqlite-bundled` (`BundledSQLiteDriver`) and `room3-paging` (`androidx.paging`) for paginated article streams and search results. We chose this over Android's framework SQLite, Room 2.8, or SQLDelight to guarantee a consistent modern SQLite engine with FTS5 compiled in across all devices down to `minSdk = 24`, gain first-party `@Fts5` and coroutine/`Flow` support, and keep large local article lists memory-bounded without custom pagination plumbing.

## Considered Options

- **Room 3 (or Room 2.8) with Android framework SQLite (`AndroidSQLiteDriver`)**: Avoids shipping native SQLite `.so` binaries, but AOSP framework SQLite omits `-DSQLITE_ENABLE_FTS5` by default and ships SQLite versions older than `3.34.0` (no `trigram`) through API 33, breaking uniform offline Chinese full-text search across devices.
- **Room 2.8 (`androidx.room`) + `sqlite-bundled`**: Maintenance branch supporting `SQLiteDriver`, but lacks Room 3's `@Fts5` annotation and Kotlin-first KSP-only API surface, creating avoidable migration debt for a greenfield 2026 app.
- **SQLDelight (`2.4.x`)**: Eliminates KSP in favor of `.sq` files, but lags AGP 9 Built-in Kotlin adoption and still requires manually bridging a bundled SQLite driver on Android to guarantee FTS5 on API 24+.
- **Plain `Flow<List<...>>` without Paging 3**: Simplifies list adapters and optimistic item updates, but increases memory and diffing overhead as local **Article** histories grow across dozens of **Feeds**.

## Consequences

- Packaging `androidx.sqlite:sqlite-bundled` adds native `.so` binaries per ABI (expected ~hundreds of KB to ~1 MB), which is acceptable for a local-first reader whose core offline search depends on FTS5.
  - **Slice 0 measured `libsqliteJni.so` (`sqlite-bundled:2.7.1`) size delta**: `arm64-v8a` `1,281,456 B` (`1.22 MB`), `armeabi-v7a` `1,254,892 B` (`1.20 MB`), `x86` `1,140,764 B` (`1.09 MB`), `x86_64` `1,189,688 B` (`1.13 MB`); universal APK total `4,866,800 B` (`4.64 MB`), single-ABI delivery `~1.09–1.22 MB` (uncompressed in APK for direct mmap).
- Room 3 uses KSP (`2.3.x`) with exported `schemas/` JSON for deterministic migration testing; the initial project skeleton build must verify `androidx.room3:3.0.3` Kotlin metadata compatibility with our `Kotlin 2.2.10` baseline and `org.gradle.configuration-cache=true`, plus an API 24 emulator FTS5 smoke test (upgrading Kotlin to `2.3.x` only if Room 3 metadata requires it).
  - **Slice 0 verification**: `androidx.room3:3.0.3` (`mv=[2,1,0]`) + KSP `2.3.16` + `Kotlin 2.2.10` + `org.gradle.configuration-cache=true` compiles and reuses configuration cache cleanly without upgrading Kotlin; `io.coil-kt.coil3:3.6.3` (`mv=[2,2,0]`) transitively pulled `kotlin-stdlib:2.4.10` (`mv=[2,4,0]`), resolved by constraining `kotlin-stdlib` strictly to `2.2.20` (matching Compose `1.13.1` and `core-ktx:1.20.0`). API 24 emulator (`Android 7.0`) FTS5 smoke test passed.
- Paginated article streams (`LazyPagingItems`) are scoped to long lists (timeline, **Starred**, single **Feed**/**Folder**, and search), while subscription directories and single-**Article** reading remain plain `Flow` queries.
