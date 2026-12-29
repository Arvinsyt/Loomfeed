# Android Verification Environment (Windows)

Non-obvious environment facts for running Gradle, emulators, and APK verification in this workspace:

- **SDK path**: read `sdk.dir` from `local.properties` (tools are not assumed to be on `PATH`). Binaries live under `<sdk.dir>\platform-tools\adb.exe`, `<sdk.dir>\emulator\emulator.exe`, and `<sdk.dir>\cmdline-tools\latest\bin\android.exe`.
- **Per-command daemon lifecycle**: each shell invocation tears down child processes on exit, stopping both the Gradle daemon and `adb` server.
  - Batch related Gradle tasks into one command (for example `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:compileDebugAndroidTestKotlin :app:assembleDebug :app:assembleRelease`) to pay JVM startup once. Pass `--no-daemon` for isolated one-off Gradle checks to avoid accumulating stopped daemon records.
  - Always wait for `adb wait-for-device` and `sys.boot_completed=1` before running `adb uninstall`, `adb install`, or `connectedDebugAndroidTest`.
  - Avoid chaining multiple nested `powershell -File scripts\verify-android.ps1` calls in one shell command (exiting the first subshell can tear down `adb` and hang the next `wait-for-device`); use `-Mode all` instead.
- **Emulator verification script**: start an AVD as a background daemon (for example `<sdk.dir>\emulator\emulator.exe -avd loomfeed_api24 -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect`), then run:
  - `powershell -File scripts\verify-android.ps1 -Mode all` — runs `connectedDebugAndroidTest`, `debug-launch`, and `release-launch` in a single PowerShell/adb session.
  - `powershell -File scripts\verify-android.ps1 -Mode test` — uninstalls stale package, runs `:app:connectedDebugAndroidTest`, and prints JUnit XML results.
  - `powershell -File scripts\verify-android.ps1 -Mode debug-launch` — installs and cold-launches `app-debug.apk`, asserting PID, focused activity, and empty crash logcat.
  - `powershell -File scripts\verify-android.ps1 -Mode release-launch` — signs a temporary copy of `app-release-unsigned.apk` with `~/.android/debug.keystore`, installs, and cold-launches to verify R8/optimization rules.
