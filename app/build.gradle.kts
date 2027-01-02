import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.androidx.room3)
}

val envKeystorePath = providers.environmentVariable("LOOMFEED_KEYSTORE_PATH").orNull?.trim().orEmpty()
val envKeystorePassword = providers.environmentVariable("LOOMFEED_KEYSTORE_PASSWORD").orNull.orEmpty()
val envKeyAlias = providers.environmentVariable("LOOMFEED_KEY_ALIAS").orNull?.trim().orEmpty()
val envKeyPassword = providers.environmentVariable("LOOMFEED_KEY_PASSWORD").orNull.orEmpty()

val keystorePropertiesText = providers
    .fileContents(rootProject.layout.projectDirectory.file("keystore.properties"))
    .asText
    .orNull

val releaseSigningProps: Map<String, String>? = when {
    envKeystorePath.isNotEmpty() -> mapOf(
        "storeFile" to envKeystorePath,
        "storePassword" to envKeystorePassword,
        "keyAlias" to envKeyAlias,
        "keyPassword" to envKeyPassword,
    )
    keystorePropertiesText != null -> {
        val props = Properties().apply { load(keystorePropertiesText.reader()) }
        mapOf(
            "storeFile" to props.getProperty("storeFile").orEmpty().trim(),
            "storePassword" to props.getProperty("storePassword").orEmpty(),
            "keyAlias" to props.getProperty("keyAlias").orEmpty().trim(),
            "keyPassword" to props.getProperty("keyPassword").orEmpty(),
        )
    }
    else -> null
}

android {
    namespace = "com.arvinsyt.loomfeed"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.arvinsyt.loomfeed"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    if (releaseSigningProps != null) {
        val missing = releaseSigningProps.filterValues { it.isEmpty() }.keys
        if (missing.isNotEmpty()) {
            throw GradleException(
                "Incomplete release signing config; missing: ${missing.joinToString(", ")}",
            )
        }
        val resolvedStoreFile = rootProject.file(releaseSigningProps.getValue("storeFile"))
        if (!resolvedStoreFile.isFile) {
            throw GradleException(
                "Release keystore file not found: ${resolvedStoreFile.absolutePath}",
            )
        }
        signingConfigs {
            create("release") {
                storeFile = resolvedStoreFile
                storePassword = releaseSigningProps.getValue("storePassword")
                keyAlias = releaseSigningProps.getValue("keyAlias")
                keyPassword = releaseSigningProps.getValue("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            if (releaseSigningProps != null) {
                signingConfig = signingConfigs.getByName("release")
            }
            optimization {
                enable = true
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        error += "UnusedResources"
    }
}

kotlin {
    compilerOptions {
        allWarningsAsErrors.set(true)
    }
}

room3 {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    constraints {
        // Coil 3.6.3 compiles with languageVersion=2.2 (mv=[2,2,0]) but its POM requests
        // kotlin-stdlib:2.4.10 (mv=[2,4,0]), which exceeds Kotlin 2.2.10's metadata ceiling (2.3.0).
        // Align kotlin-stdlib to 2.2.20 (matching Compose 1.13.1 / core-ktx 1.20.0) while staying on Kotlin 2.2.10.
        implementation("org.jetbrains.kotlin:kotlin-stdlib") {
            version {
                strictly(libs.versions.kotlinStdlib.get())
            }
        }
    }

    coreLibraryDesugaring(libs.desugar.jdk.libs.nio)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.graphics.shapes)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)

    implementation(libs.androidx.room3.runtime)
    implementation(libs.androidx.room3.paging)
    implementation(libs.androidx.sqlite.bundled)
    ksp(libs.androidx.room3.compiler)

    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)
    implementation(libs.androidx.datastore.preferences)

    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)

    implementation(libs.androidx.work.runtime.ktx)

    implementation(libs.okhttp)
    implementation(libs.okhttp.brotli)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.jsoup)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.coil.gif)

    implementation(libs.androidx.browser)
    implementation(libs.androidx.webkit)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.androidx.paging.testing)
    testImplementation(libs.androidx.room3.testing)
    testImplementation(libs.kxml2)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.room3.testing)
    androidTestImplementation(libs.androidx.paging.testing)
    androidTestImplementation(libs.androidx.work.testing)
    androidTestImplementation(libs.kotlinx.coroutines.test)

    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
