pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    // Strict for the phone alone. The browser target's Kotlin/JS plugin adds its own download
    // repositories for Node.js, Yarn and Binaryen to the project, which strict mode refuses.
    val wasm = "wasm" in (providers.gradleProperty("wm.kmp.targets").orNull ?: "jvm,wasm,native").split(',').map { it.trim() }
    repositoriesMode.set(if (wasm) RepositoriesMode.PREFER_PROJECT else RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "wm-suite"

// Android libraries the WM apps share. Apps consume this as a git submodule through
// includeBuild, so `com.wasimaster.wmsuite:<module>` resolves to the source here.
include(":icons")
include(":ui-core")
include(":theme")
include(":settings-ui")
include(":sinks")
include(":kdeconnect")

// Plain Kotlin, no Android.
include(":calendar-core")
include(":when")
include(":ai")
