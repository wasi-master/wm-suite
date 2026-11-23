plugins {
    kotlin("jvm")
    alias(libs.plugins.kotlin.serialization)
}

// Chat with a language model in its own wire format (Anthropic, OpenAI and the services
// shaped like it, Gemini, Ollama), with no SDK: a few hundred lines instead of megabytes.
// Lifted unchanged from WM Translate at 40c2a5a with its package names, so Translate can move
// onto this module by deleting its copies.
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
    }
}
java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
