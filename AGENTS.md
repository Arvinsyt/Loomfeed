## Agent skills

### Issue tracker

Issues and specs are tracked in GitHub Issues (`Arvinsyt/Loomfeed`) via `gh`. See `docs/agents/issue-tracker.md`.

### Triage labels

Default five-role triage vocabulary (`needs-triage`, `needs-info`, `ready-for-agent`, `ready-for-human`, `wontfix`). See `docs/agents/triage-labels.md`.

### Domain docs

Single-context layout (`GLOSSARY.md` and `docs/adr/` at the repo root). See `docs/agents/domain.md`.

### MVP spec

Read `docs/mvp-spec.md` for product scope, toolchain versions, package boundaries, and vertical slice DoD before fetching the large parent issue `#19`.

### Code review

Read `docs/agents/CODING_STANDARDS.md` during code review; mechanical rules live in `ArchitectureBoundariesTest`, Kotlin `-Werror`, and Android Lint.

### Toolchain gotchas

Read `docs/agents/toolchain-gotchas.md` when authoring Room 3 DAOs/migrations, Paging 3 tests, DataStore tests, Compose `TextFieldState` / Material 3 Expressive 1.5.0 / Dialog UI tests, Coil 3, sandboxed WebView, WorkManager, Coroutines `runTest` / SAF document I/O, AGP 9 R8 keepRules, or MockWebServer HTTP tests.

### Android verification

Read `docs/agents/android-env.md` when invoking `adb`, Android emulators, `connectedDebugAndroidTest`, or Release cold-launch checks.
