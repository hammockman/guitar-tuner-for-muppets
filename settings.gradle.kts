// Where Gradle looks for *plugins* (the Android and Kotlin build plugins).
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

// Where Gradle looks for *libraries* your code depends on.
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "guitar-tuner-for-muppets"
include(":app")
