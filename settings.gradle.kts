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

rootProject.name = "ZazaMoving"

// :core es Kotlin puro (sin Android): parseo de la API de Zaragoza, modelo de
// dominio, búsqueda y distancias. Se testea en la JVM sin emulador.
include(":core")
include(":app")
