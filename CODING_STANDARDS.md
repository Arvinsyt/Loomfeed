# Coding Standards

Judgement-based review standards for Loomfeed. Mechanical rules (package import boundaries, banned libraries, compiler warnings, and Android Lint) are enforced automatically by `ArchitectureBoundariesTest`, Kotlin `allWarningsAsErrors`, and `:app:lintDebug`.

## State-Driven UI & UDF

- Model transient `Snackbar` prompts and persistent errors inside immutable `UiState` with a unique `id` and explicit `onMessageShown(id)` consumption.
- Trigger `SnackbarHostState.showSnackbar` from `LaunchedEffect(message?.id)` rather than fire-and-forget `scope.launch` inside click handlers or `SharedFlow(replay = 0)`.
- Return structured `sealed interface` results for expected domain failures; keep user-facing Chinese copy in `strings.xml` and map errors in the UI layer.

## Compose Accessibility & TalkBack

- Avoid repeating visible `Text` labels in `Modifier.semantics { contentDescription = ... }` on merged nodes (such as `NavigationBarItem` or merged cards); disambiguate UI tests with semantic matchers like `hasText(...) and isSelectable()` or `testTag`.
- Mark screen and section titles with `heading()`, ignore decorative graphics (`contentDescription = null`), preserve `48.dp` touch targets, and never hard-lock `fontScale`.

## Navigation 3 State Preservation

- Keep independent per-tab `NavBackStack` instances with `rememberDecoratedNavEntries` (`rememberSaveableStateHolderNavEntryDecorator` + `rememberViewModelStoreNavEntryDecorator`) so switching top-level tabs preserves UI state and `ViewModelStore`s rather than clearing the stack.
- Cross-feature navigation passes through `@Serializable` `NavKey` destinations in `navigation/`.

## Coroutines, Concurrency & Testability

- Never swallow `CancellationException` inside `suspend` `catch` blocks; rethrow it or catch narrower exceptions.
- Inject `DispatcherProvider` and `Clock` into every database builder, DataStore factory, repository, coordinator, and `ViewModel`—including `TestAppContainer`—so unit tests execute deterministically.
- Wire `ConnectivityManager.registerDefaultNetworkCallback` so `onLost` emits `NetworkStatus.OFFLINE` directly instead of re-reading `activeNetwork`, and require both `NET_CAPABILITY_INTERNET` and `NET_CAPABILITY_VALIDATED`.

## API Surface & Domain Vocabulary

- Keep production visibility driven by production callers; avoid adding public helper functions whose only caller is a unit test.
- Use the exact entity, state, and process terms defined in `GLOSSARY.md` across types, parameters, test names, and comments, avoiding the listed `_Avoid_` synonyms.
