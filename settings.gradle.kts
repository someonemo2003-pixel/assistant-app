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
        // GeckoView (Firefox's engine) for Nova's browser, with extensions: only from Mozilla's own repo.
        exclusiveContent {
            forRepository { maven("https://maven.mozilla.org/maven2/") }
            filter { includeGroupByRegex("org\\.mozilla\\..+") } // geckoview etc.; plain "org.mozilla" (Rhino) comes from Maven Central
        }
    }
}

rootProject.name = "Assistant"
include(":app")
