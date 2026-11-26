plugins {
    kotlin("multiplatform")
    alias(libs.plugins.kotlin.serialization)
}

// Chat with a language model in its own wire format (Anthropic, OpenAI and the services
// shaped like it, Gemini, Ollama), with no SDK: a few hundred lines instead of megabytes.
// Lifted from WM Translate at 40c2a5a with its package names. The transport is Ktor in common
// code; the JVM keeps its OkHttp transport, which the phone apps already carry.

// Which targets to build: every one by default; `-Pwm.kmp.targets=jvm` for the phone alone
// (the F-Droid recipe), so no Node, npm or Kotlin/Native toolchain is fetched for it.
val wmTargets = (providers.gradleProperty("wm.kmp.targets").orNull ?: "jvm,wasm,native").split(',').map { it.trim() }.toSet()

kotlin {
    jvm {
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11) }
    }
    if ("wasm" in wmTargets) {
        @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
        wasmJs { browser() }
    }
    if ("native" in wmTargets) {
        macosArm64()
        macosX64()
        linuxX64()
        linuxArm64()
    }
    compilerOptions {
        optIn.addAll(
            "kotlin.time.ExperimentalTime",
            "kotlin.uuid.ExperimentalUuidApi",
            "kotlin.io.encoding.ExperimentalEncodingApi",
            "kotlin.js.ExperimentalWasmJsInterop",
            "kotlinx.cinterop.ExperimentalForeignApi",
        )
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }
    sourceSets {
        commonMain.dependencies {
            api(project(":calendar-core"))
            api(libs.kotlinx.coroutines.core)
            api(libs.kotlinx.serialization.json)
            api(libs.ktor.client.core)
        }
        jvmMain.dependencies {
            implementation(libs.okhttp)
            implementation(libs.ktor.client.okhttp)
        }
        if ("wasm" in wmTargets) wasmJsMain.dependencies { implementation(libs.ktor.client.js) }
        if ("native" in wmTargets) {
            appleMain.dependencies { implementation(libs.ktor.client.darwin) }
            linuxMain.dependencies { implementation(libs.ktor.client.curl) }
        }
        jvmTest.dependencies {
            implementation(libs.junit)
            implementation(kotlin("test-junit"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
