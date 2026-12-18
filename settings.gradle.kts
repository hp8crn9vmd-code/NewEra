pluginManagement {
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
        maven("https://maven-central.storage-download.googleapis.com/maven2/") { name = "MavenCentralMirror" }
        mavenCentral()
        // CarLifeProtocolSDK is served by JitPack without a token.
        maven("https://jitpack.io") {
            content { includeGroup("com.github.hp8crn9vmd-code.CarLifeProtocolSDK") }
        }
    }
}
rootProject.name = "NewEra"
include(":app")
