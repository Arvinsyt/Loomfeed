param(
    [Parameter(Mandatory = $true)]
    [ValidateSet("test", "debug-launch", "release-launch", "all")]
    [string]$Mode,

    [string]$ApplicationId = "com.arvinsyt.loomfeed",
    [string]$MainActivity = ".MainActivity",
    [string]$TestClass = ""
)

$ErrorActionPreference = "Stop"

$repoRoot = Split-Path -Parent $PSScriptRoot
$localProps = Join-Path $repoRoot "local.properties"
if (-not (Test-Path $localProps)) {
    throw "Missing local.properties at $localProps"
}

$sdkLine = Get-Content $localProps | Where-Object { $_ -match "^sdk\.dir=" } | Select-Object -First 1
if (-not $sdkLine) {
    throw "sdk.dir not found in local.properties"
}
$sdkDir = ($sdkLine -replace "^sdk\.dir=", "") -replace "\\:", ":" -replace "\\\\", "\"
$adb = Join-Path $sdkDir "platform-tools\adb.exe"
if (-not (Test-Path $adb)) {
    throw "adb.exe not found at $adb"
}

function Wait-EmulatorReady {
    & $adb wait-for-device
    for ($i = 0; $i -lt 45; $i++) {
        $booted = (& $adb shell getprop sys.boot_completed 2>$null).Trim()
        if ($booted -eq "1") {
            return
        }
        Start-Sleep -Seconds 2
    }
    throw "Timed out waiting for Android emulator boot completion"
}

function Invoke-ColdLaunchCheck([string]$ApkPath) {
    & $adb uninstall $ApplicationId 2>$null | Out-Null
    & $adb logcat -b crash -c
    & $adb install -r $ApkPath
    if ($LASTEXITCODE -ne 0) { throw "Failed to install $ApkPath" }

    & $adb shell am start -W -S "$ApplicationId/$MainActivity"
    if ($LASTEXITCODE -ne 0) { throw "Failed to launch $ApplicationId/$MainActivity" }

    Start-Sleep -Seconds 3
    $appPid = (& $adb shell pidof $ApplicationId 2>$null).Trim()
    $focus = & $adb shell dumpsys window windows | Select-String "mCurrentFocus|mFocusedApp"
    $crash = (& $adb logcat -b crash -d | Out-String).Trim()

    Write-Host "PID: $appPid"
    $focus | ForEach-Object { Write-Host $_.Line }
    if ($crash) {
        Write-Host "Crash buffer:`n$crash"
        throw "Crash detected during cold launch of $ApkPath"
    }
    if (-not $appPid) {
        throw "Process $ApplicationId is not running after cold launch"
    }
}

function Write-FailedInstrumentedTests {
    $resultsDir = "app\build\outputs\androidTest-results\connected\debug"
    if (-not (Test-Path $resultsDir)) { return }
    Get-ChildItem $resultsDir -Filter "*.xml" | ForEach-Object {
        try {
            [xml]$doc = Get-Content $_.FullName
            $failedCases = $doc.SelectNodes("//testcase[failure or error]")
            foreach ($tc in $failedCases) {
                Write-Host "FAILED: $($tc.classname)#$($tc.name)"
                foreach ($node in $tc.SelectNodes("failure | error")) {
                    Write-Host ($node.InnerText.Trim())
                }
            }
        } catch {
            Write-Host "Unable to parse $($_.Name): $_"
        }
    }
}

function Invoke-InstrumentedTests([bool]$IncludeReleaseBuild = $false) {
    & $adb uninstall $ApplicationId 2>$null | Out-Null
    $gradleTasks = @(":app:connectedDebugAndroidTest")
    if ($TestClass) {
        $gradleTasks += "-Pandroid.testInstrumentationRunnerArguments.class=$TestClass"
    }
    if ($IncludeReleaseBuild) {
        $gradleTasks += ":app:assembleRelease"
    }
    & .\gradlew.bat @gradleTasks --no-daemon |
        Where-Object { $_ -notmatch '^> Task .+ (UP-TO-DATE|NO-SOURCE|SKIPPED)$' }
    if ($LASTEXITCODE -ne 0) {
        Write-FailedInstrumentedTests
        throw "connectedDebugAndroidTest failed"
    }
    Get-ChildItem "app\build\outputs\androidTest-results\connected\debug" -Filter "*.xml" |
        ForEach-Object {
            try {
                [xml]$doc = Get-Content $_.FullName
                $suites = $doc.SelectNodes("//testsuite")
                foreach ($suite in $suites) {
                    Write-Host ("PASS: {0} (tests={1}, failures={2}, errors={3}, skipped={4}, time={5}s)" -f `
                        $suite.name, $suite.tests, $suite.failures, $suite.errors, $suite.skipped, $suite.time)
                }
            } catch {
                Write-Host "=== $($_.Name) ==="
                Get-Content $_.FullName
            }
        }
}

function Invoke-DebugLaunch {
    $apk = Join-Path $repoRoot "app\build\outputs\apk\debug\app-debug.apk"
    if (-not (Test-Path $apk)) { throw "Missing $apk; build :app:assembleDebug first" }
    Invoke-ColdLaunchCheck -ApkPath $apk
}

function Invoke-ReleaseLaunch {
    $signedApk = Join-Path $repoRoot "app\build\outputs\apk\release\app-release.apk"
    if (Test-Path $signedApk) {
        Invoke-ColdLaunchCheck -ApkPath $signedApk
        return
    }

    $unsignedApk = Join-Path $repoRoot "app\build\outputs\apk\release\app-release-unsigned.apk"
    if (-not (Test-Path $unsignedApk)) { throw "Missing release APK ($signedApk or $unsignedApk); build :app:assembleRelease first" }
    $apksigner = (Get-ChildItem -Recurse (Join-Path $sdkDir "build-tools") -Filter "apksigner.bat" |
        Sort-Object FullName -Descending |
        Select-Object -First 1).FullName
    if (-not $apksigner) { throw "apksigner.bat not found under $sdkDir\build-tools" }

    $tmpRelease = Join-Path $env:TEMP "loomfeed-release-verify-signed.apk"
    Copy-Item $unsignedApk $tmpRelease -Force
    try {
        & $apksigner sign `
            --ks "$env:USERPROFILE\.android\debug.keystore" `
            --ks-pass pass:android `
            --key-pass pass:android `
            --ks-key-alias androiddebugkey `
            $tmpRelease
        if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }
        Invoke-ColdLaunchCheck -ApkPath $tmpRelease
    } finally {
        Remove-Item $tmpRelease -Force -ErrorAction SilentlyContinue
    }
}

Push-Location $repoRoot
try {
    Wait-EmulatorReady

    switch ($Mode) {
        "test" { Invoke-InstrumentedTests }
        "debug-launch" { Invoke-DebugLaunch }
        "release-launch" { Invoke-ReleaseLaunch }
        "all" {
            Invoke-InstrumentedTests -IncludeReleaseBuild $true
            Invoke-DebugLaunch
            Invoke-ReleaseLaunch
        }
    }
} finally {
    Pop-Location
}
