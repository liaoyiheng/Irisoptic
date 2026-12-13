pluginManagement {
    repositories {
        google()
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

rootProject.name = "IrisopticAndroid"
include(":designsystem", ":platform", ":core-bridge")

if (file("player/build.gradle.kts").exists()) include(":player")
if (file("feature-state/build.gradle.kts").exists()) include(":feature-state")
if (file("ui-mobile/build.gradle.kts").exists()) include(":ui-mobile")
if (file("ui-tv/build.gradle.kts").exists()) include(":ui-tv")
if (file("app/build.gradle.kts").exists()) include(":app")
