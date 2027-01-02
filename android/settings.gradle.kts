pluginManagement {
    resolutionStrategy.eachPlugin {
        if (requested.id.id == "com.android.library") useModule("com.android.tools.build:gradle:${requested.version ?: "9.4.1"}")
    }
    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2/") { name = "MavenCentralMirror" }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Kadb's pairing implementation uses the pinned SPAKE2 Java library.
        maven("https://jitpack.io") {
            content {
                includeGroup("com.github.Flyfish233")
                includeGroup("com.github.hp8crn9vmd-code.CarLifeProtocolSDK")
            }
        }
        // Google's mirror of Maven Central first: Maven Central answers busy CI runners with 429.
        maven("https://maven-central.storage-download.googleapis.com/maven2/") { name = "MavenCentralMirror" }
        mavenCentral()
    }
}

rootProject.name = "headswap"
include(":app", ":carlink", ":desktop-panel-sdk", ":launcher")
project(":desktop-panel-sdk").projectDir = file("../sdk/desktop-panel-v1")
