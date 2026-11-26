plugins {
    kotlin("multiplatform")
    alias(libs.plugins.kotlin.serialization)
}

// Plain Kotlin with no Android import: calendar arithmetic every WM app can share, on the
// phone, the desktop, the web and the terminal. The lifted keyboard files keep their packages so
// the keyboard's imports stay valid when it moves onto this module. `com.wasimaster.wmsuite.time`
// holds java.time's words over kotlinx-datetime; `com.wasimaster.wmsuite.platform` what each
// platform answers for itself.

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
            api(libs.kotlinx.datetime)
            implementation(libs.kotlinx.serialization.json)
        }
        jvmTest.dependencies {
            implementation(libs.junit)
            implementation(kotlin("test-junit"))
        }
    }
}
