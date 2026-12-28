# Use Application-Level CJK Pretokenization with FTS5 unicode61 for Local Search

Loomfeed implements offline full-text search over **Articles** using a dedicated SQLite FTS5 virtual table (`article_fts`) with the `unicode61` tokenizer, where Kotlin code normalizes indexed text and search queries by space-separating individual CJK characters while keeping contiguous Latin/alphanumeric words intact and wrapping multi-character CJK runs as exact FTS5 phrases. We chose this over FTS5's built-in `trigram` tokenizer with `LIKE` fallback or a native C/Rust tokenizer extension so that 1-, 2-, and 3+-character Chinese queries and mixed Chinese–English queries all hit the FTS5 inverted index with uniform BM25 ranking and zero NDK packaging overhead.

## Considered Options

- **Room 3 `@Fts5(TOKENIZER_TRIGRAM)` with `LIKE` fallback for 1–2 character terms**: Minimal indexing code, but SQLite's `trigram` tokenizer cannot match queries shorter than 3 characters, forcing high-frequency 2-character Chinese terms (e.g., `安卓`, `开源`, `模型`) and short English acronyms (e.g., `AI`) onto unranked full-table `LIKE` scans.
- **Custom native C/Rust FTS5 tokenizer extension (`simple` / `jieba`) via `BundledSQLiteDriver.addExtension`**: Delivers dictionary-based Chinese word segmentation, but requires building and shipping multi-ABI native binaries and dictionary assets—disproportionate maintenance and APK size cost for a single-developer MVP.
- **Plain SQL `LIKE '%query%'` without FTS5**: Simplest schema, but degrades to full-table scans over article bodies as local history grows and provides no relevance ranking.

## Consequences

- `article_fts` stores pretokenized columns (`titleTokens`, `feedTitleTokens`, `authorTokens`, `bodyTokens`) rather than referencing raw columns via an external-content FTS5 table; all **Article** inserts, updates, deletions, retention purges, **Detached Article** re-attachments, and **Feed** **Display Title** changes must synchronize `article_fts` within the same Room transaction.
- `articles` persists a clean `bodyPlainText` column alongside sanitized `bodyHtml` so search result snippets and keyword highlights are computed directly on natural text in Kotlin without exposing inserted CJK spaces or invoking SQLite's `snippet()` on pretokenized text.
- User search queries must be normalized and escaped into safe FTS5 literal phrases/prefix terms before binding to `MATCH` so punctuation or reserved operators (`"`, `*`, `-`, `OR`, `NOT`) cannot trigger SQLite syntax errors.
