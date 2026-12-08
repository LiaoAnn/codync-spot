plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.detekt)
}

// Lint + format for all Kotlin in the repo. ./dev/check runs it; ./dev/format fixes formatting.
detekt {
    config.setFrom(rootProject.file("config/detekt.yml"))
    buildUponDefaultConfig = true
    parallel = true
    source.setFrom(
        fileTree(rootDir) {
            include("**/src/**/*.kt", "*.kts", "**/*.gradle.kts")
            exclude("**/build/**")
        },
    )
    autoCorrect = providers.gradleProperty("detektAutoCorrect").map(String::toBoolean).getOrElse(false)
}

dependencies {
    detektPlugins(libs.detekt.formatting)
}
