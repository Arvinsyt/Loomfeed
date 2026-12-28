# Render Article Bodies with Native Compose Blocks and On-Demand Sandboxed WebView Tables

Loomfeed renders **Article** **Body** content using a hybrid pipeline: `Jsoup` sanitizes incoming HTML into clean stored markup during **Sync**, an asynchronous parser maps it into immutable block nodes rendered natively in Jetpack Compose (`LazyColumn` + `AnnotatedString` + Coil 3), and only complex `<table>` elements (containing `colspan`/`rowspan`, more than 4 columns, or more than 20 rows) open on demand in a read-only, JavaScript-disabled sandboxed `WebView` (`androidx.webkit`). We chose this over a full-page `WebView` or a pure zero-`WebView` renderer to keep zero-cold-start native scrolling, Material 3 Expressive theme/typography live updates, direct Coil offline disk-cache reuse, and XSS immunity for 95%+ of articles without sacrificing legibility on complex data tables.

## Considered Options

- **Full-page themed `AndroidView(WebView)`**: Provides native cross-paragraph text selection and arbitrary HTML/table layout out of the box, but incurs Chromium initialization overhead, breaks Compose `nestedScroll` top-bar collapsing (`WebView` does not implement `NestedScrollingChild`), forces full-page HTML reloads to update font size or theme when JavaScript is disabled, and requires bridging Coil's `DiskCache.Snapshot` lifecycle through `shouldInterceptRequest`.
- **Pure native Compose (no `WebView` at all)**: Eliminates `androidx.webkit` completely, but degrades merged-cell or wide data tables to bare links that force readers out of the app whenever an article includes structured tabular data.
- **Dual full-page rendering modes (Native + WebView toggle)**: Doubles layout maintenance, theming parity, and security hardening surface across the entire reader for marginal benefit when **Custom Tabs** already serves as the full-page original-article fallback.

## Consequences

- Loomfeed owns and unit-tests the `Jsoup` `Safelist` configuration and DOM-to-Block flattening converter, including contiguous paragraph grouping inside `LazyColumn` to mitigate Jetpack Compose's structural `SelectionContainer` + `LazyColumn` cross-item recycling limitations.
- **Sync** stores sanitized clean HTML rather than raw untrusted HTML or serialized Block ASTs, keeping downstream local FTS5 indexing free of script/tracker noise while allowing the block renderer and supported block types to evolve without database migrations.
- The on-demand table viewer must enforce defense-in-depth (`javaScriptEnabled = false`, `allowFileAccess = false`, `allowContentAccess = false`, strict CSP, and link interception delegating to the app's link handler) and never load remote pages directly.
