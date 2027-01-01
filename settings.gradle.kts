pluginManagement {
    repositories {
        google()
        // Espejo de Maven Central en Google: evita los 429 de repo.maven.apache.org.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}

rootProject.name = "StreamModularApp"
include(":app")
// Segunda app del repositorio: catálogo y ventas del local (APK aparte).
include(":milocal")
// Tercera app: menú, mesas y complementos de un restaurante.
include(":mesero")
