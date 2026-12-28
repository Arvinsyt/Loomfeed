# Build a Custom Lightweight Feed Parser Instead of Adopting a Third-Party Feed Library

Loomfeed parses RSS (2.0 and best-effort 0.9x/RDF 1.0), Atom 1.0, and JSON Feed 1.0/1.1 with an in-house lightweight parser built on Android's built-in `XmlPullParser` (with `Jsoup` lenient XML fallback for malformed documents) and `kotlinx-serialization-json`, rather than adopting a third-party feed parsing library. We chose this so **Sync** covers all three feed formats under one domain model, stays decoupled from our `OkHttp` conditional-request and permanent-redirect pipeline, and retains full control over real-world dirty data (charset sniffing, `xml:base` relative URL resolution, lenient date parsing, and namespace fallbacks) without Kotlin metadata or heavy JVM dependency lock-in.

## Considered Options

- **`prof18/RSS-Parser`**: Active Kotlin-first library with solid namespace coverage, but does not support JSON Feed, couples network fetching to its primary API (forcing string-based parsing if `ETag`/`304`/`301`/`308` are managed externally), leaves dates and `xml:base` unresolved, and targets newer Kotlin metadata (`2.4+`) incompatible with our `2.2.10` baseline.
- **`rometools/rome` (+ `rome-modules`)**: Broad historical RSS/Atom coverage, but relies on JDOM2 DOM trees, `rome.properties` reflection/classloading quirks, and non-trivial R8 keep rules on Android, while still lacking JSON Feed support.

## Consequences

- Loomfeed owns unit-test fixtures and maintenance for real-world feed quirks (encodings, HTML entities, date formats, `xml:base` stacks, and extension namespaces such as `content:encoded`, `dc:*`, `media:*`, and `itunes:*`).
- Parsing receives raw response streams directly from `OkHttp`, preserving streaming memory efficiency, strict response size caps, and clean separation between HTTP etiquette (`ETag`, `Last-Modified`, `301`/`308`) and document decoding.
- On `XmlPullParserException`, the parser can fall back directly to `Jsoup`'s lenient XML parser—already required for **Feed Discovery** and HTML sanitization—without adding another dependency.
