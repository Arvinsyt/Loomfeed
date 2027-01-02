# Coding Standards

Judgement-based review standards for Loomfeed. Mechanical rules (package import boundaries, banned libraries, direct system clock calls, compiler warnings, and Android Lint including `UnusedResources`) are enforced automatically by `ArchitectureBoundariesTest`, Kotlin `allWarningsAsErrors`, and `:app:lintDebug`.

## State-Driven UI & UDF

- Model transient `Snackbar` prompts and persistent errors inside immutable `UiState` with a unique `id` and explicit `onMessageShown(id)` consumption.
- Trigger `SnackbarHostState.showSnackbar` from `LaunchedEffect(message?.id)` rather than fire-and-forget `scope.launch` inside click handlers or `SharedFlow(replay = 0)`.
- When hiding a top-level `SnackbarHost` on secondary routes, gate top-level snackbar `LaunchedEffect`s on route visibility and forward cross-screen `ViewModel` messages to the active mounted `SnackbarHost` so `showSnackbar` never suspends on an unmounted host.
- When an action triggered inside an open `ModalBottomSheet` keeps the sheet open on failure or offline interception, render feedback inline in the sheet state rather than emitting a `Scaffold` `Snackbar` (which displays behind the sheet's dialog window).
- Inside `ViewModel` submit actions that rely on state sanitized by `combine` (such as a selected `Folder` ID validated against live folders), read from `uiState.value` rather than raw `localState.value` so concurrent deletions cannot wedge submission.
- In `ActivityResult` callbacks returning from external system activities (such as SAF `CreateDocument` / `OpenDocument`), guard only on local in-flight busy flags rather than short-circuiting on `WhileSubscribed` `uiState` preconditions (which reset to default `initialValue` across Activity/process recreation), and let the repository or coordinator validate storage preconditions authoritatively.
- When deriving an open modal or sheet's `UiState` inside `combine` from live repository flows, validate the entity's precondition (such as `status == FeedStatus.FAILING`) in addition to existence so concurrent background updates dismiss stale sheets automatically.
- Return structured `sealed interface` results for expected domain failures; keep user-facing Chinese copy in `strings.xml` and map errors in the UI layer.
- Treat Compose `TextFieldState` as the single UI source of truth: push edits one-way to the `ViewModel` via `snapshotFlow { state.text.toString() }` and clear imperatively with `clearText()`, rather than mirroring async `StateFlow` text back inside `LaunchedEffect` (which races with fast typing and cancels active Chinese IME composition).
- Drive live relative-time labels (`formatRelativeTime`) from a state timestamp refreshed inside `repeatOnLifecycle(Lifecycle.State.STARTED)` (on resume plus a 1-minute tick) and on data updates, rather than capturing `clock.now()` once at parent composition or inside `remember(dataKey)`.

## Compose Accessibility, TalkBack & Image Fallbacks

- Avoid repeating visible `Text` labels in `Modifier.semantics { contentDescription = ... }` on merged nodes (such as `NavigationBarItem` or merged cards); disambiguate UI tests with semantic matchers like `hasText(...) and isSelectable()` or `testTag`.
- Inside `mergeDescendants = true` cards, silence purely decorative text/monograms with `clearAndSetSemantics {}` and expose explicit `contentDescription` on visual-only status indicators (such as unread dots) so TalkBack preserves state distinctions.
- Mark screen and section titles with `heading()`, ignore decorative graphics (`contentDescription = null`), preserve `48.dp` touch targets, and never hard-lock `fontScale`.
- When a thumbnail slot is specified to collapse when absent, handle `AsyncImage.onError` so load failures and offline cache misses collapse cleanly instead of leaving an empty placeholder box.
- In `ModalBottomSheet`s combining a variable-length list with a bottom primary action button, bound the list with `weight(1f, fill = false)` (and use a single-row `LazyRow` for chip pickers) so small viewports and large `fontScale` keep the primary button visible and clickable.

## Compose Gestures & Expressive Motion

- Wrap custom `pointerInput` (`awaitEachGesture`) drag loops in `try { ... } finally { ... }` so pointer cancellation (e.g., OS `ACTION_CANCEL` or key restart) always returns translated content to its resting offset.
- Update active drag offsets synchronously on a `MutableFloatState` (cancelling any in-flight spring job on re-grab and anchoring from the current offset) rather than launching `Animatable.snapTo` coroutines per move event; latch single-shot threshold haptics per gesture so boundary jitter cannot re-fire them.
- In custom `awaitEachGesture` drag loops coexisting with `detectTapGestures` or a parent `HorizontalPager`, wait past `viewConfiguration.touchSlop` before consuming single-finger moves; for continuous mid-drag edge handoff, forward horizontal overflow via `pagerState.dispatchRawDelta(...)` and settle on release instead of relying on passive unconsumption.
- Track and cancel every animated transform `Job` (such as double-tap zoom) on re-grab, reset, or page switch, and clamp scale/offset on every frame of underdamped `MotionScheme.expressive()` spatial springs so overshoot never shrinks below `1f` or exceeds pan bounds.
- When snapping back with underdamped `MotionScheme.expressive()` spatial springs, gate directional reveal backgrounds on the active gesture direction so spring overshoot past `0f` cannot flash the opposite edge's reveal content.
- When building `remember`-cached objects that hold event callbacks (such as `AnnotatedString` `LinkAnnotation.Clickable`), read callbacks through `rememberUpdatedState` instead of closing over raw lambda parameters so parent recompositions never invoke stale handlers.
- When coordinating programmatic `LazyListState.scrollToItem` (silent restore or live typography re-anchoring) with `snapshotFlow` observers, seed anchor state immediately after restore, gate observers on `!isParsing` and settled layout keys, and scroll evicted anchor indices back into view before measuring new heights on layout shrink.
- Key reused per-entity feedback `Animatable`s (such as reader toolbar toggle pulses) on entity identity and reset them to resting scale in `finally` and under Reduce Motion; avoid keying entrance `remember { Animatable(...) }` on runtime-observable flags such as `reduceMotion`, and read live flags inside long-lived `pointerInput` blocks via `rememberUpdatedState`.

## Navigation 3 State Preservation

- Keep independent per-tab `NavBackStack` instances with `rememberDecoratedNavEntries` (`rememberSaveableStateHolderNavEntryDecorator` + `rememberViewModelStoreNavEntryDecorator`) so switching top-level tabs preserves UI state and `ViewModelStore`s rather than clearing the stack.
- Guard `NavBackStack.add(target)` with `backStack.lastOrNull() != target` so rapid double-taps cannot push duplicate `NavKey` entries.
- Consume one-shot UI triggers (such as scroll-to-section or focus requests) via an explicit callback once handled; leaving a non-zero trigger key in parent state replays its `LaunchedEffect` every time `NavDisplay` re-enters the destination and overwrites saved scroll state.
- Cross-feature navigation passes through `@Serializable` `NavKey` destinations in `navigation/`.
- Place top-level tab `Scaffold` chrome inside each top-level tab `NavEntry` so `NavDisplay` transitions full-screen scenes cleanly during Predictive Back and push/pop animations, rather than gating an outer `Scaffold`'s top/bottom bars on `backStack.size <= 1`.

## Coroutines, Concurrency & Text Safety

- Never swallow `CancellationException` inside `suspend` `catch` blocks; rethrow it or catch narrower exceptions.
- Run shared in-flight `Deferred` jobs (such as `SyncCoordinator` per-feed syncs) in an independent `SupervisorJob` scope so cancelling one caller does not abort attached callers; reset busy flags (`isSyncing`, `isSubmitting`, `isImporting`) inside `finally` across both `ViewModel`s and coordinators—especially any flag backing a non-dismissible progress dialog—and catch `ContentResolver`/SAF `RuntimeException`s (`IllegalArgumentException`, `IllegalStateException`) alongside `IOException` and `SecurityException`.
- Shield confirmed multi-step mutations in secondary-route `ViewModel`s (such as shortening retention policy + immediate Room cleanup, or clearing disk cache) with `CoroutineStart.UNDISPATCHED` + `withContext(NonCancellable)` or an app-scoped `SupervisorJob` scope so pressing Back immediately after confirmation cannot cancel the work mid-flight.
- When a `ViewModel` persists debounced state that must also flush or clear on `onCleared()` or boundary events (such as **Reading Progress**), serialize all writes and clears through a single `Mutex` and per-entity monotonic generation counter on an injected-dispatcher scope so immediate back-navigation cannot drop clears and stale writes cannot overwrite newer clears or **Sync** resets.
- When a `Mutex` serializes state-dependent side effects (such as WorkManager scheduling or cancellation), read the deciding state inside the same `mutex.withLock` block as the side effect so concurrent mutations cannot cause stale TOCTOU overwrites.
- Inject `DispatcherProvider` and `Clock` into every database builder, DataStore factory, repository, coordinator, and `ViewModel`—including `TestAppContainer`—so unit tests execute deterministically.
- Wire `ConnectivityManager.registerDefaultNetworkCallback` so `onLost` emits `NetworkStatus.OFFLINE` directly instead of re-reading `activeNetwork`, and require both `NET_CAPABILITY_INTERNET` and `NET_CAPABILITY_VALIDATED`.
- When nesting concurrency permits (such as per-host and global `Semaphore`s), acquire the narrower per-resource permit before the global permit so queued work for one resource cannot hold global slots and starve others.
- When scanning bounded streams (such as `5 MB` feeds/OPML or `1 MB` HTML `<head>`), match boundary markers with a fixed-size overlap window instead of copying `ByteArrayOutputStream.toByteArray()` inside the read loop.
- Iterate by Unicode code points (`codePointAt` + `Character.charCount`), not UTF-16 `Char`, whenever filtering or sanitizing feed or user text so emojis and supplementary CJK characters survive intact.
- Reserve zero-width space (`\u200B`) URL soft-breaking for non-selectable text surfaces; inside `SelectionContainer`, wrap long URLs with `LineBreak.Simple` so clipboard copies remain clean and valid.
- Stored `bodyHtml` is sanitized during **Sync** against `xml:base`, `feed.canonicalUrl`, or an empty base URL, which may differ from `article.canonicalLink`; read-time HTML and link consumers (AST parsing, sandboxed table link interception) must tolerate same-host base differences and bare `#fragment` anchors rather than requiring exact `canonicalLink` prefix equality.
- When wiring a newly populated derived table or index (such as `article_fts`) over an existing Room table on a shipped schema version, provide a migration or idempotent lazy backfill so pre-existing rows from earlier installs stay searchable and consistent.

## Android Platform & Dialog Lifecycles

- Whenever a manifest permission is declared with `maxSdkVersion` for `minSdk = 24` compatibility (e.g. `WRITE_EXTERNAL_STORAGE` on API 24–28), wire the runtime permission request and denial feedback path in the calling UI route.
- Fullscreen `Dialog(properties = DialogProperties(decorFitsSystemWindows = false))` overlays must sync `WindowInsetsControllerCompat` light/dark status and navigation bar icon appearance to the dialog's surface luminance and restore the previous values on dispose.
- Gate once-per-process cold-start hooks (such as startup idle maintenance) with a process-scoped `AtomicBoolean` in `AppContainer` rather than `savedInstanceState == null` in `Activity.onCreate`, so cold starts restored after Android process death still run while configuration changes stay skipped.
- Latch initial `ModalBottomSheet` focus transfer once per entity when observing `sheetState.currentValue` so expanding or dragging the sheet does not re-steal focus; wait for `hostView.hasWindowFocus()` before restoring focus after sheet dismissal, and animate explicit Close buttons via `sheetState.hide()` before invoking `onDismissRequest()`.

## API Surface & Domain Vocabulary

- Keep production visibility driven by production callers; avoid adding public helper functions or test-only no-op doubles in `src/main` whose only caller is a test.
- Use the exact entity, state, and process terms defined in `GLOSSARY.md` across types, parameters, test names, comments, and `strings.xml`, avoiding the listed `_Avoid_` synonyms.
