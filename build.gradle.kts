buildscript {
    dependencies {
        // Preserve the explicit Kotlin version used with AGP's built-in Kotlin support.
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.spotless)
}

spotless {
    kotlin {
        target(
            "app/src/**/*.kt",
            "build-logic/src/**/*.kt",
            "core/data/src/**/*.kt",
            "core/domain/src/**/*.kt",
            "core/ui/src/**/*.kt",
            "feature/library/src/**/*.kt",
            "feature/settings/src/**/*.kt",
        )
        ktlint(libs.versions.ktlint.get())
    }
    kotlinGradle {
        target(
            "build.gradle.kts",
            "settings.gradle.kts",
            "app/build.gradle.kts",
            "core/data/build.gradle.kts",
            "core/domain/build.gradle.kts",
            "core/ui/build.gradle.kts",
            "feature/library/build.gradle.kts",
            "feature/settings/build.gradle.kts",
            "build-logic/build.gradle.kts",
            "build-logic/settings.gradle.kts",
        )
        ktlint(libs.versions.ktlint.get())
    }
}
