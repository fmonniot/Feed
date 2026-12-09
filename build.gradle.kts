// Top-level build file where you can add configuration options common to all sub-projects/modules.

import com.github.benmanes.gradle.versions.updates.DependencyUpdatesTask
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnPlugin
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnRootExtension

// Version derived from the FEED_VERSION env var (set by CI) or git describe (local builds).
// Falls back to "0.0.0-dev" only when no tags exist.
extra["clientVersion"] = System.getenv("FEED_VERSION") ?: run {
    ProcessBuilder("bash", "scripts/version.sh")
        .directory(rootDir)
        .redirectErrorStream(true)
        .start()
        .inputStream.bufferedReader().readText().trim()
        .ifEmpty { "0.0.0-dev" }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.kmp.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ben.manes.versions)
}

fun isNonStable(version: String): Boolean {
    val stableKeyword = listOf("RELEASE", "FINAL", "GA").any { version.uppercase().contains(it) }
    val regex = "^[0-9,.v-]+(-r)?$".toRegex()
    val isStable = stableKeyword || regex.matches(version)
    return isStable.not()
}

// https://github.com/ben-manes/gradle-versions-plugin
tasks.withType<DependencyUpdatesTask> {
  rejectVersionIf {
    isNonStable(candidate.version) && !isNonStable(currentVersion)
  }
}

// Kotlin/JS tooling pulls in npm packages we don't depend on directly. The weekly
// "Refresh yarn.lock" workflow re-resolves them to the newest versions their ranges
// allow, so only force a version here when a patched release is outside the range
// being requested. Dependabot cannot update these pins, and a stale one holds a
// package at a vulnerable version: remove each as soon as upstream catches up.
rootProject.plugins.withType<YarnPlugin> {
    rootProject.the<YarnRootExtension>().apply {
        resolution("ws", "8.23.0")                  // requested exactly (8.20.1) and as ~8.18.3
        resolution("serialize-javascript", "7.1.3") // mocha requests ^6
    }
}
