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
        // GeckoView (Firefox's engine) for Nova's browser, with extensions.
        maven("https://maven.mozilla.org/maven2/") { content { includeGroupByRegex("org\\.mozilla.*") } }
    }
}

rootProject.name = "Assistant"
include(":app")
