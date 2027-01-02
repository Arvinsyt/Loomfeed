package com.arvinsyt.loomfeed.architecture

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ArchitectureBoundariesTest {

    private val repoRoot: File = locateRepoRoot()
    private val mainJavaRoot: File = repoRoot.resolve("app/src/main/java/com/arvinsyt/loomfeed")
    private val testJavaRoot: File = repoRoot.resolve("app/src/test/java/com/arvinsyt/loomfeed")
    private val versionCatalogFile: File = repoRoot.resolve("gradle/libs.versions.toml")

    @Test
    fun pureCorePackages_doNotImportAndroidOrOuterLayers() {
        val forbiddenPrefixes = listOf(
            "android.",
            "androidx.",
            "com.arvinsyt.loomfeed.core.database.",
            "com.arvinsyt.loomfeed.core.datastore.",
            "com.arvinsyt.loomfeed.core.network.",
            "com.arvinsyt.loomfeed.core.work.",
            "com.arvinsyt.loomfeed.core.designsystem.",
            "com.arvinsyt.loomfeed.core.ui.",
            "com.arvinsyt.loomfeed.feature.",
            "com.arvinsyt.loomfeed.navigation.",
            "com.arvinsyt.loomfeed.di.",
        )

        val violations = mutableListOf<String>()
        for (pkg in listOf("core/model", "core/feed")) {
            kotlinFilesIn(mainJavaRoot.resolve(pkg)).forEach { file ->
                file.imports().filter { imp -> forbiddenPrefixes.any { imp.startsWith(it) } }
                    .forEach { imp ->
                        violations += "${file.relativeTo(repoRoot)} imports forbidden $imp"
                    }
            }
        }

        assertTrue(
            "Pure core boundary violations:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun corePackages_doNotDependOnDiFeatureOrNavigation() {
        val forbiddenPrefixes = listOf(
            "com.arvinsyt.loomfeed.di.",
            "com.arvinsyt.loomfeed.feature.",
            "com.arvinsyt.loomfeed.navigation.",
        )

        val violations = kotlinFilesIn(mainJavaRoot.resolve("core")).flatMap { file ->
            file.imports()
                .filter { imp -> forbiddenPrefixes.any { imp.startsWith(it) } }
                .map { imp -> "${file.relativeTo(repoRoot)} imports upward $imp" }
        }

        assertTrue(
            "Core upward-dependency violations:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun featurePackages_areIsolatedFromEachOtherAndLowLevelCoreLayers() {
        val featureRoot = mainJavaRoot.resolve("feature")
        val forbiddenLowLevelPrefixes = listOf(
            "com.arvinsyt.loomfeed.core.database.",
            "com.arvinsyt.loomfeed.core.network.",
            "com.arvinsyt.loomfeed.core.datastore.",
            "com.arvinsyt.loomfeed.core.work.",
            "com.arvinsyt.loomfeed.di.",
        )

        val violations = mutableListOf<String>()
        val featureDirs = featureRoot.listFiles()?.filter { it.isDirectory }.orEmpty()
        for (featureDir in featureDirs) {
            val ownPrefix = "com.arvinsyt.loomfeed.feature.${featureDir.name}."
            kotlinFilesIn(featureDir).forEach { file ->
                file.imports().forEach { imp ->
                    val crossFeature = imp.startsWith("com.arvinsyt.loomfeed.feature.") &&
                        !imp.startsWith(ownPrefix)
                    val touchesLowLevel = forbiddenLowLevelPrefixes.any { imp.startsWith(it) }
                    if (crossFeature || touchesLowLevel) {
                        violations += "${file.relativeTo(repoRoot)} imports forbidden $imp"
                    }
                }
            }
        }

        assertTrue(
            "Feature isolation violations:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun versionCatalog_doesNotIncludeBannedDiOrIconLibraries() {
        val content = versionCatalogFile.readText()
        val bannedPatterns = listOf(
            Regex("""(?i)com\.google\.dagger|androidx\.hilt|hilt-android"""),
            Regex("""(?i)io\.insert-koin|koin-"""),
            Regex("""(?i)dev\.zacsweers\.metro"""),
            Regex("""(?i)material-icons-extended"""),
        )

        val hits = bannedPatterns.mapNotNull { pattern ->
            pattern.find(content)?.value
        }

        assertTrue(
            "Banned libraries found in gradle/libs.versions.toml: $hits",
            hits.isEmpty(),
        )
    }

    @Test
    fun productionCode_usesInjectedClockInsteadOfSystemTimeCalls() {
        val allowedFile = mainJavaRoot.resolve("core/model/Clock.kt").canonicalFile
        val forbiddenClockPattern = Regex("""\b(?:System\.currentTimeMillis|Instant\.now)\s*\(""")

        val violations = kotlinFilesIn(mainJavaRoot)
            .filter { it.canonicalFile != allowedFile }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { index, rawLine ->
                    val codeLine = rawLine.substringBefore("//")
                    if (forbiddenClockPattern.containsMatchIn(codeLine)) {
                        "${file.relativeTo(repoRoot)}:${index + 1} calls system clock directly: ${rawLine.trim()}"
                    } else {
                        null
                    }
                }
            }

        assertTrue(
            "Direct system clock calls found (inject Clock instead):\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun productionCode_doesNotSetSystemGestureExclusionRects() {
        val bannedPattern = Regex("""\bsystemGestureExclusion(?:Rects)?\b""")
        val violations = kotlinFilesIn(mainJavaRoot).flatMap { file ->
            file.readLines().mapIndexedNotNull { index, rawLine ->
                val codeLine = rawLine.substringBefore("//")
                if (bannedPattern.containsMatchIn(codeLine)) {
                    "${file.relativeTo(repoRoot)}:${index + 1} uses forbidden gesture exclusion: ${rawLine.trim()}"
                } else {
                    null
                }
            }
        }

        assertTrue(
            "System gesture exclusion violations:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun productionCode_disablesFadeInOnLazyListAnimateItem() {
        val animateItemStartRegex = Regex("""\banimateItem\s*\(""")
        val fadeInNullRegex = Regex("""\bfadeInSpec\s*=\s*null\b""")
        val violations = kotlinFilesIn(mainJavaRoot).flatMap { file ->
            val content = file.readText()
            animateItemStartRegex.findAll(content).mapNotNull { match ->
                val openParenIndex = match.range.last
                val args = extractParenthesizedArgs(content, openParenIndex)
                if (!fadeInNullRegex.containsMatchIn(args)) {
                    val lineNumber = content.substring(0, match.range.first).count { it == '\n' } + 1
                    "${file.relativeTo(repoRoot)}:$lineNumber calls animateItem without fadeInSpec = null"
                } else {
                    null
                }
            }.toList()
        }

        assertTrue(
            "Lazy list per-item fade-in animation violations:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun productionCode_usesRememberLazyListStateInsteadOfRememberingRawLazyListState() {
        val rawRememberLazyListStateRegex = Regex("""\bremember\s*(?:\([^)]*\))?\s*\{\s*LazyListState\s*\(""")
        val violations = kotlinFilesIn(mainJavaRoot).flatMap { file ->
            val content = file.readText()
            rawRememberLazyListStateRegex.findAll(content).map { match ->
                val lineNumber = content.substring(0, match.range.first).count { it == '\n' } + 1
                "${file.relativeTo(repoRoot)}:$lineNumber constructs LazyListState() inside remember(...); use key(...) { rememberLazyListState() } instead"
            }.toList()
        }

        assertTrue(
            "Raw LazyListState inside remember violations:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun productionCode_doesNotUseCoilRepeatCountZeroToFreezeGifFirstFrame() {
        val repeatCountZeroRegex = Regex("""\brepeatCount\s*\(\s*0\s*\)""")
        val violations = kotlinFilesIn(mainJavaRoot).flatMap { file ->
            file.readLines().mapIndexedNotNull { index, rawLine ->
                val codeLine = rawLine.substringBefore("//")
                if (repeatCountZeroRegex.containsMatchIn(codeLine)) {
                    "${file.relativeTo(repoRoot)}:${index + 1} calls repeatCount(0), which plays GIF once to the last frame; use decoderFactory(BitmapFactoryDecoder.Factory()) to freeze frame 0"
                } else {
                    null
                }
            }
        }

        assertTrue(
            "Coil repeatCount(0) violations:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun productionCode_destroysWebViewInAndroidViewOnReleaseInsteadOfDisposableEffect() {
        val disposableEffectRegex = Regex("""\bDisposableEffect\s*\(""")
        val destroyCallRegex = Regex("""\.destroy\s*\(\s*\)""")
        val violations = kotlinFilesIn(mainJavaRoot).flatMap { file ->
            val content = file.readText()
            if (!content.contains("android.webkit.WebView")) {
                emptyList()
            } else {
                disposableEffectRegex.findAll(content).mapNotNull { match ->
                    val blockStart = content.indexOf('{', match.range.last)
                    if (blockStart == -1) return@mapNotNull null
                    val blockBody = extractBracedBlock(content, blockStart)
                    if (destroyCallRegex.containsMatchIn(blockBody)) {
                        val lineNumber = content.substring(0, match.range.first).count { it == '\n' } + 1
                        "${file.relativeTo(repoRoot)}:$lineNumber calls WebView.destroy() inside DisposableEffect; detach and destroy inside AndroidView(onRelease = ...)"
                    } else {
                        null
                    }
                }.toList()
            }
        }

        assertTrue(
            "WebView DisposableEffect.destroy() violations:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun unitTests_useCreateTestPreferencesDataStoreInsteadOfPreferenceDataStoreFactory() {
        val allowedFiles = setOf(
            testJavaRoot.resolve("testing/TestPreferencesDataStoreFactory.kt").canonicalFile,
            testJavaRoot.resolve("architecture/ArchitectureBoundariesTest.kt").canonicalFile,
        )
        val factoryCallRegex = Regex("""\bPreferenceDataStoreFactory\.(?:create|createWithPath)\s*\(""")

        val violations = kotlinFilesIn(testJavaRoot)
            .filter { it.canonicalFile !in allowedFiles }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { index, rawLine ->
                    val codeLine = rawLine.substringBefore("//")
                    if (factoryCallRegex.containsMatchIn(codeLine)) {
                        "${file.relativeTo(repoRoot)}:${index + 1} calls PreferenceDataStoreFactory directly in Host JVM tests; use createTestPreferencesDataStore(...) so atomic writes succeed on Windows"
                    } else {
                        null
                    }
                }
            }

        assertTrue(
            "Host JVM PreferenceDataStoreFactory violations:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun productionCode_usesNonTransparentDarkScrimForSystemBarStyleLight() {
        val lightStyleStartRegex = Regex("""\bSystemBarStyle\.light\s*\(""")
        val transparentDarkScrimNamedRegex = Regex("""\bdarkScrim\s*=\s*(?:(?:android\.graphics\.)?Color\.TRANSPARENT|0(?:x0+)?)\b""")
        val transparentLiteralRegex = Regex("""^(?:(?:android\.graphics\.)?Color\.TRANSPARENT|0(?:x0+)?)$""")

        val violations = kotlinFilesIn(mainJavaRoot).flatMap { file ->
            val content = file.readText()
            lightStyleStartRegex.findAll(content).mapNotNull { match ->
                val args = extractParenthesizedArgs(content, match.range.last)
                val hasTransparentNamed = transparentDarkScrimNamedRegex.containsMatchIn(args)
                val secondPositional = splitTopLevelArgs(args).getOrNull(1)?.trim()
                val hasTransparentPositional = secondPositional != null &&
                    !secondPositional.contains("=") &&
                    transparentLiteralRegex.matches(secondPositional)
                if (hasTransparentNamed || hasTransparentPositional) {
                    val lineNumber = content.substring(0, match.range.first).count { it == '\n' } + 1
                    "${file.relativeTo(repoRoot)}:$lineNumber passes transparent darkScrim to SystemBarStyle.light(...); use a dark scrim (e.g. 0x801B1B1B) so API 24-25 light nav bar buttons remain legible"
                } else {
                    null
                }
            }.toList()
        }

        assertTrue(
            "SystemBarStyle.light transparent darkScrim violations:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun productionDataAndFeatures_doNotReturnRawPagingDataEmpty() {
        val pagingDataEmptyRegex = Regex("""\bPagingData\.empty\s*(?:<[^>]+>)?\s*\(""")
        val targetDirs = listOf(
            mainJavaRoot.resolve("core/data"),
            mainJavaRoot.resolve("feature"),
        )

        val violations = targetDirs.flatMap { dir ->
            kotlinFilesIn(dir).flatMap { file ->
                file.readLines().mapIndexedNotNull { index, rawLine ->
                    val codeLine = rawLine.substringBefore("//")
                    if (pagingDataEmptyRegex.containsMatchIn(codeLine)) {
                        "${file.relativeTo(repoRoot)}:${index + 1} uses PagingData.empty(); back empty Paging flows with a Pager and empty PagingSource so LoadStates settle cleanly"
                    } else {
                        null
                    }
                }
            }
        }

        assertTrue(
            "Raw PagingData.empty() violations in core/data or feature:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun productionCode_usesSelectableInsteadOfClickableForRadioButtonRows() {
        val clickableStartRegex = Regex("""\bclickable\s*\(""")
        val radioRoleRegex = Regex("""\bRole\.RadioButton\b""")

        val violations = kotlinFilesIn(mainJavaRoot).flatMap { file ->
            val content = file.readText()
            clickableStartRegex.findAll(content).mapNotNull { match ->
                val args = extractParenthesizedArgs(content, match.range.last)
                if (radioRoleRegex.containsMatchIn(args)) {
                    val lineNumber = content.substring(0, match.range.first).count { it == '\n' } + 1
                    "${file.relativeTo(repoRoot)}:$lineNumber uses clickable(role = Role.RadioButton); use selectable(selected = ..., role = Role.RadioButton, onClick = ...) inside selectableGroup() so TalkBack exposes selection state"
                } else {
                    null
                }
            }.toList()
        }

        assertTrue(
            "RadioButton clickable semantics violations:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun productionCode_doesNotUseSharedTransitionLayout() {
        val bannedPattern = Regex("""\bSharedTransitionLayout\b""")
        val violations = kotlinFilesIn(mainJavaRoot).flatMap { file ->
            file.readLines().mapIndexedNotNull { index, rawLine ->
                val codeLine = rawLine.substringBefore("//")
                if (bannedPattern.containsMatchIn(codeLine)) {
                    "${file.relativeTo(repoRoot)}:${index + 1} uses forbidden SharedTransitionLayout: ${rawLine.trim()}"
                } else {
                    null
                }
            }
        }

        assertTrue(
            "SharedTransitionLayout violations (MVP forbids cross-screen SharedTransitionLayout):\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun productionCode_doesNotHardLockFontScale() {
        val hardLockPattern = Regex("""\bDensity\s*\([^)]*fontScale\s*=|\.fontScale\s*=\s*\d""")
        val violations = kotlinFilesIn(mainJavaRoot).flatMap { file ->
            file.readLines().mapIndexedNotNull { index, rawLine ->
                val codeLine = rawLine.substringBefore("//")
                if (hardLockPattern.containsMatchIn(codeLine)) {
                    "${file.relativeTo(repoRoot)}:${index + 1} hard-locks fontScale: ${rawLine.trim()}"
                } else {
                    null
                }
            }
        }

        assertTrue(
            "Hard-locked fontScale violations:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun manifest_enablesPredictiveBackCallback() {
        val manifestFile = repoRoot.resolve("app/src/main/AndroidManifest.xml")
        val content = manifestFile.readText()
        assertTrue(
            "AndroidManifest.xml must declare android:enableOnBackInvokedCallback=\"true\" so Predictive Back works on Android 13-14",
            Regex("""android:enableOnBackInvokedCallback\s*=\s*"true"""").containsMatchIn(content),
        )
    }

    @Test
    fun productionCode_pairsBitmapFactoryGifFreezeWithMemoryCacheKeyExtra() {
        val decoderRegex = Regex("""\bdecoderFactory\s*\(\s*BitmapFactoryDecoder\.Factory\s*\(\s*\)\s*\)""")
        val cacheKeyExtraRegex = Regex("""\bmemoryCacheKeyExtra\s*\(""")
        val violations = kotlinFilesIn(mainJavaRoot).mapNotNull { file ->
            val content = file.readText()
            if (decoderRegex.containsMatchIn(content) && !cacheKeyExtraRegex.containsMatchIn(content)) {
                "${file.relativeTo(repoRoot)} uses BitmapFactoryDecoder.Factory() without memoryCacheKeyExtra(...); Coil 3 excludes decoderFactory from MemoryCache.Key"
            } else {
                null
            }
        }

        assertTrue(
            "Coil 3 GIF freeze MemoryCache key collisions:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    private fun splitTopLevelArgs(args: String): List<String> {
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var depth = 0
        for (ch in args) {
            when (ch) {
                '(', '[', '{' -> {
                    depth += 1
                    current.append(ch)
                }
                ')', ']', '}' -> {
                    depth = (depth - 1).coerceAtLeast(0)
                    current.append(ch)
                }
                ',' if depth == 0 -> {
                    parts += current.toString()
                    current.setLength(0)
                }
                else -> current.append(ch)
            }
        }
        if (current.isNotEmpty()) {
            parts += current.toString()
        }
        return parts
    }

    private fun extractBracedBlock(content: String, openBraceIndex: Int): String {
        var depth = 0
        var index = openBraceIndex
        while (index < content.length) {
            when (content[index]) {
                '{' -> depth += 1
                '}' -> {
                    depth -= 1
                    if (depth == 0) {
                        return content.substring(openBraceIndex + 1, index)
                    }
                }
            }
            index += 1
        }
        return content.substring(openBraceIndex + 1)
    }

    private fun extractParenthesizedArgs(content: String, openParenIndex: Int): String {
        var depth = 0
        var index = openParenIndex
        while (index < content.length) {
            when (content[index]) {
                '(' -> depth += 1
                ')' -> {
                    depth -= 1
                    if (depth == 0) {
                        return content.substring(openParenIndex + 1, index)
                    }
                }
            }
            index += 1
        }
        return content.substring(openParenIndex + 1)
    }

    private fun kotlinFilesIn(dir: File): List<File> =
        if (!dir.exists()) {
            emptyList()
        } else {
            dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        }

    private fun File.imports(): List<String> =
        readLines()
            .asSequence()
            .map { it.trim() }
            .filter { it.startsWith("import ") }
            .map { it.removePrefix("import ").substringBefore(" as ").trim() }
            .toList()

    private fun locateRepoRoot(): File {
        var current = File(checkNotNull(System.getProperty("user.dir"))).canonicalFile
        repeat(4) {
            if (current.resolve("settings.gradle.kts").exists()) {
                return current
            }
            current = current.parentFile ?: return@repeat
        }
        error("Unable to locate repository root containing settings.gradle.kts")
    }
}
