plugins { id("com.android.library") }

android {
    namespace = "com.newera.launcher"
    compileSdk = 37
    defaultConfig { minSdk = 33 }
    // The app and this module share one set of resource names.
    resourcePrefix = "nl_"
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // As in the app: an error ends the build.
    lint { disable += setOf("RtlHardcoded", "ViewConstructor", "AppBundleLocaleChanges") }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
        // Several at once: the tests are independent of each other, and most of them wait for one core.
        unitTests.all { it.maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1) }
    }
}

dependencies {
    implementation(project(":desktop-panel-sdk"))
    testImplementation("junit:junit:4.13.2")
    // Real views in unit tests: only a real list shows whether a finger reaches the app in it.
    testImplementation("org.robolectric:robolectric:4.18.1")
}
