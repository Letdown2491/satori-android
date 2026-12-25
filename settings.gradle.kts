pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    resolutionStrategy {
        eachPlugin {
            if (requested.id.id == "io.objectbox") {
                useModule("io.objectbox:objectbox-gradle-plugin:${requested.version}")
            }
        }
    }
}

@Suppress("UnstableApiUsage")
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // Built by tools/build-scruple-sdk.sh. Only the Scruple SDK may come from here.
        exclusiveContent {
            forRepository { maven { url = uri(rootDir.resolve(".scruple-sdk/maven")) } }
            filter { includeGroup("money.scruple") }
        }
    }
}

if (!rootDir.resolve(".scruple-sdk/ref").exists()) {
    logger.warn("The Scruple SDK isn't built yet. Run tools/build-scruple-sdk.sh once, then build again.")
}

rootProject.name = "satori-android"
include(":app")
