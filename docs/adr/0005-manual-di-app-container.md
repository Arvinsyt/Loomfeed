# Use Lightweight Manual Dependency Injection via AppContainer

Loomfeed wires its dependency graph using lightweight manual dependency injection—an `AppContainer` owned by `Application`, `ViewModelProvider.Factory` (`CreationExtras`) for Navigation 3 `ViewModel` creation, and a custom `WorkerFactory` via `Configuration.Provider` for WorkManager—while keeping all domain, data, and UI classes on standard constructor injection. We chose this over Hilt, Koin, and Metro to achieve zero Gradle plugin or KSP overhead on our `AGP 9.5.3` Built-in Kotlin + `Kotlin 2.2.10` + Configuration Cache baseline without sacrificing compile-time type safety or testability.

## Considered Options

- **Hilt (`2.61` + `androidx.hilt:1.4.0`)**: Official DI framework with stable KSP2 and AGP 9 support, but introduces an additional bytecode-transform Gradle plugin, extra KSP compilation work, and ceremony disproportionate to a single-developer, single-module `:app` MVP.
- **Koin (`4.2.x` / `4.1.x`)**: Koin `4.2+` and its compile-time K2 Compiler Plugin require `Kotlin 2.3.20+`, which is incompatible with our `Kotlin 2.2.10` baseline; falling back to Koin `4.1.x` reverts to runtime-only DSL resolution without compile-time graph verification.
- **Metro (`1.x`)**: Fast K2 compiler-plugin DI without KSP, but Metro `1.0+` requires `Kotlin 2.2.20+`, leaving only pre-1.0 releases compatible with `Kotlin 2.2.10`.

## Consequences

- Adding a new singleton or `ViewModel` requires explicit registration in `AppContainer` and its factory helpers—an intentional, low-cost trade-off while the app remains a single-module MVP.
- Unit tests instantiate `UseCase`, `Repository`, and `ViewModel` classes directly with fakes, `TestDispatcher`, and a fake `Clock` without test-runner magic or DI component overrides.
- Because every class uses plain constructor injection, migrating to Hilt—or to Metro `1.x` / Koin `4.2+` if the project later bumps Kotlin to `2.3.20+`—remains straightforward when multi-module or complex scoping needs emerge.
