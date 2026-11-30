// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.androidx.baselineprofile) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.kover) apply false
}

// Adapted from PennyWise (github.com/sarim2000/pennywiseai-tracker), used with its author's permission.
// Static analysis, advisory: `./gradlew detekt` checks the app's and core's production sources, syntax
// only (no type resolution, so it needs neither the models nor a matching Kotlin compiler). Findings
// that predate it live in config/detekt/baseline.xml, so only new ones fail the task; `./gradlew
// detektBaseline` regenerates it, to drop fixed findings, never to accept new ones. Not part of the
// gate; CI runs it in .github/workflows/android-quality.yml.
//
// Applied only when a detekt task is asked for, like Kover's -Pcoverage in app/build.gradle.kts:
// Detekt 1.23 calls Gradle APIs deprecated for removal in Gradle 10, and every other build (the gate
// included) should neither warn about that nor break on it.
if (gradle.startParameter.taskNames.any { it.substringAfterLast(':').startsWith("detekt") }) {
    apply(plugin = "io.gitlab.arturbosch.detekt")
    extensions.configure<io.gitlab.arturbosch.detekt.extensions.DetektExtension> {
        source.setFrom(
            "app/src/main/java",
            "app/src/debug/java",
            // Shared with apps/windows, included as :core (settings.gradle.kts).
            "../../core/src/main/kotlin",
        )
        config.setFrom("config/detekt/detekt.yml")
        baseline = file("config/detekt/baseline.xml")
        buildUponDefaultConfig = true
        parallel = true
    }
}
