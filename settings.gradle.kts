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

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "tieplate"

include(":core")
include(":server")

// The Android app needs an Android SDK. Server-only builds (for example the
// Docker image) can skip it with -Ptieplate.skipAndroid=true.
if (providers.gradleProperty("tieplate.skipAndroid").orNull != "true") {
    include(":app")
}
