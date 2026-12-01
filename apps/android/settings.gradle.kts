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

include(":core-bridge")
include(":platform")
include(":spider-host")
include(":designsystem")
include(":feature-state")
include(":player")
include(":ui-mobile")
include(":ui-tv")
include(":app")
