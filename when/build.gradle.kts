plugins {
    kotlin("multiplatform")
}

// Plain Kotlin: reads "lunch with Sam tomorrow at 1 for an hour" into an event. Shared by the
// calendar's quick add and, later, the keyboard. No network, no model, the same answer every time.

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
        }
        jvmTest.dependencies {
            implementation(libs.junit)
            implementation(kotlin("test-junit"))
        }
    }
}
