package me.aqnya.nekosu.ui.common

internal data class OpenSourceLicense(
    val name: String,
    val author: String,
    val license: String,
    val url: String,
)

internal val openSourceLicenses =
    listOf(
        OpenSourceLicense("Jetpack Compose", "Google", "Apache-2.0", "https://developer.android.com/jetpack/compose"),
        OpenSourceLicense("Material 3", "Google", "Apache-2.0", "https://m3.material.io/"),
        OpenSourceLicense(
            "Material Icons",
            "Google",
            "Apache-2.0",
            "https://developer.android.com/reference/kotlin/androidx/compose/material/icons/package-summary",
        ),
        OpenSourceLicense("AndroidX", "Google", "Apache-2.0", "https://developer.android.com/jetpack/androidx"),
        OpenSourceLicense(
            "AndroidX WebKit",
            "Google",
            "Apache-2.0",
            "https://developer.android.com/reference/androidx/webkit/package-summary",
        ),
        OpenSourceLicense("Kotlin", "JetBrains", "Apache-2.0", "https://kotlinlang.org/"),
        OpenSourceLicense("Kotlin Coroutines", "JetBrains", "Apache-2.0", "https://github.com/Kotlin/kotlinx.coroutines"),
        OpenSourceLicense(
            "Kotlinx Immutable Collections",
            "JetBrains",
            "Apache-2.0",
            "https://github.com/Kotlin/kotlinx.collections.immutable",
        ),
        OpenSourceLicense("Mochi Compose", "feice11", "Apache-2.0", "https://github.com/feice11/mochi-compose"),
        OpenSourceLicense("Mochi Icons", "feice11", "Apache-2.0", "https://github.com/feice11/mochi-compose"),
        OpenSourceLicense("Miuix", "compose-miuix-ui", "Apache-2.0", "https://github.com/compose-miuix-ui/miuix"),
        OpenSourceLicense("MaterialKolor", "jordond", "MIT", "https://github.com/jordond/materialkolor"),
        OpenSourceLicense(
            "Kyant Backdrop",
            "Kyant",
            "Apache-2.0",
            "https://github.com/Kyant0/AndroidLiquidGlass",
        ),
        OpenSourceLicense("Kyant Capsule", "Kyant", "Apache-2.0", "https://github.com/Kyant0/Capsule"),
        OpenSourceLicense("Kyant Shapes", "Kyant", "Apache-2.0", "https://github.com/Kyant0/Shapes"),
        OpenSourceLicense("Poko Annotations", "Drew Hamilton", "Apache-2.0", "https://github.com/drewhamilton/Poko"),
        OpenSourceLicense("KernelSU", "tiann", "GPL-3.0-or-later", "https://github.com/tiann/KernelSU"),
        OpenSourceLicense(
            "Toybox",
            "Android Open Source Project",
            "0BSD",
            "https://android.googlesource.com/platform/external/toybox/",
        ),
        OpenSourceLicense(
            "Android Open Source Project",
            "Google",
            "Apache-2.0",
            "https://android.googlesource.com/platform/development/",
        ),
    )
