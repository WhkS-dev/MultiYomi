plugins {
    id("mihon.library")
    kotlin("android")
    kotlin("plugin.serialization")
}

android {
    namespace = "multiyomi.novel.source"
}

dependencies {
    // Runs LNReader-format JavaScript novel plugins (async-capable QuickJS binding)
    implementation(libs.quickjs.kt)

    api(libs.okhttp.core)
    api(kotlinx.coroutines.core)
    api(kotlinx.serialization.json)

    testImplementation(libs.bundles.test)
    testImplementation(kotlinx.coroutines.test)
}

// The Android QuickJS native library can't load on a desktop JVM, so local unit
// tests use the JVM build of the same binding.
configurations.matching { it.name.endsWith("UnitTestRuntimeClasspath") }.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(module("io.github.dokar3:quickjs-kt-android"))
            .using(module(libs.quickjs.kt.jvm.get().toString()))
    }
}
