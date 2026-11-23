plugins {
    kotlin("jvm")
}

// Plain Kotlin: reads "lunch with Sam tomorrow at 1 for an hour" into an event. Shared by the
// calendar's quick add and, later, the keyboard. No network, no model, the same answer every time.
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
    api(project(":calendar-core"))
    testImplementation(libs.junit)
}
