// SPDX-License-Identifier: GPL-3.0-or-later
import java.io.File

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ktlint)
}

val repoRoot = rootDir.parentFile

fun gitCommitCount(): Int =
    ProcessBuilder("git", "rev-list", "--count", "HEAD")
        .directory(repoRoot)
        .start()
        .inputStream
        .bufferedReader()
        .readText()
        .trim()
        .toInt()

// The APK's build commit, used as versionName for display/diagnostics.
fun gitCommitHash(): String =
    ProcessBuilder("git", "rev-parse", "--short=12", "HEAD")
        .directory(repoRoot)
        .start()
        .inputStream
        .bufferedReader()
        .readText()
        .trim()

// The LKM's manually maintained version, shared with the kernel module through
// uapi/version.h.  The manager reports it from the running module; the packaged
// versionName also carries it so releases and the LKM line up.
fun nksuVersion(): String =
    repoRoot
        .resolve("uapi/version.h")
        .takeIf { it.isFile }
        ?.readText()
        ?.let {
            Regex(
                "^#define\\s+NKSU_VERSION\\s+\"([^\"]+)\"",
                RegexOption.MULTILINE,
            ).find(it)
        }?.groupValues
        ?.getOrNull(1)
        ?.trim()
        ?.ifEmpty { null }
        ?: "unknown"

/*
 * Release channels:
 *   canary  - every commit (CI default for main/PR builds)
 *   beta    - pre-release test build (tag containing "-beta")
 *   release - public release (other version tags)
 *
 * Select with -PversionChannel=<name> or VERSION_CHANNEL=<name>.
 */
val versionChannel: String =
    (
        (project.findProperty("versionChannel") as? String)
            ?: System.getenv("VERSION_CHANNEL")
            ?: "canary"
    ).trim().lowercase()

val versionChannelCode: Int =
    when (versionChannel) {
        "canary" -> 0
        "beta" -> 1
        "release" -> 2
        else -> error("unknown versionChannel: $versionChannel (expected canary, beta or release)")
    }

val baseVersion: String = nksuVersion()

val versionNameOverride: String? =
    (
        (project.findProperty("versionNameOverride") as? String)
            ?: System.getenv("VERSION_NAME")
            ?: System.getenv("VERSION_NAME_OVERRIDE")
    )?.trim()?.takeIf { it.isNotEmpty() }

val buildVersionName: String =
    versionNameOverride
        ?: when (versionChannel) {
            "canary" -> "$baseVersion-canary.${gitCommitCount()}+${gitCommitHash()}"
            "beta" -> "$baseVersion-beta.${gitCommitCount()}+${gitCommitHash()}"
            else -> baseVersion
        }

// The manager's own package name (applicationId).  It is deliberately
// rotatable: the kernel authenticates the manager by its signing certificate
// and shared uid (android:sharedUserId="me.nekosu.shared"), never by this name,
// so switching it dodges package-name based detection without touching the
// certificate or the shared uid.  Rotate at build time with, e.g.:
//   cd manager && ./gradlew -PmanagerId=me.nekosu.manager assembleRelease
// The Kotlin namespace stays fixed (source/R/BuildConfig do not move).
val managerPackage: String =
    (
        (project.findProperty("managerId") as? String)
            ?: System.getenv("MANAGER_ID")
            ?: "me.aqnya.nekosu"
    ).trim().takeIf { it.isNotEmpty() } ?: "me.aqnya.nekosu"

val fullThemes: Boolean =
    (project.findProperty("nksuThemes") as? String)?.trim()?.lowercase() == "full" ||
        versionChannel != "release"

// Signing material lives under tools/signing/ so the repository root stays free
// of loose files.  release.keystore is gitignored and only present in CI or on
// a developer machine that supplies it.
val releaseKeystore = repoRoot.resolve("tools/signing/release.keystore")
val hasReleaseSigning: Boolean =
    releaseKeystore.isFile &&
        releaseKeystore.length() > 0 &&
        listOf("KEYSTORE_PASSWORD", "KEY_ALIAS", "KEY_PASSWORD").all {
            !System.getenv(it).isNullOrBlank()
        }
val requireReleaseSigning: Boolean =
    (project.findProperty("requireReleaseSigning") as? String)?.toBoolean()
        ?: System.getenv("REQUIRE_RELEASE_SIGNING")?.toBoolean()
        ?: false

if (requireReleaseSigning && !hasReleaseSigning) {
    error("release signing is required but tools/signing/release.keystore or signing environment variables are missing")
}

val ndkHome: String? =
    System.getenv("ANDROID_NDK_HOME")?.trim()?.takeIf { it.isNotEmpty() }
val ndkRevision: String? =
    ndkHome?.let { home ->
        runCatching {
                File(home, "source.properties").readLines().firstNotNullOfOrNull { line: String ->
                    line.trim().takeIf { it.startsWith("Pkg.Revision") }
                        ?.substringAfter("=")
                        ?.trim()
                        ?.substringBefore("-")
                }
            }
            .getOrNull()
    }
val nksuDebugFlag: String =
    System.getenv("NKSU_DEBUG_FLAG")?.trim()?.takeIf { it.isNotEmpty() } ?: "y"
val managerCertHash: String =
    System.getenv("NKSU_MANAGER_CERTHASH")?.trim() ?: ""
val cargoTargetDir: String =
    System.getenv("CARGO_TARGET_DIR")?.trim()?.takeIf { it.isNotEmpty() }
        ?: repoRoot.resolve("manager/target").absolutePath
val libbootOut = layout.buildDirectory.file("generated/nekosu-libboot/libboot.a")
val libbootOutPath = repoRoot.resolve("manager/app/build/generated/nekosu-libboot/libboot.a")

val buildLibboot by tasks.registering(Exec::class) {
    group = "native"
    description = "Builds the Rust init_boot patcher (libboot.a) for arm64-v8a"
    workingDir(repoRoot)
    commandLine("bash", repoRoot.resolve("tools/build_libboot.sh").absolutePath)
    environment("CARGO_TARGET_DIR", cargoTargetDir)
    inputs.property("ndkHome", ndkHome ?: "")
    inputs.property("cargoTargetDir", cargoTargetDir)
    inputs.files(
        repoRoot.resolve("manager/Cargo.toml"),
        repoRoot.resolve("manager/Cargo.lock"),
        repoRoot.resolve("tools/build_libboot.sh"),
    )
    inputs.dir(repoRoot.resolve("manager/boot"))
    outputs.file(libbootOut)
}

tasks.configureEach {
    if (name.startsWith("configureCMake") || name.startsWith("buildCMake") ||
        name.startsWith("externalNativeBuild")
    ) {
        dependsOn(buildLibboot)
    }
}

android {
    namespace = "me.aqnya.nekosu"
    compileSdk {
        version =
            release(37) {
                minorApiLevel = 2
            }
    }

    buildToolsVersion = "37.0.0"

    if (ndkHome != null) {
        ndkPath = ndkHome
        if (ndkRevision != null) {
            ndkVersion = ndkRevision
        }
    } else {
        ndkVersion = "30.0.16248370"
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    defaultConfig {
        applicationId = managerPackage
        minSdk = 31
        targetSdk = 37
        versionCode = gitCommitCount() * 10 + versionChannelCode
        versionName = buildVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("boolean", "FULL_THEMES", fullThemes.toString())

        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        externalNativeBuild {
            cmake {
                arguments.addAll(
                    listOf(
                        "-DANDROID_STL=c++_static",
                        "-DNKSU_MANAGER_CERTHASH=$managerCertHash",
                        "-DNKSU_DEBUG_FLAG=$nksuDebugFlag",
                        "-DNKSU_LIBBOOT_A=${libbootOutPath.absolutePath}",
                    ),
                )
            }
        }
    }

    signingConfigs {
        create("debugKey") {
            storeFile = repoRoot.resolve("tools/signing/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("releaseKey") {
            if (hasReleaseSigning) {
                storeFile = releaseKeystore
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debugKey")
        }
        release {
            val withR8 = (project.findProperty("withR8") as? String)?.toBoolean() ?: true
            signingConfig = if (hasReleaseSigning) signingConfigs.getByName("releaseKey") else null
            isMinifyEnabled = withR8
            isShrinkResources = withR8
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (versionChannel != "release") {
                proguardFiles("proguard-non-release.pro")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    buildFeatures {
        compose = true
        aidl = false
        buildConfig = true
        shaders = false
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            // Native payloads are stripped at link time and signed afterwards;
            // AGP must not strip them again or the appended signatures break.
            keepDebugSymbols += listOf(
                "**/libncore.so",
                "**/libsu.so",
                "**/libresetprop.so",
                "**/libneko.so",
                "**/libinit.so",
            )
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "DebugProbesKt.bin"
        }
    }
}

fun org.gradle.api.artifacts.ExternalModuleDependency.excludeKmpWrappers() {
    exclude(group = "org.jetbrains.compose.foundation")
    exclude(group = "org.jetbrains.compose.material3", module = "material3-window-size-class")
    exclude(group = "org.jetbrains.compose.material3", module = "material3-window-size-class-android")
    exclude(group = "org.jetbrains.androidx.lifecycle")
    exclude(group = "com.materialkolor")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.webkit)

    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.runtime)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.material.kolor)
    implementation(libs.mochi.compose)
    implementation(libs.mochi.icons) {
        // mochi-icons 0.7.0 declares a dependency on mochi-compose 0.7.0; keep
        // the pinned snapshot instead of letting Gradle downgrade it.
        exclude(group = "com.github.nksu-crew.mochi-compose", module = "mochi-compose")
        exclude(group = "com.github.nksu-crew.mochi-compose", module = "mochi-compose-android")
    }
    implementation(libs.coui.blur) { excludeKmpWrappers() }
    implementation(libs.coui.icons) { excludeKmpWrappers() }
    implementation(libs.coui.preference) { excludeKmpWrappers() }
    implementation(libs.coui.ui) { excludeKmpWrappers() }
    implementation(libs.miuix.ui) { excludeKmpWrappers() }
    implementation(libs.miuix.icons.symbol) { excludeKmpWrappers() }
    implementation(libs.miuix.preference) { excludeKmpWrappers() }
    implementation(libs.miuix.glass) { excludeKmpWrappers() }
    implementation(libs.miuix.material) { excludeKmpWrappers() }
    implementation(libs.miuix.blur) { excludeKmpWrappers() }
    implementation(libs.kotlinx.collections.immutable)
    implementation(libs.kotlinx.coroutines.android)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
}
