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
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Naqi — Halal Video Filter"
include(":app")
// Baseline Profile generator and Macrobenchmarks; needs a device, so only its own tasks touch one.
include(":baselineprofile")
// Pure-Kotlin code shared with apps/windows, which includes the same directory the same way.
include(":core")
project(":core").projectDir = file("../../core")
