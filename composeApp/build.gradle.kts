import com.codingfeline.buildkonfig.compiler.FieldSpec.Type.STRING
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.KotlinSourceSetTree
import java.util.Properties

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.sqldelight)
    alias(libs.plugins.buildkonfig)
    alias(libs.plugins.ksp)
    id("kotlin-parcelize")
    alias(libs.plugins.jacoco)
    alias(libs.plugins.ktlint)
}

kotlin {
    androidTarget {
        @OptIn(ExperimentalKotlinGradlePluginApi::class)
        instrumentedTestVariant {
            sourceSetTree.set(KotlinSourceSetTree.test)
        }
        compilations.all {
            compileTaskProvider.configure {
                compilerOptions {
                    jvmTarget.set(JvmTarget.JVM_17)
                }
            }
        }
    }

    listOf(
        iosX64(),
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "ComposeApp"
            isStatic = true
            binaryOptions["bundleId"] = "com.meneses.budgethunter.ComposeApp"
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.materialIconsExtended)
            implementation(compose.ui)
            implementation(compose.components.resources)
            implementation(compose.components.uiToolingPreview)

            // Serialization
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.datetime)

            // Network
            implementation(libs.bundles.ktor)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.kotlinx.json)
            implementation(libs.ktor.client.auth)
            // SSE support is built into ktor-client-core in 3.x+

            // Database (common parts only)
            implementation(libs.sqldelight.coroutines.extensions)

            // Koin
            implementation(libs.bundles.koin)

            // Lifecycle ViewModels
            implementation(libs.jetbrains.lifecycle.viewmodel)
            implementation(libs.jetbrains.lifecycle.runtime.compose)

            // DataStore (KMP support)
            implementation(libs.bundles.datastore)

            // Lottie animations
            implementation(libs.compottie)
            implementation(libs.compottie.resources)

            // Navigation Compose (multiplatform support)
            implementation(libs.jetbrains.navigation.compose)
        }

        androidMain.dependencies {
            // Android-specific dependencies
            implementation(libs.androidx.core.ktx)
            implementation(libs.androidx.activity.compose)
            implementation(libs.bundles.koin.android)

            // Navigation Compose (Android only for now)
            implementation(libs.androidx.navigation.compose)

            // Lifecycle (Android only for now)
            implementation(libs.bundles.androidx.lifecycle)

            // SqlDelight Android driver
            implementation(libs.sqldelight.android.driver)

            // Periodic check that the bank notification reader is still bound, with the app closed
            implementation(libs.androidx.work.runtime.ktx)

            // Google Play services
            implementation(libs.bundles.play.update)

            // Store purchases (Google Play Billing through RevenueCat)
            implementation(libs.revenuecat.purchases)

            // Ktor Android engine for HTTP calls
            implementation(libs.ktor.client.android)
            implementation(libs.ktor.client.okhttp)

            // Security (Android only)
            implementation(libs.androidx.security.crypto)

            // Google Sign-In via Credential Manager
            implementation(libs.bundles.google.signin)
        }

        iosMain.dependencies {
            // SqlDelight iOS driver
            implementation(libs.sqldelight.ios.driver)

            // Ktor Darwin engine for iOS
            implementation(libs.ktor.client.darwin)
        }

        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.ktor.client.mock)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.kotlinx.json)
        }

        val androidUnitTest by getting {
            dependencies {
                implementation(libs.mockk)
                implementation(libs.androidx.datastore.preferences.core)
                implementation(libs.sqldelight.jvm.driver)
            }
        }
    }
}

android {
    namespace = "com.meneses.budgethunter"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.meneses.budgethunter"
        minSdk = 26
        targetSdk = 36
        // CI passes -PversionCode (one above the highest on Google Play): Play rejects a code it already has
        versionCode = (findProperty("versionCode") as String?)?.toInt() ?: 2
        versionName = (findProperty("versionName") as String?) ?: "1.0.0"

        val instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testInstrumentationRunner = instrumentationRunner

        vectorDrawables {
            useSupportLibrary = true
        }
        // The launcher and notification-access name; debug overrides it
        manifestPlaceholders["appLabel"] = "Budget Hunter"
    }

    signingConfigs {
        getByName("debug") {
            // CI points this at the shared debug keystore (DEBUG_KEYSTORE secret) so every APK it
            // builds has the SHA-1 registered for Google sign in. Locally it stays unset and AGP
            // uses the machine's own debug keystore. Same passwords and alias as AGP's default.
            System.getenv("DEBUG_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }?.let {
                storeFile = file(it)
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
        // The upload key, only in CI (play-internal.yml): without it the release build stays unsigned
        System.getenv("RELEASE_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }?.let {
            create("release") {
                storeFile = file(it)
                storePassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        // Installed beside the Play build (different package and name), so one phone can have both: Play
        // cannot install over a debug build signed with another key. Google sign in needs its own Android
        // OAuth client in Google Cloud for com.meneses.budgethunter.debug with the debug SHA-1.
        getByName("debug") {
            applicationIdSuffix = ".debug"
            manifestPlaceholders["appLabel"] = "Budget Hunter Debug"
        }
        getByName("release") {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

sqldelight {
    databases {
        create("Database") {
            packageName.set("com.meneses.budgethunter.db")
        }
    }
}

buildkonfig {
    packageName = "com.meneses.budgethunter"

    // Load properties from local.properties
    val props = Properties()
    val propsFile = rootProject.file("local.properties")
    if (propsFile.exists()) {
        props.load(propsFile.inputStream())
    }

    // Default config for all platforms
    defaultConfigs {
        // Backend URL - must be set in local.properties; no silent fallback to avoid misconfigured release builds
        val backendUrl = props.getProperty("BACKEND_URL")
            ?: throw GradleException("BACKEND_URL not set in local.properties")
        buildConfigField(STRING, "BACKEND_URL", backendUrl)

        // Google OAuth web client id, used as serverClientId so the ID token is minted for our
        // backend. Not a secret - it ships inside the app by design. Defaults to empty rather
        // than failing the build: a checkout without it still builds, and the app just hides the
        // Google button (see GoogleSignInManager.isAvailable).
        buildConfigField(STRING, "GOOGLE_SERVER_CLIENT_ID", props.getProperty("GOOGLE_SERVER_CLIENT_ID") ?: "")

        // RevenueCat's public Android key (goog_...). Not a secret either: it can only read offerings and start
        // purchases. Empty keeps the build working with purchases unavailable (see StoreBilling.isAvailable).
        buildConfigField(STRING, "REVENUECAT_ANDROID_API_KEY", props.getProperty("REVENUECAT_ANDROID_API_KEY") ?: "")

        // No DEBUG flag here: buildkonfig picks its flavor per Gradle run (buildkonfig.flavor), not per Android
        // build type or iOS configuration, so it was true in release builds. Use Platform.isDebugBuild instead.
    }

    // Platform-specific overrides
    targetConfigs {
        // iOS uses localhost directly (simulator shares host network)
        create("ios") {
            val backendUrl = props.getProperty("BACKEND_URL")
                ?: throw GradleException("BACKEND_URL not set in local.properties")
            buildConfigField(STRING, "BACKEND_URL", backendUrl)
        }
    }
}

dependencies {
    add("kspCommonMainMetadata", libs.koin.ksp.compiler)
    debugImplementation(libs.bundles.test.debug)
    runtimeOnly(libs.slf4j.simple)

    // Android unit test dependencies for integration tests
    testImplementation(libs.robolectric)
    testImplementation(libs.sqldelight.android.driver)
    testImplementation(libs.androidx.core)
}

// Jacoco configuration for code coverage
jacoco {
    toolVersion = "0.8.11"
}

tasks.register<JacocoReport>("testDebugUnitTestCoverage") {
    dependsOn("testDebugUnitTest")

    val buildDir = layout.buildDirectory.asFile.get()
    val coverageSourceDirs = listOf(
        "src/androidMain/kotlin",
        "src/commonMain/kotlin"
    )

    val classFilesTree = fileTree(
        mapOf(
            "dir" to "$buildDir/intermediates/javac/debug",
            "includes" to listOf("**/*.class"),
            "excludes" to listOf(
                "**/R.class",
                "**/R${'$'}.class",
                "**/BuildConfig.*",
                "**/Manifest*.*",
                "**/*Test*.*",
                "android/**/*.*"
            )
        )
    )

    reports {
        xml.required.set(true)
        html.required.set(true)
    }

    sourceDirectories.setFrom(files(coverageSourceDirs))
    classDirectories.setFrom(classFilesTree)
    executionData.setFrom(file("$buildDir/jacoco/testDebugUnitTest.exec"))
}

// Ktlint configuration
configure<org.jlleitschuh.gradle.ktlint.KtlintExtension> {
    version.set("0.49.1")
    filter {
        exclude { projectFilePath ->
            val path = projectFilePath.file.absolutePath
            path.contains("/composeApp/build/buildkonfig/") ||
                path.contains("/composeApp/build/generated/")
        }
    }
}
