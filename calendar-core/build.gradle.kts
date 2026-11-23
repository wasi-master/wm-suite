plugins {
    // Version-less: the Kotlin plugin is on the build classpath through the Compose plugin.
    kotlin("jvm")
    alias(libs.plugins.kotlin.serialization)
}

// Plain Kotlin with no Android import: calendar arithmetic every WM app can share, and a
// desktop shell too. The lifted keyboard files keep their packages so the keyboard's
// imports stay valid when it moves onto this module.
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
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}
