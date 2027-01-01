pluginManagement {
    includeBuild("build-logic")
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

rootProject.name = "ZazaMoving"

// Como Now in Android: app (la pantalla principal y la navegación), core (lo común)
// y feature (una carpeta por pantalla). Los módulos core/domain y core/common son
// Kotlin puro y se testean en la JVM.
include(":app")
include(":core:common")
include(":core:data")
include(":core:database")
include(":core:datastore")
include(":core:designsystem")
include(":core:domain")
include(":core:network")
include(":core:testing")
include(":core:ui")
include(":feature:alerts")
include(":feature:favourites")
include(":feature:journey")
include(":feature:map")
include(":feature:nearby")
include(":feature:search")
include(":feature:settings")
include(":feature:stop")
